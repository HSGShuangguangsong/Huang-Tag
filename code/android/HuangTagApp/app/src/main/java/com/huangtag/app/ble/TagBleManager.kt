package com.huangtag.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.huangtag.app.data.BuzzerMode
import com.huangtag.app.data.ConnectionState
import com.huangtag.app.data.DiscoveredTag
import com.huangtag.app.data.OtaState
import com.huangtag.app.data.RadarZone
import com.huangtag.app.data.RssiRadarFilter
import com.huangtag.app.data.SavedTagRecord
import com.huangtag.app.data.SavedTagStore
import com.huangtag.app.data.TagCategory
import com.huangtag.app.data.TagProtocol
import com.huangtag.app.data.TagTelemetry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Huang-tag 全平台安卓 BLE 核心管理器。
 *
 * 深度兼容以下主流芯片与定制系统：
 * - 高通骁龙（小米/红米 HyperOS、荣耀 MagicOS、OPPO ColorOS、vivo OriginOS、一加、三星）
 * - 联发科天玑 Dimensity（解决扫描并发建链 GATT 133、写队列丢包与连接优先级兼容）
 * - 华为鸿蒙 HarmonyOS 2/3/4（兼容层定位开关检测、延迟服务发现、GATT 缓存刷新）
 * - 三星 Samsung One UI（主线程 connectGatt、防 30 秒 5 次扫描节流、GATT 缓存清理与自动重连）
 * - Android 8.0 (API 26) ~ Android 16 (API 36) 全版本读写 API 兼容
 */
