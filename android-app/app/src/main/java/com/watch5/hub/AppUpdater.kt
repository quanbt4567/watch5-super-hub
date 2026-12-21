package com.watch5.hub

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

object AppUpdater {
    const val REPO_OWNER = "quanbt4567"
    const val REPO_NAME = "watch5-super-hub"
    private const val LATEST_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    @Volatile var autoCheckedThisSession: Boolean = false
    @Volatile var latestRelease: ReleaseInfo? = null
    @Volatile var isDownloading: Boolean = false
    @Volatile var pendingInstallFile: File? = null

    fun getCurrentVersionName(context: Context): String {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            info.versionName ?: "2.1.0"
        } catch (_: Exception) {
            "2.1.0"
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

    fun formatSizeMb(bytes: Long): String {
        if (bytes <= 0L) return "N/A"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    fun checkLatestRelease(
        context: Context,
        onResult: (release: ReleaseInfo?, hasUpdate: Boolean, error: String?) -> Unit
    ) {
        val currentVersion = getCurrentVersionName(context)
        io.execute {
            try {
                val conn = (URL(LATEST_API).openConnection() as HttpURLConnection).apply {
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
                conn.disconnect()

                val json = JSONObject(body)
                val tag = json.optString("tag_name", "")
                val title = json.optString("name", tag).ifBlank { tag }
                val notes = json.optString("body", "").trim()
                val htmlUrl = json.optString("html_url", "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest")
                val assets = json.optJSONArray("assets")

                var apkUrl = ""
                var apkName = ""
                var apkSize = 0L
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkName = name
                            apkUrl = a.optString("browser_download_url", "")
                            apkSize = a.optLong("size", 0L)
                            break
                        }
                    }
                }

                if (apkUrl.isBlank()) {
                    main.post { onResult(null, false, "Bản phát hành $tag chưa đính kèm file .apk") }
                    return@execute
                }

                val info = ReleaseInfo(
                    tagName = tag,
                    title = title,
                    notes = notes,
                    apkUrl = apkUrl,
                    apkName = apkName,
                    apkSizeBytes = apkSize,
                    htmlUrl = htmlUrl
                )
                latestRelease = info
                val hasUpdate = isNewerVersion(tag, currentVersion)
                WatchHubEngine.addLog("OTA check: local=v$currentVersion, remote=$tag (update=$hasUpdate)")
                main.post { onResult(info, hasUpdate, null) }
            } catch (e: Exception) {
                main.post { onResult(null, false, "Không thể kiểm tra cập nhật: ${e.message ?: "Mất mạng"}") }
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
            try {
                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                // Clean old cached APKs
                updatesDir.listFiles()?.forEach { runCatching { it.delete() } }
                val outFile = File(updatesDir, "Watch5SuperHub_${release.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk")

                var currentUrl = release.apkUrl
                var conn: HttpURLConnection? = null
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
                    conn = c
                    break
                }

                val activeConn = conn ?: throw Exception("Quá nhiều chuyển hướng khi tải APK")
                if (activeConn.responseCode !in 200..299) {
                    val code = activeConn.responseCode
                    activeConn.disconnect()
                    throw Exception("Tải APK thất bại (HTTP $code)")
                }

                val total = if (activeConn.contentLengthLong > 0) activeConn.contentLengthLong else release.apkSizeBytes
                var downloaded = 0L
                var lastReportMs = 0L

                activeConn.inputStream.use { input ->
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
                activeConn.disconnect()

                if (!outFile.exists() || outFile.length() < 100_000L) {
                    runCatching { outFile.delete() }
                    throw Exception("File APK tải về không hợp lệ")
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
            context.startActivity(intent)
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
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
}
