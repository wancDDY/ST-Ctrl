package com.tavern.app.update

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AppUpdateChecker {

    data class AppRelease(
        val version: String,
        val downloadUrl: String,
        val directDownloadUrl: String,
        val changelog: String
    )

    // Cached version list
    private var cachedReleases: List<AppRelease>? = null

    suspend fun listAllVersions(
        context: android.content.Context? = null,
        force: Boolean = false,
    ): Result<List<AppRelease>> =
        withContext(Dispatchers.IO) {
            runCatching {
                try {
                    parseFromApi(ReleaseFeedClient.apiJson(force))
                } catch (e: ReleaseFeedClient.RateLimited) {
                    // The core list and this list share the same feed; what was parsed before
                    // still describes the releases, so a spent quota only costs freshness.
                    cachedReleases ?: throw e
                } catch (_: Exception) {
                    parseFromAtom(ReleaseFeedClient.atomXml(force))
                }
            }.onSuccess { releases ->
                context?.let { ReleaseNotesCache.remember(it, releases) }
            }
        }

    fun getCachedReleases(): List<AppRelease>? = cachedReleases

    suspend fun check(context: android.content.Context? = null, force: Boolean = false): Result<AppRelease> {
        return listAllVersions(context, force).map {
            it.maxWithOrNull { left, right ->
                VersionComparator.compare(left.version, right.version)
            } ?: throw Exception("未找到应用发布版本")
        }
    }

    suspend fun refreshReleases(context: android.content.Context? = null): Result<List<AppRelease>> {
        cachedReleases = null
        return listAllVersions(context, force = true)
    }

    // GitHub API (primary)
    private fun parseFromApi(json: String): List<AppRelease> {
        val arr = org.json.JSONArray(json)
        val list = mutableListOf<AppRelease>()
        for (i in 0 until arr.length()) {
            val rel = arr.getJSONObject(i)
            val tag = rel.optString("tag_name", "").trim()
            if (tag.isEmpty() || tag.startsWith("st-", ignoreCase = true)) continue
            // A pre-release is not something to push at users who never opted in.
            if (rel.optBoolean("prerelease", false)) continue
            val version = tag.trimStart('v', 'V', ' ')
            val changelog = cleanChangelog(rel.optString("body", ""))
            val downloadUrl = "https://github.com/wancDDY/ST-Ctrl/releases/tag/$tag"

            // Pick the asset matching this install's ABI family.
            var directUrl = ""
            val abiName = preferredAbiName()
            val assets = rel.optJSONArray("assets")
            if (assets != null && abiName != null) {
                for (j in 0 until assets.length()) {
                    val a = assets.getJSONObject(j)
                    val name = a.optString("name", "")
                    if (name.contains(abiName, ignoreCase = true)) {
                        directUrl = a.optString("browser_download_url", "")
                        break
                    }
                }
            }
            // No matching asset — point at the release page so the user can
            // still get the APK manually.
            if (directUrl.isEmpty()) directUrl = downloadUrl

            list += AppRelease(
                version = version,
                downloadUrl = downloadUrl,
                directDownloadUrl = directUrl,
                changelog = changelog
            )
        }
        if (list.isEmpty()) throw Exception("未找到发布版本")
        list.sortWith { left, right ->
            VersionComparator.compare(right.version, left.version)
        }
        cachedReleases = list
        return list
    }

    // Atom feed (fallback)
    private fun parseFromAtom(body: String): List<AppRelease> {
        val entryRegex = Regex("<entry>.*?</entry>", RegexOption.DOT_MATCHES_ALL)
        val releases = entryRegex.findAll(body).mapNotNull { match ->
            val entry = match.value
            val title = Regex("<title>(.*?)</title>").find(entry)?.groupValues?.get(1)?.trim()
                ?: return@mapNotNull null
            // Only v-tags (app releases), not st-tags
            if (title.startsWith("st-", ignoreCase = true)) return@mapNotNull null
            val version = title.trimStart('v', 'V', ' ')
            val content = Regex("<content[^>]*>(.*?)</content>", RegexOption.DOT_MATCHES_ALL)
                .find(entry)?.groupValues?.get(1)?.trim() ?: ""
            val changelog = cleanChangelog(content)
            val downloadUrl = "https://github.com/wancDDY/ST-Ctrl/releases/tag/$title"
            val abiName = preferredAbiName()
            // Best-effort guess; the API path is preferred for the real name.
            val directUrl = if (abiName == null) {
                downloadUrl
            } else {
                "https://github.com/wancDDY/ST-Ctrl/releases/download/$title/ST-Ctrl-$title-$abiName.apk"
            }
            AppRelease(version = version, downloadUrl = downloadUrl,
                directDownloadUrl = directUrl, changelog = changelog)
        }.toList()
        if (releases.isEmpty()) throw Exception("未找到发布版本")
        val sorted = releases.sortedWith { left, right ->
            VersionComparator.compare(right.version, left.version)
        }
        cachedReleases = sorted
        return sorted
    }

    private fun preferredAbiName(): String? {
        val supported = Build.SUPPORTED_ABIS
        return when {
            supported.any { it == "arm64-v8a" } -> "arm64"
            supported.any { it == "armeabi-v7a" || it == "armeabi" } -> "arm32"
            else -> null
        }
    }

    private fun cleanChangelog(raw: String): String {
        // Decode before stripping. The release body arrives with its markup
        // escaped, so a strip that runs first finds no tags, and the entities then
        // decode into literal tags that the reader ends up seeing. Block ends turn
        // into newlines first so paragraphs do not run together.
        return decodeHtmlEntities(raw)
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</p\\s*>"), "\n\n")
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun decodeHtmlEntities(raw: String): String {
        // &amp; decodes last: decoding it first would turn "&amp;lt;" into a tag.
        return raw
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&#x27;", "'")
            .replace("&apos;", "'")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
    }
}
