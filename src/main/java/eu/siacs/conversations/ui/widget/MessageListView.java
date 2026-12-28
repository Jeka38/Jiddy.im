package eu.siacs.conversations.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ListView;

/**
 * ListView whose scrollbar thumb length depends on the number of chat messages instead of the
 * height of the currently visible rows. With variable-height messages the stock scrollbar thumb
 * grows and shrinks while scrolling; here its length is fixed for a given message count and shrinks
 * monotonically as the chat grows. The position still tracks the real pixel scroll progress.
 */
public class MessageListView extends ListView {

    private static final int UNITS_PER_ITEM = 100;
    private static final float PSEUDO_ROW_HEIGHT_DP = 64f;

    public MessageListView(final Context context) {
        super(context);
    }

    public MessageListView(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public MessageListView(final Context context, final AttributeSet attrs, final int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    private boolean canContentScroll() {
        if (getChildCount() == 0) {
            return false;
        }
        return super.computeVerticalScrollRange() > super.computeVerticalScrollExtent();
    }

    private int baselineVisibleItems() {
        final int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (height <= 0) {
            return 1;
        }
        final float density = getResources().getDisplayMetrics().density;
        final float rowHeight = PSEUDO_ROW_HEIGHT_DP * density;
        return Math.max(1, Math.round(height / rowHeight));
    }

    @Override
    protected int computeVerticalScrollRange() {
        if (!canContentScroll()) {
            return 0;
        }
        final int count = getCount();
        if (count <= 0) {
            return 0;
        }
        final int baseline = baselineVisibleItems();
        // Thumb fraction is baseline / (count + baseline - 1): it decreases monotonically with
        // the number of messages, stays constant while scrolling and never fills the whole track
        // when the list can actually scroll.
        return Math.max(count + baseline - 1, baseline + 1) * UNITS_PER_ITEM;
    }

    @Override
    protected int computeVerticalScrollExtent() {
        if (!canContentScroll()) {
            return 0;
        }
        return baselineVisibleItems() * UNITS_PER_ITEM;
    }

    @Override
    protected int computeVerticalScrollOffset() {
        if (!canContentScroll()) {
            return 0;
        }
        final int range = computeVerticalScrollRange();
        final int extent = computeVerticalScrollExtent();
        final int max = range - extent;
        if (max <= 0) {
            return 0;
        }
        final int realRange = super.computeVerticalScrollRange();
        final int realExtent = super.computeVerticalScrollExtent();
        final int realMax = realRange - realExtent;
        if (realMax <= 0) {
            return 0;
        }
        final int realOffset = Math.max(0, Math.min(realMax, super.computeVerticalScrollOffset()));
        return (int) ((long) max * realOffset / realMax);
    }
}
