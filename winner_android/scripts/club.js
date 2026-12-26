(() => {
  const values = new Map();
  const session44 = value => window.WinnerLocal?.sessionChanged?.(value);
  try {
    const saved=JSON.parse(window.WinnerLocal?.resumeSession?.()||'null');
    if(saved?.token && saved.user){
      values.set('token',saved.token); values.set('user',JSON.stringify(saved.user));
      session44(saved.token);
    }
  } catch (_) { session44('') }
  Object.defineProperty(window, 'localStorage', {value: {
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => {values.set(key,String(value));if(key==='token')session44(String(value))},
    removeItem: key => {values.delete(key);if(key==='token')session44('')},
    clear: () => {values.clear();session44('')}
  }});
  const pending = new Map();
  let seq = 0;
  window.clubReply = (id, answer) => {
    const resolve = pending.get(id);
    if (!resolve) return;
    pending.delete(id);
    if (!answer) return resolve(new Response(JSON.stringify({success:false,message:'本机请求未完成，请重新打开核对记录。'}), {status:503}));
    const data = Uint8Array.from(atob(answer.body), c => c.charCodeAt(0));
    resolve(new Response(data, {status:answer.status, headers:{'Content-Type':answer.type || 'application/json'}}));
  };
  window.fetch = async (input, options) => {
    const request = new Request(input, options);
    const url = new URL(request.url);
    if (url.origin !== location.origin || !url.pathname.startsWith('/api/')) throw new Error('仅支持本机接口');
    if (url.pathname === '/api/attachment/upload') return new Response(JSON.stringify({success:false,message:'请在电脑平台上传附件'}), {status:403});
    const bytes = new Uint8Array(await request.arrayBuffer());
    if (bytes.length > 2097152) throw new Error('内容过大');
    let raw = '';
    for (let i=0; i<bytes.length; i+=16384) raw += String.fromCharCode(...bytes.subarray(i,i+16384));
    return new Promise(resolve => {
      const id = ++seq;
      pending.set(id, resolve);
      WinnerLocal.send(id,request.method,url.pathname+url.search,request.headers.get('authorization') || '',
                       request.headers.get('content-type') || '',btoa(raw));
    });
  };
})();

// Keep the web app's role visibility and click handlers as the source of truth.
document.addEventListener('DOMContentLoaded', () => {
  const nav = document.querySelector('.nav');
  if (!nav) return;
  const menu = document.createElement('button');
  menu.type = 'button';
  menu.className = 'club-menu';
  menu.textContent = '全部功能';
  const expand = open => {
    nav.classList.toggle('club-open',open);
    menu.textContent = open ? '收起' : '全部功能';
    menu.setAttribute('aria-expanded',String(open));
    nav.scrollLeft = 0;
  };
  menu.onclick = () => expand(!nav.classList.contains('club-open'));
  nav.prepend(menu);
  nav.addEventListener('click', event => {
    const item = event.target.closest('.nav-item');
    if (!item) return;
    expand(false);
    nav.scrollLeft = Math.max(0,item.offsetLeft - menu.offsetWidth - 12);
  });
});

document.addEventListener('DOMContentLoaded', () => {
  const main = document.getElementById('mainApp');
  const nav = main?.querySelector('.nav');
  if (!nav) return;
  const update = () => {
    const active = main.querySelector('.page.active')?.id || 'page-dashboard';
    WinnerLocal.navigation(main.style.display === 'none' ? '' : active.slice(5));
  };
  const observer = new MutationObserver(update);
  observer.observe(main,{attributes:true,attributeFilter:['style']});
  observer.observe(nav,{attributes:true,attributeFilter:['class'],subtree:true});
  window.clubNavigate = route => {
    if (main.style.display === 'none' || document.querySelector('.modal.active')) return;
    const tab = Array.from(nav.querySelectorAll('.nav-item')).find(item =>
      item.getAttribute('onclick')?.includes("'" + route + "'") && item.getClientRects().length);
    if (!tab) return;
    tab.click();
    window.scrollTo(0,0);
  };
  update();
});

