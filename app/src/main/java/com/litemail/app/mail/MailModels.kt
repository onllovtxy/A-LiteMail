package com.litemail.app.mail

import android.util.Base64
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

enum class MailSecurity(val key: String, val label: String) {
    TLS("tls", "SSL / TLS"),
    STARTTLS("starttls", "STARTTLS"),
    NONE("none", "无加密（仅本机）");

    companion object {
        fun fromKey(key: String?): MailSecurity =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: TLS
    }
}

enum class MailProviderKind(val key: String, val label: String, val shortBadge: String) {
    QQ("qq", "QQ 邮箱", "QQ"),
    NETEASE("netease", "网易邮箱", "网易"),
    MAIL139("mail139", "139 邮箱", "139"),
    OUTLOOK("outlook", "Outlook 邮箱", "Outlook"),
    GENERIC("imap", "通用 IMAP", "IMAP");

    companion object {
        fun fromKey(key: String?): MailProviderKind =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: GENERIC

        /** Outlook / Microsoft 365 已停用基本认证，只能走 Microsoft OAuth（XOAUTH2）。 */
        fun requiresOAuth(kind: MailProviderKind): Boolean = kind == OUTLOOK
    }
}

data class MailServerSettings(
    val host: String,
    val port: Int,
    val security: MailSecurity = MailSecurity.TLS,
    val username: String = ""
) {
    fun isOnThisComputer(): Boolean = MailPresets.isOnThisComputer(host)

    fun validateSecurity(): String? {
        if (host.trim().isEmpty()) return "服务器地址不能为空。"
        if (port !in 1..65535) return "端口需在 1 到 65535 之间"
        if (security == MailSecurity.NONE && !isOnThisComputer()) {
            return "LiteMail 仅允许加密连接至 ${host.trim()}，“无加密”只用于本机测试服务器"
        }
        return null
    }
}

data class MailAccount(
    val id: String = UUID.randomUUID().toString(),
    val address: String,
    val displayName: String = "",
    val alias: String = "",
    val provider: MailProviderKind = MailProviderKind.GENERIC,
    val imap: MailServerSettings,
    val smtp: MailServerSettings? = null,
    val sortOrder: Int = 0,
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    /** 账号信息最后修改时间（毫秒），用于多端同步时判定新旧；老数据缺省时回退到 createdAt。 */
    val updatedAt: Long = createdAt
) {
    val uiLabel: String
        get() = alias.trim().ifEmpty { address.trim() }

    val senderHeaderName: String
        get() = displayName.trim().ifEmpty { alias.trim() }

    val shortTag: String
        get() {
            val raw = alias.trim()
            if (raw.isNotEmpty()) return raw.take(6)
            val local = address.substringBefore('@')
            val domain = address.substringAfter('@', "").substringBefore('.')
            return when {
                domain.equals("qq", true) -> "QQ"
                domain.equals("foxmail", true) -> "Foxmail"
                domain in setOf("163", "126", "yeah", "188") -> domain
                domain == "139" || domain == "10086" -> "139"
                domain in setOf("outlook", "hotmail", "live", "msn") -> "Outlook"
                local.isNotEmpty() -> local.take(6)
                else -> provider.shortBadge
            }
        }
}

enum class MailFolderRole(val key: String, val label: String, val sortWeight: Int) {
    INBOX("inbox", "收件箱", 0),
    SENT("sent", "已发送", 1),
    DRAFTS("drafts", "草稿箱", 2),
    TRASH("trash", "已删除", 3),
    JUNK("junk", "垃圾邮件", 4),
    ARCHIVE("archive", "归档", 5),
    CUSTOM("custom", "文件夹", 6);

    companion object {
        fun fromKey(key: String?): MailFolderRole =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: CUSTOM
    }
}

data class MailFolder(
    val id: String,
    val accountId: String,
    val remotePath: String,
    val name: String,
    val role: MailFolderRole,
    val uidValidity: Long = 0L,
    val unreadCount: Int = 0
) {
    val displayName: String
        get() = when (role) {
            MailFolderRole.INBOX -> "收件箱"
            MailFolderRole.SENT -> "已发送"
            MailFolderRole.DRAFTS -> "草稿箱"
            MailFolderRole.TRASH -> "已删除"
            MailFolderRole.JUNK -> "垃圾邮件"
            MailFolderRole.ARCHIVE -> "归档"
            MailFolderRole.CUSTOM -> name.ifBlank { remotePath }
        }
}

data class MailAttachmentMeta(
    val index: Int,
    val name: String,
    val mimeType: String,
    val size: Long
) {
    val formattedSize: String get() = MailPresets.formatFileSize(size)
}

data class MailReplyRecord(
    val text: String,
    val timestampMillis: Long
)

