"""V1.5.1 贡献激励与弹性协作服务。

所有规则通过 SQLite 中的配置对象保存，避免把治理规则写死在前端。
"""
from datetime import datetime, timedelta
from typing import Dict, List, Any
import uuid

from .storage import storage
from .points import points_manager, POINT_TYPES


def _now():
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S")


def _id(prefix):
    return f"{prefix}-{uuid.uuid4().hex[:10]}"


DEFAULT_BADGES = [
    {"code": "first_task", "name": "首秀", "icon": "🌟", "description": "首次完成有效任务", "rarity": "普通", "trigger": {"event": "task_completed", "count": 1}, "revocable": True, "display": True, "review_required": False, "active": True},
    {"code": "centurion", "name": "百夫长", "icon": "🏅", "description": "累计贡献达到100分", "rarity": "稀有", "trigger": {"event": "points_confirmed", "points": 100}, "revocable": True, "display": True, "review_required": False, "active": True},
    {"code": "project_master", "name": "项目达人", "icon": "🚀", "description": "参与并完成3个项目", "rarity": "稀有", "trigger": {"event": "project_completed", "count": 3}, "revocable": True, "display": True, "review_required": False, "active": True},
    {"code": "competition_star", "name": "赛事之星", "icon": "🏆", "description": "赛事节点或获奖成果贡献突出", "rarity": "稀有", "trigger": {"event": "competition_contribution", "count": 1}, "revocable": True, "display": True, "review_required": True, "active": True},
    {"code": "knowledge_contributor", "name": "知识贡献者", "icon": "📚", "description": "沉淀可复用资料", "rarity": "普通", "trigger": {"event": "knowledge_saved", "count": 1}, "revocable": True, "display": True, "review_required": False, "active": True},
    {"code": "collaboration_pioneer", "name": "协作先锋", "icon": "🤝", "description": "完成跨部门协作", "rarity": "稀有", "trigger": {"event": "cross_department", "count": 1}, "revocable": True, "display": True, "review_required": True, "active": True},
]


