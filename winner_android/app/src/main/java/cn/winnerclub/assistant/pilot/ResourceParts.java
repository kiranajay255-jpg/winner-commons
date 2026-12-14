package cn.winnerclub.assistant.pilot;

import java.io.*;
import java.nio.file.*;
import java.util.Arrays;

/** One bounded, private partial download. Only whole, verified content enters the library. */
final class ResourceParts {
    static final int CHUNK=128*1024;
    final String hash;
    final long size;
    private final File part;

    ResourceParts(File dir,String digest,long length)throws IOException{
        if(length<0 || length>LocalPolicy.MAX_FILE || !digest.matches("[0-9a-f]{64}"))throw new IOException();
        size=length;hash=digest;
        File marker=new File(dir,"resource-current");
        part=new File(dir,"resource-part");
        String identity=hash+"-"+size;
        if(!marker.isFile() || !identity.equals(new String(Files.readAllBytes(marker.toPath()),"UTF-8"))
                || part.length()>size || (part.length()!=size && part.length()%CHUNK!=0)){
            Files.deleteIfExists(part.toPath());
            Files.write(marker.toPath(),identity.getBytes("UTF-8"));
        }
        if(!part.exists() && !part.createNewFile())throw new IOException();
    }
    long offset(){return part.length();}
    void append(long start,byte[] bytes)throws IOException{
        if(start!=offset() || bytes.length==0 || bytes.length!=Math.min(CHUNK,size-start))throw new IOException();
        try(FileOutputStream out=new FileOutputStream(part,true)){out.write(bytes);}
    }
    static byte[] read(File source,long start,long length)throws IOException{
        if(source.length()!=length || start<0 || start>=length || start%CHUNK!=0)throw new IOException();
        byte[] block=new byte[(int)Math.min(CHUNK,length-start)];
        try(RandomAccessFile in=new RandomAccessFile(source,"r")){in.seek(start);in.readFully(block);}
        return block;
    }
    byte[] finish()throws Exception{
        if(offset()!=size)throw new IOException();
        byte[] bytes=Files.readAllBytes(part.toPath());
        if(!RoomLink.hex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes)).equals(hash)){
            clear();throw new IOException("校验失败");
        }
        return bytes;
    }
    void clear()throws IOException{Files.deleteIfExists(part.toPath());}
}
