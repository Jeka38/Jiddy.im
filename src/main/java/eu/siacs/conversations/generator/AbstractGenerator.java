package eu.siacs.conversations.generator;

import android.util.Base64;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;
import eu.siacs.conversations.crypto.axolotl.AxolotlService;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.xml.Namespace;
import eu.siacs.conversations.utils.PhoneHelper;
import eu.siacs.conversations.xmpp.jingle.stanzas.FileTransferDescription;

public abstract class AbstractGenerator {
    private static final SimpleDateFormat DATE_FORMAT = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
    private final String[] STATIC_FEATURES = {
            Namespace.JINGLE,
            Namespace.JINGLE_APPS_FILE_TRANSFER,
            Namespace.JINGLE_TRANSPORTS_S5B,
            Namespace.JINGLE_TRANSPORTS_IBB,
            Namespace.JINGLE_ENCRYPTED_TRANSPORT,
            Namespace.JINGLE_ENCRYPTED_TRANSPORT_OMEMO,
            "http://jabber.org/protocol/muc",
            "jabber:x:conference",
            Namespace.OOB,
            "http://jabber.org/protocol/caps",
            "http://jabber.org/protocol/disco#info",
            "urn:xmpp:avatar:metadata+notify",
            Namespace.NICK + "+notify",
            "urn:xmpp:ping",
            "jabber:iq:version",
            "http://jabber.org/protocol/chatstates",
            Namespace.ROSTERX,
            "urn:xmpp:styling:0",
            // XEP-0394: we write and read <markup/> (this is what carries code blocks and the
            // emphasis we do not strip from the body any more), so it has to be advertised.
            Namespace.MARKUP,
            // XEP-0359: we generate stable origin-ids and consume server/MUC stanza-ids.
            Namespace.STANZA_IDS,
            // XEP-0385: Stateless Inline Media Sharing (advertised so peers send <media-sharing>)
            Namespace.SIMS,
            Namespace.JINGLE_APPS_SVG_WHITEBOARD,
            Namespace.SXE_TRANSPORT,
            Namespace.SXE,
            // XEP-0353: a whiteboard is announced with a <propose/> from inside the chat. Iris
            // intentionally omits a disco feature for it (the local enable flag controls policy
            // only), so this is only a hint for another Monocles — the proposal is always sent.
            Namespace.JINGLE_MESSAGE,
            // XEP-0439 defines no separate disco name; advertise the protocol namespace itself so
            // bots know the client can render <response/> and <action/> choices.
            Namespace.QUICK_RESPONSE
    };
    private final String[] MESSAGE_CONFIRMATION_FEATURES = {
            "urn:xmpp:chat-markers:0",
            "urn:xmpp:receipts"
    };
    private final String[] MESSAGE_CORRECTION_FEATURES = {
            "urn:xmpp:message-correct:0"
    };
    private final String[] MESSAGE_RETRACTION_FEATURES = {
            "urn:xmpp:message-retract:1",
            "urn:xmpp:message-retract:0"
    };
    private final String[] PRIVACY_SENSITIVE = {
            "urn:xmpp:time" //XEP-0202: Entity Time leaks time zone
    };
    private final String[] BOOKMARK_FEATURES = {
            Namespace.BOOKMARKS + "+notify",
            Namespace.BOOKMARKS2 + "+notify"
    };
    private final String[] OTR = {
            "urn:xmpp:otr:0"
    };
    private final String[] VOIP_NAMESPACES = {
            Namespace.JINGLE_TRANSPORT_ICE_UDP,
            Namespace.JINGLE_FEATURE_AUDIO,
            Namespace.JINGLE_FEATURE_VIDEO,
            Namespace.JINGLE_APPS_RTP,
            Namespace.JINGLE_APPS_DTLS,
            Namespace.JINGLE_MESSAGE,
            Namespace.JINGLE_MUJI
    };

    protected XmppConnectionService mXmppConnectionService;
    private String mVersion = null;

    AbstractGenerator(XmppConnectionService service) {
        this.mXmppConnectionService = service;
    }

    public static String getTimestamp(long time) {
        DATE_FORMAT.setTimeZone(TimeZone.getTimeZone("UTC"));
        return DATE_FORMAT.format(time);
    }

