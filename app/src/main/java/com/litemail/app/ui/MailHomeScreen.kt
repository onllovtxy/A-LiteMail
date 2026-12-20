package com.litemail.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.MarkEmailUnread
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.litemail.app.mail.FolderOption
import com.litemail.app.mail.MailAccount
import com.litemail.app.mail.MailAttachmentMeta
import com.litemail.app.mail.MailAttachmentSaver
import com.litemail.app.mail.MailDateGroup
import com.litemail.app.mail.MailFilter
import com.litemail.app.mail.MailHtmlSanitizer
import com.litemail.app.mail.MailMessageDetail
import com.litemail.app.mail.MailMessageSummary
import com.litemail.app.mail.MailRecipientParser
import com.litemail.app.mail.MailTimeFormatter
import com.litemail.app.mail.MailViewModel
import com.litemail.app.mail.OutgoingAttachment
import com.litemail.app.mail.OutgoingMailRequest
import com.litemail.app.ui.components.AppleButtonStyle
import com.litemail.app.ui.components.AppleDropdownSelector
import com.litemail.app.ui.components.AppleGroupedDivider
import com.litemail.app.ui.components.ApplePillButton
import com.litemail.app.ui.components.AppleSearchBar
import com.litemail.app.ui.components.CustomSnackbar
import com.litemail.app.ui.components.ErrorGlassDialog
import com.litemail.app.ui.components.GlassDialogAction
import com.litemail.app.ui.components.GlassDialogActionRow
import com.litemail.app.ui.components.PullToRefresh
import com.litemail.app.ui.components.appleOutlinedTextFieldColors
import com.litemail.app.ui.components.rememberPullRefreshState
import com.litemail.app.ui.theme.ContinuousCornerShape
import com.litemail.app.ui.theme.GlassAccent
import com.litemail.app.ui.theme.LocalGlassTokens
import com.litemail.app.ui.theme.glassCard
import com.litemail.app.ui.theme.glassConvexOverlay
import com.litemail.app.ui.theme.separator
import com.litemail.app.ui.theme.subtleFill
import com.litemail.app.ui.components.noRippleCombinedPressable
import com.litemail.app.ui.components.noRipplePressable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val MailCobaltBlue = Color(0xFF2563EB)
private val MailAmberStar = Color(0xFFF59E0B)
private val MailDarkInk = Color(0xFF18181B)

