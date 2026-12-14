import contextlib
import io
import json
import os
from pathlib import Path
import sys
import tempfile
import threading
import unittest
from urllib.error import HTTPError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from public_proposals import ProposalError, ProposalStore

VALID = {
    'title': '面向新人的项目路演练习',
    'topic': '项目路演与答辩训练',
    'detail': '希望组织一次面向新社员的路演练习，分组准备项目介绍和现场问答，最后共同复盘。',
    'email': 'hello@example.org',
}


class ProposalStoreTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.store = ProposalStore(self.temp.name)

    def tearDown(self):
        self.temp.cleanup()

    def test_validation_rate_limits_persistence_and_review(self):
        with self.assertRaises(ProposalError) as invalid:
            self.store.submit({**VALID, 'email': 'wrong'}, '203.0.113.10', now=1000)
        self.assertEqual(invalid.exception.status, 400)
        first = self.store.submit(VALID, '203.0.113.10', now=1001)
        with self.assertRaises(ProposalError) as fast:
            self.store.submit(VALID, '203.0.113.10', now=1002)
        self.assertEqual(fast.exception.status, 429)
        for i in range(1, 5):
            self.store.submit(VALID, '203.0.113.10', now=1001 + i * 61)
        with self.assertRaises(ProposalError) as daily:
            self.store.submit(VALID, '203.0.113.10', now=1400)
        self.assertEqual(daily.exception.status, 429)
        reopened = ProposalStore(self.temp.name)
        rows = reopened.list_proposals()
        self.assertEqual(len(rows), 5)
        self.assertNotIn('ip_key', rows[0])
        reopened.update_status(first, 'reviewed')
        self.assertEqual(next(row for row in reopened.list_proposals() if row['id'] == first)['status'], 'reviewed')

    def test_proxy_ip_parsing(self):
        self.assertEqual(self.store.client_ip('127.0.0.1', '203.0.113.8'), '203.0.113.8')
        self.assertEqual(self.store.client_ip('198.51.100.3', '203.0.113.8'), '198.51.100.3')
        with self.assertRaises(ProposalError):
            self.store.client_ip('127.0.0.1', 'invalid')

    def test_parallel_same_ip_allows_only_one(self):
        outcomes=[]
        gate=threading.Barrier(5)
        def submit():
            gate.wait()
            try:
                self.store.submit(VALID,'203.0.113.11',now=2000)
                outcomes.append(201)
            except ProposalError as exc:
                outcomes.append(exc.status)
        threads=[threading.Thread(target=submit) for _ in range(5)]
        for item in threads: item.start()
        for item in threads: item.join()
        self.assertEqual(outcomes.count(201),1)
        self.assertEqual(outcomes.count(429),4)


class ProposalHTTPTests(unittest.TestCase):
    def test_public_route_is_bounded_and_private_list_requires_login(self):
        with tempfile.TemporaryDirectory() as folder:
            original_cwd = os.getcwd()
            original_data = os.environ.get('WINNER_AGENT_DATA_DIR')
            os.chdir(folder)
            os.environ['WINNER_AGENT_DATA_DIR'] = folder
            try:
                with contextlib.redirect_stdout(io.StringIO()):
                    import web_server
                from http.server import ThreadingHTTPServer
                web_server._proposal_store = ProposalStore(folder)
                server = ThreadingHTTPServer(('127.0.0.1', 0), web_server.AgentHandler)
                thread = threading.Thread(target=server.serve_forever, daemon=True)
                thread.start()
                base = 'http://127.0.0.1:' + str(server.server_address[1])

                def post(payload, origin='http://127.0.0.1:8080'):
                    request = Request(
                        base + '/api/public/activity-proposals',
                        data=payload,
                        headers={'Content-Type':'application/json','Origin':origin,'X-Forwarded-For':'203.0.113.90'},
                        method='POST')
                    try:
                        with urlopen(request, timeout=5) as response:
                            return response.status, json.load(response)
                    except HTTPError as exc:
                        return exc.code, json.load(exc)
                status, result = post(json.dumps(VALID, ensure_ascii=False).encode('utf-8'))
                self.assertEqual(status, 201)
                self.assertTrue(result['id'])
                self.assertEqual(post(json.dumps(VALID).encode())[0], 429)
                self.assertEqual(post(b'{}', 'https://evil.example')[0], 403)
                self.assertEqual(post(b'x' * 5000)[0], 413)
                with self.assertRaises(HTTPError) as unauthorized:
                    urlopen(base + '/api/activity-proposals', timeout=5)
                self.assertEqual(unauthorized.exception.code, 401)
                server.shutdown()
                server.server_close()
                thread.join(timeout=5)
            finally:
                os.chdir(original_cwd)
                if original_data is None:
                    os.environ.pop('WINNER_AGENT_DATA_DIR', None)
                else:
                    os.environ['WINNER_AGENT_DATA_DIR'] = original_data


if __name__ == '__main__':
    unittest.main()
