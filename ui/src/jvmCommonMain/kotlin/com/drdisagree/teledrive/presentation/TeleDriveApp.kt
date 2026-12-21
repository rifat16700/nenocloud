package com.drdisagree.teledrive.presentation

import com.drdisagree.teledrive.presentation.navigation.TabSwitch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.rotate
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLocaleList
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.window.core.layout.WindowSizeClass
import com.drdisagree.teledrive.core.common.NotificationDestinations
import com.drdisagree.teledrive.core.files.PendingShare
import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.presentation.components.LocalCompactLayout
import com.drdisagree.teledrive.presentation.components.LumenWorkspaceIcon
import com.drdisagree.teledrive.presentation.components.ProvideColorOsStretchOverscroll
import com.drdisagree.teledrive.presentation.components.TeleDriveWorkspaceIcon
import com.drdisagree.teledrive.presentation.components.colorOsSpringPress
import com.drdisagree.teledrive.presentation.components.glass.FloatingGlassNavBar
import com.drdisagree.teledrive.presentation.components.glass.FloatingNavItem
import com.drdisagree.teledrive.presentation.components.glass.GlassBackdrop
import com.drdisagree.teledrive.presentation.components.glass.GlassStyles
import com.drdisagree.teledrive.presentation.components.glass.LocalGlassBackdrop
import com.drdisagree.teledrive.presentation.components.glass.LocalLiquidGlass
import com.drdisagree.teledrive.presentation.components.glass.liquidGlass
import com.drdisagree.teledrive.presentation.components.glass.glassSource
import com.drdisagree.teledrive.presentation.components.glass.liquidGlassSupported
import com.drdisagree.teledrive.presentation.components.glass.rememberGlassBackdrop
import com.drdisagree.teledrive.presentation.components.SessionBrokenDialog
import com.drdisagree.teledrive.presentation.components.DamagedUploadsDialog
import com.drdisagree.teledrive.presentation.components.enterFromSideOnly
import com.drdisagree.teledrive.presentation.navigation.AppNavHost
import com.drdisagree.teledrive.presentation.navigation.BottomBarHeight
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarHeight
import com.drdisagree.teledrive.presentation.navigation.Route
import com.drdisagree.teledrive.presentation.navigation.TopLevelDestination
import com.drdisagree.teledrive.presentation.platform.LocalAppUpdater
import com.drdisagree.teledrive.presentation.platform.LocalAppVersion
import com.drdisagree.teledrive.presentation.platform.LocalUrlOpener
import com.drdisagree.teledrive.presentation.settings.CloudUpdateBottomSheet
import com.drdisagree.teledrive.presentation.theme.ColorOsStyle
import com.drdisagree.teledrive.presentation.theme.FlowCustomization
import com.drdisagree.teledrive.presentation.theme.LocalColorOsMode
import com.drdisagree.teledrive.presentation.theme.LocalFlowCustomization
import com.drdisagree.teledrive.presentation.theme.LocalOverscrollStretch
import com.drdisagree.teledrive.presentation.theme.LocalPureBlack
import com.drdisagree.teledrive.presentation.theme.LocalStretchEffect
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import com.drdisagree.teledrive.presentation.theme.systemDarkTheme
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.app_name
import com.drdisagree.teledrive.resources.workspace_lumen
import com.drdisagree.teledrive.resources.workspace_teledrive
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.UserNotices
import org.koin.compose.koinInject
import com.drdisagree.teledrive.presentation.common.platformConfiguration
import com.drdisagree.teledrive.presentation.navigation.isReadyForNavigation

enum class AppWorkspace {
    TELEDRIVE,
    LUMEN
}

