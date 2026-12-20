package com.litemail.app.mail

import android.util.Base64
import com.sun.mail.imap.IMAPFolder
import com.sun.mail.imap.IMAPStore
import com.litemail.app.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.Charset
import java.util.Date
import java.util.Locale
import java.util.Properties
import javax.activation.CommandMap
import javax.activation.DataHandler
import javax.activation.MailcapCommandMap
import javax.mail.Address
import javax.mail.AuthenticationFailedException
import javax.mail.FetchProfile
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.MessagingException
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.Store
import javax.mail.Transport
import javax.mail.UIDFolder
import javax.mail.internet.ContentType
import javax.mail.internet.InternetAddress
import javax.mail.internet.MailDateFormat
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart
import javax.mail.internet.MimeUtility
import javax.mail.util.ByteArrayDataSource
import javax.net.ssl.SSLException

data class FolderSyncResult(
    val folderPath: String,
    val uidValidity: Long,
    val totalRemoteCount: Int,
    val remoteWindowUids: Set<Long>,
    val syncedSummaries: List<MailMessageSummary>,
    val prefetchedBodies: Map<String, ParsedMailBody>
)

data class ParsedMailBody(
    val plainBody: String,
    val htmlBody: String?,
    val snippet: String,
    val attachments: List<MailAttachmentMeta>
)

data class DownloadedAttachment(
    val name: String,
    val mimeType: String,
    val bytes: ByteArray
)

/**
 * Pure local IMAP & SMTP client built on Android JavaMail (`com.sun.mail:android-mail`).
 * Incorporates real-world compatibility patterns from OpenWren:
 * - RFC 2971 IMAP ID identification for NetEase (163/126/yeah.net/vip/188) & Coremail servers
 * - `mail.imap(s).peek = true` so background fetching never alters `\Seen` state
 * - Modified UTF-7 folder decoding & IMAP SPECIAL-USE role classification
 * - GB2312/GBK -> GB18030 charset resilience for Chinese mail
 * - Inline `cid:` image resolution separated from downloadable attachments
 */
class MailProtocolClient {

    companion object {
        private const val CONNECT_TIMEOUT_MS = "20000"
        private const val IO_TIMEOUT_MS = "30000"
        private const val INLINE_IMAGE_BUDGET_BYTES = 1_500_000

        @Volatile
        private var mailcapInitialized = false

        private fun ensureMailcap() {
            if (mailcapInitialized) return
            synchronized(this) {
                if (mailcapInitialized) return
                runCatching {
                    val mc = CommandMap.getDefaultCommandMap() as? MailcapCommandMap
                        ?: MailcapCommandMap()
                    mc.addMailcap("text/html;; x-java-content-handler=com.sun.mail.handlers.text_html")
                    mc.addMailcap("text/xml;; x-java-content-handler=com.sun.mail.handlers.text_xml")
                    mc.addMailcap("text/plain;; x-java-content-handler=com.sun.mail.handlers.text_plain")
                    mc.addMailcap("multipart/*;; x-java-content-handler=com.sun.mail.handlers.multipart_mixed")
                    mc.addMailcap("message/rfc822;; x-java-content-handler=com.sun.mail.handlers.message_rfc822")
                    CommandMap.setDefaultCommandMap(mc)
                }
                mailcapInitialized = true
            }
        }
    }

    /**
     * Verifies IMAP login + INBOX access (and SMTP login if configured).
     * 当 [oauth] 为 true 时 [password] 传入的是 OAuth access_token（XOAUTH2），而不是密码/授权码。
     */
    fun verifyAccount(
        imap: MailServerSettings,
        smtp: MailServerSettings?,
        password: String,
        oauth: Boolean = false
    ) {
        ensureMailcap()
        imap.validateSecurity()?.let { throw IllegalArgumentException(it) }
        smtp?.validateSecurity()?.let { throw IllegalArgumentException(it) }

        withImapStore(imap, password, oauth) { store ->
            val inbox = store.getFolder("INBOX")
            try {
                inbox.open(Folder.READ_ONLY)
            } finally {
                if (inbox.isOpen) runCatching { inbox.close(false) }
            }
        }

        if (smtp != null && smtp.host.isNotBlank()) {
            verifySmtp(smtp, password, oauth)
        }
    }

