package cn.winnerclub.assistant.pilot;

import java.net.*;
import java.io.*;
import java.util.concurrent.*;
import javax.crypto.AEADBadTagException;
import com.google.zxing.*;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.common.*;

public class RoomLinkTest {
    static void check(boolean valid) { if (!valid) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        String key=RoomLink.key();
        String code=RoomLink.PREFIX+"192.168.1.24/"+key;
        BitMatrix matrix=new QRCodeWriter().encode(code,BarcodeFormat.QR_CODE,620,620);
        int[] pixels=new int[620*620];
        for(int y=0;y<620;y++) for(int x=0;x<620;x++) pixels[y*620+x]=matrix.get(x,y)?0xff103d42:0xffffffff;
        String value=InviteReader.read(new RGBLuminanceSource(620,620,pixels));
        check(RoomLink.parse(value)[1].equals(key));
        for(String bad:new String[]{"127.0.0.1","example.org","0.0.0.0","8.8.8.8","10.0.0.256","10.1.01.1"}){
            try { RoomLink.parse(RoomLink.PREFIX+bad+"/"+key); throw new AssertionError(); }
            catch(IOException expected){}
        }
        String ticket=RoomLink.key().substring(0,32);
        String fixed=Circle.PREFIX+"192.168.1.24/"+ticket+"/"+key;
        BitMatrix fixedMatrix=new QRCodeWriter().encode(fixed,BarcodeFormat.QR_CODE,620,620);
        for(int y=0;y<620;y++)for(int x=0;x<620;x++)pixels[y*620+x]=fixedMatrix.get(x,y)?0xff103d42:0xffffffff;
        String read=InviteReader.read(new RGBLuminanceSource(620,620,pixels));
        check(read.equals(fixed)&&Circle.parseFields(read)[1].equals(ticket));
        for(int i=0;i<32;i++){
            String invite=(i%2==0?Circle.PREFIX:RoomLink.PREFIX)+"192.168.1.24/"+
                (i%2==0?RoomLink.key().substring(0,32)+"/":"")+RoomLink.key();
            BitMatrix image=new QRCodeWriter().encode(invite,BarcodeFormat.QR_CODE,620,620);
            for(int y=0;y<620;y++)for(int x=0;x<620;x++)pixels[y*620+x]=image.get(x,y)?0xff103d42:0xffffffff;
            check(invite.equals(InviteReader.read(new RGBLuminanceSource(620,620,pixels))));
        }
        for(String bad:new String[]{null,code,fixed+"/extra",fixed.replace(ticket,"a"),fixed.substring(0,fixed.length()-1),
                                    fixed.replace("192.168.1.24","127.0.0.1"),fixed.replace("192.168.1.24","example.com")}){
            try{Circle.parseFields(bad);throw new AssertionError();}catch(IOException expected){}
        }
        File dir=java.nio.file.Files.createTempDirectory("resource-test").toFile();
        byte[] resource=new byte[ResourceParts.CHUNK+37];
        new java.security.SecureRandom().nextBytes(resource);
        String hash=RoomLink.hex(java.security.MessageDigest.getInstance("SHA-256").digest(resource));
        File source=new File(dir,"example.txt");
        java.nio.file.Files.write(source.toPath(),resource);
        ResourceParts parts=new ResourceParts(dir,hash,resource.length);
        byte[] first=ResourceParts.read(source,0,resource.length);
        parts.append(0,first);
        try{parts.append(0,first);throw new AssertionError();}catch(IOException expected){}
        try{parts.finish();throw new AssertionError();}catch(IOException expected){}
        parts=new ResourceParts(dir,hash,resource.length);
        check(parts.offset()==ResourceParts.CHUNK);
        parts.append(parts.offset(),ResourceParts.read(source,parts.offset(),resource.length));
        check(java.util.Arrays.equals(resource,parts.finish()));
        parts.clear();
        parts.append(0,first);parts.append(parts.offset(),new byte[37]);
        try{parts.finish();throw new AssertionError();}catch(IOException expected){}
        check(parts.offset()==0);
        try{new ResourceParts(dir,hash,LocalPolicy.MAX_FILE+1);throw new AssertionError();}catch(IOException expected){}
        for(File item:dir.listFiles())check(item.delete());
        check(dir.delete());
        ExecutorService service=Executors.newSingleThreadExecutor();
        try(ServerSocket socket=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            for(boolean mismatch:new boolean[]{false,true}){
                Future<String> other=service.submit(()->{
                    try(RoomLink host=new RoomLink(socket.accept(),key,true)){
                        try {
                            check(host.read().equals("加入"));
                            host.send("成员");
                            String payload=host.read();
                            check(payload.length()==700000);
                            host.send(payload);
                            return host.check;
                        }catch(AEADBadTagException ex){return "拒绝";}
                    }
                });
                try(RoomLink client=new RoomLink(new Socket(socket.getInetAddress(),socket.getLocalPort()),
                                               mismatch?RoomLink.key():key,false)){
                    client.send("加入");
                    if(mismatch)check(other.get().equals("拒绝"));
                    else {
                        check("成员".equals(client.read()));
                        String payload=new String(new char[700000]).replace('\0','x');
                        client.send(payload);
                        check(payload.equals(client.read()));
                        check(other.get().equals(client.check));
                    }
                }
            }
        } finally {service.shutdownNow();}
        System.out.println("RoomLink QR, private address policy, authenticated exchange, 700k frame and wrong key PASS");
    }
}
