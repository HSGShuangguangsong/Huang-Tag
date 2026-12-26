#ifndef __BATTERY_ADC_H__
#define __BATTERY_ADC_H__

#include <stdint.h>

/**
 * 使用 CH592F 内部 CH_INTE_VBAT (Channel 14) 测量 CR2032 电池空载电压（毫伏）。
 * 无需外接分压电阻，静态漏电 0 uA。
 * 连续采样 8 次去掉最大值与最小值求均值，有效抑制噪声。
 */
uint16_t Battery_ReadVoltageMv(void);

/**
 * 将 CR2032 空载毫伏电压查表换算为 0~100% 剩余电量（与 Android TagProtocol 一致）。
 */
uint8_t Battery_VoltageToPercent(uint16_t mv);

#endif /* __BATTERY_ADC_H__ */
