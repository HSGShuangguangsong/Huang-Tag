package com.huangtag.app.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlin.math.pow

/**
 * Huang-Tag BLE & WCH BLE OTA 通信协议定义（与 CH592F 固件字节级严格一致）。
 *
 * 签名升级协议与地址见 ch592f_tag/BOOT/ht_ota.c。
 */
object TagProtocol {
    // 1. 标准蓝牙电池服务 (Battery Service)
    val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180F-0000-1000-8000-00805F9B34FB")
    val BATTERY_LEVEL_CHAR_UUID: UUID = UUID.fromString("00002A19-0000-1000-8000-00805F9B34FB")
    val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

    // 2. Huang-Tag 自定义寻物与遥测服务
    val TAG_SERVICE_UUID: UUID = UUID.fromString("0000FF10-0000-1000-8000-00805F9B34FB")
    val BUZZER_CTRL_CHAR_UUID: UUID = UUID.fromString("0000FF11-0000-1000-8000-00805F9B34FB")
    val TELEMETRY_CHAR_UUID: UUID = UUID.fromString("0000FF12-0000-1000-8000-00805F9B34FB")
    val OTA_TRIGGER_CHAR_UUID: UUID = UUID.fromString("0000FF13-0000-1000-8000-00805F9B34FB")
    val ALIAS_CHAR_UUID: UUID = UUID.fromString("0000FF14-0000-1000-8000-00805F9B34FB")
    const val ALIAS_MAX_UTF8_BYTES: Int = 18

    // 3. 沁恒 CH592F 兼容 BLE OTA 引导服务 (IAP Bootloader 模式激活)
    val WCH_OTA_SERVICE_UUID: UUID = UUID.fromString("0000FEE0-0000-1000-8000-00805F9B34FB")
    val WCH_OTA_CHANNEL_UUID: UUID = UUID.fromString("0000FEE1-0000-1000-8000-00805F9B34FB")

    // 广播包厂商数据参数
    const val MANUFACTURER_ID: Int = 0xFFFF
    const val MAGIC_0: Byte = 0x48 // 'H'
    const val MAGIC_1: Byte = 0x54 // 'T'
    const val PROTOCOL_VERSION: Int = 0x01

    // 状态标志位
    const val FLAG_RINGING: Int = 1 shl 0
    const val FLAG_LOW_BATTERY: Int = 1 shl 1
    const val FLAG_OTA_READY: Int = 1 shl 2

    // 默认声学参数
    const val DEFAULT_RESONANT_HZ: Int = 4000
    const val MIN_FREQ_HZ: Int = 2500
    const val MAX_FREQ_HZ: Int = 5500
    const val DEFAULT_RING_TIMEOUT_SEC: Int = 30
    fun ringTimeout(mode: BuzzerMode): Int = when (mode) {
        BuzzerMode.ALERT_TRIPLE -> 3  // Three clusters of three chirps
        BuzzerMode.OFF, BuzzerMode.SINGLE_CHIRP -> 1
        else -> DEFAULT_RING_TIMEOUT_SEC
    }

    // OTA 触发魔数 "OTA!"
    val OTA_TRIGGER_MAGIC: ByteArray = byteArrayOf(0x4F, 0x54, 0x41, 0x21)

    // WCH CH592 OTA_IAP 指令集
    const val CMD_IAP_PROM: Byte = 0x80.toByte()
    const val CMD_IAP_ERASE: Byte = 0x81.toByte()
    const val CMD_IAP_VERIFY: Byte = 0x82.toByte()
    const val CMD_IAP_END: Byte = 0x83.toByte()
    const val CMD_IAP_INFO: Byte = 0x84.toByte()

    // HTF1 为 R1.1 独立签名协议。仅能写入 IAP 指定的非活动槽。
    const val CMD_IAP_AUTH: Byte = 0x85.toByte()
    const val OTA_IMAGE_A_BASE_ADDR: Int = 0x00001000
    const val OTA_IMAGE_B_BASE_ADDR: Int = 0x00040000
    const val OTA_MAX_IMAGE_BYTES: Int = 56 * 1024
    const val OTA_MIN_IMAGE_BYTES: Int = 1024
    const val OTA_SECTOR_SIZE: Int = 4096

