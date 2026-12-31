package com.tavern.app.update

import android.content.Context
import android.util.Log
import org.json.JSONObject
import com.tavern.app.util.AssetExtractor
import com.tavern.app.util.FileUtils
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipInputStream


/**
 * The four things an interrupted update can leave in the wrong place, and where they belong.
 *
 * The update moves the user's data aside before it swaps the core, so a kill at the wrong moment
 * leaves a valid new core next to an empty data directory, or no core at all with the old one
 * still in the backup. Both read to the reader as "everything is gone", and both are recoverable
 * from files that are still on disk.
 */
internal data class UpdatePaths(
    val coreDir: File,
    val coreBak: File,
    val dataBak: File,
    val extBak: File,
    val configBak: File,
    val optsBak: File,
)

/** What has to happen, decided from what is on disk. Named actions so the log says what it did. */
internal fun recoveryActions(paths: UpdatePaths): List<String> {
    val actions = mutableListOf<String>()
    val liveCoreUsable = File(paths.coreDir, "server.js").exists()
    if (paths.coreBak.exists()) {
        // The old core is only put back when there is no working one in place: after a completed
        // swap the backup is the core being replaced, and restoring it would undo the update.
        if (!liveCoreUsable) actions += "restore-core"
        else actions += "drop-core-backup"
    }
    if (paths.dataBak.exists()) actions += "restore-data"
    if (paths.extBak.exists()) actions += "restore-extensions"
    if (paths.configBak.exists()) actions += "restore-config"
    if (paths.optsBak.exists()) actions += "restore-options"
    return actions
}

/**
 * Puts back whatever a killed update left in a backup directory.
 *
 * Data goes first: the core can be re-extracted from the APK, the reader's chats cannot.
 */
internal fun recoverUpdate(paths: UpdatePaths, log: (String) -> Unit = {}): List<String> {
    val actions = recoveryActions(paths)
    if (actions.isEmpty()) return actions
    log("interrupted update: " + actions.joinToString(","))
    for (action in actions) {
        try {
            when (action) {
                "restore-data" ->
                    putBack(paths.dataBak, File(paths.coreDir, "data"))
                "restore-extensions" ->
                    putBack(paths.extBak, File(paths.coreDir, "public/scripts/extensions/third-party"))
                "restore-config" ->
                    putBack(paths.configBak, File(paths.coreDir, "config.yaml"))
                "restore-options" ->
                    putBack(paths.optsBak, File(paths.coreDir, "tavern-opts.json"))
                "restore-core" -> {
                    try { paths.coreDir.deleteRecursively() } catch (_: Exception) {}
                    paths.coreDir.parentFile?.mkdirs()
                    FileUtils.moveDirSafely(paths.coreBak, paths.coreDir)
                }
                "drop-core-backup" -> {
                    try { paths.coreBak.deleteRecursively() } catch (_: Exception) {}
                }
            }
        } catch (error: Exception) {
            // One failed restore must not stop the next: the data directory is the one that
            // matters most, and it is handled first for exactly that reason.
            log("interrupted update: $action failed: ${error.message}")
        }
    }
    return actions
}

/** Replaces the live copy with the backup, whatever the live copy is (directory or file). */
private fun putBack(backup: File, live: File) {
    if (!backup.exists()) return
    if (live.exists()) {
        if (live.isDirectory) live.deleteRecursively() else live.delete()
    }
    live.parentFile?.mkdirs()
    FileUtils.moveDirSafely(backup, live)
}

object CoreUpdater {

    private const val TAG = "CoreUpdater"
    private const val UPDATE_LOCK_FILE = "core-update.lock"
    private const val UPDATE_LOCK_MAX_AGE_MS = 30 * 60 * 1000L
    private const val RUNTIME_STAMP_FILE = "core-runtime-stamp"
    // Written before the user's data is moved aside and deleted once the new core is in place and
    // the data is back. Its presence at start means an update was killed between those two points.
    private const val UPDATE_JOURNAL_FILE = "core-update-journal.json"

    private val updateOwnedInProcess = AtomicBoolean(false)
    /**
     * The lock bridges the main process and :node so automatic health recovery
     * does not restart Node while the core directory is being replaced.
     */
    fun beginUpdate(context: Context) {
        updateOwnedInProcess.set(true)
        try {
            File(context.filesDir, UPDATE_LOCK_FILE)
                .writeText(System.currentTimeMillis().toString())
        } catch (_: Exception) {}
    }

    private fun journalFile(context: Context) = File(context.filesDir, UPDATE_JOURNAL_FILE)

    private fun clearJournal(context: Context) {
        try { journalFile(context).delete() } catch (_: Exception) {}
    }

