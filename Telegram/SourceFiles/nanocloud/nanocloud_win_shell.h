/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include <QtCore/QString>

namespace NanoCloud {

// Manages per-user (HKCU, zero UAC) Windows Explorer context menu entries:
//   Right-click any file or folder -> "Upload to NanoCloud" -> Full PC / NanoDrive / NanoPhotos.
[[nodiscard]] bool IsExplorerContextMenuInstalled();
bool RegisterExplorerContextMenu(const QString &exePath);
bool UnregisterExplorerContextMenu();

} // namespace NanoCloud
