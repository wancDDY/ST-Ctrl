package com.tavern.app.console.pages

import android.content.Context
import android.widget.Toast
import com.tavern.app.util.AppToast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicLong

/**
 * Extension installs and updates that outlive the extensions page.
 *
 * An install run in the page's own composition scope is cancelled by switching hub tabs or
 * leaving the page — while the dialog's "background" button only hides the report, which reads
 * as an install that keeps running. Holding the jobs and their progress here keeps the work alive
 * and lets any surface show it.
 *
 * Each one is a task of its own: two extensions can be installed at once, and an update is the
 * same pipeline under a different heading. Only the same extension twice is refused — both runs
 * would write the same directory, and the second would overwrite what the first just unpacked.
 */
object ExtensionInstall {

    /**
     * One update from the install pipeline. [log] is set when the step is worth a line of
     * its own in the terminal; routine progress carries numbers instead, so a long transfer
     * does not push everything else out of the pane.
     */
    data class Step(
        val phase: String,
        val fraction: Float? = null,
        val downloaded: Long = 0L,
        /** Zero when the server reports no length, which a generated archive does not. */
        val total: Long = 0L,
        val log: String? = null,
    )

    /**
     * One running install or update.
     *
     * [id] names the job for a cancel; [name] is what the reader recognises the extension by and
     * is carried into every report, so two concurrent runs never read as one. [lines] are the
     * detail the task centre draws; the extensions page shows only [name] and the verb.
     */
    data class Task(
        val id: String,
        val url: String,
        val name: String,
        val phase: String,
        /** Measured fraction, or null while the phase cannot be measured. */
        val fraction: Float?,
        val downloaded: Long = 0L,
        val total: Long = 0L,
        /** The version this run replaces, when it replaces one. */
        val updateFrom: String? = null,
        val updateTo: String? = null,
        val lines: List<String> = emptyList(),
        /**
         * What identifies the extension folder this run writes: taken once, when the task is
         * registered, from the address or the name. The board compares these to refuse a second
         * run of the same extension while letting other extensions start beside it.
         */
        val repoKey: String = extensionTaskKey(url, name),
    ) {
        /** The operation as it would be typed, which is what the task centre opens with. */
        val command: String
            get() = when {
                updateFrom == null -> "安装 $name"
                updateTo == null -> "更新 $name（当前 v$updateFrom）"
                else -> "更新 $name  v$updateFrom → v$updateTo"
            }

        /** The action that ends this run, named for what it actually does. */
        val cancelLabel: String
            get() = if (updateFrom != null) "取消更新" else "取消安装"
    }

    /**
     * How one task ended. Each result carries the task it belongs to, so two endings that land
     * together stay two reports rather than the later one replacing the earlier.
     */
    sealed interface Result {
        val taskId: String
        val name: String

        data class Done(
            override val taskId: String,
            override val name: String,
            val updateFrom: String? = null,
            val updateTo: String? = null,
        ) : Result

        data class Failed(
            override val taskId: String,
            override val name: String,
            val message: String,
            /** True when the failed run was replacing an installed version rather than installing. */
            val update: Boolean = false,
        ) : Result

        data class Cancelled(
            override val taskId: String,
            override val name: String,
        ) : Result
    }

    // A terminal that scrolls is a terminal nobody reads from the top, so only the tail is kept.
    private const val LOG_LIMIT = 200

    /** The generic label a zip picked from the phone arrives with; its file name replaces it. */
    private const val GENERIC_LOCAL_NAME = "本地 zip"

    // Independent of any composition: the installs must survive navigating away.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val board = ExtensionTaskBoard()

    val tasks: StateFlow<List<Task>> = board.tasks

    /** Endings the reader has not dismissed yet, oldest first. */
    val results: StateFlow<List<Result>> = board.results

    private val jobs = mutableMapOf<String, Job>()

    private val counter = AtomicLong(0L)

