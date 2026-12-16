package com.tavern.app.console.pages

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import com.tavern.app.console.theme.offsetSpring
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.ConfirmDialog
import com.tavern.app.console.components.holdShownPlaceholder
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.components.SkeletonList
import com.tavern.app.console.components.PageTopBar
import com.tavern.app.console.components.appTextFieldColors
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.util.AppToast
import com.tavern.app.util.AssetExtractor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize

/**
 * The character-card library view: search and filter on top, folders below,
 * folder contents in place. The add button imports a card from any source file.
 */
@Composable
internal fun LibraryContent(
    onBack: () -> Unit = {},
    onRefreshTavern: () -> Unit = {},
    onNavigateToFiles: (String) -> Unit = {}
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val motion = LocalFluentMotion.current
    var cards by remember { mutableStateOf<List<LibraryCard>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var importing by remember { mutableStateOf(false) }
    var selectedCard by remember { mutableStateOf<LibraryCard?>(null) }
    // Long press starts a selection. One folder's settings live behind its row; acting on several
    // at once has no other place to happen, so the list itself carries the mode.
    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingDelete by remember { mutableStateOf<List<LibraryCard>?>(null) }
    var coverTarget by remember { mutableStateOf<LibraryCard?>(null) }
    var selectedVersionInfo by remember { mutableStateOf<CharCardInfo?>(null) }
    var renamingCard by remember { mutableStateOf<LibraryCard?>(null) }
    var libraryQuery by remember { mutableStateOf("") }
    var libraryFilter by remember { mutableStateOf(LibraryFilter.All) }
    var libraryKind by remember { mutableStateOf(LibraryKind.Cards) }
    // The shelf leaves composition while a folder is open, so the scroll offset has
    // to live above both branches; otherwise every return started at the top.
    val shelfListState = rememberLazyListState()
    // The picked file waiting for confirmation. The dialog is filled from the card itself —
    // name and version are already in the file — so importing is one read and one tap.
    var pendingImport by remember { mutableStateOf<PendingImport?>(null) }
    // A batch can be dozens of cards; both the count while it runs and the list of
    // what happened afterwards belong on screen, not in a toast that ends in a blink.
    var importProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    // Set by the dialog's cancel button and read by the import loop between files: a large
    // archive takes minutes, and a dialog with no way out leaves the task switcher as the exit.
    // Set by the dialog's cancel button, read by the import loop between files: a large archive
    // takes minutes, and a dialog with no way out leaves the task switcher as the exit. Atomic
    // rather than a Compose state because the loop reads it from an IO thread.
    val importCancelled = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var importReport by remember { mutableStateOf<BatchImportReport?>(null) }
    var highlightCardId by remember { mutableStateOf<String?>(null) }
    // Folders an import just added to or extended. The dot stays until the folder is opened, so a
    // batch of sixty lands with sixty markers instead of sixty animations.
    var newCardIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // The dots belong to the visit that an import just changed. Kept across visits they become
    // decoration nobody clears.
    DisposableEffect(Unit) { onDispose { newCardIds = emptySet() } }
    // The folder view is a level of this page, not a separate destination: without
    // this the system back button skipped it and dropped the reader on the hub root.
    BackHandler(enabled = selectedCard != null) { selectedCard = null }
    // A selection is a mode, so back leaves it before it leaves the page. Checked after the folder
    // handler because compose runs the innermost registered one first.
    BackHandler(enabled = selection.isNotEmpty()) { selection = emptySet() }

    fun refresh() {
        scope.launch {
            loading = true
            val startedAt = SystemClock.elapsedRealtime()
            withContext(Dispatchers.IO) {
                migrateLegacyLayout(ctx)
                val coreDir = AssetExtractor.getCoreDir(ctx)
                migrateCoreCards(ctx, coreDir)
                purgeStDefaultCards(ctx, coreDir)
                mergeDuplicateFolders(ctx)
                reclassifyFolders(ctx)
                cleanDuplicateVersions(ctx)
            }
            val coreDir = AssetExtractor.getCoreDir(ctx)
            val loaded = withContext(Dispatchers.IO) { loadLibrary(ctx, coreDir) }
            holdShownPlaceholder(SystemClock.elapsedRealtime() - startedAt)
            cards = loaded
            // An import lands on the tab that can show it: a preset dropped while the card list is
            // open would otherwise be invisible until the reader thought to switch.
            if (newCardIds.isNotEmpty()) {
                val touched = loaded.filter { it.id in newCardIds }
                if (touched.isNotEmpty()) {
                    libraryKind = when {
                        touched.any { it.isWorld } -> LibraryKind.Worlds
                        touched.any { it.isPreset } -> LibraryKind.Presets
                        else -> LibraryKind.Cards
                    }
                }
            }
            // A card that is no longer in the library is gone: keeping the old object on screen
            // left the reader looking at the card they had just deleted until they backed out.
            val current = selectedCard
            if (current != null) {
                selectedCard = loaded.firstOrNull { it.id == current.id }
            }
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    LaunchedEffect(highlightCardId, cards, loading, importReport) {
        val target = highlightCardId ?: return@LaunchedEffect
        if (loading || importReport != null || cards.none { it.id == target }) return@LaunchedEffect
        libraryQuery = ""
        libraryFilter = LibraryFilter.All
        delay(3000)
        if (highlightCardId == target) highlightCardId = null
    }

    // Real import via SAF; the folder is chosen by the folded display name, then by
    // content features — never by the folder being viewed. One file keeps the
    // name and version confirmation; several files, or an archive, go straight
    // through and report what landed, because confirming each one defeats the point.
    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            importCancelled.set(false)
            importing = true
            val staged = withContext(Dispatchers.IO) { uris.mapNotNull { stageImport(ctx, it) } }
            if (staged.isEmpty()) {
                importing = false
                AppToast.show(ctx, "导入失败：没有读到文件", Toast.LENGTH_SHORT)
                return@launch
            }
            val single = staged.singleOrNull()?.takeIf { it.extension != "zip" }
            if (single != null) {
                val pending = withContext(Dispatchers.IO) {
                    cardJsonOf(single)?.let {
                        PendingImport(single, importDefaultsOf(it, single.name), uris.single())
                    }
                }
                importing = false
                if (pending == null) {
                    AppToast.show(ctx, "导入失败：文件不是可识别的角色卡或预设", Toast.LENGTH_SHORT)
                } else {
                    pendingImport = pending
                }
                return@launch
            }
            val unpacked = withContext(Dispatchers.IO) {
                staged.flatMap { file ->
                    if (file.extension == "zip") {
                        val dest = File(ctx.cacheDir, "unzip-${System.nanoTime()}")
                        unpackCardArchive(file, dest).also { file.delete() }
                    } else {
                        listOf(ArchiveFile(file, file.name))
                    }
                }
            }
            // A backup archive carries chats, settings and avatars beside the cards. The folder an
            // entry came in is what says which is which; anything that is not a card, a world book
            // or a preset is dropped here instead of being imported as one.
            val importable = withContext(Dispatchers.IO) {
                unpacked.mapNotNull { entry ->
                    val isPng = entry.file.extension.equals("png", ignoreCase = true)
                    val isJson = entry.file.extension.equals("json", ignoreCase = true)
                    if (!isPng && !isJson) return@mapNotNull null
                    val json = cardJsonOf(entry.file)
                    // A png without card data is an ordinary picture: an avatar, a background, a
                    // screenshot. Counting it as an unreadable card would bury the real failures
                    // under a folder of images.
                    if (isPng && json == null) return@mapNotNull null
                    libraryKindOfPath(entry.path, json)?.let { entry.file to it }
                }
            }
            if (importable.isEmpty()) {
                importing = false
                AppToast.show(ctx, "这里没有可导入的角色卡、世界书或预设", Toast.LENGTH_SHORT)
                return@launch
            }
            val kinds = importable.toMap()
            importProgress = 0 to importable.size
            val report = withContext(Dispatchers.IO) {
                importCardsIntoLibrary(
                    ctx,
                    importable.map { it.first },
                    kindOf = { kinds[it] },
                    onProgress = { done, total ->
                        // Called from the import loop; the readout is UI state.
                        scope.launch(Dispatchers.Main) { importProgress = done to total }
                    },
                    shouldContinue = { !importCancelled.get() },
                )
            }
            importProgress = null
            importing = false
            importReport = report
            val touched = report.lines.mapNotNull { line ->
                line.entryId?.takeIf {
                    line.kind == ImportLineKind.NewFolder || line.kind == ImportLineKind.AddedVersion
                }
            }
            newCardIds = newCardIds + touched
            // A single file still gets the one flash it always had; a batch is marked with dots,
            // because there is no single row that could carry the animation for the rest.
            highlightCardId = touched.singleOrNull()
            refresh()
        }
    }

    // One archive for the selection, one directory per folder inside it: taking four folders out
    // should be one file to move, and the archive still opens as a readable tree.
    val shelfExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val picked = cards.filter { it.id in selection }
        if (picked.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    val temp = File(ctx.cacheDir, "shelf-${System.nanoTime()}.zip")
                    val count = exportCardsToZip(picked, temp)
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        temp.inputStream().use { input -> input.copyTo(out) }
                    }
                    temp.delete()
                    count
                }.getOrDefault(0)
            }
            AppToast.show(
                ctx,
                if (written > 0) "已导出 $written 个版本" else "导出失败",
                Toast.LENGTH_SHORT
            )
            if (written > 0) selection = emptySet()
        }
    }

    val accentColor = LocalAppColors.current.action
    // Where the tapped card sits inside the page box, as a fraction of it. The folder opens from
    // that point: the shelf and the folder are the same card at two sizes, and a slide said a new
    // screen had arrived from the side instead.
    var openOrigin by remember { mutableStateOf(TransformOrigin.Center) }
    var pageOrigin by remember { mutableStateOf(Offset.Zero) }
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    Column(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .onGloballyPositioned { coords ->
                    pageOrigin = coords.positionInRoot()
                    pageSize = coords.size
                },
        ) {
            val motion = LocalFluentMotion.current
            // Swapping two trees between frames reads as the screen being redrawn rather than
            // moved into. A short slide in the direction of travel says which way the reader went.
            AnimatedContent(
                targetState = selectedCard?.id,
                transitionSpec = {
                    val origin = openOrigin
                    // Scaling rather than sliding, and from the card's own place: this page is the
                    // same object the reader just touched, shown larger. Both halves scale, so the
                    // two never sit side by side half transparent the way a slide plus fade did.
                    (
                        scaleIn(
                            animationSpec = motion.pageF,
                            initialScale = 0.80f,
                            transformOrigin = origin,
                        ) + fadeIn(tween(160, easing = motion.easingMove))
                        ).togetherWith(
                        scaleOut(
                            animationSpec = motion.pageF,
                            targetScale = 0.80f,
                            transformOrigin = origin,
                        ) + fadeOut(tween(120, easing = motion.easingMove)),
                    )
                },
                label = "libraryPage",
            ) { openId ->
                // The refresh after a deploy hands back a new instance of the same folder, so the
                // state id is the only stable handle across recompositions.
                val openCard = cards.firstOrNull { it.id == openId }
                    ?: selectedCard?.takeIf { it.id == openId }
                if (openCard != null) {
            // Opaque, like the shelf below: while the two pages move, a transparent surface lets
            // the other page's rows show through it.
            Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            LibraryFolderView(
                card = openCard,
                allCards = cards,
                onBack = { selectedCard = null },
                onOpenVersion = { version ->
                    scope.launch {
                        val info = withContext(Dispatchers.IO) {
                            loadVersionInfo(ctx, openCard, version, AssetExtractor.getCoreDir(ctx))
                        }
                        selectedVersionInfo = info
                    }
                },
                onDeployed = { refresh() },
                onNavigateToFiles = onNavigateToFiles,
                onAddVersion = {
                    importLauncher.launch(IMPORT_MIME_TYPES)
                }
            )
            }
        } else {
            // The list carries its own bar, so both pages hand the transition a full-height
            // surface. With the bar outside, opening a folder removed 56dp from above the content
            // and the whole page jumped upward for the length of the slide.
            Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    loading -> Column(modifier = Modifier.fillMaxSize()) {
                        PageTopBar(title = "仓库", onBack = onBack)
                        LibraryHeader(
                            query = libraryQuery,
                            onQuery = { libraryQuery = it },
                            filter = libraryFilter,
                            onFilter = { libraryFilter = it },
                            kind = libraryKind,
                            onKind = { libraryKind = it },
                            cardCount = cards.count { it.kind == KIND_CARD },
                            presetCount = cards.count { it.isPreset },
                            worldCount = cards.count { it.isWorld },
                            newCount = newCardIds.size,
                            onClearNew = { newCardIds = emptySet() },
                        )
                        SkeletonList(modifier = Modifier.weight(1f).fillMaxWidth())
                    }
                    else -> {
                        val query = libraryQuery.trim()
                        // Reading every name as pinyin means an ICU conversion per row. Done on
                        // each recomposition it is what makes coming back from a folder feel
                        // slow; the key only changes when the folders do.
                        val sortKeys = remember(cards) {
                            cards.associate { it.id to cardSortKey(it.name) }
                        }
                        // Filtering is not a page change. Two lists alive in one scrolling column
                        // double its height for the length of a fade, and the content under the
                        // finger jumps; the rows are replaced in place instead.
                        val kind = libraryKind
                        val ordered = remember(cards, query, libraryFilter, kind, sortKeys) {
                            cards
                                .filter { card ->
                                    val kindOk = when (kind) {
                                        LibraryKind.Cards -> card.kind == KIND_CARD
                                        LibraryKind.Presets -> card.isPreset
                                        LibraryKind.Worlds -> card.isWorld
                                    }
                                    val nameOk = query.isEmpty() || card.name.contains(query, ignoreCase = true)
                                    val stateOk = when (libraryFilter) {
                                        LibraryFilter.All -> true
                                        LibraryFilter.Deployed -> card.deployedVersion != null
                                        LibraryFilter.Undeployed -> card.deployedVersion == null
                                    }
                                    kindOk && nameOk && stateOk
                                }
                                .sortedBy { sortKeys[it.id] ?: it.name }
                        }
                        // A folder that was just imported can land anywhere in pinyin order, and a
                        // lazy list only composes what is on screen: the shelf scrolls to that row
                        // before it exists.
                        LaunchedEffect(highlightCardId) {
                            val id = highlightCardId ?: return@LaunchedEffect
                            val index = ordered.indexOfFirst { it.id == id }
                            if (index >= 0) {
                                shelfListState.animateScrollToItem(index + 1)
                                // Cleared once the flash has run: a row recycled out of view and
                                // back would otherwise restart the two seconds every time.
                                delay(2200)
                                if (highlightCardId == id) highlightCardId = null
                            }
                        }
                        // A search, a filter or a type change starts at the top, because the old
                        // offset pointed into a list that is gone. `armed` skips the first run:
                        // coming back from a folder re-enters this branch, and scrolling to the
                        // top there would undo the offset the shelf just preserved.
                        var armed by remember { mutableStateOf(false) }
                        LaunchedEffect(query, kind, libraryFilter) {
                            if (!armed) {
                                armed = true
                                return@LaunchedEffect
                            }
                            shelfListState.scrollToItem(0)
                        }
                        // A shelf of a hundred folders composed every row at once, cover images
                        // included, which is what made opening it and scrolling it heavy. Only
                        // the visible rows exist now, and the scroll offset survives a folder.
                        Column(modifier = Modifier.fillMaxSize()) {
                        // The bar switches with the mode instead of stacking a second row: a
                        // selection needs its count and its own exit where the title was.
                        if (selection.isEmpty()) {
                            PageTopBar(title = "仓库", onBack = onBack)
                        } else {
                            SelectionBar(
                                count = selection.size,
                                onCancel = { selection = emptySet() },
                                onSelectAll = { selection = ordered.map { it.id }.toSet() },
                            )
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            state = shelfListState,
                            // The action bar is a second fixed strip at the bottom while a
                            // selection runs, so the last row needs room for both.
                            contentPadding = PaddingValues(
                                bottom = if (selection.isEmpty()) FabClearance else FabClearance + 64.dp
                            ),
                        ) {
                            item(key = "header") {
                                LibraryHeader(
                                    query = libraryQuery,
                                    onQuery = { libraryQuery = it },
                                    filter = libraryFilter,
                                    onFilter = { libraryFilter = it },
                                    kind = libraryKind,
                                    onKind = { libraryKind = it },
                                    cardCount = cards.count { it.kind == KIND_CARD },
                                    presetCount = cards.count { it.isPreset },
                                    worldCount = cards.count { it.isWorld },
                                    newCount = newCardIds.size,
                                    onClearNew = { newCardIds = emptySet() },
                                )
                            }
                            if (ordered.isEmpty()) {
                                item(key = "empty") {
                                    ListRow(
                                        icon = when (kind) {
                                            LibraryKind.Cards -> shelfIcon(KIND_CARD)
                                            LibraryKind.Presets -> shelfIcon(KIND_PRESET)
                                            LibraryKind.Worlds -> shelfIcon(KIND_WORLD)
                                        },
                                        title = when (kind) {
                                            LibraryKind.Cards -> "没有匹配的角色卡"
                                            LibraryKind.Presets -> "没有匹配的预设"
                                            LibraryKind.Worlds -> "没有匹配的世界书"
                                        },
                                        subtitle = if (cards.isEmpty()) "点右下角的 + 从文件导入" else "换个关键词或筛选条件试试"
                                    )
                                }
                            } else {
                                items(ordered, key = { it.id }) { card ->
                                    // The row's own place on screen, read on layout so the open can
                                    // start from it. Kept per row rather than in a map: only the
                                    // one being tapped matters, and this costs one closure.
                                    var rowOrigin by remember { mutableStateOf(Offset.Zero) }
                                    var rowSize by remember { mutableStateOf(IntSize.Zero) }
                                    CardFolderRow(
                                        card = card,
                                        // Importing, deleting and re-filtering all change which
                                        // rows exist. Without this the shelf re-flows in one
                                        // frame and the rows under the change appear to teleport.
                                        modifier = Modifier
                                            .animateItem(
                                                placementSpec = motion.offsetSpring(motion.expand),
                                                fadeInSpec = tween(motion.quickMs, easing = motion.easingOut),
                                                fadeOutSpec = tween(motion.quickMs, easing = motion.easingOut),
                                            )
                                            .onGloballyPositioned { coords ->
                                                rowOrigin = coords.positionInRoot()
                                                rowSize = coords.size
                                            },
                                        onClick = {
                                            newCardIds = newCardIds - card.id
                                            if (selection.isEmpty()) {
                                                if (pageSize.width > 0 && pageSize.height > 0) {
                                                    openOrigin = TransformOrigin(
                                                        ((rowOrigin.x + rowSize.width / 2f - pageOrigin.x) /
                                                            pageSize.width).coerceIn(0f, 1f),
                                                        ((rowOrigin.y + rowSize.height / 2f - pageOrigin.y) /
                                                            pageSize.height).coerceIn(0f, 1f),
                                                    )
                                                }
                                                selectedCard = card
                                            } else {
                                                selection = if (card.id in selection) {
                                                    selection - card.id
                                                } else {
                                                    selection + card.id
                                                }
                                            }
                                        },
                                        onLongClick = {
                                            selection = if (card.id in selection) selection
                                            else selection + card.id
                                        },
                                        selecting = selection.isNotEmpty(),
                                        selected = card.id in selection,
                                        highlighted = highlightCardId == card.id && importReport == null,
                                        isNew = card.id in newCardIds,
                                    )
                                }
                            }
                        }
                        if (selection.isNotEmpty()) {
                            SelectionActions(
                                single = selection.size == 1,
                                onRename = {
                                    cards.firstOrNull { it.id in selection }?.let { renamingCard = it }
                                },
                                onCover = {
                                    cards.firstOrNull { it.id in selection }?.let { coverTarget = it }
                                },
                                onExport = {
                                    val stamp = java.text.SimpleDateFormat(
                                        "yyyyMMdd-HHmm",
                                        java.util.Locale.getDefault(),
                                    ).format(java.util.Date())
                                    shelfExportLauncher.launch("仓库导出-$stamp.zip")
                                },
                                onDelete = { pendingDelete = cards.filter { it.id in selection } },
                            )
                        }
                        }
                    }
                }
            }
            }
            }
            }
            // The shelf's add button sits outside the page transition: inside it the button was
            // laid out against a content-sized box — top-left, over the search field — and slid
            // with the list on every page change. A folder carries its own.
            androidx.compose.animation.AnimatedVisibility(
                visible = selectedCard == null && !importing && selection.isEmpty(),
                modifier = Modifier.align(Alignment.BottomEnd),
                enter = fadeIn(tween(motion.quickMs)) + scaleIn(tween(motion.quickMs), initialScale = 0.8f),
                exit = fadeOut(tween(motion.quickMs)) + scaleOut(tween(motion.quickMs), targetScale = 0.8f),
            ) {
                FloatingActionButton(
                    onClick = { importLauncher.launch(IMPORT_MIME_TYPES) },
                    modifier = Modifier.padding(AppSpacing.xl),
                    containerColor = LocalAppColors.current.action,
                    contentColor = LocalAppColors.current.onAction,
                    shape = CircleShape
                ) { Icon(Icons.Outlined.Add, null, modifier = Modifier.size(AppDimens.iconLg)) }
            }
        }
    }

    renamingCard?.let { card ->
        RenameCardDialog(
            card = card,
            ctx = ctx,
            onDismiss = { renamingCard = null },
            onRenamed = { refresh() }
        )
    }
    pendingDelete?.let { list ->
        ConfirmDialog(
            title = if (list.size == 1) "删除「${list.first().name}」？" else "删除这 ${list.size} 个文件夹？",
            message = "文件夹和其中的所有版本会一起删除，已部署到核心的版本也会被移除。",
            confirmText = "删除",
            destructive = true,
            onConfirm = {
                pendingDelete = null
                scope.launch {
                    val coreDir = AssetExtractor.getCoreDir(ctx)
                    withContext(Dispatchers.IO) {
                        list.forEach { removeLibraryCard(ctx, it, coreDir) }
                    }
                    selection = emptySet()
                    AppToast.show(ctx, "已删除 ${list.size} 个文件夹", Toast.LENGTH_SHORT)
                    refresh()
                }
            },
            onDismiss = { pendingDelete = null },
        )
    }
    coverTarget?.let { card ->
        AppAlertDialog(
            onDismissRequest = { coverTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = AppPanelShape,
            title = { Text("选择封面", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    // Clearing the cover is a choice like any other: without it, a folder whose
                    // cover was picked by an import could not go back to its default mark.
                    ListRow(
                        icon = Icons.Outlined.Block,
                        title = "不设封面",
                        subtitle = if (card.coverVersionId == null) "当前未设封面" else null,
                        horizontalPadding = 0.dp,
                        onClick = {
                            coverTarget = null
                            scope.launch {
                                val done = withContext(Dispatchers.IO) {
                                    setCoverVersion(ctx, card.id, null)
                                }
                                AppToast.show(
                                    ctx,
                                    if (done) "已清除封面" else "操作失败",
                                    Toast.LENGTH_SHORT
                                )
                                refresh()
                            }
                        }
                    )
                    card.versions.forEach { version ->
                        ListRow(
                            icon = Icons.Outlined.Photo,
                            title = version.name,
                            subtitle = if (card.coverVersionId == version.id) "当前封面" else null,
                            horizontalPadding = 0.dp,
                            onClick = {
                                coverTarget = null
                                scope.launch {
                                    val done = withContext(Dispatchers.IO) {
                                        setCoverVersion(ctx, card.id, version.id)
                                    }
                                    AppToast.show(
                                        ctx,
                                        if (done) "封面已更换" else "更换失败",
                                        Toast.LENGTH_SHORT
                                    )
                                    refresh()
                                }
                            }
                        )
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { coverTarget = null }) { Text("取消") }
            }
        )
    }
    importProgress?.let { (done, total) ->
        ImportProgressDialog(done = done, total = total, onCancel = { importCancelled.set(true) })
    }

    importReport?.let { report ->
        ImportResultDialog(report = report, onDismiss = { importReport = null })
    }

    pendingImport?.let { pending ->
        ImportCardDialog(
            pending = pending,
            cards = cards,
            busy = importing,
            onDismiss = { pendingImport = null },
            onConfirm = { name, version ->
                pendingImport = null
                scope.launch {
                    importing = true
                    val outcome = withContext(Dispatchers.IO) {
                        try {
                            importCardIntoLibrary(ctx, pending.src, name, version)
                        } catch (_: Exception) {
                            ImportOutcome.ParseFailed
                        }
                    }
                    highlightCardId = when (outcome) {
                        is ImportOutcome.Ok -> outcome.entryId
                        is ImportOutcome.Duplicate -> outcome.entryId
                        ImportOutcome.ParseFailed -> null
                    }
                    importing = false
                    AppToast.show(ctx, importToast(outcome), Toast.LENGTH_SHORT)
                    refresh()
                }
            }
        )
    }
    selectedVersionInfo?.let { info ->
        CharDetailDialog(
            char = info,
            ctx = ctx,
            onDismiss = { selectedVersionInfo = null },
            onRefresh = { selectedVersionInfo = null; refresh() },
            onNavigateToFiles = onNavigateToFiles
        )
    }
}
private enum class LibraryFilter { All, Deployed, Undeployed }
/** Card, preset and world book deploy to three different places; each gets its own list. */
private enum class LibraryKind { Cards, Presets, Worlds }
/**
 * The mark a folder carries: a face for a character, a slider panel for a preset, a book for a
 * world book. A preset has no artwork of its own, so a face was both meaningless and, next to the
 * card thumbnails, looked like a card whose picture failed to load.
 */
internal fun shelfIcon(kind: String): ImageVector = when (kind) {
    KIND_PRESET -> Icons.Outlined.Tune
    KIND_WORLD -> Icons.Outlined.MenuBook
    else -> Icons.Outlined.Face
}
/**
 * The note, search field and filters that sit above the shelf.
 *
 * Shared by the loading and loaded states: rendering it only once the list arrived moved the whole
 * page down by its height, which read as the shelf jumping while it opened.
 */
@Composable
private fun LibraryHeader(
    query: String,
    onQuery: (String) -> Unit,
    filter: LibraryFilter,
    onFilter: (LibraryFilter) -> Unit,
    kind: LibraryKind,
    onKind: (LibraryKind) -> Unit,
    cardCount: Int,
    presetCount: Int,
    worldCount: Int,
    newCount: Int,
    onClearNew: () -> Unit,
) {
    Text(
        "角色卡、世界书与预设只保存在本机，卸载应用会一并删除。",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = AppSpacing.page, end = AppSpacing.page, top = AppSpacing.xs)
    )
    Column(modifier = Modifier.padding(horizontal = AppSpacing.page, vertical = AppSpacing.xs)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            // The label floats to the top when the field is focused, and then the placeholder
            // shows: one short word above and what can be typed below, instead of two long
            // sentences competing in the same box.
            label = { Text("搜索名称") },
            placeholder = { Text("角色卡、世界书或预设") },
            singleLine = true,
            colors = appTextFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                LibraryKind.Cards to "角色卡 $cardCount",
                LibraryKind.Presets to "预设 $presetCount",
                LibraryKind.Worlds to "世界书 $worldCount"
            ).forEach { (option, label) ->
                FilterChip(
                    selected = kind == option,
                    onClick = { onKind(option) },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LocalAppColors.current.action.copy(alpha = 0.16f),
                        selectedLabelColor = LocalAppColors.current.action
                    )
                )
            }
        }
        if (newCount > 0) {
            // One press for the whole batch: clearing a hundred dots one folder at a time is not
            // something a reader should have to do, and a row of chips has no space left for it.
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "本次导入 $newCount 个，标记在右侧",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onClearNew, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("清除标记", style = MaterialTheme.typography.labelSmall, color = LocalAppColors.current.action)
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                LibraryFilter.All to "全部",
                LibraryFilter.Deployed to "已部署",
                LibraryFilter.Undeployed to "未部署"
            ).forEach { (option, label) ->
                FilterChip(
                    selected = filter == option,
                    onClick = { onFilter(option) },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = LocalAppColors.current.accentWash,
                        selectedLabelColor = LocalAppColors.current.accent
                    )
                )
            }
        }
    }
}
