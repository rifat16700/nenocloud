/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include <QtCore/QString>
#include <optional>

namespace NanoCloud {

// Saved Messages protocol tags (mirrors docs/PROTOCOL_SPEC.md & Android NanoCloudProtocol.java).
inline constexpr auto kTagDeviceRegistry = "#device_registry";
inline constexpr auto kTagBackupPrefix = "#nc|";
inline constexpr auto kTagDrivePrefix = "#nc_drive|";
inline constexpr auto kTagFolderRegistry = "#folder_registry|";
inline constexpr auto kTagMasterIndex = "#nanocloud_index";
inline constexpr auto kIndexFileName = "nanocloud-index.json";

// Safely below Telegram's 2 GB free-tier single-file limit; >1.9 GB splits into 1.5 GB chunks.
inline constexpr qint64 kSplitThresholdBytes = 1900LL * 1024LL * 1024LL;
inline constexpr qint64 kChunkSizeBytes = 1536LL * 1024LL * 1024LL;

struct ParsedEntry {
	QString prefix;
	QString deviceId;
	qint64 serial = 0;
	QString type;
	QString dateCompact;
	QString shortPath;
	QString drivePath;
	int partIndex = 0;
	int partTotal = 0;
	QString chunkGroupId;
};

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
	const QString &chunkGroupId = QString());

[[nodiscard]] std::optional<ParsedEntry> ParseCaption(const QString &caption);

} // namespace NanoCloud
