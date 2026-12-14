package cn.winnerclub.assistant.pilot;

import java.net.URI;
import java.util.Locale;

/** Shared pure-Java boundaries for local files and authenticated downloads. */
public final class LocalPolicy {
    public static final long MAX_FILE=16L*1024*1024, MAX_PACK=48L*1024*1024;
    private LocalPolicy() {}
    public static String filename(String value) {
        String name=value==null?"资料.txt":value.replaceAll("[\\\\/\\x00-\\x1f\\x7f]","_").trim();
        if(name.isEmpty() || name.equals(".") || name.equals("..")) name="资料.txt";
        if(name.length()>100) name=name.substring(name.length()-100);
        return name;
    }
    public static boolean readable(String name) {
        String n=name.toLowerCase(Locale.ROOT);
        return n.endsWith(".txt") || n.endsWith(".md") || n.endsWith(".csv") || n.endsWith(".pdf");
    }
    public static boolean packPath(String name) {
        return name!=null && name.matches("files/[0-9a-f]{64}\\.(txt|md|csv|pdf)");
    }
    public static boolean download(String origin,String url) {
        try {
            URI uri=new URI(url);
            return HostPolicy.sameOrigin(origin,url) && "/api/attachment/download".equals(uri.getRawPath())
                && uri.getRawFragment()==null && uri.getRawQuery()!=null
                && uri.getRawQuery().matches("id=[A-Za-z0-9_-]{1,120}");
        } catch(Exception error) { return false; }
    }
    public static String extension(String name) { return name.substring(name.lastIndexOf('.')+1).toLowerCase(Locale.ROOT); }
}
