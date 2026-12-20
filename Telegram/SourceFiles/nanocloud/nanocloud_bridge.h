/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include "base/basic_types.h"
#include "data/data_peer_id.h"
#include "nanocloud/nanocloud_index_store.h"
#include "nanocloud/nanocloud_protocol.h"

#include <QtGui/QPixmap>
#include <QtCore/QByteArray>
#include <QtCore/QHash>
#include <QtCore/QString>
#include <memory>
#include <rpl/lifetime.h>
#include <vector>

class DocumentData;

namespace Window {
class SessionController;
} // namespace Window

namespace NanoCloud {

// Clean pointer adapter between the NanoCloud Desktop UI and Telegram Desktop's core C++ engine.
// Telegram Desktop stays strictly invisible as a headless MTProto/storage/transfer engine.
class Bridge final {
public:
	using UploadConfirmedCallback = Fn<void(
		StoragePillar pillar,
		const QString &deviceId,
		qint64 serial,
		qint64 msgId,
		qint64 size,
		int partIndex,
		int partTotal,
		const QString &chunkGroupId)>;
	using RemoteMapFetchedCallback = Fn<void(
		StoragePillar pillar,
		const QByteArray &jsonBytes)>;
	using SelfHealNodesCallback = Fn<void(
		StoragePillar pillar,
		const std::vector<IndexNode> &nodes)>;

	explicit Bridge(Window::SessionController *controller);
	~Bridge();

	[[nodiscard]] bool hasSession() const;
	[[nodiscard]] QString accountDisplayName() const;
	[[nodiscard]] QString accountHandle() const;
	[[nodiscard]] PeerId savedMessagesPeerId() const;
	[[nodiscard]] QString deviceId() const;
	[[nodiscard]] QString nanoCloudDataDir() const;

	// Native NanoCloud logout pointer -> Telegram's internal session logout (no Telegram Settings UI).
	void logoutAccount();

	// Real Telegram engine pointers (reuse Telegram's native MTProto upload & session).
	bool uploadDocumentToSavedMessages(
		const QString &localPath,
		const QString &caption) const;

	// Uploads single document (<= 1900 MiB) or sequential 1.5 GiB streaming chunks (> 1900 MiB).
	// Returns expected partTotal (0 on validation failure, 1 for single file, >=2 for chunked).
	int uploadFileOrChunks(
		const QString &localPath,
		const QString &deviceId,
		qint64 serial,
		const QString &categoryType,
		qint64 timestampMs,
		const QString &drivePath,
		StoragePillar pillar,
		bool isAutoSync,
		bool includePhotosTag,
		QString *outChunkGroupId = nullptr);

	bool uploadMapSnapshot(
		StoragePillar pillar,
		const QString &localMapFilePath) const;

	// Cross-device sync pointers: capture server msgIds, fetch & 3-way merge remote maps, download & edit captions.
	void startMessageObserver(UploadConfirmedCallback onUploadConfirmed);
	void fetchAndSyncMaps(
		RemoteMapFetchedCallback onRemoteMap,
		SelfHealNodesCallback onSelfHeal);
	void downloadFileByMsgId(
		qint64 msgId,
		const QString &destPath,
		Fn<void(bool ok, const QString &localPath)> onDone);
	void downloadNodeParts(
		const IndexNode &node,
		const QString &destPath,
		Fn<void(bool ok, const QString &localPath)> onDone);
	void editSavedMessageCaption(
		qint64 msgId,
		const QString &newCaption,
		Fn<void(bool ok)> onDone = nullptr);

	// Built-in Telegram Forward Share (zero-download forward by @username or phone; strips tags if requested).
	void forwardSavedMessageToRecipient(
		qint64 msgId,
		const QString &recipient,
		bool stripTags,
		Fn<void(bool ok, const QString &info)> onDone);

	// Phase 3: Native tdesktop media viewer, 3-tier DocumentMedia thumbnails, streaming audio & byte-range reader.
	void openCloudMediaInNativeViewer(
		qint64 msgId,
		Fn<void(bool ok)> onDone = nullptr);
	void playCloudAudioNatively(
		qint64 msgId,
		Fn<void(bool ok)> onDone = nullptr);
	void pauseOrResumeNativeAudio();
	[[nodiscard]] QPixmap cachedCloudThumbnail(qint64 msgId);
	void readDocumentByteRange(
		qint64 msgId,
		qint64 offset,
		int limit,
		Fn<void(bool ok, const QByteArray &bytes)> onDone);

private:
	struct PendingDownload {
		DocumentData *document = nullptr;
		QString destPath;
		Fn<void(bool ok, const QString &localPath)> callback;
	};

	struct PendingChunkJob {
		QString localPath;
		QString deviceId;
		qint64 serial = 0;
		QString categoryType;
		qint64 timestampMs = 0;
		QString drivePath;
		StoragePillar pillar = StoragePillar::Drive;
		bool isAutoSync = false;
		bool includePhotosTag = false;
		int partTotal = 0;
		int nextPartIndex = 1;
		QString chunkGroupId;
		QString activeChunkTempPath;
	};

	void dispatchNextChunkPart(const QString &jobKey);
	void onChunkPartConfirmed(const QString &deviceId, qint64 serial, int partIndex);
	void downloadMultiPartRecursive(
		const std::vector<FilePart> &parts,
		int partIdx,
		const QString &tempDir,
		const QString &destPath,
		Fn<void(bool ok, const QString &localPath)> onDone);

	void ensureDownloadWatcher();
	void startDocumentDownload(
		DocumentData *doc,
		const FullMsgId &origin,
		const QString &destPath,
		Fn<void(bool ok, const QString &localPath)> onDone);
	void searchPillarMap(
		StoragePillar pillar,
		const RemoteMapFetchedCallback &onRemoteMap,
		const SelfHealNodesCallback &onSelfHeal);
	void runSelfHealScan(
		StoragePillar pillar,
		const SelfHealNodesCallback &onSelfHeal);
	void forwardMsgIdsToPeer(
		qint64 msgId,
		PeerId targetPeerId,
		bool stripTags,
		Fn<void(bool ok, const QString &info)> onDone);
	void resolveSavedMessageItem(
		qint64 msgId,
		Fn<void(HistoryItem *item)> onDone);

	Window::SessionController *_controller = nullptr;
	UploadConfirmedCallback _onUploadConfirmed;
	bool _downloadWatcherStarted = false;
	std::vector<PendingDownload> _pendingDownloads;
	QHash<QString, PendingChunkJob> _chunkJobs;
	std::shared_ptr<bool> _alive = std::make_shared<bool>(true);
	rpl::lifetime _lifetime;

};

} // namespace NanoCloud
