#include "ht_ota.h"
#include "CONFIG.h"
#include "battery_adc.h"
#include <string.h>

/* Never allow this writer to address the reset vector, BLE ROM, verifier or DataFlash. */
static bool allowed(uint32_t addr, uint32_t n) {
    uint32_t base=addr>=HT_SLOT_B?HT_SLOT_B:HT_SLOT_A;
    return n>0 && n<=HT_BLOCK && addr>=base && addr-base<=HT_MAX+HT_BLOCK-n;
}
const uint8_t *ht_mapped(uint32_t addr){return (const uint8_t*)(uintptr_t)addr;}
uint16_t ht_mv(void){return Battery_ReadVoltageMv();}
bool ht_erase(uint32_t addr) {
    if(!allowed(addr,HT_BLOCK) || addr%HT_BLOCK)return false;
    return FLASH_ROM_ERASE(addr,HT_BLOCK)==0;
}
bool ht_write(uint32_t addr,const void *data,uint32_t n) {
    if(!allowed(addr,n) || (addr&3) || (n&3) || (addr%HT_PAGE)+n>HT_PAGE ||
       ((uintptr_t)data&3))return false;
    return FLASH_ROM_WRITE(addr,(void*)data,n)==0 &&
           FLASH_ROM_VERIFY(addr,(void*)data,n)==0;
}
