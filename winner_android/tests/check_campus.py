"""Run with Python, Playwright and Edge. All data is synthetic."""
from pathlib import Path
import sys
from playwright.sync_api import sync_playwright

url = (Path(__file__).resolve().parents[1]/'app/src/main/assets/campus.html').as_uri()
with sync_playwright() as pw:
    browser = pw.chromium.launch(channel='msedge', headless=True)
    p = browser.new_page(viewport=dict(width=390, height=844))
    p.set_default_timeout(3000)
    errors = []
    p.on("pageerror", lambda e: errors.append(str(e)))
    p.add_init_script("""window.plans={};window.Campus={
      read:()=>localStorage.book||'',save:s=>{localStorage.book=s;return true},
      addPlan:(k,...args)=>{plans[k]=args;return 'OK'},exit:()=>{}}""")
    p.goto(url)
    ev = p.evaluate

    def click(name):
        p.get_by_text(name, exact=True).first.click()

    def fill(label, value):
        p.get_by_label(label, exact=True).fill(value)

    assert ev("""()=>{let e={date:'2028-01-31',end:'2028-04-30',rule:'每月',skip:[]};
      return !happens(e,'2028-02-29')&&happens(e,'2028-03-31')&&!happens(e,'2028-05-31')
        &&happens({...e,rule:'双周'},'2028-02-07')&&!happens({...e,rule:'单周'},'2028-02-07')
        &&happens({...e,rule:'每天'},'2028-02-29')&&!valid('2027-02-29')}""")
    ev("day=chosen=shift(today(),7);render()")
    click('＋ 新建安排')
    assert not p.get_by_label('重复至').is_visible()
    fill('名称','创新方法与实践')
    fill('地点或备注','研讨室 B')
    p.locator('select').last.select_option('每周')
    click('保存安排')
    assert ev("occurrences(shift(day,7)).length===1&&!available(day)[2]&&available(day)[5]")
    if len(sys.argv)>1:
        p.screenshot(path=sys.argv[1])
    click('仅改本次')
    fill('名称','课程调换')
    click('保存安排')
    assert ev("occurrences(day).length===1&&occurrences(shift(day,7))[0].name==='创新方法与实践'")
    click('下周 ›')
    click('跳过本次')
    click('确认')
    assert ev("!occurrences(day).length&&occurrences(shift(day,7)).length===1")
    click('约时间')
    assert p.get_by_text('09:00',exact=True).is_disabled()
    assert not p.locator('input[readonly]').is_visible()
    click('08:00')
    click('08:30')
    click('保存并生成空闲码')
    code=p.locator('input[readonly]').input_value()
    assert len(code.split('.'))==4 and '课程' not in code and '研讨室' not in code
    for voter in ['member','member','another']:
        fill('粘贴成员空闲码',code.replace(code.split('.')[2],voter))
        click('导入成员选择')
    assert ev("Object.keys(book.votes[chosen]).length===3&&rank(['110','111'].map(x=>x.padEnd(28,'0')),2)[0].n===2")
    click('安排会议')
    click('保存安排')
    assert ev("occurrences(day)[0].kind==='会议'")
    click('笔记')
    click('＋ 新建笔记')
    fill('标题','读书卡')
    fill('正文','<img src=x onerror=alert(1)>')
    click('保存版本')
    assert not p.locator('img').count()
    click('编辑')
    fill('正文','新稿')
    click('保存版本')
    p.locator('summary').click()
    click('恢复为新版本')
    click('保存版本')
    assert ev("book.notes[0].ver===3&&book.notes[0].body.startsWith('<img')")
    click('纪要')
    click('＋ 新建纪要')
    fill('标题','小组会')
    click('插入纪要模板')
    p.locator('select').select_option(index=1)
    click('保存版本')
    assert ev("!Object.keys(plans).length")
    click('确认加入个人计划')
    assert ev("Object.values(plans)[0][0].includes('小林')")
    click('关联 · 读书卡')
    click('引用本文 · 小组会')
    p.reload()
    assert ev("book.notes.length===2")
    for width in (320,390,430,840):
        p.set_viewport_size(dict(width=width,height=790))
        for i in range(4):
            ev(f"tab={i};render()")
            assert ev("document.documentElement.scrollWidth<=innerWidth"), (width,i)
    ev("Campus.save=()=>false;commit(b=>b.notes=[])")
    assert ev("book.notes.length===2")
    assert not errors, errors
    print('Campus scheduling, votes, links, versions, review and layouts passed')
    browser.close()
