"""Build one USB factory image and/or a signed two-slot BLE release for CH592F R1.1."""
import argparse, io, struct, subprocess, os, re, hashlib, json, concurrent.futures, tempfile
from pathlib import Path
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, utils
from intelhex import IntelHex
from elftools.elf.elffile import ELFFile
from deps import ROOT, BUILD, acquire, compiler, digest
from keys import get_key, PUBLIC

A, B, ROM, BOOT, SIZE, LIMIT = 0x1000,0x40000,0x10000,0x50000,0xe000,0x70000
out=ROOT/'dist'
def run(cmd, **kw):
    p=subprocess.run([str(x) for x in cmd],capture_output=True,**kw)
    if p.stderr:print(p.stderr.decode('utf8','replace').replace(str(BUILD),'...').replace(str(ROOT),'...'),end='',flush=True)
    if p.returncode:raise SystemExit(f"command failed ({p.returncode}): {cmd[-1]}")
    return p.stdout
def version(s):
    a,b=map(int,s.split('.'))
    if not(1<=a<=255 and 0<=b<=255):raise ValueError(s)
    return a*256+b

def current_ota():
    path=out/'ota'/'firmware.json'
    if not path.exists():
        return 0
    meta=json.loads(path.read_bytes())
    code=version(meta['versionName'])
    if (meta.get('format'),meta.get('board'),meta.get('chip'),meta.get('versionCode'))!=('HTF1','HT11','CH592F',code):
        raise ValueError('Check dist/ota/firmware.json before publishing')
    return code

def next_ota():
    """Include USB-only builds and orphaned BINs so a version is never reused."""
    latest=current_ota()
    if not latest:
        raise ValueError('Missing firmware.json. Use an explicit --ota MAJOR.MINOR for the first release.')
    for path in [*out.glob('HuangTag_R11_USB_*.hex'),*(out/'ota').glob('HuangTag_R11_*.bin')]:
        name=path.stem.rsplit('_',1)[-1]
        if re.fullmatch(r'\d+\.\d+',name):
            latest=max(latest,version(name))
    if latest==0xffff:
        raise ValueError('No HT11 version remains')
    return latest+1

def save_release(path,data):
    """Install complete versioned files without overwriting an earlier release."""
    if path.exists():
        if path.read_bytes()!=data:
            raise ValueError(f'{path.name} already has different contents. Increase the version.')
        return
    with tempfile.TemporaryDirectory(dir=path.parent) as work:
        candidate=Path(work)/path.name
        candidate.write_bytes(data)
        # Windows rename and POSIX hard-link creation both reject occupied names.
        if os.name=='nt':
            candidate.rename(path)
        else:
            os.link(candidate,path)
def init():
    global sdk,ble,mbed,src,drv,hal,gcc,ccargs,boot,app,m
    boot=ROOT/'BOOT';app=ROOT/'APP'
    gcc=compiler()
    sdk=acquire('ch592')/'EVT/EXAM'
    mbed=acquire('mbedtls')
    m=mbed/'3rdparty/p256-m/p256-m'
    ble=sdk/'BLE';hal=ble/'HAL';src=sdk/'SRC';drv=src/'StdPeriphDriver'
    pub=serialization.load_der_public_key(PUBLIC.read_bytes()).public_bytes(serialization.Encoding.X962,serialization.PublicFormat.UncompressedPoint)
    if len(pub)!=65 or pub[0]!=4:raise ValueError('Expected P-256 key')
    (BUILD/'signer.h').write_text('static const unsigned char ht_public_key[64]={'+','.join(map(str,pub[1:]))+'};\n')
    ccargs=['-march=rv32imac','-mabi=ilp32','-msmall-data-limit=8','-Os','-ffunction-sections','-fdata-sections','-fno-common','-fno-strict-aliasing','-fno-builtin','-fno-delete-null-pointer-checks','-fstack-usage']
