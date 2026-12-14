package cn.winnerclub.assistant.pilot;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.*;
import android.net.Uri;
import java.io.ByteArrayInputStream;
import java.util.Collections;

/** Fixed local origin, fixed asset allowlist, no bridge and no host credentials. */
public final class OfflineActivity extends LocalActivity {
    private WebView web;
    @Override public void onCreate(Bundle state){
        super.onCreate(state);web=new WebView(this);
        WebSettings settings=web.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setJavaScriptCanOpenWindowsAutomatically(false);
        web.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){return !local(request.getUrl());}
            @Override public WebResourceResponse shouldInterceptRequest(WebView v,WebResourceRequest request){
                Uri uri=request.getUrl();String path=uri.getPath();
                if(local(uri) && ("/index.html".equals(path)||"/workbench.js".equals(path)||"/workbench.css".equals(path))){
                    try{return new WebResourceResponse(path.endsWith(".js")?"text/javascript":path.endsWith(".css")?"text/css":"text/html","UTF-8",getAssets().open("offline"+path));}catch(Exception ignored){}
                }
                return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
        });
        web.setWebChromeClient(new WebChromeClient(){@Override public void onPermissionRequest(PermissionRequest request){request.deny();}});
        setContentView(web);String section="tools".equals(getIntent().getStringExtra("section"))?"tools":"games";
        web.loadUrl("https://winner.offline/index.html?section="+section);
    }
    private boolean local(Uri uri){return "https".equals(uri.getScheme())&&"winner.offline".equals(uri.getHost())&&uri.getPort()==-1&&uri.getUserInfo()==null;}
    @Override public void onBackPressed(){finish();}
    @Override protected void onPause(){if(web!=null){web.evaluateJavascript("window.dispatchEvent(new Event('pagehide'))",null);web.onPause();}super.onPause();}
    @Override protected void onResume(){super.onResume();if(web!=null)web.onResume();}
    @Override protected void onDestroy(){if(web!=null){web.destroy();web=null;}super.onDestroy();}
}
