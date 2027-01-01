(function(){
  'use strict';
  const el=(tag,text,cls)=>{const x=document.createElement(tag);if(text!==undefined)x.textContent=text;if(cls)x.className=cls;return x;};
  const root=()=>document.getElementById('page-community');
  const who=()=>currentUser?[currentUser.username,localStorage.getItem('token')].join('\n'):'';
  const acknowledged=new Map();
  let room='forum',parent=0,editing=null,version=0,timer=null,busy=false,controller=null,items=[],rooms=[],members=[],pending=null,older=0,more=false,topic=null;
  const active=()=>root()?.classList.contains('active')&&!document.hidden;
  function status(text){root().querySelector('[data-community-state]').textContent=text;}
  function clear(){player52?.close();acknowledged.clear();version++;controller?.abort();clearTimeout(timer);room='forum';parent=0;editing=null;items=[];rooms=[];members=[];pending=null;older=0;busy=false;const r=root();if(r)r.replaceChildren();}
  function button(label,fn,cls='btn btn-secondary'){const b=el('button',label,cls);b.type='button';b.onclick=fn;return b;}
  async function call(path,data,signal){const response=await fetch(path,{method:data?'POST':'GET',headers:{Authorization:'Bearer '+localStorage.getItem('token'),...(data?{'Content-Type':'application/json'}:{})},body:data?JSON.stringify(data):undefined,cache:'no-store',signal});const result=await response.json();if(!response.ok||!result.success)throw Error(result.message||'交流服务暂不可用');return result.data;}
  const BLOCK52=524288;
  let player52=null;
  async function digest52(bytes){
    const hash=await crypto.subtle.digest('SHA-256',bytes);
    return Array.from(new Uint8Array(hash),x=>x.toString(16).padStart(2,'0')).join('');
  }
  async function upload52(file,clip,space,identity,signal){
    if(!file.size||file.size>BLOCK52*96)throw Error('请选择不超过 48 MiB 的视频');
    const send=async obj=>{
      if(who()!==identity||space!==room)throw Error('会话已切换');
      return call('/api/community/action',{room:space,clip,...obj},signal);
    };
    const sha=await digest52(await file.arrayBuffer());
    const {have}=await send({action:'video_begin',size:file.size,sha});
    for(let pos=0;pos<file.size;pos+=BLOCK52){
      const index=pos/BLOCK52;if(have.includes(index))continue;
      const bytes=new Uint8Array(await file.slice(pos,pos+BLOCK52).arrayBuffer());
      let binary='';for(let i=0;i<bytes.length;i+=8192)binary+=String.fromCharCode(...bytes.subarray(i,i+8192));
      status('视频上传中 · '+(index+1)+' / '+Math.ceil(file.size/BLOCK52));
      await send({action:'video_part',index,data:btoa(binary),digest:await digest52(bytes)});
    }
  }
  function addVideo52(article,item){
    if(item.deleted)return;
    const create=document.querySelector('button[onclick="showCreateTaskModal()"]');
    if(create&&!create.hidden&&getComputedStyle(create).display!=='none'&&typeof showCreateTaskModal==='function'){
      article.append(button('转任务草稿',()=>{
        showCreateTaskModal();
        const title=document.getElementById('newTaskName');
        if(title){title.value=String(item.title||item.body||'').slice(0,100);title.focus()}
      }));
    }
    const marks=String(item.body||'').matchAll(/\[([0-4][0-9]):([0-5][0-9])\]#([1-9][0-9]{0,14})(?![0-9])/g);
    let count=0;
    for(const match of marks){
      if(count++>=4)break;
      const at=Number(match[1])*60+Number(match[2]);
      if(at<=300)play58(article,Number(match[3]),0,at,'▶ 定位 '+match[0]);
    }
    if(!item.video||item.deleted)return;
    play58(article,item.seq,item.video.size,0,'▶ 播放视频 · '+(item.video.size/1048576).toFixed(1)+' MiB');
  }
  function play58(article,seq,knownSize,at,caption){
    const space=room,identity=who();
    article.append(button(caption,async()=>{
      if(who()!==identity||room!==space)return;
      player52?.close();
      const dialog=el('dialog'),v=el('video'),label=el('p','正在核对视频…'),cancel=new AbortController();
      player52=dialog;v.controls=true;v.playsInline=true;v.style.cssText='display:block;width:min(76vw,800px);max-height:65vh;background:#111';
      dialog.append(label,v,button('引用时间点',()=>{
        const field=root().querySelector('[name=body]'),t=Math.floor(v.currentTime);
        if(field&&identity===who()&&room===space){field.value+=' ['+String(Math.floor(t/60)).padStart(2,'0')+':'+String(t%60).padStart(2,'0')+']#'+seq+' ';field.dispatchEvent(new Event('input',{bubbles:true}));dialog.close();field.focus()}
      }),button('关闭',()=>dialog.close()));
      document.body.append(dialog);dialog.showModal();
      let url;
      dialog.onclose=()=>{cancel.abort();v.pause();if(url)URL.revokeObjectURL(url);dialog.remove();if(player52===dialog)player52=null};
      try{
        const first=knownSize?null:await call('/api/community/action',{room:space,seq,index:0,action:'video_get'},cancel.signal);
        const size=first?first.size:knownSize;
        if(!Number.isSafeInteger(size)||size<1||size>96*BLOCK52)throw Error();
        const bytes=new Uint8Array(size);let sha;
        for(let pos=0;pos<size;pos+=BLOCK52){
          if(!dialog.open||identity!==who()||room!==space)throw Error();
          const part=pos===0&&first?first:await call('/api/community/action',{room:space,seq,index:pos/BLOCK52,action:'video_get'},cancel.signal);
          const raw=atob(part.data);if(part.size!==size||raw.length!==Math.min(BLOCK52,size-pos))throw Error();
          bytes.set(Uint8Array.from(raw,x=>x.charCodeAt(0)),pos);sha=part.sha;
          label.textContent='接收视频 · '+Math.round(100*(pos+raw.length)/size)+'%';
        }
        if(await digest52(bytes)!==sha||!dialog.open||identity!==who()||room!==space)throw Error();
        v.addEventListener('loadedmetadata',()=>{if(at)v.currentTime=Math.min(at,Math.max(0,v.duration-0.05));v.play().catch(()=>{})},{once:true});
        v.src=url=URL.createObjectURL(new Blob([bytes],{type:'video/mp4'}));
        label.textContent='已核验 · 仅当前会话';
      }catch{label.textContent='视频不可用，请检查权限或网络'}
    }));
  }
  function layout(){if(root().querySelector('[data-community-list]'))return;const r=root();const state=el('p','','community-state');state.dataset.communityState='';state.setAttribute('role','status');r.append(el('h2','社团论坛与交流'),el('p','在社团主机内讨论、协作。群聊和私聊仅会话成员可查看；连接断开后需重连主机。'),state);const wrap=el('div',undefined,'community-layout'),side=el('aside',undefined,'card community-side'),main=el('section',undefined,'card');side.dataset.communitySide='';const title=el('h3');title.dataset.communityTitle='';const controls=el('div',undefined,'community-row');controls.dataset.communityControls='';const list=el('div');list.dataset.communityList='';const pages=el('div',undefined,'community-row');pages.dataset.communityPages='';const form=el('form',undefined,'community-editor');form.dataset.communityEditor='';form.innerHTML='<label data-community-subject>主题<input name="title" maxlength="120" placeholder="主题（最多120字）"></label><label>内容<textarea name="body" maxlength="8000" required placeholder="输入内容（最多8000字，纯文本）"></textarea></label><label>附视频 · H.264 MP4，5 分钟 / 48 MiB 内<input type="file" name="clip52" accept="video/mp4"></label><button class="btn btn-primary" type="submit">发送</button>';
    const pick=form.elements.clip52;
    pick.onchange=()=>{pick.dataset.id=crypto.randomUUID().replaceAll('-','')};
    form.onsubmit=async event=>{event.preventDefault();if(busy)return;const data={action:editing?'edit':'publish',room,parent,title:form.elements.title.value,body:form.elements.body.value,...(editing?{seq:editing.seq,version:editing.version}:{})};const file=pick.files[0];if(file&&!editing)data.clip=pick.dataset.id;
    const fields=[...form.elements];fields.forEach(f=>f.disabled=true);
    const ok=await mutate(data,editing?null:file);fields.forEach(f=>f.disabled=false);if(ok){form.reset();editing=null;pending=null;await load();}};
    main.append(title,controls,list,pages,form);wrap.append(side,main);r.append(wrap);
  }
  async function mutate(data,file){if(busy)return false;busy=true;const identity=who(),cancel=new AbortController(),deadline=setTimeout(()=>cancel.abort(),file?300000:20000);const fingerprint=JSON.stringify(data);if(!pending||pending.fingerprint!==fingerprint)pending={fingerprint,data:{...data,request_id:crypto.randomUUID()}};status('正在保存…');try{if(file)await upload52(file,data.clip,data.room,identity,cancel.signal);
    if(identity!==who()||!pending)return false;
    const answer=await call('/api/community/action',pending.data,cancel.signal);if(identity!==who())return false;pending=null;status('已保存');return answer;}catch(e){if(identity===who())status(e.message+'；未确认的发送可再次点击重试。');return false;}finally{clearTimeout(deadline);if(identity===who())busy=false;}}
  function change(next,topic=0){if(busy)return;player52?.close();if((root().querySelector('textarea')?.value||root().querySelector('[name=title]')?.value)&&!confirm('切换会话将清空未发送内容，继续吗？'))return;room=next;parent=topic;editing=null;older=0;pending=null;root().querySelector('[data-community-editor]').reset();load();}
  async function newRoom(){const r=root();let dialog=r.querySelector('[data-community-new]');if(dialog){dialog.remove();return;}dialog=el('form',undefined,'card community-editor');dialog.dataset.communityNew='';dialog.append(el('h3','发起会话'));const kind=el('select');kind.innerHTML='<option value="direct">私聊（选1人）</option><option value="group">群聊（选1至49人）</option>';kind.setAttribute('aria-label','会话类型');const name=el('input');name.maxLength=80;name.placeholder='群聊名称';name.setAttribute('aria-label','群聊名称');const select=el('select');select.multiple=true;select.size=6;select.setAttribute('aria-label','选择会话成员');for(const m of members.filter(m=>m.username!==currentUser.username)){const o=el('option',m.name+'（'+m.username+'）');o.value=m.username;select.append(o);}dialog.append(kind,name,select,button('取消',()=>dialog.remove()));const submit=el('button','创建并进入','btn btn-primary');submit.type='submit';dialog.append(submit);dialog.onsubmit=async e=>{e.preventDefault();const result=await mutate({action:'create_room',kind:kind.value,name:name.value,members:[...select.selectedOptions].map(o=>o.value)});if(result){dialog.remove();change(result.room);}};r.prepend(dialog);}
  function render(){const r=root(),side=r.querySelector('[data-community-side]');side.replaceChildren(button('新建私聊 / 群聊',newRoom),button('刷新',()=>load()));for(const item of rooms){const b=button(item.name+(item.unread?' · '+item.unread+'未读':''),()=>change(item.id));if(item.id===room)b.classList.add('selected');side.append(b);}const current=rooms.find(x=>x.id===room);r.querySelector('[data-community-title]').textContent=(current?.name||'会话')+(parent?' · 主题评论':'');const controls=r.querySelector('[data-community-controls]');controls.replaceChildren();if(parent)controls.append(button('返回论坛',()=>change('forum')));if(editing)controls.append(button('取消编辑',()=>{editing=null;r.querySelector('[data-community-editor]').reset();render();}));
    const list=r.querySelector('[data-community-list]');list.replaceChildren();if(topic){const context=el('article',undefined,'community-thread');context.append(el('h3',topic.title),el('small',topic.author),el('p',topic.body));addVideo52(context,topic);list.append(context);}if(!items.length)list.append(el('p','这里还没有内容，发起第一条讨论吧。'));for(const item of items){const article=el('article',undefined,'community-thread');if(item.title)article.append(el('h3',(item.pinned?'📌 ':'')+item.title));article.append(el('small',item.author+' · '+new Date(item.created).toLocaleString()+(item.version>1?' · 已更新':'')),el('p',item.body));addVideo52(article,item);if(!item.deleted){if(room==='forum'&&!parent)article.append(button('评论（'+(item.replies||0)+'）',()=>change('forum',item.seq)));if(item.author===currentUser.username)article.append(button('编辑',()=>{if(busy)return;editing=item;older=0;const f=r.querySelector('[data-community-editor]');f.elements.title.value=item.title;f.elements.body.value=item.body;f.scrollIntoView({block:'center'});render();}));const moderator=room==='forum'&&['社长','副社长'].includes(currentUser.role);if(item.author===currentUser.username||moderator)article.append(button('删除',async()=>{if(confirm('删除后将保留审计记录，确定删除？')&&await mutate({action:'delete',room,seq:item.seq,version:item.version}))load();}));if(moderator&&!item.parent)article.append(button(item.pinned?'取消置顶标记':'置顶标记',async()=>{if(await mutate({action:'pin',room,seq:item.seq,version:item.version}))load();}));}list.append(article);}
    r.querySelector('[name=clip52]').parentElement.hidden=!!editing;const pages=r.querySelector('[data-community-pages]');pages.replaceChildren();if(older)pages.append(button('回到最新',()=>{older=0;load();}));if(more)pages.append(button('更早内容',()=>{older=Math.min(...items.map(i=>i.seq));load();}));r.querySelector('[data-community-subject]').hidden=room!=='forum'||!!parent;r.querySelector('[data-community-editor] button[type=submit]').textContent=editing?'保存修改':'发送';
  }
  async function load(){layout();if(!who()||!active())return;controller?.abort();controller=new AbortController();const request=controller,signal=request.signal,identity=who(),ticket=++version,timeout=setTimeout(()=>request.abort(),10000);clearTimeout(timer);try{const snapshot=await call('/api/community',null,signal);if(ticket!==version||identity!==who())return;rooms=snapshot.rooms;members=snapshot.members;if(!rooms.some(r=>r.id===room)){room='forum';parent=0;older=0;}const result=await call('/api/community/entries?'+new URLSearchParams({room,parent:String(parent),before:String(older)}),null,signal);if(ticket!==version||identity!==who())return;items=result.items;more=result.more;topic=result.topic;render();status('已连接主机 · 每8秒更新 · '+new Date().toLocaleTimeString());if(!older&&(items.length||parent)&&(room!=="forum"||parent)){
      const seq=Math.max(parent,...items.map(i=>i.seq)),key=room+"/"+parent;
      if(seq>(acknowledged.get(key)||0)){
        try{await call('/api/community/action',{action:'read',room,seq,request_id:crypto.randomUUID()},signal);
          if(ticket===version&&identity===who())acknowledged.set(key,seq);
        }catch{if(ticket===version&&identity===who())status("消息已加载，稍后重试已读回执");}
      }
    }}catch(e){if(ticket===version&&identity===who()){items=[];root().querySelector('[data-community-list]').replaceChildren();status('更新失败：'+e.message+'。未发送文字仍保留。');}}finally{clearTimeout(timeout);if(ticket===version&&identity===who())timer=setTimeout(()=>active()?load():null,8000);}}
  document.addEventListener('visibilitychange',()=>{if(active())load();else{controller?.abort();clearTimeout(timer);}});
  window.WinnerCommunity={load,clear,choose(id){if(id==="general"||id==="forum"){layout();change(id)}}};
})();
