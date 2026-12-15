package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import android.os.SystemClock;

/** Short authenticated exchanges. Only the host writes the shared log. */
final class Circle implements Closeable {
    static final int PORT=18465;
    static final String PREFIX="winnercircle://join/";
    interface Tasks {JSONObject run(String group,String device,JSONObject request)throws Exception;}
    final Tasks tasks;
    private final LinkedHashMap<String,JSONObject> offers=new LinkedHashMap<>();
    private final Map<String,File> files=new HashMap<>();
    synchronized void publish(JSONObject row,File source)throws Exception{
        if(closed)throw new IOException();
        JSONObject info=new JSONObject();
        for(String k:new String[]{"name","size","source","rights","sha256"})info.put(k,row.get(k));
        String hash=info.getString("sha256");
        files.put(hash,source);
        offers.remove(hash);offers.put(hash,info);
    }
    synchronized void unpublish(String key){
        if(key==null){offers.clear();files.clear();}
        else{offers.remove(key);files.remove(key);}
    }
    private synchronized String resourceStamp() throws Exception {
        byte[] hash=java.security.MessageDigest.getInstance("SHA-256")
            .digest(versions().toString().getBytes(StandardCharsets.UTF_8));
        return java.util.Base64.getEncoder().encodeToString(hash);
    }
    synchronized JSONArray versions(){
        ArrayList<JSONObject> newest=new ArrayList<>(offers.values());
        Collections.reverse(newest);
        return new JSONArray(newest);
    }
    final DraftStore vault;
    final String scope;
    final JSONObject catalog;
    final ServerSocket listener=new ServerSocket();
    final Set<Socket> active=ConcurrentHashMap.newKeySet();
    final ThreadPoolExecutor workers=new ThreadPoolExecutor(0,5,10,TimeUnit.SECONDS,
            new SynchronousQueue<Runnable>());
    JSONObject state;
    String ticket="", secret="", role;
    long expires;
    volatile boolean closed;

    Circle(DraftStore store,String ip,JSONObject rows,Tasks tasks) throws Exception {
        this.tasks=tasks;
        vault=store;
        catalog=rows;
        scope="host."+rows.getString("_scope");
        String raw=vault.load(scope);
        state=raw.isEmpty()?new JSONObject().put("seq",0).put("devices",new JSONObject())
                .put("log",new JSONArray()).put("group",RoomLink.key().substring(0,16)):new JSONObject(raw);
        listener.setReuseAddress(true);
        listener.bind(new InetSocketAddress(ip,PORT),8);
        new Thread(this::listen,"WinnerCircle").start();
    }

    static String[] parseFields(String code) throws IOException {
        if(code==null || !code.startsWith(PREFIX))throw new IOException();
        String[] parts=code.substring(PREFIX.length()).split("/",-1);
        if(parts.length!=3 || !parts[1].matches("[a-f0-9]{32}"))throw new IOException();
        RoomLink.parse(RoomLink.PREFIX+parts[0]+"/"+parts[2]);
        return parts;
    }

    static JSONObject parse(String code) throws Exception {
        String[] parts=parseFields(code);
        return new JSONObject().put("ip",parts[0]).put("id",parts[1]).put("key",parts[2]);
    }

    synchronized String invite(String access) {
        role=access;
        ticket=RoomLink.key().substring(0,32);
        secret=RoomLink.key();
        expires=SystemClock.elapsedRealtime()+90000;
        return PREFIX+listener.getInetAddress().getHostAddress()+"/"+ticket+"/"+secret;
    }

    synchronized void cancel(String code) {
        if(code.endsWith("/"+secret))ticket="";
    }

    private void listen(){
        while(!closed){
            try{
                Socket s=listener.accept();
                active.add(s);
                try { workers.execute(()->serve(s)); }
                catch(RejectedExecutionException e){ active.remove(s); s.close(); }
            }catch(IOException e){close();}
        }
    }

    private synchronized String credential(String id) throws Exception {
        if(closed)throw new IOException();
        if(ticket.equals(id) && SystemClock.elapsedRealtime()<expires)return secret;
        return state.getJSONObject("devices").getJSONObject(id).getString("key");
    }

    private void serve(Socket s){
        try(Socket socket=s){
            socket.setSoTimeout(6000);
            byte[] header=new byte[32];
            new DataInputStream(socket.getInputStream()).readFully(header);
            String id=new String(header,StandardCharsets.US_ASCII);
            String key=credential(id);
            RoomLink link=new RoomLink(socket,key,true);
            socket.setSoTimeout(8000);
            String raw=link.read();
            if(raw.length()>2048)return;
            JSONObject request=new JSONObject(raw);
            JSONObject reply;
            synchronized(this){
                if(!credential(id).equals(key))return;
                reply=apply(id,request);
            }
            link.send(reply.toString());
        }catch(Exception ignored){}finally{active.remove(s);}
    }

    static JSONObject exchange(JSONObject device,JSONObject request) throws Exception {
        try(Socket socket=new Socket()){
            String ip=device.getString("ip"), key=device.getString("key");
            RoomLink.parse(RoomLink.PREFIX+ip+"/"+key);
            socket.connect(new InetSocketAddress(ip,PORT),3000);
            socket.getOutputStream().write(device.getString("id").getBytes(StandardCharsets.US_ASCII));
            RoomLink link=new RoomLink(socket,key,false);
            socket.setSoTimeout(8000);
            link.send(request.toString());
            return new JSONObject(link.read());
        }
    }