def make(base, ver=0):
    is_boot=base==BOOT
    target='boot' if is_boot else f'v{ver}-{base:05x}'
    d=BUILD/target;d.mkdir(exist_ok=True)
    sample=ble/'OnlyUpdateApp_IAP'
    ld=(sample/'Ld/Link.ld').read_text()
    stack=4096 if is_boot else 3072
    ld=ld.replace('0x0000C000, LENGTH = 16K',f'{base:#x}, LENGTH = {(LIMIT-BOOT) if is_boot else SIZE}').replace('__stack_size = 512;',f'__stack_size = {stack};')
    assert f'{base:#x},' in ld
    (d/'ht.ld').write_text(ld)
    includes=[app/'include',boot,BUILD,ble,ble/'LIB',hal/'include',src/'RVMSIS',drv/'inc',mbed/'include',mbed/'library',m]
    options=['-I'+str(i) for i in includes]+['-DMBEDTLS_CONFIG_FILE="mbed_config.h"','-DHT_VERSION='+str(ver),'-DHT_APP_BASE='+str(base)]
    mcu=hal/'MCU.c'
    if is_boot:
        options+=['-DHT_IAP']
        # Same radio, different service table. Flip the locally administered bit of the
        # public address to keep Android's application and IAP GATT caches separate.
        raw=mcu.read_bytes();key=b'GetMACAddress(MacAddr);'
        assert raw.count(key)==1
        mcu=d/'MCU.c'
        mcu.write_bytes(raw.replace(key,key+b' MacAddr[5] ^= 0x02;'))
    sources=[src/'RVMSIS/core_riscv.c',sample/'Startup/startup_CH592.S',ble/'LIB/ble_task_scheduler.S',
             mcu,hal/'RTC.c',hal/'SLEEP.c',boot/'ht_ota.c',boot/'flash.c',app/'battery_adc.c']
    sources += [drv/('CH59x_'+n+'.c') for n in ('adc','clk','flash','gpio','pwm','pwr','sys','timer0','timer1','timer2','timer3','uart1')]
    if is_boot:
        sources+=[boot/'iap.c',mbed/'library/sha256.c',mbed/'library/platform_util.c',m/'p256-m.c']
    else:sources+=[app/n for n in ('buzzer_pwm.c','main.c','huang_tag.c','huang_tag_profile.c','tag_storage.c')]
    def compile_file(p):
        dest=d/(p.name+'.o')
        flags=[] if p.suffix=='.S' else ['-std=gnu11','-include',app/'include/CONFIG.h','-Werror=implicit-function-declaration','-Werror=incompatible-pointer-types','-Werror=return-type']
        if p.parent in (boot,app):
            flags += ['-Wall','-Wextra','-Werror']
        if p.parent in (m,mbed/'library'):flags=['-std=gnu11']
        run([gcc,*ccargs,*options,*flags,'-c',p,'-o',dest])
        return dest
    with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
        objects=list(pool.map(compile_file,sources))
    link(d,objects,d/'ht.ld',[] if is_boot else ['-Wl,--wrap=CH59x_LowPower'])
    return load(d,base,(LIMIT-BOOT) if is_boot else SIZE)
def link(d,objects,ld,extras):
    run([gcc,*ccargs,'-nostartfiles','--specs=nano.specs','--specs=nosys.specs','-T',ld,'-Wl,--gc-sections','-Wl,-Map='+str(d/'out.map'),*extras,*objects,'-Wl,--start-group',drv/'libISP592.a','-lc','-lm','-lgcc','-Wl,--end-group','-o',d/'out.elf'])
def load(d,base,size):
    elf=d/'out.elf'
    with elf.open('rb') as f:
        ef=ELFFile(f)
        assert ef['e_entry']==base and ef['e_machine']=='EM_RISCV'
        for s in ef.iter_segments():
            if s['p_type']=='PT_LOAD' and s['p_filesz']:
                assert base<=s['p_paddr'] and s['p_paddr']+s['p_filesz']<=base+size
        if base!=0:
            syms={s.name:s['st_value'] for s in ef.get_section_by_name('.symtab').iter_symbols()}
            assert syms['_ebss']<=(syms['_eusrstack']-syms['__stack_size']) and syms['_eusrstack']==0x20006800
            assert syms['_vector_base']==0x20002000
            assert syms['LLE_IRQHandler']!=syms['NMI_Handler']
            if base!=BOOT: assert '__wrap_CH59x_LowPower' in syms
            print('SRAM free below stack',(syms['_eusrstack']-syms['__stack_size'])-syms['_ebss'],'bytes')
    objcopy=gcc.with_name(gcc.name.replace('gcc','objcopy'))
    run([objcopy,'--gap-fill','0xff','-O','binary',elf,d/'out.bin'])
    data=(d/'out.bin').read_bytes()
    data+=b'\xff'*(-len(data)%16)
    print(f'{d.name}: {len(data)} bytes @ {base:#08x}')
    assert 0<len(data)<=size
    return data
