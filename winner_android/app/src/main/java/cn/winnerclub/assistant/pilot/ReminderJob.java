package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.*;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.time.LocalDate;
import java.util.Iterator;
import org.json.JSONObject;

/** Explicit opt-in. Only authenticated summaries; no titles or message bodies on the lock screen. */
public final class ReminderJob extends JobService {
    static final int ID=12012, REQUEST=112;
    static final String CHANNEL="winner.group.activity";
    private volatile Thread running;

    static boolean enabled(Context c){
        return c.getSystemService(JobScheduler.class).getPendingJob(ID)!=null;
    }
    static boolean allowed(Context c){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        NotificationChannel ch=nm.getNotificationChannel(CHANNEL);
        return nm.areNotificationsEnabled() && (ch==null || ch.getImportance()!=NotificationManager.IMPORTANCE_NONE)
            && (Build.VERSION.SDK_INT<33 || c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")==PackageManager.PERMISSION_GRANTED);
    }
    static void disable(Context c){
        c.getSystemService(JobScheduler.class).cancel(ID);
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        for(android.service.notification.StatusBarNotification n:nm.getActiveNotifications())
            if(n.getId()==ID)nm.cancel(n.getTag(),ID);
    }
    static boolean enable(Context c){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL,"固定群动态",NotificationManager.IMPORTANCE_DEFAULT));
        if(!allowed(c))return false;
        JobInfo job=new JobInfo.Builder(ID,new ComponentName(c,ReminderJob.class))
            .setPeriodic(15*60*1000L).build();
        return c.getSystemService(JobScheduler.class).schedule(job)==JobScheduler.RESULT_SUCCESS;
    }
    static final int REVIEW=19019;
    static final String REVIEW_CHANNEL="winner.review";
    static boolean scheduleReview(Context c,long delay){
        NotificationManager nm=c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(REVIEW_CHANNEL,"运营复盘",NotificationManager.IMPORTANCE_DEFAULT));
        if(!nm.areNotificationsEnabled() || nm.getNotificationChannel(REVIEW_CHANNEL).getImportance()==0)return false;
        JobInfo job=new JobInfo.Builder(REVIEW,new ComponentName(c,ReminderJob.class))
            .setMinimumLatency(delay).setOverrideDeadline(delay+900000L).build();
        return c.getSystemService(JobScheduler.class).schedule(job)==JobScheduler.RESULT_SUCCESS;
    }
    private void notifyReview(){
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(!nm.areNotificationsEnabled())return;
        PendingIntent tap=PendingIntent.getActivity(this,REVIEW,new Intent(this,LocalHubActivity.class),PendingIntent.FLAG_IMMUTABLE);
        nm.notify(REVIEW,new Notification.Builder(this,REVIEW_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Winner 助手")
            .setContentText("到了复盘时间，请解锁管理室查看工作流。")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(tap).setAutoCancel(true).build());
    }
    private boolean localNetwork(){
        ConnectivityManager cm=getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps=cm.getNetworkCapabilities(cm.getActiveNetwork());
        return caps!=null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }
    @Override public boolean onStartJob(JobParameters params){
        if(params.getJobId()==REVIEW){
            try{notifyReview();}catch(SecurityException denied){/* Permission revoked after scheduling. */}
            return false;
        }
        if(!allowed(this) || !localNetwork())return false;
        running=new Thread(()->{
            Thread worker=Thread.currentThread();
            try{
                DraftStore marks=new DraftStore(this,"notice-state-v1");
                JSONObject all=CirclePanel.memberships(this);
                for(Iterator<String> it=all.keys();it.hasNext() && worker==running;){
                    String group=it.next();
                    try{
                        JSONObject device=all.getJSONObject(group);
                        JSONObject info=Circle.exchange(device,new JSONObject().put("op","inbox"));
                        if(worker!=running || !allowed(this))break;
                        JSONObject current=CirclePanel.memberships(this).optJSONObject(group);
                        if(current==null || !current.optString("id").equals(device.optString("id")))continue;
                        boolean news=info.getLong("seq")>current.optLong("last");
                        boolean jobs=!info.getString("stamp").equals(current.optString("seenJobs"))
                                && (info.optInt("total")>0 || current.has("seenJobs"));
                        String watch=new DraftStore(this,"resource-watch-v1").load(device.getString("id"));
                        String version=info.optString("resourceStamp");
                        boolean resource=!version.isEmpty()&&!watch.isEmpty()&&!version.equals(watch);
                        boolean due=info.optInt("urgent")>0;
                        String signature=DraftStore.hash(current.getString("id")+"|"+info.getLong("seq")+"|"
                                +info.getString("stamp")+"|"+(resource?version:"")+"|"+(due?LocalDate.now().toString():""));
                        NotificationManager nm=getSystemService(NotificationManager.class);
                        if(!news && !jobs && !due && !resource){nm.cancel(group,ID);continue;}
                        if(signature.equals(marks.load(group)))continue;
                        Intent intent=new Intent(this,LocalHubActivity.class).putExtra("inbox",true)
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
                        PendingIntent tap=PendingIntent.getActivity(this,ID,intent,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
                        Notification n=new Notification.Builder(this,CHANNEL)
                            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Winner 助手")
                            .setContentText(due?"有近期截止事项，请打开消息页查看":"固定群有新动态，点击查看")
                            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(tap).setAutoCancel(true).build();
                        if(worker!=running)break;
                        nm.notify(group,ID,n);marks.save(group,signature);
                    }catch(Exception offline){/* Independent groups may be unavailable. */}
                }
            }catch(Exception unavailable){/* Leave unread positions unchanged. */}
            finally{
                new Handler(Looper.getMainLooper()).post(()->{
                    if(running==worker){running=null;jobFinished(params,false);}
                });
            }
        },"WinnerReminder");
        running.start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){
        if(params.getJobId()==REVIEW)return false;
        Thread worker=running;running=null;
        if(worker!=null)worker.interrupt();
        return false;
    }
}
