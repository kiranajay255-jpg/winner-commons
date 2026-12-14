"""Prepared I1 checks; run later in a standalone process with isolated synthetic records."""
from datetime import datetime
from types import SimpleNamespace as User
import unittest
from unittest.mock import patch
import test_record_center as fixtures
from governance import GovernanceError
from resource_center import ResourceCenter, resource_url
from todo_center import TodoCenter, TZ


class ResourceTests(unittest.TestCase):
    def setUp(self):
        fixtures.RecordTests.setUp(self)
        self.resources=ResourceCenter(self.g)
        self.today=datetime.now(TZ).date().isoformat()
        self.other=User(username='other',role='成员',department='运营')

    def payload(self,**updates):
        data=dict(title='模拟教程',url='https://example.org/tutorial',description='模拟整理用途',category='技术',
            source='模拟原站与推荐依据',author='模拟作者',audience='新成员',access='公开阅读，模拟条件',
            rights='仅链接导航，权利条件以原站为准（模拟）',visibility='club',tags=['入门'])
        data.update(updates)
        return data

    def create(self,user=None,**updates):
        return self.resources.submit(self.payload(**updates),user or self.member)

    def publish(self,row,user=None):
        return self.resources.review(dict(id=row['id'],expected_revision=row['revision'],choice='approve',checked_at=self.today,reason='已人工核对模拟来源、访问与权利说明'),user or self.president)

    def query(self,view='published',user=None,**updates):
        return self.resources.list({k:[str(v)] for k,v in dict(view=view,**updates).items()},user or self.member)

    def revision(self,row,**updates):
        return self.resources.revise(dict(self.payload(**updates),id=row['id'],expected_revision=row['revision']),self.member)

    def test_submission_validates_metadata_and_sets_authenticated_owner(self):
        row=self.create(owner='other')
        self.assertEqual((row['owner'],row['status']),('member','pending'))
        self.assertEqual(self.query()['total'],0)
        self.assertEqual(self.query('mine')['total'],1)
        for missing in ('source','rights','access','audience'):
            with self.assertRaises(GovernanceError):
                self.create(**{missing:'', 'url':'https://example.org/'+missing})

    def test_author_cannot_self_review_and_other_manager_can_publish(self):
        row=self.create(self.president)
        with self.assertRaises(GovernanceError): self.publish(row,self.president)
        published=self.publish(row,self.vice)
        self.assertEqual(published['status'],'published')
        self.assertEqual(self.query(user=self.other)['total'],1)

    def test_department_scope_filters_titles_counts_and_review(self):
        row=self.create(visibility='department',title='部门内部标题')
        self.assertEqual(self.query('review',self.minister)['total'],1)
        self.publish(row,self.minister)
        self.assertEqual(self.query(user=self.other)['total'],0)
        self.assertFalse(self.resources.can_view(row,self.other))
        self.assertEqual(self.query(user=self.member)['total'],1)
        minister=User(username='foreign',role='部长',department='运营')
        self.assertFalse(self.resources.can_review(row,minister))

    def test_canonical_duplicate_is_rejected_without_exposing_record(self):
        first=self.create(url='https://EXAMPLE.org:443/tutorial#one')
        with self.assertRaises(GovernanceError) as error:
            self.create(url='https://example.org/tutorial#two')
        self.assertEqual(error.exception.status,409)
        self.assertNotIn(first['id'],str(error.exception))
        self.assertNotIn(first['title'],str(error.exception))

    def test_url_policy_rejects_local_credentials_and_token_links(self):
        for url in ('http://example.org/a','https://127.0.0.1/a','https://127.1/a','https://localhost/a',
                    'https://host.local/a','https://user:pass@example.org/a','https://example.org:8443/a',
                    'https://example.org/a?access_token=private','javascript:alert(1)','https://example.org/a\n'):
            with self.assertRaises(GovernanceError,msg=url): resource_url(url)
        self.assertEqual(resource_url('https://EXAMPLE.org:443/a#b'),('https://example.org/a#b','https://example.org/a'))

    def test_revision_keeps_old_publication_until_approval_and_preserves_favorite(self):
        old=self.publish(self.create())
        self.resources.favorite(dict(id=old['id'],enabled=True),self.member)
        draft=self.revision(old,description='新版模拟说明')
        self.assertEqual(self.query()['items'][0]['id'],old['id'])
        new=self.publish(draft)
        self.assertEqual(self.query()['items'][0]['id'],new['id'])
        self.assertEqual(self.query('favorites')['items'][0]['id'],new['id'])
        self.assertEqual(self.query('favorites',self.other)['total'],0)
        self.assertEqual(self.storage.get('learning_resource',old['id'])['status'],'archived')

    def test_parallel_revision_and_scope_widening_are_blocked(self):
        old=self.publish(self.create(visibility='department'),self.minister)
        with self.assertRaises(GovernanceError): self.revision(old,visibility='club')
        self.revision(old,visibility='department')
        with self.assertRaises(GovernanceError): self.revision(old,visibility='department')

    def test_review_stale_revision_and_future_check_date_are_rejected(self):
        row=self.create()
        for revision,checked in ((999,self.today),(row['revision'],'9999-01-01')):
            with self.assertRaises(GovernanceError):
                self.resources.review(dict(id=row['id'],expected_revision=revision,choice='approve',checked_at=checked,reason='测试'),self.president)
        self.assertEqual(self.storage.get('learning_resource',row['id'])['status'],'pending')

    def test_withdrawn_author_can_submit_new_candidate(self):
        row=self.create()
        with self.assertRaises(GovernanceError):
            self.resources.withdraw(dict(id=row['id'],expected_revision=1,reason='测试'),self.other)
        withdrawn=self.resources.withdraw(dict(id=row['id'],expected_revision=1,reason='补充内容'),self.member)
        new=self.revision(withdrawn,description='已补充')
        self.assertEqual(new['family_id'],row['family_id'])
        self.assertEqual(new['status'],'pending')

    def test_feedback_is_manual_deduplicated_and_resolved(self):
        row=self.publish(self.create())
        feedback=self.resources.feedback(dict(id=row['id'],kind='失效',comment='模拟复现步骤'),self.member)
        self.assertEqual(self.query()['total'],1)
        with self.assertRaises(GovernanceError):
            self.resources.feedback(dict(id=row['id'],kind='失效',comment='再次提交'),self.member)
        result=self.resources.resolve(dict(id=feedback['id'],choice='keep',reason='模拟人工复核通过'),self.president)
        self.assertEqual(result['status'],'resolved')
        self.assertEqual(self.query()['total'],1)

    def test_feedback_archive_targets_original_version_only(self):
        row=self.publish(self.create())
        feedback=self.resources.feedback(dict(id=row['id'],kind='权利问题',comment='模拟问题证据'),self.member)
        self.resources.resolve(dict(id=feedback['id'],choice='archive',reason='模拟复核下架'),self.president)
        self.assertEqual(self.query()['total'],0)
        self.assertEqual(self.query('feedback')['items'][0]['status'],'resolved')

    def test_feedback_and_resolution_enforce_scope(self):
        row=self.publish(self.create(visibility='department'),self.minister)
        with self.assertRaises(GovernanceError):
            self.resources.feedback(dict(id=row['id'],kind='其他',comment='无权'),self.other)
        feedback=self.resources.feedback(dict(id=row['id'],kind='其他',comment='模拟反馈'),self.member)
        with self.assertRaises(GovernanceError):
            self.resources.resolve(dict(id=feedback['id'],choice='archive',reason='越权'),self.other)
        self.assertEqual(self.query('feedback',self.other)['total'],0)

    def test_governance_receipt_replay_creates_one_resource(self):
        data=dict(self.payload(),operation_id='operation-resource-i1-001')
        first=self.g.dispatch('resources/create',data,self.member)
        second=self.g.dispatch('resources/create',data,self.member)
        self.assertEqual(first,second)
        self.assertEqual(len(self.storage.get_all('learning_resource')),1)

    def test_failed_revision_publish_rolls_back_old_archive(self):
        old=self.publish(self.create())
        draft=self.revision(old,description='新版')
        original=self.g.put
        def failing(conn,kind,row):
            if kind=='learning_resource' and row['id']==draft['id'] and row['status']=='published':
                raise RuntimeError('模拟发布写盘失败')
            return original(conn,kind,row)
        with patch.object(self.g,'put',side_effect=failing):
            with self.assertRaises(RuntimeError): self.publish(draft)
        self.assertEqual(self.storage.get('learning_resource',old['id'])['status'],'published')
        self.assertEqual(self.storage.get('learning_resource',draft['id'])['status'],'pending')

    def test_query_filter_and_pagination_preserve_scoped_counts(self):
        for index in range(3): self.publish(self.create(url='https://example.org/'+str(index),title='教程'+str(index)))
        page=self.query(page=2,size=2,category='技术',q='入门')
        self.assertEqual((page['total'],len(page['items'])),(3,1))
        with self.assertRaises(GovernanceError): self.resources.list({'page':['0']},self.member)
        with self.assertRaises(GovernanceError): self.resources.list({'view':['mine','review']},self.member)

    def test_resources_and_feedback_join_personal_todos(self):
        knowledge=User(can_read=lambda *args,**kwargs:False)
        todos=TodoCenter(self.storage,knowledge,self.resources)
        row=self.create()
        self.assertEqual(todos.list(self.member)['summary']['waiting'],1)
        self.assertEqual(todos.list(self.president)['summary']['action'],1)
        row=self.publish(row)
        feedback=self.resources.feedback(dict(id=row['id'],kind='失效',comment='模拟问题'),self.member)
        tasks=todos.list(self.president)['items']
        self.assertEqual(tasks[0]['record_id'],feedback['id'])
        self.assertEqual(tasks[0]['destination'],'learning')


if __name__=='__main__':
    unittest.main()