    /**
     * Finishes an update that was killed between moving the user's data aside and putting it back.
     *
     * Runs before the core is checked for extraction: a killed update may have left no core at
     * all, and extracting first would give the reader a fresh core with an empty data directory
     * while their chats sat in a backup folder nothing points at.
     */
    fun recoverInterruptedUpdate(context: Context) {
        if (!journalFile(context).exists()) return
        val coreDir = File(context.filesDir, "core")
        val paths = UpdatePaths(
            coreDir = coreDir,
            coreBak = File(context.filesDir, "core-update-bak"),
            dataBak = File(context.filesDir, "data-update-bak"),
            extBak = File(context.cacheDir, "ext-update-bak"),
            configBak = File(context.filesDir, "config-update-bak"),
            optsBak = File(context.filesDir, "tavern-opts-update-bak"),
        )
        val actions = recoverUpdate(paths) { line -> Log.w(TAG, line) }
        if (actions.isNotEmpty()) {
            com.tavern.app.log.TavernLog.boot('w', "上次更新没有完成，已放回：" + actions.joinToString("、"))
        }
        clearJournal(context)
    }

    fun endUpdate(context: Context) {
        updateOwnedInProcess.set(false)
        try {
            File(context.filesDir, UPDATE_LOCK_FILE).delete()
        } catch (_: Exception) {}
    }

    fun isUpdateInProgress(context: Context): Boolean {
        if (updateOwnedInProcess.get()) return true
        val lock = File(context.filesDir, UPDATE_LOCK_FILE)
        if (!lock.exists()) return false
        val startedAt = lock.readText().trim().toLongOrNull()
        if (
            startedAt == null
            || System.currentTimeMillis() - startedAt > UPDATE_LOCK_MAX_AGE_MS
        ) {
            try { lock.delete() } catch (_: Exception) {}
            return false
        }
        return true
    }

    /** Called after an app process restart; an in-process update cannot survive it. */
    fun clearStaleUpdateLock(context: Context) {
        if (updateOwnedInProcess.get()) return
        try {
            File(context.filesDir, UPDATE_LOCK_FILE).delete()
        } catch (_: Exception) {}
    }

    /**
     * Merges the runtime and patches the app ships with into the core directory.
     *
     * Reading the archive means inflating all of it — 120 MB across some 22k entries — and doing
     * that on every launch dominated startup. The merge only changes when this app or the bundled
     * core changes, so it is stamped and skipped otherwise. The core ships inside the APK and is
     * never installed from elsewhere, so nothing else can move this stamp.
     */
    fun ensureRuntimePatches(context: Context, targetRoot: File) {
        if (!targetRoot.exists()) return
        val stampFile = File(context.filesDir, RUNTIME_STAMP_FILE)
        val stamp = "${com.tavern.app.BuildConfig.VERSION_CODE}:${AssetExtractor.readBundledRevision(context)}"
        if (stampFile.exists() && stampFile.readText().trim() == stamp) return
        restoreBundledRuntime(context, targetRoot)
        applyBundledPatchManifest(context, targetRoot)
        disableExtensionStartupUpdate(targetRoot)
        try { stampFile.writeText(stamp) } catch (_: Exception) {}
    }


