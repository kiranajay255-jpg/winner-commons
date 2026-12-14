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
