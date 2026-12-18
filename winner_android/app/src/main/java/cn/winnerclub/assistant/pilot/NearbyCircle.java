package cn.winnerclub.assistant.pilot;

import android.content.Context;
import android.net.nsd.*;
import android.os.Handler;
import android.os.Looper;
import java.net.*;
import java.util.function.Consumer;

/** DNS-SD is only a candidate address. Never accept a new key from discovery. */
final class NearbyCircle {
    private final String typeName;
    private final int port;
    private final NsdManager manager;
    private final Handler main=new Handler(Looper.getMainLooper());
    private NsdManager.RegistrationListener registration;
    private NsdManager.DiscoveryListener discovery;
    private boolean stopped;

    NearbyCircle(Context c){this(c,false);}
    NearbyCircle(Context c,boolean study){
        typeName=study?"_winnerstudy._tcp.":"_winnergroup._tcp.";
        port=study?StudyLink.PORT:Circle.PORT;
        manager=(NsdManager)c.getSystemService(Context.NSD_SERVICE);}
    void advertise(String group){
        NsdServiceInfo service=new NsdServiceInfo();
        service.setServiceType(typeName);service.setServiceName("Winner-"+group);service.setPort(port);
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
                if(group.isEmpty()?!info.getServiceName().matches("Winner-[a-f0-9]{12}"):!("Winner-"+group).equals(info.getServiceName()))return;
                main.post(()->{
                    if(stopped)return;
                    try{
                        manager.resolveService(info,new NsdManager.ResolveListener(){
                            public void onResolveFailed(NsdServiceInfo s,int e){}
                            public void onServiceResolved(NsdServiceInfo s){
                                InetAddress ip=s.getHost();
                                if(s.getPort()==port && ip instanceof Inet4Address && ip.isSiteLocalAddress())
                                    main.post(()->finish(ip.getHostAddress(),found));
                            }
                        });
                    }catch(RuntimeException ignored){}
                });
            }
        };
        try{
            manager.discoverServices(typeName,NsdManager.PROTOCOL_DNS_SD,discovery);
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
