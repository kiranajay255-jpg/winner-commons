package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.os.*;
import android.text.*;
import android.widget.*;
import java.util.concurrent.*;
import org.json.*;

/** An encrypted recovery buffer, separate from the transport queue. */
final class Resume48 implements TextWatcher {
    static final ExecutorService io=Executors.newSingleThreadExecutor();
    static final class Shelf{
        final DraftStore disk;
        Shelf(Context c, JSONObject state)throws Exception{
            disk=new DraftStore(c,"cloud45-resume-"+Queue46.identity(state));
        }
        JSONObject read()throws Exception{
            String s=disk.load("sessions");
            return s.isEmpty()?new JSONObject():new JSONObject(s);
        }
        void put(String id,JSONObject item)throws Exception{
            JSONObject all=read();
            if(!all.has(id)&&all.length()>=32)throw new IllegalStateException();
            all.put(id,item);
            disk.save("sessions",all.toString());
        }
        void drop(String id)throws Exception{
            JSONObject all=read();all.remove(id);
            if(all.length()==0)disk.remove("sessions");else disk.save("sessions",all.toString());
        }
    }
    final Handler main=new Handler(Looper.getMainLooper());
    final Runnable flush=this::save;
    final Context ctx;
    final JSONObject state,meta;
    final EditText[] inputs;
    final String[] keys;
    final TextView status;
    final String id;
    boolean dirty;
    volatile boolean closed;
    int revision;
    Resume48(Context c,JSONObject account,JSONObject info,String[] names,EditText[] views,TextView label){
        ctx=c.getApplicationContext();state=account;meta=info;inputs=views;keys=names;status=label;
        id=info.optString("resumeId",Queue46.id());
        for(EditText v:views)v.addTextChangedListener(this);
        label.setText("自动保存到本机 · 不会自动提交");
    }
    public void beforeTextChanged(CharSequence s,int a,int b,int c){}
    public void onTextChanged(CharSequence s,int a,int b,int c){}
    public void afterTextChanged(Editable v){
        if(closed)return;
        dirty=true;revision++;status.setText("正在编辑…");
        main.removeCallbacks(flush);main.postDelayed(flush,550);
    }
    void save(){
        main.removeCallbacks(flush);
        if(closed||!dirty)return;
        int current=revision;
        try{
            JSONObject fields=new JSONObject();
            for(int n=0;n<inputs.length;n++)fields.put(keys[n],inputs[n].getText().toString());
            JSONObject snapshot=new JSONObject(meta.toString()).put("fields",fields).put("time",System.currentTimeMillis()).put("resumeId",id);
            dirty=false;
            io.execute(()->{
                try{
                    if(closed)return;
                    new Shelf(ctx,state).put(id,snapshot);
                    main.post(()->{if(!closed&&current==revision)status.setText("已自动保存 · 仅此设备");});
                }catch(Exception ex){
                    main.post(()->{if(!closed){dirty=true;status.setText("未能自动保存，请存草稿或清理恢复记录");}});
                }
            });
        }catch(Exception err){status.setText("自动保存失败，请手动存草稿");}
    }
    void done(){
        closed=true;
        main.removeCallbacks(flush);
        io.execute(()->{try{new Shelf(ctx,state).drop(id);}catch(Exception ignored){}});
    }
}
