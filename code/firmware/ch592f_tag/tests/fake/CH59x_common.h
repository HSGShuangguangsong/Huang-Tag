#ifndef TEST_CH59X_COMMON_H
#define TEST_CH59X_COMMON_H
/* Board I/O captured by test_buzzer.c, never included by tools/build.py. */
#include <stdint.h>
enum {
    GPIO_Pin_12 = 1 << 12, GPIO_ModeOut_PP_5mA = 2, CH_PWM4 = 1,
    High_Level = 0, ENABLE = 1, DISABLE = 0
};
void GPIOA_ModeCfg(unsigned pin, int mode);
void GPIOA_ResetBits(unsigned pin);
void PWMX_CLKCfg(unsigned div);
void PWMX_16bit_CycleCfg(unsigned ticks);
void PWMX_16bit_ACTOUT(unsigned channel, unsigned ticks, int active, int enable);
#endif
