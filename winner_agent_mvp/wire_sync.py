"""Single-session, authenticated LAN delta exchange for trusted copies of one club."""
import base64
import hashlib
import hmac
import ipaddress
import json
import os
import socket
import struct
import sys
import time

from phone_transfer import encode, digest

PORT = 18463
LIMIT = 12 * 1024 * 1024
TYPES = {"project", "competition", "member", "mentor", "task", "ticket",
         "club_notification", "learning_resource", "decision", "work_log"}
LABELS = dict(project="项目", competition="比赛", member="成员", mentor="导师",
              task="待办", ticket="工单", club_notification="通知", learning_resource="资源",
              decision="决策", work_log="工作日志", forum="论坛")
NETWORKS = tuple(map(ipaddress.ip_network, ["10.0.0.0/8", "192.168.0.0/16", "172.16.0.0/12"]))


def lan(address):
    ip = ipaddress.IPv4Address(address)
    if not any(ip in net for net in NETWORKS):
        raise ValueError("请使用同一局域网内的 IPv4 地址")
    return str(ip)


def secret(password, host):
    return hashlib.pbkdf2_hmac("sha256", password.encode(), b"winner-wire-1/" + host.encode(), 600000)


def crypt(key, iv, data, encrypt):
    if hasattr(sys, "getandroidapilevel"):
        from java import jclass
        codec = jclass("cn.winnerclub.assistant.pilot.WireCipher")
        args = [base64.b64encode(v).decode("ascii") for v in (key, iv, data)]
        return base64.b64decode(str(codec.transform(encrypt, *args)))
    from cryptography.hazmat.primitives.ciphers.aead import AESGCM
    aes = AESGCM(key)
    return (aes.encrypt if encrypt else aes.decrypt)(iv, data, None)


class Channel:
    """Fresh two-party challenge; directional keys and monotone message nonces."""
    def __init__(self, sock, key, server):
        self.sock = sock
        self.deadline = time.monotonic() + 40
        self.sent = self.received = 0
        nonce = os.urandom(32)
        sock.settimeout(12)
        sock.sendall(nonce)
        other = self.read(32)
        session = other + nonce if server else nonce + other
        keys = [hmac.digest(key, tag + session, "sha256") for tag in (b"client", b"server")]
        self.tx, self.rx = keys[::(-1 if server else 1)]

    def read(self, size):
        data = bytearray()
        while len(data) < size:
            if time.monotonic() > self.deadline:
                raise TimeoutError()
            block = self.sock.recv(min(65536, size - len(data)))
            if not block:
                raise ConnectionError("连接已断开")
            data.extend(block)
        return bytes(data)

    def send(self, value):
        raw = encode(value)
        if len(raw) + 16 > LIMIT:
            raise ValueError("本次变化过多，请使用加密包")
        data = crypt(self.tx, self.sent.to_bytes(12, "big"), raw, True)
        self.sent += 1
        self.sock.sendall(struct.pack("!I", len(data)) + data)

    def receive(self):
        size, = struct.unpack("!I", self.read(4))
        if not 16 <= size <= LIMIT:
            raise ValueError("同步消息大小异常")
        raw = crypt(self.rx, self.received.to_bytes(12, "big"), self.read(size), False)
        self.received += 1
        return json.loads(raw)


def rows(db):
    records = {kind + "/" + ident: [kind, ident, payload, stamp, status]
               for kind, ident, payload, stamp, status in db.execute("SELECT * FROM records")
               if kind in TYPES}
    for row in db.execute("SELECT * FROM community_entries WHERE room='forum'"):
        records["forum/" + str(row[0])] = list(row)
    return records


def versions(data, saved):
    result = {}
    for key, row in data.items():
        now = digest(row)
        old = saved.get(key)
        if old and old[0] == now:
            result[key] = old
        else:
            # A revert to old content has a new revision, so stale peers cannot undo it.
            parent = old[1] if old else ""
            result[key] = [now, digest([now, parent]), *(old[1:32] if old else [])]
    return result


def plan(local, other):
    push, pull, conflict = [], [], []
    for key in sorted(set(local) | set(other)):
        a, b = local.get(key), other.get(key)
        if not b:
            push.append(key)
        elif not a:
            pull.append(key)
        elif a[0] == b[0]:
            continue
        elif b[1] in a[2:] and a[1] not in b[2:]:
            push.append(key)
        elif a[1] in b[2:] and b[1] not in a[2:]:
            pull.append(key)
        else:
            conflict.append(key)
    # Sequential forum ids can collide after two disconnected authors post.
    # Keep threads together, including replies referencing a disputed parent.
    if any(k.startswith("forum/") for k in conflict):
        for batch in (push, pull):
            batch[:] = [k for k in batch if not k.startswith("forum/")]
    return push, pull, conflict


