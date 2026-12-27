"""Authenticated mobile operations. The legacy API remains the authority for business writes."""
import base64
import hashlib
import http.client
import json
import os
import re
import secrets
import sqlite3
import threading
import time
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import quote
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

BLOCK = 512*1024
MAX = 48*1024*1024
FORMS = {
    "cooperations": ("cooperation","partner_name goal contact_person mutual_commitments next_step deadline output risks review"),
    "tasks": ("task","name leader collaborators deadline deliverable acceptance_criteria dependencies risks"),
    "projects": ("project","name goal sole_leader stage deliverables risks"),
    "competitions": ("competition","official_name organizer official_source internal_deadline materials eligibility"),
    "members": ("member","name department position"),
    "decisions": ("decision","topic decision facts_and_sources options"),
    "mentors": ("mentor","name title profile guidance"),
    "notifications": ("notification","title content"),
    "knowledge/assets": ("knowledge","title content"),
    "tickets": ("ticket","description assignee expected_delivery"),
}
EDIT = set(FORMS)


def reconcile(base, local, cloud, multiline):
    """Return a conservative merge, or None when an explicit choice is needed."""
    if local == cloud or cloud == base:
        return local
    if local == base:
        return cloud
    if not multiline or not all(isinstance(s,str) and len(s)<=6000 for s in (base,local,cloud)):
        return None
    before, mine, theirs = [s.split("\n") for s in (base,local,cloud)]
    if not len(before)==len(mine)==len(theirs):
        return None
    merged=[]
    for old,a,b in zip(before,mine,theirs):
        if a!=b and a!=old and b!=old:
            return None
        merged.append(b if a==old else a)
    text="\n".join(merged)
    return text if len(text)<=6000 else None


def encode(obj):
    return json.dumps(obj,sort_keys=True,ensure_ascii=False,separators=(",",":")).encode()


def api(path,auth,body=None,kind="application/json",request_id=""):
    conn=http.client.HTTPConnection("127.0.0.1",8080,timeout=30)
    try:
        conn.request("POST" if body is not None else "GET","/api/"+path,body,
                     {"Authorization":auth,"Content-Type":kind,"Idempotency-Key":request_id})
        r=conn.getresponse()
        raw=r.read(6291457)
        return r.status,json.loads(raw)
    finally:
        conn.close()


def push_bridge(user,op,url=""):
    credentials=os.environ.get("CREDENTIALS_DIRECTORY")
    if not credentials:
        return {}
    conn=http.client.HTTPConnection("127.0.0.1",19348,timeout=2)
    try:
        secret=(Path(credentials)/"bridge").read_text().strip()
        conn.request("POST","/",encode(dict(owner=user,op=op,url=url)),{"Authorization":secret})
        r=conn.getresponse()
        return json.loads(r.read(8192)) if r.status==200 else {}
    except (OSError,ValueError,http.client.HTTPException):
        return {}
    finally:
        conn.close()


