#include "battery_adc.h"
#include "CH59x_common.h"

#define VBAT_SAMPLE_COUNT   8

/* CH592F 内部 VINTA 基准电压典型值 1050 mV，-12dB PGA 增益下换算公式遵循 WCH 官方 EVT */
static uint16_t adc_raw_to_mv(int32_t raw_avg)
{
    const int32_t vref_mv = 1050;
    int32_t mv = (raw_avg * vref_mv) / 512 - 3 * vref_mv;
    if (mv < 1500) mv = 1500;
    if (mv > 5000) mv = 5000; /* Keep abnormal values visible to the OTA voltage guard. */
    return (uint16_t)mv;
}

uint16_t Battery_ReadVoltageMv(void)
{
    int16_t rough_calib;
    int32_t sum = 0;
    int32_t min_v = 0x7FFF;
    int32_t max_v = -0x7FFF;

    /* 1. 初始化 CH592 内部电池通道采样 (CH_INTE_VBAT = 0x0E) */
    ADC_InterBATSampInit();
    ADC_ChannelCfg(CH_INTE_VBAT);
    rough_calib = ADC_DataCalib_Rough();

    /* 2. 丢弃首次切换通道的瞬态读数 */
    (void)ADC_ExcutSingleConver();

    /* 3. 采集 8 次并去极值求平均 */
    for (uint8_t i = 0; i < VBAT_SAMPLE_COUNT; i++)
    {
        int32_t val = (int32_t)ADC_ExcutSingleConver() + rough_calib;
        if (val < min_v) min_v = val;
        if (val > max_v) max_v = val;
        sum += val;
    }

    /* 4. 采样完成后立即关闭 ADC 电源，待机电流需装板实测 */
    R8_ADC_CFG &= ~RB_ADC_POWER_ON;

    int32_t avg = (sum - min_v - max_v) / (VBAT_SAMPLE_COUNT - 2);
    return adc_raw_to_mv(avg);
}

uint8_t Battery_VoltageToPercent(uint16_t mv)
{
    static const struct {
        uint16_t mv;
        uint8_t  pct;
    } cr2032_lut[] = {
        { 3050, 100 },
        { 2950,  85 },
        { 2880,  65 },
        { 2800,  45 },
        { 2700,  25 },
        { 2550,  10 },
        { 2350,   0 },
    };

    if (mv >= cr2032_lut[0].mv) return 100;
    if (mv <= cr2032_lut[6].mv) return 0;

    for (uint8_t i = 0; i < 6; i++)
    {
        uint16_t v_hi = cr2032_lut[i].mv;
        uint16_t v_lo = cr2032_lut[i + 1].mv;
        if (mv >= v_lo && mv <= v_hi)
        {
            uint32_t num = (uint32_t)(mv - v_lo) * (cr2032_lut[i].pct - cr2032_lut[i + 1].pct);
            return (uint8_t)(cr2032_lut[i + 1].pct + num / (v_hi - v_lo));
        }
    }
    return 0;
}
