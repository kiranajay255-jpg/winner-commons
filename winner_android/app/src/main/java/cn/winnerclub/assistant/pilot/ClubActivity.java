package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import com.chaquo.python.*;
import com.chaquo.python.android.AndroidPlatform;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import org.json.JSONObject;

/** Separate process: locking destroys Python sessions and the in-memory SQLite database. */
public final class ClubActivity extends LocalActivity {
    private static final String ORIGIN = "https://club.winner.invalid";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private ClubVault vault;
    private CloudShelf shelf;
    private final ScheduledExecutorService relayThread=Executors.newSingleThreadScheduledExecutor();
    private volatile String active44="",receipt44="",summary44="仅本机 · 数据已加密";
    private boolean rememberLogin;
    private volatile boolean alive44=true;
    private TextView badge44;
    private DraftStore local44(){return new DraftStore(this,"login44");}
    private Relay44 profile44() throws Exception {
        return new Relay44(new DraftStore(this,"sync-profile43").load("profile"));
    }
    private String scope44(Relay44 relay,String user) throws Exception {
        return DraftStore.hash(relay.id+":"+vault.focusNamespace()+":"+lastExportKey+":"+user);
    }
    private void status44(String msg){
        summary44=msg;
        runOnUiThread(()->{if(badge44!=null)badge44.setText(msg+"    ›");});
    }
    private JSONObject op44(String token,String op,String profile,String arg) throws Exception{
        if(!alive44||failed||token.isEmpty()||!active44.equals(token))throw new IllegalStateException();
        return new JSONObject(engine.callAttr("cloud44",token,op,profile,arg,new WireSink("")).toString());
    }
    private void center44(){
        final String token=active44;
        if(token.isEmpty()){Toast.makeText(this,"登录后可管理协同",Toast.LENGTH_SHORT).show();return;}
        worker.execute(()->{
            try{
                Relay44 relay=profile44();
                String who=engine.callAttr("remember44",token).toString();
                String scope=scope44(relay,new org.json.JSONArray(who).getString(1));
                JSONObject review=op44(token,"review",relay.id,"");
                runOnUiThread(()->{if(!isFinishing()&&active44.equals(token))panel44(relay,scope,review,token);});
            }catch(Exception e){
                runOnUiThread(()->{if(!isFinishing())new AlertDialog.Builder(this).setTitle("连接与同步")
                    .setMessage("本机可离线使用。自动协同需要社长账号和已验证的管理员连接串。")
                    .setPositiveButton("配置云服务",(d,w)->cloud()).setNeutralButton("局域网",(d,w)->wireMenu())
                    .setNegativeButton("返回",null).show();});
            }
        });
    }
    private void panel44(Relay44 relay,String scope,JSONObject review,String token){
        SharedPreferences prefs=getPreferences(0);
        LinearLayout list=new LinearLayout(this);list.setOrientation(1);list.setPadding(dp(20),dp(8),dp(20),dp(18));
        ScrollView scroll=new ScrollView(this);scroll.addView(list);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("协同中心").setView(scroll).setNegativeButton("返回",null).create();
        list.addView(label(relay.origin+"\n"+summary44+" · 版本 "+review.optInt("seq"),14));
        CheckBox sync=new CheckBox(this),backup=new CheckBox(this);
        sync.setText("自动交换社团记录");backup.setText("此设备负责整库云备份");
        sync.setChecked(prefs.getBoolean(scope,false));backup.setChecked(prefs.getBoolean(scope+"b",false));
        for(CheckBox cb:new CheckBox[]{sync,backup}){cb.setMinHeight(dp(50));cb.setTextColor(0xff13655d);list.addView(cb);}
        list.addView(label("保持管理室开启，联网后自动重试。增量包含项目、成员、赛事和待办等。整库备份还包含所有账号和库内其他业务，仅在获授权的可信服务启用。已有云版本不会被自动接管。",14));
        Button save=action("应用并检查",()->{
            if(!active44.equals(token))return;
            prefs.edit().putBoolean(scope,sync.isChecked()).putBoolean(scope+"b",backup.isChecked()).apply();
            dialog.dismiss();status44(sync.isChecked()||backup.isChecked()?"待同步 · 检查网络":"仅本机 · 自动协同已关闭");
            relayThread.execute(this::cycle44);
        });primary(save);list.addView(save);
        list.addView(action("局域网与配对",()->{dialog.dismiss();wireMenu();}));
        list.addView(action("加密版本与恢复",()->{dialog.dismiss();cloud();}));
        org.json.JSONArray items=review.optJSONArray("items"),log=review.optJSONArray("audit");
        list.addView(label("待核对  "+items.length(),17));
        for(int i=0;i<items.length();i++){
            final org.json.JSONArray item=items.optJSONArray(i);
            list.addView(action(item.optString(0)+" · v"+item.optInt(4),()->{
                new AlertDialog.Builder(this).setTitle("核对差异").setMessage(item.optString(1))
                .setNegativeButton("稍后",null)
                .setNeutralButton("保留本机",(d,w)->{dialog.dismiss();choose44(token,relay,item,false);})
                .setPositiveButton("采用云端",(d,w)->{dialog.dismiss();choose44(token,relay,item,true);}).show();
            }));
        }
        list.addView(label("最近处理记录",17));
        for(int i=0;i<log.length();i++)list.addView(label(log.optString(i),13));
        dialog.show();
    }
    private void choose44(String token,Relay44 relay,org.json.JSONArray item,boolean remote){
        worker.execute(()->{
            try{
                String arg=new org.json.JSONArray().put(item.getString(0)).put(item.getString(2)).put(item.getString(3)).put(remote).toString();
                op44(token,"choose",relay.id,arg);
                status44("已记录选择 · 重开业务页查看");
                relayThread.execute(this::cycle44);
            }catch(Exception e){status44("版本已变化 · 请重新核对");}
        });
    }
    private void guard44(String token,Relay44 relay,String scope,String flag) throws Exception{
        if(!alive44||!token.equals(active44)||!profile44().id.equals(relay.id)||!getPreferences(0).getBoolean(scope+flag,false))
            throw new IllegalStateException();
    }
    private void cycle44(){
        String token=active44;
        if(!alive44||token.isEmpty()||failed)return;
        try{
            Relay44 relay=profile44();
            String who=worker.submit(()->engine.callAttr("remember44",token).toString()).get();
            if(who.isEmpty()){active44="";status44("登录已过期 · 重新登录后继续");return;}
            String scope=scope44(relay,new org.json.JSONArray(who).getString(1));
            SharedPreferences prefs=getPreferences(0);
            boolean auto=prefs.getBoolean(scope,false),copy=prefs.getBoolean(scope+"b",false);
            if(!auto&&!copy)return;
            JSONObject state=worker.submit(()->op44(token,"state",relay.id,"")).get();
            String msg="本机";
            if(auto){
                int exchanged=0;
                for(;exchanged<12;exchanged++){
                    guard44(token,relay,scope,"");
                    String path=state.getString("path");
                    int seq=state.getInt("seq");
                    Relay44.Result next=relay.call(path,null,seq);
                    String packet;
                    if(next.bytes.length==0){
                        if(next.revision!=seq)throw new IOException();
                        JSONObject push=worker.submit(()->op44(token,"push",relay.id,"")).get();
                        if(!push.has("packet"))break;
                        packet=push.getString("packet");
                        guard44(token,relay,scope,"");
                        relay.call(path,android.util.Base64.decode(packet,2),seq);
                    }else{
                        if(next.revision!=seq+1)throw new IOException();
                        packet=android.util.Base64.encodeToString(next.bytes,2);
                    }
                    state=worker.submit(()->{guard44(token,relay,scope,"");return op44(token,"merge",relay.id,packet);}).get();
                }
                msg=exchanged==12?"正在追赶版本":exchanged>0?"已交换 · 重开业务页查看":"已同步";
                if(state.getInt("count")>0)msg+=" · "+state.getInt("count")+" 条待核对";
            }
            if(copy){
                int last=prefs.getInt(scope+"rev",0);
                if(System.currentTimeMillis()-prefs.getLong(scope+"time",0)>=900000L){
                    String logicalHash=worker.submit(()->DraftStore.hash(lastSaved)).get();
                    if(!logicalHash.equals(prefs.getString(scope+"logical",""))){
                    byte[] data=worker.submit(()->{
                        op44(token,"state",relay.id,"");
                        ByteArrayOutputStream out=new ByteArrayOutputStream();vault.export(out);return out.toByteArray();
                    }).get();
                    String hash=PublicLibrary.digest(data);
                    if(!hash.equals(prefs.getString(scope+"hash",""))){
                        guard44(token,relay,scope,"b");
                        try{
                            int rev=relay.call(lastExportKey.equals("pcExport")?"pc":"local",data,last).revision;
                            prefs.edit().putInt(scope+"rev",rev).putString(scope+"hash",hash).putString(scope+"logical",logicalHash).putLong(scope+"time",System.currentTimeMillis()).commit();
                            last=rev;
                        }catch(ConcurrentModificationException e){
                            prefs.edit().putBoolean(scope+"b",false).apply();status44(msg+" · 云备份有新版本，已暂停");return;
                        }
                    }
                }
                }
                msg+=" · 备份 v"+last;
            }
            status44(msg);
        }catch(ConcurrentModificationException e){status44("云端有更新 · 等待重试");}
        catch(SecurityException e){status44("请重新验证云服务");}
        catch(IOException e){status44("离线或服务不可用 · 稍后重试");}
        catch(Exception e){if(!token.isEmpty()&&active44.equals(token)&&e instanceof ExecutionException)status44("协同暂停 · 核对账号与版本");}
    }
    private void cloud(){
        shelf=new CloudShelf(this,worker,lastExportKey,(intent,code)->{
            picking=true;
            try{startActivityForResult(intent,code);}catch(ActivityNotFoundException e){picking=false;}
        });
        shelf.show();
    }
    private android.os.CancellationSignal authentication;
    private boolean enrolling;
    private void biometrics(String password,boolean pc){
        final android.os.CancellationSignal signal=new android.os.CancellationSignal();
        authentication=signal;
        VaultBiometric.prompt(this,lastExportKey,password,signal,result->{
            if(signal!=authentication||isFinishing()||isDestroyed())return;
            authentication=null;
            if(password!=null){
                Toast.makeText(this,result==null?"未启用，仍可用原口令":"已启用本机库生物识别",Toast.LENGTH_SHORT).show();
                showClub();
            }else if(result!=null){
                status.setText("正在解锁…");
                worker.execute(()->unlock(result,pc));
            }else{
                busy=false;status.setText("验证取消或不可用，请用原口令解锁。");
            }
        });
    }
    private WebView web;
    private TextView status;
    private PyObject engine;
    private Uri incoming;
    private File root;
    private boolean busy, picking, autoCheck, checking;
    private String lastExportKey;
    private volatile boolean failed;

