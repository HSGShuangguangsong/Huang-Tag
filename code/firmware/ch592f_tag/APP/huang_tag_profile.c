#include "huang_tag_profile.h"
#include "huang_tag_config.h"
#include "CH59x_common.h"
#include <string.h>

/* 16-bit UUID 字节数组（Little Endian） */
static const uint8_t s_tag_svc_uuid[ATT_BT_UUID_SIZE] = {
    LO_UINT16(HUANG_TAG_SVC_UUID), HI_UINT16(HUANG_TAG_SVC_UUID)
};
static const uint8_t s_buzz_char_uuid[ATT_BT_UUID_SIZE] = {
    LO_UINT16(HUANG_TAG_CHAR_BUZZER_UUID), HI_UINT16(HUANG_TAG_CHAR_BUZZER_UUID)
};
static const uint8_t s_telem_char_uuid[ATT_BT_UUID_SIZE] = {
    LO_UINT16(HUANG_TAG_CHAR_TELEM_UUID), HI_UINT16(HUANG_TAG_CHAR_TELEM_UUID)
};
static const uint8_t s_ota_char_uuid[ATT_BT_UUID_SIZE] = {
    LO_UINT16(HUANG_TAG_CHAR_OTA_TRIG_UUID), HI_UINT16(HUANG_TAG_CHAR_OTA_TRIG_UUID)
};
static const uint8_t s_alias_char_uuid[ATT_BT_UUID_SIZE] = {
    LO_UINT16(HUANG_TAG_CHAR_ALIAS_UUID), HI_UINT16(HUANG_TAG_CHAR_ALIAS_UUID)
};

/* 标准电池服务 0x180F / 0x2A19 */
static const uint8_t s_bas_svc_uuid[ATT_BT_UUID_SIZE] = { LO_UINT16(0x180F), HI_UINT16(0x180F) };
static const uint8_t s_bas_lvl_uuid[ATT_BT_UUID_SIZE] = { LO_UINT16(0x2A19), HI_UINT16(0x2A19) };

static const gattAttrType_t s_tag_service = { ATT_BT_UUID_SIZE, s_tag_svc_uuid };
static const gattAttrType_t s_bas_service = { ATT_BT_UUID_SIZE, s_bas_svc_uuid };

static uint8_t s_buzz_props  = GATT_PROP_READ | GATT_PROP_WRITE | GATT_PROP_WRITE_NO_RSP;
static uint8_t s_telem_props = GATT_PROP_READ | GATT_PROP_NOTIFY;
static uint8_t s_ota_props   = GATT_PROP_WRITE;
static uint8_t s_alias_props = GATT_PROP_READ | GATT_PROP_WRITE;
static uint8_t s_bas_props   = GATT_PROP_READ | GATT_PROP_NOTIFY;

static uint8_t s_buzz_val[4]  = { 0, 30, LO_UINT16(HUANG_TAG_DEFAULT_FREQ_HZ), HI_UINT16(HUANG_TAG_DEFAULT_FREQ_HZ) };
static uint8_t s_telem_val[8] = {
    LO_UINT16(3000), HI_UINT16(3000), 100, 0,
    LO_UINT16(HUANG_TAG_DEFAULT_FREQ_HZ), HI_UINT16(HUANG_TAG_DEFAULT_FREQ_HZ),
    HUANG_TAG_FW_MAJOR, HUANG_TAG_FW_MINOR
};
static uint8_t s_ota_val[4]   = { 0 };
static uint8_t s_alias_val[1 + HUANG_TAG_ALIAS_MAX_BYTES] = { 0 };
static uint8_t s_alias_len    = 1;
static uint8_t s_bas_level    = 100;

static gattCharCfg_t s_telem_cccd[PERIPHERAL_MAX_CONNECTION];
static gattCharCfg_t s_bas_cccd[PERIPHERAL_MAX_CONNECTION];
static const huang_profile_cbs_t *s_cbs = NULL;

