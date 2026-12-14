"""Privacy-preserving aggregate counts for the public club website."""

import hashlib
import re
import sqlite3
from pathlib import Path


VISITOR_ID = re.compile(r"^[0-9a-fA-F-]{36}$")


class SiteStats:
    def __init__(self, data_dir):
        self.db_path = Path(data_dir) / "site_stats.sqlite3"
        self.db_path.parent.mkdir(parents=True, exist_ok=True)
        with self._connect() as db:
            db.execute("CREATE TABLE IF NOT EXISTS totals (key TEXT PRIMARY KEY, value INTEGER NOT NULL)")
            db.execute("INSERT OR IGNORE INTO totals(key, value) VALUES ('page_views', 0)")
            db.execute("CREATE TABLE IF NOT EXISTS visitors (visitor_hash TEXT PRIMARY KEY)")

    def _connect(self):
        return sqlite3.connect(self.db_path, timeout=5)

    def record_view(self, visitor_id):
        if not isinstance(visitor_id, str) or not VISITOR_ID.fullmatch(visitor_id):
            raise ValueError("invalid visitor id")
        visitor_hash = hashlib.sha256(visitor_id.lower().encode("ascii")).hexdigest()
        with self._connect() as db:
            db.execute("UPDATE totals SET value = value + 1 WHERE key = 'page_views'")
            db.execute("INSERT OR IGNORE INTO visitors(visitor_hash) VALUES (?)", (visitor_hash,))
            page_views = db.execute("SELECT value FROM totals WHERE key = 'page_views'").fetchone()[0]
            visitors = db.execute("SELECT COUNT(*) FROM visitors").fetchone()[0]
        return {"page_views": page_views, "visitors": visitors}


def get_site_stats():
    import os

    data_dir = os.environ.get("WINNER_AGENT_DATA_DIR", str(Path.cwd() / "data"))
    return SiteStats(data_dir)
