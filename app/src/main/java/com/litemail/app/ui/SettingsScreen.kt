package com.litemail.app.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.litemail.app.BuildConfig
import com.litemail.app.R
import com.litemail.app.data.AppUpdater
import com.litemail.app.data.UpdateDownloadState
import com.litemail.app.data.UpdateInfo
import com.litemail.app.mail.MailViewModel
import com.litemail.app.mail.OutlookOAuthSettings
import com.litemail.app.ui.components.AppleButtonStyle
import com.litemail.app.ui.components.AppleGlassTopBar
import com.litemail.app.ui.components.AppleGroupedDivider
import com.litemail.app.ui.components.ApplePillButton
import com.litemail.app.ui.components.GlassDialogAction
import com.litemail.app.ui.components.GlassDialogActionRow
import com.litemail.app.ui.components.appleOutlinedTextFieldColors
import com.litemail.app.ui.components.noRipplePressable
import com.litemail.app.ui.theme.ContinuousCornerShape
import com.litemail.app.ui.theme.GlassAccent
import com.litemail.app.ui.theme.LocalGlassTokens
import com.litemail.app.ui.theme.glassCard
import com.litemail.app.ui.theme.glassConvexOverlay
import com.litemail.app.ui.theme.subtleFill
import com.litemail.app.ui.theme.wash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val CONTACT_EMAIL = "xiaoqi20119@foxmail.com"
internal const val PROJECT_URL = "https://github.com/onllovtxy/A-LiteMail"

