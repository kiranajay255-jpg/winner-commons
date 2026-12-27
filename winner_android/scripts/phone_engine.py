"""Private, in-process Winner host. No TCP listener and no serialized session tokens."""
import base64
import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import re
import secrets
import sqlite3
import sys
import time
from email.message import Message
import http.client


daily_counts = {}
execution = {}
CONNECT = sqlite3.connect
DATABASE = "file:winner_phone?mode=memory&cache=shared"


def connect(path, *args, **kwargs):
    if Path(path).name != "winner_club.db":
        raise ValueError("手机模式仅使用业务库")
    db = CONNECT(DATABASE, *args, uri=True, **kwargs)
    db.execute("PRAGMA temp_store=MEMORY")
    return db


def start(folder, password, saved):
    global db, server, transfer, base, host, policy, wire, history, wire_key
    global listener, daily_counts, execution
    daily_counts = {}
    execution = {}
    pending_reviews.clear()
    root = Path(folder)
    os.chdir(root)
    sys.path.insert(0, str(root))
    import phone_transfer as transfer
    import wire_sync as wire
    listener = None
    for name in ["config", "data", "output", "knowledge", "logs", "attachments", "backups"]:
        (root / name).mkdir(exist_ok=True)
        os.environ["WINNER_AGENT_" + name.upper() + "_DIR"] = str(root / name)
    os.environ["WINNER_AGENT_LOCAL_HOME"] = str(root)
    os.environ["WINNER_AGENT_WEB_DIR"] = str(root / "v2.0")
    os.environ["WINNER_ADMIN_INITIAL_PASSWORD"] = password
    db = connect("winner_club.db", check_same_thread=False)
    sqlite3.connect = connect
    with contextlib.redirect_stdout(io.StringIO()):
        import web_server as server
    os.environ.pop("WINNER_ADMIN_INITIAL_PASSWORD", None)
    server.ERROR_LOG = os.devnull
    server.ai_service.usage_file = os.devnull
    host, base = secrets.token_hex(16), ""
    policy = {}
    if saved:
        doc = json.loads(saved)
        host, base = doc["host"], doc["base"]
        execution = doc.get("execution", {})
        daily_counts = doc.get("daily_counts", {})
        policy = doc.get("policy", {})
        db.execute("BEGIN IMMEDIATE")
        transfer.replace_rows(db, doc["tables"])
        db.commit()
        auth = server.auth_manager
        auth.users = auth._load_users()
        auth.invite_codes = auth._load_invite_codes()
        server.audit_logger.logs = server.audit_logger._load_logs()
        from core.points import points_manager
        points_manager._load()
        handler = server.AgentHandler
        requirements = handler._role_requirements()
        requirements.update({k:v for k,v in policy.items() if v in handler.ROLE_LEVELS})
        requirements.update(handler.SECURITY_FLOOR)
        handler._role_requirements = classmethod(lambda cls: dict(requirements))
    wire_key = wire.secret(password, host)
    history = (doc.get("wire") if saved else None) or wire.versions(wire.rows(db), {})
    server.offline_workspace.host_id = host
    return export_data()


def export_data():
    global history
    history = wire.versions(wire.rows(db), history)
    return transfer.encode(dict(host=host, base=base, policy=policy, wire=history, daily_counts=daily_counts, execution=execution, tables=transfer.snapshot(db))).decode()


def pending_sources():
    rows = server.storage.get_all("competition")
    checks = server.storage.load_blob("phone_source_checks", {})
    pending = []
    for row in rows:
        url = row.get("official_source", "")
        if not isinstance(url, str) or not url.startswith("https://"):
            continue
        key = row["id"]
        prior = checks.get(key, {})
        if time.time() - prior.get("time", 0) < 86400:
            continue
        pending.append((prior.get("time", 0), key, url, row.get("official_name", "")))
    return json.dumps(sorted(pending)[:3])


def fetch_sources(pending):
    from safe_web_fetch import fetch_public_text
    results = {}
    for _, key, url, title in json.loads(pending):
        try:
            text = " ".join(fetch_public_text(url, https_only=True).split())
            if not text:
                continue
            sha = hashlib.sha256(text.encode()).hexdigest()
            excerpts = re.findall(r".{0,28}(?:截止|报名时间|提交时间).{0,65}", text)
            results[key] = dict(time=int(time.time()), sha=sha, url=url,
                               title=title, summary=" · ".join(excerpts[:3]))
        except (ValueError, OSError, http.client.HTTPException):
            continue
    return json.dumps(results)


def merge_sources(fetched):
    checks = server.storage.load_blob("phone_source_checks", {})
    urls = {r["id"]: r.get("official_source") for r in server.storage.get_all("competition")}
    checks = {k:v for k,v in checks.items() if urls.get(k) == v["url"]}
    checked = 0
    for key, item in json.loads(fetched).items():
        if urls.get(key) != item["url"]:
            continue
        old = checks.get(key, {})
        item["changed"] = bool(old.get("sha") and old["sha"] != item["sha"])
        checks[key] = item
        checked += 1
    if checked:
        server.storage.save_blob("phone_source_checks", checks)
    return json.dumps({"checked": checked, "items": list(checks.values())}, ensure_ascii=False)


def request(method, path, token, content_type, encoded):
    if method not in ("GET", "POST") or not path.startswith("/api/") or len(path) > 8192:
        raise ValueError("不支持的请求")
    if any(c in path + token + content_type for c in "\r\n"):
        raise ValueError("无效请求")
    if path.split("?",1)[0] in ("/api/activity-proposals", "/api/activity-proposal/update"):
        return json.dumps(dict(status=403, body=base64.b64encode(
            '{"success":false,"message":"活动提案使用独立数据源，请在云工作区或联机管理站查看"}'.encode()).decode()))
    if path.startswith(("/api/backup", "/api/restore", "/api/attachment/", "/api/key",
                        "/api/permissions/update", "/api/records/export",
                        "/api/ai/config", "/api/settings", "/api/export", "/api/public/")):
        return json.dumps(dict(status=403, body=base64.b64encode(
            '{"success":false,"message":"请在已连接的电脑平台处理文件、备份或服务设置"}'.encode()).decode()))
    data = base64.b64decode(encoded, validate=True)
    if len(data) > 2_097_152:
        raise ValueError("请求过大")
    handler = server.AgentHandler.__new__(server.AgentHandler)
    handler.path = path
    handler.command = method
    handler.client_address = ("127.0.0.1", 0)
    handler.headers = Message()
    handler.headers["Authorization"] = token
    handler.headers["Content-Type"] = content_type
    handler.headers["Content-Length"] = str(len(data))
    handler.rfile, handler.wfile = io.BytesIO(data), io.BytesIO()
    response = {"status": 200, "type": "application/json"}
    handler.send_response = lambda status, *args: response.update(status=status)
    handler.send_header = lambda k, v: response.update(type=v) if k.lower() == "content-type" else None
    handler.end_headers = lambda: None
    with contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
        (handler.do_GET if method == "GET" else handler.do_POST)()
    response["body"] = base64.b64encode(handler.wfile.getvalue()).decode()
    return json.dumps(response)


