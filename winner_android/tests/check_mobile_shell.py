"""Exercise the actual embedded menu with a synthetic user and isolated handlers."""
from pathlib import Path
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[2]
page_html = (ROOT/"winner_agent_mvp/v2.0/index.html").read_text("utf8")
nav = page_html.split('<div class="nav">', 1)[1].split('<div class="container">', 1)[0]
js = (ROOT/"winner_android/scripts/club.js").read_text("utf8")
css = (ROOT/"winner_android/scripts/club.css").read_text("utf8")
with sync_playwright() as pw:
    browser = pw.chromium.launch(channel="msedge", headless=True)
    page = browser.new_page()
    page.set_default_timeout(3200)
    errors=[]
    page.on("pageerror",lambda e:errors.append(str(e)))
    for width in [320,390,430]:
        page.set_viewport_size({"width":width,"height":800})
        for role in ["成员","社长"]:
            page.goto("about:blank")
            page.set_content("""<style>"""+css+"""</style><script>
                window.WinnerLocal={navigation:p=>window.seen=p};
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
            page.evaluate("document.querySelector('#mainApp').style.display='none'")
            assert page.locator('[data-route]').count()==0
            print(width,role,expected,"passed")
    assert not errors,errors
    browser.close()
