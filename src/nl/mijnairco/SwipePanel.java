package nl.mijnairco;

import android.content.Context;
import android.view.MotionEvent;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;

final class SwipePanel extends FrameLayout {
    private final int slop;
    private final Runnable swipe;
    private float downX, downY;
    private boolean overSlider;

    SwipePanel(Context context, Runnable swipe) {
        super(context);
        this.swipe = swipe;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        setClickable(true);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
            View slider = findViewWithTag("fan-slider");
            Rect bounds = new Rect();
            overSlider = slider != null && slider.getGlobalVisibleRect(bounds)
                && bounds.contains((int) event.getRawX(), (int) event.getRawY());
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && horizontal(event)) return true;
        return super.onInterceptTouchEvent(event);
    }

    @Override public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
        if (disallowIntercept) overSlider = true;
        super.requestDisallowInterceptTouchEvent(disallowIntercept);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP && horizontal(event)
                && Math.abs(event.getX() - downX) > slop * 4) {
            swipe.run();
            return true;
        }
        return super.onTouchEvent(event);
    }

    private boolean horizontal(MotionEvent event) {
        float dx = Math.abs(event.getX() - downX);
        return !overSlider && dx > slop * 2 && dx > Math.abs(event.getY() - downY) * 1.5f;
    }
}
