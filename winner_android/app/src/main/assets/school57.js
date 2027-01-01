'use strict';
// This store is separate from personal cards, backup payloads and team calendars.
let school57=null,slot57=0,personal57=false;
const fresh57=()=>({label:'校园空间',courses:[],agenda:[],rules:[],bells:[],start:'',term:''});
const day57=d=>Math.round((date(d)-date(today()))/86400000);
const nowTime57=()=>new Date().toTimeString().slice(0,5);
const upcoming57=x=>x.date>today()||x.date===today()&&x.finish>nowTime57();
function weeks57(value){
 const set=new Set();
 for(const part of value.split(/[,，]/)){
  const m=/^(\d{1,2})(?:-(\d{1,2}))?周(?:\(([单双])\))?$/.exec(part);
  if(!m)throw Error('无法识别周次，请用原版模板导入');
  const from=+m[1],to=+(m[2]||m[1]);
  if(from<1||to>32||to<from)throw Error('周次范围异常');
  for(let i=from;i<=to;i++)if(!m[3]||i%2===Number(m[3]==='单'))set.add(i)
 }
 if(!set.size)throw Error('没有有效周次');
 return [...set].sort((a,b)=>a-b)
}
function decode57(raw,start,times){
 if(!valid(start)||monday(start)!==start)throw Error('请填写校历中第 1 周的周一');
 const [term,...rows]=raw.trimEnd().split('\n'),rules=[],courses=new Map();
 if(!/^\d{4}-\d{4}学年第[123]学期$/.test(term)||!rows.length)throw Error('未识别上应大个人课表');
 const year=+term.slice(0,4);
 if(+start.slice(0,4)<year||+start.slice(0,4)>year+1)throw Error('首周年份与原件学年不符');
 const bells=times.split(/[,，\n]/).map(v=>v.trim().split('-'));
 if(bells.some(([a,b,...extra],i)=>extra.length||![a,b].every(t=>/^([01]\d|2[0-3]):[0-5]\d$/.test(t))||a>=b||i&&bells[i-1][1]>a))throw Error('节次时间无效或有重叠');
 const seen=new Set();
 for(const row of rows){
  const [dow,name,code,first,last,week,place,credits,...extra]=row.split('\t');
  if(extra.length||!name||name.length>56||!code||!Number.isFinite(+credits)||+credits<0||+credits>99||! /^[1-7]$/.test(dow)||!(+first>=1&&+last>=+first&&+last<=bells.length))throw Error('请检查课程、学分和节次表是否完整');
  const id='sit'+code,old=courses.get(id);
  if(old&&(old.name!==name||old.credits!==+credits))throw Error('同课程代码的名称或学分不一致，请核对原件');
  courses.set(id,{id,name,credits:+credits,imported:true});
  const weeks=weeks57(week),signature=JSON.stringify([id,dow,first,last,weeks,place]);
  if(!seen.has(signature))rules.push({id,dow:+dow,begin:bells[first-1][0],finish:bells[last-1][1],weeks,place});
  seen.add(signature)
 }
 return {start,term,bells,rules,courses:[...courses.values()]}
}
function expand57(s){
 return s.rules.flatMap(r=>r.weeks.map(w=>({date:shift(s.start,(w-1)*7+r.dow-1),course:r.id,begin:r.begin,finish:r.finish,place:r.place,kind:'课程'})))
}
function busy57(d,exclude=''){
 const list=expand57(school57).concat(school57.agenda).filter(x=>x.date===d&&(!exclude||x.exam!==exclude||x.date===today()&&x.begin<=nowTime57()));
 return personal57?list.concat(occurrences(d)):list
}
const overlap57=(x,y)=>x.begin<y.finish&&y.begin<x.finish;
const course57=id=>school57.courses.find(c=>c.id===id);
const title57=x=>x.name||course57(x.course)?.name||'课程';
function save57(change,done=home57){
 const next=copy(school57);change(next);
 if(!Campus.save57(slot57,JSON.stringify(next)))return flash('保存失败，请核对空间容量或重新打开校园空间');
 school57=next;done()
}
function open57(index=0){
 slot57=index;personal57=false;school57=null;
 try{
  const raw=Campus.read57(index);school57=raw?JSON.parse(raw):fresh57();
  if(!Array.isArray(school57.courses))throw Error();
  home57()
 }catch{view('校园空间',true);main.append(p('资料暂不可读，已保留原文件。'),btn('返回个人空间',exit57))}
}
function exit57(){school57=null;personal57=false;window.onSit57=null;tab=0;calendar()}
function page57(label){
 view(label,true);main.classList.add('school57');
 const back=btn('‹ 校园首页',home57);
 main.prepend(row(back,info('本机空间 '+(slot57+1)),btn('个人空间',exit57)))
}
function scope57(reload){
 const checkbox=el('input');checkbox.type='checkbox';checkbox.checked=personal57;
 checkbox.onchange=()=>{personal57=checkbox.checked;reload()};
 return add(el('label','','scope57'),checkbox,el('span','本次同时避开个人日程 · 只在本机计算'))
}
function home57(){
 if(!school57)return exit57();
 view('校园与学业',true);main.classList.add('school57','home57');
 const s=school57,sorted=s.agenda.filter(upcoming57).sort((a,b)=>(a.date+a.begin).localeCompare(b.date+b.begin));
 const exams=sorted.filter(x=>x.kind==='考试'),next=exams[0],credits=s.courses.reduce((n,c)=>n+c.credits,0),earned=s.courses.filter(c=>c.passed).reduce((n,c)=>n+c.credits,0);
 const change=select('本机校园档案',['空间 1','空间 2','空间 3'],'空间 '+(slot57+1));change.controlEl.onchange=()=>open57(change.controlEl.selectedIndex);
 const settings=el('details','','links56'),alias=field('本机别名 · 无需学号',s.label,'text',24);
 settings.append(el('summary',s.label+' · 空间 '+(slot57+1)+'　切换'),change,alias,btn('保存别名',()=>save57(b=>b.label=val(alias)||'校园空间')),p('三个本机档案分别加密保存，同一解锁设备可切换。无需学校密码。退出后关闭个人忙闲合并。'));
 main.append(settings,add(el('section','','hero'),info((s.term||'自主规划')+' · '+s.courses.length+' 门课'),title(next?count57(next)+'　'+next.name:'规划下一场考试'),p('自记已获 '+ +earned.toFixed(2)+' / '+ +credits.toFixed(2)+' 学分'),btn('＋ 考试',()=>event57('考试'))),
 row(btn('上应大课表',import57,'soft'),btn('课程与学分',courses57),btn('约自习',()=>meet57())),row(btn('校园活动与第二课堂',activity57),btn('返回个人空间',exit57)));
 const when=field('当天安排',today(),'date'),list=el('section');
 const draw=()=>{
  list.replaceChildren();
  if(!valid(val(when)))return;
  const items=busy57(val(when)).sort((a,b)=>a.begin.localeCompare(b.begin));
  for(const e of items)list.append(card(info(e.begin+' – '+e.finish+' · '+e.kind),title(title57(e)),p(e.place||''),items.some(x=>x!==e&&overlap57(x,e))?info('有重叠，请核对'):info('')));
  for(const item of items.filter(x=>x.kind==='复习'&&course57(x.course)))list.append(btn('复习资料 · '+course57(item.course).name,()=>links57(course57(item.course)),'soft'));
  if(!items.length)list.append(p('这一天暂无校园安排'))
 };
 // The dashboard itself never renders private events.
 personal57=false;when.controlEl.onchange=draw;draw();
 main.append(when,list,title('考试与复习'));
 for(const e of exams)main.append(card(info(count57(e)+' · '+e.date+' '+e.begin),title(e.name),p(e.place+' · 目标 '+e.goal+' 分'),row(btn('倒推复习',()=>review57(e),'primary'),btn('编辑',()=>event57('考试',e)),remove57(e))));
 if(!exams.length)main.append(info('暂无待考科目'));
 const history=el('details');history.append(el('summary','已结束考试与全部自习安排'));
 for(const e of s.agenda.filter(e=>e.kind==='考试'&&!upcoming57(e)||['自习','复习'].includes(e.kind)))history.append(card(title(e.name),info(e.date+' '+e.begin),remove57(e)));
 main.append(history)
}
function count57(x){
 const d=day57(x.date);return d>0?'还有 '+d+' 天':d<0?'已结束':x.finish<=nowTime57()?'已结束':x.begin<=nowTime57()?'进行中':'今天 '+x.begin
}
function remove57(e){
 return btn('移除',()=>confirmAction(e.kind==='考试'?'移除考试及关联的未来复习安排？':'移除这条校园记录？',()=>save57(b=>b.agenda=b.agenda.filter(x=>x.id!==e.id&&!(x.exam===e.id&&upcoming57(x))))),'danger')
}
function import57(){
 page57('上应大 · 个人课表');
 let raw='';
 const start=field('第 1 周周一 · 请按校历填写',school57.start,'date'),bells=field('示例节次 · 必须按真实作息核对',school57.bells.length?school57.bells.map(x=>x.join('-')).join(','):'08:00-08:45,08:50-09:35,09:55-10:40,10:45-11:30,13:00-13:45,13:50-14:35,14:55-15:40,15:45-16:30,18:00-18:45,18:50-19:35,19:40-20:25','area',600);
 const preview=el('section'),status=info('仅支持已适配的横版个人周课表 PDF，最多 2 MB。班级课表和扫描件请用旧模板。');
 const clear=()=>preview.replaceChildren();
 start.controlEl.oninput=bells.controlEl.oninput=clear;
 window.onSit57=(data,err)=>{if(!status.isConnected)return;raw=data;clear();status.textContent=err||'已读取 '+data.split('\n')[0]+' · 核对作息后预览'};
 main.append(card(btn('选择教务导出的个人 PDF',()=>Campus.sit57(),'primary'),status),start,bells,btn('预览学期',()=>{
  clear();if(!raw)return flash('请先选择个人课表');
  try{
   const data=decode57(raw,val(start),val(bells));
   if(school57.term&&school57.term!==data.term)return flash('请切换到空白校园档案导入新学期');
   const old=school57.courses.filter(x=>x.imported);
   if(old.some(c=>!data.courses.some(x=>x.id===c.id)))return flash('缺少旧课程，已停止覆盖，请另选空白档案');
   preview.append(title(data.term),p(data.courses.length+' 门 · '+data.rules.length+' 条规则 · '+expand57(data).length+' 次课'));
   for(const c of data.courses)preview.append(card(title(c.name+' · '+c.credits+' 学分'),...data.rules.filter(r=>r.id===c.id).map(r=>p('周'+'一二三四五六日'[r.dow-1]+' '+r.begin+'–'+r.finish+' '+r.place+' · 第 '+r.weeks.join('、')+' 周'))));
   preview.append(btn('确认作息并替换本学期导入课次',()=>save57(b=>{
    data.courses=data.courses.map(c=>({...b.courses.find(x=>x.id===c.id),...c})).concat(b.courses.filter(x=>!x.imported));
    Object.assign(b,data)
   }),'primary'))
  }catch(e){preview.append(p(e.message))}
 },'soft'),preview,p('只保留上课字段，不保存 PDF 原件、学号或教师名单。节假日和临时调课请以学校通知为准。'),btn('原有 CSV 模板 · 进入个人课表',()=>{school57=null;personal57=false;import52()}))
}

