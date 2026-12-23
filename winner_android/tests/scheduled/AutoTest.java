// Isolated Android runtime harness. Compile with AutoDraft and MissionJob only.
package cn.winnerclub.assistant.pilot;
import android.content.Context;
import org.json.*;
import java.util.*;
class WorkspaceArchive {}
class CampusActivity extends android.app.Activity {void reply(String s,String a,String b){}}
class DraftStore {
 static HashMap<String,String> db=new HashMap<>();
 String name;
 DraftStore(Context c,String n){name=n;}
 void save(String key,String value){db.put(name+key,value);}
 String load(String key){return db.getOrDefault(name+key,"");}
 void clear(){db.clear();}
 void remove(String k){db.remove(name+k);}
 static String hash(String text){return text;}
}
class ModelTransport {
 static int calls;
 static boolean fail;
 static java.net.URL endpoint(String url)throws Exception{return new java.net.URL(url);}
 static String post(javax.net.ssl.HttpsURLConnection c,String token,String json)throws Exception{
  calls++;if(fail)throw new Exception();
  return "{\"choices\":[{\"message\":{\"content\":\"synthetic draft\"}}]}";
 }
 static String explain(Exception e){return "offline";}
}
public class AutoTest {
 static JSONObject x,cfg;
 static long at;
 static void init(long offset)throws Exception{
  DraftStore.db.clear();ModelTransport.calls=0;ModelTransport.fail=false;at=System.currentTimeMillis()-offset;
  x=new JSONObject("{\"id\":\"aaa\",\"goal\":\"test\",\"steps\":[],\"nodes\":[{\"role\":\"plan\",\"task\":\"act\"}]}").put("alarm",at);
  cfg=new JSONObject("{\"url\":\"https://example.invalid/chat/completions\",\"name\":\"demo\",\"credential\":\"\"}");
  save();
 }
 static void save()throws Exception{
  new DraftStore(null,"campus-v1").save("book",new JSONObject().put("missions",new JSONArray().put(x)).toString());
  new DraftStore(null,"assistant-private").save("model",cfg.toString());
 }
 static void grant()throws Exception{
  AutoDraft.store(null).save("aaa",new JSONObject().put("signature",AutoDraft.identity(x)).put("grant",DraftStore.hash(cfg.toString())).toString());
 }
 static void check(int calls)throws Exception{
  AutoDraft.run(null,"aaa",at,()->true);
  if(ModelTransport.calls!=calls)throw new AssertionError(ModelTransport.calls);
 }
 public static void main(String[] args)throws Exception{
  init(10);check(0);
  init(10);grant();check(1);check(1);
  if(!"synthetic draft".equals(AutoDraft.state(null,"aaa").getString("result")))throw new AssertionError();
  init(10);grant();x.put("goal","changed");save();check(0);
  init(10);grant();x.put("alarm",at+100);save();check(0);
  init(10);grant();cfg.put("name","changed");save();check(0);
  init(1800100);grant();check(0);
  init(10);grant();ModelTransport.fail=true;check(1);check(1);
  init(10);grant();x.getJSONArray("steps").put("done");save();check(0);
  init(10);grant();AutoDraft.run(null,"aaa",at,()->false);if(ModelTransport.calls!=0)throw new AssertionError();
  System.out.println("PASS: default, one-shot, draft, goal, time, provider, expiry, failure, completion, stop");
 }
}
