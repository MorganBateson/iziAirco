package nl.iziairco;

import java.util.*;
import java.io.IOException;

/** Counts only; never logs raw datagrams, addresses, identifiers or credentials. */
final class DaikinDiscoveryStats {
    int attempted,sent,sendErrors,received,receiveErrors,outside,truncated,malformed,unsupported,duplicates,conflicts;
    private final Map<String,String> found=new LinkedHashMap<>();
    private final Set<String> conflicted=new HashSet<>();
    void accept(String host,boolean local,boolean oversized,String body){
        received++;
        if(!local){outside++;return;}
        if(oversized){truncated++;return;}
        Map<String,String> fields;
        try{fields=DaikinProtocol.parse(body);}catch(IOException invalid){malformed++;return;}
        String mac;
        try{mac=DaikinProtocol.identity(fields);}catch(IOException invalid){unsupported++;return;}
        if(conflicted.contains(mac)){conflicts++;return;}
        String old=found.get(mac);
        if(old!=null){
            if(old.equals(host)){duplicates++;return;}
            found.remove(mac);conflicted.add(mac);conflicts++;return;
        }
        found.put(mac,host);
    }
    int eligible(){return found.size();}
    Map<String,String> results(){return new LinkedHashMap<>(found);}
    String summary(String outcome,long elapsed){
        return "Daikin · UDP result · "+outcome+" · elapsed_ms="+elapsed+" · attempted="+attempted
            +" · sent="+sent+" · send_errors="+sendErrors+" · received="+received+" · receive_errors="+receiveErrors
            +" · outside_lan="+outside+" · truncated="+truncated+" · malformed="+malformed
            +" · unsupported="+unsupported+" · duplicates="+duplicates+" · conflicts="+conflicts+" · eligible="+eligible();
    }
}
