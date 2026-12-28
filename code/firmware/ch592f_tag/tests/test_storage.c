#include "tag_storage.h"
#include "huang_tag_config.h"
#include "CH59x_common.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static uint8_t fake_eeprom[8192];
static unsigned erase_count = 0;
static unsigned write_count = 0;

uint32_t EEPROM_READ(uint32_t addr, void *buf, uint32_t len) {
    assert(addr + len <= sizeof(fake_eeprom));
    assert(((uintptr_t)buf & 3U) == 0);
    memcpy(buf, fake_eeprom + addr, len);
    return 0;
}

uint32_t EEPROM_ERASE(uint32_t addr, uint32_t len) {
    assert(addr + len <= sizeof(fake_eeprom));
    assert((addr % EEPROM_BLOCK_SIZE) == 0);
    assert(len > 0 && (len % EEPROM_BLOCK_SIZE) == 0);
    memset(fake_eeprom + addr, 0xFF, len);
    erase_count++;
    return 0;
}

uint32_t EEPROM_WRITE(uint32_t addr, const void *buf, uint32_t len) {
    assert(addr + len <= sizeof(fake_eeprom));
    assert(((uintptr_t)buf & 3U) == 0);
    for (uint32_t i = 0; i < len; ++i) {
        /* Real NOR flash can only clear bits from 1 to 0 without erasing. */
        fake_eeprom[addr + i] &= ((const uint8_t *)buf)[i];
    }
    write_count++;
    return 0;
}

int main(void) {
    memset(fake_eeprom, 0xFF, sizeof(fake_eeprom));
    uint8_t cat = 99, len = 99, name[HUANG_TAG_ALIAS_MAX_BYTES];

    /* 1. Blank DataFlash falls back to default (category 0, empty name). */
    TagStorage_LoadAlias(&cat, name, &len);
    assert(cat == 0 && len == 0);

    /* 2. Save UTF-8 "钥匙" (E9 92 A5 E5 8C 99) + KEYS category (0) and read back. */
    const uint8_t key_utf8[] = { 0xE9, 0x92, 0xA5, 0xE5, 0x8C, 0x99 };
    assert(TagStorage_SaveAlias(0, key_utf8, sizeof(key_utf8)));
    assert(erase_count == 1 && write_count == 1);

    /* Identical write must skip flash erase/write to prevent wear. */
    assert(TagStorage_SaveAlias(0, key_utf8, sizeof(key_utf8)));
    assert(erase_count == 1 && write_count == 1);

    memset(name, 0, sizeof(name));
    TagStorage_LoadAlias(&cat, name, &len);
    assert(cat == 0 && len == sizeof(key_utf8));
    assert(memcmp(name, key_utf8, sizeof(key_utf8)) == 0);

    /* 3. Format BLE Scan Response: base 6B + 4B AD header + 1B cat + 6B UTF-8 = 17B <= 31B. */
    uint8_t rsp[31];
    uint8_t rlen = TagStorage_FormatScanRsp(rsp, cat, name, len);
    assert(rlen == 17);
    assert(rsp[0] == 5 && rsp[1] == 0x02 && rsp[2] == 0x10 && rsp[3] == 0xFF);
    assert(rsp[6] == 10 && rsp[7] == 0x16 && rsp[8] == 0x10 && rsp[9] == 0xFF && rsp[10] == 0);
    assert(memcmp(&rsp[11], key_utf8, sizeof(key_utf8)) == 0);

    /* 4. Max 18-byte UTF-8 name (6 Chinese chars) + category BAG (1) fits in 29B <= 31B. */
    const uint8_t max18[18] = "123456789012345678";
    assert(TagStorage_SaveAlias(1, max18, 18));
    assert(erase_count == 2 && write_count == 2);
    rlen = TagStorage_FormatScanRsp(rsp, 1, max18, 18);
    assert(rlen == 29 && rsp[6] == 22 && rsp[10] == 1);

    /* 5. Corrupt bit flip in DataFlash is caught by CRC32 and falls back safely. */
    fake_eeprom[10] ^= 0x01;
    TagStorage_LoadAlias(&cat, name, &len);
    assert(cat == 0 && len == 0);

    /* 6. Reject out-of-range category, oversize name, or control characters. */
    const uint8_t bad_ctrl[] = { 'A', 0x00, 'B' };
    assert(!TagStorage_SaveAlias(5, key_utf8, sizeof(key_utf8)));
    assert(!TagStorage_SaveAlias(0, max18, 19));
    assert(!TagStorage_SaveAlias(0, bad_ctrl, sizeof(bad_ctrl)));

    /* 7. Clearing alias emits compact 11-byte Scan Response with 0x16 [cat=0] so other phones clear stale cache. */
    assert(TagStorage_SaveAlias(0, NULL, 0));
    TagStorage_LoadAlias(&cat, name, &len);
    assert(cat == 0 && len == 0);
    rlen = TagStorage_FormatScanRsp(rsp, cat, name, len);
    assert(rlen == 11 && rsp[6] == 4 && rsp[7] == 0x16 && rsp[8] == 0x10 && rsp[9] == 0xFF && rsp[10] == 0);

    puts("PASS TagStorage DataFlash CRC32, wear-skip, and ScanRsp format");
    return 0;
}
