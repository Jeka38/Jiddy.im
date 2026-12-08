package eu.siacs.conversations.ui.util;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.google.common.base.Strings;

import eu.siacs.conversations.R;
import eu.siacs.conversations.ui.ScanActivity;
import eu.siacs.conversations.utils.XmppUri;
import eu.siacs.conversations.xmpp.Jid;
import me.drakeet.support.toast.ToastCompat;

/**
 * Fills a JID input field of a dialog from a scanned QR code.
 *
 * <p>The scan is started from the fragment (and not from its activity) so that the result is
 * delivered to {@link Fragment#onActivityResult(int, int, Intent)} of the dialog that owns the
 * input field. The parsed value is never acted upon directly: it is only inserted into the field,
 * the user still has to confirm the dialog.
 */
public final class QrCodeScan {

    private QrCodeScan() {
    }

    /** Starts the scanner, asking for the camera permission first when necessary. */
    public static void scan(
            final Fragment fragment, final int requestCode, final int permissionRequestCode) {
        final Context context = fragment.getContext();
        if (context == null) {
            return;
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            fragment.startActivityForResult(new Intent(context, ScanActivity.class), requestCode);
        } else {
            fragment.requestPermissions(
                    new String[]{Manifest.permission.CAMERA}, permissionRequestCode);
        }
    }

    /**
     * Continues a scan that had to wait for the camera permission, or explains why it can not.
     * Must only be called for {@code permissionRequestCode}.
     */
    public static void onRequestPermissionsResult(
            final Fragment fragment,
            final int requestCode,
            final int permissionRequestCode,
            @NonNull final int[] grantResults) {
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            scan(fragment, requestCode, permissionRequestCode);
        } else if (fragment.getActivity() != null) {
            ToastCompat.makeText(
                    fragment.getActivity(),
                    R.string.qr_code_scanner_needs_access_to_camera,
                    ToastCompat.LENGTH_SHORT).show();
        }
    }

    /**
     * @return the scanned text, or {@code null} when nothing was scanned (for example because the
     * user cancelled the scan)
     */
    public static String scannedText(final Intent data) {
        if (data == null) {
            return null;
        }
        final String scanned = data.getStringExtra(ScanActivity.INTENT_EXTRA_RESULT);
        return Strings.isNullOrEmpty(scanned) ? null : scanned.trim();
    }

    /**
     * @return the JID contained in a scanned QR code, which is either an {@code xmpp:} URI, an
     * http(s) link pointing to a JID or a plain JID, or {@code null} when it does not contain one
     */
    public static Jid parseJid(final String scanned) {
        final Jid fromUri = new XmppUri(scanned).getJid();
        if (fromUri != null) {
            return fromUri;
        }
        try {
            return Jid.ofEscaped(scanned);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }
}
