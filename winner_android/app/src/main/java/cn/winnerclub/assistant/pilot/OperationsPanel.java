package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;

/** Read-only dashboard, entirely behind the same session check as the president's desk. */
final class OperationsPanel {
    private final Activity owner;
    private final SmartDesk.Query query;
    private final Dialog dialog;
    private final LinearLayout body,tabs;
    private final ScrollView scroll;
    private final TextView title;
    private final int ink=0xff153e46,teal=0xff0b7569,muted=0xff4e686b,amber=0xffa34a1a;
    private static final String[] LABELS={"总览","跟进","日历","项目","交付","赛事","简报"};
    private static final String[] KEYS={"","risks","events","projects","members","results",""};
    private String period="week";
    private int generation,section,offset;
    private JSONObject data,stats;

    OperationsPanel(Activity owner,SmartDesk.Query query){
        this.owner=owner;this.query=query;
        dialog=new Dialog(owner,android.R.style.Theme_Material_Light_NoActionBar);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root=column();root.setBackgroundColor(0xffedf5f3);
        root.setPadding(dp(14),dp(14),dp(14),dp(10));
        LinearLayout header=new LinearLayout(owner);header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(button("返回",dialog::dismiss));
        header.addView(text("运营驾驶舱",20,ink,true),weight());
        header.addView(button("刷新",this::load));root.addView(header);
        title=text("",15,0xffffffff,true);title.setPadding(dp(14),dp(14),dp(14),dp(14));
        GradientDrawable banner=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xff143650,0xff0a8071});
        banner.setCornerRadius(dp(14));title.setBackground(banner);root.addView(title);
        LinearLayout periods=new LinearLayout(owner);
        periods.addView(button("本周",()->select("week")),weight());
        periods.addView(button("本月",()->select("month")),weight());
        periods.addView(button("生成简报",()->switchTo(6)),weight());root.addView(periods);
        HorizontalScrollView strip=new HorizontalScrollView(owner);tabs=new LinearLayout(owner);
        for(int i=0;i<LABELS.length;i++){
            final int index=i;tabs.addView(button(LABELS[i],()->switchTo(index)));
        }
        strip.addView(tabs);root.addView(strip);
        scroll=new ScrollView(owner);body=column();scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));dialog.setContentView(root);
    }
    void open(){dialog.show();load();}
    private void select(String name){period=name;load();}
    private int dp(int n){return Math.round(n*owner.getResources().getDisplayMetrics().density);}
    private LinearLayout.LayoutParams weight(){return new LinearLayout.LayoutParams(0,-2,1);}
    private LinearLayout column(){LinearLayout box=new LinearLayout(owner);box.setOrientation(1);return box;}
    private TextView text(String s,int size,int color,boolean bold){
        TextView t=new TextView(owner);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);t.setPadding(dp(8),dp(5),dp(8),dp(5));return t;
    }
    private Button button(String s,Runnable run){
        Button b=new Button(owner);b.setText(s);b.setTextColor(teal);b.setAllCaps(false);
        b.setMinimumWidth(0);b.setMinWidth(0);b.setOnClickListener(v->run.run());return b;
    }
    private LinearLayout card(LinearLayout parent){
        LinearLayout c=column();GradientDrawable shape=new GradientDrawable();
        shape.setColor(0xffffffff);shape.setCornerRadius(dp(14));c.setBackground(shape);
        c.setPadding(dp(6),dp(7),dp(6),dp(7));
        LinearLayout.LayoutParams params=parent==body?new LinearLayout.LayoutParams(-1,-2):weight();
        params.setMargins(dp(2),dp(4),dp(2),dp(4));parent.addView(c,params);return c;
    }
    private void metric(LinearLayout row,String label,int value,int target,int color){
        LinearLayout c=card(row);c.addView(text(Integer.toString(value),24,color,true));
        c.addView(text(label+"  ›",14,muted,false));c.setOnClickListener(v->switchTo(target));
    }
    private void bar(LinearLayout c,String label,int count,int total){
        c.addView(text(label+"   "+count+" / "+total,14,ink,false));
        ProgressBar p=new ProgressBar(owner,null,android.R.attr.progressBarStyleHorizontal);
        p.setMax(Math.max(1,total));p.setProgress(count);
        p.setProgressTintList(android.content.res.ColorStateList.valueOf(teal));
        c.addView(p,new LinearLayout.LayoutParams(-1,dp(12)));
    }
    private void load(){
        int request=++generation;data=null;offset=0;body.removeAllViews();title.setText("正在读取管理库…");
        query.run("operations",period,result->{
            if(!dialog.isShowing()||owner.isFinishing()||owner.isDestroyed()||generation!=request)return;
            if(result==null||result.optJSONObject("counts")==null){title.setText("读取失败，请核对社长登录状态后刷新");return;}
            data=result;stats=result.optJSONObject("counts");render();
        });
    }
    private void switchTo(int index){section=index;offset=0;if(data!=null)render();}
    private void overview(){
        LinearLayout row=new LinearLayout(owner);body.addView(row);
        metric(row,"项目",stats.optInt("projects"),3,teal);
        metric(row,"成员",stats.optInt("members"),4,ink);
        metric(row,"赛事",stats.optInt("competitions"),5,teal);
        LinearLayout row2=new LinearLayout(owner);body.addView(row2);
        metric(row2,"需跟进",stats.optInt("risks"),1,amber);
        metric(row2,"本期日程",stats.optInt("events"),2,ink);
        metric(row2,"交付记录",stats.optInt("deliveries"),4,teal);
        LinearLayout c=card(body);c.addView(text("任务进度",17,ink,true));
        bar(c,"全库已完成",stats.optInt("done"),stats.optInt("tasks"));
        bar(c,"本期到期且已完成",stats.optInt("dueDone"),stats.optInt("due"));
        c.addView(text("逾期 "+stats.optInt("overdue")+"   阻塞 "+stats.optInt("blocked")+"   待审核 "+stats.optInt("pending")+
            "   待补日期 "+stats.optInt("undated"),14,amber,false));
        c.addView(text("不含取消任务。风险可重叠，跟进按任务去重。",13,muted,false));
        LinearLayout stages=card(body);stages.addView(text("项目阶段 · 全库",17,ink,true));
        JSONArray counts=data.optJSONArray("stages");
        if(counts.length()==0)stages.addView(text("尚未登记项目",15,muted,false));
        for(int i=0;i<counts.length();i++){
            JSONArray r=counts.optJSONArray(i);bar(stages,r.optString(0),r.optInt(1),stats.optInt("projects"));
        }
    }
    private void render(){
        title.setText(("week".equals(period)?"本周":"本月")+"   "+data.optString("start")+" — "+data.optString("end")+
            "\n社长视图  ·  周期仅影响日历、简报及到期统计");
        for(int i=0;i<LABELS.length;i++){
            Button b=(Button)tabs.getChildAt(i);b.setBackgroundColor(i==section?teal:0xffdcece8);
            b.setTextColor(i==section?0xffffffff:ink);
        }
        body.removeAllViews();scroll.scrollTo(0,0);
        if(section==0){overview();return;}
        if(section==6){
            TextView t=text(data.optString("report"),16,ink,false);t.setTextIsSelectable(true);
            card(body).addView(t);body.addView(text("内部草稿 · 长按选择。请核对姓名和任务内容后自行分享。",14,muted,false));return;
        }
        String[] hints={"","阻塞、逾期、待审核或日期缺失的未完成任务。","按截止日与项目节点排列，同一赛事可有多个日期。",
            "仅计算明确关联的任务。风险统计阻塞或逾期项。","按成员档案中的交付记录条数展示，不折算为工时或积分。",
            "仅列有结果或奖项信息的赛事。填报数量与奖项明细分开核对。"};
        JSONArray rows=data.optJSONArray(KEYS[section]);
        body.addView(text(hints[section]+"   共 "+rows.length()+" 条",14,muted,false));
        if(rows.length()==0)body.addView(text("暂无匹配记录",17,ink,true));
        if(offset>0)body.addView(button("上一页",()->{offset-=30;render();}));
        for(int i=offset;i<Math.min(rows.length(),offset+30);i++){
            JSONArray r=rows.optJSONArray(i);LinearLayout c=card(body);
            if(section==1||section==2){
                c.addView(text(r.optString(0)+"  ·  "+r.optString(1),16,section==1?amber:teal,true));
                c.addView(text(r.optString(2)+"  "+r.optString(3),15,ink,false));
            }else{
                c.addView(text(r.optString(0)+"  ·  "+r.optString(1),16,ink,true));
                if(section==3)bar(c,"完成  ·  风险 "+r.optInt(4)+" 项",r.optInt(2),r.optInt(3));
                if(section==4)c.addView(text("交付记录 "+r.optInt(2)+" 条",15,teal,false));
                if(section==5)c.addView(text("填报数量 "+r.optString(2)+"  /  奖项明细 "+r.optInt(3)+" 条",15,teal,false));
            }
        }
        if(offset+30<rows.length())body.addView(button("下一页",()->{offset+=30;render();}));
    }
}
