package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.time.LocalDate;
import java.util.concurrent.Executor;
import org.json.*;

/** Local checklist and live, device-scoped group assignments are deliberately separate. */
final class PersonalDesk {
    private final LocalHubActivity owner;
    private final Executor worker;
    private final DraftStore vault;
    private final LinearLayout root,plans;
    private final Dialog dialog;
    private JSONArray rows;
    private String filter="";
    private boolean dark;
    private final android.content.SharedPreferences style;
    private final int teal=0xff116e65;
    PersonalDesk(LocalHubActivity activity,Executor pool){
        owner=activity;worker=pool;
        style=owner.getSharedPreferences("desk-style",0);
        dark=style.getBoolean("dark",false);vault=new DraftStore(owner,"personal-plan-v1");
        root=column();plans=column();
        dialog=new Dialog(owner,dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    private int dp(int n){return Math.round(n*owner.getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(owner);v.setOrientation(1);return v;}
    private TextView text(String value,int size,int color){
        TextView t=new TextView(owner);t.setText(value);t.setTextSize(size);t.setTextColor(dark?(color==teal?0xff80e1cc:0xffe4f2ef):color);
        t.setPadding(dp(8),dp(9),dp(8),dp(9));return t;
    }
    private Button action(String title,Runnable run){
        Button b=new Button(dialog.getContext());b.setText(title);b.setTextColor(dark?0xff80e1cc:teal);b.setAllCaps(false);
        b.setOnClickListener(v->run.run());return b;
    }
    private void message(String text){Toast.makeText(owner,text,Toast.LENGTH_LONG).show();}
    void open(){open("");}
    void open(String destination){
        dialog.setOnDismissListener(d->owner.updatePlans());
        ScrollView scroll=new ScrollView(owner);scroll.addView(root);
        root.setPadding(dp(14),dp(12),dp(14),dp(18));root.setBackgroundColor(dark?0xff11272b:0xfff1f6f4);
        LinearLayout bar=new LinearLayout(owner);
        TextView heading=text("个人工作空间",21,0xff113c40);heading.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(action(dark?"浅色":"深色",()->{
            style.edit().putBoolean("dark",!dark).apply();dialog.dismiss();owner.refreshTheme();new PersonalDesk(owner,worker).open();
        }));
        bar.addView(action("返回",dialog::dismiss));root.addView(bar);
        root.addView(text("个人计划  /  仅保存在这台手机",15,teal));
        try{
            String raw=vault.load("list");
            rows=raw.isEmpty()?new JSONArray():new JSONArray(raw);
            LinearLayout tools=new LinearLayout(owner);
            tools.addView(action("添加个人计划",()->edit(-1)));
            tools.addView(action("项目甘特图",()->gantt(LocalDate.now())));
            tools.addView(action("小 Win 周报",this::report));
            tools.addView(action("选日期",()->pick(LocalDate.now(),date->{filter=date.toString();render();})));
            tools.addView(action("七日看板",this::timeline));
            HorizontalScrollView toolStrip=new HorizontalScrollView(owner);toolStrip.addView(tools);root.addView(toolStrip);
            search=new EditText(dialog.getContext());search.setHint("按项目或任务名搜索");search.setSingleLine();
            root.addView(search);
            search.addTextChangedListener(new android.text.TextWatcher(){
                public void beforeTextChanged(CharSequence a,int b,int c,int d){}
                public void onTextChanged(CharSequence a,int b,int c,int d){}
                public void afterTextChanged(android.text.Editable a){keyword=a.toString().trim();render();}
            });
            HorizontalScrollView filters=new HorizontalScrollView(owner);
            LinearLayout chips=new LinearLayout(owner);
            for(String mode:new String[]{"全部","今天","逾期","本周","已完成","未排期"})
                chips.addView(action(mode,()->{filter=mode;render();}));
            filters.addView(chips);root.addView(filters);
            root.addView(plans);render();
        }catch(Exception e){root.addView(text("计划暂不可读，已保留原内容",15,0xff993a35));}
        root.addView(text("群任务  /  需主机在线",17,teal));
        dialog.setContentView(scroll);dialog.show();
        if(rows!=null)switch(destination){
            case "week":timeline();break;
            case "gantt":gantt(LocalDate.now());break;
            case "report":report();break;
            case "add":edit(-1);break;
        }
        try{
            JSONObject all=CirclePanel.memberships(owner);
            if(all.length()==0)root.addView(text("从工作台加入固定群后，可在这里看到分派给本设备的任务。",15,0xff465a60));
            for(Iterator<String> it=all.keys();it.hasNext();){
                String id=it.next();
                LinearLayout section=column();root.addView(section);
                load(all.getJSONObject(id),section,0);
            }
        }catch(Exception e){message("无法读取群凭证");}
    }
    private void load(JSONObject device,LinearLayout section,int page){
        String group=device.optString("group").substring(0,6);
        section.removeAllViews();section.addView(text(group+" · 正在查询…",15,teal));
        worker.execute(()->{
            try{
                JSONObject result=Circle.exchange(device,new JSONObject().put("op","jobs")
                    .put("job",new JSONObject().put("action","list").put("page",page)));
                JSONArray jobs=result.getJSONArray("jobs");
                owner.runOnUiThread(()->{
                    if(!dialog.isShowing())return;
                    section.removeAllViews();
                    section.addView(text("群 "+group+"  ·  "+result.optInt("total")+" 项",16,teal));
                    for(int i=0;i<jobs.length();i++){
                        JSONObject job=jobs.optJSONObject(i);
                        if(job==null)continue;
                        TextView card=text(job.optString("title")+"\n"+job.optString("due")+"   "+
                            (job.optBoolean("pending")?"待审核":job.optString("state")),16,0xff173f43);
                        GradientDrawable bg=new GradientDrawable();bg.setColor(dark?0xff204046:Color.WHITE);bg.setCornerRadius(dp(12));
                        card.setBackground(bg);section.addView(card);
                    }
                    if(page>0)section.addView(action("上一页",()->load(device,section,page-1)));
                    if(result.optInt("total")>(page+1)*30)section.addView(action("下一页",()->load(device,section,page+1)));
                    section.addView(action("进入固定群反馈",()->{dialog.dismiss();CirclePanel.reconnect(owner,device);}));
                });
            }catch(Exception e){owner.runOnUiThread(()->{
                if(!dialog.isShowing())return;
                section.removeAllViews();
                section.addView(action("群 "+group+" · 离线或授权失效，尝试重连",()->{dialog.dismiss();CirclePanel.reconnect(owner,device);}));
            });}
        });
    }
    private EditText search;
    private String keyword="";
    private void pick(LocalDate d,java.util.function.Consumer<LocalDate> use){
        new DatePickerDialog(owner,(v,y,m,day)->use.accept(LocalDate.of(y,m+1,day)),d.getYear(),d.getMonthValue()-1,d.getDayOfMonth()).show();
    }
    private void gantt(LocalDate first){
        LinearLayout body=column();body.setPadding(dp(12),dp(6),dp(12),dp(8));
        body.addView(text("按项目分组 · 仅个人计划\n绿色为排期，灰蓝为完成。点任务编辑日期。",14,teal));
        LinearLayout labels=new LinearLayout(owner);
        for(int i=0;i<7;i++){
            TextView day=text(first.plusDays(i).toString().substring(5).replace("-","/"),11,teal);
            day.setGravity(Gravity.CENTER);day.setPadding(0,dp(8),0,dp(8));
            labels.addView(day,new LinearLayout.LayoutParams(0,-2,1));
        }
        body.addView(labels);
        ScrollView scroll=new ScrollView(owner);LinearLayout list=column();scroll.addView(list);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,dp(300)));
        AlertDialog d=new AlertDialog.Builder(dialog.getContext()).setTitle("项目甘特图 · "+first).setView(body)
            .setNeutralButton("前七天",(x,y)->gantt(first.minusDays(7)))
            .setNegativeButton("关闭",null).setPositiveButton("后七天",(x,y)->gantt(first.plusDays(7))).create();
        TreeMap<String,ArrayList<Integer>> groups=new TreeMap<>();
        int unscheduled=0;
        for(int i=0;i<rows.length();i++){
            JSONObject item=rows.optJSONObject(i);String due=item.optString("due");
            if(due.isEmpty()){unscheduled++;continue;}
            if(!ActionBrief.overlaps(item.optString("start"),due,first,first.plusDays(6)))continue;
            String name=item.optString("project");
            groups.computeIfAbsent(name.isEmpty()?"个人":name,k->new ArrayList<>()).add(i);
        }
        if(groups.isEmpty())list.addView(text("本时段没有已排期计划",16,teal));
        for(String name:groups.keySet()){
            list.addView(text(name,17,teal));
            for(int index:groups.get(name)){
                JSONObject r=rows.optJSONObject(index);String due=r.optString("due"),start=r.optString("start");
                boolean done=r.optBoolean("done");
                TextView title=text((done?"✓ ":"")+r.optString("title")+"\n"+(start.isEmpty()?due:start+" 至 "+due),14,0xff183d42);
                title.setOnClickListener(v->{d.dismiss();edit(index);});list.addView(title);
                LinearLayout rail=new LinearLayout(owner);
                for(int i=0;i<7;i++){
                    LocalDate day=first.plusDays(i);
                    boolean active=ActionBrief.overlaps(start,due,day,day);
                    View bar=new View(owner);
                    bar.setBackgroundColor(active?(done?0xff7d94ab:0xff12a381):(dark?0xff29494b:0xffe0eeea));
                    LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,dp(12),1);
                    cell.setMargins(1,0,1,dp(6));rail.addView(bar,cell);
                }
                list.addView(rail);
            }
        }
        if(unscheduled>0)list.addView(text("未排期 "+unscheduled+" 项，请在计划中设置截止日期",14,teal));
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
    }
    private void timeline(){
        LocalDate today=LocalDate.now();
        LinearLayout content=column();ScrollView scroll=new ScrollView(owner);scroll.addView(content);
        AlertDialog d=new AlertDialog.Builder(dialog.getContext()).setTitle("未来七天 · 个人计划").setView(scroll)
            .setNegativeButton("关闭",null).create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        for(int offset=0;offset<7;offset++){
            String date=today.plusDays(offset).toString();
            StringBuilder tasks=new StringBuilder();int done=0,count=0;
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);
                if(!date.equals(row.optString("due")))continue;
                count++;boolean finished=row.optBoolean("done");if(finished)done++;
                tasks.append(finished?"\n✓ ":"\n○ ").append(row.optString("project")).append("  ").append(row.optString("title"));
            }
            Button day=action((offset==0?"今天  ":"")+date+"   ·   "+done+"/"+count+tasks,()->{
                d.dismiss();filter=date;search.setText("");render();
            });
            day.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);content.addView(day);
        }
        d.show();
    }
    private void report(){
        LocalDate today=LocalDate.now();
        StringBuilder completed=new StringBuilder(),upcoming=new StringBuilder(),late=new StringBuilder();
        for(int i=0;i<rows.length();i++){
            JSONObject r=rows.optJSONObject(i);
            String task="\n• "+r.optString("project")+" "+r.optString("title")+" "+r.optString("due");
            if(r.optBoolean("done")){
                if(ActionBrief.inWeek(r.optString("finished"),today))completed.append(task);
            }else if(ActionBrief.planMatches("逾期",r.optString("due"),false,today))late.append(task);
            else if(ActionBrief.inWeek(r.optString("due"),today))upcoming.append(task);
        }
        String body="本周完成"+section(completed)+"\n\n需要跟进（逾期）"+section(late)+"\n\n本周剩余"+section(upcoming)
            +"\n\n仅据个人计划生成。无完成日期的旧记录未计入本周完成。";
        TextView preview=text(body,16,0xff153c40);preview.setTextIsSelectable(true);
        ScrollView scroll=new ScrollView(owner);scroll.addView(preview);
        popup(new AlertDialog.Builder(dialog.getContext()).setTitle("小 Win · 本周回顾").setView(scroll).setPositiveButton("关闭",null));
    }
    private String section(StringBuilder b){return b.length()==0?"\n暂无记录":b.toString();}
    private void render(){
        plans.removeAllViews();int done=0;
        for(int i=0;i<rows.length();i++)if(rows.optJSONObject(i).optBoolean("done"))done++;
        LocalDate today=LocalDate.now();
        TextView stats=text("",15,teal);plans.addView(stats);
        ProgressBar progress=new ProgressBar(owner,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(Math.max(1,rows.length()));progress.setProgress(done);plans.addView(progress);
        int count=0;
        TreeMap<String,LinearLayout> groups=new TreeMap<>();
        for(int i=0;i<rows.length();i++){
            final int index=i;JSONObject record=rows.optJSONObject(i);
            String name=record.optString("project",""),due=record.optString("due","");
            if(!ActionBrief.planMatches(filter,due,record.optBoolean("done"),today) ||
                !(name+" "+record.optString("title")).toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT)))continue;
            count++;
            if(name.isEmpty())name="个人";
            LinearLayout group=groups.get(name);
            if(group==null){group=column();groups.put(name,group);group.addView(text(name,17,teal));}
            LinearLayout line=new LinearLayout(owner);line.setGravity(Gravity.CENTER_VERTICAL);
            CheckBox box=new CheckBox(dialog.getContext());box.setText(record.optString("title")+(due.isEmpty()?"":"\n"+due));box.setTextSize(16);
            box.setChecked(record.optBoolean("done"));
            if(box.isChecked())box.setPaintFlags(box.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG);
            box.setOnClickListener(v->save(index,record.optString("title"),box.isChecked()));
            line.addView(box,new LinearLayout.LayoutParams(0,-2,1));line.addView(action("编辑",()->edit(index)));
            group.addView(line);
        }
        stats.setText("完成 "+done+" / "+rows.length()+"    ·    "+(filter.isEmpty()?"全部":filter)+"  "+count+" 项");
        for(LinearLayout group:groups.values()){
            GradientDrawable bg=new GradientDrawable();bg.setColor(dark?0xff204046:Color.WHITE);bg.setCornerRadius(dp(14));
            group.setBackground(bg);plans.addView(group);
        }
    }
    private void save(int index,String title,boolean done){
        JSONObject old=rows.optJSONObject(index);
        save(index,title,done,old==null?"":old.optString("project"),old==null?"":old.optString("due"),old==null?"":old.optString("start"));
    }
    private void save(int index,String title,boolean done,String project,String date,String start){
        try{
            JSONArray next=new JSONArray(rows.toString());
            if(title==null)next.remove(index);
            else {
                JSONObject item=index<0?new JSONObject():next.getJSONObject(index);
                if(done&&!item.optBoolean("done"))item.put("finished",LocalDate.now().toString());
                if(!done)item.remove("finished");
                item.put("title",title).put("done",done).put("project",project).put("due",date).put("start",start);
                if(index<0)next.put(item);
            }
            vault.save("list",next.toString());rows=next;
            if(index<0){filter="";search.setText("");}
        }catch(Exception e){message("未能保存，已保留原计划");}
        render();
    }
    private AlertDialog popup(AlertDialog.Builder builder){
        AlertDialog d=builder.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();return d;
    }
    private void edit(int index){
        if(index<0 && rows.length()>=100){message("最多保存 100 项，请先整理已完成的计划");return;}
        EditText field=new EditText(dialog.getContext());field.setHint("要做什么？");field.setSingleLine(true);
        field.setSaveEnabled(false);field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        if(index>=0)field.setText(rows.optJSONObject(index).optString("title"));
        LinearLayout fields=column();fields.addView(field);
        EditText project=new EditText(dialog.getContext());project.setHint("所属项目（可选）");project.setSingleLine();
        project.setSaveEnabled(false);project.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        project.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        if(index>=0)project.setText(rows.optJSONObject(index).optString("project"));
        fields.addView(project);
        String[] due={index<0?"":rows.optJSONObject(index).optString("due")};
        String[] start={index<0?"":rows.optJSONObject(index).optString("start")};
        Button begin=action(start[0].isEmpty()?"设置开始日期（可选）":"起 "+start[0],()->{});
        begin.setOnClickListener(v->pick(start[0].isEmpty()?LocalDate.now():LocalDate.parse(start[0]),d->{
            start[0]=d.toString();begin.setText("起 "+start[0]);
        }));
        fields.addView(begin);
        Button date=action(due[0].isEmpty()?"设置截止日期":due[0],()->{});
        date.setOnClickListener(v->pick(due[0].isEmpty()?LocalDate.now():LocalDate.parse(due[0]),d->{due[0]=d.toString();date.setText(due[0]);}));
        fields.addView(date);fields.addView(action("取消排期",()->{start[0]="";begin.setText("设置开始日期（可选）");due[0]="";date.setText("设置截止日期");}));
        ScrollView form=new ScrollView(owner);form.addView(fields);
        AlertDialog.Builder builder=new AlertDialog.Builder(dialog.getContext()).setTitle("个人计划").setView(form)
                .setPositiveButton("保存",null).setNegativeButton("取消",null);
        if(index>=0)builder.setNeutralButton("删除",(d,w)->popup(new AlertDialog.Builder(owner).setMessage("删除这一项个人计划？")
                .setPositiveButton("确认删除",(x,y)->save(index,null,false)).setNegativeButton("保留",null)));
        AlertDialog d=popup(builder);
        d.getButton(-1).setOnClickListener(v->{
            String value=field.getText().toString().trim();
            if(value.isEmpty()){field.setError("请填写计划");return;}
            if(!start[0].isEmpty()&&(due[0].isEmpty()||start[0].compareTo(due[0])>0)){
                message("请设置不早于开始日期的截止日期");return;
            }
            save(index,value,index>=0 && rows.optJSONObject(index).optBoolean("done"),project.getText().toString().trim(),due[0],start[0]);d.dismiss();
        });
    }
}
