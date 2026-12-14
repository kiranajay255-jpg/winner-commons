package cn.winnerclub.assistant.pilot;
import android.content.Context;
import org.json.*;
/** Device secrets are encrypted by AndroidKeyStore, never stored in Intent or QR. */
public final class PairedHosts {
    private final DraftStore store;private static final String SCOPE="mobile-paired-hosts-v1";private static final Object LOCK=new Object();
    public PairedHosts(Context c){store=new DraftStore(c,true);}
    public JSONArray list()throws Exception{synchronized(LOCK){String text=store.load(SCOPE);return text.isEmpty()?new JSONArray():new JSONArray(text);}}
    public JSONObject find(String id)throws Exception{synchronized(LOCK){JSONArray all=list();for(int i=0;i<all.length();i++)if(all.getJSONObject(i).getString("home_id").equals(id))return all.getJSONObject(i);return null;}}
    public void save(JSONObject record)throws Exception{synchronized(LOCK){JSONArray all=list(),next=new JSONArray();for(int i=0;i<all.length();i++)if(!all.getJSONObject(i).getString("home_id").equals(record.getString("home_id")))next.put(all.getJSONObject(i));if(next.length()>=12)throw new Exception("最多保存12台电脑，请先移除不需要的电脑");JSONObject clean=new JSONObject(record.toString());for(String field:new String[]{"token","expires","request_id","code"})clean.remove(field);next.put(clean);store.save(SCOPE,next.toString());}}
    public void remove(String id)throws Exception{synchronized(LOCK){JSONArray all=list(),next=new JSONArray();for(int i=0;i<all.length();i++)if(!all.getJSONObject(i).getString("home_id").equals(id))next.put(all.getJSONObject(i));store.save(SCOPE,next.toString());}}
}
