/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#include "nanocloud/nanocloud_bridge.h"

#include "api/api_common.h"
#include "apiwrap.h"
#include "base/random.h"
#include "core/application.h"
#include "data/data_audio_msg_id.h"
#include "data/data_changes.h"
#include "data/data_document.h"
#include "data/data_document_media.h"
#include "data/data_file_origin.h"
#include "data/data_media_types.h"
#include "data/data_session.h"
#include "data/data_types.h"
#include "data/data_user.h"
#include "history/history.h"
#include "history/history_item.h"
#include "main/main_account.h"
#include "main/main_session.h"
#include "media/player/media_player_instance.h"
#include "mtproto/mtproto_response.h"
#include "storage/localimageloader.h"
#include "storage/storage_media_prepare.h"
#include "ui/chat/attach/attach_prepare.h"
#include "ui/image/image.h"
#include "window/window_session_controller.h"

#include "styles/style_boxes.h"

#include <QtCore/QCryptographicHash>
#include <QtCore/QDir>
#include <QtCore/QFile>
#include <QtCore/QFileInfo>
#include <QtCore/QMetaObject>
#include <QtCore/QRegularExpression>
#include <QtCore/QStandardPaths>
#include <QtCore/QSysInfo>
#include <QtWidgets/QApplication>
#include <algorithm>
#include <thread>

