package nl.iziairco;

/** User-selectable MHI setpoints, without changing protocol decoding of reported values. */
final class TemperatureLimits {
    private TemperatureLimits() {}
    static final int MIN=18, MAX=30;
    static boolean valid(int value) { return value>=MIN && value<=MAX; }
    static boolean canStep(double current,int direction) {
        return Double.isFinite(current) && (direction==1 ? current<MAX : direction==-1 && current>MIN);
    }
    static int step(double current,int direction) {
        if (!canStep(current,direction)) throw new IllegalArgumentException("Temperature step unavailable");
        int next=direction>0?(int)Math.floor(current)+1:(int)Math.ceil(current)-1;
        return Math.max(MIN,Math.min(MAX,next));
    }
}
