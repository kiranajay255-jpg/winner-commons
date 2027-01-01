// Local study queue. Calendar dates use the device's civil time.
function studyState(b){
 b.cards??=[];b.practice??={};b.links??={};b.daily??=15;b.clocks??={};
}
function interval(c,grade){
 const d=c.days||0;
 return [1,Math.max(1,Math.round(d*1.2)),d?Math.max(3,Math.round(d*2.2)):2,d?Math.max(5,d*3):4]
   .map(x=>Math.min(365,x))[grade]
}
function queue(s=today()){
 return book.cards.filter(x=>x.due<=s).sort((a,b)=>
  a.due.localeCompare(b.due)||(b.misses||0)-(a.misses||0)||a.days-b.days)
}
function rate(id,g,update=null,after=null){
 const s=today(),c=book.cards.find(x=>x.id===id);
 if(!c||c.due>s||![0,1,2,3].includes(g))return;
 commit(b=>{
  const x=b.cards.find(x=>x.id===id);
  x.days=interval(x,g);x.due=shift(s,x.days);x.misses+=Number(g===0);x.reps++;
  b.practice[s]=(b.practice[s]||0)+1;if(update)update(b)
 },()=>{
  if(after){after();return}
  const next=queue()[0];
  if(next&&book.practice[s]<book.daily)recall(next);
  else study();
  flash(['忘记','吃力','记得','轻松'][g]+' · 下次 '+shift(s,interval(c,g)))})
}
function picker(label,items,id){
 const f=select(label,['未关联'],'未关联'),s=f.controlEl;
 s.options[0].value='';
 for(const x of items)s.add(new Option(x.name,x.id));
 s.value=id||'';return f
}
function cardForm(old,course='',note=null){
 view(old?'编辑记忆卡':'新建记忆卡',true);
 const q=field('问题',old?.q||note?.name||'','area',300),a=field('答案',old?.a||note?.body.slice(0,1600)||'','area',1600);
 const e=picker('关联课程',book.events,old?.course||course),n=picker('来源笔记',book.notes,old?.note||note?.id);
 main.append(card(q,a,e,n,info('编辑会保留复习进度。答案独立保存，修改或删除来源不会更新卡片。')),
 row(btn('保存卡片',()=>{
  if(!val(q)||!val(a))return flash('请写下问题与答案');
  commit(b=>{
   const x=old?b.cards.find(x=>x.id===old.id):{id:key(),days:0,due:today(),reps:0,misses:0};
   Object.assign(x,{q:val(q),a:val(a),note:val(n),course:val(e)});
   if(!old)b.cards.push(x)
  },study)
 },'primary'),btn('取消',study)));
 if(old)main.append(btn('删除卡片',()=>confirmAction('删除卡片？历史学习次数仍保留。',()=>commit(b=>{b.cards=b.cards.filter(x=>x.id!==old.id);if(b.refs56)delete b.refs56[old.id];if(b.pdf56)delete b.pdf56[old.id]},study)),'danger'))
}
function recall(c){
 view('主动回忆');
 main.append(info('今日已复习 '+(book.practice[today()]||0)+' / '+book.daily+' 张 · 剩余到期 '+queue().length+' 张'));
 const box=card(info('已复习 '+c.reps+' 次 · 忘记 '+c.misses+' 次'),el('pre',c.q,'question'));
 const flip=btn('显示答案',()=>{
  flip.remove();const actions=el('div','','pair');
  ['忘记','吃力','记得','轻松'].forEach((name,i)=>actions.append(btn(name+' · '+interval(c,i)+' 天',()=>rate(c.id,i),i===2?'primary':'soft')));
  box.append(el('hr'),el('pre',c.a),info('根据回忆情况选择下次间隔'),actions)
 },'primary');
  swipeAction(box,()=>{if(flip.isConnected)flip.click()});
 box.append(flip,info('也可横滑揭晓答案'),btn('合书作答 · 小 Win 追问',()=>practice56(c),'soft'),link56(c));main.append(box,row(btn('编辑',()=>cardForm(c)),btn('返回学习中心',study)))
}
function study(){
 tab=4;view('学习中心');
 const s=today(),done=book.practice[s]||0,due=queue(s),left=Math.max(0,book.daily-done),target=Math.min(left,due.length);
 const hero=add(el('section','','hero learn'),info('今日已复习 '+done+' 张 · 目标 '+book.daily+' 张'),
 el('h1',target?'再学 '+target+' 张':due.length?'今日目标已完成':book.cards.length?'今天已清空':'创建第一张卡'),
 p(due.length?'共 '+due.length+' 张到期 · 优先逾期和易错卡':'新增卡片会立即进入复习队列'));
 if(due.length)hero.append(btn(target?'开始复习':'继续加练',()=>recall(due[0])));
 main.append(hero,row(btn('＋ 记忆卡',()=>cardForm(),'primary'),btn('全部卡片',catalog)));
 main.append(sessions56(),btn('校园与学业 · 考试倒计时',()=>open57(),'soft'));
 main.append(btn('小 Win · 个人工作空间',()=>workspace(),'launch'),toolsPanel());
 const plan=el('details');plan.append(el('summary','未来七天 · 调整每日目标'));
 const cap=field('每天复习张数',String(book.daily),'number');cap.controlEl.min=1;cap.controlEl.max=200;
 plan.append(cap,btn('更新计划',()=>{
  const n=Number(val(cap));if(!Number.isInteger(n)||n<1||n>200)return flash('请输入 1 至 200 的整数');
  commit(b=>b.daily=n)
 },'soft'),p('按已有到期日估算，超额顺延。新评分会改变后续计划。'));
 let pending=0;
 for(let i=0;i<7;i++){
  const day=shift(s,i);
  pending+=i?book.cards.filter(c=>c.due===day).length:due.length;
  const count=Math.min(pending,i?book.daily:left);pending-=count;
  plan.append(p(day.slice(5)+'  '+dayName(day)+'　复习 '+count+' 张'+(pending?' · 顺延 '+pending:' ')))
 }
 const heat=el('div','','heat'),hint=p('点击日期查看当天复习次数');
 let active=0,total=0;
 for(let i=83;i>=0;i--){
  const day=shift(s,-i),n=book.practice[day]||0;
  total+=n;if(n)active++;
  const label=day+' · '+n+' 张',cell=btn('',()=>hint.textContent=label,'level'+(n>=15?3:n>=5?2:n?1:0));
  cell.setAttribute('aria-label',label);cell.title=label;heat.append(cell)
 }
 main.append(card(plan),card(title('近 84 天 · '+active+' 天有学习'),info('共 '+total+' 次复习 · 从左到右逐周排列'),heat,hint,info('颜色由浅至深　0 / 1–4 / 5–14 / 15+')));
 if(due.length)main.append(title('待复习'),...due.slice(0,4).map(c=>btn(c.q.slice(0,60),()=>recall(c),'listItem')));
 main.append(btn('课表同步',syncPage,'soft'))
}
function catalog(){
 view('全部卡片');
 const f=field('搜索问题或答案'),list=el('div');
 function draw(){
  list.replaceChildren();
  for(const c of book.cards)if((c.q+' '+c.a).toLowerCase().includes(val(f).toLowerCase()))
   list.append(card(info('下次 '+c.due+' · 复习 '+c.reps+' 次'),title(c.q),row(btn('合书回忆',()=>practice56(c),'soft'),link56(c)),row(btn('编辑',()=>cardForm(c)),btn('查看关联',()=>graph(c.id)))));
  if(!list.childElementCount)list.append(p('没有匹配的卡片'))
 }
 f.controlEl.oninput=draw;main.append(f,list,btn('返回学习中心',study));draw()
}
function materials(e){
 view('课程资料');
 main.append(row(btn('课程书架',()=>shelf(e.id),'soft'),btn('无线同步',wireless)));
 const notes=book.notes.filter(n=>book.links[e.id]?.includes(n.id));
 const f=picker('选择本机笔记或纪要',book.notes.filter(n=>!notes.includes(n)));
 main.append(card(title(e.name),f,btn('关联资料',()=>{
  if(!val(f))return flash('先选择笔记，或到笔记页新建');
  commit(b=>(b.links[e.id]??=[]).push(val(f)),()=>materials(e))
 },'primary')),row(btn('为课程制卡',()=>cardForm(null,e.id)),btn('查看图谱',()=>graph(e.id))));
 for(const n of notes)main.append(card(title(n.name),row(btn('打开',()=>detail(n)),btn('提炼成卡',()=>cardForm(null,e.id,n)),btn('解除关联',()=>commit(b=>b.links[e.id]=b.links[e.id].filter(x=>x!==n.id),()=>materials(e))))));
 if(!notes.length)main.append(p('可关联课程大纲、读书笔记或复习提纲。资料与卡片仅留在本机。'))
}
function graph(root){
 view('知识图谱');main.append(btn('小 Win · 跨领域探索',()=>explore59(),'soft'));
 const nodes=new Map(),edge=(a,b)=>{if(nodes.has(a)&&nodes.has(b)){nodes.get(a).to.add(b);nodes.get(b).to.add(a)}};
 const put=(id,type,name,open)=>nodes.set(id,{id,type,name,open,to:new Set()});
 for(const e of book.events)put(e.id,'日程',e.name,()=>materials(e));
 for(const d of book.docs)put(d.id,'资料',d.name,()=>reader(d));
 for(const n of book.notes)put(n.id,n.meeting?'纪要':'笔记',n.name,()=>detail(n));
 for(const c of book.cards)put(c.id,'卡片',c.q,()=>cardForm(c));
 for(const x of book.ideas59||[]){
  put(x.id,'灵感',x.name,()=>idea59(x));
  for(const id of x.refs)edge(x.id,id)
 }
 for(const n of book.notes)edge(n.id,n.link);
 for(const d of book.docs)edge(d.id,d.course);
 for(const c of book.cards){edge(c.id,c.doc);edge(c.id,c.course);edge(c.id,c.note)}
 for(const [e,ids] of Object.entries(book.links))for(const id of ids)edge(e,id);
 const all=[...nodes.values()].sort((a,b)=>b.to.size-a.to.size);
 if(!all.length){main.append(p('创建课程、笔记或记忆卡后，可从这里查看关联。'));return}
 const x=nodes.get(root)||all[0],pick=picker('切换中心节点',all.map(v=>({id:v.id,name:v.type+' · '+v.name.slice(0,42)})),x.id);
 pick.controlEl.onchange=()=>graph(val(pick));pick.controlEl.options[0].disabled=true;
 const branches=el('div','','branches');
 for(const id of x.to){
  const v=nodes.get(id);
  branches.append(btn(v.type+' · '+v.name.slice(0,40)+' ›',()=>graph(id),'node'))
 }
 main.append(pick,diagram(x,nodes),card(info(x.type+' · '+x.to.size+' 个关联'),title(x.name),btn('打开内容',x.open,'primary')),
 x.to.size?branches:p('还没有关联。可以通过课程资料或编辑卡片建立连接。'),btn('返回学习中心',study))
}
