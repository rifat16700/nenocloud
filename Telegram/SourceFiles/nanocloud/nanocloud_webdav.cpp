/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#include "nanocloud/nanocloud_webdav.h"

#include "nanocloud/nanocloud_bridge.h"

#include <QtCore/QCoreApplication>
#include <QtCore/QCryptographicHash>
#include <QtCore/QDateTime>
#include <QtCore/QDir>
#include <QtCore/QFile>
#include <QtCore/QFileInfo>
#include <QtCore/QRegularExpression>
#include <QtCore/QStandardPaths>
#include <QtCore/QUrl>
#include <QtCore/QUuid>
#include <QtNetwork/QHostAddress>
#include <algorithm>
#include <vector>

namespace NanoCloud {
namespace {

constexpr qint64 kRangeChunkSize = 1024LL * 1024; // 1 MiB Telegram upload.getFile max limit
constexpr qint64 kFakeTotalQuota = 1024LL * 1024 * 1024 * 1024 * 1024; // 1 PB virtual quota

[[nodiscard]] QString XmlEscape(const QString &s) {
	QString out = s;
	out.replace('&', u"&amp;"_q);
	out.replace('<', u"&lt;"_q);
	out.replace('>', u"&gt;"_q);
	out.replace('"', u"&quot;"_q);
	out.replace('\'', u"&apos;"_q);
	return out;
}

[[nodiscard]] QString HrefEncode(const QString &path, bool isDir) {
	const auto parts = path.split('/', Qt::SkipEmptyParts);
	QString encoded = u"/"_q;
	for (int i = 0; i < parts.size(); ++i) {
		if (i > 0) encoded += '/';
		encoded += QString::fromUtf8(QUrl::toPercentEncoding(parts[i]));
	}
	if (isDir && !encoded.endsWith('/')) encoded += '/';
	return encoded;
}

[[nodiscard]] QByteArray MimeForPath(const QString &path) {
	const auto ext = QFileInfo(path).suffix().toLower();
	if (ext == u"jpg"_q || ext == u"jpeg"_q) return "image/jpeg";
	if (ext == u"png"_q) return "image/png";
	if (ext == u"webp"_q) return "image/webp";
	if (ext == u"gif"_q) return "image/gif";
	if (ext == u"mp4"_q || ext == u"m4v"_q) return "video/mp4";
	if (ext == u"mkv"_q) return "video/x-matroska";
	if (ext == u"webm"_q) return "video/webm";
	if (ext == u"mp3"_q) return "audio/mpeg";
	if (ext == u"m4a"_q) return "audio/mp4";
	if (ext == u"wav"_q) return "audio/wav";
	if (ext == u"pdf"_q) return "application/pdf";
	if (ext == u"zip"_q) return "application/zip";
	return "application/octet-stream";
}

[[nodiscard]] QString BuildPropXml(
		const QString &hrefPath,
		const QString &displayName,
		bool isDir,
		qint64 size,
		qint64 mtimeMs,
		bool isRoot = false) {
	const auto mtimeStr = QDateTime::fromMSecsSinceEpoch(mtimeMs > 0 ? mtimeMs : QDateTime::currentMSecsSinceEpoch())
		.toUTC().toString(u"ddd, dd MMM yyyy HH:mm:ss 'GMT'"_q);
	QString props = u"<D:displayname>%1</D:displayname><D:getlastmodified>%2</D:getlastmodified>"_q
		.arg(XmlEscape(displayName), mtimeStr);
	if (isDir) {
		props += u"<D:resourcetype><D:collection/></D:resourcetype>"_q;
		if (isRoot) {
			props += u"<D:quota-used-bytes>0</D:quota-used-bytes><D:quota-available-bytes>%1</D:quota-available-bytes>"_q
				.arg(kFakeTotalQuota);
		}
	} else {
		props += u"<D:resourcetype/><D:getcontentlength>%1</D:getcontentlength><D:getcontenttype>%2</D:getcontenttype>"_q
			.arg(size)
			.arg(QString::fromLatin1(MimeForPath(hrefPath)));
	}
	return u"<D:response><D:href>%1</D:href><D:propstat><D:prop>%2</D:prop>"
		"<D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>"_q
		.arg(XmlEscape(HrefEncode(hrefPath, isDir)), props);
}

void SendHttpResponse(
		QTcpSocket *socket,
		int statusCode,
		const QByteArray &statusText,
		const QByteArray &contentType,
		const QByteArray &body,
		const QByteArray &extraHeaders = QByteArray()) {
	if (!socket || socket->state() != QAbstractSocket::ConnectedState) return;
	QByteArray hdr = "HTTP/1.1 " + QByteArray::number(statusCode) + " " + statusText + "\r\n";
	hdr += "DAV: 1,2\r\nMS-Author-Via: DAV\r\nAccept-Ranges: bytes\r\n";
	if (!contentType.isEmpty()) hdr += "Content-Type: " + contentType + "\r\n";
	hdr += "Content-Length: " + QByteArray::number(body.size()) + "\r\n";
	hdr += extraHeaders;
	hdr += "Connection: close\r\n\r\n";
	socket->write(hdr);
	if (!body.isEmpty()) socket->write(body);
	socket->flush();
	socket->disconnectFromHost();
}

} // namespace

// -----------------------------------------------------------------------------
// PreviasCache (First 1 MiB + Last 1 MiB moov/index LRU disk cache)
// -----------------------------------------------------------------------------
PreviasCache::PreviasCache(const QString &cacheDir, qint64 maxBytes)
: _dir(cacheDir)
, _maxBytes(maxBytes) {
	QDir().mkpath(_dir);
}

QString PreviasCache::entryPath(qint64 msgId, qint64 chunkOffset) const {
	const auto key = u"%1@%2"_q.arg(msgId).arg(chunkOffset).toUtf8();
	const auto hash = QString::fromLatin1(QCryptographicHash::hash(key, QCryptographicHash::Sha1).toHex());
	return _dir + '/' + hash + u".bin"_q;
}

QByteArray PreviasCache::read(qint64 msgId, qint64 chunkOffset) const {
	QFile f(entryPath(msgId, chunkOffset));
	if (!f.open(QIODevice::ReadOnly)) return QByteArray();
	return f.readAll();
}

void PreviasCache::write(qint64 msgId, qint64 chunkOffset, const QByteArray &data) {
	if (data.isEmpty()) return;
	QFile f(entryPath(msgId, chunkOffset));
	if (f.open(QIODevice::WriteOnly)) {
		f.write(data);
	}
	pruneIfNeeded();
}

void PreviasCache::pruneIfNeeded() const {
	QDir d(_dir);
	auto entries = d.entryInfoList({ u"*.bin"_q }, QDir::Files, QDir::Time);
	qint64 total = 0;
	for (const auto &fi : entries) total += fi.size();
	while (total > _maxBytes && !entries.isEmpty()) {
		const auto oldest = entries.takeLast();
		total -= oldest.size();
		QFile::remove(oldest.absoluteFilePath());
	}
}

// -----------------------------------------------------------------------------
// WebDavServer (Loopback HTTP/WebDAV with HTTP 206 Range Multi-Part Streaming)
// -----------------------------------------------------------------------------
WebDavServer::WebDavServer(
	Bridge *bridge,
	IndexStore *photosStore,
	IndexStore *driveStore,
	IndexStore *fullPcStore,
	const QString &cacheDir,
	QObject *parent)
: QObject(parent)
, _bridge(bridge)
, _photosStore(photosStore)
, _driveStore(driveStore)
, _fullPcStore(fullPcStore)
, _previas(cacheDir)
, _token(QUuid::createUuid().toString(QUuid::WithoutBraces)) {
}

WebDavServer::~WebDavServer() {
	stop();
}

bool WebDavServer::start(QString *outError) {
	stop();
	_server = std::make_unique<QTcpServer>(this);
	connect(_server.get(), &QTcpServer::newConnection, this, [=] { onNewConnection(); });
	if (!_server->listen(QHostAddress::LocalHost, 0)) {
		if (outError) *outError = _server->errorString();
		_server.reset();
		return false;
	}
	return true;
}

void WebDavServer::stop() {
	if (_server) {
		_server->close();
		_server.reset();
	}
}

void WebDavServer::onNewConnection() {
	while (_server && _server->hasPendingConnections()) {
		auto *socket = _server->nextPendingConnection();
		auto buffer = std::make_shared<QByteArray>();
		connect(socket, &QTcpSocket::readyRead, this, [=] {
			buffer->append(socket->readAll());
			const int hdrEnd = buffer->indexOf("\r\n\r\n");
			if (hdrEnd < 0) return;
			const auto raw = *buffer;
			buffer->clear();
			handleHttpRequest(socket, raw);
		});
		connect(socket, &QTcpSocket::disconnected, socket, &QObject::deleteLater);
	}
}

void WebDavServer::handleHttpRequest(QTcpSocket *socket, const QByteArray &rawRequest) {
	const int hdrEnd = rawRequest.indexOf("\r\n\r\n");
	const auto headerBlock = QString::fromUtf8(rawRequest.left(hdrEnd));
	const auto lines = headerBlock.split(u"\r\n"_q, Qt::SkipEmptyParts);
	if (lines.isEmpty()) {
		SendHttpResponse(socket, 400, "Bad Request", "text/plain", "Bad request");
		return;
	}
	const auto reqParts = lines.first().split(' ');
	if (reqParts.size() < 2) {
		SendHttpResponse(socket, 400, "Bad Request", "text/plain", "Malformed request line");
		return;
	}
	const auto method = reqParts[0].toUpper();
	const auto rawUrl = reqParts[1];
	const auto decodedPath = IndexStore::NormalizePath(QUrl::fromPercentEncoding(rawUrl.toUtf8()));

	QString authHeader;
	QString rangeHeader;
	int depth = 1;
	for (int i = 1; i < lines.size(); ++i) {
		const int colon = lines[i].indexOf(':');
		if (colon <= 0) continue;
		const auto k = lines[i].left(colon).trimmed().toLower();
		const auto v = lines[i].mid(colon + 1).trimmed();
		if (k == u"authorization"_q) authHeader = v;
		else if (k == u"range"_q) rangeHeader = v;
		else if (k == u"depth"_q) depth = (v == u"0"_q) ? 0 : 1;
	}

	if (!authHeader.isEmpty() && authHeader != (u"Bearer "_q + _token)) {
		SendHttpResponse(socket, 401, "Unauthorized", "text/plain", "Invalid token");
		return;
	}

	if (method == u"OPTIONS"_q) {
		SendHttpResponse(socket, 200, "OK", "text/plain", QByteArray(),
			"Allow: OPTIONS, GET, HEAD, PROPFIND\r\n");
		return;
	}
	if (method == u"PROPFIND"_q) {
		handlePropFind(socket, decodedPath, depth);
		return;
	}
	if (method == u"GET"_q || method == u"HEAD"_q) {
		handleGetOrHead(socket, decodedPath, method == u"HEAD"_q, rangeHeader);
		return;
	}
	SendHttpResponse(socket, 405, "Method Not Allowed", "text/plain", "Read-only virtual stream mount");
}

std::optional<IndexNode> WebDavServer::resolveVirtualPath(const QString &path) const {
	const auto p = IndexStore::NormalizePath(path);
	if (p == u"/"_q || p == u"/Photos"_q || p == u"/Drive"_q || p == u"/MyPC"_q) {
		IndexNode dir;
		dir.path = p;
		dir.type = u"dir"_q;
		return dir;
	}
	if (p.startsWith(u"/Photos/"_q) && _photosStore) {
		return _photosStore->get(p.mid(7));
	}
	if (p.startsWith(u"/Drive/"_q) && _driveStore) {
		return _driveStore->get(p.mid(6));
	}
	if (p.startsWith(u"/MyPC/"_q) && _fullPcStore) {
		return _fullPcStore->get(p.mid(5));
	}
	return std::nullopt;
}

std::vector<IndexNode> WebDavServer::listVirtualChildren(const QString &path) const {
	const auto p = IndexStore::NormalizePath(path);
	if (p == u"/"_q) {
		std::vector<IndexNode> roots;
		for (const auto &name : { u"/Photos"_q, u"/Drive"_q, u"/MyPC"_q }) {
			IndexNode d;
			d.path = name;
			d.type = u"dir"_q;
			roots.push_back(d);
		}
		return roots;
	}
	auto prefixNodes = [](IndexStore *store, const QString &mountPrefix, const QString &subPath) {
		std::vector<IndexNode> out;
		if (!store) return out;
		for (auto n : store->listActive(subPath)) {
			n.path = mountPrefix + n.path;
			out.push_back(std::move(n));
		}
		return out;
	};
	if (p == u"/Photos"_q) return prefixNodes(_photosStore, u"/Photos"_q, u"/"_q);
	if (p.startsWith(u"/Photos/"_q)) return prefixNodes(_photosStore, u"/Photos"_q, p.mid(7));
	if (p == u"/Drive"_q) return prefixNodes(_driveStore, u"/Drive"_q, u"/"_q);
	if (p.startsWith(u"/Drive/"_q)) return prefixNodes(_driveStore, u"/Drive"_q, p.mid(6));
	if (p == u"/MyPC"_q) return prefixNodes(_fullPcStore, u"/MyPC"_q, u"/"_q);
	if (p.startsWith(u"/MyPC/"_q)) return prefixNodes(_fullPcStore, u"/MyPC"_q, p.mid(5));
	return {};
}

void WebDavServer::handlePropFind(QTcpSocket *socket, const QString &path, int depth) {
	const auto node = resolveVirtualPath(path);
	if (!node) {
		SendHttpResponse(socket, 404, "Not Found", "text/plain", "Not found");
		return;
	}
	QString xml = u"<?xml version=\"1.0\" encoding=\"utf-8\"?><D:multistatus xmlns:D=\"DAV:\">"_q;
	const auto disp = (node->path == u"/"_q) ? u"NanoCloud"_q : IndexStore::BaseOf(node->path);
	xml += BuildPropXml(node->path, disp, node->isDir(), node->size, node->mtime, node->path == u"/"_q);
	if (depth > 0 && node->isDir()) {
		for (const auto &child : listVirtualChildren(node->path)) {
			xml += BuildPropXml(child.path, IndexStore::BaseOf(child.path), child.isDir(), child.size, child.mtime);
		}
	}
	xml += u"</D:multistatus>"_q;
	SendHttpResponse(socket, 207, "Multi-Status", "application/xml; charset=utf-8", xml.toUtf8());
}

void WebDavServer::handleGetOrHead(
		QTcpSocket *socket,
		const QString &path,
		bool headOnly,
		const QString &rangeHeader) {
	const auto node = resolveVirtualPath(path);
	if (!node || node->isDir()) {
		SendHttpResponse(socket, 404, "Not Found", "text/plain", "Not found");
		return;
	}
	const qint64 totalSize = node->size;
	qint64 start = 0;
	qint64 end = (totalSize > 0) ? (totalSize - 1) : 0;
	bool isPartial = false;

	if (!rangeHeader.isEmpty() && totalSize > 0) {
		static const QRegularExpression re(u"bytes=(\\d*)-(\\d*)"_q);
		const auto m = re.match(rangeHeader);
		if (m.hasMatch()) {
			const auto sStr = m.captured(1);
			const auto eStr = m.captured(2);
			if (sStr.isEmpty() && !eStr.isEmpty()) {
				start = std::max<qint64>(0, totalSize - eStr.toLongLong());
			} else {
				start = sStr.toLongLong();
				if (!eStr.isEmpty()) end = std::min<qint64>(eStr.toLongLong(), totalSize - 1);
			}
			if (start >= totalSize || start > end) {
				SendHttpResponse(socket, 416, "Range Not Satisfiable", "text/plain", QByteArray(),
					"Content-Range: bytes */" + QByteArray::number(totalSize) + "\r\n");
				return;
			}
			isPartial = true;
		}
	}

	const qint64 contentLen = (totalSize == 0) ? 0 : (end - start + 1);
	QByteArray hdr = "HTTP/1.1 " + QByteArray(isPartial ? "206 Partial Content" : "200 OK") + "\r\n";
	hdr += "Accept-Ranges: bytes\r\n";
	hdr += "Content-Type: " + MimeForPath(node->path) + "\r\n";
	hdr += "Content-Length: " + QByteArray::number(contentLen) + "\r\n";
	if (isPartial) {
		hdr += "Content-Range: bytes " + QByteArray::number(start) + "-"
			+ QByteArray::number(end) + "/" + QByteArray::number(totalSize) + "\r\n";
	}
	hdr += "Connection: close\r\n\r\n";
	socket->write(hdr);
	socket->flush();

	if (headOnly || contentLen == 0) {
		socket->disconnectFromHost();
		return;
	}
	// Fast path if original local file exists on this PC.
	if (!node->origPath.isEmpty() && QFileInfo::exists(node->origPath)) {
		QFile f(node->origPath);
		if (f.open(QIODevice::ReadOnly) && f.seek(start)) {
			qint64 rem = contentLen;
			while (rem > 0 && socket->state() == QAbstractSocket::ConnectedState) {
				const auto chunk = f.read(std::min<qint64>(rem, 65536));
				if (chunk.isEmpty()) break;
				socket->write(chunk);
				rem -= chunk.size();
			}
			socket->flush();
			socket->disconnectFromHost();
			return;
		}
	}
	if (!_bridge || node->parts.empty()) {
		socket->disconnectFromHost();
		return;
	}
	streamRangeRecursive(socket, node->parts, start, end, 0, 0, start);
}

void WebDavServer::streamRangeRecursive(
		QPointer<QTcpSocket> socket,
		const std::vector<FilePart> &parts,
		qint64 reqStart,
		qint64 reqEnd,
		qint64 partBase,
		size_t partIdx,
		qint64 curOffset) {
	if (!socket || socket->state() != QAbstractSocket::ConnectedState || curOffset > reqEnd) {
		if (socket) {
			socket->flush();
			socket->disconnectFromHost();
		}
		return;
	}
	while (partIdx < parts.size() && (partBase + parts[partIdx].size - 1) < curOffset) {
		partBase += parts[partIdx].size;
		++partIdx;
	}
	if (partIdx >= parts.size()) {
		socket->flush();
		socket->disconnectFromHost();
		return;
	}

	const auto &part = parts[partIdx];
	const qint64 inPartOffset = curOffset - partBase;
	const qint64 alignedOffset = (inPartOffset / kRangeChunkSize) * kRangeChunkSize;
	const bool isCacheable = (alignedOffset == 0)
		|| (part.size > kRangeChunkSize && alignedOffset == ((part.size - 1) / kRangeChunkSize) * kRangeChunkSize);

	auto emitSlice = [=](const QByteArray &fullChunk) {
		if (!socket || socket->state() != QAbstractSocket::ConnectedState) return;
		const qint64 sliceStart = curOffset - (partBase + alignedOffset);
		const qint64 partEndAbs = partBase + part.size - 1;
		const qint64 maxEndAbs = std::min(reqEnd, partEndAbs);
		const qint64 wantLen = maxEndAbs - curOffset + 1;
		const qint64 available = fullChunk.size() - sliceStart;
		const qint64 sendLen = std::min(wantLen, available);
		if (sendLen <= 0) {
			socket->flush();
			socket->disconnectFromHost();
			return;
		}
		socket->write(fullChunk.mid(int(sliceStart), int(sendLen)));
		socket->flush();
		const qint64 nextOffset = curOffset + sendLen;
		streamRangeRecursive(socket, parts, reqStart, reqEnd, partBase, partIdx, nextOffset);
	};

	if (isCacheable) {
		const auto cached = _previas.read(part.msgId, alignedOffset);
		if (!cached.isEmpty()) {
			emitSlice(cached);
			return;
		}
	}

	_bridge->readDocumentByteRange(
		part.msgId,
		alignedOffset,
		int(kRangeChunkSize),
		[=](bool ok, const QByteArray &bytes) {
			if (!ok || bytes.isEmpty()) {
				if (socket) socket->disconnectFromHost();
				return;
			}
			if (isCacheable) {
				_previas.write(part.msgId, alignedOffset, bytes);
			}
			emitSlice(bytes);
		});
}

// -----------------------------------------------------------------------------
// VirtualDriveMounter (rclone + WinFsp primary, net use fallback)
// -----------------------------------------------------------------------------
VirtualDriveMounter::VirtualDriveMounter(QObject *parent)
: QObject(parent) {
}

VirtualDriveMounter::~VirtualDriveMounter() {
	unmount();
}

bool VirtualDriveMounter::isWinFspInstalled() {
	return QFileInfo::exists(u"C:/Program Files (x86)/WinFsp/bin/winfsp-x64.dll"_q)
		|| QFileInfo::exists(u"C:/Program Files/WinFsp/bin/winfsp-x64.dll"_q);
}

QString VirtualDriveMounter::findRcloneBinary() {
	const auto local = QCoreApplication::applicationDirPath() + u"/rclone.exe"_q;
	if (QFileInfo::exists(local)) return local;
	return QStandardPaths::findExecutable(u"rclone"_q);
}

bool VirtualDriveMounter::mount(
		const QString &letter,
		quint16 port,
		const QString &token,
		const QString &label,
		bool diskCache,
		const QString &cacheDir,
		QString *outStatus) {
	unmount();
	auto cleanLetter = letter.trimmed().toUpper();
	if (!cleanLetter.endsWith(':')) cleanLetter += ':';

	const auto rcloneBin = findRcloneBinary();
	if (!rcloneBin.isEmpty() && isWinFspInstalled()) {
		QDir().mkpath(cacheDir);
		const auto emptyConf = cacheDir + u"/rclone-empty.conf"_q;
		QFile conf(emptyConf);
		if (!conf.exists() && conf.open(QIODevice::WriteOnly)) conf.close();

		QStringList args = {
			u"mount"_q, u":webdav:"_q, cleanLetter,
			u"--webdav-url=http://127.0.0.1:%1/"_q.arg(port),
			u"--webdav-bearer-token=%1"_q.arg(token),
			u"--webdav-vendor=other"_q,
			diskCache ? u"--vfs-cache-mode=full"_q : u"--vfs-cache-mode=off"_q,
			u"--vfs-read-chunk-size=16M"_q,
			u"--vfs-read-chunk-size-limit=256M"_q,
			u"--buffer-size=1M"_q,
			u"--dir-cache-time=10s"_q,
			u"--cache-dir=%1"_q.arg(cacheDir),
			u"--volname=%1"_q.arg(label.isEmpty() ? u"NanoCloud"_q : label),
			u"--config=%1"_q.arg(emptyConf),
			u"--no-checksum"_q,
		};
		_proc = std::make_unique<QProcess>(this);
		_proc->start(rcloneBin, args);
		if (!_proc->waitForStarted(3000)) {
			if (outStatus) *outStatus = u"Failed to launch rclone mount process."_q;
			_proc.reset();
			return false;
		}
		_mountedLetter = cleanLetter;
		_mode = u"rclone+WinFsp"_q;
		if (outStatus) {
			*outStatus = u"Mounted %1 via rclone + WinFsp (WebDAV 127.0.0.1:%2)"_q.arg(cleanLetter).arg(port);
		}
		return true;
	}

	// Fallback: native Windows WebClient (net use; 50 MB Explorer limit per file).
	const int exitCode = QProcess::execute(
		u"net"_q,
		{ u"use"_q, cleanLetter, u"http://127.0.0.1:%1/"_q.arg(port), u"/persistent:no"_q });
	if (exitCode == 0) {
		_mountedLetter = cleanLetter;
		_mode = u"net-use"_q;
		if (outStatus) {
			*outStatus = u"Mounted %1 via Windows WebClient fallback (install WinFsp + rclone for >50 MB streaming)."_q.arg(cleanLetter);
		}
		return true;
	}
	if (outStatus) {
		*outStatus = u"WebDAV server active at http://127.0.0.1:%1/ — install WinFsp & rclone to mount %2."_q
			.arg(port).arg(cleanLetter);
	}
	return false;
}

void VirtualDriveMounter::unmount() {
	if (_mode == u"net-use"_q && !_mountedLetter.isEmpty()) {
		QProcess::execute(u"net"_q, { u"use"_q, _mountedLetter, u"/delete"_q, u"/y"_q });
	}
	if (_proc) {
		_proc->terminate();
		if (!_proc->waitForFinished(2000)) {
			_proc->kill();
			_proc->waitForFinished(1000);
		}
		_proc.reset();
	}
	_mountedLetter.clear();
	_mode.clear();
}

} // namespace NanoCloud
