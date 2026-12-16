package com.tavern.app.console.pages

import android.os.Build
import android.util.Base64
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import org.json.JSONArray
import org.json.JSONObject

data class CharCardInfo(
    val name: String,
    val description: String,
    val avatarPath: String,
    val fsName: String = "",        // filesystem entry name (dir or filename w/o ext)
    val personality: String = "",
    val firstMessage: String = "",
    val scenario: String = "",
    val creator: String = "",
    val tags: List<String> = emptyList(),
    val version: String = "",
    val regexScripts: List<RegexScriptInfo> = emptyList(),
    val helperScripts: List<HelperScriptInfo> = emptyList(),
    val worldBooks: List<WorldBookInfo> = emptyList(),
    // SillyTavern lists only `characters/*.png`, read flat and with a case-sensitive
    // suffix. A card that breaks either rule is on disk but will never appear in the
    // tavern, so the console has to say so instead of pretending the card works.
    val coreReadable: Boolean = true,
    // Library bookkeeping: cards live in the app-private library; format and the
    // installed flag decide which detail actions a card offers.
    val format: String = "png",     // "png" | "json"
    val libraryId: String = "",
    val libraryVersionId: String = "",
    val coreFileName: String = "",  // name of the core copy, when installed
    val imported: Boolean = false,  // a core copy exists
    val source: String = "",        // "core-migrated" | "imported"
)
data class WorldBookEntry(
    val key: String,
    val comment: String,
    val content: String = "",
    val keys: List<String> = emptyList(),
    val secondaryKeys: List<String> = emptyList()
)
data class WorldBookInfo(
    val name: String,
    val path: String,
    val entryCount: Int = 0,
    val entries: List<WorldBookEntry> = emptyList(),
    // Where the book came from: embedded in the card, bound by the character, a
    // global selection, or a file that merely shares the character's name.
    val origin: String = ""
)
data class RegexScriptInfo(
    val name: String,
    val findRegex: String = "",
    val replaceString: String = "",
    val enabled: Boolean = true
)
/** A script the card ships for the TavernHelper extension. */
data class HelperScriptInfo(
    val name: String,
    val enabled: Boolean = true,
    val type: String = "script"
)
internal fun parseCharCard(pngFile: File): JSONObject? {
    var dis: DataInputStream? = null
    return try {
        dis = DataInputStream(FileInputStream(pngFile))
        dis.skipBytes(8)
        var result: JSONObject? = null
        while (result == null) {
            val len = dis.readInt()
            val type = ByteArray(4); dis.readFully(type)
            val typeStr = String(type, Charsets.US_ASCII)
            when {
                typeStr == "IEND" -> break
                typeStr == "tEXt" -> {
                    val data = ByteArray(len); dis.readFully(data); dis.skipBytes(4)
                    val nullIdx = data.indexOf(0)
                    val kw = String(data, 0, nullIdx, Charsets.US_ASCII)
                    if (nullIdx > 0 && (kw == "chara" || kw == "ccv3")) {
                        val b64 = String(data, nullIdx + 1, data.size - nullIdx - 1, Charsets.UTF_8)
                        result = JSONObject(String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8))
                    }
                }
                else -> dis.skipBytes(len + 4)
            }
        }
        result
    } catch (_: Exception) { null }
    finally { dis?.close() }
}

// Helpers: extract extensions from card JSON
/** Navigate card JSON → data → field, falling back to top-level. */
internal fun cardData(json: JSONObject): JSONObject = json.optJSONObject("data") ?: json
/**
 * Scripts the card hands to TavernHelper. Most cards run their variable, status-bar
 * and table logic from here rather than from plain regex, so a card listing that
 * shows only regex_scripts is incomplete; folders nest their children.
 */
