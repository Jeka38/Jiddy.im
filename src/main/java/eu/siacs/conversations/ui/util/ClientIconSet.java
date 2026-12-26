package eu.siacs.conversations.ui.util;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.LruCache;
import android.widget.ImageView;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.utils.FileUtils;

/**
 * Client icons loaded from user supplied Psi+ {@code .jisp}/{@code .zip} icon packs.
 *
 * <p>Only the PNG files and the {@code icondef.xml} mapping stored inside the pack are used. An
 * icon pack imported from the settings is kept in the app-private {@code client_icons} directory;
 * packs placed in {@code Download/Jiddy/client_icons} are also picked up. Files are reloaded when
 * they change.
 */
public final class ClientIconSet {
    private static final String ICONDEF_FILE = "icondef.xml";
    private static final String DIRECTORY = "client_icons";
    private static final String DEFAULT_DIRECTORY = "client_icons_default";
    private static final String DEFAULT_PACK_ASSET = "client_icons/full-clients22.jisp";
    private static final String DEFAULT_PACK_FILE = "full-clients22.jisp";
    private static final String IMPORT_TEMP_SUFFIX = ".import";
    private static final long CHECK_INTERVAL_MS = 1000L;
    private static final int MAX_ICON_BYTES = 2 * 1024 * 1024;
    private static final long MAX_IMPORTED_ARCHIVE_BYTES = 64 * 1024 * 1024L;
    private static final int MAX_SCAN_DEPTH = 3;
    private static final int TARGET_ICON_SIZE = 64;
    private static final String[] IMAGE_EXTENSIONS = {".png", ".webp", ".jpg", ".jpeg"};

    private static ClientIconSet instance;

    private final Context context;
    private final LruCache<String, Bitmap> bitmapCache = new LruCache<>(256);
    private final List<IconRule> rules = new ArrayList<>();
    private final Map<String, IconRef> icons = new HashMap<>();
    private final Map<String, IconRef> iconsByNormalizedName = new HashMap<>();
    private final Set<String> iconKeys = new HashSet<>();
    private final List<ZipFile> openArchives = new ArrayList<>();
    private String signature;
    private long lastCheck;

    private ClientIconSet(final Context context) {
        this.context = context.getApplicationContext();
        ensureBundledPack();
        this.signature = computeSignature();
        loadExternal();
    }

    public static synchronized ClientIconSet get(final Context context) {
        if (instance == null) {
            instance = new ClientIconSet(context);
        }
        return instance;
    }

    /** Folder scanned for hand-installed icon packs (hot-swapped when files change). */
    public static File getExternalDirectory(final Context context) {
        final File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        return new File(new File(downloads, "Jiddy"), DIRECTORY);
    }

    /** App-private folder where an icon pack picked in the settings is imported. */
    public static File getImportedDirectory(final Context context) {
        return new File(context.getFilesDir(), DIRECTORY);
    }

    /** App-private folder holding the bundled default Psi+ icon pack. */
    private static File getDefaultDirectory(final Context context) {
        return new File(context.getFilesDir(), DEFAULT_DIRECTORY);
    }

    /** Extracts the bundled default icon pack once so it can be read as a regular archive. */
    @Nullable
    private File ensureBundledPack() {
        final File directory = getDefaultDirectory(context);
        final File target = new File(directory, DEFAULT_PACK_FILE);
        if (target.isFile() && target.length() > 0) {
            return target;
        }
        try {
            if (!directory.isDirectory() && !directory.mkdirs()) {
                throw new IOException("Could not create bundled icon directory");
            }
            final File temp = new File(directory, DEFAULT_PACK_FILE + IMPORT_TEMP_SUFFIX);
            if (temp.exists()) {
                temp.delete();
            }
            try (InputStream inputStream = context.getAssets().open(DEFAULT_PACK_ASSET);
                 FileOutputStream outputStream = new FileOutputStream(temp)) {
                final byte[] buffer = new byte[8192];
                int read;
                while ((read = inputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, read);
                }
            }
            if (target.exists() && !target.delete()) {
                temp.delete();
                throw new IOException("Could not replace bundled icon pack");
            }
            if (!temp.renameTo(target)) {
                temp.delete();
                throw new IOException("Could not install bundled icon pack");
            }
            return target;
        } catch (IOException e) {
            Log.w(Config.LOGTAG, "could not load bundled client icon pack", e);
            return null;
        }
    }

