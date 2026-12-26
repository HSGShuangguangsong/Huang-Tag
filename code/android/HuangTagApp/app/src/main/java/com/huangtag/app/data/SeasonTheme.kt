package com.huangtag.app.data

import android.content.Context
import java.util.Calendar

/**
 * Huang-tag 四季主题系统：
 * - 春（3~5月）：亮色瓷白 + 樱花粉落花动态特效
 * - 夏（6~8月）：亮色晴白 + 冰蓝晨露浮光特效
 * - 秋（9~11月）：暗色暖暮 + 鎏金秋叶飘落特效
 * - 冬（12~2月）：暗色曜石黑 + 飘雪小雪花动态特效
 */
enum class AppSeason(
    val code: String,
    val label: String,
    val badge: String,
    val effectLabel: String,
    val isLight: Boolean,
) {
    SPRING("spring", "春季 · 亮白落樱", "春·落樱", "粉色落花飘落", isLight = true),
    SUMMER("summer", "夏季 · 晴白微光", "夏·晴光", "晴空露光漂浮", isLight = true),
    AUTUMN("autumn", "秋季 · 暗夜落枫", "秋·落枫", "暖金秋叶飘落", isLight = false),
    WINTER("winter", "冬季 · 曜石飘雪", "冬·飘雪", "冬日小雪花飘落", isLight = false);

    companion object {
        /** 1..12 月份自动映射到对应季节（气象四季法：3-5春、6-8夏、9-11秋、12-2冬） */
        fun fromCalendarMonth(month1Based: Int): AppSeason = when (month1Based) {
            in 3..5 -> SPRING
            in 6..8 -> SUMMER
            in 9..11 -> AUTUMN
            else -> WINTER
        }

        fun currentCalendarSeason(calendar: Calendar = Calendar.getInstance()): AppSeason {
            val month = calendar.get(Calendar.MONTH) + 1
            return fromCalendarMonth(month)
        }
    }
}

enum class SeasonPreference(val code: String, val label: String) {
    AUTO("auto", "自动跟随季节"),
    SPRING("spring", "春 · 亮白落樱"),
    SUMMER("summer", "夏 · 晴白微光"),
    AUTUMN("autumn", "秋 · 暗夜落枫"),
    WINTER("winter", "冬 · 曜石飘雪");

    fun resolve(calendar: Calendar = Calendar.getInstance()): AppSeason = when (this) {
        AUTO -> AppSeason.currentCalendarSeason(calendar)
        SPRING -> AppSeason.SPRING
        SUMMER -> AppSeason.SUMMER
        AUTUMN -> AppSeason.AUTUMN
        WINTER -> AppSeason.WINTER
    }

    companion object {
        fun fromCode(code: String?): SeasonPreference =
            entries.firstOrNull { it.code == code } ?: AUTO
    }
}

class SeasonPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("huang_tag_season_v1", Context.MODE_PRIVATE)

    fun loadPreference(): SeasonPreference =
        SeasonPreference.fromCode(prefs.getString(KEY_SEASON_PREF, SeasonPreference.AUTO.code))

    fun savePreference(pref: SeasonPreference) {
        prefs.edit().putString(KEY_SEASON_PREF, pref.code).apply()
    }

    fun loadEffectsEnabled(): Boolean = prefs.getBoolean(KEY_EFFECTS_ENABLED, true)

    fun saveEffectsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_EFFECTS_ENABLED, enabled).apply()
    }

    companion object {
        private const val KEY_SEASON_PREF = "season_pref"
        private const val KEY_EFFECTS_ENABLED = "effects_enabled"
    }
}