def cancel_receive():
    global listener
    active, listener = listener, None
    if active:
        active.close()


pending_reviews = []


def resolve_review(token, position, use_remote, sink):
    global history
    user = server.auth_manager.verify_token(token)
    if not user or user.role != "社长":
        raise ValueError("需社长确认")
    previous = history
    prior_log = execution.get("reviews", [])
    db.execute("BEGIN IMMEDIATE")
    try:
        history = wire.resolve(db, history, pending_reviews[position], use_remote)
        kind = pending_reviews[position][0].split("/")[0]
        kind = kind if kind in ("project", "task", "competition", "member") else "记录"
        execution["reviews"] = [[time.strftime("%Y-%m-%d %H:%M"), kind,
                                 "采用对端" if use_remote else "保留本机"], *prior_log[:29]]
        sink.store(export_data())
        db.commit()
        pending_reviews[position] = None
    except Exception:
        history = previous
        execution["reviews"] = prior_log
        db.rollback()
        raise


def find_peers(token, networks, orders=False):
    import peer_discovery
    user = server.auth_manager.verify_token(token)
    if not user or user.role != "社长":
        return json.dumps({"error": "请先使用社长账号登录"})
    return json.dumps({"peers": peer_discovery.find(wire_key, interfaces=json.loads(networks))})


def manage_devices(token, action, peer, name):
    from trusted_devices import Devices
    user = server.auth_manager.verify_token(token)
    if not user or user.role != "社长":
        raise ValueError("请先以社长登录")
    return json.dumps(Devices(Path.cwd(), host, wire_key).manage(action, peer, name))


def wireless(address, receive, token, sink, code=""):
    global listener, history
    import socket
    pending_reviews.clear()
    user = server.auth_manager.verify_token(token)
    if not user or user.role != "社长":
        return json.dumps({"error": "请使用社长账号登录后再同步"})
    try:
        if receive:
            import peer_discovery
            with wire.listen(address) as active, peer_discovery.advertise(wire_key, address):
                listener = active
                active.settimeout(0.5)
                sink.ready()
                end = time.monotonic() + 90
                while listener is active and time.monotonic() < end:
                    try:
                        sock, _ = active.accept()
                        break
                    except socket.timeout:
                        continue
                else:
                    raise TimeoutError()
                listener = None
        else:
            sock = wire.connect(address)
        with sock:
            current = server.auth_manager.verify_token(token)
            if not current or current.role != "社长":
                return json.dumps({"error": "登录已过期，请重新登录后同步"})
            from trusted_devices import Devices
            session, peer = Devices(Path.cwd(), host, wire_key).handshake(sock, receive, wire_key, code)
            if code:
                return json.dumps({"paired":peer})
            db.execute("BEGIN IMMEDIATE")
            def commit(index):
                global history
                old = history
                history = index
                try:
                    sink.store(export_data())
                    db.commit()
                except Exception:
                    history = old
                    raise
            return json.dumps(wire.exchange(sock, receive, session, db, history, policy, commit, pending_reviews))
    except TimeoutError:
        return json.dumps({"error": "等待结束。请检查两端 Wi-Fi、地址和接收窗口后重试。"})
    except OSError:
        return json.dumps({"error": "连接中断或端口不可用，请核对地址、网络互访和防火墙。若已保存请再同步一次核对。"})
    except Exception:
        return json.dumps({"error": "未完成双端确认。首次连接、撤销或重装后请先配对，并检查两端版本。请核对同一管理库、口令、权限、版本和剩余空间，再重新同步。"})
    finally:
        cancel_receive()
        if db.in_transaction:
            db.rollback()


def catalog(token):
    user = server.auth_manager.verify_token(token)
    if not user or user.role != "社长":
        raise ValueError("仅社长可开启协作室")
    rows = project_catalog(server.storage)
    rows["_scope"] = hashlib.sha256(("circle:" + host).encode()).hexdigest()
    rows["_people"] = {
        hashlib.sha256((rows["_scope"] + str(m["id"])).encode()).hexdigest()[:32]:
            " ".join(str(m["name"]).split())[:26] + " · " + " ".join(str(m.get("department") or "未分部").split())[:22]
        for m in server.storage.get_all("member")
        if m.get("id") and m.get("name") and m.get("status") not in ("已删除", "已离社", "已退出", "已归档")
    }
    return json.dumps(rows, ensure_ascii=False)


def project_catalog(storage):
    """Construct fields by allowlist. No source records, ids or contact fields leave this function."""
    def text(value):
        return " ".join(str(value or "").split())[:90]
    public, leaders, private = [], [], []
    for kind, label, title, fields in (
            ("competition", "比赛", "official_name", ("official_deadline", "level")),
            ("club_notification", "通知", "title", ()),
            ("project", "项目", "name", ("stage", "level")),
            ("member", "成员", "name", ("department", "position"))):
        for obj in storage.get_all(kind)[:300]:
            if obj.get("status") == "已删除":
                continue
            if kind == "club_notification" and obj.get("status") != "已发布":
                continue
            name = text(obj.get(title))
            if not name:
                continue
            line = label + "  ·  " + name
            more = "  /  ".join(text(obj.get(k)) for k in fields if obj.get(k))
            if more:
                line += "\n" + more
            if kind in ("competition", "club_notification"):
                public.append(line)
            else:
                leaders.append(line)
            if kind == "project" and obj.get("sole_leader"):
                line += "\n负责人  " + text(obj["sole_leader"])
            private.append(line)
    return {"成员": public, "部长": public + leaders, "社长": private}


TASK_FIELDS = ("name", "leader", "deadline", "collaborators", "deliverable",
               "acceptance_criteria", "dependencies", "risks")


