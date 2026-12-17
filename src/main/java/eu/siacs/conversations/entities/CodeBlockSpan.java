package eu.siacs.conversations.entities;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineBackgroundSpan;
import android.text.style.LineHeightSpan;
import android.text.style.TypefaceSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.lang.ref.WeakReference;

import eu.siacs.conversations.R;
import me.drakeet.support.toast.ToastCompat;

/**
 * A fenced code block, rendered as a rounded card instead of a bare tinted rectangle.
 *
 * <p>The card is drawn by the span itself (the message body is one {@link android.widget.TextView},
 * so there is no view to inflate):
 *
 * <pre>
 * +------------------------------+
 * | code c++                     |   header band: small muted label
 * |------------------------------|   hairline divider
 * | #include &lt;iostream&gt;          |   monospaced body on a darker panel
 * | int main() { ... }           |
 * |------------------------------|   hairline divider
 * |        Copy code             |   footer band: full-width button
 * +------------------------------+
 * </pre>
 *
 * <p>Geometry is derived from the paint's text size, so the card scales with the message font. The
 * header row is reserved through {@link LineHeightSpan} on the first line and the footer through it
 * on the last one; {@link LeadingMarginSpan} indents the code from the card's left edge. Only the
 * footer button copies the code ({@link #attach} records the code and the {@code Context}; the
 * adapter installs {@link CopyButtonTouchListener}, because the span is created while the body is
 * rendered, long before there is a {@code Context}). A tap anywhere else on the card does nothing,
 * and the context menu offers the same action as "Copy code".
 *
 * <p>When the stanza carries no language, {@link #attach} guesses one from the code itself (see
 * {@link CodeLanguage}) purely for the header label; a wrong guess has no other effect.
 */
