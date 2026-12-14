package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.net.nsd.*;
import android.os.Handler;
import android.os.Looper;
import java.net.*;
import java.util.function.Consumer;

/** DNS-SD is only a candidate address. Never accept a new key from discovery. */
final class NearbyCircle {
    private static final String TYPE="_winnergroup._tcp.";
    private final NsdManager manager;
    private final Handler main=new Handler(Looper.getMainLooper());
    private NsdManager.RegistrationListener registration;
    private NsdManager.DiscoveryListener discovery;
    private boolean stopped;

    NearbyCircle(Context c){manager=(NsdManager)c.getSystemService(Context.NSD_SERVICE);}
    void advertise(String group){
        NsdServiceInfo service=new NsdServiceInfo();
        service.setServiceType(TYPE);service.setServiceName("Winner-"+group);service.setPort(Circle.PORT);
        registration=new NsdManager.RegistrationListener(){
            public void onServiceRegistered(NsdServiceInfo s){}
            public void onServiceUnregistered(NsdServiceInfo s){}
            public void onRegistrationFailed(NsdServiceInfo s,int e){}
            public void onUnregistrationFailed(NsdServiceInfo s,int e){}
        };
        try{manager.registerService(service,NsdManager.PROTOCOL_DNS_SD,registration);}
        catch(RuntimeException ignored){registration=null;}
    }
    void find(String group,Consumer<String> found){
        discovery=new NsdManager.DiscoveryListener(){
            public void onDiscoveryStarted(String type){}
            public void onDiscoveryStopped(String type){}
            public void onStartDiscoveryFailed(String type,int e){main.post(()->finish(null,found));}
            public void onStopDiscoveryFailed(String type,int e){}
            public void onServiceLost(NsdServiceInfo s){}
            public void onServiceFound(NsdServiceInfo info){
                if(!("Winner-"+group).equals(info.getServiceName()))return;
                main.post(()->{
                    if(stopped)return;
                    try{
                        manager.resolveService(info,new NsdManager.ResolveListener(){
                            public void onResolveFailed(NsdServiceInfo s,int e){}
                            public void onServiceResolved(NsdServiceInfo s){
                                InetAddress ip=s.getHost();
                                if(s.getPort()==Circle.PORT && ip instanceof Inet4Address && ip.isSiteLocalAddress())
                                    main.post(()->finish(ip.getHostAddress(),found));
                            }
                        });
                    }catch(RuntimeException ignored){}
                });
            }
        };
        try{
            manager.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,discovery);
            main.postDelayed(()->finish(null,found),8000);
        }catch(RuntimeException e){finish(null,found);}
    }
    private void finish(String ip,Consumer<String> found){
        if(stopped)return;
        stop();found.accept(ip);
    }
    void stop(){
        stopped=true;main.removeCallbacksAndMessages(null);
        try{if(discovery!=null)manager.stopServiceDiscovery(discovery);}catch(RuntimeException ignored){}
        try{if(registration!=null)manager.unregisterService(registration);}catch(RuntimeException ignored){}
    }
}
