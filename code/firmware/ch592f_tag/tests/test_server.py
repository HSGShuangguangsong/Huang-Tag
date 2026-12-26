"""No LAN listener. Check whitelist, byte identity, hash failures and the two manifests on loopback."""
import hashlib
import json
import sys
import tempfile
import threading
from pathlib import Path
from urllib.request import Request, urlopen
from urllib.error import HTTPError

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
from serve import Server, releases, allowed, OTA


def run():
    assert all(allowed(a) for a in ["192.168.1.3", "172.16.0.5", "172.31.255.1", "10.1.2.3", "127.0.0.1"])
    assert all(not allowed(a) for a in ["0.0.0.0", "1.2.3.4", "172.32.0.1", "::1", "localhost"])
    files = releases()
    with Server(("127.0.0.1", 0), files) as srv:
        base = "http://127.0.0.1:%s/" % srv.server_port
        t = threading.Thread(target=srv.serve_forever, daemon=True)
        t.start()
        try:
            for name, key in (("firmware.json", "url"), ("update_manifest.json", "apkUrl")):
                with urlopen(base + name + "?ts=100", timeout=3) as resp:
                    obj = json.load(resp)
                with urlopen(base + obj[key], timeout=3) as resp:
                    data = resp.read()
                assert hashlib.sha256(data).hexdigest() == obj["sha256"]
                with urlopen(Request(base + obj[key], method="HEAD"), timeout=3) as resp:
                    assert not resp.read() and int(resp.getheader("Content-Length")) == len(data)
                print("PASS", name, obj["versionName"], len(data), "bytes")
            assert len(files) == 4
            for path in ("", "HuangTagApp/", "tools/keys.py", "../README.md", "%2e%2e/secret", "other.bin",
                         "dist/HuangTag_Factory_Merged.hex", "signer.der", ".local/signing-key.dpapi"):
                try:
                    urlopen(base + path, timeout=3).close()
                    raise AssertionError(path)
                except HTTPError as exc:
                    assert exc.code == 404
        finally:
            srv.shutdown()
            t.join(3)
    with tempfile.TemporaryDirectory() as d:
        root = Path(d)
        obj = json.loads((OTA / "firmware.json").read_bytes())
        (root / "firmware.json").write_text(json.dumps(obj))
        (root / obj["url"]).write_bytes(b"bad data")
        try:
            releases(ota=root)
            raise AssertionError("wrong digest accepted")
        except ValueError as exc:
            assert "Checksum" in str(exc)
    print("PASS only allowlisted files reachable, bad release rejected")


if __name__ == "__main__":
    run()
