package org.telegram.nanocloud;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Custom post-login home screen for NanoCloud on Android.
 * Replaces Telegram's default MainTabsActivity after login while keeping full pointers
 * to the underlying Telegram engine via NanoCloudBridge.
 */
public class NanoCloudHomeActivity extends BaseFragment {

    private static final int TAB_PHOTOS = 0;
    private static final int TAB_DRIVE = 1;
    private static final int TAB_BACKUP = 2;
    private static final int TAB_SETTINGS = 3;

    private int activeTab = TAB_PHOTOS;
    private FrameLayout contentContainer;
    private final TextView[] tabButtons = new TextView[4];

    @Override
    public View createView(Context context) {
        actionBar.setTitle("NanoCloud");
        actionBar.setSubtitle("Saved Messages Unlimited Cloud");
        actionBar.setBackButtonImage(0);
        actionBar.setAllowOverlayTitle(true);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));

        contentContainer = new FrameLayout(context);
        root.addView(contentContainer, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT, 0, 1.0f));

        View divider = new View(context);
        divider.setBackgroundColor(0x22888888);
        root.addView(divider, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 1));

        LinearLayout bottomBar = new LinearLayout(context);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setPadding(
                AndroidUtilities.dp(8),
                AndroidUtilities.dp(6),
                AndroidUtilities.dp(8),
                AndroidUtilities.dp(10)
        );
        bottomBar.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));

        String[] labels = {"NanoPhotos", "NanoDrive", "Backup", "Settings"};
        for (int i = 0; i < labels.length; i++) {
            final int tabIndex = i;
            TextView tab = new TextView(context);
            tab.setText(labels[i]);
            tab.setGravity(Gravity.CENTER);
            tab.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            tab.setPadding(0, AndroidUtilities.dp(10), 0, AndroidUtilities.dp(10));
            tab.setOnClickListener(v -> selectTab(tabIndex));
            tabButtons[i] = tab;
            bottomBar.addView(tab, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));
        }

        root.addView(bottomBar, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        selectTab(activeTab);
        fragmentView = root;
        return fragmentView;
    }

    private void selectTab(int tabIndex) {
        activeTab = tabIndex;
        int activeColor = getThemedColor(Theme.key_chats_actionBackground);
        int inactiveColor = getThemedColor(Theme.key_windowBackgroundWhiteGrayText);

        for (int i = 0; i < tabButtons.length; i++) {
            TextView tab = tabButtons[i];
            if (tab == null) continue;
            boolean selected = (i == tabIndex);
            tab.setTextColor(selected ? activeColor : inactiveColor);
            tab.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }

        renderTabContent(tabIndex);
    }

    private void renderTabContent(int tabIndex) {
        if (contentContainer == null) return;
        Context context = contentContainer.getContext();
        contentContainer.removeAllViews();

        ScrollView scroll = new ScrollView(context);
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(
                AndroidUtilities.dp(20),
                AndroidUtilities.dp(20),
                AndroidUtilities.dp(20),
                AndroidUtilities.dp(24)
        );

        String accountName = NanoCloudBridge.getCurrentUserDisplayName(currentAccount);
        String accountHandle = NanoCloudBridge.getCurrentUserHandle(currentAccount);

        switch (tabIndex) {
            case TAB_PHOTOS:
                body.addView(buildCard(context,
                        "NanoPhotos — Lossless Media Timeline",
                        "Signed in as " + accountName + " (" + accountHandle + ")\n\n"
                                + "Photos and videos are stored as uncompressed Documents in Saved Messages "
                                + "using the #nc|...|g| tag so original EXIF and quality remain 100% intact.\n\n"
                                + "Files > 1.9 GB automatically split into 1.5 GB streaming chunks.",
                        "Open Saved Messages",
                        v -> NanoCloudBridge.openSavedMessagesChat(this)));
                break;

            case TAB_DRIVE:
                body.addView(buildCard(context,
                        "NanoDrive — Virtual Cloud Folders",
                        "Create Google Drive-style virtual folders (#folder_registry|) inside Saved Messages "
                                + "without hitting Telegram's 500-channel limit.\n\n"
                                + "Single files <= 1.9 GB can be forwarded directly to any Telegram chat.",
                        "Open Saved Messages",
                        v -> NanoCloudBridge.openSavedMessagesChat(this)));
                break;

            case TAB_BACKUP:
                body.addView(buildCard(context,
                        "Auto-Backup & One-Click Restore",
                        "Syncs device media and selected folders with original file paths preserved.\n\n"
                                + "Chunk Threshold: 1,900 MiB (1.5 GiB parts)\n"
                                + "Master Index: " + NanoCloudProtocol.INDEX_FILE_NAME,
                        "Inspect Backup Messages",
                        v -> NanoCloudBridge.openSavedMessagesChat(this)));
                break;

            case TAB_SETTINGS:
                body.addView(buildCard(context,
                        "Account & Telegram Engine Pointers",
                        "Account: " + accountName + "\n"
                                + "Handle: " + accountHandle + "\n"
                                + "Saved Messages Peer ID: " + NanoCloudBridge.getSavedMessagesUserId(currentAccount) + "\n"
                                + "Storage Target: Saved Messages (Unlimited)",
                        "Open Telegram Settings",
                        v -> NanoCloudBridge.openTelegramSettings(this)));

                View spacer = new View(context);
                body.addView(spacer, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 12));

                body.addView(buildCard(context,
                        "Telegram Native Chats",
                        "Need normal Telegram messaging or forwarding? Jump directly to Telegram's native chat tabs.",
                        "Open Telegram Chats",
                        v -> NanoCloudBridge.openTelegramChats(this)));
                break;
        }

        scroll.addView(body, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        contentContainer.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private View buildCard(
            Context context,
            String title,
            String description,
            String buttonLabel,
            View.OnClickListener onAction
    ) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(
                AndroidUtilities.dp(16),
                AndroidUtilities.dp(16),
                AndroidUtilities.dp(16),
                AndroidUtilities.dp(16)
        );

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(14));
        bg.setColor(0x14888888);
        card.setBackground(bg);

        TextView titleView = new TextView(context);
        titleView.setText(title);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        titleView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        card.addView(titleView);

        TextView descView = new TextView(context);
        descView.setText(description);
        descView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        descView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        descView.setPadding(0, AndroidUtilities.dp(10), 0, AndroidUtilities.dp(14));
        card.addView(descView);

        TextView actionBtn = new TextView(context);
        actionBtn.setText(buttonLabel);
        actionBtn.setTypeface(Typeface.DEFAULT_BOLD);
        actionBtn.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        actionBtn.setGravity(Gravity.CENTER);
        actionBtn.setTextColor(0xFFFFFFFF);
        actionBtn.setPadding(
                AndroidUtilities.dp(14),
                AndroidUtilities.dp(10),
                AndroidUtilities.dp(14),
                AndroidUtilities.dp(10)
        );
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setCornerRadius(AndroidUtilities.dp(10));
        btnBg.setColor(getThemedColor(Theme.key_chats_actionBackground));
        actionBtn.setBackground(btnBg);
        actionBtn.setOnClickListener(onAction);
        card.addView(actionBtn, LayoutHelper.createLinear(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        return card;
    }
}
