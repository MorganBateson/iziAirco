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
}
