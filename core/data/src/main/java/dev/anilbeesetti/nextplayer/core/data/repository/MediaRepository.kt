package dev.anilbeesetti.nextplayer.core.data.repository

import android.net.Uri
import dev.anilbeesetti.nextplayer.core.data.models.VideoState
import dev.anilbeesetti.nextplayer.core.model.Folder
import dev.anilbeesetti.nextplayer.core.model.MediaInfo
import dev.anilbeesetti.nextplayer.core.model.Video
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Repository for accessing media (videos and folders) and managing video playback state.
 *
 * All methods that take a `folderPath` parameter will return media recursively
 * from that path and all its subdirectories.
 */
interface MediaRepository {

    /**
     * Observes all unique folders containing videos under the given path.
     *
     * @param folderPath The root path to search for videos, or null to scan all storage volumes.
     * @return A flow of folder lists.
     */
    fun observeFolders(folderPath: String? = null): Flow<List<Folder>>

    /** Observes all unique folders containing audio files (used by the music library settings). */
    fun observeAudioFolders(folderPath: String? = null): Flow<List<Folder>>

    /**
     * Observes all videos under the given path recursively.
     *
     * @param folderPath The root path to search for videos, or null to scan all storage volumes.
     * @return A flow of video lists.
     */
    fun observeVideos(folderPath: String? = null): Flow<List<Video>>

    fun observePlaybackHistory(): Flow<List<Video>>
    fun observeTrashVideos(): Flow<List<Video>>

    /**
     * 观察所有媒体的播放位置（含音频），uri -> playbackPosition。
     * 音乐库用它给封面画进度条；不支持实现时返回空表即可。
     */
    fun observePlaybackPositions(): Flow<Map<String, Long>> = emptyFlow()

    /** 观察所有已手动/自动标记为已看的视频和音频 uri。 */
    fun observeWatchedUris(): Flow<Set<String>> = emptyFlow()

    /**
     * Fetches all unique folders containing videos under the given path (one-shot).
     *
     * @param folderPath The root path to search for videos, or null to scan all storage volumes.
     * @return List of folders.
     */
    suspend fun fetchFolders(folderPath: String? = null): List<Folder>

    /**
     * Fetches all videos under the given path recursively (one-shot).
     *
     * @param folderPath The root path to search for videos, or null to scan all storage volumes.
     * @return List of videos.
     */
    suspend fun fetchVideos(folderPath: String? = null): List<Video>

    suspend fun getVideoByUri(uri: String): Video?
    suspend fun getVideoState(uri: String): VideoState?
    suspend fun getMediaInfo(uri: String): MediaInfo?
    suspend fun clearPlaybackHistory()

    // 只移除播放历史记录，不影响文件本身
    suspend fun removePlaybackHistory(uris: List<String>)

    /** 重命名/移动换了 uri 后，把播放进度和历史记录迁到新 uri（默认空实现，供测试替身使用）。 */
    suspend fun movePlaybackState(fromUri: String, toUri: String) {}
    suspend fun updateMediumLastPlayedTime(
        uri: String,
        lastPlayedTime: Long,
        duration: Long? = null,
    )
    suspend fun updateMediumPosition(uri: String, position: Long)

    /** 手动批量设置视频/音频完成状态；标为未看时同时清零进度并移除播放历史。 */
    suspend fun setMediumWatched(uris: Collection<String>, watched: Boolean) = Unit

    /** 更新播放位置，并在达到阈值或自然播完时保留“已看完”标记。 */
    suspend fun updateMediumPlaybackPosition(
        uri: String,
        position: Long,
        duration: Long? = null,
        markAsWatched: Boolean = false,
        updatePosition: Boolean = true,
    ) {
        if (updatePosition) updateMediumPosition(uri = uri, position = position)
    }

    suspend fun updateMediumAudioTrack(uri: String, audioTrackIndex: Int)
    suspend fun updateMediumSubtitleTrack(uri: String, subtitleTrackIndex: Int)
    suspend fun updateMediumZoom(uri: String, zoom: Float)
    suspend fun addExternalAudioToMedium(uri: String, audioUri: Uri)
    suspend fun addExternalSubtitleToMedium(uri: String, subtitleUri: Uri)
    suspend fun updateSubtitleDelay(uri: String, delay: Long)
    suspend fun updateSubtitleSpeed(uri: String, speed: Float)
}
