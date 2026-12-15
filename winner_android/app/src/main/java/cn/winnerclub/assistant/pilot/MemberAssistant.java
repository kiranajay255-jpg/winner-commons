package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.view.*;
import android.widget.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ExecutorService;
import org.json.*;

/** Foreground-only member view. Each host still authorizes every request. */
final class MemberAssistant {
    private final Activity owner;
    private final ExecutorService pool;
    private final Dialog dialog;
    private final ArrayList<Row> rows=new ArrayList<>();
    private int generation,remaining,online,partial;
    private volatile int active;
    private String failed="";
    private TextView summary;
    private EditText query;
    private ListView list;
    private Button refresh;
    private static final class Row {
        final JSONObject device,job;
        final ActionBrief.Item item;
        Row(String group,JSONObject device,JSONObject job,LocalDate today)throws Exception{
            this.device=device;this.job=job;
            String due=job.optString("due");
            item=new ActionBrief.Item(group,job.getString("key"),job.getString("title"),job.getString("state"),
                due.length()>10?due.substring(0,10):due,job.getBoolean("pending"),today);
        }
        public String toString(){
            return ActionBrief.LABELS[item.rank]+"   /   "+item.group.substring(0,6)+"   ·   "+item.due+
                "\n"+item.title+"  ·  "+item.state+"\n"+item.hint();
        }
    }
    MemberAssistant(Activity owner,ExecutorService pool){
        this.owner=owner;this.pool=pool;
        dialog=new Dialog(owner,android.R.style.Theme_Material_Light_NoActionBar);
        secure(dialog);
    }
    private void secure(Dialog d){d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);}
    private LinearLayout column(){
        LinearLayout c=new LinearLayout(owner);c.setOrientation(1);
        int p=(int)(16*owner.getResources().getDisplayMetrics().density);c.setPadding(p,p,p,p);return c;
    }
    private Button button(String name,Runnable action){
        Button b=new Button(owner);b.setText(name);b.setOnClickListener(v->action.run());return b;
    }
    private void say(String s){Toast.makeText(owner,s,Toast.LENGTH_LONG).show();}
    void open(){
        LinearLayout root=column(),bar=new LinearLayout(owner);
        bar.addView(button("返回",dialog::dismiss));
        TextView title=new TextView(owner);title.setText("小 Win · 跨群助手");title.setTextSize(19);title.setTextColor(0xff12675f);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        refresh=button("刷新",this::load);bar.addView(refresh);root.addView(bar);
        summary=new TextView(owner);root.addView(summary);
        query=new EditText(owner);query.setSingleLine();query.setHint("搜任务、日期、群号前六位或待审核");
        root.addView(query);
        list=new ListView(owner);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int n,int k){}
            public void onTextChanged(CharSequence s,int i,int n,int k){}
            public void afterTextChanged(android.text.Editable s){render();}
        });
        list.setOnItemClickListener((parent,v,pos,id)->compose((Row)parent.getItemAtPosition(pos)));
        dialog.setContentView(root);dialog.setOnDismissListener(d->active=-1);dialog.show();load();
    }
    private boolean live(int run){return active==run&&dialog.isShowing()&&!owner.isDestroyed()&&!owner.isFinishing();}
    private void load(){
        int run=++generation;active=run;rows.clear();failed="";online=partial=remaining=0;
        LocalDate today=LocalDate.now();
        try{
            JSONObject all=CirclePanel.memberships(owner);remaining=all.length();
            for(Iterator<String> it=all.keys();it.hasNext();){
                String group=it.next();JSONObject device=all.getJSONObject(group);
                pool.execute(()->fetch(run,group,device,today));
            }
        }catch(Exception e){failed="凭证读取失败";}
        render();
    }
    private void fetch(int run,String group,JSONObject device,LocalDate today){
        ArrayList<Row> batch=new ArrayList<>();
        try{
            String stamp=null;int total=0;
            for(int page=0;page<10;page++){
                if(active!=run)return;
                JSONObject result=Circle.exchange(device,new JSONObject().put("op","jobs")
                    .put("job",new JSONObject().put("action","list").put("page",page)));
                if(page==0){stamp=result.getString("stamp");total=result.getInt("total");}
                if(!stamp.equals(result.getString("stamp"))||page!=result.getInt("page"))throw new IllegalStateException();
                JSONArray jobs=result.getJSONArray("jobs");
                if(jobs.length()!=Math.min(30,total-batch.size()))throw new IllegalStateException();
                for(int i=0;i<jobs.length();i++)batch.add(new Row(group,device,jobs.getJSONObject(i),today));
                if(batch.size()==total)break;
            }
            boolean capped=batch.size()<total;
            owner.runOnUiThread(()->{
                if(!live(run))return;
                remaining--;online++;if(capped)partial++;
                rows.addAll(batch);rows.sort(Comparator.comparing(r->r.item));render();
            });
        }catch(Exception ex){
            owner.runOnUiThread(()->{if(live(run)){remaining--;failed+=" "+group.substring(0,6);render();}});
        }
    }
    private void render(){
        ArrayList<Row> visible=new ArrayList<>();
        for(Row r:rows)if(r.item.matches(query.getText().toString()))visible.add(r);
        list.setAdapter(new ArrayAdapter<>(owner,android.R.layout.simple_list_item_1,visible));
        refresh.setEnabled(remaining==0);
        summary.setText((online+remaining==0&&failed.isEmpty()?"请在消息页加入固定群":
            "已读 "+online+" 群 · 查询中 "+remaining+" · 显示 "+visible.size()+"/"+rows.size()+" 项")+
            (failed.isEmpty()?"":"\n未读取（离线或数据已变化）"+failed)+
            (partial==0?"":"\n"+partial+" 群仅显示前 300 项，更多请进群查看")+"\n本机规则建议 · 点任务预览反馈");
    }
    private void compose(Row r){
        if(r.item.rank==6){say(r.item.hint());return;}
        LinearLayout fields=column();ScrollView scroll=new ScrollView(owner);scroll.addView(fields);
        String[] states={"进行中","阻塞","待验收"};
        Spinner state=new Spinner(owner);
        state.setAdapter(new ArrayAdapter<>(owner,android.R.layout.simple_spinner_dropdown_item,states));
        state.setSelection(r.item.rank==0?1:0);fields.addView(state);
        EditText fact=new EditText(owner),next=new EditText(owner);
        fact.setHint("进展、卡点或交付物");next.setHint("下一步、所需协助或核验方式");
        fields.addView(fact);fields.addView(next);
        AlertDialog form=new AlertDialog.Builder(owner).setTitle(r.item.title).setView(scroll)
            .setNegativeButton("取消",null).setPositiveButton("预览",null).create();
        secure(form);form.show();
        form.getButton(-1).setOnClickListener(v->{
            String progress=(String)state.getSelectedItem();
            try{
                String note=ActionBrief.draft(progress,fact.getText().toString(),next.getText().toString());
                AlertDialog confirm=new AlertDialog.Builder(owner).setTitle("提交给固定群 "+r.item.group)
                    .setMessage(r.item.title+"\n"+progress+"\n\n"+note).setNegativeButton("继续编辑",null)
                    .setPositiveButton("确认提交",(d,w)->{form.dismiss();submit(r,progress,note);}).create();
                secure(confirm);confirm.show();
            }catch(IllegalArgumentException e){say(e.getMessage());}
        });
    }
    private void submit(Row row,String progress,String note){
        int run=++generation;active=run;refresh.setEnabled(false);list.setEnabled(false);query.setEnabled(false);
        summary.setText("正在提交，请勿重复操作");
        pool.execute(()->{
            String message="结果未确认，请先核对群内任务，未自动重试";
            try{
                JSONObject device=CirclePanel.memberships(owner).getJSONObject(row.item.group);
                if(!device.getString("id").equals(row.device.getString("id"))||
                   !device.getString("key").equals(row.device.getString("key")))throw new IllegalStateException();
                JSONObject job=new JSONObject().put("action","report").put("key",row.item.key)
                    .put("revision",row.job.getString("revision")).put("progress",progress).put("note",note);
                JSONObject result=Circle.exchange(device,new JSONObject().put("op","jobs").put("job",job));
                message=result.optBoolean("saved")?"已提交，等待审核":"未保存，请核对任务版本和权限";
            }catch(Exception ignored){}
            String outcome=message;
            owner.runOnUiThread(()->{if(live(run)){say(outcome);list.setEnabled(true);query.setEnabled(true);load();}});
        });
    }
}
