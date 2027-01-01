package cn.winnerclub.assistant.pilot;

import android.os.Bundle;
import android.webkit.*;
import android.view.WindowManager;
import org.json.*;
import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.time.LocalDate;

/** Local assets only. Explicit native file selection and user-started peer exchanges. */
public final class CampusActivity extends LocalActivity {
    private WebView web;
    private String expected56;
    private int page56;
    private FocusPanel flight55;
    private DraftStore book,plans;
    private static final String ORIGIN="https://campus.invalid/";
    private AssistantTools assistant;
    private volatile int current;
    private NearbyCircle scan,advertiser;
    private void stopAdvertising(){if(advertiser!=null){advertiser.stop();advertiser=null;}}
    private final class Local {
        @JavascriptInterface public void pulse(){
            WorkspaceJob.window.open();
            WorkspaceJob.changed(CampusActivity.this);
        }
        @JavascriptInterface public String liveStatus(){
            try{
                JSONArray all=new JSONArray();
                for(int i=0;i<3;i++){
                    String key=WorkspaceJob.slot(i);
                    String phase=WorkspaceJob.phase.get(i);
                    boolean pending=!WorkspaceJob.inbox(CampusActivity.this).load(key).isEmpty();
                    String last=getSharedPreferences("sync-state",0).getString(key,"尚未建立连接");
                    all.put(new JSONObject().put("n",i).put("pending",pending)
                        .put("label",pending?"待核对":phase!=null?phase:"上次 · "+last));
                }
                return all.toString();
            }catch(Exception e){return "";}
        }
        @JavascriptInterface public void allowDraft(String id){AutoDraft.request(CampusActivity.this,id);}
        @JavascriptInterface public String scheduledDraft(String id){
            synchronized(WorkspaceArchive.class){
                try{
                    JSONObject s=AutoDraft.state(CampusActivity.this,id);
                    if(!AutoDraft.valid(CampusActivity.this,id,s.optString("signature")))return "{}";
                    return new JSONObject().put("checked",s.optLong("checked")).put("status",s.optString("status")).put("result",s.optString("result")).toString();
                }catch(Exception e){return "{}";}
            }
        }

