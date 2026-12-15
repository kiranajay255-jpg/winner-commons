package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.Intent;
import android.graphics.Color;
import android.text.*;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.util.concurrent.*;

final class CirclePanel {
    private final LocalActivity owner;
    private final DraftStore store;
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private final Dialog dialog;
    private final TextView status, pinned;
    private final EditText input;
    private final LinearLayout controls;
    private final ListView feed;
    private NearbyCircle nearby;
    private long nextDiscovery;
    private int failures;
    private void recoverAddress(){
        if(closed || nearby!=null || device==null || server!=null)return;
        NearbyCircle scanner=new NearbyCircle(owner);
        nearby=scanner;
        scanner.find(device.optString("group"),ip->{
            nearby=null;
            if(ip==null || closed)return;
            worker.execute(()->{
                try{
                    if(closed || failures==0 || ip.equals(device.getString("ip")))return;
                    JSONObject candidate=new JSONObject(device.toString()).put("ip",ip);
                    Circle.exchange(candidate,new JSONObject().put("op","pull"));
                    if(closed)return;
                    device=candidate;save();failures=0;
                    request("pull","","");
                }catch(Exception ignored){/* Keep the last verified address. */}
            });
        });
    }
    private volatile Circle server;
    private JSONObject device;
    private volatile boolean closed;
    private boolean busy,ready;
    private AlertDialog child;
    private long shown=-1, shownPin=-1, unread;
    private String roster="";
    private JSONArray recent=new JSONArray();
    private volatile boolean paused;
    private static final Object DOWNLOAD_LOCK=new Object();

