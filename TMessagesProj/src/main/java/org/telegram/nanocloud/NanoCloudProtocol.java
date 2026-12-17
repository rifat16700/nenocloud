package org.telegram.nanocloud;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Shared NanoCloud Saved Messages & Dedicated Channel protocol constants and caption helpers.
 * Mirrors docs/PROTOCOL_SPEC.md and Windows nanocloud_protocol.h/.cpp.
 */
public final class NanoCloudProtocol {

    private NanoCloudProtocol() {}

    public enum StoragePillar {
        PHOTOS,
        DRIVE,
        FULL_PC_BACKUP
    }

    public interface PathExistsChecker {
        boolean exists(String candidatePath);
    }

    public static final String TAG_DEVICE_REGISTRY = "#device_registry";
    public static final String TAG_BACKUP_PREFIX = "#nc|";
    public static final String TAG_DRIVE_PREFIX = "#nc_drive|";
    public static final String TAG_FULL_PC_PREFIX = "#nc_fullpc|";
    public static final String TAG_FOLDER_REGISTRY = "#folder_registry|";
    public static final String MAP_TAG_PHOTOS = "#map_photos";
    public static final String MAP_TAG_DRIVE = "#map_drive";
    public static final String MAP_TAG_FULL_PC = "#map_fullpc";
    public static final String MAP_FILE_PHOTOS = "nanocloud-photos-map.json";
    public static final String MAP_FILE_DRIVE = "nanocloud-drive-map.json";
    public static final String MAP_FILE_FULL_PC = "nanocloud-fullpc-map.json";

    // Shortcut hashtags for filtering & zero-delete soft-delete state.
    public static final String HASH_PHOTOS = "#photos";
    public static final String HASH_DRIVE = "#drive";
    public static final String HASH_FULL_PC = "#fullpc";
    public static final String HASH_AUTO_SYNC = "#autosync";
    public static final String HASH_MANUAL = "#manual";
    public static final String HASH_DELETED = "#deleted";

    // Safely below Telegram's 2 GB free-tier single-file limit; >1.9 GB splits into 1.5 GB chunks.
    public static final long SPLIT_THRESHOLD_BYTES = 1900L * 1024L * 1024L;
    public static final long CHUNK_SIZE_BYTES = 1536L * 1024L * 1024L;
    private static final int MAX_SHORT_PATH_LENGTH = 720;

    public static final class ParsedEntry {
        public String prefix;
        public StoragePillar pillar = StoragePillar.PHOTOS;
        public String deviceId;
        public long serial;
        public String type;
        public String dateCompact;
        public String shortPath;
        public String drivePath;
        public int partIndex;
        public int partTotal;
        public String chunkGroupId;
        public final List<String> hashtags = new ArrayList<>();
        public boolean isAutoSync;
        public boolean isDeleted;
    }

    public static String mapFileNameFor(StoragePillar pillar) {
        if (pillar == StoragePillar.PHOTOS) return MAP_FILE_PHOTOS;
        if (pillar == StoragePillar.FULL_PC_BACKUP) return MAP_FILE_FULL_PC;
        return MAP_FILE_DRIVE;
    }

    public static String mapTagFor(StoragePillar pillar) {
        if (pillar == StoragePillar.PHOTOS) return MAP_TAG_PHOTOS;
        if (pillar == StoragePillar.FULL_PC_BACKUP) return MAP_TAG_FULL_PC;
        return MAP_TAG_DRIVE;
    }

    public static String sanitizePipeField(String value) {
        if (value == null) return "";
        return value.replace('|', '_').replace('\r', ' ').replace('\n', ' ');
    }

    public static String buildDeviceRegistryCaption(String deviceId, String deviceName) {
        return TAG_DEVICE_REGISTRY + " #" + sanitizePipeField(deviceId) + " Name: " + sanitizePipeField(deviceName);
    }

    public static String buildFolderRegistryCaption(String virtualFolderPath) {
        return TAG_FOLDER_REGISTRY + sanitizePipeField(virtualFolderPath) + " " + HASH_DRIVE;
    }

