package nl.iziairco;

/** Conservative local pacing only; not a shared cross-device lock. */
final class PollPolicy {
    private PollPolicy() {}
    // IZ-045: activity tiers for the sensitive module only. Background polling is already stopped.
    static final long RECENT_COMMAND=180000L;
    static final long IDLE_OBSERVER=600000L;
    static long interval(boolean affected,boolean selected,String installation,String unit) {
        return interval(affected,selected,false,false,installation,unit);
    }
    // A visible detail screen or a recent own command keeps the active 30 s cadence, even when idle.
    static long interval(boolean affected,boolean detailVisible,boolean recentCommand,boolean idle,
                         String installation,String unit) {
        if(!affected) return 15000L;
        long base=detailVisible||recentCommand ? 30000L : idle ? 60000L : 45000L;
        return base+jitter(installation,unit);
    }
    static boolean recentCommand(long now,long lastCommandAt) {
        return lastCommandAt>0 && now-lastCommandAt<RECENT_COMMAND;
    }
    static boolean idle(long now,long lastInteractionAt) {
        return lastInteractionAt>0 && now-lastInteractionAt>=IDLE_OBSERVER;
    }
    static long jitter(String installation,String unit) {
        return Math.floorMod((String.valueOf(installation)+":"+unit).hashCode(),5001);
    }
    static long deadline(long now,long delay) {
        return now+Math.min(Math.max(0,delay),Long.MAX_VALUE-now);
    }
    static long afterLimit(long remaining,String installation,String unit) {
        return deadline(Math.max(0,remaining),1000L+jitter(installation,unit));
    }
    // Apply the spread at the transport gate, not just at the periodic poll scheduler.
    // The local exponential component is capped; a server minimum is never shortened.
    static long rateLimitDelay(long minimum,int refusals,String installation,String module) {
        return rateLimitDelay(minimum,refusals,installation,module,false,0d);
    }
    // IZ-045: spread is re-drawn by the caller for every new 429 and only ever lengthens the local
    // backoff (at most +25 %); an idle observer waits x1.5 so an actively used client recovers first.
    // The 300 s cap applies to the exponential base; Retry-After remains an unshortened floor.
    static long rateLimitDelay(long minimum,int refusals,String installation,String module,
                               boolean idleObserver,double spread) {
        long backoff=Math.min(300000L,15000L << Math.min(Math.max(0,refusals),5));
        if(idleObserver) backoff=Math.min(300000L,backoff+backoff/2);
        double fraction=Double.isNaN(spread)?0d:Math.min(0.25d,Math.max(0d,spread));
        backoff+=(long)(backoff*fraction);
        return afterLimit(Math.max(minimum,backoff),installation,module);
    }
    static long remaining(long now,long retryAt) {
        return retryAt>now ? retryAt-now : 0L;
    }
    static boolean refreshAllowed(long now,long retryAt,long transportRemaining) {
        return remaining(now,retryAt)==0 && transportRemaining<=0;
    }
    static boolean statusDue(long now,long lastStatusAt,long interval,boolean rateLimitRecovery) {
        return rateLimitRecovery || lastStatusAt==0 || now-lastStatusAt>=interval;
    }
    static long secondsRemaining(long remaining) {
        return remaining<=0 ? 0L : 1L+(remaining-1L)/1000L;
    }
}
