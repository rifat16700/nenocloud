package org.telegram.nanocloud;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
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
 * Pure Light/Dark NanoCloud Mobile UI (Android) following ui-blueprint/nanocloud-ui-blueprint.html:
 *   - Clean top search pill + upload button + circular avatar (backup ring & Account/Theme/Permissions/Trash sheet)
 *   - Photos: Light/Dark Google Photos layout with 3-col real thumbnails, Photos|Folders pill, single Filter menu,
 *     and Full-Screen Black Gallery Viewer (Prev/Next, Info drawer, Back up, Share, Open with, Save to Gallery, Trash)
 *   - Audio: Per-folder Auto-Backup switches + Docked Bottom Audio Player Bar (no modal popups)
 *   - Drive & My PC: Breadcrumbs, Grid/List toggle, + New menu, and Full-Pane Drive File Screen (Open with, Download, Share, Rename, Trash)
 *   - Headless Telegram MTProto sync engine remains completely invisible behind NanoCloudBridge.
 */
public class NanoCloudHomeActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int TAB_PHOTOS = 0;
    private static final int TAB_AUDIOS = 1;
    private static final int TAB_DRIVE = 2;
    private static final int TAB_PC_FILES = 3;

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
    private static final String PREF_DARK_THEME = "dark_theme_enabled";
    private static final String PREF_DRIVE_GRID = "drive_grid_mode";

    private enum BackupState {
        BACKED_UP,
        BACKING_UP,
        NOT_BACKED_UP
    }

    private enum OverlayMode {
        NONE,
        PHOTO_VIEWER,
        DRIVE_FILE,
        ACCOUNT_SHEET,
        TRASH,
        SHARE,
        TRANSFERS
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

        String cacheKey() {
            if (localUri != null) return "u:" + localUri.toString();
            if (cloudNode != null) return "c:" + cloudNode.serial + ":" + displayName;
            return "n:" + displayName + ":" + size;
        }
    }

    // Theme tokens (default Light mode matching blueprint; toggleable to Dark)
    private static final class Palette {
        final int appBg;
        final int sidebarBg;
        final int surface;
        final int surfaceSoft;
        final int searchBg;
        final int border;
        final int text;
        final int textSub;
        final int textMuted;
        final int accent;
        final int accentSoft;
        final int accentText;
        final int accentOnPrimary;
        final int green;
        final int greenSoft;
        final int amber;
        final int amberSoft;
        final int red;
        final int redSoft;

        Palette(boolean dark) {
            if (dark) {
                // Dark Ocean Cyan + Liquid Glass tokens (DESIGN.md)
                appBg = 0xFF07131A;
                sidebarBg = 0xE60B1E28;
                surface = 0xCC0D222E;
                surfaceSoft = 0xCC123040;
                searchBg = 0xCC102A38;
                border = 0x3867E8F9;
                text = 0xFFF0FBFD;
                textSub = 0xFFB6D8E2;
                textMuted = 0xFF7CA5B2;
                accent = 0xFF22D3EE;
                accentSoft = 0x2E22D3EE;
                accentText = 0xFF67E8F9;
                accentOnPrimary = 0xFF062029;
                green = 0xFF4ADE80;
                greenSoft = 0x2A16A34A;
                amber = 0xFFFBBF24;
                amberSoft = 0x2AD97706;
                red = 0xFFF87171;
                redSoft = 0x2ADC2626;
            } else {
                // Light Ocean Cyan + Liquid Glass tokens (DESIGN.md)
                appBg = 0xFFF0FBFD;
                sidebarBg = 0xEBFFFFFF;
                surface = 0xE8FFFFFF;
                surfaceSoft = 0xFFD4F3F8;
                searchBg = 0xE0E6F7FA;
                border = 0x2E0E2D3D;
                text = 0xFF0D1117;
                textSub = 0xFF2B4C59;
                textMuted = 0xFF567A88;
                accent = 0xFF007D9C;
                accentSoft = 0x3367E8F9;
                accentText = 0xFF164E63;
                accentOnPrimary = 0xFFFFFFFF;
                green = 0xFF16A34A;
                greenSoft = 0x2216A34A;
                amber = 0xFFD97706;
                amberSoft = 0x22D97706;
                red = 0xFFDC2626;
                redSoft = 0x22DC2626;
            }
        }
    }

    private int activeTab = TAB_PHOTOS;
    private boolean darkTheme = false;
    private boolean driveGridMode = true;
    private boolean photosShowFolders = false;
    private String selectedPhotoAlbum = null; // null | "__ALL__" | "__CAMERA__" | "__VIDEOS__" | "<folderName>"
    private String currentAudioFolder = null; // null | "__ALL__" | "<folderName>"
    private String currentDriveDir = "/";
    private String currentPcDir = "/";
    private boolean hideMessagingMedia = true;
    private int backupStatusFilter = BACKUP_FILTER_ALL;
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
    private final LruCache<String, Bitmap> thumbCache = new LruCache<>(160);

    // Docked audio player state (native MediaController for cloud, MediaPlayer for local-only)
    private MediaPlayer activeMediaPlayer;
    private MessageObject activeCloudAudioMo;
    private GalleryEntry activeAudioTrack;
    private boolean activeAudioPlaying = false;
    private boolean activeAudioLoading = false;
    private boolean audioUserSeeking = false;
    private SeekBar dockedAudioSeekBar;
    private TextView dockedAudioTimeLabel;
    private ImageView dockedAudioPlayBtn;
    private TextView dockedAudioSubLabel;
    private NanoCloudVideoPlayerView activeVideoPlayerView;
    private boolean autoPromptedPermission = false;
    private int driveSortMode = 0; // 0=Name, 1=Date, 2=Size
    private PdfRenderer activePdfRenderer;
    private ParcelFileDescriptor activePdfPfd;

    private final Runnable audioProgressTicker = new Runnable() {
        @Override
        public void run() {
            if (activeAudioTrack == null) {
                return;
            }
            updateDockedAudioProgressUi();
            AndroidUtilities.runOnUIThread(this, 400L);
        }
    };

    // Overlay navigation state
    private OverlayMode overlayMode = OverlayMode.NONE;
    private List<GalleryEntry> viewerList = Collections.emptyList();
    private int viewerIndex = 0;
    private boolean viewerInfoOpen = false;
    private NanoCloudIndexStore.IndexNode openedFileNode;
    private NanoCloudProtocol.StoragePillar openedFilePillar = NanoCloudProtocol.StoragePillar.DRIVE;
    private NanoCloudIndexStore.IndexNode shareTargetNode;
    private GalleryEntry shareTargetEntry;
    private boolean syncInProgress = false;

    // Persistent root views
    private FrameLayout rootStack;
    private LinearLayout shellColumn;
    private LinearLayout topHeaderBar;
    private ImageView searchIconView;
    private EditText searchInput;
    private ImageView clearSearchBtn;
    private ImageView quickActionBtn;
    private FrameLayout avatarOuter;
    private TextView avatarInitial;
    private FrameLayout contentContainer;
    private LinearLayout dockedAudioBar;
    private LinearLayout bottomNavBar;
    private final LinearLayout[] navItems = new LinearLayout[4];
    private final ImageView[] navIcons = new ImageView[4];
    private final TextView[] navLabels = new TextView[4];
    private FrameLayout overlayLayer;

    @Override
    public boolean onFragmentCreate() {
        NotificationCenter nc = getNotificationCenter();
        nc.addObserver(this, NotificationCenter.messageReceivedByServer);
        nc.addObserver(this, NotificationCenter.fileLoaded);
        nc.addObserver(this, NotificationCenter.fileLoadFailed);
        nc.addObserver(this, NotificationCenter.messagePlayingDidStart);
        nc.addObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
        nc.addObserver(this, NotificationCenter.messagePlayingProgressDidChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        releaseActiveVideoPlayer();
        closeActivePdfRenderer();
        releaseAudioPlayer();
        NotificationCenter nc = getNotificationCenter();
        nc.removeObserver(this, NotificationCenter.messageReceivedByServer);
        nc.removeObserver(this, NotificationCenter.fileLoaded);
        nc.removeObserver(this, NotificationCenter.fileLoadFailed);
        nc.removeObserver(this, NotificationCenter.messagePlayingDidStart);
        nc.removeObserver(this, NotificationCenter.messagePlayingPlayStateChanged);
        nc.removeObserver(this, NotificationCenter.messagePlayingProgressDidChanged);
        for (Runnable r : debouncedSyncRunnables) {
            if (r != null) AndroidUtilities.cancelRunOnUIThread(r);
        }
        super.onFragmentDestroy();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (overlayMode != OverlayMode.NONE) {
            if (invoked) {
                if (overlayMode == OverlayMode.SHARE && openedFileNode != null) {
                    overlayMode = OverlayMode.DRIVE_FILE;
                } else if (overlayMode == OverlayMode.SHARE && !viewerList.isEmpty()) {
                    overlayMode = OverlayMode.PHOTO_VIEWER;
                } else {
                    overlayMode = OverlayMode.NONE;
                }
                renderOverlay();
            }
            return false;
        }
        if (activeTab == TAB_PHOTOS && selectedPhotoAlbum != null) {
            if (invoked) {
                selectedPhotoAlbum = null;
                renderTabContent(TAB_PHOTOS);
            }
            return false;
        }
        if (activeTab == TAB_DRIVE && !"/".equals(currentDriveDir)) {
            if (invoked) {
                currentDriveDir = NanoCloudIndexStore.parentOf(currentDriveDir);
                renderTabContent(TAB_DRIVE);
            }
            return false;
        }
        if (activeTab == TAB_PC_FILES && !"/".equals(currentPcDir)) {
            if (invoked) {
                currentPcDir = NanoCloudIndexStore.parentOf(currentPcDir);
                renderTabContent(TAB_PC_FILES);
            }
            return false;
        }
        return super.onBackPressed(invoked);
    }

    @Override
    public View createView(Context context) {
        loadPreferences(context);
        initStores(context);

        // Hide stock Telegram ActionBar so the rounded Search + Avatar Google suite shell fills top cleanly.
        actionBar.setAddToContainer(false);

        rootStack = new FrameLayout(context);

        shellColumn = new LinearLayout(context);
        shellColumn.setOrientation(LinearLayout.VERTICAL);

        View statusSpacer = new View(context);
        int statusPx = AndroidUtilities.statusBarHeight > 0 ? AndroidUtilities.statusBarHeight : AndroidUtilities.dp(24);
        shellColumn.addView(statusSpacer, new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, statusPx));

        buildTopHeader(context);
        shellColumn.addView(topHeaderBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        contentContainer = new FrameLayout(context);
        shellColumn.addView(contentContainer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1.0f));

        dockedAudioBar = new LinearLayout(context);
        dockedAudioBar.setOrientation(LinearLayout.HORIZONTAL);
        dockedAudioBar.setGravity(Gravity.CENTER_VERTICAL);
        dockedAudioBar.setVisibility(View.GONE);
        shellColumn.addView(dockedAudioBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        buildBottomNav(context);
        shellColumn.addView(bottomNavBar, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        rootStack.addView(shellColumn, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        overlayLayer = new FrameLayout(context);
        overlayLayer.setVisibility(View.GONE);
        rootStack.addView(overlayLayer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        applyShellTheme(context);
        selectTab(activeTab);
        renderDockedAudioBar(context);
        scanDeviceMediaAsync(context);
        if (!hasMediaPermission && !autoPromptedPermission && Build.VERSION.SDK_INT >= 23) {
            autoPromptedPermission = true;
            requestMediaPermissions();
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.getBoolean(NanoCloudBackupService.PREF_AUTO_BACKUP_ENABLED, false)
                && checkMediaPermissions(context)) {
            NanoCloudBackupService.startAutoBackup(context, currentAccount);
        }
        if (!initialSyncStarted) {
            initialSyncStarted = true;
            pullRemoteMaps(context, false);
        }

        fragmentView = rootStack;
        return fragmentView;
    }

    private void buildTopHeader(Context context) {
        topHeaderBar = new LinearLayout(context);
        topHeaderBar.setOrientation(LinearLayout.HORIZONTAL);
        topHeaderBar.setGravity(Gravity.CENTER_VERTICAL);
        topHeaderBar.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(10), AndroidUtilities.dp(14), AndroidUtilities.dp(10));

        LinearLayout searchPill = new LinearLayout(context);
        searchPill.setOrientation(LinearLayout.HORIZONTAL);
        searchPill.setGravity(Gravity.CENTER_VERTICAL);
        searchPill.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(2), AndroidUtilities.dp(10), AndroidUtilities.dp(2));
        searchPill.setTag("search_pill");

        searchIconView = new ImageView(context);
        searchIconView.setImageResource(R.drawable.nc_ic_search);
        searchIconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams siLp = LayoutHelper.createLinear(18, 18);
        siLp.rightMargin = AndroidUtilities.dp(10);
        searchPill.addView(searchIconView, siLp);

        searchInput = new EditText(context);
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        searchInput.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                String q = s != null ? s.toString() : "";
                if (clearSearchBtn != null) {
                    clearSearchBtn.setVisibility(q.isEmpty() ? View.GONE : View.VISIBLE);
                }
                if (activeTab == TAB_PHOTOS) photosQuery = q;
                else if (activeTab == TAB_AUDIOS) audiosQuery = q;
                else if (activeTab == TAB_DRIVE) driveQuery = q;
                else pcQuery = q;
                renderTabContent(activeTab);
            }
        });
        searchPill.addView(searchInput, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        clearSearchBtn = new ImageView(context);
        clearSearchBtn.setImageResource(R.drawable.nc_ic_close);
        clearSearchBtn.setPadding(AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(6));
        clearSearchBtn.setVisibility(View.GONE);
        clearSearchBtn.setOnClickListener(v -> {
            if (searchInput != null) searchInput.setText("");
        });
        searchPill.addView(clearSearchBtn, LayoutHelper.createLinear(28, 28));

        LinearLayout.LayoutParams spLp = LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f);
        spLp.rightMargin = AndroidUtilities.dp(10);
        topHeaderBar.addView(searchPill, spLp);

        quickActionBtn = new ImageView(context);
        quickActionBtn.setImageResource(R.drawable.nc_ic_add);
        quickActionBtn.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
        quickActionBtn.setScaleType(ImageView.ScaleType.FIT_CENTER);
        quickActionBtn.setOnClickListener(v -> handleQuickUploadPress(context, v));
        LinearLayout.LayoutParams qLp = LayoutHelper.createLinear(38, 38);
        qLp.rightMargin = AndroidUtilities.dp(8);
        topHeaderBar.addView(quickActionBtn, qLp);

        avatarOuter = new FrameLayout(context);
        avatarOuter.setPadding(AndroidUtilities.dp(2), AndroidUtilities.dp(2), AndroidUtilities.dp(2), AndroidUtilities.dp(2));
        avatarInitial = new TextView(context);
        avatarInitial.setGravity(Gravity.CENTER);
        avatarInitial.setTypeface(Typeface.DEFAULT_BOLD);
        avatarInitial.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        avatarOuter.addView(avatarInitial, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        avatarOuter.setOnClickListener(v -> {
            overlayMode = OverlayMode.ACCOUNT_SHEET;
            renderOverlay();
        });
        topHeaderBar.addView(avatarOuter, LayoutHelper.createLinear(38, 38));
    }

    private void buildBottomNav(Context context) {
        bottomNavBar = new LinearLayout(context);
        bottomNavBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomNavBar.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(10));

        int[] iconRes = {
                R.drawable.nc_ic_photos,
                R.drawable.nc_ic_audio,
                R.drawable.nc_ic_drive,
                R.drawable.nc_ic_pc
        };
        String[] labels = {"Photos", "Audio", "Drive", "My PC"};

        for (int i = 0; i < labels.length; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(context);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(4), AndroidUtilities.dp(4), AndroidUtilities.dp(4));
            item.setOnClickListener(v -> selectTab(tabIdx));

            ImageView icon = new ImageView(context);
            icon.setImageResource(iconRes[i]);
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(4), AndroidUtilities.dp(16), AndroidUtilities.dp(4));
            LinearLayout.LayoutParams iLp = LayoutHelper.createLinear(56, 30);
            iLp.bottomMargin = AndroidUtilities.dp(2);
            item.addView(icon, iLp);

            TextView label = new TextView(context);
            label.setText(labels[i]);
            label.setGravity(Gravity.CENTER);
            label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            item.addView(label);

            navItems[i] = item;
            navIcons[i] = icon;
            navLabels[i] = label;
            bottomNavBar.addView(item, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        }
    }

    private Palette pal() {
        return new Palette(darkTheme);
    }

    private static GradientDrawable makeGlassDrawable(int fill, int rim, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(AndroidUtilities.dp(radiusDp));
        gd.setColor(fill);
        gd.setStroke(AndroidUtilities.dp(1), rim);
        return gd;
    }

    private void applyShellTheme(Context context) {
        Palette p = pal();
        // Ocean Cyan atmospheric base gradient so Liquid Glass chrome feels layered & tactile
        GradientDrawable atmBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                darkTheme
                        ? new int[]{0xFF0A2433, 0xFF07131A, 0xFF050D12}
                        : new int[]{0xFFD4F3F8, 0xFFF0FBFD, 0xFFFFFFFF});
        if (rootStack != null) rootStack.setBackground(atmBg);
        if (shellColumn != null) shellColumn.setBackgroundColor(0x00000000);
        if (topHeaderBar != null) {
            topHeaderBar.setBackgroundColor(0x00000000);
            View pill = topHeaderBar.findViewWithTag("search_pill");
            if (pill != null) {
                pill.setBackground(makeGlassDrawable(p.searchBg, p.border, 24));
            }
        }
        if (searchIconView != null) {
            searchIconView.setColorFilter(p.textSub, PorterDuff.Mode.SRC_IN);
        }
        if (searchInput != null) {
            searchInput.setTextColor(p.text);
            searchInput.setHintTextColor(p.textMuted);
        }
        if (clearSearchBtn != null) {
            clearSearchBtn.setColorFilter(p.textSub, PorterDuff.Mode.SRC_IN);
        }
        if (quickActionBtn != null) {
            GradientDrawable qBg = new GradientDrawable();
            qBg.setShape(GradientDrawable.OVAL);
            qBg.setColor(p.surface);
            qBg.setStroke(AndroidUtilities.dp(1), p.border);
            quickActionBtn.setBackground(qBg);
            quickActionBtn.setColorFilter(p.accent, PorterDuff.Mode.SRC_IN);
        }
        refreshAvatarBadge();
        if (bottomNavBar != null) {
            bottomNavBar.setBackground(makeGlassDrawable(p.sidebarBg, p.border, 22));
            LinearLayout.LayoutParams bLp = (LinearLayout.LayoutParams) bottomNavBar.getLayoutParams();
            if (bLp != null) {
                bLp.leftMargin = AndroidUtilities.dp(10);
                bLp.rightMargin = AndroidUtilities.dp(10);
                bLp.bottomMargin = AndroidUtilities.dp(8);
                bottomNavBar.setLayoutParams(bLp);
            }
        }
        updateNavSelectionVisuals();
        renderDockedAudioBar(context);
    }

    private void refreshAvatarBadge() {
        if (avatarOuter == null || avatarInitial == null) return;
        Palette p = pal();
        String name = NanoCloudBridge.getCurrentUserDisplayName(currentAccount);
        String ch = (name != null && !name.isEmpty()) ? name.substring(0, 1).toUpperCase(Locale.US) : "N";
        avatarInitial.setText(ch);
        avatarInitial.setTextColor(p.accentOnPrimary);

        int pendingCount = countPendingLocalPhotos();
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(pendingCount > 0 ? p.accent : p.green);
        avatarOuter.setBackground(ring);

        GradientDrawable core = new GradientDrawable();
        core.setShape(GradientDrawable.OVAL);
        core.setColor(p.accent);
        core.setStroke(AndroidUtilities.dp(2), p.appBg);
        avatarInitial.setBackground(core);
    }

    private void updateNavSelectionVisuals() {
        Palette p = pal();
        for (int i = 0; i < navItems.length; i++) {
            boolean active = (i == activeTab);
            if (navIcons[i] != null) {
                GradientDrawable pill = new GradientDrawable();
                pill.setCornerRadius(AndroidUtilities.dp(16));
                pill.setColor(active ? p.accentSoft : 0x00000000);
                navIcons[i].setBackground(pill);
                navIcons[i].setColorFilter(active ? p.accentText : p.textSub, PorterDuff.Mode.SRC_IN);
            }
            if (navLabels[i] != null) {
                navLabels[i].setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                navLabels[i].setTextColor(active ? p.accentText : p.textSub);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Preferences & Permissions
    // -------------------------------------------------------------------------
    private void loadPreferences(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        darkTheme = prefs.getBoolean(PREF_DARK_THEME, false);
        driveGridMode = prefs.getBoolean(PREF_DRIVE_GRID, true);
        hideMessagingMedia = prefs.getBoolean(PREF_HIDE_MESSAGING, true);
        backupStatusFilter = prefs.getInt(PREF_BACKUP_FILTER, BACKUP_FILTER_ALL);
        pinnedAudioFolders.clear();
        Set<String> saved = prefs.getStringSet(PREF_PINNED_AUDIO_FOLDERS, null);
        if (saved != null) pinnedAudioFolders.addAll(saved);
    }

    private void toggleThemePref(Context context) {
        darkTheme = !darkTheme;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_DARK_THEME, darkTheme).apply();
        applyShellTheme(context);
        renderTabContent(activeTab);
        if (overlayMode != OverlayMode.NONE) renderOverlay();
    }

    private void saveHideMessagingPref(Context context, boolean hide) {
        hideMessagingMedia = hide;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_HIDE_MESSAGING, hide).apply();
        renderTabContent(activeTab);
        if (overlayMode == OverlayMode.ACCOUNT_SHEET) renderOverlay();
    }

    private void setBackupFilterPref(Context context, int filter) {
        backupStatusFilter = filter;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putInt(PREF_BACKUP_FILTER, filter).apply();
        renderTabContent(TAB_PHOTOS);
    }

    private void togglePinAudioFolder(Context context, String folderName) {
        if (folderName == null || folderName.isEmpty()) return;
        if (pinnedAudioFolders.contains(folderName)) {
            pinnedAudioFolders.remove(folderName);
            Toast.makeText(context, "Auto-Backup off: " + folderName, Toast.LENGTH_SHORT).show();
        } else {
            pinnedAudioFolders.add(folderName);
            Toast.makeText(context, "Auto-Backup enabled: " + folderName, Toast.LENGTH_SHORT).show();
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putStringSet(PREF_PINNED_AUDIO_FOLDERS, new HashSet<>(pinnedAudioFolders)).apply();
        renderTabContent(TAB_AUDIOS);
    }

    private boolean checkMediaPermissions(Context context) {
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

    private void requestIgnoreBatteryOptimization(Context context) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                i.setData(Uri.parse("package:" + context.getPackageName()));
                context.startActivity(i);
                return;
            }
        } catch (Exception ignored) {
        }
        try {
            context.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Exception ignored) {
            Toast.makeText(context, "Open system settings to allow unrestricted background sync.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRequestPermissionsResultFragment(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_PERM_MEDIA && getParentActivity() != null) {
            scanDeviceMediaAsync(getParentActivity());
            if (overlayMode == OverlayMode.ACCOUNT_SHEET) renderOverlay();
        }
    }

    // -------------------------------------------------------------------------
    // Device Media Scanning & Cloud 3-Map Sync
    // -------------------------------------------------------------------------
    private void scanDeviceMediaAsync(Context context) {
        Context appCtx = context.getApplicationContext();
        hasMediaPermission = checkMediaPermissions(appCtx);
        if (!hasMediaPermission) {
            localDeviceMedia = Collections.emptyList();
            refreshAvatarBadge();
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
                refreshAvatarBadge();
                renderTabContent(activeTab);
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
                collectionUri, projection, null, null,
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
            while (c.moveToNext() && count < 400) {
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
        syncInProgress = true;
        NanoCloudBridge.fetchAndSyncMaps(
                currentAccount,
                (pillar, jsonBytes) -> {
                    syncInProgress = false;
                    NanoCloudIndexStore store = storeFor(pillar);
                    if (store != null && store.mergeRemote(jsonBytes)) {
                        store.saveToDiskAtomic();
                        if (context != null) {
                            NanoCloudBackupService.markRemoteSyncComplete(context, currentAccount, photosStore, driveStore);
                        }
                        refreshAvatarBadge();
                        renderTabContent(activeTab);
                        if (showToast && context != null) {
                            Toast.makeText(context, "Cloud index synced", Toast.LENGTH_SHORT).show();
                        }
                    }
                },
                (pillar, nodes) -> {
                    syncInProgress = false;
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
                    refreshAvatarBadge();
                    renderTabContent(activeTab);
                });
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (account != currentAccount) return;
        if (id == NotificationCenter.fileLoaded || id == NotificationCenter.fileLoadFailed) {
            NanoCloudBridge.handleFileLoaderNotification(id, args);
            return;
        }
        if (id == NotificationCenter.messagePlayingDidStart
                || id == NotificationCenter.messagePlayingPlayStateChanged
                || id == NotificationCenter.messagePlayingProgressDidChanged) {
            if (activeCloudAudioMo != null && getParentActivity() != null) {
                MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
                if (playing != null && playing.getId() == activeCloudAudioMo.getId()) {
                    activeAudioLoading = false;
                    activeAudioPlaying = !MediaController.getInstance().isMessagePaused();
                    updateDockedAudioProgressUi();
                    if (id == NotificationCenter.messagePlayingPlayStateChanged && activeTab == TAB_AUDIOS) {
                        renderTabContent(TAB_AUDIOS);
                    }
                }
            }
            return;
        }
        if (id == NotificationCenter.messageReceivedByServer && args != null && args.length >= 4) {
            if (!(args[1] instanceof Integer) || !(args[2] instanceof TLRPC.Message) || !(args[3] instanceof Long)) {
                return;
            }
            int msgId = (Integer) args[1];
            TLRPC.Message msg = (TLRPC.Message) args[2];
            long dialogId = (Long) args[3];
            if (dialogId != NanoCloudBridge.getSavedMessagesUserId(currentAccount) || msg.message == null) return;
            if (NanoCloudBridge.isMapSnapshotCaption(msg.message)) return;
            NanoCloudMediaCache.cacheMessage(currentAccount, msg);

            NanoCloudProtocol.ParsedEntry parsed = NanoCloudProtocol.parseCaption(msg.message);
            if (parsed == null || photosStore == null) return;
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
                refreshAvatarBadge();
                renderTabContent(activeTab);
                if (overlayMode == OverlayMode.PHOTO_VIEWER || overlayMode == OverlayMode.DRIVE_FILE) {
                    renderOverlay();
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Top-level Tab Routing
    // -------------------------------------------------------------------------
    private void selectTab(int tabIndex) {
        activeTab = tabIndex;
        updateNavSelectionVisuals();
        if (searchInput != null) {
            if (tabIndex == TAB_PHOTOS) {
                searchInput.setHint("Search photos & folders");
                searchInput.setText(photosQuery);
            } else if (tabIndex == TAB_AUDIOS) {
                searchInput.setHint("Search audio tracks");
                searchInput.setText(audiosQuery);
            } else if (tabIndex == TAB_DRIVE) {
                searchInput.setHint("Search in My Drive");
                searchInput.setText(driveQuery);
            } else {
                searchInput.setHint("Search in My PC");
                searchInput.setText(pcQuery);
            }
            searchInput.setSelection(searchInput.getText().length());
        }
        renderTabContent(tabIndex);
    }

    private void handleQuickUploadPress(Context context, View anchor) {
        if (activeTab == TAB_PHOTOS) {
            launchPicker(REQ_UPLOAD_PHOTO, "image/* video/*");
        } else if (activeTab == TAB_AUDIOS) {
            launchPicker(REQ_UPLOAD_AUDIO, "audio/*");
        } else if (activeTab == TAB_DRIVE) {
            PopupMenu menu = new PopupMenu(context, anchor);
            menu.getMenu().add(0, 1, 0, "Upload file");
            menu.getMenu().add(0, 2, 1, "Add live-synced file");
            menu.getMenu().add(0, 3, 2, "New folder");
            menu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) launchPicker(REQ_UPLOAD_DRIVE_MANUAL, "*/*");
                else if (item.getItemId() == 2) launchPicker(REQ_UPLOAD_DRIVE_AUTOSYNC, "*/*");
                else if (item.getItemId() == 3) promptCreateFolder(context);
                return true;
            });
            menu.show();
        } else {
            pullRemoteMaps(context, true);
        }
    }

    private void renderTabContent(int tabIndex) {
        if (contentContainer == null || getParentActivity() == null) return;
        Context context = getParentActivity();
        contentContainer.removeAllViews();

        // Photos timeline uses RecyclerView directly (never nested inside a ScrollView) for smooth view recycling.
        if (tabIndex == TAB_PHOTOS && !(photosShowFolders && selectedPhotoAlbum == null)) {
            LinearLayout pageRoot = new LinearLayout(context);
            pageRoot.setOrientation(LinearLayout.VERTICAL);
            pageRoot.setPadding(0, AndroidUtilities.dp(4), 0, 0);
            renderPhotosTab(context, pageRoot);
            contentContainer.addView(pageRoot, LayoutHelper.createFrame(
                    LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            return;
        }

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);

        if (tabIndex == TAB_PHOTOS) {
            body.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(24));
            renderPhotosTab(context, body);
        } else if (tabIndex == TAB_AUDIOS) {
            body.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(6), AndroidUtilities.dp(14), AndroidUtilities.dp(24));
            renderAudiosTab(context, body);
        } else if (tabIndex == TAB_DRIVE) {
            body.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(6), AndroidUtilities.dp(14), AndroidUtilities.dp(24));
            renderDriveTab(context, body);
        } else {
            body.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(6), AndroidUtilities.dp(14), AndroidUtilities.dp(24));
            renderPcFilesTab(context, body);
        }

        scroll.addView(body, new FrameLayout.LayoutParams(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        contentContainer.addView(scroll, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    // -------------------------------------------------------------------------
    // Tab 0: Photos (Google Photos-style Segmented Pill + Single Filter Menu + 3-Col Edge Grid)
    // -------------------------------------------------------------------------
    private void renderPhotosTab(Context context, LinearLayout body) {
        Palette p = pal();
        if (!hasMediaPermission) {
            body.addView(makePermissionBanner(context,
                    "Allow photo & video access",
                    "View device gallery alongside cloud backups and upload local shots with one tap.",
                    "Allow Access", v -> requestMediaPermissions()));
        }

        // Clean Google Photos toolbar: [ Photos | Folders ] pill on left, single [ Filter v ] pill on right
        LinearLayout toolbar = new LinearLayout(context);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(4), AndroidUtilities.dp(14), AndroidUtilities.dp(10));

        LinearLayout segWrap = new LinearLayout(context);
        segWrap.setOrientation(LinearLayout.HORIZONTAL);
        segWrap.setPadding(AndroidUtilities.dp(3), AndroidUtilities.dp(3), AndroidUtilities.dp(3), AndroidUtilities.dp(3));
        GradientDrawable segBg = new GradientDrawable();
        segBg.setCornerRadius(AndroidUtilities.dp(20));
        segBg.setColor(p.surfaceSoft);
        segWrap.setBackground(segBg);

        segWrap.addView(makeSegBtn(context, "Photos", !photosShowFolders, v -> {
            photosShowFolders = false;
            selectedPhotoAlbum = null;
            renderTabContent(TAB_PHOTOS);
        }));
        segWrap.addView(makeSegBtn(context, "Folders", photosShowFolders, v -> {
            photosShowFolders = true;
            selectedPhotoAlbum = null;
            renderTabContent(TAB_PHOTOS);
        }));
        toolbar.addView(segWrap);
        toolbar.addView(new View(context), LayoutHelper.createLinear(0, 1, 1.0f));

        // Single clean Filter dropdown pill (NO cluttered chip wall, zero emojis)
        TextView filterPill = new TextView(context);
        filterPill.setText(backupFilterLabel());
        filterPill.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        filterPill.setTypeface(Typeface.DEFAULT_BOLD);
        boolean filterActive = backupStatusFilter != BACKUP_FILTER_ALL || !hideMessagingMedia;
        filterPill.setTextColor(filterActive ? p.accentText : p.textSub);
        filterPill.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(7), AndroidUtilities.dp(12), AndroidUtilities.dp(7));
        filterPill.setBackground(makeGlassDrawable(filterActive ? p.accentSoft : p.surface, p.border, 20));
        filterPill.setOnClickListener(v -> showPhotoFilterPopup(context, filterPill));
        toolbar.addView(filterPill);

        body.addView(toolbar);

        if (photosShowFolders && selectedPhotoAlbum != null) {
            LinearLayout crumbRow = new LinearLayout(context);
            crumbRow.setOrientation(LinearLayout.HORIZONTAL);
            crumbRow.setGravity(Gravity.CENTER_VERTICAL);
            crumbRow.setPadding(AndroidUtilities.dp(14), 0, AndroidUtilities.dp(14), AndroidUtilities.dp(10));
            crumbRow.addView(makeBreadcrumbChip(context, "Folders", v -> {
                selectedPhotoAlbum = null;
                renderTabContent(TAB_PHOTOS);
            }));
            TextView sep = new TextView(context);
            sep.setText("  /  " + albumDisplayTitle(selectedPhotoAlbum));
            sep.setTypeface(Typeface.DEFAULT_BOLD);
            sep.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            sep.setTextColor(p.text);
            crumbRow.addView(sep);
            body.addView(crumbRow);
        }

        List<GalleryEntry> allPhotos = buildUnifiedMediaEntries(false, photosQuery);
        if (photosShowFolders && selectedPhotoAlbum == null) {
            LinearLayout folderPad = new LinearLayout(context);
            folderPad.setOrientation(LinearLayout.VERTICAL);
            folderPad.setPadding(AndroidUtilities.dp(14), 0, AndroidUtilities.dp(14), 0);
            renderPhotoAlbumsGrid(context, folderPad, allPhotos);
            body.addView(folderPad);
            return;
        }

        List<GalleryEntry> filtered = filterPhotos(allPhotos);
        if (filtered.isEmpty()) {
            LinearLayout emptyWrap = new LinearLayout(context);
            emptyWrap.setOrientation(LinearLayout.VERTICAL);
            emptyWrap.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(12), AndroidUtilities.dp(16), 0);
            emptyWrap.addView(makeEmptyNote(context,
                    "No photos match this filter. Tap + above to upload or adjust the filter."));
            body.addView(emptyWrap);
            return;
        }
        renderGroupedPhotoRecycler(context, body, filtered);
    }

    private static final class TimelineRow {
        final boolean isHeader;
        final String headerText;
        final GalleryEntry entry;
        final int viewerIndex;

        TimelineRow(String headerText) {
            this.isHeader = true;
            this.headerText = headerText;
            this.entry = null;
            this.viewerIndex = -1;
        }

        TimelineRow(GalleryEntry entry, int viewerIndex) {
            this.isHeader = false;
            this.headerText = null;
            this.entry = entry;
            this.viewerIndex = viewerIndex;
        }
    }

    private void renderGroupedPhotoRecycler(
            Context context,
            LinearLayout container,
            final List<GalleryEntry> entries
    ) {
        Palette p = pal();
        Map<String, List<GalleryEntry>> grouped = new LinkedHashMap<>();
        SimpleDateFormat fmt = new SimpleDateFormat("MMM d, yyyy", Locale.US);
        Calendar todayCal = Calendar.getInstance();
        String todayKey = fmt.format(todayCal.getTime());
        todayCal.add(Calendar.DAY_OF_YEAR, -1);
        String yesterdayKey = fmt.format(todayCal.getTime());

        for (GalleryEntry e : entries) {
            String key = e.mtime > 0 ? fmt.format(new Date(e.mtime)) : "Earlier";
            String label = key.equals(todayKey) ? "Today" : key.equals(yesterdayKey) ? "Yesterday" : key;
            grouped.computeIfAbsent(label, k -> new ArrayList<>()).add(e);
        }

        final List<GalleryEntry> flatOrdered = new ArrayList<>(entries.size());
        final List<TimelineRow> rows = new ArrayList<>();
        final List<Long> cloudIdsToPrefetch = new ArrayList<>();
        int flatPos = 0;
        for (Map.Entry<String, List<GalleryEntry>> group : grouped.entrySet()) {
            rows.add(new TimelineRow(group.getKey()));
            for (GalleryEntry e : group.getValue()) {
                flatOrdered.add(e);
                rows.add(new TimelineRow(e, flatPos++));
                if (e.localUri == null && e.cloudNode != null && !e.cloudNode.parts.isEmpty()
                        && e.cloudNode.parts.get(0).msgId > 0) {
                    cloudIdsToPrefetch.add(e.cloudNode.parts.get(0).msgId);
                }
            }
        }

        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        final int gapPx = AndroidUtilities.dp(2);
        final int tilePx = Math.max(80, (screenWidth - gapPx * 2) / 3);

        // Wrap RecyclerListView in a FrameLayout so Telegram's FastScroll date scrubber attaches over the right edge.
        FrameLayout listHost = new FrameLayout(context);
        final RecyclerListView recycler = new RecyclerListView(context);
        recycler.setClipToPadding(false);
        recycler.setPadding(0, 0, 0, AndroidUtilities.dp(28));
        GridLayoutManager glm = new GridLayoutManager(context, 3);
        glm.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override
            public int getSpanSize(int position) {
                return (position >= 0 && position < rows.size() && rows.get(position).isHeader) ? 3 : 1;
            }
        });
        recycler.setLayoutManager(glm);

        final PhotoTimelineAdapter adapter = new PhotoTimelineAdapter(context, rows, flatOrdered, tilePx, gapPx, p);
        recycler.setAdapter(adapter);
        listHost.addView(recycler, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        recycler.setFastScrollEnabled(RecyclerListView.FastScroll.DATE_TYPE);
        recycler.setFastScrollVisible(rows.size() > 18);
        container.addView(listHost, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1.0f));

        if (!cloudIdsToPrefetch.isEmpty()) {
            NanoCloudMediaCache.prefetchMessages(currentAccount, cloudIdsToPrefetch, adapter::notifyDataSetChanged);
        }
    }

    private final class PhotoTimelineAdapter extends RecyclerListView.FastScrollAdapter {
        private static final int TYPE_HEADER = 0;
        private static final int TYPE_TILE = 1;

        private final Context context;
        private final List<TimelineRow> rows;
        private final List<GalleryEntry> flatOrdered;
        private final int tilePx;
        private final int gapPx;
        private final Palette palette;
        private final SimpleDateFormat scrubFmt = new SimpleDateFormat("MMM yyyy", Locale.US);

        PhotoTimelineAdapter(
                Context context,
                List<TimelineRow> rows,
                List<GalleryEntry> flatOrdered,
                int tilePx,
                int gapPx,
                Palette palette
        ) {
            this.context = context;
            this.rows = rows;
            this.flatOrdered = flatOrdered;
            this.tilePx = tilePx;
            this.gapPx = gapPx;
            this.palette = palette;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder instanceof TileHolder;
        }

        @Override
        public String getLetter(int position) {
            if (position < 0 || position >= rows.size()) {
                return null;
            }
            TimelineRow row = rows.get(position);
            if (row.isHeader) {
                return row.headerText;
            }
            if (row.entry != null && row.entry.mtime > 0) {
                return scrubFmt.format(new Date(row.entry.mtime));
            }
            return "Cloud";
        }

        @Override
        public void getPositionForScrollProgress(RecyclerListView listView, float progress, int[] position) {
            int maxIdx = Math.max(0, rows.size() - 1);
            position[0] = Math.max(0, Math.min(maxIdx, Math.round(maxIdx * progress)));
            position[1] = 0;
        }

        @Override
        public float getScrollProgress(RecyclerListView listView) {
            if (rows.isEmpty()) return 0f;
            View first = listView.getChildAt(0);
            if (first == null) return 0f;
            int pos = listView.getChildAdapterPosition(first);
            if (pos < 0) return 0f;
            return Math.max(0f, Math.min(1f, (float) pos / Math.max(1, rows.size() - 1)));
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).isHeader ? TYPE_HEADER : TYPE_TILE;
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == TYPE_HEADER) {
                TextView header = new TextView(context);
                header.setTypeface(Typeface.DEFAULT_BOLD);
                header.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
                header.setTextColor(palette.text);
                header.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(12), AndroidUtilities.dp(14), AndroidUtilities.dp(6));
                header.setLayoutParams(new RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                return new HeaderHolder(header);
            }

            FrameLayout wrapper = new FrameLayout(context);
            wrapper.setBackgroundColor(palette.surfaceSoft);
            RecyclerView.LayoutParams rlp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, tilePx);
            rlp.setMargins(gapPx / 2, gapPx / 2, gapPx / 2, gapPx / 2);
            wrapper.setLayoutParams(rlp);

            LinearLayout placeholder = new LinearLayout(context);
            placeholder.setOrientation(LinearLayout.VERTICAL);
            placeholder.setGravity(Gravity.CENTER);
            ImageView phIcon = new ImageView(context);
            phIcon.setImageResource(R.drawable.nc_ic_photos);
            phIcon.setColorFilter(palette.textMuted, PorterDuff.Mode.SRC_IN);
            placeholder.addView(phIcon, LayoutHelper.createLinear(24, 24));
            TextView phText = new TextView(context);
            phText.setGravity(Gravity.CENTER);
            phText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
            phText.setTextColor(palette.textMuted);
            phText.setMaxLines(1);
            phText.setEllipsize(TextUtils.TruncateAt.END);
            phText.setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(4), AndroidUtilities.dp(4), 0);
            placeholder.addView(phText);
            wrapper.addView(placeholder, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

            BackupImageView cloudThumb = new BackupImageView(context);
            cloudThumb.setRoundRadius(0);
            cloudThumb.setVisibility(View.GONE);
            wrapper.addView(cloudThumb, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

            ImageView localThumb = new ImageView(context);
            localThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            localThumb.setVisibility(View.GONE);
            wrapper.addView(localThumb, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

            LinearLayout vidBadge = new LinearLayout(context);
            vidBadge.setOrientation(LinearLayout.HORIZONTAL);
            vidBadge.setGravity(Gravity.CENTER_VERTICAL);
            vidBadge.setPadding(AndroidUtilities.dp(5), AndroidUtilities.dp(2), AndroidUtilities.dp(6), AndroidUtilities.dp(2));
            vidBadge.setBackground(makeGlassDrawable(0xB007131A, 0x3367E8F9, 8));
            ImageView vIc = new ImageView(context);
            vIc.setImageResource(R.drawable.nc_ic_play);
            vIc.setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
            vidBadge.addView(vIc, LayoutHelper.createLinear(11, 11));
            TextView vLbl = new TextView(context);
            vLbl.setText("VIDEO");
            vLbl.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 8);
            vLbl.setTypeface(Typeface.DEFAULT_BOLD);
            vLbl.setTextColor(0xFFFFFFFF);
            vLbl.setPadding(AndroidUtilities.dp(2), 0, 0, 0);
            vidBadge.addView(vLbl);
            vidBadge.setVisibility(View.GONE);
            wrapper.addView(vidBadge, LayoutHelper.createFrame(
                    LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.LEFT, 5, 0, 0, 5));

            ImageView backupBadge = new ImageView(context);
            backupBadge.setPadding(AndroidUtilities.dp(3), AndroidUtilities.dp(3), AndroidUtilities.dp(3), AndroidUtilities.dp(3));
            backupBadge.setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
            backupBadge.setVisibility(View.GONE);
            wrapper.addView(backupBadge, LayoutHelper.createFrame(20, 20, Gravity.BOTTOM | Gravity.RIGHT, 0, 0, 5, 5));

            return new TileHolder(wrapper, placeholder, phIcon, phText, cloudThumb, localThumb, vidBadge, backupBadge);
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            TimelineRow row = rows.get(position);
            if (holder instanceof HeaderHolder) {
                ((HeaderHolder) holder).title.setText(row.headerText);
                return;
            }
            TileHolder th = (TileHolder) holder;
            GalleryEntry entry = row.entry;
            th.phIcon.setImageResource(entry.isVideo ? R.drawable.nc_ic_video : R.drawable.nc_ic_drive);
            th.phText.setText(entry.folderName);
            th.placeholder.setVisibility(View.VISIBLE);
            th.cloudThumb.setVisibility(View.GONE);
            th.localThumb.setVisibility(View.GONE);

            if (entry.localUri != null) {
                th.localThumb.setVisibility(View.VISIBLE);
                loadThumbnailInto(context, entry, th.localThumb, th.placeholder);
            } else if (entry.cloudNode != null && !entry.cloudNode.parts.isEmpty()) {
                final long msgId = entry.cloudNode.parts.get(0).msgId;
                th.cloudThumb.setTag(msgId);
                MessageObject mo = NanoCloudMediaCache.getMessageObject(currentAccount, msgId);
                if (mo != null && NanoCloudMediaCache.bindCloudThumbnail(th.cloudThumb, mo, false)) {
                    th.cloudThumb.setVisibility(View.VISIBLE);
                    th.placeholder.setVisibility(View.GONE);
                } else if (msgId > 0) {
                    // On-demand RPC resolve for cloud tiles scrolled past the initial 80-item prefetch window.
                    NanoCloudMediaCache.resolveSingleMessage(currentAccount, msgId, resolved -> {
                        if (resolved != null && Long.valueOf(msgId).equals(th.cloudThumb.getTag())) {
                            if (NanoCloudMediaCache.bindCloudThumbnail(th.cloudThumb, resolved, false)) {
                                th.cloudThumb.setVisibility(View.VISIBLE);
                                th.placeholder.setVisibility(View.GONE);
                            }
                        }
                    });
                }
            }

            th.vidBadge.setVisibility(entry.isVideo ? View.VISIBLE : View.GONE);
            if (entry.state != BackupState.BACKED_UP) {
                th.backupBadge.setVisibility(View.VISIBLE);
                th.backupBadge.setImageResource(entry.state == BackupState.BACKING_UP
                        ? R.drawable.nc_ic_cloud_upload
                        : R.drawable.nc_ic_cloud_off);
                GradientDrawable bbg = new GradientDrawable();
                bbg.setShape(GradientDrawable.OVAL);
                bbg.setColor(entry.state == BackupState.BACKING_UP ? palette.accent : 0xCCD97706);
                th.backupBadge.setBackground(bbg);
            } else {
                th.backupBadge.setVisibility(View.GONE);
            }

            final int viewerIdx = row.viewerIndex;
            th.itemView.setOnClickListener(v -> openPhotoViewer(flatOrdered, viewerIdx));
        }

        final class HeaderHolder extends RecyclerView.ViewHolder {
            final TextView title;
            HeaderHolder(TextView title) { super(title); this.title = title; }
        }

        final class TileHolder extends RecyclerView.ViewHolder {
            final View placeholder;
            final ImageView phIcon;
            final TextView phText;
            final BackupImageView cloudThumb;
            final ImageView localThumb;
            final View vidBadge;
            final ImageView backupBadge;

            TileHolder(
                    View root,
                    View placeholder,
                    ImageView phIcon,
                    TextView phText,
                    BackupImageView cloudThumb,
                    ImageView localThumb,
                    View vidBadge,
                    ImageView backupBadge
            ) {
                super(root);
                this.placeholder = placeholder;
                this.phIcon = phIcon;
                this.phText = phText;
                this.cloudThumb = cloudThumb;
                this.localThumb = localThumb;
                this.vidBadge = vidBadge;
                this.backupBadge = backupBadge;
            }
        }
    }

    private void showPhotoFilterPopup(Context context, View anchor) {
        PopupMenu popup = new PopupMenu(context, anchor);
        popup.getMenu().add(0, 1, 0, (backupStatusFilter == BACKUP_FILTER_ALL ? "[x] " : "[ ] ") + "All Photos & Videos");
        popup.getMenu().add(0, 2, 1, (backupStatusFilter == BACKUP_FILTER_BACKED_UP ? "[x] " : "[ ] ") + "Backed Up on Cloud");
        popup.getMenu().add(0, 3, 2, (backupStatusFilter == BACKUP_FILTER_NOT_BACKED_UP ? "[x] " : "[ ] ") + "On Device Only");
        popup.getMenu().add(0, 4, 3, (hideMessagingMedia ? "[x] " : "[ ] ") + "Hide WhatsApp & Chat Media");
        popup.getMenu().add(0, 5, 4, "Back Up All Pending Photos Now");
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 1) setBackupFilterPref(context, BACKUP_FILTER_ALL);
            else if (id == 2) setBackupFilterPref(context, BACKUP_FILTER_BACKED_UP);
            else if (id == 3) setBackupFilterPref(context, BACKUP_FILTER_NOT_BACKED_UP);
            else if (id == 4) saveHideMessagingPref(context, !hideMessagingMedia);
            else if (id == 5) backupAllPendingPhotos(context);
            return true;
        });
        popup.show();
    }

    private List<GalleryEntry> filterPhotos(List<GalleryEntry> allPhotos) {
        List<GalleryEntry> out = new ArrayList<>();
        for (GalleryEntry e : allPhotos) {
            if (photosShowFolders && selectedPhotoAlbum != null && !matchesAlbum(e, selectedPhotoAlbum)) {
                continue;
            }
            if (!photosShowFolders && hideMessagingMedia && isMessagingEntry(e)) {
                continue;
            }
            if (!matchesBackupFilter(e)) continue;
            out.add(e);
        }
        return out;
    }

    private void renderPhotoAlbumsGrid(
            Context context,
            LinearLayout container,
            List<GalleryEntry> allPhotos
    ) {
        Palette p = pal();
        Map<String, List<GalleryEntry>> byFolder = new LinkedHashMap<>();
        int totalVisible = 0;
        int cameraCount = 0;
        int videoCount = 0;
        for (GalleryEntry e : allPhotos) {
            if (!matchesBackupFilter(e)) continue;
            totalVisible++;
            if (e.isVideo) videoCount++;
            if ("Camera".equalsIgnoreCase(e.folderName) || "DCIM".equalsIgnoreCase(e.folderName)) {
                cameraCount++;
            }
            byFolder.computeIfAbsent(e.folderName, k -> new ArrayList<>()).add(e);
        }

        List<String[]> standardCards = new ArrayList<>();
        standardCards.add(new String[]{"__ALL__", "All Photos & Videos", totalVisible + " items"});
        standardCards.add(new String[]{"__CAMERA__", "Camera", cameraCount + " items"});
        standardCards.add(new String[]{"__VIDEOS__", "Videos", videoCount + " items"});

        List<String[]> otherCards = new ArrayList<>();
        List<String[]> messagingCards = new ArrayList<>();
        for (Map.Entry<String, List<GalleryEntry>> entry : byFolder.entrySet()) {
            String folder = entry.getKey();
            if ("Camera".equalsIgnoreCase(folder) || "DCIM".equalsIgnoreCase(folder)) continue;
            String[] row = new String[]{folder, folder, entry.getValue().size() + " items"};
            if (isMessagingFolderName(folder)) messagingCards.add(row);
            else otherCards.add(row);
        }

        TextView stdTitle = new TextView(context);
        stdTitle.setText("Library");
        stdTitle.setTypeface(Typeface.DEFAULT_BOLD);
        stdTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        stdTitle.setTextColor(p.textSub);
        stdTitle.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(8));
        container.addView(stdTitle);

        standardCards.addAll(otherCards);
        renderTwoColumnFolderGrid(context, container, standardCards, data -> {
            selectedPhotoAlbum = data[0];
            renderTabContent(TAB_PHOTOS);
        });

        if (!messagingCards.isEmpty()) {
            TextView msgTitle = new TextView(context);
            msgTitle.setText("Other Apps (WhatsApp, Messenger)");
            msgTitle.setTypeface(Typeface.DEFAULT_BOLD);
            msgTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            msgTitle.setTextColor(p.textSub);
            msgTitle.setPadding(0, AndroidUtilities.dp(12), 0, AndroidUtilities.dp(8));
            container.addView(msgTitle);
            renderTwoColumnFolderGrid(context, container, messagingCards, data -> {
                selectedPhotoAlbum = data[0];
                renderTabContent(TAB_PHOTOS);
            });
        }
    }

    private void renderGroupedPhotoGrid(
            Context context,
            LinearLayout container,
            final List<GalleryEntry> entries
    ) {
        Palette p = pal();
        Map<String, List<GalleryEntry>> grouped = new LinkedHashMap<>();
        SimpleDateFormat fmt = new SimpleDateFormat("MMM d, yyyy", Locale.US);
        Calendar todayCal = Calendar.getInstance();
        String todayKey = fmt.format(todayCal.getTime());
        todayCal.add(Calendar.DAY_OF_YEAR, -1);
        String yesterdayKey = fmt.format(todayCal.getTime());

        for (GalleryEntry e : entries) {
            String key = e.mtime > 0 ? fmt.format(new Date(e.mtime)) : "Earlier";
            String label = key.equals(todayKey) ? "Today" : key.equals(yesterdayKey) ? "Yesterday" : key;
            grouped.computeIfAbsent(label, k -> new ArrayList<>()).add(e);
        }

        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int gapPx = AndroidUtilities.dp(2);
        int tilePx = Math.max(80, (screenWidth - gapPx * 2) / 3);
        int tileDp = Math.max(80, Math.round(tilePx / AndroidUtilities.density));

        int flatPos = 0;
        final List<GalleryEntry> flatOrdered = new ArrayList<>(entries.size());
        for (Map.Entry<String, List<GalleryEntry>> group : grouped.entrySet()) {
            flatOrdered.addAll(group.getValue());
        }
        for (Map.Entry<String, List<GalleryEntry>> group : grouped.entrySet()) {
            TextView dateTitle = new TextView(context);
            dateTitle.setText(group.getKey());
            dateTitle.setTypeface(Typeface.DEFAULT_BOLD);
            dateTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            dateTitle.setTextColor(p.text);
            dateTitle.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(10), AndroidUtilities.dp(14), AndroidUtilities.dp(8));
            container.addView(dateTitle);

            List<GalleryEntry> groupItems = group.getValue();
            for (int i = 0; i < groupItems.size(); i += 3) {
                LinearLayout row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams rlp = LayoutHelper.createLinear(
                        LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
                rlp.bottomMargin = gapPx;
                row.setLayoutParams(rlp);

                for (int col = 0; col < 3; col++) {
                    int idx = i + col;
                    if (idx < groupItems.size()) {
                        GalleryEntry entry = groupItems.get(idx);
                        final int viewerPos = flatPos++;
                        View tile = makePhotoGridTile(context, entry, () -> openPhotoViewer(flatOrdered, viewerPos));
                        LinearLayout.LayoutParams tlp = LayoutHelper.createLinear(0, tileDp, 1.0f);
                        if (col < 2) tlp.rightMargin = gapPx;
                        tile.setLayoutParams(tlp);
                        row.addView(tile);
                    } else {
                        View spacer = new View(context);
                        LinearLayout.LayoutParams slp = LayoutHelper.createLinear(0, tileDp, 1.0f);
                        if (col < 2) slp.rightMargin = gapPx;
                        spacer.setLayoutParams(slp);
                        row.addView(spacer);
                    }
                }
                container.addView(row);
            }
        }
    }

    private View makePhotoGridTile(Context context, GalleryEntry entry, Runnable onOpenViewer) {
        Palette p = pal();
        FrameLayout wrapper = new FrameLayout(context);
        wrapper.setBackgroundColor(p.surfaceSoft);

        // Fallback crisp placeholder (vector icon, zero emoji)
        LinearLayout placeholder = new LinearLayout(context);
        placeholder.setOrientation(LinearLayout.VERTICAL);
        placeholder.setGravity(Gravity.CENTER);
        ImageView phIcon = new ImageView(context);
        phIcon.setImageResource(entry.isVideo ? R.drawable.nc_ic_video : R.drawable.nc_ic_drive);
        phIcon.setColorFilter(p.textMuted, PorterDuff.Mode.SRC_IN);
        placeholder.addView(phIcon, LayoutHelper.createLinear(24, 24));
        TextView phText = new TextView(context);
        phText.setGravity(Gravity.CENTER);
        phText.setText(entry.folderName);
        phText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        phText.setTextColor(p.textMuted);
        phText.setMaxLines(1);
        placeholder.addView(phText);
        wrapper.addView(placeholder, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        ImageView thumb = new ImageView(context);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        wrapper.addView(thumb, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        loadThumbnailInto(context, entry, thumb, placeholder);

        if (entry.isVideo) {
            TextView vid = new TextView(context);
            vid.setText("VIDEO");
            vid.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 9);
            vid.setTypeface(Typeface.DEFAULT_BOLD);
            vid.setTextColor(0xFFFFFFFF);
            vid.setPadding(AndroidUtilities.dp(6), AndroidUtilities.dp(2), AndroidUtilities.dp(6), AndroidUtilities.dp(2));
            vid.setBackground(makeGlassDrawable(0xB007131A, 0x3367E8F9, 6));
            wrapper.addView(vid, LayoutHelper.createFrame(
                    LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.LEFT, 5, 0, 0, 5));
        }

        // Subtle corner indicator ONLY for Not-Backed-Up or Backing-Up items
        if (entry.state != BackupState.BACKED_UP) {
            ImageView badge = new ImageView(context);
            badge.setImageResource(entry.state == BackupState.BACKING_UP
                    ? R.drawable.nc_ic_cloud_upload
                    : R.drawable.nc_ic_cloud_off);
            badge.setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
            badge.setPadding(AndroidUtilities.dp(3), AndroidUtilities.dp(3), AndroidUtilities.dp(3), AndroidUtilities.dp(3));
            GradientDrawable bbg = new GradientDrawable();
            bbg.setShape(GradientDrawable.OVAL);
            bbg.setColor(entry.state == BackupState.BACKING_UP ? p.accent : 0xCCD97706);
            badge.setBackground(bbg);
            wrapper.addView(badge, LayoutHelper.createFrame(20, 20, Gravity.BOTTOM | Gravity.RIGHT, 0, 0, 5, 5));
        }

        wrapper.setOnClickListener(v -> onOpenViewer.run());
        return wrapper;
    }

    private void loadThumbnailInto(Context context, GalleryEntry entry, ImageView imageView, View placeholder) {
        String key = entry.cacheKey();
        Bitmap cached = thumbCache.get(key);
        if (cached != null && !cached.isRecycled()) {
            imageView.setImageBitmap(cached);
            if (placeholder != null) placeholder.setVisibility(View.GONE);
            return;
        }
        imageView.setImageBitmap(null);
        imageView.setTag(key);

        if (entry.localUri == null && entry.cloudNode != null) {
            File stage = getCloudPreviewCacheFile(context, entry);
            if (stage == null || !stage.exists()) return;
        }

        final Context appCtx = context.getApplicationContext();
        Utilities.globalQueue.postRunnable(() -> {
            Bitmap bmp = decodeThumbnailBitmap(appCtx, entry);
            if (bmp != null) {
                thumbCache.put(key, bmp);
                AndroidUtilities.runOnUIThread(() -> {
                    Object tag = imageView.getTag();
                    if (key.equals(tag)) {
                        imageView.setImageBitmap(bmp);
                        if (placeholder != null) placeholder.setVisibility(View.GONE);
                    }
                });
            }
        });
    }

    private Bitmap decodeThumbnailBitmap(Context appCtx, GalleryEntry entry) {
        try {
            if (entry.localUri != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        Bitmap b = appCtx.getContentResolver().loadThumbnail(entry.localUri, new Size(320, 320), null);
                        if (b != null) return b;
                    } catch (Exception ignored) {
                    }
                }
                if (entry.isVideo) {
                    MediaMetadataRetriever mmr = new MediaMetadataRetriever();
                    try {
                        mmr.setDataSource(appCtx, entry.localUri);
                        Bitmap frame = mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (frame != null) return frame;
                    } catch (Exception ignored) {
                    } finally {
                        try {
                            mmr.release();
                        } catch (Exception ignored) {
                        }
                    }
                } else {
                    return decodeSampledUri(appCtx, entry.localUri, 320, 320);
                }
            }
            if (entry.cloudNode != null) {
                File stage = getCloudPreviewCacheFile(appCtx, entry);
                if (stage != null && stage.exists() && !entry.isVideo) {
                    return decodeSampledFile(stage, 320, 320);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static Bitmap decodeSampledUri(Context ctx, Uri uri, int reqW, int reqH) {
        try (InputStream boundsIn = ctx.getContentResolver().openInputStream(uri)) {
            if (boundsIn == null) return null;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(boundsIn, null, opts);
            opts.inSampleSize = computeInSampleSize(opts.outWidth, opts.outHeight, reqW, reqH);
            opts.inJustDecodeBounds = false;
            try (InputStream dataIn = ctx.getContentResolver().openInputStream(uri)) {
                return dataIn != null ? BitmapFactory.decodeStream(dataIn, null, opts) : null;
            }
        } catch (Exception ignored) {
            return null;
        }
    }

    private static Bitmap decodeSampledFile(File file, int reqW, int reqH) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            opts.inSampleSize = computeInSampleSize(opts.outWidth, opts.outHeight, reqW, reqH);
            opts.inJustDecodeBounds = false;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static int computeInSampleSize(int w, int h, int reqW, int reqH) {
        int inSampleSize = 1;
        if (h > reqH || w > reqW) {
            int halfH = h / 2;
            int halfW = w / 2;
            while ((halfH / inSampleSize) >= reqH && (halfW / inSampleSize) >= reqW) {
                inSampleSize *= 2;
            }
        }
        return Math.max(1, inSampleSize);
    }

    private File getCloudPreviewCacheFile(Context context, GalleryEntry entry) {
        if (entry == null || entry.cloudNode == null) return null;
        String safe = entry.displayName.replaceAll("[^a-zA-Z0-9._-]", "_");
        return new File(context.getFilesDir(), "cache/nanocloud_preview/" + entry.cloudNode.serial + "_" + safe);
    }

    // -------------------------------------------------------------------------
    // Full-Screen Black Gallery Viewer (Direct Open on Tap — NO Popup / NO Auto-Download)
    // -------------------------------------------------------------------------
    private void openPhotoViewer(List<GalleryEntry> entries, int pos) {
        viewerList = entries;
        viewerIndex = Math.max(0, Math.min(pos, entries.size() - 1));
        viewerInfoOpen = false;
        overlayMode = OverlayMode.PHOTO_VIEWER;
        renderOverlay();
    }

    private void renderFullScreenPhotoViewer(Context context) {
        if (viewerList.isEmpty()) {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
            return;
        }
        final GalleryEntry entry = viewerList.get(viewerIndex);

        FrameLayout blackRoot = new FrameLayout(context);
        blackRoot.setBackgroundColor(0xFF000000);
        blackRoot.setClickable(true);

        if (entry.isVideo) {
            final NanoCloudVideoPlayerView playerView = new NanoCloudVideoPlayerView(context);
            playerView.setTitle(entry.displayName);
            activeVideoPlayerView = playerView;
            blackRoot.addView(playerView, LayoutHelper.createFrame(
                    LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER, 0, 72, 0, 62));

            if (entry.localUri != null) {
                playerView.playLocalUri(entry.localUri);
            } else if (entry.cloudNode != null && entry.cloudNode.parts.size() == 1
                    && entry.cloudNode.parts.get(0).msgId > 0) {
                playerView.showStatusMessage("Starting cloud stream...");
                long msgId = entry.cloudNode.parts.get(0).msgId;
                NanoCloudMediaCache.resolveSingleMessage(currentAccount, msgId, mo -> {
                    if (activeVideoPlayerView != playerView) return;
                    if (mo != null && mo.getDocument() != null) {
                        playerView.playCloudMessage(currentAccount, mo);
                    } else {
                        playerView.showStatusMessage("Could not resolve cloud stream. Tap 'Open with' or 'Save'.");
                    }
                });
            } else if (entry.cloudNode != null && entry.cloudNode.parts.size() > 1) {
                playerView.showStatusMessage("Multi-part (>1.9 GB) video. Tap 'Download & Play' or 'Save'.");
                TextView dlPlayBtn = makeViewerBottomAction(context, "Download & Play", v -> {
                    playerView.showStatusMessage("Downloading & assembling chunks...");
                    File stage = new File(context.getFilesDir(), "cache/nanocloud_stream/" + entry.displayName);
                    NanoCloudBridge.downloadNodeParts(context, currentAccount, entry.cloudNode, stage, (ok, file) -> {
                        if (activeVideoPlayerView != playerView) return;
                        if (ok && file != null && file.exists()) {
                            playerView.playLocalUri(Uri.fromFile(file));
                        } else {
                            playerView.showStatusMessage("Failed to assemble multi-part video.");
                        }
                    });
                });
                GradientDrawable dBg = new GradientDrawable();
                dBg.setCornerRadius(AndroidUtilities.dp(18));
                dBg.setColor(0xFF1A73E8);
                dlPlayBtn.setBackground(dBg);
                dlPlayBtn.setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(10), AndroidUtilities.dp(18), AndroidUtilities.dp(10));
                blackRoot.addView(dlPlayBtn, LayoutHelper.createFrame(
                        LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 0, 64, 0, 0));
            } else {
                playerView.showStatusMessage("Video upload is still pending confirmation.");
            }
        } else {
            // Native pinch-to-zoom, pan & swipe-to-step image viewer backed by 3-tier BackupImageView
            final NanoCloudZoomImageView zoomView = new NanoCloudZoomImageView(context);
            zoomView.setSwipeListener(new NanoCloudZoomImageView.SwipeListener() {
                @Override
                public void onSwipeLeft() {
                    if (viewerIndex < viewerList.size() - 1) {
                        viewerIndex++;
                        renderOverlay();
                    }
                }

                @Override
                public void onSwipeRight() {
                    if (viewerIndex > 0) {
                        viewerIndex--;
                        renderOverlay();
                    }
                }
            });
            blackRoot.addView(zoomView, LayoutHelper.createFrame(
                    LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER, 0, 72, 0, 68));

            final TextView loadingHint = new TextView(context);
            loadingHint.setText(entry.localUri != null ? "Loading full resolution..." : "Loading cloud image...");
            loadingHint.setTextColor(0xFF9AA0A6);
            loadingHint.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            loadingHint.setGravity(Gravity.CENTER);
            blackRoot.addView(loadingHint, LayoutHelper.createFrame(
                    LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

            if (entry.localUri != null) {
                Context appCtx = context.getApplicationContext();
                final String targetKey = entry.cacheKey();
                zoomView.setTag(targetKey);
                Utilities.globalQueue.postRunnable(() -> {
                    Bitmap bmp = decodeSampledUri(appCtx, entry.localUri, 1600, 1600);
                    if (bmp != null) {
                        AndroidUtilities.runOnUIThread(() -> {
                            if (targetKey.equals(zoomView.getTag())) {
                                zoomView.setLocalBitmap(bmp);
                                loadingHint.setVisibility(View.GONE);
                            }
                        });
                    }
                });
            } else if (entry.cloudNode != null && !entry.cloudNode.parts.isEmpty()
                    && entry.cloudNode.parts.get(0).msgId > 0) {
                long msgId = entry.cloudNode.parts.get(0).msgId;
                NanoCloudMediaCache.resolveSingleMessage(currentAccount, msgId, mo -> {
                    if (overlayMode != OverlayMode.PHOTO_VIEWER) return;
                    if (mo != null && zoomView.setCloudMessage(mo)) {
                        loadingHint.setVisibility(View.GONE);
                    } else {
                        loadingHint.setText("Cloud item - tap 'Open with' or 'Save'");
                    }
                });
            } else {
                loadingHint.setText("Cloud item pending upload confirmation.");
            }
        }

        // Prev / Next arrow pills on left & right edges (vector icons)
        if (viewerIndex > 0) {
            blackRoot.addView(makeViewerCircleIconArrow(context, R.drawable.nc_ic_chev_left, v -> {
                viewerIndex--;
                renderOverlay();
            }), LayoutHelper.createFrame(42, 42, Gravity.LEFT | Gravity.CENTER_VERTICAL, 10, 0, 0, 0));
        }
        if (viewerIndex < viewerList.size() - 1) {
            blackRoot.addView(makeViewerCircleIconArrow(context, R.drawable.nc_ic_chev_right, v -> {
                viewerIndex++;
                renderOverlay();
            }), LayoutHelper.createFrame(42, 42, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 10, 0));
        }

        // Top Translucent Glass Header Bar
        LinearLayout topBar = new LinearLayout(context);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundColor(0xB8071721);
        int statusPx = AndroidUtilities.statusBarHeight > 0 ? AndroidUtilities.statusBarHeight : AndroidUtilities.dp(24);
        topBar.setPadding(AndroidUtilities.dp(10), statusPx + AndroidUtilities.dp(6), AndroidUtilities.dp(12), AndroidUtilities.dp(10));

        ImageView backBtn = new ImageView(context);
        backBtn.setImageResource(R.drawable.nc_ic_back);
        backBtn.setColorFilter(0xFFF0FBFD, PorterDuff.Mode.SRC_IN);
        backBtn.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
        backBtn.setOnClickListener(v -> {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        });
        topBar.addView(backBtn, LayoutHelper.createLinear(38, 38));

        LinearLayout titleCol = new LinearLayout(context);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView titleTv = new TextView(context);
        titleTv.setText(entry.displayName);
        titleTv.setTextColor(0xFFF0FBFD);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titleCol.addView(titleTv);

        String dateStr = entry.mtime > 0
                ? new SimpleDateFormat("MMM d, yyyy", Locale.US).format(new Date(entry.mtime))
                : "Cloud";
        TextView metaTv = new TextView(context);
        metaTv.setText(entry.folderName + " | " + dateStr + " | " + statusTextLabel(entry.state));
        metaTv.setTextColor(0xFFB6D8E2);
        metaTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        metaTv.setSingleLine(true);
        titleCol.addView(metaTv);
        topBar.addView(titleCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        if (entry.state == BackupState.NOT_BACKED_UP && entry.localUri != null) {
            TextView backupBtn = new TextView(context);
            backupBtn.setText("Back up");
            backupBtn.setTextColor(0xFFFFFFFF);
            backupBtn.setTypeface(Typeface.DEFAULT_BOLD);
            backupBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            backupBtn.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(6), AndroidUtilities.dp(12), AndroidUtilities.dp(6));
            GradientDrawable bbg = new GradientDrawable();
            bbg.setCornerRadius(AndroidUtilities.dp(18));
            bbg.setColor(0xFF007D9C);
            backupBtn.setBackground(bbg);
            backupBtn.setOnClickListener(v -> {
                backupLocalEntryNow(context, entry);
                entry.state = BackupState.BACKING_UP;
                renderOverlay();
            });
            LinearLayout.LayoutParams blp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
            blp.rightMargin = AndroidUtilities.dp(6);
            topBar.addView(backupBtn, blp);
        }

        ImageView infoBtn = new ImageView(context);
        infoBtn.setImageResource(R.drawable.nc_ic_info);
        infoBtn.setColorFilter(viewerInfoOpen ? 0xFF67E8F9 : 0xFFF0FBFD, PorterDuff.Mode.SRC_IN);
        infoBtn.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
        infoBtn.setOnClickListener(v -> {
            viewerInfoOpen = !viewerInfoOpen;
            renderOverlay();
        });
        topBar.addView(infoBtn, LayoutHelper.createLinear(38, 38));
        blackRoot.addView(topBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));

        // Optional Details Drawer above Bottom Bar
        if (viewerInfoOpen) {
            LinearLayout infoCard = new LinearLayout(context);
            infoCard.setOrientation(LinearLayout.VERTICAL);
            infoCard.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(14), AndroidUtilities.dp(16), AndroidUtilities.dp(14));
            infoCard.setBackground(makeGlassDrawable(0xEE0D222E, 0x4467E8F9, 16));

            infoCard.addView(makeDarkInfoLine("File name", entry.displayName));
            infoCard.addView(makeDarkInfoLine("Folder", entry.folderName));
            infoCard.addView(makeDarkInfoLine("Size", formatBytes(entry.size)));
            infoCard.addView(makeDarkInfoLine("Backup Status", statusTextLabel(entry.state)));
            if (entry.cloudNode != null && entry.cloudNode.parts.size() > 1) {
                infoCard.addView(makeDarkInfoLine("Cloud Chunks", entry.cloudNode.parts.size() + " parts (1.5 GiB chunks)"));
            }
            blackRoot.addView(infoCard, LayoutHelper.createFrame(
                    LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                    Gravity.BOTTOM, 14, 0, 14, 84));
        }

        // Bottom Translucent Actions Bar: Share | Open with | Save | Trash
        LinearLayout bottomBar = new LinearLayout(context);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setBackgroundColor(0xCC071721);
        bottomBar.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(16));

        bottomBar.addView(makeViewerBottomAction(context, "Share", v -> {
            if (entry.cloudNode != null && !entry.cloudNode.parts.isEmpty() && entry.cloudNode.parts.get(0).msgId > 0) {
                shareTargetNode = entry.cloudNode;
                shareTargetEntry = null;
                overlayMode = OverlayMode.SHARE;
                renderOverlay();
            } else {
                shareGalleryEntryViaOs(context, entry);
            }
        }));
        bottomBar.addView(makeViewerBottomAction(context, "Open with", v -> openGalleryEntryExternally(context, entry)));
        bottomBar.addView(makeViewerBottomAction(context, "Save", v -> saveGalleryEntryToDeviceGallery(context, entry)));
        if (entry.cloudNode != null && !entry.cloudNode.parts.isEmpty()) {
            bottomBar.addView(makeViewerBottomAction(context, "Trash", v -> {
                softDeleteNode(context, photosStore, NanoCloudProtocol.StoragePillar.PHOTOS, entry.cloudNode);
                overlayMode = OverlayMode.NONE;
                renderOverlay();
            }));
        }
        blackRoot.addView(bottomBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        overlayLayer.addView(blackRoot, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private ImageView makeViewerCircleIconArrow(Context context, int iconRes, View.OnClickListener onClick) {
        ImageView arrow = new ImageView(context);
        arrow.setImageResource(iconRes);
        arrow.setColorFilter(0xFFF0FBFD, PorterDuff.Mode.SRC_IN);
        arrow.setPadding(AndroidUtilities.dp(9), AndroidUtilities.dp(9), AndroidUtilities.dp(9), AndroidUtilities.dp(9));
        arrow.setBackground(makeGlassDrawable(0x88071721, 0x4467E8F9, 21));
        arrow.setOnClickListener(onClick);
        return arrow;
    }

    private TextView makeViewerCircleArrow(Context context, String label, View.OnClickListener onClick) {
        TextView arrow = new TextView(context);
        arrow.setText(label);
        arrow.setTextColor(0xFFFFFFFF);
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        arrow.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x77000000);
        arrow.setBackground(bg);
        arrow.setOnClickListener(onClick);
        return arrow;
    }

    private TextView makeViewerBottomAction(Context context, String label, View.OnClickListener onClick) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
        tv.setOnClickListener(onClick);
        return tv;
    }

    private LinearLayout makeDarkInfoLine(String key, String val) {
        LinearLayout row = new LinearLayout(getParentActivity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, AndroidUtilities.dp(3), 0, AndroidUtilities.dp(3));
        TextView k = new TextView(getParentActivity());
        k.setText(key + ":");
        k.setTextColor(0xFF9AA0A6);
        k.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        row.addView(k, LayoutHelper.createLinear(110, LayoutHelper.WRAP_CONTENT));
        TextView v = new TextView(getParentActivity());
        v.setText(val);
        v.setTextColor(0xFFFFFFFF);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        row.addView(v, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        return row;
    }

    private void loadFullScreenPreview(Context context, GalleryEntry entry, ImageView target, View fallback) {
        if (entry.isVideo) return;
        String tagKey = "full:" + entry.cacheKey();
        target.setTag(tagKey);

        if (entry.localUri != null) {
            Context appCtx = context.getApplicationContext();
            Utilities.globalQueue.postRunnable(() -> {
                Bitmap bmp = decodeSampledUri(appCtx, entry.localUri, 1280, 1280);
                if (bmp != null) {
                    AndroidUtilities.runOnUIThread(() -> {
                        if (tagKey.equals(target.getTag())) {
                            target.setImageBitmap(bmp);
                            fallback.setVisibility(View.GONE);
                        }
                    });
                }
            });
            return;
        }
        if (entry.cloudNode != null && !entry.cloudNode.parts.isEmpty() && entry.cloudNode.parts.get(0).msgId > 0) {
            File stage = getCloudPreviewCacheFile(context, entry);
            if (stage != null && stage.exists()) {
                Utilities.globalQueue.postRunnable(() -> {
                    Bitmap bmp = decodeSampledFile(stage, 1280, 1280);
                    if (bmp != null) {
                        AndroidUtilities.runOnUIThread(() -> {
                            if (tagKey.equals(target.getTag())) {
                                target.setImageBitmap(bmp);
                                fallback.setVisibility(View.GONE);
                            }
                        });
                    }
                });
            } else if (stage != null && entry.size > 0 && entry.size <= 25L * 1024 * 1024) {
                // Stage lightweight image preview into internal app cache only (never Downloads)
                NanoCloudBridge.downloadNodeParts(context, currentAccount, entry.cloudNode, stage, (ok, file) -> {
                    if (ok && file != null && file.exists()) {
                        Utilities.globalQueue.postRunnable(() -> {
                            Bitmap bmp = decodeSampledFile(file, 1280, 1280);
                            if (bmp != null) {
                                AndroidUtilities.runOnUIThread(() -> {
                                    if (tagKey.equals(target.getTag())) {
                                        target.setImageBitmap(bmp);
                                        fallback.setVisibility(View.GONE);
                                    }
                                });
                            }
                        });
                    }
                });
            }
        }
    }

    private void openGalleryEntryExternally(Context context, GalleryEntry entry) {
        String mime = entry.mimeType != null && !entry.mimeType.isEmpty()
                ? entry.mimeType
                : (entry.isVideo ? "video/*" : "image/*");
        if (entry.localUri != null) {
            launchOpenWithUri(context, entry.localUri, entry.displayName, mime);
            return;
        }
        if (entry.cloudNode == null || entry.cloudNode.parts.isEmpty() || entry.cloudNode.parts.get(0).msgId <= 0) {
            Toast.makeText(context, "Cloud item is not ready yet.", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(context, "Preparing " + entry.displayName + " for Open with...", Toast.LENGTH_SHORT).show();
        File stage = new File(context.getFilesDir(), "cache/nanocloud_open/" + entry.displayName);
        NanoCloudBridge.downloadNodeParts(context, currentAccount, entry.cloudNode, stage, (ok, localFile) -> {
            if (!ok || localFile == null || !localFile.exists()) {
                Toast.makeText(context, "Could not prepare file", Toast.LENGTH_SHORT).show();
                return;
            }
            openLocalFileWithChooser(context, localFile, entry.displayName, mime);
        });
    }

    private void saveGalleryEntryToDeviceGallery(Context context, GalleryEntry entry) {
        if (entry.localUri != null) {
            Toast.makeText(context, "Already saved in device folder: " + entry.folderName, Toast.LENGTH_SHORT).show();
            return;
        }
        if (entry.cloudNode == null || entry.cloudNode.parts.isEmpty() || entry.cloudNode.parts.get(0).msgId <= 0) {
            Toast.makeText(context, "Wait for cloud upload first.", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(context, "Saving to Device Gallery...", Toast.LENGTH_SHORT).show();
        File temp = new File(context.getFilesDir(), "cache/nanocloud_save/" + entry.displayName);
        NanoCloudBridge.downloadNodeParts(context, currentAccount, entry.cloudNode, temp, (ok, localFile) -> {
            if (!ok || localFile == null || !localFile.exists()) {
                Toast.makeText(context, "Save failed", Toast.LENGTH_SHORT).show();
                return;
            }
            boolean saved = exportFileToPublicGallery(context, localFile, entry.displayName, entry.mimeType, entry.isVideo, entry.isAudio);
            if (saved) {
                Toast.makeText(context, "Saved to Gallery (Pictures/NanoCloud)", Toast.LENGTH_LONG).show();
                scanDeviceMediaAsync(context);
            } else {
                Toast.makeText(context, "Could not write to Gallery", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private boolean exportFileToPublicGallery(
            Context context,
            File sourceFile,
            String displayName,
            String mimeType,
            boolean isVideo,
            boolean isAudio
    ) {
        String safeMime = (mimeType != null && !mimeType.isEmpty())
                ? mimeType
                : (isVideo ? "video/mp4" : (isAudio ? "audio/mpeg" : "image/jpeg"));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                Uri collection = isVideo
                        ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        : (isAudio ? MediaStore.Audio.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
                String relDir = (isAudio ? Environment.DIRECTORY_MUSIC : Environment.DIRECTORY_PICTURES) + "/NanoCloud";
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, displayName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, safeMime);
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, relDir);
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);

                Uri destUri = context.getContentResolver().insert(collection, values);
                if (destUri == null) return false;
                try (InputStream in = new FileInputStream(sourceFile);
                     OutputStream out = context.getContentResolver().openOutputStream(destUri)) {
                    if (out == null) return false;
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                values.clear();
                values.put(MediaStore.MediaColumns.IS_PENDING, 0);
                context.getContentResolver().update(destUri, values, null, null);
                return true;
            } catch (Exception ignored) {
                return false;
            }
        }
        try {
            File baseDir = Environment.getExternalStoragePublicDirectory(
                    isAudio ? Environment.DIRECTORY_MUSIC : Environment.DIRECTORY_PICTURES);
            File dir = new File(baseDir, "NanoCloud");
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File dest = new File(dir, displayName);
            try (InputStream in = new FileInputStream(sourceFile);
                 OutputStream out = new FileOutputStream(dest)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            MediaScannerConnection.scanFile(context, new String[]{dest.getAbsolutePath()}, null, null);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    // -------------------------------------------------------------------------
    // Tab 1: Audio (Per-Folder Auto-Backup Switches + Docked Bottom Audio Bar)
    // -------------------------------------------------------------------------
    private void renderAudiosTab(Context context, LinearLayout body) {
        Palette p = pal();
        if (!hasMediaPermission) {
            body.addView(makePermissionBanner(context,
                    "Allow audio & recordings access",
                    "Scan WhatsApp audio, music, and voice recordings with per-folder Auto-Backup.",
                    "Allow Access", v -> requestMediaPermissions()));
        }

        List<GalleryEntry> allAudios = buildUnifiedMediaEntries(true, audiosQuery);

        Map<String, Integer> folderCounts = new LinkedHashMap<>();
        for (GalleryEntry e : allAudios) {
            folderCounts.put(e.folderName, folderCounts.getOrDefault(e.folderName, 0) + 1);
        }

        TextView sec1 = makeSectionTitle(context, "Audio Folders (Per-Folder Auto-Backup)");
        body.addView(sec1);

        // "All Audio" pill + Upload button row
        LinearLayout quickRow = new LinearLayout(context);
        quickRow.setOrientation(LinearLayout.HORIZONTAL);
        quickRow.setPadding(0, 0, 0, AndroidUtilities.dp(8));
        quickRow.addView(makeChipBtn(context, "All Audio (" + allAudios.size() + ")",
                currentAudioFolder == null || "__ALL__".equals(currentAudioFolder), v -> {
                    currentAudioFolder = null;
                    renderTabContent(TAB_AUDIOS);
                }));
        quickRow.addView(new View(context), LayoutHelper.createLinear(8, 1));
        quickRow.addView(makeChipBtn(context, "+ Upload Audio", false, v -> launchPicker(REQ_UPLOAD_AUDIO, "audio/*")));
        body.addView(quickRow);

        for (Map.Entry<String, Integer> fc : folderCounts.entrySet()) {
            final String folder = fc.getKey();
            boolean pinned = pinnedAudioFolders.contains(folder);
            boolean selected = folder.equalsIgnoreCase(currentAudioFolder);

            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.HORIZONTAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(12), AndroidUtilities.dp(10));
            GradientDrawable cBg = new GradientDrawable();
            cBg.setCornerRadius(AndroidUtilities.dp(14));
            cBg.setColor(selected ? p.accentSoft : p.surface);
            cBg.setStroke(AndroidUtilities.dp(1), selected ? p.accent : p.border);
            card.setBackground(cBg);
            card.setOnClickListener(v -> {
                currentAudioFolder = selected ? null : folder;
                renderTabContent(TAB_AUDIOS);
            });

            ImageView badge = new ImageView(context);
            badge.setImageResource(R.drawable.nc_ic_audio);
            badge.setColorFilter(p.accentText, PorterDuff.Mode.SRC_IN);
            badge.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
            GradientDrawable bBg = new GradientDrawable();
            bBg.setCornerRadius(AndroidUtilities.dp(10));
            bBg.setColor(p.accentSoft);
            badge.setBackground(bBg);
            LinearLayout.LayoutParams bLp = LayoutHelper.createLinear(38, 38);
            bLp.rightMargin = AndroidUtilities.dp(10);
            card.addView(badge, bLp);

            LinearLayout txt = new LinearLayout(context);
            txt.setOrientation(LinearLayout.VERTICAL);
            TextView t = new TextView(context);
            t.setText(folder);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
            t.setTextColor(p.text);
            txt.addView(t);
            TextView sub = new TextView(context);
            sub.setText(fc.getValue() + " tracks | " + (pinned ? "Auto-Backup ON" : "Manual"));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            sub.setTextColor(pinned ? p.green : p.textSub);
            txt.addView(sub);
            card.addView(txt, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

            TextView toggleBtn = new TextView(context);
            toggleBtn.setText(pinned ? "Auto ON" : "Auto Off");
            toggleBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            toggleBtn.setTypeface(Typeface.DEFAULT_BOLD);
            toggleBtn.setTextColor(pinned ? p.green : p.textSub);
            toggleBtn.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(6), AndroidUtilities.dp(10), AndroidUtilities.dp(6));
            GradientDrawable tBg = new GradientDrawable();
            tBg.setCornerRadius(AndroidUtilities.dp(16));
            tBg.setColor(pinned ? p.greenSoft : p.surfaceSoft);
            toggleBtn.setBackground(tBg);
            toggleBtn.setOnClickListener(v -> togglePinAudioFolder(context, folder));
            card.addView(toggleBtn);

            LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
            lp.bottomMargin = AndroidUtilities.dp(8);
            card.setLayoutParams(lp);
            body.addView(card);
        }

        List<GalleryEntry> tracks = new ArrayList<>();
        for (GalleryEntry e : allAudios) {
            if (currentAudioFolder != null && !"__ALL__".equals(currentAudioFolder)
                    && !e.folderName.equalsIgnoreCase(currentAudioFolder)) {
                continue;
            }
            tracks.add(e);
        }

        body.addView(makeSectionTitle(context,
                (currentAudioFolder != null ? currentAudioFolder : "All Tracks") + " (" + tracks.size() + ")"));

        if (tracks.isEmpty()) {
            body.addView(makeEmptyNote(context, "No audio tracks found."));
            return;
        }

        for (GalleryEntry entry : tracks) {
            boolean isCurrent = activeAudioTrack != null && activeAudioTrack.cacheKey().equals(entry.cacheKey());
            String statusTxt = statusTextLabel(entry.state);
            View row = makeExplorerRow(
                    context,
                    isCurrent && activeAudioPlaying ? "II" : "PLAY",
                    isCurrent ? p.accent : p.surfaceSoft,
                    isCurrent ? p.accentOnPrimary : p.accentText,
                    entry.displayName,
                    entry.folderName + " | " + formatBytes(entry.size) + " | " + statusTxt,
                    v -> playAudioDirect(context, entry),
                    v -> showGalleryEntryMenu(context, entry, TAB_AUDIOS));
            body.addView(row);
        }
    }

    private void releaseActiveVideoPlayer() {
        if (activeVideoPlayerView != null) {
            activeVideoPlayerView.release();
            activeVideoPlayerView = null;
        }
    }

    private void playAudioDirect(Context context, GalleryEntry entry) {
        if (activeAudioTrack != null && activeAudioTrack.cacheKey().equals(entry.cacheKey())) {
            if (activeCloudAudioMo != null) {
                if (MediaController.getInstance().isMessagePaused()) {
                    MediaController.getInstance().playMessage(activeCloudAudioMo);
                    activeAudioPlaying = true;
                } else {
                    MediaController.getInstance().pauseMessage(activeCloudAudioMo);
                    activeAudioPlaying = false;
                }
                renderDockedAudioBar(context);
                if (activeTab == TAB_AUDIOS) renderTabContent(TAB_AUDIOS);
                return;
            }
            if (activeMediaPlayer != null && !activeAudioLoading) {
                if (activeMediaPlayer.isPlaying()) {
                    activeMediaPlayer.pause();
                    activeAudioPlaying = false;
                } else {
                    activeMediaPlayer.start();
                    activeAudioPlaying = true;
                }
                renderDockedAudioBar(context);
                if (activeTab == TAB_AUDIOS) renderTabContent(TAB_AUDIOS);
                return;
            }
        }

        releaseAudioPlayer();
        activeAudioTrack = entry;
        activeAudioPlaying = false;
        activeAudioLoading = true;
        renderDockedAudioBar(context);
        AndroidUtilities.cancelRunOnUIThread(audioProgressTicker);
        AndroidUtilities.runOnUIThread(audioProgressTicker, 400L);

        if (entry.localUri != null) {
            startMediaPlayerUri(context, entry.localUri);
            return;
        }
        if (entry.cloudNode != null && entry.cloudNode.parts.size() == 1
                && entry.cloudNode.parts.get(0).msgId > 0) {
            long msgId = entry.cloudNode.parts.get(0).msgId;
            NanoCloudMediaCache.resolveSingleMessage(currentAccount, msgId, mo -> {
                if (activeAudioTrack == null || !activeAudioTrack.cacheKey().equals(entry.cacheKey())) return;
                if (mo != null && mo.getDocument() != null) {
                    activeCloudAudioMo = mo;
                    activeAudioLoading = false;
                    // Native Telegram background playback via MusicPlayerService + notification controls
                    MediaController.getInstance().playMessage(mo);
                    activeAudioPlaying = true;
                    renderDockedAudioBar(context);
                    if (activeTab == TAB_AUDIOS) renderTabContent(TAB_AUDIOS);
                } else {
                    activeAudioLoading = false;
                    Toast.makeText(context, "Could not start cloud audio playback.", Toast.LENGTH_SHORT).show();
                    renderDockedAudioBar(context);
                }
            });
            return;
        }
        if (entry.cloudNode == null || entry.cloudNode.parts.isEmpty() || entry.cloudNode.parts.get(0).msgId <= 0) {
            activeAudioLoading = false;
            Toast.makeText(context, "Audio upload pending confirmation.", Toast.LENGTH_SHORT).show();
            renderDockedAudioBar(context);
            return;
        }
        File cacheDir = new File(context.getFilesDir(), "cache/nanocloud_audio");
        if (!cacheDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            cacheDir.mkdirs();
        }
        File dest = new File(cacheDir, entry.cloudNode.serial + "_" + entry.displayName);
        if (dest.exists()) {
            startMediaPlayerUri(context, Uri.fromFile(dest));
            return;
        }
        NanoCloudBridge.downloadNodeParts(context, currentAccount, entry.cloudNode, dest, (ok, localFile) -> {
            if (activeAudioTrack == null || !activeAudioTrack.cacheKey().equals(entry.cacheKey())) return;
            if (!ok || localFile == null || !localFile.exists()) {
                activeAudioLoading = false;
                Toast.makeText(context, "Could not stream cloud track.", Toast.LENGTH_SHORT).show();
                renderDockedAudioBar(context);
                return;
            }
            startMediaPlayerUri(context, Uri.fromFile(localFile));
        });
    }

    private void startMediaPlayerUri(Context context, Uri uri) {
        try {
            activeMediaPlayer = new MediaPlayer();
            activeMediaPlayer.setDataSource(context, uri);
            activeMediaPlayer.setOnPreparedListener(mp -> {
                activeAudioLoading = false;
                mp.start();
                activeAudioPlaying = true;
                renderDockedAudioBar(context);
                if (activeTab == TAB_AUDIOS) renderTabContent(TAB_AUDIOS);
            });
            activeMediaPlayer.setOnCompletionListener(mp -> {
                activeAudioPlaying = false;
                renderDockedAudioBar(context);
                if (activeTab == TAB_AUDIOS) renderTabContent(TAB_AUDIOS);
            });
            activeMediaPlayer.prepareAsync();
        } catch (Exception e) {
            activeAudioLoading = false;
            Toast.makeText(context, "Playback error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            renderDockedAudioBar(context);
        }
    }

    private void releaseAudioPlayer() {
        AndroidUtilities.cancelRunOnUIThread(audioProgressTicker);
        if (activeCloudAudioMo != null) {
            try {
                MediaController.getInstance().pauseMessage(activeCloudAudioMo);
            } catch (Exception ignored) {
            }
            activeCloudAudioMo = null;
        }
        if (activeMediaPlayer != null) {
            try {
                if (activeMediaPlayer.isPlaying()) activeMediaPlayer.stop();
                activeMediaPlayer.release();
            } catch (Exception ignored) {
            }
            activeMediaPlayer = null;
        }
        activeAudioPlaying = false;
        activeAudioLoading = false;
    }

    private void updateDockedAudioProgressUi() {
        if (dockedAudioSeekBar == null || dockedAudioTimeLabel == null || audioUserSeeking) {
            return;
        }
        if (activeCloudAudioMo != null) {
            MessageObject playing = MediaController.getInstance().getPlayingMessageObject();
            if (playing != null && playing.getId() == activeCloudAudioMo.getId()) {
                int progress = Math.max(0, Math.min(1000, Math.round(playing.audioProgress * 1000f)));
                dockedAudioSeekBar.setProgress(progress);
                int curSec = Math.max(0, playing.audioProgressSec);
                int totalSec = Math.max(0, (int) Math.round(playing.getDuration()));
                dockedAudioTimeLabel.setText(formatSec(curSec) + " / " + formatSec(totalSec));
                activeAudioPlaying = !MediaController.getInstance().isMessagePaused();
            }
        } else if (activeMediaPlayer != null && !activeAudioLoading) {
            try {
                int pos = Math.max(0, activeMediaPlayer.getCurrentPosition());
                int dur = Math.max(0, activeMediaPlayer.getDuration());
                if (dur > 0) {
                    dockedAudioSeekBar.setProgress(Math.min(1000, (pos * 1000) / dur));
                    dockedAudioTimeLabel.setText(formatSec(pos / 1000) + " / " + formatSec(dur / 1000));
                }
            } catch (Exception ignored) {
            }
        }
        if (dockedAudioPlayBtn != null) {
            dockedAudioPlayBtn.setImageResource(activeAudioPlaying ? R.drawable.nc_ic_pause : R.drawable.nc_ic_play);
        }
        if (dockedAudioSubLabel != null && activeAudioTrack != null) {
            dockedAudioSubLabel.setText(activeAudioLoading
                    ? "Buffering..."
                    : (activeAudioPlaying ? "Playing | " : "Paused | ") + activeAudioTrack.folderName);
        }
    }

    private static String formatSec(int totalSec) {
        int mins = totalSec / 60;
        int secs = totalSec % 60;
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }

    private void renderDockedAudioBar(Context context) {
        if (dockedAudioBar == null) return;
        dockedAudioBar.removeAllViews();
        dockedAudioSeekBar = null;
        dockedAudioTimeLabel = null;
        dockedAudioPlayBtn = null;
        dockedAudioSubLabel = null;
        if (activeAudioTrack == null) {
            dockedAudioBar.setVisibility(View.GONE);
            return;
        }
        Palette p = pal();
        dockedAudioBar.setVisibility(View.VISIBLE);
        dockedAudioBar.setOrientation(LinearLayout.VERTICAL);
        dockedAudioBar.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(8), AndroidUtilities.dp(12), AndroidUtilities.dp(6));
        dockedAudioBar.setBackground(makeGlassDrawable(p.surface, p.border, 18));

        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView art = new ImageView(context);
        art.setImageResource(R.drawable.nc_ic_audio);
        art.setColorFilter(p.accentOnPrimary, PorterDuff.Mode.SRC_IN);
        art.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
        GradientDrawable artBg = new GradientDrawable();
        artBg.setCornerRadius(AndroidUtilities.dp(10));
        artBg.setColor(p.accent);
        art.setBackground(artBg);
        LinearLayout.LayoutParams aLp = LayoutHelper.createLinear(36, 36);
        aLp.rightMargin = AndroidUtilities.dp(10);
        topRow.addView(art, aLp);

        LinearLayout info = new LinearLayout(context);
        info.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(context);
        title.setText(activeAudioTrack.displayName);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        title.setTextColor(p.text);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(title);

        dockedAudioSubLabel = new TextView(context);
        dockedAudioSubLabel.setText(activeAudioLoading
                ? "Buffering..."
                : (activeAudioPlaying ? "Playing | " : "Paused | ") + activeAudioTrack.folderName);
        dockedAudioSubLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        dockedAudioSubLabel.setTextColor(p.textSub);
        dockedAudioSubLabel.setSingleLine(true);
        info.addView(dockedAudioSubLabel);
        topRow.addView(info, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        dockedAudioPlayBtn = new ImageView(context);
        dockedAudioPlayBtn.setImageResource(activeAudioPlaying ? R.drawable.nc_ic_pause : R.drawable.nc_ic_play);
        dockedAudioPlayBtn.setColorFilter(p.accentOnPrimary, PorterDuff.Mode.SRC_IN);
        dockedAudioPlayBtn.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
        GradientDrawable pbBg = new GradientDrawable();
        pbBg.setShape(GradientDrawable.OVAL);
        pbBg.setColor(p.accent);
        dockedAudioPlayBtn.setBackground(pbBg);
        dockedAudioPlayBtn.setOnClickListener(v -> playAudioDirect(context, activeAudioTrack));
        LinearLayout.LayoutParams pbLp = LayoutHelper.createLinear(36, 36);
        pbLp.rightMargin = AndroidUtilities.dp(8);
        topRow.addView(dockedAudioPlayBtn, pbLp);

        ImageView closeBtn = new ImageView(context);
        closeBtn.setImageResource(R.drawable.nc_ic_close);
        closeBtn.setColorFilter(p.textSub, PorterDuff.Mode.SRC_IN);
        closeBtn.setPadding(AndroidUtilities.dp(7), AndroidUtilities.dp(7), AndroidUtilities.dp(7), AndroidUtilities.dp(7));
        closeBtn.setOnClickListener(v -> {
            releaseAudioPlayer();
            activeAudioTrack = null;
            renderDockedAudioBar(context);
            if (activeTab == TAB_AUDIOS) renderTabContent(TAB_AUDIOS);
        });
        topRow.addView(closeBtn, LayoutHelper.createLinear(32, 32));
        dockedAudioBar.addView(topRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        LinearLayout seekRow = new LinearLayout(context);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);
        seekRow.setPadding(0, AndroidUtilities.dp(4), 0, 0);

        dockedAudioSeekBar = new SeekBar(context);
        dockedAudioSeekBar.setMax(1000);
        dockedAudioSeekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {}

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                audioUserSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                audioUserSeeking = false;
                float frac = bar.getProgress() / 1000f;
                if (activeCloudAudioMo != null) {
                    MediaController.getInstance().seekToProgress(activeCloudAudioMo, frac);
                } else if (activeMediaPlayer != null) {
                    try {
                        int dur = activeMediaPlayer.getDuration();
                        if (dur > 0) activeMediaPlayer.seekTo(Math.round(dur * frac));
                    } catch (Exception ignored) {
                    }
                }
            }
        });
        seekRow.addView(dockedAudioSeekBar, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        dockedAudioTimeLabel = new TextView(context);
        dockedAudioTimeLabel.setText("0:00 / 0:00");
        dockedAudioTimeLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        dockedAudioTimeLabel.setTextColor(p.textSub);
        dockedAudioTimeLabel.setPadding(AndroidUtilities.dp(6), 0, 0, 0);
        seekRow.addView(dockedAudioTimeLabel);
        dockedAudioBar.addView(seekRow, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        updateDockedAudioProgressUi();
    }

    // -------------------------------------------------------------------------
    // Tab 2: Drive (Grid/List Toggle + Breadcrumbs + Full-Pane Drive File Screen)
    // -------------------------------------------------------------------------
    private void renderDriveTab(Context context, LinearLayout body) {
        Palette p = pal();

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, AndroidUtilities.dp(8));

        TextView hTitle = makeSectionTitle(context, "My Drive");
        hTitle.setPadding(0, 0, 0, 0);
        header.addView(hTitle, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        TextView sortBtn = makeChipBtn(context,
                driveSortMode == 0 ? "Sort: Name" : (driveSortMode == 1 ? "Sort: Date" : "Sort: Size"),
                false, v -> {
                    driveSortMode = (driveSortMode + 1) % 3;
                    renderTabContent(TAB_DRIVE);
                });
        LinearLayout.LayoutParams sLp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
        sLp.rightMargin = AndroidUtilities.dp(6);
        header.addView(sortBtn, sLp);

        TextView modeBtn = makeChipBtn(context, driveGridMode ? "List" : "Grid", false, v -> {
            driveGridMode = !driveGridMode;
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putBoolean(PREF_DRIVE_GRID, driveGridMode).apply();
            renderTabContent(TAB_DRIVE);
        });
        LinearLayout.LayoutParams mLp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
        mLp.rightMargin = AndroidUtilities.dp(6);
        header.addView(modeBtn, mLp);

        TextView newBtn = makeChipBtn(context, "+ New", true, v -> handleQuickUploadPress(context, v));
        header.addView(newBtn);
        body.addView(header);

        body.addView(makeBreadcrumbsRow(context, "My Drive", currentDriveDir, path -> {
            currentDriveDir = path;
            renderTabContent(TAB_DRIVE);
        }));

        List<NanoCloudIndexStore.IndexNode> nodes = collectDriveOrPcNodes(driveStore, currentDriveDir, driveQuery);
        if (nodes.isEmpty()) {
            body.addView(makeEmptyNote(context,
                    driveQuery.isEmpty() ? "This folder is empty. Tap + New to upload." : "No matching files."));
            return;
        }

        if (driveGridMode && driveQuery.isEmpty()) {
            renderDriveGrid(context, body, nodes, p);
        } else {
            for (NanoCloudIndexStore.IndexNode node : nodes) {
                renderExplorerNodeRow(context, body, driveStore, NanoCloudProtocol.StoragePillar.DRIVE, node, p, true);
            }
        }
    }

    private void renderDriveGrid(
            Context context,
            LinearLayout body,
            List<NanoCloudIndexStore.IndexNode> nodes,
            Palette p
    ) {
        for (int i = 0; i < nodes.size(); i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
            rlp.bottomMargin = AndroidUtilities.dp(8);
            row.setLayoutParams(rlp);

            for (int col = 0; col < 2; col++) {
                int idx = i + col;
                if (idx < nodes.size()) {
                    NanoCloudIndexStore.IndexNode node = nodes.get(idx);
                    View card = makeDriveGridCard(context, node, p);
                    LinearLayout.LayoutParams clp = LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f);
                    if (col == 0) clp.rightMargin = AndroidUtilities.dp(8);
                    card.setLayoutParams(clp);
                    row.addView(card);
                } else {
                    View spacer = new View(context);
                    row.addView(spacer, LayoutHelper.createLinear(0, 1, 1.0f));
                }
            }
            body.addView(row);
        }
    }

    private View makeDriveGridCard(Context context, NanoCloudIndexStore.IndexNode node, Palette p) {
        String name = NanoCloudIndexStore.baseOf(node.path);
        String ext = node.isDir() ? "DIR" : extBadge(node.path);
        int badgeColor = badgeColorForExt(ext, p);

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(12), AndroidUtilities.dp(12), AndroidUtilities.dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(16));
        bg.setColor(p.surface);
        bg.setStroke(AndroidUtilities.dp(1), p.border);
        card.setBackground(bg);

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView icon = new TextView(context);
        icon.setText(ext);
        icon.setGravity(Gravity.CENTER);
        icon.setTypeface(Typeface.DEFAULT_BOLD);
        icon.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        icon.setTextColor(0xFFFFFFFF);
        GradientDrawable ibg = new GradientDrawable();
        ibg.setCornerRadius(AndroidUtilities.dp(8));
        ibg.setColor(badgeColor);
        icon.setBackground(ibg);
        top.addView(icon, LayoutHelper.createLinear(34, 34));

        top.addView(new View(context), LayoutHelper.createLinear(0, 1, 1.0f));

        if (!node.isDir()) {
            ImageView menu = new ImageView(context);
            menu.setImageResource(R.drawable.nc_ic_more);
            menu.setColorFilter(p.textSub, PorterDuff.Mode.SRC_IN);
            menu.setPadding(AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(6));
            menu.setOnClickListener(v -> showItemActionsMenu(context, driveStore, NanoCloudProtocol.StoragePillar.DRIVE, node, true));
            top.addView(menu, LayoutHelper.createLinear(30, 30));
        }
        card.addView(top);

        TextView title = new TextView(context);
        title.setText(name);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        title.setTextColor(p.text);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        title.setPadding(0, AndroidUtilities.dp(10), 0, AndroidUtilities.dp(2));
        card.addView(title);

        TextView meta = new TextView(context);
        meta.setText(node.isDir()
                ? "Folder"
                : formatBytes(node.size) + (node.isAutoSync ? " | Live Sync" : ""));
        meta.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        meta.setTextColor(node.isAutoSync ? p.green : p.textSub);
        meta.setSingleLine(true);
        card.addView(meta);

        card.setOnClickListener(v -> {
            if (node.isDir()) {
                currentDriveDir = node.path;
                renderTabContent(TAB_DRIVE);
            } else {
                openDriveOrPcFileScreen(node, NanoCloudProtocol.StoragePillar.DRIVE);
            }
        });
        return card;
    }

    // -------------------------------------------------------------------------
    // Tab 3: My PC (Windows Backups with Original Paths & Direct File Screen)
    // -------------------------------------------------------------------------
    private void renderPcFilesTab(Context context, LinearLayout body) {
        Palette p = pal();

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, AndroidUtilities.dp(8));
        header.addView(makeSectionTitle(context, "My PC Backups"),
                LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        header.addView(makeChipBtn(context, "Sync", false, v -> pullRemoteMaps(context, true)));
        body.addView(header);

        body.addView(makeBreadcrumbsRow(context, "My PC", currentPcDir, path -> {
            currentPcDir = path;
            renderTabContent(TAB_PC_FILES);
        }));

        List<NanoCloudIndexStore.IndexNode> nodes = collectDriveOrPcNodes(fullPcStore, currentPcDir, pcQuery);
        if (nodes.isEmpty()) {
            body.addView(makeEmptyNote(context,
                    pcQuery.isEmpty() ? "No PC backup files yet. Back up folders from NanoCloud Windows." : "No matching PC files."));
            return;
        }
        for (NanoCloudIndexStore.IndexNode node : nodes) {
            renderExplorerNodeRow(context, body, fullPcStore, NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP, node, p, false);
        }
    }

    private List<NanoCloudIndexStore.IndexNode> collectDriveOrPcNodes(
            NanoCloudIndexStore store,
            String dir,
            String query
    ) {
        List<NanoCloudIndexStore.IndexNode> nodes = new ArrayList<>();
        if (query != null && !query.trim().isEmpty()) {
            collectRecursive(store, "/", query, nodes);
        } else {
            nodes.addAll(store.listActive(dir));
        }
        Collections.sort(nodes, (a, b) -> {
            if (a.isDir() != b.isDir()) return a.isDir() ? -1 : 1;
            if (driveSortMode == 1) return Long.compare(b.mtime, a.mtime);
            if (driveSortMode == 2) return Long.compare(b.size, a.size);
            return NanoCloudIndexStore.baseOf(a.path).compareToIgnoreCase(NanoCloudIndexStore.baseOf(b.path));
        });
        return nodes;
    }

    private void renderExplorerNodeRow(
            Context context,
            LinearLayout body,
            NanoCloudIndexStore store,
            NanoCloudProtocol.StoragePillar pillar,
            NanoCloudIndexStore.IndexNode node,
            Palette p,
            boolean isDrive
    ) {
        String name = NanoCloudIndexStore.baseOf(node.path);
        if (node.isDir()) {
            body.addView(makeExplorerRow(
                    context, "DIR", p.accentSoft, p.accentText, name, "Folder",
                    v -> {
                        if (isDrive) currentDriveDir = node.path;
                        else currentPcDir = node.path;
                        renderTabContent(isDrive ? TAB_DRIVE : TAB_PC_FILES);
                    },
                    v -> showItemActionsMenu(context, store, pillar, node, isDrive)));
            return;
        }
        String ext = extBadge(node.path);
        String syncTag = node.isAutoSync ? " | Live Sync" : "";
        String partTag = node.parts.size() > 1 ? " | " + node.parts.size() + " parts" : "";
        String origHint = (!isDrive && node.origPath != null && !node.origPath.isEmpty())
                ? " | " + node.origPath : "";
        body.addView(makeExplorerRow(
                context, ext, badgeColorForExt(ext, p), 0xFFFFFFFF, name,
                formatBytes(node.size) + syncTag + partTag + origHint,
                v -> openDriveOrPcFileScreen(node, pillar),
                v -> showItemActionsMenu(context, store, pillar, node, isDrive)));
    }

    // -------------------------------------------------------------------------
    // Full-Pane Drive / PC File Screen (Open with v | Download | Share | Rename | Trash)
    // -------------------------------------------------------------------------
    private void openDriveOrPcFileScreen(
            NanoCloudIndexStore.IndexNode node,
            NanoCloudProtocol.StoragePillar pillar
    ) {
        openedFileNode = node;
        openedFilePillar = pillar;
        overlayMode = OverlayMode.DRIVE_FILE;
        renderOverlay();
    }

    private void closeActivePdfRenderer() {
        if (activePdfRenderer != null) {
            try {
                activePdfRenderer.close();
            } catch (Exception ignored) {
            }
            activePdfRenderer = null;
        }
        if (activePdfPfd != null) {
            try {
                activePdfPfd.close();
            } catch (Exception ignored) {
            }
            activePdfPfd = null;
        }
    }

    private static boolean isTextReadableFile(String name) {
        String l = name.toLowerCase(Locale.US);
        return l.endsWith(".txt") || l.endsWith(".md") || l.endsWith(".json") || l.endsWith(".csv")
                || l.endsWith(".xml") || l.endsWith(".log") || l.endsWith(".yaml") || l.endsWith(".yml")
                || l.endsWith(".java") || l.endsWith(".kt") || l.endsWith(".py") || l.endsWith(".js")
                || l.endsWith(".ts") || l.endsWith(".html") || l.endsWith(".css") || l.endsWith(".cpp")
                || l.endsWith(".h") || l.endsWith(".sh") || l.endsWith(".ini") || l.endsWith(".cfg");
    }

    private static boolean isImageFileName(String name) {
        String l = name.toLowerCase(Locale.US);
        return l.endsWith(".jpg") || l.endsWith(".jpeg") || l.endsWith(".png")
                || l.endsWith(".webp") || l.endsWith(".gif") || l.endsWith(".bmp") || l.endsWith(".heic");
    }

    private void renderDriveFileScreenOverlay(Context context) {
        if (openedFileNode == null) {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
            return;
        }
        Palette p = pal();
        final NanoCloudIndexStore.IndexNode node = openedFileNode;
        final String fileName = NanoCloudIndexStore.baseOf(node.path);
        final String ext = extBadge(node.path);
        final NanoCloudIndexStore store = storeFor(openedFilePillar);
        final String lowerName = fileName.toLowerCase(Locale.US);
        final boolean isImg = isImageFileName(fileName);
        final boolean isVid = isVideoName(fileName);
        final boolean isAud = isAudioName(fileName, guessMimeFromName(fileName));
        final boolean isPdf = lowerName.endsWith(".pdf");
        final boolean isTxt = isTextReadableFile(fileName);

        LinearLayout screen = new LinearLayout(context);
        screen.setOrientation(LinearLayout.VERTICAL);
        screen.setBackgroundColor(p.appBg);
        screen.setClickable(true);

        int statusPx = AndroidUtilities.statusBarHeight > 0 ? AndroidUtilities.statusBarHeight : AndroidUtilities.dp(24);
        screen.addView(new View(context), new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, statusPx));

        // Top Liquid Glass Bar
        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(14), AndroidUtilities.dp(8));
        ImageView backIv = new ImageView(context);
        backIv.setImageResource(R.drawable.nc_ic_back);
        backIv.setColorFilter(p.text, PorterDuff.Mode.SRC_IN);
        backIv.setPadding(AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
        backIv.setOnClickListener(v -> {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        });
        top.addView(backIv, LayoutHelper.createLinear(38, 38));

        TextView headTitle = new TextView(context);
        headTitle.setText(fileName);
        headTitle.setTypeface(Typeface.DEFAULT_BOLD);
        headTitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        headTitle.setTextColor(p.text);
        headTitle.setSingleLine(true);
        headTitle.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        headTitle.setPadding(AndroidUtilities.dp(4), 0, AndroidUtilities.dp(8), 0);
        top.addView(headTitle, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        TextView badge = new TextView(context);
        badge.setText(openedFilePillar == NanoCloudProtocol.StoragePillar.DRIVE ? "My Drive" : "My PC");
        badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextColor(p.accentText);
        badge.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(4), AndroidUtilities.dp(10), AndroidUtilities.dp(4));
        badge.setBackground(makeGlassDrawable(p.accentSoft, p.border, 14));
        top.addView(badge);
        screen.addView(top);

        // Built-in inline preview area (Images, Videos, PDFs, Text/Code never force Open with!)
        FrameLayout previewHost = new FrameLayout(context);
        boolean hasInlinePreview = (isImg || isVid || isPdf || isTxt);
        if (hasInlinePreview) {
            previewHost.setBackgroundColor((isImg || isVid) ? 0xFF000000 : p.surface);
            screen.addView(previewHost, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1.0f));

            if (isImg) {
                final NanoCloudZoomImageView zoomView = new NanoCloudZoomImageView(context);
                previewHost.addView(zoomView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
                final TextView hint = makeCenteredHint(context, "Loading image preview...");
                previewHost.addView(hint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
                if (!node.parts.isEmpty() && node.parts.get(0).msgId > 0) {
                    NanoCloudMediaCache.resolveSingleMessage(currentAccount, node.parts.get(0).msgId, mo -> {
                        if (overlayMode != OverlayMode.DRIVE_FILE) return;
                        if (mo != null && zoomView.setCloudMessage(mo)) {
                            hint.setVisibility(View.GONE);
                        } else {
                            hint.setText("Preview unavailable. Tap Download or Open with below.");
                        }
                    });
                } else {
                    hint.setText("File upload pending confirmation.");
                }
            } else if (isVid) {
                final NanoCloudVideoPlayerView playerView = new NanoCloudVideoPlayerView(context);
                playerView.setTitle(fileName);
                activeVideoPlayerView = playerView;
                previewHost.addView(playerView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
                if (node.parts.size() == 1 && node.parts.get(0).msgId > 0) {
                    playerView.showStatusMessage("Starting cloud stream...");
                    NanoCloudMediaCache.resolveSingleMessage(currentAccount, node.parts.get(0).msgId, mo -> {
                        if (activeVideoPlayerView != playerView) return;
                        if (mo != null && mo.getDocument() != null) {
                            playerView.playCloudMessage(currentAccount, mo);
                        } else {
                            playerView.showStatusMessage("Could not resolve stream. Tap Download or Open with.");
                        }
                    });
                } else if (node.parts.size() > 1) {
                    playerView.showStatusMessage("Multi-part video (>1.9 GB). Tap Download below to assemble and play.");
                } else {
                    playerView.showStatusMessage("Video upload pending confirmation.");
                }
            } else if (isPdf) {
                final TextView hint = makeCenteredHint(context, "Loading PDF inline...");
                hint.setTextColor(p.textSub);
                previewHost.addView(hint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
                if (!node.parts.isEmpty() && node.parts.get(0).msgId > 0) {
                    File staged = new File(context.getFilesDir(), "cache/nanocloud_pdf/" + node.serial + "_" + fileName.replace('/', '_'));
                    NanoCloudBridge.downloadNodeParts(context, currentAccount, node, staged, (ok, localFile) -> {
                        if (overlayMode != OverlayMode.DRIVE_FILE || !ok || localFile == null || !localFile.exists()) {
                            hint.setText("Could not load PDF preview. Tap Open with below.");
                            return;
                        }
                        renderInlinePdfViewer(context, previewHost, localFile, p);
                    });
                } else {
                    hint.setText("PDF upload pending confirmation.");
                }
            } else if (isTxt) {
                final TextView hint = makeCenteredHint(context, "Loading text preview...");
                hint.setTextColor(p.textSub);
                previewHost.addView(hint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
                if (!node.parts.isEmpty() && node.parts.get(0).msgId > 0) {
                    File staged = new File(context.getFilesDir(), "cache/nanocloud_txt/" + node.serial + "_" + fileName.replace('/', '_'));
                    NanoCloudBridge.downloadNodeParts(context, currentAccount, node, staged, (ok, localFile) -> {
                        if (overlayMode != OverlayMode.DRIVE_FILE || !ok || localFile == null || !localFile.exists()) {
                            hint.setText("Could not load file text. Tap Open with below.");
                            return;
                        }
                        Utilities.globalQueue.postRunnable(() -> {
                            String content = readTextHead(localFile, 128 * 1024);
                            AndroidUtilities.runOnUIThread(() -> {
                                if (overlayMode != OverlayMode.DRIVE_FILE) return;
                                previewHost.removeAllViews();
                                ScrollView sv = new ScrollView(context);
                                TextView codeTv = new TextView(context);
                                codeTv.setText(content);
                                codeTv.setTypeface(Typeface.MONOSPACE);
                                codeTv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
                                codeTv.setTextColor(p.text);
                                codeTv.setTextIsSelectable(true);
                                codeTv.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(12), AndroidUtilities.dp(14), AndroidUtilities.dp(16));
                                sv.addView(codeTv);
                                previewHost.addView(sv, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
                            });
                        });
                    });
                } else {
                    hint.setText("Text file upload pending confirmation.");
                }
            }
        } else {
            ScrollView scroll = new ScrollView(context);
            LinearLayout center = new LinearLayout(context);
            center.setOrientation(LinearLayout.VERTICAL);
            center.setGravity(Gravity.CENTER_HORIZONTAL);
            center.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(32), AndroidUtilities.dp(24), AndroidUtilities.dp(32));

            TextView bigExt = new TextView(context);
            bigExt.setText(ext);
            bigExt.setGravity(Gravity.CENTER);
            bigExt.setTypeface(Typeface.DEFAULT_BOLD);
            bigExt.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
            bigExt.setTextColor(0xFFFFFFFF);
            GradientDrawable eBg = new GradientDrawable();
            eBg.setCornerRadius(AndroidUtilities.dp(22));
            eBg.setColor(badgeColorForExt(ext, p));
            bigExt.setBackground(eBg);
            center.addView(bigExt, LayoutHelper.createLinear(84, 84));

            TextView title = new TextView(context);
            title.setText(fileName);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 19);
            title.setTextColor(p.text);
            title.setGravity(Gravity.CENTER);
            title.setPadding(0, AndroidUtilities.dp(18), 0, AndroidUtilities.dp(6));
            center.addView(title);

            String dateStr = node.mtime > 0 ? new SimpleDateFormat("MMM d, yyyy", Locale.US).format(new Date(node.mtime)) : "Synced";
            TextView sub = new TextView(context);
            sub.setText(formatBytes(node.size) + " | " + dateStr + (node.isAutoSync ? " | Live Auto-Sync" : ""));
            sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            sub.setTextColor(p.textSub);
            sub.setGravity(Gravity.CENTER);
            center.addView(sub);

            TextView pathInfo = new TextView(context);
            pathInfo.setText("Cloud path: " + node.path + (node.origPath != null && !node.origPath.isEmpty() ? "\nOrigin: " + node.origPath : ""));
            pathInfo.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            pathInfo.setTextColor(p.textMuted);
            pathInfo.setGravity(Gravity.CENTER);
            pathInfo.setPadding(0, AndroidUtilities.dp(10), 0, AndroidUtilities.dp(22));
            center.addView(pathInfo);

            if (isAud) {
                TextView playAudBtn = makeButton(context, "Play in Audio Dock", true, v -> {
                    GalleryEntry ge = new GalleryEntry();
                    ge.displayName = fileName;
                    ge.folderName = "Drive";
                    ge.size = node.size;
                    ge.mtime = node.mtime;
                    ge.isAudio = true;
                    ge.mimeType = guessMimeFromName(fileName);
                    ge.cloudNode = node;
                    ge.state = BackupState.BACKED_UP;
                    playAudioDirect(context, ge);
                    overlayMode = OverlayMode.NONE;
                    renderOverlay();
                });
                playAudBtn.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(12), AndroidUtilities.dp(24), AndroidUtilities.dp(12));
                LinearLayout.LayoutParams pLp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
                pLp.bottomMargin = AndroidUtilities.dp(10);
                center.addView(playAudBtn, pLp);
            }

            TextView openWithBtn = makeButton(context, "Open with (Choose App)", !isAud, v -> openDriveNodeWithChooser(context, node, fileName));
            openWithBtn.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(12), AndroidUtilities.dp(24), AndroidUtilities.dp(12));
            center.addView(openWithBtn, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

            scroll.addView(center);
            screen.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1.0f));
        }

        // Bottom Liquid Glass Actions Strip
        HorizontalScrollView actScroll = new HorizontalScrollView(context);
        actScroll.setHorizontalScrollBarEnabled(false);
        actScroll.setBackgroundColor(p.sidebarBg);
        LinearLayout actionRow = new LinearLayout(context);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        actionRow.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(12), AndroidUtilities.dp(14));
        if (hasInlinePreview) {
            actionRow.addView(makeButton(context, "Open with", true, v -> openDriveNodeWithChooser(context, node, fileName)));
        }
        actionRow.addView(makeButton(context, "Download", false, v -> downloadNodeToDevice(context, node)));
        actionRow.addView(makeButton(context, "Share", false, v -> {
            shareTargetNode = node;
            shareTargetEntry = null;
            overlayMode = OverlayMode.SHARE;
            renderOverlay();
        }));
        if (openedFilePillar == NanoCloudProtocol.StoragePillar.DRIVE) {
            actionRow.addView(makeButton(context, "Rename", false, v -> promptRenameDriveItem(context, node)));
        }
        actionRow.addView(makeDangerButton(context, "Trash", v -> {
            softDeleteNode(context, store, openedFilePillar, node);
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        }));
        actScroll.addView(actionRow);
        screen.addView(actScroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        overlayLayer.addView(screen, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private void renderInlinePdfViewer(Context context, FrameLayout host, File pdfFile, Palette p) {
        try {
            closeActivePdfRenderer();
            activePdfPfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
            activePdfRenderer = new PdfRenderer(activePdfPfd);
            final int totalPages = activePdfRenderer.getPageCount();
            if (totalPages <= 0) {
                return;
            }
            host.removeAllViews();
            LinearLayout wrap = new LinearLayout(context);
            wrap.setOrientation(LinearLayout.VERTICAL);

            final ImageView pageImg = new ImageView(context);
            pageImg.setScaleType(ImageView.ScaleType.FIT_CENTER);
            pageImg.setBackgroundColor(0xFFFFFFFF);
            wrap.addView(pageImg, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1.0f));

            LinearLayout pager = new LinearLayout(context);
            pager.setOrientation(LinearLayout.HORIZONTAL);
            pager.setGravity(Gravity.CENTER);
            pager.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(8), AndroidUtilities.dp(12), AndroidUtilities.dp(8));
            pager.setBackgroundColor(p.sidebarBg);

            final int[] curPage = {0};
            final TextView pageLbl = new TextView(context);
            pageLbl.setTextColor(p.text);
            pageLbl.setTypeface(Typeface.DEFAULT_BOLD);
            pageLbl.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            pageLbl.setPadding(AndroidUtilities.dp(14), 0, AndroidUtilities.dp(14), 0);

            final Runnable showPage = () -> {
                if (activePdfRenderer == null) return;
                PdfRenderer.Page page = null;
                try {
                    page = activePdfRenderer.openPage(curPage[0]);
                    int w = Math.max(720, Math.min(1440, context.getResources().getDisplayMetrics().widthPixels));
                    int h = Math.max(1, (int) ((long) w * page.getHeight() / Math.max(1, page.getWidth())));
                    Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(0xFFFFFFFF);
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    pageImg.setImageBitmap(bmp);
                    pageLbl.setText("Page " + (curPage[0] + 1) + " / " + totalPages);
                } catch (Exception ignored) {
                } finally {
                    if (page != null) {
                        try {
                            page.close();
                        } catch (Exception ignored) {
                        }
                    }
                }
            };

            pager.addView(makeChipBtn(context, "Prev", false, v -> {
                if (curPage[0] > 0) {
                    curPage[0]--;
                    showPage.run();
                }
            }));
            pager.addView(pageLbl);
            pager.addView(makeChipBtn(context, "Next", false, v -> {
                if (curPage[0] < totalPages - 1) {
                    curPage[0]++;
                    showPage.run();
                }
            }));
            wrap.addView(pager, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            host.addView(wrap, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            showPage.run();
        } catch (Exception ignored) {
        }
    }

    private static String readTextHead(File file, int maxBytes) {
        try (InputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[Math.min(maxBytes, (int) Math.max(1L, Math.min(file.length(), maxBytes)))];
            int total = 0;
            while (total < buf.length) {
                int n = in.read(buf, total, buf.length - total);
                if (n <= 0) break;
                total += n;
            }
            String s = new String(buf, 0, total, java.nio.charset.StandardCharsets.UTF_8);
            if (file.length() > maxBytes) {
                s += "\n\n... (preview truncated; tap Download for full file)";
            }
            return s;
        } catch (Exception e) {
            return "Unable to read file: " + e.getMessage();
        }
    }

    private static TextView makeCenteredHint(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(0xFFB6D8E2);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(12), AndroidUtilities.dp(24), AndroidUtilities.dp(12));
        return tv;
    }

    private void openDriveNodeWithChooser(Context context, NanoCloudIndexStore.IndexNode node, String fileName) {
        if (node.parts.isEmpty() || node.parts.get(0).msgId <= 0) {
            Toast.makeText(context, "Wait for cloud upload to confirm.", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(context, "Preparing " + fileName + " for Open with...", Toast.LENGTH_SHORT).show();
        File staged = new File(context.getFilesDir(), "cache/nanocloud_open/" + fileName);
        NanoCloudBridge.downloadNodeParts(context, currentAccount, node, staged, (ok, localFile) -> {
            if (!ok || localFile == null || !localFile.exists()) {
                Toast.makeText(context, "Download failed", Toast.LENGTH_SHORT).show();
                return;
            }
            openLocalFileWithChooser(context, localFile, fileName, guessMimeFromName(fileName));
        });
    }

    private void openLocalFileWithChooser(Context context, File file, String displayName, String mime) {
        try {
            File stageDir = new File(context.getFilesDir(), "cache/nanocloud_open");
            if (!stageDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                stageDir.mkdirs();
            }
            File target = new File(stageDir, displayName.replace('/', '_'));
            if (!file.getCanonicalPath().equals(target.getCanonicalPath())) {
                try (InputStream in = new FileInputStream(file); OutputStream out = new FileOutputStream(target)) {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
            }
            Uri uri = FileProvider.getUriForFile(context, ApplicationLoader.getApplicationId() + ".provider", target);
            launchOpenWithUri(context, uri, displayName, mime);
        } catch (Exception e) {
            Toast.makeText(context, "Open failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void launchOpenWithUri(Context context, Uri uri, String displayName, String mime) {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(uri, (mime != null && !mime.isEmpty()) ? mime : "*/*");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(view, "Open " + displayName + " with");
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (Exception ignored) {
            Toast.makeText(context, "No installed app can open " + displayName, Toast.LENGTH_SHORT).show();
        }
    }

    // -------------------------------------------------------------------------
    // Overlays Router: Photo Viewer, Drive File Screen, Account Sheet, Trash, Share
    // -------------------------------------------------------------------------
    private void renderOverlay() {
        releaseActiveVideoPlayer();
        closeActivePdfRenderer();
        if (overlayLayer == null || getParentActivity() == null) return;
        overlayLayer.removeAllViews();
        if (overlayMode == OverlayMode.NONE) {
            overlayLayer.setVisibility(View.GONE);
            return;
        }
        overlayLayer.setVisibility(View.VISIBLE);
        Context context = getParentActivity();
        if (overlayMode == OverlayMode.PHOTO_VIEWER) {
            renderFullScreenPhotoViewer(context);
        } else if (overlayMode == OverlayMode.DRIVE_FILE) {
            renderDriveFileScreenOverlay(context);
        } else if (overlayMode == OverlayMode.ACCOUNT_SHEET) {
            renderAccountSheetOverlay(context);
        } else if (overlayMode == OverlayMode.TRASH) {
            renderTrashOverlay(context);
        } else if (overlayMode == OverlayMode.SHARE) {
            renderShareOverlay(context);
        } else if (overlayMode == OverlayMode.TRANSFERS) {
            renderTransfersOverlay(context);
        }
    }

    private void renderAccountSheetOverlay(Context context) {
        Palette p = pal();
        FrameLayout backdrop = new FrameLayout(context);
        backdrop.setBackgroundColor(0x88000000);
        backdrop.setOnClickListener(v -> {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        });

        LinearLayout sheet = new LinearLayout(context);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(18), AndroidUtilities.dp(18), AndroidUtilities.dp(18));
        GradientDrawable sBg = new GradientDrawable();
        sBg.setCornerRadius(AndroidUtilities.dp(24));
        sBg.setColor(p.surface);
        sheet.setBackground(sBg);
        sheet.setClickable(true);

        // Top account profile row
        LinearLayout prof = new LinearLayout(context);
        prof.setOrientation(LinearLayout.HORIZONTAL);
        prof.setGravity(Gravity.CENTER_VERTICAL);
        prof.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(12), AndroidUtilities.dp(12), AndroidUtilities.dp(12));
        GradientDrawable profBg = new GradientDrawable();
        profBg.setCornerRadius(AndroidUtilities.dp(16));
        profBg.setColor(p.sidebarBg);
        prof.setBackground(profBg);

        String userName = NanoCloudBridge.getCurrentUserDisplayName(currentAccount);
        String userHandle = NanoCloudBridge.getCurrentUserHandle(currentAccount);
        TextView av = new TextView(context);
        av.setText(userName != null && !userName.isEmpty() ? userName.substring(0, 1).toUpperCase(Locale.US) : "N");
        av.setGravity(Gravity.CENTER);
        av.setTypeface(Typeface.DEFAULT_BOLD);
        av.setTextColor(p.accentOnPrimary);
        av.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        GradientDrawable avBg = new GradientDrawable();
        avBg.setShape(GradientDrawable.OVAL);
        avBg.setColor(p.accent);
        av.setBackground(avBg);
        LinearLayout.LayoutParams aLp = LayoutHelper.createLinear(44, 44);
        aLp.rightMargin = AndroidUtilities.dp(12);
        prof.addView(av, aLp);

        LinearLayout uTxt = new LinearLayout(context);
        uTxt.setOrientation(LinearLayout.VERTICAL);
        TextView uName = new TextView(context);
        uName.setText(userName != null ? userName : "NanoCloud User");
        uName.setTypeface(Typeface.DEFAULT_BOLD);
        uName.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        uName.setTextColor(p.text);
        uTxt.addView(uName);
        TextView uSub = new TextView(context);
        uSub.setText((userHandle != null ? userHandle : "Personal Account") + " | Unlimited Cloud");
        uSub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        uSub.setTextColor(p.textSub);
        uTxt.addView(uSub);
        prof.addView(uTxt, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        ImageView closeX = new ImageView(context);
        closeX.setImageResource(R.drawable.nc_ic_close);
        closeX.setColorFilter(p.textSub, PorterDuff.Mode.SRC_IN);
        closeX.setPadding(AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(6));
        closeX.setOnClickListener(v -> {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        });
        prof.addView(closeX, LayoutHelper.createLinear(32, 32));
        sheet.addView(prof);

        int pending = countPendingLocalPhotos();
        boolean remoteVerified = NanoCloudBackupService.isRemoteSyncVerified(context, currentAccount);
        TextView backupStat = new TextView(context);
        backupStat.setText(pending == 0
                ? (remoteVerified ? "Backup complete | Remote index verified" : "Checking remote cloud index...")
                : pending + " device photos/videos waiting to back up");
        backupStat.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        backupStat.setTypeface(Typeface.DEFAULT_BOLD);
        backupStat.setTextColor(pending == 0 ? p.green : p.amber);
        backupStat.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(12), AndroidUtilities.dp(10));
        GradientDrawable bsBg = new GradientDrawable();
        bsBg.setCornerRadius(AndroidUtilities.dp(12));
        bsBg.setColor(pending == 0 ? p.greenSoft : p.amberSoft);
        backupStat.setBackground(bsBg);
        LinearLayout.LayoutParams bsLp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
        bsLp.topMargin = AndroidUtilities.dp(10);
        bsLp.bottomMargin = AndroidUtilities.dp(10);
        sheet.addView(backupStat, bsLp);

        // Settings switches & actions inside Google Account Sheet
        sheet.addView(makeSheetActionRow(context, "Appearance",
                darkTheme ? "Dark Mode" : "Light Mode",
                darkTheme ? "Switch Light" : "Switch Dark",
                v -> toggleThemePref(context)));

        sheet.addView(makeSheetActionRow(context, "WhatsApp & Chat Media",
                hideMessagingMedia ? "Hidden from main timeline" : "Shown in main timeline",
                hideMessagingMedia ? "On" : "Off",
                v -> saveHideMessagingPref(context, !hideMessagingMedia)));

        sheet.addView(makeSheetActionRow(context, "Media Library Permission",
                hasMediaPermission ? "Granted" : "Required to scan camera & audio",
                hasMediaPermission ? "Rescan" : "Allow",
                v -> {
                    if (hasMediaPermission) scanDeviceMediaAsync(context);
                    else requestMediaPermissions();
                }));

        sheet.addView(makeSheetActionRow(context, "Background Sync Battery",
                "Allow reliable background uploads",
                "Configure",
                v -> requestIgnoreBatteryOptimization(context)));

        boolean autoBackupOn = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(NanoCloudBackupService.PREF_AUTO_BACKUP_ENABLED, false);
        boolean wifiOnly = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(NanoCloudBackupService.PREF_WIFI_ONLY, false);

        sheet.addView(makeSheetActionRow(context, "Background Auto-Backup",
                autoBackupOn ? "Kill-proof JobScheduler + SQLite queue active" : "Manual backup only",
                autoBackupOn ? "On" : "Turn On",
                v -> {
                    if (autoBackupOn) {
                        NanoCloudBackupService.stopAutoBackup(context);
                    } else {
                        if (!checkMediaPermissions(context)) {
                            requestMediaPermissions();
                            return;
                        }
                        NanoCloudBackupService.startAutoBackup(context, currentAccount);
                    }
                    renderOverlay();
                }));

        sheet.addView(makeSheetActionRow(context, "Wi-Fi Only Backup",
                wifiOnly ? "Uploads wait for Wi-Fi connection" : "Uploads allowed on mobile data & Wi-Fi",
                wifiOnly ? "On" : "Off",
                v -> {
                    NanoCloudBackupService.updateWifiConstraint(context, !wifiOnly);
                    renderOverlay();
                }));

        sheet.addView(makeSheetActionRow(context, "Transfers & Upload Queue",
                NanoCloudBackupService.getSnapshot(context, currentAccount).size() + " recent job(s)",
                "Open Queue",
                v -> {
                    overlayMode = OverlayMode.TRANSFERS;
                    renderOverlay();
                }));

        sheet.addView(makeSheetActionRow(context, "Trash (#deleted)",
                "Recover soft-deleted cloud files",
                "Open Trash",
                v -> {
                    overlayMode = OverlayMode.TRASH;
                    renderOverlay();
                }));

        sheet.addView(makeSheetActionRow(context, "Cloud 3-Map Index",
                "Sync Photos, Drive & My PC indexes",
                syncInProgress ? "Syncing..." : "Sync Now",
                v -> {
                    pullRemoteMaps(context, true);
                    overlayMode = OverlayMode.NONE;
                    renderOverlay();
                }));

        LinearLayout footer = new LinearLayout(context);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(0, AndroidUtilities.dp(12), 0, 0);
        if (pending > 0) {
            footer.addView(makeButton(context, "Back Up All", true, v -> {
                backupAllPendingPhotos(context);
                overlayMode = OverlayMode.NONE;
                renderOverlay();
            }), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
            footer.addView(new View(context), LayoutHelper.createLinear(8, 1));
        }
        footer.addView(makeDangerButton(context, "Sign Out", v -> promptLogout(context)),
                LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        sheet.addView(footer);

        ScrollView scroll = new ScrollView(context);
        scroll.addView(sheet);
        int statusPx = AndroidUtilities.statusBarHeight > 0 ? AndroidUtilities.statusBarHeight : AndroidUtilities.dp(24);
        backdrop.addView(scroll, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL, 16, Math.round(statusPx / AndroidUtilities.density) + 12, 16, 24));
        overlayLayer.addView(backdrop, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private LinearLayout makeSheetActionRow(
            Context context,
            String title,
            String subtitle,
            String btnLabel,
            View.OnClickListener onAction
    ) {
        Palette p = pal();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(AndroidUtilities.dp(4), AndroidUtilities.dp(9), AndroidUtilities.dp(4), AndroidUtilities.dp(9));

        LinearLayout txt = new LinearLayout(context);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(context);
        t.setText(title);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        t.setTextColor(p.text);
        txt.addView(t);
        TextView s = new TextView(context);
        s.setText(subtitle);
        s.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        s.setTextColor(p.textSub);
        txt.addView(s);
        row.addView(txt, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        TextView btn = makeChipBtn(context, btnLabel, false, onAction);
        row.addView(btn);
        return row;
    }

    private void renderTransfersOverlay(Context context) {
        Palette p = pal();
        LinearLayout page = new LinearLayout(context);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(p.appBg);
        page.setClickable(true);

        int statusPx = AndroidUtilities.statusBarHeight > 0 ? AndroidUtilities.statusBarHeight : AndroidUtilities.dp(24);
        page.addView(new View(context), new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, statusPx));

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(10), AndroidUtilities.dp(14), AndroidUtilities.dp(10));
        top.addView(makeChipBtn(context, "Back", false, v -> {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        }));
        TextView t = makeSectionTitle(context, "  Transfers Queue");
        t.setPadding(AndroidUtilities.dp(8), 0, 0, 0);
        top.addView(t, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        top.addView(makeChipBtn(context, NanoCloudBackupService.isPaused() ? "Resume" : "Pause", false, v -> {
            if (NanoCloudBackupService.isPaused()) NanoCloudBackupService.resumeQueue();
            else NanoCloudBackupService.pauseQueue();
            renderOverlay();
        }));
        page.addView(top);

        LinearLayout actions = new LinearLayout(context);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(AndroidUtilities.dp(14), 0, AndroidUtilities.dp(14), AndroidUtilities.dp(10));
        actions.addView(makeButton(context, "Scan & Back Up Now", true, v -> {
            NanoCloudBackupService.triggerManualScan(context, currentAccount);
            Toast.makeText(context, "Background scan started", Toast.LENGTH_SHORT).show();
            renderOverlay();
        }));
        actions.addView(makeButton(context, "Clear Done", false, v -> {
            NanoCloudBackupService.clearCompleted(context, currentAccount);
            renderOverlay();
        }));
        actions.addView(makeButton(context, "Refresh", false, v -> renderOverlay()));
        page.addView(actions);

        ScrollView scroll = new ScrollView(context);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(4), AndroidUtilities.dp(14), AndroidUtilities.dp(24));

        List<NanoCloudBackupService.TransferItem> items = NanoCloudBackupService.getSnapshot(context, currentAccount);
        if (items.isEmpty()) {
            list.addView(makeEmptyNote(context,
                    "No queued transfers yet. Enable Background Auto-Backup in Account settings or tap 'Scan & Back Up Now'."));
        } else {
            for (NanoCloudBackupService.TransferItem it : items) {
                boolean done = "Uploaded".equals(it.status) || "Skipped (duplicate)".equals(it.status);
                boolean failed = "Failed".equals(it.status);
                String badge = done ? "OK" : (failed ? "ERR" : "UP");
                int bgColor = done ? p.greenSoft : (failed ? p.redSoft : p.accentSoft);
                int txtColor = done ? p.green : (failed ? p.red : p.accentText);
                String sub = it.pillar + " | " + formatBytes(it.size) + " | " + it.status
                        + (it.retries > 0 ? (" (retry " + it.retries + ")") : "");
                list.addView(makeExplorerRow(context, badge, bgColor, txtColor, it.name, sub, null, null));
            }
        }
        scroll.addView(list);
        page.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1.0f));
        overlayLayer.addView(page, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private void renderTrashOverlay(Context context) {
        Palette p = pal();
        LinearLayout page = new LinearLayout(context);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(p.appBg);
        page.setClickable(true);

        int statusPx = AndroidUtilities.statusBarHeight > 0 ? AndroidUtilities.statusBarHeight : AndroidUtilities.dp(24);
        page.addView(new View(context), new LinearLayout.LayoutParams(LayoutHelper.MATCH_PARENT, statusPx));

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(10), AndroidUtilities.dp(14), AndroidUtilities.dp(10));
        top.addView(makeChipBtn(context, "Back", false, v -> {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        }));
        TextView t = makeSectionTitle(context, "  Trash (#deleted)");
        t.setPadding(AndroidUtilities.dp(8), 0, 0, 0);
        top.addView(t, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        page.addView(top);

        ScrollView scroll = new ScrollView(context);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(4), AndroidUtilities.dp(14), AndroidUtilities.dp(24));

        int total = 0;
        total += renderRecycleSection(context, list, "Photos & Audio", photosStore, NanoCloudProtocol.StoragePillar.PHOTOS, p);
        total += renderRecycleSection(context, list, "My Drive", driveStore, NanoCloudProtocol.StoragePillar.DRIVE, p);
        total += renderRecycleSection(context, list, "My PC", fullPcStore, NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP, p);
        if (total == 0) {
            list.addView(makeEmptyNote(context, "Trash is empty. Deleted items can be restored anytime because cloud storage is unlimited."));
        }
        scroll.addView(list);
        page.addView(scroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1.0f));
        overlayLayer.addView(page, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private int renderRecycleSection(
            Context context,
            LinearLayout list,
            String sectionTitle,
            NanoCloudIndexStore store,
            NanoCloudProtocol.StoragePillar pillar,
            Palette p
    ) {
        List<NanoCloudIndexStore.IndexNode> items = store.listRecycleBin();
        if (items.isEmpty()) return 0;
        list.addView(makeSectionTitle(context, sectionTitle + " (" + items.size() + ")"));
        for (NanoCloudIndexStore.IndexNode item : items) {
            String key = NanoCloudIndexStore.recycleKeyFor(item);
            String label = NanoCloudIndexStore.baseOf(item.path) + " (" + formatBytes(item.size) + ")";
            list.addView(makeExplorerRow(
                    context, "DEL", p.redSoft, p.red,
                    label, "Original: " + item.path,
                    v -> {
                        String restored = store.restore(key, true);
                        if (restored != null && !restored.isEmpty()) {
                            store.saveToDiskAtomic();
                            syncDeletedStateCaption(item, pillar, false);
                            scheduleMapSync(pillar);
                            Toast.makeText(context, "Restored " + NanoCloudIndexStore.baseOf(item.path), Toast.LENGTH_SHORT).show();
                            renderOverlay();
                            renderTabContent(activeTab);
                        }
                    },
                    v -> {
                        String restored = store.restore(key, false);
                        if (restored != null && !restored.isEmpty()) {
                            store.saveToDiskAtomic();
                            syncDeletedStateCaption(item, pillar, false);
                            scheduleMapSync(pillar);
                            renderOverlay();
                            renderTabContent(activeTab);
                        }
                    }));
        }
        return items.size();
    }

    private void renderShareOverlay(Context context) {
        Palette p = pal();
        FrameLayout backdrop = new FrameLayout(context);
        backdrop.setBackgroundColor(0x88000000);
        backdrop.setOnClickListener(v -> {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        });

        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(20), AndroidUtilities.dp(20), AndroidUtilities.dp(20));
        GradientDrawable cBg = new GradientDrawable();
        cBg.setCornerRadius(AndroidUtilities.dp(24));
        cBg.setColor(p.surface);
        card.setBackground(cBg);
        card.setClickable(true);

        final NanoCloudIndexStore.IndexNode node = shareTargetNode;
        final String fileName = node != null
                ? NanoCloudIndexStore.baseOf(node.path)
                : (shareTargetEntry != null ? shareTargetEntry.displayName : "File");

        TextView title = new TextView(context);
        title.setText("Share: " + fileName);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        title.setTextColor(p.text);
        card.addView(title);

        TextView subtitle = new TextView(context);
        subtitle.setText("Send to another account instantly or share via any installed app.");
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        subtitle.setTextColor(p.textSub);
        subtitle.setPadding(0, AndroidUtilities.dp(4), 0, AndroidUtilities.dp(14));
        card.addView(subtitle);

        if (node != null && !node.parts.isEmpty() && node.parts.get(0).msgId > 0) {
            TextView lbl = new TextView(context);
            lbl.setText("Instant Cloud Transfer (@username or +phone)");
            lbl.setTypeface(Typeface.DEFAULT_BOLD);
            lbl.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            lbl.setTextColor(p.accentText);
            card.addView(lbl);

            EditText input = new EditText(context);
            input.setHint("@username or +8801...");
            input.setTextColor(p.text);
            input.setHintTextColor(p.textMuted);
            card.addView(input);

            CheckBox stripCheck = new CheckBox(context);
            stripCheck.setText("Send cleanly without cloud metadata tags");
            stripCheck.setTextColor(p.textSub);
            card.addView(stripCheck);

            TextView fwdBtn = makeButton(context, "Send Instant Cloud Transfer", true, v -> {
                if (node.parts.size() > 1) {
                    Toast.makeText(context, "Files > 1.9 GB use Download & Share to reassemble chunks.", Toast.LENGTH_LONG).show();
                    return;
                }
                String recipient = input.getText().toString().trim();
                if (recipient.isEmpty()) {
                    Toast.makeText(context, "Enter @username or phone number", Toast.LENGTH_SHORT).show();
                    return;
                }
                NanoCloudBridge.forwardSavedMessageToRecipient(
                        currentAccount, node.parts.get(0).msgId, recipient, stripCheck.isChecked(),
                        (ok, info) -> {
                            Toast.makeText(context, info, Toast.LENGTH_LONG).show();
                            if (ok) {
                                overlayMode = OverlayMode.NONE;
                                renderOverlay();
                            }
                        });
            });
            LinearLayout.LayoutParams fLp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
            fLp.topMargin = AndroidUtilities.dp(8);
            fLp.bottomMargin = AndroidUtilities.dp(10);
            card.addView(fwdBtn, fLp);
        }

        TextView osBtn = makeButton(context, "Download & Share via Apps", false, v -> {
            if (node != null && !node.parts.isEmpty() && node.parts.get(0).msgId > 0) {
                Toast.makeText(context, "Downloading for OS Share...", Toast.LENGTH_SHORT).show();
                File shareStage = new File(context.getFilesDir(), "cache/nanocloud_share/" + fileName);
                NanoCloudBridge.downloadNodeParts(context, currentAccount, node, shareStage, (ok, localFile) -> {
                    if (!ok || localFile == null) {
                        Toast.makeText(context, "Could not prepare file to share", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    NanoCloudBridge.shareLocalFileViaOs(context, localFile, fileName, guessMimeFromName(fileName));
                });
            } else if (shareTargetEntry != null) {
                shareGalleryEntryViaOs(context, shareTargetEntry);
            }
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        });
        LinearLayout.LayoutParams osLp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
        osLp.bottomMargin = AndroidUtilities.dp(8);
        card.addView(osBtn, osLp);

        TextView cancel = makeButton(context, "Cancel", false, v -> {
            overlayMode = OverlayMode.NONE;
            renderOverlay();
        });
        card.addView(cancel, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        backdrop.addView(card, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                Gravity.CENTER, 20, 20, 20, 20));
        overlayLayer.addView(backdrop, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    // -------------------------------------------------------------------------
    // Upload, Backup, Download, Rename, Soft-Delete & Account Actions
    // -------------------------------------------------------------------------
    private int countPendingLocalPhotos() {
        int c = 0;
        for (GalleryEntry e : buildUnifiedMediaEntries(false, "")) {
            if (e.state == BackupState.NOT_BACKED_UP) c++;
        }
        return c;
    }

    private void backupAllPendingPhotos(Context context) {
        int queued = 0;
        for (GalleryEntry e : buildUnifiedMediaEntries(false, "")) {
            if (e.state == BackupState.NOT_BACKED_UP && e.localUri != null && !(hideMessagingMedia && isMessagingEntry(e))) {
                backupLocalEntryNow(context, e);
                queued++;
                if (queued >= 25) break;
            }
        }
        Toast.makeText(context, queued > 0 ? ("Backing up " + queued + " items...") : "All visible items already backed up.", Toast.LENGTH_SHORT).show();
    }

    private void backupLocalEntryNow(Context context, GalleryEntry entry) {
        if (entry.localUri == null) return;
        long serial = ++serialCounter;
        String deviceId = NanoCloudBridge.getDeviceId(currentAccount);
        String folder = (entry.folderName != null && !entry.folderName.isEmpty())
                ? entry.folderName
                : (entry.isAudio ? "Audio" : "Camera");
        String virtualPath = NanoCloudIndexStore.normalizePath("/" + folder + "/" + entry.displayName);
        String cat = entry.isAudio ? "a" : "g";
        String[] cidHolder = new String[1];

        int parts = NanoCloudBridge.uploadFileOrChunks(
                context, currentAccount, null, entry.localUri, entry.displayName, entry.size,
                deviceId, serial, cat, entry.mtime > 0 ? entry.mtime : System.currentTimeMillis(),
                null, NanoCloudProtocol.StoragePillar.PHOTOS, false, !entry.isAudio, entry.mimeType, cidHolder);
        if (parts > 0) {
            NanoCloudIndexStore.IndexNode node = new NanoCloudIndexStore.IndexNode();
            node.path = virtualPath;
            node.origPath = entry.localUri.toString();
            node.deviceId = deviceId;
            node.serial = serial;
            node.category = cat;
            node.size = entry.size;
            node.mtime = entry.mtime > 0 ? entry.mtime : System.currentTimeMillis();
            node.chunkGroupId = cidHolder[0] != null ? cidHolder[0] : "";
            photosStore.putFile(node);
            photosStore.saveToDiskAtomic();
            refreshAvatarBadge();
            renderTabContent(activeTab);
            Toast.makeText(context, "Backing up: " + entry.displayName, Toast.LENGTH_SHORT).show();
        }
    }

    private void showGalleryEntryMenu(Context context, GalleryEntry entry, int tabToRefresh) {
        List<String> actions = new ArrayList<>();
        if (entry.isAudio) actions.add("Play in Audio Bar");
        else actions.add("Open Full-Screen");
        actions.add("Open with...");
        if (entry.state == BackupState.NOT_BACKED_UP && entry.localUri != null) {
            actions.add("Back Up to Cloud Now");
        }
        if (entry.cloudNode != null && !entry.cloudNode.parts.isEmpty() && entry.cloudNode.parts.get(0).msgId > 0) {
            actions.add("Save to Device");
            actions.add("Share (Transfer / Apps)");
            actions.add("Move to Trash");
        } else {
            actions.add("Share");
        }

        new AlertDialog.Builder(context)
                .setTitle(entry.displayName)
                .setItems(actions.toArray(new String[0]), (d, which) -> {
                    String act = actions.get(which);
                    if ("Play in Audio Bar".equals(act)) playAudioDirect(context, entry);
                    else if ("Open Full-Screen".equals(act)) openPhotoViewer(Collections.singletonList(entry), 0);
                    else if ("Open with...".equals(act)) openGalleryEntryExternally(context, entry);
                    else if ("Back Up to Cloud Now".equals(act)) backupLocalEntryNow(context, entry);
                    else if ("Save to Device".equals(act)) saveGalleryEntryToDeviceGallery(context, entry);
                    else if ("Share (Transfer / Apps)".equals(act)) {
                        shareTargetNode = entry.cloudNode;
                        shareTargetEntry = null;
                        overlayMode = OverlayMode.SHARE;
                        renderOverlay();
                    } else if ("Share".equals(act)) shareGalleryEntryViaOs(context, entry);
                    else if ("Move to Trash".equals(act)) {
                        softDeleteNode(context, photosStore, NanoCloudProtocol.StoragePillar.PHOTOS, entry.cloudNode);
                        renderTabContent(tabToRefresh);
                    }
                })
                .show();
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
            return;
        }
        if (entry.cloudNode == null) return;
        File shareStage = new File(context.getFilesDir(), "cache/nanocloud_share/" + entry.displayName);
        NanoCloudBridge.downloadNodeParts(context, currentAccount, entry.cloudNode, shareStage, (ok, localFile) -> {
            if (!ok || localFile == null) {
                Toast.makeText(context, "Could not prepare file to share", Toast.LENGTH_SHORT).show();
                return;
            }
            NanoCloudBridge.shareLocalFileViaOs(context, localFile, entry.displayName, entry.mimeType);
        });
    }

    private void showItemActionsMenu(
            Context context,
            NanoCloudIndexStore store,
            NanoCloudProtocol.StoragePillar pillar,
            NanoCloudIndexStore.IndexNode node,
            boolean isDrive
    ) {
        String name = NanoCloudIndexStore.baseOf(node.path);
        if (node.isDir()) {
            new AlertDialog.Builder(context)
                    .setTitle(name)
                    .setItems(new String[]{"Open Folder", "Move to Trash"}, (d, which) -> {
                        if (which == 0) {
                            if (isDrive) currentDriveDir = node.path;
                            else currentPcDir = node.path;
                            renderTabContent(isDrive ? TAB_DRIVE : TAB_PC_FILES);
                        } else {
                            softDeleteNode(context, store, pillar, node);
                        }
                    }).show();
            return;
        }
        List<String> opts = new ArrayList<>();
        opts.add("Open File Screen");
        opts.add("Open with...");
        opts.add("Download to Downloads/NanoCloud");
        opts.add("Share");
        if (isDrive) opts.add("Rename");
        opts.add("Move to Trash");

        new AlertDialog.Builder(context)
                .setTitle(name)
                .setItems(opts.toArray(new String[0]), (d, which) -> {
                    String act = opts.get(which);
                    if ("Open File Screen".equals(act)) openDriveOrPcFileScreen(node, pillar);
                    else if ("Open with...".equals(act)) openDriveNodeWithChooser(context, node, name);
                    else if ("Download to Downloads/NanoCloud".equals(act)) downloadNodeToDevice(context, node);
                    else if ("Share".equals(act)) {
                        shareTargetNode = node;
                        shareTargetEntry = null;
                        overlayMode = OverlayMode.SHARE;
                        renderOverlay();
                    } else if ("Rename".equals(act)) promptRenameDriveItem(context, node);
                    else if ("Move to Trash".equals(act)) softDeleteNode(context, store, pillar, node);
                }).show();
    }

    private void promptRenameDriveItem(Context context, NanoCloudIndexStore.IndexNode node) {
        String oldName = NanoCloudIndexStore.baseOf(node.path);
        EditText input = new EditText(context);
        input.setText(oldName);
        new AlertDialog.Builder(context)
                .setTitle("Rename in My Drive")
                .setView(input)
                .setPositiveButton("Rename", (d, w) -> {
                    String nextName = input.getText().toString().trim();
                    if (nextName.isEmpty() || nextName.equals(oldName)) return;
                    String newPath = NanoCloudIndexStore.normalizePath(
                            NanoCloudIndexStore.parentOf(node.path) + "/" + nextName);
                    if (driveStore.move(node.path, newPath, false)) {
                        driveStore.saveToDiskAtomic();
                        NanoCloudIndexStore.IndexNode moved = driveStore.get(newPath);
                        if (moved != null) {
                            openedFileNode = moved;
                            syncDeletedStateCaption(moved, NanoCloudProtocol.StoragePillar.DRIVE, false);
                        }
                        scheduleMapSync(NanoCloudProtocol.StoragePillar.DRIVE);
                        renderTabContent(TAB_DRIVE);
                        if (overlayMode == OverlayMode.DRIVE_FILE) renderOverlay();
                        Toast.makeText(context, "Renamed to " + nextName, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(context, "Name already exists in this folder.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void promptLogout(Context context) {
        new AlertDialog.Builder(context)
                .setTitle("Sign Out of NanoCloud")
                .setMessage("Cloud files and maps stay safe in your account. Sign out on this device?")
                .setPositiveButton("Sign Out", (d, w) -> {
                    overlayMode = OverlayMode.NONE;
                    renderOverlay();
                    NanoCloudBridge.logoutAccount(currentAccount);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void softDeleteNode(
            Context context,
            NanoCloudIndexStore store,
            NanoCloudProtocol.StoragePillar pillar,
            NanoCloudIndexStore.IndexNode node
    ) {
        if (store.softDelete(node.path)) {
            store.saveToDiskAtomic();
            syncDeletedStateCaption(node, pillar, true);
            scheduleMapSync(pillar);
            refreshAvatarBadge();
            renderTabContent(activeTab);
            Toast.makeText(context, "Moved to Trash", Toast.LENGTH_SHORT).show();
        }
    }

    private void syncDeletedStateCaption(
            NanoCloudIndexStore.IndexNode node,
            NanoCloudProtocol.StoragePillar pillar,
            boolean deleted
    ) {
        if (node == null || node.parts.isEmpty()) return;
        boolean includePhotos = "g".equals(node.category) || pillar == NanoCloudProtocol.StoragePillar.PHOTOS;
        String orig = node.origPath != null ? node.origPath : node.path;
        String drivePath = pillar == NanoCloudProtocol.StoragePillar.DRIVE ? node.path : "";
        for (int i = 0; i < node.parts.size(); i++) {
            NanoCloudIndexStore.FilePart part = node.parts.get(i);
            if (part.msgId <= 0) continue;
            String caption = NanoCloudProtocol.buildFileCaption(
                    node.deviceId, node.serial, node.category, node.mtime, orig, drivePath,
                    node.parts.size() > 1 ? (i + 1) : 0,
                    node.parts.size() > 1 ? node.parts.size() : 0,
                    node.chunkGroupId, pillar, node.isAutoSync, includePhotos, deleted);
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
                MediaScannerConnection.scanFile(context, new String[]{localFile.getAbsolutePath()}, null, null);
                Toast.makeText(context, "Saved to " + localFile.getAbsolutePath(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void promptCreateFolder(Context context) {
        EditText input = new EditText(context);
        input.setHint("Folder name");
        new AlertDialog.Builder(context)
                .setTitle("New Folder in My Drive")
                .setView(input)
                .setPositiveButton("Create", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        String newPath = NanoCloudIndexStore.normalizePath(currentDriveDir + "/" + name);
                        driveStore.mkdirp(newPath, false);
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
        if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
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
            String folder = extractSourceFolder(uri, isAudio ? "Audio" : "Camera");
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
                Toast.makeText(context, "Uploading: " + fileName, Toast.LENGTH_SHORT).show();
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
                Toast.makeText(context, "Uploading to My Drive: " + fileName, Toast.LENGTH_SHORT).show();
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
            if (n.isDir() || isAudioNode(n) != audioOnly) continue;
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
            if (match == null) match = byNameSize.get(matchKey);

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
            cloudOnly.mimeType = guessMimeFromName(baseName);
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
        if (backupStatusFilter == BACKUP_FILTER_BACKED_UP) return "Backed Up";
        if (backupStatusFilter == BACKUP_FILTER_NOT_BACKED_UP) return "Not Backed Up";
        return "Filter";
    }

    private static String statusTextLabel(BackupState state) {
        if (state == BackupState.BACKED_UP) return "Backed Up";
        if (state == BackupState.BACKING_UP) return "Backing Up...";
        return "Not Backed Up";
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

    private static boolean isVideoName(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.US);
        return lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".mkv")
                || lower.endsWith(".avi") || lower.endsWith(".webm");
    }

    private static String guessMimeFromName(String name) {
        if (name == null) return "*/*";
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        if (lower.endsWith(".mp4") || lower.endsWith(".mov")) return "video/mp4";
        if (lower.endsWith(".mkv")) return "video/x-matroska";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".m4a")) return "audio/mp4";
        if (lower.endsWith(".wav")) return "audio/wav";
        if (lower.endsWith(".pdf")) return "application/pdf";
        if (lower.endsWith(".zip")) return "application/zip";
        if (lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".json")) return "text/plain";
        return "*/*";
    }

    private static String extractSourceFolder(Uri uri, String fallback) {
        if (uri == null) return fallback;
        String path = uri.getPath();
        if (path == null || path.isEmpty()) return fallback;
        int colon = path.lastIndexOf(':');
        if (colon >= 0 && colon + 1 < path.length()) path = path.substring(colon + 1);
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
        if (!"/".equals(parent)) return NanoCloudIndexStore.baseOf(parent);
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
                || l.contains("viber") || l.contains("imo") || l.contains("signal") || l.contains(".statuses");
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
            if (n.isDir()) collectRecursive(store, n.path, query, out);
        }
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

    private static int badgeColorForExt(String ext, Palette p) {
        if ("DIR".equals(ext)) return 0xFF5F6368;
        if ("PDF".equals(ext)) return 0xFFD93025;
        if ("FIG".equals(ext) || "PSD".equals(ext) || "SVG".equals(ext)) return 0xFF9333EA;
        if ("ZIP".equals(ext) || "RAR".equals(ext) || "ISO".equals(ext)) return 0xFFB06000;
        if ("XLS".equals(ext) || "XLSX".equals(ext) || "CSV".equals(ext)) return 0xFF188038;
        return p.accent;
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
    // Modern UI Helpers (Light/Dark Token Aware)
    // -------------------------------------------------------------------------
    private interface StringConsumer {
        void accept(String value);
    }

    private interface CardClickHandler {
        void onClick(String[] cardData);
    }

    private TextView makeSegBtn(Context context, String label, boolean active, View.OnClickListener onClick) {
        Palette p = pal();
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(active ? p.text : p.textSub);
        tv.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(6), AndroidUtilities.dp(14), AndroidUtilities.dp(6));
        if (active) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(AndroidUtilities.dp(18));
            bg.setColor(p.surface);
            tv.setBackground(bg);
        }
        tv.setOnClickListener(onClick);
        return tv;
    }

    private TextView makeChipBtn(Context context, String label, boolean primary, View.OnClickListener onClick) {
        Palette p = pal();
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextColor(primary ? p.accentOnPrimary : p.text);
        tv.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(7), AndroidUtilities.dp(12), AndroidUtilities.dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(18));
        bg.setColor(primary ? p.accent : p.surfaceSoft);
        if (!primary) bg.setStroke(AndroidUtilities.dp(1), p.border);
        tv.setBackground(bg);
        tv.setOnClickListener(onClick);
        return tv;
    }

    private TextView makeSectionTitle(Context context, String text) {
        Palette p = pal();
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        tv.setTextColor(p.text);
        tv.setPadding(0, AndroidUtilities.dp(6), 0, AndroidUtilities.dp(8));
        return tv;
    }

    private View makePermissionBanner(
            Context context,
            String title,
            String sub,
            String btnText,
            View.OnClickListener onClick
    ) {
        Palette p = pal();
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(12), AndroidUtilities.dp(14), AndroidUtilities.dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(14));
        bg.setColor(p.accentSoft);
        card.setBackground(bg);

        LinearLayout txt = new LinearLayout(context);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(context);
        t.setText(title);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        t.setTextColor(p.accentText);
        txt.addView(t);
        TextView s = new TextView(context);
        s.setText(sub);
        s.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        s.setTextColor(p.textSub);
        txt.addView(s);
        card.addView(txt, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        card.addView(makeChipBtn(context, btnText, true, onClick));

        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
        lp.leftMargin = AndroidUtilities.dp(14);
        lp.rightMargin = AndroidUtilities.dp(14);
        lp.bottomMargin = AndroidUtilities.dp(10);
        card.setLayoutParams(lp);
        return card;
    }

    private void renderTwoColumnFolderGrid(
            Context context,
            LinearLayout container,
            List<String[]> cards,
            CardClickHandler onClick
    ) {
        Palette p = pal();
        for (int i = 0; i < cards.size(); i += 2) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
            rlp.bottomMargin = AndroidUtilities.dp(8);
            row.setLayoutParams(rlp);

            for (int col = 0; col < 2; col++) {
                int idx = i + col;
                if (idx < cards.size()) {
                    final String[] item = cards.get(idx);
                    LinearLayout card = new LinearLayout(context);
                    card.setOrientation(LinearLayout.VERTICAL);
                    card.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(14), AndroidUtilities.dp(14), AndroidUtilities.dp(14));
                    GradientDrawable bg = new GradientDrawable();
                    bg.setCornerRadius(AndroidUtilities.dp(16));
                    bg.setColor(p.surface);
                    bg.setStroke(AndroidUtilities.dp(1), p.border);
                    card.setBackground(bg);

                    ImageView icon = new ImageView(context);
                    icon.setImageResource(R.drawable.nc_ic_folder);
                    icon.setColorFilter(p.accent, PorterDuff.Mode.SRC_IN);
                    card.addView(icon, LayoutHelper.createLinear(24, 24));

                    TextView title = new TextView(context);
                    title.setText(item[1]);
                    title.setTypeface(Typeface.DEFAULT_BOLD);
                    title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                    title.setTextColor(p.text);
                    title.setMaxLines(1);
                    title.setEllipsize(TextUtils.TruncateAt.END);
                    title.setPadding(0, AndroidUtilities.dp(8), 0, AndroidUtilities.dp(2));
                    card.addView(title);

                    TextView sub = new TextView(context);
                    sub.setText(item[2]);
                    sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
                    sub.setTextColor(p.textSub);
                    card.addView(sub);

                    card.setOnClickListener(v -> onClick.onClick(item));
                    LinearLayout.LayoutParams clp = LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f);
                    if (col == 0) clp.rightMargin = AndroidUtilities.dp(8);
                    card.setLayoutParams(clp);
                    row.addView(card);
                } else {
                    row.addView(new View(context), LayoutHelper.createLinear(0, 1, 1.0f));
                }
            }
            container.addView(row);
        }
    }

    private HorizontalScrollView makeBreadcrumbsRow(
            Context context,
            String rootLabel,
            String path,
            StringConsumer onNavigate
    ) {
        Palette p = pal();
        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(makeBreadcrumbChip(context, rootLabel, v -> onNavigate.accept("/")));

        String[] segments = path.split("/");
        StringBuilder accum = new StringBuilder();
        for (String seg : segments) {
            if (seg == null || seg.isEmpty()) continue;
            accum.append("/").append(seg);
            final String target = accum.toString();
            TextView sep = new TextView(context);
            sep.setText(" / ");
            sep.setTextColor(p.textMuted);
            row.addView(sep);
            row.addView(makeBreadcrumbChip(context, seg, v -> onNavigate.accept(target)));
        }
        hsv.addView(row);
        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT);
        lp.bottomMargin = AndroidUtilities.dp(10);
        hsv.setLayoutParams(lp);
        return hsv;
    }

    private TextView makeBreadcrumbChip(Context context, String text, View.OnClickListener onClick) {
        Palette p = pal();
        TextView chip = new TextView(context);
        chip.setText(text);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        chip.setTypeface(Typeface.DEFAULT_BOLD);
        chip.setTextColor(p.accentText);
        chip.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(5), AndroidUtilities.dp(10), AndroidUtilities.dp(5));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(14));
        bg.setColor(p.accentSoft);
        chip.setBackground(bg);
        chip.setOnClickListener(onClick);
        return chip;
    }

    private TextView makeButton(Context context, String label, boolean primary, View.OnClickListener onClick) {
        Palette p = pal();
        TextView btn = new TextView(context);
        btn.setText(label);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setTextColor(primary ? p.accentOnPrimary : p.text);
        btn.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(9), AndroidUtilities.dp(12), AndroidUtilities.dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(20));
        bg.setColor(primary ? p.accent : p.surfaceSoft);
        if (!primary) bg.setStroke(AndroidUtilities.dp(1), p.border);
        btn.setBackground(bg);
        btn.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
        lp.rightMargin = AndroidUtilities.dp(6);
        btn.setLayoutParams(lp);
        return btn;
    }

    private TextView makeDangerButton(Context context, String label, View.OnClickListener onClick) {
        Palette p = pal();
        TextView btn = makeButton(context, label, false, onClick);
        btn.setTextColor(p.red);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(20));
        bg.setColor(p.redSoft);
        btn.setBackground(bg);
        return btn;
    }

    private View makeEmptyNote(Context context, String text) {
        Palette p = pal();
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        tv.setTextColor(p.textSub);
        tv.setPadding(0, AndroidUtilities.dp(12), 0, AndroidUtilities.dp(12));
        return tv;
    }

    private LinearLayout makeExplorerRow(
            Context context,
            String badgeText,
            int badgeBgColor,
            int badgeTextColor,
            String title,
            String subtitle,
            View.OnClickListener onTap,
            View.OnClickListener onMenu
    ) {
        Palette p = pal();
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(8), AndroidUtilities.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(14));
        bg.setColor(p.surface);
        bg.setStroke(AndroidUtilities.dp(1), p.border);
        card.setBackground(bg);
        if (onTap != null) card.setOnClickListener(onTap);

        TextView badge = new TextView(context);
        badge.setText(badgeText);
        badge.setGravity(Gravity.CENTER);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 10);
        badge.setTextColor(badgeTextColor);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(AndroidUtilities.dp(10));
        badgeBg.setColor(badgeBgColor);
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
        t.setTextColor(p.text);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textCol.addView(t);

        TextView s = new TextView(context);
        s.setText(subtitle);
        s.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        s.setTextColor(p.textSub);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        textCol.addView(s);
        card.addView(textCol, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        if (onMenu != null) {
            ImageView menuBtn = new ImageView(context);
            menuBtn.setImageResource(R.drawable.nc_ic_more);
            menuBtn.setColorFilter(p.textSub, PorterDuff.Mode.SRC_IN);
            menuBtn.setPadding(AndroidUtilities.dp(7), AndroidUtilities.dp(7), AndroidUtilities.dp(7), AndroidUtilities.dp(7));
            menuBtn.setOnClickListener(onMenu);
            card.addView(menuBtn, LayoutHelper.createLinear(34, 34));
        }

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
