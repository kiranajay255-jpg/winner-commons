// Local study material, source-grounded prompts and self-assessment.
function brainState(b){
 b.docs??=[];b.tests??=[];b.errors??={};b.cardVersions??={};
 for(const c of b.cards)b.cardVersions[c.id]??={[b.me]:1}
}
function toolsPanel(){
 const box=el('div','','toolGrid');
 for(const [label,hint,fn] of [
  ['课程书架','导入 · 阅读 · 出题',()=>shelf()],['模拟考试','抽题 · 复盘',()=>examSetup()],
  ['错题本',Object.keys(book.errors).length+' 道待巩固',mistakes],['成长档案','复习与测验趋势',growth],
  ['无线同步','可信设备 · 增量',wireless],['知识图谱','查看学习脉络',()=>graph()]
 ])box.append(add(btn('',fn),el('strong',label),info(hint)));
 return box
}
function shelf(course=''){
 view('阅读空间');
 main.append(btn('打开 PDF 原件 · 续读与批注',()=>Campus.pdf52(),'primary'),info('在本机重新选择同一原件将恢复位置。文字提取仍在导入文件中。'));
 const pick=picker('按课程筛选',book.events,course);
 pick.controlEl.options[0].text='所有课程';
 pick.controlEl.onchange=()=>shelf(val(pick));
 const list=el('section'),f=field('检索标题或正文');
 function show(){
  list.replaceChildren();
  for(const d of [...book.docs].reverse()){
   if(course&&course!==d.course||!(d.name+' '+d.text).toLowerCase().includes(val(f).toLowerCase()))continue;
   const name=book.events.find(e=>e.id===d.course)?.name||'未关联';
   list.append(card(info(name+' · '+d.text.length+' 字'),title(d.name),info('阅读位置 '+((d.page||0)+1)+' / '+Math.ceil(d.text.length/1200)+' 屏'+(book.finished56?.[d.id]?' · 已读完':'')),p(d.text.slice(0,74)),row(
    btn('阅读',()=>reader(d),'primary'),btn('小 Win 出题',()=>generate(d)),btn('管理',()=>documentForm(d)))))
  }
  if(!list.childElementCount)list.append(card(title('暂无匹配资料'),p('导入讲义或粘贴提纲，再选择课程。')))
 }
 f.controlEl.oninput=show;
 const choose=btn('导入文件',()=>{
  window.onDocument=(name,body)=>{
   if(!choose.isConnected)return;
   if(!name)return flash(body);
   documentForm(null,course,name,body)
  };
  if(window.Campus?.choose)Campus.choose();else flash('请在安卓端选择文件，也可粘贴正文')
 },'primary');
 main.append(card(row(choose,btn('粘贴正文',()=>documentForm(null,course))),info('提取文字 · PDF 需安卓 15+，支持 DOCX、PPTX、TXT、MD。文档 ≤16 MiB，正文 ≤20 万字。')),pick,f,list,btn('返回学习中心',study));show()
}
function documentForm(d,course='',name='',text=''){
 view(d?'管理资料':'核对导入内容',true);
 const t=field('资料名称',d?.name||name.slice(0,100)),c=picker('关联课程',book.events,d?.course||course);
 const body=field('正文',d?.text||text,'area',200000);body.controlEl.rows=10;
 if(d)body.controlEl.readOnly=true;
 main.append(card(t,c,body),row(btn('保存资料',()=>{
  if(!val(t)||!val(body)||val(body).length>200000)return flash('核对标题和正文长度');
  commit(b=>{
   if(d)Object.assign(b.docs.find(x=>x.id===d.id),{name:val(t),course:val(c)});
   else b.docs.push({id:key(),name:val(t),course:val(c),text:val(body),page:0})
  },()=>shelf(val(c)))
 },'primary'),btn('取消',()=>shelf(course))));
 if(d)main.append(btn('删除本机资料',()=>confirmAction('删除正文、相关摘录与批注，已生成的卡片与考试记录仍保留。',()=>commit(b=>{
  b.docs=b.docs.filter(x=>x.id!==d.id);if(b.read52)delete b.read52[d.id];
  if(b.finished56)delete b.finished56[d.id];
  for(const x of b.cards)if(x.doc===d.id){delete x.doc;if(b.refs56)delete b.refs56[x.id]}
 },()=>shelf())),'danger'))
}
function reader(d,page=d.page||0,target=null){
 view('阅读');
 const marks=book.read52?.[d.id]||{},panel=card(el('pre',d.text.slice(page*1200,(page+1)*1200),'read52'));
 const style=()=>{panel.className=''+(book.paper52||'');panel.firstChild.className='read52'+(book.large52?' large52':'')};
 style();
 const note=field('本页笔记',marks[page]||'','area',1200),tools=el('details');
 tools.append(el('summary','书签与笔记 · '+Object.keys(marks).length),note,row(
  btn('保存本页',()=>commit(b=>{b.read52??={};b.read52[d.id]??={};b.read52[d.id][page]=val(note)},()=>{reader(d,page);flash('已保存书签')})),
  btn('移除书签',()=>commit(b=>{if(b.read52?.[d.id])delete b.read52[d.id][page]},()=>reader(d,page)),'soft')));
 for(const [n,text] of Object.entries(marks))tools.append(btn('第 '+(+n+1)+' 屏　'+text.slice(0,30),()=>move(+n),'soft'));
 main.append(row(btn('字号',()=>commit(b=>b.large52=!b.large52,style),'soft'),btn('纸色',()=>commit(b=>b.paper52=b.paper52==='paper52'?'night52':b.paper52?'':'paper52',style),'soft')),tools);
 const size=1200,pages=Math.ceil(d.text.length/size);
 const f=field('查找关键词');
 const move=i=>commit(b=>b.docs.find(x=>x.id===d.id).page=i,()=>reader(book.docs.find(x=>x.id===d.id),i));
 const prev=btn('上一页',()=>move(page-1)),next=btn('下一页',()=>move(page+1));
 prev.disabled=!page;next.disabled=page>=pages-1;
 main.append(title(d.name),row(btn('询问本文',()=>workspace('',d.id),'soft'),btn('生成导图',()=>mapDraft(d))),row(f,btn('查找',()=>{
  const q=val(f);if(!q)return;
  let i=d.text.indexOf(q,(page+1)*size);if(i<0)i=d.text.indexOf(q);
  if(i<0)return flash('未找到');move(Math.floor(i/size));flash('已定位到第 '+(Math.floor(i/size)+1)+' 屏')
 })),row(prev,info((page+1)+' / '+pages),next),panel,
 row(btn('本页出题',()=>generate(d,page),'primary'),btn('知识图谱',()=>graph(d.id)),btn('返回书架',()=>shelf())));
 readTools56(d,page,panel,target)
}
function prompts(text){
 const out=[],seen=new Set();
 for(const raw of text.split(/[\n。！？；]+/)){
  const line=raw.trim().replace(/^[-•\d.、\s]+/,'');
  if(line.length<5||line.length>290||line.startsWith('#')||/[<>]/.test(line))continue;
  const m=line.match(/^(.{2,36}?)(?:是指|指的是|定义为|是|[:：])\s*(.{2,})$/);
  const term=m?m[1].trim():line.match(/[A-Za-z][A-Za-z0-9-]{2,}|[\u4e00-\u9fff]{2,5}/)?.[0];
  if(!term||term===line||seen.has(term))continue;
  const q=m?'如何解释「'+term+'」？':line.split(term).join('____');
  const a=m?m[2].trim():term;
  if(!a)continue;
  out.push({q,a,line});seen.add(term);if(out.length===10)break
 }
 return out
}
function generate(d,page=null){
 view('小 Win · 核对题目',true);
 const source=page===null?d.text:d.text.slice(page*1200,(page+1)*1200);
 const list=prompts(source),fields=[];
 main.append(title(d.name),p('按定义句和关键词在本机生成，最多 10 题。请对照原句修改。清空问题可跳过。'));
 for(const item of list){
  const q=field('题目',item.q,'area',300),a=field('参考答案',item.a,'area',1600);
  fields.push({q,a,line:item.line});main.append(card(info('原句 · '+item.line),q,a))
 }
 if(!list.length)main.append(p('没有可用短句，可在正文中使用「概念：解释」格式。'));
 function save(test){
  const add=[],refs={},used=new Set(book.cards.map(c=>c.q.trim()));
  for(const {q,a,line} of fields){
   if(!val(q))continue;
   if(!val(a))return flash('请补全答案');
   if(used.has(val(q)))continue;
   const id=key(),start=d.text.indexOf(line,page===null?0:page*1200);
   if(start>=0)refs[id]={id,doc:d.id,start,quote:line,memo:''};
   used.add(val(q));add.push({id,q:val(q),a:val(a),doc:d.id,course:d.course,note:'',days:0,due:today(),reps:0,misses:0})
  }
  if(!add.length)return flash('没有新题目，同题已跳过');
  commit(b=>{b.cards.push(...add);Object.assign(b.refs56??={},refs)},()=>test?exam(add):study())
 }
 if(list.length)main.append(row(btn('存为记忆卡',()=>save(false),'soft'),btn('入库并测验',()=>save(true),'primary')));
 main.append(btn('返回书架',()=>shelf()))
}
function shuffle(items){
 const a=items.slice();
 for(let i=a.length-1;i>0;i--){const j=Math.floor(Math.random()*(i+1));[a[i],a[j]]=[a[j],a[i]]}
 return a
}
function examSetup(){
 view('模拟考试');
 const pick=picker('课程范围',book.events,''),count=select('抽题上限',['5','10','20'],'10');
 pick.controlEl.options[0].text='所有课程';
 main.append(card(pick,count,p('从卡片随机抽题。答案不足三种时改用简答自评。交卷后保存成绩，复习间隔保持不变。'),
 btn('开始考试',()=>exam(shuffle(book.cards.filter(c=>!val(pick)||c.course===val(pick))).slice(0,+val(count))),'primary')),
 row(btn('错题重练',mistakes),btn('从资料出题',()=>shelf()),btn('返回学习中心',study)))
}
function exam(set){
 if(!set.length)return flash('当前范围没有卡片，请先制卡');
 const items=shuffle(set),attempts=[];let pos=0;
 function draw(){
  const c=items[pos];view('模拟考试',true);
  const options=shuffle([...new Set(items.filter(x=>x.q!==c.q&&x.a!==c.a).map(x=>x.a))]).slice(0,3);
  main.append(info('第 '+(pos+1)+' / '+items.length+' 题'),card(title(c.q)));
  const answer=(ok,choice)=>{
   attempts.push({id:c.id,q:c.q,a:c.a,ok,choice});pos++;
   if(pos<items.length)draw();else finish()
  };
  if(options.length>=2){
   for(const a of shuffle([...options,c.a]))main.append(btn(a,()=>answer(a===c.a,a),'listItem'))
  }else{
   const f=field('我的答案','','area',1600);
   const check=btn('对照自评',()=>{
    check.remove();f.controlEl.readOnly=true;
    main.append(card(info('参考答案'),p(c.a)),row(btn('未掌握',()=>answer(false,val(f))),btn('已掌握',()=>answer(true,val(f)),'primary')))
   });main.append(f,check)
  }
  main.append(btn('退出本次',()=>confirmAction('放弃本次考试？',study),'danger'))
 }
 function finish(){
  view('确认交卷',true);
  const correct=attempts.filter(x=>x.ok).length;
  main.append(card(title('已作答 '+items.length+' 题'),btn('交卷并保存',()=>{
   commit(b=>{
    for(const r of attempts){
     if(r.ok)delete b.errors[r.id];else b.errors[r.id]={...r,day:today()}
    }
    b.tests.push({day:today(),correct,total:items.length});b.tests=b.tests.slice(-100)
   },()=>{
    view('测验复盘');
    main.append(card(title('答对 '+correct+' / '+items.length+' 题'),row(btn('错题本',mistakes),btn('成长档案',growth))));
    for(const x of attempts)main.append(card(info(x.ok?'正确':'待巩固'),title(x.q),p('作答 · '+x.choice),p('参考 · '+x.a)))
   })
  },'primary')))
 }
 draw()
}
function mistakes(){
 view('错题本');
 const rows=Object.values(book.errors),live=book.cards.filter(c=>book.errors[c.id]);
 main.append(p('重新答对后自动移出。卡片修改后保留原错题快照，重练采用当前题目。'));
 if(live.length)main.append(errors56(),btn('重练错题',()=>exam(shuffle(live).slice(0,20)),'primary'));
 if(!rows.length)main.append(card(title('暂无错题'),btn('模拟考试',examSetup)));
 for(const x of rows)main.append(card(info(x.day),title(x.q),p('上次 · '+x.choice),p('参考 · '+x.a),
 cause56(x),btn('移出错题本',()=>commit(b=>delete b.errors[x.id],mistakes))));
 main.append(btn('返回学习中心',study))
}
function growth(){
 view('个人成长档案');main.append(btn('每周复盘 · 目标与时间',()=>review59(),'soft'));
 main.append(btn('我的数字作品集',()=>portfolio(),'primary'));annualReport();
 const days=Object.keys(book.practice).filter(x=>book.practice[x]>0),last=book.tests.slice(-7);
 const n=last.reduce((a,t)=>a+t.total,0),ok=last.reduce((a,t)=>a+t.correct,0);
 let streak=0;while(book.practice[shift(today(),-streak)])streak++;
 main.append(add(el('section','','hero learn'),info('本机累计 · '+days.length+' 个学习日'),el('h1','连续复习 '+streak+' 天'),p(book.cards.length+' 张卡片 · '+book.docs.length+' 份资料')),
 card(title('近七次测验'),p(n?'共 '+n+' 题，答对 '+ok+' 题 · '+Math.round(ok*100/n)+'%':'完成测验后查看趋势'),
 ...last.reverse().map(t=>{const meter=el('progress');meter.max=t.total;meter.value=t.correct;return row(info(t.day+' · '+t.correct+'/'+t.total),meter)})),
 card(title('下一步'),p(Object.keys(book.errors).length?'先巩固 '+Object.keys(book.errors).length+' 道错题':queue().length?'今天有 '+queue().length+' 张到期卡':'今天的复习已完成'),row(btn('错题本',mistakes),btn('返回学习中心',study))))
}
function diagram(x,nodes,navigate=graph){
 const ns='http://www.w3.org/2000/svg',svg=document.createElementNS(ns,'svg');
 const shape=(type,attrs,text='')=>{
  const e=document.createElementNS(ns,type);for(const [k,v] of Object.entries(attrs))e.setAttribute(k,v);
  e.textContent=text;svg.append(e);return e
 };
 svg.setAttribute('viewBox','0 0 340 290');svg.setAttribute('aria-label','直接关联，最多展示六项');
 const ids=[...x.to].slice(0,6);
 const short=v=>{
  const text=v.name.replace(/^如何解释「(.+)」？$/,'$1').replace(/\.(pptx|pdf|docx|txt|md)$/i,'');
  const clean=Array.from(text);
  return clean.length<=6?text:clean.slice(0,5).join('')+'…'
 };
 const points=ids.map((id,i)=>[170+115*Math.cos(i*2*Math.PI/ids.length-Math.PI/2),145+110*Math.sin(i*2*Math.PI/ids.length-Math.PI/2)]);
 for(const [a,b] of points)shape('line',{x1:170,y1:145,x2:a,y2:b,stroke:'#62b9a5','stroke-width':2});
 function node(v,a,b,center){
  const box=shape('g',{transform:'translate('+a+' '+b+')',role:'button',tabindex:0,'aria-label':v.name});
  box.append(shape('rect',{x:-51,y:-28,width:102,height:56,rx:17,fill:center?'#155445':'#d2f3ef'}));
  for(const [s,y] of [[v.type,-6],[short(v),14]])box.append(shape('text',{'text-anchor':'middle',y,'font-size':13,fill:center?'white':'#10493e'},s));
  box.onclick=()=>center?v.open():navigate(v.id);box.onkeydown=e=>{if(e.key==='Enter')box.onclick()}
 }
 node(x,170,145,true);ids.forEach((id,i)=>node(nodes.get(id),...points[i],false));return svg
}

