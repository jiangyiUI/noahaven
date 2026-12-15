package dev.anilbeesetti.nextplayer.core.media.index

import android.content.Context
import android.graphics.Bitmap
import android.system.Os
import dev.anilbeesetti.nextplayer.core.common.Utils
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.database.dao.BookDao
import dev.anilbeesetti.nextplayer.core.database.dao.BookPasswordDao
import dev.anilbeesetti.nextplayer.core.database.entities.BookEntity
import dev.anilbeesetti.nextplayer.core.database.entities.BookPasswordEntity
import dev.anilbeesetti.nextplayer.core.model.BookFile
import dev.anilbeesetti.nextplayer.core.model.BookFormat
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Named
import org.koin.core.annotation.Single

/**
 * 书籍白名单索引，照漫画库实现：
 * 1. 扫描白名单目录下的 txt/epub/pdf，索引持久化到 Room；
 * 2. EPUB 扫描时只读 OPF 元数据（标题/作者/封面），PDF 只渲染第一页封面，均不解正文；
 * 3. 刷新手动保留阅读进度，只有文件本身变化才重读元数据/重建封面。
 */
@Single(binds = [BookFileIndex::class])
class RoomBookFileIndex(
    private val dao: BookDao,
    private val passwordDao: BookPasswordDao,
    private val context: Context,
    @Named(DiQualifiers.APPLICATION_SCOPE) private val applicationScope: CoroutineScope,
) : BookFileIndex {

    private val stateMutex = Mutex()
    private val scanMutex = Mutex()
    private val index = HashMap<String, BookFile>()
    private var loaded = false
    private val lastRefreshAt = HashMap<String, Long>()
    private val pdfCoverFailures = ConcurrentHashMap<String, PdfCoverFailure>()
    private val _passwordChanges = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 1)
    override val passwordChanges = _passwordChanges.asSharedFlow()

    private val _entries = MutableStateFlow<List<BookFile>?>(null)
    override val entries: StateFlow<List<BookFile>?> = _entries.asStateFlow()

    private val coversDir: File get() = File(context.cacheDir, "books/covers").apply { mkdirs() }

    init {
        applicationScope.launch(Dispatchers.IO) {
            stateMutex.withLock { loadLocked() }
        }
    }

    override fun requestRefresh(
        whitelistRoots: Collection<String>,
        folderPath: String?,
        force: Boolean,
    ) {
        applicationScope.launch(Dispatchers.IO) {
            refresh(
                whitelistRoots = whitelistRoots,
                folderPath = folderPath,
                minIntervalMillis = when {
                    force -> 0L
                    folderPath == null -> FULL_REFRESH_INTERVAL_MS
                    else -> FOLDER_REFRESH_INTERVAL_MS
                },
            )
        }
    }

    override suspend fun refreshNow(whitelistRoots: Collection<String>, folderPath: String?) {
        withContext(Dispatchers.IO) {
            refresh(
                whitelistRoots = whitelistRoots,
                folderPath = folderPath,
                minIntervalMillis = 0L,
            )
        }
    }

    override suspend fun find(path: String): BookFile? = stateMutex.withLock {
        loadLocked()
        index[path]
    }

    override suspend fun reloadProgressFromDatabase() {
        withContext(Dispatchers.IO) {
            val rows = runCatching { dao.getAll() }.getOrNull().orEmpty().associateBy { it.path }
            stateMutex.withLock {
                var changed = false
                index.entries.forEach { (path, current) ->
                    val row = rows[path] ?: return@forEach
                    val updated = current.copy(
                        chapterIndex = row.chapterIndex,
                        charOffset = row.charOffset,
                        percent = row.percent,
                        lastOpenedAt = row.lastOpenedAt,
                        finished = row.finished,
                    )
                    if (updated != current) {
                        index[path] = updated
                        changed = true
                    }
                }
                if (changed) publishLocked()
            }
        }
    }

    override suspend fun saveProgress(
        path: String,
        chapterIndex: Int,
        charOffset: Int,
        percent: Float,
        finished: Boolean,
    ) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            runCatching {
                dao.updateProgress(
                    path = path,
                    chapterIndex = chapterIndex,
                    charOffset = charOffset,
                    percent = percent,
                    openedAt = now,
                    finished = finished,
                )
            }
            stateMutex.withLock {
                val existing = index[path] ?: return@withLock
                val updated = existing.copy(
                    chapterIndex = chapterIndex,
                    charOffset = charOffset,
                    percent = percent,
                    lastOpenedAt = now,
                    finished = finished,
                )
                if (updated != existing) {
                    index[path] = updated
                    publishLocked()
                }
            }
        }
    }

    override suspend fun savePercentProgress(
        path: String,
        percent: Float,
        finished: Boolean,
    ) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            runCatching {
                dao.updatePercentProgress(
                    path = path,
                    percent = percent,
                    openedAt = now,
                    finished = finished,
                )
            }
            stateMutex.withLock {
                val existing = index[path] ?: return@withLock
                // 刻意不复制 chapterIndex/charOffset：PDF 页码不能写入旧文字阅读坐标。
                val updated = existing.copy(
                    percent = percent,
                    lastOpenedAt = now,
                    finished = finished,
                )
                if (updated != existing) {
                    index[path] = updated
                    publishLocked()
                }
            }
        }
    }

    override suspend fun touch(path: String) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            runCatching { dao.touch(path = path, openedAt = now) }
            stateMutex.withLock {
                val existing = index[path] ?: return@withLock
                val updated = existing.copy(lastOpenedAt = now)
                if (updated != existing) {
                    index[path] = updated
                    publishLocked()
                }
            }
        }
    }

    override suspend fun setFinished(path: String, finished: Boolean) {
        withContext(Dispatchers.IO) {
            runCatching { dao.setFinished(path = path, finished = finished) }
            stateMutex.withLock {
                val existing = index[path] ?: return@withLock
                val updated = existing.copy(finished = finished)
                if (updated != existing) {
                    index[path] = updated
                    publishLocked()
                }
            }
        }
    }

    override suspend fun moveProgress(fromPath: String, toPath: String) {
        if (fromPath == toPath) return
        withContext(Dispatchers.IO) {
            stateMutex.withLock {
                loadLocked()
                val existing = index[fromPath] ?: return@withLock
                val file = File(toPath)
                // title 统一用文件名派生，文件改路径时 title 也随新文件名更新。
                val moved = existing.copy(
                    path = toPath,
                    parentPath = file.parentFile?.absolutePath.orEmpty(),
                    displayName = file.name,
                    title = file.name.substringBeforeLast('.'),
                )
                index.remove(fromPath)
                index[toPath] = moved
                publishLocked()
                runCatching {
                    dao.deleteByPaths(listOf(fromPath))
                    dao.upsertAll(listOf(moved.toEntity()))
                }
            }
        }
    }

    override suspend fun deleteProgress(path: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                dao.updateProgress(
                    path = path,
                    chapterIndex = 0,
                    charOffset = 0,
                    percent = 0f,
                    openedAt = 0L,
                    finished = false,
                )
            }
            stateMutex.withLock {
                val existing = index[path] ?: return@withLock
                val updated = existing.copy(
                    chapterIndex = 0,
                    charOffset = 0,
                    percent = 0f,
                    lastOpenedAt = 0L,
                    finished = false,
                )
                if (updated != existing) {
                    index[path] = updated
                    publishLocked()
                }
            }
        }
    }

    override suspend fun resolvePassword(path: String): String? =
        resolvePasswordCandidates(path).firstOrNull()

    override suspend fun resolvePasswordCandidates(path: String): List<String> {
        return withContext(Dispatchers.IO) {
            val saved = runCatching { passwordDao.getAll() }.getOrNull().orEmpty()
            val candidates = LinkedHashSet<String>()
            saved.firstOrNull { it.path == path }?.password?.let(candidates::add)

            // App 外被移动/改名后，路径变了但内容没变，用指纹认出同一文件。
            fingerprint(path)?.let { fp ->
                val fpMatch = saved.firstOrNull { it.fingerprint != null && it.fingerprint == fp }
                if (fpMatch != null) {
                    candidates += fpMatch.password
                    // 原路径还在就是复制：新旧两份密码都保留；原路径消失才按移动处理。
                    if (!File(fpMatch.path).exists()) {
                        runCatching { passwordDao.move(fromPath = fpMatch.path, toPath = path) }
                    } else {
                        runCatching {
                            passwordDao.upsert(
                                BookPasswordEntity(path = path, password = fpMatch.password, fingerprint = fp),
                            )
                        }
                    }
                }
            }

            // 最后尝试其他加密书的密码；是否匹配由上层实际打开 PDF 验证。
            saved.mapTo(candidates) { it.password }
            candidates.toList()
        }
    }

    override suspend fun savePassword(path: String, password: String) {
        withContext(Dispatchers.IO) {
            runCatching {
                passwordDao.upsert(
                    BookPasswordEntity(
                        path = path,
                        password = password,
                        fingerprint = fingerprint(path),
                    ),
                )
            }.onSuccess {
                // 之前可能因缺少密码生成封面失败；密码保存后，下次扫描应立即重试。
                pdfCoverFailures.remove(path)
                _passwordChanges.tryEmit(path)
            }
        }
    }

    override suspend fun deletePassword(path: String) {
        withContext(Dispatchers.IO) {
            runCatching { passwordDao.delete(path) }
        }
    }

    override suspend fun movePassword(fromPath: String, toPath: String) {
        if (fromPath == toPath) return
        withContext(Dispatchers.IO) {
            runCatching { passwordDao.move(fromPath, toPath) }
        }
    }

    /**
     * 文件指纹：大小 + 首尾各 4KB 内容哈希。
     * 不做全量哈希——加密 PDF 常有几十 MB，全量读太慢；
     * 移动/改名不改内容，指纹稳定，足以认出同一个文件。
     */
    private fun fingerprint(path: String): String? = runCatching {
        val file = File(path)
        if (!file.isFile) return@runCatching null
        val size = file.length()
        val hasher = MessageDigest.getInstance("SHA-1")
        file.inputStream().use { input ->
            val head = ByteArray(minOf(FINGERPRINT_READ_BYTES, size.toInt()))
            input.read(head)
            hasher.update(head)
            // 跳过中间，读尾部
            val tailStart = (size - FINGERPRINT_READ_BYTES).coerceAtLeast(head.size.toLong())
            input.skip(tailStart - head.size)
            val tail = ByteArray(minOf(FINGERPRINT_READ_BYTES, (size - tailStart).toInt()))
            if (tail.isNotEmpty()) input.read(tail)
            hasher.update(tail)
        }
        "%d:%s".format(
            size,
            hasher.digest().joinToString("") { "%02x".format(it) },
        )
    }.getOrNull()

    private suspend fun refresh(
        whitelistRoots: Collection<String>,
        folderPath: String?,
        minIntervalMillis: Long,
    ) {
        scanMutex.withLock {
            val roots = outermostRoots(whitelistRoots)
            if (roots.isEmpty()) {
                // 没有白名单根时浏览列表为空，但不能删除 Room 里的 BookEntity：
                // 书架上的“已移除”记录、阅读进度和 finished 标记都依赖这些行长期保留。
                stateMutex.withLock {
                    index.clear()
                    publishLocked()
                }
                return@withLock
            }
            val key = folderPath ?: ALL_ROOTS_KEY
            val now = System.currentTimeMillis()
            val snapshot = stateMutex.withLock {
                loadLocked()
                val last = lastRefreshAt[key]
                if (last != null && minIntervalMillis > 0 && now - last < minIntervalMillis) {
                    return@withLock null
                }
                lastRefreshAt[key] = now
                // 扫描期间阅读页可能更新进度，先取快照，避免并发读 HashMap
                HashMap(index)
            } ?: return

            // stale 条目会先从内存移除，但 Room 行仍保留；备份导入也可能直接写入 Room。
            // 扫描遇到 current==null 时用这里的进度兜底，不能把章节/百分比重置为 0 后整行覆盖。
            val persistedById = runCatching { dao.getAll() }.getOrNull()
                .orEmpty()
                .associateBy { it.path }

            val targets = if (folderPath == null) {
                roots.map { it to it }
            } else {
                roots.filter { folderPath.isWithin(it) }.map { it to folderPath }
            }

            val seen = HashSet<String>()
            val upsertBatch = ArrayList<BookEntity>()

            for ((root, target) in targets) {
                val found = collectBooksInFolder(folderPath = target, whitelistRoot = root)
                for (scanned in found) {
                    seen.add(scanned.path)
                    val current = snapshot[scanned.path]
                    val changed = current == null ||
                        current.size != scanned.size ||
                        current.dateModified != scanned.dateModified ||
                        current.parentPath != scanned.parentPath ||
                        current.whitelistRoot != scanned.whitelistRoot ||
                        current.displayName != scanned.displayName ||
                        current.noMediaHidden != scanned.noMediaHidden

                    val persisted = persistedById[scanned.path]
                    var title = current?.title.orEmpty()
                    var author = current?.author.orEmpty()
                    var coverPath = current?.coverCachePath
                    if (scanned.format == BookFormat.PDF) {
                        coverPath = coverPath?.takeIf { it.isNotBlank() }
                            ?: persisted?.coverPath?.takeIf { it.isNotBlank() }
                    }

                    // 文件没变但还没封面（上次解析失败/缓存被清理），再试一次。
                    // PDF 还要确认旧路径指向的文件确实存在，否则系统清缓存后会永远没有封面。
                    val needsCover = when (scanned.format) {
                        BookFormat.EPUB -> current?.coverCachePath == null
                        BookFormat.PDF -> current?.coverCachePath.isNullOrBlank() ||
                            !isUsableCoverFile(coverPath)
                        BookFormat.TXT -> false
                    }

                    if ((changed || needsCover) && scanned.format == BookFormat.EPUB) {
                        val metadata = readMetadata(scanned)
                        if (changed || title.isBlank()) title = metadata.title
                        if (changed || author.isBlank()) author = metadata.author
                        if (changed || coverPath == null) coverPath = metadata.coverPath
                    }

                    if (
                        scanned.format == BookFormat.PDF &&
                        (changed || needsCover || pdfCoverFailures.containsKey(scanned.path))
                    ) {
                        val failure = pdfCoverFailures[scanned.path]
                        val signatureChanged = failure == null ||
                            failure.size != scanned.size ||
                            failure.dateModified != scanned.dateModified
                        val retryAfterInterval = failure != null &&
                            now - failure.failedAt >= PDF_COVER_RETRY_INTERVAL_MS
                        if (changed || failure == null || signatureChanged || retryAfterInterval) {
                            val password = runCatching { passwordDao.get(scanned.path) }.getOrNull()
                            val generated = createPdfCover(scanned.path, password)
                            if (generated != null) {
                                coverPath = generated
                                pdfCoverFailures.remove(scanned.path)
                            } else {
                                // 失败时不覆盖 coverPath：文件变化前的旧封面仍可继续使用。
                                pdfCoverFailures[scanned.path] = PdfCoverFailure(
                                    size = scanned.size,
                                    dateModified = scanned.dateModified,
                                    failedAt = now,
                                )
                            }
                        }
                    }
                    // 所有格式统一用去掉后缀的文件名作为展示标题。
                    // 这样书架和浏览 Tab 里显示的就是文件名，重命名后立刻生效。
                    title = scanned.displayName.substringBeforeLast('.')

                    val book = BookFile(
                        path = scanned.path,
                        parentPath = scanned.parentPath,
                        whitelistRoot = scanned.whitelistRoot,
                        displayName = scanned.displayName,
                        title = title,
                        author = author,
                        size = scanned.size,
                        dateModified = scanned.dateModified,
                        coverCachePath = coverPath,
                        formattedFileSize = Utils.formatFileSize(scanned.size),
                        noMediaHidden = scanned.noMediaHidden,
                        // 重扫时保留已读进度；current 为空可能是 stale 后恢复或备份刚写入，
                        // 必须回退到本次扫描前读取的 Room 行，不能用 0 覆盖。
                        chapterIndex = current?.chapterIndex ?: persisted?.chapterIndex ?: 0,
                        charOffset = current?.charOffset ?: persisted?.charOffset ?: 0,
                        percent = current?.percent ?: persisted?.percent ?: 0f,
                        lastOpenedAt = current?.lastOpenedAt ?: persisted?.lastOpenedAt ?: 0L,
                        finished = current?.finished ?: (persisted?.finished == true),
                    )
                    stateMutex.withLock { index[scanned.path] = book }
                    upsertBatch += book.toEntity()
                }
            }

            stateMutex.withLock {
                // stale 条目（本次扫描没看到的）：
                // 1) 从内存 index 里移除 → 书架 fallbackBook 造出 exists=false 的条目，UI 自动隐藏；
                // 2) 但 **不删 Room 的 BookEntity**——保留进度/已完标记/章节覆盖，
                //    等同名同路径文件恢复时，下次扫描 upsert 会用 Room 里的旧进度覆盖回 index。
                val stale = index.values.filter {
                    it.path !in seen && (folderPath == null || it.path.isWithin(folderPath))
                }
                if (stale.isNotEmpty()) {
                    stale.forEach { index.remove(it.path) }
                    // 注意：不再调 dao.deleteByPaths(stale.paths)，BookEntity 持久保留。
                }
                if (upsertBatch.isNotEmpty()) {
                    upsertBatch.chunked(UPSERT_CHUNK_SIZE).forEach { runCatching { dao.upsertAll(it) } }
                }
                publishLocked()
            }
        }
    }

    private suspend fun loadLocked() {
        if (loaded) return
        val existingRows = withContext(Dispatchers.IO) {
            runCatching { dao.getAll() }.getOrElse { emptyList() }
                // Room 会长期保留已删除文件的进度，但浏览/阅读器索引不能把它当成现存文件。
                // 书架在 index 缺项时会用 fallbackBook(exists=false) 展示到“已移除”。
                .filter { File(it.path).isFile }
        }
        existingRows.forEach { row ->
            index[row.path] = row.toModel()
        }
        loaded = true
        publishLocked()
    }

    private suspend fun publishLocked() {
        _entries.value = index.values.sortedWith(
            compareBy<BookFile> { it.parentPath.lowercase() }
                .thenBy { it.title.lowercase() },
        )
    }

    private fun isUsableCoverFile(path: String?): Boolean = runCatching {
        if (path == null || path.isBlank()) return@runCatching false
        val file = File(path)
        file.isFile && file.length() > 0L
    }.getOrDefault(false)

    private fun createPdfCover(path: String, password: String?): String? = runCatching {
        val coverFile = File(coversDir, sha1(path) + ".jpg")
        val temporaryFile = File(coverFile.parentFile, "${coverFile.name}.tmp")
        val bitmap = PdfComicReader.renderPage(
            path = path,
            pageIndex = 0,
            targetWidthPx = PDF_COVER_WIDTH_PX,
            password = password,
        ) ?: return@runCatching null

        try {
            val compressed = temporaryFile.outputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, PDF_COVER_QUALITY, output)
            }
            check(compressed && temporaryFile.length() > 0L) {
                "Unable to encode PDF cover"
            }
            // rename 原子替换旧缓存，避免加载方读到写了一半的 JPG。
            Os.rename(temporaryFile.absolutePath, coverFile.absolutePath)
            coverFile.absolutePath.takeIf { coverFile.isFile && coverFile.length() > 0L }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
            if (temporaryFile.exists()) temporaryFile.delete()
        }
    }.getOrNull()

    private data class PdfCoverFailure(
        val size: Long,
        val dateModified: Long,
        val failedAt: Long,
    )

    private data class ScannedMetadata(
        val title: String,
        val author: String,
        val coverPath: String?,
    )

    private fun readMetadata(scanned: ScannedBook): ScannedMetadata {
        if (scanned.format == BookFormat.TXT) {
            return ScannedMetadata(
                title = scanned.displayName.substringBeforeLast('.'),
                author = "",
                coverPath = null,
            )
        }
        val metadata = runCatching { BookMetadataReader.readEpub(File(scanned.path)) }.getOrNull()
            ?: return ScannedMetadata(
                title = scanned.displayName.substringBeforeLast('.'),
                author = "",
                coverPath = null,
            )
        val coverPath = metadata.coverBytes?.let { bytes ->
            runCatching {
                val file = File(coversDir, sha1(scanned.path) + (metadata.coverExtension ?: ".jpg"))
                file.writeBytes(bytes)
                file.absolutePath
            }.getOrNull()
        }
        return ScannedMetadata(
            title = metadata.title.ifBlank { scanned.displayName.substringBeforeLast('.') },
            author = metadata.author,
            coverPath = coverPath,
        )
    }

    private companion object {
        const val ALL_ROOTS_KEY = "/"
        const val FOLDER_REFRESH_INTERVAL_MS = 15_000L
        const val FULL_REFRESH_INTERVAL_MS = 60_000L
        const val UPSERT_CHUNK_SIZE = 90
        const val PDF_COVER_WIDTH_PX = 480
        const val PDF_COVER_QUALITY = 85
        const val PDF_COVER_RETRY_INTERVAL_MS = 30 * 60_000L
        /** 文件指纹首尾各读这么多字节（4KB 足够稳定认出同一个文件）。 */
        const val FINGERPRINT_READ_BYTES = 4096
    }
}