    /**
     * Backward-compatible overload defaulting to Photos/Drive based on drivePath.
     */
    public static String buildFileCaption(
            String deviceId,
            long serial,
            String categoryType,
            long timestampMs,
            String localPath,
            String drivePath,
            int partIndex,
            int partTotal,
            String chunkGroupId
    ) {
        StoragePillar pillar = (drivePath != null && !drivePath.isEmpty())
                ? StoragePillar.DRIVE
                : StoragePillar.PHOTOS;
        return buildFileCaption(
                deviceId, serial, categoryType, timestampMs, localPath, drivePath,
                partIndex, partTotal, chunkGroupId, pillar, false, false, false
        );
    }

    /**
     * Builds a single-line pipe-delimited caption with sanitized fields and shortcut hashtags.
     */
    public static String buildFileCaption(
            String deviceId,
            long serial,
            String categoryType,
            long timestampMs,
            String localPath,
            String drivePath,
            int partIndex,
            int partTotal,
            String chunkGroupId,
            StoragePillar pillar,
            boolean isAutoSync,
            boolean includePhotosTag,
            boolean isDeleted
    ) {
        String typeCode = normalizeCategoryType(categoryType);
        String dateCompact = new SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US)
                .format(new Date(timestampMs));

        String shortPath = sanitizePipeField(localPath).replace('\\', '/');
        shortPath = shortPath.replaceFirst("^/storage/emulated/\\d+/", "");
        if (shortPath.length() > MAX_SHORT_PATH_LENGTH) {
            shortPath = shortPath.substring(shortPath.length() - MAX_SHORT_PATH_LENGTH);
        }

        String cleanDrivePath = sanitizePipeField(drivePath);
        boolean hasDrivePath = !cleanDrivePath.isEmpty();
        StoragePillar effectivePillar = pillar;
        if (hasDrivePath && effectivePillar == StoragePillar.PHOTOS) {
            effectivePillar = StoragePillar.DRIVE;
        }

        String prefix = TAG_BACKUP_PREFIX;
        if (effectivePillar == StoragePillar.FULL_PC_BACKUP) {
            prefix = TAG_FULL_PC_PREFIX;
        } else if (effectivePillar == StoragePillar.DRIVE || hasDrivePath) {
            prefix = TAG_DRIVE_PREFIX;
        }

        StringBuilder sb = new StringBuilder();
        sb.append(prefix)
                .append(sanitizePipeField(deviceId)).append('|')
                .append(serial).append('|')
                .append(typeCode).append('|')
                .append(dateCompact).append('|')
                .append(shortPath);

        if (hasDrivePath) {
            sb.append("|drive:").append(cleanDrivePath);
        }
        if (partTotal > 1 && chunkGroupId != null && !chunkGroupId.isEmpty()) {
            sb.append("|part:").append(partIndex).append('/').append(partTotal)
                    .append("|cid:").append(sanitizePipeField(chunkGroupId));
        }

