package nl.iziairco;
public final class Rc4Smoke {
    static void check(boolean yes,String what){if(!yes)throw new AssertionError(what);}
    public static void main(String[] args) {
        VpnRoutePolicy unknown=new VpnRoutePolicy();
        check(!unknown.excluded(),"unknown route denied");
        unknown.consider(0,true);
        check(!unknown.excluded(),"default exclusion not sufficient");
        VpnRoutePolicy local=new VpnRoutePolicy();
        local.consider(0,false);local.consider(24,true);
        check(local.excluded(),"explicit subnet exclusion");
        local.consider(32,false);
        check(!local.excluded(),"specific VPN route wins");
        VpnRoutePolicy tied=new VpnRoutePolicy();
        tied.consider(24,false);tied.consider(24,true);
        check(!tied.excluded(),"ambiguous matching route denied");
        check(LifecyclePolicy.allows(true,true,true),"foreground unlocked");
        for(int i=0;i<7;i++)check(!LifecyclePolicy.allows((i&1)!=0,(i&2)!=0,(i&4)!=0),"standby gate "+i);
        check(!LifecyclePolicy.sameEpoch(2,1) && LifecyclePolicy.sameEpoch(2,2),"stale epoch denied");
        check(PollPolicy.interval(false,true,"a","b")==15000,"legacy cadence");
        long selected=PollPolicy.interval(true,true,"a","b"),overview=PollPolicy.interval(true,false,"a","b");
        check(selected>=30000&&selected<=35000&&overview-selected==15000,"adaptive intervals");
        check(PollPolicy.jitter("phone","a")!=PollPolicy.jitter("tablet","a"),"independent jitter");
        check(PollPolicy.afterLimit(15000,"a","b")>=16000,"cooldown never shortened");
        check(PollPolicy.deadline(Long.MAX_VALUE-4,10)==Long.MAX_VALUE,"saturating deadline");
        check(PollPolicy.afterLimit(Long.MAX_VALUE,"a","b")==Long.MAX_VALUE,"unbounded Retry-After safe");
        CommandBuffer queue=new CommandBuffer();
        queue.request(AirconFrame.Field.POWER,0,1,1000);
        check(queue.begin(1499,true,f->1)==null,"debounce");
        CommandBuffer.Batch batch=queue.begin(1500,true,f->1);
        check(batch!=null,"command dispatched");
        queue.request(AirconFrame.Field.FAN,3,1,1600);
        queue.clear();
        queue.requeueSeparately(batch);
        check(!queue.isPending()&&queue.begin(5000,true,f->1)==null,"pause invalidates queued/in-flight batches");
        System.out.println("RC4 smoke tests passed: VPN route precedence, lifecycle gates, pacing, cooldown, discarded command batches");
    }
}
