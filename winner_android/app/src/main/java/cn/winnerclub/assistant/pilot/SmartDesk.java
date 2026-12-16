package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.Intent;
import android.provider.CalendarContract;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import org.json.*;

/** Private, authenticated views over the in-process management database. */
final class SmartDesk {
    interface Query { void run(String op,String arg,Consumer<JSONObject> done); }
    private final Activity a;
    private final Query query;
    private final ListView list;
    private final EditText search;
    private final TextView summary;
    private final Dialog dialog;
    private final LinearLayout tabs;
    private JSONObject data;
    private Button create;
    private String tab="项目";
    private final String[] labels={"项目","赛事","成员","待办"};
    private final int teal=0xff116960, ink=0xff163c42;

    SmartDesk(Activity owner,Query backend){
        a=owner;query=backend;
        dialog=new Dialog(a,android.R.style.Theme_Material_Light_NoActionBar);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        list=new ListView(a);tabs=new LinearLayout(a);summary=label("",14);
        search=field("查名称、阶段、日期或负责人");
    }
    private int dp(int v){return Math.round(v*a.getResources().getDisplayMetrics().density);}
    private TextView label(String text,int size){
        TextView t=new TextView(a);t.setText(text);t.setTextColor(ink);t.setTextSize(size);
        t.setPadding(dp(8),dp(6),dp(8),dp(6));return t;
    }
    private LinearLayout box(){
        LinearLayout b=new LinearLayout(a);b.setOrientation(1);
        b.setPadding(dp(12),dp(10),dp(12),dp(8));return b;
    }
    private EditText field(String hint){
        EditText v=new EditText(a);v.setHint(hint);v.setTextSize(16);v.setSingleLine(true);
        v.setSaveEnabled(false);v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return v;
    }
    private void add(LinearLayout row,String name,Runnable click){
        Button b=new Button(a);b.setText(name);b.setAllCaps(false);b.setTextSize(15);
        b.setPadding(0,0,0,0);b.setMinWidth(0);b.setMinimumWidth(0);b.setTextColor(teal);
        b.setOnClickListener(v->click.run());row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    }
    private void notifyUser(String msg){Toast.makeText(a,msg,Toast.LENGTH_LONG).show();}
    private AlertDialog popup(AlertDialog.Builder b){
        AlertDialog d=b.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();return d;
    }
    void open(){
        query.run("board","",result->{
            if(result==null){notifyUser("无法读取工作台，请使用社长账号登录后重试");return;}
            data=result;
            LinearLayout root=box();root.setBackgroundColor(0xffeff6f4);
            TextView title=label("智能工作台   /   "+data.optString("today"),21);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            GradientDrawable banner=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff143b51,0xff147e74});
            banner.setCornerRadius(dp(16));title.setBackground(banner);title.setTextColor(Color.WHITE);
            title.setPadding(dp(16),dp(14),dp(16),dp(14));root.addView(title);
            TextView reminder=label(reminders()+"  ›",15);
            reminder.setTextColor(0xff8d5511);reminder.setOnClickListener(v->calendar(YearMonth.now()));
            LinearLayout hero=new LinearLayout(a);
            hero.addView(reminder,new LinearLayout.LayoutParams(0,-2,1));
            Button cockpit=new Button(a);cockpit.setText("运营驾驶舱");cockpit.setTextColor(teal);
            cockpit.setOnClickListener(v->new OperationsPanel(a,query,this::reviewTask,(draft,refresh)->editor(draft,null,false,refresh)).open());
            hero.addView(cockpit);root.addView(hero);
            for(String label:labels)add(tabs,label,()->{tab=label;search.setText("");render();});
            root.addView(tabs);root.addView(search);root.addView(summary);
            LinearLayout actions=new LinearLayout(a);
            add(actions,"今日简报",this::brief);
            add(actions,"项目空间",this::projects);
            add(actions,"新建项目",()->editor(new JSONObject(),null,tab.equals("项目")));
            create=(Button)actions.getChildAt(2);
            root.addView(actions);
            list.setDividerHeight(dp(6));root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
            LinearLayout tools=new LinearLayout(a);
            add(tools,"问小Win",this::lookup);add(tools,"赛事日历",()->calendar(YearMonth.now()));add(tools,"会议纪要",this::notes);
            add(tools,"返回",dialog::dismiss);root.addView(tools);
            search.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(Editable e){render();}
                public void onTextChanged(CharSequence s,int a,int b,int c){}
            });
            dialog.setContentView(root);dialog.show();render();
        });
    }
    private void render(){
        for(int i=0;i<labels.length;i++){
            TextView t=(TextView)tabs.getChildAt(i);
            boolean selected=tab.equals(labels[i]);
            t.setTextColor(selected?Color.WHITE:teal);t.setBackgroundColor(selected?teal:0xffdef0ea);
        }
        create.setVisibility(tab.equals("项目") || tab.equals("待办")?View.VISIBLE:View.GONE);
        create.setText(tab.equals("项目")?"新建项目":"新建任务");
        JSONArray rows=data.optJSONArray(tab);
        Map<Integer,String> ids=new HashMap<>();
        ArrayList<String[]> cards=new ArrayList<>();
        String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        String group=null;
        int count=0;
        for(int i=0;i<rows.length();i++){
            JSONArray r=rows.optJSONArray(i);
            if(!TextUtils.join(" ",new String[]{r.optString(0),r.optString(1),r.optString(2),r.optString(3),r.optString(4)})
                    .toLowerCase(Locale.ROOT).contains(q))continue;
            String key=r.optString(1);
            if(r.length()==5 && key.matches("[0-9]{4}-[0-9]{2}-.*"))key=key.substring(0,7);
            if(key.isEmpty())key="待补充";
            if(!key.equals(group)){cards.add(new String[]{key});group=key;}
            String detail=r.optString(2)+"  "+r.optString(3);
            if(tab.equals("项目"))detail="负责人  "+(r.optString(2).isEmpty()?"待定":r.optString(2))+"   "+r.optString(3);
            if(r.length()==5)detail=r.optString(1)+"   "+r.optString(4)+"\n"+detail;
            JSONArray keys=data.optJSONObject("recordIds").optJSONArray(tab);
            if(keys!=null)ids.put(cards.size(),keys.optString(i));
            cards.add(new String[]{r.optString(0),detail.trim()});count++;
        }
        summary.setText(tab+"  ·  "+count+" / "+rows.length()+(count==0?"   暂无匹配记录":"   点击查看详情"));
        list.setAdapter(new ArrayAdapter<String[]>(a,android.R.layout.simple_list_item_1,cards){
            public boolean isEnabled(int i){return getItem(i).length>1;}
            public View getView(int i,View old,ViewGroup parent){
                String[] row=getItem(i);
                if(row.length==1){TextView h=label(row[0],15);h.setTextColor(teal);return h;}
                LinearLayout card=box();
                GradientDrawable bg=new GradientDrawable();bg.setCornerRadius(dp(14));bg.setColor(Color.WHITE);card.setBackground(bg);
                TextView head=label(row[0],17);head.setTypeface(Typeface.DEFAULT_BOLD);card.addView(head);
                if(!row[1].isEmpty())card.addView(label(row[1],14));
                return card;
            }
        });
        list.setOnItemClickListener((p,v,i,id)->{
            String[] row=cards.get(i);
            if(row.length!=2)return;
            AlertDialog.Builder detail=new AlertDialog.Builder(a).setTitle(row[0]).setMessage(tab+"  ·  "+findGroup(cards,i)+"\n"+row[1]).setNegativeButton("关闭",null);
            boolean project=tab.equals("项目");
            if(ids.containsKey(i)){
                String key=ids.get(i);
                detail.setPositiveButton(project?"编辑项目":"编辑任务",(d,w)->{
                    try{
                        query.run(project?"readProject":"readTask",new JSONObject().put("id",key).toString(),r->{
                            if(r==null || r.has("error")){notifyUser("记录无法读取，请刷新");return;}
                            editor(r,null,project);
                        });
                    }catch(JSONException e){notifyUser("记录标识无效");}
                });
                if(project)detail.setNeutralButton("新建关联任务",(d,w)->{
                    try{editor(new JSONObject().put("project_id",key),null,false);}catch(JSONException ignored){}
                });
            }
            popup(detail);
        });
    }
    private String findGroup(ArrayList<String[]> rows,int index){
        while(index>0 && rows.get(index).length>1)index--;
        return rows.get(index)[0];
    }
    private LocalDate due(JSONArray row){
        try{return LocalDate.parse(row.optString(1).substring(0,10));}
        catch(RuntimeException invalid){return null;}
    }
    private boolean active(JSONArray row){
        return !Arrays.asList("已取消","已结束","已归档","已完成").contains(row.optString(3));
    }
    private String reminders(){
        int soon=0;
        JSONArray events=data.optJSONArray("赛事");
        for(int i=0;i<events.length();i++){
            JSONArray row=events.optJSONArray(i);
            LocalDate date=due(row);
            if(date==null || !active(row))continue;
            long days=ChronoUnit.DAYS.between(LocalDate.now(),date);
            if(days>=0 && days<=7)soon++;
        }
        return "未来 7 天内截止 "+soon+" 场   ·   官网变化 "+data.optJSONArray("checks").length()+" 项";
    }
    private void calendar(YearMonth month){
        LinearLayout form=box();ScrollView scroll=new ScrollView(a);scroll.addView(form);
        AlertDialog.Builder builder=new AlertDialog.Builder(a).setTitle(month.getYear()+" 年 "+month.getMonthValue()+" 月 · 赛事截止")
            .setView(scroll).setPositiveButton("下月",(x,y)->calendar(month.plusMonths(1)))
            .setNeutralButton("上月",(x,y)->calendar(month.minusMonths(1))).setNegativeButton("返回",null);
        Map<Integer,List<String>> days=new TreeMap<>();
        JSONArray events=data.optJSONArray("赛事");
        int unknown=0;
        for(int i=0;i<events.length();i++){
            JSONArray row=events.optJSONArray(i);
            if(!active(row))continue;
            LocalDate date=due(row);
            if(date==null){unknown++;continue;}
            if(YearMonth.from(date).equals(month))
                days.computeIfAbsent(date.getDayOfMonth(),k->new ArrayList<>()).add(row.optString(0));
        }
        int first=month.atDay(1).getDayOfWeek().getValue()-1;
        LinearLayout week=null;
        for(int i=-7;i<first+month.lengthOfMonth();i++){
            int col=(i+7)%7;
            if(col==0){week=new LinearLayout(a);form.addView(week);}
            int n=i-first+1;
            TextView cell=label(i<0?"一二三四五六日".substring(col,col+1):n<1?"":Integer.toString(n),14);
            cell.setGravity(Gravity.CENTER);cell.setPadding(0,0,0,0);
            if(n>0){
                LocalDate date=month.atDay(n);
                if(date.equals(LocalDate.now()))cell.setBackgroundColor(0xffc6ebe0);
                if(days.containsKey(n)){
                    cell.setTextColor(Color.WHITE);cell.setBackgroundColor(teal);
                    cell.setOnClickListener(v->popup(new AlertDialog.Builder(a).setTitle(date.toString())
                        .setItems(days.get(n).toArray(new String[0]),(d,k)->schedule(date,days.get(n).get(k)))
                        .setNegativeButton("返回",null)));
                }
            }
            week.addView(cell,new LinearLayout.LayoutParams(0,dp(35),1));
        }
        if(days.isEmpty())form.addView(label("本月没有已登记的有效截止日",15));
        for(int n:days.keySet())for(String title:days.get(n)){
            TextView item=label(n+" 日   "+title+"   ›",16);
            item.setTextColor(teal);item.setOnClickListener(v->schedule(month.atDay(n),title));form.addView(item);
        }
        if(unknown>0)form.addView(label("另有 "+unknown+" 场日期待核对，请查看赛事列表",14));
        JSONArray checks=data.optJSONArray("checks");
        if(checks.length()>0)form.addView(label("官网内容有变 · 请核对后手动更新",16));
        for(int i=0;i<checks.length();i++)form.addView(label(checks.optString(i),14));
        popup(builder);
    }
    private void schedule(LocalDate date,String name){
        popup(new AlertDialog.Builder(a).setTitle(name).setMessage(date+" 截止。可交给系统日历选择提醒时间和保存账户。切换应用将锁定管理室。")
            .setPositiveButton("添加至日历",(d,w)->{
                long start=date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
                try{a.startActivity(new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                    .putExtra(CalendarContract.Events.TITLE,name+" · 截止")
                    .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY,true)
                    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME,start)
                    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME,start+86400000L));}
                catch(android.content.ActivityNotFoundException e){notifyUser("未找到可用的系统日历");}
            }).setNegativeButton("取消",null));
    }
    private String[] projectNames(JSONArray projects){
        String[] names=new String[projects.length()+1];names[0]="不关联项目";
        for(int i=0;i<projects.length();i++){
            JSONObject p=projects.optJSONObject(i);
            String id=p.optString("id");
            names[i+1]=p.optString("name")+" · "+p.optString("leader")+"  #"+id.substring(Math.max(0,id.length()-6));
        }
        return names;
    }
    private void projects(){
        JSONArray rows=data.optJSONArray("projects");
        if(rows.length()==0){notifyUser("请先在管理室的项目页创建项目");return;}
        String[] names=projectNames(rows);
        popup(new AlertDialog.Builder(a).setTitle("项目空间")
            .setItems(Arrays.copyOfRange(names,1,names.length),(d,i)->query.run("project",rows.optJSONObject(i).optString("id"),result->{
                if(result==null){notifyUser("项目不可用，请刷新");return;}
                LinearLayout board=box();ScrollView scroll=new ScrollView(a);scroll.addView(board);
                board.addView(label(result.optString("stage")+"  ·  负责人 "+result.optString("leader"),15));
                if(!result.optString("goal").isEmpty())board.addView(label(result.optString("goal"),15));
                int active=result.optInt("active"),done=result.optInt("done");
                board.addView(label("已完成 "+done+" / "+active+" 项 · 不含取消",17));
                ProgressBar bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
                bar.setMax(Math.max(active,1));bar.setProgress(done);board.addView(bar);
                JSONArray tasks=result.optJSONArray("tasks");
                if(tasks.length()==0)board.addView(label("在会议纪要创建任务时可关联本项目",15));
                for(int n=0;n<tasks.length();n++){
                    JSONObject task=tasks.optJSONObject(n);
                    TextView head=label(task.optString("task_status")+"  ·  "+task.optString("name"),16);
                    head.setBackgroundColor(0xffdcf3eb);board.addView(head);
                    board.addView(label(task.optString("leader")+"  /  "+task.optString("deadline")+" 截止\n"+
                        "更新 "+task.optString("last_updated")+(task.optString("feedback").isEmpty()?"":"\n反馈 "+task.optString("feedback")),14));
                }
                popup(new AlertDialog.Builder(a).setTitle(result.optString("title")).setView(scroll).setPositiveButton("关闭",null));
            })).setNegativeButton("返回",null));
    }
    private void brief(){
        query.run("brief","",r->{
            if(r==null){notifyUser("无法读取简报，请重新登录");return;}
            LinearLayout panel=box();ScrollView scroll=new ScrollView(a);scroll.addView(panel);
            JSONArray sections=r.optJSONArray("sections");
            if(sections.length()==0)panel.addView(label("暂无阻塞、逾期或未来七天的截止事项",16));
            for(int i=0;i<sections.length();i++){
                JSONObject part=sections.optJSONObject(i);
                TextView title=label(part.optString("title")+" · "+part.optInt("count"),17);
                title.setBackgroundColor(0xffdff4eb);panel.addView(title);
                JSONArray lines=part.optJSONArray("lines");
                for(int n=0;n<lines.length();n++)panel.addView(label(lines.optString(n),15));
                if(part.optInt("count")>lines.length())panel.addView(label("仅列前十二项，请回工作台查看全部",13));
            }
            popup(new AlertDialog.Builder(a).setTitle("小Win 简报 · "+r.optString("today")).setView(scroll).setPositiveButton("关闭",null));
        });
    }
    private void lookup(){
        Dialog chat=new Dialog(a,android.R.style.Theme_Material_Light_NoActionBar);
        chat.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        chat.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        LinearLayout root=box();root.setBackgroundColor(0xffeff6f5);
        LinearLayout header=new LinearLayout(a);
        add(header,"返回",chat::dismiss);
        TextView title=label("小Win · 本机",17);title.setGravity(Gravity.CENTER);
        header.addView(title,new LinearLayout.LayoutParams(0,-2,2));root.addView(header);
        ScrollView scroll=new ScrollView(a);
        LinearLayout results=box();scroll.addView(results);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        EditText phrase=field("查资料 招新 · 明天的任务 · 第一条");
        CheckBox rank=new CheckBox(a);rank.setText("附相似业务记录 · TF-IDF");rank.setChecked(true);
        rank.setTextColor(ink);root.addView(rank);
        Consumer<String> fill=s->{phrase.setText(s);phrase.setSelection(s.length());phrase.requestFocus();};
        LinearLayout shortcuts=new LinearLayout(a);
        add(shortcuts,"本周任务",()->fill.accept("本周任务"));
        add(shortcuts,"查资料",()->fill.accept("查资料 "));
        add(shortcuts,"起草任务",()->fill.accept("起草任务 明天 "));
        root.addView(shortcuts);
        LinearLayout input=new LinearLayout(a);input.addView(phrase,new LinearLayout.LayoutParams(0,-2,4));
        Button go=new Button(a);go.setText("发送");go.setTextColor(teal);input.addView(go);root.addView(input);
        final JSONObject[] context={new JSONObject()};
        final int[] generation={0};
        Runnable clear=()->{
            generation[0]++;context[0]=new JSONObject();results.removeAllViews();phrase.setText("");go.setEnabled(true);
            results.addView(label("离线助手   /   仅本次会话",19));
            results.addView(label("问「本周任务」，再问「其中阻塞的」或「第一条谁负责」。用 @负责人 或「名称」缩小范围。\n\n输入「查资料 报名」，再问「第一条原文」。\n\n输入「起草任务 明天 整理材料 @负责人」，确认后才会写入。",16));
        };
        add(header,"清空",clear);clear.run();
        go.setOnClickListener(v->{
            String q=phrase.getText().toString().trim();
            if(q.isEmpty()||q.length()>180){phrase.setError("请输入 1 至 180 个字符");return;}
            String payload;
            try{payload=new JSONObject().put("question",q).put("rank",rank.isChecked()).put("context",context[0]).toString();}
            catch(JSONException bad){notifyUser("请清空后重试");return;}
            int request=++generation[0];
            go.setEnabled(false);phrase.setText("");
            query.run("assistant",payload,r->{
                if(!chat.isShowing()||generation[0]!=request)return;
                go.setEnabled(true);
                if(r==null||!r.has("context")){notifyUser("查询失败，请核对登录状态");return;}
                context[0]=r.optJSONObject("context");
                if(results.getChildCount()==2 && results.getChildAt(0) instanceof TextView)results.removeAllViews();
                while(results.getChildCount()>=6)results.removeViewAt(0);
                LinearLayout turn=box();
                GradientDrawable bg=new GradientDrawable();bg.setColor(Color.WHITE);bg.setCornerRadius(dp(15));turn.setBackground(bg);
                LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);layout.bottomMargin=dp(10);
                results.addView(turn,layout);
                TextView question=label(q,17);question.setTextColor(teal);question.setTypeface(Typeface.DEFAULT_BOLD);turn.addView(question);
                turn.addView(label(r.optString("answer"),16));
                JSONArray items=r.optJSONArray("items");
                for(int i=0;i<items.length();i++){
                    JSONObject item=items.optJSONObject(i);
                    Button b=new Button(a);b.setText((i+1)+"   "+item.optString("title")+"  ›");b.setAllCaps(false);
                    b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);b.setTextColor(ink);
                    b.setOnClickListener(x->reviewTask(item.optString("id"),()->notifyUser("已更新，请重新提问查看最新数据")));
                    turn.addView(b);
                }
                JSONObject draft=r.optJSONObject("draft");
                if(draft!=null){
                    turn.addView(label(draft.optString("name")+"  /  "+draft.optString("leader","待定")+"  /  "+draft.optString("deadline","日期待补"),16));
                    Button b=new Button(a);b.setText("核对草稿并补充字段");
                    b.setOnClickListener(x->editor(draft,b,false));turn.addView(b);
                }
                JSONArray hits=r.optJSONArray("hits");
                for(int i=0;i<hits.length();i++){
                    JSONObject h=hits.optJSONObject(i);
                    TextView cite=label("["+ (i+1) +"] "+h.optString("title")+" · "+h.optString("source")+" v"+h.optString("version")+" · 第 "+h.optString("paragraph")+" 段",15);
                    cite.setTextColor(teal);turn.addView(cite);
                    TextView excerpt=label(h.optString("text")+(h.optBoolean("truncated")?"…":""),15);
                    excerpt.setTextIsSelectable(true);turn.addView(excerpt);
                }
                JSONArray similar=r.optJSONArray("similar");
                if(similar!=null&&similar.length()>0){
                    turn.addView(label("相似记录 · 未应用日期筛选",14));
                    for(int i=0;i<similar.length();i++)turn.addView(label(similar.optString(i),14));
                }
                scroll.post(()->scroll.scrollTo(0,turn.getTop()));
            });
        });
        chat.setContentView(root);chat.show();
    }
    private void notes(){
        LinearLayout form=box(); EditText input=field("决议：周五复盘\n待办：整理报名表 @小王 截止2027-01-05");
        input.setSingleLine(false);input.setMinLines(4);input.setMaxLines(6);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12000)});
        form.addView(label("按行提取决议与待办，原文仅本次使用。",14));form.addView(input);
        AlertDialog d=popup(new AlertDialog.Builder(a).setTitle("小Win · 会议纪要")
            .setView(form).setPositiveButton("提取",null).setNegativeButton("关闭",null));
        d.getButton(-1).setOnClickListener(v->query.run("notes",input.getText().toString(),r->{
            if(!d.isShowing())return;
            if(r==null){notifyUser("请检查账号和输入");return;}
            LinearLayout out=box();ScrollView scroll=new ScrollView(a);scroll.addView(out);
            Button minutes=new Button(a);minutes.setText("查看纪要草稿");
            minutes.setOnClickListener(clicked->{
                TextView text=label(r.optString("minutes"),16);text.setTextIsSelectable(true);
                ScrollView page=new ScrollView(a);page.addView(text);
                popup(new AlertDialog.Builder(a).setTitle("会议纪要 · 仅供核对").setView(page).setNegativeButton("关闭",null));
            });out.addView(minutes);
            JSONArray decisions=r.optJSONArray("decisions"),tasks=r.optJSONArray("tasks");
            for(int i=0;i<decisions.length();i++)out.addView(label(decisions.optString(i),16));
            out.addView(label(tasks.length()+" 项待办 · 逐项核对后创建",15));
            for(int i=0;i<tasks.length();i++){
                JSONObject task=tasks.optJSONObject(i);Button b=new Button(a);
                b.setText(task.optString("name")+"\n"+task.optString("leader")+"  "+task.optString("deadline"));
                b.setOnClickListener(x->editor(task,b,false));out.addView(b);
            }
            popup(new AlertDialog.Builder(a).setTitle("提取结果").setView(scroll).setNegativeButton("返回",null));
        }));
    }
    private void reviewTask(String id,Runnable refresh){
        try{
            query.run("readTask",new JSONObject().put("id",id).toString(),r->{
                if(!dialog.isShowing())return;
                if(r==null||!r.has("revision")){notifyUser("记录已变化，请刷新");return;}
                editor(r,null,false,refresh);
            });
        }catch(JSONException e){notifyUser("记录标识无效");}
    }
    private void editor(JSONObject task,Button origin,boolean isProject){
        editor(task,origin,isProject,null);
    }
    private void editor(JSONObject task,Button origin,boolean isProject,Runnable refresh){
        boolean editing=task.has("revision");
        LinearLayout form=box();ScrollView scroll=new ScrollView(a);scroll.addView(form);
        String[] keys=isProject?new String[]{"name","sole_leader","goal","deliverables","risks"}:new String[]{"name","leader","deadline","collaborators","deliverable","acceptance_criteria","dependencies","risks"};
        String[] names=isProject?new String[]{"项目名称","唯一负责人","目标","交付物","风险"}:new String[]{"任务名称","负责人","截止日期 YYYY-MM-DD","协作人（逗号分隔）","交付物","验收标准","依赖","风险"};
        EditText[] fields=new EditText[keys.length];
        for(int i=0;i<keys.length;i++){
            form.addView(label(names[i],14));fields[i]=field(names[i]);
            if(i>=2 && (isProject || i>=4)){fields[i].setSingleLine(false);fields[i].setMaxLines(5);}
            fields[i].setText(task.optString(keys[i]));form.addView(fields[i]);
        }
        JSONArray projects=data.optJSONArray("projects");
        Spinner project=new Spinner(a);
        ArrayList<String> stages=new ArrayList<>(Arrays.asList("创意构思","需求调研","方案设计","实验研发","原型制作","用户测试","商业验证","成果申报","参赛打磨","暂停","终止归档"));
        final String original=task.optString("project_id");
        boolean missing=!original.isEmpty();
        if(isProject){
            form.addView(label("项目阶段",14));
            String stage=task.optString("stage","创意构思");
            if(!stages.contains(stage))stages.add(stage);
            project.setAdapter(new ArrayAdapter<String>(a,android.R.layout.simple_spinner_dropdown_item,stages));
            project.setSelection(stages.indexOf(stage));form.addView(project);
        }else if(projects.length()>0){
            form.addView(label("关联项目（可选）",14));
            project.setAdapter(new ArrayAdapter<String>(a,android.R.layout.simple_spinner_dropdown_item,projectNames(projects)));
            for(int i=0;i<projects.length();i++)if(original.equals(projects.optJSONObject(i).optString("id"))){
                project.setSelection(i+1);missing=false;
            }
            form.addView(project);
        }
        if(missing)form.addView(label("原项目不可用，保存将更新关联，请重新选择",15));
        AlertDialog d=popup(new AlertDialog.Builder(a).setTitle((editing?"编辑":"新建")+(isProject?"项目":"任务")).setView(scroll)
                .setPositiveButton(editing?"保存修改":"确认创建",null).setNegativeButton("取消",null));
        Button go=d.getButton(-1);
        go.setOnClickListener(v->{
            JSONObject row=new JSONObject();
            for(int i=0;i<keys.length;i++){
                String s=fields[i].getText().toString().trim();
                if(s.isEmpty() && (!isProject || i<2)){fields[i].requestFocus();fields[i].setError("请补充"+names[i]);return;}
                try{row.put(keys[i],s);}catch(JSONException e){return;}
            }
            int selected=project.getSelectedItemPosition();
            try{
                if(editing)row.put("id",task.getString("id")).put("revision",task.getString("revision"));
                if(isProject)row.put("stage",stages.get(selected));
            }catch(Exception e){notifyUser("请核对表单");return;}
            if(!isProject && selected>0){
                try{row.put("project_id",projects.getJSONObject(selected-1).getString("id"));}
                catch(JSONException e){notifyUser("请重新选择项目");return;}
            }
            go.setEnabled(false);if(origin!=null)origin.setEnabled(false);
            query.run(isProject?"saveProject":"saveTask",row.toString(),r->{
                if(r==null){d.dismiss();notifyUser("未确认保存，请核对任务列表后再操作");return;}
                if(!r.optBoolean("saved")){go.setEnabled(true);if(origin!=null)origin.setEnabled(true);notifyUser(r.optString("error"));return;}
                d.dismiss();if(refresh!=null)refresh.run();if(origin!=null)origin.setText("已创建 · "+row.optString("name"));notifyUser("已写入本机管理库");
                query.run("board","",updated->{if(updated!=null && dialog.isShowing()){data=updated;tab=isProject?"项目":"待办";search.setText("");render();}});
            });
        });
    }
}
