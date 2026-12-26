#ifndef HUANG_TAG_OTA_H
#define HUANG_TAG_OTA_H
#include <stdint.h>
#include <stddef.h>
#include <stdbool.h>
/* CH592F R1.1, 448 KiB CodeFlash. Addresses in all frames are LE, in units of 16 bytes.
 * 0 jump, 0x1000 slot A, 0x10000 WCH BLE ROM, 0x40000 slot B, 0x50000 verifier+IAP.
 * The last 4 KiB of each slot hold a signed manifest and two independent marker pages. */
#define HT_SLOT_A 0x1000u
#define HT_SLOT_B 0x40000u
#define HT_BOOT   0x50000u
#define HT_PAGE 256u
#define HT_BLOCK 4096u
#define HT_MAX (14u*HT_BLOCK)
#define HT_META(base) ((base)+HT_MAX)
#define HT_TRY_ADDR(base) (HT_META(base)+HT_PAGE)
#define HT_OK_ADDR(base) (HT_META(base)+2u*HT_PAGE)
#define HT_TRIED 0x54525931u
#define HT_GOOD  0x4B4F5448u
#define HT_KEEP  0xB7u
#define HT_BAT_MIN  2800u
#define HT_HEADER 128u
#define HT_CHUNK 128u
#define HT_REPLY 20u
#define HT_ABI 0x00010001u
enum {HT_WRITE=0x80,HT_ERASE,HT_VERIFY,HT_END,HT_INFO,HT_AUTH};
enum { HT_OK, HT_BUSY, HT_BAD_FRAME, HT_ORDER, HT_REJECT, HT_POWER, HT_FLASH, HT_MISMATCH, HT_UNSUPPORTED };
typedef struct {
    uint8_t magic[4], board[4];
    uint32_t base, length, version, abi;
    uint8_t chip[8], digest[32], rs[64];
} HtHeader;
_Static_assert(sizeof(HtHeader)==HT_HEADER && offsetof(HtHeader,rs)==64,"bad HTF1 ABI");
typedef struct {
    uint32_t base,version;
    bool confirmed;
} HtSlot;
typedef struct {
    HtHeader h;
    uint32_t target,current,written,checked;
    uint16_t auth,eraseLeft,mv;
    uint8_t stage,cmd,status;
    uint16_t unit;
} HtTransfer;
const uint8_t *ht_mapped(uint32_t addr);
bool ht_erase(uint32_t addr);
bool ht_write(uint32_t addr,const void *data,uint32_t n);
uint16_t ht_mv(void);
HtSlot ht_select(bool trial);
bool ht_mark(uint32_t base, bool confirm);
void ht_begin(HtTransfer *s, HtSlot booted);
void ht_frame(HtTransfer *s,const uint8_t *frame,uint16_t n);
void ht_erase_next(HtTransfer *s);
void ht_reply(const HtTransfer *s,uint8_t out[HT_REPLY]);
bool ht_committed(const HtTransfer *s);
#endif
