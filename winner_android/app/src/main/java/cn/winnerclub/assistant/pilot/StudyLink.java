package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.net.*;
import java.util.*;

/** One foreground exchange. Version summaries contain no card or event contents. */
final class StudyLink implements Closeable {
    static final int PORT=18469;
    private volatile ServerSocket listener;
    private volatile Socket connection;
    private volatile boolean closed;
    static Map<String,Long> vector(String line)throws IOException{
        Map<String,Long> v=new TreeMap<>();
        for(String part:line.split(",",-1)){
            if(!part.matches("[a-z0-9]{3,24}:[1-9][0-9]{0,11}"))throw new IOException();
            int colon=part.indexOf(':');
            if(v.put(part.substring(0,colon),Long.valueOf(part.substring(colon+1)))!=null)throw new IOException();
        }
        return v;
    }
    static Map<String,String> index(String text)throws IOException{
        Map<String,String> out=new LinkedHashMap<>();
        if(text.isEmpty())return out;
        for(String line:text.split("\n",-1)){
            String[] pair=line.split("\t",-1);
            if(pair.length!=2||!pair[0].matches("[a-z0-9]{3,24}")||out.put(pair[0],pair[1])!=null||out.size()>3000)throw new IOException();
            vector(pair[1]);
        }
        return out;
    }
    static String delta(String inventory,String payload,String remote)throws IOException{
        Map<String,String> ours=index(inventory),peer=index(remote);
        String[] rows=payload.isEmpty()?new String[0]:payload.split("\n",-1);
        if(rows.length!=ours.size())throw new IOException();
        int i=0;StringJoiner send=new StringJoiner("\n");
        for(String id:ours.keySet()){
            Map<String,Long> theirs=peer.containsKey(id)?vector(peer.get(id)):Collections.emptyMap();
            for(Map.Entry<String,Long> e:vector(ours.get(id)).entrySet()){
                if(e.getValue()>theirs.getOrDefault(e.getKey(),0L)){send.add(rows[i]);break;}
            }
            i++;
        }
        return send.toString();
    }
    static String swap(RoomLink link,boolean host,String value)throws Exception{
        if(host){link.send(value);return link.read();}
        String remote=link.read();link.send(value);return remote;
    }
    Runnable connected=()->{};
    java.util.function.BooleanSupplier permit=()->true;
    static String[] exchange(RoomLink link,boolean host,boolean first,String kind,String inventory,String payload)throws Exception{
        return exchange(link,host,first,kind,inventory,payload,()->true);
    }
    static String guarded(RoomLink link,boolean host,String value,java.util.function.BooleanSupplier permit)throws Exception{
        if(!permit.getAsBoolean())throw new IOException();
        if(host)return swap(link,true,value);
        String remote=link.read();
        if(!permit.getAsBoolean())throw new IOException();
        link.send(value);return remote;
    }
    static String[] exchange(RoomLink link,boolean host,boolean first,String kind,String inventory,String payload,java.util.function.BooleanSupplier permit)throws Exception{
        String hello="study/30/"+kind+"/"+first;
        if(!swap(link,host,hello).equals(hello))throw new IOException();
        String next="";
        if(first){
            if(host){next=RoomLink.key();link.send(next);}
            else next=link.read();
            if(!next.matches("[0-9a-f]{64}"))throw new IOException();
        }
        String remote=guarded(link,host,inventory,permit);
        String send=delta(inventory,payload,remote);
        String received=guarded(link,host,send,permit);
        if(!"ok".equals(swap(link,host,"ok")))throw new IOException();
        return new String[]{next,received,Integer.toString(send.isEmpty()?0:send.split("\n").length)};
    }
    String[] run(String ip,boolean host,String key,boolean first,String kind,String inventory,String payload)throws Exception{
        if(!kind.equals("cards")&&!kind.equals("schedule"))throw new IOException();
        RoomLink.parse(RoomLink.PREFIX+ip+"/"+key);
        try{
            if(host){
                ServerSocket server=new ServerSocket();listener=server;
                if(closed)throw new IOException();
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress(ip,PORT),1);server.setSoTimeout(90000);
                connection=server.accept();server.close();
                if(!connection.getInetAddress().isSiteLocalAddress())throw new IOException();
            }else{
                connection=new Socket();
                if(closed)throw new IOException();
                connection.connect(new InetSocketAddress(ip,PORT),7000);
            }
            if(closed)throw new IOException();
            try(RoomLink link=new RoomLink(connection,"study30/"+key,host)){
                connection.setSoTimeout(15000);
                connected.run();
                return exchange(link,host,first,kind,inventory,payload,permit);
            }
        }finally{close();}
    }
    public void close(){
        closed=true;
        try{if(listener!=null)listener.close();}catch(IOException ignored){}
        try{if(connection!=null)connection.close();}catch(IOException ignored){}
    }
}