        @JavascriptInterface public boolean arm(String id,long at){
            try{
                if(!MissionJob.arm(CampusActivity.this,id,at))return false;
                if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0)
                    runOnUiThread(()->{if(!isFinishing()&&!isDestroyed())requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},401);});
                return true;
            }catch(Exception e){return false;}
        }
        @JavascriptInterface public boolean armed(String id,long at){
            try{return MissionJob.armed(CampusActivity.this,id,at);}catch(Exception e){return false;}
        }
        @JavascriptInterface public void teamInbox(){
            runOnUiThread(()->startActivity(new android.content.Intent(CampusActivity.this,LocalHubActivity.class).putExtra("inbox",true)));
        }

        @JavascriptInterface public String slot(int n){
            if(n<0||n>2)return "";
            current=n;
            try{
                android.app.job.JobInfo job=getSystemService(android.app.job.JobScheduler.class).getPendingJob(WorkspaceJob.ID+n);
                synchronized(WorkspaceArchive.class){
                    return new JSONObject().put("live",getSharedPreferences("sync-auto",0).getBoolean("live"+n,false)).put("merge",getSharedPreferences("sync-auto",0).getString("merge"+n,"")).put("auto",getSharedPreferences("sync-auto",0).getString(WorkspaceJob.slot(n),"")).put("role",trust.load("role"+n)).put("alias",trust.load("alias"+n)).put("paired",!trust.load(WorkspaceJob.slot(n)).isEmpty())
                       .put("pending",!WorkspaceJob.inbox(CampusActivity.this).load(WorkspaceJob.slot(n)).isEmpty())
                       .put("scheduled",job==null?"":(job.isPeriodic()?"周期":"单次")+
                         (job.getExtras().getBoolean("host")?"等待":"连接")+
                         ("cards".equals(job.getExtras().getString("kind"))?"记忆卡":"课表"))
                       .put("status",getSharedPreferences("sync-state",0).getString(WorkspaceJob.slot(n),"")).toString();
                }
            }catch(Exception e){return "";}
        }
        @JavascriptInterface public boolean schedule(String kind,boolean host,boolean repeat){
            try{
                return !trust.load(WorkspaceJob.slot(current)).isEmpty()&&WorkspaceJob.schedule(CampusActivity.this,current,kind,host,repeat);
            }catch(Exception e){return false;}
        }
        @JavascriptInterface public boolean additions(int n,String kind){
            if(n<0||n>2)return false;
            synchronized(WorkspaceArchive.class){
                try{
                    if(!kind.isEmpty()&&(!kind.equals("cards")&&!kind.equals("schedule")||trust.load(WorkspaceJob.slot(n)).isEmpty()))return false;
                    getSharedPreferences("sync-auto",0).edit().putString("merge"+n,kind).apply();
                    return true;
                }catch(Exception e){return false;}
            }
        }
        @JavascriptInterface public String focusLog(){
            try{
                String raw=new DraftStore(CampusActivity.this,"focus-v1").load("focus-v1:personal");
                return raw.isEmpty()?"[]":new JSONObject(raw).getJSONArray("log").toString();
            }catch(Exception e){return "[]";}
        }
        @JavascriptInterface public boolean continuous(String kind){
            synchronized(WorkspaceArchive.class){
                if(!autoSync(kind))return false;
                if(!kind.isEmpty()){
                    getSharedPreferences("sync-auto",0).edit().putBoolean("live"+current,true).apply();
                    WorkspaceJob.changed(CampusActivity.this);
                }
                return true;
            }
        }
        @JavascriptInterface public boolean autoSync(String kind){
            synchronized(WorkspaceArchive.class){
                try{
                    if(!kind.isEmpty()&&!kind.equals("cards")&&!kind.equals("schedule"))return false;
                    if(!kind.isEmpty()&&(trust.load("role"+current).isEmpty()||trust.load(WorkspaceJob.slot(current)).isEmpty()))return false;
                    unschedule();
                    if(!kind.isEmpty())getSharedPreferences("sync-auto",0).edit().putString(WorkspaceJob.slot(current),kind).apply();
                    return true;
                }catch(Exception e){return false;}
            }
        }
        @JavascriptInterface public void unschedule(){
            getSharedPreferences("sync-auto",0).edit().remove(WorkspaceJob.slot(current)).remove("last"+current)
                .remove("live"+current).putLong("epoch"+current,android.os.SystemClock.elapsedRealtimeNanos()).apply();
            getSystemService(android.app.job.JobScheduler.class).cancel(WorkspaceJob.ID+current);
        }
        @JavascriptInterface public boolean rename(String name){
            synchronized(WorkspaceArchive.class){
                try{
                    if(name.length()>20||name.chars().anyMatch(Character::isISOControl))return false;
                    if(name.trim().isEmpty())trust.remove("alias"+current);
                    else trust.save("alias"+current,name.trim());
                    return true;
                }catch(Exception e){return false;}
            }
        }
        @JavascriptInterface public boolean ack(int n,String expected){
            synchronized(WorkspaceArchive.class){
                try{
                    if(n<0||n>2||expected.isEmpty())return false;
                    DraftStore queue=WorkspaceJob.inbox(CampusActivity.this);
                    if(!expected.equals(queue.load(WorkspaceJob.slot(n))))return false;
                    queue.remove(WorkspaceJob.slot(n));
                    return queue.load(WorkspaceJob.slot(n)).isEmpty();
                }catch(Exception e){return false;}
            }
        }
        @JavascriptInterface public String incoming(boolean remove){
            synchronized(WorkspaceArchive.class){
                try{
                    DraftStore queue=WorkspaceJob.inbox(CampusActivity.this);String id=WorkspaceJob.slot(current);
                    if(remove){queue.remove(id);return "";}
                    return queue.load(id);
                }catch(Exception e){return "";}
            }
        }
        @JavascriptInterface public void discover(String value){findPeer(value,"");}
        @JavascriptInterface public void locate(String request){findPeer("",request);}
        private void findPeer(String value,String request){
            int n=current;
            runOnUiThread(()->{
                try{
                    if(scan!=null)scan.stop();
                    String saved=trust.load(WorkspaceJob.slot(n));String code=saved.isEmpty()?value:saved;
                    scan=new NearbyCircle(CampusActivity.this,true);
                    if(!request.isEmpty()&&saved.isEmpty()){reply("onNearby","",request);return;}
                    scan.find(code.matches("[a-f0-9]{64}")?WorkspaceJob.tag(code):"",ip->reply("onNearby",ip==null?"":ip,request));
                }catch(Exception e){reply("onNearby","",request);}
            });
        }
        @JavascriptInterface public String desk(){return getIntent().getStringExtra("desk");}
        @JavascriptInterface public String searchTerm(){return getIntent().getStringExtra("personalSearch");}
        // Device-only capture. Serialize writes across open WebViews and reject stale revisions.
        private final DraftStore inbox54=new DraftStore(CampusActivity.this,"capture54");
        private String revision54;
        @JavascriptInterface public String read54(){
            synchronized(CampusActivity.class){
                try{
                    String raw=inbox54.load("items");
                    revision54=DraftStore.hash(raw);
                    return raw;
                }catch(Exception failure){revision54=null;return "!";}
            }
        }
        @JavascriptInterface public boolean save54(String value){
            synchronized(CampusActivity.class){
                try{
                    if(value==null||value.length()>64000||revision54==null)return false;
                    if(!revision54.equals(DraftStore.hash(inbox54.load("items"))))return false;
                    if(new JSONObject(value).getJSONArray("rows").length()>80)return false;
                    inbox54.save("items",value);
                    if(!value.equals(inbox54.load("items")))return false;
                    revision54=DraftStore.hash(value);
                    return true;
                }catch(Exception failure){return false;}
            }
        }
        @JavascriptInterface public String totals55(){
            try{
                String raw=new DraftStore(CampusActivity.this,"focus-v1").load("focus-v1:personal");
                JSONObject state=new JSONObject(raw.isEmpty()?"{}":raw),totals=new JSONObject();
                JSONArray log=state.optJSONArray("log");
                for(int i=0;log!=null&&i<log.length();i++){
                    JSONObject row=log.optJSONObject(i);
                    if(row==null||row.optBoolean("rest"))continue;
                    String ref=row.optString("ref");
                    if(!ref.matches("block55:[a-z0-9]{3,24}"))continue;
                    String id=ref.substring(8);
                    totals.put(id,totals.optLong(id)+Math.max(0,row.optLong("bank"))/1000L);
                }
                JSONObject run=state.optJSONObject("run");
                if(run!=null&&run.optString("ref").startsWith("block55:"))
                    totals.put("active",run.optString("ref").substring(8));
                return totals.toString();
            }catch(Exception failure){return "null";}
        }
        @JavascriptInterface public void flight55(String id,String name,int minutes){
            if(id==null||!id.matches("[a-z0-9]{3,24}")||name==null||name.length()>56||minutes<1||minutes>120)return;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing()||flight55!=null)return;
                boolean dark=getSharedPreferences("desk-style",0).getBoolean("dark",false);
                flight55=new FocusPanel(CampusActivity.this,dark,"personal",null);
                flight55.onClose=()->{
                    flight55=null;
                    if(web!=null&&!isDestroyed()&&!isFinishing())web.evaluateJavascript("window.refresh55 && window.refresh55()",null);
                };
                flight55.showBlock(id,name,minutes);
            });
        }
        @JavascriptInterface public String take58(){
            String value=getIntent().getStringExtra("task58");
            getIntent().removeExtra("task58");
            return value==null?"":value;
        }
        @JavascriptInterface public String personal(){
            try{
                String value=plans.load("list");
                return value.isEmpty()?"[]":value;
            }catch(Exception e){return "[]";}
        }
        @JavascriptInterface public void stopJobs(){
            getSharedPreferences("sync-auto",0).edit().clear().apply();
            for(int i=0;i<3;i++)getSystemService(android.app.job.JobScheduler.class).cancel(WorkspaceJob.ID+i);
        }

        private int opened57=-1;
        private String revision57;
        private DraftStore store57(int profile){return new DraftStore(CampusActivity.this,"sit-campus57-"+profile);}
        @JavascriptInterface public String read57(int profile){
            synchronized(CampusActivity.class){
                opened57=-1;revision57=null;
                if(profile<0||profile>2)return "!";
                try{
                    String raw=store57(profile).load("term");
                    revision57=DraftStore.hash(raw);opened57=profile;return raw;
                }catch(Exception ex){return "!";}
            }
        }
        @JavascriptInterface public boolean save57(int profile,String value){
            synchronized(CampusActivity.class){
                if(profile!=opened57||revision57==null||value==null||value.length()>64000)return false;
                try{
                    DraftStore vault=store57(profile);
                    if(!revision57.equals(DraftStore.hash(vault.load("term"))))return false;
                    JSONObject obj=new JSONObject(value);
                    obj.getJSONArray("rules");obj.getJSONArray("courses");obj.getJSONArray("agenda");
                    vault.save("term",value);
                    if(!value.equals(vault.load("term")))return false;
                    revision57=DraftStore.hash(value);return true;
                }catch(Exception ex){return false;}
            }
        }
        @JavascriptInterface public void sit57(){pick52(357,"application/pdf");}
        @JavascriptInterface public void site57(int id){
            if(id!=0&&id!=1)return;
            String address=id==1?"https://info.sit.edu.cn/bmfw/bszn/tw.htm":"https://www.sit.edu.cn/";
            runOnUiThread(()->{
                try{startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(address)));}
                catch(Exception missing){android.widget.Toast.makeText(CampusActivity.this,"请在浏览器打开 "+address,1).show();}
            });
        }
        @JavascriptInterface public void table52(){pick52(352,"*/*");}
        @JavascriptInterface public void locate56(String digest,int page){
            if(digest==null||!digest.matches("[0-9a-f]{64}")||page<0)return;
            runOnUiThread(()->{expected56=digest;page56=page;pick52(356,"application/pdf");});
        }
        @JavascriptInterface public void pdf52(){pick52(353,"application/pdf");}
        @JavascriptInterface public void choose(){
            runOnUiThread(()->{
                android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*");
                try{startActivityForResult(i,301);}catch(Exception e){reply("onDocument","","系统文件选择器不可用");}
            });
        }
        @JavascriptInterface public String network(){
            try{
                android.net.ConnectivityManager manager=getSystemService(android.net.ConnectivityManager.class);
                JSONArray ips=new JSONArray();
                for(android.net.Network n:manager.getAllNetworks()){
                    android.net.NetworkCapabilities caps=manager.getNetworkCapabilities(n);
                    android.net.LinkProperties props=manager.getLinkProperties(n);
                    if(caps==null||props==null||caps.hasTransport(4)||(!caps.hasTransport(1)&&!caps.hasTransport(3)))continue;
                    for(android.net.LinkAddress a:props.getLinkAddresses()){
                        java.net.InetAddress ip=a.getAddress();
                        if(ip instanceof java.net.Inet4Address&&ip.isSiteLocalAddress())ips.put(ip.getHostAddress());
                    }
                }
                return new JSONObject().put("ips",ips).put("paired",!trust.load(WorkspaceJob.slot(current)).isEmpty()).toString();
            }catch(Exception e){return "";}
        }
        @JavascriptInterface public String invitation(){return RoomLink.key();}
        @JavascriptInterface public void stopTransfer(){runOnUiThread(CampusActivity.this::cancelTransfer);}
        @JavascriptInterface public boolean forget(){
            try{
                unschedule();
                synchronized(WorkspaceArchive.class){
                    if(!WorkspaceJob.inbox(CampusActivity.this).load(WorkspaceJob.slot(current)).isEmpty())return false;
                    trust.remove("alias"+current);
                    trust.remove("role"+current);additions(current,"");
                    trust.remove(WorkspaceJob.slot(current));
                    getSharedPreferences("sync-state",0).edit().remove(WorkspaceJob.slot(current)).apply();
                }
                return true;
            }catch(Exception e){return false;}
        }
        @JavascriptInterface public void transfer(String ip,boolean host,String invitation,String kind,String inventory,String rows){
            runOnUiThread(()->{
                cancelTransfer();
                int index=current;String selected=WorkspaceJob.slot(index);
                StudyLink active=new StudyLink();transfer=active;
                new Thread(()->{
                    try{
                        String stored=trust.load(selected);boolean first=stored.isEmpty();
                        if(host){
                            String tag=WorkspaceJob.tag(first?invitation:stored);
                            runOnUiThread(()->{
                                if(transfer==active){
                                    advertiser=new NearbyCircle(CampusActivity.this,true);
                                    advertiser.advertise(tag);
                                }
                            });
                        }
                        if(first&&invitation.isEmpty())throw new java.io.IOException();
                        String[] response=active.run(ip,host,first?invitation:stored,first,kind,inventory,rows);
                        runOnUiThread(()->{
                            if(transfer!=active)return;
                            stopAdvertising();transfer=null;
                            try{
                                if(first)trust.save(selected,response[0]);
                                trust.save("role"+index,host?"wait":"join");
                                reply("onTransfer",response[1],response[2]);
                            }catch(Exception e){reply("onTransfer","","");}
                        });
                    }catch(Exception e){
                        runOnUiThread(()->{if(transfer==active){stopAdvertising();transfer=null;reply("onTransfer","","");}});
                    }
                },"study-peer").start();
            });
        }
        private String revision;
        private android.content.SharedPreferences historyIndex(){
            return getSharedPreferences("study-history-v1",0);
        }
        private String stamp(int slot){return historyIndex().getString("day"+slot,"");}
        private String anchor(int slot,int bank){return (bank==0?"daily":"anchor")+slot;}
        private void snapshot(String raw){
            try{
                String today=java.time.LocalDate.now().toString();
                int last=historyIndex().getInt("last",6);
                int slot=today.equals(stamp(last))?last:(last+1)%7;
                int bank=historyIndex().getInt("bank"+slot,0);
                String base="";
                if(today.equals(stamp(slot))){
                    try{base=book.load(anchor(slot,bank));}catch(Exception ignored){}
                }
                String patch=base.isEmpty()?"":DailyDelta.encode(base,raw);
                boolean delta=!patch.isEmpty()&&patch.length()<raw.length();
                int part=1-historyIndex().getInt("part"+slot,0);
                if(delta){
                    book.save("diff"+slot+"-"+part,patch);
                }else{
                    bank=1-bank;
                    book.save(anchor(slot,bank),raw);
                }
                if(!historyIndex().edit().putString("day"+slot,today).putInt("last",slot)
                    .putInt("bank"+slot,bank).putInt("part"+slot,part).putBoolean("delta"+slot,delta)
                    .putString("digest"+slot,DraftStore.hash(raw)).commit())throw new java.io.IOException();
            }catch(Exception e){
                runOnUiThread(()->android.widget.Toast.makeText(CampusActivity.this,
                    "已保存本机数据，自动备份失败，请手动导出",android.widget.Toast.LENGTH_LONG).show());
            }
        }
        @JavascriptInterface public String history(){
            synchronized(WorkspaceArchive.class){
                JSONArray entries=new JSONArray();
                int last=historyIndex().getInt("last",6);
                for(int i=0;i<7;i++){
                    int n=(last+7-i)%7;
                    if(!stamp(n).isEmpty())entries.put(n+"|"+stamp(n));
                }
                return entries.toString();
            }
        }
        @JavascriptInterface public String historyItem(int n,String day){
            synchronized(WorkspaceArchive.class){
                try{
                    if(n<0||n>=7||day.isEmpty()||!day.equals(stamp(n)))return "";
                    android.content.SharedPreferences index=historyIndex();
                    String raw=book.load(anchor(n,index.getInt("bank"+n,0)));
                    if(index.getBoolean("delta"+n,false)){
                        raw=DailyDelta.apply(raw,book.load("diff"+n+"-"+index.getInt("part"+n,0)));
                    }
                    String expected=index.getString("digest"+n,"");
                    return expected.isEmpty()||expected.equals(DraftStore.hash(raw))?raw:"";
                }catch(Exception e){return "";}
            }
        }
        @JavascriptInterface public String read(){
            synchronized(WorkspaceArchive.class){
                try{String raw=book.load("book");revision=DraftStore.hash(raw);return raw;}
                catch(Exception ex){revision=null;return "!";}
            }
        }
        @JavascriptInterface public String previous(){
            synchronized(WorkspaceArchive.class){
                try{return book.load("before-restore");}catch(Exception e){return "";}
            }
        }
        @JavascriptInterface public boolean receive(int n,String kind,String raw,String value){
            synchronized(WorkspaceArchive.class){
                try{
                    if(n<0||n>2||kind.isEmpty()||!kind.equals(getSharedPreferences("sync-auto",0).getString("merge"+n,"")))return false;
                    if(!raw.equals(WorkspaceJob.inbox(CampusActivity.this).load(WorkspaceJob.slot(n))))return false;
                    return persist(value,false);
                }catch(Exception e){return false;}
            }
        }
        @JavascriptInterface public boolean save(String value){return persist(value,false);}
        @JavascriptInterface public boolean restore(String value){return persist(value,true);}
        private boolean persist(String value,boolean restoring){
            try{
                new JSONObject(value);
                synchronized(WorkspaceArchive.class){
                    String old=book.load("book");
                    if(!DraftStore.hash(old).equals(revision))return false;
                    if(restoring&&!old.isEmpty()){
                        book.save("before-restore",old);
                        if(!old.equals(book.load("before-restore")))return false;
                    }
                    String next=DraftStore.hash(value);
                    book.save("book",value);
                    revision=next;
                    try{AutoDraft.prune(CampusActivity.this,new JSONObject(old.isEmpty()?"{}":old),new JSONObject(value),restoring);}catch(Exception ignored){}
                    try{MissionJob.prune(CampusActivity.this,new JSONObject(value),restoring);}catch(Exception ignored){}
                    if(!restoring){snapshot(value);WorkspaceJob.changed(CampusActivity.this);}
                    return true;
                }
            }
            catch(Exception ex){return false;}
        }
        @JavascriptInterface public String addPlan(String key,String title,String due,String project){
            try{
                if(!key.matches("[a-zA-Z0-9:-]{1,120}")||title.trim().isEmpty()||title.length()>120||project.length()>32)return "请核对标题长度";
                if(!due.isEmpty())LocalDate.parse(due);
                String raw=plans.load("list");
                JSONArray rows=raw.isEmpty()?new JSONArray():new JSONArray(raw);
                for(int i=0;i<rows.length();i++)if(key.equals(rows.getJSONObject(i).optString("campusKey")))return "已在个人计划中";
                rows.put(new JSONObject().put("id","campus:"+key).put("campusKey",key).put("title",title)
                    .put("project",project).put("due",due).put("start","").put("done",false));
                plans.save("list",rows.toString());DeskWidget.refresh(CampusActivity.this);return "已加入个人计划";
            }catch(Exception ex){return "未写入，请核对日期或检查存储空间";}
        }
        @JavascriptInterface public void exit(){runOnUiThread(CampusActivity.this::finish);}
    }
    private DraftStore trust;
    private StudyLink transfer;
    private void cancelTransfer(){
        stopAdvertising();if(scan!=null)scan.stop();
        if(transfer!=null){transfer.close();transfer=null;}
    }
    void reply(String name,String a,String b){
        runOnUiThread(()->{if(web!=null)web.evaluateJavascript("window."+name+" && window."+name+"("+JSONObject.quote(a)+","+JSONObject.quote(b)+")",null);});
    }
    private void pick52(int request,String type){
        runOnUiThread(()->{try{startActivityForResult(new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType(type),request);}
            catch(Exception ex){android.widget.Toast.makeText(this,"无法打开系统文件选择器",1).show();}});
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request>=311&&request<=316){if(assistant!=null)assistant.result(request,result,data);return;}
        if(request==357){
            if(result!=RESULT_OK||data==null||data.getData()==null)return;
            android.net.Uri source=data.getData();
            if(!"content".equals(source.getScheme()))return;
            new Thread(()->{
                try(java.io.InputStream in=getContentResolver().openInputStream(source)){
                    String rows=Sit57.parse(PublicLibrary.read(in,2000000));
                    reply("onSit57",rows,"");
                }catch(Exception ex){reply("onSit57","","无法完整识别，未写入。请选择上应大个人横版周课表原件或使用 CSV 入口。");}
            },"sit-term").start();return;
        }
        if(request==356){
            String expected=expected56;expected56=null;
            if(expected!=null&&result==RESULT_OK&&data!=null&&data.getData()!=null)
                Pdf52.openLinked(this,data.getData(),expected,page56);
            else if(expected==null)android.widget.Toast.makeText(this,"请重新从卡片定位原件",1).show();
            return;
        }
        if((request==352||request==353)&&result==RESULT_OK&&data!=null&&data.getData()!=null){
            android.net.Uri source=data.getData();
            if(!"content".equals(source.getScheme()))return;
            if(request==353){Pdf52.open(this,source);return;}
            new Thread(()->{
                try(java.io.InputStream in=getContentResolver().openInputStream(source)){
                    reply("onTable52",java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(PublicLibrary.read(in,500000))).toString(),"");
                }catch(Exception ex){reply("onTable52","","请选择不超过 500 KB 的 UTF-8 CSV");}
            }).start();return;
        }
        if(request!=301||result!=RESULT_OK||data==null||data.getData()==null)return;
        android.net.Uri uri=data.getData();
        if(!"content".equals(uri.getScheme()))return;
        new Thread(()->{
            java.io.File tmp=null;
            try{
                String name;
                try(android.database.Cursor cur=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
                    if(cur==null||!cur.moveToFirst())throw new java.io.IOException();
                    name=cur.getString(0);
                }
                String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(java.util.Locale.ROOT);
                String text;
                if(ext.equals("md")||ext.equals("txt")){
                    try(java.io.InputStream in=getContentResolver().openInputStream(uri)){
                        text=WordText.checked(java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(
                            java.nio.ByteBuffer.wrap(PublicLibrary.read(in,800000))).toString());
                    }
                }else{
                    if(!ext.matches("pdf|docx|pptx")){reply("onDocument","","请选择 PDF、DOCX、PPTX、TXT 或 MD");return;}
                    if(ext.equals("pdf")&&android.os.Build.VERSION.SDK_INT<35){reply("onDocument","","PDF 文字提取需 Android 15 或更高版本");return;}
                    tmp=java.io.File.createTempFile("course-", ".tmp",getCacheDir());
                    try(java.io.InputStream in=getContentResolver().openInputStream(uri);java.io.OutputStream out=new java.io.FileOutputStream(tmp)){
                        byte[] buf=new byte[16384];int n,total=0;
                        while((n=in.read(buf))!=-1){if((total+=n)>16777216)throw new java.io.IOException();out.write(buf,0,n);}
                    }
                    text=ext.equals("pdf")?PdfText.read(tmp):ext.equals("docx")?WordText.read(tmp):SlideText.read(tmp);
                }
                if(text.length()>200000)throw new java.io.IOException();
                reply("onDocument",name,text);
            }catch(Exception e){reply("onDocument","","未读取到正文。请检查格式、加密、大小或先对扫描件做文字识别。");}
            finally{if(tmp!=null)tmp.delete();}
        },"course-import").start();
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);
        if(assistant!=null&&request==AssistantTools.CAMERA&&grants.length>0&&grants[0]==0)assistant.photo(true);
    }
    private WorkspaceJob.Watch watcher;
    @Override protected void onStart(){
        super.onStart();watcher=new WorkspaceJob.Watch(this);watcher.start();
    }
    @Override protected void onStop(){
        if(watcher!=null)watcher.stop();super.onStop();
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        trust=new DraftStore(this,"study-peer-v1");book=new DraftStore(this,"campus-v1");plans=new DraftStore(this,"personal-plan-v1");
        web=new WebView(this);web.setSaveEnabled(false);
        web.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        WebSettings s=web.getSettings();s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(false);s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setTextZoom(Math.round(getResources().getConfiguration().fontScale*100));
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail){
                if(view!=web)return true;
                web=null;
                cancelTransfer();
                if(assistant!=null){assistant.destroy();assistant=null;}
                if(view.getParent() instanceof android.view.ViewGroup)
                    ((android.view.ViewGroup)view.getParent()).removeView(view);
                view.destroy();
                if(!isFinishing()&&!isDestroyed()){
                    android.widget.Button retry=new android.widget.Button(CampusActivity.this);
                    retry.setText("页面进程已结束，未保存的输入可能丢失。点此重新打开");
                    retry.setOnClickListener(v->recreate());
                    setContentView(retry);
                }
                return true;
            }

            public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return true;}
            public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                String url=request.getUrl().toString().split("[?]",2)[0];
                for(String asset:new String[]{"campus.html","campus.css","campus.js","study.js","schedule-sync.js","inbox54.js","blocks55.js","deep56.js","school57.js","flow58.js","review59.js","brain.js","wireless.js","workspace.js"}){
                    if(url.equals(ORIGIN+asset))try{
                        return new WebResourceResponse(asset.endsWith(".js")?"text/javascript":asset.endsWith(".css")?"text/css":"text/html",
                            "UTF-8",getAssets().open(asset));
                    }catch(Exception ignored){}
                }
                return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
        });
        assistant=new AssistantTools(this);web.addJavascriptInterface(assistant,"Win");
        web.addJavascriptInterface(new Local(),"Campus");
        android.widget.FrameLayout safe=new android.widget.FrameLayout(this);
        safe.addView(web,-1,-1);
        setContentView(safe);
        web.loadUrl(ORIGIN+"campus.html?tab="+Math.max(0,Math.min(4,getIntent().getIntExtra("tab",0)))+
           "&dark="+getSharedPreferences("desk-style",0).getBoolean("dark",false));
    }
    @Override public void onBackPressed(){if(web!=null)web.evaluateJavascript("window.goBack ? goBack() : Campus.exit()",null);}
    @Override protected void onPause(){if(assistant!=null)assistant.stopFlow();if(web!=null)web.onPause();super.onPause();}
    @Override protected void onResume(){super.onResume();if(web!=null)web.onResume();}
    @Override protected void onDestroy(){if(flight55!=null)flight55.dismiss();cancelTransfer();if(assistant!=null)assistant.destroy();if(web!=null){web.removeJavascriptInterface("Win");web.removeJavascriptInterface("Campus");web.destroy();web=null;}super.onDestroy();}
}
