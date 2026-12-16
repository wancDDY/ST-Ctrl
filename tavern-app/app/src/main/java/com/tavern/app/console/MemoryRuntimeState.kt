package com.tavern.app.console

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/**
 * What the memory service reports as running, polled while a page is reading it.
 *
 * The passes and the index queue belong to the service, not to the page that happens to be open:
 * a pass started elsewhere, or before the screen, shows up here the moment the service names it.
 * Each flow starts with its first collector and stops when the last one leaves, so a reader who
 * returns to the page starts one poll rather than stacking a second on top of the first.
 */
object MemoryRuntimeState {

    // A poll outlives the last collector by a few seconds on purpose: stepping from the list into
    // a chat would otherwise drop the subscription and start over on the way back.
    private const val IDLE_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Passes and rebuilds in flight, keyed by [memoryChatKey].
     *
     * The answer has to name the character as well as the chat: the tavern files a chat under a
     * name inside one character's folder, so a pass on one character's chat would otherwise mark
     * every other character's chat of that name as being read.
     */
    val passes: StateFlow<Map<String, AgentClient.MemoryTask>> = flow {
        while (true) {
            val port = AgentClient.findPort()
            emit(
                port?.let { AgentClient.memoryTasks(it) }
                    ?.filter { it.kind == "organize" || it.kind == "rebuild" }
                    ?.associateBy { memoryChatKey(it.characterId, it.chatId) }
                    ?: emptyMap()
            )
            delay(3_000L)
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(IDLE_MS), emptyMap())

    /**
     * The index queue: how many chats have none, whether a batch is working through them, and how
     * far the chat it is on has got. Null until the service answers.
     */
    val overview: StateFlow<AgentClient.WarmOverview?> = flow {
        while (true) {
            val port = AgentClient.findPort()
            emit(port?.let { AgentClient.memoryWarmOverview(it) })
            delay(8_000L)
        }
    }.stateIn(scope, SharingStarted.WhileSubscribed(IDLE_MS), null)
}
