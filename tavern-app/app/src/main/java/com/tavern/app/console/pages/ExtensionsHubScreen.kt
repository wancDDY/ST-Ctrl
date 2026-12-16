package com.tavern.app.console.pages

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.StickyNote2
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.tavern.app.console.components.ListGroup
import com.tavern.app.console.components.holdShownPlaceholder
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.components.SectionLabel
import com.tavern.app.console.components.SkeletonList
import com.tavern.app.console.components.PageTopBar
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.util.AssetExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
/**
 * What the hub shows on two rows: everything in the shelf, what is deployed, and the part of that
 * which is a character. A preset deploys to its own folder and never appears in the character
 * list, so counting the two together would promise characters that are not there.
 */
private data class LibraryCounts(val entries: Int, val deployed: Int, val deployedCards: Int)
@Composable
fun ExtensionsHubScreen(
    onBack: () -> Unit,
    onRefreshTavern: () -> Unit = {},
    onNavigateToFiles: (String) -> Unit = {},
    onNavigate: (String) -> Unit = {},
    asTab: Boolean = false
) {
    // The hub mirrors the data tab: a scrolling column of section labels and
    // grouped entry rows. Each section opens its own full page; no sub-tab row
    // and no duplicated title inside the page.
    var subPage by remember { mutableStateOf<String?>(null) }
    // Back from a sub-page returns to the tab's own list. That list is a real level here — it
    // carries the counts and is where a reader lands after finishing with memory — so leaving the
    // tab from a sub-page skipped a step the screen visibly has.
    BackHandler(enabled = subPage != null) { subPage = null }
    val requestedTab by com.tavern.app.console.ExtensionsTabRequest.tab.collectAsState()
    // Library counts refresh every time the hub comes back to its landing list:
    // importing or deploying never leaves this composable, so a one-shot load kept
    // showing the numbers from before the change. The previous value stays visible
    // while the new one is read, which is what keeps the subtitle from blanking.
    val ctxHub = LocalContext.current
    var libraryCounts by remember { mutableStateOf<LibraryCounts?>(null) }
    LaunchedEffect(subPage) {
        if (subPage != null) return@LaunchedEffect
        libraryCounts = withContext(Dispatchers.IO) {
            val entries = loadLibrary(ctxHub, AssetExtractor.getCoreDir(ctxHub))
            LibraryCounts(
                entries = entries.size,
                deployed = entries.count { it.deployedVersion != null },
                deployedCards = entries.count { !it.isPreset && it.deployedVersion != null },
            )
        }
    }
    LaunchedEffect(requestedTab) {
        val index = requestedTab ?: return@LaunchedEffect
        // The hub's sub-pages are internal state, so a re-tap on the bottom
        // "extensions" tab must reset it here; the nav route never changes.
        subPage = when (index) {
            com.tavern.app.console.ExtensionsTabRequest.RESET_TAB -> null
            com.tavern.app.console.ExtensionsTabRequest.PLUGINS_TAB -> "plugins"
            else -> null
        }
        com.tavern.app.console.ExtensionsTabRequest.consume()
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // One exit from every sub-page, matching the system back key: back returns to this tab's
        // list, not to home.
        val leaveSubPage = { subPage = null }
        when (subPage) {
            "plugins" -> ExtensionsScreen(
                onBack = leaveSubPage,
                showHeader = true
            )
            "characters" -> Column(modifier = Modifier.fillMaxSize()) {
                PageTopBar(title = "角色", onBack = leaveSubPage)
                CoreCharactersContent(onNavigateToFiles = onNavigateToFiles)
            }
            "library" -> LibraryContent(
                onBack = leaveSubPage,
                onRefreshTavern = onRefreshTavern,
                onNavigateToFiles = onNavigateToFiles
            )
            "memory" -> ChatMemoryScreen(onBack = leaveSubPage)
            else -> ExtensionsSections(
                onOpenPlugins = { subPage = "plugins" },
                onOpenCharacters = { subPage = "characters" },
                onOpenLibrary = { subPage = "library" },
                onOpenMemory = { subPage = "memory" },
                libraryCounts = libraryCounts,
            )
        }
    }
}
/**
 * The extensions landing view: three rectangle entries in two groups — what is installed from the
 * shelf, then what the app ships with. Same shape as the data tab rows; each entry opens its own
 * full page, and the entries themselves are the only tabs this screen has.
 */
