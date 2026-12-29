package cn.winnerclub.assistant.pilot;

final class Sync51 {
    static String summary(boolean offline,int attention,int pending,int drafts,boolean partial,String updated){
        String label=attention>0?attention+" 项需核对":pending>0?"本机已存 · "+pending+" 项待提交":
            partial?"部分资料待补齐":updated.isEmpty()?"尚未确认同步":"资料更新 "+updated;
        if(attention>0&&pending>0)label+=" · 待发 "+pending;
        return (offline?"离线 · ":"")+label+(drafts>0?" · 草稿 "+drafts:"")+"  ›";
    }
    static boolean conflict(String base,String mine,String latest){
        return !mine.equals(base)&&!latest.equals(base)&&!latest.equals(mine);
    }
    static String restore(String base,String mine,String latest){
        return mine.equals(base)?latest:mine;
    }
}
