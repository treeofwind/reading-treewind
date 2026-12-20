package com.windtree.app.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.windtree.app.BuildConfig
import com.windtree.app.data.local.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

data class ReleaseInfo(
    val tagName: String,
    val versionName: String,
    val title: String,
    val changelog: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val htmlUrl: String
)

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data object UpToDate : UpdateState()
    data class Available(val release: ReleaseInfo) : UpdateState()
    data class Downloading(val release: ReleaseInfo, val progress: Float) : UpdateState()
    data class ReadyToInstall(val release: ReleaseInfo, val apkFile: File) : UpdateState()
    data class Error(val message: String) : UpdateState()
}

class AppUpdater(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    private val settingsRepository: SettingsRepository
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    companion object {
        const val DEFAULT_GITHUB_REPO = "treeofwind/reading-treewind"

        fun isNewerVersion(remote: String, current: String): Boolean {
            val rParts = normalizeVersionParts(remote)
            val cParts = normalizeVersionParts(current)
            val maxLen = maxOf(rParts.size, cParts.size)
            for (i in 0 until maxLen) {
                val r = rParts.getOrElse(i) { 0 }
                val c = cParts.getOrElse(i) { 0 }
                if (r != c) return r > c
            }
            return false
        }

        private fun normalizeVersionParts(raw: String): List<Int> {
            return raw.trim()
                .removePrefix("v")
                .removePrefix("V")
                .substringBefore('-')
                .split('.')
                .map { it.toIntOrNull() ?: 0 }
        }
    }

    suspend fun checkForUpdate(silent: Boolean = false): UpdateState = withContext(Dispatchers.IO) {
        if (!silent) {
            _state.value = UpdateState.Checking
        }

        val settings = settingsRepository.getSettings()
        val repo = settings.githubUpdateRepo.ifBlank { DEFAULT_GITHUB_REPO }.trim().trim('/')
        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"

        val reqBuilder = Request.Builder()
            .url(apiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "WindTree-Android/${BuildConfig.VERSION_NAME}")
        if (settings.githubToken.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${settings.githubToken}")
        }

        val result = runCatching {
            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code == 404) {
                    return@runCatching if (silent) UpdateState.Idle else UpdateState.UpToDate
                }
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("GitHub 检查更新失败 (HTTP ${resp.code})")
                }
                val root = json.parseToJsonElement(body).jsonObject
                val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val versionName = tagName.removePrefix("v").removePrefix("V")
                val releaseTitle = root["name"]?.jsonPrimitive?.contentOrNull?.ifBlank { tagName } ?: tagName
                val changelog = root["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()

                val assets = root["assets"]?.jsonArray.orEmpty()
                val apkAsset = assets
                    .map { it.jsonObject }
                    .firstOrNull {
                        it["name"]?.jsonPrimitive?.contentOrNull.orEmpty().endsWith(".apk", ignoreCase = true)
                    }

                val rawDownloadUrl = apkAsset?.get("browser_download_url")?.jsonPrimitive?.contentOrNull.orEmpty()
                val apkSize = apkAsset?.get("size")?.jsonPrimitive?.longOrNull ?: 0L

                if (versionName.isBlank() || !isNewerVersion(versionName, BuildConfig.VERSION_NAME)) {
                    return@runCatching if (silent) UpdateState.Idle else UpdateState.UpToDate
                }

                if (rawDownloadUrl.isBlank()) {
                    throw IllegalStateException("发现新版本 $tagName，但 Release 中尚未上传 APK 文件")
                }

                val proxy = settings.githubDownloadProxy.trim()
                val finalUrl = if (proxy.isNotBlank() && !rawDownloadUrl.startsWith(proxy)) {
                    val normalizedProxy = if (proxy.endsWith("/")) proxy else "$proxy/"
                    "$normalizedProxy$rawDownloadUrl"
                } else {
                    rawDownloadUrl
                }

                UpdateState.Available(
                    ReleaseInfo(
                        tagName = tagName,
                        versionName = versionName,
                        title = releaseTitle,
                        changelog = changelog.ifBlank { "常规功能优化与问题修复" },
                        apkDownloadUrl = finalUrl,
                        apkSizeBytes = apkSize,
                        htmlUrl = htmlUrl
                    )
                )
            }
        }.getOrElse { err ->
            if (silent) UpdateState.Idle else UpdateState.Error(err.message ?: "检查更新失败，请检查网络")
        }

        _state.value = result
        result
    }

    suspend fun downloadUpdate(release: ReleaseInfo) = withContext(Dispatchers.IO) {
        _state.value = UpdateState.Downloading(release, 0.01f)
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Clean old APK caches
        updatesDir.listFiles()?.forEach { runCatching { it.delete() } }

        val targetApk = File(updatesDir, "WindTree-${release.versionName}.apk")
        val tempApk = File(updatesDir, "WindTree-${release.versionName}.part")

        val settings = settingsRepository.getSettings()
        val reqBuilder = Request.Builder()
            .url(release.apkDownloadUrl)
            .header("User-Agent", "WindTree-Android/${BuildConfig.VERSION_NAME}")
        if (settings.githubToken.isNotBlank() && release.apkDownloadUrl.contains("github.com")) {
            reqBuilder.header("Authorization", "Bearer ${settings.githubToken}")
        }

        runCatching {
            okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("下载安装包失败 (HTTP ${resp.code})")
                }
                val body = resp.body ?: throw IllegalStateException("安装包内容为空")
                val total = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                body.byteStream().use { input ->
                    FileOutputStream(tempApk).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var readBytes = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            output.write(buf, 0, n)
                            readBytes += n
                            if (total > 0L) {
                                val pct = (readBytes.toFloat() / total.toFloat()).coerceIn(0.01f, 0.99f)
                                _state.value = UpdateState.Downloading(release, pct)
                            }
                        }
                        output.flush()
                    }
                }
            }
            if (tempApk.length() < 1024L) {
                throw IllegalStateException("下载的安装包不完整")
            }
            if (targetApk.exists()) targetApk.delete()
            tempApk.renameTo(targetApk)
            _state.value = UpdateState.ReadyToInstall(release, targetApk)
        }.onFailure { err ->
            runCatching { tempApk.delete() }
            _state.value = UpdateState.Error(err.message ?: "下载失败，可在设置中配置 GitHub 下载加速镜像后重试")
        }
    }

    fun installApk(apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return false
        }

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
        context.startActivity(intent)
        return true
    }

    fun dismiss() {
        _state.value = UpdateState.Idle
    }
}
