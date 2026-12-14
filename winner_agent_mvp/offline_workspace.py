"""Bounded authorized read snapshots and owner-only personal drafts.

Offline drafts never execute points, approvals, shopping or forum mutations.
"""
from contextlib import closing
from datetime import datetime, timezone
import hashlib
import json
import re
import sqlite3
import uuid


class OfflineError(ValueError):
    def __init__(self,message,status=400):super().__init__(message);self.status=status


def pack(value):return json.dumps(value,ensure_ascii=False,sort_keys=True,separators=(',',':'))


class OfflineWorkspace:
    def __init__(self,path,host_id,todos,resources):
        self.path,self.host_id,self.todos,self.resources=str(path),host_id,todos,resources
        with closing(sqlite3.connect(self.path)) as c:
            c.executescript('''CREATE TABLE IF NOT EXISTS personal_drafts(id TEXT NOT NULL,owner TEXT NOT NULL,title TEXT NOT NULL,body TEXT NOT NULL,version INTEGER NOT NULL,updated TEXT NOT NULL,PRIMARY KEY(owner,id));
CREATE TABLE IF NOT EXISTS offline_operations(owner TEXT NOT NULL,request_id TEXT NOT NULL,fingerprint TEXT NOT NULL,result TEXT NOT NULL,PRIMARY KEY(owner,request_id));''')

    def drafts(self,user,ident=None):
        if not user or not user.username:raise OfflineError('请重新登录',401)
        if ident is not None and (not isinstance(ident,str) or not re.fullmatch(r'[0-9a-f-]{36}',ident)):raise OfflineError('草稿编号无效')
        with closing(sqlite3.connect(self.path)) as c:
            c.row_factory=sqlite3.Row
            query='SELECT id,title,body,version,updated FROM personal_drafts WHERE owner=?'
            rows=c.execute(query+(' AND id=?' if ident else '')+' ORDER BY updated DESC LIMIT 100',(user.username,ident) if ident else (user.username,))
            items=[dict(r) for r in rows]
        return dict(items=items,host_id=self.host_id,username=user.username,total=len(items))

    def snapshot(self,user):
        if not user or not user.username:raise OfflineError('请重新登录',401)
        todo=self.todos.list(user,{'page':['1'],'size':['40']})
        resource=self.resources.list({'view':['published'],'page':['1'],'size':['15']},user)
        def select(row,fields):return {key:str(row.get(key,'') or '')[:limit] for key,limit in fields}
        result=dict(schema=1,host_id=self.host_id,username=user.username,
                    captured_at=datetime.now(timezone.utc).isoformat(),read_only=True,
                    notice='离线快照可能过期，权限或来源变化无法远程撤回设备副本。这里只保存待办和资源摘要；外站正文、附件、积分操作不包含在内。',
                    todos=[select(x,[('id',120),('title',200),('label',80),('status',80),('due_at',80),('source',300)]) for x in todo['items']],
                    resources=[select(x,[('id',120),('title',200),('description',700),('source',200),('url',500),('rights_basis',300)]) for x in resource['items']],
                    totals=dict(todos=todo['total'],resources=resource['total']))
        result['truncated']=result['totals']['todos']>len(result['todos']) or result['totals']['resources']>len(result['resources'])
        with closing(sqlite3.connect(self.path)) as c:
            c.row_factory=sqlite3.Row
            result['drafts']=[dict(r) for r in c.execute('SELECT id,title,body,version,updated FROM personal_drafts WHERE owner=? ORDER BY updated DESC LIMIT 20',(user.username,))]
            result['totals']['drafts']=c.execute('SELECT COUNT(*) FROM personal_drafts WHERE owner=?',(user.username,)).fetchone()[0]
            result['truncated']=result['truncated'] or result['totals']['drafts']>len(result['drafts'])
        # Native encrypted vault has an explicit size bound. Trim with disclosure, never silently.
        while len(pack(result).encode())>48000:
            if result['resources']:result['resources'].pop()
            elif result['todos']:result['todos'].pop()
            elif result['drafts']:result['drafts'].pop()
            else:raise OfflineError('快照超出本机保存上限')
            result['truncated']=True
        return result

    def save_draft(self,data,user):
        if not user or not user.username:raise OfflineError('请重新登录',401)
        if data.get('host_id')!=self.host_id or data.get('username')!=user.username:raise OfflineError('草稿所属主机或账号不匹配',403)
        ident=data.get('id');request=data.get('request_id')
        if not isinstance(ident,str) or not re.fullmatch(r'[0-9a-f-]{36}',ident) or not isinstance(request,str) or not re.fullmatch(r'[0-9a-f-]{36}',request):raise OfflineError('草稿或请求编号无效')
        title,body=data.get('title'),data.get('body');version=data.get('expected_version')
        if not isinstance(title,str) or not 1<=len(title.strip())<=120 or not isinstance(body,str) or not 1<=len(body.strip())<=8000 or type(version)!=int or version<0:raise OfflineError('草稿标题、正文或版本无效')
        fingerprint=hashlib.sha256(pack(dict(id=ident,title=title,body=body,expected_version=version)).encode()).hexdigest()
        with closing(sqlite3.connect(self.path,timeout=20)) as c:
            c.execute('BEGIN IMMEDIATE')
            previous=c.execute('SELECT fingerprint,result FROM offline_operations WHERE owner=? AND request_id=?',(user.username,request)).fetchone()
            if previous:
                if previous[0]!=fingerprint:raise OfflineError('请求编号已用于其他草稿',409)
                return json.loads(previous[1])
            row=c.execute('SELECT version FROM personal_drafts WHERE owner=? AND id=?',(user.username,ident)).fetchone()
            if (row[0] if row else 0)!=version:raise OfflineError('草稿已有新版本，请重新读取并人工合并',409)
            if row is None and c.execute('SELECT COUNT(*) FROM personal_drafts WHERE owner=?',(user.username,)).fetchone()[0]>=100:raise OfflineError('每个账号最多100条个人草稿')
            now=datetime.now(timezone.utc).isoformat()
            c.execute('INSERT OR REPLACE INTO personal_drafts VALUES(?,?,?,?,?,?)',(ident,user.username,title.strip(),body.strip(),version+1,now))
            result=dict(id=ident,version=version+1,updated=now,saved_as='personal_draft',business_submitted=False)
            c.execute('INSERT INTO offline_operations VALUES(?,?,?,?)',(user.username,request,fingerprint,pack(result)));c.commit()
            return result
