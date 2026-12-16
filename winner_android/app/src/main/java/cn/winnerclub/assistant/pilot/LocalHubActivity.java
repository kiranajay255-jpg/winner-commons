package cn.winnerclub.assistant.pilot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;

import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.*;

/** Local-first entry: opening the app never requires a running LAN host. */
public final class LocalHubActivity extends LocalActivity {
    @Override public void onCreate(Bundle state){super.onCreate(state);if(state!=null)tab=state.getInt("tab",0);else if(getIntent().getBooleanExtra("inbox",false))tab=1;show();}
    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(dark?(color==0xff52666d?0xff9aafaf:color==0xff086e64?0xff72f4cb:color==0xff105c5a?0xffa4ffe3:0xffe0efeb):color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private boolean dark;
    private boolean memberFirst;
    private void switchLayout(){
        getSharedPreferences("desk-style",0).edit().putBoolean("memberFirst",!memberFirst).apply();
        show();
    }
    void refreshTheme(){show();}
    private int index,tab,serial;
    private LinearLayout body,nav;
    private ScrollView scroll;
    private final String[] names={"工作台","消息","资源","我的"};
    private final java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(3);
    private void show(){
        memberFirst=getSharedPreferences("desk-style",0).getBoolean("memberFirst",false);
        dark=getSharedPreferences("desk-style",0).getBoolean("dark",false);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(dark?0xff102628:0xfff0f5f5);
        scroll=new ScrollView(this);
        body=new LinearLayout(this);body.setOrientation(1);body.setPadding(dp(17),dp(18),dp(17),dp(20));
        scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        nav=new LinearLayout(this);nav.setBackgroundColor(dark?0xff19383b:Color.WHITE);nav.setElevation(dp(8));
        nav.setPadding(dp(5),dp(6),dp(5),dp(7));root.addView(nav);
        setContentView(root);page(tab);
    }
    private void page(int selected){
        tab=selected;serial++;index=0;
        if(tab==1 || tab==3)getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        body.removeAllViews();nav.removeAllViews();scroll.scrollTo(0,0);
        for(int i=0;i<names.length;i++){
            final int pos=i;
            LinearLayout item=new LinearLayout(this);item.setOrientation(1);item.setGravity(Gravity.CENTER);
            item.setPadding(0,dp(6),0,dp(5));
            item.setSelected(tab==i);item.setFocusable(true);item.setOnClickListener(v->page(pos));
            int color=tab==i?0xff086e64:0xff52666d;
            if(tab==i){GradientDrawable pill=new GradientDrawable();pill.setColor(dark?0xff255450:0xffdcf3eb);pill.setCornerRadius(dp(18));item.setBackground(pill);}
            item.addView(new NavIcon(this,i,color),new LinearLayout.LayoutParams(dp(24),dp(24)));
            TextView caption=text(names[i],13,color,tab==i);
            caption.setGravity(Gravity.CENTER);caption.setPadding(0,dp(2),0,0);
            item.addView(caption);nav.addView(item,new LinearLayout.LayoutParams(0,-2,1));
        }
        LinearLayout brand=new LinearLayout(this);brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.addView(text(tab==0?"Winner 助手":names[tab],26,0xff122f3d,true),new LinearLayout.LayoutParams(0,-2,1));
        brand.addView(text(android.text.format.DateFormat.format("M 月 d 日",System.currentTimeMillis()).toString(),14,0xff12695f,true));
        body.addView(brand);
        TextView sub=text(new String[]{"青创社   /   今日工作台","已加入的固定群   /   点消息页签刷新","公开资料与个人创作","本机身份与连接设置"}[tab],14,0xff54706f,false);
        sub.setPadding(0,dp(4),0,dp(12));
        if(tab==0){
            LinearLayout mode=new LinearLayout(this);mode.setGravity(Gravity.CENTER_VERTICAL);
            sub.setText(memberFirst?"成员视图  /  今日工作":"管理视图  /  今日工作");
            mode.addView(sub,new LinearLayout.LayoutParams(0,-2,1));
            TextView change=text(memberFirst?"切换到管理视图":"切换到成员视图",14,0xff086e64,true);
            change.setPadding(dp(4),dp(12),dp(4),dp(12));change.setFocusable(true);
            change.setOnClickListener(v->switchLayout());mode.addView(change);body.addView(mode);
        }else body.addView(sub);
        if(tab==0){
            if(memberFirst)card(body,"个人工作空间","我的日程 · 甘特图 · 本周回顾",this::personal);
            else card(body,"本机管理室","问小Win · 运营驾驶舱 · 执行中心",()->launch(ClubActivity.class));
            card(body,"固定群","协作看板 · 任务反馈 · 扫码加入",()->CirclePanel.menu(this));
            LinearLayout quick=new LinearLayout(this);
            quick(quick,"临时协作",this::temporary);
            quick(quick,"电脑配对",()->launch(PairedHostsActivity.class));
            quick(quick,"资源中心",()->launch(LibraryActivity.class));
            body.addView(quick);section(body,"常用工作");
            card(body,"小 Win · 跨群助手","今日优先级 · 离线反馈草稿",()->new MemberAssistant(this,pool).open());
            if(memberFirst)card(body,"本机管理室","需解锁及账号授权",()->launch(ClubActivity.class));
            else card(body,"个人工作空间","项目甘特图 · 七日看板 · 小 Win 周报",this::personal);
            card(body,"小 Win · 本机知识库","文档提取 · 连续追问 · 引用简报",()->startActivity(new Intent(this,LibraryActivity.class).putExtra("ask",true)));
            card(body,"连接局域网平台","积分、商城、论坛与团队管理",()->launch(MainActivity.class));
            card(body,"业务离线工作区","验证设备身份后查看待办与草稿",()->launch(OfflineWorkspaceActivity.class));
        }else if(tab==1){
            LinearLayout actions=new LinearLayout(this);
            quick(actions,"我的待办",this::personal);
            quick(actions,ReminderJob.enabled(this)?"管理提醒":"开启提醒",this::reminders);
            body.addView(actions);
            card(body,"小 Win · 跨群助手","查看各群任务并反馈",()->new MemberAssistant(this,pool).open());inbox();
        }else if(tab==2){
            card(body,"资源中心","收藏 · 标签 · 版本 · 搜正文",()->launch(LibraryActivity.class));
            card(body,"草稿与灵感","本机加密自动保存",()->launch(DraftActivity.class));
            section(body,"休息与专注");
            card(body,"专注与分组","计时、随机分组与积分计算预览",()->offline("tools"));
            card(body,"星灯阵","3 × 3 联动解谜 · 每日一题",()->new StarGrid(this).open());
            card(body,"益智角","原创 24 点与记忆配对",()->offline("games"));
        }else{
            card(body,"首页布局",memberFirst?"成员优先 · 点击换为管理优先":"管理优先 · 点击换为成员优先",this::switchLayout);
            card(body,"工作台外观",dark?"切换浅色 · 同步个人空间":"切换深色 · 同步个人空间",()->{
                getSharedPreferences("desk-style",0).edit().putBoolean("dark",!dark).apply();show();
            });
            card(body,"我的固定群","查看已加入设备、重连或忘记凭证",()->CirclePanel.menu(this));
            try{
                org.json.JSONObject all=CirclePanel.memberships(this);
                for(java.util.Iterator<String> it=all.keys();it.hasNext();){
                    String key=it.next();org.json.JSONObject entry=all.getJSONObject(key);
                    section(body,"群 "+key.substring(0,6)+"  ·  "+entry.optString("role")+"  ·  设备 "+entry.getString("id").substring(0,6));
                }
            }catch(Exception e){section(body,"凭证读取失败，已保留原数据");}
            card(body,"已配对电脑","管理主机与首次信任",()->launch(PairedHostsActivity.class));
            card(body,"数据与使用说明","本机存储、清理与联网范围",this::privacy);
            section(body,"Winner 青创社   ·   0.20.0 试用版");
        }
    }
    private void launch(Class<?> page){startActivity(new Intent(this,page));}
    private void quick(LinearLayout row,String name,Runnable action){
        TextView v=text(name,14,0xff105c5a,true);
        v.setGravity(Gravity.CENTER);v.setPadding(0,dp(16),0,dp(16));
        GradientDrawable bg=new GradientDrawable();bg.setColor(dark?0xff235651:0xffdbefe9);bg.setCornerRadius(dp(14));
        v.setBackground(bg);v.setFocusable(true);v.setOnClickListener(x->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),0,dp(2),0);
        row.addView(v,lp);
    }
    private boolean refreshPending;
    void refreshMessages(){
        refreshPending=tab==1;
        if(hasWindowFocus())refreshIfNeeded();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused)refreshIfNeeded();
    }
    private void refreshIfNeeded(){
        if(refreshPending && tab==1 && circle==null && !isFinishing() && !isDestroyed()){
            refreshPending=false;page(1);
        }
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(intent.getBooleanExtra("inbox",false))page(1);
    }
    private void personal(){new PersonalDesk(this,pool).open();}
    private void reminders(){
        boolean on=ReminderJob.enabled(this);
        new AlertDialog.Builder(this).setTitle("固定群提醒 · "+(on?"已安排":"未开启"))
            .setMessage("开启后，系统会在 Wi-Fi 或有线网络下定期查询已加入群的摘要，提醒新动态、逾期和三天内到期事项。主机须在线，检查间隔由系统调度，重启手机后请重新开启。通知不含标题或正文。")
            .setPositiveButton(on?"关闭提醒":"同意开启",(d,w)->{
                if(on){ReminderJob.disable(this);page(1);return;}
                if(android.os.Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},ReminderJob.REQUEST);
                else schedule();
            }).setNegativeButton("返回",null).show();
    }
    private void schedule(){
        boolean ok=ReminderJob.enable(this);
        Toast.makeText(this,ok?"已安排固定群提醒":"未开启，请检查系统通知权限",Toast.LENGTH_LONG).show();
        page(1);
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(request,permissions,grants);
        if(request==ReminderJob.REQUEST)schedule();
    }
    private void inbox(){
        int generation=serial;
        try{
            org.json.JSONObject all=CirclePanel.memberships(this);
            if(all.length()==0)card(body,"加入固定群","请社长开启固定群后扫码加入",()->CirclePanel.menu(this));
            for(java.util.Iterator<String> it=all.keys();it.hasNext();){
                String key=it.next();org.json.JSONObject device=all.getJSONObject(key);
                LinearLayout slot=new LinearLayout(this);slot.setOrientation(1);body.addView(slot);
                section(slot,"固定群 "+key.substring(0,6)+" · 正在检查…");
                pool.execute(()->{
                    String detail,stamp="";
                    try{
                        org.json.JSONObject info=Circle.exchange(device,new org.json.JSONObject().put("op","inbox"));
                        stamp=info.optString("resourceStamp");
                        long count=Math.max(0,info.getLong("seq")-device.getLong("last"));
                        detail=count+" 条未读  ·  "+info.getInt("total")+" 项未完成";
                        if(!info.optString("stamp").equals(device.optString("seenJobs")) &&
                            (info.optInt("total")>0 || device.has("seenJobs")))detail+="\n任务有更新，打开群内「任务」查看";
                        if(info.optInt("urgent")>0)detail+="\n"+info.optInt("urgent")+" 项逾期或三天内到期";
                        if(!info.optString("identity").isEmpty())detail+="\n绑定成员 · "+info.optString("identity");
                    }catch(Exception e){detail="暂不可达或版本较旧，点此尝试重连";}
                    String result=detail,version=stamp;
                    runOnUiThread(()->{
                        if(serial!=generation || isDestroyed() || isFinishing())return;
                        slot.removeAllViews();
                        card(slot,"固定群 "+key.substring(0,6),result,()->CirclePanel.reconnect(this,device));
                        if(!version.isEmpty())resourceWatch(slot,device.optString("id"),version);
                    });
                });
            }
            body.addView(text("仅查询已加入的群，主机需在线。打开群后更新已读位置。提醒默认为关闭。",14,0xff51676e,false));
        }catch(Exception e){section(body,"无法读取本机凭证");}
    }
    private void resourceWatch(LinearLayout slot,String id,String stamp){
        DraftStore prefs=new DraftStore(this,"resource-watch-v1");
        try{
            String prior=prefs.load(id);
            boolean subscribed=!prior.isEmpty();
            String status=!subscribed?"订阅资源变化":prior.equals(stamp)?"已订阅 · 暂无变化":"资源已变化 · 点上方群卡片查看";
            card(slot,status,"只提醒，不自动下载 · 管理订阅",()->{
                AlertDialog.Builder d=new AlertDialog.Builder(this).setTitle("本群资源订阅")
                    .setMessage("记录本次查询的清单版本。打开消息页时检查变化，系统通知需另行开启提醒。分享撤回和主机重启也可能引起变化。")
                    .setPositiveButton(subscribed?"标记本次已读":"订阅",(x,y)->{
                        try{prefs.save(id,stamp);page(1);}catch(Exception e){section(slot,"订阅保存失败");}
                    }).setNegativeButton("返回",null);
                if(subscribed)d.setNeutralButton("取消订阅",(x,y)->{
                    try{prefs.remove(id);page(1);}catch(Exception e){section(slot,"取消失败");}
                });
                d.show();
            });
        }catch(Exception e){section(slot,"无法读取订阅");}
    }
    @Override public void onBackPressed(){if(tab!=0)page(0);else super.onBackPressed();}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putInt("tab",tab);}
    @Override protected void onDestroy(){serial++;pool.shutdownNow();super.onDestroy();}
    private void temporary(){
        new AlertDialog.Builder(this).setTitle("加入附近的手机")
            .setMessage("与社长连接同一 Wi-Fi，并当面核对连接码。无需导入社团数据库。")
            .setPositiveButton("扫码",(a,b)->startActivityForResult(new Intent(this,ScanActivity.class)
                    .putExtra("prefix",RoomLink.PREFIX),90))
            .setNeutralButton("输入邀请码",(a,b)->{
                EditText code=new EditText(this);
                code.setSaveEnabled(false); code.setHint("winnerroom://join/…");
                code.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
                new AlertDialog.Builder(this).setTitle("仅输入可信社长提供的一次性邀请").setView(code)
                    .setPositiveButton("加入",(x,y)->joinRoom(code.getText().toString().trim()))
                    .setNegativeButton("取消",null).show();
            }).setNegativeButton("取消",null).show();
    }

    private void joinRoom(String value){
        try {
            String[] info=RoomLink.parse(value);
            room=new RoomPanel(this,null);
            room.join(info);
        }catch(Exception e){Toast.makeText(this,"请使用有效的内网协作室邀请码",Toast.LENGTH_LONG).show();}
    }

    @Override protected void onActivityResult(int code,int result,Intent intent){
        super.onActivityResult(code,result,intent);
        if(code==95 && result==RESULT_OK && intent!=null)CirclePanel.confirm(this,intent.getStringExtra("qr"));
        if(code==90 && result==RESULT_OK && intent!=null)joinRoom(intent.getStringExtra("qr"));
    }

    private void section(LinearLayout body, String title) {
        TextView heading = text(title,16,0xff164b49,true);
        heading.setPadding(dp(3),dp(9),0,dp(10));
        body.addView(heading);
    }

    private void card(LinearLayout body,String title,String detail,Runnable action) {
        int position = index++;
        boolean hero = position == 0 && tab!=1;
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(dp(14),dp(hero ? 20 : 13),dp(14),dp(hero ? 20 : 13));
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                hero ? (memberFirst?new int[]{0xff25345d,0xff375e92}:new int[]{0xff133c49,0xff11766a}) : dark?new int[]{0xff1b3d40,0xff1b393e}:new int[]{Color.WHITE,Color.WHITE});
        background.setCornerRadius(dp(19));
        tile.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x25119080),background,null));
        tile.setOnClickListener(v -> action.run());
        tile.setFocusable(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,-2);
        params.bottomMargin = dp(10);
        body.addView(tile,params);
        String[] art = {"create.jpg","technology.jpg","team.jpg","culture.jpg","sustainable.jpg"};
        if (position < art.length) {
            try (java.io.InputStream stream = getAssets().open("art/" + art[position])) {
                ImageView image = new ImageView(this);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                image.setImageBitmap(BitmapFactory.decodeStream(stream));
                GradientDrawable shape = new GradientDrawable();
                shape.setCornerRadius(dp(13));
                shape.setColor(Color.WHITE);
                image.setBackground(shape);
                image.setClipToOutline(true);
                int width = dp(hero ? 82 : 54);
                tile.addView(image,new LinearLayout.LayoutParams(width,width));
            } catch (java.io.IOException ignored) {}
        } else {
            String symbol;
            switch(title){
                case "资源中心": symbol="▤";break;
                case "草稿与灵感": symbol="✎";break;
                case "益智角": symbol="✧";break;
                case "专注与分组": symbol="◷";break;
                default: symbol="ⓘ";
            }
            TextView icon = text(symbol,25,0xff12685e,true);
            icon.setGravity(Gravity.CENTER);
            tile.addView(icon,new LinearLayout.LayoutParams(dp(54),dp(54)));
        }
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setPadding(dp(13),0,dp(6),0);
        copy.addView(text(title,hero ? 21 : 17,hero ? Color.WHITE : 0xff163e43,true));
        TextView note = text(detail,13,hero ? 0xffc9f4e9 : 0xff57716f,false);
        note.setPadding(0,dp(5),0,0);
        copy.addView(note);
        tile.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        tile.addView(text("›",25,hero ? Color.WHITE : 0xff63958b,false));
    }

    private void offline(String section){startActivity(new Intent(this,OfflineActivity.class).putExtra("section",section));}
    private void privacy(){new AlertDialog.Builder(this).setTitle("本机数据与范围")
        .setMessage("公开资料与游戏进度仅保存在本机；草稿使用设备密钥加密。系统/应用卸载或清除数据后，密钥无法恢复，请自行导出允许保留的内容。\n\n本机管理室单独加密，清理草稿不会删除管理库。请妥善保管口令，勿向普通成员分发整库。勾选赛事核对后将访问赛事官网。平台仍使用原主机账号、HTTPS证书与权限。已另存/分享的文件无法由服务器远程撤回。\n\n清理草稿不会删除主机记录，清理资料不会撤回已分享的副本。")
        .setNegativeButton("关闭",null).setNeutralButton("清理全部本机草稿和业务快照",(d,w)->new AlertDialog.Builder(this).setMessage("确定清除本机个人、表单草稿及业务离线快照？不影响已配对电脑。")
            .setNegativeButton("保留",null).setPositiveButton("清除",(a,b)->{new DraftStore(this).clear();Toast.makeText(this,"本机草稿已清除",Toast.LENGTH_SHORT).show();}).show()).show();}
}
