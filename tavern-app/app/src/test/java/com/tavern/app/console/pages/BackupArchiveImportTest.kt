package com.tavern.app.console.pages

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A backup of the whole core arrives as one archive: characters, world books and presets in the
 * folders the core itself uses. What each entry is comes from that path, and this walks the same
 * route the import takes, off-device.
 */
class BackupArchiveImportTest {

    private fun tempDir(): File =
        File.createTempFile("lib", "").let { file ->
            file.delete()
            file.mkdirs()
            file
        }

    private fun zipOf(entries: Map<String, ByteArray>): File {
        val zip = File.createTempFile("archive", ".zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            for ((name, bytes) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(bytes)
                out.closeEntry()
            }
        }
        return zip
    }

    private fun cardJson(name: String): ByteArray = JSONObject()
        .put("name", name)
        .put("description", "一段设定")
        .put("first_mes", "你好。")
        .toString().toByteArray()

    private fun presetJson(): ByteArray = JSONObject()
        .put("name", "常用")
        .put("temperature", 0.9)
        .put("prompts", org.json.JSONArray())
        .toString().toByteArray()

    private fun worldJson(): ByteArray = JSONObject()
        .put("name", "旧宅")
        .put("entries", JSONObject().put("0", JSONObject().put("key", org.json.JSONArray())))
        .toString().toByteArray()

    @Test
    fun `a backup archive is read by the folders it came in`() {
        val zip = zipOf(
            mapOf(
                "data/default-user/characters/阿甲.json" to cardJson("阿甲"),
                "data/default-user/worlds/旧宅.json" to worldJson(),
                "data/default-user/OpenAI Settings/常用.json" to presetJson(),
                "data/default-user/settings.json" to "{}".toByteArray(),
            )
        )
        val dest = tempDir()
        try {
            val entries = unpackCardArchive(zip, dest)
            val kinds = entries.associate { entry ->
                entry.path.substringAfterLast('/') to libraryKindOfPath(entry.path, cardJsonOf(entry.file))
            }
            assertEquals(KIND_CARD, kinds["阿甲.json"])
            assertEquals(KIND_WORLD, kinds["旧宅.json"])
            assertEquals(KIND_PRESET, kinds["常用.json"])
            assertNull(kinds["settings.json"])
        } finally {
            zip.delete()
            dest.deleteRecursively()
        }
    }

    @Test
    fun `each kind lands in the library under its own meta`() {
        val zip = zipOf(
            mapOf(
                "data/default-user/characters/阿甲.json" to cardJson("阿甲"),
                "data/default-user/worlds/旧宅.json" to worldJson(),
                "data/default-user/OpenAI Settings/常用.json" to presetJson(),
            )
        )
        val dest = tempDir()
        val library = tempDir()
        try {
            val entries = unpackCardArchive(zip, dest)
            for (entry in entries) {
                val kind = libraryKindOfPath(entry.path, cardJsonOf(entry.file)) ?: continue
                importCardIntoLibraryAt(library, entry.file, null, "", kind)
            }
            val loaded = loadLibraryAt(library, File(library, "characters"))
            val byName = loaded.associate { it.name to it.kind }
            assertEquals(KIND_CARD, byName["阿甲"])
            assertEquals(KIND_WORLD, byName["旧宅"])
            assertEquals(KIND_PRESET, byName["常用"])
        } finally {
            zip.delete()
            dest.deleteRecursively()
            library.deleteRecursively()
        }
    }

    @Test
    fun `a world book deploys into the core's own world folder`() {
        val library = tempDir()
        val core = tempDir()
        val source = File.createTempFile("book", ".json").apply { writeBytes(worldJson()) }
        try {
            val outcome = importCardIntoLibraryAt(library, source, null, "", KIND_WORLD)
            assertTrue(outcome is ImportOutcome.Ok)
            val card = loadLibraryAt(library, File(core, "data/default-user/characters")).single()
            assertTrue(deployVersionAt(library, card, card.versions.single(), core))
            val written = File(core, "data/default-user/worlds").listFiles()!!.filter { it.isFile }
            assertEquals(1, written.size)
            assertTrue(written.single().name.startsWith("旧宅"))
        } finally {
            source.delete()
            library.deleteRecursively()
            core.deleteRecursively()
        }
    }

    @Test
    fun `a chat inside the archive is not a library item`() {
        val zip = zipOf(
            mapOf(
                "data/default-user/chats/阿甲/很久以前.jsonl" to "{}".toByteArray(),
                "data/default-user/backups/2026.jsonl" to "{}".toByteArray(),
            )
        )
        val dest = tempDir()
        try {
            val entries = unpackCardArchive(zip, dest)
            assertTrue(entries.isEmpty())
        } finally {
            zip.delete()
            dest.deleteRecursively()
        }
    }
}
