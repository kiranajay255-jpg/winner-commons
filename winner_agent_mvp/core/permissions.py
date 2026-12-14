"""
Winner 青创社管理层助理 Agent - 权限与人工闸门
版本: MVP V1.0
依据: 框架V1.1 第四章 四级AI权限体系 + 10个关键人工闸门
"""

from datetime import datetime
from typing import Dict, List, Optional
from .models import PermissionLevel, GateStatus
from .storage import storage


# ============ 10个关键人工闸门定义 ============

GATES = {
    "G-01": {
        "name": "项目立项/升级为重点项目",
        "approver_role": "常务副社长+社长",
        "trigger": "新项目申请进入项目库",
        "permission_level": PermissionLevel.L3.value,
    },
    "G-02": {
        "name": "项目降级/合并/终止",
        "approver_role": "常务副社长",
        "trigger": "连续两周无交付或负责人申请",
        "permission_level": PermissionLevel.L3.value,
    },
    "G-03": {
        "name": "赛事报名决策(Go/No-Go)",
        "approver_role": "项目负责人+赛事部部长",
        "trigger": "赛事匹配建议生成后",
        "permission_level": PermissionLevel.L3.value,
    },
    "G-04": {
        "name": "对外内容发布",
        "approver_role": "宣传部长+对应副社长",
        "trigger": "三级审核完成后",
        "permission_level": PermissionLevel.L4.value,
    },
    "G-05": {
        "name": "贡献等级评定(A/B/C/D)",
        "approver_role": "社长团评审",
        "trigger": "季度/年度贡献汇总后",
        "permission_level": PermissionLevel.L3.value,
    },
    "G-06": {
        "name": "奖励发放",
        "approver_role": "社长+行政财务",
        "trigger": "贡献评定确认后",
        "permission_level": PermissionLevel.L4.value,
    },
    "G-07": {
        "name": "招新录取决定",
        "approver_role": "社长团+部门部长",
        "trigger": "训练营结束双向选择后",
        "permission_level": PermissionLevel.L3.value,
    },
    "G-08": {
        "name": "骨干晋升",
        "approver_role": "社长团",
        "trigger": "90天评估完成后",
        "permission_level": PermissionLevel.L3.value,
    },
    "G-09": {
        "name": "财务支出审批",
        "approver_role": "社长(直管行政财务)",
        "trigger": "任何经费使用",
        "permission_level": PermissionLevel.L4.value,
    },
    "G-10": {
        "name": "对外合作签约",
        "approver_role": "社长+指导老师",
        "trigger": "合作方提出正式合作",
        "permission_level": PermissionLevel.L4.value,
    },
}

# 系统角色可执行的闸门审批槽位。涉及“项目负责人/指定部门/指导老师”的
# 组织身份仍需在审批上下文中人工核验，系统至少强制角色层级和双人审批。
GATE_APPROVAL_RULES = {
    "G-01": ["副社长", "社长"],
    "G-02": ["副社长"],
    "G-03": ["部长"],
    "G-04": ["部长", "副社长"],
    "G-05": ["副社长"],
    "G-06": ["社长"],
    "G-07": ["部长", "副社长"],
    "G-08": ["副社长"],
    "G-09": ["社长"],
    "G-10": ["社长"],
}
ROLE_LEVELS = {"成员": 1, "部长": 2, "副社长": 3, "社长": 4}

# ============ 暂停项（硬性约束） ============

SUSPENDED_ITEMS = {}  # Configure organization-specific holds here.

# ============ 六条硬性规则 ============

HARD_RULES = [
    "不补造事实：信息缺失时标注'待确认'，不编造项目数据、赛事节点、人员信息",
    "不越权决策：不自动决定立项、分级、资源分配、人员任免",
    "不直接对外：不自动发布推文、发送邮件、提交报名、联系外部方",
    "不暴露隐私：成员联系方式、个人信息仅在授权范围内使用，输出时脱敏",
    "不覆盖原稿：修改文件时生成新版本，保留原始文件与修改记录",
    "不跳过复盘：每个工单/项目/赛事结束后必须生成复盘条目并归档",
]

# ============ 补充禁止项 ============

EXTRA_PROHIBITIONS = [
    "不得把社交热度当作项目优先级",
    "不得绕过唯一负责人直接改变项目目标",
    "不得自动恢复已暂停或已撤销的任务",
    "不得为参赛而重复造项目（同一资产服务多赛事）",
]


