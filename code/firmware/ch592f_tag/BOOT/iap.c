/* CH592F boot selector + short-lived, signed BLE maintenance service.
 * No JumpIAP demo images are included in a production image. */
#include "CONFIG.h"
#include "HAL.h"
#include "ht_ota.h"
#include "huang_tag_config.h"
#include <string.h>

#define EV_START 1
#define EV_ERASE 2
#define EV_TICK 4
#define EV_EXIT 8
uint32_t MEM_BUF[BLE_MEMHEAP_SIZE/4] __attribute__((aligned(4)));
static HtTransfer tx;
static tmosTaskID task;
static uint8_t idle, connected;
static uint16_t elapsed;
static uint8_t ad[]={
    2,1,6, 3,3,0xE0,0xFE,
    13,9,'H','u','a','n','g','T','a','g','-','O','T','A',
    9,0xFF,0xFF,0xFF,'H','O',0,0,0,0
};
_Static_assert(sizeof(ad)==31,"BLE legacy advertisement");
static const uint8_t uuid_s[]={0xE0,0xFE}, uuid_c[]={0xE1,0xFE};
static const gattAttrType_t service={ATT_BT_UUID_SIZE,uuid_s};
static uint8_t flags=GATT_PROP_WRITE|GATT_PROP_READ;
static uint8_t reply[HT_REPLY];
static gattAttribute_t table[]={
    {{ATT_BT_UUID_SIZE,primaryServiceUUID},GATT_PERMIT_READ,0,(uint8_t*)&service},
    {{ATT_BT_UUID_SIZE,characterUUID},GATT_PERMIT_READ,0,&flags},
    {{ATT_BT_UUID_SIZE,uuid_c},GATT_PERMIT_READ|GATT_PERMIT_WRITE,0,reply}
};
static bStatus_t read_cb(uint16_t c,gattAttribute_t *a,uint8_t *p,uint16_t *n,uint16_t ofs,uint16_t max,uint8_t method){
    (void)c;(void)method;
    if(a->type.len!=ATT_BT_UUID_SIZE || memcmp(a->type.uuid,uuid_c,2))return ATT_ERR_ATTR_NOT_FOUND;
    if(ofs || max<HT_REPLY)return ATT_ERR_INVALID_VALUE_SIZE;
    ht_reply(&tx,reply);
    memcpy(p,reply,HT_REPLY);*n=HT_REPLY;
    return SUCCESS;
}
static bStatus_t write_cb(uint16_t c,gattAttribute_t *a,uint8_t *p,uint16_t n,uint16_t ofs,uint8_t method){
    (void)c;(void)method;
    if(a->type.len!=ATT_BT_UUID_SIZE || memcmp(a->type.uuid,uuid_c,2))return ATT_ERR_ATTR_NOT_FOUND;
    if(ofs || n<4 || n>HT_CHUNK+4)return ATT_ERR_INVALID_VALUE_SIZE;
    if(ht_committed(&tx) || tx.eraseLeft)return ATT_ERR_UNLIKELY;
    ht_frame(&tx,p,n);
    if(tx.status==HT_OK || tx.status==HT_BUSY)idle=0;
    if(tx.eraseLeft)tmos_set_event(task,EV_ERASE);
    if(ht_committed(&tx))tmos_start_task(task,EV_EXIT,MS1_TO_SYSTEM_TIME(1300));
    return SUCCESS;
}
static gattServiceCBs_t callbacks={read_cb,write_cb,NULL};
static void state(gapRole_States_t st, gapRoleEvent_t *e) {
    (void)e;
    switch(st&GAPROLE_STATE_ADV_MASK) {
        case GAPROLE_CONNECTED:connected=1;idle=0;break;
        case GAPROLE_WAITING:
            if(connected)tmos_set_event(task,EV_EXIT);
            break;
        case GAPROLE_ERROR:tmos_set_event(task,EV_EXIT);break;
        default:break;
    }
}
static gapRolesCBs_t role={state,NULL,NULL};
static uint16_t events(uint8_t id,uint16_t ev) {
    if(ev&SYS_EVENT_MSG) {
        uint8_t *p=tmos_msg_receive(id);if(p)tmos_msg_deallocate(p);
        return ev^SYS_EVENT_MSG;
    }
    if(ev&EV_EXIT){SYS_ResetExecute();return 0;}
    if(ev&EV_START){
        GAPRole_PeripheralStartDevice(id,NULL,&role);
        tmos_start_task(id,EV_TICK,MS1_TO_SYSTEM_TIME(1000));
        return ev^EV_START;
    }
    if(ev&EV_TICK){
        if(++idle>=40 || ++elapsed>=600)tmos_set_event(id,EV_EXIT);
        else tmos_start_task(id,EV_TICK,MS1_TO_SYSTEM_TIME(1000));
        return ev^EV_TICK;
    }
    if(ev&EV_ERASE){
        ht_erase_next(&tx);
        if(tx.eraseLeft)tmos_start_task(id,EV_ERASE,MS1_TO_SYSTEM_TIME(18));
        return ev^EV_ERASE;
    }
    return 0;
}
static void start_ota(HtSlot current){
    ht_begin(&tx,current);
    uint8_t mac[6];GetMACAddress(mac);
    memcpy(ad+27,mac,4);
    CH59x_BLEInit();HAL_Init();GAPRole_PeripheralInit();
    task=TMOS_ProcessEventRegister(events);
    uint8_t enable=TRUE;
    uint16_t lo=12,hi=24;
    GAP_SetParamValue(TGAP_DISC_ADV_INT_MIN,96);
    GAP_SetParamValue(TGAP_DISC_ADV_INT_MAX,96);
    GAPRole_SetParameter(GAPROLE_MIN_CONN_INTERVAL,sizeof lo,&lo);
    GAPRole_SetParameter(GAPROLE_MAX_CONN_INTERVAL,sizeof hi,&hi);
    GAPRole_SetParameter(GAPROLE_ADVERT_DATA,sizeof ad,ad);
    GAPRole_SetParameter(GAPROLE_ADVERT_ENABLED,1,&enable);
    GGS_SetParameter(GGS_DEVICE_NAME_ATT,12,ad+9);
    GGS_AddService(GATT_ALL_SERVICES);
    GATTServApp_AddService(GATT_ALL_SERVICES);
    if(GATTServApp_RegisterService(table,GATT_NUM_ATTRS(table),GATT_MAX_ENCRYPT_KEY_SIZE,&callbacks)!=SUCCESS)
        SYS_ResetExecute();
    tmos_set_event(task,EV_START);
}
__HIGH_CODE __attribute__((noinline)) static void loop(void) {
    for(;;)TMOS_SystemProcess();
}
int main(void) {
    GPIOA_ResetBits(HUANG_TAG_BUZZER_PIN);
    GPIOA_ModeCfg(HUANG_TAG_BUZZER_PIN,GPIO_ModeOut_PP_5mA);
    bool request=(R8_RESET_STATUS & RB_RESET_FLAG)==RST_FLAG_SW && R8_GLOB_RESET_KEEP==HT_KEEP;
    SYS_ResetKeepBuf(0);
    PWR_DCDCCfg(ENABLE);
    SetSysClock(CLK_SOURCE_PLL_60MHz);
    HtSlot found=ht_select(!request);
    if(!request && found.base && !found.confirmed &&
       (ht_mv()<HT_BAT_MIN || !ht_mark(found.base,false)))found=ht_select(false);
    if(found.base && (!request || ht_mv()<HT_BAT_MIN)) {
        /* No BLE peripherals started yet. Re-enter WCH startup with the new vector table. */
        ((void(*)(void))(uintptr_t)found.base)();
    }
    start_ota(found);
    loop();
    return 0;
}
