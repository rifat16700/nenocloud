/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include "base/basic_types.h"

#include <QtCore/QString>
#include <QtCore/QStringList>
#include <optional>

namespace NanoCloud {

// Saved Messages & Dedicated Channel protocol tags (mirrors docs/PROTOCOL_SPEC.md).
inline constexpr auto kTagDeviceRegistry = "#device_registry";
inline constexpr auto kTagBackupPrefix = "#nc|";
inline constexpr auto kTagDrivePrefix = "#nc_drive|";
inline constexpr auto kTagFullPcPrefix = "#nc_fullpc|";
inline constexpr auto kTagFolderRegistry = "#folder_registry|";
inline constexpr auto kMapTagPhotos = "#map_photos";
inline constexpr auto kMapTagDrive = "#map_drive";
inline constexpr auto kMapTagFullPc = "#map_fullpc";
inline constexpr auto kMapFilePhotos = "nanocloud-photos-map.json";
inline constexpr auto kMapFileDrive = "nanocloud-drive-map.json";
inline constexpr auto kMapFileFullPc = "nanocloud-fullpc-map.json";

// Shortcut hashtags for filtering & zero-delete state.
inline constexpr auto kHashPhotos = "#photos";
inline constexpr auto kHashDrive = "#drive";
inline constexpr auto kHashFullPc = "#fullpc";
inline constexpr auto kHashAutoSync = "#autosync";
inline constexpr auto kHashManual = "#manual";
inline constexpr auto kHashDeleted = "#deleted";

// Safely below Telegram's 2 GB free-tier single-file limit; >1.9 GB splits into 1.5 GB chunks.
inline constexpr qint64 kSplitThresholdBytes = 1900LL * 1024LL * 1024LL;
inline constexpr qint64 kChunkSizeBytes = 1536LL * 1024LL * 1024LL;

enum class StoragePillar {
	Photos,
	Drive,
	FullPcBackup,
};

struct ParsedEntry {
	QString prefix;
	StoragePillar pillar = StoragePillar::Photos;
	QString deviceId;
	qint64 serial = 0;
	QString type;
	QString dateCompact;
	QString shortPath;
	QString drivePath;
	int partIndex = 0;
	int partTotal = 0;
	QString chunkGroupId;
	QStringList hashtags;
	bool isAutoSync = false;
	bool isDeleted = false;
};

[[nodiscard]] QString MapFileNameFor(StoragePillar pillar);
[[nodiscard]] QString MapTagFor(StoragePillar pillar);
[[nodiscard]] QString SanitizePipeField(const QString &value);

[[nodiscard]] QString BuildDeviceRegistryCaption(
	const QString &deviceId,
	const QString &deviceName);

[[nodiscard]] QString BuildFolderRegistryCaption(
	const QString &virtualFolderPath);

[[nodiscard]] QString BuildFileCaption(
	const QString &deviceId,
	qint64 serial,
	const QString &categoryType,
	qint64 timestampMs,
	const QString &localPath,
	const QString &drivePath = QString(),
	int partIndex = 0,
	int partTotal = 0,
	const QString &chunkGroupId = QString(),
	StoragePillar pillar = StoragePillar::Photos,
	bool isAutoSync = false,
	bool includePhotosTag = false,
	bool isDeleted = false);

[[nodiscard]] std::optional<ParsedEntry> ParseCaption(const QString &caption);

[[nodiscard]] QString MarkCaptionDeleted(const QString &caption);
[[nodiscard]] QString RestoreCaptionFromDeleted(const QString &caption);
[[nodiscard]] QString StripNanoCloudTagsForTelegramShare(const QString &caption);
[[nodiscard]] QString ResolveRestoreConflictPath(
	const QString &originalPath,
	bool overwrite,
	const Fn<bool(const QString &)> &existsFn);

} // namespace NanoCloud
