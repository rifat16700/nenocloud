/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#include "nanocloud/nanocloud_main_widget.h"

#include "nanocloud/nanocloud_win_shell.h"

#include <QtCore/QCoreApplication>
#include <QtCore/QCryptographicHash>
#include <QtCore/QDateTime>
#include <QtCore/QDir>
#include <QtCore/QDirIterator>
#include <QtCore/QFile>
#include <QtCore/QFileInfo>
#include <QtCore/QFileSystemWatcher>
#include <QtCore/QIODevice>
#include <QtCore/QJsonArray>
#include <QtCore/QJsonDocument>
#include <QtCore/QJsonObject>
#include <QtCore/QMap>
#include <QtCore/QPoint>
#include <QtCore/QProcess>
#include <QtCore/QSet>
#include <QtCore/QStandardPaths>
#include <QtCore/QUrl>
#include <QtGui/QAction>
#include <QtGui/QClipboard>
#include <QtGui/QDesktopServices>
#include <QtGui/QIcon>
#include <QtGui/QPaintEvent>
#include <QtGui/QPainter>
#include <QtGui/QPixmap>
#include <QtWidgets/QAbstractItemView>
#include <QtWidgets/QApplication>
#include <QtWidgets/QCheckBox>
#include <QtWidgets/QComboBox>
#include <QtWidgets/QDialog>
#include <QtWidgets/QFileDialog>
#include <QtWidgets/QFrame>
#include <QtWidgets/QHBoxLayout>
#include <QtWidgets/QHeaderView>
#include <QtWidgets/QInputDialog>
#include <QtWidgets/QLabel>
#include <QtWidgets/QLineEdit>
#include <QtWidgets/QListView>
#include <QtWidgets/QListWidget>
#include <QtWidgets/QMenu>
#include <QtWidgets/QMessageBox>
#include <QtWidgets/QPushButton>
#include <QtWidgets/QSplitter>
#include <QtWidgets/QStackedWidget>
#include <QtWidgets/QTableWidget>
#include <QtWidgets/QTreeWidget>
#include <QtWidgets/QVBoxLayout>
#include <algorithm>
#include <functional>

