package com.tavern.app.console.pages

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One archive holding everything a backup holds: many character cards, the same card twice, world
 * books, presets, chats and settings. The card files here are json so the routing can be exercised
 * on the JVM; the png path goes through the same entry point.
 */
class ArchiveScaleTest {

    private fun tempDir(): File =
        File.createTempFile("lib", "").let { file ->
            file.delete()
            file.mkdirs()
            file
        }

    private fun card(name: String): ByteArray = JSONObject()
        .put("name", name)
        .put("description", "一段设定")
        .put("first_mes", "你好。")
        .toString(2).toByteArray()

    private fun world(name: String): ByteArray = JSONObject()
        .put("name", name)
        .put("entries", JSONObject().put("0", JSONObject().put("key", org.json.JSONArray())))
        .toString(2).toByteArray()

    private fun preset(name: String): ByteArray = JSONObject()
        .put("name", name)
        .put("temperature", 0.8)
        .put("prompts", org.json.JSONArray())
        .toString(2).toByteArray()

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

    @Test
    fun `a mixed archive is classified by folder and keeps one folder per card`() {
        val entries = LinkedHashMap<String, ByteArray>()
        // Names carry a suffix marker that is not a version: a bare trailing number folds away,
        // so these would read as one card and join one folder.
        for (i in 1..30) entries["data/default-user/characters/阿甲${i}号.json"] = card("阿甲${i}号")
        // The same card arriving twice, twice more: one copy under a flat folder, one under a subfolder.
        for (i in 1..5) entries["data/default-user/characters/副本/阿甲1号副本$i.json"] = card("阿甲1号")
        for (suffix in listOf("甲", "乙", "丙")) {
            entries["data/default-user/worlds/旧宅$suffix.json"] = world("旧宅$suffix")
            entries["data/default-user/OpenAI Settings/常用$suffix.json"] = preset("常用$suffix")
        }
        for (i in 1..50) entries["data/default-user/chats/阿甲1/第${i}段.jsonl"] = "{}".toByteArray()
        entries["data/default-user/settings.json"] = "{}".toByteArray()
        entries["data/default-user/themes/深色.json"] = "{}".toByteArray()

        val zip = zipOf(entries)
        val dest = tempDir()
        val library = tempDir()
        try {
            val unpacked = unpackCardArchive(zip, dest)
            // 30 cards + 5 copies + 3 world books + 3 presets; chats, settings and themes dropped.
            assertEquals(41, unpacked.size)

            val kinds = unpacked.mapNotNull { entry ->
                val json = if (entry.file.extension.equals("json", ignoreCase = true)) cardJsonOf(entry.file) else null
                libraryKindOfPath(entry.path, json)?.let { entry.file to it }
            }
            assertEquals(41, kinds.size)

            val index = buildLibraryIndex(library)
            val report = kinds.map { (file, kind) -> importCardIntoLibraryAt(library, file, null, "", kind, index) }
            assertEquals(30 + 3 + 3, report.count { it is ImportOutcome.Ok && it.isNewEntry })
            assertEquals(5, report.count { it is ImportOutcome.Duplicate })

            val loaded = loadLibraryAt(library, File(library, "characters"))
            val dirs = library.listFiles()!!.filter { it.isDirectory }
            val withVersions = dirs.count { File(it, "versions").listFiles()?.isNotEmpty() == true }
            assertEquals("dirs=${dirs.size} withVersions=$withVersions", 36, loaded.size)
            val names = loaded.map { it.name }
            assertEquals(names.size, names.distinct().size)
        } finally {
            zip.delete()
            dest.deleteRecursively()
            library.deleteRecursively()
        }
    }

    @Test
    fun `the unpack budget counts files kept, not entries walked`() {
        val entries = LinkedHashMap<String, ByteArray>()
        for (i in 1..40) entries["data/default-user/chats/阿甲/第${i}段.jsonl"] = "{}".toByteArray()
        entries["data/default-user/characters/阿甲.json"] = card("阿甲")
        val zip = zipOf(entries)
        val dest = tempDir()
        try {
            val unpacked = unpackCardArchive(zip, dest, maxFiles = 1)
            assertEquals(1, unpacked.size)
            assertTrue(unpacked.single().path.endsWith("阿甲.json"))
        } finally {
            zip.delete()
            dest.deleteRecursively()
        }
    }
}
