package com.tavern.app.console

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalContext
import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.CompletionNotice
import com.tavern.app.console.components.ConsoleTopBar
import com.tavern.app.console.components.DialogConfirmButton
import com.tavern.app.console.components.ListGroup
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.components.PortEditDialog
import com.tavern.app.console.components.RoundedProgressBar
import com.tavern.app.console.components.StatTile
import com.tavern.app.console.components.appOutlinedButtonBorder
import com.tavern.app.console.components.appOutlinedButtonColors
import com.tavern.app.console.components.AppSwitch
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.expandSizeSpring
import com.tavern.app.console.theme.staggeredEntrance
import com.tavern.app.node.NodeRuntimeStats
import com.tavern.app.node.NodeState
import com.tavern.app.util.AppToast
import com.tavern.app.util.AssetExtractor
import com.tavern.app.util.JsonUtil
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Home tab. The first block is live service data, so the screen opens with
// information rather than a list of entry points; navigation to the other
// areas lives in the bottom bar.

@Composable
fun ConsoleHomeTab(
    onEnterTavern: () -> Unit,
    tavernInBackground: Boolean = false,
    onRefreshTavern: () -> Unit,
    onNavigate: (String) -> Unit,
    onStartNode: () -> Unit = {},
    onRestartNode: () -> Unit = {},
    tasks: List<ConsoleTask> = emptyList(),
    onGotoTask: () -> Unit = {},
    doneNotice: CompletionNotice? = null,
    versionNoticeText: String? = null,
    updateNoticeText: String? = null,
    backupNoticeText: String? = null,
    /** The line that explains what notifications carry; a tap opens the system request. */
    notificationNoticeText: String? = null,
    onVersionNoticeClick: () -> Unit = {},
    onUpdateNoticeClick: () -> Unit = {},
    onBackupNoticeClick: () -> Unit = {},
    onNotificationNoticeClick: () -> Unit = {},
    onCancelEnterTavern: () -> Unit = {},
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val state by NodeState.state.collectAsState()
    val port by NodeState.port.collectAsState()
    val runningSince by NodeState.runningSince.collectAsState()
    // The boot's own readings — progress, phase text, the last error — are collected by the two
    // composables that show them, not here. While the core unpacks they change several times a
    // second, and a page-level read redrew the tiles and the rows under them on every one.
    val startInFlight by NodeState.startInFlight.collectAsState()

    val isRunning = state == NodeState.State.RUNNING
    val isStarting = state == NodeState.State.STARTING || startInFlight
    var coreVersion by remember { mutableStateOf("") }
    var showStarting by remember { mutableStateOf(false) }
    var showPortDialog by remember { mutableStateOf(false) }
    var keepAlive by remember { mutableStateOf(SettingsState.keepTavernAlive()) }

    LaunchedEffect(Unit) {
        // The installed core's own package.json, with no fallback: a literal here outlived the
        // core it named, and the tile already prints a dash when the version cannot be read.
        coreVersion = withContext(Dispatchers.IO) {
            JsonUtil.readVersion(
                File(AssetExtractor.getCoreDir(context), "package.json"),
                "",
            )
        }
    }

    // Poll RSS while the service runs; /proc scanning is cheap but not free,
    // and the value only matters while the process exists.
    //
    // Both readings live in the tiles that show them rather than here. Held at page level, a
    // tick every second invalidated this whole composable — the tiles, the entry plate, the
    // settings rows — and the page re-laid itself out once a second while the reader scrolled it.
    val scroll = rememberScrollState()
    val scrollRequest by TabScrollRequest.route.collectAsState()
    LaunchedEffect(scrollRequest) {
        if (scrollRequest == "home") {
            // Consumed after the scroll: the request is this effect's key, so clearing it first
            // would restart the effect and cancel the animation.
            scroll.animateScrollTo(0)
            TabScrollRequest.consume()
        }
    }

    // The dialog reports a boot that is still running. Once the boot stops being in
    // flight the report is over — running means the tavern is opening, failed means
    // the console home carries the error — so the dialog closes itself instead of
    // parking at the end of its bar until the reader dismisses it by hand.
    LaunchedEffect(isStarting, showStarting) {
        if (showStarting && !isStarting) showStarting = false
    }

    if (showStarting) {
        StartingProgressDialog(
            onClose = {
                showStarting = false
                onCancelEnterTavern()
            }
        )
    }

    if (showPortDialog) {
        PortEditDialog(
            currentPort = SettingsState.nodePort(),
            onDismiss = { showPortDialog = false },
            // The running service keeps answering on the old port until it is restarted, so the
            // change only takes effect once that restart runs; the console cannot show the new
            // number before then either.
            onSaved = { onRestartNode() }
        )
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            ConsoleTopBar(
                tasks = tasks,
                // However many tasks the island counts, the press opens the one page that lists
                // them: the dropdown panel showed the same list in a narrower slot, and only for
                // a count it could not name.
                onInflightClick = { onGotoTask() },
                doneNotice = doneNotice,
                versionNoticeText = versionNoticeText,
                updateNoticeText = updateNoticeText,
                backupNoticeText = backupNoticeText,
                notificationNoticeText = notificationNoticeText,
                onVersionNoticeClick = onVersionNoticeClick,
                onUpdateNoticeClick = onUpdateNoticeClick,
                onBackupNoticeClick = onBackupNoticeClick,
                onNotificationNoticeClick = onNotificationNoticeClick
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(bottom = AppSpacing.xxl)
            ) {
                // Data tiles are cards, not full-bleed rows, so they carry their own gutter.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.lg),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg)
                ) {
                    StatTile(
                        label = "端口",
                        value = if (isRunning) port.toString() else "—",
                        modifier = Modifier.weight(1f).staggeredEntrance(0),
                        onClick = { showPortDialog = true }
                    )
                    UptimeTile(
                        running = isRunning,
                        runningSince = runningSince,
                        modifier = Modifier.weight(1f).staggeredEntrance(1)
                    )
                }
                // The grid keeps one gap on both axes: a tighter gap between its rows than
                // between its columns read as two stacked pairs rather than as four tiles.
                Spacer(modifier = Modifier.height(AppSpacing.lg))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.lg),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg)
                ) {
                    MemoryTile(
                        running = isRunning,
                        modifier = Modifier.weight(1f).staggeredEntrance(2)
                    )
                    StatTile(
                        label = "核心",
                        value = coreVersion.ifBlank { "—" },
                        modifier = Modifier.weight(1f).staggeredEntrance(3),
                        onClick = { onNavigate("update") }
                    )
                }

                Spacer(modifier = Modifier.height(AppSpacing.lg))

                HomeEntryPlate(
                    isRunning = isRunning,
                    isStarting = isStarting,
                    tavernInBackground = tavernInBackground,
                    modifier = Modifier.padding(horizontal = AppSpacing.lg),
                    onClick = {
                        when {
                            isRunning -> onEnterTavern()
                            isStarting -> {
                                // Waiting in this dialog is a request to open the tavern;
                                // closing it withdraws the request.
                                showStarting = true
                                onEnterTavern()
                            }
                            else -> onStartNode()
                        }
                    },
                    showRefresh = isRunning,
                    onOpenLogs = { onNavigate("logs") },
                    onRefreshPage = {
                        onRefreshTavern()
                        AppToast.show(context, "页面已刷新", android.widget.Toast.LENGTH_SHORT)
                    }
                )

                Spacer(modifier = Modifier.height(AppSpacing.sectionGap))

                // No heading of its own: a section label over the three rows the
                // group holds would be the skeleton of a larger block. The
                // background switch sits with the service rows it belongs to rather
                // than after the entry points, which is where it ended up when the
                // settings page still owned it.
                ListGroup {
                    ListRow(
                        icon = Icons.Outlined.Dns,
                        title = "服务器状态",
                        // The port is on the tile above; repeating it here made one
                        // screen state the same two facts twice.
                        subtitle = when {
                            isRunning -> "运行中"
                            isStarting -> "启动中"
                            else -> "已停止"
                        },
                        onClick = { onNavigate("status") },
                    )
                    // The row and its switch do the same thing, so the setting can
                    // be reached without aiming at the switch itself.
                    ListRow(
                        icon = Icons.Outlined.Autorenew,
                        title = "后台运行",
                        subtitle = "离开页面后核心继续运行",
                        onClick = {
                            keepAlive = !keepAlive
                            SettingsState.setKeepTavernAlive(context, keepAlive)
                        },
                        trailing = {
                            AppSwitch(
                                checked = keepAlive,
                                onCheckedChange = {
                                    keepAlive = it
                                    SettingsState.setKeepTavernAlive(context, it)
                                },
                            )
                        }
                    )
                    ListRow(
                        icon = Icons.Outlined.Language,
                        title = "浏览器与局域网",
                        onClick = { onNavigate("access") },
                    )
                }
            }
        }
    }
}

