(function(root){'use strict';
const gcd=(a,b)=>b?gcd(b,a%b):Math.abs(a), frac=(a,b=1)=>{if(!b)throw Error('除数不能为0');if(b<0){a=-a;b=-b;}const g=gcd(a,b)||1;return [a/g,b/g];};
function op(a,b,c){return c==='+'?frac(a[0]*b[1]+b[0]*a[1],a[1]*b[1]):c==='-'?frac(a[0]*b[1]-b[0]*a[1],a[1]*b[1]):c==='*'?frac(a[0]*b[0],a[1]*b[1]):frac(a[0]*b[1],a[1]*b[0]);}
function calculate(text,numbers){
 if(typeof text!=='string'||text.length>100||/[^\d+*/()\s-]/.test(text))throw Error('只支持整数、四则运算和括号');
 const tokens=text.match(/\d+|[+*/()-]/g)||[],used=tokens.filter(x=>/^\d+$/.test(x)).map(Number).sort((a,b)=>a-b);
 if(JSON.stringify(used)!==JSON.stringify([...numbers].sort((a,b)=>a-b)))throw Error('请将给出的四个数字各用一次');
 let i=0,depth=0;
 function atom(){if(++depth>16)throw Error('括号过深');let v;if(tokens[i]==='('){i++;v=expr();if(tokens[i++]!==')')throw Error('括号不匹配');}else if(/^\d+$/.test(tokens[i]||'')){v=frac(Number(tokens[i++]));}else throw Error('表达式不完整');depth--;return v;}
 function term(){let v=atom();while(tokens[i]==='*'||tokens[i]==='/'){const c=tokens[i++];v=op(v,atom(),c);}return v;}
 function expr(){let v=term();while(tokens[i]==='+'||tokens[i]==='-'){const c=tokens[i++];v=op(v,term(),c);}return v;}
 const result=expr();if(i!==tokens.length)throw Error('请检查表达式');return result;
}
function solve(numbers){
 function search(list){if(list.length===1)return list[0].v[0]===24*list[0].v[1]?list[0].s:null;
  for(let i=0;i<list.length;i++)for(let j=0;j<list.length;j++){if(i===j)continue;const rest=list.filter((_,k)=>k!==i&&k!==j);for(const c of ['+','-','*','/']){try{const v=op(list[i].v,list[j].v,c),s='('+list[i].s+c+list[j].s+')',hit=search([...rest,{v,s}]);if(hit)return hit;}catch(e){}}}return null;}
 return search(numbers.map(x=>({v:frac(x),s:String(x)})));
}
function seeded(seed){let x=seed>>>0||1;return ()=>{x^=x<<13;x^=x>>>17;x^=x<<5;return (x>>>0)/4294967296;};}
function shuffle(items,random){const out=[...items];for(let i=out.length-1;i>0;i--){const j=Math.floor(random()*(i+1));[out[i],out[j]]=[out[j],out[i]];}return out;}
const puzzles=[[1,2,3,4],[3,3,8,8],[1,5,5,5],[2,2,6,6],[4,4,4,4],[1,3,4,6],[2,3,4,6],[1,2,7,8],[2,2,3,9],[1,4,5,6]];
function formatRemaining(ms){const seconds=Math.ceil(Math.max(0,ms)/1000);return String(Math.floor(seconds/60)).padStart(2,'0')+':'+String(seconds%60).padStart(2,'0');}
function makeGroups(names,count,seed){if(names.length<1||names.length>100||new Set(names).size!==names.length||names.some(x=>typeof x!=='string'||!x.trim()||x.length>40)||!Number.isInteger(count)||count<1||count>20||count>names.length)throw Error('名单或组数无效');const groups=Array.from({length:count},()=>[]);shuffle(names,seeded(seed)).forEach((n,i)=>groups[i%count].push(n));return groups;}
const api={calculate,solve,seeded,shuffle,puzzles,formatRemaining,makeGroups};if(typeof module!=='undefined')module.exports=api;
if(typeof document==='undefined')return;
const $=id=>document.getElementById(id),key='winner.local.workbench.v1';let state={schema:1,seed:1,expression:'',wins:0,reduce:false,memory:null,timer:1500000};
try{const old=JSON.parse(localStorage.getItem(key)||'null');if(old?.schema===1&&Number.isSafeInteger(old.seed)&&old.seed>0&&typeof old.expression==='string'&&old.expression.length<=100&&Number.isInteger(old.wins)&&old.wins>=0){state={...state,...old};}}catch(e){$('storageStatus').textContent='旧进度无法读取，已使用新局；可在底部明确清除旧记录。';}
let storageOk=true;
function persist(){try{localStorage.setItem(key,JSON.stringify(state));}catch(e){storageOk=false;$('storageStatus').textContent='进度未能保存，请勿把当前进度当作已保存；其他功能仍可用。';}}
function freshSeed(){const a=new Uint32Array(1);crypto.getRandomValues(a);return a[0]||1;}
if(state.seed===1){state.seed=freshSeed();persist();}
function numbers(){return puzzles[(state.seed>>>0)%puzzles.length];}
function show24(){ $('numbers').replaceChildren(...numbers().map(n=>{const x=document.createElement('span');x.textContent=n;return x;}));$('expression').value=state.expression;$('seed24').textContent=`题号 ${state.seed} · local-1 · 已解 ${state.wins} 题（仅本机个人记录）`;}
$('expression').addEventListener('input',()=>{state.expression=$('expression').value;persist();});
$('check24').onclick=()=>{try{const x=calculate($('expression').value,numbers());if(x[0]===24*x[1]){if(!state.solved){state.wins++;state.solved=true;persist();}$('result24').textContent='解出来了！每次只为自己前进一步。';show24();}else $('result24').textContent='结果为 '+x[0]+(x[1]===1?'':'/'+x[1])+'，再试试。';}catch(e){$('result24').textContent=e.message;}};
$('hint24').onclick=()=>{$('result24').textContent='一种解法：'+solve(numbers());};
$('new24').onclick=()=>{state.seed=freshSeed();state.expression='';state.solved=false;persist();$('result24').textContent='新的一题';show24();};
const shapes=['●','▲','◆','★','■','✚','☀','♥'];let flip=[],waiting=false,flipTimer=0;
function validMemory(m){return m&&Array.isArray(m.cards)&&m.cards.length===16&&shapes.every(x=>m.cards.filter(y=>y===x).length===2)&&Array.isArray(m.matched)&&m.matched.every(x=>Number.isInteger(x)&&x>=0&&x<16)&&new Set(m.matched).size===m.matched.length&&shapes.every(x=>m.matched.filter(i=>m.cards[i]===x).length%2===0)&&Number.isInteger(m.moves)&&m.moves>=0;}
function freshMemory(){clearTimeout(flipTimer);state.memory={cards:shuffle([...shapes,...shapes],seeded(freshSeed())),matched:[],moves:0};flip=[];waiting=false;persist();}
if(!validMemory(state.memory))freshMemory();
function showMemory(){const m=state.memory;const buttons=m.cards.map((symbol,index)=>{const b=document.createElement('button'),matched=m.matched.includes(index),visible=matched||flip.includes(index);b.type='button';b.textContent=visible?symbol:'?';b.setAttribute('aria-label',`第${index+1}张：${visible?symbol:'未翻开'}`);b.className=matched?'matched':'';b.disabled=matched;b.onclick=()=>{if(waiting||flip.includes(index))return;flip.push(index);if(flip.length===2){m.moves++;if(m.cards[flip[0]]===m.cards[flip[1]]){m.matched.push(...flip);flip=[];persist();}else{waiting=true;persist();flipTimer=setTimeout(()=>{flip=[];waiting=false;showMemory();},650);}}showMemory();};return b;});$('memoryBoard').replaceChildren(...buttons);$('memoryState').textContent=`配对 ${m.matched.length/2}/8 · 尝试 ${m.moves} 次`+(m.matched.length===16?' · 全部找到了！':'');}
$('newMemory').onclick=()=>{freshMemory();showMemory();};
let running=false,end=0,remaining=Number.isFinite(state.timer)&&state.timer>=0&&state.timer<=10800000?state.timer:1500000;
function clock(){if(running)remaining=Math.max(0,end-Date.now());$('clock').textContent=formatRemaining(remaining);if(running&&remaining===0){running=false;state.timer=0;persist();$('timerState').textContent='这一段专注完成了，休息一下。';}}
function pause(){if(running){remaining=Math.max(0,end-Date.now());running=false;state.timer=remaining;persist();$('timerState').textContent='已暂停并保留剩余时间';clock();}}
$('startTimer').onclick=()=>{if(running)pause();else if(remaining>0){running=true;end=Date.now()+remaining;$('timerState').textContent='专注中';}};
$('resetTimer').onclick=()=>{const m=Number($('minutes').value);if(!Number.isInteger(m)||m<1||m>180){$('timerState').textContent='请填写1至180的整数分钟';return;}running=false;remaining=m*60000;state.timer=remaining;persist();clock();$('timerState').textContent='已重置';};
document.addEventListener('visibilitychange',()=>{if(document.hidden)pause();});window.addEventListener('pagehide',pause);setInterval(clock,250);
$('makeGroups').onclick=()=>{const names=$('names').value.split(/\r?\n/).map(x=>x.trim()).filter(Boolean),count=Number($('groupCount').value),seed=freshSeed();let groups;try{groups=makeGroups(names,count,seed);}catch(e){$('groupResult').textContent='请提供1至100个不重复姓名（每个最多40字），组数不超过人数和20。';return;}$('groupResult').textContent=groups.map((g,i)=>`第${i+1}组：${g.join('、')}`).join('\n')+`\n本次随机种子：${seed} · Fisher-Yates/local-1\n名单仅留在当前页面，退出不保存。`;};
function preview(){const values=['T','U','N'].map(x=>Number($('factor'+x).value));$('pointPreview').textContent=values.every((x,i)=>Number.isInteger(x)&&x>=1&&x<=[6,4,4][i])?'预览 '+values.reduce((a,b)=>a*b,1)+' 分 · 需正式规则和表决，不会入账':'请填写T为1—6、U/N为1—4的整数';}for(const x of ['T','U','N'])$('factor'+x).oninput=preview;
function tab(name){pause();for(const n of ['24','memory','timer','groups','points'])$('panel'+n).hidden=n!==name;document.querySelectorAll('[data-tab]').forEach(b=>b.setAttribute('aria-selected',String(b.dataset.tab===name)));}document.querySelectorAll('[data-tab]').forEach(b=>b.onclick=()=>tab(b.dataset.tab));
$('reduceMotion').checked=!!state.reduce;document.body.classList.toggle('reduce',!!state.reduce);$('reduceMotion').onchange=()=>{state.reduce=$('reduceMotion').checked;document.body.classList.toggle('reduce',state.reduce);persist();};
$('clearProgress').onclick=()=>{if(confirm('清除游戏、计时和显示设置？不影响个人草稿、资料或主机业务。')){localStorage.removeItem(key);location.reload();}};
show24();showMemory();clock();preview();tab(new URLSearchParams(location.search).get('section')==='tools'?'timer':'24');
})(typeof window==='undefined'?globalThis:window);
