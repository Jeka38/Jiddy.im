package eu.siacs.conversations.ui.adapter;

import static android.view.View.GONE;
import static android.view.View.VISIBLE;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static de.monocles.mod.Util.getReadmakerType;
import static eu.siacs.conversations.entities.Message.DELETED_MESSAGE_BODY;
import static eu.siacs.conversations.entities.Message.DELETED_MESSAGE_BODY_OLD;
import static eu.siacs.conversations.persistance.FileBackend.formatTime;
import static eu.siacs.conversations.persistance.FileBackend.safeLongToInt;
import static eu.siacs.conversations.ui.SettingsActivity.PLAY_GIF_INSIDE;
import static eu.siacs.conversations.ui.SettingsActivity.SHOW_HTTP_UPLOAD_DESCRIPTION;
import static eu.siacs.conversations.ui.SettingsActivity.SHOW_LINKS_INSIDE;
import static eu.siacs.conversations.ui.SettingsActivity.SHOW_MAPS_INSIDE;
import static eu.siacs.conversations.ui.util.MyLinkify.removeTrackingParameter;
import static eu.siacs.conversations.ui.util.MyLinkify.removeTrailingBracket;
import static eu.siacs.conversations.ui.util.MyLinkify.replaceYoutube;

import android.Manifest;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Handler;
import android.os.Looper;
import android.preference.PreferenceManager;
import android.text.Editable;
import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.DateUtils;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.LruCache;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.wefika.flowlayout.FlowLayout;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.drawable.DrawableCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.google.common.base.Strings;

import okhttp3.HttpUrl;

import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.net.URISyntaxException;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.monocles.mod.BobTransfer;
import de.monocles.mod.SwipeToQuoteLayout;
import de.monocles.mod.Util;
import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;
import eu.siacs.conversations.crypto.axolotl.FingerprintStatus;
import eu.siacs.conversations.entities.Account;
import eu.siacs.conversations.entities.Bookmark;
import eu.siacs.conversations.entities.CodeBlockSpan;
import eu.siacs.conversations.entities.Contact;
import eu.siacs.conversations.entities.ServiceDiscoveryResult;
import eu.siacs.conversations.entities.Conversation;
import eu.siacs.conversations.entities.Conversational;
import eu.siacs.conversations.entities.DownloadableFile;
import eu.siacs.conversations.entities.Message;
import eu.siacs.conversations.entities.Message.FileParams;
import eu.siacs.conversations.entities.MucOptions;
import eu.siacs.conversations.entities.Room;
import eu.siacs.conversations.entities.RtpSessionStatus;
import eu.siacs.conversations.entities.Transferable;
import eu.siacs.conversations.persistance.FileBackend;
import eu.siacs.conversations.parser.IqParser;
import eu.siacs.conversations.services.AudioPlayer;
import eu.siacs.conversations.services.AvatarService;
import eu.siacs.conversations.services.MessageArchiveService;
import eu.siacs.conversations.services.NotificationService;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.ui.ConversationFragment;
import eu.siacs.conversations.ui.ConversationsActivity;
import eu.siacs.conversations.ui.MediaViewerActivity;
import eu.siacs.conversations.ui.XmppActivity;
import eu.siacs.conversations.ui.WhiteboardActivity;
import eu.siacs.conversations.ui.text.DividerSpan;
import eu.siacs.conversations.ui.text.QuoteSpan;
import eu.siacs.conversations.ui.util.AvatarWorkerTask;
import eu.siacs.conversations.ui.util.MyLinkify;
import eu.siacs.conversations.ui.util.ReactionDetailsDialog;
import eu.siacs.conversations.ui.util.QuoteHelper;
import eu.siacs.conversations.ui.util.ShareUtil;
import eu.siacs.conversations.ui.util.StyledAttributes;
import eu.siacs.conversations.ui.util.ViewUtil;
import eu.siacs.conversations.ui.widget.ClickableMovementMethod;
import eu.siacs.conversations.ui.widget.RichLinkView;
import eu.siacs.conversations.utils.FileAccessDiagnostics;
import eu.siacs.conversations.utils.Compatibility;
import eu.siacs.conversations.utils.CryptoHelper;
import eu.siacs.conversations.utils.Emoticons;
import eu.siacs.conversations.utils.GeoHelper;
import eu.siacs.conversations.utils.LinkPreviewProbe;
import eu.siacs.conversations.utils.MessageUtils;
import eu.siacs.conversations.utils.MimeUtils;
import eu.siacs.conversations.utils.RichPreview;
import eu.siacs.conversations.utils.StylingHelper;
import eu.siacs.conversations.utils.ThemeHelper;
import eu.siacs.conversations.utils.TimeFrameUtils;
import eu.siacs.conversations.utils.UIHelper;
import eu.siacs.conversations.xml.Element;
import eu.siacs.conversations.xmpp.Jid;
import eu.siacs.conversations.xmpp.mam.MamReference;
import eu.siacs.conversations.xmpp.stanzas.IqPacket;
import io.ipfs.cid.Cid;
import me.drakeet.support.toast.ToastCompat;
import me.saket.bettermovementmethod.BetterLinkMovementMethod;


public class MessageAdapter extends ArrayAdapter<Message> {

    public static final String DATE_SEPARATOR_BODY = "DATE_SEPARATOR";
    private static final int SENT = 0;
    private static final int RECEIVED = 1;
    private static final int STATUS = 2;
    private static final int DATE_SEPARATOR = 3;
    private static final int RTP_SESSION = 4;
    private static final int WHITEBOARD = 5;
    boolean isResendable = false;

    private final XmppActivity activity;
    private final AudioPlayer audioPlayer;
    private List<String> highlightedTerm = null;
    private final DisplayMetrics metrics;
    private OnContactPictureClicked mOnContactPictureClickedListener;
    private OnContactPictureClicked mOnMessageBoxClickedListener;
    private OnContactPictureClicked mOnMessageBoxSwipedListener;
    private OnContactPictureLongClicked mOnContactPictureLongClickedListener;
    private OnInlineImageLongClicked mOnInlineImageLongClickedListener;
    private boolean mIndicateReceived = false;
    private boolean mPlayGifInside = false;
    private boolean mShowLinksInside = false;
    private boolean mShowMapsInside = false;
    private boolean mShowHttpUploadDescription = true;
    private boolean mLargeFontForMucStatus = false;
    private boolean mShowMucStatusMessages = true;
    private boolean mShowJoinLeave = false;
    private static final String QUICK_REACTION = "quick_reaction";
    private static final String QUICK_REACTION_EMOJI = "quick_reaction_emoji";
    private final boolean mForceNames;
    private final Map<String, String> mucNameCache = new HashMap<>();
    private final Map<String, List<Message>> attachmentGroups = new HashMap<>();
    private final Map<String, Message> attachmentGroupLeaders = new HashMap<>();
    private final List<Message> displayMessages = new ArrayList<>();
    private final Set<String> mucNameFetches = new HashSet<>();
    private final Set<String> mucJidCache = new HashSet<>();
    private final Set<String> mucJidFetches = new HashSet<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String readmarkervalue;
    private ConversationFragment mConversationFragment = null;
    private boolean expandable;
    private boolean expand;



    public MessageAdapter(final XmppActivity activity, final List<Message> messages, final boolean forceNames) {
        super(activity, 0, messages);
        this.activity = activity;
        this.audioPlayer = new AudioPlayer(this);
        metrics = getContext().getResources().getDisplayMetrics();
        updatePreferences();
        this.mForceNames = forceNames;
    }

    public MessageAdapter(final XmppActivity activity, final List<Message> messages) {
        this(activity, messages, false);
    }

    @Override
    public void notifyDataSetChanged() {
        rebuildAttachmentGroups();
        super.notifyDataSetChanged();
    }

    private void rebuildAttachmentGroups() {
        attachmentGroups.clear();
        attachmentGroupLeaders.clear();
        final int count = super.getCount();
        for (int i = 0; i < count; i++) {
            final Message message = super.getItem(i);
            if (message == null) {
                continue;
            }
            final String groupId = message.getAttachmentGroupId();
            if (groupId != null && message.getAttachmentGroupCount() > 1) {
                List<Message> members = attachmentGroups.get(groupId);
                if (members == null) {
                    members = new ArrayList<>();
                    attachmentGroups.put(groupId, members);
                }
                members.add(message);
            }
        }
        for (final Map.Entry<String, List<Message>> entry : attachmentGroups.entrySet()) {
            final List<Message> members = entry.getValue();
            Collections.sort(members, (a, b) -> {
                final int byIndex = Integer.compare(a.getAttachmentGroupIndex(), b.getAttachmentGroupIndex());
                return byIndex != 0 ? byIndex : a.getUuid().compareTo(b.getUuid());
            });
            if (members.size() > 1) {
                attachmentGroupLeaders.put(entry.getKey(), attachmentGroupLeader(members));
            }
        }
        displayMessages.clear();
        for (int i = 0; i < count; i++) {
            final Message message = super.getItem(i);
            if (message == null) {
                continue;
            }
            final String groupId = message.getAttachmentGroupId();
            if (groupId != null && message.getAttachmentGroupCount() > 1) {
                final List<Message> members = attachmentGroups.get(groupId);
                if (members != null && members.size() > 1
                        && message != attachmentGroupLeaders.get(groupId)) {
                    continue;
                }
            }
            displayMessages.add(message);
        }
    }

    @Override
    public int getCount() {
        return displayMessages.size();
    }

    @Override
    public Message getItem(final int position) {
        if (position < 0 || position >= displayMessages.size()) {
            return null;
        }
        return displayMessages.get(position);
    }

    public int getDisplayPosition(final Message message) {
        if (message == null) {
            return -1;
        }
        int position = displayMessages.indexOf(message);
        if (position >= 0) {
            return position;
        }
        final String groupId = message.getAttachmentGroupId();
        if (groupId != null) {
            for (int i = 0; i < displayMessages.size(); i++) {
                if (groupId.equals(displayMessages.get(i).getAttachmentGroupId())) {
                    return i;
                }
            }
        }
        return -1;
    }

    public int getDisplayPositionForUuid(final String uuid) {
        if (uuid == null) {
            return -1;
        }
        for (int i = 0; i < displayMessages.size(); i++) {
            if (uuid.equals(displayMessages.get(i).getUuid())) {
                return i;
            }
        }
        final int total = super.getCount();
        for (int i = 0; i < total; i++) {
            final Message message = super.getItem(i);
            if (message != null && uuid.equals(message.getUuid())) {
                final int position = getDisplayPosition(message);
                if (position >= 0) {
                    return position;
                }
            }
        }
        return -1;
    }

    private List<Message> attachmentGroupFor(final Message message) {
        final String groupId = message == null ? null : message.getAttachmentGroupId();
        if (groupId == null) {
            return null;
        }
        final List<Message> members = attachmentGroups.get(groupId);
        return members != null && members.size() > 1 ? members : null;
    }

    private Message attachmentGroupLeader(final List<Message> members) {
        // The caption is attached to one attachment as its body (and as the SIMS description).
        // Prefer that row so a different row with a reply/quote body cannot hide the caption.
        for (final Message member : members) {
            if (member.isGeoUri()) continue;
            final String body = member.getRawBody();
            if (body == null || body.trim().isEmpty()) continue;
            final Message.FileParams params = member.getFileParams();
            final String description = params == null ? null : params.getDescription();
            if (description != null && description.trim().equals(body.trim())) {
                return member;
            }
        }
        Message lastNonLocation = null;
        for (final Message member : members) {
            final String body = member.getRawBody();
            if (!member.isGeoUri() && body != null && !body.trim().isEmpty()) {
                return member;
            }
            if (!member.isGeoUri()) {
                lastNonLocation = member;
            }
        }
        return lastNonLocation != null ? lastNonLocation : members.get(members.size() - 1);
    }

    private static void resetClickListener(View... views) {
        for (View view : views) {
            if (view != null) view.setOnClickListener(null);
        }
    }

    /**
     * Attaches the message menu to a media preview child. A null click listener only adds the
     * long click: adding a click listener would make the preview clickable and steal taps from
     * the view underneath it.
     */
    private static void wirePreview(final View preview,
                                    final View.OnClickListener clickListener,
                                    final View.OnLongClickListener longClickListener) {
        if (preview == null) {
            return;
        }
        if (clickListener != null) {
            preview.setOnClickListener(clickListener);
        }
        if (longClickListener != null) {
            preview.setOnLongClickListener(longClickListener);
        }
    }

    /**
     * Whether a touch position inside a text view lies on a clickable span (a URL or the
     * "show more"/"show less" span of {@code ReadMoreTextView}). Mirrors the hit testing of
     * {@code LinkMovementMethod} so a span tap never opens the context menu as well.
     */
    private static boolean isTouchOnClickableSpan(final TextView textView, final float x, final float y) {
        final CharSequence text = textView.getText();
        final Layout layout = textView.getLayout();
        if (!(text instanceof Spanned) || layout == null || layout.getLineCount() == 0) {
            return false;
        }
        final int localX = (int) (x - textView.getTotalPaddingLeft() + textView.getScrollX());
        final int localY = (int) (y - textView.getTotalPaddingTop() + textView.getScrollY());
        if (localY < 0 || localY > layout.getHeight()) {
            return false;
        }
        final int line = layout.getLineForVertical(localY);
        final int offset = layout.getOffsetForHorizontal(line, localX);
        return ((Spanned) text).getSpans(offset, offset, ClickableSpan.class).length > 0;
    }

    public void flagDisableInputs() {
        activity.getWindow().setFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
    }

    public void flagEnableInputs() {
        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
    }

