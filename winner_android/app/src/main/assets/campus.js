'use strict';
const $=s=>document.querySelector(s),main=$('main'),nav=$('nav'),params=new URLSearchParams(location.search);
document.documentElement.classList.toggle('dark',params.get('dark')==='true');
let tab=Number(params.get('tab')||0),editing=false,toastId,book;
const pad=v=>String(v).padStart(2,'0'),iso=d=>[d.getFullYear(),pad(d.getMonth()+1),pad(d.getDate())].join('-');
const date=s=>new Date(s+'T12:00:00'),today=()=>iso(new Date());
function shift(s,n){const d=date(s);d.setDate(d.getDate()+n);return iso(d)}
function monday(s){return shift(s,-((date(s).getDay()+6)%7))}
const valid=s=>/^\d{4}-\d\d-\d\d$/.test(s)&&iso(date(s))===s;
const key=()=>Array.from(crypto.getRandomValues(new Uint32Array(3)),x=>x.toString(36)).join('');
const copy=x=>JSON.parse(JSON.stringify(x));
const dayName=s=>'周'+'日一二三四五六'[date(s).getDay()];
const hm=t=>pad(Math.floor(t/60))+':'+pad(t%60);
let day=today(),chosen=today(),minutes=60,query='',activeNote=null;
function el(tag,text='',cls=''){const n=document.createElement(tag);n.textContent=text;n.className=cls;return n}
function add(parent,...items){parent.append(...items);return parent}
function btn(text,fn,cls=''){const b=el('button',text,cls);b.onclick=fn;return b}
const row=(...a)=>add(el('div','','row'),...a),card=(...a)=>add(el('article'),...a);
const p=s=>el('p',s),info=s=>el('small',s),title=s=>el('h2',s);
function flash(s){const n=$('aside');n.textContent=s;n.hidden=false;clearTimeout(toastId);toastId=setTimeout(()=>n.hidden=true,3000)}
function field(label,value='',kind='text',limit=100){
 const n=el('label',label),input=el(kind==='area'?'textarea':'input');
 if(kind!=='area')input.type=kind;
 input.maxLength=limit;input.value=value;n.append(input);n.controlEl=input;return n
}
function select(label,list,value){
 const n=el('label',label),s=el('select');list.forEach(k=>s.add(new Option(k,k)));
 s.value=value;n.append(s);n.controlEl=s;return n
}
const val=f=>f.controlEl.value.trim();
function swipeAction(node,run){
 let origin;
 node.classList.add('swipe42');
 node.onpointerdown=e=>{
  if(!e.isPrimary||e.button!==0||e.target.closest('button,input,textarea,select,a')){origin=null;return}
  origin=[e.pointerId,e.clientX,e.clientY];
  node.setPointerCapture?.(e.pointerId)
 };
 node.onpointercancel=node.onlostpointercapture=()=>{origin=null;node.classList.remove('armed42')};
 node.onpointermove=e=>{
  if(!origin||origin[0]!==e.pointerId)return;
  const dx=e.clientX-origin[1],dy=e.clientY-origin[2];
  node.classList.toggle('armed42',Math.abs(dx)>60&&Math.abs(dx)>2*Math.abs(dy))
 };
 node.onpointerup=e=>{
  if(!origin||origin[0]!==e.pointerId)return;
  const dx=e.clientX-origin[1],dy=e.clientY-origin[2];
  origin=null;node.classList.remove('armed42');
  if(Math.abs(dx)>68&&Math.abs(dx)>2*Math.abs(dy)&&node.isConnected)run(dx)
 }
}
const jump=el('dialog','','jump42'),launcher=btn('前往',openJump,'jumpButton');
jump.setAttribute('aria-label','快捷前往');
document.body.append(jump);
$('header small').replaceWith(launcher);
function openJump(){
 if(editing||jump.open)return;
 const close=()=>jump.close();
 const f=field('查找功能','','search',32),list=el('section','','jumpGrid');
 const links=[
  ['今日简报',briefPage],['消息中心',()=>messageCenter()],['设备协作',peerSpace],['小 Win',()=>workspace()],
  ['智能体任务',()=>missions()],['成长档案',growth],['备份恢复',backupPage],['拍照制卡',scanPage],['思维导图',mapList],
  ...['课表','约时间','知识笔记','会议纪要','学习中心'].map((name,i)=>[name,()=>{tab=i;query='';render()}])
 ];
 const draw=()=>{
  list.replaceChildren();
  for(const [name,run] of links)if(name.toLowerCase().includes(val(f).toLowerCase()))
   list.append(btn(name,()=>{close();run()},'soft'));
  if(!list.childElementCount)list.append(info('换个关键词试试'))
 };
 f.controlEl.oninput=draw;
 jump.replaceChildren(row(title('快捷前往'),btn('关闭',close)),f,list);draw();
 jump.showModal()
}
function view(name,edit=false){
 if(jump.open)jump.close();
 if($('aside button'))$('aside').hidden=true;
 launcher.hidden=edit;
 if(window.onFlow){window.onFlow=null;window.Win?.stopFlow?.()}
 if(window.onNearby){window.onNearby=null;Campus.stopTransfer()}
 if(window.onTransfer){window.onTransfer=null;Campus.stopTransfer()}
 if(window.peerClock){clearInterval(window.peerClock);window.peerClock=null}
 window.onGrant=null;
 editing=edit;nav.hidden=edit;nav.replaceChildren();
 if(!edit)['课表','约时间','笔记','纪要','学习'].forEach((name,i)=>{
   const b=btn(name,()=>{tab=i;query='';render()});b.setAttribute('aria-pressed',String(i===tab));nav.append(b)
 });
 main.replaceChildren(el('h1',name));
 if(main.animate&&!matchMedia('(prefers-reduced-motion: reduce)').matches)
  main.animate([{opacity:.78,transform:'translateY(5px)'},{opacity:1,transform:'none'}],{duration:220,easing:'cubic-bezier(.2,.8,.2,1)'});window.scrollTo(0,0);
}
function confirmAction(msg,run){
 const c=card(p(msg),row(btn('保留',()=>c.remove()),btn('确认',()=>{c.remove();run()},'danger')));
 main.prepend(c);window.scrollTo(0,0)
}
window.goBack=()=>jump.open?jump.close():editing?confirmAction('放弃未保存的内容并返回？',render):Campus.exit();
$('#back').onclick=window.goBack;
function commit(change,after=render,sync=false){
 const next=copy(book);change(next);if(!sync){track(next,book);trackCards(next,book)}
 if(!Campus.save(JSON.stringify(next))){flash('未保存。请保留输入，检查空间或其他窗口是否已修改数据');return false}
 book=next;after();return true
}
function render(){[calendar,match,notes,notes,study][tab]()}
function days(selected,choose){
 const first=monday(selected),grid=el('div','','week');
 for(let i=0;i<7;i++){
  const s=shift(first,i),b=btn(dayName(s)+'\n'+s.slice(-2),()=>choose(s));
  b.setAttribute('aria-pressed',String(selected===s));grid.append(b)
 }
 return add(el('div'),row(btn('‹ 上周',()=>choose(shift(selected,-7))),btn(selected.slice(0,7),()=>choose(today())),btn('下周 ›',()=>choose(shift(selected,7)))),grid)
}
function happens(e,s){
 if(s<e.date||s>e.end||e.skip.includes(s))return false;
 if(e.rule==='单次')return s===e.date;
 if(e.rule==='每天')return true;
 if(e.rule==='每月')return s.slice(-2)===e.date.slice(-2);
 if(date(s).getDay()!==date(e.date).getDay())return false;
 const weeks=Math.round((date(monday(s))-date(monday(e.date)))/604800000);
 return e.rule==='每周'||weeks%2===(e.rule==='单周'?0:1)
}
const occurrences=(s,data=book)=>data.events.filter(e=>happens(e,s)).sort((a,b)=>a.begin.localeCompare(b.begin));
function eventForm(old=null,only=false,seed=null){
 view(only?'仅调整本次':old?'编辑安排':'新建安排',true);
 const e=old||seed||{name:'',date:day,begin:'09:00',finish:'10:30',kind:'课程',rule:'单次',end:shift(day,111),place:''};
 const name=field('名称',e.name,'text',56),place=field('地点或备注',e.place);
 const kind=select('类型',['课程','考试','会议','个人'],e.kind),start=field('日期',only?day:e.date,'date');
 const from=field('开始',e.begin,'time'),to=field('结束',e.finish,'time');
 const rule=select('重复',['单次','每天','每周','单周','双周','每月'],e.rule),end=field('重复至',e.rule==='单次'?shift(e.date,111):e.end,'date');
 const update=()=>end.hidden=val(rule)==='单次';
 rule.controlEl.onchange=update;update();
 const box=card(name,kind,start,add(el('div','','pair'),from,to),place);
 if(!only)box.append(rule,end,info('首个日期所在周为第 1 周，双周从下一周开始。每月按同一日，缺该日则跳过。编辑整组会更新过去和未来的排期。'));
 main.append(box,btn('保存安排',()=>{
  const r=only?'单次':val(rule),d=val(start),last=r==='单次'?d:val(end);
  if(!val(name)||!valid(d)||!valid(last)||last<d||!val(from)||!val(to)||val(from)>=val(to)||(r==='双周'&&last<shift(d,7)))return flash('请核对名称、时间和重复范围');
  const item={id:old&&!only?old.id:key(),name:val(name),kind:val(kind),date:d,end:last,begin:val(from),finish:val(to),place:val(place),rule:r,skip:old&&!only?old.skip:[]};
  commit(b=>{
    if(only)b.events.find(x=>x.id===old.id).skip.push(day);
    b.events=b.events.filter(x=>x.id!==item.id);b.events.push(item)
  },()=>{day=r==='双周'?shift(d,7):d;render()})
 },'primary'),btn('取消',render))
}
function calendar(){
 view('个人课表');
 const entries=occurrences(day),week=monday(day);
 const total=Array.from({length:7},(_,i)=>occurrences(shift(week,i)).length).reduce((a,b)=>a+b,0);
 main.append(add(el('section','','hero'),info(day+'  '+dayName(day)),el('h1',entries.length+' 项安排'),p('本周共 '+total+' 项 · 仅保存在这台手机'),btn('＋ 新建安排',()=>eventForm())),days(day,s=>{day=s;render()}));
 const jump=field('跳至日期',day,'date');jump.controlEl.onchange=()=>{if(valid(val(jump))){day=val(jump);render()}};
 const chooser=el('details');chooser.append(el('summary','选择日期与管理全部安排'),jump);
 for(const e of book.events)chooser.append(row(btn(e.name+' · '+e.date+' · '+e.rule,()=>eventForm(e)),btn('删除整组',()=>remove(e,false),'danger')));
 main.append(row(btn('课表同步',syncPage,'soft'),btn('学习中心',study)),chooser);
 if(!entries.length)main.append(card(title('这一天暂无安排'),p('可添加课程、考试、例会或个人日程。')));
 for(const e of entries){
   const conflict=entries.some(x=>x!==e&&x.begin<e.finish&&x.finish>e.begin);
   const c=card(info(e.begin+' – '+e.finish+'  ·  '+e.kind+'  ·  '+e.rule),title(e.name),p(e.place));
   c.className='event'+(e.kind==='考试'?' exam':'');
   if(conflict)c.append(el('p','与其他安排重叠','danger'));
   const actions=row(btn(e.rule==='单次'?'编辑':'仅改本次',()=>eventForm(e,e.rule!=='单次'),'soft'),
     btn(e.rule==='单次'?'删除':'跳过本次',()=>remove(e,e.rule!=='单次'),'danger'));
   if(e.rule!=='单次')actions.append(btn('编辑整组',()=>eventForm(e)));
   c.append(actions,btn('课程资料',()=>materials(e),'soft'),btn('加入个人计划',()=>flash(Campus.addPlan(e.id+':'+day,e.name+' '+e.begin,day,e.kind))));
   main.append(c)
 }
}
function remove(e,one){
 confirmAction(one?'跳过 '+day+' 这一次？':'删除「'+e.name+'」及该组全部排期？',()=>commit(b=>{
  if(one)b.events.find(x=>x.id===e.id).skip.push(day);else b.events=b.events.filter(x=>x.id!==e.id)
 }))
}
const slot=i=>hm(480+i*30);
function available(s){
 const busy=occurrences(s);
 return Array.from({length:28},(_,i)=>!busy.some(e=>e.begin<slot(i+1)&&e.finish>slot(i))&&
   (s>today()||s===today()&&slot(i)>new Date().toTimeString().slice(0,5)))
}
function rank(masks,width){
 const result=[];
 for(let i=0;i<=28-width;i++){
   const n=masks.filter(m=>!m.slice(i,i+width).includes('0')).length;
   if(n)result.push({i,n})
 }
 return result.sort((a,b)=>b.n-a.n||a.i-b.i)
}
function match(){
 view('一起约时间');
 const free=available(chosen),own=book.votes[chosen]||{},me=book.me;
 const sel=free.map((ok,i)=>ok&&own[me]?.[i]==='1');
 const grid=el('div','','grid'),output=el('section'),duration=select('会议时长（分钟）',['30','60','90','120'],String(minutes));
 const mask=()=>sel.map(v=>v?'1':'0').join('');
 const entry=field('粘贴成员空闲码','','text',100);
 function paint(){
  grid.replaceChildren();output.replaceChildren();
  free.forEach((ok,i)=>{
   const b=btn(slot(i),()=>{sel[i]=!sel[i];paint()});b.disabled=!ok;b.setAttribute('aria-pressed',String(sel[i]));grid.append(b)
  });
  const masks=Object.entries(own).filter(([id])=>id!==me).map(([,m])=>m);
  if(sel.some(Boolean))masks.push(mask());
  const slots=rank(masks,minutes/30).filter(x=>free.slice(x.i,x.i+minutes/30).every(Boolean)&&(!sel.some(Boolean)||!mask().slice(x.i,x.i+minutes/30).includes('0')));
  output.append(title('推荐时段 · '+masks.length+' 份选择'));
  if(!slots.length)output.append(p('还没有合适的连续时段。可缩短会议时长。'));
  for(const {i,n} of slots.slice(0,3))output.append(card(title(slot(i)+' – '+slot(i+minutes/30)),p(n+' / '+masks.length+' 人可参加'),
    btn('安排会议',()=>eventForm(null,false,{name:'团队会议',kind:'会议',date:chosen,begin:slot(i),finish:slot(i+minutes/30),place:'',rule:'单次'}),'soft')));
 }
 duration.controlEl.onchange=()=>{minutes=Number(val(duration));paint()};
 const code=field('本次空闲码 · 长按复制后自行发送');code.hidden=true;code.controlEl.readOnly=true;
 const share=btn('保存并生成空闲码',()=>{
   if(sel.some((v,i)=>v&&!available(chosen)[i])){render();return flash('有时段已过，请重新选择')}
   if(!sel.some(Boolean))return flash('请先选择可分享的时段');
   const value=mask();
   if(commit(b=>{(b.votes[chosen]||(b.votes[chosen]={}))[me]=value},()=>{})){
     code.hidden=false;code.controlEl.value='W28.'+chosen+'.'+me+'.'+value;code.controlEl.select()
   }
 },'primary');
 grid.addEventListener('click',()=>{code.hidden=true;code.controlEl.value=''});
 main.append(days(chosen,s=>{chosen=s;render()}),card(title('选择愿意共享的半小时'),p('按本地时间 08:00–22:00。已排课和已过去的时段不可选。仅分享日期、随机代号和选中时段，请在同一时区使用。'),grid,share,code),
 card(entry,btn('导入成员选择',()=>{
    const m=/^W28\.(\d{4}-\d\d-\d\d)\.([a-z0-9]{3,24})\.([01]{28})$/.exec(val(entry));
    if(!m||m[1]!==chosen||m[2]===me||!m[3].includes('1'))return flash('请核对日期和他人的空闲码');
    commit(b=>{(b.votes[chosen]||(b.votes[chosen]={}))[m[2]]=m[3]})
 },'soft'),p('同一代号重复导入只更新一票。空闲码不验证真实身份。切换日期或导入前，请保存自己的选择。'),duration),
 output,btn('清除当天选择',()=>confirmAction('清除本机当天所有投票？已发出的空闲码无法撤回。',()=>commit(b=>delete b.votes[chosen])),'danger'));
 paint()
}

