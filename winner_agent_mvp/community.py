"""Local discussion and messaging. All authorization is server-side; text only."""
from contextlib import closing, contextmanager
from datetime import datetime, timezone
import hashlib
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
            return dict(items=items, more=more, room=ident, viewer=username,
                        topic=self.visible(topic) if parent else None)

    def dispatch(self, data, user):
        username = self.user(user)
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
                elif action=='delete': item['deleted']=1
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
