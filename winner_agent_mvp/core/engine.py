"""
Winner 青创社管理层助理 Agent - 业务逻辑引擎
版本: MVP V1.0
功能: 项目管理、赛事管理、工单管理、任务管理、决策管理等核心业务逻辑
"""

import os
from datetime import datetime, date, timedelta
from typing import List, Dict, Optional, Any
from .models import (
    Project, Task, Competition, Ticket, Decision,
    ProjectLevel, ProjectStage, TrafficLight, TaskStatus,
    TicketType, TicketStatus, PermissionLevel, GateStatus,
    VerificationStatus
)
from .storage import storage
from .permissions import permission_manager


class ProjectEngine:
    """项目管理引擎"""

    def __init__(self):
        self.storage = storage

    def create_project(self, name: str, goal: str = "", sole_leader: str = "",
                       level: str = ProjectLevel.RESERVE.value,
                       stage: str = ProjectStage.IDEA.value, **kwargs) -> str:
        """创建新项目（触发G-01闸门）"""
        project = Project(
            name=name,
            goal=goal,
            sole_leader=sole_leader,
            level=level,
            stage=stage,
            traffic_light=TrafficLight.GREEN.value,
            status="活跃",
            source="人工创建",
            verification=VerificationStatus.PENDING.value,
            **kwargs
        )
        if not sole_leader:
            project.verification = VerificationStatus.UNCONFIRMED.value
            project.risks = "缺失唯一负责人，需补齐"
        proj_id = self.storage.add(project)

        # 触发立项闸门
        gate_result = permission_manager.trigger_gate(
            "G-01", f"新项目'{name}'申请立项，负责人：{sole_leader or '待确认'}"
        )
        return proj_id

    def get_project(self, proj_id: str) -> Optional[Dict]:
        return self.storage.get("project", proj_id)

    def get_all_projects(self, level: str = None, stage: str = None) -> List[Dict]:
        filters = {}
        if level:
            filters["level"] = level
        if stage:
            filters["stage"] = stage
        return self.storage.query("project", filters, sort_by="level")

    def update_project(self, proj_id: str, updates: Dict) -> bool:
        return self.storage.update("project", proj_id, updates)

    def update_weekly_commitment(self, proj_id: str, commitment: str, delivery: str = "") -> bool:
        """更新本周承诺与上周交付"""
        updates = {"weekly_commitment": commitment}
        if delivery:
            updates["last_week_delivery"] = delivery
        return self.storage.update("project", proj_id, updates)

    def set_traffic_light(self, proj_id: str, light: str, reason: str = "") -> bool:
        """设置红黄绿灯状态"""
        updates = {"traffic_light": light}
        if reason:
            existing = self.storage.get("project", proj_id)
            old_risks = existing.get("risks", "") if existing else ""
            updates["risks"] = f"{old_risks}\n[{datetime.now().strftime('%Y-%m-%d')}] {reason}".strip()
        return self.storage.update("project", proj_id, updates)

    def delete_project(self, proj_id: str) -> bool:
        """删除项目（V1.4.1新增）"""
        return self.storage.delete("project", proj_id)

    def get_red_projects(self) -> List[Dict]:
        """获取红色预警项目"""
        return self.storage.query("project", {"traffic_light": TrafficLight.RED.value})

    def check_missing_leader(self) -> List[Dict]:
        """检查缺失唯一负责人的项目"""
        all_projects = self.storage.get_all("project")
        return [p for p in all_projects if not p.get("sole_leader") or p.get("sole_leader") == "待确认"]

    def check_no_delivery_two_weeks(self) -> List[Dict]:
        """检查连续两周无交付的项目（简化版：检查last_week_delivery为空）"""
        all_projects = self.storage.get_all("project")
        return [p for p in all_projects if not p.get("last_week_delivery") and p.get("stage") not in [ProjectStage.PAUSED.value, ProjectStage.TERMINATED.value]]

    def get_project_stats(self) -> Dict:
        """项目统计"""
        all_projects = self.storage.get_all("project")
        return {
            "total": len(all_projects),
            "by_level": {level: len([p for p in all_projects if p.get("level") == level]) for level in ["A", "B", "C", "储备"]},
            "by_traffic_light": {light: len([p for p in all_projects if p.get("traffic_light") == light]) for light in ["绿", "黄", "红"]},
            "missing_leader": len(self.check_missing_leader()),
            "red_count": len(self.get_red_projects()),
        }


