package nl.iziairco;

final class UpdateSchedule {
    private UpdateSchedule() {}
    static final long INTERVAL = 6L * 3600000L;
    static long next(long now) { return now + INTERVAL; }
    static long delay(long now,long checkAt,long retryAt,boolean busy) {
        long delay=Math.max(0L,Math.max(checkAt,retryAt)-now);
        if(delay==0L && busy) delay=60000L;
        return Math.min(delay,60000L);
    }
}