data class MailMessageSummary(
    val localId: String,
    val accountId: String,
    val accountLabel: String,
    val accountAddress: String,
    val accountTag: String,
    val folderPath: String,
    val folderRole: MailFolderRole,
    val folderName: String,
    val uid: Long,
    val fromName: String,
    val fromAddress: String,
    val toList: String,
    val ccList: String,
    val subject: String,
    val snippet: String,
    val sentAtMillis: Long,
    val unread: Boolean,
    val starred: Boolean,
    val hasAttachments: Boolean,
    val attachmentsCount: Int,
    val messageIdHeader: String? = null,
    val inReplyTo: String? = null,
    val referencesHeader: String? = null,
    val bodyLoaded: Boolean = false,
    val remoteId: String? = null
) {
    val displaySender: String
        get() = fromName.trim().ifEmpty { fromAddress.trim().ifEmpty { "未知发件人" } }

    val displaySubject: String
        get() = subject.trim().ifEmpty { "（无主题）" }

    val initials: String
        get() {
            val s = displaySender.trim()
            if (s.isEmpty()) return "?"
            val first = s[0]
            if (first.code > 127) return first.toString()
            val parts = s.split(Regex("[\\s._@-]+")).filter { it.isNotBlank() }
            return when {
                parts.size >= 2 -> "${parts[0][0]}${parts[1][0]}".uppercase(Locale.ROOT)
                else -> s.take(2).uppercase(Locale.ROOT)
            }
        }
}

data class MailMessageDetail(
    val summary: MailMessageSummary,
    val plainBody: String,
    val htmlBody: String?,
    val attachments: List<MailAttachmentMeta>,
    val quickReplies: List<MailReplyRecord>
)

data class OutgoingAttachment(
    val name: String,
    val mimeType: String,
    val bytes: ByteArray
) {
    val formattedSize: String get() = MailPresets.formatFileSize(bytes.size.toLong())

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OutgoingAttachment) return false
        return name == other.name && mimeType == other.mimeType && bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

data class OutgoingMailRequest(
    val accountId: String,
    val to: String,
    val cc: String = "",
    val subject: String,
    val textBody: String,
    val inReplyTo: String? = null,
    val references: String? = null,
    val attachments: List<OutgoingAttachment> = emptyList()
)

enum class MailFilter(val key: String, val label: String) {
    ALL("all", "全部"),
    UNREAD("unread", "未读"),
    STARRED("starred", "星标"),
    ATTACHMENTS("attachments", "附件")
}

data class MailPresetConfig(
    val imapHost: String,
    val imapPort: Int,
    val imapSecurity: MailSecurity,
    val smtpHost: String,
    val smtpPort: Int,
    val smtpSecurity: MailSecurity
)

object MailPresets {
    private val NETEASE_DOMAINS = setOf(
        "163.com", "126.com", "yeah.net", "vip.163.com", "vip.126.com", "188.com"
    )
    private val QQ_DOMAINS = setOf("qq.com", "foxmail.com", "vip.qq.com")
    private val MAIL139_DOMAINS = setOf("139.com", "10086.cn")
    private val OUTLOOK_DOMAINS = setOf("outlook.com", "hotmail.com", "live.com", "msn.com")
    private val LOOPBACK_IPV4 = Regex("^127(\\.(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)){3}$")

    fun domainOf(address: String): String =
        address.trim().substringAfter('@', "").lowercase(Locale.ROOT)

    fun isQqAddress(address: String): Boolean = domainOf(address) in QQ_DOMAINS
    fun isNeteaseAddress(address: String): Boolean = domainOf(address) in NETEASE_DOMAINS
    fun is139Address(address: String): Boolean = domainOf(address) in MAIL139_DOMAINS
    fun isOutlookAddress(address: String): Boolean = domainOf(address) in OUTLOOK_DOMAINS

    fun detectProviderKind(address: String): MailProviderKind? = when {
        isQqAddress(address) -> MailProviderKind.QQ
        isNeteaseAddress(address) -> MailProviderKind.NETEASE
        is139Address(address) -> MailProviderKind.MAIL139
        isOutlookAddress(address) -> MailProviderKind.OUTLOOK
        else -> null
    }

