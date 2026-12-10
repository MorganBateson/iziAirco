package nl.iziairco;

import java.net.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import android.os.SystemClock;

/** Explicit single local-Wi-Fi UDP discovery. No subnet port scan. */
final class DaikinDiscovery {
    static Map<String,String> search(LanScope route,BooleanSupplier allowed)throws Exception{
        if(route==null||route.vpnExcludedRoute()||!allowed.getAsBoolean())throw new java.io.InterruptedIOException();
        Map<String,String> found=new LinkedHashMap<>();
        java.util.List<InetAddress> destinations=route.broadcasts();
        if(destinations.isEmpty())throw new java.io.IOException("No eligible broadcast address");
        try(DatagramSocket socket=new DatagramSocket(null)){
            socket.setReuseAddress(false);
            socket.setBroadcast(true);
            route.network.bindSocket(socket);
            socket.bind(new InetSocketAddress(30000));
            socket.setSoTimeout(250);
            byte[] query="DAIKIN_UDP/common/basic_info".getBytes(StandardCharsets.UTF_8);
            for(InetAddress dest:destinations){
                if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException();
                socket.send(new DatagramPacket(query,query.length,dest,30050));
            }
            long deadline=SystemClock.elapsedRealtime()+1800;
            byte[] data=new byte[4096];
            while(SystemClock.elapsedRealtime()<deadline&&found.size()<50){
                if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException();
                DatagramPacket response=new DatagramPacket(data,data.length);
                try{socket.receive(response);}catch(SocketTimeoutException next){continue;}
                String host=response.getAddress().getHostAddress();
                if(!route.contains(host)||response.getLength()>=data.length)continue;
                try{
                    Map<String,String> fields=DaikinProtocol.parse(new String(data,0,response.getLength(),StandardCharsets.UTF_8));
                    String mac=DaikinProtocol.identity(fields);
                    found.put(mac,host);
                }catch(java.io.IOException invalid){/* unrelated or unsupported UDP reply */}
            }
        }
        return found;
    }
}