    /**
     * Copies a {@code .jisp}/{@code .zip} pack selected by the user into the imported directory,
     * replacing the previous imported pack only after the archive validated.
     *
     * @return the number of icons loaded after the refresh
     */
    public static int importIconSet(final Context context, final Uri uri) throws IOException {
        final Context appContext = context.getApplicationContext();
        final File target = getImportedDirectory(appContext);
        final File temp = new File(appContext.getFilesDir(), DIRECTORY + IMPORT_TEMP_SUFFIX);
        if (temp.exists()) {
            temp.delete();
        }
        final String fileName = archiveFileName(appContext, uri);
        try (InputStream inputStream = appContext.getContentResolver().openInputStream(uri)) {
            if (inputStream == null) {
                throw new IOException("Could not open selected icon pack");
            }
            try (FileOutputStream outputStream = new FileOutputStream(temp)) {
                final byte[] buffer = new byte[8192];
                long total = 0;
                int read;
                while ((read = inputStream.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_IMPORTED_ARCHIVE_BYTES) {
                        temp.delete();
                        throw new IOException("Icon pack is too large");
                    }
                    outputStream.write(buffer, 0, read);
                }
            }
        }
        try {
            validateArchive(temp);
        } catch (IOException e) {
            temp.delete();
            throw e;
        }
        if (target.exists()) {
            FileUtils.deleteContents(target);
            target.delete();
        }
        if (!target.mkdirs() && !target.isDirectory()) {
            temp.delete();
            throw new IOException("Could not create icon pack folder");
        }
        final File destination = new File(target, fileName);
        if (!temp.renameTo(destination)) {
            temp.delete();
            throw new IOException("Could not install client icon pack");
        }
        final ClientIconSet iconSet = get(appContext);
        iconSet.refreshIfChanged(true);
        return iconSet.getIconCount();
    }

    /** Rejects a file that is not a ZIP/JISP pack with icondef.xml and at least one PNG. */
    private static void validateArchive(final File archive) throws IOException {
        try (ZipFile zip = new ZipFile(archive)) {
            int images = 0;
            boolean hasIconDef = false;
            for (ZipEntry entry : Collections.list(zip.entries())) {
                if (entry == null || entry.isDirectory()) {
                    continue;
                }
                final String name = entry.getName().replace('\\', '/').toLowerCase(Locale.ROOT);
                if (name.startsWith("__macosx/") || name.contains("/__macosx/")) {
                    continue;
                }
                final String base = ClientIconParser.baseName(name);
                if (base.startsWith(".")) {
                    continue;
                }
                if (ICONDEF_FILE.equalsIgnoreCase(base)) {
                    hasIconDef = true;
                } else if (ClientIconParser.isImageFile(base)) {
                    images++;
                }
            }
            if (!hasIconDef) {
                throw new IOException("No icondef.xml found in the selected pack");
            }
            if (images == 0) {
                throw new IOException("No PNG icons found in the selected pack");
            }
        }
    }

