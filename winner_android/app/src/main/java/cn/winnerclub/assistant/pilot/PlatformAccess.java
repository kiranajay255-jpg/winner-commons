package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.net.*;
import javax.net.ssl.HttpsURLConnection;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Token remains in process memory; requests are same-origin HTTPS without redirects. */
final class PlatformAccess {
    static final class Session {
        final String origin,token,user,scope;
        Session(String origin,String token,String user,String scope){this.origin=origin;this.token=token;this.user=user;this.scope=scope;}
    }
    static HttpsURLConnection open(String origin,String url,String token)throws Exception{
        if(!HostPolicy.sameOrigin(origin,url))throw new IOException("请求不是已验证主机的同源地址");
        HttpsURLConnection connection=(HttpsURLConnection)new URL(url).openConnection(Proxy.NO_PROXY);
        connection.setConnectTimeout(8000);connection.setReadTimeout(12000);connection.setInstanceFollowRedirects(false);connection.setUseCaches(false);
        connection.setRequestProperty("Authorization","Bearer "+token);connection.setRequestProperty("User-Agent","WinnerAssistantAndroid/0.19.0");return connection;
    }
    static Session authenticate(String origin,String token)throws Exception{
        if(token==null||!token.matches("[A-Za-z0-9._~-]{16,4096}"))throw new IOException("请先登录平台");
        HttpsURLConnection connection=open(origin,origin+"/api/auth/me",token);
        try{
            if(connection.getResponseCode()!=200)throw new IOException("登录验证失败，请重新登录");
            JSONObject data;try(InputStream in=connection.getInputStream()){data=new JSONObject(new String(PublicLibrary.read(in,65536),StandardCharsets.UTF_8));}
            if(!data.optBoolean("success")||!data.has("user"))throw new IOException("登录已过期，请重新登录");
            String user=data.getJSONObject("user").getString("username");if(user.length()>120||user.isEmpty())throw new IOException("账号标识异常");
            String cert=PublicLibrary.digest(connection.getServerCertificates()[0].getEncoded());
            return new Session(origin,token,user,"platform-v1|"+origin+"|"+cert+"|"+user);
        }finally{connection.disconnect();}
    }
}
