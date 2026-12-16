package com.tavern.app.console.pages

import android.content.Context
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import com.tavern.app.util.AssetExtractor

// Deploying a version into the core and taking it out again: what lands under which name, what is written where, and what a removal leaves behind.

internal fun deployVersion(ctx: Context, card: LibraryCard, version: LibraryVersion, coreDir: File): Boolean {
    val deployed = deployVersionAt(cardsDir(ctx), card, version, coreDir)
    if (deployed) {
        version.meta.optString("coreFileName").takeIf { it.isNotBlank() }?.let {
            CharacterDeploymentNotice.mark(ctx, it, card.name)
        }
    }
    return deployed
}

/** The name [version] would deploy under; the confirmation dialog names it before writing. */
internal fun deployTargetName(ctx: Context, card: LibraryCard, version: LibraryVersion): String {
    // Presets and world books keep their own file name; only a character is renamed to a png the
    // core lists. The dialog says the name the file will have, so it has to follow the same rule.
    if (card.isPreset || card.isWorld) {
        return safeCoreName(deployNameOf(card, version).ifBlank { version.name }) + ".json"
    }
    val charsDir = File(AssetExtractor.getCoreDir(ctx), "data/default-user/characters")
    return coreFileNameForVersion(charsDir, cardsDir(ctx), card, version)
}

/**
 * Writes a preset into the core's own preset folder.
 *
 * Presets are read from disk by the tavern's preset editor, one file per preset, so a deploy is a
 * plain copy under the preset's name — no transcoding, and no chat directory to keep apart the
 * way a character version does.
 */
internal fun deployPresetVersionAt(
    cardsDir: File,
    card: LibraryCard,
    version: LibraryVersion,
    coreDir: File,
): Boolean {
    val json = cardJsonOf(version.file) ?: return false
    val folder = presetFolderOf(json) ?: return false
    val target = File(File(coreDir, "data/default-user"), folder)
    if (!target.exists() && !target.mkdirs()) return false
    // The version label is part of the file name for the same reason it is for a card: two
    // versions of one preset are two entries in the editor's list, and writing both to one file
    // would leave the older one nowhere.
    val base = safeCoreName(deployNameOf(card, version).ifBlank { version.name })
    val file = File(target, "$base.json")
    val copied = runCatching { version.file.copyTo(file, overwrite = true).isFile }.getOrDefault(false)
    if (!copied) return false
    version.meta.put("coreFileName", file.name)
        .put("coreFolder", folder)
        .put("coreStatus", "installed")
        .put("deployedAt", System.currentTimeMillis())
    return writeCardMeta(File(File(cardsDir, card.id), "versions/${version.id}"), version.meta)
}

/**
 * Writes a world book into the core's world directory.
 *
 * The tavern reads world books as one json per file, so this is a copy under the book's name,
 * with the version label kept in the file name for the same reason a preset keeps it.
 */
internal fun deployWorldVersionAt(
    cardsDir: File,
    card: LibraryCard,
    version: LibraryVersion,
    coreDir: File,
): Boolean {
    val target = File(File(coreDir, "data/default-user"), "worlds")
    if (!target.exists() && !target.mkdirs()) return false
    val base = safeCoreName(deployNameOf(card, version).ifBlank { version.name })
    val file = File(target, "$base.json")
    val copied = runCatching { version.file.copyTo(file, overwrite = true).isFile }.getOrDefault(false)
    if (!copied) return false
    version.meta.put("coreFileName", file.name)
        .put("coreFolder", "worlds")
        .put("coreStatus", "installed")
        .put("deployedAt", System.currentTimeMillis())
    return writeCardMeta(File(File(cardsDir, card.id), "versions/${version.id}"), version.meta)
}

/**
 * Writes one version into the core as its own character.
 *
 * The core files a chat under a directory named after the png, and reads that directory as the
 * character's identity. So a deploy that overwrote the folder's single file would not "update a
 * card": it would hand the new version every chat the old one had, with state, variables and
 * greetings that were written for the old body. Each version therefore answers on its own name —
 * the one it already owns if it has been deployed before, a fresh one otherwise — and the other
 * versions keep their files and their chats.
 */