class Desk:
    def __init__(self,path,key,backend=api):
        self.path,self.box,self.api=path,AESGCM(key),backend
        self.lock=threading.RLock()
        self.notify=threading.Condition()
        with closing(sqlite3.connect(path)) as db:
            db.executescript("""
            CREATE TABLE IF NOT EXISTS receipt(owner TEXT,rid TEXT,digest TEXT,result TEXT,PRIMARY KEY(owner,rid));
            CREATE TABLE IF NOT EXISTS message(seq INTEGER PRIMARY KEY AUTOINCREMENT,owner TEXT,rid TEXT,body BLOB,created INTEGER,UNIQUE(owner,rid));
            CREATE INDEX IF NOT EXISTS by_owner ON message(owner,seq);
            CREATE TABLE IF NOT EXISTS device49(owner TEXT,id TEXT,platform TEXT,mode TEXT,network TEXT,pending INT,seen INT,synced INT,PRIMARY KEY(owner,id));
            CREATE TABLE IF NOT EXISTS parts(owner TEXT,rid TEXT,idx INTEGER,meta TEXT,data BLOB,stamp INTEGER,PRIMARY KEY(owner,rid,idx));
            """)

    def identity(self,auth):
        code,r=self.api("auth/me",auth)
        if code not in (200,401,403):
            raise OSError()
        if code!=200 or not r.get("success"):
            return None
        return hashlib.sha256(encode([r["user"]["username"],r["user"].get("created_at","")])).hexdigest()

    def inbox(self,user,after):
        with closing(sqlite3.connect(self.path)) as db:
            if after<0:
                rows=db.execute("SELECT seq,body,created FROM message WHERE owner=? ORDER BY seq DESC LIMIT 40",(user,)).fetchall()[::-1]
            else:
                rows=db.execute("SELECT seq,body,created FROM message WHERE owner=? AND seq>? ORDER BY seq LIMIT 40",(user,after)).fetchall()
            return [[seq,self.box.decrypt(raw[:12],raw[12:],user.encode()).decode(),stamp] for seq,raw,stamp in rows]

    def devices(self, owner, obj):
        """No hardware identifiers. Retain only one recent observation per client."""
        now=int(time.time())
        with closing(sqlite3.connect(self.path)) as db,db:
            db.execute("DELETE FROM device49 WHERE seen<?",(now-604800,))
            op=obj["op"]
            if op!="devices":
                device=obj.get("device","")
                if not isinstance(device,str) or not re.fullmatch("[0-9a-f]{32}",device):
                    return 400,{}
                if op=="forgetDevice":
                    db.execute("DELETE FROM device49 WHERE owner=? AND id=?",(owner,device))
                else:
                    platform=obj.get("platform")
                    mode=obj.get("mode")
                    net=obj.get("network")
                    count=obj.get("pending")
                    if platform not in ("Android","Web","iOS Web","Mobile Web") or mode not in ("active","background","live","sync","away") or net not in ("wifi","mobile","online","ethernet") or type(count)!=int or not -1<=count<=120:
                        return 400,{}
                    synced=now if obj.get("synced") is True else 0
                    db.execute("""INSERT INTO device49 VALUES(?,?,?,?,?,?,?,?)
                        ON CONFLICT(owner,id) DO UPDATE SET platform=excluded.platform, mode=excluded.mode,
                        network=excluded.network, pending=excluded.pending, seen=excluded.seen,
                        synced=max(device49.synced,excluded.synced)""",(owner,device,platform,mode,net,count,now,synced))
                    db.execute("""DELETE FROM device49 WHERE owner=? AND id NOT IN
                        (SELECT id FROM device49 WHERE owner=? ORDER BY seen DESC,id LIMIT 20)""",(owner,owner))
            db.row_factory=sqlite3.Row
            rows=db.execute("SELECT id,platform,mode,network,pending,seen,synced FROM device49 WHERE owner=? ORDER BY seen DESC",(owner,))
            return 200,dict(now=now,devices=[dict(row) for row in rows])

    def request(self,auth,obj):
        user=self.identity(auth)
        if not user:
            return 401,{}
        op=obj.get("op")
        if op in ("presence","devices","forgetDevice"):
            return self.devices(user,obj)
        if op in ("subscribe","unsubscribe","pushKey"):
            data=push_bridge(user,op,obj.get("endpoint",""))
            return (200,data) if data else (503,{})
        if op=="watch":
            after=int(obj["after"])
            with self.notify:
                rows=self.inbox(user,after)
                if not rows and after>=0 and obj.get("wait") is True:
                    self.notify.wait(12)
                    if self.identity(auth)!=user:
                        return 401,{}
                    rows=self.inbox(user,after)
            return 200,dict(events=rows)
        rid=obj.get("id","")
        if not re.fullmatch("[0-9a-f]{32}",rid):
            return 400,{}
        with self.lock, closing(sqlite3.connect(self.path)) as db:
            before=db.execute("SELECT max(seq) FROM message WHERE owner=?",(user,)).fetchone()[0]
            result=self.perform(db,user,auth,rid,op,obj)
            changed=op!="part" and before!=db.execute("SELECT max(seq) FROM message WHERE owner=?",(user,)).fetchone()[0]
        with self.notify:
            self.notify.notify_all()
        if changed:
            push_bridge(user,"signal")
        return 200,dict(status=result)

    def event(self,db,user,rid,body):
        nonce=os.urandom(12)
        data=nonce+self.box.encrypt(nonce,body.encode(),user.encode())
        db.execute("INSERT OR IGNORE INTO message(owner,rid,body,created) VALUES(?,?,?,?)",(user,rid,data,int(time.time())))
        db.execute("DELETE FROM message WHERE owner=? AND seq NOT IN (SELECT seq FROM message WHERE owner=? ORDER BY seq DESC LIMIT 200)",(user,user))

    def perform(self,db,user,auth,rid,op,obj):
        if op=="part":
            return self.part(db,user,rid,obj)
        digest=hashlib.sha256(encode(obj)).hexdigest()
        past=db.execute("SELECT digest,result FROM receipt WHERE owner=? AND rid=?",(user,rid)).fetchone()
        if past:
            return past[1] if past[0]==digest else "conflict"
        if op=="note":
            text=obj.get("text","").strip()
            if not 1<=len(text)<=1000:
                return "invalid"
            self.event(db,user,rid,text)
            db.execute("INSERT INTO receipt VALUES(?,?,?,?)",(user,rid,digest,"done"))
            db.commit()
            return "done"
        if op=="finish":
            file_id=obj["file"]
            if not re.fullmatch("[a-f0-9]{64}",file_id):
                return "invalid"
            count=int(obj["count"])
            if not 1<=count<=MAX//BLOCK:
                return "invalid"
            meta=hashlib.sha256(encode([file_id,count])).hexdigest()
            data=bytearray()
            for i in range(count):
                part=db.execute("SELECT data FROM parts WHERE owner=? AND rid=? AND idx=? AND meta=?",(user,rid,i,meta)).fetchone()
                if not part:
                    return "missing"
                raw=part[0]
                data.extend(self.box.decrypt(raw[:12],raw[12:],encode([user,rid,i])))
            if hashlib.sha256(data).hexdigest()!=file_id:
                return "invalid"
            name=obj["name"]
            if not 1<=len(name)<=200 or re.search(r'[\\/\x00-\x1f"]',name):
                return "invalid"
            boundary=secrets.token_hex(24)
            kind="multipart/form-data; boundary="+boundary
            body=("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename*=UTF-8''"+quote(name,safe="")+"\r\nContent-Type: application/octet-stream\r\n\r\n").encode()+data+("\r\n--"+boundary+"--\r\n").encode()
            path="attachment/upload"
        elif op in ("create","update"):
            module=obj.get("module")
            if module not in FORMS or (op=="update" and module not in EDIT):
                return "invalid"
            prefix,fields=FORMS[module]
            values=obj["fields"]
            if not isinstance(values,dict) or not values or not set(values)<=set(fields.split()):
                return "invalid"
            if any(not isinstance(v,str) or len(v)>6000 for v in values.values()):
                return "invalid"
            values=dict(values)
            if op=="update":
                code,records=self.api(module,auth)
                if code!=200:
                    return "denied" if code in (401,403) else "retry"
                target=obj["target"]
                row=next((r for r in records["data"] if r.get("id")==target),None)
                original=obj["base"]
                def current(k):
                    value=row.get(k)
                    return ",".join(map(str,value)) if isinstance(value,list) else str(value or "")
                if not row or not target or not isinstance(original,dict) or set(original)!=set(values):
                    return "conflict"
                expected={}
                for k in list(values):
                    now=current(k)
                    merged=reconcile(original[k],values[k],now,k in {"profile","description","content","goal","risks","review","deliverable","deliverables","facts_and_sources","mutual_commitments"})
                    if merged is None:
                        return "conflict"
                    if merged==now:
                        del values[k]
                    else:
                        values[k]=merged
                        expected[k]=now
                if not values:
                    db.execute("INSERT INTO receipt VALUES(?,?,?,?)",(user,rid,digest,"done"))
                    db.commit()
                    return "done"
                values["_base47"]=expected
                values["id"]=target
                if "collaborators" in values:
                    values["collaborators"]=[n.strip() for n in values["collaborators"].split(",") if n.strip()]
            path=prefix+"/"+op
            if op=="update" and module=="knowledge/assets":
                if set(expected)!={"content"}:
                    return "invalid"
                path="knowledge/revise"
                values=dict(asset_id=target,content=values["content"],source="离线修订 · "+rid[:10])
            body,kind=encode(values),"application/json"
        else:
            return "invalid"
        # Reserve before the legacy call. A crash or lost upstream response needs human review.
        db.execute("INSERT INTO receipt VALUES(?,?,?,?)",(user,rid,digest,"uncertain"))
        db.commit()
        try:
            code,r=self.api(path,auth,body,kind,rid)
            if code==429:
                db.execute("DELETE FROM receipt WHERE owner=? AND rid=?",(user,rid))
                db.commit()
                return "retry"
            if code in (401,403):
                result="denied"
            elif code==409 and r.get("conflict"):
                result="conflict"
            elif code>=500:
                result="uncertain"
            else:
                result="done" if code==200 and r.get("success") else "invalid"
        except Exception:
            return "uncertain"
        db.execute("UPDATE receipt SET result=? WHERE owner=? AND rid=?",(result,user,rid))
        if result=="done":
            db.execute("DELETE FROM parts WHERE owner=? AND rid=?",(user,rid))
            self.event(db,user,rid,"已同步 · "+path)
        db.commit()
        return result

    def part(self,db,user,rid,obj):
        idx,count=int(obj["index"]),int(obj["count"])
        if not 0<=idx<count<=MAX//BLOCK or not re.fullmatch("[0-9a-f]{64}",obj["file"]):
            return "invalid"
        if db.execute("SELECT 1 FROM receipt WHERE owner=? AND rid=?",(user,rid)).fetchone():
            return "reserved"
        raw=base64.b64decode(obj["data"],validate=True)
        if not 0<len(raw)<=BLOCK or (idx<count-1 and len(raw)!=BLOCK) or hashlib.sha256(raw).hexdigest()!=obj["digest"]:
            return "invalid"
        db.execute("DELETE FROM parts WHERE stamp<?",(int(time.time())-3*86400,))
        if db.execute("SELECT coalesce(sum(length(data)),0) FROM parts").fetchone()[0]>1024**3:
            return "full"
        meta=hashlib.sha256(encode([obj["file"],count])).hexdigest()
        nonce=os.urandom(12)
        blob=nonce+self.box.encrypt(nonce,raw,encode([user,rid,idx]))
        db.execute("INSERT OR REPLACE INTO parts VALUES(?,?,?,?,?,?)",(user,rid,idx,meta,blob,int(time.time())))
        db.commit()
        return "stored"


