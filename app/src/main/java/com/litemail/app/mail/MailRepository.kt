package com.litemail.app.mail

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import javax.mail.Flags

/**
 * Coordinates encrypted multi-account storage, local SQLite cache, and IMAP/SMTP operations.
 */
class MailRepository(
    private val accountStore: MailAccountStore,
    private val database: MailDatabase,
    private val protocol: MailProtocolClient = MailProtocolClient(),
    private val oauthClient: OutlookOAuthClient = OutlookOAuthClient({ "" }),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    val accounts: StateFlow<List<MailAccount>> = accountStore.accounts

    private val _dataChanged = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    val dataChanged: SharedFlow<Unit> = _dataChanged.asSharedFlow()

    suspend fun awaitAccounts(): List<MailAccount> = accountStore.awaitLoaded()

    fun accountsMap(): Map<String, MailAccount> =
        accountStore.snapshot().associateBy { it.id }

    /**
     * 解析真正用于 IMAP/SMTP 登录的凭证：
     * 普通邮箱返回授权码/密码；Outlook 返回可用的 OAuth access_token（过期时用 refresh_token 续期并回写本地）。
     * [rawCredential] 用于新增/编辑账号时传入尚未落库的凭证。
     */
    private suspend fun resolveLoginSecret(
        account: MailAccount,
        rawCredential: String? = null,
        persist: Boolean = true
    ): String {
        val stored = rawCredential ?: accountStore.getPassword(account.id)
        if (!MailProviderKind.requiresOAuth(account.provider)) return stored
        val credential = OutlookCredential.fromJson(stored)
            ?: throw IllegalStateException(
                "Outlook 账号尚未完成 Microsoft 授权，请在「设置 → 轻邮箱账号」删除该账号后重新添加并登录 Microsoft 账号。"
            )
        if (credential.isAccessTokenUsable()) return credential.accessToken
        val refreshed = credential.withToken(oauthClient.refresh(credential.refreshToken))
        if (persist) {
            accountStore.updatePasswordSilently(account.id, refreshed.toJson())
        }
        return refreshed.accessToken
    }

    suspend fun verifyAndAddAccount(
        address: String,
        displayName: String,
        alias: String,
        provider: MailProviderKind,
        imap: MailServerSettings,
        smtp: MailServerSettings?,
        password: String,
        setAsDefault: Boolean
    ): MailAccount = withContext(ioDispatcher) {
        val cleanAddress = address.trim()
        val normalizedImap = imap.copy(
            host = imap.host.trim(),
            username = imap.username.trim().ifEmpty { cleanAddress }
        )
        val normalizedSmtp = smtp?.takeIf { it.host.isNotBlank() }?.copy(
            host = smtp.host.trim(),
            username = smtp.username.trim().ifEmpty { cleanAddress }
        )
        val oauth = MailProviderKind.requiresOAuth(provider)
        var storedCredential = password
        val loginSecret = if (oauth) {
            val credential = OutlookCredential.fromJson(password)
                ?: throw IllegalStateException("Outlook 授权信息无效，请重新登录 Microsoft 账号。")
            val resolved = if (credential.isAccessTokenUsable()) {
                credential
            } else {
                credential.withToken(oauthClient.refresh(credential.refreshToken))
            }
            storedCredential = resolved.toJson()
            resolved.accessToken
        } else {
            password
        }
        protocol.verifyAccount(normalizedImap, normalizedSmtp, loginSecret, oauth)

        val saved = accountStore.addAccount(
            MailAccount(
                address = cleanAddress,
                displayName = displayName.trim(),
                alias = alias.trim(),
                provider = provider,
                imap = normalizedImap,
                smtp = normalizedSmtp,
                isDefault = setAsDefault
            ),
            password = storedCredential
        )

        // Discover folders right away (best-effort)
        runCatching {
            val folders = protocol.listFolders(saved, loginSecret)
            database.upsertFolders(saved.id, folders)
        }
        _dataChanged.tryEmit(Unit)
        saved
    }

    suspend fun updateAccount(
        existing: MailAccount,
        displayName: String,
        alias: String,
        imap: MailServerSettings,
        smtp: MailServerSettings?,
        newPassword: String?,
        setAsDefault: Boolean
    ): MailAccount = withContext(ioDispatcher) {
        val normalizedImap = imap.copy(
            host = imap.host.trim(),
            username = imap.username.trim().ifEmpty { existing.address }
        )
        val normalizedSmtp = smtp?.takeIf { it.host.isNotBlank() }?.copy(
            host = smtp.host.trim(),
            username = smtp.username.trim().ifEmpty { existing.address }
        )
        val needsVerify = !newPassword.isNullOrEmpty() ||
            normalizedImap != existing.imap ||
            normalizedSmtp != existing.smtp

        if (needsVerify) {
            val effectivePassword = newPassword?.takeIf { it.isNotEmpty() }
                ?: accountStore.getPassword(existing.id)
            val loginSecret = resolveLoginSecret(
                account = existing,
                rawCredential = effectivePassword,
                persist = newPassword.isNullOrEmpty()
            )
            protocol.verifyAccount(
                normalizedImap,
                normalizedSmtp,
                loginSecret,
                MailProviderKind.requiresOAuth(existing.provider)
            )
        }

        val updated = accountStore.updateAccount(
            existing.copy(
                displayName = displayName.trim(),
                alias = alias.trim(),
                imap = normalizedImap,
                smtp = normalizedSmtp,
                isDefault = setAsDefault || existing.isDefault
            ),
            newPassword = newPassword?.takeIf { it.isNotEmpty() }
        )
        _dataChanged.tryEmit(Unit)
        updated
    }

    suspend fun testAccountConnection(accountId: String) = withContext(ioDispatcher) {
        val account = accountStore.awaitLoaded().firstOrNull { it.id == accountId }
            ?: throw IllegalStateException("找不到该邮箱账号。")
        val password = resolveLoginSecret(account)
        protocol.verifyAccount(account.imap, account.smtp, password, MailProviderKind.requiresOAuth(account.provider))
    }

    suspend fun deleteAccount(accountId: String) = withContext(ioDispatcher) {
        accountStore.deleteAccount(accountId)
        database.deleteAccountData(accountId)
        _dataChanged.tryEmit(Unit)
    }

    suspend fun setDefaultAccount(accountId: String) = withContext(ioDispatcher) {
        accountStore.setDefaultAccount(accountId)
        _dataChanged.tryEmit(Unit)
    }

    suspend fun moveAccount(accountId: String, delta: Int) = withContext(ioDispatcher) {
        accountStore.moveAccount(accountId, delta)
        _dataChanged.tryEmit(Unit)
    }

    suspend fun listLocalFolders(accountId: String?): List<MailFolder> = withContext(ioDispatcher) {
        database.listFolders(accountId)
    }

    suspend fun queryLocalMessages(
        accountId: String?,
        folderRole: MailFolderRole,
        folderPath: String?,
        filter: MailFilter,
        query: String
    ): List<MailMessageSummary> = withContext(ioDispatcher) {
        database.queryMessages(
            accountsById = accountsMap(),
            accountId = accountId,
            folderRole = folderRole,
            folderPath = folderPath,
            filter = filter,
            query = query
        )
    }

    suspend fun countInboxUnread(accountId: String? = null): Int = withContext(ioDispatcher) {
        database.countInboxUnread(accountId)
    }

    suspend fun countUnreadByAccount(): Map<String, Int> = withContext(ioDispatcher) {
        database.countUnreadByAccount()
    }

    suspend fun getLocalDetail(localId: String): MailMessageDetail? = withContext(ioDispatcher) {
        database.getMessageDetail(localId, accountsMap())
    }

    /**
     * Syncs folders (if empty or forced) and target folder messages for one account or all accounts.
     * Returns pair of (hasMoreOlderMessages, firstNonFatalError).
     */
    suspend fun syncScope(
        accountId: String?,
        folderRole: MailFolderRole,
        folderPath: String?,
        limitPerAccount: Int = 50,
        refreshFolders: Boolean = false
    ): Pair<Boolean, String?> = withContext(ioDispatcher) {
        val targetAccounts = accountStore.awaitLoaded().let { all ->
            if (accountId != null) all.filter { it.id == accountId } else all
        }
        if (targetAccounts.isEmpty()) return@withContext (false to null)

        var hasMore = false
        var firstError: String? = null

        for (account in targetAccounts) {
            val password = try {
                resolveLoginSecret(account)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (firstError == null) {
                    firstError = "${account.uiLabel}：${e.message ?: "Outlook 授权失效"}"
                }
                continue
            }
            if (password.isBlank()) {
                if (firstError == null) {
                    firstError = if (MailProviderKind.requiresOAuth(account.provider)) {
                        "${account.uiLabel} 需要重新登录 Microsoft 账号授权。"
                    } else {
                        "${account.uiLabel} 缺少授权码，请重新编辑保存。"
                    }
                }
                continue
            }
            val result = runCatching {
                var folders = database.listFolders(account.id)
                if (folders.isEmpty() || refreshFolders) {
                    val discovered = protocol.listFolders(account, password)
                    database.upsertFolders(account.id, discovered)
                    folders = database.listFolders(account.id)
                }

                val targetFolder = when {
                    folderPath != null && accountId != null ->
                        folders.firstOrNull { it.remotePath == folderPath }
                    else ->
                        folders.firstOrNull { it.role == folderRole }
                } ?: if (folderRole == MailFolderRole.INBOX) {
                    MailFolder(
                        id = MailPresets.makeFolderId(account.id, "INBOX"),
                        accountId = account.id,
                        remotePath = "INBOX",
                        name = "收件箱",
                        role = MailFolderRole.INBOX
                    )
                } else {
                    null
                }

                if (targetFolder != null) {
                    val existingUids = database.getLocalUids(account.id, targetFolder.remotePath)
                    val loadedBodyUids = database.queryMessages(
                        accountsById = accountsMap(),
                        accountId = account.id,
                        folderRole = targetFolder.role,
                        folderPath = targetFolder.remotePath
                    ).filter { it.bodyLoaded }.mapTo(HashSet()) { it.uid }

                    val syncResult = protocol.syncFolder(
                        account = account,
                        password = password,
                        folder = targetFolder,
                        limit = limitPerAccount,
                        existingBodyLoadedUids = loadedBodyUids,
                        prefetchBodyCount = if (targetFolder.role == MailFolderRole.INBOX) 12 else 6
                    )

                    val prevValidity = database.getFolderUidValidity(account.id, targetFolder.remotePath)
                    if (prevValidity > 0L && syncResult.uidValidity > 0L && prevValidity != syncResult.uidValidity) {
                        database.clearFolderMessages(account.id, targetFolder.remotePath)
                    }
                    if (syncResult.uidValidity > 0L) {
                        database.setFolderUidValidity(account.id, targetFolder.remotePath, syncResult.uidValidity)
                    }

                    // Remove local UIDs within the synced window that vanished from server
                    val minWindowUid = syncResult.remoteWindowUids.minOrNull()
                    if (minWindowUid != null) {
                        val vanished = existingUids.filter { it >= minWindowUid && it !in syncResult.remoteWindowUids }
                        if (vanished.isNotEmpty()) {
                            database.deleteUids(account.id, targetFolder.remotePath, vanished)
                        }
                    } else if (syncResult.totalRemoteCount == 0) {
                        database.clearFolderMessages(account.id, targetFolder.remotePath)
                    }

                    database.upsertMessageHeaders(syncResult.syncedSummaries)
                    for ((localId, body) in syncResult.prefetchedBodies) {
                        database.saveMessageBody(
                            localId = localId,
                            plainBody = body.plainBody,
                            htmlBody = body.htmlBody,
                            snippet = body.snippet,
                            attachments = body.attachments
                        )
                    }
                    database.refreshFolderUnreadCounts(account.id)
                    if (syncResult.totalRemoteCount > limitPerAccount) {
                        hasMore = true
                    }
                }
            }
            result.exceptionOrNull()?.let { err ->
                if (firstError == null) {
                    firstError = "${account.uiLabel}：${err.message ?: "同步失败"}"
                }
            }
        }
        _dataChanged.tryEmit(Unit)
        hasMore to firstError
    }

    suspend fun ensureMessageDetail(localId: String): MailMessageDetail = withContext(ioDispatcher) {
        val current = database.getMessageDetail(localId, accountsMap())
            ?: throw IllegalStateException("邮件不存在。")
        if (current.summary.bodyLoaded) return@withContext current

        val account = accountStore.awaitLoaded().firstOrNull { it.id == current.summary.accountId }
            ?: return@withContext current
        val password = resolveLoginSecret(account)
        val parsed = protocol.fetchMessageBody(
            account = account,
            password = password,
            folderPath = current.summary.folderPath,
            uid = current.summary.uid
        )
        database.saveMessageBody(
            localId = localId,
            plainBody = parsed.plainBody,
            htmlBody = parsed.htmlBody,
            snippet = parsed.snippet,
            attachments = parsed.attachments
        )
        _dataChanged.tryEmit(Unit)
        database.getMessageDetail(localId, accountsMap()) ?: current
    }

    suspend fun setReadState(summary: MailMessageSummary, unread: Boolean) = withContext(ioDispatcher) {
        database.updateLocalReadState(summary.localId, unread)
        database.refreshFolderUnreadCounts(summary.accountId)
        _dataChanged.tryEmit(Unit)

        val account = accountStore.awaitLoaded().firstOrNull { it.id == summary.accountId } ?: return@withContext
        val password = resolveLoginSecret(account)
        runCatching {
            protocol.setFlag(account, password, summary.folderPath, summary.uid, Flags.Flag.SEEN, !unread)
        }
    }

    suspend fun setStarredState(summary: MailMessageSummary, starred: Boolean) = withContext(ioDispatcher) {
        database.updateLocalStarState(summary.localId, starred)
        _dataChanged.tryEmit(Unit)

        val account = accountStore.awaitLoaded().firstOrNull { it.id == summary.accountId } ?: return@withContext
        val password = resolveLoginSecret(account)
        runCatching {
            protocol.setFlag(account, password, summary.folderPath, summary.uid, Flags.Flag.FLAGGED, starred)
        }
    }

    suspend fun removeLocalMessage(localId: String): MailMessageDetail? = withContext(ioDispatcher) {
        val snapshot = database.getMessageDetail(localId, accountsMap())
        if (snapshot != null) {
            database.deleteMessage(localId)
            database.refreshFolderUnreadCounts(snapshot.summary.accountId)
            _dataChanged.tryEmit(Unit)
        }
        snapshot
    }

    suspend fun restoreLocalMessage(detail: MailMessageDetail) = withContext(ioDispatcher) {
        database.restoreMessage(detail)
        database.refreshFolderUnreadCounts(detail.summary.accountId)
        _dataChanged.tryEmit(Unit)
    }

    suspend fun commitRemoteDelete(summary: MailMessageSummary) = withContext(ioDispatcher) {
        val account = accountStore.awaitLoaded().firstOrNull { it.id == summary.accountId } ?: return@withContext
        val password = resolveLoginSecret(account)
        val trashPath = database.listFolders(account.id)
            .firstOrNull { it.role == MailFolderRole.TRASH }
            ?.remotePath
        protocol.deleteMessage(account, password, summary.folderPath, summary.uid, trashPath)
    }

    suspend fun downloadAttachment(
        summary: MailMessageSummary,
        attachmentIndex: Int
    ): DownloadedAttachment = withContext(ioDispatcher) {
        val account = accountStore.awaitLoaded().firstOrNull { it.id == summary.accountId }
            ?: throw IllegalStateException("找不到对应邮箱账号。")
        val password = resolveLoginSecret(account)
        protocol.downloadAttachment(account, password, summary.folderPath, summary.uid, attachmentIndex)
    }

    suspend fun sendMail(request: OutgoingMailRequest) = withContext(ioDispatcher) {
        val account = accountStore.awaitLoaded().firstOrNull { it.id == request.accountId }
            ?: throw IllegalStateException("请先选择有效的发件邮箱账号。")
        val password = resolveLoginSecret(account)
        val sentPath = database.listFolders(account.id)
            .firstOrNull { it.role == MailFolderRole.SENT }
            ?.remotePath
        protocol.sendMail(account, password, request, sentPath)
    }

    suspend fun sendQuickReply(
        detail: MailMessageDetail,
        replyText: String
    ): MailMessageDetail = withContext(ioDispatcher) {
        val target = detail.summary.fromAddress.trim()
        if (target.isEmpty()) throw IllegalStateException("该邮件没有有效的发件人地址，无法回复。")
        val rawSubj = detail.summary.subject.trim()
        val replySubject = if (rawSubj.startsWith("Re:", ignoreCase = true)) rawSubj else "Re: $rawSubj"
        sendMail(
            OutgoingMailRequest(
                accountId = detail.summary.accountId,
                to = target,
                subject = replySubject,
                textBody = replyText,
                inReplyTo = detail.summary.messageIdHeader,
                references = detail.summary.referencesHeader
            )
        )
        val record = MailReplyRecord(text = replyText, timestampMillis = System.currentTimeMillis())
        database.appendQuickReply(detail.summary.localId, record)
        _dataChanged.tryEmit(Unit)
        database.getMessageDetail(detail.summary.localId, accountsMap()) ?: detail.copy(
            quickReplies = detail.quickReplies + record
        )
    }
}
