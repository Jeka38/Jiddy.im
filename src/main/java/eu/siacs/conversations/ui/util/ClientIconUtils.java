package eu.siacs.conversations.ui.util;

import android.content.Context;
import android.text.TextUtils;
import android.util.Pair;
import android.widget.ImageView;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.MucOptions;
import eu.siacs.conversations.entities.Presence;
import eu.siacs.conversations.entities.ServiceDiscoveryResult;

public final class ClientIconUtils {
    private static final Set<String> GENERIC_IDENTITY_TYPES = new HashSet<>(Arrays.asList(
            "pc", "phone", "tablet", "web", "console", "handheld", "wearable", "mobile"));
    private static volatile boolean uiRefreshPending;

    private ClientIconUtils() {
    }

    /** Requests a UI refresh of client icons on the next resumed activity. */
    public static void notifyUiChanged() {
        uiRefreshPending = true;
    }

    /** Called when an activity resumes so a changed icon pack or preference is picked up. */
    public static boolean refreshIconsIfChanged(final Context context) {
        final boolean reloaded = ClientIconSet.get(context).refreshIfChanged(false);
        final boolean pending = uiRefreshPending;
        uiRefreshPending = false;
        return reloaded || pending;
    }

    /** Explicit rescan after importing a pack. */
    public static int forceRefreshIcons(final Context context) {
        final ClientIconSet iconSet = ClientIconSet.get(context);
        iconSet.refreshIfChanged(true);
        uiRefreshPending = true;
        return iconSet.getIconCount();
    }

    public static boolean applyRosterClientIcon(final ImageView imageView, final Contact contact) {
        if (imageView == null || contact == null) {
            return false;
        }
        return applySetIcon(imageView, collectCandidates(contact, contact.getLastResource()));
    }

    public static boolean applyMucUserClientIcon(final ImageView imageView, final MucOptions.User user) {
        if (imageView == null || user == null) {
            return false;
        }
        Contact contact = user.getContact();
        if (contact == null && user.getRealJid() != null && user.getAccount() != null) {
            contact = user.getAccount().getRoster().getContact(user.getRealJid());
        }
        return applySetIcon(imageView, collectCandidates(user, contact));
    }

    public static String getSoftwareVersion(final Contact contact) {
        if (contact == null) {
            return null;
        }
        final String version = contact.getSoftwareVersion();
        if (!TextUtils.isEmpty(version)) {
            return version;
        }
        return inferClientName(contact, contact.getLastResource());
    }

    public static String getSoftwareVersion(final MucOptions.User user) {
        if (user == null) {
            return null;
        }
        final String softwareVersion = user.getSoftwareVersion();
        if (!TextUtils.isEmpty(softwareVersion)) {
            return softwareVersion;
        }
        final Contact contact = user.getContact();
        if (contact != null) {
            final String version = contact.getSoftwareVersion();
            if (!TextUtils.isEmpty(version)) {
                return version;
            }
        }
        final Presence presence = user.getPresence();
        if (presence != null) {
            final ServiceDiscoveryResult disco = presence.getServiceDiscoveryResult();
            if (disco != null) {
                for (ServiceDiscoveryResult.Identity identity : disco.getIdentities()) {
                    if (!TextUtils.isEmpty(identity.getName())) {
                        return identity.getName();
                    }
                }
            }
        }
        return null;
    }

    private static String inferClientName(final Contact contact, final String resource) {
        if (contact == null) {
            return null;
        }
        final Pair<Map<String, String>, Map<String, String>> typeAndName = contact.getPresences().toTypeAndNameMap();
        final Map<String, String> names = typeAndName.second;
        if (names.isEmpty()) {
            return null;
        }
        if (!TextUtils.isEmpty(resource) && names.containsKey(resource)) {
            return names.get(resource);
        }
        return names.values().iterator().next();
    }

    private static boolean applySetIcon(final ImageView imageView, final ClientIconSet.Candidates candidates) {
        return ClientIconSet.get(imageView.getContext()).apply(imageView, candidates);
    }

    private static ClientIconSet.Candidates collectCandidates(final Contact contact, final String resource) {
        final ClientIconSet.Candidates candidates = new ClientIconSet.Candidates();
        final Presence primary = getPresence(contact, resource);
        if (primary != null) {
            addPresenceCandidates(candidates, primary);
        }
        candidates.addWeak(resource);
        candidates.addStrong(inferClientName(contact, resource));
        if (contact != null) {
            candidates.addStrong(contact.getSoftwareVersion());
        }
        return candidates;
    }

    private static ClientIconSet.Candidates collectCandidates(final MucOptions.User user, final Contact contact) {
        final ClientIconSet.Candidates candidates = new ClientIconSet.Candidates();
        final Presence presence = user.getPresence();
        if (presence != null) {
            addPresenceCandidates(candidates, presence);
        }
        candidates.addStrong(user.getSoftwareVersion());
        candidates.addStrong(getSoftwareVersion(user));
        if (contact != null) {
            candidates.addAll(collectCandidates(contact, contact.getLastResource()));
        }
        return candidates;
    }

    private static void addPresenceCandidates(final ClientIconSet.Candidates candidates, final Presence presence) {
        candidates.addStrong(presence.getNode());
        candidates.addWeak(presence.getVer());
        candidates.addWeak(presence.getHash());
        final ServiceDiscoveryResult disco = presence.getServiceDiscoveryResult();
        if (disco != null) {
            for (ServiceDiscoveryResult.Identity identity : disco.getIdentities()) {
                candidates.addStrong(identity.getName());
                final String type = ClientIconParser.normalize(identity.getType());
                if (!TextUtils.isEmpty(type) && !GENERIC_IDENTITY_TYPES.contains(type)) {
                    candidates.addWeak(type);
                }
            }
        }
    }

    private static Presence getPresence(final Contact contact, final String resource) {
        if (contact == null) {
            return null;
        }
        if (!TextUtils.isEmpty(resource)) {
            final Presence direct = contact.getPresences().get(resource);
            if (direct != null) {
                return direct;
            }
        }
        final Map<String, Presence> presencesSnapshot = new HashMap<>(contact.getPresences().getPresencesMap());
        for (Presence value : presencesSnapshot.values()) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }
}
