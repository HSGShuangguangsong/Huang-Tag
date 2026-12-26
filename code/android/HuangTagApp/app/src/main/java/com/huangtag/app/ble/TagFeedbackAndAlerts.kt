package com.huangtag.app.ble

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.huangtag.app.R
import com.huangtag.app.data.RadarZone
import java.util.concurrent.ConcurrentHashMap

/**
 * 全机型兼容触觉震动反馈（覆盖骁龙 / 天玑 / 麒麟鸿蒙 / 三星 Exynos 与线性/转子马达）。
 */
class HapticRadarFeedback(private val context: Context) {
    private var lastPulseMs = 0L

    fun pulseForZone(zone: RadarZone) {
        val intervalMs = when (zone) {
            RadarZone.IMMEDIATE -> 320L
            RadarZone.NEAR -> 650L
            RadarZone.MEDIUM -> 1250L
            RadarZone.FAR -> return
        }
        val now = System.currentTimeMillis()
        if (now - lastPulseMs < intervalMs) return
        lastPulseMs = now

        val durationMs = when (zone) {
            RadarZone.IMMEDIATE -> 32L
            RadarZone.NEAR -> 22L
            RadarZone.MEDIUM -> 14L
            RadarZone.FAR -> return
        }
        val rawAmplitude = when (zone) {
            RadarZone.IMMEDIATE -> 220
            RadarZone.NEAR -> 150
            RadarZone.MEDIUM -> 90
            RadarZone.FAR -> return
        }
        try {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            // 部分天玑 / 鸿蒙中端机或转子马达不支持自定义震动强度，自动回退 DEFAULT_AMPLITUDE 防止无震感或异常
            val amplitude = if (vibrator.hasAmplitudeControl()) rawAmplitude else VibrationEffect.DEFAULT_AMPLITUDE
            val effect = VibrationEffect.createOneShot(durationMs, amplitude)
            vibrator.vibrate(effect)
        } catch (_: Exception) {
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            mgr?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}

/**
 * 低电量提醒与 BLE OTA 升级结果通知（兼容 Android 8.0~16、鸿蒙与三星 One UI 通知渠道）。
 */
class TagNotifier(private val context: Context) {
    private val notifiedLowBattery = ConcurrentHashMap.newKeySet<String>()

    init {
        ensureChannels()
    }

    private fun ensureChannels() {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val alertChannel = NotificationChannel(
            CHANNEL_ALERTS,
            "Huang-Tag 低电与升级提醒",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "CR2032 电池电量低于 20% 预警以及蓝牙 OTA 升级结果通知"
        }
        mgr.createNotificationChannel(alertChannel)
    }

    fun notifyLowBatteryOnce(address: String, tagName: String, percent: Int, mv: Int) {
        if (!notifiedLowBattery.add(address)) return
        postNotification(
            id = address.hashCode() and 0x7FFFFFFF,
            title = "电量偏低：$tagName",
            body = "剩余电量 $percent%（${mv} mV），建议尽快更换 CR2032 纽扣电池。",
        )
    }

    fun notifyOtaResult(success: Boolean, message: String) {
        postNotification(
            id = 9001,
            title = if (success) "Huang-Tag 蓝牙升级成功" else "Huang-Tag 蓝牙升级中断",
            body = message,
        )
    }

    private fun postNotification(id: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        try {
            val notif = NotificationCompat.Builder(context, CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_status)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(context).notify(id, notif)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val CHANNEL_ALERTS = "huang_tag_alerts"
    }
}
