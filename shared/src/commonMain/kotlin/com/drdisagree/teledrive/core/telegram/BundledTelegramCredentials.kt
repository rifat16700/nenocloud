package com.drdisagree.teledrive.core.telegram

import kotlin.concurrent.Volatile

/**
 * Holds build-time Telegram API credentials injected from BuildConfig at app startup so
 * onboarding skips the manual API Access step and re-login after logout stays seamless.
 */
object BundledTelegramCredentials {
    @Volatile
    var current: TelegramCredentials? = null

    fun set(apiIdRaw: String, apiHashRaw: String) {
        val id = apiIdRaw.trim().toIntOrNull()
        val hash = apiHashRaw.trim()
        if (id != null && id > 0 && hash.length >= 16) {
            current = TelegramCredentials(id, hash)
        }
    }
}
