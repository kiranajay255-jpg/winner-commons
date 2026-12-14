from fixture_secret import PASSWORD
"""Transaction, permission, migration and HTTP regression for V2.2 phases 2–4."""
import concurrent.futures
import json
import os
from pathlib import Path
import sys
import tempfile
import threading
import unittest
from types import SimpleNamespace as User
from datetime import datetime, timedelta, timezone
from urllib.request import Request, urlopen
from urllib.error import HTTPError
from unittest.mock import patch
from http.server import ThreadingHTTPServer

APP = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(APP))
DATA = tempfile.TemporaryDirectory(prefix='winner-governance-tests-')
os.environ.update(WINNER_AGENT_DATA_DIR=DATA.name, WINNER_ADMIN_INITIAL_PASSWORD=PASSWORD, WINNER_AGENT_CONFIG_DIR=str(APP/'config'), WINNER_AGENT_WEB_DIR=str(APP/'v2.0'))
from core.storage import Storage, storage
from core.v16 import knowledge_service
from governance import Governance, GovernanceError
import web_server


class GovernanceTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.storage = Storage(self.directory.name)
        users = [User(username=f'p{i}', role='社长', department='技术') for i in range(4)]
        users += [User(username='member', role='成员', department='技术'), User(username='minister', role='部长', department='技术')]
        self.auth = User(users={u.username: u for u in users})
        self.g = Governance(self.storage, self.auth)
        self.member = self.auth.users['member']
        self.p = users[:4]
        self.rule = self.g.save_rule(dict(title='测试规则', version='V1', content='隔离测试依据', source='测试验收', category='通用治理'), self.p[0])
        self.g.publish_rule(dict(id=self.rule['id'], confirmed=True), self.p[0])
        with self.g.transaction() as c:
            self.g.set_blob(c, 'point_accounts', {'member':dict(member_id='member',member_name='测试成员', balance=100,total_earned=100,level=2)})
            self.g.set_blob(c, 'point_logs', [dict(log_id='legacy',member_id='member',amount=100,status='confirmed')])
        self.g.acknowledge({'id': self.rule['id']}, self.member)

    def tearDown(self): self.directory.cleanup()

    def proposal(self, **updates):
        data = dict(member_id='member',amount=12,kind='工作积分',impact='余额与贡献',T=3,U=2,N=2,rule_id=self.rule['id'],source='任务-1',evidence='交付物和验收',reason='已完成工作',request_key='request-1')
        data.update(updates)
        return self.g.propose(data, self.member)

    def vote(self, row, p, choice='agree'):
        return self.g.vote(dict(id=row['id'],choice=choice,reason='已核对依据与事实'), p)

    def product(self, **updates):
        data=dict(name='培训评估机会',description='隔离测试',rule_id=self.rule['id'],eligibility='需培训准备',source='测试组织',resource_type='培训',price=20,stock=1,per_member_limit=1,reward_kind='virtual',opportunity_only=True,active=True,expires_at=(datetime.now(timezone.utc)+timedelta(days=20)).isoformat())
        data.update(updates)
        return self.g.save_product(data, self.p[0])

    def wallet(self):
        with self.g.transaction() as c: return self.g.wallet(c, 'member')

    def action(self, o, action, user=None): return self.g.order_action(dict(id=o['id'],action=action,reason='真实测试凭证'),user or self.p[0])

    def edit(self, p, **updates):
        data=dict(p, expected_revision=p.get('revision',1), expected_stock=p['stock'], reason='修改真实提供条件')
        data.update(updates)
        return self.g.update_product(data, self.p[0])

    def test_product_edit_preserves_order_snapshot_and_rejects_stale_inventory(self):
        p=self.product(stock=3)
        o=self.g.create_order(dict(product_id=p['id'],request_key='edit-order'),self.member)
        with self.assertRaises(GovernanceError) as error: self.edit(p,price=30)
        self.assertEqual(error.exception.status,409)
        p=self.g.products(self.p[0])[0]
        edited=self.edit(p,name='新名称',price=30,eligibility='新资格',stock=4)
        self.assertEqual(edited['revision'],2)
        with self.g.transaction() as c:
            saved=self.g.get(c,'mall_order',o['id'])
            self.assertEqual((saved['price'],saved['product_name'],saved['eligibility']),(20,'培训评估机会','需培训准备'))
        self.assertEqual(self.wallet()['frozen'],20)
        with self.assertRaises(GovernanceError): self.edit(p,price=40)
        self.assertEqual(self.action(o,'cancel',self.member)['status'],'已取消')
        self.assertEqual(self.g.products(self.p[0])[0]['stock'],5)

    def test_product_delete_hides_without_losing_order_or_refund(self):
        p=self.product(stock=2)
        o=self.g.create_order(dict(product_id=p['id'],request_key='delete-order'),self.member)
        deleted=self.g.delete_product(dict(id=p['id'],expected_revision=1,reason='活动停止新报名'),self.p[0])
        self.assertTrue(deleted['deleted_at'])
        self.assertEqual(self.g.products(self.p[0]),[])
        self.assertEqual(self.g.products(self.member),[])
        with self.assertRaises(GovernanceError): self.g.create_order(dict(product_id=p['id'],request_key='another'),self.member)
        with self.assertRaises(GovernanceError): self.edit(deleted,active=True)
        with self.assertRaises(GovernanceError): self.g.deactivate(dict(id=p['id'],reason='再下架'),self.p[0])
        self.action(o,'approve'); self.action(o,'deliver')
        self.assertEqual(self.wallet()['balance'],80)
        self.action(o,'refund',self.p[1])
        self.assertEqual(self.wallet()['balance'],100)
        self.assertEqual(self.g.products(self.p[0]),[])
        with self.g.transaction() as c:
            self.assertEqual(self.g.get(c,'mall_product',p['id'])['stock'],2)
            before=len(self.g.rows(c,'governance_audit'))
        self.g.delete_product(dict(id=p['id'],expected_revision=1,reason='重复请求'),self.p[0])
        with self.g.transaction() as c: self.assertEqual(len(self.g.rows(c,'governance_audit')),before)

    def test_product_physical_edit_and_delete_do_not_release_procurement_budget(self):
        b=self.g.budget(dict(title='实物预算',amount_cents=1000,source='已批决议',evidence='采购凭据'),self.p[0])
        p=self.product(stock=3,reward_kind='physical',budget_id=b['id'],unit_cost_cents=200,procurement_evidence='采购记录')
        self.assertEqual(self.edit(p,stock=1)['budget_committed_cents'],600)
        p=self.g.products(self.p[0])[0]
        with self.assertRaises(GovernanceError): self.edit(p,stock=4)
        with self.assertRaises(GovernanceError): self.edit(p,unit_cost_cents=100)
        with self.assertRaises(GovernanceError): self.edit(p,reward_kind='virtual')
        p=self.edit(p,stock=3)
        self.assertEqual(p['budget_committed_cents'],1000)
        self.g.delete_product(dict(id=p['id'],expected_revision=p['revision'],reason='结束上架'),self.p[0])
        with self.assertRaises(GovernanceError): self.product(reward_kind='physical',budget_id=b['id'],unit_cost_cents=200,procurement_evidence='其他采购')

    def test_product_management_requires_president_and_valid_version(self):
        p=self.product()
        data=dict(p,expected_revision=1,expected_stock=1,reason='测试修改')
        for user in (self.member,self.auth.users['minister']):
            with self.assertRaises(GovernanceError) as error: self.g.update_product(data,user)
            self.assertEqual(error.exception.status,403)
            with self.assertRaises(GovernanceError) as error: self.g.delete_product(data,user)
            self.assertEqual(error.exception.status,403)
        self.edit(p,description='修改内容')
        with self.assertRaises(GovernanceError) as error: self.g.delete_product(data,self.p[0])
        self.assertEqual(error.exception.status,409)

    def test_strict_majority_single_posting_and_restart(self):
        r=self.proposal()
        self.vote(r,self.p[0]);self.vote(r,self.p[1])
        self.assertEqual(self.wallet()['balance'],100)  # exactly 2/4 is not enough
        approved=self.vote(r,self.p[2])
        self.assertEqual(approved['status'],'approved')
        self.assertEqual(self.wallet()['balance'],112)
        with self.assertRaises(GovernanceError): self.vote(r,self.p[3])
        reopened=Governance(Storage(self.directory.name),self.auth)
        with reopened.transaction() as c:
            self.assertEqual(len(reopened.blob(c,'point_logs',[])),2)
            self.assertEqual(reopened.wallet(c,'member')['balance'],112)

    def test_snapshot_conflicts_abstention_and_duplicate_vote(self):
        r=self.g.propose(dict(member_id='p0',amount=5,kind='成果奖励',impact='余额与贡献',rule_id=self.rule['id'],source='获奖',evidence='证书',reason='奖励',request_key='award'),self.p[0])
        self.assertNotIn('p0',r['electorate'])
        self.auth.users['p4']=User(username='p4',role='社长',department='技术')
        with self.assertRaises(GovernanceError): self.vote(r,self.auth.users['p4'])
        self.vote(r,self.p[1],'abstain')
        with self.assertRaises(GovernanceError): self.vote(r,self.p[1])
        self.assertEqual(self.vote(r,self.p[2])['status'],'pending')
        self.assertEqual(self.vote(r,self.p[3])['status'],'approved')

    def test_not_enough_presidents_and_idempotency(self):
        self.auth.users.pop('p2');self.auth.users.pop('p3')
        r=self.g.propose(dict(member_id='p0',amount=5,kind='成果奖励',impact='余额与贡献',rule_id=self.rule['id'],source='获奖',evidence='证书',reason='奖励',request_key='award'),self.p[0])
        self.assertEqual(self.vote(r,self.p[1])['status'],'pending')
        first=self.proposal()
        self.assertEqual(self.proposal()['id'],first['id'])
        with self.assertRaises(GovernanceError): self.proposal(amount=16,N=3)
        with self.assertRaises(GovernanceError): self.proposal(request_key='duplicate-task')

    def test_concurrent_votes_apply_exactly_once(self):
        r=self.proposal()
        def run(p):
            try: return self.vote(r,p)['status']
            except GovernanceError: return 'closed'
        with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool: list(pool.map(run,self.p))
        self.assertEqual(self.wallet()['balance'],112)
        with self.g.transaction() as c: self.assertEqual(len(self.g.blob(c,'point_logs',[])),2)

    def test_frozen_balance_and_lifecycle_refund_preserves_contribution(self):
        p=self.product(price=80)
        o=self.g.create_order(dict(product_id=p['id'],request_key='order'),self.member)
        self.assertEqual(self.g.create_order(dict(product_id=p['id'],request_key='order'),self.member)['id'],o['id'])
        self.assertEqual(self.wallet()['available'],20)
        other=self.product(price=30)
        with self.assertRaises(GovernanceError): self.g.create_order(dict(product_id=other['id'],request_key='order2'),self.member)
        self.action(o,'approve');self.action(o,'deliver');self.action(o,'confirm',self.member)
        self.assertEqual(self.wallet()['balance'],20)
        self.assertEqual(self.wallet()['total_earned'],100)
        with self.assertRaises(GovernanceError): self.action(o,'deliver')
        self.action(o,'refund')
        self.assertEqual(self.wallet()['balance'],100)
        self.assertEqual(self.wallet()['total_earned'],100)
        with self.assertRaises(GovernanceError): self.action(o,'refund')

    def test_last_stock_concurrency_and_expiry_release_once(self):
        p=self.product()
        for i in range(6):
            user=User(username=f'm{i}',role='成员',department='技术')
            self.auth.users[user.username]=user
            self.g.acknowledge(dict(id=self.rule['id']),user)
            with self.g.transaction() as c:
                accounts=self.g.blob(c,'point_accounts',{})
                accounts[user.username]=dict(member_id=user.username,balance=100,total_earned=100,level=2)
                self.g.set_blob(c,'point_accounts',accounts)
        def run(i):
            try:return self.g.create_order(dict(product_id=p['id'],request_key='order'),self.auth.users[f'm{i}'])
            except GovernanceError:return None
        with concurrent.futures.ThreadPoolExecutor(max_workers=6) as pool: orders=list(pool.map(run,range(6)))
        self.assertEqual(sum(x is not None for x in orders),1)
        o=next(x for x in orders if x)
        with self.g.transaction() as c:
            o['expires_at']=(datetime.now(timezone.utc)-timedelta(seconds=1)).isoformat();self.g.put(c,'mall_order',o)
        self.g.products(self.member);self.g.products(self.member)
        self.assertEqual(self.g.products(self.member)[0]['stock'],1)

    def test_budget_overcommit_virtual_guarantees_and_eligibility(self):
        b=self.g.budget(dict(title='测试预算',amount_cents=1000,source='批准会议',evidence='批准记录'),self.p[0])
        with self.assertRaises(GovernanceError): self.product(reward_kind='physical',budget_id=b['id'],unit_cost_cents=600,stock=2,procurement_evidence='报价单')
        self.product(reward_kind='physical',budget_id=b['id'],unit_cost_cents=600,stock=1,procurement_evidence='报价单')
        with self.assertRaises(GovernanceError): self.product(reward_kind='physical',budget_id=b['id'],unit_cost_cents=600,stock=1,procurement_evidence='报价单')
        with self.assertRaises(GovernanceError): self.product(opportunity_only=False)
        p=self.product(eligible_members=['p0'])
        with self.assertRaises(GovernanceError): self.g.create_order(dict(product_id=p['id'],request_key='fail'),self.member)

    def test_negative_adjustment_cannot_spend_frozen_and_rolls_back_vote(self):
        o=self.g.create_order(dict(product_id=self.product(price=80)['id'],request_key='o'),self.member)
        r=self.g.propose(dict(member_id='member',amount=-30,kind='违规扣分',impact='仅余额',rule_id=self.rule['id'],source='事件',evidence='证据',reason='事先公布条款',request_key='deduct'),self.auth.users['minister'])
        self.vote(r,self.p[0]);self.vote(r,self.p[1])
        with self.assertRaises(GovernanceError):self.vote(r,self.p[2])
        self.assertEqual(self.wallet()['balance'],100)
        self.action(o,'cancel',self.member)
        self.assertEqual(self.vote(r,self.p[2])['status'],'approved')

    def test_correction_links_original_and_prevents_duplicate_recovery(self):
        r=self.g.propose(dict(member_id='member',amount=-20,kind='纠错冲正',impact='余额与贡献',origin_log_id='legacy',rule_id=self.rule['id'],source='原记录核对',evidence='原记录和正确计算',reason='纠错',request_key='fix'),self.auth.users['minister'])
        for p in self.p[:3]:self.vote(r,p)
        self.assertEqual(self.wallet()['total_earned'],80)
        with self.assertRaises(GovernanceError):self.g.propose(dict(member_id='member',amount=-90,kind='纠错冲正',impact='余额与贡献',origin_log_id='legacy',rule_id=self.rule['id'],source='重复纠错',evidence='证据',reason='纠错',request_key='fix2'),self.auth.users['minister'])

    def test_restriction_requires_majority_has_scope_and_can_release(self):
        data=dict(member_id='member',amount=0,kind='功能限制',impact='仅余额',rule_id=self.rule['id'],source='事件',evidence='通知与核查',reason='待复核',restriction_scope='mall',restriction_until=(datetime.now(timezone.utc)+timedelta(days=2)).isoformat(),release_conditions='完成复核',request_key='restrict')
        r=self.g.propose(data,self.auth.users['minister'])
        for p in self.p[:3]:self.vote(r,p)
        with self.assertRaises(GovernanceError):self.g.create_order(dict(product_id=self.product()['id'],request_key='restricted'),self.member)
        with self.g.transaction() as c:self.g.check_restriction(c,'member','task_claim')
        release=self.g.propose(dict(member_id='member',amount=0,kind='限制解除',impact='仅余额',origin_log_id=r['id'],rule_id=self.rule['id'],source='复核结论',evidence='新证据',reason='限制撤销',request_key='release'),self.auth.users['minister'])
        for p in self.p[:3]:self.vote(release,p)
        with self.g.transaction() as c:self.g.check_restriction(c,'member','mall')


