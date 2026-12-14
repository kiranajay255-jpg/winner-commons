from fixture_secret import PASSWORD
"""Commit/receipt atomicity and recovery after a real dropped HTTP response."""
import concurrent.futures
import http.client
import json
import socket
import unittest
from unittest.mock import patch
import test_governance_v22 as fixtures
from governance import Governance,GovernanceError
from core.storage import Storage


class ReceiptTests(unittest.TestCase):
    setUp=fixtures.GovernanceTests.setUp
    tearDown=fixtures.GovernanceTests.tearDown
    product=fixtures.GovernanceTests.product
    proposal=fixtures.GovernanceTests.proposal
    wallet=fixtures.GovernanceTests.wallet

    def budget(self,**updates):
        data=dict(title='测试经费',amount_cents=1000,source='模拟批准',evidence='模拟证据',operation_id='operation-budget-001')
        data.update(updates)
        return data

    def test_concurrent_same_operation_and_restart_execute_once(self):
        data=self.budget()
        with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool:
            rows=list(pool.map(lambda _:self.g.dispatch('mall/budget',data,self.p[0]),range(6)))
        self.assertEqual(len({r['id'] for r in rows}),1)
        reopened=Governance(Storage(self.directory.name),self.auth)
        receipt=reopened.operation_result(data['operation_id'],self.p[0])
        self.assertTrue(receipt['found']);self.assertTrue(receipt['response']['success'])
        self.assertEqual(reopened.dispatch('mall/budget',data,self.p[0])['id'],rows[0]['id'])
        with reopened.transaction() as c:self.assertEqual(len(reopened.rows(c,'mall_budget')),1)

    def test_token_rotation_does_not_change_fingerprint_or_store_token(self):
        data=self.budget(token='sensitive-first-token',_auth_role='社长',operator='p0')
        row=self.g.dispatch('mall/budget',data,self.p[0])
        second=self.g.dispatch('mall/budget',dict(data,token='sensitive-new-token'),self.p[0])
        self.assertEqual(row['id'],second['id'])
        with self.g.transaction() as c:
            raw=json.dumps(self.g.rows(c,'governance_operation'),ensure_ascii=False)
            self.assertNotIn('sensitive-first-token',raw);self.assertNotIn('sensitive-new-token',raw)

    def test_changed_content_or_route_rejected_and_owner_isolated(self):
        data=self.budget();self.g.dispatch('mall/budget',data,self.p[0])
        for action,payload in [('mall/budget',dict(data,amount_cents=2000)),('rule/create',data)]:
            with self.assertRaises(GovernanceError) as error:self.g.dispatch(action,payload,self.p[0])
            self.assertEqual(error.exception.status,409)
        self.assertFalse(self.g.operation_result(data['operation_id'],self.member)['found'])
        self.assertEqual(self.g.operation_results(self.member),[])
        self.p[0].role='成员'
        with self.assertRaises(GovernanceError) as error:self.g.operation_result(data['operation_id'],self.p[0])
        self.assertEqual(error.exception.status,403)

    def test_business_failure_receipt_is_durable_and_partial_writes_rollback(self):
        def fail(*_):
            with self.g.transaction() as c:self.g.apply(c,'member',10,10,'simulated',self.p[0])
            raise GovernanceError('模拟验收失败',409)
        with patch.object(self.g,'_dispatch',side_effect=fail):
            with self.assertRaises(GovernanceError):self.g.dispatch('mall/budget',self.budget(),self.p[0])
        self.assertEqual(self.wallet()['balance'],100)
        receipt=self.g.operation_result('operation-budget-001',self.p[0])
        self.assertEqual(receipt['http_status'],409)
        self.assertFalse(receipt['response']['success'])
        with self.assertRaises(GovernanceError):self.g.dispatch('mall/budget',self.budget(),self.p[0])
        with self.g.transaction() as c:self.assertEqual(self.g.rows(c,'mall_budget'),[])

    def test_receipt_write_failure_rolls_back_business_then_same_id_can_retry(self):
        original=self.g.put
        def fail(c,kind,row):
            if kind=='governance_operation':raise RuntimeError('simulated disk failure')
            return original(c,kind,row)
        with patch.object(self.g,'put',side_effect=fail):
            with self.assertRaises(RuntimeError):self.g.dispatch('mall/budget',self.budget(),self.p[0])
        with self.g.transaction() as c:self.assertEqual(self.g.rows(c,'mall_budget'),[])
        self.assertFalse(self.g.operation_result('operation-budget-001',self.p[0])['found'])
        self.assertTrue(self.g.dispatch('mall/budget',self.budget(),self.p[0])['id'])

    def test_order_lifecycle_replays_do_not_repeat_stock_or_money(self):
        p=self.product()
        data=dict(product_id=p['id'],request_key='same-order-request',operation_id='operation-create-order')
        o=self.g.dispatch('mall/create',data,self.member)
        self.assertEqual(self.g.dispatch('mall/create',data,self.member)['id'],o['id'])
        self.assertEqual(self.wallet()['frozen'],20)
        actions=[]
        for action,user in [('approve',self.p[0]),('deliver',self.p[0]),('refund',self.p[1])]:
            payload=dict(id=o['id'],action=action,reason='模拟实际凭据',operation_id='operation-order-'+action)
            result=self.g.dispatch('mall/action',payload,user)
            self.assertEqual(self.g.dispatch('mall/action',payload,user)['status'],result['status'])
            actions.append((payload,user))
        self.g.dispatch('mall/action',*actions[0])
        self.assertEqual((self.wallet()['balance'],self.wallet()['total_earned'],self.wallet()['frozen']),(100,100,0))
        with self.g.transaction() as c:
            self.assertEqual(self.g.get(c,'mall_product',p['id'])['stock'],1)
            self.assertEqual(len(self.g.blob(c,'point_logs',[])),3)

    def test_last_vote_replay_posts_points_once(self):
        r=self.proposal()
        for index,user in enumerate(self.p[:3]):
            data=dict(id=r['id'],choice='agree',reason='已核对模拟材料',operation_id=f'operation-vote-{index:04}')
            result=self.g.dispatch('points/vote',data,user)
        self.assertEqual(result['status'],'approved')
        self.assertEqual(self.g.dispatch('points/vote',data,user)['log_id'],result['log_id'])
        self.assertEqual(self.wallet()['balance'],112)
        with self.g.transaction() as c:self.assertEqual(len(self.g.blob(c,'point_logs',[])),2)

    def test_stale_product_edit_has_confirmed_failure_receipt(self):
        p=self.product()
        edited=self.g.update_product(dict(p,price=30,expected_revision=1,expected_stock=1,reason='先到的修改'),self.p[0])
        stale=dict(p,price=25,expected_revision=1,expected_stock=1,reason='过期表单',operation_id='operation-stale-edit')
        for _ in range(2):
            with self.assertRaises(GovernanceError) as error:self.g.dispatch('mall/product/update',stale,self.p[0])
            self.assertEqual(error.exception.status,409)
        receipt=self.g.operation_result(stale['operation_id'],self.p[0])
        self.assertFalse(receipt['response']['success']);self.assertEqual(receipt['http_status'],409)
        with self.g.transaction() as c:self.assertEqual(self.g.get(c,'mall_product',p['id'])['price'],edited['price'])

    def test_recent_receipts_are_owner_scoped_and_ordered(self):
        for n in range(22):self.g.dispatch('mall/budget',self.budget(operation_id=f'operation-owner-{n:04}'),self.p[0])
        for n in range(22):self.g.dispatch('mall/budget',self.budget(operation_id=f'operation-other-{n:04}'),self.p[1])
        rows=self.g.operation_results(self.p[0])
        self.assertEqual(len(rows),20)
        self.assertEqual(rows[0]['operation_id'],'operation-owner-0021')
        self.assertTrue(all(r['operation_id'].startswith('operation-owner-') for r in rows))
        self.p[0].created_at='recreated-account'
        with self.assertRaises(GovernanceError):self.g.operation_result('operation-owner-0021',self.p[0])