// Shared by the row that lays the controls out: an outlined border is the same on
// both, so the controls are told apart by their labels alone.
private val PlateActionPadding = PaddingValues(horizontal = AppSpacing.md, vertical = AppSpacing.xs)
private val PlateActionGap = AppSpacing.md

// The controls draw 40dp and rely on their minimum interactive size to reach the
// 48dp touch target.
private val PlateActionShape = AppCardShape

// The one place the upstream name is shown. Everywhere else the runtime goes by the console's own
// word for it, because a product name in a settings section reads as a second product; the entry
// card is the page that opens that runtime, and there the name is what the reader is looking for.
private const val PLATE_TITLE = "SillyTavern"
private const val ACTION_LOGS = "运行日志"
private const val ACTION_REFRESH = "刷新页面"

/**
 * The boot's progress, in a dialog that owns the numbers it prints.
 *
 * Collecting the phase and the percentage here keeps them out of the page behind: they change
 * several times a second while the core unpacks, and the dialog is the only place that shows them.
 */
@Composable
private fun StartingProgressDialog(onClose: () -> Unit) {
    val phaseText by NodeState.phaseText.collectAsState()
    val progress by NodeState.progress.collectAsState()
    AppAlertDialog(
        onDismissRequest = onClose,
        title = { Text("正在启动服务", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    text = phaseText.ifEmpty { "准备中" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(AppSpacing.md))
                RoundedProgressBar(
                    progress = progress,
                    modifier = Modifier.fillMaxWidth(),
                    color = LocalAppColors.current.accent
                )
            }
        },
        confirmButton = {
            DialogConfirmButton(text = "后台等待", onClick = onClose)
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape
    )
}

/**
 * The entry plate and the state it reports.
 *
 * The boot readings live here rather than on the page: progress and the phase sentence change on
 * every entry the core unpacks, and read one level up they invalidated the four tiles and the
 * settings rows below on each change. The page keeps only what the rest of it shows — whether the
 * service is up, and since when.
 */
@Composable
private fun HomeEntryPlate(
    isRunning: Boolean,
    isStarting: Boolean,
    tavernInBackground: Boolean,
    onClick: () -> Unit,
    showRefresh: Boolean,
    onOpenLogs: () -> Unit,
    onRefreshPage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val state by NodeState.state.collectAsState()
    val progress by NodeState.progress.collectAsState()
    val progressKnown by NodeState.progressKnown.collectAsState()
    val phaseText by NodeState.phaseText.collectAsState()
    val lastError by NodeState.lastError.collectAsState()
    val startInFlight by NodeState.startInFlight.collectAsState()
    // Where the tavern was last opened from outside the app. The runtime records entries whose
    // user agent is not this app's WebView, which is how a browser on the LAN shows up here.
    val externalEntry by produceState<String?>(initialValue = null, tavernInBackground) {
        value = withContext(Dispatchers.IO) { readExternalEntry(context) }
    }
    PrimaryEnterAction(
        isRunning = isRunning,
        isStarting = isStarting,
        status = entryStatus(
            state = state,
            phaseText = phaseText,
            progress = progress,
            progressKnown = progressKnown,
            lastError = lastError,
            tavernInBackground = tavernInBackground,
            externalEntry = externalEntry,
            startInFlight = startInFlight
        ),
        modifier = modifier,
        onClick = onClick,
        showRefresh = showRefresh,
        onOpenLogs = onOpenLogs,
        onRefreshPage = onRefreshPage
    )
}

@Composable
private fun PrimaryEnterAction(
    isRunning: Boolean,
    isStarting: Boolean,
    status: EntryStatus,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    showRefresh: Boolean,
    onOpenLogs: () -> Unit,
    onRefreshPage: () -> Unit
) {
    val appColors = LocalAppColors.current
    val motion = LocalFluentMotion.current
    val progressTrack = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.subtle)

    Column(modifier = modifier.fillMaxWidth()) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppCardShape),

            shape = AppCardShape,
            color = MaterialTheme.colorScheme.surface,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    // Same inset as the page, so the plate's text starts on the line the tiles
                    // above it start on. At md the two columns of the grid and the plate below it
                    // disagreed by four dp, which reads as the plate being indented.
                    .heightIn(min = AppDimens.rowDouble)
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.lg)
                    // A start, a stop and a failure add and remove the second line and the
                    // progress bar. Snapped, the plate changed height in one frame and the two
                    // actions under it jumped with it. The expand tier rather than a tween: the
                    // plate can be collapsed again while it is still growing, and a tween would
                    // restart from the old height.
                    .animateContentSize(
                        animationSpec = motion.expandSizeSpring
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    TitleAndPercent(status = status)
                    if (status.line.isNotBlank()) {
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        EntryStatusLine(status = status)
                    }
                    if (status.progress != null || status.indeterminate) {
                        Spacer(modifier = Modifier.height(AppSpacing.sm))
                        RoundedProgressBar(
                            progress = status.progress.takeIf { !status.indeterminate },
                            color = appColors.accent,
                            trackColor = progressTrack
                        )
                    }
                }
                // Centred on the whole plate rather than on the first line. Inside the title row
                // it lined up with the name alone, and the plate's height changes as the status
                // line comes and goes, so the mark drifted against the card it belongs to.
                if (isRunning) {
                    Spacer(modifier = Modifier.width(AppSpacing.sm))
                }
            }
        }
        Spacer(modifier = Modifier.height(AppSpacing.xs))
        // Alongside the plate, not inside it: the row is not clickable, so a tap
        // meant for a control cannot also open the tavern.
        EntryPlateActions(
            showRefresh = showRefresh,
            onOpenLogs = onOpenLogs,
            onRefreshPage = onRefreshPage
        )
    }
}

