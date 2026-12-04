package com.llsl.viper4android.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.llsl.viper4android.data.repository.ViperRepository
import com.llsl.viper4android.service.ViperService
import com.llsl.viper4android.utils.FileLogger
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * 监听应用自身覆盖安装/更新完成广播，在音效或常驻服务启用时无感恢复 ViperService。
 */
@AndroidEntryPoint
class PackageReplacedReceiver : BroadcastReceiver() {
    @Inject
    lateinit var repository: ViperRepository

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val masterEnabled =
                    repository.getBooleanPreference(ViperRepository.PREF_MASTER_ENABLE, false).first()
                val persistentNotification =
                    repository
                        .getBooleanPreference(ViperRepository.PREF_PERSISTENT_NOTIFICATION, false)
                        .first()
                val autoStart =
                    repository
                        .getBooleanPreference(
                            ViperRepository.PREF_AUTO_START,
                            ViperRepository.DEFAULT_AUTO_START,
                        ).first()

                if (!masterEnabled && !persistentNotification && !autoStart) return@launch

                FileLogger.i(
                    "PackageReplaced",
                    "Package replaced (master=$masterEnabled, notif=$persistentNotification, autoStart=$autoStart), restoring service",
                )
                try {
                    ViperService.startService(appContext, fromBackground = true)
                } catch (e: Exception) {
                    FileLogger.e(
                        "PackageReplaced",
                        "Cannot restore FGS after package replace, will start on next app open",
                        e,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FileLogger.e("PackageReplaced", "Failed to read preferences after package replace", e)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
