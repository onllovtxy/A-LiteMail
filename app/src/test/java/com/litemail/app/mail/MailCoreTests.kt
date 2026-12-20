package com.litemail.app.mail

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MailCoreTests {

    @Test
    fun presetsAndSecurityValidationWorkAsExpected() {
        assertEquals(MailProviderKind.QQ, MailPresets.detectProviderKind("alice@qq.com"))
        assertEquals(MailProviderKind.QQ, MailPresets.detectProviderKind("bob@foxmail.com"))
        assertEquals(MailProviderKind.NETEASE, MailPresets.detectProviderKind("u@163.com"))
        assertEquals(MailProviderKind.NETEASE, MailPresets.detectProviderKind("u@126.com"))
        assertEquals(MailProviderKind.NETEASE, MailPresets.detectProviderKind("u@yeah.net"))
        assertEquals(MailProviderKind.NETEASE, MailPresets.detectProviderKind("u@188.com"))
        assertEquals(MailProviderKind.MAIL139, MailPresets.detectProviderKind("13800138000@139.com"))
        assertEquals(MailProviderKind.MAIL139, MailPresets.detectProviderKind("a@10086.cn"))
        assertEquals(MailProviderKind.OUTLOOK, MailPresets.detectProviderKind("u@outlook.com"))
        assertEquals(MailProviderKind.OUTLOOK, MailPresets.detectProviderKind("u@hotmail.com"))
        assertEquals(MailProviderKind.OUTLOOK, MailPresets.detectProviderKind("u@live.com"))
        assertEquals(MailProviderKind.OUTLOOK, MailPresets.detectProviderKind("u@msn.com"))
        assertNull(MailPresets.detectProviderKind("dev@custom.org"))
        assertTrue(MailProviderKind.requiresOAuth(MailProviderKind.OUTLOOK))
        assertFalse(MailProviderKind.requiresOAuth(MailProviderKind.QQ))

        val qq = MailPresets.resolvePreset(MailProviderKind.QQ, "alice@qq.com")
        assertNotNull(qq)
        assertEquals("imap.qq.com", qq!!.imapHost)
        assertEquals(993, qq.imapPort)
        assertEquals("smtp.qq.com", qq.smtpHost)
        assertEquals(465, qq.smtpPort)

        val netease126 = MailPresets.resolvePreset(MailProviderKind.NETEASE, "bob@126.com")
        assertEquals("imap.126.com", netease126!!.imapHost)
        assertEquals("smtp.126.com", netease126.smtpHost)

        val mail139 = MailPresets.resolvePreset(MailProviderKind.MAIL139, "139@139.com")
        assertEquals("imap.139.com", mail139!!.imapHost)
        assertEquals("smtp.139.com", mail139.smtpHost)

        val outlook = MailPresets.resolvePreset(MailProviderKind.OUTLOOK, "u@outlook.com")
        assertNotNull(outlook)
        assertEquals("outlook.office365.com", outlook!!.imapHost)
        assertEquals(993, outlook.imapPort)
        assertEquals(MailSecurity.TLS, outlook.imapSecurity)
        assertEquals("smtp-mail.outlook.com", outlook.smtpHost)
        assertEquals(587, outlook.smtpPort)
        assertEquals(MailSecurity.STARTTLS, outlook.smtpSecurity)
        assertEquals("outlook.office365.com", MailPresets.guessHost("u@outlook.com", "imap"))
        assertEquals("smtp-mail.outlook.com", MailPresets.guessHost("u@hotmail.com", "smtp"))

        assertTrue(MailPresets.needsImapId("imap.163.com"))
        assertTrue(MailPresets.needsImapId("imap.126.com"))
        assertTrue(MailPresets.needsImapId("mail.company.cn", "* OK Coremail System IMAP4"))
        assertFalse(MailPresets.needsImapId("imap.qq.com", "* OK QQMail IMAP4"))

        assertTrue(MailPresets.isOnThisComputer("localhost"))
        assertTrue(MailPresets.isOnThisComputer("127.0.0.1"))
        assertTrue(MailPresets.isOnThisComputer("::1"))
        assertFalse(MailPresets.isOnThisComputer("imap.qq.com"))

        val remotePlain = MailServerSettings("imap.example.com", 143, MailSecurity.NONE)
        assertNotNull(remotePlain.validateSecurity())

        val localPlain = MailServerSettings("127.0.0.1", 3143, MailSecurity.NONE)
        assertNull(localPlain.validateSecurity())
    }

    @Test
    fun outlookOAuthCredentialRoundTripsAndRefreshes() {
        val now = 1_700_000_000_000L
        val token = OutlookToken(accessToken = "access-1", refreshToken = "refresh-1", expiresInSeconds = 3600)
        val credential = OutlookCredential.fromToken(token, now)
        assertNotNull(credential)
        assertEquals("refresh-1", credential!!.refreshToken)
        assertTrue(credential.isAccessTokenUsable(now))
        assertTrue(credential.isAccessTokenUsable(now + 2_000_000L))
        assertFalse(credential.isAccessTokenUsable(now + 3_000_000L))
        assertFalse(credential.isAccessTokenUsable(now + 3_600_000L))

        assertEquals(credential, OutlookCredential.fromJson(credential.toJson()))

        val refreshed = credential.withToken(
            OutlookToken(accessToken = "access-2", refreshToken = null, expiresInSeconds = 3600),
            now + 1_000L
        )
        assertEquals("refresh-1", refreshed.refreshToken)
        assertEquals("access-2", refreshed.accessToken)
        assertTrue(refreshed.isAccessTokenUsable(now + 1_000L))

        assertNull(OutlookCredential.fromJson("plain-password"))
        assertNull(OutlookCredential.fromJson("""{"refreshToken":""}"""))
        assertNull(OutlookCredential.fromToken(OutlookToken("access", null, 3600)))
    }

    @Test
    fun outlookClientIdSettingPersists() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        OutlookOAuthSettings.saveClientId(context, "  1234abcd  ")
        assertEquals("1234abcd", OutlookOAuthSettings.clientId(context))
        OutlookOAuthSettings.saveClientId(context, "")
        assertEquals("", OutlookOAuthSettings.clientId(context))
    }

    @Test
    fun outlookPkceMatchesRfc7636Vector() {
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            OutlookPkce.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk")
        )
        val verifier = OutlookPkce.generateVerifier()
        assertTrue(verifier.length in 43..128)
        assertTrue(verifier.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertEquals(43, OutlookPkce.challenge(verifier).length)
    }

    @Test
    fun outlookAuthSessionUsesCustomSchemeAndVerifiesState() {
        val client = OutlookOAuthClient(clientIdProvider = { "test-client-id" })
        val session = client.beginAuthorization(loginHint = "xiaoqi20119@outlook.com")
        assertEquals("litemail://oauth/callback", session.redirectUri)
        assertTrue(
            session.authorizeUrl.startsWith(
                "https://login.microsoftonline.com/common/oauth2/v2.0/authorize?"
            )
        )
        assertTrue(session.authorizeUrl.contains("client_id=test-client-id"))
        assertTrue(session.authorizeUrl.contains("response_type=code"))
        assertTrue(session.authorizeUrl.contains("code_challenge_method=S256"))
        assertTrue(session.authorizeUrl.contains("redirect_uri=litemail%3A%2F%2Foauth%2Fcallback"))
        assertTrue(session.authorizeUrl.contains("state=${session.state}"))
        assertTrue(session.authorizeUrl.contains("offline_access"))
        assertTrue(session.authorizeUrl.contains("Mail.ReadWrite"))
        assertTrue(session.authorizeUrl.contains("Mail.Send"))
        assertTrue(session.authorizeUrl.contains("login_hint=xiaoqi20119%40outlook.com"))
        assertEquals(43, session.codeVerifier.length)

        val noHintSession = client.beginAuthorization()
        assertFalse(noHintSession.authorizeUrl.contains("login_hint="))

        val validUri = android.net.Uri.parse("litemail://oauth/callback?code=abc123&state=${session.state}")
        assertTrue(OutlookOAuthCallback.isCallbackUri(validUri))
        assertEquals("abc123", client.parseCallbackCode(session, validUri))

        val badStateUri = android.net.Uri.parse("litemail://oauth/callback?code=abc123&state=wrong")
        val failed = runCatching { client.parseCallbackCode(session, badStateUri) }
        assertTrue(failed.isFailure)
    }

    @Test
    fun outlookExplainErrorPreservesServerKindAndDetail() {
        val client = MailProtocolClient()
        val imapMsg = client.explainError(
            host = "outlook.office365.com",
            error = javax.mail.AuthenticationFailedException("AUTHENTICATE failed. User is authenticated but not connected."),
            isSmtp = false,
            oauth = true
        )
        assertTrue(imapMsg.contains("Outlook 收件服务器认证失败"))
        assertTrue(imapMsg.contains("User is authenticated but not connected"))
        assertFalse(imapMsg.contains("移除该账号"))

        val smtpMsg = client.explainError(
            host = "smtp-mail.outlook.com",
            error = RuntimeException("535 5.7.3 Authentication unsuccessful"),
            isSmtp = true,
            oauth = true
        )
        assertTrue(smtpMsg.contains("Outlook 发件服务器认证失败"))
        assertTrue(smtpMsg.contains("535 5.7.3 Authentication unsuccessful"))
    }

    @Test
    fun graphClientParsesFoldersMessagesAndBuildsSendPayload() {
        val uid1 = MailGraphClient.stableUidFromRemoteId("AAMkAGVmMDEzMTM4")
        val uid2 = MailGraphClient.stableUidFromRemoteId("AAMkAGVmMDEzMTM4")
        val uid3 = MailGraphClient.stableUidFromRemoteId("AAMkAGVmMDEzMTM5")
        assertTrue(uid1 > 0L)
        assertEquals(uid1, uid2)
        assertTrue(uid1 != uid3)

        val foldersJson = com.google.gson.JsonParser.parseString(
            """
            [
              {"id":"id-inbox","displayName":"Inbox","unreadItemCount":3},
              {"id":"id-sent","displayName":"已发送邮件","unreadItemCount":0}
            ]
            """.trimIndent()
        ).asJsonArray
        val folders = MailGraphClient.parseFolderList(
            accountId = "acc-ol",
            foldersArray = foldersJson,
            wellKnownIdToRole = mapOf("id-inbox" to MailFolderRole.INBOX, "id-sent" to MailFolderRole.SENT)
        )
        assertEquals(2, folders.size)
        assertEquals(MailFolderRole.INBOX, folders[0].role)
        assertEquals("收件箱", folders[0].displayName)
        assertEquals(3, folders[0].unreadCount)
        assertEquals(MailFolderRole.SENT, folders[1].role)

        val acc = MailAccount(
            id = "acc-ol",
            address = "xiaoqi20119@outlook.com",
            provider = MailProviderKind.OUTLOOK,
            imap = MailServerSettings("outlook.office365.com", 993, MailSecurity.TLS, "xiaoqi20119@outlook.com")
        )
        val msgObj = com.google.gson.JsonParser.parseString(
            """
            {
              "id": "msg-abc-123",
              "subject": "测试邮件",
              "bodyPreview": "正文 摘要",
              "receivedDateTime": "2026-12-20T12:00:00Z",
              "isRead": false,
              "hasAttachments": true,
              "flag": {"flagStatus": "flagged"},
              "from": {"emailAddress": {"name": "张三", "address": "zs@qq.com"}},
              "toRecipients": [{"emailAddress": {"name": "Xiaoqi", "address": "xiaoqi20119@outlook.com"}}],
              "ccRecipients": []
            }
            """.trimIndent()
        ).asJsonObject
        val summary = MailGraphClient.parseMessageSummary(acc, folders[0], msgObj)
        assertNotNull(summary)
        assertEquals("msg-abc-123", summary!!.remoteId)
        assertEquals("张三", summary.fromName)
        assertEquals("zs@qq.com", summary.fromAddress)
        assertEquals("测试邮件", summary.subject)
        assertTrue(summary.unread)
        assertTrue(summary.starred)
        assertTrue(summary.hasAttachments)
        assertTrue(summary.sentAtMillis > 0L)

        val payload = MailGraphClient.buildSendMailPayload(
            OutgoingMailRequest(
                accountId = acc.id,
                to = "Bob <bob@qq.com>",
                cc = "carol@163.com",
                subject = "Hello",
                textBody = "Hi from Graph",
                attachments = listOf(OutgoingAttachment("a.txt", "text/plain", "ok".toByteArray()))
            )
        )
        assertTrue(payload.get("saveToSentItems").asBoolean)
        val msg = payload.getAsJsonObject("message")
        assertEquals("Hello", msg.get("subject").asString)
        assertEquals("bob@qq.com", msg.getAsJsonArray("toRecipients")[0].asJsonObject.getAsJsonObject("emailAddress").get("address").asString)
        assertEquals("carol@163.com", msg.getAsJsonArray("ccRecipients")[0].asJsonObject.getAsJsonObject("emailAddress").get("address").asString)
        assertEquals(1, msg.getAsJsonArray("attachments").size())
    }

    @Test
    fun modifiedUtf7AndRecipientsParseCorrectly() {
        assertEquals("INBOX", MailPresets.decodeModifiedUtf7("INBOX"))
        assertEquals("AT&T", MailPresets.decodeModifiedUtf7("AT&-T"))
        assertEquals("日本語", MailPresets.decodeModifiedUtf7("&ZeVnLIqe-"))
        assertEquals("Messages envoyés", MailPresets.decodeModifiedUtf7("Messages envoy&AOk-s"))

        val parsed = MailRecipientParser.parseList("Alice <alice@example.com>, bob@qq.com；\"张三\" <zs@163.com>")
        assertTrue(parsed.isSuccess)
        val list = parsed.getOrThrow()
        assertEquals(3, list.size)
        assertEquals("Alice", list[0].displayName)
        assertEquals("alice@example.com", list[0].email)
        assertNull(list[1].displayName)
        assertEquals("bob@qq.com", list[1].email)
        assertEquals("张三", list[2].displayName)
        assertEquals("zs@163.com", list[2].email)

        assertTrue(MailRecipientParser.parseList("broken-address").isFailure)
    }

    @Test
    fun htmlSanitizerStripsActiveContentAndRespectsRemoteImagePrivacy() {
        val raw = """
            <div>
              <script>alert(1)</script>
              <iframe src="https://evil.test"></iframe>
              <p onclick="steal()" style="position: fixed; z-index: 9999; color: #222; margin: 4px;">
                Hi <a href="javascript:alert(2)">click</a>
              </p>
              <img src="https://cdn.example.com/pixel.png" />
            </div>
        """.trimIndent()

        val sanitized = MailHtmlSanitizer.sanitizeHtml(raw)
        assertFalse(sanitized.contains("<script", ignoreCase = true))
        assertFalse(sanitized.contains("<iframe", ignoreCase = true))
        assertFalse(sanitized.contains("onclick", ignoreCase = true))
        assertFalse(sanitized.contains("javascript:", ignoreCase = true))
        assertFalse(sanitized.contains("position", ignoreCase = true))
        assertFalse(sanitized.contains("z-index", ignoreCase = true))
        assertTrue(sanitized.contains("color: #222"))

        assertTrue(MailHtmlSanitizer.hasRemoteImages(sanitized))
        assertFalse(MailHtmlSanitizer.hasRemoteImages("""<img src="cid:inline-1" />"""))

        val blocked = MailHtmlSanitizer.wrapForWebView(sanitized, allowRemoteImages = false)
        assertTrue(blocked.contains("img-src data: cid:;"))
        val allowed = MailHtmlSanitizer.wrapForWebView(sanitized, allowRemoteImages = true)
        assertTrue(allowed.contains("img-src data: cid: https: http:;"))
    }

    @Test
    fun accountStoreHandlesMultiAccountCrudAndSorting() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("mail_account_store_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val store = MailAccountStore(context, Dispatchers.Unconfined, customPrefs = prefs)
        store.awaitLoaded()

        val a1 = store.addAccount(
            MailAccount(
                address = "first@qq.com",
                alias = "工作",
                provider = MailProviderKind.QQ,
                imap = MailServerSettings("imap.qq.com", 993, MailSecurity.TLS, "first@qq.com"),
                smtp = MailServerSettings("smtp.qq.com", 465, MailSecurity.TLS, "first@qq.com")
            ),
            password = "auth-1"
        )
        assertTrue(a1.isDefault)
        assertEquals("auth-1", store.getPassword(a1.id))

        val a2 = store.addAccount(
            MailAccount(
                address = "second@163.com",
                alias = "生活",
                provider = MailProviderKind.NETEASE,
                imap = MailServerSettings("imap.163.com", 993, MailSecurity.TLS, "second@163.com"),
                smtp = MailServerSettings("smtp.163.com", 465, MailSecurity.TLS, "second@163.com"),
                isDefault = true
            ),
            password = "auth-2"
        )
        val afterAdd = store.snapshot()
        assertEquals(2, afterAdd.size)
        assertFalse(afterAdd.first { it.id == a1.id }.isDefault)
        assertTrue(afterAdd.first { it.id == a2.id }.isDefault)

        store.updateAccount(a1.copy(alias = "副号"), newPassword = "auth-1-new")
        assertEquals("auth-1-new", store.getPassword(a1.id))
        assertEquals("副号", store.snapshot().first { it.id == a1.id }.alias)

        store.moveAccount(a2.id, -1)
        assertEquals(listOf(a2.id, a1.id), store.snapshot().map { it.id })

        store.deleteAccount(a2.id)
        val remaining = store.snapshot()
        assertEquals(1, remaining.size)
        assertEquals(a1.id, remaining.first().id)
        assertTrue(remaining.first().isDefault)
    }

    @Test
    fun mailDatabaseQueriesFiltersSearchAndQuickReplies() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase("xixi_lite_mail.db")
        val db = MailDatabase(context)
        try {
            val acc = MailAccount(
                id = "acc-1",
                address = "chef@qq.com",
                alias = "御膳",
                provider = MailProviderKind.QQ,
                imap = MailServerSettings("imap.qq.com", 993, MailSecurity.TLS, "chef@qq.com")
            )
            val accMap = mapOf(acc.id to acc)
            db.upsertFolders(
                acc.id,
                listOf(
                    MailFolder(MailPresets.makeFolderId(acc.id, "INBOX"), acc.id, "INBOX", "收件箱", MailFolderRole.INBOX, 1L, 1),
                    MailFolder(MailPresets.makeFolderId(acc.id, "Sent"), acc.id, "Sent", "已发送", MailFolderRole.SENT, 2L, 0)
                )
            )

            val m1 = MailMessageSummary(
                localId = MailPresets.makeLocalId(acc.id, "INBOX", 101L),
                accountId = acc.id,
                accountLabel = acc.uiLabel,
                accountAddress = acc.address,
                accountTag = acc.shortTag,
                folderPath = "INBOX",
                folderRole = MailFolderRole.INBOX,
                folderName = "收件箱",
                uid = 101L,
                fromName = "大厨小七",
                fromAddress = "chef7@163.com",
                toList = "chef@qq.com",
                ccList = "",
                subject = "今晚火锅采购清单",
                snippet = "毛肚、肥牛、菌菇汤底已下单",
                sentAtMillis = 2_000_000L,
                unread = true,
                starred = true,
                hasAttachments = true,
                attachmentsCount = 1,
                messageIdHeader = "<m1@163.com>"
            )
            val m2 = m1.copy(
                localId = MailPresets.makeLocalId(acc.id, "INBOX", 102L),
                uid = 102L,
                subject = "周末踏青安排",
                snippet = "上午九点出发",
                sentAtMillis = 1_000_000L,
                unread = false,
                starred = false,
                hasAttachments = false,
                attachmentsCount = 0
            )
            db.upsertMessageHeaders(listOf(m1, m2))

            assertEquals(2, db.queryMessages(accMap, filter = MailFilter.ALL).size)
            assertEquals(1, db.queryMessages(accMap, filter = MailFilter.UNREAD).size)
            assertEquals(1, db.queryMessages(accMap, filter = MailFilter.STARRED).size)
            assertEquals(1, db.queryMessages(accMap, filter = MailFilter.ATTACHMENTS).size)
            assertEquals(1, db.queryMessages(accMap, query = "火锅").size)
            assertEquals(1, db.countInboxUnread())
            assertEquals(1, db.countUnreadByAccount()[acc.id])

            db.saveMessageBody(
                localId = m1.localId,
                plainBody = "详细采购表请见附件。",
                htmlBody = "<p>详细采购表请见附件。</p>",
                snippet = "详细采购表请见附件",
                attachments = listOf(MailAttachmentMeta(0, "list.pdf", "application/pdf", 2048L))
            )
            db.appendQuickReply(m1.localId, MailReplyRecord("收到，马上看！", 2_005_000L))
            val detail = db.getMessageDetail(m1.localId, accMap)
            assertNotNull(detail)
            assertTrue(detail!!.summary.bodyLoaded)
            assertEquals(1, detail.attachments.size)
            assertEquals(1, detail.quickReplies.size)
            assertEquals("收到，马上看！", detail.quickReplies.first().text)

            db.deleteMessage(m1.localId)
            assertEquals(1, db.queryMessages(accMap).size)
            db.restoreMessage(detail)
            assertEquals(2, db.queryMessages(accMap).size)

            val gMsg = m1.copy(
                localId = MailPresets.makeLocalId(acc.id, "INBOX", 9001L),
                uid = 9001L,
                sentAtMillis = 3_000_000L,
                remoteId = "graph-id-9001"
            )
            val gStale = m1.copy(
                localId = MailPresets.makeLocalId(acc.id, "INBOX", 9002L),
                uid = 9002L,
                sentAtMillis = 2_500_000L,
                remoteId = "graph-id-9002"
            )
            db.upsertMessageHeaders(listOf(gMsg, gStale))
            assertEquals("graph-id-9001", db.getMessageDetail(gMsg.localId, accMap)?.summary?.remoteId)
            db.deleteVanishedSince(acc.id, "INBOX", minSentAtMillis = 2_500_000L, keepUids = setOf(9001L))
            assertNotNull(db.getMessageDetail(gMsg.localId, accMap))
            assertNull(db.getMessageDetail(gStale.localId, accMap))
            assertNotNull(db.getMessageDetail(m2.localId, accMap))

            db.deleteAccountData(acc.id)
            assertEquals(0, db.queryMessages(accMap).size)
            assertEquals(0, db.listFolders(acc.id).size)
        } finally {
            db.close()
            context.deleteDatabase("xixi_lite_mail.db")
        }
    }
}