/**
 * The plate's first line: the name, and the percentage while one is running.
 *
 * The disclosure mark is not here: it belongs to the whole plate and is centred on it by the
 * caller, so it does not move when a status line appears under this row.
 */
@Composable
private fun TitleAndPercent(status: EntryStatus) {
    // The accent names the running service. Idle and failed keep the page's own ink:
    // in those states the plate is an entry or a report, not a status.
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = PLATE_TITLE,
            style = MaterialTheme.typography.titleMedium,
            color = if (status.running) LocalAppColors.current.accent else MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.weight(1f))
        if (status.progress != null) {
            Text(
                text = "${(status.progress * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.width(AppSpacing.xs))
        }
    }
}

/**
 * The plate's second line. Only the state phrase takes the error colour; the reason
 * behind it stays in the secondary grey, because it is the runtime's own sentence and
 * the reader is looking for the state, not for the exception.
 */
@Composable
private fun EntryStatusLine(status: EntryStatus) {
    val errorColor = LocalAppColors.current.error
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = if (status.error) errorColor else muted)) {
                append(status.line)
            }
            if (!status.reason.isNullOrBlank()) {
                append("：")
                withStyle(SpanStyle(color = muted)) { append(status.reason) }
            }
        },
        style = MaterialTheme.typography.bodySmall,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

