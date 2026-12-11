package dev.anilbeesetti.nextplayer.feature.books.data

import android.content.Context
import dev.anilbeesetti.nextplayer.core.media.index.BookFileIndex
import dev.anilbeesetti.nextplayer.core.model.BookFile
import dev.anilbeesetti.nextplayer.core.model.BookFormat
import dev.anilbeesetti.nextplayer.core.model.ChapterRule
import dev.anilbeesetti.nextplayer.feature.books.format.ChapterSplitter
import dev.anilbeesetti.nextplayer.feature.books.format.BookMarkers
import dev.anilbeesetti.nextplayer.feature.books.format.EpubParser
import dev.anilbeesetti.nextplayer.feature.books.format.PdfParser
import dev.anilbeesetti.nextplayer.feature.books.format.TextCodec
import dev.anilbeesetti.nextplayer.feature.books.model.BookContent
import dev.anilbeesetti.nextplayer.feature.books.model.ReaderChapter
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single

/**
 * 直接按白名单里的源文件加载正文，不复制到私有目录：
 * - TXT 现场探测编码并切章（规则驱动 + 每书记住的目录覆盖）；
 * - EPUB 现场解包，图片解到 cacheDir/books/reader/<hash>/images；
 * - PDF 抽取文本层与正文图，扫描页转成页面图，再复用 TXT 的章节规则。
 * 进程内最多缓存两本书，避免来回切换章节时反复读盘。
 */
