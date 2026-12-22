package dev.anilbeesetti.nextplayer

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation3.runtime.NavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import androidx.window.core.layout.WindowSizeClass
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import dev.anilbeesetti.nextplayer.core.common.extensions.isTelevision
import dev.anilbeesetti.nextplayer.core.common.service.system.SystemService
import dev.anilbeesetti.nextplayer.core.media.services.MediaOperationsService
import dev.anilbeesetti.nextplayer.core.data.repository.PreferencesRepository
import dev.anilbeesetti.nextplayer.core.model.AppTheme
import dev.anilbeesetti.nextplayer.core.model.MediaLibraryTab
import dev.anilbeesetti.nextplayer.core.model.ThemeConfig
import dev.anilbeesetti.nextplayer.core.ui.components.LocalCurrentTopLevelRoute
import dev.anilbeesetti.nextplayer.core.ui.components.LocalCurrentTopLevelStackRoute
import dev.anilbeesetti.nextplayer.core.ui.components.LocalNavigationBottomPadding
import dev.anilbeesetti.nextplayer.core.ui.components.LocalTopLevelBottomBarVisibleSetter
import dev.anilbeesetti.nextplayer.core.ui.components.LocalTopLevelFabSetter
import dev.anilbeesetti.nextplayer.core.ui.components.TopLevelFabKey
import dev.anilbeesetti.nextplayer.core.ui.components.TopLevelFabState
import dev.anilbeesetti.nextplayer.core.ui.components.thenIf
import dev.anilbeesetti.nextplayer.core.ui.theme.NextPlayerTheme
import dev.anilbeesetti.nextplayer.feature.books.audio.AudiobookMiniPlayer
import dev.anilbeesetti.nextplayer.feature.books.audio.AudiobookSession
import dev.anilbeesetti.nextplayer.feature.books.navigation.BookReaderRoute
import dev.anilbeesetti.nextplayer.feature.books.navigation.navigateToBookReader
import dev.anilbeesetti.nextplayer.navigation.NextNavigationBar
import dev.anilbeesetti.nextplayer.navigation.NextNavigationRail
import dev.anilbeesetti.nextplayer.navigation.TopLevelDestination
import dev.anilbeesetti.nextplayer.navigation.TopLevelNavState
import dev.anilbeesetti.nextplayer.navigation.booksNavGraph
import dev.anilbeesetti.nextplayer.navigation.imagesNavGraph
import dev.anilbeesetti.nextplayer.navigation.mediaNavGraph
import dev.anilbeesetti.nextplayer.navigation.moreNavGraph
import dev.anilbeesetti.nextplayer.navigation.musicNavGraph
import dev.anilbeesetti.nextplayer.navigation.navigationTransition
import dev.anilbeesetti.nextplayer.navigation.navigationTransitionModifier
import dev.anilbeesetti.nextplayer.navigation.networkNavGraph
import dev.anilbeesetti.nextplayer.navigation.openPlaylist
import dev.anilbeesetti.nextplayer.navigation.playlistNavGraph
import dev.anilbeesetti.nextplayer.navigation.rememberTopLevelNavState
import dev.anilbeesetti.nextplayer.navigation.settingsNavGraph
import dev.anilbeesetti.nextplayer.settings.update.UpdateDialogs
import dev.anilbeesetti.nextplayer.settings.update.UpdateViewModel
import kotlinx.coroutines.flow.map
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

class MainActivity : FragmentActivity() {

    private val mediaOperationsService: MediaOperationsService by inject()

    private val systemService: SystemService by inject()

    private val viewModel: MainViewModel by viewModel()

