package cn.winnerclub.assistant.pilot;

import android.net.Uri;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.*;
import javax.net.ssl.*;

/** QR carries a public CA, whose exact fingerprint is confirmed out of band. No trust-all. */
public final class PairingTransport {
    public static JSONObject parse(String text)throws Exception{
        if(text==null||text.length()>7000)throw new IOException("不是Winner配对二维码");
        Uri uri=Uri.parse(text);if(!"winnerpair".equals(uri.getScheme())||!"v1".equals(uri.getHost())||uri.getPort()!=-1||uri.getUserInfo()!=null||(uri.getPath()!=null&&!uri.getPath().isEmpty())||uri.getFragment()!=null||uri.getQueryParameterNames().size()!=1)throw new IOException("不是Winner配对二维码");
        String raw=uri.getQueryParameter("z");boolean compressed=raw!=null;if(!compressed)raw=uri.getQueryParameter("data");if(raw==null||uri.getQueryParameters(compressed?"z":"data").size()!=1)throw new IOException("二维码数据缺失或重复");byte[] bytes=Base64.decode(raw,Base64.URL_SAFE|Base64.NO_WRAP|Base64.NO_PADDING);
        if(compressed)try(InputStream in=new java.util.zip.InflaterInputStream(new ByteArrayInputStream(bytes))){bytes=PublicLibrary.read(in,8192);}
        JSONObject data=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
        if(data.getInt("schema")!=1||!data.getString("home_id").matches("[0-9a-f]{32}")||!data.getString("token").matches("[0-9a-f]{64}"))throw new IOException("配对版本或标识无效");
        String origin=HostPolicy.canonicalOrigin(data.getString("origin"));if(!origin.equals(data.getString("origin")))throw new IOException("地址格式无效");
        long now=System.currentTimeMillis()/1000,expiry=data.getLong("expires");if(expiry<=now||expiry>now+600)throw new IOException("二维码已过期或设备时间不一致，请电脑刷新二维码");
        String name=data.getString("name");if(name.isEmpty()||name.length()>64||name.matches("(?s).*[\\x00-\\x1f].*"))throw new IOException("电脑名称无效");
        certificate(data);return data;
    }
    static X509Certificate certificate(JSONObject record)throws Exception{
        String encoded=record.getString("ca");if(encoded.length()>6000)throw new IOException("证书过大");byte[] der=Base64.decode(encoded,Base64.DEFAULT);
        if(!PublicLibrary.digest(der).equals(record.getString("ca_sha256")))throw new IOException("二维码证书指纹不符");
        X509Certificate cert=(X509Certificate)CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));cert.checkValidity();if(cert.getBasicConstraints()<0)throw new IOException("不是CA证书");cert.verify(cert.getPublicKey());return cert;
    }
    public static JSONObject post(JSONObject record,String path,JSONObject payload)throws Exception{
        if(!path.matches("/api/mobile/(pairing/(request|status)|paired/check)"))throw new IOException("配对路径无效");
        String origin=HostPolicy.canonicalOrigin(record.getString("origin"));
        if(path.endsWith("/request")){
            origin=RoutePolicy.select(routes(record),endpoint->{JSONObject identity=transfer(record,endpoint,"/api/mobile/identity",null);if(!record.getString("home_id").equals(identity.getString("home_id"))||!record.getString("ca_sha256").equals(identity.getString("ca_sha256")))throw new IOException("主机身份不一致");});
            record.put("origin",origin);
        }
        return transfer(record,origin,path,payload);
    }
    static JSONObject transfer(JSONObject record,String origin,String path,JSONObject payload)throws Exception{
        KeyStore keys=KeyStore.getInstance(KeyStore.getDefaultType());keys.load(null);keys.setCertificateEntry("winner-paired",certificate(record));
        TrustManagerFactory tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(keys);SSLContext tls=SSLContext.getInstance("TLS");tls.init(null,tm.getTrustManagers(),null);
        HttpsURLConnection connection=(HttpsURLConnection)new URL(origin+path).openConnection(Proxy.NO_PROXY);connection.setSSLSocketFactory(tls.getSocketFactory());
        connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(6000);connection.setReadTimeout(6000);connection.setUseCaches(false);
        if(payload!=null){connection.setRequestMethod("POST");connection.setDoOutput(true);connection.setRequestProperty("Content-Type","application/json");}
        byte[] bytes=payload==null?null:payload.toString().getBytes(StandardCharsets.UTF_8);if(bytes!=null)connection.setFixedLengthStreamingMode(bytes.length);
        try{if(bytes!=null)try(OutputStream out=connection.getOutputStream()){out.write(bytes);}int code=connection.getResponseCode();if(code!=200)throw new IOException(code==404?"电脑主机尚未升级扫码配对版":"配对被拒绝、过期或请求过多（HTTP "+code+"）");
            JSONObject result;try(InputStream in=connection.getInputStream()){result=new JSONObject(new String(PublicLibrary.read(in,16384),StandardCharsets.UTF_8));}
            if(!result.optBoolean("success"))throw new IOException("电脑未接受配对操作");return result;
        }finally{connection.disconnect();}
    }
    public static void authorize(JSONObject record)throws Exception{
        authorizeAt(record,record.getString("origin"));
    }
    public static java.util.List<String> routes(JSONObject record)throws Exception{
        java.util.List<String> result=new java.util.ArrayList<>();result.add(record.getString("origin"));
        JSONArray origins=record.optJSONArray("origins");if(origins!=null){if(origins.length()>4)throw new IOException("备用地址过多");for(int i=0;i<origins.length();i++)if(!result.contains(origins.getString(i)))result.add(origins.getString(i));}
        return RoutePolicy.validate(result);
    }
    public static JSONObject authorizeAt(JSONObject record,String origin)throws Exception{
        if(!routes(record).contains(origin))throw new IOException("该地址不属于所选主机卡片");
        JSONObject identity=transfer(record,origin,"/api/mobile/identity",null);
        if(!record.getString("home_id").equals(identity.getString("home_id"))||!record.getString("ca_sha256").equals(identity.getString("ca_sha256")))throw new IOException("此地址属于另一主机，未发送设备凭据");
        JSONObject response=transfer(record,origin,"/api/mobile/paired/check",new JSONObject().put("device_id",record.getString("device_id")).put("secret",record.getString("secret")));
        if(!record.getString("home_id").equals(response.getString("home_id"))||!record.getString("ca_sha256").equals(response.getString("ca_sha256")))throw new IOException("主机身份已变化，未连接，请重新核对配对");
        JSONObject checked=new JSONObject(record.toString()).put("origin",origin);
        if(response.has("origins"))checked.put("origins",response.getJSONArray("origins"));
        routes(checked);return checked;
    }
    public static byte[] pem(JSONObject record)throws Exception{certificate(record);return ("-----BEGIN CERTIFICATE-----\n"+Base64.encodeToString(Base64.decode(record.getString("ca"),Base64.DEFAULT),Base64.NO_WRAP).replaceAll("(.{64})","$1\n")+"\n-----END CERTIFICATE-----\n").getBytes(StandardCharsets.US_ASCII);}
}
