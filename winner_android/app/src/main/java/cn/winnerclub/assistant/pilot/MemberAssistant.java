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
    private final Map<String,String> links=new LinkedHashMap<>();
    private void record(JSONObject device,String message){
        try{
            String id=device.getString("id");
            JSONObject current=CirclePanel.memberships(owner).optJSONObject(device.getString("group"));
            if(current==null||!id.equals(current.optString("id")))return;
            DraftStore events=new DraftStore(owner,"sync-events-v1");
            String raw=events.load(id);
            JSONArray history=raw.isEmpty()?new JSONArray():new JSONArray(raw);
            history.put(java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm"))+"  "+message);
            while(history.length()>20)history.remove(0);
            events.save(id,history.toString());
        }catch(Exception ignored){/* A local history failure must not change remote submission state. */}
    }
    private void history(){
        try{
            JSONObject all=CirclePanel.memberships(owner);
            DraftStore events=new DraftStore(owner,"sync-events-v1");
            StringBuilder text=new StringBuilder();
            for(Iterator<String> it=all.keys();it.hasNext();){
                String group=it.next(),id=all.getJSONObject(group).getString("id");
                String raw=events.load(id);if(raw.isEmpty())continue;
                text.append("群 ").append(group.substring(0,6)).append("\n");
                JSONArray rows=new JSONArray(raw);
                for(int i=rows.length()-1;i>=0;i--)text.append(rows.getString(i)).append("\n");
                text.append("\n");
            }
            AlertDialog d=new AlertDialog.Builder(owner).setTitle("助手记录 · 每群最近 20 条")
                .setMessage(text.length()==0?"暂无记录":text.toString()).setNegativeButton("关闭",null)
                .setNeutralButton("清除本机记录",(x,w)->{
                    AlertDialog confirm=new AlertDialog.Builder(owner).setMessage("清除本机各群的助手记录？任务和草稿会保留。")
                        .setNegativeButton("取消",null).setPositiveButton("清除",(v,k)->events.clear()).create();
                    secure(confirm);confirm.show();
                }).create();
            secure(d);d.show();
        }catch(Exception e){say("记录暂不可读");}
    }
    private void connectionStatus(){
        try{
            JSONObject all=CirclePanel.memberships(owner);
            StringBuilder body=new StringBuilder();
            for(Iterator<String> it=all.keys();it.hasNext();){
                String group=it.next();JSONObject device=all.getJSONObject(group);
                body.append("群 ").append(group.substring(0,6)).append("   /   设备 ")
                    .append(device.getString("id").substring(0,6)).append("\n")
                    .append(links.getOrDefault(group,"未检查")).append("   ·   本机草稿 ")
                    .append(saved(device).length()).append(" 份\n\n");
            }
            AlertDialog status=new AlertDialog.Builder(owner).setTitle("设备联动 · 本次查询")
                .setMessage(body.length()==0?"请先加入固定群":body.toString()+"状态仅反映本次任务查询。刷新只读取，不会上传草稿。")
                .setNeutralButton("同步记录",(x,y)->history())
                .setPositiveButton("刷新全部",(d,w)->load()).setNegativeButton("返回",null).create();
            secure(status);status.show();status.getButton(-1).setEnabled(remaining==0&&drafts.isEnabled());
        }catch(Exception e){say("无法读取本机设备记录");}
    }
    private TextView summary;
    private EditText query;
    private ListView list;
    private Button refresh,drafts;
    private final ArrayList<NearbyCircle> searches=new ArrayList<>();
    private void stopSearches(){
        for(NearbyCircle search:searches)search.stop();
        searches.clear();
    }
    private DraftStore vault(){return new DraftStore(owner,"feedback-v1");}
    private JSONObject saved(JSONObject device)throws Exception{
        String raw=vault().load(device.getString("id"));
        return raw.isEmpty()?new JSONObject():new JSONObject(raw);
    }
    private String change(Row row,JSONObject draft)throws Exception{
        JSONObject all=saved(row.device);
        if(draft==null)all.remove(row.item.key);
        else all.put(row.item.key,draft.put("version",UUID.randomUUID().toString()));
        vault().save(row.device.getString("id"),all.toString());
        return draft==null?"":draft.getString("version");
    }
    private void drawer(){
        try{
            JSONObject memberships=CirclePanel.memberships(owner);
            ArrayList<Row> records=new ArrayList<>();ArrayList<String> labels=new ArrayList<>();
            for(Iterator<String> it=memberships.keys();it.hasNext();){
                String group=it.next();JSONObject device=memberships.getJSONObject(group);
                JSONObject all=saved(device);
                for(Iterator<String> names=all.keys();names.hasNext();){
                    JSONObject record=all.getJSONObject(names.next());
                    Row row=new Row(group,device,record.getJSONObject("job"),LocalDate.now());
                    records.add(row);labels.add(group.substring(0,6)+" · "+row.item.title);
                }
            }
            if(records.isEmpty()){say("在任务中点「存草稿」，即可离线编辑");return;}
            AlertDialog d=new AlertDialog.Builder(owner).setTitle("本机草稿 · 不自动发送")
                .setItems(labels.toArray(new String[0]),(x,i)->{
                    Row old=records.get(i);
                    for(Row current:rows)if(ActionBrief.sameTask(old.item.group,old.device.optString("id"),old.item.key,
                            current.item.group,current.device.optString("id"),current.item.key)){
                        if(current.item.rank!=6){compose(current);return;}
                        break;
                    }
                    editor(old,true);
                }).setNegativeButton("关闭",null).create();
            secure(d);d.show();
        }catch(Exception e){say("草稿暂不可读，原内容已保留");}
    }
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
        LinearLayout tools=new LinearLayout(owner);
        drafts=button("离线草稿",this::drawer);tools.addView(drafts);
        tools.addView(button("今天做什么",()->query.setText("今天做什么")));
        tools.addView(button("设备状态",this::connectionStatus));
        tools.addView(button("清除筛选",()->query.setText("")));
        tools.addView(button("查资料",()->{
            String term=query.getText().toString().trim();
            owner.startActivity(new android.content.Intent(owner,LibraryActivity.class).putExtra("localTerm",term));
        }));
        HorizontalScrollView strip=new HorizontalScrollView(owner);strip.addView(tools);root.addView(strip);
        summary=new TextView(owner);root.addView(summary);
        query=new EditText(owner);query.setSingleLine();query.setHint("试问「哪些逾期了」或搜任务、群号");
        root.addView(query);query.setSaveEnabled(false);
        query.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        list=new ListView(owner);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int n,int k){}
            public void onTextChanged(CharSequence s,int i,int n,int k){}
            public void afterTextChanged(android.text.Editable s){render();}
        });
        list.setOnItemClickListener((parent,v,pos,id)->compose((Row)parent.getItemAtPosition(pos)));
        dialog.setContentView(root);dialog.setOnDismissListener(d->{active=-1;stopSearches();});dialog.show();load();
    }
    private boolean live(int run){return active==run&&dialog.isShowing()&&!owner.isDestroyed()&&!owner.isFinishing();}
    private void load(){
        stopSearches();int run=++generation;active=run;rows.clear();links.clear();failed="";online=partial=remaining=0;
        LocalDate today=LocalDate.now();
        try{
            JSONObject all=CirclePanel.memberships(owner);remaining=all.length();
            for(Iterator<String> it=all.keys();it.hasNext();){
                String group=it.next();JSONObject device=all.getJSONObject(group);
                links.put(group,"查询中");
                pool.execute(()->fetch(run,group,device,today,true));
            }
        }catch(Exception e){failed="凭证读取失败";}
        render();
    }
    private void fetch(int run,String group,JSONObject device,LocalDate today,boolean discover){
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
                if(!discover){
                    try{CirclePanel.updateAddress(owner,group,device);}catch(Exception e){say("本次已连接，未保存新地址");}
                }
                links.put(group,(discover?"在线":"已重新发现")+" · "+batch.size()+(capped?" 项（部分）":" 项"));
                record(device,links.get(group));
                remaining--;online++;if(capped)partial++;
                rows.addAll(batch);rows.sort(Comparator.comparing(r->r.item));render();
            });
        }catch(Exception ex){
            owner.runOnUiThread(()->{
                if(!live(run))return;
                if(discover && ex instanceof java.io.IOException){
                    links.put(group,"正在查找新地址");
                    NearbyCircle search=new NearbyCircle(owner);searches.add(search);
                    search.find(group,ip->{
                        if(!live(run))return;
                        try{
                            if(ip!=null&&!ip.equals(device.getString("ip"))){
                                JSONObject candidate=new JSONObject(device.toString()).put("ip",ip);
                                pool.execute(()->fetch(run,group,candidate,today,false));return;
                            }
                        }catch(Exception ignored){}
                        record(device,"查询未完成");links.put(group,"未读取，请检查主机和授权");remaining--;failed+=" "+group.substring(0,6);render();
                    });
                }else{record(device,"查询未完成");links.put(group,"未读取，请检查主机和授权");remaining--;failed+=" "+group.substring(0,6);render();}
            });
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
        editor(r,false);
    }
    private void reviewChange(Row current,JSONObject draft)throws Exception{
        JSONObject old=draft.getJSONObject("job");
        StringBuilder diff=new StringBuilder();
        String[] keys={"title","due","state"},labels={"标题","截止","状态"};
        for(int i=0;i<keys.length;i++){
            String before=old.optString(keys[i]),after=current.job.optString(keys[i]);
            if(!before.equals(after))diff.append(labels[i]).append("：").append(before).append(" → ").append(after).append("\n");
        }
        if(diff.length()==0)diff.append("版本发生变化，标题、日期、状态相同。请向主机确认其他变更。\n");
        String body="群 "+current.item.group.substring(0,6)+" · "+current.item.title+"\n"+diff+
            "\n原草稿 · "+draft.optString("progress")+"\n"+draft.optString("fact")+"\n"+draft.optString("next")+
            "\n\n沿用只更新本机草稿的任务版本，仍需核对后手动提交。";
        AlertDialog d=new AlertDialog.Builder(owner).setTitle("任务有更新 · 核对差异").setMessage(body)
            .setNegativeButton("保留原稿",null).setPositiveButton("沿用并编辑",(x,w)->{
                try{
                    JSONObject now=saved(current.device).getJSONObject(current.item.key);
                    if(!now.getString("version").equals(draft.getString("version")))throw new IllegalStateException();
                    now.put("job",snapshot(current));
                    change(current,now);record(current.device,"核对后沿用草稿");editor(current,false);
                }catch(Exception e){say("草稿已变化或无法保存，请重新打开");}
            }).setNeutralButton("查看原稿",(x,w)->{
                try{editor(new Row(current.item.group,current.device,old,LocalDate.now()),true);}
                catch(Exception e){say("原稿暂不可读");}
            }).create();
        secure(d);d.show();
    }
    private JSONObject snapshot(Row row)throws Exception{
        JSONObject job=new JSONObject();
        for(String field:new String[]{"title","key","due","state","revision","pending"})job.put(field,row.job.get(field));
        return job;
    }
    private void editor(Row r,boolean offline){
        JSONObject draft;
        try{draft=saved(r.device).optJSONObject(r.item.key);}
        catch(Exception e){say("无法读取原草稿");return;}
        if(draft!=null&&!draft.optJSONObject("job").optString("revision").equals(r.job.optString("revision"))){
            try{reviewChange(r,draft);}catch(Exception e){say("无法核对任务，原稿已保留");}
            return;
        }
        LinearLayout fields=column();ScrollView scroll=new ScrollView(owner);scroll.addView(fields);
        String[] states={"进行中","阻塞","待验收"};
        Spinner state=new Spinner(owner);
        state.setAdapter(new ArrayAdapter<>(owner,android.R.layout.simple_spinner_dropdown_item,states));
        state.setSelection(r.item.rank==0?1:0);fields.addView(state);
        EditText fact=new EditText(owner),next=new EditText(owner);
        for(EditText field:new EditText[]{fact,next}){
            field.setSaveEnabled(false);field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(180)});
        }
        fact.setHint("进展、卡点或交付物");next.setHint("下一步、所需协助或核验方式");
        if(draft!=null){
            fact.setText(draft.optString("fact"));next.setText(draft.optString("next"));
            state.setSelection(Math.max(0,Arrays.asList(states).indexOf(draft.optString("progress"))));
        }
        if(offline){
            TextView info=new TextView(owner);info.setText("离线、查询中或任务已变化。仅可编辑原稿，请刷新后核对当前任务。");fields.addView(info);
        }
        fields.addView(fact);fields.addView(next);
        AlertDialog form=new AlertDialog.Builder(owner).setTitle(r.item.title).setView(scroll)
            .setNegativeButton("取消",null).setNeutralButton("存草稿",null).setPositiveButton(offline?null:"预览",null).create();
        secure(form);form.show();
        if(draft!=null)fields.addView(button("删除草稿",()->{
            AlertDialog del=new AlertDialog.Builder(owner).setMessage("永久删除这份本机草稿？")
                .setPositiveButton("确认删除",(d,w)->{
                    try{change(r,null);form.dismiss();say("草稿已删除");}catch(Exception e){say("删除失败");}
                }).setNegativeButton("取消",null).create();
            secure(del);del.show();
        }));
        form.getButton(-3).setOnClickListener(v->{
            try{
                String a=fact.getText().toString().trim(),b=next.getText().toString().trim();
                if(a.length()+b.length()>180||a.isEmpty()&&b.isEmpty()){say("请填写 1 至 180 字");return;}
                JSONObject job=snapshot(r);
                change(r,new JSONObject().put("job",job).put("progress",state.getSelectedItem()).put("fact",a).put("next",b));
                form.dismiss();say("已加密保存在本机");
            }catch(Exception e){say("保存失败，请检查空间或清理旧稿");}
        });
        if(offline)return;
        form.getButton(-1).setOnClickListener(v->{
            String progress=(String)state.getSelectedItem();
            try{
                String note=ActionBrief.draft(progress,fact.getText().toString(),next.getText().toString());
                AlertDialog confirm=new AlertDialog.Builder(owner).setTitle("提交给固定群 "+r.item.group)
                    .setMessage(r.item.title+"\n"+progress+"\n\n"+note).setNegativeButton("继续编辑",null)
                    .setPositiveButton("确认提交",(d,w)->{try{
                        JSONObject job=snapshot(r);
                        String version=change(r,new JSONObject().put("job",job).put("progress",progress)
                            .put("fact",fact.getText().toString()).put("next",next.getText().toString()));
                        form.dismiss();submit(r,progress,note,version);
                    }catch(Exception e){say("未能保留草稿，未发送");}}).create();
                secure(confirm);confirm.show();
            }catch(IllegalArgumentException e){say(e.getMessage());}
        });
    }
    private void submit(Row row,String progress,String note,String version){
        int run=++generation;active=run;stopSearches();drafts.setEnabled(false);refresh.setEnabled(false);list.setEnabled(false);query.setEnabled(false);
        summary.setText("正在提交，请勿重复操作");
        pool.execute(()->{
            boolean savedOnHost=false;
            String message="结果未确认，请先核对群内任务，未自动重试";
            try{
                JSONObject device=CirclePanel.memberships(owner).getJSONObject(row.item.group);
                if(!device.getString("id").equals(row.device.getString("id"))||
                   !device.getString("key").equals(row.device.getString("key")))throw new IllegalStateException();
                JSONObject job=new JSONObject().put("action","report").put("key",row.item.key)
                    .put("revision",row.job.getString("revision")).put("progress",progress).put("note",note);
                JSONObject result=Circle.exchange(device,new JSONObject().put("op","jobs").put("job",job));
                if(result.optBoolean("saved")){
                    message="已提交，等待审核";
                    savedOnHost=true;
                }else message="未保存，草稿已保留，请核对任务版本和权限";
            }catch(Exception ignored){}
            String outcome=message;
            boolean confirmed=savedOnHost;
            owner.runOnUiThread(()->{
                record(row.device,confirmed?"反馈已送达":"反馈未确认，请核对");
                String result=outcome;
                if(confirmed)try{
                    JSONObject current=saved(row.device).optJSONObject(row.item.key);
                    if(current!=null&&version.equals(current.optString("version")))change(row,null);
                }catch(Exception e){result="已提交，未清理原稿，请勿重复发送";}
                if(live(run)){say(result);drafts.setEnabled(true);list.setEnabled(true);query.setEnabled(true);load();}
            });
        });
    }
}
