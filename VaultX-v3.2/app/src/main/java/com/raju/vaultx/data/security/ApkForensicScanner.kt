package com.raju.vaultx.data.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.FileHeader
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

enum class RiskLevel(val label: String, val colorHex: Long) {
    LOW("LOW", 0xFF22C55EL),
    MODERATE("MODERATE", 0xFFF59E0BL),
    HIGH("HIGH", 0xFFF97316L),
    CRITICAL("CRITICAL", 0xFFEF4444L)
}

data class CodeFinding(
    val className: String,
    val methodName: String,
    val apiOrIndicator: String,
    val category: String
)

data class ApkScanReport(
    val filePath: String,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val sha256: String,
    val fileSizeBytes: Long,
    val signatureSummary: String,
    val signatureSuspicious: Boolean,
    val isDebuggable: Boolean,
    val allowsCleartext: Boolean,
    val highRiskPermissions: List<String>,
    val permissionCombos: List<String>,
    val suspiciousCodeCalls: List<CodeFinding>,
    val extractedEndpoints: List<String>,
    val trackerSdks: List<String>,
    val hiddenPayloads: List<String>,
    val nativeLibs: List<String>,
    val packerWarnings: List<String>,
    val dexFileCount: Int,
    val riskScore: Int,
    val riskLevel: RiskLevel
) {
    fun toAiPromptReport(): String {
        val sb = StringBuilder()
        sb.appendLine("=== VAULTX APK FORENSIC REPORT ===")
        sb.appendLine("Analyze this static bytecode & manifest audit for malware, spyware, OTP stealers, or modder backdoors.")
        sb.appendLine("Explain which findings look benign vs genuinely unsafe, and whether I should avoid installing it:")
        sb.appendLine()
        sb.appendLine("App Name: $appName (v$versionName)")
        sb.appendLine("Package: $packageName")
        sb.appendLine("File: ${File(filePath).name} ($fileSizeBytes bytes)")
        sb.appendLine("SHA-256: $sha256")
        sb.appendLine("Signature: $signatureSummary")
        sb.appendLine("DEX Files Scanned: $dexFileCount")
        sb.appendLine("Flags: debuggable=$isDebuggable, cleartextTraffic=$allowsCleartext")
        sb.appendLine("Heuristic Risk Score: $riskScore / 100 (${riskLevel.label})")
        sb.appendLine()

        if (permissionCombos.isNotEmpty()) {
            sb.appendLine("[CRITICAL PERMISSION COMBOS]")
            permissionCombos.forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (highRiskPermissions.isNotEmpty()) {
            sb.appendLine("[HIGH-RISK PERMISSIONS (${highRiskPermissions.size})]")
            highRiskPermissions.take(25).forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (suspiciousCodeCalls.isNotEmpty()) {
            sb.appendLine("[SUSPICIOUS CODE CALLS (Class -> Method)]")
            suspiciousCodeCalls.take(40).forEach { f ->
                sb.appendLine("- ${f.className}->${f.methodName}() calls ${f.apiOrIndicator} [${f.category}]")
            }
            sb.appendLine()
        }
        if (extractedEndpoints.isNotEmpty()) {
            sb.appendLine("[EXTRACTED ENDPOINTS / URLS / HOOKS]")
            extractedEndpoints.take(35).forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (hiddenPayloads.isNotEmpty()) {
            sb.appendLine("[HIDDEN / DISGUISED PAYLOADS]")
            hiddenPayloads.take(20).forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (packerWarnings.isNotEmpty()) {
            sb.appendLine("[PACKER / OBFUSCATION WARNINGS]")
            packerWarnings.forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (trackerSdks.isNotEmpty()) {
            sb.appendLine("[EMBEDDED TRACKER / AD SDKS]")
            trackerSdks.take(20).forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (nativeLibs.isNotEmpty()) {
            sb.appendLine("[NATIVE .SO LIBRARIES (${nativeLibs.size})]")
            nativeLibs.take(20).forEach { sb.appendLine("- $it") }
        }
        return sb.toString().trimEnd()
    }
}

data class ArchiveScanReport(
    val filePath: String,
    val archiveName: String,
    val sha256: String,
    val totalEntries: Int,
    val totalUncompressedBytes: Long,
    val isEncrypted: Boolean,
    val unsafePathEntries: List<String>,
    val zipBombWarnings: List<String>,
    val spoofedFiles: List<String>,
    val executableOrScriptEntries: List<String>,
    val nestedApkReports: List<ApkScanReport>,
    val riskScore: Int,
    val riskLevel: RiskLevel
) {
    fun toAiPromptReport(): String {
        val sb = StringBuilder()
        sb.appendLine("=== VAULTX ARCHIVE SECURITY REPORT ===")
        sb.appendLine("Analyze this compressed archive audit for hidden payloads, disguised malware, zip-slip, or unsafe APKs:")
        sb.appendLine()
        sb.appendLine("Archive: $archiveName")
        sb.appendLine("SHA-256: $sha256")
        sb.appendLine("Entries: $totalEntries (Uncompressed: $totalUncompressedBytes bytes)")
        sb.appendLine("Encrypted: $isEncrypted")
        sb.appendLine("Overall Risk Score: $riskScore / 100 (${riskLevel.label})")
        sb.appendLine()

        if (unsafePathEntries.isNotEmpty()) {
            sb.appendLine("[ZIP-SLIP / PATH TRAVERSAL ENTRIES]")
            unsafePathEntries.take(20).forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (zipBombWarnings.isNotEmpty()) {
            sb.appendLine("[ZIP BOMB WARNINGS]")
            zipBombWarnings.forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (spoofedFiles.isNotEmpty()) {
            sb.appendLine("[SPOOFED / DISGUISED FILE HEADERS]")
            spoofedFiles.take(25).forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (executableOrScriptEntries.isNotEmpty()) {
            sb.appendLine("[EXECUTABLE / SCRIPT / APK ENTRIES]")
            executableOrScriptEntries.take(30).forEach { sb.appendLine("- $it") }
            sb.appendLine()
        }
        if (nestedApkReports.isNotEmpty()) {
            sb.appendLine("--- DEEP INSPECTIONS OF APKS INSIDE ARCHIVE ---")
            nestedApkReports.forEach { r ->
                sb.appendLine()
                sb.appendLine(r.toAiPromptReport())
            }
        }
        return sb.toString().trimEnd()
    }
}

sealed class SecurityScanResult {
    data class Apk(val report: ApkScanReport) : SecurityScanResult() {
        val text: String get() = report.toAiPromptReport()
        val title: String get() = report.appName
        val score: Int get() = report.riskScore
        val level: RiskLevel get() = report.riskLevel
    }

    data class Archive(val report: ArchiveScanReport) : SecurityScanResult() {
        val text: String get() = report.toAiPromptReport()
        val title: String get() = report.archiveName
        val score: Int get() = report.riskScore
        val level: RiskLevel get() = report.riskLevel
    }
}

object ApkForensicScanner {

    private val HIGH_RISK_PERMISSIONS = mapOf(
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to 22,
        "android.permission.RECEIVE_SMS" to 18,
        "android.permission.READ_SMS" to 18,
        "android.permission.SEND_SMS" to 20,
        "android.permission.SYSTEM_ALERT_WINDOW" to 14,
        "android.permission.REQUEST_INSTALL_PACKAGES" to 16,
        "android.permission.BIND_DEVICE_ADMIN" to 22,
        "android.permission.READ_CALL_LOG" to 15,
        "android.permission.RECORD_AUDIO" to 12,
        "android.permission.READ_CONTACTS" to 10,
        "android.permission.PACKAGE_USAGE_STATS" to 12,
        "android.permission.MANAGE_EXTERNAL_STORAGE" to 10,
        "android.permission.RECEIVE_BOOT_COMPLETED" to 8,
        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" to 18,
        "android.permission.QUERY_ALL_PACKAGES" to 6,
        "android.permission.CAMERA" to 6,
        "android.permission.ACCESS_FINE_LOCATION" to 8
    )

    private val DANGEROUS_API_MATCHES = listOf(
        Triple("DexClassLoader", "Dynamic Code Loader", 18),
        Triple("InMemoryDexClassLoader", "In-Memory Payload Loader", 22),
        Triple("BaseDexClassLoader", "Dynamic DEX Loader", 12),
        Triple("SmsManager;->sendTextMessage", "SMS Sending / Potential Toll Fraud", 22),
        Triple("SmsManager;->sendMultipartTextMessage", "SMS Sending", 20),
        Triple("Runtime;->exec", "Shell Command Execution", 14),
        Triple("ProcessBuilder;->start", "Subprocess Execution", 14),
        Triple("TelephonyManager;->getDeviceId", "Device ID Harvesting", 8),
        Triple("TelephonyManager;->getImei", "IMEI Harvesting", 10),
        Triple("TelephonyManager;->getSubscriberId", "IMSI Harvesting", 12),
        Triple("TelephonyManager;->getLine1Number", "Phone Number Read", 10),
        Triple("ClipboardManager;->getPrimaryClip", "Clipboard Read", 10),
        Triple("AccessibilityService;->performGlobalAction", "Automated UI Control", 16),
        Triple("AccessibilityService;->dispatchGesture", "Synthetic Touch Injection", 18),
        Triple("PackageInstaller", "Silent/Programmatic App Install", 16),
        Triple("reflect/Method;->invoke", "Reflective Invocation", 6)
    )

    private val TRACKER_SIGNATURES = listOf(
        "com.appsflyer" to "AppsFlyer",
        "com.applovin" to "AppLovin",
        "com.adjust.sdk" to "Adjust",
        "com.facebook.ads" to "Meta/Facebook Ads",
        "com.unity3d.ads" to "Unity Ads",
        "com.ironsource" to "ironSource",
        "com.bytedance.sdk" to "Pangle/ByteDance Ads",
        "com.umeng" to "Umeng Analytics",
        "com.google.android.gms.ads" to "AdMob",
        "com.chartboost" to "Chartboost",
        "com.vungle" to "Vungle/Liftoff",
        "com.mbridge.msdk" to "Mintegral"
    )

    private val PACKER_LIB_SIGNATURES = listOf(
        "libjiagu" to "Qihoo 360 Jiagu Packer",
        "libsecshell" to "Bangcle/SecShell Packer",
        "libdexhelper" to "SecNeo/DexHelper Packer",
        "libtup" to "Tencent Legu Packer",
        "libnesec" to "NetEase Yidun Packer",
        "libexec" to "iJiami Packer",
        "libprotectclass" to "Custom Stub Packer"
    )

    private val BENIGN_URL_HOSTS = listOf(
        "schemas.android.com", "www.w3.org", "w3.org", "apache.org", "www.apache.org",
        "xmlpull.org", "ns.adobe.com", "purl.org", "example.com", "localhost",
        "127.0.0.1", "xml.org", "openjdk.org", "mozilla.org", "unicode.org",
        "kotlinlang.org", "googleapis.com/oauth2", "play.google.com/store"
    )

    private val URL_REGEX = Pattern.compile("https?://[A-Za-z0-9._~:/?#\\[\\]@!\$&'()*+,;=%-]{5,140}")
    private val IPV4_URL_REGEX = Pattern.compile("https?://(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d{1,5})?(?:/[^\\s\"'<>]*)?")
    private val TELEGRAM_BOT_REGEX = Pattern.compile("api\\.telegram\\.org/bot[0-9A-Za-z:_-]+", Pattern.CASE_INSENSITIVE)
    private val DISCORD_HOOK_REGEX = Pattern.compile("discord(?:app)?\\.com/api/webhooks/\\S+", Pattern.CASE_INSENSITIVE)
    private val PERM_FALLBACK_REGEX = Pattern.compile("android\\.permission\\.[A-Z0-9_]+")
    private val CLASSES_DEX_REGEX = Regex("classes\\d*\\.dex")
    private val DRIVE_PREFIX_REGEX = Regex("^[A-Za-z]:")

    suspend fun inspectApk(context: Context, apkFile: File, overrideLabel: String? = null): ApkScanReport =
        withContext(Dispatchers.IO) {
            val sha256 = computeSha256(apkFile)
            val fileSize = apkFile.length()

            var appName = overrideLabel ?: apkFile.nameWithoutExtension
            var pkgName = "unknown"
            var versionName = "?"
            val perms = linkedSetOf<String>()
            var isDebuggable = false
            var allowsCleartext = false
            var sigSummary = "Unsigned or unreadable"
            var sigSuspicious = false

            runCatching {
                val pm = context.packageManager
                val flags = PackageManager.GET_PERMISSIONS or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
                    else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES

                val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
                }

                if (pi != null) {
                    pkgName = pi.packageName ?: pkgName
                    versionName = pi.versionName ?: versionName
                    pi.applicationInfo?.let { ai ->
                        ai.sourceDir = apkFile.absolutePath
                        ai.publicSourceDir = apkFile.absolutePath
                        val label = runCatching { pm.getApplicationLabel(ai)?.toString() }.getOrNull()
                        if (!label.isNullOrBlank()) appName = label
                        isDebuggable = (ai.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                        allowsCleartext = (ai.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0
                    }
                    pi.requestedPermissions?.forEach { perms.add(it) }

                    val certBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        pi.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
                    } else {
                        @Suppress("DEPRECATION")
                        pi.signatures?.firstOrNull()?.toByteArray()
                    }
                    if (certBytes != null) {
                        val cf = CertificateFactory.getInstance("X.509")
                        val x509 = cf.generateCertificate(ByteArrayInputStream(certBytes)) as? X509Certificate
                        if (x509 != null) {
                            val subj = x509.subjectX500Principal?.name ?: "Unknown"
                            val iss = x509.issuerX500Principal?.name ?: "Unknown"
                            val lower = subj.lowercase(Locale.US)
                            val isDebugKey = lower.contains("android debug") || lower.contains("cn=test") || lower.contains("testkey")
                            val selfSigned = subj == iss
                            sigSuspicious = isDebugKey || lower.contains("mod") || lower.contains("patch") || lower.contains("crack")
                            sigSummary = when {
                                isDebugKey -> "$subj (DEBUG / TEST KEY — common in tampered APKs!)"
                                selfSigned -> "$subj (Self-Signed)"
                                else -> subj
                            }
                        }
                    }
                }
            }

            val codeFindings = mutableListOf<CodeFinding>()
            val endpoints = linkedSetOf<String>()
            val trackers = linkedSetOf<String>()
            val hiddenPayloads = mutableListOf<String>()
            val nativeLibs = mutableListOf<String>()
            val packerWarnings = mutableListOf<String>()
            var dexCount = 0
            var totalClassesSeen = 0

            runCatching {
                val zf = ZipFile(apkFile)
                val headers: List<FileHeader> = zf.fileHeaders
                for (hdr in headers) {
                    val entryName = hdr.fileName
                    val lower = entryName.lowercase(Locale.US)

                    if (lower.startsWith("lib/") && lower.endsWith(".so")) {
                        nativeLibs.add(entryName)
                        val libFile = lower.substringAfterLast('/')
                        PACKER_LIB_SIGNATURES.forEach { (sig, label) ->
                            if (libFile.startsWith(sig)) packerWarnings.add("$entryName ($label)")
                        }
                        continue
                    }

                    if (entryName == "AndroidManifest.xml" && perms.isEmpty()) {
                        runCatching {
                            if (hdr.uncompressedSize <= 2L * 1024L * 1024L) {
                                val bytes = zf.getInputStream(hdr).use { it.readBytes() }
                                parseAxmlPermissionsFallback(bytes, perms)
                            }
                        }
                        continue
                    }

                    if ((lower.startsWith("assets/") || lower.startsWith("res/raw/")) && !hdr.isDirectory) {
                        val magic = runCatching {
                            zf.getInputStream(hdr).use { inp ->
                                val buf = ByteArray(8)
                                val r = inp.read(buf)
                                if (r > 0) buf.copyOf(r) else ByteArray(0)
                            }
                        }.getOrDefault(ByteArray(0))
                        val spoof = detectMagicMismatch(entryName, magic)
                        if (spoof != null) {
                            hiddenPayloads.add("$entryName — $spoof")
                        } else if (lower.endsWith(".apk") || lower.endsWith(".dex") || lower.endsWith(".jar")) {
                            hiddenPayloads.add("$entryName (Embedded executable archive/bytecode)")
                        }
                        continue
                    }

                    if (CLASSES_DEX_REGEX.matches(lower) && hdr.uncompressedSize in 112..(24L * 1024L * 1024L)) {
                        dexCount++
                        val dexBytes = runCatching { zf.getInputStream(hdr).use { it.readBytes() } }.getOrNull()
                        if (dexBytes != null) {
                            totalClassesSeen += scanDexBytes(dexBytes, codeFindings, endpoints, trackers)
                        }
                    }
                }
            }

            if (dexCount > 0 && totalClassesSeen in 1..25 && fileSize > 3L * 1024L * 1024L) {
                packerWarnings.add("Abnormally low class count ($totalClassesSeen classes in ${fileSize / (1024 * 1024)} MB APK) — likely packed/encrypted stub!")
            }

            val uniqueCalls = codeFindings.distinctBy { "${it.className}|${it.methodName}|${it.apiOrIndicator}" }
            val highRiskPerms = perms.filter { it in HIGH_RISK_PERMISSIONS }.sorted()

            val combos = mutableListOf<String>()
            if (("android.permission.RECEIVE_SMS" in perms || "android.permission.READ_SMS" in perms) && "android.permission.INTERNET" in perms) {
                combos.add("SMS Read/Receive + INTERNET (classic OTP-stealer pattern)")
            }
            if ("android.permission.BIND_ACCESSIBILITY_SERVICE" in perms && "android.permission.SYSTEM_ALERT_WINDOW" in perms) {
                combos.add("Accessibility Service + Draw Over Apps (screen-hijack / banking trojan pattern)")
            }
            if ("android.permission.REQUEST_INSTALL_PACKAGES" in perms && "android.permission.RECEIVE_BOOT_COMPLETED" in perms) {
                combos.add("Install Packages + Boot Persistence (dropper pattern)")
            }
            if ("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" in perms && "android.permission.INTERNET" in perms) {
                combos.add("Notification Listener + INTERNET (silent OTP/message exfiltration risk)")
            }

            var score = 0
            highRiskPerms.forEach { score += (HIGH_RISK_PERMISSIONS[it] ?: 0) / 2 }
            score += combos.size * 18
            if (sigSuspicious) score += 16
            if (isDebuggable) score += 12
            if (allowsCleartext) score += 6
            score += minOf(28, uniqueCalls.size * 6)
            score += minOf(22, hiddenPayloads.size * 14)
            score += minOf(18, packerWarnings.size * 10)
            endpoints.forEach { ep ->
                if (ep.contains("telegram.org/bot", true) || ep.contains("discord.com/api/webhooks", true)) score += 26
                else if (IPV4_URL_REGEX.matcher(ep).find() && ep.startsWith("http://")) score += 12
            }
            val finalScore = score.coerceIn(0, 100)
            val level = when {
                finalScore >= 70 -> RiskLevel.CRITICAL
                finalScore >= 45 -> RiskLevel.HIGH
                finalScore >= 20 -> RiskLevel.MODERATE
                else -> RiskLevel.LOW
            }

            ApkScanReport(
                filePath = apkFile.absolutePath,
                appName = appName,
                packageName = pkgName,
                versionName = versionName,
                sha256 = sha256,
                fileSizeBytes = fileSize,
                signatureSummary = sigSummary,
                signatureSuspicious = sigSuspicious,
                isDebuggable = isDebuggable,
                allowsCleartext = allowsCleartext,
                highRiskPermissions = highRiskPerms,
                permissionCombos = combos,
                suspiciousCodeCalls = uniqueCalls,
                extractedEndpoints = endpoints.toList(),
                trackerSdks = trackers.toList(),
                hiddenPayloads = hiddenPayloads,
                nativeLibs = nativeLibs,
                packerWarnings = packerWarnings,
                dexFileCount = dexCount,
                riskScore = finalScore,
                riskLevel = level
            )
        }

    suspend fun inspectArchive(context: Context, archiveFile: File, password: String? = null): ArchiveScanReport =
        withContext(Dispatchers.IO) {
            val sha256 = computeSha256(archiveFile)
            val unsafePaths = mutableListOf<String>()
            val zipBombs = mutableListOf<String>()
            val spoofed = mutableListOf<String>()
            val execEntries = mutableListOf<String>()
            val nestedApkReports = mutableListOf<ApkScanReport>()

            var entryCount = 0
            var totalUncompressed = 0L
            var encrypted = false

            runCatching {
                val zf = if (!password.isNullOrEmpty()) ZipFile(archiveFile, password.toCharArray()) else ZipFile(archiveFile)
                encrypted = zf.isEncrypted
                val headers: List<FileHeader> = zf.fileHeaders
                entryCount = headers.size

                for (hdr in headers) {
                    val name = hdr.fileName
                    val lower = name.lowercase(Locale.US)
                    if (name.contains("..") || name.startsWith("/") || name.startsWith("\\") || DRIVE_PREFIX_REGEX.containsMatchIn(name)) {
                        unsafePaths.add(name)
                    }
                    if (hdr.uncompressedSize > 0L) {
                        totalUncompressed += hdr.uncompressedSize
                        if (hdr.compressedSize > 0L && (hdr.uncompressedSize / hdr.compressedSize) > 100L) {
                            zipBombs.add("$name (compression ratio ${hdr.uncompressedSize / hdr.compressedSize}:1)")
                        }
                    }
                    if (!hdr.isDirectory) {
                        val isRiskyExt = lower.endsWith(".apk") || lower.endsWith(".dex") ||
                            lower.endsWith(".jar") || lower.endsWith(".so") ||
                            lower.endsWith(".sh") || lower.endsWith(".bat") ||
                            lower.endsWith(".exe") || lower.endsWith(".ps1") ||
                            lower.endsWith(".vbs")
                        if (isRiskyExt) execEntries.add(name)

                        if (!hdr.isEncrypted || !password.isNullOrEmpty()) {
                            val magic = runCatching {
                                zf.getInputStream(hdr).use { inp ->
                                    val b = ByteArray(8)
                                    val r = inp.read(b)
                                    if (r > 0) b.copyOf(r) else ByteArray(0)
                                }
                            }.getOrDefault(ByteArray(0))
                            detectMagicMismatch(name, magic)?.let { mismatch ->
                                spoofed.add("$name — $mismatch")
                            }

                            if (lower.endsWith(".apk") && nestedApkReports.size < 3 && hdr.uncompressedSize in 1..(120L * 1024L * 1024L)) {
                                val tmpApk = File(context.noBackupFilesDir, "vx_scan_${System.nanoTime()}.apk")
                                runCatching {
                                    zf.getInputStream(hdr).use { inp ->
                                        tmpApk.outputStream().use { out -> inp.copyTo(out, 64 * 1024) }
                                    }
                                    nestedApkReports.add(inspectApk(context, tmpApk, overrideLabel = File(name).nameWithoutExtension))
                                }
                                runCatching { tmpApk.delete() }
                            }
                        }
                    }
                }
                if (totalUncompressed > 8L * 1024L * 1024L * 1024L) {
                    zipBombs.add("Total uncompressed size exceeds 8 GB (${totalUncompressed / (1024 * 1024)} MB)")
                }
            }

            var score = 0
            score += unsafePaths.size * 30
            score += zipBombs.size * 25
            score += spoofed.size * 20
            score += execEntries.count { !it.lowercase(Locale.US).endsWith(".apk") } * 8
            nestedApkReports.maxOfOrNull { it.riskScore }?.let { score = maxOf(score, it) }
            val finalScore = score.coerceIn(0, 100)
            val level = when {
                finalScore >= 70 -> RiskLevel.CRITICAL
                finalScore >= 45 -> RiskLevel.HIGH
                finalScore >= 20 -> RiskLevel.MODERATE
                else -> RiskLevel.LOW
            }

            ArchiveScanReport(
                filePath = archiveFile.absolutePath,
                archiveName = archiveFile.name,
                sha256 = sha256,
                totalEntries = entryCount,
                totalUncompressedBytes = totalUncompressed,
                isEncrypted = encrypted,
                unsafePathEntries = unsafePaths,
                zipBombWarnings = zipBombs,
                spoofedFiles = spoofed,
                executableOrScriptEntries = execEntries,
                nestedApkReports = nestedApkReports,
                riskScore = finalScore,
                riskLevel = level
            )
        }

    fun saveReportToDownloads(reportText: String, baseFileName: String): Result<File> = runCatching {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "VaultX_Reports").apply { mkdirs() }
        val safe = baseFileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(50)
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val out = File(dir, "${safe}_scan_$ts.txt")
        out.writeText(reportText, Charsets.UTF_8)
        out
    }

    private fun scanDexBytes(
        dex: ByteArray,
        codeFindingsOut: MutableList<CodeFinding>,
        endpointsOut: MutableSet<String>,
        trackersOut: MutableSet<String>
    ): Int {
        if (dex.size < 112) return 0
        if (dex[0] != 'd'.code.toByte() || dex[1] != 'e'.code.toByte() || dex[2] != 'x'.code.toByte()) return 0

        val bb = ByteBuffer.wrap(dex).order(ByteOrder.LITTLE_ENDIAN)
        val stringIdsSize = bb.getInt(56)
        val stringIdsOff = bb.getInt(60)
        val typeIdsSize = bb.getInt(64)
        val typeIdsOff = bb.getInt(68)
        val methodIdsSize = bb.getInt(88)
        val methodIdsOff = bb.getInt(92)
        val classDefsSize = bb.getInt(96)
        val classDefsOff = bb.getInt(100)

        if (stringIdsSize <= 0 || stringIdsSize > 500_000 || stringIdsOff <= 0 || stringIdsOff >= dex.size) return 0

        val strings = Array(stringIdsSize) { "" }
        val suspiciousStringIdx = HashMap<Int, String>()

        for (i in 0 until stringIdsSize) {
            val posOff = stringIdsOff + i * 4
            if (posOff + 4 > dex.size) break
            val dataOff = bb.getInt(posOff)
            if (dataOff <= 0 || dataOff >= dex.size) continue
            val s = readDexString(dex, dataOff, maxChars = 220)
            strings[i] = s

            if (s.startsWith("L")) {
                val dot = s.removePrefix("L").replace('/', '.')
                TRACKER_SIGNATURES.forEach { (prefix, label) ->
                    if (dot.startsWith(prefix)) trackersOut.add(label)
                }
            }
            if (s.contains("http://") || s.contains("https://") || s.contains("telegram.org/bot") || s.contains("webhooks/")) {
                val tMat = TELEGRAM_BOT_REGEX.matcher(s)
                if (tMat.find()) {
                    val hit = tMat.group()
                    endpointsOut.add("$hit (Telegram Bot Exfiltration Hook)")
                    suspiciousStringIdx[i] = hit
                }
                val dMat = DISCORD_HOOK_REGEX.matcher(s)
                if (dMat.find()) {
                    val hit = dMat.group()
                    endpointsOut.add("$hit (Discord Webhook Exfiltration)")
                    suspiciousStringIdx[i] = hit
                }
                val ipMat = IPV4_URL_REGEX.matcher(s)
                if (ipMat.find()) {
                    val hit = ipMat.group()
                    if (BENIGN_URL_HOSTS.none { hit.contains(it, true) }) {
                        endpointsOut.add(hit)
                        suspiciousStringIdx[i] = hit
                    }
                } else {
                    val uMat = URL_REGEX.matcher(s)
                    if (uMat.find()) {
                        val hit = uMat.group()
                        if (hit.startsWith("http://") && BENIGN_URL_HOSTS.none { hit.contains(it, true) }) {
                            endpointsOut.add(hit)
                            suspiciousStringIdx[i] = hit
                        }
                    }
                }
            }
        }

        fun typeName(idx: Int): String {
            if (idx !in 0 until typeIdsSize || typeIdsOff + idx * 4 + 4 > dex.size) return ""
            val strIdx = bb.getInt(typeIdsOff + idx * 4)
            return if (strIdx in strings.indices) strings[strIdx] else ""
        }

        val dangerousMethodMap = HashMap<Int, Pair<String, String>>()
        for (mIdx in 0 until methodIdsSize) {
            val base = methodIdsOff + mIdx * 8
            if (base + 8 > dex.size) break
            val classIdx = bb.getShort(base).toInt() and 0xFFFF
            val nameIdx = bb.getInt(base + 4)
            val cls = typeName(classIdx)
            val mName = if (nameIdx in strings.indices) strings[nameIdx] else ""
            val sig = "$cls->$mName"
            for ((needle, cat, _) in DANGEROUS_API_MATCHES) {
                if (sig.contains(needle)) {
                    dangerousMethodMap[mIdx] = sig to cat
                    break
                }
            }
        }

        for (cIdx in 0 until classDefsSize) {
            val base = classDefsOff + cIdx * 32
            if (base + 32 > dex.size) break
            val classTypeIdx = bb.getInt(base)
            val className = typeName(classTypeIdx)
            if (isFrameworkClass(className)) continue

            val classDataOff = bb.getInt(base + 24)
            if (classDataOff <= 0 || classDataOff >= dex.size) continue

            val cursor = UlebCursor(dex, classDataOff)
            val staticFieldsSize = cursor.readUleb128()
            val instanceFieldsSize = cursor.readUleb128()
            val directMethodsSize = cursor.readUleb128()
            val virtualMethodsSize = cursor.readUleb128()

            repeat(staticFieldsSize + instanceFieldsSize) {
                cursor.readUleb128(); cursor.readUleb128()
            }

            fun processMethods(count: Int) {
                var methodIdxAcc = 0
                repeat(count) {
                    val diff = cursor.readUleb128()
                    cursor.readUleb128()
                    val codeOff = cursor.readUleb128()
                    methodIdxAcc += diff
                    if (codeOff <= 0 || codeOff + 16 >= dex.size) return@repeat

                    val mBase = methodIdsOff + methodIdxAcc * 8
                    val mName = if (mBase + 8 <= dex.size) {
                        val nIdx = bb.getInt(mBase + 4)
                        if (nIdx in strings.indices) strings[nIdx] else "method_$methodIdxAcc"
                    } else "method"

                    val insnsSizeUnits = bb.getInt(codeOff + 12)
                    val insnsStart = codeOff + 16
                    if (insnsSizeUnits <= 0 || insnsSizeUnits > 20_000 || insnsStart + insnsSizeUnits * 2 > dex.size) return@repeat

                    var off = 0
                    while (off < insnsSizeUnits && codeFindingsOut.size < 120) {
                        val bytePos = insnsStart + off * 2
                        val op = dex[bytePos].toInt() and 0xFF
                        when (op) {
                            0x6E, 0x6F, 0x70, 0x71, 0x72,
                            0x74, 0x75, 0x76, 0x77, 0x78 -> {
                                if (bytePos + 4 <= dex.size) {
                                    val refIdx = bb.getShort(bytePos + 2).toInt() and 0xFFFF
                                    dangerousMethodMap[refIdx]?.let { (sig, cat) ->
                                        codeFindingsOut.add(CodeFinding(className, mName, sig, cat))
                                    }
                                }
                                off += 3
                            }
                            0x1A -> {
                                if (bytePos + 4 <= dex.size) {
                                    val sIdx = bb.getShort(bytePos + 2).toInt() and 0xFFFF
                                    suspiciousStringIdx[sIdx]?.let { ep ->
                                        codeFindingsOut.add(CodeFinding(className, mName, ep, "Hardcoded Endpoint"))
                                    }
                                }
                                off += 2
                            }
                            0x1B -> {
                                if (bytePos + 6 <= dex.size) {
                                    val sIdx = bb.getInt(bytePos + 2)
                                    suspiciousStringIdx[sIdx]?.let { ep ->
                                        codeFindingsOut.add(CodeFinding(className, mName, ep, "Hardcoded Endpoint"))
                                    }
                                }
                                off += 3
                            }
                            else -> off += 1
                        }
                    }
                }
            }

            runCatching {
                processMethods(directMethodsSize)
                processMethods(virtualMethodsSize)
            }
        }
        return classDefsSize
    }

    private fun isFrameworkClass(desc: String): Boolean {
        return desc.startsWith("Landroid/") || desc.startsWith("Landroidx/") ||
            desc.startsWith("Lkotlin/") || desc.startsWith("Lkotlinx/") ||
            desc.startsWith("Ljava/") || desc.startsWith("Ljavax/") ||
            desc.startsWith("Lcom/google/android/material/") ||
            desc.startsWith("Lcom/google/gson/") ||
            desc.startsWith("Lokhttp3/") || desc.startsWith("Lretrofit2/") ||
            desc.startsWith("Lorg/apache/") || desc.startsWith("Lorg/jetbrains/")
    }

    private fun readDexString(dex: ByteArray, offset: Int, maxChars: Int): String {
        var pos = offset
        while (pos < dex.size) {
            val b = dex[pos++].toInt() and 0xFF
            if ((b and 0x80) == 0) break
        }
        val start = pos
        var len = 0
        while (pos < dex.size && dex[pos] != 0.toByte() && len < maxChars) {
            pos++; len++
        }
        return runCatching { String(dex, start, len, Charsets.UTF_8) }.getOrDefault("")
    }

    private fun parseAxmlPermissionsFallback(bytes: ByteArray, out: MutableSet<String>) {
        val ascii = String(bytes, Charsets.ISO_8859_1)
        val mat = PERM_FALLBACK_REGEX.matcher(ascii)
        while (mat.find()) out.add(mat.group())
    }

    private fun detectMagicMismatch(entryName: String, magic: ByteArray): String? {
        if (magic.size < 4) return null
        val ext = entryName.substringAfterLast('.', "").lowercase(Locale.US)
        val isDex = magic[0] == 'd'.code.toByte() && magic[1] == 'e'.code.toByte() && magic[2] == 'x'.code.toByte() && magic[3] == '\n'.code.toByte()
        val isElf = magic[0] == 0x7F.toByte() && magic[1] == 'E'.code.toByte() && magic[2] == 'L'.code.toByte() && magic[3] == 'F'.code.toByte()
        val isMzExe = magic[0] == 'M'.code.toByte() && magic[1] == 'Z'.code.toByte()
        val isZip = magic[0] == 'P'.code.toByte() && magic[1] == 'K'.code.toByte() && magic[2] == 0x03.toByte() && magic[3] == 0x04.toByte()
        val looksDoc = ext in setOf("jpg", "jpeg", "png", "webp", "gif", "pdf", "txt", "mp3", "mp4", "bin", "dat", "cfg", "json")
        return when {
            isDex && ext != "dex" -> "Disguised DEX bytecode (header: dex\\n)"
            isElf && ext != "so" && ext != "elf" -> "Disguised Linux/Android ELF native binary"
            isMzExe && ext != "exe" && ext != "dll" -> "Disguised Windows PE executable (MZ header)"
            isZip && looksDoc -> "Disguised ZIP/APK archive inside .$ext file"
            looksDoc && magic[0] == '#'.code.toByte() && magic[1] == '!'.code.toByte() -> "Disguised shell script (#! shebang)"
            else -> null
        }
    }

    private fun computeSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = fis.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private class UlebCursor(private val data: ByteArray, var pos: Int) {
        fun readUleb128(): Int {
            var result = 0
            var shift = 0
            while (pos < data.size && shift <= 28) {
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) break
                shift += 7
            }
            return result
        }
    }
}
