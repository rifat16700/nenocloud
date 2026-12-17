package org.telegram.nanocloud;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Shared NanoCloud Saved Messages & chunking protocol constants and caption helpers.
 * Mirrors docs/PROTOCOL_SPEC.md and Windows nanocloud_protocol.h.
 */
public final class NanoCloudProtocol {

    private NanoCloudProtocol() {}

    public static final String TAG_DEVICE_REGISTRY = "#device_registry";
    public static final String TAG_BACKUP_PREFIX = "#nc|";
    public static final String TAG_DRIVE_PREFIX = "#nc_drive|";
    public static final String TAG_FOLDER_REGISTRY = "#folder_registry|";
    public static final String TAG_MASTER_INDEX = "#nanocloud_index";
    public static final String INDEX_FILE_NAME = "nanocloud-index.json";

    // Safely below Telegram's 2 GB free-tier single-file limit; >1.9 GB splits into 1.5 GB chunks.
    public static final long SPLIT_THRESHOLD_BYTES = 1900L * 1024L * 1024L;
    public static final long CHUNK_SIZE_BYTES = 1536L * 1024L * 1024L;
    private static final int MAX_SHORT_PATH_LENGTH = 760;

    public static final class ParsedEntry {
        public String prefix;
        public String deviceId;
        public long serial;
        public String type;
        public String dateCompact;
        public String shortPath;
        public String drivePath;
        public int partIndex;
        public int partTotal;
        public String chunkGroupId;
    }

    public static String buildDeviceRegistryCaption(String deviceId, String deviceName) {
        return TAG_DEVICE_REGISTRY + " #" + deviceId + " Name: " + deviceName;
    }

    public static String buildFolderRegistryCaption(String virtualFolderPath) {
        return TAG_FOLDER_REGISTRY + virtualFolderPath;
    }

    /**
     * Builds a single-line pipe-delimited caption matching NCloud's #nc| / #nc_drive| format,
     * with optional >1.9 GB chunk metadata (|part:i/N|cid:id).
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
        String typeCode = normalizeCategoryType(categoryType);
        String dateCompact = new SimpleDateFormat("yyyyMMdd'T'HHmmss", Locale.US)
                .format(new Date(timestampMs));

        String shortPath = localPath == null ? "" : localPath.replace('\\', '/');
        shortPath = shortPath.replaceFirst("^/storage/emulated/\\d+/", "");
        if (shortPath.length() > MAX_SHORT_PATH_LENGTH) {
            shortPath = shortPath.substring(shortPath.length() - MAX_SHORT_PATH_LENGTH);
        }

        boolean isDrive = drivePath != null && !drivePath.isEmpty();
        StringBuilder sb = new StringBuilder();
        sb.append(isDrive ? TAG_DRIVE_PREFIX : TAG_BACKUP_PREFIX)
                .append(deviceId).append('|')
                .append(serial).append('|')
                .append(typeCode).append('|')
                .append(dateCompact).append('|')
                .append(shortPath);

        if (isDrive) {
            sb.append("|drive:").append(drivePath);
        }
        if (partTotal > 1 && chunkGroupId != null && !chunkGroupId.isEmpty()) {
            sb.append("|part:").append(partIndex).append('/').append(partTotal)
                    .append("|cid:").append(chunkGroupId);
        }
        return sb.toString();
    }

    public static ParsedEntry parseCaption(String caption) {
        if (caption == null) {
            return null;
        }
        boolean isDrive = caption.startsWith(TAG_DRIVE_PREFIX);
        boolean isBackup = caption.startsWith(TAG_BACKUP_PREFIX);
        if (!isDrive && !isBackup) {
            return null;
        }
        String[] parts = caption.split("\\|");
        if (parts.length < 6) {
            return null;
        }

        ParsedEntry entry = new ParsedEntry();
        entry.prefix = parts[0];
        entry.deviceId = parts[1];
        try {
            entry.serial = Long.parseLong(parts[2]);
        } catch (NumberFormatException e) {
            entry.serial = 0L;
        }
        entry.type = parts[3];
        entry.dateCompact = parts[4];
        entry.shortPath = parts[5];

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

    private static String normalizeCategoryType(String categoryType) {
        if ("gallery".equals(categoryType) || "g".equals(categoryType)) return "g";
        if ("files".equals(categoryType) || "f".equals(categoryType)) return "f";
        if ("audio".equals(categoryType) || "a".equals(categoryType)) return "a";
        return "d";
    }
}
