package eu.siacs.conversations.entities;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses triple-backtick fenced code blocks ({@code ```lang ... ```}) in a plain message body.
 *
 * <p>Code is often pasted from a terminal, editor or Markdown message already wrapped in fences.
 * Such a body carries no XEP-0394 {@code <markup/>}, so {@link Message} uses these blocks both to
 * strip the fence lines from the rendered text (labelling the card with the language on the opening
 * fence) and to turn authored fences into {@code <bcode/>} when sending.
 *
 * <p>Offsets are {@code char} indices into the exact string passed to {@link #parse(String)};
 * nothing here trims that string before scanning.
 */
public final class FencedCode {

    private static final String FENCE = "```";

    /** One complete fenced block, with separate ranges for the fences and the code itself. */
    public static final class Block {
        /** Opening fence characters to remove. */
        public final int openStart;
        public final int openEnd;
        /** Code content, in the original string. */
        public final int contentStart;
        public final int contentEnd;
        /** Closing fence characters to remove. */
        public final int closeStart;
        public final int closeEnd;
        @Nullable
        public final String language;

        private Block(final int openStart, final int openEnd, final int contentStart,
                      final int contentEnd, final int closeStart, final int closeEnd,
                      @Nullable final String language) {
            this.openStart = openStart;
            this.openEnd = openEnd;
            this.contentStart = contentStart;
            this.contentEnd = contentEnd;
            this.closeStart = closeStart;
            this.closeEnd = closeEnd;
            this.language = language;
        }
    }

    /** A code span expressed in the string produced by {@link #strip}. */
    public static final class CodeRange {
        public final int start;
        public final int end;
        @Nullable
        public final String language;

        private CodeRange(final int start, final int end, @Nullable final String language) {
            this.start = start;
            this.end = end;
            this.language = language;
        }
    }

    private FencedCode() {
    }

    /**
     * Every complete fenced block in {@code text}, in order. An unclosed fence is ignored so a
     * half-typed message is not swallowed; {@link CodeLanguage#codeRanges(String)} still handles
     * plain code lines in that case.
     */
    public static List<Block> parse(final String text) {
        final List<Block> blocks = new ArrayList<>();
        if (text == null || !text.contains(FENCE)) {
            return blocks;
        }
        final int length = text.length();
        int lineStart = 0;
        while (lineStart <= length) {
            final int lineEnd = text.indexOf('\n', lineStart);
            final boolean hasNewline = lineEnd >= 0;
            final int end = hasNewline ? lineEnd : length;
            final Line line = lineAt(text, lineStart, end);
            if (line.trimmed.startsWith(FENCE)) {
                final int openLineStart = lineStart + line.lead;
                final int afterFence = openLineStart + FENCE.length();
                final String rest = text.substring(afterFence, end - line.trail);
                final int trailingFence = rest.indexOf(FENCE);
                if (trailingFence >= 0 && isOnlyBackticks(rest.substring(trailingFence))) {
                    // Single-line fence: ```C++ if (...) { ... }```
                    final String head = rest.substring(0, trailingFence).trim();
                    if (!head.isEmpty()) {
                        final int headStart = afterFence + rest.indexOf(head);
                        final int space = firstSpace(head);
                        String language = null;
                        String code = head;
                        if (space > 0 && isLanguageToken(head.substring(0, space))) {
                            final String candidate = head.substring(space + 1).trim();
                            if (!candidate.isEmpty()) {
                                language = head.substring(0, space);
                                code = candidate;
                            }
                        }
                        final int contentStart = headStart + head.indexOf(code);
                        final int contentEnd = contentStart + code.length();
                        final int closeStart = afterFence + trailingFence;
                        blocks.add(new Block(openLineStart, contentStart,
                                contentStart, contentEnd, contentEnd,
                                closeStart + rest.length() - trailingFence, language));
                        lineStart = hasNewline ? end + 1 : length + 1;
                        continue;
                    }
                } else {
                    // Block fence: ``` or ```lang, optionally with code starting on the same line.
                    final String after = text.substring(afterFence, end - line.trail).trim();
                    final int afterStart = end - line.trail - after.length();
                    final int space = firstSpace(after);
                    String language = null;
                    String prefix = "";
                    if (after.isEmpty()) {
                        // Bare opening fence.
                    } else if (isLanguageToken(after)) {
                        language = after;
                    } else if (space > 0 && isLanguageToken(after.substring(0, space))) {
                        language = after.substring(0, space);
                        prefix = after.substring(space + 1).trim();
                    }
                    if (after.isEmpty() || language != null) {
                        final int contentStart = prefix.isEmpty()
                                ? (hasNewline ? end + 1 : end)
                                : (afterStart + after.indexOf(prefix));
                        final Close close = findClosingFence(text, hasNewline ? end + 1 : end, contentStart);
                        if (close != null && close.contentEnd > contentStart) {
                            blocks.add(new Block(openLineStart, contentStart,
                                    contentStart, close.contentEnd, close.contentEnd, close.end,
                                    language));
                            lineStart = close.nextLine;
                            continue;
                        }
                    }
                }
            }
            lineStart = hasNewline ? end + 1 : length + 1;
        }
        return blocks;
    }

    /** The fence-free text together with the code spans to install on it. */
    public static final class Stripped {
        public final String text;
        public final List<CodeRange> ranges;

        private Stripped(final String text, final List<CodeRange> ranges) {
            this.text = text;
            this.ranges = ranges;
        }
    }

    /** Rebuilds {@code body} without the fence lines and reports the code spans in the result. */
    public static Stripped strip(final CharSequence body, final List<Block> blocks) {
        final List<CodeRange> ranges = new ArrayList<>();
        final StringBuilder out = new StringBuilder(body.length());
        int cursor = 0;
        for (final Block block : blocks) {
            if (block.openStart < cursor || block.closeEnd < block.openEnd) {
                continue;
            }
            out.append(body, cursor, block.openStart);
            final int start = out.length();
            out.append(body, block.contentStart, block.contentEnd);
            if (out.length() > start) {
                ranges.add(new CodeRange(start, out.length(), block.language));
            }
            cursor = block.closeEnd;
        }
        out.append(body, cursor, body.length());
        return new Stripped(out.toString(), ranges);
    }

    @Nullable
    private static Close findClosingFence(final String text, final int from, final int contentStart) {
        int i = from;
        final int length = text.length();
        while (i <= length) {
            final int nl = text.indexOf('\n', i);
            final boolean hasNewline = nl >= 0;
            final int end = hasNewline ? nl : length;
            final Line line = lineAt(text, i, end);
            final int trailing = trailingBackticks(line.trimmed);
            if (trailing >= FENCE.length()) {
                final int lineStart = i + line.lead;
                final String head = line.trimmed.substring(0, line.trimmed.length() - trailing).trim();
                // A bare ``` line closes the block; ``` attached to the last code line closes it too.
                // Keep the newline after the closing fence so prose following the block is separated.
                final int closeEnd = end;
                final int nextLine = hasNewline ? nl + 1 : length + 1;
                if (head.isEmpty()) {
                    final int contentEnd = i > contentStart && text.charAt(i - 1) == '\n' ? i - 1 : i;
                    return new Close(contentEnd, closeEnd, nextLine);
                }
                final int contentEnd = lineStart + line.trimmed.indexOf(head) + head.length();
                if (contentEnd > contentStart) {
                    return new Close(contentEnd, closeEnd, nextLine);
                }
            }
            i = hasNewline ? nl + 1 : length + 1;
        }
        return null;
    }

    private static final class Close {
        final int contentEnd;
        final int end;
        final int nextLine;

        private Close(final int contentEnd, final int end, final int nextLine) {
            this.contentEnd = contentEnd;
            this.end = end;
            this.nextLine = nextLine;
        }
    }

    private static Line lineAt(final String text, final int start, final int end) {
        int lead = start;
        while (lead < end && Character.isWhitespace(text.charAt(lead))) {
            lead++;
        }
        int trail = end;
        while (trail > lead && Character.isWhitespace(text.charAt(trail - 1))) {
            trail--;
        }
        return new Line(lead - start, end - trail, text.substring(lead, trail));
    }

    private static final class Line {
        final int lead;
        final int trail;
        final String trimmed;

        private Line(final int lead, final int trail, final String trimmed) {
            this.lead = lead;
            this.trail = trail;
            this.trimmed = trimmed;
        }
    }

    private static int firstSpace(final String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == ' ' || text.charAt(i) == '\t') {
                return i;
            }
        }
        return -1;
    }

    private static boolean isOnlyBackticks(final String text) {
        return trailingBackticks(text) == text.length() && text.startsWith(FENCE);
    }

    /** Number of backticks at the end of {@code text}. */
    private static int trailingBackticks(final String text) {
        int i = text.length();
        while (i > 0 && text.charAt(i - 1) == '`') {
            i--;
        }
        return text.length() - i;
    }

    /** A short language identifier such as {@code C++}, {@code python} or {@code c#}. */
    private static boolean isLanguageToken(final String token) {
        if (token.length() > 24) {
            return false;
        }
        for (int i = 0; i < token.length(); i++) {
            final char c = token.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '+' || c == '#' || c == '-'
                    || c == '_' || c == '.')) {
                return false;
            }
        }
        return true;
    }
}