private fun extractHelperScripts(json: JSONObject): List<HelperScriptInfo> {
    val root = cardData(json).optJSONObject("extensions")
        ?.optJSONObject("tavern_helper")
        ?.optJSONArray("scripts") ?: return emptyList()
    val out = mutableListOf<HelperScriptInfo>()

    fun walk(arr: org.json.JSONArray?) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val node = arr.optJSONObject(i) ?: continue
            val type = node.optString("type", "script")
            val scriptName = node.optString("name", "")
            if (scriptName.isNotBlank() && type != "folder") {
                if (out.none { it.name == scriptName }) {
                    out.add(HelperScriptInfo(scriptName, node.optBoolean("enabled", true), type))
                }
            }
            walk(node.optJSONArray("scripts"))
        }
    }
    walk(root)
    return out
}
/** Extract regex scripts from the character card extensions.
 *  ST stores these under data.extensions.regex_scripts (a JSONArray). */
private fun extractRegex(json: JSONObject): List<RegexScriptInfo> {
    val out = mutableListOf<RegexScriptInfo>()

    fun addFromArray(arr: org.json.JSONArray?) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val sn = s.optString("scriptName", s.optString("name", ""))
            if (sn.isNotBlank() && out.none { it.name == sn }) {
                out.add(RegexScriptInfo(
                    name = sn,
                    findRegex = s.optString("findRegex", ""),
                    replaceString = s.optString("replaceString", ""),
                    enabled = !s.optBoolean("disabled", false)
                ))
            }
        }
    }

    fun addFromObject(obj: org.json.JSONObject?) {
        if (obj == null) return
        val keys = obj.keys()
        while (keys.hasNext()) {
            val s = obj.optJSONObject(keys.next()) ?: continue
            val sn = s.optString("scriptName", s.optString("name", ""))
            if (sn.isNotBlank() && out.none { it.name == sn }) {
                out.add(RegexScriptInfo(
                    name = sn,
                    findRegex = s.optString("findRegex", ""),
                    replaceString = s.optString("replaceString", ""),
                    enabled = !s.optBoolean("disabled", false)
                ))
            }
        }
    }

    val exts = cardData(json).optJSONObject("extensions") ?: json.optJSONObject("extensions") ?: return out
    // Primary: regex_scripts as array (ST's actual key)
    addFromArray(exts.optJSONArray("regex_scripts"))
    // Also try regex_scripts as object
    addFromObject(exts.optJSONObject("regex_scripts"))
    // Fallback: regex.scripts (alternate format)
    val regexObj = exts.optJSONObject("regex")
    if (regexObj != null) {
        addFromArray(regexObj.optJSONArray("scripts"))
        addFromObject(regexObj.optJSONObject("scripts"))
    }

    return out
}
/** Parse entries from a JSON object or array into full entry data. */
private fun parseEntries(entriesObj: Any?): Pair<Int, List<WorldBookEntry>> {
    val list = mutableListOf<WorldBookEntry>()
    var count = 0
    fun addEntry(key: String, entry: JSONObject) {
        val comment = entry.optString("comment", entry.optString("key", key))
        val content = entry.optString("content", "")
        val keys = mutableListOf<String>()
        val kArr = entry.optJSONArray("keys")
        if (kArr != null) for (i in 0 until kArr.length()) keys.add(kArr.optString(i, ""))
        val skArr = entry.optJSONArray("secondary_keys")
        val secondaryKeys = mutableListOf<String>()
        if (skArr != null) for (i in 0 until skArr.length()) secondaryKeys.add(skArr.optString(i, ""))
        list.add(WorldBookEntry(key, comment, content, keys, secondaryKeys))
        count++
    }
    when (entriesObj) {
        is JSONObject -> {
            val keys = entriesObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val entry = entriesObj.optJSONObject(k) ?: continue
                addEntry(k, entry)
            }
        }
        is org.json.JSONArray -> {
            for (i in 0 until entriesObj.length()) {
                val entry = entriesObj.optJSONObject(i) ?: continue
                val key = entry.optString("key", entry.optString("uid", "$i"))
                addEntry(key, entry)
            }
        }
    }
    return count to list
}
/**
 * The world info selections, wherever this core keeps them.
 *
 * SillyTavern 1.19 moved them to settings.world_info_settings.world_info; older cores
 * used settings.world_info. Reading only the old key silently showed every card with
 * just its embedded book, and the delete missed the additional ones.
 */
