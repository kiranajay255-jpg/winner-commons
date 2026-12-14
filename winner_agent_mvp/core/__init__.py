"""
Winner 青创社管理层助理 Agent - 核心模块
版本由 config/settings.json 单一来源提供
"""

from .models import *
from .storage import storage
from .permissions import permission_manager
from .engine import (
    project_engine, competition_engine, ticket_engine,
    task_engine, decision_engine
)
from .reporter import report_generator
from .ai_service import ai_service
from .audit_log import audit_logger
from .auth import auth_manager
from .points import points_manager
from .backup import backup_manager
from .v151 import v151_service
from .v16 import knowledge_service
from .v17 import mall_service, analytics_service
from .v18 import business_boundary
from .version import VERSION, get_version

__version__ = VERSION
__all__ = [
    "storage", "permission_manager", "VERSION", "get_version",
    "project_engine", "competition_engine", "ticket_engine",
    "task_engine", "decision_engine", "report_generator", "ai_service",
    "audit_logger", "auth_manager", "points_manager", "backup_manager", "v151_service", "knowledge_service", "mall_service", "analytics_service", "business_boundary",
]
