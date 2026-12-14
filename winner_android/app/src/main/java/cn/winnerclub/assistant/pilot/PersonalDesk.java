package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import java.util.*;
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
    private final int teal=0xff116e65;
    PersonalDesk(LocalHubActivity activity,Executor pool){
        owner=activity;worker=pool;vault=new DraftStore(owner,"personal-plan-v1");
        root=column();plans=column();
        dialog=new Dialog(owner,android.R.style.Theme_Material_Light_NoActionBar);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    private int dp(int n){return Math.round(n*owner.getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(owner);v.setOrientation(1);return v;}
    private TextView text(String value,int size,int color){
        TextView t=new TextView(owner);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        t.setPadding(dp(8),dp(9),dp(8),dp(9));return t;
    }
    private Button action(String title,Runnable run){
        Button b=new Button(owner);b.setText(title);b.setTextColor(teal);b.setAllCaps(false);
        b.setOnClickListener(v->run.run());return b;
    }
    private void message(String text){Toast.makeText(owner,text,Toast.LENGTH_LONG).show();}
    void open(){
        ScrollView scroll=new ScrollView(owner);scroll.addView(root);
        root.setPadding(dp(14),dp(12),dp(14),dp(18));root.setBackgroundColor(0xfff1f6f4);
        LinearLayout bar=new LinearLayout(owner);
        TextView heading=text("我的待办",24,0xff113c40);heading.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(action("返回",dialog::dismiss));root.addView(bar);
        root.addView(text("个人计划  /  仅保存在这台手机",15,teal));
        try{
            String raw=vault.load("list");
            rows=raw.isEmpty()?new JSONArray():new JSONArray(raw);
            root.addView(plans);render();
            root.addView(action("添加个人计划",()->edit(-1)));
        }catch(Exception e){root.addView(text("计划暂不可读，已保留原内容",15,0xff993a35));}
        root.addView(text("群任务  /  需主机在线",17,teal));
        dialog.setContentView(scroll);dialog.show();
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
                        GradientDrawable bg=new GradientDrawable();bg.setColor(Color.WHITE);bg.setCornerRadius(dp(12));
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
    private void render(){
        plans.removeAllViews();int done=0;
        for(int i=0;i<rows.length();i++)if(rows.optJSONObject(i).optBoolean("done"))done++;
        plans.addView(text("已完成 "+done+" / "+rows.length(),14,0xff51676e));
        for(int i=0;i<rows.length();i++){
            final int index=i;JSONObject record=rows.optJSONObject(i);
            LinearLayout line=new LinearLayout(owner);line.setGravity(Gravity.CENTER_VERTICAL);
            CheckBox box=new CheckBox(owner);box.setText(record.optString("title"));box.setTextSize(16);
            box.setChecked(record.optBoolean("done"));
            if(box.isChecked())box.setPaintFlags(box.getPaintFlags()|Paint.STRIKE_THRU_TEXT_FLAG);
            box.setOnClickListener(v->save(index,record.optString("title"),box.isChecked()));
            line.addView(box,new LinearLayout.LayoutParams(0,-2,1));line.addView(action("编辑",()->edit(index)));
            plans.addView(line);
        }
    }
    private void save(int index,String title,boolean done){
        try{
            JSONArray next=new JSONArray(rows.toString());
            if(title==null)next.remove(index);
            else next.put(index<0?next.length():index,new JSONObject().put("title",title).put("done",done));
            vault.save("list",next.toString());rows=next;
        }catch(Exception e){message("未能保存，已保留原计划");}
        render();
    }
    private AlertDialog popup(AlertDialog.Builder builder){
        AlertDialog d=builder.create();d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);d.show();return d;
    }
    private void edit(int index){
        if(index<0 && rows.length()>=100){message("最多保存 100 项，请先整理已完成的计划");return;}
        EditText field=new EditText(owner);field.setHint("要做什么？");field.setSingleLine(true);
        field.setSaveEnabled(false);field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        if(index>=0)field.setText(rows.optJSONObject(index).optString("title"));
        AlertDialog.Builder builder=new AlertDialog.Builder(owner).setTitle("个人计划").setView(field)
                .setPositiveButton("保存",null).setNegativeButton("取消",null);
        if(index>=0)builder.setNeutralButton("删除",(d,w)->popup(new AlertDialog.Builder(owner).setMessage("删除这一项个人计划？")
                .setPositiveButton("确认删除",(x,y)->save(index,null,false)).setNegativeButton("保留",null)));
        AlertDialog d=popup(builder);
        d.getButton(-1).setOnClickListener(v->{
            String value=field.getText().toString().trim();
            if(value.isEmpty()){field.setError("请填写计划");return;}
            save(index,value,index>=0 && rows.optJSONObject(index).optBoolean("done"));d.dismiss();
        });
    }
}
