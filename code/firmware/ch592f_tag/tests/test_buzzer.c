/* Build and exercise the same sound scheduler as on PA12. Only replace GPIO/PWM. */
#include "CH59x_common.h"
#include "buzzer_pwm.h"
#ifdef NDEBUG
#error "Host checks require enabled assertions (compile with -UNDEBUG)"
#endif
#include <assert.h>
#include <stdio.h>

static unsigned period, enabled, low;
void GPIOA_ModeCfg(unsigned pin, int mode) {
    assert(pin == GPIO_Pin_12 && mode == GPIO_ModeOut_PP_5mA);
}
void GPIOA_ResetBits(unsigned pin) {
    assert(pin == GPIO_Pin_12);
    low = 1;
}
void PWMX_CLKCfg(unsigned div) { assert(div == 60); }
void PWMX_16bit_CycleCfg(unsigned ticks) {
    assert(ticks >= 181 && ticks <= 400);
    period = ticks;
}
void PWMX_16bit_ACTOUT(unsigned channel, unsigned ticks, int active, int enable) {
    assert(channel == CH_PWM4 && active == High_Level);
    enabled = enable;
    if (enable) {
        assert(ticks == 4 && ticks * 40 < period);
        low = 0;
    } else assert(ticks == 0);
}

static int play(unsigned mode, unsigned seconds, unsigned hz) {
    Buzzer_Stop();
    Buzzer_SetMode((huang_buzz_mode_t)mode, seconds, hz);
    unsigned total = 0, count = 0;
    while (Buzzer_IsActive()) {
        unsigned wait = Buzzer_ProcessStepMs();
        if (enabled) {
            if (mode == BUZZ_MODE_ALERT_TRIPLE) {
                assert(wait == 80);
                assert(total == 1070 * (count / 3) + 170 * (count % 3));
            }
            ++count;
        } else assert(low);
        total += wait;
        assert(total <= (seconds && seconds <= 30 ? seconds : 30)*1000);
        assert(wait || !Buzzer_IsActive());
    }
    assert(!enabled && low && Buzzer_GetMode() == BUZZ_MODE_OFF);
    if (mode == BUZZ_MODE_ALERT_TRIPLE && seconds == 3) assert(total == 2560);
    return (int)count;
}
int main(void) {
    Buzzer_Init();
    assert(!enabled && low && !Buzzer_IsActive());
    assert(play(6, 3, 4000) == 9 && period == 250);
    assert(play(5, 1, 2500) == 1 && period == 400);
    assert(play(5, 1, 5500) == 1 && period == 181);
    assert(play(0, 3, 0) == 0 && play(7, 3, 0) == 0);
    for (unsigned m = 1; m <= 6; ++m) {
        for (unsigned seconds=1;seconds<=30;++seconds) assert(play(m, seconds, 4060) > 0);
        assert(play(m, 250, 4060) > 0);
        assert(play(m, 0, 0) > 0);
        Buzzer_SetMode((huang_buzz_mode_t)m, 3, 4000);
        assert(Buzzer_ProcessStepMs() > 0 && enabled);
        Buzzer_Stop();
        assert(!enabled && low && Buzzer_ProcessStepMs() == 0);
    }
    puts("PASS PA12 PWM timing and limits, 3 x 3 chirps in 2560 ms, single chirp, all modes & stop");
    return 0;
}