private data class MailComposeDraft(
    val initialAccountId: String?,
    val initialTo: String = "",
    val initialCc: String = "",
    val initialSubject: String = "",
    val initialBody: String = "",
    val inReplyTo: String? = null,
    val references: String? = null,
    val isReply: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MailHomeScreen(
    mailVm: MailViewModel,
    onOpenSettings: () -> Unit,
    onOpenAccounts: () -> Unit
) {
    val mailState by mailVm.state.collectAsState()
    val tokens = LocalGlassTokens.current

    var composeSignal by remember { mutableIntStateOf(0) }
    var composeDraft by remember { mutableStateOf<MailComposeDraft?>(null) }
    var actionTarget by remember { mutableStateOf<MailMessageSummary?>(null) }
    var attachmentDialogVisible by remember { mutableStateOf(false) }
    var attachmentPreselectIndex by remember { mutableStateOf<Int?>(null) }
    val (isPullRefreshing, startPullRefresh) = rememberPullRefreshState(mailState.syncing)

    LaunchedEffect(composeSignal) {
        if (composeSignal > 0 && mailState.accounts.isNotEmpty()) {
            val accountId = mailState.defaultSendAccount?.id ?: mailState.accounts.firstOrNull()?.id
            composeDraft = MailComposeDraft(initialAccountId = accountId)
        }
    }

    LaunchedEffect(mailState.accountsLoaded, mailState.accounts.size) {
        if (mailState.accountsLoaded && mailState.accounts.isNotEmpty()) {
            mailVm.ensureInitialSync()
        }
    }

    LaunchedEffect(mailState.toastMessage) {
        if (mailState.toastMessage != null) {
            delay(2600L)
            mailVm.consumeToast()
        }
    }

    BackHandler(enabled = mailState.selectedDetail != null) {
        attachmentDialogVisible = false
        attachmentPreselectIndex = null
        mailVm.closeDetail()
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            var moreMenuOpen by remember { mutableStateOf(false) }
            val density = LocalDensity.current
            var moreBtnHeightPx by remember { mutableIntStateOf(0) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LiteMail",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = tokens.textPrimary,
                    modifier = Modifier.weight(1f)
                )
                Box {
                    IconButton(
                        onClick = { moreMenuOpen = true },
                        modifier = Modifier.onGloballyPositioned { moreBtnHeightPx = it.size.height }
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "更多",
                            tint = tokens.textPrimary
                        )
                    }
                    if (moreMenuOpen) {
                        Popup(
                            alignment = Alignment.TopEnd,
                            offset = IntOffset(
                                -with(density) { 8.dp.roundToPx() },
                                moreBtnHeightPx + with(density) { 2.dp.roundToPx() }
                            ),
                            onDismissRequest = { moreMenuOpen = false },
                            properties = PopupProperties(focusable = true)
                        ) {
                            Column(
                                modifier = Modifier
                                    .width(176.dp)
                                    .glassConvexOverlay(18.dp)
                                    .clip(ContinuousCornerShape(18.dp))
                                    .padding(vertical = 4.dp)
                            ) {
                                HomeMoreMenuRow(
                                    icon = Icons.Outlined.DoneAll,
                                    label = "全部已读",
                                    iconTint = tokens.textPrimary
                                ) {
                                    moreMenuOpen = false
                                    mailVm.markAllRead()
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 46.dp),
                                    color = tokens.borderLo.copy(alpha = 0.45f),
                                    thickness = 0.6.dp
                                )
                                val inStarred = mailState.activeFilter == MailFilter.STARRED
                                HomeMoreMenuRow(
                                    icon = if (inStarred) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                    label = "收藏区",
                                    iconTint = MailAmberStar,
                                    selected = inStarred
                                ) {
                                    moreMenuOpen = false
                                    mailVm.setFilter(if (inStarred) MailFilter.ALL else MailFilter.STARRED)
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 46.dp),
                                    color = tokens.borderLo.copy(alpha = 0.45f),
                                    thickness = 0.6.dp
                                )
                                val inUnread = mailState.activeFilter == MailFilter.UNREAD
                                HomeMoreMenuRow(
                                    icon = Icons.Outlined.MarkEmailUnread,
                                    label = "未读邮件",
                                    iconTint = MailCobaltBlue,
                                    selected = inUnread
                                ) {
                                    moreMenuOpen = false
                                    mailVm.setFilter(if (inUnread) MailFilter.ALL else MailFilter.UNREAD)
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(start = 46.dp),
                                    color = tokens.borderLo.copy(alpha = 0.45f),
                                    thickness = 0.6.dp
                                )
                                val inAttach = mailState.activeFilter == MailFilter.ATTACHMENTS
                                HomeMoreMenuRow(
                                    icon = Icons.Default.AttachFile,
                                    label = "带附件",
                                    iconTint = tokens.textSecondary,
                                    selected = inAttach
                                ) {
                                    moreMenuOpen = false
                                    mailVm.setFilter(if (inAttach) MailFilter.ALL else MailFilter.ATTACHMENTS)
                                }
                                HorizontalDivider(
                                    color = tokens.borderLo.copy(alpha = 0.65f),
                                    thickness = 0.6.dp
                                )
                                HomeMoreMenuRow(
                                    icon = Icons.Default.Settings,
                                    label = "设置",
                                    iconTint = tokens.textPrimary
                                ) {
                                    moreMenuOpen = false
                                    onOpenSettings()
                                }
                            }
                        }
                    }
                }
            }
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (mailState.accounts.isNotEmpty()) {
                        composeSignal++
                    } else {
                        onOpenAccounts()
                    }
                },
                containerColor = MailCobaltBlue,
                contentColor = Color.White,
                shape = CircleShape
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = if (mailState.accounts.isNotEmpty()) "写邮件" else "添加邮箱账号"
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .padding(innerPadding)
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            val groupedMessages = remember(mailState.messages) {
                mailState.messages.groupBy { MailTimeFormatter.dateGroup(it.sentAtMillis) }
            }
            val visibleGroups = remember(groupedMessages) {
                MailDateGroup.entries.mapNotNull { group ->
                    groupedMessages[group]?.takeIf { it.isNotEmpty() }?.let { group to it }
                }
            }
            val hasAccounts = mailState.accountsLoaded && mailState.accounts.isNotEmpty()

            Column(modifier = Modifier.fillMaxSize()) {
                MailScopeHeaderBar(
                    accounts = mailState.accounts,
                    selectedAccountId = mailState.selectedAccountId,
                    inboxUnreadCount = mailState.inboxUnreadCount,
                    unreadByAccount = mailState.unreadByAccount,
                    folderOptions = mailState.folderOptions,
                    currentFolderLabel = mailState.currentFolderLabel,
                    selectedFolderRole = mailState.selectedFolderRole.key,
                    selectedFolderPath = mailState.selectedFolderPath,
                    onSelectAccount = mailVm::selectAccount,
                    onSelectFolder = mailVm::selectFolder,
                    onManageAccounts = onOpenAccounts,
                    modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                )

                if (mailState.activeFilter != MailFilter.ALL) {
                    val filterLabel = when (mailState.activeFilter) {
                        MailFilter.STARRED -> "收藏区"
                        MailFilter.UNREAD -> "未读邮件"
                        MailFilter.ATTACHMENTS -> "带附件"
                        MailFilter.ALL -> ""
                    }
                    Row(
                        modifier = Modifier
                            .padding(bottom = 8.dp)
                            .clip(CircleShape)
                            .background(
                                if (mailState.activeFilter == MailFilter.STARRED) {
                                    MailAmberStar.copy(alpha = 0.14f)
                                } else {
                                    GlassAccent.wash
                                }
                            )
                            .clickable { mailVm.setFilter(MailFilter.ALL) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = filterLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (mailState.activeFilter == MailFilter.STARRED) {
                                Color(0xFFB45309)
                            } else {
                                GlassAccent.primaryDark
                            }
                        )
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "清除筛选",
                            tint = if (mailState.activeFilter == MailFilter.STARRED) {
                                Color(0xFFB45309)
                            } else {
                                GlassAccent.primaryDark
                            },
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }

                if (!mailState.accountsLoaded) {
                    Spacer(Modifier.weight(1f))
                } else if (mailState.accounts.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = 56.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        MailEmptyAccountContent(
                            onAddAccount = onOpenAccounts
                        )
                    }
                } else if (hasAccounts) {
                    PullToRefresh(
                        isRefreshing = isPullRefreshing,
                        onRefresh = {
                            startPullRefresh()
                            mailVm.syncCurrentScope(refreshFolders = true)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Top
                        ) {
                            if (visibleGroups.isEmpty()) {
                                if (mailState.syncing) {
                                    item(key = "sync_loading") {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 48.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(24.dp),
                                                strokeWidth = 2.5.dp,
                                                color = MailCobaltBlue
                                            )
                                        }
                                    }
                                } else {
                                    val emptyScopeLabel = when (mailState.activeFilter) {
                                        MailFilter.STARRED -> "收藏区"
                                        MailFilter.UNREAD -> "未读邮件"
                                        MailFilter.ATTACHMENTS -> "带附件"
                                        MailFilter.ALL -> mailState.currentFolderLabel
                                    }
                                    item(key = "empty_folder_hdr") {
                                        MailGroupHeader(
                                            label = emptyScopeLabel,
                                            countText = "0 封",
                                            topPadding = 0.dp
                                        )
                                    }
                                    item(key = "empty_folder_card") {
                                        MailGroupedRow(
                                            isFirst = true,
                                            isLast = true,
                                            showDivider = false
                                        ) {
                                            MailEmptyFolderCardContent(
                                                folderLabel = emptyScopeLabel,
                                                onSync = { mailVm.syncCurrentScope(refreshFolders = true) }
                                            )
                                        }
                                    }
                                }
                            } else {
                                // 每封邮件都是独立的 LazyColumn item：原先一个日期分组塞进单个 item 的普通 Column，
                                // 「更早」分组上百封时 item 高度上万像素，滚动到纵深后行内点击（hit-test）会失效。
                                visibleGroups.forEachIndexed { groupIndex, (group, list) ->
                                    item(key = "group_hdr_${group.name}") {
                                        MailGroupHeader(
                                            label = group.label,
                                            countText = "${list.size} 封",
                                            topPadding = if (groupIndex == 0) 0.dp else 12.dp
                                        )
                                    }
                                    itemsIndexed(list, key = { _, msg -> msg.localId }) { index, msg ->
                                        MailGroupedRow(
                                            isFirst = index == 0,
                                            isLast = index == list.lastIndex,
                                            showDivider = index < list.lastIndex
                                        ) {
                                            MailLinearRow(
                                                summary = msg,
                                                showAccountTag = mailState.selectedAccountId == null && mailState.accounts.size > 1,
                                                onClick = { mailVm.openDetail(msg) },
                                                onLongClick = { actionTarget = msg }
                                            )
                                        }
                                    }
                                }
                            }

                            if (mailState.messages.isNotEmpty() && mailState.hasMoreRemote) {
                                item(key = "mail_load_more") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 12.dp, bottom = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        ApplePillButton(
                                            text = "加载更多邮件",
                                            style = AppleButtonStyle.Tinted,
                                            loading = mailState.loadingMore,
                                            enabled = !mailState.loadingMore,
                                            horizontalPadding = 18.dp,
                                            verticalPadding = 9.dp,
                                            onClick = mailVm::loadMoreMessages
                                        )
                                    }
                                }
                            }

                            item(key = "mail_bottom_spacer") {
                                Spacer(
                                    Modifier.height(
                                        if (mailState.undoDelete != null || mailState.toastMessage != null) 76.dp else 92.dp
                                    )
                                )
                            }
                        }
                    }
                }
            }

        // Undo Delete pill takes priority at bottom center
        AnimatedVisibility(
            visible = mailState.undoDelete != null,
            enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        ) {
            mailState.undoDelete?.let { undo ->
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(MailDarkInk)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = undo.message,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
                        color = Color.White
                    )
                    Text(
                        text = "撤销",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                        color = Color(0xFF60A5FA),
                        modifier = Modifier
                            .clip(CircleShape)
                            .noRipplePressable { mailVm.undoDelete() }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // Regular toast banner when no undo toast or detail dialog is active
        AnimatedVisibility(
            visible = mailState.undoDelete == null && mailState.selectedDetail == null && mailState.toastMessage != null,
            enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 16.dp)
        ) {
            mailState.toastMessage?.let { msg ->
                CustomSnackbar(message = msg)
            }
        }
    }
    }

    // 长按邮件列表弹出的操作菜单：对齐分组卡片风格，左侧图标 + 整行点击，删除单独置底
    actionTarget?.let { target ->
        Dialog(
            onDismissRequest = { actionTarget = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .glassConvexOverlay(24.dp)
                    .clip(ContinuousCornerShape(24.dp))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = target.displaySender,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = tokens.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = target.displaySubject,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = tokens.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                HorizontalDivider(color = tokens.borderLo.copy(alpha = 0.65f), thickness = 0.6.dp)
                MailActionSheetRow(
                    icon = Icons.AutoMirrored.Outlined.Reply,
                    label = "回复",
                    iconTint = MailCobaltBlue
                ) {
                    actionTarget = null
                    mailVm.replyToMail(target) { replied ->
                        composeDraft = buildMailReplyDraft(replied)
                    }
                }
                HorizontalDivider(
                    modifier = Modifier.padding(start = 54.dp),
                    color = tokens.borderLo.copy(alpha = 0.45f),
                    thickness = 0.6.dp
                )
                MailActionSheetRow(
                    icon = if (target.starred) Icons.Filled.Star else Icons.Outlined.StarOutline,
                    label = if (target.starred) "取消星标" else "加星标",
                    iconTint = MailAmberStar
                ) {
                    actionTarget = null
                    mailVm.toggleStar(target)
                }
                HorizontalDivider(
                    modifier = Modifier.padding(start = 54.dp),
                    color = tokens.borderLo.copy(alpha = 0.45f),
                    thickness = 0.6.dp
                )
                MailActionSheetRow(
                    icon = if (target.unread) Icons.Outlined.MarkEmailRead else Icons.Outlined.MarkEmailUnread,
                    label = if (target.unread) "标为已读" else "标为未读",
                    iconTint = tokens.textPrimary
                ) {
                    actionTarget = null
                    mailVm.markReadState(target, unread = !target.unread)
                }
                HorizontalDivider(color = tokens.borderLo.copy(alpha = 0.65f), thickness = 0.6.dp)
                MailActionSheetRow(
                    icon = Icons.Outlined.DeleteOutline,
                    label = "删除",
                    iconTint = GlassAccent.error,
                    labelColor = GlassAccent.error
                ) {
                    actionTarget = null
                    mailVm.deleteMail(target)
                }
            }
        }
    }

    var lastDetail by remember { mutableStateOf<MailMessageDetail?>(null) }
    if (mailState.selectedDetail != null) {
        lastDetail = mailState.selectedDetail
    }
    AnimatedVisibility(
        visible = mailState.selectedDetail != null,
        enter = slideInHorizontally(tween(220)) { it / 4 } + fadeIn(tween(180)),
        exit = slideOutHorizontally(tween(180)) { it / 4 } + fadeOut(tween(140))
    ) {
        lastDetail?.let { detail ->
            MailDetailScreen(
                detail = detail,
                loading = mailState.detailLoading,
                sending = mailState.sending,
                toastMessage = mailState.toastMessage,
                downloadedAttachmentKeys = mailState.downloadedAttachmentKeys,
                downloadingAttachmentKeys = mailState.downloadingAttachmentKeys,
                onBack = {
                    attachmentDialogVisible = false
                    attachmentPreselectIndex = null
                    mailVm.closeDetail()
                },
                onAttachmentClick = { att ->
                    attachmentPreselectIndex = att.index
                    attachmentDialogVisible = true
                },
                onSendQuickReply = { text, clear -> mailVm.sendQuickReply(text, clear) }
            )
        }
    }
    }

    mailState.selectedDetail?.let { detail ->
        // 点击邮件末尾的附件后再弹出选择弹窗，由用户勾选要下载到本机的附件
        if (attachmentDialogVisible && detail.attachments.isNotEmpty()) {
            MailAttachmentsDialog(
                attachments = detail.attachments,
                localId = detail.summary.localId,
                initialSelectedIndex = attachmentPreselectIndex,
                downloadedKeys = mailState.downloadedAttachmentKeys,
                downloadingKeys = mailState.downloadingAttachmentKeys,
                onDismiss = {
                    attachmentDialogVisible = false
                    attachmentPreselectIndex = null
                },
                onDownload = { selected ->
                    attachmentDialogVisible = false
                    attachmentPreselectIndex = null
                    mailVm.downloadAttachments(detail.summary, selected)
                }
            )
        }
    }

    composeDraft?.let { draft ->
        MailComposeDialog(
            accounts = mailState.accounts,
            draft = draft,
            sending = mailState.sending,
            onDismiss = { if (!mailState.sending) composeDraft = null },
            onSend = { req ->
                mailVm.sendNewMail(req) {
                    composeDraft = null
                }
            }
        )
    }

    mailState.errorMessage?.let { err ->
        ErrorGlassDialog(
            message = err,
            onDismiss = mailVm::consumeError
        )
    }
}

