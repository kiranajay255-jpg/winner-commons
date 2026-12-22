package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.util.zip.*;
import java.net.*;
import java.util.concurrent.*;
import java.nio.charset.StandardCharsets;

public class StudyLinkTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void put(ZipOutputStream zip,String path,String xml)throws IOException{
        zip.putNextEntry(new ZipEntry(path));zip.write(xml.getBytes(StandardCharsets.UTF_8));zip.closeEntry();
    }
    static void slides(boolean bad)throws Exception{
        File ppt=File.createTempFile("slides-", ".pptx");
        try{
            try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(ppt))){
                put(z,"ppt/presentation.xml","<root xmlns:r='urn:test/relationships'><sldId r:id='b'/><sldId r:id='a'/></root>");
                put(z,"ppt/_rels/presentation.xml.rels","<root><Relationship Id='a' Target='slides/slide1.xml'/><Relationship Id='b' Target='slides/slide2.xml'/></root>");
                for(int i=1;i<=2;i++)put(z,"ppt/slides/slide"+i+".xml",(bad?"<!DOCTYPE root>":"")+"<a:p xmlns:a='urn:drawingml'><a:t>lesson"+i+"</a:t></a:p>");
            }
            try{
                String s=SlideText.read(ppt);check(!bad&&s.contains("lesson1")&&s.indexOf("lesson2")<s.indexOf("lesson1"));
            }catch(IOException e){check(bad);}
        }finally{ppt.delete();}
    }
    static String exchange(String secret,boolean first)throws Exception{
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            FutureTask<String[]> task=new FutureTask<>(()->{
                try(Socket socket=server.accept();RoomLink link=new RoomLink(socket,secret,true)){
                    return StudyLink.exchange(link,true,first,"cards","abc\tdev:2\ndef\tdev:1","new\nsame");
                }
            });
            Thread thread=new Thread(task);thread.setDaemon(true);thread.start();
            try(Socket s=new Socket(server.getInetAddress(),server.getLocalPort());RoomLink client=new RoomLink(s,secret,false)){
                String[] b=StudyLink.exchange(client,false,first,"cards","abc\tdev:1\ndef\tdev:1\nghi\txyz:3","old\nsame\ndeleted");
                String[] a=task.get(5,TimeUnit.SECONDS);
                check(a[1].equals("deleted")&&b[1].equals("new")&&a[2].equals("1")&&b[2].equals("1"));
                check(a[0].equals(b[0])&&a[0].length()==(first?64:0));
                return b[0];
            }
        }
    }
    public static void main(String[] args)throws Exception{
        slides(false);slides(true);
        try{StudyLink.guarded(null,true,"blocked",()->false);throw new AssertionError();}catch(IOException expected){}
        try{StudyLink.guarded(null,false,"blocked",()->false);throw new AssertionError();}catch(IOException expected){}
        String saved=exchange(RoomLink.key(),true);exchange(saved,false);
        check(StudyLink.delta("abc\tdev:1","item","abc\tdev:1").isEmpty());
        check(StudyLink.delta("abc\tdev:2","item","abc\txyz:2").equals("item"));
        try{StudyLink.index("abc\tdev:1\nabc\tdev:2");throw new AssertionError();}catch(IOException expected){}
        System.out.println("PPTX and authenticated bidirectional study delta passed");
    }
}
