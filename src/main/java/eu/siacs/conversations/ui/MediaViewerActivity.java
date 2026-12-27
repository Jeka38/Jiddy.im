package eu.siacs.conversations.ui;

import static eu.siacs.conversations.utils.StorageHelper.getConversationsDirectory;

import android.app.PictureInPictureParams;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.support.v4.media.session.MediaSessionCompat;
import android.util.Log;
import android.util.Rational;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;

import androidx.annotation.RequiresApi;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.databinding.DataBindingUtil;

import com.bumptech.glide.Glide;
import com.davemorrissey.labs.subscaleview.ImageSource;
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView;
import com.google.android.exoplayer2.ExoPlayer;
import com.google.android.exoplayer2.MediaItem;
import com.google.android.exoplayer2.PlaybackException;
import com.google.android.exoplayer2.Player;
import com.google.android.exoplayer2.ext.mediasession.MediaSessionConnector;
import com.leinardi.android.speeddial.SpeedDialActionItem;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import android.util.SparseArray;

import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

import com.github.chrisbanes.photoview.PhotoView;
import com.google.android.exoplayer2.ui.StyledPlayerView;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;
import eu.siacs.conversations.databinding.ActivityMediaViewerBinding;
import eu.siacs.conversations.persistance.FileBackend;
import eu.siacs.conversations.ui.util.Rationals;
import eu.siacs.conversations.utils.Compatibility;
import eu.siacs.conversations.utils.FileAccessDiagnostics;
import eu.siacs.conversations.utils.MimeUtils;
import me.drakeet.support.toast.ToastCompat;

public class MediaViewerActivity extends XmppActivity implements AudioManager.OnAudioFocusChangeListener {

    public static final String EXTRA_URIS = "media_uris";
    public static final String EXTRA_MIMES = "media_mimes";
    public static final String EXTRA_INDEX = "media_index";

    Integer oldOrientation;
    ExoPlayer player;
    Uri mFileUri;
    File mFile;
    int height = 0;
    int width = 0;
    Rational aspect;
    int rotation = 0;
    boolean isImage = false;
    boolean isVideo = false;
    private ActivityMediaViewerBinding binding;
    private final List<ViewerItem> items = new ArrayList<>();
    private final SparseArray<MediaPage> pages = new SparseArray<>();
    private int currentIndex = 0;
    private boolean viewerInitialized = false;
    private MediaPagerAdapter pagerAdapter;
    private StyledPlayerView currentVideoView;

    private static class ViewerItem {
        final Uri uri;
        final String mime;

        ViewerItem(final Uri uri, final String mime) {
            this.uri = uri;
            this.mime = mime;
        }

        boolean isVideo() {
            return mime != null && mime.toLowerCase(Locale.ROOT).startsWith("video/");
        }

        File localFile() {
            if (uri == null) {
                return null;
            }
            final String scheme = uri.getScheme();
            if (scheme == null || "file".equalsIgnoreCase(scheme)) {
                return new File(uri.getPath());
            }
            return null;
        }
    }

    private static class MediaPage {
        final View root;
        final PhotoView image;
        final StyledPlayerView video;

        MediaPage(final View root) {
            this.root = root;
            this.image = root.findViewById(R.id.page_image);
            this.video = root.findViewById(R.id.page_video);
        }
    }

    private class MediaPagerAdapter extends PagerAdapter {
        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public boolean isViewFromObject(final View view, final Object object) {
            return view == object;
        }

        @Override
        public Object instantiateItem(final ViewGroup container, final int position) {
            final View root = LayoutInflater.from(MediaViewerActivity.this)
                    .inflate(R.layout.media_viewer_page, container, false);
            final MediaPage page = new MediaPage(root);
            final ViewerItem item = items.get(position);
            if (item.isVideo()) {
                page.image.setVisibility(View.GONE);
                page.video.setVisibility(View.VISIBLE);
            } else {
                page.video.setVisibility(View.GONE);
                page.image.setVisibility(View.VISIBLE);
                page.image.setOnPhotoTapListener((view, motionEvent, listener) -> toggleFAB());
                Glide.with(MediaViewerActivity.this).load(item.uri).into(page.image);
            }
            pages.put(position, page);
            container.addView(root);
            return root;
        }

