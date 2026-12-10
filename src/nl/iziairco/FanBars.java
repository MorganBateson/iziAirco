package nl.iziairco;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** A single ascending row; Auto is a separate control, never a numbered speed. */
final class FanBars extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int levels,active;
    FanBars(Context context,int levels,int active) {
        super(context);
        this.levels=levels;
        this.active=Math.max(0,Math.min(levels,active));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    @Override protected void onDraw(Canvas canvas) {
        float w=getWidth(), h=getHeight();
        if(w<=0 || h<=0 || levels<=0) return;
        float slot=Math.min(w/(levels+1f),h*.35f);
        float width=slot*.62f;
        float left=(w-levels*slot)/2f+(slot-width)/2f;
        float bottom=h*.83f;
        for(int i=0;i<levels;i++) {
            float height=h*(.24f+.53f*i/Math.max(1,levels-1));
            paint.setColor(i<active?0xff245b9f:0xffbfd9f3);
            float x=left+i*slot;
            canvas.drawRoundRect(x,bottom-height,x+width,bottom,width*.35f,width*.35f,paint);
        }
    }
}