internal fun deployVersionAt(cardsDir: File, card: LibraryCard, version: LibraryVersion, coreDir: File): Boolean {
    if (card.isPreset) return deployPresetVersionAt(cardsDir, card, version, coreDir)
    if (card.isWorld) return deployWorldVersionAt(cardsDir, card, version, coreDir)
    val charsDir = File(coreDir, "data/default-user/characters")
    // Reconcile before choosing a name: a version whose copy was removed by hand still carries
    // the flag, and letting it hold its name would push this deploy onto a "(2)" suffix for no
    // reason. A version deployed next to this one keeps its file and its flag.
    card.versions.filter { it.id != version.id && it.meta.optString("coreStatus") == "installed" }
        .forEach { old ->
            val oldName = old.coreFileName ?: return@forEach
            if (File(charsDir, oldName).isFile) return@forEach
            old.meta.put("coreStatus", "uninstalled")
            writeCardMeta(File(File(cardsDir, card.id), "versions/${old.id}"), old.meta)
        }
    val target = File(charsDir, coreFileNameForVersion(charsDir, cardsDir, card, version))
    // Written before anything else moves: a failure here leaves the core as it was.
    if (!writeCardBodyToCore(version, target)) return false
    version.meta.put("coreFileName", target.name)
        .put("coreStatus", "installed")
        .put("deployedAt", System.currentTimeMillis())
    if (!writeCardMeta(File(File(cardsDir, card.id), "versions/${version.id}"), version.meta)) return false
    // The folder keeps answering on the first file it deployed, so a rename still finds the chats
    // that were started before versions had names of their own.
    if (card.coreFileName.isNullOrBlank()) rememberCoreFileName(cardsDir, card, target.name)
    return true
}

/** Writes a version's card body into the core as a png (json transcoded first). */
internal fun writeCardBodyToCore(version: LibraryVersion, target: File): Boolean {
    val parent = target.parentFile ?: return false
    if (!parent.exists() && !parent.mkdirs()) return false
    val bytes = if (version.format == "json") {
        val json = cardJsonOf(version.file) ?: return false
        encodeJsonCardAsPng(json) ?: return false
    } else {
        runCatching { version.file.readBytes() }.getOrNull() ?: return false
    }
    return writeBytesAtomically(target, bytes)
}

/**
 * Writes through a temporary file and renames it into place.
 *
 * The core reads this file directly. Writing over it leaves a window where the card is
 * truncated: it still lists, and every chat that uses it fails to open. The rename
 * replaces the entry in one step, so readers see either the old card or the new one.
 */
internal fun writeBytesAtomically(target: File, bytes: ByteArray): Boolean {
    val parent = target.parentFile ?: return false
    val temp = File(parent, target.name + ".stctrl-tmp")
    val written = runCatching { temp.writeBytes(bytes) }.isSuccess
    if (!written) {
        runCatching { temp.delete() }
        return false
    }
    // File.renameTo cannot replace an existing file on every filesystem, and the target
    // always exists on the second deploy; Files.move with REPLACE_EXISTING is a rename on
    // POSIX (one step, readers see old or new) and still works elsewhere.
    val moved = runCatching {
        java.nio.file.Files.move(
            temp.toPath(),
            target.toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING,
        )
    }.isSuccess
    if (!moved) {
        runCatching { temp.delete() }
        return false
    }
    return target.isFile
}

/**
 * Removes one version from a card folder. When that version is deployed, its
 * core copy and cached thumbnail are cleaned as well; the folder and the other
 * versions stay.
 */
internal fun removeVersion(ctx: Context, card: LibraryCard, version: LibraryVersion, coreDir: File): Boolean {
    var ok = true
    // Two rows can claim one core file when an older build left the flag on both. Removing
    // either one must not take the copy the surviving row is deployed under, or the character
    // disappears from the core while the library still says it is there.
    val sharedCore = version.coreFileName?.let { name ->
        card.versions.any { other ->
            other.id != version.id && other.coreFileName == name &&
                other.meta.optString("coreStatus") == "installed"
        }
    } == true
    if (version.imported && !sharedCore) {
        version.coreFileName?.let { coreName ->
            val coreFile = File(File(coreDir, "data/default-user/characters"), coreName)
            if (coreFile.isFile && !coreFile.delete()) ok = false
        }
        version.coreFileName?.let { coreName ->
            val userDir = File(coreDir, "data/default-user")
            val thumbBase = coreName
            listOf(thumbBase, thumbBase.removeSuffix(".png") + ".png").distinct().forEach { thumbName ->
                listOf("avatar", "").forEach { sub ->
                    val thumb = if (sub.isEmpty()) File(userDir, "thumbnails/$thumbName")
                    else File(userDir, "thumbnails/$sub/$thumbName")
                    if (thumb.isFile && !thumb.delete()) ok = false
                }
            }
        }
    }
    val dir = versionDir(ctx, card.id, version.id)
    if (dir.exists() && !dir.deleteRecursively()) ok = false
    // A pin pointing at the version just removed would keep naming a folder icon
    // that no longer exists; the reader set it, so the pin goes with it.
    if (card.coverVersionId == version.id) setCoverVersion(ctx, card.id, null)
    return ok
}