    fun listFolders(account: MailAccount, password: String): List<MailFolder> {
        ensureMailcap()
        return withImapStore(account.imap, password, isOAuth(account)) { store ->
            val rawFolders = runCatching { store.defaultFolder.list("*") }
                .getOrElse { emptyArray() }

            val out = mutableListOf<MailFolder>()
            for (f in rawFolders) {
                val imapFolder = f as? IMAPFolder
                val attrs = runCatching { imapFolder?.attributes?.toList().orEmpty() }.getOrDefault(emptyList())
                val lowerAttrs = attrs.map { it.lowercase(Locale.ROOT) }
                if ("\\noselect" in lowerAttrs || "\\all" in lowerAttrs || "\\flagged" in lowerAttrs) {
                    continue
                }
                val path = f.fullName
                if (path.endsWith("/Important", ignoreCase = true) && path.startsWith("[G", ignoreCase = true)) {
                    continue
                }
                val sep = runCatching { f.separator }.getOrDefault('/')
                val leaf = if (sep != '\u0000' && path.contains(sep)) {
                    path.substringAfterLast(sep)
                } else {
                    path
                }
                val byAttr = when {
                    "\\sent" in lowerAttrs -> MailFolderRole.SENT
                    "\\drafts" in lowerAttrs -> MailFolderRole.DRAFTS
                    "\\trash" in lowerAttrs -> MailFolderRole.TRASH
                    "\\junk" in lowerAttrs -> MailFolderRole.JUNK
                    "\\archive" in lowerAttrs -> MailFolderRole.ARCHIVE
                    else -> null
                }
                val decodedName = if (path.equals("INBOX", ignoreCase = true)) {
                    "收件箱"
                } else {
                    MailPresets.decodeModifiedUtf7(leaf)
                }
                val role = if (path.equals("INBOX", ignoreCase = true)) {
                    MailFolderRole.INBOX
                } else {
                    byAttr ?: MailFolderRole.CUSTOM
                }
                out += MailFolder(
                    id = MailPresets.makeFolderId(account.id, path),
                    accountId = account.id,
                    remotePath = path,
                    name = decodedName,
                    role = role
                )
            }

            // Guarantee INBOX is always present
            if (out.none { it.role == MailFolderRole.INBOX }) {
                out.add(
                    0,
                    MailFolder(
                        id = MailPresets.makeFolderId(account.id, "INBOX"),
                        accountId = account.id,
                        remotePath = "INBOX",
                        name = "收件箱",
                        role = MailFolderRole.INBOX
                    )
                )
            }

            // Fill roles from decoded folder names without claiming an already-assigned standard role
            val claimed = out.mapTo(mutableSetOf()) { it.role }
            val resolved = out.map { folder ->
                if (folder.role != MailFolderRole.CUSTOM) {
                    folder
                } else {
                    val guessed = MailPresets.roleFromFolderName(folder.name)
                    if (guessed != MailFolderRole.CUSTOM && guessed !in claimed) {
                        claimed += guessed
                        folder.copy(role = guessed)
                    } else {
                        folder
                    }
                }
            }
            resolved.sortedWith(compareBy<MailFolder> { it.role.sortWeight }.thenBy { it.displayName })
        }
    }

    fun syncFolder(
        account: MailAccount,
        password: String,
        folder: MailFolder,
        limit: Int = 50,
        existingBodyLoadedUids: Set<Long> = emptySet(),
        prefetchBodyCount: Int = 10
    ): FolderSyncResult {
        ensureMailcap()
        return withImapStore(account.imap, password, isOAuth(account)) { store ->
            val remoteFolder = store.getFolder(folder.remotePath) as? IMAPFolder
                ?: throw MessagingException("无法打开文件夹：${folder.displayName}")
            try {
                remoteFolder.open(Folder.READ_ONLY)
                val uidValidity = runCatching { remoteFolder.uidValidity }.getOrDefault(0L)
                val total = remoteFolder.messageCount
                if (total <= 0) {
                    return@withImapStore FolderSyncResult(
                        folderPath = folder.remotePath,
                        uidValidity = uidValidity,
                        totalRemoteCount = 0,
                        remoteWindowUids = emptySet(),
                        syncedSummaries = emptyList(),
                        prefetchedBodies = emptyMap()
                    )
                }

                val startSeq = (total - limit + 1).coerceAtLeast(1)
                val messages = remoteFolder.getMessages(startSeq, total)
                val fp = FetchProfile().apply {
                    add(FetchProfile.Item.ENVELOPE)
                    add(FetchProfile.Item.FLAGS)
                    add(FetchProfile.Item.CONTENT_INFO)
                    add(UIDFolder.FetchProfileItem.UID)
                    add("From")
                    add("Subject")
                    add("Date")
                    add("Message-ID")
                    add("In-Reply-To")
                    add("References")
                }
                remoteFolder.fetch(messages, fp)

                val summaries = mutableListOf<MailMessageSummary>()
                val windowUids = HashSet<Long>(messages.size)
                val messageByUid = LinkedHashMap<Long, Message>(messages.size)

                // Iterate newest first
                for (i in messages.indices.reversed()) {
                    val msg = messages[i]
                    val uid = runCatching { remoteFolder.getUID(msg) }.getOrDefault(-1L)
                    if (uid <= 0L) continue
                    windowUids += uid
                    messageByUid[uid] = msg
                    summaries += toMessageSummary(account, folder, uid, msg)
                }

                // Prefetch bodies for newest messages not yet cached so list snippets & opening are crisp
                val prefetchedBodies = mutableMapOf<String, ParsedMailBody>()
                var fetched = 0
                for (summary in summaries) {
                    if (fetched >= prefetchBodyCount) break
                    if (summary.uid in existingBodyLoadedUids) continue
                    val msg = messageByUid[summary.uid] ?: continue
                    runCatching {
                        val parsed = parseMessageBody(msg)
                        prefetchedBodies[summary.localId] = parsed
                        fetched++
                    }
                }

                FolderSyncResult(
                    folderPath = folder.remotePath,
                    uidValidity = uidValidity,
                    totalRemoteCount = total,
                    remoteWindowUids = windowUids,
                    syncedSummaries = summaries,
                    prefetchedBodies = prefetchedBodies
                )
            } finally {
                if (remoteFolder.isOpen) runCatching { remoteFolder.close(false) }
            }
        }
    }

