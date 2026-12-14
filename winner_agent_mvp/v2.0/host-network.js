(function(){
  'use strict';
  // Operation IDs are not credentials; never replace secure randomness with Math.random.
  window.winnerOperationId=function(){
    if(!window.crypto||!window.crypto.getRandomValues)throw new Error('浏览器不支持安全操作编号，请使用受信任的HTTPS和新版浏览器。');
    if(window.crypto.randomUUID)return window.crypto.randomUUID();
    const bytes=new Uint8Array(16);window.crypto.getRandomValues(bytes);
    bytes[6]=(bytes[6]&15)|64;bytes[8]=(bytes[8]&63)|128;
    const hex=[...bytes].map(x=>x.toString(16).padStart(2,'0')).join('');
    return `${hex.slice(0,8)}-${hex.slice(8,12)}-${hex.slice(12,16)}-${hex.slice(16,20)}-${hex.slice(20)}`;
  };
  document.addEventListener('DOMContentLoaded',()=>{
    if(location.hostname==='127.0.0.1')return;
    let banner=null,active=false,busy=false;
    function show(text,bad){
      if(!banner){banner=document.createElement('div');banner.id='winner-host-connection';banner.setAttribute('role','status');banner.setAttribute('aria-live','polite');banner.style.cssText='padding:8px 16px;font:13px/1.6 sans-serif;overflow-wrap:anywhere;';document.body.prepend(banner);}
      banner.textContent=text;banner.style.background=bad?'#fff0d4':'#eaf3ed';banner.style.color='#193b2c';
    }
    async function check(){
      if(busy||document.hidden)return;busy=true;
      const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),5000);
      try{
        const response=await fetch('/api/local-network-info',{cache:'no-store',signal:controller.signal});
        if(!response.ok){if(active)show('主机状态暂不可用，请核对连接后刷新；不要重复提交结果未确认的操作。',true);return;}
        const data=await response.json();if(!data.success)return;active=true;
        show(`Winner ${data.launcher} · ${data.mode==='lan'?'局域网共享':'本机'} · ${data.secure?'HTTPS':'本机HTTP'} · 主机已连接${window.isSecureContext?'':'（请检查浏览器安全上下文）'}`,!window.isSecureContext);
      }catch(_){if(active)show('与主机的连接已中断；提交结果未确认时，请恢复连接后查询，勿重复提交。',true);}
      finally{clearTimeout(timer);busy=false;}
    }
    window.addEventListener('offline',()=>{if(active)show('设备处于离线状态；积分、投票与订单尚未获得主机确认。',true);});
    window.addEventListener('online',check);
    document.addEventListener('visibilitychange',()=>{if(!document.hidden)check();});
    check();setInterval(check,30000);
  });
})();
