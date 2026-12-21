package dev.anilbeesetti.nextplayer.feature.player.ai

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.CoroutineContext

internal data class AiDecodedBlock(
    val startMs: Long,
    val endMs: Long,
    val samples: FloatArray,
)

internal object AiAudioDecoder {

    private const val TIMEOUT_US = 10_000L

    fun resolveIdentity(path: String, fallbackDurationMs: Long): AiAudioIdentity {
        val file = File(path)
        if (!file.isFile || !file.canRead()) {
            throw AiLyricsException("无法读取音频原文件；请使用本地存储中的真实文件")
        }
        val duration = fallbackDurationMs.takeIf { it > 0L }
            ?: readDurationMs(path).takeIf { it > 0L }
            ?: 0L
        return AiAudioIdentity(
            path = file.absolutePath,
            fileSize = file.length(),
            modifiedAt = file.lastModified(),
            durationMs = duration,
        )
    }

    fun readDurationMs(path: String): Long = runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: 0L
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrDefault(0L)

    fun decodeBlock(
        path: String,
        requestedStartMs: Long,
        requestedEndMs: Long,
        gain: Float = AI_LYRICS_INPUT_GAIN,
        coroutineContext: CoroutineContext,
    ): AiDecodedBlock {
        if (requestedEndMs <= requestedStartMs) {
            return AiDecodedBlock(requestedStartMs, requestedStartMs, FloatArray(0))
        }
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(path)
            val trackIndex = selectAudioTrack(extractor)
            if (trackIndex < 0) throw AiLyricsException("文件中没有可解码的音轨")
            extractor.selectTrack(trackIndex)
            val trackFormat = extractor.getTrackFormat(trackIndex)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME)
                ?: throw AiLyricsException("无法识别音频格式")
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            if (requestedStartMs > 0L) {
                extractor.seekTo(requestedStartMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val output = ByteArrayOutputStream(256 * 1024)
            var sampleRate = 0
            var channelCount = 0
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var firstPtsUs: Long? = null
            var sourceFrames = 0L
            var inputEos = false
            var outputEos = false
            var lastProgressNanos = System.nanoTime()

            val info = MediaCodec.BufferInfo()
            while (!outputEos) {
                coroutineContext.ensureActive()
                var madeProgress = false

                if (!inputEos) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        if (inputBuffer != null) {
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleTimeUs > requestedEndMs * 1000L) {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputEos = true
                            } else {
                                val sampleSize = extractor.readSampleData(inputBuffer, 0)
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(
                                        inputIndex,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                    )
                                    inputEos = true
                                } else {
                                    // AAC 等编码的首包 PTS 可能是负数（编码器延迟），不能当作 EOF；
                                    // 否则从 0 秒开始的第一个分块会完全解码不出音频。统一钳到 0。
                                    codec.queueInputBuffer(
                                        inputIndex,
                                        0,
                                        sampleSize,
                                        sampleTimeUs.coerceAtLeast(0L),
                                        0,
                                    )
                                    extractor.advance()
                                }
                            }
                            madeProgress = true
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(info, TIMEOUT_US)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val format = codec.outputFormat
                        val newRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        val newChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        val newEncoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                        if (sampleRate != 0 &&
                            (newRate != sampleRate || newChannels != channelCount ||
                                newEncoding != encoding)
                        ) {
                            throw AiLyricsException("音频参数在解码过程中发生变化，暂不支持")
                        }
                        sampleRate = newRate
                        channelCount = newChannels
                        encoding = newEncoding
                        if (sampleRate <= 0 || channelCount <= 0) {
                            throw AiLyricsException("音频解码格式无效")
                        }
                        if (encoding != AudioFormat.ENCODING_PCM_16BIT &&
                            encoding != AudioFormat.ENCODING_PCM_FLOAT
                        ) {
                            throw AiLyricsException("暂不支持该音频的 PCM 编码：$encoding")
                        }
                        madeProgress = true
                    }

                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                    else -> if (outputIndex >= 0) {
                        try {
                            if (info.size > 0 && sampleRate > 0) {
                                val ptsUs = info.presentationTimeUs
                                val bufferDurationUs = if (encoding ==
                                    AudioFormat.ENCODING_PCM_FLOAT
                                ) {
                                    val frames = info.size / 4 / channelCount
                                    frames * 1_000_000L / sampleRate
                                } else {
                                    val frames = info.size / 2 / channelCount
                                    frames * 1_000_000L / sampleRate
                                }
                                val requestedStartUs = requestedStartMs * 1000L
                                val requestedEndUs = requestedEndMs * 1000L
                                val bufferEndUs = ptsUs + bufferDurationUs
                                val overlapStartUs = maxOf(ptsUs, requestedStartUs)
                                val overlapEndUs = minOf(bufferEndUs, requestedEndUs)
                                if (overlapStartUs < overlapEndUs) {
                                    val buffer = codec.getOutputBuffer(outputIndex)
                                    if (buffer != null) {
                                        val mono = downmix(
                                            buffer = buffer,
                                            offset = info.offset,
                                            size = info.size,
                                            channels = channelCount,
                                            encoding = encoding,
                                        )
                                        val startFrame = ((overlapStartUs - ptsUs) * sampleRate /
                                            1_000_000L).coerceIn(0L, mono.size / 2L)
                                        val endFrame = ((overlapEndUs - ptsUs) * sampleRate /
                                            1_000_000L).coerceIn(startFrame, mono.size / 2L)
                                        val startByte = (startFrame * 2L).toInt()
                                        val endByte = (endFrame * 2L).toInt()
                                        if (endByte > startByte) {
                                            if (firstPtsUs == null) {
                                                firstPtsUs = ptsUs + startFrame * 1_000_000L /
                                                    sampleRate
                                            }
                                            output.write(mono, startByte, endByte - startByte)
                                            sourceFrames += (endFrame - startFrame)
                                        }
                                    }
                                }
                            }
                            outputEos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            madeProgress = true
                        } finally {
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }

                if (madeProgress) {
                    lastProgressNanos = System.nanoTime()
                } else if (System.nanoTime() - lastProgressNanos > 45_000_000_000L) {
                    throw AiLyricsException("音频解码长时间无进展，请重试")
                }
            }

            val pcm = output.toByteArray()
            val startMs = ((firstPtsUs ?: requestedStartMs * 1000L) / 1000L)
                .coerceAtLeast(0L)
            if (pcm.isEmpty()) {
                return AiDecodedBlock(startMs, requestedEndMs, FloatArray(0))
            }
            val samples = resampleTo16k(pcm, sampleRate, gain)
            val sourceDurationMs = sourceFrames * 1000L / sampleRate
            if (kotlin.math.abs(startMs - requestedStartMs) > 250L ||
                kotlin.math.abs(sourceDurationMs - (requestedEndMs - requestedStartMs)) > 500L
            ) {
                android.util.Log.w(
                    "NoaAiLyrics",
                    "decode block mismatch: requested=$requestedStartMs-$requestedEndMs " +
                        "actualStart=$startMs actualDuration=$sourceDurationMs",
                )
            }
            return AiDecodedBlock(
                startMs = startMs,
                endMs = startMs + sourceDurationMs,
                samples = samples,
            )
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: AiLyricsException) {
            throw error
        } catch (error: Throwable) {
            throw AiLyricsException("无法解码音频：${error.message ?: error.javaClass.simpleName}", error)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun selectAudioTrack(extractor: MediaExtractor): Int {
        for (index in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)
            if (mime?.startsWith("audio/") == true) return index
        }
        return -1
    }