class CompetitionEngine:
    """赛事管理引擎"""

    def __init__(self):
        self.storage = storage

    def add_competition(self, official_name: str, official_deadline: str = "",
                        official_source: str = "", **kwargs) -> str:
        """新增赛事"""
        comp = Competition(
            official_name=official_name,
            official_deadline=official_deadline,
            official_source=official_source,
            verification=VerificationStatus.PENDING.value if not official_source else VerificationStatus.PARTIAL.value,
            status=kwargs.pop("status", "") or "活跃",
            **kwargs
        )
        # 自动计算内部截止（默认提前7天）
        if official_deadline:
            try:
                deadline = datetime.strptime(official_deadline, "%Y-%m-%d")
                internal = deadline - timedelta(days=int(os.getenv("COMMONS_LEAD_DAYS", "7")))
                comp.internal_deadline = internal.strftime("%Y-%m-%d")
                self._update_days_remaining(comp)
            except ValueError:
                pass
        return self.storage.add(comp)

    def _update_days_remaining(self, comp: Competition):
        """更新剩余天数与时间预警"""
        today = date.today()
        target_date = comp.internal_deadline or comp.official_deadline
        if target_date:
            try:
                target = datetime.strptime(target_date, "%Y-%m-%d").date()
                days = (target - today).days
                comp.days_remaining = days
                if days < 0:
                    comp.time_alert = "已逾期"
                elif days <= 3:
                    comp.time_alert = "紧急"
                elif days <= 7:
                    comp.time_alert = "临期"
                elif days <= 14:
                    comp.time_alert = "关注"
                else:
                    comp.time_alert = "正常"
            except ValueError:
                pass

    def get_competition(self, comp_id: str) -> Optional[Dict]:
        return self.storage.get("competition", comp_id)

    def update_competition(self, comp_id: str, updates: Dict) -> bool:
        """更新赛事并重新计算内部截止、剩余天数和预警。"""
        existing = self.storage.get("competition", comp_id)
        if not existing:
            return False
        merged = {**existing, **updates}
        official_deadline = merged.get("official_deadline", "")
        if official_deadline and not updates.get("internal_deadline"):
            try:
                merged["internal_deadline"] = (
                    datetime.strptime(official_deadline, "%Y-%m-%d") - timedelta(days=int(os.getenv("COMMONS_LEAD_DAYS", "7")))
                ).strftime("%Y-%m-%d")
            except ValueError:
                raise ValueError("官方截止日期格式必须为 YYYY-MM-DD")
        probe = Competition.from_dict(merged)
        self._update_days_remaining(probe)
        updates["internal_deadline"] = probe.internal_deadline
        updates["days_remaining"] = probe.days_remaining
        updates["time_alert"] = probe.time_alert
        if merged.get("official_source"):
            updates["verification"] = VerificationStatus.PARTIAL.value
        return self.storage.update("competition", comp_id, updates)

    def get_all_competitions(self, verification: str = None) -> List[Dict]:
        filters = {}
        if verification:
            filters["verification"] = verification
        comps = self.storage.query("competition", filters, sort_by="official_deadline")
        # 实时更新剩余天数
        for c in comps:
            self._refresh_competition_days(c)
        return comps

    def _refresh_competition_days(self, comp_dict: Dict):
        """实时刷新赛事剩余天数"""
        today = date.today()
        target = comp_dict.get("internal_deadline") or comp_dict.get("official_deadline")
        if target:
            try:
                target_date = datetime.strptime(target, "%Y-%m-%d").date()
                days = (target_date - today).days
                comp_dict["days_remaining"] = days
                if days < 0:
                    comp_dict["time_alert"] = "已逾期"
                elif days <= 3:
                    comp_dict["time_alert"] = "紧急"
                elif days <= 7:
                    comp_dict["time_alert"] = "临期"
                elif days <= 14:
                    comp_dict["time_alert"] = "关注"
                else:
                    comp_dict["time_alert"] = "正常"
            except ValueError:
                pass

    def get_urgent_competitions(self) -> List[Dict]:
        """获取紧急/临期赛事（7天内）"""
        all_comps = self.get_all_competitions()
        return [c for c in all_comps if c.get("time_alert") in ["紧急", "临期", "已逾期"]]

    def match_projects(self, comp_id: str) -> List[Dict]:
        """赛事-项目本地匹配：按名称、赛道、资格和材料与项目事实计算可解释分数。"""
        comp = self.storage.get("competition", comp_id)
        if not comp:
            return []
        comp_text = " ".join(str(comp.get(field, "")) for field in
                             ("official_name", "short_name", "category", "eligibility", "materials"))

        def tokens(text: str) -> set:
            normalized = "".join(ch.lower() if ch.isalnum() else " " for ch in text)
            words = {word for word in normalized.split() if len(word) >= 2}
            compact = "".join(normalized.split())
            words.update(compact[i:i + 2] for i in range(max(0, len(compact) - 1)))
            return words

        comp_tokens = tokens(comp_text)
        matches = []
        for project in self.storage.get_all("project"):
            if project.get("stage") in [ProjectStage.PAUSED.value, ProjectStage.TERMINATED.value]:
                continue
            project_text = " ".join(str(project.get(field, "")) for field in
                                    ("name", "goal", "deliverables", "achievements", "project_source"))
            overlap = sorted(comp_tokens & tokens(project_text), key=len, reverse=True)
            score = min(70, len(overlap) * 7)
            reasons = []
            if overlap:
                reasons.append("方向关键词重合：" + "、".join(overlap[:5]))
            if project.get("deliverables"):
                score += 10
                reasons.append("已有可验收交付物")
            if project.get("sole_leader"):
                score += 10
                reasons.append("负责人已明确")
            if project.get("stage") in [ProjectStage.PROTOTYPE.value, ProjectStage.TEST.value,
                                        ProjectStage.BUSINESS.value, ProjectStage.COMPETE.value]:
                score += 10
                reasons.append("项目阶段适合参赛准备")
            item = dict(project)
            item["match_score"] = min(100, score)
            item["match_reasons"] = reasons or ["未发现明确方向重合，需人工判断"]
            matches.append(item)
        return sorted(matches, key=lambda item: (-item["match_score"], item.get("name", "")))

    def generate_gono_go(self, comp_id: str, proj_id: str) -> Dict:
        """生成Go/No-Go五问评估"""
        comp = self.storage.get("competition", comp_id)
        proj = self.storage.get("project", proj_id)
        if not comp or not proj:
            return {"error": "赛事或项目不存在"}

        return {
            "competition": comp.get("official_name", ""),
            "project": proj.get("name", ""),
            "five_questions": [
                {"q": "项目方向是否匹配赛事赛道？", "status": "待评估"},
                {"q": "项目阶段是否适合参赛？", "status": "待评估"},
                {"q": "参赛材料是否能在内部截止前准备完成？", "status": "待评估"},
                {"q": "团队是否有足够投入时间？", "status": "待评估"},
                {"q": "参赛是否服务于项目目标（而非为比赛而比赛）？", "status": "待评估"},
            ],
            "recommendation": "待人工评估后决策（触发G-03闸门）",
            "gate": permission_manager.trigger_gate("G-03", f"赛事'{comp.get('official_name')}'与项目'{proj.get('name')}'匹配评估"),
        }

    def get_competition_stats(self) -> Dict:
        """赛事统计"""
        all_comps = self.get_all_competitions()
        return {
            "total": len(all_comps),
            "by_alert": {alert: len([c for c in all_comps if c.get("time_alert") == alert]) for alert in ["已逾期", "紧急", "临期", "关注", "正常"]},
            "by_verification": {v: len([c for c in all_comps if c.get("verification") == v]) for v in ["已确认", "部分确认", "待核验", "待确认"]},
            "urgent_count": len(self.get_urgent_competitions()),
        }