class V151Service:
    def __init__(self):
        self.storage = storage
        self._seed_badges()

    def _seed_badges(self):
        if not self.storage.get_all("badge_definition"):
            for item in DEFAULT_BADGES:
                self.storage.add_record("badge_definition", {"id": item["code"], **item, "created_at": _now(), "updated_at": _now()})

    # ---------- 徽章 ----------
    def list_badges(self, include_inactive=False):
        rows = self.storage.get_all("badge_definition", include_deleted=False)
        return rows if include_inactive else [x for x in rows if x.get("active", True)]

    def save_badge(self, data, badge_id=""):
        data = dict(data)
        data.pop("id", None)
        data["updated_at"] = _now()
        data.setdefault("active", True)
        data.setdefault("revocable", True)
        data.setdefault("display", True)
        if badge_id:
            return self.storage.update("badge_definition", badge_id, data) and badge_id
        code = data.get("code") or _id("badge")
        data.update({"id": code, "code": code, "created_at": _now()})
        return self.storage.add_record("badge_definition", data)

    def _events_for(self, member_id, event_type=None):
        rows = [x for x in self.storage.get_all("activity_event") if x.get("member_id") == member_id]
        return [x for x in rows if not event_type or x.get("event_type") == event_type]

    def evaluate_badges(self, member_id):
        awards = self.storage.get_all("badge_award")
        awarded = {x.get("badge_code") for x in awards if x.get("member_id") == member_id and x.get("status") != "revoked"}
        account = points_manager.get_account(member_id)
        result = []
        for badge in self.list_badges():
            trigger = badge.get("trigger") or {}
            event = trigger.get("event")
            events = self._events_for(member_id, event)
            count = len(events)
            points = account.total_earned if account else 0
            matched = (event == "points_confirmed" and points >= int(trigger.get("points", 0))) or (event != "points_confirmed" and count >= int(trigger.get("count", 1)))
            if matched and badge.get("code") not in awarded:
                status = "pending_review" if badge.get("review_required") else "granted"
                award = {"id": _id("award"), "badge_code": badge["code"], "member_id": member_id, "status": status, "awarded_at": _now(), "evidence_event_ids": [x.get("id") for x in events[-10:]], "reason": badge.get("description", "")}
                self.storage.add_record("badge_award", award)
                result.append(award)
        return result

    def record_event(self, member_id, event_type, source_id="", value=1, details=None):
        event = {"id": _id("event"), "member_id": member_id, "event_type": event_type, "source_id": source_id, "value": value, "details": details or {}, "created_at": _now()}
        self.storage.add_record("activity_event", event)
        event["new_awards"] = self.evaluate_badges(member_id)
        return event

    def review_award(self, award_id, approved, reviewer, reason=""):
        award = self.storage.get("badge_award", award_id)
        if not award or award.get("status") != "pending_review":
            return {"success": False, "message": "徽章不存在或无需复核"}
        status = "granted" if approved else "rejected"
        self.storage.update("badge_award", award_id, {"status": status, "reviewer": reviewer, "reviewed_at": _now(), "review_reason": reason})
        return {"success": True, "status": status}

    def revoke_award(self, award_id, operator, reason):
        award = self.storage.get("badge_award", award_id)
        if not award:
            return {"success": False, "message": "徽章记录不存在"}
        self.storage.update("badge_award", award_id, {"status": "revoked", "revoked_by": operator, "revoked_at": _now(), "revoke_reason": reason})
        return {"success": True}

    def member_badges(self, member_id):
        badges = {x.get("code"): x for x in self.list_badges()}
        return [{**badges.get(a.get("badge_code"), {}), **a} for a in self.storage.get_all("badge_award") if a.get("member_id") == member_id and a.get("status") == "granted"]

    # ---------- 活跃度 ----------
    def activity_config(self):
        rows = self.storage.get_all("activity_status")
        return next((x for x in rows if x.get("id") == "config"), {"id": "config", "window_days": 30, "decay_days": 30, "thresholds": {"活跃": 60, "观察": 30, "低活跃": 10, "休眠": 0}})

    def save_activity_config(self, data):
        current = dict(self.activity_config())
        current.update({k: v for k, v in dict(data or {}).items() if k in ("window_days", "decay_days", "thresholds")})
        current["id"] = "config"
        current["window_days"] = max(1, int(current.get("window_days", 30)))
        current["decay_days"] = max(1, int(current.get("decay_days", 30)))
        thresholds = current.get("thresholds") or {}
        current["thresholds"] = {k: max(0, float(thresholds.get(k, v))) for k, v in {"活跃": 60, "观察": 30, "低活跃": 10, "休眠": 0}.items()}
        rows = self.storage.get_all("activity_status")
        existing = next((x for x in rows if x.get("id") == "config"), None)
        if existing:
            self.storage.update("activity_status", "config", current)
        else:
            self.storage.add_record("activity_status", current)
        return current

    def calculate_activity(self, member_id, days=None):
        config = self.activity_config(); days = days or int(config.get("window_days", 30)); cutoff = datetime.now() - timedelta(days=days)
        events = []
        for item in self._events_for(member_id):
            try:
                if datetime.strptime(item.get("created_at", ""), "%Y-%m-%d %H:%M:%S") >= cutoff: events.append(item)
            except ValueError: pass
        weights = {"login": 1, "valid_operation": 2, "task_completed": 8, "project_contribution": 6, "knowledge_saved": 7, "cross_department": 6, "competition_contribution": 7}
        score = sum(weights.get(x.get("event_type"), 1) * float(x.get("value", 1) or 1) for x in events)
        last = max((x.get("created_at", "") for x in events), default="")
        if last:
            try: inactive = max(0, (datetime.now() - datetime.strptime(last, "%Y-%m-%d %H:%M:%S")).days)
            except ValueError: inactive = days
        else: inactive = days
        thresholds = config.get("thresholds", {})
        state = "活跃" if score >= thresholds.get("活跃", 60) else "观察" if score >= thresholds.get("观察", 30) else "低活跃" if score >= thresholds.get("低活跃", 10) else "休眠"
        result = {"id": member_id, "member_id": member_id, "score": round(score, 2), "state": state, "inactive_days": inactive, "window_days": days, "event_count": len(events), "breakdown": {k: sum(float(x.get("value", 1) or 1) for x in events if x.get("event_type") == k) for k in weights}, "calculated_at": _now()}
        previous = self.storage.get("activity_status", member_id)
        result["previous_state"] = previous.get("state") if previous else None
        if previous:
            self.storage.update("activity_status", member_id, result)
        else:
            self.storage.add_record("activity_status", result)
        return result

    def activity_dashboard(self, member_ids):
        rows = [self.calculate_activity(x) for x in member_ids]
        return {"members": rows, "state_counts": {state: len([x for x in rows if x["state"] == state]) for state in ("活跃", "观察", "低活跃", "休眠")}}

    def remind(self, member_id, operator, message="建议参与适合的任务、培训或项目"):
        return self.record_event(member_id, "activity_reminder", details={"operator": operator, "message": message})

    # ---------- 弹性协作 ----------
    def claim_task(self, task_id, member_id):
        task = self.storage.get("task", task_id)
        if not task: return {"success": False, "message": "任务不存在"}
        existing = [x for x in self.storage.get_all("task_claim") if x.get("task_id") == task_id and x.get("status") == "claimed"]
        if existing and not any(x.get("member_id") == member_id for x in existing):
            return {"success": False, "message": "该任务已有认领人，请由负责人协作分派"}
        if any(x.get("member_id") == member_id for x in existing):
            return {"success": True, "claim": existing[0], "message": "任务已由你认领"}
        claim = {"id": _id("claim"), "task_id": task_id, "member_id": member_id, "status": "claimed", "claimed_at": _now()}
        self.storage.add_record("task_claim", claim)
        self.storage.update("task", task_id, {"task_status": "进行中", "claimed_by": member_id})
        return {"success": True, "claim": claim}

    def add_work_log(self, data):
        item = {"id": _id("work"), "member_id": data.get("member_id"), "task_id": data.get("task_id", ""), "started_at": data.get("started_at", _now()), "ended_at": data.get("ended_at", _now()), "hours": float(data.get("hours", 0) or 0), "output": data.get("output", ""), "blocker": data.get("blocker", ""), "created_at": _now()}
        self.storage.add_record("work_log", item); return item

    # ---------- 项目结项 ----------
    def start_closure(self, project_id, initiator, summary="", member_ids=None, assessments=None, evidence_attachment_ids=None):
        if not self.storage.get("project", project_id): return {"success": False, "message": "项目不存在"}
        if not str(summary or "").strip(): return {"success": False, "message": "结项必须填写项目总结"}
        if not member_ids: return {"success": False, "message": "结项必须提供成员名单"}
        if not assessments: return {"success": False, "message": "结项必须提供成员评定记录"}
        if not evidence_attachment_ids: return {"success": False, "message": "结项必须关联成果附件"}
        item = {"id": _id("closure"), "project_id": project_id, "status": "负责人初评", "initiator": initiator, "summary": summary, "evidence_attachment_ids": evidence_attachment_ids or [], "member_ids": member_ids or [], "assessments": assessments or [], "created_at": _now(), "updated_at": _now()}
        self.storage.add_record("project_closure", item); return {"success": True, "closure": item}

    def transition_closure(self, closure_id, status, operator, assessments=None, comment=""):
        if status == "已入账":
            return {"success": False, "message": "结项成果积分须在积分与兑换治理中引用结项记录，提交社长多数审批；旧结项直接入账已停用"}
        allowed = {"负责人初评": {"部长复核", "副社长复核"}, "部长复核": {"副社长复核", "已驳回"}, "副社长复核": {"已入账", "已驳回"}}
        item = self.storage.get("project_closure", closure_id)
        if not item or status not in allowed.get(item.get("status"), set()): return {"success": False, "message": "非法的结项状态流转"}
        updates = {"status": status, "operator": operator, "comment": comment, "updated_at": _now()}
        if assessments is not None: updates["assessments"] = assessments
        self.storage.update("project_closure", closure_id, updates)
        if status == "已入账":
            for assessment in (assessments if assessments is not None else item.get("assessments", [])):
                member_id = assessment.get("member_id"); amount = max(5, min(20, int(assessment.get("points", 5))))
                points_manager.add_points(member_id, amount, "project_member", source=item.get("project_id", ""), description=assessment.get("comment", "项目结项贡献评定"), applicant=operator, need_approval=False)
                self.record_event(member_id, "project_contribution", item.get("project_id", ""), amount, {"closure_id": closure_id})
        return {"success": True, "status": status}


v151_service = V151Service()
