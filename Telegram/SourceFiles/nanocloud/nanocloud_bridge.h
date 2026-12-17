/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include "base/basic_types.h"
#include "data/data_peer_id.h"

#include <QtCore/QString>

namespace Window {
class SessionController;
} // namespace Window

namespace NanoCloud {

// Clean pointer adapter between the NanoCloud Desktop UI overlay and Telegram Desktop's core engine.
class Bridge final {
public:
	explicit Bridge(Window::SessionController *controller);

	[[nodiscard]] bool hasSession() const;
	[[nodiscard]] QString accountDisplayName() const;
	[[nodiscard]] QString accountHandle() const;
	[[nodiscard]] PeerId savedMessagesPeerId() const;

	// Engine pointers into Telegram Desktop's native UI/features.
	void openSavedMessages(Fn<void()> onHideOverlay = nullptr) const;
	void openTelegramSettings() const;

private:
	Window::SessionController *_controller = nullptr;

};

} // namespace NanoCloud
