package nl.iziairco;

import android.content.Context;
import android.graphics.Canvas;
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
        float w=getWidth(), h=getHeight();
        if(w<=0 || h<=0) return;
        paint.setShader(new LinearGradient(0,0,w,h,new int[]{0xff124589,0xff427fc5,0xffc7e7fa},null,Shader.TileMode.CLAMP));
        canvas.drawRect(0,0,w,h,paint);
        layer(canvas,w,h,.77f,.95f,.67f,0xff2876bc,0xffa0d8f6);
        layer(canvas,w,h,.90f,.71f,.91f,0xff154e99,0xff64b7e7);
        layer(canvas,w,h,.96f,.83f,.96f,0xff143d79,0xff4a9ddb);
        paint.setShader(null);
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