def apply_rows(db, incoming, expected, remote):
    if sorted(incoming) != expected:
        raise ValueError("增量清单不匹配")
    for key, row in incoming.items():
        if digest(row) != remote[key][0]:
            raise ValueError("记录摘要不匹配")
        kind, ident = key.split("/", 1)
        if kind in TYPES and len(row) == 5 and row[:2] == [kind, ident]:
            obj = json.loads(row[2])
            if str(obj.get("id")) != ident or obj.get("status", "") != row[4]:
                raise ValueError("记录字段不匹配")
            db.execute("""INSERT INTO records VALUES(?,?,?,?,?) ON CONFLICT(object_type,id)
                          DO UPDATE SET payload=excluded.payload,last_updated=excluded.last_updated,
                          status=excluded.status""", row)
        elif kind == "forum" and len(row) == 11 and row[1] == "forum" and str(row[0]) == ident:
            previous = db.execute("SELECT room,author,created FROM community_entries WHERE seq=?", (row[0],)).fetchone()
            if previous and tuple(previous) != ("forum", row[3], row[6]):
                raise ValueError("论坛编号与本地会话冲突，已取消本次写入")
            db.execute("INSERT OR REPLACE INTO community_entries VALUES (?,?,?,?,?,?,?,?,?,?,?)", row)
        else:
            raise ValueError("不支持的记录类型")
    if db.execute("""SELECT 1 FROM community_entries t WHERE room='forum' AND parent<>0
                     AND NOT EXISTS(SELECT 1 FROM community_entries p WHERE p.seq=t.parent
                     AND p.room='forum' AND p.parent=0) LIMIT 1""").fetchone():
        raise ValueError("论坛主题不完整")


def resolve(db, history, review, use_remote):
    key, original, other, remote = review
    if key.startswith("forum/") or history.get(key) != original or digest(rows(db).get(key)) != original[0]:
        raise ValueError("本机版本已变化，请重新同步")
    if use_remote:
        apply_rows(db, {key:other}, [key], {key:remote})
    chosen = remote[0] if use_remote else original[0]
    parents = list(dict.fromkeys([original[1], remote[1], *original[2:], *remote[2:]]))[:31]
    return {**history, key:[chosen,digest([chosen, parents]),*parents]}


def compare(key, left, right):
    a, b = json.loads(left[2]), json.loads(right[2])
    changes = []
    for field in sorted(set(a)|set(b)):
        if a.get(field) != b.get(field):
            changes.append(field + "\n本机  " + str(a.get(field, "—"))[:250] +
                           "\n对方  " + str(b.get(field, "—"))[:250])
    return key + "\n\n" + "\n\n".join(changes)[:6000]


def exchange(sock, server, key, db, saved, policy, commit, reviews=None):
    """Caller serializes local writers, supplies durable commit and rolls back on failure."""
    channel = Channel(sock, key, server)
    data = rows(db)
    index = versions(data, saved)
    hello = {"version": 1, "policy": digest(policy), "index": index, "review": reviews is not None}
    if server:
        other = channel.receive()
        channel.send(hello)
    else:
        channel.send(hello)
        other = channel.receive()
    if other["version"] != 1 or other["policy"] != hello["policy"]:
        raise ValueError("权限或协议版本不同，请重新导入")
    remote = other["index"]
    push, pull, conflicts = plan(index, remote)
    reviewable = [k for k in conflicts if not k.startswith("forum/")][:8]
    if reviews is None or not other.get("review"):
        reviewable = []
    outgoing = {k: data[k] for k in push}
    if server:
        outgoing.update({k:data[k] for k in reviewable})
    for k in index.keys() & remote.keys():
        a,b = index[k],remote[k]
        if a[0] == b[0] and a[1] != b[1]:
            if a[1] in b[2:]:
                index[k] = b
            elif b[1] not in a[2:]:
                parents = sorted([a[1], b[1]])
                index[k] = [a[0],digest([a[0], parents]),*parents,*sorted(set(a[2:]+b[2:]))[:29]]
    if server:
        incoming = channel.receive()
        channel.send(outgoing)
    else:
        channel.send(outgoing)
        incoming = channel.receive()
    pending = []
    if not server:
        for k in reviewable:
            row = incoming.pop(k)
            if digest(row) != remote[k][0]:
                raise ValueError("比对记录已变化")
            pending.append((k,index[k],row,remote[k]))
    apply_rows(db, incoming, pull, remote)
    for k in pull:
        index[k] = remote[k]
    # Both sides have validated the batch before either side commits.
    channel.send("ready")
    if channel.receive() != "ready":
        raise ValueError("对端未就绪")
    commit(index)
    channel.send("saved")
    if channel.receive() != "saved":
        raise ConnectionError("对端未确认，请重试")
    if reviews is not None:
        reviews[:] = pending
    details = []
    for k in conflicts[:8]:
        kind, ident = k.split("/", 1)
        row = data[k]
        obj = {} if kind == "forum" else json.loads(row[2])
        name = row[4] if kind == "forum" else obj.get("name") or obj.get("official_name") or obj.get("title")
        details.append(LABELS[kind] + " · " + str(name or ident)[:38] + " / " + ident[:12])
    from collections import Counter
    sent, received = (Counter(k.split("/", 1)[0] for k in batch) for batch in (push, pull))
    groups = [f"{LABELS[k]}   ↑ {sent[k]}   ↓ {received[k]}" for k in sorted(sent.keys() | received.keys())]
    return {**({"groups": groups} if groups else {}), "sent": len(push), "received": len(pull), "conflicts": len(conflicts), "items": details, **({"review":[compare(k,data[k],r) for k,_,r,_ in pending]} if pending else {})}


