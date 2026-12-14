const assert=require('node:assert/strict');
const core=require('../app/src/main/assets/offline/workbench.js');
let cases=0;function test(name,fn){fn();cases++;}
for(const numbers of core.puzzles)test('every shipped puzzle solvable '+numbers,()=>{const answer=core.solve(numbers);assert.ok(answer);const value=core.calculate(answer,numbers);assert.equal(value[0],24*value[1]);});
test('fractional solution exact',()=>assert.deepEqual(core.calculate('8/(3-8/3)',[3,3,8,8]),[24,1]));
test('no injected program',()=>assert.throws(()=>core.calculate('process.exit()',[1,2,3,4])));
test('no extra literal',()=>assert.throws(()=>core.calculate('24',[1,2,3,4])));
test('no reused numbers',()=>assert.throws(()=>core.calculate('6*4',[1,2,3,4])));
test('zero division rejected',()=>assert.throws(()=>core.calculate('(1+2)/(3-3)',[1,2,3,3])));
test('incomplete rejected',()=>assert.throws(()=>core.calculate('1+2+3+4)',[1,2,3,4])));
test('long input rejected',()=>assert.throws(()=>core.calculate('('.repeat(101),[1,2,3,4])));
test('seed repeatable and permutation complete',()=>{const a=core.shuffle([1,2,3,4,5],core.seeded(123)),b=core.shuffle([1,2,3,4,5],core.seeded(123));assert.deepEqual(a,b);assert.deepEqual(a.slice().sort(),[1,2,3,4,5]);});
test('groups balanced with no loss',()=>{const names=Array.from({length:31},(_,i)=>'n'+i),g=core.makeGroups(names,6,34);assert.equal(new Set(g.flat()).size,31);assert.ok(Math.max(...g.map(x=>x.length))-Math.min(...g.map(x=>x.length))<=1);assert.deepEqual(g,core.makeGroups(names,6,34));});
test('duplicate participants rejected',()=>assert.throws(()=>core.makeGroups(['a','a'],1,2)));
test('group count boundary',()=>assert.throws(()=>core.makeGroups(['a'],2,2)));
for(const [ms,want]of [[0,'00:00'],[1,'00:01'],[59999,'01:00'],[60000,'01:00'],[1499999,'25:00'],[10800000,'180:00']])test('timer '+ms,()=>assert.equal(core.formatRemaining(ms),want));
console.log(JSON.stringify({passed:true,cases,scope:'actual offline game solver, parser, shuffle and timer formatting'}));
