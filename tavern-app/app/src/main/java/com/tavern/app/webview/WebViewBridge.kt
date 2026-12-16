package com.tavern.app.webview

import com.tavern.app.util.AppToast
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * The file name the memory service stores a chat's state under.
 *
 * A byte is signed here, and `%02x` on a negative one prints sixteen characters, so the mask is
 * what keeps the key at the service's own length. Any other difference in the digest and the
 * lookup answers "never consolidated" for a chat that has an archive.
 */
internal fun archiveStateKey(owner: String, fileName: String): String =
    MessageDigest.getInstance("SHA-1")
        .digest((owner + "/" + fileName).toByteArray(Charsets.UTF_8))
        .joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        .take(16)

class WebViewBridge(private val context: Context) {

    @JavascriptInterface
    fun log(message: String) {
        // Debug builds only: any page script can write here.
        if (com.tavern.app.BuildConfig.DEBUG) Log.d("TavernWebView", message)
    }

    @JavascriptInterface
    fun getPlatform(): String = "android"

    @JavascriptInterface
    fun getAppVersion(): String = com.tavern.app.BuildConfig.VERSION_NAME

    /**
     * Reported by the page when a reply starts and when it ends.
     *
     * The unattended memory pass reads this: it must not queue a consolidation call in front of
     * the reply the reader is waiting on, and outside a generation there is nothing to queue
     * behind.
     */
    @JavascriptInterface
    fun setGenerating(value: Boolean) {
        if (value) {
            com.tavern.app.service.GenerationNotice.cancelScheduled()
        }
        com.tavern.app.console.GenerationState.set(value)
    }

    /**
     * Reported once per reply, when the page knows how it ended.
     *
     * [reason] is "stopped" when the reader pressed stop, "interrupted" when the page saw the
     * generation end without the message being finished, and "ended" otherwise. [produced] is
     * whether the chat grew while the reply was being written, which is as far as the page can see:
     * a refused request, an exhausted quota and a dropped connection all end without a message and
     * are indistinguishable from each other. [floor] is the chat length at that moment, which is
     * what a notification needs to say which reply it means.
     */
    @JavascriptInterface
    fun generationFinished(reason: String, produced: Boolean, floor: Int) {
        com.tavern.app.console.GenerationState.set(false)
        com.tavern.app.service.GenerationNotice.finishedNow(context, reason, produced, floor)
        com.tavern.app.MainActivity.onReplyFinished()
    }

    /**
     * The page's end event, held for a beat on the main thread so a continuation can cancel it.
     * The pause cannot use a page timer: a WebView that is no longer on screen throttles them,
     * and the notice would arrive only after the reader came back.
     */
    @JavascriptInterface
    fun generationEndPending(reason: String, produced: Boolean, floor: Int) {
        com.tavern.app.service.GenerationNotice.scheduleEnd(context, reason, produced, floor)
    }

    @JavascriptInterface
    fun cancelGenerationEnd() {
        com.tavern.app.service.GenerationNotice.cancelScheduled()
    }

