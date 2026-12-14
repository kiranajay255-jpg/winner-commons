package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Explicitly public local documents, never a copy of the platform business database. */
public final class PublicLibrary {
    private final Context context;private final File folder;private final AtomicFile manifest;
    public PublicLibrary(Context context){this.context=context.getApplicationContext();folder=new File(context.getFilesDir(),"public-library");folder.mkdirs();manifest=new AtomicFile(new File(folder,"catalog.json"));}
    public static byte[] read(InputStream stream,long limit)throws Exception{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=stream.read(b))!=-1){if(out.size()+n>limit)throw new IOException("文件超过允许大小");out.write(b,0,n);}return out.toByteArray();}
    public static String digest(byte[] bytes)throws Exception{StringBuilder out=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))out.append(String.format("%02x",b&255));return out.toString();}
    public synchronized JSONArray list()throws Exception{
        if(!manifest.getBaseFile().exists()){
            write(new JSONArray());
            for(String name:new String[]{"welcome.md","resource-checklist.md"})try(InputStream in=context.getAssets().open("library/"+name)){
                add(name.equals("welcome.md")?"Winner离线工作台使用指南.md":"公开资源整理清单.md",read(in,LocalPolicy.MAX_FILE),"Winner青创社·本版内置原创指南","允许随Winner资源包分享");
            }
        }
        JSONObject data=new JSONObject(new String(manifest.readFully(),StandardCharsets.UTF_8));
        if(data.getInt("schema")!=1)throw new IOException("资源目录版本无法读取，已保留原文件");return data.getJSONArray("items");
    }
    private void write(JSONArray items)throws Exception{FileOutputStream out=manifest.startWrite();try{out.write(new JSONObject().put("schema",1).put("items",items).toString().getBytes(StandardCharsets.UTF_8));manifest.finishWrite(out);}catch(Exception e){manifest.failWrite(out);throw e;}}
    public synchronized JSONObject add(String name,byte[] bytes,String source,String rights)throws Exception{
        name=LocalPolicy.filename(name);if(!LocalPolicy.readable(name)||bytes.length>LocalPolicy.MAX_FILE)throw new IOException("仅支持16MiB以内的TXT、MD、CSV或PDF");
        if(source.trim().isEmpty()||source.length()>500||rights.trim().isEmpty()||rights.length()>500)throw new IOException("请填写来源与分享许可（各不超过500字）");
        JSONArray items=list();String hash=digest(bytes),path="files/"+hash+"."+LocalPolicy.extension(name);
        long total=bytes.length;for(int i=0;i<items.length();i++){JSONObject row=items.getJSONObject(i);if(row.getString("path").equals(path))return row;total+=row.getLong("size");}
        if(items.length()>=100||total>LocalPolicy.MAX_PACK)throw new IOException("资料站最多100份、总量48MiB，请先移除不需要的资料");
        File files=new File(folder,"files");files.mkdirs();File file=new File(folder,path);
        boolean created=!file.exists();if(!created){try(InputStream in=new FileInputStream(file)){if(!digest(read(in,LocalPolicy.MAX_FILE)).equals(hash))throw new IOException("同名内容异常，未覆盖");}}
        else {AtomicFile target=new AtomicFile(file);FileOutputStream out=target.startWrite();try{out.write(bytes);target.finishWrite(out);}catch(Exception e){target.failWrite(out);throw e;}}
        JSONObject row=new JSONObject().put("id",hash).put("name",name).put("path",path).put("sha256",hash).put("size",bytes.length)
            .put("source",source.trim()).put("rights",rights.trim()).put("version",hash.substring(0,12)).put("added_at",System.currentTimeMillis()).put("scope","public");
        items.put(row);try{write(items);}catch(Exception error){if(created)new AtomicFile(file).delete();throw error;}return row;
    }
    public synchronized File resolve(JSONObject row)throws Exception{
        String path=row.getString("path");if(!LocalPolicy.packPath(path))throw new IOException("资料路径无效");
        File file=new File(folder,path).getCanonicalFile();if(!file.getPath().startsWith(folder.getCanonicalPath()+File.separator))throw new IOException("路径越界");
        try(InputStream in=new FileInputStream(file)){byte[] bytes=read(in,LocalPolicy.MAX_FILE);if(bytes.length!=row.getLong("size")||!digest(bytes).equals(row.getString("sha256")))throw new IOException("资料校验失败，请重新导入");}return file;
    }
    public synchronized void removeVersion(String targetPath)throws Exception{JSONArray old=list(),next=new JSONArray();List<File> gone=new ArrayList<>();for(int i=0;i<old.length();i++){JSONObject row=old.getJSONObject(i);if(row.getString("path").equals(targetPath)){String path=row.getString("path");if(LocalPolicy.packPath(path))gone.add(new File(folder,path));}else next.put(row);}write(next);for(File file:gone)file.delete();}
    public synchronized void exportPack(OutputStream out)throws Exception{
        JSONArray items=list();if(items.length()==0)throw new IOException("没有可分享的资料");
        try(ZipOutputStream zip=new ZipOutputStream(out)){
            zip.putNextEntry(new ZipEntry("winner-library.json"));zip.write(new JSONObject().put("schema",1).put("scope","public").put("items",items).toString().getBytes(StandardCharsets.UTF_8));zip.closeEntry();
            for(int i=0;i<items.length();i++){JSONObject row=items.getJSONObject(i);File file=resolve(row);zip.putNextEntry(new ZipEntry(row.getString("path")));try(InputStream in=new FileInputStream(file)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)zip.write(b,0,n);}zip.closeEntry();}
        }
    }
    public synchronized int importPack(File pack)throws Exception{
        if(pack.length()>LocalPolicy.MAX_PACK+1024*1024)throw new IOException("资源包过大");
        JSONArray incoming;List<byte[]> contents=new ArrayList<>();
        try(ZipFile zip=new ZipFile(pack)){
            ZipEntry meta=zip.getEntry("winner-library.json");if(meta==null)throw new IOException("不是Winner公开资源包");
            JSONObject data;try(InputStream in=zip.getInputStream(meta)){data=new JSONObject(new String(read(in,256*1024),StandardCharsets.UTF_8));}
            if(data.getInt("schema")!=1||!"public".equals(data.getString("scope")))throw new IOException("资源包版本或范围不支持");
            incoming=data.getJSONArray("items");if(incoming.length()==0||incoming.length()>100)throw new IOException("资源包条目数量无效");
            Set<String> allowed=new HashSet<>();allowed.add("winner-library.json");long total=0;
            for(int i=0;i<incoming.length();i++){
                JSONObject row=incoming.getJSONObject(i);String path=row.getString("path"),hash=row.getString("sha256");
                if(!LocalPolicy.packPath(path)||!hash.matches("[0-9a-f]{64}")||!path.startsWith("files/"+hash+".")||!allowed.add(path)||!"public".equals(row.getString("scope"))||!LocalPolicy.readable(row.getString("name")))throw new IOException("资源包含无效/重复路径或条目");
                if(!LocalPolicy.extension(row.getString("name")).equals(LocalPolicy.extension(path)))throw new IOException("文件格式与路径不一致");
                if(row.getString("source").trim().isEmpty()||row.getString("source").length()>500||row.getString("rights").trim().isEmpty()||row.getString("rights").length()>500)throw new IOException("缺少有效来源/许可");
                ZipEntry entry=zip.getEntry(path);if(entry==null)throw new IOException("资源文件缺失");byte[] bytes;
                try(InputStream in=zip.getInputStream(entry)){bytes=read(in,LocalPolicy.MAX_FILE);}
                total+=bytes.length;if(total>LocalPolicy.MAX_PACK||row.getLong("size")!=bytes.length||!digest(bytes).equals(hash))throw new IOException("资源包大小或哈希不符");contents.add(bytes);
            }
            Set<String> observed=new HashSet<>();Enumeration<? extends ZipEntry> entries=zip.entries();while(entries.hasMoreElements()){ZipEntry entry=entries.nextElement();if(!observed.add(entry.getName())||!allowed.contains(entry.getName())||entry.isDirectory())throw new IOException("资源包有未声明或重复成员");}
        }
        JSONArray previous=list();long total=0;Set<String> existing=new HashSet<>();for(int i=0;i<previous.length();i++){JSONObject row=previous.getJSONObject(i);total+=row.getLong("size");existing.add(row.getString("path"));}
        int added=0;for(int i=0;i<incoming.length();i++)if(!existing.contains(incoming.getJSONObject(i).getString("path"))){total+=contents.get(i).length;added++;}
        if(previous.length()+added>100||total>LocalPolicy.MAX_PACK)throw new IOException("导入后超过资料站容量，未改目录");
        // All archive entries and capacity are checked before the first catalog mutation.
        JSONArray backup=new JSONArray(previous.toString());List<File> created=new ArrayList<>();
        try{for(int i=0;i<incoming.length();i++){JSONObject row=incoming.getJSONObject(i);File candidate=new File(folder,row.getString("path"));if(!candidate.exists())created.add(candidate);add(row.getString("name"),contents.get(i),row.getString("source"),row.getString("rights"));}}
        catch(Exception error){write(backup);for(File file:created)new AtomicFile(file).delete();throw error;}return added;
    }
}
