package com.litemail.app.mail

import android.util.Base64
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.util.Locale

private fun JsonObject.str(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString

private fun JsonObject.bool(key: String): Boolean? =
    runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asBoolean }.getOrNull()

private fun JsonObject.longVal(key: String): Long? =
    runCatching { get(key)?.takeIf { it.isJsonPrimitive }?.asLong }.getOrNull()

private fun JsonObject.obj(key: String): JsonObject? =
    get(key)?.takeIf { it.isJsonObject }?.asJsonObject

private fun JsonObject.arr(key: String): JsonArray? =
    get(key)?.takeIf { it.isJsonArray }?.asJsonArray

/**
 * Lightweight Microsoft Graph v1.0 mail client for Outlook / Hotmail / Live accounts.
 * Uses stdlib HttpURLConnection + Gson (no extra dependencies) and completely bypasses
 * legacy SMTP AUTH restrictions such as `535 5.7.139 SmtpClientAuthentication is disabled`.
 */
class MailGraphClient(
    private val baseUrl: String = GRAPH_BASE_URL
) {
    companion object {
        const val GRAPH_BASE_URL = "https://graph.microsoft.com/v1.0"
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000
        private const val INLINE_IMAGE_BUDGET_BYTES = 1_500_000

        private val WELL_KNOWN_ROLES = listOf(
            "inbox" to MailFolderRole.INBOX,
            "sentitems" to MailFolderRole.SENT,
            "drafts" to MailFolderRole.DRAFTS,
            "deleteditems" to MailFolderRole.TRASH,
            "junkemail" to MailFolderRole.JUNK,
            "archive" to MailFolderRole.ARCHIVE
        )

        /** Maps Graph's opaque string message ID to a stable positive 63-bit UID for SQLite caching. */
        internal fun stableUidFromRemoteId(remoteId: String): Long {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(remoteId.toByteArray(Charsets.UTF_8))
            var value = 0L
            for (i in 0 until 8) {
                value = (value shl 8) or (digest[i].toLong() and 0xFFL)
            }
            val positive = value and Long.MAX_VALUE
            return if (positive == 0L) 1L else positive
        }

        internal fun encodeSegment(segment: String): String =
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

        internal fun parseIsoMillis(raw: String?): Long {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return 0L
            return runCatching { Instant.parse(text).toEpochMilli() }.getOrDefault(0L)
        }

        internal fun formatRecipient(recipientObj: JsonObject?): Pair<String, String> {
            val emailObj = recipientObj?.obj("emailAddress") ?: return "" to ""
            val addr = emailObj.str("address").orEmpty().trim()
            val name = emailObj.str("name").orEmpty().trim()
            return name.ifEmpty { addr } to addr
        }

        internal fun formatRecipientList(array: JsonArray?): String {
            if (array == null || array.size() == 0) return ""
            return array.mapNotNull { elem ->
                if (!elem.isJsonObject) return@mapNotNull null
                val (name, addr) = formatRecipient(elem.asJsonObject)
                if (addr.isBlank() && name.isBlank()) return@mapNotNull null
                if (name.isNotBlank() && !name.equals(addr, ignoreCase = true)) "$name <$addr>" else addr
            }.joinToString(", ")
        }

        internal fun buildSendMailPayload(request: OutgoingMailRequest): JsonObject {
            val toList = MailRecipientParser.parseList(request.to).getOrThrow()
            val ccList = MailRecipientParser.parseList(request.cc).getOrThrow()
            if (toList.isEmpty() && ccList.isEmpty()) {
                throw IllegalArgumentException("请至少填写一位有效的收件人邮箱。")
            }
            val message = JsonObject().apply {
                addProperty("subject", request.subject)
                add(
                    "body",
                    JsonObject().apply {
                        addProperty("contentType", "Text")
                        addProperty("content", request.textBody)
                    }
                )
                if (toList.isNotEmpty()) {
                    add("toRecipients", toGraphRecipients(toList))
                }
                if (ccList.isNotEmpty()) {
                    add("ccRecipients", toGraphRecipients(ccList))
                }
                if (request.attachments.isNotEmpty()) {
                    val attArray = JsonArray()
                    for (att in request.attachments) {
                        attArray.add(
                            JsonObject().apply {
                                addProperty("@odata.type", "#microsoft.graph.fileAttachment")
                                addProperty("name", att.name)
                                addProperty("contentType", att.mimeType)
                                addProperty("contentBytes", Base64.encodeToString(att.bytes, Base64.NO_WRAP))
                            }
                        )
                    }
                    add("attachments", attArray)
                }
            }
            return JsonObject().apply {
                add("message", message)
                addProperty("saveToSentItems", true)
            }
        }

        private fun toGraphRecipients(list: List<MailRecipientParser.ParsedAddress>): JsonArray {
            val arr = JsonArray()
            for (addr in list) {
                arr.add(
                    JsonObject().apply {
                        add(
                            "emailAddress",
                            JsonObject().apply {
                                addProperty("address", addr.email)
                                if (!addr.displayName.isNullOrBlank()) {
                                    addProperty("name", addr.displayName)
                                }
                            }
                        )
                    }
                )
            }
            return arr
        }

        internal fun parseFolderList(
            accountId: String,
            foldersArray: JsonArray,
            wellKnownIdToRole: Map<String, MailFolderRole>
        ): List<MailFolder> {
            val out = mutableListOf<MailFolder>()
            for (elem in foldersArray) {
                if (!elem.isJsonObject) continue
                val obj = elem.asJsonObject
                val id = obj.str("id")?.takeIf { it.isNotBlank() } ?: continue
                val rawName = obj.str("displayName").orEmpty().trim()
                val role = wellKnownIdToRole[id] ?: MailPresets.roleFromFolderName(rawName)
                val name = if (role == MailFolderRole.INBOX) "收件箱" else rawName.ifBlank { id }
                out += MailFolder(
                    id = MailPresets.makeFolderId(accountId, id),
                    accountId = accountId,
                    remotePath = id,
                    name = name,
                    role = role,
                    unreadCount = (obj.longVal("unreadItemCount") ?: 0L).toInt().coerceAtLeast(0)
                )
            }
            if (out.none { it.role == MailFolderRole.INBOX }) {
                out.add(
                    0,
                    MailFolder(
                        id = MailPresets.makeFolderId(accountId, "inbox"),
                        accountId = accountId,
                        remotePath = "inbox",
                        name = "收件箱",
                        role = MailFolderRole.INBOX
                    )
                )
            }
            return out.sortedWith(compareBy<MailFolder> { it.role.sortWeight }.thenBy { it.displayName })
        }

        internal fun parseMessageSummary(
            account: MailAccount,
            folder: MailFolder,
            obj: JsonObject
        ): MailMessageSummary? {
            val remoteId = obj.str("id")?.takeIf { it.isNotBlank() } ?: return null
            val uid = stableUidFromRemoteId(remoteId)
            val (fromName, fromAddress) = formatRecipient(obj.obj("from"))
            val toList = formatRecipientList(obj.arr("toRecipients"))
            val ccList = formatRecipientList(obj.arr("ccRecipients"))
            val subject = obj.str("subject").orEmpty().trim()
            val snippet = obj.str("bodyPreview").orEmpty().replace(Regex("\\s+"), " ").trim()
            val receivedMs = parseIsoMillis(obj.str("receivedDateTime"))
            val sentMs = if (receivedMs > 0L) receivedMs else parseIsoMillis(obj.str("sentDateTime"))
            val unread = obj.bool("isRead") != true
            val starred = obj.obj("flag")?.str("flagStatus").equals("flagged", ignoreCase = true)
            val hasAtt = obj.bool("hasAttachments") == true
            val internetMsgId = obj.str("internetMessageId")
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
                remoteId = remoteId,
                fromName = fromName,
                fromAddress = fromAddress,
                toList = toList,
                ccList = ccList,
                subject = subject,
                snippet = snippet,
                sentAtMillis = sentMs,
                unread = unread,
                starred = starred,
                hasAttachments = hasAtt,
                attachmentsCount = if (hasAtt) 1 else 0,
                messageIdHeader = internetMsgId,
                bodyLoaded = false
            )
        }
    }

    fun verifyAccount(accessToken: String) {
        val (status, json) = request(
            method = "GET",
            path = "/me/mailFolders/inbox?\$select=id,displayName",
            accessToken = accessToken
        )
        ensureOk(status, json, "验证 Outlook 邮箱")
    }

    fun listFolders(account: MailAccount, accessToken: String): List<MailFolder> {
        val (status, json) = request(
            method = "GET",
            path = "/me/mailFolders?\$top=100&\$select=id,displayName,unreadItemCount,totalItemCount",
            accessToken = accessToken
        )
        ensureOk(status, json, "读取 Outlook 文件夹")
        val foldersArr = json?.arr("value") ?: JsonArray()
        val wellKnownMap = fetchWellKnownFolderRoles(accessToken)
        return parseFolderList(account.id, foldersArr, wellKnownMap)
    }

    private fun fetchWellKnownFolderRoles(accessToken: String): Map<String, MailFolderRole> {
        val batchBody = JsonObject().apply {
            val reqs = JsonArray()
            WELL_KNOWN_ROLES.forEachIndexed { idx, (name, _) ->
                reqs.add(
                    JsonObject().apply {
                        addProperty("id", idx.toString())
                        addProperty("method", "GET")
                        addProperty("url", "/me/mailFolders/$name?\$select=id")
                    }
                )
            }
            add("requests", reqs)
        }
        val (status, json) = runCatching {
            request(
                method = "POST",
                path = "/\$batch",
                accessToken = accessToken,
                jsonBody = batchBody
            )
        }.getOrNull() ?: return emptyMap()
        if (status !in 200..299 || json == null) return emptyMap()
        val out = mutableMapOf<String, MailFolderRole>()
        val responses = json.arr("responses") ?: return emptyMap()
        for (elem in responses) {
            if (!elem.isJsonObject) continue
            val resp = elem.asJsonObject
            if ((resp.longVal("status") ?: 0L) !in 200..299) continue
            val idx = resp.str("id")?.toIntOrNull() ?: continue
            val role = WELL_KNOWN_ROLES.getOrNull(idx)?.second ?: continue
            val folderId = resp.obj("body")?.str("id")?.takeIf { it.isNotBlank() } ?: continue
            out[folderId] = role
        }
        return out
    }

    fun syncFolder(
        account: MailAccount,
        accessToken: String,
        folder: MailFolder,
        limit: Int = 50
    ): FolderSyncResult {
        val folderKey = encodeSegment(folder.remotePath)
        val select = "id,subject,from,toRecipients,ccRecipients,bodyPreview,receivedDateTime,sentDateTime,isRead,flag,hasAttachments,internetMessageId"
        val path = "/me/mailFolders/$folderKey/messages?\$top=${limit.coerceIn(1, 200)}&\$orderby=receivedDateTime%20desc&\$select=$select"
        val (status, json) = request(method = "GET", path = path, accessToken = accessToken)
        ensureOk(status, json, "同步 ${folder.displayName}")
        val items = json?.arr("value") ?: JsonArray()
        val summaries = mutableListOf<MailMessageSummary>()
        val windowUids = HashSet<Long>(items.size())
        for (elem in items) {
            if (!elem.isJsonObject) continue
            val summary = parseMessageSummary(account, folder, elem.asJsonObject) ?: continue
            summaries += summary
            windowUids += summary.uid
        }
        val hasNextPage = !json?.str("@odata.nextLink").isNullOrBlank()
        val totalEstimate = if (hasNextPage) summaries.size + 1 else summaries.size
        return FolderSyncResult(
            folderPath = folder.remotePath,
            uidValidity = 0L,
            totalRemoteCount = totalEstimate,
            remoteWindowUids = windowUids,
            syncedSummaries = summaries,
            prefetchedBodies = emptyMap()
        )
    }

    fun fetchMessageBody(accessToken: String, remoteId: String): ParsedMailBody {
        val msgKey = encodeSegment(remoteId)
        val (status, json) = request(
            method = "GET",
            path = "/me/messages/$msgKey?\$select=body,bodyPreview,hasAttachments",
            accessToken = accessToken
        )
        ensureOk(status, json, "读取邮件正文")
        val bodyObj = json?.obj("body")
        val contentType = bodyObj?.str("contentType").orEmpty().lowercase(Locale.ROOT)
        val content = bodyObj?.str("content").orEmpty()
        var sanitizedHtml: String? = if (contentType == "html" && content.isNotBlank()) {
            MailHtmlSanitizer.sanitizeHtml(content)
        } else {
            null
        }
        val rawPlain = if (contentType != "html") content.trim() else ""
        val hasAttachments = json?.bool("hasAttachments") == true

        val realAttachments = mutableListOf<MailAttachmentMeta>()
        if (hasAttachments) {
            val allAttachments = listAttachmentObjects(accessToken, remoteId)
            val htmlForMatch = sanitizedHtml.orEmpty()
            var remainingBudget = INLINE_IMAGE_BUDGET_BYTES
            for (att in allAttachments) {
                val mime = att.str("contentType").orEmpty().lowercase(Locale.ROOT).ifBlank { "application/octet-stream" }
                val cid = att.str("contentId")?.trim('<', '>')?.takeIf { it.isNotEmpty() }
                val isInlineImg = cid != null &&
                    mime.startsWith("image/") &&
                    htmlForMatch.isNotEmpty() &&
                    htmlReferencesCid(htmlForMatch, cid)
                if (isInlineImg) {
                    val attId = att.str("id")?.takeIf { it.isNotBlank() } ?: continue
                    val size = (att.longVal("size") ?: 0L).coerceAtLeast(0L)
                    if (size <= remainingBudget) {
                        val contentBytes = runCatching { fetchAttachmentBytes(accessToken, remoteId, attId) }.getOrNull()
                        if (contentBytes != null && contentBytes.size <= remainingBudget) {
                            remainingBudget -= contentBytes.size
                            val b64 = Base64.encodeToString(contentBytes, Base64.NO_WRAP)
                            sanitizedHtml = replaceCidReferences(sanitizedHtml.orEmpty(), cid, "data:$mime;base64,$b64")
                        }
                    }
                } else {
                    realAttachments += MailAttachmentMeta(
                        index = realAttachments.size,
                        name = att.str("name")?.takeIf { it.isNotBlank() } ?: "attachment",
                        mimeType = mime,
                        size = (att.longVal("size") ?: 0L).coerceAtLeast(0L)
                    )
                }
            }
        }

        val effectivePlain = rawPlain.ifBlank {
            sanitizedHtml?.let { MailHtmlSanitizer.htmlToPlainText(it).trim() }.orEmpty()
        }
        val preview = json?.str("bodyPreview").orEmpty().trim()
            .ifBlank { MailHtmlSanitizer.extractPreview(rawPlain, sanitizedHtml) }
        return ParsedMailBody(
            plainBody = effectivePlain,
            htmlBody = sanitizedHtml,
            snippet = preview,
            attachments = realAttachments
        )
    }

    fun downloadAttachment(accessToken: String, remoteId: String, attachmentIndex: Int): DownloadedAttachment {
        val msgKey = encodeSegment(remoteId)
        val (_, msgJson) = request(
            method = "GET",
            path = "/me/messages/$msgKey?\$select=body",
            accessToken = accessToken
        )
        val rawHtml = msgJson?.obj("body")?.let {
            if (it.str("contentType").equals("html", ignoreCase = true)) it.str("content").orEmpty() else ""
        }.orEmpty()
        val allAttachments = listAttachmentObjects(accessToken, remoteId)
        val realList = allAttachments.filter { att ->
            val mime = att.str("contentType").orEmpty().lowercase(Locale.ROOT)
            val cid = att.str("contentId")?.trim('<', '>')?.takeIf { it.isNotEmpty() }
            val isInlineImg = cid != null && mime.startsWith("image/") && htmlReferencesCid(rawHtml, cid)
            !isInlineImg
        }
        val target = realList.getOrNull(attachmentIndex)
            ?: throw IllegalStateException("未找到该附件。")
        val attId = target.str("id")?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("附件标识无效。")
        val bytes = fetchAttachmentBytes(accessToken, remoteId, attId)
        return DownloadedAttachment(
            name = target.str("name")?.takeIf { it.isNotBlank() } ?: "attachment",
            mimeType = target.str("contentType").orEmpty().ifBlank { "application/octet-stream" },
            bytes = bytes
        )
    }

    fun setReadState(accessToken: String, remoteId: String, unread: Boolean) {
        val body = JsonObject().apply { addProperty("isRead", !unread) }
        val (status, json) = request(
            method = "PATCH",
            path = "/me/messages/${encodeSegment(remoteId)}",
            accessToken = accessToken,
            jsonBody = body
        )
        ensureOk(status, json, "更新已读状态")
    }

    fun setStarredState(accessToken: String, remoteId: String, starred: Boolean) {
        val body = JsonObject().apply {
            add(
                "flag",
                JsonObject().apply {
                    addProperty("flagStatus", if (starred) "flagged" else "notFlagged")
                }
            )
        }
        val (status, json) = request(
            method = "PATCH",
            path = "/me/messages/${encodeSegment(remoteId)}",
            accessToken = accessToken,
            jsonBody = body
        )
        ensureOk(status, json, "更新星标状态")
    }

    fun deleteMessage(accessToken: String, remoteId: String) {
        val (status, json) = request(
            method = "DELETE",
            path = "/me/messages/${encodeSegment(remoteId)}",
            accessToken = accessToken
        )
        ensureOk(status, json, "删除邮件")
    }

    fun sendMail(accessToken: String, request: OutgoingMailRequest) {
        val payload = buildSendMailPayload(request)
        val (status, json) = request(
            method = "POST",
            path = "/me/sendMail",
            accessToken = accessToken,
            jsonBody = payload
        )
        ensureOk(status, json, "发送邮件")
    }

    private fun listAttachmentObjects(accessToken: String, remoteId: String): List<JsonObject> {
        val msgKey = encodeSegment(remoteId)
        val (status, json) = request(
            method = "GET",
            path = "/me/messages/$msgKey/attachments?\$select=id,name,contentType,size,contentId,isInline",
            accessToken = accessToken
        )
        ensureOk(status, json, "读取附件列表")
        val arr = json?.arr("value") ?: return emptyList()
        return arr.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
    }

    private fun fetchAttachmentBytes(accessToken: String, remoteId: String, attachmentId: String): ByteArray {
        val (status, json) = request(
            method = "GET",
            path = "/me/messages/${encodeSegment(remoteId)}/attachments/${encodeSegment(attachmentId)}",
            accessToken = accessToken
        )
        ensureOk(status, json, "下载附件")
        val contentBytes = json?.str("contentBytes")
            ?: throw IllegalStateException("该附件类型暂不支持下载。")
        return Base64.decode(contentBytes, Base64.DEFAULT)
    }

    private fun htmlReferencesCid(html: String, cid: String): Boolean {
        val variants = if (cid.contains('@')) listOf(cid, cid.replace("@", "%40")) else listOf(cid)
        return variants.any { variant ->
            Regex("cid:" + Regex.escape(variant) + "(?![A-Za-z0-9._@%\\-])", RegexOption.IGNORE_CASE)
                .containsMatchIn(html)
        }
    }

    private fun replaceCidReferences(html: String, cid: String, replacement: String): String {
        var out = html
        val variants = if (cid.contains('@')) listOf(cid, cid.replace("@", "%40")) else listOf(cid)
        for (variant in variants) {
            out = Regex("cid:" + Regex.escape(variant) + "(?![A-Za-z0-9._@%\\-])", RegexOption.IGNORE_CASE)
                .replace(out) { replacement }
        }
        return out
    }

    private fun request(
        method: String,
        path: String,
        accessToken: String,
        jsonBody: JsonObject? = null
    ): Pair<Int, JsonObject?> {
        val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Accept", "application/json")
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }
        try {
            if (jsonBody != null) {
                val bytes = jsonBody.toString().toByteArray(Charsets.UTF_8)
                conn.setFixedLengthStreamingMode(bytes.size)
                conn.outputStream.use { it.write(bytes) }
            }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream?.let { readLimitedUtf8(it, 12 * 1024 * 1024) }.orEmpty().trim()
            val json = if (text.startsWith("{")) {
                runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
            } else {
                null
            }
            return status to json
        } finally {
            conn.disconnect()
        }
    }

    private fun readLimitedUtf8(stream: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        stream.use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                val take = minOf(read, maxBytes - total)
                if (take > 0) {
                    out.write(buf, 0, take)
                    total += take
                }
                if (total >= maxBytes) break
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    private fun ensureOk(status: Int, json: JsonObject?, action: String) {
        if (status in 200..299) return
        val errObj = json?.obj("error")
        val code = errObj?.str("code").orEmpty()
        val msg = errObj?.str("message").orEmpty().trim()
        if (status == 401 || code.equals("InvalidAuthenticationToken", ignoreCase = true)) {
            throw IllegalStateException("Outlook 授权已失效或需更新权限，请重新登录该账号。")
        }
        val detail = listOf(code, msg).filter { it.isNotBlank() }.joinToString(": ").take(200)
        throw IllegalStateException(
            if (detail.isNotBlank()) "Outlook $action 失败：$detail"
            else "Outlook $action 失败（HTTP $status）。"
        )
    }
}
