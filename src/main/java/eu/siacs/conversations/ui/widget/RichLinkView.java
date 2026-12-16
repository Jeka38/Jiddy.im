package eu.siacs.conversations.ui.widget;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;

import androidx.annotation.RequiresApi;

import com.bumptech.glide.Glide;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import eu.siacs.conversations.R;
import eu.siacs.conversations.services.XmppConnectionService;
import eu.siacs.conversations.ui.util.CustomTab;
import eu.siacs.conversations.utils.MetaData;
import eu.siacs.conversations.utils.RichPreview;
import eu.siacs.conversations.utils.ThemeHelper;
import me.drakeet.support.toast.ToastCompat;


/**
 * Created by ponna on 16-01-2018.
 */

public class RichLinkView extends RelativeLayout {

    private View view;
    Context context;
    private MetaData meta;

    LinearLayout linearLayout;
    ImageView imageView;
    TextView textViewTitle;
    TextView textViewDesp;
    View quoteMessage;

    private String main_url;

    private boolean isDefaultClick = true;

    private RichPreview.RichLinkListener richLinkListener;

    public RichLinkView(Context context) {
        super(context);
        this.context = context;
    }

    public RichLinkView(Context context, AttributeSet attrs) {
        super(context, attrs);
        this.context = context;
    }

