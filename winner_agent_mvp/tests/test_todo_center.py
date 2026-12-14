from fixture_secret import PASSWORD
"""Deferred V2.3-F checks. All records and accounts are synthetic and isolated."""
import json
import os
from pathlib import Path
import sys
import tempfile
from datetime import datetime, timedelta, timezone
from types import SimpleNamespace as User
import unittest
from unittest.mock import patch

APP = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(APP))
BOOT = tempfile.TemporaryDirectory(prefix='winner-todo-import-')
os.environ['WINNER_AGENT_DATA_DIR'] = BOOT.name
os.environ['WINNER_ADMIN_INITIAL_PASSWORD'] = PASSWORD
from core.storage import Storage
from core.v16 import KnowledgeService
from todo_center import TodoCenter, TodoError


class TodoTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix='winner-todo-records-')
        self.storage = Storage(self.directory.name)
        self.scope = patch('core.v16.storage', self.storage)
        self.scope.start()
        self.addCleanup(self.scope.stop)
        self.addCleanup(self.directory.cleanup)
        self.center = TodoCenter(self.storage, KnowledgeService())
        self.member = User(username='member', role='成员', department='技术')
        self.president = User(username='president', role='社长', department='')
        self.minister = User(username='minister', role='部长', department='技术')
        self.due = (datetime.now(timezone.utc) + timedelta(hours=12)).isoformat()

    def record(self, kind, id, **values):
        value = dict(id=id, created_at='2026-10-25T10:00:00+08:00', **values)
        self.storage.add_record(kind, value)
        return value

    def point(self, id='points', **values):
        row = dict(member_id='member', applicant='member', status='pending', amount=10,
                   electorate=['president', 'p2'], votes=[], expires_at=self.due, source='任务验收')
        row.update(values)
        return self.record('point_request', id, **row)

    def order(self, id='order', **values):
        row = dict(member_id='member', department='技术', governance_version='V2.2',
                   status='待审批', product_name='培训机会', expires_at=self.due)
        row.update(values)
        return self.record('mall_order', id, **row)

    def asset(self, id='asset', **values):
        row = dict(owner='member', status='待审核', title='技术资料', metadata={'department':'技术'})
        row.update(values)
        return self.record('knowledge_asset', id, **row)

    def test_fixed_electorate_and_already_voted(self):
        self.point()
        self.point('voted', member_id='other', applicant='other', votes=[{'username':'president'}])
        self.point('outside', member_id='other', applicant='other', electorate=['p2','p3'])
        self.assertEqual([r['record_id'] for r in self.center.list(self.president)['items']], ['points'])
        self.assertEqual(self.center.list(self.member)['summary']['waiting'], 1)
        self.assertEqual(self.center.list(self.member)['summary']['action'], 0)

    def test_order_self_review_department_and_receipt_confirmation(self):
        self.order()
        self.order('foreign', department='运营', member_id='other')
        self.order('self', member_id='minister')
        self.order('receipt', status='待确认')
        self.order('legacy', governance_version='V1.9')
        tasks = self.center.list(self.minister)
        self.assertEqual(tasks['summary']['action'], 1)
        self.assertEqual(tasks['summary']['waiting'], 1)
        self.assertNotIn('foreign', [r['record_id'] for r in tasks['items']])
        receipt = next(r for r in self.center.list(self.member)['items'] if r['record_id']=='receipt')
        self.assertEqual(receipt['scope'], 'action')
        self.assertEqual(receipt['due_at'], '')

    def test_confidential_titles_and_feedback_counts_are_filtered(self):
        self.asset('secret', title='绝不应泄露的标题', metadata={'confidentiality':'保密','allowed_members':['member']})
        self.record('knowledge_feedback', 'secret-feedback', asset_id='secret', owner='member', status='待处理', comment='保密证据')
        result = self.center.list(self.president)
        self.assertEqual(result['summary']['total'], 0)
        self.assertNotIn('绝不应泄露的标题', json.dumps(result, ensure_ascii=False))
        self.assertEqual(self.center.list(self.member)['summary']['waiting'], 2)

    def test_knowledge_review_requires_minister_department(self):
        self.asset()
        self.asset('general', metadata={})
        self.assertEqual(self.center.list(self.minister)['summary']['action'], 1)
        self.assertEqual(self.center.list(self.president)['summary']['action'], 2)
        self.assertEqual(self.center.list(self.member)['summary']['waiting'], 2)

    def test_completed_records_and_missing_assets_do_not_remain(self):
        self.point(status='approved')
        self.order(status='已完成')
        self.asset(status='已归档')
        self.record('knowledge_feedback', 'resolved', asset_id='asset', owner='member', status='已处理')
        self.record('knowledge_feedback', 'missing', asset_id='missing', owner='member', status='待处理')
        self.assertEqual(self.center.list(self.member)['summary']['total'], 0)

    def test_expiry_invalid_deadline_and_read_only_projection(self):
        self.point(expires_at=(datetime.now(timezone.utc)-timedelta(hours=1)).isoformat())
        self.order(expires_at='invalid-date')
        before = {k:self.storage.get_all(k) for k in ('point_request','mall_order','mall_product')}
        for _ in range(2):
            result = self.center.list(self.president)
            self.assertEqual(result['summary']['action'], 0)
            self.assertEqual(result['summary']['blocked'], 2)
        self.assertEqual(before, {k:self.storage.get_all(k) for k in before})

    def test_filter_pagination_and_summary_use_personal_scope(self):
        for number in range(23):
            self.point(str(number))
        self.order()
        result = self.center.list(self.president, {'kind':['points'],'scope':['action'],'page':['2'],'size':['20']})
        self.assertEqual((len(result['items']), result['total'], result['summary']['total']), (3,23,24))
        self.assertEqual(result['summary']['due_soon'], 24)
        self.assertEqual(result['summary']['kinds']['orders'], 1)

    def test_invalid_query_and_missing_user(self):
        for query in ({'kind':['secret']},{'scope':['admin']},{'page':['0']},{'size':['101']},{'page':['bad']}):
            with self.assertRaises(TodoError):
                self.center.list(self.member, query)
        with self.assertRaises(TodoError):
            self.center.list(None)


if __name__ == '__main__':
    unittest.main()
