"""
Winner Commons管理层助理 Agent - 核心数据模型
版本: MVP V1.0
依据: 管理层助理Agent框架 V1.1 第三章
"""

from dataclasses import dataclass, field, asdict
from datetime import datetime, date
from typing import List, Optional, Dict, Any
from enum import Enum
import uuid
import json


# ============ 通用枚举 ============

class VerificationStatus(str, Enum):
    """核验状态"""
    CONFIRMED = "已确认"
    PARTIAL = "部分确认"
    PENDING = "待核验"
    UNCONFIRMED = "待确认"


class ProjectLevel(str, Enum):
    """项目分级"""
    A = "A"
    B = "B"
    C = "C"
    RESERVE = "储备"


class ProjectStage(str, Enum):
    """项目阶段"""
    IDEA = "创意构思"
    RESEARCH = "需求调研"
    DESIGN = "方案设计"
    DEVELOP = "实验研发"
    PROTOTYPE = "原型制作"
    TEST = "用户测试"
    BUSINESS = "商业验证"
    DECLARE = "成果申报"
    COMPETE = "参赛打磨"
    PAUSED = "暂停"
    TERMINATED = "终止归档"


class TrafficLight(str, Enum):
    """红黄绿灯状态"""
    GREEN = "绿"
    YELLOW = "黄"
    RED = "红"


class TaskStatus(str, Enum):
    """任务状态"""
    TODO = "待开始"
    DOING = "进行中"
    BLOCKED = "阻塞"
    DONE = "已完成"
    CANCELLED = "已取消"


class TicketType(str, Enum):
    """工单类型"""
    PROJECT = "项目"
    COMPETITION = "赛事"
    CONTENT = "内容"
    RECRUIT = "招新"
    ADMIN = "行政"
    ACTIVITY = "活动"
    COOPERATION = "外联"
    OTHER = "其他"


class TicketStatus(str, Enum):
    """工单状态"""
    OPEN = "待受理"
    IN_PROGRESS = "处理中"
    PENDING_APPROVAL = "待审批"
    DONE = "已完成"
    CLOSED = "已关闭"


class ContentType(str, Enum):
    """内容类型"""
    NEWS = "新闻留档"
    KNOWLEDGE = "知识内容"
    RECRUIT = "招募转化"


class PermissionLevel(str, Enum):
    """AI权限等级"""
    L1 = "L1-信息检索"
    L2 = "L2-草稿生成"
    L3 = "L3-多步编排"
    L4 = "L4-外部动作"


class GateStatus(str, Enum):
    """人工闸门状态"""
    NOT_TRIGGERED = "未触发"
    PENDING = "待审批"
    APPROVED = "已通过"
    REJECTED = "已驳回"


# ============ 通用基类 ============

@dataclass
class BaseObject:
    """所有数据对象的基类，包含4个通用字段"""
    id: str = field(default_factory=lambda: str(uuid.uuid4())[:8])
    status: str = ""
    source: str = ""
    last_updated: str = field(default_factory=lambda: datetime.now().strftime("%Y-%m-%d %H:%M"))
    verification: str = VerificationStatus.PENDING.value

    def to_dict(self) -> Dict[str, Any]:
        return asdict(self)

    @classmethod
    def from_dict(cls, data: Dict[str, Any]):
        return cls(**{k: v for k, v in data.items() if k in cls.__dataclass_fields__})


# ============ 八大核心对象 ============

@dataclass
class Project(BaseObject):
    """项目对象"""
    name: str = ""
    level: str = ProjectLevel.RESERVE.value
    stage: str = ProjectStage.IDEA.value
    goal: str = ""
    sole_leader: str = ""  # 唯一负责人
    collaborators: List[str] = field(default_factory=list)
    support_departments: List[str] = field(default_factory=list)
    deliverables: str = ""  # 可验收交付物
    milestones: List[Dict[str, str]] = field(default_factory=list)  # [{name, date, status}]
    resources: str = ""  # 资源与约束
    dependencies: str = ""
    risks: str = ""
    help_contact: str = ""  # 求助对象
    traffic_light: str = TrafficLight.GREEN.value
    review_date: str = ""  # 复审时间
    termination_criteria: str = ""  # 继续/调整/终止标准
    competition_links: List[str] = field(default_factory=list)
    member_links: List[str] = field(default_factory=list)
    asset_links: List[str] = field(default_factory=list)
    weekly_commitment: str = ""  # 本周承诺
    last_week_delivery: str = ""  # 上周交付
    # V1.4.1 新增字段
    project_source: str = ""  # 项目来源
    leader_phone: str = ""  # 负责人电话
    leader_email: str = ""  # 负责人邮箱
    honors: str = ""  # 所获荣誉
    achievements: str = ""  # 项目成果
    patents: str = ""  # 专利和软著
    logo: str = ""  # 项目LOGO
    video: str = ""  # 项目视频
    bp: str = ""  # 项目BP
    ppt: str = ""  # 项目展示PPT
    bound_leader: str = ""  # 绑定负责人账号


