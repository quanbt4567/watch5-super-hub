package com.watch5.hub

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors

data class WatchfaceAsset(
    val fileName: String,
    val title: String,
    val subtitle: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val tagVersion: String,
    val modelId: String = "rw5a",
    val modelBadge: String = "Watch 5 Active • 320×385"
)

data class ApkCandidate(
    val name: String,
    val url: String,
    val sizeBytes: Long
)

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String,
    val watchfaces: List<WatchfaceAsset> = emptyList()
)

object AppUpdater {
    const val REPO_OWNER = "quanbt4567"
    const val REPO_NAME = "watch5-super-hub"
    private const val LATEST_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    private val io = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())

    @Volatile var autoCheckedThisSession: Boolean = false
    @Volatile var latestRelease: ReleaseInfo? = null
    @Volatile var isDownloading: Boolean = false
    @Volatile var pendingInstallFile: File? = null

    fun getCurrentVersionName(context: Context): String {
        return try {
            getInstalledPackageInfo(context)?.versionName ?: "2.6.8"
        } catch (_: Exception) {
            "2.6.8"
        }
    }

    fun getCurrentVersionCode(context: Context): Long {
        return try {
            val info = getInstalledPackageInfo(context) ?: return 0L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
            else @Suppress("DEPRECATION") info.versionCode.toLong()
        } catch (_: Exception) {
            0L
        }
    }

    private fun getInstalledPackageInfo(context: Context, flags: Long = 0L): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(flags)
            )
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, flags.toInt())
        }
    }

    fun isNewerVersion(remoteTag: String, currentVersion: String): Boolean {
        val cleanRemote = remoteTag.trim().removePrefix("v").removePrefix("V")
        val cleanLocal = currentVersion.trim().removePrefix("v").removePrefix("V")
        if (cleanRemote.isBlank()) return false

        val remoteCore = cleanRemote.substringBefore("-")
        val localCore = cleanLocal.substringBefore("-")
        val rParts = remoteCore.split(".").map { it.toIntOrNull() ?: 0 }
        val lParts = localCore.split(".").map { it.toIntOrNull() ?: 0 }
        val len = maxOf(rParts.size, lParts.size)

        for (i in 0 until len) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r != l) return r > l
        }

        // Same numeric version: stable release > pre-release suffix
        val remoteHasPre = cleanRemote.contains("-")
        val localHasPre = cleanLocal.contains("-")
        return !remoteHasPre && localHasPre
    }

    /**
     * Deterministically selects the best APK asset from a GitHub Release:
     * 1. Prefer explicitly named release APK (e.g. RedmiWatchHub-vX.Y.Z-release.apk or app-release.apk)
     * 2. Prefer RedmiWatchHub-*.apk (not debug)
     * 3. Fallback to any .apk asset
     */
    fun selectBestApkAsset(candidates: List<ApkCandidate>): ApkCandidate? {
        val valid = candidates.filter { it.name.endsWith(".apk", ignoreCase = true) && it.url.isNotBlank() }
        if (valid.isEmpty()) return null
        return valid.maxByOrNull { c ->
            val n = c.name.lowercase(Locale.US)
            var score = 0
            if (n.contains("release")) score += 40
            if (n.startsWith("redmiwatchhub")) score += 30
            if (n.contains("debug")) score -= 25
            if (n.contains("unsigned")) score -= 50
            score
        }
    }

    fun formatSizeMb(bytes: Long): String {
        if (bytes <= 0L) return "N/A"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    fun formatSizeKb(bytes: Long): String {
        if (bytes <= 0L) return "N/A"
        return if (bytes < 1024 * 1024) {
            String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        } else {
            formatSizeMb(bytes)
        }
    }

    /**
     * Validates a downloaded APK before invoking Android's PackageInstaller:
     * - Must parse as a valid Android package matching our applicationId
     * - Must have versionCode >= installed versionCode (prevents silent install rejection / infinite update loop)
     * - Must match the installed app's signing certificate SHA-256 (prevents cryptic "App not installed" conflict)
     * Returns null if valid, or a clear Vietnamese error message if invalid.
     */
    fun verifyDownloadedApk(context: Context, apkFile: File): String? {
        if (!apkFile.exists() || apkFile.length() < 100_000L) {
            return "File APK tải về bị lỗi hoặc không đầy đủ."
        }
        return try {
            val pm = context.packageManager
            val sigFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES.toLong()
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES.toLong()
            }
            val archiveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(sigFlag))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, sigFlag.toInt())
            } ?: return "Không thể đọc thông tin gói APK tải về (file hỏng)."

            if (archiveInfo.packageName != context.packageName) {
                return "Gói APK không khớp (${archiveInfo.packageName}), đã hủy cài đặt để an toàn."
            }

            val newCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) archiveInfo.longVersionCode
            else @Suppress("DEPRECATION") archiveInfo.versionCode.toLong()
            val curCode = getCurrentVersionCode(context)
            if (curCode > 0L && newCode < curCode) {
                return "Bản APK tải về (code $newCode) cũ hơn bản hiện tại (code $curCode)."
            }

            val installedInfo = getInstalledPackageInfo(context, sigFlag)
            val installedDigests = extractCertSha256(installedInfo)
            val archiveDigests = extractCertSha256(archiveInfo)
            if (installedDigests.isNotEmpty() && archiveDigests.isNotEmpty() &&
                installedDigests.intersect(archiveDigests).isEmpty()
            ) {
                return "Chữ ký APK trên GitHub không khớp với bản đang cài trên máy. Hãy tải APK mới cài sạch hoặc kiểm tra lại bản phát hành."
            }
            null
        } catch (e: Exception) {
            WatchHubEngine.addLog("Loi kiem tra APK: ${e.message}")
            null // Do not block install on unexpected ROM PackageManager quirks
        }
    }

    private fun extractCertSha256(info: PackageInfo?): Set<String> {
        if (info == null) return emptySet()
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo
            if (si == null) emptyArray()
            else if (si.hasMultipleSigners()) si.apkContentsSigners
            else si.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            info.signatures ?: emptyArray()
        }
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    fun checkLatestRelease(
        context: Context,
        onResult: (release: ReleaseInfo?, hasUpdate: Boolean, error: String?) -> Unit
    ) {
        val currentVersion = getCurrentVersionName(context)
        io.execute {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(LATEST_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Watch5SuperHub/$currentVersion")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val msg = if (code == 403) "GitHub API giới hạn tạm thời (403)" else "Lỗi máy chủ GitHub (HTTP $code)"
                    main.post { onResult(null, false, msg) }
                    return@execute
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "")
                val title = json.optString("name", tag).ifBlank { tag }
                val notes = json.optString("body", "").trim()
                val htmlUrl = json.optString("html_url", "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest")
                val assets: JSONArray? = json.optJSONArray("assets")

                val apkCandidates = mutableListOf<ApkCandidate>()
                val faces = mutableListOf<WatchfaceAsset>()
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        val dlUrl = a.optString("browser_download_url", "")
                        val sz = a.optLong("size", 0L)
                        if (name.endsWith(".apk", ignoreCase = true) && dlUrl.isNotBlank()) {
                            apkCandidates.add(ApkCandidate(name, dlUrl, sz))
                        } else if (name.endsWith(".bin", ignoreCase = true) && dlUrl.isNotBlank()) {
                            val meta = when {
                                name.contains("Watch3Active", true) ->
                                    listOf("CyberDragon V2 — Watch 3 Active", "Rồng 5 cấp • CAL/BAT/BPM • Thứ/Ngày VN • °C", "rw3a", "Watch 3 Active • 240×280")
                                name.contains("Watch6Active", true) ->
                                    listOf("CyberDragon V2 — Watch 6 Active", "Rồng 5 cấp • CAL/BAT/BPM • Thứ/Ngày VN • °C • SPO2/STEP/HR", "rw6a", "Watch 6 Active • 390×450")
                                name.contains("Watch5Lite", true) ->
                                    listOf("CyberDragon V2 — Watch 5 Lite", "Rồng 5 cấp • CAL/BAT/BPM • Thứ/Ngày VN • °C • SPO2/STEP/HR", "rw5l", "Watch 5 Lite • 410×502")
                                name.contains("ProMax", true) || name.contains("Watch5Active", true) || name.contains("_v2", true) ->
                                    listOf("CyberDragon V2 — Watch 5 Active", "Rồng 5 cấp • CAL/BAT/BPM • Thứ/Ngày VN • °C • SPO2/STEP/HR", "rw5a", "Watch 5 Active • 320×385")
                                name.contains("CyberDragonHub", true) ->
                                    listOf("CyberDragon V1 — Watch 5 Active (Gốc)", "Bố cục v1 cổ điển gọn nhẹ, đã kiểm chứng ổn định", "rw5a", "Watch 5 Active • 320×385")
                                else ->
                                    listOf(name.removeSuffix(".bin"), "Mặt đồng hồ tùy biến Gen2 cho dòng Redmi Watch Active", "all", "Redmi Watch")
                            }
                            faces.add(WatchfaceAsset(name, meta[0], meta[1], dlUrl, sz, tag, meta[2], meta[3]))
                        }
                    }
                }

                val bestApk = selectBestApkAsset(apkCandidates)
                if (bestApk == null) {
                    main.post { onResult(null, false, "Bản phát hành $tag chưa đính kèm file .apk") }
                    return@execute
                }

                val info = ReleaseInfo(
                    tagName = tag,
                    title = title,
                    notes = notes,
                    apkUrl = bestApk.url,
                    apkName = bestApk.name,
                    apkSizeBytes = bestApk.sizeBytes,
                    htmlUrl = htmlUrl,
                    watchfaces = faces
                )
                latestRelease = info
                val hasUpdate = isNewerVersion(tag, currentVersion)
                WatchHubEngine.addLog("OTA check: local=v$currentVersion, remote=$tag (apk=${bestApk.name}, update=$hasUpdate)")
                main.post { onResult(info, hasUpdate, null) }
            } catch (e: Exception) {
                main.post { onResult(null, false, "Không thể kiểm tra cập nhật: ${e.message ?: "Mất mạng"}") }
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun downloadApk(
        context: Context,
        release: ReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long, percent: Int) -> Unit,
        onDone: (file: File?, error: String?) -> Unit
    ) {
        if (isDownloading) {
            main.post { onDone(null, "Đang tải bản cập nhật...") }
            return
        }
        isDownloading = true
        io.execute {
            var activeConn: HttpURLConnection? = null
            try {
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                updatesDir.listFiles()?.forEach { runCatching { it.delete() } }
                val outFile = File(updatesDir, "RedmiWatchHub_${release.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk")

                var currentUrl = release.apkUrl
                var redirects = 0
                while (redirects < 6) {
                    val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        instanceFollowRedirects = true
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        setRequestProperty("User-Agent", "Watch5SuperHub-Updater")
                    }
                    val status = c.responseCode
                    if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                        status == HttpURLConnection.HTTP_MOVED_PERM ||
                        status == HttpURLConnection.HTTP_SEE_OTHER ||
                        status == 307 || status == 308
                    ) {
                        val loc = c.getHeaderField("Location")
                        c.disconnect()
                        if (loc.isNullOrBlank()) throw Exception("Redirect rỗng khi tải APK")
                        currentUrl = loc
                        redirects++
                        continue
                    }
                    activeConn = c
                    break
                }

                val conn = activeConn ?: throw Exception("Quá nhiều chuyển hướng khi tải APK")
                if (conn.responseCode !in 200..299) {
                    throw Exception("Tải APK thất bại (HTTP ${conn.responseCode})")
                }

                val total = if (conn.contentLengthLong > 0) conn.contentLengthLong else release.apkSizeBytes
                var downloaded = 0L
                var lastReportMs = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 100L) {
                                lastReportMs = now
                                val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else -1
                                val d = downloaded
                                main.post { onProgress(d, total, pct) }
                            }
                        }
                    }
                }

                val verifyErr = verifyDownloadedApk(context, outFile)
                if (verifyErr != null) {
                    runCatching { outFile.delete() }
                    throw Exception(verifyErr)
                }

                pendingInstallFile = outFile
                isDownloading = false
                main.post {
                    onProgress(downloaded, total.coerceAtLeast(downloaded), 100)
                    onDone(outFile, null)
                }
            } catch (e: Exception) {
                isDownloading = false
                main.post { onDone(null, e.message ?: "Lỗi tải file APK") }
            } finally {
                activeConn?.disconnect()
            }
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun shouldUseSessionInstaller(sdkInt: Int = Build.VERSION.SDK_INT): Boolean =
        sdkInt >= Build.VERSION_CODES.O

    fun describeInstallStatus(status: Int, rawMessage: String?): String = when (status) {
        PackageInstaller.STATUS_SUCCESS -> "Đã cài đặt cập nhật thành công!"
        PackageInstaller.STATUS_FAILURE_ABORTED -> "Bạn đã hủy cài đặt bản cập nhật."
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Xung đột chữ ký hoặc gói ứng dụng với bản đang cài."
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Bộ nhớ điện thoại không đủ dung lượng để cài bản cập nhật."
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "Gói APK không tương thích với phiên bản Android hiện tại."
        PackageInstaller.STATUS_FAILURE_INVALID -> "File APK cập nhật không hợp lệ hoặc bị hỏng."
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Hệ thống đã chặn cài đặt — hãy kiểm tra quyền cài ứng dụng không xác định."
        else -> {
            val detail = rawMessage?.trim().orEmpty()
            if (detail.isNotBlank()) "Cài đặt thất bại: $detail" else "Cài đặt thất bại (mã $status)."
        }
    }

    /**
     * Cài đặt APK bằng Session-based PackageInstaller (chuẩn Android 8-15, đặt PACKAGE_SOURCE_STORE
     * trên Android 13+ giúp giữ quyền ổn định hơn & tránh kiểu cài legacy ACTION_VIEW).
     * Tự động fallback sang ACTION_VIEW nếu ROM hãng nào lỗi session.
     */
    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || apkFile.length() < 100_000L) {
            WatchHubEngine.addLog("File APK khong ton tai khi cai dat.")
            return false
        }
        val appCtx = context.applicationContext
        if (!shouldUseSessionInstaller()) {
            return launchLegacyApkInstaller(appCtx, apkFile)
        }
        pendingInstallFile = null
        io.execute {
            var sessionId = -1
            var session: PackageInstaller.Session? = null
            try {
                val installer = appCtx.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(appCtx.packageName)
                    setSize(apkFile.length())
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE)
                    }
                }
                sessionId = installer.createSession(params)
                val activeSession = installer.openSession(sessionId)
                session = activeSession
                activeSession.openWrite("base.apk", 0, apkFile.length()).use { out ->
                    apkFile.inputStream().use { inp -> inp.copyTo(out) }
                    activeSession.fsync(out)
                }
                val callbackIntent = Intent(appCtx, ApkInstallResultReceiver::class.java)
                val piFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pendingIntent = PendingIntent.getBroadcast(
                    appCtx,
                    sessionId,
                    callbackIntent,
                    piFlags
                )
                activeSession.commit(pendingIntent.intentSender)
                activeSession.close()
                session = null
                WatchHubEngine.addLog("Da gui phien OTA PackageInstaller.Session (#$sessionId)")
            } catch (e: Exception) {
                WatchHubEngine.addLog("Session installer fallback ACTION_VIEW: ${e.message}")
                runCatching { session?.abandon() }
                if (sessionId >= 0) {
                    runCatching { appCtx.packageManager.packageInstaller.abandonSession(sessionId) }
                }
                main.post { launchLegacyApkInstaller(appCtx, apkFile) }
            } finally {
                runCatching { session?.close() }
            }
        }
        return true
    }

    private fun launchLegacyApkInstaller(context: Context, apkFile: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            pendingInstallFile = null
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            WatchHubEngine.addLog("Loi mo trinh cai APK: ${e.message}")
            false
        }
    }

    fun downloadWatchfaceBin(
        context: Context,
        face: WatchfaceAsset,
        saveToDownloads: Boolean,
        onDone: (savedLabel: String?, cachedFile: File?, error: String?) -> Unit
    ) {
        io.execute {
            var active: HttpURLConnection? = null
            try {
                val dir = File(context.cacheDir, "watchfaces").apply { mkdirs() }
                val safeName = face.fileName.replace(Regex("[^A-Za-z0-9_.-]"), "_")
                val outFile = File(dir, safeName)
                var currentUrl = face.downloadUrl
                var redirects = 0
                while (redirects < 6) {
                    val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        instanceFollowRedirects = true
                        connectTimeout = 12_000
                        readTimeout = 20_000
                        setRequestProperty("User-Agent", "Watch5SuperHub-Faces")
                    }
                    val status = c.responseCode
                    if (status == HttpURLConnection.HTTP_MOVED_TEMP || status == HttpURLConnection.HTTP_MOVED_PERM ||
                        status == HttpURLConnection.HTTP_SEE_OTHER || status == 307 || status == 308
                    ) {
                        val loc = c.getHeaderField("Location")
                        c.disconnect()
                        if (loc.isNullOrBlank()) throw Exception("Redirect rỗng")
                        currentUrl = loc
                        redirects++
                        continue
                    }
                    active = c
                    break
                }
                val conn = active ?: throw Exception("Quá nhiều chuyển hướng")
                if (conn.responseCode !in 200..299) {
                    throw Exception("Tải thất bại (HTTP ${conn.responseCode})")
                }
                conn.inputStream.use { inp ->
                    FileOutputStream(outFile).use { out -> inp.copyTo(out) }
                }

                if (!outFile.exists() || outFile.length() < 1024L) {
                    throw Exception("File .bin tải về không hợp lệ")
                }

                var label = "Đã tải $safeName (${formatSizeKb(outFile.length())})"
                if (saveToDownloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    val projection = arrayOf(MediaStore.MediaColumns._ID)
                    val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                    val selectionArgs = arrayOf(safeName, "%Watch5Faces%")
                    resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, selectionArgs, null)?.use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(0)
                            resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI.buildUpon().appendPath(id.toString()).build(), null, null)
                        }
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                        put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Watch5Faces")
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        resolver.openOutputStream(uri)?.use { out ->
                            outFile.inputStream().use { inp -> inp.copyTo(out) }
                        }
                        label = "Đã lưu vào Downloads/Watch5Faces/$safeName"
                    }
                }
                main.post { onDone(label, outFile, null) }
            } catch (e: Exception) {
                main.post { onDone(null, null, e.message ?: "Lỗi tải file .bin") }
            } finally {
                active?.disconnect()
            }
        }
    }

    fun openWatchfaceFile(context: Context, binFile: File): String {
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", binFile)
            val notifyPkgs = listOf("com.mc.xiaomi1", "com.mc.miband1")

            for (pkg in notifyPkgs) {
                val installed = try {
                    context.packageManager.getPackageInfo(pkg, 0)
                    true
                } catch (_: Exception) { false }
                if (!installed) continue

                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                    setPackage(pkg)
                    setDataAndType(uri, "application/octet-stream")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (viewIntent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(viewIntent)
                    return "Đang mở thẳng trong Notify for Xiaomi..."
                }

                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    setPackage(pkg)
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (sendIntent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(sendIntent)
                    return "Đang chuyển thẳng file sang Notify for Xiaomi..."
                }

                val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (launch != null) {
                    context.startActivity(launch)
                    return "Đã lưu vào Downloads/Watch5Faces & mở Notify for Xiaomi!"
                }
            }

            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/octet-stream")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(viewIntent, "Mở bằng Notify for Xiaomi hoặc Gadgetbridge").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            "Đang mở trình chọn ứng dụng nạp mặt đồng hồ..."
        } catch (e: Exception) {
            WatchHubEngine.addLog("Loi mo file .bin: ${e.message}")
            "Lỗi mở file .bin: ${e.message}"
        }
    }
}
