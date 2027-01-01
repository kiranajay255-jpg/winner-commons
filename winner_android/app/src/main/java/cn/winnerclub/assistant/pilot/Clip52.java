package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Same room and session are checked on every block. No public media URLs. */
final class Clip52 {
    static final int BLOCK=524288, MAX=96*BLOCK;
    interface Api {JSONObject call(JSONObject data)throws Exception;}
    static String sha(byte[] bytes)throws Exception{return Queue46.hex(MessageDigest.getInstance("SHA-256").digest(bytes));}
    static byte[] read(InputStream in,int n)throws IOException{
        byte[] b=new byte[n];int pos=0;
        while(pos<n){int got=in.read(b,pos,n-pos);if(got<=0)throw new EOFException();pos+=got;}
        return b;
    }
    static String upload(Context c,Uri uri,String room,String clip,Api api,java.util.function.Consumer<String> status)throws Exception{
        int size=0;MessageDigest hash=MessageDigest.getInstance("SHA-256");
        try(InputStream in=c.getContentResolver().openInputStream(uri)){
            byte[] buf=new byte[65536];int n;
            while((n=in.read(buf))>0){if((size+=n)>MAX)throw new IOException("size");hash.update(buf,0,n);}
        }
        if(size==0)throw new IOException("size");
        JSONObject start=api.call(new JSONObject().put("action","video_begin").put("room",room).put("clip",clip)
            .put("sha",Queue46.hex(hash.digest())).put("size",size));
        JSONArray have=start.getJSONArray("have");Set<Integer> parts=new HashSet<>();
        for(int i=0;i<have.length();i++)parts.add(have.getInt(i));
        try(InputStream in=c.getContentResolver().openInputStream(uri)){
            for(int offset=0;offset<size;offset+=BLOCK){
                int i=offset/BLOCK;
                byte[] raw=read(in,Math.min(BLOCK,size-offset));
                if(!parts.contains(i)){
                    status.accept("正在发送视频 · "+(i+1)+" / "+((size+BLOCK-1)/BLOCK));
                    api.call(new JSONObject().put("action","video_part").put("clip",clip).put("room",room)
                        .put("index",i).put("digest",sha(raw)).put("data",Base64.encodeToString(raw,Base64.NO_WRAP)));
                }
            }
        }
        return clip;
    }
    static void fetch(File file,String room,long seq,int size,Api api)throws Exception{
        JSONObject first=null;
        if(size==0){
            first=api.call(new JSONObject().put("action","video_get").put("room",room).put("seq",seq).put("index",0));
            size=first.getInt("size");
        }
        if(size<1||size>MAX)throw new IOException();
        MessageDigest hash=MessageDigest.getInstance("SHA-256");String expected="";
        try(OutputStream out=new FileOutputStream(file)){
            for(int start=0;start<size;start+=BLOCK){
                JSONObject part=start==0&&first!=null?first:api.call(new JSONObject().put("action","video_get").put("room",room).put("seq",seq).put("index",start/BLOCK));
                byte[] raw=Base64.decode(part.getString("data"),Base64.DEFAULT);
                if(part.getInt("size")!=size||raw.length!=Math.min(BLOCK,size-start))throw new IOException();
                out.write(raw);hash.update(raw);expected=part.getString("sha");
            }
        }
        if(!Queue46.hex(hash.digest()).equals(expected))throw new IOException();
    }
    static void play(Activity owner,File file,EditText reply,long seq,int at){
        Dialog d=new Dialog(owner,android.R.style.Theme_Material_NoActionBar);
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout box=new LinearLayout(owner);box.setOrientation(1);
        VideoView v=new VideoView(owner);MediaController controls=new MediaController(owner);
        box.addView(v,new LinearLayout.LayoutParams(-1,0,1));
        Button quote=new Button(owner),close=new Button(owner);close.setText("关闭");
        quote.setText("把当前时间点加入输入框");
        quote.setOnClickListener(x->{int n=v.getCurrentPosition()/1000;
            reply.append(String.format(Locale.ROOT," [%02d:%02d]#%d ",n/60,n%60,seq));d.dismiss();});
        close.setOnClickListener(x->d.dismiss());
        if(reply.isAttachedToWindow())box.addView(quote);box.addView(close);
        d.setContentView(box);d.setOnDismissListener(x->{v.stopPlayback();file.delete();});
        v.setOnErrorListener((mp,a,b)->{d.dismiss();Toast.makeText(owner,"无法播放此编码",0).show();return true;});
        v.setMediaController(controls);v.setOnPreparedListener(mp->{file.delete();if(at>0)v.seekTo(Math.min(at*1000,Math.max(0,mp.getDuration()-1)));v.start();});
        d.show();v.setVideoPath(file.getAbsolutePath());
    }
}
