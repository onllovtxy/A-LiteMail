package com.litemail.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.litemail.app.mail.MailAccount
import com.litemail.app.mail.MailPresets
import com.litemail.app.mail.MailProviderKind
import com.litemail.app.mail.MailSecurity
import com.litemail.app.mail.MailServerSettings
import com.litemail.app.mail.MailViewModel
import com.litemail.app.mail.OutlookDeviceCode
import com.litemail.app.mail.OutlookOAuthSettings
import com.litemail.app.ui.components.AppleButtonStyle
import com.litemail.app.ui.components.AppleDropdownSelector
import com.litemail.app.ui.components.AppleGlassTopBar
import com.litemail.app.ui.components.ApplePillButton
import com.litemail.app.ui.components.AppleSelectableChip
import com.litemail.app.ui.components.ConfirmDeleteDialog
import com.litemail.app.ui.components.ErrorGlassDialog
import com.litemail.app.ui.components.GlassDialogAction
import com.litemail.app.ui.components.GlassDialogActionRow
import com.litemail.app.ui.components.GlassPasswordField
import com.litemail.app.ui.components.appleOutlinedTextFieldColors
import com.litemail.app.ui.components.noRippleCombinedPressable
import com.litemail.app.ui.theme.ContinuousCornerShape
import com.litemail.app.ui.theme.GlassAccent
import com.litemail.app.ui.theme.LocalGlassTokens
import com.litemail.app.ui.theme.glassCard
import com.litemail.app.ui.theme.glassConvexOverlay
import com.litemail.app.ui.theme.subtleFill