private fun buildMailReplyDraft(detail: MailMessageDetail): MailComposeDraft {
    val s = detail.summary
    val origSubject = s.displaySubject
    val replySubject = if (origSubject.startsWith("Re:", ignoreCase = true)) origSubject else "Re: $origSubject"
    val replyTo = s.fromAddress.ifBlank { s.toList }
    val quoted = buildString {
        append("\n\n------------------ 原始邮件 ------------------\n")
        append("发件人: ").append(s.displaySender)
        if (s.fromAddress.isNotBlank()) append(" <").append(s.fromAddress).append(">")
        append("\n时间: ").append(MailTimeFormatter.fullTime(s.sentAtMillis))
        append("\n主题: ").append(origSubject).append("\n\n")
        val bodyPreview = detail.plainBody.ifBlank {
            detail.htmlBody?.let(MailHtmlSanitizer::htmlToPlainText).orEmpty()
        }
        append(bodyPreview.take(1500))
    }
    val nextRefs = listOfNotNull(
        s.referencesHeader?.takeIf { it.isNotBlank() },
        s.messageIdHeader?.takeIf { it.isNotBlank() }
    ).joinToString(" ").ifBlank { null }
    return MailComposeDraft(
        initialAccountId = s.accountId,
        initialTo = replyTo,
        initialSubject = replySubject,
        initialBody = quoted,
        inReplyTo = s.messageIdHeader,
        references = nextRefs,
        isReply = true
    )
}

