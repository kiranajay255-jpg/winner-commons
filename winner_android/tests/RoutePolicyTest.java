import cn.winnerclub.assistant.pilot.*;
import java.util.*;
public final class RoutePolicyTest {
 public static void main(String[] args)throws Exception{
  List<String> routes=Arrays.asList("https://192.168.1.2:8088","https://100.90.0.1:8088");
  List<String> attempted=new ArrayList<>();String selected=RoutePolicy.select(routes,origin->{attempted.add(origin);if(origin.equals(routes.get(0)))throw new Exception("offline LAN");});
  if(!selected.equals(routes.get(1))||attempted.size()!=2)throw new AssertionError("fallback");
  attempted.clear();RoutePolicy.select(routes,attempted::add);if(attempted.size()!=1)throw new AssertionError("extra probes");
  if(RoutePolicy.validate(Arrays.asList(routes.get(0),routes.get(0))).size()!=1)throw new AssertionError("dedup");
  for(String bad:new String[]{"https://100.63.0.1","https://100.128.0.1","https://8.8.8.8","http://100.90.0.1","https://100.090.0.1"}){try{RoutePolicy.validate(Arrays.asList(bad));throw new AssertionError(bad);}catch(IllegalArgumentException good){}}
  try{RoutePolicy.select(routes,x->{throw new Exception("unavailable");});throw new AssertionError("silent success");}catch(java.io.IOException good){if(!good.getMessage().contains(routes.get(0))||!good.getMessage().contains(routes.get(1)))throw new AssertionError("diagnostics");}
  try {
   RoutePolicy.select(routes, route -> {
    if (route.equals(routes.get(0))) throw new java.net.SocketTimeoutException();
    throw new javax.net.ssl.SSLHandshakeException("untrusted");
   });
   throw new AssertionError("missing failure");
  } catch (RoutePolicy.Unreachable failure) {
   if (!(failure.getCause() instanceof javax.net.ssl.SSLHandshakeException) ||
       !failure.getMessage().contains("连接超时") || !failure.getMessage().contains("证书")) {
    throw new AssertionError("route-specific diagnosis", failure);
   }
  }
  System.out.println("PASS 10 route policy cases");
 }
}
