package cn.winnerclub.assistant.pilot;
import java.time.LocalDate;
public final class Ritual53Test {
    public static void main(String[] args){
        String[] base={"A","B"};
        assert Ritual53.lines(" \n",base)==base;
        assert Ritual53.lines(" hello \nhello\n你好",base).length==2;
        LocalDate d=LocalDate.of(2027,1,1);
        assert Ritual53.event(d).contains("元旦");
        assert Ritual53.event(d.plusDays(1)).isEmpty();
        assert !Ritual53.spark(d,0).equals(Ritual53.spark(d,1));
        assert Ritual53.event(LocalDate.of(2027,5,20)).isEmpty();
        System.out.println("Ritual53 passed");
    }
}
