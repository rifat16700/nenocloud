package org.telegram.nanocloud;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.MediaStore;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Background Auto-Backup foreground service (FOREGROUND_SERVICE_TYPE_DATA_SYNC)
 * modeled on thecloud's StreamingService and CloudGallery's PeriodicPhotoBackupWorker.
 * Watches MediaStore via ContentObserver, respects Wi-Fi-only and hidden chat folder
 * settings, deduplicates against photosStore, retries with exponential backoff
 * (5s -> 15s -> 45s), and exposes a live thread-safe Transfers Queue to the UI.
 */
public class NanoCloudBackupService extends Service {

    public static final String PREFS_NAME = "nanocloud_prefs";
    public static final String PREF_AUTO_BACKUP_ENABLED = "auto_backup_enabled";
    public static final String PREF_WIFI_ONLY = "auto_backup_wifi_only";
    private static final String PREF_HIDE_MESSAGING = "hide_messaging_media";
    private static final String PREF_PINNED_AUDIO_FOLDERS = "pinned_audio_folders";

    private static final String ACTION_START = "org.telegram.nanocloud.BACKUP_START";
    private static final String ACTION_STOP = "org.telegram.nanocloud.BACKUP_STOP";
    private static final String ACTION_SCAN_NOW = "org.telegram.nanocloud.BACKUP_SCAN_NOW";
    private static final String EXTRA_ACCOUNT = "account";

    private static final String CHANNEL_ID = "nanocloud_backup";
    private static final int NOTIFICATION_ID = 9401;
    private static final int MAX_RETRIES = 3;
    private static final long[] BACKOFF_MS = { 5_000L, 15_000L, 45_000L };
    private static final int MAX_BATCH_PER_SCAN = 20;

    public static final class TransferItem {
        public final String name;
        public final String pillar;
        public final long size;
        public volatile String status;
        public volatile int retries;

        TransferItem(String name, String pillar, long size, String status) {
            this.name = name;
            this.pillar = pillar;
            this.size = size;
            this.status = status;
        }
    }

    private static final CopyOnWriteArrayList<TransferItem> QUEUE = new CopyOnWriteArrayList<>();
    private static final CopyOnWriteArrayList<Runnable> LISTENERS = new CopyOnWriteArrayList<>();
    private static volatile boolean queuePaused = false;
    private static volatile boolean serviceRunning = false;
    private static volatile int activeAccount = 0;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ContentObserver mediaObserver;
    private boolean scanInFlight = false;
    private long serialCounter = System.currentTimeMillis() / 1000L;

    private final Runnable debouncedScan = this::triggerScanAsync;

