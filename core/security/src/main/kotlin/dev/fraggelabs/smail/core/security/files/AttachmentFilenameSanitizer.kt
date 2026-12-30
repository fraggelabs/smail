package dev.fraggelabs.smail.core.security.files

import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Sanitizes untrusted email attachment filenames against path traversal, Unicode RLO spoofing,
 * control characters, and unsafe extensions.
 */
object AttachmentFilenameSanitizer {

    private const val MAX_FILENAME_LENGTH = 128
    private const val FALLBACK_NAME = "attachment"

    // Bidirectional override & isolate code points used in filename spoofing (e.g. U+202E RLO)
    private val BIDI_CONTROL_CHARS = setOf(
        '\u200E', '\u200F',
        '\u202A', '\u202B', '\u202C', '\u202D', '\u202E',
        '\u2066', '\u2067', '\u2068', '\u2069',
        '\u061C',
    )

    private val DANGEROUS_EXTENSIONS = setOf(
        "apk", "apks", "xapk", "aab", "dex", "jar",
        "html", "htm", "xhtml", "mht", "mhtml", "svg",
        "js", "mjs", "cjs", "sh", "bash", "bat", "cmd",
        "exe", "msi", "scr", "com", "vbs", "ps1", "hta",
    )

    /**
     * Produces a safe, displayable basename guaranteed free of path separators, `..` traversal,
     * leading dots, control chars, and bidirectional override characters.
     */
    fun sanitize(rawFilename: String?): String {
        if (rawFilename.isNullOrBlank()) return FALLBACK_NAME

        // Extract only the terminal segment after any POSIX or Windows path separator.
        val lastSegment = rawFilename
            .replace('\\', '/')
            .substringAfterLast('/')

        val stripped = buildString(lastSegment.length) {
            for (ch in lastSegment) {
                when {
                    ch in BIDI_CONTROL_CHARS -> Unit
                    ch.code < 0x20 || ch.code == 0x7F -> Unit
                    ch in listOf('/', '\\', ':', '*', '?', '"', '<', '>', '|') -> append('_')
                    else -> append(ch)
                }
            }
        }
            .replace(Regex("\\.{2,}"), ".")
            .trim()
            .trimStart('.')
            .trimEnd('.', ' ')

        if (stripped.isBlank()) return FALLBACK_NAME

        return if (stripped.length <= MAX_FILENAME_LENGTH) {
            stripped
        } else {
            truncatePreservingExtension(stripped)
        }
    }

    /**
     * Returns true if the sanitized filename has an executable or active-web extension that
     * warrants an explicit warning before handing off to an external Android viewer.
     */
    fun isPotentiallyDangerousExtension(filename: String): Boolean {
        val safe = sanitize(filename)
        val ext = safe.substringAfterLast('.', missingDelimiterValue = "").lowercase(Locale.ROOT)
        return ext.isNotEmpty() && ext in DANGEROUS_EXTENSIONS
    }

    private fun truncatePreservingExtension(name: String): String {
        val dotIndex = name.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex >= name.length - 1) {
            return name.take(MAX_FILENAME_LENGTH)
        }
        val ext = name.substring(dotIndex)
        if (ext.length > 16) {
            return name.take(MAX_FILENAME_LENGTH)
        }
        val baseMax = (MAX_FILENAME_LENGTH - ext.length).coerceAtLeast(1)
        return name.substring(0, dotIndex).take(baseMax) + ext
    }
}

/**
 * Manages temporary attachment files strictly inside `<cacheDir>/attachments/` using UUID-prefixed
 * storage names and canonical path containment verification.
 */
class SafeTempFileManager(
    cacheDir: File,
) {
    private val attachmentsDir: File = File(cacheDir, "attachments")

    fun createAttachmentFile(rawFilename: String?): File {
        if (!attachmentsDir.exists()) {
            attachmentsDir.mkdirs()
        }
        val safeName = AttachmentFilenameSanitizer.sanitize(rawFilename)
        val uniqueName = "${UUID.randomUUID()}_$safeName"
        val candidate = File(attachmentsDir, uniqueName)
        val rootCanonical = attachmentsDir.canonicalFile
        val candidateCanonical = candidate.canonicalFile
        check(candidateCanonical.parentFile == rootCanonical) {
            "Attachment path escaped sandbox directory"
        }
        return candidateCanonical
    }

    fun pruneOlderThan(maxAgeMillis: Long, nowMillis: Long = System.currentTimeMillis()): Int {
        if (!attachmentsDir.exists()) return 0
        var deleted = 0
        attachmentsDir.listFiles()?.forEach { file ->
            if (file.isFile && (nowMillis - file.lastModified()) > maxAgeMillis && file.delete()) {
                deleted++
            }
        }
        return deleted
    }
}
