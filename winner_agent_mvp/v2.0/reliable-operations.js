(function(){
  'use strict';
  const prefix='winner.pending-operation.v1:';
  let epoch=0,changed=null,lastNotice='';
  const key=user=>prefix+user.username;
  const clone=value=>JSON.parse(JSON.stringify(value));
  const current=user=>{try{return typeof currentUser!=='undefined'&&currentUser&&currentUser.username===user.username&&JSON.parse(localStorage.getItem('user')||'null')?.username===user.username&&!!localStorage.getItem('token');}catch(_){return false;}};
  const unknown=(message='操作结果尚未确认，请先查询主机回执；不要重新填写并重复提交。')=>({success:false,uncertain:true,message});
  function read(user){const raw=sessionStorage.getItem(key(user));if(!raw)return [];const rows=JSON.parse(raw);if(!Array.isArray(rows)||rows.length>1)throw Error('待确认记录格式无效');return rows;}
  function save(user,rows){sessionStorage.setItem(key(user),JSON.stringify(rows));if(changed)changed();}
  function remove(user,id){save(user,read(user).filter(row=>row.operation_id!==id));}
  async function request(url,method,body){
    const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),12000);
    try{
      const headers={Authorization:'Bearer '+(localStorage.getItem('token')||'')};
      if(body)headers['Content-Type']='application/json';
      const response=await fetch(url,{method,headers,body:body?JSON.stringify(body):undefined,cache:'no-store',signal:controller.signal});
      const value=await response.json();
      if(response.status>=500||typeof value.success!=='boolean')return unknown();
      return {...value,http_status:response.status};
    }catch(_){return unknown();}
    finally{clearTimeout(timer);}
  }
  async function post(row,user){
    if(!current(user)||!read(user).some(p=>p.operation_id===row.operation_id))return unknown('登录状态或待确认记录已变化，未重试写入。');
    const started=epoch;
    const response=await request(row.route,'POST',{...clone(row.data),operation_id:row.operation_id});
    if(started!==epoch||!current(user))return unknown('登录状态已变化，请重新登录原账号核对主机记录。');
    if(!response.uncertain){lastNotice=response.success?'主机已确认本次操作。列表刷新失败时不需要重复提交。':'主机确认未通过：'+response.message;try{remove(user,row.operation_id);}catch(_){}return {...response,confirmed:true};}
    if(changed)changed();return response;
  }
  async function query(id,user){
    if(!current(user))return unknown('请用原账号重新登录后查询。');
    const started=epoch;
    const response=await request('/api/governance/operation-result?operation_id='+encodeURIComponent(id),'GET');
    if(started!==epoch||!current(user))return unknown('登录状态已变化，请用原账号核对回执。');
    if(response.uncertain||!response.success)return unknown(response.message||'无法查询主机，请稍后手动重试查询。');
    if(!response.data||!response.data.found)return {...unknown('主机尚未查到该编号；原请求可能仍在传输。可使用原编号和原内容重试。'),found:false};
    lastNotice=response.data.response.success?'主机已确认原操作执行成功，请查看最新业务状态。':'原操作未通过：'+response.data.response.message;
    try{remove(user,id);}catch(_){}
    return {...response.data.response,http_status:response.data.http_status,confirmed:true,found:true,completed_at:response.data.completed_at};
  }
  async function retry(id,user){
    const rows=read(user),row=rows.find(r=>r.operation_id===id);
    if(!row)return {success:false,message:'本标签页没有可重试的原始内容，请查询近期回执和业务记录。'};
    const response=await query(id,user);
    if(response.found!==false)return response;
    return post(row,user);
  }
  async function submit(route,data,user){
    if(!user||!user.username||!current(user))return {success:false,message:'请先登录。'};
    if(!route.startsWith('/api/governance/'))return {success:false,message:'该接口不支持回执重试。'};
    let row;
    try{
      if(read(user).length)return unknown('当前有未确认操作，请先在“操作回执”中查询或使用原编号重试，再提交新操作。');
      if(navigator.onLine===false)return {success:false,offline:true,message:'当前离线，本次没有发送；请保留表单，联网后再确认。'};
      row={operation_id:window.winnerOperationId(),route,data:clone(data),created_at:new Date().toISOString()};
      lastNotice='';
      save(user,[row]); // Refuse sending if the browser cannot retain the pending request.
    }catch(_){return {success:false,message:'无法保存待确认操作，请检查本标签页存储并保留表单；尚未发起新的写入。'};}
    try{return await post(row,user);}catch(_){return unknown();}
  }
  function clear(){
    epoch++;
    try{const keys=[];for(let i=0;i<sessionStorage.length;i++){const k=sessionStorage.key(i);if(k&&k.startsWith(prefix))keys.push(k);}keys.forEach(k=>sessionStorage.removeItem(k));}catch(_){}
    changed=null;lastNotice='';
  }
  function mount(page,user,onSettled){
    try{const others=[];for(let i=0;i<sessionStorage.length;i++){const k=sessionStorage.key(i);if(k&&k.startsWith(prefix)&&k!==key(user))others.push(k);}others.forEach(k=>sessionStorage.removeItem(k));}catch(_){}
    let panel=page.querySelector('[data-operation-panel]');
    if(!panel){panel=document.createElement('section');panel.dataset.operationPanel='';panel.className='governance-record';panel.setAttribute('aria-label','操作回执');page.prepend(panel);}
    const mounted=epoch;
    let note=lastNotice,busy=false,history=[];
    function draw(){
      if(mounted!==epoch)return;
      panel.replaceChildren();
      const title=document.createElement('h3');title.textContent='业务操作回执';panel.append(title);
      const info=document.createElement('p');info.textContent=note||'本回执覆盖规则、积分、商城、资源、技能管理与段落反馈。模型生成可查询本会话结果。待确认表单仅暂存于本标签页，退出登录会清除。主机回执是执行结果；刷新列表失败不等于提交失败。';panel.append(info);
      let rows;
      try{rows=read(user);}catch(_){info.textContent='本标签页待确认记录异常，请先核对主机近期回执和业务记录。';rows=[];}
      for(const row of rows){
        const label=document.createElement('p');label.style.overflowWrap='anywhere';label.textContent='结果未确认 · '+row.route+' · 编号 '+row.operation_id;panel.append(label);
        for(const [text,fn] of [['查询结果',()=>query(row.operation_id,user)],['使用原编号重试',async()=>{
          const found=await query(row.operation_id,user);
          if(found.found!==false)return found;
          if(!confirm('主机暂未查到回执。确认使用原操作编号和原表单内容重试？不会自动修改金额、原因或版本。'))return unknown('已保留待确认操作。');
          return post(row,user);
        }]]){
          const button=document.createElement('button');button.type='button';button.className='btn btn-gray';button.textContent=text;button.disabled=busy;
          button.onclick=async()=>{if(busy)return;busy=true;note='正在核对主机回执…';draw();try{
            const r=await fn();note=r.confirmed?(r.success?'主机已确认执行；列表将重新读取。':'主机确认未通过：'+r.message):(r.message||'结果未确认。');
            if(r.confirmed){await onSettled();return;}
          }catch(_){note='暂时无法核对，请保留操作编号。';}finally{busy=false;if(panel.isConnected)draw();}};
          panel.append(button);
        }
      }
      const recent=document.createElement('button');recent.type='button';recent.className='btn btn-gray';recent.textContent='查询本人近期回执';recent.disabled=busy;
      recent.onclick=async()=>{if(busy)return;busy=true;recent.disabled=true;
        try{
          const response=await request('/api/governance/operation-results','GET');
          if(mounted!==epoch||!current(user))return;
          if(!response.success){note=response.message||'近期回执暂不可用';return;}
          note='近期回执（仅表示该次执行结果，最新状态请查业务列表）：';history=response.data||[];
        }finally{busy=false;draw();}
      };panel.append(recent);
      for(const row of history){const line=document.createElement('p');line.style.overflowWrap='anywhere';line.textContent=`${row.completed_at} · ${row.success?'执行成功':'未通过'} · ${row.operation} · ${row.operation_id}`;panel.append(line);}
    }
    changed=draw;draw();
  }
  window.WinnerOperations={submit,query,retry,clear,mount,pending:user=>read(user).map(({data,...metadata})=>metadata),read:async url=>{const r=await request(url,'GET');return r.uncertain?{success:false,message:'暂时无法读取主机最新数据，请恢复连接后刷新。'}:r;}};
  if(window.addEventListener)window.addEventListener('storage',event=>{
    if(event.key!=='user')return;
    try{if(JSON.parse(event.oldValue||'null')?.username!==JSON.parse(event.newValue||'null')?.username)clear();}catch(_){clear();}
  });
})();
