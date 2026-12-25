package dev.anilbeesetti.nextplayer.core.domain

import android.content.Context
import android.net.Uri
import dev.anilbeesetti.nextplayer.core.common.di.DiQualifiers
import dev.anilbeesetti.nextplayer.core.common.extensions.getPath
import dev.anilbeesetti.nextplayer.core.data.repository.MediaRepository
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.MediaViewMode
import dev.anilbeesetti.nextplayer.core.model.Video
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Factory
import org.koin.core.annotation.Named

@Factory
class GetSortedPlaylistUseCase(
    private val getSortedVideosUseCase: GetSortedVideosUseCase,
    private val preferencesRepository: PreferencesRepository,
    private val mediaRepository: MediaRepository,
    private val context: Context,
    @Named(DiQualifiers.DEFAULT_DISPATCHER) private val defaultDispatcher: CoroutineDispatcher,
) {

    suspend operator fun invoke(uri: Uri): List<Video> = withContext(context = defaultDispatcher) {
        // file:// uris from the filesystem index resolve directly; for content uris whose DATA
        // column is unavailable on newer Android versions, fall back to the media repository.
        val path = context.getPath(uri = uri)
            ?: mediaRepository.getVideoByUri(uri = uri.toString())?.path
            ?: return@withContext emptyList()
        val parent = File(path).parent ?: return@withContext emptyList()
        val preferences = preferencesRepository.applicationPreferences.first()

        // The playlist must match the order of the list the video was launched from.
        when (preferences.mediaViewMode) {
            MediaViewMode.FOLDER_TREE,
            MediaViewMode.FOLDERS,
            -> {
                // Both folder views show the videos directly inside the current folder level;
                // the tree's subfolder videos belong to their own expanded level.
                val scopedVideos = getSortedVideosUseCase(parent).first()
                scopedVideos.filter { it.parentPath == parent }.ifEmpty {
                    // Never collapse to a one-item queue because of a path-format mismatch:
                    // the prefix-scoped list still contains every video under this folder.
                    scopedVideos
                }
            }

            MediaViewMode.VIDEOS -> {
                // Videos mode shows a single global list across all storage; play in that order.
                getSortedVideosUseCase().first()
            }
        }
    }
}
