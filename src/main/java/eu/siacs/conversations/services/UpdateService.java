package eu.siacs.conversations.services;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.preference.PreferenceManager;
import android.util.Log;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import eu.siacs.conversations.BuildConfig;
import eu.siacs.conversations.Config;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.ui.UpdaterActivity;
import eu.siacs.conversations.utils.UIHelper;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Checks the project's GitHub Releases for a newer build and, if there is one, posts a single
 * notification the user can tap to install it.
 *
 * <p>The comparison is by {@code versionName}, not {@code versionCode}: the release tag is what the
 * project bumps for a build, and comparing the dotted numbers survives a skipped intermediate
 * version ({@code 1.10} is newer than {@code 1.9}, unlike a plain string compare).
 *
 * <p>Only two assets are published per release — an {@code arm64-v8a} build and a universal one — so
 * the download picks the arm64 asset when the device is 64-bit ARM and falls back to the universal
 * APK otherwise. Nothing is downloaded here; the notification only carries the URL, and tapping it
 * hands the work to {@link UpdaterActivity}.
 *
 * <p>GitHub answers the unauthenticated API with 60 requests per hour per address, which is far more
 * than the once-a-day check needs, so no token is required.
 */
public class UpdateService {

    private static final String TAG = "AppUpdater";

    /** When the check last ran (or the user last dismissed the offer), so it is not repeated daily. */
    public static final String PREF_LAST_CHECK = "last_update_check_timestamp";

    /** A release the user can install: the version to show and the APK to fetch. */
    public static final class Update {
        public final String version;
        public final String url;
        public final long size;
        @Nullable
        public final String changelog;

        Update(final String version, final String url, final long size, @Nullable final String changelog) {
            this.version = version;
            this.url = url;
            this.size = size;
            this.changelog = changelog;
        }
    }

    public enum Status {
        UPDATE_AVAILABLE,
        UP_TO_DATE,
        FAILED,
        STORE_MANAGED
    }

    /** Outcome of one update check, so a manual check can report up-to-date or failure. */
    public static final class Result {
        public final Status status;
        @Nullable
        public final Update update;

        public Result(final Status status, @Nullable final Update update) {
            this.status = status;
            this.update = update;
        }
    }

    private UpdateService() {
    }

