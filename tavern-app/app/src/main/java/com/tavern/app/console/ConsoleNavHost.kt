package com.tavern.app.console

import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.tavern.app.console.pages.*
import com.tavern.app.console.components.pendingNoticeText
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.tasks.TaskCenter
import com.tavern.app.update.PeriodicUpdateChecker
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.ApplySystemBars
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.offsetSpring
import com.tavern.app.console.components.BottomBarTab
import com.tavern.app.console.components.ConsoleBottomBar
import com.tavern.app.util.AppToast
import kotlinx.coroutines.launch
import androidx.compose.ui.input.pointer.pointerInput

// Four top-level destinations. Sub-pages are pushed on top and hide the bar so
// they keep the full height for lists and editors.
private val ConsoleTabs = listOf(
    BottomBarTab("home", "首页", Icons.Outlined.Home),
    BottomBarTab("data", "数据", Icons.Outlined.Archive),
    BottomBarTab("extensions", "扩展", Icons.Outlined.Extension),
    BottomBarTab("settings", "设置", Icons.Outlined.Settings),
)

// The fade is shorter than the travel: it only has to take the edge off the two pages meeting, and
// a fade that outlasted the slide left the arriving page sitting at its final place while still
// translucent.
/** Back runs in one short move; see the pop transitions for why it is not a spring. */
private const val POP_MS = 180

private const val ROUTE_FADE_MS = 160

// The one thing the notification permission is for: the running-service notice. The island is one
// narrow slot, so the line names the purpose rather than arguing for it.
private const val NOTIFICATION_NOTICE = "开启通知，显示运行状态"

// Long enough to be read in the bar, short enough that the slot returns to the operations that
// share it. Acting on the notice is optional, so it leaves rather than waiting to be dismissed.
private const val NOTIFICATION_NOTICE_MS = 5_000L

// Which top-level tab a sub-page belongs to, keyed by the route with its query
// and path arguments stripped. Used to highlight the owning tab and to route
// cross-tab jumps through that tab instead of stacking pages across tabs.
private val SubPageParent = mapOf(
    "backup_run" to "data",
    "backup_monitor" to "data",
    "restore" to "data",
    "auto_backup" to "data",
    "storage" to "data",
    "files" to "data",
    "status" to "home",
    "logs" to "home",
    // The chat page belongs to the agent page, and the agent page lives in the extensions hub.
    // Filed under "home" it made every entry push the home tab first and drop the hub from the
    // stack, so Back from the chat landed on the home tab with the agent page gone.
    // The clear-cache page is reached from the data tab's storage block, so it
    // belongs to that tab: pointing it at settings made Back land on a tab the
    // reader had never opened.
    "cache" to "data",
    "memory_tasks" to "home",
    "update" to "settings",
    "access" to "home",
    "settings_optimize" to "settings",
    "guide" to "settings",
    "settings_perf" to "settings",
    "settings_about" to "settings",
)

// "update?summary=false" -> "update", "files/a%2Fb" -> "files".
/**
 * Back that always lands somewhere.
 *
 * A plain `popBackStack()` returns false on a stack with nothing behind the page — the tap then
 * does nothing, which reads as a broken button. Landing on home is what the reader wanted either
 * way.
 */
private fun NavHostController.popOrHome() {
    if (popBackStack()) return
    navigate("home") {
        popUpTo(graph.startDestinationId) { inclusive = true }
        launchSingleTop = true
    }
}

private fun baseRoute(route: String?): String? =
    route?.substringBefore('?')?.substringBefore('/')

/**
 * Whether arriving at [route] may ask Navigation for a state saved under it.
 *
 * Only a tab that can be popped off the stack owns such a state. The graph's start destination is
 * never popped, so it never owns one — and a `popUpTo` at it with `saveState` still records the
 * stack being popped under its id. Asking for `restoreState` on the way to the start destination
 * therefore does not land on it: it reinstalls that recorded stack, which is how a press on the
 * home tab could put the reader back on the tab they had just left. Home has nothing to restore;
 * the entry already there is reused instead.
 */
internal fun restoresSavedStateOnArrive(route: String, startDestination: String = "home"): Boolean =
    route != startDestination

/** What one press on a bottom-bar tab asks for. */
internal enum class TabPressKind {
    /** Already at this tab's root: go back to the top of the page. */
    RESET,