    fun fetchMessageBody(
        account: MailAccount,
        password: String,
        folderPath: String,
        uid: Long
    ): ParsedMailBody {
        ensureMailcap()
        return withImapStore(account.imap, password, isOAuth(account)) { store ->
            val remoteFolder = store.getFolder(folderPath) as? IMAPFolder
                ?: throw MessagingException("无法打开文件夹：$folderPath")
            try {
                remoteFolder.open(Folder.READ_ONLY)
                val msg = remoteFolder.getMessageByUID(uid)
                    ?: throw MessagingException("此邮件已不在服务器上。")
                parseMessageBody(msg)
            } finally {
                if (remoteFolder.isOpen) runCatching { remoteFolder.close(false) }
            }
        }
    }

    fun downloadAttachment(
        account: MailAccount,
        password: String,
        folderPath: String,
        uid: Long,
        attachmentIndex: Int
    ): DownloadedAttachment {
        ensureMailcap()
        return withImapStore(account.imap, password, isOAuth(account)) { store ->
            val remoteFolder = store.getFolder(folderPath) as? IMAPFolder
                ?: throw MessagingException("无法打开文件夹：$folderPath")
            try {
                remoteFolder.open(Folder.READ_ONLY)
                val msg = remoteFolder.getMessageByUID(uid)
                    ?: throw MessagingException("此邮件已不在服务器上。")
                val collector = BodyCollector()
                collectParts(msg, collector)
                val realFiles = filterRealAttachments(collector)
                val target = realFiles.getOrNull(attachmentIndex)
                    ?: throw MessagingException("未找到该附件。")
                val bytes = readPartBytes(target.part)
                DownloadedAttachment(
                    name = target.name,
                    mimeType = target.mimeType,
                    bytes = bytes
                )
            } finally {
                if (remoteFolder.isOpen) runCatching { remoteFolder.close(false) }
            }
        }
    }

    fun setFlag(
        account: MailAccount,
        password: String,
        folderPath: String,
        uid: Long,
        flag: Flags.Flag,
        enabled: Boolean
    ) {
        ensureMailcap()
        withImapStore(account.imap, password, isOAuth(account)) { store ->
            val remoteFolder = store.getFolder(folderPath) as? IMAPFolder
                ?: throw MessagingException("无法打开文件夹：$folderPath")
            try {
                remoteFolder.open(Folder.READ_WRITE)
                val msg = remoteFolder.getMessageByUID(uid) ?: return@withImapStore
                msg.setFlag(flag, enabled)
            } finally {
                if (remoteFolder.isOpen) runCatching { remoteFolder.close(false) }
            }
        }
    }

    fun deleteMessage(
        account: MailAccount,
        password: String,
        folderPath: String,
        uid: Long,
        trashFolderPath: String?
    ) {
        ensureMailcap()
        withImapStore(account.imap, password, isOAuth(account)) { store ->
            val src = store.getFolder(folderPath) as? IMAPFolder
                ?: throw MessagingException("无法打开文件夹：$folderPath")
            try {
                src.open(Folder.READ_WRITE)
                val msg = src.getMessageByUID(uid) ?: return@withImapStore
                if (!trashFolderPath.isNullOrBlank() && !trashFolderPath.equals(folderPath, ignoreCase = true)) {
                    runCatching {
                        val dst = store.getFolder(trashFolderPath)
                        if (dst.exists()) {
                            src.copyMessages(arrayOf(msg), dst)
                        }
                    }
                }
                msg.setFlag(Flags.Flag.DELETED, true)
                src.expunge()
            } finally {
                if (src.isOpen) runCatching { src.close(true) }
            }
        }
    }