def jump():
    d=BUILD/'reset';d.mkdir(exist_ok=True)
    (d/'reset.ld').write_text('ENTRY(_start)\nSECTIONS { . = 0; .init : { KEEP(*(.init)) } }\n')
    run([gcc,*ccargs,'-c',boot/'reset.S','-o',d/'reset.o'])
    link(d,[d/'reset.o'],d/'reset.ld',[])
    data=load(d,0,4096)
    # RISC-V JAL x0, BOOT
    inst=int.from_bytes(data[:4],'little')
    dest=((inst>>31)<<20)|(((inst>>21)&1023)<<1)|(((inst>>20)&1)<<11)|(inst&0xff000)
    assert (inst&0xfff)==0x06f and dest==BOOT
    return data
def entry(k,base,ver,payload):
    header=struct.pack('<4s4sIIII8s32s',b'HTF1',b'HT11',base,len(payload),ver,0x10001,b'CH592F',hashlib.sha256(payload).digest())
    sig=k.sign(header,ec.ECDSA(hashes.SHA256(),deterministic_signing=True))
    k.public_key().verify(sig,header,ec.ECDSA(hashes.SHA256()))
    data=header+b''.join(x.to_bytes(32,'big') for x in utils.decode_dss_signature(sig))
    assert len(data)==128
    return data+payload
def factory(k,ver,filename='HuangTag_Factory_Merged.hex'):
    bootdata=make(BOOT)
    image=entry(k,A,ver,make(A,ver))
    rom=IntelHex(str(ble/'LIB/CH59xBLE_ROM.hex'))
    assert rom.minaddr()==ROM and rom.maxaddr()<B
    h=IntelHex();h.merge(rom,overlap='error');h.start_addr=None
    # Explicitly emit empty slot B as well, so a service re-flash invalidates any prior trial.
    for addr,data in [(0,jump()),(A,image[128:]),(A+SIZE,image[:128]),(A+SIZE+512,struct.pack('<I',0x4B4F5448)),(B,b'\xff'*(SIZE+4096)),(BOOT,bootdata)]:
        block=IntelHex();block.puts(addr,data);h.merge(block,overlap='error')
    assert h.minaddr()==0 and h.maxaddr()<LIMIT
    path=out/filename
    encoded=io.StringIO()
    h.write_hex_file(encoded,write_start_addr=False,byte_count=16)
    chk=IntelHex(io.StringIO(encoded.getvalue()))
    assert chk.segments()==h.segments() and chk.tobinstr()==h.tobinstr()
    save_release(path,encoded.getvalue().replace('\n',os.linesep).encode('ascii'))
    print('USB:',path.name,digest(path))
def publish(k,ver):
    if ver<current_ota():
        raise ValueError('Refusing to downgrade the active OTA manifest')
    package=b''.join(entry(k,at,ver,make(at,ver)) for at in [A,B])
    folder=out/'ota';folder.mkdir(exist_ok=True)
    path=folder/f'HuangTag_R11_{ver>>8}.{ver&255}.bin'
    save_release(path,package)
    manifest=dict(format='HTF1',board='HT11',chip='CH592F',versionCode=ver,versionName=f'{ver>>8}.{ver&255}',url=path.name,size=len(package),sha256=digest(path))
    with tempfile.TemporaryDirectory(dir=folder) as work:
        pending=Path(work)/'firmware.json'
        pending.write_text(json.dumps(manifest,indent=2)+'\n',encoding='utf8')
        if ver<current_ota():
            raise ValueError('A newer OTA manifest is already active')
        pending.replace(folder/'firmware.json')
    print('BLE:',path.name,digest(path))
def main():
    if not __debug__: raise RuntimeError('Do not disable release checks')
    cli=argparse.ArgumentParser()
    cli.add_argument('--factory',type=version,metavar='MAJOR.MINOR',
                     help='Build a versioned USB image. Does not replace the original 1.0 test baseline.')
    target=cli.add_mutually_exclusive_group()
    target.add_argument('--ota',type=version,metavar='MAJOR.MINOR')
    target.add_argument('--next-ota',action='store_true',help='Sign the next local application release, leaving USB images intact')
    args=cli.parse_args()
    if args.next_ota:
        if args.factory:cli.error('Use an explicit --ota with --factory')
        args.ota=next_ota()
        print(f'Building HT11 OTA {args.ota>>8}.{args.ota&255}')
    if args.ota and args.ota<current_ota():cli.error('The current OTA is newer. Use --next-ota.')
    if not args.factory and not args.ota:cli.error('choose --factory and/or --ota')
    if args.factory and args.ota and args.ota<args.factory:cli.error('OTA release cannot be older than factory')
    k=get_key();init();out.mkdir(exist_ok=True)
    if args.factory:
        name=f'HuangTag_R11_USB_{args.factory>>8}.{args.factory&255}.hex'
        factory(k,args.factory,name)
    if args.ota:publish(k,args.ota)
if __name__=='__main__':main()
