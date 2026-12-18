/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#include "nanocloud/nanocloud_win_shell.h"

#include <QtCore/QDir>
#include <QtCore/QSettings>

namespace NanoCloud {

#ifdef Q_OS_WIN

namespace {

constexpr auto kRegClassesFiles = "HKEY_CURRENT_USER\\Software\\Classes\\*\\shell";
constexpr auto kRegClassesDirs = "HKEY_CURRENT_USER\\Software\\Classes\\Directory\\shell";

void WriteContextBranch(const QString &basePath, const QString &nativeExe) {
	QSettings reg(basePath, QSettings::NativeFormat);
	reg.setValue(u"NanoCloud/MUIVerb"_q, u"Upload to NanoCloud"_q);
	reg.setValue(u"NanoCloud/Icon"_q, nativeExe);
	reg.setValue(u"NanoCloud/SubCommands"_q, u""_q);

	reg.setValue(u"NanoCloud/shell/01_pc/MUIVerb"_q, u"Backup to Full PC (Original Path)"_q);
	reg.setValue(
		u"NanoCloud/shell/01_pc/command/."_q,
		u"\"%1\" --nc-upload-pc \"%2\""_q.arg(nativeExe, u"%1"_q));

	reg.setValue(u"NanoCloud/shell/02_drive/MUIVerb"_q, u"Upload to NanoDrive"_q);
	reg.setValue(
		u"NanoCloud/shell/02_drive/command/."_q,
		u"\"%1\" --nc-upload-drive \"%2\""_q.arg(nativeExe, u"%1"_q));

	reg.setValue(u"NanoCloud/shell/03_photos/MUIVerb"_q, u"Upload to NanoPhotos"_q);
	reg.setValue(
		u"NanoCloud/shell/03_photos/command/."_q,
		u"\"%1\" --nc-upload-photos \"%2\""_q.arg(nativeExe, u"%1"_q));
	reg.sync();
}

} // namespace

bool IsExplorerContextMenuInstalled() {
	QSettings reg(QString::fromLatin1(kRegClassesFiles), QSettings::NativeFormat);
	return !reg.value(u"NanoCloud/MUIVerb"_q).toString().isEmpty();
}

bool RegisterExplorerContextMenu(const QString &exePath) {
	if (exePath.isEmpty()) {
		return false;
	}
	const auto nativeExe = QDir::toNativeSeparators(exePath);
	WriteContextBranch(QString::fromLatin1(kRegClassesFiles), nativeExe);
	WriteContextBranch(QString::fromLatin1(kRegClassesDirs), nativeExe);
	return IsExplorerContextMenuInstalled();
}

bool UnregisterExplorerContextMenu() {
	{
		QSettings filesReg(QString::fromLatin1(kRegClassesFiles), QSettings::NativeFormat);
		filesReg.remove(u"NanoCloud"_q);
		filesReg.sync();
	}
	{
		QSettings dirsReg(QString::fromLatin1(kRegClassesDirs), QSettings::NativeFormat);
		dirsReg.remove(u"NanoCloud"_q);
		dirsReg.sync();
	}
	return !IsExplorerContextMenuInstalled();
}

#else

bool IsExplorerContextMenuInstalled() {
	return false;
}

bool RegisterExplorerContextMenu(const QString &) {
	return false;
}

bool UnregisterExplorerContextMenu() {
	return false;
}

#endif

} // namespace NanoCloud
