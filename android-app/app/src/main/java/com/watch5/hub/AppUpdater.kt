package com.watch5.hub

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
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
                val faces = mutableListOf<WatchfaceAsset>()
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        val dlUrl = a.optString("browser_download_url", "")
                        val sz = a.optLong("size", 0L)
                        if (name.endsWith(".apk", ignoreCase = true) && apkUrl.isBlank()) {
                            apkName = name
                            apkUrl = dlUrl
                            apkSize = sz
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
                    htmlUrl = htmlUrl,
                    watchfaces = faces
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

    fun formatSizeKb(bytes: Long): String {
        if (bytes <= 0L) return "N/A"
        return if (bytes < 1024 * 1024) {
            String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
        } else {
            formatSizeMb(bytes)
        }
    }

    fun downloadWatchfaceBin(
        context: Context,
        face: WatchfaceAsset,
        saveToDownloads: Boolean,
        onDone: (savedLabel: String?, cachedFile: File?, error: String?) -> Unit
    ) {
        io.execute {
            try {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(dir, face.fileName)
                var currentUrl = face.downloadUrl
                var conn: HttpURLConnection? = null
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
                    conn = c
                    break
                }
                val active = conn ?: throw Exception("Quá nhiều chuyển hướng")
                if (active.responseCode !in 200..299) {
                    val code = active.responseCode
                    active.disconnect()
                    throw Exception("Tải thất bại (HTTP $code)")
                }
                active.inputStream.use { inp ->
                    FileOutputStream(outFile).use { out -> inp.copyTo(out) }
                }
                active.disconnect()

                if (!outFile.exists() || outFile.length() < 1024L) {
                    throw Exception("File .bin tải về không hợp lệ")
                }

                var label = "Đã tải ${face.fileName} (${formatSizeKb(outFile.length())})"
                if (saveToDownloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val resolver = context.contentResolver
                    // Xóa file trùng tên trước khi insert để tránh sinh "(1)"
                    val projection = arrayOf(MediaStore.MediaColumns._ID)
                    val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                    val selectionArgs = arrayOf(face.fileName, "%Watch5Faces%")
                    resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, projection, selection, selectionArgs, null)?.use { cursor ->
                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(0)
                            resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI.buildUpon().appendPath(id.toString()).build(), null, null)
                        }
                    }
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, face.fileName)
                        put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                        put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Watch5Faces")
                    }
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        resolver.openOutputStream(uri)?.use { out ->
                            outFile.inputStream().use { inp -> inp.copyTo(out) }
                        }
                        label = "Đã lưu vào Downloads/Watch5Faces/${face.fileName}"
                    }
                }
                main.post { onDone(label, outFile, null) }
            } catch (e: Exception) {
                main.post { onDone(null, null, e.message ?: "Lỗi tải file .bin") }
            }
        }
    }

    fun openWatchfaceFile(context: Context, binFile: File): String {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", binFile)
        val notifyPkgs = listOf("com.mc.xiaomi1", "com.mc.miband1")

        // 1. Try opening directly in Notify for Xiaomi via ACTION_VIEW or ACTION_SEND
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

            // Notify is installed but doesn't register a direct file intent -> open Notify directly (file already saved to Downloads/Watch5Faces!)
            val launch = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (launch != null) {
                context.startActivity(launch)
                return "Đã lưu vào Downloads/Watch5Faces & mở Notify for Xiaomi!"
            }
        }

        // 2. Fallback: generic chooser (Gadgetbridge, Files, etc.)
        return try {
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