class KnowledgeTests(unittest.TestCase):
    def setUp(self):
        self.owner=User(username='kb-owner',role='成员',department='技术')
        self.other=User(username='kb-other',role='成员',department='运营')
        self.pres=User(username='kb-president',role='社长',department='技术')
        self.tag='验证'+os.urandom(4).hex()

    def asset(self, metadata=None):
        r=knowledge_service.ingest_text(self.tag,self.tag+' source-content',metadata=metadata,owner=self.owner.username)['asset']
        knowledge_service.transition(r['id'],'已发布','测试')
        return r

    def test_project_confidential_filter_precedes_search_and_no_admin_bypass(self):
        a=self.asset({'department':'技术','confidentiality':'保密','allowed_members':[]})
        self.assertTrue(knowledge_service.search(self.tag,user=self.owner))
        self.assertFalse(knowledge_service.search(self.tag,user=self.pres))
        self.assertFalse(knowledge_service.search(self.tag,user=self.other))
        self.assertFalse(knowledge_service.search(self.tag))
        self.assertFalse(knowledge_service.feedback(a['id'],'越权尝试',self.other)['success'])

    def test_revision_archives_old_only_after_publication_and_resolves_feedback(self):
        a=self.asset()
        first=knowledge_service.revise(a['id'],self.tag+' revised-one','修订证据',self.owner)['asset']
        second=knowledge_service.revise(a['id'],self.tag+' revised-two','另一个候选',self.owner)['asset']
        self.assertEqual(storage.get('knowledge_asset',a['id'])['status'],'已发布')
        self.assertTrue(knowledge_service.transition(first['id'],'已发布',self.pres.username,user=self.pres)['success'])
        self.assertEqual(storage.get('knowledge_asset',a['id'])['status'],'已归档')
        self.assertFalse(knowledge_service.transition(second['id'],'已发布',self.pres.username,user=self.pres)['success'])
        found=knowledge_service.search(self.tag,user=self.owner)
        self.assertNotIn(a['id'], [x['asset']['id'] for x in found])
        self.assertEqual(next(x['asset']['version'] for x in found if x['asset']['id']==first['id']),2)


class HTTPTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.server=ThreadingHTTPServer(('127.0.0.1',0),web_server.AgentHandler)
        threading.Thread(target=cls.server.serve_forever,daemon=True).start()
        cls.base=f'http://127.0.0.1:{cls.server.server_port}'
        web_server.auth_manager.create_user('httpmember',PASSWORD,role='成员',name='隔离成员',department='技术')
        cls.member=cls.call('/api/auth/login',dict(username='httpmember',password=PASSWORD))[1]['token']
        cls.admin=cls.call('/api/auth/login',dict(username='admin',password=PASSWORD))[1]['token']

    @classmethod
    def tearDownClass(cls):cls.server.shutdown();cls.server.server_close()

    @classmethod
    def call(cls,path,data=None,token=''):
        headers={'Content-Type':'application/json'}
        if token:headers['Authorization']='Bearer '+token
        req=Request(cls.base+path,data=None if data is None else json.dumps(data).encode(),headers=headers)
        try:
            with urlopen(req,timeout=12) as response:return response.status,json.load(response)
        except HTTPError as response:return response.code,json.load(response)

    def test_old_writes_are_closed_and_identity_and_rule_management_protected(self):
        self.assertEqual(self.call('/api/governance/overview')[0],401)
        self.assertEqual(self.call('/api/governance/rule/create',{},self.member)[0],403)
        for path in ['/api/points/add','/api/points/apply','/api/points/approve','/api/points/deduct','/api/mall/order/deliver']:
            self.assertEqual(self.call(path,dict(operator='admin',_auth_username='admin',amount=100),self.admin)[0],410)

    def test_ai_policy_routes_do_not_receive_confidential_context(self):
        for suffix,meta,owner in [('public',{},'httpmember'),('secret',{'confidentiality':'保密'},'another-user')]:
            asset=knowledge_service.ingest_text('http'+suffix,'治理来源 commonkeyword '+suffix,metadata=meta,owner=owner)['asset']
            knowledge_service.transition(asset['id'],'已发布','测试')
        def chat(messages,**kwargs):
            self.assertNotIn('commonkeyword secret',str(messages))
            return dict(success=True,content='引用公开来源的测试草稿')
        with patch.object(web_server.ai_service,'chat',side_effect=chat) as mocked:
            for path in ['/api/knowledge/ask','/api/ai/policy-qa','/api/ai/policy-qa-kb']:
                status,data=self.call(path,{'question':'commonkeyword'},self.member)
                self.assertEqual(status,200)
                self.assertTrue(data['sources'])
                self.assertTrue(all(s['title']!='httpsecret' for s in data['sources']))
            self.assertEqual(mocked.call_count,3)


if __name__=='__main__': unittest.main(verbosity=2)