    private var pendingPlaylistId by mutableStateOf<Long?>(value = null)
    private var darkSystemBars = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingPlaylistId = PlaylistShortcut.playlistId(intent = intent)
    }

    @OptIn(ExperimentalPermissionsApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 听书进程级会话（内部使用 applicationContext 创建控制器 / 后台服务绑定）。
        AudiobookSession.init(applicationContext)
        if (savedInstanceState == null) {
            pendingPlaylistId = PlaylistShortcut.playlistId(intent = intent)
        }
        systemService.initialize(activity = this@MainActivity)
        mediaOperationsService.initialize(activity = this@MainActivity)

        installSplashScreen().setKeepOnScreenCondition {
            viewModel.state.value is MainActivityUiState.Loading
        }

        darkSystemBars = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                lightScrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT,
                detectDarkMode = { darkSystemBars },
            ),
            navigationBarStyle = SystemBarStyle.auto(
                lightScrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT,
                detectDarkMode = { darkSystemBars },
            ),
        )

        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            val shouldUseDarkTheme = shouldUseDarkTheme(state = state)

            LaunchedEffect(key1 = shouldUseDarkTheme) {
                darkSystemBars = shouldUseDarkTheme
                WindowCompat.getInsetsController(
                    window,
                    window.decorView,
                ).apply {
                    isAppearanceLightStatusBars = !shouldUseDarkTheme
                    isAppearanceLightNavigationBars = !shouldUseDarkTheme
                }
            }

            NextPlayerTheme(
                darkTheme = shouldUseDarkTheme,
                highContrastDarkTheme = shouldUseHighContrastDarkTheme(state = state),
                appTheme = shouldUseAppTheme(state = state),
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    val updateViewModel: UpdateViewModel = koinViewModel()
                    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

                    Box(modifier = Modifier.fillMaxSize()) {
                        val appPreferences = (state as? MainActivityUiState.Success)?.preferences
                        // 底栏顺序和显隐都「延迟应用」：在设置等深层页面操作时先冻结，回到某个
                        // tab 的根页面（即离开设置）时再同步，避免重组导航把用户踢出设置页。
                        val frozenHiddenDestinations = remember {
                            mutableStateOf(
                                value = appPreferences?.hiddenTopLevelDestinations.orEmpty(),
                            )
                        }
                        val frozenDestinationOrder = remember {
                            mutableStateOf(
                                value = appPreferences?.topLevelDestinationOrder.orEmpty(),
                            )
                        }
                        val navState = rememberTopLevelNavState(
                            destinationOrder = frozenDestinationOrder.value,
                            hiddenDestinations = frozenHiddenDestinations.value,
                        )
                        // 只有回到 tab 根页面（离开设置等深层页面）时，才应用最新的底栏配置。
                        LaunchedEffect(
                            navState.currentStack.size,
                            appPreferences?.hiddenTopLevelDestinations,
                            appPreferences?.topLevelDestinationOrder,
                        ) {
                            if (navState.currentStack.size <= 1) {
                                val latestHidden = appPreferences
                                    ?.hiddenTopLevelDestinations
                                    .orEmpty()
                                if (frozenHiddenDestinations.value != latestHidden) {
                                    frozenHiddenDestinations.value = latestHidden
                                }
                                val latestOrder = appPreferences?.topLevelDestinationOrder.orEmpty()
                                if (frozenDestinationOrder.value != latestOrder) {
                                    frozenDestinationOrder.value = latestOrder
                                }
                            }
                        }

                    LaunchedEffect(key1 = pendingPlaylistId) {
                        pendingPlaylistId?.let { playlistId ->
                            navState.openPlaylist(playlistId = playlistId)
                            pendingPlaylistId = null
                        }
                    }

                    val mediaStack = navState.backStacks.getValue(TopLevelDestination.MEDIA.route)
                    val musicStack = navState.backStacks.getValue(TopLevelDestination.MUSIC.route)
                    val imagesStack = navState.backStacks.getValue(TopLevelDestination.IMAGES.route)
                    val booksStack = navState.backStacks.getValue(TopLevelDestination.BOOKS.route)
                    val moreStack = navState.backStacks.getValue(TopLevelDestination.MORE.route)

                    val provider = entryProvider {
                        mediaNavGraph(
                            context = this@MainActivity,
                            backStack = mediaStack,
                        )
                        musicNavGraph(
                            context = this@MainActivity,
                            backStack = musicStack,
                        )
                        imagesNavGraph(backStack = imagesStack)
                        booksNavGraph(backStack = booksStack)
                        playlistNavGraph(
                            context = this@MainActivity,
                            backStack = moreStack,
                        )
                        networkNavGraph(
                            context = this@MainActivity,
                            backStack = moreStack,
                        )
                        moreNavGraph(
                            context = this@MainActivity,
                            backStack = moreStack,
                        )
                        settingsNavGraph(backStack = navState.currentStack)
                    }

                    val topLevelFabStates =
                        remember { mutableStateMapOf<String, TopLevelFabState>() }
                    var showTopLevelBottomBar by remember { mutableStateOf(value = true) }
                    // 听书迷你条只在书籍 Tab 显示（与音乐迷你条挂在音乐页同一逻辑）。
                    val audiobookState by AudiobookSession.state.collectAsStateWithLifecycle()
                    val audiobookReaderActive by AudiobookSession.readerActive
                        .collectAsStateWithLifecycle()
                    val audiobookMiniVisible = audiobookState.sessionActive &&
                        !audiobookReaderActive &&
                        navState.topLevelRoute == TopLevelDestination.BOOKS.route
                    NavigationLayout(
                        state = navState,
                        fabStates = topLevelFabStates,
                        showBottomBar = showTopLevelBottomBar,
                        hideBookFab = audiobookMiniVisible,
                        onMoveTopLevelDestination = viewModel::moveTopLevelDestination,
                    ) { layoutPaddingValues ->
                        val railPadding = layoutPaddingValues.calculateStartPadding(
                            LocalLayoutDirection.current,
                        )
                        val navigationInsetsDecorator = remember(
                            navState,
                            railPadding,
                        ) {
                            NavEntryDecorator<NavKey> { entry ->
                                // Reserve rail space per entry without resizing the animated display.
                                Box(
                                    navState.navigationTransitionModifier(entry).thenIf(
                                        navState.topLevelContentKeys.contains(entry.contentKey),
                                    ) {
                                        padding(start = railPadding)
                                            .consumeWindowInsets(
                                                WindowInsets.displayCutout.only(
                                                    WindowInsetsSides.Start,
                                                ),
                                            )
                                    },
                                ) { entry.Content() }
                            }
                        }
                        CompositionLocalProvider(
                            LocalNavigationBottomPadding provides
                                layoutPaddingValues.calculateBottomPadding(),
                            LocalCurrentTopLevelRoute provides navState.topLevelRoute,
                            LocalCurrentTopLevelStackRoute provides
                                navState.currentStack.lastOrNull(),
                            LocalTopLevelBottomBarVisibleSetter provides
                                { showTopLevelBottomBar = it },
                            LocalTopLevelFabSetter provides { key, state ->
                                if (state == null) {
                                    topLevelFabStates.remove(key = key)
                                } else {
                                    topLevelFabStates[key] = state
                                }
                            },
                        ) {
                            NavDisplay(
                                entries = navState.rememberEntries(
                                    entryProvider = provider,
                                    entryDecorator = navigationInsetsDecorator,
                                ),
                                onBack = { navState.goBack() },
                                transitionSpec = {
                                    navState.navigationTransition(
                                        initialState = initialState,
                                        targetState = targetState,
                                    )
                                },
                                popTransitionSpec = {
                                    navState.navigationTransition(
                                        initialState = initialState,
                                        targetState = targetState,
                                    )
                                },
                                predictivePopTransitionSpec = {
                                    navState.navigationTransition(
                                        initialState = initialState,
                                        targetState = targetState,
                                        isPredictive = true,
                                    )
                                },
                            )

                            // 听书迷你条：退出阅读器后只在书籍 Tab 浮在底部导航栏之上；
                            // 阅读器在前台时（readerActive）隐藏，阅读器内改用页脚胶囊 / 听书面板。
                            // 挂载参数与音乐迷你条完全一致（MusicScreen）：水平边距 16dp；
                            // 应用底栏可见时底部留「底栏高度 + 12dp」；底栏被页面隐藏（书籍分组内页 /
                            // 选择模式等）时只留 12dp 并补 navigationBarsPadding 避开系统手势条。
                            val navigationBottomPadding =
                                LocalNavigationBottomPadding.current
                            if (audiobookMiniVisible) {
                                AudiobookMiniPlayer(
                                    state = audiobookState,
                                    title = AudiobookSession.meta?.title.orEmpty(),
                                    coverFile = AudiobookSession.meta?.coverFile,
                                    onTogglePlay = {
                                        AudiobookSession.controller.togglePlay()
                                    },
                                    onStop = { AudiobookSession.controller.stop() },
                                    onExpand = {
                                        val activePath = AudiobookSession.meta?.path
                                        navState.switchTo(TopLevelDestination.BOOKS.route)
                                        if (
                                            activePath != null &&
                                            booksStack.none { key ->
                                                key is BookReaderRoute && key.path == activePath
                                            }
                                        ) {
                                            booksStack.navigateToBookReader(
                                                path = activePath,
                                                fromShelf = true,
                                            )
                                        }
                                        AudiobookSession.requestExpand()
                                    },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(horizontal = 16.dp)
                                        .padding(
                                            bottom = if (showTopLevelBottomBar) {
                                                navigationBottomPadding + 12.dp
                                            } else {
                                                12.dp
                                            },
                                        )
                                        .then(
                                            if (showTopLevelBottomBar) {
                                                Modifier
                                            } else {
                                                Modifier.navigationBarsPadding()
                                            },
                                        ),
                                )
                            }
                        }
                    }

                    UpdateDialogs(
                        state = updateState,
                        mirrors = updateViewModel.mirrors,
                        lastMirrorId = updateViewModel.lastMirrorId,
                        lastCustomPrefix = updateViewModel.lastCustomPrefix,
                        onDismiss = updateViewModel::dismiss,
                        onChooseMirror = updateViewModel::chooseMirror,
                        onIgnore = updateViewModel::ignoreCurrent,
                        onTurnOffAutoCheck = updateViewModel::turnOffAutoCheck,
                        onDownload = updateViewModel::download,
                        onCancelDownload = updateViewModel::cancelDownload,
                        onInstall = updateViewModel::install,
                    )
                    }
                }
            }
        }
    }
}