class PermissionManager:
    """权限管理器"""

    def __init__(self):
        self.gates = GATES
        self.suspended = SUSPENDED_ITEMS
        self.hard_rules = HARD_RULES + EXTRA_PROHIBITIONS

    def check_permission(self, action: str, level: str) -> Dict:
        """检查操作权限"""
        levels = ["L1", "L2", "L3", "L4"]
        action_level = level.split("-")[0] if "-" in level else level
        required_level = action_level

        if action_level == "L4":
            return {
                "allowed": False,
                "reason": "L4外部动作默认全部禁止自动执行，必须人工逐次确认",
                "required_approval": True,
            }

        return {
            "allowed": True,
            "level": level,
            "note": "AI可执行，但输出需人工确认后使用" if action_level in ["L2", "L3"] else "信息输出即可",
        }

    def trigger_gate(self, gate_id: str, context: str = "") -> Dict:
        """触发人工闸门"""
        if gate_id not in self.gates:
            return {"success": False, "error": f"未知闸门: {gate_id}"}

        gate = self.gates[gate_id]
        request = {
            "gate_id": gate_id,
            "gate_name": gate["name"],
            "approver_role": gate["approver_role"],
            "trigger_condition": gate["trigger"],
            "context": context,
            "status": GateStatus.PENDING.value,
            "triggered_at": datetime.now().strftime("%Y-%m-%d %H:%M"),
        }
        request_id = storage.add_record("gate", request)
        return {
            "success": True,
            "request_id": request_id,
            "gate_id": gate_id,
            "gate_name": gate["name"],
            "approver_role": gate["approver_role"],
            "trigger_condition": gate["trigger"],
            "context": context,
            "status": GateStatus.PENDING.value,
            "triggered_at": datetime.now().strftime("%Y-%m-%d %H:%M"),
            "action_required": f"请{gate['approver_role']}审批此事项",
        }

    def approve_gate(self, gate_id: str, approver: str, approver_role: str = "", comment: str = "") -> Dict:
        """审批通过闸门"""
        if gate_id not in self.gates:
            return {"success": False, "error": f"未知闸门: {gate_id}"}
        pending = [r for r in storage.get_all("gate") if r.get("gate_id") == gate_id and r.get("status") == GateStatus.PENDING.value]
        if not pending:
            return {"success": False, "error": "没有待审批的闸门申请"}
        request = pending[-1]
        approvals = list(request.get("approvals", []))
        if any(item.get("approver") == approver for item in approvals):
            return {"success": False, "error": "同一审批人不能重复审批"}
        required_roles = GATE_APPROVAL_RULES.get(gate_id, ["社长"])
        satisfied_roles = {item.get("slot_role") for item in approvals}
        outstanding = [role for role in required_roles if role not in satisfied_roles]
        slot_role = next((role for role in outstanding if approver_role == role), None)
        if not slot_role and len(required_roles) == 1 and outstanding:
            role = outstanding[0]
            if ROLE_LEVELS.get(approver_role, 0) >= ROLE_LEVELS.get(role, 99):
                slot_role = role
        if not slot_role:
            return {"success": False, "error": f"该闸门当前需要角色审批：{', '.join(outstanding)}"}
        approved_at = datetime.now().strftime("%Y-%m-%d %H:%M")
        approvals.append({"approver": approver, "approver_role": approver_role,
                          "slot_role": slot_role, "comment": comment, "approved_at": approved_at})
        complete = all(role in {item.get("slot_role") for item in approvals} for role in required_roles)
        status = GateStatus.APPROVED.value if complete else GateStatus.PENDING.value
        result = {
            "success": True,
            "request_id": request["id"],
            "gate_id": gate_id,
            "status": status,
            "approver": approver,
            "comment": comment,
            "approved_at": approved_at,
            "approvals": approvals,
            "remaining_roles": [role for role in required_roles if role not in {item.get("slot_role") for item in approvals}],
        }
        storage.update("gate", request["id"], {"status": status, "approver": approver,
                       "comment": comment, "approved_at": approved_at, "approvals": approvals})
        return result

    def reject_gate(self, gate_id: str, approver: str, reason: str = "") -> Dict:
        """驳回闸门"""
        if gate_id not in self.gates:
            return {"success": False, "error": f"未知闸门: {gate_id}"}
        pending = [r for r in storage.get_all("gate") if r.get("gate_id") == gate_id and r.get("status") == GateStatus.PENDING.value]
        if not pending:
            return {"success": False, "error": "没有待审批的闸门申请"}
        request = pending[-1]
        result = {
            "success": True,
            "request_id": request["id"],
            "gate_id": gate_id,
            "status": GateStatus.REJECTED.value,
            "approver": approver,
            "reason": reason,
            "rejected_at": datetime.now().strftime("%Y-%m-%d %H:%M"),
        }
        storage.update("gate", request["id"], result)
        return result

    def is_suspended(self, item_name: str) -> bool:
        """检查是否为暂停项"""
        return item_name in self.suspended

    def get_suspended_items(self) -> Dict:
        """获取所有暂停项"""
        return self.suspended

    def validate_output(self, content: str, content_type: str = "") -> Dict:
        """输出内容合规检查"""
        issues = []

        # 检查是否包含待确认标注
        if "待确认" not in content and "待核验" not in content:
            # 不强制要求，但提醒
            pass

        # 检查AI草拟标注
        if not content.startswith("【AI 草拟") and "AI草拟" not in content:
            issues.append("缺少【AI 草拟 · 需人工确认】标注")

        # 检查是否尝试自动发布
        if content_type == "publish" and "发布" in content:
            issues.append("内容发布属于L4外部动作，必须人工确认后执行")

        return {
            "valid": len(issues) == 0,
            "issues": issues,
            "hard_rules_applied": len(self.hard_rules),
        }

    def get_gate_list(self) -> List[Dict]:
        """获取闸门清单"""
        return [{"id": gid, **g} for gid, g in self.gates.items()]

    def high_impact_workflow(self, action: str) -> Dict:
        """高影响操作四步流程：草案→人工确认→执行→留痕"""
        return {
            "action": action,
            "workflow": [
                {"step": 1, "name": "草案", "actor": "AI", "status": "可执行"},
                {"step": 2, "name": "人工确认", "actor": "对应审批角色", "status": "必须执行"},
                {"step": 3, "name": "执行", "actor": "人工/授权后AI", "status": "确认后执行"},
                {"step": 4, "name": "留痕", "actor": "系统自动", "status": "自动记录"},
            ],
            "note": "高影响操作必须完整走完四步流程，不得跳过人工确认",
        }


# 全局权限管理器实例
permission_manager = PermissionManager()