    fun sendMail(
        account: MailAccount,
        password: String,
        request: OutgoingMailRequest,
        sentFolderPath: String?
    ) {
        ensureMailcap()
        val oauth = isOAuth(account)
        val smtp = account.smtp
            ?: throw IllegalStateException("还没配置发件服务器（SMTP），请到「邮箱账号」补充。")
        smtp.validateSecurity()?.let { throw IllegalArgumentException(it) }

        val toList = MailRecipientParser.parseList(request.to).getOrThrow()
        val ccList = MailRecipientParser.parseList(request.cc).getOrThrow()
        if (toList.isEmpty() && ccList.isEmpty()) {
            throw IllegalArgumentException("请至少填写一位有效的收件人邮箱。")
        }

        val session = buildSmtpSession(smtp, oauth)
        val mime = MimeMessage(session).apply {
            val senderName = account.senderHeaderName
            setFrom(
                if (senderName.isNotBlank()) {
                    InternetAddress(account.address, senderName, "UTF-8")
                } else {
                    InternetAddress(account.address)
                }
            )
            if (toList.isNotEmpty()) {
                setRecipients(
                    Message.RecipientType.TO,
                    toList.map { a ->
                        if (a.displayName != null) InternetAddress(a.email, a.displayName, "UTF-8")
                        else InternetAddress(a.email)
                    }.toTypedArray()
                )
            }
            if (ccList.isNotEmpty()) {
                setRecipients(
                    Message.RecipientType.CC,
                    ccList.map { a ->
                        if (a.displayName != null) InternetAddress(a.email, a.displayName, "UTF-8")
                        else InternetAddress(a.email)
                    }.toTypedArray()
                )
            }
            setSubject(request.subject, "UTF-8")
            sentDate = Date()
            request.inReplyTo?.trim()?.takeIf { it.isNotEmpty() }?.let { raw ->
                val bracketed = "<${raw.trim('<', '>')}>"
                setHeader("In-Reply-To", bracketed)
                val refs = buildString {
                    request.references?.trim()?.takeIf { it.isNotEmpty() }?.let {
                        append(it)
                        append(' ')
                    }
                    if (!contains(bracketed)) append(bracketed)
                }.trim()
                if (refs.isNotEmpty()) setHeader("References", refs)
            }

            if (request.attachments.isEmpty()) {
                setText(request.textBody, "UTF-8", "plain")
            } else {
                val mixed = MimeMultipart("mixed")
                val textPart = MimeBodyPart().apply {
                    setText(request.textBody, "UTF-8", "plain")
                }
                mixed.addBodyPart(textPart)
                for (att in request.attachments) {
                    val filePart = MimeBodyPart().apply {
                        dataHandler = DataHandler(ByteArrayDataSource(att.bytes, att.mimeType))
                        fileName = MimeUtility.encodeText(att.name, "UTF-8", null)
                        disposition = Part.ATTACHMENT
                    }
                    mixed.addBodyPart(filePart)
                }
                setContent(mixed)
            }
            saveChanges()
        }

        val protocol = if (smtp.security == MailSecurity.TLS) "smtps" else "smtp"
        val transport: Transport = session.getTransport(protocol)
        try {
            val user = smtp.username.ifBlank { account.address }
            transport.connect(smtp.host.trim(), smtp.port, user, password)
            transport.sendMessage(mime, mime.allRecipients)
        } catch (e: Exception) {
            throw MessagingException(explainError(smtp.host, e, isSmtp = true, oauth = oauth), e)
        } finally {
            runCatching { transport.close() }
        }

        // Generic IMAP servers may not auto-file SMTP sent copies; QQ/NetEase/139 auto-save via SMTP.
        if (account.provider == MailProviderKind.GENERIC && !sentFolderPath.isNullOrBlank()) {
            runCatching {
                withImapStore(account.imap, password, oauth) { store ->
                    val sentFolder = store.getFolder(sentFolderPath)
                    if (sentFolder.exists()) {
                        mime.setFlag(Flags.Flag.SEEN, true)
                        sentFolder.appendMessages(arrayOf(mime))
                    }
                }
            }
        }
    }

    private fun verifySmtp(smtp: MailServerSettings, password: String, oauth: Boolean) {
        val session = buildSmtpSession(smtp, oauth)
        val protocol = if (smtp.security == MailSecurity.TLS) "smtps" else "smtp"
        val transport = session.getTransport(protocol)
        try {
            transport.connect(smtp.host.trim(), smtp.port, smtp.username, password)
        } catch (e: Exception) {
            throw MessagingException(explainError(smtp.host, e, isSmtp = true, oauth = oauth), e)
        } finally {
            runCatching { transport.close() }
        }
    }

