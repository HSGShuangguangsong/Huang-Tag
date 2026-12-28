#include "CONFIG.h"
#include "huang_tag.h"
#include "huang_tag_config.h"
#include "huang_tag_profile.h"
#include "battery_adc.h"
#include "buzzer_pwm.h"
#include "tag_storage.h"
#include "ht_ota.h"

#define START      0x01
#define SOUND      0x02
#define SAMPLE     0x04
#define RESET      0x08
#define CONFIRM    0x10
#define QUIET      0x20
#define SAVE_ALIAS 0x40
static tmosTaskID task=INVALID_TASK_ID;
static uint16_t link=INVALID_CONNHANDLE, mv=3000;
static uint8_t pct=100;
static bool services, ota_pending, alias_dirty;
static uint8_t alias_cat, alias_len;
static uint8_t alias_name[HUANG_TAG_ALIAS_MAX_BYTES];
static uint8_t adv[]={
    2,1,6,9,9,'H','u','a','n','g','T','a','g',
    13,0xFF,0xFF,0xFF,'H','T',HUANG_TAG_PROTO_VER,0,100,0xB8,0x0B,
    (uint8_t)HUANG_TAG_TX_POWER_AT_1M,0,0
};
_Static_assert(sizeof adv==27,"HT manufacturer data");
static uint8_t rsp[31]={5,2,0x10,0xFF,0x0F,0x18};
static uint8_t rsp_len=6;
static void refresh_scan_rsp(void) {
    rsp_len=TagStorage_FormatScanRsp(rsp,alias_cat,alias_name,alias_len);
    GAPRole_SetParameter(GAPROLE_SCAN_RSP_DATA,rsp_len,rsp);
}
_Static_assert(BLE_TX_POWER == LL_TX_PWR_4_DBM, "initial radio power and RSSI must agree");
_Static_assert(HUANG_TAG_TX_RESTORE_MV > HUANG_TAG_TX_ECO_MV, "TX hysteresis");
/* Keep the reference used by the phone constant throughout each connection.
 * Sampling is inhibited while ringing. Retry a busy controller on a later update. */