    // -------------------------------------------------------------------------
    // Public Static Control API for NanoCloudHomeActivity
    // -------------------------------------------------------------------------
    public static void startAutoBackup(Context context, int account) {
        activeAccount = account;
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_AUTO_BACKUP_ENABLED, true).apply();
        Intent intent = new Intent(context, NanoCloudBackupService.class);
        intent.setAction(ACTION_START);
        intent.putExtra(EXTRA_ACCOUNT, account);
        try {
            ContextCompat.startForegroundService(context, intent);
        } catch (Exception ignored) {
        }
    }

    public static void stopAutoBackup(Context context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(PREF_AUTO_BACKUP_ENABLED, false).apply();
        Intent intent = new Intent(context, NanoCloudBackupService.class);
        intent.setAction(ACTION_STOP);
        try {
            context.startService(intent);
        } catch (Exception ignored) {
        }
    }

    public static void triggerManualScan(Context context, int account) {
        activeAccount = account;
        Intent intent = new Intent(context, NanoCloudBackupService.class);
        intent.setAction(ACTION_SCAN_NOW);
        intent.putExtra(EXTRA_ACCOUNT, account);
        try {
            ContextCompat.startForegroundService(context, intent);
        } catch (Exception ignored) {
        }
    }

    public static boolean isRunning() {
        return serviceRunning;
    }

    public static boolean isPaused() {
        return queuePaused;
    }

    public static void pauseQueue() {
        queuePaused = true;
        notifyListeners();
    }

    public static void resumeQueue() {
        queuePaused = false;
        notifyListeners();
    }

    public static List<TransferItem> getSnapshot() {
        return new ArrayList<>(QUEUE);
    }

    public static void clearCompleted() {
        List<TransferItem> keep = new ArrayList<>();
        for (TransferItem it : QUEUE) {
            if (!"Uploaded".equals(it.status) && !"Skipped (duplicate)".equals(it.status)) {
                keep.add(it);
            }
        }
        QUEUE.clear();
        QUEUE.addAll(keep);
        notifyListeners();
    }

    public static void addListener(Runnable listener) {
        if (listener != null && !LISTENERS.contains(listener)) {
            LISTENERS.add(listener);
        }
    }

    public static void removeListener(Runnable listener) {
        if (listener != null) {
            LISTENERS.remove(listener);
        }
    }

    private static void notifyListeners() {
        AndroidUtilities.runOnUIThread(() -> {
            for (Runnable r : LISTENERS) {
                try {
                    r.run();
                } catch (Exception ignored) {
                }
            }
        });
    }

    // -------------------------------------------------------------------------
    // Service Lifecycle
    // -------------------------------------------------------------------------
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        registerMediaObserver();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (intent != null && intent.hasExtra(EXTRA_ACCOUNT)) {
            activeAccount = intent.getIntExtra(EXTRA_ACCOUNT, activeAccount);
        }
        if (ACTION_STOP.equals(action)) {
            serviceRunning = false;
            unregisterMediaObserver();
            mainHandler.removeCallbacks(debouncedScan);
            stopForeground(true);
            stopSelf();
            notifyListeners();
            return START_NOT_STICKY;
        }

        serviceRunning = true;
        promoteToForeground("Watching camera & pinned audio folders");
        notifyListeners();

        if (ACTION_SCAN_NOW.equals(action) || ACTION_START.equals(action)) {
            mainHandler.removeCallbacks(debouncedScan);
            mainHandler.postDelayed(debouncedScan, ACTION_SCAN_NOW.equals(action) ? 200L : 2_000L);
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        serviceRunning = false;
        mainHandler.removeCallbacks(debouncedScan);
        unregisterMediaObserver();
        notifyListeners();
        super.onDestroy();
    }

    private void promoteToForeground(String text) {
        Notification notification = buildNotification(text);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
        } catch (Exception ignored) {
        }
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.notify(NOTIFICATION_ID, buildNotification(text));
            } catch (Exception ignored) {
            }
        }
    }

    private Notification buildNotification(String text) {
        Intent stopIntent = new Intent(this, NanoCloudBackupService.class);
        stopIntent.setAction(ACTION_STOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT
                | (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_IMMUTABLE : 0);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent, piFlags);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle("NanoCloud Auto-Backup")
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .addAction(0, "Stop", stopPi)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID,
                    "NanoCloud Background Backup",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Shows background photo, video, and audio backup progress.");
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(ch);
            }
        }
    }

    private void registerMediaObserver() {
        if (mediaObserver != null) return;
        mediaObserver = new ContentObserver(mainHandler) {
            @Override
            public void onChange(boolean selfChange) {
                if (!serviceRunning || queuePaused) return;
                mainHandler.removeCallbacks(debouncedScan);
                mainHandler.postDelayed(debouncedScan, 4_000L);
            }
        };
        try {
            getContentResolver().registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, mediaObserver);
            getContentResolver().registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaObserver);
            getContentResolver().registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, mediaObserver);
        } catch (Exception ignored) {
        }
    }

    private void unregisterMediaObserver() {
        if (mediaObserver != null) {
            try {
                getContentResolver().unregisterContentObserver(mediaObserver);
            } catch (Exception ignored) {
            }
            mediaObserver = null;
        }
    }

    // -------------------------------------------------------------------------
    // Auto-Backup Scanner, Deduplication & Exponential Backoff Uploader
    // -------------------------------------------------------------------------
    private boolean isWifiConnected() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Network active = cm.getActiveNetwork();
            if (active == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            return caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        }
        return true;
    }

    private void triggerScanAsync() {
        if (scanInFlight || queuePaused) return;
        final SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        final boolean wifiOnly = prefs.getBoolean(PREF_WIFI_ONLY, false);
        if (wifiOnly && !isWifiConnected()) {
            updateNotification("Waiting for Wi-Fi connection...");
            return;
        }

        scanInFlight = true;
        final int account = activeAccount;
        final boolean hideMessaging = prefs.getBoolean(PREF_HIDE_MESSAGING, true);
        final Set<String> pinnedAudio = prefs.getStringSet(PREF_PINNED_AUDIO_FOLDERS, Collections.emptySet());
        final Context appCtx = getApplicationContext();

        Utilities.globalQueue.postRunnable(() -> {
            try {
                File dataDir = NanoCloudBridge.getNanoCloudDataDir(appCtx, account);
                NanoCloudIndexStore photosStore = new NanoCloudIndexStore(
                        NanoCloudProtocol.StoragePillar.PHOTOS,
                        new File(dataDir, NanoCloudProtocol.MAP_FILE_PHOTOS));
                photosStore.loadFromDisk();

                List<MediaCandidate> candidates = new ArrayList<>();
                collectCandidates(appCtx, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "g", hideMessaging, pinnedAudio, candidates);
                collectCandidates(appCtx, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "g", hideMessaging, pinnedAudio, candidates);
                collectCandidates(appCtx, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "a", hideMessaging, pinnedAudio, candidates);

                Set<String> knownOrig = new HashSet<>();
                Set<String> knownNameSize = new HashSet<>();
                collectKnown(photosStore, "/", knownOrig, knownNameSize);

                int queued = 0;
                for (MediaCandidate c : candidates) {
                    if (queuePaused) break;
                    if (wifiOnly && !isWifiConnected()) {
                        updateNotification("Paused — waiting for Wi-Fi");
                        break;
                    }
                    String uriStr = c.uri.toString();
                    String nameKey = c.name.toLowerCase(Locale.US) + "|" + c.size;
                    if (knownOrig.contains(uriStr) || knownNameSize.contains(nameKey)) {
                        continue;
                    }

                    String pHash = computePartialHash(appCtx, c.uri, c.size);
                    if (!pHash.isEmpty() && photosStore.findDuplicate(c.size, pHash) != null) {
                        TransferItem skip = new TransferItem(c.name, "Photos", c.size, "Skipped (duplicate)");
                        QUEUE.add(0, skip);
                        trimQueue();
                        notifyListeners();
                        continue;
                    }

                    TransferItem item = new TransferItem(c.name, "a".equals(c.category) ? "Audio" : "Photos", c.size, "Uploading...");
                    QUEUE.add(0, item);
                    trimQueue();
                    notifyListeners();
                    updateNotification("NanoCloud Backup: " + (queued + 1) + " — " + c.name);

                    boolean ok = uploadWithRetry(appCtx, account, photosStore, c, pHash, item);
                    if (ok) {
                        knownOrig.add(uriStr);
                        knownNameSize.add(nameKey);
                        queued++;
                    }
                    notifyListeners();
                    if (queued >= MAX_BATCH_PER_SCAN) {
                        break;
                    }
                }
                updateNotification(queued > 0
                        ? ("Backed up " + queued + " new item(s)")
                        : "All backed up — watching for new media");
            } catch (Exception ignored) {
            } finally {
                scanInFlight = false;
                notifyListeners();
            }
        });
    }

    private boolean uploadWithRetry(
            Context appCtx,
            int account,
            NanoCloudIndexStore photosStore,
            MediaCandidate c,
            String pHash,
            TransferItem item
    ) {
        String deviceId = NanoCloudBridge.getDeviceId(account);
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            if (queuePaused) {
                item.status = "Paused";
                return false;
            }
            item.retries = attempt;
            long serial = ++serialCounter;
            String[] cidHolder = new String[1];
            int parts = NanoCloudBridge.uploadFileOrChunks(
                    appCtx, account, null, c.uri, c.name, c.size,
                    deviceId, serial, c.category, c.mtime, null,
                    NanoCloudProtocol.StoragePillar.PHOTOS, true, !"a".equals(c.category),
                    c.mime, cidHolder);
            if (parts > 0) {
                NanoCloudIndexStore.IndexNode node = new NanoCloudIndexStore.IndexNode();
                node.path = NanoCloudIndexStore.normalizePath("/" + c.folder + "/" + c.name);
                node.origPath = c.uri.toString();
                node.deviceId = deviceId;
                node.serial = serial;
                node.category = c.category;
                node.size = c.size;
                node.mtime = c.mtime;
                node.partialHash = pHash;
                node.isAutoSync = true;
                node.chunkGroupId = cidHolder[0] != null ? cidHolder[0] : "";
                photosStore.putFile(node);
                photosStore.saveToDiskAtomic();
                item.status = "Uploaded";
                return true;
            }
            if (attempt < MAX_RETRIES) {
                item.status = "Retrying (" + (attempt + 1) + "/" + MAX_RETRIES + ")...";
                notifyListeners();
                try {
                    Thread.sleep(BACKOFF_MS[attempt]);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    item.status = "Cancelled";
                    return false;
                }
            }
        }
        item.status = "Failed";
        return false;
    }

    private static void trimQueue() {
        while (QUEUE.size() > 80) {
            QUEUE.remove(QUEUE.size() - 1);
        }
    }

    private static final class MediaCandidate {
        Uri uri;
        String name;
        String folder;
        String category;
        String mime;
        long size;
        long mtime;
    }

    private static void collectKnown(
            NanoCloudIndexStore store,
            String dir,
            Set<String> origOut,
            Set<String> nameSizeOut
    ) {
        for (NanoCloudIndexStore.IndexNode n : store.listActive(dir)) {
            if (n.isDir()) {
                collectKnown(store, n.path, origOut, nameSizeOut);
            } else {
                if (n.origPath != null && !n.origPath.isEmpty()) {
                    origOut.add(n.origPath);
                }
                nameSizeOut.add(NanoCloudIndexStore.baseOf(n.path).toLowerCase(Locale.US) + "|" + n.size);
            }
        }
    }

    private static void collectCandidates(
            Context ctx,
            Uri collection,
            String category,
            boolean hideMessaging,
            Set<String> pinnedAudio,
            List<MediaCandidate> out
    ) {
        String[] proj = {
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE
        };
        try (Cursor c = ctx.getContentResolver().query(
                collection, proj, null, null, MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
            if (c == null) return;
            int idCol = c.getColumnIndex(MediaStore.MediaColumns._ID);
            int nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            int sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int dateCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
            int bucketCol = c.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME);
            int mimeCol = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE);

            int seen = 0;
            while (c.moveToNext() && seen < 120) {
                seen++;
                long id = idCol >= 0 ? c.getLong(idCol) : -1L;
                String name = nameCol >= 0 ? c.getString(nameCol) : null;
                long size = sizeCol >= 0 ? c.getLong(sizeCol) : 0L;
                long sec = dateCol >= 0 ? c.getLong(dateCol) : 0L;
                String bucket = bucketCol >= 0 ? c.getString(bucketCol) : null;
                String mime = mimeCol >= 0 ? c.getString(mimeCol) : null;
                if (id < 0 || name == null || name.isEmpty() || size <= 0) continue;
                String folder = (bucket != null && !bucket.isEmpty())
                        ? bucket
                        : ("a".equals(category) ? "Audio" : "Camera");
                if ("a".equals(category)) {
                    if (pinnedAudio == null || !pinnedAudio.contains(folder)) continue;
                } else if (hideMessaging && isMessagingFolder(folder)) {
                    continue;
                }
                MediaCandidate mc = new MediaCandidate();
                mc.uri = ContentUris.withAppendedId(collection, id);
                mc.name = name;
                mc.folder = folder;
                mc.category = category;
                mc.mime = mime != null ? mime : ("a".equals(category) ? "audio/*" : "*/*");
                mc.size = size;
                mc.mtime = sec * 1000L;
                out.add(mc);
            }
        } catch (Exception ignored) {
        }
    }

    private static boolean isMessagingFolder(String folder) {
        String l = folder.toLowerCase(Locale.US);
        return l.contains("whatsapp") || l.contains("messenger") || l.contains("telegram")
                || l.contains("viber") || l.contains("imo") || l.contains("signal") || l.contains(".statuses");
    }

    private static String computePartialHash(Context ctx, Uri uri, long size) {
        try (InputStream in = ctx.getContentResolver().openInputStream(uri)) {
            if (in == null) return "";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(Long.toString(size).getBytes());
            byte[] buf = new byte[65536];
            int n = in.read(buf);
            if (n > 0) md.update(buf, 0, n);
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(8, digest.length); i++) {
                sb.append(String.format(Locale.US, "%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception ignored) {
            return "";
        }
    }
}
