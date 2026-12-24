package eu.siacs.conversations.entities;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import eu.siacs.conversations.xmpp.markup.MessageMarkup;
import eu.siacs.conversations.xmpp.markup.MessageMarkup.Type;
import eu.siacs.conversations.xmpp.markup.MessageMarkup.Mark;
import eu.siacs.conversations.ui.text.QuoteSpan;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * Spans that render an XEP-0394 {@link MessageMarkup.Mark} on a message bubble.
 */
public final class MarkupSpan {

    /** Only explicitly authored spans are serialized. Keyboard suggestions and pasted styles stay local. */
    public static final class Editor extends MetricAffectingSpan {
        public final Type type;
        public final String argument;

        public Editor(Type type, String argument) {
            this.type = type;
            this.argument = argument;
        }

        @Override public void updateMeasureState(TextPaint p) {
            switch (type) {
                case STRONG -> p.setFakeBoldText(true);
                case EMPHASIS -> p.setTextSkewX(-0.25f);
                case CODE, CODE_BLOCK -> p.setTypeface(Typeface.MONOSPACE);
                case DELETED -> p.setStrikeThruText(true);
            }
        }

        @Override public void updateDrawState(TextPaint p) {
            updateMeasureState(p);
            if (!type.inline()) p.bgColor = type == Type.QUOTE ? 0x304488cc : type.list() ? 0x3033aa66 : 0x30888888;
        }
    }

    public static List<Mark> collect(Spanned text) {
        List<Mark> marks = new ArrayList<>();
        Editor[] spans = text.getSpans(0, text.length(), Editor.class);
        if (spans.length == 0) return marks;
        var offsets = new MessageMarkup.Offsets(text);
        for (Editor span : spans) {
            int start = text.getSpanStart(span), end = text.getSpanEnd(span);
            if (start >= end || offsets.toPoints(start) < 0 || offsets.toPoints(end) < 0) continue;
            if (span.type.list() && span.argument == null) {
                int ordinal = 1;
                for (int i = start; i < end; i++) {
                    if (text.charAt(i) == '\n' || i + 1 == end) {
                        marks.add(new Mark(span.type, offsets.toPoints(start), offsets.toPoints(i + 1), Integer.toString(ordinal++)));
                        start = i + 1;
                    }
                }
            } else {
                marks.add(new Mark(span.type, offsets.toPoints(start), offsets.toPoints(end), span.argument));
            }
        }
        return marks;
    }

    /** Mark the generated reply prefix, including nested fallback lines, never arbitrary user input. */
    public static void quote(SpannableStringBuilder text) {
        if (text.length() == 0) return;
        text.setSpan(new Editor(Type.QUOTE, null), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int nested = -1;
        for (int i = 0; i < text.length(); i++) {
            if (i != 0 && text.charAt(i - 1) != '\n') continue;
            boolean inner = i + 1 < text.length() && text.charAt(i) == '>' && text.charAt(i + 1) == '>';
            if (inner && nested < 0) nested = i;
            if (!inner && nested >= 0) {
                text.setSpan(new Editor(Type.QUOTE, null), nested, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                nested = -1;
            }
        }
        if (nested >= 0) text.setSpan(new Editor(Type.QUOTE, null), nested, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    /** Apply code point ranges before any fallback text is removed. */
    public static void apply(SpannableStringBuilder text, List<Mark> marks, boolean editing) {
        if (marks.isEmpty()) return;
        var offsets = new MessageMarkup.Offsets(text);
        TreeMap<Integer, Integer> quotes = new TreeMap<>();
        List<Integer> breaks = new ArrayList<>();
        for (Mark mark : marks) {
            int start = offsets.toChars(mark.start), end = offsets.toChars(mark.end);
            if (start < 0 || end <= start) continue;
            if (editing) {
                text.setSpan(new Editor(mark.type, mark.argument), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                continue;
            }
            if (!mark.type.inline()) {
                breaks.add(start);
                breaks.add(end);
            }
            if (mark.type == Type.QUOTE) {
                quotes.merge(start, 1, Integer::sum);
                quotes.merge(end, -1, Integer::sum);
            } else {
                text.setSpan(forMark(mark), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        int depth = 0, previous = 0;
        for (var event : quotes.entrySet()) {
            if (depth > 0) {
                text.setSpan(new QuoteSpan(0xff888888, android.content.res.Resources.getSystem().getDisplayMetrics(), depth),
                        previous, event.getKey(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            depth += event.getValue();
            previous = event.getKey();
        }
        breaks.sort(java.util.Collections.reverseOrder());
        for (int i : breaks) {
            if (i > 0 && i < text.length() && text.charAt(i - 1) != '\n' && text.charAt(i) != '\n') text.insert(i, "\n");
        }
    }

    private MarkupSpan() {
    }

    /** Turns a markup mark into the span that renders it, or {@code null} for an unknown type. */
    @Nullable
    public static Object forMark(@NonNull final MessageMarkup.Mark mark) {
        switch (mark.type) {
            case EMPHASIS:
                return new StyleSpan(Typeface.ITALIC);
            case STRONG:
                return new StyleSpan(Typeface.BOLD);
            case CODE:
                return new TypefaceSpan("monospace");
            case DELETED:
                return new StrikethroughSpan();
            case CODE_BLOCK:
                return new CodeBlockSpan(mark.argument);
            case LIST_ITEM:
            case LIST_ITEM_ORDERED:
                return new ListItemSpan(mark.type == Type.LIST_ITEM_ORDERED ? mark.argument : null);
            default:
                return null;
        }
    }

    /** One list item: a hanging indent and a bullet or its ordinal. */
    public static class ListItemSpan implements LeadingMarginSpan {

        private final String marker;

        public ListItemSpan(@Nullable final String marker) {
            this.marker = marker == null || marker.isEmpty() ? "•" : marker + ".";
        }

        @Override
        public int getLeadingMargin(final boolean first) {
            return Math.round(24 * density());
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
            if (!first || !(text instanceof Spanned) || ((Spanned) text).getSpanStart(this) != start) {
                return;
            }
            final Paint.Style style = p.getStyle();
            p.setStyle(Paint.Style.FILL);
            c.drawText(marker, dir > 0 ? x : x - p.measureText(marker), baseline, p);
            p.setStyle(style);
        }
    }

    private static float density() {
        return android.content.res.Resources.getSystem().getDisplayMetrics().density;
    }
}
