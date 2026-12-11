package dev.anilbeesetti.nextplayer.feature.books.format

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.PointF
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.PDFStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.FileOutputStream
import kotlin.math.hypot
import kotlin.math.max

/**
 * 将 PDF 转成现有阅读器能处理的纯文本 + 图片标记。
 *
 * 不是逐页渲染阅读器：有文本层的页面以文字为主，只导出正文插图；
 * 整页背景、小图标和跨页重复装饰会被过滤。没有足够文本的页面才渲染成整页图，
 * 因此扫描版 PDF 也能阅读。所有调用方都必须在 IO 线程使用本类。
 */
class PdfParser(private val context: Context) {

    data class OutlineEntry(
        val title: String,
        val pageIndex: Int,
    )

    data class Parsed(
        val text: String,
        val pageStarts: List<Int>,
        val outline: List<OutlineEntry>,
        val pageCount: Int,
        val hasTextLayer: Boolean,
    )

    private data class CollectedImage(
        val file: File,
        val signature: String,
        val areaRatio: Float,
    )

    private class PageImageEngine(
        private val pageWidth: Float,
        private val pageHeight: Float,
        private val pageIndex: Int,
        private val imagesDir: File,
        private val onImage: (CollectedImage) -> Unit,
    ) : PDFStreamEngine() {

        var imageCount = 0
            private set
        private var keptImageCount = 0

        override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            if (operator.name == "Do") {
                runCatching { collectImage(operands) }
            }
            super.processOperator(operator, operands)
        }

        private fun collectImage(operands: List<COSBase>) {
            val name = operands.firstOrNull() as? COSName ?: return
            val image = resources.getXObject(name) as? PDImageXObject ?: return
            val transform = graphicsState.currentTransformationMatrix
            val origin = transform.transformPoint(0f, 0f)
            val xAxis = transform.transformPoint(1f, 0f)
            val yAxis = transform.transformPoint(0f, 1f)
            val width = distance(origin, xAxis)
            val height = distance(origin, yAxis)
            if (width <= 0.5f || height <= 0.5f) return

            val pageArea = max(1f, pageWidth * pageHeight)
            val areaRatio = width * height / pageArea
            val displayName = name.name.orEmpty()
            val pixelWidth = image.width
            val pixelHeight = image.height
            imageCount++

            // 整页/近整页图通常是背景；有文本层时不能让它盖住或替代正文。
            if (areaRatio >= FULL_PAGE_IMAGE_RATIO) return
            // 页眉页脚的小 logo、项目符号、细线和图标。
            if (width < MIN_DISPLAY_SIZE || height < MIN_DISPLAY_SIZE) return
            if (areaRatio < MIN_IMAGE_AREA_RATIO) return
            if (pixelWidth < MIN_PIXEL_SIZE && pixelHeight < MIN_PIXEL_SIZE) return
            if (keptImageCount >= MAX_IMAGES_PER_PAGE) return

            val file = decodeAndSave(image, imageCount) ?: return
            keptImageCount++
            onImage(
                CollectedImage(
                    file = file,
                    signature = "$displayName|${pixelWidth}x${pixelHeight}",
                    areaRatio = areaRatio,
                ),
            )
        }

        private fun decodeAndSave(image: PDImageXObject, index: Int): File? = runCatching {
            val sourceWidth = image.width.coerceAtLeast(1)
            val sourceHeight = image.height.coerceAtLeast(1)
            var sample = 1
            while (max(sourceWidth, sourceHeight) / sample > MAX_DECODE_EDGE * 2) sample *= 2

            val decoded = image.getImage(null, sample) ?: return null
            val scaled = scaleDown(decoded)
            val output = File(imagesDir, "pdf_p${pageIndex + 1}_$index.jpg")
            FileOutputStream(output).use { stream ->
                val flattened = if (scaled.hasAlpha()) flattenOnWhite(scaled) else scaled
                flattened.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
                if (flattened !== scaled) flattened.recycle()
            }
            if (scaled !== decoded) decoded.recycle()
            scaled.recycle()
            output.takeIf { it.length() > 0L }
        }.getOrNull()

        private fun scaleDown(source: Bitmap): Bitmap {
            val longest = max(source.width, source.height)
            if (longest <= MAX_IMAGE_EDGE) return source
            val scale = MAX_IMAGE_EDGE.toFloat() / longest
            val matrix = Matrix().apply { postScale(scale, scale) }
            return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        }