class TicketEngine:
    """工单管理引擎"""

    def __init__(self):
        self.storage = storage
        self.ticket_counter = self._get_next_ticket_no()

    def _get_next_ticket_no(self) -> int:
        all_tickets = self.storage.get_all("ticket")
        if not all_tickets:
            return 1
        max_no = 0
        for t in all_tickets:
            try:
                no = int(t.get("ticket_no", "0").replace("T", ""))
                max_no = max(max_no, no)
            except (ValueError, AttributeError):
                pass
        return max_no + 1

    def create_ticket(self, ticket_type: str, description: str, requester: str = "",
                      assignee: str = "", expected_delivery: str = "",
                      acceptance_criteria: str = "", permission_level: str = PermissionLevel.L2.value,
                      linked_object_type: str = "", linked_object_id: str = "") -> str:
        """创建工单"""
        ticket_no = f"T{self.ticket_counter:04d}"
        self.ticket_counter += 1

        ticket = Ticket(
            ticket_no=ticket_no,
            ticket_type=ticket_type,
            description=description,
            requester=requester,
            assignee=assignee,
            expected_delivery=expected_delivery,
            acceptance_criteria=acceptance_criteria,
            permission_level=permission_level,
            linked_object_type=linked_object_type,
            linked_object_id=linked_object_id,
            ticket_status=TicketStatus.OPEN.value,
            gate_status=GateStatus.NOT_TRIGGERED.value,
            created_time=datetime.now().strftime("%Y-%m-%d %H:%M"),
            status="活跃",
            source="工单创建",
        )
        return self.storage.add(ticket)

    def get_ticket(self, ticket_id: str) -> Optional[Dict]:
        return self.storage.get("ticket", ticket_id)

    def get_ticket_by_no(self, ticket_no: str) -> Optional[Dict]:
        tickets = self.storage.query("ticket", {"ticket_no": ticket_no})
        return tickets[0] if tickets else None

    def get_all_tickets(self, status: str = None, assignee: str = None) -> List[Dict]:
        filters = {}
        if status:
            filters["ticket_status"] = status
        if assignee:
            filters["assignee"] = assignee
        return self.storage.query("ticket", filters, sort_by="created_time", reverse=True)

    def update_ticket_status(self, ticket_id: str, new_status: str, comment: str = "") -> bool:
        """更新工单状态"""
        existing = self.storage.get("ticket", ticket_id)
        if not existing:
            return False
        transitions = {
            TicketStatus.OPEN.value: {TicketStatus.IN_PROGRESS.value, TicketStatus.CLOSED.value},
            TicketStatus.IN_PROGRESS.value: {TicketStatus.PENDING_APPROVAL.value, TicketStatus.CLOSED.value},
            TicketStatus.PENDING_APPROVAL.value: {TicketStatus.IN_PROGRESS.value, TicketStatus.DONE.value},
            TicketStatus.DONE.value: set(),
            TicketStatus.CLOSED.value: set(),
        }
        current_status = existing.get("ticket_status", TicketStatus.OPEN.value)
        if new_status not in transitions.get(current_status, set()):
            return False
        updates = {"ticket_status": new_status}
        if new_status == TicketStatus.DONE.value:
            updates["actual_completion"] = datetime.now().strftime("%Y-%m-%d %H:%M")
        if comment:
            old_notes = existing.get("experience_notes", [])
            old_notes.append(f"[{datetime.now().strftime('%Y-%m-%d %H:%M')}] {comment}")
            updates["experience_notes"] = old_notes
        return self.storage.update("ticket", ticket_id, updates)

    def trigger_approval(self, ticket_id: str, gate_id: str) -> Dict:
        """触发工单审批闸门"""
        ticket = self.storage.get("ticket", ticket_id)
        if not ticket:
            return {"success": False, "error": "工单不存在"}
        gate_result = permission_manager.trigger_gate(gate_id, f"工单{ticket.get('ticket_no')}: {ticket.get('description', '')[:50]}")
        self.storage.update("ticket", ticket_id, {
            "gate_status": GateStatus.PENDING.value,
            "ticket_status": TicketStatus.PENDING_APPROVAL.value,
        })
        return gate_result

    def get_ticket_stats(self) -> Dict:
        """工单统计"""
        all_tickets = self.storage.get_all("ticket")
        return {
            "total": len(all_tickets),
            "by_status": {s: len([t for t in all_tickets if t.get("ticket_status") == s]) for s in ["待受理", "处理中", "待审批", "已完成", "已关闭"]},
            "by_type": {t: len([x for x in all_tickets if x.get("ticket_type") == t]) for t in ["项目", "赛事", "内容", "招新", "行政", "活动", "外联", "其他"]},
        }


