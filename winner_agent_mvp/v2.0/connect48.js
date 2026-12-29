/* Small shared dashboard for network deployments. Never persist feed bodies or message text. */
(()=>{
"use strict";
const by=id=>document.getElementById(id), main=by("mainApp");
if(!main||!by("page-dashboard")||!main.querySelector(".nav"))return;
const root=location.pathname==="/"&&location.protocol==="https:"&&!["localhost","127.0.0.1"].includes(location.hostname);
const mk=(tag,cls,text)=>{const e=document.createElement(tag);e.className=cls;if(text)e.textContent=text;return e};
const token=()=>localStorage.getItem("token")||"";
const nav=main.querySelector(".nav"), dash=by("page-dashboard");
const all=()=>Array.from(nav.querySelectorAll(".nav-item")).filter(el=>el.style.display!=="none"&&!el.hidden&&getComputedStyle(el).display!=="none");
const key=el=>(el.getAttribute("onclick")||"").match(/switchPage\(['"]([^'"]+)/)?.[1]||"";
function go(id){const dest=all().find(x=>key(x)===id);if(dest){dest.click();window.scrollTo(0,0)}}
const art='<svg viewBox="0 0 470 260" aria-hidden="true" fill="none"><circle cx="295" cy="166" r="146" stroke="#b7e8da" opacity=".24"/><circle cx="295" cy="166" r="112" stroke="#b7e8da" opacity=".24"/><circle cx="295" cy="166" r="79" fill="#f6d599"/><path d="M0 237L103 176L149 191L238 139L285 181L345 153L470 215V260H0Z" fill="#579897"/><path d="M0 250L120 199L224 227L329 168L470 230V260H0" fill="#317379"/><path d="M0 260L139 223L189 241L316 216L470 163V260" fill="#114955"/><path d="M24 168Q125 49 184 108T302 73" stroke="#edfff8" stroke-width="2" stroke-dasharray="5 8"/><path fill="#fff" d="M266 64L373 29L327 107L311 77Z"/><path fill="#b2ddd5" d="M311 77L373 29L299 86L294 105Z"/><path fill="#60aaa7" d="M294 105L311 77L316 86Z"/></svg>';
const login=by("loginPage");
if(login){
 const left=mk("section","w48-art");
 left.innerHTML='<small>WINNER &nbsp; / &nbsp; WORKSPACE</small><strong>一起，把想法<br>变成作品。</strong><span>项目、任务与团队消息，随时接续。</span>'+art;
 login.prepend(left);
 const sub=login.querySelector(".login-box .subtitle");if(sub)sub.textContent="登录团队工作区";
}
const home=mk("section","w48-hero");
home.innerHTML='<div><small id="w48-date"></small><h2>今天，从这里开始</h2><div class="w48-actions"></div></div>'+art;
dash.prepend(home);
by("w48-date").textContent=new Intl.DateTimeFormat("zh-CN",{month:"long",day:"numeric",weekday:"long"}).format(new Date());
const brand=main.querySelector(".header h1");
if(brand)brand.textContent="Winner · 团队工作台";
const detail=main.querySelector(".header .subtitle");
if(detail)detail.textContent="云端协作  /  0.50";
const bar=mk("div","w48-bar"), apps=mk("button","","全部应用"), connect=mk("button","","设备互联"), status=mk("span","w48-muted","等待核对");
status.setAttribute("role","status");
bar.append(apps,connect,status);dash.parentElement.prepend(bar);
const dlg=mk("dialog","w48-dlg");
dlg.innerHTML='<div class="w48-head"><b>全部应用</b><button aria-label="关闭">关闭</button></div><section class="w48-search"><input placeholder="搜索应用或页面" aria-label="搜索应用"><div class="w48-grid"></div></section><section class="w48-room" hidden><div class="w48-flex"><button id="w48-push">打开浏览器提醒</button><button id="w48-refresh">核对资料</button></div><p id="w48-tip" role="status"></p><div id="w48-stats"></div><h3>我的设备 · 留言与回执</h3><div id="w48-feed" aria-live="polite"></div><form id="w48-compose"><textarea aria-label="给自己的设备留言" maxlength="1000" required placeholder="给自己的手机或电脑留个消息…"></textarea><button>发送</button></form><small>同一账号可见。通知只提示有更新。共享电脑请勿开启提醒。</small></section>';
document.body.append(dlg);
const search=dlg.querySelector("input"), room=dlg.querySelector(".w48-room"), list=dlg.querySelector(".w48-grid"), feed=by("w48-feed"), input=dlg.querySelector("textarea"),tip=by("w48-tip"), push=by("w48-push");
dlg.querySelector(".w48-head button").onclick=()=>dlg.close();
function renderApps(){
 list.replaceChildren();
 for(const el of all()){
   const name=el.textContent.trim();
   if(!name.includes(search.value.trim()))continue;
   const b=mk("button","",name);b.onclick=()=>{dlg.close();el.click();window.scrollTo(0,0)};
   list.append(b);
 }
 if(!list.childElementCount)list.textContent="没有匹配的应用";
}
function open(isRoom){
 if(!active||active!==token())return;
 room.hidden=!isRoom;search.parentElement.hidden=isRoom;
 dlg.querySelector("b").textContent=isRoom?"设备互联":"全部应用";
 if(!dlg.open)dlg.showModal();
 if(isRoom){refresh();if(root)inspectPush();else push.hidden=true}
 else{search.value="";renderApps();search.focus()}
}
apps.onclick=()=>open(false);connect.onclick=()=>open(true);search.oninput=renderApps;
document.addEventListener("keydown",e=>{
 if((e.metaKey||e.ctrlKey)&&e.key.toLowerCase()==="k"&&active){e.preventDefault();open(false)}
});
let active="",serial=0,last=-1,hashes={},stats={},controller,requestId="",attemptText="";
async function post(path,body,session=active){
 if(!session||session!==token())throw Error();
 const seq=serial,abort=new AbortController(),timer=setTimeout(()=>abort.abort(),24000);
 if(body.op==="watch")controller=abort;
 try{
  const r=await fetch(path,{method:"POST",cache:"no-store",redirect:"error",headers:{"Content-Type":"application/json",Authorization:"Bearer "+session},body:JSON.stringify(body),signal:abort.signal});
  if(!r.ok)throw Error();
  const data=await r.json();
  if(seq!==serial||active!==token()||session!==active)throw Error();
  return data;
 }finally{clearTimeout(timer)}
}
const relay=data=>post("/winner-sync/v3/queue",data);
const names={tasks:"待办",projects:"项目",competitions:"比赛",notifications:"公告",members:"成员",mentors:"导师",decisions:"决策","knowledge/assets":"知识","mall/products":"商品",tickets:"工单",attachments:"附件",cooperations:"合作"};
let updating=false;
async function refresh(){
 if(updating)return;updating=true;const seq=serial;
 try{
  const r=await post("/winner-sync/v2/feed",hashes);
  for(const [k,v] of Object.entries(r.changed))stats[k]=v.length;
  hashes=r.hashes;document.dispatchEvent(new Event("winner-feed49"));
  const out=by("w48-stats");out.replaceChildren();
  for(const [k,label] of Object.entries(names))if(k in hashes){
    const b=mk("button","",label+"  "+stats[k]);
    const page=({notifications:"notifications","knowledge/assets":"knowledge",tasks:"tasks"})[k]||k;
    if(all().some(x=>key(x)===page))b.onclick=()=>{dlg.close();go(page)};
    else b.disabled=true;
    out.append(b);
  }
  tip.textContent="已核对 "+Object.keys(hashes).length+" 个模块 · "+new Date().toLocaleTimeString("zh-CN")+(r.unavailable?.length?" · 部分资料暂不可用":"");
 }catch{if(seq===serial)tip.textContent="暂时无法核对，请检查网络和登录状态。"}finally{if(seq===serial)updating=false}
}
by("w48-refresh").onclick=refresh;
function display(ev){
 if(ev[0]<=last)return;
 last=ev[0];
 const item=mk("article","");
 item.append(mk("time","",new Date(ev[2]*1000).toLocaleString("zh-CN")),mk("p","",ev[1]));
 if(ev[1].includes("办理草案】")){
  const b=mk("button","","接续编辑");b.onclick=()=>{if(!input.value||confirm("替换当前未发送内容？")){input.value=ev[1];input.focus()}};item.append(b);
 }
 feed.prepend(item);while(feed.childElementCount>60)feed.lastElementChild.remove();
}
let cycle=0,pendingTimer;
function reconnect(){
 if(!active||!root)return;
 clearTimeout(pendingTimer);cycle++;controller?.abort();
 status.textContent=!navigator.onLine?"离线 · 等待联网":document.hidden?"已暂停":"正在重连…";
 if(navigator.onLine&&!document.hidden){
   poll(serial,cycle);
   if(dlg.open&&!room.hidden)refresh();
 }
}
async function poll(seq,round=cycle){
 let delay=750;
 if(seq!==serial||round!==cycle||!active)return;
 if(!document.hidden&&navigator.onLine){
  try{
   const cursor=last;
   const r=await relay({op:"watch",after:last,wait:last>=0});
   if(round!==cycle||seq!==serial)return;
   for(const ev of r.events)display(ev);
   if(last<0)last=0;
   status.textContent="收件箱 · "+new Date().toLocaleTimeString("zh-CN",{hour:"2-digit",minute:"2-digit"});
   if(last>cursor&&cursor>=0){
    connect.textContent=dlg.open&&!room.hidden?"设备互联":"设备互联 · 新消息";
    if(dlg.open&&!room.hidden)refresh();
   }
  }catch{if(seq===serial&&round===cycle){status.textContent="收件暂未确认 · 重试中";delay=12000}}
 }else{status.textContent=navigator.onLine?"已暂停":"离线 · 等待联网";return}
 if(seq===serial&&round===cycle)pendingTimer=setTimeout(()=>poll(seq,round),delay);
}
by("w48-compose").onsubmit=async e=>{
 e.preventDefault();
 const session=serial,text=input.value.trim();if(!text)return;
 const b=e.target.querySelector("button");b.disabled=true;
 if(!requestId||attemptText!==text){attemptText=text;requestId=Array.from(crypto.getRandomValues(new Uint8Array(16)),n=>n.toString(16).padStart(2,"0")).join("")}
 try{
   const r=await relay({op:"note",id:requestId,text});
   if(session!==serial)return;
   if(r.status!=="done")throw Error();
   if(input.value.trim()===text)input.value="";
   requestId="";tip.textContent="服务器已收件 · 其他设备接收时间待确认";
 }catch{if(session===serial)tip.textContent="未确认送达，保留原文，可重试。"}finally{if(session===serial)b.disabled=false}
};
let subscription=null;
async function registration(){
 const reg=await navigator.serviceWorker.register("/web/notify48.js",{scope:"/web/notify48-scope/"});
 const w=reg.installing||reg.waiting;
 if(!reg.active&&w)await new Promise((resolve,reject)=>{
   const id=setTimeout(reject,8000);
   const ready=()=>{if(w.state==="activated"){clearTimeout(id);resolve()}};
   w.addEventListener("statechange",ready);ready();
 });
 return reg;
}
async function inspectPush(){
 connect.textContent="设备互联";
 if(!root||!("PushManager" in window)||!("serviceWorker" in navigator)){
   push.disabled=true;push.textContent="此浏览器不支持提醒";return;
 }
 try{
  const reg=await navigator.serviceWorker.getRegistration("/web/notify48-scope/");
  subscription=reg?await reg.pushManager.getSubscription():null;
  push.textContent=subscription?"管理浏览器提醒":"开启浏览器提醒";
 }catch{push.textContent="请用系统浏览器打开"}
}
push.onclick=async()=>{
 push.disabled=true;
 try{
  if(subscription&&confirm("点确定续订 7 天并接收一条测试提醒，点取消可进入关闭确认。")){
    await relay({op:"subscribe",endpoint:subscription.endpoint});
    tip.textContent="已续订 7 天，请确认是否收到测试提醒。";
  }else if(subscription){
    if(!confirm("要关闭此浏览器的提醒吗？"))return;
    await relay({op:"unsubscribe",endpoint:subscription.endpoint});
    await subscription.unsubscribe();subscription=null;tip.textContent="此浏览器提醒已关闭";
  }else{
    if(await Notification.requestPermission()!=="granted")throw Error();
    const key=(await relay({op:"pushKey"})).key.replace(/-/g,"+").replace(/_/g,"/");
    const reg=await registration();
    const sub=await reg.pushManager.subscribe({userVisibleOnly:true,applicationServerKey:Uint8Array.from(atob(key),x=>x.charCodeAt(0))});
    try{await relay({op:"subscribe",endpoint:sub.endpoint})}catch(err){await sub.unsubscribe();throw err}
    tip.textContent="已登记 7 天。请确认是否收到测试提醒。";
  }
 }catch{tip.textContent="未能完成设置，请检查通知权限或更换支持推送的浏览器。"}
 finally{push.disabled=false;inspectPush()}
};
function tick(){
 const t=main.style.display==="none"?"":token();
 if(t===active)return;
 if(active&&t&&t!==active){location.reload();return;}
 serial++;cycle++;clearTimeout(pendingTimer);by("w48-compose").querySelector("button").disabled=false;controller?.abort();dlg.close();feed.replaceChildren();by("w48-stats").replaceChildren();input.value="";tip.textContent="";
 requestId=attemptText="";updating=false;hashes={};stats={};last=-1;
 if(active&&subscription){
  subscription.unsubscribe().catch(()=>{});subscription=null;
 }
 active=t;
 if(!active)return;
 const shortcuts=home.querySelector(".w48-actions");shortcuts.replaceChildren();
 for(const [id,title] of [["tasks","查待办"],["projects","看项目"],["competitions","找比赛"]]){
  if(all().some(el=>key(el)===id)){const b=mk("button","",title);b.onclick=()=>go(id);shortcuts.append(b)}
 }
 if(root){status.textContent="正在核对…";poll(serial);inspectPush();if(location.hash==="#connect48")open(true)}
 else{connect.hidden=true;status.textContent="本机工作区"}
}
document.addEventListener("visibilitychange",()=>{tick();reconnect()});
window.addEventListener("online",reconnect);
window.addEventListener("offline",reconnect);
window.addEventListener("storage",tick);
new MutationObserver(tick).observe(main,{attributes:true,attributeFilter:["style"]});
setInterval(tick,1600);tick();
})();