const airports=[
 ['东京','HND',140,36],['北京','PEK',116,40],['香港','HKG',114,22],['新加坡','SIN',104,1],
 ['悉尼','SYD',151,-34],['巴黎','CDG',2,49],['伦敦','LHR',0,51],['开罗','CAI',31,30],
 ['纽约','JFK',-74,41],['旧金山','SFO',-122,38],['迪拜','DXB',55,25],['里约','GIG',-43,-23]
];
function flightStats(log,year){
 const rows=log.filter(r=>!r.rest&&r.time?.startsWith(year+'-')&&r.bank>0),minutes=Array(12).fill(0),groups=new Map(),ports=new Set();
 let ms=0;
 for(const r of rows){
  const t=Math.max(0,Math.min(Number(r.bank)||0,r.target||7200000,7200000)),month=Number(r.time.slice(5,7))-1;
  if(!(month>=0&&month<12))continue;
  minutes[month]+=t/60000;ms+=t;
  const g=r.category||'未分组';groups.set(g,(groups.get(g)||0)+t);
  if(r.arrival&&r.target>0&&t>=r.target)ports.add(r.arrival)
 }
 return {rows,minutes,groups,ports,total:Math.floor(ms/60000),miles:Math.floor(ms/60000)*12}
}
function airportMap(ports){
 const svg=document.createElementNS('http://www.w3.org/2000/svg','svg');
 const draw=(type,attrs)=>{
  const v=document.createElementNS(svg.namespaceURI,type);
  for(const [k,val] of Object.entries(attrs))v.setAttribute(k,val);svg.append(v);return v
 };
 svg.setAttribute('viewBox','0 0 360 160');svg.setAttribute('aria-label','从上海出发的航线示意图');
 for(let i=20;i<360;i+=40)draw('path',{d:'M'+i+' 0v160',stroke:'#30566c','stroke-width':.6});
 for(let i=20;i<160;i+=30)draw('path',{d:'M0 '+i+'h360',stroke:'#30566c','stroke-width':.6});
 for(const d of ['M12 18L52 7 124 14 92 44 81 65 101 77 70 63 43 32Z','M99 74L143 91 109 142 102 104Z','M169 42L205 9 334 14 362 23 320 51 301 62 283 77 262 54 250 73 222 43 202 49Z','M163 50L207 48 226 74 200 121 184 86 160 76Z','M293 101L323 91 338 117 305 122Z'])
  draw('path',{d,fill:'#365c70'});
 for(const [city,code,lon,lat] of airports){
  const x=180+lon,y=80-lat,hit=ports.has(city);
  if(hit)draw('path',{d:'M301 49 Q'+((301+x)/2)+' '+Math.max(3,Math.min(y,49)-30)+' '+x+' '+y,stroke:'#63f2ca',fill:'none','stroke-width':1.7});
  draw('circle',{cx:x,cy:y,r:hit?3.6:2.1,fill:hit?'#ffe69c':'#aac6ce'})
 }
 draw('circle',{cx:301,cy:49,r:4,fill:'white'});
 return svg
}
function travelAwards(s){
 const complete=s.rows.filter(x=>x.target>0&&x.bank>=x.target);
 const stops=airports.filter(([city])=>s.ports.has(city));
 const regions=new Set(stops.map(([,code])=>{
  if(['JFK','SFO'].includes(code))return '北美';
  if(['LHR','CDG'].includes(code))return '欧洲';
  return ({GIG:'南美',CAI:'非洲',SYD:'大洋洲'})[code]||'亚洲'
 }));
 const days=new Set(complete.map(x=>x.time.slice(0,10)));
 return [['首航',complete.length,1],['四城漫游',stops.length,4],['跨越三洲',regions.size,3],['七日足迹',days.size,7],['环球收藏',stops.length,airports.length]]
}
function routeGlobe(ports,stats){
 const canvas=el('canvas','','world38'),ctx=canvas.getContext('2d'),label=info(''),rad=Math.PI/180;
 canvas.width=720;canvas.height=580;
 canvas.setAttribute('aria-label','上海出发 · 拖动旋转航线球');
 const marked=airports.filter(([name])=>ports.has(name));
 const menu=select('查看航线',airports.map(([name])=>name),marked[0]?.[0]||airports[0][0]);
 const unit=(lon,lat)=>[Math.cos(lat*rad)*Math.sin(lon*rad),Math.sin(lat*rad),Math.cos(lat*rad)*Math.cos(lon*rad)];
 const start=unit(121.5,31.2);
 let yaw=112,pitch=25,drag,frame=0,t=0;
 const project=([x,y,z])=>{
  const a=yaw*rad,b=pitch*rad,h=z*Math.cos(a)+x*Math.sin(a);
  return [180+119*(x*Math.cos(a)-z*Math.sin(a)),143-119*(y*Math.cos(b)-h*Math.sin(b)),h*Math.cos(b)+y*Math.sin(b)]
 };
 const arc=(end,f)=>{
  const angle=Math.acos(Math.min(1,Math.max(-1,start.reduce((sum,x,i)=>sum+x*end[i],0))));
  const p=start.map((x,i)=>x*Math.sin(angle*(1-f))+end[i]*Math.sin(angle*f));
  return p.map(x=>x*(1+.13*Math.sin(Math.PI*f))/Math.hypot(...p))
 };
 const line=(arr,color,w)=>{
  ctx.beginPath();let pen=false;
  for(const xyz of arr){
   const [x,y,z]=project(xyz);
   if(z<0&&Math.hypot(x-180,y-143)<119){pen=false;continue}
   if(pen)ctx.lineTo(x,y);else ctx.moveTo(x,y);
   pen=true
  }
  ctx.strokeStyle=color;ctx.lineWidth=w;ctx.stroke()
 };
 const dot=(v,r,color)=>{
  const [x,y,z]=project(v);
  if(z<0&&Math.hypot(x-180,y-143)<119)return;
  ctx.beginPath();ctx.arc(x,y,r,0,Math.PI*2);ctx.fillStyle=color;ctx.fill()
 };
 const grids=[],coasts=[
 [-168,65,-137,70,-97,75,-60,50,-78,32,-90,18,-108,23,-126,49,-168,65],
 [-80,10,-58,7,-35,-7,-48,-26,-69,-55,-78,-18,-80,10],
 [-17,15,0,35,30,31,51,10,35,-26,18,-35,10,-5,-17,15],
 [-10,37,5,54,30,69,85,73,167,65,145,44,122,31,106,4,87,22,77,7,56,27,36,40,-10,37],
 [112,-24,130,-12,148,-17,153,-33,134,-36,113,-33,112,-24]
 ].map(a=>Array.from({length:a.length/2},(_,i)=>unit(a[i*2],a[i*2+1])));
 for(let i=-180;i<180;i+=30)grids.push(Array.from({length:61},(_,n)=>unit(i,n*3-90)));
 for(let i=-60;i<=60;i+=30)grids.push(Array.from({length:121},(_,n)=>unit(n*3-180,i)));
 const routes=airports.map(([name,code,x,y])=>({name,code,end:unit(x,y),path:Array.from({length:61},(_,k)=>arc(unit(x,y),k/60))}));
 const journal=el('div','','journey40');
 const draw=()=>{
  ctx.setTransform(2,0,0,2,0,0);ctx.clearRect(0,0,360,290);
  for(let i=1;i<72;i++){
   ctx.fillStyle=i%3?'#a4dff066':'#fff9';
   ctx.fillRect(i*79%360,i*i*13%290,1.2,1.2)
  }
  const g=ctx.createRadialGradient(130,68,10,180,143,120);
  g.addColorStop(0,'#337f93');g.addColorStop(.86,'#102f52');g.addColorStop(1,'#24567a');
  ctx.beginPath();ctx.arc(180,143,119,0,Math.PI*2);ctx.fillStyle=g;ctx.fill();
  for(const p of grids)line(p,'#7ed2cf55',.6);
  for(const p of coasts)line(p,'#96dfc9a6',1.5);
  for(const r of routes)dot(r.end,2,'#b5cadd');
  for(const r of routes)if(ports.has(r.name)){line(r.path,'#68e6c1',1.15);dot(r.end,2.5,'#94ffe1')}
  const route=routes[menu.controlEl.selectedIndex];
  line(route.path,'#ffcb75',2.2);dot(start,4,'white');dot(route.end,4,'#ffcb75');
  if(frame){
   const [x,y,z]=project(arc(route.end,t)),[u,v]=project(arc(route.end,t+.001));
   if(z>=0||Math.hypot(x-180,y-143)>=119){
    ctx.save();ctx.translate(x,y);ctx.rotate(Math.atan2(v-y,u-x));
    ctx.fillStyle='white';ctx.shadowBlur=6;ctx.shadowColor='#ffbd58';
    ctx.beginPath();ctx.moveTo(9,0);ctx.lineTo(-5,-6);ctx.lineTo(-2,0);ctx.lineTo(-5,6);ctx.fill();ctx.restore()
   }
  }
  ctx.fillStyle='#e7fcff';ctx.font='bold 12px sans-serif';ctx.fillText('SHA   /   '+route.code,12,18)
 };
 const center=()=>{
  const r=routes[menu.controlEl.selectedIndex],p=arc(r.end,.5);
  yaw=Math.atan2(p[0],p[2])/rad;pitch=Math.atan2(p[1],Math.hypot(p[0],p[2]))/rad;
  const km=Math.round(6371*Math.acos(Math.max(-1,Math.min(1,r.end.reduce((s,v,i)=>s+v*start[i],0)))));
  const visits=stats.rows.filter(x=>x.arrival===r.name&&x.target>0&&x.bank>=x.target&&x.target<=7200000)
    .sort((a,b)=>b.time.localeCompare(a.time));
  journal.replaceChildren(title(r.code+'   /   约 '+km.toLocaleString()+' km'),info('示意球面距离 · 本年抵达 '+visits.length+' 次'));
  for(const v of visits.slice(0,3))journal.append(el('p',v.time.slice(0,10)+' · '+Math.floor(v.target/60000)+' 分钟 · '+(v.category||'未分组')));
  label.textContent='上海 → '+r.name+(ports.has(r.name)?' · 本年已抵达':' · 预览航线');draw()
 };
 function chooseRoute(i){
  cancelAnimationFrame(frame);frame=0;menu.controlEl.selectedIndex=i;center()
 }
 menu.controlEl.onchange=()=>chooseRoute(menu.controlEl.selectedIndex);
 canvas.onpointerdown=e=>{canvas.setPointerCapture(e.pointerId);drag=[e.clientX,e.clientY,yaw,pitch]};
 canvas.onpointermove=e=>{if(drag){yaw=drag[2]-(e.clientX-drag[0])*.6;pitch=Math.max(-85,Math.min(85,drag[3]+(e.clientY-drag[1])*.5));draw()}};
 canvas.onpointercancel=()=>drag=null;
 canvas.onpointerup=e=>{
  if(!drag)return;
  const tap=Math.hypot(e.clientX-drag[0],e.clientY-drag[1])<6;drag=null;
  if(!tap)return;
  const b=canvas.getBoundingClientRect();
  let index=-1,best=16;
  routes.forEach((r,i)=>{
   const [x,y,z]=project(r.end),d=Math.hypot(x-(e.clientX-b.left)*360/b.width,y-(e.clientY-b.top)*290/b.height);
   if(z>0&&d<best){best=d;index=i}
  });
  if(index>=0)chooseRoute(index)
 };
 const play=()=>{
  cancelAnimationFrame(frame);center();const begin=performance.now();
  function animate(now){
   if(!canvas.isConnected||document.hidden){frame=0;return;}
   t=Math.min(1,(now-begin)/2600);frame=t<1?requestAnimationFrame(animate):0;draw()
  }
  frame=requestAnimationFrame(animate)
 };
 const replay=btn('回放本年足迹',()=>{
  const visits=stats.rows.filter(x=>x.target>0&&x.target<=7200000&&x.bank>=x.target&&routes.some(r=>r.name===x.arrival))
   .sort((a,b)=>a.time.localeCompare(b.time));
  if(!visits.length)return flash('完成一次航班后再来回放');
  cancelAnimationFrame(frame);
  let i=0,startTime=0;
  const step=now=>{
   if(!canvas.isConnected||document.hidden){frame=0;return}
   if(!startTime){
    startTime=now;menu.controlEl.value=visits[i].arrival;center();
    label.textContent=(i+1)+' / '+visits.length+' · '+visits[i].time.slice(0,10)+' · 上海 → '+visits[i].arrival
   }
   t=Math.min(1,(now-startTime)/1800);draw();
   if(t===1){i++;startTime=0}
   frame=i<visits.length?requestAnimationFrame(step):0
  };
  frame=requestAnimationFrame(step)
 });
 const section=card(title('环球航线'),menu,canvas,label,row(btn('播放航程',play),btn('居中',center),btn('下一站',()=>{
  const i=routes.findIndex((_,k)=>!ports.has(routes[(menu.controlEl.selectedIndex+k+1)%routes.length].name));
  chooseRoute((menu.controlEl.selectedIndex+1+Math.max(0,i))%routes.length)
 })),row(replay,btn('停止播放',()=>chooseRoute(menu.controlEl.selectedIndex))),journal,info('点选城市 · 拖动旋转 · 仅作示意，未完成的航线不计入里程'));
 const awards=travelAwards(stats);
 const badges=el('div','','badges39');
 for(const [name,n,total] of awards){
  const tile=el('div','',n>=total?'earned':'');
  const bar=el('progress');bar.max=total;bar.value=Math.min(total,n);
  bar.setAttribute('aria-label',name+' '+Math.min(total,n)+' / '+total);
  tile.append(el('strong',(n>=total?'✓  ':'')+name),bar,info(Math.min(total,n)+' / '+total));badges.append(tile)
 }
 section.append(title('年度旅行成就 · '+awards.filter(([,n,t])=>n>=t).length+' / '+awards.length),badges,
  info('仅统计本年完成目标的航班。城市与洲按内置航点去重，七日足迹为不同日期。'));
 center();return section
}
function annualReport(){
 const log=JSON.parse(Campus.focusLog?.()||'[]'),panel=el('section'),year=today().slice(0,4);
 const years=[...new Set([year,...log.map(r=>r.time.slice(0,4)),...Object.keys(book.practice).map(d=>d.slice(0,4)),...(book.contributions||[]).map(x=>x.date.slice(0,4))])].sort().reverse();
 const filter=select('报告年度',years,year);
 function update(){
  const y=val(filter),s=flightStats(log,y),active=Object.keys(book.practice).filter(k=>k.startsWith(y+'-')&&book.practice[k]>0).length;
  const peak=Math.max(1,...s.minutes),bars=el('div','','months');
  s.minutes.forEach((v,i)=>{
   const b=el('progress');b.max=peak;b.value=v;b.setAttribute('aria-label',(i+1)+' 月 '+Math.floor(v)+' 分钟');
   bars.append(add(el('div'),b,info(String(i+1))))
  });
  const ports=[...s.ports].map(x=>x+' '+(airports.find(p=>p[0]===x)?.[1]||'')).join(' · ');
  const contributions=card(title('我的项目贡献'),info('只记录本人完成的部分，注明证据和团队分工。'),btn('记录贡献',()=>contributionForm(),'soft'));
  for(const x of (book.contributions||[]).filter(x=>x.date.startsWith(y+'-')).slice().reverse()){
   contributions.append(title(x.project),info(x.date),p(x.work),p('依据 · '+x.proof),p('团队分工 · '+x.team),btn('编辑记录',()=>contributionForm(x)))
  }
  const passport=add(el('section','','passport'),info('WIN  /  '+y+'   飞行护照'),el('h1',s.miles.toLocaleString()+' 里程'),airportMap(s.ports),p(ports||'完成整段计时并保存成果后，点亮目的地。'),info('每满 1 分钟积 12 虚拟里程 · 航线为示意'));
  const months=card(title('全年专注 '+s.total+' 分钟'),info(s.rows.length+' 次成果 · '+active+' 个复习日'),bars);
  for(const [k,v] of [...s.groups].sort((a,b)=>b[1]-a[1]))months.append(p(k+'   '+Math.floor(v/60000)+' 分钟'));
  const stamps=card(title('航班纪念册'),info('完成目标时长后获得纪念票 · 里程为虚拟值'));
  const tickets=s.rows.filter(r=>r.target>0&&r.bank>=r.target).reverse();
  const shelf=el('div','','ticketShelf');
  for(const [i,r] of tickets.entries()){
   const ticket=btn('SHA   →   '+(r.arrival||'目的地')+'\n'+r.time.slice(0,10)+'   ·   '+Math.floor(r.target/60000)+' min',()=>{
    const text=['WINNER   /   FLIGHT  '+y+' · '+(tickets.length-i),'上海  →  '+(r.arrival||'目的地'),r.time,Math.floor(r.target/60000)+' 分钟 · 已抵达'].join('\n');
    confirmAction(text+'\n保存纯文本纪念票？',()=>Win.report(text))
   },'boarding');
   shelf.append(ticket)
  }
  stamps.append(tickets.length?shelf:p('完成第一趟航班，点亮你的第一站。'));
  panel.replaceChildren(passport,routeGlobe(s.ports,s),months,stamps,contributions)
 }
 main.append(filter,panel);filter.controlEl.onchange=update;update()
}
function contributionForm(x){
 view('项目贡献',true);
 const name=field('项目名称',x?.project||''),date=field('完成日期',x?.date||today(),'date'),work=field('本人交付',x?.work||'','area',600),proof=field('证明材料或位置',x?.proof||'','text',240),team=field('其他成员承担的工作',x?.team||'','text',240);
 main.append(card(name,date,work,proof,team,btn('保存贡献',()=>{
  if(!valid(val(date))||![name,work,proof,team].every(f=>val(f)))return flash('请补齐交付、依据和分工');
  const item={id:x?.id||key(),project:val(name),date:val(date),work:val(work),proof:val(proof),team:val(team)};
  commit(b=>b.contributions=[...(b.contributions||[]).filter(r=>r.id!==item.id),item],growth)
 },'primary'),btn('取消',growth)));
 if(x)main.append(btn('删除本条贡献',()=>confirmAction('删除本条贡献？',()=>commit(b=>b.contributions=b.contributions.filter(r=>r.id!==x.id),growth)),'danger'))
}