    private int dp(int n) { return (int)(n * getResources().getDisplayMetrics().density + .5); }
    private TextView label(String text, int size) {
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(Color.rgb(22, 48, 65));
        v.setPadding(0, dp(8), 0, dp(8));
        return v;
    }
    private Button action(String title, Runnable run) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextColor(0xff105e58);
        b.setTextSize(15);
        b.setMinWidth(0);
        b.setMinHeight(dp(48));
        b.setMinimumWidth(0);
        b.setPadding(dp(6),dp(8),dp(6),dp(8));
        b.setBackgroundResource(android.R.drawable.list_selector_background);
        b.setOnClickListener(v -> run.run());
        return b;
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (android.os.Build.VERSION.SDK_INT >= 28) WebView.setDataDirectorySuffix("winner_club");
        classic=getIntent().getBooleanExtra("classic",false);
        destination=getIntent().getStringExtra("destination");
        renderLock(getPreferences(0).getBoolean("lastPc",false));
    }

    private void renderLock(boolean pc) {
        incoming = null;
        vault = new ClubVault(this, pc);
        lastExportKey = pc ? "pcExport" : "localExport";
        root = new File(getFilesDir(), "club-runtime-18");
        ScrollView scroll = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(38), dp(22), dp(30));
        scroll.setBackground(new android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xffdaf2eb,0xfff7fbfa,0xffedf4fa}));
        scroll.addView(box);
        TextView eyebrow=label("WINNER    /    本机管理室",13);
        eyebrow.setLetterSpacing(.09f);eyebrow.setTextColor(0xff126857);box.addView(eyebrow);
        box.addView(label(pc ? "电脑同步库" : "手机独立库", 30));
        box.addView(label(vault.exists() ? "解锁本机库，离线也能继续工作。" :
                pc ? "请先选择电脑导出的加密包，输入两遍交换口令。登录沿用原账号密码。" :
                "新建后管理员为 admin，初始密码同库口令。已有电脑账号请切换到电脑同步库。", 16));
        EditText secret = new EditText(this);
        secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        secret.setHint("至少 12 位，包含英文字母和数字");
        secret.setSaveEnabled(false);
        secret.setSingleLine(true);
        secret.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        box.addView(secret);
        EditText repeat = new EditText(this);
        repeat.setInputType(secret.getInputType());
        repeat.setHint("确认新口令");
        repeat.setSaveEnabled(false);
        for(EditText input:new EditText[]{secret,repeat}){
            android.graphics.drawable.GradientDrawable field=new android.graphics.drawable.GradientDrawable();
            field.setColor(0xfaffffff);field.setCornerRadius(dp(16));field.setStroke(dp(1),0xffb6d6d1);
            input.setBackground(field);input.setMinHeight(dp(54));input.setTextColor(0xff163539);
            input.setHintTextColor(0xff58716e);input.setTextSize(16);input.setPadding(dp(14),dp(10),dp(14),dp(10));
        }
        if (!vault.exists()){
            LinearLayout.LayoutParams r=new LinearLayout.LayoutParams(-1,-2);r.topMargin=dp(8);box.addView(repeat,r);
        }
        status = label("口令无法找回。换机或清除应用前，请先导出加密包。", 14);
        CheckBox enable=new CheckBox(this);
        enable.setText("口令验证后启用指纹或安全人脸");
        enable.setTextColor(0xff175349);
        enable.setMinHeight(dp(48));
        boolean supported=VaultBiometric.available(this);
        boolean paired=VaultBiometric.enabled(this,lastExportKey);
        if(supported&&!paired){
            box.addView(enable);
            box.addView(label("仅限本人设备。任何已录入且符合系统要求的生物特征都可解锁本库。首次仍需登录业务账号。",13));
        }
        CheckBox auto = new CheckBox(this);
        auto.setText("解锁后自动联网核对赛事官网（每项每天一次）");
        String setting = pc ? "pcRefresh" : "localRefresh";
        auto.setChecked(getPreferences(0).getBoolean(setting, false));
        CheckBox keep=new CheckBox(this);
        keep.setText("解锁后继续本机登录 · 仅限个人设备");
        keep.setTextColor(0xff15574e);keep.setMinHeight(dp(48));
        rememberLogin=getPreferences(0).getBoolean(lastExportKey+"keep44",false);
        keep.setChecked(rememberLogin);
        keep.setOnCheckedChangeListener((v,enabled)->{
            rememberLogin=enabled;
            getPreferences(0).edit().putBoolean(lastExportKey+"keep44",enabled).apply();
            if(!enabled)try{local44().remove(lastExportKey);}catch(Exception ignored){}
        });
        box.addView(keep);
        auto.setTextColor(0xff15574e);
        LinearLayout optional=new LinearLayout(this);optional.setOrientation(1);optional.setVisibility(View.GONE);
        optional.addView(auto);
        Button more=action("备份、切换库与偏好  ⌄",()->{});
        more.setOnClickListener(v->{
            boolean fold=optional.getVisibility()==View.VISIBLE;
            optional.setVisibility(fold?View.GONE:View.VISIBLE);
            more.setText(fold?"备份、切换库与偏好  ⌄":"收起设置  ⌃");
        });
        if(paired&&vault.exists()){
            if(supported){
                Button bio=action("使用指纹或安全人脸",()->{
                    if(busy)return;
                    if(incoming!=null){status.setText("导入备份必须输入原口令");return;}
                    autoCheck=auto.isChecked();busy=true;enrolling=false;secret.setText("");
                    biometrics(null,pc);
                });
                primary(bio);box.addView(bio,3);
            }
            box.addView(action("关闭本库生物识别",()->{
                if(busy)return;
                new AlertDialog.Builder(this).setMessage("关闭后需原口令解锁，数据不会删除。")
                    .setNegativeButton("取消",null).setPositiveButton("关闭",(d,w)->{
                        if(!busy){VaultBiometric.clear(this,lastExportKey);renderLock(pc);}
                    }).show();
            }));
        }
        if (vault.exists()) {
            long last = getPreferences(0).getLong(lastExportKey,0);
            String when = last == 0 ? "尚未导出" : "上次导出 " + android.text.format.DateFormat.format("yyyy-MM-dd HH:mm",last);
            box.addView(label(when + (System.currentTimeMillis()-last >= 604800000L ?
                    (pc ? " · 建议本周同步，回传前请先预检" : " · 建议本周备份") : ""),14));
        }
        Button open = action(vault.exists() ? "解锁本机库" : "创建或打开本机库", () -> {
            String password = secret.getText().toString();
            if (!password.matches("(?=.*[A-Za-z])(?=.*[0-9])[A-Za-z0-9]{12,64}")) {
                status.setText("请输入 12–64 位英文字母与数字组合");
                return;
            }
            if (!vault.exists() && !password.equals(repeat.getText().toString())) {
                status.setText("两次口令不一致");
                return;
            }
            if (busy) return;
            if (pc && !vault.exists() && incoming == null) {
                status.setText("请先选择电脑导出的加密包");
                return;
            }
            enrolling=enable.isChecked();
            autoCheck = auto.isChecked();
            getPreferences(0).edit().putBoolean(setting,autoCheck).apply();
            busy = true;
            secret.setText("");
            repeat.setText("");
            status.setText("正在核对口令并启动本机平台…");
            worker.execute(() -> unlock(password,pc));
        });
        primary(open);
        open.setTextColor(Color.WHITE);
        box.addView(open);
        box.addView(action("云工作区 · 用原站账号进入",()->{if(!busy)startActivity(new Intent(this,CloudDesk.class));}));
        if(pc&&!vault.exists()){optional.setVisibility(View.VISIBLE);more.setText("收起设置  ⌃");}
        optional.addView(action(pc ? "选择电脑导出的加密包" : "恢复手机独立库备份", () -> {
            if (busy) return;
            Runnable pick = () -> {
                picking = true;
                startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE), 71);
            };
            if (!vault.exists()) pick.run();
            else new AlertDialog.Builder(this).setTitle("用所选备份替换当前库？")
                    .setMessage("请先导出手机加密包。未传回电脑的修改会被替换。只接受同一主机和相同口令。")
                    .setNegativeButton("取消", null).setPositiveButton("继续选文件", (d,w) -> pick.run()).show();
        }));
        optional.addView(action(pc ? "切换到手机独立库" : "已有电脑账号 · 切换到电脑同步库", () -> {
            if (!busy) renderLock(!pc);
        }));
        if (vault.hasBackup()) optional.addView(action("导出上次无线同步前的副本", () -> {
            if (busy) return;
            picking = true;
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                    .putExtra(Intent.EXTRA_TITLE,"Winner-before-"+System.currentTimeMillis()+".winnerphone"),73);
        }));
        box.addView(action("云同步 · 加密版本",()->{if(!busy)cloud();}));
        box.addView(more);box.addView(optional);box.addView(status);
        setContentView(scroll);
    }

    private void unlock(String password, boolean pcSlot) {
        try {
            String saved;
            try (InputStream in = incoming == null ? null : getContentResolver().openInputStream(incoming)) {
                if (incoming != null && in == null) throw new IOException();
                saved = vault.unlock(password, in);
            }
            unpack();
            if (!Python.isStarted()) Python.start(new AndroidPlatform(this));
            engine = Python.getInstance().getModule("phone_engine");
            String initial = engine.callAttr("start", root.getAbsolutePath(), password, saved).toString();
            if (new JSONObject(initial).getString("base").isEmpty() == pcSlot) throw new IOException();
            vault.save(initial);
            lastSaved = initial;
            try{
                if(incoming!=null||!rememberLogin)local44().remove(lastExportKey);
                else receipt44=engine.callAttr("resume44",local44().load(lastExportKey)).toString();
            }catch(Exception ignored){receipt44="";}
            getPreferences(0).edit().putBoolean("lastPc",pcSlot).apply();
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                if(enrolling)biometrics(password,pcSlot);else showClub();
            });
        } catch (Throwable error) {
            android.util.Log.e("WinnerClub", "startup " + error.getClass().getSimpleName());

            runOnUiThread(() -> {
                busy = engine != null;
                status.setText(busy ? "本机引擎未就绪，请返回首页重试。原加密包已保留。" : "无法打开，请检查口令和文件，或返回首页重试。");
            });
        }
    }

    private void unpack() throws IOException {
        try (ZipInputStream zip = new ZipInputStream(getAssets().open("club.zip"))) {
            ZipEntry entry;
            byte[] buffer = new byte[32768];
            while ((entry = zip.getNextEntry()) != null) {
                File file = new File(root, entry.getName());
                if (!file.getCanonicalPath().startsWith(root.getCanonicalPath() + "/")) throw new IOException();
                file.getParentFile().mkdirs();
                try (FileOutputStream out = new FileOutputStream(file)) {
                    int count;
                    while ((count = zip.read(buffer)) > 0) out.write(buffer, 0, count);
                }
            }
        }
    }

    private WebResourceResponse asset(Uri uri) {
        try {
            if (!ORIGIN.equals(uri.getScheme() + "://" + uri.getAuthority())) throw new IOException();
            String path = uri.getPath();
            if (path.equals("/")) path = "/index.html";
            if (path.startsWith("/web/")) path = path.substring(4);
            File dir = new File(root, "v2.0");
            File file = new File(dir, path.substring(1));
            if (!file.getCanonicalPath().startsWith(dir.getCanonicalPath() + "/")) throw new IOException();
            String ext = path.substring(path.lastIndexOf('.') + 1);
            String type = ext.equals("js") ? "text/javascript" : MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            if (type == null) throw new IOException();
            return new WebResourceResponse(type,"UTF-8",200,"OK",
                    Collections.singletonMap("Cache-Control","no-store"),new FileInputStream(file));
        } catch (Exception e) {
            return new WebResourceResponse("text/plain","UTF-8",403,"Blocked", Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
        }
    }

    private boolean syncing;
    private AlertDialog progress;

    private Set<String> addresses(){return addresses(null);}
    private Set<String> addresses(org.json.JSONArray networksOut){
        java.util.Set<String> addresses = new LinkedHashSet<>();
        try {
            android.net.ConnectivityManager networks = (android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
            for (android.net.Network net : networks.getAllNetworks()) {
                android.net.NetworkCapabilities caps = networks.getNetworkCapabilities(net);
                android.net.LinkProperties props = networks.getLinkProperties(net);
                if (caps == null || props == null || !(caps.hasTransport(1) || caps.hasTransport(3))) continue;
                for (android.net.LinkAddress address : props.getLinkAddresses()) {
                    String ip = address.getAddress().getHostAddress();
                    if (privateAddress(ip)){
                        addresses.add(ip);
                        if(networksOut!=null) networksOut.put(new org.json.JSONArray().put(ip).put(address.getPrefixLength()));
                    }
                }
            }
        } catch (Exception ignored) {}
        return addresses;
    }

    private void wireMenu() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(12), dp(20), dp(18));
        content.addView(label("无线同步", 24));
        String scope = lastExportKey;
        String peer = getPreferences(0).getString(scope+"peer","");
        content.addView(label("两端须持有同一管理库和口令。请先保存表单。只同步业务记录与公开论坛，同一条记录有分歧时两边都保留。", 14));
        String last = getPreferences(0).getString(scope+"result","尚未同步");
        content.addView(label("最近一次完成的同步  ·  "+last,14));
        long exported=getPreferences(0).getLong(lastExportKey,0);
        String backup=exported==0?"暂无导出记录":android.text.format.DateFormat.format("yyyy-MM-dd HH:mm",exported).toString();
        content.addView(label("当前库  ·  "+("pcExport".equals(lastExportKey)?"电脑同步库":"手机独立库")
                +"\n上次导出  ·  "+backup+"\n同步前副本  ·  "+(vault.hasBackup()?"可在解锁页导出":"暂无"),14));
        if(System.currentTimeMillis()-exported>=604800000L)
            content.addView(label("建议先返回主界面导出加密包，并核对保存位置。",14));
        EditText target = new EditText(this);
        target.setSingleLine(true);
        target.setInputType(InputType.TYPE_CLASS_PHONE);
        target.setHint("对方显示的 Wi-Fi 地址");
        target.setText(peer);
        content.addView(target);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        AlertDialog menu = new AlertDialog.Builder(this).setView(scroll).setNegativeButton("关闭",null).create();
        if(privateAddress(peer)){
            Button again = action("再次同步  ·  "+peer,()->{});
            primary(again);
            content.addView(again,1);
            again.setOnClickListener(v->{
                menu.dismiss();
                beginWire(peer,false);
            });
            content.addView(action("忘记地址",()->{
                getPreferences(0).edit().remove(scope+"peer").apply();
                menu.dismiss();
                wireMenu();
            }),2);
        }
        Button search=action("发现附近的同库设备",()->{});
        search.setOnClickListener(v->{
            search.setEnabled(false);
            search.setText("正在查找接收端…");
            web.evaluateJavascript("localStorage.getItem('token') || ''",raw->worker.execute(()->{
                JSONObject result;
                try{
                    String token=new org.json.JSONArray("["+raw+"]").getString(0);
                    org.json.JSONArray networks=new org.json.JSONArray();
                    addresses(networks);
                    result=new JSONObject(engine.callAttr("find_peers",token,networks.toString()).toString());
                }catch(Exception e){result=new JSONObject();}
                final JSONObject response=result;
                runOnUiThread(()->{
                    if(isFinishing() || !menu.isShowing()) return;
                    search.setEnabled(true);
                    search.setText("重新发现同库设备");
                    org.json.JSONArray peers=response.optJSONArray("peers");
                    if(peers==null || peers.length()==0){
                        Toast.makeText(this,response.optString("error","未发现设备，请先在对端开启接收，或改用扫码、手动地址"),Toast.LENGTH_LONG).show();
                        return;
                    }
                    String[] names=new String[peers.length()];
                    for(int i=0;i<names.length;i++)names[i]=peers.optString(i);
                    new AlertDialog.Builder(this).setTitle("选择设备并双向同步").setItems(names,(dialog,i)->{
                        if(privateAddress(names[i])){menu.dismiss();beginWire(names[i],false);}
                    }).setNegativeButton("取消",null).show();
                });
            }));
        });
        content.addView(search,1);
        content.addView(action("可信设备  ·  首次配对与管理",()->{menu.dismiss();trustCenter("list","","");}),1);
        Button send = action("立即双向同步", () -> {
            String ip = target.getText().toString().trim();
            if (!privateAddress(ip)) { target.setError("请输入局域网 IPv4 地址"); return; }
            menu.dismiss();
            beginWire(ip,false);
        });
        primary(send);
        content.addView(send);
        content.addView(action("扫码连接同库手机",()->{
            menu.dismiss();
            picking=true;
            startActivityForResult(new Intent(this,ScanActivity.class).putExtra("prefix","winnersync://"),91);
        }));
        content.addView(label("另一台手机也可以接收",17));
        content.addView(label("在本机开启 90 秒接收窗口，仅允许一台同库管理设备接入。请保持页面打开。",14));
        Set<String> addresses=addresses();
        if (addresses.isEmpty()) content.addView(label("未检测到可用的 Wi-Fi 地址，请检查网络后再打开。",14));
        for (String ip : addresses) content.addView(action("本机接收  ·  "+ip, () -> {
            menu.dismiss();
            beginWire(ip,true);
        }));
        content.addView(action("资料速览 · 项目 / 比赛 / 成员",()->{ menu.dismiss(); openRoom(null); }));
        menu.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        menu.show();
    }

    private void openRoom(String address){
        web.evaluateJavascript("localStorage.getItem('token') || ''",raw->{
            worker.execute(()->{
                try {
                    String token=new org.json.JSONArray("["+raw+"]").getString(0);
                    JSONObject rows=new JSONObject(engine.callAttr("catalog",token).toString());
                    runOnUiThread(()->{
                        if(isFinishing() || room!=null || circle!=null)return;
                        if(address!=null && address.startsWith("circle:")){
                            circle=new CirclePanel(this);
                            circle.host(address.substring(7),rows,(group,device,req)->worker.submit(()->{
                                if(failed || isFinishing())throw new IOException();
                                JSONObject response=new JSONObject(engine.callAttr("circle_jobs",token,group,device,req.toString()).toString());
                                if(response.optBoolean("saved"))persist();
                                return response;
                            }).get(7,TimeUnit.SECONDS));
                            return;
                        }
                        if(address==null)RoomPanel.directory(this,rows.optJSONArray("社长"));
                        else {
                            room=new RoomPanel(this,rows);
                            room.host(address);
                        }
                    });
                } catch(Exception e) {runOnUiThread(()->Toast.makeText(this,"请先使用社长账号登录",Toast.LENGTH_LONG).show());}
            });
        });
    }

    private void desk(){
        web.evaluateJavascript("localStorage.getItem('token') || ''",raw->{
            new SmartDesk(this,(op,arg,done)->worker.execute(()->{
                try{
                    if(failed)throw new IOException();
                    String token=new org.json.JSONArray("["+raw+"]").getString(0);
                    JSONObject data=new JSONObject(engine.callAttr("desk",token,op,arg).toString());
                    if(data.optBoolean("saved"))persist();
                    runOnUiThread(()->{if(!isFinishing())done.accept(data);});
                }catch(Exception e){runOnUiThread(()->{if(!isFinishing())done.accept(null);});}
            })).open();
        });
    }

    private void roomOptions(){
        LinearLayout choices=new LinearLayout(this);
        choices.setOrientation(LinearLayout.VERTICAL);
        choices.setPadding(dp(18),dp(12),dp(18),dp(8));
        choices.addView(label("临时房间仅本场保留。固定群在本机加密保存最近 120 条文字，已授权设备可重连。成员看比赛、已发布通知的标题，部长另可看项目与成员名录。请核对内容后再授权。",15));
        AlertDialog pick=new AlertDialog.Builder(this).setTitle("协作室").setView(choices).setNegativeButton("取消",null).create();
        choices.addView(action("智能工作台 · 小Win",()->{pick.dismiss();desk();}));
        choices.addView(action("预览资料",()->{pick.dismiss();openRoom(null);}));
        Set<String> networks=addresses();
        if(networks.isEmpty())choices.addView(label("请先连接 Wi-Fi",14));
        for(String ip:networks)choices.addView(action("开启房间  ·  "+ip,()->{pick.dismiss();openRoom(ip);}));
        for(String ip:networks)choices.addView(action("开启固定群  ·  "+ip,()->{pick.dismiss();openRoom("circle:"+ip);}));
        pick.show();
    }

    private boolean privateAddress(String value) {
        if (value == null || !android.util.Patterns.IP_ADDRESS.matcher(value).matches() || value.contains(":")) return false;
        try { return java.net.InetAddress.getByName(value).isSiteLocalAddress(); }
        catch (Exception e) { return false; }
    }

    private void trustCenter(String operation,String peer,String name){
        if(syncing || failed || web==null)return;
        web.evaluateJavascript("localStorage.getItem('token') || ''",raw->worker.execute(()->{
            try{
                String token=new org.json.JSONArray("["+raw+"]").getString(0);
                JSONObject result=new JSONObject(engine.callAttr("manage_devices",token,operation,peer,name).toString());
                runOnUiThread(()->{if(!isFinishing())showDevices(result);});
            }catch(Exception e){
                runOnUiThread(()->Toast.makeText(this,"请以社长登录，核对口令或设备备注",Toast.LENGTH_LONG).show());
            }
        }));
    }

    private void showDevices(JSONObject info){
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20),dp(18),dp(20),dp(12));
        ScrollView scroll=new ScrollView(this);
        scroll.addView(body);
        AlertDialog menu=new AlertDialog.Builder(this).setView(scroll).setNegativeButton("关闭",null).create();
        body.addView(label("可信设备",24));
        body.addView(label("两端使用同一初始库和交换口令。先配对，再返回无线同步。配对本身不传数据。",14));
        for(String ip:addresses()){
            body.addView(action("本机显示配对码  ·  "+ip,()->{
                java.security.SecureRandom rng=new java.security.SecureRandom();
                StringBuilder code=new StringBuilder();
                for(int i=0;i<12;i++)code.append(rng.nextInt(10));
                menu.dismiss();
                beginPair(ip,true,code.toString());
            }));
        }
        EditText ip=new EditText(this);
        ip.setHint("对方显示的局域网 IPv4");
        ip.setInputType(InputType.TYPE_CLASS_PHONE);
        body.addView(ip);
        EditText pin=new EditText(this);
        pin.setHint("对方显示的 12 位配对码");
        pin.setInputType(InputType.TYPE_CLASS_NUMBER);
        body.addView(pin);
        Button connect=action("确认配对",()->{
            String address=ip.getText().toString().trim();
            String code=pin.getText().toString().trim();
            if(!privateAddress(address)){ip.setError("请核对对方私网地址");return;}
            if(!code.matches("[0-9]{12}")){pin.setError("请输入 12 位配对码");return;}
            menu.dismiss();
            beginPair(address,false,code);
        });
        primary(connect);
        body.addView(connect);
        org.json.JSONArray devices=info.optJSONArray("peers");
        String local=info.optString("id");
        body.addView(label(devices.length()==0?"暂无可信设备":"本机编号  ·  "+local.substring(24),17));
        for(int i=0;i<devices.length();i++){
            JSONObject entry=devices.optJSONObject(i);
            String id=entry.optString("id"), alias=entry.optString("name");
            body.addView(action(alias+"  ·  "+id.substring(24)+"  ›",()->{
                EditText field=new EditText(this);
                field.setSingleLine(true);
                field.setText(alias);
                new AlertDialog.Builder(this).setTitle("配对于 "+entry.optString("date")).setView(field)
                    .setPositiveButton("保存备注",(d,w)->{menu.dismiss();trustCenter("rename",id,field.getText().toString());})
                    .setNegativeButton("取消",null).setNeutralButton("撤销", (d,w)->
                        new AlertDialog.Builder(this).setMessage("撤销后需重新配对。对方已收到的数据会保留。")
                            .setPositiveButton("确认撤销",(a,b)->{menu.dismiss();trustCenter("revoke",id,"");})
                            .setNegativeButton("返回",null).show()).show();
            }));
        }
        menu.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        menu.show();
    }

    private void beginWire(String address, boolean receive) {
        startLink(address,receive,"");
    }

    private void beginPair(String address, boolean receive, String code){
        startLink(address,receive,code);
    }

    private void startLink(String address, boolean receive, String code){
        if (syncing || failed) return;
        syncing = true;
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(!code.isEmpty()?"首次配对":receive ? "开启接收" : "正在双向同步")
                .setMessage("正在核对登录身份和本地记录…").setCancelable(false)
                .setNegativeButton(receive ? "停止等待" : "同步中",null);
        if(receive && code.isEmpty()){
            ImageView qr=new ImageView(this);
            qr.setImageBitmap(RoomPanel.qrImage("winnersync://"+address));
            qr.setAdjustViewBounds(true); qr.setMaxHeight(dp(190));
            builder.setView(qr);
        }
        progress=builder.create();
        progress.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        progress.show();
        Button cancel = progress.getButton(AlertDialog.BUTTON_NEGATIVE);
        cancel.setEnabled(false);
        cancel.setOnClickListener(v -> {
            cancel.setEnabled(false);
            new Thread(() -> engine.callAttr("cancel_receive")).start();
        });
        web.evaluateJavascript("localStorage.getItem('token') || ''", raw -> {
            String token;
            try { token = new org.json.JSONArray("["+raw+"]").getString(0); }
            catch (Exception e) { token = ""; }
            final String credential = token;
            worker.execute(() -> {
                try {
                    persist();
                    String response = engine.callAttr("wireless",address,receive,credential,new WireSink(address,code),code).toString();
                    JSONObject result = new JSONObject(response);
                    runOnUiThread(() -> finishWire(address,receive,result));
                } catch (Exception e) { runOnUiThread(() -> finishWire(address,receive,null)); }
            });
        });
    }

    public final class WireSink {
        private final String address;
        private final String code;
        WireSink(String ip){this(ip,"");}
        WireSink(String ip,String pin){address=ip;code=pin;}
        public void ready() {
            runOnUiThread(() -> {
                if (!isFinishing() && progress != null) {
                    progress.setMessage(!code.isEmpty()?"本机地址  "+address+"\n\n配对码  "+code+"\n\n仅向对方管理员展示，90 秒内有效。":"请用另一台管理手机扫码，或填写\n\n"+address+"\n\n点「立即双向同步」。90 秒内有效。");
                    progress.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                }
            });
        }
        public void store(String document) throws IOException {
            if (isFinishing() || failed) throw new IOException();
            if (!document.equals(lastSaved)) vault.saveWithBackup(document);
            lastSaved = document;
        }
    }

    private void finishWire(String address, boolean receive, JSONObject result) {
        syncing = false;
        if (isFinishing()) return;
        progress.dismiss();
        progress = null;
        if(result!=null && result.has("paired")){
            String id=result.optString("paired");
            new AlertDialog.Builder(this).setTitle("已配对 · "+id.substring(24))
                .setMessage("设备已加入本机信任列表。请重新开启接收，再发起同步。")
                .setPositiveButton("无线同步",(d,w)->wireMenu()).setNegativeButton("完成",null).show();
            return;
        }
        String title = "同步未确认";
        String detail = "请核对两端数据后重试";
        if (result != null && result.has("error")) detail = result.optString("error");
        else if (result != null) {
            int conflicts = result.optInt("conflicts");
            title = conflicts == 0 ? "同步完成" : "已跳过冲突记录";
            detail = "发送 "+result.optInt("sent")+"  ·  接收 "+result.optInt("received")+"  ·  冲突 "+conflicts;
            String scope = lastExportKey;
            SharedPreferences.Editor prefs = getPreferences(0).edit();
            if (!receive) prefs.putString(scope+"peer",address);
            prefs.putString(scope+"result",android.text.format.DateFormat.format("MM-dd HH:mm",System.currentTimeMillis())+"  "+detail).apply();
            org.json.JSONArray groups = result.optJSONArray("groups");
            if(groups!=null) for(int i=0;i<groups.length();i++) detail+="\n"+groups.optString(i);
            if(conflicts==0 && result.optInt("sent")+result.optInt("received")==0) title="两端已一致";
            if (conflicts > 0) {
                detail += "\n\n请核对以下记录（最多 8 条），勿直接用整库替换。论坛有冲突时整组帖子暂缓同步。";
                org.json.JSONArray items = result.optJSONArray("items");
                for (int i=0; items != null && i<items.length(); i++) detail+="\n"+items.optString(i);
            }
            if (result.optInt("received") > 0) web.evaluateJavascript("document.querySelector('.nav-item.active')?.click()",null);
        }
        AlertDialog.Builder summary=new AlertDialog.Builder(this).setTitle(title).setMessage(detail).setPositiveButton("完成",null);
        if(result!=null && result.has("review"))summary.setNeutralButton("逐条核对",(d,w)->review(result.optJSONArray("review"),0));
        if(result==null || result.has("error")) summary.setNegativeButton("返回同步设置",(d,w)->wireMenu());
        AlertDialog report=summary.create();
        report.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        report.show();
    }

    private void review(org.json.JSONArray entries,int i){
        if(i>=entries.length() || isFinishing())return;
        new AlertDialog.Builder(this).setTitle("冲突核对  "+(i+1)+" / "+entries.length())
            .setMessage("按整条记录选择。仅在本机保存，再次同步后才会传给对方。长字段可能截断。\n\n"+entries.optString(i))
            .setPositiveButton("用对方版本",(d,w)->confirmChoice(entries,i,true))
            .setNegativeButton("用本机版本",(d,w)->confirmChoice(entries,i,false))
            .setNeutralButton("暂缓",(d,w)->review(entries,i+1)).show();
    }

    private void confirmChoice(org.json.JSONArray entries,int i,boolean remote){
        AlertDialog check=new AlertDialog.Builder(this).setTitle("核对选择 · "+(i+1)+" / "+entries.length())
            .setMessage((remote?"将对方版本写入本机，替换本机记录。":"保留本机记录，放弃本次收到的对方版本。")+
                "完成后请再次同步。\\n\\n"+entries.optString(i))
            .setNegativeButton("返回比较",(d,w)->review(entries,i))
            .setPositiveButton(remote?"确认替换":"确认保留",(d,w)->choose(entries,i,remote))
            .setOnCancelListener(d->review(entries,i)).create();
        check.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);check.show();
    }

    private void choose(org.json.JSONArray entries,int i,boolean remote){
        web.evaluateJavascript("localStorage.getItem('token') || ''",raw->worker.execute(()->{
            try{
                String token=new org.json.JSONArray("["+raw+"]").getString(0);
                engine.callAttr("resolve_review",token,i,remote,new WireSink(""));
                runOnUiThread(()->{
                    if(web==null)return;
                    web.evaluateJavascript("document.querySelector('.nav-item.active')?.click()",null);
                    Toast.makeText(this,"已保存选择，请再次同步",Toast.LENGTH_SHORT).show();
                    review(entries,i+1);
                });
            }catch(Exception e){runOnUiThread(()->Toast.makeText(this,"未能保存，请重新登录并同步",Toast.LENGTH_LONG).show());}
        }));
    }

    private void primary(Button b) {
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xff12675e,0xff128577});
        bg.setCornerRadius(dp(14));
        b.setBackground(bg);
        b.setTextColor(Color.WHITE);
    }

    private void showClub() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        box.addView(bar);
        badge44=label("仅本机 · 连接与同步    ›",14);
        badge44.setGravity(Gravity.CENTER);badge44.setMinHeight(dp(44));
        badge44.setBackgroundColor(0xffdef3ec);badge44.setTextColor(0xff10594c);
        badge44.setOnClickListener(v->center44());box.addView(badge44);
        relayThread.scheduleWithFixedDelay(this::cycle44,8,35,TimeUnit.SECONDS);
        bar.setPadding(dp(4),dp(4),dp(4),dp(4));
        bar.setBackgroundColor(0xfff3f8f7);
        bar.addView(action("锁定",this::finish),new LinearLayout.LayoutParams(0,-2,0.8f));
        if(classic){
        bar.addView(action("协作室",this::roomOptions),new LinearLayout.LayoutParams(0,-2,1.1f));
        Button sync = action("无线同步",this::wireMenu);
        primary(sync);
        bar.addView(sync,new LinearLayout.LayoutParams(0,-2,1.4f));
        bar.addView(action("查赛事",() -> checkSources(false)),new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(action("导出", () -> {
            picking = true;
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                    .putExtra(Intent.EXTRA_TITLE, "Winner-"+System.currentTimeMillis()+".winnerphone"),72);
        }),new LinearLayout.LayoutParams(0,-2,0.8f));
        }else{
            bar.addView(action("查找功能",()->{
                if(prepared)web.evaluateJavascript("window.mobileDesk.select(-1)",null);
                else Toast.makeText(this,"登录后可查找管理功能",Toast.LENGTH_SHORT).show();
            }),new LinearLayout.LayoutParams(0,-2,1.35f));
            bar.addView(action("同步",this::center44),new LinearLayout.LayoutParams(0,-2,0.9f));
            bar.addView(action("更多",this::clubTools),new LinearLayout.LayoutParams(0,-2,0.9f));
        }
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setBlockNetworkLoads(true);
        settings.setSaveFormData(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) { return true; }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest req) {
                return asset(req.getUrl());
            }
        });
        web.addJavascriptInterface(new Bridge(), "WinnerLocal");
        box.addView(web,new LinearLayout.LayoutParams(-1,0,1));
        dock = new LinearLayout(this);
        dock.setVisibility(View.GONE);
        dock.setBackgroundColor(Color.WHITE);
        dock.setPadding(dp(4),dp(3),dp(4),dp(3));
        if(classic){
        String[] titles = {"总览","项目","比赛","待办","论坛"};
        for (int i=0;i<titles.length;i++) {
            final String route = routes[i];
            Button tab = action(titles[i], () -> web.evaluateJavascript("window.clubNavigate('"+route+"')",null));
            dock.addView(tab,new LinearLayout.LayoutParams(0,-2,1));
        }
        dock.addView(action("智能台",this::desk),new LinearLayout.LayoutParams(0,-2,1.2f));
        }else{
            for(int index=0;index<HomeIndex.TABS.length;index++){
                final int slot=index;
                Button button=action(HomeIndex.TABS[index],()->web.evaluateJavascript("window.mobileDesk.select("+slot+")",null));
                button.setMinHeight(dp(50));
                dock.addView(button,new LinearLayout.LayoutParams(0,-2,1));
            }
        }
        box.addView(dock);
        setContentView(box);
        web.loadUrl(ORIGIN + "/");
        if (autoCheck) checkSources(true);
    }

    private boolean classic,prepared;
    private String destination;
    private LinearLayout dock;
    private void clubTools(){
        String[] options={"小 Win · 智能台","协作室与资料速览","查赛事","导出加密整库","可信设备","云同步 · 加密版本"};
        new AlertDialog.Builder(this).setTitle("管理工具").setItems(options,(d,i)->{
            switch(i){
                case 0:desk();break;
                case 1:roomOptions();break;
                case 2:checkSources(false);break;
                case 3:
                    picking=true;
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                        .putExtra(Intent.EXTRA_TITLE,"Winner-"+System.currentTimeMillis()+".winnerphone"),72);break;
                case 4:trustCenter("list","","");break;
                case 5:cloud();break;
            }
        }).setNegativeButton("关闭",null).show();
    }
    private void prepareDesk(){
        prepared=true;
        String key=destination==null?"":destination;
        destination=null;
        String route=Arrays.asList("projects","competitions","todos","community","governance").contains(key)?key:"";
        String lookup=getIntent().getStringExtra("lookup");
        getIntent().removeExtra("lookup");
        web.evaluateJavascript("window.mobileDesk.init("+JSONObject.quote(route)+","+JSONObject.quote(lookup==null?"":lookup)+","+getIntent().getBooleanExtra("deskDark",false)+")",value->{
            if(isFinishing() || web==null)return;
            switch(key){
                case "wire":wireMenu();break;
                case "trust":trustCenter("list","","");break;
                case "smart":desk();break;
            }
        });
    }
    @Override public void onBackPressed(){
        if(web==null||classic||!prepared){super.onBackPressed();return;}
        web.evaluateJavascript("window.mobileDesk.back()",handled->{
            if(!"true".equals(handled)&&!isFinishing())finish();
        });
    }
    private final String[] routes = {"dashboard","projects","competitions","todos","community"};
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        if(sheet!=null)sheet.resize();
    }
    private RecordSheet sheet;
    private int sheetRequest;
    private void clearSheet(){
        sheetRequest++;
        if(sheet!=null){sheet.dismiss();sheet=null;}
    }
    private void readRecord(int delta){
        if(web==null||classic||!prepared||isFinishing()||isDestroyed())return;
        int request=++sheetRequest;
        web.evaluateJavascript("window.mobileDesk.read("+delta+")",raw->{
            if(request!=sheetRequest||web==null||isFinishing()||isDestroyed())return;
            try{
                JSONObject record=new JSONObject(raw);
                if(sheet==null){
                    sheet=new RecordSheet(this,getIntent().getBooleanExtra("deskDark",false),this::readRecord);
                    sheet.setOnDismissListener(dialog->{if(dialog==sheet){sheet=null;sheetRequest++;}});
                }
                sheet.render(record);
                if(!sheet.isShowing())sheet.show();
            }catch(Exception invalid){clearSheet();}
        });
    }

    private AlertDialog draftDialog;
    private void dismissDraft(){
        if(draftDialog!=null){draftDialog.dismiss();draftDialog=null;}
    }
    private String favoriteKey(String ref){
        try{
            byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest((lastExportKey+"|"+ref).getBytes(StandardCharsets.UTF_8));
            return "favorite."+android.util.Base64.encodeToString(digest,android.util.Base64.NO_WRAP);
        }catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private FocusPanel agendaPanel;
    private void closeAgenda(){
        if(agendaPanel!=null){agendaPanel.dismiss();agendaPanel=null;}
    }
    private final class Bridge {
        @JavascriptInterface public synchronized String resumeSession(){
            String value=receipt44;receipt44="";return value;
        }
        @JavascriptInterface public void sessionChanged(String token){
            if(token==null||token.length()>128||worker.isShutdown())return;
            active44="";
            worker.execute(()->{
                try{
                    local44().remove(lastExportKey);
                    String receipt=engine.callAttr("remember44",token).toString();
                    if(receipt.isEmpty()){status44("仅本机 · 连接与同步");return;}
                    active44=token;
                    if(rememberLogin)local44().save(lastExportKey,receipt);
                    relayThread.execute(ClubActivity.this::cycle44);
                }catch(Exception ignored){}
            });
        }
        @JavascriptInterface public void agendaReady(){
            runOnUiThread(()->{
                if(!prepared||classic||web==null||isFinishing()||isDestroyed())return;
                web.evaluateJavascript("window.mobileDesk.takeAgenda()",value->{
                    if(!prepared||web==null||isFinishing()||isDestroyed())return;
                    try{
                        JSONObject agenda=new JSONObject(value);
                        String user=agenda.getString("user");
                        if(user.isEmpty())return;
                        closeAgenda();
                        String scope=DraftStore.hash(lastExportKey+"|"+vault.focusNamespace()+"|"+user);
                        agendaPanel=new FocusPanel(ClubActivity.this,getIntent().getBooleanExtra("deskDark",false),
                            scope,agenda.getJSONArray("rows"));
                        agendaPanel.show();
                        if(!agenda.optString("warning").isEmpty())Toast.makeText(ClubActivity.this,agenda.optString("warning"),Toast.LENGTH_LONG).show();
                    }catch(Exception error){Toast.makeText(ClubActivity.this,"请重新打开日程",Toast.LENGTH_SHORT).show();}
                });
            });
        }
        @JavascriptInterface public boolean isMarked(String ref){
            return ref!=null&&getPreferences(0).getBoolean(favoriteKey(ref),false);
        }
        @JavascriptInterface public void markRecord(String ref,boolean enabled){
            if(ref==null||ref.length()>2048)return;
            String key=favoriteKey(ref);
            SharedPreferences.Editor prefs=getPreferences(0).edit();
            if(enabled)prefs.putBoolean(key,true);else prefs.remove(key);
            prefs.apply();
        }
        @JavascriptInterface public void cancelDraft(){runOnUiThread(ClubActivity.this::dismissDraft);}
        @JavascriptInterface public void writeDraft(String raw){
            runOnUiThread(()->{
                if(web==null||classic||!prepared||isFinishing()||isDestroyed())return;
                try{
                    JSONObject data=new JSONObject(raw);int id=data.getInt("id");
                    dismissDraft();
                    draftDialog=FlowDialog.build(ClubActivity.this,data,getIntent().getBooleanExtra("deskDark",false),values->{
                        if(web==null||!prepared)return;
                        web.evaluateJavascript("window.mobileDesk.applyDraft("+id+","+values+")",result->{
                            if(!"true".equals(result))Toast.makeText(ClubActivity.this,"原表单已变化，请重新核对",Toast.LENGTH_LONG).show();
                        });
                    });
                    draftDialog.show();
                }catch(Exception ex){Toast.makeText(ClubActivity.this,"请继续使用原表单",Toast.LENGTH_SHORT).show();}
            });
        }
        @JavascriptInterface public void previewRecord(){runOnUiThread(()->readRecord(0));}
        @JavascriptInterface public void closeRecord(){runOnUiThread(ClubActivity.this::clearSheet);}
        @JavascriptInterface public void navigation(String page) {
            runOnUiThread(() -> {
                if (web == null || dock == null) return;
                dock.setVisibility(page.isEmpty() ? View.GONE : View.VISIBLE);
                if(!classic){
                    if(page.isEmpty()){closeAgenda();dismissDraft();clearSheet();prepared=false;return;}
                    if(!prepared)prepareDesk();
                    int slot=page.startsWith("hub")?-1:3;
                    for(int i=0;i<4;i++){
                        String group=new String[]{"dashboard todos updates notifications analytics reports decisions","projects community competitions tasks members mentors v151","learning knowledge ai offline","governance points records audit backup"}[i];
                        if((" "+group+" ").contains(" "+page+" ")||page.equals("hub"+i))slot=i;
                    }
                    for(int i=0;i<4;i++){
                        Button b=(Button)dock.getChildAt(i);
                        b.setSelected(i==slot);
                        b.setTextColor(i==slot?0xff006b57:0xff52666d);
                        b.setTypeface(android.graphics.Typeface.DEFAULT,i==slot?1:0);
                    }
                    return;
                }
                for (int i=0;i<routes.length;i++) {
                    Button button = (Button)dock.getChildAt(i);
                    if (routes[i].equals(page)) primary(button);
                    else {
                        button.setBackgroundResource(android.R.drawable.list_selector_background);
                        button.setTextColor(0xff365d61);
                    }
                }
            });
        }
        @JavascriptInterface public void send(int id, String method, String path, String auth, String type, String payload) {
            worker.execute(() -> {
                String answer = "null";
                try {
                    if (failed) throw new IOException();
                    answer = engine.callAttr("request",method,path,auth,type,payload).toString();
                    if (method.equals("POST") || method.equals("GET")) {
                        persist();
                    }
                } catch (Exception e) { answer = "null"; }
                String script = "window.clubReply(" + id + "," + answer + ")";
                runOnUiThread(() -> { if (web != null) web.evaluateJavascript(script,null); });
            });
        }
    }

    private String lastSaved;
    private void persist() throws Exception {
        String next = engine.callAttr("export_data").toString();
        if (!next.equals(lastSaved)) {
            try { vault.save(next); lastSaved = next; }
            catch (Exception e) {
                failed = true;
                runOnUiThread(() -> new AlertDialog.Builder(this).setMessage("加密保存失败，已暂停操作。请检查可用空间后重新打开并核对记录。")
                        .setPositiveButton("锁定",(d,w) -> finish()).setCancelable(false).show());
                throw e;
            }
        }
    }

    private void checkSources(boolean automatic) {
        if (checking) {
            Toast.makeText(this,"核对中，请稍后再查看",Toast.LENGTH_SHORT).show();
            return;
        }
        checking = true;
        if (!automatic)
        Toast.makeText(this,"正在检查赛事官网，单次最多 3 项",Toast.LENGTH_SHORT).show();
        worker.execute(() -> {
            try {
                String pending = engine.callAttr("pending_sources").toString();
                new Thread(() -> {
                    try {
                        String fetched = engine.callAttr("fetch_sources",pending).toString();
                        worker.execute(() -> showSources(fetched,automatic));
                    } catch (Exception error) { sourceError(automatic); }
                }).start();
            } catch (Exception error) { sourceError(automatic); }
        });
    }

    private void sourceError(boolean automatic) {
        runOnUiThread(() -> {
            checking = false;
            if (!automatic && !isFinishing()) Toast.makeText(this,"官网暂不可用，请检查网络和来源",Toast.LENGTH_LONG).show();
        });
    }

    private void showSources(String fetched, boolean automatic) {
            try {
                JSONObject data = new JSONObject(engine.callAttr("merge_sources",fetched).toString());
                runOnUiThread(() -> checking = false);
                persist();
                if (automatic) return;
                StringBuilder message = new StringBuilder("本次成功核对 " + data.getInt("checked") + " 项，24 小时内复用结果。请核对原文后更新正式截止日。");
                org.json.JSONArray rows = data.getJSONArray("items");
                for (int i=0; i<rows.length(); i++) {
                    JSONObject row = rows.getJSONObject(i);
                    message.append("\n\n").append(row.optBoolean("changed") ? "有变化 · " : "").append(row.optString("title"))
                           .append("\n").append(row.optString("summary")).append("\n").append(row.getString("url"));
                }
                runOnUiThread(() -> new AlertDialog.Builder(this).setTitle("赛事官网摘要")
                        .setMessage(message).setPositiveButton("知道了",null).show());
            } catch (Exception e) { sourceError(automatic); }
    }

    @Override protected void onActivityResult(int code,int result,Intent intent) {
        super.onActivityResult(code,result,intent);
        if(code==147||code==148){
            picking=false;
            if(result==RESULT_OK&&intent!=null&&shelf!=null)shelf.result(intent.getData(),code);
            return;
        }
        picking = false;
        if (code!=91 && (result != RESULT_OK || intent == null || intent.getData() == null)) return;
        if (code==91 && result==RESULT_OK && intent!=null){
            String qr=intent.getStringExtra("qr");
            String ip=qr!=null && qr.startsWith("winnersync://") ? qr.substring(13) : "";
            if(privateAddress(ip))new AlertDialog.Builder(this).setMessage("与 "+ip+" 双向同步管理库？")
                .setPositiveButton("同步",(d,w)->beginWire(ip,false)).setNegativeButton("取消",null).show();
            else Toast.makeText(this,"无效的同步地址",Toast.LENGTH_LONG).show();
            return;
        }
        if (code == 71) {
            incoming = intent.getData();
            status.setText("已选择加密包，请输入导出时设置的口令。");
        } else if (code == 73) {
            try (OutputStream out = getContentResolver().openOutputStream(intent.getData(),"wt")) {
                vault.exportBackup(out);
                Toast.makeText(this,"已导出同步前的加密副本",Toast.LENGTH_LONG).show();
            } catch (Exception e) { Toast.makeText(this,"导出失败",Toast.LENGTH_LONG).show(); }
        } else if (code == 72) {
            try (OutputStream out = getContentResolver().openOutputStream(intent.getData(),"wt")) {
                vault.export(out);
                getPreferences(0).edit().putLong(lastExportKey,System.currentTimeMillis()).apply();
                Toast.makeText(this,"加密包已导出",Toast.LENGTH_LONG).show();
            } catch (Exception e) { Toast.makeText(this,"导出失败，请重试",Toast.LENGTH_LONG).show(); }
        }
    }

    @Override protected void onStop() {
        if(!picking&&!roomPicking)alive44=false;
        if(authentication!=null){android.os.CancellationSignal s=authentication;authentication=null;s.cancel();}
        super.onStop();
        if (!picking && !roomPicking && !isChangingConfigurations()) finish();
    }

    @Override protected void onDestroy() {
        alive44=false;active44="";relayThread.shutdownNow();
        closeAgenda();dismissDraft();clearSheet();
        if (progress != null) progress.dismiss();
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
        worker.shutdown();
        new Thread(() -> {
            try { worker.awaitTermination(6, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            android.os.Process.killProcess(android.os.Process.myPid());
        }).start();
    }
}