@Composable
fun MailAccountsScreen(
    mailVm: MailViewModel,
    onBack: () -> Unit
) {
    val state by mailVm.state.collectAsState()
    val tokens = LocalGlassTokens.current
    val context = LocalContext.current

    var showAddDialog by remember { mutableStateOf(false) }
    var showOutlookClientIdDialog by remember { mutableStateOf(false) }
    var outlookClientId by remember { mutableStateOf(OutlookOAuthSettings.clientId(context)) }
    var actionTarget by remember { mutableStateOf<MailAccount?>(null) }
    var editingAccount by remember { mutableStateOf<MailAccount?>(null) }
    var deleteTarget by remember { mutableStateOf<MailAccount?>(null) }

    state.toastMessage?.let { msg ->
        androidx.compose.runtime.LaunchedEffect(msg) {
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            mailVm.consumeToast()
        }
    }

    state.errorMessage?.let { err ->
        ErrorGlassDialog(
            message = err,
            onDismiss = mailVm::consumeError
        )
    }

    Scaffold(
        modifier = Modifier.statusBarsPadding(),
        containerColor = Color.Transparent
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            AppleGlassTopBar(
                title = "邮箱账号",
                onBack = onBack,
                trailing = {
                    ApplePillButton(
                        text = "添加",
                        leadingIcon = Icons.Default.Add,
                        style = AppleButtonStyle.Glass,
                        horizontalPadding = 14.dp,
                        verticalPadding = 8.dp,
                        onClick = { showAddDialog = true }
                    )
                }
            )

            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                state.accounts.forEach { account ->
                    val unread = state.unreadByAccount[account.id] ?: 0
                    MailAccountCard(
                        account = account,
                        unreadCount = unread,
                        enabled = !state.accountBusy,
                        onLongClick = { actionTarget = account }
                    )
                }

                // Outlook OAuth client_id 配置入口（从原宿主 App 设置页迁移而来）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .glassCard(16.dp)
                        .clickable { showOutlookClientIdDialog = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Key,
                        contentDescription = null,
                        tint = GlassAccent.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Outlook 客户端 ID",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = tokens.textPrimary
                        )
                        Text(
                            text = if (outlookClientId.isBlank()) "未配置（使用 Outlook 登录前填写）" else "已配置",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                    }
                    Text(
                        text = "设置",
                        style = MaterialTheme.typography.labelLarge,
                        color = GlassAccent.primary
                    )
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (showOutlookClientIdDialog) {
        OutlookClientIdDialog(
            initialValue = outlookClientId,
            onDismiss = { showOutlookClientIdDialog = false },
            onSave = { value ->
                OutlookOAuthSettings.saveClientId(context, value)
                outlookClientId = value.trim()
                showOutlookClientIdDialog = false
                Toast.makeText(context, "Outlook 客户端 ID 已保存", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showAddDialog) {
        AddMailAccountDialog(
            isFirstAccount = state.accounts.isEmpty(),
            busy = state.accountBusy,
            onDismiss = {
                mailVm.cancelOutlookSignIn()
                if (!state.accountBusy) showAddDialog = false
            },
            onStartOutlookSignIn = { onAuthorizeUrl, onSuccess, onError ->
                mailVm.startOutlookSignIn(onAuthorizeUrl, onSuccess, onError)
            },
            onStartOutlookDeviceCodeSignIn = { onDeviceCode, onSuccess, onError ->
                mailVm.startOutlookDeviceCodeSignIn(onDeviceCode, onSuccess, onError)
            },
            onCancelOutlookSignIn = { mailVm.cancelOutlookSignIn() },
            onSubmit = { address, displayName, alias, provider, imap, smtp, password, setDefault, onError ->
                mailVm.addAccount(
                    address = address,
                    displayName = displayName,
                    alias = alias,
                    provider = provider,
                    imap = imap,
                    smtp = smtp,
                    password = password,
                    setAsDefault = setDefault,
                    onSuccess = { showAddDialog = false },
                    onError = onError
                )
            }
        )
    }

    actionTarget?.let { target ->
        val actions = buildList {
            if (!target.isDefault && state.accounts.size > 1) {
                add(
                    GlassDialogAction(
                        label = "设为默认",
                        color = GlassAccent.primary
                    ) {
                        actionTarget = null
                        mailVm.setDefaultAccount(target.id)
                    }
                )
            }
            add(
                GlassDialogAction(
                    label = "编辑",
                    color = tokens.textPrimary
                ) {
                    actionTarget = null
                    editingAccount = target
                }
            )
            add(
                GlassDialogAction(
                    label = "删除",
                    color = GlassAccent.error
                ) {
                    actionTarget = null
                    deleteTarget = target
                }
            )
        }
        AlertDialog(
            onDismissRequest = { actionTarget = null },
            modifier = Modifier.glassConvexOverlay(24.dp),
            shape = ContinuousCornerShape(24.dp),
            containerColor = Color.Transparent,
            title = {
                Text(
                    text = target.uiLabel,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = GlassAccent.primaryDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            confirmButton = {
                GlassDialogActionRow(actions = actions)
            }
        )
    }

    editingAccount?.let { target ->
        EditMailAccountDialog(
            account = target,
            busy = state.accountBusy,
            onDismiss = { if (!state.accountBusy) editingAccount = null },
            onSubmit = { displayName, alias, imap, smtp, newPassword, setDefault, onError ->
                mailVm.updateAccount(
                    existing = target,
                    displayName = displayName,
                    alias = alias,
                    imap = imap,
                    smtp = smtp,
                    newPassword = newPassword,
                    setAsDefault = setDefault,
                    onSuccess = { editingAccount = null },
                    onError = onError
                )
            }
        )
    }

    deleteTarget?.let { target ->
        ConfirmDeleteDialog(
            title = "移除邮箱账号",
            message = "确定要移除「${target.uiLabel}」吗？将同步清除该账号的本地邮件缓存，不会删除服务器上的邮件。",
            confirmText = "移除账号",
            onConfirm = {
                deleteTarget = null
                mailVm.deleteAccount(target.id)
            },
            onDismiss = { deleteTarget = null }
        )
    }
}

@Composable
private fun MailAccountCard(
    account: MailAccount,
    unreadCount: Int,
    enabled: Boolean,
    onLongClick: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .noRippleCombinedPressable(
                enabled = enabled,
                pressedScale = 0.98f,
                onLongClick = onLongClick,
                onClick = {}
            )
            .glassCard(22.dp)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(ContinuousCornerShape(13.dp))
                .background(GlassAccent.washStrong),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = account.provider.shortBadge,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = GlassAccent.primaryDark,
                maxLines = 1
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = account.uiLabel,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (account.isDefault) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(GlassAccent.washStrong)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "默认发件",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = GlassAccent.primary
                        )
                    }
                }
                if (unreadCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xFF2563EB))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "$unreadCount 未读",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White
                        )
                    }
                }
            }
            if (account.alias.isNotBlank() && account.alias != account.address) {
                Text(
                    text = account.address,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private data class ServerFormState(
    val host: String = "",
    val port: String = "993",
    val security: MailSecurity = MailSecurity.TLS,
    val hostEdited: Boolean = false
) {
    fun toSettings(username: String): MailServerSettings =
        MailServerSettings(
            host = host.trim(),
            port = port.trim().toIntOrNull() ?: 0,
            security = security,
            username = username.trim()
        )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddMailAccountDialog(
    isFirstAccount: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onStartOutlookSignIn: (
        onAuthorizeUrl: (String) -> Unit,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) -> Unit = { _, _, _ -> },
    onStartOutlookDeviceCodeSignIn: (
        onDeviceCode: (OutlookDeviceCode) -> Unit,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) -> Unit = { _, _, _ -> },
    onCancelOutlookSignIn: () -> Unit = {},
    onSubmit: (
        address: String,
        displayName: String,
        alias: String,
        provider: MailProviderKind,
        imap: MailServerSettings,
        smtp: MailServerSettings?,
        password: String,
        setAsDefault: Boolean,
        onError: (String) -> Unit
    ) -> Unit
) {
    val tokens = LocalGlassTokens.current
    val context = LocalContext.current

    var provider by remember { mutableStateOf(MailProviderKind.QQ) }
    var address by remember { mutableStateOf("") }
    var alias by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var setAsDefault by remember { mutableStateOf(isFirstAccount) }
    var imapForm by remember { mutableStateOf(ServerFormState(port = "993", security = MailSecurity.TLS)) }
    var smtpForm by remember { mutableStateOf(ServerFormState(port = "465", security = MailSecurity.TLS)) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var oauthCredential by remember { mutableStateOf<String?>(null) }
    var oauthDevice by remember { mutableStateOf<OutlookDeviceCode?>(null) }
    var oauthAuthorizeUrl by remember { mutableStateOf<String?>(null) }
    var oauthDeviceCodeMode by remember { mutableStateOf(false) }
    var oauthWaiting by remember { mutableStateOf(false) }
    var oauthError by remember { mutableStateOf<String?>(null) }

    val preset = remember(provider, address) { MailPresets.resolvePreset(provider, address) }
    val detectedPreset = remember(provider, address) {
        if (provider == MailProviderKind.GENERIC) MailPresets.detectProviderKind(address) else null
    }
    val oauthEnabled = MailProviderKind.requiresOAuth(provider)
    val addressPlaceholder = when (provider) {
        MailProviderKind.QQ -> "12345678@qq.com"
        MailProviderKind.NETEASE -> "name@163.com"
        MailProviderKind.MAIL139 -> "13800138000@139.com"
        MailProviderKind.OUTLOOK -> "name@outlook.com"
        MailProviderKind.GENERIC -> "name@example.com"
    }

    AlertDialog(
        onDismissRequest = {
            onCancelOutlookSignIn()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.93f)
            .glassConvexOverlay(24.dp),
        shape = ContinuousCornerShape(24.dp),
        containerColor = Color.Transparent,
        title = {
            Text(
                text = "添加邮箱账号",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = tokens.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MailProviderKind.entries.forEach { item ->
                        AppleSelectableChip(
                            label = item.label,
                            selected = provider == item,
                            onClick = {
                                if (item != provider) {
                                    onCancelOutlookSignIn()
                                    oauthCredential = null
                                    oauthDevice = null
                                    oauthAuthorizeUrl = null
                                    oauthDeviceCodeMode = false
                                    oauthWaiting = false
                                    oauthError = null
                                }
                                provider = item
                                errorMsg = null
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = address,
                    onValueChange = { next ->
                        address = next
                        errorMsg = null
                        if (!imapForm.hostEdited) {
                            imapForm = imapForm.copy(host = MailPresets.guessHost(next, "imap"))
                        }
                        if (!smtpForm.hostEdited) {
                            smtpForm = smtpForm.copy(host = MailPresets.guessHost(next, "smtp"))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("登录邮箱地址") },
                    placeholder = { Text(addressPlaceholder) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    shape = ContinuousCornerShape(14.dp),
                    colors = appleOutlinedTextFieldColors()
                )

                detectedPreset?.let { suggested ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousCornerShape(12.dp))
                            .background(GlassAccent.wash)
                            .clickable {
                                provider = suggested
                                errorMsg = null
                            }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "检测到 ${suggested.label}，点此一键使用预设免填服务器",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = GlassAccent.primaryDark
                        )
                    }
                }

                if (!oauthEnabled) {
                    GlassPasswordField(
                        value = password,
                        onValueChange = {
                            password = it
                            errorMsg = null
                        },
                        label = if (preset != null) "邮箱授权码（非登录密码）" else "密码 / 授权码",
                        shape = ContinuousCornerShape(14.dp)
                    )
                } else {
                    OutlookOAuthCard(
                        waiting = oauthWaiting,
                        device = oauthDevice,
                        authorizeUrl = oauthAuthorizeUrl,
                        deviceCodeMode = oauthDeviceCodeMode,
                        authorized = oauthCredential != null,
                        error = oauthError,
                        onStartLoopback = {
                            errorMsg = null
                            oauthError = null
                            oauthCredential = null
                            oauthDevice = null
                            oauthAuthorizeUrl = null
                            oauthDeviceCodeMode = false
                            if (OutlookOAuthSettings.clientId(context).isBlank()) {
                                oauthError = "请先在「账号管理 → Outlook 客户端 ID」填写 Azure 应用的 client_id。"
                            } else {
                                oauthWaiting = true
                                onStartOutlookSignIn(
                                    { url ->
                                        oauthAuthorizeUrl = url
                                        runCatching {
                                            context.startActivity(
                                                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            )
                                        }.onFailure {
                                            oauthError = "无法打开浏览器，请点「重新打开浏览器」重试。"
                                        }
                                    },
                                    { credential ->
                                        oauthWaiting = false
                                        oauthAuthorizeUrl = null
                                        oauthError = null
                                        oauthCredential = credential
                                    },
                                    { msg ->
                                        oauthWaiting = false
                                        oauthError = msg
                                    }
                                )
                            }
                        },
                        onStartDeviceCode = {
                            errorMsg = null
                            oauthError = null
                            oauthCredential = null
                            oauthAuthorizeUrl = null
                            oauthDeviceCodeMode = true
                            if (OutlookOAuthSettings.clientId(context).isBlank()) {
                                oauthDeviceCodeMode = false
                                oauthError = "请先在「账号管理 → Outlook 客户端 ID」填写 Azure 应用的 client_id。"
                            } else {
                                oauthWaiting = true
                                onStartOutlookDeviceCodeSignIn(
                                    { device -> oauthDevice = device },
                                    { credential ->
                                        oauthWaiting = false
                                        oauthDevice = null
                                        oauthDeviceCodeMode = false
                                        oauthError = null
                                        oauthCredential = credential
                                    },
                                    { msg ->
                                        oauthWaiting = false
                                        oauthError = msg
                                    }
                                )
                            }
                        },
                        onCancel = {
                            onCancelOutlookSignIn()
                            oauthWaiting = false
                            oauthDevice = null
                            oauthAuthorizeUrl = null
                            oauthDeviceCodeMode = false
                        },
                        onCopyCode = { code -> copyText(context, "Outlook 设备代码", code) },
                        onOpenBrowser = { url ->
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                }

                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("界面展示邮箱 / 备注（可选）") },
                    placeholder = { Text("例如：工作邮箱 或 alias@foxmail.com") },
                    singleLine = true,
                    shape = ContinuousCornerShape(14.dp),
                    colors = appleOutlinedTextFieldColors()
                )

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("发件人显示名（可选）") },
                    singleLine = true,
                    shape = ContinuousCornerShape(14.dp),
                    colors = appleOutlinedTextFieldColors()
                )

                if (preset != null) {
                    ProviderGuideCard(
                        provider = provider,
                        address = address,
                        presetImap = "${preset.imapHost}:${preset.imapPort}",
                        presetSmtp = "${preset.smtpHost}:${preset.smtpPort}",
                        onOpenWebmail = { url ->
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                } else {
                    ServerConfigSection(
                        title = "收件服务器（IMAP）",
                        protocol = "imap",
                        lockHost = false,
                        state = imapForm,
                        onChange = { imapForm = it }
                    )
                    ServerConfigSection(
                        title = "发件服务器（SMTP，可选，发信时需要）",
                        protocol = "smtp",
                        lockHost = false,
                        state = smtpForm,
                        onChange = { smtpForm = it }
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousCornerShape(14.dp))
                        .background(tokens.subtleFill)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "设为默认发件邮箱",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary
                    )
                    Switch(
                        checked = setAsDefault,
                        onCheckedChange = { setAsDefault = it }
                    )
                }

                errorMsg?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = GlassAccent.errorDeep,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousCornerShape(12.dp))
                            .background(GlassAccent.error.copy(alpha = 0.10f))
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }
        },
        confirmButton = {
            GlassDialogActionRow(
                actions = listOf(
                    GlassDialogAction(
                        label = "取消",
                        color = tokens.textSecondary,
                        enabled = !busy,
                        onClick = {
                            onCancelOutlookSignIn()
                            onDismiss()
                        }
                    ),
                    GlassDialogAction(
                        label = if (busy) "正在验证…" else "验证并添加",
                        color = GlassAccent.primary,
                        enabled = !busy,
                        onClick = {
                            val cleanAddr = address.trim()
                            if (!cleanAddr.contains("@") || cleanAddr.contains(" ")) {
                                errorMsg = "请输入完整的邮箱地址。"
                                return@GlassDialogAction
                            }
                            if (provider == MailProviderKind.OUTLOOK) {
                                val credential = oauthCredential
                                if (credential.isNullOrBlank()) {
                                    errorMsg = "请先点击「使用 Microsoft 账号登录」完成授权。"
                                    return@GlassDialogAction
                                }
                                val outlookPreset = preset
                                    ?: MailPresets.resolvePreset(MailProviderKind.OUTLOOK, cleanAddr)
                                    ?: run {
                                        errorMsg = "Outlook 预设不可用。"
                                        return@GlassDialogAction
                                    }
                                errorMsg = null
                                onSubmit(
                                    cleanAddr,
                                    displayName.trim(),
                                    alias.trim(),
                                    MailProviderKind.OUTLOOK,
                                    MailServerSettings(outlookPreset.imapHost, outlookPreset.imapPort, outlookPreset.imapSecurity, cleanAddr),
                                    MailServerSettings(outlookPreset.smtpHost, outlookPreset.smtpPort, outlookPreset.smtpSecurity, cleanAddr),
                                    credential,
                                    setAsDefault
                                ) { msg -> errorMsg = msg }
                                return@GlassDialogAction
                            }
                            if (preset != null) {
                                val cleanPwd = password.replace(Regex("\\s+"), "")
                                if (cleanPwd.isEmpty()) {
                                    errorMsg = when (provider) {
                                        MailProviderKind.QQ -> "请输入在 QQ 邮箱网页版生成的 16 位授权码。"
                                        MailProviderKind.NETEASE -> "请输入在网易邮箱网页版开启 IMAP/SMTP 后生成的授权密码。"
                                        MailProviderKind.MAIL139 -> "请输入在 139 邮箱网页版获取的授权码。"
                                        MailProviderKind.OUTLOOK -> "请先完成 Microsoft 账号授权。"
                                        MailProviderKind.GENERIC -> "请输入密码或授权码。"
                                    }
                                    return@GlassDialogAction
                                }
                                errorMsg = null
                                onSubmit(
                                    cleanAddr,
                                    displayName.trim(),
                                    alias.trim(),
                                    provider,
                                    MailServerSettings(preset.imapHost, preset.imapPort, preset.imapSecurity, cleanAddr),
                                    MailServerSettings(preset.smtpHost, preset.smtpPort, preset.smtpSecurity, cleanAddr),
                                    cleanPwd,
                                    setAsDefault
                                ) { msg -> errorMsg = msg }
                            } else {
                                if (password.isEmpty()) {
                                    errorMsg = "请输入该账号的密码或授权码。"
                                    return@GlassDialogAction
                                }
                                val imapSettings = imapForm.toSettings(cleanAddr)
                                imapSettings.validateSecurity()?.let {
                                    errorMsg = "收件服务器：$it"
                                    return@GlassDialogAction
                                }
                                val smtpSettings = if (smtpForm.host.isNotBlank()) {
                                    smtpForm.toSettings(cleanAddr).also { s ->
                                        s.validateSecurity()?.let {
                                            errorMsg = "发件服务器：$it"
                                            return@GlassDialogAction
                                        }
                                    }
                                } else null
                                errorMsg = null
                                onSubmit(
                                    cleanAddr,
                                    displayName.trim(),
                                    alias.trim(),
                                    MailProviderKind.GENERIC,
                                    imapSettings,
                                    smtpSettings,
                                    password,
                                    setAsDefault
                                ) { msg -> errorMsg = msg }
                            }
                        }
                    )
                )
            )
        }
    )
}

@Composable
private fun EditMailAccountDialog(
    account: MailAccount,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (
        displayName: String,
        alias: String,
        imap: MailServerSettings,
        smtp: MailServerSettings?,
        newPassword: String?,
        setAsDefault: Boolean,
        onError: (String) -> Unit
    ) -> Unit
) {
    val tokens = LocalGlassTokens.current
    var useCustomAlias by remember { mutableStateOf(account.alias.isNotBlank()) }
    var alias by remember { mutableStateOf(account.alias) }
    var displayName by remember { mutableStateOf(account.displayName) }
    var newPassword by remember { mutableStateOf("") }
    var setAsDefault by remember { mutableStateOf(account.isDefault) }
    var imapForm by remember {
        mutableStateOf(
            ServerFormState(
                host = account.imap.host,
                port = account.imap.port.toString(),
                security = account.imap.security,
                hostEdited = true
            )
        )
    }
    var smtpForm by remember {
        mutableStateOf(
            ServerFormState(
                host = account.smtp?.host ?: "",
                port = (account.smtp?.port ?: 465).toString(),
                security = account.smtp?.security ?: MailSecurity.TLS,
                hostEdited = true
            )
        )
    }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .fillMaxWidth(0.93f)
            .glassConvexOverlay(24.dp),
        shape = ContinuousCornerShape(24.dp),
        containerColor = Color.Transparent,
        title = {
            Text(
                text = "编辑邮箱账号",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = tokens.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "登录邮箱：${account.address}",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = tokens.textSecondary
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousCornerShape(14.dp))
                        .background(tokens.subtleFill)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "界面展示邮箱 / 备注",
                        style = MaterialTheme.typography.labelLarge,
                        color = tokens.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppleSelectableChip(
                            label = "默认登录邮箱",
                            selected = !useCustomAlias,
                            onClick = { useCustomAlias = false; errorMsg = null }
                        )
                        AppleSelectableChip(
                            label = "自定义备注",
                            selected = useCustomAlias,
                            onClick = { useCustomAlias = true; errorMsg = null }
                        )
                    }
                    if (useCustomAlias) {
                        OutlinedTextField(
                            value = alias,
                            onValueChange = { alias = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("例如：工作邮箱 或 alias@foxmail.com") },
                            singleLine = true,
                            shape = ContinuousCornerShape(12.dp),
                            colors = appleOutlinedTextFieldColors()
                        )
                    }
                }

                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("发件人显示名（可选）") },
                    singleLine = true,
                    shape = ContinuousCornerShape(14.dp),
                    colors = appleOutlinedTextFieldColors()
                )

                if (account.provider == MailProviderKind.OUTLOOK) {
                    Text(
                        text = "Outlook 账号使用 Microsoft 账号授权登录，不使用密码。如需重新授权，请删除该账号后重新添加。",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousCornerShape(12.dp))
                            .background(tokens.subtleFill)
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                } else {
                    GlassPasswordField(
                        value = newPassword,
                        onValueChange = {
                            newPassword = it
                            errorMsg = null
                        },
                        label = "密码 / 授权码（留空则保持不变）",
                        shape = ContinuousCornerShape(14.dp)
                    )
                }

                ServerConfigSection(
                    title = "收件服务器（IMAP）",
                    protocol = "imap",
                    lockHost = true,
                    state = imapForm,
                    onChange = { imapForm = it }
                )

                ServerConfigSection(
                    title = "发件服务器（SMTP，可选）",
                    protocol = "smtp",
                    lockHost = false,
                    state = smtpForm,
                    onChange = { smtpForm = it }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousCornerShape(14.dp))
                        .background(tokens.subtleFill)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "设为默认发件邮箱",
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textPrimary
                    )
                    Switch(
                        checked = setAsDefault,
                        onCheckedChange = { setAsDefault = it }
                    )
                }

                errorMsg?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = GlassAccent.errorDeep,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousCornerShape(12.dp))
                            .background(GlassAccent.error.copy(alpha = 0.10f))
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }
        },
        confirmButton = {
            GlassDialogActionRow(
                actions = listOf(
                    GlassDialogAction(
                        label = "取消",
                        color = tokens.textSecondary,
                        enabled = !busy,
                        onClick = onDismiss
                    ),
                    GlassDialogAction(
                        label = if (busy) "正在保存…" else "保存更改",
                        color = GlassAccent.primary,
                        enabled = !busy,
                        onClick = {
                            if (useCustomAlias && alias.trim().isEmpty()) {
                                errorMsg = "请输入自定义展示邮箱或备注，或切换为「默认登录邮箱」。"
                                return@GlassDialogAction
                            }
                            val loginUser = account.imap.username.ifBlank { account.address }
                            val imapSettings = imapForm.toSettings(loginUser)
                            imapSettings.validateSecurity()?.let {
                                errorMsg = "收件服务器：$it"
                                return@GlassDialogAction
                            }
                            val smtpSettings = if (smtpForm.host.isNotBlank()) {
                                smtpForm.toSettings(account.smtp?.username?.ifBlank { loginUser } ?: loginUser).also { s ->
                                    s.validateSecurity()?.let {
                                        errorMsg = "发件服务器：$it"
                                        return@GlassDialogAction
                                    }
                                }
                            } else null

                            val pwdTrimmed = if (account.provider != MailProviderKind.GENERIC) {
                                newPassword.replace(Regex("\\s+"), "")
                            } else {
                                newPassword
                            }
                            errorMsg = null
                            onSubmit(
                                displayName.trim(),
                                if (useCustomAlias) alias.trim() else "",
                                imapSettings,
                                smtpSettings,
                                pwdTrimmed.ifEmpty { null },
                                setAsDefault
                            ) { msg -> errorMsg = msg }
                        }
                    )
                )
            )
        }
    )
}

