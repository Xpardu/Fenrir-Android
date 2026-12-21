package com.phoneuse.service

import java.net.URLDecoder
import java.util.Locale

/**
 * What open_uri may start. The model writes the URI, and a page or message can plant one: an `intent:` URI could
 * name one of our non-exported activities (started from the accessibility service, our own uid, it would run),
 * or carry `FLAG_GRANT_*` launch flags with our attachment provider's content URI to hand another app our files.
 * So our own package, our providers' URIs, local `file:`/`javascript:` URIs, and every launch flag but [launchFlags]
 * are refused or dropped.
 */
object OpenUriPolicy {
    /** Null when [uri] may be opened, else why not. [ownPackage] is our application id. */
    fun refusal(uri: String, ownPackage: String): String? {
        val trimmed = uri.trim()
        val decoded = decodeSafe(trimmed)
        val lower = decoded.lowercase(Locale.ROOT)
        val pkg = ownPackage.lowercase(Locale.ROOT)

        if (lower.startsWith("file:")) return "local file URIs cannot be opened"
        if (lower.startsWith("javascript:")) return "javascript URIs cannot be opened"
        if (targetsOwnContentProvider(lower, pkg)) return "this app's own files cannot be opened"

        if (!lower.startsWith("intent:")) return null
        val extras = lower.substringAfter("#intent;", "").split(';')
        for (part in extras) {
            val cleaned = part.trim()
            val target = when {
                cleaned.startsWith("component=") -> cleaned.removePrefix("component=").substringBefore('/')
                cleaned.startsWith("package=") -> cleaned.removePrefix("package=")
                else -> continue
            }
            if (target == pkg) return "this app's own screens cannot be opened"
        }
        return null
    }

    /** Matches `content://<pkg>` or `content://<pkg>.*` with strict authority boundary. */
    private fun targetsOwnContentProvider(lowerUri: String, ownPackage: String): Boolean {
        var from = 0
        val marker = "content://"
        while (true) {
            val idx = lowerUri.indexOf(marker, from)
            if (idx < 0) return false
            val afterScheme = idx + marker.length
            val rest = lowerUri.substring(afterScheme)
            val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
                .substringBefore(';').substringAfterLast('@')
            if (authority == ownPackage || authority.startsWith("$ownPackage.")) return true
            from = afterScheme
        }
    }

    /** Best-effort percent-decoding without failing on malformed escapes or turning `+` into spaces in paths. */
    private fun decodeSafe(value: String): String {
        if ('%' !in value) return value
        return try {
            URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
        } catch (_: IllegalArgumentException) {
            value
        }
    }

    /**
     * The launch flags for an intent with [action]. A Settings page also clears the Settings task: with NEW_TASK
     * alone, Android only brings an already open Settings back to whatever page it was on, and the page asked for
     * never shows. Other apps keep their task (a map or a browser takes the new link itself).
     */
    fun launchFlags(action: String?): Int =
        if (action?.startsWith("android.settings.") == true) NEW_TASK or CLEAR_TASK else NEW_TASK

    /** Intent.FLAG_ACTIVITY_NEW_TASK and FLAG_ACTIVITY_CLEAR_TASK, spelled out so this stays plain Kotlin. */
    const val NEW_TASK = 0x10000000
    const val CLEAR_TASK = 0x00008000
}