@Composable
private fun MailScopeHeaderBar(
    accounts: List<MailAccount>,
    selectedAccountId: String?,
    inboxUnreadCount: Int,
    unreadByAccount: Map<String, Int>,
    folderOptions: List<FolderOption>,
    currentFolderLabel: String,
    selectedFolderRole: String,
    selectedFolderPath: String?,
    onSelectAccount: (String?) -> Unit,
    onSelectFolder: (FolderOption) -> Unit,
    onManageAccounts: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tokens = LocalGlassTokens.current
    val density = LocalDensity.current
    var accountMenuOpen by remember { mutableStateOf(false) }
    var folderMenuOpen by remember { mutableStateOf(false) }

    val selectedAccount = remember(selectedAccountId, accounts) {
        selectedAccountId?.let { id -> accounts.firstOrNull { it.id == id } }
    }
    val accountTitle = selectedAccount?.uiLabel ?: "全部邮箱"
    val accountUnread = if (selectedAccount == null) inboxUnreadCount else (unreadByAccount[selectedAccount.id] ?: 0)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Account switcher popup pill (expands to show full email address)
        Box(modifier = Modifier.weight(1f)) {
            var widthPx by remember { mutableIntStateOf(0) }
            var heightPx by remember { mutableIntStateOf(0) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .onGloballyPositioned {
                        widthPx = it.size.width
                        heightPx = it.size.height
                    }
                    .noRipplePressable(pressedScale = 0.97f) { accountMenuOpen = true }
                    .clip(CircleShape)
                    .background(tokens.subtleFill)
                    .padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Email,
                    contentDescription = null,
                    tint = MailCobaltBlue,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = accountTitle,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (accountUnread > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MailCobaltBlue)
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = if (accountUnread > 99) "99+" else accountUnread.toString(),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "切换邮箱账号",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }

            if (accountMenuOpen) {
                Popup(
                    alignment = Alignment.TopStart,
                    offset = IntOffset(0, heightPx + with(density) { 6.dp.roundToPx() }),
                    onDismissRequest = { accountMenuOpen = false },
                    properties = PopupProperties(focusable = true)
                ) {
                    val menuWidth = with(density) { maxOf(widthPx, 220.dp.roundToPx()).toDp() }
                    Column(
                        modifier = Modifier
                            .width(menuWidth)
                            .heightIn(max = 320.dp)
                            .glassConvexOverlay(18.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp)
                    ) {
                        ScopePopupRow(
                            title = "全部邮箱 (${accounts.size})",
                            badgeCount = inboxUnreadCount,
                            selected = selectedAccountId == null,
                            onClick = {
                                accountMenuOpen = false
                                onSelectAccount(null)
                            }
                        )
                        accounts.forEach { acc ->
                            AppleGroupedDivider(startInset = 14.dp)
                            ScopePopupRow(
                                title = acc.uiLabel,
                                subtitle = if (acc.alias.isNotBlank()) "${acc.address} · ${acc.provider.shortBadge}" else acc.provider.shortBadge,
                                badgeCount = unreadByAccount[acc.id] ?: 0,
                                selected = selectedAccountId == acc.id,
                                onClick = {
                                    accountMenuOpen = false
                                    onSelectAccount(acc.id)
                                }
                            )
                        }
                        AppleGroupedDivider(startInset = 14.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .noRipplePressable {
                                    accountMenuOpen = false
                                    onManageAccounts()
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = null,
                                tint = GlassAccent.primaryDark,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "邮箱账号",
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                color = GlassAccent.primaryDark
                            )
                        }
                    }
                }
            }
        }

        // Folder switcher popup pill (compact wrap-content to leave room for full email address)
        Box(modifier = Modifier.widthIn(min = 90.dp, max = 126.dp)) {
            var widthPx by remember { mutableIntStateOf(0) }
            var heightPx by remember { mutableIntStateOf(0) }
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .onGloballyPositioned {
                        widthPx = it.size.width
                        heightPx = it.size.height
                    }
                    .noRipplePressable(pressedScale = 0.97f) { folderMenuOpen = true }
                    .clip(CircleShape)
                    .background(tokens.subtleFill)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(13.5.dp)
                )
                Text(
                    text = currentFolderLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Medium),
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "切换文件夹",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }

            if (folderMenuOpen) {
                Popup(
                    alignment = Alignment.TopEnd,
                    offset = IntOffset(0, heightPx + with(density) { 6.dp.roundToPx() }),
                    onDismissRequest = { folderMenuOpen = false },
                    properties = PopupProperties(focusable = true)
                ) {
                    val menuWidth = with(density) { maxOf(widthPx, 172.dp.roundToPx()).toDp() }
                    Column(
                        modifier = Modifier
                            .width(menuWidth)
                            .heightIn(max = 300.dp)
                            .glassConvexOverlay(18.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp)
                    ) {
                        folderOptions.forEachIndexed { idx, opt ->
                            if (idx > 0) AppleGroupedDivider(startInset = 14.dp)
                            val isSelected = opt.role.key == selectedFolderRole &&
                                (selectedAccountId == null || opt.remotePath == selectedFolderPath)
                            ScopePopupRow(
                                title = opt.label,
                                badgeCount = opt.unreadCount,
                                selected = isSelected,
                                onClick = {
                                    folderMenuOpen = false
                                    onSelectFolder(opt)
                                }
                            )
                        }
                    }
                }
            }
        }

    }
}