        private fun flattenOnWhite(source: Bitmap): Bitmap {
            val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(source, 0f, 0f, null)
            return result
        }

        private fun distance(a: PointF, b: PointF): Float = hypot(a.x - b.x, a.y - b.y)
    }

    @Synchronized
    fun parse(file: File, imagesDir: File, password: String? = null): Parsed {
        initialize()
        imagesDir.mkdirs()
        imagesDir.listFiles()?.forEach { runCatching { it.delete() } }
        val pages = ArrayList<String>()
        val pageStarts = ArrayList<Int>()
        val pageImages = ArrayList<List<CollectedImage>>()
        val signatureCounts = HashMap<String,Int>()
        var hasTextLayer = false
        var outline = emptyList<OutlineEntry>()

        PDDocument.load(file, password).use { document ->
            val renderer = PDFRenderer(document)
            val stripper = PDFTextStripper().apply { setSortByPosition(true) }

            for (pageIndex in 0 until document.numberOfPages) {
                val page = document.getPage(pageIndex)
                stripper.startPage = pageIndex + 1
                stripper.endPage = pageIndex + 1
                val rawText = runCatching { stripper.getText(document) }.getOrDefault("")
                val normalizedText = normalizePageText(rawText)
                val pageHasText = normalizedText.replace(Regex("""\s+"""), "").length >= MIN_TEXT_CHARS
                if (pageHasText) hasTextLayer = true

                val keptImages = ArrayList<CollectedImage>()
                if (pageHasText) {
                    val engine = PageImageEngine(
                        pageWidth = page.cropBox.width,
                        pageHeight = page.cropBox.height,
                        pageIndex = pageIndex,
                        imagesDir = imagesDir,
                        onImage = { image ->
                            keptImages += image
                            signatureCounts[image.signature] =
                                (signatureCounts[image.signature] ?: 0) + 1
                        },
                    )
                    runCatching { engine.processPage(page) }
                }

                val pageContent = StringBuilder(normalizedText)
                if (!pageHasText) {
                    // 没有足够文本层的页面通常是扫描件/整页图片，直接保留完整页面。
                    // 页面图已包含那少量文字，不能再重复追加 normalizedText。
                    val renderedPage = renderScannedPage(renderer, pageIndex, imagesDir)
                    if (renderedPage != null) {
                        pageContent.setLength(0)
                        pageContent.append(BookMarkers.imageLine(renderedPage))
                    }
                } else {
                    keptImages.forEach { image ->
                        if (pageContent.isNotEmpty()) pageContent.append('\n')
                        pageContent.append(BookMarkers.imageLine("images/${image.file.name}"))
                    }
                }
                pages += pageContent.toString().trim('\n')
                pageImages += keptImages
            }

            // 同一资源名 + 尺寸在很多页重复出现，且显示面积很小，通常是水印/logo/装饰。
            // 等整本统计完再删除，避免把只出现一两次的正文插图误删。
            val repeatThreshold = max(4, document.numberOfPages / 3)
            for (index in pages.indices) {
                val repeatedNames = pageImages.getOrNull(index).orEmpty()
                    .filter { image ->
                        image.areaRatio < REPEATED_IMAGE_MAX_AREA &&
                            (signatureCounts[image.signature] ?: 0) >= repeatThreshold
                    }
                    .map { "images/${it.file.name}" }
                    .toSet()
                if (repeatedNames.isNotEmpty()) {
                    repeatedNames.forEach { path ->
                        File(imagesDir, path.removePrefix("images/")).delete()
                    }
                    pages[index] = pages[index].lineSequence()
                        .filter { line ->
                            val path = BookMarkers.parseImageLine(line)
                            path == null || path !in repeatedNames
                        }
                        .joinToString("\n")
                }
            }

            outline = readOutline(document)
        }

        // 不过滤空页，保证 pageIndex 与 pageStarts 一一对应；空页只占一个换行。
        // 不能 trim 开头，否则 Outline 的页码字符偏移会整体前移。
        val text = pages.joinToString("\n").trimEnd() + "\n"
        var cursor = 0
        pages.forEachIndexed { index, page ->
            pageStarts += cursor
            cursor += page.length + 1
        }
        return Parsed(
            text = text,
            pageStarts = pageStarts,
            outline = outline,
            pageCount = pages.size,
            hasTextLayer = hasTextLayer,
        )
    }

    private fun readOutline(document: PDDocument): List<OutlineEntry> = runCatching {
        val result = ArrayList<OutlineEntry>()
        fun walk(item: PDOutlineItem?) {
            var current = item
            while (current != null && result.size < MAX_OUTLINE_ENTRIES) {
                val title = current.title?.trim().orEmpty()
                val pageIndex = outlinePageIndex(document, current)
                if (title.isNotEmpty() && pageIndex != null) {
                    result += OutlineEntry(title = title, pageIndex = pageIndex)
                }
                walk(current.firstChild)
                current = current.nextSibling
            }
        }
        walk(document.documentCatalog.documentOutline?.firstChild)
        result.distinctBy { it.title to it.pageIndex }
    }.getOrDefault(emptyList())

    private fun outlinePageIndex(document: PDDocument, item: PDOutlineItem): Int? = runCatching {
        val destination = item.destination ?: (item.action as? PDActionGoTo)?.destination
        val pageDestination = destination as? PDPageDestination ?: return@runCatching null
        if (pageDestination.pageNumber >= 0) return@runCatching pageDestination.pageNumber
        val page = pageDestination.page ?: return@runCatching null
        for (index in 0 until document.numberOfPages) {
            if (document.getPage(index) == page) return@runCatching index
        }
        null
    }.getOrNull()?.takeIf { it in 0 until document.numberOfPages }

    private fun renderScannedPage(
        renderer: PDFRenderer,
        pageIndex: Int,
        imagesDir: File,
    ): String? = runCatching {
        val rendered = renderer.renderImageWithDPI(pageIndex, SCAN_DPI, ImageType.RGB)
        val scaled = scalePage(rendered)
        val file = File(imagesDir, "pdf_page_${pageIndex + 1}.jpg")
        FileOutputStream(file).use { stream ->
            scaled.compress(Bitmap.CompressFormat.JPEG, PAGE_JPEG_QUALITY, stream)
        }
        if (scaled !== rendered) rendered.recycle()
        scaled.recycle()
        "images/${file.name}"
    }.getOrNull()

    private fun scalePage(source: Bitmap): Bitmap {
        val longest = max(source.width, source.height)
        if (longest <= MAX_PAGE_EDGE) return source
        val scale = MAX_PAGE_EDGE.toFloat() / longest
        val matrix = Matrix().apply { postScale(scale, scale) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    /**
     * PDFTextStripper 的一行通常只是排版视觉行。若直接把每个换行交给阅读器，
     * 每行都会产生段间距。这里把普通视觉行接回段落，只在以下情况开新段：
     * - 空行（PDFTextStripper 偶有输出）
     * - 全角空格/Tab 缩进（文本层保留了首行缩进）
     * - 上一行以句末标点结尾（最可靠的段信号）
     * - 疑似标题行
     */
    private fun normalizePageText(raw: String): String {
        val paragraphs = ArrayList<String>()
        val current = StringBuilder()
        var prevLineEndsWithSentence = false

        fun flush() {
            if (current.isNotBlank()) paragraphs += current.toString().trim()
            current.setLength(0)
            prevLineEndsWithSentence = false
        }

        raw.replace('\r', '\n')
            .replace('\u000C', '\n')
            .split('\n')
            .forEach { sourceLine ->
                // PDFTextStripper 会用空格模拟横坐标，普通左边距不等于首行缩进。
                // 只把全角空格/Tab 当作可靠的缩进信号。
                val hasParagraphIndent = sourceLine.startsWith('\u3000') ||
                    sourceLine.startsWith('\t')
                val line = sourceLine.trim()
                if (line.isEmpty()) {
                    flush()
                    return@forEach
                }
                val isHeading = isLikelyHeading(line)
                // 决定是否开新段：
                // 1) 当前行有缩进 → 新段
                // 2) 当前行是标题 → 新段
                // 3) 上一行以句末标点结尾（且当前行既不是缩进也不是标题）→ 大概率新段
                val shouldStartNewParagraph = hasParagraphIndent ||
                    isHeading ||
                    (prevLineEndsWithSentence && !isLikelyContinuation(line))
                if (shouldStartNewParagraph && current.isNotBlank()) flush()

                if (current.isNotEmpty()) appendVisualLine(current, line) else current.append(line)

                prevLineEndsWithSentence = endsWithSentenceEnding(line)
                if (isHeading) flush()
            }
        flush()
        return paragraphs.joinToString("\n")
    }

    private fun endsWithSentenceEnding(line: String): Boolean {
        val end = line.lastOrNull() ?: return false
        if (end in SENTENCE_ENDINGS) return true
        // 引号/括号等成对闭合符号紧跟在句末标点后也当作句末
        if (end in "」》』」）)】」" && line.length >= 2) {
            val secondLast = line[line.length - 2]
            return secondLast in SENTENCE_ENDINGS
        }
        return false
    }

    /**
     * 判断一行是否像"上一句的续接"（避免句末标点判断过于激进）：
     * - 极短行（3 字内）大概率是对话开头或过渡，不是新段
     * - 以小写/数字开头的英文续接行
     */
    private fun isLikelyContinuation(line: String): Boolean {
        if (line.length <= 3) return true
        val first = line.firstOrNull() ?: return false
        // 数字/小写字母开头 → 英文续接概率高
        if (first.isDigit() || (first.isLetter() && first.isLowerCase() && first.code < 128)) {
            return true
        }
        return false
    }

    private fun appendVisualLine(builder: StringBuilder, line: String) {
        val last = builder.last()
        val first = line.first()
        if (last == '-' && builder.length >= 2 && builder[builder.length - 2].isLetter()) {
            builder.deleteCharAt(builder.lastIndex)
        } else if (needsLatinSpace(last, first)) {
            builder.append(' ')
        }
        builder.append(line)
    }

    private fun needsLatinSpace(previous: Char, next: Char): Boolean =
        previous.isLetterOrDigit() && next.isLetterOrDigit() &&
            (previous.code < 128 || next.code < 128) &&
            !(isCjk(previous) && isCjk(next))

    private fun isCjk(char: Char): Boolean = char.code in 0x2E80..0x9FFF ||
        char.code in 0xF900..0xFAFF

    private fun isLikelyHeading(line: String): Boolean {
        if (line.length > MAX_HEADING_LENGTH) return false
        if (line.matches(HEADING_REGEX)) return true
        // 短且没有句末标点的独立行可能是自定义规则要匹配的标题；保留成段即可，
        // 是否真正切章仍由用户的章节规则决定。
        return line.length <= SHORT_LINE_LENGTH &&
            !line.any { it in SENTENCE_ENDINGS } &&
            line.count { it == ' ' } <= 6
    }

    private fun initialize() {
        if (!initialized) {
            synchronized(initLock) {
                if (!initialized) {
                    PDFBoxResourceLoader.init(context.applicationContext)
                    initialized = true
                }
            }
        }
    }

    companion object {
        private const val MIN_TEXT_CHARS = 40
        private const val FULL_PAGE_IMAGE_RATIO = 0.72f
        private const val REPEATED_IMAGE_MAX_AREA = 0.20f
        private const val MIN_IMAGE_AREA_RATIO = 0.0008f
        private const val MIN_DISPLAY_SIZE = 18f
        private const val MIN_PIXEL_SIZE = 48
        private const val MAX_IMAGES_PER_PAGE = 12
        private const val MAX_OUTLINE_ENTRIES = 2000
        private const val MAX_DECODE_EDGE = 1800
        private const val MAX_IMAGE_EDGE = 1600
        private const val MAX_PAGE_EDGE = 2200
        private const val JPEG_QUALITY = 82
        private const val PAGE_JPEG_QUALITY = 85
        private const val SCAN_DPI = 144f
        private const val MAX_HEADING_LENGTH = 42
        private const val SHORT_LINE_LENGTH = 24
        private const val SENTENCE_ENDINGS = "。！？!?；;…"
        private val HEADING_REGEX = Regex(
            """^(第[\d〇零一二两三四五六七八九十百千万壹贰叁肆伍陆柒捌玖拾佰仟]{1,12}[章节回卷部篇]|""" +
                """chapter\s+\d+|section\s+\d+|序章|序言|前言|后记|楔子|番外|目录)""",
            setOf(RegexOption.IGNORE_CASE),
        )

        @Volatile
        private var initialized = false
        private val initLock = Any()
    }
}
