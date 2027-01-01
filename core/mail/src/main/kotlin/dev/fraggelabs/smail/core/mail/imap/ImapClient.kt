package dev.fraggelabs.smail.core.mail.imap

import dev.fraggelabs.smail.core.mail.FolderRole
import dev.fraggelabs.smail.core.mail.ImapServerConfig
import dev.fraggelabs.smail.core.mail.MailSessionFactory
import dev.fraggelabs.smail.core.mail.ParsedMessageBody
import dev.fraggelabs.smail.core.mail.RemoteEnvelope
import dev.fraggelabs.smail.core.mail.RemoteFolder
import dev.fraggelabs.smail.core.mail.mime.MimeParser
import dev.fraggelabs.smail.core.security.SmailLogger
import jakarta.mail.FetchProfile
import jakarta.mail.Flags
import jakarta.mail.Folder
import jakarta.mail.UIDFolder
import jakarta.mail.internet.MimeMessage
import jakarta.mail.search.HeaderTerm
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.angus.mail.imap.IMAPFolder
import org.eclipse.angus.mail.imap.IMAPMessage
import org.eclipse.angus.mail.imap.IMAPStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream

data class FlagUpdate(
    val uid: Long,
    val isRead: Boolean,
    val isFlagged: Boolean,
    val keywords: List<String> = emptyList(),
)

data class FolderSyncSnapshot(
    val uidValidity: Long,
    val highestModSeq: Long,
    val highestUid: Long,
    val uidValidityChanged: Boolean,
    val newEnvelopes: List<RemoteEnvelope>,
    val flagUpdates: List<FlagUpdate>,
    val activeServerUids: Set<Long>,
    val unreadCount: Int,
    val totalCount: Int,
    val unchanged: Boolean = false,
    val supportsCustomKeywords: Boolean = true,
)

enum class AppendResult {
    APPENDED,
    ALREADY_PRESENT,
}

/**
 * Stateless, TLS-hardened IMAP4rev1 client built on Eclipse Angus Mail.
 *
 * Every operation (or scoped [withSession] sync batch) opens a hardened TLS connection,
 * performs its work on [ioDispatcher], and closes folders and the store cleanly (IMAP `LOGOUT`)
 * in `finally` — zero persistent background sockets and zero IMAP IDLE.
 */
