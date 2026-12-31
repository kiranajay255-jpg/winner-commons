"""Isolated permission, concurrent write and retry tests for local collaboration."""
from concurrent.futures import ThreadPoolExecutor
from contextlib import closing
from pathlib import Path
from types import SimpleNamespace
import json
import sqlite3
import sys
import tempfile
import unittest
import uuid

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from community import Community, CommunityError


class CommunityTests(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory();self.addCleanup(self.tmp.cleanup)
        self.users={k:{'name':k} for k in ['alice','bob','outsider','chief']}
        self.center=Community(Path(self.tmp.name)/'test.db',lambda:self.users)
        self.alice=SimpleNamespace(username='alice',role='成员')
        self.bob=SimpleNamespace(username='bob',role='成员')
        self.outsider=SimpleNamespace(username='outsider',role='成员')
        self.chief=SimpleNamespace(username='chief',role='社长')

    def test_video_chunk_access_and_replay(self):
        import base64
        from hashlib import sha256
        # Minimal synthetic box structure for envelope validation; not a playable clip.
        def box(tag, data):
            return (len(data)+8).to_bytes(4,'big')+tag+data
        def num(n):
            return n.to_bytes(4,'big')
        tree = box(b'stsd',num(0)+num(1)+box(b'avc1',b''))
        for kind in (b'stbl',b'minf',b'mdia',b'trak'):
            tree = box(kind,tree)
        raw = box(b'ftyp',b'isom')+box(b'moov',box(b'mvhd',bytes(12)+num(100)+num(500))+tree)+box(b'mdat',bytes(524300))
        digest = lambda x:sha256(x).hexdigest()
        room = self.write(action='create_room',kind='group',name='demo',members=['bob'])['room']
        clip = uuid.uuid4().hex
        start = dict(action='video_begin',room=room,clip=clip,sha=digest(raw),size=len(raw))
        self.assertEqual(self.write(**start)['have'],[])
        with self.assertRaises(CommunityError):
            self.write(**dict(start,size=48*1024*1024+1))
        with self.assertRaises(CommunityError):
            self.publish(room,clip=clip)
        for n,part in enumerate([raw[:524288],raw[524288:]]):
            packet = dict(action='video_part',room=room,clip=clip,index=n,data=base64.b64encode(part).decode(),digest=digest(part))
            with self.assertRaises(CommunityError):
                self.write(**dict(packet,digest='bad'))
            self.write(**packet)
            self.write(**packet)
            self.assertEqual(len(self.write(**start)['have']),n+1)
        with self.assertRaises(CommunityError):
            self.write(self.bob,**start)
        post=dict(action='publish',room=room,body='demo',clip=clip,request_id=uuid.uuid4().hex)
        seq=self.center.dispatch(post,self.alice)['seq']
        self.assertEqual(self.center.dispatch(post,self.alice)['seq'],seq)
        self.assertEqual(self.read(self.bob,room=room)['items'][0]['video']['duration'],5000)
        fetch=dict(action='video_get',room=room,seq=seq,index=0)
        self.assertEqual(base64.b64decode(self.write(self.bob,**fetch)['data']),raw[:524288])
        with self.assertRaises(CommunityError):
            self.write(self.outsider,**fetch)
        with self.assertRaises(CommunityError):
            self.write(self.bob,**dict(fetch,room='forum'))
        self.write(action='delete',room=room,seq=seq,version=1)
        with self.assertRaises(CommunityError):
            self.write(self.bob,**fetch)
        with self.assertRaises(CommunityError):
            self.center.duration52(raw[:200])
        with self.assertRaises(CommunityError):
            self.center.duration52(raw.replace(b'avc1',b'bad!'))

    def test_one_topic_read_does_not_hide_other_replies(self):
        def unread():
            return next(row["unread"] for row in self.center.snapshot(self.bob)["rooms"] if row["id"]=="forum")
        topics=[self.write(action="publish",room="forum",title=t,body=t)["seq"] for t in ("A","B")]
        replies=[self.write(action="publish",room="forum",parent=t,body="reply")["seq"] for t in topics]
        self.assertEqual(unread(),4)
        for _ in range(5):
            self.write(self.bob,action="read",room="forum",seq=replies[1])
        self.assertEqual(unread(),2)
        with self.center.db() as c:
            self.assertEqual(c.execute("SELECT COUNT(*) FROM community_operations").fetchone()[0],4)
        self.write(self.bob,action="read",room="forum",seq=replies[0])
        self.assertEqual(unread(),0)

    def test_unread_replacement_after_sleep(self):
        def snapshot():
            return next(row for row in self.center.snapshot(self.bob)["rooms"] if row["id"]=="general")
        first=self.write(action="publish",room="general",body="one")["seq"]
        self.assertEqual(snapshot()["unread_seq"],first)
        self.write(self.bob,action="read",room="general",seq=first)
        self.assertEqual(snapshot()["unread_seq"],0)
        second=self.write(action="publish",room="general",body="two")["seq"]
        self.assertEqual(snapshot()["unread"],1)
        self.assertEqual(snapshot()["unread_seq"],second)
        self.write(self.bob,action="publish",room="general",body="mine")
        self.assertEqual(snapshot()["unread_seq"],second)

    def test_mobile_reconnect_and_read_cursor(self):
        def publish(i):
            return self.center.dispatch(dict(action="publish",room="general",parent=0,title="",
                                             body=str(i),request_id="mobile-"+str(i)), self.alice)
        def pending():
            return next(room["unread"] for room in self.center.snapshot(self.bob)["rooms"] if room["id"]=="general")
        self.assertEqual(publish(0),publish(0))
        for i in range(1,52):
            publish(i)
        page=self.center.entries(self.bob,dict(room=["general"],before=["0"],parent=["0"]))
        self.assertTrue(page["more"])
        self.assertEqual(len(page["items"]),50)
        end=page["items"][-1]["seq"]
        older=self.center.entries(self.bob,dict(room=["general"],before=[str(page["items"][0]["seq"])]))
        self.assertEqual(len(older["items"]),2)
        self.assertEqual(pending(),52)
        self.write(self.bob,action="read",room="general",seq=end)
        self.write(self.bob,action="read",room="general",seq=older["items"][0]["seq"])
        self.assertEqual(pending(),0)
        publish(52)
        self.assertEqual(pending(),1)

    def write(self,user=None,**data):
        return self.center.dispatch(dict(request_id=str(uuid.uuid4()),**data),user or self.alice)

    def publish(self,room='forum',**data):
        return self.write(action='publish',room=room,title='topic',body='<script>plain text</script>',**data)['seq']

    def read(self,user=None,**query):
        return self.center.entries(user or self.alice,{k:[str(v)] for k,v in query.items()})

    def test_forum_comments_and_literal_text(self):
        seq=self.publish();self.publish(parent=seq)
        result=self.read(room='forum',parent=seq)
        self.assertEqual(result['topic']['seq'],seq)
        self.assertEqual(result['items'][0]['body'],'<script>plain text</script>')
        self.assertEqual(self.read(room='forum')['items'][0]['replies'],1)

    def test_direct_room_is_private_including_president(self):
        room=self.write(action='create_room',kind='direct',members=['bob'])['room']
        seq=self.publish(room)
        for user in [self.outsider,self.chief]:
            self.assertNotIn(room,[r['id'] for r in self.center.snapshot(user)['rooms']])
            with self.assertRaises(CommunityError):self.read(user,room=room)
            with self.assertRaises(CommunityError):self.write(user,action='delete',room=room,seq=seq,version=1)
        self.assertEqual(len(self.read(self.bob,room=room)['items']),1)

    def test_same_direct_participants_reuse_room(self):
        one=self.write(action='create_room',kind='direct',members=['bob'])
        two=self.write(self.bob,action='create_room',kind='direct',members=['alice'])
        self.assertEqual(one,two)

    def test_group_members_and_invalid_directory(self):
        room=self.write(action='create_room',kind='group',members=['bob'],name='work')['room']
        self.assertEqual(len(self.read(self.bob,room=room)['items']),0)
        with self.assertRaises(CommunityError):self.write(action='create_room',kind='group',members=['ghost'],name='bad')
        with self.assertRaises(CommunityError):self.write(action='create_room',kind='direct',members=['bob','chief'])

    def test_stale_edit_and_author_permissions(self):
        seq=self.publish()
        self.write(action='edit',room='forum',seq=seq,version=1,title='new',body='revision')
        with self.assertRaises(CommunityError) as e:self.write(action='edit',room='forum',seq=seq,version=1,title='lost',body='bad')
        self.assertEqual(e.exception.status,409)
        with self.assertRaises(CommunityError):self.write(self.bob,action='edit',room='forum',seq=seq,version=2,title='bad',body='bad')
        with self.assertRaises(CommunityError):self.write(self.chief,action='edit',room='forum',seq=seq,version=2,title='bad',body='bad')

    def test_moderation_and_history_survive_restart(self):
        seq=self.publish();self.write(self.chief,action='pin',room='forum',seq=seq,version=1)
        self.write(self.chief,action='delete',room='forum',seq=seq,version=2)
        restarted=Community(self.center.path,lambda:self.users)
        item=restarted.entries(self.alice,{'room':['forum']})['items'][0]
        self.assertEqual(item['body'],'[内容已删除]')
        with closing(sqlite3.connect(self.center.path)) as c:self.assertEqual(c.execute('SELECT COUNT(*) FROM community_history').fetchone()[0],2)

    def test_chat_cannot_be_moderated_by_non_author(self):
        seq=self.publish('general')
        with self.assertRaises(CommunityError):self.write(self.chief,action='delete',room='general',seq=seq,version=1)
        with self.assertRaises(CommunityError):self.write(action='pin',room='general',seq=seq,version=1)

    def test_concurrent_retries_insert_one_message(self):
        data=dict(request_id='retry',action='publish',room='general',title='',body='once')
        with ThreadPoolExecutor(max_workers=6) as pool:
            results=list(pool.map(lambda _:self.center.dispatch(data,self.alice),range(12)))
        self.assertEqual(len({r['seq'] for r in results}),1)
        with self.assertRaises(CommunityError):self.center.dispatch({**data,'body':'changed'},self.alice)

    def test_read_markers_monotonic_and_room_scoped(self):
        first=self.publish('general');last=self.publish('general')
        rooms=lambda:{r['id']:r for r in self.center.snapshot(self.bob)['rooms']}
        self.assertEqual(rooms()['general']['unread'],2)
        self.write(self.bob,action='read',room='general',seq=last)
        self.write(self.bob,action='read',room='general',seq=first)
        self.assertEqual(rooms()['general']['unread'],0)
        with self.assertRaises(CommunityError):self.write(self.bob,action='read',room='forum',seq=last)

    def test_pagination_no_loss_with_old_pin(self):
        first=self.publish()
        self.write(self.chief,action='pin',room='forum',seq=first,version=1)
        for _ in range(62):self.publish()
        seen=[];before=0
        while True:
            data=self.read(room='forum',before=before);seen.extend(x['seq'] for x in data['items'])
            if not data['more']:break
            before=min(x['seq'] for x in data['items'])
        self.assertEqual(len(set(seen)),63)

    def test_cross_room_reply_rejected(self):
        seq=self.publish('general')
        with self.assertRaises(CommunityError):self.publish(parent=seq)
        with self.assertRaises(CommunityError):self.read(room='general',parent=seq)

    def test_invalid_limits_and_removed_user(self):
        for value in ['NaN',-1,2**60]:
            with self.assertRaises(CommunityError):self.read(room='forum',before=value)
        with self.assertRaises(CommunityError):self.write(action='publish',room='forum',title='x',body='x'*8001)
        del self.users['alice']
        with self.assertRaises(CommunityError):self.center.snapshot(self.alice)

    def test_directory_does_not_disclose_credentials(self):
        self.users['alice']['password_hash']='never-disclose'
        self.assertNotIn('never-disclose',json.dumps(self.center.snapshot(self.alice)))

    def test_backup_preserves_chat_pairing_and_certificate(self):
        import local_backup
        import local_launcher
        home=Path(self.tmp.name)/'home'
        local_launcher.initialize(home)
        manifest=local_launcher.read_manifest(home);manifest['database_expected']=True
        local_launcher.atomic_json(home/'runtime.json',manifest)
        with closing(sqlite3.connect(home/'data/winner_club.db')) as c:
            c.executescript('CREATE TABLE records(object_type TEXT,id TEXT,payload TEXT,last_updated TEXT,status TEXT);CREATE TABLE blobs(name TEXT,payload TEXT,updated_at TEXT);CREATE TABLE metadata(key TEXT,value TEXT);')
            c.execute('INSERT INTO blobs VALUES(?,?,?)',('users',json.dumps({'alice':dict(username='alice',role='成员',password_hash='synthetic',salt='synthetic')}),'now'));c.commit()
        chat=Community(home/'data/winner_club.db',lambda:self.users)
        chat.dispatch(dict(request_id='backup',action='publish',room='general',title='',body='persistent message'),self.alice)
        (home/'config/mobile-pairing.sqlite3').write_bytes(b'synthetic-pairing')
        (home/'certificates').mkdir();(home/'certificates/ca-private.pem').write_text('synthetic-ca')
        archive=Path(self.tmp.name)/'backup.winner';target=Path(self.tmp.name)/'restored'
        result=local_backup.create(home,archive,'SyntheticBackup2026','test')
        restored=local_backup.restore(archive,target,'SyntheticBackup2026','test')
        self.assertEqual(result['report'],restored['report'])
        self.assertEqual((target/'certificates/ca-private.pem').read_text(),'synthetic-ca')
        self.assertEqual((target/'config/mobile-pairing.sqlite3').read_bytes(),b'synthetic-pairing')
        self.assertEqual(Community(target/'data/winner_club.db',lambda:self.users).entries(self.alice,{'room':['general']})['items'][0]['body'],'persistent message')


if __name__=='__main__':unittest.main()
