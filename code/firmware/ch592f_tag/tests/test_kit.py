"""Extract the self-contained kit, verify its exact contents and exercise its private update service."""
import hashlib
import importlib.util
import json
import os
import subprocess
import sys
import tempfile
import threading
import zipfile
from pathlib import Path
from urllib.request import urlopen
from urllib.error import HTTPError

ROOT = Path(__file__).resolve().parents[1]


def main():
    if not __debug__:
        raise RuntimeError("tests require assertions")
    ver = json.loads((ROOT / 'dist/ota/firmware.json').read_bytes())['versionName']
    bundle = ROOT / 'dist' / ('HuangTag_R11_Starter_' + ver + '.zip')
    (ROOT / ".build").mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=ROOT / ".build", prefix="kit-") as folder:
        # Only unpack an archive that matches the known allowlist, including the server executable.
        work = Path(folder) / 'HuangTag'
        appmeta = json.loads((ROOT.parents[1] / 'android/update_manifest.json').read_bytes())
        meta = json.loads((ROOT / 'dist/ota/firmware.json').read_bytes())
        hexname = 'HuangTag_R11_USB_' + ver + '.hex'
        names = {hexname, appmeta['apkUrl'], 'ota/' + meta['url'], 'ota/firmware.json',
                 'update_manifest.json', '一键开启WiFi更新服务.bat', 'tools/serve.py',
                 '00_烧录接线与使用.html', 'SHA256SUMS.txt'}
        with zipfile.ZipFile(bundle) as z:
            assert z.testzip() is None and len(z.namelist()) == len(names)
            assert set(z.namelist()) == {'HuangTag/' + n for n in names}
            assert all('..' not in n and '\\' not in n and ':' not in n for n in z.namelist())
            z.extractall(folder)
        unchecked = names - {'SHA256SUMS.txt'}
        for line in (work/'SHA256SUMS.txt').read_text('utf-8').splitlines():
            digest, name = line.split('  ', 1)
            assert name in unchecked
            unchecked.remove(name)
            assert hashlib.sha256((work/name).read_bytes()).hexdigest() == digest
        assert not unchecked
        assert (work/'ota/firmware.json').read_bytes() == (ROOT/'dist/ota/firmware.json').read_bytes()
        assert (work/'ota'/meta['url']).read_bytes() == (ROOT/'dist/ota'/meta['url']).read_bytes()
        assert (work/appmeta['apkUrl']).read_bytes() == (ROOT.parents[1]/'android'/appmeta['apkUrl']).read_bytes()
        assert json.loads((work/'update_manifest.json').read_bytes()) == appmeta
        assert (work/hexname).read_bytes() == (ROOT/'dist'/hexname).read_bytes()
        assert b'%~dp0tools\\serve.py' in (work/'一键开启WiFi更新服务.bat').read_bytes()
        script = (ROOT/'tools/serve.py').read_text('utf-8')
        script = script.replace('OTA = ROOT / "dist" / "ota"', 'OTA = ROOT / "ota"')
        script = script.replace('APP = ROOT.parents[1] / "android"', 'APP = ROOT')
        assert (work/'tools/serve.py').read_text('utf-8') == script
        spec = importlib.util.spec_from_file_location('portable', work/'tools/serve.py')
        svc = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(svc)
        with svc.Server(('127.0.0.1', 0), svc.releases()) as srv:
            base = 'http://127.0.0.1:%d/' % srv.server_port
            t = threading.Thread(target=srv.serve_forever, daemon=True)
            t.start()
            try:
                for key, name in (('apkUrl', 'update_manifest.json'), ('url', 'firmware.json')):
                    with urlopen(base+name, timeout=5) as res:
                        manifest = json.load(res)
                    with urlopen(base+manifest[key], timeout=5) as res:
                        data = res.read()
                    assert hashlib.sha256(data).hexdigest() == manifest['sha256']
                    print('PASS kit', manifest[key], len(data))
                for rel in ['/','/tools/serve.py','/.local/', '/'+hexname]:
                    try:
                        urlopen(base[:-1]+rel,timeout=5).close()
                        raise AssertionError('Unexpected public file')
                    except HTTPError as exc:
                        assert exc.code == 404
                if '--with-gradle' in sys.argv:
                    env = {**os.environ, 'HT_TEST_MANIFEST_URL': base+'firmware.json'}
                    command = os.environ.get('HT_GRADLE', 'gradlew.bat' if os.name=='nt' else './gradlew')
                    project = ROOT.parents[1] / 'android' / 'HuangTagApp'
                    subprocess.run([command,'--offline','--no-daemon','--max-workers=3',
                                    ':app:testDebugUnitTest','--tests','*FirmwareTest.downloadSignedPackageAndRejectTamperOversizeAndRedirect',
                                    '--tests','*FirmwareTest.androidToCompiledBootloader'],
                                   env=env, cwd=project, check=True)
            finally:
                srv.shutdown()
                t.join(3)
    print('PASS portable package and HTTP allowlist')


if __name__ == '__main__':
    main()
