package com.litemail.app.data

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** 公开更新仓库里的最新版本信息。 */
data class UpdateInfo(
    val versionName: String,
    val notes: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
)

/** 更新包下载状态，供关于弹窗实时展示进度与安装入口。 */
sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    /** progress 为 0f..1f，-1f 表示总大小未知。 */
    data class Downloading(val progress: Float) : UpdateDownloadState
    data object Downloaded : UpdateDownloadState
    data class Failed(val message: String) : UpdateDownloadState
}

/**
 * 应用自更新：从公开的 GitHub Release 仓库读取最新版本并直接下载安装。
 */
object AppUpdater {
    const val RELEASES_REPO = "onllovtxy/A-LiteMail"
    const val REPO_URL = "https://github.com/$RELEASES_REPO"
    const val RELEASES_PAGE_URL = "$REPO_URL/releases"
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/$RELEASES_REPO/releases/latest"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _downloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val downloadState: StateFlow<UpdateDownloadState> = _downloadState.asStateFlow()

    @Volatile
    private var currentDownloadId: Long? = null

    /** 拉取最新 Release；网络失败或无 APK 附件时返回 null。 */
    fun fetchLatestRelease(): UpdateInfo? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "LiteMail-Android")
            }
            if (connection.responseCode !in 200..299) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            if (body.isBlank()) return null
            val json = JSONObject(body)
            val tag = json.optString("tag_name").trim().removePrefix("v")
            if (tag.isEmpty()) return null
            val notes = json.optString("body").trim()
            val assets = json.optJSONArray("assets") ?: return null
            var apkUrl: String? = null
            var apkSize = 0L
            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    // 优先用 API 附件地址下载（github.com 网页域名在部分网络不可达，API 域名更稳）
                    apkUrl = asset.optString("url").ifBlank {
                        asset.optString("browser_download_url")
                    }
                    apkSize = asset.optLong("size")
                    break
                }
            }
            val downloadUrl = apkUrl?.takeIf { it.isNotBlank() } ?: return null
            UpdateInfo(
                versionName = tag,
                notes = notes,
                apkUrl = downloadUrl,
                apkSizeBytes = apkSize,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    /** 语义化版本比较：latest 比 current 新时返回 true。 */
    fun isNewerVersion(latest: String, current: String): Boolean {
        fun parse(version: String): List<Int> =
            version.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore("-")
                .split(".")
                .map { it.toIntOrNull() ?: 0 }

        val latestParts = parse(latest)
        val currentParts = parse(current)
        val length = maxOf(latestParts.size, currentParts.size)
        for (index in 0 until length) {
            val left = latestParts.getOrElse(index) { 0 }
            val right = currentParts.getOrElse(index) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    /** 重置下载状态（检查到新版本或重新检查时调用）。 */
    fun resetDownloadState() {
        if (_downloadState.value !is UpdateDownloadState.Downloading) {
            _downloadState.value = UpdateDownloadState.Idle
        }
    }

    /** 用系统 DownloadManager 下载 APK，并持续轮询下载进度。 */
    fun download(context: Context, info: UpdateInfo) {
        val appContext = context.applicationContext
        val manager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        if (manager == null) {
            _downloadState.value = UpdateDownloadState.Failed("无法启动下载")
            Toast.makeText(appContext, "无法启动下载", Toast.LENGTH_SHORT).show()
            return
        }
        val fileName = "LiteMail-${info.versionName}.apk"
        runCatching {
            val existing = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                fileName,
            )
            if (existing.exists()) existing.delete()
        }

        val request = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle("LiteMail ${info.versionName}")
            .setDescription("正在下载更新")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setMimeType("application/vnd.android.package-archive")
            .addRequestHeader("Accept", "application/octet-stream")
            .addRequestHeader("User-Agent", "LiteMail-Android")
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)

        val downloadId = runCatching { manager.enqueue(request) }.getOrNull()
        if (downloadId == null) {
            _downloadState.value = UpdateDownloadState.Failed("下载失败")
            Toast.makeText(appContext, "下载失败", Toast.LENGTH_SHORT).show()
            return
        }
        currentDownloadId = downloadId
        _downloadState.value = UpdateDownloadState.Downloading(0f)

        // 没有「安装未知应用」权限时先引导开启
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !appContext.packageManager.canRequestPackageInstalls()
        ) {
            runCatching {
                appContext.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${appContext.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
        Toast.makeText(appContext, "开始下载…", Toast.LENGTH_SHORT).show()

        scope.launch { pollDownloadProgress(manager, downloadId) }
    }

    private suspend fun pollDownloadProgress(manager: DownloadManager, downloadId: Long) {
        var lastProgress = Float.NaN
        while (scope.isActive) {
            val cursor = runCatching {
                manager.query(DownloadManager.Query().setFilterById(downloadId))
            }.getOrNull()
            if (cursor != null) {
                cursor.use {
                    if (it.moveToFirst()) {
                        val statusIndex = it.getColumnIndex(DownloadManager.COLUMN_STATUS)
                        val status = if (statusIndex >= 0) it.getInt(statusIndex) else -1
                        when (status) {
                            DownloadManager.STATUS_SUCCESSFUL -> {
                                _downloadState.value = UpdateDownloadState.Downloaded
                                return
                            }
                            DownloadManager.STATUS_FAILED -> {
                                _downloadState.value = UpdateDownloadState.Failed("下载失败")
                                return
                            }
                            else -> {
                                val downloadedIndex =
                                    it.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                                val totalIndex =
                                    it.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                                val downloaded =
                                    if (downloadedIndex >= 0) it.getLong(downloadedIndex) else 0L
                                val total = if (totalIndex >= 0) it.getLong(totalIndex) else -1L
                                val progress = if (total > 0L) {
                                    (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    -1f
                                }
                                if (progress != lastProgress) {
                                    lastProgress = progress
                                    _downloadState.value = UpdateDownloadState.Downloading(progress)
                                }
                            }
                        }
                    }
                }
            }
            delay(300)
        }
    }

    /** 拉起系统安装器安装已下载的更新包。 */
    fun installDownloaded(context: Context) {
        val appContext = context.applicationContext
        val downloadId = currentDownloadId
        if (downloadId == null) {
            Toast.makeText(appContext, "安装包不存在", Toast.LENGTH_SHORT).show()
            return
        }
        val manager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
        val uri = runCatching { manager?.getUriForDownloadedFile(downloadId) }.getOrNull()
        if (uri == null) {
            Toast.makeText(appContext, "安装包不存在", Toast.LENGTH_SHORT).show()
            return
        }
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(installIntent) }.onFailure {
            Toast.makeText(appContext, "无法启动安装", Toast.LENGTH_SHORT).show()
        }
    }
}