@Composable
private fun ExtensionsSections(
    onOpenPlugins: () -> Unit,
    onOpenCharacters: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenMemory: () -> Unit,
    libraryCounts: LibraryCounts?,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = AppSpacing.sm, bottom = AppSpacing.xxl)
    ) {
        Column(Modifier.padding(horizontal = AppSpacing.lg)) {
            Text(
                "扩展",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
        val counts = libraryCounts
        // The two groups are told apart by where the entry comes from: a plugin is installed from
        // the shelf, the rest arrives with the app. SectionLabel opens with its own top inset, so
        // the title and each group below it keep the same distance as on the data tab.
        SectionLabel("第三方插件")
        ListGroup {
            ListRow(
                icon = Icons.Outlined.Extension,
                title = "插件",
                subtitle = "安装、更新与启停核心插件",
                onClick = onOpenPlugins,
            )
        }
        SectionLabel("内置内容")
        ListGroup {
            ListRow(
                icon = Icons.Outlined.Face,
                title = "角色",
                subtitle = if (counts != null) "已部署 ${counts.deployedCards} 个"
                    else "已部署到核心的角色卡",
                onClick = onOpenCharacters,
            )
            ListRow(
                icon = Icons.Outlined.Inventory2,
                title = "仓库",
                subtitle = if (counts != null) "${counts.entries} 个条目，${counts.deployed} 个已部署"
                    else "存储角色卡、预设及全部版本",
                onClick = onOpenLibrary,
            )
            ListRow(
                icon = Icons.AutoMirrored.Outlined.StickyNote2,
                title = "记忆库",
                subtitle = "查看与整理每个聊天的记忆",
                onClick = onOpenMemory,
            )
        }
    }
}
@Composable
private fun CoreCharactersContent(onNavigateToFiles: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var characters by remember { mutableStateOf<List<CharCardInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selectedChar by remember { mutableStateOf<CharCardInfo?>(null) }
    var selectedVersionInfo by remember { mutableStateOf<CharCardInfo?>(null) }

    fun refresh() {
        scope.launch {
            loading = true
            val startedAt = SystemClock.elapsedRealtime()
            val coreDir = AssetExtractor.getCoreDir(ctx)
            val listed = withContext(Dispatchers.IO) { listCoreCharacters(coreDir) }
            if (listed.isNotEmpty()) {
                characters = listed
                holdShownPlaceholder(SystemClock.elapsedRealtime() - startedAt)
                loading = false
            }
            characters = withContext(Dispatchers.IO) { loadCoreCharacters(ctx, coreDir) }
            holdShownPlaceholder(SystemClock.elapsedRealtime() - startedAt)
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            loading -> SkeletonList(modifier = Modifier.fillMaxSize())
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = AppSpacing.xs),
            ) {
                if (characters.isEmpty()) {
                    item {
                        ListRow(
                            icon = Icons.Outlined.Face,
                            title = "核心里还没有角色卡",
                            subtitle = "在仓库导入并部署后会出现在这里"
                        )
                    }
                } else {
                    // One item per card, keyed by its file name: a library of a hundred cards
                    // composed every row and loaded every avatar as soon as the page opened.
                    // The rows carry no container of their own, so the group wrapper went with it.
                    items(characters, key = { it.fsName }) { char ->
                        CharRow(char = char, onClick = { selectedChar = char })
                    }
                }
            }
        }
    }

    selectedChar?.let { char ->
        CharDetailDialog(char = char, ctx = ctx, onDismiss = { selectedChar = null }, onRefresh = { refresh() }, onNavigateToFiles = onNavigateToFiles)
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
