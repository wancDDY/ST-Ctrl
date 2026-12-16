package com.tavern.app.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * One copy of the release feed for both lists.
 *
 * The app list and the core list are two views of one repository feed. Fetching it per viewer
 * and per check spends the unauthenticated quota (60 requests an hour per address) on answers
 * that are identical, and a spent quota turns a working check into a refusal.
 *
 * Both bodies are kept for a few minutes; an explicit refresh ignores the cache.
 */
object ReleaseFeedClient {
    private const val API_URL =
        "https://api.github.com/repos/wancDDY/ST-Ctrl/releases?per_page=20"
    private const val ATOM_URL =
        "https://github.com/wancDDY/ST-Ctrl/releases.atom"

    // Short enough that a release published while the reader waits still shows up on the next
    // manual check, long enough that moving around the page does not spend the hourly quota.
    private const val TTL_MS = 5 * 60 * 1000L

    private var apiBody: String? = null
    private var apiAt = 0L
    private var atomBody: String? = null
    private var atomAt = 0L

    /** When the feed last came back from the network, for the page's "checked at" line. */
    @Volatile
    var lastFetchedAt: Long = 0L
        private set

    /** The API refused this address: retrying now only spends another failed request. */
    @Volatile
    var rateLimitedUntil: Long = 0L
        private set

    class RateLimited(message: String) : Exception(message)

    suspend fun apiJson(force: Boolean = false): String = withContext(Dispatchers.IO) {
        val fresh = apiBody
        if (!force && fresh != null && System.currentTimeMillis() - apiAt < TTL_MS) return@withContext fresh
        if (System.currentTimeMillis() < rateLimitedUntil) {
            fresh?.let { return@withContext it }
            throw RateLimited("查询次数已用完")
        }
        val body = httpGet(API_URL, "application/vnd.github+json")
        apiBody = body
        apiAt = System.currentTimeMillis()
        lastFetchedAt = apiAt
        rateLimitedUntil = 0L
        body
    }

    suspend fun atomXml(force: Boolean = false): String = withContext(Dispatchers.IO) {
        val fresh = atomBody
        if (!force && fresh != null && System.currentTimeMillis() - atomAt < TTL_MS) return@withContext fresh
        val body = httpGet(ATOM_URL, "application/atom+xml")
        atomBody = body
        atomAt = System.currentTimeMillis()
        lastFetchedAt = atomAt
        body
    }

    fun forget() {
        apiBody = null
        atomBody = null
        apiAt = 0L
        atomAt = 0L
    }

    private fun httpGet(url: String, accept: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", accept)
        conn.setRequestProperty("User-Agent", "ST-Ctrl/1.0")
        conn.connectTimeout = 15_000
        conn.readTimeout = 15_000
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_FORBIDDEN || code == 429) {
                // GitHub reports the reset time; without it the only honest advice is "later".
                val reset = conn.headerField("X-RateLimit-Reset")?.toLongOrNull()
                rateLimitedUntil = (reset?.times(1000)) ?: (System.currentTimeMillis() + 15 * 60 * 1000)
                throw RateLimited("查询次数已用完")
            }
            if (code != HttpURLConnection.HTTP_OK) throw Exception("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun HttpURLConnection.headerField(name: String): String? =
        try {
            getHeaderField(name)
        } catch (_: Exception) {
            null
        }
}
