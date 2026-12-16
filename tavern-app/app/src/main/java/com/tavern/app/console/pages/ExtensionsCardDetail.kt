package com.tavern.app.console.pages

import androidx.compose.animation.AnimatedVisibility
import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.ExpandChevron
import com.tavern.app.console.AgentClient
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.tavern.app.console.components.CollapsibleSection
import com.tavern.app.console.components.DestructiveButton
import com.tavern.app.console.components.SurfaceActionButton
import com.tavern.app.console.components.ConfirmDialog
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.components.SoftActionButton
import com.tavern.app.console.components.appTextFieldColors
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.enterExpand
import com.tavern.app.console.theme.exitShrink
import com.tavern.app.console.theme.rowPressable
import com.tavern.app.util.AppToast
import com.tavern.app.util.AssetExtractor
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import com.tavern.app.console.components.dialogEnter

@Composable
internal fun RenameCardDialog(
    card: LibraryCard,
    ctx: android.content.Context,
    onDismiss: () -> Unit,
    onRenamed: () -> Unit,
) {
    var text by remember { mutableStateOf(card.name) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape,
        title = { Text("重命名角色卡", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    "改名只改这里显示的名称。核心里的文件名不变，已有聊天仍按原文件关联。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("角色卡名称") },
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val ok = renameCard(ctx, card.id, text.trim())
                AppToast.show(ctx, if (ok) "已重命名" else "重命名失败：名称无效", Toast.LENGTH_SHORT)
                if (ok) onRenamed()
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
/**
 * Asks before replacing the core copy.
 *
 * A deploy overwrites the file every existing chat of this character reads, and
 * the version being replaced is not always the one the reader has in mind. The
 * dialog names the file that will be written, lists what changed since the
 * deployed version, and keeps the changes no deploy can undo apart from the rest.
 */
@Composable
internal fun DeployConfirmDialog(
    card: LibraryCard,
    version: LibraryVersion,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val ctx = LocalContext.current
    val deployed = card.deployedVersion
    // Already in the core means this deploy rewrites the file its chats are filed under;
    // otherwise it adds a character and leaves every existing chat where it is.
    val inCore = version.imported && version.coreFileName != null
    // Reading two card bodies and resolving the target name is file and JSON work, so it runs off
    // the frame thread and the dialog fills in when it returns.
    var report by remember(version.id) { mutableStateOf<Triple<List<CardChange>, Boolean, String>?>(null) }
    LaunchedEffect(version.id) {
        report = withContext(Dispatchers.IO) {
            val target = deployTargetName(ctx, card, version)
            val after = runCatching { cardJsonOf(version.file) }.getOrNull()
            if (after == null) {
                Triple(emptyList<CardChange>(), false, target)
            } else {
                val before = deployed?.let { old -> runCatching { cardJsonOf(old.file) }.getOrNull() }
                Triple(compareCardBodies(before, after), hasVariableRisk(before, after), target)
            }
        }
    }
    val changes = report?.first
    val risk = report?.second == true
    val target = report?.third.orEmpty()
    val shown = changes?.take(6) ?: emptyList()
    val hidden = (changes?.size ?: 0) - shown.size

    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape,
        title = { Text("部署「${version.name}」", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    when {
                        target.isEmpty() -> "正在核对这一版要写进核心的文件…"
                        card.isPreset -> "会写进核心的预设目录（$target），同名文件被替换。"
                        card.isWorld -> "会写进核心的世界书目录（$target），同名文件被替换。"
                        inCore -> "会覆盖核心里同名的角色卡（$target），已有聊天继续使用它。"
                        else -> "会作为另一个角色写进核心（$target）：它的聊天从空白开始。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (risk && inCore) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        "这一版的变量脚本或初始状态与上一版不同，已有聊天里保存的状态可能不兼容。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalAppColors.current.error
                    )
                    Text(
                        "部署不能修正聊天里已经存下的旧数据。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                when {
                    report == null -> Text(
                        "正在核对这一版和核心里的差别…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    changes != null && changes.isEmpty() && deployed != null -> Text(
                        if (inCore) "和核心里这一份一样，部署会重写同一份文件。"
                        else "和已部署的「${deployed.name}」内容相同。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    shown.isNotEmpty() -> {
                        Text(
                            "和已部署的「${deployed?.name}」相比：",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        shown.forEach { change ->
                            Text(
                                "· ${change.label}" + if (change.detail.isBlank()) "" else "：${change.detail}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (hidden > 0) {
                            Text(
                                "还有 $hidden 处不同",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("部署") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
@Composable
internal fun CharRow(char: CharCardInfo, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current

    // A row rather than a tile: the avatar is the leading mark, the name is the
    // title and the file it came from is the summary, so a card list reads in the
    // same shape as every other list in the console and stops wasting the width a
    // two-column grid leaves empty below two characters.
    ListRow(
        icon = Icons.Outlined.Face,
        title = char.name,
        subtitle = listOf(
            char.version.takeIf { it.isNotBlank() },
            char.fsName.takeIf { it.isNotBlank() && !it.equals(char.name, ignoreCase = true) },
            // The installed flag is the state the shelf is about: an uninstalled
            // card exists here only, an installed one also lives in the core.
            "未导入".takeIf { !char.imported },
            // On the row, because the reader compares this list with the tavern's and the
            // difference has to be explained where it is seen.
            "核心不显示这张卡".takeIf { !char.coreReadable },
        ).filterNotNull().joinToString("，").ifBlank { null },
        onClick = onClick,
        modifier = modifier,
        leading = {
            // A json card has no avatar; the mark keeps the row in shape.
            if (char.format == "json") {
                Icon(
                    Icons.Outlined.Face,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(AppDimens.iconBadge)
                        .clip(RoundedCornerShape(AppRadius.sm))
                )
            } else {
                // One request per avatar path: building it on every composition re-read the png
                // and kept a bitmap per row that scrolled past the screen.
                val request = remember(char.avatarPath) {
                    ImageRequest.Builder(ctx).data(File(char.avatarPath)).crossfade(true).build()
                }
                // While it loads, and after it fails, the slot stays the same size as the picture
                // that will fill it: a card with no portrait still reads as a card.
                val blank = ColorPainter(MaterialTheme.colorScheme.surfaceVariant)
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholder = blank,
                    error = blank,
                    modifier = Modifier
                        .size(AppDimens.iconBadge)
                        .clip(RoundedCornerShape(AppRadius.sm))
                )
            }
        },
    )
}
@Composable
internal fun CharDetailDialog(char: CharCardInfo, ctx: android.content.Context, onDismiss: () -> Unit, onRefresh: () -> Unit = {}, onNavigateToFiles: (String) -> Unit = {}) {
    val scope = rememberCoroutineScope()
    val motion = LocalFluentMotion.current
    val avatar = remember(char.avatarPath) {
        try {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            BitmapFactory.decodeFile(char.avatarPath, opts)?.asImageBitmap()
        } catch (_: Exception) { null }
    }

    var notesMap by remember { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(char.name) {
        notesMap = withContext(Dispatchers.IO) { loadAllNotes(ctx) }
    }
    var noteText by remember { mutableStateOf(notesMap[char.name] ?: "") }
    var isEditingNote by remember { mutableStateOf(false) }

    // Real export via SAF (user chooses destination), not a share intent.
    var showExportMenu by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<String?>(null) } // "json" | "png"
    // Two launchers each pin the correct MIME so exports don't become .bin.
    val jsonExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> scope.launch { handleExportResult(uri, "json", char, ctx) } }
    val pngExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("image/png")
    ) { uri -> scope.launch { handleExportResult(uri, "png", char, ctx) } }

    // Chat-log export (real SAF export, not share).
    var pendingChatFile by remember { mutableStateOf<File?>(null) }
    val chatExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/jsonl")
    ) { uri ->
        val src = pendingChatFile
        pendingChatFile = null
        if (uri != null && src != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        ctx.contentResolver.openOutputStream(uri)?.use { out ->
                            src.inputStream().use { it.copyTo(out) }
                        } != null
                    } catch (_: Exception) { false }
                }
                AppToast.show(ctx, if (ok) "已导出聊天记录" else "导出失败", Toast.LENGTH_SHORT)
            }
        }
    }

    var showDeleteConfirm by remember { mutableStateOf(false) }
    if (showDeleteConfirm) {
        val coreDir = AssetExtractor.getCoreDir(ctx)
        // Chat count is only meaningful for deployed cards; the library entry
        // itself cannot be seen from the tavern and needs no explanation.
        val chatCount = remember(char.avatarPath) {
            if (!char.imported) 0 else {
                val chatsDir = File(coreDir, "data/default-user/chats")
                listOf(char.name, char.fsName).distinct()
                    .sumOf { label ->
                        File(chatsDir, label).walkTopDown()
                            .count { it.isFile && it.extension.equals("jsonl", ignoreCase = true) }
                    }
            }
        }
        // Two removals share this button: a core-only card is deleted, a deployed library card only
        // leaves the core. The dialog lists both.
        val fromLibrary = char.libraryId.isNotBlank()
        val parts = mutableListOf<String>()
        if (fromLibrary) {
            // Removes what the tavern holds for this character. The library copy stays.
            parts.add("• 角色卡文件与缩略图")
            parts.add("• 聊天记录（$chatCount 个文件）")
            parts.add("• 这些聊天整理出来的记忆")
            parts.add("• 仅被这张卡引用的世界书（其他卡引用的会保留）")
            if (char.regexScripts.isNotEmpty() || char.helperScripts.isNotEmpty()) {
                parts.add("• 随卡带入的正则与核心助手脚本（含已导入的副本）")
            }
            parts.add("• 玩家备注")
        } else {
            parts.add(if (char.imported) "• 版本「${char.name}」（已部署到核心）" else "• 版本「${char.name}」（仅仓库）")
            if (char.imported) {
                parts.add("• 聊天记录（$chatCount 个文件）")
                parts.add("• 仅被该角色卡引用的世界书（其他角色卡引用的会保留）")
                // Both live inside the card and, for the copies the tavern already
                // imported, are removed with the character-scoped settings.
                if (char.regexScripts.isNotEmpty() || char.helperScripts.isNotEmpty()) {
                    parts.add("• 随卡带入的正则与核心助手脚本（含核心中已导入的副本）")
                }
            }
            parts.add("• 玩家备注")
        }
        val warnMsg = if (fromLibrary) {
            // Only the paths named here are removed; everything else survives.
            "会从核心里删除：\n\n${parts.joinToString("\n")}\n\n仓库里的卡片和版本会保留，可以重新部署。"
        } else {
            "以下内容将被永久删除，此操作不可撤销：\n\n${parts.joinToString("\n")}"
        }

        ConfirmDialog(
            title = if (fromLibrary) "取消部署此角色卡" else "删除此版本",
            message = warnMsg,
            confirmText = if (fromLibrary) "取消部署" else "确认删除",
            dismissText = "取消",
            onConfirm = {
                showDeleteConfirm = false
                scope.launch {
                    withContext(Dispatchers.IO) {
                        var delErrors = 0
                        var selectionTouched = false

                        if (fromLibrary) {
                            val libCards = loadLibrary(ctx, coreDir)
                            val card = libCards.firstOrNull { it.id == char.libraryId }
                            val version = card?.versions?.firstOrNull { it.id == char.libraryVersionId }
                            if (card == null || version == null) {
                                delErrors++
                            } else {
                                // Same cleaning as delete, plus the flag. The library folder is not touched.
                                val (e, s) = purgeCardFromCoreState(ctx, char, coreDir)
                                delErrors += e
                                selectionTouched = s
                                if (!undeployVersion(ctx, card, version, coreDir)) delErrors++
                                deleteNote(ctx, char.name)
                                val port = AgentClient.findPort()
                                if (port != null) AgentClient.memoryCleanOrphans(port)
                            }
                        } else {
                            if (char.imported) {
                                val (e, s) = purgeCardFromCoreState(ctx, char, coreDir)
                                delErrors += e
                                selectionTouched = s
                            }
                            // Core browser card: no library version, remove the
                            // core copy and its cached thumbnails directly.
                            if (char.coreFileName.isNotBlank()) {
                                val coreFile = File(File(coreDir, "data/default-user/characters"), char.coreFileName)
                                if (coreFile.isFile && !coreFile.delete()) delErrors++
                                val userDir = File(coreDir, "data/default-user")
                                listOf(char.coreFileName, char.coreFileName.removeSuffix(".png") + ".png")
                                    .distinct().forEach { thumbName ->
                                        listOf("avatar", "").forEach { sub ->
                                            val thumb = if (sub.isEmpty()) File(userDir, "thumbnails/$thumbName")
                                            else File(userDir, "thumbnails/$sub/$thumbName")
                                            if (thumb.isFile && !thumb.delete()) delErrors++
                                        }
                                    }
                            }
                            deleteNote(ctx, char.name)
                        }

                        withContext(Dispatchers.Main) {
                            onDismiss()
                            val msg = when {
                                delErrors > 0 -> "已处理「${char.name}」，有 $delErrors 项需手动处理"
                                fromLibrary -> "已取消部署「${char.name}」，核心里已清空，仓库里还留着"
                                selectionTouched -> "已删除「${char.name}」及相关数据，已刷新核心页面"
                                else -> "已删除「${char.name}」及相关数据"
                            }
                            if (char.imported) {
                                com.tavern.app.webview.TavernRefresh.request()
                            }
                            AppToast.show(ctx, msg, Toast.LENGTH_SHORT)
                            onRefresh()
                        }
                    }
                }
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = AppCardShape, color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.88f).dialogEnter()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Box(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(24.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (avatar != null) Image(bitmap = avatar, contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.size(64.dp).clip(CircleShape))
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(char.name, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                            if (char.creator.isNotBlank()) Text("创作者：${char.creator}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (char.tags.isNotEmpty()) Text(char.tags.joinToString("、"), style = MaterialTheme.typography.labelSmall, color = LocalAppColors.current.accent)
                        }
                        IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "关闭", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }

                // Scrollable content
                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp)) {
                    if (!char.coreReadable) {
                        // For a deployed library version the unreadable file is the
                        // core copy, not the library card body; the repair must act
                        // on the file the tavern scans.
                        val charsDirNow = File(
                            AssetExtractor.getCoreDir(ctx),
                            "data/default-user/characters"
                        )
                        val visibleFile = if (char.libraryId.isNotBlank() && char.coreFileName.isNotBlank()) {
                            File(charsDirNow, char.coreFileName)
                        } else {
                            File(char.avatarPath)
                        }
                        val fileName = visibleFile.name
                        val nested = visibleFile.parentFile?.name != "characters"
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(AppRadius.sm),
                            // Neutral plate: the heading already says the card will not be
                            // listed, so an amber fill only adds colour to a layout that is
                            // otherwise quiet.
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "核心不会列出这张卡",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    if (char.format == "json") {
                                        "它是 json 文件。核心只认角色卡目录（characters）里小写的 .png，json 不会出现在列表里。"
                                    } else if (nested) {
                                        "它放在子目录里。核心只读取 characters 目录这一层，所以文件还在、列表里没有。"
                                    } else {
                                        "它的文件名是「$fileName」，扩展名不是小写的 .png。核心只认小写的 .png，所以文件还在、列表里没有。"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                // Renaming a json to .png would corrupt it; the repair
                                // path is only meaningful for png files.
                                if (char.format != "json") {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    SoftActionButton(
                                        text = if (nested) "移到角色卡目录" else "改成小写 .png",
                                    onClick = {
                                        scope.launch {
                                            val fixed = withContext(Dispatchers.IO) {
                                                repairCardForCore(visibleFile, charsDirNow)
                                            }
                                            AppToast.show(
                                                ctx,
                                                if (fixed != null) {
                                                    "已修复，刷新核心页面后可以看到这张卡"
                                                } else {
                                                    "没有修复：目标位置已有同名文件"
                                                },
                                                Toast.LENGTH_LONG
                                            )
                                            // The dialog holds the pre-repair card: leaving it
                                            // open would keep showing "not listed" right after
                                            // the file was moved, so the list is what the reader
                                            // comes back to.
                                            if (fixed != null) {
                                                onRefresh()
                                                onDismiss()
                                            }
                                        }
                                    }
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                    // Basic info — collapsible
                    val fields = listOf(
                        "描述" to char.description,
                        "性格" to char.personality,
                        "场景" to char.scenario,
                        "开场白" to char.firstMessage
                    ).filter { it.second.isNotBlank() }
                    fields.forEachIndexed { idx, (label, value) ->
                        CollapsibleSection(label, value)
                        if (idx < fields.size - 1) Spacer(modifier = Modifier.height(12.dp))
                    }

                    // Notes
                    Spacer(modifier = Modifier.height(24.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Outlined.StickyNote2, null, tint = LocalAppColors.current.accent, modifier = Modifier.size(AppDimens.iconSm))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("玩家备注", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = LocalAppColors.current.accent)
                        Spacer(modifier = Modifier.weight(1f))
                        if (!isEditingNote && noteText.isNotBlank())
                            TextButton(onClick = { isEditingNote = true }) { Text("编辑", color = LocalAppColors.current.accent, style = MaterialTheme.typography.bodySmall) }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (isEditingNote) {
                        OutlinedTextField(value = noteText, onValueChange = { noteText = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("添加备注") },
                            // Bounded so it cannot grow past the space the keyboard leaves: an
                            // unbounded field hides its own caret behind the keyboard.
                            maxLines = 4,
                            colors = appTextFieldColors(),
                            textStyle = LocalTextStyle.current.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize))
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = { isEditingNote = false; noteText = notesMap[char.name] ?: "" })
                            { Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(onClick = {
                                isEditingNote = false
                                if (noteText.isBlank()) { deleteNote(ctx, char.name); notesMap = notesMap.toMutableMap().also { it.remove(char.name) } }
                                else { saveNote(ctx, char.name, noteText); notesMap = notesMap.toMutableMap().also { it[char.name] = noteText } }
                                AppToast.show(ctx, "备注已保存", Toast.LENGTH_SHORT)
                            }) { Text("保存", color = LocalAppColors.current.accent, style = MaterialTheme.typography.bodySmall) }
                        }
                    } else if (noteText.isNotBlank()) {
                        Surface(shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(noteText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, 
                                modifier = Modifier.padding(12.dp).fillMaxWidth())
                        }
                    } else {
                        Surface(shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(AppRadius.sm)).clickable { isEditingNote = true }) {
                            Text("添加备注", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(12.dp).fillMaxWidth())
                        }
                    }

                    // World books (character-specific) — two-level like regex
                    Spacer(modifier = Modifier.height(24.dp))
                    var wbSectionExpanded by remember { mutableStateOf(false) }
                    Surface(
                        shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(AppRadius.sm))
                    ) {
                        // Header and entries run edge to edge, with the inset applied inside
                        // the clickable: padding outside it shrinks the ripple, so the touch
                        // feedback covers only part of the card.
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = AppDimens.controlHeight)
                                    .clip(RoundedCornerShape(AppRadius.sm))
                                    .rowPressable(onClick = { wbSectionExpanded = !wbSectionExpanded })
                                    .padding(horizontal = 12.dp)
                                    .heightIn(min = AppDimens.controlHeight),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Public, null, tint = LocalAppColors.current.accent, modifier = Modifier.size(AppDimens.iconSm))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("世界书", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = LocalAppColors.current.accent)
                                Spacer(modifier = Modifier.weight(1f))
                                if (char.worldBooks.isNotEmpty()) Text("${char.worldBooks.size} 本", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.width(4.dp))
                                ExpandChevron(
                                    expanded = wbSectionExpanded, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AppDimens.iconMd)
                                )
                            }
                            AnimatedVisibility(visible = wbSectionExpanded, enter = motion.enterExpand(), exit = motion.exitShrink()) {
                                if (char.worldBooks.isEmpty()) {
                                    Text("暂无", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp))
                                } else {
                                    Column(modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)) {
                                        char.worldBooks.forEach { wb ->
                                            var wbExpanded by remember { mutableStateOf(false) }
                                            Surface(
                                                shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                                                // Modifier.clickable rather than Surface(onClick): the clickable
                                                // overload draws Material's own ripple, which grows into a disc
                                                // behind this card once it is expanded.
                                                modifier = Modifier.fillMaxWidth()
                                                    .clip(RoundedCornerShape(AppRadius.sm))
                                                    .rowPressable(onClick = { wbExpanded = !wbExpanded })
                                            ) {
                                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(wb.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                                                            modifier = Modifier.weight(1f))
                                                        if (wb.origin.isNotBlank()) Text(wb.origin, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        if (wb.entryCount > 0) Text("  ${wb.entryCount} 条目", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        ExpandChevron(
                                                            expanded = wbExpanded, contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AppDimens.iconSm)
                                                        )
                                                    }
                                                    AnimatedVisibility(visible = wbExpanded, enter = motion.enterExpand(), exit = motion.exitShrink()) {
                                                        if (wb.entries.isNotEmpty()) {
                                                            Column(modifier = Modifier.padding(top = 8.dp)) {
                                                                wb.entries.forEach { entry ->
                                                                    var entryExpanded by remember { mutableStateOf(false) }
                                                                    Surface(
                                                                        shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                                                                        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)
                                                                            .clip(RoundedCornerShape(AppRadius.sm))
                                                                            .rowPressable(onClick = { entryExpanded = !entryExpanded })
                                                                    ) {
                                                                        Column(modifier = Modifier.padding(8.dp)) {
                                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                                Text(entry.comment, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                                    modifier = Modifier.weight(1f))
                                                                                ExpandChevron(
                                                                                    expanded = entryExpanded, contentDescription = null,
                                                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AppDimens.iconSm)
                                                                                )
                                                                            }
                                                                            AnimatedVisibility(visible = entryExpanded, enter = motion.enterExpand(), exit = motion.exitShrink()) {
                                                                                Column(modifier = Modifier.padding(top = 4.dp)) {
                                                                                    if (entry.keys.isNotEmpty() || entry.secondaryKeys.isNotEmpty()) {
                                                                                        val allKeys = entry.keys + entry.secondaryKeys
                                                                                        Text(allKeys.joinToString(", "), style = MaterialTheme.typography.labelSmall,
                                                                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                                                        Spacer(modifier = Modifier.height(4.dp))
                                                                                    }
                                                                                    if (entry.content.isNotBlank()) {
                                                                                        Text(entry.content.take(300), style = MaterialTheme.typography.labelSmall,
                                                                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                                                    }
                                                                                }
                                                                            }
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                        } else {
                                                            Text("无条目数据", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                modifier = Modifier.padding(top = 8.dp))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Regex (character-specific, from card) — two-level like world books
                    Spacer(modifier = Modifier.height(24.dp))
                    if (char.helperScripts.isNotEmpty()) {
                        var helperExpanded by remember { mutableStateOf(false) }
                        Surface(
                            shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(AppRadius.sm))
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = AppDimens.controlHeight)
                                        .clip(RoundedCornerShape(AppRadius.sm))
                                        .rowPressable(onClick = { helperExpanded = !helperExpanded })
                                        .padding(horizontal = 12.dp)
                                        .heightIn(min = AppDimens.controlHeight),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.Extension, null, tint = LocalAppColors.current.accent, modifier = Modifier.size(AppDimens.iconSm))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("核心助手脚本", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = LocalAppColors.current.accent)
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text("${char.helperScripts.size} 个", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    ExpandChevron(
                                        expanded = helperExpanded, contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AppDimens.iconMd)
                                    )
                                }
                                AnimatedVisibility(visible = helperExpanded, enter = motion.enterExpand(), exit = motion.exitShrink()) {
                                    Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
                                        char.helperScripts.forEach { hs ->
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                            ) {
                                                Text(hs.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.weight(1f))
                                                Text(
                                                    if (hs.enabled) "启用" else "关闭",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    var regexExpanded by remember { mutableStateOf(false) }
                    Surface(
                        shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(AppRadius.sm))
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = AppDimens.controlHeight)
                                    .clip(RoundedCornerShape(AppRadius.sm))
                                    .rowPressable(onClick = { regexExpanded = !regexExpanded })
                                    .padding(horizontal = 12.dp)
                                    .heightIn(min = AppDimens.controlHeight),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Code, null, tint = LocalAppColors.current.accent, modifier = Modifier.size(AppDimens.iconSm))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("正则", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = LocalAppColors.current.accent)
                                Spacer(modifier = Modifier.weight(1f))
                                if (char.regexScripts.isNotEmpty()) Text("${char.regexScripts.size} 个", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(modifier = Modifier.width(4.dp))
                                ExpandChevron(
                                    expanded = regexExpanded, contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AppDimens.iconMd)
                                )
                            }
                            AnimatedVisibility(visible = regexExpanded, enter = motion.enterExpand(), exit = motion.exitShrink()) {
                                if (char.regexScripts.isEmpty()) {
                                    Text("暂无", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp))
                                } else {
                                    Column(modifier = Modifier.padding(top = 8.dp, bottom = 12.dp)) {
                                        char.regexScripts.forEach { rs ->
                                            var rsExpanded by remember { mutableStateOf(false) }
                                            Surface(
                                                shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                                                modifier = Modifier.fillMaxWidth()
                                                    .clip(RoundedCornerShape(AppRadius.sm))
                                                    .rowPressable(onClick = { rsExpanded = !rsExpanded })
                                            ) {
                                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Text(rs.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface,
                                                            modifier = Modifier.weight(1f))
                                                        if (!rs.enabled) Text("关闭", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                        if (!rsExpanded && rs.findRegex.isNotBlank())
                                                            Text(rs.findRegex.take(12) + if (rs.findRegex.length > 12) "…" else "",
                                                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                                        ExpandChevron(
                                                            expanded = rsExpanded, contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AppDimens.iconSm)
                                                        )
                                                    }
                                                    AnimatedVisibility(visible = rsExpanded, enter = motion.enterExpand(), exit = motion.exitShrink()) {
                                                        Column(modifier = Modifier.padding(top = 8.dp)) {
                                                            if (rs.findRegex.isNotBlank()) {
                                                                Text("匹配", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                                Text(rs.findRegex, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                            }
                                                            if (rs.replaceString.isNotBlank()) {
                                                                Spacer(modifier = Modifier.height(8.dp))
                                                                Text("替换", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                                Text(rs.replaceString.take(200), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Chat & Group sessions only exist for installed cards.
                    if (char.imported) {
                        // Chat & Group sessions
                        Spacer(modifier = Modifier.height(24.dp))
                        var chatFiles by remember { mutableStateOf(listOf<File>()) }
                        var groupNames by remember { mutableStateOf(listOf<String>()) }
                        LaunchedEffect(char.fsName) {
                            withContext(Dispatchers.IO) {
                                val coreDir = AssetExtractor.getCoreDir(ctx)
                                val chatsDir = File(coreDir, "data/default-user/chats/${char.fsName}")
                                chatFiles = if (chatsDir.exists()) {
                                    chatsDir.listFiles()?.filter { it.isFile && it.extension == "jsonl" }
                                        ?.sortedByDescending { it.lastModified() } ?: emptyList()
                                } else emptyList()
                                val groupsDir = File(coreDir, "data/default-user/groups")
                                groupNames = if (groupsDir.exists()) {
                                    groupsDir.listFiles()?.filter { it.isFile && it.extension == "json" }
                                        ?.mapNotNull { f ->
                                            try {
                                                val json = JSONObject(f.readText())
                                                val members = json.optJSONArray("members") ?: return@mapNotNull null
                                                // Members are listed by avatar file name, with the extension,
                                                // while a card is known here by its bare name: compared as
                                                // written the two never match, and every chat reported zero groups.
                                                val memberKeys = (0 until members.length()).mapNotNull { i ->
                                                    val raw = members.opt(i)
                                                    val value = when (raw) {
                                                        is String -> raw
                                                        is JSONObject -> raw.optString("avatar")
                                                            .ifBlank { raw.optString("name") }
                                                        else -> ""
                                                    }
                                                    value.takeIf { it.isNotBlank() }?.substringBeforeLast('.')
                                                }
                                                val matched = memberKeys.any {
                                                    it.equals(char.name, ignoreCase = true) ||
                                                        it.equals(char.fsName, ignoreCase = true)
                                                }
                                                if (matched) json.optString("name", f.nameWithoutExtension) else null
                                            } catch (_: Exception) { null }
                                        } ?: emptyList()
                                } else emptyList()
                            }
                        }
                        var chatSectionExpanded by remember { mutableStateOf(false) }
                        Surface(shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(AppRadius.sm))) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = AppDimens.controlHeight)
                                        .clip(RoundedCornerShape(AppRadius.sm))
                                        .rowPressable(onClick = { chatSectionExpanded = !chatSectionExpanded })
                                        .padding(horizontal = 12.dp)
                                        .heightIn(min = AppDimens.controlHeight),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.Chat, null, tint = LocalAppColors.current.accent, modifier = Modifier.size(AppDimens.iconSm))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("聊天记录", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = LocalAppColors.current.accent)
                                    Spacer(modifier = Modifier.weight(1f))
                                    Text("${chatFiles.size} 个聊天，${groupNames.size} 个群聊", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(modifier = Modifier.width(4.dp))
                                    ExpandChevron(
                                        expanded = chatSectionExpanded,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(AppDimens.iconMd),
                                    )
                                }
                                AnimatedVisibility(visible = chatSectionExpanded, enter = motion.enterExpand(), exit = motion.exitShrink()) {
                                    Column(modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
                                        val dateFmt = remember { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault()) }
                                        if (groupNames.isNotEmpty()) {
                                            Text("群聊", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            Spacer(modifier = Modifier.height(4.dp))
                                            groupNames.forEach { gName ->
                                                Surface(shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(12.dp)) {
                                                        Icon(Icons.Outlined.People, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AppDimens.iconSm))
                                                        Spacer(modifier = Modifier.width(8.dp))
                                                        Text(gName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                                    }
                                                }
                                            }
                                            Spacer(modifier = Modifier.height(12.dp))
                                        }
                                        Text("聊天", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        if (chatFiles.isEmpty()) {
                                            Text("暂无聊天记录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp))
                                        } else {
                                            chatFiles.forEach { file ->
                                                val sizeStr = com.tavern.app.util.FormatUtils.fileSize(file.length())
                                                val dateStr = remember(file.lastModified()) { dateFmt.format(java.util.Date(file.lastModified())) }
                                                val chatDir = file.parentFile?.absolutePath ?: ""
                                                val relPath = "data/default-user/chats/${char.fsName}/${file.name}"
                                                val canNavigate = File(chatDir).exists()
                                                Surface(shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                                    Column(modifier = Modifier.padding(12.dp)) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Icon(Icons.Outlined.Description, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(AppDimens.iconSm))
                                                            Spacer(modifier = Modifier.width(8.dp))
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(file.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                                                                Text(relPath, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                            }
                                                            if (canNavigate) {
                                                                TextButton(onClick = { onNavigateToFiles(chatDir) },
                                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                                                                    Icon(Icons.Outlined.FolderOpen, null, tint = LocalAppColors.current.accent, modifier = Modifier.size(AppDimens.iconSm))
                                                                    Spacer(modifier = Modifier.width(4.dp))
                                                                    Text("跳转", style = MaterialTheme.typography.labelSmall, color = LocalAppColors.current.accent)
                                                                }
                                                            }
                                                            TextButton(onClick = {
                                                                pendingChatFile = file
                                                                chatExportLauncher.launch(file.nameWithoutExtension + ".jsonl")
                                                            }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                                                                Icon(Icons.Outlined.Download, null, tint = LocalAppColors.current.accent, modifier = Modifier.size(AppDimens.iconSm))
                                                                Spacer(modifier = Modifier.width(4.dp))
                                                                Text("导出", style = MaterialTheme.typography.labelSmall, color = LocalAppColors.current.accent)
                                                            }
                                                        }
                                                        Spacer(modifier = Modifier.height(4.dp))
                                                        Text("$sizeStr，修改：$dateStr", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // An undeployed library version can be switched into the core;
                    // the deploy action replaces the core copy under the folder name.
                    if (!char.imported && char.libraryId.isNotBlank()) {
                        Spacer(modifier = Modifier.height(24.dp))
                        SurfaceActionButton(
                            text = "部署到核心（可聊天）",
                            icon = Icons.Outlined.Add,
                            onClick = {
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        val coreDir = AssetExtractor.getCoreDir(ctx)
                                        val card = loadLibrary(ctx, coreDir).firstOrNull { it.id == char.libraryId }
                                        val version = card?.versions?.firstOrNull { it.id == char.libraryVersionId }
                                        if (card == null || version == null) false
                                        else deployVersion(ctx, card, version, coreDir)
                                    }
                                    AppToast.show(
                                        ctx,
                                        if (ok) "已部署到核心，刷新后可以聊天" else "部署失败",
                                        Toast.LENGTH_SHORT
                                    )
                                    if (ok) {
                                        com.tavern.app.webview.TavernRefresh.request()
                                        onRefresh()
                                        onDismiss()
                                    }
                                }
                            },
                        )
                    }

                    // Export — real export (SAF, user picks destination), placed above the delete button.
                    Spacer(modifier = Modifier.height(24.dp))
                    Box {
                        SurfaceActionButton(
                            text = "导出角色卡",
                            icon = Icons.Outlined.Download,
                            onClick = { showExportMenu = true },
                        )
                        DropdownMenu(
                            expanded = showExportMenu,
                            onDismissRequest = { showExportMenu = false },
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            DropdownMenuItem(
                                text = { Text("导出为 JSON") },
                                leadingIcon = { Icon(Icons.Outlined.Description, null, modifier = Modifier.size(AppDimens.iconMd)) },
                                onClick = {
                                    showExportMenu = false
                                    pendingExport = null
                                    jsonExportLauncher.launch("${char.name}.json")
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("导出为 PNG（含角色数据）") },
                                leadingIcon = { Icon(Icons.Outlined.Image, null, modifier = Modifier.size(AppDimens.iconMd)) },
                                onClick = {
                                    showExportMenu = false
                                    pendingExport = null
                                    pngExportLauncher.launch("${char.name}.png")
                                }
                            )
                        }
                    }

                    // Delete
                    Spacer(modifier = Modifier.height(12.dp))
                    DestructiveButton(
                        // The verb has to match what the button does: a library version leaves the
                        // core and stays in the library, a core-only card is deleted.
                        text = if (char.libraryId.isNotBlank()) "取消部署" else "删除此角色卡",
                        icon = Icons.Outlined.DeleteForever,
                        onClick = { showDeleteConfirm = true },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}


// SAF export result: write the character JSON/PNG to the user-picked uri.
private suspend fun handleExportResult(
    uri: android.net.Uri?,
    kind: String,
    char: CharCardInfo,
    ctx: android.content.Context
) {
    if (uri == null) return
    val ok = withContext(Dispatchers.IO) {
        try {
            ctx.contentResolver.openOutputStream(uri)?.use { out ->
                if (kind == "json") {
                    val json = cardJsonOf(File(char.avatarPath))
                    out.write((if (json != null) json.toString(2) else "{}").toByteArray(Charsets.UTF_8))
                } else {
                    File(char.avatarPath).inputStream().use { it.copyTo(out) }
                }
            } != null
        } catch (_: Exception) { false }
    }
    AppToast.show(ctx, if (ok) "已导出 ${char.name}.$kind" else "导出失败", Toast.LENGTH_SHORT)
}

/**
 * Core-side cleanup when a card goes away: chats, orphaned world books and the
 * character-scoped settings (world info rows, regex allow-list, helper switches).
 * Returns (delete errors, whether the settings file was touched).
 */
private suspend fun purgeCardFromCoreState(
    ctx: android.content.Context,
    char: CharCardInfo,
    coreDir: File,
): Pair<Int, Boolean> {
    var delErrors = 0
    var selectionTouched = false
    val charsDir = File(coreDir, "data/default-user/characters")
    val coreFile = char.coreFileName.takeIf { it.isNotBlank() }?.let { File(charsDir, it) }
    // The card's own world bindings, read before the file is gone. They decide
    // which world books become orphans.
    val boundWorlds = mutableSetOf<String>()
    runCatching {
        val cardJson = cardJsonOf(File(char.avatarPath))
        if (cardJson != null) {
            when (val world = cardData(cardJson).optJSONObject("extensions")?.opt("world")) {
                is String -> if (world.isNotBlank()) boundWorlds.add(world)
                is JSONArray -> for (i in 0 until world.length()) boundWorlds.add(world.optString(i))
            }
            cardData(cardJson).optJSONObject("character_book")
                ?.optString("name")?.takeIf { it.isNotBlank() }?.let { boundWorlds.add(it) }
        }
    }
    val worldCandidates = (boundWorlds + char.worldBooks.map { it.name })
        .filter { it.isNotBlank() }
        .toSet()

    // Chats live in chats/<character name>/, which is not always the avatar file
    // name — default_Seraphina.png keeps its chats in chats/Seraphina/.
    val chatsDir = File(coreDir, "data/default-user/chats")
    listOf(char.name, char.fsName).distinct().forEach { label ->
        val dir = File(chatsDir, label)
        if (dir.exists() && !dir.deleteRecursively() && dir.exists()) delErrors++
    }

    // World books only this card referred to. The core never removes world
    // files, so a card carrying its own book would leave the file behind;
    // anything another card names, or that is selected globally, is kept.
    val deletedLabels = setOf(
        char.name,
        char.fsName,
        coreFile?.name ?: "",
        coreFile?.nameWithoutExtension ?: ""
    ).filter { it.isNotBlank() }.toSet()
    if (coreFile != null) {
        val orphans = orphanedWorldBooks(coreDir, coreFile, worldCandidates, deletedLabels)
        orphans.forEach { if (!it.delete()) delErrors++ }
    }

    // Character-scoped state the tavern keeps outside the card: world info rows,
    // regex allow-list, TavernHelper switches and regex already imported from it.
    val regexNames = char.regexScripts.map { it.name }.filter { it.isNotBlank() }.toSet()
    selectionTouched = runCatching {
        val settingsFile = File(coreDir, "data/default-user/settings.json")
        if (!settingsFile.isFile) return@runCatching false
        val settingsJson = JSONObject(settingsFile.readText())
        if (!purgeCardState(settingsJson, deletedLabels, regexNames)) {
            return@runCatching false
        }
        settingsFile.writeText(settingsJson.toString(2))
        true
    }.getOrDefault(false)
    return delErrors to selectionTouched
}
@Composable
internal fun RenameVersionDialog(
    version: LibraryVersion,
    cardId: String,
    ctx: android.content.Context,
    onDismiss: () -> Unit,
    onRenamed: () -> Unit,
) {
    var text by remember { mutableStateOf(version.name) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape,
        title = { Text("重命名版本", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    "改名只影响仓库里的显示；已部署的卡在核心中保持原名。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("版本名称") },
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val ok = renameVersion(ctx, cardId, version.id, text.trim())
                AppToast.show(ctx, if (ok) "已重命名" else "重命名失败：名称无效", Toast.LENGTH_SHORT)
                if (ok) onRenamed() else onDismiss()
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
/** Types the free-form version label (v1.1, 2.0.0…) shown under the version row. */
@Composable
internal fun EditVersionLabelDialog(
    version: LibraryVersion,
    cardId: String,
    ctx: android.content.Context,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    var text by remember { mutableStateOf(version.version) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = AppPanelShape,
        title = { Text("编辑版本号", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    "写在版本下面的备注，例如 v1.1、2.0.0。留空就不显示。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("版本号") },
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                setVersionLabel(ctx, cardId, version.id, text)
                AppToast.show(ctx, "已保存", Toast.LENGTH_SHORT)
                onSaved()
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

/**
 * Offered right after an import: tag the new version here, or skip and leave
 * the subtitle blank until the user writes it from the folder menu.
 */
// Zip is listed twice because pickers report archives as either type depending on
// the provider, and a card archive is the one format worth accepting wholesale.
/** Picks another card folder as the destination for a moved version. */
@Composable
internal fun MoveVersionDialog(
    version: LibraryVersion,
    sourceCard: LibraryCard,
    allCards: List<LibraryCard>,
    ctx: android.content.Context,
    onDismiss: () -> Unit,
    onMoved: () -> Unit,
) {
    val targets = allCards.filter { it.id != sourceCard.id }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = AppPanelShape,
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.92f).dialogEnter()
        ) {
            Column(modifier = Modifier.padding(vertical = AppSpacing.md)) {
                Text(
                    "移动「${version.name}」到",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = AppSpacing.lg)
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (targets.isEmpty()) {
                    Text(
                        "没有其他角色卡文件夹可移动",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpacing.lg)
                    )
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(targets.size) { index ->
                            val target = targets[index]
                            ListRow(
                                icon = Icons.Outlined.Face,
                                title = target.name,
                                subtitle = "${target.versions.size} 个版本",
                                onClick = {
                                    val ok = moveVersion(ctx, sourceCard.id, version.id, target.id)
                                    AppToast.show(ctx, if (ok) "已移动到「${target.name}」" else "移动失败", Toast.LENGTH_SHORT)
                                    if (ok) onMoved() else onDismiss()
                                }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("取消") }
                }
            }
        }
    }
}
@Composable
internal fun DeleteVersionConfirmDialog(
    version: LibraryVersion,
    card: LibraryCard,
    ctx: android.content.Context,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
) {
    ConfirmDialog(
        title = "删除版本",
        message = "删除版本「${version.name}」？\n\n" +
            if (version.imported) "该版本已部署，核心中的卡与缩略图也会一并清理。" else "该版本未部署，仅从仓库移除。",
        confirmText = "删除",
        dismissText = "取消",
        onConfirm = {
            val ok = removeVersion(ctx, card, version, AssetExtractor.getCoreDir(ctx))
            AppToast.show(ctx, if (ok) "已删除" else "删除失败", Toast.LENGTH_SHORT)
            if (ok) onDeleted() else onDismiss()
        },
        onDismiss = onDismiss
    )
}
