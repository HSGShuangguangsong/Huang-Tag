package com.huangtag.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class BuzzerMode(val code: Int, val label: String) {
    OFF(0, "静音"),
    SLOW(1, "慢滴 (远)"),
    MEDIUM(2, "中滴 (同屋)"),
    FAST(3, "快滴 (很近)"),
    RAPID(4, "急促滴 (就在手边)"),
    SINGLE_CHIRP(5, "单声提示"),
    ALERT_TRIPLE(6, "强提醒三连音");

    companion object {
        fun fromCode(code: Int): BuzzerMode = entries.firstOrNull { it.code == code } ?: OFF
    }
}

enum class TagCategory(val code: String, val label: String, val badge: String, val wireCode: Int) {
    KEYS("keys", "钥匙", "钥", 0),
    BAG("bag", "背包", "包", 1),
    WALLET("wallet", "钱包", "钱", 2),
    REMOTE("remote", "遥控器", "控", 3),
    OTHER("other", "物品", "物", 4);

    companion object {
        fun fromCode(code: String?): TagCategory = entries.firstOrNull { it.code == code } ?: KEYS
        fun fromWireCode(wireCode: Int): TagCategory = entries.firstOrNull { it.wireCode == wireCode } ?: KEYS
    }
}

data class HardwareTagMeta(
    val category: TagCategory,
    val name: String?,
)

enum class RadarZone(
    val title: String,
    val subtitle: String,
    val buzzerMode: BuzzerMode,
    val proximityRatio: Float,
) {
    FAR("远 / 可能隔墙", "信号偏弱，四处走动寻找更强方向", BuzzerMode.SLOW, 0.25f),
    MEDIUM("中 / 同房间内", "已进入附近区域，继续靠近", BuzzerMode.MEDIUM, 0.55f),
    NEAR("近 / 1~2 米内", "非常接近！留意听 4kHz 蜂鸣声", BuzzerMode.FAST, 0.80f),
    IMMEDIATE("就在手边 (<0.5m)", "已锁定！就在附近或夹缝里", BuzzerMode.RAPID, 1.00f),
}

data class ParsedAdvData(
    val protocolVersion: Int,
    val isRinging: Boolean,
    val isLowBattery: Boolean,
    val otaReady: Boolean,
    val batteryPercent: Int,
    val batteryMv: Int,
    val txPowerAt1m: Int,
    val shortId: Int,
)

data class TagTelemetry(
    val batteryMv: Int,
    val batteryPercent: Int,
    val buzzerMode: BuzzerMode,
    val resonantFreqHz: Int,
    val firmwareVersion: String,
)

data class SavedTagRecord(
    val address: String,
    val customName: String,
    val category: TagCategory,
    val shortIdHex: String,
    val lastBatteryPercent: Int,
    val lastBatteryMv: Int,
    val lastSeenMs: Long,
    val pendingHardwareSync: Boolean = false,
)

data class DiscoveredTag(
    val address: String,
    val advertisedName: String,
    val customName: String?,
    val category: TagCategory = TagCategory.KEYS,
    val isSaved: Boolean = false,
    val isOnline: Boolean = true,
    val shortIdHex: String,
    val rawRssi: Int,
    val smoothedRssi: Double,
    val txPowerAt1m: Int,
    val estimatedMeters: Double,
    val radarZone: RadarZone,
    val batteryPercent: Int,
    val batteryMv: Int,
    val isLowBattery: Boolean,
    val isRinging: Boolean,
    val otaReady: Boolean,
    val firmwareVersion: String? = null,
    val hardwareSynced: Boolean = false,
    val pendingHardwareSync: Boolean = false,
    val lastSeenMs: Long,
) {
    val displayName: String
        get() = customName?.takeIf { it.isNotBlank() }
            ?: if (shortIdHex.isNotEmpty()) "Huang-Tag #$shortIdHex" else advertisedName.ifBlank { "Huang-Tag" }
}

enum class ConnectionState(val label: String) {
    DISCONNECTED("未连接"),
    CONNECTING("连接中..."),
    CONNECTED("已连接"),
    DISCONNECTING("断开中..."),
}

sealed class OtaState {
    data object Idle : OtaState()
    data class Preparing(val stage: String) : OtaState()
    data class Current(val installed: String, val offered: String) : OtaState()
    data class Ready(val current: String, val version: String, val bytes: Int) : OtaState()
    data class InProgress(val stage: String, val progress: Float) : OtaState()
    data class Success(val message: String) : OtaState()
    data class Error(val message: String) : OtaState()
}

