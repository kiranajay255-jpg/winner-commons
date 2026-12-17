(() => {
  const values = new Map();
  Object.defineProperty(window, 'localStorage', {value: {
    getItem: key => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, String(value)),
    removeItem: key => values.delete(key),
    clear: () => values.clear()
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
  function select(index){
    if(main.style.display==='none'||document.querySelector('.modal.active'))return;
    const search=index===-1;
    shown=true;
    pane.hidden=false;pane.replaceChildren();main.classList.add('hub-open');
    WinnerLocal.navigation('hub'+index);
    const header=document.createElement('div'),heading=document.createElement('h2'),back=document.createElement('button');
    heading.textContent=search?'全部功能':names[index];
    back.textContent='返回';back.onclick=close;header.append(heading,back);pane.append(header);
    const input=document.createElement('input'),list=document.createElement('article');
    if(search){input.type='search';input.placeholder='搜索功能或旧名称';input.setAttribute('aria-label','搜索管理功能');pane.append(input);}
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
      if(!list.children.length)list.textContent='没有匹配的可用功能';
    };
    input.oninput=draw;draw();pane.scrollTop=0;
  }
  window.mobileDesk={
    init(route){
      main.classList.add('hub-modern');
      if(route)open(route);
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
  new MutationObserver(()=>{if(main.style.display==='none'){shown=false;history.length=0;close();}}).observe(main,{attributes:true,attributeFilter:['style']});
});