@Composable
fun NavigationLayout(
    modifier: Modifier = Modifier,
    state: TopLevelNavState,
    fabStates: SnapshotStateMap<String, TopLevelFabState>,
    showBottomBar: Boolean,
    hideBookFab: Boolean = false,
    onMoveTopLevelDestination: (Int, Int) -> Unit = { _, _ -> },
    windowSizeClass: WindowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass,
    content: @Composable (PaddingValues) -> Unit,
) {
    val isTv = LocalContext.current.isTelevision
    val density = LocalDensity.current
    var railWidth by remember(density) { mutableStateOf(0.dp) }
    val contentFocusRequester = remember { FocusRequester() }
    val fabFocusRequester = remember { FocusRequester() }
    val preferencesRepository: PreferencesRepository = koinInject()
    // 图片/漫画复合 tab 的展示身份跟随图片库内部排序的第一项
    val imageLibraryFirstTab by preferencesRepository.applicationPreferences
        .map { MediaLibraryTab.sanitize(it.imageLibraryTabOrder).first() }
        .collectAsStateWithLifecycle(initialValue = MediaLibraryTab.IMAGES)
    val showNavRail = windowSizeClass.isWidthAtLeastBreakpoint(
        WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND,
    )
    val showNavigation =
        state.currentStack.lastOrNull()?.let { state.topLevelContentKeys.contains(element = it) } ==
            true
    val selectedFabState = state.destinations[state.selectedIndex].fabKey?.let(
        block = fabStates::get,
    )
    var displayedFabState by remember { mutableStateOf<TopLevelFabState?>(value = null) }
    LaunchedEffect(key1 = selectedFabState) {
        // 切 tab 时旧页面销毁会先注销自己的 FAB、新页面随后才注册，中间会有一帧为 null。
        // 这里保留上一个非空状态，避免底栏在那一帧里丢失 FAB 槽位导致胶囊位置跳动闪烁。
        if (selectedFabState != null) displayedFabState = selectedFabState
    }
    // 听书迷你条显示期间隐藏书籍 Tab 的「继续阅读」FAB（两者都悬浮在底部同一区域）。
    val effectiveFabState = if (
        hideBookFab &&
        state.destinations[state.selectedIndex].fabKey == TopLevelFabKey.BOOKS
    ) {
        displayedFabState?.copy(visible = false)
    } else {
        displayedFabState
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            modifier = modifier,
            bottomBar = {
                AnimatedVisibility(
                    visible = showNavigation && showBottomBar,
                    enter = fadeIn() + slideInVertically { it },
                    exit = fadeOut() + slideOutVertically { it },
                ) {
                    NextNavigationBar(
                        state = state,
                        fabState = effectiveFabState,
                        contentFocusRequester = contentFocusRequester,
                        fabFocusRequester = fabFocusRequester,
                        imageLibraryFirstTab = imageLibraryFirstTab,
                        onMoveDestination = onMoveTopLevelDestination,
                        showFabOnly = showNavRail,
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentWindowInsets = WindowInsets(0.dp),
            content = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .thenIf(condition = isTv) {
                            // The FAB sits outside screen content, whose full-height focus groups
                            // overlap it. Enter the content explicitly instead of searching the rail.
                            focusRequester(focusRequester = contentFocusRequester)
                                .focusProperties {
                                    onExit = {
                                        if (requestedFocusDirection == FocusDirection.Down &&
                                            showNavigation && showBottomBar &&
                                            effectiveFabState?.visible == true
                                        ) {
                                            fabFocusRequester.requestFocus()
                                        }
                                    }
                                }
                                .focusGroup()
                        },
                ) {
                    content(
                        PaddingValues(
                            start = if (showNavRail) railWidth else 0.dp,
                            bottom = it.calculateBottomPadding(),
                        ),
                    )
                }
            },
        )
        AnimatedVisibility(
            visible = showNavRail && showNavigation,
            enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start),
            exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start),
        ) {
            NextNavigationRail(
                state = state,
                imageLibraryFirstTab = imageLibraryFirstTab,
                modifier = Modifier.onSizeChanged {
                    railWidth =
                        with(receiver = density) { it.width.toDp() }
                },
            )
        }
    }
}

/**
 * Returns `true` if dark theme should be used, as a function of the [state] and the
 * current system context.
 */
@Composable
fun shouldUseDarkTheme(state: MainActivityUiState): Boolean = when (state) {
    MainActivityUiState.Loading -> isSystemInDarkTheme()

    is MainActivityUiState.Success -> when (state.preferences.themeConfig) {
        ThemeConfig.SYSTEM -> isSystemInDarkTheme()
        ThemeConfig.OFF -> false
        ThemeConfig.ON -> true
    }
}

@Composable
fun shouldUseHighContrastDarkTheme(state: MainActivityUiState): Boolean = when (state) {
    MainActivityUiState.Loading -> false
    is MainActivityUiState.Success -> state.preferences.useHighContrastDarkTheme
}

/** 当前选择的应用配色；加载期间使用 mpvRx Lavender。 */
@Composable
fun shouldUseAppTheme(state: MainActivityUiState): AppTheme = when (state) {
    MainActivityUiState.Loading -> AppTheme.LAVENDER
    is MainActivityUiState.Success -> state.preferences.appTheme
}