private fun worldInfoSelections(settings: JSONObject?): JSONObject? {
    val nested = settings?.optJSONObject("world_info_settings")?.optJSONObject("world_info")
    return nested ?: settings?.optJSONObject("world_info")
}
/** The core of a name: decoration, versions and punctuation removed. */
private fun nameCore(value: String): String {
    return value
        .replace(Regex("[《》【】\\[\\]()（）<>\"'`·・,，.。!！?？:：;；、\\s]+"), " ")
        .split(" ")
        .filter { it.isNotBlank() && !it.matches(Regex("(?i)v?\\d+([._-]\\d+)*")) }
        .maxByOrNull { token -> token.count { it.code > 0x2E80 } }
        .orEmpty()
        .lowercase()
}
/**
 * Whether a world book file belongs to a card by name.
 *
 * A book created by a script is named after the character with a suffix of the
 * script's own and is registered as nobody's book, so the name is the only link
 * left. The comparison runs on the identifying core of both names and only accepts
 * a prefix match, which keeps a book named after a longer title out of a card whose
 * name is only a prefix of it.
 */
private fun relatedWorldName(fileName: String, cardName: String, cardFsName: String): Boolean {
    val fileCore = nameCore(fileName)
    if (fileCore.length < 2) return false
    return listOf(cardName, cardFsName).any { candidate ->
        val core = nameCore(candidate)
        core.length >= 2 && (fileCore.startsWith(core) || core.startsWith(fileCore))
    }
}
/** The core's world book file for a name, if one exists. */
private fun worldFileFor(coreDir: File, name: String): File? {
    if (name.isBlank()) return null
    val dir = File(coreDir, "data/default-user/worlds")
    if (!dir.exists()) return null
    File(dir, name).takeIf { it.isFile }?.let { return it }
    File(dir, "$name.json").takeIf { it.isFile }?.let { return it }
    return dir.listFiles()?.firstOrNull {
        it.isFile && it.nameWithoutExtension.equals(name, ignoreCase = true)
    }
}
/**
 * World books that only the card being deleted referred to. SillyTavern never removes
 * world files itself, so a card that carried its own book leaves it behind; a file is
 * removed only when no remaining card names it and it is not selected globally.
 */
internal fun orphanedWorldBooks(
    coreDir: File,
    deletedCard: File,
    candidates: Set<String>,
    deletedLabels: Set<String>,
): List<File> {
    if (candidates.isEmpty()) return emptyList()
    val keep = mutableSetOf<String>()
    val settings = runCatching {
        JSONObject(File(coreDir, "data/default-user/settings.json").readText())
    }.getOrNull()
    val worldInfo = worldInfoSelections(settings)
    worldInfo?.optJSONArray("globalSelect")?.let { arr ->
        for (i in 0 until arr.length()) keep.add(arr.optString(i))
    }
    worldInfo?.optJSONArray("charLore")?.let { arr ->
        for (i in 0 until arr.length()) {
            val entry = arr.optJSONObject(i) ?: continue
            // The row keyed by the card being deleted protects nothing: its book is the
            // one that just became an orphan. SillyTavern stores the card's file name
            // without the extension, so every label the card answers to is compared.
            if (deletedLabels.any { label -> label.equals(entry.optString("name"), ignoreCase = true) }) continue
            entry.optJSONArray("extraBooks")?.let { books ->
                for (j in 0 until books.length()) keep.add(books.optString(j))
            }
        }
    }
    File(coreDir, "data/default-user/characters")
        .walkTopDown()
        .filter { it.isFile && it.extension.equals("png", ignoreCase = true) && it.absolutePath != deletedCard.absolutePath }
        .forEach { file ->
            val json = parseCharCard(file) ?: return@forEach
            when (val world = cardData(json).optJSONObject("extensions")?.opt("world")) {
                is String -> if (world.isNotBlank()) keep.add(world)
                is JSONArray -> for (i in 0 until world.length()) keep.add(world.optString(i))
            }
            cardData(json).optJSONObject("character_book")
                ?.optString("name")?.takeIf { it.isNotBlank() }?.let { keep.add(it) }
            // A book that only shares this card's name belongs to it as well: the same
            // rule that lists it has to protect it from another card's deletion.
            val otherName = json.optString("name", file.nameWithoutExtension)
            candidates.forEach { candidate ->
                if (relatedWorldName(candidate, otherName, file.nameWithoutExtension)) keep.add(candidate)
            }
        }
    return candidates
        .mapNotNull { worldFileFor(coreDir, it) }
        .filter { file -> keep.none { it.equals(file.nameWithoutExtension, ignoreCase = true) } }
        .distinct()
}
/**
 * Removes the records SillyTavern and its extensions keep about one card.
 *
 * A deleted card has to leave no trace: the tavern remembers in accountStorage that it
 * already offered to import the card's world book and its regex, and the helper extension
 * remembers which avatars it offered scripts to (the tavern's own delete clears the same
 * two lists). Those records are what make a card imported again behave like a card that
 * was never here — with them in place the dialogs stay away and the book the card carries
 * is never imported, which leaves the World Info panel empty until the page is reloaded.
 *
 * @param labels every name the card answers to: its display name, its file name with and
 *   without the extension.
 * @param regexNames the names of the regex the card brought along. Imported regex carry no
 *   owner, so their names are the only link back to the card.
 * @return true when something was removed, so the caller only rewrites a changed file.
 */
