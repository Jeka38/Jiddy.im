package eu.siacs.conversations.ui.util;

import androidx.annotation.Nullable;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parses {@code icondef.xml} from a Psi+ {@code .jisp}/{@code .zip} client icon pack:
 * {@code <icon><x xmlns="name">clients/gajim</x><object mime="image/png">gajim.png</object></icon>}.
 */
public final class ClientIconParser {

    private ClientIconParser() {
    }

    /** One mapping entry from icondef.xml: a PNG file and the client names it matches. */
    public static final class Entry {
        public final String fileName;
        public final String iconName;
        public final Set<String> matchers;

        private Entry(final String fileName, final String iconName, final Set<String> matchers) {
            this.fileName = fileName;
            this.iconName = iconName;
            this.matchers = matchers;
        }
    }

    public static List<Entry> parseIconDef(final InputStream inputStream) throws IOException {
        final List<Entry> result = new ArrayList<>();
        try {
            final XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
            factory.setNamespaceAware(false);
            final XmlPullParser parser = factory.newPullParser();
            parser.setInput(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
            boolean insideIcon = false;
            String currentTag = null;
            StringBuilder text = null;
            String fileName = null;
            final Set<String> matchers = new HashSet<>();
            int event = parser.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    final String tag = parser.getName();
                    if ("icon".equalsIgnoreCase(tag)) {
                        insideIcon = true;
                        currentTag = null;
                        text = null;
                        fileName = null;
                        matchers.clear();
                    } else if (insideIcon) {
                        currentTag = tag.toLowerCase(Locale.ROOT);
                        text = new StringBuilder();
                    }
                } else if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) {
                    if (insideIcon && currentTag != null && text != null) {
                        final String chunk = parser.getText();
                        if (chunk != null) {
                            text.append(chunk);
                        }
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    final String tag = parser.getName();
                    if ("icon".equalsIgnoreCase(tag)) {
                        if (insideIcon && fileName != null && !matchers.isEmpty()) {
                            result.add(new Entry(fileName, stripExtension(baseName(fileName)),
                                    new HashSet<>(matchers)));
                        }
                        insideIcon = false;
                        currentTag = null;
                        text = null;
                    } else if (insideIcon && currentTag != null && tag.equalsIgnoreCase(currentTag)) {
                        final String value = clean(text == null ? null : text.toString());
                        if ("object".equals(currentTag)) {
                            if (!value.isEmpty() && (fileName == null
                                    || (!isImageFile(fileName) && isImageFile(value)))) {
                                fileName = value;
                            }
                        } else if ("x".equals(currentTag) || "name".equals(currentTag)) {
                            final String token = iconNameToken(value);
                            if (!token.isEmpty()) {
                                matchers.add(token);
                            }
                        }
                        currentTag = null;
                        text = null;
                    }
                }
                event = parser.next();
            }
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Could not parse icondef.xml", e);
        }
        return result;
    }

    /** Converts an {@code <x xmlns="name">} value such as {@code clients/adium} to a token. */
    public static String iconNameToken(@Nullable final String value) {
        final String cleaned = clean(value);
        if (cleaned.isEmpty()) {
            return "";
        }
        final String normalized = normalize(baseName(cleaned));
        return !normalized.isEmpty() ? normalized : normalize(cleaned);
    }

    public static String normalize(@Nullable final String value) {
        if (value == null) {
            return "";
        }
        final StringBuilder builder = new StringBuilder(value.length());
        final String lower = value.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lower.length(); ++i) {
            final char character = lower.charAt(i);
            if (Character.isLetterOrDigit(character)) {
                builder.append(character);
            } else if (character == '+') {
                // Keep "Psi+" distinguishable from "Psi": psiplus must not collapse onto psi.
                builder.append("plus");
            }
        }
        return builder.toString();
    }

    public static String stripExtension(@Nullable final String fileName) {
        if (fileName == null) {
            return "";
        }
        final int slash = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\'));
        final int dot = fileName.lastIndexOf('.');
        if (dot > slash + 1 && isImageFile(fileName)) {
            return fileName.substring(0, dot);
        }
        return fileName;
    }

    public static String baseName(@Nullable final String path) {
        if (path == null) {
            return "";
        }
        final int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return (slash >= 0 ? path.substring(slash + 1) : path).trim();
    }

    public static boolean isImageFile(@Nullable final String name) {
        if (name == null) {
            return false;
        }
        final String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".webp")
                || lower.endsWith(".jpg") || lower.endsWith(".jpeg");
    }

    private static String clean(@Nullable final String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\uFEFF", "").trim();
    }
}