    private void commit(JSONObject next) throws Exception {
        vault.save(scope,next.toString());
        state=next;
    }

    synchronized JSONObject apply(String id,JSONObject request) throws Exception {
        if(closed)throw new IOException();
        boolean admin=id==null;
        String op=request.getString("op");
        JSONObject next=new JSONObject(state.toString());
        JSONObject devices=next.getJSONObject("devices");
        JSONArray log=next.getJSONArray("log");
        long seq=next.getLong("seq");
        if(!admin && ticket.equals(id)){
            if(!op.equals("join") || devices.length()>=16)throw new IOException();
            String key=RoomLink.key(), uid=RoomLink.key().substring(0,32);
            devices.put(uid,new JSONObject().put("key",key).put("role",role).put("after",seq));
            commit(next);
            ticket="";
            return new JSONObject().put("id",uid).put("key",key).put("last",seq)
                    .put("group",state.getString("group")).put("role",role);
        }
        JSONObject member=admin?null:devices.getJSONObject(id);
        long after=admin?0:member.getLong("after");
        String access=admin?"社长":member.getString("role");
        JSONObject people=catalog.getJSONObject("_people");
        String identity=admin?"":people.optString(member.optString("person"),"");
        if(op.equals("inbox") && !admin){
            JSONObject jobs=tasks.run(next.getString("group"),id,new JSONObject().put("action","list"));
            return new JSONObject().put("seq",seq).put("identity",identity)
                .put("resourceStamp",resourceStamp())
                .put("stamp",jobs.getString("stamp")).put("urgent",jobs.getInt("urgent")).put("total",jobs.getInt("total"));
        }
        if(op.equals("jobs")){
            JSONObject job=request.getJSONObject("job");
            if(admin && "assign".equals(job.optString("action")) && !devices.has(job.optString("target")))
                return new JSONObject().put("error","目标设备已被移除");
            return tasks.run(next.getString("group"),admin?"":id,job);
        }
        if(op.equals("resource")){
            JSONArray items=versions();
            return new JSONObject().put("items",items).put("item",items.optJSONObject(0));
        }
        if(op.equals("part")){
            String hash=request.getString("hash");
            if(!offers.containsKey(hash))throw new IOException();
            long start=request.getLong("start");
            byte[] bytes=ResourceParts.read(files.get(hash),start,offers.get(hash).getLong("size"));
            return new JSONObject().put("start",start).put("block",android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP));
        }
        if(op.equals("catalog"))return new JSONObject().put("rows",catalog.getJSONArray(access));
        if(op.equals("send")){
            String body=request.getString("body").trim();
            if(body.isEmpty() || body.length()>180 || body.matches("(?s).*\\p{Cc}.*"))throw new IOException();
            log.put(new JSONObject().put("n",++seq).put("time",System.currentTimeMillis())
                    .put("who",admin?"社长":(identity.isEmpty()?access:identity)+" · "+id.substring(0,6)).put("text",body));
            if(log.length()>120)log.remove(0);
            commit(next.put("seq",seq));
        }else if(admin && op.equals("bind")){
            JSONObject binding=request.getJSONObject("binding");
            String target=binding.getString("device"), person=binding.getString("person");
            if(!person.isEmpty() && !people.has(person))throw new IOException();
            if(!person.isEmpty()){
                for(Iterator<String> it=devices.keys();it.hasNext();){
                    String other=it.next();
                    if(!target.equals(other) && person.equals(devices.getJSONObject(other).optString("person")))
                        return new JSONObject().put("error","该成员已绑定其他设备，请先解除绑定");
                }
            }
            devices.getJSONObject(target).put("person",person);
            commit(next);
        }else if(admin && op.equals("revoke")){
            devices.remove(request.getString("device"));
            commit(next);
        }else if(admin && op.equals("pin")){
            long n=request.getLong("n");
            if(n!=0 && (n>seq || n<=seq-log.length()))throw new IOException();
            commit(next.put("pin",n));
        }else if(!op.equals("pull"))throw new IOException();
        JSONArray visible=new JSONArray();
        long pin=next.optLong("pin");
        for(int i=0;i<log.length();i++){
            JSONObject row=log.getJSONObject(i);
            if(row.getLong("n")>after)visible.put(row);
        }
        JSONObject result=new JSONObject().put("seq",seq).put("log",visible)
                .put("pin",pin>after && pin>seq-log.length()?pin:0);
        if(admin){
            JSONObject roster=new JSONObject();
            for(Iterator<String> it=devices.keys();it.hasNext();){
                String uid=it.next();
                JSONObject entry=devices.getJSONObject(uid);
                String card=people.optString(entry.optString("person"),"");
                roster.put(uid,entry.getString("role")+(card.isEmpty()?"":" · "+card));
            }
            result.put("devices",roster).put("group",state.getString("group"));
        }
        return result.put("identity",identity);
    }

    public void close(){
        closed=true;
        try{listener.close();}catch(IOException ignored){}
        for(Socket s:active)try{s.close();}catch(IOException ignored){}
        workers.shutdownNow();
    }
}
