package org.telegram.nanocloud;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import androidx.core.content.FileProvider;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Clean pointer adapter between the NanoCloud Android UI and Telegram's native engine.
 * Telegram remains 100% invisible as a headless MTProto upload/download/sync engine.
 */
public final class NanoCloudBridge {

    public interface RemoteMapCallback {
        void onRemoteMap(NanoCloudProtocol.StoragePillar pillar, byte[] jsonBytes);
    }

    public interface SelfHealCallback {
        void onSelfHealNodes(NanoCloudProtocol.StoragePillar pillar, List<NanoCloudIndexStore.IndexNode> nodes);
    }

    public interface DownloadCallback {
        void onComplete(boolean ok, File localFile);
    }

    public interface ActionCallback {
        void onResult(boolean ok, String info);
    }

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String, List<DownloadCallback>> PENDING_DOWNLOADS = new ConcurrentHashMap<>();
    private static final Map<String, ChunkJob> ACTIVE_CHUNK_JOBS = new ConcurrentHashMap<>();

    private static final class ChunkJob {
        Context context;
        int account;
        String localPath;
        Uri uri;
        String displayName;
        long totalSize;
        String deviceId;
        long serial;
        String categoryType;
        long timestampMs;
        String drivePath;
        NanoCloudProtocol.StoragePillar pillar;
        boolean isAutoSync;
        boolean includePhotosTag;
        String mimeType;
        int partTotal;
        int nextPartIndex = 1;
        String chunkGroupId;
        File activeChunkFile;
    }

    private NanoCloudBridge() {}

    public static long getSavedMessagesUserId(int account) {
        return UserConfig.getInstance(account).getClientUserId();
    }

    public static String getCurrentUserDisplayName(int account) {
        TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        if (user == null) {
            return "Telegram Account";
        }
        String name = UserObject.getUserName(user);
        return (name != null && !name.isEmpty()) ? name : "Telegram Account";
    }

    public static String getCurrentUserHandle(int account) {
        TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        if (user == null) {
            return "";
        }
        if (user.username != null && !user.username.isEmpty()) {
            return "@" + user.username;
        }
        if (user.phone != null && !user.phone.isEmpty()) {
            return "+" + user.phone;
        }
        return "ID: " + user.id;
    }

