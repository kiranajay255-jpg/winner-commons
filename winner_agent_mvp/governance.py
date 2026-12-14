"""V2.2 governance: SQLite transactions are the source of truth, not UI state."""
import hashlib
import json
import math
import re
import uuid
import threading
from contextlib import contextmanager, closing
from datetime import datetime, timedelta, timezone


def now():
    return datetime.now(timezone(timedelta(hours=8))).isoformat(timespec='seconds')


class GovernanceError(ValueError):
    def __init__(self, message, status=400):
        super().__init__(message)
        self.status = status


def require(condition, message, status=400):
    if not condition:
        raise GovernanceError(message, status)


def text(data, key, maximum=2000, required=True):
    value = data.get(key, '')
    require(isinstance(value, str) and len(value) <= maximum, f'{key} 格式或长度不正确')
    value = value.strip()
    require(value or not required, f'请填写 {key}')
    return value


def integer(value, label, low=0, high=1000000):
    require(not isinstance(value, bool) and isinstance(value, int) and low <= value <= high, f'{label} 必须为 {low} 至 {high} 的整数')
    return value


class Governance:
    def __init__(self, storage, auth):
        self.storage, self.auth = storage, auth
        self._transaction_state = threading.local()
        self._maintenance_active = False

    @contextmanager
    def transaction(self):
        existing=getattr(self._transaction_state,'connection',None)
        if existing is not None:
            yield existing
            return
        with self.storage._lock, closing(self.storage._connect()) as conn:
            conn.execute('BEGIN IMMEDIATE')
            self._transaction_state.connection=conn
            try:
                yield conn
                conn.commit()
            except BaseException:
                conn.rollback()
                raise
            finally:
                self._transaction_state.connection=None

    def rows(self, conn, kind):
        return [json.loads(r[0]) for r in conn.execute('SELECT payload FROM records WHERE object_type=?', (kind,))]

    def get(self, conn, kind, id):
        row = conn.execute('SELECT payload FROM records WHERE object_type=? AND id=?', (kind, id)).fetchone()
        return json.loads(row[0]) if row else None

    def put(self, conn, kind, row):
        row['last_updated'] = now()
        conn.execute('INSERT OR REPLACE INTO records VALUES(?,?,?,?,?)', (kind, row['id'], json.dumps(row, ensure_ascii=False), now(), row.get('status', '')))
        return row

    def blob(self, conn, key, default):
        row = conn.execute('SELECT payload FROM blobs WHERE name=?', (key,)).fetchone()
        return json.loads(row[0]) if row else default

    def set_blob(self, conn, key, value):
        conn.execute('INSERT OR REPLACE INTO blobs VALUES(?,?,?)', (key, json.dumps(value, ensure_ascii=False), now()))

    def manager(self, user, president=False):
        require(user.role == '社长' if president else user.role in ('部长', '副社长', '社长'), '无权执行此操作', 403)

    def audit(self, conn, action, user, object_id):
        self.put(conn, 'governance_audit', {'id': uuid.uuid4().hex, 'action': action, 'operator': user.username, 'object_id': object_id, 'created_at': now()})

    def product_change(self, conn, action, user, before, after, reason):
        # Freeze snapshots inside the same business/receipt transaction.
        before, after = json.loads(json.dumps(before)), json.loads(json.dumps(after))
        ignored = {'last_updated', 'updated_by', 'edit_reason'}
        changes = {key: {'before': (before or {}).get(key), 'after': after.get(key)}
                   for key in sorted(set(before or {}) | set(after))
                   if key not in ignored and (before or {}).get(key) != after.get(key)}
        self.put(conn, 'product_change', dict(id='change-'+uuid.uuid4().hex,
            product_id=after['id'], action=action, operator=user.username, reason=reason,
            created_at=now(), revision=after.get('revision', 1), rule_id=after.get('rule_id', ''),
            rule_version=after.get('rule_version', ''), before=before, after=after, changes=changes))

    def rule_state(self, conn, rule, clock=None):
        clock = clock or datetime.now(timezone.utc)
        try:
            start = datetime.fromisoformat(rule['effective_at'])
            require(start.tzinfo is not None, '规则时间缺少时区')
        except (KeyError, ValueError, TypeError):
            return 'invalid'
        if start > clock: return 'scheduled'
        for successor in self.rows(conn, 'governance_rule'):
            if successor.get('status') == 'published' and successor.get('supersedes') == rule['id']:
                try:
                    effective = datetime.fromisoformat(successor['effective_at'])
                    if effective.tzinfo and effective <= clock: return 'superseded'
                except (KeyError, ValueError, TypeError):
                    return 'invalid'
        return 'current'

    def rule(self, conn, id, new_use=False):
        rule = self.get(conn, 'governance_rule', id)
        require(rule and rule['status'] == 'published', '必须引用规则中心已发布的规则版本')
        if new_use:
            require(self.rule_state(conn, rule) == 'current', '该规则尚未生效、已被替代或时间异常；请重新选择现行版本', 409)
        return rule

    def rules(self, user):
        with self.transaction() as conn:
            acknowledgements = {r['rule_id']:r for r in self.rows(conn, 'rule_acknowledgement') if r.get('member_id') == user.username}
            return [dict(r, usage_status=self.rule_state(conn,r) if r['status']=='published' else 'draft',
                         scope=r.get('scope') or r.get('category',''), acknowledgement=acknowledgements.get(r['id']))
                    for r in self.rows(conn, 'governance_rule') if r['status'] == 'published' or user.role == '社长']

    def save_rule(self, data, user):
        self.manager(user, True)
        with self.transaction() as conn:
            row = {k: text(data, k, m) for k, m in [('title', 120), ('version', 40), ('content', 20000), ('source', 2000), ('category', 80)]}
            id = text(data, 'id', 100, False)
            if id:
                previous = self.get(conn, 'governance_rule', id)
                require(previous and previous['status'] == 'draft', '已发布版本不可改写，请新建规则版本')
            predecessor_id = text(data, 'supersedes', 100, False)
            predecessor = self.rule(conn, predecessor_id) if predecessor_id else None
            scope = text(data, 'scope', 200, False) or (predecessor.get('scope') or predecessor['category'] if predecessor else row['category'])
            require(not predecessor or (predecessor['category'] == row['category'] and (predecessor.get('scope') or predecessor['category']) == scope), '替代版本须属于同一类别和适用范围')
            summary = text(data, 'change_summary', 2000, bool(predecessor))
            planned = text(data, 'planned_effective_at', 40, False)
            if planned:
                try:
                    require(datetime.fromisoformat(planned).tzinfo is not None, '计划生效时间须包含时区')
                except ValueError:
                    raise GovernanceError('计划生效时间格式无效') from None
            row.update(supersedes=predecessor_id, scope=scope, change_summary=summary,
                       family_id=(predecessor.get('family_id') or predecessor['id']) if predecessor else id or '', planned_effective_at=planned)
            row.update(id=id or 'rule-' + uuid.uuid4().hex, status='draft', owner=user.username, created_at=now())
            if not row['family_id']: row['family_id'] = row['id']
            self.put(conn, 'governance_rule', row)
            self.audit(conn, '起草规则', user, row['id'])
            return row

    def publish_rule(self, data, user):
        self.manager(user, True)
        with self.transaction() as conn:
            row = self.get(conn, 'governance_rule', text(data, 'id', 100))
            require(row and row['status'] == 'draft', '仅草稿可发布')
            require(data.get('confirmed') is True, '请确认已核对流程、数据用途与制度依据')
            row.setdefault('family_id',row['id'])
            effective = row.get('planned_effective_at') or now()
            start = self.deadline(effective)
            require(start is not None, '规则时间须有效且包含时区')
            require(not row.get('planned_effective_at') or start >= datetime.now(timezone.utc), '计划时间已过去，请编辑草稿后重新发布')
            predecessor = self.rule(conn,row['supersedes']) if row.get('supersedes') else None
            if predecessor:
                previous_start = self.deadline(predecessor.get('effective_at'))
                require(previous_start is not None and start >= previous_start, '前版时间须有效，且后继版本不能早于前版生效')
                require(not any(r.get('status')=='published' and r.get('supersedes')==predecessor['id'] for r in self.rows(conn,'governance_rule')), '该前版已有已发布后继，请基于最新后继创建版本', 409)
            require(not any(r.get('status')=='published' and (r.get('family_id') or r['id'])==row['family_id'] and r['version']==row['version'] for r in self.rows(conn,'governance_rule')), '同一规则系列的版本号不可重复')
            row.update(status='published', published_by=user.username, effective_at=effective)
            self.put(conn, 'governance_rule', row)
            self.audit(conn, '发布规则', user, row['id'])
            return row

    def acknowledge(self, data, user):
        with self.transaction() as conn:
            rule = self.rule(conn, text(data, 'id', 100), new_use=True)
            rid = hashlib.sha256((rule['id'] + ':' + user.username).encode()).hexdigest()
            return self.put(conn, 'rule_acknowledgement', {'id': rid, 'rule_id': rule['id'], 'version': rule['version'], 'member_id': user.username, 'confirmed_at': now()})

    def wallet(self, conn, member):
        accounts = self.blob(conn, 'point_accounts', {})
        a = accounts.get(member, {'member_id': member, 'member_name': member, 'balance': 0, 'total_earned': 0, 'level': 1, 'created_at': now()})
        a = dict(a)
        a['frozen'] = sum(int(o['price']) for o in self.rows(conn, 'mall_order') if o.get('governance_version') == 'V2.2' and o.get('member_id') == member and o.get('status') in ('待审批', '已批准'))
        a['available'] = int(a['balance']) - a['frozen']
        return a

    def apply(self, conn, member, amount, contribution, source, user, kind='governance', description=''):
        a = self.wallet(conn, member)
        require(a['available'] + amount >= 0, '变更会占用已冻结积分或导致负余额')
        require(int(a['total_earned']) + contribution >= 0, '累计贡献不可为负，请核对原流水')
        a['balance'] += amount
        a['total_earned'] += contribution
        from core.points import get_level_info
        a['level'] = get_level_info(a['total_earned'])['level']
        a['last_updated'] = now()
        a.pop('frozen', None); a.pop('available', None)
        accounts = self.blob(conn, 'point_accounts', {})
        accounts[member] = a
        self.set_blob(conn, 'point_accounts', accounts)
        lid = 'PT22-' + uuid.uuid4().hex
        logs = self.blob(conn, 'point_logs', [])
        logs.append(dict(log_id=lid, member_id=member, member_name=a['member_name'], amount=amount, contribution_delta=contribution, point_type=kind, category='V2.2治理', type_name=kind, source=source, description=description, status='confirmed', applicant=user.username, approver='规则执行' if kind.startswith('mall_') else '社长多数审批', created_at=now(), confirmed_at=now()))
        self.set_blob(conn, 'point_logs', logs)
        return lid

    def requests(self, user):
        with self.transaction() as conn:
            self.expire_requests(conn)
            rows = self.rows(conn, 'point_request')
            return rows if user.role in ('副社长', '社长') else [r for r in rows if r['member_id'] == user.username or r['applicant'] == user.username]

    def propose(self, data, user):
        member = text(data, 'member_id', 100)
        require(member in self.auth.users, '成员账号不存在')
        amount = integer(data.get('amount'), '积分', -100000, 100000)
        if member != user.username or amount < 0:
            self.manager(user)
        row = {k: text(data, k, m) for k, m in [('rule_id', 100), ('source', 1000), ('evidence', 3000), ('reason', 2000), ('kind', 50)]}
        require(row['kind'] in ('工作积分', '成果奖励', '补发补差', '纠错冲正', '违规扣分', '申诉更正', '功能限制', '限制解除'), '请选择有效调整类型')
        require(amount != 0 or row['kind'] in ('功能限制', '限制解除'), '只有功能限制或解除可以不增减积分')
        if row['kind'] in ('功能限制', '限制解除'): self.manager(user)
        impact = text(data, 'impact', 30)
        require(impact in ('余额与贡献', '仅余额'), '请选择变更影响范围')
        require(amount > 0 or row['kind'] in ('纠错冲正', '违规扣分', '申诉更正', '功能限制', '限制解除'), '该类型不能扣分')
        dimensions = {}
        if row['kind'] == '工作积分':
            dimensions = {key: integer(data.get(key), key, 1, limit) for key, limit in [('T', 6), ('U', 4), ('N', 4)]}
            require(amount == dimensions['T'] * dimensions['U'] * dimensions['N'], '积分必须等于 T × U × N')
        request_key = text(data, 'request_key', 100)
        origin = text(data, 'origin_log_id', 100, False)
        restriction_scope = text(data, 'restriction_scope', 30, False)
        restriction_until = text(data, 'restriction_until', 40, False)
        release_conditions = text(data, 'release_conditions', 1000, False)
        if row['kind'] == '功能限制':
            require(amount == 0 and restriction_scope in ('mall', 'task_claim') and release_conditions, '限制须明确范围、解除条件，且不直接扣分')
            try:
                until = datetime.fromisoformat(restriction_until)
                require(until.tzinfo and datetime.now(timezone.utc) < until <= datetime.now(timezone.utc)+timedelta(days=30), '限制须有30日内的明确期限')
            except ValueError: raise GovernanceError('限制期限格式无效')
        with self.transaction() as conn:
            existing = next((r for r in self.rows(conn, 'point_request') if r['applicant'] == user.username and r['request_key'] == request_key), None)
            if existing:
                require(existing['member_id'] == member and existing['amount'] == amount and all(existing.get(k) == v for k, v in row.items()) and existing['impact'] == impact and existing.get('dimensions') == dimensions and existing.get('origin_log_id') == origin and existing.get('restriction_scope', '') == restriction_scope and existing.get('restriction_until', '') == restriction_until and existing.get('release_conditions', '') == release_conditions, '幂等标识已用于不同申请')
                return existing
            rule = self.rule(conn, row['rule_id'], new_use=True)
            require(rule['category'] in ('积分', '通用治理'), '人工积分调整须引用积分类规则')
            if amount > 0 and row['kind'] in ('工作积分', '成果奖励'):
                require(not any(r['member_id'] == member and r['kind'] == row['kind'] and r['source'] == row['source'] and r['status'] in ('pending', 'approved') for r in self.rows(conn, 'point_request')), '同一任务或成果已提交，请使用独立里程碑来源，避免重复申领')
            # Conflicts cannot be removed by the applicant by choosing a smaller electorate.
            excluded = {member, user.username}
            if row['kind'] == '限制解除':
                require(amount == 0, '解除限制不直接调整积分')
                restriction = self.get(conn, 'member_restriction', origin)
                require(restriction and restriction['member_id'] == member, '请关联该成员限制编号')
                require(restriction['status'] == 'active' and (self.deadline(restriction.get('expires_at')) is None or self.deadline(restriction['expires_at']) > datetime.now(timezone.utc)), '该限制已到期或已解除，无须再次申请解除')
            elif origin:
                logs = self.blob(conn, 'point_logs', [])
                original = next((x for x in logs if x.get('log_id') == origin and x.get('member_id') == member and x.get('status') == 'confirmed'), None)
                require(original, '原流水不存在或不属于该成员')
                require(row['kind'] in ('纠错冲正', '申诉更正', '补发补差'), '原流水仅用于更正类申请')
                if amount < 0:
                    require(original['amount'] > 0 and abs(amount) <= original['amount'], '冲正不得超过原加分流水')
                    prior = [r for r in self.rows(conn, 'point_request') if r.get('origin_log_id') == origin and r['status'] in ('pending', 'approved') and r['amount'] < 0]
                    require(sum(-r['amount'] for r in prior) + abs(amount) <= original['amount'], '原流水已被冲正或正在审核')
                excluded.update(r.get('username') for r in self.rows(conn, 'point_vote') if r.get('request_id') == original.get('source'))
            require(row['kind'] not in ('纠错冲正', '申诉更正') or origin, '冲正或申诉必须关联原流水')
            electorate = sorted(u.username for u in self.auth.users.values() if u.role == '社长' and u.username not in excluded)
            row.update(id='point-' + uuid.uuid4().hex, member_id=member, amount=amount, contribution_delta=amount if impact == '余额与贡献' else 0, impact=impact, dimensions=dimensions, origin_log_id=origin, restriction_scope=restriction_scope, restriction_until=restriction_until, release_conditions=release_conditions, applicant=user.username, request_key=request_key, electorate=electorate, excluded=sorted(x for x in excluded if x), quorum=len(electorate)//2+1, status='pending', rule_version=rule['version'], created_at=now(), expires_at=(datetime.now(timezone(timedelta(hours=8)))+timedelta(days=7)).isoformat())
            self.put(conn, 'point_request', row)
            self.audit(conn, '提交积分表决', user, row['id'])
            return row

    def vote(self, data, user):
        self.manager(user, True)
        choice = text(data, 'choice', 20)
        require(choice in ('agree', 'reject', 'abstain'), '表决须为同意、反对或弃权')
        reason = text(data, 'reason', 1000)
        with self.transaction() as conn:
            row = self.get(conn, 'point_request', text(data, 'id', 100))
            require(row and row['status'] == 'pending', '申请已结束或不存在')
            require(user.username in row['electorate'], '未列入该申请固定社长名单或需回避', 403)
            require(datetime.fromisoformat(row['expires_at']) > datetime.now(timezone.utc), '申请已过期，请重新提交')
            vote_id = row['id'] + ':' + user.username
            require(not self.get(conn, 'point_vote', vote_id), '不能重复表决')
            self.put(conn, 'point_vote', dict(id=vote_id, request_id=row['id'], username=user.username, choice=choice, reason=reason, created_at=now()))
            votes = [r for r in self.rows(conn, 'point_vote') if r['request_id'] == row['id']]
            agree = sum(r['choice'] == 'agree' for r in votes)
            row['votes'] = votes
            row['agree_count'] = agree
            # At least two unconflicted presidents; exactly half never passes.
            if len(row['electorate']) >= 2 and agree >= row['quorum']:
                self.rule(conn, row['rule_id'])
                if row['amount']:
                    row['log_id'] = self.apply(conn, row['member_id'], row['amount'], row['contribution_delta'], row['id'], user, 'governance', row['reason'])
                elif row['kind'] == '功能限制':
                    require(datetime.fromisoformat(row['restriction_until']) > datetime.now(timezone.utc), '限制期限已经结束，不能执行')
                    self.put(conn, 'member_restriction', dict(id=row['id'], member_id=row['member_id'], scope=row['restriction_scope'], expires_at=row['restriction_until'], release_conditions=row['release_conditions'], reason=row['reason'], rule_id=row['rule_id'], status='active'))
                elif row['kind'] == '限制解除':
                    restriction = self.get(conn, 'member_restriction', row['origin_log_id'])
                    require(restriction and restriction['status'] == 'active', '原限制已到期、解除或变更，请核对，无须重复解除')
                    restriction.update(status='released', release_request=row['id'])
                    self.put(conn, 'member_restriction', restriction)
                row.update(status='approved', completed_at=now())
            elif len(row['electorate']) >= 2 and agree + len(row['electorate']) - len(votes) < row['quorum']:
                row.update(status='rejected', completed_at=now())
            self.put(conn, 'point_request', row)
            self.audit(conn, '社长表决', user, row['id'])
            return row

    def withdraw(self, data, user):
        with self.transaction() as conn:
            row = self.get(conn, 'point_request', text(data, 'id', 100))
            require(row and row['status'] == 'pending', '只能撤回待审核申请')
            require(row['applicant'] == user.username, '只能撤回本人提交的申请', 403)
            row.update(status='withdrawn', reason_withdraw=text(data, 'reason', 1000))
            self.put(conn, 'point_request', row)
            self.audit(conn, '撤回积分申请', user, row['id'])
            return row

    def budget(self, data, user):
        self.manager(user, True)
        row = {k: text(data, k, m) for k, m in [('title', 120), ('source', 2000), ('evidence', 3000)]}
        row['amount_cents'] = integer(data.get('amount_cents'), '经费额度分', 1, 100000000)
        with self.transaction() as conn:
            row.update(id='budget-'+uuid.uuid4().hex, status='approved', approved_by=user.username, created_at=now())
            self.put(conn, 'mall_budget', row)
            self.audit(conn, '登记经费批准凭证', user, row['id'])
            return row

    def save_product(self, data, user, editing=False, restoring=False):
        self.manager(user)
        if editing: self.manager(user, True)
        row = {k: text(data, k, m) for k, m in [('name', 120), ('description', 2000), ('rule_id', 100), ('eligibility', 2000), ('source', 2000), ('resource_type', 100)]}
        row['price'] = integer(data.get('price'), '积分价格', 1, 100000)
        row['stock'] = integer(data.get('stock'), '库存', 0, 10000)
        row['per_member_limit'] = integer(data.get('per_member_limit'), '每人限额', 1, 100)
        row['reward_kind'] = text(data, 'reward_kind', 30)
        require(row['reward_kind'] in ('physical', 'virtual'), '请选择实物或虚拟奖励')
        row['opportunity_only'] = data.get('opportunity_only') is True
        require(row['reward_kind'] != 'virtual' or row['opportunity_only'], '虚拟奖励须明确为报名、试训或评估机会，不保证任职或正式入队')
        row['budget_id'] = text(data, 'budget_id', 100, False)
        row['unit_cost_cents'] = integer(data.get('unit_cost_cents', 0), '采购单价分', 0, 10000000)
        row['procurement_evidence'] = text(data, 'procurement_evidence', 2000, False)
        departments = data.get('eligible_departments', [])
        members = data.get('eligible_members', [])
        for values in (departments, members):
            require(isinstance(values, list) and len(values) <= 500 and all(isinstance(x, str) and 0 < len(x) <= 100 for x in values), '资格名单格式无效')
        row.update(eligible_departments=departments, eligible_members=members, active=data.get('active') is True, approval_required=True, governance_version='V2.2', expires_at=text(data, 'expires_at', 40))
        try:
            expiry = datetime.fromisoformat(row['expires_at'])
            require(expiry.tzinfo is not None and expiry > datetime.now(timezone.utc), '有效期须为未来时间并包含时区')
        except ValueError:
            raise GovernanceError('有效期格式无效')
        with self.transaction() as conn:
            self.expire_orders(conn)
            previous = None
            if editing:
                previous = self.get(conn, 'mall_product', text(data, 'id', 100))
                require(previous and previous.get('governance_version') == 'V2.2' and bool(previous.get('deleted_at')) == restoring, '商品不存在或归档状态已变化', 404)
                require(integer(data.get('expected_revision'), '商品版本', 1) == previous.get('revision', 1), '商品已被编辑，请刷新后重试', 409)
                require(integer(data.get('expected_stock'), '原可用库存', 0, 10000) == previous['stock'], '库存已变化，请刷新后重试', 409)
                require(row['reward_kind'] == previous['reward_kind'], '奖励性质不能直接修改，请另建商品')
                if row['reward_kind'] == 'physical':
                    require(row['budget_id'] == previous['budget_id'] and row['unit_cost_cents'] == previous['unit_cost_cents'], '已有采购的经费记录与单价不可改写，请另建商品')
            rule = self.rule(conn, row['rule_id'], new_use=True)
            row['rule_version'] = rule['version']
            require(rule['category'] in ('兑换', '通用治理'), '上架奖励须引用兑换类规则')
            if row['reward_kind'] == 'physical':
                self.manager(user, True)
                budget = self.get(conn, 'mall_budget', row['budget_id'])
                require(budget and budget['status'] == 'approved' and row['unit_cost_cents'] > 0 and row['procurement_evidence'], '实物须有经费批准、报价及采购凭证')
                committed = sum(p.get('budget_committed_cents', 0) for p in self.rows(conn, 'mall_product') if p.get('budget_id') == row['budget_id'] and (not previous or p['id'] != previous['id']))
                cost = (previous.get('budget_committed_cents', 0) + max(0, row['stock'] - previous['stock']) * row['unit_cost_cents']) if previous else row['stock'] * row['unit_cost_cents']
                require(committed + cost <= budget['amount_cents'], '上架采购总额超过批准经费')
                row['budget_committed_cents'] = cost
            if previous:
                row = dict(previous, **row, revision=previous.get('revision', 1)+1, updated_by=user.username, edit_reason=text(data, 'reason', 2000))
            else:
                row.update(id='product-'+uuid.uuid4().hex, created_by=user.username, created_at=now(), revision=1)
            if restoring:
                row['archive_history'] = list(previous.get('archive_history', [])) + [
                    {key:previous.get(key,'') for key in ('deleted_at','deleted_by','deletion_reason')}]
                for key in ('deleted_at','deleted_by','deletion_reason'): row.pop(key,None)
                row.update(active=False, restored_at=now(), restored_by=user.username, restoration_reason=row['edit_reason'])
            self.put(conn, 'mall_product', row)
            self.product_change(conn, 'restore' if restoring else 'edit' if editing else 'create', user, previous, row,
                                row['edit_reason'] if editing else row['source'])
            self.audit(conn, '恢复归档奖励（保持下架）' if restoring else '编辑奖励' if editing else '上架奖励', user, row['id'])
            return row

    def update_product(self, data, user):
        return self.save_product(data, user, editing=True)

    def restore_product(self, data, user):
        self.manager(user, True)
        require(data.get('confirmed') is True, '请核对当前库存、资格、期限、规则与采购约束后确认恢复')
        with self.transaction() as conn:
            previous = self.get(conn, 'mall_product', text(data,'id',100))
            require(previous and previous.get('deleted_at'), '商品不在删除归档状态', 409)
            # Keep identity, stock, price, procurement and member limits. Only
            # explicitly reviewed eligibility, evidence, rule and expiry change.
            reviewed = {key:text(data,key,maximum) for key,maximum in
                        [('rule_id',100),('expires_at',40),('eligibility',2000),('source',2000),('reason',2000)]}
            payload = dict(previous, **reviewed, active=False,
                           expected_revision=data.get('expected_revision'), expected_stock=data.get('expected_stock'))
            return self.save_product(payload,user,editing=True,restoring=True)

    def delete_product(self, data, user):
        self.manager(user, True)
        reason = text(data, 'reason', 2000)
        with self.transaction() as conn:
            self.expire_orders(conn)
            p = self.get(conn, 'mall_product', text(data, 'id', 100))
            require(p and p.get('governance_version') == 'V2.2', '商品不存在', 404)
            if p.get('deleted_at'): return p
            require(integer(data.get('expected_revision'), '商品版本', 1) == p.get('revision', 1), '商品已被编辑，请刷新后重试', 409)
            before = json.loads(json.dumps(p))
            p.update(active=False, deleted_at=now(), deleted_by=user.username, deletion_reason=reason, revision=p.get('revision', 1)+1)
            self.put(conn, 'mall_product', p)
            self.product_change(conn, 'delete', user, before, p, reason)
            self.audit(conn, '删除奖励（保留历史履约与采购）', user, p['id'])
            return p

    def expire_orders(self, conn):
        result = dict(changed=0, errors=[])
        for o in self.rows(conn, 'mall_order'):
            if o.get('governance_version') != 'V2.2' or o.get('status') not in ('待审批','已批准'): continue
            deadline = self.deadline(o.get('expires_at'))
            if deadline is None:
                result['errors'].append(o['id']+':期限异常'); continue
            if deadline <= datetime.now(timezone.utc):
                product = self.get(conn,'mall_product',o.get('product_id',''))
                if not product or not isinstance(product.get('stock'),int) or isinstance(product['stock'],bool) or product['stock'] < 0:
                    result['errors'].append(o['id']+':商品或库存异常'); continue
                self.release(conn, o)
                o.update(status='已过期', expired_at=now())
                self.put(conn, 'mall_order', o)
                result['changed'] += 1
        return result

    def products(self, user):
        with self.transaction() as conn:
            self.expire_orders(conn)
            return [r for r in self.rows(conn, 'mall_product') if r.get('governance_version') == 'V2.2' and not r.get('deleted_at') and (r.get('active') or user.role in ('部长', '副社长', '社长'))]

    def deactivate(self, data, user):
        self.manager(user, True)
        with self.transaction() as conn:
            product = self.get(conn, 'mall_product', text(data, 'id', 100))
            require(product and product.get('governance_version') == 'V2.2' and not product.get('deleted_at'), '新流程商品不存在')
            before = json.loads(json.dumps(product))
            product.update(active=False, deactivation_reason=text(data, 'reason', 2000))
            product['revision'] = product.get('revision', 1) + 1
            self.put(conn, 'mall_product', product)
            self.product_change(conn, 'deactivate', user, before, product, product['deactivation_reason'])
            self.audit(conn, '下架奖励', user, product['id'])
            return product

    def orders(self, user):
        with self.transaction() as conn:
            self.expire_orders(conn)
            return [r for r in self.rows(conn, 'mall_order') if r.get('member_id') == user.username or user.role in ('副社长', '社长') or user.role == '部长' and r.get('department') == user.department]

    def create_order(self, data, user):
        key, pid = text(data, 'request_key', 100), text(data, 'product_id', 100)
        with self.transaction() as conn:
            self.check_restriction(conn, user.username, 'mall')
            self.expire_orders(conn)
            existing = next((o for o in self.rows(conn, 'mall_order') if o.get('member_id') == user.username and o.get('request_key') == key), None)
            if existing:
                require(existing['product_id'] == pid, '幂等标识已用于其他商品')
                return existing
            p = self.get(conn, 'mall_product', pid)
            require(p and p.get('governance_version') == 'V2.2' and p['active'] and not p.get('deleted_at'), '商品已删除、下架或尚未完成新规则核验')
            require(datetime.fromisoformat(p['expires_at']) > datetime.now(timezone.utc), '奖励已过期')
            self.rule(conn, p['rule_id'], new_use=True)
            require(self.get(conn, 'rule_acknowledgement', hashlib.sha256((p['rule_id']+':'+user.username).encode()).hexdigest()), '请先在规则中心确认对应兑换规则版本')
            require(not p['eligible_departments'] or user.department in p['eligible_departments'], '不符合部门资格')
            require(not p['eligible_members'] or user.username in p['eligible_members'], '不在可兑换资格名单内')
            active = [o for o in self.rows(conn, 'mall_order') if o.get('product_id') == pid and o.get('member_id') == user.username and o.get('status') not in ('已取消', '已拒绝', '已过期', '已退款')]
            require(len(active) < p['per_member_limit'], '超过每人兑换限额')
            require(p['stock'] > 0, '库存不足')
            require(self.wallet(conn, user.username)['available'] >= p['price'], '可用积分不足（已扣除冻结占用）')
            p['stock'] -= 1
            self.put(conn, 'mall_product', p)
            expires = min(datetime.fromisoformat(p['expires_at']), datetime.now(timezone(timedelta(hours=8)))+timedelta(days=7)).isoformat()
            o = dict(id='order-'+uuid.uuid4().hex, product_id=pid, product_name=p['name'], member_id=user.username, department=user.department, price=p['price'], request_key=key, status='待审批', governance_version='V2.2', rule_id=p['rule_id'], rule_version=p['rule_version'], eligibility=p['eligibility'], opportunity_only=p['opportunity_only'], expires_at=expires, created_at=now())
            o.update(product_revision=p.get('revision', 1), description=p['description'], source=p['source'], reward_kind=p['reward_kind'], resource_type=p['resource_type'])
            self.put(conn, 'mall_order', o)
            self.audit(conn, '冻结积分与库存', user, o['id'])
            return o

    def release(self, conn, order):
        p = self.get(conn, 'mall_product', order['product_id'])
        if p:
            p['stock'] += 1
            self.put(conn, 'mall_product', p)

    def order_action(self, data, user):
        action = text(data, 'action', 30)
        reason = text(data, 'reason', 2000)
        with self.transaction() as conn:
            self.expire_orders(conn)
            o = self.get(conn, 'mall_order', text(data, 'id', 100))
            require(o, '订单不存在')
            if o.get('governance_version') != 'V2.2':
                raise GovernanceError('历史订单需先核对既有扣分与库存，不能直接沿用新流程')
            own = o['member_id'] == user.username
            if action in ('approve', 'reject', 'deliver'):
                self.manager(user)
                require(not own, '本人订单不能自行审核或发放', 403)
                require(user.role != '部长' or user.department == o['department'], '只能处理本部门订单', 403)
            if action == 'approve':
                require(o['status'] == '待审批', '订单不在待审批状态')
                o.update(status='已批准', reviewed_by=user.username, reviewed_at=now(), eligibility_evidence=reason)
            elif action in ('cancel', 'reject'):
                if action == 'cancel':
                    require(own or user.role in ('副社长', '社长'), '不能取消其他成员订单', 403)
                require(o['status'] in ('待审批', '已批准'), '已发放订单须走退款流程')
                self.release(conn, o)
                o['status'] = '已拒绝' if action == 'reject' else '已取消'
            elif action == 'deliver':
                require(o['status'] == '已批准', '订单未获批准')
                o.update(status='待确认', delivered_by=user.username, delivered_at=now(), delivery_evidence=reason)
                self.put(conn, 'mall_order', o)  # release this order's reservation within the same transaction
                o['point_log_id'] = self.apply(conn, o['member_id'], -o['price'], 0, o['id'], user, 'mall_consume', reason)
            elif action == 'confirm':
                require(own and o['status'] == '待确认', '只能确认本人待确认订单', 403)
                o.update(status='已完成', confirmed_at=now())
            elif action == 'refund':
                self.manager(user, True)
                require(not own and o['status'] in ('待确认', '已完成'), '退款须由其他社长处理已发放订单', 403)
                require(o.get('point_log_id'), '没有可退款的扣分流水')
                o['refund_log_id'] = self.apply(conn, o['member_id'], o['price'], 0, o['id'], user, 'mall_refund', reason)
                self.release(conn, o)
                o['status'] = '已退款'
            else:
                raise GovernanceError('未知订单动作')
            o.update(last_operator=user.username, last_reason=reason)
            self.put(conn, 'mall_order', o)
            self.audit(conn, '订单'+action, user, o['id'])
            return o

    def overview(self, user):
        with self.transaction() as conn:
            self.expire_orders(conn)
            self.expire_requests(conn)
            return dict(wallet=self.wallet(conn, user.username), presidents=[u.username for u in self.auth.users.values() if u.role == '社长'], restrictions=[r for r in self.rows(conn, 'member_restriction') if r['member_id'] == user.username or user.role in ('副社长', '社长')], budgets=self.rows(conn, 'mall_budget') if user.role == '社长' else [], audit=self.rows(conn, 'governance_audit')[-100:] if user.role in ('社长', '副社长') else [])

    def check_restriction(self, conn, member, scope):
        for r in self.rows(conn, 'member_restriction'):
            if r['member_id'] == member and r['scope'] == scope and r['status'] == 'active' and (self.deadline(r.get('expires_at')) is None or self.deadline(r['expires_at']) > datetime.now(timezone.utc)):
                raise GovernanceError(f"该功能暂时受限至 {r.get('expires_at','期限待核验')}；原因：{r.get('reason','待核验')}；解除条件：{r.get('release_conditions','请联系管理层复核')}。可提交新证据申请复核。", 403)

    @staticmethod
    def deadline(value):
        try:
            result = datetime.fromisoformat(value)
            return result if result.tzinfo else None
        except (TypeError,ValueError):
            return None

    def expire_requests(self, conn):
        result = dict(changed=0, errors=[])
        for r in self.rows(conn, 'point_request'):
            if r.get('status') != 'pending': continue
            deadline = self.deadline(r.get('expires_at'))
            if deadline is None:
                result['errors'].append(r['id']+':期限异常'); continue
            if deadline <= datetime.now(timezone.utc):
                r.update(status='expired', completed_at=now())
                self.put(conn, 'point_request', r)
                result['changed'] += 1
        return result

    def maintenance_status(self, user):
        require(user.role in ('社长','副社长'), '无权查看全局到期任务', 403)
        with self.transaction() as conn:
            return dict(worker_active=self._maintenance_active, last_result=self.blob(conn,'expiry_status',None))

    def expire_due(self, user=None):
        if user is not None: self.manager(user,True)
        with self.transaction() as conn:
            orders, requests = self.expire_orders(conn), self.expire_requests(conn)
            restrictions = dict(changed=0, errors=[])
            for r in self.rows(conn,'member_restriction'):
                if r.get('status') != 'active': continue
                deadline = self.deadline(r.get('expires_at'))
                if deadline is None:
                    restrictions['errors'].append(r['id']+':期限异常'); continue
                if deadline <= datetime.now(timezone.utc):
                    r.update(status='expired',expired_at=now())
                    self.put(conn,'member_restriction',r)
                    restrictions['changed'] += 1
            previous = self.blob(conn,'expiry_status',{})
            report = dict(checked_at=now(), last_success_at=now(), previous_error=previous.get('error',''),
                          operator=user.username if user else '主机到期任务', orders=orders, requests=requests,
                          restrictions=restrictions, error='')
            report['outcome'] = 'partial' if any(report[key]['errors'] for key in ('orders','requests','restrictions')) else 'ok'
            self.set_blob(conn,'expiry_status',report)
            if any(report[key]['changed'] for key in ('orders','requests','restrictions')):
                self.put(conn,'governance_audit',dict(id=uuid.uuid4().hex, action='到期处理',
                    operator=report['operator'],object_id='expiry-task',created_at=now(),
                    counts={key:report[key]['changed'] for key in ('orders','requests','restrictions')}))
            return report

    def run_maintenance(self, data, user):
        return self.expire_due(user)

    def _dispatch(self, operation, data, user):
        if operation=='knowledge/citation-feedback' and getattr(self,'assistant_runtime',None):
            return self.assistant_runtime.citation_feedback(data,user)
        if operation.startswith('skills/') and getattr(self,'skill_catalog',None):
            return self.skill_catalog.dispatch(operation.removeprefix('skills/'),data,user)
        if operation.startswith('resources/') and getattr(self,'resource_center',None):
            return self.resource_center.dispatch(operation.removeprefix('resources/'),data,user)
        operations = {'rule/create': self.save_rule, 'rule/publish': self.publish_rule, 'rule/acknowledge': self.acknowledge, 'points/propose': self.propose, 'points/vote': self.vote, 'points/withdraw': self.withdraw, 'mall/budget': self.budget, 'mall/product': self.save_product, 'mall/product/update': self.update_product, 'mall/product/delete': self.delete_product, 'mall/deactivate': self.deactivate, 'mall/create': self.create_order, 'mall/action': self.order_action}
        operations.update({'mall/product/restore':self.restore_product,'maintenance/run':self.run_maintenance})
        require(operation in operations, '接口不存在', 404)
        return operations[operation](data, user)

    def operation_key(self, operation_id, user):
        require(isinstance(operation_id,str) and re.fullmatch(r'[A-Za-z0-9_-]{16,100}',operation_id), '操作编号格式无效')
        return hashlib.sha256((user.username+':'+operation_id).encode()).hexdigest()

    def operation_context(self,row,user):
        require(row['role']==user.role and row['department']==getattr(user,'department','') and row['account_created_at']==getattr(user,'created_at',''), '身份或部门已变化，请由当前负责人核对原操作；不能按旧权限读取回执或重放。',403)

    def operation_result(self, operation_id, user):
        key=self.operation_key(operation_id,user)
        with self.transaction() as conn:
            row=self.get(conn,'governance_operation',key)
            if not row: return dict(found=False,operation_id=operation_id)
            self.operation_context(row,user)
            return dict(found=True,operation_id=operation_id,operation=row['operation'],completed_at=row['completed_at'],http_status=row['http_status'],response=row['response'])

    def operation_results(self,user):
        with self.transaction() as conn:
            rows=[]
            for raw in conn.execute("SELECT payload FROM records WHERE object_type='governance_operation' ORDER BY rowid DESC"):
                r=json.loads(raw[0])
                if r['username']==user.username and r['role']==user.role and r['department']==getattr(user,'department','') and r['account_created_at']==getattr(user,'created_at',''):
                    rows.append(dict(operation_id=r['operation_id'],operation=r['operation'],completed_at=r['completed_at'],success=r['response']['success']))
                    if len(rows)==20:break
            return rows

    def dispatch(self, operation, data, user):
        # Old integrations keep their existing contract. The managed UI always sends an ID.
        if 'operation_id' not in data: return self._dispatch(operation,data,user)
        operation_id=data['operation_id']
        key=self.operation_key(operation_id,user)
        excluded={'operation_id','token','operator','creator','applicant','approver','idempotency_key'}
        payload={k:v for k,v in data.items() if k not in excluded and not k.startswith('_')}
        try: encoded=json.dumps([operation,payload],sort_keys=True,ensure_ascii=False,allow_nan=False,separators=(',',':'))
        except (ValueError,TypeError) as exc: raise GovernanceError('请求内容格式无效') from exc
        fingerprint=hashlib.sha256(encoded.encode()).hexdigest()
        with self.transaction() as conn:
            row=self.get(conn,'governance_operation',key)
            if row:
                self.operation_context(row,user)
                require(row['fingerprint']==fingerprint,'同一操作编号不能用于不同内容，请先核对原回执。',409)
            else:
                conn.execute('SAVEPOINT operation_business')
                try:
                    result=self._dispatch(operation,payload,user)
                    response=dict(success=True,data=result)
                    status=200
                except GovernanceError as exc:
                    conn.execute('ROLLBACK TO operation_business')
                    response=dict(success=False,message=str(exc))
                    status=exc.status
                finally:
                    conn.execute('RELEASE operation_business')
                row=dict(id=key,operation_id=operation_id,username=user.username,role=user.role,department=getattr(user,'department',''),account_created_at=getattr(user,'created_at',''),operation=operation,fingerprint=fingerprint,response=response,http_status=status,completed_at=now())
                self.put(conn,'governance_operation',row)
        if not row['response']['success']: raise GovernanceError(row['response']['message'],row['http_status'])
        return row['response']['data']
