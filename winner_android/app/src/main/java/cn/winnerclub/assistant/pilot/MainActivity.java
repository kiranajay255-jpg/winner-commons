package cn.winnerclub.assistant.pilot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.RenderProcessGoneDetail;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;
import org.json.JSONTokener;

public final class MainActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private LinearLayout root;
    private TextView status;
    private ProgressBar progress;
    private WebView web;
    private String origin;
    private int generation = 0;
    private boolean pageFailed = false;
    private boolean verifying = false;
    private JSONObject paired;
    private EditText hostAddress;
    private ValueCallback<Uri[]> fileCallback;
    private static final int PICK_FILE = 17;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(18,52,74));
        getWindow().setNavigationBarColor(Color.rgb(18,52,74));
        if (Build.VERSION.SDK_INT>=30) getWindow().setDecorFitsSystemWindows(false);
        if (Build.VERSION.SDK_INT>=33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0,this::handleBack);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(248,248,244));
        root.setOnApplyWindowInsetsListener((view,insets) -> {
            if (Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets safe=insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
                view.setPadding(safe.left,safe.top,safe.right,safe.bottom);
                return insets;
            }
            view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);
        setup();
        String pairedId=getIntent().getStringExtra("paired_id");
        if(pairedId!=null)try{paired=new PairedHosts(this).find(pairedId);if(paired==null)throw new Exception("配对记录不存在");hostAddress.setText(paired.getString("origin"));connect(paired.getString("origin"));}catch(Exception e){message("配对记录无法使用，请返回已配对电脑核对："+e.getMessage());}
        if (state!=null) message("系统已重建界面。重连后请先查询本人近期操作回执；未提交表单可能已丢失。");
    }

    private int dp(int value) { return (int)(value*getResources().getDisplayMetrics().density+.5f); }
    private TextView text(String value, int size) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size);
        view.setTextColor(Color.rgb(18,52,74)); view.setPadding(dp(14),dp(10),dp(14),dp(10)); return view;
    }
    private Button button(String label, View.OnClickListener listener) {
        Button view = new Button(this); view.setText(label); view.setAllCaps(false);view.setMinHeight(dp(48)); view.setOnClickListener(listener); return view;
    }
    private void message(String value) { if (status!=null) status.setText(value); }

    private void setup() {
        root.removeAllViews();
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(form,new ViewGroup.LayoutParams(-1,-2));root.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        form.addView(text("Winner 助手 · 0.3.0 连接",24));
        form.addView(button("扫码配对 / 已配对电脑",view->startActivity(new Intent(this,PairedHostsActivity.class))));
        form.addView(text("连接社团局域网主机，共用原平台账号和数据。电脑主机需要开机，手机与主机需要网络互通。",16));
        EditText address = new EditText(this);
        hostAddress=address;
        address.setSingleLine(true);
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        address.setHint("https://192.168.1.20:8088");
        address.setText(getPreferences(MODE_PRIVATE).getString("host",""));
        address.setContentDescription("主机 HTTPS 地址");
        address.setMinHeight(dp(56));
        form.addView(address,new LinearLayout.LayoutParams(-1,-2));
        status = text("仅保存主机地址；登录在主机页面内完成。",14); form.addView(status);
        form.addView(button("验证并连接",view -> {
            try {
                String target=HostPolicy.canonicalOrigin(address.getText().toString());
                ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(address.getWindowToken(),0);
                connect(target);
            } catch (IllegalArgumentException error) { message(error.getMessage()); }
        }));
        form.addView(button("证书与接入说明",view -> help()));
        form.addView(text("支持局域网与已授权VPN组网地址；先在电脑配置连接，再核对手机VPN、主机在线状态及证书。离线工作区只保存阅读快照与个人草稿。",14));
    }

    private void verifyEndpoint(String endpoint)throws Exception {
                HttpURLConnection connection=(HttpURLConnection)new URL(endpoint+"/api/local-network-info").openConnection(java.net.Proxy.NO_PROXY);
                try {
                connection.setConnectTimeout(6000); connection.setReadTimeout(6000);
                connection.setInstanceFollowRedirects(false); connection.setUseCaches(false);
                int http=connection.getResponseCode();
                if (http!=200) throw new java.io.IOException(http==403?"主机拒绝访问（403），请核对手机实际IP与允许客户端网段":"主机状态接口异常（HTTP "+http+"），请核对端口与电脑主机版本");
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                try (InputStream stream=connection.getInputStream()) {
                    byte[] buffer=new byte[4096];int count;
                    while ((count=stream.read(buffer))!=-1) {
                        if (data.size()+count>65536) throw new Exception("主机响应过大。");
                        data.write(buffer,0,count);
                    }
                }
                JSONObject info=new JSONObject(data.toString("UTF-8"));
                if (!info.optBoolean("success") || !info.optBoolean("secure") || !("lan".equals(info.optString("mode"))||"vpn".equals(info.optString("mode"))))
                    throw new java.io.IOException("此地址不是已开启的Winner LAN HTTPS主机，请在电脑点“开启手机连接”");
                } finally {connection.disconnect();}
    }

    private String vpnHint(){try{android.net.ConnectivityManager manager=(android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);for(android.net.Network network:manager.getAllNetworks()){android.net.NetworkCapabilities caps=manager.getNetworkCapabilities(network);if(caps!=null&&caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN))return "系统VPN已启用；还需核对组网账号、设备授权和主机状态。";}return "系统未检测到VPN连接；使用100.64—100.127地址时请先开启组网客户端。";}catch(Exception e){return "请在系统VPN设置中核对组网连接。";}}

    private void connect(String target) {
        if (verifying) { message("正在验证，请稍候；不会重复发送业务操作。");return; }
        verifying=true;
        final int attempt=++generation;
        message("正在验证主机和 HTTPS 证书…");
        worker.execute(() -> {
            String selected=target;JSONObject updated=null;
            String error=null;
            try {
                if(paired!=null){
                    final JSONObject profile=new JSONObject(paired.toString());final JSONObject[] confirmed={null};
                    selected=RoutePolicy.select(PairingTransport.routes(profile),endpoint->{
                        runOnUiThread(()->{if(attempt==generation)message("正在验证连接路径："+endpoint);});
                        JSONObject checked=PairingTransport.authorizeAt(profile,endpoint);
                        verifyEndpoint(endpoint);confirmed[0]=checked;
                    });
                    updated=confirmed[0];
                }else verifyEndpoint(target);
            } catch (RoutePolicy.Unreachable failure) {
                String nextStep = failure.getCause() instanceof javax.net.ssl.SSLException
                        ? "核对电脑地址和证书有效期。首次信任时，在已配对电脑保存此电脑CA，再到系统安全设置安装。"
                        : "在电脑向导核对主机是否已就绪。若电脑已换网，在手机重新扫描同一台电脑的二维码可更新地址。";
                error=nextStep+"\n"+vpnHint()+"\n"+failure.getMessage();
            } catch (javax.net.ssl.SSLException failure) {
                error="证书验证未通过：首次配对后请在已配对电脑中保存CA，再到手机设置安装为CA证书。也请核对IP、手机时间与有效期；不会忽略证书错误。";
            } catch (java.net.SocketTimeoutException failure) {
                error="连接超时：电脑可能休眠、IP已变化，或防火墙/校园网阻止互访。请在电脑连接向导核对“主机已就绪”与实际地址。";
            } catch (java.net.ConnectException failure) {
                error="端口未连接：请在电脑开启手机连接，保持主机运行，核对当前IP和端口。配置保存成功不等于服务已启动。";
            } catch (org.json.JSONException failure) {
                error="主机响应不是预期的Winner状态信息，请核对地址/端口，并升级电脑主机。";
            } catch (Exception failure) {
                error=vpnHint()+"\n连接未完成："+(failure.getMessage()==null?failure.getClass().getSimpleName():failure.getMessage());
            }
            final String resolved=selected;final JSONObject verifiedPair=updated;
            final String failure=error;
            runOnUiThread(() -> {
                verifying=false;
                if (attempt!=generation || isFinishing() || isDestroyed()) return;
                if (failure!=null) { message(failure); return; }
                origin=resolved;
                if(verifiedPair!=null){paired=verifiedPair;try{new PairedHosts(this).save(paired);}catch(Exception e){message("连接成功，但备用地址未能保存");}}
                getPreferences(MODE_PRIVATE).edit().putString("host",resolved).apply();
                showPlatform();
            });
        });
    }

    private void showPlatform() {
        root.removeAllViews();
        LinearLayout actions=new LinearLayout(this);
        actions.addView(button("主机",view -> chooseHost()),new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(button("刷新",view -> new AlertDialog.Builder(this).setTitle("刷新页面？")
                .setMessage("当前未提交表单可能丢失。结果未确认的治理操作，刷新后请查询原回执，不要重新建单。")
                .setNegativeButton("返回",null).setPositiveButton("刷新",(dialog,which) -> web.reload()).show()),new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(button("帮助",view -> help()),new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(button("草稿",view -> draftMenu()),new LinearLayout.LayoutParams(0,-2,1));
        actions.addView(button("文件",view -> withSession(session -> DownloadsActivity.launch(this,session,""))),new LinearLayout.LayoutParams(0,-2,1));
        Button home=button("本地首页",view->new AlertDialog.Builder(this).setTitle("回到离线首页？").setMessage("尚未提交的表单请先用“草稿”保存。已发给主机的操作不会撤销，返回后仍应查询原回执。")
            .setNegativeButton("留在平台",null).setPositiveButton("回到首页",(d,w)->finish()).show());root.addView(home);root.addView(button("业务离线快照与草稿",v->withSession(session->OfflineWorkspaceActivity.launch(this,session))));
        root.addView(actions);
        status=text("已验证主机 · "+origin,12); root.addView(status);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal); root.addView(progress,new LinearLayout.LayoutParams(-1,dp(3)));
        web=new WebView(this);
        WebView.setWebContentsDebuggingEnabled(false);
        WebSettings settings=web.getSettings();
        settings.setJavaScriptEnabled(true); settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false); settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptCanOpenWindowsAutomatically(false); settings.setSupportMultipleWindows(false);
        settings.setSafeBrowsingEnabled(true); settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request) {
                String url=request.getUrl().toString();
                if (HostPolicy.sameOrigin(origin,url)) return false;
                if (request.isForMainFrame() && request.hasGesture()) external(url);
                return true;
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request) {
                if (HostPolicy.sameOrigin(origin,request.getUrl().toString())) return null;
                return new WebResourceResponse("text/plain","UTF-8",403,"Blocked",Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
            }
            @Override public void onPageStarted(WebView view,String url,android.graphics.Bitmap icon) { pageFailed=false;progress.setVisibility(View.VISIBLE); }
            @Override public void onPageFinished(WebView view,String url) {
                progress.setVisibility(View.GONE);
                if (!pageFailed) message("主机 · "+origin+"；连接状态见页面顶部");
            }
            @Override public void onReceivedError(WebView view,WebResourceRequest request,WebResourceError error) {
                if (request.isForMainFrame()) { pageFailed=true;message("页面连接中断。恢复后先查询回执，勿重复提交；可手动刷新。"); }
            }
            @Override public void onReceivedHttpError(WebView view,WebResourceRequest request,WebResourceResponse response) {
                if (request.isForMainFrame()) { pageFailed=true;message("主机返回错误，请检查主机状态后手动刷新。"); }
            }
            @Override public void onReceivedSslError(WebView view,SslErrorHandler handler,SslError error) {
                handler.cancel();pageFailed=true;message("证书验证失败，已停止请求。请核对 IP、证书有效期和手机 CA 信任。");
            }
            @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail) {
                ++generation;cancelFile();root.removeView(view);view.destroy();web=null;
                setup();message("页面进程已停止。重连后先查询本人近期操作回执，勿重复提交；未提交表单可能已丢失。");
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view,int value) { progress.setProgress(value); }
            @Override public void onPermissionRequest(PermissionRequest request) { request.deny(); }
            @Override public boolean onShowFileChooser(WebView view,ValueCallback<Uri[]> callback,FileChooserParams params) {
                cancelFile();fileCallback=callback;
                Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("*/*");
                intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","text/plain","text/markdown","image/*","application/vnd.openxmlformats-officedocument.wordprocessingml.document"});
                try { startActivityForResult(intent,PICK_FILE); } catch (ActivityNotFoundException error) { cancelFile();message("设备没有可用的系统文件选择器。"); }
                return true;
            }
        });
        web.setDownloadListener((url,agent,disposition,type,length) -> {
            if(LocalPolicy.download(origin,url))withSession(session -> DownloadsActivity.launch(this,session,url));
            else new AlertDialog.Builder(this).setTitle("此下载使用平台原方式")
                .setMessage("原生下载中心只处理本主机附件。其他导出可在浏览器登录同一主机后完成，不把App令牌交给外部网站。")
                .setNegativeButton("返回",null).setPositiveButton("打开主机",(dialog,which)->external(origin)).show();
        });
        root.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        web.loadUrl(origin+"/");
    }

    private interface SessionAction { void run(PlatformAccess.Session session); }
    private String jsString(String value)throws Exception{Object decoded=new JSONTokener(value).nextValue();return decoded==JSONObject.NULL?"":String.valueOf(decoded);}
    private String draftScript()throws Exception{try(java.io.InputStream in=getAssets().open("native/platform-drafts.js")){return new String(PublicLibrary.read(in,32768),java.nio.charset.StandardCharsets.UTF_8);}}
    private void withSession(SessionAction action){
        if(web==null||origin==null||!HostPolicy.sameOrigin(origin,web.getUrl()))return;
        final int ticket=generation;final WebView active=web;final String host=origin;
        active.evaluateJavascript("localStorage.getItem('token')||''",result->{try{final String token=jsString(result);
            worker.execute(()->{try{final PlatformAccess.Session session=PlatformAccess.authenticate(host,token);runOnUiThread(()->{
                if(isDestroyed()||ticket!=generation||web!=active||!HostPolicy.sameOrigin(host,active.getUrl()))return;
                active.evaluateJavascript("localStorage.getItem('token')||''",again->{try{if(!token.equals(jsString(again))){message("账号已变化，请重新操作");return;}action.run(session);}catch(Exception e){message("无法验证当前账号");}});
            });}catch(Exception e){runOnUiThread(()->{if(!isDestroyed())message(e.getMessage());});}});
        }catch(Exception e){message("请先登录平台");}});
    }
    private void draftMenu(){new AlertDialog.Builder(this).setTitle("本机表单草稿")
        .setItems(new String[]{"保存当前治理/小Win输入","恢复到当前相同表单","清除当前账号表单草稿"},(dialog,which)->withSession(session->{
            DraftStore vault=new DraftStore(this);String scope="form|"+session.scope;
            if(which==2){try{vault.remove(scope);message("本账号表单草稿已清除");}catch(Exception e){message("草稿清理失败");}return;}
            if(which==0){
                String script;try{script="(function(){try{return ("+draftScript()+").capture("+JSONObject.quote(session.token)+");}catch(e){return JSON.stringify({error:e.message});}})()";}catch(Exception e){message("草稿组件不可用");return;}
                web.evaluateJavascript(script,result->{try{String value=jsString(result);JSONObject payload=new JSONObject(value);if(payload.has("error")){message(payload.getString("error"));return;}if(payload.getJSONArray("fields").length()==0){message("请先打开治理表单或填写小Win材料；没有读取其他页面输入");return;}vault.save(scope,value);message("本机草稿已加密保存；没有提交申请或生成内容");}catch(Exception e){message("草稿保存失败，未提交业务："+e.getMessage());}});
            }else{try{String value=vault.load(scope);if(value.isEmpty()){message("当前主机证书与账号没有表单草稿");return;}JSONObject payload=new JSONObject(value);if(payload.getInt("schema")!=2)throw new Exception("版本不支持");
                    new AlertDialog.Builder(this).setTitle("核对后恢复输入？").setMessage("只恢复到同类型、同字段或同技能版本的输入，不自动提交。编辑已有商品等对象时，请另行确认对象编号；本草稿不是对象版本快照。请重新核对规则、金额、库存和资格。")
                    .setNegativeButton("返回",null).setPositiveButton("填回输入",(d,w)->withSession(current->{if(!current.scope.equals(session.scope)){message("账号或主机已变化，未恢复");return;}
                        String script;try{script="(function(){try{return ("+draftScript()+").restore("+JSONObject.quote(current.token)+","+JSONObject.quote(value)+");}catch(e){return e.message;}})()";}catch(Exception e){message("草稿组件不可用");return;}
                        web.evaluateJavascript(script,r->{try{message(jsString(r));}catch(Exception e){message("恢复结果无法读取，请核对表单");}});
                    })).show();
            }catch(Exception e){message("草稿无法读取，原文件已保留");}}
        })).show();}

    private void chooseHost() {
        new AlertDialog.Builder(this).setTitle("返回连接设置并清除登录？")
                .setMessage("请先查询待确认回执并退出账号。继续会清除本 App 的登录、缓存和本标签页暂存表单，不撤销已发给主机的操作。")
                .setNegativeButton("留在平台",null).setPositiveButton("清除并返回",(dialog,which) -> {
                    ++generation;cancelFile();paired=null;
                    if (web!=null) { web.stopLoading();web.clearHistory();web.clearCache(true);root.removeView(web);web.destroy();web=null; }
                    WebStorage.getInstance().deleteOrigin(origin);
                    CookieManager.getInstance().removeAllCookies(value -> { CookieManager.getInstance().flush();setup(); });
                }).show();
    }

    private void external(String url) {
        try {
            URI uri=new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost()==null || uri.getRawUserInfo()!=null) return;
            new AlertDialog.Builder(this).setTitle("在外部浏览器打开？").setMessage(uri.getHost())
                    .setNegativeButton("返回",null).setPositiveButton("打开",(dialog,which) -> {
                        try { startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)); }
                        catch (ActivityNotFoundException error) { message("未找到可用浏览器。"); }
                    }).show();
        } catch (Exception ignored) { message("不支持此链接。"); }
    }

    private void help() {
        new AlertDialog.Builder(this).setTitle("接入说明 · 0.3.0-pilot")
                .setMessage("1. 电脑运行 Winner LAN HTTPS 主机，手机与电脑网络互通。\n2. 填电脑展示的私网 IP 和端口；手机不能用127.0.0.1。\n3. 核对ca.crt指纹后在手机信任用户CA；不接收私钥、不忽略SSL错误。\n4. 超时后先查询原回执，不自动重试记账。\n5. 工具栏可显式保存/恢复治理和小Win输入草稿，按主机地址、证书和账号隔离；换证后不会隐式复用旧草稿。\n6. 附件可在原生下载中心另存；CSV/blob导出仍可按平台方式处理。\n\n本地首页提供公开资料、个人草稿、原创小游戏与工具；不提供离线业务账本、后台保活或本地大模型。")
                .setNegativeButton("关闭",null).setPositiveButton("打开安全设置",(dialog,which) -> {
                    try { startActivity(new Intent(Settings.ACTION_SECURITY_SETTINGS)); }
                    catch (ActivityNotFoundException error) { Toast.makeText(this,"请手动打开系统安全设置",Toast.LENGTH_LONG).show(); }
                }).show();
    }

    private void cancelFile() { if (fileCallback!=null) { fileCallback.onReceiveValue(null);fileCallback=null; } }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if (request==PICK_FILE && fileCallback!=null) {
            Uri value=result==RESULT_OK && data!=null ? data.getData() : null;
            fileCallback.onReceiveValue(value!=null && "content".equals(value.getScheme()) ? new Uri[]{value} : null);fileCallback=null;
        }
    }
    private void handleBack() { if (web!=null && web.canGoBack()) web.goBack(); else if (web!=null) chooseHost(); else finish(); }
    @Override public void onBackPressed() { handleBack(); }
    @Override protected void onPause() { if (web!=null) web.onPause();super.onPause(); }
    @Override protected void onResume() { super.onResume();if (web!=null) web.onResume(); }
    @Override protected void onDestroy() {
        ++generation;cancelFile();worker.shutdownNow();
        if (web!=null) { root.removeView(web);web.destroy();web=null; }
        super.onDestroy();
    }
}
