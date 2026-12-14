'use strict';
const token=localStorage.getItem('token')||'';
const statusNode=document.getElementById('status');
const listNode=document.getElementById('list');
const labels={pending:'待审核',reviewed:'已查看',archived:'已归档'};
function node(tag,text,kind){
  const element=document.createElement(tag);
  if(text!==undefined) element.textContent=String(text);
  if(kind) element.className=kind;
  return element;
}
async function load(){
  if(!token){statusNode.textContent='请先返回 Winner 助手登录。';return;}
  try{
    const response=await fetch('/api/activity-proposals',{headers:{Authorization:'Bearer '+token}});
    if(response.status===401){statusNode.textContent='登录已过期，请返回 Winner 助手重新登录。';return;}
    if(response.status===403){statusNode.textContent='当前账号无权查看活动提案。';return;}
    if(!response.ok) throw new Error('读取失败');
    const result=await response.json();
    listNode.replaceChildren();
    statusNode.textContent='共 '+result.total+' 条提案，最新提交的显示在前。';
    if(!result.data.length){listNode.append(node('p','暂无活动提案。'));return;}
    for(const item of result.data){
      const card=node('article');
      const top=node('div');
      const time=node('time',new Date(item.created_at*1000).toLocaleString('zh-CN'));
      const badge=node('span',labels[item.status]||item.status,'badge');
      top.append(time,badge);
      card.append(top,node('h2',item.title),node('p',item.detail));
      const meta=node('p','方向：'+item.topic+' · 联系邮箱：'+item.email,'meta');
      card.append(meta);
      const actions=node('div',undefined,'actions');
      const email=node('a','发邮件联系 ↗');
      email.href='mailto:'+item.email+'?subject='+encodeURIComponent('Winner Commons活动提案：'+item.title);
      actions.append(email);
      for(const [value,label] of [['reviewed','标记已查看'],['archived','归档']]){
        const button=node('button',label,value==='archived'?'secondary':'');
        button.type='button';
        button.disabled=item.status===value;
        button.addEventListener('click',async()=>{
          button.disabled=true;
          try{
            const response=await fetch('/api/activity-proposal/update',{
              method:'POST',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},
              body:JSON.stringify({id:item.id,status:value})
            });
            if(!response.ok) throw new Error('更新失败');
            await load();
          }catch(error){statusNode.textContent=error.message;button.disabled=false;}
        });
        actions.append(button);
      }
      card.append(actions);
      listNode.append(card);
    }
  }catch(error){statusNode.textContent='暂时无法读取活动提案，请稍后再试。';}
}
load();
