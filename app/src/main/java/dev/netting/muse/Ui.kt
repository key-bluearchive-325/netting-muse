package dev.netting.muse

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Liquid Glass × Material 3.
 *
 * From the Liquid Glass references (liquidglassdesign.com/prompts):
 * frosted translucent panels, glossy specular edges, vibrant gradients,
 * large rounded corners, layered depth over a colourful backdrop, and a
 * floating pill tab bar. Material 3 supplies the colour roles, typography,
 * shapes and components (segmented buttons, buttons, sheets, search field).
 */
/** Selectable glass themes. Monochrome is the default. */
enum class ThemeKind(val label: String) {
    MONOCHROME("モノクロ"),
    PASTEL_PINK("パステルピンク"),
    OCEAN("オーシャン"),
    SUNSET("サンセット"),
    MINT("ミント"),
    LAVENDER("ラベンダー"),
    LIQUID_GREEN("リキッドグリーン"),
    RED_BLUE("レッドブルー"),
}

object Glass {
    var theme by mutableStateOf(ThemeKind.MONOCHROME)

    /** Gradients are off by default; flat colours until enabled in settings. */
    var gradientsEnabled by mutableStateOf(false)

    /** Accessibility: fall back to fully opaque surfaces, no glass. */
    var reduceEffects by mutableStateOf(false)

    // Accent palette per theme: (Cyan, Blue, Violet, Pink, Mint, Amber)
    private val palette: List<Color>
        get() = when (theme) {
            ThemeKind.MONOCHROME -> listOf(
                Color(0xFFD9D9D9), Color(0xFF9E9E9E), Color(0xFF757575),
                Color(0xFFBDBDBD), Color(0xFFE0E0E0), Color(0xFF8A8A8A),
            )
            ThemeKind.PASTEL_PINK -> listOf(
                Color(0xFFFFB7D5), Color(0xFFC9B8FF), Color(0xFFF28BB4),
                Color(0xFFFF8FAB), Color(0xFFB8EAD9), Color(0xFFFFD6A5),
            )
            ThemeKind.OCEAN -> listOf(
                Color(0xFF38E1FF), Color(0xFF3D7BFF), Color(0xFF2EC4B6),
                Color(0xFF4CC9F0), Color(0xFF3DFFC0), Color(0xFF90E0EF),
            )
            ThemeKind.SUNSET -> listOf(
                Color(0xFFFFC24D), Color(0xFFFF7B54), Color(0xFF9D4EDD),
                Color(0xFFFF6EC7), Color(0xFFFFD6A5), Color(0xFFFF9E00),
            )
            ThemeKind.MINT -> listOf(
                Color(0xFF3DFFC0), Color(0xFF2EC4B6), Color(0xFF57CC99),
                Color(0xFF80ED99), Color(0xFFC7F9CC), Color(0xFF38A3A5),
            )
            ThemeKind.LAVENDER -> listOf(
                Color(0xFFC9B8FF), Color(0xFF9D8CFF), Color(0xFF7C6CFF),
                Color(0xFFE0AAFF), Color(0xFFB8EAD9), Color(0xFFFFC8DD),
            )
            // Liquid glass over a serene landscape: vibrant green and blue.
            ThemeKind.LIQUID_GREEN -> listOf(
                Color(0xFF2EE6A8), Color(0xFF22B8F0), Color(0xFF1E9E6A),
                Color(0xFF7BE495), Color(0xFFB8F7D4), Color(0xFF38E1FF),
            )
            // Frosted glassmorphism in vibrant reds and blues.
            ThemeKind.RED_BLUE -> listOf(
                Color(0xFF4CC9F0), Color(0xFF4361EE), Color(0xFFEF476F),
                Color(0xFFFF5D73), Color(0xFF90E0EF), Color(0xFFFFC24D),
            )
        }

    val Cyan: Color get() = palette[0]
    val Blue: Color get() = palette[1]
    val Violet: Color get() = palette[2]
    val Pink: Color get() = palette[3]
    val Mint: Color get() = palette[4]
    val Amber: Color get() = palette[5]
    val Down: Color get() = Cyan
    val Up: Color get() = Violet
    val Wifi: Color get() = Cyan
    val Mobile: Color get() = Violet