@Composable
fun SettingsScreen(
    mailVm: MailViewModel,
    onBack: () -> Unit,
    onOpenAccounts: () -> Unit
) {
    val state by mailVm.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showOutlookClientIdDialog by remember { mutableStateOf(false) }
    var outlookClientId by remember { mutableStateOf(OutlookOAuthSettings.clientId(context)) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateStatusTick by remember { mutableIntStateOf(0) }
    var pendingUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    val downloadState by AppUpdater.downloadState.collectAsState()
    val isCheckingUpdate = updateStatus == "检查中"

    LaunchedEffect(updateStatusTick) {
        if (updateStatusTick == 0) return@LaunchedEffect
        delay(5_000)
        updateStatus = null
    }

    val checkForUpdate: () -> Unit = {
        if (!isCheckingUpdate) {
            updateStatus = "检查中"
            updateStatusTick += 1
            scope.launch {
                val info = withContext(Dispatchers.IO) {
                    runCatching { AppUpdater.fetchLatestRelease() }.getOrNull()
                }
                when {
                    info == null -> {
                        updateStatus = null
                        Toast.makeText(context, "检查更新失败，请稍后重试", Toast.LENGTH_SHORT).show()
                    }
                    AppUpdater.isNewerVersion(info.versionName, BuildConfig.VERSION_NAME) -> {
                        AppUpdater.resetDownloadState()
                        pendingUpdate = info
                        updateStatus = "发现新版本"
                        updateStatusTick += 1
                    }
                    else -> {
                        AppUpdater.resetDownloadState()
                        pendingUpdate = null
                        updateStatus = "已是最新"
                        updateStatusTick += 1
                    }
                }
            }
        }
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
                title = "设置",
                onBack = onBack
            )

            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .fillMaxWidth()
                    .glassCard(18.dp)
            ) {
                SettingsRow(
                    icon = Icons.Default.Email,
                    title = "邮箱账号",
                    value = "${state.accounts.size} 个",
                    onClick = onOpenAccounts
                )
                AppleGroupedDivider(startInset = 50.dp)
                SettingsRow(
                    icon = Icons.Default.Key,
                    title = "Outlook 客户端 ID",
                    value = if (outlookClientId.isBlank()) "未配置" else "已配置",
                    onClick = { showOutlookClientIdDialog = true }
                )
            }

            Spacer(Modifier.height(18.dp))

            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .glassCard(18.dp)
            ) {
                SettingsRow(
                    icon = Icons.Default.Info,
                    title = "关于 LiteMail",
                    value = "v${BuildConfig.VERSION_NAME}",
                    showDot = pendingUpdate != null &&
                        downloadState !is UpdateDownloadState.Downloaded,
                    onClick = { showAboutDialog = true }
                )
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
                Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showAboutDialog) {
        AboutAppDialog(
            versionName = BuildConfig.VERSION_NAME,
            onOpenRepo = { openExternalUrl(context, PROJECT_URL) },
            onSendEmail = { openEmailClient(context, CONTACT_EMAIL) },
            updateStatus = updateStatus,
            pendingUpdate = pendingUpdate,
            downloadState = downloadState,
            onCheckUpdate = checkForUpdate,
            onDownloadUpdate = { info -> AppUpdater.download(context, info) },
            onInstallUpdate = { AppUpdater.installDownloaded(context) },
            onDismiss = { showAboutDialog = false }
        )
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    value: String,
    showDot: Boolean = false,
    onClick: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = GlassAccent.primary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = tokens.textPrimary,
            modifier = Modifier.weight(1f)
        )
        if (showDot) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(GlassAccent.error, CircleShape)
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = tokens.textSecondary
        )
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = tokens.textTertiary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun AboutAppDialog(
    versionName: String,
    onOpenRepo: () -> Unit,
    onSendEmail: () -> Unit,
    updateStatus: String?,
    pendingUpdate: UpdateInfo?,
    downloadState: UpdateDownloadState,
    onCheckUpdate: () -> Unit,
    onDownloadUpdate: (UpdateInfo) -> Unit,
    onInstallUpdate: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    val checkingUpdate = updateStatus == "检查中"
    val isDownloading = downloadState is UpdateDownloadState.Downloading
    val isDownloaded = downloadState is UpdateDownloadState.Downloaded

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.glassConvexOverlay(24.dp),
        shape = ContinuousCornerShape(24.dp),
        containerColor = Color.Transparent,
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(ContinuousCornerShape(18.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher),
                        contentDescription = null,
                        modifier = Modifier.size(64.dp)
                    )
                }
                Text(
                    text = "LiteMail",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = tokens.textPrimary
                )
                Box(
                    modifier = Modifier
                        .background(GlassAccent.wash, ContinuousCornerShape(999.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "v$versionName",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = GlassAccent.primaryDark
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousCornerShape(18.dp))
                        .background(tokens.subtleFill)
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(ContinuousCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            tint = GlassAccent.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        if (pendingUpdate != null && !isDownloaded) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .background(GlassAccent.error, CircleShape)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "应用更新",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = tokens.textPrimary
                        )
                        when {
                            checkingUpdate -> UpdateStatusChip(
                                "检查中", tokens.textSecondary, tokens.subtleFill
                            )
                            updateStatus == "发现新版本" && isDownloaded -> UpdateStatusChip(
                                "已下载", GlassAccent.successDeep, GlassAccent.success.copy(alpha = 0.14f)
                            )
                            updateStatus == "发现新版本" -> UpdateStatusChip(
                                "发现新版本", GlassAccent.errorDeep, GlassAccent.error.copy(alpha = 0.12f)
                            )
                            updateStatus == "已是最新" -> UpdateStatusChip(
                                "已是最新", GlassAccent.successDeep, GlassAccent.success.copy(alpha = 0.14f)
                            )
                            else -> Unit
                        }
                    }
                    ApplePillButton(
                        text = "检查",
                        style = AppleButtonStyle.Glass,
                        enabled = !checkingUpdate && !isDownloading,
                        horizontalPadding = 12.dp,
                        verticalPadding = 7.dp,
                        onClick = onCheckUpdate,
                    )
                }

                pendingUpdate?.let { update ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousCornerShape(18.dp))
                            .background(Color.White.copy(alpha = 0.72f))
                            .padding(13.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "v${update.versionName}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = tokens.textPrimary
                        )
                        val notes = update.notes
                            .replace("## ", "")
                            .replace("- ", "· ")
                            .trim()
                        if (notes.isNotBlank()) {
                            Text(
                                text = notes,
                                style = MaterialTheme.typography.bodyMedium,
                                color = tokens.textSecondary,
                                modifier = Modifier
                                    .heightIn(max = 140.dp)
                                    .verticalScroll(rememberScrollState())
                            )
                        }
                        when (val state = downloadState) {
                            is UpdateDownloadState.Downloading -> {
                                LinearProgressIndicator(
                                    progress = { if (state.progress >= 0f) state.progress else 0f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape),
                                    color = GlassAccent.primary,
                                    trackColor = tokens.subtleFill,
                                )
                                if (state.progress >= 0f) {
                                    Text(
                                        text = "${(state.progress * 100).toInt()}%",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = tokens.textSecondary,
                                        modifier = Modifier.align(Alignment.End)
                                    )
                                }
                            }
                            is UpdateDownloadState.Failed -> {
                                Text(
                                    text = state.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = GlassAccent.error
                                )
                            }
                            else -> Unit
                        }
                        GlassDialogActionRow(
                            actions = buildList {
                                add(
                                    GlassDialogAction(
                                        label = "稍后",
                                        color = tokens.textSecondary,
                                        onClick = onDismiss
                                    )
                                )
                                when (downloadState) {
                                    is UpdateDownloadState.Downloaded -> add(
                                        GlassDialogAction(
                                            label = "安装更新",
                                            color = GlassAccent.primary,
                                            onClick = onInstallUpdate
                                        )
                                    )
                                    is UpdateDownloadState.Downloading -> add(
                                        GlassDialogAction(
                                            label = "下载中",
                                            color = tokens.textTertiary,
                                            enabled = false,
                                            onClick = {}
                                        )
                                    )
                                    is UpdateDownloadState.Failed -> add(
                                        GlassDialogAction(
                                            label = "重试",
                                            color = GlassAccent.primary,
                                            onClick = { onDownloadUpdate(update) }
                                        )
                                    )
                                    else -> add(
                                        GlassDialogAction(
                                            label = "立即更新",
                                            color = GlassAccent.primary,
                                            onClick = { onDownloadUpdate(update) }
                                        )
                                    )
                                }
                            }
                        )
                    }
                }

                AboutLinkRow(
                    icon = Icons.Default.Code,
                    title = "项目地址",
                    onClick = onOpenRepo
                )
                AboutLinkRow(
                    icon = Icons.Default.Email,
                    title = "联系作者",
                    onClick = onSendEmail
                )
            }
        },
        confirmButton = {
            GlassDialogActionRow(
                actions = listOf(
                    GlassDialogAction(label = "完成", color = GlassAccent.primary, onClick = onDismiss)
                )
            )
        }
    )
}

