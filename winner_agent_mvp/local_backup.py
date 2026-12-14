"""Stopped-host, encrypted backups. No business imports or in-place restore."""
import argparse
from contextlib import closing
from datetime import datetime, timezone
import getpass
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import secrets
import sqlite3
import tempfile
import zipfile

import local_launcher as launcher

MAGIC = b'WINNER-BACKUP-1\0'
LIMIT = 256 * 1024 * 1024
TREES = ('data', 'config', 'attachments', 'knowledge', 'output', 'certificates')


def now():
    return datetime.now(timezone.utc).isoformat()


def cipher(password, salt):
    from cryptography.fernet import Fernet
    import base64
    if len(password) < 12:
        raise ValueError('备份口令至少12个字符；请在备份文件之外保管。')
    key = hashlib.scrypt(password.encode('utf-8'), salt=salt, n=16384, r=8, p=1, dklen=32)
    return Fernet(base64.urlsafe_b64encode(key))


def database_report(path):
    with closing(sqlite3.connect(path.as_uri()+'?mode=ro', uri=True)) as conn:
        if conn.execute('PRAGMA integrity_check').fetchone()[0] != 'ok':
            raise ValueError('数据库完整性检查失败。')
        users = json.loads(conn.execute("SELECT payload FROM blobs WHERE name='users'").fetchone()[0])
        if not isinstance(users, dict) or not users:
            raise ValueError('备份必须包含有效用户记录。')
        for name, user in users.items():
            if not isinstance(user,dict) or user.get('username') != name or not all(user.get(k) for k in ('role','password_hash','salt')):
                raise ValueError('用户身份记录无效。')
        counts = dict(conn.execute('SELECT object_type,COUNT(*) FROM records GROUP BY object_type'))
        # Compare the complete canonical records/blobs, not only balances or counts.
        digest = hashlib.sha256()
        for query in ('SELECT * FROM records ORDER BY object_type,id', 'SELECT * FROM blobs ORDER BY name', 'SELECT * FROM metadata ORDER BY key'):
            for row in conn.execute(query):
                digest.update(json.dumps(row, ensure_ascii=False, separators=(',',':')).encode())
                digest.update(b'\n')
        result = dict(users=len(users), records=counts, database_content_sha256=digest.hexdigest())
        extra = {}
        for table, in conn.execute("SELECT name FROM sqlite_master WHERE type='table' AND (name LIKE 'community_%' OR name IN ('personal_drafts','offline_operations')) ORDER BY name"):
            quoted = '"'+table.replace('"','""')+'"'
            rows = sorted(json.dumps(tuple(row), ensure_ascii=False, separators=(',',':')) for row in conn.execute('SELECT * FROM '+quoted))
            extra[table] = dict(count=len(rows), sha256=hashlib.sha256('\n'.join(rows).encode()).hexdigest())
        if extra: result['community_tables'] = extra
        return result


def create(root, destination, password, operator):
    root = launcher.home_path(str(root))
    destination = Path(destination).resolve()
    if destination == root or root in destination.parents:
        raise ValueError('备份应保存在运行目录之外。')
    if destination.exists():
        raise ValueError('备份文件已存在，不覆盖。')
    with launcher.instance_lock(root):
        manifest, _ = launcher.preflight(root)
        if not manifest.get('database_expected'):
            raise ValueError('尚无已启用数据库，不能生成业务备份。')
        files = {}
        total = 0
        for tree in TREES:
            for path in sorted((root/tree).rglob('*')):
                if path.is_symlink() or path.resolve() != path.absolute():
                    raise ValueError('备份目录含链接，须先核对来源。')
                if not path.is_file():
                    continue
                relative = path.relative_to(root).as_posix()
                if relative in ('data/winner_club.db','data/winner_club.db-wal','data/winner_club.db-shm'):
                    continue
                total += path.stat().st_size
                if total > LIMIT:
                    raise ValueError('本版备份上限256MiB，请先整理输出文件。')
                files[relative] = path.read_bytes()
        with tempfile.TemporaryDirectory(prefix='winner-snapshot-') as folder:
            snapshot = Path(folder)/'winner_club.db'
            with closing(sqlite3.connect((root/'data/winner_club.db').as_uri()+'?mode=ro', uri=True)) as source, closing(sqlite3.connect(snapshot)) as target:
                source.backup(target)
            report = database_report(snapshot)
            files['data/winner_club.db'] = snapshot.read_bytes()
        if total + len(files['data/winner_club.db']) > LIMIT:
            raise ValueError('本版备份上限256MiB。')
        files['runtime.json'] = json.dumps(manifest, ensure_ascii=False).encode()
        metadata = dict(schema=1, created_at=now(), operator=operator, source_home_id=manifest['home_id'], report=report,
                        key_warning='Windows DPAPI密钥绑定原Windows用户/主机；跨机器须重新配置。外部LAN证书另行核对。',
                        checksums={name:hashlib.sha256(data).hexdigest() for name,data in files.items()})
        stream = io.BytesIO()
        with zipfile.ZipFile(stream,'w',zipfile.ZIP_DEFLATED) as archive:
            for name,data in files.items(): archive.writestr(name,data)
            archive.writestr('backup-manifest.json',json.dumps(metadata,ensure_ascii=False))
        salt = secrets.token_bytes(16)
        encrypted = MAGIC + salt + cipher(password,salt).encrypt(stream.getvalue())
        with destination.open('xb') as output:
            output.write(encrypted)
            output.flush(); os.fsync(output.fileno())
        launcher.atomic_json(root/'backup-status.json',dict(last_backup_at=now(),backup_sha256=hashlib.sha256(encrypted).hexdigest(),operator=operator))
        return dict(created=True, file=str(destination), report=report, external_keys='外部密钥库和LAN证书路径须另行核对，备份不自动收集目录之外的文件。')