function extract(text){
 const result=[];
 for(const line of text.split('\n')){
   if(!/^(?:[-*]\s*)?(?:行动项|待办|任务|TODO)[：:\s]/i.test(line.trim()))continue;
   const task=line.trim().replace(/^(?:[-*]\s*)?(?:行动项|待办|任务|TODO)[：:\s]+/i,'').split(/[，,；;]/)[0].trim();
   const owner=line.match(/负责人[：:\s]*([^，,；;]+)/)?.[1]||'';
   const due=line.match(/\d{4}-\d\d-\d\d/)?.[0]||'';
   if(task&&!result.some(x=>x.task===task&&x.owner===owner&&x.due===due))result.push({task,owner,due})
 }
 return result
}
function notes(){
 const meeting=tab===3;
 view(meeting?'会议纪要':'知识笔记');
 const list=el('section'),search=field('搜索标题、正文或标签',query);
 function draw(){
  list.replaceChildren();
  const entries=book.notes.filter(n=>n.meeting===meeting&&[n.name,n.tags,n.body].join(' ').toLowerCase().includes(query.toLowerCase())).reverse();
  if(!entries.length)list.append(card(title(query?'没有匹配内容':'从一条记录开始'),p(meeting?'把决定和行动项分开写，保存后可复核待办。':'记录观点、添加标签，并链接已有笔记。')));
  for(const n of entries){
    list.append(card(info(n.time+' · V'+n.ver),title(n.name),p(n.body.slice(0,96)),info(n.tags),row(btn('打开',()=>detail(n),'soft'),btn('编辑',()=>noteForm(n)))))
  }
 }
 search.controlEl.oninput=()=>{query=val(search);draw()};
 main.append(add(el('section','','hero'),info('仅本机 · 加密保存'),el('h1',meeting?'让决定有后续':'让想法有出处'),btn(meeting?'＋ 新建纪要':'＋ 新建笔记',()=>noteForm())),search,list);draw()
}
function noteForm(original,restore){
 const n=restore||original,meeting=original?original.meeting:tab===3;
 view(restore?'恢复为新版本':meeting?'编辑纪要':'编辑笔记',true);
 const name=field('标题',n?.name||'','text',80),tags=field('分类与标签',n?.tags||'');
 const body=field('正文',n?.body||'','area',6000);body.controlEl.rows=9;
 const link=select('关联一篇笔记或纪要',['无关联'],'无关联');link.controlEl.options[0].value='';
 for(const other of book.notes)if(other.id!==original?.id)link.controlEl.add(new Option(other.name,other.id));
 link.controlEl.value=n?.link||'';
 const box=card(name,tags);
 if(meeting){
  const sample='行动项：整理路演材料，负责人：小林，截止：'+shift(today(),2);
  box.append(info('每条行动项单独一行，示例：'+sample),btn('插入纪要模板',()=>{body.controlEl.value+='\n参会人：\n讨论：\n决定：\n'+sample+'\n'}))
 }
 box.append(body,link);
 main.append(box,btn('保存版本',()=>{
   if(!val(name)||!val(body))return flash('请填写标题与正文');
   const history=original?[{name:original.name,body:original.body,tags:original.tags,link:original.link,ver:original.ver,time:original.time},...original.history].slice(0,3):[];
   const item={id:original?.id||key(),name:val(name),tags:val(tags),body:val(body),link:val(link),history,meeting,ver:(original?.ver||0)+1,time:today()};
   commit(b=>{b.notes=b.notes.filter(x=>x.id!==item.id);b.notes.push(item)},()=>{query='';detail(item)})
 },'primary'),btn('取消',render),p('每篇保留最近三个旧版本。恢复旧稿会新建一个版本。'))
}
function detail(n){
 tab=n.meeting?3:2;view(n.name);activeNote=n.id;
 main.append(row(btn('回到列表',render),btn('编辑',()=>noteForm(n),'primary')),card(info(n.time+' · V'+n.ver+' · '+n.tags),el('pre',n.body)));
 main.append(row(btn('提炼成卡',()=>cardForm(null,'',n),'soft'),btn('查看图谱',()=>graph(n.id))));
 const related=book.notes.filter(x=>x.id===n.link||x.link===n.id);
 for(const x of related)main.append(btn((x.id===n.link?'关联 · ':'引用本文 · ')+x.name,()=>detail(x),'soft'));
 if(n.meeting){
   main.append(title('小 Win · 行动项复核'),p('按本机规则提取。核对后只加入个人计划，不会给他人派单。'));
   const actions=extract(n.body);
   if(!actions.length)main.append(p('未发现行动项，请按模板填写。'));
   for(const a of actions){
     const task=field('待办',a.task,'text',82),leader=field('负责人',a.owner,'text',26),due=field('截止日期',valid(a.due)?a.due:'','date');
     main.append(card(task,leader,due,btn('确认加入个人计划',()=>{
       if(!val(task)||!val(leader)||!valid(val(due)))return flash('请补全待办、负责人和截止日期');
       const line=val(task)+' · '+val(leader);
       flash(Campus.addPlan('meeting:'+n.id+':'+fingerprint(line+val(due)),line,val(due),n.name.slice(0,32)))
     },'soft')))
   }
 }
 for(const h of n.history){
   const old=el('details');old.append(el('summary','V'+h.ver+' · '+h.name),el('pre',h.body),btn('恢复为新版本',()=>noteForm(n,h)));main.append(card(old))
 }
 main.append(btn('删除及清除历史',()=>confirmAction('确认删除本文和旧版本？已加入的个人计划将保留。',()=>commit(b=>{
   b.notes=b.notes.filter(x=>x.id!==n.id);for(const x of b.notes)if(x.link===n.id)x.link=''
 })),'danger'))
}
function fingerprint(text){
 let n=2166136261;for(let i=0;i<text.length;i++)n=Math.imul(n^text.charCodeAt(i),16777619);
 return (n>>>0).toString(36)
}
try{
 const raw=Campus.read();
 book=raw?JSON.parse(raw):{me:key(),events:[],votes:{},notes:[]};
 if(!book.me||!Array.isArray(book.events)||!Array.isArray(book.notes)||!book.votes)throw Error();
 studyState(book);brainState(book);book.maps??=[];
 for(const e of book.events)book.clocks[e.id]??={[book.me]:1};
 const notice=acceptNewBatches();
 const initial=Campus.searchTerm?.(),desk=Campus.desk?.();if(desk==="tasks")missions();else if(desk==="center")messageCenter();else if(desk==="peers")peerSpace();else if(desk==="brief")briefPage();else if(desk==="sync")wireless();else if(desk==="backup")backupPage();else if(desk==="growth")growth();else if(typeof initial==="string")workspace(initial);else render();if(notice)flash(notice)
}catch{
 main.replaceChildren(card(title('校园资料暂时无法打开'),p('已保留原文件，请返回后重试。')))
}