def meeting_notes(text):
    """Explicit action lines only. No guessed dates or automatic writes."""
    if len(text) > 12000:
        raise ValueError("记录过长")
    tasks, decisions = [], []
    for line in re.split(r"[\n；;。]+", text):
        line = re.sub(r"^[\s•*一二三四五六七八九十0-9.、)-]+(?=\s*(?:待办|行动|决定|决议|跟进|TODO))", "", line.strip())
        if not line:
            continue
        if re.match(r"^(决定|决议|结论)", line):
            decisions.append(line)
            continue
        match = re.match(r"^(?:待办|行动项?|跟进|TODO)\s*[:：\s]\s*(.+)", line, re.I)
        if not match:
            continue
        body = match[1]
        row = {}
        who = re.search(r"(?:负责人\s*[:：]?\s*|@)([\w·-]{1,25})", body)
        date = re.search(r"(?:截止(?:日期)?\s*[:：]?\s*)?(\d{4})[-/.年](\d{1,2})[-/.月](\d{1,2})日?", body)
        if who:
            row["leader"] = who[1]
            body = body.replace(who[0], "")
        if date:
            from datetime import date as calendar_date
            try:
                row["deadline"] = calendar_date(*map(int, date.groups())).isoformat()
                body = body.replace(date[0], "")
            except ValueError:
                pass  # Preserve invalid dates in the text for a human to correct.
        row["name"] = body.strip(" ,，:：")
        if row["name"] and row not in tasks:
            tasks.append(row)
    lines = ["会议纪要 · 待复核", f"决议 {len(decisions)} 条 · 行动 {len(tasks)} 项"]
    lines.extend("• " + entry for entry in decisions)
    for row in tasks:
        lines.append("□ " + row["name"] + " · " + row.get("leader", "负责人待补") +
                     " · " + row.get("deadline", "日期待补"))
    return {"tasks": tasks, "decisions": decisions, "minutes": "\n".join(lines)}


def record_trend(data, snapshots):
    """Local aggregate only. Keep the latest observation per day, including offline days."""
    day = data["today"]
    values = data["counts"]
    current = [values["tasks"] - values.get("done", 0), values.get("overdue", 0),
               values.get("blocked", 0), values["risks"]]
    changed = snapshots.get(day) != current
    snapshots[day] = current
    for stamp in sorted(snapshots)[:-90]:
        del snapshots[stamp]
    dates = sorted(d for d in snapshots if d <= day)
    data["trend"] = [[d, *snapshots[d]] for d in dates]
    if len(dates) > 1:
        prior = dates[-2]
        data["report"] += f"\n较 {prior}，未完成 {current[0]-snapshots[prior][0]:+d}，逾期 {current[1]-snapshots[prior][1]:+d}。"
    data["saved"] = changed


def operations(storage, today, period):
    """Read-only president view. Count by deadlines, never infer completion dates."""
    from collections import Counter
    from datetime import date, timedelta
    from calendar import monthrange

    if period not in ("week", "month"):
        raise ValueError("请选择本周或本月")
    if period == "week":
        start = today - timedelta(days=today.weekday())
        end = start + timedelta(days=6)
    else:
        start = today.replace(day=1)
        end = today.replace(day=monthrange(today.year, today.month)[1])

    def records(kind):
        return [r for r in storage.get_all(kind) if r.get("status") != "已删除"]

    def text(value, default=""):
        return " ".join(str(value or "").split())[:100] or default

    def count_entries(value):
        return sum(1 for item in value if isinstance(item, dict) and any(
            text(v) for v in item.values())) if isinstance(value, list) else 0

    def deadline(value):
        try:
            return date.fromisoformat(text(value)[:10])
        except ValueError:
            return None

    projects = records("project")
    members = records("member")
    competitions = records("competition")
    tasks = [r for r in records("task") if r.get("task_status") != "已取消"]
    counts = Counter()
    groups = {}
    actions, health = [], []
    risks, events, outcomes, people = [], [], [], []
    stages = Counter(text(p.get("stage"), "未填阶段") for p in projects)
    for task in tasks:
        due = deadline(task.get("deadline"))
        state = text(task.get("task_status"), "状态待核")
        done = state == "已完成"
        blocked = state == "阻塞"
        late = bool(not done and due and due < today)
        pending = not done and bool((task.get("circle_assignment") or {}).get("pending"))
        name = text(task.get("name"), "未命名任务")
        leader = text(task.get("leader"), "负责人待定")
        counts["done"] += done
        counts["blocked"] += blocked
        counts["overdue"] += late
        counts["pending"] += pending
        counts["undated"] += not done and not due
        bucket = groups.setdefault(task.get("project_id"), Counter())
        bucket["total"] += 1
        bucket["done"] += done
        bucket["risk"] += blocked or late
        near = not done and due and 0 <= (due - today).days <= 3
        if not done:
            bucket["undated"] += not due
            bucket["near"] += bool(near and not blocked)
            reason = ("协调解除阻塞" if blocked else "核对逾期计划" if late else
                      "审核提交" if pending else "确认临期交付" if near else "补齐日期" if not due else "")
            if reason:
                actions.append((reason, name, leader, due.isoformat() if due else "", text(task.get("id")),
                                0 if blocked else 1 if late else 2 if pending else 3 if near else 4))
        if due and start <= due <= end:
            counts["due"] += 1
            counts["dueDone"] += done
            events.append((due.isoformat(), "任务", name, state+" · "+leader))
        if not done and (blocked or late or pending or not due):
            tags = [tag for condition, tag in ((blocked, "阻塞"), (late, "逾期"),
                    (pending, "待审核"), (not due, "日期待补")) if condition]
            risks.append((" · ".join(tags), name, leader, due.isoformat() if due else ""))
    risks.sort(key=lambda r: ("阻塞" not in r[0], "逾期" not in r[0], r[3] or "9999", r[1]))

    progress = []
    for project in projects:
        name = text(project.get("name"), "未命名项目")
        stage = text(project.get("stage"), "未填阶段")
        items = groups.get(project.get("id"), Counter()) if project.get("id") else Counter()
        progress.append((name, stage, items["done"], items["total"], items["risk"]))
        node = deadline(project.get("next_node_date"))
        if stage not in ("暂停", "终止归档"):
            flags = []
            if items["risk"]:
                flags.append((min(60, 30 * items["risk"]), f"阻塞或逾期 {items['risk']} 项"))
            if items["near"]:
                flags.append((10, "三天内有待交付任务"))
            if items["undated"]:
                flags.append((10, "缺少任务日期"))
            if node and node < today:
                flags.append((30, "项目节点已过，核对进度"))
            elif node and (node-today).days <= 3:
                flags.append((10, "项目节点临近"))
            score = max(0, 100-sum(v for v, _ in flags)) if items["total"] or node else -1
            detail = " · ".join(f"{s} −{v}" for v, s in flags)
            health.append((name, score, detail or ("请补充节点或任务" if score < 0 else "未触发预警"), stage))
        if node and start <= node <= end and stage != "终止归档":
            events.append((node.isoformat(), "项目", name, text(project.get("next_node"), "下一节点")))
    progress.sort(key=lambda p: (-p[4], p[0]))
    health.sort(key=lambda r: (r[1] < 0, r[1], r[0]))
    actions.sort(key=lambda r: (r[5], r[3] or "9999", r[1]))
    pending_points = Counter(log["member_id"] for log in storage.load_blob("point_logs", [])
                             if isinstance(log, dict) and log.get("status") == "pending" and log.get("member_id"))
    departments = Counter()
    for member in members:
        n = count_entries(member.get("delivery_records"))
        counts["deliveries"] += n
        department = text(member.get("department"), "未填部门")
        departments[department] += n
        people.append((text(member.get("name"), "未命名成员"), department, n, pending_points[member.get("id")]))
    people.sort(key=lambda p: (-p[2], p[0]))
    for item in competitions:
        name = text(item.get("official_name"), "未命名赛事")
        result = text(item.get("result"))
        awarded = count_entries(item.get("awards"))
        stated = text(item.get("award_count"))
        if result or awarded or stated:
            outcomes.append((name, result or "结果待核", stated or "未填", awarded))
        for key, label in (("internal_deadline", "内部截止"), ("school_deadline", "校内截止"),
                           ("official_deadline", "官方截止")):
            day = deadline(item.get(key))
            if day and start <= day <= end:
                events.append((day.isoformat(), "赛事", name, label))
                counts["competitionDates"] += 1
    events.sort()
    title = "周报" if period == "week" else "月报"
    summary = [f"运营{title}  {start} 至 {end}", f"截至 {today} · 按计划日期统计",
               f"本期到期任务 {counts['due']} 项，当前已完成 {counts['dueDone']} 项。",
               f"本期赛事截止节点 {counts['competitionDates']} 个，团队日程共 {len(events)} 项。",
               f"全库当前未完成 {len(tasks)-counts['done']} 项，其中阻塞 {counts['blocked']}、逾期 {counts['overdue']}、待审核 {counts['pending']}。各项可重叠。",
               f"已登记项目 {len(projects)} 个，成员 {len(members)} 人，累计交付记录 {counts['deliveries']} 条。",
               f"赛事 {len(competitions)} 场，填写结果或奖项信息 {len(outcomes)} 场。"]
    summary.append(f"积分日志待审 {sum(pending_points.values())} 条。请按原审批流程核对。")
    if departments:
        summary.append("各部门累计交付记录（按当前归属）")
        summary.extend(f"{department} · {n} 条" for department, n in departments.most_common())
    if health and 0 <= health[0][1] < 100:
        summary.append(f"优先复盘 · {health[0][0]} · {health[0][2]}")
    if actions:
        summary.append("下一步 · " + " · ".join(filter(None, actions[0][:4])))
    if risks:
        summary.append("优先跟进（全库，最多五项）")
        summary.extend(" · ".join(filter(None, row)) for row in risks[:5])
    return dict(today=today.isoformat(), start=start.isoformat(), end=end.isoformat(),
                counts=dict(counts, projects=len(projects), members=len(members), competitions=len(competitions),
                            tasks=len(tasks), risks=len(risks), outcomes=len(outcomes), events=len(events)),
                stages=stages.most_common(), projects=progress, members=people, results=outcomes,
                health=health, actions=actions, pointsPending=sum(pending_points.values()),
                risks=risks, events=events, report="\n".join(summary))


