package com.tavern.app.console.pages

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.tavern.app.backup.BackupEntry
import com.tavern.app.console.ConsoleViewModel
import com.tavern.app.console.SettingsState
import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.DialogConfirmButton
import com.tavern.app.console.components.DialogDismissButton
import com.tavern.app.console.components.PageScaffold
import com.tavern.app.console.components.RoundedProgressBar
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.components.SectionLabel
import com.tavern.app.console.components.SoftActionButton
import com.tavern.app.console.components.appTextFieldColors
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LogColors
import com.tavern.app.util.AppToast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BackupScreen(
    viewModel: ConsoleViewModel,
    onBack: () -> Unit,
    onNavigate: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val progress by viewModel.backupProgress.collectAsState()
    val phase by viewModel.backupPhase.collectAsState()
    val log by viewModel.backupLog.collectAsState()
    val result by viewModel.backupResult.collectAsState()
    var showConfirm by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var renameTargetEntry by remember { mutableStateOf<BackupEntry?>(null) }
    var pendingScope by remember { mutableStateOf(com.tavern.app.backup.AutoBackupWorker.getScope(context)) }
    // The picker is a separate activity: when it returns, the form no longer knows that the tap
    // which opened it was the start button, so that intent has to outlive the round trip.
    var pendingStartAfterGrant by remember { mutableStateOf(false) }
    var location by remember { mutableStateOf(SettingsState.backupLocation()) }
    var publicName by remember { mutableStateOf<String?>(null) }
    var showLocationDialog by remember { mutableStateOf(false) }
    var savedTrees by remember { mutableStateOf(SettingsState.backupTreeLocations(context)) }
    var currentTree by remember { mutableStateOf(SettingsState.backupTreeUri(context)) }
    val appColors = LocalAppColors.current

    LaunchedEffect(Unit) {
        // The document provider is a binder call: on the main thread it showed up as the page
        // hitching on the way in, before anything had been drawn.
        val activeName = withContext(Dispatchers.IO) {
            runCatching {
                viewModel.backupManager.publicTreeUri()?.let { uri ->
                    androidx.documentfile.provider.DocumentFile.fromTreeUri(context, uri)?.name
                }
            }.getOrNull()
        }
        publicName = activeName
        // An archive from before the list existed has one folder and no entry for it: the active
        // one becomes the first entry, so the picker does not open on an empty list.
        if (SettingsState.backupTreeLocations(context).isEmpty()) {
            SettingsState.backupTreeUri(context).takeIf { it.isNotBlank() }?.let { uri ->
                if (activeName != null) {
                    SettingsState.rememberBackupTree(context, uri, activeName)
                    savedTrees = SettingsState.backupTreeLocations(context)
                }
            }
        }
    }

    val publicFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) {
            pendingStartAfterGrant = false
            AppToast.show(context, "未选择公共备份文件夹", Toast.LENGTH_SHORT)
        } else {
            try {
                viewModel.backupManager.persistTreePermission(uri)
                val name = runCatching {
                    androidx.documentfile.provider.DocumentFile.fromTreeUri(context, uri)?.name
                }.getOrNull().orEmpty()
                SettingsState.rememberBackupTree(context, uri.toString(), name)
                savedTrees = SettingsState.backupTreeLocations(context)
                SettingsState.setBackupLocation(context, "public")
                viewModel.invalidateBackupCache()
                location = "public"
                publicName = name
                currentTree = uri.toString()
                // The grant was the only thing standing between the reader and the backup, so the
                // backup that asked for it runs now instead of waiting to be asked for again.
                if (pendingStartAfterGrant) {
                    pendingStartAfterGrant = false
                    viewModel.startBackup("1.0.0", pendingScope)
                }
            } catch (e: Exception) {
                AppToast.show(context, "无法保存目录授权：${e.message}", Toast.LENGTH_LONG)
            }
        }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) {
        // Keep an in-flight operation's state intact if the user returns here
        // via the top-bar pill mid-backup; only clear stale results.
        if (viewModel.backupState.value !is ConsoleViewModel.OpState.Running) {
            viewModel.clearBackupState()
        }
    }
    LaunchedEffect(log.size) { if (log.isNotEmpty()) listState.animateScrollToItem(log.size) }

    PageScaffold(title = "创建备份", onBack = onBack) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (progress == null && result == null) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    SectionLabel("手动备份")
                    Text(
                        text = "备份会打包下面选中的内容，存放在「位置」里的目录。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpacing.lg),
                    )

                    GroupLabel("内容")
                    BackupScopeSection(
                        scope = pendingScope,
                        onBg = MaterialTheme.colorScheme.onBackground,
                        muted = MaterialTheme.colorScheme.onSurfaceVariant,
                        // The automatic backup page reads the same stored choice, so a switch set
                        // here has to reach the worker or the next scheduled copy ignores it.
                        onChange = { scope ->
                            pendingScope = scope
                            com.tavern.app.backup.AutoBackupWorker.setScope(context, scope)
                        },
                    )

                    GroupLabel("位置")
                    ListRow(
                        icon = Icons.Outlined.Folder,
                        title = when {
                            location == "private" -> "应用私有目录"
                            publicName.isNullOrBlank() -> "公共目录，未授权"
                            else -> "公共目录，$publicName"
                        },
                        subtitle = "备份保存在这个目录",
                        onClick = { showLocationDialog = true },
                    )

                }
                // Pinned: the list of what gets packed runs past one screen, and the action that
                // starts it should not be something to scroll for after reading it.
                Spacer(modifier = Modifier.height(AppSpacing.md))
                SoftActionButton(
                    text = "开始备份",
                    onClick = { showConfirm = true },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.page)
                )
                Spacer(modifier = Modifier.height(AppSpacing.lg))
            } else {
                Column(modifier = Modifier.fillMaxSize().padding(horizontal = AppSpacing.page)) {
                val isDone = result != null && result!!.isSuccess
                val (current, total) = progress ?: (0 to 0)
                val percent = if (isDone) 100 else if (total > 0) (current * 100 / total) else 0
                val barColor = if (isDone) appColors.success else appColors.accent

                Text(
                    text = if (isDone) "备份已完成" else phase.ifEmpty { "正在备份" },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (isDone) {
                    result!!.getOrNull()?.let { entry ->
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            text = entry.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.clickable {
                                renameTargetEntry = entry
                                renameText = entry.name.removeSuffix(".zip")
                                showRenameDialog = true
                            }
                        )
                        Text(
                            text = "${com.tavern.app.util.FormatUtils.fileSize(entry.sizeBytes)}，" +
                                SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(entry.lastModified)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "文件名可重命名",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = AppAlpha.onSurfaceSecondary)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(AppSpacing.sm))
                RoundedProgressBar(
                    progress = percent / 100f,
                    modifier = Modifier.fillMaxWidth(),
                    color = barColor
                )
                if (!isDone && total > 0) {
                    Spacer(modifier = Modifier.height(AppSpacing.xs))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "$percent%  ($current/$total)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        // Between files, not inside one: the copy stops at the next boundary and the
                        // archive it was writing is discarded rather than published half-written.
                        TextButton(onClick = { com.tavern.app.backup.BackupState.requestCancel() }) {
                            Text("取消备份")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(AppSpacing.md))
                Surface(
                    shape = AppCardShape,
                    color = LogColors.Plate,
                    modifier = Modifier.fillMaxWidth().weight(1f)
                ) {
                    LazyColumn(state = listState, modifier = Modifier.padding(AppSpacing.md)) {
                        val lines = log.ifEmpty { listOf("等待中") }
                        items(lines) { line ->
                            Text(
                                text = line,
                                color = LogColors.Default,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        item {
                            Text(
                                text = "> _",
                                color = LogColors.Success,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(AppSpacing.md))
                if (result != null) {
                    result!!.fold(
                        onSuccess = {
                            SoftActionButton(text = "返回控制台", onClick = onBack, modifier = Modifier.fillMaxWidth())
                        },
                        onFailure = { e ->
                            // Stopping on request is not a failure, and calling it one made the
                            // reader look for a problem that does not exist. The partial archive
                            // is deleted either way, which is what the second line says.
                            val cancelled = e.message == com.tavern.app.backup.BackupState.CANCELLED_MESSAGE
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!cancelled) {
                                        Icon(
                                            imageVector = Icons.Outlined.Warning,
                                            contentDescription = null,
                                            tint = appColors.error,
                                            modifier = Modifier.size(AppDimens.iconSm)
                                        )
                                        Spacer(modifier = Modifier.width(AppSpacing.xs))
                                    }
                                    Text(
                                        text = if (cancelled) "已取消备份" else "备份失败：${e.message}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (cancelled) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            appColors.error
                                        }
                                    )
                                }
                                if (cancelled) {
                                    Text(
                                        text = "这次写到一半的文件已删除，没有留下不完整的备份。",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = AppSpacing.xs)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(AppSpacing.sm))
                            SoftActionButton(
                                text = "重试",
                                onClick = {
                                    viewModel.clearBackupState()
                                    viewModel.startBackup()
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    )
                }
                Spacer(modifier = Modifier.height(AppSpacing.md))
            }
        }
    }
        }

    if (showRenameDialog && renameTargetEntry != null) {
        AppAlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("重命名备份", style = MaterialTheme.typography.titleMedium) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("备份名称") },
                    singleLine = true,
                    colors = appTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                DialogConfirmButton(text = "确定", onClick = {
                    renameTargetEntry?.let { entry ->
                        if (renameText.isNotBlank()) {
                            // The entry addresses the file by its SAF document id, which
                            // stops resolving once the name changes, so the finished panel
                            // is dropped instead of pointing at a document that is gone.
                            val finalName = if (renameText.endsWith(".zip", ignoreCase = true)) {
                                renameText
                            } else {
                                "$renameText.zip"
                            }
                            if (viewModel.backupManager.renameBackup(entry, renameText)) {
                                AppToast.show(context, "已改名为 $finalName", Toast.LENGTH_SHORT)
                                viewModel.clearBackupState()
                            } else {
                                AppToast.show(context, "此处不支持重命名，请到文件管理器中修改", Toast.LENGTH_LONG)
                            }
                            viewModel.invalidateBackupCache()
                        }
                    }
                    showRenameDialog = false
                })
            },
            dismissButton = { DialogDismissButton(onClick = { showRenameDialog = false }) },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = AppPanelShape
        )
    }

    // Switching between granted folders. The permission is re-taken every time: it can be gone
    // while the uri is still in the list, and silently writing nowhere is worse than asking again.
    fun useTree(uri: String) {
        if (!viewModel.backupManager.selectTree(uri)) {
            AppToast.show(context, "这个文件夹的授权已失效，请重新添加", Toast.LENGTH_LONG)
            SettingsState.forgetBackupTree(context, uri)
            savedTrees = SettingsState.backupTreeLocations(context)
            return
        }
        viewModel.invalidateBackupCache()
        location = "public"
        currentTree = uri
        publicName = savedTrees.firstOrNull { it.first == uri }?.second
        showLocationDialog = false
    }

    if (showLocationDialog) {
        BackupLocationDialog(
            title = "备份位置",
            location = location,
            savedTrees = savedTrees,
            currentTree = currentTree,
            onDismiss = { showLocationDialog = false },
            onPrivate = {
                SettingsState.setBackupLocation(context, "private")
                location = "private"
                showLocationDialog = false
            },
            onSelectTree = { useTree(it) },
            onRemoveTree = { uri ->
                SettingsState.forgetBackupTree(context, uri)
                savedTrees = SettingsState.backupTreeLocations(context)
                // Removing the folder in use leaves nothing to write to, so the location falls
                // back instead of pointing at a grant that is no longer remembered.
                if (location == "public" && uri == currentTree) {
                    SettingsState.setBackupLocation(context, "private")
                    location = "private"
                }
            },
            onAddFolder = {
                showLocationDialog = false
                publicFolderPicker.launch(null)
            },
        )
    }

    if (showConfirm) {
        // The page is the only place these two are chosen. Repeating the form here asked the
        // reader to pick twice, and the dialog's own copy could disagree with the page's.
        AppAlertDialog(
            onDismissRequest = { showConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = AppPanelShape,
            title = { Text("创建备份", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(Modifier.fillMaxWidth()) {
                    // The risk branch keeps the warning icon, not a red plate: a filled red
                    // banner in a dialog reads as an alarm bolted onto the form, and the
                    // sentence underneath already says what the risk is.
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(AppRadius.sm),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
                            // Centred against the whole sentence, not against its first line: a
                            // two-line note with a mark beside line one reads as two separate
                            // things, and the mark looks like it belongs to the first only.
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (pendingScope.apiKeys) Icons.Outlined.Warning else Icons.Outlined.Info,
                                contentDescription = null,
                                // A warning is the same red everywhere in the app; the note case
                                // keeps the neutral grey because it reports nothing wrong.
                                tint = if (pendingScope.apiKeys) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(AppDimens.iconSm),
                            )
                            Spacer(modifier = Modifier.width(AppSpacing.sm))
                            Text(
                                text = if (pendingScope.apiKeys) {
                                    "备份里可能有 API key 与聊天记录等敏感内容，文件是明文 zip，请妥善保管。"
                                } else {
                                    "不包含 API key，其余选中的内容照常写入。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(AppSpacing.lg))
                    SectionLabel("保存位置", horizontalInset = 0.dp)
                    Text(
                        text = locationSummary(location, publicName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )

                    Spacer(Modifier.height(AppSpacing.md))
                    SectionLabel("备份内容", horizontalInset = 0.dp)
                    Text(
                        text = pendingScope.selectedTitles().joinToString("、")
                            .ifEmpty { "一项都没选" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            confirmButton = {
                // A dialog action is a label, not a boxed button: every other dialog in the app
                // commits with coloured text, and the one framed control made this the dialog
                // that looked like it belonged to a different app.
                DialogConfirmButton(
                    text = "开始备份",
                    onClick = {
                        showConfirm = false
                        if (location == "public" && !viewModel.backupManager.hasPublicTreePermission()) {
                            pendingStartAfterGrant = true
                            publicFolderPicker.launch(null)
                        } else {
                            SettingsState.setBackupLocation(context, location)
                            viewModel.startBackup("1.0.0", pendingScope)
                        }
                    }
                )
            },
            dismissButton = {
                DialogDismissButton(onClick = { showConfirm = false })
            }
        )
    }
}

/**
 * Where the archive goes, in the same words the page's location row uses. The private folder is
 * the only choice with a cost, and the confirmation is the last place that cost can be read.
 */
private fun locationSummary(location: String, publicName: String?): String = when {
    location != "public" -> "应用私有目录，卸载应用会一并删除"
    publicName.isNullOrBlank() -> "公共目录，尚未选择文件夹"
    else -> "公共目录，$publicName"
}

/**
 * A heading for one group inside a section. The page is divided into two sections, and the
 * groups under them sit one level down: at the section's own size the four headings would read
 * as four sections of equal weight.
 */
@Composable
private fun GroupLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            start = AppSpacing.lg,
            end = AppSpacing.lg,
            top = AppSpacing.lg,
            bottom = AppSpacing.sm,
        ),
    )
}
