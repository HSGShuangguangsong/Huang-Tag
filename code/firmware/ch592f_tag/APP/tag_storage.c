#include "tag_storage.h"
#include "huang_tag_config.h"
#include "CH59x_common.h"
#include <string.h>

#define ALIAS_MAGIC_0  0x48U /* 'H' */
#define ALIAS_MAGIC_1  0x54U /* 'T' */
#define ALIAS_MAGIC_2  0x4EU /* 'N' */
#define ALIAS_MAGIC_3  0x4DU /* 'M' */
#define ALIAS_VERSION  1U

typedef struct __attribute__((aligned(4))) {
    uint8_t  magic[4];
    uint8_t  version;
    uint8_t  category;
    uint8_t  name_len;
    uint8_t  reserved;
    uint8_t  name[20];
    uint32_t crc32;
} huang_alias_record_t;

_Static_assert(sizeof(huang_alias_record_t) == 32, "alias record size");

static uint32_t crc32_ieee(const uint8_t *data, uint32_t len)
{
    uint32_t crc = 0xFFFFFFFFU;
    for (uint32_t i = 0; i < len; ++i)
    {
        crc ^= (uint32_t)data[i];
        for (uint8_t b = 0; b < 8; ++b)
        {
            uint32_t mask = -(crc & 1U);
            crc = (crc >> 1) ^ (0xEDB88320U & mask);
        }
    }
    return ~crc;
}

static bool record_valid(const huang_alias_record_t *rec)
{
    if (rec->magic[0] != ALIAS_MAGIC_0 || rec->magic[1] != ALIAS_MAGIC_1 ||
        rec->magic[2] != ALIAS_MAGIC_2 || rec->magic[3] != ALIAS_MAGIC_3)
        return false;
    if (rec->version != ALIAS_VERSION) return false;
    if (rec->category > HUANG_TAG_CATEGORY_MAX) return false;
    if (rec->name_len > HUANG_TAG_ALIAS_MAX_BYTES) return false;
    for (uint8_t i = 0; i < rec->name_len; ++i)
    {
        if (rec->name[i] < 0x20U) return false;
    }
    return crc32_ieee((const uint8_t *)rec, sizeof(*rec) - sizeof(rec->crc32)) == rec->crc32;
}

void TagStorage_LoadAlias(uint8_t *category, uint8_t *name_out, uint8_t *name_len_out)
{
    __attribute__((aligned(4))) huang_alias_record_t rec;
    memset(&rec, 0xFF, sizeof(rec));
    if (EEPROM_READ(HUANG_TAG_ALIAS_FLASH_ADDR, &rec, sizeof(rec)) == 0 && record_valid(&rec))
    {
        *category = rec.category;
        *name_len_out = rec.name_len;
        if (rec.name_len > 0 && name_out != NULL)
            memcpy(name_out, rec.name, rec.name_len);
        return;
    }
    *category = 0;
    *name_len_out = 0;
}

bool TagStorage_SaveAlias(uint8_t category, const uint8_t *name, uint8_t name_len)
{
    if (category > HUANG_TAG_CATEGORY_MAX || name_len > HUANG_TAG_ALIAS_MAX_BYTES)
        return false;
    if (name_len > 0 && name == NULL)
        return false;
    for (uint8_t i = 0; i < name_len; ++i)
    {
        if (name[i] < 0x20U) return false;
    }

    __attribute__((aligned(4))) huang_alias_record_t rec;
    memset(&rec, 0, sizeof(rec));
    rec.magic[0] = ALIAS_MAGIC_0;
    rec.magic[1] = ALIAS_MAGIC_1;
    rec.magic[2] = ALIAS_MAGIC_2;
    rec.magic[3] = ALIAS_MAGIC_3;
    rec.version  = ALIAS_VERSION;
    rec.category = category;
    rec.name_len = name_len;
    if (name_len > 0)
        memcpy(rec.name, name, name_len);
    rec.crc32 = crc32_ieee((const uint8_t *)&rec, sizeof(rec) - sizeof(rec.crc32));

    __attribute__((aligned(4))) huang_alias_record_t cur;
    memset(&cur, 0xFF, sizeof(cur));
    if (EEPROM_READ(HUANG_TAG_ALIAS_FLASH_ADDR, &cur, sizeof(cur)) == 0 &&
        memcmp(&cur, &rec, sizeof(rec)) == 0)
    {
        return true;
    }

    /* 必须整 4096B 块擦除，以兼容 CH592F 与 CH592A 的 EEPROM_ERASE 约束。 */
    if (EEPROM_ERASE(HUANG_TAG_ALIAS_FLASH_ADDR, EEPROM_BLOCK_SIZE) != 0)
        return false;
    if (EEPROM_WRITE(HUANG_TAG_ALIAS_FLASH_ADDR, &rec, sizeof(rec)) != 0)
        return false;

    memset(&cur, 0, sizeof(cur));
    if (EEPROM_READ(HUANG_TAG_ALIAS_FLASH_ADDR, &cur, sizeof(cur)) != 0)
        return false;
    return memcmp(&cur, &rec, sizeof(rec)) == 0;
}

uint8_t TagStorage_FormatScanRsp(uint8_t out[31], uint8_t category, const uint8_t *name, uint8_t name_len)
{
    static const uint8_t base[6] = {
        5, 0x02,
        (uint8_t)(HUANG_TAG_SVC_UUID & 0xFFU), (uint8_t)(HUANG_TAG_SVC_UUID >> 8),
        0x0F, 0x18
    };
    memcpy(out, base, sizeof(base));
    if (category > HUANG_TAG_CATEGORY_MAX) category = 0;
    if (name_len > HUANG_TAG_ALIAS_MAX_BYTES) name_len = HUANG_TAG_ALIAS_MAX_BYTES;
    if (name_len == 0 && category == 0)
        return (uint8_t)sizeof(base);

    /* AD Service Data (0x16): [len, 0x16, UUID_LO, UUID_HI, category, utf8...] */
    out[6]  = (uint8_t)(4U + name_len);
    out[7]  = 0x16U;
    out[8]  = (uint8_t)(HUANG_TAG_SVC_UUID & 0xFFU);
    out[9]  = (uint8_t)(HUANG_TAG_SVC_UUID >> 8);
    out[10] = category;
    if (name_len > 0 && name != NULL)
        memcpy(&out[11], name, name_len);
    return (uint8_t)(11U + name_len);
}