internal data class ScannedBook(
    val path: String,
    val parentPath: String,
    val whitelistRoot: String,
    val displayName: String,
    val size: Long,
    val dateModified: Long,
    val noMediaHidden: Boolean,
) {
    val format: BookFormat get() = BookFormat.fromPath(path)
}

internal fun collectBooksInFolder(folderPath: String, whitelistRoot: String): List<ScannedBook> {
    val folder = File(folderPath)
    if (!folder.exists() || !folder.isDirectory) return emptyList()
    val results = ArrayList<ScannedBook>()
    walkBooksRecursive(folder, whitelistRoot, noMediaHidden = false, out = results)
    return results
}

private fun walkBooksRecursive(
    dir: File,
    whitelistRoot: String,
    noMediaHidden: Boolean,
    out: MutableList<ScannedBook>,
) {
    val children = dir.listFiles() ?: return
    val hidden = noMediaHidden || children.any {
        it.name.equals(".nomedia", ignoreCase = true)
    }
    for (f in children) {
        when {
            f.isDirectory -> walkBooksRecursive(f, whitelistRoot, hidden, out)

            f.isFile && isBookFile(f.name) -> out += ScannedBook(
                path = f.absolutePath,
                parentPath = f.parentFile?.absolutePath ?: dir.absolutePath,
                whitelistRoot = whitelistRoot,
                displayName = f.name,
                size = f.length(),
                dateModified = f.lastModified(),
                noMediaHidden = hidden,
            )
        }
    }
}

