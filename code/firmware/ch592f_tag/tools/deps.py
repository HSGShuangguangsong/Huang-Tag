"""Pinned, integrity-checked WCH/Arm dependencies. No system installation required."""
from pathlib import Path
import hashlib, os, shutil, subprocess, zipfile, urllib.request, tempfile, time
ROOT = Path(__file__).resolve().parents[1]
BUILD = ROOT / '.build'
CACHE = Path(os.getenv('HT_CACHE', str(BUILD / 'cache'))).resolve()
SDK_ID = 'd839fa17492cc62d29eef2d2b7e44a6725a23e32'
GCC_ID = '8ee4117c75e131974d47ddaba2c77c2a520ecae4'
DEPS = {
    'ch592': (f'openwch/ch592/zip/{SDK_ID}', '4473929587ced0d486e5141998c1591a6ff34cf0890ea3dc66cf6bca56ee0fa9'),
    'mbedtls': ('Mbed-TLS/mbedtls/zip/refs/tags/mbedtls-3.6.5', '8821c6c3158c3bdce2a019486f3cbd64626b22b9fae2efeb7158065be48241ce'),
    'gcc': (f'Community-PIO-CH32V/toolchain-riscv-windows/zip/{GCC_ID}', 'd248d8f5597f15b0c5a93e0e9a647aeef557f99ed47e407ac37582b351cf8c3e')
}
def digest(p):
    with p.open('rb') as f:
        h=hashlib.sha256()
        for s in iter(lambda:f.read(1024*1024),b''): h.update(s)
        return h.hexdigest()
def acquire(key):
    url, sha=DEPS[key]
    dst=BUILD/'deps'/key
    stamp=dst/'.verified'
    if stamp.is_file() and stamp.read_text().strip()==sha: return dst
    CACHE.mkdir(parents=True,exist_ok=True)
    zip_path=CACHE/(key+'.zip')
    if not zip_path.exists():
        src='https://codeload.github.com/'+url
        print('Download',src,flush=True)
        tmp=zip_path.with_suffix('.part')
        for i in range(3):
            try:
                with urllib.request.urlopen(src,timeout=120) as inp, tmp.open('wb') as out:
                    shutil.copyfileobj(inp,out)
                if digest(tmp)!=sha: raise ValueError(f'Checksum failed: {key}')
                tmp.replace(zip_path)
                break
            except OSError:
                if i==2:raise
                time.sleep(1+i)
    if digest(zip_path)!=sha:raise ValueError(f'Bad SHA256: {zip_path}')
    with zipfile.ZipFile(zip_path) as z:
        for info in z.infolist():
            if info.is_dir() or '/' not in info.filename:continue
            rel=info.filename.split('/',1)[1]
            if key=='ch592' and not rel.startswith(('EVT/EXAM/BLE/HAL/','EVT/EXAM/BLE/LIB/','EVT/EXAM/BLE/OnlyUpdateApp_IAP/','EVT/EXAM/SRC/','LICENSE','README')):continue
            if key=='mbedtls' and not rel.startswith(('library/','include/','3rdparty/p256-m/','LICENSE','README')):continue
            path=(dst/rel).resolve()
            if dst.resolve() not in path.parents:raise ValueError(rel)
            path.parent.mkdir(parents=True,exist_ok=True)
            with z.open(info) as f,path.open('wb') as out: shutil.copyfileobj(f,out)
    stamp.write_text(sha+'\n')
    return dst
def compiler():
    path=os.environ.get('HT_GCC') or shutil.which('riscv-none-embed-gcc')
    if path: return Path(path).resolve()
    if os.name=='nt':return acquire('gcc')/'bin/riscv-none-embed-gcc.exe'
    raise SystemExit('Set HT_GCC to the WCH RISC-V GCC executable')
if __name__=='__main__':
    print(acquire('ch592'));print(acquire('mbedtls'))
    subprocess.run([compiler(),'--version'],check=True)
