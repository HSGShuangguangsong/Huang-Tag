package com.huangtag.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.ParcelUuid
import com.huangtag.app.data.FirmwareBundle
import com.huangtag.app.data.OtaState
import com.huangtag.app.data.TagProtocol
import com.huangtag.app.data.TagTelemetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** CH592F R1.1. Separate GATT clients for IAP and application mode to avoid cached services. */
@SuppressLint("MissingPermission")
class WchOtaController(private val context: Context, private val bluetoothAdapter: BluetoothAdapter?) {
    suspend fun runOtaUpgrade(
        address: String,
        bundle: FirmwareBundle,
        triggerTagIntoOta: suspend () -> Boolean,
        onState: (OtaState) -> Unit,
    ): TagTelemetry? = withContext(Dispatchers.IO) {
        var submitted = false
        fun report(label: String, fraction: Float) = onState(OtaState.InProgress(label, fraction))
        try {
            val adapter = checkNotNull(bluetoothAdapter?.takeIf { it.isEnabled }) { "请先开启蓝牙" }
            report("正在让标签进入升级模式", 0.02f)
            check(triggerTagIntoOta()) { "标签未确认升级请求，请检查连接和电量" }
            delay(500)
            report("正在匹配这枚标签的升级信号", 0.065f)
            val device = findBootloader(adapter, address)
            report("正在连接升级服务", 0.10f)
            val client = Session()
            try {
                client.open(device, true)
                OtaTransfer(client).flash(bundle) { label, percent ->
                    if (percent >= 0.94f) submitted = true
                    report(label, percent)
                }
            } finally {
                client.close()
            }
            report("正在等待原标签重启并核对版本", 0.97f)
            delay(3200)
            val telemetry = readBack(adapter.getRemoteDevice(address))
            check(telemetry.firmwareVersion == bundle.version) {
                "标签当前为 " + telemetry.firmwareVersion + "，尚未确认新版本"
            }
            onState(OtaState.Success("已从原标签读回固件 " + telemetry.firmwareVersion))
            telemetry
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            val reason = if (e is TimeoutCancellationException) "蓝牙操作超时" else e.message ?: "连接异常"
            val next = if (submitted) "请重新连接并核对版本，确认前不要再次写入。" else
                "请保持供电。若标签在升级模式，等待约 40 秒后重新连接。"
            onState(OtaState.Error("$reason。$next"))
            null
        }
    }

    private suspend fun readBack(device: BluetoothDevice): TagTelemetry {
        var lastError: Exception? = null
        repeat(2) {
            val session = Session()
            try {
                session.open(device, false)
                return checkNotNull(TagProtocol.parseTelemetry(session.read())) { "版本信息不完整" }
            } catch (e: Exception) {
                if (e is CancellationException && e !is TimeoutCancellationException) throw e
                lastError = e
            } finally {
                session.close()
            }
            delay(700)
        }
        throw lastError ?: IllegalStateException("重启后未读到固件版本")
    }

