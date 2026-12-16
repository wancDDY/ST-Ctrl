package com.tavern.app.console.pages

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two rules the shelf depends on, both exercised on plain directories: what counts as a preset,
 * and what happens when one name ends up on two folders.
 */
class LibraryPresetAndMergeTest {

    private fun tempLibrary(): File =
        File.createTempFile("library", "").let { file ->
            file.delete()
            file.mkdirs()
            file
        }

    private fun addCard(dir: File, id: String, name: String, versionIds: List<String>) {
        val cardDir = File(dir, id)
        File(cardDir, "versions").mkdirs()
        File(cardDir, "meta.json").writeText(JSONObject().put("id", id).put("name", name).toString(2))
        versionIds.forEach { version ->
            val vDir = File(cardDir, "versions/$version").apply { mkdirs() }
            File(vDir, "meta.json").writeText(JSONObject().put("id", version).put("format", "png").toString(2))
            File(vDir, "card.png").writeBytes(byteArrayOf(1, 2, 3))
        }
    }

    @Test
    fun `a chat completion preset is a preset`() {
        val json = JSONObject()
            .put("name", "常用")
            .put("temperature", 0.9)
            .put("prompts", org.json.JSONArray())
            .put("prompt_order", org.json.JSONArray())
        assertEquals("preset", presetKindOf(json))
    }

    @Test
    fun `a character card is not a preset`() {
        val json = JSONObject()
            .put("name", "阿甲")
            .put("description", "一段设定")
            .put("first_mes", "你好。")
        assertNull(presetKindOf(json))
    }

    @Test
    fun `a v2 card carrying both shapes stays a card`() {
        val json = JSONObject().put("temperature", 0.7)
        json.put("data", JSONObject().put("name", "阿乙").put("description", "设定"))
        assertNull(presetKindOf(json))
    }

    @Test
    fun `each kind of preset is filed under the folder its editor reads`() {
        assertEquals("OpenAI Settings", presetFolderOf(JSONObject().put("prompts", org.json.JSONArray())))
        assertEquals("TextGen Settings", presetFolderOf(JSONObject().put("genamt", 80).put("max_context", 4096)))
        assertEquals("KoboldAI Settings", presetFolderOf(JSONObject().put("sampler_order", org.json.JSONArray())))
        assertEquals("NovelAI Settings", presetFolderOf(JSONObject().put("math1_temp", 0.8)))
        assertEquals("context", presetFolderOf(JSONObject().put("story_string", "{{description}}")))
        assertEquals("instruct", presetFolderOf(JSONObject().put("input_sequence", "User:")))
        assertEquals("sysprompt", presetFolderOf(JSONObject().put("content", "一段提示")))
        assertEquals("reasoning", presetFolderOf(JSONObject().put("prefix", "<").put("suffix", ">").put("separator", "")))
    }

    @Test
    fun `a file that is not any kind of preset has no folder`() {
        assertNull(presetFolderOf(JSONObject().put("notes", "随便一段")))
    }

    @Test
    fun `two folders under one name fold into one and keep every version`() {
        val lib = tempLibrary()
        addCard(lib, "a", "阿甲", listOf("v1"))
        addCard(lib, "b", "阿甲", listOf("v2"))
        val merged = mergeDuplicateFoldersAt(lib)
        assertEquals(1, merged)
        val left = lib.listFiles()!!.filter { it.isDirectory }
        assertEquals(1, left.size)
        assertEquals(2, File(left[0], "versions").listFiles()!!.count { it.isDirectory })
    }

    @Test
    fun `a folder with another name is left alone`() {
        val lib = tempLibrary()
        addCard(lib, "a", "阿甲", listOf("v1"))
        addCard(lib, "b", "阿乙", listOf("v2"))
        assertEquals(0, mergeDuplicateFoldersAt(lib))
        assertEquals(2, lib.listFiles()!!.count { it.isDirectory })
    }

    @Test
    fun `folding removes the emptied folder instead of leaving it behind`() {
        val lib = tempLibrary()
        addCard(lib, "a", "阿甲", listOf("v1"))
        addCard(lib, "b", "阿甲", listOf("v2"))
        mergeDuplicateFoldersAt(lib)
        val left = lib.listFiles()!!.filter { it.isDirectory }
        assertTrue(left.none { it.name == "b" })
    }

