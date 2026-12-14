package dev.anilbeesetti.nextplayer.core.model

import kotlinx.serialization.Serializable

/** 音乐页顶部的 tab：音乐库 / 喜欢。 */
@Serializable
enum class MusicLibraryTab {
    LIBRARY,
    FAVORITES,
    ;

    companion object {
        val defaultOrder: List<MusicLibraryTab> = listOf(LIBRARY, FAVORITES)

        /** 去掉未知/重复项并补齐缺失项，保证顺序列表始终完整可用。 */
        fun sanitize(order: List<MusicLibraryTab>): List<MusicLibraryTab> {
            val distinct = order.distinct().filter { it in entries }
            return distinct + entries.filter { it !in distinct }
        }
    }
}

/** 最近一次音乐播放队列的来源，用于继续播放 FAB 重建正确队列。 */
@Serializable
enum class MusicPlaybackSource {
    LIBRARY,
    FAVORITES,
}
