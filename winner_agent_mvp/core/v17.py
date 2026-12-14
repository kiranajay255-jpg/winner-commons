"""V1.7 积分兑换商城与治理运营分析。"""
from datetime import datetime
import threading
import uuid

from .storage import storage
from .points import points_manager


def _now(): return datetime.now().strftime("%Y-%m-%d %H:%M:%S")
def _id(prefix): return f"{prefix}-{uuid.uuid4().hex[:10]}"


class MallService:
    STATES = ("申请中", "已锁定", "待审批", "已批准", "已发放", "待确认", "已完成", "已取消", "已拒绝", "已过期", "已退款")

    def __init__(self):
        self.storage = storage
        self._lock = threading.RLock()

    def list_products(self, include_inactive=False):
        rows = self.storage.get_all("mall_product")
        return rows if include_inactive else [x for x in rows if x.get("active", True)]

    def save_product(self, data, product_id=""):
        item = dict(data or {}); item.pop("id", None)
        item["price"] = max(0, int(item.get("price", item.get("points", 0)) or 0))
        item["stock"] = max(0, int(item.get("stock", 0) or 0))
        item["active"] = bool(item.get("active", True)); item["updated_at"] = _now()
        item.setdefault("resource_type", "其他"); item.setdefault("approval_required", True); item.setdefault("delivery_method", "负责人发放")
        if product_id:
            return self.storage.update("mall_product", product_id, item) and product_id
        product_id = _id("product"); item.update({"id": product_id, "created_at": _now()}); self.storage.add_record("mall_product", item); return product_id

    def create_order(self, product_id, member_id):
        with self._lock:
            product = self.storage.get("mall_product", product_id)
            if not product or not product.get("active", True): return {"success": False, "message": "商品不存在或已下架"}
            if int(product.get("stock", 0)) <= 0: return {"success": False, "message": "库存不足"}
            active = [x for x in self.storage.get_all("mall_order") if x.get("product_id") == product_id and x.get("member_id") == member_id and x.get("status") not in ("已取消", "已拒绝", "已过期", "已退款")]
            if active: return {"success": False, "message": "你已申请过该商品，不能重复兑换"}
            account = points_manager.get_account(member_id)
            if not account or account.balance < int(product.get("price", 0)): return {"success": False, "message": "积分余额不足"}
            self.storage.update("mall_product", product_id, {"stock": int(product.get("stock", 0)) - 1})
            order = {"id": _id("order"), "product_id": product_id, "member_id": member_id, "price": int(product.get("price", 0)), "status": "待审批" if product.get("approval_required", True) else "已批准", "created_at": _now(), "locked_at": _now(), "expires_at": product.get("valid_until", ""), "delivery_status": "未发放"}
            self.storage.add_record("mall_order", order)
            return {"success": True, "order": order}

    def approve(self, order_id, operator, approved=True, reason=""):
        order = self.storage.get("mall_order", order_id)
        if not order or order.get("status") not in ("待审批", "已锁定", "申请中"): return {"success": False, "message": "订单不存在或无需审批"}
        status = "已批准" if approved else "已拒绝"
        self.storage.update("mall_order", order_id, {"status": status, "reviewer": operator, "reviewed_at": _now(), "review_reason": reason})
        if not approved: self._release_stock(order)
        return {"success": True, "status": status}

    def _release_stock(self, order):
        product = self.storage.get("mall_product", order.get("product_id", ""))
        if product: self.storage.update("mall_product", product["id"], {"stock": int(product.get("stock", 0)) + 1})

    def deliver(self, order_id, operator, note=""):
        order = self.storage.get("mall_order", order_id)
        if not order or order.get("status") != "已批准": return {"success": False, "message": "订单未获批准，不能发放"}
        self.storage.update("mall_order", order_id, {"status": "待确认", "delivery_status": "已发放", "delivered_by": operator, "delivered_at": _now(), "delivery_note": note})
        result = points_manager.deduct_points(order["member_id"], int(order["price"]), f"兑换商城商品：{order['product_id']}", operator)
        if not result.get("success"):
            self.storage.update("mall_order", order_id, {"status": "已批准", "delivery_status": "未发放"})
            return result
        self.storage.update("mall_order", order_id, {"point_log_id": result.get("log_id", "")})
        return {"success": True, "status": "待确认", "point_log_id": result.get("log_id", "")}

    def confirm(self, order_id, member_id):
        order = self.storage.get("mall_order", order_id)
        if not order or order.get("member_id") != member_id or order.get("status") != "待确认": return {"success": False, "message": "订单不能确认"}
        self.storage.update("mall_order", order_id, {"status": "已完成", "confirmed_at": _now()}); return {"success": True, "status": "已完成"}

    def cancel_or_refund(self, order_id, operator, reason, refund=False):
        order = self.storage.get("mall_order", order_id)
        if not order or order.get("status") in ("已取消", "已退款", "已完成", "已拒绝"): return {"success": False, "message": "订单不能取消或退款"}
        if refund and order.get("point_log_id"):
            result = points_manager.refund_points(order["member_id"], int(order["price"]), reason, operator, order_id)
            if not result.get("success"): return result
        self._release_stock(order)
        self.storage.update("mall_order", order_id, {"status": "已退款" if refund else "已取消", "cancelled_by": operator, "cancelled_at": _now(), "cancel_reason": reason, "refund_log_id": result.get("log_id", "") if refund else ""})
        return {"success": True, "status": "已退款" if refund else "已取消"}

    def review(self, order_id, member_id, rating, comment=""):
        order = self.storage.get("mall_order", order_id)
        if not order or order.get("member_id") != member_id or order.get("status") != "已完成": return {"success": False, "message": "只有已完成订单可评价"}
        rating = max(1, min(5, int(rating))); item = {"id": _id("review"), "order_id": order_id, "member_id": member_id, "rating": rating, "comment": comment, "created_at": _now()}; self.storage.add_record("mall_review", item); return {"success": True, "review": item}

    def orders(self, member_id=""):
        rows = self.storage.get_all("mall_order"); return [x for x in rows if not member_id or x.get("member_id") == member_id]

    def dashboard(self):
        products = self.list_products(True); orders = self.orders(); reviews = self.storage.get_all("mall_review")
        spent = sum(x.get("price", 0) for x in orders if x.get("status") in ("待确认", "已完成"))
        counts = {}
        for x in orders:
            p = next((p for p in products if p.get("id") == x.get("product_id")), {})
            counts[p.get("resource_type", "其他")] = counts.get(p.get("resource_type", "其他"), 0) + 1
        return {"issued_points": sum(max(0, x.amount) for x in points_manager.logs if x.status == "confirmed"), "consumed_points": spent, "orders": len(orders), "low_stock": [p for p in products if p.get("active", True) and int(p.get("stock", 0)) <= int(p.get("low_stock_threshold", 2))], "popular_resources": counts, "satisfaction": round(sum(x.get("rating", 0) for x in reviews) / len(reviews), 2) if reviews else None, "updated_at": _now()}


