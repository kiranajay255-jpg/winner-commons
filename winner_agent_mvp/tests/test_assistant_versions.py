"""I2 scenarios prepared for later execution; model responses are mocked, never sent."""
import json
from types import SimpleNamespace as User
import unittest
from unittest.mock import Mock, patch
import test_record_center as fixtures
from core.v16 import KnowledgeService
from governance import GovernanceError
from skill_catalog import SkillCatalog
from assistant_runtime import AssistantRuntime


class AssistantTests(unittest.TestCase):
    def setUp(self):
        fixtures.RecordTests.setUp(self)
        scoped=patch('core.v16.storage',self.storage);scoped.start();self.addCleanup(scoped.stop)
        self.knowledge=KnowledgeService()
        self.catalog=SkillCatalog(self.g,{
            'activity_plan':dict(name='模拟活动策划',description='模拟策划用途',first_question='请给出目标'),
            'policy_qa':dict(name='模拟制度问答',description='模拟授权知识问答',first_question='请提出问题')})
        self.ai=User(_load_config=Mock(),chat=Mock(return_value=dict(success=True,content='模拟草稿')))
        self.runtime=AssistantRuntime(self.g,self.catalog,self.knowledge,self.ai)

    def draft(self,**updates):
        data=dict(skill_id='activity_plan',name='模拟技能',version='V2',purpose='模拟用途',first_question='模拟首问',
            requirements='目标与原始材料',output='草稿及待确认项',instructions='只根据用户主动提供的材料',failure='缺项请补充',
            allowed_roles=['成员','部长','副社长','社长'])
        data.update(updates)
        return self.catalog.save(data,self.vice)

    def publish(self,row):
        return self.catalog.publish(dict(id=row['id'],expected_revision=row['revision'],validation_note='模拟验证依据，仅用于隔离测试'),self.president)

    def begin(self,skill='activity_plan'):
        return self.runtime.chat(dict(skill=skill,message=''),self.member)

    def generate(self,start,message='模拟任务材料'):
        return self.runtime.chat(dict(skill=start['selected_skill']['skill_id'],revision_id=start['selected_skill']['id'],
            session_id=start['session_id'],message=message,confirm=True),self.member)

    def document(self,text='项目立项须提交预算说明与负责人名单。',metadata=None,owner='member'):
        result=self.knowledge.ingest_text('模拟项目制度',text,'模拟制度','制度编号-001',metadata or {},owner)
        id=result['asset']['id']
        self.storage.update('knowledge_asset',id,{'status':'已发布'})
        chunks=[r for r in self.storage.get_all('knowledge_chunk') if r['asset_id']==id]
        return id,chunks[0]['id']

    def test_published_skill_is_immutable_and_version_label_unique(self):
        row=self.publish(self.draft())
        with self.assertRaises(GovernanceError): self.draft(id=row['id'],expected_revision=row['revision'])
        with self.assertRaises(GovernanceError): self.draft()
        self.assertEqual(self.catalog.select(self.member,'activity_plan')['id'],row['id'])

    def test_skill_management_role_and_allowed_role_guards(self):
        with self.assertRaises(GovernanceError): self.catalog.list(self.member,manage=True)
        draft=self.draft(allowed_roles=['社长'])
        with self.assertRaises(GovernanceError):
            self.catalog.publish(dict(id=draft['id'],expected_revision=1,validation_note='测试'),self.vice)
        published=self.publish(draft)
        with self.assertRaises(GovernanceError): self.catalog.select(self.member,'activity_plan',published['id'])

    def test_publish_requires_validation_note_and_current_revision(self):
        draft=self.draft()
        for revision,note in ((999,'模拟说明'),(1,'')):
            with self.assertRaises(GovernanceError):
                self.catalog.publish(dict(id=draft['id'],expected_revision=revision,validation_note=note),self.president)
        self.assertEqual(self.storage.get('skill_version',draft['id'])['status'],'draft')

    def test_withdraw_default_does_not_silently_fallback(self):
        row=self.publish(self.draft())
        self.catalog.control(dict(id=row['id'],action='withdraw',reason='模拟撤回'),self.president)
        with self.assertRaises(GovernanceError): self.catalog.select(self.member,'activity_plan')
        self.catalog.control(dict(id='builtin:activity_plan',action='default',reason='模拟切回内置版'),self.president)
        self.assertEqual(self.catalog.select(self.member,'activity_plan')['version'],'builtin-1')

    def test_existing_conversation_pins_version_after_default_change(self):
        start=self.begin()
        self.publish(self.draft(instructions='新版模拟要求'))
        result=self.generate(start)
        self.assertEqual(result['selected_skill']['id'],'builtin:activity_plan')
        self.assertEqual(self.begin()['selected_skill']['version'],'V2')

    def test_withdrawn_version_stops_active_session(self):
        row=self.publish(self.draft());start=self.begin()
        self.catalog.control(dict(id=row['id'],action='withdraw',reason='模拟停用'),self.president)
        with self.assertRaises(GovernanceError): self.generate(start)
        self.ai.chat.assert_not_called()

    def test_result_query_recovers_without_another_model_call(self):
        start=self.begin();result=self.generate(start)
        recovered=self.runtime.session_result(start['session_id'],self.member)
        self.assertTrue(recovered['ready'])
        self.assertEqual(recovered['result']['run_id'],result['run_id'])
        self.assertEqual(self.ai.chat.call_count,1)
        with self.assertRaises(GovernanceError): self.generate(start)
        self.assertEqual(self.ai.chat.call_count,1)
        with self.assertRaises(GovernanceError): self.runtime.session_result(start['session_id'],self.vice)

    def test_session_input_caps_and_parallel_guard(self):
        start=self.begin();id=start['session_id'];session=self.runtime.sessions[(self.member.username,id)]
        session['busy'].acquire()
        try:
            with self.assertRaises(GovernanceError): self.generate(start)
        finally: session['busy'].release()
        for _ in range(3): self.runtime.chat(dict(skill='activity_plan',session_id=id,message='a'*8000),self.member)
        with self.assertRaises(GovernanceError): self.runtime.chat(dict(skill='activity_plan',session_id=id,message='a'),self.member)
        self.ai.chat.assert_not_called()

    def test_questions_do_not_call_model_and_old_session_expires(self):
        start=self.begin()
        self.assertEqual(start['stage'],'question')
        self.ai.chat.assert_not_called()
        self.runtime.sessions[(self.member.username,start['session_id'])]['updated']-=3601
        with self.assertRaises(GovernanceError): self.runtime.session_result(start['session_id'],self.member)

    def test_citation_returns_exact_published_paragraph(self):
        id,chunk=self.document()
        citation=self.knowledge.citation(id,chunk,self.member)
        self.assertTrue(citation['success'])
        self.assertEqual(citation['data']['locator'],{'paragraph':1})
        self.assertIn('预算说明',citation['data']['content'])
        self.assertEqual(len(citation['data']['content_hash']),64)

    def test_citation_rejects_mismatched_and_archived_sources(self):
        id,chunk=self.document()
        other,_=self.document(text='其他规范说明与活动安排。')
        self.assertFalse(self.knowledge.citation(other,chunk,self.member)['success'])
        self.storage.update('knowledge_asset',id,{'status':'已归档'})
        self.assertFalse(self.knowledge.citation(id,chunk,self.member)['success'])

    def test_confidential_material_never_reaches_model(self):
        self.document(metadata={'confidentiality':'保密','allowed_members':[]},owner='other')
        result=self.runtime.answer('项目立项',self.member)
        self.assertFalse(result['grounded'])
        self.assertEqual(result['sources'],[])
        self.ai.chat.assert_not_called()

    def test_valid_answer_carries_refs_disables_shared_cache_and_logs_metadata_only(self):
        self.document();self.ai.chat.return_value=dict(success=True,content='须提交材料[S1]。')
        result=self.runtime.answer('项目立项',self.member)
        self.assertTrue(result['grounded'])
        self.assertEqual(result['citation_validation'],'format_only')
        self.assertFalse(self.ai.chat.call_args.kwargs['use_cache'])
        self.assertEqual(result['sources'][0]['label'],'S1')
        record=self.storage.get('assistant_run',result['run_id'])
        self.assertNotIn('input_text',record)
        self.assertNotIn('content',record)

    def test_missing_or_unknown_citation_labels_do_not_claim_grounding(self):
        self.document()
        for content in ('没有任何引用的说法','错误来源[S999]','错误来源[S01]'):
            self.ai.chat.return_value=dict(success=True,content=content)
            result=self.runtime.answer('项目立项',self.member)
            self.assertFalse(result['success'])
            self.assertFalse(result['grounded'])
            self.assertEqual(result['content'],'')

    def test_source_revocation_during_generation_suppresses_answer(self):
        id,_=self.document()
        def generate(*args,**kwargs):
            self.storage.update('knowledge_asset',id,{'status':'已归档'})
            return dict(success=True,content='旧资料结论[S1]。')
        self.ai.chat.side_effect=generate
        result=self.runtime.answer('项目立项',self.member)
        self.assertFalse(result['success'])
        self.assertEqual(result['content'],'')
        self.assertEqual(result['sources'],[])

    def test_feedback_preserves_verified_chunk_locator(self):
        id,chunk=self.document()
        result=self.knowledge.feedback(id,'模拟段落纠错证据',self.member,chunk)
        self.assertTrue(result['success'])
        self.assertEqual(result['data']['chunk_id'],chunk)
        self.assertEqual(result['data']['locator']['paragraph'],1)

    def test_citation_feedback_receipt_replay_creates_one_record(self):
        id,chunk=self.document()
        data=dict(asset_id=id,chunk_id=chunk,comment='模拟段落问题',operation_id='operation-citation-i2-001')
        first=self.g.dispatch('knowledge/citation-feedback',data,self.member)
        second=self.g.dispatch('knowledge/citation-feedback',data,self.member)
        self.assertEqual(first,second)
        self.assertEqual(len(self.storage.get_all('knowledge_feedback')),1)

    def test_provider_failure_stays_failure_and_no_fake_answer(self):
        self.document();self.ai.chat.return_value=dict(success=False,content='',error='模拟模型不可用')
        result=self.runtime.answer('项目立项',self.member)
        self.assertFalse(result['success'])
        self.assertFalse(result['grounded'])
        self.assertEqual(result['answer'],'模拟模型不可用')

    def test_identity_change_during_generation_denies_result(self):
        def generate(*args,**kwargs):
            self.member.department='运营'
            return dict(success=True,content='模拟草稿')
        self.ai.chat.side_effect=generate
        with self.assertRaises(GovernanceError): self.generate(self.begin())

    def test_governance_receipt_replay_creates_one_skill_draft(self):
        template=self.draft()
        payload={key:value for key,value in template.items() if key in ('skill_id','name','purpose','first_question','requirements','output','instructions','failure','allowed_roles')}
        payload.update(version='V3',operation_id='operation-skill-i2-001')
        first=self.g.dispatch('skills/save',payload,self.vice)
        second=self.g.dispatch('skills/save',payload,self.vice)
        self.assertEqual(first,second)
        self.assertEqual(len(self.storage.get_all('skill_version')),2)

    def test_user_material_skill_never_reads_knowledge_or_business_data(self):
        with patch.object(self.knowledge,'search',side_effect=AssertionError('不得自动检索')):
            result=self.generate(self.begin(),message='private material 12345')
        self.assertTrue(result['success'])
        record=json.dumps(self.storage.get('assistant_run',result['run_id']),ensure_ascii=False)
        self.assertNotIn('private material 12345',record)
        self.assertEqual(self.storage.get_all('point_request'),[])
        self.assertEqual(self.storage.get_all('mall_order'),[])


if __name__=='__main__':
    unittest.main()
