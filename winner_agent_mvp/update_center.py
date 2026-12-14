"""Authenticated release bulletins; historical entries retain their evidence."""
from datetime import datetime, timezone, timedelta
from pathlib import Path
import hashlib
import json
import threading
import uuid


class UpdateError(ValueError):
    def __init__(self, message, status=400):
        super().__init__(message)
        self.status = status


def now():
    return datetime.now(timezone.utc).isoformat()


class UpdateCenter:
    def __init__(self, storage, seed_path=None):
        self.storage = storage
        self.lock = threading.RLock()
        path = Path(seed_path or Path(__file__).parent / 'config' / 'release_notes.json')
        self.seeds = json.loads(path.read_text(encoding='utf-8'))

    def _all(self):
        custom = {r['id']: r for r in self.storage.get_all('release_note')}
        return list({**{r['id']: r for r in self.seeds}, **custom}.values())

    def list(self, user, manage=False):
        if manage and user.role not in ('副社长', '社长'):
            raise UpdateError('只有社长或副社长可以管理更新公告', 403)
        reads = {r['note_id']: r['revision'] for r in self.storage.get_all('release_read')
                 if r.get('username') == user.username}
        rows = []
        for item in self._all():
            if not manage and item['status'] != 'published':
                continue
            row = dict(item)
            row['read'] = reads.get(item['id']) == item.get('revision', 1)
            rows.append(row)
        return sorted(rows, key=lambda r: (r.get('order', 0), r.get('created_at', '')), reverse=True)

    def create(self, data, user):
        if user.role not in ('副社长', '社长'):
            raise UpdateError('权限不足', 403)
        item = {}
        for field, limit in [('title', 120), ('version', 30), ('content', 12000), ('source', 1000)]:
            value = data.get(field)
            if not isinstance(value, str) or not value.strip() or len(value) > limit:
                raise UpdateError(f'{field} 不能为空或超出长度限制')
            item[field] = value.strip()
        if data.get('scope') not in ('官网', '内网', '官网与内网'):
            raise UpdateError('请选择适用范围')
        item.update(id='update-' + uuid.uuid4().hex, scope=data['scope'], status='draft',
                    revision=1, order=300, created_at=now(), created_by=user.username,
                    date='', date_note='尚未发布', kind='新增公告')
        self.storage.add_record('release_note', item)
        return item

    def transition(self, note_id, status, user):
        if user.role != '社长':
            raise UpdateError('只有社长可以发布或撤下更新公告', 403)
        if not isinstance(note_id, str) or not isinstance(status, str):
            raise UpdateError('公告编号和状态无效')
        with self.lock:
            item = next((r for r in self._all() if r['id'] == note_id), None)
            if not item:
                raise UpdateError('公告不存在', 404)
            if status not in {'draft': {'published'}, 'published': {'withdrawn'},
                              'withdrawn': {'published'}}.get(item['status'], set()):
                raise UpdateError('公告状态不能这样变更')
            update = dict(item, status=status, revision=item.get('revision', 1) + 1,
                          updated_at=now(), updated_by=user.username)
            if status == 'published':
                update.update(date=datetime.now(timezone(timedelta(hours=8))).strftime('%Y-%m-%d'),
                              date_note='公告发布时间', published_at=now())
            if self.storage.get('release_note', note_id):
                self.storage.update('release_note', note_id, update)
            else:
                self.storage.add_record('release_note', update)
            return update

    def mark_read(self, note_id, user):
        if not isinstance(note_id, str):
            raise UpdateError('公告编号无效')
        with self.lock:
            item = next((r for r in self._all() if r['id'] == note_id), None)
            if not item or item['status'] != 'published':
                raise UpdateError('公告不存在或尚未发布', 404)
            read_id = hashlib.sha256((user.username + '\0' + note_id).encode()).hexdigest()
            record = dict(id=read_id, username=user.username, note_id=note_id,
                          revision=item.get('revision', 1), read_at=now())
            if self.storage.get('release_read', read_id):
                self.storage.update('release_read', read_id, record)
            else:
                self.storage.add_record('release_read', record)
            return record
