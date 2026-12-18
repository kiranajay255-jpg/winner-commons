package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class ModelTransport {
    static URL endpoint(String value)throws Exception{
        URI u=new URI(value);
        if(!"https".equals(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||
                u.getQuery()!=null||u.getFragment()!=null||!u.getPath().endsWith("/chat/completions"))throw new IOException();
        return u.toURL();
    }
    static String post(HttpsURLConnection c,String token,String json)throws Exception{
        try{
            c.setConnectTimeout(10000);c.setReadTimeout(60000);c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);c.setRequestMethod("POST");c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json; charset=utf-8");
            if(!token.isEmpty())c.setRequestProperty("Authorization","Bearer "+token);
            byte[] body=json.getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(body.length);
            try(OutputStream out=c.getOutputStream()){out.write(body);}
            if(c.getResponseCode()!=200)throw new IOException();
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))!=-1){if(out.size()+n>1048576)throw new IOException();out.write(buf,0,n);}
                return out.toString("UTF-8");
            }
        }finally{c.disconnect();}
    }
}
