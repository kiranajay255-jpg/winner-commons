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
        if(recovery!=null){recovery.save();recovery=null;}
        if(draft50!=null){draft50.run();draft50=null;}
        back50=null;epoch46++;stream46=false;atHome=false;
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
                if(state!=null&&(s==null||!s.getString("token").equals(state.optString("token")))){runOnUiThread(this::finish);return;}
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
    private Resume48 recovery;
    private void track48(int i,JSONObject row,JSONObject prior,String title,String[] keys,EditText[] values){
        try{
            JSONObject info=new JSONObject().put("id",Queue46.id()).put("index",i).put("label",title);
            if(prior!=null){
                info.put("id",prior.optString("id"));
                if(prior.has("resumeId"))info.put("resumeId",prior.getString("resumeId"));
            }
            if(row!=null){
                JSONObject base=new JSONObject().put("id",row.getString("id"));
                for(String k:keys){
                    String latest=value46(row,k);
                    JSONObject old=prior==null?null:prior.optJSONObject(prior.has("resumeId")?"original":"base");
                    base.put(k,old!=null&&old.has(k)&&Sync51.conflict(value46(old,k),value46(prior.optJSONObject("fields"),k),latest)
                        ?value46(old,k):latest);
                }
                info.put("original",base);
            }
            TextView status=text("",13,GREEN);
            body.addView(status);
            recovery=new Resume48(this,state,info,keys,values,status);
        }catch(Exception err){message.setText("请先手动保存草稿");}
    }
    private void continue48(){
        int epoch=epoch46;
        JSONObject account=state;
        Button resume=btn("继续上次编辑",false,()->{});
        resume.setVisibility(View.GONE);body.addView(resume);
        Resume48.io.execute(()->{
            try{
                Resume48.Shelf shelf=new Resume48.Shelf(this,account);
                JSONObject data=shelf.read();
                List<String> ids=CloudJob.keys(data);
                ids.sort((x,y)->Long.compare(data.optJSONObject(y).optLong("time"),data.optJSONObject(x).optLong("time")));
                if(ids.isEmpty())return;
                String[] labels=new String[ids.size()];
                for(int n=0;n<ids.size();n++){
                    JSONObject item=data.getJSONObject(ids.get(n));
                    int i=item.optInt("index",-1);
                    String name=item.optJSONObject("fields").optString(i<0?"text":Queue46.forms[i].split(" ")[0]);
                    labels[n]=android.text.format.DateFormat.format("MM-dd HH:mm",item.optLong("time"))+"   "+item.optString("label")+" · "+name.substring(0,Math.min(24,name.length()));
                }
                runOnUiThread(()->{
                    if(epoch!=epoch46||!unlocked)return;
                    resume.setText("继续编辑   ·   "+ids.size()+" 份自动保存   ›");resume.setVisibility(View.VISIBLE);
                    resume.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("本机自动保存")
                        .setItems(labels,(box,n)->{
                            String id=ids.get(n);JSONObject saved=data.optJSONObject(id);
                            new AlertDialog.Builder(this).setTitle(labels[n]).setMessage("将恢复当时的输入。确认提交后仍会核对云端版本。")
                            .setNegativeButton("返回",null).setNeutralButton("丢弃这份",(d,w)->Resume48.io.execute(()->{
                                try{shelf.drop(id);runOnUiThread(()->{if(unlocked&&epoch==epoch46)home("");});}
                                catch(Exception err){runOnUiThread(()->message.setText("清理失败"));}}))
                            .setPositiveButton("继续编辑",(d,w)->{
                                int i=saved.optInt("index",-1);
                                if(i<0)plan47(saved.optString("label"),saved.optJSONObject("fields").optString("text"),saved);
                                else if(!account.optJSONObject("rows").has(CloudJob.paths[i]))message.setText("模块暂不可用，请核对权限或刷新");
                                else {
                                    JSONObject base=saved.optJSONObject("original"),record=null;
                                    JSONArray list=account.optJSONObject("rows").optJSONArray(CloudJob.paths[i]);
                                    if(base!=null&&list!=null)for(int p=0;p<list.length();p++){
                                        JSONObject candidate=list.optJSONObject(p);
                                        if(candidate!=null&&base.optString("id").equals(candidate.optString("id"))){record=candidate;break;}
                                    }
                                    if(base!=null&&record==null){message.setText("本机副本中找不到原记录，请刷新后核对。草稿已保留。");return;}
                                    editor46(i,record,saved);
                                }
                            }).show();
                        }).show());
                });
            }catch(Exception ignored){}
        });
    }
    @Override protected void onPause(){if(draft50!=null)draft50.run();if(recovery!=null)recovery.save();super.onPause();}
    private void more48(){
        String[] titles={"立即刷新","同步和附件","在浏览器管理推送","打开完整管理站","退出并清除云副本"};
        new AlertDialog.Builder(this).setTitle("工作区选项").setItems(titles,(d,n)->{
            if(n==0)work("核对版本…",s->CloudJob.refresh(this,s));
            if(n==1)settings();
            if(n==2)try{
                startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(CloudJob.origin(state.getString("site"))+"/#connect48")));
            }catch(Exception noBrowser){message.setText("请在浏览器打开管理站，进入设备互联");}
            if(n==3)online();
            if(n==4)logout();
        }).show();
    }
    private void toggleLive(){
        Intent service=new Intent(this,Live47.class);
        if(Live47.active){
            stopService(service);
            timer.postDelayed(()->{if(unlocked&&atHome)home("已停止实时互联");},400);return;
        }
        if(!Live47.permitted(this)){
            if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0){
                picking=true;requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},470);return;
            }
            message.setText("请先在系统设置里允许 Winner 通知");return;
        }
        if(!Live47.channelAllowed(this,"live47")||!Live47.channelAllowed(this,"updates47")){
            message.setText("请在系统通知设置中检查「实时协同状态」与「设备消息与资料更新」。后台同步仍可单独使用。");return;
        }
        new AlertDialog.Builder(this).setTitle("开启一小时实时互联？")
          .setMessage("在其他应用中也能收到本账号的消息提醒。会使用流量与电量，可从通知栏提前停止。")
          .setNegativeButton("取消",null).setPositiveButton("开启",(d,w)->{
              try{
                  startForegroundService(service);
                  timer.postDelayed(()->{if(unlocked&&atHome)home(Live47.active?"实时互联已开启":"请检查通知和后台运行权限");},600);
              }catch(RuntimeException err){message.setText("系统限制后台运行，请稍后尝试");}
          }).show();
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] result){
        super.onRequestPermissionsResult(code,names,result);
        if(code==470){
            picking=false;
            if(!unlocked||!atHome)return;
            if(Live47.permitted(this))toggleLive();
            else message.setText("通知未开启，仍可手动刷新");
        }
    }
    private void follow47(EditText search,int epoch,long seen,boolean running){
        timer.postDelayed(()->{
            if(!unlocked||epoch!=epoch46||!atHome)return;
            if(!busy&&(seen!=Live47.revision||running!=Live47.active)){
                if(search.hasFocus()||search.length()>0)message.setText("已有更新 · 查找结束后点刷新");
                else{
                    CloudJob.queue.execute(()->{
                        try{
                            JSONObject fresh=CloudJob.load(this);
                            runOnUiThread(()->{
                                if(!unlocked||epoch!=epoch46||busy)return;
                                if(fresh==null||!fresh.optString("token").equals(state.optString("token"))){finish();return;}
                                state=fresh;home("");
                            });
                        }catch(Exception err){runOnUiThread(this::finish);}
                    });
                    return;
                }
            }
            follow47(search,epoch,seen,running);
        },2400);
    }
    private void plan47(String title,String initial,JSONObject prior){
        page(title,"只同步到本人设备，不改变正式记录。办理时请进入完整管理站。");
        EditText input=field("办理内容、依据与下一步");
        input.setSingleLine(false);input.setMinLines(7);input.setMaxLines(14);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});
        input.setText(initial);body.addView(input);
        track48(-1,null,prior,title,new String[]{"text"},new EditText[]{input});
        Resume48 planRecovery=recovery;
        java.util.function.Consumer<Boolean> save=send->{
            String value=input.getText().toString().trim();
            if(value.isEmpty()){message.setText("请输入办理内容");return;}
            work("正在保存…",s->{
                Queue46 q=new Queue46(this,s);
                q.replaceDraft(new JSONObject().put("id",Queue46.id()).put("op","note").put("text",value).put("plan",title),title,send,prior);
                if(planRecovery!=null)planRecovery.done();
            });
        };
        pair(btn("存草稿",false,()->save.accept(false)),btn("同步给自己",true,()->save.accept(true)));
        body.addView(btn("打开完整管理站",false,()->new AlertDialog.Builder(this).setMessage("未保存的内容会丢失，继续打开？")
            .setPositiveButton("打开",(d,w)->online()).setNegativeButton("返回",null).show()));
    }
    private void prepare47(String path,JSONObject item){
        int index=Arrays.asList(CloudJob.paths).indexOf(path);
        String title=CloudJob.titles[index]+" · 办理草案";
        String[] prompts={"附件用途\n关联记录\n版本说明","商品说明\n库存调整建议\n依据","订单编号\n履约进度\n办理说明",
            "复核事项\n变动依据\n证明材料","提案意见\n调整建议\n下一步","成果清单\n验收依据\n待补材料","认领意向\n交付时间\n工作安排"};
        int offset=index==7?0:index-10;
        String ref=item==null?"":item.optString("id","").trim();
        plan47(title,"【"+title+"】 "+ref+"\n"+prompts[offset],null);
    }
    private void home(String note){
        timer.removeCallbacksAndMessages(null);
        long remaining=state.optLong("issued")+86400000L-System.currentTimeMillis();
        if(remaining<=0||remaining>86400000L){finish();return;}timer.postDelayed(this::finish,remaining);
        JSONObject who=state.optJSONObject("user"),rows=state.optJSONObject("rows");
        long at=state.optLong("at");
        String when=at==0?"等待首次同步":android.text.format.DateFormat.format("MM-dd HH:mm",at)+" 更新 · "+state.optInt("changes")+" 项变化";
        page(who.optString("name",who.optString("username"))+" 的工作区",note.isEmpty()?who.optString("role")+"  /  "+when:note);
        atHome=true;pulse49();
        String until=android.text.format.DateFormat.format("HH:mm",state.optLong("issued")+86400000L).toString();
        body.addView(text(background53()+"   ·   会话剩余 "+Math.max(1,remaining/60000)+" 分钟   ·   "+until+" 到期",13,GREEN));
        if(state.optInt("partial")>0)body.addView(text("部分模块暂不可用，请稍后刷新",14,MUTED));
        overview46();
        if(state.optInt("missed")>0)body.addView(text("有 "+state.optInt("missed")+" 份附件未缓存，查看同步设置",14,MUTED));
        continue48();
        pair(btn("＋ 离线新建",true,this::compose46),btn("刷新与更多  ···",false,this::more48));
        pair(btn("留言与回执",false,this::inbox46),btn(Live47.active?"●  停止互联":"开启实时互联",false,this::toggleLive));
        pair(btn("学习资源",false,()->open49("learning")),btn(state.optInt("unread50")>0?"交流 · "+state.optInt("unread50")+" 未读":"论坛与群聊",true,this::rooms50));
        body.addView(btn("我的设备   ·   状态与最近同步  ›",false,this::devicePanel49));
        EditText search=field("查找项目、比赛、成员…");body.addView(search);
        follow47(search,epoch46,Live47.revision,Live47.active);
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
                String action=hits.length()>0?hits.length()+" 条":path.equals("attachments")?"上传附件":form46(path)<0?"起草办理":"新建记录";
                Button b=btn(title+"   ›\n"+action,false,()->list(title,path,hits,0));
                b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);b.setMinHeight(dp(78));
                b.setContentDescription(title+"，"+action+"，轻触查看");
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
        body.addView(btn("打开完整管理站  ›",false,this::online));
    }
    private String title(JSONObject obj){
        for(String key:new String[]{"title","name","partner_name","description","topic","official_name","subject","product_name","reason","id"})
            if(!obj.optString(key).isEmpty())return obj.optString(key);
        return "查看记录";
    }
    private void list(String name,String path,JSONArray rows,int start){
        page(name,rows.length()+" 条 · 本机副本");
        body.addView(btn("‹ 返回工作区",false,()->home("")));
        int form=form46(path);
        if(form<0)body.addView(btn("起草办理内容",false,()->prepare47(path,null)));
        if(form>=0)body.addView(btn("＋ 新建"+name,true,()->editor46(form,null,null)));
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
        dlg.setNeutralButton("个人批注",(d,w)->annotate46(path,item));
        int index=form46(path);
        if(Queue46.canEdit(index)&&item.has("id"))dlg.setPositiveButton("离线编辑",(d,w)->editor46(index,item,null));
        if(index<0&&!path.equals("attachments"))dlg.setPositiveButton("办理草案",(d,w)->prepare47(path,item));
        if(path.equals("attachments"))try{
            String key=CloudJob.fileKey(item);
            if(state.optJSONObject("saved").has(key))dlg.setPositiveButton("另存离线文件",(d,w)->{
                exportKey=key;pick(453,new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,item.optString("name","download")));
            });else dlg.setPositiveButton("离线设置",(d,w)->settings());
        }catch(Exception ignored){}
        dlg.show();
    }
    private String background53(){
        if(!state.optBoolean("auto"))return "手动同步";
        try{
            android.app.job.JobScheduler jobs=getSystemService(android.app.job.JobScheduler.class);
            return jobs.getPendingJob(CloudJob.ID)==null?"后台未登记 · 请在同步设置重新保存":"后台已登记";
        }catch(RuntimeException unavailable){return "后台状态待核对";}
    }
    private void settings(){
        LinearLayout box=column();box.setPadding(dp(20),dp(8),dp(20),0);
        CheckBox bg=new CheckBox(this),pin=new CheckBox(this);
        bg.setText("全天后台更新 · 由系统安排");bg.setChecked(state.optBoolean("auto"));
        pin.setText("离线保存新增和变化的附件");pin.setChecked(state.optBoolean("pin"));
        CheckBox presence=new CheckBox(this);
        presence.setText("向本人其他设备显示工作区状态");presence.setChecked(state.optBoolean("presence49",true));
        box.addView(bg);
        TextView hint=text(background53()+" · 系统决定执行时间，登记不代表已同步",13,MUTED);
        bg.setOnCheckedChangeListener((v,on)->hint.setText(on==state.optBoolean("auto")?background53():"尚未生效，请点保存并刷新"));
        box.addView(hint);box.addView(pin);box.addView(presence);
        box.addView(text("已保存 "+state.optJSONObject("saved").length()+" 份 · 未完成 "+state.optInt("missed")+" 份。后台更新可能使用流量，单文件最多 48 MiB，总计 96 MiB，支持分块续传。关闭附件同步不会删除现有副本。",14,MUTED));
        new AlertDialog.Builder(this).setTitle("同步与离线").setView(box).setNegativeButton("取消",null)
          .setPositiveButton("保存并刷新",(d,w)->{
              boolean auto=bg.isChecked(),keep=pin.isChecked(),share=presence.isChecked();
              work("应用设置…",s->{
                  s.put("auto",auto).put("pin",keep).put("presence49",share);CloudJob.store(this).save("account",s.toString());
                  if(!share)Devices49.worker.execute(()->{try{
                      Queue46.send(s,new JSONObject().put("op","forgetDevice").put("device",Devices49.id(this,s)));
                  }catch(Exception ignored){}});
                  CloudJob.schedule(this,auto);CloudJob.refresh(this,s);
              });
          }).show();
    }
    private void logout(){
        new AlertDialog.Builder(this).setMessage("清除当前账号的离线副本与附件？独立管理库、批注、草稿与账号队列保留。同一账号再次登录后可继续提交。")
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
            track48(0,null,null,"随手记",keys,inputs);
            Resume48 quickRecovery=recovery;
            Runnable save=()->{
                try{
                    for(int i=0;i<keys.length;i++)saved.put(keys[i],inputs[i].getText().toString().trim());
                    notes.save(id,saved.toString());if(quickRecovery!=null)quickRecovery.done();message.setText("已保存到此设备");
                }catch(Exception e){message.setText("保存失败，请保留当前内容");}
            };
            body.addView(btn("离线保存",false,save));
            body.addView(btn("提交到管理站",true,()->{
                save.run();
                for(String k:keys)if(saved.optString(k).isEmpty()){message.setText("请填写全部字段再提交");return;}
                new AlertDialog.Builder(this).setMessage("加入操作队列？联网后将使用本账号创建正式任务。")
                 .setNegativeButton("返回",null).setPositiveButton("创建",(d,w)->work("提交中…",s->{
                     new Queue46(this,s).add(new JSONObject().put("id",Queue46.id()).put("op","create")
                         .put("module","tasks").put("fields",saved),"待办 · "+saved.optString("name"),true);
                     notes.remove(id);
                 })).show();
            }));
            body.addView(btn("删除本机草稿",false,()->new AlertDialog.Builder(this).setMessage("删除此账号待办草稿？")
              .setNegativeButton("取消",null).setPositiveButton("删除",(d,w)->work("删除中…",s->{notes.remove(id);if(quickRecovery!=null)quickRecovery.done();})).show()));
        }catch(Exception e){message.setText("尚无法读取草稿");}
    }
    private void pick(int code,Intent intent){
        picking=true;
        try{startActivityForResult(intent,code);}catch(Exception e){picking=false;message.setText("此设备没有可用的文件选择器");}
    }
    @Override public void onActivityResult(int code,int result,Intent intent){
        super.onActivityResult(code,result,intent);picking=false;
        if(code==552){
            java.util.function.Consumer<Uri> selected=pickClip52;pickClip52=null;
            if(result==RESULT_OK&&intent!=null&&intent.getData()!=null&&"content".equals(intent.getData().getScheme())&&selected!=null)selected.accept(intent.getData());
            return;
        }
        if(code==451){
            if(result!=RESULT_OK){finish();return;}
            unlocked=true;work("正在打开…",s->{if(s!=null){CloudJob.schedule(this,s.optBoolean("auto"));}});return;
        }
        if(result!=RESULT_OK||intent==null||intent.getData()==null)return;
        Uri uri=intent.getData();
        if(code==453)work("校验并另存…",s->{
            JSONObject meta=s.getJSONObject("saved").getJSONObject(exportKey);
            DraftStore disk=CloudJob.files(this,s);
            java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");
            for(int i=0;i<meta.getInt("parts");i++)hash.update(android.util.Base64.decode(disk.load(exportKey+"."+i),2));
            if(!Queue46.hex(hash.digest()).equals(meta.getString("digest")))throw new IOException();
            try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                for(int i=0;i<meta.getInt("parts");i++)out.write(android.util.Base64.decode(disk.load(exportKey+"."+i),2));
            }
        });
        if(code==452)new AlertDialog.Builder(this).setMessage("将选中的文件上传到原管理站？将加密暂存并联网提交，最大 48 MiB，仅上传你有权分享的资料。")
          .setNegativeButton("取消",null).setPositiveButton("上传",(d,w)->work("检查文件…",s->upload(s,uri))).show();
    }
    private void upload(JSONObject s,Uri uri)throws Exception{
        String name="file.bin";
        try(android.database.Cursor cursor=getContentResolver().query(uri,new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst())name=cursor.getString(0);
        }
        if(name==null||name.length()>200||name.contains("\n")||name.contains("\r")||name.contains("\"")||name.contains("/")||name.contains("\\"))throw new IOException();
        try(InputStream input=getContentResolver().openInputStream(uri)){
            new Queue46(this,s).stage(input,name);
        }
    }
    private int epoch46;
    private boolean stream46;
    private final java.util.concurrent.ExecutorService watcher=java.util.concurrent.Executors.newSingleThreadExecutor();
    private int form46(String path){
        for(int i=0;i<Queue46.forms.length;i++)if(CloudJob.paths[i].equals(path)&&!Queue46.forms[i].isEmpty())return i;
        return -1;
    }
    private boolean offline51(){
        try{return getSystemService(android.net.ConnectivityManager.class).getActiveNetwork()==null;}
        catch(RuntimeException unavailable){return false;}
    }
    private final android.net.ConnectivityManager.NetworkCallback network51=new android.net.ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(android.net.Network n){changed();}
        @Override public void onLost(android.net.Network n){changed();}
        private void changed(){timer.post(()->{
            if(!observing51)return;
            timer.removeCallbacks(reconnect51);timer.postDelayed(reconnect51,900);
        });}
    };
    private boolean observing51;
    private TextView banner51;
    private final Runnable reconnect51=()->{
        if(!observing51||!unlocked||state==null)return;
        if(!offline51())CloudJob.restoreJob(this);
        if(atHome&&banner51!=null)update51(banner51,epoch46);
    };
    private void overview46(){
        int generation=epoch46;
        TextView summary=text("正在核对本机操作…",15,Color.WHITE);
        summary.setPadding(dp(18),dp(18),dp(18),dp(18));
        GradientDrawable glow=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff122c48,0xff135768,0xff137563});
        glow.setCornerRadius(dp(22));summary.setBackground(glow);
        summary.setOnClickListener(v->{if(!busy)outbox46();});body.addView(summary);
        banner51=summary;
        update51(summary,generation);
    }
    private void update51(TextView summary,int generation){
        JSONObject current=state;
        CloudJob.queue.execute(()->{
            String line;
            try{
                Queue46 q=new Queue46(this,current);
                int waiting=0,attention=0,drafts=0;
                for(int n=0;n<q.entries.length();n++){
                    String status=q.entries.getJSONObject(n).getString("status");
                    if(status.equals("draft"))drafts++;else if(status.equals("waiting"))waiting++;else if(!status.equals("done"))attention++;
                }
                long at=current.optLong("at");
                String when=at>0&&at<=System.currentTimeMillis()?android.text.format.DateFormat.format("MM-dd HH:mm",at).toString():"";
                line=Sync51.summary(offline51(),attention,waiting,drafts,current.optInt("partial")>0||current.optInt("missed")>0,when);
            }catch(Exception err){line="首次使用请联网刷新，确认账号后即可离线编辑。";}
            final String result=line;runOnUiThread(()->{if(generation==epoch46&&unlocked)summary.setText(result);});
        });
    }
    private void annotate46(String path,JSONObject row){
        try{
            String ref=path+"/"+row.optString("id",DraftStore.hash(row.toString()));
            Queue46 q=new Queue46(this,state);
            String key="memo:"+DraftStore.hash(ref);
            EditText value=field("记录跟进意见、修改建议或提醒");
            value.setSingleLine(false);value.setMinLines(4);value.setMaxLines(10);
            value.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6000)});
            value.setText(q.disk.load(key));
            new AlertDialog.Builder(this).setTitle("个人批注 · 不上传").setView(value)
              .setMessage("随本机账号保留，清空后保存可删除。")
              .setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{
                  String memo=value.getText().toString();
                  work("保存批注…",s->{if(memo.trim().isEmpty())q.disk.remove(key);else q.disk.save(key,memo);});
              }).show();
        }catch(Exception e){message.setText("请先刷新账号身份");}
    }
    private void compose46(){
        ArrayList<String> names=new ArrayList<>();ArrayList<Integer> indexes=new ArrayList<>();
        names.add("随手记 · 起草待办");indexes.add(-1);
        for(int i=0;i<Queue46.forms.length;i++){
            if(!Queue46.forms[i].isEmpty()&&state.optJSONObject("rows").has(CloudJob.paths[i])){
                names.add("新建"+CloudJob.titles[i]);indexes.add(i);
            }
        }
        new AlertDialog.Builder(this).setTitle("离线新建").setItems(names.toArray(new String[0]),(d,i)->{
            if(indexes.get(i)<0)draft();else editor46(indexes.get(i),null,null);
        }).show();
    }
    private String value46(JSONObject obj,String key){
        if(obj==null||obj.isNull(key))return "";
        JSONArray array=obj.optJSONArray(key);
        if(array==null)return obj.optString(key);
        StringBuilder joined=new StringBuilder();
        for(int i=0;i<array.length();i++){if(i>0)joined.append(",");joined.append(array.optString(i));}
        return joined.toString();
    }
    private void editor46(int i,JSONObject record,JSONObject prior){
        boolean edit=record!=null;
        JSONObject original=prior==null?null:prior.optJSONObject(prior.has("resumeId")?"original":"base");
        Set<String> conflicts=new LinkedHashSet<>();
        Set<String> reviewed=new HashSet<>();
        String[] keys=Queue46.forms[i].split(" "),labels=Queue46.captions[i].split(" ");
        page((edit?"编辑":"新建")+CloudJob.titles[i],edit?"只提交改动的字段。原值已变化时，先核对再提交。":"可保存多份草稿，确认排队后联网自动提交。");
        if(edit&&i==6)body.addView(text("提交完整新版正文，保留原标题。修订需按知识库流程审核。",15,GREEN));
        EditText[] inputs=new EditText[keys.length];
        for(int n=0;n<keys.length;n++){
            String key=keys[n];EditText v=field(labels[n]);inputs[n]=v;
            v.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6000)});
            String value=value46(record,key);
            if(prior!=null&&prior.optJSONObject("fields").has(key))value=prior.optJSONObject("fields").optString(key);
            if(edit&&original!=null&&original.has(key))value=Sync51.restore(value46(original,key),value,value46(record,key));
            if(edit&&i==6&&n==0)v.setEnabled(false);
            if(edit&&i==6&&n==1)v.setHint("请填写完整新正文，旧版保留");
            if(value.length()>6000){message.setText("原文较长，请到完整管理站编辑，避免内容被截断。");return;}
            v.setText(value);
            if(value.length()>120||Arrays.asList("profile","risks","review","deliverables","mutual_commitments","facts_and_sources").contains(key)||key.equals("content")||key.equals("description")||key.equals("goal")){
                v.setSingleLine(false);v.setMaxLines(6);v.setMinLines(2);
            }
            body.addView(text(labels[n],13,MUTED));
            if(edit&&original!=null&&original.has(key)&&Sync51.conflict(value46(original,key),value,value46(record,key))){
                conflicts.add(key);
                String latest=value46(record,key);
                String mine=value;
                body.addView(text("此字段已更新 · 请选择保留哪一版，或在下方合并",14,GREEN));
                body.addView(text("云端副本\n"+latest,14,MUTED));
                CheckBox check=new CheckBox(this);check.setText("已核对下方内容");check.setTextColor(INK);
                check.setOnCheckedChangeListener((button,yes)->{if(yes)reviewed.add(key);else reviewed.remove(key);});
                pair(btn("用云端",false,()->{v.setText(latest);check.setChecked(true);}),
                     btn("用草稿",false,()->{v.setText(mine);check.setChecked(true);}));
                body.addView(check);
            }
            body.addView(v);
        }
        track48(i,record,prior,(edit?"编辑":"新建")+CloudJob.titles[i],keys,inputs);
        Resume48 formRecovery=recovery;
        java.util.function.Consumer<Boolean> save=send->{
            try{
                JSONObject fields=new JSONObject(),base=new JSONObject();
                for(int n=0;n<keys.length;n++){
                    String key=keys[n],value=inputs[n].getText().toString().trim(),before=value46(record,key);
                    if(edit&&i==6&&n==0)continue;
                    if(edit&&before.trim().equals(value))continue;
                    if(!edit&&value.isEmpty())continue;
                    if(send&&conflicts.contains(key)&&!reviewed.contains(key)){
                        message.setText("请先核对「"+labels[n]+"」的两个版本");inputs[n].requestFocus();return;
                    }
                    fields.put(key,value);base.put(key,!send&&conflicts.contains(key)?value46(original,key):before);
                }
                if(send&&i==6&&edit&&!fields.has("content")){message.setText("请填写完整新版正文");return;}
                if(fields.length()==0){message.setText("请先填写或修改内容");return;}
                if(send&&!edit&&(!fields.has(keys[0])||(i==0&&fields.length()!=keys.length)||((i==3||i==6||i==9)&&!fields.has(keys[1])))){
                    message.setText("请填写必要信息。待办需填全，公告、决策和资料需要正文。");return;
                }
                JSONObject job=new JSONObject().put("op",edit?"update":"create").put("module",CloudJob.paths[i])
                    .put("id",Queue46.id()).put("fields",fields);
                if(edit)job.put("target",record.getString("id")).put("base",base);
                String label=CloudJob.titles[i]+" · "+inputs[0].getText().toString().trim();
                Runnable add=()->work("保存到本机…",s->{
                    Queue46 q=new Queue46(this,s);
                    q.replaceDraft(job,label.substring(0,Math.min(66,label.length())),send,prior);
                    if(formRecovery!=null)formRecovery.done();
                });
                if(!send){add.run();return;}
                new AlertDialog.Builder(this).setTitle("确认联网后提交？").setMessage(label+"\n将以当前账号提交，需通过原站权限和数据校验。")
                    .setPositiveButton("加入队列",(d,w)->add.run()).setNegativeButton("再看看",null).show();
            }catch(Exception e){message.setText("无法建立操作，请刷新后重新核对。");}
        };
        pair(btn("存草稿",false,()->save.accept(false)),btn("排队提交",true,()->save.accept(true)));
        body.addView(btn("返回工作区",false,()->home("")));
    }
    private String status46(String status){
        switch(status){
            case "draft":return "草稿";
            case "waiting":return "等待提交";
            case "done":return "服务器已确认";
            case "conflict":return "原字段已变化";
            case "uncertain":return "结果未知，请先查原站";
            case "denied":return "无权限或登录已过期";
            default:return "内容未通过校验";
        }
    }
    private void outbox46(){
        int current=epoch46;
        CloudJob.queue.execute(()->{
            try{
                Queue46 q=new Queue46(this,state);
                runOnUiThread(()->{
                    if(!unlocked||current!=epoch46)return;
                    page("操作队列","按账号保存。点击记录核对内容，已提交的操作无法在这里撤回。");
                    pair(btn("立即同步",true,()->work("正在提交…",s->CloudJob.refresh(this,s))),btn("新建",false,this::compose46));
                    body.addView(btn("跨设备消息",false,this::inbox46));
                    if(q.entries.length()==0)body.addView(text("还没有待办操作。断网时可以先存一份草稿。",16,MUTED));
                    for(int i=q.entries.length()-1;i>=0;i--){
                        JSONObject e=q.entries.optJSONObject(i),job=e.optJSONObject("job");
                        String label=status46(e.optString("status"))+" · "+android.text.format.DateFormat.format("MM-dd HH:mm",e.optLong("time"));
                        if(job.has("count"))label+=" · "+e.optInt("next")+"/"+job.optInt("count")+" 块";
                        Button row=btn(e.optString("title")+"\n"+label,false,()->inspect46(e));
                        row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);body.addView(row);
                    }
                });
            }catch(Exception ex){runOnUiThread(()->{if(unlocked)message.setText("请联网刷新一次，以确认账号身份。");});}
        });
    }
    private void inspect46(JSONObject e){
        JSONObject job=e.optJSONObject("job");
        String id=job.optString("id"),status=e.optString("status");
        int index=form46(job.optString("module"));
        JSONObject existing=null;
        if(index>=0&&job.has("target")){
            JSONArray rows=state.optJSONObject("rows").optJSONArray(job.optString("module"));
            if(rows!=null)for(int n=0;n<rows.length();n++)if(rows.optJSONObject(n).optString("id").equals(job.optString("target")))existing=rows.optJSONObject(n);
        }
        final JSONObject row=existing;
        StringBuilder summary=new StringBuilder(status46(status)+"\n");
        if(index>=0){
            String[] keys=Queue46.forms[index].split(" "),labels=Queue46.captions[index].split(" ");
            for(int n=0;n<keys.length;n++)if(job.optJSONObject("fields").has(keys[n])){
                summary.append("\n"+labels[n]+" · "+value46(job.optJSONObject("fields"),keys[n])+"\n");
                if(row!=null)summary.append("原值："+value46(job.optJSONObject("base"),keys[n])+"\n当前副本："+value46(row,keys[n])+"\n");
            }
        }else summary.append(job.optString("text",job.optString("name")));
        summary.append("\n操作号 "+id.substring(0,10));
        AlertDialog.Builder alert=new AlertDialog.Builder(this).setTitle(e.optString("title")).setMessage(summary.toString()).setNegativeButton("返回",null);
        if(index>=0&&(!job.has("target")||row!=null)&&Arrays.asList("draft","invalid","conflict","denied").contains(status)){
            alert.setPositiveButton("复核编辑",(d,w)->editor46(index,row,job));
        }
        if(job.has("plan")&&status.equals("draft"))
            alert.setPositiveButton("继续填写",(d,w)->plan47(job.optString("plan"),job.optString("text"),job));
        alert.setNeutralButton("移除",(d,w)->new AlertDialog.Builder(this).setMessage("仅移除本机条目及暂存文件。已经提交或正在传输的内容仍可能生效。")
           .setPositiveButton("移除",(x,y)->work("移除中…",s->new Queue46(this,s).change(id,true))).setNegativeButton("取消",null).show());
        alert.show();
    }
    private void inbox46(){
        page("跨设备消息","同一账号的设备留言和操作回执，打开此页后自动接收。");
        stream46=true;
        int epoch=epoch46;
        EditText input=field("给其他设备留句话");input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(1000)});body.addView(input);
        body.addView(btn("发送到我的设备",true,()->{
            String msg=input.getText().toString().trim();if(msg.isEmpty())return;
            work("已加入本机队列…",s->new Queue46(this,s).add(new JSONObject().put("id",Queue46.id()).put("op","note").put("text",msg),"设备留言",true));
        }));
        LinearLayout feed=column();body.addView(feed);
        poll46(epoch,feed,state,-1);
    }
    private void poll46(int epoch,LinearLayout feed,JSONObject s,long after){
        if(!stream46||epoch!=epoch46||!unlocked)return;
        watcher.execute(()->{
            try{
                JSONArray events=Queue46.send(s,new JSONObject().put("op","watch").put("after",after).put("wait",after>=0)).getJSONArray("events");
                runOnUiThread(()->{
                    if(!stream46||epoch!=epoch46||!unlocked)return;
                    message.setText("我的设备 · 在线接收中");
                    long last=Math.max(0,after);
                    for(int i=0;i<events.length();i++){
                        JSONArray event=events.optJSONArray(i);last=event.optLong(0);
                        TextView item=text(android.text.format.DateFormat.format("MM-dd HH:mm",event.optLong(2)*1000L)+"\n"+event.optString(1),16,INK);
                        item.setPadding(dp(14),dp(12),dp(14),dp(12));item.setBackground(shape(Color.WHITE,16));
                        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);layout.topMargin=dp(8);
                        if(event.optString(1).startsWith("【")&&event.optString(1).contains("办理草案】")){
                            item.append("\n继续编辑  ›");
                            item.setOnClickListener(v->plan47("办理草案",event.optString(1),null));
                        }
                        feed.addView(item,0,layout);if(feed.getChildCount()>80)feed.removeViewAt(80);
                    }
                    final long cursor=last;
                    timer.postDelayed(()->poll46(epoch,feed,s,cursor),400);
                });
            }catch(Exception ex){
                runOnUiThread(()->{
                    if(!stream46||epoch!=epoch46||!unlocked)return;
                    if(ex instanceof CloudJob.Expired){message.setText("登录已失效，请重新登录");return;}
                    message.setText("等待网络恢复…");timer.postDelayed(()->poll46(epoch,feed,s,after),6000);
                });
            }
        });
    }
    private long lastPulse49;
    private Runnable back50,draft50;
    private final java.util.concurrent.ExecutorService social50=java.util.concurrent.Executors.newSingleThreadExecutor();
    private JSONObject talk50(JSONObject s,String path,JSONObject data)throws Exception{
        JSONObject current=CloudJob.peek(this);
        if(current==null||!current.getString("token").equals(s.getString("token")))throw new CloudJob.Expired();
        JSONObject r=data==null?new JSONObject(new String(CloudJob.request(s.getString("site"),path,
            s.getString("token"),null,"",CloudJob.MAX),StandardCharsets.UTF_8)):
            CloudJob.post(s.getString("site"),path,s.getString("token"),data);
        if(!r.optBoolean("success"))throw new IOException();
        return r.getJSONObject("data");
    }
    private boolean here50(int e){return e==epoch46&&unlocked&&!isDestroyed()&&!isFinishing();}
    private void rooms50(){
        page("交流","选择一个话题，或回到最近的对话。");
        int e=epoch46;JSONObject s=state;
        pair(btn("社团论坛",true,()->thread50("forum","社团论坛",0,0)),btn("全员群聊",false,()->thread50("general","全员交流",0,0)));
        body.addView(btn("建群与更多管理  ↗",false,()->open49("community")));
        social50.execute(()->{
            try{
                JSONArray rooms=talk50(s,"/api/community",null).getJSONArray("rooms");
                runOnUiThread(()->{
                    if(!here50(e))return;
                    for(int i=0;i<rooms.length();i++){
                        JSONObject row=rooms.optJSONObject(i);
                        String id=row.optString("id"),name=row.optString("name");
                        int unread=row.optInt("unread");
                        if(unread==0&&(id.equals("general")||id.equals("forum")))continue;
                        body.addView(btn(name+(unread>0?"   ·   "+unread+" 未读":""),false,()->thread50(id,name,0,0)));
                    }
                });
            }catch(Exception ex){runOnUiThread(()->{if(here50(e))message.setText("会话列表加载失败，返回后重试。");});}
        });
    }
    private java.util.function.Consumer<Uri> pickClip52;
    private void thread50(String room,String name,long parent,long before){
        boolean topics="forum".equals(room)&&parent==0;
        page(parent>0?"讨论详情":name,"正在读取…");
        int e=epoch46;JSONObject s=state;
        back50=parent>0?()->thread50(room,name,0,0):this::rooms50;
        pair(btn("‹ 返回",false,back50),btn(before>0?"最新消息":"所有会话",false,before>0?()->thread50(room,name,parent,0):this::rooms50));
        LinearLayout feed=column();
        EditText title=field("主题"),input=field(topics?"分享一个想法…":"写下消息…");
        input.setSingleLine(false);input.setMaxLines(5);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8000)});
        title.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        final String path="/api/community/entries?room="+Uri.encode(room)+"&parent="+parent+"&before="+before;
        class ThreadView {
            boolean sending,fetching;
            Uri selected;
            String clip="";
            final Button attach=btn("＋ 视频 · MP4",false,this::pick);
            void pick(){
                if(sending)return;
                if(selected!=null||!clip.isEmpty()){
                    new AlertDialog.Builder(CloudDesk.this).setMessage("取消当前视频？未发布的上传会过期。")
                      .setPositiveButton("取消视频",(x,y)->{selected=null;clip="";attach.setText("＋ 视频 · MP4");saveDraft();})
                      .setNegativeButton("保留",null).show();return;
                }
                picking=true;
                pickClip52=u->{if(here50(e)){restored=true;selected=u;clip=Queue46.id();attach.setText("已选视频 · 点此移除");saveDraft();}};
                try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("video/mp4"),552);}
                catch(Exception ex){picking=false;pickClip52=null;message.setText("无法打开文件选择器");}
            }
            JSONObject api(JSONObject data)throws Exception{
                if(!here50(e))throw new IOException();
                return talk50(s,"/api/community/action",data);
            }
            void capture58(JSONObject item){
                if(!here50(e))return;
                try{
                    String title=item.optString("title").trim(),bodyText=item.optString("body").trim();
                    String line=(title.isEmpty()?bodyText:title+" "+bodyText).replace('\n',' ').trim();
                    if(line.isEmpty())return;
                    String created=item.optString("created");
                    JSONObject draft=new JSONObject().put("seq",item.getLong("seq"))
                      .put("key",DraftStore.hash(draftId(s)+"|"+room+"|"+item.getLong("seq")))
                      .put("date",created.length()>=10?created.substring(0,10):"")
                      .put("name",line.substring(0,Math.min(120,line.length())));
                    startActivity(new Intent(CloudDesk.this,CampusActivity.class).putExtra("desk","message58").putExtra("task58",draft.toString()));
                }catch(Exception ex){message.setText("未能创建本机待办");}
            }
            void media(LinearLayout container,JSONObject item){
                if(item.optInt("deleted")!=0)return;
                container.addView(btn("转本机待办",false,()->capture58(item)));
                java.util.regex.Matcher match=java.util.regex.Pattern.compile("\\[([0-4][0-9]):([0-5][0-9])\\]#([1-9][0-9]{0,14})(?![0-9])").matcher(item.optString("body"));
                for(int i=0;i<4&&match.find();i++){
                    int at=Integer.parseInt(match.group(1))*60+Integer.parseInt(match.group(2));
                    if(at<=300)video58(container,Long.parseLong(match.group(3)),0,at,"▶ 定位 "+match.group());
                }
                JSONObject metadata=item.optJSONObject("video");
                if(metadata==null)return;
                int size=metadata.optInt("size");
                video58(container,item.optLong("seq"),size,0,String.format(Locale.ROOT,"▶  播放视频 · %.1f MiB",size/1048576.0));
            }
            void video58(LinearLayout container,long seq,int size,int at,String label){
                Button play=btn(label,false,()->{});
                play.setOnClickListener(x->{
                    play.setEnabled(false);message.setText("正在核验视频…");
                    social50.execute(()->{
                        try{
                            File file=File.createTempFile("play52",".mp4",getCacheDir());
                            try{Clip52.fetch(file,room,seq,size,this::api);}
                            catch(Exception failure){file.delete();throw failure;}
                            runOnUiThread(()->{
                                play.setEnabled(true);
                                if(!here50(e)){file.delete();return;}
                                message.setText("已核验视频");Clip52.play(CloudDesk.this,file,input,seq,at);
                            });
                        }catch(Exception ex){runOnUiThread(()->{if(here50(e)){play.setEnabled(true);message.setText("获取失败，请刷新会话或检查网络");}});}
                    });
                });container.addView(play);
            }
            long acknowledged;
            final Runnable auto=this::refresh;
            String previous="",fingerprint="",key="";
            void refresh(){
                if(!here50(e)||fetching)return;
                timer.removeCallbacks(auto);fetching=true;
                social50.execute(()->{
                    JSONObject result=null;
                    try{result=talk50(s,path,null);}
                    catch(CloudJob.Expired|CloudJob.Denied denied){
                        runOnUiThread(()->{if(here50(e)){feed.removeAllViews();message.setText("会话已失效或权限有变，请返回重新登录。");input.setEnabled(false);title.setEnabled(false);}});
                        return;
                    }catch(Exception ignored){}
                    JSONObject r=result;
                    runOnUiThread(()->{
                        if(!here50(e))return;
                        fetching=false;
                        if(r==null){previous="";message.setText(before==0?"连接中断，稍后自动重试。":"暂时无法读取历史消息，请返回后重试。");}
                        else if(!r.toString().equals(previous)&&r.optJSONArray("items")!=null){
                            previous=r.toString();feed.removeAllViews();
                            JSONArray items=r.optJSONArray("items");
                            if(!sending)message.setText(before>0?"历史消息":items.length()==0?"还没有内容，来发第一条吧。":"最新动态 · "+items.length()+" 条");
                            JSONObject topic=r.optJSONObject("topic");
                            if(topic!=null)feed.addView(text(topic.optString("title")+"\n"+topic.optString("body"),17,INK));
                            if(topic!=null)media(feed,topic);
                            long oldest=Long.MAX_VALUE,latest=0;
                            for(int i=0;i<items.length();i++){
                                JSONObject row=items.optJSONObject(topics?i:items.length()-1-i);
                                if(row==null)continue;
                                long seq=row.optLong("seq");oldest=Math.min(oldest,seq);latest=Math.max(latest,seq);
                                String author=row.optString("author"),when=row.optString("created").replace("T"," ");
                                boolean mine=author.equals(r.optString("viewer"));
                                LinearLayout card=column();card.setPadding(dp(12),dp(7),dp(12),dp(8));
                                card.setBackground(shape(mine?0xffd5f4e8:Color.WHITE,20));
                                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
                                lp.setMargins(mine?dp(22):0,dp(5),mine?0:dp(22),dp(5));
                                card.addView(text((mine?"我":author)+"    "+when.substring(0,Math.min(16,when.length())),12,MUTED));
                                if(topics)card.addView(text((row.optInt("pinned")==1?"置顶 · ":"")+row.optString("title"),18,GREEN));
                                TextView content=text(row.optString("body"),16,INK);content.setTextIsSelectable(true);card.addView(content);media(card,row);
                                if(topics&&row.optInt("deleted")==0)card.addView(btn(row.optInt("replies")+" 条回复   ›",false,()->thread50(room,name,seq,0)));
                                feed.addView(card,lp);
                            }
                            long cursor=oldest,read=Math.max(parent,latest);
                            if(read>acknowledged&&before==0&&!topics) social50.execute(()->{
                                try{talk50(s,"/api/community/action",new JSONObject().put("room",room).put("action","read")
                                    .put("seq",read).put("request_id",Queue46.id()));
                                runOnUiThread(()->acknowledged=Math.max(acknowledged,read));
                            }catch(Exception ex){runOnUiThread(()->previous="");}
                            });
                            if(r.optBoolean("more")&&cursor!=Long.MAX_VALUE)feed.addView(btn("更早内容",false,()->thread50(room,name,parent,cursor)));
                        }
                        if(before==0)timer.postDelayed(auto,r==null?20000:8000);
                    });
                });
            }
            final String scope=room+"/"+parent;
            DraftStore drafts()throws Exception{return new DraftStore(CloudDesk.this,"cloud45-chat-"+Queue46.identity(s));}
            boolean restored;
            void saveDraft(){
                if(sending||before!=0)return;
                String a=title.getText().toString(),b=input.getText().toString();
                if(!restored&&a.isEmpty()&&b.isEmpty()&&selected==null)return;
                String suffix=clip.isEmpty()?"":"\n"+clip;
                String retry=(a.trim()+"\n"+b.trim()+suffix).equals(fingerprint)?key:"";
                String file=selected==null?"":selected.toString(),ticket=clip;
                social50.execute(()->{
                    try{
                        if(a.isEmpty()&&b.isEmpty()&&file.isEmpty())drafts().remove(scope);
                        else drafts().save(scope,new JSONObject().put("title",a).put("body",b).put("key",retry).put("file",file).put("clip",ticket).toString());
                    }catch(Exception ex){runOnUiThread(()->{if(here50(e))message.setText("草稿暂未保存，请保留原文。");});}
                });
            }
            void restore(){
                if(before!=0)return;
                draft50=this::saveDraft;
                TextWatcher watch=new TextWatcher(){
                    final Runnable flush=()->{if(here50(e))saveDraft();};
                    public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                    public void onTextChanged(CharSequence s,int a,int b,int c){}
                    public void afterTextChanged(Editable value){
                        if(title.length()+input.length()>0)restored=true;
                        timer.removeCallbacks(flush);timer.postDelayed(flush,550);
                    }
                };
                title.addTextChangedListener(watch);input.addTextChangedListener(watch);
                social50.execute(()->{
                    try{
                        String raw=drafts().load(scope);
                        if(raw.isEmpty())return;
                        JSONObject data=new JSONObject(raw);
                        runOnUiThread(()->{
                            if(!here50(e)||sending||selected!=null||title.length()+input.length()>0)return;
                            restored=true;title.setText(data.optString("title"));input.setText(data.optString("body"));
                            key=data.optString("key");
                            if(data.optString("file").startsWith("content://")){
                                selected=Uri.parse(data.optString("file"));clip=data.optString("clip");attach.setText("视频草稿 · 点此移除");
                            }
                            if(!key.isEmpty())fingerprint=title.getText().toString().trim()+"\n"+input.getText().toString().trim()+(clip.isEmpty()?"":"\n"+clip);
                        });
                    }catch(Exception ignored){}
                });
            }
            void send(){
                String a=title.getText().toString().trim(),b=input.getText().toString().trim();
                if(sending)return;
                if(b.isEmpty()||(topics&&a.isEmpty())){message.setText("请补全内容");return;}
                if(!input.isEnabled())return;
                String f=a+"\n"+b+(clip.isEmpty()?"":"\n"+clip);
                if(!f.equals(fingerprint)){fingerprint=f;key=Queue46.id();}
                sending=true;title.setEnabled(false);input.setEnabled(false);message.setText("正在发送…");
                social50.execute(()->{
                    boolean done=false;
                    try{
                        JSONObject post=new JSONObject().put("request_id",key).put("action","publish")
                            .put("room",room).put("parent",parent).put("title",a).put("body",b);
                        drafts().save(scope,new JSONObject().put("title",a).put("body",b).put("key",key)
                            .put("file",selected==null?"":selected.toString()).put("clip",clip).toString());
                        if(selected!=null){
                            Clip52.upload(CloudDesk.this,selected,room,clip,this::api,
                                progress->runOnUiThread(()->{if(here50(e))message.setText(progress);}));
                            post.put("clip",clip);
                        }
                        api(post);
                        drafts().remove(scope);
                        done=true;
                    }catch(Exception ignored){}
                    boolean ok=done;
                    runOnUiThread(()->{
                        if(!here50(e))return;
                        title.setEnabled(true);input.setEnabled(true);sending=false;
                        if(ok){selected=null;clip="";attach.setText("＋ 视频 · MP4");restored=true;title.setText("");input.setText("");key=fingerprint="";message.setText("已发送");refresh();}
                        else message.setText(selected==null?"暂未确认，原文重试会自动去重。":"未确认发送。可重试续传，原文件不可用请重新选择。仅限 H.264 MP4，5 分钟、48 MiB 内。");
                    });
                });
            }
        }
        ThreadView view=new ThreadView();
        if(before==0){
            if(topics)body.addView(title);
            body.addView(input);body.addView(view.attach);body.addView(btn(topics?"发布话题":parent>0?"回复":"发送",true,view::send));
        }
        body.addView(feed);view.restore();view.refresh();
    }
    private void devicePanel49(){
        page("我的设备","仅显示这个账号最近七天的工作区活动，时间按服务端回报计算。");
        int epoch=epoch46;
        JSONObject account=state;
        pair(btn("刷新状态",true,this::devicePanel49),btn("同步设置",false,this::settings));
        body.addView(text(Vendor49.hint(),14,MUTED));
        TextView hint=text("正在核对…",14,MUTED);body.addView(hint);
        LinearLayout cards=column();body.addView(cards);
        body.addView(btn("‹ 返回工作区",false,()->home("")));
        Devices49.worker.execute(()->{
            try{
                String local=Devices49.id(this,account);
                JSONObject data=Queue46.send(account,new JSONObject().put("op","devices"));
                JSONArray list=data.getJSONArray("devices");
                runOnUiThread(()->{
                    if(!unlocked||epoch!=epoch46)return;
                    hint.setText(list.length()+" 台近期设备 · 上报延迟不代表设备关机");
                    for(int i=0;i<list.length();i++){
                        JSONObject row=list.optJSONObject(i);
                        String id=row.optString("id");
                        TextView label=text((id.equals(local)?"本机  ·  ":"")+id.substring(0,Math.min(6,id.length()))+"   /   "+Devices49.label(row,data.optLong("now")),15,INK);
                        label.setBackground(shape(Color.WHITE,18));label.setPadding(dp(16),dp(17),dp(16),dp(17));
                        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);cards.addView(label,lp);
                    }
                });
            }catch(Exception e){runOnUiThread(()->{if(epoch==epoch46)hint.setText("暂时无法连接，请检查网络或重新登录");});}
        });
    }
    private void pulse49(){
        if(!unlocked||isFinishing()||state==null)return;
        long now=SystemClock.elapsedRealtime();
        if(lastPulse49==0||now-lastPulse49>=40000L){
            lastPulse49=now;Devices49.pulse(this,state,"active",false);
        }
        timer.removeCallbacks(beat49);timer.postDelayed(beat49,45000L);
    }
    private final Runnable beat49=()->{
        pulse49();
        if(atHome&&unlocked&&banner51!=null)update51(banner51,epoch46);
    };
    @Override protected void onStart(){super.onStart();Devices49.visible=true;CloudJob.restoreJob(this);
        try{getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(network51);observing51=true;}
        catch(RuntimeException ignored){}
    }
    private void online(){open49("");}
    private void open49(String destination){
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
                String jump="<script>window.winnerStart49='"+destination+"'</script>";
                String page=html.substring(0,head+6)+js+jump+html.substring(head+6);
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
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){
                Uri target=req.getUrl();
                if(req.hasGesture()&&"https".equals(target.getScheme())&&target.getHost()!=null&&target.getUserInfo()==null&&!target.toString().startsWith(site+"/")){
                    new AlertDialog.Builder(CloudDesk.this).setTitle("在浏览器打开学习链接？").setMessage(target.getHost())
                        .setNegativeButton("取消",null).setPositiveButton("打开",(d,w)->{
                            try{startActivity(new Intent(Intent.ACTION_VIEW,target));}catch(Exception ignored){}
                        }).show();
                }
                return true;
            }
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
        if(back50!=null){back50.run();return;}
        if(state!=null&&body!=null&&!atHome){home("");return;}
        finish();
    }
    @Override protected void onStop(){super.onStop();
        if(observing51){
            observing51=false;timer.removeCallbacks(reconnect51);
            try{getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(network51);}catch(RuntimeException ignored){}
        }
        Devices49.visible=false;timer.removeCallbacks(beat49);if(state!=null&&unlocked)Devices49.pulse(this,state,Live47.active?"live":"away",false);if(!picking){unlocked=false;finish();}}
    @Override protected void onDestroy(){social50.shutdown();watcher.shutdownNow();unlocked=false;timer.removeCallbacksAndMessages(null);disposeWeb();super.onDestroy();}
}