function credential(x){
 view(x?'编辑作品':'添加作品',true);
 const type=select('作品类型',['证书','竞赛','作品'],x?.type||'作品'),
 name=field('名称',x?.name),date=field('获得日期',x?.date||today(),'date'),
 detail=field('本人贡献或获奖说明',x?.detail,'area',400);
 main.append(card(type,name,date,detail,btn('保存作品',()=>{
  if(!val(name)||!valid(val(date))||!val(detail))return flash('请检查名称、日期和说明');
  const item={id:x?.id||key(),name:val(name),type:val(type),detail:val(detail),date:val(date)};
  commit(b=>b.credentials=[...(b.credentials||[]).filter(v=>v.id!==item.id),item],portfolio)
 },'primary')),btn('取消',()=>portfolio()));
 if(x)main.append(btn('删除作品',()=>confirmAction('删除这条作品？',()=>commit(b=>b.credentials=b.credentials.filter(v=>v.id!==x.id),portfolio)),'danger'))
}
function portfolio(){
 view('数字作品集');
 const choices=[],preview=el('pre','','folioText'),log=JSON.parse(Campus.focusLog?.()||'[]');
 const entries=[
  ...(book.credentials||[]).map(x=>[x.date,x.type,x.name,x.detail,()=>credential(x)]),
  ...(book.contributions||[]).map(x=>[x.date,'项目',x.project,x.work,()=>contributionForm(x)]),
  ...log.filter(x=>!x.rest&&x.result).map(x=>[x.time.slice(0,10),'专注',x.title,x.result])
 ].sort((x,y)=>y[0].localeCompare(x[0]));
 const total=info('已选 0 项'),filters=el('div','','folioFilters'),grid=el('div','','folioGrid');
 const selected=()=>choices.filter(x=>x[0].checked);
 const refresh=()=>{
  preview.textContent=selected().map(x=>x[1]).join('\n\n');
  total.textContent='已选 '+selected().length+' 项 · 含其他分类'
 };
 const counts=new Map();
 for(const [,type] of entries)counts.set(type,(counts.get(type)||0)+1);
 for(const [type,n] of [['全部',entries.length],...counts]){
  const button=btn(type+' '+n,()=>{
   for(const other of filters.children)other.setAttribute('aria-pressed',String(other===button));
   for(const tile of grid.children)tile.hidden=type!=='全部'&&tile.dataset.type!==type
  });
  button.setAttribute('aria-pressed',String(type==='全部'));filters.append(button)
 }
 const theme=select('作品集风格',['海湾 · 经典','纸墨 · 年鉴','星夜 · 展厅'],'海湾 · 经典');
 const cover=add(el('section','','hero folio'),info('PORTFOLIO   /   '+entries.length+' 项'),el('h1','我的作品与贡献'),p('仅选中内容会进入预览。请检查姓名、单位及团队授权。'));
 theme.controlEl.onchange=()=>{
  const mode='look'+theme.controlEl.selectedIndex;
  cover.className='hero folio '+mode;grid.className='folioGrid '+mode
 };
 const personalize=el('details','','recipe37'),heading=field('封面标题','我的作品集','text',60),
 author=field('署名（可选）','','text',48),intro=field('封面寄语','','area',220);
 personalize.append(el('summary','个性化封面'),heading,author,intro,info('仅本次预览和导出使用，不会自动读取账号信息。'));
 const meta=()=>[val(heading)||'我的作品集',val(author),val(intro)];
 const updateCover=()=>{
  cover.querySelector('h1').textContent=meta()[0];
  cover.querySelector('p').textContent=meta().slice(1).filter(Boolean).join(' · ')||'请检查姓名、单位及分享授权。'
 };
 personalize.oninput=updateCover;
 const exportPage=()=>{
  const rows=()=>JSON.stringify(selected().map(v=>v[2]));
  const coverData=meta(),chosen=rows(),look=theme.controlEl.selectedIndex;
  if(!selected().length)return flash('先勾选作品');
  const sheet=card(title(coverData[0]),info(coverData[1]),p(coverData[2]),title('精选作品 · 未加密'),...selected().map(v=>card(info(v[2][0]),title(v[2][1]),p(v[2][2]))),
   row(btn('返回选择',()=>sheet.remove()),btn('保存离线网页',()=>{
    if(JSON.stringify(meta())!==JSON.stringify(coverData)||look!==theme.controlEl.selectedIndex||chosen!==rows()){sheet.remove();return flash('选择已更改，请重新预览')}
    if(Win.coverPortfolio)Win.coverPortfolio(chosen,look,...coverData);else if(Win.styledPortfolio)Win.styledPortfolio(chosen,look);else Win.portfolio(chosen);sheet.remove()
   },'primary')));
  sheet.classList.add('folioPreview','look'+look);sheet.prepend(info(val(theme)));main.prepend(sheet);window.scrollTo(0,0)
 };
 main.append(cover,btn('我的数字名片',()=>identityCard(),'soft'),theme,personalize,
 row(btn('添加作品',()=>credential(),'primary'),btn('返回档案',growth)),filters,row(total,btn('预览网页版',exportPage)),grid);
 for(const [date,type,name,detail,edit] of entries){
  const box=el('input');box.type='checkbox';box.onchange=refresh;
  choices.push([box,date+' · '+type+' / '+name+'\n'+detail,[date+' · '+type,name,detail]]);
  const tile=card(add(el('label','','folioPick'),box,el('span',date+' · '+type)),title(name),p(detail));
  if(edit)tile.append(btn('编辑',edit));
  tile.dataset.type=type;grid.append(tile)
 }
 main.append(card(title('导出预览'),preview,btn('保存作品集文本',()=>{
   const chosen=preview.textContent;
   if(!chosen)return flash('先勾选作品');
   confirmAction('将所选内容另存为未加密的纯文本？',()=>{
    if(chosen!==preview.textContent)return flash('所选内容已变化，请重新确认');
    Win.report('我的作品集\n\n'+chosen)
   })
  },'primary')))
}