/* Huang-Tag 自定义服务属性表 (0xFF10) */
static gattAttribute_t s_tag_attr_tbl[] = {
    /* 0: Primary Service 0xFF10 */
    { { ATT_BT_UUID_SIZE, primaryServiceUUID }, GATT_PERMIT_READ, 0, (uint8_t *)&s_tag_service },

    /* 1-2: 0xFF11 Buzzer Control */
    { { ATT_BT_UUID_SIZE, characterUUID }, GATT_PERMIT_READ, 0, &s_buzz_props },
    { { ATT_BT_UUID_SIZE, s_buzz_char_uuid }, GATT_PERMIT_READ | GATT_PERMIT_WRITE, 0, s_buzz_val },

    /* 3-5: 0xFF12 Battery & Telemetry + CCCD */
    { { ATT_BT_UUID_SIZE, characterUUID }, GATT_PERMIT_READ, 0, &s_telem_props },
    { { ATT_BT_UUID_SIZE, s_telem_char_uuid }, GATT_PERMIT_READ, 0, s_telem_val },
    { { ATT_BT_UUID_SIZE, clientCharCfgUUID }, GATT_PERMIT_READ | GATT_PERMIT_WRITE, 0, (uint8_t *)s_telem_cccd },

    /* 6-7: 0xFF13 OTA Trigger ("OTA!") */
    { { ATT_BT_UUID_SIZE, characterUUID }, GATT_PERMIT_READ, 0, &s_ota_props },
    { { ATT_BT_UUID_SIZE, s_ota_char_uuid }, GATT_PERMIT_WRITE, 0, s_ota_val },

    /* 8-9: 0xFF14 Persistent Device Alias ([category, utf8_name...]) */
    { { ATT_BT_UUID_SIZE, characterUUID }, GATT_PERMIT_READ, 0, &s_alias_props },
    { { ATT_BT_UUID_SIZE, s_alias_char_uuid }, GATT_PERMIT_READ | GATT_PERMIT_WRITE, 0, s_alias_val },
};

/* 标准 Battery Service 属性表 (0x180F) */
static gattAttribute_t s_bas_attr_tbl[] = {
    { { ATT_BT_UUID_SIZE, primaryServiceUUID }, GATT_PERMIT_READ, 0, (uint8_t *)&s_bas_service },
    { { ATT_BT_UUID_SIZE, characterUUID }, GATT_PERMIT_READ, 0, &s_bas_props },
    { { ATT_BT_UUID_SIZE, s_bas_lvl_uuid }, GATT_PERMIT_READ, 0, &s_bas_level },
    { { ATT_BT_UUID_SIZE, clientCharCfgUUID }, GATT_PERMIT_READ | GATT_PERMIT_WRITE, 0, (uint8_t *)s_bas_cccd },
};

static bStatus_t tag_read_attr_cb(
    uint16_t connHandle, gattAttribute_t *pAttr,
    uint8_t *pValue, uint16_t *pLen, uint16_t offset, uint16_t maxLen, uint8_t method)
{
    (void)connHandle; (void)method;
    if (offset > 0) return ATT_ERR_ATTR_NOT_LONG;
    if (pAttr->type.len != ATT_BT_UUID_SIZE) return ATT_ERR_INVALID_HANDLE;

    uint16_t uuid = BUILD_UINT16(pAttr->type.uuid[0], pAttr->type.uuid[1]);
    if (uuid == HUANG_TAG_CHAR_BUZZER_UUID)
    {
        if (maxLen < sizeof(s_buzz_val)) return ATT_ERR_INVALID_VALUE_SIZE;
        *pLen = sizeof(s_buzz_val);
        tmos_memcpy(pValue, s_buzz_val, sizeof(s_buzz_val));
        return SUCCESS;
    }
    if (uuid == HUANG_TAG_CHAR_TELEM_UUID)
    {
        if (maxLen < sizeof(s_telem_val)) return ATT_ERR_INVALID_VALUE_SIZE;
        *pLen = sizeof(s_telem_val);
        tmos_memcpy(pValue, s_telem_val, sizeof(s_telem_val));
        return SUCCESS;
    }
    if (uuid == HUANG_TAG_CHAR_ALIAS_UUID)
    {
        if (maxLen < s_alias_len) return ATT_ERR_INVALID_VALUE_SIZE;
        *pLen = s_alias_len;
        tmos_memcpy(pValue, s_alias_val, s_alias_len);
        return SUCCESS;
    }
    if (uuid == 0x2A19)
    {
        if (maxLen < 1) return ATT_ERR_INVALID_VALUE_SIZE;
        *pLen = 1;
        pValue[0] = s_bas_level;
        return SUCCESS;
    }
    return ATT_ERR_ATTR_NOT_FOUND;
}

