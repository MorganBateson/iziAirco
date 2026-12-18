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
        // IZ-045 activity tiers (sensitive module only) and per-429 recovery spread.
        long j=PollPolicy.jitter("a","b");
        check(PollPolicy.interval(true,true,false,true,"a","b")==30000+j,"visible detail keeps 30 s while idle");
        check(PollPolicy.interval(true,false,true,true,"a","b")==30000+j,"recent own command keeps 30 s");
        check(PollPolicy.interval(true,false,false,false,"a","b")==45000+j,"attended overview unchanged");
        check(PollPolicy.interval(true,false,false,true,"a","b")==60000+j,"idle observer 60 s");
        check(PollPolicy.interval(false,false,false,true,"a","b")==15000,"other modules unchanged when idle");
        check(PollPolicy.interval(true,false,"a","b")==PollPolicy.interval(true,false,false,false,"a","b"),"legacy overload equivalent");
        check(!PollPolicy.idle(1000000,0) && !PollPolicy.idle(600999,1000) && PollPolicy.idle(601000,1000),"idle after 10 min only");
        check(!PollPolicy.recentCommand(1000000,0) && PollPolicy.recentCommand(180999,1000) && !PollPolicy.recentCommand(181000,1000),"recent command 3 min");
        long base=PollPolicy.rateLimitDelay(0,0,"a","b");
        check(PollPolicy.rateLimitDelay(0,0,"a","b",false,0d)==base,"zero spread equals existing delay");
        check(PollPolicy.rateLimitDelay(0,0,"a","b",false,0.25d)==base+3750,"spread at most +25 %");
        check(PollPolicy.rateLimitDelay(0,0,"a","b",false,0.9d)==base+3750,"spread clamped high");
        check(PollPolicy.rateLimitDelay(0,0,"a","b",false,-1d)==base
            && PollPolicy.rateLimitDelay(0,0,"a","b",false,Double.NaN)==base,"spread never shortens");
        check(PollPolicy.rateLimitDelay(0,0,"a","b",true,0d)==base+7500,"idle observer x1.5");
        check(PollPolicy.rateLimitDelay(0,9,"a","b",true,0d)==PollPolicy.rateLimitDelay(0,9,"a","b"),"observer within base cap");
        check(PollPolicy.rateLimitDelay(0,9,"a","b",false,0.25d)<=PollPolicy.afterLimit(375000,"a","b"),"bounded maximum");
        check(PollPolicy.rateLimitDelay(600000,0,"a","b",true,0.25d)>=601000,"Retry-After floor kept");
        check(PollPolicy.rateLimitDelay(Long.MAX_VALUE,5,"a","b",true,0.25d)==Long.MAX_VALUE,"saturating Retry-After with spread");
        java.util.Set<Long> drawn=new java.util.HashSet<>();
        for(int i=0;i<20;i++)drawn.add(PollPolicy.rateLimitDelay(0,1,"a","b",false,
            java.util.concurrent.ThreadLocalRandom.current().nextDouble(0d,0.25d)));
        check(drawn.size()>1,"spread re-drawn per 429");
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
