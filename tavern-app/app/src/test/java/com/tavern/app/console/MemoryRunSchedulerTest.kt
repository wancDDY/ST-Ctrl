package com.tavern.app.console

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When an unattended pass may start. One chance per launch leaves a chat forty floors behind
 * with the switch on and nothing dispatching, so the screen value is the only thing that holds
 * a pass back.
 */
class MemoryRunSchedulerTest {

    @Test
    fun theTavernPageHoldsThePassBackOnlyWhileAReplyIsBeingWritten() {
        // Between replies there is nothing to queue behind, and a reader who lives in the chat
        // needs the pass to run there: waiting for them to leave meant it never ran at all.
        assertTrue(
            shouldDispatchMemoryNow(
                "webview", appInForeground = true,
                generationBusy = false, generationSettled = true,
            )
        )
        // A reply is being written right now: a consolidation call goes to the same provider and
        // would land in front of the words the reader is waiting for.
        assertFalse(
            shouldDispatchMemoryNow(
                "webview", appInForeground = true,
                generationBusy = true, generationSettled = true,
            )
        )
        // The reply just ended; starting now can still collide with the next send.
        assertFalse(
            shouldDispatchMemoryNow(
                "webview", appInForeground = true,
                generationBusy = false, generationSettled = false,
            )
        )
        assertTrue(shouldDispatchMemoryNow("webview", appInForeground = false))
        // With the app put away the pass runs even while a reply is still being written: nothing
        // pauses the WebView, and waiting for the reader to leave left chat-only readers with none.
        assertTrue(
            shouldDispatchMemoryNow(
                "webview", appInForeground = false,
                generationBusy = true, generationSettled = false,
            )
        )
    }

    @Test
    fun everywhereElseLetsItRun() {
        assertTrue(shouldDispatchMemoryNow("console", appInForeground = true))
        assertTrue(shouldDispatchMemoryNow("resume", appInForeground = true))
        assertTrue(shouldDispatchMemoryNow("startup", appInForeground = false))
    }
}

class ScheduledChatTest {

    private fun chat(
        chatId: String,
        pending: Int,
        disabled: Boolean = false,
        characterId: String = "角色甲",
    ) = AgentClient.ChatMemory(
        chatId = chatId,
        characterId = characterId,
        messageCount = 40,
        lastIndex = 30,
        pending = pending,
        restarted = false,
        entries = 10,
        digestChars = 100,
        updatedAt = 0,
        lastError = "",
        failures = 0,
        busy = false,
        disabled = disabled,
    )

    private fun state(
        lastInjectedChat: String,
        lastInjectedAt: Long,
        chats: List<AgentClient.ChatMemory>,
        lastInjectedCharacter: String = "",
    ) = AgentClient.ChatMemoryState(
        enabled = true,
        modelTakeover = true,
        chats = chats,
        lastInjectedChat = lastInjectedChat,
        lastInjectedCharacter = lastInjectedCharacter,
        lastInjectedAt = lastInjectedAt,
    )

    private val now = 1_000_000_000L

    @Test
    fun aChatWithItsSwitchOffIsNotBehind() {
        // The backlog is deliberate: the reader said this chat is not to be read. Dispatching it
        // spends a call to be told there was nothing to do, and the row then reports a pass that
        // "finished" for a chat nobody asked about.
        val picked = scheduledChat(
            state("甲聊天.jsonl", now - 60_000L, listOf(chat("甲聊天", pending = 40, disabled = true))),
            threshold = 10,
        )
        assertNull(picked)
    }

    @Test
    fun theChatThatWasJustReadIsTheOneThatGetsRead() {
        val picked = scheduledChat(
            state(
                "甲聊天.jsonl", now - 60_000L,
                listOf(chat("乙聊天", pending = 40), chat("甲聊天", pending = 12)),
            ),
            threshold = 10,
        )
        assertEquals("甲聊天", picked?.chatId)
    }

    @Test
    fun aSharedChatNameIsNotAReasonToReadTheOtherCharacter() {
        // The tavern names a chat after the date it was opened. Two characters read on the same
        // day therefore have chats of the same name, and only the character says which is open:
        // the open chat wins even though the other one is further behind.
        val picked = scheduledChat(
            state(
                "聊天一.jsonl", now - 60_000L,
                listOf(
                    chat("聊天一", pending = 40, characterId = "角色乙"),
                    chat("聊天一", pending = 12, characterId = "角色甲"),
                ),
                lastInjectedCharacter = "角色甲",
            ),
            threshold = 10,
        )
        assertEquals("角色甲", picked?.characterId)
    }

    @Test
    fun aShortBacklogOrASwitchAtZeroWaits() {
        assertNull(
            scheduledChat(
                state("甲聊天.jsonl", now, listOf(chat("甲聊天", pending = 3))),
                threshold = 10,
            ),
        )
        // Zero is "never" — the reader keeps it manual.
        assertNull(
            scheduledChat(
                state("甲聊天.jsonl", now, listOf(chat("甲聊天", pending = 40))),
                threshold = 0,
            ),
        )
    }
}

class AutoRunOutcomeTest {

    private fun report(
        processed: Int = 0,
        remaining: Int = 0,
        declinedFloors: Int = 0,
        skipReason: String = "",
    ) = AgentClient.MemoryRunReport(
        processed = processed,
        skipped = 0,
        failed = 0,
        remaining = remaining,
        declinedFloors = declinedFloors,
        skipReason = skipReason,
    )

    @Test
    fun aPassThatNeverStartedSaysWhy() {
        // A growing backlog looks the same whether the pass ran and fell short or never started.
        // Reporting both as "finished this round" is what made it look like work was happening.
        assertEquals(
            "自动整理未开始：《角色甲》在等上一次失败的冷却，仍有 13 层待整理",
            autoRunOutcomeText("角色甲", report(remaining = 13, skipReason = "cooldown")),
        )
        assertEquals(
            "自动整理未开始：《角色甲》的记忆来自更新的应用版本",
            autoRunOutcomeText("角色甲", report(skipReason = "schema-too-new")),
        )
        assertEquals(
            "自动整理未开始：《角色甲》的记忆已关闭",
            autoRunOutcomeText("角色甲", report(skipReason = "disabled")),
        )
    }

    @Test
    fun aPassThatRanReportsWhatItDid() {
        assertEquals("自动整理未能启动", autoRunOutcomeText("角色甲", null))
        assertEquals(
            "自动整理完成：角色甲 有 3 条没有整理",
            autoRunOutcomeText("角色甲", report(declinedFloors = 3)),
        )
        assertEquals(
            "自动整理：角色甲 没有新消息需要整理",
            autoRunOutcomeText("角色甲", report()),
        )
        assertEquals(
            "自动整理完成本轮：角色甲 仍有 7 条待整理",
            autoRunOutcomeText("角色甲", report(processed = 2, remaining = 7)),
        )
        assertEquals(
            "自动整理完成：角色甲",
            autoRunOutcomeText("角色甲", report(processed = 2)),
        )
    }
}