class ImapClient(
    private val sessionFactory: MailSessionFactory = MailSessionFactory(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    /**
     * Opens a single TLS-hardened IMAP connection for a bounded sync batch and guarantees
     * clean `LOGOUT` teardown in `finally`.
     */
    suspend fun <T> withSession(
        config: ImapServerConfig,
        block: suspend (ImapSession) -> T,
    ): T = withContext(ioDispatcher) {
        val (protocol, session) = sessionFactory.createImapSession(config)
        val store = session.getStore(protocol) as IMAPStore
        try {
            store.connect(config.host, config.port, config.username, config.password)
            block(ImapSession(store))
        } finally {
            runCatching {
                if (store.isConnected) store.close()
            }
        }
    }

    suspend fun verifyConnection(config: ImapServerConfig): Boolean = withSession(config) { session ->
        SmailLogger.d(TAG, "Verified IMAP connection to ${config.host}:${config.port}")
        session.isConnected
    }

    suspend fun listFolders(config: ImapServerConfig): List<RemoteFolder> = withSession(config) { session ->
        session.listFolders()
    }

    suspend fun createFolder(
        config: ImapServerConfig,
        rawFolderName: String,
    ): RemoteFolder = withSession(config) { session ->
        session.createFolder(rawFolderName)
    }

    suspend fun renameFolder(
        config: ImapServerConfig,
        oldFolderName: String,
        newRawName: String,
    ): RemoteFolder = withSession(config) { session ->
        session.renameFolder(oldFolderName, newRawName)
    }

    suspend fun deleteFolder(
        config: ImapServerConfig,
        folderName: String,
    ) = withSession(config) { session ->
        session.deleteFolder(folderName)
    }

    suspend fun fetchFolderSnapshot(
        config: ImapServerConfig,
        folderName: String,
        lastSyncedUid: Long = 0L,
        knownUidValidity: Long = -1L,
        knownHighestModSeq: Long = -1L,
        knownTotalCount: Int = -1,
        maxInitialWindow: Int = DEFAULT_INITIAL_WINDOW,
    ): FolderSyncSnapshot = withSession(config) { session ->
        session.fetchFolderSnapshot(
            folderName = folderName,
            lastSyncedUid = lastSyncedUid,
            knownUidValidity = knownUidValidity,
            knownHighestModSeq = knownHighestModSeq,
            knownTotalCount = knownTotalCount,
            maxInitialWindow = maxInitialWindow,
        )
    }

    suspend fun fetchMessageBody(
        config: ImapServerConfig,
        folderName: String,
        uid: Long,
        expectedSizeBytes: Long = -1L,
    ): ParsedMessageBody? = withSession(config) { session ->
        session.fetchMessageBody(folderName, uid, expectedSizeBytes)
    }

    suspend fun fetchMessageBodies(
        config: ImapServerConfig,
        folderName: String,
        uidsWithSizes: List<Pair<Long, Long>>,
    ): Map<Long, ParsedMessageBody> = withSession(config) { session ->
        session.fetchMessageBodies(folderName, uidsWithSizes)
    }

    suspend fun streamAttachment(
        config: ImapServerConfig,
        folderName: String,
        uid: Long,
        partIndex: Int,
        outputStream: OutputStream,
        maxBytes: Long,
    ): Boolean = withFolder(config, folderName, Folder.READ_ONLY) { _, folder ->
        val message = folder.getMessageByUID(uid) as? MimeMessage ?: return@withFolder false
        (message as? IMAPMessage)?.peek = true
        MimeParser.streamAttachmentPart(message, partIndex, outputStream, maxBytes)
    }

    suspend fun setFlags(
        config: ImapServerConfig,
        folderName: String,
        uids: List<Long>,
        seen: Boolean? = null,
        flagged: Boolean? = null,
    ) = withFolder(config, folderName, Folder.READ_WRITE) { _, folder ->
        if (uids.isEmpty()) return@withFolder
        val messages = folder.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray()
        if (messages.isEmpty()) return@withFolder
        seen?.let { folder.setFlags(messages, Flags(Flags.Flag.SEEN), it) }
        flagged?.let { folder.setFlags(messages, Flags(Flags.Flag.FLAGGED), it) }
    }

    suspend fun updateKeyword(
        config: ImapServerConfig,
        folderName: String,
        uids: List<Long>,
        keyword: String,
        add: Boolean,
    ) = withFolder(config, folderName, Folder.READ_WRITE) { _, folder ->
        if (uids.isEmpty()) return@withFolder
        require(ImapKeywordSanitizer.isValidKeyword(keyword)) { "Invalid IMAP keyword: $keyword" }
        val messages = folder.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray()
        if (messages.isEmpty()) return@withFolder
        folder.setFlags(messages, Flags(keyword), add)
    }

    suspend fun moveMessages(
        config: ImapServerConfig,
        sourceFolderName: String,
        targetFolderName: String,
        uids: List<Long>,
    ) = withFolder(config, sourceFolderName, Folder.READ_WRITE) { store, source ->
        if (uids.isEmpty()) return@withFolder
        val target = store.getFolder(targetFolderName) as? IMAPFolder
            ?: error("Target IMAP folder not found: $targetFolderName")
        val messages = source.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray()
        if (messages.isEmpty()) return@withFolder

        val supportsMove = runCatching { store.hasCapability("MOVE") }.getOrDefault(false)
        if (supportsMove) {
            source.moveMessages(messages, target)
        } else {
            source.copyMessages(messages, target)
            source.setFlags(messages, Flags(Flags.Flag.DELETED), true)
            source.expunge()
        }
    }

    suspend fun deleteMessages(
        config: ImapServerConfig,
        folderName: String,
        uids: List<Long>,
    ) = withFolder(config, folderName, Folder.READ_WRITE) { _, folder ->
        if (uids.isEmpty()) return@withFolder
        val messages = folder.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray()
        if (messages.isEmpty()) return@withFolder
        folder.setFlags(messages, Flags(Flags.Flag.DELETED), true)
        folder.expunge()
    }

    suspend fun emptyFolder(
        config: ImapServerConfig,
        folderName: String,
    ): Int = withFolder(config, folderName, Folder.READ_WRITE) { _, folder ->
        val count = folder.messageCount.coerceAtLeast(0)
        if (count == 0) return@withFolder 0
        val messages = folder.getMessages(1, count)
        if (messages.isNotEmpty()) {
            folder.setFlags(messages, Flags(Flags.Flag.DELETED), true)
            folder.expunge()
        }
        count
    }

    /**
     * Appends [rawMimeBytes] to [folderName] (e.g., `\Sent` or `\Drafts`) idempotently.
     *
     * Searches for [messageIdHeader] before appending so transient retries after a successful
     * SMTP transmission never create duplicate messages in `\Sent`.
     */
    suspend fun appendMessageIfAbsent(
        config: ImapServerConfig,
        folderName: String,
        rawMimeBytes: ByteArray,
        messageIdHeader: String,
        markSeen: Boolean = true,
        markDraft: Boolean = false,
    ): AppendResult = withFolder(config, folderName, Folder.READ_WRITE) { _, folder ->
        val existing = runCatching { folder.search(HeaderTerm("Message-ID", messageIdHeader)) }
            .getOrDefault(emptyArray())
        if (existing.isNotEmpty()) {
            return@withFolder AppendResult.ALREADY_PRESENT
        }

        val offlineSession = sessionFactory.createOfflineSession()
        val mimeMessage = MimeMessage(offlineSession, ByteArrayInputStream(rawMimeBytes)).apply {
            setFlag(Flags.Flag.SEEN, markSeen)
            if (markDraft) {
                setFlag(Flags.Flag.DRAFT, true)
            }
        }
        folder.appendMessages(arrayOf(mimeMessage))
        AppendResult.APPENDED
    }

    /**
     * Scoped handle bound to a single open [IMAPStore] inside [withSession].
     */
    inner class ImapSession internal constructor(
        private val store: IMAPStore,
    ) {
        val isConnected: Boolean
            get() = store.isConnected

        fun listFolders(): List<RemoteFolder> {
            val rawFolders = store.defaultFolder.list("*")
            val result = mutableListOf<RemoteFolder>()
            for (folder in rawFolders) {
                if ((folder.type and Folder.HOLDS_MESSAGES) == 0) continue
                val imapFolder = folder as? IMAPFolder
                val attributes = runCatching { imapFolder?.attributes ?: emptyArray() }.getOrDefault(emptyArray())
                val role = ImapFolderMapper.resolveRole(folder.fullName, attributes)
                val delimiter = runCatching { folder.separator.toString() }.getOrDefault("/")
                val displayName = if (role == FolderRole.INBOX) {
                    "Inbox"
                } else {
                    folder.name.ifBlank { folder.fullName }
                }
                result += RemoteFolder(
                    fullName = folder.fullName,
                    displayName = displayName,
                    role = role,
                    delimiter = delimiter,
                    unreadCount = 0,
                    totalCount = 0,
                )
            }
            return result.sortedWith(
                compareBy<RemoteFolder> { roleSortOrder(it.role) }.thenBy { it.displayName.lowercase() },
            )
        }

        fun createFolder(rawFolderName: String): RemoteFolder {
            val cleaned = sanitizeFolderName(rawFolderName)
            require(cleaned.isNotEmpty()) { "Folder name cannot be empty." }
            val defaultFolder = store.defaultFolder
            val separator = runCatching { defaultFolder.separator }.getOrDefault('/')
            val safeName = cleaned.replace('/', separator).replace('\\', separator)
                .trim(separator)
            require(safeName.isNotEmpty() && !safeName.contains("..")) {
                "Invalid folder name."
            }
            val folder = defaultFolder.getFolder(safeName) as? IMAPFolder
                ?: error("Unable to resolve IMAP folder handle.")
            if (!folder.exists()) {
                val created = folder.create(Folder.HOLDS_MESSAGES)
                check(created) { "Server refused to create folder '$safeName'." }
            }
            runCatching { folder.isSubscribed = true }
            val attributes = runCatching { folder.attributes ?: emptyArray() }.getOrDefault(emptyArray())
            val role = ImapFolderMapper.resolveRole(folder.fullName, attributes)
            return RemoteFolder(
                fullName = folder.fullName,
                displayName = folder.name.ifBlank { folder.fullName },
                role = role,
                delimiter = separator.toString(),
                unreadCount = 0,
                totalCount = 0,
            )
        }

        fun renameFolder(oldFolderName: String, newRawName: String): RemoteFolder {
            val cleaned = sanitizeFolderName(newRawName)
            require(cleaned.isNotEmpty()) { "Folder name cannot be empty." }
            val defaultFolder = store.defaultFolder
            val separator = runCatching { defaultFolder.separator }.getOrDefault('/')
            val safeLeaf = cleaned.replace('/', separator).replace('\\', separator).trim(separator)
            require(safeLeaf.isNotEmpty() && !safeLeaf.contains("..")) { "Invalid folder name." }

            val parentPrefix = oldFolderName.substringBeforeLast(separator, "")
            val targetFullName = if (parentPrefix.isNotEmpty() && !safeLeaf.contains(separator)) {
                "$parentPrefix$separator$safeLeaf"
            } else {
                safeLeaf
            }

            val oldFolder = store.getFolder(oldFolderName) as? IMAPFolder
                ?: error("Folder not found: $oldFolderName")
            val newFolder = defaultFolder.getFolder(targetFullName) as? IMAPFolder
                ?: error("Unable to resolve target folder: $targetFullName")
            if (oldFolder.fullName != newFolder.fullName) {
                check(oldFolder.renameTo(newFolder)) { "Server refused to rename folder." }
                runCatching { oldFolder.isSubscribed = false }
                runCatching { newFolder.isSubscribed = true }
            }
            val attributes = runCatching { newFolder.attributes ?: emptyArray() }.getOrDefault(emptyArray())
            return RemoteFolder(
                fullName = newFolder.fullName,
                displayName = newFolder.name.ifBlank { newFolder.fullName },
                role = ImapFolderMapper.resolveRole(newFolder.fullName, attributes),
                delimiter = separator.toString(),
                unreadCount = 0,
                totalCount = 0,
            )
        }

        /**
         * Deletes a custom folder and its contents using standard IMAP folder deletion.
         */
        fun deleteFolder(folderName: String) {
            require(!folderName.equals("INBOX", ignoreCase = true)) {
                "Cannot delete INBOX."
            }
            val folder = store.getFolder(folderName) as? IMAPFolder ?: return
            if (!folder.exists()) return
            runCatching { folder.isSubscribed = false }
            check(folder.delete(true)) { "Server refused to delete folder '$folderName'." }
        }

        fun fetchFolderSnapshot(
            folderName: String,
            lastSyncedUid: Long = 0L,
            knownUidValidity: Long = -1L,
            knownHighestModSeq: Long = -1L,
            knownTotalCount: Int = -1,
            maxInitialWindow: Int = DEFAULT_INITIAL_WINDOW,
        ): FolderSyncSnapshot = withOpenFolder(folderName, Folder.READ_ONLY) { folder ->
            val serverUidValidity = folder.uidValidity
            val uidValidityChanged = knownUidValidity != -1L && knownUidValidity != serverUidValidity
            val effectiveLastUid = if (uidValidityChanged) 0L else lastSyncedUid
            val totalCount = folder.messageCount.coerceAtLeast(0)

            val supportsCondstore = runCatching { store.hasCapability("CONDSTORE") }.getOrDefault(false)
            val supportsCustomKeywords = runCatching {
                folder.permanentFlags.contains(Flags.Flag.USER)
            }.getOrDefault(true)
            val serverHighestModSeq = if (supportsCondstore) {
                runCatching { folder.highestModSeq }.getOrDefault(-1L)
            } else {
                -1L
            }

            if (totalCount == 0) {
                return@withOpenFolder FolderSyncSnapshot(
                    uidValidity = serverUidValidity,
                    highestModSeq = serverHighestModSeq,
                    highestUid = 0L,
                    uidValidityChanged = uidValidityChanged,
                    newEnvelopes = emptyList(),
                    flagUpdates = emptyList(),
                    activeServerUids = emptySet(),
                    unreadCount = 0,
                    totalCount = 0,
                    supportsCustomKeywords = supportsCustomKeywords,
                )
            }

            // RFC 7162 fast-path: if UIDVALIDITY, HIGHESTMODSEQ, and EXISTS are identical,
            // nothing in the mailbox changed (no new mail, no flag changes, no expunges).
            if (
                isFolderUnchanged(
                    supportsCondstore = supportsCondstore,
                    uidValidityChanged = uidValidityChanged,
                    knownHighestModSeq = knownHighestModSeq,
                    serverHighestModSeq = serverHighestModSeq,
                    knownTotalCount = knownTotalCount,
                    totalCount = totalCount,
                    effectiveLastUid = effectiveLastUid,
                )
            ) {
                return@withOpenFolder FolderSyncSnapshot(
                    uidValidity = serverUidValidity,
                    highestModSeq = serverHighestModSeq,
                    highestUid = effectiveLastUid,
                    uidValidityChanged = false,
                    newEnvelopes = emptyList(),
                    flagUpdates = emptyList(),
                    activeServerUids = emptySet(),
                    unreadCount = 0,
                    totalCount = totalCount,
                    unchanged = true,
                )
            }

            val windowStart = (totalCount - maxInitialWindow + 1).coerceAtLeast(1)
            val partition = partitionWindowMessages(folder, windowStart, totalCount, effectiveLastUid)

            val useCondstore = shouldQueryCondstore(
                supportsCondstore = supportsCondstore,
                uidValidityChanged = uidValidityChanged,
                knownHighestModSeq = knownHighestModSeq,
                serverHighestModSeq = serverHighestModSeq,
                effectiveLastUid = effectiveLastUid,
            )
            val refinedFlags = if (useCondstore) {
                fetchCondstoreFlagUpdates(folder, effectiveLastUid, knownHighestModSeq, partition.flagUpdates)
            } else {
                partition.flagUpdates
            }

            val envelopes = fetchEnvelopesForMessages(folder, partition.newMessages)
            val highestUid = maxOf(effectiveLastUid, partition.activeUids.maxOrNull() ?: 0L)

            FolderSyncSnapshot(
                uidValidity = serverUidValidity,
                highestModSeq = serverHighestModSeq,
                highestUid = highestUid,
                uidValidityChanged = uidValidityChanged,
                newEnvelopes = envelopes,
                flagUpdates = refinedFlags,
                activeServerUids = partition.activeUids,
                unreadCount = 0,
                totalCount = totalCount,
                supportsCustomKeywords = supportsCustomKeywords,
            )
        }

        fun fetchMessageBody(
            folderName: String,
            uid: Long,
            expectedSizeBytes: Long = -1L,
        ): ParsedMessageBody? = withOpenFolder(folderName, Folder.READ_ONLY) { folder ->
            val message = folder.getMessageByUID(uid) as? MimeMessage ?: return@withOpenFolder null
            parseRemoteMessageFast(message, expectedSizeBytes)
        }

        fun fetchMessageBodies(
            folderName: String,
            uidsWithSizes: List<Pair<Long, Long>>,
        ): Map<Long, ParsedMessageBody> {
            if (uidsWithSizes.isEmpty()) return emptyMap()
            return withOpenFolder(folderName, Folder.READ_ONLY) { folder ->
                val sizeByUid = uidsWithSizes.toMap()
                val uids = uidsWithSizes.map { it.first }.toLongArray()
                val messages = folder.getMessagesByUID(uids).filterIsInstance<MimeMessage>()
                val results = linkedMapOf<Long, ParsedMessageBody>()
                messages.forEach { mime ->
                    val uid = runCatching { folder.getUID(mime) }.getOrDefault(-1L)
                    if (uid > 0L) {
                        val expectedSize = sizeByUid[uid] ?: -1L
                        runCatching { parseRemoteMessageFast(mime, expectedSize) }
                            .getOrNull()
                            ?.let { results[uid] = it }
                    }
                }
                results
            }
        }

        private fun <T> withOpenFolder(
            folderName: String,
            mode: Int,
            block: (IMAPFolder) -> T,
        ): T {
            val folder = store.getFolder(folderName) as? IMAPFolder
                ?: error("IMAP folder not found: $folderName")
            return try {
                folder.open(mode)
                block(folder)
            } finally {
                runCatching {
                    if (folder.isOpen) folder.close(false)
                }
            }
        }
    }

    private fun parseRemoteMessageFast(
        message: MimeMessage,
        expectedSizeBytes: Long,
    ): ParsedMessageBody {
        val imapMsg = message as? IMAPMessage
        imapMsg?.peek = true
        val canSingleShot = imapMsg != null &&
            (expectedSizeBytes in 1..FAST_FULL_FETCH_MAX_BYTES || expectedSizeBytes < 0L)
        if (canSingleShot) {
            val rawBytes = readBoundedMimeStream(imapMsg)
            if (rawBytes != null) {
                val offline = MimeMessage(sessionFactory.createOfflineSession(), ByteArrayInputStream(rawBytes))
                return MimeParser.parseBody(offline)
            }
        }
        return MimeParser.parseBody(message)
    }

    private fun readBoundedMimeStream(message: IMAPMessage): ByteArray? = runCatching {
        message.mimeStream.use { input ->
            val out = ByteArrayOutputStream(DEFAULT_STREAM_BUFFER)
            val buffer = ByteArray(DEFAULT_STREAM_BUFFER)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                total += read
                if (total > FAST_FULL_FETCH_MAX_BYTES) return null
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
    }.getOrNull()

    private data class WindowPartition(
        val activeUids: Set<Long>,
        val newMessages: List<Pair<Long, MimeMessage>>,
        val flagUpdates: List<FlagUpdate>,
    )

    private fun partitionWindowMessages(
        folder: IMAPFolder,
        windowStart: Int,
        totalCount: Int,
        effectiveLastUid: Long,
    ): WindowPartition {
        val windowMessages = folder.getMessages(windowStart, totalCount)
        val uidFlagProfile = FetchProfile().apply {
            add(UIDFolder.FetchProfileItem.UID)
            add(FetchProfile.Item.FLAGS)
        }
        folder.fetch(windowMessages, uidFlagProfile)

        val activeUids = linkedSetOf<Long>()
        val newMessages = mutableListOf<Pair<Long, MimeMessage>>()
        val flagUpdates = mutableListOf<FlagUpdate>()

        for (msg in windowMessages) {
            val uid = folder.getUID(msg)
            if (uid <= 0L) continue
            activeUids += uid
            if (uid > effectiveLastUid) {
                (msg as? MimeMessage)?.let { newMessages += uid to it }
            } else {
                val flags = msg.flags
                flagUpdates += FlagUpdate(
                    uid = uid,
                    isRead = flags.contains(Flags.Flag.SEEN),
                    isFlagged = flags.contains(Flags.Flag.FLAGGED),
                    keywords = ImapKeywordSanitizer.filterUserKeywords(flags.userFlags),
                )
            }
        }
        return WindowPartition(activeUids, newMessages, flagUpdates)
    }

    private fun isFolderUnchanged(
        supportsCondstore: Boolean,
        uidValidityChanged: Boolean,
        knownHighestModSeq: Long,
        serverHighestModSeq: Long,
        knownTotalCount: Int,
        totalCount: Int,
        effectiveLastUid: Long,
    ): Boolean {
        if (!supportsCondstore || uidValidityChanged || effectiveLastUid <= 0L) return false
        val modSeqMatches = knownHighestModSeq > 0L && serverHighestModSeq == knownHighestModSeq
        val countMatches = knownTotalCount >= 0 && totalCount == knownTotalCount
        return modSeqMatches && countMatches
    }

    private fun shouldQueryCondstore(
        supportsCondstore: Boolean,
        uidValidityChanged: Boolean,
        knownHighestModSeq: Long,
        serverHighestModSeq: Long,
        effectiveLastUid: Long,
    ): Boolean {
        if (!supportsCondstore || uidValidityChanged) return false
        return knownHighestModSeq > 0L && serverHighestModSeq > knownHighestModSeq && effectiveLastUid > 0L
    }

    private fun fetchEnvelopesForMessages(
        folder: IMAPFolder,
        newMessages: List<Pair<Long, MimeMessage>>,
    ): List<RemoteEnvelope> {
        if (newMessages.isEmpty()) return emptyList()
        val rawArray = newMessages.map { it.second }.toTypedArray()
        val profile = FetchProfile().apply {
            add(FetchProfile.Item.ENVELOPE)
            add(FetchProfile.Item.FLAGS)
            add(FetchProfile.Item.CONTENT_INFO)
            add(FetchProfile.Item.SIZE)
            add(UIDFolder.FetchProfileItem.UID)
            add("Message-ID")
            add("In-Reply-To")
            add("References")
            add("Delivered-To")
            add("X-Original-To")
        }
        folder.fetch(rawArray, profile)
        return newMessages.map { (uid, msg) ->
            val hasAttachments = runCatching { MimeParser.detectHasAttachments(msg) }.getOrDefault(false)
            MimeParser.parseEnvelope(uid = uid, message = msg, hasAttachments = hasAttachments)
        }
    }

    private fun fetchCondstoreFlagUpdates(
        folder: IMAPFolder,
        maxUid: Long,
        sinceModSeq: Long,
        fallback: List<FlagUpdate>,
    ): List<FlagUpdate> = runCatching {
        val changed = folder.getMessagesByUIDChangedSince(1L, maxUid, sinceModSeq)
        val merged = linkedMapOf<Long, FlagUpdate>()
        fallback.forEach { merged[it.uid] = it }
        changed.forEach { msg ->
            val uid = folder.getUID(msg)
            if (uid > 0L) {
                val flags = msg.flags
                merged[uid] = FlagUpdate(
                    uid = uid,
                    isRead = flags.contains(Flags.Flag.SEEN),
                    isFlagged = flags.contains(Flags.Flag.FLAGGED),
                    keywords = ImapKeywordSanitizer.filterUserKeywords(flags.userFlags),
                )
            }
        }
        merged.values.toList()
    }.getOrDefault(fallback)

    private suspend fun <T> withFolder(
        config: ImapServerConfig,
        folderName: String,
        mode: Int,
        block: (IMAPStore, IMAPFolder) -> T,
    ): T = withContext(ioDispatcher) {
        val (protocol, session) = sessionFactory.createImapSession(config)
        val store = session.getStore(protocol) as IMAPStore
        try {
            store.connect(config.host, config.port, config.username, config.password)
            val folder = store.getFolder(folderName) as? IMAPFolder
                ?: error("IMAP folder not found: $folderName")
            try {
                folder.open(mode)
                block(store, folder)
            } finally {
                runCatching {
                    if (folder.isOpen) folder.close(false)
                }
            }
        } finally {
            runCatching {
                if (store.isConnected) store.close()
            }
        }
    }

    private fun sanitizeFolderName(raw: String): String = raw
        .filter { ch -> ch >= ' ' && ch != '\u007F' }
        .trim()
        .take(MAX_FOLDER_NAME_LENGTH)

    private fun roleSortOrder(role: FolderRole): Int = when (role) {
        FolderRole.INBOX -> 0
        FolderRole.SENT -> 1
        FolderRole.DRAFTS -> 2
        FolderRole.ARCHIVE -> 3
        FolderRole.JUNK -> 4
        FolderRole.TRASH -> 5
        FolderRole.CUSTOM -> 6
    }

    companion object {
        private const val TAG = "ImapClient"
        const val DEFAULT_INITIAL_WINDOW: Int = 100
        private const val FAST_FULL_FETCH_MAX_BYTES: Long = 2L * 1024L * 1024L
        private const val DEFAULT_STREAM_BUFFER: Int = 16 * 1024
        private const val MAX_FOLDER_NAME_LENGTH: Int = 64
    }
}
