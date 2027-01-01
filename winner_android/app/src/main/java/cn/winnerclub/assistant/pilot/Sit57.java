package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;
import java.util.zip.InflaterInputStream;

/** Small, bounded reader for the landscape UniGB personal grid, not a general PDF reader. */
public final class Sit57 {
    private static final Pattern STREAM=Pattern.compile("(?<!end)stream\\r?\\n");
    private static final Pattern POS=Pattern.compile("1 0 0 1 ([0-9.]{1,9}) ([0-9.]{1,9}) Tm[^()]{0,90}\\(");
    private static final Pattern COURSE=Pattern.compile("([^/]{1,70}?)\\(([A-Za-z0-9._-]{2,24})\\)\\((\\d{1,2})(?:-(\\d{1,2}))?节\\)([^/]{1,180})/([^/]{0,100})/[^/]{0,120}/[^/]{0,80}/[^/]{0,80}/[^/]{0,80}/学分[:：](\\d{1,2}(?:\\.\\d{1,2})?)");
    private static String literal(String data,int pos)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        for(int i=pos;i<data.length()&&i<pos+2048;i++){
            int ch=data.charAt(i);
            if(ch==')'){
                if(bytes.size()%2!=0)throw new IOException();
                return new String(bytes.toByteArray(),StandardCharsets.UTF_16BE);
            }
            if(ch=='\\'){
                if(++i>=data.length())throw new IOException();
                ch=data.charAt(i);
                int n="nrtbf".indexOf(ch);
                if(n>=0)ch="\n\r\t\b\f".charAt(n);
            }
            bytes.write(ch);
        }
        throw new IOException();
    }
    public static String parse(byte[] raw)throws IOException{
        if(raw.length>2000000)throw new IOException();
        String pdf=new String(raw,StandardCharsets.ISO_8859_1);
        if(!pdf.startsWith("%PDF-")||!pdf.contains("UniGB-UCS2-H")||pdf.contains("/Encrypt"))throw new IOException();
        StringBuilder[] columns=new StringBuilder[7];
        for(int i=0;i<7;i++)columns[i]=new StringBuilder();
        int seen=0,total=0,pages=0,expected=0,parsed=0;
        String term="";
        Matcher stream=STREAM.matcher(pdf);
        while(stream.find()){
            if(++pages>16)throw new IOException();
            try(InputStream input=new InflaterInputStream(new ByteArrayInputStream(raw,stream.end(),raw.length-stream.end()))){
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                byte[] buffer=new byte[4096];int count;
                while((count=input.read(buffer))!=-1){
                    total+=count;if(total>1000000)throw new IOException();
                    out.write(buffer,0,count);
                }
                String data=out.toString("ISO-8859-1");
                if(!data.startsWith("0 1 -1 0 595 0 cm"))throw new IOException();
                Matcher m=POS.matcher(data);
                while(m.find()){
                    double x=Double.parseDouble(m.group(1)),y=Double.parseDouble(m.group(2));
                    String line=literal(data,m.end()).trim();
                    if(line.matches("\\d{4}-\\d{4}学年第[123]学期"))term=line;
                    if(line.contains("节)"))expected++;
                    if(line.contains("班级课表"))throw new IOException();
                    int col=(int)Math.floor((x-99.08)/103.85);
                    if(col<0||col>6)continue;
                    if(line.equals("星期"+"一二三四五六日".charAt(col))){seen|=1<<col;continue;}
                    if((pages>1||y<515)&&y>16&&!line.matches(".*[:：]\\d{4}-\\d{2}-\\d{2}"))columns[col].append(line);
                }
            }
        }
        if(seen!=127||term.isEmpty())throw new IOException();
        StringBuilder result=new StringBuilder(term);
        for(int i=0;i<7;i++){
            String text=columns[i].toString();
            Matcher row=COURSE.matcher(text);
            int last=0;
            while(row.find()){
                if(last!=row.start()||!row.group(5).matches("[0-9周单双(),，-]+"))throw new IOException();
                String title=row.group(1).trim(),place=row.group(6).trim();
                if(title.length()>56||title.isEmpty()||(title+place).matches(".*[\\p{Cntrl}].*"))throw new IOException();
                result.append('\n').append(i+1).append('\t').append(title).append('\t').append(row.group(2))
                  .append('\t').append(row.group(3)).append('\t').append(row.group(4)==null?row.group(3):row.group(4))
                  .append('\t').append(row.group(5)).append('\t').append(place).append('\t').append(row.group(7));
                last=row.end();parsed++;
            }
            if(last!=text.length())throw new IOException();
        }
        if(result.indexOf("\n")<0||parsed!=expected)throw new IOException();
        return result.toString();
    }
}
