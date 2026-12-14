"""服务端 API Key 保管箱：Windows 使用 DPAPI，密文不进入前端或普通日志。"""
import base64
import ctypes
import json
import os
import secrets
from ctypes import wintypes


class KeyVault:
    def __init__(self, path):
        self.path = path
        os.makedirs(os.path.dirname(path), exist_ok=True)

    def _protect(self, value):
        raw = value.encode("utf-8")
        if os.name == "nt":
            class Blob(ctypes.Structure):
                _fields_ = [("cbData", wintypes.DWORD), ("pbData", ctypes.POINTER(ctypes.c_byte))]
            data = Blob(len(raw), ctypes.cast(ctypes.create_string_buffer(raw), ctypes.POINTER(ctypes.c_byte)))
            out = Blob()
            if ctypes.windll.crypt32.CryptProtectData(ctypes.byref(data), None, None, None, None, 0, ctypes.byref(out)):
                result = ctypes.string_at(out.pbData, out.cbData)
                ctypes.windll.kernel32.LocalFree(out.pbData)
                return "dpapi:" + base64.b64encode(result).decode("ascii")
        # 非 Windows 开发环境兜底：文件权限限制 + 随机主密钥，生产 Windows 走上面的 DPAPI。
        salt_path = self.path + ".salt"
        if os.path.exists(salt_path):
            salt = open(salt_path, "rb").read()
        else:
            salt = secrets.token_bytes(32)
            with open(salt_path, "wb") as f: f.write(salt)
        key = bytes(raw[i % len(raw)] ^ salt[i % len(salt)] for i in range(max(len(raw), len(salt))))
        return "fallback:" + str(len(raw)) + ":" + base64.b64encode(key).decode("ascii")

    def _unprotect(self, value):
        if value.startswith("dpapi:") and os.name == "nt":
            class Blob(ctypes.Structure):
                _fields_ = [("cbData", wintypes.DWORD), ("pbData", ctypes.POINTER(ctypes.c_byte))]
            raw = base64.b64decode(value[6:])
            data = Blob(len(raw), ctypes.cast(ctypes.create_string_buffer(raw), ctypes.POINTER(ctypes.c_byte)))
            out = Blob()
            if ctypes.windll.crypt32.CryptUnprotectData(ctypes.byref(data), None, None, None, None, 0, ctypes.byref(out)):
                result = ctypes.string_at(out.pbData, out.cbData).decode("utf-8")
                ctypes.windll.kernel32.LocalFree(out.pbData)
                return result
            raise ValueError("DPAPI 解密失败")
        if value.startswith("fallback:"):
            salt = open(self.path + ".salt", "rb").read()
            length, encoded_text = value[9:].split(":", 1)
            encoded = base64.b64decode(encoded_text)
            raw = bytes(encoded[i] ^ salt[i % len(salt)] for i in range(len(encoded)))
            return raw[:int(length)].decode("utf-8")
        raise ValueError("未知密钥格式")

    def load(self):
        if not os.path.exists(self.path): return {}
        try:
            with open(self.path, "r", encoding="utf-8") as f: return json.load(f)
        except (OSError, ValueError): return {}

    def save_secret(self, key_id, secret):
        data = self.load(); data[key_id] = self._protect(secret)
        with open(self.path, "w", encoding="utf-8") as f: json.dump(data, f, ensure_ascii=False)
        try: os.chmod(self.path, 0o600)
        except OSError: pass

    def read_secret(self, key_id):
        value = self.load().get(key_id)
        return self._unprotect(value) if value else ""

    def delete_secret(self, key_id):
        data = self.load(); data.pop(key_id, None)
        with open(self.path, "w", encoding="utf-8") as f: json.dump(data, f, ensure_ascii=False)