    private fun isOAuth(account: MailAccount): Boolean =
        MailProviderKind.requiresOAuth(account.provider)

    private fun <T> withImapStore(
        imap: MailServerSettings,
        password: String,
        oauth: Boolean = false,
        block: (Store) -> T
    ): T {
        val props = buildImapProperties(imap, oauth)
        val session = Session.getInstance(props)
        val protocol = if (imap.security == MailSecurity.TLS) "imaps" else "imap"
        val store = session.getStore(protocol)
        try {
            store.connect(imap.host.trim(), imap.port, imap.username, password)
            if (store is IMAPStore && !imap.isOnThisComputer()) {
                val shouldIdentify = MailPresets.needsImapId(imap.host) ||
                    runCatching { store.hasCapability("ID") }.getOrDefault(false)
                if (shouldIdentify) {
                    runCatching {
                        store.id(
                            mapOf(
                                "name" to "LiteMail",
                                "version" to BuildConfig.VERSION_NAME,
                                "vendor" to "LiteMail",
                                "support-email" to "xiaoqi20119@foxmail.com"
                            )
                        )
                    }
                }
            }
            return block(store)
        } catch (e: Exception) {
            throw MessagingException(explainError(imap.host, e, isSmtp = false, oauth = oauth), e)
        } finally {
            runCatching { store.close() }
        }
    }

    private fun buildImapProperties(imap: MailServerSettings, oauth: Boolean): Properties {
        val proto = if (imap.security == MailSecurity.TLS) "imaps" else "imap"
        return Properties().apply {
            put("mail.store.protocol", proto)
            put("mail.$proto.host", imap.host.trim())
            put("mail.$proto.port", imap.port.toString())
            put("mail.$proto.connectiontimeout", CONNECT_TIMEOUT_MS)
            put("mail.$proto.timeout", IO_TIMEOUT_MS)
            put("mail.$proto.writetimeout", IO_TIMEOUT_MS)
            put("mail.$proto.peek", "true")
            put("mail.imap.peek", "true")
            put("mail.imaps.peek", "true")
            put("mail.mime.address.strict", "false")
            put("mail.mime.decodetext.strict", "false")
            put("mail.mime.ignoreunknownencoding", "true")
            if (oauth) {
                // Outlook / Microsoft 365 只能使用 XOAUTH2，password 传入的是 access_token
                put("mail.$proto.auth.mechanisms", "XOAUTH2")
                put("mail.$proto.auth.xoauth2.disable", "false")
            }
            when (imap.security) {
                MailSecurity.TLS -> {
                    put("mail.$proto.ssl.enable", "true")
                    put("mail.$proto.ssl.checkserveridentity", "true")
                    put("mail.$proto.ssl.protocols", "TLSv1.2 TLSv1.3")
                }
                MailSecurity.STARTTLS -> {
                    put("mail.$proto.starttls.enable", "true")
                    put("mail.$proto.starttls.required", "true")
                    put("mail.$proto.ssl.checkserveridentity", "true")
                    put("mail.$proto.ssl.protocols", "TLSv1.2 TLSv1.3")
                }
                MailSecurity.NONE -> Unit
            }
        }
    }

    private fun buildSmtpSession(smtp: MailServerSettings, oauth: Boolean): Session {
        val proto = if (smtp.security == MailSecurity.TLS) "smtps" else "smtp"
        val props = Properties().apply {
            put("mail.transport.protocol", proto)
            put("mail.$proto.host", smtp.host.trim())
            put("mail.$proto.port", smtp.port.toString())
            put("mail.$proto.auth", "true")
            if (oauth) {
                put("mail.$proto.auth.mechanisms", "XOAUTH2")
                put("mail.$proto.auth.xoauth2.disable", "false")
            }
            put("mail.$proto.connectiontimeout", CONNECT_TIMEOUT_MS)
            put("mail.$proto.timeout", IO_TIMEOUT_MS)
            put("mail.$proto.writetimeout", IO_TIMEOUT_MS)
            when (smtp.security) {
                MailSecurity.TLS -> {
                    put("mail.$proto.ssl.enable", "true")
                    put("mail.$proto.ssl.checkserveridentity", "true")
                    put("mail.$proto.ssl.protocols", "TLSv1.2 TLSv1.3")
                }
                MailSecurity.STARTTLS -> {
                    put("mail.$proto.starttls.enable", "true")
                    put("mail.$proto.starttls.required", "true")
                    put("mail.$proto.ssl.checkserveridentity", "true")
                    put("mail.$proto.ssl.protocols", "TLSv1.2 TLSv1.3")
                }
                MailSecurity.NONE -> Unit
            }
        }
        return Session.getInstance(props)
    }