function courses57(){
 page57('课程与学分');
 main.append(btn('＋ 自建课程',()=>editCourse57(),'primary'));
 const classes=expand57(school57);
 for(const c of school57.courses){
  const list=classes.filter(x=>x.course===c.id);
  const total=list.length||c.total||0,done=list.length?list.filter(e=>!upcoming57(e)).length:c.done||0;
  const meter=el('progress','','progress56');meter.max=total||1;meter.value=done;
  main.append(card(title(c.name),info(c.credits+' 学分 · '+(c.passed?'已获':'在修')),meter,p((list.length?'已过课次 ':'已学课次 ')+done+' / '+total),row(btn('进度与学分',()=>editCourse57(c)),btn('资料与卡片',()=>links57(c),'soft'))))
 }
 main.append(info('导入课次按时间统计，不代表签到。获得学分需手动确认，只作个人记录。'))
}
function editCourse57(c){
 page57('管理课程');
 const name=field('课程名称',c?.name||'','text',56),credit=field('学分',String(c?.credits??0),'number'),total=field('总课次',String(c?.total||0),'number'),done=field('完成课次',String(c?.done||0),'number'),passed=select('修读状态',['在修','已获学分'],c?.passed?'已获学分':'在修');
 main.append(name,credit,passed);
 if(!c?.imported)main.append(row(total,done));
 main.append(btn('保存',()=>{
  const t=+val(total),n=+val(done),v=+val(credit);
  if(!val(name)||!val(credit)||!Number.isFinite(v)||v<0||v>99||![t,n].every(Number.isInteger)||n<0||n>t||t>1000)return flash('请核对名称、学分和课次');
  save57(b=>{
   const x=c?b.courses.find(x=>x.id===c.id):{id:key()};
   Object.assign(x,{name:val(name),credits:v,total:t,done:n,passed:val(passed)==='已获学分'});if(!c)b.courses.push(x)
  },courses57)
 },'primary'),btn('取消',courses57));
 if(c&&!c.imported)main.append(btn('移除自建课',()=>confirmAction('移除课程关联，保留考试与个人资料？',()=>save57(b=>{
  b.courses=b.courses.filter(x=>x.id!==c.id);for(const e of b.agenda)if(e.course===c.id)e.course=''
 },courses57)),'danger'))
}
function links57(c){
 page57(c.name);
 main.append(p('只保存关联编号。打开或练习时会进入个人空间，复习记录写在个人空间。'));
 for(const id of c.docs||[]){
  const d=findDoc56(id);if(d)main.append(btn('阅读 · '+d.name,()=>leave57(()=>reader(d)),'listItem'))
 }
 const linked=book.cards.filter(x=>c.cards?.includes(x.id)||x.doc&&c.docs?.includes(x.doc));
 for(const x of linked)main.append(btn('回忆 · '+x.q.slice(0,48),()=>leave57(()=>practice56(x)),'listItem'));
 const area=el('section');
 main.append(btn('选择个人资料与卡片',()=>{
  area.replaceChildren();const refs=[];
  for(const [type,list] of [['docs',book.docs],['cards',book.cards]]){
   area.append(title(type==='docs'?'文档 · 包含关联卡片':'单独关联卡片'));
   for(const x of list){
    const f=el('input');f.type='checkbox';f.checked=!!c[type]?.includes(x.id);
    area.append(add(el('label','','scope57'),f,el('span',x.name||x.q)));refs.push({f,type,id:x.id})
   }
  }
  area.append(btn('保存关联',()=>save57(b=>{
   const t=b.courses.find(x=>x.id===c.id);
   for(const type of ['docs','cards'])t[type]=refs.filter(x=>x.type===type&&x.f.checked).map(x=>x.id)
  },courses57),'primary'))
 },'soft'),area)
}
function leave57(run){school57=null;personal57=false;window.onSit57=null;tab=4;run()}
function event57(kind,old=null){
 page57(kind+'安排');
 const exam=kind==='考试',name=field('名称',old?.name||'','text',56),dateField=field('日期',old?.date||today(),'date'),start=field('开始',old?.begin||'09:00','time'),end=field('结束',old?.finish||'10:30','time'),place=field('地点',old?.place||'','text',64);
 const course=picker('课程',school57.courses,old?.course),goal=field('目标分',String(old?.goal??85),'number'),level=field('当前自估分',String(old?.level??60),'number');
 main.append(name,dateField,row(start,end),place);
 if(exam)main.append(course,info('百分制，用于估算复习量。修改考试时间后请重新生成计划。'),row(level,goal));
 main.append(btn('保存到校园空间',()=>{
  const item={id:old?.id||key(),name:val(name),date:val(dateField),kind,begin:val(start),finish:val(end),place:val(place)};
  if(!item.name||!valid(item.date)||!item.begin||!item.finish||item.begin>=item.finish)return flash('请核对名称、日期和时间');
  if(exam){
   if(![level,goal].every(f=>val(f)&&+val(f)>=0&&+val(f)<=100))return flash('请核对分数');
   Object.assign(item,{course:val(course),goal:+val(goal),level:+val(level)})
  }
  const write=()=>save57(b=>{b.agenda=b.agenda.filter(x=>x.id!==item.id&&!(old&&x.exam===item.id&&(x.date>today()||x.date===today()&&x.begin>nowTime57())));b.agenda.push(item)});
  if(old||busy57(item.date).some(x=>overlap57(item,x)))confirmAction('请核对时段冲突。编辑会清除关联的未来复习安排，确认保存？',write);else write()
 },'primary'))
}
function reverse57(exam,count,len,busy,base,now){
 const result=[];
 for(let d=shift(exam.date,-1),i=0;d>=base&&i<180&&result.length<count;i++,d=shift(d,-1)){
  const fit=fit55({days:[d],parts:[len],busy,curve:[3,3,3,3,3,3],rest:5,mode:'early',earliest:x=>x===base?Math.max(480,now):480});
  if(fit.length)result.unshift(fit[0])
 }
 return result
}
function review57(e){
 page57('考前倒推');
 const n=Math.min(14,Math.max(3,Math.ceil((e.goal-e.level)/5)+2)),count=field('复习次数',String(n),'number'),length=select('每次分钟',['25','45','60'],'45'),out=el('section');
 function draw(){
  out.replaceChildren();
  const k=Number(val(count));if(!Number.isInteger(k)||k<1||k>30)return out.append(p('次数范围 1–30'));
  const plan=reverse57(e,k,+val(length),d=>busy57(d,e.id),today(),now55());
  if(plan.length<k)return out.append(p('考前仅有 '+plan.length+' 天可用。请减少次数或时长，原计划未修改。'));
  const items=plan.map((t,i)=>({...t,id:key(),kind:'复习',exam:e.id,course:e.course,place:'',name:e.name+' · '+(i===k-1?'模拟复盘':i<k/3?'梳理考点':'主动回忆')}));
  for(const x of items)out.append(card(title(x.name),p(x.date+' '+x.begin+' – '+x.finish)));
  out.append(btn('确认替换未来复习安排',()=>save57(b=>{
   b.agenda=b.agenda.filter(x=>x.exam!==e.id||x.date<today()||x.date===today()&&x.begin<=nowTime57()).concat(items)
  }),'primary'))
 }
 count.controlEl.oninput=length.controlEl.onchange=draw;
 main.append(title(e.name+' · '+count57(e)),p('从考前一天往前找，每天一场。每差 5 分建议增加一次，另留两次整理与复盘，建议值限定 3–14 次，可修改。'),row(count,length),scope57(draw),out);
 const c=course57(e.course);if(c)main.append(btn('去课程资料与卡片',()=>links57(c)));
 draw()
}
function activity57(){
 page57('校园活动与第二课堂');
 main.append(card(title('上海应用技术大学'),p('通过系统浏览器访问，按校方提示登录。此处仅记录个人安排，不提交申请。'),row(btn('团委 · 第二课堂活动申请',()=>Campus.site57(1),'soft'),btn('学校官网',()=>Campus.site57(0)))),
 row(btn('＋ 校园活动',()=>event57('活动')),btn('＋ 第二课堂',()=>event57('第二课堂'))));
 for(const e of school57.agenda.filter(x=>['活动','第二课堂'].includes(x.kind)))main.append(card(info(e.kind+' · '+e.date+' '+e.begin),title(e.name),p(e.place),row(btn('编辑',()=>event57(e.kind,e)),remove57(e))))
}

