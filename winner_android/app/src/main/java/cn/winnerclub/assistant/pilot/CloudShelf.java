package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.util.concurrent.ExecutorService;

/** Transfers encrypted WINM1 snapshots only. No WebView bridge, cookies or embedded credentials. */
final class CloudShelf {
    private final Activity owner;
    private final ExecutorService worker;
    private final DraftStore settings;
    private final String slot;
    private final java.util.function.BiConsumer<Intent,Integer> picker;
    private String endpoint,key;
    private long version=-1;
    private boolean previous;
    private TextView status;
    private Button upload,download,older;
    private AlertDialog panel;
    private volatile boolean running;
    CloudShelf(Activity owner,ExecutorService worker,String scope,java.util.function.BiConsumer<Intent,Integer> picker){
        this.owner=owner;this.worker=worker;this.picker=picker;
        slot=scope.equals("pcExport")?"pc":"local";settings=new DraftStore(owner,"sync-profile43");
    }
    private Button button(String text,Runnable run){
        Button b=new Button(owner);b.setAllCaps(false);b.setText(text);
        b.setOnClickListener(v->{if(!running)run.run();});return b;
    }
    private void configure(String input)throws Exception{
        String[] parts=input.trim().split("#",-1);
        if(parts.length!=2||!parts[1].matches("[a-f0-9]{64}"))throw new IOException();
        URI uri=new URI(parts[0]);
        if(!"https".equals(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null||
           uri.getRawQuery()!=null||!uri.getRawPath().isEmpty()||uri.getPort()!=-1||
           !parts[0].equals("https://"+uri.getHost()))throw new IOException();
        endpoint=parts[0];key=parts[1];
    }
    void show(){
        LinearLayout list=new LinearLayout(owner);list.setOrientation(1);list.setPadding(36,12,36,18);
        TextView info=new TextView(owner);info.setText("仅交换整库密文，含该库内所有账号和业务记录。独立文件与附件需另外备份。只在自己控制的服务使用。");list.addView(info);
        EditText ticket=new EditText(owner);ticket.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        ticket.setSaveEnabled(false);ticket.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        ticket.setHint("粘贴管理员连接串");list.addView(ticket);
        status=new TextView(owner);status.setTextColor(Color.rgb(14,109,95));status.setPadding(0,20,0,20);
        try{configure(settings.load("profile"));status.setText("已连接配置 · "+endpoint);}catch(Exception ignored){status.setText("尚未配置");}
        list.addView(status);
        list.addView(button("连接并检查云端版本",()->{
            String input=ticket.getText().toString().trim();
            toggle(false);
            try{
                if(!input.isEmpty())configure(input);
                if(endpoint==null)throw new IOException();
                new AlertDialog.Builder(owner).setTitle("确认同步服务").setMessage(endpoint+"\n请核对域名。验证成功后在本机加密保存连接串。")
                  .setPositiveButton("连接",(d,w)->{ticket.setText("");transfer(null,"HEAD");}).setNegativeButton("取消",null).show();
            }catch(Exception ex){status.setText("请使用正确的 HTTPS 连接串");}
        }));
        upload=button("上传已导出的加密包",()->new AlertDialog.Builder(owner).setTitle("确认发布整库版本")
            .setMessage(endpoint+" · "+slot+" · 当前 v"+version+"。确认文件属于该库并已获授权。不会合并，所有持有连接串的人都能下载密文。")
            .setPositiveButton("选取文件",(d,w)->picker.accept(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),147))
            .setNegativeButton("取消",null).show());
        download=button("另存最新版本",()->save(false));older=button("另存上一版本",()->save(true));
        list.addView(upload);list.addView(download);list.addView(older);toggle(false);
        list.addView(button("忘记本机连接",()->{
            try{settings.remove("profile");endpoint=null;key=null;toggle(false);status.setText("已忘记，服务器数据不变");}
            catch(Exception e){status.setText("清除失败");}
        }));
        ScrollView scroll=new ScrollView(owner);scroll.addView(list);
        panel=new AlertDialog.Builder(owner).setTitle(slot.equals("pc")?"云同步 · 电脑同步库":"云同步 · 手机独立库").setView(scroll)
            .setNegativeButton("关闭",null).create();
        panel.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);panel.show();
    }
    private void toggle(boolean ok){
        upload.setEnabled(ok);download.setEnabled(ok&&version>0);older.setEnabled(ok&&version>1);
    }
    private void save(boolean prev){
        previous=prev;
        picker.accept(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
            .putExtra(Intent.EXTRA_TITLE,"Winner-"+slot+"-v"+(version-(prev?1:0))+".winnerphone"),148);
    }
    void result(Uri uri,int code){if(uri!=null&&!running&&panel.isShowing())transfer(uri,code==147?"PUT":"GET");}
    private void transfer(Uri file,String method){
        if(running)return;
        running=true;toggle(false);status.setText("正在核对加密版本…");
        worker.execute(()->{
            HttpsURLConnection c=null;
            boolean success=false;
            String note="连接失败，请检查网络、证书和连接串";
            try{
                boolean put=method.equals("PUT"),get=method.equals("GET");
                c=(HttpsURLConnection)new URL(endpoint+"/winner-sync/v1/"+slot+(get&&previous?"/previous":"")).openConnection();
                c.setConnectTimeout(10000);c.setReadTimeout(60000);c.setInstanceFollowRedirects(false);c.setUseCaches(false);
                c.setRequestMethod(method);c.setRequestProperty("Authorization","Bearer "+key);
                if(put){
                    byte[] bytes;
                    try(InputStream input=owner.getContentResolver().openInputStream(file)){bytes=PublicLibrary.read(input,ClubVault.LIMIT);}
                    if(!valid(bytes))throw new IllegalArgumentException();
                    c.setRequestProperty("X-Digest",PublicLibrary.digest(bytes));c.setRequestProperty("X-Revision",""+version);
                    c.setDoOutput(true);c.setFixedLengthStreamingMode(bytes.length);
                    try(OutputStream out=c.getOutputStream()){out.write(bytes);}
                }
                int code=c.getResponseCode();
                String revision=c.getHeaderField("X-Revision");
                if(code==409)note="云端已有变化。请重新检查并下载核对。";
                else if(code==401)note="连接串已失效或不正确";
                else if(revision!=null&&revision.matches("[0-9]{1,15}")&&
                    (code==(put?201:200)||(!get&&!put&&code==404&&revision.equals("0")))){
                    long actual=Long.parseLong(revision);
                    if(get){
                        if(actual!=version-(previous?1:0))throw new IOException();
                        byte[] bytes;
                        try(InputStream in=c.getInputStream()){bytes=PublicLibrary.read(in,ClubVault.LIMIT);}
                        if(!valid(bytes)||!PublicLibrary.digest(bytes).equals(c.getHeaderField("X-Digest")))throw new IOException();
                        try(OutputStream out=owner.getContentResolver().openOutputStream(file,"wt")){out.write(bytes);}
                        note="已另存 v"+actual+"，请备份原库后按需导入";
                    }else{
                        version=actual;settings.save("profile",endpoint+"#"+key);
                        note=endpoint+" · "+(version==0?"尚无版本":(put?"已上传 v":"当前 v")+version);
                    }
                    success=true;
                }
            }catch(IllegalArgumentException e){note="请选择本机导出的 winnerphone 加密包";}
            catch(Exception ignored){}finally{if(c!=null)c.disconnect();}
            final String msg=note;final boolean ok=success;
            owner.runOnUiThread(()->{running=false;if(panel.isShowing()){status.setText(msg);toggle(ok);}});
        });
    }
    private boolean valid(byte[] bytes){
        return bytes.length>=49&&new String(bytes,0,5,java.nio.charset.StandardCharsets.US_ASCII).equals("WINM1");
    }
}
