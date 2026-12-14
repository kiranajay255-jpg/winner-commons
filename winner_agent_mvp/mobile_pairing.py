"""Short-lived QR invitations and explicit desktop approval. Never grants business login."""
import base64
import hashlib
import json
from pathlib import Path
import re
import secrets
import socket
import sqlite3
import ssl
import time
import zlib
from contextlib import contextmanager

class PairingError(ValueError):
    pass

def digest(text):return hashlib.sha256(text.encode('utf8')).hexdigest()

def qr_image(invitation):
    import qrcode
    code=qrcode.QRCode(box_size=1,border=4);code.add_data(invitation);code.make(fit=True)
    code.box_size=max(1,390//(code.modules_count+8));return code.make_image().convert('RGB')

class PairingStore:
    def __init__(self,root,clock=time.time):
        self.root=Path(root);self.clock=clock;self.file=self.root/'config/mobile-pairing.sqlite3'
        with self.db() as c:
            c.executescript('''CREATE TABLE IF NOT EXISTS invitations(hash TEXT PRIMARY KEY,expires REAL NOT NULL,used INTEGER NOT NULL DEFAULT 0);
            CREATE TABLE IF NOT EXISTS requests(id TEXT PRIMARY KEY,device TEXT NOT NULL,name TEXT NOT NULL,secret TEXT NOT NULL,expires REAL NOT NULL,status TEXT NOT NULL,code TEXT NOT NULL);
            CREATE TABLE IF NOT EXISTS devices(id TEXT PRIMARY KEY,name TEXT NOT NULL,secret TEXT NOT NULL,created REAL NOT NULL,revoked INTEGER NOT NULL DEFAULT 0);''')
    @contextmanager
    def db(self):
        c=sqlite3.connect(self.file,timeout=5);c.row_factory=sqlite3.Row
        try:
            c.execute('BEGIN IMMEDIATE');yield c;c.commit()
        except Exception:c.rollback();raise
        finally:c.close()
    def identity(self):
        from local_launcher import BUILD
        manifest=json.loads((self.root/'runtime.json').read_text(encoding='utf8'));n=manifest.get('network',{})
        if n.get('mode') not in ('lan','vpn'):raise PairingError('请先开启LAN HTTPS')
        der=ssl.PEM_cert_to_DER_cert(Path(n['ca']).read_text(encoding='ascii'))
        return dict(schema=1,launcher=BUILD,home_id=manifest['home_id'],name=socket.gethostname()[:64],origin=n['origins'][0],origins=n['origins'],network_mode=n['mode'],ca_sha256=hashlib.sha256(der).hexdigest(),ca=base64.b64encode(der).decode())
    def invitation(self):
        result=self.identity();token=secrets.token_hex(32);expires=int(self.clock()+300)
        with self.db() as c:
            c.execute('DELETE FROM invitations');c.execute('DELETE FROM requests WHERE expires<?',(self.clock(),))
            c.execute('INSERT INTO invitations(hash,expires) VALUES(?,?)',(digest(token),expires))
        result.update(token=token,expires=expires)
        return 'winnerpair://v1?z='+base64.urlsafe_b64encode(zlib.compress(json.dumps(result,separators=(',',':'),ensure_ascii=False).encode(),9)).decode().rstrip('=')
    def request(self,data):
        token=data.get('token','');device=data.get('device_id','');secret=data.get('secret','');name=data.get('name','')
        if not isinstance(token,str) or not re.fullmatch('[0-9a-f]{64}',token):raise PairingError('邀请无效')
        if not isinstance(device,str) or not re.fullmatch('[0-9a-f-]{36}',device) or not isinstance(secret,str) or not re.fullmatch('[0-9a-f]{64}',secret):raise PairingError('设备标识无效')
        if not isinstance(name,str) or not 1<=len(name.strip())<=64 or any(ord(x)<32 for x in name):raise PairingError('设备名称无效')
        identifier=secrets.token_hex(16);code=str(int(digest(identifier+secret)[:12],16)%1000000).zfill(6)
        with self.db() as c:
            ticket=c.execute('SELECT * FROM invitations WHERE hash=?',(digest(token),)).fetchone()
            if not ticket or ticket['used'] or ticket['expires']<=self.clock():raise PairingError('二维码已使用或过期，请电脑刷新后重新扫描')
            c.execute('UPDATE invitations SET used=1 WHERE hash=?',(digest(token),))
            c.execute('INSERT INTO requests VALUES(?,?,?,?,?,?,?)',(identifier,device,name.strip(),digest(secret),self.clock()+300,'pending',code))
        return dict(success=True,request_id=identifier,code=code,status='pending')
    def status(self,data):
        identifier=data.get('request_id','');secret=data.get('secret','')
        if not isinstance(identifier,str) or not isinstance(secret,str) or len(identifier)>64 or len(secret)!=64:raise PairingError('配对查询无效')
        with self.db() as c:
            row=c.execute('SELECT * FROM requests WHERE id=?',(identifier,)).fetchone()
            if not row or not secrets.compare_digest(row['secret'],digest(secret)):raise PairingError('配对查询无效')
            status=row['status']
            if row['expires']<=self.clock():status='expired'
            if status=='approved':
                d=c.execute('SELECT * FROM devices WHERE id=?',(row['device'],)).fetchone()
                if not d or d['revoked'] or not secrets.compare_digest(d['secret'],row['secret']):status='revoked'
        return dict(success=True,status=status,home_id=self.identity()['home_id'])
    def authorize(self,data):
        device=data.get('device_id','');secret=data.get('secret','')
        if not isinstance(device,str) or not isinstance(secret,str) or len(secret)!=64:raise PairingError('设备凭据无效')
        with self.db() as c:
            row=c.execute('SELECT * FROM devices WHERE id=?',(device,)).fetchone()
            if not row or row['revoked'] or not secrets.compare_digest(row['secret'],digest(secret)):raise PairingError('设备尚未配对或已被移除，请重新扫码')
        result=self.identity();result.pop('ca');result['success']=True;return result
    def pending(self):
        with self.db() as c:return [dict(r) for r in c.execute("SELECT id,name,code,expires FROM requests WHERE status='pending' AND expires>? ORDER BY expires",(self.clock(),))]
    def devices(self):
        with self.db() as c:return [dict(r) for r in c.execute('SELECT id,name,created,revoked FROM devices ORDER BY created DESC')]
    def decide(self,identifier,approve):
        with self.db() as c:
            row=c.execute('SELECT * FROM requests WHERE id=?',(identifier,)).fetchone()
            if not row or row['status']!='pending' or row['expires']<=self.clock():raise PairingError('申请已过期或已处理')
            if approve:c.execute('INSERT INTO devices VALUES(?,?,?,?,0) ON CONFLICT(id) DO UPDATE SET name=excluded.name,secret=excluded.secret,created=excluded.created,revoked=0',(row['device'],row['name'],row['secret'],self.clock()))
            c.execute('UPDATE requests SET status=? WHERE id=?',('approved' if approve else 'rejected',identifier))
    def revoke(self,identifier):
        with self.db() as c:c.execute('UPDATE devices SET revoked=1 WHERE id=?',(identifier,))

def handle(handler,store,path):
    """Called only after existing peer, Host and Origin admission; JSON <=8KiB."""
    from http_security import REQUEST_LIMITER
    if not REQUEST_LIMITER.allow([(f'mobile:{handler.client_address[0]}',60,60)]):handler._send_json(dict(success=False,message='请求较多，请稍后重试'),429);return
    try:
        if handler.command=='GET' and path=='/api/mobile/identity':
            result=store.identity();result.pop('ca');handler._send_json(dict(success=True,**result));return
        if handler.command!='POST' or path not in ('/api/mobile/pairing/request','/api/mobile/pairing/status','/api/mobile/paired/check'):handler._send_json(dict(success=False,message='路径不存在'),404);return
        if not handler.headers.get('Content-Type','').lower().startswith('application/json'):raise PairingError('仅支持JSON')
        length=int(handler.headers.get('Content-Length','0'))
        if length<2 or length>8192:raise PairingError('请求大小无效')
        data=json.loads(handler.rfile.read(length))
        if not isinstance(data,dict):raise PairingError('请求格式无效')
        result=store.request(data) if path.endswith('/request') else store.status(data) if path.endswith('/status') else store.authorize(data)
        handler._send_json(result)
    except (PairingError,ValueError,TypeError,UnicodeError):handler._send_json(dict(success=False,message='配对信息无效、已使用、过期或已撤销；请检查电脑配对窗口。'),400)
