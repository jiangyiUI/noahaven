package dev.anilbeesetti.nextplayer.feature.player.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 进程内是否存在由音乐页发起的播放；队列本身仍由 Media3 PlayerService 管理。 */
object MusicPlaybackSession {
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    fun request() {
        _active.value = true
    }

    fun clear() {
        _active.value = false
    }
}
