package dev.fraggelabs.smail.data

import java.io.File

/**
 * Cleans local on-disk mail artifacts (downloaded attachments, cached inline CID images,
 * and pending outbox `.eml` files) with canonical path containment checks so account removal
 * never leaves plaintext residue on disk or deletes outside sandboxed directories.
 */
class AccountLocalStorageCleaner(
    cacheDir: File,
    filesDir: File,
) {
    private val attachmentsDir: File = File(cacheDir, "attachments")
    private val inlineCidDir: File = File(cacheDir, "inline_cid")
    private val outboxDir: File = File(filesDir, "outbox")

    fun cleanAccountFiles(
        messageIds: List<String>,
        attachmentCachePaths: List<String>,
        outboxMimePaths: List<String>,
    ) {
        attachmentCachePaths.forEach { rawPath ->
            deleteIfContained(File(rawPath), attachmentsDir)
        }
        outboxMimePaths.forEach { rawPath ->
            deleteIfContained(File(rawPath), outboxDir)
        }
        messageIds.forEach { messageId ->
            val cidMessageDir = File(inlineCidDir, messageId.hashCode().toString())
            deleteRecursivelyIfContained(cidMessageDir, inlineCidDir)
        }
    }

    /**
     * Sweeps all mail cache/outbox directories when the last account has been removed from the device.
     */
    fun wipeAllMailCaches() {
        clearDirectoryContents(attachmentsDir)
        clearDirectoryContents(inlineCidDir)
        clearDirectoryContents(outboxDir)
    }

    private fun deleteIfContained(target: File, rootDir: File) {
        if (!target.exists() || !rootDir.exists()) return
        val rootCanonical = rootDir.canonicalFile
        val targetCanonical = target.canonicalFile
        if (targetCanonical.path.startsWith(rootCanonical.path + File.separator)) {
            targetCanonical.delete()
        }
    }

    private fun deleteRecursivelyIfContained(target: File, rootDir: File) {
        if (!target.exists() || !rootDir.exists()) return
        val rootCanonical = rootDir.canonicalFile
        val targetCanonical = target.canonicalFile
        if (targetCanonical.path.startsWith(rootCanonical.path + File.separator)) {
            targetCanonical.deleteRecursively()
        }
    }

    private fun clearDirectoryContents(dir: File) {
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { child ->
            if (child.isDirectory) {
                child.deleteRecursively()
            } else {
                child.delete()
            }
        }
    }
}
