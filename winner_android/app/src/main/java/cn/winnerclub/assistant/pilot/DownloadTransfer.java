package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.net.URLDecoder;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Actual authenticated transfer shared with device tests; no automatic retry or redirect. */
final class DownloadTransfer {
    interface Progress {void update(long bytes);}
    private volatile boolean cancelled;private volatile HttpsURLConnection connection;
    void cancel(){cancelled=true;HttpsURLConnection c=connection;if(c!=null)c.disconnect();}
    JSONObject fetch(PlatformAccess.Session session,String url,File target,Progress progress)throws Exception{
        if(!LocalPolicy.download(session.origin,url))throw new IOException("只支持当前主机附件下载地址");
        if(cancelled)throw new IOException("已取消");
        PlatformAccess.Session fresh=PlatformAccess.authenticate(session.origin,session.token);
        if(!fresh.scope.equals(session.scope))throw new IOException("账号或主机证书已变化，请重新验证");
        if(!target.createNewFile())throw new IOException("目标缓存已存在，未覆盖");boolean success=false;
        try{
            connection=PlatformAccess.open(session.origin,url,session.token);
            if(connection.getResponseCode()!=200)throw new IOException("主机拒绝或附件不可访问，未跟随跳转");
            String certificate=PublicLibrary.digest(connection.getServerCertificates()[0].getEncoded());
            if(!session.scope.equals("platform-v1|"+session.origin+"|"+certificate+"|"+session.user))throw new IOException("传输期间主机证书已变化，请重新验证");
            if(connection.getContentLengthLong()>LocalPolicy.MAX_FILE)throw new IOException("附件超过16MiB，已停止");
            String disposition=connection.getHeaderField("Content-Disposition"),name="主机附件.bin";
            if(disposition!=null){Matcher utf=Pattern.compile("filename\\*=UTF-8''([^;]+)",Pattern.CASE_INSENSITIVE).matcher(disposition),plain=Pattern.compile("filename=\"([^\"]+)\"").matcher(disposition);if(utf.find())name=URLDecoder.decode(utf.group(1),"UTF-8");else if(plain.find())name=plain.group(1);}
            name=LocalPolicy.filename(name);if(name.toLowerCase(Locale.ROOT).matches(".*\\.(html?|svg|js|apk|exe|bat|cmd)$"))throw new IOException("不保存可执行网页、脚本或安装程序");
            MessageDigest hash=MessageDigest.getInstance("SHA-256");long count=0,last=0;
            try(InputStream in=connection.getInputStream();OutputStream out=new FileOutputStream(target)){
                byte[] buffer=new byte[8192];int n;
                while((n=in.read(buffer))!=-1){if(cancelled||Thread.currentThread().isInterrupted())throw new IOException("已取消");count+=n;if(count>LocalPolicy.MAX_FILE)throw new IOException("附件超过16MiB");out.write(buffer,0,n);hash.update(buffer,0,n);if(count-last>=128*1024){progress.update(count);last=count;}}
            }
            if(cancelled)throw new IOException("已取消");long length=connection.getContentLengthLong();if(length>=0&&length!=count)throw new IOException("传输长度不符");
            StringBuilder hex=new StringBuilder();for(byte b:hash.digest())hex.append(String.format("%02x",b&255));String expected=connection.getHeaderField("X-Winner-Content-SHA256");
            if(expected!=null&&(!expected.matches("[0-9a-fA-F]{64}")||!expected.equalsIgnoreCase(hex.toString())))throw new IOException("主机内容哈希不符");
            JSONObject result=new JSONObject().put("name",name).put("bytes",count).put("sha256",hex.toString()).put("verification",expected==null?"已计算本机哈希，主机未提供独立哈希":"已核对主机哈希");success=true;return result;
        }finally{HttpsURLConnection c=connection;if(c!=null)c.disconnect();connection=null;if(!success)target.delete();}
    }
}
