"""Optional Web Push worker. Only empty notifications leave this process."""
import base64
import hashlib
import hmac
import http.client
import json
import os
import re
import secrets
import sqlite3
import threading
import time
from contextlib import closing
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from urllib.parse import urlsplit

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, utils
from cryptography.hazmat.primitives.ciphers.aead import AESGCM


def b64(raw):
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def destination(url):
    if not isinstance(url,str) or len(url)>3000 or not re.fullmatch(r"https://[a-z0-9.-]+/[!-~]+",url):
        raise ValueError()
    u=urlsplit(url)
    routes=((r"fcm\.googleapis\.com","/fcm/send/"),
            (r"updates\.push\.services\.mozilla\.com","/wpush/"),
            (r"[a-z0-9.-]+\.notify\.windows\.com","/w/"),
            (r"(?:[a-z0-9-]+\.)?push\.apple\.com","/"))
    if u.fragment or not any(re.fullmatch(host,u.netloc) and u.path.startswith(prefix) for host,prefix in routes):
        raise ValueError()
    return u


class Push:
    def __init__(self,path,key,box,subject):
        self.path,self.key,self.box,self.subject=path,key,box,subject
        self.public=b64(key.public_key().public_bytes(serialization.Encoding.X962,serialization.PublicFormat.UncompressedPoint))
        with closing(sqlite3.connect(path)) as db:
            db.execute("CREATE TABLE IF NOT EXISTS subs(id TEXT PRIMARY KEY, owner TEXT, url BLOB, expires INT, pending INT, due INT, attempts INT)")

    def change(self,owner,op,url=""):
        if not re.fullmatch("[0-9a-f]{64}",owner):
            raise ValueError()
        now=int(time.time())
        with closing(sqlite3.connect(self.path)) as db,db:
            db.execute("DELETE FROM subs WHERE expires<=?",(now,))
            if op=="signal":
                db.execute("UPDATE subs SET pending=pending+1 WHERE owner=?",(owner,))
            elif op=="pushKey":
                return {"key":self.public}
            else:
                destination(url)
                rid=hashlib.sha256(url.encode()).hexdigest()
                if op=="unsubscribe":
                    db.execute("DELETE FROM subs WHERE id=? AND owner=?",(rid,owner))
                elif op=="subscribe":
                    old=db.execute("SELECT owner FROM subs WHERE id=?",(rid,)).fetchone()
                    if old and old[0]!=owner:
                        raise ValueError()
                    if not old and db.execute("SELECT COUNT(*) FROM subs WHERE owner=?",(owner,)).fetchone()[0]>=8:
                        raise ValueError()
                    iv=os.urandom(12)
                    blob=iv+self.box.encrypt(iv,url.encode(),owner.encode())
                    db.execute("INSERT OR REPLACE INTO subs VALUES (?,?,?,?,1,?,0)",(rid,owner,blob,now+7*86400,now))
                else:
                    raise ValueError()
            return {"ok":True}

    def send(self,url):
        u=destination(url)
        claims={"aud":"https://"+u.netloc,"exp":int(time.time())+3600,"sub":self.subject}
        token=b64(b'{"typ":"JWT","alg":"ES256"}')+"."+b64(json.dumps(claims,separators=(",",":")).encode())
        sig=self.key.sign(token.encode(),ec.ECDSA(hashes.SHA256()))
        token+="."+b64(b"".join(n.to_bytes(32,"big") for n in utils.decode_dss_signature(sig)))
        conn=http.client.HTTPSConnection(u.netloc,timeout=7)
        try:
            conn.request("POST",u.path+("?"+u.query if u.query else ""),b"",
                         {"Authorization":"vapid t="+token+", k="+self.public,"TTL":"600","Urgency":"normal","Topic":"winner48"})
            return conn.getresponse().status
        finally:
            conn.close()

    def tick(self):
        now=int(time.time())
        with closing(sqlite3.connect(self.path)) as db,db:
            db.execute("DELETE FROM subs WHERE expires<=?",(now,))
            row=db.execute("SELECT id,owner,url,pending,attempts FROM subs WHERE pending>0 AND due<=? ORDER BY due LIMIT 1",(now,)).fetchone()
        if not row:
            return False
        rid,owner,blob,count,tries=row
        try:
            code=self.send(self.box.decrypt(blob[:12],blob[12:],owner.encode()).decode())
        except Exception:
            code=503
        with closing(sqlite3.connect(self.path)) as db,db:
            if code in (404,410):
                db.execute("DELETE FROM subs WHERE id=? AND url=?",(rid,blob))
            elif 200<=code<300 or tries>=5:
                db.execute("UPDATE subs SET pending=max(0,pending-?),due=?,attempts=0 WHERE id=? AND url=?",(count,now+15,rid,blob))
            else:
                db.execute("UPDATE subs SET due=?,attempts=attempts+1 WHERE id=? AND url=?",(now+15*2**tries,rid,blob))
        return True

    def run(self):
        while True:
            try:
                if self.tick():
                    continue
            except sqlite3.Error:
                pass
            time.sleep(2)


class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args):
        pass

    def do_POST(self):
        self.connection.settimeout(3)
        if not hmac.compare_digest(self.headers.get("Authorization",""),self.server.secret):
            return self.send_error(403)
        try:
            length=int(self.headers["Content-Length"])
            if not 0<length<5000:
                raise ValueError()
            result=self.server.push.change(**json.loads(self.rfile.read(length)))
        except Exception:
            return self.send_error(400)
        self.send_response(200)
        self.end_headers()
        self.wfile.write(json.dumps(result).encode())


if __name__=="__main__":
    os.umask(0o077)
    folder=Path(os.environ["STATE_DIRECTORY"])
    f=folder/"vapid.pem"
    if not f.exists():
        with f.open("xb") as out:
            out.write(ec.generate_private_key(ec.SECP256R1()).private_bytes(
                serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()))
    raw=folder/"vault.key"
    if not raw.exists():
        with raw.open("xb") as out:
            out.write(secrets.token_bytes(32))
    service=HTTPServer(("127.0.0.1",19348),Handler)
    service.secret=(Path(os.environ["CREDENTIALS_DIRECTORY"])/"bridge").read_text().strip()
    service.push=Push(folder/"push.db",serialization.load_pem_private_key(f.read_bytes(),None),AESGCM(raw.read_bytes()),os.environ["VAPID_SUBJECT"])
    threading.Thread(target=service.push.run,daemon=True).start()
    service.serve_forever()