    private suspend fun findBootloader(adapter: BluetoothAdapter, address: String): BluetoothDevice {
        val scanner = checkNotNull(adapter.bluetoothLeScanner) { "蓝牙扫描不可用" }
        val result = CompletableDeferred<BluetoothDevice>()
        val callback = object : ScanCallback() {
            override fun onScanResult(type: Int, scan: ScanResult) {
                val record = scan.scanRecord ?: return
                val id = record.getManufacturerSpecificData(TagProtocol.MANUFACTURER_ID)
                if (OtaTransfer.isTarget(address, scan.device.address, id)) result.complete(scan.device)
            }
            override fun onScanFailed(errorCode: Int) {
                result.completeExceptionally(IllegalStateException("升级扫描失败 ($errorCode)"))
            }
        }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(TagProtocol.WCH_OTA_SERVICE_UUID))
            .setDeviceAddress(OtaTransfer.maintenanceAddress(address)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(listOf(filter), settings, callback)
            return withTimeoutOrNull(18_000) { result.await() }
                ?: error("未找到对应的升级信号，请靠近并检查首烧版本")
        } finally {
            runCatching { scanner.stopScan(callback) }
        }
    }

    /** At most one read/write outstanding. Timed-out sessions are discarded in their entirety. */
    private inner class Session : OtaTransfer.Link {
        private val connected = CompletableDeferred<Unit>()
        private val discovered = CompletableDeferred<Unit>()
        private val negotiation = CompletableDeferred<Int>()
        @Volatile private var writer: CompletableDeferred<Unit>? = null
        @Volatile private var reader: CompletableDeferred<ByteArray>? = null
        @Volatile private var closed = false
        private var gatt: BluetoothGatt? = null
        private lateinit var channel: BluetoothGattCharacteristic
        private lateinit var channelUuid: UUID
        override var mtu = 23
            private set

        private fun fail(reason: String) {
            closed = true
            val e = IllegalStateException(reason)
            connected.completeExceptionally(e)
            discovered.completeExceptionally(e)
            negotiation.completeExceptionally(e)
            writer?.completeExceptionally(e)
            reader?.completeExceptionally(e)
        }

        private val cb = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (closed) return
                if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                    fail("标签连接已断开 ($status)")
                } else if (newState == BluetoothProfile.STATE_CONNECTED) {
                    connected.complete(Unit)
                }
            }

            override fun onMtuChanged(g: BluetoothGatt, value: Int, status: Int) {
                negotiation.complete(if (status == BluetoothGatt.GATT_SUCCESS && value in 23..517) value else 23)
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) discovered.complete(Unit)
                else fail("查找标签服务失败 ($status)")
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
                if (ch.uuid != channelUuid || closed) return
                if (status == BluetoothGatt.GATT_SUCCESS) writer?.complete(Unit)
                else fail("标签拒绝写入 ($status)")
            }

            override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                if (ch.uuid != channelUuid || closed) return
                if (status == BluetoothGatt.GATT_SUCCESS) reader?.complete(value.copyOf())
                else fail("读取标签应答失败 ($status)")
            }

            @Deprecated("Android 12 及更早")
            @Suppress("DEPRECATION")
            override fun onCharacteristicRead(g: BluetoothGatt, ch: BluetoothGattCharacteristic, status: Int) {
                onCharacteristicRead(g, ch, ch.value ?: byteArrayOf(), status)
            }
        }

        suspend fun open(device: BluetoothDevice, iap: Boolean) {
            channelUuid = if (iap) TagProtocol.WCH_OTA_CHANNEL_UUID else TagProtocol.TELEMETRY_CHAR_UUID
            val service = if (iap) TagProtocol.WCH_OTA_SERVICE_UUID else TagProtocol.TAG_SERVICE_UUID
            withContext(Dispatchers.Main.immediate) {
                gatt = device.connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE)
            }
            val g = checkNotNull(gatt) { "无法连接标签" }
            withTimeout(10_000) { connected.await() }
            delay(180)
            if (iap) {
                g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                if (g.requestMtu(147)) mtu = withTimeoutOrNull(2200) { negotiation.await() } ?: 23
            }
            check(!closed && g.discoverServices()) { "无法读取标签服务" }
            withTimeout(6500) { discovered.await() }
            channel = checkNotNull(g.getService(service)?.getCharacteristic(channelUuid)) { "标签服务与本机型不匹配" }
            check(channel.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0 &&
                (!iap || channel.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0)) {
                "不支持此升级接口，请核对首烧程序"
            }
        }
        override suspend fun write(packet: ByteArray) {
            val ticket = CompletableDeferred<Unit>()
            writer = ticket
            try {
                check(!closed && writeCompat(checkNotNull(gatt), channel, packet, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)) {
                    "标签写入未启动"
                }
                withTimeout(5200) { ticket.await() }
            } finally { writer = null }
        }
        override suspend fun read(): ByteArray {
            val ticket = CompletableDeferred<ByteArray>()
            reader = ticket
            try {
                check(!closed && checkNotNull(gatt).readCharacteristic(channel)) { "读取标签未启动" }
                return withTimeout(4100) { ticket.await() }
            } finally { reader = null }
        }

        fun close() {
            closed = true
            val g = gatt
            gatt = null
            runCatching { g?.disconnect() }
            runCatching { g?.close() }
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun writeCompat(
            gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic,
            value: ByteArray, writeType: Int,
        ): Boolean {
            if (Build.VERSION.SDK_INT >= 33) {
                return gatt.writeCharacteristic(characteristic, value, writeType) == BluetoothStatusCodes.SUCCESS
            }
            characteristic.writeType = writeType
            characteristic.value = value
            return gatt.writeCharacteristic(characteristic)
        }

        @Suppress("DEPRECATION")
        fun writeDescriptorCompat(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, value: ByteArray): Boolean {
            if (Build.VERSION.SDK_INT >= 33) return gatt.writeDescriptor(descriptor, value) == BluetoothStatusCodes.SUCCESS
            descriptor.value = value
            return gatt.writeDescriptor(descriptor)
        }
    }
}