FLOW_SIGNALS = ("阻塞", "逾期", "待审核", "临期", "缺日期")


def flow_rule(options):
    days = options.get("days", 3)
    signals = options.get("signals", list(FLOW_SIGNALS))
    if type(days) is not int or not 0 <= days <= 30 or not isinstance(signals, list) or not signals:
        raise ValueError("请设置 0 至 30 天，至少选一项")
    if any(s not in FLOW_SIGNALS for s in signals):
        raise ValueError("无效的触发条件")
    return dict(days=days, signals=[s for s in FLOW_SIGNALS if s in signals])


def work_queue(storage, today, settings):
    from collections import Counter, defaultdict
    from datetime import date, timedelta
    rule = flow_rule(settings.get("rule", {}))
    projects = {p["id"]: p.get("name") for p in storage.get_all("project")
                if p.get("id") and p.get("status") != "已删除"}
    load = defaultdict(Counter)
    queue = []
    for row in storage.get_all("task"):
        if row.get("status") == "已删除" or row.get("task_status") in ("已完成", "已取消"):
            continue
        try:
            delta = (date.fromisoformat(str(row.get("deadline"))[:10]) - today).days
        except ValueError:
            delta = None
        flags = (row.get("task_status") == "阻塞", delta is not None and delta < 0,
                 (row.get("circle_assignment") or {}).get("pending"),
                 delta is not None and 0 <= delta <= rule["days"], delta is None)
        leader = str(row.get("leader") or "").strip() or "未指定"
        load[leader]["open"] += 1
        load[leader]["risk"] += bool(flags[0] or flags[1])
        tags = [s for s, hit in zip(FLOW_SIGNALS, flags) if hit and s in rule["signals"]]
        if not tags:
            continue
        project = row.get("project_id")
        name = str(row.get("name") or "未命名任务")[:100]
        queue.append(dict(tags=tags, name=name, leader=leader, id=row.get("id") or "",
                          deadline=str(row["deadline"])[:10] if delta is not None else "",
                          project=projects.get(project) or "", project_id=project if project in projects else ""))
    queue.sort(key=lambda r: (FLOW_SIGNALS.index(r["tags"][0]), r["deadline"] or "9999", r["name"]))
    loads = sorted([[k, v["open"], v["risk"]] for k, v in load.items()], key=lambda r: (-r[1], r[0]))
    votes = Counter(v.get("request_id") for v in storage.get_all("point_vote") if v.get("choice") == "agree")
    requests = [[r.get("kind") or "积分申请", r.get("status") or "待核对",
                 votes[r.get("id")], r.get("quorum", 0), str(r.get("created_at") or "")[:10]]
                for r in storage.get_all("point_request") if r.get("status") != "已删除"]
    requests.sort(key=lambda r: r[4], reverse=True)
    requests.sort(key=lambda r: r[1] != "pending")
    return dict(rule=rule, queue=queue, loads=loads, requests=requests,
                reviews=settings.get("reviews", [])[:30], tomorrow=str(today+timedelta(days=1)))