    private fun toMessageSummary(
        account: MailAccount,
        folder: MailFolder,
        uid: Long,
        msg: Message
    ): MailMessageSummary {
        val fromAddr = runCatching { msg.from?.firstOrNull() }.getOrNull()
        val (fromName, fromEmail) = if (fromAddr != null) {
            parseAddressPair(fromAddr)
        } else {
            parseRawFromHeader(runCatching { msg.getHeader("From")?.firstOrNull() }.getOrNull())
        }
        val toList = formatAddressList(runCatching { msg.getRecipients(Message.RecipientType.TO) }.getOrNull())
        val ccList = formatAddressList(runCatching { msg.getRecipients(Message.RecipientType.CC) }.getOrNull())
        val rawSubject = runCatching { msg.subject }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: runCatching { msg.getHeader("Subject")?.firstOrNull() }.getOrNull().orEmpty()
        val subject = decodeHeaderText(rawSubject).trim()
        val sentAt = runCatching { (msg.receivedDate ?: msg.sentDate)?.time }.getOrNull()
            ?: parseRawDateHeader(runCatching { msg.getHeader("Date")?.firstOrNull() }.getOrNull())
            ?: 0L
        val flags = runCatching { msg.flags }.getOrNull()
        val unread = flags?.contains(Flags.Flag.SEEN) != true
        val starred = flags?.contains(Flags.Flag.FLAGGED) == true
        val contentType = runCatching { msg.contentType }.getOrNull().orEmpty().lowercase(Locale.ROOT)
        val maybeAttach = contentType.contains("multipart/mixed")
        val msgId = runCatching { msg.getHeader("Message-ID")?.firstOrNull() }.getOrNull()
        val inReplyTo = runCatching { msg.getHeader("In-Reply-To")?.firstOrNull() }.getOrNull()
        val refs = runCatching { msg.getHeader("References")?.firstOrNull() }.getOrNull()

        return MailMessageSummary(
            localId = MailPresets.makeLocalId(account.id, folder.remotePath, uid),
            accountId = account.id,
            accountLabel = account.uiLabel,
            accountAddress = account.address,
            accountTag = account.shortTag,
            folderPath = folder.remotePath,
            folderRole = folder.role,
            folderName = folder.displayName,
            uid = uid,
            fromName = fromName,
            fromAddress = fromEmail,
            toList = toList,
            ccList = ccList,
            subject = subject,
            snippet = "",
            sentAtMillis = sentAt,
            unread = unread,
            starred = starred,
            hasAttachments = maybeAttach,
            attachmentsCount = if (maybeAttach) 1 else 0,
            messageIdHeader = msgId,
            inReplyTo = inReplyTo,
            referencesHeader = refs,
            bodyLoaded = false
        )
    }

    private data class CandidateFilePart(
        val name: String,
        val mimeType: String,
        val size: Long,
        val contentId: String?,
        val part: Part
    )

    private class BodyCollector {
        val plainParts = mutableListOf<String>()
        val htmlParts = mutableListOf<String>()
        val fileParts = mutableListOf<CandidateFilePart>()
    }

    private fun parseMessageBody(part: Part): ParsedMailBody {
        val collector = BodyCollector()
        collectParts(part, collector)

        val rawPlain = collector.plainParts.joinToString("\n\n").trim()
        val rawHtml = collector.htmlParts.joinToString("\n").trim().takeIf { it.isNotEmpty() }
        var sanitizedHtml = rawHtml?.let { MailHtmlSanitizer.sanitizeHtml(it) }

        val realFiles = filterRealAttachments(collector)

        // Inline cid: images referenced inside HTML
        if (sanitizedHtml != null) {
            var workingHtml: String = sanitizedHtml
            var remainingBudget = INLINE_IMAGE_BUDGET_BYTES
            for (candidate in collector.fileParts) {
                val cid = candidate.contentId?.trim('<', '>')?.takeIf { it.isNotEmpty() } ?: continue
                if (!candidate.mimeType.startsWith("image/", ignoreCase = true)) continue
                if (!htmlReferencesCid(workingHtml, cid)) continue
                val bytes = runCatching { readPartBytes(candidate.part) }.getOrNull() ?: continue
                if (bytes.size > remainingBudget) continue
                remainingBudget -= bytes.size
                val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                val dataUri = "data:${candidate.mimeType};base64,$b64"
                workingHtml = replaceCidReferences(workingHtml, cid, dataUri)
            }
            sanitizedHtml = workingHtml
        }

        val effectivePlain = rawPlain.ifBlank {
            sanitizedHtml?.let { MailHtmlSanitizer.htmlToPlainText(it).trim() }.orEmpty()
        }
        val preview = MailHtmlSanitizer.extractPreview(rawPlain, sanitizedHtml)
        val attachmentMetas = realFiles.mapIndexed { idx, file ->
            MailAttachmentMeta(
                index = idx,
                name = file.name,
                mimeType = file.mimeType,
                size = file.size
            )
        }
        return ParsedMailBody(
            plainBody = effectivePlain,
            htmlBody = sanitizedHtml,
            snippet = preview,
            attachments = attachmentMetas
        )
    }

