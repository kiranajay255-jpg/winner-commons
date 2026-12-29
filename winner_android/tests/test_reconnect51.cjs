const fs=require("node:fs"),vm=require("node:vm"),assert=require("node:assert/strict");
const source=fs.readFileSync(require("node:path").join(__dirname,"../../winner_agent_mvp/v2.0/connect48.js"),"utf8");
const handlers={},requests=[],timers=new Set(),seen=[];
const ctx={active:"test",root:true,serial:1,last:-1,controller:null,status:{},navigator:{onLine:true},
 document:{hidden:false},dlg:{open:false},room:{hidden:true},connect:{},
 window:{addEventListener:(event,fn)=>handlers[event]=fn},
 relay:()=>new Promise(resolve=>requests.push(resolve)),display:ev=>seen.push(ev),
 setTimeout:fn=>{timers.add(fn);return fn},clearTimeout:fn=>timers.delete(fn)};
vm.createContext(ctx);
vm.runInContext(source.slice(source.indexOf("let cycle="),source.indexOf('by("w48-compose").onsubmit'))+
 source.slice(source.indexOf('window.addEventListener("online"'),source.indexOf('window.addEventListener("storage"')),ctx);
(async()=>{
 handlers.online();assert.equal(requests.length,1);
 ctx.navigator.onLine=false;handlers.offline();assert.match(ctx.status.textContent,/离线/);
 ctx.navigator.onLine=true;handlers.online();assert.equal(requests.length,2);
 requests[0]({events:["stale"]});requests[1]({events:["new"]});
 await new Promise(setImmediate);
 assert.deepEqual(seen,["new"]);assert.equal(timers.size,1);
 assert.match(ctx.status.textContent,/收件箱/);
 ctx.document.hidden=true;ctx.reconnect();assert.equal(timers.size,0);
 ctx.document.hidden=false;ctx.reconnect();ctx.serial++;
 requests[2]({events:["previous session"]});await new Promise(setImmediate);
 assert.deepEqual(seen,["new"]);assert.equal(timers.size,0);
 console.log("Reconnect51 OK");
})().catch(e=>{console.error(e);process.exitCode=1});
