package com.jiuguan.sillytavern

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val apkUpdatedAtMillis: Long,
    val apkUpdatedAtDisplay: String,
    val isNewer: Boolean
)

object AppUpdater {
    private const val LATEST_RELEASE_API = "https://api.github.com/repos/tvhuy99-web/Huy123456/releases/latest"
    private const val USER_AGENT = "SillyTavern-Android-Updater/1.0"

    fun currentVersionName(context: Context): String {
        return try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: "0.0.0"
        } catch (_: Exception) {
            "0.0.0"
        }
    }

    private fun installedLastUpdateTime(context: Context): Long {
        return try {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        } catch (_: Exception) {
            0L
        }
    }

    private fun parseIsoUtcMillis(raw: String): Long {
        val text = raw.trim()
        if (text.isEmpty()) return 0L
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
        for (pattern in patterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = fmt.parse(text)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
            }
        }
        return 0L
    }

    private fun formatLocalTime(millis: Long): String {
        if (millis <= 0L) return ""
        return try {
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(millis))
        } catch (_: Exception) {
            ""
        }
    }

    suspend fun checkLatestRelease(context: Context): Result<AppReleaseInfo> = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 20000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            conn.disconnect()

            if (code == 404) {
                return@withContext Result.failure(
                    IllegalStateException("Chưa có phiên bản phát hành chính thức trên GitHub Releases.")
                )
            }
            if (code !in 200..299) {
                return@withContext Result.failure(
                    IllegalStateException("Không kiểm tra được bản cập nhật (HTTP $code).")
                )
            }

            val json = JSONObject(body)
            val tagName = json.optString("tag_name").trim()
            val title = json.optString("name").trim()
            val notes = json.optString("body").trim()
            val publishedAt = json.optString("published_at").trim()
            val assets = json.optJSONArray("assets")
            var apkName = ""
            var apkUrl = ""
            var apkSize = 0L
            var apkUpdatedAtRaw = ""

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkName = name
                        apkUrl = asset.optString("browser_download_url")
                        apkSize = asset.optLong("size", 0L)
                        apkUpdatedAtRaw = asset.optString("updated_at").trim()
                        break
                    }
                }
            }

            if (apkUrl.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("Bản phát hành $tagName chưa đính kèm tệp APK.")
                )
            }

            val current = currentVersionName(context)
            val installedAt = installedLastUpdateTime(context)
            val remoteUpdatedAt = parseIsoUtcMillis(apkUpdatedAtRaw.ifBlank { publishedAt })
            val remoteVersion = tagName.removePrefix("v").removePrefix("V").ifBlank { title }
            val newer = isRemoteNewer(current, remoteVersion, apkName, installedAt, remoteUpdatedAt)

            Result.success(
                AppReleaseInfo(
                    tagName = tagName.ifBlank { remoteVersion },
                    versionName = remoteVersion,
                    releaseNotes = notes,
                    apkName = apkName,
                    apkUrl = apkUrl,
                    apkSizeBytes = apkSize,
                    apkUpdatedAtMillis = remoteUpdatedAt,
                    apkUpdatedAtDisplay = formatLocalTime(remoteUpdatedAt),
                    isNewer = newer
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun normalizeVersion(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .removeSuffix("-debug")
            .removeSuffix("-release")
    }

    private fun parseSegments(version: String): List<Int> {
        return Regex("\\d+").findAll(normalizeVersion(version))
            .mapNotNull { it.value.toIntOrNull() }
            .toList()
    }

    private fun isRemoteNewer(
        currentRaw: String,
        remoteRaw: String,
        apkName: String,
        installedLastUpdateTime: Long,
        remoteUpdatedAtMillis: Long
    ): Boolean {
        val currentNorm = normalizeVersion(currentRaw)
        val remoteNorm = normalizeVersion(remoteRaw)
        if (currentNorm.equals(remoteNorm, ignoreCase = true)) {
            if (remoteUpdatedAtMillis > 0L && installedLastUpdateTime > 0L) {
                return remoteUpdatedAtMillis > installedLastUpdateTime + 60_000L
            }
            return false
        }
        val cParts = parseSegments(currentNorm)
        val rParts = parseSegments(remoteNorm)
        val maxLen = maxOf(cParts.size, rParts.size)
        for (i in 0 until maxLen) {
            val c = cParts.getOrElse(i) { 0 }
            val r = rParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return !apkName.contains(currentNorm, ignoreCase = true)
    }

    suspend fun downloadApk(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (percent: Int, downloadedBytes: Long, totalBytes: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { old ->
                if (old.isFile && old.name.endsWith(".apk")) old.delete()
            }
            val safeName = release.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "update.apk" }
            val outFile = File(updatesDir, safeName)

            val conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20000
                readTimeout = 30000
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                return@withContext Result.failure(
                    IllegalStateException("Tải bản cập nhật thất bại (HTTP $code).")
                )
            }

            val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
            var downloaded = 0L
            var lastReportedPercent = -1

            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        val percent = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else -1
                        if (percent != lastReportedPercent && (percent % 5 == 0 || percent == 100 || percent == -1)) {
                            lastReportedPercent = percent
                            onProgress(percent, downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            conn.disconnect()

            if (!outFile.exists() || outFile.length() < 1024L) {
                return@withContext Result.failure(
                    IllegalStateException("Tệp APK tải về không hợp lệ hoặc bị rỗng.")
                )
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(settingsIntent)
            return false
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
        return true
    }
}
