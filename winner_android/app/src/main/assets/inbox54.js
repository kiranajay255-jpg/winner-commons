'use strict';
// Local calendar dates only. Keep uncertain input visible for correction.
function parse54(raw,base){
 let rest=raw.normalize('NFKC').trim(),due='',at='',minutes='',place='',warning='';
 const take=re=>{
  const m=rest.match(re);
  if(m)rest=rest.replace(m[0],' ');
  return m
 };
 const urgent=!!take(/(?:^|\s)(?:紧急|优先|重要)(?=\s|$)|[!]{2,}/);
 const d=take(/(?:\d{4}[-年\/]\d{1,2}[-月\/]\d{1,2}日?|\d{1,2}[月\/]\d{1,2}日?)|今天|明天|后天|(?:下|本)?(?:周|星期)[一二三四五六日天]/);
 if(d){
  const value=d[0],nums=value.match(/\d+/g);
  if(nums){
   const m=nums.slice(-2).map(n=>pad(+n)).join('-');
   let y=nums.length===3?+nums[0]:+base.slice(0,4);
   if(nums.length===2&&y+'-'+m<base)y++;
   due=y+'-'+m;
   if(!valid(due)){warning='日期不存在，请核对';due=''}
  }else if(/^(今天|明天|后天)$/.test(value))due=shift(base,['今天','明天','后天'].indexOf(value));
  else{
   const k='一二三四五六日'.indexOf(value.slice(-1).replace('天','日'));
   due=shift(monday(base),k+(value.startsWith('下')?7:0));
   if(due<base&&!value.startsWith('本'))due=shift(due,7)
  }
 }
 // Normalize spoken numbers only next to a time unit.
 rest=rest.replace(/[零一二两三四五六七八九十]+(?=点|小时|分钟)/g,s=>{
  const digit=c=>'零一二三四五六七八九'.indexOf(c==='两'?'二':c);
  if(s.length===1&&s!=='十')return String(digit(s));
  if(!/^[一二三四五六七八九]?十[一二三四五六七八九]?$/.test(s))return s;
  const [a,b]=s.split('十');return String((a?digit(a):1)*10+(b?digit(b):0))
 });
 const len=take(/(?:\d+(?:\.\d+)?\s*小时(?:\s*\d+\s*分钟)?|半小时|\d+\s*(?:分钟|min\b))/i);
 if(len){
  const parts=len[0].match(/\d+(?:\.\d+)?/g)||[];
  minutes=len[0]==='半小时'?30:len[0].includes('小时')?Math.round(+parts[0]*60)+Number(parts[1]||0):+parts[0];
  if(minutes<1||minutes>720){warning='时长需在 1–720 分钟内';minutes=''}
 }
 const time=take(/(早上|上午|中午|下午|晚上|今晚)?\s*(\d{1,2})(?::(\d{2})|点(半|\d{1,2}分?)?)/);
 if(time){
  let h=+time[2],m=time[4]==='半'?30:parseInt(time[3]||time[4]||'0',10);
  if(/下午|晚上|今晚/.test(time[1])&&h<12||time[1]==='中午'&&h<11)h+=12;
  if(time[1]==='上午'&&h===12)h=0;
  if(h>23||m>59)warning='时间无效，请核对';
  else {at=pad(h)+':'+pad(m);if(!due&&!warning)due=base}
 }
 const loc=take(/(?:@|地点[: ]+)\s*([^,，。;\s]+)|在\s*([^,，。;\s]{0,32}?(?:图书馆|会议室|实验室|教学楼|教室|咖啡厅|办公室|体育馆|食堂|校区|线上)[A-Za-z\d-]*)|在\s*((?:[一二三四五六七八九]教)?[A-Za-z]*\d{2,5}[室楼]?)(?=\s|$|[做开上讨写复])/)
 ;
 if(loc)place=loc[1]||loc[2]||loc[3];
 return {name:rest.replace(/^[\s,，。;]+|[\s,，。;]+$/g,'').replace(/\s+/g,' '),due,at,minutes,place,urgent,warning}
}
function rank54(items,pin,day,now){
 return items.filter(x=>!x.done&&(!x.start||x.start<=day||x.id===pin)).map(x=>{
  const chosen=x.id===pin,late=x.due&&x.due<day,due=x.due===day;
  const soon=due&&x.at&&x.at>=now;
  const score=chosen?1000:(x.urgent?60:0)+(late?90:due?80:x.due===shift(day,1)?25:x.due?0:15)+(soon?10:0);
  const reason=chosen?'你选定的今日重点':[x.urgent?'重要':'',late?'已经到期':due?'今天到期':x.due===shift(day,1)?'明天到期':x.due?'提前准备':'待安排',soon?x.at+' 开始':''].filter(Boolean).join(' · ');
  return {...x,score,reason}
 }).sort((a,b)=>b.score-a.score||((a.due||'9999')+(a.at||'~')).localeCompare((b.due||'9999')+(b.at||'~')))
}

