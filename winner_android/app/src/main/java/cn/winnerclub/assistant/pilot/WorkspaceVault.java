package cn.winnerclub.assistant.pilot;
import android.content.Context;
import org.json.*;
import java.util.UUID;

/** One explicitly selected business snapshot; encrypted with the existing device vault. */
public final class WorkspaceVault {
 private final DraftStore store;private static final String KEY="offline-workspace-v1";private static final Object LOCK=new Object();
 public WorkspaceVault(Context context){store=new DraftStore(context);}
 public JSONObject load()throws Exception{synchronized(LOCK){String text=store.load(KEY);return text.isEmpty()?null:new JSONObject(text);}}
 public void clear()throws Exception{synchronized(LOCK){store.remove(KEY);}}
 public static void validate(JSONObject snapshot)throws Exception{
  if(snapshot.getInt("schema")!=1||!snapshot.getString("host_id").matches("[0-9a-f]{32}")||snapshot.getString("username").isEmpty()||snapshot.getString("username").length()>120||!snapshot.getBoolean("read_only"))throw new Exception("快照身份或版本无效");
  for(String key:new String[]{"token","secret","password","password_hash"})if(snapshot.has(key))throw new Exception("快照包含禁止缓存的凭据");
  if(snapshot.getJSONArray("todos").length()>40||snapshot.getJSONArray("resources").length()>15||snapshot.toString().length()>48000)throw new Exception("快照超出离线容量");
 }
 public void snapshot(JSONObject snapshot)throws Exception{synchronized(LOCK){validate(snapshot);JSONObject doc=load(),old=doc==null?null:doc.optJSONObject("snapshot");if(old!=null&&(!old.getString("host_id").equals(snapshot.getString("host_id"))||!old.getString("username").equals(snapshot.getString("username")))){if(doc.has("draft"))throw new Exception("另一账号有本机草稿，先同步或明确清除后再更换快照");doc=null;}if(doc==null)doc=new JSONObject();doc.put("snapshot",snapshot);store.save(KEY,doc.toString());}}
 public JSONObject draft(String title,String body)throws Exception{synchronized(LOCK){if(title.trim().isEmpty()||title.length()>120||body.trim().isEmpty()||body.length()>8000)throw new Exception("标题须1—120字，正文须1—8000字");JSONObject doc=load();if(doc==null)throw new Exception("先在线保存本人快照");JSONObject owner=doc.getJSONObject("snapshot"),draft=doc.optJSONObject("draft");boolean changed=draft==null||!title.equals(draft.optString("title"))||!body.equals(draft.optString("body"));if(draft==null)draft=new JSONObject().put("id",UUID.randomUUID().toString()).put("expected_version",0).put("host_id",owner.getString("host_id")).put("username",owner.getString("username"));draft.put("title",title).put("body",body);if(changed)draft.put("request_id",UUID.randomUUID().toString());doc.put("draft",draft);store.save(KEY,doc.toString());return draft;}}
 public void receipt(JSONObject sent,int version)throws Exception{synchronized(LOCK){JSONObject doc=load(),current=doc==null?null:doc.optJSONObject("draft");if(current==null||!current.getString("request_id").equals(sent.getString("request_id")))throw new Exception("本机草稿已变化，保留原内容，请核对主机回执");current.put("expected_version",version).put("request_id",UUID.randomUUID().toString());doc.put("draft",current);store.save(KEY,doc.toString());}}
 public void rebase(JSONObject sent,int version)throws Exception{receipt(sent,version);}
}
