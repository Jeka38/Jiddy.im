package eu.siacs.conversations.xmpp.markup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.TreeMap;

import eu.siacs.conversations.xml.Element;
import eu.siacs.conversations.xml.LocalizedContent;
import eu.siacs.conversations.xml.Namespace;

/**
 * XEP-0394 (Message Markup).
 *
 * <p>Markup travels in a {@code <markup xmlns='urn:xmpp:markup:0'/>} element next to the plain
 * {@code <body/>}. The body stays the only copy of the text; markup refers to it by offsets counted
 * in <em>Unicode code points</em> (not UTF-16 units), so emoji and other non-BMP characters keep
 * their ranges.
 *
 * <p>The whole model is one flat list of {@link Mark}s. A list contributes one mark per item rather
 * than a nested structure, which keeps both the parser and the renderer small; the ordered flag is
 * carried by the mark type.
 */
public final class MessageMarkup {

    public enum Type {
        EMPHASIS,
        STRONG,
        CODE,
        DELETED,
        CODE_BLOCK,
        LIST_ITEM,
        LIST_ITEM_ORDERED,
        QUOTE;

        public boolean inline() {
            return this == EMPHASIS || this == STRONG || this == CODE || this == DELETED;
        }

        public boolean list() {
            return this == LIST_ITEM || this == LIST_ITEM_ORDERED;
        }
    }

    /** One markup element reduced to its type, a code point range and an optional argument. */
    public static final class Mark {
        public final Type type;
        public final int start;
        public final int end;
        /** Code block language, list item ordinal, or {@code null}. */
        @Nullable
        public final String argument;

        public Mark(final Type type, final int start, final int end, @Nullable final String argument) {
            this.type = type;
            this.start = start;
            this.end = end;
            this.argument = argument;
        }

    }

    /** Maps exact Unicode boundaries in either direction. A split surrogate pair is invalid. */
    public static final class Offsets {
        private final int[] chars;
        private final int count;

        public Offsets(CharSequence text) {
            chars = new int[text.length() + 1];
            int points = 0;
            for (int i = 0; i < text.length();) {
                i += Character.charCount(Character.codePointAt(text, i));
                chars[++points] = i;
            }
            count = points;
        }

        public int toChars(int point) {
            return point < 0 || point > count ? -1 : chars[point];
        }

        public int toPoints(int index) {
            return java.util.Arrays.binarySearch(chars, 0, count + 1, index);
        }
    }

    private MessageMarkup() {
    }

    // ------------------------------------------------------------------ reading

    public static Element forBody(Element packet, @Nullable LocalizedContent body) {
        if (body == null) return null;
        for (Element element : packet.getChildren()) {
            if (!"markup".equals(element.getName()) || !Namespace.MARKUP.equals(element.getNamespace())) continue;
            String language = element.getAttribute("xml:lang");
            if (language == null) language = packet.getAttribute("xml:lang");
            if (language == null) language = LocalizedContent.STREAM_LANGUAGE;
            if (language.equalsIgnoreCase(body.language)) return element;
        }
        return null;
    }

    private static boolean knownNamespace(Element element) {
        return element.getNamespace() == null || Namespace.MARKUP.equals(element.getNamespace());
    }

    /** Parses a {@code <markup/>}; returns an empty list for {@code null} or nothing recognised. */
    @NonNull
    public static List<Mark> parse(@Nullable final Element markup) {
        final List<Mark> marks = new ArrayList<>();
        if (markup == null || !knownNamespace(markup) || !"markup".equals(markup.getName())) {
            return marks;
        }
        for (final Element child : markup.getChildren()) {
            if (!knownNamespace(child)) continue;
            switch (child.getName()) {
                case "span":
                    parseSpan(child, marks);
                    break;
                case "bcode": {
                    final int[] range = range(child);
                    if (range != null) {
                        marks.add(new Mark(Type.CODE_BLOCK, range[0], range[1],
                                trimmed(child.getAttribute("language"))));
                    }
                    break;
                }
                case "list":
                    parseList(child, marks);
                    break;
                case "bquote": {
                    final int[] range = range(child);
                    if (range != null) {
                        marks.add(new Mark(Type.QUOTE, range[0], range[1], null));
                    }
                    break;
                }
                default:
                    // unknown elements are ignored on purpose, so future markup cannot break us
                    break;
            }
        }
        return marks;
    }

    private static void parseSpan(final Element span, final List<Mark> marks) {
        final int[] range = range(span);
        if (range == null) {
            return;
        }
        for (final Element child : span.getChildren()) {
            if (!knownNamespace(child)) continue;
            final Type type = spanType(child.getName());
            if (type != null) {
                marks.add(new Mark(type, range[0], range[1], null));
            }
        }
    }