static bStatus_t tag_write_attr_cb(
    uint16_t connHandle, gattAttribute_t *pAttr,
    uint8_t *pValue, uint16_t len, uint16_t offset, uint8_t method)
{
    (void)method;
    if (offset > 0) return ATT_ERR_ATTR_NOT_LONG;
    if (pAttr->type.len != ATT_BT_UUID_SIZE) return ATT_ERR_INVALID_HANDLE;

    uint16_t uuid = BUILD_UINT16(pAttr->type.uuid[0], pAttr->type.uuid[1]);

    if (uuid == GATT_CLIENT_CHAR_CFG_UUID)
    {
        return GATTServApp_ProcessCCCWriteReq(connHandle, pAttr, pValue, len, offset, GATT_CLIENT_CFG_NOTIFY);
    }

    if (uuid == HUANG_TAG_CHAR_BUZZER_UUID)
    {
        if (len < 1 || len == 3 || len > 4 || pValue[0] > 6) return ATT_ERR_INVALID_VALUE_SIZE;
        uint8_t mode = pValue[0];
        uint8_t timeout = (len >= 2) ? pValue[1] : 30;
        if (!timeout || timeout > 30) timeout = 30;
        uint16_t freq = (len >= 4) ? BUILD_UINT16(pValue[2], pValue[3]) : 0;

        if (freq && (freq < HUANG_TAG_MIN_FREQ_HZ || freq > HUANG_TAG_MAX_FREQ_HZ)) return ATT_ERR_INVALID_VALUE;
        s_buzz_val[0] = mode;
        s_buzz_val[1] = timeout;
        if (freq != 0) {
            s_buzz_val[2] = LO_UINT16(freq);
            s_buzz_val[3] = HI_UINT16(freq);
        }
        if (s_cbs && s_cbs->on_buzzer_write)
        {
            s_cbs->on_buzzer_write(mode, timeout, freq);
        }
        return SUCCESS;
    }

    if (uuid == HUANG_TAG_CHAR_OTA_TRIG_UUID)
    {
        /* 校验 4 字节魔数 "OTA!" (0x4F 0x54 0x41 0x21) 防止误触 */
        if (len == 4 && pValue[0] == 0x4F && pValue[1] == 0x54 && pValue[2] == 0x41 && pValue[3] == 0x21)
        {
            if (s_cbs && s_cbs->on_ota_trigger)
            {
                return s_cbs->on_ota_trigger() ? SUCCESS : ATT_ERR_UNLIKELY;
            }
            return ATT_ERR_UNLIKELY;
        }
        return ATT_ERR_INVALID_VALUE;
    }

    if (uuid == HUANG_TAG_CHAR_ALIAS_UUID)
    {
        if (len > (1U + HUANG_TAG_ALIAS_MAX_BYTES)) return ATT_ERR_INVALID_VALUE_SIZE;
        uint8_t cat = 0;
        uint8_t nlen = 0;
        const uint8_t *name = NULL;
        if (len >= 1U)
        {
            cat = pValue[0];
            if (cat > HUANG_TAG_CATEGORY_MAX) return ATT_ERR_INVALID_VALUE;
            nlen = (uint8_t)(len - 1U);
            name = pValue + 1;
            for (uint8_t i = 0; i < nlen; ++i)
            {
                if (name[i] < 0x20U) return ATT_ERR_INVALID_VALUE;
            }
        }
        if (s_cbs && s_cbs->on_alias_write)
        {
            if (!s_cbs->on_alias_write(cat, name, nlen))
                return ATT_ERR_UNLIKELY;
        }
        HuangTagProfile_SetAlias(cat, name, nlen);
        return SUCCESS;
    }

    return ATT_ERR_ATTR_NOT_FOUND;
}

