package com.tavern.app.console.pages

import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.ExpandChevron
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tavern.app.console.ConsoleViewModel
import com.tavern.app.console.components.DialogConfirmButton
import com.tavern.app.console.components.DialogDismissButton
import com.tavern.app.console.components.PageTopBar
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import com.tavern.app.console.components.SectionLabel as AppSectionLabel
import com.tavern.app.console.components.SoftActionButton
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.update.AppUpdateChecker
import com.tavern.app.update.PeriodicUpdateChecker
import com.tavern.app.update.ReleaseNotes
import com.tavern.app.update.TavernCoreVersionSummary
import com.tavern.app.update.ReleaseFeedClient
import com.tavern.app.update.ReleaseNotesCache
import com.tavern.app.update.VersionComparator
import com.tavern.app.util.AppToast
import com.tavern.app.util.AssetExtractor
import com.tavern.app.util.DownloadTask
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A line under a card that reports what the last check found.
 *
 * Success and failure are different tones, not different words. Keeping the tone out of the
 * text is what lets either be reworded without the line turning red.
 */
private data class StatusLine(val text: String, val isError: Boolean = false)

@Composable
fun VersionScreen(
    viewModel: ConsoleViewModel,
    onBack: () -> Unit,
    initialVersionSummaryExpanded: Boolean = false,
    /** Set when the console island announced an update and sent the reader here. */
    openPendingLogOnStart: Boolean = false,
) {
    val ctx = LocalContext.current
    // A build-time constant of the packaged core, read once rather than on every recomposition.
    val coreRevision = remember { AssetExtractor.readBundledRevision(ctx) }
    val scope = rememberCoroutineScope()
    val accent = LocalAppColors.current.accent
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val bg = MaterialTheme.colorScheme.background
    val surface = MaterialTheme.colorScheme.surface
    val onBg = MaterialTheme.colorScheme.onBackground
    val motion = LocalFluentMotion.current
    // A spring finishes in proportion to how far it travels, so two note blocks of different
    // lengths opened at visibly different speeds — the short one read as a snap. These two carry
    // the same gesture, so they take the same time regardless of how much text is under them.
    val notesEnter = expandVertically(
        expandFrom = Alignment.Top,
        animationSpec = tween(380, easing = motion.easingOut),
    ) + fadeIn(animationSpec = tween(260, easing = motion.easingOut))
    val notesExit = shrinkVertically(
        shrinkTowards = Alignment.Top,
        animationSpec = tween(320, easing = motion.easingOut),
    ) + fadeOut(animationSpec = tween(200, easing = motion.easingOut))

    // The core ships inside the APK, so its version is information, not something to act on:
    // the page states which one is installed and leaves it at that.
    var coreVersion by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        coreVersion = withContext(Dispatchers.IO) {
            runCatching {
                com.tavern.app.util.JsonUtil.readVersion(
                    java.io.File(AssetExtractor.getCoreDir(ctx), "package.json"), "")
            }.getOrDefault("")
        }
    }

    // App update state
    var appVersion by remember {
        mutableStateOf(
            try {
                ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.0.0"
            } catch (_: Exception) {
                "1.0.0"
            },
        )
    }
    var isCheckingApp by remember { mutableStateOf(false) }
    var appUpdateInfo by remember { mutableStateOf<AppUpdateChecker.AppRelease?>(null) }
    var appCheckError by remember { mutableStateOf<StatusLine?>(null) }
    var allAppVersions by remember { mutableStateOf<List<AppUpdateChecker.AppRelease>?>(null) }
    // The block can be opened for the reader (an announced version, a notice that led here) or by
    // the reader. Opening it for them has to happen without the expand animation: the notes are
    // long, the top of the block is already off screen, and what the reader sees is the middle of
    // it growing out of nowhere.
    var versionSummaryExpanded by remember {
        mutableStateOf(initialVersionSummaryExpanded || openPendingLogOnStart)
    }
    var summarySkipAnim by remember {
        mutableStateOf(initialVersionSummaryExpanded || openPendingLogOnStart)
    }
    fun setSummaryExpanded(expanded: Boolean, animate: Boolean) {
        summarySkipAnim = !animate
        versionSummaryExpanded = expanded
    }
    LaunchedEffect(versionSummaryExpanded) {
        // The transition is consumed when the block becomes visible; clearing the flag afterwards
        // leaves the reader's own taps animating as before.
        summarySkipAnim = false
    }
    // The upstream notes are what the core card is for now: reading them, not installing anything.
    var coreNotesExpanded by remember { mutableStateOf(false) }
    // The installed version's notes are one tap away instead of a second block on screen.
    var showInstalledNotes by remember { mutableStateOf(false) }

    LaunchedEffect(initialVersionSummaryExpanded) {
        if (initialVersionSummaryExpanded) setSummaryExpanded(true, animate = false)
    }

    // In-app download state for the ST Ctrl APK
    var apkDownloadTask by remember { mutableStateOf<DownloadTask?>(null) }
    var apkDownloadProgress by remember { mutableFloatStateOf(0f) }
    // Byte counts, not just a percentage: "12.4 / 143.6 MB" is what tells the reader whether
    // this is a two-minute wait or a two-hour one on the connection they are on.
    var apkDownloadDone by remember { mutableLongStateOf(0L) }
    var apkDownloadTotal by remember { mutableLongStateOf(0L) }
    var apkDownloadPhase by remember { mutableStateOf("") }
    var apkDownloadJob by remember { mutableStateOf<Job?>(null) }
    var showCancelDownload by remember { mutableStateOf(false) }


    fun appReleaseFor(version: String): AppUpdateChecker.AppRelease? {
        return allAppVersions?.firstOrNull { it.version == version }
            ?: appUpdateInfo?.takeIf { it.version == version }
    }

    LaunchedEffect(Unit) {
        // Kept for the installed version's own notes, which are only ever read, never installed
        // from here. The list is whatever the update check already cached; the page no longer
        // fetches all releases just to offer older ones for download.
        val cachedApp = AppUpdateChecker.getCachedReleases()
        if (cachedApp != null) allAppVersions = cachedApp
        try {
            appVersion = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "1.0.0"
        } catch (_: Exception) {}
    }

    fun isNewer(available: String, current: String): Boolean {
        return VersionComparator.isNewer(available, current)
    }

    fun downloadApk(directUrl: String, version: String) {
        // One download at a time: a second copy writes over the same file and leaves the
        // first one's progress frozen, which reads as a button that does nothing.
        if (apkDownloadJob?.isActive == true) {
            AppToast.show(ctx, "正在下载 v$version，完成后会自动打开安装程序", Toast.LENGTH_SHORT)
            return
        }
        val downloadDir = ctx.getExternalFilesDir(null) ?: ctx.cacheDir
        val safeVersion = version.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val outFile = File(downloadDir, "update-v$safeVersion.apk")
        if (!directUrl.substringBefore('?').endsWith(".apk", ignoreCase = true)) {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(directUrl)))
            return
        }
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            AppToast.show(ctx, "请允许 ST Ctrl 安装应用后重试", Toast.LENGTH_LONG)
            try {
                ctx.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${ctx.packageName}")
                    )
                )
            } catch (_: Exception) {
                try {
                    ctx.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${ctx.packageName}")
                        )
                    )
                } catch (_: Exception) {}
            }
            return
        }
        try { outFile.delete() } catch (_: Exception) {}
        // An update leaves its APK behind for the installer; once another version is being
        // fetched, that leftover is only storage.
        runCatching {
            downloadDir.listFiles()
                ?.filter { it.name.startsWith("update-v") && it.name != outFile.name }
                ?.forEach { it.delete() }
        }
        val task = DownloadTask(
            url = directUrl,
            destFile = outFile,
            onProgress = { pct, done, total, phase ->
                apkDownloadProgress = pct
                apkDownloadDone = done
                apkDownloadTotal = total
                apkDownloadPhase = phase
            }
        )
        apkDownloadTask = task
        apkDownloadProgress = 0f
        apkDownloadDone = 0L
        apkDownloadTotal = 0L
        apkDownloadPhase = "准备下载…"
        AppToast.show(ctx, "开始下载 v$version", Toast.LENGTH_SHORT)
        apkDownloadJob = scope.launch {
            try {
                task.start()
                apkDownloadPhase = "下载完成"
                apkDownloadTask = null
                AppToast.show(ctx, "下载完成，正在打开安装程序", Toast.LENGTH_SHORT)
                try {
                    val archive = ctx.packageManager.getPackageArchiveInfo(outFile.absolutePath, 0)
                        ?: throw Exception("无法读取安装包")
                    if (archive.packageName != ctx.packageName) {
                        throw Exception("安装包包名不匹配")
                    }
                    val currentVersion = try {
                        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0"
                    } catch (_: Exception) {
                        "0"
                    }
                    if (!VersionComparator.isNewer(archive.versionName ?: "0", currentVersion)) {
                        throw Exception("下载包版本不高于当前版本")
                    }
                    val uri = androidx.core.content.FileProvider.getUriForFile(
                        ctx, "${ctx.packageName}.fileprovider", outFile)
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    ctx.startActivity(intent)
                } catch (e: Exception) {
                    AppToast.show(ctx, "无法打开安装程序：${e.message}", Toast.LENGTH_LONG)
                }
            } catch (e: Exception) {
                // Cancelling disconnects the stream, so the error that arrives is a read failure
                // rather than a coroutine cancellation; the task's own flag is what tells them
                // apart, and without it a cancel reads as a network problem.
                val cancelled = e is kotlinx.coroutines.CancellationException || task.isCancelled
                apkDownloadPhase = if (cancelled) "已取消" else "下载失败，请检查网络后重试"
                apkDownloadTask = null
                // The cancel dialog says the partial file is removed; a half APK left in the
                // app's files directory is storage nobody will ever install from.
                if (cancelled) runCatching { outFile.delete() }
                if (!cancelled) AppToast.show(ctx, "下载失败，请检查网络后重试", Toast.LENGTH_LONG)
            }
        }
    }

    fun checkAppUpdate(silent: Boolean = false, onFetched: () -> Unit = {}) {
        if (!silent) {
            isCheckingApp = true
            appCheckError = null
        }
        scope.launch {
            AppUpdateChecker.check(ctx).fold(
                onSuccess = { info ->
                    // Same reason as the core card: an answer older than the announced
                    // version must not take its place.
                    val announced = appUpdateInfo
                    appUpdateInfo = if (announced != null && isNewer(announced.version, info.version)) {
                        announced
                    } else {
                        info
                    }
                    // A background fetch reports nothing when the installed build is current:
                    // the card is there for the notes, and the up-to-date status belongs to a
                    // check the reader started.
                    appCheckError = when {
                        silent -> null
                        isNewer(appUpdateInfo!!.version, appVersion) -> null
                        else -> StatusLine("已是最新版本")
                    }
                    onFetched()
                },
                onFailure = { if (!silent) appCheckError = StatusLine(readFailure(it), isError = true) },
            )
            if (!silent) isCheckingApp = false
        }
    }

    // The island may have announced a check while the app was closed. The cards are seeded from
    // it; the checks below run in the background.
    LaunchedEffect(Unit) {
        val pending = PeriodicUpdateChecker.pending(ctx)
        pending.appVersion?.let { version ->
            appUpdateInfo = AppUpdateChecker.AppRelease(
                version = version,
                downloadUrl = "",
                directDownloadUrl = "",
                changelog = pending.appChangelog.orEmpty(),
            )
        }
        // An announced version has notes, so its card opens expanded — settled, not animated.
        if (pending.appVersion != null) setSummaryExpanded(true, animate = false)
        if (pending.appVersion != null) checkAppUpdate()
        // The card's body is the current version's notes; a build that was never announced has no
        // cached copy, so ask once on entry. The feed answers from memory for five minutes and
        // only the network when that expires, so this costs nothing beyond the first look — and a
        // device that was offline at that moment tries again next time the page opens.
        val cachedSelf = ReleaseNotesCache.get(ctx, appVersion)
        if (pending.appVersion == null && cachedSelf == null) {
            checkAppUpdate(silent = true)
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(bg)) {
        Column(modifier = Modifier.fillMaxSize()) {
        PageTopBar(title = "版本与更新", onBack = onBack)
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = AppSpacing.page)
        ) {
            // The section label already carries its own top padding; a spacer above it pushed the
            // first card a long way down from the title bar for nothing.
            AppSectionLabel("核心", horizontalInset = 0.dp)
            Surface(
                shape = AppCardShape,
                color = surface,
                modifier = Modifier.fillMaxWidth().clip(AppCardShape),
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppCardShape)
                            .clickable { coreNotesExpanded = !coreNotesExpanded }
                            .padding(
                                start = AppSpacing.lg,
                                end = AppSpacing.lg,
                                top = AppSpacing.lg,
                                bottom = if (coreNotesExpanded) AppSpacing.md else AppSpacing.lg,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("当前版本", style = MaterialTheme.typography.bodySmall, color = muted)
                            Text(
                                if (coreVersion.isBlank()) "读取中…" else coreVersion,
                                style = MaterialTheme.typography.titleLarge,
                                color = onBg,
                            )
                            Text(
                                "内置在应用里，随应用版本一起更新，修订 $coreRevision。",
                                style = MaterialTheme.typography.bodySmall,
                                color = muted,
                            )
                        }
                        ExpandChevron(
                            expanded = coreNotesExpanded,
                            contentDescription = if (coreNotesExpanded) "收起" else "展开",
                            tint = muted,
                            modifier = Modifier.size(AppDimens.iconMd),
                        )
                    }

                    AnimatedVisibility(
                        visible = coreNotesExpanded,
                        enter = notesEnter,
                        exit = notesExit,
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                start = AppSpacing.lg,
                                end = AppSpacing.lg,
                                bottom = AppSpacing.lg,
                            ),
                        ) {
                            HorizontalDivider(color = onBg.copy(alpha = AppAlpha.hairline))
                            Spacer(modifier = Modifier.height(12.dp))
                            val notes = TavernCoreVersionSummary.summaryFor(coreVersion)
                            if (notes == null) {
                                Text(
                                    "这个版本没有内置更新日志，可查看上游完整日志。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = muted,
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                            } else {
                                Text(notes.first, style = MaterialTheme.typography.bodySmall, color = muted)
                                notes.second.forEach { section ->
                                    CoreNotesSection(section = section, accent = accent, onBg = onBg, muted = muted)
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                            }
                            Text(
                                "查看上游完整更新日志",
                                style = MaterialTheme.typography.bodySmall,
                                color = accent,
                                modifier = Modifier.clickable {
                                    runCatching {
                                        ctx.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://github.com/SillyTavern/SillyTavern/releases"),
                                            ),
                                        )
                                    }
                                },
                            )
                        }
                    }
                }
            }

            AppSectionLabel("应用更新", horizontalInset = 0.dp)

            val visibleAppUpdate = appUpdateInfo?.takeIf { isNewer(it.version, appVersion) }
            val hasAppError = appCheckError != null
            val hasAppCardDetails = versionSummaryExpanded || visibleAppUpdate != null || hasAppError

            Surface(
                shape = AppCardShape,
                color = surface,
                modifier = Modifier.fillMaxWidth().clip(AppCardShape),
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppCardShape)
                            .clickable { setSummaryExpanded(!versionSummaryExpanded, animate = true) }
                            .padding(
                                start = AppSpacing.lg,
                                end = AppSpacing.lg,
                                top = AppSpacing.lg,
                                bottom = if (hasAppCardDetails) AppSpacing.md else AppSpacing.lg,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("当前版本", style = MaterialTheme.typography.bodySmall, color = muted)
                            Text("ST Ctrl v$appVersion", style = MaterialTheme.typography.titleLarge, color = onBg)
                            Text(
                                "当前发布版本，主要改动见下方日志。",
                                style = MaterialTheme.typography.bodySmall,
                                color = muted,
                            )
                        }
                        ExpandChevron(
                            expanded = versionSummaryExpanded,
                            contentDescription = if (versionSummaryExpanded) "收起" else "展开",
                            tint = muted,
                            modifier = Modifier.size(AppDimens.iconMd),
                        )
                    }

                    AnimatedVisibility(
                        visible = versionSummaryExpanded,
                        enter = if (summarySkipAnim) EnterTransition.None else notesEnter,
                        exit = notesExit,
                    ) {
                        Column(modifier = Modifier.padding(start = AppSpacing.lg, end = AppSpacing.lg, bottom = AppSpacing.lg)) {
                            HorizontalDivider(color = onBg.copy(alpha = AppAlpha.hairline))
                            Spacer(modifier = Modifier.height(12.dp))
                            // The announced release and the installed one are the only
                            // two notes the page carries; older versions are for installing,
                            // not for reading.
                            // One set of notes at a time. The announced release and the
                            // installed one are different documents, and stacked together the
                            // second reads as the same one failing to render.
                            val installedRelease = appReleaseFor(appVersion)
                            val installedText = installedRelease?.changelog?.trim().orEmpty()
                            if (visibleAppUpdate != null) {
                                AppReleaseNotesContent(
                                    version = visibleAppUpdate.version,
                                    installedVersion = appVersion,
                                    remoteText = visibleAppUpdate.changelog,
                                    accent = accent,
                                    onBg = onBg,
                                    muted = muted,
                                )
                                if (installedText.isNotEmpty() &&
                                    installedText != visibleAppUpdate.changelog.trim()
                                ) {
                                    SectionLabelLink(
                                        text = if (showInstalledNotes) "收起 v$appVersion 的更新日志"
                                        else "查看 v$appVersion 的更新日志",
                                        onClick = { showInstalledNotes = !showInstalledNotes },
                                        muted = muted,
                                    )
                                    if (showInstalledNotes) {
                                        AppReleaseNotesContent(
                                            version = appVersion,
                                            installedVersion = null,
                                            remoteText = installedText,
                                            accent = accent,
                                            onBg = onBg,
                                            muted = muted,
                                        )
                                    }
                                }
                            } else {
                                AppReleaseNotesContent(
                                    version = appVersion,
                                    installedVersion = null,
                                    remoteText = installedRelease?.changelog,
                                    accent = accent,
                                    onBg = onBg,
                                    muted = muted,
                                )
                            }
                        }
                    }

                    if (visibleAppUpdate != null) {
                        Column(modifier = Modifier.padding(start = AppSpacing.lg, end = AppSpacing.lg, bottom = 16.dp)) {
                            HorizontalDivider(color = onBg.copy(alpha = AppAlpha.hairline))
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("新版本 ${visibleAppUpdate.version}", style = MaterialTheme.typography.titleSmall, color = accent)
                            // The notes are the point of this card; without a link yet
                            // they still stand, and an instruction would only be noise.
                            if (visibleAppUpdate.directDownloadUrl.isNotBlank()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                // The download runs for a long time on a slow connection; without a
                                // progress line the button looked unresponsive and readers tapped it
                                // again, starting a second copy.
                                val busy = apkDownloadTask != null
                                SoftActionButton(
                                    text = if (busy) "下载中" else "下载 APK",
                                    loading = busy,
                                    onClick = {
                                        downloadApk(visibleAppUpdate.directDownloadUrl, visibleAppUpdate.version)
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                if (busy) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    com.tavern.app.console.components.RoundedProgressBar(
                                        progress = apkDownloadProgress,
                                        modifier = Modifier.fillMaxWidth(),
                                        color = LocalAppColors.current.action,
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            if (apkDownloadTotal > 0L) {
                                                "${megabytes(apkDownloadDone)} / ${megabytes(apkDownloadTotal)} MB，" +
                                                    "${apkDownloadPhase}，${(apkDownloadProgress * 100).toInt()}%"
                                            } else {
                                                "${megabytes(apkDownloadDone)} MB，${apkDownloadPhase}，" +
                                                    "${(apkDownloadProgress * 100).toInt()}%"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = muted,
                                            modifier = Modifier.weight(1f),
                                        )
                                        // The download runs for minutes; without a way out the
                                        // only options are waiting or killing the app.
                                        Text(
                                            "取消",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = muted,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(AppRadius.sm))
                                                .clickable { showCancelDownload = true }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                } else if (apkDownloadPhase.startsWith("下载失败") || apkDownloadPhase == "已取消") {
                                    // The phase outlives the task so the reason stays on screen; a
                                    // progress bar sitting at zero would say less than the words.
                                    // Stopping is not a fault, so it keeps neutral ink.
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        apkDownloadPhase,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (apkDownloadPhase == "已取消") muted
                                        else LocalAppColors.current.error,
                                    )
                                }
                            }
                        }
                    }

                    appCheckError?.let { line ->
                        Text(line.text, style = MaterialTheme.typography.bodySmall,
                            color = if (line.isError) LocalAppColors.current.error else muted,
                            modifier = Modifier.padding(
                                start = AppSpacing.lg,
                                end = AppSpacing.lg,
                                top = 10.dp,
                                bottom = 14.dp,
                            ))
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            SoftActionButton(
                text = "检查 App 更新",
                onClick = { checkAppUpdate() },
                enabled = true,
                loading = isCheckingApp,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(32.dp))
        }
        }
    }

    if (showCancelDownload) {
        AppAlertDialog(
            shape = AppPanelShape,
            onDismissRequest = { showCancelDownload = false },
            title = { Text("取消下载") },
            text = { Text("确定取消下载？已下载的部分将被删除。") },
            confirmButton = {
                DialogConfirmButton(text = "确定取消", color = LocalAppColors.current.error, onClick = {
                    showCancelDownload = false
                    apkDownloadTask?.cancel()
                    apkDownloadJob?.cancel()
                    apkDownloadTask = null
                    apkDownloadPhase = ""
                    apkDownloadProgress = 0f
                })
            },
            dismissButton = {
                DialogDismissButton(text = "继续下载", onClick = { showCancelDownload = false })
            },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface
        )
    }

}