data class TagUiState(
    val hasBlePermissions: Boolean = false,
    val isBluetoothEnabled: Boolean = true,
    val isScanning: Boolean = false,
    val hapticEnabled: Boolean = true,
    val tags: List<DiscoveredTag> = emptyList(),
    val selectedAddress: String? = null,
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val activeBuzzerMode: BuzzerMode = BuzzerMode.OFF,
    val autoRadarRinging: Boolean = false,
    val tunedFreqHz: Int = TagProtocol.DEFAULT_RESONANT_HZ,
    val telemetry: TagTelemetry? = null,
    val otaState: OtaState = OtaState.Idle,
    val statusBanner: String? = null,
) {
    val selectedTag: DiscoveredTag?
        get() = tags.firstOrNull { it.address == selectedAddress }
}

/**
 * 指数移动平均 (EMA) + 3 dB 滞回防抖的倒车雷达档位判定器。
 * 避免站在阈值边界时蜂鸣节奏反复横跳。
 */
class RssiRadarFilter(
    private val alpha: Double = 0.30,
    private val hysteresisDb: Double = 3.0,
) {
    private var smoothed: Double? = null
    private var currentZone: RadarZone = RadarZone.FAR

    fun reset() {
        smoothed = null
        currentZone = RadarZone.FAR
    }

    fun update(rawRssi: Int): Pair<Double, RadarZone> {
        val next = smoothed?.let { it * (1.0 - alpha) + rawRssi * alpha } ?: rawRssi.toDouble()
        smoothed = next
        currentZone = classifyWithHysteresis(next, currentZone)
        return next to currentZone
    }

    private fun classifyWithHysteresis(rssi: Double, prev: RadarZone): RadarZone {
        val halfH = hysteresisDb / 2.0
        return when (prev) {
            RadarZone.FAR -> when {
                rssi >= -52.0 + halfH -> RadarZone.IMMEDIATE
                rssi >= -65.0 + halfH -> RadarZone.NEAR
                rssi >= -78.0 + halfH -> RadarZone.MEDIUM
                else -> RadarZone.FAR
            }
            RadarZone.MEDIUM -> when {
                rssi >= -52.0 + halfH -> RadarZone.IMMEDIATE
                rssi >= -65.0 + halfH -> RadarZone.NEAR
                rssi < -78.0 - halfH -> RadarZone.FAR
                else -> RadarZone.MEDIUM
            }
            RadarZone.NEAR -> when {
                rssi >= -52.0 + halfH -> RadarZone.IMMEDIATE
                rssi < -78.0 - halfH -> RadarZone.FAR
                rssi < -65.0 - halfH -> RadarZone.MEDIUM
                else -> RadarZone.NEAR
            }
            RadarZone.IMMEDIATE -> when {
                rssi < -78.0 - halfH -> RadarZone.FAR
                rssi < -65.0 - halfH -> RadarZone.MEDIUM
                rssi < -52.0 - halfH -> RadarZone.NEAR
                else -> RadarZone.IMMEDIATE
            }
        }
    }
}

/**
 * 本地持久化“我的物品”列表（MAC、备注名、分类、最近电量与最后在线时间），
 * 让 Tag 即使离线/超出蓝牙范围也能保留历史记录。
 */
class SavedTagStore(context: Context) {
    private val prefs = context.getSharedPreferences("huang_tag_saved_v1", Context.MODE_PRIVATE)

    fun loadAll(): Map<String, SavedTagRecord> {
        val raw = prefs.getString("records", null) ?: return emptyMap()
        val result = LinkedHashMap<String, SavedTagRecord>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val addr = obj.optString("address").uppercase()
                if (addr.isBlank()) continue
                result[addr] = SavedTagRecord(
                    address = addr,
                    customName = obj.optString("customName", ""),
                    category = TagCategory.fromCode(obj.optString("category", "keys")),
                    shortIdHex = obj.optString("shortIdHex", ""),
                    lastBatteryPercent = obj.optInt("lastBatteryPercent", 100),
                    lastBatteryMv = obj.optInt("lastBatteryMv", 3000),
                    lastSeenMs = obj.optLong("lastSeenMs", 0L),
                    pendingHardwareSync = obj.optBoolean("pendingHardwareSync", false),
                )
            }
        } catch (_: Exception) {
        }
        return result
    }

    fun upsert(record: SavedTagRecord) {
        val map = loadAll().toMutableMap()
        map[record.address.uppercase()] = record.copy(address = record.address.uppercase())
        saveAll(map.values)
    }

    fun remove(address: String) {
        val map = loadAll().toMutableMap()
        map.remove(address.uppercase())
        saveAll(map.values)
    }

    private fun saveAll(records: Collection<SavedTagRecord>) {
        val arr = JSONArray()
        for (r in records) {
            arr.put(
                JSONObject().apply {
                    put("address", r.address)
                    put("customName", r.customName)
                    put("category", r.category.code)
                    put("shortIdHex", r.shortIdHex)
                    put("lastBatteryPercent", r.lastBatteryPercent)
                    put("lastBatteryMv", r.lastBatteryMv)
                    put("lastSeenMs", r.lastSeenMs)
                    put("pendingHardwareSync", r.pendingHardwareSync)
                }
            )
        }
        prefs.edit().putString("records", arr.toString()).apply()
    }
}