class TaskEngine:
    """任务管理引擎"""

    def __init__(self):
        self.storage = storage

    def create_task(self, name: str, project_id: str = "", leader: str = "",
                    deadline: str = "", deliverable: str = "",
                    acceptance_criteria: str = "", **kwargs) -> str:
        """创建任务（检查八项必填内容）"""
        collaborators = kwargs.get("collaborators", [])
        dependencies = kwargs.get("dependencies", "")
        risks = kwargs.get("risks", "")
        required = {
            "任务名称": name,
            "负责人": leader,
            "协作人": collaborators,
            "截止时间": deadline,
            "交付物": deliverable,
            "验收标准": acceptance_criteria,
            "依赖": dependencies,
            "风险": risks,
        }
        missing = [label for label, value in required.items() if not value]
        if missing:
            raise ValueError(f"任务字段不完整：{', '.join(missing)}")
        task = Task(
            name=name,
            project_id=project_id,
            leader=leader,
            deadline=deadline,
            deliverable=deliverable,
            acceptance_criteria=acceptance_criteria,
            task_status=TaskStatus.TODO.value,
            status="活跃",
            **kwargs
        )
        return self.storage.add(task)

    def get_tasks_by_project(self, project_id: str) -> List[Dict]:
        return self.storage.query("task", {"project_id": project_id}, sort_by="deadline")

    def get_overdue_tasks(self) -> List[Dict]:
        """获取逾期任务"""
        all_tasks = self.storage.get_all("task")
        today = date.today()
        overdue = []
        for t in all_tasks:
            if t.get("deadline") and t.get("task_status") not in [TaskStatus.DONE.value, TaskStatus.CANCELLED.value]:
                try:
                    deadline = datetime.strptime(t["deadline"], "%Y-%m-%d").date()
                    if deadline < today:
                        overdue.append(t)
                except ValueError:
                    pass
        return overdue

    def check_missing_fields(self) -> List[Dict]:
        """检查缺失关键字段的任务"""
        all_tasks = self.storage.get_all("task")
        result = []
        for t in all_tasks:
            missing = []
            if not t.get("leader"):
                missing.append("负责人")
            if not t.get("collaborators"):
                missing.append("协作人")
            if not t.get("deadline"):
                missing.append("截止时间")
            if not t.get("deliverable"):
                missing.append("交付物")
            if not t.get("acceptance_criteria"):
                missing.append("验收标准")
            if not t.get("dependencies"):
                missing.append("依赖")
            if not t.get("risks"):
                missing.append("风险")
            if missing:
                result.append({"task": t.get("name"), "id": t.get("id"), "missing": missing})
        return result