@Composable
private fun ScopePopupRow(
    title: String,
    subtitle: String? = null,
    badgeCount: Int = 0,
    selected: Boolean,
    onClick: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .noRipplePressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 13.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = if (selected) MailCobaltBlue else tokens.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (selected) MailCobaltBlue else MailCobaltBlue.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(
                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                    color = if (selected) Color.White else MailCobaltBlue
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MailCobaltBlue,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun MailGroupHeader(
    label: String,
    countText: String,
    topPadding: androidx.compose.ui.unit.Dp = 0.dp
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = topPadding, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = tokens.textSecondary
        )
        Text(
            text = countText,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = tokens.textTertiary
        )
    }
}

@Composable
private fun MailEmptyAccountContent(
    onAddAccount: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(GlassAccent.wash),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Email,
                contentDescription = null,
                tint = MailCobaltBlue,
                modifier = Modifier.size(26.dp)
            )
        }
        ApplePillButton(
            text = "添加邮箱账号",
            horizontalPadding = 24.dp,
            verticalPadding = 11.dp,
            onClick = onAddAccount
        )
    }
}

@Composable
private fun MailEmptyFolderCardContent(
    folderLabel: String,
    onSync: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Default.FolderOpen,
            contentDescription = null,
            tint = tokens.textTertiary,
            modifier = Modifier.size(28.dp)
        )
        Text(
            text = "${folderLabel}没有邮件",
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = tokens.textSecondary
        )
        ApplePillButton(
            text = "同步",
            style = AppleButtonStyle.Tinted,
            horizontalPadding = 18.dp,
            verticalPadding = 8.dp,
            onClick = onSync
        )
    }
}

@Composable
private fun MailGroupedRow(
    isFirst: Boolean,
    isLast: Boolean,
    showDivider: Boolean,
    content: @Composable () -> Unit
) {
    val shape = when {
        isFirst && isLast -> ContinuousCornerShape(18.dp)
        isFirst -> RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
        isLast -> RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp)
        else -> RectangleShape
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color(0xF2FFFFFF))
    ) {
        content()
        if (showDivider) {
            AppleGroupedDivider(startInset = 26.dp)
        }
    }
}

