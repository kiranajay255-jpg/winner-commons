"""Offline single-writer exchange. No SQL or file paths are accepted from a phone."""
import argparse
from contextlib import closing
from getpass import getpass
import hashlib
import json
import os
import sys
from pathlib import Path
import sqlite3


TABLES = ("records", "blobs", "metadata", "community_rooms", "community_entries",
          "community_reads", "community_operations", "community_history", "personal_drafts",
          "offline_operations")
MAGIC = b"WINM1"
LIMIT = 48 * 1024 * 1024


def encode(value):
    return json.dumps(value, ensure_ascii=False, separators=(",", ":"), sort_keys=True).encode()


def snapshot(db):
    names = {r[0] for r in db.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    return {name: [list(row) for row in db.execute(f'SELECT * FROM "{name}" ORDER BY rowid')]
            for name in TABLES if name in names}


def digest(tables):
    return hashlib.sha256(encode(tables)).hexdigest()


def replace_rows(db, tables):
    if set(tables) - set(TABLES) or not {"records", "blobs", "metadata"} <= set(tables):
        raise ValueError("数据表不完整或版本不匹配")
    users = json.loads(next(row[1] for row in tables["blobs"] if row[0] == "users"))
    if not users or not any(u.get("role") == "社长" for u in users.values()):
        raise ValueError("需保留社长账号")
    for key, user in users.items():
        if user.get("username") != key or not all(user.get(k) for k in ("password_hash", "salt", "role")):
            raise ValueError("用户记录不完整")
    for name, rows in tables.items():
        count = len(db.execute(f'PRAGMA table_info("{name}")').fetchall())
        if not count and not rows and name in ("personal_drafts", "offline_operations"):
            continue
        if not count or any(len(row) != count for row in rows):
            raise ValueError("请先将两端升级至相同数据库版本")
        db.execute(f'DELETE FROM "{name}"')
        db.executemany(f'INSERT INTO "{name}" VALUES ({",".join(["?"] * count)})', rows)


def seal(doc, password):
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    salt, iv = os.urandom(16), os.urandom(12)
    key = hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 600000, 32)
    raw = encode(doc)
    if len(raw) + 49 > LIMIT:
        raise ValueError("数据超过手机交换上限")
    return MAGIC + salt + iv + AESGCM(key).encrypt(iv, raw, MAGIC)


def unseal(data, password):
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    if not data.startswith(MAGIC) or len(data) > LIMIT:
        raise ValueError("文件格式或大小错误")
    key = hashlib.pbkdf2_hmac("sha256", password.encode(), data[5:21], 600000, 32)
    return json.loads(AESGCM(key).decrypt(data[21:33], data[33:], MAGIC))


def exchange(root, action, path, password):
    import local_launcher as launcher
    with launcher.instance_lock(root):
        manifest, _ = launcher.preflight(root)
        if not manifest.get("database_expected"):
            raise ValueError("请先启用电脑主机")
        with closing(sqlite3.connect(root / "data/winner_club.db")) as db:
            db.execute("BEGIN IMMEDIATE")
            tables = snapshot(db)
            config = root / "config/access_control.json"
            policy = json.loads(config.read_text(encoding="utf-8")).get("role_required", {}) if config.exists() else {}
            current = dict(host=manifest["home_id"], base=digest(tables), tables=tables, policy=policy)
            if action == "export":
                from wire_sync import versions, rows
                db.execute("CREATE TABLE IF NOT EXISTS winner_wire(id INTEGER PRIMARY KEY, state TEXT NOT NULL)")
                prior = db.execute("SELECT state FROM winner_wire WHERE id=1").fetchone()
                current["wire"] = versions(rows(db), json.loads(prior[0]) if prior else {})
                db.execute("INSERT OR REPLACE INTO winner_wire VALUES(1,?)", (encode(current["wire"]).decode(),))
                payload = seal(current, password)
                with path.open("xb") as stream:
                    stream.write(payload)
                db.commit()
                return "已导出加密数据，请保管口令"
            if path.stat().st_size > LIMIT:
                raise ValueError("文件过大")
            doc = unseal(path.read_bytes(), password)
            if doc["host"] != current["host"] or not doc["host"]:
                raise ValueError("主机不匹配")
            if doc.get("policy", {}) != policy:
                raise ValueError("角色权限已变动，请重新从电脑导出")
            if set(tables) - set(doc["tables"]):
                raise ValueError("手机数据缺少电脑端数据表")
            if doc["tables"] == tables:
                return "本批数据已同步"
            if doc["base"] != current["base"]:
                raise ValueError("电脑数据已有变化，保留两端副本，请先核对差异")
            backup = path.with_suffix(".before.winnerphone")
            if action == "check":
                replace_rows(db, doc["tables"])
                db.rollback()
                return "预检通过，尚未写入"
            if action != "apply":
                raise ValueError("操作无效")
            if db.execute("SELECT 1 FROM sqlite_master WHERE name='winner_wire'").fetchone():
                prior = db.execute("SELECT state FROM winner_wire WHERE id=1").fetchone()
                current["wire"] = json.loads(prior[0]) if prior else {}
            with backup.open("xb") as stream:
                stream.write(seal(current, password))
            replace_rows(db, doc["tables"])
            if db.execute("PRAGMA quick_check").fetchone()[0] != "ok":
                raise ValueError("数据库校验失败")
            db.commit()
            return "已同步，旧数据保存在 " + str(backup)