    @Test
    fun `deploying a preset writes it into the folder its editor reads`() {
        val library = tempLibrary()
        val core = tempLibrary()
        val preset = JSONObject()
            .put("name", "常用")
            .put("temperature", 0.9)
            .put("prompts", org.json.JSONArray())
            .put("prompt_order", org.json.JSONArray())
        val cardDir = File(library, "a")
        val versionDir = File(cardDir, "versions/v1").apply { mkdirs() }
        File(cardDir, "meta.json").writeText(
            JSONObject().put("id", "a").put("name", "阿甲的预设").put("kind", "preset").toString(2)
        )
        File(versionDir, "card.json").writeText(preset.toString(2))
        File(versionDir, "meta.json").writeText(
            JSONObject().put("id", "v1").put("name", "阿甲的预设").put("format", "json")
                .put("version", "v1").toString(2)
        )
        val card = loadLibraryAt(library, File(core, "data/default-user/characters")).single()
        val deployed = deployPresetVersionAt(library, card, card.versions.single(), core)
        assertTrue(deployed)
        assertTrue(File(core, "data/default-user/OpenAI Settings/阿甲的预设 v1.json").isFile)
    }

    @Test
    fun `a deployed preset is reported as installed on the next read`() {
        val library = tempLibrary()
        val core = tempLibrary()
        val cardDir = File(library, "a")
        val versionDir = File(cardDir, "versions/v1").apply { mkdirs() }
        File(cardDir, "meta.json").writeText(
            JSONObject().put("id", "a").put("name", "阿甲的预设").put("kind", "preset").toString(2)
        )
        File(versionDir, "card.json").writeText(
            JSONObject().put("name", "x").put("prompts", org.json.JSONArray()).toString(2)
        )
        File(versionDir, "meta.json").writeText(
            JSONObject().put("id", "v1").put("name", "阿甲的预设").put("format", "json").toString(2)
        )
        val charsDir = File(core, "data/default-user/characters")
        val before = loadLibraryAt(library, charsDir).single()
        assertEquals(null, before.deployedVersion)
        deployPresetVersionAt(library, before, before.versions.single(), core)
        val after = loadLibraryAt(library, charsDir).single()
        assertTrue(after.deployedVersion != null)
    }

    @Test
    fun `the same file imported twice is a duplicate, whatever folder it would land in`() {
        val library = tempLibrary()
        val preset = JSONObject()
            .put("name", "常用")
            .put("temperature", 0.9)
            .put("prompts", org.json.JSONArray())
        val source = File.createTempFile("preset", ".json").apply { writeText(preset.toString(2)) }
        try {
            val first = importCardIntoLibraryAt(library, source, null, "", KIND_PRESET)
            assertTrue(first is ImportOutcome.Ok)
            val second = importCardIntoLibraryAt(library, source, null, "", KIND_CARD)
            assertTrue("a second copy must be reported, not filed again", second is ImportOutcome.Duplicate)
        } finally {
            source.delete()
            library.deleteRecursively()
        }
    }

    @Test
    fun `folding two folders that hold the same version leaves one row`() {
        val lib = tempLibrary()
        val body = JSONObject().put("name", "阿甲").put("description", "同一份").toString(2)
        for ((entry, version) in listOf("a" to "v1", "b" to "v2")) {
            val cardDir = File(lib, entry)
            val versionDir = File(cardDir, "versions/$version").apply { mkdirs() }
            File(cardDir, "meta.json").writeText(JSONObject().put("id", entry).put("name", "阿甲").toString(2))
            File(versionDir, "card.json").writeText(body)
            File(versionDir, "meta.json").writeText(
                JSONObject().put("id", version).put("format", "json").put("version", version).toString(2)
            )
        }
        mergeDuplicateFoldersAt(lib)
        val left = lib.listFiles()!!.filter { it.isDirectory }.single()
        assertEquals(1, File(left, "versions").listFiles()!!.count { it.isDirectory })
    }

    @Test
    fun `a card and a world book under one name are not folded together`() {
        val lib = tempLibrary()
        for ((entry, kind) in listOf("a" to KIND_CARD, "b" to KIND_WORLD)) {
            val cardDir = File(lib, entry)
            val versionDir = File(cardDir, "versions/v1").apply { mkdirs() }
            File(cardDir, "meta.json").writeText(
                JSONObject().put("id", entry).put("name", "旧宅").put("kind", kind).toString(2)
            )
            File(versionDir, "card.json").writeText(JSONObject().put("name", "旧宅").toString(2))
            File(versionDir, "meta.json").writeText(
                JSONObject().put("id", "v1").put("format", "json").toString(2)
            )
        }
        assertEquals(0, mergeDuplicateFoldersAt(lib))
        assertEquals(2, lib.listFiles()!!.count { it.isDirectory })
    }
}