    /** Material primary colour matching the theme. */
    val primary: Color
        get() = when (theme) {
            ThemeKind.MONOCHROME -> Color(0xFF424242)
            ThemeKind.PASTEL_PINK -> Color(0xFFE85D8A)
            ThemeKind.OCEAN -> Color(0xFF0077B6)
            ThemeKind.SUNSET -> Color(0xFFE85D3D)
            ThemeKind.MINT -> Color(0xFF1B9E77)
            ThemeKind.LAVENDER -> Color(0xFF7C6CFF)
            ThemeKind.LIQUID_GREEN -> Color(0xFF0E9E6E)
            ThemeKind.RED_BLUE -> Color(0xFF4361EE)
        }
}

/** Gradient brush, or a flat colour when gradients are disabled. */
fun glassBrush(colors: List<Color>): Brush =
    if (Glass.gradientsEnabled) Brush.horizontalGradient(colors)
    else Brush.horizontalGradient(listOf(colors.first(), colors.first()))

fun glassBrushV(colors: List<Color>): Brush =
    if (Glass.gradientsEnabled) Brush.verticalGradient(colors)
    else Brush.verticalGradient(listOf(colors.first(), colors.first()))

@Composable
fun LiquidBackground(modifier: Modifier = Modifier) {
    val dark = isSystemInDarkTheme()
    val baseColors: List<Color> = when (Glass.theme) {
        ThemeKind.MONOCHROME -> if (dark) {
            listOf(Color(0xFF0A0A0A), Color(0xFF161616), Color(0xFF1F1F1F))
        } else {
            listOf(Color(0xFFFAFAFA), Color(0xFFF0F0F0), Color(0xFFE6E6E6))
        }
        ThemeKind.PASTEL_PINK -> if (dark) {
            listOf(Color(0xFF241019), Color(0xFF33182A), Color(0xFF241430))
        } else {
            listOf(Color(0xFFFFF5F8), Color(0xFFFFE4EF), Color(0xFFF3E8FF))
        }
        ThemeKind.OCEAN -> if (dark) {
            listOf(Color(0xFF04121F), Color(0xFF07293D), Color(0xFF0A1E3C))
        } else {
            listOf(Color(0xFFE3F6FF), Color(0xFFDFF3FF), Color(0xFFE0FFF4))
        }
        ThemeKind.SUNSET -> if (dark) {
            listOf(Color(0xFF1F0E14), Color(0xFF33182A), Color(0xFF2A1430))
        } else {
            listOf(Color(0xFFFFF3E0), Color(0xFFFFE0E6), Color(0xFFF3E8FF))
        }
        ThemeKind.MINT -> if (dark) {
            listOf(Color(0xFF06150F), Color(0xFF0C241A), Color(0xFF10231C))
        } else {
            listOf(Color(0xFFF0FFF6), Color(0xFFE0FFF0), Color(0xFFE8FFF8))
        }
        ThemeKind.LAVENDER -> if (dark) {
            listOf(Color(0xFF140F2A), Color(0xFF1E1638), Color(0xFF241430))
        } else {
            listOf(Color(0xFFF5F0FF), Color(0xFFEDE7FF), Color(0xFFFFEAF6))
        }
        // Sky melting into meadow, like a calm natural landscape.
        ThemeKind.LIQUID_GREEN -> if (dark) {
            listOf(Color(0xFF06231F), Color(0xFF0A3328), Color(0xFF0C2A3A))
        } else {
            listOf(Color(0xFFBFEFFF), Color(0xFFE8FFF3), Color(0xFFCFF5D2))
        }
        ThemeKind.RED_BLUE -> if (dark) {
            listOf(Color(0xFF0A1030), Color(0xFF1A1440), Color(0xFF330F24))
        } else {
            listOf(Color(0xFFE3F2FF), Color(0xFFF3E8FF), Color(0xFFFFE3EA))
        }
    }
    val base = if (Glass.gradientsEnabled) {
        Brush.verticalGradient(baseColors)
    } else {
        Brush.verticalGradient(listOf(baseColors.first(), baseColors.first()))
    }
    // Slowly drifting light, like sun through liquid glass. Material 3
    // components float on top of this backdrop.
    val drift = rememberInfiniteTransition(label = "liquid")
    val t by drift.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 18_000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "drift",
    )
    Box(modifier.fillMaxSize().background(base)) {
        if (!Glass.gradientsEnabled) return@Box
        Blob(Glass.Cyan, 380.dp, (-120 + 46 * t).dp, (-90 + 30 * t).dp, if (dark) 0.52f else 0.58f)
        Blob(Glass.Violet, 420.dp, (150 - 52 * t).dp, (120 + 44 * t).dp, if (dark) 0.48f else 0.48f)
        Blob(Glass.Pink, 340.dp, (-90 + 38 * t).dp, (430 - 36 * t).dp, if (dark) 0.36f else 0.44f)
        Blob(Glass.Mint, 300.dp, (210 - 42 * t).dp, (640 - 48 * t).dp, if (dark) 0.32f else 0.42f)
        Blob(Glass.Blue, 260.dp, (40 + 60 * t).dp, (300 + 26 * t).dp, if (dark) 0.26f else 0.32f)
    }
}

