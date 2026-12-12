package com.pegote.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pegote.app.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Paleta pop cómic: colores planos y tinta negra. */
object Pop {
    val Yellow = Color(0xFFFFD23F)
    val Orange = Color(0xFFF5A623)
    val Red = Color(0xFFE8364F)
    val Blue = Color(0xFF1D4ED8)
    val Sky = Color(0xFF4CC9F0)
    val Pink = Color(0xFFFF5DA2)
    val Mint = Color(0xFF2EC4B6)
    val Ink = Color(0xFF111111)
    val Paper = Color(0xFFFFF6D9)
    val White = Color.White
    val Muted = Color(0xFF5B5446)
}

val Bangers = FontFamily(Font(R.font.bangers))

@Composable
fun PegoteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Pop.Ink,
            onPrimary = Pop.Yellow,
            secondary = Pop.Red,
            background = Pop.Yellow,
            surface = Pop.Paper,
            onSurface = Pop.Ink,
            surfaceVariant = Pop.White,
            outline = Pop.Ink,
        ),
        content = content,
    )
}

/** Tarjeta de viñeta: borde grueso y sombra dura desplazada. */
fun Modifier.comic(
    color: Color = Pop.White,
    corner: Dp = 12.dp,
    shadow: Dp = 5.dp,
    border: Dp = 3.dp,
): Modifier = this
    .drawBehind {
        val s = shadow.toPx()
        drawRoundRect(
            Pop.Ink,
            topLeft = Offset(s, s),
            size = size,
            cornerRadius = CornerRadius(corner.toPx()),
        )
    }
    .clip(RoundedCornerShape(corner))
    .background(color)
    .border(BorderStroke(border, Pop.Ink), RoundedCornerShape(corner))

/** Trama de puntos de imprenta (más gruesos hacia una esquina). */
@Composable
fun Halftone(modifier: Modifier = Modifier, base: Color = Pop.Yellow, dot: Color = Pop.Orange, step: Dp = 18.dp) {
    Canvas(modifier.fillMaxSize()) {
        drawRect(base)
        val st = step.toPx()
        val maxD = hypot(size.width, size.height)
        var row = 0
        var y = 0f
        while (y < size.height + st) {
            var x = if (row % 2 == 1) st / 2 else 0f
            while (x < size.width + st) {
                val d = hypot(size.width - x, size.height - y) / maxD
                val r = (1f - d * 1.25f).coerceAtLeast(0f) * st * 0.32f
                if (r > 0.6f) drawCircle(dot, r, Offset(x, y))
                x += st
            }
            y += st; row++
        }
    }
}

