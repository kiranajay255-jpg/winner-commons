"""
Winner Commons管理层助理 Agent - 报告生成器
版本: MVP V1.0
功能: 管理日报、周度项目评审、决策记录、赛事看板等标准输出
依据: 框架V1.1 第六章 标准输出模板
"""

import os
from datetime import datetime, date, timedelta
from typing import List, Dict, Any
from .models import DailyReport, WeeklyReview
from .storage import storage
from .engine import project_engine, competition_engine, task_engine, decision_engine, ticket_engine


OUTPUT_DIR = os.environ.get("WINNER_AGENT_OUTPUT_DIR", os.path.join(os.getcwd(), "output"))


class ReportGenerator:
    """报告生成器"""

    def __init__(self):
        self.storage = storage
        os.makedirs(OUTPUT_DIR, exist_ok=True)

    def generate_daily_report(self) -> DailyReport:
        """生成管理日报（5段式）"""
        report = DailyReport()

        # 1. 红色风险与硬截止
        red_projects = project_engine.get_red_projects()
        for p in red_projects:
            report.red_risks.append({
                "item": f"[项目红色预警] {p.get('name', '')}",
                "leader": p.get("sole_leader", "待确认"),
                "deadline": p.get("review_date", "待确认"),
                "status": p.get("traffic_light", ""),
            })

        urgent_comps = competition_engine.get_urgent_competitions()
        for c in urgent_comps:
            report.red_risks.append({
                "item": f"[赛事{c.get('time_alert', '')}] {c.get('official_name', c.get('short_name', ''))}",
                "leader": c.get("club_contact", "待确认"),
                "deadline": c.get("internal_deadline", c.get("official_deadline", "")),
                "status": f"剩余{c.get('days_remaining', '?')}天",
            })

        overdue_tasks = task_engine.get_overdue_tasks()
        for t in overdue_tasks:
            report.red_risks.append({
                "item": f"[任务逾期] {t.get('name', '')}",
                "leader": t.get("leader", "待确认"),
                "deadline": t.get("deadline", ""),
                "status": t.get("task_status", ""),
            })

        # 2. 状态变化（简化：最近更新的项目）
        all_projects = self.storage.get_all("project")
        recent = sorted(all_projects, key=lambda x: x.get("last_updated", ""), reverse=True)[:5]
        for p in recent:
            if p.get("last_week_delivery") or p.get("weekly_commitment"):
                report.status_changes.append({
                    "object": p.get("name", ""),
                    "change": f"上周交付: {p.get('last_week_delivery', '无')} | 本周承诺: {p.get('weekly_commitment', '无')}",
                    "impact": "正常更新" if p.get("traffic_light") == "绿" else f"状态: {p.get('traffic_light', '')}",
                })

        # 3. 缺失负责人/交付物/验收标准
        missing_leader = project_engine.check_missing_leader()
        for p in missing_leader:
            report.missing_fields.append({
                "item": f"项目: {p.get('name', '')}",
                "missing": "唯一负责人",
                "suggestion": "请社长团指定项目唯一负责人",
            })

        missing_tasks = task_engine.check_missing_fields()
        for m in missing_tasks[:5]:
            report.missing_fields.append({
                "item": f"任务: {m.get('task', '')}",
                "missing": ", ".join(m.get("missing", [])),
                "suggestion": "请任务发起人补齐缺失字段",
            })

        # 4. 今日只做三件事（从待处理工单和临期赛事中选取优先级最高的）
        open_tickets = ticket_engine.get_all_tickets(status="待受理")
        for i, t in enumerate(open_tickets[:3]):
            report.top3_tasks.append({
                "task": f"[工单{t.get('ticket_no', '')}] {t.get('description', '')[:30]}",
                "leader": t.get("assignee", "待分配"),
                "deliverable": t.get("acceptance_criteria", "待明确"),
            })

        # 如果工单不足3个，用临期赛事补充
        if len(report.top3_tasks) < 3:
            for c in urgent_comps:
                if len(report.top3_tasks) >= 3:
                    break
                report.top3_tasks.append({
                    "task": f"[赛事推进] {c.get('official_name', c.get('short_name', ''))[:30]}",
                    "leader": c.get("club_contact", "待确认"),
                    "deliverable": f"内部截止前完成参赛材料（{c.get('internal_deadline', '')}）",
                })

        # 5. 需要管理层拍板的问题（最多3个）
        pending_decisions = decision_engine.get_pending_decisions()
        for d in pending_decisions[:3]:
            report.pending_decisions.append({
                "question": d.get("topic", ""),
                "background": d.get("facts_and_sources", "")[:100],
                "options": d.get("options", "待补充"),
                "suggestion": "请社长团评审决策",
            })

        # 如果待决策不足，补充红色项目的决策需求
        if len(report.pending_decisions) < 3:
            for p in red_projects:
                if len(report.pending_decisions) >= 3:
                    break
                report.pending_decisions.append({
                    "question": f"红色项目'{p.get('name', '')}'是否需要调整/终止？",
                    "background": f"当前状态: {p.get('traffic_light', '')}，风险: {p.get('risks', '待补充')[:80]}",
                    "options": "A. 继续推进并增加资源 B. 降级为储备 C. 终止归档",
                    "suggestion": "建议召开项目评审会决策",
                })

        return report

    def save_daily_report(self, report: DailyReport = None) -> str:
        """生成并保存管理日报"""
        if report is None:
            report = self.generate_daily_report()
        filepath = os.path.join(OUTPUT_DIR, f"管理日报_{report.date}.md")
        with open(filepath, 'w', encoding='utf-8') as f:
            f.write(report.to_markdown())
        return filepath

    def generate_weekly_review(self) -> WeeklyReview:
        """生成周度项目评审表"""
        today = date.today()
        week_start = today - timedelta(days=today.weekday())
        review = WeeklyReview(week_start=week_start.strftime("%Y-%m-%d"))

        all_projects = project_engine.get_all_projects()
        for p in all_projects:
            # 生成建议
            suggestion = "正常推进"
            if p.get("traffic_light") == "红":
                suggestion = "建议评审是否调整/终止"
            elif p.get("traffic_light") == "黄":
                suggestion = "关注阻塞点，必要时协调资源"
            elif not p.get("sole_leader"):
                suggestion = "需指定唯一负责人"
            elif not p.get("last_week_delivery"):
                suggestion = "需确认本周交付"

            review.projects.append({
                "name": p.get("name", ""),
                "sole_leader": p.get("sole_leader", "待确认"),
                "level": p.get("level", ""),
                "traffic_light": p.get("traffic_light", ""),
                "last_week_delivery": p.get("last_week_delivery", "无记录"),
                "weekly_commitment": p.get("weekly_commitment", "待更新"),
                "risks": p.get("risks", "")[:50] if p.get("risks") else "无",
                "suggestion": suggestion,
            })

        return review

    def save_weekly_review(self, review: WeeklyReview = None) -> str:
        """生成并保存周度项目评审"""
        if review is None:
            review = self.generate_weekly_review()
        filepath = os.path.join(OUTPUT_DIR, f"周度项目评审_{review.week_start}.md")
        with open(filepath, 'w', encoding='utf-8') as f:
            f.write(review.to_markdown())
        return filepath

    def generate_competition_dashboard(self) -> str:
        """生成赛事节点看板"""
        all_comps = competition_engine.get_all_competitions()
        lines = [f"# Winner Commons赛事节点看板", ""]
        lines.append(f"生成时间: {datetime.now().strftime('%Y-%m-%d %H:%M')}")
        lines.append("")

        # 按预警等级分组
        alert_order = ["已逾期", "紧急", "临期", "关注", "正常"]
        for alert in alert_order:
            comps = [c for c in all_comps if c.get("time_alert") == alert]
            if not comps:
                continue
            lines.append(f"## {alert}（{len(comps)}项）")
            lines.append("")
            lines.append("| 赛事 | 级别 | 官方截止 | 内部截止 | 剩余天数 | 对接人 | 核验状态 |")
            lines.append("|------|------|----------|----------|----------|--------|----------|")
            for c in comps:
                lines.append(f"| {c.get('official_name', c.get('short_name', ''))[:25]} | {c.get('level', '')} | {c.get('official_deadline', '')} | {c.get('internal_deadline', '')} | {c.get('days_remaining', '?')} | {c.get('club_contact', '待确认')} | {c.get('verification', '')} |")
            lines.append("")

        lines.append("---")
        lines.append("*内部截止 = 官方截止提前7天。所有赛事信息需以官方来源为准，未核验项请及时确认。*")
        return "\n".join(lines)

    def save_competition_dashboard(self) -> str:
        """保存赛事看板"""
        content = self.generate_competition_dashboard()
        filepath = os.path.join(OUTPUT_DIR, f"赛事节点看板_{date.today().strftime('%Y%m%d')}.md")
        with open(filepath, 'w', encoding='utf-8') as f:
            f.write(content)
        return filepath

    def generate_decision_record(self, topic: str, facts: str = "", options: str = "",
                                 decision: str = "", decision_maker: str = "") -> str:
        """生成决策记录模板"""
        lines = [
            "# 决策记录",
            "",
            f"- **议题**：{topic}",
            f"- **日期**：{datetime.now().strftime('%Y-%m-%d')}",
            "",
            "## 已知事实与来源",
            facts or "（待补充）",
            "",
            "## 可选方案",
            options or "（待补充）",
            "",
            "## 影响与风险",
            "（待评估）",
            "",
            "## 决策",
            decision or "（待拍板）",
            "",
            f"- **决策人**：{decision_maker or '待确认'}",
            "- **生效日期**：（待确认）",
            "- **复审日期**：（待确认）",
            "",
            "## 关联待办",
            "（决策后自动转为任务，含负责人/截止/交付物/验收标准）",
            "",
            "---",
            "*本决策记录由 Winner Commons管理层 Agent 助理生成草案，需人工确认后生效。*",
        ]
        return "\n".join(lines)

    def generate_system_status(self) -> Dict:
        """生成系统状态总览"""
        return {
            "generated_at": datetime.now().strftime("%Y-%m-%d %H:%M"),
            "project_stats": project_engine.get_project_stats(),
            "competition_stats": competition_engine.get_competition_stats(),
            "ticket_stats": ticket_engine.get_ticket_stats(),
            "missing_leader_projects": len(project_engine.check_missing_leader()),
            "overdue_tasks": len(task_engine.get_overdue_tasks()),
            "pending_decisions": len(decision_engine.get_pending_decisions()),
            "suspended_items": [],
        }

    def generate_all_reports(self) -> Dict[str, str]:
        """一键生成所有报告"""
        results = {}
        results["daily_report"] = self.save_daily_report()
        results["weekly_review"] = self.save_weekly_review()
        results["competition_dashboard"] = self.save_competition_dashboard()
        return results


# 全局报告生成器实例
report_generator = ReportGenerator()
