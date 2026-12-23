package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.os.*;
import org.json.*;

/** Only opaque ids and deadlines leave the encrypted notebook. AutoDraft verifies local one-use authority separately. */
public final class MissionJob extends JobService {
    private static final int BASE=34100;
    private static final String CHANNEL="mission-ready";
    private static boolean ours(JobInfo job){
        return job.getId()>=BASE && job.getId()<BASE+15 &&
            MissionJob.class.getName().equals(job.getService().getClassName());
    }
    static JSONObject pending(JSONObject book,String id){
        JSONArray list=book.optJSONArray("missions");
        if(list!=null)for(int i=0;i<list.length();i++){
            JSONObject x=list.optJSONObject(i);
            if(x==null||!id.equals(x.optString("id")))continue;
            JSONArray steps=x.optJSONArray("steps"),nodes=x.optJSONArray("nodes");
            if(steps!=null&&steps.length()<(nodes==null?3:nodes.length()))return x;
        }
        return null;
    }
    static void prune(Context c,JSONObject book,boolean reset){
        JobScheduler jobs=c.getSystemService(JobScheduler.class);
        for(JobInfo j:jobs.getAllPendingJobs())if(ours(j)){
            PersistableBundle b=j.getExtras();
            JSONObject x=pending(book,b.getString("mission",""));
            if(reset||x==null||x.optLong("alarm")!=b.getLong("at"))jobs.cancel(j.getId());
        }
    }
    static boolean arm(Context c,String id,long at)throws Exception{
        synchronized(WorkspaceArchive.class){
            if(!id.matches("[a-z0-9]{3,24}"))return false;
            JSONObject book=new JSONObject(new DraftStore(c,"campus-v1").load("book"));
            JSONObject x=pending(book,id);
            long delay=at-System.currentTimeMillis();
            if(x==null||x.optLong("alarm")!=at||delay<=0)return false;
            JobScheduler jobs=c.getSystemService(JobScheduler.class);
            int next=-1;
            for(int i=BASE;i<BASE+15;i++){
                JobInfo j=jobs.getPendingJob(i);
                if(j==null&&next<0)next=i;
                if(j!=null&&ours(j)&&id.equals(j.getExtras().getString("mission"))){next=i;break;}
            }
            if(next<0)return false;
            PersistableBundle extras=new PersistableBundle();
            extras.putString("mission",id);extras.putLong("at",at);
            int days=x.optInt("repeat41");
            if(days==1||days==7)extras.putInt("days",days);
            return jobs.schedule(new JobInfo.Builder(next,new ComponentName(c,MissionJob.class))
                .setMinimumLatency(delay).setOverrideDeadline(delay+60000).setExtras(extras).build())==JobScheduler.RESULT_SUCCESS;
        }
    }
    static boolean armed(Context c,String id,long at){
        for(JobInfo j:c.getSystemService(JobScheduler.class).getAllPendingJobs())
            if(ours(j)&&id.equals(j.getExtras().getString("mission"))&&at==j.getExtras().getLong("at"))return true;
        return false;
    }
    private void repeatCheck(JobParameters p){
        int days=p.getExtras().getInt("days",0);
        if(days!=1&&days!=7)return;
        synchronized(WorkspaceArchive.class){
            try{
                String id=p.getExtras().getString("mission","");
                JSONObject x=AutoDraft.current(this,id);
                long at=p.getExtras().getLong("at");
                if(x==null||x.optLong("alarm")!=at||x.optInt("repeat41")!=days||at>System.currentTimeMillis())return;
                long interval=days*86400000L;
                long delay=interval-(System.currentTimeMillis()-at)%interval;
                JobInfo existing=getSystemService(JobScheduler.class).getPendingJob(p.getJobId());
                if(existing!=null&&(!ours(existing)||!id.equals(existing.getExtras().getString("mission"))||at!=existing.getExtras().getLong("at")))return;
                getSystemService(JobScheduler.class).schedule(new JobInfo.Builder(p.getJobId(),new ComponentName(this,MissionJob.class))
                    .setMinimumLatency(delay).setOverrideDeadline(delay+60000).setExtras(p.getExtras()).build());
            }catch(Exception ignored){}
        }
    }
    private final JobParameters[] active=new JobParameters[15];
    @Override public boolean onStartJob(JobParameters p){
        int slot=p.getJobId()-BASE;
        synchronized(active){active[slot]=p;}
        new Thread(()->{
            try{
                synchronized(WorkspaceArchive.class){
                    String id=p.getExtras().getString("mission","");
                    JSONObject x=pending(new JSONObject(new DraftStore(this,"campus-v1").load("book")),id);
                    if(x==null||x.optLong("alarm")!=p.getExtras().getLong("at"))return;
                    if(System.currentTimeMillis()<x.optLong("alarm")){arm(this,id,x.optLong("alarm"));return;}
                }
                try{
                    AutoDraft.run(this,p.getExtras().getString("mission",""),p.getExtras().getLong("at"),()->{
                        synchronized(active){return active[slot]==p;}
                    });
                }catch(Exception ignored){}
                synchronized(WorkspaceArchive.class){
                    JSONObject latest=AutoDraft.current(this,p.getExtras().getString("mission",""));
                    if(latest==null||latest.optLong("alarm")!=p.getExtras().getLong("at"))return;
                    NotificationManager nm=getSystemService(NotificationManager.class);
                    nm.createNotificationChannel(new NotificationChannel(CHANNEL,"任务接力",NotificationManager.IMPORTANCE_DEFAULT));
                    if(!nm.areNotificationsEnabled())return;
                    Intent open=new Intent(this,CampusActivity.class).putExtra("desk","center");
                    PendingIntent tap=PendingIntent.getActivity(this,BASE,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
                    synchronized(active){
                        if(active[slot]==p)nm.notify(BASE,new Notification.Builder(this,CHANNEL)
                            .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("任务接力")
                            .setContentText("有到期步骤，请在消息中心确认").setVisibility(Notification.VISIBILITY_PRIVATE)
                            .setContentIntent(tap).setAutoCancel(true).build());
                    }
                }
            }catch(Exception ignored){}finally{
                new Handler(getMainLooper()).post(()->{
                    synchronized(active){if(active[slot]!=p)return;active[slot]=null;}
                    jobFinished(p,false);
                    if(p.getExtras().getInt("days",0)>0)new Thread(()->repeatCheck(p),"repeat-check").start();
                });
            }
        },"mission-check").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p){
        synchronized(active){active[p.getJobId()-BASE]=null;}
        return true;
    }
}