def assistant_turn(board, form, search):
    """Ephemeral conversation. Only carry filters and references, never trust prior text as evidence."""
    from datetime import date, timedelta
    today = date.fromisoformat(board["today"])
    question = str(form.get("question", "")).strip()[:180]
    prior = form.get("context") or {}
    result = dict(answer="", hits=[], context={}, items=[])
    if not question:
        raise ValueError("问题不能为空")
    draft = re.match(r"^(?:帮我)?(?:新建任务|创建任务|起草任务|添加待办|TODO)\s*[:：]?\s*(.+)$", question, re.I)
    if draft:
        body = draft[1]
        if re.search(r"[；;。]", body.rstrip("；;。")):
            result["answer"] = "请每次只起草一个任务。"
            return result
        if not re.search(r"\d{4}[-/.年]", body):
            for word, offset in (("今天", 0), ("明天", 1), ("后天", 2)):
                if word in body:
                    body = body.replace(word, str(today+timedelta(days=offset)), 1)
                    break
        parsed = meeting_notes("待办：" + body)["tasks"]
        if len(parsed) == 1:
            result.update(draft=parsed[0], answer="草稿尚未保存，请核对负责人、日期和验收要求。")
        else:
            result["answer"] = "请每次只起草一个任务，并写明任务名称。"
        return result

    reference = re.fullmatch(r"(?:查看|打开|展开)?第([1-8一二三四五六七八])(?:条|项|个)(?:的)?(负责人|谁负责|截止日期|什么时候截止|来源|详情|原文)?[？?]?", question)
    if reference:
        number = reference[1]
        index = int(number)-1 if number.isdigit() else "一二三四五六七八".index(number)
        result["answer"] = "该条目已变化或不在上次结果中，请重新查询。"
        refs = prior.get("refs", [])[:8]
        if index >= len(refs):
            return result
        key = refs[index]
        if prior.get("kind") == "待办":
            ids = board["recordIds"]["待办"]
            if key in ids:
                row = board["待办"][ids.index(key)]
                result.update(context=prior, items=[dict(id=key, title=row[0])],
                              answer=f"任务 · {row[0]}\n负责人 · {row[2] or '待补'}\n截止 · {row[1] or '待补'}\n状态 · {row[3]}")
        elif prior.get("kind") == "知识":
            for hit in search(str(prior.get("topic", ""))[:150]):
                if hit["id"] == key:
                    result.update(context=prior, hits=[citation(hit, 2400)], answer="已重新核对当前可见原文。")
                    break
        return result

    follow = question.startswith(("其中", "只看", "那", "再看", "换成")) or question.endswith(("呢", "呢？"))
    task = any(w in question for w in ("任务", "待办", "阻塞", "逾期", "超期"))
    knowledge = question.startswith(("查资料", "查知识", "知识库"))
    if not knowledge and (task or (follow and prior.get("kind") == "待办" and not re.search("比赛|赛事|项目|成员", question))):
        filters = dict(prior.get("filters", {})) if follow and prior.get("kind") == "待办" else {}
        q = question.replace("超期", "逾期").replace("卡住", "阻塞")
        for key, choices in (("window", ("逾期", "今天", "明天", "本周", "下周", "近七天")),
                             ("state", ("未完成", "已完成", "阻塞", "待验收", "进行中", "待开始"))):
            selected = next((v for v in choices if v in q), "")
            if selected:
                filters[key] = selected
        if "不限日期" in q:
            filters.pop("window", None)
        if "只看未完成" in q:
            filters["state"] = "未完成"
        leader = re.search(r"@([\w·-]{1,25})", q)
        if leader:
            filters["leader"] = leader[1]
        elif "不限负责人" in q:
            filters.pop("leader", None)
        else:
            named = [r[2] for r in board["待办"] if len(r[2]) >= 2 and r[2] in q]
            if named:
                filters["leader"] = max(named, key=len)
        title = re.search(r"[「“](.+?)[」”]", q)
        if title:
            filters["title"] = title[1]
        if "不限名称" in q:
            filters.pop("title", None)
        monday = -today.weekday()
        windows = {"今天": (0, 0), "明天": (1, 1), "本周": (monday, monday+6),
                   "下周": (monday+7, monday+13), "近七天": (0, 6), "逾期": (-9999999, -1)}
        period, state = filters.get("window"), filters.get("state")
        rows = []
        for key, row in zip(board["recordIds"]["待办"], board["待办"]):
            if row[3] == "已取消" or (filters.get("leader") and filters["leader"] != row[2]):
                continue
            if filters.get("title") and filters["title"] not in row[0]:
                continue
            if state and state != "未完成" and state != row[3]:
                continue
            if row[3] == "已完成" and (state != "已完成" or period == "逾期"):
                continue
            if period in windows:
                try:
                    days = (date.fromisoformat(row[1][:10])-today).days
                except ValueError:
                    continue
                lo, hi = windows[period]
                if not lo <= days <= hi:
                    continue
            rows.append((key, row))
        context = dict(kind="待办", filters=filters, refs=[k for k, _ in rows[:8]])
        scope = " · ".join(filter(None, [period, state or "未完成", filters.get("leader"), filters.get("title")]))
        result.update(context=context, answer=f"待办 · {scope} · 共 {len(rows)} 项，最多列出 8 项",
                      items=[dict(id=k, title=" / ".join(x for x in r[:4] if x)) for k, r in rows[:8]])
        return result

    topic = re.sub(r"^(查资料|查知识|知识库)[ ：:]*", "", question)
    if follow and not knowledge and prior.get("kind") == "知识":
        topic = (str(prior.get("base", "")) + " " + topic)[-100:]
    topic = topic[:100]
    expanded = topic
    for group in (("竞赛", "比赛", "赛事"), ("报名", "申报"), ("复盘", "总结"), ("入社", "招新")):
        if any(word in topic for word in group):
            expanded += " " + " ".join(group)
    hits = search(expanded)[:8] if topic else []
    result.update(hits=[citation(h, 500) for h in hits],
                  context=dict(kind="知识", topic=expanded, base=topic, refs=[h["id"] for h in hits]),
                  answer="" if knowledge else local_answer(board, question))
    if not result["answer"]:
        result["answer"] = "找到相关资料，请核对原文。" if hits else "没有匹配的可见记录，请尝试其他关键词。"
    if form.get("rank") and not knowledge:
        result["similar"] = ranked_rows(board, question)
    return result


def citation(hit, limit):
    asset = hit["asset"]
    return dict(title=asset.get("title"), source=asset.get("source_type") or "知识库",
                version=asset.get("version", 1), paragraph=(hit.get("locator") or {}).get("paragraph", "未知"),
                text=hit["content"][:limit], truncated=len(hit["content"]) > limit)


