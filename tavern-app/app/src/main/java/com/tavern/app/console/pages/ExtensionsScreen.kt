package com.tavern.app.console.pages

import android.os.SystemClock
import com.tavern.app.console.components.AppAlertDialog
import com.tavern.app.console.components.holdShownPlaceholder
import com.tavern.app.console.components.ExpandChevron
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import com.tavern.app.console.theme.offsetSpring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tavern.app.console.ExtensionLocation
import com.tavern.app.console.ExtensionTrash
import com.tavern.app.console.TrashEntry
import com.tavern.app.console.components.ConfirmDialog
import com.tavern.app.console.components.DialogConfirmButton
import com.tavern.app.console.components.DialogDismissButton
import com.tavern.app.console.components.InlineLoading
import com.tavern.app.console.components.ListRow
import com.tavern.app.console.components.SkeletonList
import com.tavern.app.console.components.SoftActionButton
import com.tavern.app.console.components.PageTopBar
import com.tavern.app.console.components.SectionLabel
import com.tavern.app.console.components.appTextFieldColors
import com.tavern.app.console.components.AppSwitch
import com.tavern.app.console.theme.AppAlpha
import com.tavern.app.console.theme.AppDimens
import com.tavern.app.console.theme.AppRadius
import com.tavern.app.console.theme.AppPanelShape
import com.tavern.app.console.theme.AppCardShape
import com.tavern.app.console.theme.AppSpacing
import com.tavern.app.console.theme.LocalAppColors
import com.tavern.app.console.theme.LocalFluentMotion
import com.tavern.app.console.theme.enterExpand
import com.tavern.app.console.theme.exitShrink
import com.tavern.app.util.AppToast
import com.tavern.app.util.AssetExtractor
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject


data class ExtensionInfo(
    val dirName: String,
    val displayName: String,
    val description: String,
    val version: String,
    val githubUrl: String = "",
    val enabled: Boolean = true,
    // The core loads both roots, and a name present in both is loaded once from the user
    // directory; the row has to say which root it came from or the reader edits the wrong copy.
    val location: ExtensionLocation = ExtensionLocation.GLOBAL
)

/** Subdirectory of an extension root that holds the plugins the reader turned off; the core
 * lists only direct children, so a plugin parked here is not loaded. */
internal const val DISABLED_EXT_DIR = "_disabled"

/** How long a finished install's report stays on the page before it clears itself. */
private const val OUTCOME_AUTO_DISMISS_MS = 2_600L

// A plugin archive that asks for more than this is treated as malformed (or a zip bomb) rather
// than unpacked into the device's cache.
private const val MAX_ARCHIVE_ENTRIES = 50_000
private const val MAX_ARCHIVE_BYTES = 1_073_741_824L


private suspend fun checkExtensionUpdate(ext: ExtensionInfo): Pair<String?, String> =
    withContext(Dispatchers.IO) {
        if (ext.githubUrl.isBlank()) return@withContext null to "未记录安装地址，无法检查更新"
        val host = hostOf(ext.githubUrl)
        try {
            val tag = when {
                parseRepoName(ext.githubUrl) != null ->
                    fetchGithubTag(parseRepoName(ext.githubUrl)!!)
                gitLabRepoPath(ext.githubUrl) != null ->
                    fetchGitLabTag(host!!, gitLabRepoPath(ext.githubUrl)!!)
                giteeRepoPath(ext.githubUrl) != null ->
                    fetchGiteeTag(giteeRepoPath(ext.githubUrl)!!)
                // A zip direct link records no repository, so there is no release feed to read.
                else -> return@withContext null to "该来源没有版本记录，可重新安装覆盖"
            } ?: return@withContext null to "未找到发布版本"

            val cleanTag = tag.trimStart('v', 'V', ' ')
            if (cleanTag.isEmpty() || !cleanTag.any { it.isDigit() })
                return@withContext null to "无法解析版本号"

            if (compareVersion(cleanTag, ext.version) > 0) {
                return@withContext cleanTag to "发现新版本 $cleanTag（当前：${ext.version}）"
            }
            return@withContext null to "已是最新版本（${ext.version}）"
        } catch (e: Exception) {
            return@withContext null to "检查失败：${e.message?.take(60) ?: "未知错误"}"
        }
    }

/**
 * The extension root inside an extracted archive: the shallowest directory holding a
 * manifest.json, which is what the tavern itself looks for. Archives differ in how they
 * nest — a GitHub zipball has one root folder, a direct zip may have none — so the search
 * walks a few levels instead of assuming a layout.
 */
private fun findExtensionManifest(root: File, maxDepth: Int = 3): File? {
    val queue = ArrayDeque<Pair<File, Int>>()
    queue.add(root to 0)
    while (queue.isNotEmpty()) {
        val (dir, depth) = queue.removeFirst()
        val manifest = File(dir, "manifest.json")
        if (manifest.isFile) return manifest
        if (depth >= maxDepth) continue
        dir.listFiles()?.forEach { child ->
            // node_modules is not the extension root and can be large.
            if (child.isDirectory && child.name != "node_modules") queue.add(child to depth + 1)
        }
    }
    return null
}

/**
 * Installs a third-party extension from a repository page or a direct zip URL.
 *
 * Steps:
 * 1. Resolve the archive URL: GitHub release/main, GitLab or Gitee default branch, or the
 *    user's own zip link on any host
 * 2. Download the zip archive
 * 3. Extract zip to a temp directory
 * 4. Move contents to the third-party extensions directory
 * 5. Write/update manifest.json with the source URL
 *
 * Cleanup of temp files is handled in finally blocks.
 */
