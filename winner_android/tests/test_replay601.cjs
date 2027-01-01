// Two independent in-memory workspaces. Exercise production merge code, not radio transport.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const read=n=>fs.readFileSync(path.join(__dirname,'../app/src/main/assets',n+'.js'),'utf8');
const c=read('campus');
function peer(me){
 const book={me,events:[],cards:[],clocks:{},cardVersions:{}};
 const bridge=Function('book','copy','commit','render','flash',c.slice(c.indexOf('const pad='),c.indexOf('const key='))+
 'let tab=0;'+read('schedule-sync')+read('wireless')+';return {changes,mergeSchedule,packCards,packSchedule,track,trackCards}');
 const api=bridge(book,structuredClone,(change,after)=>{change(book);after()},()=>{},()=>{});
 return {book,...api,edit(fn){const before=structuredClone(book);fn(book);api.track(book,before);api.trackCards(book,before)}};
}
const a=peer('one'),b=peer('two');
const send=(from,to,cards=false)=>to.changes(structuredClone(cards?from.packCards():from.packSchedule()),cards);
a.edit(x=>{
 x.events.push({id:'evt',name:'Review',date:'2027-01-01',end:'2027-01-01',kind:'个人',begin:'10:00',finish:'10:25',place:'',rule:'单次',skip:[]});
 x.cards.push({id:'abc',q:'How?',a:'Practice',due:'2027-01-01',days:0,misses:0,reps:0,note:'local-note',doc:'local-doc'});
});
assert.ok(!JSON.stringify(a.packCards()).includes('local-'));
for(const cards of [false,true]){
 b.mergeSchedule(send(a,b,cards),cards);
 assert.deepEqual(send(b,a,cards),[]);
}
a.edit(x=>{x.events[0].name='A';x.cards[0].a='A'});
b.edit(x=>{x.events=[];x.cards[0].a='B'});
for(const cards of [false,true]){
 const list=send(b,a,cards);
 assert.equal(list.length,1);assert.equal(list[0].conflict,true);
 let ack=0;
 a.mergeSchedule(list,cards,()=>++ack);
 assert.equal(ack,0);
 list[0].choice=cards?'接收':'保留本机';
 a.mergeSchedule(list,cards,()=>++ack);assert.equal(ack,1);
 const back=send(a,b,cards);
 assert.equal(back[0].conflict,false);b.mergeSchedule(back,cards);
 assert.deepEqual(send(a,b,cards),[]);assert.deepEqual(send(b,a,cards),[]);
}
assert.equal(b.book.events[0].name,'A');
assert.equal(a.book.cards[0].a,'B');
assert.equal(a.book.cards[0].note,'local-note');assert.equal(a.book.cards[0].doc,'local-doc');
a.edit(x=>x.events=[]);
b.mergeSchedule(send(a,b));assert.equal(b.book.events.length,0);
const restarted=peer('two');Object.assign(restarted.book,structuredClone(b.book));
assert.deepEqual(send(restarted,a),[]);
assert.throws(()=>a.changes([{id:'evt',clock:{one:-1},event:null}]));
console.log('two-workspace conflicts, deletion, local references and replay OK');
