package com.tavern.app.console.tasks

import com.tavern.app.console.AgentClient
import com.tavern.app.console.ConsoleTask
import com.tavern.app.console.ConsoleViewModel
import com.tavern.app.console.MemoryScanState
import com.tavern.app.console.MemoryTaskState
import com.tavern.app.console.pages.ExtensionInstall
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the island lists and what its completion notice says.
 *
 * The list is assembled here out of six sources, and its order is its whole contract: the
 * operations that block the reader come first, the memory work last. Gathering them in one place
 * is only safe while that order is pinned.
 */
class TaskCenterTest {

    private fun idle() = ConsoleViewModel.OpState.Idle
    private fun running(current: Int, total: Int) =
        ConsoleViewModel.OpState.Running(current, total, "", emptyList())
    private fun done(success: Boolean, message: String = "") =
        ConsoleViewModel.OpState.Done(success, message)

    private fun reported(
        backupOp: ConsoleViewModel.OpState = idle(),
        restoreOp: ConsoleViewModel.OpState = idle(),
        backupRunning: Boolean = false,
        backupDetail: String? = null,
        installs: List<ExtensionInstall.Task> = emptyList(),
        scan: MemoryScanState.Running? = null,
        localPass: MemoryTaskState.Running? = null,
    ) = TaskCenter.Reported(backupOp, restoreOp, backupRunning, backupDetail, installs, scan, localPass)

    private fun installTask(
        id: String,
        name: String,
        phase: String,
        url: String = "https://example.invalid/$id.zip",
        updateFrom: String? = null,
    ) = ExtensionInstall.Task(
        id = id,
        url = url,
        name = name,
        phase = phase,
        fraction = null,
        updateFrom = updateFrom,
    )

    private fun remoteTask(kind: String, chatId: String, done: Int, total: Int, batch: Int) =
        AgentClient.MemoryTask(
            kind = kind,
            chatId = chatId,
            characterId = "角色甲",
            phase = "",
            batch = batch,
            from = -1,
            to = -1,
            count = 0,
            done = done,
            total = total,
            startedAt = 0,
        )

    @Test
    fun theIslandListsTheBlockingOperationsBeforeTheMemoryWork() {
        val tasks = TaskCenter.islandTasks(
            reported(
                backupOp = running(3, 10),
                restoreOp = running(1, 2),
                installs = listOf(
                    installTask("t1", "阿甲的插件", "解压中")
                ),
                scan = MemoryScanState.Running("正在收录旧聊天\n第 1 个"),
            ),
            listOf(remoteTask("organize", "聊天一", done = 6, total = 12, batch = 2)),
        )
        assertEquals(
            listOf(
                ConsoleTask.BACKUP,
                ConsoleTask.RESTORE,
                ConsoleTask.EXTENSION_INSTALL,
                ConsoleTask.MEMORY_SCAN,
                ConsoleTask.MEMORY,
            ),
            tasks.map { it.kind },
        )
        assertEquals("正在备份 3/10", tasks[0].label)
        assertEquals("正在还原 1/2", tasks[1].label)
        assertEquals("正在安装 阿甲的插件", tasks[2].label)
        assertEquals("解压中", tasks[2].detail)
        // The progress line is two lines; the panel has one, so the break becomes a separator.
        assertEquals("正在收录旧聊天 第 1 个", tasks[3].detail)
        assertEquals("6 / 12", tasks[4].detail)
    }

    @Test
    fun anAutomaticBackupIsListedBesideTheManualOneButOnlyOnce() {
        val auto = TaskCenter.islandTasks(
            reported(backupRunning = true, backupDetail = "正在写入第 4 个文件"),
            emptyList(),
        )
        assertEquals(listOf(ConsoleTask.AUTO_BACKUP), auto.map { it.kind })
        assertEquals("自动备份中", auto[0].label)
        assertEquals("正在写入第 4 个文件", auto[0].detail)

        // A manual backup owns the slot while it runs: the reader pressed it and it reports its
        // own counters, so the unattended one does not get a second row.
        val manual = TaskCenter.islandTasks(
            reported(backupOp = running(0, 0), backupRunning = true, backupDetail = "x"),
            emptyList(),
        )
        assertEquals(listOf(ConsoleTask.BACKUP), manual.map { it.kind })
        assertEquals("正在备份", manual[0].label)
    }

