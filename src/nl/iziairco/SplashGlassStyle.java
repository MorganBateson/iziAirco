package nl.iziairco;

/** Shared, local analytic light field; no captured screen, bitmap or platform blur dependency. */
final class SplashGlassStyle {
    static final float SLOPE = .33f;
    static final float AMBIENT_HALF_WIDTH = .075f;
    static final float FROSTED_HALF_WIDTH = .145f;
    static final float[] RIBBON_STOPS = {0f,.20f,.50f,.80f,1f};
    static final int[] AMBIENT_RIBBON = {0x00bfeaff,0x0dbfeaff,0x2bbfeaff,0x0dbfeaff,0x00bfeaff};
    static final int[] FROSTED_RIBBON = {0x00bfeaff,0x0abfeaff,0x1fbfeaff,0x0abfeaff,0x00bfeaff};
    static final int[] GLASS_TINT = {0x1de8f7ff,0x0ecce7ff,0x23e3f7ff};
    static final int[] EDGE_GLOW = {0x24e6faff,0x08d0efff,0x25d9f9ff};
    static final int[] OUTER_RIM = {0xe0f3fdff,0x65d8f3ff,0xc0e5fbff};
    static final int[] INNER_RIM = {0x80e5faff,0x28d4f1ff,0x85e2fbff};

    /** Both fields are centered on exactly the same rising diagonal, with only softness changed. */
    static float[] ribbon(float w,float h,boolean frosted) {
        float half=Math.min(w,h)*(frosted?FROSTED_HALF_WIDTH:AMBIENT_HALF_WIDTH);
        float norm=(float)Math.sqrt(1f+SLOPE*SLOPE);
        float dx=half*SLOPE/norm,dy=half/norm;
        return new float[]{w*.5f-dx,h*.5f-dy,w*.5f+dx,h*.5f+dy};
    }

    private SplashGlassStyle() {}
}
