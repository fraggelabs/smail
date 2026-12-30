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
import org.eclipse.angus.mail.imap.IMAPStore
import java.io.ByteArrayInputStream
import java.io.OutputStream

data class FlagUpdate(
    val uid: Long,
    val isRead: Boolean,
    val isFlagged: Boolean,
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
)

enum class AppendResult {
    APPENDED,
    ALREADY_PRESENT,
}

/**
 * Stateless, TLS-hardened IMAP4rev1 client built on Eclipse Angus Mail.
 *
 * Every operation opens a hardened TLS connection, performs its work on [ioDispatcher],
 * and closes the folder and store cleanly (IMAP `LOGOUT`) in `finally` — zero persistent
 * background sockets and zero IMAP IDLE.
 */
class ImapClient(
    private val sessionFactory: MailSessionFactory = MailSessionFactory(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun verifyConnection(config: ImapServerConfig) = withStore(config) { store ->
        SmailLogger.d(TAG, "Verified IMAP connection to ${config.host}:${config.port}")
        store.isConnected
    }

    suspend fun listFolders(config: ImapServerConfig): List<RemoteFolder> = withStore(config) { store ->
        val rawFolders = store.defaultFolder.list("*")
        val result = mutableListOf<RemoteFolder>()
        for (folder in rawFolders) {
            if ((folder.type and Folder.HOLDS_MESSAGES) == 0) continue
            val imapFolder = folder as? IMAPFolder
            val attributes = runCatching { imapFolder?.attributes ?: emptyArray() }.getOrDefault(emptyArray())
            val role = ImapFolderMapper.resolveRole(folder.fullName, attributes)
            val unread = runCatching { folder.unreadMessageCount }.getOrDefault(0).coerceAtLeast(0)
            val total = runCatching { folder.messageCount }.getOrDefault(0).coerceAtLeast(0)
            val delimiter = runCatching { folder.separator.toString() }.getOrDefault("/")
            val displayName = folder.name.ifBlank { folder.fullName }
            result += RemoteFolder(
                fullName = folder.fullName,
                displayName = displayName,
                role = role,
                delimiter = delimiter,
                unreadCount = unread,
                totalCount = total,
            )
        }
        result.sortedWith(compareBy<RemoteFolder> { roleSortOrder(it.role) }.thenBy { it.fullName.lowercase() })
    }

    suspend fun fetchFolderSnapshot(
        config: ImapServerConfig,
        folderName: String,
        lastSyncedUid: Long = 0L,
        knownUidValidity: Long = -1L,
        knownHighestModSeq: Long = -1L,
        maxInitialWindow: Int = DEFAULT_INITIAL_WINDOW,
    ): FolderSyncSnapshot = withFolder(config, folderName, Folder.READ_ONLY) { store, folder ->
        val serverUidValidity = folder.uidValidity
        val uidValidityChanged = knownUidValidity != -1L && knownUidValidity != serverUidValidity
        val effectiveLastUid = if (uidValidityChanged) 0L else lastSyncedUid
        val totalCount = folder.messageCount.coerceAtLeast(0)
        val unreadCount = folder.unreadMessageCount.coerceAtLeast(0)

        val supportsCondstore = runCatching { store.hasCapability("CONDSTORE") }.getOrDefault(false)
        val serverHighestModSeq = if (supportsCondstore) {
            runCatching { folder.highestModSeq }.getOrDefault(-1L)
        } else {
            -1L
        }

        if (totalCount == 0) {
            return@withFolder FolderSyncSnapshot(
                uidValidity = serverUidValidity,
                highestModSeq = serverHighestModSeq,
                highestUid = 0L,
                uidValidityChanged = uidValidityChanged,
                newEnvelopes = emptyList(),
                flagUpdates = emptyList(),
                activeServerUids = emptySet(),
                unreadCount = 0,
                totalCount = 0,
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
            unreadCount = unreadCount,
            totalCount = totalCount,
        )
    }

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
                )
            }
        }
        return WindowPartition(activeUids, newMessages, flagUpdates)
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

    suspend fun fetchMessageBody(
        config: ImapServerConfig,
        folderName: String,
        uid: Long,
    ): ParsedMessageBody? = withFolder(config, folderName, Folder.READ_ONLY) { _, folder ->
        val message = folder.getMessageByUID(uid) as? MimeMessage ?: return@withFolder null
        MimeParser.parseBody(message)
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
                merged[uid] = FlagUpdate(
                    uid = uid,
                    isRead = msg.flags.contains(Flags.Flag.SEEN),
                    isFlagged = msg.flags.contains(Flags.Flag.FLAGGED),
                )
            }
        }
        merged.values.toList()
    }.getOrDefault(fallback)

    private suspend fun <T> withStore(
        config: ImapServerConfig,
        block: (IMAPStore) -> T,
    ): T = withContext(ioDispatcher) {
        val (protocol, session) = sessionFactory.createImapSession(config)
        val store = session.getStore(protocol) as IMAPStore
        try {
            store.connect(config.host, config.port, config.username, config.password)
            block(store)
        } finally {
            runCatching {
                if (store.isConnected) store.close()
            }
        }
    }

    private suspend fun <T> withFolder(
        config: ImapServerConfig,
        folderName: String,
        mode: Int,
        block: (IMAPStore, IMAPFolder) -> T,
    ): T = withStore(config) { store ->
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
    }

    private fun roleSortOrder(role: FolderRole): Int = when (role) {
        FolderRole.INBOX -> 0
        FolderRole.DRAFTS -> 1
        FolderRole.SENT -> 2
        FolderRole.ARCHIVE -> 3
        FolderRole.JUNK -> 4
        FolderRole.TRASH -> 5
        FolderRole.CUSTOM -> 6
    }

    companion object {
        private const val TAG = "ImapClient"
        const val DEFAULT_INITIAL_WINDOW: Int = 100
    }
}
