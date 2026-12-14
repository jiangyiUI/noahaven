package dev.anilbeesetti.nextplayer.core.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector

object TopLevelFabKey {
    const val MEDIA = "media"
    const val MUSIC = "music"
    const val IMAGES = "images"
    const val BOOKS = "books"
    const val PLAYLISTS = "playlists"
    const val MORE = "more"
}

data class TopLevelFabState(
    val icon: ImageVector,
    val onClick: () -> Unit,
    val visible: Boolean = true,
    val upFocusRequester: FocusRequester = FocusRequester.Default,
    /** 次要 FAB（渲染在主 FAB 上方），不需要时为 null。 */
    val secondary: TopLevelFabSecondary? = null,
)

/**
 * 次要 FAB 描述。icon 用 drawable 资源 id（而非 ImageVector），以便使用非 Material 图标。
 */
data class TopLevelFabSecondary(
    val iconRes: Int,
    val onClick: () -> Unit,
)

val LocalTopLevelFabSetter = compositionLocalOf<(String, TopLevelFabState?) -> Unit> { { _, _ -> } }
val LocalTopLevelBottomBarVisibleSetter = compositionLocalOf<(Boolean) -> Unit> { {} }

/** 当前底部导航选中的顶层路由；用于区分进入下级页面与切换到其他顶部 Tab。 */
val LocalCurrentTopLevelRoute = compositionLocalOf<Any?> { null }

/** 当前顶层返回栈栈顶路由；null 表示未提供。 */
val LocalCurrentTopLevelStackRoute = compositionLocalOf<Any?> { null }

@Composable
fun BindTopLevelBottomBarVisible(visible: Boolean) {
    val setter = LocalTopLevelBottomBarVisibleSetter.current

    DisposableEffect(
        key1 = visible,
        key2 = setter,
    ) {
        setter(visible)
        onDispose { setter(true) }
    }
}

@Composable
fun BindTopLevelFab(
    key: String,
    icon: ImageVector,
    visible: Boolean = true,
    upFocusRequester: FocusRequester = FocusRequester.Default,
    secondaryIconRes: Int? = null,
    secondaryOnClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val setter = LocalTopLevelFabSetter.current
    val currentOnClick = rememberUpdatedState(newValue = onClick)
    val currentSecondaryOnClick = rememberUpdatedState(newValue = secondaryOnClick)

    DisposableEffect(
        key,
        icon,
        visible,
        upFocusRequester,
        setter,
        secondaryIconRes,
        secondaryOnClick,
    ) {
        setter(
            key,
            TopLevelFabState(
                icon = icon,
                onClick = { currentOnClick.value() },
                visible = visible,
                upFocusRequester = upFocusRequester,
                secondary = secondaryIconRes?.let { res ->
                    currentSecondaryOnClick.value?.let { onClick ->
                        TopLevelFabSecondary(
                            iconRes = res,
                            onClick = { onClick() },
                        )
                    }
                },
            ),
        )
        onDispose {
            setter(
                key,
                null,
            )
        }
    }
}
