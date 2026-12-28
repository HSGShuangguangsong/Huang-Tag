#ifndef TEST_CH59X_COMMON_H
#define TEST_CH59X_COMMON_H
/* Board I/O captured by host unit tests, never included by tools/build.py. */
#include <stdint.h>
enum {
    GPIO_Pin_12 = 1 << 12, GPIO_ModeOut_PP_5mA = 2, CH_PWM4 = 1,
    High_Level = 0, ENABLE = 1, DISABLE = 0,
    EEPROM_BLOCK_SIZE = 4096
};
void GPIOA_ModeCfg(unsigned pin, int mode);
void GPIOA_ResetBits(unsigned pin);
void PWMX_CLKCfg(unsigned div);
void PWMX_16bit_CycleCfg(unsigned ticks);
void PWMX_16bit_ACTOUT(unsigned channel, unsigned ticks, int active, int enable);
uint32_t EEPROM_READ(uint32_t addr, void *buf, uint32_t len);
uint32_t EEPROM_ERASE(uint32_t addr, uint32_t len);
uint32_t EEPROM_WRITE(uint32_t addr, const void *buf, uint32_t len);
#endif
