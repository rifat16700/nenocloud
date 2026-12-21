package com.drdisagree.teledrive.presentation

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.drdisagree.teledrive.domain.model.LauncherIcon

actual object LauncherIconController {
    @Volatile
    private var appContext: Context? = null

    private val aliases = mapOf(
        LauncherIcon.CLASSIC to "com.drdisagree.teledrive.presentation.LauncherClassic",
        LauncherIcon.MIDNIGHT to "com.drdisagree.teledrive.presentation.LauncherMidnight",
        LauncherIcon.GLASS to "com.drdisagree.teledrive.presentation.LauncherGlass",
        LauncherIcon.AURORA to "com.drdisagree.teledrive.presentation.LauncherAurora"
    )

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    actual fun apply(icon: LauncherIcon) {
        val context = appContext ?: return
        val pm = context.packageManager
        val resolved = if (icon in aliases) icon else LauncherIcon.CLASSIC
        aliases.forEach { (preset, className) ->
            val state = if (preset == resolved) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching {
                pm.setComponentEnabledSetting(
                    ComponentName(context, className),
                    state,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }
}
