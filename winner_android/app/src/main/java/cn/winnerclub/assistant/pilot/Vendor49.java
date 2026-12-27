package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.os.Build;
import org.json.JSONObject;

/** Non-exported integration seam. A provider callback can only request an authenticated refresh. */
final class Vendor49 {
    interface Provider {
        String name();
        void bind(String device,String registration,String binding)throws Exception;
        void unbind(String device,String registration)throws Exception;
    }
    static String hint(){
        String brand=Build.MANUFACTURER;
        return brand+" · 原生厂商通道尚未启用。当前使用系统通知，可另开浏览器提醒。";
    }
    private static DraftStore tokens(Context c,JSONObject s)throws Exception{
        return new DraftStore(c,"cloud45-vendor-"+Queue46.identity(s));
    }
    static synchronized void register(Context c,JSONObject s,Provider provider,String registration,boolean consent)throws Exception{
        if(!consent||provider==null||registration==null||registration.trim().isEmpty()||registration.length()>4096)
            throw new IllegalArgumentException();
        DraftStore store=tokens(c,s);
        String old=store.load("binding"),device=Devices49.id(c,s);
        if(!old.isEmpty()){
            JSONObject prior=new JSONObject(old);
            if(!prior.getString("provider").equals(provider.name()))throw new IllegalStateException();
            if(registration.equals(prior.getString("registration")))return;
            revoke(c,s,provider);
        }
        String binding=Queue46.id();
        provider.bind(device,registration,binding);
        try{store.save("binding",new JSONObject().put("provider",provider.name()).put("registration",registration)
            .put("binding",binding).toString());}
        catch(Exception e){provider.unbind(device,registration);throw e;}
    }
    static synchronized void invalidate(Context c,JSONObject s){
        try{tokens(c,s).remove("binding");}catch(Exception ignored){}
    }
    static synchronized void revoke(Context c,JSONObject s,Provider provider)throws Exception{
        DraftStore store=tokens(c,s);
        String raw=store.load("binding");
        if(raw.isEmpty())return;
        JSONObject previous=new JSONObject(raw);
        if(!provider.name().equals(previous.getString("provider")))throw new IllegalStateException();
        store.remove("binding");
        provider.unbind(Devices49.id(c,s),previous.getString("registration"));
    }
    static synchronized boolean accept(Context c,JSONObject s,String provider,String binding,String event)throws Exception{
        if(event==null||!event.matches("[0-9a-f]{32}"))return false;
        DraftStore store=tokens(c,s);
        String raw=store.load("binding");
        if(raw.isEmpty())return false;
        JSONObject current=new JSONObject(raw);
        if(!current.getString("binding").equals(binding)||!current.getString("provider").equals(provider))return false;
        long now=System.currentTimeMillis();
        long elapsed=now-current.optLong("at");
        if(event.equals(current.optString("last"))||(elapsed>=0&&elapsed<15000))return false;
        store.save("binding",current.put("last",event).put("at",now).toString());
        return true;
    }
    static void wake(Context context,String provider,String binding,String event){
        Context c=context.getApplicationContext();
        CloudJob.queue.execute(()->{
            try{
                JSONObject s=CloudJob.load(c);
                if(s==null||!s.optBoolean("auto")||!accept(c,s,provider,binding,event))return;
                CloudJob.refresh(c,s);
                if(Live47.permitted(c))Live47.scheduled(c,s);
            }catch(Exception ignored){}
        });
    }
}
