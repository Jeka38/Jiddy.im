package eu.siacs.conversations.ui;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;
import eu.siacs.conversations.persistance.FileBackend;
import eu.siacs.conversations.utils.UIHelper;
import me.drakeet.support.toast.ToastCompat;

/**
 * In-app file browser used by the "Choose file" attachment action.
 *
 * <p>Folder taps navigate into the folder; file taps toggle a checkbox and the chosen files stay
 * selected while the user walks through other folders. The bottom bar keeps the total count and
 * returns all selected files as a multi-item {@link ClipData}, which
 * {@link eu.siacs.conversations.ui.util.Attachment#extractAttachments} already understands.</p>
 */
public class LocalFilePickerActivity extends XmppActivity {

    private static final int REQUEST_STORAGE = 0x4f11;
    private static final String STATE_DIRECTORY = "directory";
    private static final String STATE_SELECTED = "selected";

    private File rootDirectory;
    private File currentDirectory;
    private final LinkedHashMap<String, File> selected = new LinkedHashMap<>();

    private RecyclerView listView;
    private TextView pathView;
    private TextView emptyView;
    private TextView permissionText;
    private TextView selectedCount;
    private View permissionView;
    private Button permissionButton;
    private Button attachButton;
    private FileListAdapter adapter;

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_local_file_picker);
        setSupportActionBar((Toolbar) findViewById(R.id.toolbar));
        configureActionBar(getSupportActionBar());
        if (getSupportActionBar() != null) {
            getSupportActionBar().setTitle(R.string.local_file_picker_title);
        }
        rootDirectory = Environment.getExternalStorageDirectory();
        listView = findViewById(R.id.local_file_list);
        pathView = findViewById(R.id.local_file_path);
        emptyView = findViewById(R.id.local_file_empty);
        permissionView = findViewById(R.id.local_file_permission);
        permissionText = findViewById(R.id.local_file_permission_text);
        permissionButton = findViewById(R.id.local_file_permission_button);
        selectedCount = findViewById(R.id.local_file_selected_count);
        attachButton = findViewById(R.id.local_file_attach);

        adapter = new FileListAdapter();
        listView.setLayoutManager(new LinearLayoutManager(this));
        listView.setAdapter(adapter);

        if (savedInstanceState != null) {
            final String savedDir = savedInstanceState.getString(STATE_DIRECTORY);
            if (savedDir != null) {
                final File restored = new File(savedDir);
                if (restored.isDirectory() && isWithinRoot(restored)) {
                    currentDirectory = restored;
                }
            }
            final ArrayList<String> savedSelected = savedInstanceState.getStringArrayList(STATE_SELECTED);
            if (savedSelected != null) {
                for (final String path : savedSelected) {
                    if (path != null && !path.isEmpty()) {
                        selected.put(path, new File(path));
                    }
                }
            }
        }

        permissionButton.setOnClickListener(v -> requestStorageAccess());
        attachButton.setOnClickListener(v -> finishWithSelection());
        updateSelectionBar();
    }

    @Override
    protected void onSaveInstanceState(@NonNull final Bundle outState) {
        super.onSaveInstanceState(outState);
        if (currentDirectory != null) {
            outState.putString(STATE_DIRECTORY, currentDirectory.getAbsolutePath());
        }
        outState.putStringArrayList(STATE_SELECTED, new ArrayList<>(selected.keySet()));
    }

    @Override
    public void onResume() {
        super.onResume();
        ensureStorageAccess();
    }

    @Override
    protected void refreshUiReal() {
    }

    @Override
    protected void onBackendConnected() {
    }

    @Override
    public boolean onOptionsItemSelected(final MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            if (!navigateUp()) {
                finish();
            }
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onBackPressed() {
        if (!navigateUp()) {
            super.onBackPressed();
        }
    }

    private boolean hasStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void ensureStorageAccess() {
        if (!hasStorageAccess()) {
            showPermissionView();
            return;
        }
        permissionView.setVisibility(View.GONE);
        listView.setVisibility(View.VISIBLE);
        pathView.setVisibility(View.VISIBLE);
        if (currentDirectory == null || !currentDirectory.isDirectory()
                || !isWithinRoot(currentDirectory)) {
            currentDirectory = rootDirectory;
        }
        updatePath();
        loadDirectory(currentDirectory);
    }

    private void showPermissionView() {
        pathView.setVisibility(View.GONE);
        listView.setVisibility(View.GONE);
        emptyView.setVisibility(View.GONE);
        permissionView.setVisibility(View.VISIBLE);
        permissionText.setText(R.string.local_file_picker_permission);
        permissionButton.setText(R.string.local_file_picker_grant);
    }

    private void requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                startActivity(new Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException e) {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
                } catch (ActivityNotFoundException ignored) {
                    ToastCompat.makeText(this, R.string.no_application_found, ToastCompat.LENGTH_LONG).show();
                }
            }
        } else {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_STORAGE);
        }
    }

    @Override
    public void onRequestPermissionsResult(final int requestCode,
                                           @NonNull final String[] permissions,
                                           @NonNull final int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE) {
            ensureStorageAccess();
        }
    }

    private boolean isWithinRoot(final File file) {
        if (file == null || rootDirectory == null) {
            return false;
        }
        final String root = rootDirectory.getAbsolutePath();
        final String path = file.getAbsolutePath();
        return path.equals(root) || path.startsWith(root + File.separator);
    }

    private boolean navigateUp() {
        if (currentDirectory == null || currentDirectory.equals(rootDirectory)) {
            return false;
        }
        final File parent = currentDirectory.getParentFile();
        if (parent == null || !isWithinRoot(parent)) {
            return false;
        }
        currentDirectory = parent;
        updatePath();
        loadDirectory(currentDirectory);
        return true;
    }

    private void updatePath() {
        if (currentDirectory == null || rootDirectory == null) {
            pathView.setText("");
            return;
        }
        final String root = rootDirectory.getAbsolutePath();
        final String path = currentDirectory.getAbsolutePath();
        if (path.equals(root)) {
            pathView.setText(R.string.internal_storage);
        } else if (path.startsWith(root + File.separator)) {
            pathView.setText(getString(R.string.internal_storage) + path.substring(root.length()));
        } else {
            pathView.setText(path);
        }
    }

    private void loadDirectory(final File directory) {
        if (directory == null) {
            return;
        }
        final String requestedPath = directory.getAbsolutePath();
        new Thread(() -> {
            final List<Entry> entries = new ArrayList<>();
            try {
                final File[] files = directory.listFiles();
                if (files != null) {
                    for (final File file : files) {
                        if (file == null) continue;
                        final String name = file.getName();
                        if (name.startsWith(".")) continue;
                        if (file.isDirectory()) {
                            entries.add(new Entry(file, true));
                        } else if (file.isFile() && file.canRead()) {
                            entries.add(new Entry(file, false));
                        }
                    }
                }
            } catch (Exception e) {
                Log.d(Config.LOGTAG, "unable to list " + directory + ": " + e.getMessage());
            }
            Collections.sort(entries, (a, b) -> {
                if (a.directory != b.directory) {
                    return a.directory ? -1 : 1;
                }
                return a.file.getName().compareToIgnoreCase(b.file.getName());
            });
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (currentDirectory == null
                        || !requestedPath.equals(currentDirectory.getAbsolutePath())) {
                    return;
                }
                adapter.submit(entries);
                emptyView.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
                listView.scrollToPosition(0);
            });
        }).start();
    }

    private void onEntryClicked(final Entry entry) {
        if (entry.directory) {
            currentDirectory = entry.file;
            updatePath();
            loadDirectory(entry.file);
            return;
        }
        final String key = entry.file.getAbsolutePath();
        if (selected.remove(key) == null) {
            selected.put(key, entry.file);
        }
        updateSelectionBar();
        adapter.notifyDataSetChanged();
    }

    private void updateSelectionBar() {
        selectedCount.setText(getString(R.string.local_file_picker_selected_count, selected.size()));
        attachButton.setEnabled(!selected.isEmpty());
        attachButton.setAlpha(selected.isEmpty() ? 0.5f : 1.0f);
    }

    private void finishWithSelection() {
        if (selected.isEmpty()) {
            return;
        }
        ClipData clipData = null;
        int count = 0;
        for (final File file : selected.values()) {
            if (!file.exists() || !file.isFile()) {
                continue;
            }
            final Uri uri;
            try {
                uri = FileBackend.getUriForFile(this, file);
            } catch (SecurityException e) {
                Log.d(Config.LOGTAG, "unable to share " + file + ": " + e.getMessage());
                continue;
            }
            if (clipData == null) {
                clipData = ClipData.newRawUri(file.getName(), uri);
            } else {
                clipData.addItem(new ClipData.Item(uri));
            }
            count++;
        }
        if (clipData == null || count == 0) {
            finish();
            return;
        }
        final Intent result = new Intent();
        result.setClipData(clipData);
        result.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        setResult(RESULT_OK, result);
        finish();
    }

    private static final class Entry {
        final File file;
        final boolean directory;

        Entry(final File file, final boolean directory) {
            this.file = file;
            this.directory = directory;
        }
    }

    private final class FileListAdapter extends RecyclerView.Adapter<FileListAdapter.ViewHolder> {

        private final List<Entry> entries = new ArrayList<>();

        void submit(final List<Entry> newEntries) {
            entries.clear();
            entries.addAll(newEntries);
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return entries.size();
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull final ViewGroup parent, final int viewType) {
            final View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_local_file, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull final ViewHolder holder, final int position) {
            final Entry entry = entries.get(position);
            holder.name.setText(entry.file.getName());
            holder.icon.setImageResource(entry.directory
                    ? R.drawable.ic_local_folder_24
                    : R.drawable.ic_local_file_24);
            if (entry.directory) {
                holder.details.setText(R.string.local_file_picker_folder);
                holder.checkBox.setVisibility(View.INVISIBLE);
            } else {
                holder.details.setText(UIHelper.filesizeToString(entry.file.length()));
                holder.checkBox.setVisibility(View.VISIBLE);
                holder.checkBox.setChecked(selected.containsKey(entry.file.getAbsolutePath()));
            }
            holder.itemView.setOnClickListener(v -> onEntryClicked(entry));
        }

        final class ViewHolder extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView name;
            final TextView details;
            final CheckBox checkBox;

            ViewHolder(final View itemView) {
                super(itemView);
                icon = itemView.findViewById(R.id.local_file_icon);
                name = itemView.findViewById(R.id.local_file_name);
                details = itemView.findViewById(R.id.local_file_details);
                checkBox = itemView.findViewById(R.id.local_file_checkbox);
            }
        }
    }
}
