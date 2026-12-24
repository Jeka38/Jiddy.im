package eu.siacs.conversations.ui.util;

import android.content.Intent;

import com.google.common.base.Optional;

import static eu.siacs.conversations.ui.ConversationFragment.REQUEST_START_AUDIO_CALL;
import static eu.siacs.conversations.ui.ConversationFragment.REQUEST_START_VIDEO_CALL;


import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.ui.RtpSessionActivity;
import eu.siacs.conversations.ui.XmppActivity;
import eu.siacs.conversations.services.CallIntegrationConnectionService;
import eu.siacs.conversations.utils.PermissionUtils;
import eu.siacs.conversations.xmpp.Jid;
import eu.siacs.conversations.xmpp.jingle.AbstractJingleConnection;
import eu.siacs.conversations.xmpp.jingle.JingleConnectionManager;
import eu.siacs.conversations.xmpp.jingle.Media;
import eu.siacs.conversations.xmpp.jingle.OngoingRtpSession;
import eu.siacs.conversations.xmpp.jingle.RtpCapability;
import me.drakeet.support.toast.ToastCompat;

public class CallManager {

    public static void checkPermissionAndTriggerAudioCall(XmppActivity activity, Conversation conversation) {
        if (activity.mUseTor || conversation.getAccount().isOnion()) {
            ToastCompat.makeText(activity, R.string.disable_tor_to_make_call, ToastCompat.LENGTH_SHORT).show();
            return;
        }
        if (PermissionUtils.hasPermission(activity, PermissionUtils.rtpPermissions(false), REQUEST_START_AUDIO_CALL)) {
            triggerRtpSession(RtpSessionActivity.ACTION_MAKE_VOICE_CALL, activity, conversation);
        }
    }

    public static void checkPermissionAndTriggerVideoCall(XmppActivity activity, Conversation conversation) {
        if (activity.mUseTor || conversation.getAccount().isOnion()) {
            ToastCompat.makeText(activity, R.string.disable_tor_to_make_call, ToastCompat.LENGTH_SHORT).show();
            return;
        }
        if (PermissionUtils.hasPermission(activity, PermissionUtils.rtpPermissions(true), REQUEST_START_VIDEO_CALL)) {
            triggerRtpSession(RtpSessionActivity.ACTION_MAKE_VIDEO_CALL, activity, conversation);
        }
    }

    public static void triggerRtpSession(final String action, XmppActivity activity, Conversation conversation) {
        if (activity.xmppConnectionService == null || conversation == null || conversation.getAccount() == null) return;
        if (activity.xmppConnectionService.getJingleConnectionManager().isBusy()) {
            ToastCompat.makeText(activity, R.string.only_one_call_at_a_time, ToastCompat.LENGTH_LONG).show();
            return;
        }

        final Account account = conversation.getAccount();
        if (account.setOption(Account.OPTION_SOFT_DISABLED, false)) {
            activity.xmppConnectionService.updateAccount(account);
        }
        final Contact contact = conversation.getContact();
        if (contact == null) return;
        if (Config.USE_JINGLE_MESSAGE_INIT && RtpCapability.jmiSupport(contact)) {
            triggerRtpSession(contact.getAccount(), contact.getJid().asBareJid(), action, activity);
        } else {
            final RtpCapability.Capability capability;
            if (action.equals(RtpSessionActivity.ACTION_MAKE_VIDEO_CALL)) {
                capability = RtpCapability.Capability.VIDEO;
            } else {
                capability = RtpCapability.Capability.AUDIO;
            }
            PresenceSelector.selectFullJidForDirectRtpConnection(activity, contact, capability, fullJid -> {
                triggerRtpSession(contact.getAccount(), fullJid, action, activity);
            });
        }
    }

    private static void triggerRtpSession(final Account account, final Jid with, final String action, XmppActivity activity) {
        if (activity.xmppConnectionService == null || activity.isFinishing() || activity.isDestroyed()) return;
        CallIntegrationConnectionService.placeCall(
                activity.xmppConnectionService, account, with, RtpSessionActivity.actionToMedia(action));
    }

    public static void returnToOngoingCall(XmppActivity activity, Conversation conversation) {
        final Optional<OngoingRtpSession> ongoingRtpSession = activity.xmppConnectionService.getJingleConnectionManager().getOngoingRtpConnection(conversation.getContact());
        if (ongoingRtpSession.isPresent()) {
            final OngoingRtpSession id = ongoingRtpSession.get();
            final Intent intent = new Intent(activity, RtpSessionActivity.class);
            intent.putExtra(RtpSessionActivity.EXTRA_ACCOUNT, id.getAccount().getJid().asBareJid().toEscapedString());
            intent.putExtra(RtpSessionActivity.EXTRA_WITH, id.getWith().toEscapedString());
            intent.setAction(Intent.ACTION_VIEW);
            if (id instanceof AbstractJingleConnection) {
                intent.putExtra(RtpSessionActivity.EXTRA_SESSION_ID, id.getSessionId());
            } else if (id instanceof JingleConnectionManager.RtpSessionProposal proposal) {
                intent.putExtra(RtpSessionActivity.EXTRA_LAST_ACTION, Media.audioOnly(proposal.media)
                        ? RtpSessionActivity.ACTION_MAKE_VOICE_CALL : RtpSessionActivity.ACTION_MAKE_VIDEO_CALL);
                intent.putExtra(RtpSessionActivity.EXTRA_PROPOSED_SESSION_ID, proposal.sessionId);
            } else {
                return;
            }
            activity.startActivity(intent);
        }
    }
}
