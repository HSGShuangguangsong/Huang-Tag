#include "buzzer_pwm.h"
#include "CH59x_common.h"

/* PA12 / PWM4. Keep switched on-time independent of the acoustic frequency. */
static huang_buzz_mode_t s_mode = BUZZ_MODE_OFF;
static uint16_t s_freq_hz = HUANG_TAG_DEFAULT_FREQ_HZ;
static uint32_t s_remain_ms = 0;
static uint8_t s_phase = 0;       /* 0 = 准备发声, 1 = 正在发声 */
static uint8_t s_triple_cnt = 0;

static void pwm_hardware_on(uint16_t freq_hz)
{
    uint32_t period_us = 1000000UL / (uint32_t)freq_hz;
    uint16_t duty_us = HUANG_TAG_FLYBACK_TON_US;

    if (period_us > 65000UL) period_us = 65000UL;
    if (duty_us >= period_us / 2U) duty_us = (uint16_t)(period_us / 4U);

    /* PA12 设为推挽输出驱动 AO3400A 栅极 */
    GPIOA_ModeCfg(HUANG_TAG_BUZZER_PIN, GPIO_ModeOut_PP_5mA);
    PWMX_CLKCfg(60); /* 60MHz / 60 = 1 MHz (1 us/tick) */
    PWMX_16bit_CycleCfg((uint16_t)period_us);
    PWMX_16bit_ACTOUT(CH_PWM4, duty_us, High_Level, ENABLE);
}

static void pwm_hardware_off(void)
{
    PWMX_16bit_ACTOUT(CH_PWM4, 0, High_Level, DISABLE);
    /* 强制拉低 PA12，配合 R1=100k 下拉彻底截止 AO3400A（需实测漏电） */
    GPIOA_ResetBits(HUANG_TAG_BUZZER_PIN);
    GPIOA_ModeCfg(HUANG_TAG_BUZZER_PIN, GPIO_ModeOut_PP_5mA);
}

void Buzzer_Init(void)
{
    s_mode = BUZZ_MODE_OFF;
    s_freq_hz = HUANG_TAG_DEFAULT_FREQ_HZ;
    s_remain_ms = 0;
    s_phase = 0;
    pwm_hardware_off();
}

void Buzzer_Stop(void)
{
    s_mode = BUZZ_MODE_OFF;
    s_remain_ms = 0;
    s_phase = 0;
    s_triple_cnt = 0;
    pwm_hardware_off();
}

void Buzzer_SetMode(huang_buzz_mode_t mode, uint8_t timeout_sec, uint16_t freq_hz)
{
    if (freq_hz >= HUANG_TAG_MIN_FREQ_HZ && freq_hz <= HUANG_TAG_MAX_FREQ_HZ)
    {
        s_freq_hz = freq_hz;
    }

    if (mode == BUZZ_MODE_OFF || mode > BUZZ_MODE_ALERT_TRIPLE)
    {
        Buzzer_Stop();
        return;
    }

    s_mode = mode;
    s_phase = 0;
    s_triple_cnt = 0;
    if (timeout_sec == 0) timeout_sec = 30;
    if (timeout_sec > 30) timeout_sec = 30;
    s_remain_ms = (uint32_t)timeout_sec * 1000UL;
}

bool Buzzer_IsActive(void)
{
    return (s_mode != BUZZ_MODE_OFF);
}

huang_buzz_mode_t Buzzer_GetMode(void)
{
    return s_mode;
}

uint16_t Buzzer_GetFreqHz(void)
{
    return s_freq_hz;
}

uint16_t Buzzer_ProcessStepMs(void)
{
    if (s_mode == BUZZ_MODE_OFF)
    {
        pwm_hardware_off();
        return 0;
    }

    uint16_t on_ms = 80;
    uint16_t off_ms = 520;

    switch (s_mode)
    {
        case BUZZ_MODE_SLOW:         on_ms = 80; off_ms = 1120; break;
        case BUZZ_MODE_MEDIUM:       on_ms = 80; off_ms = 520;  break;
        case BUZZ_MODE_FAST:         on_ms = 70; off_ms = 180;  break;
        case BUZZ_MODE_RAPID:        on_ms = 60; off_ms = 70;   break;
        case BUZZ_MODE_SINGLE_CHIRP: on_ms = 90; off_ms = 0;    break;
        case BUZZ_MODE_ALERT_TRIPLE:
            on_ms = 80;
            off_ms = (s_triple_cnt < 2) ? 90 : 650;
            break;
        default:
            Buzzer_Stop();
            return 0;
    }

    if (s_phase == 0)
    {
        /* 进入脉冲发声阶段 */
        pwm_hardware_on(s_freq_hz);
        s_phase = 1;
        return on_ms;
    }
    else
    {
        /* 进入静音回充阶段（让 2x47uF 储能电容快速恢复电压） */
        pwm_hardware_off();
        s_phase = 0;

        if (s_mode == BUZZ_MODE_SINGLE_CHIRP)
        {
            Buzzer_Stop();
            return 0;
        }

        if (s_mode == BUZZ_MODE_ALERT_TRIPLE)
        {
            s_triple_cnt = (uint8_t)((s_triple_cnt + 1) % 3);
        }

        uint32_t elapsed = (uint32_t)on_ms + (uint32_t)off_ms;
        /* Only schedule another pulse when the entire ON time fits.
         * A long rapid sequence must never start a final pulse past its budget. */
        if (s_remain_ms < elapsed + on_ms)
        {
            Buzzer_Stop();
            return 0;
        }
        s_remain_ms -= elapsed;
        return off_ms;
    }
}