    private static DraftStore storage(android.content.Context a){return new DraftStore(a,"winner-circles-v1");}
    private static JSONObject saved(DraftStore store)throws Exception{
        String raw=store.load("memberships");
        return raw.isEmpty()?new JSONObject():new JSONObject(raw);
    }
    private static void toast(Activity a,String s){Toast.makeText(a,s,Toast.LENGTH_LONG).show();}
    private static AlertDialog show(AlertDialog.Builder builder){
        AlertDialog d=builder.create();
        d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        d.show();
        return d;
    }
    private static EditText field(Activity a,String hint){
        EditText e=new EditText(a);
        e.setSingleLine(true); e.setSaveEnabled(false);
        e.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setHint(hint);
        return e;
    }
    private static Button button(Activity a,String title,Runnable run){
        Button b=new Button(a); b.setText(title); b.setTextSize(14); b.setAllCaps(false);
        b.setTextColor(0xff105e56); b.setOnClickListener(v->run.run());
        return b;
    }
    static void menu(LocalActivity a){
        try{
            DraftStore store=storage(a);
            JSONObject entries=saved(store);
            LinearLayout list=new LinearLayout(a); list.setOrientation(1);
            ScrollView scroll=new ScrollView(a);scroll.addView(list);
            AlertDialog d=new AlertDialog.Builder(a).setTitle("固定群 · 同一 Wi-Fi").setView(scroll)
                    .setNegativeButton("返回",null).create();
            list.addView(button(a,"扫码加入固定群",()->{
                d.dismiss();
                a.startActivityForResult(new Intent(a,ScanActivity.class).putExtra("prefix",Circle.PREFIX),95);
            }));
            list.addView(button(a,"输入固定群邀请码",()->{
                d.dismiss();
                EditText e=field(a,"winnercircle://join/…");
                show(new AlertDialog.Builder(a).setTitle("仅接受当面提供的邀请码").setView(e)
                        .setPositiveButton("下一步",(x,y)->confirm(a,e.getText().toString().trim()))
                        .setNegativeButton("取消",null));
            }));
            for(Iterator<String> it=entries.keys();it.hasNext();){
                String group=it.next();
                JSONObject item=entries.getJSONObject(group);
                String name=group.substring(0,6)+"  ·  "+item.optString("role")+" "+item.optString("id").substring(0,6);
                list.addView(button(a,"重连 "+name+"  /  "+item.optString("ip"),()->{
                    d.dismiss();connect(a,item,false);
                }));
                list.addView(button(a,"查找附近主机 · "+group.substring(0,6),()->{
                    d.dismiss();
                    NearbyCircle scan=new NearbyCircle(a);
                    AlertDialog wait=show(new AlertDialog.Builder(a).setMessage("正在查找已加入的固定群…")
                        .setNegativeButton("取消",null));
                    wait.setOnDismissListener(x->scan.stop());
                    scan.find(group,ip->{
                        if(!wait.isShowing() || a.isFinishing() || a.isDestroyed())return;
                        wait.dismiss();
                        if(ip==null){toast(a,"未找到主机，请检查网络或手动更改地址");return;}
                        try{connect(a,item.put("ip",ip),false);}
                        catch(Exception ex){toast(a,"无法验证地址");}
                    });
                }));
                list.addView(button(a,"更改地址 / 忘记 "+group.substring(0,6),()->{
                    d.dismiss();
                    EditText ip=field(a,"社长手机的新 IP");ip.setText(item.optString("ip"));
                    show(new AlertDialog.Builder(a).setTitle("更改地址 · 保留原凭证").setView(ip)
                        .setPositiveButton("验证并重连",(x,y)->{
                            try{
                                String addr=ip.getText().toString().trim();
                                RoomLink.parse(RoomLink.PREFIX+addr+"/"+item.getString("key"));
                                connect(a,item.put("ip",addr),false);
                            }catch(Exception ex){toast(a,"请输入局域网 IPv4 地址");}
                        }).setNeutralButton("忘记本机凭证",(x,y)->show(new AlertDialog.Builder(a)
                            .setMessage("将删除本群反馈草稿和订阅，忘记后需要重新邀请。请社长同时移除旧设备。")
                            .setPositiveButton("确认忘记",(v,w)->{
                                try{new DraftStore(a,"sync-events-v1").remove(item.getString("id"));new DraftStore(a,"feedback-v1").remove(item.getString("id"));new DraftStore(a,"resource-watch-v1").remove(item.getString("id"));entries.remove(group);store.save("memberships",entries.toString());}
                                catch(Exception ex){toast(a,"保存失败");}
                            }).setNegativeButton("取消",null))).setNegativeButton("取消",null));
                }));
            }
            d.show();
        }catch(Exception e){toast(a,"无法读取固定群凭证，原文件已保留");}
    }
    static void confirm(LocalActivity a,String value){
        try{
            JSONObject info=Circle.parse(value);
            if(saved(storage(a)).length()>=16){toast(a,"已保存 16 个群，请先忘记不用的群");return;}
            show(new AlertDialog.Builder(a).setTitle("确认加入固定群")
                .setMessage("请当面核对社长手机地址 "+info.getString("ip")+"。本机保存重连凭证，社长手机保留最近 120 条消息。")
                .setPositiveButton("确认加入",(x,y)->connect(a,info,true)).setNegativeButton("取消",null));
        }catch(Exception e){toast(a,"请核对固定群邀请码与本机存储");}
    }
    static JSONObject memberships(android.content.Context owner)throws Exception{return saved(storage(owner));}
    static void updateAddress(android.content.Context owner,String group,JSONObject verified)throws Exception{
        DraftStore store=storage(owner);JSONObject all=saved(store);
        JSONObject item=all.getJSONObject(group);
        if(!item.getString("id").equals(verified.getString("id"))||
            !item.getString("key").equals(verified.getString("key")))throw new java.io.IOException();
        item.put("ip",verified.getString("ip"));store.save("memberships",all.toString());
    }
    static void reconnect(LocalActivity owner,JSONObject device){connect(owner,device,false);}
    private static void connect(LocalActivity a,JSONObject info,boolean join){
        if(a.circle!=null)return;
        a.circle=new CirclePanel(a);
        a.circle.guest(info,join);
    }