namespace NanoCloud {
namespace {

constexpr int kPagePhotos = 0;
constexpr int kPageAudio = 1;
constexpr int kPageDrive = 2;
constexpr int kPagePc = 3;
constexpr int kPageVirtualDrive = 4;
constexpr int kPageTrash = 5;
constexpr int kPageSettings = 6;
constexpr int kPagePhotoViewer = 7;
constexpr int kPageDriveFileScreen = 8;

[[nodiscard]] int PillarIndex(StoragePillar pillar) {
	switch (pillar) {
	case StoragePillar::Photos: return 0;
	case StoragePillar::Drive: return 1;
	case StoragePillar::FullPcBackup: return 2;
	}
	return 1;
}

[[nodiscard]] QString FormatBytes(qint64 bytes) {
	if (bytes < 1024) return u"%1 B"_q.arg(bytes);
	if (bytes < 1024 * 1024) return u"%1 KB"_q.arg(bytes / 1024.0, 0, 'f', 1);
	if (bytes < 1024LL * 1024 * 1024) {
		return u"%1 MB"_q.arg(bytes / (1024.0 * 1024.0), 0, 'f', 1);
	}
	return u"%1 GB"_q.arg(bytes / (1024.0 * 1024.0 * 1024.0), 0, 'f', 2);
}

[[nodiscard]] bool IsVideoFileName(const QString &name) {
	const auto ext = QFileInfo(name).suffix().toLower();
	return ext == u"mp4"_q || ext == u"mov"_q || ext == u"mkv"_q
		|| ext == u"avi"_q || ext == u"webm"_q || ext == u"m4v"_q;
}

[[nodiscard]] bool IsAudioFileName(const QString &name) {
	const auto ext = QFileInfo(name).suffix().toLower();
	return ext == u"mp3"_q || ext == u"wav"_q || ext == u"flac"_q
		|| ext == u"ogg"_q || ext == u"m4a"_q || ext == u"aac"_q
		|| ext == u"opus"_q || ext == u"amr"_q;
}

[[nodiscard]] QString CategoryForPath(const QString &path) {
	const auto ext = QFileInfo(path).suffix().toLower();
	if (ext == u"jpg"_q || ext == u"jpeg"_q || ext == u"png"_q
		|| ext == u"webp"_q || ext == u"heic"_q || ext == u"gif"_q
		|| IsVideoFileName(path)) {
		return u"g"_q;
	}
	if (IsAudioFileName(path)) {
		return u"a"_q;
	}
	return u"f"_q;
}

[[nodiscard]] QString ExtBadgeFor(const QString &path, bool isDir = false) {
	if (isDir) return u"DIR"_q;
	const auto ext = QFileInfo(path).suffix().toUpper();
	if (ext.isEmpty()) return u"FILE"_q;
	return ext.size() > 4 ? ext.left(4) : ext;
}

[[nodiscard]] QColor BadgeColorForExt(const QString &ext, bool dark) {
	if (ext == u"DIR"_q) return QColor(0x5F, 0x63, 0x68);
	if (ext == u"PDF"_q) return QColor(0xD9, 0x30, 0x25);
	if (ext == u"FIG"_q || ext == u"PSD"_q || ext == u"SVG"_q) return QColor(0x93, 0x33, 0xEA);
	if (ext == u"ZIP"_q || ext == u"RAR"_q || ext == u"ISO"_q) return QColor(0xB0, 0x60, 0x00);
	if (ext == u"XLS"_q || ext == u"XLSX"_q || ext == u"CSV"_q) return QColor(0x18, 0x80, 0x38);
	return dark ? QColor(0x8A, 0xB4, 0xF8) : QColor(0x1A, 0x73, 0xE8);
}

[[nodiscard]] QPushButton *MakeButton(
		const QString &text,
		QWidget *parent,
		const QString &variant = u"default"_q) {
	auto *btn = new QPushButton(text, parent);
	btn->setCursor(Qt::PointingHandCursor);
	btn->setProperty("ncRole", variant);
	return btn;
}

[[nodiscard]] QIcon BuildPhotoThumbnailIcon(
		const IndexNode &node,
		bool dark,
		const QPixmap &cloudThumb = QPixmap()) {
	const QSize thumbSize(164, 164);
	QPixmap canvas(thumbSize);
	canvas.fill(dark ? QColor(0x26, 0x28, 0x2C) : QColor(0xF1, 0xF5, 0xF9));

	const bool isVideo = IsVideoFileName(node.path);
	bool drewLocal = false;
	if (!cloudThumb.isNull()) {
		const auto scaled = cloudThumb.scaled(
			thumbSize,
			Qt::KeepAspectRatioByExpanding,
			Qt::SmoothTransformation);
		const int x = qMax(0, (scaled.width() - thumbSize.width()) / 2);
		const int y = qMax(0, (scaled.height() - thumbSize.height()) / 2);
		QPainter p(&canvas);
		p.drawPixmap(0, 0, scaled.copy(x, y, thumbSize.width(), thumbSize.height()));
		drewLocal = true;
	} else if (!isVideo && !node.origPath.isEmpty() && QFileInfo::exists(node.origPath)) {
		QPixmap loaded(node.origPath);
		if (!loaded.isNull()) {
			const auto scaled = loaded.scaled(
				thumbSize,
				Qt::KeepAspectRatioByExpanding,
				Qt::SmoothTransformation);
			const int x = qMax(0, (scaled.width() - thumbSize.width()) / 2);
			const int y = qMax(0, (scaled.height() - thumbSize.height()) / 2);
			QPainter p(&canvas);
			p.drawPixmap(0, 0, scaled.copy(x, y, thumbSize.width(), thumbSize.height()));
			drewLocal = true;
		}
	}

	if (!drewLocal) {
		QPainter p(&canvas);
		p.setRenderHint(QPainter::Antialiasing, true);
		p.fillRect(0, 0, thumbSize.width(), thumbSize.height(),
			isVideo
				? (dark ? QColor(0x1E, 0x29, 0x3B) : QColor(0xE0, 0xEC, 0xFF))
				: (dark ? QColor(0x20, 0x2C, 0x2B) : QColor(0xE6, 0xF4, 0xEA)));
		p.setPen(Qt::NoPen);
		p.setBrush(isVideo ? QColor(0x1A, 0x73, 0xE8, 220) : QColor(0x18, 0x80, 0x38, 220));
		p.drawRoundedRect(50, 56, 64, 40, 10, 10);
		p.setPen(Qt::white);
		p.drawText(QRect(0, 56, thumbSize.width(), 40), Qt::AlignCenter,
			isVideo ? u"VID"_q : u"IMG"_q);
	}

	if (isVideo) {
		QPainter p(&canvas);
		p.setPen(Qt::NoPen);
		p.setBrush(QColor(0, 0, 0, 165));
		p.drawRoundedRect(8, 8, 52, 22, 6, 6);
		p.setPen(Qt::white);
		p.drawText(QRect(8, 8, 52, 22), Qt::AlignCenter, u"VID"_q);
	}

	return QIcon(canvas);
}

[[nodiscard]] QIcon BuildExtBadgeIcon(const QString &ext, bool dark) {
	const QSize sz(48, 48);
	QPixmap pm(sz);
	pm.fill(Qt::transparent);
	QPainter p(&pm);
	p.setRenderHint(QPainter::Antialiasing, true);
	p.setPen(Qt::NoPen);
	p.setBrush(BadgeColorForExt(ext, dark));
	p.drawRoundedRect(4, 4, 40, 40, 10, 10);
	p.setPen(Qt::white);
	QFont f = p.font();
	f.setBold(true);
	f.setPointSize(9);
	p.setFont(f);
	p.drawText(QRect(4, 4, 40, 40), Qt::AlignCenter, ext);
	return QIcon(pm);
}

} // namespace

MainWidget::MainWidget(
	QWidget *parent,
	Window::SessionController *controller)
: RpWidget(parent)
, _bridge(controller)
, _serialCounter(QDateTime::currentSecsSinceEpoch()) {
	setupStores();
	loadUiPreferences();
	setupUi();
	applyTheme(_darkTheme);
	setupSyncEngine();
	setupAutoSyncWatcher();
	refreshAllViews();
	QTimer::singleShot(1200, this, [=] { handleShellLaunchArguments(); });
}

MainWidget::~MainWidget() {
	if (_mounter) _mounter->unmount();
	if (_webdav) _webdav->stop();
}

IndexStore *MainWidget::storeFor(StoragePillar pillar) const {
	switch (pillar) {
	case StoragePillar::Photos: return _photosStore.get();
	case StoragePillar::Drive: return _driveStore.get();
	case StoragePillar::FullPcBackup: return _fullPcStore.get();
	}
	return _driveStore.get();
}

void MainWidget::loadUiPreferences() {
	QFile f(_bridge.nanoCloudDataDir() + u"/ui_prefs.json"_q);
	if (!f.open(QIODevice::ReadOnly)) {
		_darkTheme = false; // Light Mode default per user blueprint.
		_driveGridMode = true;
		return;
	}
	const auto obj = QJsonDocument::fromJson(f.readAll()).object();
	_darkTheme = obj.value(u"darkTheme"_q).toBool(false);
	_driveGridMode = obj.value(u"driveGridMode"_q).toBool(true);
}

void MainWidget::saveUiPreferences() const {
	QJsonObject obj;
	obj.insert(u"darkTheme"_q, _darkTheme);
	obj.insert(u"driveGridMode"_q, _driveGridMode);
	QFile out(_bridge.nanoCloudDataDir() + u"/ui_prefs.json"_q);
	if (out.open(QIODevice::WriteOnly)) {
		out.write(QJsonDocument(obj).toJson(QJsonDocument::Compact));
	}
}

void MainWidget::applyTheme(bool dark) {
	_darkTheme = dark;
	saveUiPreferences();

	// Ocean Cyan + Liquid Glass design tokens (DESIGN.md)
	const QString appBg = dark
		? u"qlineargradient(x1:0, y1:0, x2:0, y2:1, stop:0 #0A2433, stop:0.45 #07131A, stop:1 #050D12)"_q
		: u"qlineargradient(x1:0, y1:0, x2:0, y2:1, stop:0 #D4F3F8, stop:0.35 #F0FBFD, stop:1 #FFFFFF)"_q;
	const QString sideBg = dark ? u"rgba(11,30,40,0.90)"_q : u"rgba(255,255,255,0.88)"_q;
	const QString surface = dark ? u"rgba(13,34,46,0.84)"_q : u"rgba(255,255,255,0.86)"_q;
	const QString surfaceSoft = dark ? u"rgba(18,48,64,0.85)"_q : u"#D4F3F8"_q;
	const QString surfaceHover = dark ? u"rgba(34,211,238,0.16)"_q : u"rgba(103,232,249,0.22)"_q;
	const QString searchBg = dark ? u"rgba(16,42,56,0.88)"_q : u"rgba(230,247,250,0.92)"_q;
	const QString border = dark ? u"rgba(103,232,249,0.22)"_q : u"rgba(14,45,61,0.18)"_q;
	const QString text = dark ? u"#F0FBFD"_q : u"#0D1117"_q;
	const QString textSub = dark ? u"#B6D8E2"_q : u"#2B4C59"_q;
	const QString accent = dark ? u"#22D3EE"_q : u"#007D9C"_q;
	const QString accentSoft = dark ? u"rgba(34,211,238,0.18)"_q : u"rgba(103,232,249,0.28)"_q;
	const QString accentText = dark ? u"#67E8F9"_q : u"#164E63"_q;
	const QString accentOnPrimary = dark ? u"#062029"_q : u"#FFFFFF"_q;
	const QString green = dark ? u"#4ADE80"_q : u"#16A34A"_q;
	const QString greenSoft = dark ? u"rgba(22,163,74,0.22)"_q : u"rgba(22,163,74,0.14)"_q;
	const QString red = dark ? u"#F87171"_q : u"#DC2626"_q;
	const QString redSoft = dark ? u"rgba(220,38,38,0.22)"_q : u"rgba(220,38,38,0.12)"_q;

	QString qss = u"QWidget { color: @TEXT@; font-family: \"Segoe UI\", sans-serif; }\n"
		"QFrame#ncSidebar { background: @SIDEBG@; border-right: 1px solid @BORDER@; }\n"
		"QFrame#ncTopHeader { background: @APPBG@; border-bottom: 1px solid @BORDER@; }\n"
		"QWidget#ncRightPane { background: @APPBG@; }\n"
		"QFrame#ncCard { background: @SURFACE@; border: 1px solid @BORDER@; border-radius: 16px; }\n"
		"QFrame#ncAudioBar { background: @SURFACE@; border-top: 1px solid @BORDER@; }\n"
		"QLineEdit { background: @SEARCHBG@; color: @TEXT@; border: 1px solid transparent; "
		"border-radius: 20px; padding: 8px 16px; font-size: 13px; }\n"
		"QLineEdit:focus { background: @SURFACE@; border: 1px solid @ACCENT@; }\n"
		"QPushButton[ncRole=\"default\"] { background: @SURFACE@; color: @TEXT@; border: 1px solid @BORDER@; "
		"border-radius: 18px; padding: 7px 14px; font-size: 12px; font-weight: 600; }\n"
		"QPushButton[ncRole=\"default\"]:hover { background: @HOVER@; }\n"
		"QPushButton[ncRole=\"primary\"] { background: @ACCENT@; color: @ONACCENT@; border: none; "
		"border-radius: 18px; padding: 7px 15px; font-size: 12px; font-weight: 600; }\n"
		"QPushButton[ncRole=\"soft\"] { background: @ACCENTSOFT@; color: @ACCENTTEXT@; border: none; "
		"border-radius: 18px; padding: 7px 14px; font-size: 12px; font-weight: 600; }\n"
		"QPushButton[ncRole=\"danger\"] { background: @REDSOFT@; color: @RED@; border: none; "
		"border-radius: 18px; padding: 7px 14px; font-size: 12px; font-weight: 600; }\n"
		"QPushButton[ncRole=\"newFab\"] { background: @SURFACE@; color: @TEXT@; border: 1px solid @BORDER@; "
		"border-radius: 16px; padding: 11px 18px; font-size: 14px; font-weight: 700; text-align: left; }\n"
		"QPushButton[ncRole=\"newFab\"]:hover { background: @HOVER@; }\n"
		"QPushButton[ncRole=\"syncPill\"] { background: @GREENSOFT@; color: @GREEN@; border: none; "
		"border-radius: 16px; padding: 6px 12px; font-size: 12px; font-weight: 600; }\n"
		"QPushButton[ncRole=\"avatarBtn\"] { background: @ACCENT@; color: @ONACCENT@; border: 2px solid @GREEN@; "
		"border-radius: 18px; font-size: 13px; font-weight: 700; }\n"
		"QTableWidget { background: @SURFACE@; color: @TEXT@; border: 1px solid @BORDER@; "
		"border-radius: 14px; outline: none; gridline-color: @BORDER@; }\n"
		"QTableWidget::item { padding: 8px 10px; border-bottom: 1px solid @BORDER@; }\n"
		"QTableWidget::item:selected { background: @ACCENTSOFT@; color: @ACCENTTEXT@; }\n"
		"QHeaderView::section { background: @SIDEBG@; color: @TEXTSUB@; border: none; "
		"border-bottom: 1px solid @BORDER@; padding: 8px 10px; font-weight: 600; }\n"
		"QListWidget, QTreeWidget { background: @SURFACE@; color: @TEXT@; border: 1px solid @BORDER@; "
		"border-radius: 14px; padding: 6px; outline: none; }\n"
		"QListWidget::item, QTreeWidget::item { padding: 8px 10px; border-radius: 8px; }\n"
		"QListWidget::item:selected, QTreeWidget::item:selected { background: @ACCENTSOFT@; color: @ACCENTTEXT@; }\n"
		"QListWidget::item:hover, QTreeWidget::item:hover { background: @HOVER@; }\n"
		"QComboBox { background: @SURFACE@; color: @TEXT@; border: 1px solid @BORDER@; "
		"border-radius: 10px; padding: 6px 10px; }\n"
		"QLabel[ncMuted=\"true\"] { color: @TEXTSUB@; }\n"_q;

	qss.replace(u"@TEXTSUB@"_q, textSub);
	qss.replace(u"@TEXT@"_q, text);
	qss.replace(u"@SIDEBG@"_q, sideBg);
	qss.replace(u"@BORDER@"_q, border);
	qss.replace(u"@APPBG@"_q, appBg);
	qss.replace(u"@SURFACE@"_q, surface);
	qss.replace(u"@SEARCHBG@"_q, searchBg);
	qss.replace(u"@HOVER@"_q, surfaceHover);
	qss.replace(u"@ONACCENT@"_q, accentOnPrimary);
	qss.replace(u"@ACCENTSOFT@"_q, accentSoft);
	qss.replace(u"@ACCENTTEXT@"_q, accentText);
	qss.replace(u"@ACCENT@"_q, accent);
	qss.replace(u"@REDSOFT@"_q, redSoft);
	qss.replace(u"@RED@"_q, red);
	qss.replace(u"@GREENSOFT@"_q, greenSoft);
	qss.replace(u"@GREEN@"_q, green);
	setStyleSheet(qss);

	if (_statusBanner) {
		_statusBanner->setStyleSheet(
			u"color: %1; background: %2; border-radius: 12px; padding: 6px 12px; font-size: 12px;"_q
				.arg(textSub, surfaceSoft));
	}
	if (_themeToggleBtn) {
		_themeToggleBtn->setText(dark ? u"Switch to Light Mode"_q : u"Switch to Dark Mode"_q);
	}
	selectTab(_activeNavIndex);
	refreshAllViews();
	update();
}

void MainWidget::setupStores() {
	const auto dir = _bridge.nanoCloudDataDir();
	_photosStore = std::make_unique<IndexStore>(
		StoragePillar::Photos,
		dir + '/' + MapFileNameFor(StoragePillar::Photos));
	_driveStore = std::make_unique<IndexStore>(
		StoragePillar::Drive,
		dir + '/' + MapFileNameFor(StoragePillar::Drive));
	_fullPcStore = std::make_unique<IndexStore>(
		StoragePillar::FullPcBackup,
		dir + '/' + MapFileNameFor(StoragePillar::FullPcBackup));

	_photosStore->loadFromDisk();
	_driveStore->loadFromDisk();
	_fullPcStore->loadFromDisk();
	loadBackupFolders();

	const std::array<StoragePillar, 3> pillars = {
		StoragePillar::Photos,
		StoragePillar::Drive,
		StoragePillar::FullPcBackup,
	};
	for (int i = 0; i < 3; ++i) {
		auto *timer = new QTimer(this);
		timer->setSingleShot(true);
		timer->setInterval(2000);
		const auto p = pillars[i];
		connect(timer, &QTimer::timeout, this, [=] {
			if (auto *store = storeFor(p)) {
				store->saveToDiskAtomic();
				_bridge.uploadMapSnapshot(p, store->localFilePath());
				if (_statusBanner) {
					_statusBanner->setText(u"Cloud synced (%1)"_q.arg(MapTagFor(p)));
				}
			}
		});
		_mapSyncTimers[i] = timer;
	}
}

void MainWidget::scheduleMapSync(StoragePillar pillar) {
	if (auto *timer = _mapSyncTimers[PillarIndex(pillar)]) {
		timer->start();
	}
}

void MainWidget::setupSyncEngine() {
	_bridge.startMessageObserver([=](
			StoragePillar pillar,
			const QString &deviceId,
			qint64 serial,
			qint64 msgId,
			qint64 size,
			int partIndex,
			int partTotal,
			const QString &chunkGroupId) {
		auto *store = storeFor(pillar);
		if (!store) return;
		if (auto node = store->findBySerial(deviceId, serial)) {
			if (partTotal > 1 && partIndex >= 1) {
				if (int(node->parts.size()) < partTotal) {
					node->parts.resize(partTotal);
				}
				node->parts[partIndex - 1] = FilePart{ msgId, size };
				if (!chunkGroupId.isEmpty()) {
					node->chunkGroupId = chunkGroupId;
				}
			} else {
				node->parts.clear();
				node->parts.push_back(FilePart{ msgId, size });
			}
			store->putFile(*node);
			store->saveToDiskAtomic();
			refreshAllViews();
			scheduleMapSync(pillar);
			if (_statusBanner) {
				_statusBanner->setText(partTotal > 1
					? u"Uploaded chunk %1/%2"_q.arg(partIndex).arg(partTotal)
					: u"Saved cleanly to Unlimited Cloud (#%1)"_q.arg(serial));
			}
		}
	});
	pullRemoteMaps();
}

void MainWidget::pullRemoteMaps() {
	if (_syncStatusBtn) _syncStatusBtn->setText(u"Syncing..."_q);
	_bridge.fetchAndSyncMaps(
		[=](StoragePillar pillar, const QByteArray &jsonBytes) {
			if (auto *store = storeFor(pillar)) {
				if (store->mergeRemote(jsonBytes)) {
					store->saveToDiskAtomic();
					_remoteSyncCompleted = true;
					refreshAllViews();
					refreshWatchedPaths();
					if (_syncStatusBtn) _syncStatusBtn->setText(u"Synced"_q);
					if (_statusBanner) {
						_statusBanner->setText(u"Synced cloud map: %1"_q.arg(MapFileNameFor(pillar)));
					}
				}
			}
		},
		[=](StoragePillar pillar, const std::vector<IndexNode> &nodes) {
			if (auto *store = storeFor(pillar)) {
				for (const auto &n : nodes) {
					if (n.isDeleted) {
						IndexNode copy = n;
						copy.isDeleted = false;
						store->putFile(copy);
						store->softDelete(copy.path);
					} else {
						store->putFile(n);
					}
				}
				store->saveToDiskAtomic();
				_remoteSyncCompleted = true;
				scheduleMapSync(pillar);
				refreshAllViews();
				if (_syncStatusBtn) _syncStatusBtn->setText(u"Synced"_q);
			}
		});
}

void MainWidget::setupAutoSyncWatcher() {
	_fsWatcher = new QFileSystemWatcher(this);
	_watcherDebounce = new QTimer(this);
	_watcherDebounce->setSingleShot(true);
	_watcherDebounce->setInterval(3000);

	connect(_fsWatcher, &QFileSystemWatcher::directoryChanged, this, [=](const QString &) {
		if (!_remoteSyncCompleted) return;
		_watcherDebounce->start();
	});
	connect(_fsWatcher, &QFileSystemWatcher::fileChanged, this, [=](const QString &changedPath) {
		// Remote-First Sync Gate: never auto-upload before remote Telegram maps are merged.
		if (!_remoteSyncCompleted) return;
		if (!changedPath.isEmpty() && QFileInfo::exists(changedPath)) {
			std::function<void(const QString &)> checkDrive = [&](const QString &dir) {
				for (const auto &n : _driveStore->listActive(dir)) {
					if (n.isDir()) {
						checkDrive(n.path);
					} else if (n.isAutoSync && n.origPath == changedPath) {
						syncSingleLocalFileToPillar(changedPath, StoragePillar::Drive, true);
					}
				}
			};
			checkDrive(u"/"_q);
		}
		_watcherDebounce->start();
	});
	connect(_watcherDebounce, &QTimer::timeout, this, [=] {
		if (!_remoteSyncCompleted) return;
		if (!_backupFolders.isEmpty()) {
			runFullPcBackupNow();
		}
		refreshWatchedPaths();
	});
	refreshWatchedPaths();
}

void MainWidget::refreshWatchedPaths() {
	if (!_fsWatcher) return;
	if (!_fsWatcher->directories().isEmpty()) {
		_fsWatcher->removePaths(_fsWatcher->directories());
	}
	if (!_fsWatcher->files().isEmpty()) {
		_fsWatcher->removePaths(_fsWatcher->files());
	}
	for (const auto &folder : _backupFolders) {
		if (QDir(folder).exists()) {
			_fsWatcher->addPath(folder);
		}
	}
	std::function<void(const QString &)> watchAutoDrive = [&](const QString &dir) {
		for (const auto &n : _driveStore->listActive(dir)) {
			if (n.isDir()) {
				watchAutoDrive(n.path);
			} else if (n.isAutoSync && !n.origPath.isEmpty() && QFileInfo::exists(n.origPath)) {
				_fsWatcher->addPath(n.origPath);
			}
		}
	};
	watchAutoDrive(u"/"_q);
}

void MainWidget::handleShellLaunchArguments() {
	const auto args = QCoreApplication::arguments();
	for (int i = 1; i + 1 < args.size(); ++i) {
		const auto flag = args[i];
		const auto target = args[i + 1];
		StoragePillar pillar = StoragePillar::Drive;
		bool matched = false;
		if (flag == u"--nc-upload-pc"_q) {
			pillar = StoragePillar::FullPcBackup;
			matched = true;
			selectTab(kPagePc);
		} else if (flag == u"--nc-upload-drive"_q) {
			pillar = StoragePillar::Drive;
			matched = true;
			selectTab(kPageDrive);
		} else if (flag == u"--nc-upload-photos"_q) {
			pillar = StoragePillar::Photos;
			matched = true;
			selectTab(kPagePhotos);
		}
		if (!matched) continue;

		const QFileInfo fi(target);
		if (fi.isDir()) {
			if (pillar == StoragePillar::FullPcBackup && !_backupFolders.contains(target)) {
				_backupFolders.push_back(target);
				saveBackupFolders();
				runFullPcBackupNow();
			} else {
				QDirIterator it(target, QDir::Files | QDir::NoDotAndDotDot, QDirIterator::Subdirectories);
				while (it.hasNext()) {
					syncSingleLocalFileToPillar(it.next(), pillar, pillar == StoragePillar::FullPcBackup);
				}
			}
		} else if (fi.isFile()) {
			syncSingleLocalFileToPillar(target, pillar, pillar == StoragePillar::FullPcBackup);
		}
	}
}

void MainWidget::setupUi() {
	auto *rootLayout = new QHBoxLayout(this);
	rootLayout->setContentsMargins(0, 0, 0, 0);
	rootLayout->setSpacing(0);

	// Left Google Drive-style Sidebar (244px)
	_sidebar = new QFrame(this);
	_sidebar->setObjectName(u"ncSidebar"_q);
	_sidebar->setFixedWidth(244);
	auto *sideLayout = new QVBoxLayout(_sidebar);
	sideLayout->setContentsMargins(14, 18, 14, 14);
	sideLayout->setSpacing(5);

	auto *brandRow = new QHBoxLayout();
	brandRow->setSpacing(10);
	auto *brandBadge = new QLabel(u"N"_q, _sidebar);
	brandBadge->setFixedSize(32, 32);
	brandBadge->setAlignment(Qt::AlignCenter);
	brandBadge->setStyleSheet(
		"background: qlineargradient(x1:0,y1:0,x2:1,y2:1,stop:0 #1A73E8,stop:1 #6366F1);"
		"color: #FFFFFF; font-weight: 800; font-size: 15px; border-radius: 9px;");
	auto *brandName = new QLabel(u"NanoCloud"_q, _sidebar);
	brandName->setStyleSheet("font-size: 18px; font-weight: 800;");
	brandRow->addWidget(brandBadge);
	brandRow->addWidget(brandName, 1);
	sideLayout->addLayout(brandRow);
	sideLayout->addSpacing(8);

	_newBtn = MakeButton(u"+   New"_q, _sidebar, u"newFab"_q);
	connect(_newBtn, &QPushButton::clicked, this, [=] { showNewActionMenu(_newBtn); });
	sideLayout->addWidget(_newBtn);
	sideLayout->addSpacing(8);

	const QStringList tabs = {
		u"Photos"_q,
		u"Audio"_q,
		u"My Drive"_q,
		u"My PC"_q,
		u"Virtual Drive (N:)"_q,
		u"Trash"_q,
		u"Settings"_q,
	};
	for (int i = 0; i < tabs.size(); ++i) {
		if (i == kPagePc || i == kPageTrash) {
			auto *sep = new QFrame(_sidebar);
			sep->setFixedHeight(1);
			sep->setStyleSheet("background: rgba(128,128,128,0.16); margin: 4px 6px;");
			sideLayout->addWidget(sep);
		}
		auto *btn = new QPushButton(tabs[i], _sidebar);
		btn->setCursor(Qt::PointingHandCursor);
		connect(btn, &QPushButton::clicked, this, [=] { selectTab(i); });
		_navButtons.push_back(btn);
		sideLayout->addWidget(btn);
	}

	sideLayout->addStretch(1);

	auto *storageCard = new QFrame(_sidebar);
	storageCard->setObjectName(u"ncCard"_q);
	auto *scLayout = new QVBoxLayout(storageCard);
	scLayout->setContentsMargins(12, 10, 12, 10);
	scLayout->setSpacing(4);
	auto *scTitle = new QLabel(u"Cloud Storage: Unlimited"_q, storageCard);
	scTitle->setStyleSheet("font-size: 12px; font-weight: 700;");
	_storageMetaLabel = new QLabel(u"Calculating items..."_q, storageCard);
	_storageMetaLabel->setProperty("ncMuted", true);
	_storageMetaLabel->setWordWrap(true);
	_storageMetaLabel->setStyleSheet("font-size: 11px;");
	scLayout->addWidget(scTitle);
	scLayout->addWidget(_storageMetaLabel);
	sideLayout->addWidget(storageCard);

	rootLayout->addWidget(_sidebar);

	// Right Column: Top Header + Stack + Docked Audio Bar + Subtle Status Bar
	_rightPane = new QWidget(this);
	_rightPane->setObjectName(u"ncRightPane"_q);
	auto *rightLayout = new QVBoxLayout(_rightPane);
	rightLayout->setContentsMargins(0, 0, 0, 0);
	rightLayout->setSpacing(0);

	_topHeader = new QFrame(_rightPane);
	_topHeader->setObjectName(u"ncTopHeader"_q);
	_topHeader->setFixedHeight(64);
	auto *topRow = new QHBoxLayout(_topHeader);
	topRow->setContentsMargins(20, 10, 20, 10);
	topRow->setSpacing(12);

	_globalSearchEdit = new QLineEdit(_topHeader);
	_globalSearchEdit->setPlaceholderText(u"Search photos, folders, Drive & PC backups..."_q);
	connect(_globalSearchEdit, &QLineEdit::textChanged, this, [=](const QString &) {
		refreshAllViews();
	});
	topRow->addWidget(_globalSearchEdit, 1);

	_syncStatusBtn = MakeButton(u"Synced"_q, _topHeader, u"syncPill"_q);
	connect(_syncStatusBtn, &QPushButton::clicked, this, [=] { pullRemoteMaps(); });
	topRow->addWidget(_syncStatusBtn);

	const auto dispName = _bridge.accountDisplayName();
	const auto initial = dispName.isEmpty() ? u"N"_q : dispName.left(1).toUpper();
	_avatarBtn = MakeButton(initial, _topHeader, u"avatarBtn"_q);
	_avatarBtn->setFixedSize(36, 36);
	connect(_avatarBtn, &QPushButton::clicked, this, [=] { showAccountMenu(_avatarBtn); });
	topRow->addWidget(_avatarBtn);
	rightLayout->addWidget(_topHeader);

	_stack = new QStackedWidget(_rightPane);
	_stack->addWidget(buildPhotosPage());          // 0
	_stack->addWidget(buildAudioPage());           // 1
	_stack->addWidget(buildDrivePage());           // 2
	_stack->addWidget(buildFullPcPage());          // 3
	_stack->addWidget(buildVirtualDrivePage());    // 4
	_stack->addWidget(buildRecycleBinPage());      // 5
	_stack->addWidget(buildSettingsPage());        // 6
	_stack->addWidget(buildPhotoViewerPage());     // 7
	_stack->addWidget(buildDriveFileScreenPage()); // 8
	rightLayout->addWidget(_stack, 1);

	// Docked Bottom Audio Player Bar (hidden until track clicked)
	_dockedAudioBar = new QFrame(_rightPane);
	_dockedAudioBar->setObjectName(u"ncAudioBar"_q);
	_dockedAudioBar->setVisible(false);
	auto *abLayout = new QHBoxLayout(_dockedAudioBar);
	abLayout->setContentsMargins(18, 10, 18, 10);
	abLayout->setSpacing(10);
	auto *art = new QLabel(u"NC"_q, _dockedAudioBar);
	art->setFixedSize(34, 34);
	art->setAlignment(Qt::AlignCenter);
	art->setStyleSheet("background: #1A73E8; color: #FFFFFF; border-radius: 8px; font-weight: 700;");
	abLayout->addWidget(art);

	auto *abTxt = new QVBoxLayout();
	abTxt->setSpacing(1);
	_dockedAudioTitle = new QLabel(u"No track"_q, _dockedAudioBar);
	_dockedAudioTitle->setStyleSheet("font-weight: 700; font-size: 13px;");
	_dockedAudioSub = new QLabel(u""_q, _dockedAudioBar);
	_dockedAudioSub->setProperty("ncMuted", true);
	_dockedAudioSub->setStyleSheet("font-size: 11px;");
	abTxt->addWidget(_dockedAudioTitle);
	abTxt->addWidget(_dockedAudioSub);
	abLayout->addLayout(abTxt, 1);

	auto *abPlayNativeBtn = MakeButton(u"Play / Pause"_q, _dockedAudioBar, u"primary"_q);
	auto *abOpenBtn = MakeButton(u"Open External"_q, _dockedAudioBar);
	auto *abSaveBtn = MakeButton(u"Save"_q, _dockedAudioBar);
	auto *abShareBtn = MakeButton(u"Share"_q, _dockedAudioBar);
	auto *abCloseBtn = MakeButton(u"X"_q, _dockedAudioBar);
	connect(abPlayNativeBtn, &QPushButton::clicked, this, [=] {
		if (!_hasActiveAudio) return;
		if (_activeAudioNode.parts.size() == 1 && _activeAudioNode.parts.front().msgId > 0) {
			_bridge.playCloudAudioNatively(_activeAudioNode.parts.front().msgId, [=](bool ok) {
				if (!ok) openNodeWithDefaultOsApp(_activeAudioNode);
			});
		} else {
			openNodeWithDefaultOsApp(_activeAudioNode);
		}
	});
	connect(abOpenBtn, &QPushButton::clicked, this, [=] {
		if (_hasActiveAudio) openNodeWithDefaultOsApp(_activeAudioNode);
	});
	connect(abSaveBtn, &QPushButton::clicked, this, [=] {
		if (_hasActiveAudio) downloadNodeInteractive(_activeAudioNode);
	});
	connect(abShareBtn, &QPushButton::clicked, this, [=] {
		if (_hasActiveAudio) openDualShareDialog(_activeAudioNode);
	});
	connect(abCloseBtn, &QPushButton::clicked, this, [=] {
		_bridge.pauseOrResumeNativeAudio();
		_hasActiveAudio = false;
		refreshDockedAudioBar();
	});
	abLayout->addWidget(abPlayNativeBtn);
	abLayout->addWidget(abOpenBtn);
	abLayout->addWidget(abSaveBtn);
	abLayout->addWidget(abShareBtn);
	abLayout->addWidget(abCloseBtn);
	rightLayout->addWidget(_dockedAudioBar);

	_statusBanner = new QLabel(u"Ready - Unlimited Personal Cloud"_q, _rightPane);
	rightLayout->addWidget(_statusBanner);

	rootLayout->addWidget(_rightPane, 1);
	selectTab(kPagePhotos);
}

void MainWidget::openSettingsTab() {
	selectTab(kPageSettings);
}

void MainWidget::selectTab(int index) {
	if (index < 0 || index > kPageSettings) return;
	_activeNavIndex = index;
	if (_sidebar) _sidebar->setVisible(true);
	if (_topHeader) _topHeader->setVisible(true);
	if (_stack) _stack->setCurrentIndex(index);

	const QString accentSoft = _darkTheme ? u"rgba(138,180,248,0.18)"_q : u"#E8F0FE"_q;
	const QString accentText = _darkTheme ? u"#A8C7FA"_q : u"#1967D2"_q;
	const QString hoverBg = _darkTheme ? u"#2F3136"_q : u"#E8EEF6"_q;
	const QString normalText = _darkTheme ? u"#A8ABB0"_q : u"#5F6368"_q;

	for (int i = 0; i < int(_navButtons.size()); ++i) {
		const bool active = (i == index);
		_navButtons[i]->setStyleSheet(active
			? u"QPushButton { background: %1; color: %2; border: none; border-radius: 20px; "
			  "padding: 10px 14px; text-align: left; font-size: 13px; font-weight: 700; }"_q
				.arg(accentSoft, accentText)
			: u"QPushButton { background: transparent; color: %1; border: none; border-radius: 20px; "
			  "padding: 10px 14px; text-align: left; font-size: 13px; font-weight: 600; }"
			  "QPushButton:hover { background: %2; }"_q
				.arg(normalText, hoverBg));
	}
}

void MainWidget::showNewActionMenu(QPushButton *anchor) {
	QMenu menu(this);
	auto *upPhoto = menu.addAction(u"Upload Photos & Videos"_q);
	auto *upAudio = menu.addAction(u"Upload Audio Tracks"_q);
	menu.addSeparator();
	auto *upDrive = menu.addAction(u"Upload File to My Drive"_q);
	auto *upLive = menu.addAction(u"Add Live-Synced File (#autosync)"_q);
	auto *newFolder = menu.addAction(u"New Folder in My Drive"_q);
	menu.addSeparator();
	auto *addPc = menu.addAction(u"Add PC Folder for Auto-Backup"_q);

	connect(upPhoto, &QAction::triggered, this, [=] {
		selectTab(kPagePhotos);
		uploadPhotos();
	});
	connect(upAudio, &QAction::triggered, this, [=] {
		selectTab(kPageAudio);
		uploadAudio();
	});
	connect(upDrive, &QAction::triggered, this, [=] {
		selectTab(kPageDrive);
		uploadToDrive(false);
	});
	connect(upLive, &QAction::triggered, this, [=] {
		selectTab(kPageDrive);
		uploadToDrive(true);
	});
	connect(newFolder, &QAction::triggered, this, [=] {
		selectTab(kPageDrive);
		createDriveFolder();
	});
	connect(addPc, &QAction::triggered, this, [=] {
		selectTab(kPagePc);
		addBackupFolder();
	});

	menu.exec(anchor->mapToGlobal(QPoint(0, anchor->height() + 4)));
}

void MainWidget::showAccountMenu(QPushButton *anchor) {
	QMenu menu(this);
	auto *hdr = menu.addAction(
		u"%1 (%2) - Unlimited Cloud"_q.arg(_bridge.accountDisplayName(), _bridge.accountHandle()));
	hdr->setEnabled(false);
	menu.addSeparator();

	auto *themeAct = menu.addAction(_darkTheme ? u"Switch to Light Mode"_q : u"Switch to Dark Mode"_q);
	auto *trashAct = menu.addAction(u"Open Trash (#deleted)"_q);
	auto *syncAct = menu.addAction(u"Sync 3-Map Cloud Index Now"_q);
	menu.addSeparator();
	auto *signOutAct = menu.addAction(u"Sign Out"_q);

	connect(themeAct, &QAction::triggered, this, [=] { applyTheme(!_darkTheme); });
	connect(trashAct, &QAction::triggered, this, [=] { selectTab(kPageTrash); });
	connect(syncAct, &QAction::triggered, this, [=] { syncAllMapsToCloud(); });
	connect(signOutAct, &QAction::triggered, this, [=] {
		if (QMessageBox::question(
				this,
				u"Sign Out of NanoCloud"_q,
				u"Cloud maps and files remain backed up. Sign out on this PC?"_q)
			== QMessageBox::Yes) {
			_bridge.logoutAccount();
		}
	});

	menu.exec(anchor->mapToGlobal(QPoint(-140, anchor->height() + 6)));
}

void MainWidget::showPhotoFilterMenu(QPushButton *anchor) {
	QMenu menu(this);
	auto *allAct = menu.addAction((_photoMediaFilter == u"all"_q ? u"[x] "_q : u"[ ] "_q) + u"All Photos & Videos"_q);
	auto *picAct = menu.addAction((_photoMediaFilter == u"photos"_q ? u"[x] "_q : u"[ ] "_q) + u"Photos Only"_q);
	auto *vidAct = menu.addAction((_photoMediaFilter == u"videos"_q ? u"[x] "_q : u"[ ] "_q) + u"Videos Only"_q);

	connect(allAct, &QAction::triggered, this, [=] {
		_photoMediaFilter = u"all"_q;
		_photosFilterBtn->setText(u"Filter: All"_q);
		refreshPhotosList();
	});
	connect(picAct, &QAction::triggered, this, [=] {
		_photoMediaFilter = u"photos"_q;
		_photosFilterBtn->setText(u"Filter: Photos"_q);
		refreshPhotosList();
	});
	connect(vidAct, &QAction::triggered, this, [=] {
		_photoMediaFilter = u"videos"_q;
		_photosFilterBtn->setText(u"Filter: Videos"_q);
		refreshPhotosList();
	});
	menu.exec(anchor->mapToGlobal(QPoint(0, anchor->height() + 4)));
}

// -----------------------------------------------------------------------------
// Page 0: Photos + Folders + Full-Screen Black Gallery Viewer (Direct Tap)
// -----------------------------------------------------------------------------
QWidget *MainWidget::buildPhotosPage() {
	auto *page = new QWidget(this);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(22, 16, 22, 14);
	layout->setSpacing(12);

	auto *bar = new QHBoxLayout();
	_photosSegBtn = MakeButton(u"Photos"_q, page, u"soft"_q);
	_foldersSegBtn = MakeButton(u"Folders"_q, page);
	_photosFolderBackBtn = MakeButton(u"All Folders"_q, page);
	_photosFolderBackBtn->setVisible(false);
	_photosFilterBtn = MakeButton(u"Filter: All"_q, page);
	auto *uploadBtn = MakeButton(u"+ Upload Media"_q, page, u"primary"_q);

	connect(_photosSegBtn, &QPushButton::clicked, this, [=] {
		_photosShowFolders = false;
		_selectedPhotoFolder.clear();
		_photosSegBtn->setProperty("ncRole", u"soft"_q);
		_foldersSegBtn->setProperty("ncRole", u"default"_q);
		applyTheme(_darkTheme);
	});
	connect(_foldersSegBtn, &QPushButton::clicked, this, [=] {
		_photosShowFolders = true;
		_selectedPhotoFolder.clear();
		_photosSegBtn->setProperty("ncRole", u"default"_q);
		_foldersSegBtn->setProperty("ncRole", u"soft"_q);
		applyTheme(_darkTheme);
	});
	connect(_photosFolderBackBtn, &QPushButton::clicked, this, [=] {
		_selectedPhotoFolder.clear();
		refreshPhotosList();
	});
	connect(_photosFilterBtn, &QPushButton::clicked, this, [=] { showPhotoFilterMenu(_photosFilterBtn); });
	connect(uploadBtn, &QPushButton::clicked, this, [=] { uploadPhotos(); });

	bar->addWidget(_photosSegBtn);
	bar->addWidget(_foldersSegBtn);
	bar->addWidget(_photosFolderBackBtn);
	bar->addStretch(1);
	bar->addWidget(_photosFilterBtn);
	bar->addWidget(uploadBtn);
	layout->addLayout(bar);

	_photosGrid = new QListWidget(page);
	_photosGrid->setViewMode(QListView::IconMode);
	_photosGrid->setResizeMode(QListView::Adjust);
	_photosGrid->setMovement(QListView::Static);
	_photosGrid->setIconSize(QSize(164, 164));
	_photosGrid->setGridSize(QSize(184, 212));
	_photosGrid->setSpacing(10);
	_photosGrid->setWordWrap(true);
	connect(_photosGrid, &QListWidget::itemClicked, this, [=](QListWidgetItem *item) {
		if (!item) return;
		const auto kind = item->data(Qt::UserRole + 1).toString();
		if (kind == u"folder"_q) {
			_selectedPhotoFolder = item->data(Qt::UserRole).toString();
			refreshPhotosList();
			return;
		}
		const int idx = item->data(Qt::UserRole + 2).toInt();
		openPhotoViewerAt(idx);
	});
	layout->addWidget(_photosGrid, 1);
	return page;
}

void MainWidget::refreshPhotosList() {
	if (!_photosGrid) return;
	_photosGrid->clear();
	_viewerNodes.clear();

	const auto query = _globalSearchEdit ? _globalSearchEdit->text().trimmed() : QString();
	if (_photosFolderBackBtn) {
		_photosFolderBackBtn->setVisible(_photosShowFolders && !_selectedPhotoFolder.isEmpty());
	}

	std::vector<IndexNode> mediaNodes;
	std::function<void(const QString &)> walkPhotos = [&](const QString &dir) {
		for (const auto &node : _photosStore->listActive(dir)) {
			if (node.isDir()) {
				walkPhotos(node.path);
			} else {
				if (node.category == u"a"_q || IsAudioFileName(node.path)) continue;
				const bool isVid = IsVideoFileName(node.path);
				if (_photoMediaFilter == u"photos"_q && isVid) continue;
				if (_photoMediaFilter == u"videos"_q && !isVid) continue;
				if (!query.isEmpty() && !node.path.contains(query, Qt::CaseInsensitive)) continue;
				mediaNodes.push_back(node);
			}
		}
	};
	walkPhotos(u"/"_q);
	std::sort(mediaNodes.begin(), mediaNodes.end(), [](const IndexNode &a, const IndexNode &b) {
		return a.mtime > b.mtime;
	});

	if (_photosShowFolders && _selectedPhotoFolder.isEmpty()) {
		QMap<QString, int> folderCounts;
		for (const auto &node : mediaNodes) {
			const auto parent = IndexStore::ParentOf(node.path);
			const auto name = (parent == u"/"_q) ? u"Camera"_q : IndexStore::BaseOf(parent);
			folderCounts[name] += 1;
		}
		for (auto it = folderCounts.constBegin(); it != folderCounts.constEnd(); ++it) {
			auto *item = new QListWidgetItem(
				BuildExtBadgeIcon(u"DIR"_q, _darkTheme),
				u"%1\n%2 items"_q.arg(it.key()).arg(it.value()));
			item->setData(Qt::UserRole, it.key());
			item->setData(Qt::UserRole + 1, u"folder"_q);
			_photosGrid->addItem(item);
		}
		return;
	}

	for (const auto &node : mediaNodes) {
		if (_photosShowFolders && !_selectedPhotoFolder.isEmpty()) {
			const auto parent = IndexStore::ParentOf(node.path);
			const auto name = (parent == u"/"_q) ? u"Camera"_q : IndexStore::BaseOf(parent);
			if (name != _selectedPhotoFolder) continue;
		}
		const int idx = int(_viewerNodes.size());
		_viewerNodes.push_back(node);

		const auto dateStr = QDateTime::fromMSecsSinceEpoch(node.mtime).toString(u"MMM d, yyyy"_q);
		QPixmap cloudThumb;
		if (!node.parts.empty() && node.parts.front().msgId > 0) {
			cloudThumb = _bridge.cachedCloudThumbnail(node.parts.front().msgId);
		}
		auto *item = new QListWidgetItem(
			BuildPhotoThumbnailIcon(node, _darkTheme, cloudThumb),
			u"%1\n%2 | %3"_q.arg(IndexStore::BaseOf(node.path), FormatBytes(node.size), dateStr));
		item->setData(Qt::UserRole, node.path);
		item->setData(Qt::UserRole + 1, u"media"_q);
		item->setData(Qt::UserRole + 2, idx);
		_photosGrid->addItem(item);
	}
}

void MainWidget::uploadPhotos() {
	const auto files = QFileDialog::getOpenFileNames(
		this,
		u"Upload Photos & Videos"_q,
		QString(),
		u"Media (*.jpg *.jpeg *.png *.webp *.heic *.gif *.mp4 *.mov *.mkv);;All Files (*)"_q);
	if (files.isEmpty()) return;

	int count = 0;
	for (const auto &localPath : files) {
		const QFileInfo fi(localPath);
		if (!fi.exists() || fi.size() <= 0) continue;
		const auto serial = nextSerial();
		const auto mtime = fi.lastModified().toMSecsSinceEpoch();
		QString cid;
		const int parts = _bridge.uploadFileOrChunks(
			localPath, _bridge.deviceId(), serial, u"g"_q, mtime,
			QString(), StoragePillar::Photos, false, true, &cid);
		if (parts > 0) {
			IndexNode node;
			node.path = IndexStore::NormalizePath(u"/Camera/"_q + fi.fileName());
			node.origPath = localPath;
			node.deviceId = _bridge.deviceId();
			node.serial = serial;
			node.category = u"g"_q;
			node.size = fi.size();
			node.mtime = mtime;
			node.partialHash = computePartialHash(localPath);
			node.chunkGroupId = cid;
			_photosStore->putFile(std::move(node));
			++count;
		}
	}
	_photosStore->saveToDiskAtomic();
	refreshAllViews();
	_statusBanner->setText(u"Queued %1 media item(s) for upload."_q.arg(count));
}

QWidget *MainWidget::buildPhotoViewerPage() {
	auto *page = new QWidget(this);
	page->setStyleSheet("background: #000000; color: #FFFFFF;");
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(16, 14, 16, 16);
	layout->setSpacing(10);

	auto *top = new QHBoxLayout();
	auto *backBtn = new QPushButton(u"Back"_q, page);
	backBtn->setCursor(Qt::PointingHandCursor);
	backBtn->setStyleSheet(
		"background: rgba(255,255,255,0.14); color: #FFF; border: none; "
		"border-radius: 18px; padding: 8px 14px; font-weight: 600;");
	connect(backBtn, &QPushButton::clicked, this, [=] { selectTab(_returnPageIndex); });

	auto *titleCol = new QVBoxLayout();
	titleCol->setSpacing(1);
	_viewerTitleLabel = new QLabel(u"Photo"_q, page);
	_viewerTitleLabel->setStyleSheet("color: #FFFFFF; font-size: 14px; font-weight: 700;");
	_viewerMetaLabel = new QLabel(u""_q, page);
	_viewerMetaLabel->setStyleSheet("color: #9AA0A6; font-size: 11px;");
	titleCol->addWidget(_viewerTitleLabel);
	titleCol->addWidget(_viewerMetaLabel);

	auto *streamNativeBtn = new QPushButton(u"Stream Native"_q, page);
	auto *infoBtn = new QPushButton(u"Details"_q, page);
	auto *shareBtn = new QPushButton(u"Share"_q, page);
	auto *openBtn = new QPushButton(u"Open with"_q, page);
	auto *saveBtn = new QPushButton(u"Save"_q, page);
	auto *trashBtn = new QPushButton(u"Trash"_q, page);
	for (auto *b : { streamNativeBtn, infoBtn, shareBtn, openBtn, saveBtn, trashBtn }) {
		b->setCursor(Qt::PointingHandCursor);
		b->setStyleSheet(
			"background: rgba(255,255,255,0.14); color: #FFF; border: none; "
			"border-radius: 18px; padding: 7px 13px; font-weight: 600;");
	}
	streamNativeBtn->setStyleSheet(
		"background: #1A73E8; color: #FFF; border: none; "
		"border-radius: 18px; padding: 7px 14px; font-weight: 700;");

	connect(streamNativeBtn, &QPushButton::clicked, this, [=] {
		if (_viewerIndex >= 0 && _viewerIndex < int(_viewerNodes.size())) {
			const auto &n = _viewerNodes[_viewerIndex];
			if (n.parts.size() == 1 && n.parts.front().msgId > 0) {
				_bridge.openCloudMediaInNativeViewer(n.parts.front().msgId, [=](bool ok) {
					if (!ok) openGalleryNodeWithOs(n);
				});
			} else {
				openGalleryNodeWithOs(n);
			}
		}
	});
	connect(infoBtn, &QPushButton::clicked, this, [=] {
		_viewerInfoOpen = !_viewerInfoOpen;
		if (_viewerInfoPanel) _viewerInfoPanel->setVisible(_viewerInfoOpen);
	});
	connect(shareBtn, &QPushButton::clicked, this, [=] {
		if (_viewerIndex >= 0 && _viewerIndex < int(_viewerNodes.size())) {
			openDualShareDialog(_viewerNodes[_viewerIndex]);
		}
	});
	connect(openBtn, &QPushButton::clicked, this, [=] {
		if (_viewerIndex >= 0 && _viewerIndex < int(_viewerNodes.size())) {
			openGalleryNodeWithOs(_viewerNodes[_viewerIndex]);
		}
	});
	connect(saveBtn, &QPushButton::clicked, this, [=] {
		if (_viewerIndex >= 0 && _viewerIndex < int(_viewerNodes.size())) {
			saveGalleryNodeToPictures(_viewerNodes[_viewerIndex]);
		}
	});
	connect(trashBtn, &QPushButton::clicked, this, [=] {
		if (_viewerIndex >= 0 && _viewerIndex < int(_viewerNodes.size())) {
			deleteNodeInteractive(StoragePillar::Photos, _viewerNodes[_viewerIndex]);
			selectTab(_returnPageIndex);
		}
	});

	top->addWidget(backBtn);
	top->addSpacing(8);
	top->addLayout(titleCol, 1);
	top->addWidget(streamNativeBtn);
	top->addWidget(infoBtn);
	top->addWidget(shareBtn);
	top->addWidget(openBtn);
	top->addWidget(saveBtn);
	top->addWidget(trashBtn);
	layout->addLayout(top);

	auto *stageRow = new QHBoxLayout();
	auto *prevBtn = new QPushButton(u"<"_q, page);
	auto *nextBtn = new QPushButton(u">"_q, page);
	for (auto *arr : { prevBtn, nextBtn }) {
		arr->setFixedSize(44, 44);
		arr->setCursor(Qt::PointingHandCursor);
		arr->setStyleSheet(
			"background: rgba(255,255,255,0.16); color: #FFF; border: none; "
			"border-radius: 22px; font-size: 22px; font-weight: 700;");
	}
	connect(prevBtn, &QPushButton::clicked, this, [=] { stepPhotoViewer(-1); });
	connect(nextBtn, &QPushButton::clicked, this, [=] { stepPhotoViewer(1); });

	_viewerStageLabel = new QLabel(u"Loading..."_q, page);
	_viewerStageLabel->setAlignment(Qt::AlignCenter);
	_viewerStageLabel->setStyleSheet("color: #E3E3E3; font-size: 14px;");

	stageRow->addWidget(prevBtn);
	stageRow->addWidget(_viewerStageLabel, 1);
	stageRow->addWidget(nextBtn);
	layout->addLayout(stageRow, 1);

	_viewerInfoPanel = new QLabel(page);
	_viewerInfoPanel->setVisible(false);
	_viewerInfoPanel->setWordWrap(true);
	_viewerInfoPanel->setStyleSheet(
		"background: #1E1F22; color: #E3E3E3; border-radius: 14px; padding: 12px 16px; font-size: 12px;");
	layout->addWidget(_viewerInfoPanel);
	return page;
}

void MainWidget::openPhotoViewerAt(int index) {
	if (index < 0 || index >= int(_viewerNodes.size())) return;
	const auto &node = _viewerNodes[index];
	// Single-part cloud videos open directly in tdesktop's native byte-range streaming viewer.
	if (IsVideoFileName(node.path) && node.parts.size() == 1 && node.parts.front().msgId > 0) {
		_bridge.openCloudMediaInNativeViewer(node.parts.front().msgId, [=](bool ok) {
			if (!ok) {
				_returnPageIndex = _activeNavIndex;
				_viewerIndex = index;
				if (_sidebar) _sidebar->setVisible(false);
				if (_topHeader) _topHeader->setVisible(false);
				if (_stack) _stack->setCurrentIndex(kPagePhotoViewer);
				refreshPhotoViewer();
			}
		});
		return;
	}
	_returnPageIndex = _activeNavIndex;
	_viewerIndex = index;
	_viewerInfoOpen = false;
	if (_viewerInfoPanel) _viewerInfoPanel->setVisible(false);
	if (_sidebar) _sidebar->setVisible(false);
	if (_topHeader) _topHeader->setVisible(false);
	if (_stack) _stack->setCurrentIndex(kPagePhotoViewer);
	refreshPhotoViewer();
}

void MainWidget::stepPhotoViewer(int delta) {
	if (_viewerNodes.empty()) return;
	const int next = _viewerIndex + delta;
	if (next < 0 || next >= int(_viewerNodes.size())) return;
	_viewerIndex = next;
	refreshPhotoViewer();
}

void MainWidget::refreshPhotoViewer() {
	if (_viewerIndex < 0 || _viewerIndex >= int(_viewerNodes.size())) return;
	const auto &node = _viewerNodes[_viewerIndex];
	const auto name = IndexStore::BaseOf(node.path);
	const auto dateStr = QDateTime::fromMSecsSinceEpoch(node.mtime).toString(u"MMM d, yyyy"_q);

	_viewerTitleLabel->setText(name);
	_viewerMetaLabel->setText(u"%1 | %2"_q.arg(FormatBytes(node.size), dateStr));
	_viewerInfoPanel->setText(
		u"Path: %1\nOriginal: %2\nSize: %3 | Chunks: %4"_q
			.arg(node.path, node.origPath.isEmpty() ? u"Cloud only"_q : node.origPath)
			.arg(FormatBytes(node.size))
			.arg(node.parts.size()));

	if (IsVideoFileName(name)) {
		_viewerStageLabel->setPixmap(QPixmap());
		_viewerStageLabel->setText(
			u"[VIDEO] %1\n\nClick 'Stream Native' or 'Open with' above to play."_q.arg(name));
		return;
	}

	auto showFile = [=](const QString &filePath) {
		QPixmap pm(filePath);
		if (!pm.isNull()) {
			_viewerStageLabel->setPixmap(pm.scaled(
				960, 620, Qt::KeepAspectRatio, Qt::SmoothTransformation));
		}
	};

	if (!node.origPath.isEmpty() && QFileInfo::exists(node.origPath)) {
		showFile(node.origPath);
		return;
	}

	const auto cacheDir = _bridge.nanoCloudDataDir() + u"/preview_cache"_q;
	QDir().mkpath(cacheDir);
	const auto staged = u"%1/%2_%3"_q.arg(cacheDir).arg(node.serial).arg(name);
	if (QFileInfo::exists(staged)) {
		showFile(staged);
		return;
	}
	_viewerStageLabel->setPixmap(QPixmap());
	_viewerStageLabel->setText(u"[CLOUD] %1\nClick 'Open with' or 'Save' to fetch lossless image."_q.arg(name));
	if (!node.parts.empty() && node.parts.front().msgId > 0 && node.size <= 25LL * 1024 * 1024) {
		_bridge.downloadNodeParts(node, staged, [=](bool ok, const QString &localPath) {
			if (ok && _stack && _stack->currentIndex() == kPagePhotoViewer) {
				showFile(localPath);
			}
		});
	}
}

void MainWidget::openGalleryNodeWithOs(const IndexNode &node) {
	openNodeWithDefaultOsApp(node);
}

void MainWidget::saveGalleryNodeToPictures(const IndexNode &node) {
	const auto picRoot = QStandardPaths::writableLocation(QStandardPaths::PicturesLocation)
		+ u"/NanoCloud"_q;
	QDir().mkpath(picRoot);
	const auto dest = picRoot + '/' + IndexStore::BaseOf(node.path);
	if (!node.origPath.isEmpty() && QFileInfo::exists(node.origPath)) {
		QFile::copy(node.origPath, dest);
		_statusBanner->setText(u"Saved to Pictures/NanoCloud: %1"_q.arg(dest));
		return;
	}
	_statusBanner->setText(u"Saving %1 to Pictures/NanoCloud..."_q.arg(IndexStore::BaseOf(node.path)));
	_bridge.downloadNodeParts(node, dest, [=](bool ok, const QString &localPath) {
		_statusBanner->setText(ok
			? u"Saved to Pictures/NanoCloud -> %1"_q.arg(localPath)
			: u"Could not save %1"_q.arg(IndexStore::BaseOf(node.path)));
	});
}

// -----------------------------------------------------------------------------
// Page 1: Audio + Docked Bottom Audio Bar
// -----------------------------------------------------------------------------
QWidget *MainWidget::buildAudioPage() {
	auto *page = new QWidget(this);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(22, 16, 22, 14);
	layout->setSpacing(12);

	auto *hdr = new QHBoxLayout();
	auto *title = new QLabel(u"Audio & Recordings"_q, page);
	title->setStyleSheet("font-size: 18px; font-weight: 700;");
	auto *uploadBtn = MakeButton(u"+ Upload Audio"_q, page, u"primary"_q);
	connect(uploadBtn, &QPushButton::clicked, this, [=] { uploadAudio(); });
	hdr->addWidget(title, 1);
	hdr->addWidget(uploadBtn);
	layout->addLayout(hdr);

	_audioList = new QListWidget(page);
	connect(_audioList, &QListWidget::itemClicked, this, [=](QListWidgetItem *item) {
		if (!item) return;
		const int idx = item->data(Qt::UserRole).toInt();
		if (idx >= 0 && idx < int(_audioNodes.size())) {
			activateAudioTrack(_audioNodes[idx]);
		}
	});
	layout->addWidget(_audioList, 1);
	return page;
}

void MainWidget::refreshAudioList() {
	if (!_audioList) return;
	_audioList->clear();
	_audioNodes.clear();

	const auto query = _globalSearchEdit ? _globalSearchEdit->text().trimmed() : QString();
	std::function<void(const QString &)> walkAudio = [&](const QString &dir) {
		for (const auto &node : _photosStore->listActive(dir)) {
			if (node.isDir()) {
				walkAudio(node.path);
			} else if (node.category == u"a"_q || IsAudioFileName(node.path)) {
				if (!query.isEmpty() && !node.path.contains(query, Qt::CaseInsensitive)) continue;
				_audioNodes.push_back(node);
			}
		}
	};
	walkAudio(u"/"_q);
	std::sort(_audioNodes.begin(), _audioNodes.end(), [](const IndexNode &a, const IndexNode &b) {
		return a.mtime > b.mtime;
	});

	for (int i = 0; i < int(_audioNodes.size()); ++i) {
		const auto &node = _audioNodes[i];
		auto *item = new QListWidgetItem(
			BuildExtBadgeIcon(ExtBadgeFor(node.path), _darkTheme),
			u"%1   |   %2"_q.arg(IndexStore::BaseOf(node.path), FormatBytes(node.size)));
		item->setData(Qt::UserRole, i);
		_audioList->addItem(item);
	}
}

void MainWidget::uploadAudio() {
	const auto files = QFileDialog::getOpenFileNames(
		this,
		u"Upload Audio Tracks"_q,
		QString(),
		u"Audio (*.mp3 *.wav *.flac *.ogg *.m4a *.aac *.opus);;All Files (*)"_q);
	if (files.isEmpty()) return;

	int count = 0;
	for (const auto &localPath : files) {
		const QFileInfo fi(localPath);
		if (!fi.exists() || fi.size() <= 0) continue;
		const auto serial = nextSerial();
		const auto mtime = fi.lastModified().toMSecsSinceEpoch();
		QString cid;
		const int parts = _bridge.uploadFileOrChunks(
			localPath, _bridge.deviceId(), serial, u"a"_q, mtime,
			QString(), StoragePillar::Photos, false, false, &cid);
		if (parts > 0) {
			IndexNode node;
			node.path = IndexStore::NormalizePath(u"/Audio/"_q + fi.fileName());
			node.origPath = localPath;
			node.deviceId = _bridge.deviceId();
			node.serial = serial;
			node.category = u"a"_q;
			node.size = fi.size();
			node.mtime = mtime;
			node.partialHash = computePartialHash(localPath);
			node.chunkGroupId = cid;
			_photosStore->putFile(std::move(node));
			++count;
		}
	}
	_photosStore->saveToDiskAtomic();
	refreshAllViews();
	_statusBanner->setText(u"Queued %1 audio file(s) for upload."_q.arg(count));
}

void MainWidget::activateAudioTrack(const IndexNode &node) {
	_activeAudioNode = node;
	_hasActiveAudio = true;
	refreshDockedAudioBar();
}

void MainWidget::refreshDockedAudioBar() {
	if (!_dockedAudioBar) return;
	_dockedAudioBar->setVisible(_hasActiveAudio);
	if (!_hasActiveAudio) return;
	_dockedAudioTitle->setText(IndexStore::BaseOf(_activeAudioNode.path));
	_dockedAudioSub->setText(u"%1 | Ready in Audio Bar"_q.arg(FormatBytes(_activeAudioNode.size)));
}

// -----------------------------------------------------------------------------
// Page 2: My Drive (Breadcrumbs + Grid/List + Full-Pane File Screen)
// -----------------------------------------------------------------------------
QWidget *MainWidget::buildDrivePage() {
	auto *page = new QWidget(this);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(22, 16, 22, 14);
	layout->setSpacing(10);

	auto *top = new QHBoxLayout();
	_driveBreadcrumbBar = new QWidget(page);
	_driveBreadcrumbLayout = new QHBoxLayout(_driveBreadcrumbBar);
	_driveBreadcrumbLayout->setContentsMargins(0, 0, 0, 0);
	_driveBreadcrumbLayout->setSpacing(6);

	_driveModeToggleBtn = MakeButton(_driveGridMode ? u"List"_q : u"Grid"_q, page);
	auto *newFolderBtn = MakeButton(u"+ Folder"_q, page);
	auto *uploadBtn = MakeButton(u"+ Upload File"_q, page, u"primary"_q);

	connect(_driveModeToggleBtn, &QPushButton::clicked, this, [=] {
		_driveGridMode = !_driveGridMode;
		saveUiPreferences();
		_driveModeToggleBtn->setText(_driveGridMode ? u"List"_q : u"Grid"_q);
		refreshDriveList();
	});
	connect(newFolderBtn, &QPushButton::clicked, this, [=] { createDriveFolder(); });
	connect(uploadBtn, &QPushButton::clicked, this, [=] { uploadToDrive(false); });

	top->addWidget(_driveBreadcrumbBar, 1);
	top->addWidget(_driveModeToggleBtn);
	top->addWidget(newFolderBtn);
	top->addWidget(uploadBtn);
	layout->addLayout(top);

	_driveGridWidget = new QListWidget(page);
	_driveGridWidget->setViewMode(QListView::IconMode);
	_driveGridWidget->setResizeMode(QListView::Adjust);
	_driveGridWidget->setMovement(QListView::Static);
	_driveGridWidget->setIconSize(QSize(48, 48));
	_driveGridWidget->setGridSize(QSize(180, 112));
	_driveGridWidget->setSpacing(10);
	_driveGridWidget->setWordWrap(true);
	connect(_driveGridWidget, &QListWidget::itemClicked, this, [=](QListWidgetItem *item) {
		if (!item) return;
		const auto path = item->data(Qt::UserRole).toString();
		if (const auto node = _driveStore->get(path)) {
			if (node->isDir()) {
				_currentDriveDir = node->path;
				refreshDriveBreadcrumbs();
				refreshDriveList();
			} else {
				openDriveOrPcFileScreen(*node, StoragePillar::Drive);
			}
		}
	});
	layout->addWidget(_driveGridWidget, 1);

	_driveTable = new QTableWidget(0, 4, page);
	_driveTable->setHorizontalHeaderLabels({ u"Name"_q, u"Size"_q, u"Sync Mode"_q, u"Modified"_q });
	_driveTable->setSelectionBehavior(QAbstractItemView::SelectRows);
	_driveTable->setSelectionMode(QAbstractItemView::SingleSelection);
	_driveTable->setEditTriggers(QAbstractItemView::NoEditTriggers);
	_driveTable->verticalHeader()->setVisible(false);
	_driveTable->setShowGrid(false);
	_driveTable->horizontalHeader()->setStretchLastSection(true);
	connect(_driveTable, &QTableWidget::cellClicked, this, [=](int row, int) {
		const auto *item = _driveTable->item(row, 0);
		if (!item) return;
		const auto path = item->data(Qt::UserRole).toString();
		if (const auto node = _driveStore->get(path)) {
			if (node->isDir()) {
				_currentDriveDir = node->path;
				refreshDriveBreadcrumbs();
				refreshDriveList();
			} else {
				openDriveOrPcFileScreen(*node, StoragePillar::Drive);
			}
		}
	});
	layout->addWidget(_driveTable, 1);
	return page;
}

void MainWidget::refreshDriveBreadcrumbs() {
	if (!_driveBreadcrumbLayout) return;
	while (auto *item = _driveBreadcrumbLayout->takeAt(0)) {
		if (item->widget()) item->widget()->deleteLater();
		delete item;
	}
	auto *rootBtn = MakeButton(u"My Drive"_q, _driveBreadcrumbBar, u"soft"_q);
	connect(rootBtn, &QPushButton::clicked, this, [=] {
		_currentDriveDir = u"/"_q;
		refreshDriveBreadcrumbs();
		refreshDriveList();
	});
	_driveBreadcrumbLayout->addWidget(rootBtn);

	const auto parts = _currentDriveDir.split('/', Qt::SkipEmptyParts);
	QString accum;
	for (const auto &seg : parts) {
		accum += '/' + seg;
		const auto target = accum;
		auto *sep = new QLabel(u"/"_q, _driveBreadcrumbBar);
		_driveBreadcrumbLayout->addWidget(sep);
		auto *segBtn = MakeButton(seg, _driveBreadcrumbBar);
		connect(segBtn, &QPushButton::clicked, this, [=] {
			_currentDriveDir = target;
			refreshDriveBreadcrumbs();
			refreshDriveList();
		});
		_driveBreadcrumbLayout->addWidget(segBtn);
	}
	_driveBreadcrumbLayout->addStretch(1);
}

void MainWidget::refreshDriveList() {
	if (!_driveTable || !_driveGridWidget) return;
	const auto query = _globalSearchEdit ? _globalSearchEdit->text().trimmed() : QString();
	const bool useList = !_driveGridMode || !query.isEmpty();

	_driveGridWidget->setVisible(!useList);
	_driveTable->setVisible(useList);
	_driveGridWidget->clear();
	_driveTable->setRowCount(0);

	std::vector<IndexNode> nodes;
	if (!query.isEmpty()) {
		std::function<void(const QString &)> walk = [&](const QString &dir) {
			for (const auto &n : _driveStore->listActive(dir)) {
				if (n.path.contains(query, Qt::CaseInsensitive)) nodes.push_back(n);
				if (n.isDir()) walk(n.path);
			}
		};
		walk(u"/"_q);
	} else {
		nodes = _driveStore->listActive(_currentDriveDir);
	}

	if (!useList) {
		for (const auto &n : nodes) {
			const auto ext = ExtBadgeFor(n.path, n.isDir());
			const auto title = n.isDir()
				? u"%1\nFolder"_q.arg(IndexStore::BaseOf(n.path))
				: u"%1\n%2"_q.arg(IndexStore::BaseOf(n.path), FormatBytes(n.size));
			auto *item = new QListWidgetItem(BuildExtBadgeIcon(ext, _darkTheme), title);
			item->setData(Qt::UserRole, n.path);
			_driveGridWidget->addItem(item);
		}
		return;
	}

	for (const auto &n : nodes) {
		const int r = _driveTable->rowCount();
		_driveTable->insertRow(r);
		auto *nameItem = new QTableWidgetItem(
			BuildExtBadgeIcon(ExtBadgeFor(n.path, n.isDir()), _darkTheme),
			IndexStore::BaseOf(n.path));
		nameItem->setData(Qt::UserRole, n.path);
		_driveTable->setItem(r, 0, nameItem);
		_driveTable->setItem(r, 1, new QTableWidgetItem(n.isDir() ? u"-"_q : FormatBytes(n.size)));
		_driveTable->setItem(r, 2, new QTableWidgetItem(n.isDir() ? u"Folder"_q : (n.isAutoSync ? u"Live Sync"_q : u"Manual"_q)));
		_driveTable->setItem(r, 3, new QTableWidgetItem(
			QDateTime::fromMSecsSinceEpoch(n.mtime).toString(u"MMM d, yyyy"_q)));
	}
}

QString MainWidget::selectedDrivePath() const {
	if (_driveGridWidget && _driveGridWidget->isVisible()) {
		if (const auto *it = _driveGridWidget->currentItem()) {
			return it->data(Qt::UserRole).toString();
		}
	}
	if (_driveTable) {
		const int row = _driveTable->currentRow();
		if (row >= 0) {
			if (const auto *it = _driveTable->item(row, 0)) {
				return it->data(Qt::UserRole).toString();
			}
		}
	}
	return QString();
}

void MainWidget::createDriveFolder() {
	bool ok = false;
	const auto name = QInputDialog::getText(this, u"New Folder in My Drive"_q, u"Folder name:"_q,
		QLineEdit::Normal, QString(), &ok);
	if (!ok || name.trimmed().isEmpty()) return;
	const auto path = IndexStore::NormalizePath(_currentDriveDir + '/' + name.trimmed());
	_driveStore->mkdirp(path, false);
	_driveStore->saveToDiskAtomic();
	scheduleMapSync(StoragePillar::Drive);
	refreshAllViews();
}

void MainWidget::uploadToDrive(bool isAutoSync) {
	const auto files = QFileDialog::getOpenFileNames(
		this,
		isAutoSync ? u"Add Live-Synced File to My Drive"_q : u"Upload File to My Drive"_q);
	if (files.isEmpty()) return;

	int uploaded = 0;
	for (const auto &localPath : files) {
		const QFileInfo fi(localPath);
		if (!fi.exists() || fi.size() <= 0) continue;
		const auto drivePath = IndexStore::NormalizePath(_currentDriveDir + '/' + fi.fileName());
		const auto serial = nextSerial();
		const auto cat = CategoryForPath(localPath);
		const auto mtime = fi.lastModified().toMSecsSinceEpoch();
		QString cid;
		const int parts = _bridge.uploadFileOrChunks(
			localPath, _bridge.deviceId(), serial, cat, mtime,
			drivePath, StoragePillar::Drive, isAutoSync, cat == u"g"_q, &cid);
		if (parts > 0) {
			IndexNode node;
			node.path = drivePath;
			node.origPath = localPath;
			node.deviceId = _bridge.deviceId();
			node.serial = serial;
			node.category = cat;
			node.size = fi.size();
			node.mtime = mtime;
			node.partialHash = computePartialHash(localPath);
			node.chunkGroupId = cid;
			node.isAutoSync = isAutoSync;
			_driveStore->putFile(std::move(node));
			++uploaded;
		}
	}
	_driveStore->saveToDiskAtomic();
	refreshWatchedPaths();
	refreshAllViews();
	_statusBanner->setText(u"Queued %1 file(s) for My Drive."_q.arg(uploaded));
}

QWidget *MainWidget::buildDriveFileScreenPage() {
	auto *page = new QWidget(this);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(24, 20, 24, 24);
	layout->setSpacing(14);

	auto *top = new QHBoxLayout();
	auto *backBtn = MakeButton(u"Back"_q, page);
	connect(backBtn, &QPushButton::clicked, this, [=] { selectTab(_returnPageIndex); });
	top->addWidget(backBtn);
	top->addStretch(1);
	layout->addLayout(top);

	layout->addStretch(1);

	auto *centerCard = new QFrame(page);
	centerCard->setObjectName(u"ncCard"_q);
	centerCard->setMaximumWidth(560);
	auto *ccLayout = new QVBoxLayout(centerCard);
	ccLayout->setContentsMargins(28, 28, 28, 28);
	ccLayout->setSpacing(10);

	_fileScreenBadge = new QLabel(u"FILE"_q, centerCard);
	_fileScreenBadge->setFixedSize(76, 76);
	_fileScreenBadge->setAlignment(Qt::AlignCenter);
	_fileScreenName = new QLabel(u"Filename"_q, centerCard);
	_fileScreenName->setAlignment(Qt::AlignCenter);
	_fileScreenName->setWordWrap(true);
	_fileScreenName->setStyleSheet("font-size: 20px; font-weight: 800;");
	_fileScreenMeta = new QLabel(u""_q, centerCard);
	_fileScreenMeta->setAlignment(Qt::AlignCenter);
	_fileScreenMeta->setProperty("ncMuted", true);
	_fileScreenPath = new QLabel(u""_q, centerCard);
	_fileScreenPath->setAlignment(Qt::AlignCenter);
	_fileScreenPath->setWordWrap(true);
	_fileScreenPath->setProperty("ncMuted", true);

	auto *openWithBtn = MakeButton(u"Open with Default App"_q, centerCard, u"primary"_q);
	auto *row = new QHBoxLayout();
	auto *dlBtn = MakeButton(u"Download"_q, centerCard);
	auto *shareBtn = MakeButton(u"Share"_q, centerCard);
	_fileScreenRenameBtn = MakeButton(u"Rename"_q, centerCard);
	auto *trashBtn = MakeButton(u"Move to Trash"_q, centerCard, u"danger"_q);

	connect(openWithBtn, &QPushButton::clicked, this, [=] {
		if (_hasOpenedFile) openNodeWithDefaultOsApp(_openedFileNode);
	});
	connect(dlBtn, &QPushButton::clicked, this, [=] {
		if (_hasOpenedFile) downloadNodeInteractive(_openedFileNode);
	});
	connect(shareBtn, &QPushButton::clicked, this, [=] {
		if (_hasOpenedFile) openDualShareDialog(_openedFileNode);
	});
	connect(_fileScreenRenameBtn, &QPushButton::clicked, this, [=] {
		if (_hasOpenedFile) renameNodeInteractive(_openedFileNode);
	});
	connect(trashBtn, &QPushButton::clicked, this, [=] {
		if (_hasOpenedFile) {
			deleteNodeInteractive(_openedFilePillar, _openedFileNode);
			selectTab(_returnPageIndex);
		}
	});

	row->addWidget(dlBtn);
	row->addWidget(shareBtn);
	row->addWidget(_fileScreenRenameBtn);
	row->addWidget(trashBtn);

	ccLayout->addWidget(_fileScreenBadge, 0, Qt::AlignCenter);
	ccLayout->addWidget(_fileScreenName);
	ccLayout->addWidget(_fileScreenMeta);
	ccLayout->addWidget(_fileScreenPath);
	ccLayout->addSpacing(10);
	ccLayout->addWidget(openWithBtn);
	ccLayout->addLayout(row);

	layout->addWidget(centerCard, 0, Qt::AlignCenter);
	layout->addStretch(1);
	return page;
}

void MainWidget::openDriveOrPcFileScreen(const IndexNode &node, StoragePillar pillar) {
	_returnPageIndex = _activeNavIndex;
	_openedFileNode = node;
	_openedFilePillar = pillar;
	_hasOpenedFile = true;
	refreshDriveFileScreen();
	if (_stack) _stack->setCurrentIndex(kPageDriveFileScreen);
}

void MainWidget::refreshDriveFileScreen() {
	if (!_hasOpenedFile) return;
	const auto name = IndexStore::BaseOf(_openedFileNode.path);
	const auto ext = ExtBadgeFor(_openedFileNode.path);
	const auto bgHex = BadgeColorForExt(ext, _darkTheme).name();
	_fileScreenBadge->setText(ext);
	_fileScreenBadge->setStyleSheet(
		u"background: %1; color: #FFFFFF; border-radius: 18px; font-size: 20px; font-weight: 800;"_q
			.arg(bgHex));
	_fileScreenName->setText(name);
	const auto dateStr = QDateTime::fromMSecsSinceEpoch(_openedFileNode.mtime).toString(u"MMM d, yyyy"_q);
	_fileScreenMeta->setText(u"%1 | %2%3"_q
		.arg(FormatBytes(_openedFileNode.size), dateStr)
		.arg(_openedFileNode.isAutoSync ? u" | Live Sync"_q : QString()));
	_fileScreenPath->setText(
		u"Cloud path: %1\n%2"_q.arg(
			_openedFileNode.path,
			_openedFileNode.origPath.isEmpty() ? QString() : u"Local path: %1"_q.arg(_openedFileNode.origPath)));
	_fileScreenRenameBtn->setVisible(_openedFilePillar == StoragePillar::Drive);
}

void MainWidget::openNodeWithDefaultOsApp(const IndexNode &node) {
	if (!node.origPath.isEmpty() && QFileInfo::exists(node.origPath)) {
		QDesktopServices::openUrl(QUrl::fromLocalFile(node.origPath));
		return;
	}
	if (node.parts.empty() || node.parts.front().msgId <= 0) {
		_statusBanner->setText(u"File is still uploading or awaiting cloud confirmation."_q);
		return;
	}
	const auto baseName = IndexStore::BaseOf(node.path);
	const auto openCacheDir = _bridge.nanoCloudDataDir() + u"/open_cache"_q;
	QDir().mkpath(openCacheDir);
	const auto staged = openCacheDir + '/' + baseName;
	if (QFileInfo::exists(staged)) {
		QDesktopServices::openUrl(QUrl::fromLocalFile(staged));
		return;
	}
	_statusBanner->setText(u"Opening %1..."_q.arg(baseName));
	_bridge.downloadNodeParts(node, staged, [=](bool ok, const QString &localPath) {
		if (!ok) {
			_statusBanner->setText(u"Could not open %1"_q.arg(baseName));
			return;
		}
		QDesktopServices::openUrl(QUrl::fromLocalFile(localPath));
		_statusBanner->setText(u"Opened %1"_q.arg(baseName));
	});
}

void MainWidget::renameNodeInteractive(const IndexNode &node) {
	const auto oldName = IndexStore::BaseOf(node.path);
	bool ok = false;
	const auto newName = QInputDialog::getText(
		this, u"Rename in My Drive"_q, u"New name:"_q, QLineEdit::Normal, oldName, &ok);
	if (!ok || newName.trimmed().isEmpty() || newName.trimmed() == oldName) return;
	const auto newPath = IndexStore::NormalizePath(
		IndexStore::ParentOf(node.path) + '/' + newName.trimmed());
	if (_driveStore->move(node.path, newPath, false)) {
		_driveStore->saveToDiskAtomic();
		if (auto moved = _driveStore->get(newPath)) {
			_openedFileNode = *moved;
			refreshDriveFileScreen();
		}
		scheduleMapSync(StoragePillar::Drive);
		refreshAllViews();
		_statusBanner->setText(u"Renamed without re-uploading -> %1"_q.arg(newPath));
	}
}

void MainWidget::deleteNodeInteractive(StoragePillar pillar, const IndexNode &node) {
	auto *store = storeFor(pillar);
	if (!store) return;
	if (store->softDelete(node.path)) {
		syncDeletedStateCaption(pillar, node, true);
		store->saveToDiskAtomic();
		scheduleMapSync(pillar);
		refreshWatchedPaths();
		refreshAllViews();
		_statusBanner->setText(u"Moved to Trash (#deleted): %1"_q.arg(node.path));
	}
}

// -----------------------------------------------------------------------------
// Page 3: My PC (Windows Explorer Tree + Auto-Sync Watcher + 1-Click Restore)
// -----------------------------------------------------------------------------
QWidget *MainWidget::buildFullPcPage() {
	auto *page = new QWidget(this);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(22, 16, 22, 14);
	layout->setSpacing(10);

	auto *bar = new QHBoxLayout();
	auto *title = new QLabel(u"My PC - Auto-Sync & 1-Click Restore"_q, page);
	title->setStyleSheet("font-size: 17px; font-weight: 700;");
	auto *addFolderBtn = MakeButton(u"+ Add PC Folder"_q, page, u"primary"_q);
	auto *backupNowBtn = MakeButton(u"Back Up All Now"_q, page, u"soft"_q);
	auto *restoreAllBtn = MakeButton(u"1-Click Full Restore"_q, page);

	connect(addFolderBtn, &QPushButton::clicked, this, [=] { addBackupFolder(); });
	connect(backupNowBtn, &QPushButton::clicked, this, [=] { runFullPcBackupNow(); });
	connect(restoreAllBtn, &QPushButton::clicked, this, [=] { restoreAllPcFilesToOriginalPaths(); });

	bar->addWidget(title, 1);
	bar->addWidget(addFolderBtn);
	bar->addWidget(backupNowBtn);
	bar->addWidget(restoreAllBtn);
	layout->addLayout(bar);

	_pcFolderList = new QListWidget(page);
	_pcFolderList->setMaximumHeight(92);
	layout->addWidget(_pcFolderList);

	auto *split = new QSplitter(Qt::Horizontal, page);
	_pcDirTree = new QTreeWidget(split);
	_pcDirTree->setHeaderLabel(u"Synced Folders"_q);
	_pcDirTree->setMinimumWidth(220);

	_pcFilesTable = new QTableWidget(0, 4, split);
	_pcFilesTable->setHorizontalHeaderLabels({ u"Name"_q, u"Size"_q, u"Original PC Path"_q, u"Modified"_q });
	_pcFilesTable->setSelectionBehavior(QAbstractItemView::SelectRows);
	_pcFilesTable->setSelectionMode(QAbstractItemView::SingleSelection);
	_pcFilesTable->setEditTriggers(QAbstractItemView::NoEditTriggers);
	_pcFilesTable->verticalHeader()->setVisible(false);
	_pcFilesTable->setShowGrid(false);
	_pcFilesTable->horizontalHeader()->setStretchLastSection(true);

	connect(_pcDirTree, &QTreeWidget::itemClicked, this, [=](QTreeWidgetItem *item, int) {
		if (!item) return;
		_currentPcTreeDir = item->data(0, Qt::UserRole).toString();
		refreshPcFilesTable();
	});
	connect(_pcFilesTable, &QTableWidget::cellClicked, this, [=](int row, int) {
		const auto *item = _pcFilesTable->item(row, 0);
		if (!item) return;
		const auto path = item->data(Qt::UserRole).toString();
		if (const auto node = _fullPcStore->get(path)) {
			if (node->isDir()) {
				_currentPcTreeDir = node->path;
				refreshPcFilesTable();
			} else {
				openDriveOrPcFileScreen(*node, StoragePillar::FullPcBackup);
			}
		}
	});
	split->addWidget(_pcDirTree);
	split->addWidget(_pcFilesTable);
	split->setStretchFactor(1, 1);
	layout->addWidget(split, 1);
	return page;
}

QString MainWidget::selectedPcFilePath() const {
	if (!_pcFilesTable) return QString();
	const int row = _pcFilesTable->currentRow();
	if (row < 0) return QString();
	const auto *item = _pcFilesTable->item(row, 0);
	return item ? item->data(Qt::UserRole).toString() : QString();
}

void MainWidget::rebuildPcDirectoryTree() {
	if (!_pcDirTree) return;
	_pcDirTree->clear();
	auto *rootItem = new QTreeWidgetItem(_pcDirTree, { u"My PC (/)"_q });
	rootItem->setData(0, Qt::UserRole, u"/"_q);

	std::function<void(QTreeWidgetItem *, const QString &)> populate =
		[&](QTreeWidgetItem *parentItem, const QString &dirPath) {
			for (const auto &node : _fullPcStore->listActive(dirPath)) {
				if (node.isDir()) {
					auto *child = new QTreeWidgetItem(parentItem, { IndexStore::BaseOf(node.path) });
					child->setData(0, Qt::UserRole, node.path);
					populate(child, node.path);
				}
			}
		};
	populate(rootItem, u"/"_q);
	_pcDirTree->expandAll();
}

void MainWidget::refreshPcFilesTable() {
	if (!_pcFilesTable) return;
	_pcFilesTable->setRowCount(0);
	const auto query = _globalSearchEdit ? _globalSearchEdit->text().trimmed() : QString();

	std::vector<IndexNode> items;
	if (!query.isEmpty()) {
		std::function<void(const QString &)> walk = [&](const QString &dir) {
			for (const auto &n : _fullPcStore->listActive(dir)) {
				if (n.path.contains(query, Qt::CaseInsensitive)
					|| n.origPath.contains(query, Qt::CaseInsensitive)) {
					items.push_back(n);
				}
				if (n.isDir()) walk(n.path);
			}
		};
		walk(u"/"_q);
	} else {
		items = _fullPcStore->listActive(_currentPcTreeDir);
	}

	for (const auto &n : items) {
		const int r = _pcFilesTable->rowCount();
		_pcFilesTable->insertRow(r);
		auto *nameItem = new QTableWidgetItem(
			BuildExtBadgeIcon(ExtBadgeFor(n.path, n.isDir()), _darkTheme),
			IndexStore::BaseOf(n.path));
		nameItem->setData(Qt::UserRole, n.path);
		_pcFilesTable->setItem(r, 0, nameItem);
		_pcFilesTable->setItem(r, 1, new QTableWidgetItem(n.isDir() ? u"-"_q : FormatBytes(n.size)));
		_pcFilesTable->setItem(r, 2, new QTableWidgetItem(n.origPath.isEmpty() ? n.path : n.origPath));
		_pcFilesTable->setItem(r, 3, new QTableWidgetItem(
			QDateTime::fromMSecsSinceEpoch(n.mtime).toString(u"MMM d, yyyy"_q)));
	}
}

void MainWidget::restoreAllPcFilesToOriginalPaths() {
	std::vector<IndexNode> allFiles;
	std::function<void(const QString &)> collect = [&](const QString &dir) {
		for (const auto &node : _fullPcStore->listActive(dir)) {
			if (node.isDir()) {
				collect(node.path);
			} else if (!node.parts.empty() && !node.origPath.isEmpty()) {
				allFiles.push_back(node);
			}
		}
	};
	collect(u"/"_q);
	if (allFiles.empty()) {
		_statusBanner->setText(u"No synced PC files with original paths available to restore."_q);
		return;
	}
	const auto answer = QMessageBox::question(
		this,
		u"1-Click Full PC Restore"_q,
		u"Restore %1 backed-up files to their original PC paths?\n\n"
		"Choose Yes to Keep Both as 'name (1).ext' if a file exists, or No to Overwrite."_q.arg(allFiles.size()),
		QMessageBox::Yes | QMessageBox::No | QMessageBox::Cancel,
		QMessageBox::Yes);
	if (answer == QMessageBox::Cancel) return;

	const bool overwrite = (answer == QMessageBox::No);
	for (const auto &node : allFiles) {
		const auto targetPath = ResolveRestoreConflictPath(
			node.origPath,
			overwrite,
			[](const QString &p) { return QFileInfo::exists(p); });
		_bridge.downloadNodeParts(node, targetPath, nullptr);
	}
	_statusBanner->setText(u"1-Click Restore started for %1 PC files."_q.arg(allFiles.size()));
}

void MainWidget::loadBackupFolders() {
	_backupFolders.clear();
	QFile f(_bridge.nanoCloudDataDir() + u"/backup_folders.json"_q);
	if (!f.open(QIODevice::ReadOnly)) return;
	const auto doc = QJsonDocument::fromJson(f.readAll());
	for (const auto &v : doc.array()) {
		const auto p = v.toString();
		if (!p.isEmpty()) _backupFolders.push_back(p);
	}
}

void MainWidget::saveBackupFolders() const {
	QJsonArray arr;
	for (const auto &f : _backupFolders) arr.append(f);
	QFile out(_bridge.nanoCloudDataDir() + u"/backup_folders.json"_q);
	if (out.open(QIODevice::WriteOnly)) {
		out.write(QJsonDocument(arr).toJson(QJsonDocument::Compact));
	}
}

void MainWidget::addBackupFolder() {
	const auto dir = QFileDialog::getExistingDirectory(this, u"Select PC Folder for Auto-Backup"_q);
	if (dir.isEmpty() || _backupFolders.contains(dir)) return;
	_backupFolders.push_back(dir);
	saveBackupFolders();
	refreshWatchedPaths();
	refreshAllViews();
}

void MainWidget::syncSingleLocalFileToPillar(
		const QString &filePath,
		StoragePillar pillar,
		bool isAutoSync) {
	const QFileInfo fi(filePath);
	if (!fi.exists() || fi.size() <= 0) return;
	auto *store = storeFor(pillar);
	if (!store) return;

	const auto virtualPath = (pillar == StoragePillar::Drive)
		? IndexStore::NormalizePath(_currentDriveDir + '/' + fi.fileName())
		: (pillar == StoragePillar::Photos)
			? IndexStore::NormalizePath(u"/Camera/"_q + fi.fileName())
			: IndexStore::NormalizePath(filePath);
	const auto mtime = fi.lastModified().toMSecsSinceEpoch();
	const auto serial = nextSerial();
	const auto cat = (pillar == StoragePillar::Photos) ? u"g"_q : CategoryForPath(filePath);
	const auto drivePath = (pillar == StoragePillar::Drive) ? virtualPath : QString();
	QString cid;

	const int partTotal = _bridge.uploadFileOrChunks(
		filePath, _bridge.deviceId(), serial, cat, mtime, drivePath,
		pillar, isAutoSync, (pillar == StoragePillar::Photos) || (pillar == StoragePillar::Drive && cat == u"g"_q), &cid);
	if (partTotal > 0) {
		IndexNode node;
		node.path = virtualPath;
		node.origPath = filePath;
		node.deviceId = _bridge.deviceId();
		node.serial = serial;
		node.category = cat;
		node.size = fi.size();
		node.mtime = mtime;
		node.partialHash = computePartialHash(filePath);
		node.chunkGroupId = cid;
		node.isAutoSync = isAutoSync;
		store->putFile(std::move(node));
		store->saveToDiskAtomic();
		refreshWatchedPaths();
		refreshAllViews();
	}
}

void MainWidget::runFullPcBackupNow() {
	int queued = 0;
	int skipped = 0;
	for (const auto &rootFolder : _backupFolders) {
		QDirIterator it(rootFolder, QDir::Files | QDir::NoDotAndDotDot, QDirIterator::Subdirectories);
		while (it.hasNext()) {
			const auto filePath = it.next();
			const QFileInfo fi(filePath);
			if (!fi.exists() || fi.size() <= 0) continue;
			const auto virtualPath = IndexStore::NormalizePath(filePath);
			const auto existing = _fullPcStore->get(virtualPath);
			const auto mtime = fi.lastModified().toMSecsSinceEpoch();
			if (existing && existing->size == fi.size() && existing->mtime == mtime) {
				++skipped;
				continue;
			}
			const auto pHash = computePartialHash(filePath);
			if (!existing && _fullPcStore->findDuplicate(fi.size(), pHash)) {
				++skipped;
				continue;
			}
			const auto serial = nextSerial();
			const auto cat = CategoryForPath(filePath);
			QString cid;
			const int parts = _bridge.uploadFileOrChunks(
				filePath, _bridge.deviceId(), serial, cat, mtime, QString(),
				StoragePillar::FullPcBackup, true, false, &cid);
			if (parts > 0) {
				IndexNode node;
				node.path = virtualPath;
				node.origPath = filePath;
				node.deviceId = _bridge.deviceId();
				node.serial = serial;
				node.category = cat;
				node.size = fi.size();
				node.mtime = mtime;
				node.partialHash = pHash;
				node.chunkGroupId = cid;
				node.isAutoSync = true;
				_fullPcStore->putFile(std::move(node));
				++queued;
			}
		}
	}
	_fullPcStore->saveToDiskAtomic();
	refreshAllViews();
	_statusBanner->setText(u"My PC backup queued %1 files (%2 skipped as unchanged)."_q.arg(queued).arg(skipped));
}

// -----------------------------------------------------------------------------
// Pages 4, 5, 6: Virtual Drive, Trash (#deleted), Settings
// -----------------------------------------------------------------------------
QWidget *MainWidget::buildVirtualDrivePage() {
	auto *page = new QWidget(this);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(22, 16, 22, 14);
	layout->setSpacing(12);

	auto *title = new QLabel(u"Virtual Drive Mount (Windows Explorer)"_q, page);
	title->setStyleSheet("font-size: 18px; font-weight: 700;");
	layout->addWidget(title);

	auto *card = new QFrame(page);
	card->setObjectName(u"ncCard"_q);
	auto *cLayout = new QVBoxLayout(card);
	cLayout->setContentsMargins(18, 18, 18, 18);
	cLayout->setSpacing(10);

	auto *row = new QHBoxLayout();
	_driveLetterCombo = new QComboBox(card);
	_driveLetterCombo->addItems({ u"N:"_q, u"X:"_q, u"Z:"_q, u"M:"_q });
	_driveLabelEdit = new QLineEdit(u"NanoCloud Drive"_q, card);
	_diskCacheCheck = new QCheckBox(u"Stream chunks on demand (save local SSD)"_q, card);
	_diskCacheCheck->setChecked(true);
	auto *btnRow = new QHBoxLayout();
	auto *saveBtn = MakeButton(u"Save Config"_q, card);
	_mountDriveBtn = MakeButton(u"Mount Drive Now"_q, card, u"primary"_q);
	_unmountDriveBtn = MakeButton(u"Unmount"_q, card, u"danger"_q);
	_unmountDriveBtn->setEnabled(false);
	_openDriveBtn = MakeButton(u"Open in Explorer"_q, card, u"soft"_q);
	_openDriveBtn->setEnabled(false);

	connect(saveBtn, &QPushButton::clicked, this, [=] { saveVirtualDriveSettings(); });
	connect(_mountDriveBtn, &QPushButton::clicked, this, [=] { mountVirtualDriveNow(); });
	connect(_unmountDriveBtn, &QPushButton::clicked, this, [=] { unmountVirtualDriveNow(); });
	connect(_openDriveBtn, &QPushButton::clicked, this, [=] {
		const auto letter = (_mounter && _mounter->isMounted())
			? _mounter->mountedLetter()
			: _driveLetterCombo->currentText();
		QDesktopServices::openUrl(QUrl::fromLocalFile(letter + u"/"_q));
	});

	btnRow->addWidget(_mountDriveBtn);
	btnRow->addWidget(_unmountDriveBtn);
	btnRow->addWidget(_openDriveBtn);
	btnRow->addWidget(saveBtn);
	btnRow->addStretch(1);

	row->addWidget(new QLabel(u"Drive Letter:"_q, card));
	row->addWidget(_driveLetterCombo);
	row->addWidget(new QLabel(u"Volume Label:"_q, card));
	row->addWidget(_driveLabelEdit, 1);

	const bool hasWinFsp = VirtualDriveMounter::isWinFspInstalled();
	const auto rcloneBin = VirtualDriveMounter::findRcloneBinary();
	_driveMountStatus = new QLabel(
		u"WinFsp: %1   |   rclone: %2\nLoopback WebDAV (HTTP 206 Range + 1 MiB moov cache) starts on Mount."_q
			.arg(hasWinFsp ? u"Installed"_q : u"Not found (using net use fallback)"_q)
			.arg(!rcloneBin.isEmpty() ? u"Found"_q : u"Not found (put rclone.exe next to app or in PATH)"_q),
		card);
	_driveMountStatus->setWordWrap(true);
	_driveMountStatus->setProperty("ncMuted", true);

	cLayout->addLayout(row);
	cLayout->addWidget(_diskCacheCheck);
	cLayout->addLayout(btnRow);
	cLayout->addWidget(_driveMountStatus);
	layout->addWidget(card);
	layout->addStretch(1);
	return page;
}

QWidget *MainWidget::buildRecycleBinPage() {
	auto *page = new QWidget(this);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(22, 16, 22, 14);
	layout->setSpacing(10);

	auto *hdr = new QHBoxLayout();
	auto *title = new QLabel(u"Trash (#deleted - Unlimited Storage Recovery)"_q, page);
	title->setStyleSheet("font-size: 17px; font-weight: 700;");
	auto *restoreKeepBtn = MakeButton(u"Restore (Keep Both)"_q, page, u"primary"_q);
	auto *restoreOverwriteBtn = MakeButton(u"Restore (Overwrite)"_q, page);
	connect(restoreKeepBtn, &QPushButton::clicked, this, [=] { restoreSelectedRecycleItem(false); });
	connect(restoreOverwriteBtn, &QPushButton::clicked, this, [=] { restoreSelectedRecycleItem(true); });
	hdr->addWidget(title, 1);
	hdr->addWidget(restoreKeepBtn);
	hdr->addWidget(restoreOverwriteBtn);
	layout->addLayout(hdr);

	_recycleList = new QListWidget(page);
	layout->addWidget(_recycleList, 1);
	return page;
}

QWidget *MainWidget::buildSettingsPage() {
	auto *page = new QWidget(this);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(22, 16, 22, 14);
	layout->setSpacing(12);

	auto *title = new QLabel(u"NanoCloud Preferences"_q, page);
	title->setStyleSheet("font-size: 18px; font-weight: 700;");
	layout->addWidget(title);

	auto *card = new QFrame(page);
	card->setObjectName(u"ncCard"_q);
	auto *cLayout = new QVBoxLayout(card);
	cLayout->setContentsMargins(18, 18, 18, 18);
	cLayout->setSpacing(12);

	_statsLabel = new QLabel(card);
	_statsLabel->setWordWrap(true);
	cLayout->addWidget(_statsLabel);

	auto *btnRow = new QHBoxLayout();
	_themeToggleBtn = MakeButton(_darkTheme ? u"Switch to Light Mode"_q : u"Switch to Dark Mode"_q, card, u"soft"_q);
	_shellMenuBtn = MakeButton(
		IsExplorerContextMenuInstalled() ? u"Disable Explorer Right-Click Menu"_q : u"Enable Explorer Right-Click Menu"_q,
		card);
	auto *syncAllBtn = MakeButton(u"Sync All 3 Cloud Maps"_q, card, u"primary"_q);
	auto *signOutBtn = MakeButton(u"Sign Out"_q, card, u"danger"_q);

	connect(_themeToggleBtn, &QPushButton::clicked, this, [=] { applyTheme(!_darkTheme); });
	connect(_shellMenuBtn, &QPushButton::clicked, this, [=] { toggleExplorerContextMenu(); });
	connect(syncAllBtn, &QPushButton::clicked, this, [=] { syncAllMapsToCloud(); });
	connect(signOutBtn, &QPushButton::clicked, this, [=] {
		if (QMessageBox::question(this, u"Sign Out"_q, u"Sign out of NanoCloud on this PC?"_q) == QMessageBox::Yes) {
			_bridge.logoutAccount();
		}
	});

	btnRow->addWidget(_themeToggleBtn);
	btnRow->addWidget(_shellMenuBtn);
	btnRow->addWidget(syncAllBtn);
	btnRow->addWidget(signOutBtn);
	btnRow->addStretch(1);
	cLayout->addLayout(btnRow);
	layout->addWidget(card);
	layout->addStretch(1);
	return page;
}

void MainWidget::toggleExplorerContextMenu() {
	if (IsExplorerContextMenuInstalled()) {
		if (UnregisterExplorerContextMenu()) {
			_shellMenuBtn->setText(u"Enable Explorer Right-Click Menu"_q);
			_statusBanner->setText(u"Removed Explorer 'Upload to NanoCloud' context menu."_q);
		}
	} else {
		if (RegisterExplorerContextMenu(QCoreApplication::applicationFilePath())) {
			_shellMenuBtn->setText(u"Disable Explorer Right-Click Menu"_q);
			_statusBanner->setText(u"Added 'Upload to NanoCloud' to Windows Explorer right-click menu."_q);
		}
	}
}

void MainWidget::refreshAllViews() {
	if (_pcFolderList) {
		_pcFolderList->clear();
		for (const auto &f : _backupFolders) {
			_pcFolderList->addItem(u"[DIR] "_q + f);
		}
	}
	rebuildPcDirectoryTree();
	refreshPcFilesTable();
	refreshDriveBreadcrumbs();
	refreshDriveList();
	refreshPhotosList();
	refreshAudioList();
	refreshRecycleBin();
	refreshDockedAudioBar();

	const auto countFiles = [](IndexStore *store) {
		int c = 0;
		std::function<void(const QString &)> walk = [&](const QString &dir) {
			for (const auto &n : store->listActive(dir)) {
				if (n.isDir()) walk(n.path);
				else ++c;
			}
		};
		walk(u"/"_q);
		return c;
	};
	const int pCount = countFiles(_photosStore.get());
	const int dCount = countFiles(_driveStore.get());
	const int pcCount = countFiles(_fullPcStore.get());
	if (_storageMetaLabel) {
		_storageMetaLabel->setText(u"%1 Media | %2 Drive | %3 PC"_q.arg(pCount).arg(dCount).arg(pcCount));
	}
	if (_statsLabel) {
		_statsLabel->setText(u"Account: %1 (%2)\nMedia items: %3  |  My Drive items: %4  |  My PC backups: %5"_q
			.arg(_bridge.accountDisplayName(), _bridge.accountHandle())
			.arg(pCount).arg(dCount).arg(pcCount));
	}
}

// -----------------------------------------------------------------------------
// Shared Cloud Actions: Download, Dual Share, Trash, Virtual Drive
// -----------------------------------------------------------------------------
void MainWidget::downloadNodeInteractive(const IndexNode &node) {
	if (node.parts.empty() || node.parts.front().msgId <= 0) {
		_statusBanner->setText(u"File is still uploading or awaiting Cloud ID."_q);
		return;
	}
	const auto defaultDir = QStandardPaths::writableLocation(QStandardPaths::DownloadLocation);
	const auto suggested = defaultDir + '/' + IndexStore::BaseOf(node.path);
	const auto destPath = QFileDialog::getSaveFileName(this, u"Save Lossless File"_q, suggested);
	if (destPath.isEmpty()) return;

	_statusBanner->setText(u"Downloading %1..."_q.arg(IndexStore::BaseOf(node.path)));
	_bridge.downloadNodeParts(node, destPath, [=](bool ok, const QString &localPath) {
		_statusBanner->setText(ok
			? u"Saved -> %1"_q.arg(localPath)
			: u"Download failed for %1"_q.arg(IndexStore::BaseOf(node.path)));
	});
}

void MainWidget::openDualShareDialog(const IndexNode &node) {
	if (node.parts.empty() || node.parts.front().msgId <= 0) {
		_statusBanner->setText(u"Wait for Cloud upload confirmation before sharing."_q);
		return;
	}
	QDialog dlg(this);
	dlg.setWindowTitle(u"Share %1"_q.arg(IndexStore::BaseOf(node.path)));
	dlg.setMinimumWidth(420);

	auto *layout = new QVBoxLayout(&dlg);
	layout->setSpacing(10);

	auto *normalTitle = new QLabel(u"1. Download & Share via Windows Explorer"_q, &dlg);
	normalTitle->setStyleSheet("font-weight: 700;");
	layout->addWidget(normalTitle);
	auto *normalBtn = MakeButton(u"Download & Open in Explorer"_q, &dlg);
	layout->addWidget(normalBtn);

	auto *sep = new QFrame(&dlg);
	sep->setFrameShape(QFrame::HLine);
	layout->addWidget(sep);

	auto *fwdTitle = new QLabel(u"2. Instant Cloud Transfer (@username or +phone)"_q, &dlg);
	fwdTitle->setStyleSheet("font-weight: 700;");
	layout->addWidget(fwdTitle);

	auto *recipientEdit = new QLineEdit(&dlg);
	recipientEdit->setPlaceholderText(u"@username or +8801..."_q);
	layout->addWidget(recipientEdit);

	auto *stripCheck = new QCheckBox(u"Send cleanly without cloud metadata tags"_q, &dlg);
	stripCheck->setChecked(false);
	layout->addWidget(stripCheck);

	auto *forwardBtn = MakeButton(u"Send Instant Transfer"_q, &dlg, u"primary"_q);
	auto *closeBtn = MakeButton(u"Cancel"_q, &dlg);
	auto *btnRow = new QHBoxLayout();
	btnRow->addStretch(1);
	btnRow->addWidget(closeBtn);
	btnRow->addWidget(forwardBtn);
	layout->addLayout(btnRow);

	const auto msgId = node.parts.front().msgId;
	const auto baseName = IndexStore::BaseOf(node.path);

	connect(normalBtn, &QPushButton::clicked, &dlg, [=, &dlg] {
		dlg.accept();
		const auto shareCache = u"%1/shared/%2"_q.arg(_bridge.nanoCloudDataDir(), baseName);
		_statusBanner->setText(u"Preparing %1..."_q.arg(baseName));
		_bridge.downloadNodeParts(node, shareCache, [=](bool ok, const QString &localPath) {
			if (!ok) {
				_statusBanner->setText(u"Failed to prepare file to share."_q);
				return;
			}
			if (auto *cb = QApplication::clipboard()) {
				cb->setText(QDir::toNativeSeparators(localPath));
			}
			QProcess::startDetached(u"explorer.exe"_q, { u"/select,"_q + QDir::toNativeSeparators(localPath) });
			_statusBanner->setText(u"Opened in Explorer & copied path -> %1"_q.arg(localPath));
		});
	});

	connect(forwardBtn, &QPushButton::clicked, &dlg, [=, &dlg] {
		if (node.parts.size() > 1) {
			QMessageBox::information(&dlg, u"Chunked File"_q,
				u"Files > 1.9 GB use 'Download & Open in Explorer' to reassemble parts."_q);
			return;
		}
		const auto recipient = recipientEdit->text().trimmed();
		if (recipient.isEmpty()) return;
		forwardBtn->setEnabled(false);
		_bridge.forwardSavedMessageToRecipient(
			msgId, recipient, stripCheck->isChecked(),
			[=, &dlg](bool ok, const QString &info) {
				forwardBtn->setEnabled(true);
				_statusBanner->setText(info);
				if (ok) dlg.accept();
			});
	});

	connect(closeBtn, &QPushButton::clicked, &dlg, &QDialog::reject);
	dlg.exec();
}

void MainWidget::syncDeletedStateCaption(
		StoragePillar pillar,
		const IndexNode &node,
		bool deleted) {
	if (node.parts.empty()) return;
	const auto orig = node.origPath.isEmpty() ? node.path : node.origPath;
	const auto drivePath = (pillar == StoragePillar::Drive) ? node.path : QString();
	const bool includePhotos = (pillar == StoragePillar::Photos) || (node.category == u"g"_q);

	for (int i = 0; i < int(node.parts.size()); ++i) {
		const auto &part = node.parts[i];
		if (part.msgId <= 0) continue;
		const auto caption = BuildFileCaption(
			node.deviceId, node.serial, node.category, node.mtime, orig, drivePath,
			node.parts.size() > 1 ? (i + 1) : 0,
			node.parts.size() > 1 ? int(node.parts.size()) : 0,
			node.chunkGroupId, pillar, node.isAutoSync, includePhotos, deleted);
		_bridge.editSavedMessageCaption(part.msgId, caption);
	}
}

void MainWidget::refreshRecycleBin() {
	if (!_recycleList) return;
	_recycleList->clear();
	const auto addStoreItems = [&](StoragePillar pillar, IndexStore *store) {
		for (const auto &node : store->listRecycleBin()) {
			const auto key = IndexStore::RecycleKeyFor(node);
			auto *item = new QListWidgetItem(
				u"[%1]  %2  (%3)"_q.arg(MapTagFor(pillar), node.path, FormatBytes(node.size)));
			item->setData(Qt::UserRole, int(pillar));
			item->setData(Qt::UserRole + 1, key);
			_recycleList->addItem(item);
		}
	};
	addStoreItems(StoragePillar::Photos, _photosStore.get());
	addStoreItems(StoragePillar::Drive, _driveStore.get());
	addStoreItems(StoragePillar::FullPcBackup, _fullPcStore.get());
}

void MainWidget::restoreSelectedRecycleItem(bool overwrite) {
	if (!_recycleList || !_recycleList->currentItem()) return;
	const auto *item = _recycleList->currentItem();
	const auto pillar = static_cast<StoragePillar>(item->data(Qt::UserRole).toInt());
	const auto key = item->data(Qt::UserRole + 1).toString();
	auto *store = storeFor(pillar);
	if (!store) return;

	const auto restoredPath = store->restore(key, overwrite);
	if (!restoredPath.isEmpty()) {
		if (const auto restoredNode = store->get(restoredPath)) {
			syncDeletedStateCaption(pillar, *restoredNode, false);
		}
		store->saveToDiskAtomic();
		scheduleMapSync(pillar);
		refreshAllViews();
		_statusBanner->setText(u"Restored -> %1"_q.arg(restoredPath));
	}
}

void MainWidget::saveVirtualDriveSettings() {
	QJsonObject obj;
	obj.insert(u"letter"_q, _driveLetterCombo->currentText());
	obj.insert(u"label"_q, _driveLabelEdit->text().trimmed());
	obj.insert(u"diskCache"_q, _diskCacheCheck->isChecked());
	QFile out(_bridge.nanoCloudDataDir() + u"/virtual_drive.json"_q);
	if (out.open(QIODevice::WriteOnly)) {
		out.write(QJsonDocument(obj).toJson(QJsonDocument::Compact));
	}
	_driveMountStatus->setText(u"Saved: %1 (%2)"_q
		.arg(_driveLetterCombo->currentText(), _driveLabelEdit->text().trimmed()));
}

void MainWidget::mountVirtualDriveNow() {
	saveVirtualDriveSettings();
	const auto cacheDir = _bridge.nanoCloudDataDir() + u"/previas_cache"_q;
	if (!_webdav) {
		_webdav = std::make_unique<WebDavServer>(
			&_bridge,
			_photosStore.get(),
			_driveStore.get(),
			_fullPcStore.get(),
			cacheDir,
			this);
	}
	if (!_webdav->isRunning()) {
		QString err;
		if (!_webdav->start(&err)) {
			_driveMountStatus->setText(u"Failed to start local WebDAV server: %1"_q.arg(err));
			return;
		}
	}
	if (!_mounter) {
		_mounter = std::make_unique<VirtualDriveMounter>(this);
	}
	QString status;
	const bool mounted = _mounter->mount(
		_driveLetterCombo->currentText(),
		_webdav->port(),
		_webdav->bearerToken(),
		_driveLabelEdit->text().trimmed(),
		_diskCacheCheck->isChecked(),
		_bridge.nanoCloudDataDir() + u"/vfs_cache"_q,
		&status);
	_driveMountStatus->setText(status);
	_mountDriveBtn->setEnabled(!mounted);
	_unmountDriveBtn->setEnabled(mounted);
	_openDriveBtn->setEnabled(mounted);
	_statusBanner->setText(status);
}

void MainWidget::unmountVirtualDriveNow() {
	if (_mounter) _mounter->unmount();
	if (_webdav) _webdav->stop();
	_mountDriveBtn->setEnabled(true);
	_unmountDriveBtn->setEnabled(false);
	_openDriveBtn->setEnabled(false);
	_driveMountStatus->setText(u"Drive unmounted and local WebDAV server stopped."_q);
	_statusBanner->setText(u"Virtual Drive unmounted."_q);
}

void MainWidget::syncAllMapsToCloud() {
	_photosStore->saveToDiskAtomic();
	_driveStore->saveToDiskAtomic();
	_fullPcStore->saveToDiskAtomic();
	_bridge.uploadMapSnapshot(StoragePillar::Photos, _photosStore->localFilePath());
	_bridge.uploadMapSnapshot(StoragePillar::Drive, _driveStore->localFilePath());
	_bridge.uploadMapSnapshot(StoragePillar::FullPcBackup, _fullPcStore->localFilePath());
	_statusBanner->setText(u"Synced all 3 Cloud Maps (#map_photos, #map_drive, #map_fullpc)."_q);
}

qint64 MainWidget::nextSerial() {
	return ++_serialCounter;
}

QString MainWidget::computePartialHash(const QString &filePath) const {
	QFile f(filePath);
	if (!f.open(QIODevice::ReadOnly)) return QString();
	QCryptographicHash hash(QCryptographicHash::Sha256);
	const auto total = f.size();
	hash.addData(QByteArray::number(total));
	hash.addData(f.read(65536));
	if (total > 65536) {
		f.seek(total - 65536);
		hash.addData(f.read(65536));
	}
	return QString::fromLatin1(hash.result().toHex().left(16));
}

void MainWidget::setInnerFocus() {
	setFocus();
}

void MainWidget::paintEvent(QPaintEvent *e) {
	QPainter p(this);
	p.fillRect(e->rect(), _darkTheme ? QColor(0x13, 0x13, 0x14) : QColor(0xFF, 0xFF, 0xFF));
}

} // namespace NanoCloud
