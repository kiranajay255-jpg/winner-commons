"""SQLite 主存储层，兼容原有 Storage API。

首次启动时将旧 JSON 数据迁移到 SQLite；JSON 仅作为导入/导出格式。
"""
import json
import os
import sqlite3
import threading
from contextlib import closing
from datetime import datetime
from typing import List, Optional, Dict, Any

from .models import Project, Task, Member, Competition, Decision, Content, Cooperation, Asset, Ticket, BaseObject

DATA_DIR = os.environ.get("WINNER_AGENT_DATA_DIR", os.path.join(os.getcwd(), "data"))
DB_FILENAME = "winner_club.db"
OBJECT_FILES = {
    "project": "projects.json", "task": "tasks.json", "member": "members.json",
    "competition": "competitions.json", "decision": "decisions.json", "content": "contents.json",
    "cooperation": "cooperations.json", "asset": "assets.json", "ticket": "tickets.json",
    "gate": "gate_requests.json",
    # V1.5.1 可配置治理对象
    "badge_definition": "badge_definitions.json",
    "badge_award": "badge_awards.json",
    "activity_event": "activity_events.json",
    "activity_status": "activity_status.json",
    "task_claim": "task_claims.json",
    "work_log": "work_logs.json",
    "project_closure": "project_closures.json",
    "knowledge_asset": "knowledge_assets.json",
    "knowledge_chunk": "knowledge_chunks.json",
    "knowledge_feedback": "knowledge_feedback.json",
    "api_key_record": "api_key_records.json",
    "mall_product": "mall_products.json",
    "mall_order": "mall_orders.json",
    "mall_review": "mall_reviews.json",
    "mall_ledger": "mall_ledgers.json",
    "business_customer": "business_customers.json",
    "business_project": "business_projects.json",
    "business_delivery": "business_deliveries.json",
    "business_finance_contract": "business_finance_contracts.json",
    "business_idempotency": "business_idempotency.json",
    "mentor": "mentors.json",
    "club_notification": "club_notifications.json",
    "release_note": "release_notes.json",
    "release_read": "release_reads.json",
    "governance_rule": "governance_rules.json",
    "rule_acknowledgement": "rule_acknowledgements.json",
    "point_request": "point_requests.json",
    "point_vote": "point_votes.json",
    "governance_audit": "governance_audit.json",
    "governance_operation": "governance_operations.json",
    "mall_budget": "mall_budgets.json",
    "product_change": "product_changes.json",
    "record_export": "record_exports.json",
    "learning_resource": "learning_resources.json",
    "resource_favorite": "resource_favorites.json",
    "resource_feedback": "resource_feedback.json",
    "skill_version": "skill_versions.json",
    "assistant_run": "assistant_runs.json",
    "member_restriction": "member_restrictions.json",
}
OBJECT_CLASSES = {
    "project": Project, "task": Task, "member": Member, "competition": Competition,
    "decision": Decision, "content": Content, "cooperation": Cooperation, "asset": Asset, "ticket": Ticket,
}