internal suspend fun installExtension(
    ctx: Context,
    url: String,
    coreDir: File,
    onProgress: suspend (ExtensionInstall.Step) -> Unit = { }
): Result<String> = withContext(Dispatchers.IO) {
    val isGitHub = parseRepoName(url) != null
    val isGitLab = gitLabRepoPath(url) != null
    val isGitee = giteeRepoPath(url) != null
    val isLocalFile = url.startsWith("content://")
    val repoShortName: String
    val zipUrl: String

    if (isLocalFile) {
        // Local file import: validate extension
        var fileName = ""
        try {
            val uri = android.net.Uri.parse(url)
            val cursor = ctx.contentResolver.query(uri, null, null, null, null)
            if (cursor != null) {
                cursor.use {
                    if (it.moveToFirst()) {
                        val idx = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) fileName = it.getString(idx) ?: ""
                    }
                }
            }
        } catch (_: Exception) {}
        if (fileName.isBlank()) fileName = url.substringAfterLast("/")
        if (!fileName.endsWith(".zip", ignoreCase = true)) {
            return@withContext Result.failure(Exception("仅支持 .zip 格式，当前文件：$fileName"))
        }
        repoShortName = fileName.removeSuffix(".zip").removeSuffix(".ZIP").take(50)
        zipUrl = url
        onProgress(ExtensionInstall.Step("正在准备…", 0f, log = "读取本地文件 $fileName"))
    } else if (isGitHub) {
        val repoFullName = parseRepoName(url)!!
        repoShortName = repoFullName.substringAfter("/")
        // Use Atom feed to find latest release tag
        var rawTag = ""
        try {
            val atomUrl = "https://github.com/$repoFullName/releases.atom"
            val atomConn = URL(atomUrl).openConnection() as HttpURLConnection
            atomConn.setRequestProperty("User-Agent", "TavernApp")
            atomConn.connectTimeout = 10_000; atomConn.readTimeout = 10_000
            val body = atomConn.inputStream.bufferedReader().use { it.readText() }
            atomConn.disconnect()
            rawTag = Regex("""<entry>.*?<title>(.*?)</title>""", RegexOption.DOT_MATCHES_ALL)
                .find(body)?.groupValues?.get(1)?.trim() ?: ""
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {}

        // Use codeload.github.com — case-sensitive, matches SillyTavern's git clone behavior
        val ref = if (rawTag.isNotEmpty()) "refs/tags/$rawTag" else "refs/heads/main"
        zipUrl = "https://codeload.github.com/$repoFullName/zip/$ref"
        onProgress(ExtensionInstall.Step("正在准备下载…", 0f, log = "解析 $repoFullName → $ref"))
    } else if (isGitLab) {
        val host = hostOf(url)!!
        val path = gitLabRepoPath(url)!!
        repoShortName = path.substringAfterLast('/')
        val project = URLEncoder.encode(path, "UTF-8")
        val branch = fetchDefaultBranch("https://$host/api/v4/projects/$project") ?: "main"
        val ref = encodedBranch(branch)
        zipUrl = "https://$host/$path/-/archive/$ref/$repoShortName-$ref.zip"
        onProgress(ExtensionInstall.Step("正在准备下载…", 0f, log = "解析 $path → $branch"))
    } else if (isGitee) {
        val path = giteeRepoPath(url)!!
        repoShortName = path.substringAfterLast('/')
        val branch = fetchDefaultBranch("https://gitee.com/api/v5/repos/$path") ?: "master"
        zipUrl = "https://gitee.com/$path/repository/archive/${encodedBranch(branch)}.zip"
        onProgress(ExtensionInstall.Step("正在准备下载…", 0f, log = "解析 $path → $branch"))
    } else {
        // Direct zip URL — any host works, but a repository page is not an archive.
        val cleanUrl = url.substringBefore('?').substringBefore('#')
        if (!cleanUrl.endsWith(".zip", ignoreCase = true)) {
            return@withContext Result.failure(
                Exception("这个地址不是 zip 直链；请填写代码仓库主页或 .zip 链接")
            )
        }
        val fileName = cleanUrl.substringAfterLast("/")
        repoShortName = (if (fileName.endsWith(".zip", ignoreCase = true)) fileName.dropLast(4) else fileName).take(50)
        zipUrl = url
        onProgress(
            ExtensionInstall.Step(
                "正在准备下载…",
                0f,
                log = "直链 ${url.substringAfter("://").take(72)}"
            )
        )
    }

    val targetDir = extensionDirFor(coreDir, repoShortName)
        ?: return@withContext Result.failure(Exception("插件文件夹名不可用：$repoShortName"))
    var tmpZip: File? = null
    var tmpExtract: File? = null
    var stagedDir: File? = null
    var replacedDir: File? = null

    try {
        // Download or copy zip
        tmpZip = File(ctx.cacheDir, "ext-${UUID.randomUUID()}.zip")
        onProgress(
            ExtensionInstall.Step(
                "正在准备下载…",
                0f,
                log = "下载 ${zipUrl.substringAfter("://").take(72)}"
            )
        )
        if (isLocalFile) {
            // Copy from ContentResolver
            val uri = android.net.Uri.parse(zipUrl)
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmpZip).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: return@withContext Result.failure(Exception("无法读取文件"))
        } else {
            var lastErr = ""
            suspend fun tryDl(url: String): Boolean {
                for (retry in 1..2) {
                    try {
                        val conn = URL(url).openConnection() as HttpURLConnection
                        conn.setRequestProperty("User-Agent", "TavernApp")
                        conn.setRequestProperty("Accept", "application/octet-stream")
                        conn.connectTimeout = 15_000
                        // A read that stalls for a minute is a dead transfer, not a
                        // slow one: the previous two-minute budget meant a stuck
                        // download held the dialog for six minutes before it failed.
                        conn.readTimeout = 30_000
                        conn.instanceFollowRedirects = true
                        val code = conn.responseCode
                        if (code != 200) { lastErr = "HTTP $code"; conn.disconnect(); continue }
                        val total = conn.contentLengthLong.coerceAtLeast(0L)
                        conn.inputStream.use { input ->
                            FileOutputStream(tmpZip).use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var copied = 0L
                                var lastBytes = 0L
                                var lastAt = 0L
                                while (true) {
                                    // Stopping has to stop the transfer, not just its report. This
                                    // loop is the only long wait in the install, and a stop that
                                    // leaves the download running finishes by replacing the very
                                    // extension the reader cancelled, with no report left to say so.
                                    coroutineContext.ensureActive()
                                    val read = input.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                    copied += read
                                    // GitHub builds the source archive while sending it and uses
                                    // chunked encoding, so there is no length to divide by and a
                                    // percentage cannot exist. The byte count always exists, so
                                    // that is what gets reported — a bar with nothing behind it
                                    // was indistinguishable from a dead download.
                                    // At most one report per 300 ms: a write per 64 KB chunk
                                    // recomposes the dialog hundreds of times a second.
                                    val now = System.currentTimeMillis()
                                    val advanced =
                                        total <= 0L || copied - lastBytes >= (total / 100).coerceAtLeast(1L)
                                    if (advanced && now - lastAt >= 300L) {
                                        lastAt = now
                                        lastBytes = copied
                                        val measured = total > 0L
                                        // The terminal already prints the byte count on its
                                        // own line; the phase says only what step this is, so
                                        // an unmeasured transfer does not show its size twice.
                                        onProgress(
                                            ExtensionInstall.Step(
                                                phase = if (measured) {
                                                    "正在下载 ${copied * 100 / total}%"
                                                } else {
                                                    "正在下载…"
                                                },
                                                fraction = if (measured) {
                                                    (copied.toFloat() / total).coerceIn(0f, 1f)
                                                } else {
                                                    null
                                                },
                                                downloaded = copied,
                                                total = total
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        conn.disconnect()
                        // The bytes stay on the terminal's own meta line; a log line naming
                        // them again printed the same size twice in one panel.
                        onProgress(
                            ExtensionInstall.Step(
                                "下载完成，正在解压…",
                                downloaded = tmpZip.length(),
                                total = total,
                            )
                        )
                        return true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastErr = e.message?.take(60) ?: "network error"
                        if (retry == 2) return false
                        Thread.sleep(1000)
                    }
                }
                return false
            }
            var ok = tryDl(zipUrl)
            if (!ok && isGitHub) {
                val repoFullName = parseRepoName(url)!!
                // Fallback: try the other common branch (master ↔ main)
                val fallbackRef = if (zipUrl.contains("refs/heads/main")) "refs/heads/master" else "refs/heads/main"
                ok = tryDl("https://codeload.github.com/$repoFullName/zip/$fallbackRef")
            }
            if (!ok) {
                val hint = when {
                    lastErr.contains("404") ->
                        "\n\n请检查：\n• 仓库地址是否正确（大小写敏感）\n• 仓库是否有发布版本或默认分支"
                    lastErr.contains("403") ->
                        "\n\n站点拒绝访问，可稍后重试或检查网络"
                    lastErr.contains("network") || lastErr.contains("timeout") || lastErr.contains("UnknownHost") ->
                        "\n\n网络连接失败，请检查网络或尝试在核心内安装"
                    lastErr.contains("429") ->
                        "\n\n请求过于频繁，请稍后重试"
                    else -> ""
                }
                return@withContext Result.failure(Exception("下载失败：$lastErr$hint"))
            }
        }

        // 3. Extract zip to temp directory
        tmpExtract = File(ctx.cacheDir, "ext-tmp-${UUID.randomUUID()}")
        tmpExtract.mkdirs()
        onProgress(ExtensionInstall.Step("正在解压…"))

        val extractRoot = tmpExtract.canonicalFile.toPath()
        var unpackedCount = 0
        var unpackedBytes = 0L
        java.io.FileInputStream(tmpZip).use { fis ->
            ZipInputStream(fis).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    coroutineContext.ensureActive()
                    if (unpackedCount >= MAX_ARCHIVE_ENTRIES) {
                        return@withContext Result.failure(
                            Exception("压缩包条目超过 $MAX_ARCHIVE_ENTRIES 个，已停止安装")
                        )
                    }
                    val normalizedName = entry.name.replace('\\', '/')
                    val entryFile = File(tmpExtract, normalizedName)
                    if (!entryFile.canonicalFile.toPath().startsWith(extractRoot)) {
                        return@withContext Result.failure(
                            Exception("压缩包内含有不安全的路径：${entry.name}")
                        )
                    }
                    if (entry.isDirectory) {
                        entryFile.mkdirs()
                    } else {
                        entryFile.parentFile?.mkdirs()
                        FileOutputStream(entryFile).use { fos ->
                            zis.copyTo(fos, bufferSize = 64 * 1024)
                        }
                        unpackedBytes += entryFile.length()
                        if (unpackedBytes > MAX_ARCHIVE_BYTES) {
                            return@withContext Result.failure(
                                Exception("压缩包解压后超过大小上限，已停止安装")
                            )
                        }
                    }
                    unpackedCount++
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        onProgress(ExtensionInstall.Step("正在解压…", log = "解压 $unpackedCount 个条目"))

        // 4. Decide whether this is an extension at all, by the tavern's own rule: the
        // folder that holds manifest.json is the extension, and a folder without one is
        // never loaded. The previous version wrote a stub manifest when none was found,
        // which registered whatever the archive happened to be as an installed extension
        // (and made a genuinely manifest-less download look installed but dead).
        onProgress(ExtensionInstall.Step("正在校验…"))
        val manifestFile = findExtensionManifest(tmpExtract)
            ?: return@withContext Result.failure(
                Exception(
                    "这不是核心插件：压缩包里没有 manifest.json。\n\n" +
                        "核心按 manifest.json 识别插件（它声明要加载的 js/css）。" +
                        "请确认下载的是插件仓库，而不是普通项目或压缩包。"
                )
            )
        val manifest = try {
            JSONObject(manifestFile.readText())
        } catch (e: Exception) {
            return@withContext Result.failure(Exception("这不是核心插件：manifest.json 不是有效的 JSON（${e.message}）"))
        }
        val displayName = manifest.optString("display_name").takeIf { it.isNotBlank() } ?: repoShortName
        val version = manifest.optString("version").takeIf { it.isNotBlank() }
        val entryCount = listOf("js", "css").count { manifest.optString(it).isNotBlank() }
        if (entryCount == 0 && manifest.optString("display_name").isBlank()) {
            // A manifest with neither an entry point nor a name declares nothing to load.
            return@withContext Result.failure(
                Exception("这不是核心插件：manifest.json 里没有 js/css 或 display_name")
            )
        }

        onProgress(
            ExtensionInstall.Step(
                "正在校验…",
                log = "校验 manifest.json → $displayName" + (version?.let { " v$it" } ?: "")
            )
        )

        val sourceDir = manifestFile.parentFile ?: tmpExtract
        val parentDir = targetDir.parentFile
            ?: return@withContext Result.failure(Exception("插件目录不存在：$repoShortName"))
        if (!parentDir.mkdirs() && !parentDir.isDirectory) {
            return@withContext Result.failure(Exception("无法创建插件目录"))
        }
        // Finish the whole copy and its manifest edit in a staging directory before touching the
        // installed one, so a failure here leaves the previous version in place.
        val staged = File(ctx.cacheDir, "ext-stage-${UUID.randomUUID()}")
        stagedDir = staged
        sourceDir.copyRecursively(staged, overwrite = true)
        onProgress(ExtensionInstall.Step("正在写入…", log = "写入 third-party/$repoShortName"))

        // 5. Keep the download address, next to the manifest the archive brought.
        File(staged, "manifest.json").let { file ->
            try {
                val written = JSONObject(file.readText())
                written.put("github_url", url)
                file.writeText(written.toString(2))
            } catch (_: Exception) {
            }
        }

        coroutineContext.ensureActive()
        val backupDir = File(ctx.cacheDir, "ext-old-${UUID.randomUUID()}")
        replacedDir = backupDir
        val movedOld = if (targetDir.exists()) {
            backupDir.deleteRecursively()
            if (!targetDir.renameTo(backupDir)) {
                return@withContext Result.failure(Exception("无法替换已有插件目录：$repoShortName"))
            }
            true
        } else false
        val placed = runCatching {
            staged.renameTo(targetDir) || run {
                staged.copyRecursively(targetDir, overwrite = true)
                true
            }
        }.getOrDefault(false)
        if (!placed) {
            try { targetDir.deleteRecursively() } catch (_: Exception) {}
            if (movedOld) backupDir.renameTo(targetDir)
            return@withContext Result.failure(Exception("写入插件目录失败：$repoShortName"))
        }
        if (movedOld) backupDir.deleteRecursively()
        staged.deleteRecursively()

        onProgress(ExtensionInstall.Step("安装完成", 1f))
        Result.success(if (version != null) "$displayName v$version" else displayName)
    } catch (e: CancellationException) {
        // A cancelled run is not a failed one: it must not be reported as a failure.
        throw e
    } catch (e: Exception) {
        Result.failure(Exception(e.message?.takeIf { it.isNotBlank() } ?: "未知错误"))
    } finally {
        // Always clean up temp files and any directory left behind by an interrupted swap.
        tmpZip?.let { try { it.delete() } catch (_: Exception) {} }
        tmpExtract?.let { try { it.deleteRecursively() } catch (_: Exception) {} }
        stagedDir?.let { try { it.deleteRecursively() } catch (_: Exception) {} }
        replacedDir?.let { try { it.deleteRecursively() } catch (_: Exception) {} }
    }
}


@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ExtensionsScreen(
    onBack: () -> Unit,
    showHeader: Boolean = true,
    isTabContent: Boolean = false
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val coreDir = remember { AssetExtractor.getCoreDir(ctx) }
    val motion = LocalFluentMotion.current

    var extensions by remember { mutableStateOf<List<ExtensionInfo>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var expandedDirs by remember { mutableStateOf<Set<String>>(emptySet()) }

    var showInstallDialog by remember { mutableStateOf(false) }
    var installUrl by remember { mutableStateOf("") }
    var installError by remember { mutableStateOf<String?>(null) }

    var pendingOverwriteUrl by remember { mutableStateOf<String?>(null) }
    var pendingOverwriteName by remember { mutableStateOf<String?>(null) }

    var deleteTarget by remember { mutableStateOf<ExtensionInfo?>(null) }

    var checkingUpdateDir by remember { mutableStateOf<String?>(null) }
    var updateTarget by remember { mutableStateOf<ExtensionInfo?>(null) }
    var updateVersion by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        isLoading = true
        val startedAt = SystemClock.elapsedRealtime()
        extensions = withContext(Dispatchers.IO) { loadExtensions(coreDir) }
        holdShownPlaceholder(SystemClock.elapsedRealtime() - startedAt)
        isLoading = false
    }

    var trash by remember { mutableStateOf<List<TrashEntry>>(emptyList()) }
    var trashExpanded by remember { mutableStateOf(false) }
    var clearingTrash by remember { mutableStateOf(false) }

    fun refreshTrash() {
        scope.launch {
            trash = withContext(Dispatchers.IO) { ExtensionTrash.list(coreDir) }
        }
    }

    LaunchedEffect(Unit) { refreshTrash() }

    fun refreshExtensions() {
        scope.launch {
            extensions = withContext(Dispatchers.IO) { loadExtensions(coreDir) }
            refreshTrash()
        }
    }

    fun restoreFromTrash(entry: TrashEntry) {
        scope.launch {
            val outcome = withContext(Dispatchers.IO) { ExtensionTrash.restore(coreDir, entry) }
            refreshExtensions()
            AppToast.show(
                ctx,
                outcome.exceptionOrNull()?.message ?: "已恢复「${entry.name}」，刷新页面后生效",
                Toast.LENGTH_LONG,
            )
        }
    }

    fun clearTrash() {
        scope.launch {
            withContext(Dispatchers.IO) { ExtensionTrash.clear(coreDir) }
            clearingTrash = false
            refreshTrash()
        }
    }

    // The installs themselves live in ExtensionInstall so they survive leaving this page; the
    // page states each running one by name and nothing more. Nothing here may own the job: a
    // composition scope dies with the page, which silently cancelled a download the dialog had
    // just called background.
    val installTasks by ExtensionInstall.tasks.collectAsState()
    val installResults by ExtensionInstall.results.collectAsState()
    // An update reports the versions it moved between; a fresh install has nothing to compare.
    val updateOutcome = installResults.filterIsInstance<ExtensionInstall.Result.Done>()
        .lastOrNull { it.updateFrom != null }
    // The task the open dialog started, so its confirm button can still call that run off while
    // another plugin installs beside it.
    var dialogTaskId by remember { mutableStateOf<String?>(null) }
    val doneCount = installResults.count { it is ExtensionInstall.Result.Done }
    // The list has to pick up whatever landed, and it may have landed after the reader left.
    LaunchedEffect(doneCount) {
        if (doneCount > 0) refreshExtensions()
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        ExtensionInstall.start(ctx, uri.toString(), coreDir, "本地 zip")
    }

    fun dismissInstallDialog() {
        showInstallDialog = false
        installUrl = ""
        installError = null
        dialogTaskId = null
    }

    // The status line, the toast and the result all name the extension: a second run beside this
    // one is a separate task, and "installing" alone would not say which one started.
    fun startInstall(url: String): String? {
        installError = null
        val id = ExtensionInstall.start(ctx, url, coreDir, extensionDisplayName(url))
        if (id == null) {
            AppToast.show(ctx, "这个插件已在安装或更新中，稍候再试", Toast.LENGTH_SHORT)
        }
        return id
    }

    fun requestInstall(url: String): String? {
        // For GitHub URLs, check for existing extension first
        val repoName = parseRepoName(url)
        if (repoName != null) {
            val repoShortName = repoName.substringAfter("/")
            val targetDir = extensionDirFor(coreDir, repoShortName)
            if (targetDir != null && targetDir.exists()) {
                pendingOverwriteUrl = url
                pendingOverwriteName = repoShortName
                return null
            }
        }
        // GitHub or direct zip URL — both supported
        return startInstall(url)
    }

    val accentColor = LocalAppColors.current.accent
    val errorColor = LocalAppColors.current.error
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(modifier = Modifier.fillMaxSize()) {
            if (showHeader) {
                PageTopBar(
                    title = "插件",
                    onBack = onBack,
                )
            }

            // As an embedded tab the header row is dropped, and as tab content the
            // label is dropped too — the tab row above already says what this is.
            if (!showHeader && !isTabContent) {
                SectionLabel("插件")
            }

            if (showHeader) {
                Text(
                    "管理已安装的插件",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = AppAlpha.onSurfaceSecondary),
                    modifier = Modifier.padding(horizontal = AppSpacing.lg)
                )
                Text(
                    "支持代码仓库主页和 zip 直链，网络受限时可能失败",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = AppAlpha.onSurfaceTertiary),
                    modifier = Modifier.padding(horizontal = AppSpacing.lg)
                )
            }

            // One line per run, by name, heading the list instead of trailing under it: a run
            // sent to the background is the first thing the page is doing, and a line at the
            // foot sat under the floating button and past the plugins it was writing. The steps
            // and bytes belong to the task centre. Hidden while the install sheet is open: the
            // sheet lists the same runs, and repeating them behind it put two cancel actions on
            // one screen for the same download.
            if (!showInstallDialog && installTasks.isNotEmpty()) {
                Spacer(Modifier.height(AppSpacing.sm))
                installTasks.forEach { task ->
                    ExtensionTaskStatusRow(
                        task = task,
                        onCancel = { ExtensionInstall.cancel(task.id) },
                        modifier = Modifier.padding(horizontal = AppSpacing.lg),
                    )
                }
            }

            // Removal is undoable, so the undo has to be somewhere the reader will look: without
            // this, a directory moved aside was invisible and the plugin simply seemed to vanish.
            if (trash.isNotEmpty()) {
                Spacer(modifier = Modifier.height(AppSpacing.sm))
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
                    shape = AppCardShape,
                    color = MaterialTheme.colorScheme.surface,
                ) {
                    Column {
                        ListRow(
                            icon = Icons.Outlined.Delete,
                            title = "回收站",
                            subtitle = "${trash.size} 个已移除的插件",
                            onClick = { trashExpanded = !trashExpanded },
                            trailing = {
                                ExpandChevron(
                                    expanded = trashExpanded,
                                    contentDescription = if (trashExpanded) "收起" else "展开",
                                    tint = MaterialTheme.colorScheme.onSurface
                                        .copy(alpha = AppAlpha.disabled),
                                    modifier = Modifier.size(AppDimens.iconMd),
                                )
                            },
                        )
                        AnimatedVisibility(
                            visible = trashExpanded,
                            enter = motion.enterExpand(),
                            exit = motion.exitShrink(),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                            for (entry in trash) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = AppSpacing.lg, end = AppSpacing.sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(entry.name, style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            "${formatTrashTime(entry.trashedAt)}，" +
                                                formatTrashSize(entry.sizeBytes) + "，" +
                                                locationLabelOf(entry.originalPath),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                                .copy(alpha = AppAlpha.onSurfaceTertiary),
                                        )
                                    }
                                    DialogConfirmButton(
                                        text = "恢复",
                                        onClick = { restoreFromTrash(entry) },
                                    )
                                }
                            }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(end = AppSpacing.sm),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    DialogConfirmButton(
                                        text = "清空",
                                        color = errorColor,
                                        onClick = { clearingTrash = true },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Every ending reports itself in its own row, clears after a short read and takes
            // only itself out: two installs that land together are two rows, and the second
            // neither waits behind the first nor shoves it out early. The update that shows its
            // own sheet is left out here; its flow is the sheet.
            val listedOutcomes = installResults.filter {
                it !is ExtensionInstall.Result.Cancelled && it.taskId != updateOutcome?.taskId
            }
            listedOutcomes.forEach { outcome ->
                // The key is the run's own id: clearing the older row leaves the younger one
                // holding its own timer instead of the next row in line inheriting a new one.
                key(outcome.taskId) {
                    val failed = outcome is ExtensionInstall.Result.Failed
                    Spacer(modifier = Modifier.height(AppSpacing.sm))
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
                        color = MaterialTheme.colorScheme.surface,
                        shape = AppCardShape
                    ) {
                        Text(
                            when (outcome) {
                                is ExtensionInstall.Result.Done ->
                                    (if (outcome.updateFrom != null) "已更新 " else "已安装 ") + outcome.name
                                is ExtensionInstall.Result.Failed ->
                                    (if (outcome.update) "更新失败：" else "安装失败：") + outcome.message
                                else -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (failed) errorColor else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(AppSpacing.md)
                        )
                    }
                    LaunchedEffect(outcome.taskId) {
                        delay(OUTCOME_AUTO_DISMISS_MS)
                        ExtensionInstall.dismissResult(outcome.taskId)
                    }
                }
            }

            // A run heading the list sits over the rows it heads: the list's own top padding is
            // the whole gap under it, on the same tight beat as its rows. A card above the list
            // is a block of its own and keeps a small gap; with nothing above it the list keeps
            // the taller gap this page has under its heading.
            if (installTasks.isEmpty() && trash.isEmpty() && listedOutcomes.isEmpty()) {
                Spacer(modifier = Modifier.height(AppSpacing.md))
                Spacer(modifier = Modifier.height(AppSpacing.xl))
            } else if (trash.isNotEmpty() || listedOutcomes.isNotEmpty()) {
                Spacer(modifier = Modifier.height(AppSpacing.sm))
            }

            // Content area
            when {
                // The list that follows is rows, so the wait holds rows: a single ring in the
                // middle of the page says nothing about what is coming, and the page then grows
                // from one line to a full screen in one step.
                // A plugin row leads with a 22dp glyph and a two-line description, not the
                // 44dp cover of a card list.
                isLoading -> SkeletonList(
                    modifier = Modifier.fillMaxWidth(),
                    rows = 6,
                    leadingSize = AppDimens.iconInline,
                )

                extensions.isEmpty() -> {
                    // An empty list still has a first step. The button sits with the
                    // explanation instead of being the only way out in the corner.
                    Column(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Outlined.Extension,
                            contentDescription = null,
                            tint = mutedColor,
                            modifier = Modifier.size(AppDimens.iconLg)
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.md))
                        Text(
                            "未检测到已安装的插件",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.xs))
                        Text(
                            "从代码仓库地址或本地压缩包安装。",
                            style = MaterialTheme.typography.bodySmall,
                            color = mutedColor,
                            modifier = Modifier.padding(horizontal = AppSpacing.lg)
                        )
                        Spacer(modifier = Modifier.height(AppSpacing.lg))
                        SoftActionButton(
                            text = "安装插件",
                            onClick = {
                                installUrl = ""
                                installError = null
                                dialogTaskId = null
                                showInstallDialog = true
                            },
                            modifier = Modifier.widthIn(max = 200.dp)
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        // The page's own floating action is gone, but the list still ends right
                        // above the tab bar; the bottom inset keeps the last row's buttons clear.
                        contentPadding = PaddingValues(top = AppSpacing.xs, bottom = 88.dp),
                    ) {
                        items(extensions, key = { it.dirName }) { ext ->
                            ExtensionEntry(
                                ext = ext,
                                isExpanded = ext.dirName in expandedDirs,
                                // Explicit spec: the default is a 400-stiffness spring, which
                                // keeps a removed row on screen after the list has already closed
                                // the gap it left. The tier is the expand one, so a row moved by an
                                // expansion above it travels on the same beat as the block that
                                // pushed it.
                                modifier = Modifier.animateItem(
                                    placementSpec = motion.offsetSpring(motion.expand),
                                    fadeInSpec = tween(motion.quickMs, easing = motion.easingOut),
                                    fadeOutSpec = tween(motion.quickMs, easing = motion.easingOut),
                                ),
                                isChecking = checkingUpdateDir == ext.dirName,
                                accentColor = accentColor,
                                errorColor = errorColor,
                                onToggleExpand = {
                                    expandedDirs = if (ext.dirName in expandedDirs) {
                                        expandedDirs - ext.dirName
                                    } else {
                                        expandedDirs + ext.dirName
                                    }
                                },
                                onDelete = { deleteTarget = ext },
                                onCheckUpdate = {
                                    // Only this plugin being written blocks its own check: another
                                    // extension's update has nothing to do with this one.
                                    if (installTasks.any { it.name == ext.displayName }) {
                                        AppToast.show(ctx, "该插件正在更新中，请稍候…", Toast.LENGTH_SHORT)
                                    } else {
                                        checkingUpdateDir = ext.dirName
                                        scope.launch {
                                            val (latestVer, msg) = checkExtensionUpdate(ext)
                                            checkingUpdateDir = null
                                            if (latestVer != null) {
                                                updateTarget = ext
                                                updateVersion = latestVer
                                            } else {
                                                AppToast.show(ctx, msg, Toast.LENGTH_SHORT)
                                            }
                                        }
                                    }
                                },
                                onCopyUrl = {
                                    val clipboard =
                                        ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clip = ClipData.newPlainText("url", ext.githubUrl)
                                    clipboard.setPrimaryClip(clip)
                                    AppToast.show(ctx, "已复制到剪贴板", Toast.LENGTH_SHORT)
                                },
                                onToggleEnabled = { enable ->
                                    scope.launch {
                                        val ok = withContext(Dispatchers.IO) {
                                            toggleExtension(coreDir, ext.dirName, enable)
                                        }
                                        AppToast.show(
                                            ctx,
                                            when {
                                                !ok -> "操作失败：插件文件无法移动"
                                                enable -> "已启用「${ext.displayName}」，刷新页面后生效"
                                                else -> "已停用「${ext.displayName}」，刷新页面后生效"
                                            },
                                            Toast.LENGTH_SHORT
                                        )
                                        refreshExtensions()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // The install action is one floating button in every layout: the top bar no longer
        // carries a second add button, and the list pads its bottom so the button cannot cover
        // the last row.
        if (!showInstallDialog && pendingOverwriteUrl == null && extensions.isNotEmpty()) {
            FloatingActionButton(
                onClick = {
                    installUrl = ""
                    installError = null
                    dialogTaskId = null
                    showInstallDialog = true
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(AppSpacing.xl),
                containerColor = LocalAppColors.current.action,
                contentColor = LocalAppColors.current.onAction,
                shape = CircleShape
            ) { Icon(Icons.Outlined.Add, null, modifier = Modifier.size(AppDimens.iconLg)) }
        }
    }

    if (showInstallDialog) {
        AppAlertDialog(
            // While anything runs, a tap outside puts the sheet away the way the background
            // button does: the installs keep reporting, and this sheet is not the process.
            onDismissRequest = {
                if (installTasks.isEmpty()) dismissInstallDialog() else showInstallDialog = false
            },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceSecondary),
            shape = AppPanelShape,
            title = {
                Column {
                    Text(
                        "安装插件",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "已安装过的插件重新安装会覆盖",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceTertiary)
                    )
                }
            },
            text = {
                Column {
                    // The runs already going are stated at the top, above the address field:
                    // this sheet opens to start another plugin beside them, and a status line
                    // under the input read as a report on the address being typed.
                    if (installTasks.isNotEmpty()) {
                        installTasks.forEach { task ->
                            ExtensionTaskStatusRow(
                                task = task,
                                // The sheet's primary action is this run's cancel; the row keeps
                                // the status only so the dialog does not offer it twice.
                                onCancel = if (task.id == dialogTaskId) {
                                    null
                                } else {
                                    { ExtensionInstall.cancel(task.id) }
                                },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        OutlinedTextField(
                            value = installUrl,
                            onValueChange = {
                                installUrl = it
                                installError = null
                            },
                            label = { Text("插件下载地址") },
                            placeholder = { Text("代码仓库地址，或 zip 直链") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            colors = appTextFieldColors(),
                        )
                        if (installUrl.isNotEmpty()) {
                            TextButton(
                                onClick = { installUrl = ""; installError = null },
                                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                            ) {
                                Text("清空", color = mutedColor, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }

                    // The outcome belongs in the dialog too: the reader just pressed the
                    // confirm button and is looking here, not at the banner behind it.
                    // Only the run this sheet started reports inside it, and only once it has
                    // one: with no task of its own (a freshly opened sheet) every earlier
                    // ending stays on the page behind, where its banner still stands.
                    val inlineOutcome = installResults.lastOrNull {
                        it !is ExtensionInstall.Result.Cancelled &&
                            dialogTaskId != null && it.taskId == dialogTaskId
                    }
                    if (installError != null || inlineOutcome != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            installError ?: when (inlineOutcome) {
                                is ExtensionInstall.Result.Done -> "安装完成：${inlineOutcome.name}"
                                is ExtensionInstall.Result.Failed ->
                                    (if (inlineOutcome.update) "更新失败：" else "安装失败：") + inlineOutcome.message
                                else -> ""
                            },
                            color = if (inlineOutcome is ExtensionInstall.Result.Failed) errorColor else accentColor,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    // Import local zip
                    TextButton(
                        onClick = {
                            dismissInstallDialog()
                            importLauncher.launch(arrayOf("application/zip", "*/*"))
                        },
                        // The sheet's text column owns the inset; a button's own start padding
                        // pushed the icon right of the address field and warning below it.
                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = AppSpacing.xs),
                    ) {
                        Icon(Icons.Outlined.Upload, null, tint = accentColor, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("导入本地 zip（仅支持 .zip 格式）", color = accentColor, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(AppDimens.iconSm)
                        )
                        Spacer(modifier = Modifier.width(AppSpacing.sm))
                        Text(
                            "请仅安装来自可信来源的插件。第三方插件可能含有恶意代码，App 不对插件内容负责。",
                            color = mutedColor,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            },
            confirmButton = {
                // The button stands for the run this sheet started, and nothing else: while that
                // run is still going it is its cancel, and while another plugin installs beside
                // it the field still takes a new address and this button still starts it.
                val dialogTask = installTasks.firstOrNull { it.id == dialogTaskId }
                DialogConfirmButton(
                    text = dialogTask?.cancelLabel ?: "安装",
                    onClick = {
                        if (dialogTask != null) {
                            ExtensionInstall.cancel(dialogTask.id)
                        } else {
                            dialogTaskId = requestInstall(installUrl)
                        }
                    },
                    enabled = dialogTask != null || installUrl.isNotBlank(),
                    color = accentColor
                )
            },
            dismissButton = {
                // Closing the dialog while a download runs only hides the sheet: the installs
                // keep going and report by name. Blocking the sheet left cancel as the only
                // reachable control for the minutes a slow download takes.
                DialogDismissButton(
                    text = if (installTasks.isNotEmpty()) "后台安装" else "关闭",
                    onClick = {
                        if (installTasks.isNotEmpty()) {
                            showInstallDialog = false
                        } else {
                            dismissInstallDialog()
                        }
                    },
                    enabled = true
                )
            }
        )
    }

    if (pendingOverwriteUrl != null) {
        ConfirmDialog(
            title = "覆盖安装",
            message = "插件「$pendingOverwriteName」已经存在，是否覆盖安装？",
            confirmText = "覆盖",
            dismissText = "取消",
            onConfirm = {
                val url = pendingOverwriteUrl!!
                pendingOverwriteUrl = null
                pendingOverwriteName = null
                dialogTaskId = startInstall(url)
            },
            onDismiss = {
                pendingOverwriteUrl = null
                pendingOverwriteName = null
            }
        )
    }

    if (clearingTrash) {
        ConfirmDialog(
            title = "清空回收站",
            message = "回收站里的 ${trash.size} 个插件会被彻底删除，之后无法恢复。",
            confirmText = "清空",
            destructive = true,
            dismissText = "取消",
            onConfirm = { clearTrash() },
            onDismiss = { clearingTrash = false }
        )
    }

    if (deleteTarget != null) {
        ConfirmDialog(
            title = "删除插件",
            message = "移除\"${deleteTarget!!.displayName}\"后会先放进回收站，可以在这里恢复。",
            confirmText = "移除",
            dismissText = "取消",
            onConfirm = {
                val target = deleteTarget!!
                deleteTarget = null
                scope.launch {
                    val moved = withContext(Dispatchers.IO) {
                        ExtensionTrash.moveToTrash(coreDir, target.dirName)
                    }
                    refreshExtensions()
                    AppToast.show(
                        ctx,
                        if (moved.isEmpty()) {
                            "没有找到这个插件"
                        } else {
                            "已移入回收站：${target.displayName}"
                        },
                        Toast.LENGTH_SHORT,
                    )
                }
            },
            onDismiss = { deleteTarget = null }
        )
    }

    if (updateTarget != null && updateVersion != null) {
        ConfirmDialog(
            // The dialog asks whether to update; a title naming the check made the confirm
            // button read as the answer to a different question.
            title = "更新插件",
            message = "发现新版本 v$updateVersion（当前：v${updateTarget!!.version}），是否更新？",
            confirmText = "更新",
            dismissText = "取消",
            onConfirm = {
                val target = updateTarget!!
                if (installTasks.any { it.name == target.displayName }) {
                    AppToast.show(ctx, "该插件正在更新中，请稍候…", Toast.LENGTH_SHORT)
                    return@ConfirmDialog
                }
                val oldVer = target.version
                val newVer = updateVersion!!
                updateTarget = null
                updateVersion = null
                AppToast.show(ctx, "正在更新 ${target.displayName}…", Toast.LENGTH_SHORT)
                // Through ExtensionInstall rather than the page's own scope: it is the same
                // download and the same unpack as an install, and running it here meant leaving
                // the page cancelled an update without a word.
                val started = ExtensionInstall.start(
                    ctx,
                    target.githubUrl,
                    coreDir,
                    target.displayName,
                    updateFrom = oldVer,
                    updateTo = newVer,
                )
                if (started == null) {
                    AppToast.show(ctx, "该插件正在更新中，请稍候…", Toast.LENGTH_SHORT)
                }
            },
            onDismiss = {
                updateTarget = null
                updateVersion = null
            }
        )
    }

    if (updateOutcome != null) {
        AppAlertDialog(
            onDismissRequest = { ExtensionInstall.dismissResult(updateOutcome.taskId) },
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.onSurfaceSecondary),
            shape = AppPanelShape,
            title = {
                Text("更新完成", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Column {
                    Surface(shape = RoundedCornerShape(AppRadius.sm), color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("旧版本", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("v${updateOutcome.updateFrom}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("新版本", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text("v${updateOutcome.updateTo}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                DialogConfirmButton(
                    text = "确定",
                    onClick = { ExtensionInstall.dismissResult(updateOutcome.taskId) }
                )
            }
        )
    }
}


/**
 * The name a run is listed under: the repository's short name where the address names one, and
 * otherwise the archive's own file name. The whole address said nothing in a one-line status and
 * pushed the extension's name out of it.
 */
private fun extensionDisplayName(url: String): String {
    val repo = parseRepoName(url)?.substringAfter("/")
    if (repo != null) return repo
    val file = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
    return file.ifBlank { url }
}

@Composable
private fun ExtensionEntry(
    ext: ExtensionInfo,
    isExpanded: Boolean,
    isChecking: Boolean,
    accentColor: Color,
    errorColor: Color,
    modifier: Modifier = Modifier,
    onToggleExpand: () -> Unit,
    onDelete: () -> Unit,
    onCheckUpdate: () -> Unit,
    onCopyUrl: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val motion = LocalFluentMotion.current
    // No card: the rows carry their own padding and separate themselves by the gap
    // between them, so a filled block behind each entry reads as a box drawn around
    // every plugin.
    Column(modifier = modifier.fillMaxWidth()) {
        ListRow(
            icon = Icons.Outlined.Extension,
            title = ext.displayName,
            subtitle = listOf(
                ext.dirName,
                if (ext.enabled) "v${ext.version}" else "已停用",
                if (ext.location == ExtensionLocation.GLOBAL) "全局目录" else null,
            ).filterNotNull().joinToString("，"),
            onClick = onToggleExpand,
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Directory-level enable switch; takes effect on core restart.
                    AppSwitch(
                        checked = ext.enabled,
                        onCheckedChange = onToggleEnabled,
                        modifier = Modifier.scale(0.85f)
                    )
                    Spacer(modifier = Modifier.width(AppSpacing.xs))
                    ExpandChevron(
                        expanded = isExpanded,
                        contentDescription = if (isExpanded) "收起" else "展开",
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = AppAlpha.disabled),
                        modifier = Modifier.size(AppDimens.iconMd)
                    )
                    Spacer(modifier = Modifier.width(AppSpacing.xs))
                    IconButton(onClick = onDelete) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = "删除",
                            tint = errorColor,
                            modifier = Modifier.size(AppDimens.iconMd)
                        )
                    }
                }
            }
        )

        // Expandable detail section
        AnimatedVisibility(
            visible = isExpanded,
            enter = motion.enterExpand(),
            exit = motion.exitShrink()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        // Lines up under the row's title: leading inset + glyph + gap.
                        start = AppSpacing.lg + AppDimens.iconMd + AppSpacing.md,
                        end = AppSpacing.page,
                        bottom = AppSpacing.md
                    )
            ) {
                // Description
                if (ext.description.isNotBlank()) {
                    Text(
                        ext.description,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = AppAlpha.onSurfaceSecondary),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // Update check row — only meaningful while the plugin is enabled.
                if (ext.enabled) {
                    ExtensionActionRow(
                        label = "检查更新",
                        isBusy = isChecking,
                        busyIndicator = {
                            InlineLoading(size = 16, color = accentColor)
                        },
                        icon = Icons.Outlined.Refresh,
                        buttonText = "检查",
                        onClick = onCheckUpdate
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                // Install URL row
                ExtensionActionRow(
                    label = "安装地址",
                    icon = Icons.Outlined.ContentCopy,
                    buttonText = "复制",
                    enabled = ext.githubUrl.isNotBlank(),
                    onClick = onCopyUrl
                )

                if (ext.githubUrl.isNotBlank()) {
                    Text(
                        ext.githubUrl,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = AppAlpha.onSurfaceTertiary),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }
            }
        }
    }
}

// Reusable action row for expanded extension detail

@Composable
private fun ExtensionActionRow(
    label: String,
    icon: ImageVector,
    buttonText: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    isBusy: Boolean = false,
    busyIndicator: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = AppAlpha.onSurfaceSecondary),
            style = MaterialTheme.typography.bodySmall
        )
        if (isBusy && busyIndicator != null) {
            busyIndicator()
        } else {
            TextButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.height(AppDimens.controlHeightCompact),
                contentPadding = PaddingValues(horizontal = AppSpacing.md),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = buttonText,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(buttonText, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
