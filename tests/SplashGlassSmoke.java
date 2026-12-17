package nl.iziairco;

final class SplashGlassSmoke {
    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }
    private static void close(float a,float b,String message) {
        check(Math.abs(a-b)<.002f,message+" "+a+" != "+b);
    }
    private static float radius(float[] p) {
        return (float)Math.hypot(p[2]-p[0],p[3]-p[1])*.5f;
    }
    private static int maxAlpha(int[] colors) {
        int max=0;for(int color:colors)max=Math.max(max,color>>>24);return max;
    }
    public static void main(String[] args) {
        for(float[] size:new float[][]{{320,640},{392,824},{600,960},{960,600},{844,390},{1280,800}}) {
            float w=size[0],h=size[1];
            float[] outside=SplashGlassStyle.ribbon(w,h,false);
            float[] inside=SplashGlassStyle.ribbon(w,h,true);
            for(float[] line:new float[][]{outside,inside}) {
                close((line[0]+line[2])*.5f,w*.5f,"same x midpoint");
                close((line[1]+line[3])*.5f,h*.5f,"same y midpoint");
                close((line[2]-line[0])/(line[3]-line[1]),SplashGlassStyle.SLOPE,"same normal / rising diagonal");
            }
            close(radius(outside),Math.min(w,h)*SplashGlassStyle.AMBIENT_HALF_WIDTH,"ambient width");
            close(radius(inside),Math.min(w,h)*SplashGlassStyle.FROSTED_HALF_WIDTH,"frosted width");
            check(radius(inside)>radius(outside),"transmitted light softer, not separate ribbon");
        }
        check(maxAlpha(SplashGlassStyle.FROSTED_RIBBON)<maxAlpha(SplashGlassStyle.AMBIENT_RIBBON),"glass lowers peak light contrast");
        check(maxAlpha(SplashGlassStyle.GLASS_TINT)<48,"clear glass, not milky fill");
        for(int[] field:new int[][]{SplashGlassStyle.AMBIENT_RIBBON,SplashGlassStyle.FROSTED_RIBBON}) {
            check((field[0]>>>24)==0 && (field[field.length-1]>>>24)==0,"feathered transparent ends");
            check(field.length==SplashGlassStyle.RIBBON_STOPS.length,"shader stop count");
        }
        check(maxAlpha(SplashGlassStyle.EDGE_GLOW)<48,"restrained glow");
        System.out.println("SplashGlassSmoke PASS: six aspect ratios, aligned diagonal, wider/lower-contrast transmission, transparent tint and restrained rim");
    }
}
