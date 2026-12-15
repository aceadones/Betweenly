package com.nextlayer.betweenly

import org.json.JSONObject
import java.net.URI

/** Which short-video service a shared link comes from. */
enum class ReelKind { Instagram, TikTok }

/**
 * Spots Instagram reels and TikTok videos from the link alone, on both phones, so nothing extra is
 * sent over the wire: a shared reel is an ordinary `link` message.
 *
 * DATA-FLOW: none. Pure text checks.
 */
object Reels {
    /** The service of [url] when it is an Instagram reel or post or a TikTok link, else null. */
    fun kindOf(url: String): ReelKind? {
        val uri = try {
            URI(url.trim())
        } catch (_: Exception) {
            return null
        }
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = (uri.host ?: return null).lowercase()
        val path = (uri.path ?: "").lowercase()
        return when {
            host == "instagr.am" -> ReelKind.Instagram
            host == "instagram.com" || host.endsWith(".instagram.com") ->
                if (path.startsWith("/reel/") || path.startsWith("/reels/") || path.startsWith("/p/") || path.startsWith("/tv/") ||
                    Regex("^/[^/]+/(reel|p)/.*").matches(path)
                ) ReelKind.Instagram else null
            host == "tiktok.com" || host.endsWith(".tiktok.com") -> ReelKind.TikTok
            else -> null
        }
    }

    /** True for a stored or received `link` message that points at a reel. */
    fun isReel(json: JSONObject): Boolean =
        json.optString("t") == "link" && kindOf(json.optString("url")) != null

    fun kindOf(json: JSONObject): ReelKind? =
        if (json.optString("t") == "link") kindOf(json.optString("url")) else null

    /**
     * The link without its tracking query (share ids, device ids). The page is the same; the
     * extra parameters only say who shared it from which phone.
     */
    fun clean(url: String): String {
        if (kindOf(url) == null) return url
        val cut = url.indexOf('?')
        val noQuery = if (cut >= 0) url.substring(0, cut) else url
        return noQuery.substringBefore('#')
    }

    /**
     * True for a short video: any TikTok, or an Instagram reel. Those cards show only the cover and the
     * account name. An Instagram post (a photo) also shows its caption under the picture.
     */
    fun isShortVideo(url: String): Boolean {
        val kind = kindOf(url) ?: return false
        if (kind == ReelKind.TikTok) return true
        val path = try { URI(url.trim()).path.orEmpty().lowercase() } catch (_: Exception) { return true }
        return path.startsWith("/reel/") || path.startsWith("/reels/") || Regex("^/[^/]+/reel/.*").matches(path) || path.startsWith("/tv/")
    }

    /** The account name in the address when there is one (TikTok `/@name/`, Instagram `/name/reel/`), else "". */
    fun handleOf(url: String): String {
        val path = try { URI(url.trim()).path.orEmpty() } catch (_: Exception) { return "" }
        Regex("^/@([^/]+)/").find(path)?.let { return it.groupValues[1] }
        Regex("^/([^/]+)/(reel|p)/").find(path)?.let { return it.groupValues[1] }
        return ""
    }
}