internal fun purgeCardState(
    settings: JSONObject,
    labels: Set<String>,
    regexNames: Set<String>,
): Boolean {
    if (labels.isEmpty()) return false
    var touched = false

    fun isMine(value: String?): Boolean =
        value != null && labels.any { it.equals(value, ignoreCase = true) }

    /** The array without this card's labels, or null when nothing matched. */
    fun filtered(array: JSONArray?): JSONArray? {
        if (array == null) return null
        val kept = JSONArray()
        for (i in 0 until array.length()) {
            val item = array.optString(i)
            if (isMine(item)) touched = true else kept.put(item)
        }
        return if (kept.length() == array.length()) null else kept
    }

    // The "already asked" markers. One key per dialog, suffixed with the avatar file name;
    // the regex extension also keys some of them by API preset, which no label matches.
    settings.optJSONObject("accountStorage")?.let { storage ->
        val keys = storage.keys().asSequence().toList()
        for (key in keys) {
            if (!key.startsWith("Alert")) continue
            if (isMine(key.substringAfter('_', ""))) {
                storage.remove(key)
                touched = true
            }
        }
    }

    val extensions = settings.optJSONObject("extension_settings")
    if (extensions != null) {
        filtered(extensions.optJSONArray("character_allowed_regex"))
            ?.let { extensions.put("character_allowed_regex", it) }

        val script = extensions.optJSONObject("tavern_helper")?.optJSONObject("script")
        script?.optJSONObject("popuped")?.let { popuped ->
            filtered(popuped.optJSONArray("characters"))?.let { popuped.put("characters", it) }
        }
        script?.optJSONObject("enabled")?.let { enabled ->
            filtered(enabled.optJSONArray("characters"))?.let { enabled.put("characters", it) }
        }

        // Quick replies a preset bound to this card.
        extensions.optJSONObject("quickReplyV2")?.optJSONObject("characterConfigs")?.let { configs ->
            val keys = configs.keys().asSequence().toList()
            for (key in keys) {
                if (isMine(key)) {
                    configs.remove(key)
                    touched = true
                }
            }
        }
    }

    // The world info row that binds the card's extra books, keyed by file name.
    val container = settings.optJSONObject("world_info_settings")?.optJSONObject("world_info")
        ?: settings.optJSONObject("world_info")
    container?.optJSONArray("charLore")?.let { lore ->
        val kept = JSONArray()
        for (i in 0 until lore.length()) {
            val entry = lore.optJSONObject(i) ?: continue
            if (isMine(entry.optString("name"))) {
                touched = true
                continue
            }
            kept.put(entry)
        }
        if (kept.length() != lore.length()) container.put("charLore", kept)
    }

    settings.optJSONArray("regex_scripts")?.let { imported ->
        if (regexNames.isNotEmpty()) {
            val kept = JSONArray()
            for (i in 0 until imported.length()) {
                val item = imported.optJSONObject(i) ?: continue
                val name = item.optString("scriptName", item.optString("name", ""))
                if (name in regexNames) {
                    touched = true
                    continue
                }
                kept.put(item)
            }
            if (kept.length() != imported.length()) settings.put("regex_scripts", kept)
        }
    }

    return touched
}
/** Extract embedded character_book (lorebook) from card JSON. */
private fun extractCharBook(json: JSONObject): WorldBookInfo? {
    val book = cardData(json).optJSONObject("character_book") ?: return null
    val (count, entries) = parseEntries(
        book.optJSONObject("entries") ?: book.optJSONArray("entries")
    )
    if (count == 0) return null
    return WorldBookInfo(
        name = book.optString("name", "内嵌世界书"),
        path = "",
        entryCount = count,
        entries = entries
    )
}
/**
 * Whether the tavern will list this file. SillyTavern reads the characters directory without
 * recursion and keeps only names ending in the exact lowercase suffix, so a card in a
 * subdirectory or saved as `card.PNG` exists for the console and not for the tavern.
 */
