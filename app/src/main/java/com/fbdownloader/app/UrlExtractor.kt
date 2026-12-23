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
        "vt.tiktok.com"
    )

    fun extractSupportedUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val match = urlRegex.find(raw)?.value?.trimEnd('.', ',', ')', ']', '"', '\'') ?: return null
        val host = match.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
        val isSupported = allowedHosts.any { host == it || host.endsWith(".$it") }
        return if (isSupported) match else null
    }
}
