function packCards(){
 const byId=new Map(book.cards.map(x=>[x.id,x]));
 return Object.entries(book.cardVersions).map(([id,clock])=>{
  const c=byId.get(id);
  return {id,clock,event:c?{id,q:c.q,a:c.a,course:c.course||'',days:c.days,due:c.due,reps:c.reps,misses:c.misses}:null}
 })
}
function cardRows(rows){
 if(!Array.isArray(rows))throw Error();
 validate(rows.map(({id,clock})=>({id,clock,event:null})));
 return rows.map(({id,clock,event:c})=>{
  if(c===null)return {id,clock,event:null};
  const {q,a,days,due,course,reps,misses}=c;
  if(c.id!==id||typeof q!=='string'||!q.trim()||q.length>300||typeof a!=='string'||!a.trim()||a.length>1600||
   typeof course!=='string'||(course&&!/^[a-z0-9]{3,24}$/.test(course))||typeof due!=='string'||!valid(due)||
   ![days,reps,misses].every(n=>Number.isSafeInteger(n)&&n>=0)||days>365||misses>reps)throw Error();
  const old=book.cards.find(x=>x.id===id);
  return {id,clock,event:{id,q,a,course,days,due,reps,misses,note:old?.note||'',...(old?.doc?{doc:old.doc}:{})}}
 })
}
function trackCards(b,original){
 const old=new Map(original.cards.map(x=>[x.id,x]));
 const touch=id=>bump({me:b.me,clocks:b.cardVersions},id);
 for(const x of b.cards){
  if(JSON.stringify(x)!==JSON.stringify(old.get(x.id)))touch(x.id);
  old.delete(x.id)
 }
 for(const id of old.keys())touch(id)
}
let activeSlot=0;
function wireless(){
 view('可信设备同步');
 main.append(btn('可信设备协作空间',peerSpace,'soft'));
 if(!window.Campus?.network)return main.append(p('请在安卓应用内使用此功能'));
 let state;
 try{state=JSON.parse(Campus.network())}catch{return main.append(p('配对记录暂不可用，请重新打开'))}
 if(Campus.additions)main.append(btn('收件与冲突中心',inboxHub,'launch'));
 if(Campus.slot){
  try{Object.assign(state,JSON.parse(Campus.slot(activeSlot)))}catch{return main.append(p('设备记录暂不可读'))}
  main.append(row(...[0,1,2].map(i=>btn('设备 '+(i+1),()=>{activeSlot=i;wireless()},i===activeSlot?'primary':'soft'))))
 }
 if(Campus.rename&&state.paired){
  const name=field('本机备注',state.alias||'','text',20);
  const panel=el('details');
  panel.append(el('summary',state.alias||'为这台设备添加备注'),name,btn('保存备注',()=>{
   if(Campus.rename(val(name)))wireless();else flash('备注未保存，请检查长度')
  }));
  main.append(card(panel))
 }
 const kind=select('双方选择相同内容',['课表','记忆卡'],'课表');
 const mode=select('本机角色',['等待连接','连接对方'],state.role==='join'?'连接对方':'等待连接');
 const ip=field('等待端的局域网 IPv4',state.ips[0]||'');
 const code=field('首次配对码','','area',64),status=p(''),start=btn('开始同步',run,'primary');
 const discover=btn('自动发现等待端',()=>{
  status.textContent='正在查找局域网设备…';
  window.onNearby=(addr,id)=>{
   if(id)return;
   if(!ip.isConnected||val(mode)!=='连接对方')return;
   if(addr)ip.controlEl.value=addr;
   status.textContent=addr?'已发现候选地址，请核对后再连接':'未发现设备，请手动填写地址或检查网络'
  };
  Campus.discover(val(code))
 },'soft');
 const setMode=()=>{
  const host=val(mode)==='等待连接';
  discover.hidden=host||!Campus.discover;
  ip.controlEl.value=host?state.ips[0]||'':'';
  code.hidden=state.paired;code.controlEl.readOnly=host;
  code.controlEl.value=host&&!state.paired?Campus.invitation():'';
  if(host)code.controlEl.onclick=()=>code.controlEl.select();else code.controlEl.onclick=null
 };
 mode.controlEl.onchange=setMode;setMode();
 if(state.paired&&Campus.locate){
  const hint=p('两端选相同内容后各点一次。首次沿用上次成功的角色，另一端需在线。');
  const quick=btn('一键同步',()=>{
   if(state.pending)return flash('请先核对收件箱');
   if(val(mode)==='等待连接')return run();
   const request=key();
   const scope=val(kind);
   quick.disabled=discover.disabled=start.disabled=true;hint.textContent='正在查找这台配对设备…';
   window.onNearby=(addr,id)=>{
    if(id!==request||!quick.isConnected)return;
    window.onNearby=null;quick.disabled=discover.disabled=start.disabled=false;
    if(val(mode)!=='连接对方'||val(kind)!==scope){hint.textContent='选项已更改，请重新同步';return}
    if(!addr){hint.textContent='未发现配对设备。请让对方先等待，或在下方手动输入地址。';return}
    ip.controlEl.value=addr;run()
   };
   Campus.locate(request)
  },'primary');
  const quickCard=card(title(state.alias||'设备 '+(activeSlot+1)),hint,quick);
  quickCard.classList.add('quickSync');
  function refresh(){
   quick.disabled=discover.disabled=start.disabled=false;
   quick.textContent='一键同步 · '+val(kind);
   hint.textContent=state.pending?'有待处理的内容，请先查看收件箱。':val(mode)==='等待连接'?'本机等待 · 请让对端选择连接对方。':'自动发现已配对的等待端，找到后立即交换所选变化。';
  }
  const change=()=>{window.onNearby=null;Campus.stopTransfer();refresh()};
  kind.controlEl.addEventListener('change',change);mode.controlEl.addEventListener('change',change);
  refresh();main.append(quickCard);
  if(!state.role)hint.textContent='旧配对首次使用请指定一端等待、一端连接。成功后自动记住角色。'
 }
 main.append(card(title(state.paired?'已配对 · 个人设备':'首次配对'),p('两台手机连接同一可信 Wi-Fi。A 等待，B 输入 A 的地址和首次配对码。请私下传递配对码。首次成功后改用本机加密保存的凭据。'),
 kind,mode,ip,code,discover,p('开始即授权发送所选变化，接收端确认后才写入。记忆卡含问答及复习进度。原文、笔记和考试记录留在本机。'),start,status),
 btn('返回学习中心',study));
 if(state.paired&&Campus.slot){
  if(Campus.additions)main.append(card(title('仅自动合并全新记录'),p(state.merge?'已授权 · '+(state.merge==='cards'?'记忆卡':'课表'):'默认关闭。更新、删除与冲突仍须手动核对。'),
    btn(state.merge?'撤销新增授权':'允许自动合并新增',()=>confirmAction(state.merge?'关闭此设备自动合并？':'进入校园或学习空间时，自动保存该设备所选范围的纯新增批次？',()=>{
      if(Campus.additions(activeSlot,state.merge?'':val(kind)==='记忆卡'?'cards':'schedule'))wireless();else flash('设置未保存')
    }))));
  if(Campus.autoSync&&state.role){
   if(Campus.continuous)main.append(card(title('可信设备 · 点对点自动同步'),
    p(state.live?'已开启 · '+(state.auto==='cards'?'记忆卡':'课表')+' · '+(state.role==='wait'?'等待连接':'主动连接'):'配对后在两端选择同一范围。保存、网络恢复或前台定期检查时尝试直连。'),
    info('启用后替换此设备原有同步任务。接收后进入收件箱，纯新增自动合并须单独授权。'),
    btn(state.live?'停止点对点同步':'启用点对点同步',()=>confirmAction(state.live?'关闭此配对的自动传输？':'授权此设备通过局域网自动交换'+val(kind)+'？',()=>{
     if(Campus.continuous(state.live?'':val(kind)==='记忆卡'?'cards':'schedule'))wireless();else flash('请先成功配对并选择范围')
    }),'primary')));
   if(!state.live)main.append(card(title('回到首页时同步'),p(state.auto?'已开启 · '+(state.auto==='cards'?'记忆卡':'课表'):'仅在已配对的设备都在线时尝试。对端收到后仍需核对。'),
    btn(state.auto?'关闭自动同步':'授权自动同步',()=>confirmAction(state.auto?'停止此设备自动同步？':'替换此位置的后台任务，允许返回首页时自动交换所选内容？',()=>{
     if(Campus.autoSync(state.auto?'':val(kind)==='记忆卡'?'cards':'schedule'))wireless();else flash('请先完成一次前台配对同步')
    }),'soft')))
  }
  const setup=repeat=>confirmAction('授权后台按所选范围向这台设备发送最新变化？接收内容需手动合并。',()=>{
   if(Campus.schedule(val(kind)==='记忆卡'?'cards':'schedule',val(mode)==='等待连接',repeat))wireless();
   else flash('请先检查配对，同时只能有一台设备在后台等待连接')
  });
  main.append(card(title('后台同步'),info(state.scheduled||'未安排任务'),p(state.status||'使用已配对设备，建议一端等待、另一端连接。周期任务由系统调度，可能错过对端在线时段。'),
   row(btn('后台执行一次',()=>setup(false)),btn('周期同步',()=>setup(true))),btn('停止后台任务',()=>{Campus.unschedule();wireless()})));
  if(state.pending)main.append(card(title('有待合并的内容'),p('待处理期间暂停本设备的新任务。合并成功后自动清除本批内容。'),
    btn('查看收件箱',()=>{
     try{const raw=Campus.incoming(false),slot=activeSlot,data=JSON.parse(raw);preview(data.rows.split('\n').map(x=>JSON.parse(x)),data.kind==='cards',()=>Campus.ack(slot,raw))}
     catch{flash('收件内容无效')}
    },'primary'),btn('清空收件箱',()=>confirmAction('清空待处理增量？',()=>{Campus.incoming(true);wireless()}),'danger')))
 }
 if(state.paired)main.append(btn('解除本机配对',()=>confirmAction('本机将拒绝原设备连接。换设备前请两端分别解除。',()=>{
  if(Campus.forget())wireless();else flash('请先处理收件箱，再解除配对')
 }),'danger'));
 function run(){
  if(state.pending&&Campus.locate)return flash('请先核对收件箱');
  const host=val(mode)==='等待连接',cards=val(kind)==='记忆卡';
  if(!state.paired&&!/^[a-f0-9]{64}$/.test(val(code)))return flash('请核对 64 位配对码');
  const items=cards?packCards():packSchedule();
  if(items.length>3000)return flash('单次最多比较 3000 项');
  const index=items.map(x=>x.id+'\t'+Object.entries(x.clock).map(([id,n])=>id+':'+n).join(',')).join('\n');
  const rows=items.map(x=>JSON.stringify(x)).join('\n');
  const addr=val(ip),ticket=val(code);
  view('正在同步',true);
  const waiting=p(host?'等待另一台设备，90 秒内有效':'正在验证配对并比较版本');
  main.append(card(title(addr),waiting,btn('停止同步',wireless)));
  window.onTransfer=(payload,count)=>{
   if(!waiting.isConnected)return;
   window.onTransfer=null;
   if(!count){wireless();flash('连接失败，请核对地址、配对和同步范围');return}
   try{
    const records=payload?payload.split('\n').map(s=>JSON.parse(s)):[];
    preview(records,cards);
    main.prepend(p('已发送 '+count+' 项 · 收到 '+records.length+' 项。两端各自确认后生效。'))
   }catch{wireless();flash('收到无效数据，未保存')}
  };
  Campus.transfer(addr,host,ticket,cards?'cards':'schedule',index,rows)
 }
}

