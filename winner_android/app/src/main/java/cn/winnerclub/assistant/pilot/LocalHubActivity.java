package cn.winnerclub.assistant.pilot;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;

import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.*;

/** Local-first entry: opening the app never requires a running LAN host. */
public final class LocalHubActivity extends LocalActivity {
    private WorkspaceJob.Watch watcher;
    @Override protected void onStart(){
        super.onStart();watcher=new WorkspaceJob.Watch(this);watcher.start();
    }
    @Override protected void onStop(){
        if(watcher!=null)watcher.stop();super.onStop();
    }
    @Override public void onCreate(Bundle state){super.onCreate(state);CloudJob.restoreJob(this);if(state!=null)tab=state.getInt("tab",0);else if(getIntent().getBooleanExtra("inbox",false))tab=1;show();}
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

    private boolean classic;
    private final int[] offsets=new int[4];
    private android.content.SharedPreferences style(){return getSharedPreferences("desk-style",0);}
    private int accent(){return dark?0xff9cebd7:0xff086a5b;}
    private GradientDrawable panel(int color,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));if(radius>=18)bg.setStroke(1,dark?0x385cd2ba:0x20075661);return bg;
    }
    private TextView type(String s,int size,boolean bold,int color){
        TextView v=text(s,size,color,bold);v.setTextColor(color);return v;
    }
    private TextView link(String title,Runnable run){
        TextView v=type(title,15,true,accent());
        v.setGravity(Gravity.CENTER);v.setMinHeight(dp(48));v.setMinWidth(dp(48));
        v.setPadding(dp(6),0,dp(6),0);v.setFocusable(true);v.setOnClickListener(x->run.run());return v;
    }
    private LinearLayout line(String key,String heading,String sub,Runnable callback){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));row.setPadding(dp(16),dp(13),dp(16),dp(13));
        if(android.animation.ValueAnimator.areAnimatorsEnabled()){
            row.setOnTouchListener((v,event)->{
                boolean down=event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN;
                if(event.getActionMasked()!=android.view.MotionEvent.ACTION_MOVE)
                    v.animate().scaleX(down?.985f:1f).scaleY(down?.985f:1f).setDuration(down?80:150).start();
                return false;
            });
        }
        LinearLayout col=new LinearLayout(this);col.setOrientation(1);
        col.addView(text(heading,16,0xff152e32,false));
        if(!sub.isEmpty()){
            TextView caption=text(sub,13,0xff52666d,false);caption.setPadding(0,dp(3),0,0);
            col.addView(caption);
        }
        row.addView(col,new LinearLayout.LayoutParams(0,-2,1));
        row.addView(type("›",24,false,accent()));
        row.setClickable(true);row.setFocusable(true);row.setContentDescription(heading+"，"+sub);
        row.setOnClickListener(x->callback.run());
        row.setOnLongClickListener(v->{
            AlertDialog preview=new AlertDialog.Builder(this).setTitle(heading).setMessage(sub)
                .setNegativeButton("返回",null).setPositiveButton("打开",(d,n)->v.performClick()).create();
            preview.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            preview.show();return true;
        });
        return row;
    }
    private LinearLayout group(LinearLayout parent){
        LinearLayout list=new LinearLayout(this);list.setOrientation(1);
        list.setBackground(panel(dark?0xff193638:Color.WHITE,18));
        list.setClipToOutline(true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(4),0,dp(11));parent.addView(list,lp);
        return list;
    }
    private void append(LinearLayout list,String key,Runnable before){
        String[] e=HomeIndex.get(key);
        if(list.getChildCount()>0){
            android.view.View divider=new android.view.View(this);
            divider.setBackgroundColor(dark?0xff284444:0xffe6eeeb);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,1);lp.leftMargin=dp(15);list.addView(divider,lp);
        }
        String sub=e[2];
        if(key.equals("theme"))sub="壁纸 · 配色 · 名言 · 节日惊喜";
        if(key.equals("layout"))sub=memberFirst?"个人优先 · 切换为管理优先":"管理优先 · 切换为个人优先";
        if(key.equals("notify"))sub=ReminderJob.enabled(this)?"已启用 · 管理提醒":"默认关闭 · 按需开启";
        list.addView(line(key,e[1],sub,()->{before.run();route(key);}));
    }
    private void rows(String... keys){
        LinearLayout list=group(body);
        for(String key:keys)append(list,key,()->{});
    }
    private void choose(String title,boolean search,String... keys){
        android.app.Dialog dialog=new android.app.Dialog(this,dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        android.view.Window window=dialog.getWindow();
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        LinearLayout sheet=new LinearLayout(this);sheet.setOrientation(1);
        sheet.setPadding(dp(18),dp(14),dp(18),dp(22));
        sheet.setBackground(panel(dark?0xff102628:0xfff1f5f4,24));
        LinearLayout head=new LinearLayout(this);head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(title,21,0xff173338,true),new LinearLayout.LayoutParams(0,-2,1));
        head.addView(link("关闭",dialog::dismiss));sheet.addView(head);
        EditText query=new EditText(dialog.getContext());query.setSingleLine(true);query.setHint("搜索旧名称，如甘特图、电脑配对");
        query.setTextSize(15);query.setSaveEnabled(false);query.setMinHeight(dp(50));
        if(search){
            sheet.addView(query);
            LinearLayout shortcuts=new LinearLayout(this);
            String[] labels={"简报","任务台","收件","协作"};
            String[] desks={"brief","tasks","center","peers"};
            for(int i=0;i<4;i++){
                int n=i;
                shortcuts.addView(link(labels[i],()->{dialog.dismiss();openDesk(desks[n]);}),new LinearLayout.LayoutParams(0,-2,1));
            }
            sheet.addView(shortcuts);
        }
        ScrollView pane=new ScrollView(this);LinearLayout column=new LinearLayout(this);column.setOrientation(1);
        pane.addView(column);sheet.addView(pane,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout list=group(column);
        Runnable update=()->{
            list.removeAllViews();
            if(search){
                for(String[] e:HomeIndex.ITEMS)if(!e[0].equals("all") && HomeIndex.matches(e,query.getText().toString()))append(list,e[0],dialog::dismiss);
                String term=query.getText().toString().trim();
                if(!term.isEmpty())list.addView(line("space","搜索个人工作空间","课程、笔记、资料、卡片和计划",()->{
                    dialog.dismiss();startActivity(new Intent(this,CampusActivity.class).putExtra("personalSearch",term.substring(0,Math.min(128,term.length()))));
                }));
                if(!term.isEmpty())list.addView(line("club","在管理库内查找","登录后继续搜索功能和快捷操作",()->{
                    dialog.dismiss();
                    startActivity(new Intent(this,ClubActivity.class).putExtra("deskDark",dark)
                            .putExtra("lookup",term.substring(0,Math.min(128,term.length()))));
                }));
            }else for(String k:keys)append(list,k,dialog::dismiss);
            pane.scrollTo(0,0);
        };
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable s){update.run();}
        });
        update.run();dialog.setContentView(sheet);dialog.show();
        window.setLayout(-1,Math.min((int)(getResources().getDisplayMetrics().heightPixels*.83),
                search?dp(740):dp(115+keys.length*88)));
    }
    private void layoutToggle(){
        style().edit().putBoolean("classic",!classic).apply();
        java.util.Arrays.fill(offsets,0);tab=0;show();
    }
    private FocusPanel personalFocus;
    private void route(String key){
        if(java.util.Arrays.asList("plan","week","gantt","report","library","draft","groups","tools","stars","games","club").contains(key))
            style().edit().putString("recent",key).apply();
        switch(key){
            case "all":choose("全部功能",true);break;
            case "devices":choose("设备与同步",false,"host","wire","trust","lan","offline");break;
            case "ask":choose("问小 Win · 选择来源",false,"space","member","know","smart");break;
            case "member":new MemberAssistant(this,pool).open();break;
            case "know":startActivity(new Intent(this,LibraryActivity.class).putExtra("ask",true));break;
            case "groups":CirclePanel.menu(this);break;
            case "temp":temporary();break;
            case "space":startActivity(new Intent(this,CampusActivity.class).putExtra("personalSearch",""));break;
            case "study":case "campus":case "match":case "notes":case "minutes":
                startActivity(new Intent(this,CampusActivity.class).putExtra("tab",java.util.Arrays.asList("campus","match","notes","minutes","study").indexOf(key)));break;
            case "focus":
                if(personalFocus!=null)personalFocus.dismiss();
                personalFocus=new FocusPanel(this,dark,"personal",null);
                personalFocus.onClose=()->{if(!isFinishing()&&!isDestroyed()&&momentRefresh!=null&&!pool.isShutdown())momentRefresh.run();};
                personalFocus.show();break;
            case "plan":personal();break;
            case "week":case "gantt":case "report":case "add":new PersonalDesk(this,pool).open(key);break;
            case "library":launch(LibraryActivity.class);break;
            case "draft":launch(DraftActivity.class);break;
            case "host":launch(PairedHostsActivity.class);break;
            case "offline":launch(OfflineWorkspaceActivity.class);break;
            case "lan":launch(MainActivity.class);break;
            case "stars":new StarGrid(this).open();break;
            case "games":case "tools":offline(key);break;
            case "privacy":privacy();break;
            case "notify":reminders();break;
            case "theme":appearance().settings();break;
            case "layout":switchLayout();break;
            case "classic":layoutToggle();break;
            case "club":launch(ClubActivity.class);break;
            case "wire":case "trust":case "smart":case "projects":case "competitions":case "community":case "governance":case "todos":
                startActivity(new Intent(this,ClubActivity.class).putExtra("deskDark",dark).putExtra("destination",key));break;
        }
    }
    private void focusCard(){
        FrameLayout tile=new FrameLayout(this);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff142e50,0xff096f70,0xff138373});
        bg.setCornerRadius(dp(22));tile.setBackground(bg);tile.setClipToOutline(true);
        tile.addView(new DawnView(this),new FrameLayout.LayoutParams(-1,-1));
        LinearLayout copy=new LinearLayout(this);copy.setOrientation(1);copy.setPadding(dp(19),dp(18),dp(18),dp(17));
        TextView clue=type(memberFirst?"个人日程  ·  本机":"社团管理  ·  需解锁",13,false,0xffd3f5ea);
        copy.addView(clue);
        TextView heading=type(memberFirst?"安排今天的计划":"查看团队进展",21,true,Color.WHITE);
        heading.setPadding(0,dp(8),dp(74),dp(16));copy.addView(heading);
        TextView button=type(memberFirst?"查看待办  ›":"进入管理室  ›",15,true,0xff075b4d);
        button.setGravity(Gravity.CENTER);button.setPadding(dp(16),0,dp(16),0);button.setMinHeight(dp(48));
        button.setBackground(panel(Color.WHITE,26));copy.addView(button,new LinearLayout.LayoutParams(-2,-2));
        tile.addView(copy);tile.setFocusable(true);
        tile.setOnClickListener(v->route(memberFirst?"plan":"club"));
        body.addView(tile,new LinearLayout.LayoutParams(-1,-2));
        if(memberFirst){
            int generation=serial;
            pool.execute(()->{
                try{
                    String raw=new DraftStore(this,"personal-plan-v1").load("list");
                    org.json.JSONArray plans=raw.isEmpty()?new org.json.JSONArray():new org.json.JSONArray(raw);
                    String day=java.time.LocalDate.now().toString();
                    int due=0,late=0;
                    for(int i=0;i<plans.length();i++){
                        org.json.JSONObject plan=plans.getJSONObject(i);
                        if(plan.optBoolean("done"))continue;
                        String date=plan.optString("due");
                        if(day.equals(date))due++;else if(!date.isEmpty()&&date.compareTo(day)<0)late++;
                    }
                    String label=late>0?late+" 项计划已逾期":due>0?"今天到期 "+due+" 项":"安排今天的计划";
                    runOnUiThread(()->{if(generation==serial&&!isDestroyed())heading.setText(label);});
                }catch(Exception ignored){}
            });
        }
    }
    private static final String[] MOTTO={
        "Well done is better than well said.  — Franklin",
        "He that can have patience, can have what he will.  — Franklin",
        "The masterpiece of man is to live to the purpose.  — Franklin",
        "千里之行，始于足下。  ·  老子","学而时习之，不亦说乎？  ·  论语",
        "锲而不舍，金石可镂。  ·  荀子","知之为知之，不知为不知，是知也。  ·  论语",
        "不积跬步，无以至千里。  ·  荀子","把今天能验证的那一步，做完。",
        "There must be a beginning of every great matter, but the continuing into the end until it be thoroughly finished yields the true glory."
    };
    private Canvas53 canvas;
    private Canvas53 appearance(){
        if(canvas==null)canvas=new Canvas53(this,pool,MOTTO,this::show,this::editHome,()->route("draft"),()->route("campus"));
        return canvas;
    }
    @Override protected void onPause(){if(canvas!=null)canvas.pause();super.onPause();}
    private TextView pulse;
    @Override protected void onResume(){
        super.onResume();appearance().resume();
        CloudJob.restoreJob(this);
        if(momentRefresh!=null)momentRefresh.run();
        PersonalSnapshots.schedule(this);
        if(!pool.isShutdown())pool.execute(()->{
            DeskWidget.refresh(this);
            String b=DeskWidget.brief(this);
            runOnUiThread(()->{if(pulse!=null)pulse.setText("小 Win  /  "+b);});
            WorkspaceJob.wake(getApplicationContext());
        });
    }
    private void dailyPanel(){
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(panel(dark?0xff173444:0xffe3f3f1,20));box.setPadding(dp(14),dp(10),dp(14),dp(10));

        pulse=link("打开今日简报",()->startActivity(new Intent(this,CampusActivity.class).putExtra("desk","brief")));
        box.addView(pulse);
        TextView toggle=link(style().getBoolean("counts",false)?"隐藏桌面统计":"在桌面显示统计",()->{
            boolean next=!style().getBoolean("counts",false);
            style().edit().putBoolean("counts",next).apply();
            pool.execute(()->DeskWidget.refresh(this));page(0);
        });
        box.addView(toggle);body.addView(box);
        TextView target=pulse;
        pool.execute(()->{String b=DeskWidget.brief(this);runOnUiThread(()->target.setText("小 Win  /  "+b));});
    }
    private static final String[] BLOCKS={"今日主卡","快捷操作","每日简报","成长档案","工作清单","问小 Win","最近使用","番茄航班"};
    private String homeOrder(){
        int layout=style().getInt("deck",0);
        return style().getString("blocks38",layout==1?"0132456":layout==2?"013456":"0123456");
    }
    private void drawBlock(char id){
        switch(id){
        case '0':focusCard();break;
        case '1':{
            LinearLayout quick=new LinearLayout(this);
            quick.setBackground(panel(dark?0xff173a42:0xffe4f2f4,18));
            String[] shortcuts={"课表","小 Win","同步","备份"};
            for(int i=0;i<shortcuts.length;i++){
                final int index=i;
                TextView item=link(shortcuts[i],()->startActivity(DeskWidget.open(this,index)));
                item.setContentDescription("打开"+shortcuts[i]);
                quick.addView(item,new LinearLayout.LayoutParams(0,-2,1));
            }
            body.addView(quick);break;
        }
        case '2':dailyPanel();break;
        case '3':
            body.addView(line("study","成长档案","年度足迹 · 飞行护照 · 项目贡献",
                ()->startActivity(new Intent(this,CampusActivity.class).putExtra("desk","growth"))));
            break;
        case '4':
            section(body,memberFirst?"今天的安排":"常用管理");
            if(memberFirst)rows("campus","study","focus","add","week");else rows("campus","study","focus","todos","projects");
            break;
        case '5':{
            LinearLayout ask=line("ask","问小 Win","个人文档、群任务或管理库",()->route("ask"));
            ask.setBackground(panel(dark?0xff19463f:0xffdaf3eb,16));body.addView(ask);
            break;
        }
        case '6':{
            String last=style().getString("recent","");
            section(body,last.isEmpty()?"快捷入口":"最近使用");
            String alternate=memberFirst?"club":"plan";
            if(last.isEmpty()||last.equals(alternate))rows(alternate,"devices");else rows(last,alternate);
            break;
        }
        case '7':body.addView(line("focus","番茄航班","开启一次专注飞行",()->route("focus")));break;
        }
    }
    private void editHome(){
        StringBuilder order=new StringBuilder(homeOrder());
        final Object dragSession=new Object();
        int[] source={-1};
        LinearLayout list=new LinearLayout(this);list.setOrientation(1);
        ScrollView scroll=new ScrollView(this);scroll.addView(list);
        Runnable refresh=new Runnable(){
            public void run(){
                list.removeAllViews();
                String all=order.toString();
                for(int i=0;i<BLOCKS.length;i++)if(all.indexOf('0'+i)<0)all+=(char)('0'+i);
                for(int i=0;i<all.length();i++){
                    char code=all.charAt(i);int at=order.indexOf(String.valueOf(code));
                    LinearLayout row=new LinearLayout(LocalHubActivity.this);row.setGravity(Gravity.CENTER_VERTICAL);
                    if(at>=0){
                        TextView grip=link("☰",()->Toast.makeText(LocalHubActivity.this,"长按后拖至目标组件",Toast.LENGTH_SHORT).show());
                        grip.setContentDescription("拖动"+BLOCKS[code-'0']);
                        grip.setGravity(Gravity.CENTER);
                        grip.setOnLongClickListener(v->{
                            source[0]=at;
                            return v.startDragAndDrop(android.content.ClipData.newPlainText("block",""),
                                new android.view.View.DragShadowBuilder(row),dragSession,0);
                        });
                        row.addView(grip,new LinearLayout.LayoutParams(dp(44),dp(50)));
                        row.setOnDragListener((v,e)->{
                            if(e.getLocalState()!=dragSession)return false;
                            switch(e.getAction()){
                                case android.view.DragEvent.ACTION_DRAG_ENTERED:v.setBackgroundColor(0x3925a991);break;
                                case android.view.DragEvent.ACTION_DRAG_LOCATION:
                                    int[] pos=new int[2],top=new int[2];
                                    v.getLocationOnScreen(pos);scroll.getLocationOnScreen(top);
                                    int y=pos[1]-top[1]+(int)e.getY();
                                    if(y<dp(40))scroll.scrollBy(0,-dp(5));
                                    if(y>scroll.getHeight()-dp(40))scroll.scrollBy(0,dp(5));
                                    break;
                                case android.view.DragEvent.ACTION_DROP:
                                    int from=source[0];
                                    if(from>=0&&from<order.length()&&from!=at){
                                        char moved=order.charAt(from);
                                        order.deleteCharAt(from);order.insert(at,moved);
                                        list.post(this);
                                    }
                                    break;
                                case android.view.DragEvent.ACTION_DRAG_EXITED:
                                case android.view.DragEvent.ACTION_DRAG_ENDED:v.setBackgroundColor(Color.TRANSPARENT);break;
                            }
                            return true;
                        });
                    }
                    CheckBox check=new CheckBox(LocalHubActivity.this);
                    check.setText(BLOCKS[code-'0']);check.setChecked(at>=0);
                    check.setOnClickListener(v->{if(at<0)order.append(code);else order.deleteCharAt(at);run();});
                    row.addView(check,new LinearLayout.LayoutParams(0,-2,1));
                    for(int delta:new int[]{-1,1}){
                        Button move=new Button(LocalHubActivity.this);
                        move.setText(delta<0?"↑":"↓");move.setContentDescription((delta<0?"上移":"下移")+check.getText());
                        move.setEnabled(at>=0&&at+delta>=0&&at+delta<order.length());
                        move.setOnClickListener(v->{order.deleteCharAt(at);order.insert(at+delta,code);run();});
                        row.addView(move,new LinearLayout.LayoutParams(dp(52),dp(48)));
                    }
                    list.addView(row);
                }
            }
        };
        refresh.run();
        AlertDialog d=new AlertDialog.Builder(this).setTitle("首页组件 · 长按 ☰ 拖动").setView(scroll)
            .setNegativeButton("取消",null).setNeutralButton("预设",null).setPositiveButton("保存",null).show();
        d.getButton(-1).setOnClickListener(v->{
            if(order.length()==0){Toast.makeText(this,"请保留至少一个组件",Toast.LENGTH_SHORT).show();return;}
            style().edit().putString("blocks38",order.toString()).putBoolean("simple41",false).apply();d.dismiss();page(0);
        });
        d.getButton(-3).setOnClickListener(v->new AlertDialog.Builder(this).setTitle("选择首页预设")
            .setItems(new String[]{"今日优先","成长优先","精简卡片","专注学习"},(popup,n)->{
                order.setLength(0);order.append(new String[]{"0123456","0132456","013456","71235"}[n]);refresh.run();
            }).show());
    }
    private android.graphics.drawable.Drawable shortcutIcon(int icon){
        int tint=accent();
        android.graphics.drawable.Drawable glyph=new android.graphics.drawable.Drawable(){
            final android.graphics.Paint pen=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            public void draw(android.graphics.Canvas c){
                c.save();c.translate(getBounds().left,getBounds().top);c.scale(getBounds().width()/24f,getBounds().height()/24f);
                pen.setStyle(android.graphics.Paint.Style.STROKE);pen.setColor(tint);pen.setStrokeWidth(1.7f);
                pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);pen.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                if(icon==0){
                    android.graphics.Path path=new android.graphics.Path();
                    path.moveTo(3,11);path.lineTo(21,3);path.lineTo(13,21);path.lineTo(10,14);path.close();
                    c.drawPath(path,pen);c.drawLine(10,14,20,4,pen);
                }else if(icon==1){
                    c.drawRoundRect(3,5,21,21,4,4,pen);c.drawLine(4,10,20,10,pen);
                    c.drawLine(8,3,8,7,pen);c.drawLine(16,3,16,7,pen);c.drawLine(8,15,12,15,pen);
                }else if(icon==2){
                    android.graphics.Path star=new android.graphics.Path();
                    star.moveTo(10,4);star.quadTo(11,11,18,12);star.quadTo(11,13,10,20);
                    star.quadTo(9,13,2,12);star.quadTo(9,11,10,4);c.drawPath(star,pen);
                    c.drawLine(18,2,18,7,pen);c.drawLine(15.5f,4.5f,20.5f,4.5f,pen);
                }else{
                    c.drawRoundRect(2,4,15,16,2,2,pen);c.drawLine(6,20,11,20,pen);
                    c.drawRoundRect(17,9,22,21,1,1,pen);
                }
                c.restore();
            }
            public void setAlpha(int a){pen.setAlpha(a);}
            public void setColorFilter(android.graphics.ColorFilter f){pen.setColorFilter(f);}
            public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
        };
        glyph.setBounds(0,0,dp(24),dp(24));return glyph;
    }
    private Runnable momentRefresh;
    private int pickMoment(int fallback){
        try{
            String flight=new DraftStore(this,"focus-v1").load("focus-v1:personal");
            if(!flight.isEmpty()&&new org.json.JSONObject(flight).optJSONObject("run")!=null)return 6;
            String today=java.time.LocalDate.now().toString();
            String raw=new DraftStore(this,"personal-plan-v1").load("list");
            org.json.JSONArray plans=new org.json.JSONArray(raw.isEmpty()?"[]":raw);
            boolean dueToday=false;
            for(int i=0;i<plans.length();i++){
                org.json.JSONObject x=plans.getJSONObject(i);
                if(x.optBoolean("done"))continue;
                String due=x.optString("due");
                if(!due.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))continue;
                if(due.compareTo(today)<0)return 11;
                if(due.equals(today))dueToday=true;
            }
            if(dueToday)return 7;
            synchronized(WorkspaceArchive.class){
                DraftStore inbox=WorkspaceJob.inbox(this);
                for(int i=0;i<3;i++)if(!inbox.load(WorkspaceJob.slot(i)).isEmpty())return 8;
            }
            String rawBook=new DraftStore(this,"campus-v1").load("book");
            if(!rawBook.isEmpty()){
                org.json.JSONObject b=new org.json.JSONObject(rawBook);
                org.json.JSONArray missions=b.optJSONArray("missions"),cards=b.optJSONArray("cards");
                for(int i=0;missions!=null&&i<missions.length();i++){
                    org.json.JSONObject x=missions.getJSONObject(i);
                    if(x.optLong("alarm",Long.MAX_VALUE)<=System.currentTimeMillis()&&MissionJob.pending(b,x.optString("id"))!=null)return 9;
                }
                for(int i=0;cards!=null&&i<cards.length();i++)
                    if(cards.getJSONObject(i).optString("due","9999").compareTo(today)<=0)return 10;
            }
        }catch(Exception ignored){}
        int hour=java.time.LocalTime.now().getHour();
        return hour<9?4:hour>=21?1:fallback;
    }
    private void showMoment(FrameLayout slot,int index){
        String[] hints={"开始一段飞行","看见自己的足迹","把想法拆成行动","找一段空闲时间","回顾今日安排","整理学习卡片",
            "回到航班","看看待办","核对设备收件","查看任务接力","复习到期卡片","重新安排逾期事项"};
        String[] captions={"选一个目的地，留一点安静时间","在地球上回看最近的航程","用模板开启一次任务接力","对照日程，约个合适的时间","查看计划与复习进度","从一张问题卡开始",
            "有一段计时尚未结算","今天还有未完成的计划","有来自已配对设备的变化","预约时间已到，查看执行情况","优先回忆最近学过的内容","有计划已过期，先处理或调整日期"};
        String[] keys={"focus","growth","tasks","match","brief","study","focus","plan","peers","center","study","plan"};
        LinearLayout tile=line("study",hints[index],captions[index],()->{
            if(index==1||index==2||index==4||index==8||index==9)openDesk(keys[index]);
            else route(keys[index]);
        });
        tile.setBackground(panel(dark?0xff1e4043:0xffe2f1ef,20));
        slot.removeAllViews();slot.addView(tile);appear(tile);
    }
    private boolean expanded;
    private void openDesk(String key){
        startActivity(new Intent(this,CampusActivity.class).putExtra("desk",key));
    }
    private void simpleDay(String order){
        if(order.contains("0"))focusCard();
        LinearLayout bar=new LinearLayout(this);
        bar.setPadding(dp(4),dp(6),dp(4),dp(6));
        bar.setBackground(panel(dark?0xff193638:Color.WHITE,20));
        String[] labels={"专注","课表","小 Win","设备"};
        for(int i=0;i<labels.length;i++){
            int n=i;
            TextView v=link(labels[i],()->{
                if(n==3)openDesk("peers");else route(new String[]{"focus","campus","space"}[n]);
            });
            v.setCompoundDrawables(null,shortcutIcon(i),null,null);
            v.setCompoundDrawablePadding(dp(6));v.setPadding(dp(2),dp(9),dp(2),dp(9));
            bar.addView(v,new LinearLayout.LayoutParams(0,-2,1));
        }
        LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(-1,-2);
        box.topMargin=dp(10);body.addView(bar,box);
        section(body,"此刻");
        FrameLayout slot=new FrameLayout(this);
        body.addView(slot);
        int initial=(java.time.LocalDate.now().getDayOfYear()+style().getInt("explore41",0))%6;
        int[] index={initial};
        Runnable refresh=()->{
            int generation=serial;
            pool.execute(()->{
                int candidate=pickMoment(initial);
                runOnUiThread(()->{
                    if(generation!=serial||!slot.isAttachedToWindow()||slot.getTag()!=null)return;
                    index[0]=candidate;showMoment(slot,candidate);
                });
            });
        };
        showMoment(slot,initial);slot.post(refresh);
        momentRefresh=refresh;
        LinearLayout options=new LinearLayout(this);
        TextView next=link("换一个",()->{
            slot.setTag(Boolean.TRUE);
            index[0]=(index[0]+1)%6;
            showMoment(slot,index[0]);
        });
        options.addView(next,new LinearLayout.LayoutParams(0,-2,1));
        String day=java.time.LocalDate.now().toString();
        boolean muted=day.equals(style().getString("quiet43",""));
        slot.setVisibility(muted?View.GONE:View.VISIBLE);next.setVisibility(muted?View.GONE:View.VISIBLE);
        TextView hide=link(muted?"恢复建议":"今天收起",()->{});
        hide.setOnClickListener(v->{
            boolean folded=slot.getVisibility()==View.VISIBLE;
            style().edit().putString("quiet43",folded?day:"").apply();
            slot.setVisibility(folded?View.GONE:View.VISIBLE);next.setVisibility(folded?View.GONE:View.VISIBLE);
            hide.setText(folded?"恢复建议":"今天收起");
            if(!folded){slot.setTag(null);refresh.run();}
        });
        options.addView(hide,new LinearLayout.LayoutParams(0,-2,1));
        options.addView(link("全部组件  ↓",()->{expanded=true;page(0);}),new LinearLayout.LayoutParams(0,-2,1));
        body.addView(options);

    }
    private void appear(android.view.View v){
        if(!android.animation.ValueAnimator.areAnimatorsEnabled())return;
        v.setTranslationY(dp(7));v.setAlpha(.72f);
        v.animate().translationY(0).alpha(1).setDuration(250)
            .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }
    private void modernPage(){
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        TextView identity=link(memberFirst?"个人优先  ⌄":"管理优先  ⌄",()->choose("首页偏好与空间",false,"layout","plan","club"));
        identity.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(identity,new LinearLayout.LayoutParams(0,-2,1));
        if(tab==0)top.addView(link("云端",()->launch(CloudDesk.class)));
        top.addView(link("消息",()->openDesk("center")));
        top.addView(link("搜索",()->route("all")));
        top.addView(link("更多",()->choose("快捷操作",false,"add","devices","theme","classic")));
        body.addView(top);
        body.addView(text(HomeIndex.TABS[tab],31,0xff142e31,true));
        String detail=new String[]{java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("M 月 d 日  EEEE",java.util.Locale.CHINA)),"群消息与团队工作","文件、知识与创作","账号、设备与偏好"}[tab];
        TextView sub=text(detail,14,0xff52666d,false);sub.setPadding(0,dp(2),0,dp(13));body.addView(sub);
        if(tab==0){
            body.addView(link("＋ 一句话收集    ·    今日重点",()->openDesk("capture")));
            appearance().add(body);
            String order=homeOrder();
            boolean simple=style().getBoolean("simple41",memberFirst&&!style().contains("blocks38")&&!style().contains("deck"));
            if(simple&&!expanded)simpleDay(order);
            else{
                if(simple)body.addView(link("收起组件",()->{expanded=false;page(0);}));
                for(int n=0;n<order.length();n++)drawBlock(order.charAt(n));
            }
            if(!simple||expanded)body.addView(link(simple?"始终展示全部组件":"切换轻简首页",()->{
                style().edit().putBoolean("simple41",!simple).apply();expanded=false;page(0);
            }));
            if(!simple||expanded)body.addView(link("自定义首页 · "+order.length()+" 个组件",this::editHome));
        }else if(tab==1){
            card(body,"云工作区","原生论坛与群聊 · 学习资源 · 设备状态",()->launch(CloudDesk.class));
            rows("match","minutes","groups","temp","community");
            section(body,"团队工作");rows("projects","competitions","governance");
            section(body,"消息");rows("notify");inbox();
        }else if(tab==2){
            rows("space","study","notes","minutes","know","library","draft");
            section(body,"离线资料");rows("offline");
        }else{
            card(body,"云工作区","账号、后台同步与附件",()->launch(CloudDesk.class));
            rows("devices","club","all");
            section(body,"偏好与隐私");rows("layout","theme","notify","privacy");
            section(body,"工具与休息");rows("tools","stars","games");
            try{
                org.json.JSONObject all=CirclePanel.memberships(this);
                for(java.util.Iterator<String> it=all.keys();it.hasNext();){
                    String key=it.next();org.json.JSONObject entry=all.getJSONObject(key);
                    section(body,"群 "+key.substring(0,6)+"  ·  "+entry.optString("role")+"  ·  设备 "+entry.getString("id").substring(0,6));
                }
            }catch(Exception e){section(body,"凭证读取失败，已保留原数据");}
            section(body,"界面");rows("classic");
            section(body,versionLabel());
        }
    }
    private String versionLabel(){
        try{return "Winner 青创社  ·  "+getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(Exception e){return "Winner 青创社";}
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
        classic=style().getBoolean("classic",false);
        memberFirst=style().getBoolean("memberFirst",true);
        dark=getSharedPreferences("desk-style",0).getBoolean("dark",false);
        if(android.os.Build.VERSION.SDK_INT>=30){
            android.view.WindowInsetsController controller=getWindow().getInsetsController();
            int mask=android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS;
            if(controller!=null)controller.setSystemBarsAppearance(dark?0:mask,mask);
        }else{
            android.view.View decor=getWindow().getDecorView();
            int flags=decor.getSystemUiVisibility(), light=android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            decor.setSystemUiVisibility(dark?(flags & ~light):(flags | light));
        }
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(dark?0xff0e2325:0xfff2f6f5);
        scroll=new ScrollView(this);
        body=new LinearLayout(this);body.setOrientation(1);body.setPadding(dp(17),dp(18),dp(17),dp(20));
        scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        nav=new LinearLayout(this);nav.setBackgroundColor(dark?0xff19383b:Color.WHITE);nav.setElevation(dp(8));
        nav.setPadding(dp(5),dp(6),dp(5),dp(7));root.addView(nav);
        setContentView(root);page(tab);
    }
    private void page(int selected){
        momentRefresh=null;
        int from=tab;
        if(from!=selected&&android.animation.ValueAnimator.areAnimatorsEnabled()){
            body.animate().cancel();body.setAlpha(.8f);body.setTranslationX(dp(12)*(selected>from?1:-1));
            body.animate().alpha(1).translationX(0).setDuration(230).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
        if(!classic && selected!=tab)offsets[tab]=scroll.getScrollY();
        tab=selected;serial++;index=0;
        if(tab==1 || tab==3)getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        appearance().reset(scroll,dark,tab==0);
        body.removeAllViews();nav.removeAllViews();scroll.scrollTo(0,0);
        for(int i=0;i<names.length;i++){
            final int pos=i;
            LinearLayout item=new LinearLayout(this);item.setOrientation(1);item.setGravity(Gravity.CENTER);
            item.setPadding(0,dp(6),0,dp(5));
            item.setSelected(tab==i);item.setFocusable(true);item.setOnClickListener(v->{if(pos!=tab)v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);page(pos);});
            int color=tab==i?0xff086e64:0xff52666d;
            if(tab==i){GradientDrawable pill=new GradientDrawable();pill.setColor(dark?0xff24504e:0xffdaf1e9);pill.setCornerRadius(dp(18));item.setBackground(pill);}
            item.addView(new NavIcon(this,i,dark?(tab==i?0xff72f4cb:0xffabc4c4):color),new LinearLayout.LayoutParams(dp(24),dp(24)));
            TextView caption=text(classic?names[i]:HomeIndex.TABS[i],13,color,tab==i);
            caption.setGravity(Gravity.CENTER);caption.setPadding(0,dp(2),0,0);
            item.addView(caption);item.setOnLongClickListener(v->{route("all");return true;});
            item.setOnTouchListener(new android.view.View.OnTouchListener(){
                float x,y;
                public boolean onTouch(android.view.View v,android.view.MotionEvent e){
                    if(e.getActionMasked()==0){x=e.getRawX();y=e.getRawY();}
                    float dx=e.getRawX()-x;
                    if(e.getActionMasked()==1&&Math.abs(dx)>dp(55)&&Math.abs(dx)>2*Math.abs(e.getRawY()-y)){
                        v.setPressed(false);v.cancelLongPress();
                        page(Math.max(0,Math.min(3,tab+(dx<0?1:-1))));return true;
                    }
                    return false;
                }
            });
            nav.addView(item,new LinearLayout.LayoutParams(0,-2,1));
        }
        if(!classic){
            modernPage();
            int gen=serial;
            scroll.post(()->{if(serial==gen)scroll.scrollTo(0,offsets[tab]);});
            return;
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
            body.addView(link("＋ 一句话收集    ·    今日重点",()->openDesk("capture")));
            appearance().add(body);
            card(body,"云工作区","原账号登录 · 自动准备离线资料",()->launch(CloudDesk.class));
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
            card(body,"工作台外观","壁纸 · 配色 · 名言 · 节日惊喜",()->appearance().settings());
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
            card(body,"切换到极简布局","保留全部原有功能",this::layoutToggle);
            section(body,versionLabel());
        }
    }
    private void launch(Class<?> page){
        Intent intent=new Intent(this,page);
        if(page==ClubActivity.class)intent.putExtra("deskDark",dark).putExtra("classic",classic);
        startActivity(intent);
    }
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
    void updatePlans(){if(!classic && tab==0 && !isFinishing())page(0);}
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
        card(body,"统一消息中心","到期计划 · 智能体 · 复习 · 设备收件",()->startActivity(new Intent(this,CampusActivity.class).putExtra("desk","center")));
        card(body,"可信设备协作空间","查看传输范围与待处理变化",()->startActivity(new Intent(this,CampusActivity.class).putExtra("desk","peers")));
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
    @Override protected void onRestart(){
        super.onRestart();
        if(!classic && tab==0)page(0);
    }
    @Override public void onBackPressed(){if(tab!=0)page(0);else super.onBackPressed();}
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putInt("tab",tab);}
    @Override protected void onDestroy(){if(personalFocus!=null)personalFocus.dismiss();serial++;pool.shutdownNow();super.onDestroy();}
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
        if(code==Canvas53.PICK && result==RESULT_OK && intent!=null)appearance().photo(intent.getData());
        if(code==95 && result==RESULT_OK && intent!=null)CirclePanel.confirm(this,intent.getStringExtra("qr"));
        if(code==90 && result==RESULT_OK && intent!=null)joinRoom(intent.getStringExtra("qr"));
    }

    private void section(LinearLayout body, String title) {
        TextView heading = text(title,16,0xff164b49,true);
        heading.setPadding(dp(3),dp(9),0,dp(10));
        body.addView(heading);
    }

    private void card(LinearLayout body,String title,String detail,Runnable action) {
        if(!classic){
            LinearLayout list=group(body);
            list.addView(line("message",title,detail,action));
            return;
        }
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
