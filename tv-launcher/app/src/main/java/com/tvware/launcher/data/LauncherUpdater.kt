package com.tvware.launcher.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val RELEASES_URL = "https://api.github.com/repos/tehrelt/tv-ware/releases?per_page=10"
private const val TAG_PREFIX = "launcher-v"
private const val APK_ASSET = "tv-launcher.apk"

@Immutable
data class UpdateInfo(val versionName: String, val downloadUrl: String)

internal fun versionSuffix(value: String?): Int? =
    value?.trim()?.substringAfterLast('.')?.toIntOrNull()

internal fun selectUpdate(currentVersion: String, releasesJson: String): UpdateInfo? {
    val current = versionSuffix(currentVersion) ?: return null
    return runCatching {
        val releases = JSONArray(releasesJson)
        var bestSuffix = current
        var best: UpdateInfo? = null
        for (index in 0 until releases.length()) {
            val release = releases.optJSONObject(index) ?: continue
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
            val tag = release.optString("tag_name")
            if (!tag.startsWith(TAG_PREFIX)) continue
            val suffix = versionSuffix(tag) ?: continue
            if (suffix <= bestSuffix) continue
            val asset = release.optJSONArray("assets")?.let { assets ->
                (0 until assets.length())
                    .mapNotNull { assets.optJSONObject(it) }
                    .firstOrNull { it.optString("name") == APK_ASSET }
            } ?: continue
            val url = asset.optString("browser_download_url")
            if (!url.startsWith("https://")) continue
            bestSuffix = suffix
            best = UpdateInfo(tag.removePrefix(TAG_PREFIX), url)
        }
        best
    }.getOrNull()
}

class LauncherUpdater(context: Context) {

    private val appContext = context.applicationContext

    fun installedVersionName(): String = runCatching {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
    }.getOrNull().orEmpty()

    suspend fun checkForUpdate(): UpdateInfo? = withContext(Dispatchers.IO) {
        val connection = open(RELEASES_URL).apply {
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("GitHub API returned ${connection.responseCode}")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            selectUpdate(installedVersionName(), body)
        } finally {
            connection.disconnect()
        }
    }

    suspend fun downloadUpdate(
        info: UpdateInfo,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val dir = cacheDir(appContext).apply { mkdirs() }
        val target = File(dir, APK_ASSET)
        val part = File(dir, "$APK_ASSET.part")
        target.delete()
        part.delete()
        try {
            val connection = open(info.downloadUrl)
            try {
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("APK download returned ${connection.responseCode}")
                }
                val total = connection.contentLengthLong
                connection.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        var lastPercent = -1
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (total > 0) {
                                val percent = (downloaded * 100 / total).toInt().coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    lastPercent = percent
                                    onProgress(percent)
                                }
                            }
                        }
                        if (downloaded == 0L) throw IOException("Downloaded empty APK")
                        if (total > 0 && downloaded < total) throw IOException("Incomplete APK download")
                    }
                }
            } finally {
                connection.disconnect()
            }
            if (!part.renameTo(target)) throw IOException("Cannot move downloaded APK")
            target
        } catch (e: IOException) {
            part.delete()
            throw e
        }
    }

    fun canInstall(): Boolean = appContext.packageManager.canRequestPackageInstalls()

    fun install(file: File): Boolean {
        if (!canInstall()) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(
                appContext,
                "${appContext.packageName}.fileprovider",
                file,
            )
            appContext.startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        }.isSuccess
    }

    fun openInstallPermissionSettings(): Boolean = runCatching {
        appContext.startActivity(
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.fromParts("package", appContext.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "tv-launcher")
        }

    companion object {
        fun cacheDir(context: Context): File = File(context.cacheDir, "updates")
    }
}
