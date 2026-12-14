"""Scoped record lookup and audited CSV exports; never reconcile by rewriting balances."""
from contextlib import closing
from datetime import datetime, timedelta
import csv
import hashlib
import io
import json
import re
import uuid

from governance import GovernanceError, require, now
from todo_center import instant, TZ


FIELDS = {
    'points': ('record_id','member_id','applicant','amount','contribution_delta','status','source','rule_id','rule_version','created_at','expires_at','kind','reason','evidence','origin_log_id','log_id','electorate','quorum'),
    'votes': ('record_id','request_id','member_id','applicant','operator','status','reason','amount','source','rule_id','rule_version','created_at'),
    'orders': ('record_id','member_id','department','product_id','product_name','price','status','source','rule_id','rule_version','created_at','expires_at','eligibility_evidence','delivery_evidence','last_reason','point_log_id','refund_log_id','governance_version'),
    'ledger': ('record_id','member_id','amount','contribution_delta','status','source','rule_id','rule_version','created_at','confirmed_at','point_type','description','applicant','approver'),
    'products': ('record_id','product_name','member_id','price','stock','revision','status','source','rule_id','rule_version','created_at','deleted_at','deletion_reason'),
}
LABELS = dict(record_id='记录编号', member_id='成员/创建人', applicant='申请人', amount='积分变化',
    contribution_delta='贡献变化', status='记录状态', source='来源', rule_id='规则编号', rule_version='规则版本',
    created_at='记录时间', expires_at='到期时间', kind='积分类型', reason='理由', evidence='证据',
    origin_log_id='原流水编号', log_id='入账流水编号', electorate='固定社长名单', quorum='通过所需票数',
    request_id='积分申请编号', operator='表决人', department='部门', product_id='商品编号',
    product_name='商品名称', price='积分价格', eligibility_evidence='资格核实凭据', delivery_evidence='发放凭据',
    last_reason='处理结论', point_log_id='扣分流水编号', refund_log_id='退款流水编号', governance_version='业务流程版本',
    confirmed_at='确认时间', point_type='流水类型', description='说明', approver='审核/执行依据',
    stock='当前可用库存', revision='商品版本', deleted_at='删除时间', deletion_reason='删除原因')
FILTERS = {'kind','member','status','source','from','to'}


def cell(value):
    if value is None:
        return ''
    if isinstance(value, (list, dict)):
        value = json.dumps(value, ensure_ascii=False, sort_keys=True)
    if isinstance(value, str) and (value.lstrip().startswith(('=', '+', '-', '@')) or value.startswith(('\t', '\r', '\n'))):
        return "'" + value
    return value


