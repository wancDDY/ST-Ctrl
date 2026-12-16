package com.tavern.app.console.pages

import com.tavern.app.console.AgentClient
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Identifiers and target folders derived from untrusted names.
 *
 * An archive entry or a repository path must resolve inside the folder it belongs to, and two
 * characters with a chat of the same name must stay two records on the task board.
 */
class ExtensionTargetTest {

    private fun tempCore(): File {
        val root = File(System.getProperty("java.io.tmpdir"), "stctrl-target-test-" + System.nanoTime())
        File(root, "public/scripts/extensions/third-party").mkdirs()
        return root
    }

    @Test
    fun aFolderNameWithParentReferencesResolvesToNothing() {
        val core = tempCore()
        try {
            assertNull(extensionDirFor(core, ""))
            assertNull(extensionDirFor(core, "."))
            assertNull(extensionDirFor(core, ".."))
            assertNull(extensionDirFor(core, "a/b"))
            assertNull(extensionDirFor(core, "a\\b"))
            assertNull(extensionDirFor(core, "..\u0000x"))

            val good = extensionDirFor(core, "My-Plugin_1.0")
            assertEquals(
                File(core, "public/scripts/extensions/third-party/My-Plugin_1.0").canonicalFile,
                good?.canonicalFile,
            )
            val unicode = extensionDirFor(core, "酒馆助手")
            assertEquals("酒馆助手", unicode?.name)
        } finally {
            core.deleteRecursively()
        }
    }

    @Test
    fun twoCharactersWithTheSameChatNameHaveDifferentBoardIds() {
        fun task(characterId: String, chatId: String) = AgentClient.MemoryTask(
            kind = "organize",
            chatId = chatId,
            characterId = characterId,
            phase = "",
            batch = 1,
            from = -1,
            to = -1,
            count = 0,
            done = 0,
            total = 0,
            startedAt = 0,
        )
        val a = task("角色甲", "聊天一")
        val b = task("角色乙", "聊天一")
        assertEquals("organize/角色甲/聊天一", a.id())
        assertEquals("organize/角色乙/聊天一", b.id())
    }
}
