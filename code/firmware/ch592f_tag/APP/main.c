#include "CONFIG.h"
#include "HAL.h"
#include "huang_tag.h"
#include "huang_tag_config.h"

/* BLE 协议栈堆内存（4 字节对齐） */
__attribute__((aligned(4))) uint32_t MEM_BUF[BLE_MEMHEAP_SIZE / 4];

__HIGH_CODE
__attribute__((noinline))
static void Main_Circulation(void)
{
    while (1)
    {
        TMOS_SystemProcess();
    }
}

int main(void)
{
    /* 1. 启用 CH592F 内部高效 DC-DC 降压（依赖板载 L1=10uH 及 VDCID=VDCIA 短接） */
#if (defined(DCDC_ENABLE)) && (DCDC_ENABLE == TRUE)
    PWR_DCDCCfg(ENABLE);
#endif

    /* 2. 配置 60MHz 系统主频（供 BLE 与 1MHz 高精度 PWM 使用） */
    SetSysClock(CLK_SOURCE_PLL_60MHz);

    /* 3. 低功耗防漏电：将所有未用 GPIO 统一设为上拉输入，唯独 PA12 (蜂鸣器MOS栅极) 拉低关断！ */
#if (defined(HAL_SLEEP)) && (HAL_SLEEP == TRUE)
    GPIOA_ModeCfg(GPIO_Pin_All & ~HUANG_TAG_BUZZER_PIN, GPIO_ModeIN_PU);
    GPIOB_ModeCfg(GPIO_Pin_All & ~(GPIO_Pin_10 | GPIO_Pin_11), GPIO_ModeIN_PU);
#endif
    GPIOA_ResetBits(HUANG_TAG_BUZZER_PIN);
    GPIOA_ModeCfg(HUANG_TAG_BUZZER_PIN, GPIO_ModeOut_PP_5mA);

    /* 4. 初始化 CH592F BLE 5.4 协议栈与硬件抽象层（自动启用内部 32kHz RC 与定期校准） */
    CH59x_BLEInit();
    HAL_Init();

    /* 5. 初始化 BLE Peripheral 角色与 Huang-Tag 业务任务 */
    GAPRole_PeripheralInit();
    HuangTag_Init();

    /* 6. 进入低功耗 TMOS 事件主循环 */
    Main_Circulation();
    return 0;
}
