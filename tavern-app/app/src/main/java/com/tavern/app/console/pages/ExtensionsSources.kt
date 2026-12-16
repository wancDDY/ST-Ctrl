package com.tavern.app.console.pages

import com.tavern.app.console.ExtensionLocation
import com.tavern.app.util.FormatUtils
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

// Reading the extension folders: where an install came from, what its manifest says, and how two version strings compare.

internal fun formatTrashTime(at: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(at))

internal fun formatTrashSize(bytes: Long): String = FormatUtils.fileSize(bytes)

/** One plugin can leave two directories behind; the row says which one this copy came from. */
internal fun locationLabelOf(originalPath: String): String = when {
    originalPath.contains("/third-party/_disabled/") -> "全局目录，已停用"
    originalPath.contains("/third-party/") -> "全局目录"
    originalPath.contains("/_disabled/") -> "用户目录，已停用"
    else -> "用户目录"
}

internal fun parseRepoName(url: String): String? {
    val regex = Regex("github\\.com/([^/]+)/([^/]+?)(?:\\.git)?(?:/|\$)")
    val match = regex.find(url)
    return match?.let { "${it.groupValues[1]}/${it.groupValues[2]}" }
}

internal fun hostOf(url: String): String? = try {
    URL(url).host?.lowercase()
} catch (_: Exception) {
    null
}

/** Path of a repository page without the trailing `.git`, for hosts other than GitHub. */
internal fun repoPathOf(url: String): String? = try {
    URL(url).path.trim('/').removeSuffix(".git")
        .takeIf { it.isNotBlank() && it.contains('/') }
} catch (_: Exception) {
    null
}

internal fun gitLabRepoPath(url: String): String? =
    repoPathOf(url)?.takeIf {
        hostOf(url)?.contains("gitlab") == true &&
            !it.contains("/-/") &&
            !it.endsWith(".zip", ignoreCase = true)
    }

internal fun giteeRepoPath(url: String): String? =
    // Gitee keeps project paths to owner/repo; anything deeper is a file or archive page.
    repoPathOf(url)?.takeIf {
        hostOf(url) == "gitee.com" &&
            it.split('/').size == 2 &&
            !it.endsWith(".zip", ignoreCase = true)
    }

/**
 * The folder an install named [name] writes under the global third-party root, or null when
 * [name] is not a single ordinary path segment (empty, `.`, `..`, or containing a separator).
 */
internal fun extensionDirFor(coreDir: File, name: String): File? {
    if (name.isEmpty() || name == "." || name == "..") return null
    if (name.any { it == '/' || it == '\\' || it == '\u0000' }) return null
    return try {
        val base = File(coreDir, "public/scripts/extensions/third-party").canonicalFile
        val dir = File(base, name)
        if (dir.canonicalFile.parentFile == base) dir else null
    } catch (_: Exception) {
        null
    }
}

/** Both GitLab and Gitee answer a project lookup with a `default_branch` field. */
internal fun fetchDefaultBranch(apiUrl: String): String? = try {
    val conn = URL(apiUrl).openConnection() as HttpURLConnection
    conn.setRequestProperty("User-Agent", "TavernApp")
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    val body = conn.inputStream.bufferedReader().use { it.readText() }
    conn.disconnect()
    JSONObject(body).optString("default_branch", "").ifBlank { null }
} catch (_: Exception) {
    null
}

internal fun encodedBranch(branch: String): String =
    URLEncoder.encode(branch, "UTF-8").replace("+", "%20")

internal fun fetchGithubTag(repoName: String): String? {
    val atomUrl = "https://github.com/$repoName/releases.atom"
    val conn = URL(atomUrl).openConnection() as HttpURLConnection
    conn.setRequestProperty("User-Agent", "TavernApp")
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    val body = conn.inputStream.bufferedReader().use { it.readText() }
    conn.disconnect()
    return Regex("""<entry>.*?<title>(.*?)</title>""", RegexOption.DOT_MATCHES_ALL)
        .find(body)?.groupValues?.get(1)?.trim()
}

internal fun fetchGitLabTag(host: String, path: String): String? {
    val project = URLEncoder.encode(path, "UTF-8")
    val conn = URL("https://$host/api/v4/projects/$project/releases?per_page=1")
        .openConnection() as HttpURLConnection
    conn.setRequestProperty("User-Agent", "TavernApp")
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    val body = conn.inputStream.bufferedReader().use { it.readText() }
    conn.disconnect()
    val releases = JSONArray(body)
    if (releases.length() == 0) return null
    return releases.getJSONObject(0).optString("tag_name", "").ifBlank { null }
}

internal fun fetchGiteeTag(path: String): String? {
    val conn = URL("https://gitee.com/api/v5/repos/$path/releases/latest")
        .openConnection() as HttpURLConnection
    conn.setRequestProperty("User-Agent", "TavernApp")
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    val body = conn.inputStream.bufferedReader().use { it.readText() }
    conn.disconnect()
    return JSONObject(body).optString("tag_name", "").ifBlank { null }
}