@Composable
private fun Blob(color: Color, size: Dp, x: Dp, y: Dp, alpha: Float) {
    Box(
        Modifier
            .offset(x = x, y = y)
            .size(size)
            .background(
                Brush.radialGradient(
                    listOf(color.copy(alpha = alpha), color.copy(alpha = 0f))
                ),
                CircleShape,
            )
    )
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = 28.dp,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val shape = RoundedCornerShape(radius)
    val fill = if (dark) {
        glassBrushV(
            listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.05f))
        )
    } else {
        glassBrushV(
            listOf(Color.White.copy(alpha = 0.62f), Color.White.copy(alpha = 0.34f))
        )
    }
    val edge = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = if (dark) 0.80f else 1f),
            Glass.Cyan.copy(alpha = 0.45f),
            Color.White.copy(alpha = 0.10f),
            Glass.Violet.copy(alpha = 0.35f),
            Glass.Pink.copy(alpha = 0.28f),
            Color.White.copy(alpha = 0.06f),
        ),
        start = Offset.Zero,
        end = Offset(700f, 1000f),
    )
    var boxModifier = modifier
        .shadow(
            elevation = if (dark) 18.dp else 10.dp,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.35f),
            spotColor = Color.Black.copy(alpha = 0.35f),
        )
        .clip(shape)
        .background(fill, shape)
        .border(1.2.dp, edge, shape)
    if (onClick != null) boxModifier = boxModifier.clickable { onClick() }

    Box(boxModifier) {
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = radius)
                .fillMaxWidth()
                .height(1.5.dp)
                .background(
                    glassBrush(
                        listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = if (dark) 0.75f else 0.95f),
                            Color.Transparent,
                        )
                    )
                )
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .background(
                    glassBrushV(
                        listOf(
                            Color.White.copy(alpha = if (dark) 0.14f else 0.30f),
                            Color.Transparent,
                        )
                    )
                )
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = radius)
                .fillMaxWidth()
                .height(1.dp)
                .background(
                    glassBrush(
                        listOf(
                            Color.Transparent,
                            Glass.Cyan.copy(alpha = if (dark) 0.35f else 0.45f),
                            Color.Transparent,
                        )
                    )
                )
        )
        Box(Modifier.padding(contentPadding)) { content() }
    }
}

@Composable
fun GlassChip(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accent: Color = Glass.Cyan,
) {
    val dark = isSystemInDarkTheme()
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(
                glassBrush(
                    listOf(
                        accent.copy(alpha = if (dark) 0.30f else 0.35f),
                        Color.White.copy(alpha = if (dark) 0.10f else 0.45f),
                    )
                )
            )
            .border(
                1.dp,
                glassBrush(
                    listOf(Color.White.copy(alpha = 0.65f), accent.copy(alpha = 0.35f))
                ),
                RoundedCornerShape(50),
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = accent)
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

/** Wi-Fi vs mobile proportion bar with a liquid gradient. */
@Composable
fun SplitBar(wifi: Long, mobile: Long, modifier: Modifier = Modifier) {
    val total = (wifi + mobile).coerceAtLeast(1)
    val wifiFraction = wifi.toFloat() / total.toFloat()
    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.14f))
        ) {
            if (wifi > 0) {
                Box(
                    Modifier
                        .fillMaxWidth(wifiFraction.coerceIn(0.02f, 1f))
                        .height(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            glassBrush(listOf(Glass.Cyan, Glass.Blue))
                        )
                )
            }
            if (mobile > 0 && wifiFraction < 1f) {
                Box(
                    Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxWidth((1f - wifiFraction).coerceIn(0.02f, 1f))
                        .height(12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            glassBrush(listOf(Glass.Violet, Glass.Pink))
                        )
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            LegendDot(Glass.Wifi, "Wi-Fi ${formatBytes(wifi)} (${formatPercent(wifi, wifi + mobile)})")
            Spacer(Modifier.weight(1f))
            LegendDot(Glass.Mobile, "モバイル ${formatBytes(mobile)} (${formatPercent(mobile, wifi + mobile)})")
        }
    }
}

@Composable
fun LegendDot(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(9.dp)
                .background(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.9f), color)
                    ),
                    CircleShape,
                )
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
