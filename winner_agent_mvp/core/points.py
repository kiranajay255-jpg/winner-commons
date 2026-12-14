#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
Winner 青创社管理层助理 Agent - 积分账户系统
版本: V1.4
功能: 成员积分账户、积分变动记录、等级体系、排行榜
"""

import json
import os
import time
from datetime import datetime
from typing import Optional, Dict, List, Any
from .storage import Storage


# ========== 积分等级定义 ==========
LEVELS = [
    {"level": 1, "name": "新锐成员", "min_points": 0, "max_points": 99,
     "privileges": ["基础权益", "可参与项目和活动"]},
    {"level": 2, "name": "活跃成员", "min_points": 100, "max_points": 299,
     "privileges": ["优先报名热门活动", "优先获取资料"]},
    {"level": 3, "name": "骨干成员", "min_points": 300, "max_points": 599,
     "privileges": ["可申请担任项目负责人", "可发起活动", "可申请培训经费"]},
    {"level": 4, "name": "核心成员", "min_points": 600, "max_points": 999,
     "privileges": ["资源倾斜", "评优优先", "导师1v1指导", "可竞选部长"]},
    {"level": 5, "name": "功勋成员", "min_points": 1000, "max_points": 999999,
     "privileges": ["终身荣誉", "载入社团史册", "公司优先录用/合伙人资格", "专属徽章"]},
]

# ========== 积分类型定义 ==========
POINT_TYPES = {
    # 项目贡献（40%）
    "project_leader": {"category": "项目贡献", "name": "项目负责人", "min": 50, "max": 120, "need_approval": True},
    "project_core": {"category": "项目贡献", "name": "项目核心成员", "min": 20, "max": 50, "need_approval": True},
    "project_member": {"category": "项目贡献", "name": "项目参与成员", "min": 5, "max": 20, "need_approval": True},
    "competition_national": {"category": "项目贡献", "name": "国家级赛事获奖", "min": 100, "max": 200, "need_approval": True},
    "competition_provincial": {"category": "项目贡献", "name": "省级赛事获奖", "min": 50, "max": 100, "need_approval": True},
    "competition_school": {"category": "项目贡献", "name": "校级赛事获奖", "min": 20, "max": 50, "need_approval": True},

    # 活动参与（20%）
    "event_organizer": {"category": "活动参与", "name": "活动组织者", "min": 15, "max": 50, "need_approval": True},
    "event_participant": {"category": "活动参与", "name": "活动参与者", "min": 3, "max": 10, "need_approval": False},

    # 技能提升（20%）
    "knowledge_share": {"category": "技能提升", "name": "知识分享/培训主讲", "min": 15, "max": 30, "need_approval": True},
    "training_attend": {"category": "技能提升", "name": "培训/讲座参与", "min": 3, "max": 5, "need_approval": False},
    "tutorial_write": {"category": "技能提升", "name": "撰写教程/文档/模板", "min": 10, "max": 25, "need_approval": True},
    "mentor": {"category": "技能提升", "name": "担任新成员导师", "min": 10, "max": 20, "need_approval": True},

    # 团队协作（20%）
    "cross_dept": {"category": "团队协作", "name": "跨部门协作（牵头）", "min": 10, "max": 20, "need_approval": True},
    "help_others": {"category": "团队协作", "name": "帮助他人解决问题", "min": 3, "max": 10, "need_approval": True},
    "system_build": {"category": "团队协作", "name": "制度建设/流程优化提案", "min": 10, "max": 30, "need_approval": True},
    "monthly_star": {"category": "团队协作", "name": "月度优秀贡献", "min": 20, "max": 20, "need_approval": True},
}


class PointAccount:
    """积分账户"""

    def __init__(self, member_id: str = "", member_name: str = "",
                 balance: int = 0, total_earned: int = 0,
                 level: int = 1, created_at: str = "", last_updated: str = ""):
        self.member_id = member_id
        self.member_name = member_name
        self.balance = balance  # 当前积分（可用于兑换）
        self.total_earned = total_earned  # 累计获得积分（不清零，用于等级计算）
        self.level = level
        self.created_at = created_at or datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        self.last_updated = last_updated or self.created_at

    def to_dict(self) -> Dict:
        return {
            "member_id": self.member_id,
            "member_name": self.member_name,
            "balance": self.balance,
            "total_earned": self.total_earned,
            "level": self.level,
            "level_name": get_level_name(self.total_earned),
            "created_at": self.created_at,
            "last_updated": self.last_updated,
        }

    @classmethod
    def from_dict(cls, data: Dict) -> "PointAccount":
        return cls(
            member_id=data.get("member_id", ""),
            member_name=data.get("member_name", ""),
            balance=data.get("balance", 0),
            total_earned=data.get("total_earned", 0),
            level=data.get("level", 1),
            created_at=data.get("created_at", ""),
            last_updated=data.get("last_updated", ""),
        )


class PointLog:
    """积分变动记录"""

    def __init__(self, log_id: str = "", member_id: str = "", member_name: str = "",
                 amount: int = 0, point_type: str = "", category: str = "",
                 type_name: str = "", source: str = "", description: str = "",
                 status: str = "confirmed",  # pending/confirmed/rejected
                 applicant: str = "", approver: str = "",
                 created_at: str = "", confirmed_at: str = ""):
        self.log_id = log_id
        self.member_id = member_id
        self.member_name = member_name
        self.amount = amount
        self.point_type = point_type
        self.category = category
        self.type_name = type_name
        self.source = source  # 关联项目/活动ID
        self.description = description
        self.status = status
        self.applicant = applicant
        self.approver = approver
        self.created_at = created_at or datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        self.confirmed_at = confirmed_at

    def to_dict(self) -> Dict:
        return {
            "log_id": self.log_id,
            "member_id": self.member_id,
            "member_name": self.member_name,
            "amount": self.amount,
            "point_type": self.point_type,
            "category": self.category,
            "type_name": self.type_name,
            "source": self.source,
            "description": self.description,
            "status": self.status,
            "applicant": self.applicant,
            "approver": self.approver,
            "created_at": self.created_at,
            "confirmed_at": self.confirmed_at,
        }

    @classmethod
    def from_dict(cls, data: Dict) -> "PointLog":
        return cls(
            log_id=data.get("log_id", ""),
            member_id=data.get("member_id", ""),
            member_name=data.get("member_name", ""),
            amount=data.get("amount", 0),
            point_type=data.get("point_type", ""),
            category=data.get("category", ""),
            type_name=data.get("type_name", ""),
            source=data.get("source", ""),
            description=data.get("description", ""),
            status=data.get("status", "confirmed"),
            applicant=data.get("applicant", ""),
            approver=data.get("approver", ""),
            created_at=data.get("created_at", ""),
            confirmed_at=data.get("confirmed_at", ""),
        )


def get_level_name(points: int) -> str:
    """根据积分获取等级名称"""
    for level in LEVELS:
        if level["min_points"] <= points <= level["max_points"]:
            return level["name"]
    return LEVELS[-1]["name"]


def get_level_info(points: int) -> Dict:
    """根据积分获取完整等级信息"""
    for level in LEVELS:
        if level["min_points"] <= points <= level["max_points"]:
            next_level = LEVELS[level["level"]] if level["level"] < len(LEVELS) else None
            progress = 0
            if next_level:
                progress = int((points - level["min_points"]) / (next_level["min_points"] - level["min_points"]) * 100)
                progress = min(100, max(0, progress))
            return {
                "level": level["level"],
                "name": level["name"],
                "min_points": level["min_points"],
                "max_points": level["max_points"],
                "privileges": level["privileges"],
                "next_level": next_level["name"] if next_level else None,
                "next_level_points": next_level["min_points"] if next_level else None,
                "progress": progress,
            }
    return LEVELS[-1]


class PointsManager:
    """积分管理器"""

    def __init__(self, data_dir: str = None):
        self.data_dir = data_dir or os.environ.get("WINNER_AGENT_DATA_DIR",
                                                     os.path.join(os.getcwd(), "data"))
        self.storage = Storage(self.data_dir)
        self.accounts_file = os.path.join(self.data_dir, "point_accounts.json")
        self.logs_file = os.path.join(self.data_dir, "point_logs.json")
        self.accounts: Dict[str, PointAccount] = {}  # member_id -> account
        self.logs: List[PointLog] = []
        self._load()

    def _load(self):
        """加载数据"""
        try:
            os.makedirs(self.data_dir, exist_ok=True)
            data = self.storage.load_blob("point_accounts", {}, self.accounts_file)
            self.accounts = {mid: PointAccount.from_dict(ad) for mid, ad in data.items()}
        except Exception as e:
            print(f"加载积分账户失败: {e}")

        try:
            data = self.storage.load_blob("point_logs", [], self.logs_file)
            self.logs = [PointLog.from_dict(ld) for ld in data]
        except Exception as e:
            print(f"加载积分日志失败: {e}")

    def _save_accounts(self):
        """保存积分账户"""
        try:
            os.makedirs(self.data_dir, exist_ok=True)
            data = {mid: acc.to_dict() for mid, acc in self.accounts.items()}
            self.storage.save_blob("point_accounts", data)
        except Exception as e:
            print(f"保存积分账户失败: {e}")

    def _save_logs(self):
        """保存积分日志"""
        try:
            os.makedirs(self.data_dir, exist_ok=True)
            # 最多保留10000条
            logs_to_save = self.logs[-10000:] if len(self.logs) > 10000 else self.logs
            data = [log.to_dict() for log in logs_to_save]
            self.storage.save_blob("point_logs", data)
        except Exception as e:
            print(f"保存积分日志失败: {e}")

    def get_or_create_account(self, member_id: str, member_name: str = "") -> PointAccount:
        """获取或创建积分账户"""
        if member_id not in self.accounts:
            account = PointAccount(member_id=member_id, member_name=member_name or member_id)
            self.accounts[member_id] = account
            self._save_accounts()
        return self.accounts[member_id]

    def get_account(self, member_id: str) -> Optional[PointAccount]:
        """获取积分账户"""
        return self.accounts.get(member_id)

    def add_points(self, member_id: str, amount: int, point_type: str,
                    member_name: str = "", source: str = "", description: str = "",
                    applicant: str = "系统", need_approval: bool = False) -> Dict[str, Any]:
        """
        增加积分

        Args:
            member_id: 成员ID
            amount: 积分数量
            point_type: 积分类型（对应POINT_TYPES的key）
            member_name: 成员姓名
            source: 关联来源（项目ID/活动ID）
            description: 描述
            applicant: 申请人
            need_approval: 是否需要审核

        Returns:
            {"success": bool, "message": str, "log_id": str, "status": str}
        """
        if amount <= 0:
            return {"success": False, "message": "积分数量必须大于0"}

        type_info = POINT_TYPES.get(point_type)
        if not type_info:
            return {"success": False, "message": f"未知积分类型: {point_type}"}

        # 检查积分范围
        if amount < type_info["min"] or amount > type_info["max"]:
            return {"success": False,
                    "message": f"积分数量超出范围（{type_info['min']}-{type_info['max']}）"}

        # 是否需要审核
        actual_need_approval = need_approval or type_info.get("need_approval", False)

        account = self.get_or_create_account(member_id, member_name)

        log_id = f"PT-{int(time.time() * 1000)}-{len(self.logs) % 10000:04d}"
        log = PointLog(
            log_id=log_id,
            member_id=member_id,
            member_name=member_name or account.member_name,
            amount=amount,
            point_type=point_type,
            category=type_info["category"],
            type_name=type_info["name"],
            source=source,
            description=description,
            status="pending" if actual_need_approval else "confirmed",
            applicant=applicant,
            confirmed_at=None if actual_need_approval else datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        )
        self.logs.append(log)

        if actual_need_approval:
            # 需要审核，暂不加积分
            self._save_logs()
            return {"success": True, "message": "积分申请已提交，等待审核",
                    "log_id": log_id, "status": "pending"}
        else:
            # 直接确认，加积分
            self._apply_log(log)
            return {"success": True, "message": f"积分增加成功：+{amount}",
                    "log_id": log_id, "status": "confirmed"}

    def _apply_log(self, log: PointLog):
        """应用一条积分记录（增加积分到账户）"""
        account = self.get_or_create_account(log.member_id, log.member_name)
        account.balance += log.amount
        account.total_earned += log.amount
        account.level = get_level_info(account.total_earned)["level"]
        account.last_updated = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        account.member_name = log.member_name or account.member_name
        self._save_accounts()

    def approve_log(self, log_id: str, approver: str = "管理员",
                    approved: bool = True, comment: str = "") -> Dict[str, Any]:
        """审核积分申请"""
        for log in self.logs:
            if log.log_id == log_id:
                if log.status != "pending":
                    return {"success": False, "message": f"该记录状态为{log.status}，无需审核"}

                log.approver = approver
                log.confirmed_at = datetime.now().strftime("%Y-%m-%d %H:%M:%S")

                if approved:
                    log.status = "confirmed"
                    self._apply_log(log)
                    message = f"审核通过，积分+{log.amount}"
                else:
                    log.status = "rejected"
                    log.description = (log.description or "") + f"（审核拒绝：{comment}）"
                    message = "审核已拒绝"

                self._save_logs()
                return {"success": True, "message": message, "log_id": log_id}

        return {"success": False, "message": "记录不存在"}

    def deduct_points(self, member_id: str, amount: int, reason: str,
                       operator: str = "管理员") -> Dict[str, Any]:
        """扣减积分（用于兑换奖励或违规扣分）"""
        account = self.get_account(member_id)
        if not account:
            return {"success": False, "message": "积分账户不存在"}
        if account.balance < amount:
            return {"success": False, "message": f"积分不足（当前{account.balance}，需{amount}）"}

        account.balance -= amount
        account.last_updated = datetime.now().strftime("%Y-%m-%d %H:%M:%S")

        log_id = f"PT-{int(time.time() * 1000)}-{len(self.logs) % 10000:04d}"
        log = PointLog(
            log_id=log_id,
            member_id=member_id,
            member_name=account.member_name,
            amount=-amount,
            point_type="deduct",
            category="积分扣减",
            type_name=reason,
            description=reason,
            status="confirmed",
            applicant=operator,
            approver=operator,
            confirmed_at=datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        )
        self.logs.append(log)
        self._save_accounts()
        self._save_logs()

        return {"success": True, "message": f"积分扣减成功：-{amount}，剩余{account.balance}", "log_id": log_id, "status": "confirmed"}

    def refund_points(self, member_id: str, amount: int, reason: str,
                      operator: str = "管理员", source: str = "") -> Dict[str, Any]:
        """商城退款/补发使用独立不可变流水，只恢复余额，不虚增累计获得积分。"""
        if amount <= 0 or not reason:
            return {"success": False, "message": "退款积分和原因不能为空"}
        account = self.get_or_create_account(member_id)
        account.balance += amount
        account.last_updated = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        log_id = f"PT-{int(time.time() * 1000)}-{len(self.logs) % 10000:04d}"
        log = PointLog(log_id=log_id, member_id=member_id, member_name=account.member_name,
                       amount=amount, point_type="mall_refund", category="商城调整",
                       type_name="商城退款/补发", source=source, description=reason,
                       status="confirmed", applicant=operator, approver=operator,
                       confirmed_at=datetime.now().strftime("%Y-%m-%d %H:%M:%S"))
        self.logs.append(log)
        self._save_accounts(); self._save_logs()
        return {"success": True, "log_id": log_id, "status": "confirmed"}

    def get_member_logs(self, member_id: str, limit: int = 50,
                        status: str = None) -> List[Dict]:
        """获取成员积分变动记录"""
        logs = [log for log in self.logs if log.member_id == member_id]
        if status:
            logs = [log for log in logs if log.status == status]
        logs = sorted(logs, key=lambda x: x.created_at, reverse=True)
        return [log.to_dict() for log in logs[:limit]]

    def get_pending_logs(self, limit: int = 50) -> List[Dict]:
        """获取待审核的积分申请"""
        pending = [log for log in self.logs if log.status == "pending"]
        pending = sorted(pending, key=lambda x: x.created_at, reverse=True)
        return [log.to_dict() for log in pending[:limit]]

    def get_leaderboard(self, scope: str = "total", department: str = None,
                        limit: int = 20) -> List[Dict]:
        """
        获取积分排行榜

        Args:
            scope: total(总榜)/semester(学期榜)/month(月度榜)
            department: 部门筛选
            limit: 返回数量
        """
        accounts = list(self.accounts.values())

        # 按部门筛选（需要从member信息获取，这里暂不实现，预留接口）
        # if department:
        #     accounts = [a for a in accounts if a.department == department]

        if scope == "total":
            # 总榜按total_earned排序
            accounts = sorted(accounts, key=lambda x: x.total_earned, reverse=True)
            result = []
            for rank, acc in enumerate(accounts[:limit], 1):
                d = acc.to_dict()
                d["rank"] = rank
                result.append(d)
            return result

        elif scope in ("semester", "month"):
            # 学期榜/月度榜按时间段内的积分统计
            now = datetime.now()
            if scope == "month":
                start_time = now.replace(day=1, hour=0, minute=0, second=0)
            else:  # semester
                # 简单按半年划分
                if now.month <= 6:
                    start_time = now.replace(month=1, day=1, hour=0, minute=0, second=0)
                else:
                    start_time = now.replace(month=7, day=1, hour=0, minute=0, second=0)

            # 统计时间段内的积分
            member_points = {}
            for log in self.logs:
                if log.status != "confirmed" or log.amount <= 0:
                    continue
                try:
                    log_time = datetime.strptime(log.created_at, "%Y-%m-%d %H:%M:%S")
                    if log_time >= start_time:
                        member_points[log.member_id] = member_points.get(log.member_id, 0) + log.amount
                except:
                    pass

            # 排序
            sorted_members = sorted(member_points.items(), key=lambda x: x[1], reverse=True)
            result = []
            for rank, (mid, points) in enumerate(sorted_members[:limit], 1):
                acc = self.accounts.get(mid)
                if acc:
                    d = acc.to_dict()
                    d["rank"] = rank
                    d["period_points"] = points
                    result.append(d)
            return result

        return []

    def get_stats(self) -> Dict:
        """获取积分统计"""
        total_accounts = len(self.accounts)
        total_points = sum(a.total_earned for a in self.accounts.values())
        total_logs = len(self.logs)
        pending_count = len([l for l in self.logs if l.status == "pending"])

        # 等级分布
        level_dist = {}
        for level in LEVELS:
            level_dist[level["name"]] = len([a for a in self.accounts.values() if a.level == level["level"]])

        return {
            "total_accounts": total_accounts,
            "total_points": total_points,
            "total_logs": total_logs,
            "pending_count": pending_count,
            "level_distribution": level_dist,
            "avg_points": int(total_points / total_accounts) if total_accounts > 0 else 0,
        }

    def get_all_accounts(self) -> List[Dict]:
        """获取所有积分账户"""
        return [acc.to_dict() for acc in sorted(self.accounts.values(),
                                                  key=lambda x: x.total_earned, reverse=True)]


# 全局实例
points_manager = PointsManager()