@Composable
fun TeleDriveApp(
    pendingShare: PendingShare,
    notificationDestination: String? = null,
    onDestinationHandled: () -> Unit = {},
    requestedWorkspace: AppWorkspace? = null,
    onWorkspaceRequestHandled: () -> Unit = {},
    teledriveActiveUpload: Boolean = false,
    lumenActiveUpload: Boolean = false,
    teledriveAutoBackupEnabled: Boolean = false,
    lumenAutoBackupEnabled: Boolean = false,
    onSyncTeleDrive: () -> Unit = {},
    onSyncLumen: () -> Unit = {},
    liveAlertPill: (@Composable (AppWorkspace, (AppWorkspace) -> Unit) -> Unit)? = null,
    lumenContent: (@Composable () -> Unit)? = null,
    overlayContent: (@Composable () -> Unit)? = null,
    viewModel: AppViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.onAppStopped()
                Lifecycle.Event.ON_START -> viewModel.onAppStarted()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val darkTheme = when (state.theme) {
        AppTheme.LIGHT -> false
        AppTheme.DARK -> true
        AppTheme.SYSTEM -> systemDarkTheme()
    }

    val sessionBroken by viewModel.sessionBroken.collectAsStateWithLifecycle()
    val sessionRevoked by viewModel.sessionRevoked.collectAsStateWithLifecycle()
    val damagedUploadNames by viewModel.damagedUploadNames.collectAsStateWithLifecycle()
    val urlOpener = LocalUrlOpener.current

    val targetLocaleList = remember { LocaleList(Locale("en")) }
    val configuration = platformConfiguration()
    remember(configuration) {
        java.util.Locale.setDefault(java.util.Locale.ENGLISH)
        true
    }

    val liquidGlass = state.liquidGlass && liquidGlassSupported
    val flowCustom = remember(state) {
        FlowCustomization(
            livingFlow = state.colorOsMode,
            stretchEffect = state.stretchEffect,
            overscrollStretch = state.overscrollStretch,
            pureBlack = state.pureBlack && darkTheme,
            liquidGlass = liquidGlass,
            themeColor = state.themeColor,
            customAppName = state.customAppName,
            workspaceBarWidthPercent = state.workspaceBarWidthPercent,
            workspaceBarHeightDp = state.workspaceBarHeightDp,
            glassIntensityPercent = state.glassIntensityPercent,
            glassBlurPercent = state.glassBlurPercent,
            uiScalePercent = state.uiScalePercent
        )
    }
    val baseDensity = LocalDensity.current
    val uiScaleFactor = (state.uiScalePercent / 100f).coerceIn(0.70f, 1.25f)
    val scaledDensity = remember(baseDensity, uiScaleFactor) {
        Density(
            density = baseDensity.density * uiScaleFactor,
            fontScale = baseDensity.fontScale
        )
    }
    var activeWorkspace by rememberSaveable { mutableStateOf(AppWorkspace.TELEDRIVE) }
    var topSwitcherVisible by rememberSaveable { mutableStateOf(true) }
    var inTeledriveFullscreen by remember { mutableStateOf(false) }
    val appUpdater = LocalAppUpdater.current
    val appUpdateState = appUpdater?.state?.collectAsStateWithLifecycle()?.value
    // Keep CloudAppUpdater in sync with the user preference toggle
    LaunchedEffect(state.loading, state.updateCheckEnabled) {
        if (!state.loading && appUpdater != null &&
            appUpdater.state.value.autoCheckEnabled != state.updateCheckEnabled
        ) {
            appUpdater.setAutoCheckEnabled(state.updateCheckEnabled)
        }
    }
    LaunchedEffect(activeWorkspace) {
        topSwitcherVisible = true
    }
    LaunchedEffect(requestedWorkspace) {
        if (requestedWorkspace != null) {
            activeWorkspace = requestedWorkspace
            topSwitcherVisible = true
            onWorkspaceRequestHandled()
        }
    }
    val topBarScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (consumed.y < -8f) {
                    topSwitcherVisible = false
                } else if (consumed.y > 6f || available.y > 12f) {
                    topSwitcherVisible = true
                }
                return Offset.Zero
            }
        }
    }

    TeleDriveTheme(
        darkTheme = darkTheme,
        themeColor = state.themeColor,
        pureBlack = state.pureBlack,
        colorOsMode = state.colorOsMode
    ) {
        CompositionLocalProvider(
            (LocalLocaleList as ProvidableCompositionLocal<LocaleList>) provides targetLocaleList,
            LocalDensity provides scaledDensity,
            LocalCompactLayout provides false,
            LocalLiquidGlass provides liquidGlass,
            LocalColorOsMode provides state.colorOsMode,
            LocalStretchEffect provides state.stretchEffect,
            LocalOverscrollStretch provides state.overscrollStretch,
            LocalPureBlack provides (state.pureBlack && darkTheme),
            LocalFlowCustomization provides flowCustom
        ) {
            ProvideColorOsStretchOverscroll(enabled = state.overscrollStretch) {
                when {
                    state.loading -> Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    )
                    state.locked -> com.drdisagree.teledrive.presentation.applock.LockScreen(
                        onUnlocked = viewModel::unlock
                    )
                    else -> {
                        val stateHolder = rememberSaveableStateHolder()
                        val workspaceBackdrop = if (liquidGlass) rememberGlassBackdrop() else null
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                        ) {
                            val hideTopBar = activeWorkspace == AppWorkspace.TELEDRIVE && inTeledriveFullscreen
                            CompositionLocalProvider(LocalGlassBackdrop provides workspaceBackdrop) {
                                if (!hideTopBar && lumenContent != null) {
                                    WorkspaceTopSwitcherBar(
                                        activeWorkspace = activeWorkspace,
                                        onSelectWorkspace = { activeWorkspace = it },
                                        switcherVisible = topSwitcherVisible,
                                        widthPercent = state.workspaceBarWidthPercent,
                                        heightDp = state.workspaceBarHeightDp,
                                        teledriveName = stringResource(Res.string.workspace_teledrive),
                                        lumenName = stringResource(Res.string.workspace_lumen),
                                        teledriveActiveUpload = teledriveActiveUpload,
                                        lumenActiveUpload = lumenActiveUpload,
                                        teledriveAutoBackupEnabled = teledriveAutoBackupEnabled,
                                        lumenAutoBackupEnabled = lumenAutoBackupEnabled,
                                        onSyncTeleDrive = onSyncTeleDrive,
                                        onSyncLumen = onSyncLumen,
                                        backdrop = workspaceBackdrop,
                                        liveAlertPill = liveAlertPill
                                    )
                                } else if (!hideTopBar && liveAlertPill != null) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .windowInsetsPadding(WindowInsets.statusBars)
                                            .padding(horizontal = 12.dp, vertical = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        liveAlertPill(activeWorkspace) { activeWorkspace = it }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .glassSource(workspaceBackdrop)
                                    .nestedScroll(topBarScrollConnection)
                            ) {
                                if (lumenContent == null) {
                                    MainScaffold(
                                        pendingShare = pendingShare,
                                        onboardingComplete = state.onboardingComplete,
                                        notificationDestination = notificationDestination,
                                        onDestinationHandled = onDestinationHandled,
                                        onUpdateRequested = { appUpdater?.openAvailableSheet() },
                                        driveMissing = viewModel.driveMissing,
                                        onFullscreenViewerChanged = { inTeledriveFullscreen = it }
                                    )
                                } else {
                                    AnimatedContent(
                                        targetState = activeWorkspace,
                                        transitionSpec = {
                                            val forward = targetState == AppWorkspace.LUMEN
                                            (slideInHorizontally(spring(dampingRatio = 0.78f, stiffness = 420f)) { w ->
                                                if (forward) w / 6 else -w / 6
                                            } + fadeIn(tween(180))) togetherWith
                                                (slideOutHorizontally(tween(180)) { w ->
                                                    if (forward) -w / 8 else w / 8
                                                } + fadeOut(tween(150)))
                                        },
                                        label = "workspaceSwitch"
                                    ) { workspace ->
                                        stateHolder.SaveableStateProvider(workspace.name) {
                                            when (workspace) {
                                                AppWorkspace.TELEDRIVE -> MainScaffold(
                                                    pendingShare = pendingShare,
                                                    onboardingComplete = state.onboardingComplete,
                                                    notificationDestination = notificationDestination,
                                                    onDestinationHandled = onDestinationHandled,
                                                    onUpdateRequested = { appUpdater?.openAvailableSheet() },
                                                    driveMissing = viewModel.driveMissing,
                                                    onSwitchToGPhotos = { activeWorkspace = AppWorkspace.LUMEN },
                                                    onFullscreenViewerChanged = { inTeledriveFullscreen = it }
                                                )
                                                AppWorkspace.LUMEN -> lumenContent()
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (sessionBroken || sessionRevoked) {
                    SessionBrokenDialog(
                        revoked = sessionRevoked && !sessionBroken,
                        onSignInAgain = viewModel::resetSession
                    )
                }
                if (damagedUploadNames.isNotEmpty() && !state.loading) {
                    DamagedUploadsDialog(
                        fileNames = damagedUploadNames,
                        onDismiss = viewModel::dismissDamagedUploads
                    )
                }
                if (appUpdater != null && appUpdateState != null && appUpdateState.sheetVisible) {
                    CloudUpdateBottomSheet(
                        state = appUpdateState,
                        controller = appUpdater
                    )
                }
                overlayContent?.invoke()
            }
        }
    }
}

@Composable
private fun MainScaffold(
    pendingShare: PendingShare,
    onboardingComplete: Boolean,
    notificationDestination: String?,
    onDestinationHandled: () -> Unit,
    onUpdateRequested: () -> Unit,
    driveMissing: Flow<Unit>,
    onSwitchToGPhotos: (() -> Unit)? = null,
    onFullscreenViewerChanged: (Boolean) -> Unit = {}
) {
    val navController = rememberNavController()
    val tabSwitch = remember { TabSwitch() }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val inFullscreenViewer = currentDestination?.hasRoute(Route.Preview::class) == true ||
            currentDestination?.hasRoute(Route.NoteEditor::class) == true
    LaunchedEffect(inFullscreenViewer) {
        onFullscreenViewerChanged(inFullscreenViewer)
    }
    DisposableEffect(Unit) {
        onDispose { onFullscreenViewerChanged(false) }
    }

    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val useRail = windowSizeClass.isWidthAtLeastBreakpoint(
        WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND
    )
    val isTopLevel = TopLevelDestination.entries.any { destination ->
        currentDestination.belongsTo(destination, useRail)
    }

    val startDestination: Route = if (onboardingComplete) Route.Home else Route.Onboarding

    LaunchedEffect(Unit) {
        driveMissing.collect {
            val graphReady = withTimeoutOrNull(NAV_READY_TIMEOUT_MS.milliseconds) {
                while (navController.currentBackStackEntry == null) delay(NAV_READY_POLL_MS.milliseconds)
                true
            } == true
            if (graphReady) navController.navigate(Route.Channels)
        }
    }

    LaunchedEffect(onboardingComplete) {
        if (onboardingComplete) return@LaunchedEffect
        val graphReady = withTimeoutOrNull(NAV_READY_TIMEOUT_MS.milliseconds) {
            while (navController.currentBackStackEntry == null) delay(NAV_READY_POLL_MS.milliseconds)
            true
        } == true
        if (!graphReady) return@LaunchedEffect
        if (navController.currentDestination?.hasRoute(Route.Onboarding::class) == true) {
            return@LaunchedEffect
        }
        navController.navigate(Route.Onboarding) { popUpTo(0) { inclusive = true } }
    }

    LaunchedEffect(notificationDestination, onboardingComplete) {
        val target = notificationDestination ?: return@LaunchedEffect
        if (!onboardingComplete) return@LaunchedEffect

        val graphReady = withTimeoutOrNull(NAV_READY_TIMEOUT_MS.milliseconds) {
            while (navController.currentBackStackEntry == null) delay(NAV_READY_POLL_MS.milliseconds)
            true
        } == true
        if (!graphReady) return@LaunchedEffect

        when (target) {
            NotificationDestinations.TRANSFERS -> navController.navigate(Route.Transfers)
            NotificationDestinations.FILES -> navController.navigate(Route.Files())
            NotificationDestinations.NOTE -> navController.navigate(
                Route.NoteEditor(sharedText = pendingShare.text.value)
            )

            NotificationDestinations.UPDATE -> onUpdateRequested()

            else -> Unit
        }
        onDestinationHandled()
    }

    val showRail = useRail && isTopLevel
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AnimatedVisibility(
            visible = showRail,
            enter = expandHorizontally(railSizeSpec(), expandFrom = Alignment.Start) +
                    slideInHorizontally(barSlideSpec()) { width -> -width },
            exit = shrinkHorizontally(railSizeSpec(), shrinkTowards = Alignment.Start) +
                    slideOutHorizontally(barSlideSpec()) { width -> -width }
        ) {
            NavigationRail(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.enterFromSideOnly()
            ) {
                TopLevelDestination.entries.forEach { destination ->
                    val selected =
                        currentDestination.belongsTo(destination, useRail)
                    NavigationRailItem(
                        selected = selected,
                        onClick = {
                            if (currentDestination?.hasRoute(destination.route::class) != true) {
                                val from = TopLevelDestination.entries.indexOfFirst {
                                    currentDestination.belongsTo(it, useRail)
                                }
                                navigateTopLevel(navController, tabSwitch, from, destination)
                            }
                        },
                        icon = {
                            Icon(
                                if (selected) destination.selectedIcon else destination.icon,
                                contentDescription = stringResource(destination.labelRes)
                            )
                        },
                        label = { Text(stringResource(destination.labelRes)) }
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            val navBackdrop = if (LocalLiquidGlass.current) rememberGlassBackdrop() else null
            CompositionLocalProvider(
                LocalBottomBarHeight provides if (showRail) 0.dp else BottomBarHeight,
                LocalGlassBackdrop provides navBackdrop
            ) {
                AppNavHost(
                    navController = navController,
                    startDestination = startDestination,
                    tabSwitch = tabSwitch,
                    onSwitchToGPhotos = onSwitchToGPhotos,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(
                            if (showRail) {
                                Modifier.consumeWindowInsets(
                                    WindowInsets.systemBars.union(WindowInsets.displayCutout)
                                        .only(WindowInsetsSides.Start)
                                )
                            } else {
                                Modifier.glassSource(navBackdrop)
                            }
                        ),
                    verticalTabMotion = useRail
                )
            }
            if (!useRail) {
                val topLevelIndex = TopLevelDestination.entries.indexOfFirst { destination ->
                    currentDestination.belongsTo(destination, useRail)
                }
                var selectedNavIndex by remember { mutableIntStateOf(0) }
                LaunchedEffect(topLevelIndex) {
                    if (topLevelIndex >= 0) selectedNavIndex = topLevelIndex
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = isTopLevel,
                    enter = slideInVertically(barSlideSpec()) { height -> height } +
                            fadeIn(tween(BAR_SLIDE_MS)),
                    exit = slideOutVertically(barSlideSpec()) { height -> height } +
                            fadeOut(tween(BAR_SLIDE_MS)),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    val entries = TopLevelDestination.entries
                    val navItems = entries.map {
                        FloatingNavItem(
                            label = stringResource(it.labelRes),
                            selectedIcon = it.selectedIcon,
                            unselectedIcon = it.icon
                        )
                    }
                    FloatingGlassNavBar(
                        items = navItems,
                        selectedIndex = selectedNavIndex,
                        onSelectIndex = { idx ->
                            if (idx != selectedNavIndex) {
                                navigateTopLevel(navController, tabSwitch, selectedNavIndex, entries[idx])
                            }
                        },
                        backdrop = navBackdrop
                    )
                }
            }
            NoticeHost(
                bottomInset = if (!useRail && isTopLevel) BottomBarHeight else 0.dp,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}

@Composable
private fun NoticeHost(bottomInset: Dp, modifier: Modifier = Modifier) {
    val notices = koinInject<UserNotices>()
    val hostState = remember { SnackbarHostState() }
    CollectSnackbarMessages(notices.messages, hostState)
    val inset by animateDpAsState(targetValue = bottomInset, label = "noticeInset")
    SnackbarHost(
        hostState = hostState,
        modifier = modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = inset)
    )
}

@Composable
private fun WorkspaceTopSwitcherBar(
    activeWorkspace: AppWorkspace,
    onSelectWorkspace: (AppWorkspace) -> Unit,
    switcherVisible: Boolean,
    widthPercent: Int,
    heightDp: Int,
    teledriveName: String,
    lumenName: String,
    teledriveActiveUpload: Boolean,
    lumenActiveUpload: Boolean,
    teledriveAutoBackupEnabled: Boolean,
    lumenAutoBackupEnabled: Boolean,
    onSyncTeleDrive: () -> Unit,
    onSyncLumen: () -> Unit,
    backdrop: GlassBackdrop?,
    liveAlertPill: (@Composable (AppWorkspace, (AppWorkspace) -> Unit) -> Unit)?
) {
    val haptic = LocalHapticFeedback.current
    // The upload dot only exists while a workspace is uploading; when nothing is running the
    // transition is skipped so the top bar stops asking for a frame on every vsync.
    val hasActiveUpload = teledriveActiveUpload || lumenActiveUpload
    val pulseAlpha = if (hasActiveUpload) {
        val transition = rememberInfiniteTransition(label = "wsUploadPulse")
        transition.animateFloat(
            initialValue = 0.4f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
            label = "pulseAlpha"
        )
    } else {
        null
    }
    val animHeight by animateDpAsState(
        targetValue = heightDp.coerceIn(30, 56).dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "wsHeight"
    )
    val animWidthFraction by animateFloatAsState(
        targetValue = (widthPercent / 100f).coerceIn(0.36f, 0.84f),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "wsWidth"
    )
    val liquidGlass = LocalColorOsMode.current
    val barBg = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainerHigh)
    Surface(
        color = ColorOsStyle.subtleCardColor(MaterialTheme.colorScheme.surface),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            AnimatedVisibility(
                visible = switcherVisible,
                enter = expandVertically(spring(dampingRatio = 0.78f, stiffness = 440f)) + fadeIn(tween(180)),
                exit = shrinkVertically(spring(dampingRatio = 0.86f, stiffness = 460f)) + fadeOut(tween(140))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TopCornerSyncButton(
                        isEnabled = teledriveAutoBackupEnabled,
                        isSyncing = teledriveActiveUpload,
                        contentDescription = "Toggle Auto Backup for $teledriveName",
                        barSize = animHeight,
                        backdrop = backdrop,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSyncTeleDrive()
                        }
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val capsuleShape = CircleShape
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth(animWidthFraction)
                                .height(animHeight)
                                .colorOsSpringPress(0.975f, pullStrength = 0.85f)
                                .clip(capsuleShape)
                                .let { m ->
                                    if (backdrop != null && liquidGlass) {
                                        m.liquidGlass(backdrop, GlassStyles.bar(null, MaterialTheme.colorScheme.surfaceContainerHigh))
                                    } else {
                                        m
                                    }
                                },
                            shape = capsuleShape,
                            color = if (backdrop != null && liquidGlass) Color.Transparent else barBg,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = ColorOsStyle.glassBorder(emphasized = true)
                        ) {
                        BoxWithConstraints(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(3.dp)
                        ) {
                            val selectedIndex = AppWorkspace.entries.indexOf(activeWorkspace).coerceAtLeast(0)
                            val slotWidth = maxWidth / 2f
                            val pillOffset by animateDpAsState(
                                targetValue = slotWidth * selectedIndex,
                                animationSpec = spring(dampingRatio = 0.68f, stiffness = 460f),
                                label = "wsPillX"
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer.copy(
                                    alpha = if (LocalColorOsMode.current) 0.82f else 1f
                                ),
                                border = ColorOsStyle.glassBorder(emphasized = false)
                                    ?: BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .offset(x = pillOffset)
                                    .width(slotWidth)
                                    .fillMaxHeight()
                            ) {}

                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppWorkspace.entries.forEach { ws ->
                                    val selected = ws == activeWorkspace
                                    val icon = if (ws == AppWorkspace.TELEDRIVE) TeleDriveWorkspaceIcon else LumenWorkspaceIcon
                                    val contentDesc = if (ws == AppWorkspace.TELEDRIVE) teledriveName else lumenName
                                    val hasUpload = if (ws == AppWorkspace.TELEDRIVE) teledriveActiveUpload else lumenActiveUpload
                                    val iconSize = (animHeight * 0.54f).coerceIn(17.dp, 26.dp)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .clip(CircleShape)
                                            .colorOsSpringPress(0.94f)
                                            .clickable(role = Role.Tab) {
                                                if (!selected) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    onSelectWorkspace(ws)
                                                }
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = contentDesc,
                                            tint = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(iconSize)
                                        )
                                        if (hasUpload) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(top = 4.dp, end = 6.dp)
                                                    .size(6.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        MaterialTheme.colorScheme.primary.copy(
                                                            alpha = pulseAlpha?.value ?: 0.4f
                                                        )
                                                    )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                TopCornerSyncButton(
                        isEnabled = lumenAutoBackupEnabled,
                        isSyncing = lumenActiveUpload,
                        contentDescription = "Toggle Auto Backup for $lumenName",
                        barSize = animHeight,
                        backdrop = backdrop,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSyncLumen()
                        }
                    )
                }
            }
            liveAlertPill?.invoke(activeWorkspace, onSelectWorkspace)
        }
    }
}

@Composable
private fun TopCornerSyncButton(
    isEnabled: Boolean,
    isSyncing: Boolean,
    contentDescription: String,
    barSize: Dp,
    backdrop: GlassBackdrop?,
    onClick: () -> Unit
) {
    val size = barSize.coerceIn(36.dp, 44.dp)
    // Only spin while a sync is actually running; an idle button should not hold a frame loop.
    val spinAngle = if (isSyncing) {
        val spinTransition = rememberInfiniteTransition(label = "syncSpin")
        spinTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)),
            label = "syncAngle"
        )
    } else {
        null
    }
    val highlighted = isEnabled || isSyncing
    val liquidGlass = LocalColorOsMode.current
    val activeFill = MaterialTheme.colorScheme.primaryContainer.copy(
        alpha = if (liquidGlass) 0.52f else 1f
    )
    val inactiveFill = ColorOsStyle.cardContainerColor(MaterialTheme.colorScheme.surfaceContainerHigh)
    Surface(
        modifier = Modifier
            .size(size)
            .colorOsSpringPress(0.90f)
            .clip(CircleShape)
            .let { m ->
                if (backdrop != null && liquidGlass) {
                    m.liquidGlass(
                        backdrop,
                        if (highlighted) {
                            GlassStyles.indicator(MaterialTheme.colorScheme.primaryContainer)
                        } else {
                            GlassStyles.bar(null, MaterialTheme.colorScheme.surfaceContainerHigh)
                        }
                    )
                } else {
                    m
                }
            }
            .clickable(role = Role.Button, onClick = onClick),
        shape = CircleShape,
        color = when {
            backdrop != null && liquidGlass && highlighted -> MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)
            backdrop != null && liquidGlass -> Color.Transparent
            highlighted -> activeFill
            else -> inactiveFill
        },
        contentColor = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        border = if (highlighted) {
            BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
        } else {
            ColorOsStyle.glassBorder(emphasized = false)
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Rounded.Sync,
                contentDescription = contentDescription,
                tint = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .then(if (isSyncing) Modifier.rotate(spinAngle?.value ?: 0f) else Modifier)
            )
        }
    }
}

/** One spec for both directions so the bar leaves exactly the way it arrives. */
private fun railSizeSpec() = tween<IntSize>(
    durationMillis = BAR_SLIDE_MS,
    easing = FastOutSlowInEasing
)

private fun barSlideSpec() = tween<IntOffset>(
    durationMillis = BAR_SLIDE_MS,
    easing = FastOutSlowInEasing
)

private val BAR_CORNER = 32.dp
private val BAR_MARGIN = 12.dp
private val BAR_HEIGHT = 64.dp
private val PILL_HEIGHT = 44.dp
private val BAR_PADDING = (BAR_HEIGHT - PILL_HEIGHT) / 2
private val ITEM_PADDING = 12.dp

private fun NavDestination?.belongsTo(destination: TopLevelDestination, rail: Boolean): Boolean {
    if (this == null) return false
    if (hasRoute(destination.route::class)) return true
    return when (destination) {
        TopLevelDestination.GALLERY -> hasRoute(Route.GalleryAlbum::class)
        TopLevelDestination.SETTINGS -> rail && (
                hasRoute(Route.SettingsSection::class) ||
                        hasRoute(Route.Channels::class) ||
                        hasRoute(Route.Exclusions::class) ||
                        hasRoute(Route.Proxy::class)
                )

        else -> false
    }
}

internal fun navigateTopLevel(
    navController: NavHostController,
    tabSwitch: TabSwitch,
    from: Int,
    destination: TopLevelDestination
) {
    if (!navController.isReadyForNavigation) return
    tabSwitch.begin(from, destination.ordinal)
    while (navController.previousBackStackEntry?.destination?.hasRoute(Route.Home::class) == false) {
        if (!navController.popBackStack()) break
    }
    navController.navigate(destination.route) {
        popUpTo(Route.Home) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private const val BAR_SLIDE_MS = 450

private const val NAV_READY_TIMEOUT_MS = 5_000L
private const val NAV_READY_POLL_MS = 50L