    fun isOnThisComputer(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]").lowercase(Locale.ROOT)
        if (h == "localhost") return true
        if (LOOPBACK_IPV4.matches(h)) return true
        if (h == "::1" || h == "0:0:0:0:0:0:0:1" || h == "0000:0000:0000:0000:0000:0000:0000:0001") {
            return true
        }
        return false
    }

    fun defaultPort(protocol: String, security: MailSecurity): Int = when (protocol.lowercase(Locale.ROOT)) {
        "imap" -> when (security) {
            MailSecurity.TLS -> 993
            MailSecurity.STARTTLS, MailSecurity.NONE -> 143
        }
        else -> when (security) {
            MailSecurity.TLS -> 465
            MailSecurity.STARTTLS -> 587
            MailSecurity.NONE -> 25
        }
    }

    fun guessHost(address: String, prefix: String): String {
        val domain = domainOf(address)
        if (domain.isEmpty()) return ""
        return when (domain) {
            "foxmail.com", "vip.qq.com" -> "$prefix.qq.com"
            "10086.cn" -> "$prefix.139.com"
            in OUTLOOK_DOMAINS -> if (prefix == "imap") "outlook.office365.com" else "smtp-mail.outlook.com"
            else -> "$prefix.$domain"
        }
    }

    fun resolvePreset(kind: MailProviderKind, address: String): MailPresetConfig? = when (kind) {
        MailProviderKind.QQ -> MailPresetConfig(
            imapHost = "imap.qq.com",
            imapPort = 993,
            imapSecurity = MailSecurity.TLS,
            smtpHost = "smtp.qq.com",
            smtpPort = 465,
            smtpSecurity = MailSecurity.TLS
        )
        MailProviderKind.NETEASE -> {
            val domain = domainOf(address)
            val hostDomain = if (domain in NETEASE_DOMAINS) domain else "163.com"
            MailPresetConfig(
                imapHost = "imap.$hostDomain",
                imapPort = 993,
                imapSecurity = MailSecurity.TLS,
                smtpHost = "smtp.$hostDomain",
                smtpPort = 465,
                smtpSecurity = MailSecurity.TLS
            )
        }
        MailProviderKind.MAIL139 -> MailPresetConfig(
            imapHost = "imap.139.com",
            imapPort = 993,
            imapSecurity = MailSecurity.TLS,
            smtpHost = "smtp.139.com",
            smtpPort = 465,
            smtpSecurity = MailSecurity.TLS
        )
        MailProviderKind.OUTLOOK -> MailPresetConfig(
            imapHost = "outlook.office365.com",
            imapPort = 993,
            imapSecurity = MailSecurity.TLS,
            smtpHost = "smtp-mail.outlook.com",
            smtpPort = 587,
            smtpSecurity = MailSecurity.STARTTLS
        )
        MailProviderKind.GENERIC -> null
    }

    fun webmailUrl(kind: MailProviderKind, address: String): String = when (kind) {
        MailProviderKind.QQ -> "https://mail.qq.com"
        MailProviderKind.MAIL139 -> "https://mail.10086.cn"
        MailProviderKind.NETEASE -> when (domainOf(address)) {
            "126.com" -> "https://mail.126.com"
            "yeah.net" -> "https://mail.yeah.net"
            "vip.163.com" -> "https://vip.163.com"
            "vip.126.com" -> "https://vip.126.com"
            "188.com" -> "https://www.188.com"
            else -> "https://mail.163.com"
        }
        MailProviderKind.OUTLOOK -> "https://outlook.live.com/mail/"
        MailProviderKind.GENERIC -> ""
    }

    /**
     * Ported from OpenWren `imap.rs`: NetEase & Coremail servers reject SELECT with
     * "Unsafe Login" unless the client identifies itself via RFC 2971 IMAP ID after login.
     */
    fun needsImapId(host: String, greeting: String = ""): Boolean {
        val h = host.trim().lowercase(Locale.ROOT)
        val isNetease = listOf("163.com", "126.com", "yeah.net", "188.com", "netease.com")
            .any { d -> h == d || h.endsWith(".$d") }
        return isNetease || greeting.lowercase(Locale.ROOT).contains("coremail")
    }

    fun roleFromFolderName(name: String): MailFolderRole = when (name.trim().lowercase(Locale.ROOT)) {
        "inbox", "收件箱" -> MailFolderRole.INBOX
        "drafts", "draft", "草稿", "草稿箱" -> MailFolderRole.DRAFTS
        "sent", "sent items", "sent mail", "sent messages", "已发送", "发件箱" -> MailFolderRole.SENT
        "trash", "deleted items", "deleted messages", "bin", "已删除", "废纸篓", "回收站" -> MailFolderRole.TRASH
        "junk", "spam", "junk email", "junk e-mail", "bulk mail", "垃圾邮件", "垃圾箱" -> MailFolderRole.JUNK
        "archive", "archives", "归档", "归档邮件" -> MailFolderRole.ARCHIVE
        else -> MailFolderRole.CUSTOM
    }

    /**
     * Decodes IMAP modified UTF-7 folder names (RFC 3501 §5.1.3),
     * e.g. "Messages envoy&AOk-s" -> "Messages envoyés", "&ZeVnLIqe-" -> "日本語".
     */
    fun decodeModifiedUtf7(encoded: String): String {
        val out = StringBuilder(encoded.length)
        var i = 0
        while (i < encoded.length) {
            val start = encoded.indexOf('&', i)
            if (start == -1) {
                out.append(encoded, i, encoded.length)
                break
            }
            out.append(encoded, i, start)
            val end = encoded.indexOf('-', start + 1)
            if (end == -1) {
                out.append(encoded, start, encoded.length)
                break
            }
            val code = encoded.substring(start + 1, end)
            if (code.isEmpty()) {
                out.append('&')
            } else {
                val decoded = decodeModifiedUtf7Chunk(code)
                if (decoded != null) {
                    out.append(decoded)
                } else {
                    out.append(encoded, start, end + 1)
                }
            }
            i = end + 1
        }
        return out.toString()
    }

    private fun decodeModifiedUtf7Chunk(code: String): String? {
        return runCatching {
            val std = code.replace(',', '/')
            val padded = when (std.length % 4) {
                2 -> "$std=="
                3 -> "$std="
                else -> std
            }
            val bytes = decodeBase64Flexible(padded) ?: return null
            if (bytes.size < 2 || bytes.size % 2 != 0) return null
            StandardCharsets.UTF_16BE.decode(ByteBuffer.wrap(bytes)).toString().takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun decodeBase64Flexible(input: String): ByteArray? {
        return runCatching {
            java.util.Base64.getDecoder().decode(input)
        }.recoverCatching {
            Base64.decode(input, Base64.DEFAULT)
        }.getOrNull()
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "未知大小"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }

    fun makeLocalId(accountId: String, folderPath: String, uid: Long): String =
        "$accountId|$folderPath|$uid"

    fun makeFolderId(accountId: String, remotePath: String): String =
        "$accountId|$remotePath"
}

object MailRecipientParser {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9.!#$%&'*+/=?^_`{|}~-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$")

    data class ParsedAddress(val displayName: String?, val email: String)

    fun parseList(raw: String): Result<List<ParsedAddress>> {
        val parts = raw.split(',', ';', '，', '；')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val out = mutableListOf<ParsedAddress>()
        for (part in parts) {
            val parsed = parseOne(part)
                ?: return Result.failure(IllegalArgumentException("邮箱格式不对：$part"))
            out += parsed
        }
        return Result.success(out)
    }

    fun parseOne(raw: String): ParsedAddress? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val lt = trimmed.lastIndexOf('<')
        val gt = trimmed.lastIndexOf('>')
        return if (lt >= 0 && gt > lt) {
            val name = trimmed.substring(0, lt).trim().trim('"').takeIf { it.isNotEmpty() }
            val email = trimmed.substring(lt + 1, gt).trim()
            if (EMAIL_REGEX.matches(email)) ParsedAddress(name, email) else null
        } else {
            if (EMAIL_REGEX.matches(trimmed)) ParsedAddress(null, trimmed) else null
        }
    }
}