@Composable
private fun ProviderGuideCard(
    provider: MailProviderKind,
    address: String,
    presetImap: String,
    presetSmtp: String,
    onOpenWebmail: (String) -> Unit
) {
    val tokens = LocalGlassTokens.current
    val webUrl = MailPresets.webmailUrl(provider, address)
    val (title, steps) = when (provider) {
        MailProviderKind.QQ -> "已自动预设 QQ 邮箱服务器（支持 @qq.com / @foxmail.com）" to listOf(
            "1. 登录网页版 QQ 邮箱 → 设置 → 账号",
            "2. 开启 IMAP/SMTP 服务并生成 16 位授权码（非 QQ 登录密码）",
            "3. 已预设 $presetImap 与 $presetSmtp（SSL/TLS）"
        )
        MailProviderKind.NETEASE -> "已自动预设网易邮箱服务器（支持 163 / 126 / yeah / VIP / 188）" to listOf(
            "1. 登录网页版网易邮箱 → 设置 → POP3/SMTP/IMAP",
            "2. 开启 IMAP/SMTP 服务并新增授权密码（非登录密码）",
            "3. 已自动匹配 $presetImap 与 $presetSmtp（SSL/TLS）"
        )
        MailProviderKind.MAIL139 -> "已自动预设中国移动 139 邮箱服务器" to listOf(
            "1. 登录网页版 139 邮箱 → 设置 → 常规设置 → 账户与安全 → 邮箱协议设置",
            "2. 开启 IMAP/SMTP 服务并复制短信验证后的授权码",
            "3. 已预设 $presetImap 与 $presetSmtp（SSL/TLS）"
        )
        MailProviderKind.OUTLOOK -> "Outlook 使用 Microsoft OAuth 登录（无需授权码）" to listOf(
            "1. 在 Azure 门户注册应用，把「应用程序(客户端) ID」填入 账号管理 → Outlook 客户端 ID",
            "2. 在应用「身份验证」添加平台「移动和桌面应用程序」，勾选回环地址 http://localhost",
            "3. 点击「使用 Microsoft 账号登录」，在浏览器登录后会自动返回 App",
            "4. 已预设 $presetImap 与 $presetSmtp（SSL / STARTTLS）",
            "5. 若收信失败，请在 Outlook 网页版「设置 → 邮件 → 同步电子邮件」中确认已开启 IMAP"
        )
        MailProviderKind.GENERIC -> "" to emptyList()
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousCornerShape(14.dp))
            .background(tokens.subtleFill)
            .border(0.6.dp, tokens.borderLo, ContinuousCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.textPrimary
        )
        steps.forEach { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )
        }
        if (webUrl.isNotBlank()) {
            Row(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .clip(CircleShape)
                    .background(GlassAccent.wash)
                    .clickable { onOpenWebmail(webUrl) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = if (provider == MailProviderKind.OUTLOOK) "打开 Outlook 网页版" else "打开网页版邮箱获取授权码",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = GlassAccent.primary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = GlassAccent.primary,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
    }
}

/**
 * Outlook 的 Microsoft OAuth 授权卡片。
 * 主流程走回环地址（http://localhost:随机端口）授权码回调，浏览器登录后自动返回 App；
 * 也保留设备代码流作为备用入口。
 */
@Composable
private fun OutlookOAuthCard(
    waiting: Boolean,
    device: OutlookDeviceCode?,
    authorizeUrl: String?,
    deviceCodeMode: Boolean,
    authorized: Boolean,
    error: String?,
    onStartLoopback: () -> Unit,
    onStartDeviceCode: () -> Unit,
    onCancel: () -> Unit,
    onCopyCode: (String) -> Unit,
    onOpenBrowser: (String) -> Unit
) {
    val tokens = LocalGlassTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousCornerShape(14.dp))
            .background(tokens.subtleFill)
            .border(0.6.dp, tokens.borderLo, ContinuousCornerShape(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Microsoft 账号授权（OAuth，无需密码）",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.textPrimary
        )
        when {
            authorized -> {
                Text(
                    text = "已获得 Microsoft 授权，点击下方「验证并添加」完成添加。",
                    style = MaterialTheme.typography.bodySmall,
                    color = GlassAccent.primaryDark
                )
            }
            waiting -> {
                val code = device?.userCode
                if (!deviceCodeMode) {
                    Text(
                        text = "已打开 Microsoft 登录页，请在浏览器中完成登录；完成后会自动返回 App。",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textSecondary
                    )
                    if (!authorizeUrl.isNullOrBlank()) {
                        ApplePillButton(
                            text = "重新打开浏览器",
                            leadingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                            style = AppleButtonStyle.Tinted,
                            horizontalPadding = 12.dp,
                            verticalPadding = 8.dp,
                            onClick = { onOpenBrowser(authorizeUrl) }
                        )
                    }
                } else {
                    if (code != null) {
                        Text(
                            text = "在浏览器打开 ${device.verificationUri}，输入以下设备代码：",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = code,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 2.sp
                                ),
                                color = GlassAccent.primaryDark
                            )
                            ApplePillButton(
                                text = "复制代码",
                                style = AppleButtonStyle.Glass,
                                horizontalPadding = 10.dp,
                                verticalPadding = 6.dp,
                                onClick = { onCopyCode(code) }
                            )
                        }
                        ApplePillButton(
                            text = "打开浏览器登录",
                            leadingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                            style = AppleButtonStyle.Tinted,
                            horizontalPadding = 12.dp,
                            verticalPadding = 8.dp,
                            onClick = { onOpenBrowser(device.verificationUri) }
                        )
                    } else {
                        Text(
                            text = "正在向 Microsoft 申请设备代码…",
                            style = MaterialTheme.typography.bodySmall,
                            color = tokens.textSecondary
                        )
                    }
                }
                Text(
                    text = "正在等待你在浏览器完成登录，授权成功后会自动继续。",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
                ApplePillButton(
                    text = "取消登录",
                    style = AppleButtonStyle.Glass,
                    horizontalPadding = 12.dp,
                    verticalPadding = 8.dp,
                    onClick = onCancel
                )
            }
            else -> {
                Text(
                    text = "Outlook 已停用密码登录，需要授权 Microsoft 账号。请先在「账号管理 → Outlook 客户端 ID」填写 Azure 应用的 client_id，并在 Azure 应用「身份验证」中登记回环地址 http://localhost。",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
                ApplePillButton(
                    text = "使用 Microsoft 账号登录",
                    leadingIcon = Icons.AutoMirrored.Filled.OpenInNew,
                    style = AppleButtonStyle.Tinted,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onStartLoopback
                )
                Text(
                    text = "如浏览器没有自动打开，可点上方按钮重试；也可改用设备代码登录（需在 Azure 应用「身份验证」中允许公共客户端流）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
                ApplePillButton(
                    text = "改用设备代码登录",
                    style = AppleButtonStyle.Glass,
                    horizontalPadding = 12.dp,
                    verticalPadding = 8.dp,
                    onClick = onStartDeviceCode
                )
            }
        }
        error?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = GlassAccent.errorDeep,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ContinuousCornerShape(12.dp))
                    .background(GlassAccent.error.copy(alpha = 0.10f))
                    .padding(horizontal = 12.dp, vertical = 9.dp)
            )
        }
    }
}

