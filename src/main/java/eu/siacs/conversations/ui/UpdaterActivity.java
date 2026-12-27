package eu.siacs.conversations.ui;

import android.Manifest;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.persistance.FileBackend;
import eu.siacs.conversations.services.NotificationService;
import eu.siacs.conversations.services.UpdateService;
import eu.siacs.conversations.utils.UIHelper;
import eu.siacs.conversations.utils.WakeLockHelper;
import me.drakeet.support.toast.ToastCompat;
import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Downloads the APK the update notification points at and hands it to the system installer.
 *
 * <p>Reached only from the "update available" notification ({@link
 * eu.siacs.conversations.services.UpdateService}). The user sees a short confirmation, the download
 * runs with a progress dialog and a wake lock, and the APK is then opened through the existing
 * {@code FileProvider} with {@code application/vnd.android.package-archive} so the platform shows
 * its own install screen — the app never installs anything itself.
 *
 * <p>If the platform forbids installs from this app, {@link
 * #openInstallFromUnknownSourcesDialogIfNeeded(boolean)} sends the user to
 * {@code Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES} first; the download starts on the next attempt,
 * once the permission is in place.
 *
 * <p>The APK goes to the public Downloads folder ({@code Download/jiddy-update.apk}); on Android 10+
 * it is written through the MediaStore Downloads collection (no storage permission needed), on
 * older versions it is a normal file in the public Downloads directory. Any file left from an
 * earlier attempt is removed before the new one is written.
 */
public class UpdaterActivity extends XmppActivity {

    public static final String EXTRA_URL = "update_url";
    public static final String EXTRA_VERSION = "update_version";
    public static final String EXTRA_SIZE = "update_size";
    public static final String EXTRA_CHANGELOG = "update_changelog";

    private static final String APK_NAME = "jiddy-update.apk";
    private static final int REQUEST_UPDATE_STORAGE = 0x51a7;

    @Nullable
    private String downloadUrl;
    @Nullable
    private String version;
    private long size;
    @Nullable
    private String changelog;

    private ProgressDialog progressDialog;
    @Nullable
    private DownloadTask downloadTask;
    /** True while the user is on the system screen that allows installs from this app. */
    private boolean waitingForInstallPermission;
    @Nullable
    private Uri downloadedApkUri;
    @Nullable
    private File downloadedApkFile;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Intent intent = getIntent();
        downloadUrl = intent == null ? null : intent.getStringExtra(EXTRA_URL);
        version = intent == null ? null : intent.getStringExtra(EXTRA_VERSION);
        size = intent == null ? 0L : intent.getLongExtra(EXTRA_SIZE, 0L);
        changelog = intent == null ? null : intent.getStringExtra(EXTRA_CHANGELOG);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (downloadUrl == null || version == null) {
            // Nothing to do, e.g. the activity was restored without its extras.
            finish();
            return;
        }
        confirmAndDownload();
    }

    @Override
    protected void refreshUiReal() {
        // nothing to refresh: the screen has no persistent state of its own
    }

    @Override
    public void onBackendConnected() {
        // The updater does not need the XMPP service; the binding only exists because the base class
        // does it for every screen.
    }

    /** Asks for confirmation, then starts the download (or the unknown-sources detour). */
    private void confirmAndDownload() {
        final AlertDialog.Builder builder = new AlertDialog.Builder(this);
        final String sizeText = size > 0
                ? UIHelper.filesizeToString(size)
                : getString(R.string.unknown);
        final StringBuilder message = new StringBuilder(
                getString(R.string.update_available, version, sizeText));
        final String brief = briefChangelog(changelogForVersion(version));
        if (brief != null) {
            message.append("\n\n").append(getString(R.string.changelog)).append("\n").append(brief);
        }
        builder.setTitle(R.string.update_service);
        builder.setMessage(message.toString());
        builder.setPositiveButton(R.string.update, (dialog, which) -> startDownload());
        // Dismissing the offer counts as "not now": the stamp is pushed forward so the next check is a
        // full day away, and the notification is cleared. Choosing "Напомнить позже" is not the same
        // as being asked again on the next service restart.
        builder.setNegativeButton(R.string.cancel, (dialog, which) -> postpone());
        builder.setOnCancelListener(dialog -> postpone());
        builder.create().show();
    }

    @Nullable
    private String changelogForVersion(@Nullable final String version) {
        // Prefer the bundled changelog: Android resolves raw/raw-ru by locale.
        final String fromResource = readBundledChangelog(version);
        if (fromResource != null) {
            return fromResource;
        }
        // Fallback to the release body from GitHub (not locale-specific).
        return changelog;
    }

    @Nullable
    private String readBundledChangelog(@Nullable final String version) {
        if (version == null || version.trim().isEmpty()) {
            return null;
        }
        final String needle = version.trim();
        try (InputStream is = getResources().openRawResource(R.raw.changelog);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            final StringBuilder section = new StringBuilder();
            boolean inSection = false;
            String line;
            while ((line = reader.readLine()) != null) {
                final String trimmed = line.trim();
                if (trimmed.startsWith("#### ")) {
                    if (inSection) {
                        break;
                    }
                    if (matchesVersionHeader(trimmed, needle)) {
                        inSection = true;
                    }
                    continue;
                }
                if (inSection) {
                    section.append(line).append('\n');
                }
            }
            final String result = section.toString().trim();
            return result.isEmpty() ? null : result;
        } catch (final Exception e) {
            Log.d(Config.LOGTAG, "could not read bundled changelog: " + e.getMessage());
            return null;
        }
    }

    private static boolean matchesVersionHeader(final String header, final String version) {
        // Headers look like "#### Version 1.0.20" or "#### Версия 1.0.20".
        final String lower = header.toLowerCase(java.util.Locale.ROOT);
        if (!lower.startsWith("#### version ") && !lower.startsWith("#### версия ")) {
            return false;
        }
        final int lastSpace = header.lastIndexOf(' ');
        return lastSpace >= 0 && version.equals(header.substring(lastSpace + 1).trim());
    }

    @Nullable
    private static String briefChangelog(@Nullable final String changelog) {
        if (changelog == null) {
            return null;
        }
        final String trimmed = changelog.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        final String[] lines = trimmed.split("\\r?\\n");
        final StringBuilder out = new StringBuilder();
        int count = 0;
        for (final String line : lines) {
            final String value = line.trim();
            if (value.isEmpty()) {
                continue;
            }
            if (count >= 8 || out.length() + value.length() > 500) {
                if (out.length() > 0) {
                    out.append('\n').append('…');
                }
                return out.toString();
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(value);
            count++;
        }
        return out.length() == 0 ? null : out.toString();
    }

    /** Pushes the next check a full postpone interval away and clears the notification. */
    private void postpone() {
        Log.d(Config.LOGTAG, "AppUpdater: update offer dismissed, next check in "
                + Config.UPDATE_POSTPONE_TIMER + "s");
        UpdateService.notePostponed(this);
        NotificationManagerCompat.from(this).cancel(NotificationService.UPDATE_NOTIFICATION_ID);
        if (xmppConnectionService != null) {
            xmppConnectionService.scheduleUpdateCheck();
        }
        finish();
    }



    private void startDownload() {
        if (downloadUrl == null) {
            finish();
            return;
        }
        // A sideloaded APK cannot be installed while the platform forbids installs from this app, so
        // ask for the permission first and download only once it is allowed. Starting the download
        // anyway would stack the progress dialog on top of the permission dialog and pull ~50 MB for
        // nothing; the download resumes from onResume() when the user comes back.
        if (!installFromUnknownSourceAllowed()) {
            waitingForInstallPermission = true;
            requestInstallPermission();
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q
                && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_UPDATE_STORAGE);
            return;
        }
        showProgressAndDownload();
    }

    @Override
    public void onRequestPermissionsResult(final int requestCode,
                                           @NonNull final String[] permissions,
                                           @NonNull final int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQUEST_UPDATE_STORAGE) {
            return;
        }
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startDownload();
        } else {
            ToastCompat.makeText(this, R.string.update_storage_permission_required, Toast.LENGTH_LONG).show();
            finish();
        }
    }

    /** Explains the platform setting and opens the system screen that toggles it. */
    private void requestInstallPermission() {
        final AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(R.string.install_from_unknown_sources_disabled);
        builder.setMessage(R.string.install_from_unknown_sources_disabled_dialog);
        builder.setPositiveButton(R.string.next, (dialog, which) -> openUnknownSourcesSettings());
        builder.setNegativeButton(R.string.cancel, (dialog, which) -> finish());
        builder.setOnCancelListener(dialog -> finish());
        builder.create().show();
    }

    private void openUnknownSourcesSettings() {
        final Intent intent;
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
            intent.setData(Uri.parse("package:" + getPackageName()));
        } else {
            intent = new Intent(Settings.ACTION_SECURITY_SETTINGS);
        }
        try {
            startActivity(intent);
        } catch (final android.content.ActivityNotFoundException e) {
            ToastCompat.makeText(this, R.string.device_does_not_support_unknown_source_op, Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (!waitingForInstallPermission) {
            return;
        }
        waitingForInstallPermission = false;
        if (installFromUnknownSourceAllowed()) {
            startDownload();
        } else {
            // Still forbidden: an install could not be shown, so there is no point downloading.
            Log.d(Config.LOGTAG, "installs from this app are still disabled");
            finish();
        }
    }

    private void showProgressAndDownload() {
        progressDialog = new ProgressDialog(this);
        progressDialog.setMessage(getString(R.string.download_started));
        progressDialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progressDialog.setIndeterminate(true);
        progressDialog.setCancelable(false);
        progressDialog.setCanceledOnTouchOutside(false);
        progressDialog.setMax(100);
        // The right side shows downloaded / total; the percent is noise next to real sizes.
        progressDialog.setProgressPercentFormat(null);
        if (size > 0) {
            progressDialog.setProgressNumberFormat(
                    UIHelper.filesizeToString(0) + " / " + UIHelper.filesizeToString(size));
        }
        progressDialog.show();
        downloadTask = new DownloadTask();
        downloadTask.execute(downloadUrl);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        cancelDownload();
    }

    private void cancelDownload() {
        if (downloadTask != null && downloadTask.getStatus() != AsyncTask.Status.FINISHED) {
            downloadTask.cancel(true);
        }
        downloadTask = null;
        if (progressDialog != null && progressDialog.isShowing()) {
            progressDialog.dismiss();
        }
        progressDialog = null;
    }

    /** Location used by older builds; clean it up so it does not keep an unused APK around. */
    private File legacyUpdateFile() {
        return new File(new File(getFilesDir(), "Update"), APK_NAME);
    }

    private File publicUpdateFile() {
        return new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), APK_NAME);
    }

    private void clearDownloadedUpdate() {
        if (downloadedApkUri != null) {
            try {
                getContentResolver().delete(downloadedApkUri, null, null);
            } catch (Exception e) {
                Log.d(Config.LOGTAG, "could not remove partial update: " + e.getMessage());
            }
            downloadedApkUri = null;
        }
        if (downloadedApkFile != null) {
            if (downloadedApkFile.exists() && !downloadedApkFile.delete()) {
                Log.d(Config.LOGTAG, "could not remove partial update file");
            }
            downloadedApkFile = null;
        }
    }

    private void deletePreviousPublicUpdate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            final File stale = publicUpdateFile();
            if (stale.exists() && !stale.delete()) {
                Log.d(Config.LOGTAG, "could not remove the previous update file");
            }
            return;
        }
        try (Cursor cursor = getContentResolver().query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                new String[]{APK_NAME}, null)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    final long id = cursor.getLong(0);
                    final Uri uri = ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI, id);
                    try {
                        getContentResolver().delete(uri, null, null);
                    } catch (Exception e) {
                        Log.d(Config.LOGTAG, "could not remove previous update from Downloads: "
                                + e.getMessage());
                    }
                }
            }
        } catch (Exception e) {
            Log.d(Config.LOGTAG, "could not query previous update in Downloads: " + e.getMessage());
        }
    }

    private OutputStream openUpdateOutputStream() throws IOException {
        clearDownloadedUpdate();
        deletePreviousPublicUpdate();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            final ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, APK_NAME);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive");
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            final Uri uri = getContentResolver().insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IOException("MediaStore rejected update file");
            }
            final OutputStream output = getContentResolver().openOutputStream(uri);
            if (output == null) {
                getContentResolver().delete(uri, null, null);
                throw new IOException("could not open update file in Downloads");
            }
            downloadedApkUri = uri;
            return output;
        }
        final File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null || (!dir.exists() && !dir.mkdirs())) {
            throw new IOException("could not create Downloads directory");
        }
        final File file = new File(dir, APK_NAME);
        downloadedApkFile = file;
        return new FileOutputStream(file);
    }

    private void finishUpdateDownload() throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (downloadedApkUri == null) {
                throw new IOException("missing update uri");
            }
            final ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            getContentResolver().update(downloadedApkUri, values, null, null);
        }
    }

    /** Streams the APK into the private directory, then opens the installer. */
    private final class DownloadTask extends AsyncTask<String, Long, String> {

        private PowerManager.WakeLock wakeLock;

        @Override
        protected void onPreExecute() {
            final PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
            if (powerManager != null) {
                wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jiddy:update");
                WakeLockHelper.acquire(wakeLock);
            }
            // Drop an old private copy from a previous version of the updater.
            final File legacy = legacyUpdateFile();
            if (legacy.exists() && !legacy.delete()) {
                Log.d(Config.LOGTAG, "could not remove the old update file");
            }
        }

        @Override
        protected void onProgressUpdate(Long... values) {
            if (progressDialog == null) {
                return;
            }
            final long written = values[0];
            final long total = values.length > 1 ? values[1] : 0;
            progressDialog.setIndeterminate(total <= 0);
            if (total > 0) {
                progressDialog.setMax(1000);
                progressDialog.setProgress((int) Math.min(1000, (written * 1000 / total)));
                progressDialog.setProgressNumberFormat(
                        UIHelper.filesizeToString(written) + " / " + UIHelper.filesizeToString(total));
            } else {
                progressDialog.setProgressNumberFormat(UIHelper.filesizeToString(written));
            }
        }

        @Override
        protected String doInBackground(String... url) {
            OutputStream output = null;
            InputStream input = null;
            try {
                final HttpUrl httpUrl = HttpUrl.parse(url[0]);
                if (httpUrl == null) {
                    return "invalid url";
                }
                final Account account = xmppConnectionService == null || xmppConnectionService.getAccounts().isEmpty()
                        ? null
                        : xmppConnectionService.getAccounts().get(0);
                final OkHttpClient.Builder builder = account == null
                        ? new OkHttpClient.Builder()
                        : xmppConnectionService.getHttpConnectionManager()
                                .buildHttpClient(httpUrl, account, false).newBuilder();
                // The APK is large, so the read timeout has to cover the whole transfer.
                final OkHttpClient client = builder
                        .callTimeout(0, TimeUnit.SECONDS)
                        .build();
                final Call call = client.newCall(new Request.Builder()
                        .url(httpUrl)
                        .header("User-Agent", "Jiddy-Android")
                        .get()
                        .build());
                try (final Response response = call.execute()) {
                    if (!response.isSuccessful()) {
                        return "http " + response.code();
                    }
                    final ResponseBody body = response.body();
                    if (body == null) {
                        return "empty body";
                    }
                    final long contentLength = body.contentLength();
                    final long total = contentLength > 0 ? contentLength : size;
                    publishProgress(0L, total);
                    input = body.byteStream();
                    output = openUpdateOutputStream();
                    final byte[] buffer = new byte[8192];
                    long written = 0;
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        if (isCancelled()) {
                            return "cancelled";
                        }
                        output.write(buffer, 0, read);
                        written += read;
                        publishProgress(written, total);
                    }
                    // A truncated transfer must not be offered to the installer.
                    if (size > 0 && written != size) {
                        return "short file " + written + "/" + size;
                    }
                    output.flush();
                    output.close();
                    output = null;
                    finishUpdateDownload();
                }
                return null;
            } catch (final IOException | RuntimeException e) {
                Log.d(Config.LOGTAG, "update download failed: " + e.getMessage());
                return e.getMessage();
            } finally {
                try {
                    if (output != null) output.close();
                    if (input != null) input.close();
                } catch (final IOException ignored) {
                }
            }
        }

        @Override
        protected void onPostExecute(final String result) {
            WakeLockHelper.release(wakeLock);
            if (progressDialog != null && progressDialog.isShowing()) {
                progressDialog.dismiss();
            }
            progressDialog = null;
            downloadTask = null;
            if (result != null) {
                clearDownloadedUpdate();
                Log.d(Config.LOGTAG, "update download failed: " + result);
                if (isFinishing()) {
                    return;
                }
                ToastCompat.makeText(UpdaterActivity.this, R.string.download_failed_file_not_found, Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            if (isFinishing()) {
                return;
            }
            install();
        }

        @Override
        protected void onCancelled() {
            WakeLockHelper.release(wakeLock);
            clearDownloadedUpdate();
        }
    }

    /** Opens the downloaded APK from Downloads in the system installer. */
    private void install() {
        final Uri uri;
        if (downloadedApkUri != null) {
            uri = downloadedApkUri;
        } else if (downloadedApkFile != null && downloadedApkFile.exists()) {
            try {
                uri = FileBackend.getUriForFile(this, downloadedApkFile);
            } catch (final SecurityException e) {
                Log.d(Config.LOGTAG, "no permission to hand the update to the installer: " + e.getMessage());
                finish();
                return;
            }
        } else {
            finish();
            return;
        }
        final Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(uri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(install);
        } catch (final Exception e) {
            Log.d(Config.LOGTAG, "no installer available: " + e.getMessage());
            ToastCompat.makeText(this, R.string.no_application_found_to_open_file, Toast.LENGTH_LONG).show();
        }
        finish();
    }
}