    public RichLinkView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        this.context = context;
    }

    public RichLinkView(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        this.context = context;
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
    }


    public void initView(final boolean dataSaverDisabled, final int color) {
        if (findLinearLayoutChild() != null) {
            this.view = findLinearLayoutChild();
        } else {
            this.view = this;
            inflate(context, R.layout.link_layout, this);
        }
        linearLayout = findViewById(R.id.rich_link_card);
        imageView = findViewById(R.id.rich_link_image);
        textViewTitle = findViewById(R.id.rich_link_title);
        textViewTitle.setTextColor(color);
        textViewDesp = findViewById(R.id.rich_link_desp);
        textViewDesp.setTextColor(color);
        quoteMessage = findViewById(R.id.quote_message);
        quoteMessage.setBackgroundColor(color);
        // No thumbnail: only the title and the description are shown. A remote favicon/og:image would
        // be another request per link for little benefit, and it made the card look like a picture
        // message rather than a link.
        imageView.setVisibility(GONE);
        // The card used to leave both text views empty whenever the metadata carried a title, so a
        // resolved link rendered as a blank frame with only the favicon.
        if (meta != null) {
            final String title = isNotEmpty(meta.getTitle()) ? meta.getTitle() : meta.getUrl();
            textViewTitle.setText(isNotEmpty(title) ? title : main_url);
            textViewTitle.setVisibility(VISIBLE);
            if (isNotEmpty(meta.getDescription())) {
                textViewDesp.setText(meta.getDescription());
                textViewDesp.setVisibility(VISIBLE);
            } else {
                textViewDesp.setVisibility(GONE);
            }
        } else {
            textViewTitle.setText(main_url);
            textViewDesp.setVisibility(GONE);
        }

        linearLayout.setOnClickListener(view -> {
            if (isDefaultClick) {
                richLinkClicked();
            } else {
                if (richLinkListener != null) {
                    richLinkListener.onClicked(view, meta);
                } else {
                    richLinkClicked();
                }
            }
        });
    }

    private void richLinkClicked() {
        try {
            CustomTab.openTab(this.context, Uri.parse(main_url), ThemeHelper.isDark(ThemeHelper.find(this.context)));
        } catch (Exception e) {
            ToastCompat.makeText(this.context, R.string.no_application_found_to_open_link, ToastCompat.LENGTH_SHORT).show();
        }
    }

    public void setDefaultClickListener(boolean isDefault) {
        isDefaultClick = isDefault;
    }

    public void setClickListener(RichPreview.RichLinkListener richLinkListener1) {
        richLinkListener = richLinkListener1;
    }

    /**
     * Forwards a long click listener to the card itself. The inner layout owns the tap listener,
     * so a listener set on this view would never fire (a tap opens the link on release).
     */
    public void setContentOnLongClickListener(View.OnLongClickListener listener) {
        final LinearLayout layout = findLinearLayoutChild();
        if (layout != null) {
            layout.setOnLongClickListener(listener);
        }
    }

    protected LinearLayout findLinearLayoutChild() {
        if (getChildCount() > 0 && getChildAt(0) instanceof LinearLayout) {
            return (LinearLayout) getChildAt(0);
        }
        return null;
    }

    /*
    public void setLinkFromMeta(MetaData metaData) {
        meta = metaData;
        initView(true);
    }
    */

    public MetaData getMetaData() {
        return meta;
    }

    private static final int LINK_CACHE_LIMIT = 128;

    /**
     * Resolved metadata per URL, so many rows pointing at one link share a single fetch. Bounded: the
     * map lives for the process and a long session can see a lot of links.
     */
    private static final Map<String, MetaData> linkMap = new LinkedHashMap<String, MetaData>(LINK_CACHE_LIMIT, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, MetaData> eldest) {
            return size() > LINK_CACHE_LIMIT;
        }
    };

    /**
     * URLs with a fetch in flight, and URLs whose fetch produced nothing usable. Both are needed to
     * keep the promise of "at most one request per link": a row is bound again on every scroll and
     * every incoming message, and without these a link that has no OpenGraph data (or that fails)
     * would be refetched forever.
     */
    private static final Set<String> pendingLinks = Collections.newSetFromMap(new LinkedHashMap<String, Boolean>() {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, Boolean> eldest) {
            return size() > LINK_CACHE_LIMIT;
        }
    });
    private static final Set<String> failedLinks = Collections.newSetFromMap(new LinkedHashMap<String, Boolean>() {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, Boolean> eldest) {
            return size() > LINK_CACHE_LIMIT;
        }
    });

    /**
     * Whether the metadata carries something to draw a card for. A thumbnail alone is not enough —
     * the card shows text only — so an og:image without a title or description leaves it empty.
     */
    private static boolean isPreviewWorthShowing(final MetaData metaData) {
        if (metaData == null) {
            return false;
        }
        return isNotEmpty(metaData.getTitle())
                || isNotEmpty(metaData.getDescription());
    }

    private static boolean isNotEmpty(final String value) {
        return value != null && !value.trim().isEmpty();
    }

    /**
     * Shows the link card for {@code url}: from the cache when the link is known, otherwise after a
     * single metadata fetch. A link that is already being fetched, or that produced nothing before,
     * is reported as an error so the caller can hide the card instead of leaving a blank one.
     */
    public void setLink(final String url, final String filename, final boolean dataSaverDisabled, final XmppConnectionService mXmppConnectionService, final int color, final RichPreview.ViewListener viewListener) {
        main_url = url;
        final MetaData cached = linkMap.get(url);
        if (cached != null) {
            meta = cached;
            viewListener.onSuccess(true);
            initView(dataSaverDisabled, color);
            return;
        }
        if (failedLinks.contains(url) || !pendingLinks.add(url)) {
            viewListener.onError(new IllegalStateException("no preview for " + url));
            return;
        }
        final RichPreview richPreview = new RichPreview(new RichPreview.ResponseListener() {
            @Override
            public void onData(MetaData metaData) {
                pendingLinks.remove(url);
                if (!url.equals(main_url)) {
                    // The row was recycled to another link while the fetch was in flight.
                    return;
                }
                if (!isPreviewWorthShowing(metaData)) {
                    // Remember the miss, otherwise every rebind of this row would fetch again.
                    failedLinks.add(url);
                    viewListener.onError(new IllegalStateException("no preview for " + url));
                    return;
                }
                linkMap.put(url, metaData);
                meta = metaData;
                viewListener.onSuccess(true);
                initView(dataSaverDisabled, color);
            }

            @Override
            public void onError(Exception e) {
                pendingLinks.remove(url);
                failedLinks.add(url);
                viewListener.onError(e);
            }
        });
        richPreview.getPreview(url, filename, mXmppConnectionService);
    }
}
