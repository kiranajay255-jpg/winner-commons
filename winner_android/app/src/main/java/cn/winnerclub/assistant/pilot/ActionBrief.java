package cn.winnerclub.assistant.pilot;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Device-local, deterministic suggestions. Never infer completion or transmit source notes. */
final class ActionBrief {
    static final String[] LABELS={"阻塞","已逾期","今天截止","三天内","稍后","日期待补","待审核"};
    static final class Item implements Comparable<Item> {
        final String group,key,title,state,due;
        final int rank;
        final LocalDate date;
        Item(String group,String key,String title,String state,String due,boolean pending,LocalDate today) {
            this.group=group;this.key=key;this.title=title;this.state=state;this.due=due;
            LocalDate parsed=null;
            try { parsed=LocalDate.parse(due); } catch(java.time.format.DateTimeParseException ignored) {}
            date=parsed;
            long days=date==null?Long.MAX_VALUE:ChronoUnit.DAYS.between(today,date);
            rank=pending?6:"阻塞".equals(state)?0:date==null?5:days<0?1:days==0?2:days<=3?3:4;
        }
        @Override public int compareTo(Item other) {
            int c=Integer.compare(rank,other.rank);
            if(c==0)c=Comparator.nullsLast(Comparator.<LocalDate>naturalOrder()).compare(date,other.date);
            if(c==0)c=group.compareTo(other.group);
            return c==0?key.compareTo(other.key):c;
        }
        String hint(){
            switch(rank){
                case 0:return "先说明卡点、需要谁协助，再约定下一次检查时间。";
                case 1:return "说明未交付的原因，与负责人确认新的交付日期。";
                case 2:return "先核对验收条件，补齐交付物后再申请验收。";
                case 3:return "把剩余工作拆成今天可以完成的一步。";
                case 5:return "请主机负责人补充有效截止日期。";
                case 6:return "反馈已提交，等待负责人审核，暂不重复提交。";
                default:return "需返工".equals(state)?"先核对返工要求，逐项列出修订内容。":"检查依赖条件，预留交付前的复核时间。";
            }
        }
        boolean matches(String q) {
            switch(q.trim()){
                case "今天做什么":case "今天做什么？":return rank<=2;
                case "哪些逾期了":case "哪些逾期了？":return rank==1;
                case "哪些需要协助":return rank==0;
                case "接下来三天":return rank==2||rank==3;
                case "等谁审核":case "哪些在等审核":return rank==6;
                default:break;
            }
            return (title+" "+state+" "+due+" "+LABELS[rank]+" "+group.substring(0,6))
                .toLowerCase(Locale.ROOT).contains(q.trim().toLowerCase(Locale.ROOT));
        }
    }
    static boolean sameTask(String group,String device,String task,String otherGroup,String otherDevice,String otherTask){
        return !group.isEmpty()&&!device.isEmpty()&&!task.isEmpty()&&group.equals(otherGroup)
            &&device.equals(otherDevice)&&task.equals(otherTask);
    }
    static boolean overlaps(String start,String end,LocalDate from,LocalDate to){
        try{
            LocalDate finish=LocalDate.parse(end);
            LocalDate begin=start.isEmpty()?finish:LocalDate.parse(start);
            return !begin.isAfter(finish)&&!finish.isBefore(from)&&!begin.isAfter(to);
        }catch(java.time.format.DateTimeParseException invalid){return false;}
    }
    static boolean inWeek(String date,LocalDate today){
        LocalDate monday=today.minusDays(today.getDayOfWeek().getValue()-1);
        try{
            LocalDate value=LocalDate.parse(date);
            return !value.isBefore(monday)&&value.isBefore(monday.plusDays(7));
        }catch(java.time.format.DateTimeParseException e){return false;}
    }
    static boolean planMatches(String mode,String date,boolean done,LocalDate today){
        switch(mode){
            case "":case "全部":return true;
            case "已完成":return done;
            case "未排期":return !done&&date.isEmpty();
            case "本周":return !done&&inWeek(date,today);
            case "今天":return !done&&today.toString().equals(date);
            case "逾期":
                try{return !done&&LocalDate.parse(date).isBefore(today);}
                catch(java.time.format.DateTimeParseException e){return false;}
            default:return date.equals(mode);
        }
    }
    static String draft(String progress,String fact,String next) {
        fact=fact.trim();next=next.trim();
        if(fact.isEmpty()||next.isEmpty())throw new IllegalArgumentException("请补充事实和下一步");
        String[] labels;
        switch(progress){
            case "阻塞":labels=new String[]{"卡点","需要协助"};break;
            case "待验收":labels=new String[]{"交付物","核验方式"};break;
            case "进行中":labels=new String[]{"当前进展","下一步"};break;
            default:throw new IllegalArgumentException("请核对进度");
        }
        String result=labels[0]+"："+fact+"。"+labels[1]+"："+next;
        if(result.length()>180)throw new IllegalArgumentException("请将反馈缩短至 180 字以内");
        return result;
    }
}
