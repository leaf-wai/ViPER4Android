package com.llsl.viper4android.utils

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

enum class RootKeepAliveStatus {
    APPLIED,
    ROOT_UNAVAILABLE,
    FAILED,
}

data class RootKeepAliveResult(
    val status: RootKeepAliveStatus,
    val batteryWhitelisted: Boolean = false,
    val appOpsAllowed: Boolean = false,
)

/**
 * 后台保活辅助工具：负责电池优化白名单状态检测、系统设置跳转及 Root 一键放行。
 */
object BackgroundKeepAliveHelper {
    private const val TAG = "KeepAlive"
    private val SAFE_PACKAGE_REGEX = Regex("^[A-Za-z0-9._]+$")

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        runCatching {
            val pm = context.getSystemService(PowerManager::class.java) ?: return false
            pm.isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(defaultValue = false)

    @SuppressLint("BatteryLife")
    fun createRequestIgnoreBatteryOptimizationsIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }

    fun createBatteryOptimizationSettingsIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun createAppDetailsSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }

    /**
     * 通过 Root 权限将应用加入 Doze 省电白名单并放行后台 AppOps 限制。
     * 必须在后台 IO 线程调用。
     */
    fun applyRootKeepAliveWhitelist(context: Context): RootKeepAliveResult {
        val pkg = context.packageName
        if (!SAFE_PACKAGE_REGEX.matches(pkg)) {
            FileLogger.e(TAG, "Refusing root whitelist for invalid package name: $pkg")
            return RootKeepAliveResult(status = RootKeepAliveStatus.FAILED)
        }
        if (!RootShell.isRootAvailable()) {
            FileLogger.w(TAG, "Root unavailable for background keep-alive whitelist")
            return RootKeepAliveResult(
                status = RootKeepAliveStatus.ROOT_UNAVAILABLE,
                batteryWhitelisted = isIgnoringBatteryOptimizations(context),
            )
        }

        val whitelistCmdOk = runRootCommand("dumpsys deviceidle whitelist +$pkg")
        val runInBgOk = runRootCommand("cmd appops set $pkg RUN_IN_BACKGROUND allow")
        val runAnyInBgOk = runRootCommand("cmd appops set $pkg RUN_ANY_IN_BACKGROUND allow")

        val batteryWhitelisted = isIgnoringBatteryOptimizations(context)
        val appOpsAllowed = runInBgOk || runAnyInBgOk
        val succeeded = batteryWhitelisted || whitelistCmdOk || appOpsAllowed

        FileLogger.i(
            TAG,
            "Root keep-alive applied: whitelistCmd=$whitelistCmdOk, batteryWhitelisted=$batteryWhitelisted, " +
                "runInBg=$runInBgOk, runAnyInBg=$runAnyInBgOk",
        )

        return RootKeepAliveResult(
            status = if (succeeded) RootKeepAliveStatus.APPLIED else RootKeepAliveStatus.FAILED,
            batteryWhitelisted = batteryWhitelisted,
            appOpsAllowed = appOpsAllowed,
        )
    }

    private fun runRootCommand(command: String): Boolean =
        try {
            val process = RootShell.exec(command)
            val exitCode = process.exitValue()
            if (exitCode != 0) {
                val err = runCatching { process.errorStream.bufferedReader().readText().trim() }.getOrDefault("")
                FileLogger.w(TAG, "Command failed (exit=$exitCode): $command${if (err.isNotEmpty()) " -> $err" else ""}")
                false
            } else {
                true
            }
        } catch (e: Exception) {
            FileLogger.w(TAG, "Command error: $command -> ${e.message}")
            false
        }
}
