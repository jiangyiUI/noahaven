package dev.anilbeesetti.nextplayer.feature.books.reader.pdf

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object PdfModeDetector {
    private data class CacheKey(
        val modifiedAt: Long,
        val size: Long,
        val passwords: List<String?>,
    )
    private data class CacheEntry(
        val key: CacheKey,
        val scanned: Boolean,
        val password: String?,
    )

    @Volatile
    private var cache: MutableMap<String, CacheEntry> = mutableMapOf()

    data class Detection(val scanned: Boolean, val password: String?)

    suspend fun detect(context: Context, path: String, passwords: List<String?>): Detection =
        withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.exists()) return@withContext Detection(false, null)
            // 候选顺序固定为先尝试无密码，再尝试已保存密码；缓存必须保存实际成功的那个。
            val candidates = (listOf<String?>(null) + passwords).distinct()
            val key = CacheKey(file.lastModified(), file.length(), candidates)
            cache[path]?.takeIf { it.key == key }?.let {
                return@withContext Detection(it.scanned, it.password)
            }
            PdfReaderSession.initialize(context)
            var successfulPassword: String? = null
            var opened = false
            var scanned = false
            for (candidate in candidates) {
                try {
                    scanned = PdfReaderSession.open(file, candidate).use {
                        !it.info.hasUsableTextLayer
                    }
                    successfulPassword = candidate
                    opened = true
                    break
                } catch (error: Throwable) {
                    if (error is kotlinx.coroutines.CancellationException) throw error
                }
            }
            if (!opened) return@withContext Detection(false, null)
            synchronized(cache) {
                cache = cache.toMutableMap().apply {
                    put(path, CacheEntry(key, scanned, successfulPassword))
                }
            }
            Detection(scanned, successfulPassword)
        }
}