private fun copyText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "已复制：$text", Toast.LENGTH_SHORT).show()
}

@Composable
private fun ServerConfigSection(
    title: String,
    protocol: String,
    lockHost: Boolean,
    state: ServerFormState,
    onChange: (ServerFormState) -> Unit
) {
    val tokens = LocalGlassTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousCornerShape(14.dp))
            .background(tokens.subtleFill)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.textPrimary
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = state.host,
                onValueChange = { onChange(state.copy(host = it, hostEdited = true)) },
                enabled = !lockHost,
                modifier = Modifier.weight(1.7f),
                label = { Text("服务器地址") },
                placeholder = { Text("$protocol.example.com") },
                singleLine = true,
                shape = ContinuousCornerShape(12.dp),
                colors = appleOutlinedTextFieldColors()
            )
            OutlinedTextField(
                value = state.port,
                onValueChange = { v -> onChange(state.copy(port = v.filter { it.isDigit() }.take(5))) },
                modifier = Modifier.weight(0.9f),
                label = { Text("端口") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = ContinuousCornerShape(12.dp),
                colors = appleOutlinedTextFieldColors()
            )
        }
        AppleDropdownSelector(
            label = "加密方式",
            options = MailSecurity.entries.map { it to it.label },
            selected = state.security,
            onSelected = { nextSec ->
                val defaultOldPort = MailPresets.defaultPort(protocol, state.security).toString()
                val nextPort = if (state.port == defaultOldPort || state.port.isBlank()) {
                    MailPresets.defaultPort(protocol, nextSec).toString()
                } else {
                    state.port
                }
                onChange(state.copy(security = nextSec, port = nextPort))
            }
        )
    }
}

