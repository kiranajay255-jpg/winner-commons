import cn.winnerclub.assistant.pilot.HostPolicy;

public final class HostPolicyTest {
    private static int tests=0;
    private static void equal(String actual,String expected) {
        tests++;if (!expected.equals(actual)) throw new AssertionError(actual+" != "+expected);
    }
    private static void reject(String input) {
        tests++;try { HostPolicy.canonicalOrigin(input); } catch (IllegalArgumentException expected) { return; }
        throw new AssertionError("accepted invalid host: "+input);
    }
    private static void check(boolean result) { tests++;if (!result) throw new AssertionError("origin check failed"); }
    public static void main(String[] args) {
        equal(HostPolicy.canonicalOrigin("192.168.1.20:8088"),"https://192.168.1.20:8088");
        equal(HostPolicy.canonicalOrigin("https://10.0.0.2/"),"https://10.0.0.2");
        equal(HostPolicy.canonicalOrigin(" https://172.16.2.3:443 "),"https://172.16.2.3");
        for (String input:new String[]{"http://192.168.1.20","https://127.0.0.1","https://localhost","https://8.8.8.8",
                "https://192.168.1.20:0","https://192.168.1.20:65536","https://192.168.1.20:","https://192.168.1.20?token=secret",
                "https://user:password@192.168.1.20","https://192.168.1.20/path","https://192.168.1.20#fragment",
                "https://192.168.1.20.evil.example","https://192.168.001.20","https://[::1]","https://172.32.0.1","https://192.169.0.1",
                "javascript:alert(1)","file:///etc/passwd","https://256.1.1.1","https://10.0.0.1:-1"}) reject(input);
        check(HostPolicy.sameOrigin("https://192.168.1.20:8088","https://192.168.1.20:8088/api/governance/operation-results"));
        check(HostPolicy.sameOrigin("https://10.0.0.1","https://10.0.0.1:443/?view=governance"));
        check(!HostPolicy.sameOrigin("https://10.0.0.1","http://10.0.0.1/"));
        check(!HostPolicy.sameOrigin("https://10.0.0.1","https://10.0.0.1:8088/"));
        check(!HostPolicy.sameOrigin("https://10.0.0.1","https://attacker@10.0.0.1/"));
        check(!HostPolicy.sameOrigin("https://10.0.0.1","https://10.0.0.1.evil.example/"));
        check(!HostPolicy.sameOrigin("https://10.0.0.1","file:///data/local"));
        System.out.println("PASS "+tests+" host/origin policy cases");
    }
}
