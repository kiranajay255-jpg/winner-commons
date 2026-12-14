"""V1.6 知识资产、混合检索与平台密钥管理。"""
import hashlib
import math
import os
import re
import uuid
import zipfile
import json
from contextlib import closing
from datetime import datetime, timezone
from html import unescape
from urllib.parse import urlparse
from urllib.request import Request, urlopen
from xml.etree import ElementTree

from .storage import storage
from .key_vault import KeyVault


def _now():
    from datetime import datetime
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S")


def _id(prefix): return f"{prefix}-{uuid.uuid4().hex[:10]}"


class KnowledgeService:
    STATES = ("待解析", "待审核", "已发布", "已归档")

    def __init__(self):
        data_dir = os.environ.get("WINNER_AGENT_DATA_DIR", os.path.join(os.getcwd(), "data"))
        self.vault = KeyVault(os.path.join(data_dir, "api_key_vault.json"))

    @staticmethod
    def _tokens(text):
        tokens = []
        for value in re.findall(r"[A-Za-z0-9_]+|[\u4e00-\u9fff]+", text or ""):
            value = value.lower()
            tokens.append(value)
            if re.fullmatch(r"[\u4e00-\u9fff]+", value):
                tokens.extend(value[i:i + 2] for i in range(len(value) - 1))
        return [x for x in tokens if len(x) >= 2]

    def _extract_file(self, path):
        ext = os.path.splitext(path)[1].lower()
        if ext in (".txt", ".md", ".markdown"):
            return open(path, "r", encoding="utf-8", errors="ignore").read()
        if ext == ".pdf":
            try:
                from pypdf import PdfReader
                return "\n".join((p.extract_text() or "") for p in PdfReader(path).pages)
            except Exception: return ""
        if ext in (".docx", ".pptx", ".xlsx"):
            parts = []
            with zipfile.ZipFile(path) as z:
                for name in z.namelist():
                    if name.endswith(".xml") and ("document" in name or "slide" in name or "sheet" in name or "sharedStrings" in name):
                        try:
                            root = ElementTree.fromstring(z.read(name))
                            parts.extend(x.text or "" for x in root.iter() if x.text and x.text.strip())
                        except ElementTree.ParseError: pass
            return " ".join(parts)
        return ""

    def ingest_text(self, title, text, source_type="问答沉淀", source_url="", metadata=None, owner=""):
        if not isinstance(text, str) or len(text) > 200000: return {'success': False, 'message': '知识正文须为20万字以内文本'}
        metadata = metadata or {}
        if not isinstance(metadata, dict): return {'success': False, 'message': '知识权限元数据无效'}
        if any(not isinstance(metadata.get(k, ''), str) or len(metadata.get(k, '')) > 100 for k in ('department', 'project_id', 'confidentiality')): return {'success': False, 'message': '部门、项目与保密范围格式无效'}
        members = metadata.get('allowed_members', [])
        if not isinstance(members, list) or len(members) > 500 or any(not isinstance(x, str) or not 1 <= len(x) <= 100 for x in members): return {'success': False, 'message': '授权名单格式无效'}
        if not str(text or "").strip(): return {"success": False, "message": "内容不能为空"}
        asset_id = _id("knowledge")
        asset = {"id": asset_id, "title": title or "未命名知识资产", "source_type": source_type, "source_url": source_url,
                 "status": "待审核", "owner": owner, "metadata": metadata or {}, "version": 1,
                 "content_hash": hashlib.sha256(text.encode("utf-8")).hexdigest(), "created_at": _now(), "updated_at": _now()}
        duplicate = next((x for x in storage.get_all("knowledge_asset") if x.get("content_hash") == asset["content_hash"] and x.get("status") != "已归档"), None)
        if duplicate: return {"success": False, "message": "检测到重复知识资产", "duplicate_id": duplicate["id"]}
        storage.add_record("knowledge_asset", asset)
        chunks = [x.strip() for x in re.split(r"\n{2,}|(?<=[。！？.!?])\s+", text) if x.strip()]
        for index, chunk in enumerate(chunks or [text]):
            storage.add_record("knowledge_chunk", {"id": _id("chunk"), "asset_id": asset_id, "chunk_index": index,
                "content": chunk, "locator": {"paragraph": index + 1}, "keywords": self._tokens(chunk)[:20], "created_at": _now()})
        return {"success": True, "asset": asset, "chunks": len(chunks or [text])}

    def ingest_file(self, path, title="", source_type="内部资料", source_url="", metadata=None, owner=""):
        text = self._extract_file(path)
        if not text:
            return {"success": False, "message": "文件已保存，但当前解析器未提取到文本，请人工粘贴或补充内容", "status": "待解析"}
        return self.ingest_text(title or os.path.basename(path), text, source_type, source_url, metadata, owner)

    def ingest_url(self, url, title="", owner=""):
        parsed = urlparse(url)
        if parsed.scheme not in ("http", "https") or parsed.hostname in ("localhost", "127.0.0.1", "::1"):
            return {"success": False, "message": "仅允许公网 HTTP/HTTPS 链接"}
        try:
            req = Request(url, headers={"User-Agent": "WinnerKnowledgeBot/1.0"})
            raw = urlopen(req, timeout=15).read(2_000_000).decode("utf-8", errors="ignore")
            text = unescape(re.sub(r"<[^>]+>", " ", raw))
            return self.ingest_text(title or url, text, "网页链接", url, {}, owner)
        except Exception as exc: return {"success": False, "message": f"网页抓取失败：{exc}"}

    def can_read(self, asset, user, review=False):
        if not user:
            return False
        meta = asset.get('metadata') or {}
        owner = asset.get('owner') == user.username
        allowed = meta.get('allowed_members', [])
        if not isinstance(allowed, list):
            return False
        confidential = meta.get('confidentiality', '普通') not in ('普通', '公开', '')
        project = meta.get('project_id', '')
        project_members = []
        if project:
            record = storage.get('project', project) or {}
            project_members = record.get('member_ids', [])
            if not isinstance(project_members, list): project_members = []
            project_members = list(project_members) + [record.get('bound_leader', '')]
        if confidential or project:
            if not (owner or user.username in allowed or user.username in project_members): return False
        department = meta.get('department', '')
        if department and department != user.department and not owner and user.username not in allowed:
            if confidential or project or user.role not in ('副社长', '社长'): return False
        if review:
            return self.can_read(asset, user) or owner or user.role in ('部长', '副社长', '社长')
        if asset.get('status') != '已发布': return False
        try:
            if asset.get('effective_at') and datetime.fromisoformat(asset['effective_at']) > datetime.now(timezone.utc): return False
        except (ValueError, TypeError): return False
        return True

    def list_assets(self, status="", department="", user=None):
        rows = storage.get_all("knowledge_asset")
        if status: rows = [x for x in rows if x.get("status") == status]
        if department: rows = [x for x in rows if not x.get("metadata", {}).get("department") or x.get("metadata", {}).get("department") == department]
        if user is not None: rows = [x for x in rows if self.can_read(x, user, review=True)]
        return rows

    def transition(self, asset_id, status, operator, reason="", user=None):
        if user is not None and user.role not in ('部长', '副社长', '社长'):
            return {"success": False, "message": "知识发布与归档需管理层审核"}
        asset = storage.get("knowledge_asset", asset_id)
        allowed = {"待解析": {"待审核"}, "待审核": {"已发布", "已归档"}, "已发布": {"已归档"}, "已归档": set()}
        if not asset or status not in allowed.get(asset.get("status"), set()): return {"success": False, "message": "非法知识资产状态流转"}
        if user is not None and not self.can_read(asset, user, review=True): return {"success": False, "message": "无权审核该范围的知识资产"}
        if user is not None and user.role == '部长' and (not user.department or asset.get('metadata', {}).get('department') != user.department): return {"success": False, "message": "部长只能审核明确归属本部门的知识资产"}
        with storage._lock, closing(storage._connect()) as conn:
            conn.execute('BEGIN IMMEDIATE')
            try:
                current = conn.execute("SELECT payload FROM records WHERE object_type='knowledge_asset' AND id=?", (asset_id,)).fetchone()
                asset = json.loads(current[0]) if current else {}
                if status not in allowed.get(asset.get('status'), set()):
                    conn.rollback(); return {"success": False, "message": "资产状态已变化，请刷新"}
                previous_id = asset.get('supersedes', '')
                if status == '已发布' and previous_id:
                    prev = conn.execute("SELECT payload FROM records WHERE object_type='knowledge_asset' AND id=?", (previous_id,)).fetchone()
                    previous = json.loads(prev[0]) if prev else {}
                    if previous.get('status') != '已发布':
                        conn.rollback(); return {"success": False, "message": "原版本已变化，不能发布并行旧候选"}
                    previous.update(status='已归档', replaced_by=asset_id)
                    conn.execute("UPDATE records SET payload=?,status='已归档' WHERE object_type='knowledge_asset' AND id=?", (json.dumps(previous, ensure_ascii=False), previous_id))
                asset.update(status=status, reviewer=operator, review_reason=reason, updated_at=_now())
                if status == '已发布': asset['effective_at'] = datetime.now(timezone.utc).isoformat()
                conn.execute("UPDATE records SET payload=?,status=?,last_updated=? WHERE object_type='knowledge_asset' AND id=?", (json.dumps(asset, ensure_ascii=False), status, _now(), asset_id))
                conn.commit()
            except BaseException:
                conn.rollback(); raise
        return {"success": True, "status": status}

    def search(self, query, top_k=5, department="", user=None):
        q = self._tokens(query); chunks = []
        assets = {x["id"]: x for x in self.list_assets("已发布", department)}
        if user is not None: assets = {k: v for k, v in assets.items() if self.can_read(v, user)}
        else:
            # Background retrieval cannot silently receive project or confidential assets.
            assets = {k: v for k, v in assets.items() if not (v.get('metadata') or {}).get('project_id') and (v.get('metadata') or {}).get('confidentiality', '普通') in ('普通', '公开', '')}
        docs = [x for x in storage.get_all("knowledge_chunk") if x.get("asset_id") in assets]
        avg = sum(len(self._tokens(x.get("content", ""))) for x in docs) / max(1, len(docs)); df = {}
        for d in docs:
            for token in set(self._tokens(d.get("content", ""))): df[token] = df.get(token, 0) + 1
        for d in docs:
            tokens = self._tokens(d.get("content", "")); score = 0.0
            for token in set(q):
                tf = tokens.count(token); score += (tf * 2.2 / (tf + 1.2 * (0.75 + 0.25 * len(tokens) / max(1, avg)))) * math.log((len(docs) + 1) / (df.get(token, 0) + 1))
            # 轻量向量补充：字符/词集合余弦相似度，避免当前规模强依赖外部 embedding。
            overlap = len(set(q) & set(tokens)); score += 0.25 * overlap / max(1, len(set(q)))
            if score > 0: chunks.append({"id":d['id'], "chunk_id":d['id'], "score": round(score, 4), "content": d["content"], "locator": d.get("locator", {}), "asset": assets[d["asset_id"]]})
        return sorted(chunks, key=lambda x: x["score"], reverse=True)[:top_k]

    def revise(self, asset_id, text, source, user):
        asset = storage.get('knowledge_asset', asset_id)
        if not asset or not self.can_read(asset, user, review=True) or asset.get('status') != '已发布': return {'success': False, 'message': '无权修订该已发布资产'}
        if asset.get('owner') != user.username and user.role not in ('部长', '副社长', '社长'): return {'success': False, 'message': '仅作者或负责人可提交修订'}
        if not source.strip(): return {'success': False, 'message': '请填写修订依据'}
        result = self.ingest_text(asset['title'], text, asset.get('source_type', ''), asset.get('source_url', ''), dict(asset.get('metadata') or {}), user.username)
        if result.get('success'):
            new = result['asset']
            changes = dict(version=int(asset.get('version', 1))+1, supersedes=asset_id, revision_source=source, family_id=asset.get('family_id', asset_id))
            storage.update('knowledge_asset', new['id'], changes)
            new.update(changes)
        return result

    def citation(self, asset_id, chunk_id, user):
        if any(not isinstance(value,str) or not 0<len(value)<=100 for value in (asset_id,chunk_id)):
            return {'success':False,'message':'引用编号无效'}
        with storage._lock, closing(storage._connect()) as conn:
            conn.execute('BEGIN')
            asset_row=conn.execute("SELECT payload FROM records WHERE object_type='knowledge_asset' AND id=? AND status<>'已删除'",(asset_id,)).fetchone()
            chunk_row=conn.execute("SELECT payload FROM records WHERE object_type='knowledge_chunk' AND id=? AND status<>'已删除'",(chunk_id,)).fetchone()
            asset=json.loads(asset_row[0]) if asset_row else None
            chunk=json.loads(chunk_row[0]) if chunk_row else None
            if not asset or not chunk or chunk.get('asset_id')!=asset_id or not self.can_read(asset,user):
                return {'success':False,'message':'该引用已变化或当前不可访问，请重新检索'}
            return {'success':True,'data':dict(id=asset_id,chunk_id=chunk_id,title=asset.get('title',''),
                version=asset.get('version',1),effective_at=asset.get('effective_at','旧记录待核对'),
                locator=chunk.get('locator',{}),content=chunk.get('content',''),source=asset.get('source_url') or asset.get('source_type','内部资料'),
                content_hash=hashlib.sha256(chunk.get('content','').encode()).hexdigest())}

    def feedback(self, asset_id, comment, user, chunk_id=''):
        if not isinstance(chunk_id,str) or len(chunk_id)>100:return {'success':False,'message':'段落编号无效'}
        asset = storage.get('knowledge_asset', asset_id)
        if not asset or not self.can_read(asset, user): return {'success': False, 'message': '该资料不可访问'}
        if not isinstance(comment, str) or not 1 <= len(comment.strip()) <= 2000: return {'success': False, 'message': '请填写2000字内的问题与证据'}
        item = dict(id=_id('feedback'), asset_id=asset_id, version=asset.get('version', 1), owner=user.username, comment=comment.strip(), status='待处理', created_at=_now())
        if chunk_id:
            citation=self.citation(asset_id,chunk_id,user)
            if not citation['success']:return citation
            item.update(chunk_id=chunk_id,locator=citation['data']['locator'])
        storage.add_record('knowledge_feedback', item)
        return {'success': True, 'data': item}

    def key_metadata(self):
        rows = []
        for item in storage.get_all("api_key_record"):
            rows.append({k: item.get(k, "") for k in ("id", "provider", "purpose", "status", "created_by", "created_at", "last_used_at", "fingerprint", "scope")})
        return rows

    def add_key(self, provider, purpose, secret, creator, scope=None):
        if not secret: return {"success": False, "message": "密钥不能为空"}
        key_id = _id("key"); fingerprint = hashlib.sha256(secret.encode()).hexdigest()[:12]
        self.vault.save_secret(key_id, secret)
        item = {"id": key_id, "provider": provider, "purpose": purpose, "status": "active", "created_by": creator, "created_at": _now(), "last_used_at": "", "fingerprint": fingerprint, "scope": scope or "global"}
        storage.add_record("api_key_record", item)
        return {"success": True, "data": {k: item[k] for k in item if k != "secret"}}

    def revoke_key(self, key_id, operator):
        item = storage.get("api_key_record", key_id)
        if not item: return {"success": False, "message": "密钥不存在"}
        storage.update("api_key_record", key_id, {"status": "revoked", "revoked_by": operator, "revoked_at": _now()}); self.vault.delete_secret(key_id)
        return {"success": True}

    def get_active_key(self, provider, purpose=""):
        for item in self.key_metadata():
            if item["provider"] == provider and item["status"] == "active" and (not purpose or item["purpose"] == purpose):
                secret = self.vault.read_secret(item["id"])
                storage.update("api_key_record", item["id"], {"last_used_at": _now()})
                return secret
        return ""


knowledge_service = KnowledgeService()
