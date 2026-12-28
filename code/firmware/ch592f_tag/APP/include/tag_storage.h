#ifndef __TAG_STORAGE_H__
#define __TAG_STORAGE_H__

#include <stdint.h>
#include <stdbool.h>

/**
 * DataFlash 持久化存储标签自定义名称与分类（位于 CH592F 32KB DataFlash 起始 4KB 扇区）。
 * OTA 仅改写 CodeFlash 槽位，不触碰 DataFlash，因此重命名后断电换电池与无线升级均永久保留。
 */
#define HUANG_TAG_ALIAS_FLASH_ADDR  0x0000U

void TagStorage_LoadAlias(uint8_t *category, uint8_t *name_out, uint8_t *name_len_out);
bool TagStorage_SaveAlias(uint8_t category, const uint8_t *name, uint8_t name_len);

/**
 * 构造 BLE 扫描响应包 (Scan Response, <= 31B)：
 * 基础 6B 为 16-bit 服务 UUID 列表 (0xFF10, 0x180F)；
 * 当设置了自定义名称或非默认分类时，追加 AD Type 0x16 (Service Data, UUID 0xFF10):
 *   [len, 0x16, 0x10, 0xFF, category(1B), utf8_name(0..18B)]
 * 让任意手机无需建立连接即可在扫描列表中即时显示同步后的硬件名称。
 */
uint8_t TagStorage_FormatScanRsp(uint8_t out[31], uint8_t category, const uint8_t *name, uint8_t name_len);

#endif /* __TAG_STORAGE_H__ */
