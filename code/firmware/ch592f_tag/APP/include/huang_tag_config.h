#ifndef __HUANG_TAG_CONFIG_H__
#define __HUANG_TAG_CONFIG_H__

/* ============================================================================
 * Huang-Tag R1.1 沁恒 CH592F 系统配置头文件
 * 适配 openwch/ch592 官方 BLE SDK + MounRiver Studio
 * 极简硬件 BOM（14 颗件）：
 *   - 内部 32kHz RC (省去外部 32.768kHz 晶振与 2 颗电容)
 *   - 内部 DC-DC 降压 (VSW -> 10uH -> VDCID/VDCIA)
 *   - 内部 CH_INTE_VBAT (CH14) 零漏电电池采压 (省去外部分压电阻)
 *   - PA12 / PWM4 短占空比反激驱动 100uH NR3015 + AO3400A (短脉冲驱动 Ø15mm 压电片)
 * ============================================================================ */

#include <stdint.h>

/* 编译时固件版本，对应签名头的 16 位版本字段。 */
#define HUANG_TAG_FW_MAJOR (HT_VERSION >> 8)
#define HUANG_TAG_FW_MINOR (HT_VERSION & 255)

/* BLE 广播与低功耗参数 */
#define HUANG_TAG_ADV_NAME             "HuangTag"
#define HUANG_TAG_ADV_INTERVAL_UNITS   1600     /* 1600 * 0.625ms = 1000 ms (待机电流需实测) */
#define HUANG_TAG_CONN_MIN_INTERVAL    36       /* 45 ms */
#define HUANG_TAG_CONN_MAX_INTERVAL    72       /* 90 ms */
/* 首板前估值。装壳后用各档 1 m RSSI 中位数分别校准，不代表射频输出功率。 */
#define HUANG_TAG_TX_POWER_AT_1M       (-55)
#define HUANG_TAG_RSSI_1M_ECO          (-59)
#define HUANG_TAG_TX_ECO_MV            2800u
#define HUANG_TAG_TX_RESTORE_MV        2900u

/* 厂商广播数据协议帧头（与 Android TagProtocol.kt 字节级一致） */
#define HUANG_TAG_COMPANY_ID_LO        0xFF
#define HUANG_TAG_COMPANY_ID_HI        0xFF
#define HUANG_TAG_MAGIC_0              0x48     /* 'H' */
#define HUANG_TAG_MAGIC_1              0x54     /* 'T' */
#define HUANG_TAG_PROTO_VER            0x01

#define HUANG_TAG_FLAG_RINGING         (1U << 0)
#define HUANG_TAG_FLAG_LOW_BATT        (1U << 1)
#define HUANG_TAG_FLAG_OTA_READY       (1U << 2)

/* GATT 自定义服务与特征值 16-bit UUID */
#define HUANG_TAG_SVC_UUID             0xFF10
#define HUANG_TAG_CHAR_BUZZER_UUID     0xFF11   /* Write/Read: [mode, timeout_s, freq_lo, freq_hi] */
#define HUANG_TAG_CHAR_TELEM_UUID      0xFF12   /* Read/Notify: [mv_lo, mv_hi, pct, mode, freq_lo, freq_hi, maj, min] */
#define HUANG_TAG_CHAR_OTA_TRIG_UUID   0xFF13   /* Write: "OTA!" (4F 54 41 21) -> 重启进入 IAP OTA */
#define HUANG_TAG_CHAR_ALIAS_UUID      0xFF14   /* Read/Write: [cat(1B), utf8_name(0..18B)] -> DataFlash 持久化 + 广播同步 */

#define HUANG_TAG_ALIAS_MAX_BYTES      18       /* 1 + 18 = 19B <= 20B (默认 MTU 23)，且 ScanRsp 总长 <= 29B <= 31B */
#define HUANG_TAG_CATEGORY_MAX         4        /* 0=keys, 1=bag, 2=wallet, 3=remote, 4=other */

/* 压电片声学与 100uH NR3015 短占空比反激驱动参数 */
#define HUANG_TAG_BUZZER_PIN           GPIO_Pin_12  /* PA12 = CH_PWM4 */
#define HUANG_TAG_DEFAULT_FREQ_HZ      4000         /* 与手机默认值一致。首件合壳后实测调谐。 */
#define HUANG_TAG_MIN_FREQ_HZ          2500
#define HUANG_TAG_MAX_FREQ_HZ          5500
/* R1.1 100 µH，保守试板脉宽。首件核对峰值电流和漏极波形。 */
#define HUANG_TAG_FLYBACK_TON_US 4

/* 电池采样与低电阈值 */
#define HUANG_TAG_BATT_SAMPLE_PERIOD_S 1800         /* 待机每 30 分钟采一次空载电压 */
#define HUANG_TAG_BATT_LOW_PCT         20
#define HUANG_TAG_BATT_QUIET_DELAY_MS  2000         /* 停铃后静置 2s 待电容/电池恢复再测压 */

/* 蜂鸣器模式枚举（与 Android BuzzerMode 完全一致） */
typedef enum {
    BUZZ_MODE_OFF          = 0,
    BUZZ_MODE_SLOW         = 1, /* 远 / 隔墙: 响 80ms / 停 1120ms */
    BUZZ_MODE_MEDIUM       = 2, /* 中 / 同屋: 响 80ms / 停 520ms  */
    BUZZ_MODE_FAST         = 3, /* 近 / 1-2m: 响 70ms / 停 180ms  */
    BUZZ_MODE_RAPID        = 4, /* 手边<0.5m: 响 60ms / 停 70ms   */
    BUZZ_MODE_SINGLE_CHIRP = 5, /* 单声短提示 (扫频试听/OTA确认)   */
    BUZZ_MODE_ALERT_TRIPLE = 6  /* 强力三连音                      */
} huang_buzz_mode_t;

#endif /* __HUANG_TAG_CONFIG_H__ */
