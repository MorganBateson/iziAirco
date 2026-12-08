package nl.iziairco;
/** Only a non-default, most-specific matching explicit exclusion may enable OS routing. */
final class VpnRoutePolicy {
    private int prefix=-1;
    private boolean exclusion;
    void consider(int bits,boolean excluded) {
        if(bits<0 || bits>32) return;
        if(bits>prefix) {prefix=bits;exclusion=excluded;}
        else if(bits==prefix && !excluded) exclusion=false;
    }
    boolean excluded() { return prefix>0 && exclusion; }
}
