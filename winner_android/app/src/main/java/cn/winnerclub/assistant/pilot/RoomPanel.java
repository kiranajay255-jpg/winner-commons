package cn.winnerclub.assistant.pilot;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.*;
import android.util.Base64;
import android.view.*;
import android.widget.*;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.BitMatrix;
import org.json.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Foreground-only room. Shares a static, prefiltered directory, never the database or WebView. */
final class RoomPanel {
    static final int PICK=92, SAVE=93;
    final LocalActivity owner;
    private final boolean hosting;
    private final JSONObject lists;
    private final Dialog dialog;
    private final LinearLayout root, feed;
    private final TextView status,notice;
    private final ScrollView scroll;
    private final EditText compose;
    private final Button send, attach;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final Set<RoomLink> peers = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean joining = new AtomicBoolean();
    private volatile ServerSocket listener;
    private volatile boolean closed;
    private volatile String invitation;
    private volatile long expires;
    private String address, mine="社长";
    private byte[] saving;
    private JSONArray directory = new JSONArray();
    private AlertDialog qr, approval;
    private final Runnable heartbeat = new Runnable() {
        public void run() {
            if (closed) return;
            enqueue("{\"op\":\"ping\"}");
            main.postDelayed(this,25000);
        }
    };

    private int dp(int n) { return Math.round(n*owner.getResources().getDisplayMetrics().density); }
    private TextView label(String s,int size) {
        TextView t=new TextView(owner);
        t.setText(s); t.setTextSize(size); t.setTextColor(0xff133d43);
        t.setPadding(dp(10),dp(7),dp(10),dp(7));
        return t;
    }
    private Button button(String s,Runnable run) {
        Button b=new Button(owner); b.setText(s); b.setMinWidth(0); b.setMinimumWidth(0);
        b.setOnClickListener(v->run.run()); return b;
    }
    private void column(LinearLayout row,View v) {
        row.addView(v,new LinearLayout.LayoutParams(0,-2,1));
    }
    private void ui(Runnable r) { main.post(()->{ if(!closed && !owner.isFinishing()) r.run(); }); }
    private void note(String text) { ui(()->status.setText(text)); }

