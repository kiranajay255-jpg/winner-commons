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
function wireless(){
 view('可信设备同步');
 if(!window.Campus?.network)return main.append(p('请在安卓应用内使用此功能'));
 let state;
 try{state=JSON.parse(Campus.network())}catch{return main.append(p('配对记录暂不可用，请重新打开'))}
 const kind=select('双方选择相同内容',['课表','记忆卡'],'课表');
 const mode=select('本机角色',['等待连接','连接对方'],'等待连接');
 const ip=field('等待端的局域网 IPv4',state.ips[0]||'');
 const code=field('首次配对码','','area',64),status=p(''),start=btn('开始同步',run,'primary');
 const setMode=()=>{
  const host=val(mode)==='等待连接';
  ip.controlEl.value=host?state.ips[0]||'':'';
  code.hidden=state.paired;code.controlEl.readOnly=host;
  code.controlEl.value=host&&!state.paired?Campus.invitation():'';
  if(host)code.controlEl.onclick=()=>code.controlEl.select();else code.controlEl.onclick=null
 };
 mode.controlEl.onchange=setMode;setMode();
 main.append(card(title(state.paired?'已配对 · 一台个人设备':'首次配对'),p('两台手机连接同一可信 Wi-Fi。A 等待，B 输入 A 的地址和首次配对码。请私下传递配对码。首次成功后改用本机加密保存的凭据。'),
 kind,mode,ip,code,p('开始即授权发送所选变化，接收端确认后才写入。记忆卡含问答及复习进度。原文、笔记和考试记录留在本机。'),start,status),
 btn('返回学习中心',study));
 if(state.paired)main.append(btn('解除本机配对',()=>confirmAction('本机将拒绝原设备连接。换设备前请两端分别解除。',()=>{
  if(Campus.forget())wireless();else flash('未能解除')
 }),'danger'));
 function run(){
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
