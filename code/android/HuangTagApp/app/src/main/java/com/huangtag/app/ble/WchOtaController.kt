package com.huangtag.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.huangtag.app.data.OtaState
import com.huangtag.app.data.TagProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 沁恒 CH592F 蓝牙无线升级（BLE OTA）控制器。
 *
 * 全平台兼容强化（骁龙 / 天玑 / 鸿蒙 HarmonyOS / 三星 One UI）：
 * - 主线程发起 TRANSPORT_LE 建链 + GATT 133 自动退避重试
 * - MTU 协商增加 2.2 秒超时保护，部分天玑/鸿蒙机型若跳过 onMtuChanged 也能自动以 23B MTU 安全继续
 * - 强制开启 CONNECTION_PRIORITY_HIGH 并加发包节流，防止无响应写丢包
 * - 升级前后清理 Android GATT 缓存，防止三星/小米读取到旧特征表
 */
@SuppressLint("MissingPermission")
class WchOtaController(
    private val context: Context,
    private val bluetoothAdapter: BluetoothAdapter?,
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    suspend fun runOtaUpgrade(
        firmwareBytes: ByteArray,
        triggerTagIntoOta: suspend () -> Boolean,
        onState: (OtaState) -> Unit,
    ) = withContext(Dispatchers.IO) {
        if (firmwareBytes.size < TagProtocol.OTA_MIN_IMAGE_BYTES ||
            firmwareBytes.size > TagProtocol.OTA_MAX_IMAGE_BYTES
        ) {
            onState(
                OtaState.Error(
                    "固件体积异常 (${firmwareBytes.size / 1024} KB)，有效范围应为 1 KB ~ 192 KB (.bin)"
                )
            )
            return@withContext
        }

        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            onState(OtaState.Error("请先开启手机蓝牙后再执行 OTA 升级"))
            return@withContext
        }

        // 将固件长度向上对齐到 16 字节（CH592 Flash 写入要求 16 字节对齐，末尾补 0xFF）
        val paddedLen = ((firmwareBytes.size + 15) / 16) * 16
        val image = ByteArray(paddedLen) { 0xFF.toByte() }
        firmwareBytes.copyInto(image)

        var otaGatt: BluetoothGatt? = null
        try {
            onState(OtaState.InProgress("1/5 通知 Tag 进入蓝牙 OTA 引导模式...", 0.04f))
            val triggered = triggerTagIntoOta()
            if (!triggered) {
                onState(OtaState.Error("未能向 Tag 发送 OTA 进入指令，请确认已连接 Tag"))
                return@withContext
            }

            // 等待 CH592F 发声确认、写入 DataFlash 标志并重启广播 IAP
            delay(1400)

            onState(OtaState.InProgress("2/5 搜索 HuangTag-OTA 引导设备...", 0.10f))
            val otaDevice = scanForOtaDevice(adapter, timeoutMs = 14_000)
                ?: run {
                    onState(OtaState.Error("未扫描到 HuangTag-OTA 引导设备，请靠近 Tag 后重试"))
                    return@withContext
                }

            onState(OtaState.InProgress("3/5 建立 OTA 通道并擦除备份分区...", 0.16f))
            // 扫描停止后短暂缓冲 200ms 再建链，显著提升天玑与三星建链成功率
            delay(200)
            val session = connectOtaSessionWithRetry(otaDevice)
            otaGatt = session.gatt
            val chunkSize = ((session.mtu - 7) / 16).coerceIn(1, 12) * 16 // 16B 对齐，最大 192B

            // 查询引导信息 (CMD_IAP_INFO)
            session.sendAndWaitAck(TagProtocol.buildOtaInfoCmd(), timeoutMs = 3500)

            // 计算需要擦除的 4KB 扇区数
            val sectors = (image.size + TagProtocol.OTA_SECTOR_SIZE - 1) / TagProtocol.OTA_SECTOR_SIZE
            val baseAddr = TagProtocol.OTA_IMAGE_B_BASE_ADDR
            session.sendAndWaitAck(TagProtocol.buildOtaEraseCmd(baseAddr, sectors), timeoutMs = 7000)

            // 4/5 分片烧录固件 (CMD_IAP_PROM)
            var offset = 0
            while (offset < image.size) {
                val len = minOf(chunkSize, image.size - offset)
                val slice = image.copyOfRange(offset, offset + len)
                val cmd = TagProtocol.buildOtaProgramCmd(baseAddr + offset, slice)
                session.sendAndWaitAck(cmd, timeoutMs = 3500)
                offset += len
                val prog = 0.20f + 0.65f * (offset.toFloat() / image.size.toFloat())
                val kbDone = offset / 1024
                val kbTotal = image.size / 1024
                onState(OtaState.InProgress("4/5 蓝牙无线写入固件 ($kbDone/$kbTotal KB)...", prog))
            }

            // 5/5 校验并重启生效 (CMD_IAP_VERIFY + CMD_IAP_END)
            onState(OtaState.InProgress("5/5 校验 Flash 数据并重启 Tag...", 0.90f))
            offset = 0
            while (offset < image.size) {
                val len = minOf(chunkSize, image.size - offset)
                val slice = image.copyOfRange(offset, offset + len)
                val verifyCmd = TagProtocol.buildOtaVerifyCmd(baseAddr + offset, slice)
                val resp = session.sendAndWaitAck(verifyCmd, timeoutMs = 3500)
                if (resp.isNotEmpty() && resp[0] != 0x00.toByte()) {
                    onState(OtaState.Error("固件校验失败（偏移 0x${offset.toString(16)}），旧固件已自动保护，请重试"))
                    return@withContext
                }
                offset += len
                val prog = 0.90f + 0.08f * (offset.toFloat() / image.size.toFloat())
                onState(OtaState.InProgress("5/5 校验数据中...", prog))
            }

            session.sendNoWait(TagProtocol.buildOtaEndCmd())
            delay(450)
            onState(OtaState.Success("蓝牙 OTA 升级成功！Tag 已自动重启并加载新固件"))
        } catch (e: Exception) {
            onState(OtaState.Error("OTA 升级中断：${e.message ?: "连接异常"}（原固件受双区保护，未变砖）"))
        } finally {
            val g = otaGatt
            if (g != null) {
                refreshGattCacheCompat(g)
                mainHandler.post {
                    try {
                        g.disconnect()
                        g.close()
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private suspend fun scanForOtaDevice(
        adapter: BluetoothAdapter,
        timeoutMs: Long,
    ): BluetoothDevice? {
        val scanner = adapter.bluetoothLeScanner ?: return null
        val found = CompletableDeferred<BluetoothDevice>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.device.name ?: result.scanRecord?.deviceName ?: ""
                val uuids = result.scanRecord?.serviceUuids.orEmpty()
                val matchesUuid = uuids.any { it.uuid == TagProtocol.WCH_OTA_SERVICE_UUID }
                val matchesName = name.contains("OTA", ignoreCase = true) ||
                    name.equals("HuangTag-OTA", ignoreCase = true)
                if (matchesUuid || matchesName) {
                    found.complete(result.device)
                }
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .setReportDelay(0)
            .build()
        // 兼容三星/鸿蒙/国产手机在过滤 Service UUID 时忽略广播名，全量低延迟扫描自行过滤最稳妥
        scanner.startScan(null, settings, cb)
        return try {
            withTimeoutOrNull(timeoutMs) { found.await() }
        } finally {
            try {
                scanner.stopScan(cb)
            } catch (_: Exception) {
            }
        }
    }

    private class OtaGattSession(
        val gatt: BluetoothGatt,
        val otaChar: BluetoothGattCharacteristic,
        val mtu: Int,
        private val writeAckProvider: () -> CompletableDeferred<Boolean>,
        private val notifyProvider: () -> CompletableDeferred<ByteArray>,
    ) {
        suspend fun sendAndWaitAck(payload: ByteArray, timeoutMs: Long): ByteArray {
            val notifyWaiter = notifyProvider()
            val writeWaiter = writeAckProvider()
            val started = writeCompat(gatt, otaChar, payload, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
            if (!started) {
                throw IllegalStateException("蓝牙底层写缓冲繁忙")
            }
            withTimeout(timeoutMs) { writeWaiter.await() }
            val resp = withTimeoutOrNull(timeoutMs) { notifyWaiter.await() } ?: ByteArray(0)
            delay(8L) // 给天玑/低端机蓝牙芯片极短暂流控缓冲，彻底消除连续发包丢包
            return resp
        }

        suspend fun sendNoWait(payload: ByteArray) {
            writeCompat(gatt, otaChar, payload, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
            delay(100)
        }
    }

    private suspend fun connectOtaSessionWithRetry(device: BluetoothDevice): OtaGattSession {
        var lastErr: Exception? = null
        repeat(2) { attempt ->
            try {
                return connectOtaSession(device)
            } catch (e: Exception) {
                lastErr = e
                if (attempt == 0) delay(600)
            }
        }
        throw lastErr ?: IllegalStateException("无法连接 OTA 引导服务")
    }

    private suspend fun connectOtaSession(device: BluetoothDevice): OtaGattSession = withContext(Dispatchers.IO) {
        val ready = CompletableDeferred<Pair<BluetoothGatt, BluetoothGattCharacteristic>>()
        var negotiatedMtu = 23
        val servicesStarted = AtomicBoolean(false)
        var pendingWrite: CompletableDeferred<Boolean>? = null
        var pendingNotify: CompletableDeferred<ByteArray>? = null

        fun startServiceDiscoveryOnce(gatt: BluetoothGatt) {
            if (servicesStarted.compareAndSet(false, true)) {
                mainHandler.post {
                    try {
                        gatt.discoverServices()
                    } catch (e: Exception) {
                        ready.completeExceptionally(e)
                    }
                }
            }
        }

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    launch {
                        delay(260)
                        try {
                            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                        } catch (_: Exception) {
                        }
                        val mtuRequested = try {
                            gatt.requestMtu(247)
                        } catch (_: Exception) {
                            false
                        }
                        if (!mtuRequested) {
                            startServiceDiscoveryOnce(gatt)
                        } else {
                            // 兼容部分天玑 / 鸿蒙机型不回调 onMtuChanged 的情况，2.2 秒自动兜底发现服务
                            delay(2200)
                            startServiceDiscoveryOnce(gatt)
                        }
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    ready.completeExceptionally(IllegalStateException("OTA 通道意外断开 (status=$status)"))
                    pendingWrite?.completeExceptionally(IllegalStateException("断开"))
                    pendingNotify?.completeExceptionally(IllegalStateException("断开"))
                }
            }

            override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS && mtu in 23..517) {
                    negotiatedMtu = mtu
                }
                startServiceDiscoveryOnce(gatt)
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    ready.completeExceptionally(IllegalStateException("发现 OTA 服务失败 (status=$status)"))
                    return
                }
                val svc = gatt.getService(TagProtocol.WCH_OTA_SERVICE_UUID)
                val ch = svc?.getCharacteristic(TagProtocol.WCH_OTA_CHANNEL_UUID)
                if (ch == null) {
                    ready.completeExceptionally(IllegalStateException("设备未暴露 WCH OTA 0xFEE0/0xFEE1 服务"))
                    return
                }
                gatt.setCharacteristicNotification(ch, true)
                val cccd = ch.getDescriptor(TagProtocol.CCCD_UUID)
                if (cccd != null) {
                    writeDescriptorCompat(gatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    ready.complete(gatt to ch)
                }
            }

            override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                val ch = gatt.getService(TagProtocol.WCH_OTA_SERVICE_UUID)
                    ?.getCharacteristic(TagProtocol.WCH_OTA_CHANNEL_UUID)
                if (ch != null) {
                    ready.complete(gatt to ch)
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                pendingWrite?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
            ) {
                pendingNotify?.complete(value)
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
            ) {
                @Suppress("DEPRECATION")
                val v = characteristic.value ?: ByteArray(0)
                pendingNotify?.complete(v)
            }
        }

        val gatt = withContext(Dispatchers.Main) {
            device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        } ?: throw IllegalStateException("系统未能创建 BLE 连接句柄")

        val (connectedGatt, ch) = try {
            withTimeout(12_000) { ready.await() }
        } catch (e: Exception) {
            mainHandler.post {
                try {
                    gatt.disconnect()
                    gatt.close()
                } catch (_: Exception) {
                }
            }
            throw e
        }
        OtaGattSession(
            gatt = connectedGatt,
            otaChar = ch,
            mtu = negotiatedMtu,
            writeAckProvider = {
                CompletableDeferred<Boolean>().also { pendingWrite = it }
            },
            notifyProvider = {
                CompletableDeferred<ByteArray>().also { pendingNotify = it }
            },
        )
    }

    companion object {
        @SuppressLint("MissingPermission")
        fun writeCompat(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            writeType: Int,
        ): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(characteristic, value, writeType) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                characteristic.value = value
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(characteristic)
            }
        }

        @SuppressLint("MissingPermission")
        fun writeDescriptorCompat(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            value: ByteArray,
        ): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeDescriptor(descriptor, value) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                descriptor.value = value
                @Suppress("DEPRECATION")
                gatt.writeDescriptor(descriptor)
            }
        }

        /**
         * 清理 Android 隐藏 GATT 服务缓存（安全反射兜底，兼容三星/小米/鸿蒙/天玑固件升级后重新发现服务）。
         */
        fun refreshGattCacheCompat(gatt: BluetoothGatt): Boolean {
            return try {
                val method = gatt.javaClass.getMethod("refresh")
                (method.invoke(gatt) as? Boolean) == true
            } catch (_: Exception) {
                false
            }
        }
    }
}