    private fun filterRealAttachments(collector: BodyCollector): List<CandidateFilePart> {
        val rawHtml = collector.htmlParts.joinToString("\n")
        return collector.fileParts.filter { file ->
            val cid = file.contentId?.trim('<', '>')?.takeIf { it.isNotEmpty() }
            val isInlineShownImage = cid != null &&
                file.mimeType.startsWith("image/", ignoreCase = true) &&
                htmlReferencesCid(rawHtml, cid)
            !isInlineShownImage
        }
    }

    /**
     * 判断 HTML 是否引用了某个 Content-ID。兼容大小写、URL 编码的 @，并用负向前瞻
     * 避免把 cid:logoImage 误匹配到 cid:logoImage1 的前缀上。
     */
    private fun htmlReferencesCid(html: String, cid: String): Boolean {
        if (cid.isBlank()) return false
        return cidVariants(cid).any { variant ->
            cidPattern(variant).containsMatchIn(html)
        }
    }

    private fun replaceCidReferences(html: String, cid: String, replacement: String): String {
        var out = html
        for (variant in cidVariants(cid)) {
            out = cidPattern(variant).replace(out) { replacement }
        }
        return out
    }

    private fun cidVariants(cid: String): List<String> {
        val encodedAt = cid.replace("@", "%40")
        return if (encodedAt == cid) listOf(cid) else listOf(cid, encodedAt)
    }

    private fun cidPattern(cid: String): Regex =
        Regex("cid:" + Regex.escape(cid) + "(?![A-Za-z0-9._@%\\-])", RegexOption.IGNORE_CASE)

    private fun collectParts(part: Part, collector: BodyCollector) {
        val mime = runCatching { ContentType(part.contentType).baseType.lowercase(Locale.ROOT) }
            .getOrDefault("application/octet-stream")
        val disposition = runCatching { part.disposition }.getOrNull()?.lowercase(Locale.ROOT)
        val rawFileName = runCatching { part.fileName }.getOrNull()?.let { decodeHeaderText(it) }
        val contentId = runCatching { part.getHeader("Content-ID")?.firstOrNull() }.getOrNull()

        if (mime.startsWith("multipart/")) {
            val content = runCatching { part.content }.getOrNull()
            if (content is Multipart) {
                for (i in 0 until content.count) {
                    collectParts(content.getBodyPart(i), collector)
                }
            }
            return
        }

        val isAttachment = disposition == Part.ATTACHMENT ||
            (!rawFileName.isNullOrBlank() && mime != "text/plain" && mime != "text/html") ||
            (disposition == Part.INLINE && mime.startsWith("image/")) ||
            // 很多邮件的内联图片只有 Content-ID，没有 Content-Disposition/filename，
            // 之前会被漏收，导致 HTML 里的 cid: 引用变成裂图
            (contentId != null && mime.startsWith("image/", ignoreCase = true))

        if (!isAttachment && mime == "text/plain") {
            readTextPart(part).takeIf { it.isNotBlank() }?.let { collector.plainParts += it }
            return
        }
        if (!isAttachment && mime == "text/html") {
            readTextPart(part).takeIf { it.isNotBlank() }?.let { collector.htmlParts += it }
            return
        }
        if (isAttachment || !rawFileName.isNullOrBlank()) {
            val size = runCatching { part.size.toLong() }.getOrDefault(0L).coerceAtLeast(0L)
            collector.fileParts += CandidateFilePart(
                name = rawFileName?.takeIf { it.isNotBlank() } ?: "attachment",
                mimeType = mime,
                size = size,
                contentId = contentId,
                part = part
            )
        }
    }

    private fun readTextPart(part: Part): String {
        return runCatching {
            val charsetName = runCatching {
                ContentType(part.contentType).getParameter("charset")
            }.getOrNull()
            val charset = resolveCharset(charsetName)
            part.inputStream.use { input ->
                val bytes = readStreamLimited(input, maxBytes = 4 * 1024 * 1024)
                String(bytes, charset)
            }
        }.getOrElse {
            runCatching { part.content?.toString().orEmpty() }.getOrDefault("")
        }
    }

    private fun readPartBytes(part: Part): ByteArray =
        part.inputStream.use { readStreamLimited(it, maxBytes = 32 * 1024 * 1024) }

