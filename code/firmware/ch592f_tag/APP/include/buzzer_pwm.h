#ifndef __BUZZER_PWM_H__
#define __BUZZER_PWM_H__

#include <stdint.h>
#include <stdbool.h>
#include "huang_tag_config.h"

void Buzzer_Init(void);

/**
 * 启动/切换蜂鸣器响铃模式。
 * @param mode        响铃档位（0=静音, 1~4=倒车雷达四档, 5=单声, 6=三连音）
 * @param timeout_sec 自动静音超时秒数（防断连耗干 CR2032，默认 30s）
 * @param freq_hz     谐振频率 Hz（0=沿用当前频率，2500~5500=实时调谐）
 */
void Buzzer_SetMode(huang_buzz_mode_t mode, uint8_t timeout_sec, uint16_t freq_hz);

void Buzzer_Stop(void);
bool Buzzer_IsActive(void);
huang_buzz_mode_t Buzzer_GetMode(void);
uint16_t Buzzer_GetFreqHz(void);

/**
 * TMOS 定时驱动回调：需由应用任务按返回值间隔再次调度，返回 0 表示已停止。
 */
uint16_t Buzzer_ProcessStepMs(void);

#endif /* __BUZZER_PWM_H__ */
