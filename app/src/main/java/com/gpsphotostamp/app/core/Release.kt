package com.gpsphotostamp.app.core

import org.json.JSONObject
import java.net.URI

/** A published version of the app. [apk] is null when the release has nothing this app would install. */
data class Release(val version: String, val notes: String, val pageUrl: String, val apk: Apk?) {

    data class Apk(val url: String, val size: Long, val sha256: String)

    companion object {
        private const val REPO = "Aurobindoji/gps-photo-stamp"
        const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
        const val PAGE_URL = "https://github.com/$REPO/releases"
        private const val DOWNLOAD_PREFIX = "https://github.com/$REPO/releases/download/"
        private const val MAX_APK_BYTES = 40L * 1024 * 1024
        private val SHA256 = Regex("sha256:([0-9a-f]{64})")

        /**
         * Reads GitHub's answer. The APK is only offered with its SHA-256 sum, a believable size and
         * an address in this repository; otherwise the user is sent to the release page instead.
         */
        fun parse(json: String): Release? {
            val root = JSONObject(json)
            val version = root.optString("tag_name").trim().removePrefix("v").removePrefix("V")
            if (version.isEmpty() || !version[0].isDigit()) return null
            val page = root.optString("html_url").takeIf { it.startsWith("$PAGE_URL/") } ?: PAGE_URL
            val assets = root.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0)).firstNotNullOfOrNull { i ->
                val asset = assets?.optJSONObject(i) ?: return@firstNotNullOfOrNull null
                val url = asset.optString("browser_download_url")
                val size = asset.optLong("size")
                val sum = SHA256.matchEntire(asset.optString("digest").lowercase())?.groupValues?.get(1)
                if (url.startsWith(DOWNLOAD_PREFIX) && url.endsWith(".apk", ignoreCase = true) &&
                    size in 1..MAX_APK_BYTES && sum != null
                ) Apk(url, size, sum) else null
            }
            return Release(version, root.optString("body").trim().take(4000), page, apk)
        }

        /** GitHub hands downloads over to its own file servers; no other host may be followed. */
        fun mayDownloadFrom(url: String): Boolean {
            val uri = runCatching { URI(url) }.getOrNull() ?: return false
            val host = uri.host?.lowercase() ?: return false
            return uri.scheme == "https" && uri.userInfo == null && uri.port == -1 &&
                (host == "github.com" || host.endsWith(".githubusercontent.com"))
        }

        /** Greater than 0 when [a] is newer than [b]. */
        fun compareVersions(a: String, b: String): Int {
            val x = numbers(a)
            val y = numbers(b)
            for (i in 0 until maxOf(x.size, y.size)) {
                val order = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
                if (order != 0) return order
            }
            return 0
        }

        private fun numbers(version: String): List<Int> =
            version.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
                .split('.').map { it.toIntOrNull() ?: 0 }
    }
}
