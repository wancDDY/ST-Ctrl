package com.tavern.app.console.pages

import android.content.Context
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Paths inside an archive that never hold something the shelf stores.
 *
 * A backup of the core carries chats, vectors, backgrounds and the settings file next to the
 * cards; copying those out is both wasted work and, before the path decided the kind, a long list
 * of files reported as unreadable cards.
 */
private fun isArchiveNoise(path: String): Boolean {
    val flat = path.replace('\\', '/').lowercase()
    val leaf = flat.substringAfterLast('/')
    if (leaf == "settings.json" || leaf == "backup.json" || leaf == "secrets.json") return true
    return listOf(
        "/chats/", "/group chats/", "/backups/", "/vectors/", "/assets/", "/backgrounds/",
        "/themes/", "/quickreplies/", "/extensions/", "/groups/",
    ).any { flat.contains(it) }
}

internal data class ArchiveFile(val file: File, val path: String)

/**
 * Unpacks a card archive, keeping the path each entry came in under.
 *
 * A backup of the whole core holds characters, world books and presets side by side, and the
 * folder an entry sits in is the only reliable statement of what it is: a json under `worlds/`
 * is a world book whatever its fields look like. Flattening the archive to leaf names throws that
 * away, and an entire backup then arrives as character cards.
 */
internal fun unpackCardArchive(
    zip: File,
    dest: File,
    maxFiles: Int = 5000,
    maxScan: Int = 200_000,
    maxTotalBytes: Long = 2L * 1024 * 1024 * 1024,
): List<ArchiveFile> {
    if (!dest.exists() && !dest.mkdirs()) return emptyList()
    val perFileLimit = 64L * 1024 * 1024
    val unpacked = mutableListOf<ArchiveFile>()
    var totalBytes = 0L
    runCatching {
        ZipInputStream(zip.inputStream().buffered()).use { stream ->
            var entry = stream.nextEntry
            var scanned = 0
            var written = 0L
            // The budget counts what is kept, not what is walked: a backup carries thousands of
            // chat files, and counting those stopped the unpack before it reached the cards.
            while (entry != null && scanned < maxScan && unpacked.size < maxFiles) {
                scanned++
                val name = entry.name
                val leaf = name.substringAfterLast('/')
                val extension = leaf.substringAfterLast('.', "").lowercase()
                val isCard = !entry.isDirectory
                    && !name.startsWith("__MACOSX/")
                    && !leaf.startsWith(".")
                    && !isArchiveNoise(name)
                    && (extension == "png" || extension == "json")
                if (isCard) {
                    // Keep the name the archive shows: the result list has to name a
                    // file the reader can find, and "card-12.png" is nothing they ever saw.
                    val slot = File(dest, "entry-${unpacked.size}")
                    if (!slot.mkdirs()) { entry = stream.nextEntry; continue }
                    val target = File(slot, leaf.ifBlank { "card.$extension" })
                    var written = 0L
                    target.outputStream().use { sink ->
                        val buffer = ByteArray(64 * 1024)
                        while (written <= perFileLimit) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            sink.write(buffer, 0, read)
                            written += read
                        }
                    }
                    // An entry that runs past the limit is not a card; drop the stub
                    // rather than import half a file.
                    if (written > perFileLimit) {
                        target.delete()
                    } else {
                        totalBytes += written
                        if (totalBytes > maxTotalBytes) {
                            target.delete()
                            entry = stream.nextEntry
                            continue
                        }
                        unpacked.add(ArchiveFile(target, name))
                    }
                }
                entry = stream.nextEntry
            }
        }
    }
    return unpacked
}

/** What happened to one file of a batch, in the words the result dialog shows. */
internal enum class ImportLineKind { NewFolder, AddedVersion, Duplicate, Unreadable }

internal data class ImportLine(
    val fileName: String,
    val folder: String?,
    val versionLabel: String?,
    val kind: ImportLineKind,
    val entryId: String? = null,
)

internal data class BatchImportReport(val lines: List<ImportLine>) {
    fun count(kind: ImportLineKind): Int = lines.count { it.kind == kind }
    val total: Int get() = lines.size
}

/**
 * Imports many card files in one pass, with the same routing a single file gets:
 * the folder is chosen by the card's own name, then by content features, and a
 * version that already exists is skipped rather than copied twice.
 *
 * [onProgress] reports how many files are already handled: a folder of sixty cards
 * takes long enough that a silent screen reads as a hang.
 */
