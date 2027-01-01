package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Local-only. Personal rows never enter WebView or travel to the team database. */
final class FocusPanel {
    private final Activity owner;
    private final Dialog dialog;
    Runnable onClose;
    private boolean immersive;
    private LinearLayout header,container;
    private android.media.AudioTrack audio;
    private Button sound;
    private int audioGeneration;
    private void silence(){
        audioGeneration++;
        if(audio!=null){audio.release();audio=null;}
        if(sound!=null)sound.setText("听风声");
    }
    private void wind(){
        if(audio!=null){silence();return;}
        if(!route.moving){toast("开始或继续计时后再开启");return;}
        int generation=++audioGeneration;
        sound.setText("准备中…");
        new Thread(()->{
            int rate=16000;
            short[] wave=new short[rate*8];
            java.util.Random rand=new java.util.Random(42);
            double low=0,slow=0;
            for(int i=0;i<wave.length;i++){
                low+=.12*(rand.nextDouble()*2-1-low);
                slow+=.014*(low-slow);
                double fade=Math.min(1,Math.min(i,wave.length-1-i)/800.0);
                wave[i]=(short)((low-slow)*(3400+950*Math.cos(i*Math.PI*4/wave.length))*fade);
            }
            owner.runOnUiThread(()->{
                if(generation!=audioGeneration||!immersive||!dialog.isShowing()||!dialog.getWindow().getDecorView().hasWindowFocus()||!route.moving)return;
                try{
                    audio=new android.media.AudioTrack.Builder()
                        .setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).build())
                        .setAudioFormat(new android.media.AudioFormat.Builder().setSampleRate(rate)
                            .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).build())
                        .setTransferMode(android.media.AudioTrack.MODE_STATIC).setBufferSizeInBytes(wave.length*2).build();
                    if(audio.write(wave,0,wave.length)!=wave.length||audio.setLoopPoints(0,wave.length,-1)!=0)throw new IllegalStateException();
                    audio.play();sound.setText("关闭风声");
                }catch(RuntimeException e){silence();toast("当前设备暂不能播放");}
            });
        },"focus-wind").start();
    }
    private void immersiveView(JSONObject r){
        LinearLayout sky=column();
        sky.setPadding(dp(16),dp(18),dp(16),dp(18));
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0xff0b2038,0xff174555,0xff102433});
        gradient.setCornerRadius(dp(28));sky.setBackground(gradient);body.addView(sky);
        TextView city=label("SHA   /   上海   →   "+r.optString("arrival",destination()),18,0xffa8efdc);
        city.setGravity(Gravity.CENTER);sky.addView(city);
        digits=label("",52,Color.WHITE);digits.setGravity(Gravity.CENTER);sky.addView(digits);
        route=new FlightView(owner,isNight());
        route.depth=true;route.cinematic=state.optBoolean("sky41",true);
        route.auto=state.optBoolean("sun");route.scene=state.optInt("scene37",0);
        int weather=state.optInt("weather");route.weather=weather==3?LocalDate.now().getDayOfYear()%3:weather;
        route.setContentDescription("航班视角，轻触切换地图");
        route.setOnClickListener(v->{route.depth=!route.depth;route.invalidate();});
        sky.addView(route,new LinearLayout.LayoutParams(-1,dp(164)));
        progress=new ProgressBar(owner,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff8af3d3));
        sky.addView(progress,-1,dp(18));
        caption=label("",16,0xffd6e9e7);caption.setGravity(Gravity.CENTER);sky.addView(caption);
        LinearLayout controls=new LinearLayout(owner);sky.addView(controls);
        pause=button("",this::toggleClock,true);fill(controls,pause);
        sound=button("听风声",this::wind,false);fill(controls,sound);
        Button quiet=button("只看时间",() -> {},false);
        quiet.setOnClickListener(v->{
            boolean hide=route.getVisibility()==View.VISIBLE;
            route.setVisibility(hide?View.GONE:View.VISIBLE);
            city.setVisibility(hide?View.GONE:View.VISIBLE);
            digits.setTextSize(hide?62:52);quiet.setText(hide?"恢复舷窗":"只看时间");
        });
        sky.addView(quiet);
        sky.addView(button("返回航班",()->{immersive=false;render(1);},false));
        if(android.animation.ValueAnimator.areAnimatorsEnabled()){
            sky.setAlpha(.6f);sky.setScaleX(.975f);sky.setScaleY(.975f);
            sky.animate().alpha(1).scaleX(1).scaleY(1).setDuration(320).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
        }
        refresh();
    }
    private void toggleClock(){
        if(save(d->{JSONObject a=d.getJSONObject("run");boolean running=a.getLong("start")>=0;
            a.put("bank",used(a)).put("start",running?-1:SystemClock.elapsedRealtime()).put("boot",boot);
        }))render(1);
    }
    private final DraftStore vault;
    private final String scope;
    private final int ink,muted,card,accent,base,boot;
    private final boolean team;
    private final LinearLayout body,nav;
    private final ScrollView scroll;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ArrayList<JSONObject> items=new ArrayList<>();
    private JSONObject state;
    private int page,minutes=25,filter;
    private String selection="自由专注",reference="",warning="";
    private boolean writing;
    private final Runnable tick=this::refresh;
    private TextView digits,caption;
    private ProgressBar progress;
    private Button pause;
    private FlightView route;
    private String group(){return state.optString("category","学习");}
    private String destination(){return state.optString("arrival","东京");}
    private boolean isNight(){
        int hour=java.time.LocalTime.now().getHour();
        return state.optBoolean("sun",false)?hour<6||hour>=18:state.optBoolean("night");
    }
    private boolean pinned(String city){
        JSONArray a=state.optJSONArray("ports41");
        if(a!=null)for(int i=0;i<a.length();i++)if(city.equals(a.optString(i)))return true;
        return false;
    }
    private void pinPort(){
        String city=destination();
        JSONArray next=new JSONArray(),a=state.optJSONArray("ports41");
        if(!pinned(city))next.put(city);
        if(a!=null)for(int i=0;i<a.length()&&next.length()<12;i++)if(!city.equals(a.optString(i)))next.put(a.optString(i));
        if(save(x->x.put("ports41",next)))render(1);
    }
    private void choosePort(){
        String[] base={"东京","北京","香港","新加坡","悉尼","巴黎","伦敦","开罗","纽约","旧金山","迪拜","里约"};
        LinkedHashSet<String> ports=new LinkedHashSet<>();
        JSONArray saved=state.optJSONArray("ports41");
        if(saved!=null)for(int i=0;i<saved.length();i++)ports.add(saved.optString(i));
        if(!state.optString("favorite").isEmpty())ports.add(state.optString("favorite"));
        ports.addAll(Arrays.asList(base));
        String[] cities=ports.toArray(new String[0]);
        String[] display=cities.clone();
        for(int i=0;i<cities.length;i++)if(pinned(cities[i]))display[i]="★  "+cities[i];
        new AlertDialog.Builder(dialog.getContext()).setTitle("从上海出发 · 选择目的地")
          .setItems(display,(d,n)->{if(save(x->x.put("arrival",cities[n])))render(1);})
          .setNegativeButton("取消",null).show();
    }
    private void flightSettings(){
        LinearLayout form=column();
        EditText cat=new EditText(dialog.getContext());cat.setText(group());cat.setHint("分组");
        EditText to=new EditText(dialog.getContext());to.setText(destination());to.setHint("目的地");
        Switch night=new Switch(dialog.getContext());night.setText("夜航配色");night.setChecked(state.optBoolean("night"));
        Switch sun=new Switch(dialog.getContext());sun.setText("自动昼夜 · 本地 18 点至次晨 6 点");sun.setChecked(state.optBoolean("sun"));
        Switch screen=new Switch(dialog.getContext());screen.setText("飞行时保持亮屏");screen.setChecked(state.optBoolean("awake"));
        form.addView(label("分类 / 分组",15,muted));form.addView(cat);form.addView(label("目的地",15,muted));form.addView(to);Spinner sky=new Spinner(dialog.getContext());
        sky.setAdapter(new ArrayAdapter<String>(dialog.getContext(),android.R.layout.simple_spinner_dropdown_item,
            new String[]{"晴空","细雨","初雪","每日轮换"}));
        sky.setSelection(state.optInt("weather",0));
        Switch pin=new Switch(dialog.getContext());pin.setText("将此目的地置顶");
        pin.setChecked(destination().equals(state.optString("favorite")));
        Switch depth=new Switch(dialog.getContext());depth.setText("3D 追飞机位");depth.setChecked(state.optBoolean("depth",true));
        Spinner scene=new Spinner(dialog.getContext());
        scene.setAdapter(new ArrayAdapter<String>(dialog.getContext(),android.R.layout.simple_spinner_dropdown_item,
            new String[]{"山谷机场","海湾灯塔","都会天际线"}));
        scene.setSelection(state.optInt("scene37",0));
        form.addView(label("三维航景",15,muted));form.addView(scene);
        form.addView(depth);form.addView(pin);form.addView(label("模拟天气",15,muted));form.addView(sky);form.addView(sun);form.addView(night);form.addView(screen);
        ScrollView view=new ScrollView(dialog.getContext());view.addView(form);
        new AlertDialog.Builder(dialog.getContext()).setTitle("航班偏好").setView(view).setNegativeButton("取消",null)
          .setPositiveButton("保存",(d,w)->{
            String g=cat.getText().toString().trim(),city=to.getText().toString().trim();
            if(g.isEmpty()||city.isEmpty()||g.length()>20||city.length()>20){toast("分组和目的地请填写 1–20 字");return;}
            if(save(x->x.put("category",g).put("arrival",city).put("scene37",scene.getSelectedItemPosition()).put("depth",depth.isChecked()).put("weather",sky.getSelectedItemPosition()).put("favorite",pin.isChecked()?city:destination().equals(state.optString("favorite"))?"":state.optString("favorite")).put("sun",sun.isChecked()).put("night",night.isChecked()).put("awake",screen.isChecked()).put("duration",minutes)))render(1);
          }).show();
    }
    private void cabin(){
        android.content.pm.PackageManager pm=owner.getPackageManager();
        android.content.Intent i=new android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER);
        TreeMap<String,String> apps=new TreeMap<>();
        for(android.content.pm.ResolveInfo info:pm.queryIntentActivities(i,0)){
            String pkg=info.activityInfo.packageName;
            if(!pkg.equals(owner.getPackageName()))apps.put(info.loadLabel(pm)+" · "+pkg,pkg);
        }
        String[] labels=apps.keySet().toArray(new String[0]);
        boolean[] choices=new boolean[labels.length];JSONObject allowed=state.optJSONObject("allow");
        for(int n=0;n<labels.length;n++)choices[n]=allowed!=null&&allowed.optBoolean(apps.get(labels[n]));
        new AlertDialog.Builder(dialog.getContext()).setTitle("舱内快捷白名单 · 不拦截系统应用")
          .setMultiChoiceItems(labels,choices,(d,n,on)->choices[n]=on).setNegativeButton("取消",null)
          .setPositiveButton("保存",(d,w)->{
            if(save(x->{JSONObject list=new JSONObject();
                for(int n=0;n<labels.length;n++)if(choices[n])list.put(apps.get(labels[n]),true);
                x.put("allow",list);
            }))render(1);
          }).show();
    }
    private void cabinLinks(){
        JSONObject allowed=state.optJSONObject("allow");
        if(allowed==null)return;
        for(Iterator<String> keys=allowed.keys();keys.hasNext();){
            String pkg=keys.next();
            try{
                android.content.pm.PackageManager pm=owner.getPackageManager();
                String name=pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString();
                body.addView(button("打开 "+name,()->{
                    try{owner.startActivity(owner.getPackageManager().getLaunchIntentForPackage(pkg));}
                    catch(Exception e){toast("应用不可用");}
                },false));
            }catch(Exception ignored){}
        }
    }
    private LocalDate date;

    FocusPanel(Activity host,boolean dark,String key,JSONArray shared){
        owner=host;team=shared!=null;scope="focus-v1:"+key;
        vault=new DraftStore(host,"focus-v1");
        boot=Settings.Global.getInt(host.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
        ink=dark?0xffecfaf5:0xff123934;muted=dark?0xffb1cbc7:0xff516c68;
        card=dark?0xff1d3938:Color.WHITE;accent=dark?0xff85ead0:0xff006c58;base=dark?0xff102727:0xfff1f6f4;
        dialog=new Dialog(host,dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        Window win=dialog.getWindow();win.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        LinearLayout root=column();container=root;root.setBackgroundColor(base);
        root.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(dp(16),insets.getSystemWindowInsetTop()+dp(6),dp(16),insets.getSystemWindowInsetBottom()+dp(8));return insets;
        });
        LinearLayout head=new LinearLayout(host);header=head;head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(label(team?"联合日程":"个人日程",24,ink),new LinearLayout.LayoutParams(0,-2,1));
        head.addView(button("关闭",this::requestClose,false));root.addView(head);
        nav=new LinearLayout(host);root.addView(nav);
        scroll=new ScrollView(host);body=column();scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        dialog.setContentView(root);
        dialog.setOnKeyListener((d,k,e)->{
            if(k!=KeyEvent.KEYCODE_BACK)return false;
            if(immersive){if(e.getAction()==KeyEvent.ACTION_UP){immersive=false;render(1);}return true;}
            if(!writing)return false;
            if(e.getAction()==KeyEvent.ACTION_UP)requestClose();
            return true;
        });
        root.getViewTreeObserver().addOnWindowFocusChangeListener(has->{if(!has)silence();});
        dialog.setOnDismissListener(d->{silence();handler.removeCallbacksAndMessages(null);if(onClose!=null)onClose.run();});
        if(shared!=null)for(int i=0;i<shared.length();i++)items.add(shared.optJSONObject(i));
        try{
            String local=new DraftStore(host,"personal-plan-v1").load("list");
            JSONArray plans=new JSONArray(local.isEmpty()?"[]":local);
            for(int i=0;i<plans.length();i++){
                JSONObject p=plans.getJSONObject(i);if(p.optBoolean("done"))continue;
                items.add(new JSONObject().put("title",p.optString("title")).put("kind","个人")
                  .put("due",p.optString("due")).put("ref","local:"+p.optString("id",DraftStore.hash(p.toString()))));
            }
        }catch(Exception e){warning="个人计划读取失败，原数据已保留。";}
    }
    private int blockMinutes;
    void showBlock(String id,String name,int requested){
        reference="block55:"+id;selection=name;blockMinutes=requested;show();
    }
    void show(){
        try{
            String raw=vault.load(scope);state=new JSONObject(raw.isEmpty()?"{}":raw);
            if(!state.has("log"))state.put("log",new JSONArray());
            if(!state.has("marks"))state.put("marks",new JSONObject());
            JSONObject run=state.optJSONObject("run");
            if(run!=null&&run.optLong("start")>=0&&run.optInt("boot")!=boot){
                run.put("start",-1);warning="设备已重启，已暂停。仅保留上次确认的时长。";
            }
            if(!team)FocusReminder.watch(this);
            if(run!=null&&blockMinutes>0){
                toast("已有航班，先返回当前计时。完成后请重新选择时间块。");
                reference="";selection="自由专注";blockMinutes=0;
            }
            minutes=blockMinutes>0?blockMinutes:state.optInt("duration",25);dialog.show();dialog.getWindow().setLayout(-1,-1);render(run==null&&team?0:1);
        }catch(Exception e){boolean opened=dialog.isShowing();dismiss();if(!opened&&onClose!=null)onClose.run();toast("专注记录暂时无法读取，已保留原文件");}
    }
    private void requestClose(){
        if(writing)confirm("未保存的成果文字将丢失，计时仍会保留。确认离开？",this::dismiss);
        else dismiss();
    }
    void dismiss(){dialog.dismiss();handler.removeCallbacksAndMessages(null);}
    private int dp(int n){return Math.round(n*owner.getResources().getDisplayMetrics().density);}
    private void toast(String s){Toast.makeText(owner,s,Toast.LENGTH_LONG).show();}
    private LinearLayout column(){LinearLayout l=new LinearLayout(owner);l.setOrientation(1);return l;}
    private GradientDrawable bg(int c,int r){GradientDrawable b=new GradientDrawable();b.setColor(c);b.setCornerRadius(dp(r));return b;}
    private TextView label(String s,int size,int color){
        TextView v=new TextView(owner);v.setText(s);v.setTextSize(size);v.setTextColor(color);v.setPadding(dp(4),dp(7),dp(4),dp(7));
        if(size>=18)v.setTypeface(Typeface.DEFAULT_BOLD);return v;
    }
    private Button button(String text,Runnable act,boolean main){
        Button b=new Button(owner);b.setText(text);b.setTextSize(15);b.setAllCaps(false);
        b.setTextColor(main?Color.WHITE:accent);b.setMinimumWidth(0);b.setMinWidth(0);b.setMinHeight(dp(48));
        b.setBackground(bg(main?0xff086954:card,16));b.setPadding(dp(8),dp(8),dp(8),dp(8));
        b.setOnClickListener(v->{if(v.isShown()&&dialog.isShowing())act.run();});return b;
    }
    private void fill(LinearLayout line,Button b){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1);p.setMargins(dp(2),dp(4),dp(2),dp(4));line.addView(b,p);
    }
    private LinearLayout block(){
        LinearLayout box=column();box.setPadding(dp(12),dp(10),dp(12),dp(12));box.setBackground(bg(card,21));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(12);body.addView(box,p);return box;
    }
    interface Change {void apply(JSONObject updated) throws Exception;}
    private boolean save(Change edit){
        try{
            JSONObject updated=new JSONObject(state.toString());edit.apply(updated);
            vault.save(scope,updated.toString());state=updated;
            if(!team)FocusReminder.update(owner,state);
            return true;
        }catch(Exception e){toast("未保存。请检查存储空间或清理旧记录。");return false;}
    }
    private void render(int target){
        silence();sound=null;
        immersive=immersive&&target==1&&state.optJSONObject("run")!=null;
        header.setVisibility(immersive?View.GONE:View.VISIBLE);
        nav.setVisibility(immersive?View.GONE:View.VISIBLE);
        container.setBackgroundColor(immersive?0xff0b2038:base);
        handler.removeCallbacks(tick);page=target;writing=false;body.removeAllViews();nav.removeAllViews();
        scroll.scrollTo(0,0);
        String[] names={"日程","航班","成果"};
        for(int i=0;i<3;i++){int idx=i;fill(nav,button(names[i],()->render(idx),i==page));}
        if(state.toString().length()>55000)body.addView(label("本机记录空间即将用完，请先整理旧成果。",14,muted));
        if(!warning.isEmpty())body.addView(label(warning,14,muted));
        if(page==0)agenda();else if(page==1)timer();else history();
    }
    private boolean marked(JSONObject item){return state.optJSONObject("marks").has(item.optString("ref"));}
    private long days(JSONObject item){return FocusTime.days(item.optString("due"),date);}
    private void agenda(){
        date=LocalDate.now();
        body.addView(label(team?"本机个人计划与当前账号可见的团队事项，仅在此处合并。":"进入管理库 → 今天 → 联合日程，可合看团队事项。",14,muted));
        if(team){
            LinearLayout filters=new LinearLayout(owner);body.addView(filters);
            String[] names={"全部","个人","团队","比赛"};
            for(int i=0;i<4;i++){int k=i;fill(filters,button(names[i],()->{filter=k;render(0);},filter==k));}
        }
        ArrayList<JSONObject> list=new ArrayList<>(items);
        list.removeIf(r->filter>0&&!r.optString("kind").equals(new String[]{"","个人","团队","比赛"}[filter]));
        list.sort(Comparator.comparing(this::marked).thenComparingLong(this::days));
        int late=0,today=0,upcoming=0;
        for(JSONObject x:list){
            if(marked(x))continue;
            long left=days(x);
            if(left<0)late++;else if(left==0)today++;else if(left<=7)upcoming++;
        }
        LinearLayout summary=block();
        GradientDrawable wash=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff083f40,0xff147960});
        wash.setCornerRadius(dp(21));summary.setBackground(wash);
        summary.addView(label(date.getMonthValue()+" 月 "+date.getDayOfMonth()+" 日    /    截止提醒",14,0xffc4f7e6));
        summary.addView(label("今天 "+today+" 项   ·   未来七天 "+upcoming+" 项",20,Color.WHITE));
        summary.addView(label(late>0?"还有 "+late+" 项已逾期，请核对处理状态":"目前没有逾期事项",15,0xffdbf8f3));
        if(list.isEmpty())body.addView(button("暂无待办 · 去专注",()->render(1),true));
        int index=0;
        for(JSONObject row:list){
            boolean done=marked(row);String kind=row.optString("kind"),ref=row.optString("ref");
            LinearLayout box=block();String title=row.optString("title");
            long delta=days(row);
            String tag=done?"已标记完成":FocusTime.countdown(delta);
            box.addView(label(kind+"  ·  "+tag+"  "+row.optString("due"),14,!done&&delta<=1?0xffca6533:accent));
            box.addView(label(title,18,ink));
            if(!row.optString("owner").isEmpty())box.addView(label("负责人  "+row.optString("owner"),14,muted));
            LinearLayout actions=new LinearLayout(owner);box.addView(actions);
            if(!done)fill(actions,button("开始专注",()->{
                if(state.has("run"))toast("请先结束当前专注");
                else {selection=title;reference=ref;}
                render(1);
            },index++==0));
            if(kind.equals("比赛")&&!ref.isEmpty())fill(actions,button(done?"撤销完成":"本机已完成",()->{
                if(save(data->{JSONObject marks=data.getJSONObject("marks");if(done)marks.remove(ref);else marks.put(ref,true);}))render(0);
            },false));
        }
        if(team)body.addView(label("完成标记只影响本机本账号。延期后需重新核对。",13,muted));
        handler.postDelayed(tick,30000);
    }
    private long used(JSONObject r){
        return FocusTime.used(r.optLong("target"),r.optLong("bank"),r.optLong("start",-1),SystemClock.elapsedRealtime(),r.optInt("boot"),boot);
    }
    private void start(int mins,boolean rest){
        if(boot<0){toast("无法读取设备启动次数，暂无法启动计时");return;}
        if(state.has("run"))return;
        if(state.toString().length()>60000){toast("记录空间不足，请先在成果中整理旧记录");return;}
        if(save(d->d.put("duration",minutes).put("run",new JSONObject().put("category",group()).put("arrival",destination()).put("title",rest?"短休息":selection).put("ref",rest?"":reference)
            .put("session",UUID.randomUUID().toString()).put("rest",rest).put("target",mins*60000L).put("start",SystemClock.elapsedRealtime()).put("boot",boot))))render(1);
    }
    void syncTimer(JSONObject fresh){
        if(!dialog.isShowing()||writing)return;
        state=fresh;
        if(page==1)render(1);
    }
    private void timer(){
        JSONObject r=state.optJSONObject("run");
        if(immersive&&r!=null){immersiveView(r);return;}
        LinearLayout hero=block();
        GradientDrawable sky=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff102540,0xff254b72,isNight()?0xff383558:0xff167579});
        sky.setCornerRadius(dp(22));hero.setBackground(sky);
        hero.addView(label("WIN  /  "+group()+"     "+(r==null?"候机":r.optBoolean("rest")?"休息中":"飞行任务"),15,0xffadebd8));
        route=new FlightView(owner,isNight());
        route.auto=state.optBoolean("sun");
        route.cinematic=state.optBoolean("sky41",true);
        route.scene=state.optInt("scene37",0);
        route.depth=state.optBoolean("depth",true);
        route.setContentDescription(route.depth?"三维航班 · 轻触切换航线图":"航线图 · 轻触切换三维航班");
        route.setOnClickListener(v->{
            FlightView scene=(FlightView)v;
            scene.depth=!scene.depth;
            scene.setContentDescription(scene.depth?"三维航班 · 轻触切换航线图":"航线图 · 轻触切换三维航班");
            scene.invalidate();
        });
        route.weather=state.optInt("weather");
        if(route.weather==3)route.weather=LocalDate.now().getDayOfYear()%3;
        hero.addView(route,new LinearLayout.LayoutParams(-1,dp(146)));
        TextView gate=label("SHA   上海    →    "+destination(),18,Color.WHITE);
        hero.addView(gate);
        TextView ticket=label(r==null?"BOARDING PASS     /     登机牌预览":
            "WIN "+r.optString("session","").replace("-","").substring(0,Math.min(6,r.optString("session","").replace("-","").length())).toUpperCase(Locale.ROOT)
              +"     /     "+r.optLong("target")/60000+" MIN",13,0xffaff8e4);
        ticket.setLetterSpacing(.08f);hero.addView(ticket);
        hero.addView(label(r==null?selection:r.optString("title"),20,Color.WHITE));
        digits=label(FocusTime.clock(minutes*60000L),48,Color.WHITE);digits.setGravity(Gravity.CENTER);hero.addView(digits);
        progress=new ProgressBar(owner,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);progress.setProgressTintList(android.content.res.ColorStateList.valueOf(0xffa2f6d6));hero.addView(progress,-1,dp(22));
        if(r==null){
            LinearLayout departures=new LinearLayout(owner);body.addView(departures);
            fill(departures,button("确认起飞",()->start(minutes,false),false));
            fill(departures,button("沉浸起飞",()->{immersive=true;start(minutes,false);if(!state.has("run"))immersive=false;},true));
        }
        caption=label("选择时长 · 分钟",15,muted);body.addView(caption);
        if(r==null){
            LinearLayout options=new LinearLayout(owner);body.addView(options);
            for(int n:new int[]{15,25,45})fill(options,button(n+" 分",()->{minutes=n;render(1);},minutes==n));
            SeekBar custom=new SeekBar(owner);custom.setMax(119);custom.setProgress(minutes-1);
            custom.setContentDescription("自定义时长，一至一百二十分钟");
            custom.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar s,int p,boolean user){if(user){minutes=p+1;digits.setText(FocusTime.clock(minutes*60000L));}}
                public void onStartTrackingTouch(SeekBar s){}
                public void onStopTrackingTouch(SeekBar s){render(1);}
            });
            body.addView(custom,-1,dp(54));
            LinearLayout ports=new LinearLayout(owner);body.addView(ports);
            fill(ports,button("切换航线 · "+destination(),this::choosePort,false));
            fill(ports,button(pinned(destination())?"★ 已收藏":"☆ 收藏",this::pinPort,false));
            LinearLayout prefs=new LinearLayout(owner);body.addView(prefs);
            fill(prefs,button("航班偏好",this::flightSettings,false));fill(prefs,button("快捷白名单",this::cabin,false));

            body.addView(button(route.cinematic?"云海光影 · 切回经典":"经典航道 · 开启云海光影",()->{
                if(save(x->x.put("sky41",!route.cinematic).put("depth",true)))render(1);
            },false));
            body.addView(button("休息 5 分钟",()->start(5,true),false));
            body.addView(button("切换为自由专注",()->{selection="自由专注";reference="";render(1);},false));
        }else{
            cabinLinks();
            pause=button("",this::toggleClock,true);
            LinearLayout actions=new LinearLayout(owner);body.addView(actions);fill(actions,pause);
            fill(actions,button("沉浸模式",()->{immersive=true;render(1);},false));
            if(!r.optBoolean("rest"))body.addView(button("结束并记成果",this::finish,false));
            body.addView(button(r.optBoolean("rest")?"结束休息":"放弃本轮",()->{
                if(r.optBoolean("rest"))discard();
                else confirm("放弃计时且不记录成果？",this::discard);
            },false));
            refresh();
        }
        if(!team)body.addView(button(FocusReminder.enabled(owner)?"关闭计时通知":"开启计时通知",()->{
            FocusReminder.toggle(owner,state);render(1);
        },false));
        body.addView(label((team?"":"系统可能延后到时提醒。")+"离开页面仍继续计时，重启仅保留已结算时长。",14,muted));
    }
    private void confirm(String message,Runnable ok){
        new AlertDialog.Builder(dialog.getContext()).setMessage(message).setNegativeButton("取消",null)
            .setPositiveButton("确认",(d,w)->ok.run()).show();
    }
    private void discard(){if(save(d->d.remove("run")))render(1);}
    private void refresh(){
        if(!dialog.isShowing()||writing)return;
        if(page==0){if(!LocalDate.now().equals(date))render(0);else handler.postDelayed(tick,30000);return;}
        JSONObject r=state.optJSONObject("run");if(r==null||page!=1)return;
        long total=r.optLong("target"),elapsed=used(r),left=total-elapsed;
        boolean active=r.optLong("start")>=0;
        route.moving=active&&left>0;route.fraction=Math.min(1f,elapsed/(float)Math.max(1,total));route.invalidate();
        route.setKeepScreenOn(active&&left>0&&state.optBoolean("awake"));
        digits.setText(FocusTime.clock(left));progress.setProgress((int)(elapsed*1000/total));
        caption.setText(left==0?"已抵达 · 请记录成果":active?(route.fraction<.16f?"爬升":route.fraction>.84f?"进近":"巡航中")+" · "+progress.getProgress()/10+"%":"已暂停");
        pause.setVisibility(left==0?View.GONE:View.VISIBLE);pause.setText(active?"暂停":"继续");
        if(immersive&&left==0){
            silence();sound.setVisibility(View.GONE);
            caption.setText("已抵达 · 100%");
            pause.setVisibility(View.VISIBLE);pause.setText("查看成果区");
            pause.setOnClickListener(v->{immersive=false;render(1);});
        }
        if(left>0&&active)handler.postDelayed(tick,1+(left-1)%1000);
    }
    private EditText field(String hint){
        EditText e=new EditText(dialog.getContext());e.setHint(hint);e.setTextColor(ink);e.setHintTextColor(muted);
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(240)});
        e.setSaveEnabled(false);e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        e.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        body.addView(e);return e;
    }
    private void finish(){
        if(!save(d->{JSONObject a=d.getJSONObject("run");a.put("bank",used(a)).put("start",-1);}))return;
        writing=true;handler.removeCallbacks(tick);body.removeAllViews();nav.removeAllViews();
        JSONObject r=state.optJSONObject("run");
        body.addView(label("本轮成果",23,ink));body.addView(label(r.optString("title")+" · "+FocusTime.elapsed(used(r)),17,accent));
        EditText result=field("完成了什么（必填）"),issue=field("遇到的阻碍"),next=field("下一步");
        body.addView(label("仅保存在本机，不更新团队任务或积分。",14,muted));
        body.addView(button("保存成果",()->{
            String value=result.getText().toString().trim();
            if(!state.has("run"))return;
            if(value.isEmpty()){result.setError("请填写成果");return;}
            if(save(d->{
                JSONObject a=d.getJSONObject("run");
                a.put("result",value).put("issue",issue.getText().toString().trim()).put("next",next.getText().toString().trim())
                    .put("time",LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
                d.getJSONArray("log").put(a);d.remove("run");
            }))render(2);
        },true));
        body.addView(button("返回暂停页",()->confirm("放弃本次填写，返回暂停页？",()->render(1)),false));scroll.scrollTo(0,0);
    }
    private void history(){
        JSONArray log=state.optJSONArray("log");long sum=0;int count=0;
        for(int i=0;i<log.length();i++){JSONObject r=log.optJSONObject(i);
            if(r.optString("time").startsWith(LocalDate.now().toString())){sum+=FocusTime.wholeMillis(r.optLong("bank"));count++;}}
        if(!team)body.addView(button("飞行护照 · 年度成长档案",()->{
            dismiss();owner.startActivity(new android.content.Intent(owner,CampusActivity.class).putExtra("desk","growth"));
        },true));
        body.addView(label("今日保存 "+count+" 次 · "+sum/60000+" 分 "+(sum/1000%60)+" 秒",19,ink));
        LinearLayout week=block();
        long[] totals=new long[7];int[] parts=new int[3];
        LocalDate today=LocalDate.now();long peak=1,total=0;
        for(int i=0;i<log.length();i++){
            JSONObject entry=log.optJSONObject(i);String time=entry.optString("time");
            if(time.length()<13)continue;
            long offset=FocusTime.days(time.substring(0,10),today);
            if(offset>0||offset< -6)continue;
            long ms=FocusTime.wholeMillis(entry.optLong("bank"));total+=ms;
            peak=Math.max(peak,totals[(int)-offset]+=ms);
            String hour=time.substring(11,13);
            parts[hour.compareTo("12")<0?0:hour.compareTo("18")<0?1:2]++;
        }
        week.addView(label("近七日  ·  "+FocusTime.elapsed(total),18,ink));
        for(int i=6;i>=0;i--){
            LinearLayout bar=new LinearLayout(owner);bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.addView(label(i==0?"今天":today.minusDays(i).toString().substring(5),13,muted),dp(60),-2);
            ProgressBar meter=new ProgressBar(owner,null,android.R.attr.progressBarStyleHorizontal);
            meter.setMax(1000);meter.setProgress((int)(totals[i]*1000/peak));
            meter.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
            bar.addView(meter,new LinearLayout.LayoutParams(0,dp(12),1));
            bar.addView(label(FocusTime.elapsed(totals[i]),13,ink));week.addView(bar);
        }
        week.addView(label("保存次数  ·  上午 "+parts[0]+"   下午 "+parts[1]+"   晚间 "+parts[2],14,muted));
        Map<String,Long> groups=new TreeMap<>();
        for(int i=0;i<log.length();i++){
            JSONObject item=log.optJSONObject(i);String g=item.optString("category","未分组");
            groups.put(g,groups.getOrDefault(g,0L)+item.optLong("bank"));
        }
        for(String g:groups.keySet())body.addView(label(g+"  ·  "+FocusTime.elapsed(groups.get(g)),15,accent));
        body.addView(label(team?"本机 · 当前管理账号的成果":"本机 · 个人空间的成果",14,muted));
        body.addView(button("开始 5 分钟休息",()->{if(state.has("run"))toast("请先结束当前计时");else start(5,true);},false));
        for(int i=log.length()-1;i>=0;i--){
            int pos=i;JSONObject r=log.optJSONObject(i);LinearLayout box=block();
            box.addView(label(r.optString("time")+"  ·  "+FocusTime.elapsed(r.optLong("bank")),14,accent));
            box.addView(label(r.optString("category","未分组")+" · "+r.optString("arrival","本地")+"  /  "+r.optString("title"),18,ink));
            box.addView(label(r.optString("result"),16,ink));
            if(!r.optString("issue").isEmpty())box.addView(label("阻碍  "+r.optString("issue"),15,muted));
            if(!r.optString("next").isEmpty())box.addView(label("下一步  "+r.optString("next"),15,muted));
            box.addView(button("删除这条记录",()->confirm("删除本机这条成果？",()->{
                if(save(d->d.getJSONArray("log").remove(pos)))render(2);
            }),false));
        }
    }
}
