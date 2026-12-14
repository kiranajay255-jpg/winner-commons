import cn.winnerclub.assistant.pilot.LocalPolicy;
public final class LocalPolicyTest {
    static int cases;static void check(boolean b){cases++;if(!b)throw new AssertionError("case "+cases);}
    public static void main(String[] args){
        String root="https://192.168.1.20:8088";
        check(LocalPolicy.download(root,root+"/api/attachment/download?id=asset-abcd"));
        for(String url:new String[]{"http://192.168.1.20:8088/api/attachment/download?id=a","https://evil.example/api/attachment/download?id=a",root+"/api/attachment/download?id=a&token=secret",root+"/api/attachment/download?id=a#x",root+"/api/attachment/delete?id=a",root+"/api/attachment/download?id=../a",root+"/api/attachment/download?id=%2fprivate"})check(!LocalPolicy.download(root,url));
        String hash="a".repeat(64);check(LocalPolicy.packPath("files/"+hash+".md"));
        for(String path:new String[]{"../"+hash+".txt","/files/"+hash+".txt","files/../"+hash+".txt","files/"+hash+".html","files/ABC.txt","files\\"+hash+".txt"})check(!LocalPolicy.packPath(path));
        check(LocalPolicy.filename("../../资料.md").indexOf('/')<0);check(LocalPolicy.filename("a\r\nb.txt").indexOf('\n')<0);check(!LocalPolicy.readable("script.html"));check(LocalPolicy.readable("指南.MD"));check(LocalPolicy.filename("..").equals("资料.txt"));
        System.out.println("PASS local boundary cases: "+cases);
    }
}