def listen(address):
    listener = socket.socket()
    try:
        listener.bind((lan(address), PORT))
        listener.listen(1)
        listener.settimeout(90)
        return listener
    except Exception:
        listener.close()
        raise


def connect(address):
    return socket.create_connection((lan(address), PORT), timeout=8)


def desktop(root, address, password, receive=True, code="", ready=None, cancelled=None):
    import local_launcher as launcher
    import sqlite3
    from contextlib import closing
    from phone_transfer import seal, snapshot
    with launcher.instance_lock(root):
        manifest, _ = launcher.preflight(root)
        if not manifest.get("database_expected"):
            raise ValueError("主机尚未初始化")
        host = manifest["home_id"]
        config = root / "config/access_control.json"
        policy = json.loads(config.read_text(encoding="utf-8")).get("role_required", {}) if config.exists() else {}
        key = secret(password, host)
        import peer_discovery
        from trusted_devices import Devices
        devices = Devices(root, host, key)
        discovery_key = key
        if address == "auto" and not receive:
            peers = peer_discovery.find(discovery_key)
            if not peers:
                raise ValueError("未发现同库接收端，请检查接收窗口或改用手动地址")
            for number, ip in enumerate(peers, 1):
                print(number, ip)
            selected = input("输入设备序号确认同步，回车取消  ").strip()
            if not selected.isdigit() or not 1 <= int(selected) <= len(peers):
                raise ValueError("已取消")
            address = peers[int(selected)-1]
        if receive:
            with listen(address) as listener, peer_discovery.advertise(discovery_key, address):
                print(f"等待同库设备连接 {address}，90 秒后关闭", flush=True)
                if ready:
                    ready()
                listener.settimeout(0.4)
                end = time.monotonic() + 90
                while time.monotonic() < end:
                    if cancelled and cancelled.is_set():
                        raise ValueError("已停止接收")
                    try:
                        sock, _ = listener.accept()
                        break
                    except socket.timeout:
                        continue
                else:
                    raise TimeoutError("等待超时")
        else:
            sock = connect(address)
        with sock, closing(sqlite3.connect(root / "data/winner_club.db")) as db:
            session, peer = devices.handshake(sock, receive, key, code)
            if code:
                return {"paired": peer}
            db.execute("BEGIN IMMEDIATE")
            db.execute("CREATE TABLE IF NOT EXISTS winner_wire(id INTEGER PRIMARY KEY, state TEXT NOT NULL)")
            old = db.execute("SELECT state FROM winner_wire WHERE id=1").fetchone()
            saved = json.loads(old[0]) if old else {}
            before = snapshot(db)
            def commit(index):
                if snapshot(db) != before:
                    path = root / "backups" / ("wire-" + str(time.time_ns()) + ".winnerphone")
                    with path.open("xb") as stream:
                        stream.write(seal(dict(host=host, base=digest(before), policy=policy,
                                               tables=before, wire=saved), password))
                        stream.flush()
                        os.fsync(stream.fileno())
                    print("同步前加密副本", path)
                db.execute("INSERT OR REPLACE INTO winner_wire VALUES(1,?)", (encode(index).decode(),))
                db.commit()
            return exchange(sock, receive, session, db, saved, policy, commit, [])
