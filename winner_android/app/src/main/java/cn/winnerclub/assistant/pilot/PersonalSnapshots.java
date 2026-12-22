package cn.winnerclub.assistant.pilot;

import android.content.Context;
import org.json.*;
import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** App-private encrypted checkpoints. Index swaps only after verified readback. */
final class PersonalSnapshots {
    private static final java.util.concurrent.ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final AtomicBoolean queued=new AtomicBoolean();
    private static volatile boolean failed;
    static String collect(Context host)throws Exception{
        DraftStore store=new DraftStore(host,"campus-v1");
        String plans=new DraftStore(host,"personal-plan-v1").load("list");
        String focus=new DraftStore(host,"focus-v1").load("focus-v1:personal");
        String rawBook=store.load("book");
        JSONObject bundle=new JSONObject().put("vault",35);
        if(!rawBook.isEmpty())bundle.put("space",new JSONObject(rawBook));
        return bundle
            .put("plans",new JSONArray(plans.isEmpty()?"[]":plans))
            .put("log",focus.isEmpty()?new JSONArray():new JSONObject(focus).getJSONArray("log")).toString();
    }
    static void changed(Context host,String folder,String key){
        if((folder.equals("campus-v1")&&key.equals("book"))||
           (folder.equals("personal-plan-v1")&&key.equals("list"))||
           (folder.equals("focus-v1")&&key.equals("focus-v1:personal")))schedule(host);
    }
    static void schedule(Context context){
        if(!queued.compareAndSet(false,true))return;
        Context app=context.getApplicationContext();
        worker.execute(()->{
            queued.set(false);
            try{checkpoint(app);failed=false;BackupMirror.schedule(app);}catch(Exception e){failed=true;}
        });
    }
    private static JSONArray index(DraftStore store)throws Exception{
        String raw=store.load("index");
        return raw.isEmpty()?new JSONArray():new JSONArray(raw);
    }
    private static void checkpoint(Context app)throws Exception{
        String raw;
        synchronized(WorkspaceArchive.class){raw=collect(app);}
        JSONObject data=new JSONObject(raw);
        boolean empty=!data.has("space")&&data.getJSONArray("plans").length()==0&&data.getJSONArray("log").length()==0;
        String digest=DraftStore.hash(raw);
        synchronized(PersonalSnapshots.class){
            DraftStore store=new DraftStore(app,"personal-auto37");
            JSONArray entries=index(store);
            if(empty&&entries.length()==0)return;
            if(entries.length()>0&&entries.getJSONObject(0).getString("digest").equals(digest)){
                try{if(raw.equals(store.load(entries.getJSONObject(0).getString("slot"))))return;}catch(Exception ignored){}
            }
            int n=entries.length()==0?0:(entries.getJSONObject(0).getInt("n")+1)%8;
            String slot="version"+n;
            store.save(slot,raw);
            if(!raw.equals(store.load(slot)))throw new IOException();
            JSONObject item=new JSONObject().put("n",n).put("slot",slot).put("digest",digest)
                .put("token",java.util.UUID.randomUUID().toString())
                .put("date",LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            JSONArray next=new JSONArray().put(item);
            for(int i=0;i<entries.length()&&i<6;i++)next.put(entries.get(i));
            store.save("index",next.toString());
            if(entries.length()==7)store.remove(entries.getJSONObject(6).getString("slot"));
        }
    }
    static synchronized String list(Context app){
        try{
            JSONArray items=index(new DraftStore(app,"personal-auto37")),out=new JSONArray();
            for(int i=0;i<items.length();i++){
                JSONObject item=items.getJSONObject(i);
                out.put(new JSONObject().put("token",item.getString("token")).put("date",item.getString("date")));
            }
            return new JSONObject().put("failed",failed).put("items",out).toString();
        }catch(Exception e){return "{\"failed\":true,\"items\":[]}";}
    }
    static synchronized String read(Context app,String token){
        try{
            DraftStore store=new DraftStore(app,"personal-auto37");
            JSONArray items=index(store);
            for(int i=0;i<items.length();i++){
                JSONObject item=items.getJSONObject(i);
                if(item.getString("token").equals(token)){
                    String raw=store.load(item.getString("slot"));
                    return item.getString("digest").equals(DraftStore.hash(raw))?raw:"";
                }
            }
        }catch(Exception ignored){}
        return "";
    }
}