    RoomPanel(LocalActivity activity,JSONObject catalog) {
        owner=activity; lists=catalog; hosting=lists!=null;
        dialog = new Dialog(owner,android.R.style.Theme_Material_Light_NoActionBar);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root=new LinearLayout(owner);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(0xfff1f6f5);
        root.setFitsSystemWindows(true);
        LinearLayout top = new LinearLayout(owner);
        top.setGravity(Gravity.CENTER_VERTICAL);
        column(top,label(hosting?"我的协作室":"团队协作室",21));
        top.addView(button("资料",()->showList(directory)));
        top.addView(button(hosting?"结束":"离开",this::close));
        root.addView(top);
        status=label("正在建立加密连接…",14); root.addView(status);
        notice=label("新消息",14);
        notice.setBackgroundColor(0xffd0efe9);
        notice.setVisibility(View.GONE);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(notice);
        if(hosting) root.addView(button("邀请下一位 · 显示二维码",this::invite));
        feed=new LinearLayout(owner); feed.setOrientation(LinearLayout.VERTICAL);
        scroll=new ScrollView(owner); scroll.addView(feed);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout bar=new LinearLayout(owner); bar.setGravity(Gravity.CENTER_VERTICAL);
        compose=new EditText(owner); compose.setMaxLines(3); compose.setHint("输入消息");
        compose.setSaveEnabled(false);
        compose.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(1500)});
        attach=button("文件",this::pick);
        send=button("发送",()->{
            String body=compose.getText().toString().trim();
            if(!body.isEmpty()){ publish(message(body,null)); compose.setText(""); }
        });
        bar.addView(attach); column(bar,compose); bar.addView(send); root.addView(bar);
        send.setEnabled(false); attach.setEnabled(false);
        dialog.setContentView(root); dialog.setOnCancelListener(d->close()); dialog.show();
        main.postDelayed(heartbeat,25000);
        main.postDelayed(this::close,30*60*1000L);
    }

    void host(String ip) {
        address=ip; directory=lists.optJSONArray("社长");
        workers.execute(()->{
            try {
                ServerSocket server=new ServerSocket();
                listener=server;
                server.bind(new InetSocketAddress(ip,RoomLink.PORT),6);
                if(closed){server.close();return;}
                ui(()->{ count(); invite(); });
                while(!closed) {
                    Socket client=server.accept();
                    String key=invitation;
                    if(key==null || elapsed()>=expires || peers.size()>=6 || !joining.compareAndSet(false,true)) {
                        client.close(); continue;
                    }
                    sockets.add(client);
                    workers.execute(()->admit(client,key));
                }
            } catch(Exception e) { note("房间未启动，请检查 Wi-Fi 和端口后重试。"); }
        });
    }

    private long elapsed(){ return SystemClock.elapsedRealtime(); }
    private void count(){
        int n=peers.size();
        status.setText("社长  ·  "+n+" / 6 人在线  ·  前台有效 30 分钟");
        send.setEnabled(n>0); attach.setEnabled(n>0);
    }

    private void invite(){
        if(listener==null || joining.get() || peers.size()>=6) return;
        String key=RoomLink.key();
        String code=RoomLink.PREFIX+address+"/"+key;
        expires=elapsed()+90000; invitation=key;
        LinearLayout panel=new LinearLayout(owner); panel.setOrientation(1);
        panel.addView(label("同一 Wi-Fi 下，打开首页「加入协作室」扫码。90 秒内有效，仅限一台设备。",15));
        ImageView image=new ImageView(owner);
        image.setImageBitmap(qrImage(code));
        panel.addView(image,new LinearLayout.LayoutParams(-1,dp(230)));
        TextView raw=label(code,13); raw.setVisibility(View.GONE);
        panel.addView(button("显示手动邀请码",()->raw.setVisibility(View.VISIBLE)));
        panel.addView(raw);
        ScrollView holder=new ScrollView(owner); holder.addView(panel);
        qr=new AlertDialog.Builder(owner).setTitle("邀请成员").setView(holder).setNegativeButton("关闭",null).create();
        qr.setOnDismissListener(d->{if(key.equals(invitation)) invitation=null;});
        qr.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        qr.show();
        main.postDelayed(()->{if(key.equals(invitation)) qr.dismiss();},90000);
    }

    static Bitmap qrImage(String code){
        try {
            BitMatrix matrix=new QRCodeWriter().encode(code,BarcodeFormat.QR_CODE,620,620);
            int[] pixels=new int[620*620];
            for(int y=0;y<620;y++) for(int x=0;x<620;x++) pixels[y*620+x]=matrix.get(x,y)?0xff103d42:Color.WHITE;
            return Bitmap.createBitmap(pixels,620,620,Bitmap.Config.ARGB_8888);
        } catch(Exception e){return null;}
    }

    private void admit(Socket client,String key) {
        RoomLink link=null;
        boolean allowed=false;
        try {
            link=new RoomLink(client,key,true);
            JSONObject request=new JSONObject(link.read());
            if(!"join".equals(request.getString("op")) || !key.equals(invitation) || elapsed()>=expires) return;
            invitation=null;
            String check=link.check;
            ArrayBlockingQueue<String> answer=new ArrayBlockingQueue<>(1);
            ui(()->{
                if(qr!=null)qr.dismiss();
                approval=new AlertDialog.Builder(owner).setTitle("当面核对  "+check)
                    .setMessage("确认对方屏幕显示同一核对码。成员可看比赛与通知标题，部长还可看项目及成员名录。两者都可收发消息和文件。")
                    .setPositiveButton("成员",(d,w)->answer.offer("成员"))
                    .setNeutralButton("部长",(d,w)->answer.offer("部长"))
                    .setNegativeButton("拒绝",(d,w)->answer.offer("拒绝"))
                    .setOnCancelListener(d->answer.offer("拒绝")).show();
            });
            String role=answer.poll(60,TimeUnit.SECONDS);
            ui(()->{if(approval!=null)approval.dismiss();});
            if(closed || role==null || !("成员".equals(role)||"部长".equals(role)))return;
            String alias=role+" · "+check;
            link.send(new JSONObject().put("op","welcome").put("role",role).put("rows",lists.getJSONArray(role)).toString());
            peers.add(link);
            allowed=true;
            joining.set(false);
            ui(()->{count(); line(alias+" 加入了协作室",null);});
            receive(link,alias);
        } catch(Exception ignored) {
        } finally {
            if(!allowed)joining.set(false);
            disconnect(client,link);
            ui(this::count);
        }
    }

    void join(String[] parts) {
        workers.execute(()->{
            Socket socket=new Socket(); sockets.add(socket);
            RoomLink link=null;
            try {
                socket.connect(new InetSocketAddress(parts[0],RoomLink.PORT),7000);
                link=new RoomLink(socket,parts[1],false);
                link.send("{\"op\":\"join\"}");
                note("请当面核对  "+link.check+"  ·  等待社长批准");
                JSONObject welcome=new JSONObject(link.read());
                if(!"welcome".equals(welcome.getString("op")))throw new IOException();
                String role=welcome.getString("role");
                mine=role+" · "+link.check;
                JSONArray rows=welcome.getJSONArray("rows");
                peers.add(link);
                ui(()->{directory=rows; send.setEnabled(true); attach.setEnabled(true);
                    status.setText(role+"  ·  已加入  ·  离开后清空消息");
                    line("仅限当前房间。不要发送密码或敏感资料。",null);});
                receive(link,"");
            }catch(Exception ignored){
            }finally{
                disconnect(socket,link);
                ui(()->{send.setEnabled(false); attach.setEnabled(false);
                    status.setText("连接结束或邀请无效。请离开后重新扫码。");});
            }
        });
    }

    private void disconnect(Socket s,RoomLink link) {
        if(link!=null){peers.remove(link); link.close();}
        sockets.remove(s); try{s.close();}catch(IOException ignored){}
    }

    private static JSONObject message(String body,String file) {
        try {return new JSONObject().put("op","message").put("body",body).put("file",file);}
        catch(Exception e){throw new IllegalArgumentException(e);}
    }

    private void receive(RoomLink link,String alias)throws Exception{
        long last=0;
        while(!closed) {
            JSONObject src=new JSONObject(link.read());
            if("ping".equals(src.optString("op"))) continue;
            if(!"message".equals(src.getString("op")))throw new IOException();
            String body=src.getString("body");
            String file=src.has("file")?src.getString("file"):null;
            if(body.length()>1500 || (file!=null && file.length()>700000)) throw new IOException();
            if(hosting) {
                if(elapsed()-last<180)continue;
                last=elapsed();
                publish(message(body,file).put("from",alias));
            } else display(src);
        }
    }

    private void publish(JSONObject obj) {
        if(closed)return;
        if(peers.isEmpty()){note("对方已离线，未发送。请重新邀请后重试。");return;}
        if(hosting){
            if(!obj.has("from")) try{obj.put("from","社长");}catch(Exception ignored){}
            display(obj);
        }
        enqueue(obj.toString());
    }
    private void enqueue(String raw){
        if(closed || peers.isEmpty())return;
        RoomLink[] recipients=peers.toArray(new RoomLink[0]);
        writer.execute(()->{for(RoomLink link:recipients)try{link.send(raw);}catch(Exception e){link.close();}});
    }
    private final Runnable hideNotice=()->clearNotice();
    private void clearNotice(){notice.setVisibility(View.GONE);}
    private void display(JSONObject obj){
        String name=obj.optString("from","成员");
        if(name.length()>32)return;
        String content=obj.optString("body");
        byte[] file;
        try {file=obj.has("file")?Base64.decode(obj.getString("file"),Base64.NO_WRAP):null;}
        catch(Exception e){return;}
        if(file!=null && file.length>524288)return;
        ui(()->{
            if(!name.equals(mine)){
                notice.setText(name+(file==null?" 发来一条消息":" 发来一份文件"));
                notice.setVisibility(View.VISIBLE);
                main.removeCallbacks(hideNotice);
                main.postDelayed(hideNotice,2500);
            }
            line(name+"\n"+content,file);
        });
    }
    private void line(String text,byte[] file) {
        TextView bubble=label(text+(file==null?"":"\n↓ 另存文件  ·  "+file.length+" 字节"),16);
        bubble.setBackgroundColor(file==null?Color.WHITE:0xffd2efe7);
        if(file!=null)bubble.setOnClickListener(v->{
            saving=file;
            openPicker(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE,"Winner-"+System.currentTimeMillis()+".bin"),SAVE);
        });
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.setMargins(dp(12),dp(4),dp(12),dp(4));
        feed.addView(bubble,params);
        while(feed.getChildCount()>32)feed.removeViewAt(0);
        scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
    }

    private Intent pickerService(){
        return new Intent(owner,hosting?PickerService.Host.class:PickerService.class);
    }
    private void openPicker(Intent request, int code){
        try {
            owner.startForegroundService(pickerService());
            owner.roomPicking=true;
            owner.startActivityForResult(request,code);
        }catch(RuntimeException ex){
            owner.roomPicking=false;
            owner.stopService(pickerService());
            saving=null;
            note("无法打开文件选择器，请确认前台服务可用后重试。");
        }
    }

    private void pick(){
        openPicker(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*"),PICK);
    }

    void fileResult(int code,Uri uri) {
        owner.stopService(pickerService());
        byte[] data=saving; saving=null;
        if(uri==null || closed)return;
        workers.execute(()->{
            try {
                if(code==SAVE && data!=null){
                    try(OutputStream out=owner.getContentResolver().openOutputStream(uri,"wt")){out.write(data);}
                    note("文件已另存，请先确认来源再打开。");
                } else if(code==PICK) {
                    byte[] payload;
                    try(InputStream in=owner.getContentResolver().openInputStream(uri)){
                        payload=PublicLibrary.read(in,524288);
                    }
                    String mime=owner.getContentResolver().getType(uri);
                    String selected="选中的文件";
                    try(android.database.Cursor cursor=owner.getContentResolver().query(uri,
                            new String[]{android.provider.OpenableColumns.DISPLAY_NAME},null,null,null)){
                        if(cursor!=null && cursor.moveToFirst() && cursor.getString(0)!=null)
                            selected=cursor.getString(0);
                    }catch(Exception ignored){}
                    final String fileName=selected;
                    String info="文件 · "+(mime==null?"未知格式":mime)+" · "+payload.length+" 字节";
                    ui(()->new AlertDialog.Builder(owner).setTitle("发送给当前房间所有人？")
                        .setMessage(fileName+"\n"+info+"\n请核对原文件名。接收方仅看到类型和大小。").setPositiveButton("发送",(d,w)->publish(message(info,Base64.encodeToString(payload,Base64.NO_WRAP))))
                        .setNegativeButton("取消",null).show());
                }
            }catch(Exception e){note("文件操作失败。单个文件上限 512 KiB。");}
        });
    }

    private void showList(JSONArray rows) { directory(owner,rows); }

    static void directory(Activity context,JSONArray rows){
        directory(context,rows,"搜索项目、比赛、成员或通知");
    }
    static void directory(Activity context,JSONArray rows,String hint){
        LinearLayout panel=new LinearLayout(context);panel.setOrientation(1);
        EditText query=new EditText(context);query.setHint(hint);
        query.setSingleLine(true); query.setSaveEnabled(false); panel.addView(query);
        ListView list=new ListView(context); panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        ArrayAdapter<String> adapter=new ArrayAdapter<>(context,android.R.layout.simple_list_item_1);
        list.setAdapter(adapter);
        ArrayList<String> matched=new ArrayList<>();
        Runnable filter=()->{
            adapter.clear(); matched.clear();
            String q=query.getText().toString().toLowerCase(Locale.ROOT);
            for(int i=0;i<rows.length();i++){
                String row=rows.optString(i);
                if(row.toLowerCase(Locale.ROOT).contains(q)){
                    adapter.add(row.split("\n",2)[0]);matched.add(row);
                }
            }
            if(matched.isEmpty())adapter.add("暂无可见资料");
        };
        filter.run();
        query.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){filter.run();}
            public void afterTextChanged(android.text.Editable s){}
        });
        list.setOnItemClickListener((v,item,i,id)->{
            if(i<matched.size())new AlertDialog.Builder(context).setMessage(matched.get(i)).setPositiveButton("关闭",null).show();
        });
        AlertDialog dialog=new AlertDialog.Builder(context).setTitle((hint.startsWith("搜索消息")?"群消息":"资料速览")+"  ·  "+rows.length())
                .setView(panel).setPositiveButton("关闭",null).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getWindow().setLayout(-1,(int)(context.getResources().getDisplayMetrics().heightPixels*.8));
    }

    void close(){
        if(closed)return;
        closed=true; invitation=null;
        if(owner.roomPicking)owner.stopService(pickerService());
        main.removeCallbacksAndMessages(null);
        if(qr!=null)qr.dismiss();
        if(approval!=null)approval.dismiss();
        if(listener!=null)try{listener.close();}catch(IOException ignored){}
        for(Socket socket:sockets)try{socket.close();}catch(IOException ignored){}
        workers.shutdownNow();writer.shutdownNow();
        dialog.dismiss(); feed.removeAllViews(); saving=null; directory=new JSONArray();
        owner.room=null;
    }
}
