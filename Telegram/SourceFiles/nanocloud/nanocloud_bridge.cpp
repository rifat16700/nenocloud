/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#include "nanocloud/nanocloud_bridge.h"

#include "data/data_user.h"
#include "main/main_session.h"
#include "window/window_session_controller.h"

namespace NanoCloud {

Bridge::Bridge(Window::SessionController *controller)
: _controller(controller) {
}

bool Bridge::hasSession() const {
	return _controller != nullptr;
}

QString Bridge::accountDisplayName() const {
	if (!_controller) {
		return u"Telegram Account"_q;
	}
	const auto name = _controller->session().user()->name();
	return name.isEmpty() ? u"Telegram Account"_q : name;
}

QString Bridge::accountHandle() const {
	if (!_controller) {
		return QString();
	}
	const auto user = _controller->session().user();
	if (const auto uname = user->username(); !uname.isEmpty()) {
		return u"@"_q + uname;
	}
	if (const auto &phone = user->phone(); !phone.isEmpty()) {
		return u"+"_q + phone;
	}
	return u"ID: %1"_q.arg(user->id.value);
}

PeerId Bridge::savedMessagesPeerId() const {
	return _controller ? _controller->session().userPeerId() : PeerId(0);
}

void Bridge::openSavedMessages(Fn<void()> onHideOverlay) const {
	if (!_controller) {
		return;
	}
	_controller->showPeerHistory(_controller->session().user());
	if (onHideOverlay) {
		onHideOverlay();
	}
}

void Bridge::openTelegramSettings() const {
	if (!_controller) {
		return;
	}
	_controller->showSettings();
}

} // namespace NanoCloud