class ReceiptHTTPTests(unittest.TestCase):
    setUpClass=classmethod(fixtures.HTTPTests.setUpClass.__func__)
    tearDownClass=classmethod(fixtures.HTTPTests.tearDownClass.__func__)
    call=classmethod(fixtures.HTTPTests.call.__func__)

    def test_commit_then_drop_response_recover_without_duplicate(self):
        server=fixtures.web_server
        operation='http-operation-drop-001'
        payload=dict(title='丢失响应测试规则',version='模拟1',content='仅用于回执恢复',source='隔离HTTP测试',category='通用治理',operation_id=operation)
        original=server.AgentHandler._send_json
        def drop(handler,data,status=200):
            if handler.command=='POST' and handler.path=='/api/governance/rule/create':
                try:handler.connection.shutdown(socket.SHUT_RDWR)
                except OSError:pass
                handler.connection.close()
                raise BrokenPipeError('simulated response lost after commit')
            return original(handler,data,status)
        with patch.object(server.AgentHandler,'_send_json',drop):
            with self.assertRaises((OSError,http.client.RemoteDisconnected)):
                self.call('/api/governance/rule/create',payload,self.admin)
        status,receipt=self.call('/api/governance/operation-result?operation_id='+operation,token=self.admin)
        self.assertEqual(status,200);self.assertTrue(receipt['data']['found'])
        id=receipt['data']['response']['data']['id']
        new_token=self.call('/api/auth/login',dict(username='admin',password=PASSWORD))[1]['token']
        self.assertEqual(self.call('/api/governance/rule/create',payload,new_token)[1]['data']['id'],id)
        self.assertFalse(self.call('/api/governance/operation-result?operation_id='+operation,token=self.member)[1]['data']['found'])
        self.assertEqual(self.call('/api/governance/operation-result?operation_id='+operation)[0],401)
        rows=server.storage.get_all('governance_rule')
        self.assertEqual(sum(r['title']==payload['title'] for r in rows),1)


if __name__=='__main__':unittest.main(verbosity=2)
