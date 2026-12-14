"""Reviewed navigation resources. No fetching, public publishing or automatic points."""
from datetime import date, datetime
import hashlib
import ipaddress
import re
import uuid
from urllib.parse import urlsplit, urlunsplit, parse_qsl

from governance import require, GovernanceError, text, integer, now
from todo_center import TZ


def resource_url(value):
    require(isinstance(value,str) and 0 < len(value) <= 2000 and not any(c.isspace() or ord(c)<32 for c in value), '请填写不含空白的HTTPS资源链接')
    try:
        parts=urlsplit(value)
        host=(parts.hostname or '').rstrip('.').encode('idna').decode('ascii').lower()
        require(parts.scheme=='https' and host and parts.username is None and parts.password is None and parts.port in (None,443), '仅支持不含账号密码的标准HTTPS外链')
        try:
            ipaddress.ip_address(host)
        except ValueError:
            pass
        else:
            raise GovernanceError('资源链接须为域名，不能是设备IP地址')
        require('.' in host and not host.endswith(('.local','.localhost','.internal','.lan')) and bool(re.fullmatch(r'[a-z0-9.-]+',host)), '不支持本机或内部网络域名')
        require(not host.rsplit('.',1)[-1].isdigit() and all(label and not label.startswith('-') and not label.endswith('-') for label in host.split('.')), '资源域名格式无效')
        require(not any(key.lower() in ('token','access_token','api_key','password','secret','authorization') for key,_ in parse_qsl(parts.query)), '链接不能携带密码、令牌或模型密钥')
        url=urlunsplit(('https',host,parts.path or '/',parts.query,parts.fragment))
        return url, urlunsplit(('https',host,parts.path or '/',parts.query,''))
    except (ValueError,UnicodeError) as exc:
        if isinstance(exc,GovernanceError): raise
        raise GovernanceError('资源链接格式无效') from None


