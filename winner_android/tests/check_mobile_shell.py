"""Exercise the actual embedded menu with a synthetic user and isolated handlers."""
from pathlib import Path
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[2]
page_html = (ROOT/"winner_agent_mvp/v2.0/index.html").read_text("utf8")
nav = page_html.split('<div class="nav">', 1)[1].split('<div class="container">', 1)[0]
js = (ROOT/"winner_android/scripts/club.js").read_text("utf8")
js += "\n" + (ROOT/"winner_android/scripts/workflow.js").read_text("utf8")
css = (ROOT/"winner_android/scripts/club.css").read_text("utf8")
with sync_playwright() as pw:
    browser = pw.chromium.launch(channel="msedge", headless=True)
    page = browser.new_page()
    page.set_default_timeout(3200)
    errors=[]
    page.on("pageerror",lambda e:errors.append(str(e)))
    for width in [320,390,430,840]:
        page.set_viewport_size({"width":width,"height":800})
        for role in ["成员","社长"]:
            page.goto("about:blank")
            page.set_content("""<style>"""+css+"""</style><script>
                window.WinnerLocal={navigation:p=>window.seen=p,previewRecord:()=>window.item=mobileDesk.read(0),closeRecord:()=>window.item=null};
                var currentUser={role:'"""+role+"""'};
                function hasRole(r){return currentUser.role==='社长'}
                function switchPage(name){window.opened=name;document.querySelector('.page').id='page-'+name;}
                </script><script>"""+js+"""</script><div id="mainApp"><div class="nav">"""+nav+
                """<div class="page active" id="page-dashboard"></div></div>""")
            page.evaluate("mobileDesk.init('')")
            expected=page.evaluate("""Array.from(document.querySelectorAll('.nav-item')).filter(n=>!n.dataset.minRole||hasRole(n.dataset.minRole)).length""")
            page.evaluate('mobileDesk.select(-1)')
            assert page.locator('[data-route]').count()==expected
            assert page.locator('[data-route=audit]').count()==int(role=='社长')
            page.fill('.hub-picker input','商城')
            page.click('[data-route=governance]')
            assert page.evaluate('window.opened')=='governance'
            assert page.evaluate('mobileDesk.back()')
            assert page.evaluate('window.opened')=='dashboard'
            routes=[]
            for i in range(4):
                page.evaluate("n=>mobileDesk.select(n)",i)
                routes+=page.locator('[data-route]').evaluate_all("els=>els.map(e=>e.dataset.route)")
                assert page.evaluate("document.querySelector('.hub-picker').scrollWidth<=innerWidth")
            assert len(set(routes))==expected,(routes,expected)
            page.evaluate('mobileDesk.back()')
            page.evaluate("""()=>{
                const p=document.createElement('div');
                p.id='page-competitions';
                p.innerHTML='<button onclick="showCreateCompetitionModal()">添加比赛</button>';
                document.querySelector('#mainApp').append(p);
                window.canManageDomain=()=>currentUser.role==='社长';
                mobileDesk.init('', '添加比赛');
            }""")
            assert page.locator('.hub-picker input').input_value()=='添加比赛'
            assert page.get_by_text('＋ 添加比赛',exact=True).count()==int(role=='社长')
            page.evaluate("mobileDesk.back();document.querySelector('#page-competitions').remove()")
            # Reuse the embedded navigation with synthetic, permission-filtered rows.
            page.evaluate("""()=>{
                switchPage('members');
                document.querySelector('.page').innerHTML=
                '<button id="addMemberButton" onclick="window.added=true">添加成员</button>'+
                '<table><thead><tr><th>账号</th><th>姓名</th><th>操作</th></tr></thead><tbody id="membersTable">'+
                '<tr><td>01</td><td>一号</td><td><button onclick="window.changed=true">编辑</button></td></tr>'+
                '<tr hidden><td>02</td><td>隐藏项</td><td></td></tr>'+
                '<tr><td>03</td><td>三号</td><td></td></tr></tbody></table>';
            }""")
            if role=='社长':
                page.locator('.record-tools button').first.click()
                assert page.evaluate('item.title')=='一号'
                assert page.evaluate('item.count')==2
                assert page.evaluate('mobileDesk.read(1).title')=='三号'
                assert page.evaluate('mobileDesk.read(1)') is None
                assert not page.evaluate('window.changed||false')
                page.evaluate('mobileDesk.select(-1)')
                page.fill('.hub-picker input','隐藏项')
                assert '隐藏项' not in page.locator('.hub-picker article').inner_text()
                page.fill('.hub-picker input','三号')
                page.get_by_text('成员 · 三号',exact=True).click()
                assert page.evaluate('item.title')=='三号'
                page.evaluate('mobileDesk.select(-1)')
                page.get_by_text('＋ 添加成员',exact=True).click()
                assert page.evaluate('window.added')
                page.evaluate("document.querySelector('#membersTable').replaceChildren()")
                page.wait_for_function('window.item===null')
            else:
                page.evaluate('mobileDesk.select(-1)')
                page.fill('.hub-picker input','一号')
                assert '一号' not in page.locator('.hub-picker article').inner_text()
                assert page.evaluate('mobileDesk.read(0)') is None
                page.evaluate('mobileDesk.back()')
            page.evaluate("""()=>{
                switchPage('projects');
                document.querySelector('.page').innerHTML='<article class="v2-project-card" data-owner="待分配" data-progress="36"><h4>样例项目</h4></article>';
            }""")
            page.locator('h4').click()
            assert page.evaluate('item.title')=='样例项目'
            assert '负责人' in page.evaluate('item.tip')
            for route,kind in [('competitions','比赛'),('tasks','任务'),('decisions','决策')]:
                if route=='decisions' and role!='社长':
                    continue
                page.evaluate("""route=>{
                    switchPage(route);
                    document.querySelector('.page').innerHTML='<table><thead><tr><th>名称</th><th>状态</th></tr></thead><tbody id="'+route+'Table"><tr><td>样本</td><td>紧急</td></tr></tbody></table>';
                }""",route)
                page.locator('tbody td').first.click()
                assert page.evaluate('item.kind')==kind
                assert '预警' in page.evaluate('item.tip')
            page.evaluate("""()=>{
                switchPage('mentors');
                document.querySelector('.page').innerHTML='<div id="mentorGrid"><div class="card"><h3>测试导师</h3><p>科学</p></div></div>';
            }""")
            page.locator('#mentorGrid h3').click()
            assert page.evaluate('item.title')=='测试导师'
            page.evaluate("document.querySelector('#mainApp').style.display='none'")
            assert page.evaluate('mobileDesk.read(0)') is None
            assert page.locator('[data-route]').count()==0
            print(width,role,expected,"passed")
    assert not errors,errors
    browser.close()