function common57(masks,width){
 if(masks.length<2||!Number.isInteger(width)||width<1||width>28||masks.some(m=>!/^[01]{28}$/.test(m)))return [];
 return rank(masks,width).filter(x=>x.n===masks.length)
}
function meet57(d=shift(today(),1)){
 page57('一起自习');
 const f=field('日期',d,'date'),duration=select('分钟',['30','60','90','120'],'60');
 f.controlEl.onchange=()=>{if(valid(val(f)))meet57(val(f))};
 const grid=el('div','','grid'),result=el('section'),out=field('我的空闲码 · 长按复制'),entry=field('粘贴同日同伴码，每行一份','','area',2400);
 const chosen57=new Set(),token=key(),room=field('邀约地点 · 将随邀约公开','','text',50);
 out.controlEl.readOnly=true;out.hidden=true;
 function free(i){return (d>today()||d===today()&&slot(i)>nowTime57())&&!busy57(d).some(x=>overlap57(x,{begin:slot(i),finish:slot(i+1)}))}
 function paint(){
  result.replaceChildren();grid.replaceChildren();out.hidden=true;
  for(let i=0;i<28;i++){
   const b=btn(slot(i),()=>{if(chosen57.has(i))chosen57.delete(i);else chosen57.add(i);paint()});
   b.disabled=!free(i);if(b.disabled)chosen57.delete(i);
   b.setAttribute('aria-pressed',String(chosen57.has(i)));grid.append(b)
  }
 }
 function mask(){return Array.from({length:28},(_,i)=>chosen57.has(i)&&free(i)?'1':'0').join('')}
 const share=btn('生成本次空闲码',()=>{
  const m=mask();if(!m.includes('1'))return flash('请选择愿意分享的空档');
  out.hidden=false;out.controlEl.value='W57.'+d+'.'+token+'.'+m;out.controlEl.select()
 });
 function matchAll(){
  result.replaceChildren();const masks=new Map([[token,mask()]]);
  for(const line of val(entry).split(/\n+/)){
   const m=/^W57\.(\d{4}-\d\d-\d\d)\.([a-z0-9]{3,24})\.([01]{28})$/.exec(line.trim());
   if(!m||m[1]!==d||m[2]===token)return flash('请仅粘贴同日其他人的 W57 码');
   masks.set(m[2],m[3])
  }
  const width=+val(duration)/30,options=common57([...masks.values()],width);
  result.append(title(masks.size+' 人全部有空 · '+options.length+' 个时段'));
  for(const {i} of options)result.append(btn(slot(i)+' – '+slot(i+width)+'　生成邀约',()=>{
   if(!val(room))return flash('请先填写邀约地点');
   if(!mask().slice(i,i+width).split('').every(x=>x==='1'))return paint();
   const invite=field('长按复制以下邀约给同伴','自习邀约 · '+d+' '+slot(i)+'–'+slot(i+width)+'（北京时间）\n地点：'+val(room)+'\n请回复是否参加。','area',300);
   invite.controlEl.readOnly=true;
   result.replaceChildren(invite,btn('保存到我的校园日程',()=>save57(b=>b.agenda.push({id:key(),date:d,begin:slot(i),finish:slot(i+width),kind:'自习',name:'结伴自习',place:val(room)})),'primary'));
   invite.controlEl.select()
  },'soft'))
 }
 entry.controlEl.oninput=room.controlEl.oninput=duration.controlEl.onchange=()=>result.replaceChildren();
 main.append(row(f,duration),scope57(paint),p('选中愿意分享的半小时。空闲码只含日期、临时代号和时段，不验证身份。同一代号只计一次，离开后重新生成。'),grid,share,out,entry,room,btn('找所有人共同空档',matchAll,'primary'),result);
 paint()
}
