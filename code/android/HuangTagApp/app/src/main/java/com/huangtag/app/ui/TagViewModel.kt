package com.huangtag.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.huangtag.app.ble.TagBleManager
import com.huangtag.app.data.AppSeason
import com.huangtag.app.data.BuzzerMode
import com.huangtag.app.data.ConnectionState
import com.huangtag.app.data.DiscoveredTag
import com.huangtag.app.data.OtaState
import com.huangtag.app.data.SeasonPreference
import com.huangtag.app.data.SeasonPrefsStore
import com.huangtag.app.data.TagCategory
import com.huangtag.app.data.TagUiState
import com.huangtag.app.update.AppCloudUpdater
import com.huangtag.app.update.AppUpdateState
import com.huangtag.app.update.UpdateManifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TagViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val ble = TagBleManager(appContext)
    private val seasonStore = SeasonPrefsStore(appContext)
    private val updater = AppCloudUpdater(appContext)

    private val _seasonPreference = MutableStateFlow(seasonStore.loadPreference())
    val seasonPreference: StateFlow<SeasonPreference> = _seasonPreference.asStateFlow()

    private val _activeSeason = MutableStateFlow(_seasonPreference.value.resolve())
    val activeSeason: StateFlow<AppSeason> = _activeSeason.asStateFlow()

    private val _effectsEnabled = MutableStateFlow(seasonStore.loadEffectsEnabled())
    val effectsEnabled: StateFlow<Boolean> = _effectsEnabled.asStateFlow()

    private val _manifestUrl = MutableStateFlow(updater.loadManifestUrl())
    val manifestUrl: StateFlow<String> = _manifestUrl.asStateFlow()

    private val _updateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val updateState: StateFlow<AppUpdateState> = _updateState.asStateFlow()

    val currentVersionName: String = updater.currentVersionName()

    private val hasPermissions = MutableStateFlow(false)
    private val btEnabled = MutableStateFlow(ble.isBluetoothEnabled())
    private val selectedAddr = MutableStateFlow<String?>(null)

    private data class CoreBleSnapshot(
        val hasPerm: Boolean,
        val isBtOn: Boolean,
        val scanning: Boolean,
        val tags: List<DiscoveredTag>,
        val selected: String?,
    )

    private val coreFlow = combine(
        hasPermissions,
        btEnabled,
        ble.isScanning,
        ble.tags,
        selectedAddr,
    ) { perm, bt, scan, list, sel ->
        CoreBleSnapshot(perm, bt, scan, list, sel)
    }

    private data class DetailSnapshot(
        val conn: ConnectionState,
        val mode: BuzzerMode,
        val autoRadar: Boolean,
        val freq: Int,
        val ota: OtaState,
    )

    private val detailFlow = combine(
        ble.connectionState,
        ble.activeBuzzerMode,
        ble.autoRadarRinging,
        ble.tunedFreqHz,
        ble.otaState,
    ) { conn, mode, auto, freq, ota ->
        DetailSnapshot(conn, mode, auto, freq, ota)
    }

    private data class PrefSnapshot(
        val demo: Boolean,
        val demoRssi: Int,
        val haptic: Boolean,
    )

    private val prefFlow = combine(
        ble.demoModeEnabled,
        ble.demoSimulatedRssi,
        ble.hapticEnabled,
    ) { demo, rssi, haptic ->
        PrefSnapshot(demo, rssi, haptic)
    }

    val uiState: StateFlow<TagUiState> = combine(
        coreFlow,
        detailFlow,
        prefFlow,
        ble.telemetry,
        ble.statusMessage,
    ) { core, det, pref, tel, msg ->
        TagUiState(
            hasBlePermissions = core.hasPerm,
            isBluetoothEnabled = core.isBtOn,
            isScanning = core.scanning,
            demoModeEnabled = pref.demo,
            demoSimulatedRssi = pref.demoRssi,
            hapticEnabled = pref.haptic,
            tags = core.tags,
            selectedAddress = core.selected,
            connectionState = det.conn,
            activeBuzzerMode = det.mode,
            autoRadarRinging = det.autoRadar,
            tunedFreqHz = det.freq,
            telemetry = tel,
            otaState = det.ota,
            statusBanner = msg,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = TagUiState(),
    )

    fun refreshSeason() {
        _activeSeason.value = _seasonPreference.value.resolve()
    }

    fun selectSeasonPreference(pref: SeasonPreference) {
        _seasonPreference.value = pref
        seasonStore.savePreference(pref)
        _activeSeason.value = pref.resolve()
    }

    fun setEffectsEnabled(enabled: Boolean) {
        _effectsEnabled.value = enabled
        seasonStore.saveEffectsEnabled(enabled)
    }

    fun checkCloudUpdate(url: String) {
        _manifestUrl.value = url.trim()
        viewModelScope.launch {
            _updateState.value = AppUpdateState.Checking
            _updateState.value = updater.checkForUpdate(url)
        }
    }

    fun downloadCloudUpdate(manifest: UpdateManifest) {
        viewModelScope.launch {
            _updateState.value = AppUpdateState.Downloading(0f, 0, 0)
            _updateState.value = updater.downloadApk(manifest) { prog ->
                _updateState.value = prog
            }
        }
    }

    fun installCloudUpdate(apkPath: String) {
        val err = updater.launchInstaller(apkPath)
        if (err != null) {
            _updateState.value = AppUpdateState.Error(err)
        }
    }

    fun dismissUpdateState() {
        _updateState.value = AppUpdateState.Idle
    }

    fun onPermissionsUpdated(granted: Boolean) {
        hasPermissions.value = granted
        btEnabled.value = ble.isBluetoothEnabled()
        // 仅在首页且未进行蓝牙连接/OTA 时自动启动扫描，避免天玑/三星在选取 OTA 文件返回时误启扫描干扰连接
        if (granted && btEnabled.value && selectedAddr.value == null && ble.otaState.value !is OtaState.InProgress) {
            ble.startScan()
        }
    }

    fun onBluetoothStateChanged(enabled: Boolean) {
        btEnabled.value = enabled
        if (enabled && hasPermissions.value && selectedAddr.value == null && ble.otaState.value !is OtaState.InProgress) {
            ble.startScan()
        } else if (!enabled) {
            ble.stopScan()
            ble.disconnect()
        }
    }

    fun refreshBluetoothState() {
        btEnabled.value = ble.isBluetoothEnabled()
    }

    fun toggleScan() {
        btEnabled.value = ble.isBluetoothEnabled()
        if (ble.isScanning.value) {
            ble.stopScan()
        } else {
            ble.startScan()
        }
    }

    fun toggleDemoMode() {
        ble.setDemoMode(!ble.demoModeEnabled.value)
    }

    fun updateDemoRssi(rssi: Int) {
        ble.updateDemoSimulatedRssi(rssi)
    }

    fun setHapticEnabled(enabled: Boolean) {
        ble.setHapticEnabled(enabled)
    }

    fun openTagDetail(address: String, autoRing: Boolean = false) {
        selectedAddr.value = address.uppercase()
        ble.connect(address, autoStartRadarRing = autoRing)
    }

    fun closeTagDetail() {
        ble.disconnect()
        ble.clearOtaState()
        selectedAddr.value = null
        if (hasPermissions.value && ble.isBluetoothEnabled()) {
            ble.startScan()
        }
    }

    fun reconnectSelected() {
        selectedAddr.value?.let { ble.connect(it) }
    }

    fun saveTagMeta(address: String, newName: String, category: TagCategory) {
        ble.saveOrUpdateTagMeta(address, newName, category)
    }

    fun removeSavedTag(address: String) {
        ble.removeSavedTag(address)
        if (selectedAddr.value == address.uppercase()) {
            closeTagDetail()
        }
    }

    fun toggleAutoRadarRinging() {
        ble.setAutoRadarRinging(!ble.autoRadarRinging.value)
    }

    fun sendBuzzerMode(mode: BuzzerMode) {
        ble.sendBuzzerMode(mode)
    }

    fun setFrequencyHz(freqHz: Int, previewChirp: Boolean) {
        ble.updateTunedFrequency(freqHz, previewChirp)
    }

    fun refreshTelemetry() {
        ble.refreshTelemetry()
    }

    fun startOtaFromUri(uri: Uri) {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }
            if (bytes == null || bytes.isEmpty()) return@launch
            ble.startOtaUpgrade(bytes)
        }
    }

    fun dismissOtaStatus() {
        ble.clearOtaState()
    }

    override fun onCleared() {
        super.onCleared()
        ble.release()
    }
}
