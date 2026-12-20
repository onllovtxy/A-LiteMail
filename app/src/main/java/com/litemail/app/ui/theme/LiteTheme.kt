package com.litemail.app.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class LiteTokens(
    val backgroundColor: Color = Color(0xFFF4F5F7),
    val surfaceColor: Color = Color(0xFFFFFFFF),
    val elevatedColor: Color = Color(0xFFFFFFFF),
    val subtleSurface: Color = Color(0x0F767680),
    val borderHi: Color = Color(0xFFFFFFFF),
    val borderLo: Color = Color(0x1F3C3C43),
    val lineColor: Color = Color(0x183C3C43),
    val textPrimary: Color = Color(0xFF18181B),
    val textSecondary: Color = Color(0xFF52525B),
    val textTertiary: Color = Color(0xFF8E8E93),
    val primary: Color = Color(0xFF2563EB),
    val primaryDark: Color = Color(0xFF1D4ED8),
    val primaryWash: Color = Color(0x142563EB),
    val primaryWashStrong: Color = Color(0x222563EB),
)

val LiteTokens.surfaceFill: Color get() = surfaceColor
val LiteTokens.subtleFill: Color get() = subtleSurface
val LiteTokens.separator: Color get() = lineColor
val LiteTokens.wash: Color get() = primaryWash
val LiteTokens.washStrong: Color get() = primaryWashStrong

val LocalGlassTokens = staticCompositionLocalOf { LiteTokens() }

object GlassAccent {
    val primary: Color = Color(0xFF2563EB)
    val primaryBright: Color = Color(0xFF3B82F6)
    val primaryDark: Color = Color(0xFF1D4ED8)
    val wash: Color = Color(0x142563EB)
    val washStrong: Color = Color(0x222563EB)
    val edge: Color = Color(0x242563EB)
    val stroke: Color = Color(0x382563EB)
    val success: Color = Color(0xFF34C759)
    val successDeep: Color = Color(0xFF248A3D)
    val warning: Color = Color(0xFFFF9500)
    val error: Color = Color(0xFFFF3B30)
    val errorDeep: Color = Color(0xFFD70015)
}

fun ContinuousCornerShape(radius: Dp): Shape = RoundedCornerShape(radius)

@Composable
fun Modifier.glassCard(cornerRadius: Dp = 18.dp): Modifier {
    val tokens = LocalGlassTokens.current
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .background(tokens.surfaceColor, shape)
        .border(0.75.dp, tokens.borderLo, shape)
}

@Composable
fun Modifier.glassConvexOverlay(cornerRadius: Dp = 20.dp): Modifier {
    val tokens = LocalGlassTokens.current
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .shadow(elevation = 10.dp, shape = shape, clip = false)
        .clip(shape)
        .background(tokens.elevatedColor, shape)
        .border(0.75.dp, tokens.borderLo, shape)
}

@Composable
fun Modifier.glassConcave(cornerRadius: Dp = 16.dp): Modifier {
    val tokens = LocalGlassTokens.current
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .background(tokens.subtleSurface, shape)
        .border(0.5.dp, tokens.borderLo, shape)
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color.White,
    background = Color(0xFFF4F5F7),
    onBackground = Color(0xFF18181B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF18181B),
    surfaceVariant = Color(0xFFECEDF1),
    onSurfaceVariant = Color(0xFF52525B),
    error = Color(0xFFFF3B30),
    onError = Color.White
)

@Composable
fun LiteMailTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGlassTokens provides LiteTokens()) {
        MaterialTheme(
            colorScheme = LightColors,
            content = content
        )
    }
}