/**
 * The row under the plate: the log viewer, and — only while the service runs — the
 * refresh.
 *
 * Refresh is absent rather than disabled when nothing is running: there is no page
 * loaded to refresh, and a control that answers a tap with "refreshed" while nothing
 * was loaded is worse than one that is not there.
 *
 * Both are outlined and share one geometry, one label size and one label colour.
 * Which action is the disruptive one is carried by the label, not by giving one
 * control a border and leaving the other bare: two controls sitting side by side
 * and styled differently read as two different kinds of thing, and the pair stops
 * looking like the pair of peer actions it is.
 *
 * They split the width. Set at their label width and pushed to the trailing edge,
 * the pair left a hand's width of empty page under a plate that runs the full
 * gutter, and the page lost the left edge every other element sits on.
 */
@Composable
private fun EntryPlateActions(
    showRefresh: Boolean,
    onOpenLogs: () -> Unit,
    onRefreshPage: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(PlateActionGap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(
            onClick = onOpenLogs,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = AppDimens.controlHeightCompact),
            shape = PlateActionShape,
            colors = appOutlinedButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            border = appOutlinedButtonBorder(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            contentPadding = PlateActionPadding
        ) {
            Text(text = ACTION_LOGS, style = MaterialTheme.typography.labelLarge)
        }
        if (showRefresh) {
            OutlinedButton(
                onClick = onRefreshPage,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = AppDimens.controlHeightCompact),
                shape = PlateActionShape,
                colors = appOutlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                border = appOutlinedButtonBorder(
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                contentPadding = PlateActionPadding
            ) {
                Text(text = ACTION_REFRESH, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/**
 * What the entry plate says under its name. Every branch is a state the user can
 * actually be in, so the line never falls back to a generic "starting" while
 * something more specific is known.
 *
 * [reason] is the runtime's own sentence after a failed start, kept apart from
 * [line] so the state phrase can be coloured without colouring the exception.
 */
private data class EntryStatus(
    val line: String = "",
    val reason: String? = null,
    val progress: Float? = null,
    val indeterminate: Boolean = false,
    val error: Boolean = false,
    val running: Boolean = false
)

private fun entryStatus(
    state: NodeState.State,
    phaseText: String,
    progress: Float,
    progressKnown: Boolean,
    lastError: String?,
    tavernInBackground: Boolean,
    externalEntry: String?,
    startInFlight: Boolean = false
): EntryStatus = when {
    // A stop that finished after the boot began overwrites STARTING with IDLE;
    // the boot is still real, and a home screen claiming "service not started"
    // sends the user to a start button that is already running.
    startInFlight && state != NodeState.State.RUNNING && state != NodeState.State.ERROR ->
        EntryStatus(
            line = phaseText.ifEmpty { "正在启动服务…" },
            progress = progress,
            indeterminate = !progressKnown
        )
    else -> when (state) {
        NodeState.State.STARTING -> EntryStatus(
            line = phaseText.ifEmpty { "正在启动服务…" },
            progress = progress,
            indeterminate = !progressKnown
        )
        NodeState.State.STOPPING -> EntryStatus("正在停止服务…", indeterminate = true)
        NodeState.State.ERROR -> EntryStatus(
            line = "启动失败",
            reason = lastError?.takeIf { it.isNotBlank() },
            error = true
        )
        NodeState.State.RUNNING -> EntryStatus(
            line = when {
                // The page is still loaded behind this screen, so the line states where it is.
                // What a tap does is the card's business; spelling it out in the line is the
                // instruction voice this app avoids everywhere else.
                tavernInBackground -> "页面在后台运行"
                externalEntry != null -> "最近从其他方式进入：$externalEntry"
                else -> "点这里打开聊天界面"
            },
            running = true
        )
        NodeState.State.IDLE -> EntryStatus("未启动")
    }
}

/**
 * "10-05 08:12, 192.0.2.7" (an address from the range reserved for documentation)
 * for the last tavern entry that came from outside the app, or null when only this app
 * has opened it. The runtime writes the file; a missing file simply means no browser
 * has opened the tavern yet.
 */
private fun readExternalEntry(context: android.content.Context): String? {
    return try {
        val file = File(AssetExtractor.getCoreDir(context), "data/stctrl-access.json")
        if (!file.isFile) return null
        val json = JSONObject(file.readText())
        val at = json.optLong("at", 0L)
        if (at <= 0L) return null
        val time = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))
        val ip = json.optString("ip").removePrefix("/")
        // A loopback address is this device talking to itself — the page this app loads — and the
        // runtime writes it down whenever the request does not carry this app's user agent. Shown
        // as "entered another way" it told the reader that they had opened it from elsewhere, on
        // the phone they were holding.
        if (ip == "127.0.0.1" || ip == "::1" || ip == "0:0:0:0:0:0:0:1") return null
        if (ip.isBlank()) time else "$time，$ip"
    } catch (_: Exception) {
        null
    }
}

private fun formatUptime(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    // One shape at every length, clock segments rather than units: the readout sits in
    // a fixed-advance face, and "5m 51s" turning into "1h 5m" changed the width of the
    // tile's value twice an hour.
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}

/**
 * The uptime tile owns its own second hand.
 *
 * The readout is the only value on this page that changes on a timer, so the timer lives here:
 * reading the clock inside the tile invalidates the tile, and the page around it stays put.
 */
@Composable
private fun UptimeTile(
    running: Boolean,
    runningSince: Long,
    modifier: Modifier = Modifier,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running) {
        while (running) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    StatTile(
        label = "运行时长",
        value = if (running && runningSince > 0) formatUptime(now - runningSince) else "—",
        modifier = modifier,
    )
}

/**
 * The memory tile reads the runtime's own figure on its own interval.
 *
 * Same reason as [UptimeTile]: the value is polled, and a poll held at page level would redraw
 * every block under it each time the number moved.
 */
@Composable
private fun MemoryTile(
    running: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var memoryMb by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(running) {
        while (running) {
            memoryMb = withContext(Dispatchers.IO) {
                NodeRuntimeStats.readNodeMemoryKb(context)?.div(1024)
            }
            delay(5_000)
        }
        if (!running) memoryMb = null
    }
    StatTile(
        label = "内存",
        value = memoryMb?.let { "$it MB" } ?: "—",
        modifier = modifier,
    )
}
