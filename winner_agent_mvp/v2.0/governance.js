(function(){
  'use strict';
  const esc=v=>String(v??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  let state={},tab='points',busy=false,focusId='',loadVersion=0;
  window.resetGovernance=function(){
    loadVersion++;state={};focusId='';tab='points';
    const page=document.getElementById('page-governance');
    if(page){page.querySelector('[data-gov-body]').replaceChildren();page.querySelector('[data-gov-wallet]').replaceChildren();}
  };
  async function governedWrite(route,data){
    if(!route.startsWith('/api/governance/'))return apiPost(route,data);
    if(!window.WinnerOperations)return {success:false,message:'操作回执组件未加载，请刷新后再提交。'};
    return window.WinnerOperations.submit(route,data,currentUser);
  }
  async function governedRead(route){
    return window.WinnerOperations?window.WinnerOperations.read(route):apiGet(route);
  }
  const president=()=>currentUser?.role==='社长';
  const manager=()=>['部长','副社长','社长'].includes(currentUser?.role);
  const ruleOptions=()=>['请选择已发布规则',...(state.rules||[]).filter(r=>r.status==='published'&&r.usage_status==='current').map(r=>[r.id,r.title+' '+r.version])];
  const button=(label,action,id='')=>`<button class="btn btn-gray" data-gov-action="${esc(action)}" data-id="${esc(id)}">${esc(label)}</button>`;
  const card=(title,content,id='')=>`<article class="governance-record" data-gov-record="${esc(id)}"><h3>${esc(title)}</h3>${content}</article>`;
  const fields=(items,values={})=>'<div class="governance-form">'+items.map(([key,label,type='text',options=[]])=>`<div class="form-group"><label for="gov-${esc(key)}">${esc(label)}</label>${type==='select'?`<select id="gov-${esc(key)}">${options.map(o=>{const [value,label]=Array.isArray(o)?o:[o==='请选择已发布规则'?'':o,o];return `<option value="${esc(value)}" ${values[key]===value?'selected':''}>${esc(label)}</option>`;}).join('')}</select>`:type==='textarea'?`<textarea id="gov-${esc(key)}">${esc(values[key]||'')}</textarea>`:`<input id="gov-${esc(key)}" type="${esc(type)}" ${type==='checkbox'?(values[key]?'checked':''):`value="${esc(values[key]??'')}"`} ${type==='number'?'step="1"':''}>`}</div>`).join('')+'</div>';
  async function form(title,items,route,values={},extra={},onSaved=null){
    showModal(title,fields(items,values),async()=>{
      const data={...extra};
      for(const [key,,type] of items){const el=document.getElementById('gov-'+key);data[key]=type==='number'?Number(el.value):type==='checkbox'?el.checked:el.value;}
      if(route.includes('/mall/product')){for(const k of ['eligible_departments','eligible_members'])data[k]=(data[k]||'').split(',').map(x=>x.trim()).filter(Boolean);}
      let uncertain=false;const confirm=document.getElementById('modalConfirmBtn');confirm.disabled=true;const inputs=[...document.querySelectorAll('#dynamicModal input,#dynamicModal select,#dynamicModal textarea')].map(el=>[el,el.disabled]);inputs.forEach(([el])=>el.disabled=true);
      try{const r=await governedWrite(route,data);if(!r.success){uncertain=!!r.uncertain;if(uncertain){const cancel=document.querySelector('#dynamicModal .modal-footer .btn-gray');if(cancel)cancel.textContent='关闭表单（不撤销提交）';confirm.textContent='请先查询回执';}alert((r.message||'操作失败')+(uncertain?' 关闭表单不会撤销原操作，可在页面顶部查询回执。':r.http_status===409?' 请关闭表单，重新打开并核对最新数据。':''));if(r.http_status===409)await loadGovernance();return false;}loadGovernance().catch(()=>{});if(onSaved)onSaved();return true;}finally{confirm.disabled=uncertain;inputs.forEach(([el,disabled])=>{if(el.isConnected)el.disabled=disabled;});}
    });
  }
  function render(){
    const page=document.getElementById('page-governance');if(!page)return;
    const wallet=state.overview?.wallet||{};
    page.querySelector('[data-gov-wallet]').innerHTML=[['可用积分',wallet.available||0],['冻结积分',wallet.frozen||0],['余额',wallet.balance||0],['累计贡献',wallet.total_earned||0]].map(([a,b])=>`<div>${esc(a)}<strong>${esc(b)}</strong></div>`).join('');
    page.querySelectorAll('[data-gov-tab]').forEach(b=>b.classList.toggle('btn-primary',b.dataset.govTab===tab));
    let html='';
    const restrictions=state.overview?.restrictions||[];
    if(tab==='rules'){
      html=`<p>已发布规则不可改写；变更须新建版本并重新确认。草稿仅社长可见。</p>${president()?button('起草规则','rule-new'):''}`;
      html+=(state.rules||[]).map(r=>card(r.title,`<p class="governance-state">${esc(r.version)} · ${esc(({draft:'待审核草稿',scheduled:'待生效',current:'现行版本',superseded:'已被替代',invalid:'时间待核验'})[r.usage_status]||r.status)} · ${esc(r.effective_at||r.planned_effective_at||'发布时生效')}</p><p>适用范围：${esc(r.scope||r.category)} · 前版编号：${esc(r.supersedes||'独立规则')}</p><p>变更摘要：${esc(r.change_summary||'未填写/首版')}</p><pre>${esc(r.content)}</pre><details><summary>依据来源与确认记录</summary><pre>${esc(r.source)}\n本人确认：${esc(r.acknowledgement?.confirmed_at||'尚未确认本版本')}</pre></details>${r.status==='draft'?button('编辑草稿','rule-edit',r.id)+button('核对后发布','rule-publish',r.id):(r.usage_status==='current'&&!r.acknowledgement?button('确认此版本','rule-acknowledge',r.id):'')+(president()?button('起草下一版本','rule-next',r.id):'')}`,r.id)).join('');
    }else if(tab==='points'){
      html=`<p>申请时固定仅角色为社长的审核名单，本人及申请人回避。至少两名无冲突社长可审核，同意票必须严格过半；弃权、未投票和恰好50%均不通过。申请7个自然日到期。</p>${button('提交积分增减申请','points-new')}<p>现任社长：${esc((state.overview?.presidents||[]).join('、')||'未配置')}。旧单人加减接口已停用；历史待审记录须补齐来源后重新提交。</p>`;
      html+=restrictions.map(r=>card('功能限制 '+r.member_id+' · '+({active:'执行中',expired:'已到期，无须另行解除',released:'已审核解除'}[r.status]||r.status),`<pre>编号：${esc(r.id)}\n范围：${esc(r.scope)}\n期限：${esc(r.expires_at)}\n原因：${esc(r.reason)}\n解除条件：${esc(r.release_conditions)}</pre>`)).join('');
      html+=(state.requests||[]).slice().reverse().map(r=>card(`${r.member_id} ${r.amount>0?'+':''}${r.amount} 分 · ${r.kind}`,`<p>${esc(r.status)} · ${esc(r.impact)} · 依据版本 ${esc(r.rule_version)}</p><p>来源：${esc(r.source)}</p><pre>原因：${esc(r.reason)}\n证据：${esc(r.evidence)}\n原流水：${esc(r.origin_log_id||'无')}\nT/U/N：${esc(JSON.stringify(r.dimensions||{}))}</pre><p>固定名单：${esc(r.electorate.join('、')||'无')}；通过需 ${esc(r.quorum)} 票。${r.electorate.length<2?'审核人数不足，保持待审。':''}</p><p>到期：${esc(r.expires_at)}</p><details><summary>表决记录与流水</summary><pre>${esc((r.votes||[]).map(v=>v.username+'：'+v.choice+' — '+v.reason).join('\n')||'尚未表决')}\n入账流水：${esc(r.log_id||'未入账')}</pre></details>${r.status==='pending'&&president()&&r.electorate.includes(currentUser.username)&&!(r.votes||[]).some(v=>v.username===currentUser.username)?['agree','reject','abstain'].map((a,i)=>button(['同意','反对','弃权'][i],'vote-'+a,r.id)).join(''):''}${r.status==='pending'&&r.applicant===currentUser.username?button('撤回并重新补充','points-withdraw',r.id):''}`,r.id)).join('');
    }else if(tab==='mall'){
      html=`<p>先确认对应兑换规则，再申请冻结积分和库存。资格由负责人审核；虚拟奖励是报名或评估机会。实物须登记批准经费与采购凭证。</p>${president()?button('登记已批准经费','budget-new'):''}${manager()?button('上架新奖励','product-new'):''}`;
      html+=(state.products||[]).map(p=>card(p.name,`<p>${esc(p.price)} 积分 · 库存 ${esc(p.stock)} · 每人 ${esc(p.per_member_limit)} 件 · ${p.active?'在架':'已下架'}</p><pre>${esc(p.description)}\n资格：${esc(p.eligibility)}\n${p.opportunity_only?'仅提供机会，不保证最终资格。':''}\n到期：${esc(p.expires_at)}\n规则：${esc(p.rule_version)}</pre>${p.active?((state.rules||[]).some(r=>r.id===p.rule_id&&r.usage_status==='current')?button('冻结积分并申请','order-new',p.id):'<p>请负责人先将商品更新至现行规则后再开放兑换。</p>'):''}${president()?button('编辑商品','product-edit',p.id)+button('删除商品','product-delete',p.id):''}${president()&&p.active?button('下架','product-deactivate',p.id):''}`)).join('');
      html+='<h3>订单与履约</h3>';
      html+=(state.orders||[]).slice().reverse().map(o=>{
        const own=o.member_id===currentUser.username,process=manager()&&!own&&(currentUser.role!=='部长'||o.department===currentUser.department);let actions='';
        if(o.governance_version!=='V2.2')return card('历史订单 '+o.id,`<p>${esc(o.status)}。需核对历史扣分和库存，禁止直接套用新流程。</p>`);
        if(o.status==='待审批'&&process)actions+=button('资格核实后批准','order-approve',o.id)+button('拒绝并释放占用','order-reject',o.id);
        if(o.status==='已批准'&&process)actions+=button('记录发放凭证并扣分','order-deliver',o.id);
        if(['待审批','已批准'].includes(o.status)&&(own||['副社长','社长'].includes(currentUser.role)))actions+=button('取消并释放占用','order-cancel',o.id);
        if(o.status==='待确认'&&own)actions+=button('确认收到','order-confirm',o.id);
        if(['待确认','已完成'].includes(o.status)&&president()&&!own)actions+=button('核实退回并退款','order-refund',o.id);
        return card(o.product_name+' · '+o.member_id,`<p>${esc(o.status)} · ${esc(o.price)} 积分</p><pre>订单：${esc(o.id)}\n资格核实：${esc(o.eligibility_evidence||'待核实')}\n发放凭证：${esc(o.delivery_evidence||'尚未发放')}\n处理结论：${esc(o.last_reason||'')}\n扣分/退款流水：${esc(o.point_log_id||'无')} / ${esc(o.refund_log_id||'无')}</pre>${actions}`,o.id);
      }).join('');
      if(president())html+='<h3>经费批准登记</h3>'+(state.overview?.budgets||[]).map(b=>card(b.title,`<p>${esc((b.amount_cents/100).toFixed(2))} 元 · ${esc(b.id)}</p><pre>批准来源：${esc(b.source)}\n凭证：${esc(b.evidence)}</pre>`)).join('');
    }else if(tab==='maintenance'){
      const info=state['maintenance-status'],last=info?.last_result;
      html=`<p>自动任务：${info?.worker_active?'已随局域网主机运行，每60秒核对一次':'当前进程未启用自动任务，请使用局域网启动器'}</p><p>只处理到期状态与已占库存，不自动批准申请、发放奖励或退款。</p>`;
      if(last){html+=card('最近一次到期核对',`<p>检查时间：${esc(last.checked_at)} · 最近成功执行：${esc(last.last_success_at||'尚无')}</p>${last.error?`<p>任务失败，事务已回滚：${esc(last.error)}</p>`:`<p>订单到期 ${esc(last.orders?.changed||0)}；积分申请到期 ${esc(last.requests?.changed||0)}；功能限制到期 ${esc(last.restrictions?.changed||0)}</p><pre>${esc(['orders','requests','restrictions'].flatMap(k=>last[k]?.errors||[]).join('\n')||'没有待核对异常')}</pre>`}`);}else html+='<p>尚无任务记录。</p>';
      if(president())html+=button('立即核对到期事项','maintenance-run');
    }else if(tab==='knowledge'){
      html=`<p>在检索前过滤部门、项目及保密权限。发布修订后原版本归档；问答显示版本和段落来源。保密资料只有作者及授权名单可读，管理职级不自动放行。</p>${button('提交知识候选','knowledge-new')}<input class="governance-search" data-gov-search placeholder="搜索已发布知识"><button class="btn btn-gray" data-gov-action="knowledge-search">检索来源</button><div data-gov-results></div>`;
      html+=(state.assets||[]).map(a=>card(a.title,`<p>V${esc(a.version)} · ${esc(a.status)} · ${esc(a.effective_at||'旧记录待核对/尚未发布')}</p><p>部门：${esc(a.metadata?.department||'通用')} · ${esc(a.metadata?.confidentiality||'普通')} · 项目：${esc(a.metadata?.project_id||'无')}</p><p>来源：${esc(a.source_url||a.source_type)}；修订依据：${esc(a.revision_source||'首版')}</p>${button('查看资料','knowledge-detail',a.id)}${a.status==='已发布'?button('反馈纠错','knowledge-feedback',a.id)+button('提交下一版本','knowledge-revise',a.id):''}${manager()&&a.status==='待审核'?button('审核发布','knowledge-publish',a.id):''}${manager()&&['待审核','已发布'].includes(a.status)?button('归档','knowledge-archive',a.id):''}`,a.id)).join('');
      if(state.knowledgeError)html+='<p>'+esc(state.knowledgeError)+'</p>';
      html+='<h3>纠错反馈</h3>'+(state.feedbacks||[]).map(f=>card('资料反馈 '+f.asset_id,`<pre>${esc(f.comment)}\n${esc(f.status)}：${esc(f.resolution||'等待复核')}</pre>${manager()&&f.status==='待处理'?button('记录处理结论','feedback-resolve',f.id):''}`,f.id)).join('');
    }
    page.querySelector('[data-gov-body]').innerHTML=html||'<p>暂无记录</p>';
    if(focusId){const target=[...page.querySelectorAll('[data-gov-record]')].find(el=>el.dataset.govRecord===focusId);focusId='';if(target){target.classList.add('todo-focus');target.setAttribute('tabindex','-1');target.focus({preventScroll:true});target.scrollIntoView({block:'center'});}else{const note=document.createElement('p');note.className='governance-notice';note.textContent='该记录已变化或当前无权访问，请核对最新列表。';page.querySelector('[data-gov-body]').prepend(note);}}
  }
  window.openGovernanceRecord=function(nextTab,id){
    if(!['points','mall','knowledge'].includes(nextTab))return;
    tab=nextTab;focusId=id;switchPage('governance',document.querySelector('[onclick*=governance]'));
  };
  window.loadGovernance=async function(){
    const version=++loadVersion,who=currentUser?.username,token=localStorage.getItem('token');
    const valid=()=>version===loadVersion&&who===currentUser?.username&&token===localStorage.getItem('token');
    const page=document.getElementById('page-governance');if(window.WinnerOperations)window.WinnerOperations.mount(page,currentUser,()=>loadGovernance());page.querySelector('[data-gov-body]').textContent='正在读取治理记录…';page.querySelector('[data-gov-wallet]').textContent='正在读取主机最新账户…';
    const paths=['overview','rules','requests','products','orders'];
    if(['社长','副社长'].includes(currentUser?.role))paths.push('maintenance-status');
    const results=await Promise.all(paths.map(p=>governedRead('/api/governance/'+p)));
    if(!valid())return;
    for(let i=0;i<paths.length;i++){if(!results[i].success){page.querySelector('[data-gov-body]').textContent=results[i].message||'加载失败';page.querySelector('[data-gov-wallet]').textContent='账户数据未能刷新，请恢复连接后重试查询。';return;}state[paths[i]]=results[i].data;}
    const [assets,feedbacks]=await Promise.all([governedRead('/api/knowledge/assets'),governedRead('/api/knowledge/feedbacks')]);if(!valid())return;state.assets=assets.success?assets.data||[]:[];state.feedbacks=feedbacks.success?feedbacks.data||[]:[];state.knowledgeError=assets.success&&feedbacks.success?'':'知识与反馈未能完整刷新，请恢复连接后再查询。';render();
  };
  window.openArchivedProductRestore=async function(candidate,onSaved){
    if(!president())return;
    const who=currentUser.username,token=localStorage.getItem('token'),rules=await governedRead('/api/governance/rules');
    if(who!==currentUser?.username||token!==localStorage.getItem('token'))return;
    if(!rules.success){alert(rules.message||'无法核对规则');return;}state.rules=rules.data;
    const locked=['stock','price','per_member_limit','eligible_departments','eligible_members','budget_id','unit_cost_cents','procurement_evidence'];
    const values={...candidate,eligible_departments:(candidate.eligible_departments||[]).join(','),eligible_members:(candidate.eligible_members||[]).join(','),reason:'',confirmed:false};
    await form('恢复归档商品（恢复后保持下架）',[['stock','当前可用库存（保留）','number'],['price','积分价格（保留）','number'],['per_member_limit','每人限额（保留）','number'],['eligible_departments','资格部门（保留）'],['eligible_members','资格名单（保留）'],['budget_id','采购经费（保留）'],['unit_cost_cents','采购单价分（保留）','number'],['procurement_evidence','采购凭据（请复核，保留）','textarea'],['rule_id','核对后的现行兑换规则','select',ruleOptions()],['expires_at','新的有效期（含时区）'],['eligibility','重新核对资格与排期','textarea'],['source','当前提供方与事实来源','textarea'],['reason','恢复依据与核验结论','textarea'],['confirmed','已核对库存、资格名单、限额、规则及采购约束；恢复不自动上架','checkbox']],'/api/governance/mall/product/restore',values,{id:candidate.id,expected_revision:candidate.revision||1,expected_stock:candidate.stock},onSaved);
    locked.forEach(key=>{const el=document.getElementById('gov-'+key);if(el)el.disabled=true;});
  };
  const reasonForm=(title,path,extra)=>form(title,[['reason','依据、证据或处理理由','textarea']],path,{},extra);
  async function act(action,id){
    const route='/api/governance/';
    if(action==='maintenance-run'){if(!confirm('核对已到期事项并释放其有效占用？此操作不会批准或发放奖励。'))return;const r=await governedWrite(route+'maintenance/run',{});if(!r.success)alert(r.message);await loadGovernance();return;}
    if(['rule-new','rule-edit','rule-next'].includes(action)){const original=(state.rules||[]).find(r=>r.id===id)||{};const r=action==='rule-next'?{...original,version:'',supersedes:original.id,planned_effective_at:'',change_summary:''}:original;const parents=[['','独立规则（不替代旧版）'],...(state.rules||[]).filter(x=>x.status==='published').map(x=>[x.id,x.title+' '+x.version])];return form('规则草稿（请核对实际流程）',[['title','规则标题'],['version','版本'],['category','适用类别'],['scope','适用范围（留空沿用类别或前版）'],['supersedes','替代的前版','select',parents],['change_summary','变化摘要与适用说明','textarea'],['planned_effective_at','计划生效时间（含时区，留空发布时生效）'],['content','正文','textarea'],['source','制度与事实来源','textarea']],route+'rule/create',r,action==='rule-edit'?{id}:{});}
    if(action==='rule-publish'){if(!confirm('确认正文已补齐实际流程、联系人及制度依据，发布为正式版本？'))return;const r=await governedWrite(route+'rule/publish',{id,confirmed:true});if(!r.success)alert(r.message);else await loadGovernance();return;}
    if(action==='rule-acknowledge'){const r=await governedWrite(route+'rule/acknowledge',{id});alert(r.success?'已确认该规则版本':r.message);return;}
    if(action==='points-new')return form('提交积分增减申请',[['member_id','成员账号'],['kind','调整类型','select',['工作积分','成果奖励','补发补差','纠错冲正','违规扣分','申诉更正','功能限制','限制解除']],['amount','变化积分（扣分填负数）','number'],['impact','影响范围','select',['余额与贡献','仅余额']],['T','工作量档 T（工作积分必填）','number'],['U','紧急度档 U（工作积分必填）','number'],['N','性质档 N（工作积分必填）','number'],['rule_id','已发布规则依据','select',ruleOptions()],['source','任务或成果来源'],['evidence','事实证据与验收记录','textarea'],['reason','调整原因','textarea'],['origin_log_id','原流水或原限制编号（冲正/申诉/解除必填）'],['restriction_scope','限制范围（仅功能限制填写）','select',[['','不限制'],['mall','暂停兑换'],['task_claim','暂停接任务']]],['restriction_until','限制截止（含时区，最长30日）'],['release_conditions','解除条件与申诉方式','textarea']],route+'points/propose',{member_id:currentUser.username,T:1,U:1,N:1},{request_key:window.winnerOperationId()});
    if(action.startsWith('vote-'))return reasonForm('社长表决理由',route+'points/vote',{id,choice:action.slice(5)});
    if(action==='points-withdraw')return reasonForm('撤回积分申请',route+'points/withdraw',{id});
    if(action==='budget-new')return form('登记经费批准记录',[['title','预算或采购事项'],['amount_cents','已批准额度（单位分，100分=1元）','number'],['source','批准文件或会议决议'],['evidence','实际批准凭证与保管位置','textarea']],route+'mall/budget');
    if(action==='product-new'||action==='product-edit'){
      const editing=action==='product-edit',p=editing?(state.products||[]).find(x=>x.id===id):null;
      if(editing&&!p){alert('商品已变化，请刷新');return;}
      const items=[['name','奖励名称'],['description','用途与具体内容','textarea'],['resource_type','奖励分类'],['reward_kind','奖励性质','select',[['virtual','虚拟机会'],['physical','实物奖励']]],['opportunity_only','虚拟奖励仅提供机会','checkbox'],['price','积分价格','number'],['stock','可提供库存','number'],['per_member_limit','每人限额','number'],['rule_id','兑换规则版本','select',ruleOptions()],['eligibility','资格、排期与取消条件','textarea'],['source','奖励提供方与事实来源'],['eligible_departments','可兑换部门（英文逗号分隔，留空不限）'],['eligible_members','资格名单账号（英文逗号分隔，留空不限）'],['budget_id','实物经费记录ID'],['unit_cost_cents','实物采购单价（单位分）','number'],['procurement_evidence','报价、采购与报销凭证','textarea'],['expires_at','有效期（例 2026-12-31T23:59:00+08:00）'],['active','立即上架','checkbox']];
      if(editing)items.push(['reason','修改原因与核验依据','textarea']);
      const values=editing?{...p,eligible_departments:(p.eligible_departments||[]).join(','),eligible_members:(p.eligible_members||[]).join(',')}:{stock:1,per_member_limit:1,unit_cost_cents:0,opportunity_only:true,active:true};
      await form(editing?'编辑商品（库存为当前可兑换余量）':'上架奖励（资格与预算先核实）',items,route+(editing?'mall/product/update':'mall/product'),values,editing?{id,expected_revision:p.revision||1,expected_stock:p.stock}:{});
      if(editing){for(const key of ['reward_kind',...(p.reward_kind==='physical'?['budget_id','unit_cost_cents']:[])])document.getElementById('gov-'+key).disabled=true;}
      return;
    }
    if(action==='product-delete'){
      const p=(state.products||[]).find(x=>x.id===id);if(!p)return;
      if(!confirm('删除商品“'+p.name+'”？商品会从列表移除，历史订单仍可履约、取消或退款，采购预算记录保留。'))return;
      return form('删除商品',[['reason','删除原因','textarea']],route+'mall/product/delete',{}, {id,expected_revision:p.revision||1});
    }
    if(action==='product-deactivate')return reasonForm('下架奖励',route+'mall/deactivate',{id});
    if(action==='order-new'){if(!confirm('将冻结所需积分并占用1件库存，确认申请？'))return;const r=await governedWrite(route+'mall/create',{product_id:id,request_key:window.winnerOperationId()});if(!r.success)alert(r.message);else await loadGovernance();return;}
    if(action.startsWith('order-'))return reasonForm('订单处理（请记录实际凭证）',route+'mall/action',{id,action:action.slice(6)});
    if(action==='knowledge-new')return form('知识候选',[['title','标题'],['content','正文','textarea'],['source_type','来源说明'],['source_url','原始来源链接或文件编号'],['department','归属部门（通用资料留空）'],['confidentiality','资料范围','select',['普通','保密']],['project_id','所属项目ID（可选）'],['allowed_members','授权账号（英文逗号分隔）']],'/api/knowledge/create');
    if(action==='knowledge-detail'||action==='knowledge-revise'){
      const r=await governedRead('/api/knowledge/detail?id='+encodeURIComponent(id));if(!r.success){alert(r.message);return;}
      if(action==='knowledge-detail'){showModal('资料与版本',`<p>V${esc(r.data.asset.version)} · ${esc(r.data.asset.status)}</p><pre style="white-space:pre-wrap">${esc(r.data.content)}</pre>`,async()=>true);return;}
      return form('提交修订，审核通过后替换旧版',[['content','修订正文','textarea'],['source','修订依据与变化说明','textarea']],'/api/knowledge/revise',{content:r.data.content},{asset_id:id});
    }
    if(action==='knowledge-feedback')return form('反馈资料错误或过期',[['comment','问题、正确来源与证据','textarea']],'/api/knowledge/feedback',{}, {asset_id:id});
    if(action==='feedback-resolve')return reasonForm('复核后记录结论','/api/knowledge/feedback/resolve',{id});
    if(action==='knowledge-publish'||action==='knowledge-archive')return reasonForm('知识审核依据','/api/knowledge/transition',{asset_id:id,status:action==='knowledge-publish'?'已发布':'已归档'});
    if(action==='knowledge-search'){
      const q=document.querySelector('[data-gov-search]').value;const r=await governedRead('/api/knowledge/search?q='+encodeURIComponent(q));document.querySelector('[data-gov-results]').innerHTML=(r.data||[]).map(x=>card(x.asset.title,`<pre>${esc(x.content)}</pre><p>V${esc(x.asset.version)} · 段落 ${esc(x.locator?.paragraph)} · ${esc(x.asset.source_url||x.asset.source_type)}</p>${button('反馈纠错','knowledge-feedback',x.asset.id)}`)).join('')||'<p>未找到可访问的已发布依据</p>';return;
    }
  }
  document.addEventListener('DOMContentLoaded',()=>{
    const page=document.getElementById('page-governance');if(!page)return;
    page.addEventListener('click',async e=>{const t=e.target.closest('[data-gov-tab]');if(t){tab=t.dataset.govTab;render();return;}const b=e.target.closest('[data-gov-action]');if(!b||busy)return;busy=true;b.disabled=true;try{await act(b.dataset.govAction,b.dataset.id);}finally{busy=false;b.disabled=false;}});
    const app=document.getElementById('mainApp');new MutationObserver(()=>{if(app.style.display!=='none'&&currentUser&&new URLSearchParams(location.search).get('view')==='governance')switchPage('governance',document.querySelector('[onclick*=governance]'));}).observe(app,{attributes:true,attributeFilter:['style']});
  });
})();
