(function(){
  'use strict';
  const esc=v=>String(v??'').replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  const statuses={points:[['pending','待审'],['approved','通过'],['rejected','未通过'],['expired','已到期'],['withdrawn','已撤回']],votes:[['agree','同意'],['reject','反对'],['abstain','弃权']],orders:['待审批','已批准','待确认','已完成','已取消','已拒绝','已过期','已退款'],ledger:[['confirmed','已确认'],['pending','待审核']],products:['在架','已下架','已删除']};
  const statusText=value=>({pending:'待审',approved:'通过',rejected:'未通过',expired:'已到期',withdrawn:'已撤回',agree:'同意',reject:'反对',abstain:'弃权',confirmed:'已确认'}[value]||value||'未记录');
  const fieldLabels={restored_at:'恢复时间',restored_by:'恢复人',restoration_reason:'恢复原因',archive_history:'历次归档依据',name:'名称',description:'内容说明',rule_id:'规则编号',rule_version:'规则版本',price:'积分价格',stock:'可用库存',per_member_limit:'每人限额',eligibility:'资格条件',source:'依据来源',resource_type:'奖励分类',reward_kind:'奖励性质',opportunity_only:'仅提供机会',budget_id:'经费记录',unit_cost_cents:'采购单价（分）',procurement_evidence:'采购凭据',eligible_departments:'资格部门',eligible_members:'资格名单',active:'是否在架',expires_at:'到期时间',budget_committed_cents:'已承诺采购金额（分）',revision:'商品版本',deleted_at:'删除时间',deleted_by:'删除人',deletion_reason:'删除原因',deactivation_reason:'下架原因',created_by:'创建人',created_at:'创建时间',approval_required:'需要审核',governance_version:'业务流程版本',id:'商品编号'};
  let version=0,controller=null,busy=false,result=null,prepared=null,page=1,historyPage=1,historyId='',restoreCandidate=null;
  const root=()=>document.getElementById('page-records');
  const identity=()=>currentUser?[currentUser.username,currentUser.role,currentUser.department||'',localStorage.getItem('token')||''].join('\n'):'';
  const value=key=>root().querySelector(`[data-record-filter="${key}"]`).value.trim();
  const setMessage=text=>{root().querySelector('[data-record-state]').textContent=text;};
  const display=value=>typeof value==='boolean'?(value?'是':'否'):Array.isArray(value)?value.join('、')||'无':value==null||value===''?'未记录':typeof value==='object'?JSON.stringify(value):String(value);
  function controls(){
    root().querySelector('[data-record-search]').disabled=busy;
    root().querySelector('[data-record-export]').disabled=busy||!result;
  }
  function discard(){
    version++;controller?.abort();controller=null;busy=false;result=null;prepared=null;historyId='';restoreCandidate=null;historyPage=1;
    const el=root();if(!el)return;
    for(const selector of ['[data-record-list]','[data-record-pages]','[data-record-history]','[data-record-download]'])el.querySelector(selector).replaceChildren();
    controls();
  }
  function resetStatuses(){
    const el=root();if(!el)return;
    el.querySelector('[data-record-filter="status"]').innerHTML='<option value="">全部状态</option>'+(statuses[value('kind')]||[]).map(item=>{const [key,label]=Array.isArray(item)?item:[item,item];return `<option value="${esc(key)}">${esc(label)}</option>`;}).join('');
  }
  window.WinnerRecords={clear(){
    discard();page=1;
    if(root()){
      root().querySelector('[data-record-filter="kind"]').value='points';
      root().querySelectorAll('[data-record-filter]').forEach(el=>{if(el.tagName==='INPUT')el.value='';});
      root().querySelector('[data-record-products-option]').hidden=currentUser?.role!=='社长';
      resetStatuses();setMessage('');
    }
  }};
  async function request(path,body,done){
    const who=identity();if(!who)return;
    controller?.abort();controller=new AbortController();
    const activeController=controller,ticket=++version;busy=true;controls();
    const timer=setTimeout(()=>activeController.abort(),body?30000:10000);
    try{
      const response=await fetch(path,{method:body?'POST':'GET',headers:{Authorization:'Bearer '+localStorage.getItem('token'),...(body?{'Content-Type':'application/json'}:{})},body:body?JSON.stringify(body):undefined,cache:'no-store',signal:activeController.signal});
      const payload=await response.json();if(ticket!==version||identity()!==who)return;
      if(!response.ok||!payload.success)throw new Error(payload.message||'记录读取失败');
      const viewer=payload.data.viewer;
      if(!viewer||viewer.username!==currentUser.username||viewer.role!==currentUser.role||(viewer.department||'')!==(currentUser.department||''))throw new Error('登录身份或权限已变化，请重新登录。');
      done(payload.data);
    }catch(error){if(ticket===version&&identity()===who){result=null;prepared=null;for(const selector of ['[data-record-list]','[data-record-pages]','[data-record-history]','[data-record-download]'])root().querySelector(selector).replaceChildren();setMessage(error.name==='AbortError'?'请求超时或已中断，请重新查询；导出失败不会改写积分和订单。':error.message+' 请重新查询。');}}
    finally{clearTimeout(timer);if(ticket===version){controller=null;busy=false;controls();}}
  }
  function renderRows(){
    const kind=result.applied_filters.kind;
    root().querySelector('[data-record-list]').innerHTML=result.items.map(row=>{
      const tab=kind==='orders'?'mall':kind==='points'||kind==='votes'?'points':kind==='ledger'&&String(row.source).startsWith('order-')?'mall':kind==='ledger'&&String(row.source).startsWith('point-')?'points':'';
      const target=kind==='votes'?row.request_id:kind==='ledger'?row.source:row.record_id;
      const title=kind==='products'||kind==='orders'?row.product_name:kind==='votes'?row.operator+' 的表决':row.member_id+' 的积分记录';
      return `<article class="record-card"><div class="record-head"><h3>${esc(title)}</h3><span class="tag tag-blue">${esc(statusText(row.status))}</span></div><p>编号：${esc(row.record_id)}</p><p>成员/创建人：${esc(row.member_id)} · 时间：${esc(row.created_at||'未记录')}</p>${row.amount!==undefined?`<p>${kind==='votes'?'所涉申请积分':kind==='points'?'申请积分变化':'流水积分变化'}：${esc(row.amount)} · 贡献变化：${esc(row.contribution_delta??'不适用')}</p>`:''}${row.price!==undefined?`<p>积分价格：${esc(row.price)}${row.stock!==undefined?' · 当前可用库存：'+esc(row.stock):''}</p>`:''}<p>来源：${esc(row.source||'未记录')} · 规则版本：${esc(row.rule_version||'历史未记录')}</p><details><summary>依据与关联记录</summary><dl class="record-fields">${result.fields.map(key=>`<dt>${esc(result.labels[key]||key)}</dt><dd>${esc(display(row[key]))}</dd>`).join('')}</dl></details>${kind==='products'?`<button type="button" class="btn btn-gray" data-record-history-open="${esc(row.record_id)}">查看变更历史</button>`:tab?`<button type="button" class="btn btn-gray" data-record-open-tab="${esc(tab)}" data-record-open-id="${esc(target)}">查看原流程</button>`:''}</article>`;
    }).join('')||'<div class="card">当前权限和筛选条件下没有记录。</div>';
    root().querySelector('[data-record-pages]').innerHTML=`<button type="button" class="btn btn-gray" data-record-page="prev" ${page<=1?'disabled':''}>上一页</button><span>第 ${esc(page)} 页 · 匹配 ${esc(result.total)} 条</span><button type="button" class="btn btn-gray" data-record-page="next" ${page*result.size>=result.total?'disabled':''}>下一页</button>`;
    setMessage(`主机查询时间：${result.generated_at}。日期按北京时间的记录创建日筛选；没有记录日期的旧数据仅在不选日期时显示。`);
  }
  function query(){
    discard();const filters={};
    root().querySelectorAll('[data-record-filter]').forEach(el=>{if(el.value.trim())filters[el.dataset.recordFilter]=el.value.trim();});
    setMessage('正在查询有权访问的记录…');
    request('/api/records?'+new URLSearchParams({...filters,page:String(page),size:'20'}),null,data=>{result=data;renderRows();});
  }
  window.loadRecords=function(){
    root().querySelector('[data-record-products-option]').hidden=currentUser?.role!=='社长';
    if(currentUser?.role!=='社长'&&value('kind')==='products'){root().querySelector('[data-record-filter="kind"]').value='points';resetStatuses();}
    page=1;query();
  };
  function history(id,nextPage=1){
    historyId=id;historyPage=nextPage;root().querySelector('[data-record-history]').textContent='正在读取商品变更…';
    request('/api/records/product-history?'+new URLSearchParams({product_id:id,page:String(nextPage),size:'20'}),null,data=>{
      const actions={restore:'恢复归档（保持下架）',create:'新增商品',edit:'编辑商品',deactivate:'下架商品',delete:'删除商品'};
      root().querySelector('[data-record-history]').innerHTML=`<div class="card"><h3>${esc(data.product.name)} · 变更历史</h3><p>${esc(data.coverage)}</p><p>共 ${esc(data.total)} 条；当前商品版本 ${esc(data.product.revision)}${data.product.deleted?' · 已删除':''}</p>${data.items.map(change=>`<article class="record-change"><h4>${esc(actions[change.action]||change.action)} · V${esc(change.revision)}</h4><p>${esc(change.created_at)} · 操作者：${esc(change.operator)}</p><p>原因/依据：${esc(change.reason)}</p><p>规则：${esc(change.rule_id)} ${esc(change.rule_version)}</p><div class="record-diff-wrap"><table><thead><tr><th>变更字段</th><th>变更前</th><th>变更后</th></tr></thead><tbody>${Object.entries(change.changes).map(([key,diff])=>`<tr><td>${esc(fieldLabels[key]||key)}</td><td>${esc(display(diff.before))}</td><td>${esc(display(diff.after))}</td></tr>`).join('')}</tbody></table></div></article>`).join('')||'<p>暂无已采集的历史。</p>'}<div class="record-pages"><button type="button" class="btn btn-gray" data-record-history-page="prev" ${nextPage<=1?'disabled':''}>上一页历史</button><span>第 ${esc(nextPage)} 页</span><button type="button" class="btn btn-gray" data-record-history-page="next" ${nextPage*data.size>=data.total?'disabled':''}>下一页历史</button></div></div>`;
      restoreCandidate=data.restore_candidate||null;
      if(restoreCandidate){const button=document.createElement('button');button.type='button';button.className='btn btn-primary';button.dataset.recordRestore='true';button.textContent='核对后恢复（保持下架）';root().querySelector('[data-record-history] .card').append(button);}
      root().querySelector('[data-record-history]').scrollIntoView({block:'start'});setMessage('商品历史已读取。修改前后以保存的快照为准。');
    });
  }
  document.addEventListener('DOMContentLoaded',()=>{
    const el=root();if(!el)return;
    resetStatuses();
    el.addEventListener('change',event=>{if(event.target.matches('[data-record-filter]')){if(event.target.dataset.recordFilter==='kind')resetStatuses();discard();page=1;setMessage('筛选条件已变化，请点击查询。');}});
    el.addEventListener('input',event=>{if(event.target.matches('input[data-record-filter]')){discard();page=1;setMessage('筛选条件已变化，请点击查询。');}});
    el.addEventListener('click',event=>{
      if(busy)return;
      if(event.target.closest('[data-record-search]')){page=1;query();return;}
      const nav=event.target.closest('[data-record-page]');if(nav&&!nav.disabled){page+=nav.dataset.recordPage==='next'?1:-1;query();return;}
      const original=event.target.closest('[data-record-open-tab]');if(original){window.openGovernanceRecord(original.dataset.recordOpenTab,original.dataset.recordOpenId);return;}
      if(event.target.closest('[data-record-restore]')&&restoreCandidate){window.openArchivedProductRestore(restoreCandidate,()=>{page=1;query();});return;}
      const open=event.target.closest('[data-record-history-open]');if(open){history(open.dataset.recordHistoryOpen);return;}
      const historyNav=event.target.closest('[data-record-history-page]');if(historyNav&&!historyNav.disabled){history(historyId,historyPage+(historyNav.dataset.recordHistoryPage==='next'?1:-1));return;}
      if(event.target.closest('[data-record-export]')&&result){
        prepared=null;el.querySelector('[data-record-download]').replaceChildren();
        setMessage('正在按已确认的筛选条件导出全部匹配记录并登记审计…');
        request('/api/records/export',{filters:result.applied_filters},data=>{prepared={...data,identity:identity()};setMessage(`已生成 ${data.count} 条记录。导出时会重新查询，条数可能与先前列表不同。`);el.querySelector('[data-record-download]').innerHTML=`<p>导出编号：${esc(data.export_id)} · 时间：${esc(data.generated_at)}</p><button type="button" class="btn btn-primary" data-record-save>保存CSV文件</button><p>若App内无法下载，请在浏览器登录同一主机后导出。</p>`;});return;
      }
      if(event.target.closest('[data-record-save]')&&prepared&&prepared.identity===identity()){
        const url=URL.createObjectURL(new Blob([prepared.csv],{type:'text/csv;charset=utf-8'})),link=document.createElement('a');link.href=url;link.download=prepared.filename;document.body.append(link);link.click();link.remove();setTimeout(()=>URL.revokeObjectURL(url),30000);
      }
    });
    window.addEventListener('storage',event=>{if(event.key==='token'||event.key==='user')window.WinnerRecords.clear();});
    window.addEventListener('offline',()=>{discard();setMessage('设备已离线，请恢复连接后重新查询。');});
  });
})();
