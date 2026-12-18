// Session-local projections. No database writes from this view.
window.installFlow = function({main,pane,visible,key,open,close,command,creates}){
  const channels=[
    ['tasks','任务','/api/tasks'],['competitions','比赛','/api/competitions'],
    ['projects','项目','/api/projects'],['mentors','导师','/api/mentors'],
    ['members','成员','/api/auth/users']
  ];
  const node=(tag,label,cls='')=>{
    const el=document.createElement(tag);el.textContent=label;el.className=cls;return el;
  };
  const allowed=r=>main.style.display!=='none'&&currentUser&&visible().some(v=>key(v)===r);
  const iso=d=>[d.getFullYear(),String(d.getMonth()+1).padStart(2,'0'),String(d.getDate()).padStart(2,'0')].join('-');
  let editor=null,serial=0;
  const modal=()=>document.querySelector('#dynamicModal.active');
  function snapshot(){
    const form=modal();
    if(!form||!main.classList.contains('hub-modern')||main.style.display==='none')return;
    const title=form.querySelector('h3')?.textContent.trim();
    const route={'新建项目':'projects','编辑项目':'projects','添加比赛':'competitions','编辑比赛':'competitions',
      '添加成员':'members','修改成员角色与部门':'members','新建任务':'tasks'}[title];
    if(!route||!allowed(route)||!main.querySelector('#page-'+route+'.active'))return;
    if(route==='members'&&currentUser.role!=='社长')return;
    const controls=Array.from(form.querySelectorAll('.modal-body input,.modal-body textarea,.modal-body select'))
      .filter(e=>e.id&&!e.disabled&&!e.readOnly&&e.getClientRects().length&&
        !['hidden','password','file','checkbox','radio'].includes(e.type)&&!/password/i.test(e.id));
    if(!controls.length)return;
    return {form,title,controls};
  }
  function launch(){
    const model=snapshot();if(!model)return;
    const fields=model.controls.map(e=>({name:e.id,label:e.closest('.form-group')?.querySelector('label')?.textContent.trim()||e.id,
      value:e.value,kind:e.type,options:e.options?Array.from(e.options,o=>[o.value,o.text,o.disabled]):[]}));
    editor={...model,fields,id:++serial,account:currentUser};
    WinnerLocal.writeDraft(JSON.stringify({title:model.title,fields,id:serial}));
  }
  function apply(id,values){
    const current=snapshot(),old=editor;
    if(!current||!old||id!==old.id||old.account!==currentUser||old.form!==current.form||
       current.controls.length!==old.fields.length||!current.controls.every((e,i)=>e===old.controls[i]&&
       e.value===old.fields[i].value&&typeof values[e.id]==='string'&&(!e.options||
       Array.from(e.options).some(o=>o.value===values[e.id]&&!o.disabled)||values[e.id]===e.value)))return false;
    editor=null;
    for(const el of current.controls){
      if(el.value===values[el.id])continue;
      el.value=values[el.id];el.dispatchEvent(new Event('input',{bubbles:true}));
      el.dispatchEvent(new Event('change',{bubbles:true}));
    }
    current.form.querySelector('.flow-edit').textContent='已回填 · 继续编辑';
    return true;
  }
  const container=document.getElementById('modalContainer');
  if(container)new MutationObserver(()=>{
    if(editor&&editor.form!==modal()){editor=null;WinnerLocal.cancelDraft();}
    const m=snapshot();
    if(m&&!m.form.querySelector('.flow-edit')){
      const b=command('原生填写',launch);b.className='flow-edit';
      m.form.querySelector('.modal-footer').prepend(b);
    }
  }).observe(container,{childList:true,subtree:true});
  function draft(text,feedback){
    const task=/任务|待办/.test(text.match(/项目|任务|待办/)?.[0]||''),route=task?'tasks':'projects';
    const name=text.split(/[，,；;\n]/)[0].replace(/^(请|帮我|小\s*Win|创建|新建|添加|一个|一条|项目|任务|待办|[：:\s])+/ig,'').trim();
    if(!name||!/(任务|待办|项目)/.test(text)){feedback.textContent='请写明项目或任务名称，例如「新建任务 整理材料，负责人 小林，明天截止」。';return;}
    const button=main.querySelector('#page-'+route+' button[onclick="showCreate'+(task?'Task':'Project')+'Modal()"]');
    if(!allowed(route)||!button||button.style.display==='none'||button.disabled||
       (button.dataset.minRole&&!hasRole(button.dataset.minRole))||(!task&&!canManageDomain('项目'))){
      feedback.textContent='当前账号没有对应的新建权限。';return;
    }
    if(!main.querySelector('#page-'+route+'.active'))open(route);else close();
    if(!creates().includes(button))return;
    button.click();
    const set=(id,val)=>{const e=modal()?.querySelector('#'+id);if(e&&val)e.value=val;};
    set(task?'newTaskName':'newProjName',name);
    set(task?'newTaskLeader':'newProjLeader',text.match(/负责人[：:\s]*([^，,；;\n]+)/)?.[1]);
    if(task){
      const date=new Date(),rel=text.match(/今天|明天|后天/)?.[0];
      if(rel)date.setDate(date.getDate()+['今天','明天','后天'].indexOf(rel));
      set('newTaskDeadline',text.match(/\d{4}-\d\d-\d\d/)?.[0]||(rel?iso(date):''));
      set('newTaskDeliverable',text.match(/交付物[：:\s]*([^，,；;\n]+)/)?.[1]);
    }else set('newProjGoal',text.match(/目标[：:\s]*([^，,；;\n]+)/)?.[1]);
    // Never call the original confirm action.
  }
  const milestones=r=>{
    const dates=[['内部初稿',r.internal_deadline],['校内截止',r.school_deadline],['官方截止',r.official_deadline||r.deadline]];
    return dates.map(([stage,d])=>({stage,due:String(d||'').slice(0,10)}))
      .filter(x=>/^\d{4}-\d\d-\d\d$/.test(x.due)&&
        Number.isFinite(Date.parse(x.due))&&new Date(x.due).toISOString().slice(0,10)===x.due);
  };
  let pending=null;
  function takeAgenda(){
    const data=pending;pending=null;
    if(!data||currentUser!==data.account||!data.live())return null;
    return {user:data.account.username,rows:data.rows.filter(x=>allowed(x.route)),warning:data.warning};
  }
  async function agenda(button){
    if(button.disabled||!currentUser?.username)return;
    const account=currentUser,rows=[],seen=new Set(),missing=[];
    const live=()=>button.isConnected&&currentUser===account&&main.style.display!=='none'&&!pane.hidden;
    const title=button.textContent;
    button.disabled=true;button.textContent='正在核对日程…';
    try{
      for(const [route,kind,path] of channels.slice(0,3)){
        if(!live())return;
        if(!allowed(route))continue;
        try{
          const result=await apiGet(path);
          if(!live())return;
          if(!allowed(route))continue;
          const records=result.data||result[route];
          if(result.success===false||!Array.isArray(records))throw Error();
          for(const r of records){
            if(['已完成','已取消','已结束','已终止','已归档'].includes(r.task_status||r.status))continue;
            const competition=route==='competitions';
            const name=String(r.official_name||r.name||r.task_name||r.project_name||r.competition_name||'未命名');
            const id=r.id??r._id;
            const steps=competition?milestones(r):[{stage:'',due:String(r.deadline||r.due||'').slice(0,10)}];
            if(!steps.length)steps.push({stage:'待定',due:''});
            for(const {stage,due} of steps){
              const ref=id==null?'':JSON.stringify([route,String(id),stage,due]);
              if(ref&&seen.has(ref))continue;
              if(ref)seen.add(ref);
              rows.push({route,kind:competition?'比赛':'团队',title:competition?name+' · '+stage:kind+' · '+name,
                owner:String(r.sole_leader||r.leader||''),ref,due});
            }
          }
        }catch{missing.push(kind);}
      }
      if(!live())return;
      pending={account,live,rows,warning:missing.length?missing.join('、')+'未载入，请稍后重新打开。':''};
      WinnerLocal.agendaReady();
    }finally{button.disabled=false;button.textContent=title;}
  }
  function agendaButton(){
    const button=command('联合日程 · 比赛倒计时与专注',()=>agenda(button));
    button.className='agenda-launch';button.setAttribute('aria-label',button.textContent);return button;
  }
  async function show(term){
    pane.scrollTop=0;
    const account=currentUser,root=node('section','','flow');
    pane.replaceChildren(root);
    const head=node('header','');head.append(node('h2','工作流'),command('返回',close));root.append(head);
    const input=document.createElement('input');input.type='search';input.placeholder='搜名称、负责人，或告诉小 Win 要新建什么';input.value=term;
    const helper=node('p','例如「新建项目 春季路演，负责人 小林」。只生成草稿。');
    const tabs=node('nav',''),out=node('section','读取当前账号可用的数据…'),dates=node('section','','flow-days');
    root.append(agendaButton(),input,command('小 Win · 生成草稿',()=>draft(input.value.trim(),helper)),helper,tabs,dates,out);
    let mode='全部',day='',month=new Date();month.setDate(1);
    const live=()=>root.isConnected&&currentUser===account&&main.style.display!=='none';
    const rows=[],missing=[];
    for(const [route,kind,path] of channels){
      if(!live())return;
      if(!allowed(route))continue;
      try{
        const result=await apiGet(path);
        if(!live()||!allowed(route))return;
        const data=result.data||result[route]||(route==='members'?result.users:null);
        if(!Array.isArray(data)||result.success===false)throw Error();
        for(const r of data){
          const title=String(r.official_name||r.name||r.task_name||r.project_name||r.competition_name||r.username||'未命名');
          const id=r.id||r._id||r.username;
          const date=String(r.internal_deadline||r.official_deadline||r.deadline||'').slice(0,10);
          rows.push({route,kind,title,steps:route==='competitions'?milestones(r):[],date:/^\d{4}-\d\d-\d\d$/.test(date)?date:'',
            status:r.task_status||r.status||r.department||r.title||'',owner:r.sole_leader||r.leader||'',
            ref:id&&account.username?JSON.stringify([account.username,route,String(id)]):''});
        }
      }catch{missing.push(kind);}
    }
    if(!live())return;
    const favorites=new Set(rows.filter(r=>r.ref&&WinnerLocal.isMarked(r.ref)).map(r=>r.ref));
    input.setAttribute('aria-label','跨模块搜索与草稿');
    function render(){
      if(!live())return;
      const query=input.value.trim().toLowerCase();
      let list=rows.filter(r=>allowed(r.route)&&[r.title,r.kind,r.status,r.owner].join(' ').toLowerCase().includes(query));
      out.replaceChildren();dates.replaceChildren();tabs.replaceChildren();
      for(const label of ['全部','日历','时间线','任务板','收藏']){
        const b=command(label,()=>{mode=label;render();});b.setAttribute('aria-pressed',String(mode===label));tabs.append(b);
      }
      if(missing.length)out.append(node('p',missing.join('、')+'暂未载入，请稍后重试。'));
      if(mode==='收藏')list=list.filter(r=>favorites.has(r.ref));
      if(mode==='日历'||mode==='时间线'){
        list=list.flatMap(r=>r.steps.length?r.steps.map(s=>({...r,title:r.title+' · '+s.stage,date:s.due})):[r]).filter(r=>r.date).sort((a,b)=>a.date.localeCompare(b.date));
        if(mode==='日历'){
          const prefix=iso(month).slice(0,7);
          const change=n=>{month.setMonth(month.getMonth()+n);day='';render();};
          const bar=node('header','');bar.append(command('上月',()=>change(-1)),command(prefix,()=>{day='';render();}),command('下月',()=>change(1)));dates.append(bar);
          const grid=node('section','','flow-grid');
          for(const c of '一二三四五六日')grid.append(node('span',c));
          for(let n=0;n<(month.getDay()+6)%7;n++)grid.append(node('span',''));
          list=list.filter(r=>r.date.startsWith(prefix));
          for(let i=1;i<=new Date(month.getFullYear(),month.getMonth()+1,0).getDate();i++){
            const d=prefix+'-'+String(i).padStart(2,'0'),count=list.filter(r=>r.date===d).length;
            const b=command(String(i),()=>{day=day===d?'':d;render();});
            b.setAttribute('aria-label',d+' 有 '+count+' 项');b.setAttribute('aria-pressed',String(day===d));
            if(count)b.className='marked';grid.append(b);
          }
          dates.append(grid);if(day)list=list.filter(r=>r.date===day);
        }
      }
      if(mode==='任务板')list=list.filter(r=>r.route==='tasks').sort((a,b)=>String(a.status).localeCompare(String(b.status)));
      out.append(node('p',list.length+' 项 · '+(mode==='日历'||mode==='时间线'?'按截止日排列，比赛分节点显示':'点标题进入对应模块')));
      let last=null;
      for(const r of list){
        const group=mode==='任务板'?r.status||'待分类':mode==='时间线'?r.date:'';
        if(group&&group!==last)out.append(node('h3',group));last=group;
        const card=node('section','','flow-row'),link=command(r.title,()=>open(r.route));
        link.append(node('small',[r.kind,r.owner,r.status,r.date].filter(Boolean).join(' · ')));card.append(link);
        if(r.ref){
          const marked=favorites.has(r.ref);
          const star=command(marked?'★':'☆',()=>{
            if(!live()||!allowed(r.route))return;
            WinnerLocal.markRecord(r.ref,!marked);
            if(marked)favorites.delete(r.ref);else favorites.add(r.ref);render();
          });
          star.setAttribute('aria-label',(marked?'取消收藏':'收藏')+r.title);card.append(star);
        }
        out.append(card);
      }
    }
    input.oninput=render;render();
  }
  return {show,apply,agendaButton,takeAgenda,reset(){pending=null;editor=null;WinnerLocal.cancelDraft?.();}};
};
