package cn.winnerclub.assistant.pilot;

import android.app.job.*;
import android.content.*;
import android.net.Uri;
import android.util.Base64;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Shares one serialized encrypted cache with the UI. No administrator transfer credentials. */
public final class CloudJob extends JobService {
    static void restoreJob(Context c){
        Context app=c.getApplicationContext();
        queue.execute(()->{try{
            JSONObject s=load(app);
            if(s!=null){
                if(s.optBoolean("auto")){schedule(app,true);catchUp(app,s);}
                if(s.getJSONObject("user").has("created_at")){
                    JSONArray q=new Queue46(app,s).entries;
                    for(int i=0;i<q.length();i++)if("waiting".equals(q.getJSONObject(i).optString("status"))){Queue46.schedule(app);break;}
                }
            }
        }catch(Exception ignored){}});
    }
    static final int RECOVER=50017;
    static boolean due50(long now,long last){
        return Sync51.due(now,last,300000L);
    }
    static boolean missedWindow(JSONObject s,long now){
        long last=s.optLong("at");
        return Sync51.needsRefresh(now,last,s.optInt("partial")>0,s.optBoolean("pin",true),s.optInt("missed"));
    }
    static void catchUp(Context c,JSONObject s){
        if(!s.optBoolean("auto")||!missedWindow(s,System.currentTimeMillis()))return;
        JobScheduler js=c.getSystemService(JobScheduler.class);
        if(js.getPendingJob(RECOVER)==null)js.schedule(new JobInfo.Builder(RECOVER,new ComponentName(c,CloudJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setMinimumLatency(2000)
            .setBackoffCriteria(60000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
    }
    static final int ID=45017;
    static final ExecutorService queue=Executors.newSingleThreadExecutor();
    static final String DEFAULT="";
    static final String[] paths={"tasks","projects","competitions","notifications","members","mentors",
        "knowledge/assets","attachments","tickets","decisions","cooperations","mall/products","mall/orders",
        "points/logs","activity-proposals","project/closures","task/claims"};
    static final String[] titles={"待办","项目","比赛","公告","成员","导师","知识库","附件","工单","决策","合作",
        "商城","兑换记录","积分明细","活动提案","项目结项","认领记录"};
    static final int MAX=6*1024*1024;
    static final class Expired extends IOException {}
    static final class Denied extends IOException {}
    static String origin(String input)throws Exception{
        URI uri=new URI(input.trim());
        if(uri.getHost()==null||!("https://"+uri.getHost()).equals(input.trim()))throw new IOException("HTTPS");
        return input.trim();
    }
    static byte[] request(String site,String path,String token,byte[] body,String type,int limit)throws Exception{
        HttpsURLConnection c=(HttpsURLConnection)new URL(origin(site)+path).openConnection();
        try{
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(8000);c.setReadTimeout(25000);
            if(!token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);
            if(body!=null){
                c.setRequestMethod("POST");c.setRequestProperty("Content-Type",type);
                c.setDoOutput(true);c.setFixedLengthStreamingMode(body.length);
                try(OutputStream out=c.getOutputStream()){out.write(body);}
            }
            int code=c.getResponseCode();
            if(code==401)throw new Expired();
            if(code==403)throw new Denied();
            if(code!=200)throw new IOException("HTTP "+code);
            try(InputStream in=c.getInputStream()){return PublicLibrary.read(in,limit);}
        }finally{c.disconnect();}
    }
    static JSONObject post(String site,String path,String token,JSONObject data)throws Exception{
        return new JSONObject(new String(request(site,path,token,data.toString().getBytes(StandardCharsets.UTF_8),
            "application/json; charset=utf-8",MAX),StandardCharsets.UTF_8));
    }
    static DraftStore store(Context c){return new DraftStore(c,"cloud45-device");}
    static DraftStore files(Context c,JSONObject state)throws Exception{
        return new DraftStore(c,"cloud45-"+DraftStore.hash(state.getString("site")+"|"+state.getString("token")));
    }
    static JSONObject load(Context c)throws Exception{return readSession(c,true);}
    static JSONObject peek(Context c)throws Exception{return readSession(c,false);}
    private static JSONObject readSession(Context c,boolean cleanup)throws Exception{
        String raw=store(c).load("account");
        if(raw.isEmpty())return null;
        JSONObject state=new JSONObject(raw);
        long now=System.currentTimeMillis();
        if(now<state.getLong("issued")||now-state.getLong("issued")>=86400000L){
            if(cleanup)forget(c,state);throw new Expired();
        }
        return state;
    }
    static void forget(Context c,JSONObject state)throws Exception{
        c.getSystemService(JobScheduler.class).cancel(ID);
        c.getSystemService(JobScheduler.class).cancel(Queue46.RETRY);
        c.stopService(new Intent(c,Live47.class));
        c.getSystemService(android.app.NotificationManager.class).cancel(Live47.NEWS);
        c.getSystemService(JobScheduler.class).cancel(RECOVER);
        if(state!=null)Vendor49.invalidate(c,state);
        store(c).remove("account");
        if(state!=null)files(c,state).clear();
    }
    static void schedule(Context c,boolean enable){
        JobScheduler scheduler=c.getSystemService(JobScheduler.class);
        if(!enable){scheduler.cancel(RECOVER);scheduler.cancel(ID);return;}
        JobInfo pending=scheduler.getPendingJob(ID);
        if(pending==null||!pending.isPersisted()||pending.getIntervalMillis()!=900000L){
            JobInfo job=new JobInfo.Builder(ID,new ComponentName(c,CloudJob.class))
              .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setPeriodic(15*60*1000L).build();
            if(scheduler.schedule(job)!=JobScheduler.RESULT_SUCCESS)throw new IllegalStateException();
        }
    }
    static JSONObject postOrGetMe(JSONObject s)throws Exception{
        byte[] raw=request(s.getString("site"),"/api/auth/me",s.getString("token"),null,null,262144);
        return new JSONObject(new String(raw,StandardCharsets.UTF_8)).getJSONObject("user");
    }
    static void login(Context c,String site,String user,String password,boolean automatic)throws Exception{
        if(load(c)!=null)throw new IllegalStateException();
        JSONObject r=post(site,"/api/auth/login","",new JSONObject().put("username",user).put("password",password));
        if(!r.optBoolean("success")||!r.optString("token").matches("[0-9a-f]{64}"))throw new Expired();
        if(r.optBoolean("must_change_password"))throw new SecurityException();
        JSONObject s=new JSONObject().put("site",site).put("user",r.getJSONObject("user")).put("token",r.getString("token"))
            .put("issued",System.currentTimeMillis()).put("auto",automatic).put("rows",new JSONObject())
            .put("hashes",new JSONObject()).put("saved",new JSONObject());
        store(c).save("account",s.toString());
        schedule(c,automatic);
        refresh(c,s);
    }
    static String fileKey(JSONObject r)throws Exception{
        return DraftStore.hash(r.getString("id")+"|"+r.optString("version")+"|"+r.optString("last_updated"));
    }
    static void removeFile(DraftStore disk,String key,int pieces)throws Exception{
        for(int i=0;i<pieces;i++)disk.remove(key+"."+i);
    }
    static List<String> keys(JSONObject obj){
        List<String> keys=new ArrayList<>();for(Iterator<String> it=obj.keys();it.hasNext();)keys.add(it.next());return keys;
    }
    interface Source {
        default boolean chunked(){return false;}
        JSONObject feed(JSONObject session)throws Exception;
        byte[] attachment(JSONObject session,String id)throws Exception;
    }
    static JSONObject refresh(Context c,JSONObject s)throws Exception{
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        try{Queue46.flush(c,s);}catch(Expired e){forget(c,s);throw e;}
        catch(InterruptedException stopped){throw stopped;}
        catch(Exception pending){Queue46.schedule(c);}
        if(Thread.currentThread().isInterrupted())throw new InterruptedException();
        return refresh(c,s,new Source(){
            public boolean chunked(){return true;}
            public JSONObject feed(JSONObject account)throws Exception{
                return post(account.getString("site"),"/winner-sync/v2/feed",account.getString("token"),account.getJSONObject("hashes"));
            }
            public byte[] attachment(JSONObject account,String id)throws Exception{
                return request(account.getString("site"),"/api/attachment/download?id="+Uri.encode(id),
                    account.getString("token"),null,null,12*1024*1024);
            }
        });
    }
    static JSONObject refresh(Context c,JSONObject s,Source source)throws Exception{
        try{
            JSONObject delta=source.feed(s);
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            JSONObject user=delta.getJSONObject("user");
            if(!s.getJSONObject("user").getString("username").equals(user.getString("username"))
                    ||(s.getJSONObject("user").has("created_at")&&!s.getJSONObject("user").optString("created_at").equals(user.optString("created_at"))))throw new Expired();
            // Keep the last complete view intact when a delta is missing a required section.
            JSONObject hashes=delta.getJSONObject("hashes"),changed=delta.getJSONObject("changed");
            JSONObject oldRows=s.getJSONObject("rows");
            JSONObject rows=new JSONObject(oldRows,keys(oldRows).toArray(new String[0]));
            for(String path:paths){
                if(!hashes.has(path))rows.remove(path);
                else if(changed.has(path))rows.put(path,changed.getJSONArray(path));
                else if(!rows.has(path))throw new IOException();
            }
            int unavailable=delta.getJSONArray("unavailable").length();
            JSONArray assets=rows.optJSONArray("attachments");
            Map<String,JSONObject> allowed=new HashMap<>();
            if(assets!=null)for(int i=0;i<assets.length();i++){
                JSONObject a=assets.getJSONObject(i);allowed.put(fileKey(a),a);
            }
            s.put("hashes",hashes).put("user",user).put("rows",rows).put("at",System.currentTimeMillis())
             .put("changes",changed.length()).put("partial",unavailable);
            if(!s.optBoolean("pin"))s.put("missed",0);
            DraftStore disk=files(c,s);
            JSONObject saved=s.getJSONObject("saved");
            JSONObject pending=s.optJSONObject("partialFiles");
            if(pending!=null)for(String key:keys(pending)){
                if(!allowed.containsKey(key)){
                    removeFile(disk,key,pending.optInt(key));pending.remove(key);
                }
            }
            for(String key:keys(saved)){
                if(!allowed.containsKey(key)){
                    removeFile(disk,key,saved.getJSONObject(key).optInt("parts"));saved.remove(key);
                }
            }
            store(c).save("account",s.toString());
            if(s.optBoolean("pin")){
                long used=0;
                for(Iterator<String> it=saved.keys();it.hasNext();)used+=saved.getJSONObject(it.next()).optLong("size");
                int missed=0;
                for(Map.Entry<String,JSONObject> entry:allowed.entrySet()){
                    String key=entry.getKey();
                    if(saved.has(key))continue;
                    if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                    int parts=0;
                    try{
                        if(used>=96*1024*1024)throw new IOException();
                        if(source.chunked()){
                            Queue46.download(c,s,key,entry.getValue().getString("id"),disk,96L*1024*1024-used);
                            used+=saved.getJSONObject(key).optLong("size");continue;
                        }
                        byte[] data=source.attachment(s,entry.getValue().getString("id"));
                        if(data.length==0||used+data.length>48*1024*1024)throw new IOException();
                        for(int pos=0;pos<data.length;pos+=262144){
                            int size=Math.min(262144,data.length-pos);
                            disk.save(key+"."+parts,Base64.encodeToString(data,pos,size,Base64.NO_WRAP));parts++;
                        }
                        saved.put(key,new JSONObject().put("parts",parts).put("size",data.length).put("digest",PublicLibrary.digest(data)));
                        store(c).save("account",s.toString());used+=data.length;
                    }catch(Expired e){throw e;}
                    catch(InterruptedException stopped){throw stopped;}
                    catch(Exception e){saved.remove(key);removeFile(disk,key,parts);missed++;}
                }
                s.put("missed",missed);
                store(c).save("account",s.toString());
            }
            if(source.chunked())Devices49.pulse(c,s,Devices49.visible?"active":Live47.active?"live":"sync",true);
            return s;
        }catch(Expired|Denied e){forget(c,s);throw new Expired();}
    }
    static byte[] read(Context c,JSONObject s,String key)throws Exception{
        JSONObject meta=s.getJSONObject("saved").getJSONObject(key);
        DraftStore disk=files(c,s);
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        for(int i=0;i<meta.getInt("parts");i++)buffer.write(Base64.decode(disk.load(key+"."+i),Base64.NO_WRAP));
        byte[] data=buffer.toByteArray();
        if(!PublicLibrary.digest(data).equals(meta.getString("digest")))throw new IOException();
        return data;
    }
    private final Map<Integer,Future<?>> jobs=new HashMap<>();
    private final Map<Integer,JobParameters> activeJobs=new HashMap<>();
    private final android.os.Handler main=new android.os.Handler(android.os.Looper.getMainLooper());
    private void complete(JobParameters p,boolean retry){
        if(activeJobs.get(p.getJobId())!=p)return;
        activeJobs.remove(p.getJobId());
        jobs.remove(p.getJobId());
        jobFinished(p,retry);
    }
    @Override public boolean onStartJob(JobParameters params){
        int id=params.getJobId();
        activeJobs.put(id,params);
        Future<?> previousJob=jobs.remove(id);
        if(previousJob!=null)previousJob.cancel(true);
        jobs.put(id,queue.submit(()->{
            boolean again=false;
            try{
                JSONObject s=load(this);
                if(s!=null){
                    if(params.getJobId()==Queue46.RETRY){
                        boolean submitted=Queue46.flush(this,s);
                        Live47.revision++;
                        if(submitted){
                            refresh(this,s);
                            Live47.revision++;
                            if(s.optBoolean("auto")&&!Live47.healthy())Live47.scheduled(this,s);
                        }
                    }else if(s.optBoolean("auto")&&(!Live47.healthy()||missedWindow(s,System.currentTimeMillis()))&&(params.getJobId()!=RECOVER||missedWindow(s,System.currentTimeMillis()))){
                        refresh(this,s);
                        Live47.revision++;
                        if(!Live47.healthy())Live47.scheduled(this,s);
                    }
                }
            }catch(Expired e){
                try{JSONObject old=load(this);if(old!=null)forget(this,old);}catch(Exception ignored){}
            }catch(Exception ignored){again=true;}finally{boolean retry=again;main.post(()->complete(params,retry));}
        }));return true;
    }
    @Override public boolean onStopJob(JobParameters params){
        if(activeJobs.get(params.getJobId())!=params)return true;
        activeJobs.remove(params.getJobId());
        Future<?> task=jobs.remove(params.getJobId());
        if(task!=null)task.cancel(true);
        return true;
    }
}
