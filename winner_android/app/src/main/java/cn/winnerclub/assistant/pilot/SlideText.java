package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Plain slide text only. No embedded media, macros, notes or network resources. */
final class SlideText {
    private static void parse(ZipFile z,String name,int[] budget,DefaultHandler handler)throws Exception{
        ZipEntry e=z.getEntry(name);
        if(e==null||e.getSize()<1||e.getSize()>4194304||(budget[0]-=e.getSize())<0)throw new IOException();
        byte[] bytes=new byte[(int)e.getSize()];
        try(DataInputStream in=new DataInputStream(z.getInputStream(e))){
            in.readFully(bytes);if(in.read()!=-1)throw new IOException();
        }
        String xml=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        if(xml.startsWith("\ufeff"))xml=xml.substring(1);
        if(xml.contains("<!DOCTYPE")||xml.contains("<!ENTITY")||xml.indexOf('\0')>=0)throw new IOException();
        SAXParserFactory factory=SAXParserFactory.newInstance();factory.setNamespaceAware(true);
        factory.newSAXParser().parse(new InputSource(new StringReader(xml)),handler);
    }
    static String read(File file)throws Exception{
        if(file.length()>16777216)throw new IOException();
        try(ZipFile z=new ZipFile(file)){
            int[] budget={16777216};
            Map<String,String> targets=new HashMap<>();List<String> slides=new ArrayList<>();
            parse(z,"ppt/_rels/presentation.xml.rels",budget,new DefaultHandler(){
                public void startElement(String uri,String n,String q,Attributes a){
                    String path=a.getValue("Target");
                    if(n.equals("Relationship")&&path!=null&&path.matches("(?:/ppt/)?slides/slide[0-9]+\\.xml")&&!"External".equals(a.getValue("TargetMode")))
                        targets.put(a.getValue("Id"),path.startsWith("/")?path.substring(1):"ppt/"+path);
                }
            });
            parse(z,"ppt/presentation.xml",budget,new DefaultHandler(){
                public void startElement(String uri,String n,String q,Attributes a)throws SAXException{
                    if(!n.equals("sldId"))return;
                    for(int i=0;i<a.getLength();i++)if(a.getLocalName(i).equals("id")&&a.getURI(i).endsWith("/relationships")){
                        if(slides.size()>=200||!targets.containsKey(a.getValue(i)))throw new SAXException();
                        slides.add(targets.get(a.getValue(i)));
                    }
                }
            });
            StringBuilder all=new StringBuilder();int page=0;
            for(String name:slides){
                StringBuilder text=new StringBuilder();
                parse(z,name,budget,new DefaultHandler(){
                    int depth,run;
                    public void startElement(String u,String n,String q,Attributes a)throws SAXException{
                        if(++depth>100)throw new SAXException();
                        if(n.equals("t")&&u.contains("drawingml"))run=depth;
                    }
                    public void characters(char[] buf,int offset,int len){if(run==depth)text.append(buf,offset,len);}
                    public void endElement(String u,String n,String q){
                        if(n.equals("p")&&u.contains("drawingml"))text.append('\n');
                        if(run==depth)run=0;
                        depth--;
                    }
                });
                page++;
                if(!text.toString().trim().isEmpty())all.append("# 第 ").append(page).append(" 页\n").append(text).append('\n');
                if(all.length()>200000)throw new IOException();
            }
            return WordText.checked(all.toString());
        }
    }
}