    @Test
    fun theRuntimesOwnListWinsOverTheLocalPass() {
        val withRemote = TaskCenter.islandTasks(
            reported(localPass = MemoryTaskState.Running("角色甲/聊天一", "聊天一", "第 2 批")),
            listOf(remoteTask("rebuild", "聊天一", done = 0, total = 0, batch = 3)),
        )
        assertEquals(1, withRemote.size)
        assertEquals("第 3 批", withRemote[0].detail)

        // Nothing reported by the runtime: the pass this app sent is the only witness.
        val local = TaskCenter.islandTasks(
            reported(localPass = MemoryTaskState.Running("角色甲/聊天一", "聊天一", "第 2 批")),
            emptyList(),
        )
        assertEquals("整理记忆 聊天一", local[0].label)
        assertEquals("第 2 批", local[0].detail)
    }

    @Test
    fun aFinishedBackupOrRestoreLeavesOneNoticeLine() {
        val ok = TaskCenter.completionNotice(ConsoleTask.BACKUP, done(true), idle())
        assertEquals(true, ok?.success)
        assertEquals("备份完成", ok?.text)

        // The reason is the sentence the page would print; the label is only the fallback.
        val failed = TaskCenter.completionNotice(ConsoleTask.BACKUP, done(false, "空间不足"), idle())
        assertEquals(false, failed?.success)
        assertEquals("备份失败：空间不足", failed?.text)
        val bare = TaskCenter.completionNotice(ConsoleTask.BACKUP, done(false, ""), idle())
        assertEquals("备份失败", bare?.text)

        val restored = TaskCenter.completionNotice(ConsoleTask.RESTORE, idle(), done(true))
        assertEquals("还原完成", restored?.text)
        val restoreFailed = TaskCenter.completionNotice(ConsoleTask.RESTORE, idle(), done(false, "空间不足"))
        assertEquals("还原失败：空间不足", restoreFailed?.text)
    }

    @Test
    fun anOperationThatEndsWhileTheConsoleIsAwayLeavesNoNotice() {
        // Running while the console is on screen: the kind is remembered so its ending can be
        // announced.
        val running = TaskCenter.noticeStep(true, ConsoleTask.BACKUP, null, running(1, 2), idle())
        assertEquals(ConsoleTask.BACKUP, running.tracked)
        assertNull(running.notice)

        // The reader went into the tavern: nothing is remembered, and a notice waiting on screen
        // is withdrawn rather than kept for their return.
        val away = TaskCenter.noticeStep(false, ConsoleTask.BACKUP, running.tracked, running(1, 2), idle())
        assertNull(away.tracked)
        assertNull(away.notice)
        assertTrue(away.clear)

        // The backup ended behind the tavern. Coming back to a finished operation is not an
        // ending the console watched, so there is nothing to announce.
        val back = TaskCenter.noticeStep(true, null, away.tracked, done(true), idle())
        assertNull(back.tracked)
        assertNull(back.notice)
    }

    @Test
    fun anOperationThatEndsOnScreenIsStillAnnounced() {
        val running = TaskCenter.noticeStep(true, ConsoleTask.BACKUP, null, running(1, 2), idle())
        val ending = TaskCenter.noticeStep(true, null, running.tracked, done(true), idle())
        assertEquals("备份完成", ending.notice?.text)
        assertNull(ending.tracked)

        // A failure keeps its reason on the same line, as before.
        val failedRun = TaskCenter.noticeStep(true, ConsoleTask.RESTORE, null, idle(), running(2, 2))
        val failed = TaskCenter.noticeStep(true, null, failedRun.tracked, idle(), done(false, "空间不足"))
        assertEquals("还原失败：空间不足", failed.notice?.text)
    }