class AnalyticsService:
    def dashboard(self):
        from .v151 import v151_service
        from .auth import auth_manager
        users = auth_manager.list_users(); member_ids = [x["username"] for x in users]
        activities = v151_service.activity_dashboard(member_ids)["members"]
        tasks = storage.get_all("task"); projects = storage.get_all("project"); awards = storage.get_all("badge_award"); assets = storage.get_all("knowledge_asset"); events = storage.get_all("activity_event")
        confirmed = [x for x in points_manager.logs if x.status == "confirmed"]
        metrics = {
            "active_members": {"value": len([x for x in activities if x["state"] == "活跃"]), "definition": "当前活跃度模型判定为活跃的成员数", "source": "activity_event/activity_status"},
            "task_delivery_rate": {"value": round(len([x for x in tasks if x.get("task_status") == "已完成"]) / max(1, len(tasks)), 4), "definition": "已完成任务数/任务总数", "source": "task"},
            "project_contribution_events": {"value": len([x for x in events if x.get("event_type") == "project_contribution"]), "definition": "已记录的项目贡献事件数", "source": "activity_event"},
            "granted_badges": {"value": len([x for x in awards if x.get("status") == "granted"]), "definition": "状态为 granted 的徽章记录数", "source": "badge_award"},
            "published_knowledge": {"value": len([x for x in assets if x.get("status") == "已发布"]), "definition": "已发布知识资产数", "source": "knowledge_asset"},
            "confirmed_point_flow": {"value": sum(x.amount for x in confirmed), "definition": "已确认积分流水金额，正数为发行、负数为消耗", "source": "point_logs"},
        }
        return {"metrics": metrics, "period": "截至当前，活跃度默认窗口由系统配置决定", "updated_at": _now(), "data_sources": ["auth users", "task", "project", "badge_award", "knowledge_asset", "activity_event", "point_logs"]}


mall_service = MallService()
analytics_service = AnalyticsService()