internal fun compareVersion(v1: String, v2: String): Int {
    val clean1 = v1.trimStart('v', 'V').split("-").first()
    val clean2 = v2.trimStart('v', 'V').split("-").first()
    val parts1 = clean1.split(".").map { it.toIntOrNull() ?: 0 }
    val parts2 = clean2.split(".").map { it.toIntOrNull() ?: 0 }
    val maxLen = maxOf(parts1.size, parts2.size)
    for (i in 0 until maxLen) {
        val p1 = parts1.getOrElse(i) { 0 }
        val p2 = parts2.getOrElse(i) { 0 }
        if (p1 < p2) return -1
        if (p1 > p2) return 1
    }
    return 0
}

internal fun detectExtensionSource(dir: File): String {
    // 1. Try package.json repository field
    val pkgFile = File(dir, "package.json")
    if (pkgFile.exists()) {
        try {
            val pkg = JSONObject(pkgFile.readText())
            val repo = pkg.optJSONObject("repository")?.optString("url", "") ?: ""
            if (repo.isNotBlank()) return repo
            val homepage = pkg.optString("homepage", "")
            if (homepage.isNotBlank()) return homepage
        } catch (_: Exception) {}
    }
    // 2. Try .git/config for remote origin
    val gitConfig = File(dir, ".git/config")
    if (gitConfig.exists()) {
        try {
            val lines = gitConfig.readLines()
            var inRemote = false
            for (line in lines) {
                if (line.trim() == "[remote \"origin\"]") { inRemote = true; continue }
                if (inRemote && line.trim().startsWith("url = ")) {
                    val url = line.substringAfter("url = ").trim()
                    if (url.isNotBlank()) return url
                }
                if (inRemote && line.trim().startsWith("[")) break
            }
        } catch (_: Exception) {}
    }
    // 3. Try README for GitHub URL
    val readme = dir.listFiles()?.find { it.name.equals("README.md", ignoreCase = true) }
    if (readme != null) {
        try {
            val text = readme.readText()
            val match = Regex("github\\.com/[\\w.-]+/[\\w.-]+").find(text)
            if (match != null) return "https://${match.value}"
        } catch (_: Exception) {}
    }
    return ""
}

internal fun parseExtension(
    dir: File,
    enabled: Boolean,
    location: ExtensionLocation = ExtensionLocation.GLOBAL,
): ExtensionInfo? {
    val manifestFile = File(dir, "manifest.json")
    if (!manifestFile.isFile) return null
    return try {
        val json = JSONObject(manifestFile.readText())
        var url = json.optString("github_url",
            json.optString("repository", json.optString("homePage", "")))
        if (url.isBlank()) url = detectExtensionSource(dir)
        ExtensionInfo(
            dirName = dir.name,
            displayName = json.optString("display_name", dir.name),
            description = json.optString("description", ""),
            version = json.optString("version", "0.0.0"),
            githubUrl = url,
            enabled = enabled,
            location = location
        )
    } catch (_: Exception) {
        null
    }
}

internal fun loadExtensions(coreDir: File): List<ExtensionInfo> {
    val found = mutableListOf<ExtensionInfo>()
    for ((root, location) in listOf(
        File(coreDir, "data/default-user/extensions") to ExtensionLocation.USER,
        File(coreDir, "public/scripts/extensions/third-party") to ExtensionLocation.GLOBAL,
    )) {
        if (!root.isDirectory) continue
        found += root.listFiles()
            ?.filter { it.isDirectory && it.name != DISABLED_EXT_DIR }
            ?.mapNotNull { parseExtension(it, true, location) }
            ?: emptyList()
        val disabledDir = File(root, DISABLED_EXT_DIR)
        if (disabledDir.isDirectory) {
            found += disabledDir.listFiles()
                ?.filter { it.isDirectory }
                ?.mapNotNull { parseExtension(it, false, location) }
                ?: emptyList()
        }
    }

    // Two roots can hold the same plugin. The user directory supplies the row's details, but the
    // switch only reads as "off" when every copy is off: with one copy still in place the plugin
    // is still loaded, and reporting it as stopped is the "it is off but still running" report.
    return found
        .groupBy { it.dirName }
        .map { (_, rows) ->
            val row = rows.firstOrNull { it.location == ExtensionLocation.USER } ?: rows.first()
            row.copy(enabled = rows.any { it.enabled })
        }
        .sortedBy { it.displayName.lowercase() }
}

/**
 * Enables or disables a plugin by moving its directory between the extension root and a
 * `_disabled` subdirectory. The core lists the root's direct children on every request, so the
 * change is in effect the next time the page loads; the tavern's own settings are untouched,
 * which is what makes the switch survive a settings save.
 *
 * Every root the plugin lives in is moved: a name present in both is loaded from whichever copy
 * is still in place, so moving only the user directory left the global copy running and the row
 * read as disabled while the plugin loaded anyway.
 */
internal fun toggleExtension(coreDir: File, dirName: String, enable: Boolean): Boolean {
    var moved = false
    for (root in listOf(
        File(coreDir, "data/default-user/extensions"),
        File(coreDir, "public/scripts/extensions/third-party"),
    )) {
        val disabledDir = File(root, DISABLED_EXT_DIR)
        val src = if (enable) File(disabledDir, dirName) else File(root, dirName)
        val dst = if (enable) File(root, dirName) else File(disabledDir, dirName)
        if (!src.isDirectory || dst.exists()) continue
        if (!enable && !disabledDir.exists() && !disabledDir.mkdirs()) continue
        if (src.renameTo(dst)) moved = true
    }
    return moved
}
