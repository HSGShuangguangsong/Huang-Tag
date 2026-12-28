#ifndef HUANG_TAG_SDK_CONFIG
#define HUANG_TAG_SDK_CONFIG
/* Force-included before WCH HAL headers so all objects use the same ABI. */
#define CH59xBLE_ROM 1
#define DCDC_ENABLE TRUE
#define CLK_OSC32K 1
#define BLE_SNV FALSE
#define BLE_MAC FALSE
#define BLE_CALIBRATION_ENABLE TRUE
#define BLE_CALIBRATION_PERIOD 120000
/* Factory IAP and application use the same +4 dBm setting at startup.
 * The application can switch to 0 dBm for an ageing coin cell. */
#define BLE_TX_POWER LL_TX_PWR_4_DBM
#define BLE_TX_NUM_EVENT 1
#define BLE_BUFF_NUM 5
#define PERIPHERAL_MAX_CONNECTION 1
#define CENTRAL_MAX_CONNECTION 0
#ifdef HT_IAP
#define HAL_SLEEP FALSE
#define BLE_BUFF_MAX_LEN 150
#define BLE_MEMHEAP_SIZE (1024*7)
#else
#define HAL_SLEEP TRUE
#define BLE_BUFF_MAX_LEN 27
#define BLE_MEMHEAP_SIZE (1024*6)
#endif
#include <HAL/include/CONFIG.h>
#endif