def unpack(archive_path, password):
    path = Path(archive_path)
    if path.stat().st_size > LIMIT*2: raise ValueError('备份文件过大。')
    data = path.read_bytes()
    if not data.startswith(MAGIC): raise ValueError('不是本工具的加密备份格式。')
    from cryptography.fernet import InvalidToken
    try:
        clear = cipher(password,data[len(MAGIC):len(MAGIC)+16]).decrypt(data[len(MAGIC)+16:])
    except InvalidToken as exc:
        raise ValueError('口令不正确或备份已损坏。') from exc
    with zipfile.ZipFile(io.BytesIO(clear)) as archive:
        names = archive.namelist()
        if len(names) != len(set(names)) or sum(i.file_size for i in archive.infolist()) > LIMIT+1024*1024:
            raise ValueError('备份重复条目或解压容量异常。')
        for name in names:
            parts = PurePosixPath(name)
            if not parts.parts or parts.is_absolute() or '..' in parts.parts or '\\' in name or ':' in name or str(parts) != name:
                raise ValueError('备份含非法路径。')
            if name not in ('backup-manifest.json','runtime.json') and parts.parts[0] not in TREES:
                raise ValueError('备份含非预期目录。')
        metadata = json.loads(archive.read('backup-manifest.json'))
        if metadata.get('schema') != 1 or set(names) != set(metadata['checksums']) | {'backup-manifest.json'}:
            raise ValueError('备份清单不匹配。')
        files = {name:archive.read(name) for name in metadata['checksums']}
        if any(hashlib.sha256(value).hexdigest()!=metadata['checksums'][name] for name,value in files.items()):
            raise ValueError('文件校验失败。')
        return metadata, files


def restore(archive_path, destination, password, operator, verify_only=False):
    metadata, files = unpack(archive_path,password)
    destination = launcher.home_path(str(destination))
    if destination.exists(): raise ValueError('恢复目标必须不存在，禁止覆盖现有目录。')
    if not destination.parent.is_dir(): raise ValueError('恢复目标父目录必须已存在。')
    with tempfile.TemporaryDirectory(prefix='winner-restore-',dir=destination.parent) as folder:
        stage = Path(folder)/'runtime'
        stage.mkdir()
        for tree in launcher.FOLDERS: (stage/tree).mkdir()
        for name,data in files.items():
            target = stage/name
            target.parent.mkdir(parents=True,exist_ok=True)
            target.write_bytes(data)
        report = database_report(stage/'data/winner_club.db')
        if report != metadata['report']: raise ValueError('恢复后数据库核对不一致。')
        manifest = json.loads((stage/'runtime.json').read_text(encoding='utf-8'))
        manifest.update(network={'mode':'local'},mode='restored',database_expected=True,home_id=secrets.token_hex(16))
        launcher.atomic_json(stage/'runtime.json',manifest)
        launcher.preflight(stage)
        audit = dict(restored_at=now(),operator=operator,source_home_id=metadata['source_home_id'],backup_sha256=hashlib.sha256(Path(archive_path).read_bytes()).hexdigest(),report=report,verified=True)
        launcher.atomic_json(stage/'restore-report.json',audit)
        if not verify_only:
            # mkdir reserves the destination without replacing any concurrent creator.
            destination.mkdir()
            for item in stage.iterdir(): item.rename(destination/item.name)
        return dict(verified=True,restored=not verify_only,home=str(destination),report=report,note='恢复后默认仅本机访问；未启动服务或更改业务记录。DPAPI密钥跨机器/用户须重新配置；外部LAN证书另行核对。')


def main(argv=None):
    parser = argparse.ArgumentParser(description='Winner停机加密备份与独立目录恢复；口令在终端交互输入。')
    parser.add_argument('command',choices=['create','verify','restore'])
    parser.add_argument('--home',required=True,help='create来源；verify/restore的独立目标绝对路径（必须不存在）')
    parser.add_argument('--file',required=True,help='加密备份文件路径')
    parser.add_argument('--operator',required=True,help='本次操作人，写入执行记录')
    args=parser.parse_args(argv)
    try:
        password=getpass.getpass('备份口令（至少12字符）: ')
        if args.command=='create':
            if password!=getpass.getpass('再次输入口令: '): raise ValueError('两次口令不一致。')
            result=create(Path(args.home),args.file,password,args.operator)
        else: result=restore(args.file,args.home,password,args.operator,args.command=='verify')
        print(json.dumps(result,ensure_ascii=False,indent=2)); return 0
    except (ValueError,OSError,sqlite3.Error,KeyError,TypeError,zipfile.BadZipFile,ImportError) as exc:
        print('操作失败: '+str(exc)); return 2


if __name__=='__main__': raise SystemExit(main())
