package org.telegram.nanocloud;

import android.os.Bundle;

import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.SettingsActivity;

/**
 * Clean pointer adapter between the NanoCloud UI overlay and the official Telegram Android engine.
 * All upstream Telegram navigation/storage calls are centralized here to minimize merge conflicts.
 */
public final class NanoCloudBridge {

    private NanoCloudBridge() {}

    /**
     * Returns the Saved Messages dialog/user ID for the active Telegram account.
     */
    public static long getSavedMessagesUserId(int account) {
        return UserConfig.getInstance(account).getClientUserId();
    }

    /**
     * Returns the display name of the currently signed-in Telegram account.
     */
    public static String getCurrentUserDisplayName(int account) {
        TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        if (user == null) {
            return "Telegram Account";
        }
        String name = UserObject.getUserName(user);
        return (name != null && !name.isEmpty()) ? name : "Telegram Account";
    }

    /**
     * Returns the signed-in phone number (or @username fallback) for display in NanoCloud Settings.
     */
    public static String getCurrentUserHandle(int account) {
        TLRPC.User user = UserConfig.getInstance(account).getCurrentUser();
        if (user == null) {
            return "";
        }
        if (user.username != null && !user.username.isEmpty()) {
            return "@" + user.username;
        }
        if (user.phone != null && !user.phone.isEmpty()) {
            return "+" + user.phone;
        }
        return "ID: " + user.id;
    }

    /**
     * Pointer to Telegram's native ChatActivity pointing directly to Saved Messages.
     */
    public static void openSavedMessagesChat(BaseFragment host) {
        if (host == null) return;
        Bundle args = new Bundle();
        args.putLong("user_id", getSavedMessagesUserId(host.getCurrentAccount()));
        host.presentFragment(new ChatActivity(args));
    }

    /**
     * Pointer to Telegram's native SettingsActivity (also contains Logout / Sessions / Storage).
     */
    public static void openTelegramSettings(BaseFragment host) {
        if (host == null) return;
        host.presentFragment(new SettingsActivity());
    }

    /**
     * Pointer to Telegram's standard MainTabsActivity when the user wants full chat UI.
     */
    public static void openTelegramChats(BaseFragment host) {
        if (host == null) return;
        host.presentFragment(new MainTabsActivity());
    }
}
