package cn.winnerclub.assistant.pilot;

import java.time.LocalDate;

final class Ritual53 {
    static String event(LocalDate day) {
        switch(day.getMonthValue()*100+day.getDayOfMonth()){
            case 101:return "元旦｜给未来的自己寄一句话";
            case 314:return "圆周率日｜找找身边的圆";
            case 423:return "世界读书日｜一页书的旅行";
            case 504:return "青年节｜做个小实验";
            case 910:return "教师节｜致谢一位引路人";
            case 1231:return "岁末｜收藏这一年的高光";
            default:return "";
        }
    }
    static String spark(LocalDate day,int offset){
        String[] ideas={
            "合上书，用三句话讲清今天刚学的概念。哪里卡住，就回去读哪里。",
            "找一件今天做了两次的事。能否把其中一步变成模板？",
            "选一张图，只看标题先猜结论，再找一处与预期不同的细节。",
            "挑一个身边的小麻烦。用纸笔画出两种完全不同的解决办法。",
            "把一个大任务缩到十分钟。十分钟后，你能给别人看什么？",
            "向昨天的笔记追问一次「为什么」。找一个能推翻原结论的例子。",
            "把两门课里的概念连起来。如果用其中一个解释另一个，会发生什么？",
            "写下一个值得问同伴的问题。再试着替对方回答一次。",
            "从书架挑一篇很久没打开的文章，给它写一句新的开头。"
        };
        return ideas[(int)Math.floorMod(day.toEpochDay()+offset,(long)ideas.length)];
    }
    static String[] lines(String input,String[] defaults){
        java.util.LinkedHashSet<String> lines=new java.util.LinkedHashSet<>();
        for(String s:input.split("\n"))if(!s.trim().isEmpty())lines.add(s.trim());
        return lines.isEmpty()?defaults:lines.toArray(new String[0]);
    }
}