private fun isBookFile(name: String): Boolean {
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext == "txt" || ext == "epub" || ext == "pdf"
}

private fun normalizeRoot(path: String): String =
    File(path).absolutePath.trimEnd(File.separatorChar).ifEmpty { File.separator }

private fun outermostRoots(roots: Collection<String>): List<String> = roots
    .filter { it.isNotBlank() }
    .map(::normalizeRoot)
    .distinct()
    .filter { root ->
        roots.map(::normalizeRoot).none { other ->
            other != root && root.isWithin(other)
        }
    }

private fun String.isWithin(root: String): Boolean =
    this == root || startsWith(root.trimEnd(File.separatorChar) + File.separator)

private fun sha1(value: String): String =
    MessageDigest.getInstance("SHA-1")
        .digest(value.toByteArray())
        .joinToString(separator = "") { byte -> "%02x".format(byte) }

private fun BookEntity.toModel(): BookFile = BookFile(
    path = path,
    parentPath = parentPath,
    whitelistRoot = whitelistRoot,
    displayName = displayName,
    title = title,
    author = author,
    size = fileSize,
    dateModified = dateModified,
    coverCachePath = coverPath,
    formattedFileSize = Utils.formatFileSize(fileSize),
    noMediaHidden = noMediaHidden,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    percent = percent,
    lastOpenedAt = lastOpenedAt,
    finished = finished,
)

private fun BookFile.toEntity(): BookEntity = BookEntity(
    path = path,
    parentPath = parentPath,
    whitelistRoot = whitelistRoot,
    displayName = displayName,
    title = title,
    author = author,
    format = format.name,
    coverPath = coverCachePath,
    fileSize = size,
    dateModified = dateModified,
    noMediaHidden = noMediaHidden,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    percent = percent,
    lastOpenedAt = lastOpenedAt,
    finished = finished,
)