@Composable
private fun MailLinearRow(
    summary: MailMessageSummary,
    showAccountTag: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val tokens = LocalGlassTokens.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .noRippleCombinedPressable(
                pressedScale = 0.99f,
                onLongClick = onLongClick,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Line 1: Blue unread dot + Sender + Account tag + Attachment icon + Star + Short time
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(modifier = Modifier.width(8.dp), contentAlignment = Alignment.Center) {
                if (summary.unread) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MailCobaltBlue)
                    )
                }
            }

            Text(
                text = summary.displaySender,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 14.sp,
                    fontWeight = if (summary.unread) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (summary.unread) tokens.textPrimary else tokens.textPrimary.copy(alpha = 0.85f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )

            if (showAccountTag && summary.accountTag.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(tokens.subtleFill)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = summary.accountTag,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                        color = tokens.textSecondary,
                        maxLines = 1
                    )
                }
            }

            if (summary.hasAttachments) {
                Icon(
                    imageVector = Icons.Default.AttachFile,
                    contentDescription = "含附件",
                    tint = tokens.textTertiary,
                    modifier = Modifier.size(13.dp)
                )
            }

            Spacer(Modifier.weight(1f))

            // 仅作为已加星标的状态提示；星标操作已统一收敛到长按弹窗
            if (summary.starred) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = "已加星标",
                    tint = MailAmberStar,
                    modifier = Modifier.size(15.dp)
                )
            }

            Text(
                text = MailTimeFormatter.shortTime(summary.sentAtMillis),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.5.sp,
                    fontWeight = if (summary.unread) FontWeight.SemiBold else FontWeight.Normal,
                    fontFeatureSettings = "tnum"
                ),
                color = if (summary.unread) MailCobaltBlue else tokens.textTertiary,
                maxLines = 1
            )
        }

        // Line 2: Subject · Snippet single-line Linear preview
        val line2 = remember(summary.subject, summary.snippet, summary.unread, tokens) {
            buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        color = if (summary.unread) tokens.textPrimary else tokens.textPrimary.copy(alpha = 0.84f),
                        fontWeight = if (summary.unread) FontWeight.SemiBold else FontWeight.Medium
                    )
                ) {
                    append(summary.displaySubject)
                }
                if (summary.snippet.isNotBlank()) {
                    withStyle(SpanStyle(color = tokens.textTertiary)) {
                        append(" · ")
                    }
                    withStyle(SpanStyle(color = tokens.textSecondary, fontWeight = FontWeight.Normal)) {
                        append(summary.snippet)
                    }
                }
            }
        }
        Text(
            text = line2,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 18.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 14.dp)
        )
    }
}

@Composable
private fun MailAttachmentsDialog(
    attachments: List<MailAttachmentMeta>,
    localId: String,
    initialSelectedIndex: Int?,
    downloadedKeys: Set<String>,
    downloadingKeys: Set<String>,
    onDismiss: () -> Unit,
    onDownload: (List<MailAttachmentMeta>) -> Unit
) {
    val tokens = LocalGlassTokens.current
    val selected = remember(localId) {
        mutableStateListOf<Int>().apply {
            val initial = initialSelectedIndex
            if (initial != null && attachments.any { it.index == initial }) add(initial)
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .heightIn(max = 560.dp)
                .glassConvexOverlay(24.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "邮件附件",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = tokens.textPrimary
                    )
                    Text(
                        text = "共 ${attachments.size} 个",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                        color = tokens.textSecondary
                    )
                }
                DetailHeaderIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "关闭",
                    tint = tokens.textSecondary,
                    onClick = onDismiss
                )
            }
            HorizontalDivider(thickness = 0.6.dp, color = tokens.separator)
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                attachments.forEach { att ->
                    val key = "${localId}#${att.index}"
                    val isDownloaded = key in downloadedKeys
                    val isDownloading = key in downloadingKeys
                    val isSelected = att.index in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousCornerShape(14.dp))
                            .background(if (isSelected) MailCobaltBlue.copy(alpha = 0.10f) else tokens.subtleFill)
                            .noRipplePressable(
                                enabled = !isDownloaded && !isDownloading,
                                pressedScale = 0.98f
                            ) {
                                if (isSelected) selected.remove(att.index) else selected.add(att.index)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(if (isSelected) MailCobaltBlue else tokens.subtleFill),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AttachFile,
                                    contentDescription = null,
                                    tint = tokens.textSecondary,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = att.name,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                color = tokens.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = att.formattedSize,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = tokens.textTertiary
                            )
                        }
                        when {
                            isDownloading -> CircularProgressIndicator(
                                color = MailCobaltBlue,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            isDownloaded -> Text(
                                text = "已下载",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = GlassAccent.successDeep
                            )
                            else -> Unit
                        }
                    }
                }
            }
            HorizontalDivider(thickness = 0.6.dp, color = tokens.separator)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ApplePillButton(
                    text = "取消",
                    style = AppleButtonStyle.Neutral,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                ApplePillButton(
                    text = if (selected.isEmpty()) "下载" else "下载（${selected.size}）",
                    style = AppleButtonStyle.Primary,
                    enabled = selected.isNotEmpty(),
                    onClick = {
                        onDownload(attachments.filter { it.index in selected })
                    },
                    modifier = Modifier.weight(1.4f)
                )
            }
        }
    }
}

