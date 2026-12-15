package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

/**
 * 电子书书签：挂在某本书的某一页上。
 * 存储在 [ApplicationPreferences.bookBookmarks] 里，按书籍绝对路径分组。
 *
 * @param id 创建时间戳（毫秒），同一本书内唯一，用于定位删除。
 * @param chapterIndex 创建时所在章节下标。
 * @param charOffset 创建时该页起始字符偏移，与阅读进度同一坐标系。
 * @param percent 创建时该书的整体阅读进度，0f..1f。
 * @param chapterTitle 创建时所在章节标题快照。
 * @param previewText 该页第一行文字预览。
 * @param createdAt 创建时间戳，用于按创建顺序展示。
 */
@Serializable
data class Bookmark(
    val id: Long,
    val chapterIndex: Int,
    val charOffset: Int,
    val percent: Float,
    val chapterTitle: String,
    val previewText: String,
    val createdAt: Long,
)

/**
 * 扫描版 PDF 的精确阅读位置，坐标与旧阅读器的章节/字符偏移完全独立。
 *
 * @param pageIndex 从 0 开始的物理页码。
 * @param pageTop 页内顶部位置；具体单位由 PDF 阅读器约定。
 */
@Serializable
data class PdfReadingPosition(
    val pageIndex: Int = 0,
    val pageTop: Float = 0f,
)

/**
 * PDF 专用书签，按书籍绝对路径存放在 [ApplicationPreferences.bookPdfBookmarks]。
 * 所有字段都有默认值，保证旧备份或字段不完整的 JSON 可以安全反序列化。
 */
@Serializable
data class PdfBookmark(
    val id: Long = 0L,
    val pageIndex: Int = 0,
    val pageTop: Float = 0f,
    val percent: Float = 0f,
    val chapterTitle: String = "",
    val createdAt: Long = 0L,
)
