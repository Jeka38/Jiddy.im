package de.monocles.mod;

import android.content.Context;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.FrameLayout;

import eu.siacs.conversations.R;

/**
 * Message row container with a Telegram-style "swipe to quote" gesture.
 *
 * <p>The first child is the reply indicator that sits underneath the row, the second child is the
 * row content. A horizontal gesture that starts at the start edge and moves towards the end edge
 * translates the content and, once released past the threshold, asks the listener to quote the
 * message. Vertical gestures are left to the surrounding {@code ListView}.</p>
 *
 * <p>The container only intercepts a gesture after the touch slop has been exceeded, so taps on
 * links (including the "show more" span of {@link ReadMoreTextView}), media previews and long
 * presses keep working exactly as without it.</p>
 */
public class SwipeToQuoteLayout extends FrameLayout {

    public interface OnSwipeToQuoteListener {
        void onSwipeToQuote();
    }

    private static final int REVEAL_DP = 88;
    private static final int THRESHOLD_DP = 64;
    private static final long SNAP_BACK_DURATION = 150;

    private final int touchSlop;
    private final int revealDistance;
    private final int quoteThreshold;

    private View content;
    private View arrow;
    private OnSwipeToQuoteListener listener;

    private float downX;
    private float downY;
    private boolean dragging;
    private boolean abandoned;
    private boolean thresholdReached;

    public SwipeToQuoteLayout(Context context) {
        this(context, null);
    }

    public SwipeToQuoteLayout(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SwipeToQuoteLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        final float density = getResources().getDisplayMetrics().density;
        this.revealDistance = Math.round(REVEAL_DP * density);
        this.quoteThreshold = Math.round(THRESHOLD_DP * density);
    }

    public void setOnSwipeToQuoteListener(final OnSwipeToQuoteListener listener) {
        this.listener = listener;
        // Rows are recycled: never keep a half finished gesture or translation from a previous bind.
        reset();
    }

    private void reset() {
        if (content != null) {
            content.animate().cancel();
            content.setTranslationX(0f);
        }
        if (arrow != null) {
            arrow.animate().cancel();
            arrow.setAlpha(0f);
            arrow.setVisibility(GONE);
        }
        dragging = false;
        abandoned = false;
        thresholdReached = false;
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        for (int i = 0; i < getChildCount(); i++) {
            final View child = getChildAt(i);
            if (child.getId() != R.id.bottom_wrapper) {
                content = child;
                break;
            }
        }
        arrow = findViewById(R.id.swipe_arrow);
    }

    private boolean isRtl() {
        return getLayoutDirection() == LAYOUT_DIRECTION_RTL;
    }

    /** Distance travelled towards the end edge (positive) or towards the start edge (negative). */
    private float deltaX(final MotionEvent event) {
        return isRtl() ? downX - event.getX() : event.getX() - downX;
    }

    private void beginGesture(final MotionEvent event) {
        if (content != null) {
            content.animate().cancel();
            content.setTranslationX(0f);
        }
        if (arrow != null) {
            arrow.animate().cancel();
            arrow.setAlpha(0f);
            arrow.setVisibility(GONE);
        }
        downX = event.getX();
        downY = event.getY();
        dragging = false;
        abandoned = false;
        thresholdReached = false;
    }

    private void evaluateGesture(final MotionEvent event) {
        final float dx = deltaX(event);
        final float dy = event.getY() - downY;
        final float absDx = Math.abs(dx);
        final float absDy = Math.abs(dy);
        if (dx > touchSlop && dx > absDy * 1.5f) {
            dragging = true;
            final ViewParent parent = getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
            cancelLongPress();
            setPressed(false);
            if (arrow != null) {
                arrow.setVisibility(VISIBLE);
                arrow.setAlpha(0f);
            }
        } else if (absDy > touchSlop && absDy > absDx) {
            // The list is being scrolled; never start a quote swipe during this gesture.
            abandoned = true;
        }
    }

    private void updateDrag(final MotionEvent event) {
        final float offset = Math.min(Math.max(0f, deltaX(event)), revealDistance);
        if (content != null) {
            content.setTranslationX(isRtl() ? -offset : offset);
        }
        if (arrow != null) {
            final float progress = Math.min(1f, offset / Math.max(1f, quoteThreshold));
            arrow.setAlpha(progress);
            final float scale = 0.8f + 0.3f * progress;
            arrow.setScaleX(scale);
            arrow.setScaleY(scale);
        }
        final boolean reached = offset >= quoteThreshold;
        if (reached && !thresholdReached) {
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
        thresholdReached = reached;
    }

    private void finishDrag() {
        dragging = false;
        final boolean quote = thresholdReached;
        thresholdReached = false;
        snapBack();
        if (quote && listener != null) {
            listener.onSwipeToQuote();
        }
    }

    private void snapBack() {
        if (content != null) {
            content.animate().cancel();
            content.animate().translationX(0f).setDuration(SNAP_BACK_DURATION).start();
        }
        if (arrow != null) {
            arrow.animate().cancel();
            arrow.animate()
                    .alpha(0f)
                    .setDuration(SNAP_BACK_DURATION)
                    .withEndAction(() -> {
                        if (!dragging) {
                            arrow.setVisibility(GONE);
                        }
                    })
                    .start();
        }
    }

    private void cancelDrag() {
        dragging = false;
        thresholdReached = false;
        snapBack();
    }

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                beginGesture(event);
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && !abandoned) {
                    evaluateGesture(event);
                }
                if (dragging) {
                    updateDrag(event);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    cancelDrag();
                }
                return false;
            default:
                return false;
        }
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                beginGesture(event);
                return super.onTouchEvent(event);
            case MotionEvent.ACTION_MOVE:
                if (!dragging && !abandoned) {
                    evaluateGesture(event);
                }
                if (dragging) {
                    updateDrag(event);
                    return true;
                }
                return super.onTouchEvent(event);
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    finishDrag();
                    return true;
                }
                return super.onTouchEvent(event);
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    cancelDrag();
                    return true;
                }
                return super.onTouchEvent(event);
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (content != null) {
            content.animate().cancel();
            content.setTranslationX(0f);
        }
        if (arrow != null) {
            arrow.animate().cancel();
            arrow.setAlpha(0f);
            arrow.setVisibility(GONE);
        }
        dragging = false;
        abandoned = false;
        thresholdReached = false;
        super.onDetachedFromWindow();
    }
}
