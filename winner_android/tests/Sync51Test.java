package cn.winnerclub.assistant.pilot;
public class Sync51Test {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        check(Sync51.summary(false,0,0,0,false,"").contains("尚未确认"));
        check(Sync51.summary(true,0,2,1,false,"").contains("离线 · 本机已存 · 2 项待提交 · 草稿 1"));
        check(Sync51.summary(false,2,3,0,true,"").contains("2 项需核对 · 待发 3"));
        check(Sync51.summary(false,0,0,0,true,"14:00").contains("部分"));
        check(Sync51.summary(false,0,0,0,false,"14:00").contains("14:00"));
        check(Sync51.restore("a","a","remote").equals("remote"));
        check(Sync51.restore("a","","remote").isEmpty());
        check(Sync51.conflict("a","","remote"));
        check(!Sync51.conflict("a","b","b"));
        check(!Sync51.conflict("a","a","b"));
        check(!Sync51.conflict("a","b","a"));
        check(Sync51.due(1,500000,60000));
        check(!Sync51.due(60000,1,60000)&&Sync51.due(60001,1,60000));
        check(!Sync51.retryWindow(1,5000)&&!Sync51.retryWindow(180001,1));
        check(Sync51.retryWindow(180000,1));
        check(!Sync51.needsRefresh(61000,1000,false,false,1));
        check(Sync51.needsRefresh(61000,1000,false,true,1));
        check(Sync51.needsRefresh(61000,1000,true,false,0));
        check(Sync51.needsRefresh(301000,1000,false,false,0));
        System.out.println("Sync51 OK");
    }
}