internal fun isCoreReadableCard(file: File, charactersDir: File): Boolean =
    file.parentFile?.absolutePath == charactersDir.absolutePath &&
        file.name.endsWith(".png")
/** The name a card has to carry to be listed, for the repair action in the card detail. */
internal fun coreCardName(fileName: String): String =
    if (fileName.endsWith(".png", ignoreCase = true)) {
        fileName.dropLast(4) + ".png"
    } else {
        fileName
    }
/**
 * Puts a card where the tavern will list it: same file in the characters root, with the
 * lowercase suffix. Returns the repaired file, or null when the move cannot happen — a target
 * with that name already exists, which is the case the caller reports instead of overwriting.
 */
internal fun repairCardForCore(file: File, charactersDir: File): File? {
    val target = File(charactersDir, coreCardName(file.name))
    if (target.absolutePath == file.absolutePath || target.exists()) {
        return null
    }

    return if (file.renameTo(target)) target else null
}
/**
 * Library view of one version inside a card folder. Uninstalled versions
 * expose only what travels inside the card file itself.
 */
internal fun loadVersionInfo(
    ctx: android.content.Context,
    card: LibraryCard,
    version: LibraryVersion,
    coreDir: File,
): CharCardInfo? {
    val json = cardJsonOf(version.file) ?: return null
    val fsName = if (version.imported) {
        (version.coreFileName?.substringBeforeLast('.') ?: card.name)
    } else {
        version.name
    }
    return buildCharCardInfo(
        json = json,
        cardFile = version.file,
        name = card.name,
        fsName = fsName,
        imported = version.imported,
        coreFileName = version.coreFileName,
        format = version.format,
        libraryId = card.id,
        libraryVersionId = version.id,
        source = version.source,
        coreDir = coreDir
    )
}
/**
 * Whether a card file holds a prompt preset rather than a character.
 *
 * The importer accepts a preset json and writes it back as a card-shaped png, so the file looks
 * like a character everywhere except in its contents: no name, no description, no greeting, and
 * the prompt set under SPreset. Treating it as a character puts an entry in the list that opens
 * onto an empty card.
 */
internal fun isPresetCard(json: JSONObject): Boolean {
    val data = json.optJSONObject("data") ?: json
    if (data.optString("name").isNotBlank()) return false
    if (data.optString("description").isNotBlank()) return false
    if (data.optString("first_mes").isNotBlank()) return false
    if (data.optString("personality").isNotBlank()) return false
    val extensions = data.optJSONObject("extensions")
    return extensions?.has("SPreset") == true ||
        extensions?.has("prompts") == true ||
        data.has("prompts") ||
        data.has("prompt_order")
}
/**
 * The card list from the file system alone: a name per png and the path to its avatar.
 *
 * Reading metadata for every png takes seconds on a phone, so the list starts from file names and
 * avatar paths. The full read replaces it when it finishes.
 */
internal fun listCoreCharacters(coreDir: File): List<CharCardInfo> {
    val charsDir = File(coreDir, "data/default-user/characters")
    if (!charsDir.exists()) return emptyList()
    return charsDir.listFiles()
        ?.filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
        ?.map { file ->
            CharCardInfo(
                name = file.nameWithoutExtension,
                description = "",
                avatarPath = file.absolutePath,
                fsName = file.nameWithoutExtension,
                imported = true,
                coreFileName = file.name,
                source = "核心",
            )
        } ?: emptyList()
}
/**
 * Core-side card browser: every png the tavern actually lists in its characters
 * directory, independent of the library. Used by the characters sub-tab, which
 * shows the core as the tavern sees it.
 */
