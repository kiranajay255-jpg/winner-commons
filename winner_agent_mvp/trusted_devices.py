"""Local, password-sealed peer credentials. Never included in data transfers."""
import hmac
import json
import os
from pathlib import Path
import re
import secrets
import tempfile
import time

from wire_sync import Channel, crypt


def derive(key, data):
    return hmac.digest(key, b"device-23/" + data, "sha256")


def new_code():
    return f"{secrets.randbelow(10**12):012d}"


class Devices:
    def __init__(self, root, host, key):
        self.path = Path(root) / ("devices-" + derive(b"scope", host.encode()).hex()[:24] + ".bin")
        self.key = derive(key, b"registry")
        self.data = dict(id=secrets.token_hex(16), peers={})
        if self.path.exists():
            blob = self.path.read_bytes()
            try:
                self.data = json.loads(crypt(self.key, blob[:12], blob[12:], False))
            except Exception as exc:
                raise ValueError("无法解锁设备列表，请检查原交换口令") from exc

    def save(self):
        iv = os.urandom(12)
        payload = iv + crypt(self.key, iv, json.dumps(self.data).encode(), True)
        with tempfile.NamedTemporaryFile(dir=self.path.parent, delete=False) as f:
            f.write(payload)
            f.flush()
            os.fsync(f.fileno())
        os.replace(f.name, self.path)

    def manage(self, action="list", peer="", name=""):
        peers = self.data["peers"]
        if action != "list":
            if peer not in peers:
                raise ValueError("设备已失效")
            if action == "revoke":
                del peers[peer]
            elif action == "rename" and 0 < len(name.strip()) <= 30 and name.isprintable():
                peers[peer]["name"] = name.strip()
            else:
                raise ValueError("请填写 1 至 30 个可显示字符")
            self.save()
        return dict(id=self.data["id"], peers=[dict(id=k, name=v["name"], date=v["date"])
                                              for k, v in peers.items()])

    def handshake(self, sock, server, key, code=""):
        local = self.data["id"]
        if code:
            if not re.fullmatch("[0-9]{12}", code):
                raise ValueError("配对码应为 12 位数字")
            mode = derive(key, b"pair/" + code.encode())
        else:
            mode = derive(key, b"identify")
        channel = Channel(sock, mode, server)
        nonce = secrets.token_hex(32)
        channel.send([local, nonce])
        peer, other = channel.receive()
        if not re.fullmatch("[0-9a-f]{32}", peer) or not re.fullmatch("[0-9a-f]{64}", other) or peer == local:
            raise ValueError("设备身份异常")
        transcript = ((peer + other + local + nonce) if server else (local + nonce + peer + other)).encode()
        peers = self.data["peers"]
        if code:
            shared = derive(mode, transcript)
        elif peer in peers:
            shared = bytes.fromhex(peers[peer]["secret"])
        else:
            raise ValueError("设备未配对或已撤销，请先重新配对")
        session = derive(shared, transcript)
        proof = Channel(sock, session, server)
        proof.send("confirmed")
        if proof.receive() != "confirmed":
            raise ValueError("未确认设备身份")
        if code:
            peers[peer] = dict(name=peers.get(peer, {}).get("name", "设备 " + peer[-8:]),
                               date=time.strftime("%Y-%m-%d"), secret=shared.hex())
            self.save()
            proof.send("saved")
            if proof.receive() != "saved":
                raise ValueError("请重新配对")
        return session, peer
