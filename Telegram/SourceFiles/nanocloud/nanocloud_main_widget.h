/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include "nanocloud/nanocloud_bridge.h"
#include "nanocloud/nanocloud_index_store.h"
#include "nanocloud/nanocloud_webdav.h"
#include "ui/rp_widget.h"

#include <QtCore/QTimer>
#include <array>
#include <memory>
#include <vector>

class QCheckBox;
class QComboBox;
class QFileSystemWatcher;
class QFrame;
class QHBoxLayout;
class QLabel;
class QLineEdit;
class QListWidget;
class QPushButton;
class QStackedWidget;
class QTableWidget;
class QTreeWidget;
class QWidget;

namespace Window {
class SessionController;
} // namespace Window

namespace NanoCloud {

// 100% pure post-login desktop application UI for NanoCloud on Windows:
//   - Light Mode default + Dark Mode toggle persisted in ui_prefs.json
//   - Left Google Drive sidebar (+ New, Photos, Audio, My Drive, My PC, Virtual Drive, Trash, Settings)
//   - Global Search + Sync Status pill + Circular Avatar Account menu
//   - Photos (Photos/Folders toggle, single Filter menu) + Full-Screen Black Gallery Viewer
//   - Audio tracks + Docked Bottom Audio Player Bar
//   - My Drive (Grid/List toggle + Breadcrumbs) + Full-Pane Drive File Screen (Open with, Download, Share, Rename, Trash)
//   - Windows Power Suite: QFileSystemWatcher auto-sync, 1-click PC Restore, Explorer Context Menu
class MainWidget final : public Ui::RpWidget {
public:
	MainWidget(
		QWidget *parent,
		Window::SessionController *controller);
	~MainWidget() override;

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
	void loadUiPreferences();
	void saveUiPreferences() const;
	void applyTheme(bool dark);

	void setupUi();
	void selectTab(int index);
	void refreshAllViews();

	[[nodiscard]] IndexStore *storeFor(StoragePillar pillar) const;
	void scheduleMapSync(StoragePillar pillar);

	QWidget *buildPhotosPage();
	QWidget *buildAudioPage();
	QWidget *buildDrivePage();
	QWidget *buildFullPcPage();
	QWidget *buildVirtualDrivePage();
	QWidget *buildRecycleBinPage();
	QWidget *buildSettingsPage();
	QWidget *buildPhotoViewerPage();
	QWidget *buildDriveFileScreenPage();

	// Account & "+ New" menus
	void showNewActionMenu(QPushButton *anchor);
	void showAccountMenu(QPushButton *anchor);
	void showPhotoFilterMenu(QPushButton *anchor);

	// Photos + Full-Screen Black Gallery Viewer
	void refreshPhotosList();
	void uploadPhotos();
	void openPhotoViewerAt(int index);
	void refreshPhotoViewer();
	void stepPhotoViewer(int delta);
	void openGalleryNodeWithOs(const IndexNode &node);
	void saveGalleryNodeToPictures(const IndexNode &node);

	// Audio + Docked Bottom Audio Bar
	void refreshAudioList();
	void uploadAudio();
	void activateAudioTrack(const IndexNode &node);
	void refreshDockedAudioBar();

	// Drive + Full-Pane Drive File Screen
	void refreshDriveBreadcrumbs();
	void refreshDriveList();
	void createDriveFolder();
	void uploadToDrive(bool isAutoSync);
	void openDriveOrPcFileScreen(const IndexNode &node, StoragePillar pillar);
	void refreshDriveFileScreen();
	void openNodeWithDefaultOsApp(const IndexNode &node);
	void renameNodeInteractive(const IndexNode &node);
	void deleteNodeInteractive(StoragePillar pillar, const IndexNode &node);
	[[nodiscard]] QString selectedDrivePath() const;

	// Full PC Backup & Restore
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
	[[nodiscard]] QString selectedPcFilePath() const;

	// Shared cloud actions & Trash / Virtual Drive / Settings
	void downloadNodeInteractive(const IndexNode &node);
	void openDualShareDialog(const IndexNode &node);
	void syncDeletedStateCaption(
		StoragePillar pillar,
		const IndexNode &node,
		bool deleted);
	void refreshRecycleBin();
	void restoreSelectedRecycleItem(bool overwrite);
	void saveVirtualDriveSettings();
	void mountVirtualDriveNow();
	void unmountVirtualDriveNow();
	void syncAllMapsToCloud();
	void toggleExplorerContextMenu();

