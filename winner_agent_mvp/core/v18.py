"""V1.8+ 公司业务预留层。与社团治理对象分表、分领域、分租户。"""
from datetime import datetime
import uuid

from .storage import storage


def _now(): return datetime.now().strftime("%Y-%m-%d %H:%M:%S")
def _id(prefix): return f"{prefix}-{uuid.uuid4().hex[:10]}"


class BusinessBoundaryService:
    TENANT = "company"
    DOMAIN = "company_business"
    FORBIDDEN_FIELDS = {"bank_card", "id_card", "identity_card", "银行卡", "身份证", "password", "secret"}
    CONTRACTS = {
        "customer": {"object": "business_customer", "fields": ["name", "contacts", "source", "needs", "follow_ups", "authorization_scope"]},
        "project": {"object": "business_project", "fields": ["name", "customer_id", "quote", "contract_status", "milestones", "owner", "acceptance_records", "source_social_project_id", "data_ownership"]},
        "delivery": {"object": "business_delivery", "fields": ["project_id", "deliverables", "versions", "work_logs", "costs", "external_reviews", "after_sales"]},
        "finance": {"object": "business_finance_contract", "fields": ["project_id", "income", "costs", "receivables", "payments", "invoices", "profit"]},
    }

    def _clean(self, data, fields):
        if any(str(k).lower() in self.FORBIDDEN_FIELDS for k in data):
            raise ValueError("公司业务预留接口不保存银行卡、身份证或密钥等非必要敏感信息")
        return {k: data.get(k) for k in fields if k in data}

    def _write(self, kind, data, actor, idempotency_key):
        if not idempotency_key or len(str(idempotency_key)) > 128:
            return {"success": False, "message": "写入接口必须提供有效 Idempotency-Key"}
        idem_id = f"{self.TENANT}:{idempotency_key}"
        previous = storage.get("business_idempotency", idem_id)
        if previous: return {"success": True, "replayed": True, "data": storage.get(kind, previous.get("object_id"))}
        object_id = _id(kind.replace("business_", "biz")); payload = dict(data); payload.update({"id": object_id, "tenant_id": self.TENANT, "domain": self.DOMAIN, "created_by": actor, "created_at": _now(), "updated_at": _now()})
        storage.add_record(kind, payload); storage.add_record("business_idempotency", {"id": idem_id, "tenant_id": self.TENANT, "key": idempotency_key, "object_type": kind, "object_id": object_id, "created_at": _now()})
        return {"success": True, "data": payload, "replayed": False}

    def create(self, kind, data, actor, idempotency_key):
        contract = self.CONTRACTS[kind]
        try: payload = self._clean(data, contract["fields"])
        except ValueError as exc: return {"success": False, "message": str(exc)}
        return self._write(contract["object"], payload, actor, idempotency_key)

    def list(self, kind):
        object_type = self.CONTRACTS[kind]["object"]
        return [x for x in storage.get_all(object_type) if x.get("tenant_id") == self.TENANT]

    def copy_social_project(self, project_id, actor, authorization_confirmed, data_ownership, idempotency_key):
        if authorization_confirmed is not True: return {"success": False, "message": "复制社团项目必须重新确认授权"}
        if not data_ownership: return {"success": False, "message": "必须明确公司业务数据归属"}
        source = storage.get("project", project_id)
        if not source: return {"success": False, "message": "社团项目不存在"}
        # 仅复制商业必要信息，不默认复制成员、积分、徽章、内部知识和联系人隐私。
        payload = {"name": source.get("name", ""), "customer_id": "", "quote": None, "contract_status": "待确认", "milestones": [], "owner": "", "acceptance_records": [], "source_social_project_id": project_id, "data_ownership": data_ownership}
        return self._write("business_project", payload, actor, idempotency_key)

    def finance_contract(self, data, actor, idempotency_key):
        try: payload = self._clean(data, self.CONTRACTS["finance"]["fields"])
        except ValueError as exc: return {"success": False, "message": str(exc)}
        return self._write("business_finance_contract", payload, actor, idempotency_key)

    def schemas(self):
        return {"tenant": self.TENANT, "domain": self.DOMAIN, "api_version": "v1", "contracts": self.CONTRACTS, "boundaries": {"social_data_default_export": False, "social_points_are_salary": False, "finance_full_system": False, "sensitive_identity_storage": False}}


business_boundary = BusinessBoundaryService()