    public void flagScreenOn() {
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    public void flagScreenOff() {
        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    public boolean autoPauseVoice() {
        return activity.xmppConnectionService.pauseVoiceOnMoveFromEar();
    }

    public void setVolumeControl(final int stream) {
        activity.setVolumeControlStream(stream);
    }

    public void setOnContactPictureClicked(OnContactPictureClicked listener) {
        this.mOnContactPictureClickedListener = listener;
    }

    public void setOnContactPictureLongClicked(
            OnContactPictureLongClicked listener) {
        this.mOnContactPictureLongClickedListener = listener;
    }

    public void setOnInlineImageLongClicked(OnInlineImageLongClicked listener) {
        this.mOnInlineImageLongClickedListener = listener;
    }

    public void setOnMessageBoxSwiped(OnContactPictureClicked listener) {
        this.mOnMessageBoxSwipedListener = listener;
    }

    public void setOnMessageBoxClicked(OnContactPictureClicked listener) {
        this.mOnMessageBoxClickedListener = listener;
    }

    public Activity getActivity() {
        return activity;
    }

    @Override
    public int getViewTypeCount() {
        return 6;
    }

    private int getItemViewType(Message message) {
        if (message.getType() == Message.TYPE_STATUS) {
            if (DATE_SEPARATOR_BODY.equals(message.getBody())) {
                return DATE_SEPARATOR;
            } else {
                return STATUS;
            }
        } else if (message.getType() == Message.TYPE_RTP_SESSION) {
            return RTP_SESSION;
        } else if (message.getType() == Message.TYPE_WHITEBOARD) {
            return WHITEBOARD;
        } else if (message.getStatus() <= Message.STATUS_RECEIVED) {
            return RECEIVED;
        } else {
            return SENT;
        }
    }

    @Override
    public int getItemViewType(int position) {
        return this.getItemViewType(getItem(position));
    }

    /**
     * Renders the aggregated XEP-0444 reactions as small chips under a message and wires the
     * quick-reaction button. Reactions are only shown for messages the server/client can address
     * (have a stable id).
     */
    private static boolean isReactionAvailable(final Message message) {
        return message != null
                && message.getConversation() instanceof Conversation
                && !message.isReaction()
                && message.getType() != Message.TYPE_STATUS
                && message.getType() != Message.TYPE_RTP_SESSION
                && message.reactionId() != null;
    }

    private void bindReactions(final ViewHolder viewHolder, final Message message, final int type) {
        if (viewHolder.reactions == null) {
            return;
        }
        final boolean available = isReactionAvailable(message);
        if (viewHolder.reaction_button != null) {
            viewHolder.reaction_button.setVisibility(available ? View.VISIBLE : View.GONE);
            if (available) {
                viewHolder.reaction_button.setOnClickListener(v -> openReactionPicker(message));
            } else {
                viewHolder.reaction_button.setOnClickListener(null);
            }
        }
        if (!available) {
            viewHolder.reactions.setVisibility(View.GONE);
            return;
        }
        final Conversation conversation = (Conversation) message.getConversation();
        final Map<String, List<Message>> reactorsByEmoji = conversation.getReactionReactors(message);
        final Set<String> own = conversation.getOwnReactionEmojis(message);
        viewHolder.reactions.removeAllViews();
        if (reactorsByEmoji.isEmpty()) {
            viewHolder.reactions.setVisibility(View.GONE);
            return;
        }
        viewHolder.reactions.setVisibility(View.VISIBLE);
        final float density = metrics.density;
        final List<Map.Entry<String, List<Message>>> entries = new ArrayList<>(reactorsByEmoji.entrySet());
        Collections.sort(entries, (a, b) -> Integer.compare(b.getValue().size(), a.getValue().size()));
        for (final Map.Entry<String, List<Message>> entry : entries) {
            final String emoji = entry.getKey();
            final List<Message> reactors = entry.getValue();
            final boolean isOwn = own.contains(emoji);
            final LinearLayout chip = new LinearLayout(activity);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(android.view.Gravity.CENTER_VERTICAL);
            chip.setPadding((int) (6 * density), (int) (3 * density), (int) (8 * density), (int) (3 * density));

            final int avatarSize = (int) (18 * density);
            final int overlap = (int) (6 * density);
            final int maxAvatars = Math.min(2, reactors.size());
            for (int i = 0; i < maxAvatars; i++) {
                final ReactionDetailsDialog.Reactor reactor = ReactionDetailsDialog.resolve(activity, conversation, reactors.get(i));
                final eu.siacs.conversations.ui.widget.AvatarView avatar = new eu.siacs.conversations.ui.widget.AvatarView(activity);
                final LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(avatarSize, avatarSize);
                if (i > 0) {
                    ap.setMarginStart(-overlap);
                }
                ap.setMarginEnd(i == maxAvatars - 1 ? (int) (4 * density) : 0);
                avatar.setLayoutParams(ap);
                avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
                loadReactionAvatar(avatar, reactor);
                chip.addView(avatar);
            }

            final TextView label = new TextView(activity);
            final String text = reactors.size() > 1 ? emoji + " " + reactors.size() : emoji;
            label.setText(text);
            label.setTextSize(13);
            label.setIncludeFontPadding(false);
            label.setTextColor(StyledAttributes.getColor(activity, isOwn ? R.attr.colorAccent : R.attr.text_Color_Main));
            chip.addView(label);

            final android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
            background.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            background.setCornerRadius(14 * density);
            background.setColor(StyledAttributes.getColor(activity, R.attr.color_background_secondary));
            if (isOwn) {
                background.setStroke((int) Math.max(1, density), StyledAttributes.getColor(activity, R.attr.colorAccent));
            }
            chip.setBackground(background);
            final FlowLayout.LayoutParams params = new FlowLayout.LayoutParams(
                    FlowLayout.LayoutParams.WRAP_CONTENT, FlowLayout.LayoutParams.WRAP_CONTENT);
            params.setMargins(0, 0, (int) (4 * density), (int) (4 * density));
            chip.setLayoutParams(params);
            chip.setClickable(true);
            chip.setFocusable(true);
            chip.setOnClickListener(v -> toggleReaction(message, emoji));
            viewHolder.reactions.addView(chip);
        }
    }

    /**
     * Renders XEP-0439 choices as chips under the message. Per §6, quick responses are only offered
     * for the most recently received text message; actions stay available on every message that
     * carries them. Duplicate values/ids and duplicate labels are ignored (§5).
     */
    private void bindQuickResponses(final ViewHolder viewHolder, final Message message, final int position) {
        if (viewHolder.quick_responses == null) {
            return;
        }
        final List<Element> responses = message.getQuickResponses();
        final List<Element> actions = message.getQuickActions();
        viewHolder.quick_responses.removeAllViews();
        if (message.isRetracted() || message.isMessageDeleted()) {
            viewHolder.quick_responses.setVisibility(View.GONE);
            return;
        }
        final boolean showResponses = !responses.isEmpty()
                && message.getStatus() == Message.STATUS_RECEIVED
                && isLatestReceivedTextMessage(position);
        if ((!showResponses || responses.isEmpty()) && actions.isEmpty()) {
            viewHolder.quick_responses.setVisibility(View.GONE);
            return;
        }
        final Set<String> seenLabels = new HashSet<>();
        if (showResponses) {
            final Set<String> seenValues = new HashSet<>();
            for (final Element el : responses) {
                final String value = el.getAttribute("value");
                if (value == null || value.isEmpty() || !seenValues.add(value)) continue;
                final String label = quickChoiceLabel(el, value);
                if (!seenLabels.add(label)) continue;
                addQuickResponseChip(viewHolder.quick_responses, label,
                        v -> selectQuickResponse(message, value, el.getAttribute("xml:lang")));
            }
        }
        final Set<String> seenIds = new HashSet<>();
        for (final Element el : actions) {
            final String id = el.getAttribute("id");
            if (id == null || id.isEmpty() || !seenIds.add(id)) continue;
            final String label = quickChoiceLabel(el, id);
            if (!seenLabels.add(label)) continue;
            addQuickResponseChip(viewHolder.quick_responses, label,
                    v -> selectQuickAction(message, id));
        }
        viewHolder.quick_responses.setVisibility(
                viewHolder.quick_responses.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    private String quickChoiceLabel(final Element el, final String fallback) {
        final String label = el.getAttribute("label");
        return label == null || label.isEmpty() ? fallback : label;
    }

    private boolean isLatestReceivedTextMessage(final int position) {
        for (int i = position + 1; i < getCount(); i++) {
            final Message newer = getItem(i);
            if (newer == null || newer.getType() == Message.TYPE_STATUS
                    || newer.getType() == Message.TYPE_REACTION || newer.isRetracted()) {
                continue;
            }
            final String body = newer.getBody();
            if (newer.getStatus() == Message.STATUS_RECEIVED && body != null && !body.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private void addQuickResponseChip(final FlowLayout container, final String label,
                                      final View.OnClickListener listener) {
        final TextView chip = new TextView(activity);
        chip.setText(label);
        chip.setTextSize(13);
        chip.setPadding((int) (10 * metrics.density), (int) (5 * metrics.density),
                (int) (10 * metrics.density), (int) (5 * metrics.density));
        final android.graphics.drawable.GradientDrawable background =
                new android.graphics.drawable.GradientDrawable();
        background.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        background.setCornerRadius(14 * metrics.density);
        background.setColor(StyledAttributes.getColor(activity, R.attr.color_background_secondary));
        background.setStroke((int) Math.max(1, metrics.density),
                StyledAttributes.getColor(activity, R.attr.colorAccent));
        chip.setBackground(background);
        chip.setTextColor(StyledAttributes.getColor(activity, R.attr.colorAccent));
        final FlowLayout.LayoutParams params = new FlowLayout.LayoutParams(
                FlowLayout.LayoutParams.WRAP_CONTENT, FlowLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, (int) (4 * metrics.density), (int) (4 * metrics.density));
        chip.setLayoutParams(params);
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setOnClickListener(listener);
        container.addView(chip);
    }

    private void selectQuickResponse(final Message message, final String value, final String language) {
        if (mConversationFragment != null) {
            mConversationFragment.sendQuickResponse(message, value, language);
        }
    }

    private void selectQuickAction(final Message message, final String id) {
        if (mConversationFragment != null) {
            mConversationFragment.sendQuickAction(message, id);
        }
    }

    private void loadReactionAvatar(final eu.siacs.conversations.ui.widget.AvatarView imageView,
                                    final ReactionDetailsDialog.Reactor reactor) {
        if (reactor.avatarable != null) {
            AvatarWorkerTask.loadAvatar(reactor.avatarable, imageView, R.dimen.avatar_on_status_message);
            return;
        }
        final AvatarService avatarService = activity == null ? null : activity.avatarService();
        if (avatarService == null) {
            imageView.setImageDrawable(null);
            return;
        }
        final Drawable drawable = avatarService.get(reactor.name, reactor.seed,
                (int) activity.getResources().getDimension(R.dimen.avatar_on_status_message), false);
        imageView.setImageDrawable(drawable);
        imageView.setBackgroundColor(0x00000000);
    }

    private void toggleReaction(final Message message, final String emoji) {
        if (mConversationFragment != null) {
            mConversationFragment.toggleReaction(message, emoji);
        }
    }

    private String quickReactionEmoji() {
        final String fallback = activity.getString(R.string.default_quick_reaction);
        final String emoji = PreferenceManager.getDefaultSharedPreferences(activity)
                .getString(QUICK_REACTION_EMOJI, fallback);
        return emoji == null || emoji.trim().isEmpty() ? fallback : emoji;
    }

    private boolean quickReactionEnabled() {
        return PreferenceManager.getDefaultSharedPreferences(activity)
                .getBoolean(QUICK_REACTION, activity.getResources().getBoolean(R.bool.quick_reaction));
    }

    private static void cancelPendingMessageTap(final ViewHolder viewHolder) {
        if (viewHolder.pendingMessageTap != null) {
            if (viewHolder.pendingMessageTapView != null) {
                viewHolder.pendingMessageTapView.removeCallbacks(viewHolder.pendingMessageTap);
            }
            viewHolder.pendingMessageTap = null;
            viewHolder.pendingMessageTapView = null;
        }
    }

    /**
     * A single tap opens the message menu immediately as before; when a second tap arrives within
     * the double-tap timeout the pending menu is cancelled and the default reaction is toggled
     * instead. The check is done at click time so changing the setting applies to already bound rows.
     */
    private View.OnClickListener messageTapListener(final ViewHolder viewHolder,
                                                    final Message message,
                                                    final View.OnClickListener immediate) {
        if (!isReactionAvailable(message)) {
            return immediate;
        }
        return new View.OnClickListener() {
            @Override
            public void onClick(final View v) {
                if (!quickReactionEnabled()) {
                    cancelPendingMessageTap(viewHolder);
                    immediate.onClick(v);
                    return;
                }
                if (viewHolder.pendingMessageTap != null) {
                    cancelPendingMessageTap(viewHolder);
                    toggleReaction(message, quickReactionEmoji());
                    return;
                }
                viewHolder.pendingMessageTapView = v;
                viewHolder.pendingMessageTap = () -> {
                    viewHolder.pendingMessageTap = null;
                    viewHolder.pendingMessageTapView = null;
                    if (v.isAttachedToWindow() && message.getUuid().equals(viewHolder.boundUuid)) {
                        immediate.onClick(v);
                    }
                };
                v.postDelayed(viewHolder.pendingMessageTap, ViewConfiguration.getDoubleTapTimeout());
            }
        };
    }

    private void openReactionPicker(final Message message) {
        if (mConversationFragment != null) {
            mConversationFragment.openReactionPicker(message);
        }
    }

    private void displayStatus(ViewHolder viewHolder, final Message message, int type, boolean darkBackground) {
        String filesize = null;
        String info = null;
        boolean error = false;
        viewHolder.user.setText(UIHelper.getDisplayedMucCounterpart(message.getCounterpart()));
        if (viewHolder.indicatorReceived != null) {
            viewHolder.indicatorReceived.setVisibility(GONE);
        }
        if (viewHolder.edit_indicator != null) {
            if (message.edited() && message.getModerated() == null) {
                viewHolder.edit_indicator.setVisibility(View.VISIBLE);
                viewHolder.edit_indicator.setImageResource(darkBackground ? R.drawable.ic_mode_edit_white_18dp : R.drawable.ic_mode_edit_black_18dp);
                viewHolder.edit_indicator.setAlpha(darkBackground ? 0.7f : 0.57f);
            } else {
                viewHolder.edit_indicator.setVisibility(GONE);
            }
        }
        if (viewHolder.retract_indicator != null) {
            if (message.getRetractId() != null) {
                viewHolder.retract_indicator.setVisibility(View.VISIBLE);
                viewHolder.retract_indicator.setImageResource(darkBackground ? R.drawable.ic_delete_white_18dp : R.drawable.ic_delete_black_18dp);
                viewHolder.retract_indicator.setAlpha(darkBackground ? 0.7f : 0.57f);
            } else {
                viewHolder.retract_indicator.setVisibility(GONE);
            }
        }
        final Transferable transferable = message.getTransferable();
        boolean multiReceived = message.getConversation().getMode() == Conversation.MODE_MULTI
                && message.getMergedStatus() <= Message.STATUS_RECEIVED;
        boolean singleReceived = message.getConversation().getMode() == Conversation.MODE_SINGLE
                && message.getMergedStatus() <= Message.STATUS_RECEIVED;
        if (message.isFileOrImage() || transferable != null || MessageUtils.unInitiatedButKnownSize(message)) {
            FileParams params = message.getFileParams();
            filesize = params.size != null ? UIHelper.filesizeToString(params.size) : null;
            if (transferable != null && (transferable.getStatus() == Transferable.STATUS_FAILED || transferable.getStatus() == Transferable.STATUS_CANCELLED)) {
                error = true;
            }
        }
        switch (message.getMergedStatus()) {
            case Message.STATUS_WAITING:
                info = getContext().getString(R.string.waiting);
                break;
            case Message.STATUS_UNSEND:
                if (transferable != null) {
                    info = getContext().getString(R.string.sending);
                    showProgress(viewHolder, transferable, message);
                } else {
                    info = getContext().getString(R.string.sending);
                }
                break;
            case Message.STATUS_OFFERED:
                info = getContext().getString(R.string.offering);
                break;
            case Message.STATUS_SEND_RECEIVED:
                if (mIndicateReceived) {
                    if (viewHolder.indicatorReceived != null) {
                        viewHolder.indicatorReceived.setVisibility(View.VISIBLE);
                        viewHolder.indicatorReceived.setImageResource(getReadmakerType(darkBackground, readmarkervalue, Util.ReadmarkerType.RECEIVED));
                        viewHolder.indicatorReceived.setAlpha(darkBackground ? 0.7f : 0.57f);
                    }
                } else {
                    viewHolder.indicatorReceived.setVisibility(GONE);
                }
                break;
            case Message.STATUS_SEND_DISPLAYED:
                if (mIndicateReceived) {
                    if (viewHolder.indicatorReceived != null) {
                        viewHolder.indicatorReceived.setVisibility(View.VISIBLE);
                        viewHolder.indicatorReceived.setImageResource(getReadmakerType(darkBackground, readmarkervalue, Util.ReadmarkerType.DISPLAYED));
                        viewHolder.indicatorReceived.setAlpha(darkBackground ? 0.7f : 0.57f);
                    }
                } else {
                    viewHolder.indicatorReceived.setVisibility(GONE);
                }
                break;
            case Message.STATUS_SEND_FAILED:
                DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
                if (isResendable && file.exists() || message.getResendCount() < activity.xmppConnectionService.maxResendTime()) {
                    info = getContext().getString(R.string.send_failed_resend);
                } else {
                    final String errorMessage = message.getErrorMessage();
                    if (Message.ERROR_MESSAGE_CANCELLED.equals(errorMessage)) {
                        info = getContext().getString(R.string.cancelled);
                    } else {
                        if (errorMessage != null) {
                            final String[] errorParts = errorMessage.split("\\u001f", 2);
                            if (errorParts.length == 2) {
                                switch (errorParts[0]) {
                                    case "file-too-large":
                                        info = getContext().getString(R.string.file_too_large);
                                        break;
                                    default:
                                        info = getContext().getString(R.string.send_failed);
                                        break;
                                }
                            } else {
                                info = getContext().getString(R.string.send_failed);
                            }
                        } else {
                            info = getContext().getString(R.string.send_failed);
                        }
                    }
                }
                error = true;
                break;
            default:
                if (mForceNames || multiReceived || (message.getTrueCounterpart() != null && message.getContact() != null)) {
                    final int shadowSize = 10;
                    viewHolder.username.setVisibility(View.VISIBLE);
                    viewHolder.username.setText(UIHelper.getColoredUsername(activity.xmppConnectionService, message));
                } else if (singleReceived) {
                    viewHolder.username.setVisibility(GONE);
                }
                break;
        }
        if (error && type == SENT) {
            if (darkBackground) {
                viewHolder.time.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Caption_Warning_OnDark);
            } else {
                viewHolder.time.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Caption_Warning);
            }
            DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
            if (error==false && file.exists()) {    //TODO: Improve this quick fix
                if (activity.xmppConnectionService.mHttpConnectionManager.getAutoAcceptFileSize() >= message.getFileParams().size && (transferable != null && transferable.getStatus() == Transferable.STATUS_FAILED)) {
                    isResendable = true;
                    viewHolder.resend_button.setVisibility(GONE);
                } else {
                    isResendable = false;
                    viewHolder.resend_button.setVisibility(GONE);
                    /*
                    viewHolder.resend_button.setVisibility(View.VISIBLE);
                    viewHolder.resend_button.setText(R.string.send_again);
                    viewHolder.resend_button.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_resend_grey600_48dp, 0, 0, 0);
                    viewHolder.resend_button.setOnClickListener(v -> mConversationFragment.resendMessage(message));
                    */
                }
            } else {
                isResendable = false;
                viewHolder.resend_button.setVisibility(GONE);
            }
        } else {
            if (darkBackground) {
                viewHolder.time.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Caption_OnDark);
            } else {
                viewHolder.time.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Caption);
            }
            viewHolder.time.setTextColor(ThemeHelper.getMessageTextColor(getContext(), darkBackground, false));
        }
        if (!error && type == SENT) {
            viewHolder.resend_button.setVisibility(GONE);
        }
        if (message.getEncryption() == Message.ENCRYPTION_NONE) {
            viewHolder.indicator.setVisibility(GONE);
        } else {
            boolean verified = false;
            if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL && message.getConversation().getAccount() != null) {
                final FingerprintStatus status = message.getConversation().getAccount().getAxolotlService().getFingerprintTrust(message.getFingerprint());
                if (status != null && status.isVerified()) {
                    verified = true;
                }
            }
            if (verified) {
                viewHolder.indicator.setImageResource(darkBackground ? R.drawable.ic_verified_user_white_18dp : R.drawable.ic_verified_user_black_18dp);
            } else {
                viewHolder.indicator.setImageResource(darkBackground ? R.drawable.ic_lock_white_18dp : R.drawable.ic_lock_black_18dp);
            }
            if (darkBackground) {
                viewHolder.indicator.setAlpha(0.7f);
            } else {
                viewHolder.indicator.setAlpha(0.57f);
            }
            viewHolder.indicator.setVisibility(View.VISIBLE);
        }

        final String formattedTime = UIHelper.readableTimeDifferenceFull(getContext(), message.getMergedTimeSent());
        final String bodyLanguage = message.getBodyLanguage();
        final String bodyLanguageInfo = bodyLanguage == null ? "" : String.format(" \u00B7 %s", bodyLanguage.toUpperCase(Locale.US));
        if (message.getStatus() <= Message.STATUS_RECEIVED) {
            if ((filesize != null) && (info != null)) {
                viewHolder.time.setText(formattedTime + " \u00B7 " + filesize + " \u00B7 " + info + bodyLanguageInfo);
            } else if ((filesize == null) && (info != null)) {
                viewHolder.time.setText(formattedTime + " \u00B7 " + info + bodyLanguageInfo);
            } else if ((filesize != null) && (info == null)) {
                viewHolder.time.setText(formattedTime + " \u00B7 " + filesize + bodyLanguageInfo);
            } else {
                viewHolder.time.setText(formattedTime + bodyLanguageInfo);
            }
        } else {
            if ((filesize != null) && (info != null)) {
                viewHolder.time.setText(filesize + " \u00B7 " + info + bodyLanguageInfo);
            } else if ((filesize == null) && (info != null)) {
                if (error) {
                    viewHolder.time.setText(info + " \u00B7 " + formattedTime + bodyLanguageInfo);
                } else {
                    viewHolder.time.setText(info);
                }
            } else if ((filesize != null) && (info == null)) {
                viewHolder.time.setText(filesize + " \u00B7 " + formattedTime + bodyLanguageInfo);
            } else {
                viewHolder.time.setText(formattedTime + bodyLanguageInfo);
            }
        }
    }

    private void displayInfoMessage(ViewHolder viewHolder, CharSequence text, boolean darkBackground, Message message) {
        viewHolder.download_button.setVisibility(GONE);
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.messageBody.setVisibility(View.VISIBLE);
        if (activity.xmppConnectionService != null && mLargeFontForMucStatus && message.getType() == Message.TYPE_STATUS && message.getConversation().getMode() == Conversation.MODE_MULTI) {
            SpannableStringBuilder builder = new SpannableStringBuilder(text);
            builder.setSpan(new RelativeSizeSpan(1.5f), 0, builder.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            viewHolder.messageBody.setText(builder);
        } else {
            viewHolder.messageBody.setText(text);
        }
        showProgress(viewHolder, message.getTransferable(), message);
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_Secondary_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_Secondary);
        }
        viewHolder.messageBody.setTextIsSelectable(false);
    }

    private void showProgress(final ViewHolder viewHolder, final Transferable transferable, final Message message) {
        if (transferable != null) {
            if (message.fileIsTransferring()) {
                viewHolder.transfer.setVisibility(View.VISIBLE);
                viewHolder.progressBar.setProgress(transferable.getProgress());
                Drawable icon = activity.getResources().getDrawable(R.drawable.ic_cancel_black_24dp);
                Drawable drawable = DrawableCompat.wrap(icon);
                DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
                viewHolder.cancel_transfer.setImageDrawable(drawable);
                viewHolder.cancel_transfer.setEnabled(true);
                viewHolder.cancel_transfer.setOnClickListener(v -> {
                    try {
                        if (activity instanceof ConversationsActivity) {
                            ConversationFragment conversationFragment = ConversationFragment.get(activity);
                            if (conversationFragment != null) {
                                activity.invalidateOptionsMenu();
                                conversationFragment.cancelTransmission(message);
                            }
                        }
                    } catch (Exception e) {
                        viewHolder.cancel_transfer.setEnabled(false);
                        e.printStackTrace();
                    }
                });
            } else {
                viewHolder.transfer.setVisibility(GONE);
            }
        } else {
            viewHolder.transfer.setVisibility(GONE);
        }
    }

    private void displayEmojiMessage(final ViewHolder viewHolder, final SpannableStringBuilder body, final boolean darkBackground) {
        viewHolder.download_button.setVisibility(GONE);
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.messageBody.setVisibility(View.VISIBLE);
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_Emoji_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_Emoji);
        }
        ImageSpan[] imageSpans = body.getSpans(0, body.length(), ImageSpan.class);
        float size = imageSpans.length == 1 || Emoticons.isEmoji(body.toString()) ? 5.0f : 3.0f;
        body.setSpan(new RelativeSizeSpan(size), 0, body.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
        viewHolder.messageBody.setText(body);
    }