    /**
     * Starts an install or update, or returns null when that extension is already being written.
     *
     * [displayName] is the name the reader knows the extension by. A zip picked from the phone
     * arrives with a generic label and its file name stands in: two zips chosen from the file
     * picker would otherwise carry the same label, and a status line that cannot name what is
     * installing says nothing.
     */
    fun start(
        ctx: Context,
        url: String,
        coreDir: File,
        displayName: String,
        updateFrom: String? = null,
        updateTo: String? = null,
    ): String? {
        val appContext = ctx.applicationContext
        val name = resolvedName(appContext, url, displayName)
        val id = "ext-" + counter.incrementAndGet()
        val task = Task(
            id = id,
            url = url,
            name = name,
            phase = "正在准备…",
            fraction = 0f,
            updateFrom = updateFrom,
            updateTo = updateTo,
        )
        // The check and the insert are one step: two starts of the same extension racing each
        // other must not both pass a look before either lands.
        if (!board.add(task)) return null
        val job = scope.launch {
            val outcome = installExtension(appContext, url, coreDir) { step ->
                // Progress arrives on the download's own thread and can be late: once the task
                // is gone (cancelled, or finished), this update changes nothing.
                board.update(id) { held ->
                    held.copy(
                        phase = step.phase,
                        fraction = step.fraction,
                        downloaded = step.downloaded,
                        total = step.total,
                        lines = step.log?.let { line -> (held.lines + line).takeLast(LOG_LIMIT) }
                            ?: held.lines,
                    )
                }
            }
            // The run was cancelled while the last bytes were landing: the cancel already filed
            // its own result, and nothing here may file a second one for the same task.
            val finished = board.remove(id) ?: return@launch
            jobs.remove(id)
            outcome.fold(
                onSuccess = { installed ->
                    board.addResult(Result.Done(id, installed, updateFrom, updateTo))
                    // The tavern keeps its own extension list; the page has to reload to
                    // pick the new one up whether or not it is on screen right now.
                    com.tavern.app.webview.TavernRefresh.request()
                    AppToast.show(
                        appContext,
                        if (updateFrom != null) {
                            "已更新 $installed，核心页面已刷新"
                        } else {
                            "已安装 $installed，核心页面已刷新"
                        },
                        Toast.LENGTH_SHORT,
                    )
                },
                onFailure = { error ->
                    val message = error.message ?: "未知错误"
                    val verb = if (updateFrom != null) "更新" else "安装"
                    board.addResult(
                        Result.Failed(id, finished.name, message, update = updateFrom != null)
                    )
                    AppToast.show(appContext, "${verb}失败：$message", Toast.LENGTH_LONG)
                },
            )
        }
        jobs[id] = job
        // Cancelled between registering the task and its job being reachable.
        if (board.tasks.value.none { it.id == id }) {
            jobs.remove(id)?.cancel()
        }
        return id
    }

    /** Stops [taskId] and nothing else: the other installs keep running. */
    fun cancel(taskId: String) {
        // Taking the task out is the cancel: a progress update that arrives after this finds no
        // task to write, and the completion path sees it gone and files nothing.
        val task = board.remove(taskId) ?: return
        jobs.remove(taskId)?.cancel()
        board.addResult(Result.Cancelled(taskId, task.name))
    }

    /** The reader has seen [taskId]'s ending. */
    fun dismissResult(taskId: String) {
        board.dismissResult(taskId)
    }

    private fun resolvedName(ctx: Context, url: String, displayName: String): String {
        val given = displayName.trim()
        if (given.isNotEmpty() && given != GENERIC_LOCAL_NAME) return given
        localArchiveName(ctx, url)?.let { return it }
        return url.substringBefore('?').substringAfterLast('/').ifBlank { GENERIC_LOCAL_NAME }
    }

