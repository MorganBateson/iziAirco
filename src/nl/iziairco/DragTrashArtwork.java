package nl.iziairco;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** Same outline geometry and blue tint as the RC2 trash artwork, with a pivoting lid. */
final class DragTrashArtwork extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int color;
    private float openness;

    DragTrashArtwork(Context context, int color) {
        super(context);
        this.color = color;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void openFraction(float amount) {
        openness = amount;
        invalidate();
    }
    private void lines(Canvas c, float... points) {
        Path path = new Path();
        path.moveTo(points[0],points[1]);
        for (int i=2;i<points.length;i+=2) path.lineTo(points[i],points[i+1]);
        c.drawPath(path,p);
    }
    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        float scale = Math.min(getWidth(),getHeight()) / 30f;
        c.save();
        c.translate((getWidth()-24*scale)/2f,(getHeight()-24*scale)/2f+2*scale);
        c.scale(scale,scale);
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.7f);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeCap(Paint.Cap.ROUND);
        lines(c,6,6,7,21,17,21,18,6);
        lines(c,10,10,10,17);
        lines(c,14,10,14,17);
        c.save();
        c.rotate(-52*openness,4,6);
        lines(c,4,6,20,6);
        lines(c,9,6,9,3,15,3,15,6);
        c.restore();
        c.restore();
    }
}
