package dev.anilbeesetti.nextplayer.settings.backup

import dev.anilbeesetti.nextplayer.core.database.entities.BookEntity
import dev.anilbeesetti.nextplayer.core.database.entities.BookPasswordEntity
import dev.anilbeesetti.nextplayer.core.database.entities.ComicProgressEntity
import dev.anilbeesetti.nextplayer.core.database.entities.MediumStateEntity
import kotlinx.serialization.Serializable

/** ZIP 备份 manifest：声明格式版本、创建时间和包含哪些 dataType 子包。 */
@Serializable
internal data class BackupManifest(
    val format: String = "nextplayer_full_backup",
    val version: Int = 1,
    val createdAt: String,
    val dataTypes: List<String>,
    val fileCounts: Map<String, Int>,
)

/**
 * 一次完整备份的全部数据快照（含 DataStore + Room 进度表 + 书架 + 设置）。
 * 所有表都可空，缺失的 dataType 导入时跳过，保证跨版本兼容。
 */
internal data class FullBackupSnapshot(
    val applicationPreferences: String? = null,
    val playerPreferences: String? = null,
    val readerSettings: String? = null,
    val customThemes: String? = null,
    val networkConnections: String? = null,
    val sshKeys: String? = null,
    val bookShelf: String? = null,
    // DataStore 里的阅读记录（书签 / 已读章节 / 搜索历史）
    val readingData: String? = null,
    // Room 进度表
    val mediaStates: String? = null,        // 视频/音乐进度 + 已完标记
    val comicProgress: String? = null,      // 漫画进度 + 已完标记
    val bookProgress: String? = null,       // 书籍进度 + 已完标记（BookEntity 部分字段）
    val bookPasswords: String? = null,      // 加密书籍密码
)

/** ZIP 里每个 dataType 对应的文件名。 */
internal object BackupFilenames {
    const val MANIFEST = "manifest.json"
    const val METADATA = "metadata.zip"

    val ALL = listOf(
        "settings.json",
        "reading_data.json",
        "media_state.json",
        "comic_progress.json",
        "book_progress.json",
        "book_password.json",
    )
}

/** BookEntity 备份专用快照（只拷进度/完成字段 + path，封面/author 等重扫即可）。 */
@Serializable
internal data class BookProgressRow(
    val path: String,
    val chapterIndex: Int = 0,
    val charOffset: Int = 0,
    val percent: Float = 0f,
    val finished: Boolean = false,
    val lastOpenedAt: Long = 0L,
)

fun BookEntity.toBackupRow(): BookProgressRow = BookProgressRow(
    path = path,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    percent = percent,
    finished = finished,
    lastOpenedAt = lastOpenedAt,
)

/** 从备份快照反向构造 BookEntity（title/author/size/cover 等字段用默认值，重扫会覆盖）。 */
internal fun BookProgressRow.toEntity(): BookEntity = BookEntity(
    path = path,
    whitelistRoot = "",
    fileName = path.substringAfterLast('/'),
    title = "",
    author = "",
    size = 0L,
    dateModified = 0L,
    coverExists = false,
    chapterIndex = chapterIndex,
    charOffset = charOffset,
    percent = percent,
    lastOpenedAt = lastOpenedAt,
    finished = finished,
)

@Serializable
internal data class MediumStateRow(
    val uriString: String,
    val playbackPosition: Long = 0,
    val audioTrackIndex: Int? = null,
    val subtitleTrackIndex: Int? = null,
    val lastPlayedTime: Long? = null,
    val duration: Long? = null,
    val externalSubs: String = "",
    val externalAudio: String = "",
    val videoScale: Float = 1f,
    val subtitleDelayMilliseconds: Long = 0,
    val subtitleSpeed: Float = 1f,
    val watched: Boolean = false,
)

fun MediumStateEntity.toBackupRow(): MediumStateRow = MediumStateRow(
    uriString = uriString,
    playbackPosition = playbackPosition,
    audioTrackIndex = audioTrackIndex,
    subtitleTrackIndex = subtitleTrackIndex,
    lastPlayedTime = lastPlayedTime,
    duration = duration,
    externalSubs = externalSubs,
    externalAudio = externalAudio,
    videoScale = videoScale,
    subtitleDelayMilliseconds = subtitleDelayMilliseconds,
    subtitleSpeed = subtitleSpeed,
    watched = watched,
)

internal fun MediumStateRow.toEntity(): MediumStateEntity = MediumStateEntity(
    uriString = uriString,
    playbackPosition = playbackPosition,
    audioTrackIndex = audioTrackIndex,
    subtitleTrackIndex = subtitleTrackIndex,
    lastPlayedTime = lastPlayedTime,
    duration = duration,
    externalSubs = externalSubs,
    externalAudio = externalAudio,
    videoScale = videoScale,
    subtitleDelayMilliseconds = subtitleDelayMilliseconds,
    subtitleSpeed = subtitleSpeed,
    watched = watched,
)

@Serializable
internal data class ComicProgressRow(
    val path: String,
    val lastPage: Int,
    val readingDirection: String,
    val updatedAt: Long = 0L,
    val watched: Boolean = false,
)

fun ComicProgressEntity.toBackupRow(): ComicProgressRow = ComicProgressRow(
    path = path,
    lastPage = lastPage,
    readingDirection = readingDirection,
    updatedAt = updatedAt,
    watched = watched,
)

internal fun ComicProgressRow.toEntity(): ComicProgressEntity = ComicProgressEntity(
    path = path,
    lastPage = lastPage,
    readingDirection = readingDirection,
    updatedAt = updatedAt,
    watched = watched,
)

@Serializable
internal data class BookPasswordRow(
    val path: String,
    val password: String,
    val fingerprint: String? = null,
)

fun BookPasswordEntity.toBackupRow(): BookPasswordRow = BookPasswordRow(
    path = path,
    password = password,
    fingerprint = fingerprint,
)

internal fun BookPasswordRow.toEntity(): BookPasswordEntity = BookPasswordEntity(
    path = path,
    password = password,
    fingerprint = fingerprint,
)
