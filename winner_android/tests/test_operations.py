"""Synthetic, offline coverage of the code packaged as phone_engine.py."""
import importlib.util
import json
from pathlib import Path
from datetime import date
from types import SimpleNamespace
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("phone_test", Path(__file__).resolve().parents[1] / "scripts/phone_engine.py")
engine = importlib.util.module_from_spec(spec)
spec.loader.exec_module(engine)


class Fixtures:
    def __init__(self):
        self.rows = {
            "project": [dict(id="p", name="Demo", stage="原型制作", next_node_date="2028-02-29",
                             next_node="Review", leader_email="NEVER_EXPORT"),
                        dict(id="x", status="已删除", name="removed")],
            "task": [dict(name="late", deadline="2028-02-27", project_id="p", task_status="阻塞",
                          circle_assignment={"pending": True, "note": "NEVER_EXPORT"}),
                     dict(name="now", deadline="2028-02-29 12:00", task_status="已完成", project_id="p"),
                     dict(name="later", deadline="2028-03-01", task_status="待开始"),
                     dict(name="unknown", deadline="2028-02-30", task_status="进行中"),
                     dict(name="removed", status="已删除"), dict(name="cancel", task_status="已取消")],
            "member": [dict(name="Example", department="Team", phone="NEVER_EXPORT",
                            delivery_records=[{"id":"a"}, {}, None]), dict(name="Example")],
            "competition": [dict(official_name="Sample", official_deadline="2028-03-01",
                                 school_deadline="2028-02-29", internal_deadline="2028-02-28",
                                 result="Demo result", award_count="2", awards=[{"id":"demo"}]),
                            dict(official_name="Other")]
        }

    def load_blob(self, key, default):
        return self.rows.get(key, default)

    def get_all(self, kind):
        return self.rows.get(kind, [])


class AssistantTests(unittest.TestCase):
    def setUp(self):
        self.board = {"today":"2026-12-31", "待办":[
            ["校对海报","2026-12-31","Demo","进行中"],
            ["汇总材料","2027-01-01","Demo","阻塞"],
            ["提交记录","2027-01-01","Other","已完成"],
            ["已撤销","2027-01-01","Demo","已取消"],
            ["旧任务","2026-12-15","Demo","待开始"]],
            "recordIds":{"待办":["a","b","c","d","e"]}, "项目":[], "赛事":[], "成员":[]}
        self.hits = [{"id":"source", "content":"原文"*400, "locator":{"paragraph":4},
                      "asset":{"title":"资料","source_type":"制度","version":2,"internal":"NEVER_EXPORT"}}]

    def ask(self, question, prior=None):
        return engine.assistant_turn(self.board, {"question":question, "context":(prior or {}).get("context")},
                                     lambda _:self.hits)

    def test_three_turns(self):
        week = self.ask("本周任务")
        self.assertEqual(week["context"]["refs"], ["a","b"])
        blocked = self.ask("其中阻塞的",week)
        self.assertEqual(blocked["context"]["refs"], ["b"])
        self.board["待办"][1][2] = "Changed"
        detail = self.ask("第一条谁负责",blocked)
        self.assertIn("Changed",detail["answer"])
        self.board["recordIds"]["待办"][1] = "new"
        self.assertFalse(self.ask("第一条",blocked)["items"])

    def test_filters(self):
        self.assertEqual(self.ask("明天任务 @Demo")["context"]["refs"],["b"])
        self.assertEqual(self.ask("已完成任务")["context"]["refs"],["c"])
        self.assertEqual(self.ask("「海报」任务")["context"]["refs"],["a"])
        late = self.ask("逾期任务")
        self.assertEqual(late["context"]["refs"],["e"])
        self.assertEqual(self.ask("那明天呢",late)["context"]["refs"],["b"])
        self.assertEqual(self.ask("今天任务",late)["context"]["refs"],["a"])

    def test_citation(self):
        result = self.ask("查资料 比赛")
        self.assertIn("赛事",result["context"]["topic"])
        self.assertTrue(result["hits"][0]["truncated"])
        self.assertEqual(result["hits"][0]["paragraph"],4)
        self.assertNotIn("NEVER_EXPORT",str(result))
        self.assertFalse(self.ask("第一条原文",result)["hits"][0]["truncated"])
        self.hits.clear()
        self.assertFalse(self.ask("第一条原文",result)["hits"])

    def test_task_is_draft(self):
        result = self.ask("帮我创建任务 明天 校对文案 @Demo")
        self.assertEqual(result["draft"], dict(name="校对文案",deadline="2027-01-01",leader="Demo"))
        self.assertNotIn("saved",result)
        self.assertNotIn("draft",self.ask("起草任务 一件；待办：另一件"))
        self.assertNotIn("draft",self.ask("删除所有任务"))

    def test_guard_before_sources(self):
        host=SimpleNamespace(auth_manager=SimpleNamespace(verify_token=lambda _:SimpleNamespace(role="成员")))
        with patch.object(engine,"server",host,create=True):
            with self.assertRaises(ValueError):
                engine.desk("demo","assistant","{}")

    def test_bounds(self):
        self.board["待办"]*=10
        self.board["recordIds"]["待办"]*=10
        self.assertEqual(len(self.ask("本周任务")["items"]),8)
        self.assertFalse(self.ask("第一条原文")["hits"])