	[[nodiscard]] qint64 nextSerial();
	[[nodiscard]] QString computePartialHash(const QString &filePath) const;

	Bridge _bridge;

	std::unique_ptr<IndexStore> _photosStore;
	std::unique_ptr<IndexStore> _driveStore;
	std::unique_ptr<IndexStore> _fullPcStore;
	std::unique_ptr<WebDavServer> _webdav;
	std::unique_ptr<VirtualDriveMounter> _mounter;
	std::array<QTimer*, 3> _mapSyncTimers = { nullptr, nullptr, nullptr };

	QFileSystemWatcher *_fsWatcher = nullptr;
	QTimer *_watcherDebounce = nullptr;
	QString _currentDriveDir = u"/"_q;
	QString _currentPcTreeDir = u"/"_q;
	QString _photoMediaFilter = u"all"_q;
	bool _photosShowFolders = false;
	QString _selectedPhotoFolder;
	bool _darkTheme = false;
	bool _driveGridMode = true;
	bool _remoteSyncCompleted = false;
	QStringList _backupFolders;
	qint64 _serialCounter = 1;
	int _activeNavIndex = 0;
	int _returnPageIndex = 0;

	// Shell widgets
	QFrame *_sidebar = nullptr;
	QWidget *_rightPane = nullptr;
	QFrame *_topHeader = nullptr;
	QStackedWidget *_stack = nullptr;
	std::vector<QPushButton*> _navButtons;
	QPushButton *_newBtn = nullptr;
	QLineEdit *_globalSearchEdit = nullptr;
	QPushButton *_syncStatusBtn = nullptr;
	QPushButton *_avatarBtn = nullptr;
	QLabel *_storageMetaLabel = nullptr;
	QLabel *_statusBanner = nullptr;

	// Photos + Full-Screen Black Viewer widgets
	QPushButton *_photosSegBtn = nullptr;
	QPushButton *_foldersSegBtn = nullptr;
	QPushButton *_photosFilterBtn = nullptr;
	QPushButton *_photosFolderBackBtn = nullptr;
	QListWidget *_photosGrid = nullptr;
	std::vector<IndexNode> _viewerNodes;
	int _viewerIndex = 0;
	bool _viewerInfoOpen = false;
	QLabel *_viewerTitleLabel = nullptr;
	QLabel *_viewerMetaLabel = nullptr;
	QLabel *_viewerStageLabel = nullptr;
	QLabel *_viewerInfoPanel = nullptr;

	// Audio + Docked Bottom Audio Bar widgets
	QListWidget *_audioList = nullptr;
	std::vector<IndexNode> _audioNodes;
	IndexNode _activeAudioNode;
	bool _hasActiveAudio = false;
	QFrame *_dockedAudioBar = nullptr;
	QLabel *_dockedAudioTitle = nullptr;
	QLabel *_dockedAudioSub = nullptr;

	// Drive + Full-Pane File Screen widgets
	QWidget *_driveBreadcrumbBar = nullptr;
	QHBoxLayout *_driveBreadcrumbLayout = nullptr;
	QPushButton *_driveModeToggleBtn = nullptr;
	QListWidget *_driveGridWidget = nullptr;
	QTableWidget *_driveTable = nullptr;
	IndexNode _openedFileNode;
	StoragePillar _openedFilePillar = StoragePillar::Drive;
	bool _hasOpenedFile = false;
	QLabel *_fileScreenBadge = nullptr;
	QLabel *_fileScreenName = nullptr;
	QLabel *_fileScreenMeta = nullptr;
	QLabel *_fileScreenPath = nullptr;
	QPushButton *_fileScreenRenameBtn = nullptr;

	// Full PC Backup widgets
	QListWidget *_pcFolderList = nullptr;
	QTreeWidget *_pcDirTree = nullptr;
	QTableWidget *_pcFilesTable = nullptr;

	// Virtual Drive widgets
	QComboBox *_driveLetterCombo = nullptr;
	QLineEdit *_driveLabelEdit = nullptr;
	QCheckBox *_diskCacheCheck = nullptr;
	QLabel *_driveMountStatus = nullptr;
	QPushButton *_mountDriveBtn = nullptr;
	QPushButton *_unmountDriveBtn = nullptr;
	QPushButton *_openDriveBtn = nullptr;

	// Recycle Bin widgets
	QListWidget *_recycleList = nullptr;

	// Settings widgets
	QLabel *_statsLabel = nullptr;
	QPushButton *_themeToggleBtn = nullptr;
	QPushButton *_shellMenuBtn = nullptr;

};

} // namespace NanoCloud
