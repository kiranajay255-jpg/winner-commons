package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

final class ModelTransport {
    static final class Status extends IOException {
        final int code;
        Status(int code){super("HTTP "+code);this.code=code;}
    }
    static String explain(Exception e){
        if(e instanceof Status){
            int n=((Status)e).code;
            if(n==401||n==403)return "认证未通过，请检查密钥和模型权限";
            if(n==402)return "服务额度不足，请检查账户余额";
            if(n==429)return "请求受限，请稍后手动重试或检查额度";
            if(n==404)return "未找到接口或模型，请检查地址和名称";
            if(n==400||n==422)return "请求格式不兼容，请核对模型及图片输入能力";
            if(n>=300&&n<400)return "出于隐私保护已拒绝重定向，请填写最终地址";
            return "模型服务返回 HTTP "+n+"，请稍后重试";
        }
        if(e instanceof SocketTimeoutException)return "连接超时，请检查网络后手动重试";
        if(e instanceof javax.net.ssl.SSLException)return "无法验证安全连接，请检查证书和设备时间";
        if(e instanceof UnknownHostException||e instanceof ConnectException)return "服务不可达，请检查网络和地址";
        return "未获得可用回答，请核对接口和模型兼容性";
    }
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
            int code=c.getResponseCode();if(code!=200)throw new Status(code);
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buf=new byte[8192];int n;
                while((n=in.read(buf))!=-1){if(out.size()+n>1048576)throw new IOException();out.write(buf,0,n);}
                return out.toString("UTF-8");
            }
        }finally{c.disconnect();}
    }
}
