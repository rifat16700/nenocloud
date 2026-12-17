/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#include "nanocloud/nanocloud_protocol.h"

#include <QtCore/QDateTime>
#include <QtCore/QStringList>

namespace NanoCloud {
namespace {

constexpr int kMaxShortPathLength = 760;

[[nodiscard]] QString NormalizeCategoryType(const QString &categoryType) {
	if (categoryType == u"gallery"_q || categoryType == u"g"_q) {
		return u"g"_q;
	}
	if (categoryType == u"files"_q || categoryType == u"f"_q) {
		return u"f"_q;
	}
	if (categoryType == u"audio"_q || categoryType == u"a"_q) {
		return u"a"_q;
	}
	return u"d"_q;
}

} // namespace

QString BuildDeviceRegistryCaption(
		const QString &deviceId,
		const QString &deviceName) {
	return u"%1 #%2 Name: %3"_q
		.arg(QString::fromLatin1(kTagDeviceRegistry))
		.arg(deviceId)
		.arg(deviceName);
}

QString BuildFolderRegistryCaption(const QString &virtualFolderPath) {
	return QString::fromLatin1(kTagFolderRegistry) + virtualFolderPath;
}

QString BuildFileCaption(
		const QString &deviceId,
		qint64 serial,
		const QString &categoryType,
		qint64 timestampMs,
		const QString &localPath,
		const QString &drivePath,
		int partIndex,
		int partTotal,
		const QString &chunkGroupId) {
	const auto typeCode = NormalizeCategoryType(categoryType);
	const auto dateCompact = QDateTime::fromMSecsSinceEpoch(timestampMs)
		.toString(u"yyyyMMdd'T'HHmmss"_q);

	auto shortPath = localPath;
	shortPath.replace('\\', '/');
	if (shortPath.size() > kMaxShortPathLength) {
		shortPath = shortPath.right(kMaxShortPathLength);
	}

	const bool isDrive = !drivePath.isEmpty();
	QString caption = (isDrive
		? QString::fromLatin1(kTagDrivePrefix)
		: QString::fromLatin1(kTagBackupPrefix))
		+ deviceId + '|'
		+ QString::number(serial) + '|'
		+ typeCode + '|'
		+ dateCompact + '|'
		+ shortPath;

	if (isDrive) {
		caption += u"|drive:"_q + drivePath;
	}
	if (partTotal > 1 && !chunkGroupId.isEmpty()) {
		caption += u"|part:%1/%2|cid:%3"_q
			.arg(partIndex)
			.arg(partTotal)
			.arg(chunkGroupId);
	}
	return caption;
}

std::optional<ParsedEntry> ParseCaption(const QString &caption) {
	const bool isDrive = caption.startsWith(QLatin1String(kTagDrivePrefix));
	const bool isBackup = caption.startsWith(QLatin1String(kTagBackupPrefix));
	if (!isDrive && !isBackup) {
		return std::nullopt;
	}

	const auto parts = caption.split('|');
	if (parts.size() < 6) {
		return std::nullopt;
	}

	ParsedEntry entry;
	entry.prefix = parts[0];
	entry.deviceId = parts[1];
	entry.serial = parts[2].toLongLong();
	entry.type = parts[3];
	entry.dateCompact = parts[4];
	entry.shortPath = parts[5];

	for (int i = 6; i < parts.size(); ++i) {
		const auto &token = parts[i];
		if (token.startsWith(u"drive:"_q)) {
			entry.drivePath = token.mid(6);
		} else if (token.startsWith(u"part:"_q)) {
			const auto frac = token.mid(5).split('/');
			if (frac.size() == 2) {
				entry.partIndex = frac[0].toInt();
				entry.partTotal = frac[1].toInt();
			}
		} else if (token.startsWith(u"cid:"_q)) {
			entry.chunkGroupId = token.mid(4);
		}
	}
	return entry;
}

} // namespace NanoCloud
