package cn.winnerclub.assistant.pilot;

import java.io.IOException;

/** One independent patch against a daily anchor. Encrypted by DraftStore. */
final class DailyDelta {
    private static String digest(String s)throws Exception{
        byte[] h=java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return java.util.Base64.getEncoder().encodeToString(h);
    }
    static String encode(String base,String current)throws Exception{
        int i=0,k=0,m=Math.min(base.length(),current.length());
        while(i<m&&base.charAt(i)==current.charAt(i))i++;
        if(i>0&&Character.isHighSurrogate(current.charAt(i-1)))i--;
        while(k<m-i&&base.charAt(base.length()-1-k)==current.charAt(current.length()-1-k))k++;
        if(k>0&&Character.isLowSurrogate(current.charAt(current.length()-k)))k--;
        return digest(base)+"|"+digest(current)+"|"+i+"|"+k+"|"+current.substring(i,current.length()-k);
    }
    static String apply(String base,String patch)throws Exception{
        String[] fields=patch.split("\\|",5);
        if(fields.length!=5||!digest(base).equals(fields[0]))throw new IOException();
        int i=Integer.parseInt(fields[2]),k=Integer.parseInt(fields[3]);
        if(i<0||k<0||i>base.length()-k||i+k+fields[4].length()>2000000)throw new IOException();
        String result=base.substring(0,i)+fields[4]+base.substring(base.length()-k);
        if(!digest(result).equals(fields[1]))throw new IOException();
        return result;
    }
}