@dataclass
class Task(BaseObject):
    """任务对象"""
    project_id: str = ""
    project_name: str = ""
    name: str = ""
    leader: str = ""  # 负责人
    collaborators: List[str] = field(default_factory=list)
    deadline: str = ""  # 截止时间
    deliverable: str = ""  # 交付物
    acceptance_criteria: str = ""  # 验收标准
    dependencies: str = ""
    risks: str = ""
    help_contact: str = ""  # 风险/求助对象
    task_status: str = TaskStatus.TODO.value
    priority: str = "中"  # 高/中/低


@dataclass
class Member(BaseObject):
    """成员对象"""
    name: str = ""
    student_id: str = ""  # 学号
    code_name: str = ""  # 代号（脱敏用）
    grade: str = ""
    major: str = ""
    department: str = ""
    position: str = ""  # 职位（部长/副部长/干事等）
    role: str = ""  # 系统角色（社长/副社长/部长/成员）
    phone: str = ""
    email: str = ""
    ability_tags: List[str] = field(default_factory=list)
    weekly_hours: int = 0  # 投入时间（小时/周）
    main_project: str = ""  # 主项目（原则上只一个）
    training_stage: str = ""  # 培养阶段：0-30天/31-60天/61-90天/已成熟
    authorization_scope: str = ""
    join_date: str = ""
    delivery_records: List[Dict[str, str]] = field(default_factory=list)


@dataclass
class Competition(BaseObject):
    """赛事对象"""
    official_name: str = ""  # 规范全称
    short_name: str = ""
    level: str = ""  # 级别
    category: str = ""  # 类别/赛道
    organizer: str = ""  # 主办单位
    edition: str = ""  # 届次
    official_source: str = ""  # 官方来源链接
    official_deadline: str = ""  # 官方截止
    internal_deadline: str = ""  # 内部截止（提前3-7天）
    school_deadline: str = ""  # 校内截止
    key_nodes: List[Dict[str, str]] = field(default_factory=list)  # [{node, date, source}]
    eligibility: str = ""  # 参赛资格
    materials: str = ""  # 材料清单
    linked_projects: List[str] = field(default_factory=list)
    fee: str = ""
    school_teacher: str = ""  # 校内负责老师
    club_contact: str = ""  # 社团对接人
    current_phase: str = ""
    next_node: str = ""
    next_node_date: str = ""
    days_remaining: int = 0
    time_alert: str = ""  # 已逾期/紧急/临期/关注/正常
    awards: List[Dict[str, str]] = field(default_factory=list)
    priority: int = 0  # 优先级：国创赛3/iCAN-CUBEC2/其他1
    # V1.4.1 新增字段
    logo: str = ""  # 比赛LOGO
    follow_leader: str = ""  # 社团跟进负责人
    follow_contact: str = ""  # 跟进负责人联系方式
    team_info: str = ""  # 组队信息
    school_contact: str = ""  # 校赛对接人
    schedule_progress: str = ""  # 赛程进度
    award_count: str = ""  # 获奖数量
    result: str = ""  # 参赛结果


@dataclass
class Decision(BaseObject):
    """会议/决策记录"""
    date: str = ""
    topic: str = ""  # 议题
    facts_and_sources: str = ""  # 已知事实与来源
    options: str = ""  # 可选方案
    impacts_and_risks: str = ""  # 影响与风险
    decision: str = ""  # 决策
    decision_maker: str = ""  # 决策人
    effective_date: str = ""  # 生效日期
    review_date: str = ""  # 复审日期
    related_tasks: List[str] = field(default_factory=list)  # 关联待办（任务ID）
    change_log: str = ""


@dataclass
class Content(BaseObject):
    """内容对象"""
    content_type: str = ContentType.NEWS.value  # 新闻留档/知识/招募转化
    title: str = ""
    audience: str = ""  # 目标读者
    goal: str = ""  # 目标问题
    core_promise: str = ""  # 核心承诺
    fact_sources: str = ""  # 事实来源
    leader: str = ""  # 负责人
    review_status: str = ""  # 审核状态：事实审核/编辑审核/品牌审核/已通过
    cta: str = ""  # 唯一行动入口
    effect_data: Dict[str, Any] = field(default_factory=dict)  # 效果数据
    draft: str = ""  # 草稿内容
    publish_date: str = ""
    channels: List[str] = field(default_factory=list)
    ai_generated: bool = True  # AI草拟标记


@dataclass
class Cooperation(BaseObject):
    """合作对象"""
    partner_name: str = ""  # 对方
    goal: str = ""  # 目标
    contact_person: str = ""  # 联系人
    mutual_commitments: str = ""  # 双方承诺
    next_step: str = ""  # 下一步
    deadline: str = ""  # 截止
    output: str = ""  # 产出
    risks: str = ""
    review: str = ""  # 复盘
    linked_projects: List[str] = field(default_factory=list)
    linked_activities: List[str] = field(default_factory=list)


@dataclass
class Asset(BaseObject):
    """资产对象"""
    name: str = ""
    category: str = ""  # 项目材料/演示资产/证据资产/传播资产/方法资产/模板/案例/SOP
    owner: str = ""  # 所有者
    version: str = "V1.0"
    source: str = ""
    update_time: str = ""
    permission: str = ""  # 权限/可见范围
    linked_object_type: str = ""  # 关联对象类型
    linked_object_id: str = ""
    file_path: str = ""
    tags: List[str] = field(default_factory=list)


