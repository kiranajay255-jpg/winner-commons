const fs=require('node:fs'),assert=require('node:assert/strict'),path=require('node:path');
const read=n=>fs.readFileSync(path.join(__dirname,'../app/src/main/assets/'+n+'.js'),'utf8');
const c=read('campus');
const {weeks57,decode57,expand57,reverse57,common57}=Function(c.slice(c.indexOf('const pad='),c.indexOf('let day='))+c.slice(c.indexOf('function rank('),c.indexOf('function match('))+read('blocks55')+read('school57')+';return {weeks57,decode57,expand57,reverse57,common57}')();
const bells='08:00-08:45,08:50-09:35,09:55-10:40,10:45-11:30,13:00-13:45,13:50-14:35,14:55-15:40,15:45-16:30,18:00-18:45,18:50-19:35,19:40-20:25';
const row='1\t示例课程\tTEST01\t1\t2\t2-8周(双),11周\t示例教室\t2.5';
const data='2026-2027学年第2学期\n'+row+'\n'+row;
const parse=raw=>decode57(raw,'2027-03-01',bells);
assert.deepEqual(weeks57('3-8周(单),8周'),[3,5,7,8]);
assert.equal(parse(data).courses.length,1);
assert.equal(expand57(parse(data)).length,5);
assert.equal(expand57(parse(data))[0].date,'2027-03-08');
assert.throws(()=>parse(data.replace('2-8周','0-9周')));
assert.throws(()=>decode57(data,'2027-03-02',bells));
assert.deepEqual(common57(['1110','0111','0110'].map(x=>x.padEnd(28,'0')),2),[{i:1,n:3}]);
assert.deepEqual(reverse57({date:'2027-03-06'},2,45,d=>d.endsWith('05')?[{begin:'08:00',finish:'23:00'}]:[],'2027-03-01',500).map(x=>x.date),['2027-03-03','2027-03-04']);
assert.deepEqual(common57(['1110'],2),[]);
if(process.argv.includes('--stdin')){
 const raw=fs.readFileSync(0,'utf8');const s=decode57(raw,raw.slice(0,4)+'-09-02',bells);console.log('actual counts only',s.rules.length,s.courses.length,expand57(s).length);
}
console.log('PASS weeks, duplicate, first Monday, common free time, exam plan');
