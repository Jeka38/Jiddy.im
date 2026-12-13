package de.monocles.mod;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewParent;
import android.widget.ScrollView;

import androidx.annotation.Nullable;

/**
 * A {@link ScrollView} that never grows past {@code maxHeight} and keeps vertical drags for itself.
 *
 * <p>Used for a code block: a long listing scrolls inside the card instead of stretching the message
 * row, which keeps a chat readable. The surrounding message list must not steal the drag, so a
 * vertical gesture is claimed as soon as it starts (and the list keeps horizontal drags).
 */
public class NestedCodeScrollView extends ScrollView {

    private int maxHeight = Integer.MAX_VALUE;
    private float downX;
    private float downY;
    private boolean claimed;

    public NestedCodeScrollView(Context context) {
        super(context);
    }

    public NestedCodeScrollView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public NestedCodeScrollView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setMaxHeight(final int maxHeight) {
        this.maxHeight = maxHeight;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (maxHeight != Integer.MAX_VALUE) {
            final int limited = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST);
            super.onMeasure(widthMeasureSpec, limited);
        } else {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }

    /** True only for a drag that is more vertical than horizontal (a horizontal one is a swipe). */
    private boolean isVerticalDrag(final MotionEvent event) {
        return Math.abs(event.getY() - downY) > Math.abs(event.getX() - downX);
    }

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                claimed = false;
                break;
            case MotionEvent.ACTION_MOVE:
                // Keep a vertical drag (scrolling the code) and leave a horizontal one to the
                // swipe-to-quote container around the row.
                if (!claimed && isVerticalDrag(event)) {
                    claimed = true;
                }
                if (claimed) {
                    final ViewParent parent = getParent();
                    if (parent != null) {
                        parent.requestDisallowInterceptTouchEvent(true);
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                claimed = false;
                break;
            default:
                break;
        }
        return super.onInterceptTouchEvent(event);
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && claimed) {
            final ViewParent parent = getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
        }
        return super.onTouchEvent(event);
    }
}
