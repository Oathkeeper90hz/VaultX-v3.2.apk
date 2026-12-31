package com.raju.vaultx.data.security

import android.Manifest
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import java.io.File
import java.security.MessageDigest

data class SelfSecurityStatus(
    val offlineNoInternetPermission: Boolean,
    val backupDisabled: Boolean,
    val noDebuggerAttached: Boolean,
    val exportedComponentsLocked: Boolean,
    val privateVaultNomediaPresent: Boolean,
    val tapjackingFilterEnabled: Boolean,
    val signingCertSha256: String,
    val isDebuggableBuild: Boolean
)

object AppIntegrityChecker {

    fun runAudit(context: Context, tapjackingEnabled: Boolean = true): SelfSecurityStatus {
        val pm = context.packageManager
        val pkgName = context.packageName

        val hasInternet = runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkgName, PackageManager.GET_PERMISSIONS)
            }
            info.requestedPermissions?.any { it == Manifest.permission.INTERNET } == true
        }.getOrDefault(false)

        val appFlags = context.applicationInfo.flags
        val backupDisabled = (appFlags and ApplicationInfo.FLAG_ALLOW_BACKUP) == 0
        val isDebuggable = (appFlags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val debuggerAttached = Debug.isDebuggerConnected() || Debug.waitingForDebugger()

        val exportedLocked = runCatching {
            val flags = PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkgName, flags)
            }
            val anySvc = info.services?.any { it.exported } == true
            val anyRcv = info.receivers?.any { it.exported } == true
            val anyPrv = info.providers?.any { it.exported } == true
            !anySvc && !anyRcv && !anyPrv
        }.getOrDefault(true)

        val certHash = runCatching {
            val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val pInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkgName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkgName, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                pInfo.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(pkgName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()?.toByteArray()
            }
            if (sigBytes != null) {
                MessageDigest.getInstance("SHA-256").digest(sigBytes)
                    .joinToString(":") { "%02X".format(it) }.take(47) + "..."
            } else "Unavailable"
        }.getOrDefault("Unavailable")

        val vaultNomedia = File(context.filesDir, "private_vault/.nomedia").exists()

        return SelfSecurityStatus(
            offlineNoInternetPermission = !hasInternet,
            backupDisabled = backupDisabled,
            noDebuggerAttached = !debuggerAttached,
            exportedComponentsLocked = exportedLocked,
            privateVaultNomediaPresent = vaultNomedia,
            tapjackingFilterEnabled = tapjackingEnabled,
            signingCertSha256 = certHash,
            isDebuggableBuild = isDebuggable
        )
    }
}
