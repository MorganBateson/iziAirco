package nl.iziairco;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/** Local vector artwork only; startup timing is controlled by MainActivity. */
final class SplashArtwork extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path wave = new Path();
    SplashArtwork(Context context) {
        super(context);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override protected void onDraw(Canvas canvas) {
        drawScene(canvas,getWidth(),getHeight(),false);
    }

    private void drawScene(Canvas canvas,float w,float h,boolean frosted) {
        if(w<=0 || h<=0) return;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xffffffff); // do not inherit the previous wave stroke's alpha
        paint.setShader(new LinearGradient(0,0,w,h,new int[]{0xff124589,0xff427fc5,0xffc7e7fa},null,Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,w,h,paint);
        // One analytic ambient light ribbon; the glass samples precisely the same location,
        // with a broader/lower-contrast transmission profile, rather than a second highlight.
        float[] line=SplashGlassStyle.ribbon(w,h,frosted);
        paint.setShader(new LinearGradient(line[0],line[1],line[2],line[3],
            frosted?SplashGlassStyle.FROSTED_RIBBON:SplashGlassStyle.AMBIENT_RIBBON,
            SplashGlassStyle.RIBBON_STOPS,Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,w,h,paint);
        paint.setShader(null);
        paint.setColor(0xffffffff);
        layer(canvas,w,h,.77f,.95f,.67f,0xff2876bc,0xffa0d8f6);
        layer(canvas,w,h,.90f,.71f,.91f,0xff154e99,0xff64b7e7);
        layer(canvas,w,h,.96f,.83f,.96f,0xff143d79,0xff4a9ddb);
        paint.setShader(null);
    }

    Drawable glassBackground(View panel,float radius) {
        Glass glass=new Glass(panel,radius);
        // The views are siblings; insets/rotation can change their relative origin even
        // when the panel keeps its size. Invalidate the transmitted scene on either layout.
        addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->glass.invalidateSelf());
        panel.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->glass.invalidateSelf());
        return glass;
    }

    private final class Glass extends Drawable {
        private final View panel;
        private final float radius,density;
        private final Paint glassPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint composite=new Paint();
        private final Path clip=new Path();
        private final RectF rect=new RectF(),rim=new RectF();
        private int alpha=255;
        private ColorFilter colorFilter;

        Glass(View panel,float radius) {
            this.panel=panel;
            this.radius=radius;
            density=getResources().getDisplayMetrics().density;
        }
        private float rounding(RectF r) {
            return Math.max(0,Math.min(radius,Math.min(r.width(),r.height())*.5f));
        }

        @Override public void draw(Canvas canvas) {
            Rect bounds=getBounds();
            if(bounds.isEmpty() || alpha==0) return;
            rect.set(bounds);
            float round=rounding(rect);
            int composited=-1;
            if(alpha!=255 || colorFilter!=null) {
                composite.setAlpha(alpha);
                composite.setColorFilter(colorFilter);
                composited=canvas.saveLayer(rect,composite);
            }
            int saved=canvas.save();
            clip.reset();clip.addRoundRect(rect,round,round,Path.Direction.CW);
            canvas.clipPath(clip);
            // The same local vector scene is re-rendered at its true sibling-relative
            // origin. Only the ribbon profile differs. No wallpaper capture, filter or
            // cached screen-sized bitmap. Waves retain their original positions.
            canvas.translate(rect.left+SplashArtwork.this.getLeft()-panel.getLeft(),
                             rect.top+SplashArtwork.this.getTop()-panel.getTop());
            drawScene(canvas,SplashArtwork.this.getWidth(),SplashArtwork.this.getHeight(),true);
            canvas.restoreToCount(saved);

            glassPaint.setStyle(Paint.Style.FILL);
            glassPaint.setColor(0xffffffff);
            glassPaint.setShader(new LinearGradient(rect.left,rect.top,rect.right,rect.bottom,
                SplashGlassStyle.GLASS_TINT,null,Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rect,round,round,glassPaint);
            // A restrained optical edge: low-alpha soft rim, thin outer rim, thin inner rim.
            stroke(canvas,1.8f*density,3f*density,SplashGlassStyle.EDGE_GLOW);
            stroke(canvas,.65f*density,1.15f*density,SplashGlassStyle.OUTER_RIM);
            stroke(canvas,2.4f*density,.65f*density,SplashGlassStyle.INNER_RIM);
            glassPaint.setShader(null);
            glassPaint.setStyle(Paint.Style.FILL);
            if(composited!=-1) canvas.restoreToCount(composited);
        }

        private void stroke(Canvas canvas,float inset,float width,int[] colors) {
            rim.set(rect);rim.inset(inset,inset);
            if(rim.isEmpty())return;
            glassPaint.setStyle(Paint.Style.STROKE);
            glassPaint.setStrokeWidth(width);
            glassPaint.setShader(new LinearGradient(rect.left,rect.top,rect.right,rect.bottom,
                colors,null,Shader.TileMode.CLAMP));
            float round=Math.max(0,Math.min(rounding(rect)-inset,Math.min(rim.width(),rim.height())*.5f));
            canvas.drawRoundRect(rim,round,round,glassPaint);
        }

        @Override public void getOutline(Outline outline) {
            Rect b=getBounds();
            if(b.isEmpty()) { outline.setEmpty(); return; }
            outline.setRoundRect(b,Math.min(radius,Math.min(b.width(),b.height())*.5f));
            outline.setAlpha(.65f*alpha/255f);
        }
        @Override public void setAlpha(int value) { alpha=value;invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter value) { colorFilter=value;invalidateSelf(); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
    private void layer(Canvas c,float w,float h,float start,float mid,float end,int dark,int light) {
        wave.reset();
        wave.moveTo(0,h*start);
        wave.cubicTo(w*.35f,h*mid,w*.65f,h*mid,w,h*end);
        wave.lineTo(w,h); wave.lineTo(0,h); wave.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0,h*.72f,w,h,new int[]{light,dark,light},null,Shader.TileMode.CLAMP));
        c.drawPath(wave,paint);
        wave.reset(); wave.moveTo(0,h*start);
        wave.cubicTo(w*.35f,h*mid,w*.65f,h*mid,w,h*end);
        paint.setShader(null); paint.setColor(0x99d9f4ff);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(Math.max(1,w/500));
        c.drawPath(wave,paint); paint.setStyle(Paint.Style.FILL);
    }
}
