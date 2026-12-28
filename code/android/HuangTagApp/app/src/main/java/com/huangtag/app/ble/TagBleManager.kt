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
import android.os.ParcelUuid
import com.huangtag.app.data.BuzzerMode
import com.huangtag.app.data.FirmwareBundle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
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

/** All normal GATT calls and callbacks share the main looper. File/network I/O runs separately. */
@SuppressLint("MissingPermission")
class TagBleManager(private val context: Context) {

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter
    private val mainHandler = Handler(Looper.getMainLooper())
    private val savedStore = SavedTagStore(context)
    private val savedCache = ConcurrentHashMap<String, SavedTagRecord>()
    private val lastSavedPersistMs = ConcurrentHashMap<String, Long>()
    private val tuning = context.getSharedPreferences("tag_tuning", Context.MODE_PRIVATE)
    private val haptic = HapticRadarFeedback(context)
    private val notifier = TagNotifier(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val filtersByAddress = ConcurrentHashMap<String, RssiRadarFilter>()
    private val devicesByAddress = ConcurrentHashMap<String, BluetoothDevice>()
    private val tagMap = ConcurrentHashMap<String, DiscoveredTag>()

    // 防止 Android 7+/三星/澎湃 OS 触发“30 秒内启动超过 5 次扫描”的系统静默限流
    private val recentScanStarts = ArrayDeque<Long>()

    private val _tags = MutableStateFlow<List<DiscoveredTag>>(emptyList())
    val tags: StateFlow<List<DiscoveredTag>> = _tags.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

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
    private var otaTriggerChar: BluetoothGattCharacteristic? = null
    private var aliasChar: BluetoothGattCharacteristic? = null
    private var rssiPollJob: Job? = null
    private var connectJob: Job? = null
    private var bgSyncJob: Job? = null
    private val pendingBgSyncQueue = ArrayDeque<String>()
    private val lastAutoSyncAttemptMs = ConcurrentHashMap<String, Long>()
    private var offlineSweepJob: Job? = null
    private var pendingAutoRingOnConnect = false
    private var lastFrequency: Int? = null
    private var connectRetryCount = 0
    private var lastAutoSentZone: RadarZone? = null
    private var lastRadarKeepAliveMs: Long = 0L
    private enum class Op { SUBSCRIBE, READ, READ_ALIAS, WRITE_ALIAS, RING, TRIGGER, RSSI }
    private var pendingOp: Op? = null
    private var pendingGattOp: CompletableDeferred<Boolean>? = null
    private var ringTimer: Job? = null
    private var connectionDeadline: Job? = null
    private var prepareJob: Job? = null
    private var staged: Pair<String, FirmwareBundle>? = null
    private val upgrading get() = _otaState.value is OtaState.InProgress
    private var useSafeBalancedScan = false

    init {
        loadSavedOfflineTags()
        startOfflinePresenceSweeper()
    }

    private fun loadSavedOfflineTags() {
        val saved = savedStore.loadAll()
        savedCache.clear()
        for ((addr, rec) in saved) {
            // 自动清理旧版本可能残留的虚拟演示地址，确保未连接硬件时列表纯净为空
            if (addr in LEGACY_DEMO_ADDRESSES) {
                savedStore.remove(addr)
                continue
            }
            savedCache[addr] = rec
            if (!tagMap.containsKey(addr)) {
                tagMap[addr] = DiscoveredTag(
                    address = addr,
                    advertisedName = "HuangTag",
                    customName = rec.customName.ifBlank { null },
                    category = rec.category,
                    isSaved = true,
                    isOnline = false,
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
                    hardwareSynced = !rec.pendingHardwareSync && rec.customName.isNotBlank(),
                    pendingHardwareSync = rec.pendingHardwareSync,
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

    fun isBluetoothEnabled(): Boolean = runCatching { adapter?.isEnabled == true }.getOrDefault(false)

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

    fun startScan() {
        if (upgrading || _connectedAddress.value != null) return
        val bleAdapter = adapter
        if (bleAdapter == null || !isBluetoothEnabled()) {
            _statusMessage.value = "请先在系统设置中打开蓝牙"
            return
        }
        val scanner = bleAdapter.bluetoothLeScanner ?: run {
            _statusMessage.value = "当前设备不支持低功耗蓝牙扫描"
            return
        }
        if (_isScanning.value) return

        val now = System.currentTimeMillis()
        synchronized(recentScanStarts) {
            while (recentScanStarts.isNotEmpty() && now - recentScanStarts.first() > 30_500L) {
                recentScanStarts.removeFirst()
            }
            if (recentScanStarts.size >= 4) {
                val waitMs = (30_600L - (now - recentScanStarts.first())).coerceIn(400L, 4000L)
                scope.launch {
                    delay(waitMs)
                    if (!_isScanning.value && _connectedAddress.value == null && !upgrading) {
                        startScan()
                    }
                }
                return
            }
            recentScanStarts.addLast(now)
        }

        _statusMessage.value = if (isLocationToggleNeeded()) {
            "当前系统（鸿蒙 / Android 11 及以下）扫描蓝牙请同时开启顶部「位置信息」开关"
        } else {
            null
        }

        val settings = buildCompatScanSettings(useSafeBalancedScan)
        try {
            scanner.startScan(null, settings, scanCallback)
            _isScanning.value = true
        } catch (_: SecurityException) {
            _statusMessage.value = "缺少蓝牙扫描权限，请先授权"
        } catch (e: Exception) {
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
        if (!_isScanning.value || upgrading || _connectedAddress.value != null) return
        // A bootloader uses an HO frame, never list it as a normal tag even if its name is cached.
        val parsed = TagProtocol.parseManufacturerData(
            record.getManufacturerSpecificData(TagProtocol.MANUFACTURER_ID)
        ) ?: return
        if (parsed.protocolVersion != TagProtocol.PROTOCOL_VERSION) return
        val advName = record.deviceName.orEmpty()

        val addr = result.device.address.uppercase()
        devicesByAddress[addr] = result.device
        val filter = filtersByAddress.getOrPut(addr) { RssiRadarFilter() }
        val (smoothRssi, zone) = filter.update(result.rssi)
        val tx1m = parsed.txPowerAt1m
        val meters = TagProtocol.estimateDistanceMeters(smoothRssi, tx1m)
        val shortHex = String.format(Locale.US, "%04X", parsed.shortId)

        val savedRec = savedCache[addr]
        val existing = tagMap[addr]
        val pct = parsed.batteryPercent
        val mv = parsed.batteryMv
        val low = parsed.isLowBattery
        val now = System.currentTimeMillis()
        val hwMeta = TagProtocol.parseHardwareAlias(
            record.getServiceData(ParcelUuid(TagProtocol.TAG_SERVICE_UUID))
        )
        val hasPendingLocal = savedRec?.pendingHardwareSync == true
        val resolvedName = when {
            hasPendingLocal -> savedRec?.customName?.ifBlank { null }
            hwMeta != null -> hwMeta.name
            else -> savedRec?.customName?.ifBlank { null } ?: existing?.customName
        }
        val resolvedCategory = when {
            hasPendingLocal -> savedRec?.category ?: TagCategory.KEYS
            hwMeta != null -> hwMeta.category
            else -> savedRec?.category ?: existing?.category ?: TagCategory.KEYS
        }
        val hwSynced = !hasPendingLocal && (hwMeta != null || existing?.hardwareSynced == true)

        val updated = DiscoveredTag(
            address = addr,
            advertisedName = advName.ifBlank { existing?.advertisedName ?: "Huang-Tag" },
            customName = resolvedName,
            category = resolvedCategory,
            isSaved = savedRec != null,
            isOnline = true,
            shortIdHex = shortHex,
            rawRssi = result.rssi,
            smoothedRssi = smoothRssi,
            txPowerAt1m = tx1m,
            estimatedMeters = meters,
            radarZone = zone,
            batteryPercent = pct,
            batteryMv = mv,
            isLowBattery = low,
            isRinging = parsed.isRinging,
            otaReady = parsed.otaReady,
            firmwareVersion = existing?.firmwareVersion,
            hardwareSynced = hwSynced,
            pendingHardwareSync = hasPendingLocal,
            lastSeenMs = now,
        )
        tagMap[addr] = updated

        if (savedRec != null) {
            val aliasChangedFromHw = !hasPendingLocal && hwMeta != null &&
                (savedRec.customName != (hwMeta.name ?: "") || savedRec.category != hwMeta.category)
            val prevPersist = lastSavedPersistMs[addr] ?: 0L
            if (aliasChangedFromHw || now - prevPersist > 30_000L || savedRec.lastBatteryPercent != pct) {
                val nextRec = savedRec.copy(
                    customName = if (aliasChangedFromHw) (hwMeta?.name ?: "") else savedRec.customName,
                    category = if (aliasChangedFromHw) (hwMeta?.category ?: savedRec.category) else savedRec.category,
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
        // 离线时改过的名称/分类，只要标签重新上线进入扫描范围，就自动静默补写进硬件。
        if (hasPendingLocal && !upgrading && _connectedAddress.value == null) {
            val lastTry = lastAutoSyncAttemptMs[addr] ?: 0L
            if (now - lastTry >= AUTO_SYNC_RETRY_COOLDOWN_MS) {
                enqueueBackgroundAliasSync(addr, immediate = false)
            }
        }
    }

    fun saveOrUpdateTagMeta(address: String, customName: String, category: TagCategory) {
        val addr = address.uppercase()
        val tag = tagMap[addr] ?: return
        val cleanName = TagProtocol.trimToMaxUtf8Bytes(customName)
        val rec = SavedTagRecord(
            address = addr,
            customName = cleanName,
            category = category,
            shortIdHex = tag.shortIdHex,
            lastBatteryPercent = tag.batteryPercent,
            lastBatteryMv = tag.batteryMv,
            lastSeenMs = tag.lastSeenMs,
            pendingHardwareSync = true,
        )
        savedCache[addr] = rec
        lastSavedPersistMs[addr] = System.currentTimeMillis()
        savedStore.upsert(rec)
        tagMap[addr] = tag.copy(
            customName = cleanName.ifBlank { null },
            category = category,
            isSaved = true,
            hardwareSynced = false,
            pendingHardwareSync = true,
        )
        publishSortedTags()

        val label = cleanName.ifBlank { category.label }
        val connectedGatt = activeGatt
        if (_connectedAddress.value == addr && _connectionState.value == ConnectionState.CONNECTED && connectedGatt != null) {
            val ch = aliasChar
            if (ch == null) {
                _statusMessage.value = "已保存本地备注「$label」；将标签固件升级至 1.3 及以上版本后即可同步写入硬件"
                return
            }
            scope.launch {
                val ok = writeAliasToConnected(connectedGatt, ch, addr, cleanName, category)
                if (ok) {
                    _statusMessage.value = "已写入硬件标签「$label」，其他手机靠近即可同步显示"
                } else if (activeGatt === connectedGatt) {
                    _statusMessage.value = "已保存本地备注，稍后重连时将自动同步写入硬件"
                }
            }
        } else if (!upgrading && _connectedAddress.value == null && tag.isOnline) {
            enqueueBackgroundAliasSync(addr, immediate = true)
        } else {
            _statusMessage.value = "已保存本地备注「$label」，靠近扫描或下次连接时将自动写入硬件"
        }
    }

    private suspend fun writeAliasToConnected(
        gatt: BluetoothGatt,
        ch: BluetoothGattCharacteristic,
        addr: String,
        cleanName: String,
        category: TagCategory,
    ): Boolean {
        val payload = TagProtocol.encodeHardwareAlias(cleanName, category)
        val ok = writeCharacteristicQueued(gatt, ch, Op.WRITE_ALIAS, payload)
        if (ok) {
            markAliasSynced(addr, cleanName, category)
        }
        return ok
    }

    private fun markAliasSynced(addr: String, cleanName: String, category: TagCategory) {
        savedCache[addr]?.let { prev ->
            if (prev.customName == cleanName && prev.category == category) {
                val cleared = prev.copy(pendingHardwareSync = false)
                savedCache[addr] = cleared
                savedStore.upsert(cleared)
            }
        }
        tagMap[addr]?.let { cur ->
            tagMap[addr] = cur.copy(
                customName = cleanName.ifBlank { null },
                category = category,
                hardwareSynced = true,
                pendingHardwareSync = false,
            )
            publishSortedTags()
        }
    }

    private fun applyHardwareAliasFromTag(addr: String, data: ByteArray) {
        val hw = TagProtocol.parseHardwareAlias(data) ?: return
        val saved = savedCache[addr]
        if (saved?.pendingHardwareSync == true) return
        val tag = tagMap[addr] ?: return
        val nextName = hw.name
        val nextCat = hw.category
        val shouldAutoSave = saved == null && (!nextName.isNullOrBlank() || nextCat != TagCategory.KEYS)
        val now = System.currentTimeMillis()
        val nextRec = when {
            saved != null -> saved.copy(
                customName = nextName ?: "",
                category = nextCat,
                shortIdHex = tag.shortIdHex.ifBlank { saved.shortIdHex },
                lastBatteryPercent = tag.batteryPercent,
                lastBatteryMv = tag.batteryMv,
                lastSeenMs = now,
                pendingHardwareSync = false,
            )
            shouldAutoSave -> SavedTagRecord(
                address = addr,
                customName = nextName ?: "",
                category = nextCat,
                shortIdHex = tag.shortIdHex,
                lastBatteryPercent = tag.batteryPercent,
                lastBatteryMv = tag.batteryMv,
                lastSeenMs = now,
                pendingHardwareSync = false,
            )
            else -> null
        }
        if (nextRec != null) {
            savedCache[addr] = nextRec
            lastSavedPersistMs[addr] = now
            savedStore.upsert(nextRec)
        }
        tagMap[addr] = tag.copy(
            customName = nextName,
            category = nextCat,
            isSaved = nextRec != null || tag.isSaved,
            hardwareSynced = true,
            pendingHardwareSync = false,
        )
        publishSortedTags()
    }

    /**
     * 串行后台同步队列：支持连续重命名 C、D 等多块标签，以及离线改名后靠近上线自动补写，
     * 逐块短连接写入 0xFF14 并优雅断开，不取消前一块板的写入任务。
     */
    private fun enqueueBackgroundAliasSync(addr: String, immediate: Boolean) {
        if (immediate) {
            lastAutoSyncAttemptMs.remove(addr)
        }
        synchronized(pendingBgSyncQueue) {
            if (!pendingBgSyncQueue.contains(addr)) {
                pendingBgSyncQueue.addLast(addr)
            }
        }
        if (bgSyncJob?.isActive == true) return
        bgSyncJob = scope.launch {
            drainBackgroundAliasSyncQueue()
        }
    }

    private suspend fun CoroutineScope.drainBackgroundAliasSyncQueue() {
        val wasScanning = _isScanning.value
        var stoppedForBatch = false
        try {
            while (isActive && !upgrading && _connectedAddress.value == null) {
                val addr = synchronized(pendingBgSyncQueue) {
                    if (pendingBgSyncQueue.isEmpty()) null else pendingBgSyncQueue.removeFirst()
                } ?: break

                val rec = savedCache[addr] ?: continue
                if (!rec.pendingHardwareSync) continue
                val tag = tagMap[addr]
                if (tag?.isOnline != true) continue
                val device = devicesByAddress[addr]
                    ?: runCatching { adapter?.getRemoteDevice(addr) }.getOrNull()
                    ?: continue

                if (!stoppedForBatch && wasScanning) {
                    stopScan()
                    stoppedForBatch = true
                    delay(140L)
                }
                if (_connectedAddress.value != null || upgrading) break

                val label = rec.customName.ifBlank { rec.category.label }
                lastAutoSyncAttemptMs[addr] = System.currentTimeMillis()
                _statusMessage.value = "正在将「$label」同步写入硬件标签…"
                val payload = TagProtocol.encodeHardwareAlias(rec.customName, rec.category)
                val ok = runOneShotAliasWrite(device, payload)
                if (ok) {
                    markAliasSynced(addr, rec.customName, rec.category)
                    if (savedCache[addr]?.pendingHardwareSync == true) {
                        // 写入期间用户又改了新名称，重新入队继续写最新版本
                        synchronized(pendingBgSyncQueue) {
                            if (!pendingBgSyncQueue.contains(addr)) pendingBgSyncQueue.addLast(addr)
                        }
                    } else {
                        _statusMessage.value = "已同步写入硬件标签「$label」，其他手机靠近即可识别"
                    }
                } else if (_connectedAddress.value == null) {
                    _statusMessage.value = "已保存本地备注「$label」，靠近扫描或打开详情页将自动写入硬件"
                }

                val hasMore = synchronized(pendingBgSyncQueue) { pendingBgSyncQueue.isNotEmpty() }
                if (hasMore) {
                    delay(120L)
                }
            }
        } finally {
            if (stoppedForBatch && wasScanning && _connectedAddress.value == null && !upgrading) {
                delay(220L)
                startScan()
            }
        }
    }

    private suspend fun runOneShotAliasWrite(device: BluetoothDevice, payload: ByteArray): Boolean {
        val result = CompletableDeferred<Boolean>()
        var gatt: BluetoothGatt? = null
        val cb = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    result.complete(false)
                } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                    mainHandler.postDelayed({
                        if (!result.isCompleted && !runCatching { g.discoverServices() }.getOrDefault(false)) {
                            result.complete(false)
                        }
                    }, 160L)
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    result.complete(false)
                    return
                }
                val ch = g.getService(TagProtocol.TAG_SERVICE_UUID)
                    ?.getCharacteristic(TagProtocol.ALIAS_CHAR_UUID)
                if (ch == null) {
                    result.complete(false)
                    return
                }
                val started = runCatching {
                    WchOtaController.writeCompat(g, ch, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
                }.getOrDefault(false)
                if (!started) result.complete(false)
            }

            override fun onCharacteristicWrite(
                g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int,
            ) {
                if (characteristic.uuid == TagProtocol.ALIAS_CHAR_UUID) {
                    result.complete(status == BluetoothGatt.GATT_SUCCESS)
                }
            }
        }
        return try {
            withContext(Dispatchers.Main) {
                gatt = runCatching {
                    device.connectGatt(
                        context, false, cb,
                        BluetoothDevice.TRANSPORT_LE, BluetoothDevice.PHY_LE_1M_MASK, mainHandler,
                    )
                }.getOrNull()
            }
            if (gatt == null) false else withTimeoutOrNull(8500L) { result.await() } == true
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                runCatching { gatt?.disconnect() }
                runCatching { gatt?.close() }
            }
        }
    }

    fun removeSavedTag(address: String) {
        val addr = address.uppercase()
        synchronized(pendingBgSyncQueue) { pendingBgSyncQueue.remove(addr) }
        lastAutoSyncAttemptMs.remove(addr)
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

    fun connect(address: String, ringOnConnect: Boolean = false) {
        if (upgrading) return
        synchronized(pendingBgSyncQueue) { pendingBgSyncQueue.clear() }
        bgSyncJob?.cancel()
        bgSyncJob = null
        clearOtaState()
        val addr = address.uppercase()
        lastFrequency = tuning.getInt(addr, 0).takeIf { it in TagProtocol.MIN_FREQ_HZ..TagProtocol.MAX_FREQ_HZ }
        _tunedFreqHz.value = lastFrequency ?: TagProtocol.DEFAULT_RESONANT_HZ
        val device = devicesByAddress[addr] ?: try {
            adapter?.getRemoteDevice(addr)
        } catch (_: Exception) {
            null
        } ?: run {
            _statusMessage.value = "设备当前离线，靠近后自动上线再连接"
            return
        }

        if (_connectedAddress.value == addr && _connectionState.value == ConnectionState.CONNECTED) {
            if (ringOnConnect) sendBuzzerMode(BuzzerMode.ALERT_TRIPLE)
            return
        }

        disconnect()
        pendingAutoRingOnConnect = ringOnConnect
        connectRetryCount = 0
        _connectedAddress.value = addr
        _connectionState.value = ConnectionState.CONNECTING
        _statusMessage.value = null
        lastAutoSentZone = null

        connectionDeadline = scope.launch {
            delay(18_000)
            if (_connectionState.value == ConnectionState.CONNECTING && _connectedAddress.value == addr) {
                disconnect()
                _statusMessage.value = "没有连上这枚标签。请靠近后重试"
            }
        }
        // Avoid simultaneous high-duty scanning and connecting on the same controller.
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
                    BluetoothDevice.PHY_LE_1M_MASK,
                    mainHandler,
                ) ?: error("无法打开蓝牙连接")
            } catch (_: SecurityException) {
                disconnect()
                _statusMessage.value = "缺少蓝牙连接权限 (BLUETOOTH_CONNECT)"
            } catch (e: Exception) {
                disconnect()
                _statusMessage.value = "蓝牙连接异常：${e.message}"
            }
        }
    }

    fun disconnect() {
        connectionDeadline?.cancel()
        ringTimer?.cancel()
        _connectedAddress.value?.let { addr ->
            tagMap[addr]?.let { tagMap[addr] = it.copy(isRinging = false) }
        }
        _telemetry.value = null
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
        pendingOp = null
        otaTriggerChar = null
        aliasChar = null
        val gattToClose = activeGatt
        activeGatt = null
        _connectedAddress.value = null
        _connectionState.value = ConnectionState.DISCONNECTED
        pendingGattOp?.complete(false)
        pendingGattOp = null
        publishSortedTags()
        if (gattToClose != null) {
            mainHandler.post {
                try {
                    gattToClose.disconnect()
                    gattToClose.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun setAutoRadarRinging(enabled: Boolean) {
        if (upgrading || _connectionState.value != ConnectionState.CONNECTED) return
        ringTimer?.cancel()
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
        sendBuzzerMode(zone.buzzerMode)
    }

    fun sendBuzzerMode(mode: BuzzerMode) {
        if (upgrading || _connectionState.value != ConnectionState.CONNECTED) return
        val addr = _connectedAddress.value ?: return
        val gatt = activeGatt ?: return
        val freq = _tunedFreqHz.value
        val timeout = TagProtocol.ringTimeout(mode)
        if (mode == BuzzerMode.ALERT_TRIPLE || mode == BuzzerMode.OFF || mode == BuzzerMode.SINGLE_CHIRP) {
            _autoRadarRinging.value = false
        }
        ringTimer?.cancel()
        scope.launch {
            val ok = writeCharacteristicQueued(
                gatt, buzzerChar, Op.RING, TagProtocol.encodeBuzzerCommand(mode, timeout, freq)
            )
            if (activeGatt !== gatt) return@launch
            if (!ok) {
                _autoRadarRinging.value = false
                _statusMessage.value = "标签没有确认指令，请靠近后再试"
                refreshTelemetry()
                return@launch
            }
            _statusMessage.value = null
            showSound(addr, mode)
            ringTimer?.cancel()
            if (mode != BuzzerMode.OFF && !_autoRadarRinging.value) {
                // If a notification was lost, read the actual mode after the tag's timer expires.
                ringTimer = scope.launch timer@{
                    delay(if (mode == BuzzerMode.SINGLE_CHIRP) 220L else timeout * 1000L + 180L)
                    if (addr != _connectedAddress.value || upgrading) return@timer
                    refreshTelemetry()
                }
            }
        }
    }

    private fun showSound(address: String, mode: BuzzerMode) {
        _activeBuzzerMode.value = mode
        tagMap[address]?.let { tagMap[address] = it.copy(isRinging = mode != BuzzerMode.OFF) }
        publishSortedTags()
    }

    fun updateTunedFrequency(freqHz: Int, previewChirp: Boolean = false) {
        val clamped = freqHz.coerceIn(TagProtocol.MIN_FREQ_HZ, TagProtocol.MAX_FREQ_HZ)
        _tunedFreqHz.value = clamped
        if (previewChirp && _connectionState.value == ConnectionState.CONNECTED && !upgrading) {
            val addr = _connectedAddress.value ?: return
            lastFrequency = clamped
            tuning.edit().putInt(addr, clamped).apply()
            sendBuzzerMode(BuzzerMode.SINGLE_CHIRP)
        }
    }

    fun refreshTelemetry() {
        if (upgrading) return
        val gatt = activeGatt ?: return
        scope.launch { readTelemetry(gatt) }
    }

    private suspend fun readTelemetry(gatt: BluetoothGatt): Boolean {
        val ch = telemetryChar ?: return false
        return transact(gatt, Op.READ) { gatt.readCharacteristic(ch) }
    }

    private suspend fun readAlias(gatt: BluetoothGatt): Boolean {
        val ch = aliasChar ?: return false
        return transact(gatt, Op.READ_ALIAS) { gatt.readCharacteristic(ch) }
    }

    private fun checkTarget(addr: String, bundle: FirmwareBundle): TagTelemetry {
        check(addr == _connectedAddress.value && _connectionState.value == ConnectionState.CONNECTED &&
            activeGatt != null && otaTriggerChar != null) { "请连接要升级的标签" }
        val info = checkNotNull(_telemetry.value) { "请先刷新标签数据" }
        check(!_autoRadarRinging.value && _activeBuzzerMode.value == BuzzerMode.OFF &&
            info.buzzerMode == BuzzerMode.OFF) { "请先停止响铃" }
        bundle.checkUpgrade(info.firmwareVersion, info.batteryMv)
        return info
    }

    fun prepareFirmware(loader: ((String) -> Unit) -> FirmwareBundle) {
        if (upgrading || _otaState.value is OtaState.Preparing) return
        val addr = _connectedAddress.value ?: return
        val gatt = activeGatt ?: return
        staged = null
        _otaState.value = OtaState.Preparing("正在读取标签版本和电量")
        prepareJob = scope.launch {
            try {
                check(readTelemetry(gatt)) { "未能读取标签版本，请重新连接" }
                val owner = coroutineContext[Job]
                val bundle = withContext(Dispatchers.IO) {
                    loader { step ->
                        mainHandler.post {
                            if (owner?.isActive == true && _otaState.value is OtaState.Preparing)
                                _otaState.value = OtaState.Preparing(step)
                        }
                    }
                }
                check(gatt === activeGatt) { "标签已断开，请重新连接" }
                val current = checkNotNull(_telemetry.value).firmwareVersion
                if (!bundle.isNewerThan(current)) {
                    _otaState.value = OtaState.Current(current, bundle.version)
                    return@launch
                }
                val info = checkTarget(addr, bundle)
                staged = addr to bundle
                _otaState.value = OtaState.Ready(info.firmwareVersion, bundle.version, bundle.bytes)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _otaState.value = OtaState.Error(e.message ?: "固件读取失败")
            }
        }
    }

    fun startOtaUpgrade() {
        if (_otaState.value !is OtaState.Ready) return
        val (addr, bundle) = staged ?: return
        staged = null
        _otaState.value = OtaState.InProgress("正在复核电压和版本", 0.01f)
        ringTimer?.cancel()
        // Let the pending RSSI call finish before issuing the next GATT operation.
        stopScan()
        scope.launch {
            val gatt = activeGatt
            try {
                check(gatt != null && readTelemetry(gatt)) { "请重新连接标签" }
                checkTarget(addr, bundle)
                val post = WchOtaController(context, adapter).runOtaUpgrade(
                    address = addr, bundle = bundle,
                    triggerTagIntoOta = {
                        withContext(Dispatchers.Main.immediate) {
                            val sent = writeCharacteristicQueued(
                                gatt, otaTriggerChar, Op.TRIGGER, TagProtocol.OTA_TRIGGER_MAGIC
                            )
                            if (sent) {
                                delay(230L)
                                disconnect()
                            }
                            sent
                        }
                    },
                    onState = { _otaState.value = it },
                )
                if (post != null) {
                    _telemetry.value = post
                    tagMap[addr]?.let {
                        tagMap[addr] = it.copy(
                            firmwareVersion = post.firmwareVersion, isOnline = true, isRinging = false,
                            batteryMv = post.batteryMv, batteryPercent = post.batteryPercent,
                            isLowBattery = post.batteryPercent < 20, lastSeenMs = System.currentTimeMillis(),
                        )
                    }
                    publishSortedTags()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _otaState.value = OtaState.Error(e.message ?: "请检查连接")
            }
            if (gatt != null && activeGatt === gatt) startRssiPolling(gatt)
            when (val result = _otaState.value) {
                is OtaState.Success -> notifier.notifyOtaResult(true, result.message)
                is OtaState.Error -> notifier.notifyOtaResult(false, result.message)
                else -> Unit
            }
        }
    }

    fun clearOtaState() {
        if (upgrading) return
        prepareJob?.cancel()
        staged = null
        _otaState.value = OtaState.Idle
    }

    private suspend fun writeCharacteristicQueued(
        gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic?, op: Op, payload: ByteArray
    ): Boolean {
        val ch = characteristic ?: return false
        return transact(gatt, op) {
            WchOtaController.writeCompat(gatt, ch, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)
        }
    }

    private suspend fun transact(gatt: BluetoothGatt, op: Op, begin: () -> Boolean): Boolean =
        gattMutex.withLock {
            if (gatt !== activeGatt) return@withLock false
            val ticket = CompletableDeferred<Boolean>()
            pendingOp = op
            pendingGattOp = ticket
            try {
                if (!runCatching { begin() }.getOrDefault(false)) return@withLock false
                // Do not release the mutex mid-operation if a user cancels a file pick.
                val answer = withContext(NonCancellable) { withTimeoutOrNull(3200) { ticket.await() } }
                if (answer == null && activeGatt === gatt) {
                    // Do not allow a late callback from a timed-out operation to complete a new one.
                    disconnect()
                    _statusMessage.value = "蓝牙应答超时，请重新连接"
                }
                answer == true
            } finally {
                if (pendingGattOp === ticket) {
                    pendingOp = null
                    pendingGattOp = null
                }
            }
        }

    private fun complete(gatt: BluetoothGatt, op: Op, status: Int) {
        if (gatt === activeGatt && op == pendingOp)
            pendingGattOp?.complete(status == BluetoothGatt.GATT_SUCCESS)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (gatt !== activeGatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                scope.launch {
                    delay(180L)
                    if (activeGatt === gatt && !runCatching { gatt.discoverServices() }.getOrDefault(false)) {
                        disconnect()
                        _statusMessage.value = "无法读取标签服务，请重试"
                    }
                }
                return
            }
            if (newState != BluetoothProfile.STATE_DISCONNECTED && status == BluetoothGatt.GATT_SUCCESS) return
            val target = _connectedAddress.value
            val retry = target != null && _connectionState.value == ConnectionState.CONNECTING &&
                connectRetryCount < MAX_CONNECT_RETRIES && status in listOf(133, 62, 257, 8, 22, 19)
            if (retry) {
                activeGatt = null
                pendingGattOp?.complete(false)
                val device = gatt.device
                runCatching { gatt.close() }
                connectRetryCount++
                connectJob = scope.launch {
                    delay(480L * connectRetryCount)
                    if (_connectedAddress.value == target) initiateGattConnectOnMain(device)
                }
            } else {
                disconnect()
                if (!upgrading) _statusMessage.value = "连接已断开，请靠近后重新连接"
            }
        }

        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (gatt !== activeGatt || _connectionState.value != ConnectionState.CONNECTING) return
            val service = gatt.getService(TagProtocol.TAG_SERVICE_UUID)
            buzzerChar = service?.getCharacteristic(TagProtocol.BUZZER_CTRL_CHAR_UUID)
            val ch = service?.getCharacteristic(TagProtocol.TELEMETRY_CHAR_UUID)
            telemetryChar = ch
            otaTriggerChar = service?.getCharacteristic(TagProtocol.OTA_TRIGGER_CHAR_UUID)
            aliasChar = service?.getCharacteristic(TagProtocol.ALIAS_CHAR_UUID)
            if (status != BluetoothGatt.GATT_SUCCESS || ch == null || buzzerChar == null) {
                disconnect()
                _statusMessage.value = "这枚设备没有完整的 Huang-Tag 寻物服务"
                return
            }
            scope.launch {
                val descriptor = ch.getDescriptor(TagProtocol.CCCD_UUID)
                if (descriptor != null) {
                    transact(gatt, Op.SUBSCRIBE) {
                        gatt.setCharacteristicNotification(ch, true) &&
                            WchOtaController.writeDescriptorCompat(
                                gatt, descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                            )
                    }
                }
                val valid = readTelemetry(gatt)
                if (gatt !== activeGatt) return@launch
                if (!valid || _telemetry.value == null) {
                    disconnect()
                    _statusMessage.value = "设备数据不完整，请重新连接"
                    return@launch
                }
                val addr = gatt.device.address.uppercase()
                val aChar = aliasChar
                if (aChar != null) {
                    val saved = savedCache[addr]
                    if (saved?.pendingHardwareSync == true) {
                        if (writeAliasToConnected(gatt, aChar, addr, saved.customName, saved.category)) {
                            val label = saved.customName.ifBlank { saved.category.label }
                            _statusMessage.value = "已将「$label」同步写入硬件标签，其他手机可见"
                        }
                    } else {
                        readAlias(gatt)
                    }
                }
                if (gatt !== activeGatt) return@launch
                connectionDeadline?.cancel()
                _connectionState.value = ConnectionState.CONNECTED
                if (pendingAutoRingOnConnect) {
                    pendingAutoRingOnConnect = false
                    sendBuzzerMode(BuzzerMode.ALERT_TRIPLE)
                }
                startRssiPolling(gatt)
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            when (characteristic.uuid) {
                TagProtocol.BUZZER_CTRL_CHAR_UUID -> complete(gatt, Op.RING, status)
                TagProtocol.OTA_TRIGGER_CHAR_UUID -> complete(gatt, Op.TRIGGER, status)
                TagProtocol.ALIAS_CHAR_UUID -> complete(gatt, Op.WRITE_ALIAS, status)
            }
        }

        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (descriptor.uuid == TagProtocol.CCCD_UUID) complete(gatt, Op.SUBSCRIBE, status)
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int,
        ) {
            if (gatt !== activeGatt) return
            when (characteristic.uuid) {
                TagProtocol.TELEMETRY_CHAR_UUID -> {
                    val ok = status == BluetoothGatt.GATT_SUCCESS && TagProtocol.parseTelemetry(value) != null
                    if (ok) handleCharacteristicData(gatt.device.address.uppercase(), characteristic, value)
                    complete(gatt, Op.READ, if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE)
                }
                TagProtocol.ALIAS_CHAR_UUID -> {
                    val ok = status == BluetoothGatt.GATT_SUCCESS && TagProtocol.parseHardwareAlias(value) != null
                    if (ok) applyHardwareAliasFromTag(gatt.device.address.uppercase(), value)
                    complete(gatt, Op.READ_ALIAS, if (ok) BluetoothGatt.GATT_SUCCESS else BluetoothGatt.GATT_FAILURE)
                }
            }
        }

        @Deprecated("Android 12 及更早")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int,
        ) = onCharacteristicRead(gatt, characteristic, characteristic.value ?: byteArrayOf(), status)

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray,
        ) {
            if (gatt === activeGatt) handleCharacteristicData(gatt.device.address.uppercase(), characteristic, value)
        }

        @Deprecated("Android 12 及更早")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) =
            onCharacteristicChanged(gatt, characteristic, characteristic.value ?: byteArrayOf())

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            complete(gatt, Op.RSSI, status)
            if (gatt !== activeGatt || upgrading || status != BluetoothGatt.GATT_SUCCESS || rssi !in -126..-1) return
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

            if (_autoRadarRinging.value && _hapticEnabled.value && _connectedAddress.value == addr) {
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
                _tunedFreqHz.value = lastFrequency ?: tel.resonantFreqHz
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
            while (isActive && _connectionState.value == ConnectionState.CONNECTED && !upgrading && gatt === activeGatt) {
                transact(gatt, Op.RSSI) { gatt.readRemoteRssi() }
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
        bgSyncJob?.cancel()
        offlineSweepJob?.cancel()
        stopScan()
        disconnect()
        scope.cancel()
    }

    companion object {
        private val LEGACY_DEMO_ADDRESSES = setOf("DE:00:00:00:00:01", "DE:00:00:00:00:02")
        private const val MAX_CONNECT_RETRIES = 2
        private const val AUTO_SYNC_RETRY_COOLDOWN_MS = 15_000L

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