    CirclePanel(LocalActivity a){
        owner=a;store=storage(a);
        dialog=new Dialog(a,android.R.style.Theme_Material_Light_NoActionBar);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        LinearLayout root=new LinearLayout(a);root.setOrientation(1);root.setBackgroundColor(0xfff3f8f7);
        int p=(int)(12*a.getResources().getDisplayMetrics().density);
        root.setPadding(p,p,p,p);
        LinearLayout title=new LinearLayout(a);
        title.addView(button(a,"返回",this::close));
        status=new TextView(a);status.setTextColor(0xff104c49);status.setText("正在连接固定群…");
        title.addView(status,new LinearLayout.LayoutParams(0,-2,1));root.addView(title);
        controls=new LinearLayout(a);
        HorizontalScrollView bar=new HorizontalScrollView(a);bar.addView(controls);root.addView(bar);
        pinned=new TextView(a);pinned.setTextColor(0xff955712);pinned.setMaxLines(3);
        root.addView(pinned);
        feed=new ListView(a);feed.setDividerHeight(0);
        root.addView(feed,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout compose=new LinearLayout(a);
        input=field(a,"发消息 · 最多 180 字");
        input.setEnabled(false);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(180)});
        compose.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        compose.addView(button(a,"发送",()->{
            String body=input.getText().toString().trim();
            if(!body.isEmpty())submit("send","body",body);
        }));
        root.addView(compose);
        dialog.setContentView(root);
        dialog.setOnDismissListener(d->close());
        dialog.show();
    }
    private void post(Runnable task){owner.runOnUiThread(()->{if(!closed)task.run();});}
    void host(String ip,JSONObject rows,Circle.Tasks tasks){
        worker.execute(()->{
            try{
                server=new Circle(store,ip,rows,tasks);
                if(closed){server.close();return;}
                post(()->{
                    nearby=new NearbyCircle(owner);
                    nearby.advertise(server.state.optString("group"));
                    for(String role:new String[]{"成员","部长"})
                        controls.addView(button(owner,"邀请"+role,()->invite(role)));
                    controls.addView(button(owner,"任务",()->jobs("list",null,"","",0)));
                    controls.addView(button(owner,"协作看板",this::board));
                    controls.addView(button(owner,"群资料",()->submit("catalog","","")));
                    controls.addView(button(owner,"群资源",this::share));
                    controls.addView(button(owner,"设备管理",this::devices));
                    controls.addView(button(owner,"搜消息",this::history));
                });
                poll();
            }catch(Exception e){post(()->status.setText("无法开启，请检查网络、18465 端口和存储"));}
        });
    }
    private void guest(JSONObject info,boolean join){
        worker.execute(()->{
            try{
                device=info;
                if(join){
                    device=Circle.exchange(info,new JSONObject().put("op","join")).put("ip",info.getString("ip"));
                    save();
                }
                if(closed)return;
                post(()->{
                    controls.addView(button(owner,"任务",()->jobs("list",null,"","",0)));
                    controls.addView(button(owner,"协作看板",this::board));
                    controls.addView(button(owner,"群资料",()->submit("catalog","","")));
                    controls.addView(button(owner,"群资源",()->submit("resource","","")));
                    controls.addView(button(owner,"搜消息",this::history));
                });
                poll();
            }catch(Exception e){post(()->status.setText("入群失败，请核对网络、邀请时限、群容量与存储"));}
        });
    }
    private void save()throws Exception{
        JSONObject entries=saved(store);
        entries.put(device.getString("group"),device);
        store.save("memberships",entries.toString());
    }
    private void poll(){
        worker.scheduleWithFixedDelay(()->request("pull","",""),0,4,TimeUnit.SECONDS);
    }
    private void submit(String op,String key,Object value){
        if(busy || closed)return;
        if(!ready){toast(owner,"请等待重新连接");return;}
        busy=true;
        worker.execute(()->request(op,key,value));
    }
    private void request(String op,String key,Object value){
        if(closed)return;
        try{
            JSONObject req=new JSONObject().put("op",op);
            if(!key.isEmpty())req.put(key,value);
            JSONObject reply=server==null?Circle.exchange(device,req):server.apply(null,req);
            if(op.equals("pull"))failures=0;
            if(op.equals("bind")){
                post(()->toast(owner,reply.optString("error","设备身份已更新")));
                if(reply.has("error"))return;
            }
            if(op.equals("resource")){
                post(()->files(reply.optJSONArray("items"),reply.optJSONObject("item"),false));
                return;
            }
            if(op.equals("jobs")){
                if(device!=null && reply.has("stamp") && !closed){
                    device.put("seenJobs",reply.getString("stamp"));
                    save();
                }
                post(()->{busy=false;jobList(reply);});
                return;
            }
            if(op.equals("catalog")){
                post(()->RoomPanel.directory(owner,reply.optJSONArray("rows")));
                return;
            }
            if(device!=null && shown<0)unread=Math.max(0,reply.getLong("seq")-device.getLong("last"));
            post(()->{
                if(op.equals("send") && input.getText().toString().trim().equals(value))input.setText("");
                display(reply);
            });
        }catch(Exception e){
            if(op.equals("pull") && server==null && ++failures>=2 && android.os.SystemClock.elapsedRealtime()>=nextDiscovery){
                nextDiscovery=android.os.SystemClock.elapsedRealtime()+45000;
                post(this::recoverAddress);
            }
            post(()->{
                if(op.equals("jobs"))busy=false;
                ready=false;
                status.setText("连接中断 · 自动重试中，请检查主机或授权");
                if(!op.equals("pull"))toast(owner,"操作未确认，请重连后核对，未自动重发");
            });
        }finally{if(!op.equals("pull") && !op.equals("jobs"))post(()->busy=false);}
    }
    private void display(JSONObject result){
        ready=true;
        input.setEnabled(true);
        JSONArray log=result.optJSONArray("log");
        recent=log;
        long seq=result.optLong("seq"),pin=result.optLong("pin");
        boolean host=server!=null;
        String name=host?result.optString("group"):device.optString("group");
        if(host)roster=result.optJSONObject("devices").toString();
        status.setText("固定群 "+name.substring(0,6)+" · "+(host?"社长 · 点消息置顶":device.optString("role")+" "+device.optString("id").substring(0,6))
            +(!host && !result.optString("identity").isEmpty()?"\n"+result.optString("identity"):"")
            +(unread>0?"\n重连时有 "+unread+" 条新消息":""));
        if(seq==shown && pin==shownPin)return;
        boolean bottom=shown<0 || feed.getLastVisiblePosition()>=feed.getCount()-2;
        int position=feed.getFirstVisiblePosition();
        shown=seq; shownPin=pin;
        pinned.setText("");
        ArrayList<String> lines=new ArrayList<>();
        for(int i=0;i<log.length();i++){
            JSONObject row=log.optJSONObject(i);
            if(row.optLong("n")==pin)pinned.setText("置顶  ·  "+row.optString("text"));
            lines.add(row.optString("who")+"    "+android.text.format.DateFormat.format("MM-dd HH:mm",row.optLong("time"))+"\n"+row.optString("text"));
        }
        if(lines.isEmpty())lines.add("暂无消息 · 新设备仅可查看加入后的消息");
        feed.setAdapter(new ArrayAdapter<String>(owner,android.R.layout.simple_list_item_1,lines){
            @Override public View getView(int i,View old,ViewGroup parent){
                TextView t=(TextView)super.getView(i,old,parent);
                t.setSingleLine(false);t.setTextSize(16);t.setTextColor(0xff173d40);
                t.setBackgroundColor(i%2==0?Color.WHITE:0xffe5f3ef);t.setPadding(28,20,28,20);
                return t;
            }
        });
        feed.setSelection(bottom?lines.size()-1:position);
        if(host)feed.setOnItemClickListener((p,v,i,l)->{
            if(i>=log.length())return;
            long n=log.optJSONObject(i).optLong("n");
            child=show(new AlertDialog.Builder(owner).setMessage(lines.get(i))
                    .setPositiveButton(n==pin?"取消置顶":"置顶消息",(d,w)->submit("pin","n",n==pin?0:n))
                    .setNegativeButton("返回",null));
        });
        else worker.execute(()->{
            try{device.put("last",seq);save();}
            catch(Exception e){post(()->toast(owner,"未能保存阅读位置"));}
        });
    }
    private void history(){
        JSONArray lines=new JSONArray();
        for(int i=recent.length()-1;i>=0;i--){
            JSONObject row=recent.optJSONObject(i);
            lines.put(row.optString("text")+"\n"+row.optString("who")+" · "+
                android.text.format.DateFormat.format("MM-dd HH:mm",row.optLong("time")));
        }
        RoomPanel.directory(owner,lines,"搜索消息、日期或设备短号");
    }
    private void share(){
        PublicLibrary lib=new PublicLibrary(owner);
        worker.execute(()->{
            try{
                JSONArray rows=lib.list();
                String[] titles=new String[rows.length()];
                for(int i=0;i<titles.length;i++)titles[i]=versionLabel(rows.getJSONObject(i));
                post(()->child=show(new AlertDialog.Builder(owner).setTitle("选择一份公开资料")
                    .setItems(titles,(d,i)->{
                        JSONObject row=rows.optJSONObject(i);
                        child=show(new AlertDialog.Builder(owner).setTitle(row.optString("name"))
                            .setMessage(description(row)+"\n本次开群期间，所有获授权设备可下载此文件。不同版本可同时下载。")
                            .setPositiveButton("确认分享",(x,y)->worker.execute(()->{
                                try{
                                    server.publish(row,lib.resolve(row));
                                    post(()->toast(owner,"已分享 · "+row.optString("name")));
                                }catch(Exception e){post(()->toast(owner,"文件核验失败，未分享"));}
                            })).setNegativeButton("取消",null));
                    }).setNeutralButton("管理分享",(x,y)->files(server.versions(),null,true))
                    .setNegativeButton("返回",null)));
            }catch(Exception e){post(()->toast(owner,"读取本机资源失败"));}
        });
    }
    private String description(JSONObject row){
        return "来源  "+row.optString("source")+"\n许可  "+row.optString("rights")+"\n大小  "+row.optLong("size")+" 字节";
    }
    private void jobs(String action,JSONObject row,String field,String value,int page){
        try{
            JSONObject req=new JSONObject().put("action",action).put("page",page);
            if(row!=null)req.put("key",row.getString("key")).put("revision",row.getString("revision"));
            if(!field.isEmpty())req.put(field,value);
            if(action.equals("report"))req.put("note",row.getString("draft"));
            submit("jobs","job",req);
        }catch(Exception e){toast(owner,"任务信息不完整，请刷新");}
    }
    private void board(){
        if(busy||!ready||closed){toast(owner,"等待本次连接完成");return;}
        busy=true;toast(owner,"正在核对任务版本");
        worker.execute(()->{
            try{
                ArrayList<JSONObject> jobs=new ArrayList<>();
                String stamp=null;int total=-1;
                for(int page=0;page<10&&!closed;page++){
                    JSONObject req=new JSONObject().put("op","jobs").put("job",
                        new JSONObject().put("action","list").put("page",page));
                    JSONObject result=server==null?Circle.exchange(device,req):server.apply(null,req);
                    if(page==0){stamp=result.getString("stamp");total=result.getInt("total");}
                    JSONArray items=result.getJSONArray("jobs");
                    if(!stamp.equals(result.getString("stamp"))||total!=result.getInt("total")||
                        page!=result.getInt("page")||items.length()!=Math.min(30,total-jobs.size()))
                        throw new IllegalStateException();
                    for(int i=0;i<items.length();i++)jobs.add(items.getJSONObject(i));
                    if(jobs.size()==total)break;
                }
                int count=total;
                post(()->{busy=false;showBoard(jobs,count,"全部",null);});
            }catch(Exception e){post(()->{busy=false;toast(owner,"任务已变更或主机不可用，请刷新看板");});}
        });
    }
    private void showBoard(List<JSONObject> jobs,int total,String filter,String target){
        java.time.LocalDate today=java.time.LocalDate.now();
        TreeMap<String,Integer> load=new TreeMap<>();
        ArrayList<JSONObject> visible=new ArrayList<>();
        int pending=0,blocked=0,late=0;
        for(JSONObject row:jobs){
            String who=row.optString("target");
            load.put(who,load.getOrDefault(who,0)+1);
            if(target!=null&&!target.equals(who))continue;
            boolean review=row.optBoolean("pending");
            boolean stuck="阻塞".equals(row.optString("state"))||"阻塞".equals(row.optString("progress"));
            String date=row.optString("due");
            if(date.length()>10)date=date.substring(0,10);
            boolean overdue=ActionBrief.planMatches("逾期",date,false,today);
            if(review)pending++;if(stuck)blocked++;if(overdue)late++;
            if(filter.equals("全部")||filter.equals("待审核")&&review||filter.equals("阻塞")&&stuck||
               filter.equals("逾期")&&overdue||filter.equals("未分派")&&who.isEmpty())visible.add(row);
        }
        visible.sort(Comparator.comparing(r->r.optString("due").isEmpty()?"9999":r.optString("due")));
        LinearLayout content=new LinearLayout(owner);content.setOrientation(1);content.setPadding(22,12,22,12);
        TextView stats=new TextView(owner);stats.setTextSize(16);
        stats.setText((server==null?"我的分派":"管理库未完成任务")+" "+total+
            (total>jobs.size()?" · 只统计前 300 项":"")+"\n"+(server==null?"本设备":target==null?"全部设备":target.isEmpty()?"未分派":"设备 "+target)+
            "  /  待审核 "+pending+"  ·  阻塞 "+blocked+"  ·  逾期 "+late+"\n各项可重叠，按截止日期排列");
        content.addView(stats);
        HorizontalScrollView strip=new HorizontalScrollView(owner);
        LinearLayout modes=new LinearLayout(owner);strip.addView(modes);content.addView(strip);
        for(String mode:new String[]{"全部","待审核","阻塞","逾期","未分派"}){
            if(server==null&&mode.equals("未分派"))continue;
            modes.addView(button(owner,mode,()->{child.dismiss();showBoard(jobs,total,mode,target);}));
        }
        if(server!=null){
            HorizontalScrollView scroller=new HorizontalScrollView(owner);
            LinearLayout people=new LinearLayout(owner);scroller.addView(people);content.addView(scroller);
            people.addView(button(owner,"全部设备",()->{child.dismiss();showBoard(jobs,total,filter,null);}));
            for(String who:load.keySet())people.addView(button(owner,(who.isEmpty()?"未分派":who)+" · "+load.get(who),
                ()->{child.dismiss();showBoard(jobs,total,filter,who);}));
        }
        ListView list=new ListView(owner);ArrayList<String> titles=new ArrayList<>();
        for(JSONObject r:visible)titles.add((r.optBoolean("pending")?"待审核 · ":"")+r.optString("title")+"\n"+
            r.optString("due")+"  "+r.optString("state")+"  "+r.optString("target"));
        list.setAdapter(new ArrayAdapter<>(owner,android.R.layout.simple_list_item_1,titles));
        list.setOnItemClickListener((a,v,i,id)->{child.dismiss();jobDetail(visible.get(i));});
        content.addView(list,new LinearLayout.LayoutParams(-1,(int)(240*owner.getResources().getDisplayMetrics().density)));
        child=show(new AlertDialog.Builder(owner).setTitle("协作看板 · "+filter+" "+visible.size())
            .setView(content).setNegativeButton("关闭",null).setPositiveButton("重新查询",(x,w)->board()));
    }
    private void jobList(JSONObject data){
        if(data.has("error")){toast(owner,data.optString("error"));return;}
        if(data.optBoolean("saved")){
            toast(owner,server==null?"反馈已送达，等待社长确认":"管理库已更新");
            jobs("list",null,"","",0);
            return;
        }
        JSONArray rows=data.optJSONArray("jobs");
        if(rows==null || rows.length()==0){toast(owner,"暂无未完成的任务");return;}
        String[] titles=new String[rows.length()];
        for(int i=0;i<titles.length;i++){
            JSONObject r=rows.optJSONObject(i);
            titles[i]=(r.optBoolean("pending")?"待审核 · ":"")+r.optString("title")+"\n"+
                    r.optString("due")+"  "+r.optString("state")+"  "+r.optString("target");
        }
        int page=data.optInt("page");
        AlertDialog.Builder b=new AlertDialog.Builder(owner).setTitle((server==null?"我的任务":"任务分派")+" · "+data.optInt("total"))
            .setItems(titles,(x,i)->jobDetail(rows.optJSONObject(i))).setNegativeButton("关闭",null);
        if(page>0)b.setNeutralButton("上一页",(x,y)->jobs("list",null,"","",page-1));
        if((page+1)*30<data.optInt("total"))b.setPositiveButton("下一页",(x,y)->jobs("list",null,"","",page+1));
        child=show(b);
    }
    private void jobDetail(JSONObject row){
        String detail=row.optString("due")+"  ·  "+row.optString("state")+
            (row.optString("target").isEmpty()?"\n未分派":"\n设备 "+row.optString("target"))+
            (row.optString("note").isEmpty()?"":"\n"+(row.optBoolean("pending")?"待审核":"上次反馈")+" · "+
                row.optString("progress")+"\n"+row.optString("note"));
        AlertDialog.Builder box=new AlertDialog.Builder(owner).setTitle(row.optString("title"))
                .setMessage(detail).setNegativeButton("返回",null);
        if(server==null){
            box.setPositiveButton("反馈进度",(d,w)->report(row));
        }else{
            box.setPositiveButton("分派设备",(d,w)->assign(row));
            if(row.optBoolean("pending")){
                box.setNeutralButton("审核反馈",(d,w)->{
                    String[] options="待验收".equals(row.optString("progress"))?
                            new String[]{"采纳","需返工","已完成"}:new String[]{"采纳","需返工"};
                    child=show(new AlertDialog.Builder(owner).setTitle("采纳将采用成员反馈的状态")
                        .setItems(options,(x,i)->child=show(new AlertDialog.Builder(owner)
                            .setMessage("确认对「"+row.optString("title")+"」执行「"+options[i]+"」？")
                            .setPositiveButton("确认更新",(u,v)->jobs("review",row,"decision",options[i],0))
                            .setNegativeButton("返回",null))).setNegativeButton("取消",null));
                });
            }
        }
        child=show(box);
    }
    private void assign(JSONObject row){
        try{
            JSONObject list=new JSONObject(roster);
            ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
            for(Iterator<String> it=list.keys();it.hasNext();){
                String uid=it.next();ids.add(uid);labels.add(list.getString(uid)+" · "+uid.substring(0,6));
            }
            if(!row.optString("target").isEmpty()){labels.add("撤回分派");ids.add("");}
            if(labels.isEmpty()){toast(owner,"请先邀请成员加入");return;}
            child=show(new AlertDialog.Builder(owner).setTitle("核对设备短号")
                .setItems(labels.toArray(new String[0]),(x,i)->child=show(new AlertDialog.Builder(owner)
                    .setMessage("任务「"+row.optString("title")+"」\n"+labels.get(i)+
                        "\n分派将共享标题、截止日和状态。重新分派或撤回将清空上次反馈，原业务负责人不变。")
                    .setPositiveButton("确认",(u,v)->jobs(ids.get(i).isEmpty()?"withdraw":"assign",row,"target",ids.get(i),0))
                    .setNegativeButton("取消",null))).setNegativeButton("取消",null));
        }catch(Exception e){toast(owner,"请稍后再试");}
    }
    private void report(JSONObject row){
        String[] progress={"进行中","阻塞","待验收"};
        EditText note=field(owner,"填写进展、困难或交付说明");
        note.setFilters(new InputFilter[]{new InputFilter.LengthFilter(180)});
        int[] index={0};
        child=show(new AlertDialog.Builder(owner).setTitle("提交反馈 · 替换上次说明")
            .setSingleChoiceItems(progress,0,(x,i)->index[0]=i).setView(note)
            .setPositiveButton("提交反馈",null).setNegativeButton("取消",null));
        AlertDialog prompt=child;
        prompt.getButton(-1).setOnClickListener(v->{
            String text=note.getText().toString().trim();
            if(text.isEmpty()){note.setError("请填写说明");return;}
            try{row.put("draft",text);}catch(JSONException e){return;}
            prompt.dismiss();
            jobs("report",row,"progress",progress[index[0]],0);
        });
    }
    private String versionLabel(JSONObject item){
        return item.optString("name")+"  ·  "+item.optString("sha256").substring(0,12);
    }
    private void files(JSONArray entries,JSONObject fallback,boolean host){
        if(entries==null){receive(fallback);return;}
        if(entries.length()==0){toast(owner,"当前没有共享文件");return;}
        String[] titles=new String[entries.length()];
        for(int i=0;i<titles.length;i++){
            JSONObject row=entries.optJSONObject(i);
            if(row==null || !row.optString("sha256").matches("[a-f0-9]{64}")){toast(owner,"版本信息不完整");return;}
            titles[i]=versionLabel(row);
        }
        AlertDialog.Builder b=new AlertDialog.Builder(owner).setTitle(host?"选择要停止的分享":"群文件库 · 最近分享在前")
                .setItems(titles,(d,i)->{
                    JSONObject row=entries.optJSONObject(i);
                    if(!host){receive(row);return;}
                    child=show(new AlertDialog.Builder(owner).setMessage("停止分享 "+titles[i]+"？")
                        .setPositiveButton("停止分享",(x,y)->server.unpublish(row.optString("sha256")))
                        .setNegativeButton("取消",null));
                }).setNegativeButton("返回",null);
        if(host)b.setNeutralButton("全部停止",(x,y)->server.unpublish(null));
        child=show(b);
    }
    private void receive(JSONObject item){
        if(item==null){toast(owner,"社长暂未分享文件");return;}
        String name=LocalPolicy.filename(item.optString("name"));
        if(!LocalPolicy.readable(name)){toast(owner,"不支持此文件");return;}
        child=show(new AlertDialog.Builder(owner).setTitle(name)
            .setMessage(description(item)+"\n请核实分享许可后保存至公开资源中心。继续同一文件将续传，切换文件会丢弃旧进度。")
            .setPositiveButton("下载或续传",(x,y)->download(item,name)).setNegativeButton("返回",null));
    }
    private void download(JSONObject item,String name){
        paused=false;busy=true;
        child=show(new AlertDialog.Builder(owner).setTitle("正在下载").setMessage(name)
                .setCancelable(false).setNegativeButton("暂停",(x,y)->paused=true));
        AlertDialog progress=child;
        worker.execute(()->{
            try{
                synchronized(DOWNLOAD_LOCK){
                    if(closed)return;
                    ResourceParts parts=new ResourceParts(owner.getCacheDir(),item.getString("sha256"),item.getLong("size"));
                    while(parts.offset()<parts.size){
                        if(paused || closed)return;
                        JSONObject req=new JSONObject().put("op","part").put("hash",parts.hash).put("start",parts.offset());
                        JSONObject reply=Circle.exchange(device,req);
                        parts.append(reply.getLong("start"),android.util.Base64.decode(reply.getString("block"),android.util.Base64.NO_WRAP));
                        long done=parts.offset()*100/parts.size;
                        post(()->progress.setMessage(name+"\n"+done+"%"));
                    }
                    if(paused || closed)return;
                    byte[] bytes=parts.finish();
                    new PublicLibrary(owner).add(name,bytes,item.getString("source"),item.getString("rights"));
                    parts.clear();
                    post(()->toast(owner,"校验通过 · 已存入资源中心，相同内容不重复添加"));
                }
            }catch(Exception e){post(()->toast(owner,"下载未完成，请检查分享、网络与容量。重新选择同一文件可续传。"));}
            finally{post(()->{progress.dismiss();busy=false;});}
        });
    }
    private void devices(){
        try{
            JSONObject rows=new JSONObject(roster);
            ArrayList<String> ids=new ArrayList<>(),labels=new ArrayList<>();
            for(Iterator<String> it=rows.keys();it.hasNext();){
                String id=it.next();ids.add(id);labels.add(rows.optString(id)+"  ·  "+id.substring(0,6));
            }
            if(ids.isEmpty()){toast(owner,"暂无已加入设备");return;}
            child=show(new AlertDialog.Builder(owner).setTitle("设备管理 · 成员绑定")
                .setItems(labels.toArray(new String[0]),(d,i)->child=show(new AlertDialog.Builder(owner)
                    .setMessage(labels.get(i)+" · 请当面核对设备短号。绑定后新消息将展示姓名及部门，授权角色不变。")
                    .setNeutralButton("绑定成员",(v,w)->bind(ids.get(i)))
                    .setPositiveButton("解除绑定",(v,w)->binding(ids.get(i),""))
                    .setNegativeButton("移除设备",(v,w)->child=show(new AlertDialog.Builder(owner)
                    .setMessage("移除 "+labels.get(i)+" 并禁止使用原凭证重连？")
                    .setPositiveButton("确认移除",(confirm,which)->submit("revoke","device",ids.get(i)))
                    .setNegativeButton("取消",null))))).setNegativeButton("返回",null));
        }catch(Exception e){toast(owner,"请稍后重试");}
    }
    private void binding(String uid,String person){
        try{submit("bind","binding",new JSONObject().put("device",uid).put("person",person));}
        catch(Exception e){toast(owner,"请重新选择设备");}
    }
    private void bind(String uid){
        JSONObject directory=server.catalog.optJSONObject("_people");
        if(directory==null || directory.length()==0){toast(owner,"请先在管理室添加成员并重开群");return;}
        ArrayList<String> ids=new ArrayList<>(),names=new ArrayList<>();
        for(Iterator<String> it=directory.keys();it.hasNext();){
            String key=it.next();ids.add(key);names.add(directory.optString(key)+" · "+key.substring(0,6));
        }
        child=show(new AlertDialog.Builder(owner).setTitle("选择成员 · 设备 "+uid.substring(0,6))
            .setItems(names.toArray(new String[0]),(x,i)->child=show(new AlertDialog.Builder(owner)
                .setMessage("确认将 "+names.get(i)+" 绑定到 "+uid.substring(0,6)+"？")
                .setPositiveButton("确认绑定",(v,w)->binding(uid,ids.get(i))).setNegativeButton("取消",null)))
            .setNegativeButton("取消",null));
    }
    private void invite(String role){
        String code=server.invite(role);
        LinearLayout box=new LinearLayout(owner);box.setOrientation(1);
        ImageView image=new ImageView(owner);image.setImageBitmap(RoomPanel.qrImage(code));
        image.setAdjustViewBounds(true);box.addView(image);
        TextView manual=new TextView(owner);manual.setText(code);manual.setVisibility(View.GONE);
        box.addView(button(owner,"显示手动邀请码",()->{image.setVisibility(View.GONE);manual.setVisibility(View.VISIBLE);}));
        box.addView(manual);
        child=show(new AlertDialog.Builder(owner).setTitle("邀请"+role+" · 90 秒限一台")
            .setView(box).setNegativeButton("关闭并作废",null));
        child.setOnDismissListener(d->server.cancel(code));
        AlertDialog current=child;
        box.postDelayed(()->{if(current.isShowing())current.dismiss();},90000);
    }
    void close(){
        if(closed)return;
        closed=true;
        if(nearby!=null)nearby.stop();
        if(server!=null)server.close();
        worker.shutdownNow();
        if(child!=null)child.dismiss();
        dialog.dismiss();
        owner.circle=null;
        if(owner instanceof LocalHubActivity)((LocalHubActivity)owner).refreshMessages();
    }
}
