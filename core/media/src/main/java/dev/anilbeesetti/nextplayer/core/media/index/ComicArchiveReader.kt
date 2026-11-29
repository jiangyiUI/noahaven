package dev.anilbeesetti.nextplayer.core.media.index

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.anilbeesetti.nextplayer.core.common.Utils
import dev.anilbeesetti.nextplayer.core.database.entities.ComicFileIndexEntity
import dev.anilbeesetti.nextplayer.core.model.ComicFile
import dev.anilbeesetti.nextplayer.core.model.naturalStringComparator
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.FileHeader

/**
 * 打开一个 zip/cbz，按文件名返回内部的图片条目列表（天然排序后的 zip entry）
 * 以及按需解指定 entry 的 InputStream 给查看器用。
 *
 * zip4j 不支持真正的 random access（它是流式 + central directory 随机定位），
 * 所以每次读图都重新 open 一次 zip（开销很小，central directory seek 很快）。
 */
class ComicArchiveReader(private val zipPath: String) : AutoCloseable {

    private val zip: ZipFile by lazy { ZipFile(zipPath) }

    /** 按文件名自然排序后的图片条目（路径 + entry）。扫描时一次性读好缓存。 */
    fun listImageEntries(): List<ImageEntry> {
        val all = zip.fileHeaders
        val imageHeaders = all.filter { header ->
            !header.isDirectory && isImageFile(header.fileName)
        }
        // 按文件名自然排序（子目录名参与排序，保留原始层级），2 < 10
        return imageHeaders
            .sortedWith(compareBy(naturalStringComparator) { it.fileName.lowercase() })
            .map {
                ImageEntry(
                    it.fileName,
                    it.uncompressedSize,
                )
            }
    }

    /** 解指定 entry 为 InputStream。调用方负责 close（读一次就够）。 */
    fun openEntryStream(entryName: String): java.io.InputStream? = runCatching {
        zip.getInputStream(zip.getFileHeader(entryName))
    }.getOrNull()

    /** 压缩包本身是否加密（加密时 central directory 仍可读，能列出条目名）。 */
    val isEncrypted: Boolean get() = runCatching { zip.isEncrypted }.getOrDefault(false)

    /** 设置解压密码；传 null 表示清空。 */
    fun setPassword(password: String?) {
        runCatching { zip.setPassword(password?.toCharArray()) }
    }

    /** 完整读出一个 entry 的字节。加密包用「读完」触发 CRC / AES 校验，从而验证密码是否正确。 */
    fun readEntryBytes(entryName: String): ByteArray? = runCatching {
        val header = zip.getFileHeader(entryName) ?: return@runCatching null
        zip.getInputStream(header).use { it.readBytes() }
    }.getOrNull()

    override fun close() {
        runCatching { zip.close() }
    }

    data class ImageEntry(val entryName: String, val size: Long)

