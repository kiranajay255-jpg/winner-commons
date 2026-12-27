package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.os.*;
import org.json.*;
import java.util.concurrent.*;

/** User-initiated live session. Never put names, credentials or message bodies on the lock screen. */
public final class Live47 extends Service {
    static final int RUN=47001, NEWS=47002;
    static volatile boolean active;
    // A foreground notification can survive a suspended socket. Only recent
    // successful watches may suppress the scheduled inbox check.
    private static volatile long lastWatch;
    static boolean recent(boolean running,long now,long last){
        return running&&last>0&&now>=last&&now-last<45000L;
    }
    static boolean healthy(){return recent(active,SystemClock.elapsedRealtime(),lastWatch);}
    static volatile long revision;
    private final ExecutorService receiver=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile boolean closed;
    private String session;
    private static Notification card(Context c,boolean ongoing){
        String channel=ongoing?"live47":"updates47";
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(channel,ongoing?"实时协同状态":"设备消息与资料更新",
            ongoing?NotificationManager.IMPORTANCE_LOW:NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open=PendingIntent.getActivity(c,47,new Intent(c,CloudDesk.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b=new Notification.Builder(c,channel)
            .setSmallIcon(android.R.drawable.stat_notify_sync).setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(!ongoing).setOngoing(ongoing)
            .setContentTitle(ongoing?"Winner · 实时协同":"Winner · 工作区有更新")
            .setContentText(ongoing?"正在同步，最长 1 小时 · 可随时停止":"解锁查看设备消息与最新资料");
        if(ongoing)b.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"停止",
            PendingIntent.getService(c,48,new Intent(c,Live47.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE)).build());
        return b.build();
    }
    static boolean permitted(Context c){
        return (Build.VERSION.SDK_INT<33||c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")==0)
            && c.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }
    static long cursor(JSONArray events,long last)throws Exception{
        for(int i=0;i<events.length();i++)last=Math.max(last,events.getJSONArray(i).getLong(0));
        return Math.max(0,last);
    }
    static JSONArray events(JSONObject s,long after,boolean wait)throws Exception{
        return Queue46.send(s,new JSONObject().put("op","watch").put("after",after).put("wait",wait&&after>=0)).getJSONArray("events");
    }
    // All account mutations run on CloudJob.queue. A stale response cannot replace a new session.
    static void commit(Context c,JSONObject s,long high,boolean changed)throws Exception{
        long old=s.optLong("cursor47",-1);
        if(high>old){
            s.put("cursor47",high);
            CloudJob.store(c).save("account",s.toString());
        }
        if(changed || (old>=0&&high>old)){
            revision++;
            notifyUpdate(c);
        }
    }
    static boolean channelAllowed(Context c,String name){
        try{
            NotificationChannel channel=c.getSystemService(NotificationManager.class).getNotificationChannel(name);
            return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
        }catch(RuntimeException unavailable){return false;}
    }
    static void notifyUpdate(Context c){
        try{
            if(permitted(c)&&channelAllowed(c,"updates47"))
                c.getSystemService(NotificationManager.class).notify(NEWS,card(c,false));
        }catch(RuntimeException ignored){ /* Losing notification permission must not abort sync. */ }
    }
    static boolean observe(JSONObject s,JSONArray rooms)throws Exception{
        int old=s.optInt("unread50",-1),count=unread50(rooms);
        long last=s.optLong("unreadSeq52",-1),high=last;
        boolean supported=false;
        for(int i=0;i<rooms.length();i++){
            JSONObject room=rooms.getJSONObject(i);
            supported|=room.has("unread_seq");
            high=Math.max(high,room.optLong("unread_seq",0));
        }
        s.put("unread50",count);
        if(supported)s.put("unreadSeq52",Math.max(0,high));
        return old>=0&&count>0&&(supported&&last>=0?high>last:count>old);
    }
    static int unread50(JSONArray rooms)throws Exception{
        int count=0;
        for(int i=0;i<rooms.length();i++)count+=Math.max(0,rooms.getJSONObject(i).optInt("unread"));
        return count;
    }
    static void scheduled(Context c,JSONObject s)throws Exception{
        long last=s.optLong("cursor47",-1);
        try{
            commit(c,s,cursor(events(s,last,false),last),s.optInt("changes")>0&&last>=0);
        }catch(CloudJob.Expired|CloudJob.Denied auth){throw auth;}
        catch(Exception unavailable){
            rooms(c,s);
            throw unavailable;
        }
        rooms(c,s);
    }
    private static void rooms(Context c,JSONObject s)throws Exception{
        try{
            JSONObject data=new JSONObject(new String(CloudJob.request(s.getString("site"),"/api/community",
                s.getString("token"),null,"",CloudJob.MAX),"UTF-8")).getJSONObject("data");
            int old=s.optInt("unread50",-1);
            long previous=s.optLong("unreadSeq52",-1);
            boolean changed=observe(s,data.getJSONArray("rooms"));
            if(old!=s.optInt("unread50")||previous!=s.optLong("unreadSeq52",-1))
                CloudJob.store(c).save("account",s.toString());
            if(changed){revision++;notifyUpdate(c);}
        }catch(CloudJob.Expired e){throw e;}catch(Exception ignored){}
    }
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null||"stop".equals(intent.getAction())||!permitted(this)){
            stopSelf();return START_NOT_STICKY;
        }
        if(active)return START_NOT_STICKY;
        try{startForeground(RUN,card(this,true));}catch(RuntimeException unavailable){stopSelf();return START_NOT_STICKY;}
        lastWatch=0;active=true;
        main.postDelayed(()->stopSelf(),3600000L);
        receiver.execute(this::listen);
        return START_NOT_STICKY;
    }
    private void listen(){
        long next=0,deadline=SystemClock.elapsedRealtime()+3600000L;
        int backoff=2;
        while(!closed&&SystemClock.elapsedRealtime()<deadline){
            try{
                JSONObject snapshot=CloudJob.queue.submit(()->CloudJob.load(this)).get();
                if(snapshot==null||!permitted(this)||!channelAllowed(this,"live47"))break;
                if(session==null)session=snapshot.getString("token");
                if(!session.equals(snapshot.optString("token")))break;
                long last=snapshot.optLong("cursor47",-1);
                long high=cursor(events(snapshot,last,next>0),last);
                if(closed||SystemClock.elapsedRealtime()>=deadline)break;
                boolean pull=high>last||SystemClock.elapsedRealtime()>=next;
                if(pull){
                    CloudJob.queue.submit(()->{
                        JSONObject s=CloudJob.load(this);
                        if(!closed&&s!=null&&session.equals(s.optString("token"))){
                            // A large or failed attachment refresh must not delay a received note.
                            boolean fresh=s.optLong("cursor47",-1)>=0&&high>s.optLong("cursor47",-1);
                            commit(this,s,high,false);
                            CloudJob.refresh(this,s);
                            if(!fresh&&s.optInt("changes")>0)commit(this,s,high,true);
                            rooms(this,s);
                        }
                        return true;
                    }).get();
                    next=SystemClock.elapsedRealtime()+60000;
                }
                if(!closed)lastWatch=SystemClock.elapsedRealtime();
                backoff=2;
                Thread.sleep(500);
            }catch(Exception failure){
                Throwable cause=failure instanceof ExecutionException?failure.getCause():failure;
                if(closed||cause instanceof InterruptedException)break;
                if(cause instanceof CloudJob.Expired||cause instanceof CloudJob.Denied){
                    CloudJob.queue.execute(()->{try{
                        JSONObject s=CloudJob.load(this);
                        if(s!=null&&s.optString("token").equals(session))CloudJob.forget(this,s);
                    }catch(Exception ignored){}});
                    break;
                }
                try{Thread.sleep(backoff*1000L);}catch(InterruptedException stop){break;}
                backoff=Math.min(60,backoff*2);
            }
        }
        if(!closed)stopSelf();
    }
    @Override public void onTimeout(int startId,int type){stopSelf();}
    @Override public void onDestroy(){
        closed=true;active=false;lastWatch=0;main.removeCallbacksAndMessages(null);receiver.shutdownNow();
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}