    public static String getDeviceId(int account) {
        String raw = Build.MANUFACTURER + "_" + Build.MODEL + "_" + getSavedMessagesUserId(account);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder("mob_");
            for (int i = 0; i < 4 && i < digest.length; i++) {
                hex.append(String.format("%02x", digest[i] & 0xff));
            }
            return hex.toString();
        } catch (Exception ignored) {
            return "mob_" + Math.abs(raw.hashCode());
        }
    }

    public static File getNanoCloudDataDir(Context context, int account) {
        File dir = new File(context.getFilesDir(), "nanocloud/" + getSavedMessagesUserId(account));
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /**
     * Native NanoCloud logout pointer delegating directly to Telegram's session logout.
     */
    public static void logoutAccount(int account) {
        MessagesController.getInstance(account).performLogout(1);
    }

    public static boolean uploadDocumentToSavedMessages(
            int account,
            String localPath,
            Uri uri,
            String caption,
            String mimeType
    ) {
        if ((localPath == null || localPath.isEmpty()) && uri == null) {
            return false;
        }
        long dialogId = getSavedMessagesUserId(account);
        if (dialogId == 0) {
            return false;
        }
        SendMessagesHelper.prepareSendingDocument(
                AccountInstance.getInstance(account),
                localPath,
                localPath,
                uri,
                caption,
                mimeType,
                dialogId,
                null,
                null,
                null,
                null,
                null,
                false,
                0,
                null,
                null,
                false
        );
        return true;
    }

    public static boolean uploadMapSnapshot(
            int account,
            NanoCloudProtocol.StoragePillar pillar,
            File mapFile
    ) {
        if (mapFile == null || !mapFile.exists()) {
            return false;
        }
        return uploadDocumentToSavedMessages(
                account,
                mapFile.getAbsolutePath(),
                null,
                NanoCloudProtocol.mapTagFor(pillar),
                "application/json"
        );
    }

    /**
     * Uploads single lossless Document (<= 1900 MiB) or sequential 1.5 GiB streaming chunks (> 1900 MiB).
     * Returns expected partTotal (0 on validation failure, 1 for single file, >=2 for chunked).
     */
    public static int uploadFileOrChunks(
            Context context,
            int account,
            String localPath,
            Uri uri,
            String displayName,
            long knownSize,
            String deviceId,
            long serial,
            String categoryType,
            long timestampMs,
            String drivePath,
            NanoCloudProtocol.StoragePillar pillar,
            boolean isAutoSync,
            boolean includePhotosTag,
            String mimeType,
            String[] outChunkGroupId
    ) {
        long totalSize = knownSize;
        if (totalSize <= 0 && localPath != null && !localPath.isEmpty()) {
            File f = new File(localPath);
            if (f.exists()) totalSize = f.length();
        }
        if ((localPath == null || localPath.isEmpty()) && uri == null) {
            return 0;
        }
        if (totalSize <= NanoCloudProtocol.SPLIT_THRESHOLD_BYTES) {
            String pathForCaption = (localPath != null && !localPath.isEmpty()) ? localPath : displayName;
            String caption = NanoCloudProtocol.buildFileCaption(
                    deviceId, serial, categoryType, timestampMs, pathForCaption, drivePath,
                    0, 0, null, pillar, isAutoSync, includePhotosTag, false);
            return uploadDocumentToSavedMessages(account, localPath, uri, caption, mimeType) ? 1 : 0;
        }

        int partTotal = (int) ((totalSize + NanoCloudProtocol.CHUNK_SIZE_BYTES - 1) / NanoCloudProtocol.CHUNK_SIZE_BYTES);
        String cid = Long.toHexString(serial);
        if (outChunkGroupId != null && outChunkGroupId.length > 0) {
            outChunkGroupId[0] = cid;
        }

        ChunkJob job = new ChunkJob();
        job.context = context.getApplicationContext();
        job.account = account;
        job.localPath = localPath;
        job.uri = uri;
        job.displayName = (displayName != null && !displayName.isEmpty()) ? displayName : "chunk_file";
        job.totalSize = totalSize;
        job.deviceId = deviceId;
        job.serial = serial;
        job.categoryType = categoryType;
        job.timestampMs = timestampMs;
        job.drivePath = drivePath;
        job.pillar = pillar;
        job.isAutoSync = isAutoSync;
        job.includePhotosTag = includePhotosTag;
        job.mimeType = mimeType;
        job.partTotal = partTotal;
        job.chunkGroupId = cid;

        String key = deviceId + "|" + serial;
        ACTIVE_CHUNK_JOBS.put(key, job);
        dispatchNextChunkPart(key);
        return partTotal;
    }

    private static void dispatchNextChunkPart(String jobKey) {
        ChunkJob job = ACTIVE_CHUNK_JOBS.get(jobKey);
        if (job == null || job.nextPartIndex > job.partTotal || job.context == null) {
            return;
        }
        int partIdx = job.nextPartIndex;
        Utilities.globalQueue.postRunnable(() -> {
            File chunksDir = new File(job.context.getFilesDir(), "nanocloud_chunks");
            if (!chunksDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                chunksDir.mkdirs();
            }
            String safeName = job.displayName.replace('/', '_').replace('\\', '_');
            File partFile = new File(chunksDir, job.chunkGroupId + "_part" + partIdx + "_" + safeName);
            job.activeChunkFile = partFile;

            long offset = (long) (partIdx - 1) * NanoCloudProtocol.CHUNK_SIZE_BYTES;
            long toCopy = Math.min(NanoCloudProtocol.CHUNK_SIZE_BYTES, Math.max(0L, job.totalSize - offset));
            boolean ok = false;
            try (InputStream in = (job.localPath != null && !job.localPath.isEmpty())
                    ? new FileInputStream(job.localPath)
                    : job.context.getContentResolver().openInputStream(job.uri)) {
                if (in != null) {
                    skipFully(in, offset);
                    try (FileOutputStream out = new FileOutputStream(partFile)) {
                        byte[] buf = new byte[1024 * 1024];
                        long remaining = toCopy;
                        while (remaining > 0) {
                            int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                            if (n <= 0) break;
                            out.write(buf, 0, n);
                            remaining -= n;
                        }
                        out.flush();
                        ok = (remaining == 0);
                    }
                }
            } catch (Exception ignored) {
                ok = false;
            }

            if (!ok) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                ACTIVE_CHUNK_JOBS.remove(jobKey);
                return;
            }

            String pathForCaption = (job.localPath != null && !job.localPath.isEmpty())
                    ? job.localPath
                    : job.displayName;
            String caption = NanoCloudProtocol.buildFileCaption(
                    job.deviceId, job.serial, job.categoryType, job.timestampMs,
                    pathForCaption, job.drivePath, partIdx, job.partTotal, job.chunkGroupId,
                    job.pillar, job.isAutoSync, job.includePhotosTag, false);
            AndroidUtilities.runOnUIThread(() -> {
                if (!uploadDocumentToSavedMessages(
                        job.account, partFile.getAbsolutePath(), null, caption, job.mimeType)) {
                    //noinspection ResultOfMethodCallIgnored
                    partFile.delete();
                    ACTIVE_CHUNK_JOBS.remove(jobKey);
                }
            });
        });
    }

    public static void onChunkPartConfirmed(String deviceId, long serial, int partIndex) {
        String key = deviceId + "|" + serial;
        ChunkJob job = ACTIVE_CHUNK_JOBS.get(key);
        if (job == null) return;
        if (job.activeChunkFile != null) {
            //noinspection ResultOfMethodCallIgnored
            job.activeChunkFile.delete();
            job.activeChunkFile = null;
        }
        if (partIndex < job.partTotal) {
            job.nextPartIndex = partIndex + 1;
            dispatchNextChunkPart(key);
        } else {
            ACTIVE_CHUNK_JOBS.remove(key);
        }
    }

    private static void skipFully(InputStream in, long bytes) throws Exception {
        long remaining = bytes;
        byte[] discard = null;
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped > 0) {
                remaining -= skipped;
            } else {
                if (discard == null) discard = new byte[65536];
                int n = in.read(discard, 0, (int) Math.min(discard.length, remaining));
                if (n < 0) throw new java.io.EOFException("Unexpected EOF while skipping chunk offset");
                remaining -= n;
            }
        }
    }

    public static boolean isMapSnapshotCaption(String caption) {
        return NanoCloudProtocol.MAP_TAG_PHOTOS.equals(caption)
                || NanoCloudProtocol.MAP_TAG_DRIVE.equals(caption)
                || NanoCloudProtocol.MAP_TAG_FULL_PC.equals(caption);
    }

    public static void fetchAndSyncMaps(
            int account,
            RemoteMapCallback onRemoteMap,
            SelfHealCallback onSelfHeal
    ) {
        fetchPillarMap(account, NanoCloudProtocol.StoragePillar.PHOTOS, onRemoteMap, onSelfHeal);
        fetchPillarMap(account, NanoCloudProtocol.StoragePillar.DRIVE, onRemoteMap, onSelfHeal);
        fetchPillarMap(account, NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP, onRemoteMap, onSelfHeal);
    }

    private static void fetchPillarMap(
            int account,
            NanoCloudProtocol.StoragePillar pillar,
            RemoteMapCallback onRemoteMap,
            SelfHealCallback onSelfHeal
    ) {
        TLRPC.TL_messages_search req = new TLRPC.TL_messages_search();
        req.peer = new TLRPC.TL_inputPeerSelf();
        req.q = NanoCloudProtocol.mapTagFor(pillar);
        req.filter = new TLRPC.TL_inputMessagesFilterDocument();
        req.limit = 5;

        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (error != null || !(response instanceof TLRPC.messages_Messages)) {
                runSelfHealScan(account, pillar, onSelfHeal);
                return;
            }
            TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            MessagesController.getInstance(account).putUsers(res.users, false);
            MessagesController.getInstance(account).putChats(res.chats, false);

            TLRPC.Message latest = null;
            for (TLRPC.Message msg : res.messages) {
                if (msg != null && msg.media != null && msg.media.document != null) {
                    if (latest == null || msg.id > latest.id) {
                        latest = msg;
                    }
                }
            }
            if (latest == null) {
                runSelfHealScan(account, pillar, onSelfHeal);
                return;
            }
            downloadDocumentMessage(account, latest, (ok, localFile) -> {
                if (!ok || localFile == null || !localFile.exists()) {
                    runSelfHealScan(account, pillar, onSelfHeal);
                    return;
                }
                byte[] bytes = readAllBytes(localFile);
                if (bytes != null && onRemoteMap != null) {
                    AndroidUtilities.runOnUIThread(() -> onRemoteMap.onRemoteMap(pillar, bytes));
                }
            });
        });
    }

    private static void runSelfHealScan(
            int account,
            NanoCloudProtocol.StoragePillar pillar,
            SelfHealCallback onSelfHeal
    ) {
        if (onSelfHeal == null) return;
        TLRPC.TL_messages_search req = new TLRPC.TL_messages_search();
        req.peer = new TLRPC.TL_inputPeerSelf();
        req.q = pillarHashTagFor(pillar);
        req.filter = new TLRPC.TL_inputMessagesFilterDocument();
        req.limit = 100;

        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (error != null || !(response instanceof TLRPC.messages_Messages)) {
                return;
            }
            TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            MessagesController.getInstance(account).putUsers(res.users, false);
            MessagesController.getInstance(account).putChats(res.chats, false);

            List<NanoCloudIndexStore.IndexNode> rebuilt = new ArrayList<>();
            Map<String, NanoCloudIndexStore.IndexNode> chunkGroups = new java.util.HashMap<>();
            for (TLRPC.Message msg : res.messages) {
                if (msg == null || msg.media == null || msg.media.document == null || msg.message == null) {
                    continue;
                }
                NanoCloudMediaCache.cacheMessage(account, msg);
                NanoCloudProtocol.ParsedEntry parsed = NanoCloudProtocol.parseCaption(msg.message);
                if (parsed == null || parsed.pillar != pillar) {
                    continue;
                }
                if (parsed.partTotal > 1 && parsed.chunkGroupId != null && !parsed.chunkGroupId.isEmpty()) {
                    String gKey = parsed.deviceId + "|" + parsed.serial;
                    NanoCloudIndexStore.IndexNode node = chunkGroups.get(gKey);
                    if (node == null) {
                        node = new NanoCloudIndexStore.IndexNode();
                        node.type = "file";
                        node.origPath = parsed.shortPath != null ? parsed.shortPath : "";
                        String targetPath = (parsed.drivePath != null && !parsed.drivePath.isEmpty())
                                ? parsed.drivePath
                                : node.origPath;
                        node.path = NanoCloudIndexStore.normalizePath(targetPath);
                        node.deviceId = parsed.deviceId != null ? parsed.deviceId : "";
                        node.serial = parsed.serial;
                        node.category = parsed.type != null ? parsed.type : "f";
                        node.mtime = msg.date * 1000L;
                        node.isAutoSync = parsed.isAutoSync;
                        node.isDeleted = parsed.isDeleted;
                        node.chunkGroupId = parsed.chunkGroupId;
                        for (int i = 0; i < parsed.partTotal; i++) {
                            node.parts.add(new NanoCloudIndexStore.FilePart(0L, 0L));
                        }
                        chunkGroups.put(gKey, node);
                    }
                    int slot = parsed.partIndex - 1;
                    if (slot >= 0 && slot < node.parts.size()) {
                        node.parts.set(slot, new NanoCloudIndexStore.FilePart(msg.id, msg.media.document.size));
                    }
                    node.size += msg.media.document.size;
                } else {
                    NanoCloudIndexStore.IndexNode node = new NanoCloudIndexStore.IndexNode();
                    node.type = "file";
                    node.origPath = parsed.shortPath != null ? parsed.shortPath : "";
                    String targetPath = (parsed.drivePath != null && !parsed.drivePath.isEmpty())
                            ? parsed.drivePath
                            : node.origPath;
                    node.path = NanoCloudIndexStore.normalizePath(targetPath);
                    node.deviceId = parsed.deviceId != null ? parsed.deviceId : "";
                    node.serial = parsed.serial;
                    node.category = parsed.type != null ? parsed.type : "f";
                    node.size = msg.media.document.size;
                    node.mtime = msg.date * 1000L;
                    node.isAutoSync = parsed.isAutoSync;
                    node.isDeleted = parsed.isDeleted;
                    node.parts.add(new NanoCloudIndexStore.FilePart(msg.id, msg.media.document.size));
                    rebuilt.add(node);
                }
            }
            rebuilt.addAll(chunkGroups.values());
            if (!rebuilt.isEmpty()) {
                AndroidUtilities.runOnUIThread(() -> onSelfHeal.onSelfHealNodes(pillar, rebuilt));
            }
        });
    }

    public static void downloadNodeParts(
            Context context,
            int account,
            NanoCloudIndexStore.IndexNode node,
            File destFile,
            DownloadCallback callback
    ) {
        if (node == null || node.parts.isEmpty()) {
            if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onComplete(false, null));
            return;
        }
        if (node.parts.size() == 1) {
            downloadFileByMsgId(account, node.parts.get(0).msgId, (ok, localFile) -> {
                if (!ok || localFile == null) {
                    if (callback != null) callback.onComplete(false, null);
                    return;
                }
                if (destFile == null) {
                    if (callback != null) callback.onComplete(true, localFile);
                    return;
                }
                Utilities.globalQueue.postRunnable(() -> {
                    boolean copied = false;
                    try {
                        if (destFile.getParentFile() != null) //noinspection ResultOfMethodCallIgnored
                            destFile.getParentFile().mkdirs();
                        copyFile(localFile, destFile);
                        copied = destFile.exists();
                    } catch (Exception ignored) {
                    }
                    final boolean finalOk = copied;
                    AndroidUtilities.runOnUIThread(() -> {
                        if (callback != null) callback.onComplete(finalOk, finalOk ? destFile : null);
                    });
                });
            });
            return;
        }
        if (context == null || destFile == null) {
            if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onComplete(false, null));
            return;
        }
        List<File> downloadedParts = new ArrayList<>();
        downloadMultiPartRecursive(account, node.parts, 0, downloadedParts, destFile, callback);
    }

    private static void downloadMultiPartRecursive(
            int account,
            List<NanoCloudIndexStore.FilePart> parts,
            int idx,
            List<File> downloadedParts,
            File destFile,
            DownloadCallback callback
    ) {
        if (idx >= parts.size()) {
            Utilities.globalQueue.postRunnable(() -> {
                boolean ok = false;
                try {
                    if (destFile.getParentFile() != null) //noinspection ResultOfMethodCallIgnored
                        destFile.getParentFile().mkdirs();
                    try (FileOutputStream out = new FileOutputStream(destFile)) {
                        byte[] buf = new byte[65536];
                        for (File partFile : downloadedParts) {
                            try (FileInputStream in = new FileInputStream(partFile)) {
                                int n;
                                while ((n = in.read(buf)) > 0) {
                                    out.write(buf, 0, n);
                                }
                            }
                        }
                        out.flush();
                        ok = true;
                    }
                } catch (Exception ignored) {
                    ok = false;
                }
                final boolean finalOk = ok;
                AndroidUtilities.runOnUIThread(() -> {
                    if (callback != null) callback.onComplete(finalOk, finalOk ? destFile : null);
                });
            });
            return;
        }
        long msgId = parts.get(idx).msgId;
        downloadFileByMsgId(account, msgId, (ok, localFile) -> {
            if (!ok || localFile == null) {
                if (callback != null) callback.onComplete(false, null);
                return;
            }
            downloadedParts.add(localFile);
            downloadMultiPartRecursive(account, parts, idx + 1, downloadedParts, destFile, callback);
        });
    }

    public static void downloadFileByMsgId(int account, long msgId, DownloadCallback callback) {
        if (msgId <= 0) {
            if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onComplete(false, null));
            return;
        }
        TLRPC.TL_messages_getMessages req = new TLRPC.TL_messages_getMessages();
        req.id.add((int) msgId);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (error != null || !(response instanceof TLRPC.messages_Messages)) {
                if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onComplete(false, null));
                return;
            }
            TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
            TLRPC.Message found = null;
            for (TLRPC.Message msg : res.messages) {
                if (msg != null && msg.id == (int) msgId && msg.media != null && msg.media.document != null) {
                    found = msg;
                    break;
                }
            }
            if (found == null) {
                if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onComplete(false, null));
                return;
            }
            NanoCloudMediaCache.cacheMessage(account, found);
            downloadDocumentMessage(account, found, callback);
        });
    }

    private static void downloadDocumentMessage(
            int account,
            TLRPC.Message msg,
            DownloadCallback callback
    ) {
        FileLoader loader = FileLoader.getInstance(account);
        File existing = loader.getPathToMessage(msg);
        if (existing != null && existing.exists() && existing.length() > 0) {
            if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onComplete(true, existing));
            return;
        }
        TLRPC.Document doc = msg.media.document;
        String attachName = FileLoader.getAttachFileName(doc);
        if (attachName != null && !attachName.isEmpty()) {
            PENDING_DOWNLOADS.computeIfAbsent(attachName, k -> new ArrayList<>()).add(
                    new DownloadCallback() {
                        @Override
                        public void onComplete(boolean ok, File ignored) {
                            if (callback == null) return;
                            File resolved = loader.getPathToMessage(msg);
                            boolean valid = ok && resolved != null && resolved.exists();
                            callback.onComplete(valid, valid ? resolved : null);
                        }
                    });
        }
        AndroidUtilities.runOnUIThread(() ->
                loader.loadFile(doc, msg, FileLoader.PRIORITY_HIGH, 0));
    }

    /**
     * Dispatched by NanoCloudHomeActivity when NotificationCenter fires fileLoaded / fileLoadFailed.
     */
    public static void handleFileLoaderNotification(int id, Object... args) {
        if (args == null || args.length == 0 || !(args[0] instanceof String)) {
            return;
        }
        String fileName = (String) args[0];
        List<DownloadCallback> callbacks = PENDING_DOWNLOADS.remove(fileName);
        if (callbacks == null || callbacks.isEmpty()) {
            return;
        }
        boolean success = (id == NotificationCenter.fileLoaded);
        AndroidUtilities.runOnUIThread(() -> {
            for (DownloadCallback cb : callbacks) {
                if (cb != null) {
                    cb.onComplete(success, null);
                }
            }
        });
    }

    public static void editSavedMessageCaption(
            int account,
            long msgId,
            String newCaption,
            ActionCallback callback
    ) {
        if (msgId <= 0) {
            if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onResult(false, "Missing message ID"));
            return;
        }
        TLRPC.TL_messages_editMessage req = new TLRPC.TL_messages_editMessage();
        req.peer = new TLRPC.TL_inputPeerSelf();
        req.id = (int) msgId;
        req.message = newCaption != null ? newCaption : "";
        req.flags |= TLObject.FLAG_11;

        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (callback == null) return;
            AndroidUtilities.runOnUIThread(() -> {
                if (error != null) {
                    callback.onResult(false, error.text);
                } else {
                    callback.onResult(true, "Caption updated");
                }
            });
        });
    }

    public static void forwardSavedMessageToRecipient(
            int account,
            long msgId,
            String recipient,
            boolean stripTags,
            ActionCallback callback
    ) {
        if (msgId <= 0 || recipient == null || recipient.trim().isEmpty()) {
            if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onResult(false, "Missing message ID or recipient"));
            return;
        }
        String clean = recipient.trim();
        boolean looksLikePhone = clean.startsWith("+") || clean.replaceAll("[\\s\\-()]", "").matches("\\d{6,}");

        ConnectionsManager.getInstance(account).sendRequest(
                looksLikePhone ? buildResolvePhoneReq(clean) : buildResolveUsernameReq(clean),
                (response, error) -> {
                    if (error != null || !(response instanceof TLRPC.TL_contacts_resolvedPeer)) {
                        String errText = (error != null && error.text != null) ? error.text : "Recipient not found";
                        if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onResult(false, errText));
                        return;
                    }
                    TLRPC.TL_contacts_resolvedPeer resolved = (TLRPC.TL_contacts_resolvedPeer) response;
                    MessagesController mc = MessagesController.getInstance(account);
                    mc.putUsers(resolved.users, false);
                    mc.putChats(resolved.chats, false);

                    TLRPC.InputPeer toPeer = mc.getInputPeer(resolved.peer);
                    if (toPeer == null) {
                        if (callback != null) AndroidUtilities.runOnUIThread(() -> callback.onResult(false, "Peer unavailable"));
                        return;
                    }

                    TLRPC.TL_messages_forwardMessages fwd = new TLRPC.TL_messages_forwardMessages();
                    fwd.from_peer = new TLRPC.TL_inputPeerSelf();
                    fwd.to_peer = toPeer;
                    fwd.id.add((int) msgId);
                    fwd.random_id.add(RANDOM.nextLong());
                    if (stripTags) {
                        fwd.drop_author = true;
                        fwd.drop_media_captions = true;
                    }
                    ConnectionsManager.getInstance(account).sendRequest(fwd, (fwdRes, fwdErr) -> {
                        if (callback == null) return;
                        AndroidUtilities.runOnUIThread(() -> {
                            if (fwdErr != null) {
                                callback.onResult(false, fwdErr.text);
                            } else {
                                callback.onResult(true, stripTags
                                        ? "Forwarded cleanly (tags stripped)"
                                        : "Forwarded with NanoCloud tags");
                            }
                        });
                    });
                });
    }

    /**
     * Stages the downloaded file under filesDir/cache/nanocloud_share (declared in provider_paths.xml)
     * and launches Android's native ACTION_SEND share sheet.
     */
    public static boolean shareLocalFileViaOs(
            Context context,
            File sourceFile,
            String displayName,
            String mimeType
    ) {
        if (context == null || sourceFile == null || !sourceFile.exists()) {
            return false;
        }
        try {
            File shareDir = new File(context.getFilesDir(), "cache/nanocloud_share");
            if (!shareDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                shareDir.mkdirs();
            }
            String safeName = (displayName != null && !displayName.isEmpty())
                    ? displayName.replace('/', '_').replace('\\', '_')
                    : sourceFile.getName();
            File stagedFile = new File(shareDir, safeName);
            copyFile(sourceFile, stagedFile);

            Uri uri = FileProvider.getUriForFile(
                    context,
                    ApplicationLoader.getApplicationId() + ".provider",
                    stagedFile);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType((mimeType != null && !mimeType.isEmpty()) ? mimeType : "*/*");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, "Share " + safeName);
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static TLObject buildResolvePhoneReq(String phone) {
        TLRPC.TL_contacts_resolvePhone req = new TLRPC.TL_contacts_resolvePhone();
        req.phone = phone.replaceAll("[\\s\\-()]", "");
        return req;
    }

    private static TLObject buildResolveUsernameReq(String username) {
        TLRPC.TL_contacts_resolveUsername req = new TLRPC.TL_contacts_resolveUsername();
        req.username = username.startsWith("@") ? username.substring(1) : username;
        req.referer = "";
        return req;
    }

    private static String pillarHashTagFor(NanoCloudProtocol.StoragePillar pillar) {
        if (pillar == NanoCloudProtocol.StoragePillar.PHOTOS) return NanoCloudProtocol.HASH_PHOTOS;
        if (pillar == NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP) return NanoCloudProtocol.HASH_FULL_PC;
        return NanoCloudProtocol.HASH_DRIVE;
    }

    private static byte[] readAllBytes(File file) {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (Exception ignored) {
            return null;
        }
    }

    private static void copyFile(File src, File dst) throws Exception {
        if (src.getCanonicalPath().equals(dst.getCanonicalPath())) return;
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
    }
}
