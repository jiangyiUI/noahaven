package dev.anilbeesetti.nextplayer.feature.books.data

import android.content.Context
import dev.anilbeesetti.nextplayer.feature.books.format.ChapterSplitter
import java.io.File
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single

/**
 * 每本书「重新分章」后记住的目录覆盖。
 * 存在 filesDir 下（而非 cacheDir），杀进程/重开 App 都保留；
 * 只有用户再次执行重新分章时才会被覆盖。
 */
@Single
class ChapterOverrideStore(private val context: Context) {

    @Serializable
    internal data class StoredRange(val title: String, val start: Int, val end: Int)

    /** 新格式：带上目录生成时的正文长度，正文变了（如清理了零宽字符）就作废重算，避免章节错位。 */
    @Serializable
    internal data class StoredOverride(val textLength: Int, val ranges: List<StoredRange>)

    private val json = Json { ignoreUnknownKeys = true }

    private fun fileFor(path: String): File =
        File(dir(), "${BookHashes.sha1(path)}.json").also { it.parentFile?.mkdirs() }

    private fun dir(): File = File(context.filesDir, "books/chapter_overrides").apply { mkdirs() }

    /**
     * 读取某本书记住的目录覆盖。[textLength] 是当前加载的正文长度：
     * 新格式存了生成时的长度，不一致就丢弃（正文已变，旧偏移会错位）；
     * 旧格式（纯数组、无长度）只在覆盖区间与当前正文长度吻合时沿用，否则也丢弃重算。
     */
    fun load(path: String, textLength: Int): List<ChapterSplitter.Range>? {
        val file = fileFor(path)
        if (!file.exists()) return null
        val raw = runCatching { file.readText() }.getOrNull() ?: return null

        runCatching { json.decodeFromString<StoredOverride>(raw) }.getOrNull()?.let { stored ->
            return if (stored.textLength == textLength) {
                stored.ranges.map { ChapterSplitter.Range(it.title, it.start, it.end) }
            } else {
                null
            }
        }
        // 兼容升级前的旧格式
        val legacy = runCatching { json.decodeFromString<List<StoredRange>>(raw) }.getOrNull() ?: return null
        val coherent = legacy.isNotEmpty() &&
            legacy.last().end == textLength &&
            legacy.first().start in 0..textLength
        return if (coherent) {
            legacy.map { ChapterSplitter.Range(it.title, it.start, it.end) }
        } else {
            null
        }
    }

    fun save(path: String, textLength: Int, ranges: List<ChapterSplitter.Range>) {
        val stored = StoredOverride(
            textLength = textLength,
            ranges = ranges.map { StoredRange(it.title, it.start, it.end) },
        )
        runCatching { fileFor(path).writeText(json.encodeToString(stored)) }
    }

    fun clear(path: String) {
        runCatching { fileFor(path).delete() }
    }

    /** 文件改名或移动后迁移目录覆盖，避免自定义章节丢失。 */
    suspend fun move(oldPath: String, newPath: String) = withContext(Dispatchers.IO) {
        if (oldPath == newPath) return@withContext
        val oldFile = fileFor(oldPath)
        if (!oldFile.exists()) return@withContext
        val newFile = fileFor(newPath)
        runCatching {
            newFile.parentFile?.mkdirs()
            oldFile.copyTo(newFile, overwrite = true)
            oldFile.delete()
        }
    }
}
