package com.tavern.app.console.pages

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Undeploying a card is removing it from the tavern, and the tavern keeps state outside the card
 * file: the world books the card brought, the world info rows keyed by its name. The core never
 * removes a world file itself, so leaving that to it left a book with no card to belong to.
 */
class UndeployCleanupTest {

    private fun core(): File =
        File.createTempFile("undeploy-core", "").let { file ->
            file.delete()
            File(file, "data/default-user/characters").mkdirs()
            File(file, "data/default-user/worlds").mkdirs()
            File(file, "data/default-user/thumbnails/avatar").mkdirs()
            file
        }

    private fun book(core: File, name: String): File =
        File(core, "data/default-user/worlds/$name.json").apply { writeText("""{"entries":{}}""") }

    /** A library folder holding one version, with the meta a deploy would have written. */
    private fun library(cardId: String, versionId: String, coreName: String, bookName: String): Pair<File, LibraryCard> {
        val cards = File.createTempFile("undeploy-cards", "").let { file ->
            file.delete()
            file.mkdirs()
            file
        }
        val versionDir = File(cards, "$cardId/versions/$versionId").apply { mkdirs() }
        val body = File(versionDir, "card.json")
        body.writeText(
            JSONObject()
                .put("data", JSONObject().put("character_book", JSONObject().put("name", bookName)))
                .toString()
        )
        val meta = JSONObject()
            .put("id", versionId)
            .put("name", "阿甲")
            .put("format", "json")
            .put("coreFileName", coreName)
            .put("coreStatus", "installed")
        File(versionDir, "meta.json").writeText(meta.toString())
        val card = LibraryCard(
            id = cardId,
            name = "阿甲",
            meta = JSONObject(),
            versions = emptyList(),
            coreFileName = coreName,
        )
        val version = LibraryVersion(
            id = versionId,
            name = "阿甲",
            format = "json",
            file = body,
            meta = meta,
            imported = true,
            coreFileName = coreName,
        )
        return cards to card
    }

    private fun settingsWithRow(core: File, label: String) {
        val settings = JSONObject().put(
            "world_info",
            JSONObject().put(
                "charLore",
                JSONArray().put(JSONObject().put("name", label).put("extraBooks", JSONArray())),
            ),
        )
        File(core, "data/default-user/settings.json").writeText(settings.toString())
    }

    @Test
    fun `undeploying removes the book only that card named`() {
        val core = core()
        val (cards, card) = library("c1", "v1", "阿甲.png", "阿甲的世界书")
        File(core, "data/default-user/characters/阿甲.png").writeText("png")
        val orphan = book(core, "阿甲的世界书")
        settingsWithRow(core, "阿甲")

        val ok = undeployVersionAt(cards, card, versionOf(cards, "c1", "v1"), core)

        assertTrue(ok)
        assertFalse(File(core, "data/default-user/characters/阿甲.png").exists())
        assertFalse("the book the card brought goes with it", orphan.exists())
        val settings = JSONObject(File(core, "data/default-user/settings.json").readText())
        assertEquals(0, settings.getJSONObject("world_info").getJSONArray("charLore").length())
    }

    @Test
    fun `a book another card still uses stays`() {
        val core = core()
        val (cards, card) = library("c2", "v1", "阿乙.png", "共用的世界书")
        File(core, "data/default-user/characters/阿乙.png").writeText("png")
        val shared = book(core, "共用的世界书")
        // Another character still has this book selected, which is what keeps it alive.
        val settings = JSONObject().put(
            "world_info",
            JSONObject().put(
                "charLore",
                JSONArray()
                    .put(JSONObject().put("name", "阿乙").put("extraBooks", JSONArray()))
                    .put(
                        JSONObject().put("name", "阿丙")
                            .put("extraBooks", JSONArray().put("共用的世界书")),
                    ),
            ),
        )
        File(core, "data/default-user/settings.json").writeText(settings.toString())

        undeployVersionAt(cards, card, versionOf(cards, "c2", "v1"), core)

        assertTrue("a book another character still uses is kept", shared.exists())
    }

    private fun versionOf(cards: File, cardId: String, versionId: String): LibraryVersion {
        val dir = File(cards, "$cardId/versions/$versionId")
        return LibraryVersion(
            id = versionId,
            name = "阿甲",
            format = "json",
            file = File(dir, "card.json"),
            meta = JSONObject(File(dir, "meta.json").readText()),
            imported = true,
            coreFileName = "阿甲.png",
        )
    }
}
