/* Stateless platform interface, shared by the real CH592F bootloader and the host tests. */
#include "ht_ota.h"
#include "signer.h"
#include "p256-m.h"
#include "mbedtls/sha256.h"
#include <string.h>
enum { START, HEADER_OK, ERASING, WRITING, CHECKING, DONE, REBOOT, FAILED };
static bool slot(uint32_t addr) {return addr==HT_SLOT_A || addr==HT_SLOT_B;}
static bool header_ok(const HtHeader *h, uint32_t base) {
    uint8_t hash[32];
    if(!slot(base) || h->base!=base || h->length<1024 || h->length>HT_MAX ||
       (h->length&15) || h->version<256 || h->version>65535 || h->abi!=HT_ABI ||
       memcmp(h->magic,"HTF1",4) || memcmp(h->board,"HT11",4) || memcmp(h->chip,"CH592F\0",8)) return false;
    return !mbedtls_sha256((const uint8_t*)h,64,hash,0) &&
           p256_ecdsa_verify(h->rs,ht_public_key,hash,sizeof hash)==P256_SUCCESS;
}
static bool image_ok(const HtHeader *h) {
    uint8_t hash[32];
    if(mbedtls_sha256(ht_mapped(h->base),h->length,hash,0))return false;
    return !memcmp(hash,h->digest,32);
}
static uint32_t word(uint32_t addr) {
    uint32_t v;memcpy(&v,ht_mapped(addr),sizeof v);return v;
}
static HtSlot inspect(uint32_t base,bool trial) {
    HtSlot empty={0};
    bool confirmed=word(HT_OK_ADDR(base))==HT_GOOD;
    if(!confirmed && (!trial || word(HT_TRY_ADDR(base))!=UINT32_MAX ||
                      word(HT_OK_ADDR(base))!=UINT32_MAX)) return empty;
    HtHeader h;memcpy(&h,ht_mapped(HT_META(base)),sizeof h);
    if(!header_ok(&h,base) || !image_ok(&h))return empty;
    HtSlot result={base,h.version,confirmed};return result;
}
HtSlot ht_select(bool trial) {
    HtSlot a=inspect(HT_SLOT_A,trial), b=inspect(HT_SLOT_B,trial);
    return b.version>a.version ? b:a;
}
bool ht_mark(uint32_t base, bool confirm) {
    if(!slot(base))return false;
    uint32_t at=confirm?HT_OK_ADDR(base):HT_TRY_ADDR(base);
    uint32_t v=confirm?HT_GOOD:HT_TRIED;
    if(word(at)==v)return true;
    if(confirm && word(HT_TRY_ADDR(base))!=HT_TRIED)return false;
    return word(at)==UINT32_MAX && ht_write(at,&v,4) && word(at)==v;
}
void ht_begin(HtTransfer *s,HtSlot booted) {
    memset(s,0,sizeof *s);
    s->current=booted.version;
    s->target=(booted.base==HT_SLOT_A)?HT_SLOT_B:HT_SLOT_A;
    s->mv=ht_mv();
}
static void fail(HtTransfer *s,uint8_t code) {
    s->stage=FAILED;s->status=code;s->eraseLeft=0;
}
static uint16_t u16(const uint8_t *p){return p[0]+((uint16_t)p[1]<<8);}
static bool power(HtTransfer *s) {
    s->mv=ht_mv();
    if(s->mv<HT_BAT_MIN || s->mv>3600){fail(s,HT_POWER);return false;}
    return true;
}
void ht_erase_next(HtTransfer *s) {
    if(s->stage!=ERASING || !s->eraseLeft || !power(s))return;
    /* Invalidate the old inactive header before touching any instruction bytes. */
    uint32_t blocks=(s->h.length+HT_BLOCK-1)/HT_BLOCK;
    uint32_t at=(s->eraseLeft>blocks)?HT_META(s->target):s->target+(blocks-s->eraseLeft)*HT_BLOCK;
    if(!ht_erase(at)){fail(s,HT_FLASH);return;}
    if(!--s->eraseLeft){s->stage=WRITING;s->status=HT_OK;}
}
void ht_frame(HtTransfer *s,const uint8_t *p,uint16_t n) {
    if(s->stage==REBOOT || s->stage==ERASING)return;
    s->cmd=n?p[0]:0;s->unit=n>=4?u16(p+2):0;
    if(n<4 || n>HT_CHUNK+4 || n!=4u+p[1]){fail(s,HT_BAD_FRAME);return;}
    if(s->stage==FAILED)return;
    s->status=HT_OK;
    const uint8_t *data=p+4;
    const uint32_t addr=(uint32_t)s->unit*16;
    const uint32_t len=p[1];
    switch(s->cmd) {
    case HT_INFO:
        if(len || addr)fail(s,HT_BAD_FRAME);
        return;
    case HT_AUTH:
        if(s->stage!=START || addr!=s->auth || !len || (len&15) || len>HT_HEADER-s->auth){
            fail(s,HT_ORDER);return;
        }
        memcpy(((uint8_t*)&s->h)+s->auth,data,len);s->auth+=len;
        if(s->auth==HT_HEADER) {
            if(!power(s))return;
            if(s->h.version<=s->current || !header_ok(&s->h,s->target)){fail(s,HT_REJECT);return;}
            s->stage=HEADER_OK;
        }
        return;
    case HT_ERASE:
        if(s->stage!=HEADER_OK || addr!=s->target || len!=2 ||
           u16(data)!=(s->h.length+HT_BLOCK-1)/HT_BLOCK){fail(s,HT_ORDER);return;}
        if(!power(s))return;
        s->eraseLeft=u16(data)+1;
        s->stage=ERASING;s->status=HT_BUSY;return;
    case HT_WRITE:{
        if(s->stage!=WRITING || addr!=s->target+s->written || !len || (len&15) ||
           len>s->h.length-s->written || (addr%HT_PAGE)+len>HT_PAGE){fail(s,HT_ORDER);return;}
        if(!(s->written%HT_BLOCK) && !power(s))return;
        uint32_t aligned[HT_CHUNK/4];memcpy(aligned,data,len);
        if(!ht_write(addr,aligned,len) || memcmp(ht_mapped(addr),data,len)){fail(s,HT_FLASH);return;}
        s->written+=len;if(s->written==s->h.length)s->stage=CHECKING;
        return;}
    case HT_VERIFY:
        if(s->stage!=CHECKING || addr!=s->target+s->checked || !len || (len&15) ||
           len>s->h.length-s->checked || (addr%HT_PAGE)+len>HT_PAGE){fail(s,HT_ORDER);return;}
        if(memcmp(ht_mapped(addr),data,len)){fail(s,HT_MISMATCH);return;}
        s->checked+=len;
        if(s->checked==s->h.length)s->stage=DONE;
        return;
    case HT_END:
        if(s->stage!=DONE || addr || len){fail(s,HT_ORDER);return;}
        if(!power(s))return;
        if(!image_ok(&s->h)){fail(s,HT_MISMATCH);return;}
        /* The signed header is the commit record. The old confirmed slot is untouched. */
        if(!ht_write(HT_META(s->target),&s->h,HT_HEADER) ||
           memcmp(ht_mapped(HT_META(s->target)),&s->h,HT_HEADER)){fail(s,HT_FLASH);return;}
        s->stage=REBOOT;return;
    default:fail(s,HT_UNSUPPORTED);
    }
}
bool ht_committed(const HtTransfer *s){return s->stage==REBOOT;}
void ht_reply(const HtTransfer *s,uint8_t out[HT_REPLY]){
    out[0]=s->status;out[1]=s->cmd;out[2]=s->unit;out[3]=s->unit>>8;
    memcpy(out+4,"HT11",4);memcpy(out+8,&s->target,4);
    memcpy(out+12,&s->current,4);memcpy(out+16,&s->mv,2);
    out[18]=HT_CHUNK;out[19]=1;
}