    /**
     * 解析 Android ScanRecord.getManufacturerSpecificData(0xFFFF) 返回的 10 字节载荷。
     * 注意：Android 已剥离前 2 字节 Company ID (0xFFFF)，此处 data[0..9] 直接对应 Magic("HT") 起始内容。
     */
    fun parseManufacturerData(data: ByteArray?): ParsedAdvData? {
        if (data == null || data.size < 10) return null
        if (data[0] != MAGIC_0 || data[1] != MAGIC_1) return null
        val version = data[2].toInt() and 0xFF
        val flags = data[3].toInt() and 0xFF
        val batteryPercent = (data[4].toInt() and 0xFF).coerceIn(0, 100)
        val batteryMv = (data[5].toInt() and 0xFF) or ((data[6].toInt() and 0xFF) shl 8)
        val txPowerAt1m = data[7].toInt() // signed int8
        val shortId = (data[8].toInt() and 0xFF) or ((data[9].toInt() and 0xFF) shl 8)
        return ParsedAdvData(
            protocolVersion = version,
            isRinging = (flags and FLAG_RINGING) != 0,
            isLowBattery = (flags and FLAG_LOW_BATTERY) != 0 || batteryPercent < 20,
            otaReady = (flags and FLAG_OTA_READY) != 0,
            batteryPercent = batteryPercent,
            batteryMv = batteryMv,
            txPowerAt1m = txPowerAt1m,
            shortId = shortId,
        )
    }

    /**
     * 编码 0xFF11 蜂鸣控制特征值（4 字节）：[mode, timeoutSec, freqLo, freqHi]
     * freqHz = 0 表示沿用标签当前频率（初始为 4000 Hz）；传入 2500..5500 用于在线扫频找最响共鸣点。
     */
    fun encodeBuzzerCommand(
        mode: BuzzerMode,
        timeoutSec: Int = ringTimeout(mode),
        freqHz: Int = 0,
    ): ByteArray {
        val clampedTimeout = timeoutSec.coerceIn(1, 30)
        val clampedFreq = if (freqHz == 0) 0 else freqHz.coerceIn(MIN_FREQ_HZ, MAX_FREQ_HZ)
        return byteArrayOf(
            mode.code.toByte(),
            clampedTimeout.toByte(),
            (clampedFreq and 0xFF).toByte(),
            ((clampedFreq ushr 8) and 0xFF).toByte(),
        )
    }

    /**
     * 按完整字符边界裁剪 UTF-8 名称（最多 18 字节 = 6 个汉字或 18 个字母），剔除控制字符。
     */
    fun trimToMaxUtf8Bytes(raw: String, maxBytes: Int = ALIAS_MAX_UTF8_BYTES): String {
        val cleaned = buildString {
            for (ch in raw.trim()) {
                if (ch.code >= 0x20) append(ch)
            }
        }
        val sb = StringBuilder()
        var used = 0
        var i = 0
        while (i < cleaned.length) {
            val cp = cleaned.codePointAt(i)
            val charStr = String(Character.toChars(cp))
            val len = charStr.toByteArray(Charsets.UTF_8).size
            if (used + len > maxBytes) break
            sb.append(charStr)
            used += len
            i += Character.charCount(cp)
        }
        return sb.toString().trim()
    }

    /**
     * 编码 0xFF14 硬件别名特征值：[category(1B), utf8_name(0..18B)]，总长 1..19 字节（适配默认 MTU 23）。
     */
    fun encodeHardwareAlias(name: String, category: TagCategory): ByteArray {
        val utf8 = trimToMaxUtf8Bytes(name).toByteArray(Charsets.UTF_8)
        return byteArrayOf(category.wireCode.toByte()) + utf8
    }

    /**
     * 解析 0xFF14 特征值或 Scan Response 0x16 (UUID 0xFF10) Service Data 中的硬件别名。
     */
    fun parseHardwareAlias(data: ByteArray?): HardwareTagMeta? {
        if (data == null || data.isEmpty() || data.size > 1 + ALIAS_MAX_UTF8_BYTES) return null
        val catCode = data[0].toInt() and 0xFF
        if (catCode !in 0..4) return null
        for (i in 1 until data.size) {
            if ((data[i].toInt() and 0xFF) < 0x20) return null
        }
        val decoded = if (data.size > 1) {
            String(data, 1, data.size - 1, Charsets.UTF_8).trim().ifBlank { null }
        } else {
            null
        }
        return HardwareTagMeta(category = TagCategory.fromWireCode(catCode), name = decoded)
    }

    /**
     * 解析 0xFF12 遥测特征值（8 字节）：[mv_lo, mv_hi, pct, buzz_mode, freq_lo, freq_hi, fw_maj, fw_min]
     */
    fun parseTelemetry(data: ByteArray?): TagTelemetry? {
        if (data == null || data.size < 8) return null
        val mv = (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8)
        val pct = (data[2].toInt() and 0xFF).coerceIn(0, 100)
        val mode = BuzzerMode.fromCode(data[3].toInt() and 0xFF)
        val freq = (data[4].toInt() and 0xFF) or ((data[5].toInt() and 0xFF) shl 8)
        val fwMajor = data[6].toInt() and 0xFF
        val fwMinor = data[7].toInt() and 0xFF
        return TagTelemetry(
            batteryMv = mv,
            batteryPercent = pct,
            buzzerMode = mode,
            resonantFreqHz = if (freq in MIN_FREQ_HZ..MAX_FREQ_HZ) freq else DEFAULT_RESONANT_HZ,
            firmwareVersion = "$fwMajor.$fwMinor",
        )
    }