    private fun restoreBundledRuntime(
        context: Context,
        targetRoot: File,
    ) {
        val targetBase = targetRoot.canonicalPath
        context.assets.open("core/tavern-core.zip").use { input ->
            ZipInputStream(input).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    // The memory runtime lives beside the server wrapper, and its folder was
                    // renamed: `memory-engine/` in the core this app shipped with, `chat-memory/`
                    // in the current one. Both are copied, so a core built either way keeps the
                    // memory code that matches this APK instead of an older one left on disk.
                    val keep = name == "server-wrapper.cjs"
                        || name == "stctrl-runtime.cjs"
                        // The wrapper imports this by name; a package built before it existed
                        // leaves the server without its memory mount.
                        || name == "memory-service.cjs"
                        || name.startsWith("chat-memory/")
                        || name.startsWith("memory-engine/")
                    if (keep && !entry.isDirectory) {
                        val target = File(targetRoot, name)
                        if (!target.canonicalPath.startsWith(targetBase + File.separator)) {
                            throw SecurityException("内置运行时路径异常：$name")
                        }
                        target.parentFile?.mkdirs()
                        FileOutputStream(target).use { zis.copyTo(it, 65536) }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
    }

    private fun disableExtensionStartupUpdate(targetRoot: File) {
        val file = File(targetRoot, "public/scripts/extensions.js")
        if (!file.exists()) return
        val original = file.readText()
        val oldLf = "    if (versionChanged && enableAutoUpdate) {\n" +
            "        await autoUpdateExtensions(false);\n" +
            "    }\n\n" +
            "    await activateExtensions();"
        val newLf = "    // Extension updates are manual on Android so startup never waits on network I/O.\n" +
            "    await activateExtensions();"
        val oldCrlf = oldLf.replace("\n", "\r\n")
        val newCrlf = newLf.replace("\n", "\r\n")
        val updated = when {
            original.contains(oldLf) -> original.replace(oldLf, newLf, ignoreCase = false)
            original.contains(oldCrlf) -> original.replace(oldCrlf, newCrlf, ignoreCase = false)
            else -> original
        }
        if (updated != original) {
            file.writeText(updated)
            Log.i(TAG, "Disabled extension startup auto-update in downloaded core")
        }
    }

    private fun applyBundledPatchManifest(
        context: Context,
        targetRoot: File,
    ) {
        val manifest = context.assets.open("core/core-patches.json")
            .bufferedReader()
            .use { JSONObject(it.readText()) }
        val patches = manifest.optJSONArray("patches") ?: return
        for (index in 0 until patches.length()) {
            val patch = patches.optJSONObject(index) ?: continue
            val path = patch.optString("path")
            val old = patch.optString("old")
            val new = patch.optString("new")
            if (path.isBlank() || old.isBlank() || new.isBlank()) continue
            val file = File(targetRoot, path)
            if (!file.exists()) {
                throw Exception("运行时补丁目标不存在：$path")
            }
            val original = file.readText()
            val result = applyBundledPatch(
                original,
                old,
                new,
                patch.optBoolean("applyToPatched", false),
            )
            when (result.outcome) {
                BundledPatchOutcome.APPLIED -> file.writeText(result.text)
                BundledPatchOutcome.SKIPPED -> {}
                BundledPatchOutcome.ANCHOR_MISSING -> {
                    // A package this project built already carries the patches that existed when it
                    // was packed. An opted-in fork patch that no longer matches is skipped rather
                    // than making every launch fail.
                    if (packageAlreadyPatched(original)) {
                        Log.w(TAG, "Skipped mismatched fork patch: $path (${index + 1})")
                    } else {
                        throw Exception("运行时补丁锚点不匹配：$path（第 ${index + 1} 条）")
                    }
                }
            }
        }
        Log.i(TAG, "Applied ${patches.length()} runtime core patches")
    }
}

/**
 * The first line this project writes into every upstream file it rewrites.
 *
 * It doubles as "this package was packed here": a core carrying it has already had the patches of
 * its build applied, so a patch whose anchor is gone is one added after that build, not a broken
 * archive.
 */
internal const val MODIFICATION_NOTICE = "Modified by ST-Ctrl for Android"

/** True when a file already carries this project's rewrite notice. */
internal fun packageAlreadyPatched(text: String): Boolean = text.contains(MODIFICATION_NOTICE)

/** True when a bundled patch must be skipped: rewritten files skip all but explicitly opted-in patches. */
internal fun shouldSkipBundledPatch(text: String, applyToPatched: Boolean): Boolean =
    packageAlreadyPatched(text) && !applyToPatched

internal enum class BundledPatchOutcome { APPLIED, SKIPPED, ANCHOR_MISSING }

internal data class BundledPatchResult(
    val outcome: BundledPatchOutcome,
    val text: String,
)

/**
 * Applies one bundled patch to text. Rewritten files skip all patches except those that opt in
 * with applyToPatched. Inserted text follows the line endings of the anchor or the target file.
 */
internal fun applyBundledPatch(
    original: String,
    old: String,
    new: String,
    applyToPatched: Boolean,
): BundledPatchResult {
    if (shouldSkipBundledPatch(original, applyToPatched)) {
        return BundledPatchResult(BundledPatchOutcome.SKIPPED, original)
    }
    if (original.contains(new) || original.contains(new.replace("\n", "\r\n"))) {
        return BundledPatchResult(BundledPatchOutcome.SKIPPED, original)
    }
    val oldCandidates = listOf(old, old.replace("\n", "\r\n"))
    val matchedIndex = oldCandidates.indexOfFirst { original.contains(it) }
    if (matchedIndex < 0) {
        return BundledPatchResult(BundledPatchOutcome.ANCHOR_MISSING, original)
    }
    val oldText = oldCandidates[matchedIndex]
    val newCandidates = listOf(new, new.replace("\n", "\r\n"))
    val newText = when {
        oldText.contains("\r\n") -> newCandidates[1]
        oldText.contains("\n") -> newCandidates[0]
        original.contains("\r\n") -> newCandidates[1]
        else -> newCandidates[0]
    }
    return BundledPatchResult(
        BundledPatchOutcome.APPLIED,
        original.replaceFirst(oldText, newText),
    )
}
