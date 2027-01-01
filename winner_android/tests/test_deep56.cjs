const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const source=n=>fs.readFileSync(path.resolve(__dirname,'../app/src/main/assets/'+n+'.js'),'utf8');
const study=source('study'),brain=source('brain'),deep=source('deep56');
const book={docs:[{id:'book1',text:'字'.repeat(1200)+'例子'}],refs56:{abc:{doc:'book1',quote:'例子',start:1200}}};
const {interval,source56,follow56,prompts}=Function('book','window',
 study.slice(study.indexOf('function interval'),study.indexOf('function queue'))+
 brain.slice(brain.indexOf('function prompts'),brain.indexOf('function generate'))+
 deep+';return {interval,source56,follow56,prompts}')(book,{});
const card={id:'abc',doc:'book1',days:0};
assert.equal(source56(card).page,1);
book.docs[0].text='另一篇文章';
assert.equal(source56(card),null);
book.docs=[];
assert.equal(source56(card),null);
assert.deepEqual([0,1,2,3].map(g=>interval(card,g)),[1,1,2,4]);
assert.equal(interval({...card,days:300},3),365);
assert.match(follow56('结论是什么','因为前提成立',0),/证据/);
assert.match(follow56('结论是什么','判断',1),/反例/);
assert.equal(prompts('动量是质量与速度的乘积。')[0].a,'质量与速度的乘积');
console.log('PASS source anchors, changed text, missing document, intervals, question prompts');