class RecordCenter:
    def __init__(self, storage):
        self.storage = storage

    @staticmethod
    def parse(query, extra=()):
        require(set(query) <= FILTERS | set(extra), '查询包含不支持的条件')
        values = {}
        for key, value in query.items():
            require(isinstance(value, list) and len(value) == 1 and isinstance(value[0], str), '查询条件不能重复')
            values[key] = value[0].strip()
            require(len(values[key]) <= 200, '查询条件过长')
        values.setdefault('kind', 'points')
        require(values['kind'] in FIELDS, '记录类型无效')
        for key in ('from', 'to'):
            value = values.get(key, '')
            if value:
                require(bool(re.fullmatch(r'\d{4}-\d{2}-\d{2}', value)), '日期须为YYYY-MM-DD')
                try:
                    parsed = datetime.strptime(value, '%Y-%m-%d')
                    require(1900 <= parsed.year <= 9998, '日期超出支持范围')
                except ValueError:
                    raise GovernanceError('日期无效') from None
        require(not (values.get('from') and values.get('to')) or values['from'] <= values['to'], '开始日期不能晚于结束日期')
        return values

    @staticmethod
    def paging(values):
        try:
            page, size = int(values.get('page', '1')), int(values.get('size', '20'))
        except ValueError:
            raise GovernanceError('页码和条数须为整数') from None
        require(1 <= page <= 100000 and 1 <= size <= 100, '页码或每页条数超出范围')
        return page, size

    @staticmethod
    def viewer(user):
        return dict(username=user.username, role=user.role, department=user.department)

    def select(self, values, user):
        require(user, '请先登录', 401)
        kind, username = values['kind'], user.username
        require(kind != 'products' or user.role == '社长', '商品归档和完整变更历史仅社长可查', 403)
        all_scope = user.role in ('社长', '副社长')
        with self.storage._lock, closing(self.storage._connect()) as conn:
            conn.execute('BEGIN')
            records = {}
            for object_type, payload in conn.execute("SELECT object_type,payload FROM records WHERE object_type IN ('point_request','point_vote','mall_order','mall_product')"):
                records.setdefault(object_type, []).append(json.loads(payload))
            requests = {r['id']:r for r in records.get('point_request', [])}
            orders = {r['id']:r for r in records.get('mall_order', [])}
            visible_requests = {k:r for k,r in requests.items() if all_scope or username in (r.get('member_id'),r.get('applicant'))}
            rows = []
            if kind == 'points':
                rows = [dict(r, record_id=r['id']) for r in visible_requests.values()]
            elif kind == 'votes':
                for vote in records.get('point_vote', []):
                    parent = visible_requests.get(vote.get('request_id'))
                    if parent:
                        rows.append(dict(parent, record_id=vote['id'], request_id=parent['id'],
                            operator=vote.get('username',''), status=vote.get('choice',''),
                            reason=vote.get('reason',''), created_at=vote.get('created_at','')))
            elif kind == 'orders':
                rows = [dict(r, record_id=r['id']) for r in orders.values() if all_scope or r.get('member_id') == username or
                        user.role == '部长' and bool(user.department) and r.get('department') == user.department]
            elif kind == 'ledger':
                blob = conn.execute("SELECT payload FROM blobs WHERE name='point_logs'").fetchone()
                for log in json.loads(blob[0]) if blob else []:
                    if not (all_scope or log.get('member_id') == username):
                        continue
                    parent = requests.get(log.get('source')) or orders.get(log.get('source')) or {}
                    rows.append(dict(log, record_id=log.get('log_id',''), rule_id=log.get('rule_id') or parent.get('rule_id',''), rule_version=log.get('rule_version') or parent.get('rule_version','')))
            elif kind == 'products':
                rows = [dict(r, record_id=r['id'], product_name=r.get('name',''), member_id=r.get('created_by',''),
                             status='已删除' if r.get('deleted_at') else '在架' if r.get('active') else '已下架')
                        for r in records.get('mall_product', []) if r.get('governance_version') == 'V2.2']
        begin = datetime.fromisoformat(values['from']).replace(tzinfo=TZ) if values.get('from') else None
        end = datetime.fromisoformat(values['to']).replace(tzinfo=TZ) + timedelta(days=1) if values.get('to') else None
        selected = []
        for row in rows:
            if any(values.get(key) and str(row.get(field,'')) != values[key] for key,field in (('member','member_id'),('status','status'))):
                continue
            if values.get('source') and values['source'].casefold() not in str(row.get('source','')).casefold():
                continue
            date = instant(row.get('created_at'))
            if (begin or end) and (date is None or begin and date < begin or end and date >= end):
                continue
            selected.append({key:row.get(key,'') for key in FIELDS[kind]})
        selected.sort(key=lambda row: (instant(row.get('created_at')) or datetime.min.replace(tzinfo=TZ), str(row['record_id'])), reverse=True)
        return selected

    def list(self, query, user):
        values = self.parse(query, ('page','size'))
        page, size = self.paging(values)
        rows = self.select(values, user)
        return dict(items=rows[(page-1)*size:page*size], total=len(rows), page=page, size=size,
                    fields=FIELDS[values['kind']], labels=LABELS, viewer=self.viewer(user), generated_at=now(),
                    applied_filters={key:value for key,value in values.items() if key in FILTERS})

    def export(self, data, user):
        require(isinstance(data, dict) and isinstance(data.get('filters'), dict), '请提供已确认的查询条件')
        values = self.parse({key:[value] for key,value in data['filters'].items()})
        rows = self.select(values, user)
        require(len(rows) <= 5000, '符合条件的记录超过5000条，请缩小日期或成员范围后导出', 413)
        export_id, clock = 'export-'+uuid.uuid4().hex, now()
        versions = sorted({str(row['rule_version']) for row in rows if row.get('rule_version')})
        rules = sorted({(str(row.get('rule_id','')), str(row.get('rule_version',''))) for row in rows if row.get('rule_id') or row.get('rule_version')})
        output = io.StringIO(newline='')
        writer = csv.writer(output)
        for entry in [('导出编号', export_id), ('导出人', user.username), ('导出时间', clock),
                      ('筛选条件', json.dumps(values, ensure_ascii=False, sort_keys=True)),
                      ('规则编号与版本', json.dumps(rules, ensure_ascii=False)), ('记录条数', len(rows)),
                      ('说明', '价格和积分变化以积分为单位；申请变化以最终审批入账为准。日期按北京时间自然日。未知规则版本留空，不推断。')]:
            writer.writerow([cell(value) for value in entry])
        fields = FIELDS[values['kind']]
        writer.writerow([LABELS.get(key,key) for key in fields])
        for row in rows:
            writer.writerow([cell(row.get(key)) for key in fields])
        content = '\ufeff'+output.getvalue()
        audit = dict(id=export_id, operator=user.username, role=user.role, department=user.department,
            created_at=clock, filters=values, count=len(rows), rule_versions=versions, rules=rules,
            sha256=hashlib.sha256(content.encode('utf-8')).hexdigest())
        # Fail the export if its audit cannot be persisted. No files or tokens
        # are stored in a shared download folder or public URL.
        with self.storage._lock, closing(self.storage._connect()) as conn:
            conn.execute('BEGIN IMMEDIATE')
            try:
                conn.execute('INSERT INTO records VALUES(?,?,?,?,?)', ('record_export', export_id,
                    json.dumps(audit, ensure_ascii=False), clock, 'created'))
                conn.commit()
            except BaseException:
                conn.rollback()
                raise
        return dict(export_id=export_id, count=len(rows), csv=content,
            filename='Winner-records-'+values['kind']+'-'+export_id[-12:]+'.csv',
            viewer=self.viewer(user), generated_at=clock, applied_filters=values)

    def history(self, query, user):
        require(user and user.role == '社长', '商品归档和完整变更历史仅社长可查', 403)
        require(set(query) <= {'product_id','page','size'}, '历史查询条件无效')
        require(all(isinstance(value,list) and len(value)==1 and isinstance(value[0],str) for value in query.values()), '历史查询条件不能重复')
        product_id = query.get('product_id',[''])[0]
        require(0 < len(product_id) <= 100, '请指定商品编号')
        page, size = self.paging({key:value[0] for key,value in query.items()})
        with self.storage._lock, closing(self.storage._connect()) as conn:
            conn.execute('BEGIN')
            found = conn.execute("SELECT payload FROM records WHERE object_type='mall_product' AND id=?", (product_id,)).fetchone()
            product = json.loads(found[0]) if found else None
            require(product and product.get('governance_version') == 'V2.2', '商品不存在', 404)
            changes = [json.loads(row[0]) for row in conn.execute("SELECT payload FROM records WHERE object_type='product_change'")]
            changes = [row for row in changes if row.get('product_id') == product_id]
        changes.sort(key=lambda row:(row.get('revision',1),row['created_at'],row['id']),reverse=True)
        return dict(items=changes[(page-1)*size:page*size], total=len(changes), page=page, size=size,
            restore_candidate=product if product.get('deleted_at') else None,
            product=dict(id=product_id, name=product.get('name',''), revision=product.get('revision',1),
                         deleted=bool(product.get('deleted_at'))), viewer=self.viewer(user),
            coverage='本功能启用后记录人工新增、编辑、下架、删除与恢复；库存预占与释放请核对订单。' if any(row['action']=='create' for row in changes)
                     else '此前历史未采集；只展示本功能启用后保存的人工变更，不重建历史差异。')
