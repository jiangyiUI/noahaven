package dev.anilbeesetti.nextplayer.feature.player.service

import androidx.media3.common.Player
import dev.anilbeesetti.nextplayer.feature.player.extensions.isMusicSession
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/** 进程内是否存在由音乐页发起的播放；队列本身仍由 Media3 PlayerService 管理。 */
object MusicPlaybackSession {
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _deletedMediaIds = MutableSharedFlow<List<String>>(extraBufferCapacity = 16)
    val deletedMediaIds: SharedFlow<List<String>> = _deletedMediaIds.asSharedFlow()

    fun notifyDeleted(mediaIds: Collection<String>) {
        if (mediaIds.isNotEmpty()) _deletedMediaIds.tryEmit(mediaIds.distinct())
    }

    fun request() {
        _active.value = true
    }

    fun clear() {
        _active.value = false
    }

    /**
     * 用现有队列恢复标记。控制器刚连接或切歌时，currentMediaItem 可能暂时为空；
     * 只有明确拿到音乐媒体项才恢复，空队列不能据此认定会话已经结束。
     */
    fun restoreFrom(player: Player) {
        val hasMusicItem = (0 until player.mediaItemCount).any { index ->
            player.getMediaItemAt(index).mediaMetadata.isMusicSession
        }
        if (hasMusicItem) request()
    }
}
