'use strict';
// Local workflow. Only explicitly scheduled, generically named blocks enter the calendar.
const tasks58=()=>book.work58||[];
const deps58=(x,list=tasks58())=>list.filter(t=>x.deps.includes(t.id)&&!t.done);
function lines58(text,base){
 const out=[],seen=new Set();
 for(const raw of text.split(/[\n；;]+/)){
  let line=raw.trim().replace(/^(?:[-*•]|\d+[.、])\s*/,'');
  if(!line||/^(讨论|参会人|决定)[：:]|无需处理|取消任务/.test(line))continue;
  const tagged=/^(?:行动项|待办|任务|TODO)[：:\s]/i.test(line);
  line=line.replace(/^(?:行动项|待办|任务|TODO)[：:\s]+/i,'');
  const label=line.match(/负责人[：:\s]+([^，,。；;\s]+)/);
  const at=line.match(/@([^，,。；;\s：:]{1,24}?)(?=负责|跟进|[，,。；;\s：:]|$)/);
  const by=line.match(/^(?:由|请)?([\u4e00-\u9fffA-Za-z0-9_]{1,16}?)\s*(?:负责(?!人)|跟进|认领)/);
  if(!tagged&&!label&&!by&&!at)continue;
  const owner=(label||by||at)?.[1]||'待认领';
  const clean=line.replace(label?.[0]||'','').replace(by?.[0]||'','').replace(at?.[0]||'','')
   .replace(/(?:截止(?:日期|时间)?|截至|最晚|完成时间)[：:\s]*/g,' ').replace(/^[请由\s]*(?:负责|跟进)?\s*/,'');
  const parsed=parse54(clean,base);
  const name=parsed.name.replace(/^[，,：:\s]+|[，,。\s]+$/g,'').replace(/\s+前(?=\s|$)/g,'').trim();
  const signature=JSON.stringify([name,owner,parsed.due]);
  if(!name||seen.has(signature))continue;
  seen.add(signature);out.push({name:name.slice(0,120),owner:owner.slice(0,32),due:parsed.due,minutes:+parsed.minutes||30,raw,warning:parsed.warning})
 }
 return out
}
// Compute on copies. Never save an incomplete cascade or mutate historical deadlines.
function cascade58(rows,edit){
 const result=rows.filter(t=>t.id!==edit.id).concat(edit).map(t=>({...t})),index=new Map(result.map(t=>[t.id,t])),path=new Set(),done=new Set();
 function visit(t){
  if(path.has(t.id))throw Error('前置任务形成了循环，未保存');
  if(done.has(t.id))return;
  path.add(t.id);
  for(const id of t.deps){
   const pre=index.get(id);
   if(!pre)throw Error('缺少前置任务，请重新选择');
   visit(pre);
   if(t.done&&!pre.done)throw Error('请先完成前置任务，或先重新打开后续任务');
   if(!t.done&&!pre.done&&pre.due&&t.due&&t.due<pre.due)t.due=pre.due
  }
  path.delete(t.id);done.add(t.id)
 }
 result.forEach(visit);return result
}
function load58(tasks,base){
 const by=new Map();
 for(const t of tasks){
  if(t.done)continue;
  if(!by.has(t.owner))by.set(t.owner,{name:t.owner,count:0,minutes:0,blocked:0,late:0});
  const line=by.get(t.owner);line.count++;line.blocked+=Number(deps58(t,tasks).length>0);
  if(t.due&&t.due<base)line.late++;
  if(t.due&&t.due<=shift(base,6))line.minutes+=t.minutes
 }
 return [...by.values()].sort((a,b)=>b.minutes-a.minutes||b.count-a.count)
}
function wizard58(n){
 view('复核行动项',true);
 const candidates=lines58(n.body,n.time),set=[];
 main.append(info('按纪要保存日期识别相对日期。核对后只建本机任务，不发消息或派单。'));
 for(const x of candidates){
  const origin='m:'+n.id+':'+fingerprint(x.raw.trim());
  if(tasks58().some(t=>t.origin===origin)){main.append(info('已收集 · '+x.name));continue}
  const name=field('任务',x.name,'text',120),owner=field('责任人',x.owner,'text',32),due=field('截止',x.due,'date'),minutes=field('预计分钟',String(x.minutes),'number');
  const use=el('input');use.type='checkbox';use.checked=!x.warning;
  const tile=card(add(el('label','','check58'),use,el('span','纳入工作流')),info(x.raw),name,row(owner,minutes),due);
  if(x.warning)tile.append(p(x.warning));
  main.append(tile);set.push({use,name,owner,due,minutes,origin})
 }
 if(!set.length)main.append(p('没有新的行动项。可写「小林负责准备海报，截止明天」或使用纪要模板。'));
 else main.append(btn('保存选中的任务',()=>{
  const items=set.filter(t=>t.use.checked).map(t=>({id:key(),origin:t.origin,note:n.id,project:n.name.slice(0,40),name:val(t.name),owner:val(t.owner),minutes:+val(t.minutes),due:val(t.due),deps:[],done:false}));
  if(!items.length||items.some(t=>!validTask58(t)))return flash('请勾选任务，核对责任人、日期和预计时长');
  commit(b=>{b.work58=tasks58().concat(items)},flow58)
 },'primary'));
 main.append(btn('返回纪要',()=>detail(n)))
}
function validTask58(t){
 return t.name&&t.owner&&t.project&&(!t.due||valid(t.due))&&Number.isInteger(t.minutes)&&t.minutes>0&&t.minutes<=720
}
function edit58(old=null){
 view(old?'调整任务':'新任务',true);
 const name=field('任务',old?.name||'','text',120),project=field('项目 / 场景',old?.project||'个人','text',40),owner=field('责任人',old?.owner||'我','text',32),due=field('截止日期',old?.due||'','date'),time=field('预计分钟',String(old?.minutes||30),'number');
 const list=el('details','','links56'),checks=[];
 list.append(el('summary','前置任务 · 可多选'));
 for(const t of tasks58().filter(t=>t.id!==old?.id)){
  const input=el('input');input.type='checkbox';input.checked=!!old?.deps.includes(t.id);
  list.append(add(el('label','','check58'),input,el('span',t.project+' · '+t.name+(t.done?' ✓':''))));
  checks.push({id:t.id,input})
 }
 const preview=el('section');
 main.append(card(name,project,row(owner,time),due),list,info('未完成的后续任务不能早于前置截止日。仅顺延已填写的日期，不移动既有时间块。'),btn('核对并保存',()=>{
  const task={id:key(),done:false,...old,name:val(name),project:val(project),owner:val(owner),due:val(due),minutes:+val(time),deps:checks.filter(x=>x.input.checked).map(x=>x.id)};
  if(!validTask58(task))return flash('请核对项目、标题、责任人及 1–720 分钟时长');
  try{
   const rows=cascade58(tasks58(),task),changes=rows.filter(t=>t.due!==(t.id===task.id?task:tasks58().find(x=>x.id===t.id)).due);
   const save=()=>commit(b=>b.work58=rows,flow58);
   if(!changes.length)return save();
   preview.replaceChildren(card(title('以下截止日需要顺延'),...changes.map(t=>p(t.name+' → '+t.due)),btn('确认联动',save,'primary')));
   preview.scrollIntoView()
  }catch(e){flash(e.message)}
 },'primary'),preview,btn('取消',flow58));
 for(const f of [name,project,owner,due,time,list])f.oninput=()=>preview.replaceChildren();
 if(old)main.append(btn('删除任务',()=>{
  if(tasks58().some(x=>x.deps.includes(old.id)))return flash('请先解除后续任务的依赖');
  confirmAction('删除任务？原纪要、消息及已排日程保留。',()=>commit(b=>b.work58=b.work58.filter(x=>x.id!==old.id),flow58))
 },'danger'))
}
function take58(){
 const msg=JSON.parse(Campus.take58()||'null');
 if(!msg)return flow58();
 const origin='c:'+msg.key;
 if(tasks58().some(t=>t.origin===origin)){flow58();flash('这条消息已经是本机待办');return}
 const data=parse54(msg.name.replace(/\[\d{2}:\d{2}\]#\d+/g,''),msg.date&&valid(msg.date)?msg.date:today());
 const item={id:key(),origin,project:'会话',name:(data.warning?msg.name:data.name||msg.name).slice(0,120),owner:'我',due:data.warning?'':data.due,minutes:Math.min(720,+data.minutes||30),done:false,deps:[],seq:msg.seq};
 commit(b=>{(b.work58??=[]).push(item)},()=>{flow58();flash('已转为本机任务，可编辑或删除')})
}
function flow58(){
 view('团队工作流');
 const all=tasks58(),todayKey=today(),todo=all.filter(t=>!t.done).sort((a,b)=>(a.due||'9999').localeCompare(b.due||'9999'));
 const ready=todo.filter(t=>!deps58(t).length),late=todo.filter(t=>t.due&&t.due<todayKey),first=ready[0];
 const finished=all.filter(t=>t.ended===todayKey&&t.done).length;
 const summary='已完成 '+finished+' 项 · 逾期 '+late.length+' 项 · 等待前置 '+(todo.length-ready.length)+' 项';
 const hero=add(el('section','','hero'),info('小 Win · '+todayKey),title(first?'先做 '+first.name:todo.length?'先解决前置任务':'今天的清单已清空'),p(summary),btn('＋ 新任务',()=>edit58()));
 main.append(hero,row(btn('纪要提取',()=>{tab=3;notes()}),btn('统一排程',()=>planner58(),'soft'),btn('今日简报',briefPage)),btn('本周复盘与灵感',()=>review59(),'soft'));
 const load=el('details','','links56');load.append(el('summary','团队负荷 · 未来七天'),p('仅统计本机录入的任务。分钟包含逾期和七天内到期的预估工作，不含无截止日任务。按责任人文字合并。'));
 const people=load58(all,todayKey);
 for(const x of people){
  const meter=el('progress','','progress56');meter.max=Math.max(1,people[0].minutes);meter.value=x.minutes;
  load.append(title(x.name+' · '+x.minutes+' 分钟'),meter,info('全部待办 '+x.count+' · 逾期 '+x.late+' · 阻塞 '+x.blocked))
 }
 const digest=el('details','','links56'),content=field('今日摘要 · 本机生成，复制前核对',[
  todayKey+' 工作摘要',summary,...all.filter(t=>t.done&&t.ended===todayKey).map(t=>'完成 · '+t.name),
  ...todo.filter(t=>t.due&&t.due<=todayKey||deps58(t).length).map(t=>t.owner+' · '+t.name+(deps58(t).length?' 等待 '+deps58(t).map(x=>x.name).join('、'):' 截止 '+t.due)),
  '今日日程 '+occurrences(todayKey).length+' 项 · 复习到期 '+queue().length+' 张',first?'下一步 · '+first.name:''
 ].join('\n'),'area',30000);content.controlEl.readOnly=true;
 digest.append(el('summary','查看每日摘要'),content);
 main.append(load,digest);
 const projects=select('按项目筛选',['全部项目',...new Set(all.map(t=>t.project))],'全部项目'),list=el('div');
 function draw(){
  list.replaceChildren();const done=el('details');done.append(el('summary','已完成'));
  for(const t of [...todo,...all.filter(x=>x.done)]){
   if(projects.controlEl.selectedIndex&&val(projects)!==t.project)continue;
   const pre=deps58(t),tile=card(info(t.project+' · '+t.owner+' · '+t.minutes+' 分钟'),title(t.name),p((t.due||'未设截止')+(pre.length?' · 等待 '+pre.map(x=>x.name).join('、'):'')));
   const toggle=btn(t.done?'重新打开':'完成',()=>{
    try{
     const rows=cascade58(all,{...t,done:!t.done,ended:t.done?'':today()});
     commit(b=>b.work58=rows,flow58)
    }catch(e){flash(e.message)}
   },'primary');toggle.disabled=!!pre.length;
   tile.append(row(toggle,btn('编辑',()=>edit58(t)),...(!t.done&&!pre.length?[btn('排程',()=>planner58(t),'soft')]:[])));
   const n=book.notes.find(n=>n.id===t.note);
   if(n)tile.append(btn('查看原纪要',()=>detail(n)));
   if(t.seq)tile.append(info('来自消息 #'+t.seq+' · 独立本机副本'));
   (t.done?done:list).append(tile)
  }
  if(done.childElementCount>1)list.append(done)
 }
 main.append(projects,list);projects.controlEl.onchange=draw;draw()
}

function planner58(selected){
 view('统一排程',true);
 const sources=tasks58().filter(t=>!t.done&&!deps58(t).length).map(t=>({...t,type:t.project,ref:'w'+t.id}));
 try{
  for(const t of JSON.parse(Campus.personal()||'[]'))if(!t.done&&t.id)sources.push({name:t.title,type:'个人',due:t.due,ref:'p'+t.id,minutes:30});
  for(const x of JSON.parse(Campus.read54()||'{}').rows||[])if(!x.done&&!related55(x.id).length)sources.push({...x,type:'收集箱',ref:'i'+x.id,minutes:+x.minutes||25})
 }catch{flash('部分清单无法读取')}
 const course=select('额外避开的校园忙时',['不读取校园档案','校园空间 1','校园空间 2','校园空间 3'],'不读取校园档案');
 const choice=select('可执行任务',sources.map((t,i)=>(i+1)+' · '+t.type+' / '+t.name),null);
 choice.controlEl.selectedIndex=Math.max(0,sources.findIndex(t=>t.id===selected?.id));
 const estimate=field('预计分钟','','number'),status=p('');
 function update(){
  const pick=sources[choice.controlEl.selectedIndex];
  if(!pick)return;
  estimate.controlEl.value=pick.minutes;status.textContent='截止 '+(pick.due||'未设')+' · 仅生成通用标题，不把原文写进日程。'
 }
 update();choice.controlEl.onchange=update;
 if(sources.length)main.append(card(choice,estimate,status,course,btn('预览空档',()=>{
  const pick=sources[choice.controlEl.selectedIndex],minutes=Number(val(estimate));
  if(!Number.isInteger(minutes)||minutes<1||minutes>720)return flash('请填写 1–720 分钟');
  const prior=pick.ref.startsWith('i')?pick.id:book.plan58?.[pick.ref],blocks=prior&&related55(prior);
  if(blocks?.length){day=blocks[0].date;tab=0;return board55()}
  let blocked=[];
  if(course.controlEl.selectedIndex){
   try{
    const s=JSON.parse(Campus.read57(course.controlEl.selectedIndex-1)||'null');
    if(!s)return flash('该校园档案尚未填写');
    blocked=expand57(s).concat(s.agenda).map(({date,begin,finish})=>({date,begin,finish}))
   }catch{return flash('无法核对校园忙时，请重试')}
  }
  panel55({id:pick.ref.startsWith('i')?pick.id:key(),name:'计划工作 · 专注',minutes,due:pick.due,work58:pick.ref,blocked})
 },'primary')));
 else main.append(info('暂无可执行待办，先建任务或检查前置依赖。'));
 main.append(btn('学习复习 · '+queue().length+' 张到期',study,'soft'),btn('查看全部时间块',board55),btn('返回工作流',flow58))
}
