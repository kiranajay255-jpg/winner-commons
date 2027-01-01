const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const read=n=>fs.readFileSync(path.resolve(__dirname,'../app/src/main/assets/'+n+'.js'),'utf8');
const c=read('campus'),src=c.slice(c.indexOf('const pad='),c.indexOf('let day='))+read('blocks55');
const {divide55,fit55,stat55,movable55}=Function(src+';return {divide55,fit55,stat55,movable55}')();
for(let t=1;t<=720;t++){
 const parts=divide55(t,45);
 assert.equal(parts.reduce((s,n)=>s+n,0),t);
 assert.ok(Math.max(...parts)<=45&&Math.max(...parts)-Math.min(...parts)<=1)
}
const opts={days:['a','b'],parts:[45,45],busy:()=>[{begin:'09:00',finish:'10:00'}],curve:[1,5,2,2,2,2],rest:5,mode:'energy',earliest:()=>360};
assert.deepEqual(fit55(opts).map(e=>e.begin),['10:05','10:55']);
assert.deepEqual(fit55({...opts,mode:'early'}).map(e=>e.begin),['06:00','06:50']);
assert.deepEqual(fit55({...opts,earliest:()=>1335}).map(e=>e.date),['a','b']);
assert.equal(fit55({...opts,earliest:()=>1360}).length,0);
assert.equal(movable55({kind:'个人',rule:'每周'}),false);
assert.equal(movable55({kind:'个人',rule:'单次',source52:true}),false);
assert.match(stat55(25,1625),/多 2分5秒/);
assert.match(stat55(25,1400),/少 1分40秒/);
console.log('Time blocks: duration, buffer, energy, spillover, fixed appointments and elapsed time passed');
