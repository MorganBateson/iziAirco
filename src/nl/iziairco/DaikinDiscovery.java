package nl.iziairco;

import java.net.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import android.os.SystemClock;

/** Explicit bounded local LAN UDP discovery. No subnet port scan. */
final class DaikinDiscovery {
    static Map<String,String> search(LanScope route,BooleanSupplier allowed,Consumer<String> log,
                                     Consumer<List<String>> progress)throws Exception{
        long start=SystemClock.elapsedRealtime();
        DaikinDiscoveryStats stats=new DaikinDiscoveryStats();
        String outcome="route_unavailable";
        try{
            if(route==null||route.vpnExcludedRoute()||!allowed.getAsBoolean())throw new java.io.InterruptedIOException();
            Set<InetAddress> destinations=new LinkedHashSet<>(route.broadcasts());
            if(destinations.isEmpty())throw new java.io.IOException("No eligible broadcast address");
            outcome="socket_error";
            try(DatagramSocket socket=new DatagramSocket(null)){
                socket.setReuseAddress(false);
                socket.setBroadcast(true);
                route.network.bindSocket(socket);
                socket.bind(new InetSocketAddress(30000));
                socket.setSoTimeout(200);
                byte[] query="DAIKIN_UDP/common/basic_info".getBytes(StandardCharsets.UTF_8);
                // One bounded retry on the same selected subnet(s), not a scan.
                long deadline=SystemClock.elapsedRealtime()+3500;
                long retryAt=SystemClock.elapsedRealtime()+1200;
                boolean retried=false;
                byte[] data=new byte[4096];
                List<String> visible=Collections.emptyList();
                for(InetAddress dest:destinations){
                    if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException();
                    stats.attempted++;
                    try{socket.send(new DatagramPacket(query,query.length,dest,30050));stats.sent++;}
                    catch(java.io.IOException failed){stats.sendErrors++;}
                }
                while(SystemClock.elapsedRealtime()<deadline&&stats.eligible()<50&&stats.received<512){
                    if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException();
                    if(!retried&&SystemClock.elapsedRealtime()>=retryAt){
                        retried=true;
                        if(stats.eligible()==0)for(InetAddress dest:destinations){
                            if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException();
                            stats.attempted++;
                            try{socket.send(new DatagramPacket(query,query.length,dest,30050));stats.sent++;}
                            catch(java.io.IOException failed){stats.sendErrors++;}
                        }
                    }
                    DatagramPacket response=new DatagramPacket(data,data.length);
                    try{socket.receive(response);}catch(SocketTimeoutException next){continue;}
                    catch(java.io.IOException failed){stats.receiveErrors++;throw failed;}
                    if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException();
                    String host=response.getAddress().getHostAddress();
                    stats.accept(host,route.contains(host),response.getLength()>=data.length,
                        new String(data,0,response.getLength(),StandardCharsets.UTF_8));
                    // Live preview is never a pairing or verification decision. Publish only changed,
                    // eligible addresses; a later conflicting identity removes its candidate again.
                    List<String> snapshot=new ArrayList<>(stats.results().values());
                    if(!snapshot.equals(visible)){
                        visible=snapshot;
                        if(allowed.getAsBoolean())progress.accept(Collections.unmodifiableList(snapshot));
                    }
                }
                if(!allowed.getAsBoolean())throw new java.io.InterruptedIOException();
                if(stats.sent==0){outcome="send_failed";throw new java.io.IOException("UDP send failed");}
                outcome=stats.received>=512||stats.eligible()>=50?"bounded_limit":"receive_window_complete";
                return stats.results();
            }
        }catch(java.io.InterruptedIOException cancelled){outcome="cancelled_or_route_changed";throw cancelled;}
        finally{log.accept(stats.summary(outcome,SystemClock.elapsedRealtime()-start));}
    }
}
