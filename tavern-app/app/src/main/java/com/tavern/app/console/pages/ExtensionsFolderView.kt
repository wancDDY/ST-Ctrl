package com.tavern.app.console.pages

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.tavern.app.console.components.SurfaceActionButton
import com.tavern.app.console.components.ConfirmDialog
import com.tavern.app.console.components.ListGroup
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.components.SectionLabel
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.util.AppToast
import com.tavern.app.util.AssetExtractor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CardFolderRow(
    card: LibraryCard,
    highlighted: Boolean,
    isNew: Boolean,
    selecting: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val accent = LocalAppColors.current.accent
    val motion = LocalFluentMotion.current
    // Opacity drops to 0.2 and returns, twice, over two seconds: the keyframes
    // the tavern uses after an import, so the flash ends on its own.
    val flash = remember { Animatable(1f) }
    // The row does not scroll itself into view: a lazy list only composes what is on screen, so
    // the shelf scrolls to the new folder before this row exists. Asking here as well gave two
    // scrolls fighting each other — one jumping, one animating.
    LaunchedEffect(highlighted) {
        if (highlighted) {
            flash.snapTo(1f)
            flash.animateTo(
                1f,
                animationSpec = keyframes {
                    durationMillis = 2000
                    1f at 0
                    0.2f at 500
                    1f at 1000
                    0.2f at 1500
                },
            )
        } else {
            flash.snapTo(1f)
        }
    }
    val highlightModifier = modifier
        .alpha(flash.value)
        // A selected row is filled rather than outlined: a border on a row that already carries a
        // cover and two text lines read as a different kind of row, while the fill says "picked".
        .background(
            if (selected) LocalAppColors.current.action.copy(alpha = 0.12f) else Color.Transparent
        )
        .border(
            if (highlighted) 1.dp else 0.dp,
            accent.copy(alpha = 0.35f * (1f - flash.value)),
            AppCardShape,
        )
    val avatar = card.coverVersion
    // Built once per file: a request per recomposition makes the loader re-read the bitmap for
    // every row on screen whenever the list comes back into view.
    val avatarModel = remember(avatar?.file?.absolutePath) {
        avatar?.takeIf { it.format != "json" }?.let {
            ImageRequest.Builder(ctx).data(File(it.file.absolutePath)).crossfade(true).build()
        }
    }
    // The deploy state is the line the shelf is about, matching the card rows in
    // the characters tab; the version count tells how full the folder is.
    val stateLine = listOfNotNull(
        when {
            card.isPreset -> "预设"
            card.isWorld -> "世界书"
            else -> null
        },
        "${card.versions.size} 个版本",
        if (card.deployedVersion != null) "已部署" else "未部署",
        formatCardSize(card.sizeBytes)
    ).joinToString("，")
    ListRow(
        icon = shelfIcon(card.kind),
        title = card.name,
        subtitle = stateLine,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = highlightModifier,
        trailing = {
            if (selecting) {
                // The box reports the state; the row owns the gesture, so the whole row is one
                // target instead of a box the reader has to hit.
                Checkbox(checked = selected, onCheckedChange = null)
            } else {
            // A dot rather than a flash: a batch of sixty files cannot each take a turn in the
            // animation, and a marker the reader clears by opening the folder says the same thing
            // without moving anything. It grows and shrinks instead of appearing, so a list that
            // arrives with markers on it does not read as a glitch.
            AnimatedVisibility(
                visible = isNew,
                enter = fadeIn(tween(motion.quickMs)) + scaleIn(tween(motion.quickMs)),
                exit = fadeOut(tween(motion.quickMs)) + scaleOut(tween(motion.quickMs)),
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(LocalAppColors.current.action, CircleShape)
                )
            }
            }
        },
        leading = {
            if (avatarModel == null) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(AppCardShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        shelfIcon(card.kind),
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(AppDimens.iconMd)
                    )
                }
            } else {
                AsyncImage(
                    model = avatarModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(AppCardShape)
                )
            }
        }
    )
}
/**
 * Folder view of one character card: the renameable display name up top, every
 * imported version below. A version is either deployed to the core or kept in
 * the folder only; the deploy action switches which one the core lists.
 */