@SuppressLint("MissingPermission")
class TagBleManager(private val context: Context) {

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter
    private val mainHandler = Handler(Looper.getMainLooper())
    private val savedStore = SavedTagStore(context)
    private val savedCache = ConcurrentHashMap<String, SavedTagRecord>()
    private val lastSavedPersistMs = ConcurrentHashMap<String, Long>()
    private val haptic = HapticRadarFeedback(context)
    private val notifier = TagNotifier(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val filtersByAddress = ConcurrentHashMap<String, RssiRadarFilter>()
    private val devicesByAddress = ConcurrentHashMap<String, BluetoothDevice>()
    private val tagMap = ConcurrentHashMap<String, DiscoveredTag>()

    // 防止 Android 7+/三星/澎湃 OS 触发“30 秒内启动超过 5 次扫描”的系统静默限流
    private val recentScanStarts = ArrayDeque<Long>()

    private val _tags = MutableStateFlow<List<DiscoveredTag>>(emptyList())
    val tags: StateFlow<List<DiscoveredTag>> = _tags.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _demoModeEnabled = MutableStateFlow(false)
    val demoModeEnabled: StateFlow<Boolean> = _demoModeEnabled.asStateFlow()

    private val _demoSimulatedRssi = MutableStateFlow(-68)
    val demoSimulatedRssi: StateFlow<Int> = _demoSimulatedRssi.asStateFlow()

    private val _hapticEnabled = MutableStateFlow(true)
    val hapticEnabled: StateFlow<Boolean> = _hapticEnabled.asStateFlow()

    private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _connectedAddress = MutableStateFlow<String?>(null)
    val connectedAddress: StateFlow<String?> = _connectedAddress.asStateFlow()

    private val _telemetry = MutableStateFlow<TagTelemetry?>(null)
    val telemetry: StateFlow<TagTelemetry?> = _telemetry.asStateFlow()

    private val _activeBuzzerMode = MutableStateFlow(BuzzerMode.OFF)
    val activeBuzzerMode: StateFlow<BuzzerMode> = _activeBuzzerMode.asStateFlow()

    private val _autoRadarRinging = MutableStateFlow(false)
    val autoRadarRinging: StateFlow<Boolean> = _autoRadarRinging.asStateFlow()

    private val _tunedFreqHz = MutableStateFlow(TagProtocol.DEFAULT_RESONANT_HZ)
    val tunedFreqHz: StateFlow<Int> = _tunedFreqHz.asStateFlow()

    private val _otaState = MutableStateFlow<OtaState>(OtaState.Idle)
    val otaState: StateFlow<OtaState> = _otaState.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val gattMutex = Mutex()
    private var activeGatt: BluetoothGatt? = null
    private var buzzerChar: BluetoothGattCharacteristic? = null
    private var telemetryChar: BluetoothGattCharacteristic? = null
    private var batteryChar: BluetoothGattCharacteristic? = null
    private var otaTriggerChar: BluetoothGattCharacteristic? = null
    private var rssiPollJob: Job? = null
    private var connectJob: Job? = null
    private var offlineSweepJob: Job? = null
    private var pendingAutoRingOnConnect = false
    private var connectRetryCount = 0
    private var lastAutoSentZone: RadarZone? = null
    private var lastRadarKeepAliveMs: Long = 0L
    private var pendingGattOp: CompletableDeferred<Boolean>? = null
    private var useSafeBalancedScan = false

    init {
        loadSavedOfflineTags()
        startOfflinePresenceSweeper()
    }

    private fun loadSavedOfflineTags() {
        val saved = savedStore.loadAll()
        savedCache.clear()
        savedCache.putAll(saved)
        for ((addr, rec) in saved) {
            if (!tagMap.containsKey(addr)) {
                tagMap[addr] = DiscoveredTag(
                    address = addr,
                    advertisedName = "HuangTag",
                    customName = rec.customName.ifBlank { null },
                    category = rec.category,
                    isSaved = true,
                    isOnline = false,
                    isDemo = false,
                    shortIdHex = rec.shortIdHex,
                    rawRssi = -99,
                    smoothedRssi = -99.0,
                    txPowerAt1m = -59,
                    estimatedMeters = 25.0,
                    radarZone = RadarZone.FAR,
                    batteryPercent = rec.lastBatteryPercent,
                    batteryMv = rec.lastBatteryMv,
                    isLowBattery = rec.lastBatteryPercent < 20,
                    isRinging = false,
                    otaReady = true,
                    lastSeenMs = rec.lastSeenMs,
                )
            }
        }
        publishSortedTags()
    }

    private fun startOfflinePresenceSweeper() {
        offlineSweepJob = scope.launch {
            while (isActive) {
                delay(5000L)
                val now = System.currentTimeMillis()
                var changed = false
                for ((addr, tag) in tagMap) {
                    if (tag.isDemo) continue
                    val connected = (addr == _connectedAddress.value && _connectionState.value == ConnectionState.CONNECTED)
                    val stale = !connected && (now - tag.lastSeenMs > 20_000L)
                    if (stale && tag.isOnline) {
                        tagMap[addr] = tag.copy(isOnline = false, isRinging = false)
                        changed = true
                    }
                }
                if (changed) publishSortedTags()
            }
        }
    }

    fun isBluetoothEnabled(): Boolean = adapter?.isEnabled == true

    /**
     * 检查在 Android 8~11 或华为鸿蒙 HarmonyOS 2/3/4 兼容层上是否需要打开系统“位置信息”开关。
     */
    fun isLocationToggleNeeded(): Boolean {
        val needsLocationForBle = Build.VERSION.SDK_INT <= Build.VERSION_CODES.R || isHarmonyOrHuaweiDevice()
        if (!needsLocationForBle) return false
        return try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                !lm.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                !lm.isProviderEnabled(LocationManager.GPS_PROVIDER) &&
                    !lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
            }
        } catch (_: Exception) {
            false
        }
    }

    fun setHapticEnabled(enabled: Boolean) {
        _hapticEnabled.value = enabled
    }

    /**
     * 模拟演示模式：在没有收到真实 PCB 板子前，立刻在手机上体验全部寻物、电量、倒车雷达震动与调频界面！
     */
    fun setDemoMode(enabled: Boolean) {
        _demoModeEnabled.value = enabled
        if (enabled) {
            val now = System.currentTimeMillis()
            val rssi = _demoSimulatedRssi.value
            val filter1 = filtersByAddress.getOrPut(DEMO_ADDR_KEYS) { RssiRadarFilter(alpha = 0.65) }
            val (s1, z1) = filter1.update(rssi)
            tagMap[DEMO_ADDR_KEYS] = DiscoveredTag(
                address = DEMO_ADDR_KEYS,
                advertisedName = "HuangTag",
                customName = "家门钥匙（演示）",
                category = TagCategory.KEYS,
                isSaved = true,
                isOnline = true,
                isDemo = true,
                shortIdHex = "D001",
                rawRssi = rssi,
                smoothedRssi = s1,
                txPowerAt1m = -59,
                estimatedMeters = TagProtocol.estimateDistanceMeters(s1, -59),
                radarZone = z1,
                batteryPercent = 88,
                batteryMv = 2965,
                isLowBattery = false,
                isRinging = false,
                otaReady = true,
                firmwareVersion = "1.0",
                lastSeenMs = now,
            )
            tagMap[DEMO_ADDR_BIKE] = DiscoveredTag(
                address = DEMO_ADDR_BIKE,
                advertisedName = "HuangTag",
                customName = "电动车钥匙（低电演示）",
                category = TagCategory.BAG,
                isSaved = true,
                isOnline = true,
                isDemo = true,
                shortIdHex = "D002",
                rawRssi = -82,
                smoothedRssi = -82.0,
                txPowerAt1m = -59,
                estimatedMeters = TagProtocol.estimateDistanceMeters(-82.0, -59),
                radarZone = RadarZone.FAR,
                batteryPercent = 16,
                batteryMv = 2610,
                isLowBattery = true,
                isRinging = false,
                otaReady = true,
                firmwareVersion = "1.0",
                lastSeenMs = now,
            )
            _statusMessage.value = "已开启无硬件演示模式，点开卡片可滑动距离体验倒车雷达与触觉震动"
        } else {
            if (_connectedAddress.value == DEMO_ADDR_KEYS || _connectedAddress.value == DEMO_ADDR_BIKE) {
                disconnect()
            }
            tagMap.remove(DEMO_ADDR_KEYS)
            tagMap.remove(DEMO_ADDR_BIKE)
            _statusMessage.value = null
        }
        publishSortedTags()
    }

    fun updateDemoSimulatedRssi(newRssi: Int) {
        val clamped = newRssi.coerceIn(-92, -40)
        _demoSimulatedRssi.value = clamped
        val addr = _connectedAddress.value?.takeIf { tagMap[it]?.isDemo == true } ?: DEMO_ADDR_KEYS
        val existing = tagMap[addr] ?: return
        val filter = filtersByAddress.getOrPut(addr) { RssiRadarFilter(alpha = 0.70) }
        val (smooth, zone) = filter.update(clamped)
        tagMap[addr] = existing.copy(
            rawRssi = clamped,
            smoothedRssi = smooth,
            estimatedMeters = TagProtocol.estimateDistanceMeters(smooth, existing.txPowerAt1m),
            radarZone = zone,
            lastSeenMs = System.currentTimeMillis(),
        )
        if (_autoRadarRinging.value && _connectedAddress.value == addr) {
            _activeBuzzerMode.value = zone.buzzerMode
            if (_hapticEnabled.value) haptic.pulseForZone(zone)
        }
        publishSortedTags()
    }

    fun startScan() {
        val bleAdapter = adapter
        if (bleAdapter == null || !bleAdapter.isEnabled) {
            _statusMessage.value = "请先在系统设置中打开蓝牙"
            return
        }
        val scanner = bleAdapter.bluetoothLeScanner ?: run {
            _statusMessage.value = "当前设备不支持低功耗蓝牙扫描"
            return
        }
        if (_isScanning.value) return

        // 防 Android 系统“30 秒内最多 5 次 startScan”静默限流（三星/天玑/小米均严格执行）
        val now = System.currentTimeMillis()
        synchronized(recentScanStarts) {
            while (recentScanStarts.isNotEmpty() && now - recentScanStarts.first() > 30_500L) {
                recentScanStarts.removeFirst()
            }
            if (recentScanStarts.size >= 4) {
                val waitMs = (30_600L - (now - recentScanStarts.first())).coerceIn(400L, 4000L)
                scope.launch {
                    delay(waitMs)
                    if (!_isScanning.value && _connectedAddress.value == null) {
                        startScan()
                    }
                }
                return
            }
            recentScanStarts.addLast(now)
        }

        if (isLocationToggleNeeded()) {
            _statusMessage.value = "当前系统（鸿蒙 / Android 11 及以下）扫描蓝牙请同时开启顶部「位置信息」开关"
        } else if (!_demoModeEnabled.value) {
            _statusMessage.value = null
        }

        val settings = buildCompatScanSettings(useSafeBalancedScan)
        try {
            scanner.startScan(null, settings, scanCallback)
            _isScanning.value = true
        } catch (_: SecurityException) {
            _statusMessage.value = "缺少蓝牙扫描权限，请先授权"
        } catch (e: Exception) {
            // 部分定制机不支持高级 ScanSettings 参数，自动回退最基础均衡模式重试
            if (!useSafeBalancedScan) {
                useSafeBalancedScan = true
                try {
                    scanner.startScan(null, buildCompatScanSettings(true), scanCallback)
                    _isScanning.value = true
                    return
                } catch (_: Exception) {
                }
            }
            _statusMessage.value = "启动扫描失败：${e.message}"
        }
    }

    private fun buildCompatScanSettings(safeFallback: Boolean): ScanSettings {
        val builder = ScanSettings.Builder()
            .setScanMode(if (safeFallback) ScanSettings.SCAN_MODE_BALANCED else ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0)
        if (!safeFallback) {
            try {
                builder.setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                builder.setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                builder.setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
            } catch (_: Exception) {
            }
        }
        return builder.build()
    }

    fun stopScan() {
        if (!_isScanning.value) return
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        } finally {
            _isScanning.value = false
        }
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            handleScanResult(result)
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            results.forEach { handleScanResult(it) }
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
            // 天玑/三星偶尔报 SCAN_FAILED_APPLICATION_REGISTRATION_FAILED(2) 或 FEATURE_UNSUPPORTED(4)，自动降级重试一次
            if (!useSafeBalancedScan && (errorCode == SCAN_FAILED_APPLICATION_REGISTRATION_FAILED ||
                    errorCode == SCAN_FAILED_FEATURE_UNSUPPORTED ||
                    errorCode == SCAN_FAILED_INTERNAL_ERROR)
            ) {
                useSafeBalancedScan = true
                scope.launch {
                    delay(600L)
                    startScan()
                }
                return
            }
            _statusMessage.value = "蓝牙扫描失败 (错误码 $errorCode)，请检查蓝牙与定位权限后重试"
        }
    }

    private fun handleScanResult(result: ScanResult) {
        val record = result.scanRecord ?: return
        val advName = record.deviceName ?: result.device.name ?: ""
        val mfgBytes = record.getManufacturerSpecificData(TagProtocol.MANUFACTURER_ID)
        val parsed = TagProtocol.parseManufacturerData(mfgBytes)

        if (parsed == null &&
            !advName.startsWith("HuangTag", ignoreCase = true) &&
            !advName.startsWith("Huang-tag", ignoreCase = true)
        ) {
            return
        }

        val addr = result.device.address.uppercase()
        devicesByAddress[addr] = result.device
        val filter = filtersByAddress.getOrPut(addr) { RssiRadarFilter() }
        val (smoothRssi, zone) = filter.update(result.rssi)
        val tx1m = parsed?.txPowerAt1m ?: -59
        val meters = TagProtocol.estimateDistanceMeters(smoothRssi, tx1m)
        val shortHex = parsed?.let { String.format(Locale.US, "%04X", it.shortId) }
            ?: addr.takeLast(5).replace(":", "")

        val savedRec = savedCache[addr]
        val existing = tagMap[addr]
        val pct = parsed?.batteryPercent ?: existing?.batteryPercent ?: 100
        val mv = parsed?.batteryMv ?: existing?.batteryMv ?: 3000
        val low = parsed?.isLowBattery ?: (pct < 20)
        val now = System.currentTimeMillis()

        val updated = DiscoveredTag(
            address = addr,
            advertisedName = advName.ifBlank { existing?.advertisedName ?: "Huang-tag" },
            customName = savedRec?.customName?.ifBlank { null } ?: existing?.customName,
            category = savedRec?.category ?: existing?.category ?: TagCategory.KEYS,
            isSaved = savedRec != null,
            isOnline = true,
            isDemo = false,
            shortIdHex = shortHex,
            rawRssi = result.rssi,
            smoothedRssi = smoothRssi,
            txPowerAt1m = tx1m,
            estimatedMeters = meters,
            radarZone = zone,
            batteryPercent = pct,
            batteryMv = mv,
            isLowBattery = low,
            isRinging = parsed?.isRinging ?: existing?.isRinging ?: false,
            otaReady = parsed?.otaReady ?: existing?.otaReady ?: true,
            firmwareVersion = existing?.firmwareVersion,
            lastSeenMs = now,
        )
        tagMap[addr] = updated

        // 节流持久化已收藏物品电量（每 30 秒或电量变化时写盘，省电不卡顿）
        if (savedRec != null) {
            val prevPersist = lastSavedPersistMs[addr] ?: 0L
            if (now - prevPersist > 30_000L || savedRec.lastBatteryPercent != pct) {
                val nextRec = savedRec.copy(
                    shortIdHex = shortHex,
                    lastBatteryPercent = pct,
                    lastBatteryMv = mv,
                    lastSeenMs = now,
                )
                savedCache[addr] = nextRec
                lastSavedPersistMs[addr] = now
                savedStore.upsert(nextRec)
            }
            if (low) {
                notifier.notifyLowBatteryOnce(addr, updated.displayName, pct, mv)
            }
        }
        publishSortedTags()
    }

    fun saveOrUpdateTagMeta(address: String, customName: String, category: TagCategory) {
        val addr = address.uppercase()
        val tag = tagMap[addr] ?: return
        if (!tag.isDemo) {
            val rec = SavedTagRecord(
                address = addr,
                customName = customName.trim(),
                category = category,
                shortIdHex = tag.shortIdHex,
                lastBatteryPercent = tag.batteryPercent,
                lastBatteryMv = tag.batteryMv,
                lastSeenMs = tag.lastSeenMs,
            )
            savedCache[addr] = rec
            lastSavedPersistMs[addr] = System.currentTimeMillis()
            savedStore.upsert(rec)
        }
        tagMap[addr] = tag.copy(
            customName = customName.trim().ifBlank { null },
            category = category,
            isSaved = true,
        )
        publishSortedTags()
    }

    fun removeSavedTag(address: String) {
        val addr = address.uppercase()
        savedCache.remove(addr)
        lastSavedPersistMs.remove(addr)
        savedStore.remove(addr)
        val tag = tagMap[addr] ?: return
        if (!tag.isOnline) {
            tagMap.remove(addr)
        } else {
            tagMap[addr] = tag.copy(isSaved = false, customName = null)
        }
        publishSortedTags()
    }

    fun connect(address: String, autoStartRadarRing: Boolean = false) {
        val addr = address.uppercase()
        val tag = tagMap[addr]
        if (tag?.isDemo == true) {
            disconnect()
            _connectedAddress.value = addr
            _connectionState.value = ConnectionState.CONNECTED
            _telemetry.value = TagTelemetry(
                batteryMv = tag.batteryMv,
                batteryPercent = tag.batteryPercent,
                buzzerMode = BuzzerMode.OFF,
                resonantFreqHz = _tunedFreqHz.value,
                firmwareVersion = "1.0-demo",
            )
            if (autoStartRadarRing) setAutoRadarRinging(true)
            return
        }

        val device = devicesByAddress[addr] ?: try {
            adapter?.getRemoteDevice(addr)
        } catch (_: Exception) {
            null
        } ?: run {
            _statusMessage.value = "设备当前离线，靠近后自动上线再连接"
            return
        }

        if (_connectedAddress.value == addr && _connectionState.value == ConnectionState.CONNECTED) {
            if (autoStartRadarRing) setAutoRadarRinging(true)
            return
        }

        disconnect()
        pendingAutoRingOnConnect = autoStartRadarRing
        connectRetryCount = 0
        _connectedAddress.value = addr
        _connectionState.value = ConnectionState.CONNECTING
        _statusMessage.value = null
        lastAutoSentZone = null

        // 天玑 / 三星 / 鸿蒙关键适配：建链前先短暂暂停高占空比扫描 160ms，再在主线程发起 TRANSPORT_LE 连接，大幅消灭 GATT 133 错误
        connectJob = scope.launch {
            val wasScanning = _isScanning.value
            if (wasScanning) {
                stopScan()
                delay(160L)
            }
            initiateGattConnectOnMain(device)
        }
    }

    private suspend fun initiateGattConnectOnMain(device: BluetoothDevice) {
        withContext(Dispatchers.Main) {
            try {
                activeGatt = device.connectGatt(
                    context,
                    false,
                    gattCallback,
                    BluetoothDevice.TRANSPORT_LE,
                )
            } catch (_: SecurityException) {
                _connectionState.value = ConnectionState.DISCONNECTED
                _statusMessage.value = "缺少蓝牙连接权限 (BLUETOOTH_CONNECT)"
            } catch (e: Exception) {
                _connectionState.value = ConnectionState.DISCONNECTED
                _statusMessage.value = "蓝牙连接异常：${e.message}"
            }
        }
    }

    fun disconnect() {
        connectJob?.cancel()
        connectJob = null
        rssiPollJob?.cancel()
        rssiPollJob = null
        pendingAutoRingOnConnect = false
        connectRetryCount = 0
        _autoRadarRinging.value = false
        _activeBuzzerMode.value = BuzzerMode.OFF
        lastAutoSentZone = null
        buzzerChar = null
        telemetryChar = null
        batteryChar = null
        otaTriggerChar = null
        pendingGattOp?.complete(false)
        pendingGattOp = null
        val gattToClose = activeGatt
        activeGatt = null
        if (gattToClose != null) {
            mainHandler.post {
                try {
                    gattToClose.disconnect()
                    gattToClose.close()
                } catch (_: Exception) {
                }
            }
        }
        _connectedAddress.value = null
        _connectionState.value = ConnectionState.DISCONNECTED
    }

    fun setAutoRadarRinging(enabled: Boolean) {
        _autoRadarRinging.value = enabled
        lastAutoSentZone = null
        val addr = _connectedAddress.value
        val tag = addr?.let { tagMap[it] }
        if (!enabled) {
            sendBuzzerMode(BuzzerMode.OFF)
            return
        }
        val zone = tag?.radarZone ?: RadarZone.MEDIUM
        lastAutoSentZone = zone
        lastRadarKeepAliveMs = System.currentTimeMillis()
        if (tag?.isDemo == true) {
            _activeBuzzerMode.value = zone.buzzerMode
            tagMap[addr] = tag.copy(isRinging = true)
            if (_hapticEnabled.value) haptic.pulseForZone(zone)
            publishSortedTags()
            return
        }
        sendBuzzerMode(zone.buzzerMode)
    }

    fun sendBuzzerMode(mode: BuzzerMode, timeoutSec: Int = TagProtocol.DEFAULT_RING_TIMEOUT_SEC) {
        if (mode != BuzzerMode.SLOW && mode != BuzzerMode.MEDIUM &&
            mode != BuzzerMode.FAST && mode != BuzzerMode.RAPID
        ) {
            _autoRadarRinging.value = false
        }
        val addr = _connectedAddress.value
        val tag = addr?.let { tagMap[it] }
        if (tag?.isDemo == true) {
            _activeBuzzerMode.value = if (mode == BuzzerMode.SINGLE_CHIRP) BuzzerMode.OFF else mode
            tagMap[addr] = tag.copy(isRinging = mode != BuzzerMode.OFF && mode != BuzzerMode.SINGLE_CHIRP)
            if (_hapticEnabled.value && mode != BuzzerMode.OFF) haptic.pulseForZone(RadarZone.IMMEDIATE)
            publishSortedTags()
            return
        }

        val freq = _tunedFreqHz.value
        scope.launch {
            val ok = writeCharacteristicQueued(
                buzzerChar,
                TagProtocol.encodeBuzzerCommand(mode, timeoutSec, freq),
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
            )
            if (ok) {
                _activeBuzzerMode.value = if (mode == BuzzerMode.SINGLE_CHIRP) BuzzerMode.OFF else mode
                addr?.let { a ->
                    tagMap[a]?.let {
                        tagMap[a] = it.copy(isRinging = mode != BuzzerMode.OFF && mode != BuzzerMode.SINGLE_CHIRP)
                        publishSortedTags()
                    }
                }
            }
        }
    }

    fun updateTunedFrequency(freqHz: Int, previewChirp: Boolean = false) {
        val clamped = freqHz.coerceIn(TagProtocol.MIN_FREQ_HZ, TagProtocol.MAX_FREQ_HZ)
        _tunedFreqHz.value = clamped
        if (previewChirp && _connectionState.value == ConnectionState.CONNECTED) {
            sendBuzzerMode(BuzzerMode.SINGLE_CHIRP, timeoutSec = 5)
        }
    }

    fun refreshTelemetry() {
        val addr = _connectedAddress.value
        if (addr != null && tagMap[addr]?.isDemo == true) return
        scope.launch {
            val gatt = activeGatt ?: return@launch
            val ch = telemetryChar ?: return@launch
            gattMutex.withLock {
                val waiter = CompletableDeferred<Boolean>()
                pendingGattOp = waiter
                gatt.readCharacteristic(ch)
                withTimeoutOrNull(2500) { waiter.await() }
            }
        }
    }

    fun startOtaUpgrade(firmwareBytes: ByteArray) {
        if (_otaState.value is OtaState.InProgress) return
        val addr = _connectedAddress.value
        if (addr != null && tagMap[addr]?.isDemo == true) {
            scope.launch {
                val stages = listOf(
                    "1/5 [演示] 通知 Tag 进入蓝牙 OTA 模式..." to 0.15f,
                    "2/5 [演示] 连接 HuangTag-OTA (0xFEE0)..." to 0.35f,
                    "3/5 [演示] 擦除 ImageB 备份分区..." to 0.55f,
                    "4/5 [演示] 蓝牙分片写入固件 (${firmwareBytes.size / 1024} KB)..." to 0.85f,
                    "5/5 [演示] 校验 Flash 并重启生效..." to 1.00f,
                )
                for ((msg, prog) in stages) {
                    _otaState.value = OtaState.InProgress(msg, prog)
                    delay(550L)
                }
                _otaState.value = OtaState.Success("演示模式 OTA 流程完成！接入真实 CH592F 后即会真实无线刷写。")
            }
            return
        }

        scope.launch {
            stopScan()
            val controller = WchOtaController(context, adapter)
            controller.runOtaUpgrade(
                firmwareBytes = firmwareBytes,
                triggerTagIntoOta = {
                    val sent = writeCharacteristicQueued(
                        otaTriggerChar,
                        TagProtocol.OTA_TRIGGER_MAGIC,
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
                    )
                    if (sent) {
                        delay(280)
                        disconnect()
                    }
                    sent
                },
                onState = { st ->
                    _otaState.value = st
                    when (st) {
                        is OtaState.Success -> notifier.notifyOtaResult(true, st.message)
                        is OtaState.Error -> notifier.notifyOtaResult(false, st.message)
                        else -> Unit
                    }
                },
            )
        }
    }

    fun clearOtaState() {
        _otaState.value = OtaState.Idle
    }

    private suspend fun writeCharacteristicQueued(
        characteristic: BluetoothGattCharacteristic?,
        payload: ByteArray,
        writeType: Int,
    ): Boolean {
        val gatt = activeGatt ?: return false
        val ch = characteristic ?: return false
        return gattMutex.withLock {
            val waiter = CompletableDeferred<Boolean>()
            pendingGattOp = waiter
            val started = WchOtaController.writeCompat(gatt, ch, payload, writeType)
            if (!started) {
                pendingGattOp = null
                return@withLock false
            }
            withTimeoutOrNull(3000) { waiter.await() } ?: false
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connectRetryCount = 0
                _connectionState.value = ConnectionState.CONNECTED
                // 延迟 280ms 再发现服务并提升连接优先级，解决三星 One UI / 鸿蒙 / 天玑偶发空服务表问题
                scope.launch {
                    delay(280L)
                    if (activeGatt == gatt && _connectionState.value == ConnectionState.CONNECTED) {
                        try {
                            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                        } catch (_: Exception) {
                        }
                        mainHandler.post {
                            try {
                                gatt.discoverServices()
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
            } else {
                rssiPollJob?.cancel()
                pendingGattOp?.complete(false)
                val targetAddr = _connectedAddress.value
                val shouldRetry = targetAddr != null &&
                    _connectionState.value == ConnectionState.CONNECTING &&
                    connectRetryCount < MAX_CONNECT_RETRIES &&
                    (status == 133 || status == 62 || status == 257 || status == 8 || status == 22 || status == 19)

                if (activeGatt == gatt) {
                    WchOtaController.refreshGattCacheCompat(gatt)
                    mainHandler.post {
                        try {
                            gatt.close()
                        } catch (_: Exception) {
                        }
                    }
                    activeGatt = null
                }

                if (shouldRetry && targetAddr != null) {
                    connectRetryCount++
                    val device = devicesByAddress[targetAddr] ?: adapter?.getRemoteDevice(targetAddr)
                    if (device != null) {
                        connectJob = scope.launch {
                            delay(480L * connectRetryCount)
                            if (_connectedAddress.value == targetAddr) {
                                initiateGattConnectOnMain(device)
                            }
                        }
                        return
                    }
                }

                pendingAutoRingOnConnect = false
                _autoRadarRinging.value = false
                _activeBuzzerMode.value = BuzzerMode.OFF
                _connectionState.value = ConnectionState.DISCONNECTED
                if (status != BluetoothGatt.GATT_SUCCESS && targetAddr != null) {
                    _statusMessage.value = "连接已断开 (状态码 $status)，靠近设备后点击刷新重试"
                }
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val tagSvc = gatt.getService(TagProtocol.TAG_SERVICE_UUID)
            if (tagSvc == null && connectRetryCount < 1) {
                // 三星/小米偶发旧 GATT 缓存导致找不到自定义 0xFF10 服务：强制清缓存并重新发现一次
                connectRetryCount++
                WchOtaController.refreshGattCacheCompat(gatt)
                scope.launch {
                    delay(450L)
                    if (activeGatt == gatt) {
                        mainHandler.post {
                            try {
                                gatt.discoverServices()
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
                return
            }

            buzzerChar = tagSvc?.getCharacteristic(TagProtocol.BUZZER_CTRL_CHAR_UUID)
            telemetryChar = tagSvc?.getCharacteristic(TagProtocol.TELEMETRY_CHAR_UUID)
            otaTriggerChar = tagSvc?.getCharacteristic(TagProtocol.OTA_TRIGGER_CHAR_UUID)
            batteryChar = gatt.getService(TagProtocol.BATTERY_SERVICE_UUID)
                ?.getCharacteristic(TagProtocol.BATTERY_LEVEL_CHAR_UUID)

            scope.launch {
                telemetryChar?.let { ch ->
                    gatt.setCharacteristicNotification(ch, true)
                    ch.getDescriptor(TagProtocol.CCCD_UUID)?.let { cccd ->
                        gattMutex.withLock {
                            val w = CompletableDeferred<Boolean>()
                            pendingGattOp = w
                            WchOtaController.writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                            withTimeoutOrNull(2000) { w.await() }
                        }
                    }
                    refreshTelemetry()
                }
                if (pendingAutoRingOnConnect) {
                    pendingAutoRingOnConnect = false
                    setAutoRadarRinging(true)
                }
                startRssiPolling(gatt)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            pendingGattOp?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            pendingGattOp?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                handleCharacteristicData(gatt.device.address.uppercase(), characteristic, value)
            }
            pendingGattOp?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                @Suppress("DEPRECATION")
                handleCharacteristicData(gatt.device.address.uppercase(), characteristic, characteristic.value ?: ByteArray(0))
            }
            pendingGattOp?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            handleCharacteristicData(gatt.device.address.uppercase(), characteristic, value)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            @Suppress("DEPRECATION")
            handleCharacteristicData(gatt.device.address.uppercase(), characteristic, characteristic.value ?: ByteArray(0))
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return
            val addr = gatt.device.address.uppercase()
            val filter = filtersByAddress.getOrPut(addr) { RssiRadarFilter() }
            val (smoothRssi, zone) = filter.update(rssi)
            val existing = tagMap[addr]
            val tx1m = existing?.txPowerAt1m ?: -59
            val meters = TagProtocol.estimateDistanceMeters(smoothRssi, tx1m)
            if (existing != null) {
                tagMap[addr] = existing.copy(
                    isOnline = true,
                    rawRssi = rssi,
                    smoothedRssi = smoothRssi,
                    estimatedMeters = meters,
                    radarZone = zone,
                    lastSeenMs = System.currentTimeMillis(),
                )
                publishSortedTags()
            }

            if (_hapticEnabled.value && _connectedAddress.value == addr) {
                haptic.pulseForZone(zone)
            }

            if (_autoRadarRinging.value) {
                val now = System.currentTimeMillis()
                val needKeepAlive = now - lastRadarKeepAliveMs > 20_000L
                if (zone != lastAutoSentZone || needKeepAlive) {
                    lastAutoSentZone = zone
                    lastRadarKeepAliveMs = now
                    sendBuzzerMode(zone.buzzerMode)
                }
            }
        }
    }

    private fun handleCharacteristicData(
        address: String,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        when (characteristic.uuid) {
            TagProtocol.TELEMETRY_CHAR_UUID -> {
                val tel = TagProtocol.parseTelemetry(value) ?: return
                _telemetry.value = tel
                _activeBuzzerMode.value = tel.buzzerMode
                _tunedFreqHz.value = tel.resonantFreqHz
                tagMap[address]?.let {
                    tagMap[address] = it.copy(
                        isOnline = true,
                        batteryMv = tel.batteryMv,
                        batteryPercent = tel.batteryPercent,
                        isLowBattery = tel.batteryPercent < 20,
                        isRinging = tel.buzzerMode != BuzzerMode.OFF,
                        firmwareVersion = tel.firmwareVersion,
                        lastSeenMs = System.currentTimeMillis(),
                    )
                    publishSortedTags()
                }
            }
            TagProtocol.BATTERY_LEVEL_CHAR_UUID -> {
                val pct = value.firstOrNull()?.toInt()?.and(0xFF)?.coerceIn(0, 100) ?: return
                tagMap[address]?.let {
                    tagMap[address] = it.copy(batteryPercent = pct, isLowBattery = pct < 20)
                    publishSortedTags()
                }
            }
        }
    }

    private fun startRssiPolling(gatt: BluetoothGatt) {
        rssiPollJob?.cancel()
        rssiPollJob = scope.launch {
            while (isActive && _connectionState.value == ConnectionState.CONNECTED) {
                try {
                    gatt.readRemoteRssi()
                } catch (_: Exception) {
                }
                delay(450L)
            }
        }
    }

    private fun publishSortedTags() {
        _tags.value = tagMap.values.sortedWith(
            compareByDescending<DiscoveredTag> { it.address == _connectedAddress.value }
                .thenByDescending { it.isOnline }
                .thenByDescending { it.isSaved }
                .thenByDescending { it.smoothedRssi }
        )
    }

    fun release() {
        offlineSweepJob?.cancel()
        stopScan()
        disconnect()
        scope.cancel()
    }

    companion object {
        const val DEMO_ADDR_KEYS = "DE:00:00:00:00:01"
        const val DEMO_ADDR_BIKE = "DE:00:00:00:00:02"
        private const val MAX_CONNECT_RETRIES = 2

        /** 识别华为鸿蒙 HarmonyOS 2/3/4 或 EMUI 设备 */
        fun isHarmonyOrHuaweiDevice(): Boolean {
            val mfg = Build.MANUFACTURER.orEmpty()
            val brand = Build.BRAND.orEmpty()
            if (mfg.equals("HUAWEI", ignoreCase = true) || brand.equals("HUAWEI", ignoreCase = true)) {
                return true
            }
            return try {
                val cls = Class.forName("com.huawei.system.BuildEx")
                val method = cls.getMethod("getOsBrand")
                "harmony".equals(method.invoke(cls)?.toString(), ignoreCase = true)
            } catch (_: Exception) {
                false
            }
        }
    }
}
