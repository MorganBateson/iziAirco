package nl.iziairco;

import java.util.LinkedHashMap;
import java.util.Map;

final class MhiDiscoverySmoke {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        Map<String,String> hosts=new LinkedHashMap<>();
        MhiDiscoverySession<String> scan=new MhiDiscoverySession<>(hosts);
        check(scan.outcome()==MhiDiscoverySession.Outcome.INCOMPLETE,"not started is not empty");
        scan.started();
        check(!MhiDiscoverySession.allowDaikin(true,false,false,scan.outcome()),"no early fallback on empty interim results");
        check(scan.found("one","first")&&!scan.found("one","duplicate"),"duplicate announcement ignored");
        MhiDiscoverySession.Ticket<String> one=scan.next();
        check(one!=null&&"first".equals(one.service)&&scan.next()==null,"serialized resolution");
        check(scan.finish(one,"192.168.1.10",false),"first resolution");
        check(hosts.size()==1&&scan.outcome()==MhiDiscoverySession.Outcome.COMPLETE_RESULTS,"first visible candidate");
        check(!MhiDiscoverySession.allowDaikin(true,true,true,scan.outcome()),"positive MHI never crosses brand");
        // Later ads still belong to the same collection, even after the first positive.
        scan.found("two","second");scan.found("three","third");
        check(scan.outcome()==MhiDiscoverySession.Outcome.INCOMPLETE,"pending results not complete");
        MhiDiscoverySession.Ticket<String> two=scan.next();
        scan.finish(two,null,true);
        MhiDiscoverySession.Ticket<String> three=scan.next();
        scan.finish(three,"192.168.1.12",false);
        check(hosts.size()==2,"live list accumulates while retry pending");
        MhiDiscoverySession.Ticket<String> retry=scan.next();
        check(!scan.finish(two,"192.168.1.199",false),"late callback from prior attempt cannot finish a retry");
        scan.finish(retry,"192.168.1.11",false);
        check(hosts.size()==3&&scan.outcome()==MhiDiscoverySession.Outcome.COMPLETE_RESULTS,"delayed third device captured");
        long old=scan.lost("one");
        check(hosts.containsKey("one"),"lost result retained");
        scan.found("one","first-new");
        long recent=scan.lost("one");
        scan.expire("one",old);
        check(hosts.containsKey("one"),"old loss timer cannot delete retained newer announcement");
        scan.expire("one",recent);
        check(!hosts.containsKey("one"),"current loss timer expires result");
        check(scan.next()==null,"lost queued ticket skipped");
        String summary=scan.summary();
        check(!summary.contains("192.168")&&!summary.contains("one")&&!summary.contains("first-new"),"summary counts only");
        scan.close();

        MhiDiscoverySession<String> fail=new MhiDiscoverySession<>(hosts);
        fail.started();fail.found("changing","a");
        MhiDiscoverySession.Ticket<String> a=fail.next();
        fail.finish(a,null,true);
        fail.lost("changing");fail.found("changing","b");
        MhiDiscoverySession.Ticket<String> b=fail.next();
        check("b".equals(b.service),"stale queued retry skipped");
        fail.finish(b,null,true);
        MhiDiscoverySession.Ticket<String> c=fail.next();
        fail.finish(c,null,true);
        fail.lost("changing");fail.found("changing","c");
        check(fail.next()==null&&fail.outcome()==MhiDiscoverySession.Outcome.INCOMPLETE,"three attempts across rediscovery");
        check(!MhiDiscoverySession.allowDaikin(true,true,false,fail.outcome()),"failure not zero Mitsubishi");
        fail.close();

        MhiDiscoverySession<String> rejected=new MhiDiscoverySession<>(hosts);
        rejected.started();rejected.found("ineligible","x");
        rejected.finish(rejected.next(),null,false);
        check(rejected.outcome()==MhiDiscoverySession.Outcome.INCOMPLETE,"ineligible advertisement is not certified empty");
        rejected.close();

        MhiDiscoverySession<String> oldScan=new MhiDiscoverySession<>(hosts);
        oldScan.started();oldScan.found("stale","a");
        MhiDiscoverySession.Ticket<String> stale=oldScan.next();
        MhiDiscoverySession.ResolveGate<String> gate=new MhiDiscoverySession.ResolveGate<>();
        check(gate.acquire(stale)&&gate.busy(),"platform resolver remains occupied");
        oldScan.close();
        MhiDiscoverySession<String> newScan=new MhiDiscoverySession<>(hosts);
        newScan.started();
        check(!oldScan.finish(stale,"192.168.1.99",false)&&hosts.isEmpty(),"late resolve invalidated after cancel/rescan");
        check(!oldScan.found("stale","b"),"late found callback rejected");
        newScan.found("new","a");
        MhiDiscoverySession.Ticket<String> fresh=newScan.next();
        check(!gate.acquire(fresh),"new window cannot overlap prior platform resolve");
        check(gate.release(stale)&&gate.acquire(fresh)&&!gate.release(stale)&&gate.busy(),"late callback cannot release newer resolve");
        check(gate.release(fresh)&&newScan.finish(fresh,"192.168.1.44",false),"new resolve finishes independently");
        check(newScan.outcome()==MhiDiscoverySession.Outcome.COMPLETE_RESULTS,"new result retained");
        newScan.close();
        newScan=new MhiDiscoverySession<>(hosts);newScan.started();
        check(newScan.outcome()==MhiDiscoverySession.Outcome.COMPLETE_EMPTY,"clean completed empty");
        check(!MhiDiscoverySession.allowDaikin(false,true,false,newScan.outcome()),"route change cancels fallback");
        check(MhiDiscoverySession.allowDaikin(true,true,false,newScan.outcome()),"only clean empty completed MHI permits Daikin");
        newScan.failed();
        check(!MhiDiscoverySession.allowDaikin(true,true,false,newScan.outcome()),"start/stop failure blocks fallback");
        newScan.close();
        check(!MhiDiscoverySession.allowDaikin(true,true,false,newScan.outcome()),"cancel blocks fallback");
        System.out.println("MhiDiscoverySmoke PASS: delayed candidates, serial resolution, bounded rediscovery, retention tokens, stale callbacks, route/brand gates, private counts");
    }
}
