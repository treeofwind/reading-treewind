package com.windtree.app.asr

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class AudioChunk(
    val file: File,
    val offsetMs: Long,
    val durationMs: Long,
    val isTemporary: Boolean
)

/**
 * Splits large M4A/MP4 audio tracks into clean time-aligned M4A chunks using Android's native
 * MediaExtractor + MediaMuxer (no re-encoding, lossless & super fast) so Whisper APIs with 25MB
 * limits can seamlessly transcribe multi-hour audiobook episodes.
 */
object AudioChunkSplitter {

    private const val MAX_DIRECT_BYTES = 20L * 1024L * 1024L // 20 MB
    private const val CHUNK_DURATION_US = 10L * 60L * 1_000_000L // 10 minutes per chunk

    suspend fun prepareChunks(
        sourceFile: File,
        tempDir: File,
        fallbackDurationMs: Long,
        maxDirectBytes: Long = MAX_DIRECT_BYTES,
        chunkDurationMinutes: Long = 10L
    ): List<AudioChunk> = withContext(Dispatchers.IO) {
        if (sourceFile.length() <= maxDirectBytes) {
            val dur = readDurationMs(sourceFile).takeIf { it > 0L } ?: fallbackDurationMs
            return@withContext listOf(
                AudioChunk(
                    file = sourceFile,
                    offsetMs = 0L,
                    durationMs = dur,
                    isTemporary = false
                )
            )
        }

        tempDir.mkdirs()
        val extractor = MediaExtractor()
        val chunks = mutableListOf<AudioChunk>()

        try {
            extractor.setDataSource(sourceFile.absolutePath)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null

            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }

            if (audioTrackIndex == -1 || audioFormat == null) {
                return@withContext listOf(
                    AudioChunk(sourceFile, 0L, fallbackDurationMs, isTemporary = false)
                )
            }

            extractor.selectTrack(audioTrackIndex)
            val totalDurationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                fallbackDurationMs * 1000L
            }

            val maxInputSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(256 * 1024)
            } else {
                512 * 1024
            }
            val buffer = ByteBuffer.allocate(maxInputSize)
            val bufferInfo = MediaCodec.BufferInfo()

            var chunkIndex = 0
            var chunkStartUs = 0L

            val chunkDurationUs = chunkDurationMinutes.coerceAtLeast(1L) * 60L * 1_000_000L
            while (chunkStartUs < totalDurationUs || chunkIndex == 0) {
                val chunkEndUs = chunkStartUs + chunkDurationUs
                val outFile = File(tempDir, "chunk_${System.currentTimeMillis()}_$chunkIndex.m4a")
                val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                val muxerTrack = muxer.addTrack(audioFormat)
                muxer.start()

                extractor.seekTo(chunkStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                var firstSampleUs = -1L
                var lastSampleUs = chunkStartUs
                var writtenSamples = 0

                while (true) {
                    val sampleSize = extractor.readSampleData(buffer, 0)
                    if (sampleSize < 0) break
                    val sampleTimeUs = extractor.sampleTime
                    if (sampleTimeUs >= chunkEndUs && writtenSamples > 0) break

                    if (firstSampleUs < 0L) firstSampleUs = sampleTimeUs
                    lastSampleUs = sampleTimeUs

                    bufferInfo.offset = 0
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = (sampleTimeUs - firstSampleUs).coerceAtLeast(0L)
                    bufferInfo.flags = extractor.sampleFlags

                    muxer.writeSampleData(muxerTrack, buffer, bufferInfo)
                    writtenSamples++
                    extractor.advance()
                }

                runCatching { muxer.stop() }
                runCatching { muxer.release() }

                if (writtenSamples > 0 && outFile.length() > 1024L) {
                    val offsetMs = (firstSampleUs.coerceAtLeast(0L)) / 1000L
                    val durMs = ((lastSampleUs - firstSampleUs).coerceAtLeast(1000L)) / 1000L
                    chunks.add(
                        AudioChunk(
                            file = outFile,
                            offsetMs = offsetMs,
                            durationMs = durMs,
                            isTemporary = true
                        )
                    )
                } else {
                    outFile.delete()
                    break
                }

                chunkIndex++
                if (extractor.sampleTime < 0L || lastSampleUs + 1_000_000L >= totalDurationUs) {
                    break
                }
                chunkStartUs = lastSampleUs
            }
        } finally {
            runCatching { extractor.release() }
        }

        if (chunks.isEmpty()) {
            listOf(AudioChunk(sourceFile, 0L, fallbackDurationMs, isTemporary = false))
        } else {
            chunks
        }
    }

    private fun readDurationMs(file: File): Long {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    if (fmt.containsKey(MediaFormat.KEY_DURATION)) {
                        return fmt.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                }
            }
            0L
        } catch (_: Exception) {
            0L
        } finally {
            runCatching { extractor.release() }
        }
    }
}
