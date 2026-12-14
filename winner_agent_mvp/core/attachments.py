"""安全附件存储：随机文件名、类型/大小限制、对象关联和权限元数据。"""
import mimetypes
import os
import secrets
from pathlib import Path
from typing import Dict, Any

from .storage import storage
from .models import Asset

MAX_FILE_SIZE = 50 * 1024 * 1024
ALLOWED_EXTENSIONS = {
    ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx",
    ".png", ".jpg", ".jpeg", ".gif", ".mp4", ".mov", ".txt", ".md", ".csv",
}


class AttachmentManager:
    def __init__(self, root_dir: str = None, storage_backend=None):
        self.storage = storage_backend or storage
        data_root = root_dir or os.environ.get("WINNER_AGENT_ATTACHMENTS_DIR", os.path.join(os.path.dirname(self.storage.data_dir), "attachments"))
        self.root_dir = Path(data_root).resolve()
        self.root_dir.mkdir(parents=True, exist_ok=True)

    def _safe_extension(self, filename: str) -> str:
        ext = Path(filename or "").suffix.lower()
        if ext not in ALLOWED_EXTENSIONS:
            raise ValueError("不支持的文件类型")
        return ext

    def save(self, filename: str, content: bytes, owner: str, object_type: str = "", object_id: str = "") -> Dict[str, Any]:
        if not filename or not content:
            raise ValueError("文件不能为空")
        if len(content) > MAX_FILE_SIZE:
            raise ValueError("文件大小不能超过50MB")
        ext = self._safe_extension(filename)
        stored_name = f"{secrets.token_hex(16)}{ext}"
        target = (self.root_dir / stored_name).resolve()
        if self.root_dir not in target.parents:
            raise ValueError("非法文件路径")
        with open(target, "xb") as f:
            f.write(content)
        record = Asset(
            name=os.path.basename(filename)[:255], category="项目材料",
            owner=owner, version="V1.0", permission="登录成员",
            linked_object_type=object_type, linked_object_id=object_id,
            file_path=stored_name, tags=[mimetypes.guess_type(filename)[0] or "application/octet-stream"],
        )
        try:
            self.storage.add(record)
        except Exception:
            target.unlink(missing_ok=True)
            raise
        return record.to_dict()

    def resolve(self, asset: Dict[str, Any]) -> Path:
        target = (self.root_dir / str(asset.get("file_path", ""))).resolve()
        if self.root_dir not in target.parents or not target.is_file():
            raise FileNotFoundError("附件不存在")
        return target

    def delete(self, asset: Dict[str, Any]):
        target = self.resolve(asset)
        target.unlink()
        self.storage.delete("asset", asset["id"])


attachment_manager = AttachmentManager()