@Composable
internal fun LibraryFolderView(
    card: LibraryCard,
    allCards: List<LibraryCard>,
    onBack: () -> Unit,
    onOpenVersion: (LibraryVersion) -> Unit,
    onDeployed: () -> Unit,
    onNavigateToFiles: (String) -> Unit,
    onAddVersion: () -> Unit,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val motion = LocalFluentMotion.current
    var menuVersion by remember { mutableStateOf<LibraryVersion?>(null) }
    var renameTarget by remember { mutableStateOf<LibraryVersion?>(null) }
    var versionEditTarget by remember { mutableStateOf<LibraryVersion?>(null) }
    var moveTarget by remember { mutableStateOf<LibraryVersion?>(null) }
    var deleteTarget by remember { mutableStateOf<LibraryVersion?>(null) }
    var exportTarget by remember { mutableStateOf<File?>(null) }
    // Deploying replaces what every chat of this character reads, so it asks first.
    var deployTarget by remember { mutableStateOf<LibraryVersion?>(null) }
    var undeployTarget by remember { mutableStateOf<LibraryVersion?>(null) }
    // Folders filled before the duplicate check compared content can hold two rows
    // of one card; the count decides whether the cleanup entry shows at all.
    var duplicateCount by remember(card.id, card.versions.size) { mutableStateOf(0) }
    val kindWord = if (card.isPreset) "预设" else if (card.isWorld) "世界书" else "角色卡"
    LaunchedEffect(card.id, card.versions.size) {
        duplicateCount = withContext(Dispatchers.IO) { duplicateVersionIds(ctx, card.id).size }
    }

    val exportPngLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        val body = exportTarget ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        body.inputStream().use { input -> input.copyTo(out) }
                    } != null
                } catch (_: Exception) { false }
            }
            AppToast.show(ctx, if (ok) "已导出「${card.name}」" else "导出失败", Toast.LENGTH_SHORT)
        }
    }

    val exportJsonLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val body = exportTarget ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                try {
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        body.inputStream().use { input -> input.copyTo(out) }
                    } != null
                } catch (_: Exception) { false }
            }
            AppToast.show(ctx, if (ok) "已导出「${card.name}」" else "导出失败", Toast.LENGTH_SHORT)
        }
    }

    fun doExport(v: LibraryVersion) {
        val body = versionBodyFile(ctx, card.id, v.id)
        if (body == null) {
            AppToast.show(ctx, "导出失败：版本文件不存在", Toast.LENGTH_SHORT)
            return
        }
        exportTarget = body
        if (v.format == "json") {
            exportJsonLauncher.launch("${card.name}.json")
        } else {
            exportPngLauncher.launch("${card.name}.png")
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Name row and subtitle row are separate: with both inside the row the back arrow was
        // centred on the block and sat between the two lines instead of level with the name.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppSpacing.xs, vertical = AppSpacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                card.name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        run {
            val deployedNow = card.deployedVersions
            // One file per deployed version, because the core names a chat directory after
            // it. Naming them here is how the reader tells which ones are already in the core.
            val deployText = when {
                deployedNow.isEmpty() -> "未部署"
                deployedNow.size == 1 ->
                    "已部署到 ${deployedNow.first().coreFileName ?: card.name}"
                else -> "已部署 ${deployedNow.size} 个版本"
            }
            // Count and destination on one line: read together they answer "what is this".
            AnimatedContent(
                targetState = "${card.versions.size} 个版本，$deployText",
                transitionSpec = { fadeIn(tween(motion.quickMs)) togetherWith fadeOut(tween(motion.quickMs)) },
                label = "deployState",
            ) { stateText ->
                Text(
                    stateText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(
                        start = AppSpacing.page,
                        end = AppSpacing.page,
                        bottom = AppSpacing.xs,
                    ),
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item { SectionLabel("版本") }
                item {
                    ListGroup {
                        card.versions.forEach { v ->
                            ListRow(
                                icon = shelfIcon(card.kind),
                                title = v.name,
                                // The pinned cover is marked where the reader looks for
                                // it, next to the version number rather than in the menu.
                                subtitle = listOf(
                                    v.version,
                                    if (card.coverVersionId == v.id) "封面" else "",
                                    formatCardSize(v.sizeBytes)
                                ).filter { it.isNotBlank() }.joinToString("，"),
                                // The detail sheet describes a character: its chats, its world
                                // books, its regexes. A preset and a world book have none of that,
                                // so the row opens the version menu instead.
                                onClick = {
                                    if (card.isPreset || card.isWorld) menuVersion = v else onOpenVersion(v)
                                },
                                leading = {
                                    if (v.format == "json") {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(AppCardShape)
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                shelfIcon(card.kind),
                                                null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(AppDimens.iconMd)
                                            )
                                        }
                                    } else {
                                        AsyncImage(
                                            model = ImageRequest.Builder(ctx).data(File(v.file.absolutePath)).crossfade(true).build(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(AppCardShape)
                                        )
                                    }
                                },
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        // Deploying swaps one label for another in place; without
                                        // a fade the row's right edge blinks between frames.
                                        AnimatedContent(
                                            targetState = when {
                                                v.imported && (card.isPreset || card.isWorld) -> "undeploy"
                                                v.imported -> "deployed"
                                                else -> "deploy"
                                            },
                                            transitionSpec = {
                                                fadeIn(tween(motion.quickMs)) togetherWith
                                                    fadeOut(tween(motion.quickMs))
                                            },
                                            label = "versionAction",
                                        ) { action ->
                                        when (action) {
                                        "undeploy" -> {
                                            TextButton(
                                                onClick = { undeployTarget = v },
                                                contentPadding = PaddingValues(horizontal = 8.dp)
                                            ) {
                                                Text("卸载", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        "deployed" -> Text("已部署", style = MaterialTheme.typography.labelSmall, color = LocalAppColors.current.action)
                                        else -> TextButton(
                                            onClick = { deployTarget = v },
                                            contentPadding = PaddingValues(horizontal = 8.dp)
                                        ) {
                                            Text("部署", style = MaterialTheme.typography.labelSmall, color = LocalAppColors.current.action)
                                        }
                                        }
                                        }
                                        // File-manager actions for this version: export,
                                        // rename, move to another card folder, delete.
                                        Box {
                                            IconButton(onClick = { menuVersion = v }) {
                                                Icon(Icons.Outlined.MoreVert, "更多", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AppDimens.iconMd))
                                            }
                                            DropdownMenu(
                                                expanded = menuVersion == v,
                                                onDismissRequest = { menuVersion = null },
                                                containerColor = MaterialTheme.colorScheme.surface,
                                            ) {
                                                DropdownMenuItem(
                                                    text = { Text("导出") },
                                                    onClick = {
                                                        menuVersion = null
                                                        doExport(v)
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("重命名") },
                                                    onClick = {
                                                        menuVersion = null
                                                        renameTarget = v
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("编辑版本号") },
                                                    onClick = {
                                                        menuVersion = null
                                                        versionEditTarget = v
                                                    }
                                                )
                                                // A folder with one version has nothing to
                                                // choose between, so the action is hidden
                                                // rather than shown and useless.
                                                if (card.versions.size > 1) {
                                                    val pinned = card.coverVersionId == v.id
                                                    DropdownMenuItem(
                                                        text = { Text(if (pinned) "取消封面" else "设为封面") },
                                                        onClick = {
                                                            menuVersion = null
                                                            scope.launch {
                                                                val ok = withContext(Dispatchers.IO) {
                                                                    setCoverVersion(
                                                                        ctx,
                                                                        card.id,
                                                                        if (pinned) null else v.id
                                                                    )
                                                                }
                                                                AppToast.show(
                                                                    ctx,
                                                                    when {
                                                                        !ok -> "封面没有保存"
                                                                        pinned -> "已恢复为最新版本作封面"
                                                                        else -> "已把「${v.name}」设为封面"
                                                                    },
                                                                    Toast.LENGTH_SHORT
                                                                )
                                                                if (ok) onDeployed()
                                                            }
                                                        }
                                                    )
                                                }
                                                DropdownMenuItem(
                                                    text = { Text("移动到其他角色卡") },
                                                    onClick = {
                                                        menuVersion = null
                                                        moveTarget = v
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("删除") },
                                                    onClick = {
                                                        menuVersion = null
                                                        deleteTarget = v
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
                if (duplicateCount > 0) {
                    item {
                        Spacer(modifier = Modifier.height(AppSpacing.lg))
                        SurfaceActionButton(
                            text = "清理重复版本（$duplicateCount）",
                            icon = Icons.Outlined.DeleteForever,
                            color = LocalAppColors.current.error,
                            onClick = {
                                scope.launch {
                                    val removed = withContext(Dispatchers.IO) {
                                        removeDuplicateVersions(ctx, card.id)
                                    }
                                    duplicateCount = 0
                                    AppToast.show(ctx, "已清理 $removed 个重复版本", Toast.LENGTH_SHORT)
                                    onDeployed()
                                }
                            },
                            modifier = Modifier.padding(horizontal = AppSpacing.page),
                        )
                    }
                }
                item {
                    // Export and delete for a folder live on the shelf's selection bar: the row
                    // is where a folder is picked, so one place carries both, and this page keeps
                    // only what needs the folder open — its versions.
                    Spacer(modifier = Modifier.height(FabClearance))
                }
            }
            // The folder's add button; routing still follows the card name and
            // features, never this folder.
            FloatingActionButton(
                onClick = onAddVersion,
                modifier = Modifier.align(Alignment.BottomEnd).padding(AppSpacing.xl),
                containerColor = LocalAppColors.current.action,
                contentColor = LocalAppColors.current.onAction,
                shape = CircleShape
            ) { Icon(Icons.Outlined.Add, null, modifier = Modifier.size(AppDimens.iconLg)) }
        }
    }

    deployTarget?.let { v ->
        DeployConfirmDialog(
            card = card,
            version = v,
            onDismiss = { deployTarget = null },
            onConfirm = {
                deployTarget = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        deployVersion(ctx, card, v, AssetExtractor.getCoreDir(ctx))
                    }
                    AppToast.show(
                        ctx,
                        if (ok) "已部署「${v.name}」，刷新核心后可以看到" else "部署失败",
                        Toast.LENGTH_SHORT
                    )
                    if (ok) {
                        com.tavern.app.webview.TavernRefresh.request()
                        onDeployed()
                    }
                }
            }
        )
    }

    undeployTarget?.let { target ->
        ConfirmDialog(
            title = "卸载「${target.name}」",
            message = "会从核心删除 ${target.coreFileName ?: "这个文件"}，仓库里的版本保留。",
            confirmText = "卸载",
            onDismiss = { undeployTarget = null },
            onConfirm = {
                val v = target
                undeployTarget = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        val core = AssetExtractor.getCoreDir(ctx)
                        val fresh = loadLibrary(ctx, core).firstOrNull { it.id == card.id }
                        val version = fresh?.versions?.firstOrNull { it.id == v.id }
                        if (fresh != null && version != null) undeployVersion(ctx, fresh, version, core) else false
                    }
                    AppToast.show(ctx, if (ok) "已卸载" else "卸载失败", Toast.LENGTH_SHORT)
                    onDeployed()
                }
            }
        )
    }
    renameTarget?.let { v ->
        RenameVersionDialog(
            version = v,
            cardId = card.id,
            ctx = ctx,
            onDismiss = { renameTarget = null },
            onRenamed = { renameTarget = null; onDeployed() }
        )
    }
    versionEditTarget?.let { v ->
        EditVersionLabelDialog(
            version = v,
            cardId = card.id,
            ctx = ctx,
            onDismiss = { versionEditTarget = null },
            onSaved = { versionEditTarget = null; onDeployed() }
        )
    }
    moveTarget?.let { v ->
        MoveVersionDialog(
            version = v,
            sourceCard = card,
            allCards = allCards,
            ctx = ctx,
            onDismiss = { moveTarget = null },
            onMoved = { moveTarget = null; onDeployed() }
        )
    }
    deleteTarget?.let { v ->
        DeleteVersionConfirmDialog(
            version = v,
            card = card,
            ctx = ctx,
            onDismiss = { deleteTarget = null },
            onDeleted = { deleteTarget = null; onDeployed() }
        )
    }
}
@Composable
internal fun SelectionBar(count: Int, onCancel: () -> Unit, onSelectAll: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(AppDimens.topBarHeight)
            .padding(horizontal = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onCancel) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "取消选择",
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(AppDimens.iconMd),
            )
        }
        Spacer(modifier = Modifier.width(AppSpacing.xs))
        Text(
            "已选 $count 项",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onSelectAll) {
            Text(
                "全选",
                style = MaterialTheme.typography.labelLarge,
                color = LocalAppColors.current.action,
            )
        }
    }
}
/**
 * What a selection can do.
 *
 * Rename and cover are single-folder operations and grey out for several, rather than opening a
 * dialog that would have to say "only one". Export and delete take the whole selection.
 */
@Composable
internal fun SelectionActions(
    single: Boolean,
    onRename: () -> Unit,
    onCover: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = AppSpacing.xs),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectionAction("重命名", Icons.Outlined.Edit, single, onRename)
            SelectionAction("封面", Icons.Outlined.Photo, single, onCover)
            SelectionAction("导出", Icons.Outlined.Download, true, onExport)
            SelectionAction("删除", Icons.Outlined.DeleteForever, true, onDelete, danger = true)
        }
    }
}
@Composable
private fun SelectionAction(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    danger: Boolean = false,
) {
    val tint = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary)
        danger -> LocalAppColors.current.error
        else -> LocalAppColors.current.action
    }
    Column(
        modifier = Modifier
            .clip(AppCardShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(AppDimens.iconMd))
        Spacer(modifier = Modifier.height(2.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}