def interactive():
    import lan_network
    default = Path(os.environ["LOCALAPPDATA"]) / "WinnerAssistant-Pilot-20261024"
    print("Winner 助手 0.23.0  /  管理设备同步")
    print("首次同步请先运行 device_center.py 完成设备配对。请先停止电脑主机并完成备份。仅供持有同一管理库的受信任管理员使用。")
    root = Path(input(f"主机数据目录（回车使用 {default}） ").strip().strip('"') or default).resolve()
    if not (root / "runtime.json").is_file():
        raise ValueError("请指定含 runtime.json 的主机数据目录")
    choice = input("回车开启接收，1 导出整库，2 自动发现同库设备  ").strip()
    if choice == "1":
        from datetime import datetime
        target = Path.cwd() / datetime.now().strftime("Winner-PC-%Y%m%d-%H%M%S.winnerphone")
        print("导出位置", target)
        return ["export", "--home", str(root), "--file", str(target)]
    if choice == "2":
        return ["connect", "--home", str(root), "--address", "auto"]
    if choice:
        raise ValueError("未选择同步模式")
    candidates = lan_network.candidate_addresses()
    for i, row in enumerate(candidates, 1):
        print(i, row["interface"], row["address"])
    selected = input("输入 Wi-Fi 网卡序号或私网 IPv4 地址  ").strip()
    if selected.isdigit() and 1 <= int(selected) <= len(candidates):
        selected = candidates[int(selected)-1]["address"]
    return ["listen", "--home", str(root), "--address", selected]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", choices=["export", "check", "apply", "listen", "connect"])
    parser.add_argument("--home", required=True, type=Path)
    parser.add_argument("--file", type=Path)
    parser.add_argument("--address", help="listen 填本机地址，connect 填对方私网 IPv4")
    args = parser.parse_args(interactive() if len(sys.argv) == 1 else None)
    network = args.action in ("listen", "connect")
    if network and not args.address:
        parser.error("请指定 --address 局域网地址")
    if not network and not args.file:
        parser.error("请指定 --file 文件")
    password = getpass("交换口令（12–64位英文和数字组合） ")
    if not 12 <= len(password) <= 64 or not password.isascii() or not password.isalnum() or password.isalpha() or password.isdigit():
        parser.error("请使用12–64位英文和数字组合")
    if args.action == "export" and password != getpass("再次确认口令 "):
        parser.error("两次口令不一致")
    if network:
        from wire_sync import desktop
        result = desktop(args.home.resolve(), args.address, password, receive=args.action == "listen")
        print("已发送 {sent}，已接收 {received}，冲突 {conflicts}".format(**result))
        for item in result.get("groups", []) + result["items"]:
            print(item)
        return
    print(exchange(args.home.resolve(), args.action, args.file.resolve(), password))


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(str(error) if isinstance(error, (ValueError, OSError)) else "无法同步，请检查口令、文件及版本")
        raise SystemExit(1)
    finally:
        if len(sys.argv) == 1:
            input("回车关闭  ")
