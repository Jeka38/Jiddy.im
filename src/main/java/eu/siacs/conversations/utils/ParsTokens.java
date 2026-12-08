package eu.siacs.conversations.utils;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.xmpp.Jid;

/**
 * Client side half of the XEP-0379 Pre-Authenticated Roster Subscription fallback mandated by
 * XEP-0401 §6.1: a token we mint locally, embed in the {@code xmpp:…?roster;preauth=TOKEN} URI we
 * hand out, and then match against the {@code <preauth xmlns='urn:xmpp:pars:0' token='…'/>}
 * element carried in the subscription request the invitee's client sends us.
 *
 * <p>Tokens are single use, expire after {@link #DEFAULT_TTL} and are kept in shared preferences
 * as a JSON array. See XEP-0379 §5.1 (entropy) and §5.2 (usage/time limits).
 */
public final class ParsTokens {

    private static final String TAG = "ParsTokens";

    /** One week, as suggested by XEP-0379 §5.2. */
    public static final long DEFAULT_TTL = 7L * 24 * 60 * 60 * 1000;

    private static final String PREFERENCE_NAME = "pars_tokens";
    private static final String KEY_TOKENS = "tokens";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789".toCharArray();

    private ParsTokens() {}

    public static long expiry(final long ttl) {
        return System.currentTimeMillis() + ttl;
    }

    /** Mints a URL safe token with at least 96 bits of entropy. */
    public static String issue(final Context context, final String name) {
        final byte[] random = new byte[16];
        RANDOM.nextBytes(random);
        final StringBuilder token = new StringBuilder(random.length);
        for (final byte b : random) {
            token.append(ALPHABET[(b & 0xff) % ALPHABET.length]);
        }
        final String value = token.toString();
        final JSONArray tokens = load(context);
        purge(tokens);
        final JSONObject entry = new JSONObject();
        try {
            entry.put("token", value);
            entry.put("name", name == null ? "" : name);
            entry.put("issued", System.currentTimeMillis());
            entry.put("expires", expiry(DEFAULT_TTL));
            tokens.put(entry);
        } catch (final JSONException e) {
            Log.d(Config.LOGTAG, "unable to store PARS token", e);
        }
        store(context, tokens);
        return value;
    }

    /**
     * Consumes a token from an incoming subscription request.
     *
     * <p>Implements the XEP-0379 §4.1 graceful degradation: an unknown or expired token simply
     * yields {@code null} and the caller falls back to the manual approval flow.
     *
     * @return the stored display name (possibly empty) for a valid token, otherwise {@code null}
     */
    public static String consume(final Context context, final String token) {
        if (token == null || token.isEmpty()) {
            return null;
        }
        final JSONArray tokens = load(context);
        final JSONArray remaining = new JSONArray();
        String name = null;
        final long now = System.currentTimeMillis();
        for (int i = 0; i < tokens.length(); ++i) {
            final JSONObject entry = tokens.optJSONObject(i);
            if (entry == null) {
                continue;
            }
            final String stored = entry.optString("token", "");
            if (!token.equals(stored)) {
                remaining.put(entry);
                continue;
            }
            if (entry.optLong("expires", 0L) <= now) {
                // expired: drop it and fall back to manual approval
                continue;
            }
            name = entry.optString("name", "");
            // single use: do not carry this entry over
        }
        store(context, remaining);
        if (name != null) {
            Log.d(Config.LOGTAG, "accepted PARS token from subscription request");
        }
        return name;
    }

    private static JSONArray load(final Context context) {
        final SharedPreferences preferences =
                context.getSharedPreferences(PREFERENCE_NAME, Context.MODE_PRIVATE);
        final String raw = preferences.getString(KEY_TOKENS, null);
        if (raw == null) {
            return new JSONArray();
        }
        try {
            return new JSONArray(raw);
        } catch (final JSONException e) {
            return new JSONArray();
        }
    }

    private static void store(final Context context, final JSONArray tokens) {
        context.getSharedPreferences(PREFERENCE_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TOKENS, tokens.toString())
                .apply();
    }

    private static boolean purge(final JSONArray tokens) {
        final long now = System.currentTimeMillis();
        final List<JSONObject> keep = new ArrayList<>();
        for (int i = 0; i < tokens.length(); ++i) {
            final JSONObject entry = tokens.optJSONObject(i);
            if (entry != null && entry.optLong("expires", 0L) > now) {
                keep.add(entry);
            }
        }
        if (keep.size() == tokens.length()) {
            return false;
        }
        for (int i = tokens.length() - 1; i >= 0; --i) {
            tokens.remove(i);
        }
        for (final JSONObject entry : keep) {
            tokens.put(entry);
        }
        return true;
    }

    /** Builds the XEP-0379 invitation URI for the given account and freshly minted token. */
    public static String invitationUri(
            final Jid account, final String token, final String displayName) {
        final StringBuilder uri = new StringBuilder();
        uri.append("xmpp:");
        uri.append(account.asBareJid().toEscapedString());
        uri.append("?roster;preauth=");
        uri.append(XmppUri.lameUrlEncode(token));
        if (displayName != null && !displayName.isEmpty()) {
            // spaces and reserved characters would make the URI invalid (XEP-0379 3.2)
            uri.append(";name=").append(android.net.Uri.encode(displayName));
        }
        return uri.toString();
    }
}
