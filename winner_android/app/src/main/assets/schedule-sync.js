// Each event has a version vector. A missing event with a clock is a deletion.
function bump(b,id){
 const clock=b.clocks[id]??={};
 clock[b.me]=(clock[b.me]||0)+1
}
function track(b,original){
 const before=new Map(original.events.map(e=>[e.id,e]));
 for(const e of b.events){
  if(JSON.stringify(e)!==JSON.stringify(before.get(e.id)))bump(b,e.id);
  before.delete(e.id)
 }
 for(const id of before.keys())bump(b,id)
}
function packSchedule(){
 const clocks=copy(book.clocks),events=new Map(book.events.map(e=>[e.id,e]));
 for(const e of book.events)clocks[e.id]??={[book.me]:1};
 return Object.entries(clocks).map(([id,clock])=>({id,clock,event:events.get(id)||null}))
}
function validate(rows){
 const ids=new Set(),idOK=id=>typeof id==='string'&&/^[a-z0-9]{3,24}$/.test(id)&&!Object.hasOwnProperty.call(Object.prototype,id);
 const time=s=>typeof s==='string'&&/^([01]\d|2[0-3]):[0-5]\d$/.test(s);
 const text=(s,n)=>typeof s==='string'&&s.length<=n;
 if(!Array.isArray(rows)||rows.length>3000)throw Error();
 for(const {id,clock,event:e} of rows){
  if(!idOK(id)||ids.has(id)||!clock||typeof clock!=='object'||Array.isArray(clock)||!Object.keys(clock).length||
    Object.entries(clock).some(([k,n])=>!idOK(k)||!Number.isSafeInteger(n)||n<=0||n>1e12))throw Error();
  ids.add(id);
  if(e===null)continue;
  if(e.id!==id||Object.keys(e).sort().join()!=='begin,date,end,finish,id,kind,name,place,rule,skip'||
     !text(e.name,56)||!e.name.trim()||!text(e.place,100)||!['课程','考试','个人','会议'].includes(e.kind)||
     !['单次','每天','每周','单周','双周','每月'].includes(e.rule)||!time(e.begin)||!time(e.finish)||e.begin>=e.finish||
     ![e.date,e.end].every(s=>typeof s==='string'&&valid(s))||e.date>e.end||
     !Array.isArray(e.skip)||!e.skip.every(s=>typeof s==='string'&&valid(s)))throw Error()
 }
 return rows
}
function changes(rows,cards=false){
 const local=new Map((cards?packCards():packSchedule()).map(r=>[r.id,r])),out=[];
 const covers=(a,b)=>Object.entries(b).every(([k,n])=>(a[k]||0)>=n);
 for(const remote of (cards?cardRows(rows):validate(rows))){
  const here=local.get(remote.id),a=here?.clock||{},b=remote.clock;
  const newerOrEqual=covers(a,b);
  const same=(x,y)=>cards?['q','a','course','days','due','reps','misses'].every(k=>x?.[k]===y?.[k]):x===y||!!x&&!!y&&['id','name','place','kind','date','end','begin','finish','rule'].every(k=>x[k]===y[k])&&JSON.stringify([...x.skip].sort())===JSON.stringify([...y.skip].sort());
  const remoteCovers=covers(b,a);
  if(newerOrEqual&&(!remoteCovers||same(here.event,remote.event)))continue;
  const conflict=!!here&&(!remoteCovers||newerOrEqual)&&!same(here.event,remote.event);
  out.push({remote,here,conflict,choice:conflict?'':'接收'})
 }
 return out
}
function mergeSchedule(list,cards=false,ack=null){
 if(list.some(x=>!x.choice))return flash('请逐条处理冲突');
 commit(b=>{
  for(const {remote:r,here,choice,conflict} of list){
   const a=here?.clock||{},clock={...a};
   for(const [id,n] of Object.entries(r.clock))clock[id]=Math.max(clock[id]||0,n);
   if(cards){
    b.cardVersions[r.id]=clock;
    if(conflict)bump({me:b.me,clocks:b.cardVersions},r.id);
    if(choice==='接收'){
     b.cards=b.cards.filter(x=>x.id!==r.id);
     if(r.event)b.cards.push(r.event)
    }
    continue
   }
   b.clocks[r.id]=clock;
   if(conflict)bump(b,r.id);
   if(choice==='接收'){
    b.events=b.events.filter(e=>e.id!==r.id);
    if(r.event)b.events.push(r.event)
   }
  }
 },()=>{tab=cards?4:0;render();if(ack&&!ack())return flash('已保存，请重新核对收件箱');flash('已合并 '+list.length+' 条 · 可回传给另一端')},true)
}
function preview(rows,cards=false,ack=null){
 const list=changes(rows,cards);view(cards?'记忆卡差异':'课表差异',true);
 main.append(p('共 '+list.length+' 条变化 · '+list.filter(x=>x.conflict).length+' 条冲突。确认后会应用下列更新和删除。'));
 const describe=e=>e&&cards?[e.q,e.a,'下次 '+e.due,'复习 '+e.reps+' 次'].join(' · '):e?[e.name,e.kind,e.date,e.begin+'–'+e.finish,e.place,e.rule,'至 '+e.end,'跳过 '+e.skip.join(' ')].join(' · '):'已删除';
 for(const item of list){
  const box=card(title(item.conflict?'两端均有修改':!item.remote.event?'删除':item.here?.event?'更新':'新增'));
  if(item.here)box.append(p('本机　'+describe(item.here.event)));
  box.append(p('对方　'+describe(item.remote.event)));
  if(item.conflict){
   const f=select('冲突处理',['请选择','保留本机','接收'],'请选择');
   f.controlEl.onchange=()=>item.choice=val(f)==='请选择'?'':val(f);box.append(f)
  }
  main.append(box)
 }
 if(list.length)main.append(btn('确认合并',()=>mergeSchedule(list,cards,ack),'primary'));
 else if(ack)main.append(btn('确认已读',()=>{if(ack())wireless();else flash('收件箱已变化，请重新核对')}));
 main.append(btn('取消并返回',render))
}
const encode=bytes=>{
 let s='';for(const x of bytes)s+=String.fromCharCode(x);
 return btoa(s)
};
const decode=s=>Uint8Array.from(atob(s),x=>x.charCodeAt(0));
async function seal(rows){
 const raw=crypto.getRandomValues(new Uint8Array(32)),iv=crypto.getRandomValues(new Uint8Array(12));
 const k=await crypto.subtle.importKey('raw',raw,'AES-GCM',false,['encrypt']);
 const bytes=new TextEncoder().encode(JSON.stringify(validate(rows)));
 if(bytes.length>500000)throw Error();
 const blob=await crypto.subtle.encrypt({name:'AES-GCM',iv},k,bytes);
 return ['W29.'+encode(iv)+'.'+encode(new Uint8Array(blob)),encode(raw)]
}
async function unseal(packet,password){
 if(packet.length>680000||password.length!==44)throw Error();
 const [tag,nonce,body,...extra]=packet.split('.');
 if(tag!=='W29'||nonce?.length!==16||!body||extra.length)throw Error();
 const k=await crypto.subtle.importKey('raw',decode(password),'AES-GCM',false,['decrypt']);
 const raw=await crypto.subtle.decrypt({name:'AES-GCM',iv:decode(nonce)},k,decode(body));
 return validate(JSON.parse(new TextDecoder().decode(raw)))
}
function syncPage(){
 view('课表同步');main.append(btn('可信设备无线同步',wireless,'soft'));
 const out=el('div'),send=btn('生成加密包',async()=>{
  try{
   const [packet,password]=await seal(packSchedule());
   const a=field('加密包',packet,'area',680000),b=field('独立密钥',password,'area');
   for(const f of [a,b]){f.controlEl.readOnly=true;f.controlEl.onclick=()=>f.controlEl.select()}
   out.replaceChildren(a,b,info('点选后长按复制。使用不同渠道传递，接收后清理剪贴板。'))
  }catch{flash('生成失败，请检查 WebView 版本或课表大小')}
 },'primary');
 const packet=field('粘贴加密包','','area',680000),keyInput=field('粘贴独立密钥','','password',60);
 keyInput.controlEl.autocomplete='off';
 main.append(card(title('发送到另一台设备'),p('包含全部课程、考试、会议、个人安排、地点备注及删除标记。请仅在自己的设备间交换。笔记、卡片、投票不随包发送。'),send,out),
 card(title('接收并核对'),packet,keyInput,btn('预览差异',async()=>{
  try{
   const incoming=await unseal(val(packet),val(keyInput));
   if(keyInput.isConnected)preview(incoming)
  }catch{flash('无法读取。请核对完整包、密钥和版本')}
 },'soft')),p('手动双向合并。两端都有变化时，请在接收端合并后生成新包回传。单包上限 500 KB，最多 3000 条含删除标记。'))
}