internal fun importCardsIntoLibrary(
    ctx: Context,
    files: List<File>,
    kindOf: (File) -> String? = { null },
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    // Checked between files, never inside one: a card is written whole or not at all, and a
    // hundred-megabyte archive makes minutes of waiting with no way out.
    shouldContinue: () -> Boolean = { true },
): BatchImportReport {
    val lines = ArrayList<ImportLine>(files.size)
    // One read of the library for the whole batch: routing each file from disk re-parsed every
    // card already in it, which is why a large archive looked like a hang.
    val library = File(libraryRoot(ctx), "cards")
    val index = buildLibraryIndex(library)
    for ((position, file) in files.withIndex()) {
        if (!shouldContinue()) break
        onProgress(position, files.size)
        lines += when (val outcome = importCardIntoLibraryAt(library, file, null, "", kindOf(file), index)) {
            is ImportOutcome.Ok -> ImportLine(
                fileName = file.name,
                folder = outcome.entryName,
                versionLabel = outcome.versionLabel.takeIf { it.isNotBlank() },
                kind = if (outcome.isNewEntry) ImportLineKind.NewFolder else ImportLineKind.AddedVersion,
                entryId = outcome.entryId,
            )
            is ImportOutcome.Duplicate -> ImportLine(
                fileName = file.name,
                folder = outcome.entryName,
                versionLabel = null,
                kind = ImportLineKind.Duplicate,
            )
            ImportOutcome.ParseFailed -> ImportLine(
                fileName = file.name,
                folder = null,
                versionLabel = null,
                kind = ImportLineKind.Unreadable,
            )
        }
    }
    onProgress(lines.size, files.size)
    return BatchImportReport(lines)
}

/** The headline of a finished batch import: what landed, and what did not. */
internal fun batchImportMessage(report: BatchImportReport): String {
    if (report.total == 0) return "没有选中任何文件"
    val parts = mutableListOf<String>()
    val newFolders = report.count(ImportLineKind.NewFolder)
    val added = report.count(ImportLineKind.AddedVersion)
    val duplicates = report.count(ImportLineKind.Duplicate)
    val failed = report.count(ImportLineKind.Unreadable)
    if (newFolders > 0) parts.add("新建 $newFolders 个文件夹")
    if (added > 0) parts.add("加入 $added 个版本")
    if (duplicates > 0) parts.add("跳过 $duplicates 张重复")
    if (failed > 0) parts.add("$failed 张无法识别")
    return "共 ${report.total} 张：" + parts.joinToString("，")
}

private fun archiveEntryName(name: String): String =
    name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().ifBlank { "card" }

/**
 * Writes every version of a folder into one archive, so a folder can move to
 * another device and come back through the batch import it was read by.
 *
 * Entries are named after the folder and the version label rather than the
 * internal ids: the cost is a duplicate name here and there, which the caller
 * resolves with a suffix, and the gain is an archive a person can open and read.
 */
internal fun exportCardsToZip(card: LibraryCard, out: File): Int {
    var written = 0
    val used = mutableSetOf<String>()
    ZipOutputStream(out.outputStream().buffered()).use { zip ->
        for (version in card.versions) {
            if (!version.file.isFile) continue
            val extension = if (version.format == "json") "json" else "png"
            val base = archiveEntryName(
                card.name + if (version.version.isBlank()) "" else " " + version.version
            )
            var entryName = "$base.$extension"
            var index = 2
            while (!used.add(entryName.lowercase())) {
                entryName = "$base ($index).$extension"
                index++
            }
            zip.putNextEntry(ZipEntry(entryName))
            version.file.inputStream().use { input -> input.copyTo(zip) }
            zip.closeEntry()
            written++
        }
    }
    return written
}

/**
 * Several folders in one archive, one directory per folder.
 *
 * The entry rules are the single-folder ones; only the prefix is added. A flat archive of sixty
 * cards would lose which version belonged to whom the moment two names matched.
 */
internal fun exportCardsToZip(cards: List<LibraryCard>, out: File): Int {
    var written = 0
    val folders = mutableSetOf<String>()
    ZipOutputStream(out.outputStream().buffered()).use { zip ->
        for (card in cards) {
            val base = archiveEntryName(card.name).ifBlank { "card" }
            var folder = base
            var folderIndex = 2
            while (!folders.add(folder.lowercase())) {
                folder = "$base ($folderIndex)"
                folderIndex++
            }
            val used = mutableSetOf<String>()
            for (version in card.versions) {
                if (!version.file.isFile) continue
                val extension = if (version.format == "json") "json" else "png"
                val entryBase = archiveEntryName(
                    card.name + if (version.version.isBlank()) "" else " " + version.version
                )
                var entryName = "$folder/$entryBase.$extension"
                var index = 2
                while (!used.add(entryName.lowercase())) {
                    entryName = "$folder/$entryBase ($index).$extension"
                    index++
                }
                zip.putNextEntry(ZipEntry(entryName))
                version.file.inputStream().use { input -> input.copyTo(zip) }
                zip.closeEntry()
                written++
            }
        }
    }
    return written
}
