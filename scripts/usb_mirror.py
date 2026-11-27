#!/usr/bin/env python3
"""Serve one authorized USB Android screen to a local browser."""

import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
import secrets
import select
import shutil
import socket
import subprocess
import threading
import time


ROOT = Path(__file__).resolve().parent.parent
VERSION = "3.3.4"
SERVER_FILE = ROOT / "output" / "usb-mirror" / f"scrcpy-server-v{VERSION}.jar"
SERVER_HASH = "8588238c9a5a00aa542906b6ec7e6d5541d9ffb9b5d0f6e1bc0e365e2303079e"
LOOPBACK = "127.0.0.1"
STREAM_HEADER = "X-QuietTV-Mirror"


def receive_exact(connection, size):
    data = bytearray()
    while len(data) < size:
        chunk = connection.recv(size - len(data))
        if not chunk:
            raise OSError("ADB 连接已断开")
        data.extend(chunk)
    return bytes(data)


def adb_socket(port, *services, timeout=2):
    connection = socket.create_connection((LOOPBACK, port), timeout=timeout)
    try:
        for service in services:
            request = service.encode()
            connection.sendall(f"{len(request):04x}".encode() + request)
            if receive_exact(connection, 4) != b"OKAY":
                raise OSError("ADB 服务拒绝请求")
    except Exception:
        connection.close()
        raise
    return connection


def verify_usb(port, serial):
    with adb_socket(port, "host:devices-l") as connection:
        size = int(receive_exact(connection, 4), 16)
        devices = receive_exact(connection, size).decode().splitlines()
    for line in devices:
        fields = line.split()
        if fields[:2] == [serial, "device"] and any(field.startswith("usb:") for field in fields[2:]):
            return
    raise OSError("指定手机尚未通过 USB 连接并授权调试")


class MirrorServer(ThreadingHTTPServer):
    daemon_threads = False

    def __init__(self, args):
        self.args = args
        self.device = [args.adb, "-P", str(args.adb_port), "-s", args.serial]
        self.session = threading.Lock()
        self.stopping = threading.Event()
        self.page = Path(__file__).with_name("usb_mirror.html").read_bytes()
        super().__init__((LOOPBACK, args.port), MirrorHandler)
        self.host = f"{LOOPBACK}:{self.server_port}"

    def adb(self, *command):
        return subprocess.check_output(self.device + list(command), timeout=6).decode().strip()

    def open_video(self, scid, process):
        deadline = time.monotonic() + 6
        while time.monotonic() < deadline and process.poll() is None and not self.stopping.is_set():
            try:
                video = adb_socket(
                    self.args.adb_port, f"host:transport:{self.args.serial}",
                    f"localabstract:scrcpy_{scid}", timeout=0.5,
                )
                try:
                    # The forward-mode socket sends a zero byte before the video header.
                    if receive_exact(video, 1) == b"\0":
                        return video
                except OSError:
                    pass
                video.close()
            except OSError:
                pass
            self.stopping.wait(0.08)
        raise OSError("手机未启动画面流，请确认手机亮屏后重试")

    def stream(self, handler):
        verify_usb(self.args.adb_port, self.args.serial)
        identity = self.adb(
            "shell", "getprop ro.build.characteristics; am get-current-user"
        ).splitlines()
        if len(identity) != 2 or not identity[1].isdigit() or {"tv", "watch", "automotive"}.intersection(
            identity[0].split(",")
        ):
            raise OSError("目标须为可读取当前 Android 用户的 USB 手机")

        scid = f"{secrets.randbits(31):08x}"
        remote = f"/data/local/tmp/quiet-usb-mirror-{scid}.jar"
        self.adb("shell", f"test ! -e {remote}")
        process = None
        try:
            self.adb("push", str(self.args.server), remote)
            self.adb("shell", f"chmod 444 {remote}")
            if self.adb("shell", "am get-current-user") != identity[1]:
                raise OSError("手机正在切换 Android 用户，请重新打开投屏")
            options = (
                f"CLASSPATH={remote} exec app_process / com.genymobile.scrcpy.Server "
                f"{VERSION} scid={scid} tunnel_forward=true send_device_meta=false "
                "audio=false control=false video_codec=h264 max_size=1280 max_fps=30 "
                "video_bit_rate=3000000 video_codec_options=i-frame-interval=2 "
                "power_on=false clipboard_autosync=false log_level=warn"
            )
            process = subprocess.Popen(self.device + ["shell", "-T", options])
            with self.open_video(scid, process) as video:
                handler.video_response()
                while not self.stopping.is_set():
                    ready, _, _ = select.select([video, handler.connection], [], [], 0.5)
                    if handler.connection in ready:
                        break
                    if video in ready:
                        chunk = video.recv(65536)
                        if not chunk:
                            break
                        handler.wfile.write(chunk)
        finally:
            if process is not None and process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=2)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
            try:
                verify_usb(self.args.adb_port, self.args.serial)
                self.adb("shell", f"rm -f {remote}")
            except (OSError, subprocess.SubprocessError):
                print(f"手机已断开或无法清理临时组件 {remote}", flush=True)