def desk(token, op, arg=""):
    user = server.auth_manager.verify_token(token)
    if not user or user.role != "社长":
        raise ValueError("请使用社长账号登录")
    from datetime import date
    if op == "assistant":
        board = json.loads(desk(token, "board"))
        data = assistant_turn(board, json.loads(arg), lambda q: server.knowledge_service.search(q, 8, user=user))
    elif op in ("workflow", "saveRule"):
        if op == "saveRule":
            execution["rule"] = flow_rule(json.loads(arg))
        data = work_queue(server.storage, date.today(), execution)
        data["saved"] = op == "saveRule"
    elif op == "operations":
        data = operations(server.storage, date.today(), arg)
        record_trend(data, daily_counts)
        data["conflicts"] = sum(item is not None for item in pending_reviews)
    elif op == "notes":
        data = meeting_notes(arg)
    elif op == "project":
        data = project_space(arg)
    elif op in ("create", "saveTask", "saveProject", "readProject", "readTask"):
        data = edit_record(token, op, json.loads(arg))
    elif op == "brief":
        data = daily_brief(json.loads(desk(token, "board")))
    elif op in ("search", "rank"):
        hits = server.knowledge_service.search(arg.strip()[:100], 8, user=user) if arg.strip() else []
        data = {"hits": [dict(title=x["asset"]["title"], text=x["content"][:650],
                              source=x["asset"].get("source_type", ""), version=x["asset"].get("version", 1))
                         for x in hits]}
        board = json.loads(desk(token, "board"))
        data["answer"] = local_answer(board, arg[:100])
        if op == "rank":
            data["similar"] = ranked_rows(board, arg)
    elif op == "board":
        data = {"today": date.today().isoformat(), "checks": [], "projects": []}
        data["recordIds"] = {}
        checks = server.storage.load_blob("phone_source_checks", {})
        for label, kind, fields in (
                ("项目", "project", ("name", "stage", "sole_leader", "level")),
                ("赛事", "competition", ("official_name", "official_deadline", "level", "status")),
                ("成员", "member", ("name", "department", "position", "status")),
                ("待办", "task", ("name", "deadline", "leader", "task_status"))):
            rows = []
            for x in server.storage.get_all(kind):
                if x.get("status") == "已删除" or not x.get(fields[0]):
                    continue
                row = [" ".join(str(x.get(k) or "").split())[:140] for k in fields]
                if label == "项目":
                    data["projects"].append(dict(id=x["id"], name=row[0], leader=row[2]))
                if label == "赛事":
                    check = checks.get(x.get("id"), {})
                    if check.get("changed") and check.get("url") == x.get("official_source"):
                        data["checks"].append(row[0]+" · "+check.get("summary", "")[:200])
                if label in ("赛事", "待办"):
                    try:
                        diff = (date.fromisoformat(row[1][:10]) - date.today()).days
                        row.append("今天截止" if not diff else f"剩 {diff} 天" if diff > 0 else f"已过 {abs(diff)} 天")
                    except ValueError:
                        row.append("日期待核对")
                rows.append((row,x["id"]))
            rows.sort(key=lambda pair: (pair[0][1] or "\uffff", pair[0][0]))
            data[label] = [r for r, _ in rows]
            if kind in ("task", "project"):
                data["recordIds"][label] = [key for _,key in rows]
    else:
        raise ValueError("未知操作")
    return json.dumps(data, ensure_ascii=False)


def circle_jobs(token, group, device, encoded):
    """Device identity is supplied by the authenticated transport, never by the remote JSON."""
    user = server.auth_manager.verify_token(token)
    if not user or user.role != "社长" or not re.fullmatch("[0-9a-f]{16}", group):
        raise ValueError("当前管理会话不可用")
    if device and not re.fullmatch("[0-9a-f]{32}", device):
        raise ValueError("设备无效")
    req = json.loads(encoded)
    action = req.get("action", "list")
    assignments = []
    changed = False
    for task in server.storage.get_all("task"):
        if task.get("status") == "已删除" or task.get("task_status") in ("已完成", "已取消"):
            continue
        info = task.get("circle_assignment") or {}
        if info.get("group") != group:
            info = {}
        if device and info.get("device") != device:
            continue
        key = hashlib.sha256((group + "/" + task["id"]).encode()).hexdigest()[:32]
        revision = hashlib.sha256(json.dumps(task, ensure_ascii=False, sort_keys=True).encode()).hexdigest()
        state = task.get("task_status") or "待开始"
        if action != "list" and req.get("key") == key:
            if req.get("revision") != revision:
                return json.dumps({"error": "任务已变化，请重新打开任务再操作"})
            updates = {"id": task["id"]}
            if action == "assign" and not device and re.fullmatch("[0-9a-f]{32}", req.get("target", "")):
                info = dict(group=group, device=req["target"])
            elif action == "withdraw" and not device:
                info = {}
            elif action == "report" and device and req.get("progress") in ("进行中", "阻塞", "待验收"):
                note = req.get("note", "")
                if not isinstance(note, str) or not 1 <= len(note.strip()) <= 180:
                    return json.dumps({"error": "请填写 1 至 180 字的反馈"})
                info = dict(info, progress=req["progress"], note=note.strip(), pending=True)
            elif action == "review" and not device and info.get("pending"):
                decision = req.get("decision")
                if decision not in ("采纳", "需返工", "已完成") or (
                        decision == "已完成" and info.get("progress") != "待验收"):
                    raise ValueError("无效验收")
                updates["task_status"] = info["progress"] if decision == "采纳" else decision
                info = dict(info, pending=False)
            else:
                raise ValueError("无效操作")
            updates["circle_assignment"] = info
            payload = base64.b64encode(json.dumps(updates).encode()).decode()
            answer = json.loads(request("POST", "/api/task/update", "Bearer " + token, "application/json", payload))
            if not json.loads(base64.b64decode(answer["body"])).get("success"):
                return json.dumps({"error": "更新未成功，请检查原任务与权限"})
            changed = True
            break
        assignments.append(dict(key=key, revision=revision, title=str(task.get("name", ""))[:100],
                                due=str(task.get("deadline", ""))[:20], state=state,
                                target=info.get("device", "")[:6], note=info.get("note", ""),
                                progress=info.get("progress", ""), pending=bool(info.get("pending"))))
    if changed:
        return json.dumps({"saved": True})
    if action != "list":
        return json.dumps({"error": "任务已结束或没有权限"})
    assignments.sort(key=lambda r: (not r["pending"], r["due"] or "9999"))
    page = max(0, min(10000, int(req.get("page", 0))))
    from datetime import date, timedelta
    urgent = 0
    for item in assignments:
        try:
            if date.fromisoformat(item["due"][:10]) <= date.today() + timedelta(days=3):
                urgent += 1
        except ValueError:
            pass
    stamp = hashlib.sha256("".join(sorted(x["revision"] for x in assignments)).encode()).hexdigest()
    return json.dumps({"jobs": assignments[page*30:page*30+30], "total": len(assignments), "page": page,
                       "urgent": urgent, "stamp": stamp},
                      ensure_ascii=False)


