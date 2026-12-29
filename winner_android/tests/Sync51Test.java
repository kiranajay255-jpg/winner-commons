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
        System.out.println("Sync51 OK");
    }
}
