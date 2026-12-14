(function () {
  'use strict';
  const visible = e => e && !e.disabled && e.getClientRects().length > 0;
  const allowed = e => e.id && (e.id.startsWith('gov-') || e.id === 'skillChatInput') && e.id.length < 80 && !['password','file','hidden'].includes(e.type);
  function current() {
    const gov = Array.from(document.querySelectorAll('.governance-form input,.governance-form textarea,.governance-form select')).filter(e => visible(e) && allowed(e));
    const skill = document.getElementById('skillChatInput');
    const fields = gov.length ? gov : visible(skill) ? [skill] : [];
    if (!fields.length || fields.length > 40) throw Error('请打开可编辑的治理表单或小Win材料输入');
    const title = gov.length ? document.querySelector('#dynamicModal .modal-header h3') : null;
    const revision = gov.length ? '' : (document.getElementById('skillSelector') || {}).value;
    if (!gov.length && !revision) throw Error('请先选择小Win技能版本');
    return {fields, context: JSON.stringify({kind:gov.length?'governance':'skill',title:title?title.textContent:'',revision:revision||'',fields:fields.map(e=>[e.id,e.type||e.tagName])})};
  }
  function capture(token) {
    if (localStorage.getItem('token') !== token) throw Error('账号已变化');
    const active = current();
    return JSON.stringify({schema:2,path:location.pathname,context:active.context,savedAt:Date.now(),fields:active.fields.map(e=>({id:e.id,type:e.type||e.tagName,value:e.type==='checkbox'?e.checked:e.value}))});
  }
  function restore(token, text) {
    if (localStorage.getItem('token') !== token) return '账号已变化，未恢复';
    const draft = JSON.parse(text), active = current();
    if(draft.schema!==2 || draft.path!==location.pathname || draft.context!==active.context || !Array.isArray(draft.fields) || draft.fields.length!==active.fields.length) return '表单类型、字段或技能版本不匹配，未恢复';
    const pending=[];
    for(let i=0;i<draft.fields.length;i++) {
      const field=draft.fields[i], e=active.fields[i];
      if(e.id!==field.id || (e.type||e.tagName)!==field.type || (e.type==='checkbox'?typeof field.value!=='boolean':typeof field.value!=='string')) return '草稿字段异常，未恢复';
      if(e.tagName==='SELECT' && !Array.from(e.options).some(o=>o.value===field.value&&!o.disabled)) return '原选项已失效，请重新核对规则或资格';
      pending.push([e,field]);
    }
    for(const [e,field] of pending) {if(e.type==='checkbox')e.checked=field.value;else e.value=field.value;e.dispatchEvent(new Event('input',{bubbles:true}));e.dispatchEvent(new Event('change',{bubbles:true}));}
    return '已恢复输入，尚未提交；请核对对象、现行规则后由本人提交';
  }
  return {capture,restore};
})()
