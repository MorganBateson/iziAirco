package nl.iziairco;
final class LifecyclePolicy {
    private LifecyclePolicy() {}
    static boolean allows(boolean foreground,boolean interactive,boolean unlocked) {
        return foreground && interactive && unlocked;
    }
    static boolean sameEpoch(long current,long captured) {return current==captured;}
}
