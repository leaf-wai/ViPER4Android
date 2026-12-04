package com.llsl.viper4android.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.llsl.viper4android.data.repository.ViperRepository
import com.llsl.viper4android.service.ViperService
import com.llsl.viper4android.utils.FileLogger
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class BootCompletedReceiver : BroadcastReceiver() {
    @Inject
    lateinit var repository: ViperRepository

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val autoStart =
                    repository
                        .getBooleanPreference(
                            ViperRepository.PREF_AUTO_START,
                            ViperRepository.DEFAULT_AUTO_START,
                        ).first()
                if (!autoStart) return@launch

                try {
                    ViperService.startService(appContext, fromBackground = true)
                } catch (e: Exception) {
                    FileLogger.e(
                        "BootReceiver",
                        "Cannot start FGS from boot, will start on next app open",
                        e,
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                FileLogger.e("BootReceiver", "Failed to read auto-start preference on boot", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
