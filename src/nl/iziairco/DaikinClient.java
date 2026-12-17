package nl.iziairco;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import android.os.SystemClock;

/** Only verified local BRP069 plaintext endpoints. Never invokes WF-RAC or cloud APIs. */
final class DaikinClient {
    private final String address;
    private AirconStore.Connection identity;
    private Diagnostics log;
    private LocalAircon.ConnectionFactory network;
    private BooleanSupplier allowed=()->false;
    private volatile boolean cancelled;
    private volatile HttpURLConnection active;
    private long latency;
    private volatile long blockedUntil;
    private boolean identified;
    private String profile="Daikin BRP069 (experimental)";
    private String inventory="";
    DaikinClient(String address,AirconStore.Connection identity,Diagnostics log){
        this.address=address;this.identity=identity;this.log=log;
    }
    void route(LocalAircon.ConnectionFactory network,BooleanSupplier allowed){this.network=network;this.allowed=allowed;}
    void cancel(){cancelled=true;HttpURLConnection c=active;if(c!=null)c.disconnect();}
    void keepLog(Diagnostics dest){dest.appendTrace(log.snapshot());log=dest;}
    AirconStore.Connection connection(){return identity;}
    long latency(){return latency;}
    long cooldown(){return Math.max(0,blockedUntil-SystemClock.elapsedRealtime());}
    String profile(){return profile;}
    String inventory(){return inventory;}
    private void check(long deadline)throws IOException{
        if(cancelled||network==null||!allowed.getAsBoolean())throw new InterruptedIOException("Local route unavailable");
        if(SystemClock.elapsedRealtime()>=deadline)throw new SocketTimeoutException("Daikin deadline");
        if(cooldown()>0)throw new LocalAircon.RateLimited(cooldown());
    }
    private Map<String,String> request(String path,Map<String,String> params,long deadline)throws Exception{
        return request(path,params,deadline,null);
    }
    private Map<String,String> request(String path,Map<String,String> params,long deadline,
                                       ConnectionFeedback.Command feedback)throws Exception{
        check(deadline);
        StringBuilder url=new StringBuilder("http://").append(address).append('/').append(path);
        if(params!=null)for(Map.Entry<String,String> e:params.entrySet()){
            url.append(url.indexOf("?")<0?'?':'&').append(e.getKey()).append('=').append(URLEncoder.encode(e.getValue(),"UTF-8"));
        }
        HttpURLConnection c=network.open(new URL(url.toString()));active=c;
        long start=SystemClock.elapsedRealtime();
        try{
            check(deadline);
            int remaining=(int)Math.max(1,Math.min(3000,deadline-start));
            c.setConnectTimeout(Math.min(2000,remaining));c.setReadTimeout(remaining);
            c.setInstanceFollowRedirects(false);c.setUseCaches(false);
            c.setRequestMethod("GET"); c.setRequestProperty("Connection","close");
            if(feedback!=null)feedback.writeAttempted();
            int status=c.getResponseCode();
            if(status==429){blockedUntil=SystemClock.elapsedRealtime()+30000;throw new LocalAircon.RateLimited(30000);}
            if(status!=200){log.record("Daikin · HTTP probe status · "+status);throw new IOException("Daikin HTTP "+status);}
            try(InputStream in=c.getInputStream();ByteArrayOutputStream data=new ByteArrayOutputStream()){
                byte[] buffer=new byte[1024];int n;
                while((n=in.read(buffer))!=-1){check(deadline);if(data.size()+n>16384)throw new IOException("Oversized response");data.write(buffer,0,n);}
                check(deadline);
                Map<String,String> fields;
                try{fields=DaikinProtocol.parse(data.toString("UTF-8"));}
                catch(IOException invalid){log.record("Daikin · HTTP response rejected");throw invalid;}
                if(DaikinProtocol.CONTROL.equals(path)){latency=SystemClock.elapsedRealtime()-start;log.statusTiming("http",latency);}
                return fields;
            }
        }catch(SocketTimeoutException timeout){log.record("Daikin · HTTP timeout");throw timeout;}
        catch(ConnectException refused){log.record("Daikin · HTTP connection failed");throw refused;}
        finally{active=null;c.disconnect();}
    }
    private void identify(Map<String,String> basic)throws Exception{
        String mac=DaikinProtocol.identity(basic);
        AirconStore.Connection next=new AirconStore.Connection(mac,mac,null,"http",identity.preferHttp,"DAIKIN");
        if(identity.identified()&&!identity.sameModule(next))throw new LocalAircon.LinkFailure("unit.changed_device");
        identity=next;identified=true;
        String version=basic.get("ver");
        if(version!=null&&version.matches("[0-9_.-]{1,24}"))profile="Daikin BRP069 · "+version;
    }
    synchronized AirconFrame pair(boolean collect)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+15000;
        Map<String,String> control=null,sensors=Collections.emptyMap();
        StringBuilder report=new StringBuilder();
        String[] paths=collect?DaikinProtocol.INVENTORY:new String[]{DaikinProtocol.BASIC,DaikinProtocol.CONTROL};
        for(String path:paths){
            long start=SystemClock.elapsedRealtime();
            try{
                Map<String,String> f=request(path,null,Math.min(deadline,start+2500));
                if(path.equals(DaikinProtocol.BASIC))identify(f);
                if(path.equals(DaikinProtocol.CONTROL))control=f;
                if(path.equals(DaikinProtocol.SENSOR))sensors=f;
                if(path.equals(DaikinProtocol.MODEL)){
                    String m=f.get("model");if(m!=null&&m.matches("[A-Za-z0-9_-]{1,24}"))profile+=" · model "+m;
                }
                report.append(path).append(" OK ").append(SystemClock.elapsedRealtime()-start).append(" ms ").append(DaikinProtocol.safeInventory(f)).append('\n');
            }catch(Exception e){
                report.append(path).append(" ").append(e.getClass().getSimpleName()).append(" ").append(SystemClock.elapsedRealtime()-start).append(" ms\n");
                if(path.equals(DaikinProtocol.BASIC))throw e;
            }
        }
        if(cancelled||!allowed.getAsBoolean())throw new InterruptedIOException("Pairing cancelled");
        if(control==null)throw new IOException("No verified Daikin control status");
        if(collect){inventory=report.toString();log.record("Daikin pairing inventory\n"+inventory);}
        log.record("Daikin · HTTP verified · "+latency+" ms");
        return DaikinProtocol.status(control,sensors);
    }
    synchronized AirconFrame read()throws Exception{
        long deadline=SystemClock.elapsedRealtime()+10000;
        if(!identified)identify(request(DaikinProtocol.BASIC,null,deadline));
        Map<String,String> c=request(DaikinProtocol.CONTROL,null,deadline),s=Collections.emptyMap();
        try{s=request(DaikinProtocol.SENSOR,null,deadline);}catch(LocalAircon.RateLimited e){throw e;}catch(IOException ignored){}
        check(deadline);
        return DaikinProtocol.status(c,s);
    }
    synchronized AirconFrame apply(Map<AirconFrame.Field,Integer> changes,Runnable verifying)throws Exception{
        return apply(changes,verifying,new ConnectionFeedback.Command());
    }
    synchronized AirconFrame apply(Map<AirconFrame.Field,Integer> changes,Runnable verifying,
                                   ConnectionFeedback.Command feedback)throws Exception{
        return apply(changes,verifying,feedback,null);
    }
    synchronized AirconFrame apply(Map<AirconFrame.Field,Integer> changes,Runnable verifying,
                                   ConnectionFeedback.Command feedback,ExternalPriority.Context external)throws Exception{
        long deadline=SystemClock.elapsedRealtime()+12000;
        identify(request(DaikinProtocol.BASIC,null,deadline));
        Map<String,String> current=request(DaikinProtocol.CONTROL,null,deadline);
        AirconFrame verified = null;
        if (external != null) {
            try { verified = DaikinProtocol.status(current,Collections.emptyMap()); }
            catch (IOException unavailable) { /* No external inference from undecodable status. */ }
            if (verified != null) external.check(verified);
        }
        Map<String,String> params;
        try { params=DaikinProtocol.command(current,changes); }
        catch (IOException invalid) {
            if (verified == null || feedback == null) throw invalid;
            feedback.rejectedWithObservation(verified);
            throw new LocalAircon.LinkFailure("unit.invalid_state", invalid);
        }
        request("aircon/set_control_info",params,deadline,feedback); // exactly one write; never replay an uncertain write
        verifying.run();
        AirconFrame after=read();
        for(Map.Entry<AirconFrame.Field,Integer> e:changes.entrySet()){
            int v=e.getValue();boolean matches;
            switch(e.getKey()){
                case POWER: matches=after.on==(v==1);break;
                case MODE:matches=after.mode==v;break;
                case TEMPERATURE:matches=after.setpoint==v;break;
                case FAN:matches=after.fan==v;break;
                default:matches=false;
            }
            if(!matches)throw new LocalAircon.Unconfirmed(after);
        }
        return after;
    }
}
