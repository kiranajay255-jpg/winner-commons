"""Synthetic peers exercising the actual mobile engine and wire codec."""
import importlib.util
import json
import sqlite3
import sys
import time
import unittest
from pathlib import Path
from types import SimpleNamespace

root = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(root / "winner_agent_mvp"))
import phone_transfer
import wire_sync


class Peer:
    def __init__(self):
        spec = importlib.util.spec_from_file_location("phone_engine", root/"winner_android/scripts/phone_engine.py")
        e = self.e = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(e)
        e.host, e.wire_key, e.history, e.policy = "sample", bytes(range(32)), {}, {}
        e.wire, e.transfer = wire_sync, phone_transfer
        user = SimpleNamespace(username="test", role="社长", password_hash="test")
        e.server = SimpleNamespace(auth_manager=SimpleNamespace(
            users={"test":user}, sessions={"ok":{"expire_at":time.time()+900}}, session_timeout=3600,
            verify_token=lambda token:user if token=="ok" else None,
            get_user_by_token=lambda token:dict(username=user.username)))
        e.db = sqlite3.connect(":memory:", isolation_level=None)
        e.db.executescript("""
            CREATE TABLE records(object_type,id,payload,last_updated,status,PRIMARY KEY(object_type,id));
            CREATE TABLE community_entries(seq,room,parent);
        """)
        e.export_data = lambda:json.dumps(e.execution)

    def store(self, doc):
        self.saved = doc

    def call(self, op, arg=""):
        return json.loads(self.e.cloud44("ok",op,"sample",arg,self))

    def change(self, text):
        self.e.db.execute("INSERT OR REPLACE INTO records VALUES('task','1',?,'','')",
                          (json.dumps(dict(id="1",title=text)),))

    def title(self):
        return json.loads(wire_sync.rows(self.e.db)["task/1"][2])["title"]


class Collaboration(unittest.TestCase):
    def test_session(self):
        e = Peer().e
        receipt = e.remember44("ok")
        session = json.loads(e.resume44(receipt))
        self.assertNotEqual(session["token"], "ok")
        self.assertEqual(e.server.auth_manager.sessions[session["token"]]["expire_at"],
                         e.server.auth_manager.sessions["ok"]["expire_at"])
        invalid=json.loads(receipt)
        invalid[-1]=0
        self.assertFalse(e.resume44(json.dumps(invalid)))
        e.server.auth_manager.users["test"].role = "成员"
        self.assertFalse(e.resume44(receipt))
        with self.assertRaises(PermissionError):
            e.cloud44("ok","state","sample")

    def test_conflict_and_retry(self):
        for remote in [True,False]:
            a,b=Peer(),Peer()
            a.change("first")
            packet=a.call("push")["packet"]
            for p in [b,a]:
                p.call("merge",packet)
                self.assertEqual(p.title(),"first")
                self.assertNotIn("packet",p.call("push"))
            with self.assertRaises(ValueError):
                b.call("merge",packet)
            a.change("left")
            b.change("right")
            packet=a.call("push")["packet"]
            a.call("merge",packet)
            b.call("merge",packet)
            self.assertEqual(b.title(),"right")
            self.assertNotIn("packet",b.call("push"))
            b.e.execution=json.loads(b.saved)
            item=b.call("review")["items"][0]
            decision=json.dumps([item[0],item[2],item[3],remote])
            b.call("choose",decision)
            self.assertEqual(len(b.call("review")["audit"]),2)
            packet=b.call("push")["packet"]
            for p in [b,a]:
                p.call("merge",packet)
                self.assertEqual(p.title(),"left" if remote else "right")
                self.assertNotIn("packet",p.call("push"))

    def test_rollback(self):
        a,b=Peer(),Peer()
        a.change("pending")
        packet=a.call("push")["packet"]
        b.e.policy={"other":"policy"}
        with self.assertRaises(ValueError):
            b.call("merge",packet)
        b.e.policy={}
        def fail(_):
            raise IOError()
        b.store=fail
        with self.assertRaises(IOError):
            b.call("merge",packet)
        self.assertEqual(b.call("state")["seq"],0)
        self.assertFalse(wire_sync.rows(b.e.db))


if __name__ == "__main__":
    unittest.main()
