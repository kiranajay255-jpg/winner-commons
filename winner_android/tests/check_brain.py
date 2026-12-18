"""Synthetic local reading, exams and peer merges. Requires Playwright + Edge."""
import sys
from pathlib import Path
from playwright.sync_api import sync_playwright

url = (Path(__file__).resolve().parents[1]/'app/src/main/assets/campus.html').as_uri()
with sync_playwright() as pw:
    browser = pw.chromium.launch(channel='msedge', headless=True)
    errors=[]
    def device():
        p=browser.new_page(viewport=dict(width=390,height=844))
        p.set_default_timeout(3000)
        p.on('pageerror',lambda e:errors.append(str(e)))
        p.add_init_script("""window.Campus={
          read:()=>localStorage.book||'',save:s=>{localStorage.book=s;return true},
          stopTransfer:()=>{},network:()=>JSON.stringify({ips:[],paired:false}),
          invitation:()=>crypto.randomUUID().replaceAll('-','').repeat(2),
          transfer:(...args)=>window.args=args,choose:()=>{},exit:()=>{}}""")
        p.goto(url+'?tab=4')
        return p
    a,b=device(),device()
    ev=a.evaluate
    def click(s):a.get_by_text(s,exact=True).first.click()
    def screenshot(name):
        if len(sys.argv)>1:a.screenshot(path=str(Path(sys.argv[1])/(name+'.png')))
    click('课程书架')
    click('导入文件')
    ev("text=>onDocument('创新设计.pptx',text)",'原型：用于验证设计设想的模型。用户访谈：了解需求的交流方式。可用性：产品易于使用的程度。<img src=x>\n'+'重复材料。'*300)
    click('保存资料')
    click('阅读')
    click('下一页')
    assert ev("book.docs[0].page===1")
    a.reload()
    click('课程书架')
    click('阅读')
    click('上一页')
    assert not a.locator('img').count()
    click('本页出题')
    assert a.locator('article').count()>=3
    click('入库并测验')
    count=ev('book.cards.length')
    for i in range(count):
        q=a.locator('article h2').inner_text()
        ans=ev('q=>book.cards.find(x=>x.q===q).a',q)
        answers=a.locator('button.listItem').all_inner_texts()
        click(next(x for x in answers if x!=ans) if i==0 else ans)
    click('交卷并保存')
    assert ev('Object.keys(book.errors).length===1&&book.tests[0].correct===book.cards.length-1')
    click('错题本')
    click('重练错题')
    click('对照自评')
    click('已掌握')
    click('交卷并保存')
    click('成长档案')
    assert ev('book.tests.length===2&&!Object.keys(book.errors).length')
    screenshot('growth')
    click('返回学习中心')
    screenshot('home')
    click('知识图谱')
    assert a.locator('svg g').count()==4
    assert '用户访谈' in a.locator('svg').text_content()
    assert ev("prompts('<img src=x>').length===0")
    screenshot('graph')
    a.locator('svg g').nth(1).click()
    assert a.locator('svg g').count()==2
    ev('wireless()')
    a.locator('select').first.select_option('记忆卡')
    click('开始同步')
    assert ev("args[3]==='cards'&&!args[5].includes('创新设计.pptx')&&!args[5].includes('重复材料。重复材料。')")
    packet=ev('packCards()')
    b.evaluate('rows=>preview(rows,true)',packet)
    b.get_by_text('确认合并',exact=True).click()
    assert b.evaluate('book.cards.length===Object.keys(book.cardVersions).length&&!book.docs.length&&!book.tests.length')
    assert b.evaluate('rows=>!changes(rows,true).length',packet)
    b.evaluate("commit(x=>x.cards[0].a='new answer')")
    ev("commit(x=>x.cards[0].a='local answer')")
    assert ev('rows=>changes(rows,true)[0].conflict',b.evaluate('packCards()'))
    ev('rows=>preview(rows,true)',b.evaluate('packCards()'))
    a.locator('select').select_option('接收')
    click('确认合并')
    assert ev("book.cards.some(c=>c.a==='new answer'&&c.doc)")
    ev("commit(x=>x.cards.pop())")
    b.evaluate("rows=>mergeSchedule(changes(rows,true),true)",ev("packCards()"))
    assert b.evaluate("book.cards.length")==count-1
    assert not b.evaluate("rows=>changes(rows,true).length",packet)
    assert ev("()=>{const r=packCards();r.find(x=>x.event).event.days=-1;try{cardRows(r);return false}catch{return true}}")
    for width in (320,390,430,840):
        a.set_viewport_size(dict(width=width,height=740))
        for mode in ('study()','graph()','shelf()','growth()','reader(book.docs[0])','wireless()','examSetup()','mistakes()'):
            ev(mode)
            assert ev('document.documentElement.scrollWidth<=innerWidth'),(width,mode)
    assert not errors,errors
    browser.close()
    print('Reading, question review, mistakes, growth, graph, card sync and four widths passed')