    companion object {
        /** 指纹只取文件首尾各 64KB，避免对大压缩包做全量哈希。 */
        private const val FINGERPRINT_CHUNK_SIZE = 64L * 1024L

        /**
         * UI 层用：拿漫画的「页标识」列表。
         * zip/cbz → 内部图片 entry 名列表；pdf → 页码字符串列表（"0","1",...）。
         * 这样 ComicViewer 可以用同一套 entries 驱动，不用区分格式。
         */
        suspend fun listImageEntryNames(zipPath: String, password: String? = null): List<String> =
            withContext(Dispatchers.IO) {
                when (val result = openComic(zipPath, password)) {
                    is ComicOpenResult.Success -> result.entries
                    else -> emptyList()
                }
            }

        /**
         * 文件指纹：大小 + 头部/尾部各 64KB 的 SHA-256。
         * 不做全量哈希——漫画压缩包常有几百 MB，全量读一遍太慢；
         * 移动/改名不会改变内容，所以指纹稳定，足以认出同一个文件。
         */
        fun fingerprint(path: String): String? = runCatching {
            val file = File(path)
            if (!file.isFile) return@runCatching null
            val size = file.length()
            val digest = MessageDigest.getInstance("SHA-256")
            RandomAccessFile(file, "r").use { raf ->
                val headLength = minOf(FINGERPRINT_CHUNK_SIZE, size).toInt()
                val head = ByteArray(headLength)
                raf.seek(0)
                raf.readFully(head)
                digest.update(head)
                if (size > headLength) {
                    val tailLength = minOf(FINGERPRINT_CHUNK_SIZE, size - headLength).toInt()
                    val tail = ByteArray(tailLength)
                    raf.seek(size - tailLength)
                    raf.readFully(tail)
                    digest.update(tail)
                }
            }
            size.toString() + ":" + digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()

        /**
         * UI 层用：打开漫画并区分「需要密码 / 密码错误 / 不支持 / 失败」。
         * 加密 zip 会完整读第一张图来验证密码；加密 pdf 依赖 API 35+ 的 LoadParams。
         */
        suspend fun openComic(zipPath: String, password: String?): ComicOpenResult =
            withContext(Dispatchers.IO) {
                when {
                    File(zipPath).isDirectory -> openFolder(zipPath)
                    isPdf(zipPath) -> openPdf(zipPath, password)
                    else -> openZip(zipPath, password)
                }
            }

        private fun openFolder(folderPath: String): ComicOpenResult {
            val entries = listFolderEntries(folderPath).map { it.entryName }
            return if (entries.isEmpty()) ComicOpenResult.Failed else ComicOpenResult.Success(entries)
        }

        private fun openZip(zipPath: String, password: String?): ComicOpenResult {
            val reader = ComicArchiveReader(zipPath)
            return reader.use {
                val entries = runCatching {
                    it.listImageEntries().map { entry -> entry.entryName }
                }.getOrDefault(emptyList())
                if (entries.isEmpty()) return@use ComicOpenResult.Failed
                if (!it.isEncrypted) return@use ComicOpenResult.Success(entries)
                if (password.isNullOrEmpty()) return@use ComicOpenResult.PasswordRequired
                it.setPassword(password)
                if (it.readEntryBytes(entries.first()) != null) {
                    ComicOpenResult.Success(entries)
                } else {
                    ComicOpenResult.WrongPassword
                }
            }
        }

        private fun openPdf(pdfPath: String, password: String?): ComicOpenResult {
            val count = PdfComicReader.pageCount(pdfPath, password)
            if (count > 0) return ComicOpenResult.Success(List(count) { it.toString() })
            // 打不开：区分「加密」和「损坏」，加密再按系统能力决定能否输密码
            if (!PdfComicReader.isEncrypted(pdfPath)) return ComicOpenResult.Failed
            if (!PdfComicReader.supportsPassword) return ComicOpenResult.UnsupportedEncrypted
            return if (password.isNullOrEmpty()) {
                ComicOpenResult.PasswordRequired
            } else {
                ComicOpenResult.WrongPassword
            }
        }

        /**
         * UI 层用：按「页标识」解一页为 Bitmap。
         * zip/cbz → entryName 是 zip 内路径；pdf → entryName 是页码字符串。
         */
        suspend fun decodeEntryBitmap(
            zipPath: String,
            entryName: String,
            password: String? = null,
        ): Bitmap? = withContext(Dispatchers.IO) {
            // 文件夹漫画：entryName 就是图片的绝对路径，直接解码
            if (File(zipPath).isDirectory) {
                return@withContext runCatching { BitmapFactory.decodeFile(entryName) }.getOrNull()
            }
            if (isPdf(zipPath)) {
                val pageIndex = entryName.toIntOrNull() ?: return@withContext null
                // PDF 渲染宽度按 1080 给，够绝大多数屏幕用；宽图在 UI 层再放大
                PdfComicReader.renderPage(
                    path = zipPath,
                    pageIndex = pageIndex,
                    targetWidthPx = 1080,
                    password = password,
                )
            } else {
                runCatching {
                    ZipFile(zipPath).use { zip ->
                        if (!password.isNullOrEmpty()) {
                            zip.setPassword(password.toCharArray())
                        }
                        zip.getInputStream(zip.getFileHeader(entryName)).use {
                            BitmapFactory.decodeStream(it)
                        }
                    }
                }.getOrNull()
            }
        }

        /** UI 层用：解漫画的第一张图片到 Bitmap（封面兜底），文件夹/zip 都支持。 */
        suspend fun decodeFirstEntryBitmap(zipPath: String): Bitmap? = withContext(Dispatchers.IO) {
            if (File(zipPath).isDirectory) {
                val first = listFolderEntries(zipPath).firstOrNull() ?: return@withContext null
                return@withContext runCatching {
                    BitmapFactory.decodeFile(first.entryName)
                }.getOrNull()
            }
            runCatching {
                ZipFile(zipPath).use { zip ->
                    val first = zip.fileHeaders
                        .filter { !it.isDirectory && isImageFile(it.fileName) }
                        .sortedWith(compareBy(naturalStringComparator) { it.fileName.lowercase() })
                        .firstOrNull()
                        ?: return@use null
                    zip.getInputStream(first).use { BitmapFactory.decodeStream(it) }
                }
            }.getOrNull()
        }

        /**
         * 扫描/封面抽取用：列出漫画的图片条目（自然排序后的页列表）。
         * pdf 返回空（封面另走 PdfComicReader），目录/zip 走各自逻辑；任何异常降级为空。
         */
        fun listEntries(path: String, password: String? = null): List<ImageEntry> = when {
            isPdf(path) -> emptyList()
            File(path).isDirectory -> listFolderEntries(path)
            else -> runCatching {
                ComicArchiveReader(path).use { it.listImageEntries() }
            }.getOrDefault(emptyList())
        }

        /** 扫描时用：把漫画第一页写进封面缓存，返回缓存路径（或 null 失败）。文件夹/zip/pdf 都支持。 */
        fun extractCover(
            context: Context,
            zipPath: String,
            imageEntries: List<ImageEntry>,
            password: String? = null,
        ): String? {
            if (isPdf(zipPath)) return PdfComicReader.extractCover(context, zipPath, password)
            if (File(zipPath).isDirectory) return extractFolderCover(context, zipPath, imageEntries)
            if (imageEntries.isEmpty()) return null
            val first = imageEntries.first().entryName
            val cacheDir = File(
                context.cacheDir,
                "comic-covers",
            ).apply { mkdirs() }
            val md5 = md5(zipPath)
            val coverFile = File(
                cacheDir,
                "$md5.jpg",
            )
            if (coverFile.exists() && coverFile.length() > 0) return coverFile.absolutePath
            runCatching {
                ComicArchiveReader(zipPath).use { reader ->
                    reader.setPassword(password)
                    reader.readEntryBytes(first)?.let { bytes ->
                        coverFile.writeBytes(bytes)
                    }
                }
            }.getOrElse { return null }
            return if (coverFile.exists()) coverFile.absolutePath else null
        }

        /** 文件夹漫画：把自然排序后的第一张图片复制到封面缓存。 */
        private fun extractFolderCover(
            context: Context,
            folderPath: String,
            imageEntries: List<ImageEntry>,
        ): String? {
            if (imageEntries.isEmpty()) return null
            val firstFile = File(imageEntries.first().entryName)
            if (!firstFile.isFile) return null
            val cacheDir = File(context.cacheDir, "comic-covers").apply { mkdirs() }
            val coverFile = File(cacheDir, "${md5(folderPath)}.jpg")
            if (coverFile.exists() && coverFile.length() > 0) return coverFile.absolutePath
            runCatching { coverFile.writeBytes(firstFile.readBytes()) }.getOrElse { return null }
            return if (coverFile.exists() && coverFile.length() > 0) coverFile.absolutePath else null
        }

        private fun md5(input: String): String {
            val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray())
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}

/** 打开漫画的结果：成功拿到页列表，或需要用户处理密码 / 不支持 / 失败。 */
sealed interface ComicOpenResult {
    /** 成功，entries 是页标识列表。 */
    data class Success(val entries: List<String>) : ComicOpenResult

    /** 有密码保护，但还没提供密码。 */
    data object PasswordRequired : ComicOpenResult

    /** 提供了密码但校验失败。 */
    data object WrongPassword : ComicOpenResult

    /** 加密 PDF，但系统版本（< Android 15）不支持带密码打开。 */
    data object UnsupportedEncrypted : ComicOpenResult

    /** 文件损坏 / 不是有效漫画 / 没有图片。 */
    data object Failed : ComicOpenResult
}

/** 简化版扫描用数据结构。 */
data class ScannedComic(
    val path: String,
    val parentPath: String,
    val whitelistRoot: String,
    val displayName: String,
    val size: Long,
    val dateModified: Long,
    val imageCount: Int,
    val noMediaHidden: Boolean,
)

/** 给定根目录递归找漫画（zip/cbz/pdf + 含图片的文件夹）。IO 密集，调用方应放在 Dispatchers.IO。 */
fun collectComicsInFolder(
    folderPath: String,
    whitelistRoot: String,
    passwordProvider: (String) -> String? = { null },
): List<ScannedComic> {
    val folder = File(folderPath)
    if (!folder.exists() || !folder.isDirectory) return emptyList()
    val results = ArrayList<ScannedComic>()
    scanComicsDir(
        folder,
        whitelistRoot,
        noMediaHidden = false,
        passwordProvider = passwordProvider,
        out = results,
    )
    return results
}

/**
 * 每个目录自己判断「我是不是一本漫画」：
 * - 直接含图片 → 以本目录名命名；
 * - 没有直接图片，但有且仅有一个通用图片子目录（picture/images/...）含图片 → 也以本目录名命名，
 *   并把那个子目录吸收掉（不再单独作为漫画，避免冒出一本叫 picture 的）。
 * 然后递归处理子目录 / 压缩包。
 */
private fun scanComicsDir(
    dir: File,
    whitelistRoot: String,
    noMediaHidden: Boolean,
    passwordProvider: (String) -> String?,
    out: MutableList<ScannedComic>,
) {
    val children = dir.listFiles() ?: return
    val hidden = noMediaHidden || children.any {
        it.name.equals(NOMEDIA_FILE, ignoreCase = true)
    }

    val comicEntries = listFolderEntries(dir.absolutePath)
    // 仅当条目来自「通用包装子目录」时非空：父目录已吸收它，递归时要跳过，别再单独收录
    val absorbedWrapper = if (comicEntries.isNotEmpty()) resolveWrapperSubfolder(dir) else null
    if (comicEntries.isNotEmpty()) {
        out += ScannedComic(
            path = dir.absolutePath,
            parentPath = dir.parentFile?.absolutePath ?: dir.absolutePath,
            whitelistRoot = whitelistRoot,
            displayName = dir.name,
            size = comicEntries.sumOf { it.size },
            dateModified = dir.lastModified(),
            imageCount = comicEntries.size,
            noMediaHidden = hidden,
        )
    }

    for (f in children) {
        when {
            f.isDirectory -> {
                if (absorbedWrapper != null && f.absolutePath == absorbedWrapper.absolutePath) continue
                scanComicsDir(f, whitelistRoot, hidden, passwordProvider, out)
            }

            f.isFile && isComicArchive(f.name) -> {
                // 已保存过密码的加密漫画，扫描时直接用密码拿页数/封面
                val password = passwordProvider(f.absolutePath)
                val imageCount = if (isPdf(f.name)) {
                    PdfComicReader.pageCount(f.absolutePath, password)
                } else {
                    runCatching {
                        ComicArchiveReader(f.absolutePath).use { it.listImageEntries().size }
                    }.getOrDefault(0)
                }
                out += ScannedComic(
                    path = f.absolutePath,
                    parentPath = f.parentFile?.absolutePath ?: dir.absolutePath,
                    whitelistRoot = whitelistRoot,
                    displayName = f.name,
                    size = f.length(),
                    dateModified = f.lastModified(),
                    imageCount = imageCount,
                    noMediaHidden = hidden,
                )
            }
        }
    }
}

private const val NOMEDIA_FILE = ".nomedia"

private fun isComicArchive(name: String): Boolean {
    val ext = name.substringAfterLast(
        '.',
        "",
    ).lowercase()
    return ext == "zip" || ext == "cbz" || ext == "pdf"
}

/** 按文件后缀判断是不是 PDF 漫画。 */
internal fun isPdf(path: String): Boolean =
    path.substringAfterLast('.', "").lowercase() == "pdf"

/** 漫画识别的图片后缀（不含点，小写）。 */
internal val COMIC_IMAGE_EXTENSIONS = setOf(
    "jpg",
    "jpeg",
    "png",
    "gif",
    "webp",
    "bmp",
    "avif",
    "heic",
    "tiff",
)

/** 按文件名后缀判断是不是漫画图片。 */
internal fun isImageFile(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in COMIC_IMAGE_EXTENSIONS

/**
 * 没有实际含义的图片包装目录名：很多人解压后是 「漫画名/picture/001.jpg」或
 * 「漫画名/images/001.jpg」。这种情况下漫画名应该取外层目录，而不是 picture。
 */
private val GENERIC_IMAGE_FOLDER_NAMES = setOf(
    "picture",
    "pictures",
    "pic",
    "pics",
    "image",
    "images",
    "img",
    "photo",
    "photos",
    "图片",
    "图",
    "圖片",
    "画像",
)

/** 只取文件夹「直接子级」的图片文件，自然排序。entryName 是绝对路径。 */
internal fun directImageEntries(folderPath: String): List<ComicArchiveReader.ImageEntry> {
    val dir = File(folderPath)
    if (!dir.isDirectory) return emptyList()
    val files = dir.listFiles() ?: return emptyList()
    return files
        .filter { it.isFile && isImageFile(it.name) }
        .sortedWith(compareBy(naturalStringComparator) { it.name.lowercase() })
        .map { ComicArchiveReader.ImageEntry(it.absolutePath, it.length()) }
}

/**
 * 目录本身没有直接图片、但里面「有且仅有一个」通用图片子目录（picture/images/...）且该子目录含图片时，
 * 返回这个子目录；否则返回 null。用于把外层目录当成漫画、并吸收掉这个无意义的内层目录。
 */
private fun resolveWrapperSubfolder(dir: File): File? {
    if (directImageEntries(dir.absolutePath).isNotEmpty()) return null
    val subdirs = dir.listFiles()?.filter { it.isDirectory } ?: return null
    val single = subdirs.singleOrNull() ?: return null
    if (single.name.lowercase() !in GENERIC_IMAGE_FOLDER_NAMES) return null
    if (directImageEntries(single.absolutePath).isEmpty()) return null
    return single
}

/**
 * 打开漫画 / 抽封面用的图片条目：优先直接图片，否则透过单个通用包装子目录取。
 * 只深入一层——更复杂的嵌套会在扫描时各自成为独立漫画。
 */
internal fun listFolderEntries(folderPath: String): List<ComicArchiveReader.ImageEntry> {
    val dir = File(folderPath)
    if (!dir.isDirectory) return emptyList()
    val direct = directImageEntries(folderPath)
    if (direct.isNotEmpty()) return direct
    return resolveWrapperSubfolder(dir)?.let { directImageEntries(it.absolutePath) } ?: emptyList()
}

/** 把 Room entity 转成 model。lastPage/watched 是 join ComicProgressEntity 之后才有的，这里给默认值。 */
internal fun ComicFileIndexEntity.toComicFile(coverCachePath: String?): ComicFile = ComicFile(
    path = path,
    parentPath = parentPath,
    whitelistRoot = whitelistRoot,
    displayName = displayName,
    size = size,
    dateModified = dateModified,
    imageCount = imageCount,
    coverCachePath = coverCachePath,
    formattedFileSize = Utils.formatFileSize(size),
    noMediaHidden = noMediaHidden,
    lastPage = 0,
    watched = false,
)

internal fun ComicFile.toEntity(): ComicFileIndexEntity = ComicFileIndexEntity(
    path = path,
    parentPath = parentPath,
    whitelistRoot = whitelistRoot,
    displayName = displayName,
    size = size,
    dateModified = dateModified,
    imageCount = imageCount,
    noMediaHidden = noMediaHidden,
)

/** 封面缓存的并发清理（避免多个 zip 同时写同一个 cover 文件）。 */
private val coverMutex = Mutex()

internal suspend fun extractCoverLocked(
    context: Context,
    zipPath: String,
    imageEntries: List<ComicArchiveReader.ImageEntry>,
    password: String? = null,
): String? = withContext(Dispatchers.IO) {
    coverMutex.withLock {
        ComicArchiveReader.extractCover(
            context,
            zipPath,
            imageEntries,
            password,
        )
    }
}
