#ifndef __HUANG_TAG_PROFILE_H__
#define __HUANG_TAG_PROFILE_H__

#include <stdint.h>
#include <stdbool.h>
#include "CONFIG.h"

/* GATT 回调事件定义 */
typedef void (*huang_buzzer_write_cb_t)(uint8_t mode, uint8_t timeout_sec, uint16_t freq_hz);
typedef bool (*huang_ota_trigger_cb_t)(void);
typedef bool (*huang_alias_write_cb_t)(uint8_t category, const uint8_t *name, uint8_t name_len);

typedef struct {
    huang_buzzer_write_cb_t on_buzzer_write;
    huang_ota_trigger_cb_t  on_ota_trigger;
    huang_alias_write_cb_t  on_alias_write;
} huang_profile_cbs_t;

void HuangTagProfile_Disconnect(uint16_t handle);
bStatus_t HuangTagProfile_AddService(const huang_profile_cbs_t *cbs);
void HuangTagProfile_SetAlias(uint8_t category, const uint8_t *name, uint8_t name_len);

/**
 * 更新 GATT 遥测缓存（0xFF12）与标准电池服务（0x180F/0x2A19），
 * 若手机端已订阅 Notify 则自动推送通知。
 */
void HuangTagProfile_UpdateTelemetry(
    uint16_t conn_handle,
    uint16_t battery_mv,
    uint8_t  battery_pct,
    uint8_t  buzz_mode,
    uint16_t freq_hz
);

#endif /* __HUANG_TAG_PROFILE_H__ */
