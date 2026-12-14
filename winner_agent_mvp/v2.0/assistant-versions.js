(function(){
  'use strict';
  const esc=v=>String(v??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const identity=()=>currentUser?[currentUser.username,currentUser.role,currentUser.department||'',localStorage.getItem('token')||''].join('\n'):'';
  let epoch=0,session='',versions=[],managed=[],busy=false,conversation=0,knowledgeEpoch=0;
  const requests=new Set();
  const manager=()=>['社长','副社长'].includes(currentUser?.role);
  async function rpc(path,body){
    const who=identity(),ticket=epoch,controller=new AbortController();requests.add(controller);
    const timeout=setTimeout(()=>controller.abort(),body?90000:10000);
    try{
      const response=await fetch(path,{method:body?'POST':'GET',headers:{Authorization:'Bearer '+localStorage.getItem('token'),...(body?{'Content-Type':'application/json'}:{})},body:body?JSON.stringify(body):undefined,signal:controller.signal,cache:'no-store'});
      const result=await response.json();if(ticket!==epoch||who!==identity())return {stale:true};
      if(!response.ok)return {success:false,message:result.message||'请求未通过'};
      return result;
    }catch(error){return ticket!==epoch||who!==identity()?{stale:true}:{success:false,message:'连接中断或超时，未自动重试。若正在生成，请查询本会话结果。'};}
    finally{clearTimeout(timeout);requests.delete(controller);}
  }
  function controls(){
    const select=document.getElementById('skillSelector');if(!select)return;
    select.disabled=busy;select.closest('.card').querySelectorAll('button').forEach(button=>button.disabled=busy);
  }
  function append(text){const el=document.getElementById('skillChatHistory');el.textContent+=text+'\n\n';el.scrollTop=el.scrollHeight;}
  function showVersion(spec){return spec?`${spec.name||spec.skill_id} · ${spec.version} · ${spec.id||spec.revision_id}`:'';}
  function citations(container,sources){
    container.replaceChildren();
    for(const source of sources||[]){
      const article=document.createElement('article');article.className='assistant-citation';
      article.innerHTML=`<strong>[${esc(source.label||'来源')}] ${esc(source.title)}</strong><p>版本 ${esc(source.version)} · 生效 ${esc(source.effective_at)} · ${esc(source.locator?.paragraph?'段落 '+source.locator.paragraph:JSON.stringify(source.locator||{}))}</p><p>${source.used===true?'本次回答标记引用此段':'检索依据，是否支持结论须人工核对'}</p><p>来源编号或文件：${esc(source.source||'内部资料')}；未保存页码时不推定页码。</p><button type="button" class="btn btn-gray">核对原文片段</button><button type="button" class="btn btn-gray">反馈此段问题</button><pre hidden></pre>`;
      const [read,feedback]=article.querySelectorAll('button');
      read.addEventListener('click',async()=>{read.disabled=true;const result=await rpc('/api/knowledge/citation?'+new URLSearchParams({id:source.id,chunk_id:source.chunk_id}));if(result.stale)return;const text=article.querySelector('pre');text.hidden=false;text.textContent=result.success?result.data.content:(result.message||'引用无法访问');read.disabled=false;});
      feedback.addEventListener('click',()=>{
        const who=identity();showModal('反馈知识段落问题','<label>问题、正确来源和证据</label><textarea id="citationComment" rows="5" style="width:100%"></textarea>',async()=>{
          if(who!==identity())return false;
          const button=document.getElementById('modalConfirmBtn');button.disabled=true;
          try{if(!window.WinnerOperations){alert('操作回执未加载，请刷新');return false;}const result=await window.WinnerOperations.submit('/api/governance/knowledge/citation-feedback',{asset_id:source.id,chunk_id:source.chunk_id,comment:document.getElementById('citationComment').value},currentUser);if(who!==identity())return false;if(!result.success){alert((result.message||'反馈失败')+(result.uncertain?' 请关闭表单后先查询回执。':''));return false;}alert('反馈已提交，等待知识负责人复核');return true;}finally{button.disabled=false;}
        });
      });container.append(article);
    }
  }
  function finalResult(result){
    const output=document.getElementById('skillChatResult');output.style.display='block';
    output.textContent=(result.success?result.content||result.answer||'没有返回正文':result.message||result.error||result.answer||'生成失败')+'\n\n采用版本：'+showVersion(result.selected_skill)+(result.run_id?'\n生成记录：'+result.run_id:'')+(result.verification?'\n'+result.verification:'');
    citations(document.getElementById('skillCitations'),result.sources);
    document.getElementById('skillChatStatus').value=result.success?'已生成草稿，待人工核对':'未成功生成，请核对说明';
  }
  window.resetSkillChat=function(){conversation++;session='';document.getElementById('skillSelector').value='';document.getElementById('skillChatHistory').textContent='';document.getElementById('skillChatInput').value='';document.getElementById('skillChatResult').style.display='none';document.getElementById('skillCitations')?.replaceChildren();document.getElementById('skillChatStatus').value='等待选择技能版本';};
  window.WinnerAssistant={clear(){epoch++;requests.forEach(controller=>controller.abort());requests.clear();busy=false;versions=[];managed=[];resetSkillChat();controls();document.getElementById('skillVersionsList')?.replaceChildren();document.getElementById('knowledgeCitations')?.replaceChildren();const answer=document.getElementById('knowledgeAnswer');if(answer){answer.textContent='';answer.style.display='none';}document.getElementById('skillVersionsPanel')?.setAttribute('hidden','');}};
  window.loadSkillOptions=async function(){
    const select=document.getElementById('skillSelector');if(!select)return;
    const old=select.value,result=await rpc('/api/ai/skills');if(result.stale)return;
    versions=result.success?result.data:[];
    if(window.WinnerOperations)window.WinnerOperations.mount(select.closest('.card'),currentUser,()=>loadSkillOptions());
    select.innerHTML='<option value="">请选择技能和版本</option>'+versions.map(row=>`<option value="${esc(row.revision_id)}">${esc(row.name)} · ${esc(row.version)}${row.is_default?'（默认）':''}</option>`).join('');
    if(versions.some(row=>row.revision_id===old))select.value=old;
    if(!result.success)document.getElementById('skillChatStatus').value=result.message||'技能列表读取失败';
    const panel=document.getElementById('skillVersionsPanel');if(panel){panel.hidden=!manager();if(manager())loadManagement();}
  };
  window.startSkillChat=async function(){
    if(busy)return;
    const chosen=versions.find(row=>row.revision_id===document.getElementById('skillSelector').value);
    conversation++;session='';const generation=conversation;
    document.getElementById('skillChatHistory').textContent='';document.getElementById('skillChatResult').style.display='none';document.getElementById('skillCitations').replaceChildren();
    if(!chosen)return;
    busy=true;controls();
    try{const result=await rpc('/api/ai/skill-chat',{skill:chosen.id,revision_id:chosen.revision_id,message:''});if(result.stale||generation!==conversation)return;if(!result.success){append(result.message||'会话未能开始');return;}session=result.session_id;append('采用版本：'+showVersion(result.selected_skill)+'\n需提供：'+chosen.requirements+'\n输出：'+chosen.output+'\n小Win：'+result.question);document.getElementById('skillChatStatus').value='已固定版本，等待补充材料';}
    finally{if(generation===conversation){busy=false;controls();}}
  };
  window.sendSkillChat=async function(confirm){
    if(busy)return;
    const chosen=versions.find(row=>row.revision_id===document.getElementById('skillSelector').value),input=document.getElementById('skillChatInput');
    if(!chosen||!session){alert('请先选择技能版本并开始会话');return;}
    const message=input.value.trim();if(!message&&!confirm){alert('请先补充材料');return;}
    const generation=conversation;busy=true;controls();document.getElementById('skillChatStatus').value=confirm?'正在生成，请勿重复提交':'正在记录材料';
    try{const result=await rpc('/api/ai/skill-chat',{skill:chosen.id,revision_id:chosen.revision_id,session_id:session,message,confirm});if(result.stale||generation!==conversation)return;if(!result.success){finalResult(result);return;}if(message){append('我：'+message);input.value='';}if(result.stage==='final')finalResult(result);else{append('小Win：'+result.question);document.getElementById('skillChatStatus').value='等待补充材料或确认生成';}}
    finally{if(generation===conversation){busy=false;controls();}}
  };
  window.askKnowledge=async function(){
    const generation=++knowledgeEpoch;
    const question=document.getElementById('knowledgeQuestion').value.trim();if(!question){alert('请输入问题');return;}
    if(window.WinnerOperations)window.WinnerOperations.mount(document.getElementById('page-knowledge'),currentUser,()=>{});
    const answer=document.getElementById('knowledgeAnswer'),container=document.getElementById('knowledgeCitations');answer.style.display='block';answer.textContent='正在按当前权限检索知识…';container.replaceChildren();
    const result=await rpc('/api/knowledge/ask',{question});if(result.stale||generation!==knowledgeEpoch)return;
    answer.textContent=(result.success?result.content||result.answer:result.message||result.error||result.answer||'生成失败')+'\n\n'+(result.verification||'')+(result.run_id?'\n生成记录：'+result.run_id:'');citations(container,result.sources);
  };
  async function managementForm(row){
    const who=identity(),fields=[['skill_id','技能编号'],['name','名称'],['version','新版本号'],['purpose','目的'],['first_question','首个问题'],['requirements','输入要求'],['output','输出要求'],['instructions','生成要求（不增加业务执行权限）'],['failure','缺项/失败处理'],['allowed_roles','适用角色（逗号分隔）']];
    const values=row?{...row,allowed_roles:row.allowed_roles.join(',')}: {allowed_roles:'成员,部长,副社长,社长'};
    showModal('技能版本草稿',fields.map(([key,label])=>`<div class="form-group"><label for="skill-${key}">${esc(label)}</label><textarea id="skill-${key}" rows="${['instructions','requirements','output'].includes(key)?3:1}" style="width:100%">${esc(values[key]||'')}</textarea></div>`).join(''),async()=>{
      if(who!==identity())return false;
      const data={};fields.forEach(([key])=>data[key]=document.getElementById('skill-'+key).value);data.allowed_roles=data.allowed_roles.split(/[,，]/).map(x=>x.trim()).filter(Boolean);
      if(row?.status==='draft'){data.id=row.id;data.expected_revision=row.revision;}
      return managedWrite('save',data);
    });
  }
  async function managedWrite(action,data){
    if(!window.WinnerOperations){alert('操作回执组件未加载');return false;}
    const who=identity(),button=document.getElementById('modalConfirmBtn');if(button)button.disabled=true;
    try{const result=await window.WinnerOperations.submit('/api/governance/skills/'+action,data,currentUser);if(who!==identity())return false;if(!result.success){alert((result.message||'操作未通过')+(result.uncertain?' 请关闭表单，先查询原操作回执。':''));return false;}loadSkillOptions();return true;}finally{if(button?.isConnected)button.disabled=false;}
  }
  async function loadManagement(){
    const result=await rpc('/api/ai/skill-versions');if(result.stale)return;
    const list=document.getElementById('skillVersionsList');if(!result.success){list.textContent=result.message||'管理列表未能刷新';return;}
    managed=result.data;
    if(window.WinnerOperations)window.WinnerOperations.mount(document.getElementById('skillVersionsPanel'),currentUser,()=>loadSkillOptions());
    list.innerHTML=managed.map(row=>`<article class="assistant-citation"><strong>${esc(row.name)} · ${esc(row.version)}</strong><p>${esc(({draft:'待审核草稿',published:'已发布',withdrawn:'已撤回'})[row.status])}${row.is_default?' · 默认版本':''} · ${esc(row.data_scope==='authorized_knowledge'?'按权限检索知识':'仅使用用户材料')}</p><p>角色：${esc(row.allowed_roles.join('、'))} · ${esc(row.purpose)}</p><details><summary>输入、输出与生成要求</summary><pre>${esc(row.requirements)}\n${esc(row.output)}\n${esc(row.instructions)}\n失败处理：${esc(row.failure)}\n发布验证说明：${esc(row.validation_note||'内置基线/未填写')}</pre></details>${row.status==='draft'?`<button class="btn btn-gray" data-skill-action="edit" data-id="${esc(row.id)}">编辑草稿</button>`:`<button class="btn btn-gray" data-skill-action="copy" data-id="${esc(row.id)}">起草新版本</button>`}${currentUser.role==='社长'?(row.status==='draft'?`<button class="btn btn-gray" data-skill-action="publish" data-id="${esc(row.id)}">核验后发布</button>`:row.status==='published'?`<button class="btn btn-gray" data-skill-action="default" data-id="${esc(row.id)}">设为默认</button><button class="btn btn-gray" data-skill-action="withdraw" data-id="${esc(row.id)}">撤回版本</button>`:''):''}</article>`).join('');
  }
  async function jump(skill,text=''){
    await loadSkillOptions();const selected=versions.find(row=>row.id===skill&&row.is_default)||versions.find(row=>row.id===skill);if(!selected){alert('当前角色没有可用的该技能版本');return;}
    document.getElementById('skillSelector').value=selected.revision_id;await startSkillChat();document.getElementById('skillChatInput').value=text;document.getElementById('skillSelector').closest('.card').scrollIntoView({block:'start'});
  }
  window.aiGenerateProposal=()=>jump('project_proposal');window.aiGenerateDaily=()=>jump('daily_report');window.aiGenerateWeeklyReport=()=>jump('weekly_report');
  window.aiGenerateCompEval=()=>jump('gonogo',document.getElementById('aiCompInfo').value);window.aiMatchCompetition=()=>jump('match_competition',document.getElementById('aiMatchInfo').value);window.aiQueryPolicy=()=>jump('policy_qa',document.getElementById('aiPolicyQ').value);
  document.addEventListener('DOMContentLoaded',()=>{
    const knowledge=document.createElement('div');knowledge.id='knowledgeCitations';document.getElementById('knowledgeAnswer').after(knowledge);
    const sources=document.createElement('div');sources.id='skillCitations';document.getElementById('skillChatResult').after(sources);
    const check=document.createElement('button');check.className='btn btn-gray';check.textContent='查询本会话结果（不重新生成）';check.type='button';document.getElementById('skillChatResult').before(check);
    check.addEventListener('click',async()=>{if(!session){alert('没有当前会话，请先开始');return;}const result=await rpc('/api/ai/session-result?'+new URLSearchParams({session_id:session}));if(result.stale)return;if(result.ready)finalResult(result.result);else alert(result.message||'尚无结果');});
    const panel=document.createElement('section');panel.id='skillVersionsPanel';panel.className='card';panel.hidden=true;
    panel.innerHTML='<h3>小Win技能版本管理</h3><p>已发布版本不可改写。发布需填写实际验证依据；同一会话固定版本，撤回版本会阻止继续使用。</p><button class="btn btn-primary" data-skill-new>起草技能版本</button><div id="skillVersionsList"></div>';document.getElementById('page-ai').append(panel);
    panel.addEventListener('click',event=>{
      if(event.target.closest('[data-skill-new]')){managementForm();return;}
      const action=event.target.closest('[data-skill-action]');if(!action)return;const row=managed.find(x=>x.id===action.dataset.id);if(!row)return;
      if(action.dataset.skillAction==='edit'){managementForm(row);return;}if(action.dataset.skillAction==='copy'){managementForm({...row,status:'new',version:''});return;}
      const operation=action.dataset.skillAction,publish=operation==='publish',who=identity();
      showModal(publish?'发布技能版本':'核对技能默认/撤回操作',`<p>${esc(row.name)} ${esc(row.version)}</p><label>${publish?'实际验证过程、依据与限制':'操作原因（撤回默认版后须另选默认，不会自动回退）'}</label><textarea id="skillActionReason" rows="4" style="width:100%"></textarea>`,async()=>who!==identity()?false:managedWrite(publish?'publish':'control',publish?{id:row.id,expected_revision:row.revision,validation_note:document.getElementById('skillActionReason').value}:{id:row.id,action:operation,reason:document.getElementById('skillActionReason').value}));
    });
    window.addEventListener('storage',event=>{if(event.key==='token'||event.key==='user')window.WinnerAssistant.clear();});
  });
})();
