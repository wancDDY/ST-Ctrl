package com.tavern.app.console.pages

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tavern.app.console.AgentClient
import com.tavern.app.console.components.LoadingState
import com.tavern.app.console.components.MemoryGraph3DView
import com.tavern.app.console.components.MemoryGraphView
import com.tavern.app.console.components.PageTopBar
import com.tavern.app.console.memory.EdgeDetail
import com.tavern.app.console.memory.MemoryEdge
import com.tavern.app.console.memory.MemoryEdgeDetails
import com.tavern.app.console.memory.MemoryFocus
import com.tavern.app.console.memory.MemoryGraph
import com.tavern.app.console.memory.MemoryGraphs
import com.tavern.app.console.memory.MemoryNode
import com.tavern.app.console.memory.MemoryNodeDetails
import com.tavern.app.console.memory.NodeDetail
import com.tavern.app.console.memory.NodeDetailRow
import com.tavern.app.console.theme.AppSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Full-screen map of one chat's memory. The list page has to stay scrollable, and the layout
 * needs the whole screen, so the map is its own page instead of a tab inside the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoryGraphScreen(
    chat: AgentClient.ChatMemory,
    detail: AgentClient.MemoryDetail,
    onBack: () -> Unit,
    onSource: (Int, Int) -> Unit,
    loadFloor: suspend (Int) -> List<AgentClient.SourceTurn>?,
    onRebuilt: () -> Unit,
) {
    var showEntries by remember { mutableStateOf(false) }
    var showLive by remember { mutableStateOf(false) }
    var layerLimit by remember { mutableStateOf(Int.MAX_VALUE) }
    var showStretches by remember { mutableStateOf(false) }
    var graph by remember { mutableStateOf<MemoryGraph?>(null) }
    var selected by remember { mutableStateOf<MemoryNode?>(null) }
    var selectedEdge by remember { mutableStateOf<MemoryEdge?>(null) }
    var focusAnchor by remember { mutableStateOf<String?>(null) }
    var use3D by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerFloor by remember { mutableStateOf(0f) }
    var pickerTurns by remember { mutableStateOf<List<AgentClient.SourceTurn>?>(null) }
    var pickerLoading by remember { mutableStateOf(false) }
    var pickerHint by remember { mutableStateOf("") }
    var sentenceFloor by remember { mutableStateOf<Int?>(null) }
    var sentenceAnchors by remember { mutableStateOf<Set<String>?>(null) }
    var rebuilding by remember { mutableStateOf(false) }

    // Back peels one layer at a time — the sentence picker, a node or edge sheet, the stretch
    // list, the live view, focus — before it leaves the sea entirely. Sheets handle their own
    // dismissal, so these branches are the fallback that keeps the key from skipping out.
    BackHandler {
        when {
            pickerOpen -> pickerOpen = false
            selected != null -> selected = null
            selectedEdge != null -> selectedEdge = null
            showStretches -> showStretches = false
            showLive -> showLive = false
            focusAnchor != null -> focusAnchor = null
            else -> onBack()
        }
    }
    val mapScope = rememberCoroutineScope()
    // The live view is built on the same map with the entry dust left in: the network the last
    // reply was written from is mostly entries, and a map without them collapsed to one node.
    val withEntries = showEntries || showLive
    val liveHotIds = remember(detail.hot) { detail.hot.keys.toSet() }
    // Groups as the core wrote them, turned into "display name to group index" for the layout. The
    // sum is empty on an archive that has not been consolidated since circles existed.
    val circles = remember(detail.communities) {
        val out = HashMap<String, Int>()
        detail.communities?.groups?.forEachIndexed { index, group ->
            group.members.forEach { name -> out[name] = index }
        }
        out
    }
    LaunchedEffect(detail, withEntries, showLive) {
        graph = withContext(Dispatchers.Default) {
            MemoryGraphs.build(
                detail.state, detail.events, detail.entries, withEntries, detail.scenes, detail.entities,
                onlyIds = if (showLive) liveHotIds else null,
                circles = circles,
            )
        }
    }
    // The focused subnetwork is computed once here, above the column: the banner, the view and
    // the reason row on a node sheet all read the same spread. "This sentence" and a tapped
    // node feed the same engine; only the banner and the reason wording differ.
    val currentGraph = graph
    // The temporary network the last reply was written from: the server keeps it as heat per
    // node id, and the map can draw exactly that web instead of guessing.
    val liveIds = remember(detail.hot) {
        detail.hot.keys.mapNotNull { serverGraphId(it) }.toSet()
    }
    // Entries rarely touch each other: the web runs through the people, places and props they
    // share. So the live view keeps the hot nodes plus the hubs that link at least two of them —
    // without those bridges the network drew as scattered dots with no lines at all.
    val liveKeep = remember(currentGraph, liveIds) {
        val g = currentGraph
        if (g == null || liveIds.isEmpty()) {
            emptySet()
        } else {
            val bridges = g.edges
                .filter { it.from in liveIds || it.to in liveIds }
                .flatMap { listOf(it.from, it.to) }
                .filter { it !in liveIds }
                .groupingBy { it }
                .eachCount()
                .filterValues { it >= 2 }
                .keys
            liveIds + bridges
        }
    }
    val liveGraph = if (showLive && currentGraph != null && liveKeep.isNotEmpty()) {
        MemoryGraph(
            currentGraph.nodes.filter { it.id in liveKeep },
            currentGraph.edges.filter { it.from in liveKeep && it.to in liveKeep },
        )
    } else {
        null
    }
    val focusIds: Set<String>? = focusAnchor?.let { setOf(it) } ?: sentenceAnchors
    val focused = focusIds?.let { ids ->
        currentGraph?.let { g ->
            val budget = ((detail.messageCount + 49) / 50).coerceIn(30, 120)
            MemoryFocus.spread(g, ids, budget)
        }
    }
    Column(modifier = Modifier.fillMaxSize()) {
        PageTopBar(title = "关系图", onBack = onBack)
        // An archive consolidated before circles existed has none, and the map then draws in plain
        // id order with nothing to explain why. The grouping is arithmetic over rows already on
        // disk, so the reader can get it here instead of waiting for the next pass.
        if (circles.isEmpty() && detail.entries.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
            ) {
                val computed = detail.communities != null
                val peopleSeen = detail.communities?.people ?: 0
                Text(
                    when {
                        rebuilding -> "正在按场面和事件分组…"
                        // Computed and empty is a different sentence from never computed: one is a
                        // fact about the chat, the other is a button the reader has not pressed.
                        computed && peopleSeen == 0 -> "记录中没有同时出现的人物，按记录顺序排列。"
                        computed -> "未找到确定关系（共 " + peopleSeen + " 个人物），按记录顺序排列。"
                        else -> "尚未计算关系，暂按记录顺序排列。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    enabled = !rebuilding,
                    onClick = {
                        rebuilding = true
                        mapScope.launch {
                            val port = AgentClient.findPort()
                            if (port != null) {
                                AgentClient.memoryRebuildCircles(port, chat.chatId, chat.characterId)
                            }
                            rebuilding = false
                            onRebuilt()
                        }
                    },
                ) { Text("重建圈子") }
            }
        }
        val current = graph
        when {
            current == null -> LoadingState(text = "正在排布记忆")
            current.nodes.isEmpty() -> CenteredHint("暂无可用记忆，整理后生成关系图。")
            else -> {
                val shownGraph = focused?.let { MemoryGraph(it.nodes, it.edges) } ?: liveGraph ?: current
                if (showLive && liveGraph != null) {
                    val anchors = detail.hot.values.count { it >= 0.8f }
                    val linked = detail.hot.values.count { it < 0.8f }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "此刻的网络：${liveGraph.nodes.size} 个节点（锚点 $anchors，联想 $linked）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { showLive = false }) {
                            Text("退出此刻", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                if (focused != null) {
                    val headline = when {
                        focusAnchor != null ->
                            "聚焦：" + (current.node(focusAnchor!!)?.label.orEmpty())
                        sentenceFloor != null -> "已定位到第 ${sentenceFloor!! + 1} 层"
                        else -> "聚焦"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "$headline，${focused.nodes.size} 个节点" +
                                if (focused.capped) "（已按距离截断）" else "",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            focusAnchor = null
                            sentenceFloor = null
                            sentenceAnchors = null
                        }) {
                            Text("退出聚焦", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                val depthNodes = current.nodes.filter { it.layer > 0 }
                val depths = depthNodes.map { it.layer }.distinct().sorted()
                if (depths.size >= 2 && focused == null && !showLive) {
                    // One chip per depth that actually exists, all first: an empty depth is a
                    // button that does nothing, and a chat that grew five rings needs five chips.
                    LayerSelector(
                        layers = depths,
                        counts = depths.associateWith { depth -> depthNodes.count { it.layer <= depth } },
                        total = current.nodes.size - 1,
                        selected = layerLimit,
                        onSelect = { layerLimit = it },
                    )
                }
                if (focused == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!showLive && liveIds.isNotEmpty()) {
                            TextButton(onClick = { showLive = true }) {
                                Text("此刻", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        if (!showLive) {
                            // The old label named the payload instead of the action, so a
                            // reader could not tell what pressing it would do.
                            TextButton(onClick = { pickerOpen = true }) {
                                Text("按楼层定位", style = MaterialTheme.typography.labelMedium)
                            }
                            if (detail.arcs.isNotEmpty() || detail.summaries.isNotEmpty()) {
                                TextButton(onClick = { showStretches = true }) {
                                    Text("阶段与摘要", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
                if (use3D) {
                    MemoryGraph3DView(
                        graph = shownGraph,
                        showEntries = withEntries,
                        onToggleEntries = { showEntries = it },
                        onNode = { selected = it },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        selectedNode = selected,
                        selectedEdge = selectedEdge,
                        onEdge = { selectedEdge = it },
                        use3D = true,
                        onToggle3D = { use3D = it },
                        layerLimit = layerLimit,
                    )
                } else {
                    MemoryGraphView(
                        graph = shownGraph,
                        showEntries = withEntries,
                        onToggleEntries = { showEntries = it },
                        onNode = { selected = it },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        layerLimit = layerLimit,
                        selectedNode = selected,
                        selectedEdge = selectedEdge,
                        onEdge = { selectedEdge = it },
                        use3D = false,
                        onToggle3D = { use3D = true },
                    )
                }
            }
        }
    }

    if (showStretches) {
        ModalBottomSheet(
            onDismissRequest = { showStretches = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = AppSpacing.lg, end = AppSpacing.lg, bottom = AppSpacing.xxl),
            ) {
                if (detail.arcs.isNotEmpty()) {
                    Text("剧情阶段", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(AppSpacing.xs))
                    detail.arcs.forEach { arc ->
                        Text(
                            floorHead(arc.from, arc.to) + arc.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Spacer(Modifier.height(AppSpacing.md))
                }
                if (detail.summaries.isNotEmpty()) {
                    Text("分段摘要", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(AppSpacing.xs))
                    detail.summaries.forEach { row ->
                        Text(
                            floorHead(row.from, row.to) + row.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
                if (detail.arcs.isEmpty() && detail.summaries.isEmpty()) {
                    Text("暂无阶段与摘要。整理后生成。")
                }
            }
        }
    }

    LaunchedEffect(pickerOpen, pickerFloor.toInt()) {
        if (pickerOpen) {
            pickerLoading = true
            pickerTurns = loadFloor(pickerFloor.toInt())
            pickerLoading = false
        }
    }

    if (pickerOpen) {
        ModalBottomSheet(
            onDismissRequest = { pickerOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = AppSpacing.lg, end = AppSpacing.lg, bottom = AppSpacing.xxl),
            ) {
                Text("定位到某一层", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text(
                    "选择一层查看原文；确认后图中只保留与该层相关的记忆。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(AppSpacing.sm))
                val maxFloor = (detail.messageCount - 1).coerceAtLeast(0)
                Slider(
                    value = pickerFloor,
                    onValueChange = { pickerFloor = it.coerceIn(0f, maxFloor.toFloat()) },
                    valueRange = 0f..maxFloor.toFloat().coerceAtLeast(1f),
                )
                Text(
                    "第 ${pickerFloor.toInt() + 1} 层",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(AppSpacing.sm))
                when {
                    pickerLoading -> Text(
                        "正在读取该层…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    pickerTurns.isNullOrEmpty() -> Text(
                        "该层没有原文。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> pickerTurns!!.forEach { turn ->
                        Text(
                            "第 ${turn.index + 1} 层｜${turn.speaker}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            turn.text,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
                if (pickerHint.isNotEmpty()) {
                    Spacer(Modifier.height(AppSpacing.xs))
                    Text(
                        pickerHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Spacer(Modifier.height(AppSpacing.sm))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { pickerOpen = false }) {
                        Text("取消")
                    }
                    TextButton(onClick = {
                        val floor = pickerFloor.toInt()
                        val built = graph
                        if (built == null) {
                            pickerHint = "关系图尚未就绪，请稍后重试。"
                        } else {
                            val anchors = MemoryFocus.anchorsForFloor(built, detail, floor)
                            if (anchors.isEmpty()) {
                                pickerHint = "该层未对应任何节点，可尝试相邻楼层。"
                            } else {
                                sentenceFloor = floor
                                sentenceAnchors = anchors
                                focusAnchor = null
                                pickerHint = ""
                                pickerOpen = false
                            }
                        }
                    }) {
                        Text("以此为锚")
                    }
                }
            }
        }
    }

    selected?.let { node ->
        val sheet = remember(node, graph) {
            val built = graph ?: return@remember null
            detail?.let { NodeDetailSheetData(MemoryNodeDetails.of(node, built, it)) }
        }
        ModalBottomSheet(
            onDismissRequest = { selected = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            // A capped sheet keeps the map's upper half on screen: the focus dimming and the
            // highlight ring stay readable while the details are read.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = AppSpacing.lg, end = AppSpacing.lg, bottom = AppSpacing.xxl),
            ) {
                if (sheet == null) {
                    Text(node.label, style = MaterialTheme.typography.bodyLarge)
                    return@Column
                }
                Text(
                    sheet.detail.kindLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(AppSpacing.xs))
                Text(
                    sheet.detail.title,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (sheet.detail.subtitle.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        sheet.detail.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (sheet.detail.floors.isNotEmpty() || node.conflict) {
                    Spacer(Modifier.height(AppSpacing.xs))
                    Text(
                        listOf(sheet.detail.floors, if (node.conflict) "存在并存的版本" else "")
                            .filter { it.isNotEmpty() }
                            .joinToString("，"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (focused != null) {
                    val why = when {
                        sentenceAnchors?.contains(node.id) == true -> "本层提到或发生"
                        focusAnchor == node.id -> "锚点"
                        else -> focused.reasons[node.id]?.let { "经「${it.viaLabel}」线，${it.distance} 步" }
                            ?: "与锚点相关"
                    }
                    Spacer(Modifier.height(AppSpacing.xs))
                    Text(
                        "为何在图中：$why",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                if (sheet.detail.facts.isNotEmpty()) {
                    Spacer(Modifier.height(AppSpacing.md))
                    sheet.detail.facts.forEach { row ->
                        NodeDetailFact(row)
                    }
                }

                sheet.detail.sections.forEach { section ->
                    Spacer(Modifier.height(AppSpacing.md))
                    Text(
                        section.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(AppSpacing.xs))
                    section.rows.forEach { row ->
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            if (row.label.isNotEmpty()) {
                                Text(
                                    row.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                row.value,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                val source = sheet.detail.source
                if (source != null) {
                    Spacer(Modifier.height(AppSpacing.md))
                    TextButton(onClick = {
                        selected = null
                        onSource(source.first, source.second)
                    }) {
                        Text("查看原文")
                    }
                }
                Spacer(Modifier.height(AppSpacing.xs))
                TextButton(onClick = {
                    focusAnchor = node.id
                    selected = null
                    selectedEdge = null
                }) {
                    Text("以此为中心")
                }
            }
        }
    }
    selectedEdge?.let { edge ->
        val sheet = remember(edge, graph) {
            val built = graph ?: return@remember null
            EdgeSheetData(MemoryEdgeDetails.of(edge, built, detail))
        }
        ModalBottomSheet(
            onDismissRequest = { selectedEdge = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(start = AppSpacing.lg, end = AppSpacing.lg, bottom = AppSpacing.xxl),
            ) {
                if (sheet == null) {
                    Text("关联", style = MaterialTheme.typography.bodyLarge)
                    return@Column
                }
                Text(
                    sheet.detail.kindLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(AppSpacing.xs))
                Text(
                    sheet.detail.title,
                    style = MaterialTheme.typography.bodyLarge,
                )
                if (sheet.detail.subtitle.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        sheet.detail.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                sheet.detail.facts.forEach { row ->
                    Spacer(Modifier.height(AppSpacing.xs))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            row.label,
                            modifier = Modifier.width(72.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            row.value,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                sheet.detail.sections.forEach { section ->
                    Spacer(Modifier.height(AppSpacing.md))
                    Text(
                        section.title,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(AppSpacing.xs))
                    section.rows.forEach { row ->
                        Column(modifier = Modifier.padding(vertical = 4.dp)) {
                            if (row.label.isNotEmpty()) {
                                Text(
                                    row.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                row.value,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                val source = sheet.detail.source
                if (source != null) {
                    Spacer(Modifier.height(AppSpacing.md))
                    TextButton(onClick = {
                        selectedEdge = null
                        onSource(source.first, source.second)
                    }) {
                        Text("查看原文")
                    }
                }
            }
        }
    }
}
/** Server node ids to the ids the map uses; an attribute has no node of its own. */
private fun serverGraphId(serverId: String): String? = when {
    serverId.startsWith("entry:") -> serverId
    serverId.startsWith("event:") -> serverId
    serverId.startsWith("scene:") -> "scene"
    else -> null
}
/** Wrapper so the edge sheet body stays a plain render of one immutable model. */
private data class EdgeSheetData(val detail: EdgeDetail)
/** Wrapper so the sheet body stays a plain render of one immutable model. */
private data class NodeDetailSheetData(val detail: NodeDetail)
@Composable
private fun NodeDetailFact(row: NodeDetailRow) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            row.label,
            modifier = Modifier.width(72.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            row.value,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
