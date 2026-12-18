package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import org.json.JSONObject;

/** Generic personal controls. No titles, results or account identifiers in intents. */
public final class FocusReminder extends BroadcastReceiver {
    private static final int ID=280014;
    private static final String CLOCK="focus-clock",DUE="focus-end";
    private static java.lang.ref.WeakReference<FocusPanel> panel=new java.lang.ref.WeakReference<>(null);
    static void watch(FocusPanel current){panel=new java.lang.ref.WeakReference<>(current);}
    static boolean enabled(Context c){return c.getSharedPreferences(CLOCK,0).getBoolean("on",false);}
    static void toggle(Activity c,JSONObject data){
        if(!enabled(c)&&!c.getSystemService(NotificationManager.class).areNotificationsEnabled()){
            if(Build.VERSION.SDK_INT>=33)c.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},280);
            android.widget.Toast.makeText(c,"请允许系统通知，再点一次开启",android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        c.getSharedPreferences(CLOCK,0).edit().putBoolean("on",!enabled(c)).apply();
        update(c,data);
    }
    private static PendingIntent intent(Context c,String action,String token){
        Intent i=new Intent(c,FocusReminder.class).setAction(action).putExtra("token",token);
        return PendingIntent.getBroadcast(c,ID,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_CANCEL_CURRENT);
    }
    private static long used(Context c,JSONObject r){
        return FocusTime.used(r.optLong("target"),r.optLong("bank"),r.optLong("start"),SystemClock.elapsedRealtime(),
            r.optInt("boot"),Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1));
    }
    private static String token(JSONObject r){return r.optString("session")+"/"+r.optLong("start")+"/"+r.optLong("bank");}
    static void update(Context c,JSONObject data){
        try{
            AlarmManager am=c.getSystemService(AlarmManager.class);
            NotificationManager nm=c.getSystemService(NotificationManager.class);
            nm.cancel(ID);
            PendingIntent due=intent(c,DUE,"");
            am.cancel(due);
            JSONObject r=data.optJSONObject("run");
            if(!enabled(c)||r==null||!nm.areNotificationsEnabled())return;
            nm.createNotificationChannel(new NotificationChannel(CLOCK,"个人计时",NotificationManager.IMPORTANCE_LOW));
            nm.createNotificationChannel(new NotificationChannel(DUE,"计时结束",NotificationManager.IMPORTANCE_DEFAULT));
            long left=r.optLong("target")-used(c,r);
            boolean active=r.optLong("start")>=0;
            if(left<=0){
                nm.notify(ID,notice(c,DUE,"本轮时间到").setAutoCancel(true).build());
                return;
            }
            Notification.Builder b=notice(c,CLOCK,active?"计时中":"已暂停  "+FocusTime.clock(left)).setOngoing(true);
            Notification.Action.Builder action=new Notification.Action.Builder((android.graphics.drawable.Icon)null,
                active?"暂停":"继续",intent(c,CLOCK,token(r)));
            if(Build.VERSION.SDK_INT>=31)action.setAuthenticationRequired(true);
            b.addAction(action.build());
            if(active){
                b.setWhen(System.currentTimeMillis()+left).setUsesChronometer(true).setChronometerCountDown(true).setTimeoutAfter(left);
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,SystemClock.elapsedRealtime()+left,intent(c,DUE,token(r)));
            }
            nm.notify(ID,b.build());
        }catch(RuntimeException ignored){/* Reminder availability must never affect a saved session. */}
    }
    private static Notification.Builder notice(Context c,String channel,String text){
        return new Notification.Builder(c,channel).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setVisibility(Notification.VISIBILITY_PUBLIC).setContentTitle("Winner · "+text);
    }
    @Override public void onReceive(Context c,Intent i){
        if(!enabled(c))return;
        try{
            DraftStore vault=new DraftStore(c,"focus-v1");
            JSONObject state=new JSONObject(vault.load("focus-v1:personal")),r=state.getJSONObject("run");
            if(!token(r).equals(i.getStringExtra("token")))return;
            if(CLOCK.equals(i.getAction())&&used(c,r)<r.getLong("target")){
                r.put("bank",used(c,r)).put("start",r.getLong("start")>=0?-1:SystemClock.elapsedRealtime());
                vault.save("focus-v1:personal",state.toString());
                FocusPanel open=panel.get();
                if(open!=null)open.syncTimer(state);
            }
            update(c,state);
        }catch(Exception ignored){/* Leave unreadable encrypted state intact. */}
    }
}