static void __attribute__((noinline)) select_advertising_power(uint16_t idle_mv) {
    if (link != INVALID_CONNHANDLE || ota_pending || Buzzer_IsActive()) return;
    bool normal = adv[24] == (uint8_t)HUANG_TAG_TX_POWER_AT_1M;
    bool boost = idle_mv <= 3600 && idle_mv >=
        (normal ? HUANG_TAG_TX_ECO_MV : HUANG_TAG_TX_RESTORE_MV);
    if (normal == boost) return;
    if (LL_SetTxPowerLevel(boost ? LL_TX_PWR_4_DBM : LL_TX_PWR_0_DBM) == SUCCESS)
        adv[24] = (uint8_t)(boost ? HUANG_TAG_TX_POWER_AT_1M : HUANG_TAG_RSSI_1M_ECO);
}
static void update(void) {
    uint8_t flags=0;
    if(mv>=HT_BAT_MIN && mv<=3600 && !ota_pending)flags|=HUANG_TAG_FLAG_OTA_READY;
    if(pct<HUANG_TAG_BATT_LOW_PCT)flags|=HUANG_TAG_FLAG_LOW_BATT;
    if(Buzzer_IsActive())flags|=HUANG_TAG_FLAG_RINGING;
    adv[20]=flags;adv[21]=pct;adv[22]=LO_UINT16(mv);adv[23]=HI_UINT16(mv);
    if(link==INVALID_CONNHANDLE){
        select_advertising_power(mv);
        GAPRole_SetParameter(GAPROLE_ADVERT_DATA,sizeof adv,adv);
    }
    HuangTagProfile_UpdateTelemetry(link,mv,pct,Buzzer_GetMode(),Buzzer_GetFreqHz());
}
static void sample(void){
    if(Buzzer_IsActive())return;
    mv=Battery_ReadVoltageMv();
    pct=Battery_VoltageToPercent(mv);
    update();
}
static void buzz(uint8_t mode,uint8_t seconds,uint16_t hz){
    if(ota_pending)return;
    tmos_stop_task(task,SOUND);
    tmos_stop_task(task,QUIET);
    Buzzer_Stop();
    Buzzer_SetMode((huang_buzz_mode_t)mode,seconds,hz);
    if(Buzzer_IsActive())tmos_set_event(task,SOUND);
    else tmos_start_task(task,QUIET,MS1_TO_SYSTEM_TIME(2000));
    update();
}
static bool request_ota(void){
    if(ota_pending || Buzzer_IsActive() || link==INVALID_CONNHANDLE)return false;
    uint32_t confirmed;
    tmos_memcpy(&confirmed,ht_mapped(HT_OK_ADDR(HT_APP_BASE)),4);
    if(confirmed!=HT_GOOD)return false;
    sample();
    if(mv<HT_BAT_MIN || mv>3600)return false;
    if(alias_dirty){
        TagStorage_SaveAlias(alias_cat,alias_name,alias_len);
        alias_dirty=false;
    }
    ota_pending=true;
    if(!tmos_start_task(task,RESET,MS1_TO_SYSTEM_TIME(600))){ota_pending=false;return false;}
    return true;
}
static bool write_alias(uint8_t cat,const uint8_t *name,uint8_t len){
    if(ota_pending || cat>HUANG_TAG_CATEGORY_MAX || len>HUANG_TAG_ALIAS_MAX_BYTES)return false;
    alias_cat=cat;
    alias_len=len;
    if(len>0 && name!=NULL)tmos_memcpy(alias_name,name,len);
    refresh_scan_rsp();
    alias_dirty=true;
    /* 延迟 150ms 落盘：先让本连接周期的 ATT Write Response 稳妥发完，避免擦写 Flash 阻塞应答包。 */
    tmos_start_task(task,SAVE_ALIAS,MS1_TO_SYSTEM_TIME(150));
    return true;
}
static void state(gapRole_States_t st,gapRoleEvent_t *e) {
    switch(st&GAPROLE_STATE_ADV_MASK){
    case GAPROLE_ADVERTISING:
        if(services && !tmos_start_task(task,CONFIRM,MS1_TO_SYSTEM_TIME(1400)))SYS_ResetExecute();
        break;
    case GAPROLE_CONNECTED:
        if(e)link=((gapEstLinkReqEvent_t*)e)->connectionHandle;
        if(services && !tmos_start_task(task,CONFIRM,MS1_TO_SYSTEM_TIME(1400)))SYS_ResetExecute();
        tmos_start_task(task,QUIET,MS1_TO_SYSTEM_TIME(300));
        break;
    case GAPROLE_WAITING:{
        if(link!=INVALID_CONNHANDLE)HuangTagProfile_Disconnect(link);
        link=INVALID_CONNHANDLE;
        tmos_stop_task(task,SOUND);Buzzer_Stop();
        if(alias_dirty && !ota_pending){
            tmos_stop_task(task,SAVE_ALIAS);
            TagStorage_SaveAlias(alias_cat,alias_name,alias_len);
            alias_dirty=false;
        }
        update();
        if(!ota_pending){
            refresh_scan_rsp();
            uint8_t en=TRUE;
            GAPRole_SetParameter(GAPROLE_ADVERT_ENABLED,1,&en);
        }
        break;}
    case GAPROLE_ERROR:
        services=false;
        tmos_stop_task(task,SOUND);
        Buzzer_Stop();
        tmos_stop_task(task,CONFIRM);
        SYS_ResetExecute();
        break;
    default:break;
    }
}
static gapRolesCBs_t role={state,NULL,NULL};
static const huang_profile_cbs_t profile={buzz,request_ota,write_alias};
static uint16_t process(uint8_t id,uint16_t ev) {
    if(ev&SYS_EVENT_MSG){
        uint8_t *p=tmos_msg_receive(id);if(p)tmos_msg_deallocate(p);
        return ev^SYS_EVENT_MSG;
    }
    if(ev&START){
        sample();
        if(GAPRole_PeripheralStartDevice(id,NULL,&role)!=SUCCESS)SYS_ResetExecute();
        tmos_start_task(id,SAMPLE,MS1_TO_SYSTEM_TIME(60000));
        return ev^START;
    }
    if(ev&RESET){
        Buzzer_Stop();
        SYS_ResetKeepBuf(HT_KEEP);
        SYS_ResetExecute();
        return 0;
    }
    if(ev&CONFIRM){
        if(services && !ht_mark(HT_APP_BASE,true))SYS_ResetExecute();
        return ev^CONFIRM;
    }
    if(ev&SOUND){
        uint16_t delay=Buzzer_ProcessStepMs();
        if(delay && !tmos_start_task(id,SOUND,MS1_TO_SYSTEM_TIME(delay))){
            Buzzer_Stop();delay=0;
        }
        if(!delay){update();tmos_start_task(id,QUIET,MS1_TO_SYSTEM_TIME(2000));}
        return ev^SOUND;
    }
    if(ev&QUIET){sample();return ev^QUIET;}
    if(ev&SAVE_ALIAS){
        if(alias_dirty && !ota_pending){
            TagStorage_SaveAlias(alias_cat,alias_name,alias_len);
            alias_dirty=false;
        }
        return ev^SAVE_ALIAS;
    }
    if(ev&SAMPLE){
        static uint8_t minutes=0;
        if(++minutes>=30 || link!=INVALID_CONNHANDLE){minutes=0;sample();}
        tmos_start_task(id,SAMPLE,MS1_TO_SYSTEM_TIME(60000));
        return ev^SAMPLE;
    }
    return 0;
}
void HuangTag_Init(void){
    uint8_t mac[6];GetMACAddress(mac);adv[25]=mac[0];adv[26]=mac[1];
    TagStorage_LoadAlias(&alias_cat,alias_name,&alias_len);
    HuangTagProfile_SetAlias(alias_cat,alias_name,alias_len);
    rsp_len=TagStorage_FormatScanRsp(rsp,alias_cat,alias_name,alias_len);
    Buzzer_Init();task=TMOS_ProcessEventRegister(process);
    uint8_t en=TRUE;
    uint16_t mi=HUANG_TAG_CONN_MIN_INTERVAL,ma=HUANG_TAG_CONN_MAX_INTERVAL;
    GAP_SetParamValue(TGAP_DISC_ADV_INT_MIN,HUANG_TAG_ADV_INTERVAL_UNITS);
    GAP_SetParamValue(TGAP_DISC_ADV_INT_MAX,HUANG_TAG_ADV_INTERVAL_UNITS);
    GAPRole_SetParameter(GAPROLE_ADVERT_ENABLED,1,&en);
    GAPRole_SetParameter(GAPROLE_SCAN_RSP_DATA,rsp_len,rsp);
    GAPRole_SetParameter(GAPROLE_MIN_CONN_INTERVAL,2,&mi);
    GAPRole_SetParameter(GAPROLE_MAX_CONN_INTERVAL,2,&ma);
    GGS_SetParameter(GGS_DEVICE_NAME_ATT,sizeof(HUANG_TAG_ADV_NAME)-1,(void*)HUANG_TAG_ADV_NAME);
    GGS_AddService(GATT_ALL_SERVICES);
    GATTServApp_AddService(GATT_ALL_SERVICES);
    services=HuangTagProfile_AddService(&profile)==SUCCESS;
    if(!services)SYS_ResetExecute();
    tmos_set_event(task,START);
}
/* Keep the PWM timer clocked while a pulse train is running. Do not freeze the gate high. */
extern uint32_t __real_CH59x_LowPower(uint32_t time);
uint32_t __wrap_CH59x_LowPower(uint32_t time) {
    if(R8_PWM_OUT_EN&CH_PWM4)return 2;
    return __real_CH59x_LowPower(time);
}