@Composable
private fun MailDetailScreen(
    detail: MailMessageDetail,
    loading: Boolean,
    sending: Boolean,
    toastMessage: String?,
    downloadedAttachmentKeys: Set<String>,
    downloadingAttachmentKeys: Set<String>,
    onBack: () -> Unit,
    onAttachmentClick: (MailAttachmentMeta) -> Unit,
    onSendQuickReply: (String, () -> Unit) -> Unit
) {
    val tokens = LocalGlassTokens.current
    val context = LocalContext.current
    val s = detail.summary

    var replyDraft by remember(s.localId) { mutableStateOf("") }
    var metaExpanded by remember(s.localId) { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.White
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .statusBarsPadding()
                    .padding(start = 6.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = tokens.textPrimary
                    )
                }
                if (s.accountTag.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(tokens.subtleFill)
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = s.accountTag,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = tokens.textSecondary,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = s.folderName.ifBlank { s.folderRole.label },
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                    color = tokens.textTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(thickness = 0.5.dp, color = tokens.separator)

            // Full-width scrollable mail body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                SelectionContainer {
                    Text(
                        text = s.displaySubject,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 18.sp,
                            lineHeight = 26.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = tokens.textPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    )
                }

                // Sender Meta (tap recipient line to expand full addresses)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(11.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MailCobaltBlue.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = s.initials,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MailCobaltBlue
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s.displaySender,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = tokens.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = MailTimeFormatter.fullTime(s.sentAtMillis),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 12.sp,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = tokens.textTertiary,
                                maxLines = 1
                            )
                        }

                        val hasExtraMeta = s.fromAddress.isNotBlank() || s.toList.isNotBlank() || s.ccList.isNotBlank()
                        if (hasExtraMeta) {
                            Row(
                                modifier = Modifier
                                    .noRipplePressable { metaExpanded = !metaExpanded },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = if (s.toList.isNotBlank()) "至 ${compactRecipient(s.toList)}" else s.fromAddress,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
                                    color = tokens.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = if (metaExpanded) "收起" else "展开",
                                    tint = tokens.textTertiary,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .rotate(if (metaExpanded) 180f else 0f)
                                )
                            }
                        }

                        AnimatedVisibility(visible = metaExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp)
                                    .clip(ContinuousCornerShape(10.dp))
                                    .background(tokens.subtleFill)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (s.fromAddress.isNotBlank()) {
                                    MailMetaDetailRow(label = "发件人", value = s.fromAddress)
                                }
                                if (s.toList.isNotBlank()) {
                                    MailMetaDetailRow(label = "收件人", value = s.toList)
                                }
                                if (s.ccList.isNotBlank()) {
                                    MailMetaDetailRow(label = "抄送", value = s.ccList)
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.5.dp,
                    color = tokens.separator
                )

                val htmlBody = detail.htmlBody
                if (loading && detail.plainBody.isBlank() && htmlBody.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = GlassAccent.primary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "正在加载正文…",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                    }
                } else if (!htmlBody.isNullOrBlank()) {
                    val wrapped = remember(htmlBody) {
                        MailHtmlSanitizer.wrapForWebView(htmlBody, allowRemoteImages = true)
                    }
                    key(s.localId, wrapped.hashCode()) {
                        MailHtmlWebView(
                            htmlDocument = wrapped,
                            onOpenExternalUrl = { url ->
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }
                            }
                        )
                    }
                } else {
                    SelectionContainer {
                        Text(
                            text = detail.plainBody.ifBlank { "没有正文内容" },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 15.sp,
                                lineHeight = 24.sp
                            ),
                            color = tokens.textPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        )
                    }
                }

                // 附件直接附在邮件末尾；点击任意附件再弹出下载选择弹窗
                if (detail.attachments.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "附件（${detail.attachments.size}）",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = tokens.textSecondary
                        )
                        detail.attachments.forEach { att ->
                            val key = "${s.localId}#${att.index}"
                            val isDownloading = key in downloadingAttachmentKeys
                            val isDownloaded = key in downloadedAttachmentKeys
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousCornerShape(12.dp))
                                    .background(tokens.subtleFill)
                                    .noRipplePressable(enabled = !isDownloading, pressedScale = 0.98f) {
                                        onAttachmentClick(att)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AttachFile,
                                    contentDescription = null,
                                    tint = MailCobaltBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = att.name,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = att.formattedSize,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        color = tokens.textTertiary
                                    )
                                }
                                when {
                                    isDownloading -> CircularProgressIndicator(
                                        color = MailCobaltBlue,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    isDownloaded -> Text(
                                        text = "已下载",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = GlassAccent.successDeep
                                    )
                                    else -> Text(
                                        text = "下载",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MailCobaltBlue
                                    )
                                }
                            }
                        }
                    }
                }

                if (detail.quickReplies.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        detail.quickReplies.forEach { reply ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(0.84f)
                                    .clip(RoundedCornerShape(14.dp, 14.dp, 4.dp, 14.dp))
                                    .background(MailCobaltBlue)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = reply.text,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
                                    color = Color.White
                                )
                                Text(
                                    text = "我 · ${MailTimeFormatter.replyClock(reply.timestampMillis)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = Color.White.copy(alpha = 0.78f),
                                    modifier = Modifier.align(Alignment.End)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
            }

            HorizontalDivider(thickness = 0.5.dp, color = tokens.separator)

            // Docked bottom quick reply bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White)
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .clip(CircleShape)
                        .background(tokens.subtleFill)
                        .padding(horizontal = 14.dp, vertical = 9.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (replyDraft.isEmpty()) {
                        Text(
                            text = "回复 ${s.displaySender}…",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.5.sp),
                            color = tokens.textTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = replyDraft,
                        onValueChange = { replyDraft = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 13.5.sp,
                            color = tokens.textPrimary
                        ),
                        cursorBrush = SolidColor(MailCobaltBlue),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (replyDraft.isNotBlank() && !sending) {
                                    onSendQuickReply(replyDraft) { replyDraft = "" }
                                }
                            }
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                val canSend = replyDraft.isNotBlank() && !sending
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(if (canSend) MailCobaltBlue else tokens.subtleFill)
                        .noRipplePressable(enabled = canSend, pressedScale = 0.94f) {
                            onSendQuickReply(replyDraft) { replyDraft = "" }
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (sending) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Text(
                            text = "发送",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold),
                            color = if (canSend) Color.White else tokens.textTertiary
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = toastMessage != null,
            enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
            exit = fadeOut(tween(160)) + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 68.dp)
        ) {
            toastMessage?.let { msg ->
                CustomSnackbar(message = msg)
            }
        }
        }
    }
}

@Composable
private fun MailMetaDetailRow(
    label: String,
    value: String
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
            color = tokens.textTertiary,
            modifier = Modifier.width(40.dp)
        )
        SelectionContainer {
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                color = tokens.textSecondary
            )
        }
    }
}

private fun compactRecipient(raw: String): String {
    val first = raw.split(',', '，', ';', '；').firstOrNull { it.isNotBlank() }?.trim() ?: return raw
    val display = first.substringBefore('<').trim().trim('"')
    return if (display.isNotEmpty()) display else first
}

