package com.windtree.app.player

import android.content.Context
import com.windtree.app.data.bilibili.BilibiliApiClient
import com.windtree.app.data.bilibili.BilibiliWbiSigner
import com.windtree.app.data.local.entity.BookItemEntity
import com.windtree.app.data.model.CacheStatus
import com.windtree.app.data.repository.LibraryRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class AudioCacheManager(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val bilibiliApiClient: BilibiliApiClient,
    private val libraryRepository: LibraryRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()

    private val cacheRoot: File
        get() = File(context.filesDir, "audio_cache").apply { mkdirs() }

    fun getTargetFile(bookId: String, itemId: String): File {
        val safeBook = bookId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val safeItem = itemId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        val dir = File(cacheRoot, safeBook).apply { mkdirs() }
        return File(dir, "$safeItem.m4a")
    }

    fun enqueueDownload(item: BookItemEntity) {
        if (_downloadProgress.value.containsKey(item.id)) return
        scope.launch {
            downloadItemBlocking(item)
        }
    }

    fun enqueueBatchDownload(items: List<BookItemEntity>) {
        scope.launch {
            for (item in items) {
                val existing = libraryRepository.getBookItem(item.id) ?: item
                val existingFile = existing.localAudioPath?.let { File(it) }
                if (existing.cacheStatus == CacheStatus.CACHED.name && existingFile?.exists() == true) {
                    continue
                }
                downloadItemBlocking(existing)
            }
        }
    }

    suspend fun ensureLocalAudioFile(item: BookItemEntity): File = withContext(Dispatchers.IO) {
        val existingPath = item.localAudioPath
        if (!existingPath.isNullOrBlank()) {
            val file = File(existingPath)
            if (file.exists() && file.length() > 1024L) {
                return@withContext file
            }
        }
        downloadItemBlocking(item)
            ?: throw IllegalStateException("音频下载失败，无法执行离线转写")
    }

    suspend fun downloadItemBlocking(item: BookItemEntity): File? = withContext(Dispatchers.IO) {
        val bvid = item.bvid ?: return@withContext null
        val cid = item.cid ?: return@withContext null

        val targetFile = getTargetFile(item.bookId, item.id)
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")

        libraryRepository.updateCacheStatus(item.id, null, CacheStatus.DOWNLOADING)
        _downloadProgress.update { it + (item.id to 0.01f) }

        return@withContext try {
            val stream = bilibiliApiClient.fetchAudioStreamUrl(bvid, cid)
            val urls = listOf(stream.primaryUrl) + stream.backupUrls
            var downloaded = false

            for (url in urls) {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", BilibiliWbiSigner.USER_AGENT)
                    .header("Referer", "https://www.bilibili.com/video/$bvid")
                    .build()

                val success = runCatching {
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use false
                        val body = resp.body ?: return@use false
                        val total = body.contentLength()
                        body.byteStream().use { input ->
                            FileOutputStream(tempFile).use { output ->
                                val buffer = ByteArray(16 * 1024)
                                var readTotal = 0L
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count == -1) break
                                    output.write(buffer, 0, count)
                                    readTotal += count
                                    if (total > 0L) {
                                        val progress = (readTotal.toFloat() / total.toFloat()).coerceIn(0.01f, 0.99f)
                                        _downloadProgress.update { it + (item.id to progress) }
                                    }
                                }
                                output.flush()
                            }
                        }
                        tempFile.length() > 1024L
                    }
                }.getOrDefault(false)

                if (success) {
                    downloaded = true
                    break
                }
            }

            if (downloaded) {
                if (targetFile.exists()) targetFile.delete()
                tempFile.renameTo(targetFile)
                libraryRepository.updateCacheStatus(item.id, targetFile.absolutePath, CacheStatus.CACHED)
                targetFile
            } else {
                tempFile.delete()
                libraryRepository.updateCacheStatus(item.id, null, CacheStatus.FAILED)
                null
            }
        } catch (_: Exception) {
            tempFile.delete()
            libraryRepository.updateCacheStatus(item.id, null, CacheStatus.FAILED)
            null
        } finally {
            _downloadProgress.update { it - item.id }
        }
    }

    suspend fun removeCache(item: BookItemEntity) = withContext(Dispatchers.IO) {
        item.localAudioPath?.let { runCatching { File(it).delete() } }
        libraryRepository.updateCacheStatus(item.id, null, CacheStatus.NONE)
    }
}