def local_answer(board, question):
    """Rank approved local rows, limiting answers to facts present in the current snapshot."""
    from datetime import date
    today = date.fromisoformat(board["today"])
    q = question.lower().strip()
    if not q:
        return ""
    kinds = [k for k, terms in {"赛事": ("比赛", "赛事", "竞赛", "报名"),
                                "待办": ("任务", "待办", "工作", "验收", "阻塞"),
                                "成员": ("成员", "部门", "同学", "部长"),
                                "项目": ("项目", "进展")}.items() if any(t in q for t in terms)]
    window = next((n for word, n in (("今天", 0), ("明天", 1), ("近期", 7), ("最近", 7),
                                      ("本周", 6-today.weekday()), ("七天", 7), ("7天", 7)) if word in q), None)
    late = "逾期" in q or "过期" in q
    if not kinds and (late or window is not None or "截止" in q):
        kinds = ["待办", "赛事"]
    all_rows = [(k, r) for k in kinds or ("项目", "成员", "待办", "赛事") for r in board[k]]
    names = {str(v).lower() for _, r in all_rows for v in (r[0], r[2]) if len(v) >= 2 and v.lower() in q}
    if not names and not kinds:
        return ""
    matches = []
    for kind, r in all_rows:
        if names and not any(n in " ".join(r).lower() for n in names):
            continue
        if any(t in q and t not in r[3] for t in ("阻塞", "待验收", "已完成")):
            continue
        if kind in ("待办", "赛事"):
            if r[3] in ("已取消", "已完成", "已结束", "已归档") and r[3] not in q:
                continue
            if late or window is not None:
                try:
                    delta = (date.fromisoformat(r[1][:10])-today).days
                except ValueError:
                    continue
                if late and delta >= 0:
                    continue
                if window is not None and not late and not (int("明天" in q) <= delta <= window):
                    continue
        matches.append(kind+" · "+" / ".join(x for x in r if x))
    return ("本机记录匹配 %d 条\n" % len(matches)) + "\n".join(matches[:8])


def ranked_rows(board, query):
    """Local TF-IDF over the same allowlisted text displayed on the authenticated board."""
    from collections import Counter
    import math

    def terms(text):
        for word in re.findall(r"[a-z0-9]+|[\u4e00-\u9fff]+", text.lower()):
            if word.isascii() or len(word) == 1:
                yield word
            else:
                for i in range(len(word)-1):
                    yield word[i:i+2]

    lines, docs, df = [], [], Counter()
    for kind in ("项目", "赛事", "成员", "待办"):
        for row in board[kind]:
            line = kind + " · " + " / ".join(v for v in row[:4] if v)
            doc = Counter(terms(line))
            df.update(doc.keys())
            lines.append(line)
            docs.append(doc)
    weight = {k: 1 + math.log((1+len(lines))/(1+f)) for k, f in df.items()}

    def vector(counts):
        raw = {k: (1+math.log(n))*weight[k] for k,n in counts.items() if k in weight}
        norm = math.sqrt(sum(v*v for v in raw.values())) or 1
        return {k:v/norm for k,v in raw.items()}

    q = vector(Counter(terms(query[:100])))
    matches = []
    for line, doc in zip(lines, docs):
        if not q.keys() & doc.keys():
            continue
        v = vector(doc)
        score = sum(w*v.get(k, 0) for k,w in q.items())
        if score >= .12:
            matches.append((score,line))
    return [s for _,s in sorted(matches,reverse=True)[:5]]


def project_space(pid):
    project = server.storage.get("project", pid)
    if not project or project.get("status") == "已删除":
        raise ValueError("项目不可用")
    tasks = []
    for t in server.storage.get_all("task"):
        if t.get("project_id") != pid or t.get("status") == "已删除":
            continue
        item = {k: str(t.get(k) or "")[:160] for k in
                ("name", "leader", "deadline", "task_status", "last_updated")}
        item["feedback"] = str((t.get("circle_assignment") or {}).get("note") or "")[:180]
        tasks.append(item)
    tasks.sort(key=lambda t: t["last_updated"], reverse=True)
    return dict(title=project.get("name"), goal=str(project.get("goal") or "")[:400],
                leader=project.get("sole_leader") or "待定", stage=project.get("stage") or "待定",
                tasks=tasks, done=sum(t["task_status"] == "已完成" for t in tasks),
                active=sum(t["task_status"] != "已取消" for t in tasks))


PROJECT_FIELDS = ("name", "sole_leader", "goal", "deliverables", "risks", "stage")


def record_revision(record):
    return hashlib.sha256(json.dumps(record, sort_keys=True, ensure_ascii=False).encode()).hexdigest()


def edit_record(token, op, form):
    from datetime import date
    from core.models import ProjectStage
    kind = "project" if op.endswith("Project") else "task"
    fields = PROJECT_FIELDS if kind == "project" else TASK_FIELDS + ("project_id",)
    ident = form.get("id") or ""
    reading = op.startswith("read")
    current = server.storage.get(kind, ident) if ident else None
    if (reading or ident) and (not current or current.get("status") == "已删除"):
        return {"error": "记录已不可用，请刷新"}
    if current:
        revision = record_revision(current)
        if reading:
            record = {k: current.get(k) or "" for k in fields}
            if isinstance(record.get("collaborators"), list):
                record["collaborators"] = "，".join(record["collaborators"])
            return dict(record, id=ident, revision=revision)
        if revision != form.get("revision"):
            return {"error": "记录已变化，未覆盖新内容。请关闭表单并重新打开"}
    elif form.get("revision") or reading:
        return {"error": "编辑标识无效"}
    payload = {k: str(form.get(k) or "").strip() for k in fields}
    if any(len(v) > 4000 for v in payload.values()):
        return {"error": "单项内容超过 4000 字，请缩短后重试"}
    if not payload["name"]:
        return {"error": "名称不能为空"}
    if kind == "project":
        payload["stage"] = payload["stage"] or ProjectStage.IDEA.value
        if payload["stage"] not in {x.value for x in ProjectStage} and payload["stage"] != (current or {}).get("stage"):
            return {"error": "请选择有效项目阶段"}
    else:
        if not all(payload[k] for k in TASK_FIELDS):
            return {"error": "请补全任务字段"}
        try:
            if date.fromisoformat(payload["deadline"]).isoformat() != payload["deadline"]:
                raise ValueError()
        except ValueError:
            return {"error": "请填写有效日期 YYYY-MM-DD"}
        if payload["project_id"]:
            project = server.storage.get("project", payload["project_id"])
            if not project or project.get("status") == "已删除":
                return {"error": "项目不可用，请重新选择"}
        payload["collaborators"] = [v.strip() for v in payload["collaborators"].replace("，", ",").split(",") if v.strip()]
        if not payload["collaborators"]:
            return {"error": "请填写协作人"}
        if current and (current.get("circle_assignment") or {}).get("device") and any(
                payload[k] != (current.get(k) or "") for k in ("leader", "project_id")):
            return {"error": "任务已分派。更换负责人或项目之前请在固定群撤回分派"}
    if current:
        payload["id"] = ident
    path = "/api/" + kind + ("/update" if current else "/create")
    body = base64.b64encode(json.dumps(payload).encode()).decode()
    response = json.loads(request("POST", path, "Bearer "+token, "application/json", body))
    result = json.loads(base64.b64decode(response["body"]))
    if not result.get("success"):
        return {"error": result.get("message") or "保存失败，请核对权限和内容"}
    return {"saved": True, "id": ident or result.get(kind, {}).get("id", "")}


