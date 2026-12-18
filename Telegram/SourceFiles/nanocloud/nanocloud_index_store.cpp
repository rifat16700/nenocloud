/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#include "nanocloud/nanocloud_index_store.h"

#include <QtCore/QDateTime>
#include <QtCore/QDir>
#include <QtCore/QFile>
#include <QtCore/QFileInfo>
#include <QtCore/QJsonArray>
#include <QtCore/QJsonDocument>
#include <QtCore/QJsonObject>
#include <QtCore/QSaveFile>
#include <algorithm>

namespace NanoCloud {
namespace {

[[nodiscard]] qint64 NowMs() {
	return QDateTime::currentMSecsSinceEpoch();
}

[[nodiscard]] QJsonObject NodeToJson(const IndexNode &n) {
	QJsonObject obj;
	obj.insert(u"path"_q, n.path);
	if (!n.origPath.isEmpty()) obj.insert(u"origPath"_q, n.origPath);
	if (!n.deviceId.isEmpty()) obj.insert(u"deviceId"_q, n.deviceId);
	if (n.serial != 0) obj.insert(u"serial"_q, n.serial);
	obj.insert(u"category"_q, n.category);
	obj.insert(u"type"_q, n.type);
	obj.insert(u"size"_q, n.size);
	obj.insert(u"mtime"_q, n.mtime);
	obj.insert(u"ctime"_q, n.ctime);
	if (n.deletedAt != 0) obj.insert(u"deletedAt"_q, n.deletedAt);
	if (!n.partialHash.isEmpty()) obj.insert(u"partialHash"_q, n.partialHash);
	if (!n.chunkGroupId.isEmpty()) obj.insert(u"chunkGroupId"_q, n.chunkGroupId);
	if (n.isAutoSync) obj.insert(u"isAutoSync"_q, true);
	if (n.isDeleted) obj.insert(u"isDeleted"_q, true);

	if (!n.parts.empty()) {
		QJsonArray arr;
		for (const auto &p : n.parts) {
			QJsonObject po;
			po.insert(u"msgId"_q, p.msgId);
			po.insert(u"size"_q, p.size);
			arr.append(po);
		}
		obj.insert(u"parts"_q, arr);
	}
	return obj;
}

[[nodiscard]] IndexNode NodeFromJson(const QJsonObject &obj) {
	IndexNode n;
	n.path = IndexStore::NormalizePath(obj.value(u"path"_q).toString());
	n.origPath = obj.value(u"origPath"_q).toString();
	n.deviceId = obj.value(u"deviceId"_q).toString();
	n.serial = obj.value(u"serial"_q).toInteger();
	n.category = obj.value(u"category"_q).toString(u"d"_q);
	n.type = obj.value(u"type"_q).toString(u"file"_q);
	n.size = obj.value(u"size"_q).toInteger();
	n.mtime = obj.value(u"mtime"_q).toInteger();
	n.ctime = obj.value(u"ctime"_q).toInteger();
	n.deletedAt = obj.value(u"deletedAt"_q).toInteger();
	n.partialHash = obj.value(u"partialHash"_q).toString();
	n.chunkGroupId = obj.value(u"chunkGroupId"_q).toString();
	n.isAutoSync = obj.value(u"isAutoSync"_q).toBool(false);
	n.isDeleted = obj.value(u"isDeleted"_q).toBool(false);

	const auto arr = obj.value(u"parts"_q).toArray();
	n.parts.reserve(arr.size());
	for (const auto &v : arr) {
		const auto po = v.toObject();
		FilePart part;
		part.msgId = po.value(u"msgId"_q).toInteger();
		part.size = po.value(u"size"_q).toInteger();
		if (part.msgId != 0) {
			n.parts.push_back(part);
		}
	}
	return n;
}

} // namespace

IndexStore::IndexStore(StoragePillar pillar, const QString &localFilePath)
: _pillar(pillar)
, _filePath(localFilePath) {
	reset();
}

QString IndexStore::PillarName(StoragePillar pillar) {
	switch (pillar) {
	case StoragePillar::Photos: return u"photos"_q;
	case StoragePillar::Drive: return u"drive"_q;
	case StoragePillar::FullPcBackup: return u"fullpc"_q;
	}
	return u"drive"_q;
}

QString IndexStore::NormalizePath(const QString &raw) {
	auto p = raw;
	p.replace('\\', '/');
	QStringList stack;
	for (const auto &seg : p.split('/', Qt::SkipEmptyParts)) {
		if (seg == u"."_q) continue;
		if (seg == u".."_q) {
			if (!stack.isEmpty()) stack.removeLast();
		} else {
			stack.push_back(seg);
		}
	}
	return '/' + stack.join('/');
}

QString IndexStore::KeyOf(const QString &raw) {
	return NormalizePath(raw).toLower();
}

QString IndexStore::ParentOf(const QString &raw) {
	const auto n = NormalizePath(raw);
	const int idx = n.lastIndexOf('/');
	return (idx <= 0) ? u"/"_q : n.left(idx);
}

QString IndexStore::BaseOf(const QString &raw) {
	const auto n = NormalizePath(raw);
	const int idx = n.lastIndexOf('/');
	return n.mid(idx + 1);
}

QString IndexStore::RecycleKeyFor(const IndexNode &node) {
	return u"%1@%2#%3"_q
		.arg(KeyOf(node.path))
		.arg(node.deletedAt)
		.arg(node.serial);
}

void IndexStore::reset() {
	_nodes.clear();
	_children.clear();
	_deletedNodes.clear();
	_tombstones.clear();
	_rev = 0;

	const auto now = NowMs();
	IndexNode root;
	root.path = u"/"_q;
	root.type = u"dir"_q;
	root.mtime = now;
	root.ctime = now;
	_nodes.insert(u"/"_q, root);
	_children.insert(u"/"_q, {});
}

void IndexStore::insertNode(const IndexNode &node) {
	const auto k = KeyOf(node.path);
	const auto pk = KeyOf(ParentOf(node.path));
	if (k != u"/"_q && !_nodes.contains(pk)) {
		mkdirp(ParentOf(node.path), true);
	}
	_nodes.insert(k, node);
	if (k != u"/"_q) {
		_children[pk].insert(k);
	}
	if (node.isDir() && !_children.contains(k)) {
		_children.insert(k, {});
	}
}

void IndexStore::removeNodeInternal(const QString &key) {
	if (key == u"/"_q) return;
	const auto it = _nodes.constFind(key);
	if (it == _nodes.constEnd()) return;
	const auto pk = KeyOf(ParentOf(it->path));
	_children[pk].remove(key);
	_children.remove(key);
	_nodes.remove(key);
}

bool IndexStore::loadFromDisk() {
	QFile f(_filePath);
	if (!f.open(QIODevice::ReadOnly)) {
		return false;
	}
	return fromJsonBytes(f.readAll());
}

bool IndexStore::saveToDiskAtomic() const {
	const QFileInfo info(_filePath);
	QDir().mkpath(info.absolutePath());
	QSaveFile out(_filePath);
	if (!out.open(QIODevice::WriteOnly)) {
		return false;
	}
	const auto bytes = toJsonBytes();
	if (out.write(bytes) != bytes.size()) {
		out.cancelWriting();
		return false;
	}
	return out.commit();
}

QByteArray IndexStore::toJsonBytes() const {
	QJsonArray nodesArr;
	for (auto it = _nodes.cbegin(); it != _nodes.cend(); ++it) {
		if (it.key() == u"/"_q) continue;
		nodesArr.append(NodeToJson(it.value()));
	}

	QJsonArray deletedArr;
	for (auto it = _deletedNodes.cbegin(); it != _deletedNodes.cend(); ++it) {
		deletedArr.append(NodeToJson(it.value()));
	}

	QJsonObject tombsObj;
	for (auto it = _tombstones.cbegin(); it != _tombstones.cend(); ++it) {
		tombsObj.insert(it.key(), it.value());
	}

	QJsonObject root;
	root.insert(u"app"_q, u"nanocloud"_q);
	root.insert(u"pillar"_q, PillarName(_pillar));
	root.insert(u"version"_q, 2);
	root.insert(u"rev"_q, _rev);
	root.insert(u"savedAt"_q, NowMs());
	root.insert(u"nodes"_q, nodesArr);
	root.insert(u"deletedNodes"_q, deletedArr);
	root.insert(u"tombstones"_q, tombsObj);
	return QJsonDocument(root).toJson(QJsonDocument::Compact);
}

bool IndexStore::fromJsonBytes(const QByteArray &jsonBytes) {
	QJsonParseError err;
	const auto doc = QJsonDocument::fromJson(jsonBytes, &err);
	if (err.error != QJsonParseError::NoError || !doc.isObject()) {
		return false;
	}

	const auto root = doc.object();
	reset();
	_rev = root.value(u"rev"_q).toInteger();

	std::vector<IndexNode> list;
	const auto arr = root.value(u"nodes"_q).toArray();
	list.reserve(arr.size());
	for (const auto &v : arr) {
		auto n = NodeFromJson(v.toObject());
		if (n.path == u"/"_q) continue;
		if (n.isDeleted) {
			_deletedNodes.insert(RecycleKeyFor(n), n);
		} else {
			list.push_back(std::move(n));
		}
	}
	std::sort(list.begin(), list.end(), [](const IndexNode &a, const IndexNode &b) {
		return a.path.size() < b.path.size();
	});
	for (const auto &n : list) {
		insertNode(n);
	}

	const auto deletedArr = root.value(u"deletedNodes"_q).toArray();
	for (const auto &v : deletedArr) {
		auto dn = NodeFromJson(v.toObject());
		dn.isDeleted = true;
		if (dn.path != u"/"_q) {
			_deletedNodes.insert(RecycleKeyFor(dn), dn);
		}
	}

	const auto tombsObj = root.value(u"tombstones"_q).toObject();
	for (auto it = tombsObj.constBegin(); it != tombsObj.constEnd(); ++it) {
		_tombstones.insert(it.key(), it.value().toInteger());
	}
	return true;
}

std::optional<IndexNode> IndexStore::get(const QString &path) const {
	const auto it = _nodes.constFind(KeyOf(path));
	if (it == _nodes.constEnd()) {
		return std::nullopt;
	}
	return it.value();
}

std::vector<IndexNode> IndexStore::listActive(const QString &dirPath) const {
	std::vector<IndexNode> out;
	const auto setIt = _children.constFind(KeyOf(dirPath));
	if (setIt == _children.constEnd()) {
		return out;
	}
	for (const auto &childKey : setIt.value()) {
		const auto nodeIt = _nodes.constFind(childKey);
		if (nodeIt != _nodes.constEnd() && !nodeIt->isDeleted) {
			out.push_back(nodeIt.value());
		}
	}
	std::sort(out.begin(), out.end(), [](const IndexNode &a, const IndexNode &b) {
		if (a.isDir() != b.isDir()) return a.isDir();
		return a.path.compare(b.path, Qt::CaseInsensitive) < 0;
	});
	return out;
}

std::vector<IndexNode> IndexStore::listRecycleBin() const {
	std::vector<IndexNode> out;
	out.reserve(_deletedNodes.size());
	for (auto it = _deletedNodes.cbegin(); it != _deletedNodes.cend(); ++it) {
		out.push_back(it.value());
	}
	std::sort(out.begin(), out.end(), [](const IndexNode &a, const IndexNode &b) {
		return a.deletedAt > b.deletedAt;
	});
	return out;
}

IndexNode IndexStore::mkdirp(const QString &path, bool silent) {
	const auto n = NormalizePath(path);
	const auto k = KeyOf(n);
	if (k == u"/"_q) {
		return _nodes.value(u"/"_q);
	}
	if (const auto existing = get(n)) {
		return *existing;
	}

	mkdirp(ParentOf(n), true);
	const auto now = NowMs();
	IndexNode dir;
	dir.path = n;
	dir.type = u"dir"_q;
	dir.mtime = now;
	dir.ctime = now;
	insertNode(dir);
	_tombstones.remove(k);
	++_rev;
	if (!silent) {
		saveToDiskAtomic();
	}
	return dir;
}

std::vector<FilePart> IndexStore::putFile(IndexNode node) {
	node.path = NormalizePath(node.path);
	node.type = u"file"_q;
	node.isDeleted = false;
	node.deletedAt = 0;
	const auto now = NowMs();
	if (node.mtime == 0) node.mtime = now;
	if (node.ctime == 0) node.ctime = now;

	mkdirp(ParentOf(node.path), true);
	const auto k = KeyOf(node.path);
	std::vector<FilePart> oldParts;
	if (const auto it = _nodes.constFind(k); it != _nodes.constEnd()) {
		oldParts = it->parts;
		node.ctime = it->ctime;
	}
	insertNode(node);
	_tombstones.remove(k);
	++_rev;
	return oldParts;
}

bool IndexStore::move(
		const QString &fromPath,
		const QString &toPath,
		bool overwrite) {
	const auto srcOpt = get(fromPath);
	if (!srcOpt) return false;
	const auto srcPath = srcOpt->path;
	const auto dst = NormalizePath(toPath);
	const auto srcKey = KeyOf(srcPath);
	const auto dstKey = KeyOf(dst);
	if (srcKey == u"/"_q || dstKey == u"/"_q) return false;
	if ((dstKey + '/').startsWith(srcKey + '/') && dstKey != srcKey) {
		return false;
	}

	if (const auto dstOpt = get(dst); dstOpt && dstKey != srcKey) {
		if (!overwrite) return false;
		softDelete(dst);
	}

	mkdirp(ParentOf(dst), true);

	std::vector<IndexNode> subtree;
	const Fn<void(const QString &)> collect = [&](const QString &k) {
		const auto it = _nodes.constFind(k);
		if (it == _nodes.constEnd()) return;
		subtree.push_back(it.value());
		if (it->isDir()) {
			for (const auto &ck : _children.value(k)) {
				collect(ck);
			}
		}
	};
	collect(srcKey);

	const auto now = NowMs();
	for (const auto &nd : subtree) {
		const auto k = KeyOf(nd.path);
		removeNodeInternal(k);
		_tombstones.insert(k, now);
	}
	for (auto nd : subtree) {
		nd.path = NormalizePath(dst + nd.path.mid(srcPath.size()));
		nd.mtime = now;
		insertNode(nd);
		_tombstones.remove(KeyOf(nd.path));
	}
	++_rev;
	return true;
}

bool IndexStore::softDelete(const QString &path) {
	const auto rootKey = KeyOf(path);
	if (rootKey == u"/"_q || !_nodes.contains(rootKey)) {
		return false;
	}

	const auto now = NowMs();
	std::vector<QString> keysToDelete;
	const Fn<void(const QString &)> collect = [&](const QString &k) {
		const auto it = _nodes.constFind(k);
		if (it == _nodes.constEnd()) return;
		if (it->isDir()) {
			for (const auto &ck : _children.value(k)) {
				collect(ck);
			}
		}
		keysToDelete.push_back(k);
	};
	collect(rootKey);

	for (const auto &k : keysToDelete) {
		auto node = _nodes.value(k);
		if (!node.isDir()) {
			node.isDeleted = true;
			node.deletedAt = now;
			_deletedNodes.insert(RecycleKeyFor(node), node);
		}
		removeNodeInternal(k);
		_tombstones.insert(k, now);
	}
	++_rev;
	return true;
}

QString IndexStore::restore(const QString &recycleKeyOrPath, bool overwrite) {
	QString foundKey;
	if (_deletedNodes.contains(recycleKeyOrPath)) {
		foundKey = recycleKeyOrPath;
	} else {
		const auto targetPathKey = KeyOf(recycleKeyOrPath);
		qint64 newest = -1;
		for (auto it = _deletedNodes.cbegin(); it != _deletedNodes.cend(); ++it) {
			if (KeyOf(it->path) == targetPathKey && it->deletedAt > newest) {
				newest = it->deletedAt;
				foundKey = it.key();
			}
		}
	}
	if (foundKey.isEmpty()) {
		return QString();
	}

	auto node = _deletedNodes.take(foundKey);
	const auto now = NowMs();
	const auto resolvedPath = ResolveRestoreConflictPath(
		node.path,
		overwrite,
		[&](const QString &candidate) {
			return _nodes.contains(KeyOf(candidate));
		});

	node.path = NormalizePath(resolvedPath);
	node.isDeleted = false;
	node.deletedAt = 0;
	node.mtime = now;
	putFile(node);
	return node.path;
}

std::optional<IndexNode> IndexStore::findBySerial(
		const QString &deviceId,
		qint64 serial) const {
	for (auto it = _nodes.cbegin(); it != _nodes.cend(); ++it) {
		if (!it->isDir() && it->deviceId == deviceId && it->serial == serial) {
			return it.value();
		}
	}
	for (auto it = _deletedNodes.cbegin(); it != _deletedNodes.cend(); ++it) {
		if (it->deviceId == deviceId && it->serial == serial) {
			return it.value();
		}
	}
	return std::nullopt;
}

std::optional<IndexNode> IndexStore::findDuplicate(
		qint64 size,
		const QString &partialHash) const {
	if (partialHash.isEmpty() || size <= 0) {
		return std::nullopt;
	}
	for (auto it = _nodes.cbegin(); it != _nodes.cend(); ++it) {
		if (!it->isDir()
			&& it->size == size
			&& it->partialHash == partialHash) {
			return it.value();
		}
	}
	return std::nullopt;
}

bool IndexStore::mergeRemote(const QByteArray &remoteJsonBytes) {
	IndexStore remote(_pillar, QString());
	if (!remote.fromJsonBytes(remoteJsonBytes)) {
		return false;
	}

	bool changed = false;

	// 1. Merge tombstones (latest delete beats older active node).
	for (auto it = remote._tombstones.cbegin(); it != remote._tombstones.cend(); ++it) {
		const auto k = it.key();
		const auto remoteTombAt = it.value();
		if (remoteTombAt > _tombstones.value(k, 0)) {
			_tombstones.insert(k, remoteTombAt);
			if (const auto localIt = _nodes.constFind(k);
				localIt != _nodes.constEnd() && localIt->mtime < remoteTombAt) {
				removeNodeInternal(k);
				changed = true;
			}
		}
	}

	// 2. Merge active nodes (shallowest-first so parent dirs are created first).
	std::vector<IndexNode> remoteNodes;
	remoteNodes.reserve(remote._nodes.size());
	for (auto it = remote._nodes.cbegin(); it != remote._nodes.cend(); ++it) {
		if (it.key() != u"/"_q) {
			remoteNodes.push_back(it.value());
		}
	}
	std::sort(remoteNodes.begin(), remoteNodes.end(), [](const IndexNode &a, const IndexNode &b) {
		return a.path.size() < b.path.size();
	});

	for (const auto &rn : remoteNodes) {
		const auto k = KeyOf(rn.path);
		if (_tombstones.value(k, 0) >= rn.mtime) {
			continue;
		}
		const auto localIt = _nodes.constFind(k);
		if (localIt == _nodes.constEnd() || rn.mtime > localIt->mtime) {
			insertNode(rn);
			_tombstones.remove(k);
			changed = true;
		}
	}

	// 3. Merge Recycle Bin entries (skip if already restored at a newer mtime).
	for (auto it = remote._deletedNodes.cbegin(); it != remote._deletedNodes.cend(); ++it) {
		const auto &dn = it.value();
		const auto k = KeyOf(dn.path);
		if (const auto activeIt = _nodes.constFind(k);
			activeIt != _nodes.constEnd() && activeIt->mtime > dn.deletedAt) {
			continue;
		}
		if (!_deletedNodes.contains(it.key())) {
			_deletedNodes.insert(it.key(), dn);
			changed = true;
		}
	}

	if (changed || remote._rev > _rev) {
		_rev = std::max(_rev, remote._rev) + 1;
	}
	return changed;
}

} // namespace NanoCloud
