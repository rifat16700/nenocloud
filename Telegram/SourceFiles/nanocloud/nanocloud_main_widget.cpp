/*
This file is part of NanoCloud (built on Telegram Desktop).
Licensed under GNU GPL v3 or later. See LICENSE.
*/
#include "nanocloud/nanocloud_main_widget.h"

#include "nanocloud/nanocloud_protocol.h"

#include <QtGui/QPainter>
#include <QtWidgets/QFrame>
#include <QtWidgets/QHBoxLayout>
#include <QtWidgets/QLabel>
#include <QtWidgets/QPushButton>
#include <QtWidgets/QStackedWidget>
#include <QtWidgets/QVBoxLayout>

namespace NanoCloud {

MainWidget::MainWidget(
	QWidget *parent,
	Window::SessionController *controller,
	Fn<void()> switchToTelegramCallback)
: RpWidget(parent)
, _bridge(controller)
, _switchToTelegram(std::move(switchToTelegramCallback)) {
	setupUi();
}

void MainWidget::setupUi() {
	auto *rootLayout = new QHBoxLayout(this);
	rootLayout->setContentsMargins(0, 0, 0, 0);
	rootLayout->setSpacing(0);

	// Left navigation sidebar.
	auto *sidebar = new QFrame(this);
	sidebar->setFixedWidth(236);
	sidebar->setStyleSheet(
		"QFrame { background-color: #141923; border-right: 1px solid #222B3A; }");
	auto *sideLayout = new QVBoxLayout(sidebar);
	sideLayout->setContentsMargins(16, 20, 16, 16);
	sideLayout->setSpacing(8);

	auto *brand = new QLabel(u"NanoCloud"_q, sidebar);
	brand->setStyleSheet(
		"color: #FFFFFF; font-size: 20px; font-weight: 700; border: none;");
	sideLayout->addWidget(brand);

	auto *subtitle = new QLabel(u"Unlimited Saved Messages Cloud"_q, sidebar);
	subtitle->setStyleSheet(
		"color: #8A9BB2; font-size: 11px; margin-bottom: 12px; border: none;");
	sideLayout->addWidget(subtitle);

	const QStringList tabs = {
		u"NanoPhotos"_q,
		u"NanoDrive"_q,
		u"Backup & Restore"_q,
		u"Virtual Drive (N:)"_q,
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

	auto *telegramBtn = new QPushButton(u"Open Telegram Chats"_q, sidebar);
	telegramBtn->setCursor(Qt::PointingHandCursor);
	telegramBtn->setStyleSheet(
		"QPushButton { background: #232D3F; color: #DCE6F5; border: none; "
		"border-radius: 8px; padding: 9px 12px; font-weight: 600; }"
		"QPushButton:hover { background: #2E3B52; }");
	connect(telegramBtn, &QPushButton::clicked, this, [=] {
		if (_switchToTelegram) {
			_switchToTelegram();
		}
	});
	sideLayout->addWidget(telegramBtn);

	rootLayout->addWidget(sidebar);

	// Right main content stack.
	_stack = new QStackedWidget(this);
	_stack->addWidget(createPage(
		u"NanoPhotos — Lossless Media Timeline"_q,
		u"Signed in as %1 (%2).\n\n"
		"Photos and videos uploaded from Android or Windows are stored as "
		"uncompressed Documents in Saved Messages (#nc|...|g|) with full EXIF "
		"and zero quality loss."_q.arg(
			_bridge.accountDisplayName(),
			_bridge.accountHandle()),
		u"Open Saved Messages"_q,
		[=] { _bridge.openSavedMessages(_switchToTelegram); }));

	_stack->addWidget(createPage(
		u"NanoDrive — Virtual Cloud Folders"_q,
		u"Organize files into Google Drive-style virtual folders "
		"(#folder_registry|) inside Saved Messages — no per-folder Telegram "
		"channels required.\n\n"
		"Files <= 1.9 GB can be forwarded directly to any Telegram chat."_q,
		u"Open Saved Messages"_q,
		[=] { _bridge.openSavedMessages(_switchToTelegram); }));

	_stack->addWidget(createPage(
		u"PC Auto-Backup & One-Click Restore"_q,
		u"Backs up selected Windows folders and right-click context menu "
		"items with original paths preserved.\n\n"
		"Split Threshold: 1,900 MiB (1.5 GiB streaming chunks)\n"
		"Master Index: %1"_q.arg(QString::fromLatin1(kIndexFileName)),
		u"Inspect Backup Messages"_q,
		[=] { _bridge.openSavedMessages(_switchToTelegram); }));

	_stack->addWidget(createPage(
		u"Windows Virtual Drive (Custom Drive Letter)"_q,
		u"Mount Saved Messages + %1 directly inside Windows File Explorer "
		"using your chosen drive letter (e.g., N:, T:, Z:) via WinFsp + "
		"rclone + local HTTP 206 / WebDAV streaming."_q.arg(
			QString::fromLatin1(kIndexFileName)),
		u"Open Saved Messages"_q,
		[=] { _bridge.openSavedMessages(_switchToTelegram); }));

	_stack->addWidget(createPage(
		u"NanoCloud Settings & Engine Pointers"_q,
		u"Account: %1 (%2)\n"
		"Saved Messages Peer ID: %3\n"
		"Primary Storage: Saved Messages (Unlimited)"_q
			.arg(_bridge.accountDisplayName())
			.arg(_bridge.accountHandle())
			.arg(_bridge.savedMessagesPeerId().value),
		u"Open Telegram Settings"_q,
		[=] {
			if (_switchToTelegram) {
				_switchToTelegram();
			}
			_bridge.openTelegramSettings();
		}));

	rootLayout->addWidget(_stack, 1);
	selectTab(0);
}

QWidget *MainWidget::createPage(
		const QString &title,
		const QString &description,
		const QString &primaryLabel,
		Fn<void()> onPrimary) {
	auto *page = new QWidget(_stack);
	auto *layout = new QVBoxLayout(page);
	layout->setContentsMargins(32, 32, 32, 32);
	layout->setSpacing(16);

	auto *card = new QFrame(page);
	card->setStyleSheet(
		"QFrame { background-color: #161C27; border: 1px solid #242E40; "
		"border-radius: 14px; }");
	auto *cardLayout = new QVBoxLayout(card);
	cardLayout->setContentsMargins(24, 24, 24, 24);
	cardLayout->setSpacing(14);

	auto *titleLabel = new QLabel(title, card);
	titleLabel->setStyleSheet(
		"color: #FFFFFF; font-size: 20px; font-weight: 700; border: none;");
	cardLayout->addWidget(titleLabel);

	auto *descLabel = new QLabel(description, card);
	descLabel->setWordWrap(true);
	descLabel->setStyleSheet(
		"color: #AAB8CC; font-size: 14px; line-height: 1.5; border: none;");
	cardLayout->addWidget(descLabel);

	auto *btn = new QPushButton(primaryLabel, card);
	btn->setCursor(Qt::PointingHandCursor);
	btn->setFixedHeight(40);
	btn->setStyleSheet(
		"QPushButton { background: #2AABEE; color: #FFFFFF; border: none; "
		"border-radius: 8px; padding: 0 18px; font-size: 14px; font-weight: 600; }"
		"QPushButton:hover { background: #229ED9; }");
	connect(btn, &QPushButton::clicked, this, [=] {
		if (onPrimary) {
			onPrimary();
		}
	});
	cardLayout->addWidget(btn, 0, Qt::AlignLeft);

	layout->addWidget(card);
	layout->addStretch(1);
	return page;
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

void MainWidget::setInnerFocus() {
	setFocus();
}

void MainWidget::paintEvent(QPaintEvent *e) {
	QPainter p(this);
	p.fillRect(e->rect(), QColor(0x0E, 0x13, 0x1C));
}

} // namespace NanoCloud