enum class MailDateGroup(val label: String) {
    TODAY("今天"),
    YESTERDAY("昨天"),
    EARLIER("更早")
}

object MailTimeFormatter {
    private val hhmm = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
    private val mmdd = DateTimeFormatter.ofPattern("MM/dd", Locale.CHINA)
    private val yymmdd = DateTimeFormatter.ofPattern("yy/MM/dd", Locale.CHINA)
    private val mdHm = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.CHINA)
    private val ymdHm = DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm", Locale.CHINA)

    fun dateGroup(timestampMillis: Long, zone: ZoneId = ZoneId.systemDefault()): MailDateGroup {
        if (timestampMillis <= 0L) return MailDateGroup.EARLIER
        val msgDate = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        return when {
            msgDate == today -> MailDateGroup.TODAY
            msgDate == today.minusDays(1) -> MailDateGroup.YESTERDAY
            else -> MailDateGroup.EARLIER
        }
    }

    fun shortTime(timestampMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (timestampMillis <= 0L) return ""
        val zdt = Instant.ofEpochMilli(timestampMillis).atZone(zone)
        val today = LocalDate.now(zone)
        return when {
            zdt.toLocalDate() == today -> zdt.format(hhmm)
            zdt.toLocalDate() == today.minusDays(1) -> "昨天"
            zdt.year == today.year -> zdt.format(mmdd)
            else -> zdt.format(yymmdd)
        }
    }

    fun fullTime(timestampMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (timestampMillis <= 0L) return ""
        val zdt = Instant.ofEpochMilli(timestampMillis).atZone(zone)
        val today = LocalDate.now(zone)
        return when {
            zdt.toLocalDate() == today -> "今天 ${zdt.format(hhmm)}"
            zdt.toLocalDate() == today.minusDays(1) -> "昨天 ${zdt.format(hhmm)}"
            zdt.year == today.year -> zdt.format(mdHm)
            else -> zdt.format(ymdHm)
        }
    }

    fun replyClock(timestampMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (timestampMillis <= 0L) return ""
        return Instant.ofEpochMilli(timestampMillis).atZone(zone).format(hhmm)
    }
}