    /** The last time the release feed was consulted, or 0 when it never was. */
    public static long lastCheck(final Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context).getLong(PREF_LAST_CHECK, 0L);
    }

    /**
     * Starts the "next check is due" window over. Called when a check runs, so the next automatic
     * check happens after {@link Config#UPDATE_CHECK_TIMER}.
     */
    public static void noteCheck(final Context context) {
        PreferenceManager.getDefaultSharedPreferences(context)
                .edit()
                .putLong(PREF_LAST_CHECK, System.currentTimeMillis())
                .apply();
    }

    /**
     * Pushes the next check a full postpone interval away. Used when the user dismisses the update
     * offer: declining once must silence the offer for {@link Config#UPDATE_POSTPONE_TIMER}.
     */
    public static void notePostponed(final Context context) {
        final long delay = TimeUnit.SECONDS.toMillis(Config.UPDATE_POSTPONE_TIMER)
                - TimeUnit.SECONDS.toMillis(Config.UPDATE_CHECK_TIMER);
        final long anchor = System.currentTimeMillis() + delay;
        PreferenceManager.getDefaultSharedPreferences(context)
                .edit()
                .putLong(PREF_LAST_CHECK, anchor)
                .apply();
    }

    /** Whether {@link Config#UPDATE_CHECK_TIMER} has passed since {@link #lastCheck}. */
    public static boolean isCheckDue(final Context context) {
        final long interval = TimeUnit.SECONDS.toMillis(Config.UPDATE_CHECK_TIMER);
        return System.currentTimeMillis() - lastCheck(context) >= interval;
    }

    /**
     * Looks for a newer release and, when one exists, posts the notification. Runs off the calling
     * thread (it performs one HTTP request), so the caller must not be the UI thread.
     */
    public static Result checkForUpdates(final XmppConnectionService service) {
        if (service.installedFromStore()) {
            // A store-managed install is updated by the store; offering an APK would fight it (and
            // F-Droid forbids self-updating).
            Log.d(Config.LOGTAG, TAG + ": skipping the check, the app was installed by a store");
            return new Result(Status.STORE_MANAGED, null);
        }
        final String json = fetch(service);
        if (json == null) {
            return new Result(Status.FAILED, null);
        }
        final Update update;
        try {
            update = parse(json);
        } catch (final JSONException | RuntimeException e) {
            Log.d(Config.LOGTAG, TAG + ": could not read the release: " + e.getMessage());
            return new Result(Status.FAILED, null);
        }
        if (update == null) {
            return new Result(Status.FAILED, null);
        }
        if (!isNewer(update.version, BuildConfig.VERSION_NAME)) {
            Log.d(Config.LOGTAG, TAG + ": " + BuildConfig.VERSION_NAME + " is up to date");
            return new Result(Status.UP_TO_DATE, null);
        }
        Log.d(Config.LOGTAG, TAG + ": " + BuildConfig.VERSION_NAME + " can be updated to " + update.version);
        notifyUpdate(service, update);
        return new Result(Status.UPDATE_AVAILABLE, update);
    }

    /** Performs the API call; {@code null} on any failure (offline, rate limit, bad status). */
    @Nullable
    private static String fetch(final XmppConnectionService service) {
        final HttpUrl url = HttpUrl.parse(Config.UPDATE_URL);
        if (url == null) {
            return null;
        }
        final Account account = service.getAccounts().isEmpty() ? null : service.getAccounts().get(0);
        final OkHttpClient.Builder builder = account == null
                ? new OkHttpClient.Builder()
                : service.getHttpConnectionManager().buildHttpClient(url, account, false).newBuilder();
        final OkHttpClient client = builder
                .callTimeout(Config.SOCKET_TIMEOUT * 2L, TimeUnit.SECONDS)
                .build();
        final Request request = new Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Jiddy-Android")
                .get()
                .build();
        final Call call = client.newCall(request);
        try (final Response response = call.execute()) {
            if (!response.isSuccessful()) {
                Log.d(Config.LOGTAG, TAG + ": release request answered " + response.code());
                return null;
            }
            final ResponseBody body = response.body();
            return body == null ? null : body.string();
        } catch (final IOException | RuntimeException e) {
            Log.d(Config.LOGTAG, TAG + ": release request failed: " + e.getMessage());
            return null;
        }
    }

    /**
     * Reads GitHub's "latest release" payload. The version comes from {@code tag_name} (with a
     * leading {@code v} tolerated), the APK from the assets, the size from the asset entry, and the
     * changelog from the release body.
     */
    @Nullable
    private static Update parse(final String json) throws JSONException {
        final JSONObject release = new JSONObject(json);
        final String tag = release.optString("tag_name", "").trim();
        if (tag.isEmpty()) {
            return null;
        }
        final String version = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
        final JSONArray assets = release.optJSONArray("assets");
        if (assets == null || assets.length() == 0) {
            Log.d(Config.LOGTAG, TAG + ": the release has no assets");
            return null;
        }
        final JSONObject asset = pickAsset(assets);
        if (asset == null) {
            return null;
        }
        final String downloadUrl = asset.optString("browser_download_url", "");
        if (downloadUrl.isEmpty()) {
            return null;
        }
        final String body = release.optString("body", "");
        return new Update(version, downloadUrl, asset.optLong("size", 0), body.isEmpty() ? null : body);
    }

    /**
     * The APK to download for this device: the arm64 asset on a 64-bit ARM build, the universal one
     * otherwise. Falls back to any APK so a renamed asset does not silently disable the updater.
     */
    @Nullable
    private static JSONObject pickAsset(final JSONArray assets) {
        JSONObject universal = null;
        JSONObject anyApk = null;
        final String abi = primaryAbi();
        for (int i = 0; i < assets.length(); i++) {
            final JSONObject candidate = assets.optJSONObject(i);
            if (candidate == null) {
                continue;
            }
            final String name = candidate.optString("name", "").toLowerCase(Locale.ROOT);
            if (!name.endsWith(".apk")) {
                continue;
            }
            if (anyApk == null) {
                anyApk = candidate;
            }
            if (name.contains("universal")) {
                universal = candidate;
            }
            if (abi != null && name.contains(abi)) {
                return candidate;
            }
        }
        return universal != null ? universal : anyApk;
    }

    /** The device ABI an asset name is matched against, or {@code null} when it is not a known one. */
    @Nullable
    private static String primaryAbi() {
        final String abi = android.os.Build.SUPPORTED_ABIS.length > 0
                ? android.os.Build.SUPPORTED_ABIS[0]
                : null;
        if (abi == null) {
            return null;
        }
        // The APK splits are named after these four; anything else falls back to the universal APK.
        switch (abi) {
            case "arm64-v8a":
            case "armeabi-v7a":
            case "x86":
            case "x86_64":
                return abi;
            default:
                return null;
        }
    }

    private static void notifyUpdate(final XmppConnectionService service, final Update update) {
        final Intent intent = new Intent(service, UpdaterActivity.class);
        intent.putExtra(UpdaterActivity.EXTRA_URL, update.url);
        intent.putExtra(UpdaterActivity.EXTRA_VERSION, update.version);
        intent.putExtra(UpdaterActivity.EXTRA_SIZE, update.size);
        if (update.changelog != null) {
            intent.putExtra(UpdaterActivity.EXTRA_CHANGELOG, update.changelog);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            service.startActivity(intent);
        } catch (final RuntimeException e) {
            Log.d(Config.LOGTAG, TAG + ": could not open the update dialog: " + e.getMessage());
        }
        final PendingIntent pendingIntent = PendingIntent.getActivity(
                service,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        final NotificationService notifications = service.getNotificationService();
        notifications.AppUpdateServiceNotification(notifications.AppUpdateNotification(
                pendingIntent,
                update.version,
                update.size > 0 ? UIHelper.filesizeToString(update.size) : null));
    }

    /**
     * Whether {@code remote} is a newer {@code versionName} than {@code installed}. Compares the
     * dotted numbers pairwise, so {@code 1.10} beats {@code 1.9}; a build suffix ({@code -beta}) is
     * ignored, matching how the project tags a release.
     */
    static boolean isNewer(final String remote, final String installed) {
        final int[] remoteParts = versionParts(remote);
        final int[] installedParts = versionParts(installed);
        final int length = Math.min(remoteParts.length, installedParts.length);
        for (int i = 0; i < length; i++) {
            if (remoteParts[i] != installedParts[i]) {
                return remoteParts[i] > installedParts[i];
            }
        }
        return remoteParts.length > installedParts.length;
    }

    private static int[] versionParts(final String version) {
        if (version == null) {
            return new int[0];
        }
        // Drop a build suffix ("1.0.18-beta" -> "1.0.18"), then split the dotted numbers.
        final String head = version.trim().split("[\\s|\\-+]", 2)[0];
        final String[] tokens = head.split("\\.");
        final int[] parts = new int[tokens.length];
        for (int i = 0; i < tokens.length; i++) {
            try {
                parts[i] = Integer.parseInt(tokens[i].replaceAll("[^0-9]", ""));
            } catch (final NumberFormatException e) {
                parts[i] = 0;
            }
        }
        return parts;
    }
}
