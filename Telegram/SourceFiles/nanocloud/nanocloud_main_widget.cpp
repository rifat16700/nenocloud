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
#include <QtCore/QJsonArray>
#include <QtCore/QJsonDocument>
#include <QtCore/QJsonObject>
#include <QtCore/QProcess>
#include <QtCore/QSet>
#include <QtCore/QStandardPaths>
#include <QtGui/QClipboard>
#include <QtGui/QIcon>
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

constexpr int kSettingsTabIndex = 5;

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

[[nodiscard]] QString CategoryForPath(const QString &path) {
	const auto ext = QFileInfo(path).suffix().toLower();
	if (ext == u"jpg"_q || ext == u"jpeg"_q || ext == u"png"_q
		|| ext == u"webp"_q || ext == u"heic"_q || ext == u"gif"_q
		|| IsVideoFileName(path)) {
		return u"g"_q;
	}
	if (ext == u"mp3"_q || ext == u"wav"_q || ext == u"flac"_q
		|| ext == u"ogg"_q || ext == u"m4a"_q) {
		return u"a"_q;
	}
	return u"f"_q;
}

[[nodiscard]] QPushButton *MakeButton(
		const QString &text,
		QWidget *parent,
		bool primary = false,
		bool danger = false) {
	auto *btn = new QPushButton(text, parent);
	btn->setCursor(Qt::PointingHandCursor);
	btn->setFixedHeight(34);
	if (danger) {
		btn->setStyleSheet(
			"QPushButton { background: #5A1E24; color: #FFD8DC; border: 1px solid #82303A; "
			"border-radius: 7px; padding: 0 14px; font-weight: 600; }"
			"QPushButton:hover { background: #742830; }");
	} else if (primary) {
		btn->setStyleSheet(
			"QPushButton { background: #2AABEE; color: #FFFFFF; border: none; "
			"border-radius: 7px; padding: 0 14px; font-weight: 600; }"
			"QPushButton:hover { background: #229ED9; }");
	} else {
		btn->setStyleSheet(
			"QPushButton { background: #222B3B; color: #E2ECF9; border: 1px solid #303C52; "
			"border-radius: 7px; padding: 0 12px; font-weight: 500; }"
			"QPushButton:hover { background: #2B364B; }");
	}
	return btn;
}

void StyleTableWidget(QTableWidget *table) {
	table->setSelectionBehavior(QAbstractItemView::SelectRows);
	table->setSelectionMode(QAbstractItemView::SingleSelection);
	table->setEditTriggers(QAbstractItemView::NoEditTriggers);
	table->verticalHeader()->setVisible(false);
	table->setShowGrid(false);
	table->setAlternatingRowColors(false);
	table->horizontalHeader()->setStretchLastSection(true);
	table->setStyleSheet(
		"QTableWidget { background: #141A24; color: #E6EEF8; border: 1px solid #242E40; "
		"border-radius: 10px; outline: none; gridline-color: #1F2838; }"
		"QTableWidget::item { padding: 8px 10px; border-bottom: 1px solid #1C2433; }"
		"QTableWidget::item:selected { background: #23344D; color: #FFFFFF; }"
		"QHeaderView::section { background: #192130; color: #90A4BE; border: none; "
		"border-bottom: 1px solid #283347; padding: 8px 10px; font-weight: 600; }");
}

constexpr auto kListStyle =
	"QListWidget { background: #141A24; color: #E6EEF8; border: 1px solid #242E40; "
	"border-radius: 10px; padding: 6px; outline: none; }"
	"QListWidget::item { padding: 9px 12px; border-radius: 6px; }"
	"QListWidget::item:selected { background: #23344D; color: #FFFFFF; }"
	"QListWidget::item:hover { background: #1C2536; }";

constexpr auto kTreeStyle =
	"QTreeWidget { background: #141A24; color: #E6EEF8; border: 1px solid #242E40; "
	"border-radius: 10px; padding: 6px; outline: none; }"
	"QTreeWidget::item { padding: 5px 6px; border-radius: 5px; }"
	"QTreeWidget::item:selected { background: #23344D; color: #FFFFFF; }";

constexpr auto kSearchStyle =
	"QLineEdit { background: #141A24; color: #FFFFFF; border: 1px solid #2A3548; "
	"border-radius: 8px; padding: 7px 12px; font-size: 13px; }"
	"QLineEdit:focus { border: 1px solid #2AABEE; }";

[[nodiscard]] QIcon BuildPhotoThumbnailIcon(const IndexNode &node) {
	const QSize thumbSize(152, 152);
	QPixmap canvas(thumbSize);
	canvas.fill(QColor(0x18, 0x22, 0x33));

	const bool isVideo = IsVideoFileName(node.path);
	bool drewLocal = false;
	if (!isVideo && !node.origPath.isEmpty() && QFileInfo::exists(node.origPath)) {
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
			isVideo ? QColor(0x1B, 0x24, 0x3B) : QColor(0x17, 0x28, 0x36));
		p.setPen(Qt::NoPen);
		p.setBrush(isVideo ? QColor(0x2A, 0xAB, 0xEE, 200) : QColor(0x36, 0xC2, 0x9C, 200));
		p.drawRoundedRect(46, 48, 60, 42, 8, 8);
		p.setPen(QColor(0xFF, 0xFF, 0xFF));
		p.drawText(QRect(0, 48, thumbSize.width(), 42), Qt::AlignCenter,
			isVideo ? u"VIDEO"_q : u"PHOTO"_q);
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

} // namespace

MainWidget::MainWidget(
	QWidget *parent,
	Window::SessionController *controller)
: RpWidget(parent)
, _bridge(controller)
, _serialCounter(QDateTime::currentSecsSinceEpoch()) {
	setupStores();
	setupUi();
	setupSyncEngine();
	setupAutoSyncWatcher();
	refreshAllViews();
	QTimer::singleShot(1200, this, [=] { handleShellLaunchArguments(); });
}

IndexStore *MainWidget::storeFor(StoragePillar pillar) const {
	switch (pillar) {
	case StoragePillar::Photos: return _photosStore.get();
	case StoragePillar::Drive: return _driveStore.get();
	case StoragePillar::FullPcBackup: return _fullPcStore.get();
	}
	return _driveStore.get();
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

	// Debounced per-pillar map snapshot upload timers avoid spamming Saved Messages on batch uploads.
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
					_statusBanner->setText(
						u"Cloud Map synced: %1"_q.arg(MapTagFor(p)));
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
	// Capture confirmed Telegram server msgId for single files & multi-part 1.5 GiB chunks.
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
			_statusBanner->setText(
				partTotal > 1
					? u"Saved chunk %1/%2 -> msg %3"_q.arg(partIndex).arg(partTotal).arg(msgId)
					: u"Saved in Cloud (#%1 -> msg %2). Syncing map..."_q.arg(serial).arg(msgId));
		}
	});

	pullRemoteMaps();
}

void MainWidget::pullRemoteMaps() {
	_bridge.fetchAndSyncMaps(
		[=](StoragePillar pillar, const QByteArray &jsonBytes) {
			auto *store = storeFor(pillar);
			if (!store) return;
			if (store->mergeRemote(jsonBytes)) {
				store->saveToDiskAtomic();
				refreshAllViews();
				refreshWatchedPaths();
				_statusBanner->setText(
					u"Synced %1 from Cloud (rev %2)."_q
						.arg(MapFileNameFor(pillar))
						.arg(store->revision()));
			}
		},
		[=](StoragePillar pillar, const std::vector<IndexNode> &nodes) {
			auto *store = storeFor(pillar);
			if (!store) return;
			for (const auto &n : nodes) {
				if (n.isDeleted) {
					auto copy = n;
					copy.isDeleted = false;
					store->putFile(copy);
					store->softDelete(copy.path);
				} else {
					store->putFile(n);
				}
			}
			store->saveToDiskAtomic();
			refreshAllViews();
			scheduleMapSync(pillar);
			_statusBanner->setText(
				u"Self-healed %1 entries from Cloud captions."_q
					.arg(nodes.size()));
		});
}

