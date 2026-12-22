package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.net.*;
import java.security.cert.Certificate;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.net.ssl.HttpsURLConnection;

public class WorkspaceTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static class Stub extends HttpsURLConnection {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        int status=200;
        Stub()throws Exception{super(ModelTransport.endpoint("https://fixture.invalid/v1/chat/completions"));}
        public void connect(){}
        public void disconnect(){}
        public boolean usingProxy(){return false;}
        public Certificate[] getLocalCertificates(){return null;}
        public Certificate[] getServerCertificates(){return null;}
        public String getCipherSuite(){return "";}
        public int getResponseCode(){return status;}
        public OutputStream getOutputStream(){return bytes;}
        public InputStream getInputStream(){return new ByteArrayInputStream("模型响应".getBytes(StandardCharsets.UTF_8));}
    }
    public static void main(String[] args)throws Exception{
        String pass=java.util.UUID.randomUUID().toString(),text="示例课程、复习记录";
        java.util.concurrent.atomic.AtomicBoolean stop=new java.util.concurrent.atomic.AtomicBoolean();
        java.util.List<String> answers=new java.util.ArrayList<>();
        FlowRunner.Step trial=new FlowRunner.Step(){
            public Object request(int i){if(i==2)stop.set(true);return "ok"+i;}
            public void accept(String text){answers.add(text);}
        };
        FlowRunner.run(0,4,stop,trial);
        check(answers.size()==2&&answers.get(1).equals("ok1"));
        try{FlowRunner.run(0,7,stop,trial);throw new AssertionError();}catch(IllegalArgumentException ok){}
        stop.set(false);
        FlowRunner.run(3,4,stop,trial);
        check(answers.get(2).equals("ok3"));
        String anchor="前缀😀|首日"+new String(new char[1000]).replace('\0','星');
        for(String changed:new String[]{anchor,"",anchor+"|",anchor.replace("😀","😅"),"更改|"+anchor.substring(2)}){
            String patch=DailyDelta.encode(anchor,changed);
            check(changed.equals(DailyDelta.apply(anchor,patch)));
            try{DailyDelta.apply("错版",patch);throw new AssertionError();}catch(java.io.IOException ok){}
            try{DailyDelta.apply(anchor,patch+"!");throw new AssertionError();}catch(java.io.IOException ok){}
            try{DailyDelta.apply(anchor,"");throw new AssertionError();}catch(java.io.IOException ok){}
        }
        check(DailyDelta.encode(anchor,anchor+"!").length()<anchor.length()/4);
        byte[] a=WorkspaceArchive.seal(text,pass);
        check(!Arrays.equals(a,WorkspaceArchive.seal(text,pass)));
        check(text.equals(WorkspaceArchive.open(a,pass)));
        try{WorkspaceArchive.open(a,pass+"x");throw new AssertionError();}catch(javax.crypto.BadPaddingException expected){}
        a[a.length-1]^=1;
        try{WorkspaceArchive.open(a,pass);throw new AssertionError();}catch(javax.crypto.BadPaddingException expected){}
        for(String url:new String[]{"http://a.invalid/chat/completions","https://a.invalid/b","https://a.invalid/chat/completions?x=1","https://user@example.invalid/chat/completions"}){
            try{ModelTransport.endpoint(url);throw new AssertionError();}catch(IOException expected){}
        }
        Stub s=new Stub();String msg="{\"model\":\"demo\"}";
        check("模型响应".equals(ModelTransport.post(s,pass,msg)));
        check(s.getRequestMethod().equals("POST")&&!s.getInstanceFollowRedirects()&&msg.equals(s.bytes.toString("UTF-8")));
        check(("Bearer "+pass).equals(s.getRequestProperty("Authorization")));
        check(ModelTransport.explain(new ModelTransport.Status(401)).contains("认证"));
        check(ModelTransport.explain(new ModelTransport.Status(429)).contains("受限"));
        check(!ModelTransport.explain(new IOException("sensitive-value")).contains("sensitive-value"));
        Stub redirect=new Stub();redirect.status=302;
        try{ModelTransport.post(redirect,pass,msg);throw new AssertionError();}catch(IOException expected){}
        System.out.println("Archive round trip, integrity checks and mock HTTPS transport passed");
    }
}
