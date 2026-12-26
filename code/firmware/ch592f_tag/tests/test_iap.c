/* Mock ONLY the Flash and battery interfaces. Link the actual boot protocol,
 * Mbed TLS SHA-256 and p256-m verifier against the bytes shipped to the user. */
#include "ht_ota.h"
#ifdef NDEBUG
#error "Host checks require enabled assertions (compile with -UNDEBUG)"
#endif
#include <assert.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
/* COFF links the unused signing routines too. Any attempt to sign on this test target is a failure. */
#include "psa/crypto.h"
psa_status_t psa_generate_random(uint8_t *unused,size_t n){ (void)unused;(void)n;abort(); }
#define FLASH_SIZE 0x70000
static uint8_t flash[FLASH_SIZE],initial[FLASH_SIZE],file[2*(HT_HEADER+HT_MAX)];
static unsigned writes, erases, mv=3100, bad_write, bad_erase;
static uint32_t expected;
const uint8_t *ht_mapped(uint32_t addr){assert(addr<FLASH_SIZE);return flash+addr;}
uint16_t ht_mv(void){return mv;}
bool ht_erase(uint32_t at){
    assert(!(at%HT_BLOCK) && at>=expected && at<=HT_META(expected));
    if(++erases==bad_erase)return false;
    memset(flash+at,0xFF,HT_BLOCK);
    return true;
}
bool ht_write(uint32_t at,const void *in,uint32_t n){
    assert(at>=expected && at+n<=HT_META(expected)+HT_BLOCK);
    assert(n && !(n&3) && !(at&3) && (at%HT_PAGE)+n<=HT_PAGE);
    const uint8_t *p=in;
    if(++writes==bad_write){memcpy(flash+at,in,n/2);return false;}
    for(unsigned i=0;i<n;i++){assert(flash[at+i]==0xff);flash[at+i]&=p[i];}
    return true;
}
static HtTransfer s;
static HtHeader h;
static uint8_t *image;
static void begin(void){
    memcpy(flash,initial,sizeof flash);
    expected=HT_SLOT_B;writes=erases=bad_write=bad_erase=0;mv=3100;
    HtSlot a=ht_select(false);assert(a.confirmed && a.base==HT_SLOT_A);
    ht_begin(&s,a);
}
static uint8_t send(uint8_t cmd,uint32_t at,const void *p,unsigned n){
    uint8_t pkt[4+HT_CHUNK]={cmd,n,at>>4,at>>12},ack[20];
    assert(n<=HT_CHUNK && !(at&15));
    if(n)memcpy(pkt+4,p,n);
    ht_frame(&s,pkt,n+4);ht_reply(&s,ack);
    assert(ack[1]==cmd && ack[2]==pkt[2] && ack[3]==pkt[3]);
    return ack[0];
}
static void check_old(void){
    assert(!memcmp(flash,initial,HT_SLOT_B));
    assert(!memcmp(flash+HT_BOOT,initial+HT_BOOT,FLASH_SIZE-HT_BOOT));
    assert(ht_select(false).base==HT_SLOT_A);
}
static void auth(unsigned chunk) {
    assert(send(HT_INFO,0,NULL,0)==HT_OK);
    for(unsigned i=0;i<128;i+=chunk)assert(send(HT_AUTH,i,(uint8_t*)&h+i,chunk)==HT_OK);
}
static uint8_t erase(unsigned base){
    uint16_t n=(h.length+4095)/4096;
    return send(HT_ERASE,base,&n,2);
}
static void prepare(unsigned chunk){
    auth(chunk);assert(erase(HT_SLOT_B)==HT_BUSY);
    while(s.eraseLeft)ht_erase_next(&s);
    assert(s.status==HT_OK);
}
static void program(unsigned chunk,uint8_t cmd) {
    for(unsigned n=0;n<h.length;n+=chunk){
        unsigned len=h.length-n>chunk?chunk:h.length-n;
        assert(send(cmd,h.base+n,image+n,len)==HT_OK);
    }
}
static void commit(unsigned chunk){
    prepare(chunk);program(chunk,HT_WRITE);program(chunk,HT_VERIFY);
    assert(send(HT_END,0,NULL,0)==HT_OK && ht_committed(&s));
    check_old();
    HtSlot t=ht_select(true);assert(t.base==HT_SLOT_B && !t.confirmed && t.version==h.version);
    assert(ht_mark(t.base,false));assert(ht_select(true).base==HT_SLOT_A);
    assert(ht_mark(t.base,true));assert(ht_select(false).base==HT_SLOT_B);
    ht_begin(&s,ht_select(false));
    assert(s.target==HT_SLOT_A);
    assert(send(HT_AUTH,0,file,128)==HT_REJECT); /* equal version */
    flash[HT_SLOT_B+1024]^=2;
    assert(ht_select(true).base==HT_SLOT_A); /* bit error */
}
int main(int argc,char **argv) {
    assert(argc==3);
    FILE *f=fopen(argv[1],"rb");assert(f);assert(fread(initial,1,FLASH_SIZE,f)==FLASH_SIZE);fclose(f);
    f=fopen(argv[2],"rb");assert(f);size_t count=fread(file,1,sizeof file,f);fclose(f);
    HtHeader ha;memcpy(&ha,file,128);
    assert(ha.base==HT_SLOT_A && ha.length<=HT_MAX);
    memcpy(&h,file+128+ha.length,128);image=file+256+ha.length;
    assert(h.base==HT_SLOT_B && h.length<=HT_MAX && count==256+ha.length+h.length);
    begin();assert(send(HT_END,0,NULL,0)==HT_ORDER && !erases);
    begin();assert(send(HT_AUTH,0,file,128)==HT_REJECT && !erases);
    begin();h.rs[11]^=1;assert(send(HT_AUTH,0,&h,128)==HT_REJECT && !erases);h.rs[11]^=1;
    begin();mv=2650;assert(send(HT_AUTH,0,&h,128)==HT_POWER && !erases);
    begin();auth(16);assert(erase(HT_SLOT_A)==HT_ORDER && !erases);
    begin();auth(32);uint16_t count4k=0xffff;
    assert(send(HT_ERASE,HT_SLOT_B,&count4k,2)==HT_ORDER && !erases);
    begin();auth(64);bad_erase=2;assert(erase(HT_SLOT_B)==HT_BUSY);
    while(s.eraseLeft)ht_erase_next(&s);
    assert(s.status==HT_FLASH);check_old();
    begin();prepare(128);assert(send(HT_WRITE,HT_SLOT_B+16,image,16)==HT_ORDER);check_old();
    begin();prepare(128);bad_write=1;
    assert(send(HT_WRITE,HT_SLOT_B,image,16)==HT_FLASH);
    assert(ht_select(true).base==HT_SLOT_A);
    begin();prepare(16);program(16,HT_WRITE);assert(send(HT_END,0,NULL,0)==HT_ORDER);check_old();
    begin();prepare(128);program(128,HT_WRITE);image[0]^=1;
    assert(send(HT_VERIFY,HT_SLOT_B,image,128)==HT_MISMATCH);image[0]^=1;check_old();
    begin();prepare(64);image[13]^=1;program(64,HT_WRITE);program(64,HT_VERIFY);
    assert(send(HT_END,0,NULL,0)==HT_MISMATCH);image[13]^=1;check_old();
    begin();prepare(32);program(32,HT_WRITE);program(32,HT_VERIFY);bad_write=writes+1;
    assert(send(HT_END,0,NULL,0)==HT_FLASH && ht_select(true).base==HT_SLOT_A);
    for(unsigned chunk=16;chunk<=128;chunk*=2){begin();commit(chunk);}
    printf("PASS boot signatures / power / bounds / ACK / interrupted writes / fallback / rollback / 16..128 B\n");
    return 0;
}
