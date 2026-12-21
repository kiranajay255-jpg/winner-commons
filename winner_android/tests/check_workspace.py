"""Private-workspace UI tests. Fake native bridge, synthetic content, no model requests."""
from pathlib import Path
import sys
from playwright.sync_api import sync_playwright

url=(Path(__file__).resolve().parents[1]/'app/src/main/assets/campus.html').as_uri()
with sync_playwright() as pw:
    browser=pw.chromium.launch(channel='msedge',headless=True)
    p=browser.new_page(viewport=dict(width=390,height=844))
    p.set_default_timeout(3000)
    errors=[]
    p.on('pageerror',lambda e:errors.append(str(e)))
    p.add_init_script("""window.Campus={
      read:()=>localStorage.data||'',save:s=>{localStorage.data=s;return true},
      personal:()=>JSON.stringify([{title:'提交作业',project:'材料'}]),searchTerm:()=>'',
      network:()=>JSON.stringify({ips:['192.168.1.5'],paired:true}),slot:n=>JSON.stringify({paired:n===0,pending:n===0}),
      schedule:(...x)=>{window.job=x;return true},stopJobs:()=>window.stopped=true,
      discover:()=>onNearby('192.168.1.7'),invitation:()=>'',incoming:()=>JSON.stringify({kind:'cards',rows:''}),
      stopTransfer:()=>{},exit:()=>{}};
      window.Win={provider:()=>'示例模型',ask:t=>window.sent=t,photo:x=>window.camera=x,
          archive:x=>window.action=x,configure:()=>{}}""")
    p.goto(url)
    ev=p.evaluate
    def click(name):p.get_by_text(name,exact=True).first.click()
    def shot(name):
        if len(sys.argv)>1:p.screenshot(path=str(Path(sys.argv[1])/(name+'.png')))
    ev("""commit(b=>{
      b.docs.push({id:key(),name:'设计思维',text:'原型：用于验证设计设想的模型。用户访谈：收集使用者反馈。可用性：操作是否便捷。',page:0,course:''});
      b.notes.push({id:key(),name:'个人记录',body:'原型不公开段落',history:[],tags:'未分享',meeting:false,ver:1,time:today()})
    },()=>workspace())""")
    shot("workspace")
    p.get_by_label("搜索或提问").fill('原型')
    click('本机搜索')
    assert ev("!window.sent&&findLocal('提交作业')[0].type==='计划'")
    p.locator("select").select_option(index=1)
    click('预览模型请求')
    assert ev("sent.includes('设计思维')&&!sent.includes('不公开段落')")
    ev("onModelState('waiting','text');onAnswer('stale','expired')")
    assert p.get_by_text('小 Win 正在回答…').count()
    ev("onAnswer('示例 [9]')")
    assert p.get_by_text('引用缺失',exact=False).count()
    ev("onAnswer('示例回答 [1] <img src=x>')")
    assert not p.locator('img').count()
    click('打开来源')
    click('生成导图')
    click('保存导图')
    assert p.locator('.tree details').count()==6
    shot('map')
    p.locator('.tree summary').first.click()
    assert not p.locator('.tree details').first.evaluate('el=>el.open')
    ev("workspace()")
    click('拍照制卡')
    click('拍摄讲义')
    assert ev("window.camera===true&&!book.docs[1]")
    ev("onScan('扩散：分子因浓度差产生的净迁移。')")
    click('存入书架并制卡')
    click('存为记忆卡')
    assert ev("book.cards.length===1&&book.docs.length===2")
    ev("wireless()")
    p.locator("select").nth(1).select_option("连接对方")
    click("自动发现等待端")
    assert p.locator("input").first.input_value()=='192.168.1.7'
    click("周期同步")
    click("确认")
    assert ev("job.join(',')==='schedule,false,true'")
    click("设备 2")
    assert not p.get_by_text('后台同步',exact=True).count()
    ev("""window.batch=JSON.stringify([{id:'test007',clock:{phone001:1},event:null}]);
     window.ackCount=0;Campus.ack=()=>{ackCount++;return true};
     window.realSave=Campus.save;Campus.save=()=>false;preview(JSON.parse(batch),true,Campus.ack)""")
    click("确认合并")
    assert ev("ackCount===0&&!book.cardVersions.test007")
    ev("Campus.save=realSave;preview(JSON.parse(batch),true,Campus.ack)")
    click("确认合并")
    assert ev("ackCount===1&&book.cardVersions.test007.phone001===1")
    ev("preview(JSON.parse(batch),true,Campus.ack)")
    click("确认已读")
    assert ev("ackCount===2")
    ev("backupPage()")
    assert ev("""['links','clocks','cardVersions','votes'].every(k=>{
      try{checkArchive(JSON.stringify({...book,[k]:{bad:42}}));return false}catch{return true}
    })""")
    click("选择备份恢复")
    assert ev("action===false")
    ev("onRestore('bad')")
    assert ev("!window.stopped&&book.maps.length===1")
    ev("window.old=JSON.stringify(book);commit(b=>b.maps=[],backupPage);onRestore(old)")
    assert ev("book.maps.length===0&&!window.stopped")
    click("替换本机学习数据")
    click("确认")
    assert ev("stopped&&book.maps.length===1&&book.me!==JSON.parse(old).me")
    p.reload()
    assert ev("book.maps.length===1")
    ev("""window.mem='';Win.conversation=()=>mem;Win.remember=(old,s)=>{
       if(old!==mem)return false;mem=s;return true};
       Win.ask=(q,id)=>{window.sent=q;window.req=id};workspace('原型')""")
    click('预览模型请求')
    ev("onAnswer('第一轮内容',req);workspace('继续解释')")
    click('预览模型请求')
    assert ev("!sent.includes('第一轮内容')")
    p.get_by_text('附带最近 3 轮对话片段').click()
    click('预览模型请求')
    assert ev("sent.includes('第一轮内容')&&sent.includes('继续解释')")
    ev("onAnswer('第二轮',req)")
    assert ev("JSON.parse(mem).length===2")
    p.locator('.thread summary').click()
    click('清空本机对话')
    click('确认')
    assert ev("!mem")
    ev("""Campus.slot=()=>JSON.stringify({paired:true,role:'join'});
      Campus.locate=id=>window.lookup=id;Campus.transfer=(...args)=>window.exchange=args;
      activeSlot=0;wireless()""")
    click('一键同步 · 课表')
    ev("onNearby('192.168.1.7','wrong')")
    assert ev("!window.exchange")
    ev("onNearby('192.168.1.7',lookup)")
    assert ev("exchange[0]==='192.168.1.7'&&!exchange[1]&&exchange[3]==='schedule'")
    ev("onTransfer('','0');Campus.slot=()=>JSON.stringify({paired:true,role:'wait'});wireless()")
    click('一键同步 · 课表')
    assert ev("exchange[1]===true")
    ev("""onTransfer('','0');window.old=JSON.stringify(book);Campus.history=()=>'["0|2026-01-01"]';
       Campus.historyItem=(n,d)=>n===0&&d==='2026-01-01'?old:'';backupPage()""")
    click('预览 2026-01-01')
    assert p.get_by_text('核对备份',exact=True).count()
    click('取消')
    assert ev("book.maps.length===1")
    ev("""window.actions=[];Campus.addPlan=(...row)=>{actions.push(row);return '已加入个人计划'};
        actionDraft('明天下午3点开会')""")
    click('加入计划')
    assert ev('actions.length===0')
    click('确认')
    assert ev('actions.length===1&&actions[0][2]===shift(today(),1)')
    ev("actionDraft('明天下午3点开会')")
    click('编辑成日程')
    assert ev("document.querySelector('input[type=time]').value==='15:00'")
    ev("""Win.vault=()=>{};backupPage();onVault(JSON.stringify({vault:33,plans:[{title:'示例计划'}],log:[]}))""")
    assert p.get_by_text('示例计划',exact=True).count()
    click('另存待办')
    assert ev("actions.length===1")
    ev("""Campus.autoSync=k=>{window.chosenKind=k;return true};wireless()""")
    click('授权自动同步')
    assert ev("!window.chosenKind")
    click('确认')
    assert ev("chosenKind==='schedule'")
    ev("briefPage()")
    shot('brief')
    ev("""Campus.focusLog=()=>JSON.stringify(['东京','纽约','伦敦','悉尼','开罗'].map((arrival,i)=>({
       time:today().slice(0,4)+'-0'+(i+1)+'-15 15:00',arrival,category:i%2?'项目':'学习',bank:i===4?60000:1500000,target:1500000
    })));growth()""")
    assert ev("flightStats(JSON.parse(Campus.focusLog()),today().slice(0,4)).miles===1212")
    assert ev("document.querySelectorAll('.passport svg path[fill=none]').length===4")
    ev("document.querySelector('aside').hidden=true")
    shot('passport')
    click('记录贡献')
    for label,value in [('项目名称','读书会'),('本人交付','讲义'),('证明材料或位置','资料夹'),('其他成员承担的工作','组织')]:
        p.get_by_label(label).fill(value)
    click('保存贡献')
    assert ev("checkArchive(JSON.stringify(book)).contributions[0].work==='讲义'")
    assert ev("document.querySelectorAll('.boarding').length===4")
    ev("Win.report=s=>window.savedText=s;portfolio()")
    click('添加作品')
    p.get_by_label('名称',exact=True).fill('样品 <b>一</b>')
    p.get_by_label('本人贡献或获奖说明').fill('完成演示')
    click('保存作品')
    assert ev("checkArchive(JSON.stringify(book)).credentials.length===1&&!document.querySelector('.folioText').textContent")
    p.locator('.folioPick input').first.check()
    assert ev("!document.querySelector('.folioText').querySelector('b')")
    ev("window.scrollTo(0,0);document.querySelector('aside').hidden=true")
    shot('portfolio')
    click('保存作品集文本')
    p.locator('.folioPick input').last.check()
    click('确认')
    assert ev("typeof window.savedText==='undefined'")
    p.locator('.folioPick input').last.uncheck()
    click('保存作品集文本')
    click('确认')
    assert ev("savedText.includes('完成演示')&&!savedText.includes('资料夹')&&!savedText.includes('组织')")
    ev("Win.mergeRows=(v,s)=>{window.rows35=JSON.parse(s);return 'ok'};backupPage();onVault(JSON.stringify({vault:35,space:book,plans:[{title:'demo'}],log:[]}))")
    click('合并个人计划 · 1')
    click('确认')
    assert ev("rows35.length===1&&rows35[0].title==='demo'")
    ev("""window.row34={id:'new034',clock:{peer:1},event:{id:'new034',q:'新增',a:'答案',course:'',days:0,due:today(),reps:0,misses:0}};
       Campus.slot=n=>JSON.stringify({paired:n===1,pending:n===1,merge:'cards',role:'join'});
       Campus.incoming=()=>JSON.stringify({kind:'cards',rows:JSON.stringify(row34)});
       window.receipts=0;Campus.ack=()=>{receipts++;return true};
       Campus.receive=()=>false;acceptNewBatches()""")
    assert ev("receipts===0&&!book.cardVersions.new034")
    ev("Campus.receive=(n,k,r,v)=>n===1&&k==='cards'&&Campus.save(v);acceptNewBatches()")
    assert ev("receipts===1&&book.cards.some(c=>c.id==='new034')")
    ev("row34.clock.peer=2;row34.event.q='更新';acceptNewBatches();row34.event=null;acceptNewBatches();inboxHub()")
    assert ev("receipts===1&&book.cards.find(c=>c.id==='new034').q==='新增'")
    assert p.get_by_text('1 项删除',exact=False).count()
    for w in (320,390,430,840):
        p.set_viewport_size(dict(width=w,height=740))
        for mode in ("workspace('原型')","mapView(book.maps[0])","scanPage()","backupPage()","wireless()","briefPage()","actionDraft('会议')","growth()","inboxHub()"):
            ev(mode)
            assert ev("document.documentElement.scrollWidth<=innerWidth"),(w,mode)
    assert not errors,errors
    browser.close()
    print('Workspace search, citations, OCR review, maps, sync controls, restore and layouts passed')
