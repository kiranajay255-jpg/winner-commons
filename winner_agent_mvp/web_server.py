#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
Winner 青创社管理层助理 Agent - Web 服务器
版本从 config/settings.json 单一来源读取
启动: python web_server.py [端口]
默认端口: 8080
"""

import sys
import os
import json
import traceback
import time
import threading
import mimetypes
from email import policy
from email.parser import BytesParser
from http.server import HTTPServer, BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, quote, unquote
import secrets
from dataclasses import asdict, is_dataclass

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

# ========== 错误日志（用于定位EXE打包后崩溃问题）==========
ERROR_LOG = os.path.join(os.environ.get("WINNER_AGENT_LOGS_DIR", os.getcwd()), "web_server_error.log")

def log_web_error(msg):
    try:
        with open(ERROR_LOG, "a", encoding="utf-8") as f:
            f.write(f"\n[{time.strftime('%Y-%m-%d %H:%M:%S')}]\n{msg}\n")
    except:
        pass

def log_web_info(msg):
    try:
        with open(ERROR_LOG, "a", encoding="utf-8") as f:
            f.write(f"[INFO] {msg}\n")
    except:
        pass

# Keep diagnostic history across restarts; local launcher selects an isolated log directory.

log_web_info(f"web_server模块加载，工作目录: {os.getcwd()}")
log_web_info(f"Python版本: {sys.version}")
log_web_info(f"默认编码: {sys.getdefaultencoding()}")

from core import (
    storage, permission_manager,
    project_engine, competition_engine, ticket_engine,
    task_engine, decision_engine, report_generator, ai_service,
    audit_logger, auth_manager, v151_service, knowledge_service, mall_service, analytics_service, business_boundary
)
from core.version import VERSION
from update_center import UpdateCenter, UpdateError
update_center = UpdateCenter(storage)
from governance import Governance, GovernanceError
governance = Governance(storage, auth_manager)
from resource_center import ResourceCenter
resource_center = ResourceCenter(governance)
from todo_center import TodoCenter, TodoError
todo_center = TodoCenter(storage, knowledge_service, resource_center)
from community import Community, CommunityError
community = Community(storage.db_path, lambda: {name: dict(name=user.name) for name,user in auth_manager.users.items()})
from offline_workspace import OfflineWorkspace, OfflineError
def workspace_host_id():
    from pathlib import Path
    runtime=Path(os.environ.get('WINNER_AGENT_LOCAL_HOME',storage.data_dir))/'runtime.json'
    if runtime.is_file():return json.loads(runtime.read_text(encoding='utf8'))['home_id']
    value=storage.load_blob('offline_host_identity',{})
    if not value:
        value={'id':secrets.token_hex(16)};storage.save_blob('offline_host_identity',value)
    return value['id']
offline_workspace = OfflineWorkspace(storage.db_path, workspace_host_id(), todo_center, resource_center)
from record_center import RecordCenter
record_center = RecordCenter(storage)
def ensure_mentor_catalog(storage):
    return storage.get_all("mentor")
from public_proposals import ProposalStore, ProposalError, MAX_BODY_BYTES
from site_stats import get_site_stats
from http_security import ALLOWED_ORIGINS, REQUEST_LIMITER, BoundedHTTPServer, client_ip, invalidate_sessions
from safe_web_fetch import fetch_public_text

_proposal_store = None
_proposal_store_lock = threading.Lock()

def get_proposal_store():
    global _proposal_store
    with _proposal_store_lock:
        if _proposal_store is None:
            data_dir = os.environ.get("WINNER_AGENT_DATA_DIR", os.path.join(os.getcwd(), "data"))
            _proposal_store = ProposalStore(data_dir)
        return _proposal_store

from core.attachments import attachment_manager

AI_SKILLS = {
    "project_proposal": {"name": "生成立项申请书", "description": "形成项目立项申请书草稿", "first_question": "请先告诉我项目名称、要解决的问题和预期目标。"},
    "daily_report": {"name": "生成日报简报", "description": "汇总当前治理数据形成日报简报", "first_question": "日报重点想面向谁？是否有必须强调的事项？"},
    "weekly_report": {"name": "生成周报文字版", "description": "汇总项目、任务和赛事形成周报", "first_question": "本周周报的时间范围和最关注的管理问题是什么？"},
    "gonogo": {"name": "Go/No-Go五问评估", "description": "评估项目是否适合参加指定赛事", "first_question": "请提供赛事名称、项目名称和当前项目进展。"},
    "match_competition": {"name": "赛事-项目匹配", "description": "匹配赛事机会与现有项目", "first_question": "请描述赛事要求或粘贴赛事通知摘要。"},
    "policy_qa": {"name": "制度查询", "description": "基于知识库回答制度问题并标注来源", "first_question": "你要查询哪一项制度或治理流程？"},
    "activity_plan": {"name": "活动策划草稿", "description": "形成目标、流程、分工、预算与验收清单；不自动发布", "first_question": "请提供活动目标、对象、人数、时间和预算上限。", "version": "V2.2", "output": "策划草稿及待确认项"},
    "meeting_minutes": {"name": "会议整理", "description": "从会议记录提取决议、负责人、期限及待确认事项", "first_question": "请提供会议记录和会议日期；没有明确决定的讨论会保留为待确认。", "version": "V2.2", "output": "决议与行动清单草稿"},
    "project_review": {"name": "项目复盘", "description": "对照计划和实际成果整理差异、经验及改进任务", "first_question": "请提供项目目标、计划、实际结果与可核实的记录。", "version": "V2.2", "output": "复盘草稿及证据缺口"},
}
for _skill_id, _inputs in {
    'activity_plan': ['目标', '对象与人数', '时间', '预算上限', '事实来源'],
    'meeting_minutes': ['会议日期', '原始记录', '明确决议', '待确认讨论'],
    'project_review': ['计划目标', '实际结果', '成果证据', '差异与限制'],
}.items():
    AI_SKILLS[_skill_id].update(inputs=_inputs, approval='草稿须人工审核，不自动写业务数据', permissions='仅使用本人主动提供的材料；制度引用先按用户权限检索', failure='生成失败须提示；缺项列为待确认')

from skill_catalog import SkillCatalog
from assistant_runtime import AssistantRuntime
skill_catalog = SkillCatalog(governance,AI_SKILLS)
assistant_runtime = AssistantRuntime(governance,skill_catalog,knowledge_service,ai_service)

# V1.4 积分模块（可选导入，失败不影响核心功能）
try:
    from core import points_manager
    log_web_info("积分模块加载成功")
except Exception as e:
    points_manager = None
    log_web_error(f"积分模块加载失败: {e}")

# V1.4.1 备份模块（可选导入）
try:
    from core import backup_manager
    log_web_info("备份模块加载成功")
except Exception as e:
    backup_manager = None
    log_web_error(f"备份模块加载失败: {e}")

# Web目录：优先当前工作目录，其次模块同级（兼容打包后运行）
_candidate_web_dirs = [
    os.path.join(os.getcwd(), "web"),
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "web"),
]
_configured_web_dir = os.environ.get("WINNER_AGENT_WEB_DIR", "").strip()
if _configured_web_dir:
    if not os.path.isabs(_configured_web_dir):
        _configured_web_dir = os.path.join(os.path.dirname(os.path.abspath(__file__)), _configured_web_dir)
    WEB_DIR = os.path.abspath(_configured_web_dir)
else:
    WEB_DIR = next((d for d in _candidate_web_dirs if os.path.exists(os.path.join(d, "index.html"))), _candidate_web_dirs[0])
LOGO_MAPPING = {}
try:
    with open(os.path.join(WEB_DIR, "logos", "logo_mapping.json"), "r", encoding="utf-8") as stream:
        LOGO_MAPPING = json.load(stream)
except (OSError, ValueError):
    pass


class AgentHandler(BaseHTTPRequestHandler):
    """HTTP请求处理器"""

    server_version = "Winner"
    sys_version = ""

    def setup(self):
        super().setup()
        self.connection.settimeout(20)

    def _admit_api_request(self, path, method):
        origin = self.headers.get("Origin", "")
        if method == "POST" and origin and origin not in ALLOWED_ORIGINS:
            self._send_json({"success": False, "message": "来源不受支持"}, 403)
            return False
        ip = client_ip(self.client_address[0], self.headers.get("X-Real-IP", ""))
        rules = [("api-global", 2000, 60), ("api-ip:" + ip, 300, 60)]
        if path == "/api/auth/login":
            rules.append(("login-ip:" + ip, 120, 300))
        elif path == "/api/auth/register":
            rules.extend([("register-ip:" + ip, 10, 3600), ("register-global", 100, 3600)])
        elif path == "/api/public/site-stats":
            rules.append(("stats-ip:" + ip, 120, 60))
        if not REQUEST_LIMITER.allow(rules):
            log_web_info(f"安全限流: {path}")
            self._send_json({"success": False, "message": "请求过于频繁，请稍后再试"}, 429)
            return False
        return True

    # 仅登录/注册公开；其余 API 默认拒绝未登录请求。
    PUBLIC_GET_PATHS = set()
    PUBLIC_POST_PATHS = {"/api/auth/login", "/api/auth/register", "/api/public/site-stats"}

    # P0 基础角色矩阵。更细粒度的账号/功能授权在此基础上配置。
    ROLE_LEVELS = {"成员": 1, "部长": 2, "副社长": 3, "社长": 4}
    ROLE_REQUIRED = {
        "/api/mentor/create": "部长",
        "/api/mentor/update": "部长",
        "/api/notification/update": "副社长",
        "/api/ticket/update": "部长",
        "/api/cooperation/update": "部长",
        "/api/cooperation/create": "部长",
        "/api/task/create": "部长",
        "/api/notification/create": "副社长",
        "/api/permissions": "社长",
        "/api/permissions/update": "社长",
        "/api/auth/users": "副社长",
        "/api/invite-codes": "副社长",
        "/api/invite-code/generate": "副社长",
        "/api/auth/update-role": "社长",
        "/api/auth/create-user": "社长",
        "/api/auth/reset-password": "社长",
        "/api/auth/delete-user": "社长",
        "/api/project/create": "部长",
        "/api/project/update": "部长",
        "/api/project/set-traffic-light": "部长",
        "/api/project/delete": "副社长",
        "/api/competition/create": "部长",
        "/api/competition/update": "部长",
        "/api/competition/delete": "副社长",
        "/api/project/sort": "副社长",
        "/api/project/feature": "副社长",
        "/api/competition/sort": "副社长",
        "/api/audit/logs": "副社长",
        "/api/audit/stats": "副社长",
        "/api/backup/list": "副社长",
        "/api/backup/stats": "副社长",
        "/api/backup/create": "副社长",
        "/api/backup/restore": "社长",
        "/api/backup/delete": "社长",
        "/api/points/pending": "部长",
        "/api/points/all-accounts": "部长",
        "/api/points/add": "部长",
        "/api/points/approve": "部长",
        "/api/points/deduct": "副社长",
        "/api/gate/approve": "部长",
        "/api/badge/definition/create": "社长",
        "/api/badge/definition/update": "社长",
        "/api/badge/award/review": "部长",
        "/api/badge/award/revoke": "副社长",
        "/api/badge/awards": "部长",
        "/api/activity/dashboard": "部长",
        "/api/activity-proposals": "部长",
        "/api/activity-proposal/update": "部长",
        "/api/activity/config": "社长",
        "/api/activity/remind": "部长",
        "/api/task/claim": "成员",
        "/api/work-log/create": "成员",
        "/api/project/closure/start": "部长",
        "/api/project/closure/review": "部长",
        "/api/project/closure/approve": "副社长",
        "/api/project/closure/finalize": "副社长",
        "/api/knowledge/create": "成员",
        "/api/knowledge/import-url": "成员",
        "/api/knowledge/search": "成员",
        "/api/knowledge/ask": "成员",
        "/api/knowledge/transition": "部长",
        "/api/knowledge/assets": "成员",
        "/api/keys": "部长",
        "/api/key/create": "部长",
        "/api/key/test": "部长",
        "/api/key/revoke": "副社长",
        "/api/mall/products": "成员",
        "/api/mall/orders": "成员",
        "/api/mall/dashboard": "部长",
        "/api/mall/product/save": "部长",
        "/api/mall/order/approve": "部长",
        "/api/mall/order/deliver": "部长",
        "/api/mall/order/cancel": "副社长",
        "/api/analytics/dashboard": "部长",
        "/api/v1/business/schemas": "部长",
        "/api/v1/business/customers": "部长",
        "/api/v1/business/projects": "部长",
        "/api/v1/business/deliveries": "部长",
        "/api/v1/business/finance-contracts": "社长",
        "/api/v1/business/customer/create": "副社长",
        "/api/v1/business/project/create": "部长",
        "/api/v1/business/project/copy-social": "部长",
        "/api/v1/business/delivery/create": "部长",
        "/api/v1/business/finance-contract/create": "社长",
    }
    SECURITY_FLOOR = {
        "/api/permissions": "社长",
        "/api/permissions/update": "社长",
        "/api/auth/update-role": "社长",
        "/api/auth/create-user": "社长",
        "/api/auth/reset-password": "社长",
        "/api/auth/delete-user": "社长",
        "/api/backup/restore": "社长",
        "/api/backup/delete": "社长",
    }
    ACCESS_CONTROL_PATH = os.path.join(
        os.environ.get("WINNER_AGENT_CONFIG_DIR", os.path.join(os.getcwd(), "config")),
        "access_control.json")

    @classmethod
    def _role_requirements(cls):
        """加载可配置角色矩阵；关键安全接口保持社长权限底线。"""
        requirements = dict(cls.ROLE_REQUIRED)
        try:
            with open(cls.ACCESS_CONTROL_PATH, "r", encoding="utf-8") as handle:
                configured = json.load(handle).get("role_required", {})
            for api_path, role in configured.items():
                if isinstance(api_path, str) and role in cls.ROLE_LEVELS:
                    floor = cls.SECURITY_FLOOR.get(api_path)
                    if not floor or cls.ROLE_LEVELS[role] >= cls.ROLE_LEVELS[floor]:
                        requirements[api_path] = role
        except (OSError, ValueError, TypeError):
            pass
        requirements.update(cls.SECURITY_FLOOR)
        return requirements

    @classmethod
    def _save_role_requirements(cls, requirements):
        allowed = {}
        for api_path, role in requirements.items():
            if not isinstance(api_path, str) or not api_path.startswith("/api/") or role not in cls.ROLE_LEVELS:
                raise ValueError("权限矩阵包含无效接口或角色")
            floor = cls.SECURITY_FLOOR.get(api_path)
            if floor and cls.ROLE_LEVELS[role] < cls.ROLE_LEVELS[floor]:
                raise ValueError(f"{api_path} 不得低于{floor}权限")
            allowed[api_path] = role
        allowed.update(cls.SECURITY_FLOOR)
        os.makedirs(os.path.dirname(cls.ACCESS_CONTROL_PATH), exist_ok=True)
        temp_path = cls.ACCESS_CONTROL_PATH + ".tmp"
        with open(temp_path, "w", encoding="utf-8") as handle:
            json.dump({"role_required": allowed}, handle, ensure_ascii=False, indent=2)
        os.replace(temp_path, cls.ACCESS_CONTROL_PATH)

    def _bearer_token(self):
        """只从 Authorization 请求头读取会话令牌，避免令牌出现在 URL 或业务字段中。"""
        value = self.headers.get("Authorization", "")
        if value.lower().startswith("bearer "):
            return value[7:].strip()
        return ""

    def _require_auth(self, method, path):
        """统一认证与基础角色检查；返回用户或 None（响应已发送）。"""
        public = self.PUBLIC_GET_PATHS if method == "GET" else self.PUBLIC_POST_PATHS
        if path in public:
            return None
        user = auth_manager.verify_token(self._bearer_token())
        if not user:
            self._send_json({"success": False, "message": "未登录或会话已过期"}, 401)
            return None
        required = self._role_requirements().get(path)
        if path in ("/api/project/delete", "/api/competition/delete") and user.role not in ("社长", "副社长"):
            self._send_json({"success": False, "message": "权限不足，仅社长或副社长可删除项目/比赛"}, 403)
            return None
        if path in ("/api/project/create", "/api/project/update", "/api/project/set-traffic-light"):
            if self.ROLE_LEVELS.get(user.role, 0) == self.ROLE_LEVELS["部长"] and "项目" not in (user.department or ""):
                self._send_json({"success": False, "message": "只有项目部部长可以管理项目"}, 403)
                return None
        if path in ("/api/competition/create", "/api/competition/update"):
            if self.ROLE_LEVELS.get(user.role, 0) == self.ROLE_LEVELS["部长"] and "赛事" not in (user.department or ""):
                self._send_json({"success": False, "message": "只有赛事部部长可以管理比赛"}, 403)
                return None
        if required and self.ROLE_LEVELS.get(user.role, 0) < self.ROLE_LEVELS[required]:
            self._send_json({"success": False, "message": f"权限不足，需要{required}及以上权限"}, 403)
            return None
        self.request_user = user
        return user

    def _send_json(self, data, status=200):
        if status >= 500:
            data = {"success": False, "message": "服务暂不可用，请稍后重试"}
        payload = json.dumps(data, ensure_ascii=False, indent=2).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(payload)))
        origin = self.headers.get("Origin", "")
        if origin in ALLOWED_ORIGINS:
            self.send_header("Access-Control-Allow-Origin", origin)
            self.send_header("Vary", "Origin")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(payload)

    def _send_html(self, content, status=200):
        self.send_response(status)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.end_headers()
        self.wfile.write(content.encode("utf-8"))

    def _send_file(self, filepath, content_type="text/html; charset=utf-8"):
        log_web_info(f"_send_file开始: {filepath}, 存在: {os.path.exists(filepath)}")
        if os.path.exists(filepath):
            try:
                with open(filepath, "r", encoding="utf-8") as f:
                    content = f.read()
                    if filepath.endswith("index.html"):
                        import html
                        content = content.replace("<h2>协作工作台</h2>", "<h2>" + html.escape(os.getenv("COMMONS_ORG", "协作工作台")) + "</h2>")
                log_web_info(f"_send_file读取成功: {len(content)} 字符")
                self.send_response(200)
                self.send_header("Content-Type", content_type)
                self.send_header("Content-Length", str(len(content.encode("utf-8"))))
                self.end_headers()
                self.wfile.write(content.encode("utf-8"))
                log_web_info("_send_file写入成功")
            except Exception as e:
                log_web_error(f"_send_file异常: {e}\n{traceback.format_exc()}")
                try:
                    self._send_json({"error": f"文件读取失败: {e}"}, 500)
                except:
                    pass
        else:
            self._send_json({"error": "文件不存在"}, 404)

    def _send_binary_file(self, filepath):
        """仅发送 WEB_DIR 内的静态二进制资源。"""
        root = os.path.realpath(WEB_DIR)
        target = os.path.realpath(filepath)
        if os.path.commonpath([root, target]) != root or not os.path.isfile(target):
            self._send_json({"success": False, "message": "静态资源不存在"}, 404)
            return
        try:
            with open(target, "rb") as stream:
                content = stream.read()
            self.send_response(200)
            self.send_header("Content-Type", mimetypes.guess_type(target)[0] or "application/octet-stream")
            self.send_header("Content-Length", str(len(content)))
            self.send_header("X-Content-Type-Options", "nosniff")
            self.end_headers()
            self.wfile.write(content)
        except OSError as exc:
            log_web_error(f"静态资源读取失败: {exc}")
            self._send_json({"success": False, "message": "静态资源读取失败"}, 500)

    @staticmethod
    def _with_competition_logo(competition):
        """将已导入的本地赛事Logo映射为可访问地址，不覆盖人工填写的logo。"""
        item = dict(competition)
        if not item.get("logo"):
            filename = LOGO_MAPPING.get(item.get("official_name", "")) or LOGO_MAPPING.get(item.get("short_name", ""))
            if filename and os.path.isfile(os.path.join(WEB_DIR, "logos", filename)):
                item["logo_url"] = "/web/logos/" + quote(filename)
        elif str(item["logo"]).startswith(("https://", "http://", "/")):
            item["logo_url"] = item["logo"]
        return item

    def do_GET(self):
        try:
            parsed = urlparse(self.path)
            path = parsed.path
            query = parse_qs(parsed.query)
            log_web_info(f"GET请求: {path}")

            # 静态文件
            if path == "/" or path == "/index.html":
                self._send_file(os.path.join(WEB_DIR, "index.html"))
                return

            if path.startswith("/web/"):
                relative = unquote(path[len("/web/"):])
                self._send_binary_file(os.path.join(WEB_DIR, relative))
                return

            # V2.0 独立入口的脚本、样式和其他静态资源。
            if path not in ("", "/") and not path.startswith("/api/"):
                relative = unquote(path.lstrip("/"))
                target = os.path.join(WEB_DIR, relative)
                if os.path.isfile(target):
                    self._send_binary_file(target)
                    return

            # API路由
            if path.startswith("/api/"):
                if not self._admit_api_request(path, "GET"):
                    return
                if path not in self.PUBLIC_GET_PATHS and not self._require_auth("GET", path):
                    return
                self._handle_api_get(path, query)
                return

            self._send_json({"error": "路径不存在"}, 404)
        except Exception as e:
            error_msg = f"GET请求处理失败: {urlparse(self.path).path}\n错误: {e}\n{traceback.format_exc()}"
            log_web_error(error_msg)
            try:
                self._send_json({"error": f"服务器内部错误: {e}", "success": False}, 500)
            except:
                pass

    def _handle_public_activity_proposal(self):
        """Only the official site may submit small JSON proposals."""
        if self.headers.get("Origin", "") != "http://127.0.0.1:8080":
            self._send_json({"success": False, "message": "来源不受支持"}, 403)
            return
        if not self.headers.get("Content-Type", "").lower().startswith("application/json"):
            self._send_json({"success": False, "message": "仅接受 JSON"}, 415)
            return
        raw_length = self.headers.get("Content-Length", "")
        if not raw_length.isdigit() or not 0 < int(raw_length) <= MAX_BODY_BYTES:
            self._send_json({"success": False, "message": "请求体不能超过 4KB"}, 413)
            return
        try:
            data = json.loads(self.rfile.read(int(raw_length)).decode("utf-8"))
            store = get_proposal_store()
            ip = store.client_ip(self.client_address[0], self.headers.get("X-Forwarded-For", ""))
            proposal_id = store.submit(data, ip)
            self._send_json({"success": True, "id": proposal_id}, 201)
        except (UnicodeDecodeError, json.JSONDecodeError):
            self._send_json({"success": False, "message": "JSON 格式有误"}, 400)
        except ProposalError as exc:
            self._send_json({"success": False, "message": str(exc)}, exc.status)

    def _handle_public_site_stats(self):
        if self.headers.get("Origin", "") != "http://127.0.0.1:8080":
            self._send_json({"success": False, "message": "来源不受支持"}, 403)
            return
        if not self.headers.get("Content-Type", "").lower().startswith("application/json"):
            self._send_json({"success": False, "message": "仅接受 JSON"}, 415)
            return
        raw_length = self.headers.get("Content-Length", "")
        if not raw_length.isdigit() or not 1 <= int(raw_length) <= 256:
            self._send_json({"success": False, "message": "请求格式有误"}, 400)
            return
        try:
            data = json.loads(self.rfile.read(int(raw_length)).decode("utf-8"))
            counts = get_site_stats().record_view(data.get("visitor_id") if isinstance(data, dict) else None)
            self._send_json({"success": True, **counts})
        except (UnicodeDecodeError, json.JSONDecodeError, ValueError):
            self._send_json({"success": False, "message": "访客标识无效"}, 400)

    def do_POST(self):
        # 最开头记录非敏感诊断信息；禁止把Bearer Token/Cookie写入日志。
        try:
            with open(ERROR_LOG, "a", encoding="utf-8") as f:
                f.write(
                    f"[DEBUG] do_POST被调用, path={urlparse(self.path).path}, "
                    f"content_type={self.headers.get('Content-Type', '')}, "
                    f"content_length={self.headers.get('Content-Length', '')}, "
                    f"origin={self.headers.get('Origin', '')}\n"
                )
        except:
            pass
        try:
            parsed = urlparse(self.path)
            path = parsed.path
            log_web_info(f"POST请求: {path}")

            if path.startswith("/api/"):
                if not self._admit_api_request(path, "POST"):
                    return
                if self.headers.get("Transfer-Encoding"):
                    self._send_json({"success": False, "message": "不支持的请求编码"}, 400)
                    return

            if path == "/api/public/activity-proposals":
                self._handle_public_activity_proposal()
                return
            if path == "/api/public/site-stats":
                self._handle_public_site_stats()
                return

            if path.startswith("/api/"):
                raw_length = self.headers.get("Content-Length", "0")
                if not raw_length.isdigit():
                    self._send_json({"success": False, "message": "请求长度无效"}, 400)
                    return
                content_length = int(raw_length)
                log_web_info(f"POST content_length: {content_length}")
                multipart = self.headers.get("Content-Type", "").lower().startswith("multipart/form-data")
                limit = 50 * 1024 * 1024 if multipart else 2 * 1024 * 1024
                if path in ("/api/auth/login", "/api/auth/register"):
                    limit = 16 * 1024
                if content_length > limit:
                    self._send_json({"success": False, "message": "请求体超过允许大小"}, 413)
                    return
                user = None
                if path not in self.PUBLIC_POST_PATHS:
                    user = self._require_auth("POST", path)
                    if not user:
                        return
                body_bytes = self.rfile.read(content_length) if content_length else b"{}"
                if self.headers.get("Content-Type", "").lower().startswith("multipart/form-data"):
                    if not user:
                        return
                    self._handle_multipart_upload(body_bytes, user, path)
                    return
                try:
                    body = body_bytes.decode("utf-8")
                    data = json.loads(body)
                except (UnicodeDecodeError, json.JSONDecodeError):
                    self._send_json({"success": False, "message": "JSON 格式有误"}, 400)
                    return
                if not isinstance(data, dict):
                    self._send_json({"success": False, "message": "JSON 必须是对象"}, 400)
                    return
                if path not in self.PUBLIC_POST_PATHS:
                    # 兼容现有业务函数，但身份以服务端验证结果为准。
                    data["_auth_username"] = user.username
                    data["_auth_role"] = user.role
                    data["token"] = self._bearer_token()
                    # 禁止客户端伪造审计操作者；业务字段仍可表达对象负责人。
                    data["operator"] = user.username
                    data["creator"] = user.username
                    data["applicant"] = user.username
                    data["approver"] = user.username
                    data["_idempotency_key"] = self.headers.get("Idempotency-Key", "") or data.get("idempotency_key", "")
                self._handle_api_post(path, data)
                log_web_info(f"POST处理完成: {path}")
                return

            self._send_json({"error": "路径不存在"}, 404)
        except Exception as e:
            error_msg = f"POST请求处理失败: {urlparse(self.path).path}\n错误: {e}\n{traceback.format_exc()}"
            log_web_error(error_msg)
            try:
                self._send_json({"error": f"服务器内部错误: {e}", "success": False}, 500)
            except:
                pass

    def _handle_multipart_upload(self, body: bytes, user, path: str):
        """处理附件上传；文件名只用于展示，磁盘名由服务端随机生成。"""
        if path != "/api/attachment/upload":
            self._send_json({"success": False, "message": "不支持的上传接口"}, 404)
            return
        content_type = self.headers.get("Content-Type", "")
        raw_message = (f"Content-Type: {content_type}\r\n"
                       "MIME-Version: 1.0\r\n\r\n").encode("utf-8") + body
        message = BytesParser(policy=policy.default).parsebytes(raw_message)
        file_item = None
        form_fields = {}
        for part in message.walk():
            if part.is_multipart():
                continue
            field_name = part.get_param("name", header="content-disposition")
            if field_name == "file":
                file_item = part
            elif field_name:
                form_fields[field_name] = part.get_content()
        filename = file_item.get_filename() if file_item else ""
        if not file_item or not filename:
            self._send_json({"success": False, "message": "缺少file文件字段"}, 400)
            return
        try:
            asset = attachment_manager.save(
                filename, file_item.get_payload(decode=True) or b"", user.username,
                form_fields.get("object_type", ""), form_fields.get("object_id", ""))
            audit_logger.log_create("附件", asset["id"], asset["name"], operator=user.username)
            knowledge = None
            if form_fields.get("object_type") == "knowledge_asset":
                try:
                    knowledge = knowledge_service.ingest_file(str(attachment_manager.resolve(asset)), form_fields.get("title", filename), form_fields.get("source_type", "内部资料"), form_fields.get("source_url", ""), {"department": form_fields.get("department", ""), "confidentiality": form_fields.get("confidentiality", "普通"), "attachment_id": asset["id"]}, user.username)
                except Exception as exc:
                    log_web_error(f"知识文件解析失败: {exc}")
            if knowledge and knowledge.get("success"):
                v151_service.record_event(user.username, "knowledge_saved", knowledge["asset"]["id"], 1, {"source_type": knowledge["asset"].get("source_type", "")})
            self._send_json({"success": True, "asset": asset, "knowledge": knowledge})
        except ValueError as exc:
            self._send_json({"success": False, "message": str(exc)}, 400)
        except Exception as exc:
            log_web_error(f"附件上传失败: {exc}\n{traceback.format_exc()}")
            self._send_json({"success": False, "message": "附件保存失败"}, 500)

    def _handle_api_get(self, path, query):
        if path == '/api/offline/drafts':
            try:self._send_json({'success':True,'data':offline_workspace.drafts(self.request_user,query.get('id',[None])[0])})
            except OfflineError as exc:self._send_json({'success':False,'message':str(exc)},exc.status)
            return
        if path == '/api/offline/snapshot':
            try:self._send_json({'success':True,'data':offline_workspace.snapshot(self.request_user)})
            except OfflineError as exc:self._send_json({'success':False,'message':str(exc)},exc.status)
            return
        if path in ('/api/community', '/api/community/entries'):
            try:
                result = community.snapshot(self.request_user) if path == '/api/community' else community.entries(self.request_user, query)
                self._send_json({'success': True, 'data': result})
            except CommunityError as exc:
                self._send_json({'success': False, 'message': str(exc)}, exc.status)
            return
        if path == '/api/ai/session-result':
            try:
                self._send_json(assistant_runtime.session_result(query.get('session_id',[''])[0],self.request_user))
            except GovernanceError as exc:
                self._send_json({'success':False,'message':str(exc)},exc.status)
            return
        if path == '/api/ai/skill-versions':
            try:
                self._send_json({'success':True,'data':skill_catalog.list(self.request_user,manage=True)})
            except GovernanceError as exc:
                self._send_json({'success':False,'message':str(exc)},exc.status)
            return
        if path == '/api/knowledge/citation':
            result=knowledge_service.citation(query.get('id',[''])[0],query.get('chunk_id',[''])[0],self.request_user)
            self._send_json(result,200 if result.get('success') else 403)
            return
        if path == '/api/resources':
            try:
                self._send_json({'success':True,'data':resource_center.list(query,self.request_user)})
            except GovernanceError as exc:
                self._send_json({'success':False,'message':str(exc)},exc.status)
            return
        if path in ('/api/records', '/api/records/product-history'):
            try:
                result = record_center.history(query, self.request_user) if path.endswith('/product-history') else record_center.list(query, self.request_user)
                self._send_json({'success': True, 'data': result})
            except GovernanceError as exc:
                self._send_json({'success': False, 'message': str(exc)}, exc.status)
            return
        if path == '/api/todos':
            try:
                self._send_json({'success': True, 'data': todo_center.list(self.request_user, query)})
            except TodoError as exc:
                self._send_json({'success': False, 'message': str(exc)}, 400)
            return
        if path.startswith('/api/governance/'):
            operations = {'overview': governance.overview, 'rules': governance.rules, 'requests': governance.requests, 'products': governance.products, 'orders': governance.orders, 'maintenance-status':governance.maintenance_status}
            try:
                operation = path.removeprefix('/api/governance/')
                if operation == 'operation-result':
                    self._send_json({'success':True,'data':governance.operation_result(query.get('operation_id',[''])[0],self.request_user)});return
                if operation == 'operation-results':
                    self._send_json({'success':True,'data':governance.operation_results(self.request_user)});return
                if operation not in operations: raise GovernanceError('接口不存在', 404)
                self._send_json({'success': True, 'data': operations[operation](self.request_user)})
            except GovernanceError as exc:
                self._send_json({'success': False, 'message': str(exc)}, exc.status)
            return
        if path == '/api/knowledge/feedbacks':
            assets = {r['id'] for r in knowledge_service.list_assets(user=self.request_user)}
            rows = [r for r in storage.get_all('knowledge_feedback') if r['asset_id'] in assets and (r['owner'] == self.request_user.username or self.request_user.role in ('部长', '副社长', '社长'))]
            self._send_json({'success': True, 'data': rows}); return
        if path == '/api/knowledge/detail':
            asset = storage.get('knowledge_asset', query.get('id', [''])[0])
            if not asset or not knowledge_service.can_read(asset, self.request_user, True):
                self._send_json({'success': False, 'message': '资料不可访问'}, 403); return
            content = '\n\n'.join(x['content'] for x in storage.get_all('knowledge_chunk') if x['asset_id'] == asset['id'])
            self._send_json({'success': True, 'data': {'asset': asset, 'content': content}}); return
        if path == '/api/updates':
            try:
                rows = update_center.list(self.request_user, query.get('manage', [''])[0] == '1')
                self._send_json({'success': True, 'data': rows, 'version': VERSION})
            except UpdateError as exc:
                self._send_json({'success': False, 'message': str(exc)}, exc.status)
            return
        """处理GET API请求"""

        if path == "/api/activity-proposals":
            proposals = get_proposal_store().list_proposals()
            self._send_json({"success": True, "data": proposals, "total": len(proposals)})
            return

        if path == "/api/permissions":
            self._send_json({"success": True, "roles": list(self.ROLE_LEVELS),
                             "role_required": self._role_requirements(),
                             "security_floor": self.SECURITY_FLOOR})
            return

        if path == "/api/status":
            status = report_generator.generate_system_status()
            status["version"] = VERSION
            self._send_json(status)
            return

        if path == "/api/version":
            self._send_json({"success": True, "version": VERSION})
            return

        if path == "/api/projects":
            level = query.get("level", [None])[0]
            projects = project_engine.get_all_projects(level=level)
            projects.sort(key=lambda x: (not bool(x.get("is_featured", False)), int(x.get("sort_order", 0) or 0), x.get("name", "")))
            self._send_json({"total": len(projects), "data": projects})
            return

        if path == "/api/project":
            proj_id = query.get("id", [""])[0]
            project = project_engine.get_project(proj_id)
            if project:
                self._send_json({"success": True, "data": project})
            else:
                self._send_json({"error": "项目不存在"}, 404)
            return

        if path == "/api/competitions":
            comps = competition_engine.get_all_competitions()
            comps.sort(key=lambda x: (int(x.get("sort_order", 0) or 0), x.get("official_deadline", ""), x.get("official_name", "")))
            comps = [self._with_competition_logo(comp) for comp in comps]
            self._send_json({"total": len(comps), "data": comps})
            return

        # V1.4.1 单个赛事查询
        if path == "/api/competition":
            comp_id = query.get("id", [""])[0]
            comp = storage.get("competition", comp_id)
            if comp:
                self._send_json({"success": True, "data": self._with_competition_logo(comp)})
            else:
                self._send_json({"error": "赛事不存在"}, 404)
            return

        # V1.4.1 邀请码列表
        if path == "/api/invite-codes":
            codes = auth_manager.list_invite_codes()
            self._send_json({"total": len(codes), "data": codes})
            return

        # V1.4.1 用户个人信息
        if path == "/api/user/profile":
            username = query.get("username", [""])[0]
            requester = getattr(self, "request_user", None)
            if not requester or (username != requester.username and self.ROLE_LEVELS.get(requester.role, 0) < self.ROLE_LEVELS["副社长"]):
                self._send_json({"success": False, "message": "无权查看该用户资料"}, 403)
                return
            if username and username in auth_manager.users:
                user = auth_manager.users[username]
                profile = {
                    "username": user.username,
                    "name": user.name,
                    "role": user.role,
                    "department": user.department,
                    "phone": user.phone,
                    "student_id": user.student_id,
                    "email": user.email,
                    "avatar": user.avatar,
                    "signature": user.signature,
                    "endorsement": user.endorsement,
                    "created_at": user.created_at,
                    "last_login": user.last_login,
                }
                self._send_json({"success": True, "data": profile})
            else:
                self._send_json({"error": "用户不存在"}, 404)
            return

        if path == "/api/urgent-competitions":
            comps = competition_engine.get_urgent_competitions()
            self._send_json({"total": len(comps), "data": comps})
            return

        if path == "/api/tickets":
            tickets = ticket_engine.get_all_tickets()
            self._send_json({"total": len(tickets), "data": tickets})
            return

        if path == "/api/tasks":
            tasks = storage.get_all("task")
            self._send_json({"total": len(tasks), "data": tasks})
            return

        if path == "/api/mentors":
            mentors = ensure_mentor_catalog(storage)
            self._send_json({"success": True, "total": len(mentors), "data": mentors})
            return

        if path == "/api/notifications":
            rows = storage.get_all("club_notification")
            rows.sort(key=lambda x: x.get("created_at", ""), reverse=True)
            self._send_json({"success": True, "total": len(rows), "data": rows[:50]})
            return

        if path == "/api/ai/summary":
            self._send_json({"success": True, "data": {"tasks": storage.get_all("task"), "tickets": storage.get_all("ticket"), "projects": storage.get_all("project"), "competitions": storage.get_all("competition")}})
            return

        if path == "/api/overdue-tasks":
            tasks = task_engine.get_overdue_tasks()
            self._send_json({"total": len(tasks), "data": tasks})
            return

        if path == "/api/decisions":
            decisions = storage.get_all("decision")
            self._send_json({"total": len(decisions), "data": decisions})
            return

        if path == "/api/pending-decisions":
            decisions = decision_engine.get_pending_decisions()
            self._send_json({"total": len(decisions), "data": decisions})
            return

        if path == "/api/gates":
            gates = permission_manager.get_gate_list()
            self._send_json({"total": len(gates), "data": gates})
            return

        if path == "/api/suspended":
            items = permission_manager.get_suspended_items()
            self._send_json(items)
            return

        if path == "/api/cooperations":
            coops = storage.get_all("cooperation")
            self._send_json({"total": len(coops), "data": coops})
            return

        if path == "/api/daily-report":
            report = report_generator.generate_daily_report()
            self._send_json({"success": True, "data": asdict(report) if is_dataclass(report) else report,
                             "markdown": report.to_markdown() if hasattr(report, "to_markdown") else str(report)})
            return

        if path == "/api/weekly-review":
            review = report_generator.generate_weekly_review()
            self._send_json({"success": True, "data": asdict(review) if is_dataclass(review) else review,
                             "markdown": review.to_markdown() if hasattr(review, "to_markdown") else str(review)})
            return

        if path == "/api/competition-dashboard":
            dashboard = report_generator.generate_competition_dashboard()
            self._send_json({"success": True, "markdown": dashboard})
            return

        if path == "/api/missing-leader-projects":
            projects = project_engine.check_missing_leader()
            self._send_json({"total": len(projects), "data": projects})
            return

        if path == "/api/ai/status":
            ai_service._load_config()
            status = ai_service.check_api_status()
            self._send_json(status)
            return

        if path == "/api/ai/skills":
            rows=skill_catalog.list(self.request_user)
            self._send_json({'success':True,'data':[dict(id=row['skill_id'],revision_id=row['id'],name=row['name'],description=row['purpose'],version=row['version'],is_default=row['is_default'],requirements=row['requirements'],output=row['output'],data_scope=row['data_scope'],spec_hash=row['spec_hash']) for row in rows]})
            return

        if path == "/api/ai/usage":
            ai_service._load_config()
            usage = ai_service.get_usage_stats()
            self._send_json(usage)
            return

        if path == "/api/audit/logs":
            limit = int(query.get("limit", ["50"])[0])
            operator = query.get("operator", [""])[0]
            action = query.get("action", [""])[0]
            target_type = query.get("target_type", [""])[0]
            logs = audit_logger.query(operator=operator, action=action,
                                      target_type=target_type, limit=limit)
            self._send_json({"total": len(logs), "data": logs})
            return

        if path == "/api/audit/stats":
            stats = audit_logger.get_stats()
            self._send_json({"success": True, "stats": stats})
            return

        if path == "/api/members":
            members = storage.get_all("member")
            self._send_json({"total": len(members), "data": members})
            return

        if path == "/api/auth/me":
            user = auth_manager.get_user_by_token(self._bearer_token())
            if user:
                self._send_json({"success": True, "user": user})
            else:
                self._send_json({"success": False, "message": "未登录或会话已过期"})
            return

        if path == "/api/attachment/download":
            asset_id = query.get("id", [""])[0]
            asset = storage.get("asset", asset_id)
            if not asset:
                self._send_json({"success": False, "message": "附件不存在"}, 404)
                return
            requester = getattr(self, "request_user", None)
            linked = [r for r in storage.get_all('knowledge_asset') if (r.get('metadata') or {}).get('attachment_id') == asset_id]
            if linked and not any(knowledge_service.can_read(r, requester, review=True) for r in linked):
                self._send_json({'success': False, 'message': '无权下载该知识范围附件'}, 403); return
            if not requester or (asset.get("owner") != requester.username and self.ROLE_LEVELS.get(requester.role, 0) < self.ROLE_LEVELS["部长"]):
                self._send_json({"success": False, "message": "无权下载该附件"}, 403)
                return
            try:
                filepath = attachment_manager.resolve(asset)
                if "part46" in query:
                    import base64 as b64part
                    import hashlib as filehash
                    number = query["part46"][0]
                    if not number.isascii() or not number.isdigit() or len(number)>3:
                        self._send_json({"success":False},400)
                        return
                    chunk_size = 1024 * 1024
                    pos = int(number)*chunk_size
                    size = filepath.stat().st_size
                    if pos >= size:
                        self._send_json({"success":False},416)
                        return
                    with filepath.open("rb") as src:
                        src.seek(pos)
                        block = src.read(chunk_size)
                        total_hash = ""
                        if pos + len(block) == size:
                            src.seek(0)
                            sha=filehash.sha256()
                            for piece in iter(lambda:src.read(chunk_size),b""):
                                sha.update(piece)
                            total_hash=sha.hexdigest()
                    self._send_json(dict(size=size, index=int(number), data=b64part.b64encode(block).decode(),
                                         digest=filehash.sha256(block).hexdigest(), total_hash=total_hash))
                    return
                content = filepath.read_bytes()
                display_name = os.path.basename(asset.get("name", "download")).replace('"', "'").replace("\r", "").replace("\n", "")
                self.send_response(200)
                self.send_header("Content-Type", (asset.get("tags") or ["application/octet-stream"])[0])
                self.send_header("Content-Length", str(len(content)))
                self.send_header("Content-Disposition", "attachment; filename=download; filename*=UTF-8''" + quote(display_name, safe=""))
                self.send_header("X-Content-Type-Options", "nosniff")
                self.end_headers()
                self.wfile.write(content)
            except (OSError, ValueError, FileNotFoundError) as exc:
                self._send_json({"success": False, "message": str(exc)}, 404)
            return

        if path == "/api/attachments":
            requester = getattr(self, "request_user", None)
            rows = storage.get_all("asset")
            knowledge = storage.get_all('knowledge_asset')
            rows = [a for a in rows if not any((k.get('metadata') or {}).get('attachment_id') == a['id'] for k in knowledge) or any((k.get('metadata') or {}).get('attachment_id') == a['id'] and knowledge_service.can_read(k, requester, True) for k in knowledge)]
            if requester and self.ROLE_LEVELS.get(requester.role, 0) < self.ROLE_LEVELS["部长"]:
                rows = [r for r in rows if r.get("owner") == requester.username]
            object_type = query.get("object_type", [""])[0]
            object_id = query.get("object_id", [""])[0]
            if object_type:
                rows = [r for r in rows if r.get("linked_object_type") == object_type]
            if object_id:
                rows = [r for r in rows if r.get("linked_object_id") == object_id]
            self._send_json({"success": True, "total": len(rows), "data": rows})
            return

        if path == "/api/auth/users":
            users = auth_manager.list_users()
            self._send_json({"total": len(users), "data": users})
            return

        # ========== V1.5.1 贡献激励与弹性协作 ==========
        if path == "/api/badges":
            member_id = query.get("member_id", [self.request_user.username])[0]
            if self.ROLE_LEVELS.get(self.request_user.role, 0) < self.ROLE_LEVELS["部长"]:
                member_id = self.request_user.username
            self._send_json({"success": True, "definitions": v151_service.list_badges(include_inactive=self.request_user.role == "社长"),
                             "awards": v151_service.member_badges(member_id), "member_id": member_id})
            return

        if path == "/api/badge/awards":
            self._send_json({"success": True, "total": len(storage.get_all("badge_award")), "data": storage.get_all("badge_award")})
            return

        if path == "/api/activity/me":
            activity = v151_service.calculate_activity(self.request_user.username)
            if activity.get("previous_state") and activity["previous_state"] != activity.get("state"):
                audit_logger.log("活跃度状态变更", "成员", self.request_user.username, self.request_user.username,
                                 operator=self.request_user.username, details=f'{activity["previous_state"]} → {activity["state"]}')
            self._send_json({"success": True, "data": activity, "badges": v151_service.member_badges(self.request_user.username)})
            return

        if path == "/api/activity/dashboard":
            users = auth_manager.list_users()
            member_ids = [x.get("username") for x in users if x.get("username")]
            self._send_json({"success": True, "data": v151_service.activity_dashboard(member_ids)})
            return

        if path == "/api/activity/config":
            self._send_json({"success": True, "data": v151_service.activity_config()})
            return

        if path == "/api/project/closures":
            rows = storage.get_all("project_closure")
            self._send_json({"success": True, "total": len(rows), "data": rows})
            return

        if path == "/api/task/claims":
            task_id = query.get("task_id", [""])[0]
            rows = storage.get_all("task_claim")
            if task_id:
                rows = [x for x in rows if x.get("task_id") == task_id]
            self._send_json({"success": True, "total": len(rows), "data": rows})
            return

        # ========== V1.6 知识库与 API Key 中心 ==========
        if path == "/api/knowledge/assets":
            status = query.get("status", [""])[0]
            department = query.get("department", [""])[0]
            rows = knowledge_service.list_assets(status, department, self.request_user)
            self._send_json({"success": True, "total": len(rows), "data": rows})
            return

        if path == "/api/knowledge/search":
            results = knowledge_service.search(query.get("q", [""])[0], max(1, min(20, int(query.get("top_k", ["5"])[0]))), user=self.request_user)
            self._send_json({"success": True, "data": results})
            return

        if path == "/api/keys":
            self._send_json({"success": True, "data": knowledge_service.key_metadata()})
            return

        # ========== V1.7 积分商城与运营分析 ==========
        # ========== V1.8+ 公司业务预留契约 ==========
        if path in ("/api/v1/business/customer/create", "/api/v1/business/project/create", "/api/v1/business/delivery/create"):
            kind = {"/api/v1/business/customer/create": "customer", "/api/v1/business/project/create": "project", "/api/v1/business/delivery/create": "delivery"}[path]
            result = business_boundary.create(kind, {k: v for k, v in data.items() if not k.startswith("_") and k not in ("operator", "token", "idempotency_key")}, data["operator"], data.get("_idempotency_key", ""))
            if result.get("success"):
                audit_logger.log_create("公司业务对象", result["data"]["id"], kind, operator=data["operator"], details="company 租户契约写入")
            self._send_json(result, 200 if result.get("success") else 400)
            return
        if path == "/api/v1/business/project/copy-social":
            result = business_boundary.copy_social_project(data.get("project_id", ""), data["operator"], data.get("authorization_confirmed"), data.get("data_ownership", ""), data.get("_idempotency_key", ""))
            if result.get("success"):
                audit_logger.log_create("社团项目复制为公司项目", result["data"]["id"], result["data"].get("name", ""), operator=data["operator"], details="已重新确认授权与数据归属")
            self._send_json(result, 200 if result.get("success") else 400)
            return
        if path == "/api/v1/business/finance-contract/create":
            result = business_boundary.finance_contract({k: v for k, v in data.items() if not k.startswith("_") and k not in ("operator", "token", "idempotency_key")}, data["operator"], data.get("_idempotency_key", ""))
            self._send_json(result, 200 if result.get("success") else 400)
            return

        # ========== V1.7 积分商城与运营分析 ==========
        if path == "/api/mall/products":
            self._send_json({"success": True, "total": len(mall_service.list_products()), "data": mall_service.list_products()})
            return
        if path == "/api/mall/orders":
            member_id = "" if self.request_user.role in ("部长", "副社长", "社长") else self.request_user.username
            self._send_json({"success": True, "total": len(mall_service.orders(member_id)), "data": mall_service.orders(member_id)})
            return
        if path == "/api/mall/dashboard":
            self._send_json({"success": True, "data": mall_service.dashboard()})
            return
        if path == "/api/analytics/dashboard":
            self._send_json({"success": True, "data": analytics_service.dashboard()})
            return

        # ========== V1.8+ 公司业务预留契约（独立 company 租户，只读查询） ==========
        if path == "/api/v1/business/schemas":
            self._send_json({"success": True, "data": business_boundary.schemas()})
            return
        for contract_name, contract_path in (("customer", "/api/v1/business/customers"), ("project", "/api/v1/business/projects"), ("delivery", "/api/v1/business/deliveries"), ("finance", "/api/v1/business/finance-contracts")):
            if path == contract_path:
                self._send_json({"success": True, "tenant_id": business_boundary.TENANT, "total": len(business_boundary.list(contract_name)), "data": business_boundary.list(contract_name)})
                return

        # ========== V1.4 积分系统 ==========
        if path == "/api/points/account":
            member_id = query.get("member_id", [""])[0]
            if not member_id:
                self._send_json({"success": False, "message": "缺少member_id参数"})
                return
            if self.ROLE_LEVELS.get(self.request_user.role, 0) < self.ROLE_LEVELS["部长"] and member_id != self.request_user.username:
                self._send_json({"success": False, "message": "只能查看自己的积分账户"}, 403)
                return
            with governance.transaction() as conn:
                account = governance.wallet(conn, member_id)
            self._send_json({"success": True, "account": account})
            return

        if path == "/api/points/logs":
            member_id = query.get("member_id", [""])[0]
            limit = int(query.get("limit", ["50"])[0])
            status = query.get("status", [None])[0]
            if not member_id:
                self._send_json({"success": False, "message": "缺少member_id参数"})
                return
            if self.ROLE_LEVELS.get(self.request_user.role, 0) < self.ROLE_LEVELS["部长"] and member_id != self.request_user.username:
                self._send_json({"success": False, "message": "只能查看自己的积分记录"}, 403)
                return
            logs = points_manager.get_member_logs(member_id, limit=limit, status=status)
            self._send_json({"success": True, "total": len(logs), "data": logs})
            return

        if path == "/api/points/leaderboard":
            scope = query.get("scope", ["total"])[0]
            limit = int(query.get("limit", ["20"])[0])
            lb = points_manager.get_leaderboard(scope=scope, limit=limit)
            user_map = {u.username: u for u in auth_manager.users.values()}
            for row in lb:
                user = user_map.get(row.get("member_id"))
                if user:
                    row["name"] = user.name or row.get("member_name") or user.username
                    row["member_name"] = row["name"]
                    row["department"] = user.department or "未设置"
                    row["signature"] = user.signature or ""
                else:
                    row["name"] = row.get("member_name") or row.get("member_id") or "-"
                    row["department"] = row.get("department") or "未设置"
            self._send_json({"success": True, "scope": scope, "total": len(lb), "data": lb})
            return

        if path == "/api/points/stats":
            stats = points_manager.get_stats()
            self._send_json({"success": True, "stats": stats})
            return

        if path == "/api/points/pending":
            limit = int(query.get("limit", ["50"])[0])
            pending = points_manager.get_pending_logs(limit=limit)
            self._send_json({"success": True, "total": len(pending), "data": pending})
            return

        if path == "/api/points/all-accounts":
            accounts = points_manager.get_all_accounts()
            self._send_json({"success": True, "total": len(accounts), "data": accounts})
            return

        if path == "/api/points/types":
            from core.points import POINT_TYPES, LEVELS
            self._send_json({"success": True, "point_types": POINT_TYPES, "levels": LEVELS})
            return

        # ========== V1.4.1 数据备份 ==========
        if path == "/api/backup/list":
            if backup_manager:
                backups = backup_manager.list_backups()
                self._send_json({"success": True, "total": len(backups), "data": backups})
            else:
                self._send_json({"success": False, "message": "备份模块未加载"})
            return

        if path == "/api/backup/stats":
            if backup_manager:
                stats = backup_manager.get_backup_stats()
                self._send_json({"success": True, "stats": stats})
            else:
                self._send_json({"success": False, "message": "备份模块未加载"})
            return

        self._send_json({"error": "API不存在"}, 404)

    def _handle_api_post(self, path, data):
        extra = {
            "/api/mentor/update": ("mentor", {"name":200,"title":200,"profile":2000,"guidance":500}),
            "/api/notification/update": ("club_notification", {"title":200,"content":6000}),
            "/api/ticket/update": ("ticket", {"description":6000,"assignee":200,"expected_delivery":200}),
            "/api/cooperation/update": ("cooperation", {k:6000 for k in ("partner_name","goal","contact_person","mutual_commitments","next_step","deadline","output","risks","review")}),
        }
        if path == "/api/cooperation/create":
            allowed = extra["/api/cooperation/update"][1]
            fields = {k:v.strip() for k,v in data.items() if k in allowed and isinstance(v,str) and len(v)<=allowed[k]}
            if not fields.get("partner_name"):
                return self._send_json({"success":False},400)
            rid = "coop-"+secrets.token_hex(10)
            storage.add_record("cooperation", dict(fields,id=rid,creator=self.request_user.username))
            audit_logger.log_create("合作",rid,fields["partner_name"],operator=self.request_user.username)
            return self._send_json({"success":True,"id":rid})
        types = {"/api/"+kind+"/update":kind for kind in ("project","member","competition","task","decision")}
        types.update({url:spec[0] for url,spec in extra.items()})
        if path in types and ("_base47" in data or path in extra):
            # Same process lock as Storage.update. Keep the final comparison and write together.
            kind, rid, expected = types[path], data.get("id"), data.pop("_base47",None)
            if not isinstance(rid,str) or not isinstance(expected,dict) or not expected:
                return self._send_json({"success":False},400)
            with storage._lock:
                current = storage.get(kind,rid)
                def display(v):
                    return ",".join(map(str,v)) if isinstance(v,list) else str(v or "")
                if not current or current.get("status")=="已删除" or any(display(current.get(k))!=v for k,v in expected.items()):
                    return self._send_json({"success":False,"conflict":True},409)
                if path not in extra:
                    return self._dispatch_post(path,data)
                limits = extra[path][1]
                patch = {k:v for k,v in data.items() if k in limits}
                if set(patch)!=set(expected) or any(not isinstance(v,str) or len(v)>limits[k] or
                        (k in ("title","name","partner_name","content","description") and not v.strip()) for k,v in patch.items()):
                    return self._send_json({"success":False},400)
                if not storage.update(kind,rid,patch):
                    return self._send_json({"success":False},409)
                audit_logger.log_update(kind,rid,"移动端修改",operator=self.request_user.username,changes=",".join(sorted(patch)))
                return self._send_json({"success":True})
        return self._dispatch_post(path,data)

    def _dispatch_post(self, path, data):
        if path == '/api/offline/draft':
            try:self._send_json({'success':True,'data':offline_workspace.save_draft(data,self.request_user)})
            except OfflineError as exc:self._send_json({'success':False,'message':str(exc)},exc.status)
            return
        if path == '/api/community/action':
            try:
                self._send_json({'success': True, 'data': community.dispatch(data, self.request_user)})
            except CommunityError as exc:
                self._send_json({'success': False, 'message': str(exc)}, exc.status)
            return
        if path == '/api/records/export':
            try:
                self._send_json({'success': True, 'data': record_center.export(data, self.request_user)})
            except GovernanceError as exc:
                self._send_json({'success': False, 'message': str(exc)}, exc.status)
            return
        if path == '/api/task/claim':
            try:
                with governance.transaction() as conn: governance.check_restriction(conn, self.request_user.username, 'task_claim')
            except GovernanceError as exc:
                self._send_json({'success': False, 'message': str(exc)}, exc.status); return
        if path.startswith('/api/governance/'):
            try:
                result = governance.dispatch(path.removeprefix('/api/governance/'), data, self.request_user)
                if points_manager: points_manager._load()
                self._send_json({'success': True, 'data': result})
            except GovernanceError as exc:
                self._send_json({'success': False, 'message': str(exc)}, exc.status)
            return
        if path in ('/api/points/add', '/api/points/apply', '/api/points/approve', '/api/points/deduct') or path.startswith('/api/mall/'):
            self._send_json({'success': False, 'message': '此旧写入入口已停用，请使用“积分与兑换治理”的来源、社长多数表决及冻结订单流程。'}, 410)
            return
        if path in ('/api/ai/policy-qa', '/api/ai/policy-qa-kb'):
            data['question'] = data.get('question', '')
            path = '/api/knowledge/ask'
        if path in ('/api/knowledge/revise', '/api/knowledge/feedback', '/api/knowledge/feedback/resolve'):
            if path.endswith('/revise'):
                result = knowledge_service.revise(data.get('asset_id', ''), data.get('content', ''), data.get('source', ''), self.request_user)
            elif path.endswith('/resolve'):
                feedback = storage.get('knowledge_feedback', data.get('id', ''))
                asset = storage.get('knowledge_asset', (feedback or {}).get('asset_id', ''))
                if not feedback or not asset or self.request_user.role not in ('部长', '副社长', '社长') or not knowledge_service.can_read(asset, self.request_user, True):
                    self._send_json({'success': False, 'message': '无权处理该反馈'}, 403); return
                reason = data.get('reason', '')
                if not isinstance(reason, str) or not reason.strip() or len(reason) > 2000:
                    self._send_json({'success': False, 'message': '请填写处理结论'}, 400); return
                storage.update('knowledge_feedback', feedback['id'], dict(status='已处理', resolution=reason, resolved_by=self.request_user.username, resolved_at=time.strftime('%Y-%m-%d %H:%M:%S')))
                result = {'success': True}
            else:
                result = knowledge_service.feedback(data.get('asset_id', ''), data.get('comment', ''), self.request_user, data.get('chunk_id',''))
            self._send_json(result, 200 if result.get('success') else 400)
            return
        if path in ('/api/updates/create', '/api/updates/transition', '/api/updates/read'):
            try:
                if path.endswith('/create'):
                    result = update_center.create(data, self.request_user)
                elif path.endswith('/transition'):
                    result = update_center.transition(data.get('id'), data.get('status'), self.request_user)
                else:
                    result = update_center.mark_read(data.get('id'), self.request_user)
                if not path.endswith('/read'):
                    audit_logger.log('更新公告', '公告', result['id'], result['title'],
                                     operator=self.request_user.username, details=result['status'])
                self._send_json({'success': True, 'data': result})
            except UpdateError as exc:
                self._send_json({'success': False, 'message': str(exc)}, exc.status)
            return
        """处理POST API请求"""

        if path == "/api/mentor/create":
            name = str(data.get("name", "")).strip()
            if not name or len(name) > 80:
                self._send_json({"success": False, "message": "导师姓名不能为空且不得超过80字"}, 400)
                return
            row = {"id": f"mentor-{secrets.token_hex(6)}", "name": name,
                   "title": str(data.get("title", "")).strip()[:200],
                   "profile": str(data.get("profile", "")).strip()[:2000],
                   "guidance": str(data.get("guidance", "")).strip()[:500],
                   "email": str(data.get("email", "")).strip()[:200],
                   "phone": str(data.get("phone", "")).strip()[:100],
                   "contact_note": str(data.get("contact_note", "")).strip()[:500],
                   "contact_source": str(data.get("contact_source", "")).strip()[:500],
                   "latest_update": str(data.get("latest_update", "")).strip()[:500],
                   "latest_source": str(data.get("latest_source", "")).strip()[:500],
                   "source": "人工新增", "status": "已发布"}
            if any(row[key] and not row[key].startswith("https://") for key in ("contact_source", "latest_source")):
                self._send_json({"success": False, "message": "来源链接必须以 https:// 开头"}, 400)
                return
            storage.add_record("mentor", row)
            audit_logger.log_create("导师", row["id"], name, operator=data.get("_auth_username", ""))
            self._send_json({"success": True, "data": row})
            return

        if path == "/api/activity-proposal/update":
            try:
                get_proposal_store().update_status(data.get("id"), data.get("status"))
                self._send_json({"success": True})
            except ProposalError as exc:
                self._send_json({"success": False, "message": str(exc)}, exc.status)
            return

        if path == "/api/permissions/update":
            try:
                requirements = data.get("role_required", {})
                if not isinstance(requirements, dict):
                    raise ValueError("role_required 必须是对象")
                self._save_role_requirements(requirements)
                audit_logger.log_update("权限矩阵", "access_control", "角色权限",
                                        operator=data.get("operator", ""),
                                        changes=f"配置接口数: {len(requirements)}")
                self._send_json({"success": True, "role_required": self._role_requirements()})
            except (OSError, ValueError) as exc:
                self._send_json({"success": False, "message": str(exc)}, 400)
            return

        if path == "/api/ticket/create":
            description = data.get("description", "").strip() or data.get("title", "").strip()
            if not description:
                self._send_json({"success": False, "message": "工单描述不能为空"}, 400)
                return
            ticket_id = ticket_engine.create_ticket(
                ticket_type=data.get("ticket_type", data.get("type", "其他")),
                description=description,
                requester=data.get("_auth_username", ""),
                assignee=data.get("assignee", ""),
                expected_delivery=data.get("expected_delivery", ""),
                acceptance_criteria=data.get("acceptance_criteria", ""),
            )
            ticket = ticket_engine.get_ticket(ticket_id)
            audit_logger.log_create("工单", ticket_id, data.get("description", "")[:30],
                                    operator=data.get("_auth_username", "Web用户"),
                                    details=f"工单类型: {data.get('ticket_type', '其他')}")
            self._send_json({"success": True, "ticket": ticket})
            return

        if path == "/api/ticket/update-status":
            ticket_id = data.get("ticket_id", "")
            new_status = data.get("status", "")
            comment = data.get("comment", "")
            old_ticket = ticket_engine.get_ticket(ticket_id)
            old_status = old_ticket.get("ticket_status", "未知") if old_ticket else "未知"
            result = ticket_engine.update_ticket_status(ticket_id, new_status, comment)
            if result:
                audit_logger.log_status_change("工单", ticket_id,
                                               old_ticket.get("description", "")[:30] if old_ticket else "",
                                               old_status, new_status,
                                               operator=data.get("operator", "Web用户"))
            self._send_json({"success": result,
                             "message": "状态已更新" if result else "非法状态流转或工单不存在"},
                            200 if result else 400)
            return

        # ========== V1.5.1 贡献激励与弹性协作 ==========
        if path in ("/api/badge/definition/create", "/api/badge/definition/update"):
            badge_id = data.get("id", "") if path.endswith("update") else ""
            if path.endswith("update") and not badge_id:
                self._send_json({"success": False, "message": "徽章ID不能为空"}, 400)
                return
            try:
                result_id = v151_service.save_badge(data, badge_id)
                if not result_id:
                    raise ValueError("徽章保存失败")
                audit_logger.log_update("徽章定义", result_id, data.get("name", result_id), operator=data["operator"], changes="配置徽章规则")
                self._send_json({"success": True, "id": result_id, "data": storage.get("badge_definition", result_id)})
            except (ValueError, TypeError, OSError) as exc:
                self._send_json({"success": False, "message": str(exc)}, 400)
            return

        if path == "/api/badge/award/review":
            result = v151_service.review_award(data.get("award_id", ""), bool(data.get("approved", True)), data["operator"], data.get("reason", ""))
            if result.get("success"):
                audit_logger.log("徽章复核", "徽章", data.get("award_id", ""), data.get("award_id", ""), operator=data["operator"], details=result["status"])
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/badge/award/revoke":
            result = v151_service.revoke_award(data.get("award_id", ""), data["operator"], data.get("reason", ""))
            if result.get("success"):
                audit_logger.log("徽章撤销", "徽章", data.get("award_id", ""), data.get("award_id", ""), operator=data["operator"], details=data.get("reason", ""))
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/activity/config":
            try:
                config = v151_service.save_activity_config(data)
                audit_logger.log_update("活跃度配置", "config", "活跃度模型", operator=data["operator"], changes="更新窗口、衰减或阈值")
                self._send_json({"success": True, "data": config})
            except (ValueError, TypeError) as exc:
                self._send_json({"success": False, "message": str(exc)}, 400)
            return

        if path == "/api/activity/remind":
            member_id = data.get("member_id", "")
            if not member_id:
                self._send_json({"success": False, "message": "成员不能为空"}, 400)
                return
            event = v151_service.remind(member_id, data["operator"], data.get("message", ""))
            audit_logger.log("活跃度提醒", "成员", member_id, member_id, operator=data["operator"], details=data.get("message", ""))
            self._send_json({"success": True, "event": event})
            return

        # ========== V1.6 知识库与 API Key 中心 ==========
        if path == "/api/knowledge/create":
            metadata = data.get("metadata") if isinstance(data.get("metadata"), dict) else {"department": data.get("department", ""), "confidentiality": data.get("confidentiality", "普通"), "tags": data.get("tags", []), 'project_id': data.get('project_id', ''), 'allowed_members': [x.strip() for x in str(data.get('allowed_members', '')).split(',') if x.strip()]}
            result = knowledge_service.ingest_text(data.get("title", ""), data.get("content", ""), data.get("source_type", "问答沉淀"), data.get("source_url", ""), metadata, data["operator"])
            if result.get("success"):
                audit_logger.log_create("知识资产", result["asset"]["id"], result["asset"]["title"], operator=data["operator"])
                v151_service.record_event(data["operator"], "knowledge_saved", result["asset"]["id"], 1, {"source_type": result["asset"].get("source_type", "")})
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/knowledge/import-url":
            try:
                url = data.get("url", "")
                text = fetch_public_text(url)
                result = knowledge_service.ingest_text(data.get("title") or url, text, "网页链接", url, {}, data["operator"])
            except Exception:
                result = {"success": False, "message": "网页导入失败：请使用可访问的公网标准 HTTP/HTTPS 链接"}
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/knowledge/transition":
            asset = storage.get("knowledge_asset", data.get("asset_id", ""))
            if asset and data.get("status") == "已发布" and getattr(self.request_user, "role", "") == "部长":
                scope = (asset.get("metadata") or {}).get("department", "")
                if scope and scope != (self.request_user.department or ""):
                    self._send_json({"success": False, "message": "部长只能审核本部门知识资产"}, 403); return
            result = knowledge_service.transition(data.get("asset_id", ""), data.get("status", ""), data["operator"], data.get("reason", ""), self.request_user)
            if result.get("success"):
                audit_logger.log("知识资产状态变更", "知识资产", data.get("asset_id", ""), data.get("asset_id", ""), operator=data["operator"], details=data.get("status", ""))
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/knowledge/ask":
            try:
                self._send_json(assistant_runtime.answer(data.get('question',''),self.request_user))
            except GovernanceError as exc:
                self._send_json({'success':False,'message':str(exc)},exc.status)
            return

        if path == "/api/key/create":
            role = getattr(self.request_user, "role", "")
            scope = data.get("scope", "global")
            if role == "部长" and scope != "global" and scope != (self.request_user.department or ""):
                self._send_json({"success": False, "message": "部长只能管理获授权的本部门密钥"}, 403); return
            result = knowledge_service.add_key(data.get("provider", ""), data.get("purpose", "模型调用"), data.get("secret", ""), data["operator"], scope)
            if result.get("success"):
                audit_logger.log_create("API密钥元数据", result["data"]["id"], result["data"]["provider"], operator=data["operator"], details="密钥已加密保存")
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/key/test":
            provider = data.get("provider", "deepseek"); purpose = data.get("purpose", "模型调用")
            secret = knowledge_service.get_active_key(provider, purpose)
            self._send_json({"success": bool(secret), "message": "已找到可用密钥，可继续进行服务连通性测试" if secret else "未找到已启用密钥"})
            return

        if path == "/api/key/revoke":
            result = knowledge_service.revoke_key(data.get("key_id", ""), data["operator"])
            if result.get("success"):
                audit_logger.log("API密钥撤销", "API密钥", data.get("key_id", ""), data.get("key_id", ""), operator=data["operator"], details="密钥已撤销")
            self._send_json(result, 200 if result.get("success") else 400)
            return

        # ========== V1.7 积分商城与运营分析 ==========
        if path == "/api/mall/product/save":
            product_id = data.get("id", "")
            result_id = mall_service.save_product(data, product_id)
            self._send_json({"success": bool(result_id), "id": result_id})
            return
        if path == "/api/mall/order/create":
            result = mall_service.create_order(data.get("product_id", ""), data["_auth_username"])
            if result.get("success"): audit_logger.log_create("商城兑换申请", result["order"]["id"], result["order"]["product_id"], operator=data["operator"])
            self._send_json(result, 200 if result.get("success") else 400)
            return
        if path == "/api/mall/order/approve":
            result = mall_service.approve(data.get("order_id", ""), data["operator"], bool(data.get("approved", True)), data.get("reason", ""))
            self._send_json(result, 200 if result.get("success") else 400)
            return
        if path == "/api/mall/order/deliver":
            result = mall_service.deliver(data.get("order_id", ""), data["operator"], data.get("note", ""))
            if result.get("success"): audit_logger.log("商城发放", "商城订单", data.get("order_id", ""), data.get("order_id", ""), operator=data["operator"], details="已发放并生成积分扣减流水")
            self._send_json(result, 200 if result.get("success") else 400)
            return
        if path == "/api/mall/order/confirm":
            result = mall_service.confirm(data.get("order_id", ""), data["_auth_username"])
            self._send_json(result, 200 if result.get("success") else 400)
            return
        if path == "/api/mall/order/cancel":
            result = mall_service.cancel_or_refund(data.get("order_id", ""), data["operator"], data.get("reason", ""), bool(data.get("refund", False)))
            self._send_json(result, 200 if result.get("success") else 400)
            return
        if path == "/api/mall/order/review":
            result = mall_service.review(data.get("order_id", ""), data["_auth_username"], data.get("rating", 5), data.get("comment", ""))
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/task/claim":
            result = v151_service.claim_task(data.get("task_id", ""), data["_auth_username"])
            if result.get("success"):
                audit_logger.log_update("任务", data.get("task_id", ""), "任务认领", operator=data["operator"], changes="认领任务")
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/task/transfer":
            task_id = data.get("task_id", "")
            target = data.get("assignee", "").strip()
            if not task_id or not target or target not in auth_manager.users:
                self._send_json({"success": False, "message": "请填写有效的任务和接收人"}, 400)
                return
            if not storage.get("task", task_id):
                self._send_json({"success": False, "message": "任务不存在"}, 404)
                return
            result = storage.update("task", task_id, {"leader": target, "transferred_from": data.get("_auth_username", ""), "transferred_at": time.strftime("%Y-%m-%d %H:%M:%S")})
            if result:
                audit_logger.log_update("任务", task_id, "任务转接", operator=data.get("_auth_username", ""), changes=f"转交给 {target}")
            self._send_json({"success": result, "message": "任务已转接" if result else "任务转接失败"})
            return

        if path == "/api/notification/create":
            title = data.get("title", "").strip()
            content = data.get("content", "").strip()
            if not title or not content:
                self._send_json({"success": False, "message": "通知标题和内容不能为空"}, 400)
                return
            row = {"id": f"notice-{secrets.token_hex(6)}", "title": title, "content": content, "publisher": data.get("_auth_username", ""), "created_at": time.strftime("%Y-%m-%d %H:%M:%S"), "status": "已发布"}
            storage.add_record("club_notification", row)
            audit_logger.log_create("社团通知", row["id"], title, operator=data.get("_auth_username", ""))
            self._send_json({"success": True, "data": row})
            return

        if path == "/api/work-log/create":
            try:
                item = v151_service.add_work_log({**data, "member_id": data["_auth_username"]})
                v151_service.record_event(data["_auth_username"], "valid_operation", item["id"], 1, {"task_id": item["task_id"]})
                audit_logger.log_create("工时记录", item["id"], item["task_id"], operator=data["operator"])
                self._send_json({"success": True, "data": item})
            except (ValueError, TypeError) as exc:
                self._send_json({"success": False, "message": str(exc)}, 400)
            return

        if path == "/api/project/closure/start":
            result = v151_service.start_closure(data.get("project_id", ""), data["operator"], data.get("summary", ""), data.get("member_ids", []), data.get("assessments", []), data.get("evidence_attachment_ids", []))
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path in ("/api/project/closure/review", "/api/project/closure/approve", "/api/project/closure/finalize"):
            target = {"/api/project/closure/review": data.get("status", "部长复核"), "/api/project/closure/approve": data.get("status", "副社长复核"), "/api/project/closure/finalize": "已入账"}[path]
            result = v151_service.transition_closure(data.get("closure_id", ""), target, data["operator"], data.get("assessments"), data.get("comment", ""))
            if result.get("success"):
                audit_logger.log("项目结项", "项目结项", data.get("closure_id", ""), data.get("closure_id", ""), operator=data["operator"], details=target)
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/project/create":
            if not data.get("name", "").strip():
                self._send_json({"success": False, "message": "项目名称不能为空"}, 400)
                return
            list_fields = ("collaborators", "support_departments", "competition_links",
                           "member_links", "asset_links")
            project_kwargs = {}
            for field in list_fields:
                value = data.get(field, [])
                if isinstance(value, str):
                    value = [item.strip() for item in value.replace("，", ",").split(",") if item.strip()]
                project_kwargs[field] = value if isinstance(value, list) else []
            for field in ("deliverables", "resources", "dependencies", "risks",
                          "help_contact", "review_date", "termination_criteria",
                          "weekly_commitment", "last_week_delivery", "project_source",
                          "leader_phone", "leader_email", "honors", "achievements",
                          "patents", "logo", "video", "bp", "ppt", "bound_leader"):
                if field in data:
                    project_kwargs[field] = data.get(field)
            proj_id = project_engine.create_project(
                name=data.get("name", ""),
                goal=data.get("goal", ""),
                sole_leader=data.get("sole_leader", data.get("leader", "")),
                level=data.get("level", "储备"),
                stage=data.get("stage", "创意构思"),
                **project_kwargs,
            )
            project = project_engine.get_project(proj_id)
            audit_logger.log_create("项目", proj_id, data.get("name", ""),
                                    operator=data.get("operator", "Web用户"),
                                    details=f"创建项目，等级: {data.get('level', '储备')}")
            self._send_json({"success": True, "project": project})
            return

        if path == "/api/competition/create":
            name = data.get("official_name", "").strip()
            if not name:
                self._send_json({"success": False, "message": "比赛名称不能为空"}, 400)
                return
            kwargs = {}
            for field in ("short_name", "level", "category", "edition", "organizer",
                          "internal_deadline", "school_deadline", "eligibility", "materials", "fee",
                          "school_teacher", "club_contact", "current_phase", "next_node", "next_node_date",
                          "follow_leader", "follow_contact", "school_contact", "schedule_progress", "team_info",
                          "award_count", "logo", "result", "status"):
                if field in data:
                    kwargs[field] = data.get(field)
            for field in ("linked_projects", "key_nodes", "awards"):
                value = data.get(field, [])
                kwargs[field] = value if isinstance(value, list) else []
            try:
                comp_id = competition_engine.add_competition(
                    official_name=name,
                    official_deadline=data.get("official_deadline", ""),
                    official_source=data.get("official_source", ""), **kwargs)
            except (ValueError, TypeError) as exc:
                self._send_json({"success": False, "message": str(exc)}, 400)
                return
            comp = storage.get("competition", comp_id)
            audit_logger.log_create("赛事", comp_id, name, operator=data.get("operator", ""))
            self._send_json({"success": True, "competition": self._with_competition_logo(comp)})
            return

        if path == "/api/project/update":
            proj_id = data.get("id", "")
            updates = {k: v for k, v in data.items() if k not in ("id", "operator", "token", "creator", "approver", "applicant", "idempotency_key") and not k.startswith("_")}
            result = project_engine.update_project(proj_id, updates)
            if result:
                proj = project_engine.get_project(proj_id)
                audit_logger.log_update("项目", proj_id, proj.get("name", "") if proj else "",
                                        operator=data.get("operator", "Web用户"),
                                        changes=f"修改字段: {', '.join(updates.keys())}")
                if updates.get("status") == "已完成" or updates.get("stage") == "已完成":
                    v151_service.record_event(data["operator"], "project_completed", proj_id, 1, {"project_id": proj_id})
            self._send_json({"success": result})
            return

        if path == "/api/project/set-traffic-light":
            proj_id = data.get("id", "")
            light = data.get("light", "绿")
            reason = data.get("reason", "")
            result = project_engine.set_traffic_light(proj_id, light, reason)
            self._send_json({"success": result})
            return

        if path in ("/api/project/sort", "/api/project/feature"):
            object_id = data.get("id", "")
            updates = {"sort_order": int(data.get("sort_order", 0) or 0)} if path.endswith("sort") else {"is_featured": bool(data.get("is_featured", False))}
            result = storage.update("project", object_id, updates) if object_id else False
            self._send_json({"success": result}, 200 if result else 404)
            return

        # V1.4.1 删除项目
        if path == "/api/project/delete":
            proj_id = data.get("id", "")
            if not proj_id:
                self._send_json({"success": False, "message": "项目ID不能为空"})
                return
            proj = project_engine.get_project(proj_id)
            result = project_engine.delete_project(proj_id)
            if result:
                audit_logger.log_delete("项目", proj_id,
                                        proj.get("name", "") if proj else "",
                                        operator=data.get("operator", "Web用户"))
            self._send_json({"success": result})
            return

        # V1.4.1 赛事更新
        if path == "/api/competition/update":
            comp_id = data.get("id", "")
            if not comp_id:
                self._send_json({"success": False, "message": "赛事ID不能为空"})
                return
            updates = {k: v for k, v in data.items() if k not in ("id", "operator", "token", "creator", "approver", "applicant", "idempotency_key") and not k.startswith("_")}
            try:
                result = competition_engine.update_competition(comp_id, updates)
            except ValueError as exc:
                self._send_json({"success": False, "message": str(exc)}, 400)
                return
            if result:
                comp = storage.get("competition", comp_id)
                audit_logger.log_update("赛事", comp_id,
                                        comp.get("official_name", "") if comp else "",
                                        operator=data.get("operator", "Web用户"),
                                        changes=f"修改字段: {', '.join(updates.keys())}")
            self._send_json({"success": result})
            return

        if path == "/api/competition/sort":
            comp_id = data.get("id", "")
            result = storage.update("competition", comp_id, {"sort_order": int(data.get("sort_order", 0) or 0)}) if comp_id else False
            self._send_json({"success": result}, 200 if result else 404)
            return

        # V1.4.1 赛事删除
        if path == "/api/competition/delete":
            comp_id = data.get("id", "")
            if not comp_id:
                self._send_json({"success": False, "message": "赛事ID不能为空"})
                return
            comp = storage.get("competition", comp_id)
            result = storage.delete("competition", comp_id)
            if result:
                audit_logger.log_delete("赛事", comp_id,
                                        comp.get("official_name", "") if comp else "",
                                        operator=data.get("operator", "Web用户"))
            self._send_json({"success": result})
            return

        # V1.4.1 生成邀请码
        if path == "/api/invite-code/generate":
            creator = data.get("creator", "")
            note = data.get("note", "")
            result = auth_manager.generate_invite_code(creator=creator, note=note)
            if result.get("success"):
                audit_logger.log("邀请码生成", "系统", "invite-code",
                                "单次邀请码",
                                operator=creator,
                                details="生成单次邀请码；完整码仅向授权管理者返回",
                                level=audit_logger.LEVEL_INFO)
            self._send_json(result)
            return

        # V1.4.1 更新用户个人信息
        if path == "/api/user/profile":
            username = data.get("username", "")
            requester = getattr(self, "request_user", None)
            if not username and requester:
                username = requester.username
            if not requester or (username != requester.username and self.ROLE_LEVELS.get(requester.role, 0) < self.ROLE_LEVELS["副社长"]):
                self._send_json({"success": False, "message": "无权修改该用户资料"}, 403)
                return
            if not username or username not in auth_manager.users:
                self._send_json({"success": False, "message": "用户不存在"})
                return
            updates = {k: v for k, v in data.items() if k not in ("username",)}
            result = auth_manager.update_user_profile(username, updates)
            if result.get("success"):
                audit_logger.log_update("用户信息", username, username,
                                        operator=username,
                                        changes=f"修改字段: {', '.join(updates.keys())}")
            self._send_json(result)
            return

        if path == "/api/attachment/delete":
            asset_id = data.get("id", "")
            asset = storage.get("asset", asset_id)
            requester = getattr(self, "request_user", None)
            if not asset:
                self._send_json({"success": False, "message": "附件不存在"}, 404)
                return
            if asset.get("owner") != requester.username and self.ROLE_LEVELS.get(requester.role, 0) < self.ROLE_LEVELS["部长"]:
                self._send_json({"success": False, "message": "无权删除该附件"}, 403)
                return
            try:
                attachment_manager.delete(asset)
                audit_logger.log_delete("附件", asset_id, asset.get("name", ""), operator=requester.username)
                self._send_json({"success": True})
            except (OSError, ValueError, FileNotFoundError) as exc:
                self._send_json({"success": False, "message": str(exc)}, 404)
            return

        if path == "/api/task/create":
            collaborators = data.get("collaborators", [])
            if isinstance(collaborators, str):
                collaborators = [item.strip() for item in collaborators.replace("，", ",").split(",") if item.strip()]
            try:
                task_id = task_engine.create_task(
                    name=data.get("name", ""), project_id=data.get("project_id", ""),
                    leader=data.get("leader", ""), collaborators=collaborators,
                    deadline=data.get("deadline", ""), deliverable=data.get("deliverable", ""),
                    acceptance_criteria=data.get("acceptance_criteria", ""),
                    dependencies=data.get("dependencies", ""), risks=data.get("risks", ""),
                )
            except ValueError as exc:
                self._send_json({"success": False, "message": str(exc)}, 400)
                return
            task = storage.get("task", task_id)
            audit_logger.log_create("任务", task_id, data.get("name", ""),
                                    operator=data.get("operator", "Web用户"))
            self._send_json({"success": True, "task": task})
            return

        if path == "/api/export":
            output_dir = os.environ.get('WINNER_AGENT_OUTPUT_DIR', os.path.join(os.path.dirname(os.path.abspath(__file__)), "output"))
            filepath = storage.export_all(output_dir)
            self._send_json({"success": True, "filepath": filepath})
            return

        if path == "/api/task/update":
            task_id = data.get("id", "")
            updates = {k: v for k, v in data.items() if k not in ("id", "operator", "token", "creator", "approver", "applicant", "idempotency_key") and not k.startswith("_")}
            if "status" in updates:
                updates["task_status"] = updates.pop("status")
            if "task_status" in updates and updates["task_status"] not in ("待认领", "待开始", "进行中", "待验收", "需返工", "阻塞", "已完成", "已取消"):
                self._send_json({"success": False, "message": "无效任务状态"}, 400)
                return
            result = storage.update("task", task_id, updates) if task_id else False
            if result:
                audit_logger.log_update("任务", task_id, storage.get("task", task_id).get("name", ""), operator=data["operator"], changes=f"修改字段: {', '.join(updates.keys())}")
                if updates.get("task_status") == "已完成":
                    v151_service.record_event(data["operator"], "task_completed", task_id, 1, {"task_id": task_id})
            self._send_json({"success": result, "message": "任务已更新" if result else "任务不存在"},
                            200 if result else 404)
            return

        if path == "/api/decision/create":
            dec_id = decision_engine.create_decision(
                topic=data.get("topic", ""),
                decision=data.get("decision", ""),
                decision_maker=data.get("_auth_username", ""),
                facts_and_sources=data.get("facts_and_sources", ""),
                options=data.get("options", ""),
            )
            dec = storage.get("decision", dec_id)
            audit_logger.log_create("决策", dec_id, data.get("topic", ""),
                                    operator=data.get("_auth_username", "Web用户"),
                                    details="记录决策事项")
            self._send_json({"success": True, "decision": dec})
            return

        if path == "/api/decision/update":
            decision_id = data.get("id", "")
            updates = {k: v for k, v in data.items() if k not in ("id", "operator", "token", "creator", "approver", "applicant", "idempotency_key") and not k.startswith("_")}
            result = storage.update("decision", decision_id, updates) if decision_id else False
            if result:
                audit_logger.log_update("决策", decision_id, storage.get("decision", decision_id).get("topic", ""), operator=data["operator"], changes=f"修改字段: {', '.join(updates.keys())}")
            self._send_json({"success": result, "message": "决策已更新" if result else "决策不存在"},
                            200 if result else 404)
            return

        if path == "/api/gate/trigger":
            gate_id = data.get("gate_id", "")
            reason = data.get("reason", "")
            result = permission_manager.trigger_gate(gate_id, reason)
            audit_logger.log("闸门触发", "权限闸门", gate_id, gate_id,
                            operator=data.get("operator", "Web用户"),
                            details=f"触发闸门{gate_id}: {reason[:50]}",
                            level=audit_logger.LEVEL_WARN)
            self._send_json(result)
            return

        if path == "/api/gate/approve":
            gate_id = data.get("gate_id", "")
            request_user = getattr(self, "request_user", None)
            approver = request_user.username
            result = permission_manager.approve_gate(
                gate_id, approver, request_user.role, data.get("comment", ""))
            if result.get("success"):
                audit_logger.log_approve("权限闸门", gate_id, gate_id, gate_id,
                                         operator=approver or "Web用户")
            self._send_json(result, 200 if result.get("success") else 403)
            return

        if path == "/api/export":
            output_dir = os.environ.get('WINNER_AGENT_OUTPUT_DIR', os.path.join(os.path.dirname(os.path.abspath(__file__)), "output"))
            filepath = storage.export_all(output_dir)
            self._send_json({"success": True, "filepath": filepath})
            return

        # ========== AI 功能接口 ==========
        if path == "/api/ai/skill-chat":
            try:
                self._send_json(assistant_runtime.chat(data,self.request_user))
            except GovernanceError as exc:
                self._send_json({'success':False,'message':str(exc)},exc.status)
            return

        if path == "/api/ai/project-proposal":
            ai_service._load_config()
            result = ai_service.generate_project_proposal(
                project_name=data.get("project_name", ""),
                goal=data.get("goal", ""),
                leader=data.get("leader", ""),
                direction=data.get("direction", "")
            )
            self._send_json(result)
            return

        if path == "/api/ai/daily-report":
            ai_service._load_config()
            report = report_generator.generate_daily_report()
            report_dict = report.to_dict() if hasattr(report, 'to_dict') else {"date": getattr(report, 'date', ''), "markdown": report.to_markdown() if hasattr(report, 'to_markdown') else str(report)}
            result = ai_service.generate_daily_report_narrative(report_dict)
            self._send_json(result)
            return

        if path == "/api/ai/weekly-review":
            ai_service._load_config()
            review = report_generator.generate_weekly_review()
            review_dict = review.to_dict() if hasattr(review, 'to_dict') else {"week_start": getattr(review, 'week_start', ''), "markdown": review.to_markdown() if hasattr(review, 'to_markdown') else str(review)}
            result = ai_service.generate_weekly_review_narrative(review_dict)
            self._send_json(result)
            return

        if path == "/api/ai/match-competition":
            ai_service._load_config()
            competition_info = data.get("competition_info", "")
            project_list = project_engine.get_all_projects()
            result = ai_service.match_competition_project(competition_info, project_list)
            self._send_json(result)
            return

        if path == "/api/ai/gonogo":
            ai_service._load_config()
            result = ai_service.generate_competition_gonogo(
                competition_name=data.get("competition_name", ""),
                project_name=data.get("project_name", ""),
                project_info=data.get("project_info", "")
            )
            self._send_json(result)
            return

        if path == "/api/ai/policy-qa":
            ai_service._load_config()
            result = ai_service.answer_policy_question(
                question=data.get("question", ""),
                context=data.get("context", "")
            )
            self._send_json(result)
            return

        if path == "/api/ai/policy-qa-kb":
            ai_service._load_config()
            result = ai_service.answer_policy_question_with_kb(
                question=data.get("question", "")
            )
            self._send_json(result)
            return

        if path == "/api/ai/content-draft":
            ai_service._load_config()
            result = ai_service.generate_content_draft(
                content_type=data.get("content_type", "新闻留档"),
                project_info=data.get("project_info", ""),
                target_audience=data.get("target_audience", "")
            )
            self._send_json(result)
            return

        # ========== 成员管理 ==========
        if path == "/api/member/create":
            from core.models import Member
            member = Member(
                name=data.get("name", ""),
                student_id=data.get("student_id", ""),
                department=data.get("department", ""),
                position=data.get("position", ""),
                grade=data.get("grade", ""),
                major=data.get("major", ""),
                phone=data.get("phone", ""),
                email=data.get("email", ""),
                role=data.get("role", "成员"),
            )
            member_id = storage.add(member)
            audit_logger.log_create("成员", member_id, data.get("name", ""),
                                    operator=data.get("operator", "Web用户"),
                                    details=f"部门: {data.get('department', '')}, 职位: {data.get('position', '')}")
            self._send_json({"success": True, "member_id": member_id})
            return

        if path == "/api/member/update":
            member_id = data.get("id", "")
            updates = {k: v for k, v in data.items() if k not in ("id", "operator", "token", "creator", "approver", "applicant", "idempotency_key") and not k.startswith("_")}
            result = storage.update("member", member_id, updates)
            if result:
                member = storage.get("member", member_id)
                audit_logger.log_update("成员", member_id, member.get("name", "") if member else "",
                                        operator=data.get("operator", "Web用户"),
                                        changes=f"修改字段: {', '.join(updates.keys())}")
            self._send_json({"success": result})
            return

        # ========== 用户认证 ==========
        if path == "/api/auth/register":
            result = auth_manager.register(
                username=data.get("username", ""),
                password=data.get("password", ""),
                # 注册接口不接受客户端提交的高权限角色，晋升必须走受保护的管理接口。
                role="成员",
                name=data.get("name", ""),
                department=data.get("department", ""),
                phone=data.get("phone", ""),
                student_id=data.get("student_id", ""),
                email=data.get("email", ""),
                invite_code=data.get("invite_code", "")
            )
            if result["success"]:
                audit_logger.log_create("用户", result["user"]["username"], result["user"]["name"],
                                        operator="系统", details=f"用户注册，角色: {result['user']['role']}")
            self._send_json(result)
            return

        if path == "/api/auth/login":
            username, password = data.get("username", ""), data.get("password", "")
            if not isinstance(username, str) or not isinstance(password, str) or len(username) > 128 or len(password) > 1024:
                self._send_json({"success": False, "message": "登录参数无效"}, 400)
                return
            if not REQUEST_LIMITER.allow([("login-account:" + username.lower(), 10, 300)]):
                self._send_json({"success": False, "message": "请求过于频繁，请稍后再试"}, 429)
                return
            if username not in auth_manager.users:
                auth_manager._hash_password(password, "0" * 32, "pbkdf2_sha256")
            result = auth_manager.login(
                username=data.get("username", ""),
                password=data.get("password", "")
            )
            if result["success"]:
                audit_logger.log("登录", "用户", result["user"]["username"], result["user"]["name"],
                                operator=result["user"]["username"], details="用户登录")
                v151_service.record_event(result["user"]["username"], "login", details={"source": "web"})
            self._send_json(result)
            return

        if path == "/api/auth/logout":
            result = auth_manager.logout(self._bearer_token())
            self._send_json(result)
            return

        if path == "/api/auth/change-password":
            user = getattr(self, "request_user", None)
            if not user:
                self._send_json({"success": False, "message": "未登录或会话已过期"})
                return
            result = auth_manager.change_password(
                username=user.username,
                old_password=data.get("old_password", ""),
                new_password=data.get("new_password", "")
            )
            if result.get("success"):
                invalidate_sessions(auth_manager, user.username)
            self._send_json(result)
            return

        # ========== 用户管理（仅社长） ==========
        if path == "/api/auth/update-role":
            operator = getattr(self, "request_user", None)
            if not operator or operator.role != "社长":
                self._send_json({"success": False, "message": "权限不足，仅社长可修改用户角色"})
                return
            result = auth_manager.update_user_role(
                username=data.get("username", ""),
                new_role=data.get("new_role", "成员"),
                operator_role=operator.role,
                department=data.get("department")
            )
            if result["success"]:
                audit_logger.log("权限变更", "用户", data.get("username", ""), data.get("username", ""),
                                operator=operator.username,
                                details=f"角色变更为: {data.get('new_role', '成员')}，部门变更为: {data.get('department', '未设置')}",
                                level=audit_logger.LEVEL_WARN)
            self._send_json(result)
            return

        if path == "/api/auth/reset-password":
            operator = getattr(self, "request_user", None)
            if not operator or operator.role != "社长":
                self._send_json({"success": False, "message": "权限不足，仅社长可重置密码"})
                return
            username = data.get("username", "")
            new_password = data.get("new_password", "")
            valid, message = auth_manager.check_password_complexity(new_password)
            if not valid:
                self._send_json({"success": False, "message": message})
                return
            if username not in auth_manager.users:
                self._send_json({"success": False, "message": "用户不存在"})
                return
            user = auth_manager.users[username]
            user.salt = secrets.token_hex(16)
            user.password_algo = "pbkdf2_sha256"
            user.password_hash = auth_manager._hash_password(new_password, user.salt, user.password_algo)
            auth_manager._save_users()
            invalidate_sessions(auth_manager, username)
            audit_logger.log("密码重置", "用户", username, username,
                            operator=operator.username,
                            details="管理员重置了用户密码（密码内容不记录）",
                            level=audit_logger.LEVEL_WARN)
            self._send_json({"success": True, "message": "密码已重置，请通过安全渠道告知用户"})
            return

        if path == "/api/auth/create-user":
            operator = getattr(self, "request_user", None)
            result = auth_manager.create_user(
                username=data.get("username", ""), password=data.get("password", ""),
                role=data.get("role", "成员"), name=data.get("name", ""),
                department=data.get("department", ""))
            if result.get("success"):
                audit_logger.log_create("用户", data.get("username", ""), data.get("name", ""),
                                        operator=operator.username)
            self._send_json(result, 200 if result.get("success") else 400)
            return

        if path == "/api/auth/delete-user":
            token = data.get("token", "")
            operator = auth_manager.verify_token(token)
            if not operator or operator.role != "社长":
                self._send_json({"success": False, "message": "权限不足，仅社长可删除用户"})
                return
            result = auth_manager.delete_user(
                username=data.get("username", ""),
                operator_role=operator.role
            )
            if result["success"]:
                audit_logger.log_delete("用户", data.get("username", ""), data.get("username", ""),
                                        operator=operator.username)
            self._send_json(result)
            return

        # ========== V1.4 积分系统 ==========
        if path == "/api/points/add":
            member_id = data.get("member_id", "")
            amount = int(data.get("amount", 0))
            point_type = data.get("point_type", "")
            member_name = data.get("member_name", "")
            source = data.get("source", "")
            description = data.get("description", "")
            applicant = data.get("applicant", "系统")
            need_approval = data.get("need_approval", False)
            if not member_id or not point_type or amount <= 0:
                self._send_json({"success": False, "message": "参数不完整"})
                return
            result = points_manager.add_points(
                member_id=member_id, amount=amount, point_type=point_type,
                member_name=member_name, source=source, description=description,
                applicant=applicant, need_approval=need_approval
            )
            if result["success"] and result["status"] == "confirmed":
                audit_logger.log("积分变更", "成员", member_id, member_name or member_id,
                                operator=applicant,
                                details=f"{point_type}: +{amount}分",
                                level=audit_logger.LEVEL_INFO)
                v151_service.record_event(member_id, "points_confirmed", source, amount, {"point_type": point_type})
            self._send_json(result)
            return

        if path == "/api/points/apply":
            result = points_manager.add_points(
                member_id=data.get("_auth_username", ""), amount=int(data.get("amount", 0)),
                point_type=data.get("type", ""), description=data.get("description", ""),
                applicant=data.get("applicant", data.get("_auth_username", "")), need_approval=True)
            self._send_json(result)
            return

        if path == "/api/points/approve":
            log_id = data.get("log_id", "")
            approver = data.get("approver", "管理员")
            approved = data.get("approved", True)
            comment = data.get("comment", "")
            if not log_id:
                self._send_json({"success": False, "message": "缺少log_id"})
                return
            result = points_manager.approve_log(log_id, approver=approver,
                                                 approved=approved, comment=comment)
            if result["success"]:
                audit_logger.log("积分审核", "积分", log_id, log_id,
                                operator=approver,
                                details=f"{'通过' if approved else '拒绝'}: {comment}",
                                level=audit_logger.LEVEL_WARN if not approved else audit_logger.LEVEL_INFO)
                if approved:
                    pending = next((x for x in points_manager.logs if x.log_id == log_id), None)
                    if pending:
                        v151_service.record_event(pending.member_id, "points_confirmed", pending.source, pending.amount, {"point_type": pending.point_type, "log_id": log_id})
            self._send_json(result)
            return

        if path == "/api/points/deduct":
            member_id = data.get("member_id", "")
            amount = int(data.get("amount", 0))
            reason = data.get("reason", "")
            operator = data.get("operator", "管理员")
            if not member_id or amount <= 0 or not reason:
                self._send_json({"success": False, "message": "参数不完整"})
                return
            result = points_manager.deduct_points(member_id, amount, reason, operator)
            if result["success"]:
                audit_logger.log("积分扣减", "成员", member_id, member_id,
                                operator=operator,
                                details=f"{reason}: -{amount}分",
                                level=audit_logger.LEVEL_WARN)
            self._send_json(result)
            return

        # ========== V1.4.1 数据备份 ==========
        if path == "/api/backup/create":
            if os.environ.get('WINNER_AGENT_LOCAL_HOME'):
                self._send_json({'success': False, 'message': '局域网版请先停止主机，使用 local_backup.py create 生成加密一致性备份。旧网页备份不作为迁移依据。'}, 409)
                return
            if not backup_manager:
                self._send_json({"success": False, "message": "备份模块未加载"})
                return
            backup_name = data.get("backup_name", "")
            note = data.get("note", "")
            try:
                result = backup_manager.create_backup(backup_name=backup_name, note=note)
            except Exception as e:
                log_web_error(f"创建备份失败: {e}")
                self._send_json({"success": False, "message": f"创建备份失败: {e}"})
                return
            if result.get("success"):
                try:
                    backup_info = result.get("backup", {})
                    audit_logger.log("数据备份", "系统", backup_info.get("backup_id", ""),
                                    backup_info.get("backup_name", ""),
                                    operator=data.get("operator", "系统"),
                                    details=f"创建备份：{backup_info.get('files_count', 0)}个文件",
                                    level=audit_logger.LEVEL_INFO)
                except Exception as e:
                    log_web_error(f"记录备份审计日志失败: {e}")
            self._send_json(result)
            return

        if path == "/api/backup/restore":
            if os.environ.get('WINNER_AGENT_LOCAL_HOME'):
                self._send_json({'success': False, 'message': '局域网版禁止运行中覆盖恢复；请使用 local_backup.py restore 恢复到独立新目录并核验。'}, 409)
                return
            if not backup_manager:
                self._send_json({"success": False, "message": "备份模块未加载"})
                return
            backup_name = data.get("backup_name", "")
            confirm = data.get("confirm", False)
            result = backup_manager.restore_backup(backup_name, confirm=confirm)
            if result["success"]:
                audit_logger.log("数据恢复", "系统", backup_name, backup_name,
                                operator=data.get("operator", "系统"),
                                details=f"从备份恢复：{len(result.get('restored_files', []))}个文件",
                                level=audit_logger.LEVEL_WARN)
            self._send_json(result)
            return

        if path == "/api/backup/delete":
            if not backup_manager:
                self._send_json({"success": False, "message": "备份模块未加载"})
                return
            backup_name = data.get("backup_name", "")
            result = backup_manager.delete_backup(backup_name)
            if result["success"]:
                audit_logger.log("备份删除", "系统", backup_name, backup_name,
                                operator=data.get("operator", "系统"),
                                level=audit_logger.LEVEL_WARN)
            self._send_json(result)
            return

        self._send_json({"error": "API不存在"}, 404)

    def log_message(self, format, *args):
        """简化日志输出"""
        print(f"  [{getattr(self, 'command', 'CONNECT')}] {urlparse(getattr(self, 'path', '')).path}")


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8080

    # 确保web目录存在
    os.makedirs(WEB_DIR, exist_ok=True)

    print("\n" + "=" * 60)
    print("  Winner 青创社管理层助理 Agent · Web 服务")
    print("=" * 60)
    host = os.environ.get("WINNER_AGENT_HOST", "127.0.0.1")
    print(f"\n  服务地址: http://{host}:{port}")
    print(f"  API 文档: http://{host}:{port}/api/status")
    print("  公网访问请使用 HTTPS 反向代理")
    print("\n  按 Ctrl+C 停止服务\n")

    server = BoundedHTTPServer((host, port), AgentHandler)
    server.daemon_threads = True
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\n服务已停止。")
        server.server_close()


if __name__ == "__main__":
    main()