// A separate encrypted store keeps capture text out of peer schedule packets.
function inbox54(){
 view('智能收集箱',true);
 let state;
 try{state=JSON.parse(Campus.read54()||'{"rows":[],"draft":""}');if(!Array.isArray(state.rows))throw Error()}
 catch{main.append(p('收集箱暂时无法读取。已保留原件。'),btn('返回',render));return}
 const todayKey=today(),stamp=new Date().toTimeString().slice(0,5);
 const form=field('随手记','','text',180),input=form.controlEl;
 input.placeholder='明天下午3点在图书馆复习 45分钟';
 const status=info('本机暂存 · 无需联网'),preview=el('div','','preview54');
 const details=el('details'),name=field('任务','','text',120),due=field('日期','','date'),at=field('开始','','time'),minutes=field('分钟','','number'),place=field('地点','','text',100);
 const priority=select('优先级',['普通','重要'],'普通');
 const fields={name,due,at,minutes,place};
 details.append(el('summary','核对或修改'),name,row(due,at),row(minutes,priority),place);
 function store(next){
  if(!Campus.save54(JSON.stringify(next))){
   status.textContent='未保存 · 空间不足或其他窗口有修改，请复制输入后重开';flash(status.textContent);return false
  }
  state=next;return true
 }
 function values(){
  return {raw:input.value,name:val(name),due:val(due),at:val(at),minutes:val(minutes),place:val(place),urgent:val(priority)==='重要',issue}
 }
 let issue='';
 function display(data){
  issue=data.issue||data.warning||'';
  for(const [k,f] of Object.entries(fields))f.controlEl.value=data[k]||'';
  priority.controlEl.value=data.urgent?'重要':'普通';draw()
 }
 function draw(){
  const x=values();preview.replaceChildren();
  for(const tag of [x.urgent?'重要':'',x.due,x.at,x.minutes?x.minutes+' 分钟':'',x.place,issue])if(tag)preview.append(el('span',tag));
  if(x.raw.trim())preview.append(el('strong',x.name||'请补充任务名称'))
 }
 function saveDraft(){
  draw();const draft=values();
  if(store({...state,draft}))status.textContent='已暂存 · 仅本机'
 }
 input.value=state.draft?.raw||'';
 display(state.draft||{});
 input.oninput=()=>{display(parse54(input.value,today()));saveDraft()};
 for(const f of [...Object.values(fields),priority])f.controlEl.oninput=()=>{
  if(f===due&&issue.startsWith('日期')||f===at&&issue.startsWith('时间')||f===minutes&&issue.startsWith('时长'))issue='';
  saveDraft()
 };
 function change(label,fn){
  if(!input.isConnected)return;
  if(status.textContent.startsWith('未保存'))return flash('请先保留输入并重开');
  const n=copy(state);const prev={draft:n.draft,pin:n.pin,day:n.day};
  fn(n,prev);n.undo={...prev,label};
  if(store(n))inbox54()
 }
 function collect(){
  const x=values();
  if(issue||!x.name||x.name.length>120||x.place.length>100||x.due&&!valid(x.due)||x.minutes&&(!Number.isInteger(+x.minutes)||+x.minutes<1||+x.minutes>720)){
   details.open=true;flash(issue||'请核对标题、日期、地点和分钟数');return
  }
  if(state.rows.some(t=>!t.done&&['name','due','at','minutes','place'].every(k=>t[k]===x[k])))return flash('已收集相同任务');
  if(state.rows.length>=80)return flash('请先移除已完成的记录');
  change('收集',(n,u)=>{u.added=key();n.rows.unshift({...x,id:u.added});n.draft=''})
 }
 input.onkeydown=e=>{if(!e.isComposing&&e.key==='Enter'){e.preventDefault();collect()}};
 const lead=card(form,preview,details,row(btn('收进箱子',collect,'primary'),btn('清空输入',()=>change('清空输入',n=>n.draft=''))),status);
 lead.classList.add('capture54');main.append(lead,btn('团队工作流 · 摘要与排程',flow58,'soft'));
 if(state.undo)main.append(btn('撤销上次'+state.undo.label,()=>{
  if(!input.isConnected||status.textContent.startsWith('未保存'))return;
  const n=copy(state),u=n.undo;
  if(u.added)n.rows=n.rows.filter(t=>t.id!==u.added);
  if(u.item){n.rows=n.rows.filter(t=>t.id!==u.item.id);n.rows.splice(u.index,0,u.item)}
  if((!input.value.trim()&&!val(name))||u.label==='移回输入框'&&JSON.stringify(n.draft)===JSON.stringify(u.item))n.draft=u.draft;
  n.pin=u.pin;n.day=u.day;delete n.undo;if(store(n))inbox54()
 },'soft'));
 const personal=JSON.parse(Campus.personal?.()||'[]').filter(t=>!t.done&&t.title&&t.id).map(t=>({id:'p:'+t.id,name:t.title,due:t.due,start:t.start,plan:true}));
 const work=tasks58().filter(t=>!t.done&&!deps58(t).length).map(t=>({...t,id:'work'+t.id,work:true}));
 const picks=rank54([...state.rows,...personal,...work],state.day===todayKey?state.pin:'',todayKey,stamp);
 const best=picks[0];
 const pin=id=>change('设定重点',n=>{n.pin=id;n.day=today()});
 if(best){
  const top=add(el('section','','hero focus54'),info('今日重点   /   '+best.reason),title(best.name),p(meta(best)));
  const choices=select('改选今日重点',picks.map((x,i)=>(i+1)+' · '+x.name),null);
  choices.controlEl.selectedIndex=0;
  choices.controlEl.onchange=()=>pin(picks[choices.controlEl.selectedIndex].id);
  top.append(btn(best.id===state.pin&&state.day===todayKey?'恢复推荐':'今天就做这件',()=>pin(best.score===1000?'':best.id)));
  if(picks.length>1)top.append(choices);
  main.append(top)
 }
 function meta(x){return [x.work?'工作流':x.plan?'个人计划':'收集箱',x.due,x.at,x.minutes?x.minutes+' 分钟':'',x.place].filter(Boolean).join(' · ')}
 function schedule(x){
  const d=x.due&&x.due>=today()?x.due:today(),len=Number(x.minutes||25);
  const now=new Date(),start=d===today()?now.getHours()*60+now.getMinutes()+1:0;
  const entries=occurrences(d),times=gaps52(entries,Math.max(480,start),len).slice(0,2);
  const m=x.at?+x.at.slice(0,2)*60+Number(x.at.slice(3)):-1;
  if(x.at&&m>=start&&m+len<1440&&!entries.some(e=>e.begin<hm(m+len)&&e.finish>x.at))times.unshift([x.at,hm(m+len)]);
  const box=card(title(x.name),p(d+' · '+len+' 分钟 · 确认后加入可同步的个人日程'));
  if(x.at&&times[0]?.[0]!==x.at)box.append(info('指定时段已过、冲突或跨日，请另选。'));
  if(!times.length)box.append(p('无合适空档，可编辑日期或时长。'));
  const seen=new Set();
  for(const [begin,finish] of times){
   if(seen.has(begin))continue;seen.add(begin);
   box.append(btn(begin+' – '+finish+'　确认安排',()=>{
    if(!box.isConnected||book.events.some(e=>e.id===x.id))return;
    if(d<today()||d===today()&&begin<=new Date().toTimeString().slice(0,5))return flash('请重新选择时间');
    const event={id:x.id,name:x.name,place:x.place,date:d,end:d,kind:'个人',rule:'单次',skip:[],begin,finish};
    commit(b=>b.events.push(event),()=>{inbox54();flash('已加入日程，修改与删除请到课表')})
   },'primary'))
  }
  box.append(btn('取消',()=>box.remove()));main.prepend(box);window.scrollTo(0,0)
 }
 function item(x,i){
  const group=related55(x.id),scheduled=book.events.find(e=>e.id===x.id)||group[0];
  const c=card(info(meta(x)),title(x.name));
  const update=(action,fn)=>change(action,(n,u)=>{u.item=copy(x);u.index=i;fn(n)});
  if(!x.done){
   c.append(row(btn('完成',()=>update('完成',n=>n.rows[i].done=true),'primary'),btn('设为重点',()=>pin(x.id),'soft'),
    scheduled?btn('查看日程',()=>{day=scheduled.date;tab=0;calendar()}):btn('找空档',()=>x.name.length>56?flash('排程前请把标题缩至 56 字以内'):schedule(x))));
   if(!scheduled)c.append(btn('自动拆分与排程',()=>x.name.length>56?flash('请先将标题缩至 56 字以内'):panel55(x),'soft'));
   else if(group.length){
    const actual=totals55();
    c.append(p(stat55(group.reduce((s,e)=>s+length55(e),0),actual?group.reduce((s,e)=>s+(actual[e.id]||0),0):null)));
    c.append(btn('查看时间块',()=>{day=group[0].date;tab=0;board55()}));
    c.append(btn('弹性重排',()=>{
     const saved=totals55();
     if(!saved)return flash('无法核对航班记录，请稍后重试');
     const remaining=group.filter(e=>!(e.id in saved)&&saved.active!==e.id&&(e.date>today()||e.date===today()&&minute55(e.begin)>=now55()));
     if(!remaining.length)return flash('没有可重排的未来时间块');
     panel55(x,remaining)
    },'soft'))
   }
   const more=el('details');more.append(el('summary','原句与管理'),p(x.raw),
    btn('移回输入框',()=>{
     if(scheduled)return flash('已有日程，请到课表编辑');
     if(input.value.trim()||val(name))return flash('请先保存当前输入');
     update('移回输入框',n=>{n.rows.splice(i,1);n.draft=x})
    }));
   c.append(more)
  }else c.append(btn('重新打开',()=>update('完成状态',n=>n.rows[i].done=false)));
  c.append(btn('移除收集记录',()=>update('移除',n=>n.rows.splice(i,1)),'danger'));
  return c
 }
 const done=el('details'),closed=state.rows.filter(x=>x.done).length;
 done.append(el('summary','已完成 · '+closed));
 main.append(title('待处理 · '+(state.rows.length-closed)));
 state.rows.forEach((x,i)=>(x.done?done:main).append(item(x,i)));
 if(closed)main.append(done);
 main.append(info('收集记录独立保留。完成、移除和撤销不会改动已安排的日程或已有计划。'),btn('返回课表',()=>{tab=0;calendar()}));
}
