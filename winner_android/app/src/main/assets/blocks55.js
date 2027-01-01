'use strict';
// Minutes are local wall time for scheduling. Focus totals come from monotonic native timers.
const minute55=t=>Number(t.slice(0,2))*60+Number(t.slice(3));
const length55=e=>minute55(e.finish)-minute55(e.begin);
const movable55=e=>!e.source52&&e.rule==='单次'&&e.kind==='个人';
const curve55=()=>book.energy55||[3,5,3,4,3,2];
const energy55=(curve,t)=>curve[Math.max(0,Math.min(5,Math.floor((t-360)/180)))];
const now55=()=>{const d=new Date();return d.getHours()*60+d.getMinutes()+1};
const score55=(curve,t,n)=>Array.from({length:n},(_,i)=>energy55(curve,t+i)).reduce((a,b)=>a+b,0);
function divide55(n,limit){
 const count=Math.ceil(n/limit),base=Math.floor(n/count);
 return Array.from({length:count},(_,i)=>base+(i<n%count?1:0))
}
function fit55({days,parts,busy,curve,rest,mode,earliest,anchor}){
 // Prefer the first possible day. Keep the chosen blocks in chronological order.
 const result=[];let cursor=0;
 for(const d of days){
  const occupied=busy(d).map(e=>[minute55(e.begin),minute55(e.finish)]);
  let start=Math.max(360,earliest(d));
  while(cursor<parts.length){
   const n=parts[cursor];let best=null;
   for(let m=Math.ceil(start/5)*5;m+n<=1380;m+=5){
    if(occupied.some(([a,b])=>m<b+rest&&m+n+rest>a))continue;
    const weight=mode==='early'?0:score55(curve,m,n);
    const cost=cursor===0&&anchor!=null?Math.abs(m-anchor):0;
    if(!best||cost<best.cost||cost===best.cost&&weight>best.weight)best={m,weight,cost};
   }
   if(!best)break;
   const m=best.m;
   result.push({date:d,begin:hm(m),finish:hm(m+n)});
   start=m+n+rest;cursor++
  }
  if(cursor===parts.length)break
 }
 return result
}
function safe55(events,skip=[]){
 const seen=[];
 for(const e of events){
  if(!valid(e.date)||e.begin>=e.finish||minute55(e.finish)>=1440)return false;
  const other=occurrences(e.date).filter(x=>!skip.includes(x.id));
  if([...other,...seen.filter(x=>x.date===e.date)].some(x=>x.begin<e.finish&&x.finish>e.begin))return false;
  seen.push(e)
 }
 return true
}
function totals55(){
 try{return JSON.parse(Campus.totals55())}catch{return null}
}
function stat55(planned,seconds){
 const f=n=>Math.floor(n/60)+'分'+(n%60?n%60+'秒':'');
 if(seconds==null)return '计划 '+planned+' 分钟 · 暂无可读航班记录';
 const delta=seconds-planned*60;
 return '计划 '+planned+' 分钟 · 已记 '+f(seconds)+(seconds?' · '+(delta===0?'用时一致':(delta>0?'多 ':'少 ')+f(Math.abs(delta))):'')
}
function related55(id){
 const ids=book.groups55?.[id]||[id];
 return book.events.filter(e=>ids.includes(e.id)&&movable55(e)).sort((a,b)=>(a.date+a.begin).localeCompare(b.date+b.begin))
}
function panel55(x,existing=[]){
 view(existing.length?'弹性重排':'拆成时间块',true);main.classList.add('planning55');
 if(x.work58)main.append(el('span','','workPlan58'));
 if(x.study56)main.append(el('span','','studyPlan56'));
 const first=field('从哪天开始',!x.work58&&x.due&&x.due>=today()?x.due:today(),'date');
 const cap=select('单块上限',['25','45','60','90'],'45'),space=select('缓冲分钟',['0','5','10','15'],'5');
 const mode=select('优先顺序',['精力高峰','尽早做完'],'精力高峰');
 const days=select('范围',['仅当天','连续 3 天','连续 7 天'],'连续 3 天');
 const total=existing.length?existing.reduce((n,e)=>n+length55(e),0):Number(x.minutes||25);
 const results=el('section'),skip=existing.map(e=>e.id);
 main.append(card(title(x.name),p(total+' 分钟 · '+(existing.length?'只移动选中任务尚未开始且没有航班成果的时间块，保留各块时长。':'均分任务，余数按顺序分给前几块。')),
   first,row(mode,space),existing.length?days:row(cap,days),
   info('每天 06:00–23:00，优先当天。缓冲也适用于课程前后。'+(x.at?'首块优先靠近 '+x.at+'。':'')+'确认后进入可同步日程。')),results,btn(x.work58?'返回工作流':x.study56?'返回学习中心':'返回收集箱',x.work58?flow58:x.study56?study:inbox54));
 function preview(){
  results.replaceChildren();
  const start=val(first),rest=Number(val(space));
  if(!valid(start)||start<today())return results.append(info('请选择今天或之后的日期'));
  const parts=existing.length?existing.map(length55):divide55(total,+val(cap));
  const options={days:Array.from({length:[1,3,7][days.controlEl.selectedIndex]},(_,i)=>shift(start,i)),parts,
   busy:d=>occurrences(d).filter(e=>!skip.includes(e.id)).concat((x.blocked||[]).filter(e=>e.date===d)),curve:curve55(),rest,mode:val(mode)==='尽早做完'?'early':'energy',
   earliest:d=>d===today()?now55():0,anchor:x.at?minute55(x.at):null};
  let times=fit55(options);
  if(times.length<parts.length){
   const fallback=fit55({...options,mode:'early',anchor:null});
   if(fallback.length===parts.length){times=fallback;results.append(p('优选时段不足，已改为尽早排满。'))}
  }
  results.append(title('预览 · '+times.length+' / '+parts.length+' 块'));
  if(!times.length||times.length!==parts.length){
   results.append(p('空档不足，未写入任何安排。试试扩大范围、减小缓冲或选择尽早做完。'));return
  }
  const group=existing.length?[]:times.map((t,i)=>i?key():x.id);
  const next=times.map((t,i)=>{
   const e=existing[i]||{id:group[i],name:x.name,place:x.place||'',kind:'个人',rule:'单次',skip:[]};
   results.append(card(info((i+1)+' / '+parts.length+'　'+parts[i]+' 分钟 · 精力 '+energy55(curve55(),minute55(t.begin))+'/5'),
    title(t.date+'　'+t.begin+' – '+t.finish),existing[i]?p('原定 '+e.date+' '+e.begin):info(e.name)));
   return {...e,...t,end:t.date}
  });
  if(x.due&&times[times.length-1].date>x.due)results.append(p('注意，有时间块晚于原定日期 '+x.due));
  results.append(btn('确认全部安排',()=>{
   if(!results.isConnected)return;
   if(next.concat(existing).some(e=>e.date<today()||e.date===today()&&minute55(e.begin)<now55()))return preview();
   if(!safe55(next,skip)||!existing.length&&book.events.some(e=>group.includes(e.id)))return flash('安排有冲突，请返回核对');
   commit(b=>{
    b.events=b.events.filter(e=>!skip.includes(e.id)).concat(next);
    if(group.length)(b.groups55??={})[x.id]=group;
    if(x.work58)(b.plan58??={})[x.work58]=x.id;
    if(x.study56){
     (b.study56??={})[today()]=group;
     const deck=b.decks56??={};
     for(const id of Object.keys(deck))if(!b.events.some(e=>e.id===id))delete deck[id];
     let pos=0;
     for(let i=0;i<group.length;i++){
      const end=Math.max(pos+1,Math.round(x.study56.length*(i+1)/group.length));
      deck[group[i]]=x.study56.slice(pos,end);pos=end
     }
    }
   },()=>{day=next[0].date;tab=0;board55()})
  },'primary'))
 }
 for(const f of [first,cap,space,days,mode])f.controlEl.onchange=preview;
 preview()
}
function energyCard55(){
 const wrap=el('details','','energy55'),curve=curve55().slice();
 wrap.append(el('summary',book.energy55?'我的精力曲线':'精力曲线 · 点击调整示例'),info('按平常的清醒程度自评，1 低、5 高。仅影响新建议。'));
 const plot=el('div','','bars55');
 curve.forEach((v,i)=>{
  const hour=pad(6+i*3),b=btn('',()=>{curve[i]=curve[i]%5+1;draw()});
  function draw(){
   const bar=el('span');bar.style.height=curve[i]*13+'px';b.replaceChildren(el('b',curve[i]+''),bar,el('small',hour+'时'));
   b.setAttribute('aria-label',hour+' 至 '+pad(9+i*3)+' 时，精力 '+curve[i]+'，点击循环调整')
  }
  draw();plot.append(b)
 });
 wrap.append(plot,row(btn('恢复示例',()=>commit(b=>delete b.energy55,board55)),btn('保存曲线',()=>commit(b=>b.energy55=curve,board55),'primary')));
 return wrap
}

