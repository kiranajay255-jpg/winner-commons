package cn.winnerclub.assistant.pilot;
import java.time.LocalDate;

public class FocusTimeTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        LocalDate now=LocalDate.of(2028,2,28);
        check(FocusTime.days("2028-03-01",now)==2);
        check(FocusTime.days("2028-02-29",now)==1);
        check(FocusTime.days("2028-02-30",now)==Long.MAX_VALUE);
        check(FocusTime.countdown(-2).equals("逾期 2 天"));
        check(FocusTime.countdown(0).equals("今天截止"));
        check(FocusTime.clock(1).equals("00:01"));
        check(FocusTime.clock(1500000).equals("25:00"));
        check(FocusTime.used(60000,5000,1000,4000,1,1)==8000);
        check(FocusTime.used(60000,5000,-1,4000,1,1)==5000);
        check(FocusTime.used(60000,5000,1000,4000,1,2)==5000);
        check(FocusTime.used(60000,5000,4000,2000,1,1)==5000);
        check(FocusTime.used(60000,5000,1000,80000,1,1)==60000);
        check(FocusTime.elapsed(22999).equals("00:22"));
        check(FocusTime.wholeMillis(22999)+FocusTime.wholeMillis(1001)==23000);
        System.out.println("14 focus and countdown checks passed");
    }
}
