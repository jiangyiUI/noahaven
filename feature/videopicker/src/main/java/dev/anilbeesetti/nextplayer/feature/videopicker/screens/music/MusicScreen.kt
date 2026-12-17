package dev.anilbeesetti.nextplayer.feature.videopicker.screens.music

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.common.extensions.hasAllFilesAccess
import dev.anilbeesetti.nextplayer.core.common.extensions.openAllFilesAccessSettings
import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.AudioFile
import dev.anilbeesetti.nextplayer.core.model.MusicLibraryTab
import dev.anilbeesetti.nextplayer.core.model.PlaylistSummary
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.BindTopLevelBottomBarVisible
import dev.anilbeesetti.nextplayer.core.ui.components.BindTopLevelFab
import dev.anilbeesetti.nextplayer.core.ui.components.LocalCurrentTopLevelRoute
import dev.anilbeesetti.nextplayer.core.ui.components.LocalCurrentTopLevelStackRoute
import dev.anilbeesetti.nextplayer.core.ui.components.LocalNavigationBottomPadding
import dev.anilbeesetti.nextplayer.core.ui.components.NextTopAppBar
import dev.anilbeesetti.nextplayer.core.ui.components.TopLevelFabKey
import dev.anilbeesetti.nextplayer.core.ui.composables.AllFilesAccessView
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.extensions.copy
import dev.anilbeesetti.nextplayer.feature.player.service.MusicPlaybackSession
import dev.anilbeesetti.nextplayer.feature.player.ui.MusicMiniPlayer
import dev.anilbeesetti.nextplayer.feature.player.ui.MusicMiniPlayerHeight
import dev.anilbeesetti.nextplayer.feature.videopicker.composables.CenterCircularProgressBar
import dev.anilbeesetti.nextplayer.feature.videopicker.composables.MusicLibraryTabRow
import dev.anilbeesetti.nextplayer.feature.videopicker.composables.MusicView
import dev.anilbeesetti.nextplayer.feature.videopicker.composables.NoMusicFound
import dev.anilbeesetti.nextplayer.feature.videopicker.composables.QuickSettingsDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.composables.RenameDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.navigation.FavoriteMusicSearchRoute
import dev.anilbeesetti.nextplayer.feature.videopicker.navigation.MusicRoute
import dev.anilbeesetti.nextplayer.feature.videopicker.navigation.MusicSearchRoute
import dev.anilbeesetti.nextplayer.feature.videopicker.navigation.PendingMusicFolder
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.AddToPlaylistState
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.DeleteConfirmationDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.PlaylistTargetDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.SelectionActionsSheet
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.TransferFlowState
import dev.anilbeesetti.nextplayer.feature.videopicker.screens.mediapicker.TransferProgressDialog
import dev.anilbeesetti.nextplayer.feature.videopicker.state.SelectionItem
import dev.anilbeesetti.nextplayer.feature.videopicker.state.isFileSystemItem
import dev.anilbeesetti.nextplayer.feature.videopicker.state.rememberSelectionManager
import java.io.File
import kotlinx.coroutines.launch

private const val SWIPE_THRESHOLD_FRACTION = 0.15f
private val TAB_SWITCH_EASING = CubicBezierEasing(0.3f, 0.7f, 0.5f, 1f)
private const val TAB_EXIT_DURATION_MILLIS = 180
private const val TAB_ENTER_DURATION_MILLIS = 220

