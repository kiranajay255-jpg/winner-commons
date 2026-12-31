"""Local discussion and messaging. All authorization is server-side; authenticated text and video."""
from contextlib import closing, contextmanager
from datetime import datetime, timezone
import hashlib
import base64
import time
import re
import json
import secrets
import sqlite3


class CommunityError(ValueError):
    def __init__(self, message, status=400):
        super().__init__(message)
        self.status = status


def encode(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(',', ':'))


class Community:
    def __init__(self, db_path, users):
        self.path, self.users = str(db_path), users
        with self.db() as c:
            c.executescript('''
CREATE TABLE IF NOT EXISTS clips52(clip TEXT PRIMARY KEY, room TEXT NOT NULL, owner TEXT NOT NULL, stamp INTEGER NOT NULL, size INTEGER NOT NULL, sha TEXT NOT NULL, seq INTEGER UNIQUE, duration INTEGER);
CREATE TABLE IF NOT EXISTS parts52(clip TEXT NOT NULL,part INTEGER NOT NULL,bytes BLOB NOT NULL,PRIMARY KEY(clip,part));
CREATE TABLE IF NOT EXISTS community_rooms(id TEXT PRIMARY KEY, name TEXT NOT NULL, kind TEXT NOT NULL, owner TEXT NOT NULL, members TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS community_entries(seq INTEGER PRIMARY KEY AUTOINCREMENT, room TEXT NOT NULL, parent INTEGER NOT NULL DEFAULT 0, author TEXT NOT NULL, title TEXT NOT NULL, body TEXT NOT NULL, created TEXT NOT NULL, edited TEXT NOT NULL, version INTEGER NOT NULL DEFAULT 1, deleted INTEGER NOT NULL DEFAULT 0, pinned INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS community_entries_room ON community_entries(room,parent,seq);
CREATE TABLE IF NOT EXISTS community_reads(room TEXT NOT NULL, username TEXT NOT NULL, seq INTEGER NOT NULL, PRIMARY KEY(room,username));
CREATE TABLE IF NOT EXISTS community_operations(username TEXT NOT NULL, key TEXT NOT NULL, fingerprint TEXT NOT NULL, result TEXT NOT NULL, PRIMARY KEY(username,key));
CREATE TABLE IF NOT EXISTS community_history(id INTEGER PRIMARY KEY, seq INTEGER NOT NULL, operator TEXT NOT NULL, action TEXT NOT NULL, previous TEXT NOT NULL, created TEXT NOT NULL);
''')
            for ident, name, kind in [('forum', '社团论坛', 'forum'), ('general', '全员交流', 'channel')]:
                c.execute('INSERT OR IGNORE INTO community_rooms VALUES(?,?,?,?,?)', (ident, name, kind, '', '[]'))

    @contextmanager
    def db(self, write=False):
        with closing(sqlite3.connect(self.path, timeout=20)) as c:
            c.row_factory = sqlite3.Row
            if write:
                c.execute('BEGIN IMMEDIATE')
            try:
                yield c
                c.commit()
            except BaseException:
                c.rollback()
                raise

    def user(self, user):
        if not user or not getattr(user, 'username', '') or user.username not in self.users():
            raise CommunityError('请重新登录', 401)
        return user.username

    def room(self, c, ident, username):
        row = c.execute('SELECT * FROM community_rooms WHERE id=?', (ident,)).fetchone()
        if row is None or (row['kind'] in ('group', 'direct') and username not in json.loads(row['members'])):
            raise CommunityError('会话不存在或没有访问权限', 403)
        return dict(row)

    @staticmethod
    def number(value, low=0):
        try:
            if isinstance(value, bool):
                raise ValueError()
            n = int(value)
            if n < low or n > 2**53 - 1:
                raise ValueError()
            return n
        except (TypeError, ValueError, OverflowError):
            raise CommunityError('分页或版本参数无效')

    @staticmethod
    def text(value, limit, required=True):
        if not isinstance(value, str) or len(value.strip()) > limit or (required and not value.strip()):
            raise CommunityError('文字为空或超出长度限制')
        return value.strip()

    def entry(self, c, seq, username):
        row = c.execute('SELECT * FROM community_entries WHERE seq=?', (self.number(seq, 1),)).fetchone()
        if row is None:
            raise CommunityError('内容不存在', 404)
        room = self.room(c, row['room'], username)
        return dict(row), room

    @staticmethod
    def visible(row):
        item = dict(row)
        if item['deleted']:
            item.update(body='[内容已删除]', title='[内容已删除]')
        return item

    def snapshot(self, user):
        username = self.user(user)
        with self.db() as c:
            rooms = []
            for row in c.execute('SELECT * FROM community_rooms ORDER BY rowid'):
                if row['kind'] in ('group', 'direct') and username not in json.loads(row['members']):
                    continue
                room = dict(row)
                room['members'] = json.loads(room['members'])
                read = c.execute('SELECT seq FROM community_reads WHERE room=? AND username=?', (row['id'], username)).fetchone()
                floor = read[0] if read else 0
                if row['kind'] == 'forum':
                    room['unread'],room['unread_seq'] = c.execute('''SELECT COUNT(*),coalesce(max(e.seq),0) FROM community_entries e
                        WHERE e.room=? AND e.seq>? AND e.author<>? AND e.deleted=0
                        AND NOT EXISTS(SELECT 1 FROM community_reads r WHERE r.username=?
                            AND r.room=e.room||'/'||CASE WHEN e.parent=0 THEN e.seq ELSE e.parent END
                            AND r.seq>=e.seq)''',(row['id'],floor,username,username)).fetchone()
                else:
                    room['unread'],room['unread_seq'] = c.execute('SELECT COUNT(*),coalesce(max(seq),0) FROM community_entries WHERE room=? AND seq>? AND author<>? AND deleted=0', (row['id'], floor, username)).fetchone()
                rooms.append(room)
        directory = [{'username': key, 'name': value.get('name') or key} for key, value in self.users().items()]
        return dict(rooms=rooms, members=directory, viewer=username)

    def entries(self, user, query):
        username = self.user(user)
        value = lambda key, default='': query.get(key, [default])[0]
        ident = value('room', 'forum')
        parent = self.number(value('parent', '0'))
        before = self.number(value('before', '0'))
        after = self.number(value('after', '0'))
        with self.db() as c:
            room = self.room(c, ident, username)
            if parent:
                topic, topic_room = self.entry(c, parent, username)
                if topic_room['id'] != ident or topic['parent'] or topic_room['kind'] != 'forum':
                    raise CommunityError('回复目标无效')
            where, args = 'room=? AND parent=?', [ident, parent]
            if before:
                where += ' AND seq<?'; args.append(before)
            if after:
                where += ' AND seq>?'; args.append(after)
            order = 'seq ASC' if after else 'seq DESC'
            rows = list(c.execute('SELECT * FROM community_entries WHERE '+where+' ORDER BY '+order+' LIMIT 51', args))
            more = len(rows) > 50
            rows = rows[:50]
            items = [self.visible(r) for r in rows]
            if room['kind'] == 'forum' and not parent:
                for item in items:
                    item['replies'] = c.execute('SELECT COUNT(*) FROM community_entries WHERE room=? AND parent=? AND deleted=0', (ident, item['seq'])).fetchone()[0]
            if room['kind'] != 'forum' or parent:
                items.sort(key=lambda item: item['seq'])
            else:
                items.sort(key=lambda item: (-item['pinned'], -item['seq']))
            if parent:
                topic = dict(topic)
            if not parent or not topic['deleted']:
                for item in items + ([topic] if parent else []):
                    if not item['deleted']:
                        clip = c.execute('SELECT size,duration FROM clips52 WHERE seq=?',(item['seq'],)).fetchone()
                        if clip:
                            item['video'] = dict(clip)
            return dict(items=items, more=more, room=ident, viewer=username,
                        topic=self.visible(topic) if parent else None)

    # Video is bound to a room and uploader until one publication commits.
    BLOCK52 = 512 * 1024
    MAX52 = 96 * BLOCK52

    @staticmethod
    def duration52(raw):
        # Reject truncated boxes, unsupported video tracks and ambiguous durations.
        def boxes(start, end):
            count = 0
            while start < end:
                count += 1
                if count > 4096 or end - start < 8:
                    raise ValueError()
                size = int.from_bytes(raw[start:start+4], 'big')
                tag = raw[start+4:start+8]
                header = 8
                if size == 1:
                    size = int.from_bytes(raw[start+8:start+16], 'big')
                    header = 16
                if size < header or size > end - start:
                    raise ValueError()
                yield tag, start + header, start + size
                start += size

        def children(nodes, tag, skip=0):
            return [box for t, a, b in nodes if t == tag for box in boxes(a+skip, b)]

        try:
            top = list(boxes(0, len(raw)))
            if top[0][0] != b'ftyp' or not any(t == b'mdat' and b>a for t,a,b in top):
                raise ValueError()
            moov = children(top, b'moov')
            headers = [(a,b) for t,a,b in moov if t == b'mvhd']
            (start,end), = headers
            version = raw[start]
            offset = start + (20 if version else 12)
            width = 8 if version else 4
            if version > 1 or offset+4+width > end:
                raise ValueError()
            scale = int.from_bytes(raw[offset:offset+4], 'big')
            ticks = int.from_bytes(raw[offset+4:offset+4+width], 'big')
            tracks = children(children(children(children(moov,b'trak'),b'mdia'),b'minf'),b'stbl')
            formats = [t for t,a,b in children(tracks,b'stsd',8)]
            if b'avc1' not in formats or set(formats)-{b'avc1',b'mp4a'} or not 0 < ticks <= 300*scale:
                raise ValueError()
            return max(1,ticks*1000//scale)
        except (IndexError,ValueError):
            raise CommunityError('请使用 5 分钟内的 H.264 MP4，可带 AAC 音轨')

    def video52(self, data, username):
        room = self.text(data.get('room'),100)
        action = data['action']
        with self.db(action != 'video_get') as c:
            self.room(c,room,username)
            if action == 'video_get':
                seq = self.number(data.get('seq'),1)
                item,_ = self.entry(c,seq,username)
                if item['deleted'] or item['room'] != room or (item['parent'] and self.entry(c,item['parent'],username)[0]['deleted']):
                    raise CommunityError('视频已不可用',404)
                index = self.number(data.get('index'))
                row = c.execute('SELECT bytes,sha,size FROM clips52 JOIN parts52 USING(clip) WHERE seq=? AND room=? AND part=?',(seq,room,index)).fetchone()
                if not row:
                    raise CommunityError('片段不存在',404)
                return dict(data=base64.b64encode(row['bytes']).decode(),sha=row['sha'],size=row['size'])
            clip = self.text(data.get('clip'),64)
            if not re.fullmatch('[a-f0-9]{32}',clip):
                raise CommunityError('上传编号无效')
            now = int(time.time())
            c.execute('DELETE FROM parts52 WHERE clip IN (SELECT clip FROM clips52 WHERE seq IS NULL AND stamp<?)',(now-86400,))
            c.execute('DELETE FROM clips52 WHERE seq IS NULL AND stamp<?',(now-86400,))
            meta = c.execute('SELECT * FROM clips52 WHERE clip=?',(clip,)).fetchone()
            if meta and (meta['owner'] != username or meta['room'] != room or (meta['seq'] is not None and action != 'video_begin')):
                raise CommunityError('上传已结束或无权使用',409)
            if action == 'video_begin':
                size = self.number(data.get('size'),1)
                digest = self.text(data.get('sha'),64)
                if size>self.MAX52 or not re.fullmatch('[a-f0-9]{64}',digest):
                    raise CommunityError('单个视频最大 48 MiB，请核对摘要')
                if meta and (size!=meta['size'] or digest!=meta['sha']):
                    raise CommunityError('请选择原文件继续上传',409)
                if not meta:
                    if c.execute('SELECT count(*) FROM clips52 WHERE owner=? AND stamp>?',(username,now-86400)).fetchone()[0]>=5:
                        raise CommunityError('24 小时最多上传 5 段视频',429)
                    if c.execute('SELECT coalesce(sum(size),0) FROM clips52').fetchone()[0]+size>512*1024*1024:
                        raise CommunityError('试点空间已满',409)
                    c.execute('INSERT INTO clips52(clip,room,owner,stamp,size,sha) VALUES(?,?,?,?,?,?)',(clip,room,username,now,size,digest))
                return dict(have=[r[0] for r in c.execute('SELECT part FROM parts52 WHERE clip=?',(clip,))])
            if not meta:
                raise CommunityError('上传已过期，请重试',409)
            idx = self.number(data.get('index'))
            try:
                raw = base64.b64decode(self.text(data.get('data'),700000),validate=True)
            except ValueError:
                raise CommunityError('分块数据无效')
            if not raw or len(raw)!=min(self.BLOCK52,meta['size']-idx*self.BLOCK52) or hashlib.sha256(raw).hexdigest()!=data.get('digest'):
                raise CommunityError('分块长度或摘要不匹配')
            c.execute('INSERT OR REPLACE INTO parts52 VALUES(?,?,?)',(clip,idx,raw))
            return dict(stored=idx)

    def bind52(self,c,clip,room,username,seq):
        meta = c.execute('SELECT * FROM clips52 WHERE clip=? AND room=? AND owner=? AND seq IS NULL AND stamp>?',
                         (self.text(clip,64),room,username,int(time.time())-86400)).fetchone()
        if not meta:
            raise CommunityError('没有可用的上传记录',409)
        raw = b''.join(r[0] for r in c.execute('SELECT bytes FROM parts52 WHERE clip=? ORDER BY part',(clip,)))
        if len(raw)!=meta['size'] or hashlib.sha256(raw).hexdigest()!=meta['sha']:
            raise CommunityError('视频尚未传完',409)
        c.execute('UPDATE clips52 SET seq=?, duration=? WHERE clip=?',(seq,self.duration52(raw),clip))

    def dispatch(self, data, user):
        username = self.user(user)
        if data.get('action') in ('video_begin','video_part','video_get'):
            return self.video52(data,username)
        key = self.text(data.get('request_id'), 100)
        action = data.get('action')
        payload = {k: v for k, v in data.items() if not k.startswith('_') and k not in ('token','operator','creator','applicant','approver')}
        fingerprint = hashlib.sha256(encode(payload).encode()).hexdigest()
        with self.db(True) as c:
            # Check room access even for replayed operation responses.
            if action != 'create_room':
                room = self.room(c, data.get('room', ''), username)
            previous = c.execute('SELECT fingerprint,result FROM community_operations WHERE username=? AND key=?', (username, key)).fetchone()
            if previous:
                if previous['fingerprint'] != fingerprint:
                    raise CommunityError('请求编号已用于其他操作', 409)
                return json.loads(previous['result'])
            now = datetime.now(timezone.utc).isoformat()
            if action == 'create_room':
                kind = data.get('kind')
                if kind not in ('direct','group'):
                    raise CommunityError('不支持的会话类型')
                members = data.get('members')
                if not isinstance(members, list) or not all(isinstance(x,str) for x in members) or len(members)>50:
                    raise CommunityError('请选择会话成员（最多50人）')
                members = sorted(set([username, *members]))
                if len(members)<2 or len(members)>50 or any(x not in self.users() for x in members) or (kind=='direct' and len(members)!=2):
                    raise CommunityError('会话成员无效')
                ident = 'dm-'+hashlib.sha256(encode(members).encode()).hexdigest() if kind=='direct' else secrets.token_hex(16)
                name = ' / '.join(members) if kind=='direct' else self.text(data.get('name'),80)
                c.execute('INSERT OR IGNORE INTO community_rooms VALUES(?,?,?,?,?)',(ident,name,kind,username,encode(members)))
                result = dict(room=ident)
            elif action == 'publish':
                body = self.text(data.get('body'),8000)
                parent = self.number(data.get('parent',0))
                if parent:
                    topic, topic_room = self.entry(c,parent,username)
                    if room['kind']!='forum' or topic_room['id']!=room['id'] or topic['parent'] or topic['deleted']:
                        raise CommunityError('不能回复此主题')
                title = self.text(data.get('title',''),120,room['kind']=='forum' and not parent)
                seq = c.execute('INSERT INTO community_entries(room,parent,author,title,body,created,edited) VALUES(?,?,?,?,?,?,?)',(room['id'],parent,username,title,body,now,now)).lastrowid
                if 'clip' in data:
                    self.bind52(c,data['clip'],room['id'],username,seq)
                result = dict(seq=seq)
            elif action in ('edit','delete','pin'):
                item, item_room = self.entry(c,data.get('seq'),username)
                moderator = room['kind']=='forum' and user.role in ('社长','副社长')
                if item_room['id']!=room['id'] or (action=='pin' and not moderator) or (action!='pin' and item['author']!=username and not (action=='delete' and moderator)):
                    raise CommunityError('没有修改权限',403)
                if self.number(data.get('version'),1)!=item['version']:
                    raise CommunityError('内容已变化，请刷新后重试',409)
                if item['deleted']:
                    raise CommunityError('内容已删除',409)
                c.execute('INSERT INTO community_history(seq,operator,action,previous,created) VALUES(?,?,?,?,?)',(item['seq'],username,action,encode(item),now))
                if action=='edit':
                    item['body'] = self.text(data.get('body'),8000)
                    item['title'] = self.text(data.get('title',''),120,room['kind']=='forum' and not item['parent'])
                elif action=='delete':
                    item['deleted']=1
                    targets = 'SELECT seq FROM community_entries WHERE seq=? OR parent=?'
                    args = (item['seq'],item['seq'])
                    c.execute('DELETE FROM parts52 WHERE clip IN (SELECT clip FROM clips52 WHERE seq IN ('+targets+'))',args)
                    c.execute('DELETE FROM clips52 WHERE seq IN ('+targets+')',args)
                else:
                    if item['parent']: raise CommunityError('只能置顶主题')
                    item['pinned']=int(not item['pinned'])
                c.execute('UPDATE community_entries SET title=?,body=?,deleted=?,pinned=?,version=version+1,edited=? WHERE seq=?',(item['title'],item['body'],item['deleted'],item['pinned'],now,item['seq']))
                result=dict(seq=item['seq'],version=item['version']+1)
            elif action=='read':
                seq=self.number(data.get('seq',0))
                if seq:
                    item,item_room=self.entry(c,seq,username)
                    if item_room['id']!=room['id']: raise CommunityError('阅读位置无效')
                cursor = room['id']
                if seq and room['kind']=='forum':
                    cursor += '/'+str(item['parent'] or seq)
                c.execute('INSERT INTO community_reads VALUES(?,?,?) ON CONFLICT(room,username) DO UPDATE SET seq=excluded.seq WHERE excluded.seq>community_reads.seq',(cursor,username,seq))
                return dict(read=True)
            else: raise CommunityError('不支持的交流操作')
            c.execute('INSERT INTO community_operations VALUES(?,?,?,?)',(username,key,fingerprint,encode(result)))
            return result
