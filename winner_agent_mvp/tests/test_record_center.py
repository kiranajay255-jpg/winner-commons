from fixture_secret import PASSWORD
"""Phase G checks prepared for deferred execution; isolated synthetic records only."""
from contextlib import closing
from datetime import datetime, timedelta, timezone
import csv
import hashlib
import io
import json
import os
from pathlib import Path
import sys
import tempfile
from types import SimpleNamespace as User
import unittest
from unittest.mock import patch

APP = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(APP))
BOOT = tempfile.TemporaryDirectory(prefix='winner-record-import-')
os.environ['WINNER_AGENT_DATA_DIR'] = BOOT.name
os.environ['WINNER_ADMIN_INITIAL_PASSWORD'] = PASSWORD
from core.storage import Storage
from governance import Governance, GovernanceError
from record_center import RecordCenter, cell


class RecordTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory(prefix='winner-record-tests-')
        self.addCleanup(directory.cleanup)
        self.storage = Storage(directory.name)
        self.center = RecordCenter(self.storage)
        self.member = User(username='member', role='成员', department='技术')
        self.president = User(username='president', role='社长', department='')
        self.vice = User(username='vice', role='副社长', department='')
        self.minister = User(username='minister', role='部长', department='技术')
        self.g = Governance(self.storage, User(users={u.username:u for u in (self.member,self.president,self.vice,self.minister)}))
        self.rule = self.g.save_rule(dict(title='隔离规则',version='V1',category='通用治理',content='模拟正文',source='模拟制度来源'), self.president)
        self.g.publish_rule(dict(id=self.rule['id'],confirmed=True), self.president)

    def record(self, kind, id, **values):
        self.storage.add_record(kind, dict(id=id, **values))

    def point(self, id='point-one', **values):
        row = dict(member_id='member',applicant='member',amount=5,status='approved',source='任务验收',
                   created_at='2026-10-25T10:00:00+08:00',rule_id=self.rule['id'],rule_version='V1')
        row.update(values)
        self.record('point_request', id, **row)

    def product_data(self, **values):
        row = dict(name='培训机会',description='测试奖励',rule_id=self.rule['id'],eligibility='准备材料',source='模拟提供方',
            resource_type='培训',price=10,stock=3,per_member_limit=1,reward_kind='virtual',opportunity_only=True,active=True,
            expires_at=(datetime.now(timezone.utc)+timedelta(days=30)).isoformat())
        row.update(values)
        return row

    def edit(self, product, **values):
        return self.g.update_product(dict(product, expected_revision=product.get('revision',1),
            expected_stock=product['stock'],reason='测试核验后修改',**values), self.president)

    def query(self, kind='points', user=None, **values):
        return self.center.list({key:[str(value)] for key,value in dict(kind=kind,**values).items()}, user or self.member)

    def test_member_scope_precedes_filter_and_pagination(self):
        self.point()
        self.point('point-other',member_id='other',applicant='other',source='不应泄露')
        self.assertEqual(self.query()['total'], 1)
        self.assertEqual(self.query(member='other')['total'], 0)
        self.assertEqual(self.query(user=self.vice)['total'], 2)
        self.assertNotIn('不应泄露', json.dumps(self.query(),ensure_ascii=False))

    def test_vote_visibility_comes_from_parent_request(self):
        self.point()
        self.point('point-other',member_id='other',applicant='other')
        for id in ('point-one','point-other'):
            self.record('point_vote',id+':president',request_id=id,username='president',choice='agree',reason='测试理由',created_at='2026-10-25T11:00:00+08:00')
        result = self.query('votes')
        self.assertEqual(result['total'],1)
        self.assertEqual(result['items'][0]['request_id'],'point-one')
        self.assertEqual(result['items'][0]['rule_version'],'V1')

    def test_minister_orders_stay_within_department_or_own(self):
        for id,member,department in [('tech','other','技术'),('outside','other','运营'),('own','minister','运营')]:
            self.record('mall_order',id,member_id=member,department=department,status='已完成')
        self.assertEqual(self.query('orders',self.minister)['total'],2)
        self.minister.department=''
        self.assertEqual(self.query('orders',self.minister)['total'],1)
        self.assertEqual(self.query('orders',self.member)['total'],0)

    def test_beijing_date_bounds_and_page_filter(self):
        self.point('before',created_at='2026-10-24T15:59:59+00:00')
        self.point('start',created_at='2026-10-24T16:00:00+00:00')
        self.point('end',created_at='2026-10-25T15:59:59+00:00')
        self.point('after',created_at='2026-10-25T16:00:00+00:00')
        self.point('unknown',created_at='')
        result = self.query(**{'from':'2026-10-25','to':'2026-10-25','page':2,'size':1})
        self.assertEqual(result['total'],2)
        self.assertEqual(result['items'][0]['record_id'],'start')
        self.assertEqual(self.query()['total'],5)

    def test_ledger_preserves_known_rule_and_only_own_rows(self):
        self.point()
        with self.g.transaction() as conn:
            self.g.set_blob(conn,'point_logs',[
                dict(log_id='log1',member_id='member',source='point-one',amount=5),
                dict(log_id='log2',member_id='member',source='legacy',amount=2,rule_id='old-rule',rule_version='V0'),
                dict(log_id='log3',member_id='other',amount=999)])
        result = self.query('ledger')
        self.assertEqual(result['total'],2)
        self.assertEqual({r['rule_version'] for r in result['items']},{'V0','V1'})

    def test_csv_export_audit_rules_hash_and_formula_neutralisation(self):
        self.point(reason=' =HYPERLINK("test")',amount=-5)
        exported = self.center.export({'filters':{'kind':'points'}},self.member)
        self.assertTrue(exported['csv'].startswith('\ufeff'))
        rows = list(csv.reader(io.StringIO(exported['csv'].lstrip('\ufeff'))))
        self.assertIn("' =HYPERLINK(\"test\")",rows[-1])
        self.assertIn('-5',rows[-1])
        audit = self.storage.get('record_export',exported['export_id'])
        self.assertEqual((audit['operator'],audit['count'],audit['rule_versions']),('member',1,['V1']))
        self.assertEqual(audit['sha256'],hashlib.sha256(exported['csv'].encode('utf-8')).hexdigest())
        for formula in ('=x',' +x','-x','@x','\ttext','\rtext','\ntext'):
            self.assertTrue(cell(formula).startswith("'"))
        self.assertEqual(cell(-5),-5)

    def test_invalid_filters_do_not_export(self):
        for query in ({'kind':['invalid']},{'kind':['points'],'page':['0']},{'status':['a','b']},
                      {'from':['2026-02-30']},{'from':['2026-10-26'],'to':['2026-10-25']},{'size':['1000']}):
            with self.assertRaises(GovernanceError):
                self.center.list(query,self.member)
        with self.assertRaises(GovernanceError):
            self.center.export({'filters':{'kind':123}},self.member)
        self.assertEqual(self.storage.get_all('record_export'),[])

    def test_export_over_limit_is_not_silently_truncated(self):
        with patch.object(self.center,'select',return_value=[{}]*5001):
            with self.assertRaises(GovernanceError) as error:
                self.center.export({'filters':{'kind':'points'}},self.member)
        self.assertEqual(error.exception.status,413)
        self.assertEqual(self.storage.get_all('record_export'),[])

    def test_product_create_edit_deactivate_delete_snapshots(self):
        product = self.g.save_product(self.product_data(),self.president)
        edited = self.edit(product,price=12)
        inactive = self.g.deactivate(dict(id=product['id'],reason='测试暂停'),self.president)
        deleted = self.g.delete_product(dict(id=product['id'],expected_revision=inactive['revision'],reason='测试删除'),self.president)
        history = self.center.history({'product_id':[product['id']]},self.president)
        self.assertEqual([r['action'] for r in history['items']],['delete','deactivate','edit','create'])
        change = next(row for row in history['items'] if row['action']=='edit')
        self.assertEqual(change['changes']['price'],{'before':10,'after':12})
        self.assertEqual(change['before']['price'],10)
        self.assertEqual(change['after']['price'],12)
        self.assertEqual(self.query('products',self.president,status='已删除')['total'],1)
        self.g.delete_product(dict(id=product['id'],expected_revision=deleted['revision'],reason='重复删除'),self.president)
        self.assertEqual(len(self.storage.get_all('product_change')),4)
        self.assertEqual(edited['price'],12)

    def test_history_failure_rolls_back_product_change(self):
        product = self.g.save_product(self.product_data(),self.president)
        original = self.g.put
        def failing(conn,kind,row):
            if kind=='product_change':
                raise RuntimeError('模拟历史写盘失败')
            return original(conn,kind,row)
        with patch.object(self.g,'put',side_effect=failing):
            with self.assertRaises(RuntimeError):
                self.edit(product,price=99)
        self.assertEqual(self.storage.get('mall_product',product['id'])['price'],10)
        self.assertEqual(len(self.storage.get_all('product_change')),1)

    def test_receipt_replay_has_one_product_and_one_history_event(self):
        data = dict(self.product_data(),operation_id='operation-product-g-001')
        first = self.g.dispatch('mall/product',data,self.president)
        second = self.g.dispatch('mall/product',data,self.president)
        self.assertEqual(first['id'],second['id'])
        self.assertEqual(len(self.storage.get_all('product_change')),1)
        self.assertEqual(len(self.storage.get_all('mall_product')),1)

    def test_stale_edit_and_current_product_do_not_rewrite_old_order(self):
        product = self.g.save_product(self.product_data(),self.president)
        order = dict(id='old-order',member_id='member',product_id=product['id'],product_name=product['name'],price=10,status='已完成',governance_version='V2.2')
        self.storage.add_record('mall_order',order)
        before = self.storage.get('mall_order','old-order')
        self.edit(product,price=12)
        with self.assertRaises(GovernanceError):
            self.edit(product,price=13)
        self.assertEqual(self.storage.get('mall_order','old-order'),before)
        self.assertEqual(len(self.storage.get_all('product_change')),2)

    def test_historical_gaps_are_explicit_and_history_is_president_only(self):
        self.record('mall_product','legacy',name='旧商品',governance_version='V2.2',active=False)
        history = self.center.history({'product_id':['legacy']},self.president)
        self.assertIn('此前历史未采集',history['coverage'])
        self.assertEqual(history['total'],0)
        for user in (self.member,self.minister,self.vice):
            with self.assertRaises(GovernanceError) as error:
                self.center.history({'product_id':['legacy']},user)
            self.assertEqual(error.exception.status,403)
            with self.assertRaises(GovernanceError):
                self.query('products',user)


if __name__=='__main__':
    unittest.main()
