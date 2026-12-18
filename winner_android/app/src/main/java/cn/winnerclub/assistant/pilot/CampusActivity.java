package cn.winnerclub.assistant.pilot;

import android.os.Bundle;
import android.webkit.*;
import android.view.WindowManager;
import org.json.*;
import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.time.LocalDate;

/** Private offline workspace. No network requests, URI grants or untrusted HTML. */
public final class CampusActivity extends LocalActivity {
    private WebView web;
    private DraftStore book,plans;
    private static final String ORIGIN="https://campus.invalid/";
    private final class Local {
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
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        book=new DraftStore(this,"campus-v1");plans=new DraftStore(this,"personal-plan-v1");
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
                for(String asset:new String[]{"campus.html","campus.css","campus.js","study.js","schedule-sync.js"}){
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
    @Override protected void onDestroy(){if(web!=null){web.removeJavascriptInterface("Campus");web.destroy();web=null;}super.onDestroy();}
}
