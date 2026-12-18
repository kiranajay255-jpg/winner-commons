"""Exercise the production workflow with synthetic data, never accessing a live library."""
from pathlib import Path
from playwright.sync_api import sync_playwright
import sys

root=Path(__file__).resolve().parents[2]
scripts=root/"winner_android/scripts"
source=(root/"winner_agent_mvp/v2.0/index.html").read_text("utf8")
nav=source.split('<div class="nav">',1)[1].split('<div class="container">',1)[0]
js="\n".join((scripts/k).read_text("utf8") for k in ("club.js","workflow.js"))
css=(scripts/"club.css").read_text("utf8")
with sync_playwright() as pw:
    browser=pw.chromium.launch(channel="msedge",headless=True)
    p=browser.new_page(viewport={"width":390,"height":844})
    errors=[]
    p.on("pageerror",lambda e:errors.append(str(e)))
    p.set_default_timeout(4000)
    p.set_content("""<style>body{margin:0;font:16px sans-serif}*{box-sizing:border-box}</style><style>"""+css+"""</style>
    <script>
    const marks=new Set();
    window.WinnerLocal={navigation:()=>{},cancelDraft:()=>{},writeDraft:s=>window.payload=JSON.parse(s),
      isMarked:r=>marks.has(r),markRecord:(r,b)=>b?marks.add(r):marks.delete(r)};
    var currentUser={username:'test',role:'社长'};
    function hasRole(){return currentUser.role==='社长'}
    const canManageDomain=hasRole;
    const now=new Date(),today=[now.getFullYear(),String(now.getMonth()+1).padStart(2,'0'),'12'].join('-');
    let calls=[];
    async function apiGet(path){
       calls.push(path);
       if(path.endsWith('/tasks'))return {data:[{name:'路演彩排',deadline:today,leader:'小夏',task_status:'进行中',id:42}]};
       if(path.endsWith('/competitions'))return {data:[{official_name:'校园创意赛',official_deadline:today,id:10}]};
       return {data:[]};
    }
    function showCreateProjectModal(){
       document.querySelector('#modalContainer').innerHTML='<div class="modal active" id="dynamicModal"><h3>新建项目</h3><div class="modal-body"><input id="newProjName"><input id="newProjLeader"><input id="secret" type="password"></div><div class="modal-footer"></div></div>';
    }
    </script><script>"""+js+"""</script><div id="mainApp"><div class="nav">"""+nav+"""
    <div id="page-projects" class="page active"><button onclick="showCreateProjectModal()">新建项目</button></div>
    </div><div id="modalContainer"></div>""")
    p.evaluate("mobileDesk.init('')")
    def click(name):
        p.get_by_role("button",name=name,exact=True).first.click()
    def show():
        p.evaluate("mobileDesk.select(-1)")
        click("工作流 · 跨模块搜索、日历与收藏")
        p.locator(".flow-row").first.wait_for()
    show()
    assert p.locator(".flow-row").count()==2
    click("收藏路演彩排")
    click("收藏")
    assert p.locator(".flow-row").count()==1
    click("任务板")
    assert "进行中" in p.inner_text(".flow")
    click("时间线")
    assert p.locator(".flow h3").count()==1
    click("日历")
    assert p.locator(".marked").count()==1
    for w in [320,390,430,840]:
        p.set_viewport_size({"width":w,"height":844})
        assert p.evaluate("document.querySelector('.hub-picker').scrollWidth<=innerWidth")
        if w==390 and len(sys.argv)>1:
            p.screenshot(path=sys.argv[1])
    p.fill(".flow input","新建项目 春季路演，负责人 小林")
    click("小 Win · 生成草稿")
    click("原生填写")
    assert p.evaluate("payload.fields.map(f=>f.value)")==["春季路演","小林"]
    assert p.evaluate("mobileDesk.applyDraft(payload.id,{newProjName:'夏季',newProjLeader:'林'})")
    assert p.input_value("#newProjName")=="夏季"
    assert not p.evaluate("mobileDesk.applyDraft(payload.id,{})")
    click("已回填 · 继续编辑")
    p.fill("#newProjName","更新")
    assert not p.evaluate("mobileDesk.applyDraft(payload.id,{newProjName:'旧',newProjLeader:'林'})")
    p.evaluate("document.querySelector('#modalContainer').replaceChildren();currentUser={username:'other',role:'成员'};calls=[]")
    show()
    assert not p.evaluate("calls.includes('/api/auth/users')")
    click("收藏")
    assert p.locator(".flow-row").count()==0
    p.fill(".flow input","新建项目 外部")
    click("小 Win · 生成草稿")
    assert "没有对应" in p.inner_text(".flow")
    # Exercise the actual handoff, including duplicates, invalid dates and logout.
    p.evaluate("""()=>{
        currentUser={username:'demo',role:'社长'};
        WinnerLocal.agendaReady=()=>window.ready=true;
        window.apiGet=async path=>{
            if(path.endsWith('tasks'))return {tasks:[
              {id:1,name:'排练',deadline:today},{id:1,name:'排练',deadline:today},
              {id:2,name:'已结束',task_status:'已完成'}]};
            if(path.endsWith('competitions'))return {data:[
              {id:1,name:'校赛',internal_deadline:'2027-02-28',school_deadline:'2027-03-01',official_deadline:'2027-03-01'},
              {id:2,name:'无日期',deadline:'2027-02-30'}]};
            throw Error('unavailable');
        };
        mobileDesk.select(0);
    }""")
    click("联合日程 · 比赛倒计时与专注")
    p.wait_for_function("window.ready")
    data=p.evaluate("mobileDesk.takeAgenda()")
    assert data["user"]=="demo" and len(data["rows"])==5
    assert len({r["ref"] for r in data["rows"]})==5
    assert data["rows"][-1]["due"]==""
    assert "项目" in data["warning"]
    assert p.evaluate("mobileDesk.takeAgenda()") is None
    p.evaluate("window.ready=false")
    click("联合日程 · 比赛倒计时与专注")
    p.wait_for_function("window.ready")
    p.evaluate("currentUser={username:'new',role:'成员'}")
    assert p.evaluate("mobileDesk.takeAgenda()") is None
    assert not errors,errors
    browser.close()
    print("Workflow, calendar, scope, draft, stale edit and role checks passed")
