#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
Winner 青创社管理层助理 Agent - 数据备份模块
版本: V1.4.1
功能: 本地数据备份、手动备份、自动备份、备份列表、恢复备份
"""

import json
import os
import time
import shutil
import hashlib
from pathlib import Path
from datetime import datetime
from typing import List, Dict, Any, Optional


class BackupManager:
    """数据备份管理器"""

    def __init__(self, data_dir: str = None, backup_dir: str = None, config_dir: str = None):
        self.data_dir = data_dir or os.environ.get("WINNER_AGENT_DATA_DIR",
                                                     os.path.join(os.getcwd(), "data"))
        self.backup_dir = backup_dir or os.environ.get(
            "WINNER_AGENT_BACKUP_DIR", os.path.join(os.getcwd(), "backups"))
        self.config_dir = config_dir or os.environ.get(
            "WINNER_AGENT_CONFIG_DIR", os.path.join(os.getcwd(), "config"))
        os.makedirs(self.backup_dir, exist_ok=True)

        # 需要备份的文件列表
        self.backup_files = [
            "winner_club.db",
            "invite_codes.json",
            "projects.json",
            "competitions.json",
            "tickets.json",
            "tasks.json",
            "decisions.json",
            "members.json",
            "users.json",
            "audit_logs.json",
            "point_accounts.json",
            "point_logs.json",
            "gate_requests.json",
            "ai_usage.json",
            "cooperations.json",
        ]

    def _safe_backup_path(self, backup_name: str) -> str:
        if not backup_name or Path(backup_name).name != backup_name or backup_name in {".", ".."}:
            raise ValueError("非法备份名称")
        root = Path(self.backup_dir).resolve()
        target = (root / backup_name).resolve()
        if root not in target.parents:
            raise ValueError("非法备份路径")
        return str(target)

    def create_backup(self, backup_name: str = "", note: str = "") -> Dict[str, Any]:
        """
        创建数据备份

        Args:
            backup_name: 备份名称（可选，默认自动生成）
            note: 备份备注

        Returns:
            备份信息字典
        """
        timestamp = datetime.now().strftime("%Y%m%d_%H%M%S")
        if not backup_name:
            backup_name = f"backup_{timestamp}"

        backup_path = self._safe_backup_path(backup_name)
        os.makedirs(backup_path, exist_ok=True)

        backed_up_files = []
        checksums = {}
        for filename in self.backup_files:
            src = os.path.join(self.data_dir, filename)
            if os.path.exists(src):
                dst = os.path.join(backup_path, filename)
                shutil.copy2(src, dst)
                backed_up_files.append(filename)
                with open(dst, "rb") as copied:
                    checksums[filename] = hashlib.sha256(copied.read()).hexdigest()

        attachments_dir = os.path.join(os.path.dirname(self.data_dir), "attachments")
        if os.path.isdir(attachments_dir):
            shutil.copytree(attachments_dir, os.path.join(backup_path, "attachments"), dirs_exist_ok=True)
            for root, _, files in os.walk(os.path.join(backup_path, "attachments")):
                for filename in files:
                    copied_path = os.path.join(root, filename)
                    relative = os.path.relpath(copied_path, backup_path).replace("\\", "/")
                    with open(copied_path, "rb") as copied:
                        checksums[relative] = hashlib.sha256(copied.read()).hexdigest()

        access_control = os.path.join(self.config_dir, "access_control.json")
        if os.path.isfile(access_control):
            config_backup_dir = os.path.join(backup_path, "config")
            os.makedirs(config_backup_dir, exist_ok=True)
            config_copy = os.path.join(config_backup_dir, "access_control.json")
            shutil.copy2(access_control, config_copy)
            with open(config_copy, "rb") as copied:
                checksums["config/access_control.json"] = hashlib.sha256(copied.read()).hexdigest()

        # 保存备份元数据
        metadata = {
            "backup_id": f"BK-{int(time.time())}",
            "backup_name": backup_name,
            "created_at": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
            "timestamp": timestamp,
            "note": note,
            "files_count": len(backed_up_files),
            "files": backed_up_files,
            "checksums": checksums,
            "data_dir": self.data_dir,
            "backup_path": backup_path,
        }

        metadata_path = os.path.join(backup_path, "_metadata.json")
        with open(metadata_path, "w", encoding="utf-8") as f:
            json.dump(metadata, f, ensure_ascii=False, indent=2)

        return {
            "success": True,
            "message": f"备份成功：{backup_name}（{len(backed_up_files)}个文件）",
            "backup": metadata,
        }

    def list_backups(self) -> List[Dict[str, Any]]:
        """列出所有备份"""
        backups = []
        if not os.path.exists(self.backup_dir):
            return backups

        for name in sorted(os.listdir(self.backup_dir), reverse=True):
            backup_path = os.path.join(self.backup_dir, name)
            if not os.path.isdir(backup_path):
                continue

            metadata_path = os.path.join(backup_path, "_metadata.json")
            if os.path.exists(metadata_path):
                try:
                    with open(metadata_path, "r", encoding="utf-8") as f:
                        metadata = json.load(f)
                    backups.append(metadata)
                except:
                    pass
            else:
                # 没有元数据的备份，自动生成基本信息
                backups.append({
                    "backup_name": name,
                    "created_at": "未知",
                    "files_count": len([f for f in os.listdir(backup_path) if f != "_metadata.json"]),
                    "backup_path": backup_path,
                })

        return backups

    def get_backup(self, backup_name: str) -> Optional[Dict[str, Any]]:
        """获取单个备份信息"""
        backup_path = self._safe_backup_path(backup_name)
        metadata_path = os.path.join(backup_path, "_metadata.json")
        if os.path.exists(metadata_path):
            with open(metadata_path, "r", encoding="utf-8") as f:
                return json.load(f)
        return None

    def restore_backup(self, backup_name: str, confirm: bool = False) -> Dict[str, Any]:
        """
        从备份恢复数据

        Args:
            backup_name: 备份名称
            confirm: 是否确认恢复（必须为True才会执行）

        Returns:
            恢复结果
        """
        if not confirm:
            return {"success": False, "message": "恢复操作需要确认，请设置confirm=True"}

        try:
            backup_path = self._safe_backup_path(backup_name)
        except ValueError as exc:
            return {"success": False, "message": str(exc)}
        if not os.path.exists(backup_path):
            return {"success": False, "message": f"备份不存在：{backup_name}"}

        metadata = self.get_backup(backup_name) or {}
        for filename, expected in metadata.get("checksums", {}).items():
            candidate = os.path.join(backup_path, filename)
            if os.path.isfile(candidate):
                with open(candidate, "rb") as source:
                    actual = hashlib.sha256(source.read()).hexdigest()
                if actual != expected:
                    return {"success": False, "message": f"备份校验失败：{filename}"}

        # 先创建当前数据的紧急备份
        emergency_backup = self.create_backup(
            backup_name=f"emergency_before_restore_{datetime.now().strftime('%Y%m%d_%H%M%S')}",
            note="恢复前自动创建的紧急备份"
        )

        restored_files = []
        for filename in self.backup_files:
            src = os.path.join(backup_path, filename)
            if os.path.exists(src):
                dst = os.path.join(self.data_dir, filename)
                shutil.copy2(src, dst)
                restored_files.append(filename)

        backed_up_attachments = os.path.join(backup_path, "attachments")
        target_attachments = os.path.join(os.path.dirname(self.data_dir), "attachments")
        if os.path.isdir(backed_up_attachments):
            os.makedirs(target_attachments, exist_ok=True)
            for filename in os.listdir(backed_up_attachments):
                src = os.path.join(backed_up_attachments, filename)
                dst = os.path.join(target_attachments, filename)
                if os.path.isfile(src):
                    shutil.copy2(src, dst)
            restored_files.append("attachments")

        backed_up_access = os.path.join(backup_path, "config", "access_control.json")
        if os.path.isfile(backed_up_access):
            os.makedirs(self.config_dir, exist_ok=True)
            shutil.copy2(backed_up_access, os.path.join(self.config_dir, "access_control.json"))
            restored_files.append("config/access_control.json")

        return {
            "success": True,
            "message": f"恢复成功：{len(restored_files)}个文件已恢复",
            "restored_files": restored_files,
            "emergency_backup": emergency_backup.get("backup", {}),
        }

    def delete_backup(self, backup_name: str) -> Dict[str, Any]:
        """删除备份"""
        try:
            backup_path = self._safe_backup_path(backup_name)
        except ValueError as exc:
            return {"success": False, "message": str(exc)}
        if not os.path.exists(backup_path):
            return {"success": False, "message": f"备份不存在：{backup_name}"}

        shutil.rmtree(backup_path)
        return {"success": True, "message": f"备份已删除：{backup_name}"}

    def get_backup_stats(self) -> Dict[str, Any]:
        """获取备份统计"""
        backups = self.list_backups()
        total_size = 0
        for backup in backups:
            backup_path = backup.get("backup_path", "")
            if os.path.exists(backup_path):
                for root, dirs, files in os.walk(backup_path):
                    for f in files:
                        fp = os.path.join(root, f)
                        total_size += os.path.getsize(fp)

        return {
            "total_backups": len(backups),
            "total_size_mb": round(total_size / (1024 * 1024), 2),
            "latest_backup": backups[0] if backups else None,
            "oldest_backup": backups[-1] if backups else None,
        }

    def cleanup_old_backups(self, keep_count: int = 10) -> Dict[str, Any]:
        """清理旧备份，只保留最近的N个"""
        backups = self.list_backups()
        if len(backups) <= keep_count:
            return {"success": True, "message": f"备份数量({len(backups)})未超过保留数({keep_count})，无需清理"}

        deleted = []
        for backup in backups[keep_count:]:
            name = backup.get("backup_name", "")
            if name:
                self.delete_backup(name)
                deleted.append(name)

        return {
            "success": True,
            "message": f"已清理{len(deleted)}个旧备份",
            "deleted": deleted,
        }


# 全局实例
backup_manager = BackupManager()
