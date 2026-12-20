/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include "nanocloud/nanocloud_index_store.h"

#include <QtCore/QByteArray>
#include <QtCore/QObject>
#include <QtCore/QPointer>
#include <QtCore/QProcess>
#include <QtCore/QString>
#include <QtNetwork/QTcpServer>
#include <QtNetwork/QTcpSocket>
#include <memory>

namespace NanoCloud {

class Bridge;

// Modeled on Tele2Drive's src/previas.js:
// Caches the first 1 MiB and last 1 MiB (MP4 moov atom / ZIP central directory) of
// cloud files on disk with an LRU cap (512 MiB) so Explorer previews and video seeks
// start instantly without downloading entire files.
class PreviasCache final {
public:
	explicit PreviasCache(const QString &cacheDir, qint64 maxBytes = 512LL * 1024 * 1024);

	[[nodiscard]] QByteArray read(qint64 msgId, qint64 chunkOffset) const;
	void write(qint64 msgId, qint64 chunkOffset, const QByteArray &data);
	void pruneIfNeeded() const;

private:
	[[nodiscard]] QString entryPath(qint64 msgId, qint64 chunkOffset) const;

	QString _dir;
	qint64 _maxBytes = 512LL * 1024 * 1024;
};

// Modeled on Tele2Drive's src/webdav.js:
// Loopback-only HTTP/WebDAV server (127.0.0.1:0) exposing /Photos, /Drive, and /MyPC
// from NanoCloud's 3 IndexStores with full HTTP 206 Range streaming across multi-part files.
class WebDavServer final : public QObject {
public:
	WebDavServer(
		Bridge *bridge,
		IndexStore *photosStore,
		IndexStore *driveStore,
		IndexStore *fullPcStore,
		const QString &cacheDir,
		QObject *parent = nullptr);
	~WebDavServer() override;

	bool start(QString *outError = nullptr);
	void stop();

	[[nodiscard]] bool isRunning() const { return _server && _server->isListening(); }
	[[nodiscard]] quint16 port() const { return _server ? _server->serverPort() : 0; }
	[[nodiscard]] const QString &bearerToken() const { return _token; }

private:
	void onNewConnection();
	void handleHttpRequest(QTcpSocket *socket, const QByteArray &rawRequest);
	void handlePropFind(QTcpSocket *socket, const QString &path, int depth);
	void handleGetOrHead(
		QTcpSocket *socket,
		const QString &path,
		bool headOnly,
		const QString &rangeHeader);
	void streamRangeRecursive(
		QPointer<QTcpSocket> socket,
		const std::vector<FilePart> &parts,
		qint64 reqStart,
		qint64 reqEnd,
		qint64 partBase,
		size_t partIdx,
		qint64 curOffset);

	[[nodiscard]] std::optional<IndexNode> resolveVirtualPath(const QString &path) const;
	[[nodiscard]] std::vector<IndexNode> listVirtualChildren(const QString &path) const;

	Bridge *_bridge = nullptr;
	IndexStore *_photosStore = nullptr;
	IndexStore *_driveStore = nullptr;
	IndexStore *_fullPcStore = nullptr;
	PreviasCache _previas;
	std::unique_ptr<QTcpServer> _server;
	QString _token;
};

// Modeled on Tele2Drive's src/mount.js:
// Mounts the local WebDAV server as a real Windows drive letter (e.g. N:) via
// rclone + WinFsp when available, or falls back to native Windows WebClient (net use).
class VirtualDriveMounter final : public QObject {
public:
	explicit VirtualDriveMounter(QObject *parent = nullptr);
	~VirtualDriveMounter() override;

	[[nodiscard]] static bool isWinFspInstalled();
	[[nodiscard]] static QString findRcloneBinary();

	bool mount(
		const QString &letter,
		quint16 port,
		const QString &token,
		const QString &label,
		bool diskCache,
		const QString &cacheDir,
		QString *outStatus);
	void unmount();

	[[nodiscard]] bool isMounted() const { return !_mountedLetter.isEmpty(); }
	[[nodiscard]] const QString &mountedLetter() const { return _mountedLetter; }
	[[nodiscard]] const QString &mode() const { return _mode; }

private:
	std::unique_ptr<QProcess> _proc;
	QString _mountedLetter;
	QString _mode;
};

} // namespace NanoCloud
