"""Serve only the current signed tag update and the associated Android release on a private LAN."""
import argparse
import hashlib
import ipaddress
import json
import re
import socket
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OTA = ROOT / "dist" / "ota"
APP = ROOT.parents[1] / "android"
PRIVATE = tuple(ipaddress.ip_network(s) for s in ("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8"))


def allowed(host):
    try:
        return any(ipaddress.IPv4Address(host) in n for n in PRIVATE)
    except ValueError:
        return False


def releases(ota=OTA, app=APP):
    """Validate and snapshot the files before listening. Never serve a directory or follow request paths."""
    data = {}
    def add(folder, manifest, key, suffix, mime, max_size):
        meta = folder / manifest
        if meta.is_symlink() or meta.stat().st_size > 8192:
            raise ValueError("Invalid manifest " + manifest)
        raw = meta.read_bytes()
        info = json.loads(raw)
        name = info[key]
        if not re.fullmatch(r"[A-Za-z0-9_-][A-Za-z0-9_.-]{0,96}\." + suffix, name):
            raise ValueError("Invalid release filename in " + manifest)
        path = folder / name
        if path.resolve().parent != folder.resolve() or path.is_symlink() or not 0 < path.stat().st_size <= max_size:
            raise ValueError("Invalid release file " + name)
        body = path.read_bytes()
        if hashlib.sha256(body).hexdigest() != info["sha256"].lower():
            raise ValueError("Checksum mismatch for " + name)
        if suffix == "bin" and (info.get("format") != "HTF1" or info.get("board") != "HT11" or
                                info.get("chip") != "CH592F" or info["size"] != len(body) or
                                body[:8] != b"HTF1HT11"):
            raise ValueError("Invalid HT11 firmware release")
        data["/" + manifest] = ("application/json; charset=utf-8", raw)
        data["/" + name] = (mime, body)

    add(ota, "firmware.json", "url", "bin", "application/octet-stream", 2 * (56 * 1024 + 128))
    if (app / "update_manifest.json").is_file():
        add(app, "update_manifest.json", "apkUrl", "apk", "application/vnd.android.package-archive", 128 * 1024 * 1024)
    return data


class Handler(BaseHTTPRequestHandler):
    server_version = "HuangTag/1"
    sys_version = ""

    def do_HEAD(self):
        self.respond(False)

    def do_GET(self):
        self.respond(True)

    def respond(self, send_data):
        if not allowed(self.client_address[0]):
            self.send_error(403)
            return
        # App update checks append a cache-busting query. Only exact path names are accepted.
        endpoint = self.path.partition("?")[0]
        item = self.server.files.get(endpoint)
        if not item:
            self.send_error(404)
            return
        mime, payload = item
        self.send_response(200)
        self.send_header("Content-Type", mime)
        self.send_header("Content-Length", str(len(payload)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        if send_data:
            try:
                self.wfile.write(payload)
            except (BrokenPipeError, ConnectionResetError):
                pass

    def log_message(self, fmt, *args):
        pass  # Do not store client addresses or query content.


class Server(ThreadingHTTPServer):
    def __init__(self, bind, files):
        self.files = files
        super().__init__(bind, Handler)

    def verify_request(self, request, client_address):
        request.settimeout(15)
        return allowed(client_address[0])


def local_addresses():
    addresses = {a[4][0] for a in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET)}
    return sorted(a for a in addresses if allowed(a) and not a.startswith("127."))


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--bind", help="Optional LAN IPv4 address, or 127.0.0.1 for local testing")
    cli.add_argument("--port", type=int, default=8080)
    opts = cli.parse_args()
    if opts.bind and not allowed(opts.bind):
        cli.error("Select a private LAN address or 127.0.0.1")
    if not 0 <= opts.port <= 65535:
        cli.error("Port out of range")
    addresses = [opts.bind] if opts.bind else local_addresses()
    if not addresses:
        raise SystemExit("没有找到局域网 IPv4 地址，请先连接 Wi-Fi。")
    from contextlib import ExitStack
    from threading import Thread
    from time import sleep
    files = releases()
    print("Huang-Tag | 手机和电脑连接同一个可信 Wi-Fi。仅提供清单、固件包和安装包。")
    print("打开标签详情，点“更改下载地址”，粘贴对应的标签地址。")
    with ExitStack() as ctx:
        servers = []
        for ip in addresses:
            try:
                srv = ctx.enter_context(Server((ip, opts.port), files))
            except OSError as exc:
                print("无法监听", ip, exc)
                continue
            Thread(target=srv.serve_forever, daemon=True).start()
            servers.append(srv)
            url = "http://%s:%d/" % srv.server_address
            print("\n标签固件  " + url + "firmware.json")
            if "/update_manifest.json" in files:
                print("手机应用  " + url + "update_manifest.json")
        if not servers:
            raise SystemExit("没有可用端口，请检查网络或使用 --port 更换端口。")
        print("\n下载完成后按 Ctrl+C 停止。请勿将此端口映射到公网。", flush=True)
        try:
            while True:
                sleep(.5)
        except KeyboardInterrupt:
            for srv in servers:
                srv.shutdown()


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    main()