@Composable
private fun DetailHeaderIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .noRipplePressable(pressedScale = 0.88f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(19.dp)
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MailHtmlWebView(
    htmlDocument: String,
    onOpenExternalUrl: (String) -> Unit
) {
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                settings.apply {
                    javaScriptEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    domStorageEnabled = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    loadsImagesAutomatically = true
                    blockNetworkImage = false
                    // 复杂邮件可用双指放大阅读
                    setSupportZoom(true)
                    builtInZoomControls = true
                    displayZoomControls = false
                    useWideViewPort = false
                    loadWithOverviewMode = true
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val url = request?.url?.toString() ?: return true
                        if (url.startsWith("https://", ignoreCase = true) ||
                            url.startsWith("http://", ignoreCase = true) ||
                            url.startsWith("mailto:", ignoreCase = true)
                        ) {
                            onOpenExternalUrl(url)
                        }
                        return true
                    }
                }
                loadDataWithBaseURL(null, htmlDocument, "text/html", "UTF-8", null)
            }
        },
        update = { webView ->
            webView.settings.loadsImagesAutomatically = true
            webView.settings.blockNetworkImage = false
        },
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight()
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MailComposeDialog(
    accounts: List<MailAccount>,
    draft: MailComposeDraft,
    sending: Boolean,
    onDismiss: () -> Unit,
    onSend: (OutgoingMailRequest) -> Unit
) {
    val tokens = LocalGlassTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedAccountId by remember {
        mutableStateOf(
            draft.initialAccountId
                ?: accounts.firstOrNull { it.isDefault }?.id
                ?: accounts.firstOrNull()?.id
                ?: ""
        )
    }
    var toText by remember { mutableStateOf(draft.initialTo) }
    var ccText by remember { mutableStateOf(draft.initialCc) }
    var showCc by remember { mutableStateOf(draft.initialCc.isNotBlank()) }
    var subjectText by remember { mutableStateOf(draft.initialSubject) }
    var bodyText by remember { mutableStateOf(draft.initialBody) }
    var localError by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .imePadding()
                .heightIn(max = 690.dp)
                .glassConvexOverlay(24.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (draft.isReply) "回复邮件" else "新邮件",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                    color = tokens.textPrimary
                )
                DetailHeaderIconButton(
                    icon = Icons.Default.Close,
                    contentDescription = "关闭",
                    tint = tokens.textSecondary,
                    onClick = onDismiss
                )
            }

            HorizontalDivider(thickness = 0.6.dp, color = tokens.separator)

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (accounts.size > 1) {
                    AppleDropdownSelector(
                        label = "发件账号",
                        options = accounts.map { acc -> acc.id to "${acc.uiLabel} (${acc.address})" },
                        selected = selectedAccountId,
                        onSelected = { selectedAccountId = it },
                        enabled = !sending
                    )
                } else if (accounts.size == 1) {
                    val only = accounts.first()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousCornerShape(12.dp))
                            .background(tokens.subtleFill)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "发件人",
                            style = MaterialTheme.typography.labelMedium,
                            color = tokens.textSecondary
                        )
                        Text(
                            text = "${only.uiLabel} <${only.address}>",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = tokens.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                OutlinedTextField(
                    value = toText,
                    onValueChange = {
                        toText = it
                        localError = null
                    },
                    label = { Text("收件人") },
                    placeholder = { Text("逗号分隔", color = tokens.textTertiary) },
                    trailingIcon = {
                        if (!showCc) {
                            Text(
                                text = "抄送",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MailCobaltBlue,
                                modifier = Modifier
                                    .noRipplePressable { showCc = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    },
                    singleLine = true,
                    shape = ContinuousCornerShape(14.dp),
                    colors = appleOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                if (showCc) {
                    OutlinedTextField(
                        value = ccText,
                        onValueChange = {
                            ccText = it
                            localError = null
                        },
                        label = { Text("抄送") },
                        placeholder = { Text("example@qq.com", color = tokens.textTertiary) },
                        singleLine = true,
                        shape = ContinuousCornerShape(14.dp),
                        colors = appleOutlinedTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = subjectText,
                    onValueChange = { subjectText = it },
                    label = { Text("主题") },
                    singleLine = true,
                    shape = ContinuousCornerShape(14.dp),
                    colors = appleOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = bodyText,
                    onValueChange = {
                        bodyText = it
                        localError = null
                    },
                    label = { Text("正文") },
                    minLines = 5,
                    maxLines = 10,
                    shape = ContinuousCornerShape(14.dp),
                    colors = appleOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                localError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = GlassAccent.error
                    )
                }
            }

            HorizontalDivider(thickness = 0.6.dp, color = tokens.separator)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ApplePillButton(
                    text = "取消",
                    style = AppleButtonStyle.Neutral,
                    enabled = !sending,
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                )
                ApplePillButton(
                    text = "发送",
                    style = AppleButtonStyle.Primary,
                    loading = sending,
                    enabled = !sending && selectedAccountId.isNotBlank(),
                    onClick = {
                        val toTrimmed = toText.trim()
                        if (toTrimmed.isEmpty()) {
                            localError = "先填收件人邮箱"
                            return@ApplePillButton
                        }
                        val parsedTo = MailRecipientParser.parseList(toTrimmed)
                        if (parsedTo.isFailure) {
                            localError = parsedTo.exceptionOrNull()?.message ?: "收件人邮箱格式不对"
                            return@ApplePillButton
                        }
                        if (ccText.isNotBlank()) {
                            val parsedCc = MailRecipientParser.parseList(ccText)
                            if (parsedCc.isFailure) {
                                localError = parsedCc.exceptionOrNull()?.message ?: "抄送邮箱格式不对"
                                return@ApplePillButton
                            }
                        }
                        if (subjectText.isBlank() && bodyText.isBlank()) {
                            localError = "主题和正文至少填一项"
                            return@ApplePillButton
                        }
                        localError = null
                        onSend(
                            OutgoingMailRequest(
                                accountId = selectedAccountId,
                                to = toTrimmed,
                                cc = ccText.trim(),
                                subject = subjectText.trim().ifEmpty { "（无主题）" },
                                textBody = bodyText,
                                inReplyTo = draft.inReplyTo,
                                references = draft.references
                            )
                        )
                    },
                    modifier = Modifier.weight(1.4f)
                )
            }
        }
    }
}

@Composable
private fun HomeMoreMenuRow(
    icon: ImageVector,
    label: String,
    iconTint: Color,
    selected: Boolean = false,
    onClick: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = 14.5.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (selected) GlassAccent.primaryDark else tokens.textPrimary,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        if (selected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = GlassAccent.primaryDark,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun MailActionSheetRow(
    icon: ImageVector,
    label: String,
    iconTint: Color,
    labelColor: Color = LocalGlassTokens.current.textPrimary,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium
            ),
            color = labelColor,
            maxLines = 1
        )
    }
}
