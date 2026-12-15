package cn.winnerclub.assistant.pilot;

import java.time.LocalDate;
import java.util.*;

public final class ActionBriefTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static void invalid(String state,String a,String b){
        try{ActionBrief.draft(state,a,b);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
    }
    private static String document(String body)throws Exception{
        java.io.File file=java.io.File.createTempFile("word-check",".docx");
        try{
            try(java.util.zip.ZipOutputStream zip=new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(file))){
                zip.putNextEntry(new java.util.zip.ZipEntry("word/document.xml"));
                zip.write(body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            return WordText.read(file);
        }finally{file.delete();}
    }
    public static void main(String[] args)throws Exception{
        String xml="<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>"+
            "<w:p><w:r><w:t>你好</w:t><w:t>世界</w:t></w:r><w:del><w:t>removed</w:t></w:del></w:p>"+
            "<w:p><w:t>Second</w:t></w:p></w:body></w:document>";
        check(document(xml).equals("你好世界\nSecond"));
        try{document("<!DOCTYPE root>"+xml);throw new AssertionError();}catch(java.io.IOException expected){}
        try{document("<empty/>");throw new AssertionError();}catch(java.io.IOException expected){}
        try{WordText.checked(String.join("",Collections.nCopies(400000,"大")));throw new AssertionError();}
        catch(java.io.IOException expected){}
        LocalDate today=LocalDate.of(2026,12,31);
        List<ActionBrief.Item> rows=new ArrayList<>();
        String[] dates={"","2026-12-30","2026-12-31","2027-01-03","2027-01-04","2026-02-30","2025-10-01"};
        for(int i=6;i>=0;i--)rows.add(new ActionBrief.Item("abcdef1234567890","k"+i,"Demo",""+(i%6==0?"阻塞":"进行中"),dates[i],i==6,today));
        Collections.sort(rows);
        for(int i=0;i<7;i++){check(rows.get(i).rank==i);check(rows.get(i).matches(ActionBrief.LABELS[i]));}
        check(rows.get(0).matches(" ABCDEF "));check(rows.get(1).matches("demo"));check(!rows.get(1).matches("other"));
        check(ActionBrief.draft("阻塞"," A ","B").equals("卡点：A。需要协助：B"));
        check(ActionBrief.draft("待验收","A","B").contains("核验方式"));
        String full=String.join("",Collections.nCopies(180-ActionBrief.draft("进行中","a","b").length()+1,"a"));
        check(ActionBrief.draft("进行中",full,"b").length()==180);
        invalid("进行中",full+"a","b");invalid("阻塞"," ","b");invalid("已完成","x","y");
        check(rows.get(0).matches("今天做什么"));check(rows.get(1).matches("哪些逾期了？"));
        check(!rows.get(6).matches("今天做什么"));check(rows.get(6).matches("哪些在等审核"));
        check(ActionBrief.inWeek("2027-01-03",today));check(!ActionBrief.inWeek("2027-01-04",today));
        check(!ActionBrief.inWeek("",today));check(!ActionBrief.inWeek("2026-12-27",today));
        check(ActionBrief.planMatches("逾期","2026-12-30",false,today));
        check(!ActionBrief.planMatches("逾期","2026-12-30",true,today));
        check(ActionBrief.planMatches("今天","2026-12-31",false,today));
        check(ActionBrief.planMatches("未排期","",false,today));
        check(ActionBrief.planMatches("2026-12-31","2026-12-31",true,today));
        check(ActionBrief.sameTask("a","b","c","a","b","c"));
        check(!ActionBrief.sameTask("a","b","c","a","x","c"));
        check(!ActionBrief.sameTask("a","b","c","x","b","c"));
        check(!ActionBrief.sameTask("a","b","c","a","b","x"));
        check(Knowledge.normalize("请问草稿怎么用？").equals("草稿"));
        check(Knowledge.best("草稿","# 草稿\n未说明") == null);
        Knowledge.Hit result=Knowledge.best("来源 许可","许可须核实来源\n来源 许可 均需保存");
        check(result.line==2 && result.quote.equals("来源 许可 均需保存"));
        check(Knowledge.best("来源 许可","来源不详\n许可不明")==null);
        check(Knowledge.best("abc","first\r\nABC text").line==2);
        check(Knowledge.best("未知","无匹配")==null);
        check(Knowledge.best("","空问题")==null);
        check(ActionBrief.overlaps("2026-12-20","2027-01-02",today,today.plusDays(6)));
        check(ActionBrief.overlaps("","2026-12-31",today,today));
        check(!ActionBrief.overlaps("","2027-01-01",today,today));
        check(!ActionBrief.overlaps("2027-01-03","2027-01-01",today,today.plusDays(6)));
        check(!ActionBrief.overlaps("","",today,today));
        check(Knowledge.commonTags("AI 项目 AI","ai，项目").equals(Arrays.asList("ai","项目")));
        check(Knowledge.commonTags("","").isEmpty());
        check(Knowledge.commonTags("申报","申报书").isEmpty());
        System.out.println("ActionBrief OK");
    }
}
