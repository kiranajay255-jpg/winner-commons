package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.net.*;
import org.json.*;
import java.util.concurrent.*;

/** Reports only this account's workspace activity. Independent from the transport queue. */
final class Devices49 {
    static final ExecutorService worker=Executors.newSingleThreadExecutor();
    static volatile boolean visible;
    static synchronized String id(Context c,JSONObject s)throws Exception{
        DraftStore vault=new DraftStore(c,"cloud45-presence-"+Queue46.identity(s));
        String key=vault.load("instance");
        if(key.isEmpty()){key=Queue46.id();vault.save("instance",key);}
        return key;
    }
    static String network(Context c){
        try{
            ConnectivityManager cm=c.getSystemService(ConnectivityManager.class);
            NetworkCapabilities n=cm.getNetworkCapabilities(cm.getActiveNetwork());
            if(n!=null){
                if(n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))return "wifi";
                if(n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))return "mobile";
                if(n.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))return "ethernet";
            }
        }catch(RuntimeException ignored){}
        return "online";
    }
    static JSONObject report(Context c,JSONObject s,String mode,boolean success)throws Exception{
        int count=0;
        JSONArray list=new Queue46(c,s).entries;
        for(int n=0;n<list.length();n++)if("waiting".equals(list.getJSONObject(n).optString("status")))count++;
        return new JSONObject().put("op","presence").put("device",id(c,s)).put("platform","Android")
            .put("mode",mode).put("network",network(c)).put("pending",count).put("synced",success);
    }
    static void pulse(Context c,JSONObject s,String mode,boolean success){
        if(s==null||!s.optBoolean("presence49",true))return;
        Context app=c.getApplicationContext();
        String token=s.optString("token");
        CloudJob.queue.execute(()->{
            try{
                JSONObject latest=CloudJob.load(app);
                if(latest==null||!latest.optString("token").equals(token)||!latest.optBoolean("presence49",true))return;
                JSONObject body=report(app,latest,mode,success);
                worker.execute(()->{try{Queue46.send(latest,body);}catch(Exception ignored){}});
            }catch(Exception ignored){}
        });
    }
    static String label(JSONObject row,long now){
        long age=Math.max(0,now-row.optLong("seen")),last=row.optLong("synced");
        String mode=row.optString("mode"),net=row.optString("network");
        String state=age>100?"最近活动 "+Math.max(1,age/60)+" 分钟前":
            mode.equals("active")?"正在使用":mode.equals("live")?"实时互联":mode.equals("sync")?"近期同步":"已离开前台";
        return row.optString("platform")+" · "+state+"\n"+(net.equals("wifi")?"Wi-Fi":net.equals("mobile")?"移动数据":net.equals("ethernet")?"有线":"网络可用")+
            "  ·  "+(last==0?"暂无同步记录":android.text.format.DateFormat.format("MM-dd HH:mm",last*1000)+" 同步")+
            (row.optInt("pending")>=0?"  ·  "+row.optInt("pending")+" 待提交":"");
    }
}