    /** One page down inside this tab: the press is the way out of its own sub-pages. */
    POP_TO_TAB,

    /** Another tab: switch to it. */
    SWITCH,
}

/**
 * How the bar should read a press on [tabRoute] from where the console is now.
 *
 * Pulled out of the click handler so the three cases stay pinned by tests: re-tapping the current
 * tab resets its page, a press inside a tab pops back to its root, and anything else is a switch.
 */
internal fun tabPressFor(tabRoute: String, currentRoute: String?, selectedTabRoute: String?): TabPressKind =
    when {
        currentRoute == tabRoute -> TabPressKind.RESET
        selectedTabRoute == tabRoute -> TabPressKind.POP_TO_TAB
        else -> TabPressKind.SWITCH
    }

private fun selectedTabOf(route: String?): String? {
    val base = baseRoute(route) ?: return null
    return SubPageParent[base] ?: base
}

@Composable
fun ConsoleNavHost(
    onBack: () -> Unit,
    startRoute: String = "home",
    /**
     * Increments when the console is entered from the tavern. The nav graph survives that trip, so
     * this is what pulls it back to the home tab instead of leaving the reader where they were.
     */
    returnToHomeKey: Int = 0,
    onStartRouteApplied: () -> Unit = {},
    tavernInBackground: Boolean = false,
    onEnterTavern: () -> Unit,
    onRefreshTavern: () -> Unit = {},
    onRestartNode: () -> Unit = {},
    onStopNode: () -> Unit = {},
    onStartNode: () -> Unit = {},
    onCancelEnterTavern: () -> Unit = {},
    /**
     * Opens the system permission dialog for notifications. Called only from the home tab's notice,
     * which is where the reader is told what the notifications carry.
     */
    onRequestNotificationPermission: () -> Unit = {}
) {
    val navController: NavHostController = rememberNavController()
    val activity = LocalContext.current as? androidx.activity.ComponentActivity
    if (activity == null) {
        Log.e("ConsoleNavHost", "LocalContext is not a ComponentActivity, cannot create ViewModel")
        return
    }
    val viewModel: ConsoleViewModel = viewModel(viewModelStoreOwner = activity)
    val motion = LocalFluentMotion.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    // The bar icons live on the window rather than in the composition, so the switch on the
    // settings page redrew the page and left the icons in the mode the app started in until the
    // window was re-applied on the next return. Reading the state here keeps the two in step.
    val isDark by ThemeState.isDarkMode.collectAsState()
    ApplySystemBars(isDark)

    // Short reports from every page — saved, copied, failed — are drawn in the console itself,
    // above the tab bar, where the reader is already looking. The platform toast remains the
    // fallback for callers that run while the console is not composed, such as the tavern's
    // WebView. A new report replaces the one on screen, the way a toast replaces its predecessor,
    // instead of queueing behind it for four seconds.
    val snackbarHostState = remember { SnackbarHostState() }
    DisposableEffect(Unit) {
        AppToast.attachHost()
        onDispose { AppToast.detachHost() }
    }
    LaunchedEffect(Unit) {
        var showing: kotlinx.coroutines.Job? = null
        AppToast.messages.collect { message ->
            showing?.cancel()
            showing = launch {
                snackbarHostState.showSnackbar(
                    message = message.text,
                    duration = if (message.duration == android.widget.Toast.LENGTH_LONG) {
                        SnackbarDuration.Long
                    } else {
                        SnackbarDuration.Short
                    },
                )
            }
        }
    }

    val initialRoute = if (startRoute == "update") "update?summary=false" else startRoute
    LaunchedEffect(initialRoute) {
        if (initialRoute != "home" && navController.currentDestination?.route == "home") {
            navController.navigate(initialRoute) { launchSingleTop = true }
        }
        // Report the route as consumed. Leaving it set makes every later
        // recreation of this composable replay the jump, so leaving the tavern
        // throws the user back onto the update page instead of the home tab.
        if (initialRoute != "home") onStartRouteApplied()
    }

    // Long-running work is registered with TaskCenter by the objects that own it; the host hands
    // over the two operations its view model holds and reads the one list back. Nothing here
    // decides what runs or in which order the island shows it.
    LaunchedEffect(viewModel) {
        TaskCenter.bindOperations(viewModel.backupState, viewModel.restoreState)
    }
    // The notice is printed while the console is on screen; an operation that ends while the
    // reader is in the tavern printed nothing there and prints nothing on return.
    DisposableEffect(Unit) {
        TaskCenter.setConsoleVisible(true)
        onDispose { TaskCenter.setConsoleVisible(false) }
    }
    val nodeRunning by com.tavern.app.node.NodeState.state.collectAsState()
    LaunchedEffect(nodeRunning) {
        // The polling itself lives outside this screen: work that keeps running after the page is
        // gone has to keep being reported after the page is gone. It also finds the port on its
        // own and keeps looking: this effect only runs again when the node state changes, so a
        // lookup that found nothing here left the island empty for the rest of the session.
        if (nodeRunning != com.tavern.app.node.NodeState.State.RUNNING) {
            TaskCenter.stop()
            return@LaunchedEffect
        }
        TaskCenter.watch()
    }
    val backupReminder by com.tavern.app.backup.BackupState.reminder.collectAsState()
    val activeTasks by TaskCenter.active.collectAsState()

    /**
     * Opens the task centre, whatever is running.
     *
     * Sending each kind of work to the page that started it made one pill lead to five different
     * screens depending on what the reader cannot see. One page lists every running task: one
     * destination, and no mapping to keep in step.
     */
    fun gotoTask() {
        navController.navigate("memory_tasks") { launchSingleTop = true }
    }

    // One-shot completion notice. The center decides when an operation ends and what its ending
    // says; the slot it takes is this screen's to time.
    var versionNoticeText by remember { mutableStateOf<String?>(null) }
    var updateNoticeText by remember { mutableStateOf<String?>(null) }
    val doneNotice by TaskCenter.notice.collectAsState()

    LaunchedEffect(doneNotice) {
        if (doneNotice != null) {
            kotlinx.coroutines.delay(2600)
            TaskCenter.dismissNotice()
        }
    }

    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val selectedTabRoute = selectedTabOf(currentRoute)

    // A switch that only the next service start can honour leaves this true until the reader
    // takes the restart. Shown only while the service is up: a stopped one reads the options
    // when it starts, so there is nothing to restart.
    val coreRestartPending by SettingsState.coreRestartPending.collectAsState()
    val nodeState by com.tavern.app.node.NodeState.state.collectAsState()

    // A check runs while the console may be closed, so the announcement waits
    // here for the next time the home tab is in front. Keyed on the notice text
    // so a version found later in the same session still gets announced once.
    val pendingUpdates by PeriodicUpdateChecker.pendingUpdates.collectAsState()
    // The announcement is a reminder: it holds the slot for five seconds and leaves.
    // Acting on it is optional, so it does not sit in the console bar afterwards.
    LaunchedEffect(currentRoute, pendingUpdates, doneNotice, versionNoticeText) {
        if (currentRoute != "home") return@LaunchedEffect
        if (doneNotice != null || versionNoticeText != null) return@LaunchedEffect
        // A first launch on a new build owes the reader that build's own summary
        // first; this effect runs again once the reminder releases the slot.
        if (SettingsState.shouldShowVersionSummary(context)) return@LaunchedEffect
        val notice = pendingNoticeText(pendingUpdates) ?: return@LaunchedEffect
        updateNoticeText = notice
        try {
            kotlinx.coroutines.delay(5000)
        } finally {
            updateNoticeText = null
        }
    }

    // The one-shot version reminder takes the slot for its five seconds; the update
    // announcement waits for it instead of the other way round, because that
    // announcement no longer expires and would otherwise hold the slot forever.
    LaunchedEffect(currentRoute) {
        if (currentRoute != "home") {
            return@LaunchedEffect
        }
        if (!SettingsState.shouldShowVersionSummary(context)) {
            return@LaunchedEffect
        }
        val versionName = try {
            context.packageManager
                .getPackageInfo(context.packageName, 0)
                .versionName
                ?: "当前版本"
        } catch (_: Exception) {
            "当前版本"
        }
        versionNoticeText = "v$versionName 更新日志"
        SettingsState.markVersionSummarySeen(context)
        try {
            kotlinx.coroutines.delay(5000)
        } finally {
            versionNoticeText = null
        }
    }

    // Notifications are asked for here rather than at launch: the sentence about what they carry
    // has to be on screen before the system dialog is, and at launch there is no screen yet. The
    // slot is shared with the notices above, so the ask waits for them and shows once a session;
    // the answer is kept either way, so a refusal is not put in front of the reader again.
    var notificationNoticeText by remember { mutableStateOf<String?>(null) }
    var notificationNoticeShown by remember { mutableStateOf(false) }
    LaunchedEffect(currentRoute, activeTasks, doneNotice, versionNoticeText, updateNoticeText) {
        if (notificationNoticeShown) return@LaunchedEffect
        if (currentRoute != "home") return@LaunchedEffect
        // The island is one slot: a running operation and a report both outrank a sentence that
        // can wait for the next quiet moment on this tab.
        if (activeTasks.isNotEmpty()) return@LaunchedEffect
        if (doneNotice != null || versionNoticeText != null || updateNoticeText != null) {
            return@LaunchedEffect
        }
        if (!PeriodicUpdateChecker.shouldRequestNotificationPermission(context)) {
            return@LaunchedEffect
        }
        notificationNoticeShown = true
        notificationNoticeText = NOTIFICATION_NOTICE
    }

    // The line leaves on its own after a few seconds. The wait lives here rather than at the end
    // of the gate above: that effect restarts whenever the slot's other occupants change, and a
    // restart cancels the wait, which took the line down in the same frame it went up.
    LaunchedEffect(notificationNoticeText) {
        if (notificationNoticeText == null) return@LaunchedEffect
        kotlinx.coroutines.delay(NOTIFICATION_NOTICE_MS)
        notificationNoticeText = null
    }

    // Back on a sub-page pops it; back on a top-level tab leaves the console.
    BackHandler {
        if (!navController.popBackStack()) onBack()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // The strip behind the status bar and the page area share the page colour; leaving
            // this at surface drew a white band above every grey tab page.
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .clipToBounds()
            // A tap on empty space means the reader is done typing, and a caret left blinking in a
            // field somewhere behind the page they moved on to reads as the app ignoring them.
            // The gesture only fires for taps no child consumed, which is what keeps buttons,
            // fields and list rows working: each of those takes its own tap first.
            .pointerInput(Unit) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            }
    ) {
        val tabOrder = ConsoleTabs.map { it.route }
        // Where the arriving page comes from and how far it travels. One rule feeds all four
        // slots below so they stay mirror images: a page that slides in while the one it replaces
        // sits still reads as a swap, not as a move.
        //
        // One move for every route change, in the direction the reader went: a tab follows the
        // bar's own order, a sub-page arrives from the trailing edge and a pop undoes that. A
        // cross-fade was tried for tabs and taken back out — with both pages fading in place the
        // content looks like it grows out of the middle instead of arriving from a side, and the
        // console then had two different page transitions.
        val travelOf = { fromRoute: String?, toRoute: String?, popping: Boolean ->
            val from = fromRoute?.let { tabOrder.indexOf(it) } ?: -1
            val to = toRoute?.let { tabOrder.indexOf(it) } ?: -1
            when {
                from >= 0 && to >= 0 && from != to -> (if (to > from) 1 else -1) to 6
                popping -> -1 to 6
                else -> 1 to 6
            }
        }
        Box(modifier = Modifier.weight(1f).imePadding()) {
            // Remounted when the reader comes back from the tavern, so the graph starts at home
            // again. Navigating there instead played the page slide while the screen was still
            // cross-fading in, and the two motions together read as the page stretching open.
            key(returnToHomeKey) {
            NavHost(
                navController = navController,
                startDestination = "home",
                // Edge to edge turns off the platform's own resize: with
                // setDecorFitsSystemWindows(false) the window keeps its full height when the keyboard
                // comes up, so every field under it stays under it. Applying the inset on the
                // container above shrinks the whole content area once, for every page, and Compose's
                // bring-into-view then scrolls the focused field above the keyboard. Insets are
                // consumed as they are applied, so a surface that pads for the keyboard itself (the
                // file editor) sees nothing left to add and is not padded twice.
                modifier = Modifier.fillMaxSize(),
                // The travel is a spring so a half-finished move can be reversed by the next press
                // and continue from where it got to; the cross-fade stays a tween, because alpha
                // above 1 clamps and the overshoot would show as the page pausing at the end. The
                // page that leaves steps aside by half the distance and clears early: fading it
                // over the whole move left two half-transparent pages on screen at once.
                enterTransition = {
                    val (sign, span) = travelOf(
                        initialState.destination.route, targetState.destination.route, false
                    )
                    slideInHorizontally(
                        animationSpec = motion.offsetSpring(motion.pageF),
                    ) { sign * it / span } + fadeIn(tween(ROUTE_FADE_MS, easing = motion.easingMove))
                },
                exitTransition = {
                    val (sign, span) = travelOf(
                        initialState.destination.route, targetState.destination.route, false
                    )
                    slideOutHorizontally(
                        animationSpec = motion.offsetSpring(motion.pageF),
                    ) { -sign * it / (span * 2) } + fadeOut(tween(ROUTE_FADE_MS, easing = motion.easingMove))
                },
                // Back is one short horizontal move, the form WeChat and Quark use. A spring here
                // ran long enough that the leaving page was still on screen, and still taking
                // touches, well after the reader had aimed at the next one.
                popEnterTransition = {
                    val (sign, span) = travelOf(
                        initialState.destination.route, targetState.destination.route, true
                    )
                    slideInHorizontally(
                        animationSpec = tween(POP_MS, easing = motion.easingMove),
                    ) { sign * it / span } + fadeIn(tween(POP_MS, easing = motion.easingMove))
                },
                popExitTransition = {
                    val (sign, span) = travelOf(
                        initialState.destination.route, targetState.destination.route, true
                    )
                    slideOutHorizontally(
                        animationSpec = tween(POP_MS, easing = motion.easingMove),
                    ) { -sign * it / (span * 2) } + fadeOut(tween(POP_MS / 2, easing = motion.easingMove))
                }
            ) {
                composable("home") {
                    ConsoleHomeTab(
                        onEnterTavern = onEnterTavern,
                        onCancelEnterTavern = onCancelEnterTavern,
                        tavernInBackground = tavernInBackground,
                        onRefreshTavern = onRefreshTavern,
                        onStartNode = onStartNode,
                        onRestartNode = onRestartNode,
                        onNavigate = { route -> navController.navigateRoute(route) },
                        tasks = activeTasks,
                        doneNotice = doneNotice,
                        versionNoticeText = versionNoticeText,
                        updateNoticeText = updateNoticeText,
                        backupNoticeText = backupReminder,
                        notificationNoticeText = notificationNoticeText,
                        onNotificationNoticeClick = {
                            notificationNoticeText = null
                            onRequestNotificationPermission()
                        },
                        onBackupNoticeClick = {
                            com.tavern.app.backup.BackupState.clearReminder()
                            navController.navigate("backup_run") { launchSingleTop = true }
                        },
                        onVersionNoticeClick = {
                            versionNoticeText = null
                            navController.navigate("update?summary=true") { launchSingleTop = true }
                        },
                        onUpdateNoticeClick = {
                            updateNoticeText = null
                            // The notice announces a version, so the reader arrives wanting
                            // to know what changed: the page opens the release notes for it.
                            navController.navigate("update?summary=false&log=true") { launchSingleTop = true }
                        },
                        onGotoTask = { gotoTask() }
                    )
                }
                composable("data") {
                    ConsoleDataTab(
                        viewModel = viewModel,
                        onNavigate = { route -> navController.navigateRoute(route) }
                    )
                }
                composable("extensions") {
                    ExtensionsHubScreen(
                        onBack = { },
                        onRefreshTavern = onRefreshTavern,
                        onNavigateToFiles = { path ->
                            val encoded = java.net.URLEncoder.encode(path, "UTF-8")
                            navController.navigate("files/$encoded") { launchSingleTop = true }
                        },
                        onNavigate = { route -> navController.navigateRoute(route) },
                        asTab = true
                    )
                }
                composable("settings") {
                    SettingsScreen(
                        onNavigate = { route -> navController.navigateRoute(route) }
                    )
                }
                composable("access") {
                    SettingsAccessScreen(onBack = { navController.popOrHome() })
                }
                composable("settings_optimize") {
                    SettingsOptimizeScreen(onBack = { navController.popOrHome() })
                }
                composable("settings_perf") {
                    SettingsPerfScreen(onBack = { navController.popOrHome() })
                }
                composable("settings_about") {
                    SettingsAboutScreen(onBack = { navController.popOrHome() })
                }
                composable("guide") {
                    GuideScreen(onBack = { navController.popOrHome() })
                }

                composable("backup_run") {
                    BackupScreen(
                        viewModel = viewModel,
                        onBack = { navController.popOrHome() },
                        onNavigate = { route -> navController.navigateRoute(route) },
                    )
                }
                composable("auto_backup") {
                    AutoBackupScreen(
                        viewModel = viewModel,
                        onBack = { navController.popBackStack() },
                    )
                }
                composable("backup_monitor") {
                    BackupMonitorScreen(onBack = { navController.popOrHome() })
                }
                composable("memory_tasks") {
                    com.tavern.app.console.pages.TaskCenterScreen(onBack = { navController.popOrHome() })
                }
                composable("restore") { entry ->
                    val currentEntry by navController.currentBackStackEntryAsState()
                    RestoreScreen(
                        viewModel = viewModel,
                        // False the moment this destination stops being the current one, which is
                        // before its exit animation ends. The rows stop answering, so a tap aimed
                        // at the next page cannot open this page's detail sheet on the way out.
                        interactive = entry.id == currentEntry?.id,
                        onBack = { navController.popOrHome() },
                        // Restoring restarts the core, and a restart re-lays the graph under the
                        // dialog that is still on screen; when the pop finds no home entry it
                        // returns false and the button does nothing. Rebuilding the stack lands on
                        // home either way.
                        onRestoreComplete = {
                            if (!navController.popBackStack("home", false)) {
                                navController.navigate("home") {
                                    popUpTo(navController.graph.startDestinationId) { inclusive = true }
                                    launchSingleTop = true
                                }
                            }
                        },
                        onOpenInFileManager = { path ->
                            navController.navigate("files/${java.net.URLEncoder.encode(path, "UTF-8")}")
                        }
                    )
                }
                composable("status") {
                    ServerStatusScreen(
                        viewModel = viewModel,
                        onBack = { navController.popOrHome() },
                        onStartNode = onStartNode,
                        onStopNode = onStopNode,
                        onRestartNode = onRestartNode,
                        onNavigate = { route -> navController.navigateRoute(route) }
                    )
                }
                composable("logs") {
                    LogScreen(onBack = { navController.popOrHome() })
                }
                composable("storage") {
                    StorageScreen(viewModel = viewModel, onBack = { navController.popOrHome() })
                }
                composable(
                    route = "update?summary={summary}&log={log}",
                    arguments = listOf(
                        androidx.navigation.navArgument("summary") {
                            type = androidx.navigation.NavType.BoolType
                            defaultValue = false
                        },
                        androidx.navigation.navArgument("log") {
                            type = androidx.navigation.NavType.BoolType
                            defaultValue = false
                        }
                    )
                ) { backStackEntry ->
                    VersionScreen(
                        viewModel = viewModel,
                        onBack = { navController.popOrHome() },
                        initialVersionSummaryExpanded = backStackEntry.arguments?.getBoolean("summary") == true,
                        openPendingLogOnStart = backStackEntry.arguments?.getBoolean("log") == true,
                    )
                }
                composable("cache") {
                    ClearCacheScreen(viewModel = viewModel, onBack = { navController.popOrHome() })
                }
                composable("files") {
                    FileManagerScreen(onBack = { navController.popOrHome() })
                }
                composable(
                    route = "files/{path}",
                    arguments = listOf(androidx.navigation.navArgument("path") { type = androidx.navigation.NavType.StringType })
                ) { backStackEntry ->
                    val path = java.net.URLDecoder.decode(backStackEntry.arguments?.getString("path") ?: "", "UTF-8")
                    FileManagerScreen(onBack = { navController.popOrHome() }, initialPath = path)
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
            ) { data ->
                Snackbar(
                    snackbarData = data,
                    shape = AppCardShape,
                )
            }

            // Sits over the page rather than in it: switching a startup-only option is a decision
            // to restart, not a reason to leave the page the switch is on. The two pages that put
            // their own action in this corner keep it: ours stacks above theirs instead of on top
            // of it. Material's FAB is 56dp and those pages pad it by 16dp, so clearing them costs
            // 72dp on top of the same margin.
            val cornerTaken = baseRoute(currentRoute) in setOf("extensions", "files")
            if (coreRestartPending &&
                nodeState == com.tavern.app.node.NodeState.State.RUNNING
            ) {
                val accent = LocalAppColors.current.accent
                ExtendedFloatingActionButton(
                    onClick = { onRestartNode() },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(
                            end = AppSpacing.lg,
                            bottom = AppSpacing.lg + (if (cornerTaken) 72.dp else 0.dp),
                        ),
                    containerColor = accent,
                    contentColor = MaterialTheme.colorScheme.surface,
                    icon = {
                        Icon(
                            Icons.Outlined.Autorenew,
                            contentDescription = null,
                            modifier = Modifier.size(AppDimens.iconMd),
                        )
                    },
                    text = { Text("重启核心服务") },
                )
            }
        }
        }

        ConsoleBottomBar(
            tabs = ConsoleTabs,
            selectedTabRoute = selectedTabRoute,
            onSelect = { tab ->
                // The extensions hub keeps sub-pages as internal state, so its
                // nav route stays "extensions" while a sub-page is open.
                // Re-tapping the tab resets that internal state; crossing
                // tabs still goes through the nav controller like every other tab.
                fun openTab() {
                    navController.navigate(tab.route) {
                        // A tab the reader left keeps what it was showing: the
                        // scroll position, the open block, the filter. Without
                        // these the entry is destroyed on the way out and rebuilt
                        // from the top on the way back, which is what makes a tab
                        // bar feel like four separate pages rather than four
                        // places in one.
                        popUpTo(navController.graph.startDestinationId) {
                            saveState = true
                            inclusive = false
                        }
                        // Never for the start destination: see [restoresSavedStateOnArrive].
                        restoreState = restoresSavedStateOnArrive(tab.route)
                        launchSingleTop = true
                    }
                }
                when (tabPressFor(tab.route, currentRoute, selectedTabRoute)) {
                    TabPressKind.RESET -> {
                        // At this tab's root already: the press has nowhere to go, so it does
                        // what the same press does in every other app and returns the page to
                        // the top.
                        if (tab.route == "extensions") {
                            ExtensionsTabRequest.request(ExtensionsTabRequest.RESET_TAB)
                        } else {
                            TabScrollRequest.request(tab.route)
                        }
                    }
                    // Inside this tab, one page down. Restoring the tab's saved stack would put
                    // the reader back on the page they are already looking at, so the press would
                    // read as ignored; the tab is the way out of its own sub-pages.
                    TabPressKind.POP_TO_TAB -> {
                        if (!navController.popBackStack(tab.route, inclusive = false)) openTab()
                    }
                    TabPressKind.SWITCH -> openTab()
                }
            },
        )
    }
}

