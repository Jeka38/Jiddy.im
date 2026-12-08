package eu.siacs.conversations.utils;

import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

import eu.siacs.conversations.Config;

/**
 * One invitation as returned by a XEP-0401 ({@code urn:xmpp:invite#invite} or
 * {@code urn:xmpp:invite#create-account}) ad-hoc command.
 *
 * <p>The server reply is a {@code jabber:x:data} result form with
 * {@code FORM_TYPE=urn:xmpp:invite#invitation} and the fields {@code uri} (mandatory, XEP-0379
 * URI), {@code landing-url} (optional) and {@code expire} / {@code expiry} (optional, XEP-0082
 * DateTime). See XEP-0401 §5.1 and §5.4.
 */
public class Invitation {

    public static final String FORM_TYPE_INVITATION = "urn:xmpp:invite#invitation";

    private final String domain;
    private final String uri;
    private final String landingUrl;
    private final long expires;

    private Invitation(
            final String domain,
            final String uri,
            final String landingUrl,
            final long expires) {
        this.domain = domain;
        this.uri = uri;
        this.landingUrl = landingUrl;
        this.expires = expires;
    }

    public static Invitation serverSide(
            final String domain, final String uri, final String landingUrl, final String expire) {
        return new Invitation(domain, uri, landingUrl, parseExpiry(expire));
    }

    /**
     * Parses a XEP-0401 invitation result form.
     *
     * @return the invitation, or {@code null} when the form carries no usable {@code uri}
     */
    public static Invitation parse(
            final String domain,
            final eu.siacs.conversations.xmpp.forms.Data data) {
        if (data == null) {
            return null;
        }
        final String uri = trimToNull(data.getValue("uri"));
        if (uri == null) {
            return null;
        }
        final String formType = trimToNull(data.getFormType());
        if (formType != null && !FORM_TYPE_INVITATION.equals(formType)) {
            Log.d(Config.LOGTAG, "invitation form has unexpected FORM_TYPE " + formType);
        }
        final String landingUrl = trimToNull(data.getValue("landing-url"));
        String expire = trimToNull(data.getValue("expire"));
        if (expire == null) {
            expire = trimToNull(data.getValue("expiry"));
        }
        return serverSide(domain, uri, landingUrl, expire);
    }

    private static String trimToNull(final String value) {
        if (value == null) {
            return null;
        }
        final String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * XEP-0401 status {@code completed} means the server is done; anything else with a form means
     * the server wants more input (only possible for {@code create-account}).
     */
    public static boolean isCompleted(final String status) {
        return "completed".equals(status) || "canceled".equals(status);
    }

    static long parseExpiry(final String expire) {
        if (expire == null) {
            return 0L;
        }
        for (final String pattern : new String[] {"yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"}) {
            final SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            try {
                final Date date = format.parse(expire);
                if (date != null) {
                    return date.getTime();
                }
            } catch (final ParseException e) {
                // try the next pattern
            }
        }
        return 0L;
    }

    public String getDomain() {
        return domain;
    }

    /** The raw XEP-0379 {@code xmpp:} URI (used for the QR code). */
    public String getUri() {
        return uri;
    }

    public String getLandingUrl() {
        return landingUrl;
    }

    public boolean hasLandingUrl() {
        return landingUrl != null;
    }

    public long getExpires() {
        return expires;
    }

    /** What to hand to the user: the server's landing page if present, otherwise the URI. */
    public String getShareableLink() {
        return landingUrl != null ? landingUrl : uri;
    }

    public JSONObject toJson() {
        final JSONObject object = new JSONObject();
        try {
            object.put("domain", domain);
            object.put("uri", uri);
            object.put("landing_url", landingUrl);
            object.put("expires", expires);
        } catch (final JSONException e) {
            Log.d(Config.LOGTAG, "unable to serialise invitation", e);
        }
        return object;
    }

    public static Invitation fromJson(final JSONObject object) {
        if (object == null) {
            return null;
        }
        final String uri = trimToNull(object.optString("uri", null));
        if (uri == null) {
            return null;
        }
        return new Invitation(
                object.optString("domain", null),
                uri,
                trimToNull(object.optString("landing_url", null)),
                object.optLong("expires", 0L));
    }

    @Override
    public String toString() {
        return "Invitation{"
                + "domain=" + domain
                + ", uri=" + uri
                + ", landingUrl=" + landingUrl
                + ", expires=" + expires
                + '}';
    }

    public interface OnInvitationRequested {
        void onInvitation(Invitation invitation);

        void onInvitationFailed(String message);
    }
}