/**
 * Drops the tavern's own rows for a card that is no longer there.
 *
 * Undeploying removes the card file, but the settings file keeps the rows the tavern wrote when it
 * was deployed: the world info selection, the regex allow-list, the one-time dialog markers. Left
 * in place they point at a card that does not exist, and the world info page shows a row whose
 * book nobody can open.
 */
private fun purgeCardSelection(coreDir: File, labels: Set<String>) {
    val file = File(coreDir, "data/default-user/settings.json")
    if (!file.isFile) return
    runCatching {
        val settings = JSONObject(file.readText())
        if (!purgeCardState(settings, labels, emptySet())) return@runCatching
        file.writeText(settings.toString(2))
    }
}

/**
 * The file in [dir] that answers to [coreName], allowing for the rename the editor does.
 *
 * SillyTavern writes a preset back under the name inside the file, so the copy the deploy made can
 * be called something else afterwards. The recorded name is tried first; a name that differs only
 * in case or only in a trailing label still counts as the same entry.
 */
internal fun deployedFileNamed(dir: File, coreName: String): File? {
    if (!dir.isDirectory) return null
    val files = dir.listFiles()?.filter { it.isFile } ?: return null
    files.firstOrNull { it.name == coreName }?.let { return it }
    files.firstOrNull { it.name.equals(coreName, ignoreCase = true) }?.let { return it }
    val base = coreName.substringBeforeLast('.').trim()
    if (base.length < 2) return null
    return files.firstOrNull { file ->
        val name = file.nameWithoutExtension.trim()
        name.length >= 2 && (name.startsWith(base) || base.startsWith(name))
    }
}

internal fun undeployVersion(ctx: Context, card: LibraryCard, version: LibraryVersion, coreDir: File): Boolean =
    undeployVersionAt(cardsDir(ctx), card, version, coreDir)

/**
 * Takes a version out of the core and leaves it in the library.
 *
 * The core panel lists what the tavern can see, and removing an entry there means "this should
 * not be deployed" — not "throw the card away". Both live in this file, one call apart, so the
 * difference is kept explicit rather than inferred from which page the caller is on: the version
 * directory stays, its flag goes back to uninstalled, and the chats it already owns stay where
 * they are because the name they are filed under is kept.
 *
 * The same removal against an explicit library directory, so a test can drive it without a Context.
 */
internal fun undeployVersionAt(cardsDir: File, card: LibraryCard, version: LibraryVersion, coreDir: File): Boolean {
    var ok = true
    version.coreFileName?.let { coreName ->
        val userDir = File(coreDir, "data/default-user")
        // A preset or a world book is filed in its own folder; only a character lives among the
        // characters and has thumbnails to clean up with it.
        val folder = version.meta.optString("coreFolder")
        val coreFile = if (folder.isNotBlank()) File(File(userDir, folder), coreName)
        else File(File(userDir, "characters"), coreName)
        // The card's own bindings, read before the file goes: they decide which world books lose
        // their only owner. The core never removes world files itself, so a card that carried a
        // book left it behind and the tavern kept listing a book with no card to belong to.
        val bound = runCatching {
            val names = mutableSetOf<String>()
            val json = cardJsonOf(version.file) ?: return@runCatching names
            val data = json.optJSONObject("data") ?: json
            when (val world = data.optJSONObject("extensions")?.opt("world")) {
                is String -> if (world.isNotBlank()) names.add(world)
                is JSONArray -> for (i in 0 until world.length()) names.add(world.optString(i))
            }
            data.optJSONObject("character_book")
                ?.optString("name")?.takeIf { it.isNotBlank() }?.let { names.add(it) }
            names
        }.getOrDefault(mutableSetOf())
        if (coreFile.isFile && !coreFile.delete()) ok = false
        if (folder.isBlank()) {
            listOf(coreName, coreName.removeSuffix(".png") + ".png").distinct().forEach { thumbName ->
                listOf("avatar", "").forEach { sub ->
                    val thumb = if (sub.isEmpty()) File(userDir, "thumbnails/$thumbName")
                    else File(userDir, "thumbnails/$sub/$thumbName")
                    if (thumb.isFile && !thumb.delete()) ok = false
                }
            }
            val labels = setOf(card.name, coreName, coreName.removeSuffix(".png"))
                .filter { it.isNotBlank() }.toSet()
            orphanedWorldBooks(coreDir, coreFile, bound, labels)
                .forEach { if (!it.delete()) ok = false }
            purgeCardSelection(coreDir, labels)
        }
    }
    version.meta.put("coreStatus", "uninstalled")
    if (!writeCardMeta(File(File(cardsDir, card.id), "versions/${version.id}"), version.meta)) ok = false
    return ok
}