static gattServiceCBs_t s_tag_svc_cbs = {
    tag_read_attr_cb,
    tag_write_attr_cb,
    NULL
};

bStatus_t HuangTagProfile_AddService(const huang_profile_cbs_t *cbs)
{
    s_cbs = cbs;
    GATTServApp_InitCharCfg(INVALID_CONNHANDLE, s_telem_cccd);
    GATTServApp_InitCharCfg(INVALID_CONNHANDLE, s_bas_cccd);

    bStatus_t st = GATTServApp_RegisterService(
        s_tag_attr_tbl, GATT_NUM_ATTRS(s_tag_attr_tbl),
        GATT_MAX_ENCRYPT_KEY_SIZE, &s_tag_svc_cbs);
    if (st != SUCCESS) return st;

    return GATTServApp_RegisterService(
        s_bas_attr_tbl, GATT_NUM_ATTRS(s_bas_attr_tbl),
        GATT_MAX_ENCRYPT_KEY_SIZE, &s_tag_svc_cbs);
}

static void notify_value(uint16_t link, uint16_t handle, const uint8_t *value, uint16_t n)
{
    attHandleValueNoti_t noti;
    noti.pValue = GATT_bm_alloc(link, ATT_HANDLE_VALUE_NOTI, n, NULL, 0);
    if (noti.pValue == NULL) return;
    noti.handle = handle;
    noti.len = n;
    tmos_memcpy(noti.pValue, value, n);
    if (GATT_Notification(link, &noti, FALSE) != SUCCESS)
        GATT_bm_free((gattMsg_t *)&noti, ATT_HANDLE_VALUE_NOTI);
}

void HuangTagProfile_UpdateTelemetry(
    uint16_t conn_handle,
    uint16_t battery_mv,
    uint8_t  battery_pct,
    uint8_t  buzz_mode,
    uint16_t freq_hz)
{
    s_buzz_val[0] = buzz_mode;
    s_buzz_val[2] = LO_UINT16(freq_hz);
    s_buzz_val[3] = HI_UINT16(freq_hz);
    const uint8_t old_level = s_bas_level;
    s_bas_level = battery_pct;
    s_telem_val[0] = LO_UINT16(battery_mv);
    s_telem_val[1] = HI_UINT16(battery_mv);
    s_telem_val[2] = battery_pct;
    s_telem_val[3] = buzz_mode;
    s_telem_val[4] = LO_UINT16(freq_hz);
    s_telem_val[5] = HI_UINT16(freq_hz);
    s_telem_val[6] = HUANG_TAG_FW_MAJOR;
    s_telem_val[7] = HUANG_TAG_FW_MINOR;

    if (conn_handle == INVALID_CONNHANDLE) return;

    if (GATTServApp_ReadCharCfg(conn_handle, s_telem_cccd) & GATT_CLIENT_CFG_NOTIFY)
        notify_value(conn_handle, s_tag_attr_tbl[4].handle, s_telem_val, sizeof(s_telem_val));
    if (old_level != s_bas_level && (GATTServApp_ReadCharCfg(conn_handle, s_bas_cccd) & GATT_CLIENT_CFG_NOTIFY))
        notify_value(conn_handle, s_bas_attr_tbl[2].handle, &s_bas_level, sizeof(s_bas_level));
}

void HuangTagProfile_SetAlias(uint8_t category, const uint8_t *name, uint8_t name_len)
{
    if (category > HUANG_TAG_CATEGORY_MAX) category = 0;
    if (name_len > HUANG_TAG_ALIAS_MAX_BYTES) name_len = HUANG_TAG_ALIAS_MAX_BYTES;
    s_alias_val[0] = category;
    if (name_len > 0 && name != NULL)
        tmos_memcpy(&s_alias_val[1], name, name_len);
    s_alias_len = (uint8_t)(1U + name_len);
}

void HuangTagProfile_Disconnect(uint16_t handle) {
    GATTServApp_InitCharCfg(handle, s_telem_cccd);
    GATTServApp_InitCharCfg(handle, s_bas_cccd);
}