function decodeBatch(raw){
 const d=JSON.parse(raw);
 if(!['schedule','cards'].includes(d.kind))throw Error();
 const cards=d.kind==='cards',rows=d.rows.split('\n').map(x=>JSON.parse(x));
 return {cards,kind:d.kind,rows,list:changes(rows,cards)}
}
function acceptNewBatches(){
 if(!Campus.receive)return '';
 let saved=0,held=0;
 const original=activeSlot;
 try{
  for(let n=0;n<3;n++){
   try{
    const s=JSON.parse(Campus.slot(n));
    if(!s.paired||!s.pending||!s.merge)continue;
    const raw=Campus.incoming(false),{cards,kind,rows,list}=decodeBatch(raw);
    if(kind!==s.merge||!list.length||list.length!==rows.length||list.some(x=>x.here||x.conflict||!x.remote.event)){held++;continue}
    const next=copy(book);
    for(const {remote:r} of list){
     (cards?next.cards:next.events).push(r.event);
     (cards?next.cardVersions:next.clocks)[r.id]=r.clock
    }
    if(Object.keys(cards?next.cardVersions:next.clocks).length>3000||!Campus.receive(n,kind,raw,JSON.stringify(next))){held++;continue}
    book=next;saved+=list.length;
    if(!Campus.ack(n,raw))held++
   }catch{held++}
  }
 }finally{Campus.slot(original)}
 return saved||held?'自动合并 '+saved+' 项 · 待核对 '+held+' 批':''
}
function inboxHub(){
 view('收件与冲突中心');
 try{
  for(let n=0;n<3;n++){
   try{
    const s=JSON.parse(Campus.slot(n));
    if(!s.paired)continue;
    const box=card(title(s.alias||'设备 '+(n+1)),info(s.status||'暂无交换记录'));
    if(s.pending){
     const raw=Campus.incoming(false),{cards,list,rows}=decodeBatch(raw);
     box.append(p((cards?'记忆卡':'课表')+' · '+list.length+' 项变化 · '+list.filter(x=>x.conflict).length+' 项冲突 · '+list.filter(x=>!x.remote.event).length+' 项删除'),
      btn('逐项核对',()=>{activeSlot=n;Campus.slot(n);preview(rows,cards,()=>Campus.ack(n,raw))},'primary'))
    }else box.append(p('收件箱为空'));
    main.append(box)
   }catch{main.append(p('设备 '+(n+1)+' 内容不可读，已保留原件'))}
  }
 }finally{Campus.slot(activeSlot)}
 main.append(btn('返回同步',wireless))
}