/** Renames a version inside its folder; the body and any core copy keep their names. */
internal fun renameVersion(ctx: Context, cardId: String, versionId: String, newName: String): Boolean =
    renameVersionAt(cardsDir(ctx), cardId, versionId, newName)

internal fun renameVersionAt(cardsDir: File, cardId: String, versionId: String, newName: String): Boolean {
    val name = newName.trim()
    if (name.isEmpty()) return false
    val vDir = File(File(File(cardsDir, cardId), "versions"), versionId)
    val meta = runCatching { JSONObject(File(vDir, "meta.json").readText()) }.getOrNull() ?: return false
    meta.put("name", name)
    return writeCardMeta(vDir, meta)
}

/**
 * Writes the free-form version label shown under the version row. An empty
 * string clears it back to a blank subtitle; the version body and core copy
 * are untouched.
 */
internal fun setVersionLabel(ctx: Context, cardId: String, versionId: String, label: String): Boolean {
    val vDir = versionDir(ctx, cardId, versionId)
    val meta = runCatching { JSONObject(File(vDir, "meta.json").readText()) }.getOrNull() ?: return false
    meta.put("version", label.trim())
    return writeCardMeta(vDir, meta)
}

/** The version's card body file, read for exporting. */
internal fun versionBodyFile(ctx: Context, cardId: String, versionId: String): File? {
    val vDir = versionDir(ctx, cardId, versionId)
    if (!vDir.isDirectory) return null
    val meta = runCatching { JSONObject(File(vDir, "meta.json").readText()) }.getOrNull() ?: return null
    return File(vDir, cardBodyName(meta.optString("format", "png"))).takeIf { it.isFile }
}

/**
 * Moves a version to another card folder (file-manager "move"). The version
 * directory travels whole with its meta, so deploy state is preserved; the
 * source folder is removed when it ends up with no versions left.
 */
internal fun moveVersion(ctx: Context, entryId: String, versionId: String, targetEntryId: String): Boolean =
    moveVersionAt(cardsDir(ctx), entryId, versionId, targetEntryId)

internal fun moveVersionAt(cardsDir: File, entryId: String, versionId: String, targetEntryId: String): Boolean {
    if (entryId == targetEntryId) return false
    val src = File(File(File(cardsDir, entryId), "versions"), versionId)
    if (!src.isDirectory) return false
    val dstParent = File(File(cardsDir, targetEntryId), "versions")
    if (!dstParent.isDirectory && !dstParent.mkdirs()) return false
    if (File(dstParent, versionId).exists()) return false
    if (!src.renameTo(File(dstParent, versionId))) return false
    // The moved version cannot keep serving as the icon of the folder it left.
    val srcDir = File(cardsDir, entryId)
    val srcMeta = metaOf(File(srcDir, "meta.json"))
    if (srcMeta != null && srcMeta.optString("coverVersionId") == versionId) {
        srcMeta.remove("coverVersionId")
        writeCardMeta(srcDir, srcMeta)
    }
    val srcVersions = src.parentFile
    val srcEntry = srcVersions?.parentFile
    val remaining = srcVersions?.listFiles()?.filter { it.isDirectory } ?: emptyList()
    if (remaining.isEmpty()) {
        srcVersions?.deleteRecursively()
        srcEntry?.deleteRecursively()
    }
    return true
}

/**
 * Removes a card folder from the library. When a version is deployed, its core
 * copy and cached thumbnail are cleaned as well. The caller is responsible for
 * the rest of the core state (chats, world book orphans, character-scoped
 * settings) when the card is deployed.
 */
internal fun removeLibraryCard(ctx: Context, card: LibraryCard, coreDir: File): Boolean {
    var ok = true
    card.deployedVersion?.let { deployed ->
        deployed.coreFileName?.let { coreName ->
            val coreFile = File(File(coreDir, "data/default-user/characters"), coreName)
            if (coreFile.isFile && !coreFile.delete()) ok = false
        }
        deployed.coreFileName?.let { coreName ->
            val userDir = File(coreDir, "data/default-user")
            val thumbBase = coreName
            listOf(thumbBase, thumbBase.removeSuffix(".png") + ".png").distinct().forEach { thumbName ->
                listOf("avatar", "").forEach { sub ->
                    val thumb = if (sub.isEmpty()) File(userDir, "thumbnails/$thumbName")
                    else File(userDir, "thumbnails/$sub/$thumbName")
                    if (thumb.isFile && !thumb.delete()) ok = false
                }
            }
        }
    }
    val dir = cardDir(ctx, card.id)
    if (dir.exists() && !dir.deleteRecursively()) ok = false
    return ok
}
