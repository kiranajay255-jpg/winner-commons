package cn.winnerclub.assistant.pilot;

import java.net.URL;
import java.io.*;
import javax.net.ssl.HttpsURLConnection;

/** HTTPS only. Never follow redirects with an administrator credential. */
final class Relay44 {
    final String origin;
    private final String secret;
    final String id;
    Relay44(String ticket) throws Exception {
        if(!ticket.matches("https://[a-zA-Z0-9.-]+#[0-9a-f]{64}"))throw new IOException();
        origin=ticket.split("#")[0];secret=ticket.split("#")[1];
        id=DraftStore.hash(ticket);
    }
    static class Result {
        int revision;
        byte[] bytes;
    }
    Result call(String path,byte[] data,int expected) throws Exception {
        HttpsURLConnection c=(HttpsURLConnection)new URL(origin+"/winner-sync/v1/"+path).openConnection();
        try{
            c.setConnectTimeout(8000);c.setReadTimeout(18000);c.setUseCaches(false);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Authorization","Bearer "+secret);
            if(data!=null){
                c.setRequestMethod("PUT");c.setDoOutput(true);
                c.setRequestProperty("X-Revision",String.valueOf(expected));
                c.setRequestProperty("X-Digest",PublicLibrary.digest(data));
                c.setFixedLengthStreamingMode(data.length);
                try(OutputStream out=c.getOutputStream()){out.write(data);}
            }
            int code=c.getResponseCode();
            if(code==409)throw new java.util.ConcurrentModificationException();
            if(code==401)throw new SecurityException();
            if(code!=(data==null?200:201))throw new IOException();
            Result result=new Result();
            result.revision=Integer.parseInt(c.getHeaderField("X-Revision"));
            if(data==null){
                try(InputStream in=c.getInputStream()){result.bytes=PublicLibrary.read(in,4194304);}
                if(result.bytes.length>0&&!PublicLibrary.digest(result.bytes).equals(c.getHeaderField("X-Digest")))throw new IOException();
            }else if(result.revision!=expected+1)throw new IOException();
            return result;
        }finally{c.disconnect();}
    }
}