    @Test
    fun aKindThatReportsNoEndingHasNoNotice() {
        assertNull(TaskCenter.completionNotice(ConsoleTask.MEMORY, done(true), done(true)))
        assertNull(TaskCenter.completionNotice(ConsoleTask.EXTENSION_INSTALL, done(true), idle()))
        // Still running: the state is not Done yet, so there is nothing to announce.
        assertNull(TaskCenter.completionNotice(ConsoleTask.BACKUP, running(1, 2), idle()))
        assertTrue(TaskCenter.islandTasks(reported(), emptyList()).isEmpty())
    }

    @Test
    fun aTrackedKindWithNoNoticeStopsBeingTracked() {
        // An extension install ends while the console watches; there is no line to announce, and
        // the kind it left behind must not stay tracked for a later operation to trip over.
        val step = TaskCenter.noticeStep(true, null, ConsoleTask.EXTENSION_INSTALL, idle(), idle())
        assertNull(step.tracked)
        assertNull(step.notice)
    }

    @Test
    fun severalPluginRunsAppearAsSeveralTasksInTheirOwnOrder() {
        val tasks = TaskCenter.islandTasks(
            reported(
                backupOp = running(1, 4),
                restoreOp = running(2, 3),
                installs = listOf(
                    installTask("t1", "阿甲的插件", "正在下载"),
                    installTask("t2", "阿乙的插件", "正在解压", updateFrom = "1.0", ),
                ),
            ),
            emptyList(),
        )
        assertEquals(
            listOf(
                ConsoleTask.BACKUP,
                ConsoleTask.RESTORE,
                ConsoleTask.EXTENSION_INSTALL,
                ConsoleTask.EXTENSION_INSTALL,
            ),
            tasks.map { it.kind },
        )
        // Each run keeps its own label and phase: one entry per task, update named as an update.
        assertEquals("正在安装 阿甲的插件", tasks[2].label)
        assertEquals("正在下载", tasks[2].detail)
        assertEquals("正在更新 阿乙的插件", tasks[3].label)
        assertEquals("正在解压", tasks[3].detail)
    }

    @Test
    fun pluginRunsSitBelowBackupsAndAboveMemoryWork() {
        val tasks = TaskCenter.islandTasks(
            reported(
                installs = listOf(
                    installTask("t1", "阿甲的插件", "正在写入"),
                    installTask("t2", "阿乙的插件", "正在校验"),
                ),
                scan = MemoryScanState.Running("收录旧聊天"),
            ),
            listOf(remoteTask("organize", "聊天一", done = 1, total = 5, batch = 1)),
        )
        assertEquals(
            listOf(
                ConsoleTask.EXTENSION_INSTALL,
                ConsoleTask.EXTENSION_INSTALL,
                ConsoleTask.MEMORY_SCAN,
                ConsoleTask.MEMORY,
            ),
            tasks.map { it.kind },
        )
        assertEquals("正在写入", tasks[0].detail)
        assertEquals("正在校验", tasks[1].detail)
    }

    @Test
    fun anUpdateIsNamedAsAnUpdateAndTheCancelNamesItsOwnVerb() {
        val plain = installTask("t1", "阿甲的插件", "准备")
        val update = installTask("t2", "阿乙的插件", "准备", updateFrom = "1.0", )
        val versioned = update.copy(updateTo = "2.0")
        assertEquals("安装 阿甲的插件", plain.command)
        assertEquals("取消安装", plain.cancelLabel)
        assertEquals("更新 阿乙的插件  v1.0 → v2.0", versioned.command)
        assertEquals("取消更新", versioned.cancelLabel)
    }
}
