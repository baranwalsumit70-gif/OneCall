package com.onecall.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.onecall.app.ui.theme.Ink
import kotlin.math.cos
import kotlin.math.sin

/** The OneCall mark: a minimal analog clock at 10:10. */
@Composable
fun ClockLogo(size: Dp, modifier: Modifier = Modifier, color: Color = Ink.White) {
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val c = center
        val stroke = r * 0.075f
        drawCircle(color, radius = r - stroke, style = Stroke(stroke))
        for (i in 0 until 4) {
            val a = Math.toRadians(i * 90.0 - 90.0)
            val outer = r * 0.80f; val inner = r * 0.66f
            drawLine(color, Offset(c.x + cos(a).toFloat() * inner, c.y + sin(a).toFloat() * inner),
                Offset(c.x + cos(a).toFloat() * outer, c.y + sin(a).toFloat() * outer), stroke * 0.8f, StrokeCap.Round)
        }
        fun hand(deg: Double, len: Float, w: Float) {
            val a = Math.toRadians(deg - 90.0)
            drawLine(color, c, Offset(c.x + cos(a).toFloat() * len, c.y + sin(a).toFloat() * len), w, StrokeCap.Round)
        }
        hand(300.0, r * 0.46f, stroke * 1.05f) // hour → 10
        hand(60.0, r * 0.72f, stroke * 0.75f)  // minute → 2
        drawCircle(color, radius = stroke * 0.9f, center = c)
    }
}

@Composable
fun StatusDot(online: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.size(8.dp).clip(CircleShape)
            .background(if (online) Ink.White else Color.Transparent)
            .border(1.dp, if (online) Ink.White else Ink.Muted, CircleShape)
    )
}

/** Big circular primary action. [pulse] gently breathes while ringing. */
@Composable
fun RoundAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 168.dp,
    filled: Boolean = true,
    enabled: Boolean = true,
    pulse: Boolean = false,
) {
    val scale = if (pulse) {
        val t = rememberInfiniteTransition(label = "pulse")
        val s by t.animateFloat(1f, 1.06f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "s")
        s
    } else 1f
    val bg = if (filled) Ink.White else Color.Transparent
    val fg = if (filled) Ink.Black else Ink.White
    Box(
        modifier.scale(scale).size(size).clip(CircleShape)
            .background(if (enabled) bg else Ink.Line)
            .border(1.dp, if (filled) Color.Transparent else Ink.White, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (enabled) fg else Ink.Muted, style = MaterialTheme.typography.labelLarge)
    }
}

/** Small round toggle with an icon and caption (mute / speaker). */
@Composable
fun ToggleChip(label: String, active: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(68.dp).clip(CircleShape)
                .background(if (active) Ink.White else Color.Transparent)
                .border(1.dp, if (active) Ink.White else Ink.Line, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) { icon() }
        Spacer(Modifier.height(8.dp))
        Text(label.uppercase(), style = MaterialTheme.typography.labelMedium, color = Ink.Muted)
    }
}

/** Dots + numeric keypad used for unlock and PIN change. */
@Composable
fun PinPad(
    length: Int,
    maxLength: Int,
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.height(16.dp)) {
            repeat(maxOf(length, 3)) { i ->
                Box(
                    Modifier.size(12.dp).clip(CircleShape)
                        .background(if (i < length) Ink.White else Color.Transparent)
                        .border(1.dp, Ink.Muted, CircleShape)
                )
            }
        }
        Spacer(Modifier.height(40.dp))
        val rows = listOf("123", "456", "789")
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                row.forEach { d -> Key(d.toString(), enabled && length < maxLength) { onDigit(d) } }
            }
            Spacer(Modifier.height(18.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onBackspace), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.Backspace, contentDescription = "Delete", tint = Ink.Soft)
            }
            Key("0", enabled && length < maxLength) { onDigit('0') }
            Box(Modifier.size(72.dp).clip(CircleShape).clickable(enabled = enabled && length > 0, onClick = onSubmit), contentAlignment = Alignment.Center) {
                Text("OK", style = MaterialTheme.typography.labelLarge, color = if (length > 0) Ink.White else Ink.Muted)
            }
        }
    }
}

@Composable
private fun Key(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(72.dp).clip(CircleShape).border(1.dp, Ink.Line, CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.headlineMedium, color = Ink.White) }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) =
    Text(text.uppercase(), style = MaterialTheme.typography.labelMedium, color = Ink.Muted, modifier = modifier.padding(top = 28.dp, bottom = 10.dp))

@Composable
fun Note(text: String, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Ink.Muted, textAlign = align, modifier = modifier)

@Composable
fun GhostButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(28.dp),
        modifier = modifier.fillMaxWidth().height(52.dp),
    ) { Text(text.uppercase(), style = MaterialTheme.typography.labelLarge, color = if (enabled) Ink.White else Ink.Muted) }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(28.dp))
            .background(if (enabled) Ink.White else Ink.Line)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text.uppercase(), style = MaterialTheme.typography.labelLarge, color = if (enabled) Ink.Black else Ink.Muted) }
}

@Composable
fun HSpace(w: Dp) = Spacer(Modifier.width(w))
