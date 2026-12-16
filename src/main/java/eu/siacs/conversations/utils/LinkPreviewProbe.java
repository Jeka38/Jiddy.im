package eu.siacs.conversations.utils;

import android.util.Log;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.services.XmppConnectionService;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Decides once whether a pasted link points at an image, so the chat can draw an inline preview.
 *
 * <p>The link is classified by its extension when it has a recognisable one — no network round trip
 * for an ordinary {@code .jpg} or {@code .png}. An extension-less link (or one whose extension says
 * nothing, like a CDN token) is resolved with a single {@code HEAD} request, and the answer is cached
 * for the lifetime of the process: a chat row is bound again on every scroll, every incoming message
 * and every PEP update, so without the cache the same link would be fetched over and over. A failure
 * is cached too, otherwise a dead link or a host that answers without a {@code Content-Type} keeps
 * being retried.
 *
 * <p>The probe never downloads the body — a {@code HEAD} carries only the headers, so a link to an
 * HTML page costs one small request instead of pulling the whole document into Glide, which is what
 * used to happen when a URL was handed to Glide on the strength of a "looks like a link" guess.
 */
public final class LinkPreviewProbe {

    /** Outcome of the classification. */
    public enum Kind {
        /** A picture the platform can decode; an inline preview makes sense. */
        IMAGE,
        /** A video: the chat shows a placeholder, never a decoded frame. */
        VIDEO,
        /** Anything else, including a link we could not classify. */
        OTHER
    }

    /** Bounded so a long session cannot grow it without limit; oldest entries drop out. */
    private static final int CACHE_LIMIT = 256;

    /** URLs whose HEAD is already running, so ten rows with one link do not start ten requests. */
    private static final Set<String> IN_FLIGHT = new HashSet<>();

    /**
     * A probe is a single HEAD on a thread from the preview pool (only three of them), so it must not
     * hold the thread for the whole default connect timeout on a dead host.
     */
    private static final long PROBE_TIMEOUT_SECONDS = 10L;

