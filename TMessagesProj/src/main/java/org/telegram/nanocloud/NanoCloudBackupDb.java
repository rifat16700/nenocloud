package org.telegram.nanocloud;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class NanoCloudBackupDb extends SQLiteOpenHelper {

    public static final String STATUS_PENDING = "Pending";
    public static final String STATUS_UPLOADING = "Uploading";
    public static final String STATUS_RETRYING = "Retrying";
    public static final String STATUS_UPLOADED = "Uploaded";
    public static final String STATUS_SKIPPED = "Skipped (duplicate)";
    public static final String STATUS_FAILED = "Failed";

    private static final int DB_VERSION = 1;
    private static final String KEY_REMOTE_SYNC_VERIFIED = "remote_sync_verified";
    private static final String KEY_LAST_REMOTE_SYNC_MS = "last_remote_sync_ms";

    public static final class QueueRow {
        public long id;
        public String uri;
        public String name;
        public String folder;
        public String category;
        public String mime;
        public long size;
        public long mtime;
        public String partialHash;
        public String pillar;
        public String status;
        public int retries;
        public long nextRetryAt;
        public String errorMsg;
        public long updatedAt;
    }

    private static NanoCloudBackupDb instance;
    private static long instanceUserId = Long.MIN_VALUE;

    public static synchronized NanoCloudBackupDb getInstance(Context context, long userId) {
        if (instance == null || instanceUserId != userId) {
            if (instance != null) {
                try {
                    instance.close();
                } catch (Exception ignored) {
                }
            }
            instance = new NanoCloudBackupDb(context.getApplicationContext(), userId);
            instanceUserId = userId;
        }
        return instance;
    }

    private NanoCloudBackupDb(Context context, long userId) {
        super(context, "nanocloud_backup_" + userId + ".db", null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS synced_items ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "uri TEXT, "
                + "name_size TEXT, "
                + "partial_hash TEXT, "
                + "msg_id INTEGER, "
                + "pillar TEXT, "
                + "synced_at INTEGER)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_synced_uri ON synced_items(uri)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_synced_namesize ON synced_items(name_size)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_synced_hash ON synced_items(partial_hash)");

        db.execSQL("CREATE TABLE IF NOT EXISTS upload_queue ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                + "uri TEXT UNIQUE, "
                + "name TEXT, "
                + "folder TEXT, "
                + "category TEXT, "
                + "mime TEXT, "
                + "size INTEGER, "
                + "mtime INTEGER, "
                + "partial_hash TEXT, "
                + "pillar TEXT, "
                + "status TEXT, "
                + "retries INTEGER DEFAULT 0, "
                + "next_retry_at INTEGER DEFAULT 0, "
                + "error_msg TEXT, "
                + "updated_at INTEGER)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_queue_status ON upload_queue(status, next_retry_at)");

        db.execSQL("CREATE TABLE IF NOT EXISTS sync_state ("
                + "k TEXT PRIMARY KEY, "
                + "v TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        onCreate(db);
    }

    public synchronized boolean isRemoteSyncVerified() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT v FROM sync_state WHERE k = ?", new String[]{KEY_REMOTE_SYNC_VERIFIED})) {
            return c.moveToFirst() && "1".equals(c.getString(0));
        } catch (Exception ignored) {
            return false;
        }
    }

    public synchronized void setRemoteSyncVerified(boolean verified) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("k", KEY_REMOTE_SYNC_VERIFIED);
        cv.put("v", verified ? "1" : "0");
        db.insertWithOnConflict("sync_state", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        if (verified) {
            ContentValues ts = new ContentValues();
            ts.put("k", KEY_LAST_REMOTE_SYNC_MS);
            ts.put("v", Long.toString(System.currentTimeMillis()));
            db.insertWithOnConflict("sync_state", null, ts, SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    public synchronized long getLastRemoteSyncMs() {
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT v FROM sync_state WHERE k = ?", new String[]{KEY_LAST_REMOTE_SYNC_MS})) {
            return c.moveToFirst() ? Long.parseLong(c.getString(0)) : 0L;
        } catch (Exception ignored) {
            return 0L;
        }
    }

    /**
     * Imports remote Telegram map nodes into synced_items so local auto-backup never
     * re-uploads a file that already exists on Telegram from another device or prior install.
     */
    public synchronized int importCloudStoreNodes(NanoCloudIndexStore store, String pillar) {
        if (store == null) {
            return 0;
        }
        List<NanoCloudIndexStore.IndexNode> nodes = new ArrayList<>();
        collectActiveFiles(store, "/", nodes);
        SQLiteDatabase db = getWritableDatabase();
        int added = 0;
        long now = System.currentTimeMillis();
        db.beginTransaction();
        try {
            for (NanoCloudIndexStore.IndexNode n : nodes) {
                String base = NanoCloudIndexStore.baseOf(n.path);
                String nameSize = base.toLowerCase(Locale.US) + "|" + n.size;
                String orig = n.origPath != null ? n.origPath : "";
                String hash = n.partialHash != null ? n.partialHash : "";
                long msgId = !n.parts.isEmpty() ? n.parts.get(0).msgId : 0L;
                if (existsInternal(db, orig, nameSize, hash)) {
                    continue;
                }
                ContentValues cv = new ContentValues();
                cv.put("uri", orig);
                cv.put("name_size", nameSize);
                cv.put("partial_hash", hash);
                cv.put("msg_id", msgId);
                cv.put("pillar", pillar != null ? pillar : "PHOTOS");
                cv.put("synced_at", now);
                db.insert("synced_items", null, cv);
                added++;
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return added;
    }

    private static void collectActiveFiles(
            NanoCloudIndexStore store,
            String dir,
            List<NanoCloudIndexStore.IndexNode> out
    ) {
        for (NanoCloudIndexStore.IndexNode n : store.listActive(dir)) {
            if (n.isDir()) {
                collectActiveFiles(store, n.path, out);
            } else {
                out.add(n);
            }
        }
    }

    public synchronized boolean isAlreadySynced(String uri, String nameSize, String partialHash) {
        return existsInternal(getReadableDatabase(), uri, nameSize, partialHash);
    }

    private static boolean existsInternal(SQLiteDatabase db, String uri, String nameSize, String partialHash) {
        if (uri != null && !uri.isEmpty()) {
            try (Cursor c = db.rawQuery("SELECT 1 FROM synced_items WHERE uri = ? LIMIT 1", new String[]{uri})) {
                if (c.moveToFirst()) return true;
            }
        }
        if (nameSize != null && !nameSize.isEmpty()) {
            try (Cursor c = db.rawQuery("SELECT 1 FROM synced_items WHERE name_size = ? LIMIT 1", new String[]{nameSize})) {
                if (c.moveToFirst()) return true;
            }
        }
        if (partialHash != null && !partialHash.isEmpty()) {
            try (Cursor c = db.rawQuery("SELECT 1 FROM synced_items WHERE partial_hash = ? LIMIT 1", new String[]{partialHash})) {
                if (c.moveToFirst()) return true;
            }
        }
        return false;
    }

    public synchronized void markSynced(
            String uri,
            String name,
            long size,
            String partialHash,
            long msgId,
            String pillar
    ) {
        SQLiteDatabase db = getWritableDatabase();
        String nameSize = (name != null ? name.toLowerCase(Locale.US) : "") + "|" + size;
        if (existsInternal(db, uri, nameSize, partialHash)) {
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put("uri", uri != null ? uri : "");
        cv.put("name_size", nameSize);
        cv.put("partial_hash", partialHash != null ? partialHash : "");
        cv.put("msg_id", msgId);
        cv.put("pillar", pillar != null ? pillar : "PHOTOS");
        cv.put("synced_at", System.currentTimeMillis());
        db.insert("synced_items", null, cv);
    }

    public synchronized boolean enqueueIfNew(
            String uri,
            String name,
            String folder,
            String category,
            String mime,
            long size,
            long mtime,
            String partialHash,
            String pillar
    ) {
        if (uri == null || uri.isEmpty() || name == null || name.isEmpty() || size <= 0) {
            return false;
        }
        SQLiteDatabase db = getWritableDatabase();
        String nameSize = name.toLowerCase(Locale.US) + "|" + size;
        if (existsInternal(db, uri, nameSize, partialHash)) {
            return false;
        }
        try (Cursor c = db.rawQuery(
                "SELECT status FROM upload_queue WHERE uri = ? LIMIT 1", new String[]{uri})) {
            if (c.moveToFirst()) {
                String st = c.getString(0);
                if (STATUS_PENDING.equals(st) || STATUS_UPLOADING.equals(st)
                        || STATUS_RETRYING.equals(st) || STATUS_UPLOADED.equals(st)
                        || STATUS_SKIPPED.equals(st)) {
                    return false;
                }
            }
        }
        ContentValues cv = new ContentValues();
        cv.put("uri", uri);
        cv.put("name", name);
        cv.put("folder", folder != null ? folder : "Camera");
        cv.put("category", category != null ? category : "g");
        cv.put("mime", mime != null ? mime : "*/*");
        cv.put("size", size);
        cv.put("mtime", mtime);
        cv.put("partial_hash", partialHash != null ? partialHash : "");
        cv.put("pillar", pillar != null ? pillar : "PHOTOS");
        cv.put("status", STATUS_PENDING);
        cv.put("retries", 0);
        cv.put("next_retry_at", 0L);
        cv.put("error_msg", "");
        cv.put("updated_at", System.currentTimeMillis());
        db.insertWithOnConflict("upload_queue", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        return true;
    }

    public synchronized List<QueueRow> getPendingQueue(int limit) {
        long now = System.currentTimeMillis();
        List<QueueRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, uri, name, folder, category, mime, size, mtime, partial_hash, pillar, status, retries, next_retry_at, error_msg, updated_at "
                        + "FROM upload_queue "
                        + "WHERE (status = ? OR status = ? OR status = ?) AND next_retry_at <= ? "
                        + "ORDER BY mtime DESC LIMIT ?",
                new String[]{STATUS_PENDING, STATUS_RETRYING, STATUS_UPLOADING, Long.toString(now), Integer.toString(limit)})) {
            while (c.moveToNext()) {
                out.add(readRow(c));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void updateQueueStatus(
            long id,
            String status,
            int retries,
            long nextRetryAt,
            String errorMsg
    ) {
        ContentValues cv = new ContentValues();
        cv.put("status", status);
        cv.put("retries", retries);
        cv.put("next_retry_at", nextRetryAt);
        cv.put("error_msg", errorMsg != null ? errorMsg : "");
        cv.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("upload_queue", cv, "id = ?", new String[]{Long.toString(id)});
    }

    public synchronized List<QueueRow> getRecentQueueSnapshot(int limit) {
        List<QueueRow> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, uri, name, folder, category, mime, size, mtime, partial_hash, pillar, status, retries, next_retry_at, error_msg, updated_at "
                        + "FROM upload_queue ORDER BY updated_at DESC LIMIT ?",
                new String[]{Integer.toString(limit)})) {
            while (c.moveToNext()) {
                out.add(readRow(c));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public synchronized void clearCompletedQueue() {
        getWritableDatabase().delete(
                "upload_queue",
                "status = ? OR status = ?",
                new String[]{STATUS_UPLOADED, STATUS_SKIPPED});
    }

    private static QueueRow readRow(Cursor c) {
        QueueRow r = new QueueRow();
        r.id = c.getLong(0);
        r.uri = c.getString(1);
        r.name = c.getString(2);
        r.folder = c.getString(3);
        r.category = c.getString(4);
        r.mime = c.getString(5);
        r.size = c.getLong(6);
        r.mtime = c.getLong(7);
        r.partialHash = c.getString(8);
        r.pillar = c.getString(9);
        r.status = c.getString(10);
        r.retries = c.getInt(11);
        r.nextRetryAt = c.getLong(12);
        r.errorMsg = c.getString(13);
        r.updatedAt = c.getLong(14);
        return r;
    }
}
