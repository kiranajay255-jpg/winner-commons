"""Optional read-only adapter. Only the upstream application grants access."""
import hashlib
import http.client
import json
import re
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import quote

MODULES = ("projects","tasks","competitions","notifications","members","mentors","tickets",
           "decisions","cooperations","knowledge/assets","mall/products","mall/orders",
           "points/logs","attachments","activity-proposals","project/closures","task/claims")
LIMIT = 6 * 1024 * 1024


def encode(data):
    return json.dumps(data, ensure_ascii=False, separators=(",",":"), sort_keys=True).encode()


def upstream(path, auth):
    conn = http.client.HTTPConnection("127.0.0.1",8080,timeout=8)
    try:
        conn.request("GET","/api/"+path,headers={"Authorization":auth})
        response = conn.getresponse()
        raw = response.read(LIMIT+1)
        if response.status != 200:
            return response.status, {}
        if len(raw)>LIMIT:
            raise ValueError()
        return response.status,json.loads(raw)
    finally:
        conn.close()


def feed(auth, known, fetch=upstream):
    code, me = fetch("auth/me",auth)
    if code!=200 or not me.get("success"):
        return (401 if code in (200,401,403) else 503),{}
    identity = me["user"]
    user = identity["username"]
    response = dict(user={k:identity.get(k,"") for k in ("username","name","role","department","created_at")},
                    hashes={}, changed={}, denied=[], unavailable=[])
    for module in MODULES:
        suffix = "?member_id="+quote(user,safe="") if module=="points/logs" else ""
        code, result = fetch(module+suffix,auth)
        if code==401:
            return 401,{}
        if code in (403,404):
            response["denied"].append(module)
            continue
        if code!=200 or not isinstance(result.get("data"),list):
            response["unavailable"].append(module)
            continue
        rows = [{k:v for k,v in row.items() if k not in ("token","password","password_hash","salt","api_key") and not k.startswith("_auth")} for row in result["data"]]
        if module=="members":
            rows = [{k:r[k] for k in ("id","name","department","role","position","status") if k in r} for r in rows]
        if module=="attachments":
            rows = [{k:r[k] for k in ("id","owner","name","version","last_updated","linked_object_type","linked_object_id") if k in r} for r in rows]
        digest = hashlib.sha256(encode(rows)).hexdigest()
        response["hashes"][module]=digest
        if known.get(module)!=digest:
            response["changed"][module]=rows
    return 200,response


class Mobile(BaseHTTPRequestHandler):
    def log_message(self,*args):
        pass

    def reply(self,code,value):
        data = encode(value)
        if len(data)>LIMIT:
            code,data=413,b"{}"
        self.send_response(code)
        self.send_header("Cache-Control","no-store")
        self.send_header("Content-Type","application/json")
        self.send_header("Content-Length",str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        self.connection.settimeout(15)
        if self.path!="/winner-sync/v2/feed":
            return self.reply(404,{})
        auth=self.headers.get("Authorization","")
        if not re.fullmatch(r"Bearer [0-9a-f]{64}",auth):
            return self.reply(401,{})
        if self.headers.get("Transfer-Encoding") or len(self.headers.get_all("Content-Length",[]))!=1:
            return self.reply(400,{})
        try:
            size=int(self.headers.get("Content-Length"))
            if not 0<size<=8192:
                return self.reply(413,{})
            known=json.loads(self.rfile.read(size))
            if not isinstance(known,dict):
                return self.reply(400,{})
        except (ValueError,OSError):
            return self.reply(400,{})
        try:
            code,value=feed(auth,known)
        except Exception:
            code,value=503,{}
        self.reply(code,value)


if __name__=="__main__":
    ThreadingHTTPServer(("127.0.0.1",19345),Mobile).serve_forever()
