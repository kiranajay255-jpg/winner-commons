"""Offline study and two isolated devices. Run with Playwright + Edge."""
import sys
from pathlib import Path
from playwright.sync_api import sync_playwright

url = (Path(__file__).resolve().parents[1]/'app/src/main/assets/campus.html').as_uri()
with sync_playwright() as pw:
    browser = pw.chromium.launch(channel='msedge', headless=True)
    errors = []

    def device():
        p = browser.new_page(viewport=dict(width=390, height=844))
        p.set_default_timeout(4000)
        p.on('pageerror',lambda e: errors.append(str(e)))
        p.add_init_script("""window.Campus={
          read:()=>localStorage.book||'',save:s=>{localStorage.book=s;return true},
          addPlan:()=>'',exit:()=>{}}""")
        p.goto(url)
        return p

    a,b=device(),device()
    ev=a.evaluate
    def click(name):
        a.get_by_text(name,exact=True).first.click()

    ev("""localStorage.book=JSON.stringify({me:key(),events:[{name:'创新方法',id:key(),kind:'课程',date:today(),
     begin:'09:00',finish:'10:00',place:'教室',rule:'每周',skip:[],end:shift(today(),60)}],
     notes:[{id:key(),name:'复习纲要',body:'仅本机答案',meeting:false,tags:'笔记',history:[],ver:1,time:today()}],votes:{}})""")
    a.reload()
    click('课程资料')
    a.locator('select').select_option(index=1)
    click('关联资料')
    click('提炼成卡')
    click('保存卡片')
    assert ev("book.cards[0].course===book.events[0].id && book.cards[0].note===book.notes[0].id")
    click('知识图谱')
    assert a.locator('.node').count()==2
    click('返回学习中心')
    click('开始复习')
    assert '仅本机答案' not in a.locator('body').inner_text()
    click('显示答案')
    click('记得 · 2 天')
    a.reload()
    assert ev("book.practice[today()]===1&&queue().length===0&&queue(shift(today(),2)).length===1")
    assert ev("[0,1,2,3].map(i=>interval({days:10},i))")==[1,12,22,30]
    assert ev("interval({days:330},3)===365")
    ev("""commit(x=>{x.daily=2;
        for(const q of ['如何验证一个想法？','如何设计对照实验？','怎样记录证据？'])
          x.cards.push({...x.cards[0],id:key(),q,due:today(),days:0,reps:0});
        x.cards[2].misses=3;x.cards[3].due=shift(today(),-1);
        for(let i=1;i<84;i++)if(i%4)x.practice[shift(today(),-i)]=i%21;
    });study()""")
    assert ev("queue()[0].id===book.cards[3].id&&queue()[1].id===book.cards[2].id")
    assert a.locator('.heat button').count()==84
    assert '顺延 2' in a.locator('details').filter(has_text='调整每日目标').text_content()
    if len(sys.argv)>1:
        a.screenshot(path=sys.argv[1])
    for width in (320,390,430,840):
        a.set_viewport_size(dict(width=width,height=740))
        for mode in ('study()','graph()','catalog()','syncPage()','cardForm()','recall(queue()[0])'):
            ev(mode)
            assert ev('document.documentElement.scrollWidth<=innerWidth'),(width,mode)
    ev("commit(x=>x.daily=8);recall(queue()[0]);rate(queue()[0].id,0)")
    assert a.locator('main h1').inner_text()=='主动回忆'
    assert ev("book.practice[today()]===2")
    ev("tab=0;render()")
    click('课表同步')
    click('生成加密包')
    a.locator('textarea[readonly]').first.wait_for()
    bundle=[x.input_value() for x in a.locator('textarea[readonly]').all()]
    assert len(bundle)==2 and '创新方法' not in bundle[0]
    assert ev("!JSON.stringify(packSchedule()).includes('仅本机答案')")
    for bad in [[bundle[0],bundle[1][4:]+bundle[1][:4]],[bundle[0][:27]+'!!'+bundle[0][29:],bundle[1]]]:
        assert b.evaluate("async v=>{try{await unseal(...v);return false}catch{return true}}",bad)
    b.evaluate("syncPage()")
    b.locator('textarea').fill(bundle[0])
    b.locator('input').fill(bundle[1])
    b.get_by_text('预览差异',exact=True).click()
    b.get_by_text('确认合并',exact=True).click()
    b.reload()
    assert b.evaluate("book.events.length===1&&!book.cards.length&&!book.notes.length")
    assert b.evaluate("async v=>changes(await unseal(...v)).length===0",bundle)
    b.evaluate("commit(x=>{x.events[0].name='调整';x.events.push({...x.events[0],id:key(),name:'独立'})})")
    ev("commit(x=>x.events[0].name='本机修改')")
    ev("rows=>preview(rows)",b.evaluate("packSchedule()"))
    click('确认合并')
    assert ev("book.events.length===1")
    a.locator('select').select_option('保留本机')
    click('确认合并')
    assert ev("book.events.length===2&&book.events[0].name==='本机修改'")
    b.evaluate("rows=>mergeSchedule(changes(rows))",ev("packSchedule()"))
    assert b.evaluate("book.events.some(x=>x.name==='本机修改')")
    ev("commit(x=>x.events.shift())")
    b.evaluate("rows=>mergeSchedule(changes(rows))",ev("packSchedule()"))
    assert b.evaluate("book.events.length===1&&book.events[0].name==='独立'")
    assert b.evaluate("async v=>changes(await unseal(...v)).length===0",bundle)
    assert ev("""()=>{let rows=packSchedule();rows.find(x=>x.event).event.extra='x';
        try{changes(rows);return false}catch{return true}}""")
    assert not errors,errors
    browser.close()
    print('Study, legacy data, graph, four widths and two-way encrypted merge passed')