    /**
     * Leaves the tavern for the console, from a button inside the page.
     *
     * The back key inside a chat asks whether to close the chat, so a reader who wants the console
     * had no way out that did not first close what they were reading. Same entry the notification
     * uses, so both land on the console with the service still running.
     */
    @JavascriptInterface
    fun openConsole() {
        Handler(Looper.getMainLooper()).post {
            try {
                context.startActivity(android.content.Intent(context, com.tavern.app.MainActivity::class.java).apply {
                    action = com.tavern.app.service.TavernForegroundService.ACTION_ENTER_CONSOLE
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)
                })
            } catch (e: Exception) {
                AppToast.show(context, "打不开控制台", Toast.LENGTH_SHORT)
            }
        }
    }

    @JavascriptInterface
    fun shareText(text: String) {
        Handler(Looper.getMainLooper()).post {
            try {
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, text)
                }
                context.startActivity(android.content.Intent.createChooser(send, "分享"))
            } catch (e: Exception) {
                AppToast.show(context, "分享失败：${e.message}", Toast.LENGTH_SHORT)
            }
        }
    }

    @JavascriptInterface
    fun toggleFullscreen(): String {
        val enabled = !fullscreenEnabled
        fullscreenEnabled = enabled
        Handler(Looper.getMainLooper()).post {
            onFullscreenChanged?.invoke(enabled)
        }
        return if (enabled) "1" else "0"
    }

    /** Numbers the page needs to apply a setting. Zero means "not set". */
    @JavascriptInterface
    fun tavernNumber(name: String): Int = when (name) {
        "chat_memory_keep" -> com.tavern.app.console.SettingsState.chatMemoryKeepFloors()
        "chat_memory_block" -> com.tavern.app.console.SettingsState.chatMemoryBlockFloors()
        else -> 0
    }

    /**
     * The floor the archive has reached in this chat, or -1 when it has never been consolidated
     * or cannot be attributed.
     *
     * The page hides floors in blocks, and a block must not be hidden before the pass has written
     * a row for it: hidden floors leave the request, so a block with no row is text the model
     * never sees and the reader can no longer send. The archive key is what the memory service
     * files a chat under, so the lookup is the same one, computed here instead of asked for.
     *
     * -1 also covers a key two chats share: a group named after a character, holding a chat of the
     * same name, files under that character's key, so the state file holds whichever chat wrote
     * last and says nothing about which one that was. Hiding floors on its word would hide them in
     * the wrong conversation.
     */
    @JavascriptInterface
    fun tavernArchiveTo(character: String, fileName: String): Int {
        val owner = character.trim()
        val name = fileName.trim()
        // A name from the page is still a name from the page: a slash would reach a directory
        // this lookup has no business reading.
        if (owner.isEmpty() || name.isEmpty()) return -1
        if (owner.contains('/') || owner.contains('\\') || owner.contains("..")) return -1
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return -1
        return try {
            val coreDir = com.tavern.app.util.AssetExtractor.getCoreDir(context)
            val userDir = File(coreDir, "data/default-user")
            val sharedKey = File(userDir, "chats/$owner/$name").isFile &&
                File(userDir, "group chats/$name").isFile
            if (sharedKey) return -1
            val key = archiveStateKey(owner, name)
            val file = File(coreDir, "data/stctrl-chat-memory/state/$key.state.json")
            if (!file.isFile) return -1
            JSONObject(file.readText()).optInt("lastIndex", -1)
        } catch (e: Exception) {
            -1
        }
    }

    @JavascriptInterface
    fun isFullscreen(): String = if (fullscreenEnabled) "1" else "0"

    @JavascriptInterface
    /** Returns 1 if the user enabled compatibility mode in settings. */
    fun compatModeEnabled(): String =
        if (com.tavern.app.console.SettingsState.compatModeEnabled()) "1" else "0"

    @JavascriptInterface
    /** Current perf factor (0.15..1.0), used by the injected chat renderer. */
    fun perfFactor(): String =
        String.format(java.util.Locale.US, "%.3f", com.tavern.app.console.SettingsState.currentFactor())

    /**
     * Returns 1 when the named tavern optimization is enabled.
     *
     * An unknown name answers "off". A core that is newer than the app asks for a name this
     * build has never heard of, and the page script of such a core reads the answer as consent
     * to change the prompt; "off" is the only safe answer for something the app cannot see in
     * its own settings.
     */
    @JavascriptInterface
    fun tavernOpt(name: String): String {
        val enabled = when (name) {
              "chat_virtual" -> com.tavern.app.console.SettingsState.tavernChatVirtualEnabled()
              "perf_animation" -> com.tavern.app.console.SettingsState.tavernPerfAnimEnabled()
              "chat_memory_ghost" -> com.tavern.app.console.SettingsState.chatMemoryGhostEnabled()
              // The page still reads the retired long-memory key; answer with the current switch.
              "long_memory" -> com.tavern.app.console.SettingsState.chatMemoryEnabled()
              else -> false
        }
        return if (enabled) "1" else "0"
    }

    @JavascriptInterface
    fun pendingDeployedCharacter(): String =
        com.tavern.app.console.pages.CharacterDeploymentNotice.peek(context)

    @JavascriptInterface
    fun pendingDeployedName(): String =
        com.tavern.app.console.pages.CharacterDeploymentNotice.peekName(context)

    @JavascriptInterface
    fun consumeDeployedCharacter(avatar: String): String {
        com.tavern.app.console.pages.CharacterDeploymentNotice.consume(context, avatar)
        return "1"
    }

    @JavascriptInterface
    /**
     * Called from injected JS to save exported blob data.
     * dataUrl is a "data:<mime>;base64,..." string.
     * Android opens a SAF file picker — the user chooses where to save.
     *
     * SAF-based export: no DownloadListener, no blob stash.
     */
    fun saveBytes(dataUrl: String, mimeType: String, fileName: String) {
        Handler(Looper.getMainLooper()).post {
            try {
                val comma = dataUrl.indexOf(',')
                if (comma < 0) {
                    AppToast.show(context, "导出失败：数据为空", Toast.LENGTH_SHORT)
                    return@post
                }
                val safeFileName = fileName.ifBlank { "tavern-export" }

                onSaveRequested?.invoke(dataUrl, mimeType, safeFileName)
                    ?: AppToast.show(context, "导出错误：未初始化", Toast.LENGTH_SHORT)
            } catch (e: Exception) {
                Log.w("WebViewBridge", "saveBytes failed: ${e.message}")
                AppToast.show(context, "导出失败：${e.message}", Toast.LENGTH_SHORT)
            }
        }
    }

    @JavascriptInterface
    /**
     * Receives a Blob in fixed-size chunks. Each chunk is decoded to a small
     * byte[] and appended to a cache file, so exports never materialize as one
     * huge Base64 string or byte[] in the app process.
     */
    fun saveChunk(dataUrl: String, mimeType: String, fileName: String, index: Int, total: Int) {
        try {
            val comma = dataUrl.indexOf(',')
            if (comma < 0) return
            val payload = dataUrl.substring(comma + 1)
            val bytes = Base64.decode(payload, Base64.DEFAULT)
            val file = synchronized(chunkLock) {
                if (index <= 0) {
                    chunkFile?.let { runCatching { it.delete() } }
                    chunkFile = java.io.File(context.cacheDir, "tavern-export-${System.currentTimeMillis()}.part")
                }
                val target = chunkFile ?: return@synchronized null
                java.io.FileOutputStream(target, true).use { it.write(bytes) }
                chunkMime = mimeType
                chunkName = fileName
                if (index + 1 >= total) {
                    val ready = target
                    chunkFile = null
                    ready
                } else {
                    null
                }
            }
            if (file != null) {
                val ready = file
                val mime = chunkMime.ifBlank { mimeType }
                val name = chunkName.ifBlank { fileName }
                Handler(Looper.getMainLooper()).post {
                    onChunkComplete?.invoke(ready, mime, name)
                        ?: AppToast.show(context, "导出错误：未初始化", Toast.LENGTH_SHORT)
                }
            }
        } catch (e: Exception) {
            Log.w("WebViewBridge", "saveChunk failed at $index/$total: ${e.message}")
            AppToast.show(context, "导出失败：${e.message}", Toast.LENGTH_SHORT)
        }
    }

    companion object {
        /**
         * Set by MainActivity. Called when JS requests a file save.
         * Parameters: (dataUrl, mimeType, suggestedFileName)
         * The handler should open a SAF CreateDocument launcher.
         */
        var onSaveRequested: ((String, String, String) -> Unit)? = null

        /**
         * Called with the assembled cache file after the last Blob chunk.
         * The handler should open a SAF CreateDocument launcher and delete the
         * cache file afterwards.
         */
        var onChunkComplete: ((java.io.File, String, String) -> Unit)? = null

        /** Called when the injected tavern fullscreen button changes window mode. */
        var onFullscreenChanged: ((Boolean) -> Unit)? = null

        @Volatile
        private var fullscreenEnabled = false

        fun setFullscreenState(enabled: Boolean) {
            fullscreenEnabled = enabled
        }

        /** Drop any half-assembled chunk export, usually on Activity teardown. */
        fun cancelChunkExport() {
            synchronized(chunkLock) {
                chunkFile?.let { runCatching { it.delete() } }
                chunkFile = null
                chunkMime = ""
                chunkName = ""
            }
        }

        private val chunkLock = Any()
        private var chunkFile: java.io.File? = null
        private var chunkMime = ""
        private var chunkName = ""
    }
}