/**
 * One block of the core's release notes: a divider, the heading in the accent, the one-line summary
 * under it, then the changes as a dotted list.
 *
 * Set as running text with a "·" prefix, the same notes read as a paragraph dump: the heading lost
 * its colour and the items lost their markers, so nothing showed where one section ended.
 */
@Composable
private fun CoreNotesSection(
    section: com.tavern.app.update.VersionSection,
    accent: Color,
    onBg: Color,
    muted: Color,
) {
    Spacer(modifier = Modifier.height(16.dp))
    HorizontalDivider(color = onBg.copy(alpha = AppAlpha.hairline))
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        section.title,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = accent,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        section.summary,
        style = MaterialTheme.typography.labelSmall,
        color = onBg.copy(alpha = AppAlpha.onSurfaceSecondary),
    )
    Spacer(modifier = Modifier.height(8.dp))
    section.items.forEach { item ->
        Row(
            modifier = Modifier.padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .size(5.dp)
                    .background(accent, RoundedCornerShape(AppRadius.pill)),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                item,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = muted,
            )
        }
    }
}

/** A quiet inline action: opening one more block, not navigating anywhere. */
@Composable
private fun SectionLabelLink(text: String, onClick: () -> Unit, muted: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = muted,
        modifier = Modifier
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(AppRadius.sm))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
    )
}

