package de.monocles.mod;

import android.util.Log;

import java.util.Arrays;
import java.util.List;

import eu.siacs.conversations.BuildConfig;

public class Config {
    public static final String LOGTAG = BuildConfig.LOGTAG;

    public static final String PROVIDER_URL = "https://data.xmpp.net/providers/v2/providers-B.json"; // https://invent.kde.org/melvo/xmpp-providers
    //or https://invent.kde.org/melvo/xmpp-providers/-/raw/master/providers.json
    public static class DOMAIN {

        // suggested servers for registration (shown first, without a Monocles default)
        public static final List<String> DOMAINS = Arrays.asList(
                "conversations.im"
        );

        // don't use these servers in provider list
        public static final List<String> BLACKLISTED_DOMAINS = Arrays.asList(
                "blabber.im"
        );

        // preselect the first suggested server for registration
        public static String getDefaultServer() {
            return DOMAINS.isEmpty() ? "conversations.im" : DOMAINS.get(0);
        }
    }
}
