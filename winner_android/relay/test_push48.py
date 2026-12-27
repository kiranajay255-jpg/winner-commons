import json
import secrets
import sqlite3
import tempfile
import unittest
from contextlib import closing
from pathlib import Path
from unittest.mock import patch
from winner_android.relay import collab46
from winner_android.relay.push48 import Push, AESGCM, ec, destination


class NotificationTests(unittest.TestCase):
    def setUp(self):
        t=tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.store=Path(t.name)/"web.db"
        self.service=Push(self.store,ec.generate_private_key(ec.SECP256R1()),AESGCM(secrets.token_bytes(32)),"https://example.org")
        self.owner="a"*64
        self.url="https://fcm.googleapis.com/fcm/send/"+secrets.token_hex(32)

    def test_scope_and_retry(self):
        p=self.service
        p.change(self.owner,"subscribe",self.url)
        self.assertNotIn(self.url.encode(),self.store.read_bytes())
        with self.assertRaises(ValueError):
            p.change("b"*64,"subscribe",self.url)
        p.change("b"*64,"unsubscribe",self.url)
        with patch.object(p,"send",return_value=503) as send:
            self.assertTrue(p.tick())
            send.assert_called_once_with(self.url)
            self.assertFalse(p.tick())
        with closing(sqlite3.connect(self.store)) as db,db:
            db.execute("UPDATE subs SET due=0")
        with patch.object(p,"send",return_value=410):
            p.tick()
        p.change(self.owner,"signal")
        self.assertFalse(p.tick())

    def test_empty_payload(self):
        with patch("http.client.HTTPSConnection") as http:
            self.service.send(self.url)
            args=http.return_value.request.call_args.args
            self.assertEqual(args[2],b"")
            self.assertTrue(args[3]["Authorization"].startswith("vapid t="))
            self.assertNotIn(self.owner,str(args))

    def test_opt_out_and_expiry(self):
        p=self.service
        for mode in ("expired","unsubscribe"):
            p.change(self.owner,"subscribe",self.url)
            if mode=="expired":
                with closing(sqlite3.connect(self.store)) as db,db:
                    db.execute("UPDATE subs SET expires=0")
            else:
                p.change(self.owner,"unsubscribe",self.url)
            self.assertFalse(p.tick())

    def test_provider_filter(self):
        for bad in ("http://example.org/","https://example.org/a","https://localhost/sub","https://fcm.googleapis.com.attacker.invalid/fcm/send/x"):
            with self.assertRaises(ValueError):
                destination(bad)

    def test_one_signal_for_retries(self):
        def identity(path,auth):
            return (200,dict(success=True,user=dict(username="test"))) if auth else (401,{})
        desk=collab46.Desk(self.store.parent/"q.db",secrets.token_bytes(32),identity)
        with patch.object(collab46,"push_bridge",return_value={"ok":True}) as bridge:
            job=dict(op="note",text="test",id=secrets.token_hex(16))
            self.assertEqual(desk.request("",dict(op="pushKey"))[0],401)
            for _ in range(2):
                self.assertEqual(desk.request("x",job)[1]["status"],"done")
            self.assertEqual(bridge.call_count,1)
            self.assertEqual(bridge.call_args.args[1],"signal")