    private static void parseList(final Element list, final List<Mark> marks) {
        final int[] range = range(list);
        if (range == null) {
            return;
        }
        final boolean ordered = "true".equals(list.getAttribute("ordered")) || "1".equals(list.getAttribute("ordered"));
        final Type type = ordered ? Type.LIST_ITEM_ORDERED : Type.LIST_ITEM;
        final List<Integer> starts = new ArrayList<>();
        for (final Element child : list.getChildren()) {
            if (!knownNamespace(child) || !"li".equals(child.getName())) {
                continue;
            }
            final int start = intAttribute(child, "start", -1);
            if (start >= range[1] || (starts.isEmpty() ? start != range[0] : start <= starts.get(starts.size() - 1))) return;
            starts.add(start);
        }
        for (int i = 0; i < starts.size(); i++) {
            final int start = starts.get(i);
            final int end = i + 1 < starts.size() ? starts.get(i + 1) : range[1];
            marks.add(new Mark(type, start, end, Integer.toString(i + 1)));
        }
    }

    @Nullable
    private static Type spanType(final String name) {
        switch (name) {
            case "emphasis":
                return Type.EMPHASIS;
            case "strong":
                return Type.STRONG;
            case "code":
                return Type.CODE;
            case "deleted":
                return Type.DELETED;
            default:
                return null;
        }
    }

    @Nullable
    private static int[] range(final Element element) {
        final int start = intAttribute(element, "start", -1);
        final int end = intAttribute(element, "end", -1);
        if (start < 0 || end <= start) {
            return null;
        }
        return new int[] {start, end};
    }

    private static int intAttribute(final Element element, final String name, final int fallback) {
        final String value = element.getAttribute(name);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (final NumberFormatException e) {
            return fallback;
        }
    }

    @Nullable
    private static String trimmed(@Nullable final String value) {
        if (value == null) {
            return null;
        }
        final String result = value.trim();
        return result.isEmpty() ? null : result;
    }

    // ------------------------------------------------------------------ writing

    /** Split overlapping editor selections into disjoint spans, including at block boundaries. */
    @NonNull
    public static Element build(@NonNull final List<Mark> marks) {
        final Element markup = new Element("markup", Namespace.MARKUP);
        final TreeMap<Integer, EnumMap<Type, Integer>> events = new TreeMap<>();
        final List<Mark> blocks = new ArrayList<>();
        for (Mark mark : marks) {
            if (mark.start < 0 || mark.end <= mark.start) continue;
            var start = events.computeIfAbsent(mark.start, k -> new EnumMap<>(Type.class));
            var end = events.computeIfAbsent(mark.end, k -> new EnumMap<>(Type.class));
            if (mark.type.inline()) {
                start.merge(mark.type, 1, Integer::sum);
                end.merge(mark.type, -1, Integer::sum);
            } else {
                blocks.add(mark);
            }
        }
        // Group adjacent items before mixing lists with quotes/code nested inside them.
        blocks.sort(Comparator.comparing((Mark m) -> m.type).thenComparingInt(m -> m.start));
        final List<Element> elements = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            Mark mark = blocks.get(i);
            int last = i;
            if (mark.type.list()) {
                while (last + 1 < blocks.size()) {
                    Mark next = blocks.get(last + 1);
                    if (next.type != mark.type || next.start != blocks.get(last).end || "1".equals(next.argument)) break;
                    last++;
                }
            }
            int end = blocks.get(last).end;
            Element block = new Element(mark.type.list() ? "list" : mark.type == Type.QUOTE ? "bquote" : "bcode");
            elements.add(block);
            block.setAttribute("start", mark.start);
            block.setAttribute("end", end);
            if (mark.type.list()) {
                block.setAttribute("ordered", Boolean.toString(mark.type == Type.LIST_ITEM_ORDERED));
                for (int j = i; j <= last; j++) block.addChild("li").setAttribute("start", blocks.get(j).start);
                i = last;
            } else if (mark.type == Type.CODE_BLOCK && mark.argument != null) {
                block.setAttribute("language", mark.argument);
            }
        }
        elements.sort(Comparator.comparingInt((Element el) -> intAttribute(el, "start", 0))
                .thenComparingInt(el -> -intAttribute(el, "end", 0)));
        final ArrayDeque<Integer> ends = new ArrayDeque<>();
        for (Element element : elements) {
            int start = intAttribute(element, "start", 0), end = intAttribute(element, "end", 0);
            while (!ends.isEmpty() && ends.peek() <= start) ends.pop();
            if (!ends.isEmpty() && end > ends.peek()) continue;
            ends.push(end);
            markup.addChild(element);
        }
        final EnumMap<Type, Integer> active = new EnumMap<>(Type.class);
        int previous = 0;
        for (var event : events.entrySet()) {
            if (!active.isEmpty()) {
                Element span = markup.addChild("span");
                span.setAttribute("start", previous);
                span.setAttribute("end", event.getKey());
                for (Type type : active.keySet()) span.addChild(elementName(type));
            }
            event.getValue().forEach((type, count) -> {
                if (active.merge(type, count, Integer::sum) == 0) active.remove(type);
            });
            previous = event.getKey();
        }
        return markup;
    }

    private static String elementName(final Type type) {
        switch (type) {
            case EMPHASIS:
                return "emphasis";
            case STRONG:
                return "strong";
            case CODE:
                return "code";
            case DELETED:
                return "deleted";
            default:
                throw new AssertionError("not an inline mark: " + type);
        }
    }

}