        @Override
        public void destroyItem(final ViewGroup container, final int position, final Object object) {
            container.removeView((View) object);
            pages.remove(position);
        }

        @Override
        public int getItemPosition(final Object object) {
            return POSITION_NONE;
        }
    }

    public static String getMimeType(String path) {
        try {
            String type = null;
            String extension = path.substring(path.lastIndexOf(".") + 1, path.length());
            if (extension != null) {
                type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
            }
            return type;
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        this.binding = DataBindingUtil.setContentView(this, R.layout.activity_media_viewer);
        this.mTheme = findTheme();
        setTheme(this.mTheme);
        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null && actionBar.isShowing()) {
            actionBar.hide();
        }

        oldOrientation = getRequestedOrientation();

        WindowManager.LayoutParams layout = getWindow().getAttributes();
        if (useMaxBrightness()) {
            layout.screenBrightness = 1;
        }
        getWindow().setAttributes(layout);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        //binding.speedDial.inflate(R.menu.media_viewer);
    }

    private void share() {
        Intent share = new Intent(Intent.ACTION_SEND);
        if (mFile != null) {
            share.setType(getMimeType(mFile.toString()));
            share.putExtra(Intent.EXTRA_STREAM, FileBackend.getUriForFile(this, mFile));
        } else {
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, mFileUri.toString());
        }
        try {
            startActivity(Intent.createChooser(share, getText(R.string.share_with)));
        } catch (ActivityNotFoundException e) {
            //This should happen only on faulty androids because normally chooser is always available
            ToastCompat.makeText(this, R.string.no_application_found_to_open_file, ToastCompat.LENGTH_SHORT).show();
        }
    }

    private void deleteFile() {
        final AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setNegativeButton(R.string.cancel, null);
        builder.setTitle(R.string.delete_file_dialog);
        builder.setMessage(R.string.delete_file_dialog_msg);
        builder.setPositiveButton(R.string.confirm, (dialog, which) -> {
            if (mFile != null && this.xmppConnectionService.getFileBackend().deleteFile(mFile)) {
                releasePlayerForPageChange();
                currentVideoView = null;
                items.remove(currentIndex);
                pages.clear();
                if (items.isEmpty()) {
                    finish();
                    return;
                }
                if (currentIndex >= items.size()) {
                    currentIndex = items.size() - 1;
                }
                if (pagerAdapter != null) {
                    pagerAdapter.notifyDataSetChanged();
                    binding.mediaPager.setCurrentItem(currentIndex, false);
                    binding.mediaPager.post(() -> onMediaPageSelected(currentIndex));
                }
            }
        });
        builder.create().show();
    }

    private void open() {
        Uri uri;
        if (mFile != null) {
            try {
                uri = FileBackend.getUriForFile(this, mFile);
            } catch (SecurityException e) {
                Log.d(Config.LOGTAG, "No permission to access " + mFile.getAbsolutePath(), e);
                ToastCompat.makeText(this, this.getString(R.string.no_permission_to_access_x, mFile.getAbsolutePath()), ToastCompat.LENGTH_SHORT).show();
                return;
            }
        } else {
            uri = mFileUri;
        }
        String mime = MimeUtils.guessMimeTypeFromUri(this, uri);
        Intent openIntent = new Intent(Intent.ACTION_VIEW);
        openIntent.setDataAndType(uri, mime);
        openIntent.setFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        PackageManager manager = this.getPackageManager();
        List<ResolveInfo> info = manager.queryIntentActivities(openIntent, 0);
        if (info.size() == 0) {
            openIntent.setDataAndType(uri, "*/*");
        }
        if (player != null && isVideo) {
            openIntent.putExtra("position", player.getCurrentPosition());
        }
        try {
            this.startActivity(openIntent);
        } catch (ActivityNotFoundException e) {
            ToastCompat.makeText(this, R.string.no_application_found_to_open_file, ToastCompat.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void refreshUiReal() {

    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!viewerInitialized) {
            final Intent intent = getIntent();
            if (intent != null) {
                loadMediaItems(intent);
                if (!items.isEmpty()) {
                    viewerInitialized = true;
                    pagerAdapter = new MediaPagerAdapter();
                    binding.mediaPager.setAdapter(pagerAdapter);
                    binding.mediaPager.addOnPageChangeListener(new ViewPager.SimpleOnPageChangeListener() {
                        @Override
                        public void onPageSelected(final int position) {
                            onMediaPageSelected(position);
                        }
                    });
                    currentIndex = Math.max(0, Math.min(currentIndex, items.size() - 1));
                    binding.mediaPager.setCurrentItem(currentIndex, false);
                    binding.mediaPager.post(() -> onMediaPageSelected(binding.mediaPager.getCurrentItem()));
                    return;
                }
            }
            finish();
        } else if (isVideo && player == null && currentIndex < items.size()) {
            binding.mediaPager.post(() -> onMediaPageSelected(currentIndex));
        }
    }

    private void loadMediaItems(final Intent intent) {
        items.clear();
        currentIndex = 0;
        final ArrayList<String> uris = intent.getStringArrayListExtra(EXTRA_URIS);
        final ArrayList<String> mimes = intent.getStringArrayListExtra(EXTRA_MIMES);
        if (uris != null) {
            for (int i = 0; i < uris.size(); i++) {
                final String raw = uris.get(i);
                if (raw == null || raw.isEmpty()) {
                    continue;
                }
                final Uri uri = Uri.parse(raw);
                String mime = mimes != null && i < mimes.size() ? mimes.get(i) : null;
                if (mime == null || mime.isEmpty()) {
                    mime = MimeUtils.guessMimeTypeFromUri(this, uri);
                }
                if (mime == null || mime.isEmpty()) {
                    mime = "image/*";
                }
                final ViewerItem item = new ViewerItem(uri, mime);
                final File local = item.localFile();
                if (local != null && (!local.exists() || local.length() <= 0)) {
                    continue;
                }
                items.add(item);
            }
            currentIndex = intent.getIntExtra(EXTRA_INDEX, 0);
        } else if (intent.hasExtra("image")) {
            final Uri uri = intent.getParcelableExtra("image");
            if (uri != null) {
                String mime = MimeUtils.guessMimeTypeFromUri(this, uri);
                items.add(new ViewerItem(uri, mime != null ? mime : "image/*"));
            }
        } else if (intent.hasExtra("video")) {
            final Uri uri = intent.getParcelableExtra("video");
            if (uri != null) {
                String mime = MimeUtils.guessMimeTypeFromUri(this, uri);
                items.add(new ViewerItem(uri, mime != null && mime.startsWith("video/") ? mime : "video/*"));
            }
        }
    }

    private void onMediaPageSelected(final int position) {
        if (!viewerInitialized || position < 0 || position >= items.size()) {
            return;
        }
        currentIndex = position;
        final ViewerItem item = items.get(position);
        mFileUri = item.uri;
        mFile = item.localFile();
        isVideo = item.isVideo();
        isImage = !isVideo;
        releasePlayerForPageChange();
        currentVideoView = null;
        if (isVideo) {
            final MediaPage page = pages.get(position);
            if (page == null) {
                binding.mediaPager.post(() -> {
                    if (currentIndex == position) onMediaPageSelected(position);
                });
                return;
            }
            page.image.setVisibility(View.GONE);
            page.video.setVisibility(View.VISIBLE);
            currentVideoView = page.video;
            DisplayVideo(item.uri, page.video, position);
        } else {
            final MediaPage page = pages.get(position);
            if (page != null) {
                page.video.setVisibility(View.GONE);
                page.image.setVisibility(View.VISIBLE);
            }
            if (mFile != null && mFile.exists() && mFile.length() > 0) {
                final BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(mFile.getAbsolutePath(), options);
                height = options.outHeight;
                width = options.outWidth;
                if (width > 0 && height > 0) {
                    aspect = new Rational(width, height);
                    rotation = getRotation(Uri.fromFile(mFile));
                    if (useAutoRotateScreen()) {
                        rotateScreen(width, height, rotation);
                    }
                }
            }
        }
        setupSpeedDial();
    }

    private void setupSpeedDial() {
        binding.speedDial.clearActionItems();
        if (isDeletableFile(mFile)) {
            binding.speedDial.addActionItem(new SpeedDialActionItem.Builder(R.id.action_delete, R.drawable.ic_delete_white_24dp)
                    .setLabel(R.string.action_delete)
                    .setFabImageTintColor(ContextCompat.getColor(this, R.color.white))
                    .create());
        }
        binding.speedDial.addActionItem(new SpeedDialActionItem.Builder(R.id.action_open, R.drawable.ic_open_in_new_white_24dp)
                .setLabel(R.string.open_with)
                .setFabImageTintColor(ContextCompat.getColor(this, R.color.white))
                .create());
        binding.speedDial.addActionItem(new SpeedDialActionItem.Builder(R.id.action_share, R.drawable.ic_share_white_24dp)
                .setLabel(R.string.share)
                .setFabImageTintColor(ContextCompat.getColor(this, R.color.white))
                .create());
        binding.speedDial.setOnActionSelectedListener(actionItem -> {
            switch (actionItem.getId()) {
                case R.id.action_share:
                    share();
                    break;
                case R.id.action_open:
                    open();
                    break;
                case R.id.action_delete:
                    deleteFile();
                    break;
                default:
                    return false;
            }
            return false;
        });
        binding.speedDial.getMainFab().setSupportImageTintList(ColorStateList.valueOf(getResources().getColor(R.color.realwhite)));
    }

    private void toggleFAB() {
        if (binding.speedDial.isShown()) {
            hideFAB();
        } else {
            showFAB();
        }
    }

    private void releasePlayerForPageChange() {
        if (player != null) {
            try {
                if (isPlaying()) {
                    player.stop();
                }
            } catch (Exception ignored) {
            }
            if (currentVideoView != null) {
                currentVideoView.setPlayer(null);
            }
            player.release();
            player = null;
        }
    }

    private void DisplayVideo(final Uri uri, final StyledPlayerView videoView, final int position) {
        new Thread(() -> {
            int videoHeight = 0;
            int videoWidth = 0;
            int videoRotation = 0;
            try {
                final MediaMetadataRetriever retriever = new MediaMetadataRetriever();
                // A remote source is not accepted by setDataSource(Context, Uri); the player can still
                // stream it, so the size is simply left unknown and the player fills the screen.
                if ("file".equalsIgnoreCase(uri.getScheme())) {
                    retriever.setDataSource(this, uri);
                } else {
                    retriever.setDataSource(uri.toString(), new HashMap<>());
                }
                Bitmap bitmap = null;
                try {
                    bitmap = retriever.getFrameAtTime(0);
                    videoHeight = bitmap.getHeight();
                    videoWidth = bitmap.getWidth();
                } catch (Exception e) {
                    videoHeight = Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                    videoWidth = Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                } finally {
                    if (bitmap != null) {
                        bitmap.recycle();
                    }
                }
                try {
                    videoRotation = Integer.parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
                } catch (Exception e) {
                    videoRotation = 0;
                }
                retriever.release();
            } catch (final Exception e) {
                // No metadata (an http source the retriever cannot open, or a stream without a
                // decodable frame). The video itself may still play, so do not bail out to an
                // external app on this alone — initializePlayer decides if the media is really bad.
                Log.d(Config.LOGTAG, "could not read video metadata for " + uri + ": " + e.getMessage());
            }
            final int finalHeight = videoHeight;
            final int finalWidth = videoWidth;
            final int finalRotation = videoRotation;
            runOnUiThread(() -> {
                if (currentIndex != position || currentVideoView != videoView) {
                    return;
                }
                height = finalHeight;
                width = finalWidth;
                rotation = finalRotation;
                if (width > 0 && height > 0) {
                    aspect = new Rational(width, height);
                    if (useAutoRotateScreen()) {
                        rotateScreen(width, height, rotation);
                    }
                }
                initializePlayer(uri, videoView);
            });
        }).start();
    }

    private void initializePlayer(final Uri uri, final StyledPlayerView videoView) {
        try {
            if (currentVideoView != videoView) {
                return;
            }
            videoView.setVisibility(View.VISIBLE);
            player = new ExoPlayer.Builder(this).build();
            player.addListener(new Player.Listener() {
                @Override
                public void onIsPlayingChanged(boolean isPlaying) {
                    Player.Listener.super.onIsPlayingChanged(isPlaying);
                    if (isPlaying) {
                        hideFAB();
                    } else {
                        if (Compatibility.runsTwentyFour() && isInPictureInPictureMode()) {
                            hideFAB();
                        } else {
                            showFAB();
                        }
                    }
                }

                @Override
                public void onPlayerError(PlaybackException error) {
                    open();
                }
            });
            player.setRepeatMode(Player.REPEAT_MODE_OFF);
            videoView.setPlayer(player);
            player.setMediaItem(MediaItem.fromUri(uri));
            player.prepare();
            player.setPlayWhenReady(true);
            final MediaSessionCompat session = new MediaSessionCompat(this, getPackageName());
            final MediaSessionConnector connector = new MediaSessionConnector(session);
            connector.setPlayer(player);
            session.setActive(true);
            requestAudioFocus();
            setVolumeControlStream(AudioManager.STREAM_MUSIC);
//            binding.messageVideoView.setOnTouchListener((view, motionEvent) -> gestureDetector.onTouchEvent(motionEvent));
        } catch (Exception e) {
            e.printStackTrace();
            open();
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.N)
    private void PIPVideo() {
        try {
            if (currentVideoView != null) {
                currentVideoView.hideController();
            }
            binding.speedDial.setVisibility(View.GONE);
            if (supportsPIP()) {
                if (Compatibility.runsTwentySix()) {
                    final Rational rational = new Rational(width, height);
                    final Rational clippedRational = Rationals.clip(rational);
                    final PictureInPictureParams params = new PictureInPictureParams.Builder()
                            .setAspectRatio(clippedRational)
                            .build();
                    this.enterPictureInPictureMode(params);
                } else {
                    this.enterPictureInPictureMode();
                }
            }
        } catch (final IllegalStateException e) {
            // this sometimes happens on Samsung phones (possibly when Knox is enabled)
            Log.w(Config.LOGTAG, "unable to enter picture in picture mode", e);
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        if (isInPictureInPictureMode) {
            startPlayer();
            hideFAB();
        } else {
            showFAB();
        }
    }

    private void releaseAudiFocus() {
        AudioManager am = (AudioManager) this.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            am.abandonAudioFocus(this);
        }
    }

    private void requestAudioFocus() {
        AudioManager am = (AudioManager) this.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            am.requestAudioFocus(this,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        }
    }

    @Override
    public void onBackPressed() {
        if (isVideo && isPlaying() && supportsPIP()) {
            PIPVideo();
        } else {
            super.onBackPressed();
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.N)
    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (isVideo) {
            PIPVideo();
        }
    }

    private int getRotation(Uri image) {
        try (final InputStream is = this.getContentResolver().openInputStream(image)) {
            return is == null ? 0 : FileBackend.getRotation(is);
        } catch (final Exception e) {
            return 0;
        }
    }

    private void rotateScreen(final int width, final int height, final int rotation) {
        if (width > height) {
            if (rotation == 0 || rotation == 180) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            } else {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
            }
        } else {
            if (rotation == 90 || rotation == 270) {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
            } else {
                setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT);
            }
        }
    }

    private void pausePlayer() {
        if (player != null && isVideo && isPlaying()) {
            player.setPlayWhenReady(false);
            player.getPlaybackState();
            if (Compatibility.runsTwentyFour() && isInPictureInPictureMode()) {
                hideFAB();
            } else {
                showFAB();
            }
        }
    }

    private void startPlayer() {
        if (player != null && isVideo && !isPlaying()) {
            player.setPlayWhenReady(true);
            player.getPlaybackState();
            hideFAB();
        }
    }

    private void stopPlayer() {
        if (player != null && isVideo) {
            if (supportsPIP()) {
                finishAndRemoveTask();
            }
            if (isPlaying()) {
                player.stop();
            }
            if (currentVideoView != null) {
                currentVideoView.setPlayer(null);
            }
            player.release();
            player = null;
            currentVideoView = null;
            if (Compatibility.runsTwentyFour() && isInPictureInPictureMode()) {
                hideFAB();
            } else {
                showFAB();
            }
        }
    }

    private boolean isPlaying() {
        return player != null
                && player.getPlaybackState() != Player.STATE_ENDED
                && player.getPlaybackState() != Player.STATE_IDLE
                && player.getPlayWhenReady();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
    }

    @Override
    public void onResume() {
        WindowManager.LayoutParams layout = getWindow().getAttributes();
        if (useMaxBrightness()) {
            layout.screenBrightness = 1;
        }
        getWindow().setAttributes(layout);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!isPlaying()) {
            showFAB();
        } else {
            hideFAB();
        }
        if (!isPlaying()) {
            startPlayer();
        }
        super.onResume();
    }

    @Override
    public void onPause() {
        if (Compatibility.runsTwentyFour() && isInPictureInPictureMode()) {
            startPlayer();
        } else {
            pausePlayer();
        }
        WindowManager.LayoutParams layout = getWindow().getAttributes();
        if (useMaxBrightness()) {
            layout.screenBrightness = -1;
        }
        getWindow().setAttributes(layout);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(oldOrientation);
        super.onPause();
    }

    @Override
    public void onStop() {
        stopPlayer();
        releaseAudiFocus();
        WindowManager.LayoutParams layout = getWindow().getAttributes();
        if (useMaxBrightness()) {
            layout.screenBrightness = -1;
        }
        getWindow().setAttributes(layout);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setRequestedOrientation(oldOrientation);
        super.onStop();
    }

    @Override
    protected void onBackendConnected() {

    }

    public boolean useMaxBrightness() {
        return getPreferences().getBoolean("use_max_brightness", getResources().getBoolean(R.bool.use_max_brightness));
    }

    public boolean useAutoRotateScreen() {
        return getPreferences().getBoolean("use_auto_rotate", getResources().getBoolean(R.bool.auto_rotate));
    }

    public SharedPreferences getPreferences() {
        return PreferenceManager.getDefaultSharedPreferences(getApplicationContext());
    }

    @Override
    public void onAudioFocusChange(int focusChange) {
        if (focusChange == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            Log.i(Config.LOGTAG, "Audio focus granted.");
        } else if (focusChange == AudioManager.AUDIOFOCUS_REQUEST_FAILED) {
            Log.i(Config.LOGTAG, "Audio focus failed.");
        }
    }

    private boolean isDeletableFile(File file) {
        if (file == null) {
            return false;
        }
        return (!file.toString().startsWith("/") || file.toString().contains(getConversationsDirectory(this, "null").getAbsolutePath()));
    }

    private void showFAB() {
        binding.speedDial.show();
    }

    private void hideFAB() {
        binding.speedDial.hide();
    }

    private boolean supportsPIP() {
        if (Compatibility.runsTwentyFour()) {
            return this.getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        } else {
            return false;
        }
    }
}