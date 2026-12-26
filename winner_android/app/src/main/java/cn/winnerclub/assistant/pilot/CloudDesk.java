package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Account workspace. Old local vault stays in its own process and is never imported. */
public final class CloudDesk extends LocalActivity {
    private static final int GREEN=0xff096554, INK=0xff173438, MUTED=0xff496567;
    private LinearLayout body;
    private TextView message;
    private JSONObject state;
    private WebView browser;
    private boolean atHome,unlocked,picking,busy;
    private String exportKey;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private int dp(int i){return Math.round(i*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){
        LinearLayout v=new LinearLayout(this);v.setOrientation(1);return v;
    }
    private GradientDrawable shape(int color,int r){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(r));return bg;
    }
    private TextView text(String value,int sp,int color){
        TextView v=new TextView(this);v.setText(value);v.setTextSize(sp);v.setTextColor(color);
        v.setLineSpacing(dp(2),1.04f);v.setPadding(dp(4),dp(6),dp(4),dp(6));return v;
    }
    private Button btn(String title,boolean main,Runnable action){
        Button v=new Button(this);v.setText(title);v.setTextSize(15);v.setAllCaps(false);v.setMinHeight(dp(49));
        v.setPadding(dp(12),dp(9),dp(12),dp(9));v.setTextColor(main?Color.WHITE:GREEN);
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x3325a185),
            shape(main?GREEN:0xffffffff,16),null));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(3),dp(4),dp(3),dp(4));v.setLayoutParams(lp);
        v.setOnClickListener(x->{if(!busy)action.run();});return v;
    }
    private EditText field(String label){
        EditText v=new EditText(this);v.setHint(label);v.setHintTextColor(MUTED);v.setTextColor(INK);v.setTextSize(16);
        v.setMinHeight(dp(52));v.setPadding(dp(16),dp(10),dp(16),dp(10));v.setBackground(shape(Color.WHITE,15));v.setSingleLine();
        v.setSaveEnabled(false);v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(3),dp(5),dp(3),dp(5));v.setLayoutParams(lp);return v;
    }
    private void pair(Button a,Button b){
        LinearLayout line=new LinearLayout(this);
        for(Button v:new Button[]{a,b}){
            LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)v.getLayoutParams();lp.width=0;lp.weight=1;line.addView(v,lp);
        }body.addView(line);
    }
    private void page(String title,String hint){
        atHome=false;
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);
        scroll.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xffd7f1e8,0xfff4f7f6,0xffeaf0f8}));
        body=column();body.setPadding(dp(16),dp(18),dp(16),dp(32));scroll.addView(body);setContentView(scroll);
        TextView top=text("WINNER    /    云工作区",12,GREEN);top.setLetterSpacing(.10f);body.addView(top);
        TextView heading=text(title,27,INK);heading.setTypeface(Typeface.DEFAULT_BOLD);body.addView(heading);
        message=text(hint,14,MUTED);body.addView(message);
        if(android.animation.ValueAnimator.areAnimatorsEnabled()){
            body.setAlpha(.55f);body.setTranslationY(dp(6));body.animate().alpha(1).translationY(0).setDuration(200).start();
        }
    }
    @Override public void onCreate(Bundle bundle){
        super.onCreate(bundle);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        page("连接团队","正在读取本机状态…");
        CloudJob.queue.execute(()->{
            boolean has;
            try{has=CloudJob.load(this)!=null;}catch(Exception e){has=false;}
            final boolean existing=has;
            runOnUiThread(()->{if(isFinishing()||isDestroyed())return;
                if(!existing){unlocked=true;login("");return;}
                KeyguardManager m=getSystemService(KeyguardManager.class);
                Intent check=m.createConfirmDeviceCredentialIntent("查看云工作区","验证本机身份以打开离线资料");
                if(check==null){page("需要系统锁屏","请先设置系统锁屏，再打开本机资料。");return;}
                picking=true;startActivityForResult(check,451);
            });
        });
    }
    private void login(String note){
        state=null;page("欢迎回来",note.isEmpty()?"使用管理站账号登录。首次连接后自动准备可离线查阅的资料。":note);
        EditText site=field("https://你的站点域名"),name=field("账号"),secret=field("密码");
        site.setText(CloudJob.DEFAULT);if(CloudJob.DEFAULT.isEmpty())body.addView(site);else body.addView(text(CloudJob.DEFAULT,14,GREEN));
        secret.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        body.addView(name);body.addView(secret);
        CheckBox auto=new CheckBox(this);auto.setText("允许系统在后台更新离线资料");auto.setTextColor(INK);auto.setMinHeight(dp(48));body.addView(auto);
        body.addView(btn("登录并进入",true,()->{
            if(!getSystemService(KeyguardManager.class).isDeviceSecure()){message.setText("请先启用手机系统锁屏，保护离线资料。");return;}
            final String url=site.getText().toString().trim(),u=name.getText().toString().trim(),pw=secret.getText().toString();
            boolean bg=auto.isChecked();
            if(u.isEmpty()||pw.isEmpty()){message.setText("请填写账号和密码");return;}
            try{CloudJob.origin(url);}catch(Exception e){message.setText("请填写 HTTPS 根域名，不含路径");return;}
            new AlertDialog.Builder(this).setTitle("确认登录站点").setMessage(url+"\n请确认是自己的管理站。登录后可在本机查看授权资料，最长 24 小时。")
              .setNegativeButton("返回",null).setPositiveButton("登录",(d,w)->{secret.setText("");work("正在准备离线库…",s->CloudJob.login(this,url,u,pw,bg));}).show();
        }));
        body.addView(btn("打开本机管理室",false,()->startActivity(new Intent(this,ClubActivity.class))));
        body.addView(text("以前的手机独立库和电脑同步库不会被替换。共用设备请勿保存团队资料。",13,MUTED));
    }
    interface Operation{void apply(JSONObject s)throws Exception;}
    private void work(String status,Operation op){
        if(busy)return;busy=true;message.setText(status);
        CloudJob.queue.execute(()->{
            String info="";
            JSONObject s=null;
            try{
                s=CloudJob.load(this);
                if(state!=null&&(s==null||!s.getString("token").equals(state.optString("token"))))throw new CloudJob.Expired();
                op.apply(s);
            }catch(CloudJob.Expired e){
                try{if(s!=null)CloudJob.forget(this,s);}catch(Exception ignored){}
                info="登录失效或账号密码不正确，请重新登录。";}
            catch(SecurityException e){info="请先在原管理站完成密码更新。";}
            catch(Exception e){info="未能完成请求，请核对网络、站点和权限。已保存的数据可继续查阅。";}
            try{s=CloudJob.load(this);}catch(Exception e){s=null;}
            final JSONObject current=s;final String note=info;
            runOnUiThread(()->{
                busy=false;if(!unlocked||isFinishing()||isDestroyed())return;
                if(current==null)login(note);else{state=current;home(note);}
            });
        });
    }
    private void home(String note){
        timer.removeCallbacksAndMessages(null);
        long remaining=state.optLong("issued")+86400000L-System.currentTimeMillis();
        if(remaining<=0){finish();return;}timer.postDelayed(this::finish,remaining);
        JSONObject who=state.optJSONObject("user"),rows=state.optJSONObject("rows");
        long at=state.optLong("at");
        String when=at==0?"等待首次同步":android.text.format.DateFormat.format("MM-dd HH:mm",at)+" 更新 · "+state.optInt("changes")+" 项变化";
        page(who.optString("name",who.optString("username"))+" 的工作区",note.isEmpty()?who.optString("role")+"  /  "+when:note);
        atHome=true;
        if(state.optInt("partial")>0)body.addView(text("部分模块暂不可用，请稍后刷新",14,MUTED));
        body.addView(btn("进入完整管理站  ›",true,this::online));
        if(state.optInt("missed")>0)body.addView(text("有 "+state.optInt("missed")+" 份附件未缓存，查看同步设置",14,MUTED));
        pair(btn("刷新资料",false,()->work("正在核对版本…",s->CloudJob.refresh(this,s))),btn("同步设置",false,this::settings));
        body.addView(btn("随手记 · 起草待办",false,this::draft));
        EditText search=field("查找项目、比赛、成员…");body.addView(search);
        LinearLayout list=column();body.addView(list);
        Runnable draw=()->{
            list.removeAllViews();String query=search.getText().toString().trim().toLowerCase(Locale.ROOT);
            int count=0;
            int columns=getResources().getConfiguration().screenWidthDp>=650?3:
                getResources().getConfiguration().fontScale>1.3f?1:2;
            GridLayout board=new GridLayout(this);board.setColumnCount(columns);list.addView(board);
            for(int i=0;i<CloudJob.paths.length;i++){
                final String path=CloudJob.paths[i],title=CloudJob.titles[i];
                JSONArray values=rows.optJSONArray(path);if(values==null)continue;
                JSONArray hits=new JSONArray();
                for(int k=0;k<values.length();k++){
                    JSONObject item=values.optJSONObject(k);
                    if(item!=null&&(query.isEmpty()||item.toString().toLowerCase(Locale.ROOT).contains(query)))hits.put(item);
                }
                if(hits.length()==0&&!query.isEmpty())continue;
                if(query.isEmpty()&&hits.length()==0&&!path.equals("attachments")&&!path.equals("tasks"))continue;
                Button b=btn(title+"   ›\n"+hits.length()+" 条",false,()->list(title,path,hits,0));
                b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);b.setMinHeight(dp(78));
                b.setContentDescription(title+"，"+hits.length()+" 条，轻触查看");
                GridLayout.LayoutParams lp=new GridLayout.LayoutParams(GridLayout.spec(count/columns),GridLayout.spec(count%columns,1f));
                lp.width=0;lp.setMargins(dp(4),dp(4),dp(4),dp(4));lp.setGravity(Gravity.FILL);
                board.addView(b,lp);count++;
            }
            if(count==0)list.addView(text(at==0?"首次同步需要联网，点击刷新资料":"没有匹配的记录",15,MUTED));
        };
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int st,int n,int a){}
            public void onTextChanged(CharSequence s,int st,int b,int n){}
            public void afterTextChanged(Editable e){draw.run();}
        });draw.run();
        body.addView(btn("退出并移除本机云资料",false,this::logout));
    }
    private String title(JSONObject obj){
        for(String key:new String[]{"title","name","official_name","subject","product_name","reason","id"})
            if(!obj.optString(key).isEmpty())return obj.optString(key);
        return "查看记录";
    }
    private void list(String name,String path,JSONArray rows,int start){
        page(name,rows.length()+" 条 · 本机副本");
        body.addView(btn("‹ 返回工作区",false,()->home("")));
        if(path.equals("attachments"))body.addView(btn("选择附件上传",true,()->pick(452,new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE))));
        for(int i=start;i<Math.min(rows.length(),start+30);i++){
            JSONObject item=rows.optJSONObject(i);
            body.addView(btn(title(item),false,()->detail(path,item)));
        }
        if(start>0)body.addView(btn("上一页",false,()->list(name,path,rows,start-30)));
        if(start+30<rows.length())body.addView(btn("下一页",false,()->list(name,path,rows,start+30)));
    }
    private void detail(String path,JSONObject item){
        StringBuilder output=new StringBuilder();
        String[][] fields={{"name","名称"},{"title","标题"},{"official_name","赛事"},{"status","状态"},{"description","描述"},{"content","内容"},{"summary","摘要"},{"body","正文"},{"leader","负责人"},{"owner","归属"},{"department","部门"},{"role","角色"},{"deadline","截止"},{"official_deadline","截止"},{"deliverable","交付物"},{"acceptance_criteria","验收标准"},{"points","积分"},{"reason","说明"},{"created_at","创建时间"},{"id","编号"}};
        Set<String> shown=new HashSet<>();
        for(String[] f:fields){shown.add(f[0]);if(!item.optString(f[0]).isEmpty())output.append(f[1]+"  "+item.optString(f[0])+"\n\n");}
        for(Iterator<String> it=item.keys();it.hasNext()&&output.length()<12000;){
            String k=it.next();if(!shown.contains(k)&&!item.optString(k).isEmpty())output.append(k+"  "+item.optString(k)+"\n");
        }
        AlertDialog.Builder dlg=new AlertDialog.Builder(this).setTitle(title(item)).setMessage(output.toString()).setNegativeButton("返回",null);
        if(path.equals("attachments"))try{
            String key=CloudJob.fileKey(item);
            if(state.optJSONObject("saved").has(key))dlg.setPositiveButton("另存离线文件",(d,w)->{
                exportKey=key;pick(453,new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,item.optString("name","download")));
            });else dlg.setPositiveButton("离线设置",(d,w)->settings());
        }catch(Exception ignored){}
        dlg.show();
    }
    private void settings(){
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),0);
        CheckBox bg=new CheckBox(this),pin=new CheckBox(this);
        bg.setText("后台更新 · 由系统安排");bg.setChecked(state.optBoolean("auto"));
        pin.setText("离线保存新增和变化的附件");pin.setChecked(state.optBoolean("pin"));
        box.addView(bg);box.addView(pin);
        box.addView(text("已保存 "+state.optJSONObject("saved").length()+" 份 · 未完成 "+state.optInt("missed")+" 份。后台更新可能使用流量，单文件最多 12 MiB，总计 48 MiB。关闭附件同步不会删除现有副本。",14,MUTED));
        new AlertDialog.Builder(this).setTitle("同步与离线").setView(box).setNegativeButton("取消",null)
          .setPositiveButton("保存并刷新",(d,w)->{
              boolean auto=bg.isChecked(),keep=pin.isChecked();
              work("应用设置…",s->{
                  s.put("auto",auto).put("pin",keep);CloudJob.store(this).save("account",s.toString());
                  CloudJob.schedule(this,auto);CloudJob.refresh(this,s);
              });
          }).show();
    }
    private void logout(){
        new AlertDialog.Builder(this).setMessage("清除当前账号的离线副本与附件？独立管理库和账号待办草稿会保留。")
          .setNegativeButton("取消",null).setPositiveButton("确认退出",(d,w)->work("正在退出…",s->{
              CloudJob.forget(this,s);
              try{CloudJob.post(s.getString("site"),"/api/auth/logout",s.getString("token"),new JSONObject());}catch(Exception ignored){}
          })).show();
    }
    private String draftId(JSONObject s)throws Exception{
        return DraftStore.hash(s.getString("site")+"|"+s.getJSONObject("user").getString("username"));
    }
    private void draft(){
        String[] keys={"name","leader","collaborators","deadline","deliverable","acceptance_criteria","dependencies","risks"};
        String[] labels={"任务名称","负责人","协作人，逗号分隔","截止日期 YYYY-MM-DD","交付物","验收标准","依赖","风险"};
        EditText[] inputs=new EditText[keys.length];DraftStore notes=new DraftStore(this,"task45");
        try{
            String id=draftId(state),raw=notes.load(id);
            JSONObject saved=new JSONObject(raw.isEmpty()?"{}":raw);
            page("待办草稿","每个账号保留一份草稿。保存后可离线修改，提交前请检查原站是否已有相同任务。");
            for(int i=0;i<keys.length;i++){
                inputs[i]=field(labels[i]);inputs[i].setText(saved.optString(keys[i]));body.addView(inputs[i]);
            }
            Runnable save=()->{
                try{
                    for(int i=0;i<keys.length;i++)saved.put(keys[i],inputs[i].getText().toString().trim());
                    notes.save(id,saved.toString());message.setText("已保存到此设备");
                }catch(Exception e){message.setText("保存失败，请保留当前内容");}
            };
            body.addView(btn("离线保存",false,save));
            body.addView(btn("提交到管理站",true,()->{
                save.run();
                for(String k:keys)if(saved.optString(k).isEmpty()){message.setText("请填写全部字段再提交");return;}
                new AlertDialog.Builder(this).setMessage("创建正式任务？若网络中断，请先查验结果再决定是否重试。")
                 .setNegativeButton("返回",null).setPositiveButton("创建",(d,w)->work("提交中…",s->{
                     JSONObject r=CloudJob.post(s.getString("site"),"/api/task/create",s.getString("token"),saved);
                     if(!r.optBoolean("success"))throw new IOException();
                     notes.remove(id);CloudJob.refresh(this,s);
                 })).show();
            }));
            body.addView(btn("删除本机草稿",false,()->new AlertDialog.Builder(this).setMessage("删除此账号待办草稿？")
              .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->work("删除中…",s->notes.remove(id))).show()));
        }catch(Exception e){message.setText("尚无法读取草稿");}
    }
    private void pick(int code,Intent intent){
        picking=true;
        try{startActivityForResult(intent,code);}catch(Exception e){picking=false;message.setText("此设备没有可用的文件选择器");}
    }
    @Override public void onActivityResult(int code,int result,Intent intent){
        super.onActivityResult(code,result,intent);picking=false;
        if(code==451){
            if(result!=RESULT_OK){finish();return;}
            unlocked=true;work("正在打开…",s->{if(s!=null){CloudJob.schedule(this,s.optBoolean("auto"));}});return;
        }
        if(result!=RESULT_OK||intent==null||intent.getData()==null)return;
        Uri uri=intent.getData();
        if(code==453)work("校验并另存…",s->{
            byte[] data=CloudJob.read(this,s,exportKey);
            try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){out.write(data);}
        });
        if(code==452)new AlertDialog.Builder(this).setMessage("将选中的文件上传到原管理站？最大 12 MiB，仅上传你有权分享的资料。")
          .setNegativeButton("取消",null).setPositiveButton("上传",(d,w)->work("检查文件…",s->upload(s,uri))).show();
    }
    private void upload(JSONObject s,Uri uri)throws Exception{
        String name="file.bin";
        try(android.database.Cursor cursor=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst())name=cursor.getString(0);
        }
        if(name==null||name.length()>200||name.contains("\n")||name.contains("\r")||name.contains("\"")||name.contains("/")||name.contains("\\"))throw new IOException();
        byte[] data;
        try(InputStream input=getContentResolver().openInputStream(uri)){data=PublicLibrary.read(input,12*1024*1024);}
        String hash=PublicLibrary.digest(data);
        CloudJob.refresh(this,s);
        JSONArray assets=s.getJSONObject("rows").getJSONArray("attachments");
        String previous=s.optString("upload-"+hash);
        for(int i=0;i<assets.length();i++)if(!previous.isEmpty()&&previous.equals(assets.getJSONObject(i).optString("id")))return;
        String boundary="upload"+UUID.randomUUID();
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename*=UTF-8''"+Uri.encode(name)+"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(data);out.write(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8));
        JSONObject r=new JSONObject(new String(CloudJob.request(s.getString("site"),"/api/attachment/upload",s.getString("token"),out.toByteArray(),
              "multipart/form-data; boundary="+boundary,262144),StandardCharsets.UTF_8));
        if(!r.optBoolean("success"))throw new IOException();
        s.put("upload-"+hash,r.getJSONObject("asset").getString("id"));
        CloudJob.store(this).save("account",s.toString());CloudJob.refresh(this,s);
    }
    private void online(){
        busy=true;message.setText("打开授权管理站…");
        CloudJob.queue.execute(()->{
            try{
                JSONObject s=CloudJob.load(this);
                if(s==null||!s.getString("token").equals(state.getString("token")))throw new IOException();
                String origin=s.getString("site");
                JSONObject me=CloudJob.postOrGetMe(s);
                if(!me.getString("username").equals(s.getJSONObject("user").getString("username")))throw new IOException();
                String html=new String(CloudJob.request(origin,"/","",null,null,CloudJob.MAX),StandardCharsets.UTF_8);
                int head=html.indexOf("<head>");
                if(head<0)throw new IOException();
                String seed=android.util.Base64.encodeToString(me.toString().getBytes(StandardCharsets.UTF_8),2);
                String js="<script>(()=>{const m=new Map([['token','"+s.getString("token")+"'],['user',new TextDecoder().decode(Uint8Array.from(atob('"+seed+"'),x=>x.charCodeAt(0)))]]);Object.defineProperty(window,'localStorage',{value:{getItem:k=>m.get(k)??null,setItem:(k,v)=>m.set(k,String(v)),removeItem:k=>m.delete(k),clear:()=>m.clear()}})})()</script>";
                String page=html.substring(0,head+6)+js+html.substring(head+6);
                runOnUiThread(()->{busy=false;if(unlocked&&!isFinishing())openWeb(origin,page);});
            }catch(Exception e){
                runOnUiThread(()->{busy=false;if(unlocked&&!isFinishing())work("核对登录状态…",s->CloudJob.refresh(this,s));});
            }
        });
    }
    private void openWeb(String site,String html){
        LinearLayout box=column();box.addView(btn("‹ 返回云工作区",false,this::closeWeb));
        WebView v=new WebView(this);browser=v;
        WebSettings cfg=v.getSettings();cfg.setAllowFileAccess(false);cfg.setAllowContentAccess(false);
        cfg.setJavaScriptEnabled(true);cfg.setDomStorageEnabled(false);cfg.setCacheMode(WebSettings.LOAD_NO_CACHE);
        cfg.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        v.setWebChromeClient(new WebChromeClient());
        v.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){return true;}
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
                Uri u=req.getUrl();
                if(!u.toString().startsWith(site+"/"))return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                if("/api/auth/logout".equals(u.getPath()))view.post(()->{
                    if(browser!=v)return;disposeWeb();work("退出中…",s->{
                        CloudJob.forget(CloudDesk.this,s);
                        try{CloudJob.post(site,"/api/auth/logout",s.getString("token"),new JSONObject());}catch(Exception ignored){}
                    });
                });
                return null;
            }
        });
        box.addView(v,new LinearLayout.LayoutParams(-1,0,1));setContentView(box);
        v.loadDataWithBaseURL(site+"/",html,"text/html","UTF-8",null);
    }
    private void disposeWeb(){if(browser!=null){WebView v=browser;browser=null;v.stopLoading();((ViewGroup)v.getParent()).removeView(v);v.destroy();}}
    private void closeWeb(){disposeWeb();home("");work("正在更新…",s->CloudJob.refresh(this,s));}
    @Override public void onBackPressed(){
        if(browser!=null){closeWeb();return;}
        if(state!=null&&body!=null&&!atHome){home("");return;}
        finish();
    }
    @Override protected void onStop(){super.onStop();if(!picking){unlocked=false;finish();}}
    @Override protected void onDestroy(){unlocked=false;timer.removeCallbacksAndMessages(null);disposeWeb();super.onDestroy();}
}