@Single
class BookContentLoader(
    private val context: Context,
    private val bookFileIndex: BookFileIndex,
    private val chapterRuleRepository: ChapterRuleRepository,
    private val overrideStore: ChapterOverrideStore,
) {

    private val epubParser = EpubParser()
    private val pdfParser = PdfParser(context)

    /** PDF 解包结果较大，规则预览/重切时复用；以文件修改时间和长度识别失效。 */
    private data class PdfSource(
        val modifiedAt: Long,
        val size: Long,
        val text: String,
        val pageStarts: List<Int>,
        val outline: List<PdfParser.OutlineEntry>,
    )

    private val pdfSources = object : LinkedHashMap<String, PdfSource>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PdfSource>?): Boolean =
            size > 2
    }

    private val contentCache = object : LinkedHashMap<String, BookContent>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, BookContent>?): Boolean =
            size > 2
    }

    suspend fun load(
        path: String,
        forceReload: Boolean = false,
        passwordOverride: String? = null,
    ): BookContent? =
        withContext(Dispatchers.IO) {
            if (!forceReload && passwordOverride == null) {
                synchronized(contentCache) { contentCache[path] }?.let { return@withContext it }
            }
            val file = File(path)
            if (!file.exists() || !file.isFile) return@withContext null
            val content = when (BookFormat.fromPath(path)) {
                BookFormat.EPUB -> loadEpub(file)
                BookFormat.PDF -> loadPdfWithPasswords(file, passwordOverride)
                BookFormat.TXT -> loadTxt(file)
            } ?: return@withContext null
            synchronized(contentCache) { contentCache[path] = content }
            content
        }

    fun forget(path: String) {
        synchronized(contentCache) { contentCache.remove(path) }
    }

    /**
     * 用指定规则（可多条，结果按行去重合并）重新分章，记住这份目录并重新加载。
     * 选不到标题时自动回退到默认规则 → 内置常规模式 → 3 万字硬分段。
     */
    suspend fun rechapter(path: String, ruleIds: List<String>): BookContent? =
        withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.exists() || !file.isFile) return@withContext null
            val password = runCatching { bookFileIndex.resolvePassword(path) }.getOrNull()
            val source = sourceText(file, password) ?: return@withContext null
            if (source.isBlank()) return@withContext null
            val fallbackTitle = file.nameWithoutExtension.ifBlank { file.name }
            val rules = ruleIds.mapNotNull { chapterRuleRepository.ruleById(it) }
            val ranges = splitWithFallback(
                text = source,
                fallbackTitle = fallbackTitle,
                primaryRules = rules,
            )
            overrideStore.save(path, source.length, ranges)
            forget(path)
            load(path, forceReload = true)
        }

    /**
     * 用每条规则单独对 [path] 指向的 TXT/PDF/EPUB 全文试分章，返回 ruleId -> 分出的章数。
     * 全文只解码/抽取一次，供「重新分章」打开时预览各规则效果。
     */
    suspend fun previewChapterCounts(path: String, rules: List<ChapterRule>): Map<String, Int> =
        withContext(Dispatchers.IO) {
            if (rules.isEmpty()) return@withContext emptyMap()
            val password = runCatching { bookFileIndex.resolvePassword(path) }.getOrNull()
            val text = sourceText(File(path), password) ?: return@withContext emptyMap()
            rules.associate { rule ->
                rule.id to (ChapterSplitter.splitWithHeadings(text, listOf(rule))?.size ?: 0)
            }
        }

    /** 返回 TXT 解码文本、PDF 抽取全文或 EPUB 合并全文。 */
    private fun sourceText(file: File, password: String? = null): String? = runCatching {
        when (BookFormat.fromPath(file.absolutePath)) {
            BookFormat.TXT -> TextCodec.decode(file.readBytes()).text
            BookFormat.PDF -> pdfSource(file, password = password)?.text
            BookFormat.EPUB -> {
                // 关键：imageSink 必须和 loadEpub 返回相同格式的路径，
                // 这样 HtmlText.extract 产出的 [[IMG:images/img_xxx.jpg]] 标记才一致，
                // extracted.text 长度才一致，ChapterOverrideStore 的 textLength 校验才不会把 override 丢弃。
                val parsed = epubParser.parse(file) { name, _ -> "images/$name" }
                if (parsed.chapters.isEmpty()) null else {
                    parsed.chapters.joinToString("\n") {
                        TextCodec.stripInvisibleFormatting(it.text).trimEnd('\n', ' ')
                    }
                }
            }
        }
    }.getOrNull()

    private fun pdfSource(file: File, password: String? = null, forceReload: Boolean = false): PdfSource? {
        val path = file.absolutePath
        val modifiedAt = file.lastModified()
        val size = file.length()
        if (!forceReload) {
            synchronized(pdfSources) {
                pdfSources[path]?.takeIf { it.modifiedAt == modifiedAt && it.size == size }
            }?.let { return it }
        }
        val bookDir = cacheDirFor(file)
        val imagesDir = File(bookDir, "images").apply { mkdirs() }
        val parsed = pdfParser.parse(file, imagesDir, password)
        return PdfSource(
            modifiedAt = modifiedAt,
            size = size,
            text = parsed.text,
            pageStarts = parsed.pageStarts,
            outline = parsed.outline,
        ).also {
            synchronized(pdfSources) { pdfSources[path] = it }
        }
    }

    private suspend fun loadTxt(file: File): BookContent? = runCatching {
        val decoded = TextCodec.decode(file.readBytes())
        if (decoded.text.isBlank()) return@runCatching null
        val fallbackTitle = file.nameWithoutExtension.ifBlank { file.name }
        val ranges = chapterRangesFor(file.absolutePath, decoded.text, fallbackTitle)
        val chapters = rangesToChapters(decoded.text, ranges)
        if (chapters.isEmpty()) return@runCatching null
        BookContent(
            path = file.absolutePath,
            title = fallbackTitle,
            author = "",
            chapters = chapters,
            totalChars = decoded.text.length.coerceAtLeast(1),
            bookDir = cacheDirFor(file),
            coverFile = null,
        )
    }.getOrNull()

    private suspend fun chapterRangesFor(
        path: String,
        text: String,
        fallbackTitle: String,
    ): List<ChapterSplitter.Range> {
        // 1. 这本书若被「重新分章」记住过目录，直接用（正文长度对不上就自动作废重算）。
        overrideStore.load(path, text.length)?.let { return it }
        // 2. 否则用默认规则分章。
        val defaultRule = runCatching { chapterRuleRepository.defaultRule() }.getOrNull()
        return splitWithFallback(
            text = text,
            fallbackTitle = fallbackTitle,
            primaryRules = listOfNotNull(defaultRule),
        )
    }

    /**
     * 删除目录中的一条：把该章节的字符区间并入相邻章节（优先并入上一章，删首章则并入下一章），
     * 记住修改后的目录并重新加载。TXT / EPUB / PDF 统一支持。
     * 只剩一章 / 下标越界时返回 null。
     */
    suspend fun removeChapter(path: String, chapterIndex: Int): BookContent? =
        withContext(Dispatchers.IO) {
            val file = File(path)
            if (!file.exists() || !file.isFile) return@withContext null
            val password = runCatching { bookFileIndex.resolvePassword(path) }.getOrNull()
            val text = sourceText(file, password) ?: return@withContext null
            if (text.isBlank()) return@withContext null

            val fallbackTitle = file.nameWithoutExtension.ifBlank { file.name }
            val current = currentRangesFor(path, file, text, fallbackTitle, password)
                .toMutableList()
            if (chapterIndex !in current.indices || current.size <= 1) return@withContext null
            val removed = current.removeAt(chapterIndex)
            if (chapterIndex > 0) {
                current[chapterIndex - 1] = current[chapterIndex - 1].copy(end = removed.end)
            } else {
                current[0] = current.first().copy(start = removed.start)
            }
            val valid = current.filter { it.end > it.start }
            if (valid.isEmpty()) return@withContext null
            overrideStore.save(path, text.length, valid)
            forget(path)
            load(path, forceReload = true)
        }

    /**
     * 计算某格式当前实际在用来分章的 Range 列表。
     * TXT: overrideStore → 默认规则；PDF: overrideStore → Outline → 自动分章 → 规则；
     * EPUB: overrideStore → 原生目录转 Range。
     */
    private suspend fun currentRangesFor(
        path: String,
        file: File,
        text: String,
        fallbackTitle: String,
        password: String?,
    ): List<ChapterSplitter.Range> = when (BookFormat.fromPath(path)) {
        BookFormat.TXT -> chapterRangesFor(path, text, fallbackTitle)
        BookFormat.PDF -> {
            overrideStore.load(path, text.length)?.let { return it }
            val source = pdfSource(file, password)
            if (source != null) {
                pdfOutlineRanges(source)?.let { ranges ->
                    return splitLongPdfRangesByPage(source, ranges)
                }
                splitLongPdfRangesByPage(
                    source = source,
                    ranges = chapterRangesFor(path, text, fallbackTitle),
                )
            } else {
                chapterRangesFor(path, text, fallbackTitle)
            }
        }
        BookFormat.EPUB -> {
            overrideStore.load(path, text.length)?.let { return it }
            // 原生目录转 Range。imageSink 必须与 sourceText / loadEpub 一致，
            // 否则 chapter.text 长度不一致 → offset 累加错误 → startChar 错位。
            val parsed = epubParser.parse(file) { name, _ -> "images/$name" }
            var offset = 0
            parsed.chapters.map { chapter ->
                val cleaned = TextCodec.stripInvisibleFormatting(chapter.text).trimEnd('\n', ' ')
                val start = offset
                offset += cleaned.length + 1
                ChapterSplitter.Range(
                    title = chapter.title.ifBlank { "未命名章节" },
                    start = start,
                    end = offset - 1,
                )
            }
        }
    }

    /** 主规则分不到标题 → 内置常规模式兜底 → 仍无则 3 万字硬分段。 */
    private suspend fun splitWithFallback(
        text: String,
        fallbackTitle: String,
        primaryRules: List<ChapterRule>,
    ): List<ChapterSplitter.Range> {
        if (primaryRules.isNotEmpty()) {
            ChapterSplitter.splitWithHeadings(text, primaryRules)?.let { return it }
        }
        val fallback = chapterRuleRepository.ruleById(ChapterRuleDefaults.FALLBACK_RULE_ID)
        if (fallback != null) {
            ChapterSplitter.splitWithHeadings(text, listOf(fallback))?.let { return it }
        }
        return ChapterSplitter.split(text = text, fallbackTitle = fallbackTitle)
    }

    private fun rangesToChapters(
        text: String,
        ranges: List<ChapterSplitter.Range>,
    ): List<ReaderChapter> = ranges.mapNotNull { range ->
        val start = range.start.coerceIn(0, text.length)
        val end = range.end.coerceIn(start, text.length)
        if (end <= start) return@mapNotNull null
        ReaderChapter(
            title = range.title,
            text = text.substring(start, end),
            startChar = start,
        )
    }

    /**
     * 依次尝试用户输入或已保存的密码。只有全部候选都失败后才删除当前路径的旧密码，
     * 不能在第一个候选失败时就清掉，否则后面的正确密码没有机会生效。
     */
    private suspend fun loadPdfWithPasswords(file: File, passwordOverride: String?): BookContent? {
        if (passwordOverride != null) {
            val result = loadPdf(file, passwordOverride)
            if (result != null) {
                runCatching { bookFileIndex.savePassword(file.absolutePath, passwordOverride) }
            }
            return result
        }

        val candidates = try {
            bookFileIndex.resolvePasswordCandidates(file.absolutePath)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        if (candidates.isEmpty()) return loadPdf(file, null)

        var lastPasswordError: Exception? = null
        for (candidate in candidates) {
            try {
                val result = loadPdf(file, candidate) ?: return null
                runCatching { bookFileIndex.savePassword(file.absolutePath, candidate) }
                return result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isPasswordError(e)) return null
                lastPasswordError = e
            }
        }
        runCatching { bookFileIndex.deletePassword(file.absolutePath) }
        throw lastPasswordError ?: return null
    }

    private suspend fun loadPdf(file: File, password: String?): BookContent? {
        // pdfbox-android 加密异常类名在不同版本可能不同（tom_roush 重打包后类路径也变），
        // 用类名字符串匹配识别"需要密码"，不依赖具体类型。匹配则上抛让 UI 弹密码框；
        // 其他异常当作文件损坏返回 null。
        val source = try {
            pdfSource(file, password)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isPasswordError(e)) throw e
            return null
        }
        if (source == null) return null
        val text = source.text
        val fallbackTitle = file.nameWithoutExtension.ifBlank { file.name }
        val overridden = overrideStore.load(file.absolutePath, text.length)
        val ranges = overridden ?: pdfOutlineRanges(source) ?: splitLongPdfRangesByPage(
            source = source,
            ranges = chapterRangesFor(
                path = file.absolutePath,
                text = text,
                fallbackTitle = fallbackTitle,
            ),
        )
        val chapters = rangesToChapters(text, ranges)
        if (chapters.isEmpty()) return null
        return BookContent(
            path = file.absolutePath,
            title = fallbackTitle,
            author = "",
            chapters = chapters,
            totalChars = text.length.coerceAtLeast(1),
            bookDir = cacheDirFor(file),
            coverFile = null,
        )
    }

    /** 扫描版没有文本标题时，按页组切开，避免整本书只有一个超长章节。 */
    private fun splitLongPdfRangesByPage(
        source: PdfSource,
        ranges: List<ChapterSplitter.Range>,
    ): List<ChapterSplitter.Range> {
        if (source.pageStarts.size <= PAGES_PER_FALLBACK_CHAPTER) return ranges
        val imageOnly = source.text.lineSequence().all { line ->
            line.isBlank() || BookMarkers.parseImageLine(line) != null
        }
        if (!imageOnly) return ranges
        val result = ArrayList<ChapterSplitter.Range>()
        var pageIndex = 0
        while (pageIndex < source.pageStarts.size) {
            val endPage = minOf(pageIndex + PAGES_PER_FALLBACK_CHAPTER, source.pageStarts.size)
            val start = source.pageStarts[pageIndex]
            val end = source.pageStarts.getOrNull(endPage) ?: source.text.length
            if (end > start) {
                result += ChapterSplitter.Range(
                    title = "第 ${pageIndex + 1}-$endPage 页",
                    start = start,
                    end = end,
                )
            }
            pageIndex = endPage
        }
        return result.ifEmpty { ranges }
    }

    /** 将 Outline 的页码映射到该页在抽取全文中的字符起点。 */
    private fun pdfOutlineRanges(source: PdfSource): List<ChapterSplitter.Range>? {
        if (source.outline.size < 2 || source.pageStarts.isEmpty()) return null
        val starts = source.outline.mapNotNull { entry ->
            val charStart = source.pageStarts.getOrNull(entry.pageIndex) ?: return@mapNotNull null
            ChapterSplitter.Range(
                title = entry.title,
                start = charStart.coerceIn(0, source.text.length),
                end = source.text.length,
            )
        }.distinctBy { it.start }.sortedBy { it.start }
        if (starts.size < 2) return null
        val withEnds = starts.mapIndexed { index, range ->
            range.copy(end = starts.getOrNull(index + 1)?.start ?: source.text.length)
        }.filter { it.end > it.start }
        if (withEnds.size < 2) return null
        val first = withEnds.first()
        return if (first.start > 0) {
            listOf(first.copy(title = "前言", start = 0, end = first.start)) + withEnds
        } else {
            withEnds
        }
    }

    private fun loadEpub(file: File): BookContent? = runCatching {
        val bookDir = cacheDirFor(file)
        val imagesDir = File(bookDir, "images").apply { mkdirs() }
        val parsed = epubParser.parse(file) { name, bytes ->
            runCatching {
                File(imagesDir, name).writeBytes(bytes)
                "images/$name"
            }.getOrNull()
        }
        if (parsed.chapters.isEmpty()) return@runCatching null

        // 先算合并全文（和 sourceText 保持完全一致的 strip/trim 规则），
        // 用来查 overrideStore / 做规则切分的底本。
        val mergedText = parsed.chapters.joinToString("\n") {
            TextCodec.stripInvisibleFormatting(it.text).trimEnd('\n', ' ')
        }
        val fallbackTitle = parsed.title.ifBlank { file.nameWithoutExtension }
        val overridden = overrideStore.load(file.absolutePath, mergedText.length)
        val chapters = if (overridden != null) {
            // 用户「重新分章」选过规则 → 用覆盖目录重建
            rangesToChapters(mergedText, overridden)
        } else {
            // 没覆盖 → 用 EPUB 原生目录（每章 stripInvisibleFormatting + trimEnd）
            var offset = 0
            parsed.chapters.map { chapter ->
                val text = TextCodec.stripInvisibleFormatting(chapter.text).trimEnd('\n', ' ')
                val chapterStart = offset
                offset += text.length + 1
                ReaderChapter(title = chapter.title, text = text, startChar = chapterStart)
            }
        }
        if (chapters.isEmpty()) return@runCatching null
        BookContent(
            path = file.absolutePath,
            title = fallbackTitle,
            author = parsed.author,
            chapters = chapters,
            totalChars = mergedText.length.coerceAtLeast(1),
            bookDir = bookDir,
            coverFile = parsed.coverBytes?.let { bytes ->
                runCatching {
                    val cover = File(bookDir, parsed.coverFileName ?: "cover.jpg")
                    cover.writeBytes(bytes)
                    cover
                }.getOrNull()
            },
        )
    }.getOrNull()

    private fun cacheDirFor(file: File): File =
        File(context.cacheDir, "books/reader/${BookHashes.sha1(file.absolutePath)}").apply { mkdirs() }

    /**
     * pdfbox-android 加密异常在 tom_roush 重打包后类名可能是 InvalidPasswordException /
     * BadPasswordException / IncorrectPasswordException 等多个版本。这里用类名包含 "assword"
     * 来宽松匹配，不锁定具体实现。
     */
    private fun isPasswordError(e: Throwable): Boolean =
        e.javaClass.name.contains("assword") ||
            e.message?.contains("password", ignoreCase = true) == true

    private companion object {
        const val PAGES_PER_FALLBACK_CHAPTER = 20
    }
}
