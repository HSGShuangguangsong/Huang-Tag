import sys,os,subprocess,struct,json,hashlib
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'tools'))
import build
from intelhex import IntelHex
from deps import BUILD,ROOT,digest
from keys import PUBLIC
from cryptography.hazmat.primitives import serialization,hashes
from cryptography.hazmat.primitives.asymmetric import ec,utils
if not __debug__: raise RuntimeError('Do not use python -O for release tests')
build.init()
f=IntelHex(str(build.out/'HuangTag_Factory_Merged.hex'))
factory=BUILD/'test.flash'
factory.write_bytes(f.tobinstr(start=0,size=build.LIMIT))
manifest=json.loads((build.out/'ota/firmware.json').read_bytes())
package=build.out/'ota'/manifest['url']
assert digest(package)==manifest['sha256'] and package.stat().st_size==manifest['size']
assert sorted(p.name for p in (build.out/'ota').iterdir() if p.suffix=='.json')==['firmware.json']
assert f.tobinstr(start=build.B,size=0xf000)==b'\xff'*0xf000
pub=serialization.load_der_public_key(PUBLIC.read_bytes())
data=package.read_bytes()
released = {}
for base in [build.A,build.B]:
    header=data[:128]
    magic,model,addr,n,version,abi,chip,digest=struct.unpack('<4s4sIIII8s32s',header[:64])
    assert (magic,model,addr,version,abi,chip)==(b'HTF1',b'HT11',base,manifest['versionCode'],0x10001,b'CH592F\0\0')
    assert n<=build.SIZE and not n%16
    pub.verify(utils.encode_dss_signature(int.from_bytes(header[64:96],'big'),int.from_bytes(header[96:128],'big')),header[:64],ec.ECDSA(hashes.SHA256()))
    assert hashlib.sha256(data[128:128+n]).digest()==digest
    released[base]=(header,data[128:128+n])
    data=data[128+n:]
assert not data
# Construct a confirmed slot B from the previous, signed 1.1 package. This exercises the
# reverse update path B -> A without inventing any contents for either image.
old=(build.out/'ota/HuangTag_R11_1.1.bin').read_bytes()
old=old[128+struct.unpack_from('<I',old,12)[0]:]
assert old[:8]==b'HTF1HT11' and struct.unpack_from('<III',old,8)==(build.B,len(old)-128,257)
active_b=bytearray(factory.read_bytes())
active_b[build.B:build.B+len(old)-128]=old[128:]
meta=build.B+build.SIZE
active_b[meta:meta+128]=old[:128]
struct.pack_into('<I',active_b,meta+256,0x54525931)
struct.pack_into('<I',active_b,meta+512,0x4B4F5448)
(BUILD/'test-b.flash').write_bytes(active_b)
# USB deliverable must carry the exact same verified A image as its BLE counterpart.
latest=build.out/('HuangTag_R11_USB_'+manifest['versionName']+'.hex')
if latest.exists():
    usb=IntelHex(str(latest))
    ah,ai=released[build.A]
    assert usb.minaddr()==0 and usb.maxaddr()<build.LIMIT and usb.start_addr is None
    assert usb.tobinstr(start=build.A,size=len(ai))==ai
    assert usb.tobinstr(start=build.A+build.SIZE,size=128)==ah
    assert usb.tobinstr(start=build.A+build.SIZE+512,size=4)==b'HTOK'
    assert usb.tobinstr(start=build.B,size=0xf000)==b'\xff'*0xf000
    assert usb.tobinstr(start=build.ROM,end=build.B-1)==f.tobinstr(start=build.ROM,end=build.B-1)
    assert usb.tobinstr(start=0,size=16)==f.tobinstr(start=0,size=16)
    print('PASS USB + BLE payload identity, WCH ROM, reset vector and blank secondary slot')
cc=[os.environ['HT_ZIG'],'cc'] if 'HT_ZIG' in os.environ else [os.environ.get('CC','cc')]
m=build.mbed
inc=['-I'+str(x) for x in [BUILD,build.boot,build.m,m/'include',m/'library']]
src=[build.boot/'ht_ota.c',ROOT/'tests/test_iap.c',build.m/'p256-m.c',m/'library/sha256.c',m/'library/platform_util.c']
exe=BUILD/('test_iap.exe' if os.name=='nt' else 'test_iap')
opts=[*cc,'-O2','-UNDEBUG','-DMBEDTLS_PLATFORM_C','-ffunction-sections','-fdata-sections','-Wl,--gc-sections','-DMBEDTLS_CONFIG_FILE="mbed_config.h"',*inc]
subprocess.run([*opts,*src,'-o',exe],check=True)
subprocess.run([exe,factory,package],check=True)
print('PASS signed release fixture and ranges')
bridge=BUILD/('bridge'+exe.suffix)
src[1]=ROOT/'tests/bridge.c'
subprocess.run([*opts,*src,'-o',bridge],check=True)
ack=subprocess.run([bridge,factory],input=b'84000000\n?\n',capture_output=True)
info=bytes.fromhex(ack.stdout.decode().strip())
assert ack.returncode==2 and len(info)==20 and info[:8]==bytes.fromhex('00840000')+b'HT11'
assert int.from_bytes(info[8:12],'little')==build.B and int.from_bytes(info[12:16],'little')>=256
print('PASS INFO readback from actual fixture',info.hex())
buzzer=BUILD/('test_buzzer'+exe.suffix)
subprocess.run([*cc,'-O2','-UNDEBUG','-I'+str(ROOT/'tests/fake'),'-I'+str(ROOT/'APP/include'),
                ROOT/'tests/test_buzzer.c', ROOT/'APP/buzzer_pwm.c', '-o',buzzer],check=True)
subprocess.run([buzzer],check=True)
storage=BUILD/('test_storage'+exe.suffix)
subprocess.run([*cc,'-O2','-UNDEBUG','-I'+str(ROOT/'tests/fake'),'-I'+str(ROOT/'APP/include'),
                ROOT/'tests/test_storage.c', ROOT/'APP/tag_storage.c', '-o',storage],check=True)
subprocess.run([storage],check=True)
print('PASS built host bridge for Android <-> C protocol tests')