internal fun loadCoreCharacters(ctx: android.content.Context, coreDir: File): List<CharCardInfo> {
    val charsDir = File(coreDir, "data/default-user/characters")
    if (!charsDir.exists()) return emptyList()
    return charsDir.listFiles()
        ?.filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
        ?.mapNotNull { file ->
            val json = parseCharCard(file) ?: return@mapNotNull null
            // Imported through the character importer, but it is a prompt preset: every character
            // field is empty and the prompt set sits under SPreset. Listed here it reads as a
            // character card that opens onto nothing.
            if (isPresetCard(json)) return@mapNotNull null
            val name = json.optString("name", "").takeIf { it.isNotBlank() } ?: file.nameWithoutExtension
            buildCharCardInfo(
                json = json,
                cardFile = file,
                name = name,
                fsName = file.nameWithoutExtension,
                imported = true,
                coreFileName = file.name,
                format = "png",
                libraryId = "",
                libraryVersionId = "",
                source = "核心",
                coreDir = coreDir
            )
        } ?: emptyList()
}
/**
 * Assembles the detail view of one card body, whether it lives in the library
 * (a version) or directly in the core (the core browser).
 */
private fun buildCharCardInfo(
    json: JSONObject,
    cardFile: File,
    name: String,
    fsName: String,
    imported: Boolean,
    coreFileName: String?,
    format: String,
    libraryId: String,
    libraryVersionId: String,
    source: String,
    coreDir: File,
): CharCardInfo {
    val charsDir = File(coreDir, "data/default-user/characters")
    val coreFile = coreFileName?.takeIf { it.isNotBlank() }?.let { File(charsDir, it) }
    val coreReadable = !imported || (coreFile != null && isCoreReadableCard(coreFile, charsDir))
    val regexScripts = extractRegex(json).toMutableList()
    // Companion json beside the core copy can hold regex the card carries.
    if (imported && coreFile != null) {
        coreFile.parentFile?.listFiles()
            ?.filter { it.isFile && it.extension.equals("json", ignoreCase = true) && it.name != coreFile.name }
            ?.forEach { f ->
                runCatching {
                    val fileJson = JSONObject(f.readText())
                    val regexArr = fileJson.optJSONArray("scripts")
                        ?: fileJson.optJSONObject("regex")?.optJSONArray("scripts")
                        ?: fileJson.optJSONArray("regex")
                    if (regexArr != null) {
                        for (i in 0 until regexArr.length()) {
                            val s = regexArr.optJSONObject(i) ?: continue
                            val sn = s.optString("scriptName", s.optString("name", "脚本${regexScripts.size + 1}"))
                            if (regexScripts.none { it.name == sn }) {
                                regexScripts.add(RegexScriptInfo(
                                    name = sn,
                                    findRegex = s.optString("findRegex", ""),
                                    replaceString = s.optString("replaceString", "")
                                ))
                            }
                        }
                    }
                }
            }
    }
    val tags = mutableListOf<String>()
    json.optJSONArray("tags")?.let { arr -> for (i in 0 until arr.length()) tags.add(arr.optString(i)) }
    return CharCardInfo(
        name = name,
        description = json.optString("description", ""),
        avatarPath = cardFile.absolutePath,
        fsName = fsName,
        personality = json.optString("personality", ""),
        firstMessage = json.optString("first_mes", ""),
        scenario = json.optString("scenario", ""),
        creator = json.optString("creator", ""),
        tags = tags,
        version = json.optString("character_version", ""),
        regexScripts = regexScripts,
        helperScripts = extractHelperScripts(json),
        worldBooks = libraryWorldBooks(json, coreDir, name, fsName, imported, coreFileName),
        coreReadable = coreReadable,
        format = format,
        libraryId = libraryId,
        libraryVersionId = libraryVersionId,
        coreFileName = coreFileName ?: "",
        imported = imported,
        source = source
    )
}
/**
 * World books a library card can list: the embedded book always, and for
 * installed cards the core-side bindings (extensions.world, charLore extras)
 * and worlds files that share the card's name.
 */
