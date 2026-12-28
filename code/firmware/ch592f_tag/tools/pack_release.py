"""Make the local test kit from explicitly allowed files. No source tree or keys are copied."""
from pathlib import Path
import hashlib
import json
import zipfile
from html.parser import HTMLParser
from serve import ROOT, APP, releases
from intelhex import IntelHex

def check(condition, what):
    if not condition:
        raise ValueError(what)

def sha(body):
    return hashlib.sha256(body).hexdigest()

class DownloadLinks(HTMLParser):
    def __init__(self):
        super().__init__()
        self.paths = []
    def handle_starttag(self, tag, attrs):
        meta = dict(attrs)
        if tag == 'a' and 'download' in meta:
            self.paths.append(meta['href'])

def kit():
    items = releases()
    manifest = json.loads(items['/firmware.json'][1])
    app = json.loads(items['/update_manifest.json'][1])
    version = manifest['versionName']
    board = 'HuangTag_R11_USB_' + version + '.hex'
    img = ROOT / 'dist' / board
    appname = app['apkUrl']
    binname = manifest['url']
    usb = IntelHex(str(img))
    package = items['/' + binname][1]
    size = int.from_bytes(package[12:16], 'little')
    check(usb.minaddr() == 0 and usb.maxaddr() < 0x70000, 'USB code range')
    check(usb.tobinstr(start=0x1000,size=size) == package[128:128+size], 'USB application mismatch')
    check(usb.tobinstr(start=0xf000,size=128) == package[:128], 'USB header mismatch')
    with zipfile.ZipFile(APP/appname) as a:
        check(a.testzip() is None, 'Damaged APK')
        check(a.read('res/raw/huang_tag_signer.der') == (ROOT/'signer.der').read_bytes(), 'APK public key')
    guide = (ROOT/'烧录接线与使用.html').read_text('utf-8')
    guide = guide.replace('href="dist/', 'href="').replace('href="../../Huang-Tag.apk"', f'href="{appname}"')
    guide = guide.replace('code/android/一键开启WiFi更新服务.bat', '一键开启WiFi更新服务.bat')
    batch = (APP/'一键开启WiFi更新服务.bat').read_bytes().replace(
        b'%~dp0..\\firmware\\ch592f_tag\\tools\\serve.py', b'%~dp0tools\\serve.py')
    check(b'%~dp0tools\\serve.py' in batch, 'LAN startup command')
    server = (ROOT/'tools/serve.py').read_text('utf-8').replace(
        'OTA = ROOT / "dist" / "ota"', 'OTA = ROOT / "ota"').replace('APP = ROOT.parents[1] / "android"', 'APP = ROOT')
    check('OTA = ROOT / "ota"' in server and 'APP = ROOT\n' in server, 'LAN paths')
    files = {
        '00_烧录接线与使用.html': guide.encode(),
        board: img.read_bytes(),
        appname: items['/' + appname][1],
        'ota/firmware.json': items['/firmware.json'][1],
        'ota/' + binname: package,
        'update_manifest.json': items['/update_manifest.json'][1],
        '一键开启WiFi更新服务.bat': batch,
        'tools/serve.py': server.encode(),
    }
    parser = DownloadLinks()
    parser.feed(guide)
    check(set(parser.paths) == {board,appname,'ota/'+binname}, 'Check version and links in the Chinese guide')
    files['SHA256SUMS.txt'] = ''.join(f'{sha(body)}  {name}\n' for name,body in files.items()).encode()
    output = ROOT/'dist'/('HuangTag_R11_Starter_'+version+'.zip')
    temp = output.with_suffix('.pending')
    with zipfile.ZipFile(temp,'w',compression=zipfile.ZIP_DEFLATED, compresslevel=6) as z:
        for path, data in files.items():
            info=zipfile.ZipInfo('HuangTag/'+path, (2026,1,1,0,0,0))
            info.compress_type=zipfile.ZIP_DEFLATED
            info.external_attr=0o644 << 16
            z.writestr(info, data)
    with zipfile.ZipFile(temp) as z:
        check(z.testzip() is None and len(z.namelist()) == len(files), 'Corrupt archive')
        for path, data in files.items():
            check(z.read('HuangTag/'+path) == data, 'Archive mismatch')
    temp.replace(output)
    # Keep the local installer in sync with the checksum-verified update payload.
    installer = APP.parent / 'Huang-Tag.apk'
    if not installer.exists() or installer.read_bytes() != files[appname]:
        staging = installer.with_suffix('.apk.pending')
        with staging.open('xb') as stream:
            stream.write(files[appname])
        staging.replace(installer)
    print(output.name, output.stat().st_size, sha(output.read_bytes()))

if __name__ == '__main__':
    kit()