function identityCard(){
 view('个人数字名片',true);
 const current=book.identity||{};
 const name=field('展示名称',current.name||'','text',48),role=field('身份或方向',current.role||'','text',48),
 intro=field('个人介绍',current.intro||'','area',180),skills=field('技能与兴趣',current.skills||'','text',120),
 contact=field('联系方式（可选）',current.contact||'','text',100);
 const styles=['海湾','纸墨','星夜'],theme=select('名片风格',styles,styles[current.theme||0]);
 const reveal=el('input');reveal.type='checkbox';
 const hero=el('section'),avatar=el('span','','monogram39');
 const data=()=>({name:val(name),role:val(role),intro:val(intro),skills:val(skills),contact:val(contact),theme:theme.controlEl.selectedIndex});
 const render=()=>{
  const v=data();
  hero.className='hero folio look'+v.theme;
  avatar.textContent=Array.from(v.name)[0]||'W';
  hero.replaceChildren(avatar,info('PROFILE   /   '+styles[v.theme]),el('h1',v.name||'你的名字'),p(v.role),p(v.intro),info(v.skills));
  if(reveal.checked&&v.contact)hero.append(p(v.contact))
 };
 const editor=card(name,role,intro,skills,contact,theme,add(el('label','','folioPick'),reveal,el('span','本次导出包含联系方式')));
 editor.oninput=editor.onchange=render;render();
 const page=()=>{
  const v=data(),rows=[];
  if(v.skills)rows.push(['SKILLS','技能与兴趣',v.skills]);
  if(reveal.checked&&v.contact)rows.push(['CONTACT','联系方式',v.contact]);
  return [JSON.stringify(rows),v.theme,v.name,v.role,v.intro]
 };
 main.append(hero,info('仅使用手填字段。保存后纳入个人备份，导出网页未加密。联系方式默认不导出。'),editor,
  row(btn('保存到本机',()=>val(name)?commit(b=>b.identity=data(),()=>flash('名片已保存')):flash('请填写展示名称')),
   btn('导出名片网页',()=>{
    if(!val(name))return flash('请填写展示名称');
    const chosen=page();
    confirmAction('确认导出当前名片？'+(reveal.checked&&val(contact)?'将公开联系方式。':'不含联系方式。'),()=>{
     if(JSON.stringify(page())!==JSON.stringify(chosen))return flash('内容已变化，请重新确认');
     Win.identityPage(...chosen)
    })
   },'primary')),btn('返回作品集',portfolio));
 main.append(btn('删除本机名片',()=>confirmAction('删除本机名片？已有备份和网页仍需另行管理。',()=>commit(b=>delete b.identity,portfolio)),'danger'))
}