@dataclass
class Ticket(BaseObject):
    """工单对象"""
    ticket_no: str = ""
    ticket_type: str = TicketType.OTHER.value
    priority: str = "中"
    requester: str = ""  # 发起方
    assignee: str = ""  # 承接方/人
    created_time: str = ""
    expected_delivery: str = ""  # 期望交付
    actual_completion: str = ""
    ticket_status: str = TicketStatus.OPEN.value
    description: str = ""  # 需求描述
    acceptance_criteria: str = ""  # 验收标准
    linked_object_type: str = ""
    linked_object_id: str = ""
    permission_level: str = PermissionLevel.L2.value
    gate_status: str = GateStatus.NOT_TRIGGERED.value
    gate_approver: str = ""
    gate_comment: str = ""
    gate_time: str = ""
    time_spent: str = ""
    rework_count: int = 0
    quality_score: int = 0
    experience_notes: List[str] = field(default_factory=list)
    asset_path: str = ""


# ============ 管理日报数据结构 ============

@dataclass
class DailyReport:
    """管理日报"""
    date: str = field(default_factory=lambda: date.today().strftime("%Y-%m-%d"))
    red_risks: List[Dict[str, str]] = field(default_factory=list)  # 红色风险与硬截止
    status_changes: List[Dict[str, str]] = field(default_factory=list)  # 状态变化
    missing_fields: List[Dict[str, str]] = field(default_factory=list)  # 缺失负责人/交付物/验收标准
    top3_tasks: List[Dict[str, str]] = field(default_factory=list)  # 今日只做三件事
    pending_decisions: List[Dict[str, str]] = field(default_factory=list)  # 待拍板问题（最多3个）

    def to_markdown(self) -> str:
        lines = [f"# Winner Commons管理日报 · {self.date}", ""]
        lines.append("## 1. 红色风险与硬截止")
        if self.red_risks:
            for i, r in enumerate(self.red_risks, 1):
                lines.append(f"{i}. **{r.get('item', '')}** | 负责人：{r.get('leader', '待确认')} | 截止：{r.get('deadline', '')} | 状态：{r.get('status', '')}")
        else:
            lines.append("暂无红色风险。")
        lines.append("")
        lines.append("## 2. 状态变化（只报变化）")
        if self.status_changes:
            for c in self.status_changes:
                lines.append(f"- **{c.get('object', '')}**：{c.get('change', '')} | 影响：{c.get('impact', '')}")
        else:
            lines.append("近期无重大状态变化。")
        lines.append("")
        lines.append("## 3. 缺失负责人/交付物/验收标准的事项")
        if self.missing_fields:
            for m in self.missing_fields:
                lines.append(f"- **{m.get('item', '')}** | 缺失：{m.get('missing', '')} | 建议：{m.get('suggestion', '')}")
        else:
            lines.append("所有事项字段完整。")
        lines.append("")
        lines.append("## 4. 今日只做三件事")
        for i, t in enumerate(self.top3_tasks[:3], 1):
            lines.append(f"{i}. **{t.get('task', '')}** | 负责人：{t.get('leader', '')} | 预期交付：{t.get('deliverable', '')}")
        lines.append("")
        lines.append("## 5. 需要管理层拍板的问题（最多3个）")
        if self.pending_decisions:
            for i, d in enumerate(self.pending_decisions[:3], 1):
                lines.append(f"{i}. **{d.get('question', '')}**")
                lines.append(f"   - 背景：{d.get('background', '')}")
                lines.append(f"   - 可选方案：{d.get('options', '')}")
                lines.append(f"   - 建议：{d.get('suggestion', '')}")
        else:
            lines.append("暂无待拍板事项。")
        lines.append("")
        lines.append("---")
        lines.append("*本日报由 Winner Commons管理层 Agent 助理自动生成，所有数据需人工确认。*")
        return "\n".join(lines)


@dataclass
class WeeklyReview:
    """周度项目评审"""
    week_start: str = ""
    projects: List[Dict[str, Any]] = field(default_factory=list)

    def to_markdown(self) -> str:
        lines = [f"# Winner Commons周度项目评审 · {self.week_start} 起", ""]
        lines.append("| 项目 | 负责人 | 等级 | 状态 | 本周交付 | 下周里程碑 | 风险/求助 | 建议 |")
        lines.append("|------|--------|------|------|----------|-----------|----------|------|")
        for p in self.projects:
            lines.append(f"| {p.get('name', '')} | {p.get('sole_leader', '待确认')} | {p.get('level', '')} | {p.get('traffic_light', '')} | {p.get('last_week_delivery', '')} | {p.get('weekly_commitment', '')} | {p.get('risks', '')} | {p.get('suggestion', '')} |")
        lines.append("")
        lines.append("---")
        lines.append("*本周度评审由 Winner Commons管理层 Agent 助理自动生成，需人工确认后生效。*")
        return "\n".join(lines)
