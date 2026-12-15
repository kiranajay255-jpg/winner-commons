package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Extract the main DOCX story only. Never resolve links, macros or embedded files. */
final class WordText {
    static String read(File file)throws Exception{
        if(file.length()>16*1024*1024)throw new IOException("文档超过 16 MiB");
        try(ZipFile archive=new ZipFile(file)){
            ZipEntry entry=archive.getEntry("word/document.xml");
            if(entry==null||entry.getSize()<1||entry.getSize()>4194304)throw new IOException("缺少正文或正文 XML 超过 4 MiB");
            byte[] bytes=new byte[(int)entry.getSize()];
            try(DataInputStream in=new DataInputStream(archive.getInputStream(entry))){
                in.readFully(bytes);if(in.read()!=-1)throw new IOException("正文大小异常");
            }
            String xml=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            if(xml.startsWith("\ufeff"))xml=xml.substring(1);
            if(xml.contains("<!DOCTYPE")||xml.contains("<!ENTITY")||xml.indexOf('\0')>=0)
                throw new IOException("不支持外部声明或非 UTF-8 文档");
            SAXParserFactory factory=SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);factory.setValidating(false);
            StringBuilder out=new StringBuilder();
            factory.newSAXParser().parse(new InputSource(new StringReader(xml)),new DefaultHandler(){
                int depth,body,ignore,run;
                boolean word(String uri){
                    return "http://schemas.openxmlformats.org/wordprocessingml/2006/main".equals(uri)
                        ||"http://purl.oclc.org/ooxml/wordprocessingml/main".equals(uri);
                }
                @Override public InputSource resolveEntity(String a,String b)throws SAXException{throw new SAXException("禁止外部引用");}
                @Override public void startElement(String uri,String name,String q,Attributes attrs)throws SAXException{
                    if(++depth>128)throw new SAXException("文档层级过深");
                    if(ignore>0||!word(uri))return;
                    if(name.equals("body"))body=depth;
                    if(body==0)return;
                    if(name.equals("del")||name.equals("moveFrom")||name.equals("drawing")||name.equals("pict"))ignore=depth;
                    else if(name.equals("t"))run=depth;
                    else if(name.equals("tab"))out.append('\t');
                    else if(name.equals("br")||name.equals("cr"))out.append('\n');
                }
                @Override public void characters(char[] chars,int start,int length){
                    if(run==depth&&ignore==0)out.append(chars,start,length);
                }
                @Override public void endElement(String uri,String name,String q){
                    if(word(uri)&&body>0&&ignore==0&&name.equals("p"))out.append('\n');
                    if(run==depth)run=0;
                    if(ignore==depth)ignore=0;
                    if(body==depth)body=0;
                    depth--;
                }
            });
            return checked(out.toString());
        }
    }
    static String checked(String text)throws IOException{
        String result=text.trim();
        if(result.isEmpty())throw new IOException("未发现正文，扫描图片需要先做文字识别");
        if(result.getBytes(StandardCharsets.UTF_8).length>1048576)throw new IOException("提取正文超过 1 MiB，请拆分后导入");
        return result;
    }
}
