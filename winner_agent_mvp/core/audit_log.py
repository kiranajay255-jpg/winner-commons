#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
Winner 青创社管理层助理 Agent - 操作日志审计模块
版本: V1.3
功能: 记录所有关键操作，支持查询、统计、导出
"""

import json
import os
from .storage import Storage
import time
from datetime import datetime, timedelta
from typing import List, Dict, Any, Optional


class AuditLogger:
    """操作日志审计器"""

    # 操作类型枚举
    ACTION_CREATE = "创建"
    ACTION_UPDATE = "修改"
    ACTION_DELETE = "删除"
    ACTION_STATUS_CHANGE = "状态变更"
    ACTION_APPROVE = "审批"
    ACTION_REJECT = "驳回"
    ACTION_EXPORT = "导出"
    ACTION_IMPORT = "导入"
    ACTION_AI_CALL = "AI调用"
    ACTION_LOGIN = "登录"
    ACTION_OTHER = "其他"

    # 日志级别
    LEVEL_INFO = "INFO"
    LEVEL_WARN = "WARN"
    LEVEL_ERROR = "ERROR"

    def __init__(self):
        # 日志目录：优先环境变量，其次当前工作目录（确保打包后可写）
        self.log_dir = os.environ.get("WINNER_AGENT_DATA_DIR", os.path.join(os.getcwd(), "data"))
        self.storage = Storage(self.log_dir)
        self.log_file = os.path.join(self.log_dir, "audit_logs.json")
        self.logs = self._load_logs()
        self.max_logs = 10000  # 最多保留10000条

    def _load_logs(self) -> List[Dict]:
        """加载日志"""
        try:
            return self.storage.load_blob("audit_logs", [], self.log_file)
        except Exception:
            pass
        return []

    def _save_logs(self):
        """保存日志"""
        try:
            os.makedirs(self.log_dir, exist_ok=True)
            # 超过最大条数时，只保留最新的
            if len(self.logs) > self.max_logs:
                self.logs = self.logs[-self.max_logs:]
            self.storage.save_blob("audit_logs", self.logs)
        except Exception as e:
            print(f"保存审计日志失败: {e}")

    def log(self, action: str, target_type: str, target_id: str = "",
            target_name: str = "", operator: str = "系统",
            details: str = "", level: str = LEVEL_INFO,
            ip: str = "") -> Dict:
        """
        记录一条操作日志

        Args:
            action: 操作类型（创建/修改/删除/状态变更/审批等）
            target_type: 操作对象类型（项目/赛事/工单/任务/决策/成员/内容等）
            target_id: 操作对象ID
            target_name: 操作对象名称
            operator: 操作人
            details: 操作详情（修改了哪些字段等）
            level: 日志级别（INFO/WARN/ERROR）
            ip: 操作者IP

        Returns:
            记录的日志条目
        """
        entry = {
            "id": f"LOG-{int(time.time() * 1000)}-{len(self.logs) % 10000:04d}",
            "timestamp": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
            "timestamp_unix": time.time(),
            "action": action,
            "target_type": target_type,
            "target_id": target_id,
            "target_name": target_name,
            "operator": operator,
            "details": details,
            "level": level,
            "ip": ip
        }
        self.logs.append(entry)
        self._save_logs()
        return entry

    # ========== 便捷方法 ==========

    def log_create(self, target_type: str, target_id: str, target_name: str,
                   operator: str = "系统", details: str = "") -> Dict:
        """记录创建操作"""
        return self.log(self.ACTION_CREATE, target_type, target_id, target_name,
                        operator, details or f"创建{target_type}: {target_name}")

    def log_update(self, target_type: str, target_id: str, target_name: str,
                   operator: str = "系统", changes: str = "") -> Dict:
        """记录修改操作"""
        return self.log(self.ACTION_UPDATE, target_type, target_id, target_name,
                        operator, changes or f"修改{target_type}: {target_name}")

    def log_delete(self, target_type: str, target_id: str, target_name: str,
                   operator: str = "系统") -> Dict:
        """记录删除操作"""
        return self.log(self.ACTION_DELETE, target_type, target_id, target_name,
                        operator, f"删除{target_type}: {target_name}", level=self.LEVEL_WARN)

    def log_status_change(self, target_type: str, target_id: str, target_name: str,
                           old_status: str, new_status: str, operator: str = "系统") -> Dict:
        """记录状态变更"""
        return self.log(self.ACTION_STATUS_CHANGE, target_type, target_id, target_name,
                        operator, f"状态变更: {old_status} → {new_status}")

    def log_approve(self, target_type: str, target_id: str, target_name: str,
                     gate_id: str, operator: str = "") -> Dict:
        """记录审批操作"""
        return self.log(self.ACTION_APPROVE, target_type, target_id, target_name,
                        operator, f"闸门{gate_id}审批通过: {target_name}")

    def log_ai_call(self, function_name: str, prompt_summary: str = "",
                     operator: str = "系统", tokens_used: int = 0) -> Dict:
        """记录AI调用"""
        details = f"AI功能: {function_name}"
        if tokens_used:
            details += f", 消耗Token: {tokens_used}"
        if prompt_summary:
            details += f", 内容: {prompt_summary[:50]}"
        return self.log(self.ACTION_AI_CALL, "AI服务", "", function_name,
                        operator, details)

    def log_import(self, target_type: str, count: int, operator: str = "系统",
                   filename: str = "") -> Dict:
        """记录批量导入"""
        return self.log(self.ACTION_IMPORT, target_type, "", "",
                        operator, f"从{filename or '文件'}导入{count}条{target_type}数据")

    # ========== 查询方法 ==========

    def query(self, operator: str = "", action: str = "", target_type: str = "",
              start_date: str = "", end_date: str = "", level: str = "",
              limit: int = 100) -> List[Dict]:
        """
        查询操作日志

        Args:
            operator: 操作人筛选
            action: 操作类型筛选
            target_type: 对象类型筛选
            start_date: 开始日期（YYYY-MM-DD）
            end_date: 结束日期（YYYY-MM-DD）
            level: 日志级别筛选
            limit: 返回条数限制

        Returns:
            符合条件的日志列表（按时间倒序）
        """
        results = []
        for log in reversed(self.logs):
            if operator and log.get("operator") != operator:
                continue
            if action and log.get("action") != action:
                continue
            if target_type and log.get("target_type") != target_type:
                continue
            if level and log.get("level") != level:
                continue
            if start_date:
                if log.get("timestamp", "") < start_date:
                    continue
            if end_date:
                if log.get("timestamp", "") > end_date + " 23:59:59":
                    continue
            results.append(log)
            if len(results) >= limit:
                break
        return results

    def get_stats(self) -> Dict:
        """获取日志统计信息"""
        total = len(self.logs)
        today = datetime.now().strftime("%Y-%m-%d")
        today_logs = [l for l in self.logs if l.get("timestamp", "").startswith(today)]

        # 按操作类型统计
        by_action = {}
        by_target = {}
        by_operator = {}
        by_level = {}

        for log in self.logs:
            action = log.get("action", "未知")
            target = log.get("target_type", "未知")
            operator = log.get("operator", "未知")
            level = log.get("level", "INFO")

            by_action[action] = by_action.get(action, 0) + 1
            by_target[target] = by_target.get(target, 0) + 1
            by_operator[operator] = by_operator.get(operator, 0) + 1
            by_level[level] = by_level.get(level, 0) + 1

        return {
            "total": total,
            "today_count": len(today_logs),
            "by_action": by_action,
            "by_target": by_target,
            "by_operator": by_operator,
            "by_level": by_level,
            "latest_log": self.logs[-1] if self.logs else None,
            "earliest_log": self.logs[0] if self.logs else None
        }

    def get_recent(self, limit: int = 20) -> List[Dict]:
        """获取最近的日志"""
        return list(reversed(self.logs[-limit:]))

    def export_logs(self, filepath: str = "", start_date: str = "",
                     end_date: str = "") -> str:
        """导出日志为JSON文件"""
        if not filepath:
            filepath = os.path.join(self.log_dir, f"audit_export_{datetime.now().strftime('%Y%m%d_%H%M%S')}.json")

        logs = self.query(start_date=start_date, end_date=end_date, limit=100000)
        with open(filepath, "w", encoding="utf-8") as f:
            json.dump({
                "export_time": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
                "total": len(logs),
                "logs": logs
            }, f, ensure_ascii=False, indent=2)
        return filepath

    def clear_old_logs(self, days: int = 90) -> int:
        """清理指定天数之前的旧日志"""
        cutoff = (datetime.now() - timedelta(days=days)).strftime("%Y-%m-%d")
        original_count = len(self.logs)
        self.logs = [l for l in self.logs if l.get("timestamp", "") >= cutoff]
        removed = original_count - len(self.logs)
        if removed > 0:
            self._save_logs()
        return removed


# 全局实例
audit_logger = AuditLogger()