// Dragging is a preview. The same confirmation is available with date/time controls.
let undo55=null;
function move55(e,proposed){
 const old=main.querySelector('.move55');if(old)old.remove();
 const dest=field('日期',day,'date'),time=field('开始',proposed,'time'),note=p(''),duration=length55(e);
 const save=btn('确认移动',()=>{
  if(!box.isConnected)return;
  const next=check();if(!next)return;
  const before=copy(e);
  commit(b=>{b.events[b.events.findIndex(x=>x.id===e.id)]=next},()=>{
   undo55={before,after:next};day=next.date;board55()
  })
 },'primary');
 const box=card(title(e.name),row(dest,time),note,row(btn('取消',()=>box.remove()),save));
 box.classList.add('move55');
 function check(){
  const d=val(dest),start=val(time),end=minute55(start)+duration;
  let next=null;save.disabled=true;
  if(!valid(d)||!start||end>=1440)note.textContent='请选择当天可容纳的完整时段';
  else{
   next={...e,date:d,end:d,begin:start,finish:hm(end)};
   if(!safe55([next],[e.id])){note.textContent='这个时间已有安排，原时段保持不变。';return null}
   note.textContent=start+' – '+next.finish+' · '+duration+' 分钟';save.disabled=false
  }
  return next
 }
 dest.controlEl.oninput=time.controlEl.oninput=check;check();main.prepend(box);box.scrollIntoView({block:'center'})
}
function strip55(events){
 const first=Math.min(6,...events.map(e=>+e.begin.slice(0,2))),last=Math.max(23,...events.map(e=>Math.ceil(minute55(e.finish)/60)));
 const area=el('div','','strip55'),lane=el('div','','lane55');area.append(lane);
 const scale=1.5;lane.style.height=(last-first)*60*scale+'px';
 for(let h=first;h<last;h++){
  const line=el('div',pad(h)+':00','line55');line.style.top=(h-first)*60*scale+'px';lane.append(line)
 }
 // Simultaneous or very short events get separate columns.
 const ends=[],layout=events.map(e=>{
  const start=minute55(e.begin),span=Math.max(44,length55(e)*scale);
  let col=ends.findIndex(end=>end<=start*scale);if(col<0)col=ends.length;
  ends[col]=start*scale+span;
  return {e,start,span,col}
 });
 lane.style.minWidth=(60+ends.length*120)+'px';
 for(const {e,start,span,col} of layout){
  const free=movable55(e),tile=el('div','',free?'block55 free55':'block55');
  tile.style.top=(start-first*60)*scale+'px';tile.style.height=(span-2)+'px';
  tile.style.left='calc(52px + (100% - 54px) * '+(col/ends.length)+')';tile.style.width='calc((100% - 54px) / '+ends.length+' - 3px)';
  const text=el('span',e.begin+'　'+e.name);tile.append(text);
  if(free){
   const grip=btn('⠿',()=>move55(e,e.begin));grip.setAttribute('aria-label','移动 '+e.name);
   let y=null,target=start,drag=false;
   grip.onpointerdown=ev=>{
    if(!ev.isPrimary)return;
    grip.setPointerCapture(ev.pointerId);y=ev.clientY;drag=false;target=start
   };
   grip.onpointermove=ev=>{
    if(y===null||!ev.isPrimary||Math.abs(ev.clientY-y)<4&&!drag)return;
    drag=true;target=Math.max(first*60,Math.min(1439-length55(e),start+Math.round((ev.clientY-y)/scale/5)*5));
    tile.style.transform='translateY('+((target-start)*scale)+'px)';tile.classList.add('lifting55');text.textContent=hm(target)+' – '+hm(target+length55(e))
   };
   function reset(){y=null;tile.style.transform='';tile.classList.remove('lifting55');text.textContent=e.begin+'　'+e.name}
   grip.onpointercancel=grip.onlostpointercapture=reset;
   grip.onpointerup=ev=>{if(y===null)return;reset();if(drag)move55(e,hm(target))};
   grip.onclick=ev=>{if(!drag||ev.detail===0)move55(e,e.begin);drag=false};
   tile.prepend(grip)
  }
  lane.append(tile)
 }
 area.scrollTop=0;
 return area
}
function board55(){
 view('时间块',true);window.refresh55=()=>{if(main.querySelector('.strip55'))board55()};
 const entries=occurrences(day),personal=entries.filter(movable55),actual=totals55();
 const sum=personal.reduce((s,e)=>s+length55(e),0),used=actual?personal.reduce((s,e)=>s+(actual[e.id]||0),0):null;
 const next=d=>{day=d;board55()};
 main.append(row(btn('‹ 前一天',()=>next(shift(day,-1))),btn(day,()=>next(today()),'soft'),btn('后一天 ›',()=>next(shift(day,1)))),
  add(el('section','','hero'),info('单次个人安排 · '+personal.length+' 块'),title(stat55(sum,used)),p('按时间块归属统计，仅计已保存的航班成果。')),
  row(btn('拆分收集任务',inbox54,'primary'),btn('回课表',()=>{tab=0;calendar()})),energyCard55());
 if(undo55){
  const {before,after}=undo55;
  if(book.events.some(e=>JSON.stringify(e)===JSON.stringify(after)))main.append(btn('撤销移动 · '+before.name,()=>{
   if(!safe55([before],[before.id]))return flash('原位置已被占用');
   commit(b=>{b.events[b.events.findIndex(e=>e.id===before.id)]=before},()=>{undo55=null;next(before.date)})
  },'soft'))
 }
 const strip=strip55(entries);
 main.append(info('拖动 ⠿ 每格 5 分钟，点按可跨日。灰色固定，短块放大显示。'),strip);
 strip.scrollTop=Math.max(0,(minute55(entries[0]?.begin||'08:00')-Math.min(360,minute55(entries[0]?.begin||'08:00'))-25)*1.5);
 if(!personal.length)main.append(card(title('给自己一段时间'),btn('新建个人安排',()=>eventForm(null,false,{name:'',date:day,begin:'09:00',finish:'09:25',kind:'个人',rule:'单次',place:''}))));
 for(const e of personal){
  const time=length55(e);
  const c=card(info(e.begin+' – '+e.finish+'　'+e.place),title(e.name),p(stat55(time,actual?(actual[e.id]||0):null)));
  c.append(row(btn('移动',()=>move55(e,e.begin),'soft'),btn('专注航班',()=>Campus.flight55(e.id,e.name,Math.min(120,time)),'primary')));
  if(book.decks56?.[e.id]?.length)c.append(btn('本块复习卡 · '+book.decks56[e.id].length+' 张',()=>openBatch56(book.decks56[e.id]),'soft'));
  const task=tasks58().find(t=>book.plan58?.['w'+t.id]&&related55(book.plan58['w'+t.id]).some(x=>x.id===e.id));
  if(task)c.append(btn('工作流 · '+task.name,flow58));
  if(time>120)c.append(info('单次航班最多 120 分钟，可分次保存。'));
  main.append(c)
 }
}