def daily_brief(board):
    from datetime import date
    today = date.fromisoformat(board["today"])
    groups = {key: [] for key in ("需要解阻", "已逾期", "今天截止", "未来七天", "日期待补")}
    for kind in ("待办", "赛事"):
        for row in board[kind]:
            if row[3] in ("已完成", "已取消", "已归档", "已结束"):
                continue
            try:
                left = (date.fromisoformat(row[1][:10])-today).days
            except ValueError:
                left = None
            if row[3] == "阻塞":
                label = "需要解阻"
            elif left is None:
                label = "日期待补"
            elif left < 0:
                if kind == "赛事":
                    continue
                label = "已逾期"
            elif left <= 7:
                label = "今天截止" if left == 0 else "未来七天"
            else:
                continue
            groups[label].append((row[1], kind+" · "+row[0]+"  "+row[1]+"  "+row[2]))
    return {"today":board["today"], "sections":[
        {"title":name,"count":len(rows),"lines":[text for _,text in sorted(rows)[:12]]}
        for name,rows in groups.items() if rows]}


# Device-only session receipt. Never added to export_data or sent to the relay.
def remember44(token):
    auth = server.auth_manager
    user = auth.verify_token(token)
    if not user:
        return ""
    return json.dumps([host, user.username, transfer.digest([user.password_hash, user.role]),
                       auth.sessions[token]["expire_at"]])


def resume44(receipt):
    try:
        owner, name, binding, expiry = json.loads(receipt)
        auth = server.auth_manager
        user = auth.users[name]
        if (owner != host or not time.time() < expiry <= time.time()+auth.session_timeout
                or binding != transfer.digest([user.password_hash, user.role])):
            return ""
        token = secrets.token_hex(32)
        auth.sessions[token] = dict(username=name, expire_at=expiry)
        return json.dumps(dict(token=token, user=auth.get_user_by_token(token)))
    except Exception:
        return ""


def cloud44(token, op, profile, payload="", sink=None):
    """Run only on the serialized vault worker. Transport never holds the database lock."""
    import hmac
    global history
    user = server.auth_manager.verify_token(token)
    if not user or user.role != "社长":
        raise PermissionError("请使用社长账号")
    key = hmac.digest(wire_key, b"winner-delta-44", "sha256")
    space = hmac.digest(key, b"records", "sha256").hex()
    previous = execution.get("delta44", {})
    state = json.loads(json.dumps(previous)) if previous.get("profile")==profile else {}
    state.update(profile=profile)
    seq = state.get("seq", 0)
    seen = state.setdefault("seen", {})
    pending = state.setdefault("pending", {})
    audit = state.setdefault("audit", [])
    data = {k:v for k,v in wire.rows(db).items() if not k.startswith("forum/")}
    index = wire.versions(data, history)

    def log(action, name, version):
        audit.insert(0, time.strftime("%m-%d %H:%M")+" · "+user.username+" · "+action+" · "+name+" · v"+str(version))
        del audit[50:]

    def result(**kw):
        return json.dumps(dict(path="delta/"+space+"/"+str(seq), seq=seq, count=len(pending), **kw))

    if op=="state":
        return result()
    if op=="review":
        items=[]
        for name,(row,remote,source) in pending.items():
            if name in data:
                items.append([name, wire.compare(name,data[name],row), index[name][1], remote[1], source])
        return result(items=items, audit=audit)
    if op=="push":
        changed = sorted(k for k in index if k not in pending and seen.get(k)!=index[k][1])
        if not changed:
            return result()
        chunk = {}
        size = 0
        for k in changed[:100]:
            item = [data[k],index[k]]
            size += len(transfer.encode(item))+len(k.encode())+16
            if size>3000000:
                if not chunk:
                    raise ValueError("单条记录过大")
                break
            chunk[k] = item
        iv = os.urandom(12)
        plain = transfer.encode([seq+1,transfer.digest(policy),chunk])
        body = b"W44:"+iv+wire.crypt(key,iv,plain,True)
        return result(packet=base64.b64encode(body).decode())
    old_history = history
    db.execute("BEGIN IMMEDIATE")
    try:
        if op=="merge":
            body = base64.b64decode(payload,validate=True)
            if not body.startswith(b"W44:"):
                raise ValueError("无效格式")
            rev, rights, chunk = json.loads(wire.crypt(key,body[4:16],body[16:],False))
            if rev!=seq+1 or rights!=transfer.digest(policy) or not 1<=len(chunk)<=100:
                raise ValueError("版本或权限不一致")
            for name,(row,remote) in chunk.items():
                if name.split("/")[0] not in wire.TYPES or transfer.digest(row)!=remote[0]:
                    raise ValueError("无效记录")
                local = index.get(name)
                if not local and name in seen:
                    raise ValueError("本机记录已删除，请手动核对")
                seen[name] = remote[1]
                if not local or (local[0]!=remote[0] and local[1] in remote[2:]):
                    wire.apply_rows(db,{name:row},[name],{name:remote})
                    index[name] = remote
                    pending.pop(name,None)
                elif local[0]==remote[0] or remote[1] in local[2:]:
                    if local[0]==remote[0]:
                        seen[name]=local[1]
                    pending.pop(name,None)
                else:
                    pending[name]=[row,remote,rev]
                    log("待核对",name,rev)
            seq=state["seq"]=rev
            history={**history,**index}
        elif op=="choose":
            name, local_id, remote_id, accept = json.loads(payload)
            row,remote,source=pending[name]
            if index[name][1]!=local_id or remote[1]!=remote_id or type(accept)!=bool:
                raise ValueError("内容已变化")
            history=wire.resolve(db,{**history,**index},[name,index[name],row,remote],accept)
            del pending[name]
            log("采用云端" if accept else "保留本机",name,source)
        else:
            raise ValueError("未知操作")
        execution["delta44"]=state
        sink.store(export_data())
        db.commit()
        return result()
    except Exception:
        db.rollback()
        history=old_history
        execution["delta44"]=previous
        raise