private fun NavHostController.navigateRoute(route: String) {
    val destination = if (route == "update") "update?summary=false" else route
    val owner = SubPageParent[baseRoute(destination)]
    // Sub-pages belong to a tab. Jumping into one from another tab switches to
    // that tab first, otherwise the settings tab ends up stacked above a home
    // page and Back disagrees with the highlighted tab.
    if (owner != null && owner != selectedTabOf(currentDestination?.route)) {
        navigate(owner) {
            // Saved, not restored: this hop is about to push the page the caller asked for, and
            // restoring the tab's own stack first would leave whatever was open under it, so
            // Back would land on a page nobody navigated to.
            popUpTo(graph.startDestinationId) {
                saveState = true
                inclusive = false
            }
            launchSingleTop = true
        }
    }
    // A tab replaces the stack instead of piling onto it: the bottom bar treats tabs as
    // siblings, and a route that keeps appending them makes Back walk through every visit.
    // The state saved on the way out is what lets a tab come back as it was left.
    if (owner == null && ConsoleTabs.any { it.route == destination }) {
        navigate(destination) {
            popUpTo(graph.startDestinationId) {
                saveState = true
                inclusive = false
            }
            restoreState = restoresSavedStateOnArrive(destination)
            launchSingleTop = true
        }
        return
    }
    navigate(destination) { launchSingleTop = true }
}

