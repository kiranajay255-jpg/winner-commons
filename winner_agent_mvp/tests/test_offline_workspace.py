from contextlib import closing
from pathlib import Path
from types import SimpleNamespace
import json
import sqlite3
import sys
import tempfile
import unittest
import uuid
sys.path.insert(0,str(Path(__file__).resolve().parents[1]))
from offline_workspace import OfflineWorkspace,OfflineError


class OfflineTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup)
        self.path=Path(self.tmp.name)/'offline.db';self.user=SimpleNamespace(username='alice');self.host='a'*32
        self.todos=SimpleNamespace(list=lambda user,query:dict(items=[dict(id='todo',title='Task',password='never-cache')],total=100))
        self.resources=SimpleNamespace(list=lambda query,user:dict(items=[dict(id='resource',title='Reading',description='summary',token='secret')],total=1))
        self.workspace=OfflineWorkspace(self.path,self.host,self.todos,self.resources)
    def data(self,**values):
        row=dict(id=str(uuid.uuid4()),request_id=str(uuid.uuid4()),host_id=self.host,username='alice',title='draft',body='private note',expected_version=0);row.update(values);return row

    def test_bounded_snapshot_excludes_credentials_and_reports_truncation(self):
        value=self.workspace.snapshot(self.user)
        self.assertTrue(value['read_only'] and value['truncated'])
        self.assertNotIn('never-cache',json.dumps(value));self.assertNotIn('secret',json.dumps(value))
        self.assertEqual(value['username'],'alice');self.assertEqual(value['host_id'],self.host)
        self.assertLessEqual(len(json.dumps(value).encode()),48000)

    def test_same_request_retry_preserves_one_draft(self):
        data=self.data();result=self.workspace.save_draft(data,self.user)
        self.assertEqual(result,self.workspace.save_draft(data,self.user))
        self.assertFalse(result['business_submitted'])
        with closing(sqlite3.connect(self.path)) as c:self.assertEqual(c.execute('SELECT COUNT(*) FROM personal_drafts').fetchone()[0],1)

    def test_other_account_and_other_host_rejected(self):
        for data in [self.data(username='bob'),self.data(host_id='b'*32)]:
            with self.assertRaises(OfflineError) as error:self.workspace.save_draft(data,self.user)
            self.assertEqual(error.exception.status,403)

    def test_stale_version_and_request_reuse_never_overwrite(self):
        data=self.data();self.workspace.save_draft(data,self.user)
        for altered in [{**data,'body':'different'},{**data,'request_id':str(uuid.uuid4())}]:
            with self.assertRaises(OfflineError) as error:self.workspace.save_draft(altered,self.user)
            self.assertEqual(error.exception.status,409)
        updated={**data,'expected_version':1,'body':'merged','request_id':str(uuid.uuid4())}
        self.assertEqual(self.workspace.save_draft(updated,self.user)['version'],2)

    def test_personal_drafts_only_visible_to_owner(self):
        self.workspace.save_draft(self.data(),self.user)
        self.assertEqual(len(self.workspace.snapshot(self.user)['drafts']),1)
        self.assertEqual(self.workspace.snapshot(SimpleNamespace(username='bob'))['drafts'],[])
        self.assertEqual(self.workspace.drafts(SimpleNamespace(username='bob'))['items'],[])
        self.assertEqual(self.workspace.drafts(self.user)['total'],1)

    def test_business_fields_cannot_execute_governance(self):
        self.workspace.save_draft(self.data(action='points/add',amount=999999,role='社长'),self.user)
        with closing(sqlite3.connect(self.path)) as c:
            tables={x[0] for x in c.execute("SELECT name FROM sqlite_master WHERE type='table'")}
            self.assertEqual(tables,{'personal_drafts','offline_operations'})

    def test_invalid_version_and_text_bounds(self):
        for delta in [dict(expected_version=True),dict(title=''),dict(body='x'*8001),dict(id='invalid')]:
            with self.assertRaises(OfflineError):self.workspace.save_draft(self.data(**delta),self.user)


if __name__=='__main__':unittest.main()
