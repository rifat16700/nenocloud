/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#include "nanocloud/nanocloud_protocol.h"

#include <QtCore/QDateTime>
#include <QtCore/QFileInfo>

namespace NanoCloud {
namespace {

constexpr int kMaxShortPathLength = 720;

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

QString MapFileNameFor(StoragePillar pillar) {
	switch (pillar) {
	case StoragePillar::Photos:
		return QString::fromLatin1(kMapFilePhotos);
	case StoragePillar::Drive:
		return QString::fromLatin1(kMapFileDrive);
	case StoragePillar::FullPcBackup:
		return QString::fromLatin1(kMapFileFullPc);
	}
	return QString::fromLatin1(kMapFileDrive);
}

QString MapTagFor(StoragePillar pillar) {
	switch (pillar) {
	case StoragePillar::Photos:
		return QString::fromLatin1(kMapTagPhotos);
	case StoragePillar::Drive:
		return QString::fromLatin1(kMapTagDrive);
	case StoragePillar::FullPcBackup:
		return QString::fromLatin1(kMapTagFullPc);
	}
	return QString::fromLatin1(kMapTagDrive);
}

QString SanitizePipeField(const QString &value) {
	auto clean = value;
	clean.replace('|', '_');
	clean.replace('\r', ' ');
	clean.replace('\n', ' ');
	return clean;
}

QString BuildDeviceRegistryCaption(
		const QString &deviceId,
		const QString &deviceName) {
	return u"%1 #%2 Name: %3"_q
		.arg(QString::fromLatin1(kTagDeviceRegistry))
		.arg(SanitizePipeField(deviceId))
		.arg(SanitizePipeField(deviceName));
}

QString BuildFolderRegistryCaption(const QString &virtualFolderPath) {
	return u"%1%2 %3"_q
		.arg(QString::fromLatin1(kTagFolderRegistry))
		.arg(SanitizePipeField(virtualFolderPath))
		.arg(QString::fromLatin1(kHashDrive));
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
		const QString &chunkGroupId,
		StoragePillar pillar,
		bool isAutoSync,
		bool includePhotosTag,
		bool isDeleted) {
	const auto typeCode = NormalizeCategoryType(categoryType);
	const auto dateCompact = QDateTime::fromMSecsSinceEpoch(timestampMs)
		.toString(u"yyyyMMdd'T'HHmmss"_q);

	auto shortPath = SanitizePipeField(localPath);
	shortPath.replace('\\', '/');
	if (shortPath.size() > kMaxShortPathLength) {
		shortPath = shortPath.right(kMaxShortPathLength);
	}

	const auto cleanDrivePath = SanitizePipeField(drivePath);
	const bool hasDrivePath = !cleanDrivePath.isEmpty();
	if (hasDrivePath && pillar == StoragePillar::Photos) {
		pillar = StoragePillar::Drive;
	}

	QString prefix = QString::fromLatin1(kTagBackupPrefix);
	if (pillar == StoragePillar::FullPcBackup) {
		prefix = QString::fromLatin1(kTagFullPcPrefix);
	} else if (pillar == StoragePillar::Drive || hasDrivePath) {
		prefix = QString::fromLatin1(kTagDrivePrefix);
	}

	QString caption = prefix
		+ SanitizePipeField(deviceId) + '|'
		+ QString::number(serial) + '|'
		+ typeCode + '|'
		+ dateCompact + '|'
		+ shortPath;

	if (hasDrivePath) {
		caption += u"|drive:"_q + cleanDrivePath;
	}
	if (partTotal > 1 && !chunkGroupId.isEmpty()) {
		caption += u"|part:%1/%2|cid:%3"_q
			.arg(partIndex)
			.arg(partTotal)
			.arg(SanitizePipeField(chunkGroupId));
	}

	QStringList tags;
	if (pillar == StoragePillar::FullPcBackup) {
		tags.push_back(QString::fromLatin1(kHashFullPc));
	} else if (pillar == StoragePillar::Drive) {
		tags.push_back(QString::fromLatin1(kHashDrive));
		if (includePhotosTag || typeCode == u"g"_q) {
			tags.push_back(QString::fromLatin1(kHashPhotos));
		}
	} else {
		tags.push_back(QString::fromLatin1(kHashPhotos));
	}
	tags.push_back(QString::fromLatin1(
		isAutoSync ? kHashAutoSync : kHashManual));
	if (isDeleted) {
		tags.push_back(QString::fromLatin1(kHashDeleted));
	}

	return caption + ' ' + tags.join(' ');
}

std::optional<ParsedEntry> ParseCaption(const QString &caption) {
	StoragePillar pillar = StoragePillar::Photos;
	if (caption.startsWith(QLatin1String(kTagFullPcPrefix))) {
		pillar = StoragePillar::FullPcBackup;
	} else if (caption.startsWith(QLatin1String(kTagDrivePrefix))) {
		pillar = StoragePillar::Drive;
	} else if (!caption.startsWith(QLatin1String(kTagBackupPrefix))) {
		return std::nullopt;
	}

	// Peel known trailing shortcut hashtags from right to left so filenames
	// containing " #1" are never mis-parsed as hashtag boundaries.
	QString core = caption;
	QStringList hashtags;
	const QStringList knownTags = {
		QString::fromLatin1(kHashPhotos),
		QString::fromLatin1(kHashDrive),
		QString::fromLatin1(kHashFullPc),
		QString::fromLatin1(kHashAutoSync),
		QString::fromLatin1(kHashManual),
		QString::fromLatin1(kHashDeleted),
	};
	while (true) {
		const int spacePos = core.lastIndexOf(' ');
		if (spacePos <= 0) {
			break;
		}
		const auto tail = core.mid(spacePos + 1);
		if (!knownTags.contains(tail)) {
			break;
		}
		hashtags.prepend(tail);
		core = core.left(spacePos);
	}

	const auto parts = core.split('|');
	if (parts.size() < 6) {
		return std::nullopt;
	}

	ParsedEntry entry;
	entry.prefix = parts[0];
	entry.pillar = pillar;
	entry.deviceId = parts[1];
	entry.serial = parts[2].toLongLong();
	entry.type = parts[3];
	entry.dateCompact = parts[4];
	entry.shortPath = parts[5];
	entry.hashtags = hashtags;
	entry.isAutoSync = hashtags.contains(QString::fromLatin1(kHashAutoSync));
	entry.isDeleted = hashtags.contains(QString::fromLatin1(kHashDeleted));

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

QString MarkCaptionDeleted(const QString &caption) {
	const auto tag = QString::fromLatin1(kHashDeleted);
	const auto tokens = caption.split(' ', Qt::SkipEmptyParts);
	if (tokens.contains(tag)) {
		return caption;
	}
	return caption.trimmed() + ' ' + tag;
}

QString RestoreCaptionFromDeleted(const QString &caption) {
	const auto tag = QString::fromLatin1(kHashDeleted);
	auto tokens = caption.split(' ', Qt::SkipEmptyParts);
	tokens.removeAll(tag);
	return tokens.join(' ');
}

QString StripNanoCloudTagsForTelegramShare(const QString &caption) {
	const auto parsed = ParseCaption(caption);
	if (!parsed) {
		return QString();
	}
	// Present only the clean original filename to regular Telegram users.
	return QFileInfo(parsed->shortPath).fileName();
}

QString ResolveRestoreConflictPath(
		const QString &originalPath,
		bool overwrite,
		const Fn<bool(const QString &)> &existsFn) {
	if (overwrite || !existsFn || !existsFn(originalPath)) {
		return originalPath;
	}
	const QFileInfo info(originalPath);
	const auto dir = info.path();
	const auto baseName = info.completeBaseName();
	const auto suffix = info.suffix();
	for (int i = 1; i < 10000; ++i) {
		const auto fileName = suffix.isEmpty()
			? u"%1 (%2)"_q.arg(baseName).arg(i)
			: u"%1 (%2).%3"_q.arg(baseName).arg(i).arg(suffix);
		const auto candidate = (dir.isEmpty() || dir == u"."_q)
			? fileName
			: (dir + '/' + fileName);
		if (!existsFn(candidate)) {
			return candidate;
		}
	}
	return originalPath;
}

} // namespace NanoCloud