@Composable
private fun OutlookClientIdDialog(
    initialValue: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val tokens = LocalGlassTokens.current
    var input by remember { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.glassConvexOverlay(20.dp),
        shape = ContinuousCornerShape(20.dp),
        containerColor = tokens.elevatedColor,
        title = {
            Text(
                text = "Outlook 客户端 ID",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = tokens.textPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "在 Azure 门户「应用注册」中创建应用后，复制「应用程序(客户端) ID」填到这里；并在应用的「身份验证 → 移动和桌面应用程序」中登记回环地址 http://localhost。",
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.textSecondary
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.trim() },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("client_id") },
                    placeholder = { Text("例如 00000000-0000-0000-0000-000000000000") },
                    singleLine = true,
                    shape = ContinuousCornerShape(14.dp),
                    colors = appleOutlinedTextFieldColors()
                )
            }
        },
        confirmButton = {
            GlassDialogActionRow(
                actions = listOf(
                    GlassDialogAction(
                        label = "取消",
                        color = tokens.textSecondary,
                        onClick = onDismiss
                    ),
                    GlassDialogAction(
                        label = "保存",
                        color = GlassAccent.primary,
                        enabled = input.isNotBlank(),
                        onClick = { onSave(input) }
                    )
                )
            )
        }
    )
}