    /**
     * CR2032 空载电压 (mV) 到剩余电量百分比 (%) 的非线性查表映射（与 CH592F 固件一致）。
     */
    fun voltageToPercent(mv: Int): Int {
        val table = intArrayOf(
            3050, 100,
            2950, 85,
            2880, 65,
            2800, 45,
            2700, 25,
            2550, 10,
            2350, 0,
        )
        if (mv >= table[0]) return 100
        if (mv <= table[table.size - 2]) return 0
        var i = 0
        while (i < table.size - 2) {
            val vHi = table[i]
            val pHi = table[i + 1]
            val vLo = table[i + 2]
            val pLo = table[i + 3]
            if (mv in vLo..vHi) {
                return pLo + (mv - vLo) * (pHi - pLo) / (vHi - vLo)
            }
            i += 2
        }
        return 0
    }

    /**
     * 对数路径损耗模型估测室内距离（米）。室内多径环境取 n ≈ 2.4。
     */
    fun estimateDistanceMeters(
        rssiDbm: Double,
        txPowerAt1m: Int = -59,
        pathLossExponent: Double = 2.4,
    ): Double {
        if (rssiDbm >= 0.0) return 0.1
        val exponent = (txPowerAt1m - rssiDbm) / (10.0 * pathLossExponent)
        return 10.0.pow(exponent).coerceIn(0.1, 50.0)
    }

    // -----------------------------------------------------------------------
    // WCH CH592 BLE OTA 指令帧构造 (与 CH592 OTA_IAP Bootloader 协议对齐)
    // 帧头固定格式：[cmd(1B), len(1B), addr_div16_lo(1B), addr_div16_hi(1B), payload...]
    // -----------------------------------------------------------------------

    fun buildOtaInfoCmd(): ByteArray = byteArrayOf(CMD_IAP_INFO, 0x00, 0x00, 0x00)

    fun buildOtaAuthCmd(offset: Int, headerChunk: ByteArray): ByteArray {
        require(offset in 0..112 && offset % 16 == 0 && headerChunk.isNotEmpty())
        require(headerChunk.size % 16 == 0 && offset + headerChunk.size <= 128)
        return byteArrayOf(CMD_IAP_AUTH, headerChunk.size.toByte(), (offset / 16).toByte(), 0) + headerChunk
    }

    fun buildOtaEraseCmd(startAddr: Int, blockCount4k: Int): ByteArray {
        require(startAddr == OTA_IMAGE_A_BASE_ADDR || startAddr == OTA_IMAGE_B_BASE_ADDR)
        require(blockCount4k in 1..OTA_MAX_IMAGE_BYTES / OTA_SECTOR_SIZE)
        val addrUnit = startAddr ushr 4
        return ByteBuffer.allocate(6).order(ByteOrder.LITTLE_ENDIAN)
            .put(CMD_IAP_ERASE)
            .put(2.toByte())
            .putShort(addrUnit.toShort())
            .putShort(blockCount4k.toShort())
            .array()
    }

    private fun requireValidChunk(address: Int, chunk: ByteArray) {
        require(address % 16 == 0 && chunk.size in 16..128 && chunk.size % 16 == 0)
        val base = if (address >= OTA_IMAGE_B_BASE_ADDR) OTA_IMAGE_B_BASE_ADDR else OTA_IMAGE_A_BASE_ADDR
        require(address >= base && address <= base + OTA_MAX_IMAGE_BYTES - chunk.size)
        require(address % 256 + chunk.size <= 256)
    }

    fun buildOtaProgramCmd(address: Int, chunk: ByteArray): ByteArray {
        requireValidChunk(address, chunk)
        val addrUnit = address ushr 4
        return ByteBuffer.allocate(4 + chunk.size).order(ByteOrder.LITTLE_ENDIAN)
            .put(CMD_IAP_PROM)
            .put(chunk.size.toByte())
            .putShort(addrUnit.toShort())
            .put(chunk)
            .array()
    }

    fun buildOtaVerifyCmd(address: Int, chunk: ByteArray): ByteArray {
        requireValidChunk(address, chunk)
        val addrUnit = address ushr 4
        return ByteBuffer.allocate(4 + chunk.size).order(ByteOrder.LITTLE_ENDIAN)
            .put(CMD_IAP_VERIFY)
            .put(chunk.size.toByte())
            .putShort(addrUnit.toShort())
            .put(chunk)
            .array()
    }

    fun buildOtaEndCmd(): ByteArray = byteArrayOf(CMD_IAP_END, 0x00, 0x00, 0x00)
}
