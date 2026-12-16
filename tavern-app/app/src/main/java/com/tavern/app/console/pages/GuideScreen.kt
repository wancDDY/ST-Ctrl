package com.tavern.app.console.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tavern.app.console.components.PageTopBar
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import kotlinx.coroutines.launch

/**
 * What each part of the app does, in the order the bottom bar puts them.
 *
 * The guide is the one place that answers "what is this for" without the reader having to open a
 * page and infer it from the controls. Every line here describes a screen that exists; a claim the
 * code does not back would be worse than no guide, because it is read as instructions.
 */
private data class GuideSection(
    val title: String,
    val paragraphs: List<String>,
)

private val GUIDE = listOf(
    GuideSection(
        "开始",
        listOf(
            "核心随安装包提供，首次启动时解压到应用私有目录。首页显示「运行中」并给出端口号，即为就绪。",
            "首页给出端口、运行时长与内存占用，另有「运行日志」与「刷新页面」两个操作。",
            "「后台运行」打开时，离开核心页面后核心继续运行。",
            "「浏览器与局域网」把核心地址开放给本机浏览器，或开放给同一网络内的电脑访问。",
        ),
    ),
    GuideSection(
        "聊天与角色",
        listOf(
            "首页的「SillyTavern」卡片进入聊天页面，角色卡与聊天都在那里。",
            "聊天中按返回会问「离开聊天？」，可以取消、关闭聊天或回控制台。",
            "角色列表按返回，第一次提示「再按一次返回控制台」，两秒内再按回到控制台。",
            "抽屉打开或消息正在编辑时，返回先关掉它们，不会离开聊天。",
        ),
    ),
    GuideSection(
        "记忆",
        listOf(
            "记忆按聊天分别保存，一条聊天一份。",
            "一个聊天最多保留 400 条记忆；整理时超出，淘汰相对不重要的旧条目，固定的条目不参与淘汰。",
            "默认只按原文归类，记录在场人物、地点与时间，不调用模型。",
            "打开「用模型整理」后，整理会调用模型写出摘要、条目、场景与属性；每次整理至少一次调用，产生费用。",
            "「自动整理」在待整理条数达到设定值、且没有回复正在生成时开始，一次处理一个聊天，最近聊过的优先。",
            "「每轮记忆上限」限制一次带入生成的字数。",
            "整理失败后有一段冷却；冷却期内自动整理不会开始，提示会写明还要等多久。",
            "诊断页有原文自检、记忆测试与被跳过楼层的重读；关系图按同一场面或事件里同时出现的人物连线。",
        ),
    ),
    GuideSection(
        "扩展",
        listOf(
            "插件：安装、更新与启停核心插件。",
            "角色：已经部署到核心的角色卡。",
            "仓库：本机的角色卡、预设与世界书，可导入、重命名、部署、导出与删除，支持多选。",
            "记忆库：每个聊天的记忆入口。",
        ),
    ),
    GuideSection(
        "数据",
        listOf(
            "文件管理：核心目录中的文件，可上传与下载。",
            "备份：手动创建、备份管理与自动备份。自动备份按设定的间隔生成，保留设定的份数。",
            "备份期间核心暂停，完成后恢复。",
            "存储概览：各部分占用的空间。",
        ),
    ),
    GuideSection(
        "核心与性能",
        listOf(
            "核心优化：兼容渲染把旧内核不支持的样式改写为可解析的形式；另有聊天渲染、长聊天渐进式渲染、角色卡低内存导入。",
            "性能调节：自动或指定档位，影响内存上限、线程数与渲染强度。",
        ),
    ),
    GuideSection(
        "外观与更新",
        listOf(
            "主题模式在深色与浅色之间切换。",
            "版本与更新显示当前版本，可检查更新并读更新日志。",
        ),
    ),
    GuideSection(
        "常见情况",
        listOf(
            "页面打不开：看首页是否为「运行中」，端口是否被其他程序占用。",
            "记忆里没有摘要：确认「用模型整理」已开启，再点一次「整理」。",
            "整理迟迟不开始：多半在上一次失败的冷却里，页面会写明等待时间。",
            "记忆页写着「只按原文归类」：模型整理没有开启。",
        ),
    ),
)

@Composable
fun GuideScreen(onBack: () -> Unit) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // One item for the index, one for the opening line, then one per section. The jump links are
    // offsets into this list, so the two numbers have to stay in step.
    val firstSection = 2

    Column(modifier = Modifier.fillMaxSize()) {
        PageTopBar(title = "使用指南", onBack = onBack)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = AppSpacing.xxl),
        ) {
            item {
                Column(Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs)) {
                    Text(
                        "按底部四个页面顺序排列。每节说明那一页能做什么，以及做不了的时候先看哪里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceSecondary),
                    )
                    LazyColumnIndex(
                        titles = GUIDE.map { it.title },
                        onJump = { index ->
                            scope.launch { listState.animateScrollToItem(firstSection + index) }
                        },
                    )
                }
            }
            item { Column(Modifier.height(AppSpacing.sm)) {} }
            itemsIndexed(GUIDE) { _, section ->
                GuideCard(section)
            }
        }
    }
}

/** The section names as a row of links, so a long page does not have to be scrolled blind. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LazyColumnIndex(titles: List<String>, onJump: (Int) -> Unit) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        titles.forEachIndexed { index, title ->
            TextButton(onClick = { onJump(index) }, contentPadding = PaddingValues(horizontal = AppSpacing.xs)) {
                Text(title, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun GuideCard(section: GuideSection) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs),
        shape = AppCardShape,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(AppSpacing.md)) {
            Text(section.title, style = MaterialTheme.typography.titleSmall)
            section.paragraphs.forEach { paragraph ->
                Text(
                    paragraph,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceSecondary),
                    modifier = Modifier.padding(top = AppSpacing.xs),
                )
            }
        }
    }
}
