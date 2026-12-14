"""Immutable published text-generation skills. No tools or business-write permissions."""
import hashlib
import json
import re
import uuid

from governance import require, text, integer, now

ROLES=('成员','部长','副社长','社长')
SPEC_FIELDS=('skill_id','name','version','purpose','first_question','requirements','output','instructions','failure','allowed_roles','data_scope')
BUILTIN_FORMATS={
    'project_proposal':'包含背景问题、目标、交付物、计划、分工、预算依据、风险和验收标准。',
    'daily_report':'按已完成、进行中、阻塞、下一步和待确认事项组织，不编造系统统计。',
    'weekly_report':'按本周目标、实际成果与证据、差异、下周任务和风险组织，不推断未给出的数据。',
    'gonogo':'围绕参赛条件、价值创新、团队资源、时间、风险提出五项核对问题，缺资料不代替负责人作决定。',
    'match_competition':'只对用户提供的赛事与项目材料作匹配说明，列出依据、缺口和需确认资格，不自动读取项目库。',
    'policy_qa':'引用有权访问的当前知识摘录，标明版本和段落；证据不足或冲突须明确说明。',
    'activity_plan':'输出目标、对象、流程、分工、预算依据、风险、验收标准和待确认事项。',
    'meeting_minutes':'区分已明确决议、建议、分歧与待确认；行动项列负责人、期限和交付物，未知项留空待确认。',
    'project_review':'对照计划与实际证据，区分事实与原因假设，列出经验、改进任务和待核实项。',
}


def fingerprint(row):
    return hashlib.sha256(json.dumps({key:row.get(key) for key in SPEC_FIELDS},ensure_ascii=False,sort_keys=True).encode()).hexdigest()


