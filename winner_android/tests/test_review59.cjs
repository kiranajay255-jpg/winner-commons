const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const read=n=>fs.readFileSync(path.join(__dirname,'../app/src/main/assets',n+'.js'),'utf8');
const c=read('campus');
const {week59,pair59,goal59}=Function(c.slice(c.indexOf('const pad='),c.indexOf('let day='))+read('blocks55')+read('review59')+';return {week59,pair59,goal59}')();
const start='2026-12-28',end='2027-01-01',e={date:start,begin:'08:00',finish:'08:30',kind:'个人',rule:'单次'};
const b={events:[e,{...e,source52:true},{...e,date:'2027-01-02'}],practice:{[start]:4,[end]:2,'2027-01-02':9},work58:[{done:true,ended:start},{done:false,ended:end}],ideas59:[{date:end}]};
const r={title:'A',time:end+' 09:30',bank:120000,target:90000};
const w=week59(b,[r,r,{...r,rest:true},{...r,time:'2026-12-27'}],start,end);
assert.deepEqual(w.values,[1,3,6,1]);
assert.equal(w.planned,30);
assert.equal(w.daily[4].ms,180000);
assert.equal(goal59(3,0),'未设目标');
assert.equal(goal59(3,4),'75% · 还差 1');
assert.equal(goal59(5,4),'125% · 已达成');
const nodes=['a','a','b'].map((domain,id)=>({domain,id}));
assert.deepEqual(pair59([],1),[]);
assert.equal(pair59(nodes.slice(0,2),0).length,1);
for(let i=0;i<12;i++){const [a,b]=pair59(nodes,i);assert.notEqual(a.domain,b.domain)}
console.log('review59 OK');
