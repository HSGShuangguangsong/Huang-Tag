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
import com.huangtag.app.update.GuideVideoState
import com.huangtag.app.update.UpdateManifest
import com.huangtag.app.update.TagFirmwareSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class TagViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val ble = TagBleManager(appContext)
    private val seasonStore = SeasonPrefsStore(appContext)
    private val updater = AppCloudUpdater(appContext)
    private val firmware = TagFirmwareSource(appContext)
    val firmwareUrl get() = firmware.savedUrl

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

    /** 严格遵循：无更新时不弹窗，只有确实检测到新版本（或正在下载/安装）时才弹出更新卡片。 */
    private val _updateDialogVisible = MutableStateFlow(false)
    val updateDialogVisible: StateFlow<Boolean> = _updateDialogVisible.asStateFlow()

    /** 用户主动点「检查更新」且无新版本时，仅在按钮上给出温和提示，绝不弹窗打扰。 */
    private val _inlineUpdateHint = MutableStateFlow<String?>(null)
    val inlineUpdateHint: StateFlow<String?> = _inlineUpdateHint.asStateFlow()

    private val _guideVideoState = MutableStateFlow<GuideVideoState>(GuideVideoState.Idle)
    val guideVideoState: StateFlow<GuideVideoState> = _guideVideoState.asStateFlow()

    val currentVersionName: String = updater.currentVersionName()

    private var hintClearJob: Job? = null
    private var videoLoadJob: Job? = null

    private val hasPermissions = MutableStateFlow(false)
    private val btEnabled = MutableStateFlow(ble.isBluetoothEnabled())
    private val selectedAddr = MutableStateFlow<String?>(null)

    init {
        // 启动后静默检测一次云端版本：有新版本自动弹窗提醒，无新版本完全静默不打扰
        viewModelScope.launch {
            delay(1400L)
            checkCloudUpdate(url = _manifestUrl.value, isManual = false)
        }
    }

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

    val uiState: StateFlow<TagUiState> = combine(
        coreFlow,
        detailFlow,
        ble.hapticEnabled,
        ble.telemetry,
        ble.statusMessage,
    ) { core, det, haptic, tel, msg ->
        TagUiState(
            hasBlePermissions = core.hasPerm,
            isBluetoothEnabled = core.isBtOn,
            isScanning = core.scanning,
            hapticEnabled = haptic,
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

    fun checkCloudUpdate(url: String = _manifestUrl.value, isManual: Boolean = true) {
        if (_updateState.value is AppUpdateState.Checking || _updateState.value is AppUpdateState.Downloading) {
            if (_updateState.value is AppUpdateState.Downloading && isManual) {
                _updateDialogVisible.value = true
            }
            return
        }
        // 如果已有检测好的新版本或待安装缓存，用户主动点「检查更新」时直接弹出更新卡片
        if (isManual && (_updateState.value is AppUpdateState.Available || _updateState.value is AppUpdateState.ReadyToInstall)) {
            _updateDialogVisible.value = true
            return
        }

        val cleanUrl = url.trim().ifEmpty { AppCloudUpdater.DEFAULT_GITHUB_MANIFEST_URL }
        _manifestUrl.value = cleanUrl
        hintClearJob?.cancel()

        viewModelScope.launch {
            _updateState.value = AppUpdateState.Checking
            if (isManual) _inlineUpdateHint.value = "正在检查更新..."
            val result = updater.checkForUpdate(cleanUrl)
            _updateState.value = result
            when (result) {
                is AppUpdateState.Available -> {
                    _inlineUpdateHint.value = null
                    _updateDialogVisible.value = true
                }
                is AppUpdateState.UpToDate -> {
                    // 无更新时不弹窗；仅在手动点击时给出简短的按钮行内反馈
                    if (isManual) {
                        showTransientInlineHint("当前已是最新版本 (v${result.versionName.substringBefore('-')})")
                    }
                }
                is AppUpdateState.Error -> {
                    if (isManual) {
                        showTransientInlineHint("网络暂不可达，点击重试")
                    }
                }
                else -> Unit
            }
        }
    }

    private fun showTransientInlineHint(msg: String) {
        _inlineUpdateHint.value = msg
        hintClearJob?.cancel()
        hintClearJob = viewModelScope.launch {
            delay(4200L)
            if (_inlineUpdateHint.value == msg) {
                _inlineUpdateHint.value = null
            }
        }
    }

    fun downloadCloudUpdate(manifest: UpdateManifest) {
        _updateDialogVisible.value = true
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
            _updateDialogVisible.value = true
        }
    }

    fun dismissUpdateDialog() {
        _updateDialogVisible.value = false
    }

    fun updateManifestUrl(url: String) {
        val clean = url.trim().ifEmpty { AppCloudUpdater.DEFAULT_GITHUB_MANIFEST_URL }
        _manifestUrl.value = clean
        updater.saveManifestUrl(clean)
    }

    fun prepareGuideVideo(forceRefresh: Boolean = false) {
        if (!forceRefresh && _guideVideoState.value is GuideVideoState.Ready) return
        if (_guideVideoState.value is GuideVideoState.Downloading) return
        videoLoadJob?.cancel()
        videoLoadJob = viewModelScope.launch {
            _guideVideoState.value = GuideVideoState.Downloading(0f, 0, 0)
            _guideVideoState.value = updater.ensureGuideVideo(forceRefresh) { prog ->
                _guideVideoState.value = prog
            }
        }
    }

    /** 默认不自动扫描，仅在用户主动点击雷达扫描图标后才开始扫描；若点击时因权限/蓝牙未开被拦截，则记下意图。 */
    private var pendingManualScan = false

    fun onPermissionsUpdated(granted: Boolean) {
        hasPermissions.value = granted
        btEnabled.value = ble.isBluetoothEnabled()
        if (granted && btEnabled.value && pendingManualScan && selectedAddr.value == null && ble.otaState.value !is OtaState.InProgress) {
            pendingManualScan = false
            ble.startScan()
        }
    }

    fun onBluetoothStateChanged(enabled: Boolean) {
        btEnabled.value = enabled
        if (enabled && hasPermissions.value && pendingManualScan && selectedAddr.value == null && ble.otaState.value !is OtaState.InProgress) {
            pendingManualScan = false
            ble.startScan()
        } else if (!enabled) {
            pendingManualScan = false
            ble.stopScan()
            ble.disconnect()
        }
    }

    fun requestManualScanAfterAccess() {
        pendingManualScan = true
    }

    fun refreshBluetoothState() {
        btEnabled.value = ble.isBluetoothEnabled()
    }

    fun toggleScan() {
        btEnabled.value = ble.isBluetoothEnabled()
        if (ble.isScanning.value) {
            pendingManualScan = false
            ble.stopScan()
        } else {
            pendingManualScan = false
            ble.startScan()
        }
    }

    fun setHapticEnabled(enabled: Boolean) {
        ble.setHapticEnabled(enabled)
    }

    fun openTagDetail(address: String, autoRing: Boolean = false) {
        if (ble.otaState.value is OtaState.InProgress) return
        selectedAddr.value = address.uppercase()
        ble.connect(address, ringOnConnect = autoRing)
    }

    fun closeTagDetail() {
        if (ble.otaState.value is OtaState.InProgress) return
        ble.disconnect()
        ble.clearOtaState()
        selectedAddr.value = null
    }

    fun reconnectSelected() {
        selectedAddr.value?.let { ble.connect(it) }
    }

    fun saveTagMeta(address: String, newName: String, category: TagCategory) {
        ble.saveOrUpdateTagMeta(address, newName, category)
    }

    fun removeSavedTag(address: String) {
        if (ble.otaState.value is OtaState.InProgress) return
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

    fun startOtaFromUri(uri: Uri) = ble.prepareFirmware { stage ->
        stage("正在验证本地固件包")
        firmware.fromFile(uri)
    }

    fun checkFirmware(url: String) = ble.prepareFirmware { stage -> firmware.download(url, stage) }

    fun confirmFirmware() = ble.startOtaUpgrade()

    fun dismissOtaStatus() {
        ble.clearOtaState()
    }

    override fun onCleared() {
        super.onCleared()
        ble.release()
    }
}