    private static final Map<String, Kind> CACHE = new LinkedHashMap<String, Kind>(CACHE_LIMIT, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, Kind> eldest) {
            return size() > CACHE_LIMIT;
        }
    };

    private LinkPreviewProbe() {
    }

    /**
     * How {@code url} should be previewed: the cached answer, or a decision from the extension. A
     * {@code null} means the URL has not been classified yet and {@link #resolve} is needed. Never
     * does I/O, so it is safe on the UI thread.
     */
    public static Kind cached(final String url) {
        if (url == null) {
            return Kind.OTHER;
        }
        final Kind known;
        synchronized (CACHE) {
            known = CACHE.get(url);
        }
        if (known != null) {
            return known;
        }
        final Kind byExtension = fromExtension(url);
        if (byExtension != null) {
            synchronized (CACHE) {
                CACHE.put(url, byExtension);
            }
            return byExtension;
        }
        return null;
    }

    /** Records the outcome of {@link #resolve} so later binds do not probe again. */
    public static void remember(final String url, final Kind kind) {
        if (url == null || kind == null) {
            return;
        }
        synchronized (CACHE) {
            CACHE.put(url, kind);
        }
    }

    /**
     * Classifies an extension-less link with a single HEAD request and caches the answer. Must be
     * called off the UI thread: it blocks on the network.
     */
    public static Kind resolve(final String url, final XmppConnectionService service) {
        Kind result = fromExtension(url);
        if (result != null) {
            remember(url, result);
            return result;
        }
        synchronized (IN_FLIGHT) {
            if (!IN_FLIGHT.add(url)) {
                // Another row already asked about this link. Report "unknown": the caller must not
                // spawn another probe, and the probe that is running already rebinds the row.
                return null;
            }
        }
        try {
            final HttpUrl httpUrl = HttpUrl.parse(url);
            if (httpUrl == null) {
                remember(url, Kind.OTHER);
                return Kind.OTHER;
            }
            final Account account = service.getAccounts().isEmpty() ? null : service.getAccounts().get(0);
            if (account == null) {
                return null;
            }
            final OkHttpClient client = service.getHttpConnectionManager()
                    .buildHttpClient(httpUrl, account, false)
                    .newBuilder()
                    .callTimeout(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    .build();
            try (final Response response = client.newCall(new Request.Builder()
                    .url(httpUrl)
                    .head()
                    .header("Accept", "image/*,video/*;q=0.9,*/*;q=0.1")
                    .build()).execute()) {
                final String mime = response.header("Content-Type");
                result = fromMime(mime);
            }
        } catch (final IOException | RuntimeException e) {
            result = Kind.OTHER;
        } finally {
            synchronized (IN_FLIGHT) {
                IN_FLIGHT.remove(url);
            }
        }
        Log.d(Config.LOGTAG, "link preview probe: " + result + " for " + url);
        remember(url, result);
        return result;
    }

    private static Kind fromMime(final String mime) {
        if (mime == null) {
            return Kind.OTHER;
        }
        final String lower = mime.toLowerCase(Locale.ROOT);
        if (lower.startsWith("image/")) {
            return Kind.IMAGE;
        }
        if (lower.startsWith("video/")) {
            return Kind.VIDEO;
        }
        return Kind.OTHER;
    }

    /**
     * A decision that needs no network. Throws away a query string and fragment first, so a URL like
     * {@code https://host/pic.jpg?token=…} is still recognised. Returns {@code null} when the
     * extension does not tell us anything usable, which includes an HTML page (the extension could
     * just as well be a CDN token).
     */
    private static Kind fromExtension(final String url) {
        final String path = stripQuery(stripScheme(url));
        final int slash = path.lastIndexOf('/');
        final int dot = path.lastIndexOf('.');
        if (dot < 0 || dot < slash) {
            return null;
        }
        final String extension = path.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (IMAGE.contains(extension)) {
            return Kind.IMAGE;
        }
        if (VIDEO.contains(extension)) {
            return Kind.VIDEO;
        }
        if (PAGE.contains(extension)) {
            return Kind.OTHER;
        }
        return null;
    }

    private static String stripScheme(final String url) {
        final int scheme = url.indexOf("://");
        return scheme < 0 ? url : url.substring(scheme + 3);
    }

    private static String stripQuery(final String path) {
        int end = path.length();
        final int query = path.indexOf('?');
        if (query >= 0) {
            end = query;
        }
        final int fragment = path.indexOf('#');
        if (fragment >= 0 && fragment < end) {
            end = fragment;
        }
        return path.substring(0, end);
    }

    /** Modern formats the platform decodes are worth a preview; put a new one here. */
    private static final Set<String> IMAGE = extensions(
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "tiff", "ico", "heif", "heic",
            "apng", "avif", "jxl");
    private static final Set<String> VIDEO = extensions(
            "mp4", "m4v", "mov", "webm", "mkv", "3gp", "3gpp", "ogv", "avi", "m2ts");
    /**
     * Extensions that unambiguously mean "a web page", so no request is made at all. Deliberately
     * short: a missing entry only costs one cached HEAD request.
     */
    private static final Set<String> PAGE = extensions(
            "html", "htm", "xhtml", "php", "asp", "aspx", "jsp", "pdf", "txt", "xml", "json", "css",
            "js", "svg", "zip", "tar", "gz", "rar", "7z", "apk", "deb", "rpm", "doc", "docx", "xls",
            "xlsx", "ppt", "pptx", "mp3", "ogg", "opus", "m4a", "aac", "flac", "wav", "oga", "weba",
            "ape", "alac", "ac3", "eac3", "dts", "caf", "mpc", "tta", "wv", "au", "spx");

    /**
     * The extension lists as a regular expression alternation, so the chat body can find a link that
     * names a picture or a video without duplicating the lists here.
     */
    public static final String IMAGE_EXTENSIONS = regex(IMAGE);
    public static final String VIDEO_EXTENSIONS = regex(VIDEO);

    private static Set<String> extensions(final String... names) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(names)));
    }

    private static String regex(final Set<String> extensions) {
        final StringBuilder builder = new StringBuilder();
        for (final String extension : extensions) {
            if (builder.length() > 0) {
                builder.append('|');
            }
            builder.append(extension);
        }
        return builder.toString();
    }
}