class SkillCatalog:
    def __init__(self,governance,definitions):
        self.g=governance; governance.skill_catalog=self
        self.builtins={}
        for key,spec in definitions.items():
            row=dict(id='builtin:'+key,skill_id=key,name=spec['name'],version='builtin-1',purpose=spec['description'],
                first_question=spec['first_question'],requirements='\n'.join(spec.get('inputs') or ['目标与对象','事实来源与材料','交付要求']),
                output=spec.get('output','形成有依据的工作草稿、待确认项及建议步骤'),
                instructions=spec.get('description','')+'。'+BUILTIN_FORMATS.get(key,'')+'区分事实、建议与未确认事项，不编造已通过的决定。',
                failure='模型不可用则明确失败；材料不足请补充，不编造来源或事实。',allowed_roles=list(ROLES),
                data_scope='authorized_knowledge' if key=='policy_qa' else 'user_materials',status='published',revision=1,builtin=True)
            row['spec_hash']=fingerprint(row);self.builtins[row['id']]=row

    def select(self,user,skill_id,revision_id=None):
        with self.g.transaction() as conn:
            defaults=self.g.blob(conn,'skill_defaults',{})
            chosen=revision_id or defaults.get(skill_id,'builtin:'+skill_id)
            require(chosen,'该技能已停用，请选择其他版本',409)
            row=self.builtins.get(chosen) or self.g.get(conn,'skill_version',chosen)
            disabled=self.g.blob(conn,'skill_builtin_disabled',{})
            require(row and row['skill_id']==skill_id and row['status']=='published' and not disabled.get(chosen), '技能版本不存在或已撤回，请重新选择',409)
            require(user.role in row['allowed_roles'],'当前角色无权使用该技能版本',403)
            return json.loads(json.dumps(row))

    def list(self,user,manage=False):
        if manage: require(user.role in ('社长','副社长'),'无权管理技能版本',403)
        with self.g.transaction() as conn:
            defaults=self.g.blob(conn,'skill_defaults',{}); disabled=self.g.blob(conn,'skill_builtin_disabled',{})
            rows=[*self.builtins.values(),*self.g.rows(conn,'skill_version')]
            result=[]
            for row in rows:
                retired=disabled.get(row['id']) or row['status']=='withdrawn'
                if not manage and (retired or row['status']!='published' or user.role not in row['allowed_roles']):continue
                result.append(dict(row,is_default=defaults.get(row['skill_id'],'builtin:'+row['skill_id'])==row['id'] and not retired,
                                   status='withdrawn' if retired else row['status']))
            return result

    def save(self,data,user):
        require(user.role in ('社长','副社长'),'无权起草技能',403)
        row={key:text(data,key,maximum) for key,maximum in [('skill_id',40),('name',120),('version',40),('purpose',2000),
             ('first_question',500),('requirements',2000),('output',2000),('instructions',6000),('failure',1000)]}
        require(bool(re.fullmatch(r'[a-z][a-z0-9_]{1,39}',row['skill_id'])),'技能编号须为小写字母、数字和下划线，2至40位')
        roles=data.get('allowed_roles')
        require(isinstance(roles,list) and 0<len(roles)<=4 and all(role in ROLES for role in roles),'请选择有效适用角色')
        row.update(allowed_roles=list(dict.fromkeys(roles)),data_scope='authorized_knowledge' if row['skill_id']=='policy_qa' else 'user_materials')
        with self.g.transaction() as conn:
            id=text(data,'id',100,False)
            previous=self.g.get(conn,'skill_version',id) if id else None
            require(not id or previous and previous['status']=='draft' and previous['skill_id']==row['skill_id'],'已发布版本不可改写')
            if previous: require(integer(data.get('expected_revision'),'草稿修订号',1)==previous['revision'],'草稿已变化',409)
            require(not any(r['skill_id']==row['skill_id'] and r['version']==row['version'] and r['id']!=id for r in self.g.rows(conn,'skill_version')),'同一技能版本号不能重复',409)
            require(row['version']!='builtin-1','内置版本号保留，请使用新版本号')
            row.update(id=id or 'skill-'+uuid.uuid4().hex,status='draft',revision=previous['revision']+1 if previous else 1,
                       owner=user.username,created_at=previous['created_at'] if previous else now(),updated_at=now())
            self.g.put(conn,'skill_version',row);self.g.audit(conn,'起草技能版本',user,row['id'])
            return row

    def publish(self,data,user):
        self.g.manager(user,True)
        with self.g.transaction() as conn:
            row=self.g.get(conn,'skill_version',text(data,'id',100))
            require(row and row['status']=='draft' and row['revision']==integer(data.get('expected_revision'),'草稿修订号',1),'草稿已变化',409)
            row.update(status='published',published_by=user.username,published_at=now(),validation_note=text(data,'validation_note',2000),spec_hash=fingerprint(row))
            self.g.put(conn,'skill_version',row)
            defaults=self.g.blob(conn,'skill_defaults',{});defaults[row['skill_id']]=row['id'];self.g.set_blob(conn,'skill_defaults',defaults)
            self.g.audit(conn,'发布技能版本',user,row['id']);return row

    def control(self,data,user):
        self.g.manager(user,True)
        action=text(data,'action',30);id=text(data,'id',100);reason=text(data,'reason',2000)
        require(action in ('withdraw','default'),'技能版本动作无效')
        with self.g.transaction() as conn:
            row=self.builtins.get(id) or self.g.get(conn,'skill_version',id)
            require(row and row['status']=='published','只能选择已发布版本',409)
            defaults=self.g.blob(conn,'skill_defaults',{});disabled=self.g.blob(conn,'skill_builtin_disabled',{})
            if action=='withdraw':
                if row.get('builtin'):disabled[id]=True;self.g.set_blob(conn,'skill_builtin_disabled',disabled)
                else:
                    row.update(status='withdrawn',withdrawn_by=user.username,withdrawn_at=now(),withdraw_reason=reason)
                    self.g.put(conn,'skill_version',row)
                if defaults.get(row['skill_id'],'builtin:'+row['skill_id'])==id:defaults[row['skill_id']]=None
            else:
                require(not disabled.get(id),'已撤回的版本不可设为默认，请起草新版本',409)
                defaults[row['skill_id']]=id
            self.g.set_blob(conn,'skill_defaults',defaults);self.g.audit(conn,'技能'+action+'：'+reason,user,id)
            return dict(id=id,action=action)

    def dispatch(self,operation,data,user):
        methods={'save':self.save,'publish':self.publish,'control':self.control}
        require(operation in methods,'技能管理操作不存在',404)
        return methods[operation](data,user)
