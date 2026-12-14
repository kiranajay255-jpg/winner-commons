package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.os.*;

/** Keep the room process active only during a user-initiated system file picker. */
public class PickerService extends Service {
    public static final class Host extends PickerService {}
    private final Handler timer = new Handler(Looper.getMainLooper());
    @Override public IBinder onBind(Intent intent) {return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        String channel="winner_room_transfer";
        NotificationManager notifications=getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(channel,"协作室文件传输",NotificationManager.IMPORTANCE_LOW));
        Notification notice=new Notification.Builder(this,channel)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Winner 协作室")
            .setContentText("选择文件期间保持连接，最多两分钟")
            .setOngoing(true).build();
        startForeground(this instanceof Host ? 784 : 785,notice);
        timer.removeCallbacksAndMessages(null);
        timer.postDelayed(()->stopSelf(startId),120000L);
        return START_NOT_STICKY;
    }
    @Override public void onTimeout(int id){stopSelf(id);}
    @Override public void onDestroy(){
        timer.removeCallbacksAndMessages(null);
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
