"""Role-scoped, read-only projection of existing work; no second workflow ledger."""
from contextlib import closing
from datetime import datetime, timedelta, timezone
import json


KINDS = {'points': '积分表决', 'orders': '奖励订单', 'knowledge': '知识审核', 'feedback': '纠错反馈', 'resources':'资源审核', 'resource_feedback':'资源反馈'}
MANAGERS = ('部长', '副社长', '社长')
TZ = timezone(timedelta(hours=8))


class TodoError(ValueError):
    pass


def instant(value):
    if not value:
        return None
    try:
        result = datetime.fromisoformat(value)
        return result if result.tzinfo else result.replace(tzinfo=TZ)
    except (TypeError, ValueError):
        return None


class TodoCenter:
    def __init__(self, storage, knowledge, resources=None):
        self.storage, self.knowledge, self.resources = storage, knowledge, resources

    def list(self, user, query=None):
        if not user:
            raise TodoError('请先登录')
        query = query or {}
        kind, scope = query.get('kind', ['all'])[0], query.get('scope', ['all'])[0]
        if kind not in ('all', *KINDS) or scope not in ('all', 'action', 'waiting'):
            raise TodoError('待办类型或范围无效')
        try:
            page, size = int(query.get('page', ['1'])[0]), int(query.get('size', ['20'])[0])
        except (TypeError, ValueError):
            raise TodoError('页码与每页条数须为整数') from None
        if not 1 <= page <= 100000 or not 1 <= size <= 100:
            raise TodoError('页码须为1至100000，每页条数须为1至100')
        clock, items = datetime.now(timezone.utc), []
        # One read snapshot; opening reminders must not expire orders, release
        # inventory, cast votes or create any acknowledgement records.
        with self.storage._lock, closing(self.storage._connect()) as conn:
            conn.execute('BEGIN')
            rows = {}
            for object_type, payload in conn.execute(
                "SELECT object_type,payload FROM records WHERE object_type IN "
                "('point_request','mall_order','knowledge_asset','knowledge_feedback','learning_resource','resource_feedback')"
            ):
                rows.setdefault(object_type, []).append(json.loads(payload))

            def add(kind, row, title, label, action, responsibility, source, tab, deadline=False):
                due_raw = row.get('expires_at', '') if deadline else ''
                due = instant(due_raw)
                blocked = deadline and (due is None or due <= clock)
                items.append(dict(
                    id=kind + ':' + row['id'], kind=kind, category=KINDS[kind],
                    record_id=row['id'], title=title, status=row.get('status', ''),
                    label='期限异常，请到原流程核验' if deadline and due is None else
                          '已到期，请到原流程核验' if blocked else label,
                    scope='action' if action and not blocked else 'waiting',
                    responsibility=responsibility, source=source, tab=tab,
                    destination='learning' if kind in ('resources','resource_feedback') else 'governance',
                    created_at=row.get('created_at', ''), due_at=due_raw,
                    blocked=blocked, due_soon=bool(due and clock < due <= clock + timedelta(hours=24)),
                ))

            for row in rows.get('point_request', []):
                if row.get('status') != 'pending':
                    continue
                vote = user.role == '社长' and user.username in row.get('electorate', []) and not any(
                    v.get('username') == user.username for v in row.get('votes', []))
                # Unlike an organisation-wide dashboard, this is personal work:
                # presidents see fixed-electorate work and their own applications.
                own = user.username in (row.get('member_id'), row.get('applicant'))
                if not (vote or own):
                    continue
                add('points', row, f"{row.get('member_id', '')} · {row.get('amount', 0)} 积分",
                    '待我表决' if vote else '等待社长表决', vote, '固定名单中尚未投票的社长',
                    row.get('source', ''), 'points', True)

            for row in rows.get('mall_order', []):
                if row.get('governance_version') != 'V2.2' or row.get('status') not in ('待审批', '已批准', '待确认'):
                    continue
                own = row.get('member_id') == user.username
                process = user.role in MANAGERS and not own and (
                    user.role != '部长' or row.get('department') == user.department)
                confirm = own and row['status'] == '待确认'
                action = confirm or process and row['status'] in ('待审批', '已批准')
                if not (own or action):
                    continue
                label = '待我确认收货' if confirm else '待核实资格' if action and row['status'] == '待审批' else '待记录发放凭证' if action else '等待负责人处理'
                add('orders', row, row.get('product_name', '奖励订单'), label, action,
                    '兑换成员本人' if row['status'] == '待确认' else '同部门部长或社长、副社长（本人回避）',
                    '订单 ' + row['id'], 'mall', row['status'] in ('待审批', '已批准'))

            assets = {r['id']: r for r in rows.get('knowledge_asset', [])}
            for asset in assets.values():
                if asset.get('status') != '待审核' or not self.knowledge.can_read(asset, user, review=True):
                    continue
                review = user.role in MANAGERS and (user.role != '部长' or bool(user.department) and
                    (asset.get('metadata') or {}).get('department') == user.department)
                own = asset.get('owner') == user.username
                if not (review or own):
                    continue
                add('knowledge', asset, asset.get('title', '知识候选'), '待审核发布' if review else '等待负责人审核',
                    review, '有资料权限的本部门部长或社长、副社长', asset.get('source_url') or asset.get('source_type', ''), 'knowledge')

            for row in rows.get('knowledge_feedback', []):
                asset = assets.get(row.get('asset_id'))
                if row.get('status') != '待处理' or not asset or not self.knowledge.can_read(asset, user, review=True):
                    continue
                process = user.role in MANAGERS
                if not (process or row.get('owner') == user.username):
                    continue
                add('feedback', row, asset.get('title', '资料反馈'), '待复核反馈' if process else '等待复核结论',
                    process, '具有该资料访问权限的管理层', '知识反馈 ' + row['id'], 'knowledge')

            if self.resources:
                assets={r['id']:r for r in rows.get('learning_resource',[])}
                for asset in assets.values():
                    if asset.get('status')!='pending' or not self.resources.can_view(asset,user): continue
                    process=self.resources.can_review(asset,user)
                    if process or asset['owner']==user.username:
                        add('resources',asset,asset['title'],'待核验资源' if process else '等待资源审核',process,
                            '对应部门管理层或社长/副社长（投稿人回避）',asset['source'],'resources')
                for row in rows.get('resource_feedback',[]):
                    asset=assets.get(row.get('asset_id'))
                    if row.get('status')!='pending' or not asset or not self.resources.can_view(asset,user): continue
                    process=self.resources.can_review(asset,user)
                    if process or row['owner']==user.username:
                        add('resource_feedback',row,asset['title'],'待复核资源反馈' if process else '等待资源反馈复核',process,
                            '有范围权限的资源审核人','资源反馈 '+row['id'],'resources')

        # Summaries are calculated only after permission filtering and before
        # view filters/pagination; counts cannot reveal inaccessible records.
        summary = dict(total=len(items), action=sum(r['scope'] == 'action' for r in items),
                       waiting=sum(r['scope'] == 'waiting' for r in items),
                       due_soon=sum(r['due_soon'] for r in items), blocked=sum(r['blocked'] for r in items),
                       kinds={k: sum(r['kind'] == k for r in items) for k in KINDS})
        selected = [r for r in items if (kind == 'all' or r['kind'] == kind) and (scope == 'all' or r['scope'] == scope)]
        selected.sort(key=lambda r: (r['scope'] != 'action', not r['due_soon'],
                                    instant(r['due_at']) or datetime.max.replace(tzinfo=timezone.utc),
                                    str(r['created_at']), r['id']))
        return dict(items=selected[(page-1)*size:page*size], total=len(selected), page=page, size=size,
                    summary=summary, viewer=dict(username=user.username, role=user.role, department=user.department),
                    generated_at=clock.astimezone(TZ).isoformat(timespec='seconds'))