fun burstShape(points: Int = 12, inner: Float = 0.72f): Shape = GenericShape { size, _ ->
    val cx = size.width / 2
    val cy = size.height / 2
    val r1 = size.minDimension / 2
    val r2 = r1 * inner
    for (i in 0 until points * 2) {
        val a = -PI / 2 + PI * i / points
        val r = if (i % 2 == 0) r1 else r2
        val x = cx + (r * cos(a)).toFloat()
        val y = cy + (r * sin(a)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Explosión "¡POW!" usada como botón principal. */
@Composable
fun BurstButton(
    modifier: Modifier = Modifier,
    color: Color = Pop.Red,
    size: Dp = 76.dp,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    val shape = burstShape()
    Box(modifier.size(size + 6.dp)) {
        Box(Modifier.offset(6.dp, 6.dp).size(size).clip(shape).background(Pop.Ink))
        Box(
            Modifier.size(size).clip(shape).background(Pop.Ink).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(size - 7.dp).clip(shape).background(color),
                contentAlignment = Alignment.Center,
                content = content,
            )
        }
    }
}

/** Texto de rótulo de cómic con contorno. */
@Composable
fun ComicTitle(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 34.sp,
    fill: Color = Pop.White,
    outline: Color = Pop.Ink,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
) {
    val ov = androidx.compose.ui.text.style.TextOverflow.Ellipsis
    Box(modifier) {
        Text(
            text, fontFamily = Bangers, fontSize = size, color = outline, textAlign = align,
            style = TextStyle(drawStyle = Stroke(width = 9f)), maxLines = maxLines, overflow = ov,
            modifier = Modifier.offset(3.dp, 3.dp),
        )
        Text(
            text, fontFamily = Bangers, fontSize = size, color = outline, textAlign = align,
            style = TextStyle(drawStyle = Stroke(width = 9f)), maxLines = maxLines, overflow = ov,
        )
        Text(text, fontFamily = Bangers, fontSize = size, color = fill, textAlign = align, maxLines = maxLines, overflow = ov)
    }
}

@Composable
fun ComicButton(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Pop.Yellow,
    textColor: Color = Pop.Ink,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    small: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .comic(if (enabled) color else Color(0xFFD9D2BC), corner = 10.dp, shadow = if (enabled) 4.dp else 1.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (small) 12.dp else 18.dp, vertical = if (small) 7.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (enabled) textColor else Pop.Muted, modifier = Modifier.size(if (small) 18.dp else 22.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text.uppercase(), fontFamily = Bangers, fontSize = if (small) 17.sp else 21.sp,
            color = if (enabled) textColor else Pop.Muted, letterSpacing = 1.sp,
        )
    }
}

@Composable
fun ComicChip(text: String, selected: Boolean, color: Color = Pop.Sky, onClick: () -> Unit) {
    Box(
        Modifier
            .comic(if (selected) color else Pop.White, corner = 50.dp, shadow = if (selected) 3.dp else 2.dp, border = 2.5.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(text, fontWeight = FontWeight.Black, fontSize = 14.sp, color = Pop.Ink)
    }
}

@Composable
fun RoundIconButton(icon: ImageVector, color: Color = Pop.White, desc: String? = null, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .drawBehind { drawCircle(Pop.Ink, radius = size.minDimension / 2, center = center + Offset(3.dp.toPx(), 3.dp.toPx())) }
            .clip(CircleShape)
            .background(color)
            .border(3.dp, Pop.Ink, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = Pop.Ink) }
}

@Composable
fun ComicTopBar(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            RoundIconButton(Icons.AutoMirrored.Rounded.ArrowBack, desc = "Atrás", onClick = onBack)
            Spacer(Modifier.width(12.dp))
        }
        ComicTitle(title, Modifier.weight(1f), size = 30.sp, maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), content = actions)
    }
}

/** Globo de diálogo con piquito, para consejos y estados vacíos. */
@Composable
fun SpeechBubble(modifier: Modifier = Modifier, color: Color = Pop.White, content: @Composable () -> Unit) {
    Column(modifier) {
        Box(Modifier.comic(color, corner = 22.dp, shadow = 4.dp).padding(16.dp)) { content() }
        Canvas(Modifier.padding(start = 34.dp).size(30.dp, 22.dp).offset(y = (-3).dp)) {
            val p = Path().apply {
                moveTo(0f, 0f); lineTo(size.width * 0.15f, size.height); lineTo(size.width, 0f); close()
            }
            drawPath(p, color)
            drawLine(Pop.Ink, Offset(0f, 0f), Offset(size.width * 0.15f, size.height), 3.dp.toPx())
            drawLine(Pop.Ink, Offset(size.width * 0.15f, size.height), Offset(size.width, 0f), 3.dp.toPx())
        }
    }
}

/** Fondo de cuadros para ver la transparencia de los stickers. */
fun Modifier.checker(cell: Dp = 10.dp): Modifier = drawBehind {
    val c = cell.toPx()
    drawRect(Color.White)
    var y = 0f
    var r = 0
    while (y < size.height) {
        var x = if (r % 2 == 0) 0f else c
        while (x < size.width) {
            drawRect(Color(0xFFEDE6D0), Offset(x, y), Size(c, c))
            x += 2 * c
        }
        y += c; r++
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text.uppercase(), modifier, fontFamily = Bangers, fontSize = 20.sp, color = Pop.Ink, letterSpacing = 1.sp)
}

@Composable
fun VSpace(h: Dp) = Spacer(Modifier.height(h))
