package com.litemail.app.mail

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

private const val DB_NAME = "xixi_lite_mail.db"
private const val DB_VERSION = 3

/**
 * Lightweight local SQLite cache for synced mail folders, headers, bodies, attachments metadata,
 * and inline quick-reply records. Enables instant offline browsing, filtering, and local search.
 */
class MailDatabase(
    context: Context,
    dbName: String? = DB_NAME
) : SQLiteOpenHelper(context.applicationContext, dbName, null, DB_VERSION) {

    private val gson = Gson()
    private val attachmentListType = TypeToken.getParameterized(List::class.java, MailAttachmentMeta::class.java).type
    private val replyListType = TypeToken.getParameterized(List::class.java, MailReplyRecord::class.java).type

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE mail_folders (
                id TEXT PRIMARY KEY,
                account_id TEXT NOT NULL,
                remote_path TEXT NOT NULL,
                name TEXT NOT NULL,
                role TEXT NOT NULL,
                uid_validity INTEGER NOT NULL DEFAULT 0,
                unread_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_mail_folders_account ON mail_folders(account_id)")

        db.execSQL(
            """
            CREATE TABLE mail_messages (
                local_id TEXT PRIMARY KEY,
                account_id TEXT NOT NULL,
                folder_path TEXT NOT NULL,
                folder_role TEXT NOT NULL,
                folder_name TEXT NOT NULL,
                uid INTEGER NOT NULL,
                from_name TEXT NOT NULL,
                from_address TEXT NOT NULL,
                to_list TEXT NOT NULL,
                cc_list TEXT NOT NULL,
                subject TEXT NOT NULL,
                snippet TEXT NOT NULL,
                plain_body TEXT NOT NULL DEFAULT '',
                html_body TEXT,
                sent_at INTEGER NOT NULL,
                unread INTEGER NOT NULL DEFAULT 0,
                starred INTEGER NOT NULL DEFAULT 0,
                has_attachments INTEGER NOT NULL DEFAULT 0,
                attachments_count INTEGER NOT NULL DEFAULT 0,
                attachments_json TEXT NOT NULL DEFAULT '[]',
                replies_json TEXT NOT NULL DEFAULT '[]',
                message_id TEXT,
                in_reply_to TEXT,
                references_hdr TEXT,
                body_loaded INTEGER NOT NULL DEFAULT 0,
                remote_id TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_mail_messages_acct_folder ON mail_messages(account_id, folder_path, sent_at DESC)")
        db.execSQL("CREATE INDEX idx_mail_messages_role ON mail_messages(folder_role, sent_at DESC)")
        db.execSQL("CREATE INDEX idx_mail_messages_unread ON mail_messages(folder_role, unread)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            // v2：内联图片（cid:）解析修复。旧缓存里仍有未内联的 cid: 引用的正文，
            // 清掉正文标记为未加载，下次打开/同步时按新解析逻辑重新拉取并内联图片。
            db.execSQL("UPDATE mail_messages SET body_loaded = 0, html_body = NULL WHERE html_body LIKE '%cid:%'")
        }
        if (oldVersion < 3) {
            // v3：保存 Microsoft Graph 消息 ID，Outlook 改为 Graph REST API 收发信。
            db.execSQL("ALTER TABLE mail_messages ADD COLUMN remote_id TEXT")
        }
    }

    @Synchronized
    fun upsertFolders(accountId: String, folders: List<MailFolder>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existingValidity = mutableMapOf<String, Long>()
            db.query(
                "mail_folders",
                arrayOf("id", "uid_validity"),
                "account_id = ?",
                arrayOf(accountId),
                null,
                null,
                null
            ).use { c ->
                while (c.moveToNext()) {
                    existingValidity[c.getString(0)] = c.getLong(1)
                }
            }
            val keepIds = folders.map { it.id }.toSet()
            for (folder in folders) {
                val cv = ContentValues().apply {
                    put("id", folder.id)
                    put("account_id", folder.accountId)
                    put("remote_path", folder.remotePath)
                    put("name", folder.name)
                    put("role", folder.role.key)
                    put("uid_validity", if (folder.uidValidity > 0L) folder.uidValidity else (existingValidity[folder.id] ?: 0L))
                    put("unread_count", folder.unreadCount)
                }
                db.insertWithOnConflict("mail_folders", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            if (keepIds.isNotEmpty()) {
                val existingIds = existingValidity.keys
                for (staleId in existingIds) {
                    if (staleId !in keepIds) {
                        db.delete("mail_folders", "id = ?", arrayOf(staleId))
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun listFolders(accountId: String? = null): List<MailFolder> {
        val db = readableDatabase
        val selection = if (accountId != null) "account_id = ?" else null
        val args = if (accountId != null) arrayOf(accountId) else null
        val out = mutableListOf<MailFolder>()
        db.query("mail_folders", null, selection, args, null, null, null).use { c ->
            while (c.moveToNext()) {
                out += MailFolder(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    accountId = c.getString(c.getColumnIndexOrThrow("account_id")),
                    remotePath = c.getString(c.getColumnIndexOrThrow("remote_path")),
                    name = c.getString(c.getColumnIndexOrThrow("name")),
                    role = MailFolderRole.fromKey(c.getString(c.getColumnIndexOrThrow("role"))),
                    uidValidity = c.getLong(c.getColumnIndexOrThrow("uid_validity")),
                    unreadCount = c.getInt(c.getColumnIndexOrThrow("unread_count"))
                )
            }
        }
        return out.sortedWith(compareBy<MailFolder> { it.role.sortWeight }.thenBy { it.displayName })
    }

    @Synchronized
    fun getFolderUidValidity(accountId: String, folderPath: String): Long {
        val db = readableDatabase
        db.query(
            "mail_folders",
            arrayOf("uid_validity"),
            "account_id = ? AND remote_path = ?",
            arrayOf(accountId, folderPath),
            null,
            null,
            null
        ).use { c ->
            return if (c.moveToFirst()) c.getLong(0) else 0L
        }
    }

    @Synchronized
    fun setFolderUidValidity(accountId: String, folderPath: String, uidValidity: Long) {
        val cv = ContentValues().apply { put("uid_validity", uidValidity) }
        writableDatabase.update(
            "mail_folders",
            cv,
            "account_id = ? AND remote_path = ?",
            arrayOf(accountId, folderPath)
        )
    }

    @Synchronized
    fun clearFolderMessages(accountId: String, folderPath: String) {
        writableDatabase.delete(
            "mail_messages",
            "account_id = ? AND folder_path = ?",
            arrayOf(accountId, folderPath)
        )
    }

    @Synchronized
    fun getLocalUids(accountId: String, folderPath: String): Set<Long> {
        val out = HashSet<Long>()
        readableDatabase.query(
            "mail_messages",
            arrayOf("uid"),
            "account_id = ? AND folder_path = ?",
            arrayOf(accountId, folderPath),
            null,
            null,
            null
        ).use { c ->
            while (c.moveToNext()) out += c.getLong(0)
        }
        return out
    }

    @Synchronized
    fun deleteUids(accountId: String, folderPath: String, uids: Collection<Long>) {
        if (uids.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (uid in uids) {
                db.delete(
                    "mail_messages",
                    "account_id = ? AND folder_path = ? AND uid = ?",
                    arrayOf(accountId, folderPath, uid.toString())
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun deleteVanishedSince(accountId: String, folderPath: String, minSentAtMillis: Long, keepUids: Set<Long>) {
        if (minSentAtMillis <= 0L) return
        val toDelete = mutableListOf<Long>()
        readableDatabase.query(
            "mail_messages",
            arrayOf("uid"),
            "account_id = ? AND folder_path = ? AND sent_at >= ?",
            arrayOf(accountId, folderPath, minSentAtMillis.toString()),
            null,
            null,
            null
        ).use { c ->
            while (c.moveToNext()) {
                val uid = c.getLong(0)
                if (uid !in keepUids) toDelete += uid
            }
        }
        deleteUids(accountId, folderPath, toDelete)
    }

    @Synchronized
    fun upsertMessageHeaders(messages: List<MailMessageSummary>) {
        if (messages.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (msg in messages) {
                // Preserve already-downloaded body, attachments & quick replies if message exists
                var existingBodyLoaded = false
                var existingPlain = ""
                var existingHtml: String? = null
                var existingAttachmentsJson = "[]"
                var existingRepliesJson = "[]"
                var existingSnippet = ""
                var existingAttachCount = msg.attachmentsCount
                var existingHasAttach = msg.hasAttachments

                db.query(
                    "mail_messages",
                    arrayOf("body_loaded", "plain_body", "html_body", "attachments_json", "replies_json", "snippet", "attachments_count", "has_attachments"),
                    "local_id = ?",
                    arrayOf(msg.localId),
                    null,
                    null,
                    null
                ).use { c ->
                    if (c.moveToFirst()) {
                        existingBodyLoaded = c.getInt(0) == 1
                        existingPlain = c.getString(1).orEmpty()
                        existingHtml = c.getString(2)
                        existingAttachmentsJson = c.getString(3).orEmpty().ifBlank { "[]" }
                        existingRepliesJson = c.getString(4).orEmpty().ifBlank { "[]" }
                        existingSnippet = c.getString(5).orEmpty()
                        if (existingBodyLoaded) {
                            existingAttachCount = c.getInt(6)
                            existingHasAttach = c.getInt(7) == 1
                        }
                    }
                }

                val cv = ContentValues().apply {
                    put("local_id", msg.localId)
                    put("account_id", msg.accountId)
                    put("folder_path", msg.folderPath)
                    put("folder_role", msg.folderRole.key)
                    put("folder_name", msg.folderName)
                    put("uid", msg.uid)
                    put("from_name", msg.fromName)
                    put("from_address", msg.fromAddress)
                    put("to_list", msg.toList)
                    put("cc_list", msg.ccList)
                    put("subject", msg.subject)
                    put("snippet", if (existingBodyLoaded && existingSnippet.isNotBlank()) existingSnippet else msg.snippet)
                    put("plain_body", existingPlain)
                    put("html_body", existingHtml)
                    put("sent_at", msg.sentAtMillis)
                    put("unread", if (msg.unread) 1 else 0)
                    put("starred", if (msg.starred) 1 else 0)
                    put("has_attachments", if (existingHasAttach) 1 else 0)
                    put("attachments_count", existingAttachCount)
                    put("attachments_json", existingAttachmentsJson)
                    put("replies_json", existingRepliesJson)
                    put("message_id", msg.messageIdHeader)
                    put("in_reply_to", msg.inReplyTo)
                    put("references_hdr", msg.referencesHeader)
                    put("body_loaded", if (existingBodyLoaded) 1 else 0)
                    put("remote_id", msg.remoteId)
                }
                db.insertWithOnConflict("mail_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun updateFlags(accountId: String, folderPath: String, uid: Long, unread: Boolean, starred: Boolean) {
        val cv = ContentValues().apply {
            put("unread", if (unread) 1 else 0)
            put("starred", if (starred) 1 else 0)
        }
        writableDatabase.update(
            "mail_messages",
            cv,
            "account_id = ? AND folder_path = ? AND uid = ?",
            arrayOf(accountId, folderPath, uid.toString())
        )
    }

    @Synchronized
    fun saveMessageBody(
        localId: String,
        plainBody: String,
        htmlBody: String?,
        snippet: String,
        attachments: List<MailAttachmentMeta>
    ) {
        val cv = ContentValues().apply {
            put("plain_body", plainBody)
            put("html_body", htmlBody)
            if (snippet.isNotBlank()) put("snippet", snippet)
            put("has_attachments", if (attachments.isNotEmpty()) 1 else 0)
            put("attachments_count", attachments.size)
            put("attachments_json", gson.toJson(attachments))
            put("body_loaded", 1)
        }
        writableDatabase.update("mail_messages", cv, "local_id = ?", arrayOf(localId))
    }

    @Synchronized
    fun updateLocalReadState(localId: String, unread: Boolean) {
        val cv = ContentValues().apply { put("unread", if (unread) 1 else 0) }
        writableDatabase.update("mail_messages", cv, "local_id = ?", arrayOf(localId))
    }

    @Synchronized
    fun updateLocalStarState(localId: String, starred: Boolean) {
        val cv = ContentValues().apply { put("starred", if (starred) 1 else 0) }
        writableDatabase.update("mail_messages", cv, "local_id = ?", arrayOf(localId))
    }

    @Synchronized
    fun appendQuickReply(localId: String, reply: MailReplyRecord) {
        val existing = getMessageDetail(localId, emptyMap())?.quickReplies.orEmpty()
        val updated = existing + reply
        val cv = ContentValues().apply { put("replies_json", gson.toJson(updated)) }
        writableDatabase.update("mail_messages", cv, "local_id = ?", arrayOf(localId))
    }

    @Synchronized
    fun deleteMessage(localId: String) {
        writableDatabase.delete("mail_messages", "local_id = ?", arrayOf(localId))
    }

    @Synchronized
    fun restoreMessage(detail: MailMessageDetail) {
        val s = detail.summary
        val cv = ContentValues().apply {
            put("local_id", s.localId)
            put("account_id", s.accountId)
            put("folder_path", s.folderPath)
            put("folder_role", s.folderRole.key)
            put("folder_name", s.folderName)
            put("uid", s.uid)
            put("from_name", s.fromName)
            put("from_address", s.fromAddress)
            put("to_list", s.toList)
            put("cc_list", s.ccList)
            put("subject", s.subject)
            put("snippet", s.snippet)
            put("plain_body", detail.plainBody)
            put("html_body", detail.htmlBody)
            put("sent_at", s.sentAtMillis)
            put("unread", if (s.unread) 1 else 0)
            put("starred", if (s.starred) 1 else 0)
            put("has_attachments", if (detail.attachments.isNotEmpty() || s.hasAttachments) 1 else 0)
            put("attachments_count", maxOf(detail.attachments.size, s.attachmentsCount))
            put("attachments_json", gson.toJson(detail.attachments))
            put("replies_json", gson.toJson(detail.quickReplies))
            put("message_id", s.messageIdHeader)
            put("in_reply_to", s.inReplyTo)
            put("references_hdr", s.referencesHeader)
            put("body_loaded", if (s.bodyLoaded) 1 else 0)
            put("remote_id", s.remoteId)
        }
        writableDatabase.insertWithOnConflict("mail_messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun deleteAccountData(accountId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("mail_messages", "account_id = ?", arrayOf(accountId))
            db.delete("mail_folders", "account_id = ?", arrayOf(accountId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    @Synchronized
    fun queryMessages(
        accountsById: Map<String, MailAccount>,
        accountId: String? = null,
        folderRole: MailFolderRole = MailFolderRole.INBOX,
        folderPath: String? = null,
        filter: MailFilter = MailFilter.ALL,
        query: String = ""
    ): List<MailMessageSummary> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()

        if (accountId != null) {
            clauses += "account_id = ?"
            args += accountId
        }
        if (folderPath != null && accountId != null) {
            clauses += "folder_path = ?"
            args += folderPath
        } else {
            clauses += "folder_role = ?"
            args += folderRole.key
        }
        when (filter) {
            MailFilter.ALL -> Unit
            MailFilter.UNREAD -> clauses += "unread = 1"
            MailFilter.STARRED -> clauses += "starred = 1"
            MailFilter.ATTACHMENTS -> clauses += "has_attachments = 1"
        }
        val q = query.trim()
        if (q.isNotEmpty()) {
            val pattern = "%$q%"
            clauses += "(from_name LIKE ? OR from_address LIKE ? OR subject LIKE ? OR snippet LIKE ? OR plain_body LIKE ?)"
            repeat(5) { args += pattern }
        }

        val out = mutableListOf<MailMessageSummary>()
        readableDatabase.query(
            "mail_messages",
            null,
            clauses.joinToString(" AND "),
            args.toTypedArray(),
            null,
            null,
            "sent_at DESC, uid DESC"
        ).use { c ->
            while (c.moveToNext()) {
                out += cursorToSummary(c, accountsById)
            }
        }
        return out
    }

    @Synchronized
    fun getMessageDetail(
        localId: String,
        accountsById: Map<String, MailAccount>
    ): MailMessageDetail? {
        readableDatabase.query(
            "mail_messages",
            null,
            "local_id = ?",
            arrayOf(localId),
            null,
            null,
            null
        ).use { c ->
            if (!c.moveToFirst()) return null
            val summary = cursorToSummary(c, accountsById)
            val plain = c.getString(c.getColumnIndexOrThrow("plain_body")).orEmpty()
            val html = c.getString(c.getColumnIndexOrThrow("html_body"))
            val attachJson = c.getString(c.getColumnIndexOrThrow("attachments_json")).orEmpty()
            val repliesJson = c.getString(c.getColumnIndexOrThrow("replies_json")).orEmpty()
            val attachments = runCatching {
                gson.fromJson<List<MailAttachmentMeta>>(attachJson, attachmentListType)
            }.getOrNull().orEmpty()
            val replies = runCatching {
                gson.fromJson<List<MailReplyRecord>>(repliesJson, replyListType)
            }.getOrNull().orEmpty()
            return MailMessageDetail(
                summary = summary,
                plainBody = plain,
                htmlBody = html,
                attachments = attachments,
                quickReplies = replies
            )
        }
    }

    @Synchronized
    fun countInboxUnread(accountId: String? = null): Int {
        val sql = if (accountId != null) {
            "SELECT COUNT(*) FROM mail_messages WHERE folder_role = 'inbox' AND unread = 1 AND account_id = ?"
        } else {
            "SELECT COUNT(*) FROM mail_messages WHERE folder_role = 'inbox' AND unread = 1"
        }
        val args = if (accountId != null) arrayOf(accountId) else emptyArray()
        readableDatabase.rawQuery(sql, args).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    @Synchronized
    fun countUnreadByAccount(): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        readableDatabase.rawQuery(
            "SELECT account_id, COUNT(*) FROM mail_messages WHERE folder_role = 'inbox' AND unread = 1 GROUP BY account_id",
            emptyArray()
        ).use { c ->
            while (c.moveToNext()) {
                out[c.getString(0)] = c.getInt(1)
            }
        }
        return out
    }

    @Synchronized
    fun refreshFolderUnreadCounts(accountId: String) {
        val db = writableDatabase
        val counts = mutableMapOf<String, Int>()
        db.rawQuery(
            "SELECT folder_path, COUNT(*) FROM mail_messages WHERE account_id = ? AND unread = 1 GROUP BY folder_path",
            arrayOf(accountId)
        ).use { c ->
            while (c.moveToNext()) {
                counts[c.getString(0)] = c.getInt(1)
            }
        }
        db.beginTransaction()
        try {
            val zero = ContentValues().apply { put("unread_count", 0) }
            db.update("mail_folders", zero, "account_id = ?", arrayOf(accountId))
            for ((path, count) in counts) {
                val cv = ContentValues().apply { put("unread_count", count) }
                db.update(
                    "mail_folders",
                    cv,
                    "account_id = ? AND remote_path = ?",
                    arrayOf(accountId, path)
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun cursorToSummary(
        c: Cursor,
        accountsById: Map<String, MailAccount>
    ): MailMessageSummary {
        val accountId = c.getString(c.getColumnIndexOrThrow("account_id"))
        val account = accountsById[accountId]
        return MailMessageSummary(
            localId = c.getString(c.getColumnIndexOrThrow("local_id")),
            accountId = accountId,
            accountLabel = account?.uiLabel ?: "",
            accountAddress = account?.address ?: "",
            accountTag = account?.shortTag ?: "",
            folderPath = c.getString(c.getColumnIndexOrThrow("folder_path")),
            folderRole = MailFolderRole.fromKey(c.getString(c.getColumnIndexOrThrow("folder_role"))),
            folderName = c.getString(c.getColumnIndexOrThrow("folder_name")),
            uid = c.getLong(c.getColumnIndexOrThrow("uid")),
            fromName = c.getString(c.getColumnIndexOrThrow("from_name")),
            fromAddress = c.getString(c.getColumnIndexOrThrow("from_address")),
            toList = c.getString(c.getColumnIndexOrThrow("to_list")),
            ccList = c.getString(c.getColumnIndexOrThrow("cc_list")),
            subject = c.getString(c.getColumnIndexOrThrow("subject")),
            snippet = c.getString(c.getColumnIndexOrThrow("snippet")),
            sentAtMillis = c.getLong(c.getColumnIndexOrThrow("sent_at")),
            unread = c.getInt(c.getColumnIndexOrThrow("unread")) == 1,
            starred = c.getInt(c.getColumnIndexOrThrow("starred")) == 1,
            hasAttachments = c.getInt(c.getColumnIndexOrThrow("has_attachments")) == 1,
            attachmentsCount = c.getInt(c.getColumnIndexOrThrow("attachments_count")),
            messageIdHeader = c.getString(c.getColumnIndexOrThrow("message_id")),
            inReplyTo = c.getString(c.getColumnIndexOrThrow("in_reply_to")),
            referencesHeader = c.getString(c.getColumnIndexOrThrow("references_hdr")),
            bodyLoaded = c.getInt(c.getColumnIndexOrThrow("body_loaded")) == 1,
            remoteId = c.getColumnIndex("remote_id").takeIf { it >= 0 }?.let { idx ->
                if (c.isNull(idx)) null else c.getString(idx)
            }
        )
    }
}
