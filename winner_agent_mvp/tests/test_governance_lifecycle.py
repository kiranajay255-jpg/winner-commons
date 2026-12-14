"""Prepared phase H cases. Execute later in a standalone process with synthetic data."""
from datetime import datetime, timedelta, timezone
import threading
import unittest
from unittest.mock import patch
from types import SimpleNamespace as User
import test_record_center as fixtures
from governance import GovernanceError
from expiry_worker import ExpiryWorker


class LifecycleTests(unittest.TestCase):
    setUp = fixtures.RecordTests.setUp
    record = fixtures.RecordTests.record
    product_data = fixtures.RecordTests.product_data

    def archived(self, **updates):
        product = self.g.save_product(self.product_data(**updates),self.president)
        return self.g.delete_product(dict(id=product['id'],expected_revision=1,reason='暂停测试奖励'),self.president)

    def restoration(self, product, **updates):
        data = dict(id=product['id'],expected_revision=product['revision'],expected_stock=product['stock'],confirmed=True,
            rule_id=self.rule['id'],expires_at=(datetime.now(timezone.utc)+timedelta(days=40)).isoformat(),
            eligibility='重新核验资格与排期',source='重新核验提供方',reason='测试恢复依据')
        data.update(updates)
        return data

    def successor(self, **updates):
        data = dict(title='测试制度',version='V2',category='通用治理',content='新版正文',source='模拟审核依据',
            supersedes=self.rule['id'],change_summary='测试变更摘要')
        data.update(updates)
        return self.g.save_rule(data,self.president)

    def expired_order(self, product, id='expired-order', **updates):
        data = dict(product_id=product['id'],member_id='member',department='技术',price=10,
            status='待审批',governance_version='V2.2',expires_at=(datetime.now(timezone.utc)-timedelta(hours=1)).isoformat())
        data.update(updates)
        self.record('mall_order',id,**data)
        current = self.storage.get('mall_product',product['id'])
        self.storage.update('mall_product',product['id'],{'stock':current['stock']-1})

    def test_restore_preserves_identity_limits_stock_procurement_and_old_order(self):
        product = self.archived()
        self.record('mall_order','old',product_id=product['id'],member_id='member',price=10,status='已完成',governance_version='V2.2')
        before = self.storage.get('mall_order','old')
        restored = self.g.restore_product(self.restoration(product),self.president)
        self.assertFalse(restored['active'])
        self.assertNotIn('deleted_at',restored)
        for key in ('id','price','stock','per_member_limit','budget_id','unit_cost_cents'):
            self.assertEqual(restored[key],product[key])
        self.assertEqual(restored['archive_history'][-1]['deletion_reason'],'暂停测试奖励')
        self.assertEqual(self.storage.get('mall_order','old'),before)
        self.assertEqual(self.storage.get_all('product_change')[-1]['action'],'restore')

    def test_restore_revision_and_stock_conflicts_leave_archive_unchanged(self):
        product = self.archived()
        for updates in ({'expected_revision':1},{'expected_stock':999}):
            with self.assertRaises(GovernanceError) as error:
                self.g.restore_product(self.restoration(product,**updates),self.president)
            self.assertEqual(error.exception.status,409)
        self.assertTrue(self.storage.get('mall_product',product['id'])['deleted_at'])

    def test_restore_requires_president_and_review_confirmation(self):
        product = self.archived()
        for user in (self.member,self.minister,self.vice):
            with self.assertRaises(GovernanceError):
                self.g.restore_product(self.restoration(product),user)
        with self.assertRaises(GovernanceError):
            self.g.restore_product(self.restoration(product,confirmed=False),self.president)

    def test_restore_rechecks_approved_physical_budget(self):
        budget = self.g.budget(dict(title='模拟经费',amount_cents=5000,source='模拟批准',evidence='测试凭证'),self.president)
        product = self.archived(reward_kind='physical',budget_id=budget['id'],unit_cost_cents=100,procurement_evidence='模拟采购')
        self.storage.update('mall_budget',budget['id'],{'status':'withdrawn'})
        with self.assertRaises(GovernanceError):
            self.g.restore_product(self.restoration(product),self.president)
        self.assertEqual(self.storage.get('mall_product',product['id'])['budget_committed_cents'],300)

    def test_restore_receipt_replay_does_not_repeat_history(self):
        product = self.archived()
        data = dict(self.restoration(product),operation_id='operation-restore-h-001')
        first = self.g.dispatch('mall/product/restore',data,self.president)
        second = self.g.dispatch('mall/product/restore',data,self.president)
        self.assertEqual(first,second)
        self.assertEqual(sum(r['action']=='restore' for r in self.storage.get_all('product_change')),1)

    def test_future_rule_preserves_current_until_scheduled_time(self):
        start = datetime.now(timezone.utc)+timedelta(days=2)
        draft = self.successor(planned_effective_at=start.isoformat())
        published = self.g.publish_rule(dict(id=draft['id'],confirmed=True),self.president)
        with self.g.transaction() as conn:
            root = self.g.get(conn,'governance_rule',self.rule['id'])
            self.assertEqual(self.g.rule_state(conn,root),'current')
            self.assertEqual(self.g.rule_state(conn,published),'scheduled')
            self.assertEqual(self.g.rule_state(conn,root,clock=start+timedelta(seconds=1)),'superseded')
            with self.assertRaises(GovernanceError): self.g.rule(conn,published['id'],new_use=True)

    def test_old_rule_no_longer_accepts_new_use_but_acknowledgement_remains(self):
        self.g.acknowledge({'id':self.rule['id']},self.member)
        draft = self.successor()
        new = self.g.publish_rule(dict(id=draft['id'],confirmed=True),self.president)
        with self.g.transaction() as conn:
            self.assertEqual(self.g.rule(conn,self.rule['id'])['version'],'V1')
            with self.assertRaises(GovernanceError): self.g.rule(conn,self.rule['id'],new_use=True)
            self.assertEqual(self.g.rule(conn,new['id'],new_use=True)['version'],'V2')
        rules = {r['id']:r for r in self.g.rules(self.member)}
        self.assertIsNotNone(rules[self.rule['id']]['acknowledgement'])
        self.assertIsNone(rules[new['id']]['acknowledgement'])

    def test_existing_point_request_can_finish_using_original_rule(self):
        p2 = User(username='p2',role='社长',department='')
        self.g.auth.users[p2.username] = p2
        request = self.g.propose(dict(member_id='member',kind='工作积分',amount=1,impact='余额与贡献',T=1,U=1,N=1,
            rule_id=self.rule['id'],source='测试任务',evidence='模拟验收',reason='模拟申请',request_key='old-rule-test'),self.member)
        draft = self.successor()
        self.g.publish_rule(dict(id=draft['id'],confirmed=True),self.president)
        self.g.vote(dict(id=request['id'],choice='agree',reason='核对旧申请'),self.president)
        result = self.g.vote(dict(id=request['id'],choice='agree',reason='核对旧申请'),p2)
        self.assertEqual((result['status'],result['rule_version']),('approved','V1'))

    def test_rule_scope_and_published_fork_are_rejected(self):
        with self.assertRaises(GovernanceError): self.successor(scope='另一个范围')
        first, fork = self.successor(), self.successor(version='V3')
        self.g.publish_rule(dict(id=first['id'],confirmed=True),self.president)
        with self.assertRaises(GovernanceError):
            self.g.publish_rule(dict(id=fork['id'],confirmed=True),self.president)

    def test_legacy_draft_without_new_metadata_can_publish(self):
        self.record('governance_rule','legacy-draft',status='draft',title='旧草稿',version='V1',category='通用治理',content='测试',source='测试')
        published = self.g.publish_rule(dict(id='legacy-draft',confirmed=True),self.president)
        self.assertEqual(published['family_id'],'legacy-draft')

    def test_expiry_repeated_execution_releases_inventory_only_once(self):
        product = self.g.save_product(self.product_data(),self.president)
        self.expired_order(product)
        first, second = self.g.expire_due(), self.g.expire_due()
        self.assertEqual((first['orders']['changed'],second['orders']['changed']),(1,0))
        self.assertEqual(self.storage.get('mall_product',product['id'])['stock'],3)
        self.assertEqual(self.storage.get('mall_order','expired-order')['status'],'已过期')
        with self.g.transaction() as conn: self.assertEqual(self.g.blob(conn,'point_logs',[]),[])

    def test_malformed_deadlines_are_reported_without_blocking_valid_rows(self):
        product = self.g.save_product(self.product_data(),self.president)
        self.expired_order(product)
        self.expired_order(product,'invalid-order',expires_at='invalid')
        result = self.g.expire_due()
        self.assertEqual(result['orders']['changed'],1)
        self.assertEqual(result['outcome'],'partial')
        self.assertEqual(result['orders']['errors'],['invalid-order:期限异常'])
        self.assertEqual(self.storage.get('mall_order','invalid-order')['status'],'待审批')

    def test_requests_and_restrictions_expire_without_approval(self):
        past = (datetime.now(timezone.utc)-timedelta(hours=1)).isoformat()
        self.record('point_request','expired-points',status='pending',expires_at=past)
        self.record('member_restriction','restriction',status='active',member_id='member',scope='mall',expires_at=past)
        result = self.g.expire_due()
        self.assertEqual((result['requests']['changed'],result['restrictions']['changed']),(1,1))
        self.assertEqual(self.storage.get('point_request','expired-points')['status'],'expired')
        self.assertEqual(self.storage.get('member_restriction','restriction')['status'],'expired')

    def test_global_maintenance_status_and_manual_run_roles(self):
        with self.assertRaises(GovernanceError): self.g.maintenance_status(self.member)
        self.g.maintenance_status(self.vice)
        with self.assertRaises(GovernanceError): self.g.run_maintenance({},self.vice)
        self.assertEqual(self.g.run_maintenance({},self.president)['operator'],'president')

    def test_worker_failure_rolls_back_release_and_saves_failure_status(self):
        product = self.g.save_product(self.product_data(),self.president)
        self.expired_order(product)
        original = self.g.release
        def failing(conn,order):
            original(conn,order)
            raise RuntimeError('模拟写入中断')
        with patch.object(self.g,'release',side_effect=failing):
            self.assertIsNone(ExpiryWorker(self.g).tick())
        self.assertEqual(self.storage.get('mall_product',product['id'])['stock'],2)
        self.assertEqual(self.storage.get('mall_order','expired-order')['status'],'待审批')
        self.assertEqual(self.g.maintenance_status(self.president)['last_result']['outcome'],'failed')

    def test_worker_stops_and_joins_without_waiting_full_interval(self):
        checked = threading.Event()
        original = self.g.expire_due
        def tick():
            result = original()
            checked.set()
            return result
        worker = ExpiryWorker(self.g,interval=3600)
        with patch.object(self.g,'expire_due',side_effect=tick):
            try:
                worker.start()
                self.assertTrue(checked.wait(3))
            finally:
                worker.stop()
        self.assertFalse(worker.thread.is_alive())
        self.assertFalse(self.g._maintenance_active)


if __name__=='__main__':
    unittest.main()