class MirrorHandler(BaseHTTPRequestHandler):
    def setup(self):
        super().setup()
        self.connection.settimeout(5)
        self.video_started = False

    def log_message(self, *_):
        pass

    def respond(self, status, content_type, body=None):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Cross-Origin-Resource-Policy", "same-origin")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Security-Policy",
                         "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; "
                         "connect-src 'self'; frame-ancestors 'none'")
        if body is not None:
            self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        if body is not None:
            self.wfile.write(body)

    def message(self, status, message):
        self.respond(status, "text/plain; charset=utf-8", message.encode())

    def video_response(self):
        self.video_started = True
        self.respond(200, "application/octet-stream")

    def do_GET(self):
        if self.headers.get("Host") != self.server.host:
            self.message(403, "请使用终端显示的本机地址")
            return
        if self.path == "/":
            self.respond(200, "text/html; charset=utf-8", self.server.page)
            return
        if self.path != "/video" or self.headers.get(STREAM_HEADER) != "1":
            self.message(404, "页面不存在")
            return
        if not self.server.session.acquire(blocking=False):
            self.message(409, "另一标签页正在查看，请关闭后重试")
            return
        try:
            self.server.stream(self)
        except (BrokenPipeError, ConnectionResetError):
            pass
        except (OSError, subprocess.SubprocessError) as error:
            if not self.video_started:
                message = str(error) if type(error) is OSError else "手机通信失败，请确认 USB 连接和调试授权"
                self.message(502, message)
        finally:
            self.server.session.release()


def main():
    parser = argparse.ArgumentParser(description="在本机网页查看已授权的 USB 安卓手机")
    parser.add_argument("--serial", required=True, help="ADB 列出的 USB 手机序列号")
    parser.add_argument("--adb", default=shutil.which("adb") or
                        str(Path.home() / "Library/Android/sdk/platform-tools/adb"))
    parser.add_argument("--adb-port", type=int, default=5037, help="现有 ADB 服务的端口")
    parser.add_argument("--port", type=int, default=0, help="网页端口，默认由系统分配")
    parser.add_argument("--server", type=Path, default=SERVER_FILE, help="官方 scrcpy 服务端文件")
    args = parser.parse_args()
    try:
        if not args.server.is_file():
            raise OSError(f"缺少 scrcpy {VERSION} 服务端。请按 README 下载，或通过 --server 指定")
        if hashlib.sha256(args.server.read_bytes()).hexdigest() != SERVER_HASH:
            raise OSError(f"scrcpy {VERSION} 服务端校验失败")
        if shutil.which(args.adb) is None:
            raise OSError("找不到 ADB，请用 --adb 指定平台工具中的 adb")
        verify_usb(args.adb_port, args.serial)
        with MirrorServer(args) as server:
            print(f"在 Codex 内置浏览器打开 http://{server.host}/  （Ctrl+C 停止）", flush=True)
            try:
                server.serve_forever()
            except KeyboardInterrupt:
                pass
            finally:
                server.stopping.set()
    except OSError as error:
        parser.exit(1, f"{error}\n")


if __name__ == "__main__":
    main()