    private void displayXmppMessage(final ViewHolder viewHolder, final String rawBody, final Account account) {
        // Keep the original case: the JID is only case-insensitive in its local/domain part, and
        // the button must not visibly change a password or nick that happens to follow it.
        final String body = rawBody.trim();
        final String lower = body.toLowerCase(Locale.ROOT);
        boolean group;
        String contact;
        if (lower.startsWith("xmpp:")) {
            final String fragment = body.split(":", 2)[1];
            try {
                group = ((fragment.split("\\?")[1]) != null && (fragment.split("\\?")[1]).length() > 0 && (fragment.split("\\?")[1]).equalsIgnoreCase("join"));
            } catch (Exception e) {
                group = false;
            }
            contact = fragment.split("\\?")[0];
        } else {
            group = false;
            contact = body;
            try {
                if (mucJidCache.contains(contact) || account.getBookmark(Jid.of(contact)) != null) {
                    group = true;
                }
            } catch (IllegalArgumentException e) {
                // jid could not be parsed
            }
        }
        final boolean[] longPressUsed = {false};
        final String buttonText;
        if (group) {
            Bookmark bookmark = null;
            try {
                bookmark = account.getBookmark(Jid.of(contact));
            } catch (IllegalArgumentException e) {
                // jid could not be parsed
            }
            final String cached = mucNameCache.get(contact);
            final String name;
            if (cached != null) {
                name = cached;
            } else if (bookmark != null) {
                name = bookmark.getDisplayName();
            } else {
                name = null;
            }
            String displayName = name;
            if (displayName == null || displayName.trim().isEmpty() || displayName.contains("@")) {
                displayName = contact.contains("@") ? contact.split("@")[0] : contact;
            }
            if (displayName.length() > 10) {
                displayName = displayName.substring(0, 10) + "…";
            }
            buttonText = activity.getString(R.string.join_conference) + " " + displayName;
            fetchMucName(account, contact);
        } else {
            buttonText = activity.getString(R.string.add_to_contact_list) + " (" + contact + ")";
        }
        viewHolder.audioPlayer.setVisibility(GONE);
        viewHolder.download_button.setVisibility(View.VISIBLE);
        viewHolder.download_button.setText(buttonText);
        viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null);
        final String uri;
        if (body.startsWith("xmpp:")) {
            uri = body;
        } else if (group) {
            uri = "xmpp:" + contact + "?join";
        } else {
            uri = "xmpp:" + contact;
        }
        viewHolder.download_button.setOnClickListener(v -> {
            if (longPressUsed[0]) {
                longPressUsed[0] = false;
                return;
            }
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW);
                intent.setData(Uri.parse(uri));
                activity.startActivity(intent);
                activity.overridePendingTransition(R.animator.fade_in, R.animator.fade_out);
            } catch (Exception e) {
                ToastCompat.makeText(activity, R.string.no_application_found_to_view_contact, ToastCompat.LENGTH_LONG).show();
            }
        });
        final View anchor = viewHolder.download_button;
        final Runnable existingRunnable = (Runnable) anchor.getTag();
        if (existingRunnable != null) {
            handler.removeCallbacks(existingRunnable);
        }
        final Runnable longPressRunnable = () -> {
            if (!anchor.isAttachedToWindow()) {
                return;
            }
            longPressUsed[0] = true;
            showLongPressMenu(account, contact, anchor);
        };
        anchor.setTag(longPressRunnable);
        final float[] downXY = new float[2];
        final int touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
        anchor.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downXY[0] = event.getRawX();
                    downXY[1] = event.getRawY();
                    handler.postDelayed(longPressRunnable, 200);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(event.getRawX() - downXY[0]) > touchSlop
                            || Math.abs(event.getRawY() - downXY[1]) > touchSlop) {
                        handler.removeCallbacks(longPressRunnable);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(longPressRunnable);
                    break;
            }
            return false;
        });
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.messageBody.setVisibility(GONE);
    }

    private void showLongPressMenu(final Account account, final String contact, final View anchor) {
        try {
            final Jid longPressJid = Jid.of(contact);
            final PopupMenu popupMenu = new PopupMenu(activity, anchor);
            popupMenu.getMenu().add(0, 1, 0, R.string.copy_jid);
            popupMenu.getMenu().add(0, 2, 0, R.string.vcard_view);
            popupMenu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) {
                    final ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(ClipData.newPlainText("JID", longPressJid.toEscapedString()));
                    ToastCompat.makeText(activity, R.string.jabber_id_copied_to_clipboard, ToastCompat.LENGTH_SHORT).show();
                    return true;
                } else if (item.getItemId() == 2) {
                    final Contact longPressContact = account.getRoster().getContact(longPressJid.asBareJid());
                    activity.switchToContactDetails(longPressContact);
                    return true;
                }
                return false;
            });
            popupMenu.show();
        } catch (Exception e) {
            // ignore
        }
    }

    private boolean isMucLink(final Message message, final Account account) {
        if (message.isGeoUri()) {
            return false;
        }
        if (message.isXmppUri()) {
            return true;
        }
        final String body = message.getBody().trim();
        // A bare JID only gets a button when it is the whole message. `name@server.com pass`
        // (e.g. credentials) must stay plain text: the button would otherwise show the password.
        if (body.isEmpty() || body.chars().anyMatch(Character::isWhitespace)) {
            return false;
        }
        if (body.contains("://")) {
            return false;
        }
        final Jid jid;
        try {
            jid = Jid.of(body);
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (jid == null || jid.getLocal() == null) {
            return false;
        }
        fetchMucJidInfo(account, body);
        return true;
    }

    private void fetchMucJidInfo(final Account account, final String body) {
        if (mucJidCache.contains(body) || mucJidFetches.contains(body)) {
            return;
        }
        final Jid jid;
        try {
            jid = Jid.of(body);
        } catch (IllegalArgumentException e) {
            return;
        }
        mucJidFetches.add(body);
        final IqPacket request = activity.xmppConnectionService.getIqGenerator().queryDiscoInfo(jid);
        activity.xmppConnectionService.sendIqPacket(account, request, (a, response) -> {
            mucJidFetches.remove(body);
            if (response.getType() == IqPacket.TYPE.RESULT) {
                final ServiceDiscoveryResult result = new ServiceDiscoveryResult(response);
                if (result.hasIdentity("conference", "text")) {
                    mucJidCache.add(body);
                    activity.runOnUiThread(MessageAdapter.this::notifyDataSetChanged);
                }
            }
        });
    }

    private void fetchMucName(final Account account, final String room) {
        if (mucNameCache.containsKey(room) || mucNameFetches.contains(room)) {
            return;
        }
        final Jid roomJid;
        try {
            roomJid = Jid.of(room);
        } catch (IllegalArgumentException e) {
            return;
        }
        mucNameFetches.add(room);
        final IqPacket request = activity.xmppConnectionService.getIqGenerator().queryDiscoInfo(roomJid);
        activity.xmppConnectionService.sendIqPacket(account, request, (a, response) -> {
            mucNameFetches.remove(room);
            if (response.getType() == IqPacket.TYPE.RESULT) {
                final Room roomInfo = IqParser.parseRoom(response);
                final String name = roomInfo == null ? null : roomInfo.getName();
                if (name != null && !name.trim().isEmpty() && !mucNameCache.containsKey(room)) {
                    mucNameCache.put(room, name.trim());
                    activity.runOnUiThread(MessageAdapter.this::notifyDataSetChanged);
                }
            }
        });
    }

    private void applyQuoteSpan(
            final TextView textView,
            Editable body,
            int start,
            int end,
            boolean darkBackground,
            final boolean makeEdits,
            final int depth) {
        if (end <= start) {
            return;
        }
        if (makeEdits && start > 1 && !"\n\n".equals(body.subSequence(start - 2, start).toString())) {
            body.insert(start++, "\n");
            body.setSpan(
                    new DividerSpan(false), start - 2, start, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            end++;
        }
        if (makeEdits && end < body.length() - 1 && !"\n\n".equals(body.subSequence(end, end + 2).toString())) {
            body.insert(end, "\n");
            body.setSpan(
                    new DividerSpan(false),
                    end,
                    end + ("\n".equals(body.subSequence(end + 1, end + 2).toString()) ? 2 : 1),
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            );
        }
        final DisplayMetrics metrics = getContext().getResources().getDisplayMetrics();
        body.setSpan(new QuoteSpan(StyledAttributes.getColor(activity, R.attr.colorAccent), metrics, depth),
                start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    public boolean handleTextQuotes(final TextView textView, final Editable body) {
        return handleTextQuotes(textView, body, true);
    }

    public boolean handleTextQuotes(final TextView textView, final Editable body, final boolean deleteMarkers) {
        boolean darkBackground = activity.isDarkTheme();
        return handleTextQuotes(textView, body, darkBackground, deleteMarkers);
    }
    /**
     * Applies one depth-aware QuoteSpan to each group of lines starting with {@code >} or {@code »}.
     * Nested markers (e.g. {@code >>}) increase the span's depth, so the preview shows the same
     * card-in-card rendering as the message body.
     */
    public boolean handleTextQuotes(
            final TextView textView,
            final Editable body,
            final boolean darkBackground,
            final boolean deleteMarkers) {
        if (!QuoteHelper.bodyContainsQuoteStart(body)) {
            QuoteSpan.attach(body, activity);
            return false;
        }
        boolean startsWithQuote = false;
        char previous = '\n';
        int lineStart = -1;
        int lineTextStart = -1;
        int quoteStart = -1;
        int blockDepth = 0;
        int skipped = 0;
        for (int i = 0; i <= body.length(); i++) {
            if (!deleteMarkers && QuoteHelper.isRelativeSizeSpanned(body, i)) {
                skipped++;
                continue;
            }
            char current = body.length() > i ? body.charAt(i) : '\n';
            if (lineStart == -1) {
                if (previous == '\n') {
                    if (i < body.length() && QuoteHelper.isPositionQuoteStart(body, i)) {
                        lineStart = i;
                        if (quoteStart < 0) quoteStart = i - skipped;
                        if (i == 0) startsWithQuote = true;
                    } else if (quoteStart >= 0) {
                        applyQuoteSpan(textView, body, quoteStart, i - 1, darkBackground,
                                deleteMarkers, blockDepth);
                        quoteStart = -1;
                        blockDepth = 0;
                    }
                }
            } else {
                if (lineTextStart == -1
                        && current != ' '
                        && current != '\t'
                        && current != QuoteHelper.QUOTE_CHAR
                        && current != QuoteHelper.QUOTE_ALT_CHAR) {
                    lineTextStart = i;
                }
                if (current == '\n') {
                    final int markerEnd = lineTextStart < 0 ? i : lineTextStart;
                    blockDepth = Math.max(blockDepth, quoteMarkerCount(body, lineStart, markerEnd));
                    if (deleteMarkers && markerEnd > lineStart) {
                        final int removed = markerEnd - lineStart;
                        body.delete(lineStart, markerEnd);
                        i -= removed;
                        if (i == lineStart) {
                            // Avoid empty lines because a span over an empty line can be hidden.
                            body.insert(i++, " ");
                        }
                    }
                    lineStart = -1;
                    lineTextStart = -1;
                }
            }
            previous = current;
            skipped = 0;
        }
        if (quoteStart >= 0) {
            applyQuoteSpan(textView, body, quoteStart, body.length(), darkBackground,
                    deleteMarkers, blockDepth);
        }
        QuoteSpan.attach(body, activity);
        return startsWithQuote;
    }

    private static int quoteMarkerCount(final CharSequence body, final int start, final int end) {
        int count = 0;
        for (int i = start; i < end; i++) {
            final char c = body.charAt(i);
            if (c == QuoteHelper.QUOTE_CHAR) {
                count++;
            } else if (c == QuoteHelper.QUOTE_ALT_CHAR) {
                count = Math.max(count, 1);
            }
        }
        return count == 0 ? 0 : Math.min(count, Config.QUOTE_MAX_DEPTH);
    }

    private SpannableStringBuilder getSpannableBody(final Message message) {
        if (message.hasRetractedBody() || message.hasDeletedBody()) {
            // Show the localized placeholder instead of the internal marker body (and include the
            // exact retraction time for a XEP-0424 retraction).
            final String text = message.hasRetractedBody()
                    ? activity.getString(R.string.message_retracted, UIHelper.retractionTime(activity, message))
                    : activity.getString(R.string.message_deleted);
            return new SpannableStringBuilder(text);
        }
        Drawable fallbackImg = ResourcesCompat.getDrawable(activity.getResources(), activity.getThemeResource(R.attr.ic_attach_photo, R.drawable.ic_attach_photo), null);
        SpannableStringBuilder spannable = replaceYoutube(activity.getApplicationContext(), message.getMergedBody((cid) -> {
            try {
                DownloadableFile f = activity.xmppConnectionService.getFileForCid(cid);
                if (f == null || !f.canRead()) {
                    if (!message.trusted() && !message.getConversation().canInferPresence()) return null;

                    try {
                        new BobTransfer(BobTransfer.uri(cid), message.getConversation().getAccount(), message.getCounterpart(), activity.xmppConnectionService).start();
                    } catch (final NoSuchAlgorithmException | URISyntaxException e) { }
                    return null;
                }

                Drawable d = activity.xmppConnectionService.getFileBackend().getThumbnail(f, activity.getResources(), (int) (metrics.density * 288), true);
                if (d == null) {
                    new ThumbnailTask().execute(f);
                }
                return d;
            } catch (final IOException e) {
                return null;
            }
        }, fallbackImg));
        if (activity.xmppConnectionService != null && activity.xmppConnectionService.getBooleanPreference("enable_smiles", R.bool.enable_smiles)) {
            spannable = UIHelper.replaceEmojisWithSmiles(activity, spannable, activity.xmppConnectionService.emojiSearch());
        }
        // A code block draws a footer "Copy code" button; its tap handler needs a Context, which the
        // entity layer does not have (see CodeBlockSpan.attach).
        CodeBlockSpan.attach(spannable, activity);
        QuoteSpan.attach(spannable, activity);
        return spannable;
    }

    private void displayTextMessage(final ViewHolder viewHolder,
                                    final Message message, boolean darkBackground, int type) {
        viewHolder.download_button.setVisibility(View.GONE);
        viewHolder.richlinkview.setVisibility(View.GONE);
        viewHolder.transfer.setVisibility(View.GONE);
        viewHolder.audioPlayer.setVisibility(View.GONE);
        viewHolder.codeBody.setVisibility(View.GONE);
        viewHolder.messageBody.setVisibility(View.GONE);
        viewHolder.images.setVisibility(View.GONE);
        // Hiding the container is not enough: the ImageView still holds the bitmap (and the Glide
        // target) of whatever message used this recycled row before. A video link draws no bitmap of
        // its own, so without this the previous picture showed through under the play badge.
        clearPreviewImage(viewHolder);
        if (viewHolder.play_button != null) {
            // The play badge keeps the click of the message that last used this row, and the check in
            // getView relies on that click meaning "this row is a video link right now". Drop it here
            // so a recycled row cannot inherit a stale action; the branches below reinstall their own.
            viewHolder.play_button.setOnClickListener(null);
        }
        if (viewHolder.mediaduration != null) {
            // A recycled row may still carry the runtime of a previous video message.
            viewHolder.mediaduration.setVisibility(View.GONE);
        }

        viewHolder.messageBody.setMinWidth(0);
        viewHolder.messageBody.setMaxWidth(Integer.MAX_VALUE);
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1);
        }
        viewHolder.messageBody.setHighlightColor(darkBackground ? type == SENT ?
                StyledAttributes.getColor(activity, R.attr.colorAccent) :
                StyledAttributes.getColor(activity, R.attr.colorAccent) :
                StyledAttributes.getColor(activity, R.attr.colorAccent));
        viewHolder.messageBody.setTypeface(null, Typeface.NORMAL);

        if (message.getBody() != null && !message.getBody().equals("")) {
            viewHolder.messageBody.setTextIsSelectable(false);
            viewHolder.messageBody.setVisibility(View.VISIBLE);

            String trimmedBody = message.getBody().trim();
            SpannableStringBuilder body = getSpannableBody(message);
            final List<ImageLink> imageLinks = mShowLinksInside && message.isTypeText() && viewHolder.imageLinks != null
                    && !message.treatAsDownloadable() ? findImageLinks(body, message, viewHolder) : Collections.emptyList();
            // The whole automatic link/media preview hangs off show_links_inside: with it off nothing
            // is classified, nothing is fetched and no card is drawn, so a chat with the option
            // disabled makes no request for a pasted link at all.
            String resolvedImageUrl = null;
            String resolvedVideoUrl = null;
            // How the first link in the body was classified, or null while that is still unknown.
            LinkPreviewProbe.Kind linkKind = null;
            if (mShowLinksInside && imageLinks.isEmpty()) {
                resolvedImageUrl = extractFirstMediaUrl(trimmedBody, LinkPreviewProbe.Kind.IMAGE);
                resolvedVideoUrl = resolvedImageUrl == null ? extractFirstMediaUrl(trimmedBody, LinkPreviewProbe.Kind.VIDEO) : null;
                final String firstUrl = extractFirstUrl(trimmedBody);
                if (firstUrl != null) {
                    linkKind = LinkPreviewProbe.cached(firstUrl);
                    // Images embedded in prose are handled by displayImageLinks. Keep the existing
                    // single-media view for standalone links and video thumbnails.
                    final boolean bodyIsMostlyTheLink = firstUrl.length() * 100 >= trimmedBody.length() * 60;
                    if (resolvedImageUrl == null && resolvedVideoUrl == null && bodyIsMostlyTheLink) {
                        if (linkKind == LinkPreviewProbe.Kind.IMAGE) {
                            resolvedImageUrl = firstUrl;
                        } else if (linkKind == LinkPreviewProbe.Kind.VIDEO) {
                            resolvedVideoUrl = firstUrl;
                        }
                    }
                    if (linkKind == null) {
                        // Unknown: one cached HEAD decides. The rebind it schedules lands either on the
                        // inline preview or on the metadata card, whichever the answer calls for.
                        probeLinkForPreview(message, viewHolder, firstUrl);
                    }
                }
            }
            final String imageUrl = resolvedImageUrl;
            final boolean previewIsVideo = resolvedVideoUrl != null;

            if (imageUrl != null || previewIsVideo) {
                final String previewUrl = imageUrl != null ? imageUrl : resolvedVideoUrl;
                viewHolder.images.setVisibility(View.VISIBLE);
                viewHolder.image.setVisibility(View.VISIBLE);
                if (viewHolder.play_button != null) {
                    viewHolder.play_button.setVisibility(previewIsVideo ? View.VISIBLE : View.GONE);
                }
                final float targetSize = activity.getResources().getDimension(R.dimen.image_preview_width);
                if (previewIsVideo) {
                    // A remote video has no frame Glide can decode (its video decoder only takes local
                    // sources), but MediaMetadataRetriever accepts an http(s) source. The first frame
                    // is fetched once and cached with its own size, so a rebind draws it straight away
                    // instead of flashing the 16:9 placeholder and then jumping to the real aspect.
                    final Bitmap frame = cachedVideoFrame(previewUrl);
                    if (frame != null) {
                        viewHolder.image.setBackgroundColor(0x00000000);
                        viewHolder.image.setImageBitmap(frame);
                        applyPreviewLayout(viewHolder, frame.getWidth(), frame.getHeight());
                    } else {
                        viewHolder.image.setBackgroundColor(0x22000000);
                        viewHolder.image.setImageDrawable(null);
                        applyPreviewLayout(viewHolder, (int) targetSize, Math.round(targetSize * 9f / 16f));
                        loadRemoteVideoThumbnail(viewHolder, previewUrl);
                    }
                } else {
                    viewHolder.image.setBackgroundColor(0x00000000);
                    viewHolder.image.setImageDrawable(null);
                    Glide.with(activity)
                            .load(previewUrl)
                            .override((int) targetSize)
                            .centerInside()
                            .listener(new RequestListener<Drawable>() {
                                @Override
                                public boolean onLoadFailed(@Nullable GlideException e, Object model, Target<Drawable> target, boolean isFirstResource) {
                                    viewHolder.images.setVisibility(View.GONE);
                                    return false;
                                }

                                @Override
                                public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                                    viewHolder.images.setVisibility(View.VISIBLE);
                                    viewHolder.image.setVisibility(View.VISIBLE);
                                    applyPreviewLayout(viewHolder, resource.getIntrinsicWidth(), resource.getIntrinsicHeight());
                                    return false;
                                }
                            })
                            .into(viewHolder.image);
                }

                final String previewMimeHint = previewIsVideo ? "video/*" : "image/*";
                final Runnable openPreview = () -> ViewUtil.view(activity, Uri.parse(previewUrl), previewMimeHint);
                viewHolder.image.setOnClickListener(v -> openPreview.run());
                if (viewHolder.play_button != null) {
                    wirePreview(viewHolder.play_button, v -> openPreview.run(), null);
                }
            } else if (linkKind == LinkPreviewProbe.Kind.OTHER) {
                // No inline image/video preview, and the link is known not to be media, so an ordinary
                // web page can get the metadata card when the user enabled it. The two are mutually
                // exclusive: the card hides the images container. While the kind is still unknown (a
                // probe is in flight) the card is deferred to the rebind that probe schedules — firing
                // it now would make Jsoup download a file that is about to become an image preview.
                displayRichLinkMessage(viewHolder, message, darkBackground);
            } else {
                viewHolder.richlinkview.setVisibility(GONE);
            }

            final int meCommandIndex = message.getMeCommandIndex();
            final boolean hasMeCommand = meCommandIndex >= 0;
            final SpannableString nick = UIHelper.getColoredUsername(activity.xmppConnectionService, message);

            // Форматирование /me (в т.ч. когда команда идёт после цитаты). Заменяем команду и
            // вешаем стиль ДО обработки цитат, чтобы исходная позиция оставалась валидной;
            // span стиля отследит последующие правки цитатного блока, стиль не заденет цитату.
            // Индекс считается по сырому телу, а body получен из getSpannableBody(), где могли
            // быть вырезаны fallback-элементы, поэтому команда может выйти за пределы строки.
            if (hasMeCommand && meCommandIndex + Message.ME_COMMAND.length() <= body.length()) {
                body = body.replace(meCommandIndex, meCommandIndex + Message.ME_COMMAND.length(), "* " + nick);
                if (!message.isPrivateMessage()) {
                    body.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), meCommandIndex, body.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }

            if (message.getConversation().getMode() == Conversation.MODE_MULTI && message.getStatus() == Message.STATUS_RECEIVED) {
                if (message.getConversation() instanceof Conversation) {
                    final Conversation conversation = (Conversation) message.getConversation();
                    Pattern pattern = NotificationService.generateNickHighlightPattern(conversation.getMucOptions().getActualNick());
                    Matcher matcher = pattern.matcher(body);
                    if (matcher.find()) { // Если ник найден
                        body.setSpan(new RelativeSizeSpan(1.1f), 0, body.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                        body.setSpan(new StyleSpan(Typeface.BOLD_ITALIC), 0, body.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
            }

            if (!imageLinks.isEmpty()) {
                displayImageLinks(viewHolder, message, body, imageLinks, darkBackground);
                return;
            }
            MyLinkify.addLinks(body, message.getConversation().getAccount(), message.getConversation().getJid());
            // A code message is rendered in a sibling TextView: it needs its own typeface and
            // movement method, and the wrapping TextView above is kept for ordinary text.
            final boolean hasCodeBlock = body.getSpans(0, body.length(), CodeBlockSpan.class).length > 0;
            final TextView bodyView;
            if (hasCodeBlock) {
                viewHolder.messageBody.setVisibility(View.GONE);
                viewHolder.codeBody.setTextAppearance(getContext(), darkBackground
                        ? R.style.TextAppearance_Conversations_Body1_OnDark
                        : R.style.TextAppearance_Conversations_Body1);
                viewHolder.codeBody.setTextIsSelectable(false);
                viewHolder.codeBody.setTypeface(null, Typeface.NORMAL);
                viewHolder.codeBody.setHighlightColor(StyledAttributes.getColor(activity, R.attr.colorAccent));
                viewHolder.codeBody.setAutoLinkMask(0);
                viewHolder.codeBody.setMovementMethod(BetterLinkMovementMethod.getInstance());
                viewHolder.codeBody.setVisibility(View.VISIBLE);
                bodyView = viewHolder.codeBody;
            } else {
                bodyView = viewHolder.messageBody;
                bodyView.setAutoLinkMask(0);
                bodyView.setMovementMethod(textBodyMovementMethod());
            }
            bodyView.setText(body);
            if (hasCodeBlock) {
                // Installed after setText: the listener needs the Spanned the view actually holds
                // (getText() is a String until then, and setting it earlier threw a
                // ClassCastException). The button is the only tap target that copies; a tap elsewhere
                // on the card does nothing and a long press opens the menu as on any other message.
                final CharSequence drawn = viewHolder.codeBody.getText();
                if (drawn instanceof android.text.Spanned) {
                    wireBodyMenu(viewHolder.codeBody, message, viewHolder.messageClick, viewHolder.messageLongClick,
                            new CodeBlockSpan.CopyButtonTouchListener((Spanned) drawn));
                }
            }
        } else {
            Log.d("ChatDebug", "Message is empty");
            viewHolder.messageBody.setText("");
            viewHolder.messageBody.setTextIsSelectable(false);
            toggleWhisperInfo(viewHolder, message, false, darkBackground);
            viewHolder.images.setVisibility(View.GONE);
        }
    }

    private static final String LINK_PUNCTUATION = ".,;:!?)}]»”\"";
    private static final Pattern WEB_LINK = Pattern.compile(
            "(?i)https?://[^\\s<>]+(?<![" + Pattern.quote(LINK_PUNCTUATION) + "])");

    private static final class ImageLink {
        final String url;

        ImageLink(String url) {
            this.url = url;
        }
    }

    private List<ImageLink> findImageLinks(SpannableStringBuilder body, Message message, ViewHolder holder) {
        Matcher matcher = WEB_LINK.matcher(body);
        if (body.getSpans(0, body.length(), CodeBlockSpan.class).length != 0) {
            return Collections.emptyList();
        }
        List<ImageLink> links = new ArrayList<>();
        while (matcher.find()) {
            if (matcher.start() == 0 && matcher.end() == body.length()) return Collections.emptyList();
            if (body.getSpans(matcher.start(), matcher.end(), QuoteSpan.class).length != 0) continue;
            String url = matcher.group();
            LinkPreviewProbe.Kind kind = LinkPreviewProbe.cached(url);
            if (kind == null) {
                probeLinkForPreview(message, holder, url);
            } else if (kind == LinkPreviewProbe.Kind.IMAGE) {
                // Track positions through /me expansion. Decode display URLs only after splitting.
                ImageLink link = new ImageLink(url);
                body.setSpan(link, matcher.start(), matcher.end(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                links.add(link);
            }
        }
        return links;
    }

    private void displayImageLinks(ViewHolder holder, Message message, SpannableStringBuilder body,
                                   List<ImageLink> links, boolean darkBackground) {
        holder.messageBody.setVisibility(GONE);
        LinearLayout container = holder.imageLinks;
        container.setVisibility(VISIBLE);
        int from = 0;
        final int size = activity.getResources().getDimensionPixelSize(R.dimen.image_preview_width);
        for (ImageLink link : links) {
            int end = body.getSpanEnd(link);
            body.removeSpan(link);
            if (end <= from) continue;
            // Keep punctuation after the URL with the sentence above the preview.
            while (end < body.length() && LINK_PUNCTUATION.indexOf(body.charAt(end)) >= 0) end++;
            addLinkText(holder, message, body, from, end, darkBackground);
            ImageView image = (ImageView) activity.getLayoutInflater().inflate(R.layout.message_link_image, container, false);
            image.setContentDescription(link.url);
            image.setOnClickListener(v -> ViewUtil.view(activity, Uri.parse(link.url), "image/*"));
            image.setOnLongClickListener(holder.messageLongClick);
            container.addView(image);
            Glide.with(activity).load(link.url).override(size, size).fitCenter().into(image);
            from = end;
            while (from < body.length() && Character.isWhitespace(body.charAt(from))) from++;
        }
        if (from < body.length()) addLinkText(holder, message, body, from, body.length(), darkBackground);
    }

    private void addLinkText(ViewHolder holder, Message message, SpannableStringBuilder body,
                             int start, int end, boolean darkBackground) {
        SpannableStringBuilder part = new SpannableStringBuilder(body, start, end);
        MyLinkify.addLinks(part, message.getConversation().getAccount(), message.getConversation().getJid());
        TextView text = new TextView(activity);
        text.setTextAppearance(darkBackground ? R.style.TextAppearance_Conversations_Body1_OnDark
                : R.style.TextAppearance_Conversations_Body1);
        text.setBreakStrategy(holder.messageBody.getBreakStrategy());
        text.setMovementMethod(textBodyMovementMethod());
        text.setText(part);
        wireBodyMenu(text, message, holder.messageClick, holder.messageLongClick, null);
        holder.imageLinks.addView(text, WRAP_CONTENT, WRAP_CONTENT);
    }

    private void clearImageLinks(LinearLayout container) {
        if (container == null || container.getChildCount() == 0) return;
        for (int i = 0; i < container.getChildCount(); i++) {
            View child = container.getChildAt(i);
            if (child instanceof ImageView) Glide.with(activity).clear((ImageView) child);
        }
        container.removeAllViews();
        container.setVisibility(GONE);
    }

    /**
     * The MIME a link already implies from its extension, or {@code null} when it says nothing.
     * Used so a tap on a media URL goes to the internal viewer instead of an external app.
     */
    private static String mimeHintForUrl(final String url) {
        if (url == null) {
            return null;
        }
        final LinkPreviewProbe.Kind kind = LinkPreviewProbe.cached(url);
        if (kind == LinkPreviewProbe.Kind.IMAGE) {
            return "image/*";
        }
        if (kind == LinkPreviewProbe.Kind.VIDEO) {
            return "video/*";
        }
        return null;
    }


    /**
     * Detaches whatever bitmap a recycled row's preview still shows, so a message that draws no
     * bitmap of its own (a video link, a file, plain text) cannot inherit the previous message's
     * picture. The Glide target is cleared too, which cancels an in-flight request for the old URL.
     */
    private void clearPreviewImage(final ViewHolder viewHolder) {
        if (viewHolder.image == null) {
            return;
        }
        // Invalidate a frame that a video-thumbnail thread may still be fetching: without this the
        // stale frame would be applied to this recycled row and show another message's picture.
        viewHolder.image.setTag(R.id.TAG_VIDEO_PREVIEW_TOKEN, null);
        Glide.with(activity).clear(viewHolder.image);
        viewHolder.image.setImageDrawable(null);
        viewHolder.image.setBackgroundColor(0x00000000);
    }

    /**
     * Classifies an extension-less link off the UI thread and, when it turns out to be a picture,
     * rebinds the row so the preview appears. Nothing is shown otherwise.
     *
     * <p>The row is compared by {@link Message#getUuid()} rather than by identity, because the adapter
     * gives back a recycled row that may have been bound to another message meanwhile. The probe is
     * cached in {@link LinkPreviewProbe}, so calling this on every bind is cheap: only the first bind
     * of a URL touches the network.
     */
    private void probeLinkForPreview(final Message message, final ViewHolder viewHolder, final String url) {
        final XmppConnectionService service = activity.xmppConnectionService;
        if (service == null || service.getAccounts().isEmpty()) {
            // Nothing to probe with yet; the next bind (after the accounts load) will try again.
            return;
        }
        final String uuid = message.getUuid();
        if (url == null || !pendingLinkProbes.add(url)) {
            // A probe for this link is already queued; its rebind will pick up the answer.
            return;
        }
        service.mWebPreviewExecutor.execute(() -> {
            final LinkPreviewProbe.Kind kind;
            try {
                kind = LinkPreviewProbe.resolve(url, service);
            } finally {
                pendingLinkProbes.remove(url);
            }
            // Anything but image/video is a plain link, so there is nothing to draw. A null answer
            // means another row is already probing this link, and that probe rebinds the rows.
            if (kind != LinkPreviewProbe.Kind.IMAGE && kind != LinkPreviewProbe.Kind.VIDEO) {
                return;
            }
            activity.runOnUiThread(() -> {
                // A recycled row may have been bound to another message while the probe was in flight.
                if (uuid != null && uuid.equals(viewHolder.boundUuid)) {
                    notifyDataSetChanged();
                }
            });
        });
    }

    /** Links with a probe queued on the preview executor, so a rebind storm does not enqueue more. */
    private final Set<String> pendingLinkProbes = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    /**
     * Movement method for a message body of plain text. An {@code http(s)} URL is handed to {@link
     * ViewUtil#view}, so a link to an image or a video that was pasted as text opens in the internal
     * viewer instead of an external app (a bare {@link android.text.style.URLSpan} starts an {@code
     * ACTION_VIEW} that never consults the viewer preference). Anything else returns {@code false},
     * which lets the library run the span's own click — that keeps {@code mailto:}, {@code tel:} and
     * {@code xmpp:} working. The code card is a separate view with the plain singleton; its only tap
     * target is the full-width "Copy code" button at the bottom of the card (see
     * {@link CodeBlockSpan.CopyButtonTouchListener}).
     */
    private BetterLinkMovementMethod textBodyMovementMethod() {
        if (mTextBodyMovementMethod == null) {
            mTextBodyMovementMethod = BetterLinkMovementMethod.newInstance()
                    .setOnLinkClickListener((view, url) -> {
                        if (url == null || !(url.startsWith("http://") || url.startsWith("https://"))) {
                            return false;
                        }
                        try {
                            // Pass the type the message body already told us (a link that ends in
                            // .mp4 is a video), so ViewUtil picks the internal player instead of an
                            // external app for an extension-less or ambiguous URL.
                            ViewUtil.view(view.getContext(), Uri.parse(url), mimeHintForUrl(url));
                        } catch (final Exception e) {
                            Log.d(Config.LOGTAG, "could not open " + url + ": " + e.getMessage());
                            return false;
                        }
                        return true;
                    });
        }
        return mTextBodyMovementMethod;
    }

    private BetterLinkMovementMethod mTextBodyMovementMethod;

    /**
     * Longest side a cached first frame is kept at. A full 1080×1920 frame is ~7.9 MB as ARGB_8888,
     * which is larger than any sane cache budget — {@code LruCache} evicts an entry bigger than
     * {@code maxSize} the moment it is put in, which is why the preview restarted on every scroll.
     * The frame is only ever drawn at preview width, so it is downscaled before it is stored.
     */
    private static final int VIDEO_FRAME_MAX_SIDE = 720;

    /**
     * First frames of remote videos, kept so scrolling does not download the same video again. The
     * bitmap is shared between rows, so it must never be recycled; entries are evicted by size. The
     * budget is a fraction of the heap so it can hold several frames, not just one.
     */
    private final LruCache<String, Bitmap> videoThumbnailCache = new LruCache<String, Bitmap>(videoFrameCacheSize()) {
        @Override
        protected int sizeOf(final String key, final Bitmap value) {
            return value.getByteCount();
        }
    };

    private static int videoFrameCacheSize() {
        final int eighthOfHeap = (int) (Runtime.getRuntime().maxMemory() / 8);
        // Never below 8 MB so at least a few downscaled frames fit, never above 32 MB.
        return Math.max(8 * 1024 * 1024, Math.min(eighthOfHeap, 32 * 1024 * 1024));
    }

    /** Scales a decoded frame down so it fits the cache and the preview width; never up. */
    private static Bitmap scaleVideoFrame(final Bitmap frame) {
        final int maxSide = Math.max(frame.getWidth(), frame.getHeight());
        if (maxSide <= VIDEO_FRAME_MAX_SIDE) {
            return frame;
        }
        final float scale = VIDEO_FRAME_MAX_SIDE / (float) maxSide;
        final int w = Math.max(1, Math.round(frame.getWidth() * scale));
        final int h = Math.max(1, Math.round(frame.getHeight() * scale));
        final Bitmap scaled = Bitmap.createScaledBitmap(frame, w, h, true);
        if (scaled != frame) {
            frame.recycle();
        }
        return scaled;
    }

    /** A row waiting for the first frame of a video, with the token that row is currently showing. */
    private static final class VideoFrameWaiter {
        final ViewHolder viewHolder;
        final Object token;

        VideoFrameWaiter(final ViewHolder viewHolder, final Object token) {
            this.viewHolder = viewHolder;
            this.token = token;
        }
    }

    /**
     * Rows waiting for a frame, keyed by URL, plus the URLs with a fetch running. Several messages
     * can carry the same link: the second row must not start a second download, but it must still get
     * the frame when it arrives — the old code returned early and left that row as a blank box.
     * Guarded by its own monitor, because the fetch thread and the UI thread both touch it.
     */
    private final Map<String, List<VideoFrameWaiter>> videoFrameWaiters = new HashMap<>();
    /**
     * URLs whose first frame could not be read. {@code MediaMetadataRetriever} fails on some hosts
     * ({@code setDataSource failed: status = 0x80000000}); without remembering that, every rebind of
     * the row started the fetch again, which is what made the preview restart while scrolling.
     */
    private final Set<String> videoFrameFailures = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    /** The first frame of {@code url} if it is already in the cache, else {@code null}. */
    private Bitmap cachedVideoFrame(final String url) {
        final Bitmap frame = videoThumbnailCache.get(url);
        return frame != null && !frame.isRecycled() ? frame : null;
    }

    private void loadRemoteVideoThumbnail(final ViewHolder viewHolder, final String url) {
        final ImageView image = viewHolder.image;
        final Object token = new Object();
        image.setTag(R.id.TAG_VIDEO_PREVIEW_TOKEN, token);
        if (videoFrameFailures.contains(url)) {
            // Reading this frame already failed (MediaMetadataRetriever rejects some hosts). Do not
            // retry on every rebind; the dark placeholder stays and the tap still opens the video.
            return;
        }
        synchronized (videoFrameWaiters) {
            final List<VideoFrameWaiter> waiters = videoFrameWaiters.get(url);
            if (waiters != null) {
                // A fetch for this video is already running. Register this row as well so it receives
                // the frame too — two messages can carry the same link, and the earlier version only
                // ever painted the first of them.
                waiters.add(new VideoFrameWaiter(viewHolder, token));
                return;
            }
            final List<VideoFrameWaiter> started = new ArrayList<>();
            started.add(new VideoFrameWaiter(viewHolder, token));
            videoFrameWaiters.put(url, started);
        }
        new Thread(() -> {
            Bitmap frame = null;
            MediaMetadataRetriever retriever = null;
            try {
                retriever = new MediaMetadataRetriever();
                // Some hosts refuse a request without a client header, which surfaces as
                // setDataSource failed: status = 0x80000000. The player's own User-Agent is used so
                // the server treats this the same as the in-chat player.
                final Map<String, String> headers = new HashMap<>();
                headers.put("User-Agent", activity.xmppConnectionService.getIqGenerator().getUserAgent());
                retriever.setDataSource(url, headers);
                frame = retriever.getFrameAtTime(0);
            } catch (final Exception e) {
                Log.d(Config.LOGTAG, "could not read a frame of " + url + ": " + e.getMessage());
            } finally {
                if (retriever != null) {
                    try {
                        retriever.release();
                    } catch (final Exception ignored) {
                    }
                }
            }
            if (frame == null) {
                // Remember the failure so scrolling does not retry this host again and again.
                videoFrameFailures.add(url);
                synchronized (videoFrameWaiters) {
                    videoFrameWaiters.remove(url);
                }
                return;
            }
            Log.d(Config.LOGTAG, "read the first frame of " + url);
            // Downscale before caching: a full-size frame can exceed the cache budget and would be
            // evicted immediately, which was what made every scroll restart the fetch.
            final Bitmap scaledFrame = scaleVideoFrame(frame);
            videoThumbnailCache.put(url, scaledFrame);
            final List<VideoFrameWaiter> waiters;
            synchronized (videoFrameWaiters) {
                waiters = videoFrameWaiters.remove(url);
            }
            if (waiters == null) {
                return;
            }
            handler.post(() -> {
                // The frame is cached and shared between rows, so it is never recycled here.
                for (final VideoFrameWaiter waiter : waiters) {
                    if (!waiter.token.equals(waiter.viewHolder.image.getTag(R.id.TAG_VIDEO_PREVIEW_TOKEN))) {
                        // That row now shows another message; the cache keeps the frame for its owner.
                        continue;
                    }
                    if (!waiter.viewHolder.image.isAttachedToWindow()) {
                        continue;
                    }
                    waiter.viewHolder.image.setImageBitmap(scaledFrame);
                    applyPreviewLayout(waiter.viewHolder, scaledFrame.getWidth(), scaledFrame.getHeight());
                }
            });
        }).start();
    }

    private static String extractFirstMediaUrl(final String text, final LinkPreviewProbe.Kind kind) {
        if (text == null) {
            return null;
        }
        final Matcher matcher = WEB_LINK.matcher(text);
        while (matcher.find()) {
            String url = matcher.group();
            if (LinkPreviewProbe.fromExtension(url) == kind) return url;
        }
        return null;
    }

    private String extractFirstUrl(String text) {
        if (text == null) return null;
        Matcher matcher = WEB_LINK.matcher(text);
        if (matcher.find()) {
            return matcher.group();
        }
        return null;
    }

    /** best-effort display name for a file message; never returns a machine-generated hash if a real name exists */
    public String getMessageFileName(final Message message) {
        final String name = getFileName(message);
        if (name != null && !name.isEmpty()) {
            return name;
        }
        return null;
    }

    private static boolean looksLikeHashedFilename(final String name) {        if (name == null || name.isEmpty()) {
            return false;
        }
        final String base = name.contains("/") ? name.substring(name.lastIndexOf('/') + 1) : name;
        return base.startsWith("zb2") || base.startsWith("bciq") || base.matches("[A-Za-z0-9_-]{40,}\\.[A-Za-z0-9]{1,8}");
    }

    private static String extractFileNameFromPath(final String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        final int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return slash >= 0 && slash < path.length() - 1 ? path.substring(slash + 1) : path;
    }

    private String getFileName(final Message message) {
        String simsName = null;
        if (message.getFileParams() != null) {
            simsName = message.getFileParams().getName();
        }
        if (simsName != null && !simsName.isEmpty() && !looksLikeHashedFilename(simsName)) {
            return simsName;
        }
        String urlName = null;
        if (message.getFileParams() != null && message.getFileParams().url != null) {
            try {
                final HttpUrl httpUrl = HttpUrl.parse(message.getFileParams().url);
                if (httpUrl != null) {
                    final List<String> pathSegments = httpUrl.pathSegments();
                    if (!pathSegments.isEmpty()) {
                        urlName = pathSegments.get(pathSegments.size() - 1);
                    }
                }
            } catch (final Exception e) {
                Log.d(Config.LOGTAG, "could not parse url for filename: " + e);
            }
        }
        if (urlName != null && !urlName.isEmpty() && !looksLikeHashedFilename(urlName)) {
            return urlName;
        }
        final String pathBaseName = extractFileNameFromPath(message.getRelativeFilePath());
        if (pathBaseName != null && !pathBaseName.isEmpty() && !looksLikeHashedFilename(pathBaseName)) {
            return pathBaseName;
        }
        if (simsName != null && !simsName.isEmpty()) {
            return simsName;
        }
        final DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
        if (file != null && file.getName() != null && !file.getName().isEmpty()) {
            return file.getName();
        }
        return urlName != null && !urlName.isEmpty() ? urlName : null;
    }

    private void setFileNameInBody(final ViewHolder viewHolder, final Message message, final boolean darkBackground, final int type) {
        if (!message.isMp3File()) {
            return;
        }
        final String visibleBody = message.getBody();
        if (visibleBody != null && !visibleBody.trim().isEmpty()) {
            return;
        }
        final String fileName = getFileName(message);
        if (fileName == null || fileName.isEmpty()) {
            return;
        }
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1);
        }
        viewHolder.messageBody.setVisibility(View.VISIBLE);
        viewHolder.messageBody.setText(fileName);
        viewHolder.messageBody.setTextIsSelectable(false);
    }

    /**
     * Some clients put a technical label (the namespace, a protocol name or the media type) into the
     * XEP-0385 {@code <desc>} instead of a human-readable caption. Such a value is not a caption and
     * must never be rendered as one under the attachment.
     */
    private static boolean isTechnicalFileDescription(final String description, final Message message) {
        if (description == null) {
            return false;
        }
        final String value = description.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return true;
        }
        if (value.startsWith("urn:xmpp:") || value.startsWith("http://") && value.contains("xmpp")) {
            return true;
        }
        switch (value) {
            case "sims":
            case "xep-0385":
            case "xep-0385: sims":
            case "sims (xep-0385)":
            case "stateless inline media sharing":
            case "media":
            case "media sharing":
            case "file":
            case "image":
            case "video":
            case "audio":
            case "attachment":
                return true;
            default:
                break;
        }
        // A bare MIME type ("image/jpeg") describes the format, not the picture.
        final String mime = message.getMimeType();
        if (mime != null && value.equals(mime.trim().toLowerCase(Locale.ROOT))) {
            return true;
        }
        // The URL or the file name is already visible as the attachment itself.
        final Message.FileParams params = message.getFileParams();
        if (params != null) {
            final String url = params.url == null ? null : params.url.trim().toLowerCase(Locale.ROOT);
            if (url != null && !url.isEmpty() && value.equals(url)) {
                return true;
            }
            final String name = params.getName() == null ? null : params.getName().trim().toLowerCase(Locale.ROOT);
            return name != null && !name.isEmpty() && value.equals(name);
        }
        return false;
    }

    /**
     * The attachment is gone from local storage but the message still knows a remote URL. Offer a
     * fresh download instead of a dead end; this also covers files removed by the system, a clean
     * install without the media, or a cleared app storage.
     */
    private void displayFilesystemMissingAttachment(ViewHolder viewHolder, final Message message,
                                                   final boolean darkBackground, final int type,
                                                   final boolean hasRemote) {
        if (hasRemote) {
            new Thread(new markFileDeletedFinisher(message, activity)).start();
            displayDownloadableMessage(viewHolder, message,
                    activity.getString(R.string.download_again_x_file,
                            UIHelper.getFileDescriptionString(activity, message)),
                    darkBackground, type);
        } else {
            final DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
            displayInfoMessage(viewHolder, FileAccessDiagnostics.getMessage(activity, file), darkBackground, message);
        }
    }

    private void displayDownloadableMessage(ViewHolder viewHolder, final Message message, String text, final boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        if (viewHolder.imageLinks != null) clearImageLinks(viewHolder.imageLinks);
        setFileNameInBody(viewHolder, message, darkBackground, type);
        viewHolder.image.setVisibility(GONE);
        List<Element> thumbs = message.getFileParams() != null ? message.getFileParams().getThumbnails() : null;
        if (thumbs != null && !thumbs.isEmpty()) {
            for (Element thumb : thumbs) {
                final String thumbnailUri = thumb.getAttribute("uri");
                if (thumbnailUri == null) continue;
                Uri uri = Uri.parse(thumbnailUri);
                if ("data".equals(uri.getScheme())) {
                    String[] parts = uri.getSchemeSpecificPart().split(",", 2);
                    parts = parts[0].split(";");
                    if (!parts[0].equals("image/blurhash") && !parts[0].equals("image/thumbhash") && !parts[0].equals("image/jpeg") && !parts[0].equals("image/png") && !parts[0].equals("image/webp") && !parts[0].equals("image/gif")) continue;
                } else if ("cid".equals(uri.getScheme())) {
                    Cid cid = BobTransfer.cid(uri);
                    if (cid == null) continue;
                    DownloadableFile f = activity.xmppConnectionService.getFileForCid(cid);
                    if (f == null || !f.canRead()) {
                        // XEP-0385 thumbnails are small, content-addressed Bob payloads. Fetching one
                        // is safe even from an unknown MUC occupant and makes the preview appear.
                        try {
                            new BobTransfer(BobTransfer.uri(cid), message.getConversation().getAccount(), message.getCounterpart(), activity.xmppConnectionService).start();
                        } catch (final NoSuchAlgorithmException | URISyntaxException e) { }
                        continue;
                    }
                } else {
                    continue;
                }

                int width = message.getFileParams().width;
                if (width < 1 && thumb.getAttribute("width") != null) width = Integer.parseInt(thumb.getAttribute("width"));
                if (width < 1) width = 1920;

                int height = message.getFileParams().height;
                if (height < 1 && thumb.getAttribute("height") != null) height = Integer.parseInt(thumb.getAttribute("height"));
                if (height < 1) height = 1080;

                viewHolder.image.setVisibility(View.VISIBLE);
                imagePreviewLayout(width, height, viewHolder.image);

                ViewGroup.LayoutParams params_image = viewHolder.image.getLayoutParams();
                LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(params_image.width, params_image.height);
                layoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
                viewHolder.images.setLayoutParams(layoutParams);
                viewHolder.images.setVisibility(View.VISIBLE);

                activity.loadBitmap(message, viewHolder.image);
                viewHolder.image.setOnClickListener(v -> ConversationFragment.downloadFile(activity, message));

                break;
            }
        }
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.download_button.setVisibility(View.VISIBLE);
        viewHolder.download_button.setText(text);
        final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_download_grey600_48dp);
        final Drawable drawable = DrawableCompat.wrap(icon);
        DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
        viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
        viewHolder.download_button.setOnClickListener(v -> ConversationFragment.downloadFile(activity, message));
    }


    private void displayOpenableMessage(ViewHolder viewHolder, final Message message, final boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        if (viewHolder.imageLinks != null) clearImageLinks(viewHolder.imageLinks);
        setFileNameInBody(viewHolder, message, darkBackground, type);
        final DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
        if (file != null && !file.exists() && !message.isFileDeleted()) {
            displayFilesystemMissingAttachment(viewHolder, message, darkBackground, type,
                    message.hasFileOnRemoteHost());
            return;
        }
        viewHolder.download_button.setVisibility(View.VISIBLE);
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        final String mimeType = message.getMimeType();
        if (mimeType != null && message.getMimeType().contains("vcard")) {
            try {
                showVCard(message, viewHolder);
            } catch (Exception e) {
                e.printStackTrace();
            }
        } else if (mimeType != null && message.getMimeType().contains("calendar")) {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_calendar_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        } else if (mimeType != null && message.getMimeType().equals("application/vnd.android.package-archive")) {
            try {
                showAPK(message, viewHolder);
            } catch (Exception e) {
                e.printStackTrace();
            }
        } else if (mimeType != null && message.getMimeType().contains("video")) {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_video_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        } else if (mimeType != null && message.getMimeType().contains("image")) {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_image_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        } else if (mimeType != null && message.getMimeType().contains("audio")) {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_audio_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        } else {
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_file_grey600_48dp);
            final  Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setText(activity.getString(R.string.open_file));
        }
        viewHolder.download_button.setOnClickListener(v -> openDownloadable(message));
    }

    private void showAPK(final Message message, final ViewHolder viewHolder) {
        final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_android_grey600_48dp);
        final Drawable drawable = DrawableCompat.wrap(icon);
        DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
        viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
        viewHolder.download_button.setText(activity.getString(R.string.open_file));
        viewHolder.download_button.setVisibility(View.VISIBLE);
    }

    private void showVCard(final Message message, ViewHolder viewHolder) {
        final  Drawable icon = activity.getResources().getDrawable(R.drawable.ic_account_card_details_grey600_48dp);
        final  Drawable drawable = DrawableCompat.wrap(icon);
        DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
        viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
        viewHolder.download_button.setText(activity.getString(R.string.open_file));
        viewHolder.download_button.setVisibility(View.VISIBLE);
    }

    private void displayRichLinkMessage(final ViewHolder viewHolder, final Message message, boolean darkBackground) {
        if (viewHolder.richlinkview == null) {
            return;
        }
        // A file/image message is rendered by its own display method; its body is often just the URL,
        // and a card under the file name would be noise.
        if (message.isFileOrImage() || message.treatAsDownloadable()) {
            viewHolder.richlinkview.setVisibility(GONE);
            return;
        }
        viewHolder.richlinkview.setVisibility(GONE);
        if (!mShowLinksInside) {
            return;
        }
        // Only a plain text message that carries a web link has anything to preview; a link the user
        // pasted alongside other text is still worth a card, so getWebUri() (first URL in the body)
        // is accepted next to a body that is nothing but a URL.
        final String body = message.getBody() == null ? "" : message.getBody().trim();
        final String candidate = message.isWebUri() ? body : message.getWebUri();
        if (candidate == null || candidate.trim().isEmpty()) {
            return;
        }
        final Uri parsed;
        try {
            parsed = Uri.parse(candidate.trim());
        } catch (final Exception e) {
            return;
        }
        if (parsed.getScheme() == null) {
            return;
        }
        final String scheme = parsed.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            return;
        }
        toggleWhisperInfo(viewHolder, message, true, darkBackground);
        viewHolder.audioPlayer.setVisibility(GONE);
        showImages(false, viewHolder);
        viewHolder.download_button.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        final String url = removeTrackingParameter(parsed).toString();
        final String link = replaceYoutube(activity.getApplicationContext(), url);
        final boolean dataSaverDisabled = activity.xmppConnectionService.isDataSaverDisabled();
        viewHolder.richlinkview.setVisibility(VISIBLE);
        final int color = ThemeHelper.messageTextColor(activity);
        final float target = activity.getResources().getDimension(R.dimen.image_preview_width);
        final int scaledH;
        if (Math.max(100, 100) * metrics.density <= target) {
            scaledH = (int) (100 * metrics.density);
        } else if (Math.max(100, 100) <= target) {
            scaledH = 100;
        } else {
            scaledH = (int) (100 / ((double) 100 / target));
        }
        final LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        layoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
        viewHolder.richlinkview.setLayoutParams(layoutParams);
        viewHolder.richlinkview.setMinimumHeight(scaledH);
        final String weburl;
        if (link.startsWith("http://") || link.startsWith("https://")) {
            weburl = removeTrailingBracket(link);
        } else {
            weburl = "http://" + removeTrailingBracket(link);
        }
        viewHolder.richlinkview.setLink(weburl, message.getUuid(), dataSaverDisabled, activity.xmppConnectionService, color, new RichPreview.ViewListener() {

            @Override
            public void onSuccess(boolean status) {
            }

            @Override
            public void onError(Exception e) {
                // Nothing usable (no OpenGraph tags, or the host refused). Hide the card instead of
                // leaving an empty frame; RichLinkView caches the miss so it is not retried.
                viewHolder.richlinkview.setVisibility(GONE);
            }
        });
    }

    private void displayLocationMessage(ViewHolder viewHolder, final Message message, final boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        viewHolder.audioPlayer.setVisibility(GONE);
        final String url = GeoHelper.MapPreviewUri(message, activity);
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        if (mShowMapsInside) {
            showImages(mShowMapsInside, 0, false, false, viewHolder);

            imagePreviewLayout(500, 500, viewHolder.image);

            ViewGroup.LayoutParams params = viewHolder.image.getLayoutParams();
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(params.width, params.height);
            layoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
            viewHolder.images.setLayoutParams(layoutParams);

            viewHolder.image.setOnClickListener(v -> showLocation(message));
            Glide.with(activity)
                    .load(Uri.parse(url))
                    .placeholder(R.drawable.ic_map_marker_grey600_48dp)
                    .error(R.drawable.ic_map_marker_grey600_48dp)
                    .into(viewHolder.image);
            viewHolder.download_button.setVisibility(GONE);
        } else {
            showImages(false, viewHolder);
            viewHolder.download_button.setVisibility(View.VISIBLE);
            viewHolder.download_button.setText(R.string.show_location);
            final Drawable icon = activity.getResources().getDrawable(R.drawable.ic_map_marker_grey600_48dp);
            final Drawable drawable = DrawableCompat.wrap(icon);
            DrawableCompat.setTint(drawable, StyledAttributes.getColor(getContext(), R.attr.colorAccent));
            viewHolder.download_button.setCompoundDrawablesWithIntrinsicBounds(drawable, null, null, null);
            viewHolder.download_button.setOnClickListener(v -> showLocation(message));
        }
    }

    private void displayAudioMessage(ViewHolder viewHolder, Message message, boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        if (viewHolder.imageLinks != null) clearImageLinks(viewHolder.imageLinks);
        final Resources res = activity.getResources();
        viewHolder.messageBody.setWidth((int) res.getDimension(R.dimen.audio_player_width));
        showImages(false, viewHolder);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.download_button.setVisibility(GONE);
        final RelativeLayout audioPlayer = viewHolder.audioPlayer;
        audioPlayer.setVisibility(View.VISIBLE);
        AudioPlayer.ViewHolder.get(audioPlayer).setTheme(darkBackground);
        this.audioPlayer.init(audioPlayer, message);
    }

    private boolean showTitle(Message message) {
        boolean show = false;
        if (message.getFileParams().subject.length() != 0) {
            try {
                byte[] data = Base64.decode(message.getFileParams().subject, Base64.DEFAULT);
                show = (new String(data, "UTF-8").length() != 0);
            } catch (UnsupportedEncodingException e) {
                e.printStackTrace();
            }
        }
        return show;
    }

    private String getTitle(Message message) {
        if (message.getFileParams().subject.length() != 0) {
            try {
                byte[] data = Base64.decode(message.getFileParams().subject, Base64.DEFAULT);
                return new String(data, "UTF-8");
            } catch (UnsupportedEncodingException e) {
                e.printStackTrace();
            }
        }
        return "";
    }

    private void displayMediaPreviewMessage(ViewHolder viewHolder, final Message message, final boolean darkBackground, final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        if (viewHolder.imageLinks != null) clearImageLinks(viewHolder.imageLinks);
        viewHolder.download_button.setVisibility(View.GONE);
        viewHolder.audioPlayer.setVisibility(View.GONE);
        viewHolder.richlinkview.setVisibility(View.GONE);
        viewHolder.transfer.setVisibility(View.GONE);

        final DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(message);
        if (file != null && !file.exists() && !message.isFileDeleted()) {
            displayFilesystemMissingAttachment(viewHolder, message, darkBackground, type,
                    message.hasFileOnRemoteHost());
            return;
        }

        final String mime = file.getMimeType();
        final boolean isGif = mime != null && mime.equals("image/gif");
        final boolean isVideo = mime != null && mime.contains("video");
        final int mediaRuntime = message.getFileParams().runtime;

        FileParams params = message.getFileParams();
        int width = params.width > 0 ? params.width : 1920;
        int height = params.height > 0 ? params.height : 1080;

        imagePreviewLayout(width, height, viewHolder.image);

        ViewGroup.LayoutParams params_image = viewHolder.image.getLayoutParams();
        int scaledW = params_image.width;
        int scaledH = params_image.height;

        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(scaledW, scaledH);
        layoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
        viewHolder.images.setLayoutParams(layoutParams);

        if (isGif && mPlayGifInside) {
            showImages(true, 0, true, isVideo, viewHolder);
            Log.d(Config.LOGTAG, "Gif Image file");
            final float gifScaleFactor = type == SENT ? 1.5f : 1.0f;
            final int maxGifWidth = Math.max(1, metrics.widthPixels - Math.round(96f * metrics.density));
            final int maxGifHeight = Math.max(1, Math.round(metrics.heightPixels * 0.70f));
            final int gifScaledW = Math.min(maxGifWidth, Math.round(scaledW * gifScaleFactor));
            final int gifScaledH = Math.min(maxGifHeight, Math.round(scaledH * gifScaleFactor));

            LinearLayout.LayoutParams gifLayoutParams = new LinearLayout.LayoutParams(gifScaledW, gifScaledH);
            gifLayoutParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
            viewHolder.images.setLayoutParams(gifLayoutParams);
            viewHolder.image.setLayoutParams(new RelativeLayout.LayoutParams(gifScaledW, gifScaledH));

            Glide.with(activity)
                    .load(file)
                    .override(gifScaledW, gifScaledH)
                    .centerInside() // Сохраняем пропорции без кадрирования
                    .into(viewHolder.image);
        } else {
            showImages(true, mediaRuntime, false, isVideo, viewHolder);

            Glide.with(activity)
                    .load(file)
                    .override(scaledW, scaledH)
                    .centerInside() // Сохраняем пропорции без кадрирования
                    .into(viewHolder.image);
        }

        viewHolder.image.setOnClickListener(v -> openDownloadable(message));
        // The play badge must carry its own click again: displayTextMessage (called at the top)
        // clears the stale one from the recycled row, and for a video file nothing reinstalled it —
        // only the picture got a click — so tapping the icon did nothing. This runs after that clear,
        // so the action survives; the long press is wired separately in getView.
        if (viewHolder.play_button != null) {
            viewHolder.play_button.setOnClickListener(v -> openDownloadable(message));
        }
    }
    /**
     * Sizes the preview picture and its container together. The container has to be sized as well:
     * it keeps the layout params of whatever message used this recycled row before, so a video after
     * an image (or the other way round) would otherwise change size as it is scrolled past.
     */
    private static boolean isAudioAttachment(final Message message) {
        if (message == null || message.isGeoUri()) {
            return false;
        }
        String mime = message.getMimeType();
        if ((mime == null || mime.isEmpty()) && message.getFileParams() != null) {
            mime = message.getFileParams().getMediaType();
        }
        if (mime != null) {
            final String lower = mime.toLowerCase(Locale.ROOT);
            if (lower.startsWith("audio/")
                    || lower.equals("application/ogg")
                    || lower.equals("application/x-ogg")) {
                return true;
            }
        }
        String name = null;
        if (message.getFileParams() != null) {
            name = message.getFileParams().getName();
        }
        if (name == null) {
            name = message.getRelativeFilePath();
        }
        if (name != null) {
            final String lower = name.toLowerCase(Locale.ROOT);
            final int dot = lower.lastIndexOf('.');
            if (dot >= 0) {
                final String ext = lower.substring(dot + 1);
                switch (ext) {
                    case "mp3":
                    case "flac":
                    case "ogg":
                    case "opus":
                    case "m4a":
                    case "aac":
                    case "wav":
                    case "wma":
                    case "amr":
                    case "mid":
                    case "midi":
                    case "mka":
                        return true;
                    default:
                        break;
                }
            }
        }
        return false;
    }

    private void displayAttachmentGroup(final ViewHolder viewHolder, final Message message,
                                        final List<Message> members, final boolean darkBackground,
                                        final int type) {
        displayTextMessage(viewHolder, message, darkBackground, type);
        // The group draws its own previews/players. A body that still carries an attachment URL
        // must not add an inline link preview or a second picture next to the group tiles.
        if (viewHolder.imageLinks != null) {
            clearImageLinks(viewHolder.imageLinks);
            viewHolder.imageLinks.setVisibility(GONE);
        }
        showImages(false, viewHolder);
        clearPreviewImage(viewHolder);
        if (message.isGeoUri()) {
            viewHolder.messageBody.setVisibility(GONE);
            if (viewHolder.codeBody != null) viewHolder.codeBody.setVisibility(GONE);
        } else {
            final String visibleBody = message.getBody() == null ? "" : message.getBody().trim();
            if (!visibleBody.isEmpty()) {
                for (final Message member : members) {
                    final Message.FileParams params = member.getFileParams();
                    if (params == null) continue;
                    final String memberUrl = params.url == null ? null : params.url.trim();
                    final String memberName = params.getName() == null ? null : params.getName().trim();
                    if ((memberUrl != null && visibleBody.equals(memberUrl))
                            || (memberName != null && !memberName.isEmpty()
                                    && visibleBody.equals(memberName))) {
                        viewHolder.messageBody.setVisibility(GONE);
                        if (viewHolder.codeBody != null) viewHolder.codeBody.setVisibility(GONE);
                        break;
                    }
                }
            }
        }
        viewHolder.audioPlayer.setVisibility(GONE);
        viewHolder.richlinkview.setVisibility(GONE);
        viewHolder.transfer.setVisibility(GONE);
        viewHolder.download_button.setVisibility(GONE);
        if (viewHolder.play_button != null) viewHolder.play_button.setVisibility(GONE);
        if (viewHolder.mediaduration != null) viewHolder.mediaduration.setVisibility(GONE);

        final LinearLayout audioContainer = viewHolder.attachmentAudioGroup;
        if (audioContainer != null) {
            audioContainer.removeAllViews();
            audioContainer.setVisibility(GONE);
        }
        final List<Message> audioMembers = new ArrayList<>();
        final List<Message> tileMembers = new ArrayList<>();
        for (final Message member : members) {
            if (isAudioAttachment(member)) {
                final DownloadableFile file =
                        activity.xmppConnectionService.getFileBackend().getFile(member);
                if (file != null && file.exists()) {
                    audioMembers.add(member);
                    continue;
                }
            }
            tileMembers.add(member);
        }
        if (audioContainer != null && !audioMembers.isEmpty()) {
            audioContainer.setVisibility(VISIBLE);
            for (final Message member : audioMembers) {
                final RelativeLayout player = (RelativeLayout) activity.getLayoutInflater().inflate(
                        R.layout.message_attachment_audio, audioContainer, false);
                player.setVisibility(VISIBLE);
                AudioPlayer.ViewHolder.get(player).setTheme(darkBackground);
                this.audioPlayer.init(player, member);
                final View.OnLongClickListener longClick = v -> mConversationFragment != null
                        && mConversationFragment.showMessageContextMenu(v, member);
                player.setOnLongClickListener(longClick);
                final View playPause = player.findViewById(R.id.play_pause);
                if (playPause != null) playPause.setOnLongClickListener(longClick);
                final View progress = player.findViewById(R.id.progress);
                if (progress != null) progress.setOnLongClickListener(longClick);
                audioContainer.addView(player);
            }
        }

        final GridLayout container = viewHolder.attachmentGroup;
        if (container == null) {
            return;
        }
        container.removeAllViews();
        if (tileMembers.isEmpty()) {
            container.setVisibility(GONE);
            return;
        }
        container.setVisibility(VISIBLE);
        final int tileWidth = Math.round(112 * metrics.density);
        final int tileMargin = Math.round(2 * metrics.density);
        for (final Message member : tileMembers) {
            final View tile = activity.getLayoutInflater().inflate(
                    R.layout.message_attachment_tile, container, false);
            final ImageView preview = tile.findViewById(R.id.attachment_preview);
            final ProgressBar progress = tile.findViewById(R.id.attachment_progress);
            final TextView name = tile.findViewById(R.id.attachment_name);
            final DownloadableFile file = activity.xmppConnectionService.getFileBackend().getFile(member);
            final String mime = member.getMimeType();
            final boolean media = mime != null
                    && (mime.startsWith("image/") || mime.startsWith("video/"));
            if (member.isGeoUri()) {
                preview.setScaleType(ImageView.ScaleType.CENTER);
                preview.setImageResource(R.drawable.ic_map_marker_grey600_48dp);
            } else if (file != null && file.exists() && media) {
                preview.setScaleType(ImageView.ScaleType.CENTER_CROP);
                activity.loadBitmap(member, preview);
            } else {
                preview.setScaleType(ImageView.ScaleType.CENTER);
                preview.setImageResource(R.drawable.ic_attachment_black_24dp);
            }
            String label = "";
            if (member.isGeoUri()) {
                label = activity.getString(R.string.location);
            } else if (member.isMp3File()) {
                final String fileName = getFileName(member);
                label = fileName != null ? fileName : UIHelper.getFileDescriptionString(activity, member);
            }
            final Transferable transferable = member.getTransferable();
            if (transferable != null && member.fileIsTransferring()) {
                progress.setVisibility(VISIBLE);
                progress.setProgress(transferable.getProgress());
                final String percent = transferable.getProgress() + "%";
                label = label.isEmpty() ? percent : label + " " + percent;
            } else if (member.getStatus() == Message.STATUS_SEND_FAILED) {
                final String failed = activity.getString(R.string.send_failed);
                label = label.isEmpty() ? failed : failed + ": " + label;
            }
            name.setText(label);
            name.setVisibility(label.isEmpty() ? GONE : VISIBLE);
            final GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = tileWidth;
            params.height = WRAP_CONTENT;
            params.setMargins(tileMargin, tileMargin, tileMargin, tileMargin);
            tile.setLayoutParams(params);
            tile.setOnClickListener(v -> {
                if (member.isGeoUri()) {
                    showLocation(member);
                } else {
                    final DownloadableFile current =
                            activity.xmppConnectionService.getFileBackend().getFile(member);
                    if (current != null && current.exists()) {
                        openDownloadable(member);
                    } else {
                        ConversationFragment.downloadFile(activity, member);
                    }
                }
            });
            tile.setOnLongClickListener(v -> mConversationFragment != null
                    && mConversationFragment.showMessageContextMenu(v, member));
            container.addView(tile);
        }
    }

    private void applyPreviewLayout(final ViewHolder viewHolder, final int w, final int h) {
        imagePreviewLayout(w, h, viewHolder.image);
        final ViewGroup.LayoutParams imageParams = viewHolder.image.getLayoutParams();
        final LinearLayout.LayoutParams containerParams = new LinearLayout.LayoutParams(imageParams.width, imageParams.height);
        containerParams.setMargins(0, (int) (metrics.density * 4), 0, (int) (metrics.density * 4));
        viewHolder.images.setLayoutParams(containerParams);
    }

    private void imagePreviewLayout(int w, int h, ImageView image) {
        final float target = activity.getResources().getDimension(R.dimen.image_preview_width);
        final int sourceWidth = w > 0 ? w : (int) target;
        final int sourceHeight = h > 0 ? h : (int) target;
        final int maxSourceSide = Math.max(sourceWidth, sourceHeight);
        final int scaledW;
        final int scaledH;

        if (maxSourceSide * metrics.density <= target) {
            scaledW = Math.round(sourceWidth * metrics.density);
            scaledH = Math.round(sourceHeight * metrics.density);
        } else if (maxSourceSide <= target) {
            scaledW = sourceWidth;
            scaledH = sourceHeight;
        } else {
            final float downscale = maxSourceSide / target;
            scaledW = Math.round(sourceWidth / downscale);
            scaledH = Math.round(sourceHeight / downscale);
        }

        final int maxWidth = Math.max(1, metrics.widthPixels - Math.round(96f * metrics.density));
        final int maxHeight = Math.max(1, Math.round(metrics.heightPixels * 0.70f));
        final float viewportScale = Math.min(1.0f, Math.min(maxWidth / (float) Math.max(1, scaledW), maxHeight / (float) Math.max(1, scaledH)));
        final int finalScaledW = Math.max(1, Math.round(scaledW * viewportScale));
        final int finalScaledH = Math.max(1, Math.round(scaledH * viewportScale));

        final RelativeLayout.LayoutParams layoutParams = new RelativeLayout.LayoutParams(finalScaledW, finalScaledH);
        image.setLayoutParams(layoutParams);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
    }

    private void showImages(final boolean show, final ViewHolder viewHolder) {
        showImages(show, 0, false, false, viewHolder);
    }

    private void showImages(final boolean show, final int duration, final boolean isGif, final boolean isVideo, final ViewHolder viewHolder) {
        boolean hasDuration = duration > 0 && isVideo;
        if (show) {
            viewHolder.images.setVisibility(View.VISIBLE);
            viewHolder.image.setVisibility(View.VISIBLE);
            if (hasDuration) {
                viewHolder.mediaduration.setVisibility(View.VISIBLE);
                viewHolder.mediaduration.setText(formatTime(safeLongToInt(duration)));
            } else {
                viewHolder.mediaduration.setVisibility(GONE);
            }
            if (viewHolder.play_button != null) {
                viewHolder.play_button.setVisibility(isVideo ? View.VISIBLE : GONE);
            }
        } else {
            viewHolder.images.setVisibility(GONE);
            viewHolder.image.setVisibility(GONE);
            viewHolder.mediaduration.setVisibility(GONE);
            if (viewHolder.play_button != null) {
                viewHolder.play_button.setVisibility(GONE);
            }
        }
    }

    private void toggleWhisperInfo(ViewHolder viewHolder, final Message message,
                                   final boolean includeBody, final boolean darkBackground) {
        SpannableStringBuilder messageBody = new SpannableStringBuilder(replaceYoutube(activity.getApplicationContext(), message.getBody()));

        final String mimeType = message.getMimeType();
        if (mimeType != null && message.getMimeType().contains("audio")) {
            messageBody.clear();
            messageBody.append(getTitle(message));
        }
        Editable body;
        if (darkBackground) {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1_OnDark);
        } else {
            viewHolder.messageBody.setTextAppearance(getContext(), R.style.TextAppearance_Conversations_Body1);
        }
        final Conversational conversation = message.getConversation();
        final boolean isPersistentPm = conversation instanceof Conversation && ((Conversation) conversation).hasPermanentCounterpart();
        if (message.isPrivateMessage() && !isPersistentPm) {
            final String privateMarker;
            if (message.getStatus() <= Message.STATUS_RECEIVED) {
                privateMarker = activity.getString(R.string.private_message);
            } else {
                Jid cp = message.getCounterpart();
                privateMarker = activity.getString(R.string.private_message_to, Strings.nullToEmpty(cp == null ? null : cp.getResource()));
            }
            body = new SpannableStringBuilder(privateMarker);
            viewHolder.messageBody.setVisibility(View.VISIBLE);
            if (includeBody) {
                body.append("\n");
                body.append(messageBody);
            }
            body.setSpan(new ForegroundColorSpan(ThemeHelper.getMessageTextColorPrivate(activity)), 0, privateMarker.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            body.setSpan(new StyleSpan(Typeface.BOLD), 0, privateMarker.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            MyLinkify.addLinks(body, false);
            viewHolder.messageBody.setText(body);
            viewHolder.messageBody.setAutoLinkMask(0);
            viewHolder.messageBody.setTextIsSelectable(false);
            viewHolder.messageBody.setMovementMethod(ClickableMovementMethod.getInstance());
        } else {
            if (includeBody) {
                viewHolder.messageBody.setVisibility(View.VISIBLE);
                body = new SpannableStringBuilder(messageBody);
                MyLinkify.addLinks(body, false);
                viewHolder.messageBody.setText(body);
                viewHolder.messageBody.setAutoLinkMask(0);
                viewHolder.messageBody.setTextIsSelectable(false);
                viewHolder.messageBody.setMovementMethod(ClickableMovementMethod.getInstance());
            } else {
                viewHolder.messageBody.setVisibility(GONE);
            }
        }
    }

    private void loadMoreMessages(Conversation conversation) {
        conversation.setLastClearHistory(0, null);
        activity.xmppConnectionService.updateConversation(conversation);
        conversation.setHasMessagesLeftOnServer(true);
        conversation.setFirstMamReference(null);
        long timestamp = conversation.getLastMessageTransmitted().getTimestamp();
        if (timestamp == 0) {
            timestamp = System.currentTimeMillis();
        }
        conversation.messagesLoaded.set(true);
        final Conversation archive = activity.xmppConnectionService.findArchiveConversation(conversation);
        MessageArchiveService.Query query = activity.xmppConnectionService.getMessageArchiveService().query(conversation, archive, new MamReference(0), timestamp, false);
        if (query != null) {
            query.setCallback(new XmppConnectionService.OnMoreMessagesLoaded() {
                @Override
                public void onMoreMessagesLoaded(final int count, final Conversation loadedConversation) {
                    if (activity != null && activity.xmppConnectionService != null) {
                        activity.xmppConnectionService.updateConversationUi();
                    }
                }

                @Override
                public void informUser(final int resId) {
                    final Activity currentActivity = activity;
                    if (currentActivity == null) {
                        return;
                    }
                    currentActivity.runOnUiThread(() -> {
                        if (resId == R.string.no_more_history_on_server
                                && !conversation.claimNoMoreHistoryOnServerNotice()) {
                            return;
                        }
                        ToastCompat.makeText(currentActivity, resId, ToastCompat.LENGTH_LONG).show();
                    });
                }
            });
            ToastCompat.makeText(activity, R.string.fetching_history_from_server, ToastCompat.LENGTH_LONG).show();
        } else {
            ToastCompat.makeText(activity, R.string.not_fetching_history_retention_period, ToastCompat.LENGTH_SHORT).show();
        }
    }

    @SuppressLint({"StringFormatInvalid", "ClickableViewAccessibility"})
    @Override
    public View getView(int position, View view, ViewGroup parent) {
        final Message message = getItem(position);
        final List<Message> attachmentGroup = attachmentGroupFor(message);
        final boolean groupedAttachments = attachmentGroup != null;
        final Message storedLeader = groupedAttachments
                ? attachmentGroupLeaders.get(message.getAttachmentGroupId()) : null;
        final boolean groupLeader = groupedAttachments
                && (storedLeader == null || message == storedLeader);
        if (groupedAttachments && !groupLeader) {
            if (view == null || !(view.getTag() instanceof ViewHolder)) {
                view = new View(activity);
                view.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0));
            } else {
                final ViewGroup.LayoutParams params = view.getLayoutParams();
                if (params != null) {
                    params.height = 0;
                    view.setLayoutParams(params);
                }
            }
            view.setVisibility(GONE);
            return view;
        }
        if (view != null && !(view.getTag() instanceof ViewHolder)) {
            view = null;
        }
        if (view != null) {
            view.setVisibility(VISIBLE);
            final ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params != null && params.height == 0) {
                params.height = WRAP_CONTENT;
                view.setLayoutParams(params);
            }
        }
        final boolean omemoEncryption = message.getEncryption() == Message.ENCRYPTION_AXOLOTL;
        final boolean isInValidSession = message.isValidInSession() && (!omemoEncryption || message.isTrusted());
        final Conversational conversation = message.getConversation();
        final Account account = conversation.getAccount();
        final List<Element> commands = message.getCommands();
        final int type = getItemViewType(position);
        ViewHolder viewHolder;
        if (view == null) {
            viewHolder = new ViewHolder();
            switch (type) {
                case DATE_SEPARATOR:
                    view = activity.getLayoutInflater().inflate(R.layout.message_date_bubble, parent, false);
                    viewHolder.status_message = view.findViewById(R.id.status_message);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.indicatorReceived = view.findViewById(R.id.indicator_received);
                    break;
                case RTP_SESSION:
                    view = activity.getLayoutInflater().inflate(R.layout.message_rtp_session, parent, false);
                    viewHolder.status_message = view.findViewById(R.id.message_body);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.indicatorReceived = view.findViewById(R.id.indicator_received);
                    break;
                case WHITEBOARD:
                    view = activity.getLayoutInflater().inflate(R.layout.message_whiteboard, parent, false);
                    viewHolder.contact_picture = view.findViewById(R.id.message_photo);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.status_message = view.findViewById(R.id.whiteboard_message);
                    viewHolder.username = view.findViewById(R.id.username);
                    viewHolder.time = view.findViewById(R.id.message_time);
                    viewHolder.whiteboard_open = view.findViewById(R.id.whiteboard_open);
                    break;
                case SENT:
                    view = activity.getLayoutInflater().inflate(R.layout.message_sent, parent, false);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.contact_picture = view.findViewById(R.id.message_photo);
                    if (activity.xmppConnectionService != null && activity.xmppConnectionService.getBooleanPreference("show_less_avatars", R.bool.show_less_avatars)) {
                        view.findViewById(R.id.message_photo).setVisibility(GONE);
                    }
                    viewHolder.username = view.findViewById(R.id.username);
                    viewHolder.audioPlayer = view.findViewById(R.id.audio_player);
                    viewHolder.download_button = view.findViewById(R.id.download_button);
                    viewHolder.resend_button = view.findViewById(R.id.resend_button);
                    viewHolder.indicator = view.findViewById(R.id.security_indicator);
                    viewHolder.edit_indicator = view.findViewById(R.id.edit_indicator);
                    viewHolder.retract_indicator = view.findViewById(R.id.retract_indicator);
                    viewHolder.images = view.findViewById(R.id.images);
                    viewHolder.mediaduration = view.findViewById(R.id.media_duration);
                    viewHolder.play_button = view.findViewById(R.id.play_button);
                    viewHolder.image = view.findViewById(R.id.message_image);
                    viewHolder.attachmentAudioGroup = view.findViewById(R.id.attachment_audio_group);
                    viewHolder.attachmentGroup = view.findViewById(R.id.attachment_group);
                    viewHolder.richlinkview = view.findViewById(R.id.richLinkView);
                    if (activity.xmppConnectionService.getBooleanPreference("set_text_collapsable", R.bool.set_text_collapsable)) {
                        viewHolder.messageBody = view.findViewById(R.id.message_body_collapsable);
                    } else if (!activity.xmppConnectionService.getBooleanPreference("set_text_collapsable", R.bool.set_text_collapsable)) {
                        viewHolder.messageBody = view.findViewById(R.id.message_body);
                    }
                    viewHolder.codeBody = view.findViewById(R.id.message_body_code);
                    viewHolder.fileDescription = view.findViewById(R.id.message_description);
                    viewHolder.user = view.findViewById(R.id.message_user);
                    viewHolder.time = view.findViewById(R.id.message_time);
                    viewHolder.subject = view.findViewById(R.id.message_subject);
//                    viewHolder.inReplyToBox = view.findViewById(R.id.in_reply_to_box);
                    viewHolder.indicatorReceived = view.findViewById(R.id.indicator_received);
                    viewHolder.transfer = view.findViewById(R.id.transfer);
                    viewHolder.progressBar = view.findViewById(R.id.progressBar);
                    viewHolder.cancel_transfer = view.findViewById(R.id.cancel_transfer);
                    viewHolder.reactions = view.findViewById(R.id.reactions);
                    viewHolder.reaction_button = view.findViewById(R.id.reaction_button);
                    viewHolder.quick_responses = view.findViewById(R.id.quick_responses);
                    break;
                case RECEIVED:
                    view = activity.getLayoutInflater().inflate(R.layout.message_received, parent, false);
                    viewHolder.message_box = view.findViewById(R.id.message_box);
                    viewHolder.contact_picture = view.findViewById(R.id.message_photo);
                    if (message.getConversation().getMode() == Conversation.MODE_SINGLE && activity.xmppConnectionService.getBooleanPreference("show_less_avatars", R.bool.show_less_avatars)) {
                        view.findViewById(R.id.message_photo).setVisibility(GONE);
                    }
                    viewHolder.username = view.findViewById(R.id.username);
                    viewHolder.audioPlayer = view.findViewById(R.id.audio_player);
                    viewHolder.download_button = view.findViewById(R.id.download_button);
                    viewHolder.answer_button = view.findViewById(R.id.answer);
                    viewHolder.indicator = view.findViewById(R.id.security_indicator);
                    viewHolder.edit_indicator = view.findViewById(R.id.edit_indicator);
                    viewHolder.retract_indicator = view.findViewById(R.id.retract_indicator);
                    viewHolder.images = view.findViewById(R.id.images);
                    viewHolder.mediaduration = view.findViewById(R.id.media_duration);
                    viewHolder.play_button = view.findViewById(R.id.play_button);
                    viewHolder.image = view.findViewById(R.id.message_image);
                    viewHolder.attachmentAudioGroup = view.findViewById(R.id.attachment_audio_group);
                    viewHolder.attachmentGroup = view.findViewById(R.id.attachment_group);
                    viewHolder.richlinkview = view.findViewById(R.id.richLinkView);
                    if (activity.xmppConnectionService.getBooleanPreference("set_text_collapsable", R.bool.set_text_collapsable)) {
                        viewHolder.messageBody = view.findViewById(R.id.message_body_collapsable);
                    } else if (!activity.xmppConnectionService.getBooleanPreference("set_text_collapsable", R.bool.set_text_collapsable)) {
                        viewHolder.messageBody = view.findViewById(R.id.message_body);
                    }
                    viewHolder.codeBody = view.findViewById(R.id.message_body_code);
                    viewHolder.fileDescription = view.findViewById(R.id.message_description);
                    viewHolder.user = view.findViewById(R.id.message_user);
                    viewHolder.time = view.findViewById(R.id.message_time);
                    viewHolder.subject = view.findViewById(R.id.message_subject);
//                    viewHolder.inReplyToBox = view.findViewById(R.id.in_reply_to_box);
                    viewHolder.indicatorReceived = view.findViewById(R.id.indicator_received);
                    viewHolder.encryption = view.findViewById(R.id.message_encryption);
                    viewHolder.transfer = view.findViewById(R.id.transfer);
                    viewHolder.progressBar = view.findViewById(R.id.progressBar);
                    viewHolder.cancel_transfer = view.findViewById(R.id.cancel_transfer);
                    viewHolder.commands_list = view.findViewById(R.id.commands_list);
                    viewHolder.reactions = view.findViewById(R.id.reactions);
                    viewHolder.reaction_button = view.findViewById(R.id.reaction_button);
                    viewHolder.quick_responses = view.findViewById(R.id.quick_responses);
                    break;
                case STATUS:
                    view = activity.getLayoutInflater().inflate(R.layout.message_status, parent, false);
                    viewHolder.contact_picture = view.findViewById(R.id.message_photo);
                    viewHolder.status_message = view.findViewById(R.id.status_message);
                    viewHolder.load_more_messages = view.findViewById(R.id.load_more_messages);
                    break;
                default:
                    throw new AssertionError("Unknown view type");
            }
            view.setTag(viewHolder);
            if (viewHolder.contact_picture != null) {
                final ViewHolder currentHolder = viewHolder;
                final float[] downXY = new float[2];
                final int touchSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
                viewHolder.contact_picture.setOnTouchListener((v, event) -> {
                    switch (event.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            currentHolder.longPressHandled = false;
                            downXY[0] = event.getRawX();
                            downXY[1] = event.getRawY();
                            if (currentHolder.avatarLongPressRunnable != null
                                    && MessageAdapter.this.mOnContactPictureLongClickedListener != null) {
                                handler.postDelayed(currentHolder.avatarLongPressRunnable, 200);
                            }
                            return false;
                        case MotionEvent.ACTION_MOVE:
                            if (currentHolder.avatarLongPressRunnable != null
                                    && (Math.abs(event.getRawX() - downXY[0]) > touchSlop
                                    || Math.abs(event.getRawY() - downXY[1]) > touchSlop)) {
                                handler.removeCallbacks(currentHolder.avatarLongPressRunnable);
                            }
                            return false;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            if (currentHolder.avatarLongPressRunnable != null) {
                                handler.removeCallbacks(currentHolder.avatarLongPressRunnable);
                            }
                            return false;
                    }
                    return false;
                });
            }
        } else {
            viewHolder = (ViewHolder) view.getTag();
            if (viewHolder == null) {
                return view;
            }
        }

        cancelPendingMessageTap(viewHolder);
        if (viewHolder.imageLinks == null && viewHolder.messageBody != null) {
            viewHolder.imageLinks = view.findViewById(R.id.image_link_previews);
        }
        clearImageLinks(viewHolder.imageLinks);
        if (viewHolder.attachmentAudioGroup != null) {
            viewHolder.attachmentAudioGroup.setVisibility(GONE);
            viewHolder.attachmentAudioGroup.removeAllViews();
        }
        if (viewHolder.attachmentGroup != null) {
            viewHolder.attachmentGroup.setVisibility(GONE);
            viewHolder.attachmentGroup.removeAllViews();
        }
        if (viewHolder.avatarLongPressRunnable != null) {
            handler.removeCallbacks(viewHolder.avatarLongPressRunnable);
        }
        if (viewHolder.fileDescription != null) {
            // XEP-0385 <desc> carried by HTTP Upload / SIMS messages. Reset on every bind
            // because list views are recycled for unrelated messages.
            final String description = mShowHttpUploadDescription && message.isFileOrImage()
                    ? message.getFileParams().getDescription()
                    : null;
            final String body = message.getBody() == null ? "" : message.getBody().trim();
            final boolean showDescription = description != null
                    && !description.trim().isEmpty()
                    && !description.trim().equals(body)
                    && !isTechnicalFileDescription(description, message);
            if (showDescription) {
                viewHolder.fileDescription.setVisibility(View.VISIBLE);
                viewHolder.fileDescription.setText(description.trim());
            } else {
                viewHolder.fileDescription.setVisibility(GONE);
            }
        }
        final Message boundMessage = message;
        viewHolder.avatarLongPressRunnable = () -> {
            if (!viewHolder.contact_picture.isAttachedToWindow()) {
                return;
            }
            viewHolder.longPressHandled = true;
            if (MessageAdapter.this.mOnContactPictureLongClickedListener != null) {
                MessageAdapter.this.mOnContactPictureLongClickedListener.onContactPictureLongClicked(viewHolder.contact_picture, boundMessage);
            }
        };

        boolean darkBackground = activity.isDarkTheme();
        viewHolder.boundUuid = message.getUuid();
        if (viewHolder.fileDescription != null && viewHolder.fileDescription.getVisibility() == View.VISIBLE) {
            viewHolder.fileDescription.setTextColor(ThemeHelper.getMessageTextColor(activity, darkBackground, false));
        }

        if (type == DATE_SEPARATOR) {
            if (UIHelper.today(message.getTimeSent())) {
                viewHolder.status_message.setText(R.string.today);
            } else if (UIHelper.yesterday(message.getTimeSent())) {
                viewHolder.status_message.setText(R.string.yesterday);
            } else {
                viewHolder.status_message.setText(DateUtils.formatDateTime(activity, message.getTimeSent(), DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_YEAR));
            }
            viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
            viewHolder.message_box.setBackgroundResource(darkBackground ? R.drawable.date_bubble_dark : R.drawable.date_bubble);
            int date_bubble_color = ColorUtils.setAlphaComponent(StyledAttributes.getColor(activity, R.attr.text_Color_Main), 50); //set alpha to date_bubble
            activity.setBubbleColor(viewHolder.message_box, (date_bubble_color), -1); // themed color
            return view;
        } else if (type == RTP_SESSION) {
            final boolean isDarkTheme = activity.isDarkTheme();
            final boolean received = message.getStatus() <= Message.STATUS_RECEIVED;
            final String formattedTime = UIHelper.readableTimeDifferenceFull(activity, message.getMergedTimeSent());
            final RtpSessionStatus rtpSessionStatus = RtpSessionStatus.of(message.getBody());
            final long duration = rtpSessionStatus.duration;
            if (received) {
                if (duration > 0) {
                    viewHolder.status_message.setText(activity.getString(R.string.incoming_call_duration_timestamp, TimeFrameUtils.resolve(activity, duration), UIHelper.readableTimeDifferenceFull(activity, message.getTimeSent())));
                    viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
                } else if (rtpSessionStatus.successful) {
                    viewHolder.status_message.setText(R.string.incoming_call);
                    viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
                } else {
                    viewHolder.status_message.setText(activity.getString(R.string.missed_call_timestamp, UIHelper.readableTimeDifferenceFull(activity, message.getTimeSent())));
                    viewHolder.status_message.setTextColor(ThemeHelper.getMissedCallTextColor(activity, darkBackground));
                }
            } else {
                if (duration > 0) {
                    viewHolder.status_message.setText(activity.getString(R.string.outgoing_call_duration_timestamp, TimeFrameUtils.resolve(activity, duration), UIHelper.readableTimeDifferenceFull(activity, message.getTimeSent())));
                    viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
                } else {
                    viewHolder.status_message.setText(activity.getString(R.string.outgoing_call_timestamp, UIHelper.readableTimeDifferenceFull(activity, message.getTimeSent())));
                    viewHolder.status_message.setTextColor(ThemeHelper.getCallTextColor(getContext(), darkBackground));
                }
            }
            viewHolder.indicatorReceived.setImageResource(RtpSessionStatus.getDrawable(received, rtpSessionStatus.successful, isDarkTheme));
            viewHolder.message_box.setBackgroundResource(darkBackground ? R.drawable.date_bubble_dark : R.drawable.date_bubble);
            int date_bubble_color = ColorUtils.setAlphaComponent(StyledAttributes.getColor(activity, R.attr.text_Color_Main), 50); //set alpha to date bubble
            activity.setBubbleColor(viewHolder.message_box, (date_bubble_color), -1); //themed color
            return view;
        } else if (type == WHITEBOARD) {
            final boolean received = message.getStatus() <= Message.STATUS_RECEIVED;
            // Theme the bubble exactly like a normal received/sent message so it matches the app theme.
            viewHolder.message_box.setBackgroundResource(received
                    ? R.drawable.message_bubble_received_light
                    : R.drawable.message_bubble_sent);
            activity.setBubbleColor(viewHolder.message_box,
                    StyledAttributes.getColor(activity,
                            received ? R.attr.color_bubble_light : R.attr.color_bubble_dark),
                    getBubbleOutlineColor());
            viewHolder.status_message.setText(activity.getString(
                    received ? R.string.whiteboard_chat_notice : R.string.whiteboard_chat_notice_self));
            viewHolder.time.setText(UIHelper.readableTimeDifferenceFull(activity, message.getMergedTimeSent()));
            // In a MUC show who started the board (like any group message); 1:1 shows the avatar.
            final boolean muc = conversation.getMode() == Conversation.MODE_MULTI
                    && !((Conversation) conversation).hasPermanentCounterpart();
            if (received && muc) {
                viewHolder.contact_picture.setVisibility(View.GONE);
                viewHolder.username.setVisibility(View.VISIBLE);
                viewHolder.username.setText(UIHelper.getColoredUsername(activity.xmppConnectionService, message));
            } else {
                viewHolder.username.setVisibility(View.GONE);
                viewHolder.contact_picture.setVisibility(received ? View.VISIBLE : View.GONE);
                if (received) {
                    AvatarWorkerTask.loadAvatar(message, viewHolder.contact_picture, R.dimen.avatar);
                }
            }
            final Jid peer = message.getCounterpart() != null
                    ? message.getCounterpart()
                    : conversation.getJid();
            viewHolder.whiteboard_open.setOnClickListener(v -> {
                if (account == null || peer == null) {
                    return;
                }
                activity.startActivity(WhiteboardActivity.create(
                        activity,
                        account.getJid().asBareJid().toEscapedString(),
                        peer.asBareJid().toEscapedString()));
            });
            return view;
        } else if (type == STATUS) {
            final String bodyText = message.getBody();
            if ("LOAD_MORE".equals(bodyText)) {
                viewHolder.status_message.setVisibility(GONE);
                viewHolder.contact_picture.setVisibility(GONE);
                viewHolder.load_more_messages.setVisibility(View.VISIBLE);
                viewHolder.load_more_messages.setOnClickListener(v -> loadMoreMessages((Conversation) message.getConversation()));
            } else {
                final boolean isJoined = bodyText != null && bodyText.startsWith("MUC_JOINED:");
                final boolean isLeft = bodyText != null && bodyText.startsWith("MUC_LEFT:");
                final boolean isRole = bodyText != null && bodyText.startsWith("MUC_ROLE:");
                final boolean isAffiliation = bodyText != null && bodyText.startsWith("MUC_AFFILIATION:");
                final boolean isRoleAffiliation = bodyText != null && bodyText.startsWith("MUC_ROLE_AFFILIATION:");
                final boolean isJoinLeave = isJoined || isLeft;
                final boolean isMucStatus = isRole || isAffiliation || isRoleAffiliation;
                if (conversation.getMode() == Conversation.MODE_MULTI && !((Conversation) conversation).hasPermanentCounterpart()) {
                    final boolean hide;
                    if (isJoinLeave) {
                        hide = !mShowJoinLeave;
                    } else if (isMucStatus) {
                        hide = !mShowMucStatusMessages;
                    } else {
                        hide = false;
                    }
                    if (hide) {
                        view.setVisibility(GONE);
                        view.setLayoutParams(new ListView.LayoutParams(0, 1));
                        return view;
                    }
                }
                view.setVisibility(View.VISIBLE);
                view.setLayoutParams(new ListView.LayoutParams(ListView.LayoutParams.MATCH_PARENT, ListView.LayoutParams.WRAP_CONTENT));
                viewHolder.status_message.setVisibility(View.VISIBLE);
                viewHolder.load_more_messages.setVisibility(GONE);
                final String displayBody;
                if (isJoined) {
                    displayBody = bodyText.substring(11);
                } else if (isLeft) {
                    displayBody = bodyText.substring(9);
                } else if (bodyText.startsWith("MUC_ROLE:")) {
                    displayBody = bodyText.substring(9);
                } else if (bodyText.startsWith("MUC_AFFILIATION:")) {
                    displayBody = bodyText.substring(16);
                } else if (bodyText.startsWith("MUC_ROLE_AFFILIATION:")) {
                    displayBody = bodyText.substring(21);
                } else if (bodyText.startsWith("MUC_NICK:")) {
                    displayBody = bodyText.substring(9);
                } else if (bodyText.startsWith("MUC_KICKED:")) {
                    displayBody = bodyText.substring(11);
                } else if (bodyText.startsWith("MUC_BANNED:")) {
                    displayBody = bodyText.substring(11);
                } else {
                    displayBody = bodyText;
                }
                if (mLargeFontForMucStatus && conversation.getMode() == Conversation.MODE_MULTI) {
                    SpannableStringBuilder builder = new SpannableStringBuilder(displayBody);
                    builder.setSpan(new RelativeSizeSpan(1.5f), 0, builder.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    viewHolder.status_message.setText(builder);
                } else {
                    viewHolder.status_message.setText(displayBody);
                }
                viewHolder.contact_picture.setVisibility(GONE);
            }
            return view;
        } else {
            AvatarWorkerTask.loadAvatar(message, viewHolder.contact_picture, R.dimen.avatar);
        }

        resetClickListener(viewHolder.message_box, viewHolder.messageBody, viewHolder.codeBody);

        final View.OnClickListener messageContextClickListener = messageTapListener(viewHolder, message, v -> {
            if (mConversationFragment != null) {
                mConversationFragment.showMessageContextMenu(v, message);
            } else if (MessageAdapter.this.mOnMessageBoxClickedListener != null) {
                MessageAdapter.this.mOnMessageBoxClickedListener.onContactPictureClicked(message);
            }
        });
        view.setOnClickListener(messageContextClickListener);
        viewHolder.message_box.setOnClickListener(messageContextClickListener);

        final View.OnLongClickListener messageContextLongClickListener = v -> {
            if (mConversationFragment != null) {
                return mConversationFragment.showMessageContextMenu(v, message);
            }
            return false;
        };
        view.setOnLongClickListener(messageContextLongClickListener);
        viewHolder.message_box.setOnLongClickListener(messageContextLongClickListener);

        // A movement method makes the text view clickable, so taps on the text are consumed by
        // the view itself and never reach the bubble. Attach the menu there, but skip taps that
        // land on a clickable span (a URL or the "show more"/"show less" span) - following the
        // link and opening the menu at the same time was the old conflict.
        if (viewHolder.messageBody != null) {
            viewHolder.messageClick = messageContextClickListener;
            viewHolder.messageLongClick = messageContextLongClickListener;
            wireBodyMenu(viewHolder.messageBody, message, messageContextClickListener, messageContextLongClickListener, null);
        }

        // A code message is rendered in the sibling TextView. Copying is deliberate: only the copy
        // button in the card footer (installed by CodeBlockSpan.attach) and the context menu copy the
        // code, so a stray tap on the card does nothing and a long press opens the menu as everywhere
        // else. The old version put a ClickableSpan over the whole card (a tap copied the code) plus a
        // hand-rolled long-press detector to work around that span; both are gone.
        if (viewHolder.codeBody != null) {
            final TextView code = viewHolder.codeBody;
            code.setOnClickListener(messageContextClickListener);
            code.setOnLongClickListener(messageContextLongClickListener);
        }

        // Previews (photo/video, audio, link card) either swallow the long press themselves or
        // cover the whole bubble, so the menu used to be reachable only on the thin rim of the
        // bubble. Wire the menu to the previews; a tap keeps its own action where there is one
        // (open a photo or a link, play/pause or seek an audio message), and a long press always
        // quotes. Only the long press is set here: the click listener of a preview is installed by
        // the display method that knows what the row is, and overwriting it would turn a tap on a
        // video link into "open the local file" (which for a pasted link is a different, wrong
        // action). viewHolder.images and audioPlayer carry no click of their own.
        wirePreview(viewHolder.images, messageContextClickListener, messageContextLongClickListener);
        wirePreview(viewHolder.audioPlayer, messageContextClickListener, messageContextLongClickListener);
        if (viewHolder.play_button != null) {
            if (viewHolder.play_button.hasOnClickListeners()) {
                // The row is a video link or a not-yet-downloaded video: keep the click that the
                // display method set, only add the long press.
                viewHolder.play_button.setOnLongClickListener(messageContextLongClickListener);
            } else {
                // A play icon with no click of its own used to swallow the first tap, because a
                // long-click listener alone already makes a view consume the touch.
                wirePreview(viewHolder.play_button, v -> openDownloadable(message), messageContextLongClickListener);
            }
        }
        if (viewHolder.image != null) {
            viewHolder.image.setOnLongClickListener(messageContextLongClickListener);
        }
        if (viewHolder.richlinkview != null) {
            viewHolder.richlinkview.setOnLongClickListener(messageContextLongClickListener);
            viewHolder.richlinkview.setContentOnLongClickListener(messageContextLongClickListener);
        }

        viewHolder.contact_picture.setOnClickListener(v -> {
            if (viewHolder.longPressHandled) {
                viewHolder.longPressHandled = false;
                return;
            }
            if (MessageAdapter.this.mOnContactPictureClickedListener != null) {
                MessageAdapter.this.mOnContactPictureClickedListener.onContactPictureClicked(message);
            }
        });

        if (view instanceof SwipeToQuoteLayout) {
            ((SwipeToQuoteLayout) view).setOnSwipeToQuoteListener(() -> {
                if (mOnMessageBoxSwipedListener != null) {
                    mOnMessageBoxSwipedListener.onContactPictureClicked(message);
                }
            });
        }

        final Transferable transferable = message.getTransferable();
        final boolean unInitiatedButKnownSize = MessageUtils.unInitiatedButKnownSize(message);

        final boolean muted = message.getStatus() == Message.STATUS_RECEIVED && conversation.getMode() == Conversation.MODE_MULTI && !((Conversation) conversation).hasPermanentCounterpart() && activity.xmppConnectionService.isMucUserMuted(new MucOptions.User(null, conversation.getJid(), message.getOccupantId(), null, null));
        if (groupLeader) {
            displayAttachmentGroup(viewHolder, message, attachmentGroup, darkBackground, type);
        } else if (muted) {
            // Muted MUC participant
            displayInfoMessage(viewHolder, "Muted", darkBackground, message);
        } else if (unInitiatedButKnownSize || message.isFileDeleted() || (transferable != null && transferable.getStatus() != Transferable.STATUS_UPLOADING)) {
            if (unInitiatedButKnownSize || (message.isMessageDeleted() && message.getModerated() == null)  || transferable != null && transferable.getStatus() == Transferable.STATUS_OFFER) {
                displayDownloadableMessage(viewHolder, message, activity.getString(R.string.download_x_file, UIHelper.getFileDescriptionString(activity, message)), darkBackground, type);
            } else if (transferable != null && transferable.getStatus() == Transferable.STATUS_OFFER_CHECK_FILESIZE) {
                displayDownloadableMessage(viewHolder, message, activity.getString(R.string.check_x_filesize, UIHelper.getFileDescriptionString(activity, message)), darkBackground, type);
            } else {
                /* todo why should we mark a file as deleted? --> causing strange side effects
                if (!activity.xmppConnectionService.getFileBackend().getFile(message).exists() && !message.isFileDeleted()) {
                    new Thread(new markFileDeletedFinisher(message, activity)).start();
                    displayInfoMessage(viewHolder, FileAccessDiagnostics.getMessage(activity, file), darkBackground, message);
                }*/
                if (message.isFileDeleted() && message.hasFileOnRemoteHost()) {
                    displayDownloadableMessage(viewHolder, message, activity.getString(R.string.download_again_x_file, UIHelper.getFileDescriptionString(activity, message)), darkBackground, type);
                } else {
                    if (checkFileExistence(message, view, viewHolder)) {
                        new Thread(new markFileExistingFinisher(message, activity)).start();
                    }
                    displayInfoMessage(viewHolder, UIHelper.getMessagePreview(activity.xmppConnectionService, message).first, darkBackground, message);
                }
            }
        } else if (message.isFileOrImage() && message.getEncryption() != Message.ENCRYPTION_PGP && message.getEncryption() != Message.ENCRYPTION_DECRYPTION_FAILED) {
            final String fileMimeType = message.getMimeType();
            final boolean imageOrVideoPreview = fileMimeType != null && (fileMimeType.startsWith("image/") || fileMimeType.startsWith("video/"));
            if (message.getFileParams().width > 0 && message.getFileParams().height > 0 && imageOrVideoPreview) {
                displayMediaPreviewMessage(viewHolder, message, darkBackground, type);
            } else if (message.getFileParams().runtime > 0 && (message.getFileParams().width == 0 && message.getFileParams().height == 0)) {
                displayAudioMessage(viewHolder, message, darkBackground, type);
            } else {
                displayOpenableMessage(viewHolder, message, darkBackground, type);
            }
        } else if (message.getEncryption() == Message.ENCRYPTION_PGP) {
            if (account.isPgpDecryptionServiceConnected()) {
                if (conversation instanceof Conversation && !account.hasPendingPgpIntent((Conversation) conversation)) {
                    displayInfoMessage(viewHolder, activity.getString(R.string.message_decrypting), darkBackground, message);
                } else {
                    displayInfoMessage(viewHolder, activity.getString(R.string.pgp_message), darkBackground, message);
                }
            } else {
                displayInfoMessage(viewHolder, activity.getString(R.string.install_openkeychain), darkBackground, message);
                viewHolder.message_box.setOnClickListener(this::promptOpenKeychainInstall);
                viewHolder.messageBody.setOnClickListener(this::promptOpenKeychainInstall);
            }
        } else if (message.getEncryption() == Message.ENCRYPTION_DECRYPTION_FAILED) {
            displayInfoMessage(viewHolder, activity.getString(R.string.decryption_failed), darkBackground, message);
        } else if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL_NOT_FOR_THIS_DEVICE) {
            displayInfoMessage(viewHolder, activity.getString(R.string.not_encrypted_for_this_device), darkBackground, message);
        } else if (message.getEncryption() == Message.ENCRYPTION_AXOLOTL_FAILED) {
            displayInfoMessage(viewHolder, activity.getString(R.string.omemo_decryption_failed), darkBackground, message);
        } else {
            if (message.isGeoUri()) {
                displayLocationMessage(viewHolder, message, darkBackground, type);
            } else if (isMucLink(message, account)) {
                displayXmppMessage(viewHolder, message.getBody().trim(), account);
            } else if (message.treatAsDownloadable()) {
                try {
                    final URI uri = message.getOob();
                    displayDownloadableMessage(viewHolder,
                            message,
                            activity.getString(R.string.check_x_filesize_on_host,
                                    UIHelper.getFileDescriptionString(activity, message),
                                    uri.getHost()),
                            darkBackground, type);
                } catch (Exception e) {
                    displayDownloadableMessage(viewHolder,
                            message,
                            activity.getString(R.string.check_x_filesize,
                                    UIHelper.getFileDescriptionString(activity, message)),
                            darkBackground, type);
                }
            } else if (message.getMarkup() == null && message.bodyIsOnlyEmojis() && (message.getType() != Message.TYPE_PRIVATE || (conversation instanceof Conversation && ((Conversation) conversation).hasPermanentCounterpart()))) {
                displayEmojiMessage(viewHolder, getSpannableBody(message), darkBackground);
            } else {
                displayTextMessage(viewHolder, message, darkBackground, type);
            }
        }

        if (type == RECEIVED) {
            if (!muted && commands != null && conversation instanceof Conversation) {
                CommandButtonAdapter adapter = new CommandButtonAdapter(activity);
                adapter.addAll(commands);
                viewHolder.commands_list.setAdapter(adapter);
                viewHolder.commands_list.setVisibility(View.VISIBLE);
                viewHolder.commands_list.setOnItemClickListener((p, v, pos, id) -> {
                    final Element command = adapter.getItem(pos);
                    activity.startCommand(conversation.getAccount(), command.getAttributeAsJid("jid"), command.getAttribute("node"));
                });
            } else {
                // It's unclear if we can set this to null...
                ListAdapter adapter = viewHolder.commands_list.getAdapter();
                if (adapter instanceof ArrayAdapter) {
                    ((ArrayAdapter<?>) adapter).clear();
                }
                viewHolder.commands_list.setVisibility(GONE);
                viewHolder.commands_list.setOnItemClickListener(null);
            }
            viewHolder.answer_button.setVisibility(GONE);
            if (isInValidSession) {
                setBubbleBackgroundColor(viewHolder.message_box, type, message.isPrivateMessage(), isInValidSession, message);
                viewHolder.encryption.setVisibility(GONE);
                viewHolder.encryption.setTextColor(ThemeHelper.getMessageTextColor(activity, darkBackground, false));
            } else {
                setBubbleBackgroundColor(viewHolder.message_box, type, message.isPrivateMessage(), isInValidSession, message);
                viewHolder.encryption.setVisibility(View.VISIBLE);
                viewHolder.encryption.setTextColor(ThemeHelper.getWarningTextColor(activity, darkBackground));
                if (omemoEncryption && !message.isTrusted()) {
                    viewHolder.encryption.setText(R.string.not_trusted);
                } else {
                    viewHolder.encryption.setText(CryptoHelper.encryptionTypeToText(message.getEncryption()));
                }
            }
        }
        if (type == RECEIVED || type == SENT) {
            String subject = message.getSubject();
            if (subject == null && message.getThread() != null) {
                final var thread = ((Conversation) message.getConversation()).getThread(message.getThread().getContent());
                if (thread != null) subject = thread.getSubject();
            }
            if (muted || subject == null) {
                viewHolder.subject.setVisibility(View.GONE);
            } else {
                viewHolder.subject.setVisibility(View.VISIBLE);
                viewHolder.subject.setText(subject);
            }

//            else {
//                viewHolder.inReplyToBox.setVisibility(View.VISIBLE);
//                viewHolder.inReplyTo.setText(UIHelper.getMessageDisplayName(message.getInReplyTo()));
//                viewHolder.inReplyTo.setOnClickListener((v) -> mConversationFragment.jumpTo(message.getInReplyTo()));
//                setBubbleBackgroundColor(viewHolder.inReplyTo, type, message.isPrivateMessage(), isInValidSession);
//            }
        }

        if (type == SENT) {
            setBubbleBackgroundColor(viewHolder.message_box, type, message.isPrivateMessage(), isInValidSession, message);
        }
        positionAttachmentCaption(viewHolder, message, groupedAttachments);
        displayStatus(viewHolder, message, type, darkBackground);
        bindReactions(viewHolder, message, type);
        bindQuickResponses(viewHolder, message, position);
        return view;
    }

    /**
     * For attachment messages the caption/description belongs under the media, not above it.
     * The bubble is a vertical LinearLayout, so move the active body TextView just before the
     * XEP-0385 description slot (which itself sits after all attachment views), and restore its
     * original place when the row is recycled for a plain text message.
     */
    private void positionAttachmentCaption(final ViewHolder viewHolder, final Message message,
                                           final boolean groupedAttachments) {
        final TextView body = viewHolder.messageBody;
        if (body == null) {
            return;
        }
        final ViewParent parentView = body.getParent();
        if (!(parentView instanceof ViewGroup)) {
            return;
        }
        final ViewGroup parent = (ViewGroup) parentView;
        if (viewHolder.messageBodyDefaultIndex < 0) {
            viewHolder.messageBodyDefaultIndex = parent.indexOfChild(body);
        }
        final boolean attachment = groupedAttachments || message.isFileOrImage();
        if (attachment) {
            final TextView description = viewHolder.fileDescription;
            if (description != null && description.getParent() == parent) {
                final int descriptionIndex = parent.indexOfChild(description);
                if (parent.indexOfChild(body) != descriptionIndex - 1) {
                    parent.removeView(body);
                    parent.addView(body, parent.indexOfChild(description));
                }
            } else if (parent.indexOfChild(body) != parent.getChildCount() - 1) {
                parent.removeView(body);
                parent.addView(body);
            }
            return;
        }
        if (parent.indexOfChild(body) != viewHolder.messageBodyDefaultIndex) {
            parent.removeView(body);
            parent.addView(body, Math.max(0,
                    Math.min(viewHolder.messageBodyDefaultIndex, parent.getChildCount())));
        }
    }

    private static class markFileExistingFinisher implements Runnable {
        private final Message message;
        private final WeakReference<XmppActivity> activityReference;

        private markFileExistingFinisher(Message message, XmppActivity activity) {
            this.message = message;
            this.activityReference = new WeakReference<>(activity);
        }

        @Override
        public void run() {
            final XmppActivity activity = activityReference.get();
            if (activity == null) {
                return;
            }
            activity.runOnUiThread(
                    () -> {
                        Log.d(Config.LOGTAG, "Found and restored orphaned file " + message.getRelativeFilePath());
                        message.setFileDeleted(false);
                        activity.xmppConnectionService.updateMessage(message, false);
                        activity.xmppConnectionService.updateConversation((Conversation) message.getConversation());
                    });
        }
    }

    private static class markFileDeletedFinisher implements Runnable {
        private final Message message;
        private final WeakReference<XmppActivity> activityReference;

        private markFileDeletedFinisher(Message message, XmppActivity activity) {
            this.message = message;
            this.activityReference = new WeakReference<>(activity);
        }

        @Override
        public void run() {
            final XmppActivity activity = activityReference.get();
            if (activity == null) {
                return;
            }
            activity.runOnUiThread(
                    () -> {
                        Log.d(Config.LOGTAG, "Mark file deleted " + message.getRelativeFilePath());
                        message.setFileDeleted(true);
                        activity.xmppConnectionService.updateMessage(message, false);
                        activity.xmppConnectionService.updateConversation((Conversation) message.getConversation());
                    });
        }
    }

    private boolean checkFileExistence(Message message, View view, ViewHolder viewHolder) {
        final Rect scrollBounds = new Rect();
        view.getHitRect(scrollBounds);
        if (message.isFileDeleted() && viewHolder.messageBody.getLocalVisibleRect(scrollBounds)) {
            return activity.xmppConnectionService.getFileBackend().getFile(message).exists();
        } else {
            return false;
        }
    }

    private void promptOpenKeychainInstall(View view) {
        activity.showInstallPgpDialog();
    }

    public FileBackend getFileBackend() {
        return activity.xmppConnectionService.getFileBackend();
    }

    public void stopAudioPlayer() {
        audioPlayer.stop();
    }

    public void unregisterListenerInAudioPlayer() {
        audioPlayer.unregisterListener();
    }

    public void startStopPending() {
        audioPlayer.startStopPending();
    }

    public void openDownloadable(Message message) {
        if (Compatibility.runsThirtyThree() && ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
            ConversationFragment.registerPendingMessage(activity, message);
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO}, ConversationsActivity.REQUEST_OPEN_MESSAGE);
            return;
        } else if (!Compatibility.runsThirtyThree() && ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED && ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            ConversationFragment.registerPendingMessage(activity, message);
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.READ_EXTERNAL_STORAGE}, ConversationsActivity.REQUEST_OPEN_MESSAGE);
            return;
        }
        final FileBackend fileBackend = activity.xmppConnectionService.getFileBackend();
        DownloadableFile file = fileBackend.getFile(message);
        if (!file.exists()) {
            final String originalName = message.getFileParams() != null && message.getFileParams().getName() != null ? message.getFileParams().getName() : null;
            final DownloadableFile downloadFile = fileBackend.getFileForAutoDownload(message, originalName);
            if (downloadFile.exists()) {
                file = downloadFile;
            }
        }
        final String mime = message.getMimeType();
        final boolean internalViewer = PreferenceManager.getDefaultSharedPreferences(activity)
                .getBoolean("internal_media_viewer", activity.getResources().getBoolean(R.bool.internal_media_viewer));
        if (!internalViewer || mime == null
                || !(mime.startsWith("image/") || mime.startsWith("video/"))) {
            ViewUtil.view(activity, file);
            return;
        }
        openMediaGallery(message, file, mime);
    }

    private void openMediaGallery(final Message clicked, final DownloadableFile clickedFile, final String clickedMime) {
        final XmppActivity hostActivity = activity;
        final XmppConnectionService service = hostActivity.xmppConnectionService;
        new Thread(() -> {
            final ArrayList<Message> candidates = new ArrayList<>();
            final HashSet<String> seen = new HashSet<>();
            if (clicked.getConversation() instanceof Conversation) {
                final Conversation conversation = (Conversation) clicked.getConversation();
                try {
                    for (final Message m : service.databaseBackend.getMediaMessages(conversation)) {
                        if (m != null && seen.add(m.getUuid())) {
                            candidates.add(m);
                        }
                    }
                } catch (Exception e) {
                    Log.d(Config.LOGTAG, "unable to load media messages", e);
                }
                for (final Message m : conversation.getMessagesSnapshot()) {
                    if (m != null && seen.add(m.getUuid())) {
                        candidates.add(m);
                    }
                }
            }
            final ArrayList<String> uris = new ArrayList<>();
            final ArrayList<String> mimes = new ArrayList<>();
            int index = -1;
            final FileBackend fileBackend = service.getFileBackend();
            for (final Message candidate : candidates) {
                if (candidate.getType() == Message.TYPE_STATUS
                        || candidate.getType() == Message.TYPE_REACTION
                        || candidate.getEncryption() == Message.ENCRYPTION_PGP
                        || candidate.isRetracted()) {
                    continue;
                }
                DownloadableFile local = fileBackend.getFile(candidate);
                Uri uri = null;
                if (local != null && local.exists()) {
                    uri = Uri.fromFile(local);
                } else if (candidate.getFileParams() != null
                        && candidate.getFileParams().url != null
                        && (candidate.getFileParams().url.startsWith("http://")
                                || candidate.getFileParams().url.startsWith("https://"))) {
                    uri = Uri.parse(candidate.getFileParams().url);
                }
                if (uri == null) {
                    continue;
                }
                String mime = candidate.getMimeType();
                if (mime == null) {
                    mime = MimeUtils.guessMimeTypeFromUri(hostActivity, uri);
                }
                if (mime == null || !(mime.startsWith("image/") || mime.startsWith("video/"))) {
                    continue;
                }
                if (candidate.getUuid().equals(clicked.getUuid())) {
                    index = uris.size();
                }
                uris.add(uri.toString());
                mimes.add(mime);
            }
            if (index < 0) {
                final Uri uri = clickedFile != null && clickedFile.exists()
                        ? Uri.fromFile(clickedFile)
                        : (clicked.getFileParams() != null && clicked.getFileParams().url != null
                                ? Uri.parse(clicked.getFileParams().url) : null);
                if (uri != null) {
                    index = uris.size();
                    uris.add(uri.toString());
                    mimes.add(clickedMime);
                }
            }
            if (uris.isEmpty()) {
                return;
            }
            final int startIndex = Math.max(0, index);
            hostActivity.runOnUiThread(() -> {
                if (hostActivity.isFinishing() || hostActivity.isDestroyed()) {
                    return;
                }
                final Intent intent = new Intent(hostActivity, MediaViewerActivity.class);
                intent.putStringArrayListExtra(MediaViewerActivity.EXTRA_URIS, uris);
                intent.putStringArrayListExtra(MediaViewerActivity.EXTRA_MIMES, mimes);
                intent.putExtra(MediaViewerActivity.EXTRA_INDEX, startIndex);
                hostActivity.startActivity(intent);
            });
        }).start();
    }

    private void showLocation(Message message) {
        for (Intent intent : GeoHelper.createGeoIntentsFromMessage(this.getContext(), message)) {
            if (intent.resolveActivity(getContext().getPackageManager()) != null) {
                getContext().startActivity(intent);
                activity.overridePendingTransition(R.animator.fade_in, R.animator.fade_out);
                return;
            }
        }
    }

    public void updatePreferences() {
        SharedPreferences p = PreferenceManager.getDefaultSharedPreferences(activity);
        this.mIndicateReceived = p.getBoolean("indicate_received", activity.getResources().getBoolean(R.bool.indicate_received));
        this.mPlayGifInside = p.getBoolean(PLAY_GIF_INSIDE, activity.getResources().getBoolean(R.bool.play_gif_inside));
        this.mShowLinksInside = p.getBoolean(SHOW_LINKS_INSIDE, activity.getResources().getBoolean(R.bool.show_links_inside));
        this.mShowMapsInside = p.getBoolean(SHOW_MAPS_INSIDE, activity.getResources().getBoolean(R.bool.show_maps_inside));
        this.mShowHttpUploadDescription = p.getBoolean(SHOW_HTTP_UPLOAD_DESCRIPTION, activity.getResources().getBoolean(R.bool.show_http_upload_description));
        this.mLargeFontForMucStatus = p.getBoolean("large_font_for_muc_status", activity.getResources().getBoolean(R.bool.large_font_for_muc_status));
        this.mShowMucStatusMessages = p.getBoolean("show_muc_status_messages", activity.getResources().getBoolean(R.bool.show_muc_status_messages));
        this.mShowJoinLeave = p.getBoolean("show_join_leave", activity.getResources().getBoolean(R.bool.show_join_leave));
        SharedPreferences sharedPref = PreferenceManager.getDefaultSharedPreferences(activity);
        this.readmarkervalue = sharedPref.getString("readmarker_style", "blue_readmarkers");
    }

    public void setHighlightedTerm(List<String> terms) {
        this.highlightedTerm = terms == null ? null : StylingHelper.filterHighlightedWords(terms);
    }

    public void setConversationFragment(ConversationFragment frag) {
        mConversationFragment = frag;
    }



    public void quoteText(String text, String user) {
        if (mConversationFragment != null) mConversationFragment.quoteText(text, null);
    }

    public interface OnContactPictureClicked {
        void onContactPictureClicked(Message message);
    }

    public interface OnContactPictureLongClicked {
        void onContactPictureLongClicked(View v, Message message);
    }

    public interface OnInlineImageLongClicked {
        boolean onInlineImageLongClicked(Cid cid);
    }


    private static String touchedQuote(TextView view, float y) {
        if (!(view.getText() instanceof Spanned text)) return null;
        Layout layout = view.getLayout();
        int localY = (int) y - view.getTotalPaddingTop() + view.getScrollY();
        if (layout == null || localY < 0 || localY >= layout.getHeight()) return null;
        int line = layout.getLineForVertical(localY);
        int start = layout.getLineStart(line), end = layout.getLineEnd(line);
        if (start >= end) return null;
        for (QuoteSpan quote : text.getSpans(start, end, QuoteSpan.class)) {
            return text.subSequence(text.getSpanStart(quote), text.getSpanEnd(quote)).toString();
        }
        return null;
    }

    private void wireBodyMenu(TextView body, Message message, View.OnClickListener click,
                              View.OnLongClickListener longClick, View.OnTouchListener copyCode) {
        // Opening a link or expanding the text can change the layout before the click arrives.
        final boolean[] onSpan = new boolean[1];
        final String[] quote = new String[1];
        body.setOnTouchListener((v, event) -> {
            if (copyCode != null && copyCode.onTouch(v, event)) return true;
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                onSpan[0] = isTouchOnClickableSpan(body, event.getX(), event.getY());
                quote[0] = onSpan[0] ? null : touchedQuote(body, event.getY());
            }
            return false;
        });
        body.setOnClickListener(v -> {
            if (onSpan[0]) return;
            if (quote[0] != null && mConversationFragment != null) {
                mConversationFragment.jumpToQuote(message, quote[0]);
            } else {
                click.onClick(v);
            }
        });
        body.setOnLongClickListener(v -> !onSpan[0] && longClick.onLongClick(v));
    }

    private static class ViewHolder {
        private LinearLayout imageLinks;
        private View.OnClickListener messageClick;
        private View.OnLongClickListener messageLongClick;

        public Button load_more_messages;
        public ImageView edit_indicator;
        public ImageView retract_indicator;
        public RelativeLayout audioPlayer;
        public RelativeLayout images;
        protected LinearLayout message_box;
        protected Button download_button;
        protected Button resend_button;
        protected Button whiteboard_open;
        protected ImageButton answer_button;
        protected ImageView image;
        protected LinearLayout attachmentAudioGroup;
        protected GridLayout attachmentGroup;
        protected ImageView play_button;
        protected TextView mediaduration;
        protected RichLinkView richlinkview;
        /** UUID of the message this row currently shows; guards an async link probe on a recycled row. */
        protected String boundUuid;
        protected ImageView indicator;
        protected ImageView indicatorReceived;
        protected TextView time;
        protected TextView subject;
        //        protected TextView inReplyTo;
//        protected LinearLayout inReplyToBox;
        protected TextView messageBody;
        protected int messageBodyDefaultIndex = -1;
        /** The scrollable text view used for a message with a code block. */
        protected TextView codeBody;
        protected TextView fileDescription;
        protected TextView user;
        protected TextView username;
        protected ImageView contact_picture;
        protected Runnable avatarLongPressRunnable;
        protected boolean longPressHandled;
        protected TextView status_message;
        protected TextView encryption;
        protected ListView commands_list;
        protected RelativeLayout transfer;
        protected ProgressBar progressBar;
        protected ImageButton cancel_transfer;
        protected FlowLayout reactions;
        protected ImageButton reaction_button;
        protected FlowLayout quick_responses;
        protected Runnable pendingMessageTap;
        protected View pendingMessageTapView;
    }

    private boolean mentionsMe(final Message message) {
        if (message == null || message.getStatus() != Message.STATUS_RECEIVED) {
            return false;
        }
        if (message.isPrivateMessage() || message.isAttention()) {
            return true;
        }
        final String body = message.getBody();
        if (body == null || body.isEmpty()) {
            return false;
        }
        final Conversational conversation = message.getConversation();
        if (conversation instanceof Conversation) {
            final Conversation muc = (Conversation) conversation;
            final String nick = muc.getMucOptions().getActualNick();
            if (nick != null && !nick.isEmpty() && NotificationService.generateNickHighlightPattern(nick).matcher(body).find()) {
                return true;
            }
            final String name = muc.getMucOptions().getActualName();
            if (name != null && !name.isEmpty() && NotificationService.generateNickHighlightPattern(name).matcher(body).find()) {
                return true;
            }
        }
        // Guard against the account-less window described in AGENTS.md.
        final Account account = conversation == null ? null : conversation.getAccount();
        if (account != null) {
            final String jid = account.getJid().asBareJid().toString();
            if (!jid.isEmpty() && NotificationService.generateNickHighlightPattern(jid).matcher(body).find()) {
                return true;
            }
            final String local = account.getJid().getLocal();
            if (local != null && !local.isEmpty() && NotificationService.generateNickHighlightPattern(local).matcher(body).find()) {
                return true;
            }
        }
        return false;
    }

    private int getBubbleOutlineColor() {
        final int outline = StyledAttributes.getColor(activity, R.attr.color_bubble_outline);
        return outline == Color.TRANSPARENT ? -1 : outline;
    }

    public void setBubbleBackgroundColor(final View viewHolder, final int type,
                                         final boolean isPrivateMessage, final boolean isInValidSession,
                                         final Message message) {
        final int outline = getBubbleOutlineColor();
        if (type == RECEIVED) {
            // Psi-im highlights only incoming messages that address me. Other palettes
            // leave color_bubble_mention transparent, so their bubbles are untouched.
            final int mentionColor = StyledAttributes.getColor(activity, R.attr.color_bubble_mention);
            final boolean highlightMention = mentionColor != Color.TRANSPARENT && mentionsMe(message);
            final int borderColor = StyledAttributes.getColor(activity, R.attr.color_bubble_border);
            final int border = highlightMention && borderColor != Color.TRANSPARENT ? borderColor : outline;
            if (isInValidSession) {
                viewHolder.setBackgroundResource(R.drawable.message_bubble_received_light);
                activity.setBubbleColor(viewHolder,
                        highlightMention ? mentionColor : StyledAttributes.getColor(activity, R.attr.color_bubble_light),
                        border);
            } else {
                viewHolder.setBackgroundResource(R.drawable.message_bubble_received_warning);
                activity.setBubbleColor(viewHolder, StyledAttributes.getColor(activity, R.attr.color_bubble_warning), border);
            }
        }

        if (type == SENT) {
            viewHolder.setBackgroundResource(R.drawable.message_bubble_sent);
            activity.setBubbleColor(viewHolder, StyledAttributes.getColor(activity, R.attr.color_bubble_dark), outline);
        }
    }

    public void setInputBubbleBackgroundColor(final View viewHolder,
                                              final boolean isPrivateMessage) {
        viewHolder.setBackgroundResource(R.drawable.input_bubble_light);
        activity.setBubbleColor(viewHolder, StyledAttributes.getColor(activity, R.attr.color_bubble_dark), -1);
    }

    class ThumbnailTask extends AsyncTask<DownloadableFile, Void, Drawable[]> {
        @Override
        protected Drawable[] doInBackground(DownloadableFile... params) {
            if (isCancelled()) return null;

            Drawable[] d = new Drawable[params.length];
            for (int i = 0; i < params.length; i++) {
                try {
                    d[i] = activity.xmppConnectionService.getFileBackend().getThumbnail(params[i], activity.getResources(), (int) (metrics.density * 288), false);
                } catch (final IOException e) {
                    d[i] = null;
                }
            }

            return d;
        }

        @Override
        protected void onPostExecute(final Drawable[] d) {
            if (isCancelled()) return;
            activity.xmppConnectionService.updateConversationUi();
        }
    }
}