    /** The name the file picker shows for a picked archive, when the uri carries one. */
    private fun localArchiveName(ctx: Context, url: String): String? {
        if (!url.startsWith("content://")) return null
        return runCatching {
            ctx.contentResolver.query(
                android.net.Uri.parse(url),
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }
}

/**
 * The running tasks and their endings, changed only through atomic read-modify-write steps.
 *
 * Progress callbacks arrive on the download's own thread while start, cancel, completion cleanup
 * and dismiss are called from the main thread. A plain read-then-assign over the list lost one of
 * two writes that overlapped — a log line dropped, progress stepping back — and let a late
 * callback of a cancelled run write that task back in. Every change here is a compare-and-set
 * loop or [MutableStateFlow.update], and updates only rewrite an entry that is still listed.
 */
internal class ExtensionTaskBoard {

    private val _tasks = MutableStateFlow<List<ExtensionInstall.Task>>(emptyList())
    val tasks: StateFlow<List<ExtensionInstall.Task>> = _tasks.asStateFlow()

    private val _results = MutableStateFlow<List<ExtensionInstall.Result>>(emptyList())
    val results: StateFlow<List<ExtensionInstall.Result>> = _results.asStateFlow()

    /**
     * Registers [task] unless an extension with the same [key] is already being written.
     * Returns whether it was added: exactly one of two racing starts for one key gets through.
     */
    fun add(task: ExtensionInstall.Task): Boolean {
        while (true) {
            val current = _tasks.value
            if (extensionTaskBusy(current.map { it.repoKey }, task.repoKey)) return false
            if (_tasks.compareAndSet(current, current + task)) return true
        }
    }

    /** Applies [transform] to the task while it is still listed; a removed task stays gone. */
    fun update(taskId: String, transform: (ExtensionInstall.Task) -> ExtensionInstall.Task) {
        _tasks.update { current ->
            current.map { if (it.id == taskId) transform(it) else it }
        }
    }

    /** Takes the task out; null when it was already gone, so one ending reports once. */
    fun remove(taskId: String): ExtensionInstall.Task? {
        while (true) {
            val current = _tasks.value
            val hit = current.firstOrNull { it.id == taskId } ?: return null
            if (_tasks.compareAndSet(current, current.filterNot { it.id == taskId })) return hit
        }
    }

    fun addResult(result: ExtensionInstall.Result) {
        _results.update { it + result }
    }

    fun dismissResult(taskId: String) {
        _results.update { list -> list.filterNot { it.taskId == taskId } }
    }
}

/**
 * The short name of the repository an address names, for the hosts the installer can fetch from:
 * GitHub, GitLab and Gitee. Null for a direct archive link or anything else — those name a file,
 * not a project.
 */
internal fun repoShortNameOf(url: String): String? =
    parseRepoName(url)?.substringAfter("/")
        ?: gitLabRepoPath(url)?.substringAfterLast('/')
        ?: giteeRepoPath(url)?.substringAfterLast('/')

/**
 * What identifies the extension an install writes to: the repository's short name where the
 * address names one, otherwise the file or display name. Two runs with the same key write the
 * same folder, so only one of them may be in flight.
 *
 * The installer names every host's project folder by that short name, so an install (which only
 * has the address) and an update (which carries the manifest's display name) have to land on the
 * same key: keying only GitHub addresses fell back to the name for GitLab and Gitee, and an
 * address and a display name that disagreed let the same folder be written twice.
 */
internal fun extensionTaskKey(url: String, name: String): String {
    val repo = repoShortNameOf(url)
    val chosen = repo
        ?: archiveNameOf(url)
        ?: name.removeSuffix(".zip").removeSuffix(".ZIP")
    return chosen.trim().lowercase()
}

/**
 * The archive's own name when the address is a direct .zip link, the folder the installer saves
 * it under. An update of such a plugin passes the manifest's display name as [name] while its
 * first install only had the address; both resolve through this to the same key. A picked file
 * (content://) has no address-borne name and falls back to the picked file's name.
 */
private fun archiveNameOf(url: String): String? {
    if (url.startsWith("content://")) return null
    val clean = url.substringBefore('?').substringBefore('#')
    if (!clean.endsWith(".zip", ignoreCase = true)) return null
    return clean.substringAfterLast('/').dropLast(4).takeIf { it.isNotBlank() }
}

/** Whether the extension named by [key] is already being installed or updated. */
internal fun extensionTaskBusy(running: Collection<String>, key: String): Boolean =
    running.any { it.equals(key, ignoreCase = true) }
