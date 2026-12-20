package com.litemail.app.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.litemail.app.mail.MailViewModel
import com.litemail.app.mail.OutlookOAuthSettings
import com.litemail.app.ui.components.AppleGlassTopBar
import com.litemail.app.ui.components.AppleGroupedDivider
import com.litemail.app.ui.components.GlassDialogAction
import com.litemail.app.ui.components.GlassDialogActionRow
import com.litemail.app.ui.components.appleOutlinedTextFieldColors
import com.litemail.app.ui.theme.ContinuousCornerShape
import com.litemail.app.ui.theme.GlassAccent
import com.litemail.app.ui.theme.LocalGlassTokens
import com.litemail.app.ui.theme.glassCard
import com.litemail.app.ui.theme.glassConvexOverlay

@Composable
fun SettingsScreen(
    mailVm: MailViewModel,
    onBack: () -> Unit,
    onOpenAccounts: () -> Unit
) {
    val state by mailVm.state.collectAsState()
    val context = LocalContext.current

    var showOutlookClientIdDialog by remember { mutableStateOf(false) }
    var outlookClientId by remember { mutableStateOf(OutlookOAuthSettings.clientId(context)) }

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
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    value: String,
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