@Composable
private fun UpdateStatusChip(text: String, textColor: Color, backgroundColor: Color) {
    Box(
        modifier = Modifier
            .background(backgroundColor, ContinuousCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = textColor
        )
    }
}

@Composable
private fun AboutLinkRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .noRipplePressable(pressedScale = 0.98f, onClick = onClick)
            .clip(ContinuousCornerShape(14.dp))
            .background(tokens.subtleFill)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(ContinuousCornerShape(10.dp))
                .background(Color.White.copy(alpha = 0.78f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = GlassAccent.primary,
                modifier = Modifier.size(17.dp)
            )
        }
        Spacer(Modifier.width(11.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = tokens.textPrimary,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = tokens.textTertiary,
            modifier = Modifier.size(18.dp)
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
            OutlinedTextField(
                value = input,
                onValueChange = { input = it.trim() },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("客户端 ID") },
                placeholder = { Text("00000000-0000-0000-0000-000000000000") },
                singleLine = true,
                shape = ContinuousCornerShape(14.dp),
                colors = appleOutlinedTextFieldColors()
            )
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

private fun openExternalUrl(context: android.content.Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        Toast.makeText(context, "无法打开链接", Toast.LENGTH_SHORT).show()
    }
}

private fun openEmailClient(context: android.content.Context, email: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$email"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.onFailure {
        Toast.makeText(context, "无法打开邮件应用", Toast.LENGTH_SHORT).show()
    }
}
