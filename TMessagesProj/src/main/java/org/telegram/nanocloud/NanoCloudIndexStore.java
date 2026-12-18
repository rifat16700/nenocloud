package org.telegram.nanocloud;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Per-pillar index engine (Photos, Drive, FullPcBackup) mirroring Windows nanocloud_index_store.
 * Supports Three-Way Merge, Tombstones, Zero-Delete Recycle Bin (#deleted),
 * atomic disk persistence, and Original-Path Restore conflict resolution.
 */
public final class NanoCloudIndexStore {

    public static final class FilePart {
        public long msgId;
        public long size;

        public FilePart() {}

        public FilePart(long msgId, long size) {
            this.msgId = msgId;
            this.size = size;
        }
    }

    public static final class IndexNode {
        public String path = "/";
        public String origPath = "";
        public String deviceId = "";
        public long serial;
        public String category = "d";
        public String type = "file";
        public long size;
        public long mtime;
        public long ctime;
        public long deletedAt;
        public String partialHash = "";
        public String chunkGroupId = "";
        public boolean isAutoSync;
        public boolean isDeleted;
        public final List<FilePart> parts = new ArrayList<>();

        public boolean isDir() {
            return "dir".equals(type);
        }

        public IndexNode copy() {
            IndexNode n = new IndexNode();
            n.path = path;
            n.origPath = origPath;
            n.deviceId = deviceId;
            n.serial = serial;
            n.category = category;
            n.type = type;
            n.size = size;
            n.mtime = mtime;
            n.ctime = ctime;
            n.deletedAt = deletedAt;
            n.partialHash = partialHash;
            n.chunkGroupId = chunkGroupId;
            n.isAutoSync = isAutoSync;
            n.isDeleted = isDeleted;
            for (FilePart p : parts) {
                n.parts.add(new FilePart(p.msgId, p.size));
            }
            return n;
        }
    }

    private final NanoCloudProtocol.StoragePillar pillar;
    private final File localFile;
    private long rev;
    private final Map<String, IndexNode> nodes = new HashMap<>();
    private final Map<String, Set<String>> children = new HashMap<>();
    private final Map<String, IndexNode> deletedNodes = new HashMap<>();
    private final Map<String, Long> tombstones = new HashMap<>();

    public NanoCloudIndexStore(NanoCloudProtocol.StoragePillar pillar, File localFile) {
        this.pillar = pillar;
        this.localFile = localFile;
        reset();
    }

    public NanoCloudProtocol.StoragePillar getPillar() {
        return pillar;
    }

    public long getRevision() {
        return rev;
    }

    public static String normalizePath(String raw) {
        if (raw == null || raw.isEmpty()) return "/";
        String p = raw.replace('\\', '/');
        List<String> stack = new ArrayList<>();
        for (String seg : p.split("/")) {
            if (seg.isEmpty() || ".".equals(seg)) continue;
            if ("..".equals(seg)) {
                if (!stack.isEmpty()) stack.remove(stack.size() - 1);
            } else {
                stack.add(seg);
            }
        }
        StringBuilder sb = new StringBuilder("/");
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) sb.append('/');
            sb.append(stack.get(i));
        }
        return sb.toString();
    }

    public static String keyOf(String raw) {
        return normalizePath(raw).toLowerCase(Locale.ROOT);
    }

    public static String parentOf(String raw) {
        String n = normalizePath(raw);
        int idx = n.lastIndexOf('/');
        return idx <= 0 ? "/" : n.substring(0, idx);
    }

    public static String baseOf(String raw) {
        String n = normalizePath(raw);
        int idx = n.lastIndexOf('/');
        return n.substring(idx + 1);
    }

    public static String recycleKeyFor(IndexNode node) {
        return keyOf(node.path) + "@" + node.deletedAt + "#" + node.serial;
    }

    private void reset() {
        nodes.clear();
        children.clear();
        deletedNodes.clear();
        tombstones.clear();
        rev = 0;

        long now = System.currentTimeMillis();
        IndexNode root = new IndexNode();
        root.path = "/";
        root.type = "dir";
        root.mtime = now;
        root.ctime = now;
        nodes.put("/", root);
        children.put("/", new HashSet<>());
    }

    private void insertNode(IndexNode node) {
        String k = keyOf(node.path);
        String pk = keyOf(parentOf(node.path));
        if (!"/".equals(k) && !nodes.containsKey(pk)) {
            mkdirp(parentOf(node.path), true);
        }
        nodes.put(k, node);
        if (!"/".equals(k)) {
            Set<String> set = children.get(pk);
            if (set == null) {
                set = new HashSet<>();
                children.put(pk, set);
            }
            set.add(k);
        }
        if (node.isDir() && !children.containsKey(k)) {
            children.put(k, new HashSet<>());
        }
    }

    private void removeNodeInternal(String key) {
        if ("/".equals(key)) return;
        IndexNode existing = nodes.remove(key);
        if (existing == null) return;
        String pk = keyOf(parentOf(existing.path));
        Set<String> parentKids = children.get(pk);
        if (parentKids != null) {
            parentKids.remove(key);
        }
        children.remove(key);
    }

    public synchronized boolean loadFromDisk() {
        if (localFile == null || !localFile.exists()) {
            return false;
        }
        try (FileInputStream fis = new FileInputStream(localFile);
             ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = fis.read(buf)) != -1) {
                bos.write(buf, 0, r);
            }
            return fromJsonString(new String(bos.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception ignored) {
            return false;
        }
    }

    public synchronized boolean saveToDiskAtomic() {
        if (localFile == null) return false;
        try {
            File parent = localFile.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            File tmp = new File(localFile.getAbsolutePath() + ".tmp");
            byte[] data = toJsonString().getBytes(StandardCharsets.UTF_8);
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(data);
                fos.getFD().sync();
            }
            if (localFile.exists() && !localFile.delete()) {
                // If delete fails, still try renameTo below.
            }
            return tmp.renameTo(localFile);
        } catch (Exception ignored) {
            return false;
        }
    }

    public synchronized String toJsonString() {
        try {
            JSONArray nodesArr = new JSONArray();
            for (Map.Entry<String, IndexNode> e : nodes.entrySet()) {
                if ("/".equals(e.getKey())) continue;
                nodesArr.put(nodeToJson(e.getValue()));
            }

            JSONArray deletedArr = new JSONArray();
            for (IndexNode dn : deletedNodes.values()) {
                deletedArr.put(nodeToJson(dn));
            }

            JSONObject tombsObj = new JSONObject();
            for (Map.Entry<String, Long> e : tombstones.entrySet()) {
                tombsObj.put(e.getKey(), e.getValue());
            }

            JSONObject root = new JSONObject();
            root.put("app", "nanocloud");
            root.put("pillar", pillarName(pillar));
            root.put("version", 2);
            root.put("rev", rev);
            root.put("savedAt", System.currentTimeMillis());
            root.put("nodes", nodesArr);
            root.put("deletedNodes", deletedArr);
            root.put("tombstones", tombsObj);
            return root.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    public synchronized boolean fromJsonString(String json) {
        try {
            JSONObject root = new JSONObject(json);
            reset();
            rev = root.optLong("rev", 0L);

            List<IndexNode> list = new ArrayList<>();
            JSONArray arr = root.optJSONArray("nodes");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    IndexNode n = nodeFromJson(arr.getJSONObject(i));
                    if ("/".equals(n.path)) continue;
                    if (n.isDeleted) {
                        deletedNodes.put(recycleKeyFor(n), n);
                    } else {
                        list.add(n);
                    }
                }
            }
            Collections.sort(list, Comparator.comparingInt(a -> a.path.length()));
            for (IndexNode n : list) {
                insertNode(n);
            }

            JSONArray deletedArr = root.optJSONArray("deletedNodes");
            if (deletedArr != null) {
                for (int i = 0; i < deletedArr.length(); i++) {
                    IndexNode dn = nodeFromJson(deletedArr.getJSONObject(i));
                    dn.isDeleted = true;
                    if (!"/".equals(dn.path)) {
                        deletedNodes.put(recycleKeyFor(dn), dn);
                    }
                }
            }

            JSONObject tombsObj = root.optJSONObject("tombstones");
            if (tombsObj != null) {
                Iterator<String> keys = tombsObj.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    tombstones.put(k, tombsObj.optLong(k, 0L));
                }
            }
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    public synchronized IndexNode get(String path) {
        IndexNode n = nodes.get(keyOf(path));
        return n != null ? n.copy() : null;
    }

    public synchronized List<IndexNode> listActive(String dirPath) {
        List<IndexNode> out = new ArrayList<>();
        Set<String> kids = children.get(keyOf(dirPath));
        if (kids == null) return out;
        for (String ck : kids) {
            IndexNode n = nodes.get(ck);
            if (n != null && !n.isDeleted) {
                out.add(n.copy());
            }
        }
        Collections.sort(out, (a, b) -> {
            if (a.isDir() != b.isDir()) return a.isDir() ? -1 : 1;
            return a.path.compareToIgnoreCase(b.path);
        });
        return out;
    }

    public synchronized List<IndexNode> listRecycleBin() {
        List<IndexNode> out = new ArrayList<>();
        for (IndexNode dn : deletedNodes.values()) {
            out.add(dn.copy());
        }
        Collections.sort(out, (a, b) -> Long.compare(b.deletedAt, a.deletedAt));
        return out;
    }

    public synchronized IndexNode mkdirp(String path, boolean silent) {
        String n = normalizePath(path);
        String k = keyOf(n);
        if ("/".equals(k)) {
            return nodes.get("/").copy();
        }
        IndexNode existing = nodes.get(k);
        if (existing != null) {
            return existing.copy();
        }
        mkdirp(parentOf(n), true);
        long now = System.currentTimeMillis();
        IndexNode dir = new IndexNode();
        dir.path = n;
        dir.type = "dir";
        dir.mtime = now;
        dir.ctime = now;
        insertNode(dir);
        tombstones.remove(k);
        rev++;
        if (!silent) {
            saveToDiskAtomic();
        }
        return dir.copy();
    }

    public synchronized List<FilePart> putFile(IndexNode input) {
        IndexNode node = input.copy();
        node.path = normalizePath(node.path);
        node.type = "file";
        node.isDeleted = false;
        node.deletedAt = 0;
        long now = System.currentTimeMillis();
        if (node.mtime == 0) node.mtime = now;
        if (node.ctime == 0) node.ctime = now;

        mkdirp(parentOf(node.path), true);
        String k = keyOf(node.path);
        List<FilePart> oldParts = new ArrayList<>();
        IndexNode old = nodes.get(k);
        if (old != null) {
            oldParts.addAll(old.parts);
            node.ctime = old.ctime;
        }
        insertNode(node);
        tombstones.remove(k);
        rev++;
        return oldParts;
    }

    public synchronized boolean move(String fromPath, String toPath, boolean overwrite) {
        IndexNode src = nodes.get(keyOf(fromPath));
        if (src == null) return false;
        String srcPath = src.path;
        String dst = normalizePath(toPath);
        String srcKey = keyOf(srcPath);
        String dstKey = keyOf(dst);
        if ("/".equals(srcKey) || "/".equals(dstKey)) return false;
        if ((dstKey + "/").startsWith(srcKey + "/") && !dstKey.equals(srcKey)) {
            return false;
        }
        if (nodes.containsKey(dstKey) && !dstKey.equals(srcKey)) {
            if (!overwrite) return false;
            softDelete(dst);
        }

        mkdirp(parentOf(dst), true);
        List<IndexNode> subtree = new ArrayList<>();
        collectSubtree(srcKey, subtree);

        long now = System.currentTimeMillis();
        for (IndexNode nd : subtree) {
            String k = keyOf(nd.path);
            removeNodeInternal(k);
            tombstones.put(k, now);
        }
        for (IndexNode nd : subtree) {
            IndexNode moved = nd.copy();
            moved.path = normalizePath(dst + nd.path.substring(srcPath.length()));
            moved.mtime = now;
            insertNode(moved);
            tombstones.remove(keyOf(moved.path));
        }
        rev++;
        return true;
    }

    public synchronized boolean softDelete(String path) {
        String rootKey = keyOf(path);
        if ("/".equals(rootKey) || !nodes.containsKey(rootKey)) {
            return false;
        }
        List<IndexNode> subtree = new ArrayList<>();
        collectSubtree(rootKey, subtree);
        long now = System.currentTimeMillis();
        for (int i = subtree.size() - 1; i >= 0; i--) {
            IndexNode node = subtree.get(i).copy();
            String k = keyOf(node.path);
            if (!node.isDir()) {
                node.isDeleted = true;
                node.deletedAt = now;
                deletedNodes.put(recycleKeyFor(node), node);
            }
            removeNodeInternal(k);
            tombstones.put(k, now);
        }
        rev++;
        return true;
    }

    public synchronized String restore(String recycleKeyOrPath, boolean overwrite) {
        String foundKey = null;
        if (deletedNodes.containsKey(recycleKeyOrPath)) {
            foundKey = recycleKeyOrPath;
        } else {
            String targetKey = keyOf(recycleKeyOrPath);
            long newest = -1L;
            for (Map.Entry<String, IndexNode> e : deletedNodes.entrySet()) {
                if (keyOf(e.getValue().path).equals(targetKey) && e.getValue().deletedAt > newest) {
                    newest = e.getValue().deletedAt;
                    foundKey = e.getKey();
                }
            }
        }
        if (foundKey == null) return "";

        IndexNode node = deletedNodes.remove(foundKey);
        String resolvedPath = NanoCloudProtocol.resolveRestoreConflictPath(
                node.path,
                overwrite,
                candidate -> nodes.containsKey(keyOf(candidate))
        );
        node.path = normalizePath(resolvedPath);
        node.isDeleted = false;
        node.deletedAt = 0;
        node.mtime = System.currentTimeMillis();
        putFile(node);
        return node.path;
    }

    public synchronized IndexNode findBySerial(String deviceId, long serial) {
        for (IndexNode n : nodes.values()) {
            if (!n.isDir() && deviceId.equals(n.deviceId) && n.serial == serial) {
                return n.copy();
            }
        }
        for (IndexNode dn : deletedNodes.values()) {
            if (deviceId.equals(dn.deviceId) && dn.serial == serial) {
                return dn.copy();
            }
        }
        return null;
    }

    public synchronized IndexNode findDuplicate(long size, String partialHash) {
        if (size <= 0 || partialHash == null || partialHash.isEmpty()) return null;
        for (IndexNode n : nodes.values()) {
            if (!n.isDir() && n.size == size && partialHash.equals(n.partialHash)) {
                return n.copy();
            }
        }
        return null;
    }

    public synchronized boolean mergeRemote(byte[] remoteJsonBytes) {
        if (remoteJsonBytes == null || remoteJsonBytes.length == 0) {
            return false;
        }
        return mergeRemote(new String(remoteJsonBytes, StandardCharsets.UTF_8));
    }

    public synchronized boolean mergeRemote(String remoteJson) {
        NanoCloudIndexStore remote = new NanoCloudIndexStore(pillar, null);
        if (!remote.fromJsonString(remoteJson)) {
            return false;
        }
        boolean changed = false;

        for (Map.Entry<String, Long> e : remote.tombstones.entrySet()) {
            String k = e.getKey();
            long remoteTombAt = e.getValue();
            Long localTomb = tombstones.get(k);
            if (localTomb == null || remoteTombAt > localTomb) {
                tombstones.put(k, remoteTombAt);
                IndexNode localNode = nodes.get(k);
                if (localNode != null && localNode.mtime < remoteTombAt) {
                    removeNodeInternal(k);
                    changed = true;
                }
            }
        }

        List<IndexNode> remoteNodes = new ArrayList<>();
        for (Map.Entry<String, IndexNode> e : remote.nodes.entrySet()) {
            if (!"/".equals(e.getKey())) {
                remoteNodes.add(e.getValue());
            }
        }
        Collections.sort(remoteNodes, Comparator.comparingInt(a -> a.path.length()));

        for (IndexNode rn : remoteNodes) {
            String k = keyOf(rn.path);
            Long tombAt = tombstones.get(k);
            if (tombAt != null && tombAt >= rn.mtime) {
                continue;
            }
            IndexNode localNode = nodes.get(k);
            if (localNode == null || rn.mtime > localNode.mtime) {
                insertNode(rn.copy());
                tombstones.remove(k);
                changed = true;
            }
        }

        for (Map.Entry<String, IndexNode> e : remote.deletedNodes.entrySet()) {
            IndexNode dn = e.getValue();
            IndexNode active = nodes.get(keyOf(dn.path));
            if (active != null && active.mtime > dn.deletedAt) {
                continue;
            }
            if (!deletedNodes.containsKey(e.getKey())) {
                deletedNodes.put(e.getKey(), dn.copy());
                changed = true;
            }
        }

        if (changed || remote.rev > rev) {
            rev = Math.max(rev, remote.rev) + 1;
        }
        return changed;
    }

    private void collectSubtree(String key, List<IndexNode> out) {
        IndexNode n = nodes.get(key);
        if (n == null) return;
        out.add(n);
        if (n.isDir()) {
            Set<String> kids = children.get(key);
            if (kids != null) {
                for (String ck : new ArrayList<>(kids)) {
                    collectSubtree(ck, out);
                }
            }
        }
    }

    private static String pillarName(NanoCloudProtocol.StoragePillar pillar) {
        if (pillar == NanoCloudProtocol.StoragePillar.PHOTOS) return "photos";
        if (pillar == NanoCloudProtocol.StoragePillar.FULL_PC_BACKUP) return "fullpc";
        return "drive";
    }

    private static JSONObject nodeToJson(IndexNode n) throws Exception {
        JSONObject obj = new JSONObject();
        obj.put("path", n.path);
        if (!n.origPath.isEmpty()) obj.put("origPath", n.origPath);
        if (!n.deviceId.isEmpty()) obj.put("deviceId", n.deviceId);
        if (n.serial != 0) obj.put("serial", n.serial);
        obj.put("category", n.category);
        obj.put("type", n.type);
        obj.put("size", n.size);
        obj.put("mtime", n.mtime);
        obj.put("ctime", n.ctime);
        if (n.deletedAt != 0) obj.put("deletedAt", n.deletedAt);
        if (!n.partialHash.isEmpty()) obj.put("partialHash", n.partialHash);
        if (!n.chunkGroupId.isEmpty()) obj.put("chunkGroupId", n.chunkGroupId);
        if (n.isAutoSync) obj.put("isAutoSync", true);
        if (n.isDeleted) obj.put("isDeleted", true);
        if (!n.parts.isEmpty()) {
            JSONArray arr = new JSONArray();
            for (FilePart p : n.parts) {
                JSONObject po = new JSONObject();
                po.put("msgId", p.msgId);
                po.put("size", p.size);
                arr.put(po);
            }
            obj.put("parts", arr);
        }
        return obj;
    }

    private static IndexNode nodeFromJson(JSONObject obj) {
        IndexNode n = new IndexNode();
        n.path = normalizePath(obj.optString("path", "/"));
        n.origPath = obj.optString("origPath", "");
        n.deviceId = obj.optString("deviceId", "");
        n.serial = obj.optLong("serial", 0L);
        n.category = obj.optString("category", "d");
        n.type = obj.optString("type", "file");
        n.size = obj.optLong("size", 0L);
        n.mtime = obj.optLong("mtime", 0L);
        n.ctime = obj.optLong("ctime", 0L);
        n.deletedAt = obj.optLong("deletedAt", 0L);
        n.partialHash = obj.optString("partialHash", "");
        n.chunkGroupId = obj.optString("chunkGroupId", "");
        n.isAutoSync = obj.optBoolean("isAutoSync", false);
        n.isDeleted = obj.optBoolean("isDeleted", false);
        JSONArray arr = obj.optJSONArray("parts");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject po = arr.optJSONObject(i);
                if (po == null) continue;
                long msgId = po.optLong("msgId", 0L);
                long sz = po.optLong("size", 0L);
                if (msgId != 0L) {
                    n.parts.add(new FilePart(msgId, sz));
                }
            }
        }
        return n;
    }
}
