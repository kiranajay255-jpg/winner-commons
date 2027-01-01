'use strict';
// Civil dates match the focus log's local finish time. Never infer work from a reservation.
const measures59=['完成任务','专注分钟','复习次数','新灵感'];
function week59(b,logs,start,end){
 const days=Array.from({length:7},(_,i)=>shift(start,i));
 const within=d=>d>=start&&d<=end&&days.includes(d);
 const done=(b.work58||[]).filter(t=>t.done&&within(t.ended));
 const ideas=(b.ideas59||[]).filter(x=>within(x.date));
 const daily=days.map(date=>({date,ms:0,planned:0,reviews:within(date)?Number(b.practice[date]||0):0}));
 const groups=new Map();
 for(const r of logs){
  const d=r.time?.slice(0,10);
  if(r.rest||!within(d)||!(r.bank>0))continue;
  const ms=Math.min(r.bank,r.target>0?r.target:7200000,7200000);
  const label=r.title||'未分类';
  groups.set(label,(groups.get(label)||0)+ms);
  daily[days.indexOf(d)].ms+=ms
 }
 for(const e of b.events)if(movable55(e)&&within(e.date))daily[days.indexOf(e.date)].planned+=length55(e);
 const sum=k=>daily.reduce((s,x)=>s+x[k],0);
 return {done,ideas,daily,planned:sum('planned'),groups:[...groups].sort((a,b)=>b[1]-a[1]),
  values:[done.length,Math.floor(sum('ms')/60000),sum('reviews'),ideas.length]}
}
function goal59(value,target){
 return target>0?Math.floor(100*value/target)+'% · '+(value>=target?'已达成':'还差 '+(target-value)):'未设目标'
}
function review59(start=monday(today())){
 view('每周复盘');
 const now=today(),end=shift(start,6)<now?shift(start,6):now;
 let logs=[];
 try{logs=JSON.parse(Campus.focusLog()||'[]')}catch{main.append(info('专注日志读取失败，请稍后重试'));return}
 const cur=week59(book,logs,start,end),prev=week59(book,logs,shift(start,-7),shift(end,-7));
 const goals=book.goals59?.[start]||[],current=start===monday(now);
 const next=btn('下周 ›',()=>review59(shift(start,7)));next.disabled=current;
 main.append(row(btn('‹ 上周',()=>review59(shift(start,-7))),btn('回本周',()=>review59()),next));
 const diff=cur.values.map((v,i)=>v-prev.values[i]);
 const changes=diff.map(v=>v===0?'持平':(v>0?'+':'')+v);
 const hero=add(el('section','','hero sky59'),info(start+' — '+end),title('专注 '+cur.values[1]+' 分钟'),p('完成 '+cur.values[0]+' 项任务 · 复习 '+cur.values[2]+' 次 · 收集 '+cur.values[3]+' 条灵感'));
 const chart=el('div','','bars59'),peak=Math.max(60000,...cur.daily.map(x=>x.ms));
 for(const x of cur.daily){
  const bar=el('i');bar.style.height=Math.max(2,64*x.ms/peak)+'px';
  chart.append(add(el('div'),el('span',x.date>now?'–':String(Math.floor(x.ms/60000))),bar,el('span',dayName(x.date).slice(1))))
 }
 hero.append(chart);main.append(hero,row(btn('＋ 记灵感',()=>idea59(),'primary'),btn('小 Win · 探索',()=>explore59(),'soft')));
 const report=[start+' — '+end+' 周报'],stats=card(title('周目标'),info('相较上周同期 · 目标按整周计算'));
 const form=el('details','','links56');form.append(el('summary','调整本周目标'));
 const fields=[];
 measures59.forEach((label,i)=>{
  const value=cur.values[i],goal=goals[i],desc=label+' '+value+(goal?' / '+goal:'')+' · '+goal59(value,goal);
  report.push(desc+' · 同期 '+changes[i]);
  stats.append(p(desc),info('同期 '+changes[i]));
  if(goal){const bar=el('progress','','meter59');bar.max=goal;bar.value=Math.min(value,goal);stats.append(bar)}
  const f=field(label,goal||'','number');fields.push(f);form.append(f)
 });
 form.append(info('留空不跟踪。目标仅对这周生效。'),btn('保存目标',()=>{
  const targets=fields.map(f=>val(f)?Number(val(f)):null);
  if(targets.some((x,i)=>x!==null&&(!Number.isInteger(x)||x<1||x>(i===1?10080:99999))))return flash('请输入正整数，专注最多 10080 分钟');
  commit(b=>{(b.goals59??={})[start]=targets},()=>review59(start))
 },'primary'));
 main.append(stats);if(current)main.append(form);
 const time=el('details','','links56');
 time.append(el('summary','时间投入 · 计划 '+cur.planned+' 分钟'),p('计划为截至该日的单次个人时间块。实际按航班保存日累计，剔除休息，包含未关联日程的航班。两者范围不同。'));
 for(const [name,ms] of cur.groups)time.append(p(name+' · '+Math.floor(ms/60000)+' 分钟'));
 if(!cur.groups.length)time.append(info('没有可用的专注记录'));
 report.push('计划时间块 '+cur.planned+' 分钟',...cur.done.map(t=>'完成 · '+t.name),...cur.ideas.map(x=>'灵感 · '+x.name));
 const tip=cur.groups.length?'投入最多的是「'+cur.groups[0][0]+'」。哪一段工作留下了能复用的成果？':cur.values[2]?'试着合上资料，用一句话解释这周最难的一张卡。':'给下一个好奇的问题留出 15 分钟，你会先试什么？';
 const reflection=field('本周收获与下周行动',book.reflect59?.[start]||'','area',1200);
 if(val(reflection))report.push('复盘 · '+val(reflection));
 const text=field('本机自动汇总 · 长按选择，分享前请核对',report.concat('小 Win · '+tip).join('\n'),'area',50000);
 text.controlEl.readOnly=true;text.controlEl.rows=9;
 main.append(time,add(el('details','','links56'),el('summary','查看完整周报'),text),card(title('小 Win 问你'),p(tip),reflection,btn('保存到周报',()=>commit(b=>{(b.reflect59??={})[start]=val(reflection)},()=>review59(start)),'primary'),btn('记下想法',()=>idea59(null,[],tip))),row(btn('灵感库',()=>shelf59()),btn('团队工作流',flow58)))
}
function sources59(b){
 const nodes=[];
 for(const n of b.notes)nodes.push({id:n.id,name:n.name,domain:n.tags?.split(/[,，、\s#]+/).filter(Boolean)[0]|| (n.meeting?'纪要':'笔记')});
 for(const d of b.docs)nodes.push({id:d.id,name:d.name,domain:b.events.find(e=>e.id===d.course)?.name||'资料'});
 for(const c of b.cards)nodes.push({id:c.id,name:c.q,domain:b.events.find(e=>e.id===c.course)?.name||'记忆卡'});
 return nodes
}
function pair59(nodes,seed){
 if(!nodes.length)return [];
 const a=nodes[seed%nodes.length],others=nodes.filter(x=>x.id!==a.id&&x.domain!==a.domain);
 return [a,others[Math.floor(seed/nodes.length)%others.length]].filter(Boolean)
}
function explore59(seed=Math.floor(Date.now()/86400000)){
 view('小 Win · 灵感实验室');
 const nodes=sources59(book),pair=pair59(nodes,seed),a=pair[0]?.name.slice(0,52)||'最近遇到的难题',b=pair[1]?.name.slice(0,52)||'日常生活';
 const prompts=['如果把「'+a+'」的方法用在「'+b+'」，第一步怎么做？','「'+a+'」与「'+b+'」看似相似，哪个反例能说明它们的差别？','只用纸笔，怎样在 15 分钟里把「'+a+'」讲给熟悉「'+b+'」的人？'];
 const prompt=prompts[seed%prompts.length];
 main.append(add(el('section','','hero sky59'),info('小 Win   /   思维实验'),title(prompt),btn('写下假设',()=>idea59(null,pair.map(x=>x.id),prompt))),
 info('按标签、课程或内容类型组合，本机启发式提问，关联由你判断。'));
 for(const x of pair)main.append(btn(x.domain+' · '+x.name.slice(0,60)+' ›',()=>graph(x.id),'soft'));
 if(pair.length<2)main.append(p('再添加不同标签的笔记、资料或卡片，可以探索更多组合。'));
 main.append(row(btn('换个角度',()=>explore59(seed+1)),btn('灵感库',()=>shelf59()),btn('周报',()=>review59())))
}
function idea59(old=null,refs=[],prompt=''){
 view(old?'编辑灵感':'捕捉灵感',true);
 const nodes=sources59(book).map(x=>({id:x.id,name:x.domain+' · '+x.name.slice(0,44)}));
 const ids=old?.refs||refs,question=old?.prompt||prompt;
 const name=field('一句话想法',old?.name||'','text',120),body=field('观察、证据或下一步（可选）',old?.body||'','area',2000);
 const left=picker('来源一',nodes,ids[0]),right=picker('来源二',nodes,ids[1]);
 const links=add(el('details','','links56'),el('summary','关联知识 · 最多两项'),left,right);links.open=!!ids.length;
 if(question)main.append(card(info('小 Win · 提问'),p(question)));
 main.append(card(name,body),links,btn('保存灵感',()=>{
  if(!val(name))return flash('先写下一句话');
  const refs=[val(left),val(right)].filter(Boolean);
  if(new Set(refs).size!==refs.length)return flash('请选两个不同的来源');
  const item={id:old?.id||key(),date:old?.date||today(),name:val(name),body:val(body),refs,prompt:question};
  commit(b=>{b.ideas59=[item,...(b.ideas59||[]).filter(x=>x.id!==item.id)]},()=>shelf59())
 },'primary'),btn('取消',()=>shelf59()));
 if(old)main.append(btn('删除灵感',()=>confirmAction('删除灵感和图谱连线？原始资料和已生成的任务会保留。',()=>commit(b=>{b.ideas59=b.ideas59.filter(x=>x.id!==old.id)},()=>shelf59())),'danger'))
}
function shelf59(){
 view('灵感库');
 main.append(row(btn('＋ 记灵感',()=>idea59(),'primary'),btn('探索',()=>explore59()),btn('周报',()=>review59())));
 const filter=field('搜索想法','','search',100),list=el('section');main.append(filter,list);
 function draw(){
  list.replaceChildren();
  for(const x of book.ideas59||[]){
   if(!(x.name+' '+x.body).toLowerCase().includes(val(filter).toLowerCase()))continue;
   const origin='idea59:'+x.id,task=tasks58().find(t=>t.origin===origin);
   const tile=card(info(x.date),title(x.name),p(x.body),row(btn('编辑',()=>idea59(x)),btn('图谱',()=>graph(x.id))));
   tile.append(btn(task?'查看工作流':'转为 15 分钟实验',()=>{
    if(task)return flow58();
    commit(b=>{(b.work58??=[]).push({id:key(),origin,name:x.name,project:'灵感实验',owner:'我',minutes:15,due:'',done:false,deps:[]})},flow58)
   },'soft'));list.append(tile)
  }
  if(!list.childElementCount)list.append(info('没有匹配的灵感。试试从一个「为什么」开始。'))
 }
 filter.controlEl.oninput=draw;draw()
}
