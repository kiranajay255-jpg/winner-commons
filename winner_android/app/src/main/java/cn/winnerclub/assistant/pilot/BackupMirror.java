package cn.winnerclub.assistant.pilot;

import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import org.json.*;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Encrypt before handing data to a user-selected document provider. */
final class BackupMirror {
    private static final ExecutorService io=Executors.newSingleThreadExecutor();
    private static final AtomicBoolean queued=new AtomicBoolean();
    private static volatile String state="";
    private static DraftStore prefs(Context c){return new DraftStore(c,"mirror-settings");}
    private static synchronized String get(Context c)throws Exception{return prefs(c).load("target");}
    static synchronized void enable(Context c,Uri tree,String pass)throws Exception{
        if(!get(c).isEmpty())throw new IOException();
        c.getContentResolver().takePersistableUriPermission(tree,3);
        try{
            prefs(c).save("target",new JSONObject().put("folder",tree.toString()).put("pass",pass)
                .put("id",java.util.UUID.randomUUID().toString()).toString());
        }catch(Exception e){c.getContentResolver().releasePersistableUriPermission(tree,3);throw e;}
        state="已开启，等待写入";schedule(c);
    }
    static synchronized void disable(Context c)throws Exception{
        String raw=get(c);
        prefs(c).remove("target");
        if(!get(c).isEmpty())throw new IOException();
        state="";
        if(!raw.isEmpty())try{
            c.getContentResolver().releasePersistableUriPermission(Uri.parse(new JSONObject(raw).getString("folder")),3);
        }catch(Exception ignored){}
    }
    static synchronized String status(Context c){
        try{
            String raw=get(c);
            if(raw.isEmpty())return "未开启";
            return state.isEmpty()?new JSONObject(raw).optString("status","已开启，等待写入"):state;
        }catch(Exception e){return "设置不可读，请检查本机存储";}
    }
    static void schedule(Context host){
        if(!queued.compareAndSet(false,true))return;
        Context app=host.getApplicationContext();
        io.execute(()->{
            queued.set(false);
            String raw="";
            try{
                raw=get(app);if(raw.isEmpty())return;
                JSONObject cfg=new JSONObject(raw);
                JSONArray items=new JSONObject(PersonalSnapshots.list(app)).getJSONArray("items");
                if(items.length()==0){state="等待首个本机版本";return;}
                String token=items.getJSONObject(0).getString("token");
                if(token.equals(cfg.optString("last"))){state=cfg.getString("status");return;}
                String data=PersonalSnapshots.read(app,token);
                if(data.isEmpty())throw new IOException();
                state="正在加密并写入";
                byte[] sealed=WorkspaceArchive.seal(data,cfg.getString("pass"));
                ContentResolver cr=app.getContentResolver();
                Uri tree=Uri.parse(cfg.getString("folder"));
                Uri parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree));
                String name="Winner-"+java.time.LocalDate.now()+"-"+token.substring(0,12)+".wspace";
                if(!raw.equals(get(app)))return;
                Uri file=DocumentsContract.createDocument(cr,parent,"application/octet-stream",name);
                if(file==null||!raw.equals(get(app)))return;
                try(OutputStream stream=cr.openOutputStream(file,"wt")){stream.write(sealed);}
                try(InputStream in=cr.openInputStream(file)){
                    if(!java.util.Arrays.equals(sealed,PublicLibrary.read(in,WorkspaceArchive.LIMIT)))throw new IOException();
                }
                synchronized(BackupMirror.class){
                    if(!raw.equals(get(app)))return;
                    String note="已回读校验 · "+name;
                    prefs(app).save("target",cfg.put("last",token).put("status",note).toString());state=note;
                }
            }catch(Exception ex){
                synchronized(BackupMirror.class){state="写入或校验失败，检查文件夹权限、网络和空间后重试";}
            }
        });
    }
}
