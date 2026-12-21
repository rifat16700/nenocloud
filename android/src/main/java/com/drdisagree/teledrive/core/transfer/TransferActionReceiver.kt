package com.drdisagree.teledrive.core.transfer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform

class TransferActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val transferRepository = KoinPlatform.getKoin().get<TransferRepository>()
                val scheduler = KoinPlatform.getKoin().get<TransferScheduler>()
                val settingsRepository = KoinPlatform.getKoin().get<SettingsRepository>()
                when (action) {
                    ACTION_PAUSE_TRANSFERS -> transferRepository.pauseAll()
                    ACTION_RESUME_TRANSFERS -> {
                        transferRepository.resumeAll()
                        val allowMetered = settingsRepository.preferences.first().allowMeteredTransfers
                        scheduler.kick(allowMetered)
                    }
                    ACTION_CANCEL_TRANSFERS -> transferRepository.cancelAll()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_PAUSE_TRANSFERS = "com.drdisagree.teledrive.flow.ACTION_PAUSE_TRANSFERS"
        const val ACTION_RESUME_TRANSFERS = "com.drdisagree.teledrive.flow.ACTION_RESUME_TRANSFERS"
        const val ACTION_CANCEL_TRANSFERS = "com.drdisagree.teledrive.flow.ACTION_CANCEL_TRANSFERS"
    }
}
