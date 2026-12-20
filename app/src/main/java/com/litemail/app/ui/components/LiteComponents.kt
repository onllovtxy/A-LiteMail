package com.litemail.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.litemail.app.ui.theme.ContinuousCornerShape
import com.litemail.app.ui.theme.GlassAccent
import com.litemail.app.ui.theme.LocalGlassTokens
import com.litemail.app.ui.theme.glassConcave
import com.litemail.app.ui.theme.glassConvexOverlay
import com.litemail.app.ui.theme.separator
import com.litemail.app.ui.theme.subtleFill

fun Modifier.noRipplePressable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = tween(90),
        label = "pressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.noRippleCombinedPressable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = tween(90),
        label = "combinedPressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onLongClick = onLongClick,
            onClick = onClick
        )
}

@Composable
fun AppleGlassTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "返回",
                tint = tokens.textPrimary
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = tokens.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
        )
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
fun AppleGroupedDivider(
    startInset: Dp = 16.dp,
    endInset: Dp = 0.dp,
) {
    val tokens = LocalGlassTokens.current
    HorizontalDivider(
        modifier = Modifier.padding(start = startInset, end = endInset),
        thickness = 0.5.dp,
        color = tokens.separator,
    )
}

enum class AppleButtonStyle {
    Primary,
    Tinted,
    Neutral,
    Secondary,
    Glass,
    Danger,
}

@Composable
fun ApplePillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: AppleButtonStyle = AppleButtonStyle.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    horizontalPadding: Dp = 20.dp,
    verticalPadding: Dp = 12.dp,
) {
    val tokens = LocalGlassTokens.current
    val bgColor = when (style) {
        AppleButtonStyle.Primary -> GlassAccent.primary
        AppleButtonStyle.Tinted -> GlassAccent.washStrong
        AppleButtonStyle.Neutral, AppleButtonStyle.Secondary -> tokens.subtleFill
        AppleButtonStyle.Glass -> tokens.surfaceColor
        AppleButtonStyle.Danger -> GlassAccent.error.copy(alpha = 0.12f)
    }
    val fgColor = when (style) {
        AppleButtonStyle.Primary -> Color.White
        AppleButtonStyle.Tinted -> GlassAccent.primaryDark
        AppleButtonStyle.Neutral, AppleButtonStyle.Secondary -> tokens.textPrimary
        AppleButtonStyle.Glass -> tokens.textPrimary
        AppleButtonStyle.Danger -> GlassAccent.errorDeep
    }
    val effectiveAlpha = if (enabled && !loading) 1f else 0.5f

    Row(
        modifier = modifier
            .graphicsLayer { alpha = effectiveAlpha }
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .then(
                if (style == AppleButtonStyle.Glass) {
                    Modifier.border(0.75.dp, tokens.borderLo, CircleShape)
                } else {
                    Modifier
                }
            )
            .clickable(enabled = enabled && !loading, onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = fgColor
            )
            Spacer(Modifier.width(8.dp))
        } else if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            color = fgColor,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AppleSelectableChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalGlassTokens.current
    val bgColor by animateColorAsState(
        targetValue = if (selected) GlassAccent.washStrong else tokens.subtleFill,
        animationSpec = tween(140),
        label = "chipBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) GlassAccent.primaryDark else tokens.textSecondary,
        animationSpec = tween(140),
        label = "chipText"
    )
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bgColor, CircleShape)
            .then(
                if (selected) Modifier.border(0.75.dp, GlassAccent.stroke, CircleShape) else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = textColor,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            maxLines = 1
        )
    }
}

@Composable
fun <T> AppleDropdownSelector(
    label: String,
    options: List<Pair<T, String>>,
    selected: T?,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "请选择",
    enabled: Boolean = true,
) {
    val tokens = LocalGlassTokens.current
    val density = LocalDensity.current
    var expanded by remember { mutableStateOf(false) }
    var anchorWidthPx by remember { mutableIntStateOf(0) }
    var anchorHeightPx by remember { mutableIntStateOf(0) }
    val selectedLabel = options.firstOrNull { it.first == selected }?.second
    val arrowRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(140),
        label = "dropdownArrow"
    )

    Column(modifier = modifier.fillMaxWidth()) {
        if (label.isNotBlank()) {
            Text(
                text = label,
                color = tokens.textSecondary,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            )
            Spacer(Modifier.height(6.dp))
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .noRipplePressable(enabled = enabled, pressedScale = 0.985f) { expanded = true }
                    .glassConcave(14.dp)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
                    .onGloballyPositioned {
                        anchorWidthPx = it.size.width
                        anchorHeightPx = it.size.height
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = selectedLabel ?: placeholder,
                    color = if (selectedLabel != null) tokens.textPrimary else tokens.textTertiary,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (selectedLabel != null) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = tokens.textSecondary,
                    modifier = Modifier
                        .size(20.dp)
                        .rotate(arrowRotation)
                )
            }

            if (expanded) {
                Popup(
                    alignment = Alignment.TopStart,
                    offset = IntOffset(0, anchorHeightPx + with(density) { 4.dp.roundToPx() }),
                    onDismissRequest = { expanded = false },
                    properties = PopupProperties(focusable = true)
                ) {
                    Column(
                        modifier = Modifier
                            .width(with(density) { anchorWidthPx.toDp() })
                            .heightIn(max = 320.dp)
                            .glassConvexOverlay(16.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp)
                    ) {
                        options.forEach { (value, text) ->
                            val active = value == selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 46.dp)
                                    .clickable {
                                        onSelected(value)
                                        expanded = false
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = text,
                                    color = if (active) GlassAccent.primaryDark else tokens.textPrimary,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (active) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = GlassAccent.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AppleSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "搜索",
    focusRequester: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(tokens.subtleFill, CircleShape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = tokens.textTertiary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    color = tokens.textTertiary,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = tokens.textPrimary),
                cursorBrush = SolidColor(GlassAccent.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            )
        }
        if (value.isNotEmpty()) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "清除",
                tint = tokens.textTertiary,
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onValueChange("") }
            )
        }
    }
}

