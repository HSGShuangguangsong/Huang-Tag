package com.huangtag.app.ble

import com.huangtag.app.data.FirmwareBundle
import com.huangtag.app.data.TagProtocol
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/** One FEE1 write, followed by a status read. Missing ACKs never advance the transfer. */
class OtaTransfer(private val link: Link) {
    interface Link {
        val mtu: Int
        suspend fun write(packet: ByteArray)
        suspend fun read(): ByteArray
    }
    data class Status(val code: Int, val target: Int, val current: Int, val mv: Int, val limit: Int)

    private suspend fun exchange(packet: ByteArray, slot: Int? = null): Status = withTimeout(12_000) {
        link.write(packet)
        var reply = decode(packet, link.read())
        while (reply.code == 1 && packet[0] == TagProtocol.CMD_IAP_ERASE) {
            delay(55)
            reply = decode(packet, link.read())
        }
        check(reply.code == 0) {
            when (reply.code) {
                2, 3 -> "标签拒绝了写入顺序或地址"
                4 -> "标签拒绝了固件签名、板型或版本"
                5 -> "电压不足，请换新电池"
                6 -> "标签写入失败"
                7 -> "标签校验不一致"
                else -> "标签拒绝了更新，请核对首烧程序"
            }
        }
        check(slot == null || reply.target == slot) { "传输中标签分区发生变化" }
        reply
    }

    suspend fun flash(bundle: FirmwareBundle, progress: (String, Float) -> Unit) {
        val info = exchange(TagProtocol.buildOtaInfoCmd())
        check(info.current in 0 until bundle.versionCode) { "标签已是相同或更高版本" }
        check(info.mv in 2800..3600) { "标签电压不足或不正常，已停止" }
        val image = bundle.forTarget(info.target)
        val base = image.base
        val step = listOf(128, 64, 32, 16).firstOrNull { it <= minOf(link.mtu - 7, info.limit) }
            ?: error("蓝牙连接无法容纳最小数据包")
        progress("标签正在验证发布签名", 0.13f)
        for (offset in image.header.indices step step) {
            exchange(TagProtocol.buildOtaAuthCmd(offset, image.header.copyOfRange(offset, offset + step)), base)
        }
        progress("正在准备备用区", 0.19f)
        val sectors = (image.data.size + TagProtocol.OTA_SECTOR_SIZE - 1) / TagProtocol.OTA_SECTOR_SIZE
        exchange(TagProtocol.buildOtaEraseCmd(base, sectors), base)
        for (verify in listOf(false, true)) {
            for (offset in image.data.indices step step) {
                val end = minOf(offset + step, image.data.size)
                val bytes = image.data.copyOfRange(offset, end)
                val packet = if (verify) TagProtocol.buildOtaVerifyCmd(base + offset, bytes)
                    else TagProtocol.buildOtaProgramCmd(base + offset, bytes)
                exchange(packet, base)
                val ratio = end.toFloat() / image.data.size
                progress(if (verify) "逐片校验" else "正在写入备用区", (if (verify) 0.56f else 0.20f) + ratio * 0.36f)
            }
        }
        progress("正在提交签名并重启", 0.94f)
        exchange(TagProtocol.buildOtaEndCmd(), base)
    }

    companion object {
        fun decode(packet: ByteArray, ack: ByteArray): Status {
            require(ack.size == 20 && packet.size >= 4 && ack[1] == packet[0] &&
                ack[2] == packet[2] && ack[3] == packet[3] && ack[19] == 1.toByte() &&
                String(ack, 4, 4, Charsets.US_ASCII) == "HT11") { "没有收到本次操作的有效应答" }
            val b = ByteBuffer.wrap(ack).order(ByteOrder.LITTLE_ENDIAN)
            return Status(ack[0].toInt() and 255, b.getInt(8), b.getInt(12),
                b.getShort(16).toInt() and 0xffff, ack[18].toInt() and 255)
        }
        private fun mac(address: String): List<Int> = address.split(':').map { it.toInt(16) }.also {
            require(it.size == 6 && it.all { b -> b in 0..255 })
        }
        fun maintenanceAddress(address: String): String =
            mac(address).mapIndexed { i, b -> if (i == 0) b xor 2 else b }
                .joinToString(":") { "%02X".format(Locale.ROOT, it) }
        fun isTarget(address: String, candidate: String, data: ByteArray?): Boolean {
            if (!maintenanceAddress(address).equals(candidate, true)) return false
            val id = mac(address)
            return data?.size == 6 && data[0] == 0x48.toByte() && data[1] == 0x4f.toByte() &&
                (0..3).all { data[2 + it] == id[5 - it].toByte() }
        }
    }
}