    String getIdentityVersion() {
        if (mVersion == null) {
            this.mVersion = PhoneHelper.getVersionName(mXmppConnectionService);
        }
        return this.mVersion;
    }

    public String getIdentityName() {
        return mXmppConnectionService.getString(R.string.app_name) + ' ' + getIdentityVersion();
    }

    public String getUserAgent() {
        return System.getProperty("http.agent");
    }

    String getIdentityType() {
        if ("chromium".equals(android.os.Build.BRAND)) {
            return "pc";
        } else {
            return mXmppConnectionService.getString(R.string.default_resource).toLowerCase();
        }
    }

    String getCapHash(final Account account) {
        StringBuilder s = new StringBuilder();
        s.append("client/").append(getIdentityType()).append("//").append(getIdentityName()).append('<');
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-1");
        } catch (NoSuchAlgorithmException e) {
            return null;
        }

        for (String feature : getFeatures(account)) {
            s.append(feature).append('<');
        }
        final byte[] sha1 = md.digest(s.toString().getBytes());
        return Base64.encodeToString(sha1, Base64.NO_WRAP);
    }

    public List<String> getFeatures(Account account) {
        final ArrayList<String> additions = new ArrayList<>();
        collectFeatures(account, additions);
        return sortedFeatures(additions);
    }

    private List<String> sortedFeatures(final List<String> additions) {
        // A namespace shared by several groups (e.g. jingle-message sits in both the static list
        // and VOIP_NAMESPACES) must be advertised once; duplicates in disco#info are invalid.
        final LinkedHashSet<String> features = new LinkedHashSet<>(Arrays.asList(STATIC_FEATURES));
        features.addAll(additions);
        final ArrayList<String> result = new ArrayList<>(features);
        Collections.sort(result);
        return result;
    }

    /**
     * Everything that is advertised both in the presence {@code <c/>} and in our disco#info
     * response. It must not depend on data discovered after the first presence (see
     * {@link #BOOKMARK_FEATURES}): presence goes out before the account's own disco#info is
     * answered, while some flags (bookmarks2) are only known afterwards.
     */
    private void collectFeatures(final Account account, final List<String> additions) {
        if (Config.MESSAGE_DISPLAYED_SYNCHRONIZATION) {
            additions.add(Namespace.MDS_DISPLAYED + "+notify");
        }
        // XHTML-IM is neither written nor rendered any more (see AGENTS.md), so claiming it here
        // would make peers send <html/> payloads that are thrown away. urn:xmpp:markup:0 is
        // advertised instead.
        additions.add("urn:xmpp:bob");
        if (mXmppConnectionService.confirmMessages()) {
            additions.addAll(Arrays.asList(MESSAGE_CONFIRMATION_FEATURES));
        }
        if (mXmppConnectionService.allowMessageCorrection()) {
            additions.addAll(Arrays.asList(MESSAGE_CORRECTION_FEATURES));
        }
        if (mXmppConnectionService.allowMessageRetraction()) {
            additions.addAll(Arrays.asList(MESSAGE_RETRACTION_FEATURES));
        }
        if (Config.supportOmemo()) {
            additions.add(AxolotlService.PEP_DEVICE_LIST_NOTIFY);
        }
        if (!mXmppConnectionService.useTorToConnect() && !account.isOnion() && !mXmppConnectionService.useI2PToConnect() && !account.isI2P()) {
            additions.addAll(Arrays.asList(PRIVACY_SENSITIVE));
            additions.addAll(Arrays.asList(VOIP_NAMESPACES));
            additions.add(Namespace.JINGLE_TRANSPORT_WEBRTC_DATA_CHANNEL);
        }
        if (Config.supportOtr()) {
            additions.addAll(Arrays.asList(OTR));
        }
        if (mXmppConnectionService.broadcastLastActivity()) {
            additions.add(Namespace.IDLE);
        }
        // Advertise both bookmark variants unconditionally. The <c/> verification string is
        // announced with the first presence, before the account's disco#info (which decides
        // bookmarks2()) has been answered; picking one of the two here would make the advertised
        // ver differ from the disco#info response we send a moment later and peers would treat
        // our caps as invalid. We do support both (XEP-0048 storage and XEP-0402 bookmarks2).
        additions.addAll(Arrays.asList(BOOKMARK_FEATURES));
    }
}