    /** File name for the imported pack, limited to characters that are safe on every ROM. */
    private static String archiveFileName(final Context context, final Uri uri) {
        String name = null;
        try (Cursor cursor = context.getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                final int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (index >= 0) {
                    name = cursor.getString(index);
                }
            }
        } catch (Exception e) {
            Log.w(Config.LOGTAG, "could not read icon pack file name", e);
        }
        if (name == null) {
            name = uri.getLastPathSegment();
        }
        if (name != null) {
            final int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
            if (slash >= 0) {
                name = name.substring(slash + 1);
            }
            final StringBuilder sanitized = new StringBuilder(name.length());
            for (int i = 0; i < name.length(); i++) {
                final char c = name.charAt(i);
                sanitized.append(Character.isLetterOrDigit(c) || c == '.' || c == '-' || c == '_' ? c : '_');
            }
            name = sanitized.toString();
        }
        if (name == null || name.isEmpty()) {
            name = "iconset.jisp";
        }
        return isArchive(name) ? name : name + ".jisp";
    }

    /**
     * Checks whether the icon pack folders changed and reloads them. Cheap enough to call whenever
     * an icon is bound; the folders are only inspected once per second.
     *
     * @return true when the set was reloaded
     */
    public synchronized boolean refreshIfChanged(final boolean force) {
        final long now = SystemClock.elapsedRealtime();
        if (!force && lastCheck != 0 && now - lastCheck < CHECK_INTERVAL_MS) {
            return false;
        }
        lastCheck = now;
        final String current = computeSignature();
        if (!force && current.equals(signature)) {
            return false;
        }
        signature = current;
        bitmapCache.evictAll();
        loadExternal();
        Log.d(Config.LOGTAG, "reloaded client iconset (" + getIconCount() + " icons, " + rules.size() + " rules)");
        return true;
    }

    public synchronized int getIconCount() {
        return iconKeys.size();
    }

    public synchronized boolean apply(final ImageView imageView, @Nullable final Candidates candidates) {
        if (imageView == null || candidates == null || candidates.isEmpty()) {
            return false;
        }
        refreshIfChanged(false);
        final IconRef icon = findIcon(candidates);
        if (icon == null) {
            return false;
        }
        final Bitmap bitmap = getBitmap(icon);
        if (bitmap == null) {
            return false;
        }
        imageView.setImageBitmap(bitmap);
        return true;
    }

    /**
     * Client identifiers split by confidence: a software version or advertised identity name is a
     * much stronger signal than an arbitrary resource or a caps hash.
     */
    public static final class Candidates {
        private final Set<String> strong = new HashSet<>();
        private final Set<String> weak = new HashSet<>();

        public void addStrong(@Nullable final String value) {
            add(strong, value);
        }

        public void addWeak(@Nullable final String value) {
            add(weak, value);
        }

        public void addAll(final Candidates other) {
            if (other == null) {
                return;
            }
            strong.addAll(other.strong);
            weak.addAll(other.weak);
        }

        private boolean isEmpty() {
            return strong.isEmpty() && weak.isEmpty();
        }

        private static void add(final Set<String> target, @Nullable final String value) {
            final String normalized = ClientIconParser.normalize(value);
            if (!normalized.isEmpty()) {
                target.add(normalized);
            }
        }
    }

    private void loadExternal() {
        closeArchives();
        rules.clear();
        icons.clear();
        iconsByNormalizedName.clear();
        iconKeys.clear();
        // The bundled Psi+ default pack provides the base icon set. The app-private imported
        // pack overrides it, and the public Download folder is processed last and therefore wins
        // on equal matches and on files with the same name.
        final File bundledPack = ensureBundledPack();
        if (bundledPack != null) {
            loadArchive(bundledPack);
        }
        scanDirectory(getImportedDirectory(context), 0);
        scanDirectory(getExternalDirectory(context), 0);
    }

    private void scanDirectory(final File directory, final int depth) {
        if (directory == null || !directory.isDirectory() || depth > MAX_SCAN_DEPTH) {
            return;
        }
        final File[] listed;
        try {
            listed = directory.listFiles();
        } catch (Exception e) {
            return;
        }
        if (listed == null || listed.length == 0) {
            return;
        }
        final List<File> files = new ArrayList<>(Arrays.asList(listed));
        Collections.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        // Unpacked Psi+ iconset folder: PNG files plus icondef.xml in the same folder.
        for (File file : files) {
            if (file.isFile() && ClientIconParser.isImageFile(file.getName())) {
                registerIcon(file.getName(), new IconRef(file.getAbsolutePath(), file, null, null));
            }
        }
        for (File file : files) {
            if (file.isFile() && ICONDEF_FILE.equalsIgnoreCase(file.getName())) {
                try (InputStream inputStream = new FileInputStream(file)) {
                    addEntries(ClientIconParser.parseIconDef(inputStream));
                } catch (Exception e) {
                    Log.w(Config.LOGTAG, "could not parse " + file.getAbsolutePath(), e);
                }
            }
        }
        for (File file : files) {
            if (file.isFile() && isArchive(file.getName())) {
                loadArchive(file);
            }
        }
        for (File file : files) {
            if (file.isDirectory() && !file.getName().startsWith(".")
                    && !"__MACOSX".equalsIgnoreCase(file.getName())) {
                scanDirectory(file, depth + 1);
            }
        }
    }

    private void addEntries(final List<ClientIconParser.Entry> entries) {
        for (ClientIconParser.Entry entry : entries) {
            final IconRef icon = resolveIcon(entry.iconName, entry.fileName);
            if (icon == null) {
                continue;
            }
            final Set<String> matchers = new HashSet<>(entry.matchers);
            final String iconToken = ClientIconParser.normalize(entry.iconName);
            if (!iconToken.isEmpty()) {
                matchers.add(iconToken);
            }
            if (!matchers.isEmpty()) {
                rules.add(new IconRule(icon, matchers));
            }
        }
    }

    private void loadArchive(final File archiveFile) {
        ZipFile zip;
        try {
            zip = new ZipFile(archiveFile);
        } catch (IOException e) {
            Log.w(Config.LOGTAG, "could not open icon pack " + archiveFile.getAbsolutePath(), e);
            return;
        }
        openArchives.add(zip);
        final List<ZipEntry> images = new ArrayList<>();
        final List<ZipEntry> iconDefEntries = new ArrayList<>();
        try {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                if (entry == null || entry.isDirectory()) {
                    continue;
                }
                final String name = entry.getName().replace('\\', '/');
                final String lower = name.toLowerCase(Locale.ROOT);
                if (lower.startsWith("__macosx/") || lower.contains("/__macosx/")) {
                    continue;
                }
                final String base = ClientIconParser.baseName(name);
                if (base.isEmpty() || base.startsWith(".")) {
                    continue;
                }
                if (ClientIconParser.isImageFile(base)) {
                    images.add(entry);
                } else if (ICONDEF_FILE.equalsIgnoreCase(base)) {
                    iconDefEntries.add(entry);
                }
            }
            images.sort(Comparator.comparing(ZipEntry::getName, String.CASE_INSENSITIVE_ORDER));
            for (ZipEntry entry : images) {
                final String entryName = entry.getName();
                final String base = ClientIconParser.baseName(entryName);
                registerIcon(base, new IconRef(zipKey(archiveFile, entryName), null, zip, entryName));
            }
            for (ZipEntry entry : iconDefEntries) {
                try (InputStream inputStream = zip.getInputStream(entry)) {
                    addEntries(ClientIconParser.parseIconDef(inputStream));
                } catch (Exception e) {
                    Log.w(Config.LOGTAG, "could not parse " + entry.getName() + " in " + archiveFile.getName(), e);
                }
            }
        } catch (Exception e) {
            Log.w(Config.LOGTAG, "could not read icon pack " + archiveFile.getAbsolutePath(), e);
        }
    }

    private void registerIcon(final String fileName, final IconRef ref) {
        if (fileName == null || fileName.isEmpty()) {
            return;
        }
        final String lower = fileName.toLowerCase(Locale.ROOT);
        final IconRef previous = icons.put(lower, ref);
        if (previous != null) {
            iconKeys.remove(previous.key);
        }
        final String normalized = ClientIconParser.normalize(ClientIconParser.stripExtension(fileName));
        if (!normalized.isEmpty()) {
            iconsByNormalizedName.put(normalized, ref);
        }
        iconKeys.add(ref.key);
    }

    @Nullable
    private IconRef resolveIcon(final String iconName, @Nullable final String preferredFile) {
        if (preferredFile != null && !preferredFile.isEmpty()) {
            final String base = ClientIconParser.baseName(preferredFile);
            if (!base.isEmpty()) {
                final IconRef direct = icons.get(base.toLowerCase(Locale.ROOT));
                if (direct != null) {
                    return direct;
                }
            }
        }
        final String normalized = ClientIconParser.normalize(iconName);
        if (!normalized.isEmpty()) {
            final IconRef normalizedMatch = iconsByNormalizedName.get(normalized);
            if (normalizedMatch != null) {
                return normalizedMatch;
            }
        }
        if (iconName != null && ClientIconParser.isImageFile(iconName)) {
            final IconRef exact = icons.get(iconName.toLowerCase(Locale.ROOT));
            if (exact != null) {
                return exact;
            }
        }
        for (String extension : IMAGE_EXTENSIONS) {
            final IconRef ref = icons.get((iconName + extension).toLowerCase(Locale.ROOT));
            if (ref != null) {
                return ref;
            }
        }
        return null;
    }

    @Nullable
    private IconRef findIcon(final Candidates candidates) {
        if (candidates.isEmpty()) {
            return null;
        }
        IconRule bestRule = null;
        int bestScore = 0;
        for (IconRule rule : rules) {
            final int score = score(rule, candidates);
            // A later rule (the public folder, or a later pack) wins ties over an earlier one.
            if (score >= bestScore && score > 0) {
                bestScore = score;
                bestRule = rule;
            }
        }
        if (bestRule != null) {
            return bestRule.icon;
        }
        // Filename fallback: icons in the pack work even if icondef.xml omitted them.
        for (String candidate : candidates.strong) {
            final IconRef icon = iconsByNormalizedName.get(candidate);
            if (icon != null) {
                return icon;
            }
        }
        for (String candidate : candidates.weak) {
            final IconRef icon = iconsByNormalizedName.get(candidate);
            if (icon != null) {
                return icon;
            }
        }
        return null;
    }

    private static int score(final IconRule rule, final Candidates candidates) {
        int best = 0;
        for (String matcher : rule.matchers) {
            if (matcher.length() < 2) {
                continue;
            }
            for (String candidate : candidates.strong) {
                final int current = scorePair(matcher, candidate, 20000, 10000, 3000);
                if (current > best) {
                    best = current;
                }
            }
            for (String candidate : candidates.weak) {
                final int current = scorePair(matcher, candidate, 2000, 1000, 300);
                if (current > best) {
                    best = current;
                }
            }
        }
        return best;
    }

    private static int scorePair(final String matcher, final String candidate,
                                 final int exactBase, final int containsBase, final int reverseBase) {
        if (candidate.length() < 2) {
            return 0;
        }
        if (matcher.equals(candidate)) {
            return exactBase + matcher.length();
        }
        if (matcher.length() >= 3) {
            final int at = candidate.indexOf(matcher);
            if (at == 0) {
                // "Jiddy 1.0.21 (Android 16 @ …)" is Jiddy, not Android.
                return containsBase + 2000 + matcher.length();
            }
            if (at > 0) {
                final int penalty = Math.min(at * 5, containsBase / 4);
                return containsBase + matcher.length() - penalty;
            }
        }
        if (candidate.length() >= 4 && matcher.contains(candidate)) {
            return reverseBase + candidate.length();
        }
        return 0;
    }

    @Nullable
    private Bitmap getBitmap(final IconRef icon) {
        final Bitmap cached = bitmapCache.get(icon.key);
        if (cached != null) {
            return cached;
        }
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        decode(icon, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            return null;
        }
        options.inJustDecodeBounds = false;
        options.inSampleSize = calculateSampleSize(options.outWidth, options.outHeight);
        // Psi+ icons are small mdpi images; treat them like drawable resources so they keep the
        // same physical size on high-density screens.
        options.inScaled = true;
        options.inDensity = DisplayMetrics.DENSITY_MEDIUM;
        options.inTargetDensity = context.getResources().getDisplayMetrics().densityDpi;
        final Bitmap bitmap = decode(icon, options);
        if (bitmap != null) {
            bitmapCache.put(icon.key, bitmap);
        }
        return bitmap;
    }

    @Nullable
    private Bitmap decode(final IconRef icon, final BitmapFactory.Options options) {
        try {
            if (icon.file != null) {
                final File file = icon.file;
                if (!file.isFile() || file.length() > MAX_ICON_BYTES) {
                    return null;
                }
                return BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            }
            if (icon.zip != null && icon.entryName != null) {
                final ZipEntry entry = icon.zip.getEntry(icon.entryName);
                if (entry == null || entry.isDirectory() || entry.getSize() > MAX_ICON_BYTES) {
                    return null;
                }
                try (InputStream inputStream = icon.zip.getInputStream(entry)) {
                    final byte[] bytes = readBounded(inputStream, MAX_ICON_BYTES);
                    if (bytes == null) {
                        return null;
                    }
                    return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                }
            }
        } catch (Exception e) {
            Log.w(Config.LOGTAG, "could not decode client icon " + icon.key, e);
        }
        return null;
    }

    @Nullable
    private static byte[] readBounded(final InputStream inputStream, final int limit) throws IOException {
        final java.io.ByteArrayOutputStream outputStream = new java.io.ByteArrayOutputStream();
        final byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = inputStream.read(buffer)) != -1) {
            total += read;
            if (total > limit) {
                return null;
            }
            outputStream.write(buffer, 0, read);
        }
        return outputStream.toByteArray();
    }

    private void closeArchives() {
        for (ZipFile zip : openArchives) {
            try {
                zip.close();
            } catch (IOException ignored) {
            }
        }
        openArchives.clear();
    }

    private static int calculateSampleSize(final int width, final int height) {
        int sampleSize = 1;
        int halfWidth = width / 2;
        int halfHeight = height / 2;
        while (halfWidth / sampleSize >= TARGET_ICON_SIZE && halfHeight / sampleSize >= TARGET_ICON_SIZE) {
            sampleSize *= 2;
        }
        return sampleSize;
    }

    private static boolean isArchive(final String name) {
        final String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jisp") || lower.endsWith(".zip");
    }

    private static String zipKey(final File archiveFile, final String entryName) {
        return archiveFile.getAbsolutePath() + "!" + entryName;
    }

    private String computeSignature() {
        final StringBuilder builder = new StringBuilder();
        for (File directory : Arrays.asList(getImportedDirectory(context), getExternalDirectory(context))) {
            appendSignature(builder, directory, "", 0);
        }
        return builder.toString();
    }

    private static void appendSignature(final StringBuilder builder, final File directory,
                                        final String path, final int depth) {
        if (directory == null || !directory.isDirectory() || depth > MAX_SCAN_DEPTH) {
            return;
        }
        builder.append(path).append(':').append(directory.lastModified()).append(';');
        final File[] listed;
        try {
            listed = directory.listFiles();
        } catch (Exception e) {
            return;
        }
        if (listed == null) {
            return;
        }
        final List<File> files = new ArrayList<>(Arrays.asList(listed));
        Collections.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File file : files) {
            if (file.isDirectory()) {
                appendSignature(builder, file, path + file.getName() + "/", depth + 1);
            } else {
                builder.append(path).append(file.getName()).append(':')
                        .append(file.lastModified()).append(':').append(file.length()).append(';');
            }
        }
    }

    private static final class IconRule {
        private final IconRef icon;
        private final Set<String> matchers;

        private IconRule(final IconRef icon, final Set<String> matchers) {
            this.icon = icon;
            this.matchers = matchers;
        }
    }

    private static final class IconRef {
        private final String key;
        @Nullable
        private final File file;
        @Nullable
        private final ZipFile zip;
        @Nullable
        private final String entryName;

        private IconRef(final String key, @Nullable final File file,
                        @Nullable final ZipFile zip, @Nullable final String entryName) {
            this.key = key;
            this.file = file;
            this.zip = zip;
            this.entryName = entryName;
        }
    }
}