class DecisionEngine:
    """决策管理引擎"""

    def __init__(self):
        self.storage = storage

    def create_decision(self, topic: str, decision: str = "", decision_maker: str = "",
                        facts_and_sources: str = "", options: str = "", **kwargs) -> str:
        """创建决策记录"""
        dec = Decision(
            topic=topic,
            decision=decision,
            decision_maker=decision_maker,
            facts_and_sources=facts_and_sources,
            options=options,
            date=datetime.now().strftime("%Y-%m-%d"),
            status="已记录",
            verification=VerificationStatus.CONFIRMED.value if decision else VerificationStatus.PENDING.value,
            **kwargs
        )
        return self.storage.add(dec)

    def decision_to_tasks(self, decision_id: str, *, leader: str = "",
                          collaborators=None, deadline: str = "",
                          deliverable: str = "", acceptance_criteria: str = "",
                          dependencies: str = "", risks: str = "") -> List[str]:
        """将决策转化为任务（带负责人/截止/交付物/验收标准）"""
        dec = self.storage.get("decision", decision_id)
        if not dec:
            return []
        # 任务七字段必须由人工确认，不从决策内容臆造。
        task_engine = TaskEngine()
        task_id = task_engine.create_task(
            name=f"执行决策: {dec.get('topic', '')}",
            leader=leader, collaborators=collaborators or [], deadline=deadline,
            deliverable=deliverable, acceptance_criteria=acceptance_criteria,
            dependencies=dependencies, risks=risks, project_id="",
        )
        # 关联到决策
        related = dec.get("related_tasks", [])
        related.append(task_id)
        self.storage.update("decision", decision_id, {"related_tasks": related})
        return [task_id]

    def get_pending_decisions(self) -> List[Dict]:
        """获取待拍板决策"""
        all_decisions = self.storage.get_all("decision")
        return [d for d in all_decisions if not d.get("decision") or d.get("verification") == VerificationStatus.PENDING.value]


# 全局引擎实例
project_engine = ProjectEngine()
competition_engine = CompetitionEngine()
ticket_engine = TicketEngine()
task_engine = TaskEngine()
decision_engine = DecisionEngine()
