(function(){
  'use strict';
  const esc=v=>String(v??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  let version=0,request=null,data=null,page=1,kind='all',scope='all',timer=null;
  const identity=()=>currentUser ? [currentUser.username,currentUser.role,currentUser.department||'',localStorage.getItem('token')||''].join('\n') : '';
  const panel=()=>document.getElementById('page-todos');
  const active=()=>panel()?.classList.contains('active') && !document.hidden;
  const badge=()=>document.getElementById('todoCountBadge');
  function clear(){
    version++;request?.abort();request=null;clearTimeout(timer);data=null;page=1;kind='all';scope='all';
    if(badge())badge().textContent='';
    const root=panel();if(root){root.querySelector('[data-todo-list]').replaceChildren();root.querySelector('[data-todo-summary]').replaceChildren();root.querySelector('[data-todo-state]').textContent='';root.querySelector('[data-todo-pages]').replaceChildren();root.querySelector('[data-todo-kind]').value='all';root.querySelector('[data-todo-scope]').value='all';}
  }
  function schedule(){clearTimeout(timer);if(identity())timer=setTimeout(()=>document.hidden?schedule():load(active()),60000);}
  function render(){
    const root=panel();if(!root||!data)return;
    const summary=data.summary;
    root.querySelector('[data-todo-summary]').innerHTML=[['待我处理',summary.action],['等待他人',summary.waiting],['24小时内到期',summary.due_soon],['到期待核验',summary.blocked]].map(([label,value])=>`<div class="stat-card"><div class="label">${esc(label)}</div><div class="value">${esc(value)}</div></div>`).join('');
    root.querySelector('[data-todo-list]').innerHTML=data.items.map(row=>`<article class="todo-record${row.due_soon?' todo-soon':''}"><div class="todo-record-head"><span class="tag ${row.scope==='action'?'tag-blue':'tag-gray'}">${esc(row.label)}</span><span>${esc(row.category)}</span></div><h3>${esc(row.title)}</h3><p>处理职责：${esc(row.responsibility)}</p><p>来源：${esc(row.source||'原流程记录')} · 状态：${esc(row.status)}</p><p>${row.due_at?'期限：'+esc(row.due_at):'原流程未设截止时间'}</p><p class="todo-record-id">记录编号：${esc(row.record_id)}</p><button type="button" class="btn btn-primary" data-todo-open="${esc(row.id)}">查看原流程</button></article>`).join('')||'<div class="card">当前筛选下没有待办。</div>';
    root.querySelector('[data-todo-pages]').innerHTML=`<button type="button" class="btn btn-gray" data-todo-page="prev" ${page<=1?'disabled':''}>上一页</button><span>第 ${esc(page)} 页 · 共 ${esc(data.total)} 项</span><button type="button" class="btn btn-gray" data-todo-page="next" ${page*data.size>=data.total?'disabled':''}>下一页</button>`;
    root.querySelector('[data-todo-state]').textContent=`主机更新时间：${data.generated_at}。统计为本人全部待办，列表按所选条件筛选。`;
  }
  async function load(showPage){
    const who=identity();if(!who)return;
    const root=panel();if(!root)return;
    request?.abort();const controller=new AbortController();request=controller;
    const ticket=++version,timeout=setTimeout(()=>controller.abort(),10000);
    // Clear actionable links while refreshing; a failed refresh never displays
    // an old list as current work, nor converts a failure into a zero badge.
    data=null;root.querySelector('[data-todo-list]').replaceChildren();root.querySelector('[data-todo-summary]').replaceChildren();root.querySelector('[data-todo-pages]').replaceChildren();
    root.querySelector('[data-todo-state]').textContent='正在读取主机待办…';
    if(badge()){badge().textContent='…';badge().title='正在更新待办数量';}
    try{
      const params=new URLSearchParams({kind,scope,page:String(page),size:'20'});
      const response=await fetch('/api/todos?'+params,{headers:{Authorization:'Bearer '+localStorage.getItem('token')},cache:'no-store',signal:controller.signal});
      const result=await response.json();
      if(ticket!==version||identity()!==who)return;
      if(!response.ok||!result.success)throw new Error(result.message||'待办读取失败');
      const viewer=result.data.viewer;
      if(!viewer||viewer.username!==currentUser.username||viewer.role!==currentUser.role||(viewer.department||'')!==(currentUser.department||''))throw new Error('登录身份或权限已变化，请重新登录后查看待办。');
      data=result.data;
      if(page>1&&!data.items.length){page=1;return load(showPage);}
      if(badge()){badge().textContent=data.summary.action?String(data.summary.action):'';badge().title='待我处理 '+data.summary.action+' 项';}
      if(showPage||active())render();
    }catch(error){
      if(ticket!==version||identity()!==who)return;
      if(badge()){badge().textContent='!';badge().title='待办暂未更新，请打开待办中心重试';}
      root.querySelector('[data-todo-state]').textContent=error.name==='AbortError'?'连接超时，请恢复主机连接后刷新待办。':error.message;
    }finally{
      clearTimeout(timeout);
      if(ticket===version){request=null;schedule();}
    }
  }
  window.WinnerTodos={clear,refresh:()=>{clear();return load(false);}};
  window.loadTodos=()=>load(true);
  document.addEventListener('DOMContentLoaded',()=>{
    const root=panel();if(!root)return;
    root.addEventListener('change',event=>{
      if(!event.target.matches('[data-todo-kind],[data-todo-scope]'))return;
      kind=root.querySelector('[data-todo-kind]').value;scope=root.querySelector('[data-todo-scope]').value;page=1;load(true);
    });
    root.addEventListener('click',event=>{
      const open=event.target.closest('[data-todo-open]');
      if(open){const row=data?.items.find(item=>item.id===open.dataset.todoOpen);if(row&&identity()){if(row.destination==='learning')window.openResourceRecord(row.record_id,row.kind,row.scope);else window.openGovernanceRecord(row.tab,row.record_id);}return;}
      if(event.target.closest('[data-todo-refresh]')){load(true);return;}
      const next=event.target.closest('[data-todo-page]');if(next&&!next.disabled){page+=next.dataset.todoPage==='next'?1:-1;load(true);}
    });
    document.addEventListener('visibilitychange',()=>{if(!document.hidden&&identity())load(active());});
    window.addEventListener('online',()=>{if(identity())load(active());});
    window.addEventListener('offline',()=>{
      version++;request?.abort();request=null;data=null;
      root.querySelector('[data-todo-list]').replaceChildren();root.querySelector('[data-todo-summary]').replaceChildren();root.querySelector('[data-todo-pages]').replaceChildren();
      root.querySelector('[data-todo-state]').textContent='设备已离线，恢复连接后刷新待办。';if(badge()){badge().textContent='!';badge().title='设备已离线';}
    });
    window.addEventListener('storage',event=>{if(event.key==='token'||event.key==='user')clear();});
  });
})();
