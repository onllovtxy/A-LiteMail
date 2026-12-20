package com.litemail.app.mail

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class FolderOption(
    val role: MailFolderRole,
    val remotePath: String?, // null when aggregated across all accounts
    val label: String,
    val unreadCount: Int
)

data class UndoDeleteBanner(
    val detail: MailMessageDetail,
    val message: String = "已删除"
)

data class MailUiState(
    val accounts: List<MailAccount> = emptyList(),
    val accountsLoaded: Boolean = false,
    val selectedAccountId: String? = null, // null = 全部邮箱
    val folderOptions: List<FolderOption> = defaultFolderOptions(),
    val selectedFolderRole: MailFolderRole = MailFolderRole.INBOX,
    val selectedFolderPath: String? = null,
    val activeFilter: MailFilter = MailFilter.ALL,
    val searchQuery: String = "",
    val messages: List<MailMessageSummary> = emptyList(),
    val inboxUnreadCount: Int = 0,
    val unreadByAccount: Map<String, Int> = emptyMap(),
    val syncing: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMoreRemote: Boolean = false,
    val initialSyncTriggered: Boolean = false,
    val selectedDetail: MailMessageDetail? = null,
    val detailLoading: Boolean = false,
    val downloadingAttachmentKeys: Set<String> = emptySet(),
    val downloadedAttachmentKeys: Set<String> = emptySet(),
    val sending: Boolean = false,
    val accountBusy: Boolean = false,
    val undoDelete: UndoDeleteBanner? = null,
    val toastMessage: String? = null,
    val errorMessage: String? = null
) {
    val activeAccount: MailAccount?
        get() = selectedAccountId?.let { id -> accounts.firstOrNull { it.id == id } }

    val defaultSendAccount: MailAccount?
        get() = activeAccount ?: accounts.firstOrNull { it.isDefault } ?: accounts.firstOrNull()

    val currentFolderLabel: String
        get() = folderOptions.firstOrNull {
            it.role == selectedFolderRole && (it.remotePath == selectedFolderPath || selectedAccountId == null)
        }?.label ?: selectedFolderRole.label
}

private fun defaultFolderOptions(): List<FolderOption> = listOf(
    FolderOption(MailFolderRole.INBOX, null, "收件箱", 0),
    FolderOption(MailFolderRole.SENT, null, "已发送", 0),
    FolderOption(MailFolderRole.DRAFTS, null, "草稿箱", 0),
    FolderOption(MailFolderRole.TRASH, null, "已删除", 0)
)

