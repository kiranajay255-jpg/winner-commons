'use strict';
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict'),path=require('node:path');
const source=fs.readFileSync(path.join(__dirname,'../app/src/main/assets/native/platform-drafts.js'),'utf8');
let token='member-token',title='积分增减申请',revision='revision-1',submitted=0,cases=0;
function field(id,value,type='text',visible=true){return {id,value,type,tagName:type==='select-one'?'SELECT':'INPUT',disabled:false,getClientRects:()=>visible?[{}]:[],dispatchEvent:()=>{},options:[]};}
let fields=[field('gov-reason','test reason')],skill=field('skillChatInput','private other panel','textarea',false);
const document={querySelectorAll:()=>fields,getElementById:id=>id==='skillChatInput'?skill:id==='skillSelector'?{value:revision}:null,querySelector:()=>({textContent:title})};
const api=vm.runInNewContext(source,{document,localStorage:{getItem:()=>token},location:{pathname:'/'},Date,Event:function(){},submit:()=>submitted++});
function check(name,fn){try{fn();cases++;}catch(e){throw Error(name+': '+e.message);}}
const saved=api.capture(token);
check('capture only visible governance input',()=>{const d=JSON.parse(saved);assert.equal(d.schema,2);assert.equal(d.fields.length,1);assert.equal(d.fields[0].id,'gov-reason');});
check('restore matches context',()=>{fields[0].value='changed';assert.match(api.restore(token,saved),/已恢复/);assert.equal(fields[0].value,'test reason');});
check('title mismatch writes nothing',()=>{title='商品编辑';fields[0].value='keep';assert.match(api.restore(token,saved),/不匹配/);assert.equal(fields[0].value,'keep');title='积分增减申请';});
check('account change rejected',()=>{token='other';assert.match(api.restore('member-token',saved),/账号已变化/);assert.throws(()=>api.capture('member-token'));token='member-token';});
check('hidden and disabled controls excluded',()=>{fields[0].disabled=true;assert.throws(()=>api.capture(token));fields[0].disabled=false;});
check('schema mismatch rejected',()=>assert.match(api.restore(token,JSON.stringify({...JSON.parse(saved),schema:1})),/不匹配/));
check('all fields validate before writing',()=>{fields=[field('gov-reason','keep'),field('gov-count','3')];const d=JSON.parse(api.capture(token));d.fields[0].value='changed';d.fields[1].type='password';assert.match(api.restore(token,JSON.stringify(d)),/异常/);assert.equal(fields[0].value,'keep');});
check('removed select option rejected',()=>{const select=field('gov-rule','rule-old','select-one');select.options=[{value:'rule-old'}];fields=[select];const d=api.capture(token);select.options=[{value:'rule-new'}];assert.match(api.restore(token,d),/选项已失效/);});
check('skill draft requires chosen revision',()=>{fields=[];skill=field('skillChatInput','material','textarea');revision='';assert.throws(()=>api.capture(token));revision='revision-1';});
check('skill revision mismatch rejected',()=>{const d=api.capture(token);revision='revision-2';assert.match(api.restore(token,d),/不匹配/);});
check('never submits',()=>assert.equal(submitted,0));
console.log(JSON.stringify({passed:true,cases,scope:'actual bundled platform draft scripts'}));