// Navigation is a projection of the existing, permission-filtered links.
document.addEventListener('DOMContentLoaded',()=>{
  const main=document.getElementById('mainApp'),nav=main?.querySelector('.nav');
  if(!nav)return;
  const names=['今天','协作','资料','我的'];
  const sections=[
    ['dashboard','todos','updates','notifications','analytics','reports','decisions'],
    ['community','projects','competitions','tasks','mentors','members','v151','proposals'],
    ['learning','knowledge','ai','offline'],
    ['governance','points','records','audit','backup']
  ];
  const aliases={governance:'商城 商品 兑换 审批',community:'消息 群聊 帖子',ai:'小 Win 智能助手',
    knowledge:'知识库 资料库 小 Win 文档',todos:'我的待办 日程',competitions:'赛事 查赛事',
    dashboard:'总览 运营驾驶舱',learning:'资源中心 收藏',offline:'业务离线工作区',v151:'贡献'};
  const key=node=>node.getAttribute('onclick')?.match(/switchPage\('([^']+)'/)?.[1]||'proposals';
  const visible=()=>Array.from(nav.querySelectorAll('.nav-item')).filter(node=>
    node.style.display!=='none'&&(!node.dataset.minRole||hasRole(node.dataset.minRole)));
  const pane=document.createElement('div');
  pane.className='hub-picker';pane.hidden=true;
  main.append(pane);
  let shown=false;
  function close(){
    pane.hidden=true;pane.replaceChildren();
    main.classList.remove('hub-open');
    if(shown)WinnerLocal.navigation(main.querySelector('.page.active')?.id.slice(5)||'dashboard');
    shown=false;
  }
  const history=[];
  function open(route,remember=true){
    const current=main.querySelector('.page.active')?.id.slice(5);
    const node=visible().find(n=>key(n)===route);
    if(!node)return;
    if(document.querySelector('form[data-dirty="yes"]')&&!confirm('当前表单有未保存内容，确认离开？'))return;
    if(remember&&current&&current!==route){history.push([current,window.scrollY]);if(history.length>16)history.shift();}
    close();node.click();window.scrollTo(0,0);
  }
  function select(index,term=""){
    if(main.style.display==='none'||document.querySelector('.modal.active'))return;
    const search=index===-1;
    shown=true;
    pane.hidden=false;pane.replaceChildren();main.classList.add('hub-open');
    WinnerLocal.navigation('hub'+index);
    const header=document.createElement('div'),heading=document.createElement('h2'),back=document.createElement('button');
    heading.textContent=search?'全部功能':names[index];
    back.textContent='返回';back.onclick=close;header.append(heading,back);pane.append(header);
    const input=document.createElement('input'),list=document.createElement('article');
    if(search){input.value=term;input.type='search';input.placeholder='搜索功能、旧名称或当前页记录';input.setAttribute('aria-label','搜索管理功能');pane.append(input);}
    if(index===0)pane.append(flow.agendaButton());
    if(search||index===0)pane.append(command('工作流 · 跨模块搜索、日历与收藏',()=>flow.show(input.value)));
    pane.append(list);
    const draw=()=>{
      const normalize=s=>s.toLowerCase().replace(/\s+/g,'');
      list.replaceChildren();
      const available=visible();
      const allowed=sections.flat();
      const routes=search?available.map(key):sections[index].concat(index===3?available.map(key).filter(x=>!allowed.includes(x)):[]);
      for(const route of routes){
        const node=available.find(n=>key(n)===route);
        if(!node||!normalize(node.textContent+(aliases[route]||'')).includes(normalize(input.value)))continue;
        const b=document.createElement('button');
        b.textContent=node.textContent.trim();
        b.dataset.route=route;b.onclick=()=>open(route);list.append(b);
      }
      if(search)appendMatches(list,input.value,normalize);
      if(!list.children.length)list.textContent='没有匹配的可用功能';
    };
    input.oninput=draw;draw();pane.scrollTop=0;
  }
  // Read only what is already rendered for the active account. Never cache record values.
  const sources={
    projects:['项目','#projectsTable tr','先核对负责人和进度，再安排下一次检查。'],
    competitions:['比赛','#competitionsTable tr','先核对报名时间和官方通知，再分派材料。'],
    members:['成员','#membersTable tr','检查部门和角色。岗位调整前先核对交接。'],
    mentors:['导师','#mentorGrid > .card','联系前核对来源与最近核查时间。'],
    tasks:['任务','#tasksTable tr','确认负责人和截止时间后再更新进度。'],
    decisions:['决策','#decisionsTable tr','先核对参与人和截止时间，再查看处理结果。']
  };
  const activePage=()=>main.querySelector('.page.active');
  const routeNow=()=>activePage()?.id.slice(5);
  const usable=n=>n&&n.isConnected&&!n.closest('[hidden]')&&n.getClientRects().length&&getComputedStyle(n).visibility==='visible';
  const permitted=()=>main.classList.contains('hub-modern')&&main.style.display!=='none'&&
    !document.querySelector('.modal.active')&&visible().some(n=>key(n)===routeNow());
  function records(){
    const route=routeNow(),spec=sources[route],page=activePage();
    if(!spec||!permitted())return [];
    if(route==='projects'&&page.querySelector('#projectsTable')&&!page.querySelector('#projectsTable tr td:nth-child(2)'))return [];
    const selector=route==='projects'&&page.querySelector('.v2-project-card')?'.v2-project-card':spec[1];
    return Array.from(page.querySelectorAll(selector)).filter(n=>usable(n)&&(!n.cells||n.cells.length>1));
  }
  function describe(n){
    const route=routeNow(),[kind,,hint]=sources[route];
    let title,fields,tip=hint;
    const value=node=>node?.innerText.trim()||'未填写';
    if(n.matches('.v2-project-card')){
      title=value(n.querySelector('h4'));
      fields=[['负责人',n.dataset.owner||'待分配'],['项目状态',n.dataset.status||'待确认'],
        ['推进进度',(n.dataset.progress||'0')+'%'],['风险灯',{red:'红',yellow:'黄',green:'绿'}[n.dataset.light]||'待核对']];
    }else if(n.matches('.card')){
      title=value(n.querySelector('h3'));
      fields=Array.from(n.querySelectorAll('p')).filter(usable).map((p,i)=>[['职务与机构','简介','指导方向','联系方式'][i]||'资料',value(p)]);
    }else{
      const heads=n.closest('table').querySelectorAll('thead th');
      fields=Array.from(n.cells).flatMap((cell,i)=>{
        const label=heads[i]?.textContent.trim()||'信息 '+(i+1);
        return !usable(cell)||/操作|管理操作/.test(label)||cell.querySelector('button,input,select')?[]:[[label,value(cell)]];
      });
      title=fields[route==='members'&&fields.length>1?1:0]?.[1]||kind;
    }
    const summary=fields.map(pair=>pair[1]).join(' ');
    if(route==='projects'&&/待补充|待分配/.test(summary))tip='尚缺负责人。建议先确认一位负责人，再排期。';
    else if(/已逾期|紧急|临期/.test(summary))tip='这条记录有时间预警，建议优先核实截止时间和办理状态。';
    return {title,fields,kind,tip};
  }
  let focusRow=null;
  function preview(node){
    if(!records().includes(node))return;
    close();focusRow=node;WinnerLocal.previewRecord();
  }
  function read(step){
    const rows=records(),from=rows.indexOf(focusRow),index=from+step;
    if(from<0||!rows[index]||![-1,0,1].includes(step))return null;
    focusRow=rows[index];
    return {...describe(focusRow),index,count:rows.length};
  }
  const createSelector=['Project','Competition','Mentor','Task','Ticket','Decision'].map(s=>'button[onclick="showCreate'+s+'Modal()"]').concat('#addMemberButton').join(',');
  const creates=()=>permitted()?Array.from(activePage().querySelectorAll(createSelector)).filter(b=>usable(b)&&!b.disabled&&(b.id!=='addMemberButton'||currentUser?.role==='社长')):[];
  function command(label,run){
    const b=document.createElement('button');b.type='button';b.textContent=label;b.onclick=run;return b;
  }
  function refreshTools(){
    if(focusRow&&(!focusRow.isConnected||!permitted()||!usable(focusRow)||!activePage()?.contains(focusRow))){
      focusRow=null;WinnerLocal.closeRecord();
    }
    const page=activePage(),spec=sources[routeNow()];
    if(!spec||!permitted())return;
    let tools=page.querySelector('.record-tools');
    if(!tools){
      tools=document.createElement('div');tools.className='record-tools';page.prepend(tools);
      const hint=document.createElement('p');hint.hidden=true;hint.textContent=spec[2];
      const advice=command('小 Win 提示',()=>{hint.hidden=!hint.hidden;advice.setAttribute('aria-expanded',String(!hint.hidden));});
      tools.append(command('浏览详情',()=>preview(records()[0])),advice,hint);
    }
    const first=tools.firstElementChild,rows=records();
    first.disabled=!rows.length;
    const text='浏览'+spec[0]+' · '+rows.length;
    if(first.textContent!==text)first.textContent=text;
    for(const tr of page.querySelectorAll('tbody tr')){
      const heads=tr.closest('table').querySelectorAll('thead th');
      Array.from(tr.cells).forEach((td,i)=>{if(heads[i]&&tr.cells.length>1&&td.dataset.caption!==heads[i].textContent.trim())td.dataset.caption=heads[i].textContent.trim();});
    }
  }
  let queued=false;
  function schedule(){
    if(queued)return;
    queued=true;requestAnimationFrame(()=>{queued=false;refreshTools();});
  }
  const changes=new MutationObserver(schedule);
  main.addEventListener('click',e=>{
    if(!permitted()||e.target.closest('a,button,input,select,textarea,label,[onclick],[contenteditable]')||window.getSelection()?.toString())return;
    const row=e.target.closest('tbody tr,.v2-project-card,#mentorGrid > .card');
    if(row)preview(row);
  });
  function appendMatches(list,query,normalize){
    const shortcuts=[
      ['projects','Project','新建项目','项目'],['competitions','Competition','添加比赛','赛事'],
      ['mentors','Mentor','新增导师'],['tasks','Task','新建任务']
    ];
    for(const [route,type,label,domain] of shortcuts){
      if(route===routeNow()||!normalize(label).includes(normalize(query)))continue;
      const button=main.querySelector('#page-'+route+' button[onclick="showCreate'+type+'Modal()"]');
      const canOpen=()=>button&&button.style.display!=='none'&&!button.disabled&&
        visible().some(n=>key(n)===route)&&(!button.dataset.minRole||hasRole(button.dataset.minRole))&&
        (!domain||(typeof canManageDomain==='function'&&canManageDomain(domain)));
      if(!canOpen())continue;
      list.append(command('＋ '+label,()=>{
        if(!canOpen())return;
        open(route);
        if(routeNow()===route&&creates().includes(button))button.click();
      }));
    }
    for(const button of creates()){
      if(!normalize(button.textContent).includes(normalize(query)))continue;
      list.append(command('＋ '+button.textContent.trim(),()=>{
        if(creates().includes(button)){close();button.click();}
      }));
    }
    if(!query.trim())return;
    for(const row of records()){
      const item=describe(row);
      if(normalize([item.title,...item.fields.flat()].join(' ')).includes(normalize(query)))
        list.append(command(item.kind+' · '+item.title,()=>preview(row)));
    }
  }
  const flow=window.installFlow({main,pane,visible,key,open,close,command,creates});
  window.mobileDesk={
    takeAgenda:flow.takeAgenda,
    applyDraft:flow.apply,
    read,
    init(route,term,dark){
      main.classList.toggle('flow-night',!!dark);
      main.classList.add('hub-modern');
      changes.observe(main,{subtree:true,childList:true,attributes:true,attributeFilter:['class','hidden','style']});
      schedule();
      if(route)open(route);
      if(term)select(-1,term);
    },
    select,
    back(){
      if(!pane.hidden){close();return true;}
      if(document.querySelector('.modal.active'))return true;
      if(history.length){
        const [previous,y]=history.pop();
        open(previous,false);requestAnimationFrame(()=>window.scrollTo(0,y));return true;
      }
      return false;
    }
  };
  new MutationObserver(()=>{if(main.style.display==='none'){shown=false;history.length=0;changes.disconnect();flow.reset();focusRow=null;WinnerLocal.closeRecord?.();close();}}).observe(main,{attributes:true,attributeFilter:['style']});
});