class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):
        pass

    def do_POST(self):
        self.connection.settimeout(20)
        auth=self.headers.get("Authorization","")
        code,data=400,{}
        if not re.fullmatch("Bearer [a-f0-9]{64}",auth):
            code=401
        elif self.path=="/winner-sync/v3/queue" and not self.headers.get("Transfer-Encoding") and len(self.headers.get_all("Content-Length",[]))==1:
            try:
                n=int(self.headers["Content-Length"])
                if 0<n<=800000:
                    req=json.loads(self.rfile.read(n))
                    if isinstance(req,dict):
                        code,data=self.server.desk.request(auth,req)
            except (ValueError,TypeError,KeyError):
                code=400
            except Exception:
                code=503
        body=encode(data)
        self.send_response(code)
        self.send_header("Content-Type","application/json")
        self.send_header("Cache-Control","no-store")
        self.send_header("Content-Length",str(len(body)))
        self.end_headers()
        self.wfile.write(body)


if __name__=="__main__":
    os.umask(0o077)
    folder=Path(os.environ["STATE_DIRECTORY"])
    key=folder/"device.key"
    if not key.exists():
        with key.open("xb") as out:
            out.write(AESGCM.generate_key(bit_length=256))
    service=ThreadingHTTPServer(("127.0.0.1",19346),Handler)
    service.desk=Desk(folder/"queue.db",key.read_bytes())
    service.serve_forever()
