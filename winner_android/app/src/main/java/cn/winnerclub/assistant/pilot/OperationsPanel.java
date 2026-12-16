package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import org.json.*;

/** Decision dashboard, entirely behind the same session check as the president's desk. */
final class OperationsPanel {
    interface Review { void open(String id,Runnable refresh); }
    interface Draft { void open(JSONObject task,Runnable refresh); }
    private final Draft draft;
    private final Review review;
    private final Activity owner;
    private final SmartDesk.Query query;
    private final Dialog dialog;
    private final LinearLayout body,tabs;
    private final ScrollView scroll;
    private final TextView title;
    private final int ink=0xff153e46,teal=0xff0b7569,muted=0xff4e686b,amber=0xffa34a1a;
    private static final String[] LABELS={"总览","跟进","日历","项目","交付","赛事","简报","决策","趋势","行动"};
    private static final String[] KEYS={"","risks","events","projects","members","results","","health","","actions"};
    private String period="week";
    private int generation,section,offset;
    private JSONObject data,stats;

    OperationsPanel(Activity owner,SmartDesk.Query query,Review review,Draft draft){
        this.draft=draft;
        this.review=review;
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
    private void trend(){
        JSONArray days=data.optJSONArray("trend");
        LinearLayout c=card(body);
        c.addView(text("需跟进任务 · 最近 14 个记录日",17,ink,true));
        c.addView(text("打开或刷新时更新，同日保留最新数值。空缺日期不补零。",14,muted,false));
        int peak=1;
        for(int i=Math.max(0,days.length()-14);i<days.length();i++)
            peak=Math.max(peak,days.optJSONArray(i).optInt(4));
        if(days.length()==1)c.addView(text("已建立基线，下一个记录日可比较变化。",15,teal,true));
        for(int i=days.length()-1;i>=Math.max(0,days.length()-14);i--){
            JSONArray day=days.optJSONArray(i);
            int count=day.optInt(4);
            String delta="";
            if(i>0){
                int diff=count-days.optJSONArray(i-1).optInt(4);
                delta="   较前次 "+(diff>0?"+":"")+diff;
            }
            c.addView(text(day.optString(0)+"   "+count+" 项"+delta,15,ink,true));
            ProgressBar p=new ProgressBar(owner,null,android.R.attr.progressBarStyleHorizontal);
            p.setMax(peak);p.setProgress(count);p.setProgressTintList(android.content.res.ColorStateList.valueOf(teal));
            c.addView(p,new LinearLayout.LayoutParams(-1,dp(12)));
            c.addView(text("未完成 "+day.optInt(1)+"   逾期 "+day.optInt(2)+"   阻塞 "+day.optInt(3),14,muted,false));
        }
    }
    private void overview(){
        LinearLayout guide=card(body);
        JSONArray actions=data.optJSONArray("actions");
        JSONArray first=actions.optJSONArray(0);
        guide.addView(text(first==null?"小Win · 暂无任务提醒":"小Win · "+first.optString(0)+"  /  "+first.optString(1),16,ink,true));
        guide.addView(button("执行中心  ·  规则与复盘  ›",()->new WorkflowPanel(owner,query,review,draft,this::load).open()));
        LinearLayout quick=new LinearLayout(owner);guide.addView(quick);
        quick.addView(button("行动 "+actions.length(),()->switchTo(9)),weight());
        quick.addView(button("项目健康",()->switchTo(7)),weight());
        quick.addView(button("看趋势",()->switchTo(8)),weight());
        if(data.optInt("conflicts")>0)guide.addView(text("本轮无线同步有 "+data.optInt("conflicts")+" 项冲突，请先回到同步页复核。",14,amber,true));
        if(data.optInt("pointsPending")>0)guide.addView(button("待审积分日志 "+data.optInt("pointsPending")+" 条 · 查看交付",()->switchTo(4)));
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
        if(section==8){trend();return;}
        if(section==6){
            TextView t=text(data.optString("report"),16,ink,false);t.setTextIsSelectable(true);
            card(body).addView(t);body.addView(text("内部草稿 · 长按选择。请核对姓名和任务内容后自行分享。",14,muted,false));return;
        }
        String[] hints={"","阻塞、逾期、待审核或日期缺失的未完成任务。","按截止日与项目节点排列，同一赛事可有多个日期。",
            "仅计算明确关联的任务。风险统计阻塞或逾期项。","按成员档案中的交付记录条数展示，不折算为工时或积分。",
            "仅列有结果或奖项信息的赛事。填报数量与奖项明细分开核对。","","从 100 分扣减，最低 0 分。按监测规则排序，排除暂停及终止归档。分数不代表延期概率。","",
            "按阻塞、逾期、待审核、三天内到期、缺日期排序。每项任务只显示首要建议，编辑后需手动保存。"};
        JSONArray rows=data.optJSONArray(KEYS[section]);
        body.addView(text(hints[section]+"   共 "+rows.length()+" 条",14,muted,false));
        if(rows.length()==0)body.addView(text("暂无匹配记录",17,ink,true));
        if(offset>0)body.addView(button("上一页",()->{offset-=30;render();}));
        for(int i=offset;i<Math.min(rows.length(),offset+30);i++){
            JSONArray r=rows.optJSONArray(i);LinearLayout c=card(body);
            if(section==7){
                int score=r.optInt(1);
                c.addView(text(r.optString(0)+"  ·  "+r.optString(3),16,ink,true));
                if(score>=0)bar(c,"健康度",score,100);
                else c.addView(text("资料不足，暂不评分",15,muted,true));
                c.addView(text(r.optString(2),14,score<100?amber:teal,false));
            }else if(section==9){
                c.addView(text(r.optString(0)+"  ·  "+r.optString(1),16,ink,true));
                c.addView(text(r.optString(2)+"   "+r.optString(3),15,muted,false));
                if(!r.optString(4).isEmpty())c.addView(button("核对并编辑任务",()->review.open(r.optString(4),()->{
                    if(dialog.isShowing())load();
                })));
            }else if(section==1||section==2){
                c.addView(text(r.optString(0)+"  ·  "+r.optString(1),16,section==1?amber:teal,true));
                c.addView(text(r.optString(2)+"  "+r.optString(3),15,ink,false));
            }else{
                c.addView(text(r.optString(0)+"  ·  "+r.optString(1),16,ink,true));
                if(section==3)bar(c,"完成  ·  风险 "+r.optInt(4)+" 项",r.optInt(2),r.optInt(3));
                if(section==4)c.addView(text("交付记录 "+r.optInt(2)+" 条   待审积分日志 "+r.optInt(3)+" 条",15,teal,false));
                if(section==5)c.addView(text("填报数量 "+r.optString(2)+"  /  奖项明细 "+r.optInt(3)+" 条",15,teal,false));
            }
        }
        if(offset+30<rows.length())body.addView(button("下一页",()->{offset+=30;render();}));
    }
}