class MailViewModel(
    private val repo: MailRepository,
    private val oauthClient: OutlookOAuthClient,
    private val appContext: Context
) : ViewModel() {

    companion object {
        fun factory(
            repo: MailRepository,
            oauthClient: OutlookOAuthClient,
            appContext: Context
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MailViewModel(repo, oauthClient, appContext.applicationContext) as T
            }
        }
    }

    private val _state = MutableStateFlow(MailUiState())
    val state: StateFlow<MailUiState> = _state.asStateFlow()

    private var currentLimitPerAccount = 50
    private var pendingDeleteJob: Job? = null
    private var syncJob: Job? = null
    private var detailFetchJob: Job? = null
    private var outlookSignInJob: Job? = null

    init {
        viewModelScope.launch {
            repo.awaitAccounts()
            _state.update { it.copy(accountsLoaded = true) }
            reloadFromLocal()
        }
        viewModelScope.launch {
            repo.accounts.collect { accounts ->
                val currentSel = _state.value.selectedAccountId
                val validSel = currentSel?.takeIf { id -> accounts.any { it.id == id } }
                _state.update {
                    it.copy(
                        accounts = accounts,
                        accountsLoaded = true,
                        selectedAccountId = validSel,
                        selectedFolderPath = if (validSel == null) null else it.selectedFolderPath
                    )
                }
                reloadFromLocal()
            }
        }
        viewModelScope.launch {
            repo.dataChanged.collect {
                reloadFromLocal()
            }
        }
    }

    fun consumeToast() = _state.update { it.copy(toastMessage = null) }
    fun consumeError() = _state.update { it.copy(errorMessage = null) }

    fun ensureInitialSync() {
        val s = _state.value
        if (s.accounts.isEmpty() || s.syncing || s.initialSyncTriggered) return
        _state.update { it.copy(initialSyncTriggered = true) }
        syncCurrentScope(refreshFolders = true)
    }

    fun selectAccount(accountId: String?) {
        val changed = _state.value.selectedAccountId != accountId
        currentLimitPerAccount = 50
        _state.update {
            it.copy(
                selectedAccountId = accountId,
                selectedFolderRole = MailFolderRole.INBOX,
                selectedFolderPath = null,
                hasMoreRemote = false
            )
        }
        viewModelScope.launch {
            reloadFromLocal()
            if (changed && _state.value.messages.isEmpty() && _state.value.accounts.isNotEmpty()) {
                syncCurrentScope(refreshFolders = false)
            }
        }
    }

    fun selectFolder(option: FolderOption) {
        currentLimitPerAccount = 50
        _state.update {
            it.copy(
                selectedFolderRole = option.role,
                selectedFolderPath = if (it.selectedAccountId != null) option.remotePath else null,
                hasMoreRemote = false
            )
        }
        viewModelScope.launch {
            reloadFromLocal()
            if (_state.value.accounts.isNotEmpty()) {
                syncCurrentScope(refreshFolders = false)
            }
        }
    }

    fun setFilter(filter: MailFilter) {
        if (_state.value.activeFilter == filter) return
        _state.update { it.copy(activeFilter = filter) }
        viewModelScope.launch { reloadFromLocal() }
    }

    fun updateSearchQuery(query: String) {
        if (_state.value.searchQuery == query) return
        _state.update { it.copy(searchQuery = query) }
        viewModelScope.launch { reloadFromLocal() }
    }

    fun syncCurrentScope(refreshFolders: Boolean = false) {
        if (_state.value.accounts.isEmpty()) return
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            val s = _state.value
            _state.update { it.copy(syncing = true) }
            try {
                val (hasMore, warn) = repo.syncScope(
                    accountId = s.selectedAccountId,
                    folderRole = s.selectedFolderRole,
                    folderPath = s.selectedFolderPath,
                    limitPerAccount = currentLimitPerAccount,
                    refreshFolders = refreshFolders
                )
                reloadFromLocal()
                _state.update {
                    it.copy(
                        syncing = false,
                        hasMoreRemote = hasMore,
                        toastMessage = warn ?: it.toastMessage
                    )
                }
            } catch (e: CancellationException) {
                // 切换文件夹/账号时会取消进行中的同步，协程取消不是错误，不能弹出"was cancelled"提示
                throw e
            } catch (e: Throwable) {
                _state.update {
                    it.copy(
                        syncing = false,
                        toastMessage = e.message ?: "同步邮件失败"
                    )
                }
            }
        }
    }

    fun loadMoreMessages() {
        val s = _state.value
        if (s.accounts.isEmpty() || s.syncing || s.loadingMore) return
        currentLimitPerAccount += 50
        viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            try {
                val (hasMore, warn) = repo.syncScope(
                    accountId = s.selectedAccountId,
                    folderRole = s.selectedFolderRole,
                    folderPath = s.selectedFolderPath,
                    limitPerAccount = currentLimitPerAccount,
                    refreshFolders = false
                )
                reloadFromLocal()
                _state.update {
                    it.copy(
                        loadingMore = false,
                        hasMoreRemote = hasMore,
                        toastMessage = warn ?: it.toastMessage
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                _state.update {
                    it.copy(
                        loadingMore = false,
                        toastMessage = e.message ?: "加载更多邮件失败"
                    )
                }
            }
        }
    }

    fun openDetail(summary: MailMessageSummary) {
        detailFetchJob?.cancel()
        val optimistic = MailMessageDetail(
            summary = summary.copy(unread = false),
            plainBody = "",
            htmlBody = null,
            attachments = emptyList(),
            quickReplies = emptyList()
        )
        _state.update {
            it.copy(
                selectedDetail = optimistic,
                detailLoading = true
            )
        }
        detailFetchJob = viewModelScope.launch {
            val cached = runCatching { repo.getLocalDetail(summary.localId) }.getOrNull()
            val initialDetail = cached ?: optimistic
            _state.update { cur ->
                if (cur.selectedDetail?.summary?.localId == summary.localId) {
                    cur.copy(
                        selectedDetail = initialDetail.copy(summary = initialDetail.summary.copy(unread = false)),
                        detailLoading = !initialDetail.summary.bodyLoaded
                    )
                } else cur
            }
            if (summary.unread) {
                launch { repo.setReadState(summary, unread = false) }
            }
            if (!initialDetail.summary.bodyLoaded) {
                runCatching {
                    repo.ensureMessageDetail(summary.localId)
                    }.onSuccess { full ->
                        _state.update { cur ->
                        if (cur.selectedDetail?.summary?.localId == summary.localId) {
                            cur.copy(
                                selectedDetail = full.copy(summary = full.summary.copy(unread = false)),
                                detailLoading = false
                            )
                        } else {
                            cur.copy(detailLoading = false)
                        }
                    }
                }.onFailure { err ->
                    _state.update { cur ->
                        if (cur.selectedDetail?.summary?.localId == summary.localId) {
                            cur.copy(
                                detailLoading = false,
                                toastMessage = err.message ?: "加载邮件正文失败"
                            )
                        } else cur
                    }
                }
            }
        }
    }

    fun retryLoadDetail() {
        val current = _state.value.selectedDetail ?: return
        openDetail(current.summary.copy(bodyLoaded = false))
    }

    fun closeDetail() {
        detailFetchJob?.cancel()
        detailFetchJob = null
        _state.update { it.copy(selectedDetail = null, detailLoading = false) }
    }

    /**
     * 长按邮件列表弹窗里的「回复」：先确保正文已加载，再回调给界面打开完整回复编辑器。
     */
    fun replyToMail(summary: MailMessageSummary, onReady: (MailMessageDetail) -> Unit) {
        viewModelScope.launch {
            val cached = runCatching { repo.getLocalDetail(summary.localId) }.getOrNull()
            val detail = if (cached != null && cached.summary.bodyLoaded) {
                cached
            } else {
                runCatching { repo.ensureMessageDetail(summary.localId) }.getOrNull() ?: cached
            }
            val finalDetail = detail ?: MailMessageDetail(
                summary = summary,
                plainBody = "",
                htmlBody = null,
                attachments = emptyList(),
                quickReplies = emptyList()
            )
            if (summary.unread) {
                launch { repo.setReadState(summary, unread = false) }
            }
            onReady(finalDetail)
        }
    }

    fun toggleStar(summary: MailMessageSummary) {
        val nextStarred = !summary.starred
        viewModelScope.launch {
            repo.setStarredState(summary, nextStarred)
            _state.update { cur ->
                val updatedDetail = cur.selectedDetail?.let { d ->
                    if (d.summary.localId == summary.localId) {
                        d.copy(summary = d.summary.copy(starred = nextStarred))
                    } else d
                }
                cur.copy(
                    selectedDetail = updatedDetail,
                    toastMessage = if (nextStarred) "已加星标" else "已取消星标"
                )
            }
        }
    }

    fun markReadState(summary: MailMessageSummary, unread: Boolean) {
        if (_state.value.selectedDetail?.summary?.localId == summary.localId && unread) {
            closeDetail()
        }
        viewModelScope.launch {
            repo.setReadState(summary, unread = unread)
            _state.update { it.copy(toastMessage = if (unread) "已标为未读" else "已标为已读") }
        }
    }

    fun markAllRead() {
        val s = _state.value
        if (s.accounts.isEmpty()) return
        viewModelScope.launch {
            val count = repo.markScopeAllRead(
                accountId = s.selectedAccountId,
                folderRole = s.selectedFolderRole,
                folderPath = s.selectedFolderPath
            )
            _state.update {
                it.copy(
                    toastMessage = if (count > 0) "已标 $count 封为已读" else "没有未读邮件"
                )
            }
        }
    }

    fun markDetailUnread() {
        val detail = _state.value.selectedDetail ?: return
        markReadState(detail.summary, unread = true)
    }

    fun deleteDetailMail() {
        val detail = _state.value.selectedDetail ?: return
        closeDetail()
        deleteMail(detail.summary)
    }

    fun deleteMail(summary: MailMessageSummary) {
        if (_state.value.selectedDetail?.summary?.localId == summary.localId) {
            closeDetail()
        }
        // Flush any previously pending delete before staging a new one
        flushPendingDeleteNow()
        viewModelScope.launch {
            val fallback = MailMessageDetail(
                summary = summary,
                plainBody = "",
                htmlBody = null,
                attachments = emptyList(),
                quickReplies = emptyList()
            )
            val removed = repo.removeLocalMessage(summary.localId) ?: fallback
            _state.update { it.copy(undoDelete = UndoDeleteBanner(removed)) }
            pendingDeleteJob = launch {
                delay(4200L)
                _state.update { cur ->
                    if (cur.undoDelete?.detail?.summary?.localId == removed.summary.localId) {
                        cur.copy(undoDelete = null)
                    } else cur
                }
                runCatching { repo.commitRemoteDelete(removed.summary) }
                    .onFailure { err ->
                        _state.update { it.copy(toastMessage = err.message ?: "同步删除失败") }
                    }
            }
        }
    }

    fun undoDelete() {
        val pending = _state.value.undoDelete ?: return
        pendingDeleteJob?.cancel()
        pendingDeleteJob = null
        _state.update { it.copy(undoDelete = null) }
        viewModelScope.launch {
            repo.restoreLocalMessage(pending.detail)
            _state.update { it.copy(toastMessage = "已撤销删除") }
        }
    }

    private fun flushPendingDeleteNow() {
        val pending = _state.value.undoDelete ?: return
        pendingDeleteJob?.cancel()
        pendingDeleteJob = null
        _state.update { it.copy(undoDelete = null) }
        viewModelScope.launch {
            runCatching { repo.commitRemoteDelete(pending.detail.summary) }
        }
    }

    /**
     * 用户在「邮件附件」弹窗里勾选后，下载所选的附件并保存到本机 Download。
     */
    fun downloadAttachments(summary: MailMessageSummary, attachments: List<MailAttachmentMeta>) {
        if (attachments.isEmpty()) return
        val currentDownloading = _state.value.downloadingAttachmentKeys
        val targets = attachments.filter { "${summary.localId}#${it.index}" !in currentDownloading }
        if (targets.isEmpty()) return
        val targetKeys = targets.mapTo(HashSet()) { "${summary.localId}#${it.index}" }
        _state.update { it.copy(downloadingAttachmentKeys = it.downloadingAttachmentKeys + targetKeys) }
        viewModelScope.launch {
            var saved = 0
            var lastName = ""
            var firstError: String? = null
            for (att in targets) {
                val key = "${summary.localId}#${att.index}"
                runCatching {
                    val downloaded = repo.downloadAttachment(summary, att.index)
                    MailAttachmentSaver.saveToDownloads(
                        context = appContext,
                        fileName = downloaded.name,
                        mimeType = downloaded.mimeType,
                        bytes = downloaded.bytes
                    )
                    downloaded.name
                }.onSuccess { name ->
                    saved++
                    lastName = name
                    _state.update {
                        it.copy(downloadedAttachmentKeys = it.downloadedAttachmentKeys + key)
                    }
                }.onFailure { err ->
                    if (firstError == null) firstError = err.message
                }
                _state.update {
                    it.copy(downloadingAttachmentKeys = it.downloadingAttachmentKeys - key)
                }
            }
            val message = when {
                saved == 1 -> "已保存到下载目录：$lastName"
                saved > 1 -> "已保存 $saved 个附件到下载目录"
                firstError != null -> firstError
                else -> null
            }
            if (message != null) {
                _state.update { it.copy(toastMessage = message) }
            }
        }
    }

    fun sendQuickReply(replyText: String, onSuccess: () -> Unit = {}) {
        val detail = _state.value.selectedDetail ?: return
        val trimmed = replyText.trim()
        if (trimmed.isEmpty() || _state.value.sending) return
        viewModelScope.launch {
            _state.update { it.copy(sending = true) }
            runCatching {
                repo.sendQuickReply(detail, trimmed)
            }.onSuccess { updated ->
                _state.update { cur ->
                    cur.copy(
                        sending = false,
                        selectedDetail = if (cur.selectedDetail?.summary?.localId == updated.summary.localId) updated else cur.selectedDetail,
                        toastMessage = "回复已发送"
                    )
                }
                onSuccess()
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        sending = false,
                        errorMessage = err.message ?: "回复发送失败"
                    )
                }
            }
        }
    }

    fun sendNewMail(request: OutgoingMailRequest, onSuccess: () -> Unit = {}) {
        if (_state.value.sending) return
        viewModelScope.launch {
            _state.update { it.copy(sending = true) }
            runCatching {
                repo.sendMail(request)
            }.onSuccess {
                _state.update { it.copy(sending = false, toastMessage = "邮件已发送") }
                onSuccess()
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        sending = false,
                        errorMessage = err.message ?: "发送邮件失败"
                    )
                }
            }
        }
    }

    // ---- Outlook Microsoft OAuth 设备代码流 ----

    /**
     * 发起 Outlook 登录（主流程）：生成带 PKCE 和 state 的 authorize URL，
     * 回调给界面打开浏览器；登录完成后 Microsoft 重定向到
     * `litemail://oauth/callback` 自动拉起 LiteMail 并带回授权码换取 token。
     */
    fun startOutlookSignIn(
        loginHint: String = "",
        onAuthorizeUrl: (String) -> Unit,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        outlookSignInJob?.cancel()
        OutlookOAuthCallback.cancelPending()
        outlookSignInJob = viewModelScope.launch {
            try {
                val session = oauthClient.beginAuthorization(loginHint)
                onAuthorizeUrl(session.authorizeUrl)
                val token = oauthClient.awaitAppRedirectAuthorization(session)
                verifyOutlookScopes(token)
                val credential = OutlookCredential.fromToken(token)
                    ?: throw IllegalStateException("Microsoft 未返回 refresh_token，请确认应用已授权 offline_access。")
                onSuccess(credential.toJson())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onError(e.message ?: "Microsoft 账号登录失败")
            }
        }
    }

    /**
     * 备用流程：设备代码流。先拿到设备代码回调给界面展示，再轮询等待用户在浏览器完成授权。
     * 需要在 Azure 应用「身份验证」中允许公共客户端流。
     */
    fun startOutlookDeviceCodeSignIn(
        onDeviceCode: (OutlookDeviceCode) -> Unit,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        outlookSignInJob?.cancel()
        outlookSignInJob = viewModelScope.launch {
            try {
                val device = withContext(Dispatchers.IO) { oauthClient.requestDeviceCode() }
                onDeviceCode(device)
                val token = oauthClient.awaitAuthorization(device)
                verifyOutlookScopes(token)
                val credential = OutlookCredential.fromToken(token)
                    ?: throw IllegalStateException("Microsoft 未返回 refresh_token，请确认应用已授权 offline_access。")
                onSuccess(credential.toJson())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onError(e.message ?: "Microsoft 账号登录失败")
            }
        }
    }

    private fun verifyOutlookScopes(token: OutlookToken) {
        val rawScope = token.scope.trim()
        if (rawScope.isEmpty()) return
        val lower = rawScope.lowercase(java.util.Locale.ROOT)
        val missing = buildList {
            if (!lower.contains("mail.readwrite")) add("Mail.ReadWrite")
            if (!lower.contains("mail.send")) add("Mail.Send")
        }
        if (missing.isNotEmpty()) {
            throw IllegalStateException("缺少权限：${missing.joinToString("、")}（返回：${rawScope.take(120)}）")
        }
    }

    fun cancelOutlookSignIn() {
        OutlookOAuthCallback.cancelPending()
        outlookSignInJob?.cancel()
        outlookSignInJob = null
    }

    // ---- Account management actions (used from Settings -> MailAccountsScreen) ----

    fun addAccount(
        address: String,
        displayName: String,
        alias: String,
        provider: MailProviderKind,
        imap: MailServerSettings,
        smtp: MailServerSettings?,
        password: String,
        setAsDefault: Boolean,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            _state.update { it.copy(accountBusy = true) }
            runCatching {
                repo.verifyAndAddAccount(
                    address = address,
                    displayName = displayName,
                    alias = alias,
                    provider = provider,
                    imap = imap,
                    smtp = smtp,
                    password = password,
                    setAsDefault = setAsDefault
                )
            }.onSuccess { saved ->
                _state.update {
                    it.copy(
                        accountBusy = false,
                        initialSyncTriggered = false,
                        toastMessage = "已添加：${saved.uiLabel}"
                    )
                }
                onSuccess()
                // Kick off initial inbox sync in background
                syncCurrentScope(refreshFolders = false)
            }.onFailure { err ->
                _state.update { it.copy(accountBusy = false) }
                onError(err.message ?: "验证邮箱账号失败")
            }
        }
    }

    fun updateAccount(
        existing: MailAccount,
        displayName: String,
        alias: String,
        imap: MailServerSettings,
        smtp: MailServerSettings?,
        newPassword: String?,
        setAsDefault: Boolean,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch {
            _state.update { it.copy(accountBusy = true) }
            runCatching {
                repo.updateAccount(
                    existing = existing,
                    displayName = displayName,
                    alias = alias,
                    imap = imap,
                    smtp = smtp,
                    newPassword = newPassword,
                    setAsDefault = setAsDefault
                )
            }.onSuccess { updated ->
                _state.update {
                    it.copy(
                        accountBusy = false,
                        toastMessage = "已保存：${updated.uiLabel}"
                    )
                }
                onSuccess()
            }.onFailure { err ->
                _state.update { it.copy(accountBusy = false) }
                onError(err.message ?: "保存账号设置失败")
            }
        }
    }

    fun testAccount(accountId: String) {
        viewModelScope.launch {
            _state.update { it.copy(accountBusy = true) }
            runCatching {
                repo.testAccountConnection(accountId)
            }.onSuccess {
                _state.update { it.copy(accountBusy = false, toastMessage = "连接验证成功") }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        accountBusy = false,
                        errorMessage = err.message ?: "连接验证失败"
                    )
                }
            }
        }
    }

    fun deleteAccount(accountId: String) {
        viewModelScope.launch {
            repo.deleteAccount(accountId)
            _state.update { it.copy(toastMessage = "已移除") }
        }
    }

    fun setDefaultAccount(accountId: String) {
        viewModelScope.launch {
            repo.setDefaultAccount(accountId)
            _state.update { it.copy(toastMessage = "已设为默认发件") }
        }
    }

    fun moveAccount(accountId: String, delta: Int) {
        viewModelScope.launch {
            repo.moveAccount(accountId, delta)
        }
    }

    private suspend fun reloadFromLocal() {
        val s = _state.value
        val folders = repo.listLocalFolders(s.selectedAccountId)
        val options = buildFolderOptions(s.selectedAccountId, folders)
        val messages = repo.queryLocalMessages(
            accountId = s.selectedAccountId,
            folderRole = s.selectedFolderRole,
            folderPath = s.selectedFolderPath,
            filter = s.activeFilter,
            query = s.searchQuery
        )
        val totalInboxUnread = repo.countInboxUnread(accountId = null)
        val unreadByAccount = repo.countUnreadByAccount()
        _state.update {
            it.copy(
                folderOptions = options,
                messages = messages,
                inboxUnreadCount = totalInboxUnread,
                unreadByAccount = unreadByAccount
            )
        }
    }

    private fun buildFolderOptions(
        selectedAccountId: String?,
        folders: List<MailFolder>
    ): List<FolderOption> {
        if (selectedAccountId != null) {
            if (folders.isEmpty()) return defaultFolderOptions()
            return folders.map { f ->
                FolderOption(
                    role = f.role,
                    remotePath = f.remotePath,
                    label = f.displayName,
                    unreadCount = f.unreadCount
                )
            }
        }
        // Aggregated view across all accounts: standard roles present + core defaults
        val standardRoles = listOf(
            MailFolderRole.INBOX,
            MailFolderRole.SENT,
            MailFolderRole.DRAFTS,
            MailFolderRole.TRASH,
            MailFolderRole.JUNK,
            MailFolderRole.ARCHIVE
        )
        val unreadByRole = folders.groupBy { it.role }.mapValues { (_, list) -> list.sumOf { it.unreadCount } }
        val presentRoles = folders.mapTo(mutableSetOf()) { it.role }
        return standardRoles
            .filter { it in setOf(MailFolderRole.INBOX, MailFolderRole.SENT, MailFolderRole.TRASH) || it in presentRoles }
            .map { role ->
                FolderOption(
                    role = role,
                    remotePath = null,
                    label = role.label,
                    unreadCount = unreadByRole[role] ?: 0
                )
            }
    }
}
