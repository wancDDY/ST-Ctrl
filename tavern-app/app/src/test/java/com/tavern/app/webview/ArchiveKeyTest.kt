package com.tavern.app.webview

import org.junit.Assert.assertEquals
import org.junit.Test

class ArchiveKeyTest {

    /**
     * The expected value comes from the service's own `chatKey`: sha1 of "owner/file", first
     * sixteen hex characters. A mismatch here means the page reads a state file that does not
     * exist and silently stops hiding anything.
     */
    @Test
    fun `the archive key matches the service`() {
        assertEquals(
            "4c7166ea0d1c0664",
            archiveStateKey("阿甲", "阿甲 - 2026-11-20@16h20m00s000ms.jsonl"),
        )
    }

    @Test
    fun `a key is sixteen characters of hex`() {
        val key = archiveStateKey("乙", "乙 - x.jsonl")
        assertEquals(16, key.length)
        assertEquals(true, key.all { it in "0123456789abcdef" })
    }
}
