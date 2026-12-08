package nl.iziairco;

/** Width policy independent of Android views so it can be regression tested on the host. */
final class AdaptiveLayout {
    private AdaptiveLayout() {}
    static boolean masterDetail(int width,float fontScale) {
        return width>=840 && width/Math.max(1f,fontScale)>=760;
    }
    static int railWidth(int width) {
        return Math.max(270,Math.min(390,width/3));
    }
    static int detailWidth(int width) { return width-railWidth(width)-29; }
    static boolean detailColumns(int width,float fontScale) {
        return masterDetail(width,fontScale) && detailWidth(width)>=500 && fontScale<=1.2f;
    }
    static int featureColumns(int width,float fontScale) {
        return detailWidth(width)>=1040 && fontScale<=1.1f ? 4 : 2;
    }
}
