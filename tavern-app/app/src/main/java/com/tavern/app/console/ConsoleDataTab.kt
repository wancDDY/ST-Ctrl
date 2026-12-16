package com.tavern.app.console

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.documentfile.provider.DocumentFile
import com.tavern.app.console.pages.BackupLocationDialog
import com.tavern.app.console.components.ListGroup
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.components.SectionLabel
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.util.AppToast
import com.tavern.app.util.FormatUtils

// Data tab. The folder grant is shown as its own entry so it can be inspected
// and changed at any time, not only during the first backup.

/**
 * What the grant row read last time.
 *
 * Reading the folder name goes through the document provider, so it cannot be done during
 * composition. Starting from null made the row paint the unauthorized label for a frame and then
 * settle on the folder's name — the tab looked like it had lost and regained the grant every time
 * it opened. The grant only changes when the reader picks a folder, and that path updates this too.
 */
private object FolderGrant {
    var name: String? = null
    var granted: Boolean? = null
}

@Composable
fun ConsoleDataTab(
    viewModel: ConsoleViewModel,
    onNavigate: (String) -> Unit
) {
    val context = LocalContext.current
    var location by remember { mutableStateOf(SettingsState.backupLocation()) }
    var showFolderDialog by remember { mutableStateOf(false) }
    // Assume the grant until it has been read. Reading it means opening the tree through the
    // document provider, and doing that on the composition thread is what made the tab hitch.
    var hasPublicGrant by remember { mutableStateOf(FolderGrant.granted ?: true) }
    var folderName by remember { mutableStateOf(FolderGrant.name) }
    var savedTrees by remember { mutableStateOf(SettingsState.backupTreeLocations(context)) }
    var currentTree by remember { mutableStateOf(SettingsState.backupTreeUri(context)) }
    val storageInfo by viewModel.storageInfo.collectAsState()
    val scope = rememberCoroutineScope()

    val refreshFolderName: () -> Unit = {
        scope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    viewModel.backupManager.publicTreeUri()?.let { uri ->
                        DocumentFile.fromTreeUri(context, uri)?.name
                    }
                }.getOrNull()
            }
            val granted = withContext(Dispatchers.IO) {
                runCatching { viewModel.backupManager.hasPublicTreePermission() }.getOrDefault(false)
            }
            folderName = name
            hasPublicGrant = granted
            FolderGrant.name = name
            FolderGrant.granted = granted
        }
    }

    // Granting a folder only stores the destination; it never starts a backup.
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri == null) {
            AppToast.show(context, "已取消选择", Toast.LENGTH_SHORT)
        } else {
            try {
                viewModel.backupManager.persistTreePermission(uri)
                val name = runCatching {
                    DocumentFile.fromTreeUri(context, uri)?.name
                }.getOrNull().orEmpty()
                SettingsState.rememberBackupTree(context, uri.toString(), name)
                savedTrees = SettingsState.backupTreeLocations(context)
                currentTree = uri.toString()
                viewModel.invalidateBackupCache()
                SettingsState.setBackupLocation(context, "public")
                location = "public"
                refreshFolderName()
                AppToast.show(context, "备份文件夹已更新", Toast.LENGTH_SHORT)
            } catch (e: Exception) {
                AppToast.show(context, "无法保存文件夹授权：${e.message}", Toast.LENGTH_LONG)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshStorageInfo()
        refreshFolderName()
    }

    val autoEnabled = viewModel.autoBackupEnabled
    val interval = viewModel.autoBackupInterval
    val maxKeep = viewModel.autoBackupMaxKeep
    // Everything the app occupies on the phone, including the installed package and the
    // data the app keeps outside files/core; the overview page shows the same sum.
    val totalUsed = storageInfo?.let {
        it.apkSize + it.nativeLibSize + it.coreSize + it.dataSize + it.otherSize + it.backupSize
    }

    val folderLabel = when {
        location == "private" -> "应用私有目录"
        !hasPublicGrant -> "公共目录，未授权"
        !folderName.isNullOrBlank() -> "公共目录，$folderName"
        else -> "公共目录"
    }

    val scroll = rememberScrollState()
    // A second tap on the tab that is already open returns the page to the top.
    val scrollRequest by TabScrollRequest.route.collectAsState()
    LaunchedEffect(scrollRequest) {
        if (scrollRequest == "data") {
            // Consumed after the scroll: the request is this effect's key, so clearing it first
            // would restart the effect and cancel the animation.
            scroll.animateScrollTo(0)
            TabScrollRequest.consume()
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            // Same page colour as the other tabs: inheriting the container's surface would
            // leave the data tab white while home, extensions and settings are grey.
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(scroll)
            .padding(top = AppSpacing.sm, bottom = AppSpacing.xxl)
    ) {
        Column(Modifier.padding(horizontal = AppSpacing.lg)) {
            Text(
                "数据",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        // No spacer of its own: SectionLabel already opens with 24, and adding another
        // 24 above it put a title and the first group 48 apart on a page whose groups
        // are otherwise 24 apart.
        SectionLabel("文件")
        ListGroup {
            ListRow(
                icon = Icons.Outlined.FolderOpen,
                title = "文件管理",
                onClick = { onNavigate("files") },
            )
            ListRow(
                icon = Icons.Outlined.Folder,
                title = "已授权文件夹",
                subtitle = folderLabel,
                onClick = { showFolderDialog = true }
            )
        }

        SectionLabel("备份")
        ListGroup {
            ListRow(
                icon = Icons.Outlined.Archive,
                title = "创建备份",
                onClick = { onNavigate("backup_run") },
            )
            ListRow(
                icon = Icons.Outlined.Unarchive,
                title = "备份管理",
                onClick = { onNavigate("restore") },
            )
            // A schedule that runs on its own is not a step of the copy started by hand, and
            // folding it into that page made it read as one.
            ListRow(
                icon = Icons.Outlined.Schedule,
                title = "自动备份",
                subtitle = if (autoEnabled) {
                    "已开启，" + (if (interval == 1) "每天" else "每 $interval 天") + "保留 $maxKeep 份"
                } else {
                    "已关闭"
                },
                onClick = { onNavigate("auto_backup") },
            )
        }

        SectionLabel("存储")
        ListGroup {
            ListRow(
                icon = Icons.Outlined.Save,
                title = "存储概览",
                subtitle = totalUsed?.let {
                    "占用 ${FormatUtils.fileSize(it)}，可用 ${FormatUtils.fileSize(storageInfo?.freeSpace ?: 0L)}"
                },
                onClick = { onNavigate("storage") },
            )
            ListRow(
                icon = Icons.Outlined.CleaningServices,
                title = "清除缓存",
                onClick = { onNavigate("cache") },
            )
        }
    }

    if (showFolderDialog) {
        // The same dialog the create screen opens: one list of granted folders, one shared
        // removal, so the setting cannot drift between the two places that show it.
        BackupLocationDialog(
            // Same name as the row that opens it.
            title = "已授权文件夹",
            location = location,
            savedTrees = savedTrees,
            currentTree = currentTree,
            onDismiss = { showFolderDialog = false },
            onPrivate = {
                SettingsState.setBackupLocation(context, "private")
                location = "private"
                showFolderDialog = false
            },
            onSelectTree = { uri ->
                if (viewModel.backupManager.selectTree(uri)) {
                    viewModel.invalidateBackupCache()
                    location = "public"
                    currentTree = uri
                    showFolderDialog = false
                    refreshFolderName()
                } else {
                    AppToast.show(context, "这个文件夹的授权已失效，请重新添加", Toast.LENGTH_LONG)
                    SettingsState.forgetBackupTree(context, uri)
                    savedTrees = SettingsState.backupTreeLocations(context)
                }
            },
            onRemoveTree = { uri ->
                SettingsState.forgetBackupTree(context, uri)
                savedTrees = SettingsState.backupTreeLocations(context)
                if (location == "public" && uri == currentTree) {
                    SettingsState.setBackupLocation(context, "private")
                    location = "private"
                    refreshFolderName()
                }
            },
            onAddFolder = {
                showFolderDialog = false
                folderPicker.launch(null)
            },
        )
    }
}
