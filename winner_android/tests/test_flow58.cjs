const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const read=n=>fs.readFileSync(path.join(__dirname,'../app/src/main/assets',n+'.js'),'utf8');
const c=read('campus');
const {lines58,cascade58,load58}=Function(c.slice(c.indexOf('const pad='),c.indexOf('let day='))+read('inbox54')+read('flow58')+';return {lines58,cascade58,load58}')();
const day='2027-01-10';
const extracted=lines58('行动项：整理路演材料，负责人：小林，截止：2027-01-15\n@小周 明天 写报告 45分钟\n小陈负责校对，截止明天\n讨论：预算\n小陈负责校对，截止明天',day);
assert.deepEqual(extracted.map(x=>[x.name,x.owner,x.due,x.minutes]),[['整理路演材料','小林','2027-01-15',30],['写报告','小周','2027-01-11',45],['校对','小陈','2027-01-11',30]]);
const rows=['a','b','c'].map((id,i)=>({id,deps:i?['abc'[i-1]]:[],done:false,owner:'甲',minutes:30,due:day}));
const moved=cascade58(rows,{...rows[0],due:'2027-01-14'});
assert.ok(moved.every(t=>t.due==='2027-01-14'));
assert.equal(rows[2].due,day);
assert.throws(()=>cascade58(rows,{...rows[0],deps:['c']}),/循环/);
assert.throws(()=>cascade58(rows,{...rows[0],deps:['d']}),/缺少/);
assert.throws(()=>cascade58(rows,{...rows[2],done:true}),/先完成/);
assert.deepEqual(load58([...rows,{...rows[0],id:'d',due:''},{...rows[0],id:'e',due:'2027-01-17'}],day),[{name:'甲',minutes:90,count:5,blocked:2,late:0}]);
console.log('workflow 58 OK');
const root=path.join(__dirname,'../app/src/main');
const host=fs.readFileSync(path.join(root,'java/cn/winnerclub/assistant/pilot/CampusActivity.java'),'utf8');
const allow=host.match(/for\(String asset:new String\[\]\{([^}]+)\}/)[1];
const page=fs.readFileSync(path.join(root,'assets/campus.html'),'utf8');
for(const [,file] of page.matchAll(/(?:src|href)="([^"]+\.(?:js|css))"/g)){
 assert.ok(allow.includes('"'+file+'"'),file+' blocked by WebView');
 assert.ok(fs.existsSync(path.join(root,'assets',file)),file+' missing');
}
console.log('WebView assets OK');