        sb.append(' ');
        if (effectivePillar == StoragePillar.FULL_PC_BACKUP) {
            sb.append(HASH_FULL_PC);
        } else if (effectivePillar == StoragePillar.DRIVE) {
            sb.append(HASH_DRIVE);
            if (includePhotosTag || "g".equals(typeCode)) {
                sb.append(' ').append(HASH_PHOTOS);
            }
        } else {
            sb.append(HASH_PHOTOS);
        }
        sb.append(' ').append(isAutoSync ? HASH_AUTO_SYNC : HASH_MANUAL);
        if (isDeleted) {
            sb.append(' ').append(HASH_DELETED);
        }
        return sb.toString();
    }

    public static ParsedEntry parseCaption(String caption) {
        if (caption == null) {
            return null;
        }
        StoragePillar pillar = StoragePillar.PHOTOS;
        if (caption.startsWith(TAG_FULL_PC_PREFIX)) {
            pillar = StoragePillar.FULL_PC_BACKUP;
        } else if (caption.startsWith(TAG_DRIVE_PREFIX)) {
            pillar = StoragePillar.DRIVE;
        } else if (!caption.startsWith(TAG_BACKUP_PREFIX)) {
            return null;
        }

        // Peel known trailing shortcut hashtags from right to left so filenames
        // containing " #1" are never mis-parsed as hashtag boundaries.
        String core = caption;
        List<String> hashtags = new ArrayList<>();
        while (true) {
            int spacePos = core.lastIndexOf(' ');
            if (spacePos <= 0) {
                break;
            }
            String tail = core.substring(spacePos + 1);
            if (!isKnownHashtag(tail)) {
                break;
            }
            hashtags.add(0, tail);
            core = core.substring(0, spacePos);
        }

        String[] parts = core.split("\\|");
        if (parts.length < 6) {
            return null;
        }

        ParsedEntry entry = new ParsedEntry();
        entry.prefix = parts[0];
        entry.pillar = pillar;
        entry.deviceId = parts[1];
        try {
            entry.serial = Long.parseLong(parts[2]);
        } catch (NumberFormatException e) {
            entry.serial = 0L;
        }
        entry.type = parts[3];
        entry.dateCompact = parts[4];
        entry.shortPath = parts[5];
        entry.hashtags.addAll(hashtags);
        entry.isAutoSync = hashtags.contains(HASH_AUTO_SYNC);
        entry.isDeleted = hashtags.contains(HASH_DELETED);

        for (int i = 6; i < parts.length; i++) {
            String token = parts[i];
            if (token.startsWith("drive:")) {
                entry.drivePath = token.substring("drive:".length());
            } else if (token.startsWith("part:")) {
                String[] frac = token.substring("part:".length()).split("/");
                if (frac.length == 2) {
                    try {
                        entry.partIndex = Integer.parseInt(frac[0]);
                        entry.partTotal = Integer.parseInt(frac[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
            } else if (token.startsWith("cid:")) {
                entry.chunkGroupId = token.substring("cid:".length());
            }
        }
        return entry;
    }

    public static String markCaptionDeleted(String caption) {
        if (caption == null) return HASH_DELETED;
        String[] tokens = caption.trim().split("\\s+");
        for (String t : tokens) {
            if (HASH_DELETED.equals(t)) return caption;
        }
        return caption.trim() + " " + HASH_DELETED;
    }

    public static String restoreCaptionFromDeleted(String caption) {
        if (caption == null) return "";
        String[] tokens = caption.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String t : tokens) {
            if (!HASH_DELETED.equals(t)) {
                if (sb.length() > 0) sb.append(' ');
                sb.append(t);
            }
        }
        return sb.toString();
    }

    public static String stripNanoCloudTagsForTelegramShare(String caption) {
        ParsedEntry parsed = parseCaption(caption);
        if (parsed == null || parsed.shortPath == null) {
            return "";
        }
        int slash = parsed.shortPath.lastIndexOf('/');
        return slash >= 0 ? parsed.shortPath.substring(slash + 1) : parsed.shortPath;
    }

    public static String resolveRestoreConflictPath(
            String originalPath,
            boolean overwrite,
            PathExistsChecker existsChecker
    ) {
        if (overwrite || existsChecker == null || !existsChecker.exists(originalPath)) {
            return originalPath;
        }
        int slash = Math.max(originalPath.lastIndexOf('/'), originalPath.lastIndexOf('\\'));
        String dir = slash >= 0 ? originalPath.substring(0, slash + 1) : "";
        String fileName = slash >= 0 ? originalPath.substring(slash + 1) : originalPath;
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        for (int i = 1; i < 10000; i++) {
            String candidate = dir + base + " (" + i + ")" + ext;
            if (!existsChecker.exists(candidate)) {
                return candidate;
            }
        }
        return originalPath;
    }

    private static boolean isKnownHashtag(String tag) {
        return HASH_PHOTOS.equals(tag)
                || HASH_DRIVE.equals(tag)
                || HASH_FULL_PC.equals(tag)
                || HASH_AUTO_SYNC.equals(tag)
                || HASH_MANUAL.equals(tag)
                || HASH_DELETED.equals(tag);
    }

    private static String normalizeCategoryType(String categoryType) {
        if ("gallery".equals(categoryType) || "g".equals(categoryType)) return "g";
        if ("files".equals(categoryType) || "f".equals(categoryType)) return "f";
        if ("audio".equals(categoryType) || "a".equals(categoryType)) return "a";
        return "d";
    }
}