private fun libraryWorldBooks(
    json: JSONObject,
    coreDir: File,
    name: String,
    fsName: String,
    imported: Boolean,
    coreFileName: String?,
): List<WorldBookInfo> {
    val wbList = mutableListOf<WorldBookInfo>()
    val wbSeen = mutableSetOf<String>()
    fun addWorldBook(f: File, origin: String) {
        val key = f.nameWithoutExtension
        if (key in wbSeen) return
        wbSeen.add(key)
        runCatching {
            val j = JSONObject(f.readText())
            val (ec, entries) = parseEntries(j.optJSONObject("entries") ?: j.optJSONArray("entries"))
            wbList.add(WorldBookInfo(key, f.absolutePath, ec, entries, origin))
        }
    }
    fun resolveWorld(bookName: String): File? {
        if (bookName.isBlank()) return null
        val worldsDir = File(coreDir, "data/default-user/worlds")
        if (!worldsDir.exists()) return null
        File(worldsDir, bookName).takeIf { it.isFile }?.let { return it }
        File(worldsDir, "$bookName.json").takeIf { it.isFile }?.let { return it }
        return worldsDir.listFiles()?.firstOrNull {
            it.isFile && it.nameWithoutExtension.equals(bookName, ignoreCase = true)
        }
    }
    extractCharBook(json)?.let { book ->
        wbList.add(book.copy(origin = "内嵌")); wbSeen.add(book.name)
    }
    if (!imported) return wbList
    val boundNames = LinkedHashSet<String>()
    when (val worldField = cardData(json).optJSONObject("extensions")?.opt("world")) {
        is String -> if (worldField.isNotBlank()) boundNames.add(worldField)
        is JSONArray -> for (i in 0 until worldField.length()) {
            worldField.optString(i).takeIf { it.isNotBlank() }?.let { boundNames.add(it) }
        }
    }
    val settings = runCatching {
        JSONObject(File(coreDir, "data/default-user/settings.json").readText())
    }.getOrNull()
    worldInfoSelections(settings)?.optJSONArray("charLore")?.let { lore ->
        if (coreFileName != null) {
            val noExt = coreFileName.substringBeforeLast('.')
            for (i in 0 until lore.length()) {
                val entry = lore.optJSONObject(i) ?: continue
                val owner = entry.optString("name", "")
                val mine = owner.equals(coreFileName, ignoreCase = true) ||
                    owner.equals(noExt, ignoreCase = true)
                if (!mine) continue
                entry.optJSONArray("extraBooks")?.let { extras ->
                    for (j in 0 until extras.length()) {
                        extras.optString(j).takeIf { it.isNotBlank() }?.let { boundNames.add(it) }
                    }
                }
            }
        }
    }
    boundNames.forEach { bound -> resolveWorld(bound)?.let { addWorldBook(it, "角色绑定") } }
    val worldsDir = File(coreDir, "data/default-user/worlds")
    if (worldsDir.exists()) {
        worldsDir.listFiles()
            ?.filter { it.isFile && it.extension.equals("json", ignoreCase = true) }
            ?.filter { f ->
                val n = f.nameWithoutExtension
                n !in wbSeen && relatedWorldName(n, name, fsName)
            }
            ?.forEach { addWorldBook(it, "名称关联") }
    }
    return wbList.distinctBy { it.name }
}
private fun getNotesFile(ctx: android.content.Context) = File(ctx.filesDir, "character_notes.json")
internal fun loadAllNotes(ctx: android.content.Context): MutableMap<String, String> {
    val file = getNotesFile(ctx)
    if (!file.exists()) return mutableMapOf()
    return try {
        val json = JSONObject(file.readText())
        val map = mutableMapOf<String, String>()
        json.keys().forEachRemaining { map[it] = json.optString(it) }
        map
    } catch (_: Exception) { mutableMapOf() }
}
internal fun saveNote(ctx: android.content.Context, charName: String, note: String) {
    val file = getNotesFile(ctx)
    val json = if (file.exists()) try { JSONObject(file.readText()) } catch (_: Exception) { JSONObject() } else JSONObject()
    json.put(charName, note)
    file.writeText(json.toString())
}
internal fun deleteNote(ctx: android.content.Context, charName: String) {
    val file = getNotesFile(ctx)
    val json = if (file.exists()) try { JSONObject(file.readText()) } catch (_: Exception) { JSONObject() } else JSONObject()
    json.remove(charName)
    file.writeText(json.toString())
}
internal val IMPORT_MIME_TYPES = arrayOf(
    "image/png",
    "application/json",
    "application/zip",
    "application/x-zip-compressed",
    "application/octet-stream",
)

