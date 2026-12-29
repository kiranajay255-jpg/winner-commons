import base64
import hashlib
import json
import secrets
import tempfile
import threading
import time
import unittest
from pathlib import Path
from winner_android.relay.collab46 import Desk, BLOCK


class QueueTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path=Path(self.tmp.name)/"queue.db"
        self.key=secrets.token_bytes(32)
        self.desk=Desk(self.path,self.key,self.backend)
        self.writes=[]
        self.item={"id":"1","name":"first"}
        self.action=dict(id=secrets.token_hex(16),op="update",module="tasks",target="1",
                         fields={"name":"second"},base={"name":"first"})

    def backend(self,path,auth,body=None,kind=None,request_id=None):
        if auth=="expired":
            return 401,{}
        if path=="auth/me":
            return 200,dict(success=True,user=dict(username=auth))
        if not body:
            return 200,dict(data=[self.item])
        if auth=="denied":
            return 403,{}
        self.writes.append((path,body))
        if auth=="lost":
            raise TimeoutError()
        if path=="task/update":
            self.item.update(json.loads(body))
        return 200,dict(success=True)

    def status(self,obj,user="a"):
        return self.desk.request(user,obj)[1]["status"]

    def test_device_presence(self):
        body=dict(op="presence",device="a"*32,platform="Android",mode="live",network="wifi",pending=1,synced=True)
        req=self.desk.request
        self.assertEqual(req("expired",body)[0],401)
        self.assertEqual(req("a",dict(body,pending=True))[0],400)
        first=req("a",body)[1]["devices"][0]
        self.assertGreater(first["synced"],0)
        self.assertEqual(req("a",dict(body,synced=False))[1]["devices"][0]["synced"],first["synced"])
        self.assertEqual(len(req("a",dict(body,device="b"*32))[1]["devices"]),2)
        self.assertEqual(req("a",dict(body,op="forgetDevice"))[1]["devices"][0]["id"],"b"*32)

    def test_offline_task_replay_and_second_device(self):
        self.item["risks"]="changed remotely"
        self.assertEqual(self.status(self.action),"done")
        self.desk=Desk(self.path,self.key,self.backend)
        self.assertEqual(self.status(self.action),"done")
        self.assertEqual(len(self.writes),1)
        self.assertEqual(self.item["risks"],"changed remotely")
        self.assertEqual(self.item["name"],"second")
        stale=dict(self.action,id=secrets.token_hex(16),fields={"name":"third"})
        self.assertEqual(self.status(stale),"conflict")
        self.assertEqual(len(self.writes),1)

    def test_retry_after_restart(self):
        self.assertEqual(self.status(self.action),"done")
        self.desk=Desk(self.path,self.key,self.backend)
        self.assertEqual(self.status(self.action),"done")
        self.assertEqual(self.status(dict(self.action,fields={"name":"third"})),"conflict")
        self.assertEqual(len(self.writes),1)

    def test_conflicts_and_permissions(self):
        self.assertEqual(self.desk.request("expired",self.action)[0],401)
        self.assertEqual(self.status(self.action,"denied"),"denied")
        self.assertEqual(self.status(dict(self.action,fields={"token":"x"})),"invalid")
        self.item["name"]="changed"
        self.assertEqual(self.status(self.action),"conflict")
        self.assertFalse(self.writes)

    def test_disjoint_lines_and_precondition(self):
        self.item["risks"]="A\nremote"
        job=dict(self.action,fields={"risks":"local\nB"},base={"risks":"A\nB"})
        self.assertEqual(self.status(job),"done")
        body=json.loads(self.writes[0][1])
        self.assertEqual(body["risks"],"local\nremote")
        self.assertEqual(body["_base47"],{"risks":"A\nremote"})

    def test_ambiguous_and_convergent(self):
        self.item["name"]="second"
        self.assertEqual(self.status(self.action),"done")
        self.item["risks"]="new\nB"
        self.assertEqual(self.status(dict(self.action,id=secrets.token_hex(16),fields={"risks":"other\nB"},base={"risks":"A\nB"})),"conflict")
        self.assertFalse(self.writes)

    def test_more_editors(self):
        for module,key,route in [("tickets","description","ticket/update"),("cooperations","goal","cooperation/update"),
                                 ("mentors","profile","mentor/update"),("notifications","title","notification/update"),
                                 ("knowledge/assets","content","knowledge/revise")]:
            action=dict(self.action,id=secrets.token_hex(16),module=module,fields={key:"text"},base={key:""})
            self.assertEqual(self.status(action),"done")
            self.assertEqual(self.writes[-1][0],route)

    def test_lost_upstream_response(self):
        for _ in range(2):
            self.assertEqual(self.status(self.action,"lost"),"uncertain")
        self.assertEqual(len(self.writes),1)

    def test_account_stream(self):
        out=[]
        def wait():
            out.extend(self.desk.request("a",dict(op="watch",after=0,wait=True))[1]["events"])
        t=threading.Thread(target=wait)
        t.start()
        time.sleep(.05)
        note=dict(id=secrets.token_hex(16),op="note",text="sample-message")
        for _ in range(2):
            self.assertEqual(self.status(note),"done")
        t.join(2)
        self.assertEqual([x[1] for x in out],["sample-message"])
        self.assertFalse(self.desk.request("b",dict(op="watch",after=-1))[1]["events"])
        self.assertNotIn(b"sample-message",self.path.read_bytes())

    def test_chunk_resume(self):
        first=secrets.token_bytes(BLOCK)
        tail=b"end"
        upload=dict(op="finish",file=hashlib.sha256(first+tail).hexdigest(),id=secrets.token_hex(16),name="test.pdf",count=2)
        def part(n,data):
            return dict(upload,op="part",index=n,data=base64.b64encode(data).decode(),digest=hashlib.sha256(data).hexdigest())
        self.assertEqual(self.status(part(0,first)),"stored")
        self.assertNotIn(first[:100],self.path.read_bytes())
        self.desk=Desk(self.path,self.key,self.backend)
        self.assertEqual(self.status(upload),"missing")
        self.assertEqual(self.status(part(1,tail),"b"),"stored")
        self.assertEqual(self.status(upload),"missing")
        self.assertEqual(self.status(dict(part(1,tail),digest="wrong")),"invalid")
        self.assertEqual(self.status(part(1,tail)),"stored")
        for _ in range(2):
            self.assertEqual(self.status(upload),"done")
        self.assertEqual(len(self.writes),1)
        self.assertIn(first+tail,self.writes[0][1])
