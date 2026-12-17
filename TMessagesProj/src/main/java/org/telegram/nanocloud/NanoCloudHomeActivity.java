package org.telegram.nanocloud;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 100% pure custom post-login NanoCloud Mobile UI (Android):
 *   - Photos: Unified Local (MediaStore) + Cloud (photosStore) Google Photos timeline & folders
 *     with 3 backup status corner badges (Backed Up / Backing Up / Not Backed Up),
 *     3-mode backup filter (All / Backed Up / Not Backed Up), and Hide WhatsApp/Messenger toggle
 *   - Audios: Dedicated Audios hub with All Audios + Pinned Folders + Built-in MediaPlayer Preview
 *   - Drive: Google Drive-style search, clickable breadcrumbs, Manual & Auto-Sync
 *   - PC Files: File Explorer-style tree/path browser for Windows backups
 *   - Settings: Cloud 3-Map status, inline Recycle Bin (#deleted) & Restore, and native Log Out
 */
public class NanoCloudHomeActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int TAB_PHOTOS = 0;
    private static final int TAB_AUDIOS = 1;
    private static final int TAB_DRIVE = 2;
    private static final int TAB_PC_FILES = 3;
    private static final int TAB_SETTINGS = 4;

    private static final int REQ_UPLOAD_DRIVE_MANUAL = 9101;
    private static final int REQ_UPLOAD_DRIVE_AUTOSYNC = 9102;
    private static final int REQ_UPLOAD_PHOTO = 9103;
    private static final int REQ_UPLOAD_AUDIO = 9104;
    private static final int REQ_PERM_MEDIA = 9201;

    private static final int BACKUP_FILTER_ALL = 0;
    private static final int BACKUP_FILTER_BACKED_UP = 1;
    private static final int BACKUP_FILTER_NOT_BACKED_UP = 2;

    private static final String PREFS_NAME = "nanocloud_prefs";
    private static final String PREF_HIDE_MESSAGING = "hide_messaging_media";
    private static final String PREF_BACKUP_FILTER = "backup_status_filter";
    private static final String PREF_PINNED_AUDIO_FOLDERS = "pinned_audio_folders";

    private enum BackupState {
        BACKED_UP,
        BACKING_UP,
        NOT_BACKED_UP
    }

    private static final class GalleryEntry {
        String displayName;
        String folderName;
        long size;
        long mtime;
        String mimeType;
        boolean isVideo;
        boolean isAudio;
        Uri localUri;
        NanoCloudIndexStore.IndexNode cloudNode;
        BackupState state = BackupState.NOT_BACKED_UP;
    }

    private int activeTab = TAB_PHOTOS;
    private boolean photosShowFolders = false;
    private String selectedPhotoAlbum = null; // null | "__ALL__" | "__CAMERA__" | "__VIDEOS__" | "<folderName>"
    private String currentAudioFolder = null; // null (overview) | "__ALL__" | "<folderName>"
    private String currentDriveDir = "/";
    private String currentPcDir = "/";
    private boolean hideMessagingMedia = true;
    private int backupStatusFilter = BACKUP_FILTER_ALL;
    private boolean showRecycleInSettings = false;
    private boolean hasMediaPermission = false;
    private final Set<String> pinnedAudioFolders = new HashSet<>();
    private List<GalleryEntry> localDeviceMedia = Collections.emptyList();

    private String photosQuery = "";
    private String audiosQuery = "";
    private String driveQuery = "";
    private String pcQuery = "";
    private long serialCounter = System.currentTimeMillis() / 1000L;
    private boolean initialSyncStarted = false;

    private NanoCloudIndexStore photosStore;
    private NanoCloudIndexStore driveStore;
    private NanoCloudIndexStore fullPcStore;
    private File dataDir;

    private final Runnable[] debouncedSyncRunnables = new Runnable[3];

    private FrameLayout contentContainer;
    private final TextView[] tabButtons = new TextView[5];

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter nc = getNotificationCenter();
        nc.addObserver(this, NotificationCenter.messageReceivedByServer);
        nc.addObserver(this, NotificationCenter.fileLoaded);
        nc.addObserver(this, NotificationCenter.fileLoadFailed);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        NotificationCenter nc = getNotificationCenter();
        nc.removeObserver(this, NotificationCenter.messageReceivedByServer);
        nc.removeObserver(this, NotificationCenter.fileLoaded);
        nc.removeObserver(this, NotificationCenter.fileLoadFailed);
        for (Runnable r : debouncedSyncRunnables) {
            if (r != null) AndroidUtilities.cancelRunOnUIThread(r);
        }
        super.onFragmentDestroy();
    }

    @Override
    public View createView(Context context) {
        loadPreferences(context);
        initStores(context);

        actionBar.setTitle("NanoCloud");
        actionBar.setSubtitle("Unlimited Personal Cloud");
        actionBar.setBackButtonImage(0);
        actionBar.setAllowOverlayTitle(true);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));

        contentContainer = new FrameLayout(context);
        root.addView(contentContainer, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT, 0, 1.0f));

        View divider = new View(context);
        divider.setBackgroundColor(0x22888888);
        root.addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1));

        LinearLayout bottomBar = new LinearLayout(context);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setPadding(
                AndroidUtilities.dp(4),
                AndroidUtilities.dp(6),
                AndroidUtilities.dp(4),
                AndroidUtilities.dp(10)
        );
        bottomBar.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));

        String[] labels = {"Photos", "Audios", "Drive", "PC Files", "Settings"};
        for (int i = 0; i < labels.length; i++) {
            final int tabIndex = i;
            TextView tab = new TextView(context);
            tab.setText(labels[i]);
            tab.setGravity(Gravity.CENTER);
            tab.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            tab.setPadding(0, AndroidUtilities.dp(10), 0, AndroidUtilities.dp(10));
            tab.setOnClickListener(v -> selectTab(tabIndex));
            tabButtons[i] = tab;
            bottomBar.addView(tab, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        }

        root.addView(bottomBar, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        selectTab(activeTab);
        scanDeviceMediaAsync(context);
        if (!initialSyncStarted) {
            initialSyncStarted = true;
            pullRemoteMaps(context, false);
        }
        fragmentView = root;
        return fragmentView;
    }

    private void loadPreferences(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        hideMessagingMedia = prefs.getBoolean(PREF_HIDE_MESSAGING, true);
        backupStatusFilter = prefs.getInt(PREF_BACKUP_FILTER, BACKUP_FILTER_ALL);
        pinnedAudioFolders.clear();
        Set<String> saved = prefs.getStringSet(PREF_PINNED_AUDIO_FOLDERS, null);
        if (saved != null) {
            pinnedAudioFolders.addAll(saved);
        }
    }

    private void saveHideMessagingPref(Context context, boolean hide) {
        hideMessagingMedia = hide;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_HIDE_MESSAGING, hide)
                .apply();
    }

    private void cycleBackupStatusFilter(Context context) {
        backupStatusFilter = (backupStatusFilter + 1) % 3;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(PREF_BACKUP_FILTER, backupStatusFilter)
                .apply();
    }

    private void togglePinAudioFolder(Context context, String folderName) {
        if (pinnedAudioFolders.contains(folderName)) {
            pinnedAudioFolders.remove(folderName);
            Toast.makeText(context, "Unpinned: " + folderName, Toast.LENGTH_SHORT).show();
        } else {
            pinnedAudioFolders.add(folderName);
            Toast.makeText(context, "Pinned: " + folderName, Toast.LENGTH_SHORT).show();
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putStringSet(PREF_PINNED_AUDIO_FOLDERS, new HashSet<>(pinnedAudioFolders))
                .apply();
        renderTabContent(TAB_AUDIOS);
    }

    private static boolean checkAnyMediaPermission(Context context) {
        if (Build.VERSION.SDK_INT >= 33) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                    || ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
                    || ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
        }
        return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMediaPermissions() {
        Activity act = getParentActivity();
        if (act == null || Build.VERSION.SDK_INT < 23) return;
        if (Build.VERSION.SDK_INT >= 33) {
            act.requestPermissions(new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_AUDIO
            }, REQ_PERM_MEDIA);
        } else {
            act.requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM_MEDIA);
        }
    }

    @Override
    public void onRequestPermissionsResultFragment(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_PERM_MEDIA && getParentActivity() != null) {
            scanDeviceMediaAsync(getParentActivity());
        }
    }

    private void scanDeviceMediaAsync(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        hasMediaPermission = checkAnyMediaPermission(appCtx);
        if (!hasMediaPermission) {
            localDeviceMedia = Collections.emptyList();
            renderTabContent(activeTab);
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            List<GalleryEntry> scanned = new ArrayList<>();
            queryCollection(appCtx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, false, scanned);
            queryCollection(appCtx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, false, scanned);
            queryCollection(appCtx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, false, true, scanned);
            Collections.sort(scanned, (a, b) -> Long.compare(b.mtime, a.mtime));
            AndroidUtilities.runOnUIThread(() -> {
                localDeviceMedia = scanned;
                if (activeTab == TAB_PHOTOS || activeTab == TAB_AUDIOS || activeTab == TAB_SETTINGS) {
                    renderTabContent(activeTab);
                }
            });
        });
    }

    private static void queryCollection(
            Context ctx,
            Uri collectionUri,
            boolean isVideo,
            boolean isAudio,
            List<GalleryEntry> out
    ) {
        String[] projection = new String[]{
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE
        };
        try (Cursor c = ctx.getContentResolver().query(
                collectionUri,
                projection,
                null,
                null,
                MediaStore.MediaColumns.DATE_MODIFIED + " DESC"
        )) {
            if (c == null) return;
            int idCol = c.getColumnIndex(MediaStore.MediaColumns._ID);
            int nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            int sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int dateCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
            int bucketCol = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME);
            int mimeCol = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE);

            int count = 0;
            while (c.moveToNext() && count < 300) {
                long id = idCol >= 0 ? c.getLong(idCol) : -1L;
                String name = nameCol >= 0 ? c.getString(nameCol) : null;
                long size = sizeCol >= 0 ? c.getLong(sizeCol) : 0L;
                long sec = dateCol >= 0 ? c.getLong(dateCol) : 0L;
                String bucket = bucketCol >= 0 ? c.getString(bucketCol) : null;
                String mime = mimeCol >= 0 ? c.getString(mimeCol) : null;
                if (id < 0 || name == null || name.isEmpty() || size <= 0) continue;

                GalleryEntry entry = new GalleryEntry();
                entry.displayName = name;
                entry.folderName = (bucket != null && !bucket.isEmpty())
                        ? bucket
                        : (isAudio ? "Audio" : "Camera");
                entry.size = size;
                entry.mtime = sec * 1000L;
                entry.mimeType = mime != null ? mime : (isVideo ? "video/*" : isAudio ? "audio/*" : "image/*");
                entry.isVideo = isVideo || isVideoName(name);
                entry.isAudio = isAudio || isAudioName(name, mime);
                entry.localUri = ContentUris.withAppendedId(collectionUri, id);
                entry.state = BackupState.NOT_BACKED_UP;
                out.add(entry);
                count++;
            }
        } catch (Exception ignored) {
        }
    }

    private void initStores(Context context) {
        dataDir = NanoCloudBridge.getNanoCloudDataDir(context, currentAccount);
        photosStore = new NanoCloudIndexStore(
                NanoCloudProtocol.StoragePillar.PHOTOS,
                new File(dataDir, NanoCloudProtocol.MAP_FILE_PHOTOS));
        driveStore = new NanoCloudIndexStore(
                NanoCloudProtocol.StoragePillar.DRIVE,
                new File(dataDir, NanoCloudProtocol.MAP_FILE_DRIVE));
        fullPcStore = new NanoCloudIndexStore(
                NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP,
                new File(dataDir, NanoCloudProtocol.MAP_FILE_FULL_PC));

        photosStore.loadFromDisk();
        driveStore.loadFromDisk();
        fullPcStore.loadFromDisk();
    }

    private NanoCloudIndexStore storeFor(NanoCloudProtocol.StoragePillar pillar) {
        if (pillar == NanoCloudProtocol.StoragePillar.PHOTOS) return photosStore;
        if (pillar == NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP) return fullPcStore;
        return driveStore;
    }

    private int pillarIndex(NanoCloudProtocol.StoragePillar pillar) {
        if (pillar == NanoCloudProtocol.StoragePillar.PHOTOS) return 0;
        if (pillar == NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP) return 2;
        return 1;
    }

    private void scheduleMapSync(NanoCloudProtocol.StoragePillar pillar) {
        int idx = pillarIndex(pillar);
        if (debouncedSyncRunnables[idx] != null) {
            AndroidUtilities.cancelRunOnUIThread(debouncedSyncRunnables[idx]);
        }
        debouncedSyncRunnables[idx] = () -> {
            NanoCloudIndexStore store = storeFor(pillar);
            if (store == null || dataDir == null) return;
            store.saveToDiskAtomic();
            NanoCloudBridge.uploadMapSnapshot(
                    currentAccount,
                    pillar,
                    new File(dataDir, NanoCloudProtocol.mapFileNameFor(pillar)));
        };
        AndroidUtilities.runOnUIThread(debouncedSyncRunnables[idx], 2000L);
    }

    private void pullRemoteMaps(Context context, boolean showToast) {
        NanoCloudBridge.fetchAndSyncMaps(
                currentAccount,
                (pillar, jsonBytes) -> {
                    NanoCloudIndexStore store = storeFor(pillar);
                    if (store != null && store.mergeRemote(jsonBytes)) {
                        store.saveToDiskAtomic();
                        renderTabContent(activeTab);
                        if (showToast && context != null) {
                            Toast.makeText(context, "Synced " + NanoCloudProtocol.mapFileNameFor(pillar), Toast.LENGTH_SHORT).show();
                        }
                    }
                },
                (pillar, nodes) -> {
                    NanoCloudIndexStore store = storeFor(pillar);
                    if (store == null) return;
                    for (NanoCloudIndexStore.IndexNode n : nodes) {
                        if (n.isDeleted) {
                            NanoCloudIndexStore.IndexNode copy = n.copy();
                            copy.isDeleted = false;
                            store.putFile(copy);
                            store.softDelete(copy.path);
                        } else {
                            store.putFile(n);
                        }
                    }
                    store.saveToDiskAtomic();
                    scheduleMapSync(pillar);
                    renderTabContent(activeTab);
                });
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (account != currentAccount) {
            return;
        }
        if (id == NotificationCenter.fileLoaded || id == NotificationCenter.fileLoadFailed) {
            NanoCloudBridge.handleFileLoaderNotification(id, args);
            return;
        }
        if (id == NotificationCenter.messageReceivedByServer && args != null && args.length >= 4) {
            if (!(args[1] instanceof Integer) || !(args[2] instanceof TLRPC.Message) || !(args[3] instanceof Long)) {
                return;
            }
            int msgId = (Integer) args[1];
            TLRPC.Message msg = (TLRPC.Message) args[2];
            long dialogId = (Long) args[3];
            if (dialogId != NanoCloudBridge.getSavedMessagesUserId(currentAccount) || msg.message == null) {
                return;
            }
            if (NanoCloudBridge.isMapSnapshotCaption(msg.message)) {
                return;
            }
            NanoCloudProtocol.ParsedEntry parsed = NanoCloudProtocol.parseCaption(msg.message);
            if (parsed == null || photosStore == null) {
                return;
            }
            if (parsed.partTotal > 1) {
                NanoCloudBridge.onChunkPartConfirmed(parsed.deviceId, parsed.serial, parsed.partIndex);
            }
            NanoCloudIndexStore store = storeFor(parsed.pillar);
            NanoCloudIndexStore.IndexNode node = store.findBySerial(parsed.deviceId, parsed.serial);
            if (node != null) {
                long docSize = (msg.media != null && msg.media.document != null)
                        ? msg.media.document.size
                        : node.size;
                if (parsed.partTotal > 1 && parsed.partIndex >= 1) {
                    while (node.parts.size() < parsed.partTotal) {
                        node.parts.add(new NanoCloudIndexStore.FilePart(0L, 0L));
                    }
                    node.parts.set(parsed.partIndex - 1, new NanoCloudIndexStore.FilePart(msgId, docSize));
                    if (parsed.chunkGroupId != null && !parsed.chunkGroupId.isEmpty()) {
                        node.chunkGroupId = parsed.chunkGroupId;
                    }
                } else {
                    node.parts.clear();
                    node.parts.add(new NanoCloudIndexStore.FilePart(msgId, docSize));
                }
                store.putFile(node);
                store.saveToDiskAtomic();
                scheduleMapSync(parsed.pillar);
                renderTabContent(activeTab);
            }
        }
    }

    private void selectTab(int tabIndex) {
        activeTab = tabIndex;
        int activeColor = getThemedColor(Theme.key_chats_actionBackground);
        int inactiveColor = getThemedColor(Theme.key_windowBackgroundWhiteGrayText);

        for (int i = 0; i < tabButtons.length; i++) {
            TextView tab = tabButtons[i];
            if (tab == null) continue;
            boolean selected = (i == tabIndex);
            tab.setTextColor(selected ? activeColor : inactiveColor);
            tab.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }

        renderTabContent(tabIndex);
    }

    private void renderTabContent(int tabIndex) {
        if (contentContainer == null) return;
        Context context = contentContainer.getContext();
        contentContainer.removeAllViews();

        ScrollView scroll = new ScrollView(context);
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(
                AndroidUtilities.dp(14),
                AndroidUtilities.dp(12),
                AndroidUtilities.dp(14),
                AndroidUtilities.dp(24)
        );

        switch (tabIndex) {
            case TAB_PHOTOS:
                renderPhotosTab(context, body);
                break;
            case TAB_AUDIOS:
                renderAudiosTab(context, body);
                break;
            case TAB_DRIVE:
                renderDriveTab(context, body);
                break;
            case TAB_PC_FILES:
                renderPcFilesTab(context, body);
                break;
            case TAB_SETTINGS:
                renderSettingsTab(context, body);
                break;
        }

        scroll.addView(body, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        contentContainer.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    // -------------------------------------------------------------------------
    // Tab 0: NanoPhotos (Unified Local + Cloud Gallery, 3 Badges & Filter)
    // -------------------------------------------------------------------------
    private void renderPhotosTab(Context context, LinearLayout body) {
        body.addView(makeHeader(context, selectedPhotoAlbum == null
                ? "NanoPhotos"
                : albumDisplayTitle(selectedPhotoAlbum)));

        if (!hasMediaPermission) {
            LinearLayout permBar = makeActionRow(context);
            permBar.addView(makeButton(context, "Allow Gallery Access (Show Unbacked-Up Photos)", true,
                    v -> requestMediaPermissions()));
            body.addView(permBar);
        }

        LinearLayout modeRow = makeActionRow(context);
        modeRow.addView(makeButton(context, "Timeline", !photosShowFolders && selectedPhotoAlbum == null, v -> {
            photosShowFolders = false;
            selectedPhotoAlbum = null;
            renderTabContent(TAB_PHOTOS);
        }));
        modeRow.addView(makeButton(context, "Folders", photosShowFolders || selectedPhotoAlbum != null, v -> {
            photosShowFolders = true;
            selectedPhotoAlbum = null;
            renderTabContent(TAB_PHOTOS);
        }));
        modeRow.addView(makeButton(context, "+ Upload", true, v -> launchPicker(REQ_UPLOAD_PHOTO, "*/*")));
        modeRow.addView(makeButton(context, "Sync", false, v -> {
            scanDeviceMediaAsync(context);
            pullRemoteMaps(context, true);
        }));
        body.addView(modeRow);

        if (selectedPhotoAlbum != null) {
            LinearLayout backRow = makeActionRow(context);
            backRow.addView(makeButton(context, "← Back to Folders", false, v -> {
                selectedPhotoAlbum = null;
                photosShowFolders = true;
                renderTabContent(TAB_PHOTOS);
            }));
            backRow.addView(makeButton(context, backupFilterLabel(), backupStatusFilter != BACKUP_FILTER_ALL, v -> {
                cycleBackupStatusFilter(context);
                renderTabContent(TAB_PHOTOS);
            }));
            body.addView(backRow);
        } else if (!photosShowFolders) {
            LinearLayout filterBar = makeActionRow(context);
            filterBar.addView(makeButton(context, backupFilterLabel(), backupStatusFilter != BACKUP_FILTER_ALL, v -> {
                cycleBackupStatusFilter(context);
                renderTabContent(TAB_PHOTOS);
            }));
            filterBar.addView(makeButton(
                    context,
                    hideMessagingMedia ? "Hide WhatsApp/Msg: ON" : "Hide WhatsApp/Msg: OFF",
                    hideMessagingMedia,
                    v -> {
                        saveHideMessagingPref(context, !hideMessagingMedia);
                        renderTabContent(TAB_PHOTOS);
                    }));
            body.addView(filterBar);
        }

        LinearLayout contentArea = new LinearLayout(context);
        contentArea.setOrientation(LinearLayout.VERTICAL);
        body.addView(makeSearchBox(context, "Search gallery or folder...", photosQuery, q -> {
            photosQuery = q;
            populatePhotosArea(context, contentArea);
        }));
        body.addView(contentArea);

        populatePhotosArea(context, contentArea);
    }

    private void populatePhotosArea(Context context, LinearLayout container) {
        container.removeAllViews();
        List<GalleryEntry> allMedia = buildUnifiedMediaEntries(false, photosQuery);

        if (photosShowFolders && selectedPhotoAlbum == null && photosQuery.trim().isEmpty()) {
            renderPhotoAlbumsGrid(context, container, allMedia);
            return;
        }

        List<GalleryEntry> visible = new ArrayList<>();
        for (GalleryEntry entry : allMedia) {
            if (!matchesBackupFilter(entry)) continue;
            if (selectedPhotoAlbum != null) {
                if (matchesAlbum(entry, selectedPhotoAlbum)) visible.add(entry);
            } else {
                if (!hideMessagingMedia || !isMessagingEntry(entry)) {
                    visible.add(entry);
                }
            }
        }

        if (visible.isEmpty()) {
            String note = "No items match the current view/filter.";
            if (backupStatusFilter == BACKUP_FILTER_BACKED_UP) {
                note = "No backed-up photos/videos match yet.";
            } else if (backupStatusFilter == BACKUP_FILTER_NOT_BACKED_UP) {
                note = hasMediaPermission
                        ? "Every visible item is already backed up to NanoCloud!"
                        : "Grant gallery access to see local items waiting for backup.";
            } else if (selectedPhotoAlbum == null && hideMessagingMedia && !allMedia.isEmpty()) {
                note = "Only WhatsApp/Messenger media found (hidden in Timeline). Open 'Folders' or turn Hide OFF.";
            }
            container.addView(makeEmptyNote(context, note));
            return;
        }

        renderGroupedPhotoGrid(context, container, visible);
    }

    private void renderPhotoAlbumsGrid(
            Context context,
            LinearLayout container,
            List<GalleryEntry> allMedia
    ) {
        int camCount = 0;
        int vidCount = 0;
        int shotCount = 0;
        Map<String, Integer> folderCounts = new LinkedHashMap<>();
        for (GalleryEntry entry : allMedia) {
            if (!matchesBackupFilter(entry)) continue;
            String folder = entry.folderName;
            folderCounts.put(folder, (folderCounts.containsKey(folder) ? folderCounts.get(folder) : 0) + 1);
            if ("Camera".equalsIgnoreCase(folder) || "DCIM".equalsIgnoreCase(folder)) camCount++;
            if (entry.isVideo) vidCount++;
            if ("Screenshots".equalsIgnoreCase(folder)) shotCount++;
        }

        TextView smartHeader = new TextView(context);
        smartHeader.setText("Gallery Collections");
        smartHeader.setTypeface(Typeface.DEFAULT_BOLD);
        smartHeader.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        smartHeader.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        smartHeader.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(6));
        container.addView(smartHeader);

        List<String[]> albumCards = new ArrayList<>();
        albumCards.add(new String[]{"All Photos", String.valueOf(allMedia.size()), "__ALL__", "GALLERY"});
        albumCards.add(new String[]{"Camera", String.valueOf(camCount), "__CAMERA__", "DCIM"});
        albumCards.add(new String[]{"Videos", String.valueOf(vidCount), "__VIDEOS__", "VIDEO"});
        albumCards.add(new String[]{"Screenshots", String.valueOf(shotCount), "Screenshots", "SHOTS"});
        renderTwoColumnFolderGrid(context, container, albumCards, card -> {
            selectedPhotoAlbum = card[2];
            renderTabContent(TAB_PHOTOS);
        }, null);

        if (!folderCounts.isEmpty()) {
            TextView dirHeader = new TextView(context);
            dirHeader.setText("Device & Messaging Folders");
            dirHeader.setTypeface(Typeface.DEFAULT_BOLD);
            dirHeader.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            dirHeader.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            dirHeader.setPadding(0, AndroidUtilities.dp(12), 0, AndroidUtilities.dp(6));
            container.addView(dirHeader);

            List<String> sortedNames = new ArrayList<>(folderCounts.keySet());
            Collections.sort(sortedNames, String::compareToIgnoreCase);
            List<String[]> dynamicCards = new ArrayList<>();
            for (String fname : sortedNames) {
                boolean isHiddenSource = isMessagingFolderName(fname);
                dynamicCards.add(new String[]{
                        fname,
                        String.valueOf(folderCounts.get(fname)),
                        fname,
                        isHiddenSource ? "HIDDEN" : "FOLDER"
                });
            }
            renderTwoColumnFolderGrid(context, container, dynamicCards, card -> {
                selectedPhotoAlbum = card[2];
                renderTabContent(TAB_PHOTOS);
            }, null);
        }
    }

    private void renderGroupedPhotoGrid(
            Context context,
            LinearLayout container,
            List<GalleryEntry> items
    ) {
        Calendar calToday = Calendar.getInstance();
        SimpleDateFormat dayKeyFmt = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        String todayStr = dayKeyFmt.format(calToday.getTime());
        calToday.add(Calendar.DAY_OF_YEAR, -1);
        String yesterdayStr = dayKeyFmt.format(calToday.getTime());

        Map<String, List<GalleryEntry>> grouped = new LinkedHashMap<>();
        for (GalleryEntry entry : items) {
            String rawDate = dayKeyFmt.format(new Date(entry.mtime));
            String header = todayStr.equals(rawDate) ? "Today"
                    : yesterdayStr.equals(rawDate) ? "Yesterday"
                    : rawDate;
            grouped.computeIfAbsent(header, k -> new ArrayList<>()).add(entry);
        }

        for (Map.Entry<String, List<GalleryEntry>> group : grouped.entrySet()) {
            TextView dateTitle = new TextView(context);
            dateTitle.setText(group.getKey());
            dateTitle.setTypeface(Typeface.DEFAULT_BOLD);
            dateTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            dateTitle.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            dateTitle.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(6));
            container.addView(dateTitle);

            List<GalleryEntry> groupItems = group.getValue();
            for (int i = 0; i < groupItems.size(); i += 3) {
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = LayoutHelper.createLinear(
                        LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
                rlp.bottomMargin = AndroidUtilities.dp(6);
                row.setLayoutParams(rlp);

                for (int col = 0; col < 3; col++) {
                    int idx = i + col;
                    if (idx < groupItems.size()) {
                        GalleryEntry entry = groupItems.get(idx);
                        View tile = makePhotoGridTile(context, entry);
                        LinearLayout.LayoutParams tlp = LayoutHelper.createLinear(0, 118, 1.0f);
                        if (col < 2) tlp.rightMargin = AndroidUtilities.dp(6);
                        tile.setLayoutParams(tlp);
                        row.addView(tile);
                    } else {
                        View spacer = new View(context);
                        LinearLayout.LayoutParams slp = LayoutHelper.createLinear(0, 118, 1.0f);
                        if (col < 2) slp.rightMargin = AndroidUtilities.dp(6);
                        spacer.setLayoutParams(slp);
                        row.addView(spacer);
                    }
                }
                container.addView(row);
            }
        }
    }

    private View makePhotoGridTile(Context context, GalleryEntry entry) {
        FrameLayout wrapper = new FrameLayout(context);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(10));
        bg.setColor(entry.isVideo ? 0xFF1D2940 : 0xFF182A36);
        wrapper.setBackground(bg);

        LinearLayout inner = new LinearLayout(context);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.BOTTOM);
        inner.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));

        TextView typeBadge = new TextView(context);
        typeBadge.setText(entry.isVideo ? "VIDEO" : "PHOTO");
        typeBadge.setTypeface(Typeface.DEFAULT_BOLD);
        typeBadge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9);
        typeBadge.setTextColor(0xFFFFFFFF);
        typeBadge.setPadding(AndroidUtilities.dp(5), AndroidUtilities.dp(2), AndroidUtilities.dp(5), AndroidUtilities.dp(2));
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(AndroidUtilities.dp(5));
        pill.setColor(entry.isVideo ? 0xCC2AABEE : 0xCC2D9C7A);
        typeBadge.setBackground(pill);
        inner.addView(typeBadge, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        TextView title = new TextView(context);
        title.setText(entry.displayName);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(0xFFEFF5FC);
        title.setPadding(0, AndroidUtilities.dp(6), 0, AndroidUtilities.dp(2));
        inner.addView(title);

        TextView sizeTv = new TextView(context);
        sizeTv.setText(entry.folderName + " • " + formatBytes(entry.size));
        sizeTv.setMaxLines(1);
        sizeTv.setEllipsize(TextUtils.TruncateAt.END);
        sizeTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        sizeTv.setTextColor(0xFF9FB4CC);
        inner.addView(sizeTv);

        wrapper.addView(inner, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        // 3-state Google Photos-style backup status corner badge.
        TextView statusBadge = makeBackupStatusPill(context, entry.state, true);
        FrameLayout.LayoutParams slp = LayoutHelper.createFrame(
                LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                Gravity.TOP | Gravity.RIGHT, 0, 6, 6, 0);
        wrapper.addView(statusBadge, slp);

        wrapper.setOnClickListener(v -> showMediaPreviewDialog(context, entry));
        wrapper.setOnLongClickListener(v -> {
            showGalleryEntryMenu(context, entry, TAB_PHOTOS);
            return true;
        });
        return wrapper;
    }

    // -------------------------------------------------------------------------
    // Tab 1: Dedicated Audios Page (Unified Local + Cloud + Player Preview)
    // -------------------------------------------------------------------------
    private void renderAudiosTab(Context context, LinearLayout body) {
        body.addView(makeHeader(context, currentAudioFolder == null
                ? "Audios"
                : ("__ALL__".equals(currentAudioFolder) ? "All Audios" : currentAudioFolder)));

        LinearLayout bar = makeActionRow(context);
        if (currentAudioFolder != null) {
            bar.addView(makeButton(context, "← Audio Folders", false, v -> {
                currentAudioFolder = null;
                renderTabContent(TAB_AUDIOS);
            }));
        }
        bar.addView(makeButton(context, backupFilterLabel(), backupStatusFilter != BACKUP_FILTER_ALL, v -> {
            cycleBackupStatusFilter(context);
            renderTabContent(TAB_AUDIOS);
        }));
        bar.addView(makeButton(context, "+ Upload Audio", true, v -> launchPicker(REQ_UPLOAD_AUDIO, "audio/*")));
        bar.addView(makeButton(context, "Sync", false, v -> {
            scanDeviceMediaAsync(context);
            pullRemoteMaps(context, true);
        }));
        body.addView(bar);

        LinearLayout contentArea = new LinearLayout(context);
        contentArea.setOrientation(LinearLayout.VERTICAL);
        body.addView(makeSearchBox(context, "Search audio tracks or voice notes...", audiosQuery, q -> {
            audiosQuery = q;
            populateAudiosArea(context, contentArea);
        }));
        body.addView(contentArea);

        populateAudiosArea(context, contentArea);
    }

    private void populateAudiosArea(Context context, LinearLayout container) {
        container.removeAllViews();
        List<GalleryEntry> audioEntries = new ArrayList<>();
        for (GalleryEntry e : buildUnifiedMediaEntries(true, audiosQuery)) {
            if (matchesBackupFilter(e)) {
                audioEntries.add(e);
            }
        }

        if (currentAudioFolder == null && audiosQuery.trim().isEmpty()) {
            LinearLayout allCard = makeExplorerRow(
                    context,
                    "♪",
                    0xFFE68A00,
                    "All Audios",
                    audioEntries.size() + " tracks (device + cloud, including messaging/hidden folders)",
                    v -> {
                        currentAudioFolder = "__ALL__";
                        renderTabContent(TAB_AUDIOS);
                    },
                    v -> {
                        currentAudioFolder = "__ALL__";
                        renderTabContent(TAB_AUDIOS);
                    });
            container.addView(allCard);

            Map<String, Integer> folderCounts = new LinkedHashMap<>();
            for (GalleryEntry entry : audioEntries) {
                folderCounts.put(entry.folderName, (folderCounts.containsKey(entry.folderName) ? folderCounts.get(entry.folderName) : 0) + 1);
            }
            if (folderCounts.isEmpty()) {
                container.addView(makeEmptyNote(context,
                        "No audio tracks match here. Grant permission or tap '+ Upload Audio'."));
                return;
            }

            TextView sec = new TextView(context);
            sec.setText("Audio Folders (long-press to pin)");
            sec.setTypeface(Typeface.DEFAULT_BOLD);
            sec.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            sec.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            sec.setPadding(0, AndroidUtilities.dp(10), 0, AndroidUtilities.dp(6));
            container.addView(sec);

            List<String> sortedFolders = new ArrayList<>(folderCounts.keySet());
            Collections.sort(sortedFolders, (a, b) -> {
                boolean ap = pinnedAudioFolders.contains(a);
                boolean bp = pinnedAudioFolders.contains(b);
                if (ap != bp) return ap ? -1 : 1;
                return a.compareToIgnoreCase(b);
            });

            List<String[]> cards = new ArrayList<>();
            for (String fname : sortedFolders) {
                boolean pinned = pinnedAudioFolders.contains(fname);
                cards.add(new String[]{
                        fname,
                        folderCounts.get(fname) + " tracks",
                        fname,
                        pinned ? "PINNED" : "AUDIO"
                });
            }
            renderTwoColumnFolderGrid(context, container, cards,
                    card -> {
                        currentAudioFolder = card[2];
                        renderTabContent(TAB_AUDIOS);
                    },
                    card -> togglePinAudioFolder(context, card[2]));
            return;
        }

        List<GalleryEntry> trackList = new ArrayList<>();
        for (GalleryEntry entry : audioEntries) {
            if (currentAudioFolder == null || "__ALL__".equals(currentAudioFolder)
                    || entry.folderName.equalsIgnoreCase(currentAudioFolder)) {
                trackList.add(entry);
            }
        }
        if (trackList.isEmpty()) {
            container.addView(makeEmptyNote(context, "No audio tracks found in this folder."));
            return;
        }
        SimpleDateFormat df = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US);
        for (GalleryEntry entry : trackList) {
            String badgeTxt = statusIconOnly(entry.state);
            String subtitle = entry.folderName + " • " + formatBytes(entry.size)
                    + " • " + df.format(new Date(entry.mtime)) + " • " + statusTextLabel(entry.state);
            container.addView(makeExplorerRow(
                    context,
                    badgeTxt,
                    statusColor(entry.state),
                    entry.displayName,
                    subtitle,
                    v -> showAudioPlayerDialog(context, entry),
                    v -> showGalleryEntryMenu(context, entry, TAB_AUDIOS)));
        }
    }

    // -------------------------------------------------------------------------
    // Tab 2: NanoDrive (Google Drive-Style)
    // -------------------------------------------------------------------------
    private void renderDriveTab(Context context, LinearLayout body) {
        body.addView(makeHeader(context, "NanoDrive"));
        body.addView(makeBreadcrumbRow(context, "My Drive", currentDriveDir, path -> {
            currentDriveDir = path;
            renderTabContent(TAB_DRIVE);
        }));

        LinearLayout bar1 = makeActionRow(context);
        if (!"/".equals(currentDriveDir)) {
            bar1.addView(makeButton(context, "Up", false, v -> {
                currentDriveDir = NanoCloudIndexStore.parentOf(currentDriveDir);
                renderTabContent(TAB_DRIVE);
            }));
        }
        bar1.addView(makeButton(context, "+ Folder", false, v -> promptCreateFolder(context)));
        bar1.addView(makeButton(context, "+ Manual", true,
                v -> launchPicker(REQ_UPLOAD_DRIVE_MANUAL, "*/*")));
        bar1.addView(makeButton(context, "+ AutoSync", true,
                v -> launchPicker(REQ_UPLOAD_DRIVE_AUTOSYNC, "*/*")));
        body.addView(bar1);

        LinearLayout listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(makeSearchBox(context, "Search in NanoDrive...", driveQuery, q -> {
            driveQuery = q;
            populateDriveList(context, listContainer);
        }));
        body.addView(listContainer);

        populateDriveList(context, listContainer);
    }

    private void populateDriveList(Context context, LinearLayout container) {
        container.removeAllViews();
        List<NanoCloudIndexStore.IndexNode> items;
        if (!driveQuery.trim().isEmpty()) {
            items = new ArrayList<>();
            collectRecursive(driveStore, "/", driveQuery, items);
        } else {
            items = driveStore.listActive(currentDriveDir);
        }

        if (items.isEmpty()) {
            container.addView(makeEmptyNote(context, "Empty folder. Create a folder or upload files directly."));
            return;
        }
        for (NanoCloudIndexStore.IndexNode node : items) {
            if (node.isDir()) {
                container.addView(makeExplorerRow(
                        context,
                        "DIR",
                        0xFF3E6899,
                        NanoCloudIndexStore.baseOf(node.path),
                        "Folder • " + node.path,
                        v -> {
                            currentDriveDir = node.path;
                            renderTabContent(TAB_DRIVE);
                        },
                        v -> showItemActionsMenu(context, NanoCloudProtocol.StoragePillar.DRIVE, node, TAB_DRIVE)));
            } else {
                String badge = extBadge(node.path);
                String modePill = node.isAutoSync ? "#autosync" : "#manual";
                container.addView(makeExplorerRow(
                        context,
                        badge,
                        node.isAutoSync ? 0xFF288E6E : 0xFF2AABEE,
                        NanoCloudIndexStore.baseOf(node.path),
                        formatBytes(node.size) + " • " + modePill,
                        v -> downloadNodeToDevice(context, node),
                        v -> showItemActionsMenu(context, NanoCloudProtocol.StoragePillar.DRIVE, node, TAB_DRIVE)));
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tab 3: PC Files Explorer (File-by-File Windows Backup Browser)
    // -------------------------------------------------------------------------
    private void renderPcFilesTab(Context context, LinearLayout body) {
        body.addView(makeHeader(context, "PC Files Explorer"));
        body.addView(makeBreadcrumbRow(context, "This PC", currentPcDir, path -> {
            currentPcDir = path;
            renderTabContent(TAB_PC_FILES);
        }));

        LinearLayout bar = makeActionRow(context);
        if (!"/".equals(currentPcDir)) {
            bar.addView(makeButton(context, "Up", false, v -> {
                currentPcDir = NanoCloudIndexStore.parentOf(currentPcDir);
                renderTabContent(TAB_PC_FILES);
            }));
        }
        bar.addView(makeButton(context, "Refresh PC Map", false, v -> pullRemoteMaps(context, true)));
        body.addView(bar);

        LinearLayout listContainer = new LinearLayout(context);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(makeSearchBox(context, "Search Windows PC backup files...", pcQuery, q -> {
            pcQuery = q;
            populatePcFilesList(context, listContainer);
        }));
        body.addView(listContainer);

        populatePcFilesList(context, listContainer);
    }

    private void populatePcFilesList(Context context, LinearLayout container) {
        container.removeAllViews();
        List<NanoCloudIndexStore.IndexNode> items;
        if (!pcQuery.trim().isEmpty()) {
            items = new ArrayList<>();
            collectRecursive(fullPcStore, "/", pcQuery, items);
        } else {
            items = fullPcStore.listActive(currentPcDir);
        }

        if (items.isEmpty()) {
            container.addView(makeEmptyNote(context,
                    "No PC backup files indexed yet. Backed-up PC folders from Windows appear here file-by-file."));
            return;
        }
        for (NanoCloudIndexStore.IndexNode node : items) {
            if (node.isDir()) {
                container.addView(makeExplorerRow(
                        context,
                        "DIR",
                        0xFFC99B3B,
                        NanoCloudIndexStore.baseOf(node.path),
                        node.path,
                        v -> {
                            currentPcDir = node.path;
                            renderTabContent(TAB_PC_FILES);
                        },
                        v -> showItemActionsMenu(context, NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP, node, TAB_PC_FILES)));
            } else {
                container.addView(makeExplorerRow(
                        context,
                        extBadge(node.path),
                        0xFF536B8A,
                        NanoCloudIndexStore.baseOf(node.path),
                        formatBytes(node.size) + " • " + node.origPath,
                        v -> downloadNodeToDevice(context, node),
                        v -> showItemActionsMenu(context, NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP, node, TAB_PC_FILES)));
            }
        }
    }

    // -------------------------------------------------------------------------
    // Tab 4: Settings + Gallery Filters + Inline Recycle Bin (#deleted)
    // -------------------------------------------------------------------------
    private void renderSettingsTab(Context context, LinearLayout body) {
        String name = NanoCloudBridge.getCurrentUserDisplayName(currentAccount);
        String handle = NanoCloudBridge.getCurrentUserHandle(currentAccount);
        long peerId = NanoCloudBridge.getSavedMessagesUserId(currentAccount);
        int deletedCount = photosStore.listRecycleBin().size()
                + driveStore.listRecycleBin().size()
                + fullPcStore.listRecycleBin().size();

        body.addView(makeHeader(context, "NanoCloud Account & Cloud Sync"));
        body.addView(makeEmptyNote(context,
                "Account: " + name + " (" + handle + ")\n"
                        + "Cloud User ID: " + peerId + "\n"
                        + "Photos Map rev: " + photosStore.getRevision() + "\n"
                        + "Drive Map rev: " + driveStore.getRevision() + "\n"
                        + "Full PC Map rev: " + fullPcStore.getRevision() + "\n"
                        + "Gallery Status Filter: " + backupFilterLabel() + "\n"
                        + "Hide WhatsApp/Messenger: " + (hideMessagingMedia ? "ON" : "OFF") + "\n"
                        + "Recycle Bin (#deleted): " + deletedCount + " item(s)"));

        LinearLayout bar = makeActionRow(context);
        bar.addView(makeButton(context, "Push 3 Maps", true, v -> {
            photosStore.saveToDiskAtomic();
            driveStore.saveToDiskAtomic();
            fullPcStore.saveToDiskAtomic();
            NanoCloudBridge.uploadMapSnapshot(currentAccount, NanoCloudProtocol.StoragePillar.PHOTOS,
                    new File(dataDir, NanoCloudProtocol.MAP_FILE_PHOTOS));
            NanoCloudBridge.uploadMapSnapshot(currentAccount, NanoCloudProtocol.StoragePillar.DRIVE,
                    new File(dataDir, NanoCloudProtocol.MAP_FILE_DRIVE));
            NanoCloudBridge.uploadMapSnapshot(currentAccount, NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP,
                    new File(dataDir, NanoCloudProtocol.MAP_FILE_FULL_PC));
            Toast.makeText(context, "3 Maps queued for sync", Toast.LENGTH_SHORT).show();
        }));
        bar.addView(makeButton(context, "Pull Cloud", false, v -> pullRemoteMaps(context, true)));
        bar.addView(makeButton(
                context,
                showRecycleInSettings ? "Hide Bin" : "Recycle Bin (" + deletedCount + ")",
                showRecycleInSettings,
                v -> {
                    showRecycleInSettings = !showRecycleInSettings;
                    renderTabContent(TAB_SETTINGS);
                }));
        bar.addView(makeDangerButton(context, "Log Out", v -> promptLogout(context)));
        body.addView(bar);

        LinearLayout filterRow = makeActionRow(context);
        filterRow.addView(makeButton(context, backupFilterLabel(), backupStatusFilter != BACKUP_FILTER_ALL, v -> {
            cycleBackupStatusFilter(context);
            renderTabContent(TAB_SETTINGS);
        }));
        filterRow.addView(makeButton(
                context,
                hideMessagingMedia ? "Hide Messaging: ON" : "Hide Messaging: OFF",
                hideMessagingMedia,
                v -> {
                    saveHideMessagingPref(context, !hideMessagingMedia);
                    renderTabContent(TAB_SETTINGS);
                }));
        body.addView(filterRow);

        if (showRecycleInSettings) {
            body.addView(makeHeader(context, "Recycle Bin & Restore (#deleted)"));
            if (deletedCount == 0) {
                body.addView(makeEmptyNote(context, "Recycle Bin is empty. Zero-delete storage keeps deleted items recoverable here."));
            } else {
                renderRecycleListFor(context, body, "Photos/Audio", NanoCloudProtocol.StoragePillar.PHOTOS, photosStore);
                renderRecycleListFor(context, body, "Drive", NanoCloudProtocol.StoragePillar.DRIVE, driveStore);
                renderRecycleListFor(context, body, "FullPC", NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP, fullPcStore);
            }
        }
    }

    private void renderRecycleListFor(
            Context context,
            LinearLayout body,
            String tag,
            NanoCloudProtocol.StoragePillar pillar,
            NanoCloudIndexStore store
    ) {
        List<NanoCloudIndexStore.IndexNode> deleted = store.listRecycleBin();
        for (NanoCloudIndexStore.IndexNode node : deleted) {
            String key = NanoCloudIndexStore.recycleKeyFor(node);
            LinearLayout card = makeBaseCard(
                    context,
                    "[" + tag + "] " + NanoCloudIndexStore.baseOf(node.path),
                    (node.origPath.isEmpty() ? node.path : node.origPath) + " • " + formatBytes(node.size),
                    null);
            card.addView(makeButton(context, "Restore", true, v -> {
                String restored = store.restore(key, false);
                if (!restored.isEmpty()) {
                    NanoCloudIndexStore.IndexNode restoredNode = store.get(restored);
                    if (restoredNode != null) {
                        syncDeletedStateCaption(pillar, restoredNode, false);
                    }
                    store.saveToDiskAtomic();
                    scheduleMapSync(pillar);
                    Toast.makeText(context, "Restored: " + restored, Toast.LENGTH_SHORT).show();
                    renderTabContent(TAB_SETTINGS);
                }
            }));
            body.addView(card);
        }
    }

    // -------------------------------------------------------------------------
    // 1-Tap Backup for Local Items + Rich Media & Audio Preview Dialogs
    // -------------------------------------------------------------------------
    private void backupLocalEntryNow(Context context, GalleryEntry entry) {
        if (entry == null || entry.localUri == null) {
            Toast.makeText(context, "Local media URI unavailable.", Toast.LENGTH_SHORT).show();
            return;
        }
        String folder = (entry.folderName != null && !entry.folderName.isEmpty())
                ? entry.folderName
                : (entry.isAudio ? "Audio" : "Camera");
        String virtualPath = NanoCloudIndexStore.normalizePath("/" + folder + "/" + entry.displayName);
        String cat = entry.isAudio ? "a" : "g";
        long now = entry.mtime > 0 ? entry.mtime : System.currentTimeMillis();
        long serial = ++serialCounter;
        String deviceId = NanoCloudBridge.getDeviceId(currentAccount);
        String[] cidHolder = new String[1];

        int parts = NanoCloudBridge.uploadFileOrChunks(
                context,
                currentAccount,
                null,
                entry.localUri,
                entry.displayName,
                entry.size,
                deviceId,
                serial,
                cat,
                now,
                null,
                NanoCloudProtocol.StoragePillar.PHOTOS,
                false,
                !entry.isAudio,
                entry.mimeType,
                cidHolder);
        if (parts > 0) {
            NanoCloudIndexStore.IndexNode node = new NanoCloudIndexStore.IndexNode();
            node.path = virtualPath;
            node.origPath = entry.localUri.toString();
            node.deviceId = deviceId;
            node.serial = serial;
            node.category = cat;
            node.size = entry.size;
            node.mtime = now;
            node.chunkGroupId = cidHolder[0] != null ? cidHolder[0] : "";
            photosStore.putFile(node);
            photosStore.saveToDiskAtomic();
            renderTabContent(activeTab);
            Toast.makeText(context, "Backing up: " + entry.displayName, Toast.LENGTH_SHORT).show();
        }
    }

    private void showMediaPreviewDialog(Context context, GalleryEntry entry) {
        String dateStr = new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(new Date(entry.mtime));

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(14), AndroidUtilities.dp(16), AndroidUtilities.dp(10));
        root.setBackgroundColor(0xFF101622);

        String previewSource = (entry.localUri != null)
                ? entry.localUri.toString()
                : (entry.cloudNode != null ? entry.cloudNode.origPath : "");
        Bitmap localThumb = (!entry.isVideo) ? tryDecodePreviewBitmap(context, previewSource) : null;
        if (localThumb != null) {
            ImageView iv = new ImageView(context);
            iv.setImageBitmap(localThumb);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setAdjustViewBounds(true);
            LinearLayout.LayoutParams ilp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 240);
            ilp.bottomMargin = AndroidUtilities.dp(12);
            root.addView(iv, ilp);
        } else {
            LinearLayout hero = new LinearLayout(context);
            hero.setOrientation(LinearLayout.VERTICAL);
            hero.setGravity(Gravity.CENTER);
            hero.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(34), AndroidUtilities.dp(20), AndroidUtilities.dp(34));
            GradientDrawable heroBg = new GradientDrawable();
            heroBg.setCornerRadius(AndroidUtilities.dp(12));
            heroBg.setColor(entry.isVideo ? 0xFF1C2C46 : 0xFF172F3C);
            hero.setBackground(heroBg);

            TextView badge = new TextView(context);
            badge.setText(entry.isVideo ? "▶ VIDEO PREVIEW" : "🖼 LOSSLESS PHOTO");
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            badge.setTextColor(0xFFFFFFFF);
            badge.setGravity(Gravity.CENTER);
            hero.addView(badge);

            LinearLayout.LayoutParams hlp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
            hlp.bottomMargin = AndroidUtilities.dp(12);
            root.addView(hero, hlp);
        }

        TextView statusPill = makeBackupStatusPill(context, entry.state, false);
        root.addView(statusPill, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        TextView titleTv = new TextView(context);
        titleTv.setText(entry.displayName);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(0xFFFFFFFF);
        titleTv.setPadding(0, AndroidUtilities.dp(6), 0, 0);
        root.addView(titleTv);

        TextView metaTv = new TextView(context);
        metaTv.setText("Folder: " + entry.folderName + "\nSize: " + formatBytes(entry.size) + "\nDate: " + dateStr);
        metaTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        metaTv.setTextColor(0xFFB4C5DB);
        metaTv.setPadding(0, AndroidUtilities.dp(6), 0, AndroidUtilities.dp(4));
        root.addView(metaTv);

        AlertDialog.Builder dlg = new AlertDialog.Builder(context).setView(root);
        if (entry.state == BackupState.NOT_BACKED_UP) {
            dlg.setPositiveButton("Backup Now", (d, w) -> backupLocalEntryNow(context, entry));
            dlg.setNeutralButton("Share", (d, w) -> shareGalleryEntryViaOs(context, entry));
            dlg.setNegativeButton("Close", null);
        } else {
            dlg.setPositiveButton("Download", (d, w) -> downloadNodeToDevice(context, entry.cloudNode));
            dlg.setNeutralButton("Share", (d, w) -> showDualShareDialog(context, entry.cloudNode));
            dlg.setNegativeButton("Delete", (d, w) -> softDeleteNode(NanoCloudProtocol.StoragePillar.PHOTOS, entry.cloudNode, TAB_PHOTOS));
        }
        dlg.show();
    }

    private void showAudioPlayerDialog(Context context, GalleryEntry entry) {
        String dateStr = new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(new Date(entry.mtime));

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(16), AndroidUtilities.dp(18), AndroidUtilities.dp(10));
        root.setBackgroundColor(0xFF101622);

        root.addView(makeBackupStatusPill(context, entry.state, false),
                LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        TextView titleTv = new TextView(context);
        titleTv.setText("♪  " + entry.displayName);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextColor(0xFFFFFFFF);
        titleTv.setPadding(0, AndroidUtilities.dp(6), 0, 0);
        root.addView(titleTv);

        TextView metaTv = new TextView(context);
        metaTv.setText("Folder: " + entry.folderName + " • " + formatBytes(entry.size) + "\nDate: " + dateStr);
        metaTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        metaTv.setTextColor(0xFFB4C5DB);
        metaTv.setPadding(0, AndroidUtilities.dp(6), 0, AndroidUtilities.dp(12));
        root.addView(metaTv);

        TextView statusTv = new TextView(context);
        statusTv.setText("Tap Play to preview audio");
        statusTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        statusTv.setTextColor(0xFFFFB74D);
        statusTv.setPadding(0, 0, 0, AndroidUtilities.dp(10));
        root.addView(statusTv);

        final MediaPlayer[] playerHolder = new MediaPlayer[1];
        TextView playBtn = makeButton(context, "▶ Play Preview", true, null);
        playBtn.setOnClickListener(v -> {
            if (playerHolder[0] != null) {
                try {
                    if (playerHolder[0].isPlaying()) {
                        playerHolder[0].pause();
                        playBtn.setText("▶ Resume");
                        statusTv.setText("Paused");
                    } else {
                        playerHolder[0].start();
                        playBtn.setText("⏸ Pause");
                        statusTv.setText("Playing...");
                    }
                } catch (Exception ignored) {
                }
                return;
            }
            if (entry.localUri != null) {
                try {
                    MediaPlayer mp = new MediaPlayer();
                    mp.setDataSource(context, entry.localUri);
                    mp.prepare();
                    mp.setOnCompletionListener(m -> {
                        playBtn.setText("▶ Play Preview");
                        statusTv.setText("Playback finished");
                    });
                    mp.start();
                    playerHolder[0] = mp;
                    playBtn.setText("⏸ Pause");
                    statusTv.setText("Playing local audio...");
                    return;
                } catch (Exception ignored) {
                }
            }
            if (entry.cloudNode == null || entry.cloudNode.parts.isEmpty() || entry.cloudNode.parts.get(0).msgId <= 0) {
                statusTv.setText("Awaiting cloud confirmation before playback.");
                return;
            }
            statusTv.setText("Fetching audio from cloud for preview...");
            playBtn.setEnabled(false);
            File cacheStage = new File(context.getFilesDir(), "cache/nanocloud_audio/" + entry.displayName);
            NanoCloudBridge.downloadNodeParts(context, currentAccount, entry.cloudNode, cacheStage, (ok, localFile) -> {
                playBtn.setEnabled(true);
                if (!ok || localFile == null || !localFile.exists()) {
                    statusTv.setText("Could not load audio track.");
                    return;
                }
                try {
                    MediaPlayer mp = new MediaPlayer();
                    mp.setDataSource(localFile.getAbsolutePath());
                    mp.prepare();
                    mp.setOnCompletionListener(m -> {
                        playBtn.setText("▶ Play Preview");
                        statusTv.setText("Playback finished");
                    });
                    mp.start();
                    playerHolder[0] = mp;
                    playBtn.setText("⏸ Pause");
                    statusTv.setText("Playing lossless cloud audio...");
                } catch (Exception e) {
                    statusTv.setText("Unsupported audio format for preview.");
                }
            });
        });
        root.addView(playBtn);

        AlertDialog.Builder dlg = new AlertDialog.Builder(context).setView(root);
        if (entry.state == BackupState.NOT_BACKED_UP) {
            dlg.setPositiveButton("Backup Now", (d, w) -> backupLocalEntryNow(context, entry));
            dlg.setNeutralButton("Share", (d, w) -> shareGalleryEntryViaOs(context, entry));
            dlg.setNegativeButton("Close", null);
        } else {
            dlg.setPositiveButton("Download", (d, w) -> downloadNodeToDevice(context, entry.cloudNode));
            dlg.setNeutralButton("Share", (d, w) -> showDualShareDialog(context, entry.cloudNode));
            dlg.setNegativeButton("Delete", (d, w) -> softDeleteNode(NanoCloudProtocol.StoragePillar.PHOTOS, entry.cloudNode, TAB_AUDIOS));
        }
        AlertDialog dialog = dlg.create();
        dialog.setOnDismissListener(d -> {
            if (playerHolder[0] != null) {
                try {
                    playerHolder[0].stop();
                } catch (Exception ignored) {
                }
                try {
                    playerHolder[0].release();
                } catch (Exception ignored) {
                }
                playerHolder[0] = null;
            }
        });
        dialog.show();
    }

    private void showGalleryEntryMenu(Context context, GalleryEntry entry, int tabToRefresh) {
        if (entry.state == BackupState.NOT_BACKED_UP) {
            String[] labels = {"Backup Now to NanoCloud", "Share via Apps"};
            new AlertDialog.Builder(context)
                    .setTitle(entry.displayName)
                    .setItems(labels, (d, which) -> {
                        if (which == 0) backupLocalEntryNow(context, entry);
                        else shareGalleryEntryViaOs(context, entry);
                    })
                    .show();
        } else if (entry.cloudNode != null) {
            showItemActionsMenu(context, NanoCloudProtocol.StoragePillar.PHOTOS, entry.cloudNode, tabToRefresh);
        }
    }

    private void shareGalleryEntryViaOs(Context context, GalleryEntry entry) {
        if (entry.localUri != null) {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(entry.mimeType != null ? entry.mimeType : "*/*");
            send.putExtra(Intent.EXTRA_STREAM, entry.localUri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, "Share " + entry.displayName);
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } else if (entry.cloudNode != null) {
            showDualShareDialog(context, entry.cloudNode);
        }
    }

    private static Bitmap tryDecodePreviewBitmap(Context context, String origPath) {
        if (origPath == null || origPath.isEmpty()) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            if (origPath.startsWith("content://")) {
                try (InputStream is = context.getContentResolver().openInputStream(Uri.parse(origPath))) {
                    BitmapFactory.decodeStream(is, null, bounds);
                }
            } else if (new File(origPath).exists()) {
                BitmapFactory.decodeFile(origPath, bounds);
            } else {
                return null;
            }
            int sample = 1;
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            while (maxDim / sample > 900) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            if (origPath.startsWith("content://")) {
                try (InputStream is = context.getContentResolver().openInputStream(Uri.parse(origPath))) {
                    return BitmapFactory.decodeStream(is, null, opts);
                }
            }
            return BitmapFactory.decodeFile(origPath, opts);
        } catch (Exception ignored) {
            return null;
        }
    }

    // -------------------------------------------------------------------------
    // Shared Item Menus, Soft-Delete, Download, Dual Share, Pickers
    // -------------------------------------------------------------------------
    private void showItemActionsMenu(
            Context context,
            NanoCloudProtocol.StoragePillar pillar,
            NanoCloudIndexStore.IndexNode node,
            int tabToRefresh
    ) {
        String title = NanoCloudIndexStore.baseOf(node.path);
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        if (!node.isDir()) {
            labels.add("Download Lossless Original");
            actions.add(() -> downloadNodeToDevice(context, node));

            labels.add("Share (Normal Apps / Direct Forward)");
            actions.add(() -> showDualShareDialog(context, node));
        }
        if (pillar == NanoCloudProtocol.StoragePillar.DRIVE) {
            labels.add("Rename");
            actions.add(() -> promptRenameDriveItem(context, node));
        }
        labels.add("Move to Recycle Bin (#deleted)");
        actions.add(() -> softDeleteNode(pillar, node, tabToRefresh));

        new AlertDialog.Builder(context)
                .setTitle(title)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void promptRenameDriveItem(Context context, NanoCloudIndexStore.IndexNode node) {
        EditText input = new EditText(context);
        input.setText(NanoCloudIndexStore.baseOf(node.path));
        new AlertDialog.Builder(context)
                .setTitle("Rename Item")
                .setView(input)
                .setPositiveButton("Rename", (d, w) -> {
                    String newName = input.getText().toString().trim();
                    if (!newName.isEmpty()) {
                        String newPath = NanoCloudIndexStore.normalizePath(
                                NanoCloudIndexStore.parentOf(node.path) + "/" + newName);
                        if (driveStore.move(node.path, newPath, false)) {
                            driveStore.saveToDiskAtomic();
                            scheduleMapSync(NanoCloudProtocol.StoragePillar.DRIVE);
                            renderTabContent(TAB_DRIVE);
                        }
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void promptLogout(Context context) {
        new AlertDialog.Builder(context)
                .setTitle("Log Out of NanoCloud")
                .setMessage("Sign out of your NanoCloud session on this device? All cloud files stay safe.")
                .setPositiveButton("Log Out", (d, w) -> NanoCloudBridge.logoutAccount(currentAccount))
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void softDeleteNode(
            NanoCloudProtocol.StoragePillar pillar,
            NanoCloudIndexStore.IndexNode node,
            int tabToRefresh
    ) {
        NanoCloudIndexStore store = storeFor(pillar);
        if (store.softDelete(node.path)) {
            syncDeletedStateCaption(pillar, node, true);
            store.saveToDiskAtomic();
            scheduleMapSync(pillar);
            renderTabContent(tabToRefresh);
        }
    }

    private void syncDeletedStateCaption(
            NanoCloudProtocol.StoragePillar pillar,
            NanoCloudIndexStore.IndexNode node,
            boolean deleted
    ) {
        if (node.parts.isEmpty()) return;
        String drivePath = (pillar == NanoCloudProtocol.StoragePillar.DRIVE) ? node.path : "";
        boolean includePhotos = (pillar == NanoCloudProtocol.StoragePillar.PHOTOS)
                || (pillar == NanoCloudProtocol.StoragePillar.DRIVE && "g".equals(node.category));
        String devId = (node.deviceId != null && !node.deviceId.isEmpty())
                ? node.deviceId
                : NanoCloudBridge.getDeviceId(currentAccount);
        String orig = (node.origPath != null && !node.origPath.isEmpty()) ? node.origPath : node.path;

        for (int i = 0; i < node.parts.size(); i++) {
            NanoCloudIndexStore.FilePart part = node.parts.get(i);
            if (part.msgId <= 0) continue;
            String caption = NanoCloudProtocol.buildFileCaption(
                    devId,
                    node.serial,
                    node.category,
                    node.mtime,
                    orig,
                    drivePath,
                    node.parts.size() > 1 ? (i + 1) : 0,
                    node.parts.size() > 1 ? node.parts.size() : 0,
                    node.chunkGroupId,
                    pillar,
                    node.isAutoSync,
                    includePhotos,
                    deleted);
            NanoCloudBridge.editSavedMessageCaption(currentAccount, part.msgId, caption, null);
        }
    }

    private void downloadNodeToDevice(Context context, NanoCloudIndexStore.IndexNode node) {
        if (node == null || node.parts.isEmpty() || node.parts.get(0).msgId <= 0) {
            Toast.makeText(context, "Awaiting cloud confirmation...", Toast.LENGTH_SHORT).show();
            return;
        }
        String fileName = NanoCloudIndexStore.baseOf(node.path);
        Toast.makeText(context, "Downloading " + fileName + "...", Toast.LENGTH_SHORT).show();
        File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File dest = new File(new File(downloadsDir, "NanoCloud"), fileName);
        NanoCloudBridge.downloadNodeParts(context, currentAccount, node, dest, (ok, localFile) -> {
            if (!ok || localFile == null || !localFile.exists()) {
                Toast.makeText(context, "Download failed for " + fileName, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(context, "Saved to " + localFile.getAbsolutePath(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void showDualShareDialog(Context context, NanoCloudIndexStore.IndexNode node) {
        if (node == null || node.parts.isEmpty() || node.parts.get(0).msgId <= 0) {
            Toast.makeText(context, "Wait for cloud sync before sharing.", Toast.LENGTH_SHORT).show();
            return;
        }
        long msgId = node.parts.get(0).msgId;
        String fileName = NanoCloudIndexStore.baseOf(node.path);

        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(12), AndroidUtilities.dp(18), AndroidUtilities.dp(6));

        TextView label = new TextView(context);
        label.setText("Direct Forward Recipient (@username or +phone):");
        box.addView(label);

        EditText recipientInput = new EditText(context);
        recipientInput.setHint("@username or +8801...");
        box.addView(recipientInput);

        CheckBox stripCheck = new CheckBox(context);
        stripCheck.setText("Telegram user (strip NanoCloud tags)");
        stripCheck.setChecked(false);
        box.addView(stripCheck);

        new AlertDialog.Builder(context)
                .setTitle("Share: " + fileName)
                .setView(box)
                .setPositiveButton("Direct Forward", (d, w) -> {
                    if (node.parts.size() > 1) {
                        Toast.makeText(context, "Files > 1.9 GB use Normal Share to reassemble chunks.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    String recipient = recipientInput.getText().toString().trim();
                    if (recipient.isEmpty()) {
                        Toast.makeText(context, "Enter @username or phone number", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    NanoCloudBridge.forwardSavedMessageToRecipient(
                            currentAccount,
                            msgId,
                            recipient,
                            stripCheck.isChecked(),
                            (ok, info) -> Toast.makeText(context, info, Toast.LENGTH_LONG).show());
                })
                .setNeutralButton("Normal Share (Apps)", (d, w) -> {
                    Toast.makeText(context, "Downloading for OS Share...", Toast.LENGTH_SHORT).show();
                    File shareStage = new File(context.getFilesDir(), "cache/nanocloud_share/" + fileName);
                    NanoCloudBridge.downloadNodeParts(context, currentAccount, node, shareStage, (ok, localFile) -> {
                        if (!ok || localFile == null) {
                            Toast.makeText(context, "Could not prepare file to share", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        if (!NanoCloudBridge.shareLocalFileViaOs(context, localFile, fileName, "*/*")) {
                            Toast.makeText(context, "No share app available", Toast.LENGTH_SHORT).show();
                        }
                    });
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void promptCreateFolder(Context context) {
        EditText input = new EditText(context);
        input.setHint("Folder name");
        new AlertDialog.Builder(context)
                .setTitle("New NanoDrive Folder")
                .setView(input)
                .setPositiveButton("Create", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        String path = NanoCloudIndexStore.normalizePath(currentDriveDir + "/" + name);
                        driveStore.mkdirp(path, false);
                        driveStore.saveToDiskAtomic();
                        scheduleMapSync(NanoCloudProtocol.StoragePillar.DRIVE);
                        renderTabContent(TAB_DRIVE);
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void launchPicker(int requestCode, String mime) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mime);
        startActivityForResult(intent, requestCode);
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Context context = getParentActivity();
        if (context == null) return;
        Uri uri = data.getData();
        String fileName = queryDisplayName(context, uri);
        long size = queryFileSize(context, uri);
        String mime = context.getContentResolver().getType(uri);
        long now = System.currentTimeMillis();
        long serial = ++serialCounter;
        String deviceId = NanoCloudBridge.getDeviceId(currentAccount);
        String[] cidHolder = new String[1];

        if (requestCode == REQ_UPLOAD_PHOTO || requestCode == REQ_UPLOAD_AUDIO) {
            boolean isAudio = (requestCode == REQ_UPLOAD_AUDIO) || isAudioName(fileName, mime);
            String fallbackFolder = isAudio ? "Audio" : "Camera";
            String folder = extractSourceFolder(uri, fallbackFolder);
            String virtualPath = NanoCloudIndexStore.normalizePath("/" + folder + "/" + fileName);
            String cat = isAudio ? "a" : "g";

            int parts = NanoCloudBridge.uploadFileOrChunks(
                    context, currentAccount, null, uri, fileName, size,
                    deviceId, serial, cat, now, null,
                    NanoCloudProtocol.StoragePillar.PHOTOS, false, !isAudio, mime, cidHolder);
            if (parts > 0) {
                NanoCloudIndexStore.IndexNode node = new NanoCloudIndexStore.IndexNode();
                node.path = virtualPath;
                node.origPath = uri.toString();
                node.deviceId = deviceId;
                node.serial = serial;
                node.category = cat;
                node.size = size;
                node.mtime = now;
                node.chunkGroupId = cidHolder[0] != null ? cidHolder[0] : "";
                photosStore.putFile(node);
                photosStore.saveToDiskAtomic();
                renderTabContent(isAudio ? TAB_AUDIOS : TAB_PHOTOS);
                Toast.makeText(context, "Uploading (" + folder + "): " + fileName, Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQ_UPLOAD_DRIVE_MANUAL || requestCode == REQ_UPLOAD_DRIVE_AUTOSYNC) {
            boolean autoSync = (requestCode == REQ_UPLOAD_DRIVE_AUTOSYNC);
            String drivePath = NanoCloudIndexStore.normalizePath(currentDriveDir + "/" + fileName);
            String cat = isAudioName(fileName, mime)
                    ? "a"
                    : (mime != null && (mime.startsWith("image/") || mime.startsWith("video/"))) ? "g" : "f";
            int parts = NanoCloudBridge.uploadFileOrChunks(
                    context, currentAccount, null, uri, fileName, size,
                    deviceId, serial, cat, now, drivePath,
                    NanoCloudProtocol.StoragePillar.DRIVE, autoSync, "g".equals(cat), mime, cidHolder);
            if (parts > 0) {
                NanoCloudIndexStore.IndexNode node = new NanoCloudIndexStore.IndexNode();
                node.path = drivePath;
                node.origPath = uri.toString();
                node.deviceId = deviceId;
                node.serial = serial;
                node.category = cat;
                node.size = size;
                node.mtime = now;
                node.isAutoSync = autoSync;
                node.chunkGroupId = cidHolder[0] != null ? cidHolder[0] : "";
                driveStore.putFile(node);
                driveStore.saveToDiskAtomic();
                renderTabContent(TAB_DRIVE);
                Toast.makeText(context, "Uploading to NanoDrive: " + fileName, Toast.LENGTH_SHORT).show();
            }
        }
    }

    // -------------------------------------------------------------------------
    // Unified Local + Cloud Merge & Classification Helpers
    // -------------------------------------------------------------------------
    private List<GalleryEntry> buildUnifiedMediaEntries(boolean audioOnly, String query) {
        String lowerQ = query == null ? "" : query.trim().toLowerCase(Locale.US);
        List<NanoCloudIndexStore.IndexNode> cloudAll = new ArrayList<>();
        collectRecursive(photosStore, "/", "", cloudAll);

        Map<String, NanoCloudIndexStore.IndexNode> byNameSize = new HashMap<>();
        Map<String, NanoCloudIndexStore.IndexNode> byOrigPath = new HashMap<>();
        for (NanoCloudIndexStore.IndexNode n : cloudAll) {
            if (n.isDir()) continue;
            if (isAudioNode(n) != audioOnly) continue;
            String key = NanoCloudIndexStore.baseOf(n.path).toLowerCase(Locale.US) + "|" + n.size;
            byNameSize.putIfAbsent(key, n);
            if (n.origPath != null && !n.origPath.isEmpty()) {
                byOrigPath.putIfAbsent(n.origPath, n);
            }
        }

        Set<NanoCloudIndexStore.IndexNode> consumed = new HashSet<>();
        List<GalleryEntry> unified = new ArrayList<>();

        for (GalleryEntry local : localDeviceMedia) {
            if (local.isAudio != audioOnly) continue;
            if (!lowerQ.isEmpty()
                    && !local.displayName.toLowerCase(Locale.US).contains(lowerQ)
                    && !local.folderName.toLowerCase(Locale.US).contains(lowerQ)) {
                continue;
            }
            GalleryEntry merged = new GalleryEntry();
            merged.displayName = local.displayName;
            merged.folderName = local.folderName;
            merged.size = local.size;
            merged.mtime = local.mtime;
            merged.mimeType = local.mimeType;
            merged.isVideo = local.isVideo;
            merged.isAudio = local.isAudio;
            merged.localUri = local.localUri;

            String uriStr = local.localUri != null ? local.localUri.toString() : "";
            String matchKey = local.displayName.toLowerCase(Locale.US) + "|" + local.size;
            NanoCloudIndexStore.IndexNode match = !uriStr.isEmpty() ? byOrigPath.get(uriStr) : null;
            if (match == null) {
                match = byNameSize.get(matchKey);
            }
            if (match != null) {
                consumed.add(match);
                merged.cloudNode = match;
                merged.state = (!match.parts.isEmpty() && match.parts.get(0).msgId > 0)
                        ? BackupState.BACKED_UP
                        : BackupState.BACKING_UP;
            } else {
                merged.state = BackupState.NOT_BACKED_UP;
            }
            unified.add(merged);
        }

        for (NanoCloudIndexStore.IndexNode n : cloudAll) {
            if (n.isDir() || isAudioNode(n) != audioOnly || consumed.contains(n)) continue;
            String baseName = NanoCloudIndexStore.baseOf(n.path);
            String folder = sourceFolderOf(n);
            if (!lowerQ.isEmpty()
                    && !baseName.toLowerCase(Locale.US).contains(lowerQ)
                    && !folder.toLowerCase(Locale.US).contains(lowerQ)) {
                continue;
            }
            GalleryEntry cloudOnly = new GalleryEntry();
            cloudOnly.displayName = baseName;
            cloudOnly.folderName = folder;
            cloudOnly.size = n.size;
            cloudOnly.mtime = n.mtime;
            cloudOnly.isVideo = isVideoName(baseName);
            cloudOnly.isAudio = audioOnly;
            cloudOnly.cloudNode = n;
            cloudOnly.state = (!n.parts.isEmpty() && n.parts.get(0).msgId > 0)
                    ? BackupState.BACKED_UP
                    : BackupState.BACKING_UP;
            unified.add(cloudOnly);
        }

        Collections.sort(unified, (a, b) -> Long.compare(b.mtime, a.mtime));
        return unified;
    }

    private boolean matchesBackupFilter(GalleryEntry entry) {
        if (backupStatusFilter == BACKUP_FILTER_BACKED_UP) {
            return entry.state == BackupState.BACKED_UP || entry.state == BackupState.BACKING_UP;
        }
        if (backupStatusFilter == BACKUP_FILTER_NOT_BACKED_UP) {
            return entry.state == BackupState.NOT_BACKED_UP;
        }
        return true;
    }

    private String backupFilterLabel() {
        if (backupStatusFilter == BACKUP_FILTER_BACKED_UP) return "Filter: Backed Up";
        if (backupStatusFilter == BACKUP_FILTER_NOT_BACKED_UP) return "Filter: Not Backed Up";
        return "Filter: All (Both)";
    }

    private static boolean isAudioNode(NanoCloudIndexStore.IndexNode node) {
        return "a".equals(node.category) || isAudioName(node.path, null);
    }

    private static boolean isAudioName(String name, String mime) {
        if (mime != null && mime.startsWith("audio/")) return true;
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.US);
        return lower.endsWith(".mp3") || lower.endsWith(".m4a") || lower.endsWith(".wav")
                || lower.endsWith(".ogg") || lower.endsWith(".opus") || lower.endsWith(".aac")
                || lower.endsWith(".flac") || lower.endsWith(".amr");
    }

    private static String extractSourceFolder(Uri uri, String fallback) {
        if (uri == null) return fallback;
        String path = uri.getPath();
        if (path == null || path.isEmpty()) return fallback;
        int colon = path.lastIndexOf(':');
        if (colon >= 0 && colon + 1 < path.length()) {
            path = path.substring(colon + 1);
        }
        path = path.replace('\\', '/');
        int lastSlash = path.lastIndexOf('/');
        if (lastSlash <= 0) return fallback;
        String dirPart = path.substring(0, lastSlash);
        int prevSlash = dirPart.lastIndexOf('/');
        String leaf = (prevSlash >= 0) ? dirPart.substring(prevSlash + 1) : dirPart;
        if (leaf.isEmpty() || leaf.matches("\\d+")) return fallback;
        return leaf;
    }

    private static String sourceFolderOf(NanoCloudIndexStore.IndexNode node) {
        String parent = NanoCloudIndexStore.parentOf(node.path);
        if (!"/".equals(parent)) {
            return NanoCloudIndexStore.baseOf(parent);
        }
        if (node.origPath != null && !node.origPath.isEmpty()) {
            String lower = node.origPath.toLowerCase(Locale.US);
            if (lower.contains("whatsapp")) return "WhatsApp Media";
            if (lower.contains("messenger")) return "Messenger";
            if (lower.contains("screenshots")) return "Screenshots";
        }
        return isAudioNode(node) ? "Audio" : "Camera";
    }

    private static boolean isMessagingFolderName(String folder) {
        if (folder == null) return false;
        String l = folder.toLowerCase(Locale.US);
        return l.contains("whatsapp") || l.contains("messenger") || l.contains("telegram")
                || l.contains("viber") || l.contains("imo") || l.contains("signal")
                || l.contains(".statuses");
    }

    private static boolean isMessagingEntry(GalleryEntry entry) {
        return isMessagingFolderName(entry.folderName)
                || (entry.cloudNode != null && isMessagingFolderName(entry.cloudNode.origPath));
    }

    private static boolean matchesAlbum(GalleryEntry entry, String albumKey) {
        if ("__ALL__".equals(albumKey)) return true;
        if ("__VIDEOS__".equals(albumKey)) return entry.isVideo;
        if ("__CAMERA__".equals(albumKey)) {
            return "Camera".equalsIgnoreCase(entry.folderName) || "DCIM".equalsIgnoreCase(entry.folderName);
        }
        return entry.folderName.equalsIgnoreCase(albumKey);
    }

    private static String albumDisplayTitle(String albumKey) {
        if ("__ALL__".equals(albumKey)) return "All Photos & Videos";
        if ("__CAMERA__".equals(albumKey)) return "Camera";
        if ("__VIDEOS__".equals(albumKey)) return "Videos";
        return albumKey;
    }

    private static void collectRecursive(
            NanoCloudIndexStore store,
            String dir,
            String query,
            List<NanoCloudIndexStore.IndexNode> out
    ) {
        String lowerQ = query == null ? "" : query.trim().toLowerCase(Locale.US);
        for (NanoCloudIndexStore.IndexNode n : store.listActive(dir)) {
            if (lowerQ.isEmpty() || n.path.toLowerCase(Locale.US).contains(lowerQ)
                    || (n.origPath != null && n.origPath.toLowerCase(Locale.US).contains(lowerQ))) {
                out.add(n);
            }
            if (n.isDir()) {
                collectRecursive(store, n.path, query, out);
            }
        }
    }

    private static boolean isVideoName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.US);
        return lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".mkv")
                || lower.endsWith(".avi") || lower.endsWith(".webm");
    }

    private static String extBadge(String path) {
        String base = NanoCloudIndexStore.baseOf(path);
        int dot = base.lastIndexOf('.');
        if (dot > 0 && dot < base.length() - 1) {
            String ext = base.substring(dot + 1).toUpperCase(Locale.US);
            return ext.length() > 4 ? ext.substring(0, 4) : ext;
        }
        return "FILE";
    }

    private static String queryDisplayName(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String name = c.getString(idx);
                    if (name != null && !name.isEmpty()) return name;
                }
            }
        } catch (Exception ignored) {
        }
        return "file_" + System.currentTimeMillis();
    }

    private static long queryFileSize(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.SIZE);
                if (idx >= 0) return c.getLong(idx);
            }
        } catch (Exception ignored) {
        }
        return 0L;
    }

    // -------------------------------------------------------------------------
    // Status Badges & UI Builders
    // -------------------------------------------------------------------------
    private static String statusIconOnly(BackupState state) {
        if (state == BackupState.BACKED_UP) return "☁✓";
        if (state == BackupState.BACKING_UP) return "↑";
        return "☁✕";
    }

    private static String statusTextLabel(BackupState state) {
        if (state == BackupState.BACKED_UP) return "Backed Up";
        if (state == BackupState.BACKING_UP) return "Backing Up...";
        return "Not Backed Up";
    }

    private static int statusColor(BackupState state) {
        if (state == BackupState.BACKED_UP) return 0xCC2E9E6B;
        if (state == BackupState.BACKING_UP) return 0xCC2AABEE;
        return 0xCC9C6324;
    }

    private TextView makeBackupStatusPill(Context context, BackupState state, boolean compact) {
        TextView tv = new TextView(context);
        tv.setText(compact ? statusIconOnly(state) : (statusIconOnly(state) + " " + statusTextLabel(state)));
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, compact ? 10 : 11);
        tv.setTextColor(0xFFFFFFFF);
        tv.setPadding(
                AndroidUtilities.dp(compact ? 6 : 8),
                AndroidUtilities.dp(compact ? 2 : 3),
                AndroidUtilities.dp(compact ? 6 : 8),
                AndroidUtilities.dp(compact ? 2 : 3));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(6));
        bg.setColor(statusColor(state));
        tv.setBackground(bg);
        return tv;
    }

    private interface StringConsumer {
        void accept(String value);
    }

    private interface CardClickHandler {
        void onClick(String[] cardData);
    }

    private void renderTwoColumnFolderGrid(
            Context context,
            LinearLayout container,
            List<String[]> cards,
            CardClickHandler onTap,
            CardClickHandler onLongPress
    ) {
        for (int i = 0; i < cards.size(); i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = LayoutHelper.createLinear(
                    LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
            rlp.bottomMargin = AndroidUtilities.dp(8);
            row.setLayoutParams(rlp);

            for (int col = 0; col < 2; col++) {
                int idx = i + col;
                if (idx < cards.size()) {
                    String[] data = cards.get(idx);
                    View card = makeFolderTileCard(context, data[0], data[1], data[3],
                            v -> { if (onTap != null) onTap.onClick(data); },
                            onLongPress != null ? v -> { onLongPress.onClick(data); return true; } : null);
                    LinearLayout.LayoutParams clp = LayoutHelper.createLinear(0, 92, 1.0f);
                    if (col == 0) clp.rightMargin = AndroidUtilities.dp(8);
                    card.setLayoutParams(clp);
                    row.addView(card);
                } else {
                    View spacer = new View(context);
                    LinearLayout.LayoutParams slp = LayoutHelper.createLinear(0, 92, 1.0f);
                    spacer.setLayoutParams(slp);
                    row.addView(spacer);
                }
            }
            container.addView(row);
        }
    }

    private View makeFolderTileCard(
            Context context,
            String title,
            String countText,
            String badgeTag,
            View.OnClickListener onTap,
            View.OnLongClickListener onLongPress
    ) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(12), AndroidUtilities.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(12));
        bg.setColor("PINNED".equals(badgeTag) ? 0x26E68A00 : 0x16888888);
        card.setBackground(bg);
        card.setOnClickListener(onTap);
        if (onLongPress != null) card.setOnLongClickListener(onLongPress);

        TextView badge = new TextView(context);
        badge.setText(badgeTag);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9);
        badge.setTextColor("HIDDEN".equals(badgeTag) ? 0xFFFFD54F : 0xFF8AC8FF);
        card.addView(badge);

        TextView t = new TextView(context);
        t.setText(title);
        t.setMaxLines(1);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        t.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(2));
        card.addView(t);

        TextView sub = new TextView(context);
        sub.setText(countText + (countText.contains("tracks") ? "" : " items"));
        sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        sub.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        card.addView(sub);
        return card;
    }

    private EditText makeSearchBox(Context context, String hint, String initial, StringConsumer onChanged) {
        EditText et = new EditText(context);
        et.setHint(hint);
        et.setText(initial);
        et.setSingleLine(true);
        et.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        et.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        et.setHintTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        et.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(9), AndroidUtilities.dp(12), AndroidUtilities.dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(10));
        bg.setColor(0x14888888);
        et.setBackground(bg);
        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
        lp.bottomMargin = AndroidUtilities.dp(10);
        et.setLayoutParams(lp);
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                onChanged.accept(s != null ? s.toString() : "");
            }
        });
        return et;
    }

    private View makeBreadcrumbRow(Context context, String rootLabel, String currentPath, StringConsumer onNavigate) {
        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        row.addView(makeBreadcrumbChip(context, rootLabel, v -> onNavigate.accept("/")));
        String[] segs = currentPath.split("/");
        StringBuilder accum = new StringBuilder();
        for (String seg : segs) {
            if (seg.isEmpty()) continue;
            accum.append('/').append(seg);
            final String target = accum.toString();
            TextView sep = new TextView(context);
            sep.setText(" › ");
            sep.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
            row.addView(sep);
            row.addView(makeBreadcrumbChip(context, seg, v -> onNavigate.accept(target)));
        }
        hsv.addView(row);
        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
        lp.bottomMargin = AndroidUtilities.dp(8);
        hsv.setLayoutParams(lp);
        return hsv;
    }

    private TextView makeBreadcrumbChip(Context context, String text, View.OnClickListener onClick) {
        TextView chip = new TextView(context);
        chip.setText(text);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setTextColor(getThemedColor(Theme.key_chats_actionBackground));
        chip.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(4), AndroidUtilities.dp(8), AndroidUtilities.dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(6));
        bg.setColor(0x18888888);
        chip.setBackground(bg);
        chip.setOnClickListener(onClick);
        return chip;
    }

    private TextView makeHeader(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19);
        tv.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        tv.setPadding(0, 0, 0, AndroidUtilities.dp(8));
        return tv;
    }

    private LinearLayout makeActionRow(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, AndroidUtilities.dp(10));
        return row;
    }

    private TextView makeButton(Context context, String label, boolean primary, View.OnClickListener onClick) {
        TextView btn = new TextView(context);
        btn.setText(label);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setTextColor(primary ? 0xFFFFFFFF : getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        btn.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(10), AndroidUtilities.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(8));
        bg.setColor(primary ? getThemedColor(Theme.key_chats_actionBackground) : 0x1F888888);
        btn.setBackground(bg);
        btn.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
        lp.rightMargin = AndroidUtilities.dp(6);
        btn.setLayoutParams(lp);
        return btn;
    }

    private TextView makeDangerButton(Context context, String label, View.OnClickListener onClick) {
        TextView btn = makeButton(context, label, false, onClick);
        btn.setTextColor(0xFFFFD8DC);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(8));
        bg.setColor(0xFF7A242D);
        btn.setBackground(bg);
        return btn;
    }

    private View makeEmptyNote(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        tv.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        tv.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8));
        return tv;
    }

    private LinearLayout makeExplorerRow(
            Context context,
            String badgeText,
            int badgeColor,
            String title,
            String subtitle,
            View.OnClickListener onTap,
            View.OnClickListener onMenu
    ) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(10));
        bg.setColor(0x14888888);
        card.setBackground(bg);
        if (onTap != null) {
            card.setOnClickListener(onTap);
        }

        TextView badge = new TextView(context);
        badge.setText(badgeText);
        badge.setGravity(Gravity.CENTER);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        badge.setTextColor(0xFFFFFFFF);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(AndroidUtilities.dp(8));
        badgeBg.setColor(badgeColor);
        badge.setBackground(badgeBg);
        LinearLayout.LayoutParams blp = LayoutHelper.createLinear(38, 38);
        blp.rightMargin = AndroidUtilities.dp(10);
        card.addView(badge, blp);

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(context);
        t.setText(title);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textCol.addView(t);

        TextView s = new TextView(context);
        s.setText(subtitle);
        s.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        s.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textCol.addView(s);
        card.addView(textCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        TextView menuBtn = new TextView(context);
        menuBtn.setText("⋮");
        menuBtn.setGravity(Gravity.CENTER);
        menuBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        menuBtn.setTypeface(Typeface.DEFAULT_BOLD);
        menuBtn.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        menuBtn.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(6), AndroidUtilities.dp(10), AndroidUtilities.dp(6));
        menuBtn.setOnClickListener(onMenu);
        card.addView(menuBtn);

        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
        lp.bottomMargin = AndroidUtilities.dp(8);
        card.setLayoutParams(lp);
        return card;
    }

    private LinearLayout makeBaseCard(
            Context context,
            String title,
            String subtitle,
            View.OnClickListener onTap
    ) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(10), AndroidUtilities.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(10));
        bg.setColor(0x14888888);
        card.setBackground(bg);
        if (onTap != null) {
            card.setOnClickListener(onTap);
        }

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(context);
        t.setText(title);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        t.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        textCol.addView(t);

        TextView s = new TextView(context);
        s.setText(subtitle);
        s.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        s.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        textCol.addView(s);

        card.addView(textCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
        lp.bottomMargin = AndroidUtilities.dp(8);
        card.setLayoutParams(lp);
        return card;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }
}
