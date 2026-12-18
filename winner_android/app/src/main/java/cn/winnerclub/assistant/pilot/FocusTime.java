package cn.winnerclub.assistant.pilot;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** A focus session uses elapsed time, never wall-clock corrections. */
final class FocusTime {
    static long used(long target,long bank,long start,long now,int boot,int current){
        long delta=start>=0 && now>=start && boot==current && boot>=0 ? now-start : 0;
        return Math.min(target,Math.max(0,bank)+delta);
    }
    static long wholeMillis(long elapsed){return Math.max(0,elapsed)/1000*1000;}
    static String elapsed(long ms){return clock(wholeMillis(ms));}
    static String clock(long ms){
        long s=(Math.max(0,ms)+999)/1000;
        return String.format(Locale.ROOT,"%02d:%02d",s/60,s%60);
    }
    static long days(String due,LocalDate today){
        try{return ChronoUnit.DAYS.between(today,LocalDate.parse(due));}
        catch(Exception e){return Long.MAX_VALUE;}
    }
    static String countdown(long days){
        if(days==Long.MAX_VALUE)return "未排期";
        if(days==0)return "今天截止";
        if(days==1)return "明天截止";
        return days<0?"逾期 "+(-days)+" 天":"还剩 "+days+" 天";
    }
}
