import hashlib
import http.client
import secrets
import tempfile
import threading
import unittest
from pathlib import Path
from winner_android.relay.relay import server, PREFIX


class RelayTest(unittest.TestCase):
    def test_sync(self):
        with tempfile.TemporaryDirectory() as folder:
            key = secrets.token_hex(32)
            host = server(Path(folder)/"relay.db", key)
            threading.Thread(target=host.serve_forever, daemon=True).start()
            def call(op, path="local", data=b"", revision=0, ticket=key):
                c = http.client.HTTPConnection(*host.server_address, timeout=5)
                c.request(op, PREFIX+path, data, {"Authorization":"Bearer "+ticket, "X-Revision":str(revision),
                         "X-Digest":hashlib.sha256(data).hexdigest()})
                r = c.getresponse()
                result = r.status, r.read(), r.getheader("X-Revision")
                c.close()
                return result
            try:
                path="delta/"+secrets.token_hex(32)+"/"
                one=b"W44:"+secrets.token_bytes(50)
                self.assertEqual(call("GET",path+"0"),(200,b"","0"))
                self.assertEqual(call("PUT",path+"0",one,ticket="bad")[0],401)
                self.assertEqual(call("PUT",path+"0",b"?"*50)[0],422)
                self.assertEqual(call("PUT",path+"0",one)[0],201)
                self.assertEqual(call("PUT",path+"0",one)[0],409)
                self.assertEqual(call("GET",path+"0"),(200,one,"1"))
                self.assertEqual(call("GET",path+"1"),(200,b"","1"))
                self.assertEqual(call("GET",path+"2")[0],409)
                a, b = [b"WINM1"+secrets.token_bytes(60) for _ in range(2)]
                self.assertEqual(call("GET",ticket="bad")[0],401)
                self.assertEqual(call("GET","unknown")[0],404)
                self.assertEqual(call("PUT",data=b"x"*60)[0],422)
                self.assertEqual(call("PUT",data=a),(201,b"","1"))
                self.assertEqual(call("HEAD"),(200,b"","1"))
                self.assertEqual(call("GET","pc")[0],404)
                self.assertEqual(call("PUT",data=b)[0],409)
                self.assertEqual(call("GET"),(200,a,"1"))
                self.assertEqual(call("PUT",data=b,revision=1)[0],201)
                self.assertEqual(call("GET"),(200,b,"2"))
                self.assertEqual(call("GET","local/previous"),(200,a,"1"))
                self.assertEqual(call("PUT","local/previous",data=a)[0],400)
            finally:
                host.shutdown()
                host.server_close()

if __name__ == "__main__":
    unittest.main()