namespace NanoCloud {
namespace {

constexpr qint64 kStreamBufferSize = 4LL * 1024LL * 1024LL;

[[nodiscard]] bool IsMapSnapshotCaption(const QString &caption) {
	return caption == QString::fromLatin1(kMapTagPhotos)
		|| caption == QString::fromLatin1(kMapTagDrive)
		|| caption == QString::fromLatin1(kMapTagFullPc);
}

[[nodiscard]] QString PillarHashTagFor(StoragePillar pillar) {
	switch (pillar) {
	case StoragePillar::Photos: return QString::fromLatin1(kHashPhotos);
	case StoragePillar::FullPcBackup: return QString::fromLatin1(kHashFullPc);
	case StoragePillar::Drive: return QString::fromLatin1(kHashDrive);
	}
	return QString::fromLatin1(kHashDrive);
}

[[nodiscard]] QString ChunkJobKey(const QString &deviceId, qint64 serial) {
	return u"%1|%2"_q.arg(deviceId).arg(serial);
}

[[nodiscard]] std::vector<HistoryItem*> ExtractHistoryItems(
		Data::Session &data,
		const MTPmessages_Messages &result) {
	std::vector<HistoryItem*> items;
	const auto collect = [&](const QVector<MTPMessage> &messages) {
		for (const auto &msg : messages) {
			const auto peerId = PeerFromMessage(msg);
			if (data.peerLoaded(peerId) && DateFromMessage(msg)) {
				if (const auto item = data.addNewMessage(
						msg,
						MessageFlags(),
						NewMessageType::Existing)) {
					items.push_back(item);
				}
			}
		}
	};
	result.match([&](const MTPDmessages_messages &d) {
		data.processUsers(d.vusers());
		data.processChats(d.vchats());
		collect(d.vmessages().v);
	}, [&](const MTPDmessages_messagesSlice &d) {
		data.processUsers(d.vusers());
		data.processChats(d.vchats());
		collect(d.vmessages().v);
	}, [&](const MTPDmessages_channelMessages &d) {
		data.processUsers(d.vusers());
		data.processChats(d.vchats());
		collect(d.vmessages().v);
	}, [](const MTPDmessages_messagesNotModified &) {
	});
	return items;
}

[[nodiscard]] std::vector<IndexNode> ReconstructNodesFromItems(
		const std::vector<HistoryItem*> &items,
		StoragePillar targetPillar) {
	std::vector<IndexNode> nodes;
	QHash<QString, IndexNode> chunkGroups;

	for (const auto *item : items) {
		if (!item || !item->isRegular() || !item->media()) continue;
		const auto *doc = item->media()->document();
		if (!doc) continue;
		const auto parsed = ParseCaption(item->originalText().text);
		if (!parsed || parsed->pillar != targetPillar) continue;

		if (parsed->partTotal > 1 && !parsed->chunkGroupId.isEmpty()) {
			const auto gKey = ChunkJobKey(parsed->deviceId, parsed->serial);
			auto &node = chunkGroups[gKey];
			if (node.path.isEmpty()) {
				node.type = u"file"_q;
				node.origPath = parsed->shortPath;
				node.path = !parsed->drivePath.isEmpty()
					? IndexStore::NormalizePath(parsed->drivePath)
					: IndexStore::NormalizePath(parsed->shortPath);
				node.deviceId = parsed->deviceId;
				node.serial = parsed->serial;
				node.category = parsed->type;
				node.mtime = qint64(item->date()) * 1000LL;
				node.isAutoSync = parsed->isAutoSync;
				node.isDeleted = parsed->isDeleted;
				node.chunkGroupId = parsed->chunkGroupId;
				node.parts.resize(parsed->partTotal);
			}
			const int slot = parsed->partIndex - 1;
			if (slot >= 0 && slot < int(node.parts.size())) {
				node.parts[slot] = FilePart{ item->id.bare, doc->size };
			}
			node.size += doc->size;
		} else {
			IndexNode node;
			node.type = u"file"_q;
			node.origPath = parsed->shortPath;
			node.path = !parsed->drivePath.isEmpty()
				? IndexStore::NormalizePath(parsed->drivePath)
				: IndexStore::NormalizePath(parsed->shortPath);
			node.deviceId = parsed->deviceId;
			node.serial = parsed->serial;
			node.category = parsed->type;
			node.size = doc->size;
			node.mtime = qint64(item->date()) * 1000LL;
			node.isAutoSync = parsed->isAutoSync;
			node.isDeleted = parsed->isDeleted;
			node.parts.push_back(FilePart{ item->id.bare, doc->size });
			nodes.push_back(std::move(node));
		}
	}
	for (auto it = chunkGroups.begin(); it != chunkGroups.end(); ++it) {
		nodes.push_back(std::move(it.value()));
	}
	return nodes;
}

} // namespace

Bridge::Bridge(Window::SessionController *controller)
: _controller(controller) {
}

Bridge::~Bridge() {
	*_alive = false;
	for (auto it = _chunkJobs.begin(); it != _chunkJobs.end(); ++it) {
		if (!it->activeChunkTempPath.isEmpty()) {
			QFile::remove(it->activeChunkTempPath);
		}
	}
	_chunkJobs.clear();
}

bool Bridge::hasSession() const {
	return _controller != nullptr;
}

QString Bridge::accountDisplayName() const {
	if (!_controller) {
		return u"Telegram Account"_q;
	}
	const auto name = _controller->session().user()->name();
	return name.isEmpty() ? u"Telegram Account"_q : name;
}

QString Bridge::accountHandle() const {
	if (!_controller) {
		return QString();
	}
	const auto user = _controller->session().user();
	if (const auto uname = user->username(); !uname.isEmpty()) {
		return u"@"_q + uname;
	}
	if (const auto &phone = user->phone(); !phone.isEmpty()) {
		return u"+"_q + phone;
	}
	return u"ID: %1"_q.arg(user->id.value);
}

PeerId Bridge::savedMessagesPeerId() const {
	return _controller ? _controller->session().userPeerId() : PeerId(0);
}

QString Bridge::deviceId() const {
	const auto host = QSysInfo::machineHostName();
	const auto hash = QCryptographicHash::hash(
		host.toUtf8(),
		QCryptographicHash::Sha1).toHex().left(8);
	return u"pc_%1"_q.arg(QString::fromLatin1(hash));
}

QString Bridge::nanoCloudDataDir() const {
	const auto base = QStandardPaths::writableLocation(
		QStandardPaths::AppDataLocation);
	const auto dirPath = u"%1/NanoCloud/%2"_q
		.arg(base)
		.arg(savedMessagesPeerId().value);
	QDir().mkpath(dirPath);
	return dirPath;
}

void Bridge::logoutAccount() {
	if (!_controller) {
		return;
	}
	Core::App().logoutWithChecks(&_controller->session().account());
}

bool Bridge::uploadDocumentToSavedMessages(
		const QString &localPath,
		const QString &caption) const {
	if (!_controller || localPath.isEmpty() || !QFileInfo::exists(localPath)) {
		return false;
	}
	auto &session = _controller->session();
	auto list = Storage::PrepareMediaList(
		QStringList{ localPath },
		st::sendMediaPreviewSize,
		session.premium());
	if (list.error != Ui::PreparedList::Error::None || list.files.empty()) {
		return false;
	}
	list.files.front().caption = TextWithTags{ caption };

	// Pointer directly to Telegram Desktop's native SendFiles pipeline (lossless File).
	auto action = Api::SendAction(session.data().history(session.userPeerId()));
	action.clearDraft = false;
	action.options.silent = true;
	session.api().sendFiles(
		std::move(list),
		SendMediaType::File,
		nullptr,
		std::move(action));
	return true;
}

int Bridge::uploadFileOrChunks(
		const QString &localPath,
		const QString &deviceId,
		qint64 serial,
		const QString &categoryType,
		qint64 timestampMs,
		const QString &drivePath,
		StoragePillar pillar,
		bool isAutoSync,
		bool includePhotosTag,
		QString *outChunkGroupId) {
	const QFileInfo fi(localPath);
	if (!_controller || !fi.exists() || fi.size() <= 0) {
		return 0;
	}
	const qint64 totalSize = fi.size();
	if (totalSize <= kSplitThresholdBytes) {
		const auto caption = BuildFileCaption(
			deviceId,
			serial,
			categoryType,
			timestampMs,
			localPath,
			drivePath,
			0,
			0,
			QString(),
			pillar,
			isAutoSync,
			includePhotosTag,
			false);
		return uploadDocumentToSavedMessages(localPath, caption) ? 1 : 0;
	}

	// Sequential 1.5 GiB streaming chunker keeps max temporary disk footprint at 1.5 GiB.
	const int partTotal = int((totalSize + kChunkSizeBytes - 1) / kChunkSizeBytes);
	const auto cid = QString::number(serial, 16);
	if (outChunkGroupId) {
		*outChunkGroupId = cid;
	}

	PendingChunkJob job;
	job.localPath = localPath;
	job.deviceId = deviceId;
	job.serial = serial;
	job.categoryType = categoryType;
	job.timestampMs = timestampMs;
	job.drivePath = drivePath;
	job.pillar = pillar;
	job.isAutoSync = isAutoSync;
	job.includePhotosTag = includePhotosTag;
	job.partTotal = partTotal;
	job.nextPartIndex = 1;
	job.chunkGroupId = cid;

	const auto key = ChunkJobKey(deviceId, serial);
	_chunkJobs.insert(key, std::move(job));
	dispatchNextChunkPart(key);
	return partTotal;
}

void Bridge::dispatchNextChunkPart(const QString &jobKey) {
	auto it = _chunkJobs.find(jobKey);
	if (it == _chunkJobs.end() || it->nextPartIndex > it->partTotal) {
		return;
	}
	const int partIdx = it->nextPartIndex;
	const auto srcPath = it->localPath;
	const auto cid = it->chunkGroupId;
	const auto chunksDir = nanoCloudDataDir() + u"/chunks"_q;
	QDir().mkpath(chunksDir);
	const auto baseName = QFileInfo(srcPath).fileName();
	const auto tempChunkPath = u"%1/%2_part%3_%4"_q
		.arg(chunksDir, cid)
		.arg(partIdx)
		.arg(baseName);
	it->activeChunkTempPath = tempChunkPath;

	const auto caption = BuildFileCaption(
		it->deviceId,
		it->serial,
		it->categoryType,
		it->timestampMs,
		it->localPath,
		it->drivePath,
		partIdx,
		it->partTotal,
		cid,
		it->pillar,
		it->isAutoSync,
		it->includePhotosTag,
		false);

	std::weak_ptr<bool> weakAlive = _alive;
	std::thread([weakAlive, srcPath, tempChunkPath, partIdx, caption, jobKey, this] {
		bool writeOk = false;
		QFile in(srcPath);
		QFile out(tempChunkPath);
		const qint64 offset = qint64(partIdx - 1) * kChunkSizeBytes;
		if (in.open(QIODevice::ReadOnly)
			&& in.seek(offset)
			&& out.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
			qint64 remaining = std::min(kChunkSizeBytes, in.size() - offset);
			QByteArray buffer(int(std::min(remaining, kStreamBufferSize)), Qt::Uninitialized);
			writeOk = true;
			while (remaining > 0) {
				const qint64 toRead = std::min(remaining, qint64(buffer.size()));
				const qint64 n = in.read(buffer.data(), toRead);
				if (n <= 0 || out.write(buffer.constData(), n) != n) {
					writeOk = false;
					break;
				}
				remaining -= n;
			}
			out.flush();
			out.close();
		}
		if (!writeOk) {
			QFile::remove(tempChunkPath);
		}
		if (!qApp) return;
		QMetaObject::invokeMethod(qApp, [=] {
			const auto alivePtr = weakAlive.lock();
			if (!alivePtr || !*alivePtr) {
				QFile::remove(tempChunkPath);
				return;
			}
			if (!writeOk || !uploadDocumentToSavedMessages(tempChunkPath, caption)) {
				QFile::remove(tempChunkPath);
				_chunkJobs.remove(jobKey);
			}
		}, Qt::QueuedConnection);
	}).detach();
}

void Bridge::onChunkPartConfirmed(
		const QString &deviceId,
		qint64 serial,
		int partIndex) {
	const auto key = ChunkJobKey(deviceId, serial);
	auto it = _chunkJobs.find(key);
	if (it == _chunkJobs.end()) {
		return;
	}
	if (!it->activeChunkTempPath.isEmpty()) {
		QFile::remove(it->activeChunkTempPath);
		it->activeChunkTempPath.clear();
	}
	if (partIndex < it->partTotal) {
		it->nextPartIndex = partIndex + 1;
		dispatchNextChunkPart(key);
	} else {
		_chunkJobs.erase(it);
	}
}

bool Bridge::uploadMapSnapshot(
		StoragePillar pillar,
		const QString &localMapFilePath) const {
	return uploadDocumentToSavedMessages(
		localMapFilePath,
		MapTagFor(pillar));
}

void Bridge::startMessageObserver(UploadConfirmedCallback onUploadConfirmed) {
	_onUploadConfirmed = std::move(onUploadConfirmed);
	if (!_controller) {
		return;
	}
	auto &session = _controller->session();
	const auto selfPeerId = session.userPeerId();
	session.changes().messageUpdates(
		Data::MessageUpdate::Flag::NewAdded
	) | rpl::on_next([=](const Data::MessageUpdate &update) {
		const auto item = update.item;
		if (!item
			|| !item->isRegular()
			|| item->history()->peer->id != selfPeerId
			|| !item->media()) {
			return;
		}
		const auto doc = item->media()->document();
		if (!doc) {
			return;
		}
		const auto caption = item->originalText().text;
		if (IsMapSnapshotCaption(caption)) {
			return;
		}
		if (const auto parsed = ParseCaption(caption)) {
			if (parsed->partTotal > 1) {
				onChunkPartConfirmed(
					parsed->deviceId,
					parsed->serial,
					parsed->partIndex);
			}
			if (_onUploadConfirmed) {
				_onUploadConfirmed(
					parsed->pillar,
					parsed->deviceId,
					parsed->serial,
					item->id.bare,
					doc->size,
					parsed->partIndex,
					parsed->partTotal,
					parsed->chunkGroupId);
			}
		}
	}, _lifetime);
}

void Bridge::fetchAndSyncMaps(
		RemoteMapFetchedCallback onRemoteMap,
		SelfHealNodesCallback onSelfHeal) {
	if (!_controller) {
		return;
	}
	searchPillarMap(StoragePillar::Photos, onRemoteMap, onSelfHeal);
	searchPillarMap(StoragePillar::Drive, onRemoteMap, onSelfHeal);
	searchPillarMap(StoragePillar::FullPcBackup, onRemoteMap, onSelfHeal);
}

void Bridge::searchPillarMap(
		StoragePillar pillar,
		const RemoteMapFetchedCallback &onRemoteMap,
		const SelfHealNodesCallback &onSelfHeal) {
	auto &session = _controller->session();
	session.api().request(MTPmessages_Search(
		MTP_flags(0),
		MTP_inputPeerSelf(),
		MTP_string(MapTagFor(pillar)),
		MTP_inputPeerEmpty(),
		MTP_inputPeerEmpty(),
		MTP_vector<MTPReaction>(),
		MTP_int(0),
		MTP_inputMessagesFilterDocument(),
		MTP_int(0),
		MTP_int(0),
		MTP_int(0),
		MTP_int(0),
		MTP_int(5),
		MTP_int(0),
		MTP_int(0),
		MTP_long(0)
	)).done([=](const MTPmessages_Messages &result) {
		auto items = ExtractHistoryItems(_controller->session().data(), result);
		HistoryItem *latestItem = nullptr;
		DocumentData *latestDoc = nullptr;
		for (auto *item : items) {
			if (item && item->isRegular() && item->media() && item->media()->document()) {
				if (!latestItem || item->id.bare > latestItem->id.bare) {
					latestItem = item;
					latestDoc = item->media()->document();
				}
			}
		}
		if (!latestItem || !latestDoc) {
			runSelfHealScan(pillar, onSelfHeal);
			return;
		}
		const auto tempMapPath = u"%1/remote_%2"_q
			.arg(nanoCloudDataDir(), MapFileNameFor(pillar));
		QFile::remove(tempMapPath);
		startDocumentDownload(
			latestDoc,
			latestItem->fullId(),
			tempMapPath,
			[=](bool ok, const QString &localPath) {
				if (!ok) {
					runSelfHealScan(pillar, onSelfHeal);
					return;
				}
				QFile f(localPath);
				if (f.open(QIODevice::ReadOnly)) {
					const auto bytes = f.readAll();
					if (onRemoteMap) {
						onRemoteMap(pillar, bytes);
					}
				}
			});
	}).fail([=](const MTP::Error &) {
		runSelfHealScan(pillar, onSelfHeal);
	}).send();
}

void Bridge::runSelfHealScan(
		StoragePillar pillar,
		const SelfHealNodesCallback &onSelfHeal) {
	if (!_controller || !onSelfHeal) {
		return;
	}
	auto &session = _controller->session();
	session.api().request(MTPmessages_Search(
		MTP_flags(0),
		MTP_inputPeerSelf(),
		MTP_string(PillarHashTagFor(pillar)),
		MTP_inputPeerEmpty(),
		MTP_inputPeerEmpty(),
		MTP_vector<MTPReaction>(),
		MTP_int(0),
		MTP_inputMessagesFilterDocument(),
		MTP_int(0),
		MTP_int(0),
		MTP_int(0),
		MTP_int(0),
		MTP_int(100),
		MTP_int(0),
		MTP_int(0),
		MTP_long(0)
	)).done([=](const MTPmessages_Messages &result) {
		auto items = ExtractHistoryItems(_controller->session().data(), result);
		auto rebuilt = ReconstructNodesFromItems(items, pillar);
		if (!rebuilt.empty()) {
			onSelfHeal(pillar, rebuilt);
		}
	}).send();
}

void Bridge::ensureDownloadWatcher() {
	if (_downloadWatcherStarted || !_controller) {
		return;
	}
	_downloadWatcherStarted = true;
	_controller->session().data().documentLoadProgress(
	) | rpl::on_next([=](not_null<DocumentData*> document) {
		if (document->loading()) {
			return;
		}
		for (auto it = _pendingDownloads.begin(); it != _pendingDownloads.end();) {
			if (it->document == document.get()) {
				auto pending = std::move(*it);
				it = _pendingDownloads.erase(it);

				QString finalPath = pending.destPath;
				const auto cached = document->filepath(true);
				if (!QFileInfo::exists(finalPath) && !cached.isEmpty() && QFileInfo::exists(cached)) {
					QFile::remove(finalPath);
					if (!QFile::copy(cached, finalPath)) {
						finalPath = cached;
					}
				}
				const bool ok = QFileInfo::exists(finalPath);
				if (pending.callback) {
					pending.callback(ok, ok ? finalPath : QString());
				}
			} else {
				++it;
			}
		}
	}, _lifetime);
}

void Bridge::startDocumentDownload(
		DocumentData *doc,
		const FullMsgId &origin,
		const QString &destPath,
		Fn<void(bool ok, const QString &localPath)> onDone) {
	if (!doc || destPath.isEmpty()) {
		if (onDone) onDone(false, QString());
		return;
	}
	ensureDownloadWatcher();
	QDir().mkpath(QFileInfo(destPath).absolutePath());
	doc->save(origin, destPath, LoadFromCloudOrLocal, false);

	// Check if DocumentData::save fulfilled synchronously from RAM or existing disk cache.
	if (!doc->loading()) {
		const auto cached = doc->filepath(true);
		if (QFileInfo::exists(destPath)) {
			if (onDone) onDone(true, destPath);
			return;
		}
		if (!cached.isEmpty() && QFileInfo::exists(cached)) {
			QFile::copy(cached, destPath);
			if (QFileInfo::exists(destPath)) {
				if (onDone) onDone(true, destPath);
				return;
			}
		}
	}
	_pendingDownloads.push_back(PendingDownload{
		doc,
		destPath,
		std::move(onDone),
	});
}

void Bridge::downloadFileByMsgId(
		qint64 msgId,
		const QString &destPath,
		Fn<void(bool ok, const QString &localPath)> onDone) {
	if (!_controller || msgId <= 0) {
		if (onDone) onDone(false, QString());
		return;
	}
	auto &session = _controller->session();
	const auto selfPeerId = session.userPeerId();
	if (auto *cachedItem = session.data().message(selfPeerId, MsgId(msgId))) {
		if (cachedItem->media() && cachedItem->media()->document()) {
			startDocumentDownload(
				cachedItem->media()->document(),
				cachedItem->fullId(),
				destPath,
				std::move(onDone));
			return;
		}
	}

	QVector<MTPInputMessage> ids;
	ids.push_back(MTP_inputMessageID(MTP_int(int32(msgId))));
	session.api().request(MTPmessages_GetMessages(
		MTP_vector<MTPInputMessage>(std::move(ids))
	)).done([=](const MTPmessages_Messages &result) {
		auto items = ExtractHistoryItems(_controller->session().data(), result);
		HistoryItem *found = nullptr;
		for (auto *item : items) {
			if (item && item->id.bare == msgId && item->media() && item->media()->document()) {
				found = item;
				break;
			}
		}
		if (!found) {
			if (onDone) onDone(false, QString());
			return;
		}
		startDocumentDownload(
			found->media()->document(),
			found->fullId(),
			destPath,
			onDone);
	}).fail([=](const MTP::Error &) {
		if (onDone) onDone(false, QString());
	}).send();
}

void Bridge::downloadNodeParts(
		const IndexNode &node,
		const QString &destPath,
		Fn<void(bool ok, const QString &localPath)> onDone) {
	if (node.parts.empty()) {
		if (onDone) onDone(false, QString());
		return;
	}
	if (node.parts.size() == 1) {
		downloadFileByMsgId(node.parts.front().msgId, destPath, std::move(onDone));
		return;
	}
	const auto tempDir = u"%1/dl_chunks_%2"_q
		.arg(nanoCloudDataDir())
		.arg(node.serial);
	QDir().mkpath(tempDir);
	QFile::remove(destPath);
	downloadMultiPartRecursive(node.parts, 0, tempDir, destPath, std::move(onDone));
}

void Bridge::downloadMultiPartRecursive(
		const std::vector<FilePart> &parts,
		int partIdx,
		const QString &tempDir,
		const QString &destPath,
		Fn<void(bool ok, const QString &localPath)> onDone) {
	if (partIdx >= int(parts.size())) {
		// Reassemble downloaded parts sequentially into destPath.
		QDir().mkpath(QFileInfo(destPath).absolutePath());
		QFile out(destPath);
		bool ok = out.open(QIODevice::WriteOnly | QIODevice::Truncate);
		if (ok) {
			QByteArray buffer(int(kStreamBufferSize), Qt::Uninitialized);
			for (int i = 0; i < int(parts.size()); ++i) {
				const auto partPath = u"%1/part_%2"_q.arg(tempDir).arg(i);
				QFile in(partPath);
				if (!in.open(QIODevice::ReadOnly)) {
					ok = false;
					break;
				}
				while (!in.atEnd()) {
					const qint64 n = in.read(buffer.data(), buffer.size());
					if (n <= 0 || out.write(buffer.constData(), n) != n) {
						ok = false;
						break;
					}
				}
				in.close();
				QFile::remove(partPath);
				if (!ok) break;
			}
			out.flush();
			out.close();
		}
		QDir(tempDir).removeRecursively();
		if (onDone) onDone(ok, ok ? destPath : QString());
		return;
	}

	const qint64 msgId = parts[partIdx].msgId;
	if (msgId <= 0) {
		QDir(tempDir).removeRecursively();
		if (onDone) onDone(false, QString());
		return;
	}
	const auto partPath = u"%1/part_%2"_q.arg(tempDir).arg(partIdx);
	downloadFileByMsgId(msgId, partPath, [=](bool ok, const QString &) {
		if (!ok) {
			QDir(tempDir).removeRecursively();
			if (onDone) onDone(false, QString());
			return;
		}
		downloadMultiPartRecursive(parts, partIdx + 1, tempDir, destPath, onDone);
	});
}

void Bridge::editSavedMessageCaption(
		qint64 msgId,
		const QString &newCaption,
		Fn<void(bool ok)> onDone) {
	if (!_controller || msgId <= 0) {
		if (onDone) onDone(false);
		return;
	}
	auto &session = _controller->session();
	session.api().request(MTPmessages_EditMessage(
		MTP_flags(MTPmessages_EditMessage::Flag::f_message),
		MTP_inputPeerSelf(),
		MTP_int(int32(msgId)),
		MTP_string(newCaption),
		MTPInputMedia(),
		MTPReplyMarkup(),
		MTPVector<MTPMessageEntity>(),
		MTP_int(0),
		MTP_int(0),
		MTPint(),
		MTPInputRichMessage()
	)).done([=](const MTPUpdates &result) {
		_controller->session().api().applyUpdates(result);
		if (onDone) onDone(true);
	}).fail([=](const MTP::Error &) {
		if (onDone) onDone(false);
	}).send();
}

void Bridge::forwardSavedMessageToRecipient(
		qint64 msgId,
		const QString &recipient,
		bool stripTags,
		Fn<void(bool ok, const QString &info)> onDone) {
	if (!_controller || msgId <= 0 || recipient.trimmed().isEmpty()) {
		if (onDone) onDone(false, u"Missing message ID or recipient."_q);
		return;
	}
	auto clean = recipient.trimmed();
	const bool looksLikePhone = clean.startsWith('+')
		|| QRegularExpression(u"^[0-9\\s\\-()]{6,}$"_q).match(clean).hasMatch();
	auto &session = _controller->session();

	const auto handleResolved = [=](const MTPcontacts_ResolvedPeer &result) {
		PeerId peerId(0);
		result.match([&](const MTPDcontacts_resolvedPeer &data) {
			_controller->session().data().processUsers(data.vusers());
			_controller->session().data().processChats(data.vchats());
			peerId = peerFromMTP(data.vpeer());
		});
		if (!peerId || !_controller->session().data().peerLoaded(peerId)) {
			if (onDone) onDone(false, u"Recipient not found on Telegram."_q);
			return;
		}
		forwardMsgIdsToPeer(msgId, peerId, stripTags, onDone);
	};

	if (looksLikePhone) {
		clean.remove(QRegularExpression(u"[\\s\\-()]"_q));
		session.api().request(MTPcontacts_ResolvePhone(
			MTP_string(clean)
		)).done(handleResolved).fail([=](const MTP::Error &err) {
			if (onDone) onDone(false, err.type());
		}).send();
	} else {
		if (clean.startsWith('@')) {
			clean = clean.mid(1);
		}
		session.api().request(MTPcontacts_ResolveUsername(
			MTP_flags(0),
			MTP_string(clean),
			MTP_string(QString())
		)).done(handleResolved).fail([=](const MTP::Error &err) {
			if (onDone) onDone(false, err.type());
		}).send();
	}
}

void Bridge::forwardMsgIdsToPeer(
		qint64 msgId,
		PeerId targetPeerId,
		bool stripTags,
		Fn<void(bool ok, const QString &info)> onDone) {
	auto &session = _controller->session();
	auto *targetPeer = session.data().peerLoaded(targetPeerId);
	if (!targetPeer) {
		if (onDone) onDone(false, u"Target peer could not be loaded."_q);
		return;
	}
	using Flag = MTPmessages_ForwardMessages::Flag;
	MTPmessages_ForwardMessages::Flags flags;
	if (stripTags) {
		// Strip NanoCloud metadata captions and author tag cleanly.
		flags |= Flag::f_drop_author | Flag::f_drop_media_captions;
	}
	QVector<MTPint> ids;
	ids.push_back(MTP_int(int32(msgId)));
	QVector<MTPlong> randomIds;
	randomIds.push_back(MTP_long(base::RandomValue<int64>()));

	session.api().request(MTPmessages_ForwardMessages(
		MTP_flags(flags),
		MTP_inputPeerSelf(),
		MTP_vector<MTPint>(std::move(ids)),
		MTP_vector<MTPlong>(std::move(randomIds)),
		targetPeer->input(),
		MTP_int(0),
		MTPInputReplyTo(),
		MTP_int(0),
		MTP_int(0),
		MTP_inputPeerEmpty(),
		MTPInputQuickReplyShortcut(),
		MTP_long(0),
		MTP_int(0),
		MTP_long(0),
		MTPSuggestedPost()
	)).done([=](const MTPUpdates &result) {
		_controller->session().api().applyUpdates(result);
		if (onDone) {
			onDone(true, stripTags
				? u"Forwarded cleanly (metadata tags stripped)."_q
				: u"Forwarded with NanoCloud tags."_q);
		}
	}).fail([=](const MTP::Error &err) {
		if (onDone) onDone(false, err.type());
	}).send();
}

void Bridge::resolveSavedMessageItem(
		qint64 msgId,
		Fn<void(HistoryItem *item)> onDone) {
	if (!_controller || msgId <= 0) {
		if (onDone) onDone(nullptr);
		return;
	}
	auto &session = _controller->session();
	const auto selfPeerId = session.userPeerId();
	if (auto *cachedItem = session.data().message(selfPeerId, MsgId(msgId))) {
		if (cachedItem->media() && cachedItem->media()->document()) {
			if (onDone) onDone(cachedItem);
			return;
		}
	}
	QVector<MTPInputMessage> ids;
	ids.push_back(MTP_inputMessageID(MTP_int(int32(msgId))));
	session.api().request(MTPmessages_GetMessages(
		MTP_vector<MTPInputMessage>(std::move(ids))
	)).done([=](const MTPmessages_Messages &result) {
		auto items = ExtractHistoryItems(_controller->session().data(), result);
		HistoryItem *found = nullptr;
		for (auto *item : items) {
			if (item && item->id.bare == msgId && item->media() && item->media()->document()) {
				found = item;
				break;
			}
		}
		if (onDone) onDone(found);
	}).fail([=](const MTP::Error &) {
		if (onDone) onDone(nullptr);
	}).send();
}

void Bridge::openCloudMediaInNativeViewer(
		qint64 msgId,
		Fn<void(bool ok)> onDone) {
	if (!_controller) {
		if (onDone) onDone(false);
		return;
	}
	resolveSavedMessageItem(msgId, [=](HistoryItem *item) {
		if (!item || !item->media() || !item->media()->document()) {
			if (onDone) onDone(false);
			return;
		}
		const auto doc = item->media()->document();
		// Opens tdesktop's native hardware-accelerated Media::View::OverlayWidget + Media::Streaming::Document.
		_controller->openDocument(
			doc,
			true,
			Window::SessionController::MessageContext{ .id = item->fullId() });
		if (onDone) onDone(true);
	});
}

void Bridge::playCloudAudioNatively(
		qint64 msgId,
		Fn<void(bool ok)> onDone) {
	resolveSavedMessageItem(msgId, [=](HistoryItem *item) {
		if (!item || !item->media() || !item->media()->document()) {
			if (onDone) onDone(false);
			return;
		}
		const auto doc = item->media()->document();
		Media::Player::instance()->play(AudioMsgId(doc, item->fullId()));
		if (onDone) onDone(true);
	});
}

void Bridge::pauseOrResumeNativeAudio() {
	Media::Player::instance()->playPause(AudioMsgId::Type::Song);
}

QPixmap Bridge::cachedCloudThumbnail(qint64 msgId) {
	if (!_controller || msgId <= 0) {
		return QPixmap();
	}
	auto &session = _controller->session();
	auto *item = session.data().message(session.userPeerId(), MsgId(msgId));
	if (!item || !item->media() || !item->media()->document()) {
		return QPixmap();
	}
	const auto doc = item->media()->document();
	const auto media = doc->createMediaView();
	if (!media) {
		return QPixmap();
	}
	// Trigger async 3-tier fetch without blocking UI thread.
	media->goodThumbnailWanted();
	media->thumbnailWanted(item->fullId());

	if (const auto *good = media->goodThumbnail()) {
		const auto img = good->original();
		if (!img.isNull()) return QPixmap::fromImage(img);
	}
	if (const auto *thumb = media->thumbnail()) {
		const auto img = thumb->original();
		if (!img.isNull()) return QPixmap::fromImage(img);
	}
	if (const auto *inl = media->thumbnailInline()) {
		const auto img = inl->original();
		if (!img.isNull()) return QPixmap::fromImage(img);
	}
	return QPixmap();
}

void Bridge::readDocumentByteRange(
		qint64 msgId,
		qint64 offset,
		int limit,
		Fn<void(bool ok, const QByteArray &bytes)> onDone) {
	if (!_controller || msgId <= 0 || offset < 0 || limit <= 0) {
		if (onDone) onDone(false, QByteArray());
		return;
	}
	const int clampedLimit = std::min(limit, 1024 * 1024);
	auto &session = _controller->session();
	QVector<MTPInputMessage> ids;
	ids.push_back(MTP_inputMessageID(MTP_int(int32(msgId))));
	session.api().request(MTPmessages_GetMessages(
		MTP_vector<MTPInputMessage>(std::move(ids))
	)).done([=](const MTPmessages_Messages &result) {
		uint64 docId = 0;
		uint64 accessHash = 0;
		QByteArray fileRef;
		int32 dcId = 0;
		bool found = false;

		auto scanMsg = [&](const MTPMessage &m) {
			if (found) return;
			m.match([&](const MTPDmessage &d) {
				if (d.vid().v != msgId || !d.vmedia()) return;
				d.vmedia()->match([&](const MTPDmessageMediaDocument &md) {
					if (!md.vdocument()) return;
					md.vdocument()->match([&](const MTPDdocument &doc) {
						docId = doc.vid().v;
						accessHash = doc.vaccess_hash().v;
						fileRef = doc.vfile_reference().v;
						dcId = doc.vdc_id().v;
						found = true;
					}, [](const auto &) {});
				}, [](const auto &) {});
			}, [](const auto &) {});
		};

		result.match([&](const MTPDmessages_messages &d) {
			for (const auto &m : d.vmessages().v) scanMsg(m);
		}, [&](const MTPDmessages_messagesSlice &d) {
			for (const auto &m : d.vmessages().v) scanMsg(m);
		}, [&](const MTPDmessages_channelMessages &d) {
			for (const auto &m : d.vmessages().v) scanMsg(m);
		}, [](const auto &) {});

		if (!found || dcId <= 0) {
			if (onDone) onDone(false, QByteArray());
			return;
		}
		const auto loc = MTP_inputDocumentFileLocation(
			MTP_long(docId),
			MTP_long(accessHash),
			MTP_bytes(fileRef),
			MTP_string());
		_controller->session().api().request(MTPupload_GetFile(
			MTP_flags(0),
			loc,
			MTP_long(offset),
			MTP_int(clampedLimit)
		)).done([=](const MTPupload_File &fileRes) {
			fileRes.match([&](const MTPDupload_file &f) {
				if (onDone) onDone(true, f.vbytes().v);
			}, [&](const auto &) {
				if (onDone) onDone(false, QByteArray());
			});
		}).fail([=](const MTP::Error &) {
			if (onDone) onDone(false, QByteArray());
		}).toDC(dcId).send();
	}).fail([=](const MTP::Error &) {
		if (onDone) onDone(false, QByteArray());
	}).send();
}

} // namespace NanoCloud
