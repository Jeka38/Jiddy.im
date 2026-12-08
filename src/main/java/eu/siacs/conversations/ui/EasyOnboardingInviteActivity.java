package eu.siacs.conversations.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.widget.Toolbar;
import androidx.databinding.DataBindingUtil;

import com.google.common.base.Strings;

import java.text.DateFormat;
import java.util.Date;

import eu.siacs.conversations.R;
import eu.siacs.conversations.databinding.ActivityEasyInviteBinding;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.services.BarcodeProvider;
import eu.siacs.conversations.utils.Invitation;
import eu.siacs.conversations.xml.Namespace;
import eu.siacs.conversations.xmpp.Jid;
import me.drakeet.support.toast.ToastCompat;

/**
 * Creates and shows a XEP-0401 account invitation ({@code urn:xmpp:invite#create-account}, 5.4):
 * the server may first ask for the account name and whether the new account should subscribe to
 * us, then returns a {@code urn:xmpp:invite#invitation} form with the XEP-0379 URI and landing URL.
 */
public class EasyOnboardingInviteActivity extends XmppActivity
        implements Invitation.OnInvitationRequested {

    private ActivityEasyInviteBinding binding;

    private Invitation invitation;

    @Override
    public void onCreate(final Bundle bundle) {
        super.onCreate(bundle);
        this.binding = DataBindingUtil.setContentView(this, R.layout.activity_easy_invite);
        setSupportActionBar((Toolbar) binding.toolbar.getRoot());
        configureActionBar(getSupportActionBar(), true);
        if (bundle != null && bundle.containsKey("invite")) {
            final Bundle savedInvite = bundle.getBundle("invite");
            this.invitation = savedInvite == null
                    ? null
                    : Invitation.fromJson(parseJson(savedInvite.getString("json")));
            if (this.invitation != null) {
                showInvite(this.invitation);
                return;
            }
        }
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(R.string.invite_to_server);
        }
        showAccountForm();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.easy_onboarding_invite, menu);
        final MenuItem share = menu.findItem(R.id.action_share);
        share.setVisible(invitation != null);
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem menuItem) {
        if (menuItem.getItemId() == R.id.action_share) {
            share();
            return true;
        }
        return super.onOptionsItemSelected(menuItem);
    }

    private void share() {
        if (invitation == null) {
            return;
        }
        final String shareText = getString(
                R.string.easy_invite_share_text,
                invitation.getDomain(),
                invitation.getShareableLink());
        final Intent sendIntent = new Intent();
        sendIntent.setAction(Intent.ACTION_SEND);
        sendIntent.putExtra(Intent.EXTRA_TEXT, shareText);
        sendIntent.setType("text/plain");
        startActivity(Intent.createChooser(sendIntent, getString(R.string.share_invite_with)));
    }

    @Override
    protected void refreshUiReal() {
        invalidateOptionsMenu();
        if (invitation != null) {
            showInvite(invitation);
        }
    }

    private void showAccountForm() {
        this.binding.inProgress.setVisibility(View.GONE);
        this.binding.invite.setVisibility(View.GONE);
        this.binding.accountForm.setVisibility(View.VISIBLE);
        this.binding.createInvite.setOnClickListener(v -> requestAccountInvitation());
    }

    private void requestAccountInvitation() {
        final Account account = getAccount();
        if (account == null) {
            return;
        }
        final Bundle options = new Bundle();
        final EditText username = binding.accountUsername;
        final String name = username.getText() == null ? "" : username.getText().toString().trim();
        if (!name.isEmpty()) {
            options.putString("username", name);
        }
        options.putBoolean("roster-subscription", binding.accountSubscribe.isChecked());
        this.binding.inProgress.setVisibility(View.VISIBLE);
        this.binding.accountForm.setVisibility(View.GONE);
        xmppConnectionService.requestInvitation(
                account, Namespace.EASY_ONBOARDING_CREATE_ACCOUNT,
                options, this);
    }

    @Override
    protected void onBackendConnected() {
        // The account invitation is only requested when the user taps "Create invitation";
        // the account is resolved lazily in requestAccountInvitation().
    }

    @Override
    public void onInvitation(final Invitation invitation) {
        this.invitation = invitation;
        runOnUiThread(() -> {
            refreshUi();
        });
    }

    @Override
    public void onInvitationFailed(final String message) {
        runOnUiThread(() -> {
            if (!Strings.isNullOrEmpty(message)) {
                ToastCompat.makeText(this, message, ToastCompat.LENGTH_LONG).show();
            }
            finish();
        });
    }

    private void showInvite(final Invitation invite) {
        this.binding.inProgress.setVisibility(View.GONE);
        this.binding.accountForm.setVisibility(View.GONE);
        this.binding.invite.setVisibility(View.VISIBLE);
        this.binding.tapToShare.setText(getString(
                R.string.tap_share_button_send_invite, invite.getDomain()));
        if (invite.hasLandingUrl()) {
            this.binding.landingUrl.setText(invite.getLandingUrl());
            this.binding.landingUrl.setVisibility(View.VISIBLE);
        } else {
            this.binding.landingUrl.setVisibility(View.GONE);
        }
        this.binding.expiry.setText(invite.getExpires() > 0
                ? getString(
                        R.string.invite_expires_on,
                        DateFormat.getDateTimeInstance(
                                DateFormat.MEDIUM, DateFormat.SHORT)
                                .format(new Date(invite.getExpires())))
                : getString(R.string.invite_does_not_expire));
        final Point size = new Point();
        getWindowManager().getDefaultDisplay().getSize(size);
        final int width = Math.min(size.x, size.y);
        final Bitmap bitmap = BarcodeProvider.create2dBarcodeBitmap(invite.getUri(), width);
        binding.qrCode.setImageBitmap(bitmap);
    }

    private Account getAccount() {
        final String accountExtra = getIntent().getStringExtra(EXTRA_ACCOUNT);
        final Jid jid = accountExtra == null ? null : Jid.ofEscaped(accountExtra);
        return jid == null || xmppConnectionService == null
                ? null
                : xmppConnectionService.findAccountByJid(jid);
    }

    @Override
    public void onSaveInstanceState(Bundle bundle) {
        super.onSaveInstanceState(bundle);
        if (invitation != null) {
            final Bundle saved = new Bundle();
            saved.putString("json", invitation.toJson().toString());
            bundle.putBundle("invite", saved);
        }
    }

    private static org.json.JSONObject parseJson(final String raw) {
        try {
            return raw == null ? null : new org.json.JSONObject(raw);
        } catch (final org.json.JSONException e) {
            return null;
        }
    }

    public static void launch(final Account account, final Activity context) {
        final Intent intent = new Intent(context, EasyOnboardingInviteActivity.class);
        intent.putExtra(EXTRA_ACCOUNT, account.getJid().asBareJid().toEscapedString());
        context.startActivity(intent);
    }
}