@Composable
fun appleOutlinedTextFieldColors(
    borderless: Boolean = false,
): TextFieldColors {
    val tokens = LocalGlassTokens.current
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = tokens.textPrimary,
        unfocusedTextColor = tokens.textPrimary,
        focusedBorderColor = if (borderless) Color.Transparent else GlassAccent.primary.copy(alpha = 0.72f),
        unfocusedBorderColor = if (borderless) Color.Transparent else tokens.borderLo,
        focusedContainerColor = if (borderless) Color.Transparent else Color(0x0A767680),
        unfocusedContainerColor = if (borderless) Color.Transparent else Color(0x0A767680),
        focusedLabelColor = GlassAccent.primary,
        unfocusedLabelColor = tokens.textSecondary,
        cursorColor = GlassAccent.primary
    )
}

data class GlassDialogAction(
    val label: String,
    val color: Color? = null,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

@Composable
fun GlassDialogActionRow(
    actions: List<GlassDialogAction>,
    modifier: Modifier = Modifier
) {
    val tokens = LocalGlassTokens.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically
    ) {
        actions.forEach { action ->
            TextButton(
                onClick = action.onClick,
                enabled = action.enabled
            ) {
                Text(
                    text = action.label,
                    color = (action.color ?: GlassAccent.primary).let {
                        if (action.enabled) it else tokens.textTertiary
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun ErrorGlassDialog(
    message: String,
    onDismiss: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    AlertDialog(
        modifier = Modifier.glassConvexOverlay(20.dp),
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(20.dp),
        containerColor = tokens.elevatedColor,
        title = {
            Text(
                text = "提示",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = tokens.textPrimary
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary
            )
        },
        confirmButton = {
            GlassDialogActionRow(
                actions = listOf(
                    GlassDialogAction(label = "知道了", color = GlassAccent.primary, onClick = onDismiss)
                )
            )
        }
    )
}

@Composable
fun ConfirmDeleteDialog(
    title: String = "确认删除",
    message: String,
    confirmText: String = "确认删除",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val tokens = LocalGlassTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.glassConvexOverlay(20.dp),
        shape = RoundedCornerShape(20.dp),
        containerColor = tokens.elevatedColor,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = tokens.textPrimary
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.textSecondary
            )
        },
        confirmButton = {
            GlassDialogActionRow(
                actions = listOf(
                    GlassDialogAction(label = "取消", color = tokens.textSecondary, onClick = onDismiss),
                    GlassDialogAction(label = confirmText, color = GlassAccent.errorDeep, onClick = onConfirm)
                )
            )
        }
    )
}

@Composable
fun CustomSnackbar(message: String) {
    val tokens = LocalGlassTokens.current
    val isError = message.contains("失败") || message.contains("错误") || message.contains("无")
    Surface(
        shape = CircleShape,
        color = if (isError) Color(0xFFFFF1F0) else tokens.elevatedColor,
        shadowElevation = 6.dp
    ) {
        Text(
            text = message,
            color = if (isError) GlassAccent.errorDeep else tokens.textPrimary,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
}

@Composable
fun GlassPasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
    shape: Shape = ContinuousCornerShape(14.dp),
    defaultColors: Boolean = false
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        label = { Text(label) },
        leadingIcon = leadingIcon,
        trailingIcon = {
            val tokens = LocalGlassTokens.current
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    imageVector = if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    contentDescription = if (visible) "隐藏密码" else "显示密码",
                    tint = tokens.textSecondary
                )
            }
        },
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        singleLine = true,
        isError = isError,
        supportingText = supportingText,
        shape = shape,
        colors = appleOutlinedTextFieldColors(borderless = defaultColors)
    )
}
