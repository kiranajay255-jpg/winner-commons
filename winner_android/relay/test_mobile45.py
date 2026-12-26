import unittest
from winner_android.relay.mobile45 import feed, MODULES


class MobileTests(unittest.TestCase):
    def setUp(self):
        self.blocked = set()
        self.value = "original"

    def fetch(self,path,auth):
        if auth!="demo":
            return 401,{}
        if path=="auth/me":
            return 200,dict(success=True,user=dict(username="demo",role="test",extra="omit"))
        if path in self.blocked:
            return 403,{}
        if path.startswith("points/logs"):
            self.assertEqual(path,"points/logs?member_id=demo")
        if path=="tasks":
            return 200,dict(data=[dict(id=1,title=self.value)])
        if path in ("members","attachments"):
            return 200,dict(data=[dict(id=1,name="sample",file_path="omit",phone="omit")])
        return 200,dict(data=[])

    def test_login_and_cache(self):
        code, snapshot=feed("demo",{},self.fetch)
        self.assertEqual(code,200)
        self.assertEqual(set(snapshot["changed"]),set(MODULES))
        self.assertNotIn("omit",str(snapshot))
        self.assertEqual(feed("demo",snapshot["hashes"],self.fetch)[1]["changed"],{})
        self.value="edited"
        self.assertEqual(list(feed("demo",snapshot["hashes"],self.fetch)[1]["changed"]),["tasks"])

    def test_revocation(self):
        old=feed("demo",{},self.fetch)[1]["hashes"]
        self.blocked.add("members")
        result=feed("demo",old,self.fetch)[1]
        self.assertNotIn("members",result["hashes"])
        self.assertIn("members",result["denied"])
        self.assertEqual(feed("expired",old,self.fetch),(401,{}))

    def test_expired_mid_transfer(self):
        def expired(path,token):
            return (401,{}) if path=="tickets" else self.fetch(path,token)
        self.assertEqual(feed("demo",{},expired),(401,{}))

    def test_unicode_attachment_name(self):
        import ast
        from pathlib import Path
        from urllib.parse import quote, unquote
        code=(Path(__file__).resolve().parents[2]/"winner_agent_mvp"/"web_server.py").read_text("utf8")
        headers=[node.args[1] for node in ast.walk(ast.parse(code)) if isinstance(node,ast.Call)
                 and getattr(node.func,"attr","")=="send_header" and len(node.args)==2
                 and getattr(node.args[0],"value",None)=="Content-Disposition"]
        self.assertTrue(headers)
        display_name="项目 计划+2026.pdf"
        value=eval(compile(ast.Expression(headers[0]),"header","eval"),{"__builtins__":{},"quote":quote,"display_name":display_name})
        value.encode("ascii")
        self.assertEqual(unquote(value.split("UTF-8''")[1]),display_name)
