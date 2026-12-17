package nl.iziairco;

/** Conservative local pacing only; not a shared cross-device lock. */
final class PollPolicy {
    private PollPolicy() {}
    static long interval(boolean affected,boolean selected,String installation,String unit) {
        if(!affected) return 15000L;
        return (selected?30000L:45000L)+jitter(installation,unit);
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
        long backoff=Math.min(300000L,15000L << Math.min(Math.max(0,refusals),5));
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
