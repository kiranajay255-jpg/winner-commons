"""Public activity proposal storage with bounded requests and private IP rate keys."""

from collections import deque
from contextlib import contextmanager
import hashlib
import hmac
import ipaddress
import os
from pathlib import Path
import re
import secrets
import sqlite3
import threading
import time
import uuid


TOPICS = {
    "项目路演与答辩训练",
    "AI 工具实战工作坊",
    "跨校双创交流",
    "企业参访与创业对谈",
    "其他创新创业主题",
}
STATUSES = {"pending", "reviewed", "archived"}
MAX_BODY_BYTES = 4096


class ProposalError(ValueError):
    def __init__(self, message, status=400):
        super().__init__(message)
        self.status = status


class ProposalStore:
    def __init__(self, data_dir):
        self.data_dir = Path(data_dir)
        self.data_dir.mkdir(parents=True, exist_ok=True)
        self.db_path = self.data_dir / "public_activity_proposals.sqlite3"
        self._salt = self._load_salt()
        self._lock = threading.Lock()
        self._recent_global = deque()
        self._recent_ip = {}
        self._init_db()

    def _load_salt(self):
        path = self.data_dir / "proposal-ip-salt"
        try:
            fd = os.open(path, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        except FileExistsError:
            pass
        else:
            with os.fdopen(fd, "wb") as stream:
                stream.write(secrets.token_bytes(32))
        value = path.read_bytes()
        if len(value) != 32:
            raise RuntimeError("Invalid proposal IP salt")
        return value

    def _connect(self):
        connection = sqlite3.connect(self.db_path, timeout=3)
        connection.row_factory = sqlite3.Row
        return connection

    @contextmanager
    def _db(self):
        db = self._connect()
        try:
            yield db
            db.commit()
        except Exception:
            db.rollback()
            raise
        finally:
            db.close()

    def _init_db(self):
        with self._db() as db:
            db.execute("PRAGMA journal_mode=WAL")
            db.execute("""
                CREATE TABLE IF NOT EXISTS proposals (
                    id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    topic TEXT NOT NULL,
                    detail TEXT NOT NULL,
                    email TEXT NOT NULL,
                    status TEXT NOT NULL DEFAULT 'pending',
                    created_at INTEGER NOT NULL
                )
            """)
            db.execute("""
                CREATE TABLE IF NOT EXISTS rate_events (
                    ip_key TEXT NOT NULL,
                    created_at INTEGER NOT NULL
                )
            """)
            db.execute("CREATE INDEX IF NOT EXISTS rate_events_ip_time ON rate_events(ip_key, created_at)")
            db.execute("CREATE INDEX IF NOT EXISTS proposals_time ON proposals(created_at)")

    @staticmethod
    def client_ip(peer, forwarded=""):
        try:
            peer_address = ipaddress.ip_address(peer)
        except ValueError:
            raise ProposalError("无法识别请求来源", 400)
        if peer_address.is_loopback and forwarded:
            raw = forwarded.split(",", 1)[0].strip()
            try:
                return str(ipaddress.ip_address(raw))
            except ValueError:
                raise ProposalError("无法识别请求来源", 400)
        return str(peer_address)

    def _ip_key(self, ip):
        normalized = str(ipaddress.ip_address(ip))
        return hmac.new(self._salt, normalized.encode("ascii"), hashlib.sha256).hexdigest()

    def _limit_attempts(self, ip_key, now):
        with self._lock:
            while self._recent_global and self._recent_global[0] <= now - 60:
                self._recent_global.popleft()
            recent = self._recent_ip.setdefault(ip_key, deque())
            while recent and recent[0] <= now - 60:
                recent.popleft()
            if len(self._recent_global) >= 120 or len(recent) >= 10:
                raise ProposalError("提交过于频繁，请稍后再试", 429)
            self._recent_global.append(now)
            recent.append(now)
            if len(self._recent_ip) > 2000:
                self._recent_ip = {key: values for key, values in self._recent_ip.items() if values and values[-1] > now - 60}

    @staticmethod
    def _validate(data):
        if not isinstance(data, dict):
            raise ProposalError("请求格式有误")
        fields = {name: data.get(name, "") for name in ("title", "topic", "detail", "email")}
        if not all(isinstance(value, str) for value in fields.values()):
            raise ProposalError("字段格式有误")
        title, topic, detail, email = (fields[name].strip() for name in ("title", "topic", "detail", "email"))
        if not 4 <= len(title) <= 80 or any(ord(char) < 32 for char in title):
            raise ProposalError("活动标题应为 4 到 80 字")
        if topic not in TOPICS:
            raise ProposalError("请选择有效的活动方向")
        if not 30 <= len(detail) <= 1200 or any(ord(char) < 32 and char not in "\r\n\t" for char in detail):
            raise ProposalError("活动描述应为 30 到 1200 字")
        if len(email) > 120 or not re.fullmatch(r"[^\s@]+@[^\s@]+\.[^\s@]+", email):
            raise ProposalError("请填写有效的联系邮箱")
        return title, topic, detail, email

    def submit(self, data, ip, now=None):
        now = int(time.time() if now is None else now)
        ip_key = self._ip_key(ip)
        self._limit_attempts(ip_key, now)
        title, topic, detail, email = self._validate(data)
        proposal_id = uuid.uuid4().hex[:12]
        with self._db() as db:
            db.execute("BEGIN IMMEDIATE")
            db.execute("DELETE FROM rate_events WHERE created_at < ?", (now - 86400,))
            minute = db.execute(
                "SELECT COUNT(*) FROM rate_events WHERE ip_key = ? AND created_at > ?",
                (ip_key, now - 60),
            ).fetchone()[0]
            day = db.execute(
                "SELECT COUNT(*) FROM rate_events WHERE ip_key = ? AND created_at > ?",
                (ip_key, now - 86400),
            ).fetchone()[0]
            global_minute = db.execute(
                "SELECT COUNT(*) FROM rate_events WHERE created_at > ?", (now - 60,)
            ).fetchone()[0]
            if minute >= 1 or day >= 5 or global_minute >= 60:
                raise ProposalError("提交过于频繁，请稍后再试", 429)
            db.execute(
                "INSERT INTO proposals(id,title,topic,detail,email,status,created_at) VALUES(?,?,?,?,?,?,?)",
                (proposal_id, title, topic, detail, email, "pending", now),
            )
            db.execute("INSERT INTO rate_events(ip_key,created_at) VALUES(?,?)", (ip_key, now))
        return proposal_id

    def list_proposals(self, limit=100):
        limit = max(1, min(int(limit), 100))
        with self._db() as db:
            rows = db.execute(
                "SELECT id,title,topic,detail,email,status,created_at FROM proposals ORDER BY created_at DESC LIMIT ?",
                (limit,),
            ).fetchall()
        return [dict(row) for row in rows]

    def update_status(self, proposal_id, status):
        if not re.fullmatch(r"[a-f0-9]{12}", str(proposal_id)) or status not in STATUSES:
            raise ProposalError("提案编号或状态无效")
        with self._db() as db:
            result = db.execute(
                "UPDATE proposals SET status = ? WHERE id = ?", (status, proposal_id)
            )
        if result.rowcount == 0:
            raise ProposalError("找不到该提案", 404)
