/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include "nanocloud/nanocloud_bridge.h"
#include "nanocloud/nanocloud_index_store.h"
#include "ui/rp_widget.h"

#include <QtCore/QTimer>
#include <array>
#include <memory>
#include <vector>

class QCheckBox;
class QComboBox;
class QFileSystemWatcher;
class QHBoxLayout;
class QLabel;
class QLineEdit;
class QListWidget;
class QPushButton;
class QStackedWidget;
class QTableWidget;
class QTreeWidget;
class QTreeWidgetItem;
class QWidget;

namespace Window {
class SessionController;
} // namespace Window

namespace NanoCloud {

// 100% pure post-login desktop application UI for NanoCloud on Windows:
//   - Full PC Backup: Windows File Explorer-style tree + details table + 1-click Restore
//   - NanoDrive: Google Drive-style breadcrumbs, search, Manual & Auto-Sync table
//   - NanoPhotos: Google Photos-style lossless visual thumbnail grid
//   - Windows Power Suite: Auto-Sync QFileSystemWatcher & Explorer Context Menu
class MainWidget final : public Ui::RpWidget {
public:
	MainWidget(
		QWidget *parent,
		Window::SessionController *controller);

	void setInnerFocus();
	void openSettingsTab();

protected:
	void paintEvent(QPaintEvent *e) override;

private:
	void setupStores();
	void setupSyncEngine();
	void pullRemoteMaps();
	void setupAutoSyncWatcher();
	void refreshWatchedPaths();
	void handleShellLaunchArguments();
	void setupUi();
	void selectTab(int index);
	void refreshAllViews();

	[[nodiscard]] IndexStore *storeFor(StoragePillar pillar) const;
	void scheduleMapSync(StoragePillar pillar);

	QWidget *buildFullPcPage();
	QWidget *buildDrivePage();
	QWidget *buildPhotosPage();
	QWidget *buildVirtualDrivePage();
	QWidget *buildRecycleBinPage();
	QWidget *buildSettingsPage();

	void loadBackupFolders();
	void saveBackupFolders() const;
	void addBackupFolder();
	void runFullPcBackupNow();
	void syncSingleLocalFileToPillar(
		const QString &filePath,
		StoragePillar pillar,
		bool isAutoSync);
	void rebuildPcDirectoryTree();
	void refreshPcFilesTable();
	void restoreAllPcFilesToOriginalPaths();

	void refreshDriveBreadcrumbs();
	void refreshDriveList();
	void createDriveFolder();
	void uploadToDrive(bool isAutoSync);
	void renameSelectedDriveItem();
	void deleteSelectedDriveItem();
	[[nodiscard]] QString selectedDrivePath() const;

	void refreshPhotosList();
	void uploadPhotos();
	void deleteSelectedPhoto();
	[[nodiscard]] QString selectedPhotoPath() const;

	[[nodiscard]] QString selectedPcFilePath() const;
	void downloadNodeInteractive(const IndexNode &node);
	void openDualShareDialog(const IndexNode &node);
	void syncDeletedStateCaption(
		StoragePillar pillar,
		const IndexNode &node,
		bool deleted);

	void refreshRecycleBin();
	void restoreSelectedRecycleItem(bool overwrite);

	void saveVirtualDriveSettings();
	void syncAllMapsToCloud();
	void toggleExplorerContextMenu();

	[[nodiscard]] qint64 nextSerial();
	[[nodiscard]] QString computePartialHash(const QString &filePath) const;

	Bridge _bridge;

	std::unique_ptr<IndexStore> _photosStore;
	std::unique_ptr<IndexStore> _driveStore;
	std::unique_ptr<IndexStore> _fullPcStore;
	std::array<QTimer*, 3> _mapSyncTimers = { nullptr, nullptr, nullptr };

	QFileSystemWatcher *_fsWatcher = nullptr;
	QTimer *_watcherDebounce = nullptr;
	QString _currentDriveDir = u"/"_q;
	QString _currentPcTreeDir = u"/"_q;
	QString _photoMediaFilter = u"all"_q;
	QStringList _backupFolders;
	qint64 _serialCounter = 1;

	QStackedWidget *_stack = nullptr;
	std::vector<QPushButton*> _navButtons;
	QLabel *_accountLabel = nullptr;
	QLabel *_statusBanner = nullptr;

	// Full PC Backup (File Explorer-style).
	QListWidget *_pcFolderList = nullptr;
	QTreeWidget *_pcDirTree = nullptr;
	QTableWidget *_pcFilesTable = nullptr;
	QLineEdit *_pcSearchEdit = nullptr;

	// NanoDrive (Google Drive-style).
	QWidget *_driveBreadcrumbBar = nullptr;
	QHBoxLayout *_driveBreadcrumbLayout = nullptr;
	QLineEdit *_driveSearchEdit = nullptr;
	QTableWidget *_driveTable = nullptr;

	// NanoPhotos (Google Photos-style).
	QLineEdit *_photosSearchEdit = nullptr;
	QComboBox *_photosFilterCombo = nullptr;
	QListWidget *_photosGrid = nullptr;

	// Virtual Drive widgets.
	QComboBox *_driveLetterCombo = nullptr;
	QLineEdit *_driveLabelEdit = nullptr;
	QCheckBox *_diskCacheCheck = nullptr;
	QLabel *_driveMountStatus = nullptr;

	// Recycle Bin widgets.
	QListWidget *_recycleList = nullptr;

	// Settings widgets.
	QLabel *_statsLabel = nullptr;
	QPushButton *_shellMenuBtn = nullptr;

};

} // namespace NanoCloud
