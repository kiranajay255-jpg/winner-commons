/* Workspace shortcuts, curated resources and account-scoped device activity. */
(()=>{
"use strict";
const catalog=[["竞赛","中国国际大学生创新大赛","https://cy.ncss.cn/","查看创新大赛通知、项目入口与参赛流程"],["竞赛","全国大学生电子设计竞赛","https://www.nuedc-training.com.cn/","查阅电子设计竞赛训练资料与赛题"],["竞赛","中国大学生数学建模竞赛","https://www.mcm.edu.cn/","练习历届赛题，了解论文与参赛要求"],["课程","国家高等教育智慧教育平台","https://higher.smartedu.cn/","按学科找课程和教学材料"],["课程","中国大学MOOC","https://www.icourse163.org/","选修高校课程，安排每周学习"],["课程","麻省理工开放课程","https://ocw.mit.edu/","阅读英文讲义，使用习题自测"],["创业","创业课程","https://www.startupschool.org/","从用户访谈开始验证创业想法"],["创业","创业案例库","https://www.ycombinator.com/library","查找早期产品与团队经营经验"],["数据","国家统计局数据","https://data.stats.gov.cn/","查询行业、人口与区域统计指标"],["开发","GitHub Skills","https://skills.github.com/","通过练习掌握分支和协作评审"],["开发","PyTorch 教程","https://pytorch.org/tutorials/","跟着示例搭建和训练模型"],["科研","Zotero 入门","https://www.zotero.org/support/quick_start_guide","整理文献条目，生成参考文献"],["科研","arXiv","https://arxiv.org/","查找预印本，引用前核对发表版本"],["数据","Kaggle Learn","https://www.kaggle.com/learn","练习 Python、数据处理与机器学习"],["设计","Datawrapper Academy","https://academy.datawrapper.de/","学习图表选择与可视化表达"],["设计","Figma 学习","https://help.figma.com/","学习原型和团队设计协作"],["创业","国家知识产权局","https://www.cnipa.gov.cn/","查询专利、商标与知识产权办事入口"],["创业","中国政府网政策库","https://www.gov.cn/zhengce/","核对创业政策原文和发布日期"]];
const $=s=>document.querySelector(s);
const make=(tag,cls="",text="")=>{const node=document.createElement(tag);node.className=cls;node.textContent=text;return node};
const button=(name,fn)=>{const b=make("button","w49-button",name);b.type="button";b.onclick=fn;return b};
const page=$("#page-learning"),desk=$("#page-dashboard"),main=$("#mainApp");
if(!page||!desk||!main)return;
const nav=id=>Array.from(main.querySelectorAll(".nav-item")).find(n=>(n.getAttribute("onclick")||"").includes("'"+id+"'"));
const go=id=>nav(id)?.click();
const panel=make("section","w49-library");
const intro=make("div","w49-intro");
const copy=make("div");
copy.append(make("small","","LEARN  /  01"),make("h2","","学习资源导航"),make("p","","从一场比赛、一门课程或一个想法开始。"));
intro.append(copy,button("＋ 新增学习资源",()=>page.querySelector("[data-library-create]")?.click()));
const input=make("input");input.type="search";input.placeholder="搜索竞赛、课程、文献与工具";input.setAttribute("aria-label","搜索精选资源");
const tags=make("div","w49-tags"),grid=make("div","w49-tiles"),counter=make("p");
let category="全部",expanded=false;
function draw(){
 const items=catalog.filter(r=>(category==="全部"||r[0]===category)&&r.join(" ").toLowerCase().includes(input.value.trim().toLowerCase()));
 grid.replaceChildren();counter.textContent=items.length+" 个精选入口 · 外部站点可能要求登录或提供英文内容";
 for(const [tag,title,url,description] of items.slice(0,expanded||category!=="全部"||input.value?items.length:6)){
  const a=make("a","w49-tile");a.href=url;a.target=window.winnerStart49!==undefined?"_self":"_blank";a.rel="noopener noreferrer";a.referrerPolicy="no-referrer";
  a.append(make("small","",tag+"  /  "+new URL(url).hostname),make("b","",title+"  ↗"),make("span","",description));grid.append(a);
 }
 more.hidden=category!=="全部"||!!input.value||items.length<=6;more.textContent=expanded?"收起精选":"查看全部 "+items.length+" 个入口";
 for(const b of tags.children)b.setAttribute("aria-pressed",String(b.textContent===category));
}
const more=button("展开",()=>{expanded=!expanded;draw()});
for(const t of new Set(["全部",...catalog.map(r=>r[0])]))tags.append(button(t,()=>{category=t;draw()}));
input.oninput=draw;panel.append(intro,input,tags,counter,grid,more);page.prepend(panel);draw();
const tools=make("section","w49-tools");
const paths=[
 "M3 5h6l3 2 3-2h6v14h-6l-3 2-3-2H3ZM12 7v14",
 "M4 4h16v12H9l-5 4ZM8 9h8M8 12h5",
 "M3 17v-2c0-5 10-5 10 0v2M8 10a3 3 0 1 0 0-6 3 3 0 1 0 0 6M15 6c4 0 4 5 0 5M16 13q5 0 5 5",
 "M3 5h15v5M9 17H3V5M6 20h4M13 10h8v11h-8ZM17 18h.1",
 "M3 7h18v13H3ZM8 7V4h8v3M3 12h18M12 11v3"
];
function shortcut(index,title,hint,fn){
 const b=button("",fn);
 const icon=make("span");
 icon.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round"><path d="'+paths[index]+'"/></svg>';
 const col=make("span");col.append(make("b","",title),make("small","",hint));b.append(icon,col);tools.append(b);return b;
}
function chat(id){go("community");window.WinnerCommunity?.choose(id)}
shortcut(0,"学习资源","精选与投稿",()=>go("learning"));
shortcut(1,"社团论坛","话题与回复",()=>chat("forum"));
shortcut(2,"群聊","全员与小组",()=>chat("general"));
const peers=shortcut(3,"我的设备","最近状态",()=>{$(".w48-bar button:nth-child(2)")?.click();presence(false)});
window.winnerShortcut49=(title,hint,fn)=>shortcut(4,title,hint,fn);
const hero=$(".w48-hero");if(hero)hero.after(tools);else desk.prepend(tools);
const area=$(".w48-room");
const deviceBox=make("section","w49-devices"),summary=make("div","w49-flex"),rows=make("div"),report=make("input");
report.type="checkbox";const privacy=make("label");privacy.append(report," 向本人其他设备显示状态");
const refresh=button("刷新",()=>presence(false));summary.append(make("b","","我的设备"),refresh);
deviceBox.append(summary,privacy,rows,make("small","","近 7 天的工作区活动，长时间未上报不代表关机。"));
area?.prepend(deviceBox);
const online=location.protocol==="https:"&&location.hostname!=="localhost"&&location.hostname!=="127.0.0.1";
const native=window.winnerStart49!==undefined;
if(!online){peers.hidden=true;deviceBox.hidden=true}
const auth=()=>main.style.display!=="none"?localStorage.getItem("token")||"":"";
let session="",device="",pref="",serial=0,profile="";
const modes={live:"实时互联",active:"使用中",background:"后台",sync:"最近同步",away:"已离开前台"};
async function presence(synced=false,op="presence"){
 if(!online||!device||!session||auth()!==session)return;
 if((!report.checked||native)&&op==="presence")op="devices";
 const stamp=++serial;
 try{
  const data={op,device,platform:/iPhone|iPad/.test(navigator.userAgent)?"iOS Web":/Android/.test(navigator.userAgent)?"Mobile Web":"Web",mode:document.hidden?"away":"active",network:"online",pending:-1,synced};
  const res=await fetch("/winner-sync/v3/queue",{method:"POST",headers:{"Content-Type":"application/json","Authorization":"Bearer "+session},body:JSON.stringify(data),redirect:"error",cache:"no-store",keepalive:true});
  if(!res.ok)throw Error();
  const v=await res.json();if(stamp!==serial||auth()!==session)return;
  rows.replaceChildren();let recent=0;
  for(const r of v.devices){
   const age=Math.max(0,v.now-r.seen),when=age<100?"刚刚":age<3600?Math.floor(age/60)+" 分钟前":new Date(r.seen*1000).toLocaleString("zh-CN");
   if(age<100&&r.mode!=="away")recent++;
   const node=make("article"),sync=r.synced?new Date(r.synced*1000).toLocaleString("zh-CN"):"暂无";
   node.append(make("b","",r.platform+" · "+(r.id===device?"本机":r.id.slice(0,6))),make("span","",(age<100?modes[r.mode]:"最近活动")+" · "+when),
     make("small","","同步 "+sync+(r.pending>=0?" · "+r.pending+" 待提交":"")+" · "+({wifi:"Wi-Fi",mobile:"移动数据",ethernet:"有线",online:"联网"})[r.network]));
   rows.append(node);
  }
  peers.querySelector("small").textContent=recent+" 台近期活跃";
  if(!v.devices.length)rows.textContent="尚无设备记录";
 }catch{if(stamp===serial){rows.textContent="暂时无法核对，请稍后刷新";peers.querySelector("small").textContent="等待连接"}}
}
privacy.hidden=native;
report.onchange=()=>{localStorage.setItem(pref,report.checked?"on":"off");presence(false,report.checked?"presence":"forgetDevice")};
const line=make("div","w50-status"),signal=make("span");
const check=button("检查更新",()=>update50(true));
line.append(signal,check);tools.after(line);
let last50=0,run50=0;
async function update50(force=false){
 const token=auth();
 if(!token||document.hidden||!desk.classList.contains("active"))return;
 if(!force&&Date.now()-last50<60000)return;
 last50=Date.now();
 const n=++run50,ctrl=new AbortController(),timeout=setTimeout(()=>ctrl.abort(),12000);
 signal.textContent="正在核对会话…";check.disabled=true;
 try{
  const res=await fetch("/api/community",{headers:{Authorization:"Bearer "+token},cache:"no-store",redirect:"error",signal:ctrl.signal});
  if(n!==run50||token!==auth())return;
  if(res.status===401){signal.textContent="会话已到期，请重新登录";return}
  const {data}=await res.json();
  if(n!==run50||token!==auth())return;
  let forum=0,chats=0;
  for(const r of data.rooms)if(r.id==="forum")forum+=r.unread;else chats+=r.unread;
  signal.textContent="交流 · "+(forum+chats?forum+" 条论坛动态，"+chats+" 条聊天未读":"暂无未读消息")+"   /   "+new Date().toLocaleTimeString("zh-CN",{hour:"2-digit",minute:"2-digit"});
  if(force)presence(false);
 }catch{if(n===run50&&token===auth())signal.textContent=navigator.onLine?"未能刷新交流状态，请重试":"网络已断开，联网后自动刷新"}
 finally{clearTimeout(timeout);if(n===run50)check.disabled=false}
}
window.addEventListener("online",()=>update50(true));
window.addEventListener("offline",()=>{signal.textContent="网络已断开，联网后自动刷新"});
setInterval(()=>update50(),10000);
async function account(){
 const t=auth();
 if(t!==session){last50=0;run50++;check.disabled=false;signal.textContent="";peers.querySelector("small").textContent="最近状态";serial++;rows.replaceChildren();device="";profile="";session=t}
 if(!t||!currentUser||profile===t)return;
 profile=t;update50(true);
 const dest=window.winnerStart49;
 if(["learning","community"].includes(dest))go(dest);
 if(!online)return;
 try{
  const raw=[currentUser.username,currentUser.created_at||"",location.origin].join("|");
  const bytes=await crypto.subtle.digest("SHA-256",new TextEncoder().encode(raw));
  if(t!==auth())return;
  const slot="workspace49-"+Array.from(new Uint8Array(bytes).slice(0,12),x=>x.toString(16).padStart(2,"0")).join("");
  pref=slot+"-visible";
  device=localStorage.getItem(slot)||Array.from(crypto.getRandomValues(new Uint8Array(16)),x=>x.toString(16).padStart(2,"0")).join("");
  localStorage.setItem(slot,device);report.checked=localStorage.getItem(pref)!=="off";
  presence();
 }catch{rows.textContent="浏览器无法保存设备标识"}
}
setInterval(account,1600);account();
setInterval(()=>{if(!document.hidden&&report.checked&&!native)presence()},45000);
document.addEventListener("visibilitychange",()=>{if(!native&&report.checked)presence()});
document.addEventListener("winner-feed49",()=>presence(true));
})();
