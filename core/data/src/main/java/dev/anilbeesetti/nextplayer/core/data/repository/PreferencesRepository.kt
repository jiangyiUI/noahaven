package dev.anilbeesetti.nextplayer.core.data.repository

import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.MusicPlaybackSource
import dev.anilbeesetti.nextplayer.core.model.PlayerPreferences
import kotlinx.coroutines.flow.StateFlow

interface PreferencesRepository {

    /**
     * Stream of [ApplicationPreferences].
     */
    val applicationPreferences: StateFlow<ApplicationPreferences>

    /** 直接读取一次已落盘的应用偏好，避免进程刚启动时 StateFlow 仍停留在默认初始值。 */
    suspend fun getApplicationPreferences(): ApplicationPreferences

    /**
     * Stream of [PlayerPreferences].
     */
    val playerPreferences: StateFlow<PlayerPreferences>

    suspend fun updateApplicationPreferences(
        transform: suspend (ApplicationPreferences) -> ApplicationPreferences,
    )

    suspend fun updatePlayerPreferences(transform: suspend (PlayerPreferences) -> PlayerPreferences)

    /** 删除书籍文件/进度时，同步清除 PDF 恢复位置、待换算百分比和继续阅读指针；保留书签。 */
    suspend fun clearPdfReadingPosition(path: String) {
        updateApplicationPreferences { preferences ->
            val hasPdfPosition = path in preferences.bookPdfPositions ||
                path in preferences.bookPendingPercent
            val hasLastViewed = preferences.lastViewedBookPath == path ||
                preferences.lastViewedShelfBookPath == path ||
                preferences.lastViewedBrowseBookPath == path
            if (!hasPdfPosition && !hasLastViewed) {
                preferences
            } else {
                preferences.copy(
                    bookPdfPositions = preferences.bookPdfPositions - path,
                    bookPendingPercent = preferences.bookPendingPercent - path,
                    lastViewedBookPath = if (preferences.lastViewedBookPath == path) {
                        null
                    } else {
                        preferences.lastViewedBookPath
                    },
                    lastViewedShelfBookPath = if (preferences.lastViewedShelfBookPath == path) {
                        null
                    } else {
                        preferences.lastViewedShelfBookPath
                    },
                    lastViewedBrowseBookPath = if (preferences.lastViewedBrowseBookPath == path) {
                        null
                    } else {
                        preferences.lastViewedBrowseBookPath
                    },
                )
            }
        }
    }

    /** 批量加入喜欢；已存在的路径保留原加入时间。 */
    suspend fun addMusicFavorites(paths: Collection<String>) {
        val validPaths = paths.filter { it.isNotBlank() }.toSet()
        if (validPaths.isEmpty()) return
        updateApplicationPreferences { preferences ->
            val now = System.currentTimeMillis()
            val favorites = preferences.musicFavorites.toMutableMap()
            validPaths.forEach { path -> favorites.putIfAbsent(path, now) }
            preferences.copy(musicFavorites = favorites)
        }
    }

    /** 正式取消喜欢；撤销期间由页面保存待移除集合，不调用此方法。 */
    suspend fun removeMusicFavorites(paths: Collection<String>) {
        val pathsToRemove = paths.toSet()
        if (pathsToRemove.isEmpty()) return
        updateApplicationPreferences { preferences ->
            if (preferences.musicFavorites.keys.none { it in pathsToRemove }) {
                preferences
            } else {
                preferences.copy(
                    musicFavorites = preferences.musicFavorites - pathsToRemove,
                )
            }
        }
    }

    /** 文件改名或移动后迁移喜欢记录；目标已有记录时保留较早的加入时间。 */
    suspend fun moveMusicFavorite(oldPath: String, newPath: String) {
        if (oldPath.isBlank() || newPath.isBlank() || oldPath == newPath) return
        updateApplicationPreferences { preferences ->
            val favorites = preferences.musicFavorites
            val addedAt = favorites[oldPath] ?: return@updateApplicationPreferences preferences
            val existingAddedAt = favorites[newPath]
            preferences.copy(
                musicFavorites = favorites - oldPath + (
                    newPath to minOf(addedAt, existingAddedAt ?: Long.MAX_VALUE)
                    ),
            )
        }
    }

    suspend fun setLastMusicPlaybackSource(source: MusicPlaybackSource) {
        updateApplicationPreferences { preferences ->
            if (preferences.lastMusicPlaybackSource == source) {
                preferences
            } else {
                preferences.copy(lastMusicPlaybackSource = source)
            }
        }
    }

    suspend fun resetPreferences()
}
