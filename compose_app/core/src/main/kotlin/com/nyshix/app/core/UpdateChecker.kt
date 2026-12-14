package com.nyshix.app.core

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Reads the latest GitHub release and compares it with the running version.
 *
 * The check uses the public releases API, so it needs no key and no login.
 * The call blocks: run it from an IO coroutine.
 */
object UpdateChecker {
    /** Repository that holds the releases. */
    const val REPO = "sangdzai2012-bot/Nyshix"

    private const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"

    data class Release(
        /** Tag without the leading `v`, for example `1.1`. */
        val version: String,
        /** Download link of the APK asset, or blank when the release has none. */
        val apkUrl: String,
        /** Release page in the browser. */
        val pageUrl: String,
    )

    /** Latest release, or null when the network or the reply fails. */
    fun latest(): Release? = try {
        val connection = (URL(LATEST_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Nyshix")
        }
        val body = try {
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val json = JSONObject(body)
        val assets = json.optJSONArray("assets")
        val apk = (0 until (assets?.length() ?: 0))
            .mapNotNull { assets?.optJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
        Release(
            version = json.optString("tag_name").removePrefix("v"),
            apkUrl = apk?.optString("browser_download_url").orEmpty(),
            pageUrl = json.optString("html_url"),
        )
    } catch (_: Throwable) {
        null
    }

    /** True when [candidate] is newer than [current], for example `1.2` over `1.1`. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val left = a.getOrElse(i) { 0 }
            val right = b.getOrElse(i) { 0 }
            if (left != right) return left > right
        }
        return false
    }

    private fun parts(version: String): List<Int> =
        version.trim().removePrefix("v").substringBefore('-').substringBefore('+')
            .split('.')
            .map { it.toIntOrNull() ?: 0 }
}
