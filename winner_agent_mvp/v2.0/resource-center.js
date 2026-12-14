(function(){
  'use strict';
  const esc=v=>String(v??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const labels={pending:'待审核',published:'已发布',rejected:'已退回',archived:'已下架/已替代',withdrawn:'已撤回',resolved:'已复核'};
  const root=()=>document.getElementById('resourceCenter');
  const who=()=>currentUser?[currentUser.username,currentUser.role,currentUser.department||'',localStorage.getItem('token')||''].join('\n'):'';
  let view='published',page=1,data=null,epoch=0,loading=null,acting=false,focusId='';
  function clear(){
    epoch++;loading?.abort();loading=null;data=null;acting=false;focusId='';view='published';page=1;
    const el=root();if(!el)return;
    el.querySelector('[data-library-list]').replaceChildren();el.querySelector('[data-library-pages]').replaceChildren();el.querySelector('[data-library-state]').textContent='';
    el.querySelectorAll('input[data-library-filter]').forEach(input=>input.value='');
  }
  window.WinnerResources={clear};
  const message=text=>{root().querySelector('[data-library-state]').textContent=text;};
  const button=(label,action,row)=>`<button type="button" class="btn btn-gray" data-library-action="${action}" data-id="${esc(row.id)}">${esc(label)}</button>`;
  function render(){
    root().querySelectorAll('[data-library-view]').forEach(b=>b.classList.toggle('btn-primary',b.dataset.libraryView===view));
    root().querySelector('[data-library-list]').innerHTML=data.items.map(row=>{
      let content,actions='';
      if(view==='feedback'){
        content=`<p>${esc(row.kind)} · 提交人：${esc(row.owner)}</p><pre>${esc(row.comment)}</pre><p>处理结论：${esc(row.resolution||'等待复核')}</p>`;
        if(row.can_resolve)actions=button('复核并记录结论','resolve',row);
      }else{
        content=`<p>${esc(row.description)}</p><p>分类：${esc(row.category)} · 标签：${esc(row.tags.join('、')||'无')}</p><p>适用：${esc(row.audience)} · 范围：${esc(row.visibility==='department'?row.department+'部门':'社团成员')}</p><p>来源：${esc(row.source)} · 作者/机构：${esc(row.author||'未提供')}</p><p>访问条件：${esc(row.access)}</p><p>权利说明：${esc(row.rights)}</p><p>人工核验：${esc(row.checked_at||'尚未审核核验')} · 推荐人：${esc(row.owner)}</p><a href="${esc(row.url)}" target="_blank" rel="noopener noreferrer">前往原站 ↗</a><p>审核/下架说明：${esc(row.review_reason||row.archive_reason||row.withdraw_reason||'等待审核')}</p>`;
        if(row.status==='published')actions+=button(row.favorite?'取消收藏':'收藏','favorite',row)+button('反馈失效或权利问题','feedback',row);
        if(row.can_revise)actions+=button(row.status==='published'?'提交修订':'修改后重新投稿','revise',row);
        if(row.status==='pending'&&row.owner===currentUser.username)actions+=button('撤回待审投稿','withdraw',row);
        if(row.can_review&&row.status==='pending')actions+=button('核验并审核','review',row);
        if(row.can_review&&row.status==='published')actions+=button('人工下架','archive',row);
      }
      return `<article class="library-record" data-library-record="${esc(row.id)}"><div class="library-head"><h3>${esc(row.title)}</h3><span class="tag tag-blue">${esc(labels[row.status]||row.status)}</span></div>${content}<div class="library-actions">${actions}</div></article>`;
    }).join('')||'<p>当前权限和筛选条件下没有资源或待处理记录。</p>';
    root().querySelector('[data-library-pages]').innerHTML=`<button type="button" class="btn btn-gray" data-library-page="prev" ${page<=1?'disabled':''}>上一页</button><span>第 ${page} 页 · 共 ${data.total} 项</span><button type="button" class="btn btn-gray" data-library-page="next" ${page*data.size>=data.total?'disabled':''}>下一页</button>`;
    message(`主机更新时间：${data.generated_at}。资源审核仅在本内网发布，不会自动发布到官网或公众号。`);
    if(focusId){const record=[...root().querySelectorAll('[data-library-record]')].find(el=>el.dataset.libraryRecord===focusId);focusId='';if(record){record.setAttribute('tabindex','-1');record.focus({preventScroll:true});record.scrollIntoView({block:'center'});}else message('该事项可能已处理或不在当前页，请筛选或翻页核对。');}
  }
  window.loadResources=async function(){
    const identity=who();if(!identity||!root())return;
    loading?.abort();loading=new AbortController();const controller=loading,ticket=++epoch,timer=setTimeout(()=>controller.abort(),10000);
    data=null;root().querySelector('[data-library-list]').replaceChildren();root().querySelector('[data-library-pages]').replaceChildren();message('正在读取资源…');
    if(window.WinnerOperations)window.WinnerOperations.mount(root(),currentUser,()=>loadResources());
    try{
      const params=new URLSearchParams({view,page:String(page),size:'20',q:root().querySelector('[data-library-filter="q"]').value.trim(),category:root().querySelector('[data-library-filter="category"]').value.trim()});
      const response=await fetch('/api/resources?'+params,{headers:{Authorization:'Bearer '+localStorage.getItem('token')},cache:'no-store',signal:controller.signal}),payload=await response.json();
      if(ticket!==epoch||identity!==who())return;
      if(!response.ok||!payload.success)throw Error(payload.message||'资源读取失败');
      const user=payload.data.viewer;
      if(user.username!==currentUser.username||user.role!==currentUser.role||(user.department||'')!==(currentUser.department||''))throw Error('登录身份或权限已变化，请重新登录');
      data=payload.data;render();
    }catch(error){if(ticket===epoch&&identity===who())message(error.name==='AbortError'?'读取超时，请恢复连接后重试。':error.message);}
    finally{clearTimeout(timer);if(ticket===epoch)loading=null;}
  };
  async function form(title,fields,operation,values={},extra={}){
    const identity=who();
    const html=fields.map(([key,label,type='text',options=[]])=>`<div class="form-group"><label for="library-${key}">${esc(label)}</label>${type==='select'?`<select id="library-${key}">${options.map(option=>{const [value,text]=Array.isArray(option)?option:[option,option];return `<option value="${esc(value)}" ${values[key]===value?'selected':''}>${esc(text)}</option>`;}).join('')}</select>`:type==='textarea'?`<textarea id="library-${key}" rows="3">${esc(values[key]||'')}</textarea>`:`<input id="library-${key}" type="${type}" value="${esc(values[key]||'')}">`}</div>`).join('');
    showModal(title,html,async()=>{
      if(identity!==who()){alert('账号已变化，请关闭并重新打开表单。');return false;}
      if(!window.WinnerOperations){alert('操作回执未加载，请刷新');return false;}
      const body={...extra};fields.forEach(([key])=>body[key]=document.getElementById('library-'+key).value);
      if('tags' in body)body.tags=body.tags.split(/[,，]/).map(x=>x.trim()).filter(Boolean);
      const confirm=document.getElementById('modalConfirmBtn'),inputs=[...document.querySelectorAll('#dynamicModal input,#dynamicModal select,#dynamicModal textarea')];
      confirm.disabled=true;inputs.forEach(el=>el.disabled=true);let uncertain=false;
      try{
        const result=await window.WinnerOperations.submit('/api/governance/resources/'+operation,body,currentUser);
        if(identity!==who())return false;
        if(!result.success){uncertain=!!result.uncertain;alert((result.message||'未通过')+(uncertain?' 请关闭表单，先在资源中心查询原操作回执，勿重新投稿。':''));return false;}
        if(['create','revise','withdraw'].includes(operation)){view='mine';page=1;root().querySelectorAll('input[data-library-filter]').forEach(el=>el.value='');focusId=result.data?.id||'';}
        if(operation==='feedback'){view='feedback';page=1;root().querySelectorAll('input[data-library-filter]').forEach(el=>el.value='');focusId=result.data?.id||'';}
        loadResources();return true;
      }finally{confirm.disabled=uncertain;inputs.forEach(el=>{if(el.isConnected)el.disabled=uncertain;});}
    });
  }
  const fields=[['title','资源标题'],['url','HTTPS原始链接（不含密码或令牌）'],['description','整理说明与用途','textarea'],['category','分类'],['tags','标签（逗号分隔，最多8个）'],['source','来源/推荐依据'],['author','原作者或机构（可选）'],['audience','适用人群与前置条件'],['access','费用、登录、语言等访问条件','textarea'],['rights','许可/权利说明（只导航或转载须说明）','textarea'],['visibility','可见范围','select',[['club','社团成员'],['department','本部门']]]];
  window.openResourceRecord=function(id,kind,scope){clear();view=kind==='resource_feedback'?'feedback':scope==='action'?'review':'mine';page=1;focusId=id;switchPage('learning',document.querySelector('[onclick*=learning]'));};
  document.addEventListener('DOMContentLoaded',()=>{
    const el=root();if(!el)return;
    el.addEventListener('input',event=>{if(event.target.matches('[data-library-filter]')){epoch++;loading?.abort();data=null;el.querySelector('[data-library-list]').replaceChildren();el.querySelector('[data-library-pages]').replaceChildren();message('条件已变化，请点击查询。');}});
    el.addEventListener('click',async event=>{
      const tab=event.target.closest('[data-library-view]');if(tab){view=tab.dataset.libraryView;page=1;loadResources();return;}
      if(event.target.closest('[data-library-search]')){page=1;loadResources();return;}
      const next=event.target.closest('[data-library-page]');if(next&&!next.disabled){page+=next.dataset.libraryPage==='next'?1:-1;loadResources();return;}
      if(event.target.closest('[data-library-create]')){form('推荐学习资源（提交后待审核）',fields,'create',{visibility:'club'});return;}
      const action=event.target.closest('[data-library-action]');if(!action||acting)return;
      const row=data?.items.find(r=>r.id===action.dataset.id);if(!row)return;
      const extra={id:row.id,expected_revision:row.revision};
      acting=true;
      try{
        switch(action.dataset.libraryAction){
          case 'revise':await form('提交新修订（通过前原版继续展示）',fields,'revise',{...row,tags:row.tags.join(',')},extra);break;
          case 'review':await form('人工核对来源、访问条件与权利说明',[['choice','审核结论','select',[['approve','核验后发布到内网'],['reject','退回补充']]],['checked_at','人工核验日期','date'],['reason','核验依据与结论','textarea']],'review',{},extra);break;
          case 'feedback':await form('反馈问题（不自动下架）',[['kind','问题类型','select',['失效','过期','访问条件','权利问题','其他']],['comment','问题、复现方式与正确来源','textarea']],'feedback',{},extra);break;
          case 'resolve':await form('复核反馈并记录结论',[['choice','处理方式','select',[['keep','保留原资源'],['archive','下架对应版本']]],['reason','实际核验与处理结论','textarea']],'resolve',{},extra);break;
          case 'archive':case 'withdraw':await form(action.dataset.libraryAction==='archive'?'下架资源':'撤回待审投稿',[['reason','处理理由','textarea']],action.dataset.libraryAction,{},extra);break;
          case 'favorite':{
            if(!window.WinnerOperations)return;
            const identity=who(),result=await window.WinnerOperations.submit('/api/governance/resources/favorite',{id:row.id,enabled:!row.favorite},currentUser);
            if(identity!==who())return;
            if(!result.success)alert(result.message);else loadResources();break;
          }
        }
      }finally{acting=false;}
    });
    window.addEventListener('storage',event=>{if(event.key==='token'||event.key==='user')clear();});
    window.addEventListener('offline',()=>{clear();message('设备已离线，请恢复连接后查询。');});
  });
})();