// What the floating button covers: 56dp of button plus its 24dp margin, and a little air so the
// last row is readable rather than merely reachable. Without it the button sat on top of the row
// the reader had just scrolled to.
internal val FabClearance = 112.dp
/** The name the picker shows for a document, or null when the provider keeps it back. */
private fun displayNameOf(ctx: android.content.Context, uri: android.net.Uri): String? =
    runCatching {
        ctx.contentResolver
            .query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()
/**
 * Copies a picked document into the cache under its own file name.
 *
 * The name matters: the importer reads the format from the extension, and a file
 * called "import-card" made every json card look like a png and fail to parse.
 * Keeping the original name also gives a card without a title something human to
 * fall back on. Each import gets its own folder so two picks cannot collide.
 */
internal fun stageImport(ctx: android.content.Context, uri: android.net.Uri): File? {
    val shown = displayNameOf(ctx, uri)?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "card.png"
    val safe = shown.replace(Regex("""[\\/:*?"<>|]"""), "_")
    val dir = File(ctx.cacheDir, "import-${System.nanoTime()}")
    if (!dir.mkdirs()) return null
    val target = File(dir, safe)
    return runCatching {
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
    }.getOrNull()?.let { target.takeIf { file -> file.isFile && file.length() > 0 } }
}
/**
 * The picked card, its parsed defaults, and the document the picker grants access to. No broad
 * storage permission is requested.
 */
internal data class PendingImport(val src: File, val defaults: ImportDefaults, val sourceUri: android.net.Uri)
/**
 * Sort key for the shelf: the folder name read as pinyin. Han-Latin ships with the platform's
 * ICU; names it cannot transliterate fall back to the name itself.
 *
 * The ICU transliterator arrived in API 29 while the app supports 26, so the version check is
 * what keeps older devices on the name-ordered shelf: reaching the class there fails at load
 * time, and a caught failure would be an Error rather than an exception.
 */
private val cardPinyin: android.icu.text.Transliterator? by lazy {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching { android.icu.text.Transliterator.getInstance("Han-Latin") }.getOrNull()
    } else {
        null
    }
}
internal fun cardSortKey(name: String): String {
    val transliterated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching { cardPinyin?.transliterate(name) }.getOrNull() ?: name
    } else {
        name
    }
    return transliterated.trim().lowercase()
}
/** What the toast says after an import, keyed by how the card was routed. */
internal fun importToast(outcome: ImportOutcome): String {
    val message = when (outcome) {
        is ImportOutcome.Ok -> when {
            outcome.isNewEntry -> "已创建文件夹「${outcome.entryName}」"
            outcome.matchedBy == "feature" -> "内容与「${outcome.entryName}」相同，已加入这一版"
            else -> "已加入「${outcome.entryName}」"
        }
        is ImportOutcome.Duplicate -> "「${outcome.entryName}」已有完全相同的版本，未重复导入"
        ImportOutcome.ParseFailed -> "导入失败：文件不是可识别的角色卡"
    }
    return message
}
/** One row of the result list: the folder it landed in, or the file that did not. */
internal fun importLineText(line: ImportLine): String = when (line.kind) {
    ImportLineKind.NewFolder -> line.folder ?: line.fileName
    ImportLineKind.AddedVersion -> line.folder?.let { folder ->
        if (line.versionLabel.isNullOrBlank()) folder else "$folder（${line.versionLabel}）"
    } ?: line.fileName
    else -> line.fileName
}
