package dev.anilbeesetti.nextplayer.feature.videopicker.screens.images

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.MediaLibraryTab
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.core.annotation.KoinViewModel

/** 图片页顶部 tab 的顺序状态，顺序持久化在偏好里。 */
@KoinViewModel
class LibraryTabsViewModel(
    private val preferencesRepository: PreferencesRepository,
) : ViewModel() {

    val tabOrder = preferencesRepository.applicationPreferences
        .map { MediaLibraryTab.sanitize(it.imageLibraryTabOrder) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            // 首帧就读已加载的真实顺序，而不是写死的 defaultOrder。否则首帧 order 先等于
            // [IMAGES, COMICS]，ImagesScreen 会先组合并绑定带 X 的 FAB，等真实顺序（如用户
            // 把 COMICS 排第一）发射后才切走，造成 X 按钮在漫画页「先显示后隐藏」地闪一下。
            initialValue = MediaLibraryTab.sanitize(
                preferencesRepository.applicationPreferences.value.imageLibraryTabOrder,
            ),
        )

    fun moveTab(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        viewModelScope.launch {
            preferencesRepository.updateApplicationPreferences { preferences ->
                val order = MediaLibraryTab.sanitize(preferences.imageLibraryTabOrder).toMutableList()
                if (fromIndex !in order.indices || toIndex !in order.indices) {
                    return@updateApplicationPreferences preferences
                }
                order.add(toIndex, order.removeAt(fromIndex))
                preferences.copy(imageLibraryTabOrder = order)
            }
        }
    }
}