public class CodeBlockSpan extends TypefaceSpan
        implements LineBackgroundSpan, LineHeightSpan.WithDensity, LeadingMarginSpan {

    /** Scrim over the bubble: the code body is darker than the header, as in the reference card. */
    private static final int BODY_ALPHA = 0x33;
    private static final int HEADER_ALPHA = 0x1A;
    private static final int DIVIDER_ALPHA = 0x33;
    private static final int LABEL_ALPHA = 180;

    private static final float LABEL_RATIO = 0.78f;

    @Nullable
    private final String language;
    private final Path path = new Path();
    private final RectF rect = new RectF();
    /**
     * Hit rectangle of the footer "Copy code" button, in the layout's coordinates, filled while
     * drawing it. Empty when the footer was not drawn.
     */
    private final RectF copyRect = new RectF();
    private volatile boolean copyButtonShown;
    /**
     * Widest {@code [left, right]} seen for this block while drawing. {@code drawBackground} runs once
     * per line and the last line is usually the short {@code "}"}, so using its bounds for the footer
     * made the button narrower than the card. The card's own width is the widest line.
     */
    private float cardLeft = Float.MAX_VALUE;
    private float cardRight = -Float.MAX_VALUE;
    /** True while the footer button is pressed, so it can be drawn dimmed. */
    private volatile boolean copyButtonPressed;

    @Nullable
    private WeakReference<Context> context;
    @Nullable
    private String code;
    /** Language guessed from the code when the stanza carried none (see {@link CodeLanguage}). */
    @Nullable
    private String detectedLanguage;

    public CodeBlockSpan(@Nullable final String language) {
        super("monospace");
        final String trimmed = language == null ? null : language.trim();
        this.language = trimmed == null || trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * Installs the tap-to-copy handler on every code block of a rendered body. Called by the adapter
     * once the body is final (before it reaches the {@link android.widget.TextView}), because the
     * spans are created by the entity layer, which has no {@code Context}.
     */
    public static void attach(@Nullable final Spannable body, @Nullable final Context context) {
        if (body == null || context == null) {
            return;
        }
        final Context appContext = context.getApplicationContext();
        for (final CodeBlockSpan span : body.getSpans(0, body.length(), CodeBlockSpan.class)) {
            final int start = body.getSpanStart(span);
            final int end = body.getSpanEnd(span);
            if (end <= start) {
                continue;
            }
            span.context = new WeakReference<>(appContext);
            // Remember the clean code first: the right air is added below.
            span.code = body.subSequence(start, end)
                    .toString()
                    .replaceAll("(?m)[\\s\\u00A0]+$", "");
            // A message sent without a language still gets a useful header label.
            if (span.language == null && span.detectedLanguage == null) {
                span.detectedLanguage = CodeLanguage.detect(span.code);
            }
        }
    }

    // ── metrics (all derived from the text size, so the card follows the font scale) ──

    private static float defaultTextSize() {
        return dp(16);
    }

    private static float labelSize(final float textSize) {
        return textSize * LABEL_RATIO;
    }

    private static float headerHeight(final float textSize) {
        return labelSize(textSize) * 1.75f + dp(4);
    }

    /** Height of the full-width "Copy code" button at the bottom of the card. */
    private static float footerHeight(final float textSize) {
        return labelSize(textSize) * 1.9f + dp(6);
    }

    private static float sidePadding(final float textSize) {
        return textSize * 0.6f;
    }

    private static float radius(final float textSize) {
        return textSize * 0.5f;
    }

    private static float dp(final float value) {
        return value * android.content.res.Resources.getSystem().getDisplayMetrics().density;
    }

    @Override
    public int getLeadingMargin(final boolean first) {
        // The paint is not available here, so use the density; this is the one metric that does not
        // follow the font scale (a 10 dp gutter looks right at every text size anyway).
        return Math.round(dp(10));
    }

    @Override
    public void drawLeadingMargin(
            final Canvas c,
            final Paint p,
            final int x,
            final int dir,
            final int top,
            final int baseline,
            final int bottom,
            final CharSequence text,
            final int start,
            final int end,
            final boolean first,
            final Layout layout) {
        // The margin only makes room for the card's left padding; nothing is drawn in it.
    }

    /** The card's title: {@code code} or {@code code <language>}. */
    @NonNull
    private String title() {
        final String language = this.language != null ? this.language : this.detectedLanguage;
        return language == null ? "code" : "code " + language;
    }

    // ── line height: the header row and the bottom padding live inside the block ──

    @Override
    public void chooseHeight(
            final CharSequence text,
            final int start,
            final int end,
            final int spanstartv,
            final int lineHeight,
            final Paint.FontMetricsInt fm) {
        chooseHeight(text, start, end, spanstartv, lineHeight, fm, null);
    }

    @Override
    public void chooseHeight(
            final CharSequence text,
            final int start,
            final int end,
            final int spanstartv,
            final int lineHeight,
            final Paint.FontMetricsInt fm,
            @Nullable final TextPaint paint) {
        if (fm == null || !(text instanceof Spanned)) {
            return;
        }
        final float textSize = paint == null ? defaultTextSize() : paint.getTextSize();
        final Spanned spanned = (Spanned) text;
        final int spanStart = spanned.getSpanStart(this);
        final int spanEnd = spanned.getSpanEnd(this);
        if (spanStart < 0 || spanEnd <= spanStart) {
            return;
        }
        if (isFirstLine(start, end, spanStart)) {
            // Reserve the header band above the first code line.
            fm.ascent -= Math.round(headerHeight(textSize));
            fm.top = Math.min(fm.top, fm.ascent);
        }
        if (isLastLine(start, end, spanStart, spanEnd)) {
            // Reserve the footer band below the last code line: the card ends with the full-width
            // "Copy code" button, so the text must not run under it.
            fm.descent += Math.round(footerHeight(textSize));
            fm.bottom = Math.max(fm.bottom, fm.descent);
        }
    }

    // ── drawing ──

    @Override
    public void drawBackground(
            final Canvas canvas,
            final Paint paint,
            final int left,
            final int right,
            final int top,
            final int baseline,
            final int bottom,
            final CharSequence text,
            final int start,
            final int end,
            final int lineNumber) {
        if (paint == null || !(text instanceof Spanned)) {
            return;
        }
        final Spanned spanned = (Spanned) text;
        final int spanStart = spanned.getSpanStart(this);
        final int spanEnd = spanned.getSpanEnd(this);
        if (spanStart < 0 || spanEnd <= spanStart) {
            return;
        }
        final boolean first = isFirstLine(start, end, spanStart);
        final boolean last = isLastLine(start, end, spanStart, spanEnd);
        // The card spans the widest of its lines; the footer is drawn on the last line, which is often
        // the short "}", so the width has to be accumulated across the whole block. Reset on the first
        // line, otherwise a redraw at another width (a rotation) would keep the previous bounds.
        if (first) {
            cardLeft = Float.MAX_VALUE;
            cardRight = -Float.MAX_VALUE;
        }
        cardLeft = Math.min(cardLeft, left);
        cardRight = Math.max(cardRight, right);
        // Preserve everything borrowed from the layout's paint: the layout keeps using it after the
        // background pass (the label is drawn at a different size and typeface).
        final int textColor = paint.getColor();
        final int oldAlpha = paint.getAlpha();
        final float oldSize = paint.getTextSize();
        final Typeface oldTypeface = paint.getTypeface();
        final Paint.Style oldStyle = paint.getStyle();
        final float oldStrokeWidth = paint.getStrokeWidth();
        final Paint.Join oldJoin = paint.getStrokeJoin();

        final float textSize = paint.getTextSize();
        final float radius = radius(textSize);
        // Overlap consecutive lines by a pixel so no hairline seam appears between them.
        final float panelTop = first ? top : top - 1f;
        final float panelBottom = last ? bottom : bottom + 1f;
        drawPanel(canvas, paint, left, panelTop, right, panelBottom, first, last, BODY_ALPHA, radius);
        if (first) {
            drawHeader(canvas, paint, left, right, top, radius, textColor);
        }
        if (last) {
            drawFooter(canvas, paint, bottom, radius, textColor);
        }

        paint.setColor(textColor);
        paint.setAlpha(oldAlpha);
        paint.setTextSize(oldSize);
        paint.setTypeface(oldTypeface);
        paint.setStyle(oldStyle);
        paint.setStrokeWidth(oldStrokeWidth);
        paint.setStrokeJoin(oldJoin);
    }

    private void drawPanel(
            final Canvas canvas,
            final Paint paint,
            final float left,
            final float top,
            final float right,
            final float bottom,
            final boolean roundTop,
            final boolean roundBottom,
            final int alpha,
            final float radius) {
        paint.setColor(Color.BLACK);
        paint.setAlpha(alpha);
        paint.setStyle(Paint.Style.FILL);
        if (!roundTop && !roundBottom) {
            canvas.drawRect(left, top, right, bottom, paint);
            return;
        }
        final float r = Math.min(radius, Math.min((right - left) / 2f, (bottom - top) / 2f));
        final float[] radii = new float[]{
                roundTop ? r : 0f, roundTop ? r : 0f,
                roundTop ? r : 0f, roundTop ? r : 0f,
                roundBottom ? r : 0f, roundBottom ? r : 0f,
                roundBottom ? r : 0f, roundBottom ? r : 0f};
        rect.set(left, top, right, bottom);
        path.reset();
        path.addRoundRect(rect, radii, Path.Direction.CW);
        canvas.drawPath(path, paint);
    }

    /** The header band: a lighter scrim, a hairline divider and the muted title. */
    private void drawHeader(
            final Canvas canvas,
            final Paint paint,
            final float left,
            final float right,
            final float top,
            final float radius,
            final int textColor) {
        final float textSize = paint.getTextSize();
        final float headerHeight = headerHeight(textSize);
        final float labelSize = labelSize(textSize);
        final float padding = sidePadding(textSize);
        final float headerBottom = top + headerHeight;
        drawPanel(canvas, paint, left, top, right, headerBottom, true, false, HEADER_ALPHA, radius);
        // A hairline at the bottom of the band separates the title row from the code.
        final float divider = Math.max(1f, dp(1) * 0.5f);
        drawPanel(
                canvas,
                paint,
                left,
                headerBottom - divider,
                right,
                headerBottom,
                false,
                false,
                DIVIDER_ALPHA,
                radius);

        paint.setTextSize(labelSize);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(textColor);
        paint.setAlpha(LABEL_ALPHA);
        final float available = (right - padding) - (left + padding);
        final CharSequence label = TextUtils.ellipsize(
                title(), new TextPaint(paint), Math.max(0f, available), TextUtils.TruncateAt.END);
        final float baseline = top + headerHeight / 2f + labelSize * 0.36f;
        canvas.drawText(label.toString(), left + padding, baseline, paint);
        paint.setColor(textColor);
    }

    /**
     * The footer band: the full-width "Copy code" button. Its hit rectangle is recorded so the whole
     * band acts as one button; {@link #copyRect} carries it to the touch listener. The band is drawn
     * inset a little on both sides so it reads as a button inside the card rather than a bare strip,
     * and it dims while pressed for feedback.
     */
    private void drawFooter(
            final Canvas canvas,
            final Paint paint,
            final float bottom,
            final float radius,
            final int textColor) {
        final float textSize = paint.getTextSize();
        final float footerHeight = footerHeight(textSize);
        final float labelSize = labelSize(textSize);
        final float inset = sidePadding(textSize) * 0.5f;
        // Use the widest line of the block, not this (last, usually short) line.
        final float left = cardLeft + inset;
        final float right = cardRight - inset;
        if (right <= left) {
            return;
        }
        final float footerTop = bottom - footerHeight;
        final int alpha = copyButtonPressed ? HEADER_ALPHA * 3 : HEADER_ALPHA;
        drawPanel(canvas, paint, left, footerTop, right, bottom, false, true, alpha, radius);
        // The hairline that separates the code from the button.
        final float divider = Math.max(1f, dp(1) * 0.5f);
        drawPanel(canvas, paint, left, footerTop, right, footerTop + divider, false, false, DIVIDER_ALPHA, radius);

        paint.setTextSize(labelSize);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(textColor);
        paint.setAlpha(copyButtonPressed ? 255 : LABEL_ALPHA);
        final CharSequence label = TextUtils.ellipsize(
                footerLabel(), new TextPaint(paint), Math.max(0f, right - left), TextUtils.TruncateAt.END);
        final float textWidth = paint.measureText(label.toString());
        final float baseline = footerTop + footerHeight / 2f + labelSize * 0.36f;
        canvas.drawText(label.toString(), (left + right) / 2f - textWidth / 2f, baseline, paint);

        copyRect.set(left, footerTop, right, bottom);
        copyButtonShown = true;
        paint.setColor(textColor);
    }

    @NonNull
    private String footerLabel() {
        final Context context = this.context == null ? null : this.context.get();
        return context == null ? "Copy code" : context.getString(R.string.copy_code);
    }


    // ── line/span ranges ──

    /** True for the line that contains the first character of the block. */
    private static boolean isFirstLine(final int start, final int end, final int spanStart) {
        if (start == end) {
            // an empty line: it is ours only if the block starts there
            return start == spanStart;
        }
        return spanStart >= start && spanStart < end;
    }

    /** True for the line that contains the last character of the block. */
    private static boolean isLastLine(
            final int start, final int end, final int spanStart, final int spanEnd) {
        return spanEnd > start && spanEnd <= Math.max(end, start + 1);
    }

    // ── tap to copy ──

    /**
     * Whether {@code (x, y)} lands on the footer "Copy code" button of this block. The coordinates
     * are the layout's own, the same the button is drawn in, so the caller can pass a raw touch
     * position.
     */
    public boolean hitsCopyButton(final float x, final float y) {
        return copyButtonShown && copyRect.contains(x, y);
    }

    /** Copies this block's code; used by the copy button and by the message context menu. */
    public void copy() {
        final Context context = this.context == null ? null : this.context.get();
        if (context == null || code == null || code.isEmpty()) {
            return;
        }
        final ClipboardManager clipboard =
                (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) {
            return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("code", code));
        ToastCompat.makeText(context, R.string.code_copied_to_clipboard, ToastCompat.LENGTH_SHORT)
                .show();
    }

    /**
     * Copies the block whose copy button was tapped. A real {@code View} rather than a
     * {@code ClickableSpan}: the span version covered the whole card (so any tap copied the code),
     * which is exactly what the button-only rule replaces. The rectangle is tracked by the span as it
     * draws, and the listener is installed by the adapter on the code {@code TextView}.
     *
     * <p>The gesture is taken over on {@code ACTION_DOWN}, not on the release: consuming only the
     * {@code ACTION_UP} meant the {@code TextView} never got it either, so it stayed in its pressed
     * state and the long-press check armed by the {@code ACTION_DOWN} fired afterwards — the code was
     * copied <em>and</em> the context menu opened. Owning the whole gesture from the start means the
     * view never becomes pressed, so neither the click nor the long press can follow.
     */
    public static final class CopyButtonTouchListener implements View.OnTouchListener {

        @NonNull
        private final Spanned body;

        /** The block whose copy button is being pressed, or {@code null} when the touch is elsewhere. */
        @Nullable
        private CodeBlockSpan pressed;
        private float downX;
        private float downY;
        private int touchSlop = -1;

        public CopyButtonTouchListener(@NonNull final Spanned body) {
            this.body = body;
        }

        private int touchSlop(final View v) {
            if (touchSlop < 0) {
                touchSlop = ViewConfiguration.get(v.getContext()).getScaledTouchSlop();
            }
            return touchSlop;
        }

        private float xOf(final TextView view, final MotionEvent event) {
            // drawBackground receives layout coordinates, while the touch is in view coordinates; the
            // layout is drawn translated by the view's total padding, so undo that here.
            return event.getX() - view.getTotalPaddingLeft();
        }

        private float yOf(final TextView view, final MotionEvent event) {
            return event.getY() - view.getTotalPaddingTop() + view.getScrollY();
        }

        @Nullable
        private CodeBlockSpan buttonAt(final TextView view, final MotionEvent event) {
            final float x = xOf(view, event);
            final float y = yOf(view, event);
            for (final CodeBlockSpan span : body.getSpans(0, body.length(), CodeBlockSpan.class)) {
                if (span.hitsCopyButton(x, y)) {
                    return span;
                }
            }
            return null;
        }

        /** Sets the pressed state and repaints the card so the feedback is visible. */
        private void setPressed(final TextView view, @Nullable final CodeBlockSpan span) {
            if (pressed != null && pressed != span) {
                pressed.copyButtonPressed = false;
            }
            pressed = span;
            if (span != null) {
                span.copyButtonPressed = true;
            }
            view.invalidate();
        }

        @Override
        public boolean onTouch(final View v, final MotionEvent event) {
            // The listener is only ever installed on a TextView (see MessageAdapter), hence the cast.
            final TextView view = (TextView) v;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    setPressed(view, buttonAt(view, event));
                    return pressed != null;
                case MotionEvent.ACTION_MOVE:
                    if (pressed != null) {
                        // A drag past the slop is a scroll or the swipe-to-quote, not a tap on the
                        // button: release the gesture so the surrounding row can take it.
                        if (Math.abs(event.getX() - downX) > touchSlop(view)
                                || Math.abs(event.getY() - downY) > touchSlop(view)
                                || pressed != buttonAt(view, event)) {
                            setPressed(view, null);
                        }
                    }
                    return pressed != null;
                case MotionEvent.ACTION_UP: {
                    final CodeBlockSpan span = pressed;
                    setPressed(view, null);
                    if (span != null) {
                        span.copy();
                        // Consumed, so neither the click nor the long press on the row runs.
                        return true;
                    }
                    return false;
                }
                case MotionEvent.ACTION_CANCEL: {
                    final boolean claimed = pressed != null;
                    pressed = null;
                    return claimed;
                }
                default:
                    return pressed != null;
            }
        }
    }
}
