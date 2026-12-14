package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.net.URLDecoder;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Authenticated, bounded foreground downloads; no token in Intent/URL or external apps. */
public final class DownloadsActivity extends LocalActivity {
    private static final Map<String,PlatformAccess.Session> handoffs=new ConcurrentHashMap<>();
    private PlatformAccess.Session session;private DraftStore vault;private JSONArray jobs=new JSONArray();
    private LinearLayout rows;private TextView status;private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean cancelled;private volatile DownloadTransfer transfer;private JSONObject exporting;private boolean downloading;
    static void launch(Activity activity,PlatformAccess.Session session,String url){String nonce=UUID.randomUUID().toString();handoffs.put(nonce,session);activity.startActivity(new Intent(activity,DownloadsActivity.class).putExtra("session_nonce",nonce).putExtra("url",url));}
    @Override public void onCreate(Bundle state){
        super.onCreate(state);session=handoffs.remove(getIntent().getStringExtra("session_nonce"));
        if(session==null){new AlertDialog.Builder(this).setMessage("为保护账号，请回到平台重新登录验证后打开下载中心。未完成的下载不会自动重试。") .setPositiveButton("返回",(d,w)->finish()).setOnCancelListener(d->finish()).show();return;}
        vault=new DraftStore(this,true);LinearLayout body=new LinearLayout(this);body.setOrientation(1);body.setPadding(24,32,24,20);
        TextView title=new TextView(this);title.setText("下载中心 · "+session.user);title.setTextSize(24);body.addView(title);
        status=new TextView(this);status.setText("只从当前主机授权下载。保存到设备的副本不能随主机撤权自动删除；请只另存允许保留的资料。单文件最多16MiB。");body.addView(status);
        Button cancel=new Button(this);cancel.setText("取消当前传输");cancel.setOnClickListener(v->{cancelled=true;DownloadTransfer current=transfer;if(current!=null)current.cancel();});body.addView(cancel);
        ScrollView scroll=new ScrollView(this);rows=new LinearLayout(this);rows.setOrientation(1);scroll.addView(rows);body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));setContentView(body);
        try{String saved=vault.load("downloads|"+session.scope);if(!saved.isEmpty())jobs=new JSONArray(saved);for(int i=0;i<jobs.length();i++){JSONObject job=jobs.getJSONObject(i);if("transferring".equals(job.optString("state")))job.put("state","interrupted");}persist();}catch(Exception e){status.setText("下载记录无法读取，未覆盖原记录。可返回平台重新开始。");return;}render();
        String url=getIntent().getStringExtra("url");if(url!=null&&!url.isEmpty())new AlertDialog.Builder(this).setTitle("下载并保留设备副本？").setMessage("请确认你有权在本设备保留该资料。平台权限只决定此次读取，不能远程撤回你另存到设备的文件。")
            .setNegativeButton("取消",null).setPositiveButton("确认下载",(d,w)->download(url)).show();
    }
    private File file(JSONObject job)throws Exception{String id=job.getString("id");if(!id.matches("[0-9a-f-]{36}"))throw new IOException("记录编号异常");File folder=new File(getCacheDir(),"authorized-downloads");folder.mkdirs();return new File(folder,id+".part");}
    private void persist()throws Exception{while(jobs.length()>30){JSONObject first=jobs.getJSONObject(0);file(first).delete();jobs.remove(0);}vault.save("downloads|"+session.scope,jobs.toString());}
    private String stateName(String value){switch(value){case "ready":return "已完成";case "transferring":return "传输中";case "interrupted":return "已中断，未自动重试";case "cancelled":return "已取消";case "failed":return "未完成";default:return "状态待核对";}}
    private void render(){rows.removeAllViews();for(int i=jobs.length()-1;i>=0;i--){JSONObject job=jobs.optJSONObject(i);if(job==null)continue;Button b=new Button(this);b.setAllCaps(false);b.setText(job.optString("name","主机附件")+"\n"+stateName(job.optString("state"))+" · "+job.optLong("bytes")+" 字节");b.setOnClickListener(v->details(job));rows.addView(b);}if(jobs.length()==0){TextView empty=new TextView(this);empty.setText("暂无下载。可在平台附件页面点击下载；导出的CSV可用平台原下载方式保存。");rows.addView(empty);}}
    private void details(JSONObject job){if(downloading){status.setText("请先等待或取消当前传输，再管理下载记录");return;}String message="状态："+stateName(job.optString("state"))+"\n"+job.optString("error")+"\nSHA-256："+job.optString("sha256","尚未完成")+"\n校验："+job.optString("verification","未完成");new AlertDialog.Builder(this).setTitle(job.optString("name","主机附件")).setMessage(message)
        .setNegativeButton("关闭",null).setNeutralButton("清除本机记录",(d,w)->{try{file(job).delete();JSONArray next=new JSONArray();for(int i=0;i<jobs.length();i++)if(jobs.getJSONObject(i)!=job)next.put(jobs.getJSONObject(i));jobs=next;persist();render();}catch(Exception e){status.setText("清理未完成");}})
        .setPositiveButton("另存到系统文件",(d,w)->export(job)).show();}
    private void download(String url){
        if(downloading){status.setText("请等待当前传输结束");return;}if(!LocalPolicy.download(session.origin,url)){status.setText("只支持当前主机附件下载地址；未转交登录信息");return;}
        downloading=true;cancelled=false;JSONObject job=new JSONObject();try{job.put("id",UUID.randomUUID().toString()).put("name","主机附件").put("state","transferring").put("created_at",System.currentTimeMillis());jobs.put(job);persist();render();}catch(Exception e){downloading=false;status.setText("记录保存失败，未开始下载");return;}
        transfer=new DownloadTransfer();
        worker.execute(()->{String failure=null;JSONObject receipt=null;try{
            receipt=transfer.fetch(session,url,file(job),count->runOnUiThread(()->{if(!isDestroyed())status.setText("下载中 · "+count+" 字节；尚未完成");}));
        }catch(Exception e){failure=e.getMessage()==null?"连接失败，未自动重试":e.getMessage();}
        final String error=failure;final JSONObject result=receipt;runOnUiThread(()->{downloading=false;try{if(result!=null)for(String key:new String[]{"name","bytes","sha256","verification"})job.put(key,result.get(key));job.put("state",error==null?"ready":cancelled?"cancelled":"failed");if(error!=null)job.put("error",error);persist();if(!isDestroyed()){render();status.setText(error==null?"下载完成，请选择另存位置；系统可清理App缓存，长期资料请自行保管。":error);}}catch(Exception e){if(!isDestroyed())status.setText("记录保存失败，请先另存完成文件");}});
        });
    }
    private void export(JSONObject job){try{if(!"ready".equals(job.getString("state"))||!file(job).isFile())throw new IOException("文件尚未完成或缓存已被清理，请返回主机重新下载");exporting=job;startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,job.getString("name")),42);}catch(Exception e){status.setText(e.getMessage());}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(request!=42||result!=RESULT_OK||data==null||data.getData()==null||exporting==null)return;Uri uri=data.getData();if(!"content".equals(uri.getScheme()))return;JSONObject job=exporting;exporting=null;worker.execute(()->{String message;try{PlatformAccess.Session fresh=PlatformAccess.authenticate(session.origin,session.token);if(!fresh.scope.equals(session.scope))throw new IOException("账号或主机证书已变化，请重新验证");byte[] bytes;try(InputStream in=new FileInputStream(file(job))){bytes=PublicLibrary.read(in,LocalPolicy.MAX_FILE);}if(!PublicLibrary.digest(bytes).equals(job.getString("sha256")))throw new IOException("缓存文件校验失败");try(OutputStream out=getContentResolver().openOutputStream(uri,"w")){if(out==null)throw new IOException("保存位置不可写");out.write(bytes);}message="已另存到你选择的位置；文件不会自动上传或分享";}catch(Exception e){message="另存失败："+e.getMessage();}final String msg=message;runOnUiThread(()->{if(!isDestroyed())status.setText(msg);});});}
    @Override protected void onDestroy(){cancelled=true;DownloadTransfer current=transfer;if(current!=null)current.cancel();worker.shutdownNow();super.onDestroy();}
}