    private fun readStreamLimited(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            val toWrite = minOf(read, maxBytes - total)
            if (toWrite > 0) {
                out.write(buf, 0, toWrite)
                total += toWrite
            }
            if (total >= maxBytes) break
        }
        return out.toByteArray()
    }

    private fun resolveCharset(rawName: String?): Charset {
        val cleaned = rawName?.trim()?.trim('"')?.lowercase(Locale.ROOT).orEmpty()
        val normalized = when (cleaned) {
            "", "us-ascii" -> "UTF-8"
            "gb2312", "gb_2312", "gb_2312-80", "gbk", "x-gbk", "cp936", "ms936" -> "GB18030"
            else -> cleaned
        }
        return runCatching { Charset.forName(normalized) }.getOrDefault(Charsets.UTF_8)
    }

    private fun parseRawFromHeader(rawHeader: String?): Pair<String, String> {
        val decoded = decodeHeaderText(rawHeader.orEmpty()).trim()
        if (decoded.isEmpty()) return "" to ""
        val parsed = MailRecipientParser.parseOne(decoded)
        if (parsed != null) {
            return (parsed.displayName?.trim()?.ifEmpty { parsed.email } ?: parsed.email) to parsed.email
        }
        val emailMatch = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}").find(decoded)?.value.orEmpty()
        val cleanName = decoded
            .replace(emailMatch, "")
            .replace(Regex("[<>\"']"), "")
            .trim()
        return cleanName.ifEmpty { emailMatch.ifEmpty { decoded } } to emailMatch
    }

    private fun parseRawDateHeader(rawDate: String?): Long? {
        val trimmed = rawDate?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { MailDateFormat().parse(trimmed)?.time }.getOrNull()
    }

    private fun parseAddressPair(address: Address?): Pair<String, String> {
        if (address == null) return "" to ""
        return if (address is InternetAddress) {
            val email = address.address.orEmpty().trim()
            val personal = decodeHeaderText(address.personal.orEmpty()).trim()
            personal.ifEmpty { email } to email
        } else {
            val text = decodeHeaderText(address.toString()).trim()
            text to text
        }
    }

    private fun formatAddressList(addresses: Array<Address>?): String {
        if (addresses.isNullOrEmpty()) return ""
        return addresses.joinToString(", ") { addr ->
            val (name, email) = parseAddressPair(addr)
            if (name.isNotBlank() && !name.equals(email, ignoreCase = true)) "$name <$email>" else email
        }
    }

    private fun decodeHeaderText(raw: String): String {
        if (raw.isBlank()) return ""
        return runCatching { MimeUtility.decodeText(raw) }.getOrDefault(raw)
    }

    internal fun explainError(host: String, error: Throwable, isSmtp: Boolean, oauth: Boolean = false): String {
        val serverKind = if (isSmtp) "发件服务器" else "收件服务器"
        val rawMsg = generateSequence(error) { it.cause }
            .mapNotNull { it.message?.trim()?.takeIf { msg -> msg.isNotEmpty() } }
            .distinct()
            .joinToString(" | ")
        val lower = rawMsg.lowercase(Locale.ROOT)
        return when {
            oauth && (error is AuthenticationFailedException ||
                lower.contains("authentication") ||
                lower.contains("xoauth2") ||
                lower.contains("login fail") ||
                lower.contains("535")) -> {
                val detail = rawMsg.take(200)
                if (detail.isNotBlank()) {
                    "Outlook ${serverKind}认证失败：$detail"
                } else {
                    "Outlook ${serverKind}认证失败，请确认授权账号、IMAP 开关及权限。"
                }
            }
            lower.contains("unsafe login") ->
                "网易邮箱拒绝登录（Unsafe Login）。请确认已开启 IMAP/SMTP，并填写网页版生成的授权密码。"
            error is AuthenticationFailedException ||
                lower.contains("authentication") ||
                lower.contains("login fail") ||
                lower.contains("535") ||
                lower.contains("invalid credentials") ->
                "${serverKind}认证失败：请检查邮箱地址与授权码/密码（QQ、网易、139 邮箱需使用授权码而非登录密码）。"
            error is UnknownHostException || lower.contains("unknownhost") || lower.contains("unable to resolve host") ->
                "无法解析${serverKind} $host，请检查服务器地址与网络连接。"
            error is SocketTimeoutException || lower.contains("timed out") || lower.contains("timeout") ->
                "连接${serverKind} $host 超时，请检查网络、端口或加密方式。"
            error is SSLException || lower.contains("ssl") || lower.contains("handshake") || lower.contains("certificate") ->
                "与${serverKind} $host 建立加密连接失败，请确认端口与加密方式（TLS 常用 993/465，STARTTLS 常用 143/587）。"
            rawMsg.isNotBlank() ->
                "${serverKind}操作失败：${rawMsg.take(180)}"
            else ->
                "${serverKind}连接失败，请稍后重试。"
        }
    }
}
