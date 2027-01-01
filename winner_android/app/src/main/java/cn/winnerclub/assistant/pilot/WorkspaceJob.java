package cn.winnerclub.assistant.pilot;

import android.app.job.*;
import android.content.*;
import android.net.*;
import org.json.*;
import java.util.*;
import java.net.Inet4Address;
import java.util.concurrent.*;

/** Scheduled work only stages authenticated deltas; the foreground UI owns every merge. */
public final class WorkspaceJob extends JobService {
    static final int ID=31410;
    static final ConcurrentHashMap<Integer,String> phase=new ConcurrentHashMap<>();
    static final AtomicWindow window=new AtomicWindow();
    static final class AtomicWindow {
        volatile long until;
        void open(){until=android.os.SystemClock.elapsedRealtime()+45000;}
        boolean live(){return android.os.SystemClock.elapsedRealtime()<until;}
    }
    static String slot(int n){return n==0?"peer":"peer"+n;}
    static String tag(String secret)throws Exception{return DraftStore.hash("study-nsd:"+secret).substring(0,12);}
    static DraftStore inbox(Context c){return new DraftStore(c,"study-inbox");}
    static String ip(Context c){
        ConnectivityManager m=c.getSystemService(ConnectivityManager.class);
        for(Network n:m.getAllNetworks()){
            NetworkCapabilities a=m.getNetworkCapabilities(n);LinkProperties p=m.getLinkProperties(n);
            if(p==null||a==null||a.hasTransport(4)||!(a.hasTransport(1)||a.hasTransport(3)))continue;
            for(LinkAddress l:p.getLinkAddresses())if(l.getAddress() instanceof Inet4Address&&l.getAddress().isSiteLocalAddress())
                return l.getAddress().getHostAddress();
        }
        return "";
    }
    /** Foreground rendezvous plus network-constrained jobs after changes. */
    static final class Watch {
        final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
        final Context app;
        volatile boolean active;
        boolean enabled(){
            android.content.SharedPreferences prefs=app.getSharedPreferences("sync-auto",0);
            for(int i=0;i<3;i++)if(prefs.getBoolean("live"+i,false)&&!prefs.getString(slot(i),"").isEmpty())return true;
            return false;
        }
        final android.content.SharedPreferences.OnSharedPreferenceChangeListener listener=(prefs,key)->{
            if(active&&(key==null||key.startsWith("live")||key.startsWith("peer"))){
                handler.removeCallbacks(this.pulse);
                if(enabled())handler.postDelayed(this.pulse,1500);
            }
        };
        Watch(Context owner){app=owner.getApplicationContext();}
        final Runnable pulse=new Runnable(){
            public void run(){
                if(!active||!enabled())return;
                changed(app);
                handler.postDelayed(this,window.live()?15000:65000);
            }
        };
        final ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
            @Override public void onAvailable(Network network){if(active&&enabled())changed(app);}
        };
        void start(){
            active=true;
            app.getSharedPreferences("sync-auto",0).registerOnSharedPreferenceChangeListener(listener);
            if(enabled())handler.postDelayed(pulse,2500);
            try{app.getSystemService(ConnectivityManager.class).registerNetworkCallback(
                new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build(),callback);}catch(RuntimeException ignored){}
        }
        void stop(){
            active=false;
            app.getSharedPreferences("sync-auto",0).unregisterOnSharedPreferenceChangeListener(listener);
            handler.removeCallbacks(pulse);
            try{app.getSystemService(ConnectivityManager.class).unregisterNetworkCallback(callback);}catch(RuntimeException ignored){}
        }
    }
    private static final java.util.concurrent.atomic.AtomicBoolean waiting=new java.util.concurrent.atomic.AtomicBoolean();
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    static void changed(Context c){
        if(!waiting.compareAndSet(false,true))return;
        Context app=c.getApplicationContext();
        worker.execute(()->{
            try{wake(app,true);}catch(RuntimeException ignored){}finally{waiting.set(false);}
        });
    }
    static void wake(Context c){wake(c,false);}
    private static void wake(Context c,boolean liveOnly){
        android.content.SharedPreferences prefs=c.getSharedPreferences("sync-auto",0);
        if(prefs.getAll().isEmpty())return;
        if(liveOnly&&!prefs.getBoolean("live0",false)&&!prefs.getBoolean("live1",false)&&!prefs.getBoolean("live2",false))return;
        try{if(ip(c).isEmpty())return;}catch(RuntimeException unavailable){return;}
        for(int i=0;i<3;i++){
            if(liveOnly&&!prefs.getBoolean("live"+i,false))continue;
            String kind=prefs.getString(slot(i),"");
            if(kind.isEmpty()||c.getSystemService(JobScheduler.class).getPendingJob(ID+i)!=null)continue;
            try{
                synchronized(WorkspaceArchive.class){
                    DraftStore peers=new DraftStore(c,"study-peer-v1");
                    String role=peers.load("role"+i);
                    if(!kind.equals(prefs.getString(slot(i),""))||role.isEmpty()||peers.load(slot(i)).isEmpty()||!inbox(c).load(slot(i)).isEmpty())continue;
                    if(liveOnly&&!prefs.getBoolean("live"+i,false))continue;
                    if(!Sync51.due(System.currentTimeMillis(),prefs.getLong("last"+i,0),liveOnly?12000:60000))continue;
                    if(schedule(c,i,kind,role.equals("wait"),false,true))
                        prefs.edit().putLong("last"+i,System.currentTimeMillis()).apply();
                }
            }catch(Exception ignored){}
        }
    }
    static boolean schedule(Context c,int n,String kind,boolean host,boolean repeat){
        return schedule(c,n,kind,host,repeat,false);
    }
    static synchronized boolean schedule(Context c,int n,String kind,boolean host,boolean repeat,boolean auto){
        if(n<0||n>2||(!kind.equals("cards")&&!kind.equals("schedule")))return false;
        if(host)for(int i=0;i<3;i++){
            JobInfo job=c.getSystemService(JobScheduler.class).getPendingJob(ID+i);
            if(i!=n&&job!=null&&job.getExtras().getBoolean("host"))return false;
        }
        JobInfo.Builder b=new JobInfo.Builder(ID+n,new ComponentName(c,WorkspaceJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY);
        android.os.PersistableBundle props=new android.os.PersistableBundle();
        props.putBoolean("auto",auto);props.putString("kind",kind);props.putBoolean("host",host);
        if(auto)props.putLong("epoch",c.getSharedPreferences("sync-auto",0).getLong("epoch"+n,0));
        b.setExtras(props);
        if(repeat)b.setPeriodic(15*60*1000L);else b.setMinimumLatency(1);
        return c.getSystemService(JobScheduler.class).schedule(b.build())==JobScheduler.RESULT_SUCCESS;
    }
    static String[] snapshot(JSONObject b,boolean cards)throws Exception{
        JSONArray entries=b.getJSONArray(cards?"cards":"events");
        JSONObject clocks=b.optJSONObject(cards?"cardVersions":"clocks");
        if(clocks==null)clocks=new JSONObject();
        Map<String,JSONObject> data=new HashMap<>();
        String[] keys=cards?new String[]{"id","q","a","course","days","due","reps","misses"}:
            new String[]{"id","date","end","kind","name","begin","finish","place","rule","skip"};
        for(int i=0;i<entries.length();i++){
            JSONObject x=entries.getJSONObject(i);String id=x.getString("id");
            data.put(id,new JSONObject(x,keys));
            if(!clocks.has(id))clocks.put(id,new JSONObject().put(b.getString("me"),1));
        }
        StringJoiner index=new StringJoiner("\n"),payload=new StringJoiner("\n");
        for(Iterator<String> it=clocks.keys();it.hasNext();){
            String id=it.next();JSONObject clock=clocks.getJSONObject(id);
            StringJoiner row=new StringJoiner(",");
            for(Iterator<String> v=clock.keys();v.hasNext();){String k=v.next();row.add(k+":"+clock.getLong(k));}
            index.add(id+"\t"+row);
            payload.add(new JSONObject().put("id",id).put("clock",clock)
                .put("event",data.containsKey(id)?data.get(id):JSONObject.NULL).toString());
        }
        return new String[]{index.toString(),payload.toString()};
    }
    private final Map<Integer,Attempt> attempts=new HashMap<>();
    private class Attempt {
        final StudyLink link=new StudyLink();
        final NearbyCircle nsd=new NearbyCircle(WorkspaceJob.this,true);
        final CompletableFuture<String> address=new CompletableFuture<>();
        final JobParameters params;
        final int n;
        volatile boolean stopped;
        Attempt(JobParameters p){params=p;n=p.getJobId()-ID;}
        void stop(){stopped=true;address.complete(null);link.close();nsd.stop();}
        boolean authorized(){
            if(stopped)return false;
            if(!params.getExtras().getBoolean("auto"))return true;
            android.content.SharedPreferences prefs=getSharedPreferences("sync-auto",0);
            return prefs.getLong("epoch"+n,0)==params.getExtras().getLong("epoch",-1)
                &&prefs.getString(slot(n),"").equals(params.getExtras().getString("kind"));
        }
        void run(){
            boolean success=false;String status="未连接，请核对配对、同步范围及两端网络";
            try{
                boolean host=params.getExtras().getBoolean("host");String kind=params.getExtras().getString("kind");
                String key,raw,own=ip(WorkspaceJob.this);
                if(own.isEmpty()){status="没有可用的局域网地址";return;}
                synchronized(WorkspaceArchive.class){
                    if(!inbox(WorkspaceJob.this).load(slot(n)).isEmpty()){status="收件箱尚未处理";return;}
                    key=new DraftStore(WorkspaceJob.this,"study-peer-v1").load(slot(n));
                    raw=new DraftStore(WorkspaceJob.this,"campus-v1").load("book");
                }
                if(key.isEmpty()||raw.isEmpty()||!authorized())throw new Exception();
                String group=tag(key);
                String[] data=snapshot(new JSONObject(raw),kind.equals("cards"));
                getMainExecutorCompat().post(()->{
                    if(stopped)return;
                    phase.put(n,host?"等待对端":"寻找已配对设备");
                    if(host){nsd.advertise(group);address.complete(own);}
                    else nsd.find(group,address::complete);
                });
                String dest=address.get(15,TimeUnit.SECONDS);
                if(dest==null||!authorized())throw new Exception();
                link.permit=this::authorized;
                if(authorized())phase.put(n,host?"等待握手":"正在连接");
                link.connected=()->{if(authorized())phase.put(n,"已连接 · 交换变化");};
                String[] received=link.run(dest,host,key,false,kind,data[0],data[1]);
                synchronized(WorkspaceArchive.class){
                    if(!authorized()||!key.equals(new DraftStore(WorkspaceJob.this,"study-peer-v1").load(slot(n))))return;
                    if(!inbox(WorkspaceJob.this).load(slot(n)).isEmpty())return;
                    if(!received[1].isEmpty())inbox(WorkspaceJob.this).save(slot(n),
                        new JSONObject().put("kind",kind).put("rows",received[1]).toString());
                }
                success=true;status="已发送 "+received[2]+" 项 · "+(received[1].isEmpty()?"没有新变化":"有变化待核对");
            }catch(Exception ignored){}finally{
                final boolean retry=!success&&authorized()&&params.getExtras().getBoolean("auto")&&params.getJobId()>=ID
                    &&getSharedPreferences("sync-auto",0).getString(slot(n),"").equals(params.getExtras().getString("kind"))
                    &&Sync51.retryWindow(System.currentTimeMillis(),getSharedPreferences("sync-auto",0).getLong("last"+n,0))
                    &&status.startsWith("未连接");
                final String message=java.time.LocalDateTime.now().format(
                    java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))+" · "+status;
                getMainExecutorCompat().post(()->{
                    if(attempts.get(params.getJobId())!=this)return;
                    attempts.remove(params.getJobId());phase.remove(n);stop();
                    getSharedPreferences("sync-state",0).edit().putString(slot(n),message).apply();
                    jobFinished(params,retry);DeskWidget.refresh(WorkspaceJob.this);
                });
            }
        }
    }
    private android.os.Handler getMainExecutorCompat(){return new android.os.Handler(getMainLooper());}
    @Override public boolean onStartJob(JobParameters p){
        Attempt a=new Attempt(p);
        Attempt previous=attempts.put(p.getJobId(),a);
        if(previous!=null){previous.stop();phase.remove(previous.n);}
        new Thread(a::run,"workspace-sync").start();return true;
    }
    @Override public boolean onStopJob(JobParameters p){
        Attempt a=attempts.get(p.getJobId());if(a!=null&&a.params==p){attempts.remove(p.getJobId());a.stop();phase.remove(a.n);}return false;
    }
}