class ResourceCenter:
    def __init__(self, governance):
        self.g=governance
        governance.resource_center=self

    @staticmethod
    def scope_allowed(row,user):
        return bool(user and (row.get('visibility')=='club' or user.role in ('社长','副社长') or
            row.get('visibility')=='department' and bool(user.department) and row.get('department')==user.department))

    def can_review(self,row,user):
        return bool(user and row.get('owner')!=user.username and self.scope_allowed(row,user) and
            (user.role in ('社长','副社长') or user.role=='部长' and row.get('visibility')=='department' and row.get('department')==user.department))

    def can_view(self,row,user):
        return bool(row and user and (row.get('owner')==user.username or self.can_review(row,user) or
            row.get('status') in ('published','archived') and self.scope_allowed(row,user)))

    def submit(self,data,user,previous=None):
        row={key:text(data,key,limit) for key,limit in [('title',120),('description',2000),('category',80),
            ('source',1000),('audience',500),('access',1000),('rights',2000)]}
        row['author']=text(data,'author',200,False)
        row['url'],row['canonical_url']=resource_url(text(data,'url',2000))
        tags=data.get('tags',[])
        require(isinstance(tags,list) and len(tags)<=8 and all(isinstance(x,str) and 0<len(x.strip())<=30 for x in tags), '标签最多8项，每项30字以内')
        row['tags']=list(dict.fromkeys(x.strip() for x in tags))
        row['visibility']=text(data,'visibility',30)
        require(row['visibility'] in ('club','department'), '仅支持社团或本部门范围')
        row['department']=user.department if row['visibility']=='department' else ''
        require(row['visibility']!='department' or bool(row['department']), '未配置部门，不能提交部门资源')
        with self.g.transaction() as conn:
            if previous:
                current=self.g.get(conn,'learning_resource',previous)
                require(self.can_view(current,user) and current.get('status') in ('published','rejected','withdrawn'), '只能修订已发布资源或本人已退回/撤回的投稿',403)
                require(current['status']=='published' or current['owner']==user.username, '退回的投稿仅作者可重新提交',403)
                require(integer(data.get('expected_revision'),'资源版本',1)==current['revision'], '资源已变化，请刷新',409)
                if row['visibility']=='department' and user.role in ('社长','副社长'): row['department']=current['department']
                require(row['visibility']==current['visibility'] and (row['visibility']!='department' or current['department']==row['department']), '修订不能扩大或改变原可见范围')
                row.update(family_id=current['family_id'],supersedes=current['id'] if current['status']=='published' else current.get('supersedes',''),previous_candidate=current['id'])
            else:
                row.update(family_id='',supersedes='',previous_candidate='')
            all_rows=self.g.rows(conn,'learning_resource')
            if row['supersedes']:
                target=self.g.get(conn,'learning_resource',row['supersedes'])
                require(target and target['status']=='published','原版已变化，请基于现行资源修订',409)
            require(not any(r['status']=='pending' and row['family_id'] and r['family_id']==row['family_id'] for r in all_rows), '该资源已有待审修订，请等待处理',409)
            require(not previous or row['supersedes'] or not any(r['status']=='published' and r['family_id']==row['family_id'] for r in all_rows), '已有已发布版本，请基于现行资源修订',409)
            require(not any(r['status'] in ('pending','published') and r['id']!=row['supersedes'] and
                r['canonical_url']==row['canonical_url'] and r['visibility']==row['visibility'] and r['department']==row['department'] for r in all_rows), '同范围已有待审或已发布链接，请检索或联系负责人核对',409)
            row.update(id='resource-'+uuid.uuid4().hex,owner=user.username,status='pending',revision=1,created_at=now(),checked_at='')
            if not row['family_id']: row['family_id']=row['id']
            self.g.put(conn,'learning_resource',row)
            self.g.audit(conn,'资源修订投稿' if previous else '资源投稿',user,row['id'])
            return row

    def revise(self,data,user):
        return self.submit(data,user,text(data,'id',100))

    def review(self,data,user):
        with self.g.transaction() as conn:
            row=self.g.get(conn,'learning_resource',text(data,'id',100))
            require(row and self.can_review(row,user), '无权审核该资源，投稿人不能审核自己的资源',403)
            require(row['status']=='pending' and integer(data.get('expected_revision'),'资源版本',1)==row['revision'], '资源状态或版本已变化',409)
            choice=text(data,'choice',30)
            require(choice in ('approve','reject'), '审核结论无效')
            reason=text(data,'reason',2000)
            if choice=='approve':
                checked=text(data,'checked_at',10)
                try:
                    require(bool(re.fullmatch(r'\d{4}-\d{2}-\d{2}',checked)) and date(1900,1,1)<=date.fromisoformat(checked)<=datetime.now(TZ).date(), '核验日期须为真实的已过去日期或今天')
                except ValueError: raise GovernanceError('核验日期格式无效') from None
                resource_url(row['url'])
                if row.get('supersedes'):
                    previous=self.g.get(conn,'learning_resource',row['supersedes'])
                    require(previous and previous['status']=='published' and previous['family_id']==row['family_id'], '前版已变化，请基于现行版重新投稿',409)
                    previous.update(status='archived',replaced_by=row['id'],revision=previous['revision']+1,archived_at=now())
                    self.g.put(conn,'learning_resource',previous)
                require(not any(r['status']=='published' and r['family_id']==row['family_id'] and r['id']!=row['id'] for r in self.g.rows(conn,'learning_resource')), '该系列已有现行版',409)
                row.update(status='published',checked_at=checked)
            else: row['status']='rejected'
            row.update(reviewer=user.username,review_reason=reason,reviewed_at=now(),revision=row['revision']+1)
            self.g.put(conn,'learning_resource',row)
            self.g.audit(conn,'资源审核'+choice,user,row['id'])
            return row

    def archive(self,data,user):
        with self.g.transaction() as conn:
            row=self.g.get(conn,'learning_resource',text(data,'id',100))
            require(row and self.can_review(row,user), '无权下架该资源',403)
            require(row['status']=='published' and row['revision']==integer(data.get('expected_revision'),'资源版本',1), '资源状态或版本已变化',409)
            row.update(status='archived',archive_reason=text(data,'reason',2000),archived_by=user.username,archived_at=now(),revision=row['revision']+1)
            self.g.put(conn,'learning_resource',row)
            self.g.audit(conn,'资源下架',user,row['id'])
            return row

    def favorite(self,data,user):
        with self.g.transaction() as conn:
            row=self.g.get(conn,'learning_resource',text(data,'id',100))
            require(row and row['status']=='published' and self.can_view(row,user), '资源已变化或不可访问',403)
            require(isinstance(data.get('enabled'),bool), '请明确收藏或取消收藏')
            id=hashlib.sha256((user.username+':'+row['family_id']).encode()).hexdigest()
            return self.g.put(conn,'resource_favorite',dict(id=id,owner=user.username,family_id=row['family_id'],enabled=data['enabled'],updated_at=now()))

    def withdraw(self,data,user):
        with self.g.transaction() as conn:
            row=self.g.get(conn,'learning_resource',text(data,'id',100))
            require(row and row['owner']==user.username,'仅投稿人可撤回',403)
            require(row['status']=='pending' and row['revision']==integer(data.get('expected_revision'),'资源版本',1),'投稿已变化，请刷新',409)
            row.update(status='withdrawn',withdraw_reason=text(data,'reason',2000),withdrawn_at=now(),revision=row['revision']+1)
            self.g.put(conn,'learning_resource',row)
            self.g.audit(conn,'撤回资源投稿',user,row['id'])
            return row

    def feedback(self,data,user):
        with self.g.transaction() as conn:
            row=self.g.get(conn,'learning_resource',text(data,'id',100))
            require(row and row['status']=='published' and self.can_view(row,user), '资源已变化或不可访问',403)
            kind=text(data,'kind',30)
            require(kind in ('失效','过期','访问条件','权利问题','其他'), '反馈类型无效')
            require(not any(r['asset_id']==row['id'] and r['owner']==user.username and r['status']=='pending' for r in self.g.rows(conn,'resource_feedback')), '本版本已有本人待处理反馈，请等待复核',409)
            feedback=dict(id='resource-feedback-'+uuid.uuid4().hex,asset_id=row['id'],owner=user.username,status='pending',kind=kind,comment=text(data,'comment',2000),created_at=now(),revision=1)
            self.g.put(conn,'resource_feedback',feedback)
            self.g.audit(conn,'资源反馈',user,feedback['id'])
            return feedback

    def resolve(self,data,user):
        with self.g.transaction() as conn:
            row=self.g.get(conn,'resource_feedback',text(data,'id',100))
            asset=self.g.get(conn,'learning_resource',row['asset_id']) if row else None
            require(asset and self.can_review(asset,user), '无权处理该反馈',403)
            require(row['status']=='pending', '反馈已处理，请刷新',409)
            choice=text(data,'choice',30)
            require(choice in ('keep','archive'), '请选择保留或下架资源')
            reason=text(data,'reason',2000)
            if choice=='archive' and asset['status']=='published':
                self.archive(dict(id=asset['id'],expected_revision=asset['revision'],reason=reason),user)
            row.update(status='resolved',resolution=reason,choice=choice,resolved_by=user.username,resolved_at=now(),revision=row['revision']+1)
            self.g.put(conn,'resource_feedback',row)
            self.g.audit(conn,'复核资源反馈',user,row['id'])
            return row

    def list(self,query,user):
        require(user,'请先登录',401)
        require(set(query)<={'view','q','category','page','size'}, '资源查询参数无效')
        require(all(isinstance(v,list) and len(v)==1 and isinstance(v[0],str) and len(v[0])<=200 for v in query.values()), '资源查询条件无效或重复')
        view=query.get('view',['published'])[0]
        require(view in ('published','mine','review','favorites','feedback'), '资源视图无效')
        try: page,size=int(query.get('page',['1'])[0]),int(query.get('size',['20'])[0])
        except ValueError: raise GovernanceError('页码和条数须为整数') from None
        require(1<=page<=100000 and 1<=size<=100,'页码或条数超出范围')
        search=query.get('q',[''])[0].strip().casefold(); category=query.get('category',[''])[0].strip()
        with self.g.transaction() as conn:
            assets={r['id']:r for r in self.g.rows(conn,'learning_resource')}
            favorites={r['family_id'] for r in self.g.rows(conn,'resource_favorite') if r['owner']==user.username and r.get('enabled')}
            rows=[]
            if view=='feedback':
                for item in self.g.rows(conn,'resource_feedback'):
                    asset=assets.get(item['asset_id'])
                    if asset and self.can_view(asset,user) and (item['owner']==user.username or self.can_review(asset,user)):
                        rows.append(dict(item,title=asset['title'],category=asset['category'],can_resolve=item['status']=='pending' and self.can_review(asset,user)))
            else:
                for row in assets.values():
                    if not self.can_view(row,user): continue
                    if view=='published' and row['status']!='published': continue
                    if view=='mine' and row['owner']!=user.username: continue
                    if view=='review' and not (row['status']=='pending' and self.can_review(row,user)): continue
                    if view=='favorites' and not (row['status']=='published' and row['family_id'] in favorites): continue
                    rows.append(dict(row,favorite=row['family_id'] in favorites,can_review=self.can_review(row,user),can_revise=row['status']=='published' or row['status'] in ('rejected','withdrawn') and row['owner']==user.username))
            rows=[r for r in rows if (not category or r['category']==category) and (not search or search in ' '.join(str(r.get(k,'')) for k in ('title','description','source','tags','comment')).casefold())]
            rows.sort(key=lambda r:(r['created_at'],r['id']),reverse=True)
            return dict(items=rows[(page-1)*size:page*size],total=len(rows),page=page,size=size,view=view,
                        viewer=dict(username=user.username,role=user.role,department=user.department),generated_at=now())

    def dispatch(self,operation,data,user):
        methods={'create':self.submit,'revise':self.revise,'review':self.review,'archive':self.archive,
                 'favorite':self.favorite,'feedback':self.feedback,'resolve':self.resolve,'withdraw':self.withdraw}
        require(operation in methods,'资源操作不存在',404)
        return methods[operation](data,user)
