package com.fbdownloader.app

object UrlExtractor {
    private val urlRegex = Regex("""https?://\S+""")
    private val allowedHosts = listOf(
        "facebook.com",
        "fb.watch",
        "fb.com",
        "fb.gg",
        "instagram.com",
        "instagr.am",
        "tiktok.com",
        "vm.tiktok.com",
        "vt.tiktok.com",
        "youtube.com",
        "youtu.be"
    )

    fun extractSupportedUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val match = urlRegex.find(raw)?.value?.trimEnd('.', ',', ')', ']', '"', '\'') ?: return null
        val host = extractHost(match)
        val isSupported = allowedHosts.any { host == it || host.endsWith(".$it") }
        return if (isSupported) match else null
    }

    fun isYouTubeUrl(url: String): Boolean {
        val host = extractHost(url)
        return host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")
    }

    fun hasPlaylistParam(url: String): Boolean {
        val query = url.substringAfter('?', "")
        if (query.isEmpty()) return false
        return query.split('&').any { param ->
            param.startsWith("list=") && param.substringAfter("list=").isNotBlank()
        }
    }

    fun isPurePlaylistUrl(url: String): Boolean {
        val path = url.substringAfter("://").substringAfter('/', "").substringBefore('?').lowercase()
        return isYouTubeUrl(url) && path.startsWith("playlist") && hasPlaylistParam(url)
    }

    fun hasVideoAndPlaylist(url: String): Boolean {
        return isYouTubeUrl(url) && hasPlaylistParam(url) && !isPurePlaylistUrl(url)
    }

    private fun extractHost(url: String): String {
        return url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
    }
}