class Storage:
    """线程安全 SQLite 存储；每个操作使用独立连接和事务。"""

    def __init__(self, data_dir: str = None):
        self.data_dir = data_dir or DATA_DIR
        os.makedirs(self.data_dir, exist_ok=True)
        self.db_path = os.path.join(self.data_dir, DB_FILENAME)
        self._lock = threading.RLock()
        self._init_db()
        self._migrate_json_once()

    def _connect(self):
        conn = sqlite3.connect(self.db_path, timeout=30, isolation_level=None)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("PRAGMA foreign_keys=ON")
        return conn

    def _init_db(self):
        with closing(self._connect()) as conn:
            conn.execute("""CREATE TABLE IF NOT EXISTS records (
                object_type TEXT NOT NULL, id TEXT NOT NULL, payload TEXT NOT NULL,
                last_updated TEXT NOT NULL, status TEXT NOT NULL DEFAULT '',
                PRIMARY KEY (object_type, id))""")
            conn.execute("CREATE INDEX IF NOT EXISTS idx_records_type ON records(object_type)")
            conn.execute("CREATE TABLE IF NOT EXISTS metadata (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
            conn.execute("CREATE TABLE IF NOT EXISTS blobs (name TEXT PRIMARY KEY, payload TEXT NOT NULL, updated_at TEXT NOT NULL)")

    def _migrate_json_once(self):
        with self._lock, closing(self._connect()) as conn:
            if conn.execute("SELECT 1 FROM metadata WHERE key='json_migrated'").fetchone():
                return
            for object_type, filename in OBJECT_FILES.items():
                filepath = os.path.join(self.data_dir, filename)
                if not os.path.exists(filepath):
                    continue
                try:
                    with open(filepath, "r", encoding="utf-8") as f:
                        rows = json.load(f)
                    if isinstance(rows, dict):
                        rows = list(rows.values())
                    for row in rows if isinstance(rows, list) else []:
                        if not isinstance(row, dict) or not row.get("id"):
                            continue
                        updated = row.get("last_updated", datetime.now().strftime("%Y-%m-%d %H:%M"))
                        conn.execute("INSERT OR IGNORE INTO records VALUES (?,?,?,?,?)", (
                            object_type, row["id"], json.dumps(row, ensure_ascii=False, sort_keys=True),
                            updated, row.get("status", "")))
                except (OSError, json.JSONDecodeError):
                    continue
            conn.execute("INSERT OR REPLACE INTO metadata VALUES ('json_migrated', ?)", (datetime.now().isoformat(),))

    @staticmethod
    def _row_to_dict(row):
        return json.loads(row["payload"])

    def _validate_type(self, object_type):
        if object_type not in OBJECT_FILES:
            raise ValueError(f"未知对象类型: {object_type}，支持: {list(OBJECT_FILES.keys())}")

    def add(self, obj: BaseObject) -> str:
        object_type = self._get_type_from_class(type(obj))
        obj.last_updated = datetime.now().strftime("%Y-%m-%d %H:%M")
        return self.add_record(object_type, obj.to_dict())

    def add_record(self, object_type: str, record: Dict[str, Any]) -> str:
        self._validate_type(object_type)
        record = dict(record)
        record.setdefault("id", os.urandom(8).hex())
        record["last_updated"] = datetime.now().strftime("%Y-%m-%d %H:%M")
        payload = json.dumps(record, ensure_ascii=False, sort_keys=True)
        with self._lock, closing(self._connect()) as conn:
            conn.execute("INSERT INTO records VALUES (?,?,?,?,?)", (
                object_type, record["id"], payload, record["last_updated"], record.get("status", "")))
        return record["id"]

    def get(self, object_type: str, obj_id: str, include_deleted: bool = False) -> Optional[Dict]:
        self._validate_type(object_type)
        with closing(self._connect()) as conn:
            sql = "SELECT payload FROM records WHERE object_type=? AND id=?"
            params = [object_type, obj_id]
            if not include_deleted:
                sql += " AND status<>'已删除'"
            row = conn.execute(sql, params).fetchone()
        return self._row_to_dict(row) if row else None

    def get_all(self, object_type: str, include_deleted: bool = False) -> List[Dict]:
        self._validate_type(object_type)
        with closing(self._connect()) as conn:
            sql = "SELECT payload FROM records WHERE object_type=?"
            if not include_deleted:
                sql += " AND status<>'已删除'"
            rows = conn.execute(sql + " ORDER BY rowid", (object_type,)).fetchall()
        return [self._row_to_dict(row) for row in rows]

    def update(self, object_type: str, obj_id: str, updates: Dict) -> bool:
        self._validate_type(object_type)
        with self._lock, closing(self._connect()) as conn:
            row = conn.execute("SELECT payload FROM records WHERE object_type=? AND id=?", (object_type, obj_id)).fetchone()
            if not row:
                return False
            record = self._row_to_dict(row)
            record.update(updates)
            record["last_updated"] = datetime.now().strftime("%Y-%m-%d %H:%M")
            conn.execute("UPDATE records SET payload=?,last_updated=?,status=? WHERE object_type=? AND id=?", (
                json.dumps(record, ensure_ascii=False, sort_keys=True), record["last_updated"],
                record.get("status", ""), object_type, obj_id))
            return True

    def delete(self, object_type: str, obj_id: str) -> bool:
        return self.update(object_type, obj_id, {"status": "已删除"})

    def purge(self, object_type: str, obj_id: str) -> bool:
        """物理删除仅供已备份的测试数据清理/维护脚本使用。"""
        self._validate_type(object_type)
        with self._lock, closing(self._connect()) as conn:
            cursor = conn.execute("DELETE FROM records WHERE object_type=? AND id=?", (object_type, obj_id))
            return cursor.rowcount > 0

    def query(self, object_type: str, filters: Dict = None, sort_by: str = None, reverse: bool = False) -> List[Dict]:
        rows = self.get_all(object_type)
        for key, value in (filters or {}).items():
            rows = [r for r in rows if r.get(key) in value] if isinstance(value, list) else [r for r in rows if r.get(key) == value]
        if sort_by:
            rows.sort(key=lambda x: x.get(sort_by, ""), reverse=reverse)
        return rows

    def count(self, object_type: str, filters: Dict = None) -> int:
        return len(self.query(object_type, filters))

    def batch_add(self, objects: List[BaseObject]) -> List[str]:
        with self._lock, closing(self._connect()) as conn:
            ids = []
            for obj in objects:
                object_type = self._get_type_from_class(type(obj))
                obj.last_updated = datetime.now().strftime("%Y-%m-%d %H:%M")
                record = obj.to_dict()
                conn.execute("INSERT INTO records VALUES (?,?,?,?,?)", (
                    object_type, obj.id, json.dumps(record, ensure_ascii=False, sort_keys=True),
                    obj.last_updated, record.get("status", "")))
                ids.append(obj.id)
            return ids

    def _get_type_from_class(self, cls) -> str:
        for obj_type, obj_cls in OBJECT_CLASSES.items():
            if cls == obj_cls:
                return obj_type
        raise ValueError(f"未注册的对象类: {cls}")

    def get_stats(self) -> Dict[str, int]:
        with closing(self._connect()) as conn:
            rows = conn.execute("SELECT object_type,COUNT(*) AS n FROM records WHERE status<>'已删除' GROUP BY object_type").fetchall()
        result = {t: 0 for t in OBJECT_FILES}
        result.update({row["object_type"]: row["n"] for row in rows})
        return result

    def load_blob(self, name: str, default=None, legacy_path: str = None):
        with closing(self._connect()) as conn:
            row = conn.execute("SELECT payload FROM blobs WHERE name=?", (name,)).fetchone()
        if row:
            return json.loads(row["payload"])
        if legacy_path and os.path.exists(legacy_path):
            try:
                with open(legacy_path, "r", encoding="utf-8") as f:
                    value = json.load(f)
                self.save_blob(name, value)
                return value
            except (OSError, json.JSONDecodeError):
                pass
        return default

    def save_blob(self, name: str, value):
        payload = json.dumps(value, ensure_ascii=False, sort_keys=True)
        with self._lock, closing(self._connect()) as conn:
            conn.execute("INSERT OR REPLACE INTO blobs(name,payload,updated_at) VALUES(?,?,?)",
                         (name, payload, datetime.now().isoformat()))

    def export_all(self, output_dir: str) -> str:
        os.makedirs(output_dir, exist_ok=True)
        filepath = os.path.join(output_dir, f"winner_agent_backup_{datetime.now().strftime('%Y%m%d_%H%M%S')}.json")
        with open(filepath, "w", encoding="utf-8") as f:
            json.dump({t: self.get_all(t) for t in OBJECT_FILES}, f, ensure_ascii=False, indent=2)
        return filepath

    def import_all(self, filepath: str, overwrite: bool = False):
        with open(filepath, "r", encoding="utf-8") as f:
            all_data = json.load(f)
        with self._lock, closing(self._connect()) as conn:
            for object_type, rows in all_data.items():
                if object_type not in OBJECT_FILES or not isinstance(rows, list):
                    continue
                if overwrite:
                    conn.execute("DELETE FROM records WHERE object_type=?", (object_type,))
                for record in rows:
                    if not isinstance(record, dict) or not record.get("id"):
                        continue
                    record = dict(record)
                    record.setdefault("last_updated", datetime.now().strftime("%Y-%m-%d %H:%M"))
                    conn.execute("INSERT OR REPLACE INTO records VALUES (?,?,?,?,?)", (
                        object_type, record["id"], json.dumps(record, ensure_ascii=False, sort_keys=True),
                        record["last_updated"], record.get("status", "")))


storage = Storage()
