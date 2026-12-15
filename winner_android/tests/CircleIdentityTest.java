package cn.winnerclub.assistant.pilot;

import java.io.IOException;
import org.json.JSONObject;

/** Compile separately with Circle, RoomLink, ResourceParts, LocalPolicy and HostPolicy.
 * Run using the Android runtime on an isolated API 26+ emulator. */
final class DraftStore {
    String value="";
    String load(String key){return value;}
    void save(String key,String next){value=next;}
}

public final class CircleIdentityTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static JSONObject op(String action)throws Exception{return new JSONObject().put("op",action);}
    private static JSONObject bind(String id,String person)throws Exception{
        return op("bind").put("binding",new JSONObject().put("device",id).put("person",person));
    }
    private static String join(Circle host)throws Exception{
        host.invite("成员");
        return host.apply(host.ticket,op("join")).getString("id");
    }
    public static void main(String[] args)throws Exception{
        JSONObject catalog=new JSONObject().put("_scope","sample")
                .put("_people",new JSONObject().put("person","CaseMember · 设计部"));
        DraftStore store=new DraftStore();
        Circle.Tasks tasks=(group,device,req)->new JSONObject().put("total",1).put("urgent",1).put("stamp","new");
        String first, second;
        try(Circle host=new Circle(store,"127.0.0.1",catalog,tasks)){
            first=join(host);second=join(host);
            try{host.apply(second,bind(first,"person"));throw new AssertionError();}
            catch(IOException expected){}
            check(host.apply(first,op("inbox")).getString("identity").isEmpty());
            host.apply(null,bind(first,"person"));
            check(host.apply(null,bind(second,"person")).has("error"));
            JSONObject summary=host.apply(first,op("inbox"));
            check(summary.getString("identity").equals("CaseMember · 设计部"));
            String initial=summary.getString("resourceStamp");
            JSONObject entry=new JSONObject().put("name","demo").put("size",1)
                    .put("rights","example").put("source","test").put("sha256",RoomLink.key());
            host.publish(entry,new java.io.File("demo"));
            String published=host.apply(first,op("inbox")).getString("resourceStamp");
            check(!initial.equals(published));
            check(host.apply(second,op("inbox")).getString("resourceStamp").equals(published));
            host.unpublish(entry.getString("sha256"));
            check(host.apply(first,op("inbox")).getString("resourceStamp").equals(initial));
            check(summary.getInt("urgent")==1 && !summary.has("log") && !summary.has("jobs"));
            check(host.apply(second,op("inbox")).getString("identity").isEmpty());
            check(host.apply(first,op("send").put("body","ok")).getJSONArray("log")
                    .getJSONObject(0).getString("who").startsWith("CaseMember · 设计部"));
        }
        try(Circle restored=new Circle(store,"127.0.0.1",catalog,tasks)){
            check(restored.apply(first,op("inbox")).getString("identity").contains("CaseMember"));
            restored.apply(null,bind(first,""));
            check(restored.apply(first,op("inbox")).getString("identity").isEmpty());
            check(!restored.apply(null,bind(second,"person")).has("error"));
            restored.apply(null,op("revoke").put("device",second));
            try{restored.apply(second,op("inbox"));throw new AssertionError();}
            catch(org.json.JSONException expected){}
        }
        System.out.println("Circle identity checks passed");
    }
}
