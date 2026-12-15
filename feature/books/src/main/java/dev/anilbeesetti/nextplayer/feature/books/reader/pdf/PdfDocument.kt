package dev.anilbeesetti.nextplayer.feature.books.reader.pdf

import android.content.Context
import android.graphics.Bitmap
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.rendering.ImageType
import com.tom_roush.pdfbox.rendering.PDFRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import dev.anilbeesetti.nextplayer.core.media.index.PdfComicReader
import java.io.Closeable
import java.io.File
import kotlin.math.roundToInt

internal data class PdfOutlineEntry(
    val title: String,
    val level: Int,
    val pageIndex: Int,
    /** 从页面顶部计算的目标位置，占整页高度的 0..1；未知为 null。 */
    val pageTop: Float?,
)

internal data class PdfDocumentInfo(
    val pageCount: Int,
    val pageAspects: List<Float>,
    val outline: List<PdfOutlineEntry>,
    val hasUsableTextLayer: Boolean,
)

/** 扫描 PDF 的独立阅读会话；打开后复用，所有 PDFBox 操作串行执行。 */
internal class PdfReaderSession private constructor(
    private val document: PDDocument,
    val info: PdfDocumentInfo,
    private val path: String,
    private val password: String?,
) : Closeable {
    private val renderer = PDFRenderer(document)

    fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = synchronized(lock) {
        if (pageIndex !in 0 until info.pageCount || targetWidthPx <= 0) return@synchronized null
        // 与漫画阅读器一致：系统 PdfRenderer 对整页扫描图的兼容性更好。
        // 加密 PDF 在 Android 15 以下或系统渲染失败时，再走 PDFBox。
        runCatching {
            PdfComicReader.renderPage(path, pageIndex, targetWidthPx, password)
        }.getOrNull()?.let { return@synchronized it }
        runCatching { renderFullPageImage(pageIndex, targetWidthPx) }.getOrNull()?.let {
            return@synchronized it
        }
        runCatching {
            val page = document.getPage(pageIndex)
            val crop = page.cropBox
            val rotated = page.rotation == 90 || page.rotation == 270
            val pageWidth = if (rotated) crop.height else crop.width
            val pageHeight = if (rotated) crop.width else crop.height
            if (pageWidth <= 0f || pageHeight <= 0f) return@runCatching null
            val scale = targetWidthPx / pageWidth
            val targetHeight = (pageHeight * scale).roundToInt().coerceAtLeast(1)
            val dpi = (scale * 72f).coerceIn(MIN_RENDER_DPI, MAX_RENDER_DPI)
            val rendered = renderer.renderImageWithDPI(pageIndex, dpi, ImageType.RGB)
            scaleBitmap(rendered, targetWidthPx, targetHeight, recycleSource = true)
        }.getOrNull()
    }

    /**
     * 扫描页常由一张整页 JPEG 构成。直接解码该图，绕过部分设备上 PDFBox
     * 绘制整页表单时出现的空白；小 logo、水印和装饰图不参与候选。
     */
    private fun renderFullPageImage(pageIndex: Int, targetWidthPx: Int): Bitmap? {
        val page = document.getPage(pageIndex)
        // 旋转页的原图方向可能与页面显示方向不同，交给 renderer 处理旋转。
        if (page.rotation == 90 || page.rotation == 270) return null
        val resources = page.resources ?: return null
        val names = resources.xObjectNames ?: return null
        val pageAspect = info.pageAspects.getOrNull(pageIndex) ?: return null
        var best: PDImageXObject? = null
        var bestPixels = 0L
        for (name in names) {
            val candidate = runCatching {
                val image = resources.getXObject(name) as? PDImageXObject ?: return@runCatching null
                val width = image.width
                val height = image.height
                if (width < MIN_FULL_PAGE_IMAGE_PX || height < MIN_FULL_PAGE_IMAGE_PX) {
                    null
                } else {
                    Triple(image, width, height)
                }
            }.getOrNull() ?: continue
            val (image, width, height) = candidate
            val imageAspect = width.toFloat() / height.toFloat()
            if (kotlin.math.abs(imageAspect / pageAspect - 1f) > ASPECT_MATCH_TOLERANCE) continue
            val pixels = width.toLong() * height
            if (pixels > bestPixels) {
                best = image
                bestPixels = pixels
            }
        }
        val source = best ?: return null
        var sample = 1
        while (maxOf(source.width, source.height) / (sample * 2) >= targetWidthPx) sample *= 2
        val decoded = source.getImage(null, sample) ?: return null
        val targetHeight = (targetWidthPx / pageAspect).roundToInt().coerceAtLeast(1)
        // getImage() 持有 SoftReference 缓存，不能在这里 recycle 源 Bitmap。
        return scaleBitmap(decoded, targetWidthPx, targetHeight, recycleSource = false)
    }

    private fun scaleBitmap(
        source: Bitmap,
        targetWidthPx: Int,
        targetHeightPx: Int,
        recycleSource: Boolean,
    ): Bitmap {
        if (source.width == targetWidthPx && source.height == targetHeightPx) return source
        return runCatching {
            Bitmap.createScaledBitmap(source, targetWidthPx, targetHeightPx, true)
        }.getOrElse {
            source
        }.also { scaled ->
            if (recycleSource && scaled !== source) source.recycle()
        }
    }

    override fun close() {
        synchronized(lock) {
            runCatching { document.close() }
        }
    }

    internal companion object {
        private val lock = Any()
        private const val MIN_RENDER_DPI = 36f
        private const val MAX_RENDER_DPI = 300f
        private const val MIN_TEXT_CHARS_PER_SAMPLED_PAGE = 120
        private const val MAX_OUTLINE_ENTRIES = 2_000
        private const val MIN_FULL_PAGE_IMAGE_PX = 320
        private const val ASPECT_MATCH_TOLERANCE = 0.08f

        fun initialize(context: Context) {
            PDFBoxResourceLoader.init(context.applicationContext)
        }

        fun open(file: File, password: String?): PdfReaderSession {
            val document = PDDocument.load(file, password)
            try {
                val info = PdfDocumentInfo(
                    pageCount = document.numberOfPages,
                    pageAspects = pageAspects(document),
                    outline = readOutline(document),
                    hasUsableTextLayer = detectUsableTextLayer(document),
                )
                return PdfReaderSession(document, info, file.absolutePath, password)
            } catch (error: Throwable) {
                runCatching { document.close() }
                throw error
            }
        }

        private fun detectUsableTextLayer(document: PDDocument): Boolean {
            val pageCount = document.numberOfPages
            if (pageCount <= 0) return false
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            val sampleIndices = buildList {
                add(0)
                add(pageCount / 2)
                add(pageCount - 1)
                if (pageCount > 10) {
                    add((pageCount * 0.25f).toInt())
                    add((pageCount * 0.75f).toInt())
                }
            }.distinct().filter { it in 0 until pageCount }
            var totalChars = 0
            var textPages = 0
            for (index in sampleIndices) {
                stripper.startPage = index + 1
                stripper.endPage = index + 1
                val text = runCatching { stripper.getText(document) }.getOrDefault("")
                val chars = text.count { !it.isWhitespace() }
                totalChars += chars
                if (chars >= MIN_TEXT_CHARS_PER_SAMPLED_PAGE) textPages++
            }
            return textPages >= 2 &&
                totalChars / sampleIndices.size >= MIN_TEXT_CHARS_PER_SAMPLED_PAGE
        }

        private fun pageAspects(document: PDDocument): List<Float> = runCatching {
            (0 until document.numberOfPages).map { index ->
                val page = document.getPage(index)
                val crop = page.cropBox
                val rotated = page.rotation == 90 || page.rotation == 270
                val width = if (rotated) crop.height else crop.width
                val height = if (rotated) crop.width else crop.height
                if (width > 0f && height > 0f) width / height else 0.7f
            }
        }.getOrDefault(emptyList())

        private fun readOutline(document: PDDocument): List<PdfOutlineEntry> = runCatching {
            val result = ArrayList<PdfOutlineEntry>()
            fun walk(item: PDOutlineItem?, level: Int) {
                var current = item
                while (current != null && result.size < MAX_OUTLINE_ENTRIES) {
                    val title = current.title?.trim().orEmpty()
                    val destination = current.destination
                        ?: (current.action as? PDActionGoTo)?.destination
                    val pageDestination = destination as? PDPageDestination
                    val pageIndex = outlinePageIndex(document, pageDestination)
                    if (title.isNotEmpty() && pageIndex != null) {
                        result += PdfOutlineEntry(
                            title = title,
                            level = level,
                            pageIndex = pageIndex,
                            pageTop = outlinePageTop(document, pageDestination, pageIndex),
                        )
                    }
                    walk(current.firstChild, level + 1)
                    current = current.nextSibling
                }
            }
            walk(document.documentCatalog.documentOutline?.firstChild, 0)
            result
        }.getOrDefault(emptyList())

        private fun outlinePageIndex(
            document: PDDocument,
            destination: PDPageDestination?,
        ): Int? {
            destination ?: return null
            val direct = destination.pageNumber
            if (direct >= 0 && direct < document.numberOfPages) return direct
            val page = destination.page ?: return null
            for (index in 0 until document.numberOfPages) {
                if (document.getPage(index) == page) return index
            }
            return null
        }

        private fun outlinePageTop(
            document: PDDocument,
            destination: PDPageDestination?,
            pageIndex: Int,
        ): Float? = runCatching {
            val xyz = destination as? PDPageXYZDestination ?: return@runCatching null
            val top = xyz.top
            if (top <= 0f) return@runCatching null
            val page = document.getPage(pageIndex)
            val crop = page.cropBox
            val height = crop.height.takeIf { it > 0f } ?: return@runCatching null
            ((crop.upperRightY - top) / height).coerceIn(0f, 1f)
        }.getOrNull()
    }
}