@Composable
private fun AppReleaseNotesContent(
    version: String,
    installedVersion: String?,
    remoteText: String?,
    accent: Color,
    onBg: Color,
    muted: Color,
) {
    val ctx = LocalContext.current
    // The fetched body wins; the cache is what keeps the notes readable offline and
    // after a restart, when the release list was never loaded.
    val text = remoteText?.takeIf { it.isNotBlank() }
        ?: remember(version) { ReleaseNotesCache.get(ctx, version) }
    val summary = remember(text) { text?.let { ReleaseNotes.parse(it) } }

    if (summary == null) {
        if (text.isNullOrBlank()) {
            Text(
                "当前版本暂无应用更新日志。",
                style = MaterialTheme.typography.bodySmall,
                color = muted,
            )
        } else {
            Text(
                "来自版本发布记录",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
            Spacer(modifier = Modifier.height(8.dp))
            // Bodies written before the section format are paragraphs, not headings. Printing
            // them raw handed the reader the markdown itself; the markers are dropped and the
            // paragraphs kept apart.
            tidyBody(text).split("\n\n").forEach { block ->
                if (block.isNotBlank()) {
                    Text(
                        block.trim(),
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
        return
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.NewReleases,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "更新日志",
                    style = MaterialTheme.typography.titleMedium,
                    color = onBg,
                )
                Text(
                    if (installedVersion != null && installedVersion != version) {
                        "v$installedVersion → v$version"
                    } else {
                        "v$version"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (summary.migrationSteps.isNotEmpty()) {
            VersionStepSection(
                title = summary.migrationTitle ?: "升级前请先备份",
                steps = summary.migrationSteps,
                accent = accent,
                onBg = onBg,
                muted = muted,
            )
            Spacer(modifier = Modifier.height(16.dp))
        }

        if (summary.intro.isNotBlank()) {
            Text(
                summary.intro,
                style = MaterialTheme.typography.labelSmall,
                color = muted,
            )
        }

        summary.sections.forEach { section ->
            VersionSectionBlock(
                section = section,
                accent = accent,
                onBg = onBg,
                muted = muted,
            )
        }

        if (summary.footer.isNotBlank()) {
            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = onBg.copy(alpha = AppAlpha.hairline))
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                summary.footer,
                style = MaterialTheme.typography.labelSmall,
                color = muted,
            )
        }
    }
}

@Composable
private fun VersionSectionBlock(
    section: com.tavern.app.update.VersionSection,
    accent: Color,
    onBg: Color,
    muted: Color,
) {
    Spacer(modifier = Modifier.height(16.dp))
    HorizontalDivider(color = onBg.copy(alpha = AppAlpha.hairline))
    Spacer(modifier = Modifier.height(16.dp))
    Text(
        section.title,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = accent,
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        section.summary,
        style = MaterialTheme.typography.labelSmall,
        color = onBg.copy(alpha = AppAlpha.onSurfaceSecondary),
    )
    Spacer(modifier = Modifier.height(8.dp))
    section.items.forEach { item ->
        Row(
            modifier = Modifier.padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .size(5.dp)
                    .background(accent, RoundedCornerShape(AppRadius.pill)),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                item,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = muted,
            )
        }
    }
}

@Composable
private fun VersionStepSection(
    title: String,
    steps: List<String>,
    accent: Color,
    onBg: Color,
    muted: Color,
) {
    Spacer(modifier = Modifier.height(16.dp))
    HorizontalDivider(color = onBg.copy(alpha = AppAlpha.hairline))
    Spacer(modifier = Modifier.height(16.dp))
    Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = onBg)
    Spacer(modifier = Modifier.height(8.dp))
    steps.forEachIndexed { index, step ->
        Row(
            modifier = Modifier.padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .background(accent.copy(alpha = AppAlpha.subtle), RoundedCornerShape(AppRadius.pill)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    (index + 1).toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                step,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = muted,
            )
        }
    }
}


/** One decimal place, US separators: the number is read, not parsed. */
private fun megabytes(bytes: Long): String =
    String.format(java.util.Locale.US, "%.1f", bytes / 1024.0 / 1024.0)

/** Markers that mean something to a renderer and nothing to a reader. */
private fun tidyBody(raw: String): String = raw
    .replace(Regex("(?m)^#{1,6}\\s*"), "")
    .replace(Regex("(?m)^-{3,}\\s*$"), "")
    .replace(Regex("(?m)^\\|.*$"), "")
    .replace("**", "")
    .replace(Regex("\\n{3,}"), "\n\n")
    .trim()

/**
 * A failed version lookup, as the reader can act on it.
 *
 * Printed raw, a socket error is a red "timeout" under the version list, which tells the
 * reader nothing they can act on and reads as a crash rather than a network problem. Every
 * branch here says what happened and what to try.
 */
private fun readFailure(error: Throwable): String {
    val raw = error.message.orEmpty()
    val lower = raw.lowercase()
    return when {
        raw.isBlank() -> "读取失败，请稍后重试"
        lower.contains("timeout") || lower.contains("timed out") -> "连接超时，请检查网络后重试"
        lower.contains("unable to resolve host") || lower.contains("unknownhost") -> "连不上更新服务器，请检查网络"
        lower.contains("unreachable") || lower.contains("failed to connect") -> "连接失败，请检查网络"
        error is ReleaseFeedClient.RateLimited -> "查询次数已用完，请一小时后再试"
        lower.contains("403") || lower.contains("429") -> "查询次数已用完，请一小时后再试"
        lower.contains("404") -> "更新地址不存在"
        else -> "读取失败，请稍后重试"
    }
}
