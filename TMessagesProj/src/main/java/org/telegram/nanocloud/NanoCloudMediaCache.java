package org.telegram.nanocloud;

import android.graphics.drawable.Drawable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.BackupImageView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory MessageObject cache + batched RPC resolver + 3-tier Telegram thumbnail binder
 * (TL_photoStrippedSize blurred -> 320px thumbnail -> full lossless document) so the
 * NanoCloud grid and fullscreen viewer point directly at DrKLO/Telegram's ImageReceiver pipeline.
 */
public final class NanoCloudMediaCache {

    public interface MessageCallback {
        void onMessage(MessageObject messageObject);
    }

    private static final int BATCH_LIMIT = 80;
    private static final long MAX_DIRECT_IMAGE_PREVIEW_BYTES = 15L * 1024L * 1024L;

    private static final ConcurrentHashMap<String, MessageObject> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();

    private NanoCloudMediaCache() {}

    private static String keyOf(int account, long msgId) {
        return account + ":" + msgId;
    }

    public static void cacheMessage(int account, TLRPC.Message msg) {
        if (msg == null || msg.id <= 0) {
            return;
        }
        String key = keyOf(account, msg.id);
        CACHE.put(key, new MessageObject(account, msg, false, false));
        IN_FLIGHT.remove(key);
    }

    public static MessageObject getMessageObject(int account, long msgId) {
        if (msgId <= 0) {
            return null;
        }
        return CACHE.get(keyOf(account, msgId));
    }

    public static void resolveSingleMessage(int account, long msgId, MessageCallback callback) {
        if (msgId <= 0) {
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onMessage(null));
            }
            return;
        }
        MessageObject cached = getMessageObject(account, msgId);
        if (cached != null) {
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onMessage(cached));
            }
            return;
        }

        TLRPC.TL_messages_getMessages req = new TLRPC.TL_messages_getMessages();
        req.id.add((int) msgId);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            MessageObject resolved = null;
            if (error == null && response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
                for (TLRPC.Message msg : res.messages) {
                    if (msg != null && msg.id > 0) {
                        cacheMessage(account, msg);
                        if (msg.id == (int) msgId) {
                            resolved = getMessageObject(account, msgId);
                        }
                    }
                }
            }
            final MessageObject finalResolved = resolved;
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onMessage(finalResolved));
            }
        });
    }

    public static void prefetchMessages(int account, List<Long> msgIds, Runnable onBatchLoaded) {
        if (msgIds == null || msgIds.isEmpty()) {
            return;
        }
        Set<Integer> toFetch = new HashSet<>();
        for (Long idObj : msgIds) {
            if (idObj == null || idObj <= 0) {
                continue;
            }
            String key = keyOf(account, idObj);
            if (!CACHE.containsKey(key) && IN_FLIGHT.add(key)) {
                toFetch.add(idObj.intValue());
                if (toFetch.size() >= BATCH_LIMIT) {
                    break;
                }
            }
        }
        if (toFetch.isEmpty()) {
            return;
        }

        TLRPC.TL_messages_getMessages req = new TLRPC.TL_messages_getMessages();
        req.id.addAll(toFetch);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            boolean loadedAny = false;
            if (error == null && response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages res = (TLRPC.messages_Messages) response;
                for (TLRPC.Message msg : res.messages) {
                    if (msg != null && msg.id > 0) {
                        cacheMessage(account, msg);
                        loadedAny = true;
                    }
                }
            }
            for (Integer id : toFetch) {
                IN_FLIGHT.remove(keyOf(account, id));
            }
            if (loadedAny && onBatchLoaded != null) {
                AndroidUtilities.runOnUIThread(onBatchLoaded);
            }
        });
    }

    /**
     * Binds a cloud-only Saved Messages document onto Telegram's native BackupImageView
     * using 3-tier loading: TL_photoStrippedSize (instant blur) -> 320px thumb -> full original.
     */
    public static boolean bindCloudThumbnail(BackupImageView view, MessageObject mo, boolean fullRes) {
        if (view == null || mo == null) {
            return false;
        }
        TLRPC.Document doc = mo.getDocument();
        if (doc == null) {
            return false;
        }

        TLRPC.PhotoSize stripped = null;
        if (doc.thumbs != null) {
            for (TLRPC.PhotoSize ps : doc.thumbs) {
                if (ps instanceof TLRPC.TL_photoStrippedSize) {
                    stripped = ps;
                    break;
                }
            }
        }
        TLRPC.PhotoSize thumb = doc.thumbs != null
                ? FileLoader.getClosestPhotoSizeWithSize(doc.thumbs, 320)
                : null;

        ImageLocation strippedLoc = stripped != null ? ImageLocation.getForDocument(stripped, doc) : null;
        ImageLocation thumbLoc = thumb != null ? ImageLocation.getForDocument(thumb, doc) : null;

        if (fullRes) {
            view.setImage(
                    ImageLocation.getForDocument(doc),
                    null,
                    thumbLoc,
                    "200_200",
                    strippedLoc,
                    "b",
                    (Drawable) null,
                    mo);
            return true;
        }

        if (thumbLoc != null) {
            view.setImage(
                    thumbLoc,
                    "200_200",
                    strippedLoc,
                    "b",
                    (String) null,
                    0L,
                    0,
                    mo);
            return true;
        }

        if (!MessageObject.isVideoDocument(doc) && doc.size > 0 && doc.size <= MAX_DIRECT_IMAGE_PREVIEW_BYTES) {
            view.setImage(
                    ImageLocation.getForDocument(doc),
                    "200_200",
                    strippedLoc,
                    "b",
                    (String) null,
                    0L,
                    0,
                    mo);
            return true;
        }
        return false;
    }
}