@Composable
fun MusicScreen(viewModel: MusicViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle(
        minActiveState = Lifecycle.State.RESUMED,
    )
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val addToPlaylistState by viewModel.addToPlaylistState.collectAsStateWithLifecycle()
    val transferFlowState by viewModel.transferFlowState.collectAsStateWithLifecycle()
    val favoriteAudios by viewModel.favoriteAudios.collectAsStateWithLifecycle()
    val favoritePreferences by viewModel.favoritePreferences.collectAsStateWithLifecycle()
    val pendingFavoriteRemovals by viewModel.pendingFavoriteRemovalPaths.collectAsStateWithLifecycle()
    val favoriteRemovalMessage by viewModel.favoriteRemovalMessage.collectAsStateWithLifecycle()
    val tabOrder by viewModel.tabOrder.collectAsStateWithLifecycle()
    val orderedTabs = remember(tabOrder) { MusicLibraryTab.sanitize(tabOrder) }
    val context = LocalContext.current
    var hasStorageAccess by remember { mutableStateOf(context.hasAllFilesAccess()) }
    var wasStorageAccessGranted by remember { mutableStateOf(hasStorageAccess) }
    var selectedTabName by rememberSaveable { mutableStateOf("") }
    val selectedTab = MusicLibraryTab.entries.firstOrNull { it.name == selectedTabName }
        ?.takeIf { it in orderedTabs } ?: orderedTabs.first()
    val currentTopLevelRoute = LocalCurrentTopLevelRoute.current
    val currentStackRoute = LocalCurrentTopLevelStackRoute.current
    val latestTopLevelRoute by rememberUpdatedState(currentTopLevelRoute)
    val currentIndex = orderedTabs.indexOf(selectedTab)
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    var containerWidth by remember { mutableIntStateOf(0) }
    var enteringDirection by remember { mutableStateOf(0) }
    var isSwitching by remember { mutableStateOf(false) }

    fun switchTo(targetIndex: Int, direction: Int) {
        val targetTab = orderedTabs.getOrNull(targetIndex)
        if (isSwitching || containerWidth == 0 || targetTab == null) return
        isSwitching = true
        scope.launch {
            offsetX.animateTo(
                targetValue = -direction * containerWidth.toFloat(),
                animationSpec = tween(TAB_EXIT_DURATION_MILLIS, easing = TAB_SWITCH_EASING),
            )
            enteringDirection = direction
            if (selectedTab == MusicLibraryTab.FAVORITES) {
                viewModel.onAction(MusicAction.CommitFavoriteRemovals)
            }
            selectedTabName = targetTab.name
        }
    }

    LaunchedEffect(selectedTab) {
        val direction = enteringDirection
        if (direction != 0) {
            enteringDirection = 0
            if (containerWidth == 0) {
                offsetX.snapTo(0f)
            } else {
                offsetX.snapTo(direction * containerWidth.toFloat())
                offsetX.animateTo(0f, tween(TAB_ENTER_DURATION_MILLIS, easing = TAB_SWITCH_EASING))
            }
        }
        isSwitching = false
    }

    LaunchedEffect(currentTopLevelRoute, currentStackRoute, selectedTab) {
        val remainsOnMusicSearch = currentStackRoute is MusicSearchRoute ||
            currentStackRoute is FavoriteMusicSearchRoute
        val leftMusicPage = currentTopLevelRoute != MusicRoute ||
            (currentStackRoute != MusicRoute && !remainsOnMusicSearch)
        if (leftMusicPage && selectedTab == MusicLibraryTab.FAVORITES) {
            viewModel.onAction(MusicAction.CommitFavoriteRemovals)
        }
    }

    DisposableEffect(selectedTab) {
        onDispose {
            val activity = context as? Activity
            val changingConfigurations = activity?.isChangingConfigurations == true
            if (
                selectedTab == MusicLibraryTab.FAVORITES &&
                (latestTopLevelRoute != MusicRoute || activity?.isFinishing == true) &&
                !changingConfigurations
            ) {
                viewModel.onAction(MusicAction.CommitFavoriteRemovals)
            }
        }
    }

    LifecycleResumeEffect(key1 = Unit) {
        val granted = context.hasAllFilesAccess()
        hasStorageAccess = granted
        if (granted) {
            // 从后台恢复（含在第三方改完文件后回来）时强制刷新当前文件夹，去掉已不存在的文件
            viewModel.refreshOnResume()
            if (!wasStorageAccessGranted) {
                viewModel.onAction(MusicAction.OnPermissionAccepted)
            }
        }
        wasStorageAccessGranted = granted
        onPauseOrDispose {}
    }

    // 从搜索页点击文件夹返回时，直接进入该目录
    LifecycleResumeEffect(key1 = Unit) {
        PendingMusicFolder.consume()?.let { path ->
            viewModel.onAction(MusicAction.OnFolderClick(folderPath = path))
        }
        onPauseOrDispose {}
    }

    LaunchedEffect(hasStorageAccess) {
        if (!hasStorageAccess) context.openAllFilesAccessSettings()
    }

    MusicScreenContent(
        state = state,
        playlists = playlists,
        addToPlaylistState = addToPlaylistState,
        transferFlowState = transferFlowState,
        favoriteAudios = favoriteAudios,
        favoritePreferences = favoritePreferences,
        pendingFavoriteRemovalPaths = pendingFavoriteRemovals,
        favoriteRemovalMessage = favoriteRemovalMessage,
        tabOrder = orderedTabs,
        selectedTab = selectedTab,
        onTabSelected = { tab ->
            val targetIndex = orderedTabs.indexOf(tab)
            if (targetIndex >= 0 && targetIndex != currentIndex) {
                switchTo(targetIndex, if (targetIndex > currentIndex) 1 else -1)
            }
        },
        contentModifier = Modifier.graphicsLayer { translationX = offsetX.value },
        isTabSwitching = isSwitching,
        onContainerWidthChanged = { containerWidth = it },
        onSwipeTab = { direction -> switchTo(currentIndex + direction, direction) },
        onAction = viewModel::onAction,
        hasStorageAccess = hasStorageAccess,
        onAllFilesAccessGranted = {
            hasStorageAccess = true
            wasStorageAccessGranted = true
            viewModel.onAction(MusicAction.OnPermissionAccepted)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicScreenContent(
    state: MusicUiState,
    playlists: List<PlaylistSummary> = emptyList(),
    addToPlaylistState: AddToPlaylistState = AddToPlaylistState(),
    transferFlowState: TransferFlowState = TransferFlowState.Idle,
    favoriteAudios: List<AudioFile> = emptyList(),
    favoritePreferences: ApplicationPreferences = ApplicationPreferences(),
    pendingFavoriteRemovalPaths: Set<String> = emptySet(),
    favoriteRemovalMessage: FavoriteRemovalMessage? = null,
    tabOrder: List<MusicLibraryTab> = MusicLibraryTab.defaultOrder,
    selectedTab: MusicLibraryTab = MusicLibraryTab.LIBRARY,
    onTabSelected: (MusicLibraryTab) -> Unit = {},
    contentModifier: Modifier = Modifier,
    isTabSwitching: Boolean = false,
    onContainerWidthChanged: (Int) -> Unit = {},
    onSwipeTab: (Int) -> Unit = {},
    onAction: (MusicAction) -> Unit = {},
    hasStorageAccess: Boolean = true,
    onAllFilesAccessGranted: () -> Unit = {},
) {
    val context = LocalContext.current
    val openStorageSettings = { context.openAllFilesAccessSettings() }
    // 文件夹层和音频层各自持有滚动状态：进入目录从顶部开始，返回时文件夹列表仍停在原位置
    val folderGridState = rememberLazyGridState()
    val audioGridState = remember(state.folderPath) { LazyGridState() }
    val lazyGridState = if (state.folderPath == null) folderGridState else audioGridState
    val navigationBottomPadding = LocalNavigationBottomPadding.current
    val musicSessionActive by MusicPlaybackSession.active.collectAsStateWithLifecycle()
    val selectionManager = rememberSelectionManager()
    val contentFocusRequester = remember { FocusRequester() }
    var showQuickSettingsDialog by rememberSaveable { mutableStateOf(value = false) }
    var renameAudioUri by rememberSaveable { mutableStateOf<String?>(value = null) }
    var renameFolderPath by rememberSaveable { mutableStateOf<String?>(value = null) }
    var showDeleteConfirmation by rememberSaveable { mutableStateOf(value = false) }
    val favoriteMode = selectedTab == MusicLibraryTab.FAVORITES
    val currentAudios = if (favoriteMode) favoriteAudios else state.audios
    val currentPreferences = if (favoriteMode) favoritePreferences else state.preferences

    LaunchedEffect(selectedTab) {
        selectionManager.exitSelectionMode()
    }

    BindTopLevelBottomBarVisible(
        visible = (favoriteMode || state.folderPath == null) && !selectionManager.isInSelectionMode,
    )

    val showMiniPlayer = musicSessionActive && !selectionManager.isInSelectionMode

    if (favoriteMode || state.folderPath == null) {
        BindTopLevelFab(
            key = TopLevelFabKey.MUSIC,
            icon = NextIcons.Play,
            visible = !showMiniPlayer,
            onClick = {
                onAction(
                    if (favoriteMode) {
                        MusicAction.OnPlayAllFavoritesClick
                    } else {
                        MusicAction.OnPlayAllClick
                    },
                )
            },
        )
    }

    val selectedItemsSize = selectionManager.selectionItems.size
    val totalItemsSize = if (favoriteMode) {
        favoriteAudios.size
    } else {
        state.folders.size + state.audios.size
    }
    // 仅选中单个音频时支持重命名
    val singleSelectedAudio = selectionManager.selectionItems
        .singleOrNull()
        ?.takeIf { it is SelectionItem.Video }
        ?.let { item -> state.audios.firstOrNull { it.uriString == item.id } }
    val allSelectedWatched = selectionManager.selectionItems.isNotEmpty() &&
        selectionManager.selectionItems.all { it is SelectionItem.Video && it.watched }
    val toggleWatchedLabelRes = if (allSelectedWatched) {
        R.string.media_mark_unlistened
    } else {
        R.string.media_mark_listened
    }

    Scaffold(
        topBar = {
            NextTopAppBar(
                title = {
                    when {
                        selectionManager.isInSelectionMode -> Text(text = "")
                        favoriteMode || state.folderPath == null -> MusicLibraryTabRow(
                            tabs = tabOrder,
                            selectedTab = selectedTab,
                            onTabSelected = onTabSelected,
                            onMoveTab = { from, to ->
                                onAction(MusicAction.MoveTab(from, to))
                            },
                        )

                        else -> Text(
                            text = state.folderName ?: stringResource(R.string.music),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                },
                navigationIcon = {
                    if (selectionManager.isInSelectionMode) {
                        Row(
                            modifier = Modifier
                                .clip(shape = CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .clickable { selectionManager.exitSelectionMode() }
                                .padding(8.dp)
                                .padding(end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = NextIcons.Close,
                                contentDescription = stringResource(id = R.string.navigate_up),
                            )
                            Text(
                                text = stringResource(
                                    R.string.m_n_selected,
                                    selectedItemsSize,
                                    totalItemsSize,
                                ),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    } else if (!favoriteMode && state.folderName != null) {
                        FilledTonalIconButton(
                            onClick = { onAction(MusicAction.OnNavigateUpClick) },
                        ) {
                            Icon(
                                imageVector = NextIcons.ArrowBack,
                                contentDescription = stringResource(id = R.string.navigate_up),
                            )
                        }
                    }
                },
                actions = {
                    if (selectionManager.isInSelectionMode) {
                        FilledTonalIconButton(
                            onClick = {
                                if (selectedItemsSize != totalItemsSize) {
                                    val items = buildList {
                                        if (!favoriteMode) {
                                            state.folders.forEach {
                                                add(
                                                    SelectionItem.Folder(
                                                        name = it.name,
                                                        path = it.path,
                                                    ),
                                                )
                                            }
                                        }
                                        currentAudios.forEach { add(it.toSelectionItem()) }
                                    }
                                    selectionManager.selectAll(items)
                                } else {
                                    selectionManager.exitSelectionMode()
                                }
                            },
                        ) {
                            Icon(
                                imageVector = if (selectedItemsSize != totalItemsSize) {
                                    NextIcons.SelectAll
                                } else {
                                    NextIcons.DeselectAll
                                },
                                contentDescription = if (selectedItemsSize != totalItemsSize) {
                                    stringResource(R.string.select_all)
                                } else {
                                    stringResource(R.string.deselect_all)
                                },
                            )
                        }
                    } else {
                        IconButton(onClick = {
                            onAction(MusicAction.OnSearchClick(favoriteOnly = favoriteMode))
                        }) {
                            Icon(
                                imageVector = NextIcons.Search,
                                contentDescription = stringResource(id = R.string.search),
                            )
                        }
                        IconButton(onClick = { showQuickSettingsDialog = true }) {
                            Icon(
                                imageVector = NextIcons.DashBoard,
                                contentDescription = stringResource(id = R.string.menu),
                            )
                        }
                        IconButton(onClick = { onAction(MusicAction.OnSettingsClick) }) {
                            Icon(
                                imageVector = NextIcons.Settings,
                                contentDescription = stringResource(id = R.string.settings),
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            SelectionActionsSheet(
                show = selectionManager.isInSelectionMode &&
                    selectionManager.selectionItems.isNotEmpty(),
                contentFocusRequester = contentFocusRequester,
                showRenameAction = !favoriteMode && (
                    singleSelectedAudio != null ||
                        selectionManager.isSingleFolderSelected
                    ),
                showInfoAction = false,
                showHideAction = false,
                showMoveAction = !favoriteMode,
                showDeleteAction = !favoriteMode,
                showShareAction = !favoriteMode,
                showCopyAction = !favoriteMode,
                showToggleFinishedAction = !favoriteMode &&
                    selectionManager.selectionItems.isNotEmpty(),
                toggleFinishedLabelRes = toggleWatchedLabelRes,
                showFavoriteAction = favoriteMode ||
                    selectionManager.selectionItems.any { it is SelectionItem.Video },
                favoriteLabelRes = if (favoriteMode) {
                    R.string.remove_from_favorites
                } else {
                    R.string.add_to_favorites
                },
                onFavoriteAction = {
                    val items = selectionManager.selectionItems
                    if (favoriteMode) {
                        onAction(
                            MusicAction.SetFavoritePendingRemoval(
                                paths = items.filterIsInstance<SelectionItem.Video>()
                                    .map { it.path },
                            ),
                        )
                    } else {
                        onAction(MusicAction.AddToFavorites(items))
                    }
                    selectionManager.exitSelectionMode()
                },
                onToggleFinishedAction = {
                    onAction(
                        MusicAction.SetSelectedWatched(
                            items = selectionManager.selectionItems,
                            watched = !allSelectedWatched,
                        ),
                    )
                    selectionManager.exitSelectionMode()
                },
                onPlayAction = {
                    onAction(
                        MusicAction.PlaySelected(
                            items = selectionManager.selectionItems,
                            fromFavorites = favoriteMode,
                        ),
                    )
                    selectionManager.exitSelectionMode()
                },
                onAddToPlaylistAction = {
                    onAction(MusicAction.ShowAddToPlaylist(selectionManager.selectionItems))
                },
                onRenameAction = {
                    val folder = selectionManager.singleSelectedFolder
                    if (folder != null) {
                        renameFolderPath = folder.path
                    } else {
                        renameAudioUri = singleSelectedAudio?.uriString
                    }
                },
                onShareAction = {
                    onAction(MusicAction.ShareSelected(selectionManager.selectionItems))
                },
                onCopyAction = {
                    onAction(MusicAction.CopySelected(selectionManager.selectionItems))
                    selectionManager.exitSelectionMode()
                },
                onMoveAction = {
                    onAction(MusicAction.MoveSelected(selectionManager.selectionItems))
                    selectionManager.exitSelectionMode()
                },
                onInfoAction = {},
                onHideAction = {},
                onDeleteAction = { showDeleteConfirmation = true },
            )
        },
        floatingActionButton = {
            if (!favoriteMode && state.folderPath != null &&
                !selectionManager.isInSelectionMode && !showMiniPlayer
            ) {
                FloatingActionButton(
                    onClick = { onAction(MusicAction.OnPlayAllClick) },
                    shape = MaterialTheme.shapes.large,
                ) {
                    Icon(
                        imageVector = NextIcons.Play,
                        contentDescription = stringResource(R.string.play_all),
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { scaffoldPadding ->
        val canSwipeTabs = !selectionManager.isInSelectionMode &&
            (favoriteMode || state.folderPath == null)
        var draggedDistance by remember { mutableStateOf(0f) }
        val swipeModifier = if (canSwipeTabs) {
            Modifier.pointerInput(tabOrder, selectedTab, isTabSwitching) {
                val threshold = size.width * SWIPE_THRESHOLD_FRACTION
                detectHorizontalDragGestures(
                    onDragStart = { draggedDistance = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        draggedDistance += dragAmount
                    },
                    onDragEnd = {
                        val direction = when {
                            draggedDistance <= -threshold &&
                                selectedTab != tabOrder.last() -> 1
                            draggedDistance >= threshold &&
                                selectedTab != tabOrder.first() -> -1
                            else -> 0
                        }
                        if (direction != 0) onSwipeTab(direction)
                        draggedDistance = 0f
                    },
                    onDragCancel = { draggedDistance = 0f },
                )
            }
        } else {
            Modifier
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { onContainerWidthChanged(it.width) }
                .padding(paddingValues = scaffoldPadding.copy(bottom = 0.dp))
                .clip(
                    shape = RoundedCornerShape(
                        topStart = 24.dp,
                        topEnd = 24.dp,
                    ),
                )
                .background(color = MaterialTheme.colorScheme.background)
                .then(contentModifier)
                .then(swipeModifier),
        ) {
            if (!hasStorageAccess) {
                AllFilesAccessView(onGranted = onAllFilesAccessGranted)
                return@Scaffold
            }
            if (state.isLoading) {
                CenterCircularProgressBar()
            } else {
                PullToRefreshBox(
                    isRefreshing = state.refreshing,
                    onRefresh = { onAction(MusicAction.Refresh) },
                ) {
                    // 内容延伸到长按底栏后面，底栏顶部圆角才能透出来（与视频列表一致）
                    val miniNavigationInset = if (
                        showMiniPlayer && !favoriteMode && state.folderPath != null
                    ) {
                        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    } else {
                        0.dp
                    }
                    val contentPadding = PaddingValues(
                        bottom = scaffoldPadding.calculateBottomPadding() +
                            navigationBottomPadding +
                            miniNavigationInset +
                            if (showMiniPlayer) MusicMiniPlayerHeight + 20.dp else 0.dp,
                    )
                    if (favoriteMode) {
                        if (favoriteAudios.isEmpty() && favoriteRemovalMessage == null) {
                            NoMusicFound(
                                contentPadding = contentPadding,
                                message = stringResource(R.string.no_favorite_music),
                                description = stringResource(R.string.favorite_music_empty_hint),
                            )
                        } else {
                            MusicView(
                                folders = emptyList(),
                                audios = favoriteAudios,
                                preferences = favoritePreferences,
                                recentlyPlayedAudio = state.recentlyPlayedAudio,
                                contentPadding = contentPadding,
                                lazyGridState = audioGridState,
                                selectedIds = selectionManager.selectionItems.map { it.id }.toSet(),
                                showHeaders = false,
                                favoritePendingRemovalPaths = pendingFavoriteRemovalPaths,
                                showFavoriteRemovalMessage = favoriteRemovalMessage != null,
                                favoriteRemovalExpiresAtMillis =
                                    favoriteRemovalMessage?.expiresAtMillis ?: 0L,
                                onUndoFavoriteRemoval = {
                                    favoriteRemovalMessage?.let { message ->
                                        onAction(MusicAction.UndoFavoriteRemoval(message.id))
                                    }
                                },
                                onFolderClick = {},
                                onAudioClick = { audio ->
                                    if (selectionManager.isInSelectionMode) {
                                        selectionManager.toggleSelection(audio.toSelectionItem())
                                    } else {
                                        onAction(MusicAction.OnFavoriteAudioClick(audio))
                                    }
                                },
                                onAudioLongClick = { audio ->
                                    selectionManager.toggleSelection(audio.toSelectionItem())
                                },
                                onFavoriteBadgeClick = { audio ->
                                    if (selectionManager.isInSelectionMode) {
                                        selectionManager.toggleSelection(audio.toSelectionItem())
                                    } else {
                                        onAction(
                                            MusicAction.ToggleFavoritePendingRemoval(audio.path),
                                        )
                                    }
                                },
                            )
                        }
                    } else if (state.folders.isEmpty() && state.audios.isEmpty()) {
                        NoMusicFound(
                            contentPadding = contentPadding,
                            onSetupClick = if (hasStorageAccess) null else openStorageSettings,
                        )
                    } else {
                        val selectedIds = selectionManager.selectionItems.map { it.id }.toSet()
                        MusicView(
                            folders = state.folders,
                            audios = state.audios,
                            preferences = state.preferences,
                            recentlyPlayedAudio = state.recentlyPlayedAudio,
                            recentlyPlayedFolder = state.recentlyPlayedFolder,
                            contentPadding = contentPadding,
                            lazyGridState = lazyGridState,
                            selectedIds = selectedIds,
                            onFolderClick = { path ->
                                if (selectionManager.isInSelectionMode) {
                                    state.folders.find { it.path == path }?.let { folder ->
                                        selectionManager.toggleSelection(
                                            SelectionItem.Folder(
                                                name = folder.name,
                                                path = folder.path,
                                            ),
                                        )
                                    }
                                } else {
                                    onAction(MusicAction.OnFolderClick(folderPath = path))
                                }
                            },
                            onAudioClick = { audio ->
                                if (selectionManager.isInSelectionMode) {
                                    selectionManager.toggleSelection(audio.toSelectionItem())
                                } else {
                                    onAction(MusicAction.OnAudioClick(audio = audio))
                                }
                            },
                            onFolderLongClick = { folder ->
                                selectionManager.toggleSelection(
                                    SelectionItem.Folder(
                                        name = folder.name,
                                        path = folder.path,
                                    ),
                                )
                            },
                            onAudioLongClick = { audio ->
                                selectionManager.toggleSelection(audio.toSelectionItem())
                            },
                        )
                    }
                }
            }
            if (showMiniPlayer && hasStorageAccess) {
                val miniBottom = if (favoriteMode || state.folderPath == null) {
                    navigationBottomPadding + 12.dp
                } else {
                    12.dp
                }
                MusicMiniPlayer(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = miniBottom)
                        .then(
                            if (!favoriteMode && state.folderPath != null) {
                                Modifier.navigationBarsPadding()
                            } else {
                                Modifier
                            },
                        ),
                )
            }
        }
    }

    BackHandler(enabled = selectionManager.isInSelectionMode) {
        selectionManager.exitSelectionMode()
    }

    BackHandler(
        enabled = !selectionManager.isInSelectionMode && !favoriteMode && state.folderPath != null,
    ) {
        onAction(MusicAction.OnNavigateUpClick)
    }

    if (showQuickSettingsDialog) {
        QuickSettingsDialog(
            applicationPreferences = currentPreferences,
            onDismiss = { showQuickSettingsDialog = false },
            updatePreferences = {
                onAction(
                    if (favoriteMode) {
                        MusicAction.UpdateFavoritePreferences(preferences = it)
                    } else {
                        MusicAction.UpdatePreferences(preferences = it)
                    },
                )
            },
            showFieldSettings = false,
            mediaFilesLabel = stringResource(R.string.songs),
            favoriteMode = favoriteMode,
        )
    }

    (transferFlowState as? TransferFlowState.Processing)?.let { transfer ->
        TransferProgressDialog(
            mode = transfer.mode,
            progress = transfer.progress,
            onCancel = { onAction(MusicAction.CancelTransfer) },
        )
    }

    if (addToPlaylistState.isVisible) {
        PlaylistTargetDialog(
            playlists = playlists,
            state = addToPlaylistState,
            onDismissRequest = { onAction(MusicAction.DismissAddToPlaylist) },
            onPlaylistSelected = {
                onAction(MusicAction.AddSelectionToPlaylist(playlistId = it))
                selectionManager.exitSelectionMode()
            },
            onCreatePlaylist = {
                onAction(MusicAction.CreatePlaylistWithSelection(name = it))
                selectionManager.exitSelectionMode()
            },
        )
    }

    renameAudioUri?.let { uri ->
        state.audios.firstOrNull { it.uriString == uri }?.let { audio ->
            RenameDialog(
                name = audio.displayName,
                onDismiss = { renameAudioUri = null },
                onDone = {
                    onAction(
                        MusicAction.RenameSelected(
                            uri = uri.toUri(),
                            to = it,
                        ),
                    )
                    selectionManager.exitSelectionMode()
                    renameAudioUri = null
                },
            )
        }
    }

    renameFolderPath?.let { path ->
        RenameDialog(
            name = File(path).name,
            onDismiss = { renameFolderPath = null },
            onDone = {
                onAction(MusicAction.RenameFolder(oldPath = path, to = it))
                selectionManager.exitSelectionMode()
                renameFolderPath = null
            },
        )
    }

    if (showDeleteConfirmation) {
        DeleteConfirmationDialog(
            selectionItems = selectionManager.selectionItems,
            isAudio = true,
            onConfirm = {
                onAction(MusicAction.DeleteSelected(items = selectionManager.selectionItems))
                selectionManager.exitSelectionMode()
                showDeleteConfirmation = false
            },
            onCancel = { showDeleteConfirmation = false },
        )
    }
}

private fun AudioFile.toSelectionItem() = SelectionItem.Video(
    name = displayName,
    uriString = uriString,
    path = path,
    watched = watched,
)
