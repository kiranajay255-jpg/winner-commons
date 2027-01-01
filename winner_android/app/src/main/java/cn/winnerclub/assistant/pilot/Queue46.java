package cn.winnerclub.assistant.pilot;

import android.app.job.*;
import android.content.*;
import android.net.Uri;
import android.util.Base64;
import org.json.*;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Called only from CloudJob.queue. Encrypted outbox survives the loss of a login session. */
final class Queue46 {
    static final int RETRY=46017, BLOCK=524288;
    static final String endpoint="/winner-sync/v3/queue";
    static final String[] forms={
        "name leader collaborators deadline deliverable acceptance_criteria dependencies risks",
        "name goal sole_leader stage deliverables risks",
        "official_name organizer official_source internal_deadline materials eligibility",
        "title content","name department position","name title profile guidance","title content","","description assignee expected_delivery",
        "topic decision facts_and_sources options",
        "partner_name goal contact_person mutual_commitments next_step deadline output risks review"
    };
    static final String[] captions={
        "任务名称 负责人 协作人 截止日期 交付物 验收标准 依赖 风险",
        "项目名称 目标 负责人 阶段 交付物 风险",
        "赛事名称 主办单位 通知网址 内部截止 材料 参赛资格",
        "公告标题 正文","姓名 部门 职务","导师姓名 职称 简介 指导方向","资料标题 正文","","工单描述 经办人 交付时间","议题 决策 事实与来源 可选方案",
        "合作方 目标 联系人 双方承诺 下一步 截止日期 产出 风险 复盘"
    };
    static boolean canEdit(int i){return i>=0&&i<forms.length&&i!=7;}
    static String identity(JSONObject s)throws Exception{
        JSONObject user=s.getJSONObject("user");
        if(!user.has("created_at"))throw new IOException("首次同步后可用");
        return DraftStore.hash(new JSONArray().put(s.getString("site")).put(user.getString("username")).put(user.getString("created_at")).toString());
    }
    static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder();
        for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
    static String id(){return UUID.randomUUID().toString().replace("-","");}
    final DraftStore disk;
    final JSONObject state;
    final JSONArray entries;
    final Context ctx;
    Queue46(Context c,JSONObject s)throws Exception{
        ctx=c;state=s;disk=new DraftStore(c,"cloud45-out-"+identity(s));
        String raw=disk.load("jobs");
        entries=raw.isEmpty()?new JSONArray():new JSONArray(raw);
    }
    static void schedule(Context c){
        JobScheduler js=c.getSystemService(JobScheduler.class);
        if(js.getPendingJob(RETRY)==null)js.schedule(new JobInfo.Builder(RETRY,new ComponentName(c,CloudJob.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setBackoffCriteria(30000,JobInfo.BACKOFF_POLICY_EXPONENTIAL).build());
    }
    void persist()throws Exception{disk.save("jobs",entries.toString());}
    void add(JSONObject job,String label,boolean send)throws Exception{
        replaceDraft(job,label,send,null);
    }
    void replaceDraft(JSONObject job,String label,boolean send,JSONObject prior)throws Exception{
        if(prior!=null){
            String id=prior.getString("id");
            for(int i=0;i<entries.length();i++){
                JSONObject e=entries.getJSONObject(i),old=e.getJSONObject("job");
                if(!id.equals(old.getString("id")))continue;
                if(old.has("count")||!java.util.Arrays.asList("draft","invalid","conflict","denied").contains(e.getString("status")))
                    throw new IOException("请先检查提交回执");
                entries.remove(i);break;
            }
        }
        if(entries.length()>=120)throw new IOException("队列已满");
        entries.put(new JSONObject().put("job",job).put("title",label).put("time",System.currentTimeMillis()).put("status",send?"waiting":"draft"));
        persist();
        if(send)try{schedule(ctx);}catch(RuntimeException ignored){}
    }
    void change(String id,boolean remove)throws Exception{
        for(int i=0;i<entries.length();i++){
            JSONObject e=entries.getJSONObject(i),job=e.getJSONObject("job");
            if(!job.getString("id").equals(id))continue;
            if(remove){entries.remove(i);persist();clean(job);}
            else if(e.optString("status").equals("draft")){e.put("status","waiting");persist();schedule(ctx);}
            return;
        }
    }
    void clean(JSONObject job)throws Exception{
        for(int n=0;n<job.optInt("count");n++)disk.remove(job.getString("id")+"."+n);
    }
    void stage(InputStream input,String name)throws Exception{
        String rid=id();
        byte[] block=new byte[BLOCK];
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        int count=0;
        try{
            for(;;){
                int used=0;
                while(used<BLOCK){
                    int n=input.read(block,used,BLOCK-used);
                    if(n<0)break;
                    if(n==0)throw new IOException();
                    used+=n;
                }
                if(used==0)break;
                if(count>=96)throw new IOException("最大 48 MiB");
                digest.update(block,0,used);
                disk.save(rid+"."+count,Base64.encodeToString(block,0,used,Base64.NO_WRAP));count++;
                if(used<BLOCK)break;
            }
            if(count==0)throw new IOException();
            String hash=hex(digest.digest());
            for(int n=0;n<entries.length();n++){
                JSONObject e=entries.getJSONObject(n);
                if(hash.equals(e.getJSONObject("job").optString("file"))&&!"invalid".equals(e.optString("status")))
                    throw new IOException("已有相同文件");
            }
            add(new JSONObject().put("id",rid).put("op","finish").put("name",name).put("file",hash).put("count",count),"附件 · "+name,true);
        }catch(Exception ex){for(int n=0;n<count;n++)disk.remove(rid+"."+n);throw ex;}
    }
    static JSONObject send(JSONObject s,JSONObject job)throws Exception{
        return CloudJob.post(s.getString("site"),endpoint,s.getString("token"),job);
    }
    interface Transport{JSONObject run(JSONObject request)throws Exception;}
    boolean drain(Transport transport)throws Exception{
        boolean any=false;
        for(int i=0;i<entries.length();i++){
            JSONObject e=entries.getJSONObject(i),job=e.getJSONObject("job");
            if(!"waiting".equals(e.getString("status")))continue;
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            for(int n=e.optInt("next");n<job.optInt("count");n++){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                String part=disk.load(job.getString("id")+"."+n);
                JSONObject packet=new JSONObject(job.toString()).put("op","part").put("index",n).put("data",part)
                    .put("digest",PublicLibrary.digest(Base64.decode(part,Base64.NO_WRAP)));
                String ack=transport.run(packet).getString("status");
                if("reserved".equals(ack))break;
                if(!"stored".equals(ack))throw new IOException();
                e.put("next",n+1);persist();
            }
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            String result=transport.run(job).getString("status");
            if("retry".equals(result))throw new IOException();
            if("missing".equals(result)){e.put("next",0);persist();throw new IOException();}
            e.put("status",result);persist();
            if("done".equals(result)){clean(job);any=true;}
        }
        return any;
    }
    static boolean flush(Context ctx,JSONObject s)throws Exception{
        if(!s.getJSONObject("user").has("created_at"))return false;
        return new Queue46(ctx,s).drain(job->send(s,job));
    }
    static void download(Context c,JSONObject s,String key,String asset,DraftStore disk,long limit)throws Exception{
        receive(c,s,key,disk,limit,n->{
            byte[] raw=CloudJob.request(s.getString("site"),"/api/attachment/download?id="+Uri.encode(asset)+"&part46="+n,s.getString("token"),null,null,1600000);
            return new JSONObject(new String(raw,java.nio.charset.StandardCharsets.UTF_8));
        });
    }
    interface Reader{JSONObject part(int index)throws Exception;}
    static void receive(Context c,JSONObject s,String key,DraftStore disk,long limit,Reader reader)throws Exception{
        JSONObject saved=s.getJSONObject("saved");
        JSONObject partial=s.optJSONObject("partialFiles");
        if(partial==null){partial=new JSONObject();s.put("partialFiles",partial);}
        int done=partial.optInt(key);
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        if(done<0||done>=48){
            partial.remove(key);
            CloudJob.store(c).save("account",s.toString());
            done=0;
        }
        // Only complete 1 MiB chunks can precede the final part. Keep the verified prefix.
        for(int i=0;i<done;i++){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            byte[] cached;
            try{cached=Base64.decode(disk.load(key+"."+i),Base64.NO_WRAP);}
            catch(javax.crypto.AEADBadTagException|JSONException|IllegalArgumentException invalid){
                // Rebuild only this disposable, uncommitted download. Never discard an outbox item.
                cached=new byte[0];
            }
            if(cached.length!=1048576){
                for(int k=i;k<done;k++)disk.remove(key+"."+k);
                done=i;
                if(done==0)partial.remove(key);else partial.put(key,done);
                CloudJob.store(c).save("account",s.toString());
                break;
            }
            hash.update(cached);
        }
        while(done<48){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            JSONObject part=reader.part(done);
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            int size=part.getInt("size");
            if(part.getInt("index")!=done||size<=0||size>limit||size>48*1048576)throw new IOException();
            byte[] bytes=Base64.decode(part.getString("data"),Base64.NO_WRAP);
            if(bytes.length!=Math.min(1048576,size-done*1048576)||!PublicLibrary.digest(bytes).equals(part.getString("digest")))throw new IOException();
            hash.update(bytes);disk.save(key+"."+done,part.getString("data"));done++;
            if(done*1048576>=size){
                partial.remove(key);
                String full=hex(hash.digest());
                if(!full.equals(part.optString("total_hash"))){
                    CloudJob.removeFile(disk,key,done);CloudJob.store(c).save("account",s.toString());throw new IOException();
                }
                saved.put(key,new JSONObject().put("parts",done).put("size",size).put("digest",full));
                CloudJob.store(c).save("account",s.toString());return;
            }
            partial.put(key,done);CloudJob.store(c).save("account",s.toString());
        }
        throw new IOException();
    }
}
