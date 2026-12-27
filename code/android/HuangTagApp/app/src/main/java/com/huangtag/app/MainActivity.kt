package com.huangtag.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.huangtag.app.ui.HuangTagAppRoot
import com.huangtag.app.ui.TagViewModel

class MainActivity : ComponentActivity() {
    private val viewModel: TagViewModel by viewModels()

    private val btStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                val st = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (st == BluetoothAdapter.STATE_ON) {
                    viewModel.onBluetoothStateChanged(true)
                } else if (st == BluetoothAdapter.STATE_OFF || st == BluetoothAdapter.STATE_TURNING_OFF) {
                    viewModel.onBluetoothStateChanged(false)
                }
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onPermissionsUpdated(hasRequiredBlePermissions())
    }

    private val enableBtLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshBluetoothState()
        if (hasRequiredBlePermissions()) {
            viewModel.onPermissionsUpdated(true)
        }
    }

    private val otaFilePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.startOtaFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
        )

        val filter = IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED)
        ContextCompat.registerReceiver(this, btStateReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val granted = hasRequiredBlePermissions()
        viewModel.onPermissionsUpdated(granted)
        if (!granted) {
            requestBlePermissions()
        }

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            val activeSeason by viewModel.activeSeason.collectAsState()
            val seasonPref by viewModel.seasonPreference.collectAsState()
            val effectsEnabled by viewModel.effectsEnabled.collectAsState()
            val manifestUrl by viewModel.manifestUrl.collectAsState()
            val updateState by viewModel.updateState.collectAsState()
            val updateDialogVisible by viewModel.updateDialogVisible.collectAsState()
            val inlineUpdateHint by viewModel.inlineUpdateHint.collectAsState()
            val guideVideoState by viewModel.guideVideoState.collectAsState()

            val view = LocalView.current
            LaunchedEffect(activeSeason) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = activeSeason.isLight
                controller.isAppearanceLightNavigationBars = activeSeason.isLight
            }

            val colorScheme = if (activeSeason.isLight) {
                lightColorScheme(
                    primary = Color(0xFFD45285),
                    secondary = Color(0xFF168A5E),
                    background = Color(0xFFFBF6F9),
                    surface = Color(0xFFFFFFFF),
                    onPrimary = Color.White,
                    onBackground = Color(0xFF17161D),
                    onSurface = Color(0xFF17161D),
                )
            } else {
                darkColorScheme(
                    primary = Color(0xFFE2E8F0),
                    secondary = Color(0xFF34D399),
                    background = Color(0xFF040508),
                    surface = Color(0xFF10131A),
                    onPrimary = Color.Black,
                    onBackground = Color.White,
                    onSurface = Color.White,
                )
            }

            MaterialTheme(colorScheme = colorScheme) {
                HuangTagAppRoot(
                    state = uiState,
                    season = activeSeason,
                    seasonPreference = seasonPref,
                    effectsEnabled = effectsEnabled,
                    manifestUrl = manifestUrl,
                    updateState = updateState,
                    updateDialogVisible = updateDialogVisible,
                    inlineUpdateHint = inlineUpdateHint,
                    guideVideoState = guideVideoState,
                    currentVersionName = viewModel.currentVersionName,
                    onSelectSeasonPreference = { viewModel.selectSeasonPreference(it) },
                    onToggleEffects = { viewModel.setEffectsEnabled(it) },
                    onManualCheckUpdate = { viewModel.checkCloudUpdate(isManual = true) },
                    onSaveManifestUrlAndCheck = { url ->
                        viewModel.updateManifestUrl(url)
                        viewModel.checkCloudUpdate(url = url, isManual = true)
                    },
                    onDownloadCloudUpdate = { viewModel.downloadCloudUpdate(it) },
                    onInstallCloudUpdate = { viewModel.installCloudUpdate(it) },
                    onDismissUpdateDialog = { viewModel.dismissUpdateDialog() },
                    onPrepareGuideVideo = { force -> viewModel.prepareGuideVideo(force) },
                    onRequestPermissions = {
                        viewModel.requestManualScanAfterAccess()
                        requestBlePermissions()
                    },
                    onEnableBluetooth = {
                        viewModel.requestManualScanAfterAccess()
                        try {
                            enableBtLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                        } catch (_: Exception) {
                            runCatching { startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)) }
                        }
                    },
                    onToggleScan = { viewModel.toggleScan() },
                    onHapticToggle = { viewModel.setHapticEnabled(it) },
                    onOpenTag = { addr, autoRing -> viewModel.openTagDetail(addr, autoRing) },
                    onCloseDetail = { viewModel.closeTagDetail() },
                    onReconnect = { viewModel.reconnectSelected() },
                    onSaveTagMeta = { addr, name, cat -> viewModel.saveTagMeta(addr, name, cat) },
                    onRemoveSavedTag = { viewModel.removeSavedTag(it) },
                    onToggleAutoRadar = { viewModel.toggleAutoRadarRinging() },
                    onSendBuzzerMode = { viewModel.sendBuzzerMode(it) },
                    onFrequencyChange = { hz, preview -> viewModel.setFrequencyHz(hz, preview) },
                    onRefreshTelemetry = { viewModel.refreshTelemetry() },
                    firmwareUrl = viewModel.firmwareUrl,
                    onCheckFirmware = viewModel::checkFirmware,
                    onConfirmFirmware = viewModel::confirmFirmware,
                    onPickOtaFirmware = {
                        try {
                            otaFilePickerLauncher.launch(arrayOf("application/octet-stream", "*/*"))
                        } catch (_: Exception) {
                            otaFilePickerLauncher.launch(arrayOf("*/*"))
                        }
                    },
                    onDismissOta = { viewModel.dismissOtaStatus() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSeason()
        viewModel.refreshBluetoothState()
        viewModel.onPermissionsUpdated(hasRequiredBlePermissions())
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            unregisterReceiver(btStateReceiver)
        } catch (_: Exception) {
        }
    }

    private fun requiredBlePermissions(): Array<String> {
        val list = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                list.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            list.add(Manifest.permission.ACCESS_FINE_LOCATION)
            list.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        return list.toTypedArray()
    }

    private fun hasRequiredBlePermissions(): Boolean {
        val mandatory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return mandatory.all { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestBlePermissions() {
        permissionLauncher.launch(requiredBlePermissions())
    }
}
