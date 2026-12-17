/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#pragma once

#include "nanocloud/nanocloud_bridge.h"
#include "ui/rp_widget.h"

#include <vector>

class QLabel;
class QPushButton;
class QStackedWidget;

namespace Window {
class SessionController;
} // namespace Window

namespace NanoCloud {

// Custom post-login home screen for NanoCloud on Windows.
// Sits cleanly inside MainWindow above Telegram's MainWidget and delegates
// messaging/storage/settings calls through NanoCloud::Bridge.
class MainWidget final : public Ui::RpWidget {
public:
	MainWidget(
		QWidget *parent,
		Window::SessionController *controller,
		Fn<void()> switchToTelegramCallback);

	void setInnerFocus();

protected:
	void paintEvent(QPaintEvent *e) override;

private:
	void setupUi();
	void selectTab(int index);
	[[nodiscard]] QWidget *createPage(
		const QString &title,
		const QString &description,
		const QString &primaryLabel,
		Fn<void()> onPrimary);

	Bridge _bridge;
	Fn<void()> _switchToTelegram;
	QStackedWidget *_stack = nullptr;
	std::vector<QPushButton*> _navButtons;
	QLabel *_accountLabel = nullptr;

};

} // namespace NanoCloud
