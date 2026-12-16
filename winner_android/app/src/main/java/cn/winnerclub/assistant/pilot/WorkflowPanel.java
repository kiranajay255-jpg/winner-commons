package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.app.job.JobScheduler;
import android.os.Build;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.Locale;

/** President-only workflow. All edits go through the standard task editor. */
final class WorkflowPanel {
    private final Activity a;
    private final SmartDesk.Query query;
    private final OperationsPanel.Review edit;
    private final OperationsPanel.Draft draft;
    private final Dialog dialog;
    private final Runnable refresh;
    private final LinearLayout body;
    private final ScrollView scroll;
    private final EditText search;
    private final String[] keys={"queue","loads","requests","reviews"};
    private final String[] labels={"规则命中","任务负载","积分表决","同步历史"};
    private final String[] signals={"阻塞","逾期","待审核","临期","缺日期"};
    private final int teal=0xff08766b, ink=0xff163c42;
    private JSONObject data;
    private int tab, offset, generation;

    WorkflowPanel(Activity owner,SmartDesk.Query query,OperationsPanel.Review edit,OperationsPanel.Draft draft,Runnable refresh){
        a=owner;this.query=query;this.edit=edit;this.draft=draft;this.refresh=refresh;
        dialog=new Dialog(a,android.R.style.Theme_Material_Light_NoActionBar);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root=column();root.setBackgroundColor(0xffedf5f3);
        LinearLayout top=new LinearLayout(a);
        button(top,"返回",dialog::dismiss);
        button(top,"编辑规则",this::rules);
        button(top,"复盘提醒",this::reminder);
        root.addView(top);
        LinearLayout tabs=new LinearLayout(a);
        for(int i=0;i<labels.length;i++){
            final int index=i;
            button(tabs,labels[i],()->{tab=index;offset=0;searchClear();render();});
        }
        root.addView(tabs);
        search=new EditText(a);search.setSingleLine();search.setSaveEnabled(false);
        search.setHint("查任务、项目、负责人或标签");search.setTextSize(15);
        search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        search.setOnEditorActionListener((v,id,event)->{offset=0;render();return true;});
        LinearLayout row=new LinearLayout(a);
        row.addView(search,new LinearLayout.LayoutParams(0,-2,3));
        button(row,"筛选",()->{offset=0;render();});root.addView(row);
        scroll=new ScrollView(a);body=column();scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));dialog.setContentView(root);
    }
    private void searchClear(){search.setText("");}
    private LinearLayout column(){
        LinearLayout box=new LinearLayout(a);box.setOrientation(1);box.setPadding(16,12,16,12);return box;
    }
    private void button(LinearLayout row,String label,Runnable action){
        Button b=new Button(a);b.setText(label);b.setMinWidth(0);b.setMinimumWidth(0);
        b.setTextSize(14);b.setTextColor(teal);b.setOnClickListener(v->action.run());
        row.addView(b,new LinearLayout.LayoutParams(0,-2,1));
    }
    private void line(LinearLayout parent,String value,boolean heading){
        TextView t=new TextView(a);t.setText(value);t.setTextSize(heading?17:15);
        t.setTextColor(heading?teal:ink);t.setPadding(8,10,8,10);
        if(heading)t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        parent.addView(t);
    }
    void open(){dialog.show();load(null);}
    private void load(JSONObject rule){
        int n=++generation;data=null;body.removeAllViews();line(body,"正在核对…",true);
        query.run(rule==null?"workflow":"saveRule",rule==null?"":rule.toString(),r->{
            if(n!=generation||!dialog.isShowing()||a.isFinishing()||a.isDestroyed())return;
            if(r==null||!r.has("queue")){
                body.removeAllViews();line(body,"未确认读取或保存，请返回核对登录状态后重试。",false);return;
            }
            data=r;offset=0;render();
        });
    }
    private void changed(){refresh.run();if(dialog.isShowing())load(null);}
    private void render(){
        if(data==null)return;
        body.removeAllViews();scroll.scrollTo(0,0);
        JSONArray rows=data.optJSONArray(keys[tab]), shown=new JSONArray();
        String term=search.getText().toString().trim().toLowerCase(Locale.ROOT);
        for(int i=0;i<rows.length();i++){
            Object value=rows.opt(i);
            String match=value.toString();
            if(tab==0){
                JSONObject r=rows.optJSONObject(i);
                match=r.optString("name")+" "+r.optString("project")+" "+r.optString("leader")+" "+r.optString("tags");
            }
            if(match.toLowerCase(Locale.ROOT).contains(term))shown.put(value);
        }
        JSONObject rule=data.optJSONObject("rule");
        line(body,labels[tab]+"  ·  "+shown.length()+" 条",true);
        String[] tips={"满足任一条件即列出，临期含今天至 "+rule.optInt("days")+" 天后。生成草稿后请核对并确认。",
            "按负责人文本汇总全部未完成任务，同名会合并。优先与风险较少的负责人核对余量，条数不代表工时。",
            "待审优先。票数为同意票与门槛，执行状态以治理模块为准。请回原流程投票。",
            "仅记录本机确认过的无线冲突选择，最近 30 条。"};
        line(body,tips[tab],false);
        if(tab==0){
            LinearLayout repeat=new LinearLayout(a);body.addView(repeat);
            button(repeat,"起草每周例会",()->routine(false));
            button(repeat,"起草月末复盘",()->routine(true));
        }
        if(shown.length()==0)line(body,"当前没有匹配记录",true);
        if(offset>0)buttonRow("上一页",()->{offset-=20;render();});
        for(int i=offset;i<Math.min(offset+20,shown.length());i++){
            LinearLayout card=column();card.setBackgroundColor(0xffffffff);
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=12;body.addView(card,p);
            if(tab==0){task(card,shown.optJSONObject(i));continue;}
            JSONArray r=shown.optJSONArray(i);
            if(tab==1){
                line(card,r.optString(0)+"  ·  未完成 "+r.optInt(1)+" 项",true);
                line(card,"其中阻塞或逾期 "+r.optInt(2)+" 项",false);
            }else if(tab==2){
                String state=r.optString(1).replace("pending","待审").replace("approved","已通过")
                    .replace("rejected","已驳回").replace("withdrawn","已撤回");
                line(card,r.optString(0)+"  ·  "+state,true);
                line(card,r.optString(4)+"    同意 "+r.optInt(2)+" / "+r.optInt(3),false);
            }else{
                line(card,r.optString(0)+"  ·  "+r.optString(2),true);line(card,r.optString(1),false);
            }
        }
        if(offset+20<shown.length())buttonRow("下一页",()->{offset+=20;render();});
    }
    private void routine(boolean monthly){
        try{
            java.time.LocalDate day=java.time.LocalDate.parse(data.getString("tomorrow"));
            day=monthly?day.with(java.time.temporal.TemporalAdjusters.lastDayOfMonth()):
                day.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.FRIDAY));
            JSONObject task=new JSONObject().put("name",(monthly?"月末复盘":"周例会")+" · "+day)
                .put("deadline",day.toString()).put("deliverable",monthly?"月度交付清单与改进计划":"会议纪要和下周行动清单")
                .put("acceptance_criteria","逐项核对负责人、交付物和截止日")
                .put("dependencies","各负责人提交进展").put("risks","未确认的进度需单独标记");
            draft.open(task,this::changed);
        }catch(Exception invalid){toast("日期不可用，请刷新");}
    }
    private void buttonRow(String name,Runnable action){
        LinearLayout row=new LinearLayout(a);body.addView(row);button(row,name,action);
    }
    private String tags(JSONArray values){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<values.length();i++){if(i>0)s.append(" · ");s.append(values.optString(i));}
        return s.toString();
    }
    private void task(LinearLayout card,JSONObject r){
        String reason=tags(r.optJSONArray("tags"));
        line(card,reason+"  |  "+r.optString("name"),true);
        line(card,r.optString("project")+"  "+r.optString("leader")+"  "+r.optString("deadline"),false);
        LinearLayout actions=new LinearLayout(a);card.addView(actions);
        if(!r.optString("id").isEmpty())button(actions,"编辑原任务",()->edit.open(r.optString("id"),this::changed));
        if(!r.optString("name").startsWith("复盘 · "))button(actions,"起草复盘",()->{
            try{
                JSONObject t=new JSONObject().put("name","复盘 · "+r.optString("name"))
                    .put("leader","未指定".equals(r.optString("leader"))?"":r.optString("leader"))
                    .put("deadline",data.optString("tomorrow")).put("project_id",r.optString("project_id"))
                    .put("deliverable","原因、整改动作与复查日期").put("acceptance_criteria","负责人确认并记录复查结果")
                    .put("dependencies",r.optString("name")).put("risks",reason);
                draft.open(t,this::changed);
            }catch(JSONException invalid){toast("无法生成草稿");}
        });
    }
    private void toast(String message){Toast.makeText(a,message,Toast.LENGTH_LONG).show();}
    private void preset(CheckBox[] boxes,EditText days,int window,int... enabled){
        for(CheckBox b:boxes)b.setChecked(false);
        for(int i:enabled)boxes[i].setChecked(true);
        days.setText(Integer.toString(window));
    }
    private void rules(){
        if(data==null)return;
        JSONObject current=data.optJSONObject("rule");
        LinearLayout box=column();CheckBox[] choices=new CheckBox[signals.length];
        for(int i=0;i<signals.length;i++){
            CheckBox b=new CheckBox(a);b.setText(signals[i]);
            b.setChecked(current.optString("signals").contains(signals[i]));choices[i]=b;box.addView(b);
        }
        EditText days=new EditText(a);days.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        days.setText(current.optString("days"));line(box,"提前天数（0 至 30）",false);box.addView(days);
        LinearLayout presets=new LinearLayout(a);
        button(presets,"救急",()->preset(choices,days,0,0,1));
        button(presets,"验收",()->preset(choices,days,3,2,3));
        button(presets,"周巡检",()->preset(choices,days,7,0,1,2,3,4));
        box.addView(presets,0);
        ScrollView s=new ScrollView(a);s.addView(box);
        AlertDialog d=new AlertDialog.Builder(a).setTitle("本机工作流 · 任一条件命中").setView(s)
            .setPositiveButton("保存并执行",null).setNegativeButton("取消",null).create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();
        d.getButton(-1).setOnClickListener(v->{
            JSONArray selected=new JSONArray();
            for(CheckBox b:choices)if(b.isChecked())selected.put(b.getText().toString());
            try{
                int n=Integer.parseInt(days.getText().toString());
                if(n<0||n>30||selected.length()==0)throw new NumberFormatException();
                d.dismiss();tab=0;searchClear();load(new JSONObject().put("signals",selected).put("days",n));
            }catch(Exception invalid){toast("至少选一项，提前天数为 0 至 30");}
        });
    }
    private void reminder(){
        JobScheduler jobs=a.getSystemService(JobScheduler.class);
        boolean scheduled=jobs.getPendingJob(ReminderJob.REVIEW)!=null;
        new AlertDialog.Builder(a).setTitle(scheduled?"已预约 · 重新选择将替换":"一次复盘提醒 · 系统可能延迟")
            .setItems(new String[]{"15 分钟后","1 小时后","24 小时后","取消已预约提醒"},(d,index)->{
                if(index==3){jobs.cancel(ReminderJob.REVIEW);toast("已取消预约");return;}
                if(Build.VERSION.SDK_INT>=33 && a.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0){
                    a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},190);
                    toast("授权后请重新选择提醒时间");return;
                }
                long minutes=new long[]{15,60,1440}[index];
                toast(ReminderJob.scheduleReview(a,minutes*60000L)?"已预约，重启手机后需重设":"未预约，请检查系统通知权限");
            }).setNegativeButton("返回",null).show();
    }
}
