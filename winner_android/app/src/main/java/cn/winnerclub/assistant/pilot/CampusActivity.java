package cn.winnerclub.assistant.pilot;

import android.os.Bundle;
import android.webkit.*;
import android.view.WindowManager;
import org.json.*;
import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.time.LocalDate;

/** Local assets only. Explicit native file selection and user-started peer exchanges. */
public final class CampusActivity extends LocalActivity {
    private WebView web;
    private DraftStore book,plans;
    private static final String ORIGIN="https://campus.invalid/";
    private final class Local {
        @JavascriptInterface public void choose(){
            runOnUiThread(()->{
                android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType("*/*");
                try{startActivityForResult(i,301);}catch(Exception e){reply("onDocument","","系统文件选择器不可用");}
            });
        }
        @JavascriptInterface public String network(){
            try{
                android.net.ConnectivityManager manager=getSystemService(android.net.ConnectivityManager.class);
                JSONArray ips=new JSONArray();
                for(android.net.Network n:manager.getAllNetworks()){
                    android.net.NetworkCapabilities caps=manager.getNetworkCapabilities(n);
                    android.net.LinkProperties props=manager.getLinkProperties(n);
                    if(caps==null||props==null||caps.hasTransport(4)||(!caps.hasTransport(1)&&!caps.hasTransport(3)))continue;
                    for(android.net.LinkAddress a:props.getLinkAddresses()){
                        java.net.InetAddress ip=a.getAddress();
                        if(ip instanceof java.net.Inet4Address&&ip.isSiteLocalAddress())ips.put(ip.getHostAddress());
                    }
                }
                return new JSONObject().put("ips",ips).put("paired",!trust.load("peer").isEmpty()).toString();
            }catch(Exception e){return "";}
        }
        @JavascriptInterface public String invitation(){return RoomLink.key();}
        @JavascriptInterface public void stopTransfer(){runOnUiThread(CampusActivity.this::cancelTransfer);}
        @JavascriptInterface public boolean forget(){
            try{trust.remove("peer");return true;}catch(Exception e){return false;}
        }
        @JavascriptInterface public void transfer(String ip,boolean host,String invitation,String kind,String inventory,String rows){
            runOnUiThread(()->{
                cancelTransfer();
                StudyLink active=new StudyLink();transfer=active;
                new Thread(()->{
                    try{
                        String stored=trust.load("peer");boolean first=stored.isEmpty();
                        if(first&&invitation.isEmpty())throw new java.io.IOException();
                        String[] response=active.run(ip,host,first?invitation:stored,first,kind,inventory,rows);
                        runOnUiThread(()->{
                            if(transfer!=active)return;
                            transfer=null;
                            try{
                                if(first)trust.save("peer",response[0]);
                                reply("onTransfer",response[1],response[2]);
                            }catch(Exception e){reply("onTransfer","","");}
                        });
                    }catch(Exception e){
                        runOnUiThread(()->{if(transfer==active){transfer=null;reply("onTransfer","","");}});
                    }
                },"study-peer").start();
            });
        }
        @JavascriptInterface public String read(){
            try{return book.load("book");}catch(Exception ex){return "!";}
        }
        @JavascriptInterface public boolean save(String value){
            try{new JSONObject(value);book.save("book",value);return true;}
            catch(Exception ex){return false;}
        }
        @JavascriptInterface public String addPlan(String key,String title,String due,String project){
            try{
                if(!key.matches("[a-zA-Z0-9:-]{1,120}")||title.trim().isEmpty()||title.length()>120||project.length()>32)return "请核对标题长度";
                if(!due.isEmpty())LocalDate.parse(due);
                String raw=plans.load("list");
                JSONArray rows=raw.isEmpty()?new JSONArray():new JSONArray(raw);
                for(int i=0;i<rows.length();i++)if(key.equals(rows.getJSONObject(i).optString("campusKey")))return "已在个人计划中";
                rows.put(new JSONObject().put("id","campus:"+key).put("campusKey",key).put("title",title)
                    .put("project",project).put("due",due).put("start","").put("done",false));
                plans.save("list",rows.toString());return "已加入个人计划";
            }catch(Exception ex){return "未写入，请核对日期或检查存储空间";}
        }
        @JavascriptInterface public void exit(){runOnUiThread(CampusActivity.this::finish);}
    }
    private DraftStore trust;
    private StudyLink transfer;
    private void cancelTransfer(){
        if(transfer!=null){transfer.close();transfer=null;}
    }
    private void reply(String name,String a,String b){
        runOnUiThread(()->{if(web!=null)web.evaluateJavascript("window."+name+" && window."+name+"("+JSONObject.quote(a)+","+JSONObject.quote(b)+")",null);});
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(request!=301||result!=RESULT_OK||data==null||data.getData()==null)return;
        android.net.Uri uri=data.getData();
        if(!"content".equals(uri.getScheme()))return;
        new Thread(()->{
            java.io.File tmp=null;
            try{
                String name;
                try(android.database.Cursor cur=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
                    if(cur==null||!cur.moveToFirst())throw new java.io.IOException();
                    name=cur.getString(0);
                }
                String ext=name.substring(name.lastIndexOf('.')+1).toLowerCase(java.util.Locale.ROOT);
                String text;
                if(ext.equals("md")||ext.equals("txt")){
                    try(java.io.InputStream in=getContentResolver().openInputStream(uri)){
                        text=WordText.checked(java.nio.charset.StandardCharsets.UTF_8.newDecoder().decode(
                            java.nio.ByteBuffer.wrap(PublicLibrary.read(in,800000))).toString());
                    }
                }else{
                    if(!ext.matches("pdf|docx|pptx")){reply("onDocument","","请选择 PDF、DOCX、PPTX、TXT 或 MD");return;}
                    if(ext.equals("pdf")&&android.os.Build.VERSION.SDK_INT<35){reply("onDocument","","PDF 文字提取需 Android 15 或更高版本");return;}
                    tmp=java.io.File.createTempFile("course-", ".tmp",getCacheDir());
                    try(java.io.InputStream in=getContentResolver().openInputStream(uri);java.io.OutputStream out=new java.io.FileOutputStream(tmp)){
                        byte[] buf=new byte[16384];int n,total=0;
                        while((n=in.read(buf))!=-1){if((total+=n)>16777216)throw new java.io.IOException();out.write(buf,0,n);}
                    }
                    text=ext.equals("pdf")?PdfText.read(tmp):ext.equals("docx")?WordText.read(tmp):SlideText.read(tmp);
                }
                if(text.length()>200000)throw new java.io.IOException();
                reply("onDocument",name,text);
            }catch(Exception e){reply("onDocument","","未读取到正文。请检查格式、加密、大小或先对扫描件做文字识别。");}
            finally{if(tmp!=null)tmp.delete();}
        },"course-import").start();
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        trust=new DraftStore(this,"study-peer-v1");book=new DraftStore(this,"campus-v1");plans=new DraftStore(this,"personal-plan-v1");
        web=new WebView(this);web.setSaveEnabled(false);
        web.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        WebSettings s=web.getSettings();s.setAllowFileAccess(false);s.setAllowContentAccess(false);
        s.setJavaScriptEnabled(true);s.setDomStorageEnabled(false);s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setTextZoom(Math.round(getResources().getConfiguration().fontScale*100));
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.setWebViewClient(new WebViewClient(){
            public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return true;}
            public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                String url=request.getUrl().toString().split("[?]",2)[0];
                for(String asset:new String[]{"campus.html","campus.css","campus.js","study.js","schedule-sync.js","brain.js","wireless.js"}){
                    if(url.equals(ORIGIN+asset))try{
                        return new WebResourceResponse(asset.endsWith(".js")?"text/javascript":asset.endsWith(".css")?"text/css":"text/html",
                            "UTF-8",getAssets().open(asset));
                    }catch(Exception ignored){}
                }
                return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
        });
        web.addJavascriptInterface(new Local(),"Campus");
        android.widget.FrameLayout safe=new android.widget.FrameLayout(this);
        safe.addView(web,-1,-1);
        setContentView(safe);
        web.loadUrl(ORIGIN+"campus.html?tab="+Math.max(0,Math.min(4,getIntent().getIntExtra("tab",0)))+
           "&dark="+getSharedPreferences("desk-style",0).getBoolean("dark",false));
    }
    @Override public void onBackPressed(){if(web!=null)web.evaluateJavascript("window.goBack ? goBack() : Campus.exit()",null);}
    @Override protected void onDestroy(){cancelTransfer();if(web!=null){web.removeJavascriptInterface("Campus");web.destroy();web=null;}super.onDestroy();}
}