    private fun downmix(
        buffer: ByteBuffer,
        offset: Int,
        size: Int,
        channels: Int,
        encoding: Int,
    ): ByteArray {
        val duplicate = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        duplicate.position(offset)
        duplicate.limit(offset + size)
        val output = ByteArrayOutputStream(size / channels + 16)
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val floatBuffer = duplicate.asFloatBuffer()
            val frames = floatBuffer.remaining() / channels
            val mono = ByteArray(frames * 2)
            var target = 0
            for (frame in 0 until frames) {
                var sum = 0f
                for (channel in 0 until channels) {
                    sum += floatBuffer.get(frame * channels + channel)
                }
                val sample = (sum / channels).coerceIn(-1f, 1f)
                val value = (sample * Short.MAX_VALUE).toInt().toShort()
                mono[target++] = (value.toInt() and 0xFF).toByte()
                mono[target++] = (value.toInt() ushr 8 and 0xFF).toByte()
            }
            output.write(mono)
        } else {
            val shortBuffer = duplicate.asShortBuffer()
            val frames = shortBuffer.remaining() / channels
            val mono = ByteArray(frames * 2)
            var target = 0
            for (frame in 0 until frames) {
                var sum = 0L
                for (channel in 0 until channels) {
                    sum += shortBuffer.get(frame * channels + channel)
                }
                val value = (sum / channels).toInt().toShort()
                mono[target++] = (value.toInt() and 0xFF).toByte()
                mono[target++] = (value.toInt() ushr 8 and 0xFF).toByte()
            }
            output.write(mono)
        }
        return output.toByteArray()
    }

    private fun resampleTo16k(pcm: ByteArray, sourceRate: Int, gain: Float): FloatArray {
        val sourceFrames = pcm.size / 2
        if (sourceFrames == 0) return FloatArray(0)
        val samples = FloatArray(sourceFrames)
        for (index in 0 until sourceFrames) {
            val low = pcm[index * 2].toInt() and 0xFF
            val high = pcm[index * 2 + 1].toInt()
            val raw = ((high shl 8) or low).toShort().toInt()
            samples[index] = raw / 32768f
        }
        if (sourceRate == AI_LYRICS_SAMPLE_RATE) {
            for (index in samples.indices) {
                samples[index] = (samples[index] * gain).coerceIn(-1f, 1f)
            }
            return samples
        }
        val targetFrames = (sourceFrames.toDouble() * AI_LYRICS_SAMPLE_RATE / sourceRate)
            .roundToInt()
        val result = FloatArray(targetFrames)
        val step = sourceRate.toDouble() / AI_LYRICS_SAMPLE_RATE
        for (index in 0 until targetFrames) {
            val position = index * step
            val base = position.toInt().coerceIn(0, sourceFrames - 1)
            val next = (base + 1).coerceAtMost(sourceFrames - 1)
            val fraction = (position - base).toFloat()
            val mixed = samples[base] + (samples[next] - samples[base]) * fraction
            result[index] = (mixed * gain).coerceIn(-1f, 1f)
        }
        return result
    }
}
