/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include "nanocloud/nanocloud_protocol.h"

#include <QtCore/QByteArray>
#include <QtCore/QHash>
#include <QtCore/QSet>
#include <QtCore/QString>
#include <optional>
#include <vector>

namespace NanoCloud {

struct FilePart {
	qint64 msgId = 0;
	qint64 size = 0;
};

struct IndexNode {
	QString path;
	QString origPath;
	QString deviceId;
	qint64 serial = 0;
	QString category = u"d"_q;
	QString type = u"file"_q; // "dir" or "file"
	qint64 size = 0;
	qint64 mtime = 0;
	qint64 ctime = 0;
	qint64 deletedAt = 0;
	QString partialHash;
	QString chunkGroupId;
	bool isAutoSync = false;
	bool isDeleted = false;
	std::vector<FilePart> parts;

	[[nodiscard]] bool isDir() const { return type == u"dir"_q; }
	[[nodiscard]] qint64 effectiveTime() const {
		return (deletedAt > mtime) ? deletedAt : mtime;
	}
};

// Per-pillar index engine (Photos, Drive, FullPcBackup) modeled on Tele2Drive's
// index-store.js with Three-Way Merge, Tombstones, Zero-Delete Recycle Bin,
// and Original-Path Restore conflict resolution (Overwrite vs Keep Both).
class IndexStore final {
public:
	IndexStore(StoragePillar pillar, const QString &localFilePath);

	[[nodiscard]] StoragePillar pillar() const { return _pillar; }
	[[nodiscard]] const QString &localFilePath() const { return _filePath; }
	[[nodiscard]] qint64 revision() const { return _rev; }

	[[nodiscard]] static QString NormalizePath(const QString &raw);
	[[nodiscard]] static QString KeyOf(const QString &raw);
	[[nodiscard]] static QString ParentOf(const QString &raw);
	[[nodiscard]] static QString BaseOf(const QString &raw);
	[[nodiscard]] static QString RecycleKeyFor(const IndexNode &node);

	bool loadFromDisk();
	bool saveToDiskAtomic() const;

	[[nodiscard]] QByteArray toJsonBytes() const;
	bool fromJsonBytes(const QByteArray &jsonBytes);

	[[nodiscard]] std::optional<IndexNode> get(const QString &path) const;
	[[nodiscard]] std::vector<IndexNode> listActive(const QString &dirPath) const;
	[[nodiscard]] std::vector<IndexNode> listRecycleBin() const;

	IndexNode mkdirp(const QString &path, bool silent = false);
	std::vector<FilePart> putFile(IndexNode node);
	bool move(const QString &fromPath, const QString &toPath, bool overwrite);

	// Zero-delete policy: moves items into Recycle Bin (#deleted) without deleting Telegram files.
	bool softDelete(const QString &path);
	// Restores item from Recycle Bin (by recycleKey or virtual path) with Overwrite or "name (1).ext".
	[[nodiscard]] QString restore(const QString &recycleKeyOrPath, bool overwrite);

	[[nodiscard]] std::optional<IndexNode> findBySerial(
		const QString &deviceId,
		qint64 serial) const;
	[[nodiscard]] std::optional<IndexNode> findDuplicate(
		qint64 size,
		const QString &partialHash) const;

	// Merges remote map JSON from another device without losing offline changes.
	bool mergeRemote(const QByteArray &remoteJsonBytes);

private:
	void reset();
	void insertNode(const IndexNode &node);
	void removeNodeInternal(const QString &key);
	[[nodiscard]] static QString PillarName(StoragePillar pillar);

	StoragePillar _pillar = StoragePillar::Drive;
	QString _filePath;
	qint64 _rev = 0;
	QHash<QString, IndexNode> _nodes;
	QHash<QString, QSet<QString>> _children;
	QHash<QString, IndexNode> _deletedNodes;
	QHash<QString, qint64> _tombstones;

};

} // namespace NanoCloud