class OperationsTests(unittest.TestCase):
    def setUp(self):
        self.store = Fixtures()
        self.day = date(2028, 2, 29)

    def test_week_calendar(self):
        report = engine.operations(self.store, self.day, "week")
        self.assertEqual((report["start"],report["end"]),("2028-02-28","2028-03-05"))
        self.assertEqual(len(report["events"]),6)
        self.assertEqual(report["counts"]["due"],2)
        self.assertEqual(report["counts"]["dueDone"],1)
        self.assertEqual(report["counts"]["competitionDates"],3)
        self.assertEqual(report["events"], sorted(report["events"]))

    def test_month_scope(self):
        report = engine.operations(self.store,self.day,"month")
        self.assertEqual(report["end"],"2028-02-29")
        self.assertNotIn("2028-03",str(report["events"]))
        self.assertEqual(report["counts"]["due"],2)
        self.assertEqual(report["counts"]["competitionDates"],2)
        self.assertEqual(report["results"],[("Sample","Demo result","2",1)])

    def test_overlap_and_permissions(self):
        report = engine.operations(self.store,self.day,"week")
        counts=report["counts"]
        self.assertEqual([counts[k] for k in ("tasks","risks","blocked","pending","overdue","undated")],
                         [4,2,1,1,1,1])
        self.assertEqual(report["projects"][0][2:],(1,2,1))
        self.assertEqual(counts["members"],2)
        self.assertEqual(counts["deliveries"],1)
        for marker in ("NEVER_EXPORT","removed","cancel"):
            self.assertNotIn(marker,str(report))

    def test_auth_before_access(self):
        for role in (None,"成员","部长","副社长","社长"):
            principal=SimpleNamespace(role=role) if role else None
            host=SimpleNamespace(auth_manager=SimpleNamespace(verify_token=lambda _:principal),storage=self.store)
            with patch.object(engine,"server",host,create=True):
                if role=="社长":
                    self.assertEqual(json.loads(engine.desk("test","operations","week"))["counts"]["tasks"],4)
                else:
                    with self.assertRaises(ValueError):
                        engine.desk("test","operations","week")

    def test_empty_and_year(self):
        self.store.rows.clear()
        data=engine.operations(self.store,date(2026,12,31),"week")
        self.assertEqual(data["end"],"2027-01-03")
        self.assertEqual(data["counts"]["tasks"],0)
        self.assertIn("当前已完成 0",data["report"])
        with self.assertRaises(ValueError):
            engine.operations(self.store,self.day,"unexpected")

    def test_priority_and_score(self):
        self.store.rows["task"][0]["id"] = "task1"
        data = engine.operations(self.store, self.day, "month")
        self.assertEqual([a[0] for a in data["actions"]], ["协调解除阻塞", "确认临期交付", "补齐日期"])
        self.assertEqual(data["actions"][0][4], "task1")
        self.assertEqual(data["health"][0][1], 60)
        self.assertIn("优先复盘", data["report"])

    def test_health_bounds_and_missing(self):
        self.store.rows["project"].extend([dict(id="q"), dict(stage="暂停"), dict(stage="终止归档")])
        self.store.rows["project"][0]["next_node_date"] = "2028-02-28"
        self.store.rows["task"].extend([dict(project_id="p", task_status="阻塞") for _ in range(4)])
        data = engine.operations(self.store, self.day, "week")
        self.assertEqual([r[1] for r in data["health"]], [0, -1])

    def test_action_window(self):
        self.store.rows["task"] = [dict(name=str(i), deadline="2028-03-0"+str(i)) for i in (3,4)]
        data = engine.operations(self.store, self.day, "week")
        self.assertEqual([row[1] for row in data["actions"]], ["3"])

    def test_points_by_id(self):
        for i, member in enumerate(self.store.rows["member"]):
            member["id"] = str(i)
        self.store.rows["point_logs"] = [dict(member_id="1", status="pending", note="NEVER_EXPORT"),
                                         dict(member_id="0", status="confirmed")]
        data = engine.operations(self.store, self.day, "month")
        self.assertEqual([m[3] for m in data["members"]], [0, 1])
        self.assertEqual(data["pointsPending"], 1)
        self.assertIn("Team · 1 条", data["report"])
        self.assertNotIn("NEVER_EXPORT", str(data))

    def test_sparse_trend(self):
        history = {}
        data = engine.operations(self.store, self.day, "week")
        engine.record_trend(data, history)
        self.assertTrue(data["saved"])
        engine.record_trend(data, history)
        self.assertFalse(data["saved"])
        self.store.rows.clear()
        later = engine.operations(self.store, date(2028, 3, 5), "week")
        engine.record_trend(later, history)
        self.assertEqual(later["trend"], [["2028-02-29", 3, 1, 1, 2], ["2028-03-05", 0, 0, 0, 0]])
        self.assertIn("逾期 -1", later["report"])
        self.assertNotIn("Example", str(history))

    def test_daily_retention(self):
        from datetime import timedelta
        history = {}
        for i in range(95):
            data = engine.operations(self.store, self.day + timedelta(days=i), "week")
            engine.record_trend(data, history)
        self.assertEqual(len(history), 90)
        self.store.rows.clear()
        updated = engine.operations(self.store, self.day + timedelta(days=94), "month")
        engine.record_trend(updated, history)
        self.assertTrue(updated["saved"])
        self.assertEqual(len(history), 90)
        self.assertEqual(updated["trend"][-1][1:], [0]*4)

    def test_flow_overlap(self):
        data = engine.work_queue(self.store, self.day, {})
        self.assertEqual(len(data["queue"]), 3)
        self.assertEqual(data["queue"][0]["tags"], ["阻塞", "逾期", "待审核"])
        self.assertEqual(data["queue"][0]["project"], "Demo")
        self.assertEqual(data["loads"], [["未指定", 3, 1]])
        self.assertNotIn("NEVER_EXPORT", str(data))

    def test_flow_zero_window(self):
        self.store.rows["task"].append(dict(name="today", deadline="2028-02-29"))
        data = engine.work_queue(self.store, self.day, {"rule":dict(days=0, signals=["临期"])})
        self.assertEqual([r["name"] for r in data["queue"]], ["today"])
        self.assertEqual(data["tomorrow"], "2028-03-01")

    def test_rule_validation(self):
        for rule in (dict(days=-1), dict(days=31), dict(days=True), dict(signals=[]),
                     dict(signals=["bad"]), dict(signals="逾期")):
            with self.assertRaises(ValueError):
                engine.flow_rule(rule)
        self.assertEqual(engine.flow_rule(dict(days=30, signals=["逾期"]*2))["signals"], ["逾期"])

    def test_rule_session(self):
        for role in ("部长", "社长"):
            host = SimpleNamespace(auth_manager=SimpleNamespace(verify_token=lambda _:SimpleNamespace(role=role)),
                                   storage=self.store)
            with patch.object(engine,"server",host,create=True), patch.object(engine,"execution",{}):
                if role == "部长":
                    for op in ("workflow", "saveRule"):
                        with self.assertRaises(ValueError):
                            engine.desk("demo", op, "{}")
                    self.assertFalse(engine.execution)
                else:
                    rule = dict(days=1, signals=["待审核"])
                    self.assertTrue(json.loads(engine.desk("demo","saveRule",json.dumps(rule)))["saved"])
                    result = json.loads(engine.desk("demo","workflow"))
                    self.assertEqual(result["rule"],rule)
                    self.assertEqual(len(result["queue"]),1)
                    self.assertFalse(result["saved"])

    def test_vote_summary(self):
        self.store.rows["point_request"] = [dict(id="q", status="approved", quorum=2),
            dict(id="p", status="pending", quorum=3, kind="test", reason="NEVER_EXPORT")]
        self.store.rows["point_vote"] = [dict(request_id="p", choice=choice, username="NEVER_EXPORT")
                                         for choice in ("agree","reject","agree")]
        data = engine.work_queue(self.store, self.day, {})
        self.assertEqual(data["requests"][0][:4], ["test","pending",2,3])
        self.assertNotIn("NEVER_EXPORT",str(data))

    def test_review_journal(self):
        from unittest.mock import Mock
        principal = SimpleNamespace(role="社长")
        host = SimpleNamespace(auth_manager=SimpleNamespace(verify_token=lambda _:principal))
        db = Mock()
        sink = Mock()
        state = {"reviews":[["date","task","choice"]]*30}
        pending = [("task/private-id",None,None,None)]
        with patch.multiple(engine, create=True, server=host, db=db, wire=Mock(), history={},
                            pending_reviews=pending, execution=state, export_data=lambda:"demo"):
            sink.store.side_effect = IOError
            with self.assertRaises(IOError):
                engine.resolve_review("demo",0,True,sink)
            db.rollback.assert_called_once()
            self.assertEqual(state["reviews"][0][0],"date")
            sink.store.side_effect = None
            engine.resolve_review("demo",0,False,sink)
            self.assertEqual(len(state["reviews"]),30)
            self.assertEqual(state["reviews"][0][1:],["task","保留本机"])
            self.assertNotIn("private-id",str(state))
            self.assertIsNone(pending[0])

    def test_meeting(self):
        parsed=engine.meeting_notes("决议：核对\\n待办：整理 @Demo 截止2028-02-29\\n待办：复盘 截止2028-02-30".replace("\\n","\n"))
        self.assertEqual(len(parsed["tasks"]),2)
        self.assertIn("2028-02-29",parsed["minutes"])
        self.assertNotIn("deadline",parsed["tasks"][1])
        self.assertIn("日期待补",parsed["minutes"])


if __name__ == "__main__":
    unittest.main()