void MainWidget::setupAutoSyncWatcher() {
	_fsWatcher = new QFileSystemWatcher(this);
	_watcherDebounce = new QTimer(this);
	_watcherDebounce->setSingleShot(true);
	_watcherDebounce->setInterval(3000);

	connect(_fsWatcher, &QFileSystemWatcher::directoryChanged, this, [=](const QString &) {
		_watcherDebounce->start();
	});
	connect(_fsWatcher, &QFileSystemWatcher::fileChanged, this, [=](const QString &changedPath) {
		if (!changedPath.isEmpty() && QFileInfo::exists(changedPath)) {
			// Check if it's a NanoDrive #autosync file and overwrite index entry if changed.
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
			selectTab(0);
		} else if (flag == u"--nc-upload-drive"_q) {
			pillar = StoragePillar::Drive;
			matched = true;
			selectTab(1);
		} else if (flag == u"--nc-upload-photos"_q) {
			pillar = StoragePillar::Photos;
			matched = true;
			selectTab(2);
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

	// Left navigation sidebar (100% pure NanoCloud UI).
	auto *sidebar = new QFrame(this);
	sidebar->setFixedWidth(232);
	sidebar->setStyleSheet(
		"QFrame { background-color: #121721; border-right: 1px solid #222B3A; }");
	auto *sideLayout = new QVBoxLayout(sidebar);
	sideLayout->setContentsMargins(14, 18, 14, 14);
	sideLayout->setSpacing(6);

	auto *brand = new QLabel(u"NanoCloud"_q, sidebar);
	brand->setStyleSheet(
		"color: #FFFFFF; font-size: 20px; font-weight: 700; border: none;");
	sideLayout->addWidget(brand);

	auto *subtitle = new QLabel(u"Unlimited Personal Cloud"_q, sidebar);
	subtitle->setStyleSheet(
		"color: #7D90AA; font-size: 11px; margin-bottom: 10px; border: none;");
	sideLayout->addWidget(subtitle);

	const QStringList tabs = {
		u"Full PC Backup"_q,
		u"NanoDrive"_q,
		u"NanoPhotos"_q,
		u"Virtual Drive (N:)"_q,
		u"Recycle Bin / Restore"_q,
		u"Settings"_q,
	};
	for (int i = 0; i < tabs.size(); ++i) {
		auto *btn = new QPushButton(tabs[i], sidebar);
		btn->setCursor(Qt::PointingHandCursor);
		connect(btn, &QPushButton::clicked, this, [=] {
			selectTab(i);
		});
		_navButtons.push_back(btn);
		sideLayout->addWidget(btn);
	}

	sideLayout->addStretch(1);

	_accountLabel = new QLabel(
		u"%1\n%2"_q.arg(_bridge.accountDisplayName(), _bridge.accountHandle()),
		sidebar);
	_accountLabel->setWordWrap(true);
	_accountLabel->setStyleSheet(
		"color: #B4C2D6; font-size: 12px; padding: 8px; "
		"background: #1B2331; border-radius: 8px; border: none;");
	sideLayout->addWidget(_accountLabel);

	rootLayout->addWidget(sidebar);

	// Right main column (status banner + stacked views).
	auto *rightPane = new QWidget(this);
	auto *rightLayout = new QVBoxLayout(rightPane);
	rightLayout->setContentsMargins(20, 16, 20, 16);
	rightLayout->setSpacing(12);

	_statusBanner = new QLabel(u"Ready — NanoCloud Syncing 3 Cloud Maps"_q, rightPane);
	_statusBanner->setStyleSheet(
		"color: #8FE3B6; background: #14221D; border: 1px solid #214034; "
		"border-radius: 8px; padding: 8px 12px; font-size: 12px;");
	rightLayout->addWidget(_statusBanner);

	_stack = new QStackedWidget(rightPane);
	_stack->addWidget(buildFullPcPage());
	_stack->addWidget(buildDrivePage());
	_stack->addWidget(buildPhotosPage());
	_stack->addWidget(buildVirtualDrivePage());
	_stack->addWidget(buildRecycleBinPage());
	_stack->addWidget(buildSettingsPage());
	rightLayout->addWidget(_stack, 1);

	rootLayout->addWidget(rightPane, 1);
	selectTab(1);
}

void MainWidget::openSettingsTab() {
	selectTab(kSettingsTabIndex);
}

QWidget *MainWidget::buildFullPcPage() {
	auto *page = new QWidget(_stack);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(0, 0, 0, 0);
	layout->setSpacing(10);

	auto *topRow = new QHBoxLayout();
	auto *header = new QLabel(u"Full PC Explorer Backup"_q, page);
	header->setStyleSheet("color: #FFFFFF; font-size: 18px; font-weight: 700;");
	_pcSearchEdit = new QLineEdit(page);
	_pcSearchEdit->setPlaceholderText(u"Search backed-up PC files or paths..."_q);
	_pcSearchEdit->setMaximumWidth(320);
	_pcSearchEdit->setStyleSheet(kSearchStyle);
	topRow->addWidget(header);
	topRow->addStretch(1);
	topRow->addWidget(_pcSearchEdit);
	layout->addLayout(topRow);

	auto *bar = new QHBoxLayout();
	auto *addFolderBtn = MakeButton(u"+ Add PC Folder"_q, page, true);
	auto *backupNowBtn = MakeButton(u"Backup Now"_q, page, true);
	auto *restoreAllBtn = MakeButton(u"1-Click Restore All"_q, page, false);
	auto *downloadBtn = MakeButton(u"Download"_q, page, false);
	auto *shareBtn = MakeButton(u"Share"_q, page, false);
	auto *delBtn = MakeButton(u"Recycle Bin"_q, page, false);
	bar->addWidget(addFolderBtn);
	bar->addWidget(backupNowBtn);
	bar->addWidget(restoreAllBtn);
	bar->addWidget(downloadBtn);
	bar->addWidget(shareBtn);
	bar->addWidget(delBtn);
	bar->addStretch(1);
	layout->addLayout(bar);

	auto *splitter = new QSplitter(Qt::Horizontal, page);
	auto *leftPane = new QWidget(splitter);
	auto *leftLay = new QVBoxLayout(leftPane);
	leftLay->setContentsMargins(0, 0, 6, 0);
	leftLay->setSpacing(6);

	auto *watchedLabel = new QLabel(u"Watched Folders (Auto-Sync)"_q, leftPane);
	watchedLabel->setStyleSheet("color: #9EB1C9; font-size: 12px; font-weight: 600;");
	leftLay->addWidget(watchedLabel);

	_pcFolderList = new QListWidget(leftPane);
	_pcFolderList->setFixedHeight(96);
	_pcFolderList->setStyleSheet(kListStyle);
	leftLay->addWidget(_pcFolderList);

	auto *treeLabel = new QLabel(u"PC Folder Tree"_q, leftPane);
	treeLabel->setStyleSheet("color: #9EB1C9; font-size: 12px; font-weight: 600;");
	leftLay->addWidget(treeLabel);

	_pcDirTree = new QTreeWidget(leftPane);
	_pcDirTree->setHeaderHidden(true);
	_pcDirTree->setStyleSheet(kTreeStyle);
	leftLay->addWidget(_pcDirTree, 1);

	_pcFilesTable = new QTableWidget(0, 5, splitter);
	_pcFilesTable->setHorizontalHeaderLabels({
		u"Name"_q,
		u"Original Path"_q,
		u"Size"_q,
		u"Modified"_q,
		u"Status"_q,
	});
	StyleTableWidget(_pcFilesTable);
	_pcFilesTable->setColumnWidth(0, 220);
	_pcFilesTable->setColumnWidth(1, 240);
	_pcFilesTable->setColumnWidth(2, 90);
	_pcFilesTable->setColumnWidth(3, 130);

	splitter->addWidget(leftPane);
	splitter->addWidget(_pcFilesTable);
	splitter->setStretchFactor(0, 1);
	splitter->setStretchFactor(1, 3);
	layout->addWidget(splitter, 1);

	connect(_pcSearchEdit, &QLineEdit::textChanged, this, [=] { refreshPcFilesTable(); });
	connect(_pcDirTree, &QTreeWidget::itemClicked, this, [=](QTreeWidgetItem *item, int) {
		if (!item) return;
		_currentPcTreeDir = item->data(0, Qt::UserRole).toString();
		refreshPcFilesTable();
	});
	connect(_pcFilesTable, &QTableWidget::cellDoubleClicked, this, [=](int row, int) {
		const auto *cell = _pcFilesTable->item(row, 0);
		if (!cell) return;
		if (cell->data(Qt::UserRole + 1).toBool()) {
			_currentPcTreeDir = cell->data(Qt::UserRole).toString();
			refreshPcFilesTable();
		} else if (const auto node = _fullPcStore->get(cell->data(Qt::UserRole).toString())) {
			downloadNodeInteractive(*node);
		}
	});
	connect(addFolderBtn, &QPushButton::clicked, this, [=] { addBackupFolder(); });
	connect(backupNowBtn, &QPushButton::clicked, this, [=] { runFullPcBackupNow(); });
	connect(restoreAllBtn, &QPushButton::clicked, this, [=] { restoreAllPcFilesToOriginalPaths(); });
	connect(downloadBtn, &QPushButton::clicked, this, [=] {
		const auto path = selectedPcFilePath();
		if (path.isEmpty()) return;
		if (const auto node = _fullPcStore->get(path)) {
			downloadNodeInteractive(*node);
		}
	});
	connect(shareBtn, &QPushButton::clicked, this, [=] {
		const auto path = selectedPcFilePath();
		if (path.isEmpty()) return;
		if (const auto node = _fullPcStore->get(path)) {
			openDualShareDialog(*node);
		}
	});
	connect(delBtn, &QPushButton::clicked, this, [=] {
		const auto path = selectedPcFilePath();
		if (path.isEmpty()) return;
		const auto existing = _fullPcStore->get(path);
		if (_fullPcStore->softDelete(path)) {
			if (existing) {
				syncDeletedStateCaption(StoragePillar::FullPcBackup, *existing, true);
			}
			_fullPcStore->saveToDiskAtomic();
			scheduleMapSync(StoragePillar::FullPcBackup);
			refreshAllViews();
			_statusBanner->setText(u"Moved to Recycle Bin (#deleted): %1"_q.arg(path));
		}
	});
	return page;
}

QWidget *MainWidget::buildDrivePage() {
	auto *page = new QWidget(_stack);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(0, 0, 0, 0);
	layout->setSpacing(10);

	auto *topRow = new QHBoxLayout();
	auto *header = new QLabel(u"NanoDrive"_q, page);
	header->setStyleSheet("color: #FFFFFF; font-size: 18px; font-weight: 700;");
	_driveSearchEdit = new QLineEdit(page);
	_driveSearchEdit->setPlaceholderText(u"Search in NanoDrive..."_q);
	_driveSearchEdit->setMaximumWidth(320);
	_driveSearchEdit->setStyleSheet(kSearchStyle);
	topRow->addWidget(header);
	topRow->addStretch(1);
	topRow->addWidget(_driveSearchEdit);
	layout->addLayout(topRow);

	_driveBreadcrumbBar = new QWidget(page);
	_driveBreadcrumbLayout = new QHBoxLayout(_driveBreadcrumbBar);
	_driveBreadcrumbLayout->setContentsMargins(0, 0, 0, 0);
	_driveBreadcrumbLayout->setSpacing(4);
	layout->addWidget(_driveBreadcrumbBar);

	auto *bar = new QHBoxLayout();
	auto *upBtn = MakeButton(u"Up"_q, page, false);
	auto *mkdirBtn = MakeButton(u"+ Folder"_q, page, false);
	auto *uploadManualBtn = MakeButton(u"+ Manual"_q, page, true);
	auto *uploadAutoBtn = MakeButton(u"+ Auto-Sync"_q, page, true);
	auto *downloadBtn = MakeButton(u"Download"_q, page, false);
	auto *shareBtn = MakeButton(u"Share"_q, page, false);
	auto *renameBtn = MakeButton(u"Rename"_q, page, false);
	auto *delBtn = MakeButton(u"Delete"_q, page, false);
	bar->addWidget(upBtn);
	bar->addWidget(mkdirBtn);
	bar->addWidget(uploadManualBtn);
	bar->addWidget(uploadAutoBtn);
	bar->addWidget(downloadBtn);
	bar->addWidget(shareBtn);
	bar->addWidget(renameBtn);
	bar->addWidget(delBtn);
	bar->addStretch(1);
	layout->addLayout(bar);

	_driveTable = new QTableWidget(0, 5, page);
	_driveTable->setHorizontalHeaderLabels({
		u"Name"_q,
		u"Type"_q,
		u"Sync Mode"_q,
		u"Size"_q,
		u"Modified"_q,
	});
	StyleTableWidget(_driveTable);
	_driveTable->setColumnWidth(0, 280);
	_driveTable->setColumnWidth(1, 90);
	_driveTable->setColumnWidth(2, 110);
	_driveTable->setColumnWidth(3, 95);
	layout->addWidget(_driveTable, 1);

	connect(_driveSearchEdit, &QLineEdit::textChanged, this, [=] { refreshDriveList(); });
	connect(upBtn, &QPushButton::clicked, this, [=] {
		if (_currentDriveDir != u"/"_q) {
			_currentDriveDir = IndexStore::ParentOf(_currentDriveDir);
			refreshDriveList();
		}
	});
	connect(mkdirBtn, &QPushButton::clicked, this, [=] { createDriveFolder(); });
	connect(uploadManualBtn, &QPushButton::clicked, this, [=] { uploadToDrive(false); });
	connect(uploadAutoBtn, &QPushButton::clicked, this, [=] { uploadToDrive(true); });
	connect(downloadBtn, &QPushButton::clicked, this, [=] {
		const auto path = selectedDrivePath();
		if (path.isEmpty()) return;
		if (const auto node = _driveStore->get(path); node && !node->isDir()) {
			downloadNodeInteractive(*node);
		}
	});
	connect(shareBtn, &QPushButton::clicked, this, [=] {
		const auto path = selectedDrivePath();
		if (path.isEmpty()) return;
		if (const auto node = _driveStore->get(path); node && !node->isDir()) {
			openDualShareDialog(*node);
		}
	});
	connect(renameBtn, &QPushButton::clicked, this, [=] { renameSelectedDriveItem(); });
	connect(delBtn, &QPushButton::clicked, this, [=] { deleteSelectedDriveItem(); });
	connect(_driveTable, &QTableWidget::cellDoubleClicked, this, [=](int row, int) {
		const auto *cell = _driveTable->item(row, 0);
		if (!cell) return;
		if (cell->data(Qt::UserRole + 1).toBool()) {
			_currentDriveDir = cell->data(Qt::UserRole).toString();
			refreshDriveList();
		} else if (const auto node = _driveStore->get(cell->data(Qt::UserRole).toString())) {
			downloadNodeInteractive(*node);
		}
	});
	return page;
}

QWidget *MainWidget::buildPhotosPage() {
	auto *page = new QWidget(_stack);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(0, 0, 0, 0);
	layout->setSpacing(10);

	auto *topRow = new QHBoxLayout();
	auto *header = new QLabel(u"NanoPhotos — Lossless Gallery"_q, page);
	header->setStyleSheet("color: #FFFFFF; font-size: 18px; font-weight: 700;");
	_photosSearchEdit = new QLineEdit(page);
	_photosSearchEdit->setPlaceholderText(u"Search photos or videos..."_q);
	_photosSearchEdit->setMaximumWidth(260);
	_photosSearchEdit->setStyleSheet(kSearchStyle);
	_photosFilterCombo = new QComboBox(page);
	_photosFilterCombo->addItems({ u"All Media"_q, u"Photos Only"_q, u"Videos Only"_q });
	topRow->addWidget(header);
	topRow->addStretch(1);
	topRow->addWidget(_photosSearchEdit);
	topRow->addWidget(_photosFilterCombo);
	layout->addLayout(topRow);

	auto *bar = new QHBoxLayout();
	auto *uploadBtn = MakeButton(u"+ Upload Photos / Videos"_q, page, true);
	auto *downloadBtn = MakeButton(u"Download Original"_q, page, false);
	auto *shareBtn = MakeButton(u"Share"_q, page, false);
	auto *delBtn = MakeButton(u"Recycle Bin"_q, page, false);
	bar->addWidget(uploadBtn);
	bar->addWidget(downloadBtn);
	bar->addWidget(shareBtn);
	bar->addWidget(delBtn);
	bar->addStretch(1);
	layout->addLayout(bar);

	_photosGrid = new QListWidget(page);
	_photosGrid->setViewMode(QListView::IconMode);
	_photosGrid->setResizeMode(QListView::Adjust);
	_photosGrid->setMovement(QListView::Static);
	_photosGrid->setIconSize(QSize(152, 152));
	_photosGrid->setGridSize(QSize(172, 200));
	_photosGrid->setSpacing(12);
	_photosGrid->setWordWrap(true);
	_photosGrid->setStyleSheet(
		"QListWidget { background: #141A24; color: #E6EEF8; border: 1px solid #242E40; "
		"border-radius: 10px; padding: 10px; outline: none; }"
		"QListWidget::item { background: #192130; border-radius: 10px; padding: 6px; }"
		"QListWidget::item:selected { background: #23344D; border: 2px solid #2AABEE; color: #FFFFFF; }");
	layout->addWidget(_photosGrid, 1);

	connect(_photosSearchEdit, &QLineEdit::textChanged, this, [=] { refreshPhotosList(); });
	connect(_photosFilterCombo, &QComboBox::currentIndexChanged, this, [=](int idx) {
		_photoMediaFilter = (idx == 1) ? u"photos"_q : (idx == 2) ? u"videos"_q : u"all"_q;
		refreshPhotosList();
	});
	connect(_photosGrid, &QListWidget::itemDoubleClicked, this, [=](QListWidgetItem *item) {
		if (!item) return;
		if (const auto node = _photosStore->get(item->data(Qt::UserRole).toString())) {
			downloadNodeInteractive(*node);
		}
	});
	connect(uploadBtn, &QPushButton::clicked, this, [=] { uploadPhotos(); });
	connect(downloadBtn, &QPushButton::clicked, this, [=] {
		const auto path = selectedPhotoPath();
		if (path.isEmpty()) return;
		if (const auto node = _photosStore->get(path)) {
			downloadNodeInteractive(*node);
		}
	});
	connect(shareBtn, &QPushButton::clicked, this, [=] {
		const auto path = selectedPhotoPath();
		if (path.isEmpty()) return;
		if (const auto node = _photosStore->get(path)) {
			openDualShareDialog(*node);
		}
	});
	connect(delBtn, &QPushButton::clicked, this, [=] { deleteSelectedPhoto(); });
	return page;
}

QWidget *MainWidget::buildVirtualDrivePage() {
	auto *page = new QWidget(_stack);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(0, 0, 0, 0);
	layout->setSpacing(12);

	auto *header = new QLabel(u"Windows Virtual Drive (Custom Drive Letter)"_q, page);
	header->setStyleSheet("color: #FFFFFF; font-size: 17px; font-weight: 700;");
	layout->addWidget(header);

	auto *card = new QFrame(page);
	card->setStyleSheet(
		"QFrame { background: #141A24; border: 1px solid #242E40; border-radius: 10px; }");
	auto *form = new QVBoxLayout(card);
	form->setContentsMargins(18, 18, 18, 18);
	form->setSpacing(12);

	auto *row1 = new QHBoxLayout();
	auto *l1 = new QLabel(u"Drive Letter:"_q, card);
	l1->setStyleSheet("color: #DCE6F5; border: none;");
	_driveLetterCombo = new QComboBox(card);
	_driveLetterCombo->addItems({ u"N:"_q, u"T:"_q, u"Z:"_q, u"M:"_q, u"X:"_q, u"V:"_q });
	_driveLetterCombo->setFixedWidth(90);
	row1->addWidget(l1);
	row1->addWidget(_driveLetterCombo);
	row1->addStretch(1);
	form->addLayout(row1);

	auto *row2 = new QHBoxLayout();
	auto *l2 = new QLabel(u"Volume Label:"_q, card);
	l2->setStyleSheet("color: #DCE6F5; border: none;");
	_driveLabelEdit = new QLineEdit(u"NanoCloud"_q, card);
	_driveLabelEdit->setFixedWidth(220);
	row2->addWidget(l2);
	row2->addWidget(_driveLabelEdit);
	row2->addStretch(1);
	form->addLayout(row2);

	_diskCacheCheck = new QCheckBox(
		u"Enable optional local disk cache for fast random reads"_q,
		card);
	_diskCacheCheck->setStyleSheet("color: #B4C2D6; border: none;");
	form->addWidget(_diskCacheCheck);

	auto *saveBtn = MakeButton(u"Save Drive Configuration"_q, card, true);
	form->addWidget(saveBtn, 0, Qt::AlignLeft);

	_driveMountStatus = new QLabel(
		u"Ready for WinFsp + rclone + Local WebDAV mount."_q,
		card);
	_driveMountStatus->setWordWrap(true);
	_driveMountStatus->setStyleSheet("color: #8A9BB2; font-size: 12px; border: none;");
	form->addWidget(_driveMountStatus);

	connect(saveBtn, &QPushButton::clicked, this, [=] { saveVirtualDriveSettings(); });
	layout->addWidget(card);
	layout->addStretch(1);
	return page;
}

QWidget *MainWidget::buildRecycleBinPage() {
	auto *page = new QWidget(_stack);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(0, 0, 0, 0);
	layout->setSpacing(10);

	auto *header = new QLabel(u"Recycle Bin & Restore (#deleted — Zero-Delete Storage)"_q, page);
	header->setStyleSheet("color: #FFFFFF; font-size: 17px; font-weight: 700;");
	layout->addWidget(header);

	auto *bar = new QHBoxLayout();
	auto *keepBothBtn = MakeButton(u"Restore (Keep Both / (1))"_q, page, true);
	auto *overwriteBtn = MakeButton(u"Restore (Overwrite)"_q, page, false);
	auto *refreshBtn = MakeButton(u"Refresh"_q, page, false);
	bar->addWidget(keepBothBtn);
	bar->addWidget(overwriteBtn);
	bar->addWidget(refreshBtn);
	bar->addStretch(1);
	layout->addLayout(bar);

	_recycleList = new QListWidget(page);
	_recycleList->setStyleSheet(kListStyle);
	layout->addWidget(_recycleList, 1);

	connect(keepBothBtn, &QPushButton::clicked, this, [=] { restoreSelectedRecycleItem(false); });
	connect(overwriteBtn, &QPushButton::clicked, this, [=] { restoreSelectedRecycleItem(true); });
	connect(refreshBtn, &QPushButton::clicked, this, [=] { refreshRecycleBin(); });
	return page;
}

QWidget *MainWidget::buildSettingsPage() {
	auto *page = new QWidget(_stack);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(0, 0, 0, 0);
	layout->setSpacing(12);

	auto *header = new QLabel(u"NanoCloud Settings & Windows Integration"_q, page);
	header->setStyleSheet("color: #FFFFFF; font-size: 17px; font-weight: 700;");
	layout->addWidget(header);

	_statsLabel = new QLabel(page);
	_statsLabel->setWordWrap(true);
	_statsLabel->setStyleSheet(
		"color: #DCE6F5; background: #141A24; border: 1px solid #242E40; "
		"border-radius: 10px; padding: 16px; font-size: 13px;");
	layout->addWidget(_statsLabel);

	auto *bar = new QHBoxLayout();
	auto *syncAllBtn = MakeButton(u"Sync All 3 Cloud Maps Now"_q, page, true);
	auto *pullMapsBtn = MakeButton(u"Fetch Latest from Cloud"_q, page, false);
	_shellMenuBtn = MakeButton(
		IsExplorerContextMenuInstalled()
			? u"Remove Explorer Right-Click Menu"_q
			: u"Install Explorer Right-Click Menu"_q,
		page,
		false);
	auto *logoutBtn = MakeButton(u"Log Out"_q, page, false, true);
	bar->addWidget(syncAllBtn);
	bar->addWidget(pullMapsBtn);
	bar->addWidget(_shellMenuBtn);
	bar->addWidget(logoutBtn);
	bar->addStretch(1);
	layout->addLayout(bar);
	layout->addStretch(1);

	connect(syncAllBtn, &QPushButton::clicked, this, [=] { syncAllMapsToCloud(); });
	connect(pullMapsBtn, &QPushButton::clicked, this, [=] {
		_statusBanner->setText(u"Pulling latest 3 Cloud Maps from Saved Messages..."_q);
		pullRemoteMaps();
	});
	connect(_shellMenuBtn, &QPushButton::clicked, this, [=] { toggleExplorerContextMenu(); });
	connect(logoutBtn, &QPushButton::clicked, this, [=] {
		const auto reply = QMessageBox::question(
			this,
			u"Log Out of NanoCloud"_q,
			u"Sign out of your NanoCloud session on this PC? Cloud files stay safe."_q,
			QMessageBox::Yes | QMessageBox::No,
			QMessageBox::No);
		if (reply == QMessageBox::Yes) {
			_bridge.logoutAccount();
		}
	});
	return page;
}

void MainWidget::toggleExplorerContextMenu() {
	if (IsExplorerContextMenuInstalled()) {
		UnregisterExplorerContextMenu();
		_statusBanner->setText(u"Removed 'Upload to NanoCloud' from Windows Explorer context menu."_q);
	} else {
		const bool ok = RegisterExplorerContextMenu(QCoreApplication::applicationFilePath());
		_statusBanner->setText(ok
			? u"Installed 'Upload to NanoCloud' right-click menu in Windows Explorer (HKCU)."_q
			: u"Windows Explorer context menu registration is only supported on Windows."_q);
	}
	if (_shellMenuBtn) {
		_shellMenuBtn->setText(IsExplorerContextMenuInstalled()
			? u"Remove Explorer Right-Click Menu"_q
			: u"Install Explorer Right-Click Menu"_q);
	}
}

void MainWidget::selectTab(int index) {
	if (_stack) {
		_stack->setCurrentIndex(index);
	}
	for (int i = 0; i < static_cast<int>(_navButtons.size()); ++i) {
		const bool active = (i == index);
		_navButtons[i]->setStyleSheet(active
			? "QPushButton { text-align: left; background: #2AABEE; color: #FFFFFF; "
			  "border: none; border-radius: 8px; padding: 10px 12px; font-weight: 700; }"
			: "QPushButton { text-align: left; background: transparent; color: #B4C2D6; "
			  "border: none; border-radius: 8px; padding: 10px 12px; font-weight: 500; }"
			  "QPushButton:hover { background: #1D2534; color: #FFFFFF; }");
	}
}

void MainWidget::refreshAllViews() {
	_pcFolderList->clear();
	for (const auto &folder : _backupFolders) {
		_pcFolderList->addItem(folder);
	}

	rebuildPcDirectoryTree();
	refreshPcFilesTable();
	refreshDriveList();
	refreshPhotosList();
	refreshRecycleBin();

	const auto totalRecycle =
		_photosStore->listRecycleBin().size()
		+ _driveStore->listRecycleBin().size()
		+ _fullPcStore->listRecycleBin().size();
	_statsLabel->setText(
		u"Account: %1 (%2)\n"
		"Cloud Peer ID: %3\n"
		"Local Cache Folder: %4\n\n"
		"3-Map Index Revisions:\n"
		"• Photos Map (%5): rev %6\n"
		"• Drive Map (%7): rev %8\n"
		"• Full PC Map (%9): rev %10\n"
		"• Recycle Bin Items (#deleted): %11\n"
		"• Auto-Sync Watched Folders: %12"_q
			.arg(_bridge.accountDisplayName())
			.arg(_bridge.accountHandle())
			.arg(_bridge.savedMessagesPeerId().value)
			.arg(_bridge.nanoCloudDataDir())
			.arg(MapFileNameFor(StoragePillar::Photos)).arg(_photosStore->revision())
			.arg(MapFileNameFor(StoragePillar::Drive)).arg(_driveStore->revision())
			.arg(MapFileNameFor(StoragePillar::FullPcBackup)).arg(_fullPcStore->revision())
			.arg(totalRecycle)
			.arg(_backupFolders.size()));
}

void MainWidget::rebuildPcDirectoryTree() {
	if (!_pcDirTree) return;
	_pcDirTree->clear();
	auto *rootItem = new QTreeWidgetItem(_pcDirTree, { u"This PC (/)"_q });
	rootItem->setData(0, Qt::UserRole, u"/"_q);

	std::function<void(const QString &, QTreeWidgetItem *)> populate =
		[&](const QString &dir, QTreeWidgetItem *parent) {
			for (const auto &node : _fullPcStore->listActive(dir)) {
				if (node.isDir()) {
					auto *child = new QTreeWidgetItem(parent, { IndexStore::BaseOf(node.path) });
					child->setData(0, Qt::UserRole, node.path);
					populate(node.path, child);
				}
			}
		};
	populate(u"/"_q, rootItem);
	_pcDirTree->expandToDepth(1);
}

void MainWidget::refreshPcFilesTable() {
	if (!_pcFilesTable) return;
	const auto filter = _pcSearchEdit ? _pcSearchEdit->text().trimmed() : QString();
	_pcFilesTable->setRowCount(0);

	std::vector<IndexNode> rows;
	if (!filter.isEmpty()) {
		std::function<void(const QString &)> collectSearch = [&](const QString &dir) {
			for (const auto &node : _fullPcStore->listActive(dir)) {
				if (node.path.contains(filter, Qt::CaseInsensitive)
					|| node.origPath.contains(filter, Qt::CaseInsensitive)) {
					rows.push_back(node);
				}
				if (node.isDir()) {
					collectSearch(node.path);
				}
			}
		};
		collectSearch(u"/"_q);
	} else {
		rows = _fullPcStore->listActive(_currentPcTreeDir);
	}

	for (const auto &node : rows) {
		const int row = _pcFilesTable->rowCount();
		_pcFilesTable->insertRow(row);

		const auto nameLabel = node.isDir()
			? u"[Folder] %1"_q.arg(IndexStore::BaseOf(node.path))
			: IndexStore::BaseOf(node.path);
		auto *nameItem = new QTableWidgetItem(nameLabel);
		nameItem->setData(Qt::UserRole, node.path);
		nameItem->setData(Qt::UserRole + 1, node.isDir());

		const auto origText = node.origPath.isEmpty() ? node.path : node.origPath;
		const auto sizeText = node.isDir() ? u"--"_q : FormatBytes(node.size);
		const auto dateText = QDateTime::fromMSecsSinceEpoch(node.mtime)
			.toString(u"yyyy-MM-dd hh:mm"_q);
		const auto statusText = node.isDir()
			? u"Folder"_q
			: (node.parts.empty()
				? u"Pending"_q
				: (node.parts.size() > 1
					? u"Synced (%1 chunks)"_q.arg(node.parts.size())
					: u"Synced (#%1)"_q.arg(node.parts.front().msgId)));

		_pcFilesTable->setItem(row, 0, nameItem);
		_pcFilesTable->setItem(row, 1, new QTableWidgetItem(origText));
		_pcFilesTable->setItem(row, 2, new QTableWidgetItem(sizeText));
		_pcFilesTable->setItem(row, 3, new QTableWidgetItem(dateText));
		_pcFilesTable->setItem(row, 4, new QTableWidgetItem(statusText));
	}
}

QString MainWidget::selectedPcFilePath() const {
	if (!_pcFilesTable) return QString();
	const int row = _pcFilesTable->currentRow();
	if (row < 0) return QString();
	const auto *item = _pcFilesTable->item(row, 0);
	return item ? item->data(Qt::UserRole).toString() : QString();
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
		_statusBanner->setText(u"No synced Full PC files with original paths available to restore."_q);
		return;
	}
	const auto answer = QMessageBox::question(
		this,
		u"1-Click Full PC Restore"_q,
		u"Restore %1 backed-up files to their original PC paths?\n\n"
		"Choose Yes to Keep Both as 'name (1).ext' if a file already exists, "
		"or No to Overwrite existing files."_q.arg(allFiles.size()),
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
	_statusBanner->setText(
		u"1-Click Restore started for %1 PC files (original paths preserved)."_q.arg(allFiles.size()));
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
	const auto dir = QFileDialog::getExistingDirectory(
		this,
		u"Select PC Folder for Full Backup"_q);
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
			? IndexStore::NormalizePath(u"/"_q + fi.fileName())
			: IndexStore::NormalizePath(filePath);
	const auto mtime = fi.lastModified().toMSecsSinceEpoch();
	const auto serial = nextSerial();
	const auto cat = (pillar == StoragePillar::Photos) ? u"g"_q : CategoryForPath(filePath);
	const auto drivePath = (pillar == StoragePillar::Drive) ? virtualPath : QString();
	QString cid;

	const int partTotal = _bridge.uploadFileOrChunks(
		filePath,
		_bridge.deviceId(),
		serial,
		cat,
		mtime,
		drivePath,
		pillar,
		isAutoSync,
		(pillar == StoragePillar::Photos) || (pillar == StoragePillar::Drive && cat == u"g"_q),
		&cid);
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
		QDirIterator it(
			rootFolder,
			QDir::Files | QDir::NoDotAndDotDot,
			QDirIterator::Subdirectories);
		while (it.hasNext()) {
			const auto filePath = it.next();
			const QFileInfo fi(filePath);
			if (!fi.exists() || fi.size() <= 0) {
				continue;
			}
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
				filePath,
				_bridge.deviceId(),
				serial,
				cat,
				mtime,
				QString(),
				StoragePillar::FullPcBackup,
				true,
				false,
				&cid);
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
	_statusBanner->setText(
		u"Full PC Backup queued %1 files (%2 skipped as unchanged)."_q
			.arg(queued)
			.arg(skipped));
}

void MainWidget::refreshDriveBreadcrumbs() {
	if (!_driveBreadcrumbLayout) return;
	while (auto *item = _driveBreadcrumbLayout->takeAt(0)) {
		if (auto *w = item->widget()) w->deleteLater();
		delete item;
	}
	const auto addCrumb = [&](const QString &label, const QString &targetPath) {
		auto *btn = new QPushButton(label, _driveBreadcrumbBar);
		btn->setCursor(Qt::PointingHandCursor);
		btn->setFlat(true);
		btn->setStyleSheet(
			"QPushButton { color: #8AC8FF; font-weight: 600; font-size: 13px; border: none; padding: 2px 6px; }"
			"QPushButton:hover { color: #FFFFFF; text-decoration: underline; }");
		connect(btn, &QPushButton::clicked, this, [=] {
			_currentDriveDir = targetPath;
			refreshDriveList();
		});
		_driveBreadcrumbLayout->addWidget(btn);
	};

	addCrumb(u"My Drive"_q, u"/"_q);
	const auto segments = _currentDriveDir.split('/', Qt::SkipEmptyParts);
	QString accum;
	for (const auto &seg : segments) {
		auto *sep = new QLabel(u"›"_q, _driveBreadcrumbBar);
		sep->setStyleSheet("color: #6B7E96; font-size: 14px;");
		_driveBreadcrumbLayout->addWidget(sep);
		accum += '/' + seg;
		addCrumb(seg, accum);
	}
	_driveBreadcrumbLayout->addStretch(1);
}

void MainWidget::refreshDriveList() {
	refreshDriveBreadcrumbs();
	if (!_driveTable) return;
	const auto filter = _driveSearchEdit ? _driveSearchEdit->text().trimmed() : QString();
	_driveTable->setRowCount(0);

	std::vector<IndexNode> rows;
	if (!filter.isEmpty()) {
		std::function<void(const QString &)> collectSearch = [&](const QString &dir) {
			for (const auto &node : _driveStore->listActive(dir)) {
				if (node.path.contains(filter, Qt::CaseInsensitive)) {
					rows.push_back(node);
				}
				if (node.isDir()) collectSearch(node.path);
			}
		};
		collectSearch(u"/"_q);
	} else {
		rows = _driveStore->listActive(_currentDriveDir);
	}

	for (const auto &node : rows) {
		const int row = _driveTable->rowCount();
		_driveTable->insertRow(row);

		const auto label = node.isDir()
			? u"[Folder]  %1"_q.arg(IndexStore::BaseOf(node.path))
			: IndexStore::BaseOf(node.path);
		auto *nameItem = new QTableWidgetItem(label);
		nameItem->setData(Qt::UserRole, node.path);
		nameItem->setData(Qt::UserRole + 1, node.isDir());

		const auto typeText = node.isDir() ? u"Folder"_q : QFileInfo(node.path).suffix().toUpper();
		const auto modeText = node.isDir() ? u"--"_q : (node.isAutoSync ? u"Auto-Sync"_q : u"Manual"_q);
		const auto sizeText = node.isDir() ? u"--"_q : FormatBytes(node.size);
		const auto dateText = QDateTime::fromMSecsSinceEpoch(node.mtime)
			.toString(u"yyyy-MM-dd hh:mm"_q);

		_driveTable->setItem(row, 0, nameItem);
		_driveTable->setItem(row, 1, new QTableWidgetItem(typeText.isEmpty() ? u"File"_q : typeText));
		_driveTable->setItem(row, 2, new QTableWidgetItem(modeText));
		_driveTable->setItem(row, 3, new QTableWidgetItem(sizeText));
		_driveTable->setItem(row, 4, new QTableWidgetItem(dateText));
	}
}

QString MainWidget::selectedDrivePath() const {
	if (!_driveTable) return QString();
	const int row = _driveTable->currentRow();
	if (row < 0) return QString();
	const auto *item = _driveTable->item(row, 0);
	return item ? item->data(Qt::UserRole).toString() : QString();
}

void MainWidget::createDriveFolder() {
	bool ok = false;
	const auto name = QInputDialog::getText(
		this,
		u"New NanoDrive Folder"_q,
		u"Folder name:"_q,
		QLineEdit::Normal,
		QString(),
		&ok);
	if (!ok || name.trimmed().isEmpty()) return;
	const auto fullPath = IndexStore::NormalizePath(
		_currentDriveDir + '/' + name.trimmed());
	_driveStore->mkdirp(fullPath, false);
	_driveStore->saveToDiskAtomic();
	scheduleMapSync(StoragePillar::Drive);
	refreshAllViews();
}

void MainWidget::uploadToDrive(bool isAutoSync) {
	const auto files = QFileDialog::getOpenFileNames(
		this,
		isAutoSync ? u"Upload to NanoDrive (Auto-Sync)"_q : u"Upload to NanoDrive (Manual)"_q);
	if (files.isEmpty()) return;

	int uploaded = 0;
	for (const auto &localPath : files) {
		const QFileInfo fi(localPath);
		if (!fi.exists() || fi.size() <= 0) continue;
		const auto drivePath = IndexStore::NormalizePath(
			_currentDriveDir + '/' + fi.fileName());
		const auto serial = nextSerial();
		const auto cat = CategoryForPath(localPath);
		const auto mtime = fi.lastModified().toMSecsSinceEpoch();
		QString cid;
		const int parts = _bridge.uploadFileOrChunks(
			localPath,
			_bridge.deviceId(),
			serial,
			cat,
			mtime,
			drivePath,
			StoragePillar::Drive,
			isAutoSync,
			cat == u"g"_q,
			&cid);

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
	_statusBanner->setText(
		u"Uploaded %1 file(s) to NanoDrive (%2)."_q
			.arg(uploaded)
			.arg(isAutoSync ? u"#autosync"_q : u"#manual"_q));
}

void MainWidget::renameSelectedDriveItem() {
	const auto oldPath = selectedDrivePath();
	if (oldPath.isEmpty()) return;
	bool ok = false;
	const auto newName = QInputDialog::getText(
		this,
		u"Rename Item"_q,
		u"New name:"_q,
		QLineEdit::Normal,
		IndexStore::BaseOf(oldPath),
		&ok);
	if (!ok || newName.trimmed().isEmpty()) return;
	const auto newPath = IndexStore::NormalizePath(
		IndexStore::ParentOf(oldPath) + '/' + newName.trimmed());
	if (_driveStore->move(oldPath, newPath, false)) {
		_driveStore->saveToDiskAtomic();
		scheduleMapSync(StoragePillar::Drive);
		refreshAllViews();
		_statusBanner->setText(u"Renamed without re-uploading -> %1"_q.arg(newPath));
	}
}

void MainWidget::deleteSelectedDriveItem() {
	const auto path = selectedDrivePath();
	if (path.isEmpty()) return;
	const auto existing = _driveStore->get(path);
	if (_driveStore->softDelete(path)) {
		if (existing) {
			syncDeletedStateCaption(StoragePillar::Drive, *existing, true);
		}
		_driveStore->saveToDiskAtomic();
		scheduleMapSync(StoragePillar::Drive);
		refreshWatchedPaths();
		refreshAllViews();
		_statusBanner->setText(u"Moved to Recycle Bin (#deleted): %1"_q.arg(path));
	}
}

void MainWidget::refreshPhotosList() {
	if (!_photosGrid) return;
	_photosGrid->clear();
	const auto query = _photosSearchEdit ? _photosSearchEdit->text().trimmed() : QString();

	std::vector<IndexNode> mediaNodes;
	std::function<void(const QString &)> walkPhotos = [&](const QString &dir) {
		for (const auto &node : _photosStore->listActive(dir)) {
			if (node.isDir()) {
				walkPhotos(node.path);
			} else {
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

	for (const auto &node : mediaNodes) {
		const auto dateStr = QDateTime::fromMSecsSinceEpoch(node.mtime)
			.toString(u"yyyy-MM-dd"_q);
		const auto title = u"%1\n%2 • %3"_q
			.arg(IndexStore::BaseOf(node.path))
			.arg(FormatBytes(node.size))
			.arg(dateStr);
		auto *item = new QListWidgetItem(BuildPhotoThumbnailIcon(node), title);
		item->setData(Qt::UserRole, node.path);
		_photosGrid->addItem(item);
	}
}

QString MainWidget::selectedPhotoPath() const {
	if (!_photosGrid) return QString();
	const auto *item = _photosGrid->currentItem();
	return item ? item->data(Qt::UserRole).toString() : QString();
}

void MainWidget::uploadPhotos() {
	const auto files = QFileDialog::getOpenFileNames(
		this,
		u"Upload Photos & Videos (Lossless Document)"_q,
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
			localPath,
			_bridge.deviceId(),
			serial,
			u"g"_q,
			mtime,
			QString(),
			StoragePillar::Photos,
			false,
			true,
			&cid);
		if (parts > 0) {
			IndexNode node;
			node.path = IndexStore::NormalizePath(u"/"_q + fi.fileName());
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
	_statusBanner->setText(u"Uploaded %1 lossless media item(s) to NanoPhotos."_q.arg(count));
}

void MainWidget::deleteSelectedPhoto() {
	const auto path = selectedPhotoPath();
	if (path.isEmpty()) return;
	const auto existing = _photosStore->get(path);
	if (_photosStore->softDelete(path)) {
		if (existing) {
			syncDeletedStateCaption(StoragePillar::Photos, *existing, true);
		}
		_photosStore->saveToDiskAtomic();
		scheduleMapSync(StoragePillar::Photos);
		refreshAllViews();
		_statusBanner->setText(u"Photo moved to Recycle Bin (#deleted): %1"_q.arg(path));
	}
}

void MainWidget::downloadNodeInteractive(const IndexNode &node) {
	if (node.parts.empty() || node.parts.front().msgId <= 0) {
		_statusBanner->setText(u"File is still uploading or awaiting Cloud message ID."_q);
		return;
	}
	const auto defaultDir = QStandardPaths::writableLocation(
		QStandardPaths::DownloadLocation);
	const auto suggested = defaultDir + '/' + IndexStore::BaseOf(node.path);
	const auto destPath = QFileDialog::getSaveFileName(
		this,
		u"Download Lossless File"_q,
		suggested);
	if (destPath.isEmpty()) return;

	_statusBanner->setText(u"Downloading %1..."_q.arg(IndexStore::BaseOf(node.path)));
	_bridge.downloadNodeParts(
		node,
		destPath,
		[=](bool ok, const QString &localPath) {
			_statusBanner->setText(ok
				? u"Downloaded lossless file -> %1"_q.arg(localPath)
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
	dlg.setStyleSheet(
		"QDialog { background: #141A24; color: #E6EEF8; }"
		"QLabel { color: #DCE6F5; }"
		"QLineEdit { background: #0E131B; color: #FFFFFF; border: 1px solid #2C384E; "
		"border-radius: 6px; padding: 6px 10px; }");

	auto *layout = new QVBoxLayout(&dlg);
	layout->setSpacing(10);

	auto *normalTitle = new QLabel(
		u"1. Normal Share (Download locally & open in Explorer / Clipboard)"_q,
		&dlg);
	normalTitle->setStyleSheet("font-weight: 700; color: #FFFFFF;");
	layout->addWidget(normalTitle);

	auto *normalBtn = MakeButton(u"Download & Share via PC Explorer"_q, &dlg, false);
	layout->addWidget(normalBtn);

	auto *sep = new QFrame(&dlg);
	sep->setFrameShape(QFrame::HLine);
	sep->setStyleSheet("background: #242E40;");
	layout->addWidget(sep);

	auto *tgTitle = new QLabel(
		u"2. Built-in Direct Share (Instant Forward via Phone or @username)"_q,
		&dlg);
	tgTitle->setStyleSheet("font-weight: 700; color: #FFFFFF;");
	layout->addWidget(tgTitle);

	auto *recipientEdit = new QLineEdit(&dlg);
	recipientEdit->setPlaceholderText(u"@username or +8801..."_q);
	layout->addWidget(recipientEdit);

	auto *stripCheck = new QCheckBox(
		u"Recipient uses regular Telegram (strip NanoCloud protocol tags)"_q,
		&dlg);
	stripCheck->setChecked(false); // Default: NanoCloud User mode keeps tags.
	layout->addWidget(stripCheck);

	auto *forwardBtn = MakeButton(u"Send Instant Forward Share"_q, &dlg, true);
	auto *closeBtn = MakeButton(u"Cancel"_q, &dlg, false);
	auto *btnRow = new QHBoxLayout();
	btnRow->addStretch(1);
	btnRow->addWidget(closeBtn);
	btnRow->addWidget(forwardBtn);
	layout->addLayout(btnRow);

	const auto msgId = node.parts.front().msgId;
	const auto baseName = IndexStore::BaseOf(node.path);

	connect(normalBtn, &QPushButton::clicked, &dlg, [=, &dlg] {
		dlg.accept();
		const auto shareCache = u"%1/shared/%2"_q
			.arg(_bridge.nanoCloudDataDir(), baseName);
		_statusBanner->setText(u"Preparing %1 for Normal OS Share..."_q.arg(baseName));
		_bridge.downloadNodeParts(
			node,
			shareCache,
			[=](bool ok, const QString &localPath) {
				if (!ok) {
					_statusBanner->setText(u"Failed to prepare file for Normal Share."_q);
					return;
				}
				if (auto *cb = QApplication::clipboard()) {
					cb->setText(QDir::toNativeSeparators(localPath));
				}
				QProcess::startDetached(
					u"explorer.exe"_q,
					QStringList{ u"/select,"_q + QDir::toNativeSeparators(localPath) });
				_statusBanner->setText(
					u"Ready to share in Explorer (path copied): %1"_q.arg(localPath));
			});
	});

	connect(forwardBtn, &QPushButton::clicked, &dlg, [=, &dlg] {
		if (node.parts.size() > 1) {
			QMessageBox::information(
				this,
				u"Large Multi-Part File"_q,
				u"Files > 1.9 GB are stored as split chunks; use Normal Share to export the reassembled file."_q);
			return;
		}
		const auto recipient = recipientEdit->text().trimmed();
		if (recipient.isEmpty()) {
			return;
		}
		const bool stripTags = stripCheck->isChecked();
		dlg.accept();
		_statusBanner->setText(u"Forwarding %1 to %2..."_q.arg(baseName, recipient));
		_bridge.forwardSavedMessageToRecipient(
			msgId,
			recipient,
			stripTags,
			[=](bool ok, const QString &info) {
				_statusBanner->setText(ok
					? u"Shared %1 -> %2 (%3)"_q.arg(baseName, recipient, info)
					: u"Share failed: %1"_q.arg(info));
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
	const auto drivePath = (pillar == StoragePillar::Drive) ? node.path : QString();
	const auto includePhotos = (pillar == StoragePillar::Photos)
		|| (pillar == StoragePillar::Drive && node.category == u"g"_q);
	for (int i = 0; i < static_cast<int>(node.parts.size()); ++i) {
		const auto &part = node.parts[i];
		if (part.msgId <= 0) continue;
		const auto updatedCaption = BuildFileCaption(
			node.deviceId.isEmpty() ? _bridge.deviceId() : node.deviceId,
			node.serial,
			node.category,
			node.mtime,
			node.origPath.isEmpty() ? node.path : node.origPath,
			drivePath,
			node.parts.size() > 1 ? (i + 1) : 0,
			node.parts.size() > 1 ? static_cast<int>(node.parts.size()) : 0,
			node.chunkGroupId,
			pillar,
			node.isAutoSync,
			includePhotos,
			deleted);
		_bridge.editSavedMessageCaption(part.msgId, updatedCaption);
	}
}

void MainWidget::refreshRecycleBin() {
	_recycleList->clear();
	const auto addFromStore = [&](IndexStore *store, const QString &tag) {
		for (const auto &node : store->listRecycleBin()) {
			auto *item = new QListWidgetItem(
				u"[%1]  %2  (%3)"_q
					.arg(tag)
					.arg(node.origPath.isEmpty() ? node.path : node.origPath)
					.arg(FormatBytes(node.size)));
			item->setData(Qt::UserRole, IndexStore::RecycleKeyFor(node));
			item->setData(Qt::UserRole + 1, tag);
			_recycleList->addItem(item);
		}
	};
	addFromStore(_photosStore.get(), u"Photos"_q);
	addFromStore(_driveStore.get(), u"Drive"_q);
	addFromStore(_fullPcStore.get(), u"FullPC"_q);
}

void MainWidget::restoreSelectedRecycleItem(bool overwrite) {
	const auto *item = _recycleList->currentItem();
	if (!item) return;
	const auto recycleKey = item->data(Qt::UserRole).toString();
	const auto tag = item->data(Qt::UserRole + 1).toString();
	StoragePillar pillar = StoragePillar::Drive;
	IndexStore *store = _driveStore.get();
	if (tag == u"Photos"_q) {
		pillar = StoragePillar::Photos;
		store = _photosStore.get();
	} else if (tag == u"FullPC"_q) {
		pillar = StoragePillar::FullPcBackup;
		store = _fullPcStore.get();
	}

	const auto restored = store->restore(recycleKey, overwrite);
	if (!restored.isEmpty()) {
		if (const auto node = store->get(restored)) {
			syncDeletedStateCaption(pillar, *node, false);
		}
		store->saveToDiskAtomic();
		scheduleMapSync(pillar);
		refreshAllViews();
		_statusBanner->setText(u"Restored from Recycle Bin -> %1"_q.arg(restored));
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
	_driveMountStatus->setText(
		u"Saved: %1 (%2) — ready for WinFsp + rclone mount."_q
			.arg(_driveLetterCombo->currentText())
			.arg(_driveLabelEdit->text().trimmed()));
}

void MainWidget::syncAllMapsToCloud() {
	_photosStore->saveToDiskAtomic();
	_driveStore->saveToDiskAtomic();
	_fullPcStore->saveToDiskAtomic();
	_bridge.uploadMapSnapshot(StoragePillar::Photos, _photosStore->localFilePath());
	_bridge.uploadMapSnapshot(StoragePillar::Drive, _driveStore->localFilePath());
	_bridge.uploadMapSnapshot(StoragePillar::FullPcBackup, _fullPcStore->localFilePath());
	_statusBanner->setText(u"All 3 Map Files (#map_photos, #map_drive, #map_fullpc) synced!"_q);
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
	p.fillRect(e->rect(), QColor(0x0D, 0x11, 0x19));
}

} // namespace NanoCloud
