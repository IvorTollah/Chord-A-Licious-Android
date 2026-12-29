// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The Daylight screen header: a round back button, then the title at the left margin. [trailing] is for anything that sits on the right. */
@Composable
fun ScreenTop(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (onBack != null) Box(Modifier.size(48.dp).clip(CircleShape).background(Cal.card).clickable { onBack() }, Alignment.Center) {
            SvgIcon(listOf(IconOp("M15 6l-6 6 6 6", stroke = Cal.text, sw = 2.4f)), 24f, 24f, 24.dp)
        }
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Cal.text, modifier = Modifier.weight(1f), maxLines = 1)
        trailing()
    }
}

/** A round icon button (used for the carousel menus and headers). */
@Composable
fun RoundIcon(ops: List<IconOp>, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 48.dp, bg: Color = Cal.card, vw: Float = 24f, vh: Float = 24f) {
    Box(modifier.size(size).clip(CircleShape).background(bg).clickable { onClick() }, Alignment.Center) { SvgIcon(ops, vw, vh, size * 0.5f) }
}

/** A pill in a scrolling row: an icon and a short word. */
@Composable
fun PillChip(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, icon: List<IconOp>? = null) {
    Row(modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(if (selected) Cal.cardActive else Cal.panel).clickable { onClick() }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (icon != null) SvgIcon(icon, 24f, 24f, 20.dp)
        Text(label, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium, color = Cal.text, maxLines = 1)
    }
}

/** The big round "Listen" style button: accent circle, white sound bars, a word beneath. */
@Composable
fun ListenButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, size: Dp = 128.dp, active: Boolean = false) {
    val t = rememberInfiniteTransition(label = "lb")
    val ph by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "ph")
    Column(modifier.alpha(if (enabled) 1f else 0.5f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(size * 1.7f), Alignment.Center) {
            Box(Modifier.size(size * 1.7f).clip(CircleShape).background(Cal.steel.copy(alpha = 0.10f)))
            Box(Modifier.size(size * 1.35f).clip(CircleShape).background(Cal.steel.copy(alpha = 0.14f)))
            Box(Modifier.size(size).shadow(10.dp, CircleShape, spotColor = Cal.steel).clip(CircleShape).background(Cal.steel).clickable(enabled = enabled) { onClick() }, Alignment.Center) {
                Canvas(Modifier.size(size * 0.5f)) {
                    val hs = listOf(0.15f, 0.5f, 1f, 0.5f, 0.15f); val gap = this.size.width / 5f
                    hs.forEachIndexed { i, h ->
                        val k = if (active) 0.55f + 0.45f * Math.abs(Math.sin((ph + i * 0.9f).toDouble())).toFloat() else 1f
                        val x = gap * (i + 0.5f); val half = this.size.height * h * k / 2f
                        drawLine(Color.White, Offset(x, this.size.height / 2 - half), Offset(x, this.size.height / 2 + half), 7.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
        Text(label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
    }
}

/** An old-fashioned reel-to-reel tape machine. The reels turn while [running]. With [onClick] it is a button, with [label] beneath it. */
@Composable
fun ReelMachine(running: Boolean, label: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, enabled: Boolean = true, width: Dp = 240.dp) {
    val t = rememberInfiniteTransition(label = "reel")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "spin")
    val angle = if (running) spin else 0f
    val body = Color(0xFF6B4A3A); val face = Color(0xFFE9DFD0); val metal = Color(0xFFB9B2A7); val ink = Color(0xFF2B1D12); val tape = Color(0xFF8A5A3C)
    Column(modifier.alpha(if (enabled) 1f else 0.5f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Canvas(Modifier.width(width).height(width * 0.68f).then(if (onClick != null && enabled) Modifier.clickable { onClick() } else Modifier)) {
            val w = size.width; val h = size.height
            drawRoundRect(Color(0x22000000), Offset(6f, 10f), Size(w - 8f, h - 8f), CornerRadius(w * 0.08f))
            drawRoundRect(body, Offset(0f, 0f), Size(w - 8f, h - 8f), CornerRadius(w * 0.08f))
            drawRoundRect(face, Offset(w * 0.04f, h * 0.05f), Size(w * 0.92f - 8f, h * 0.62f), CornerRadius(w * 0.05f))
            val r = h * 0.25f; val cy = h * 0.34f
            val cxs = listOf(w * 0.27f, w * 0.69f)
            // the tape: from the left reel, down to the heads, up to the right reel
            val hx = w * 0.48f; val hy = h * 0.58f
            drawLine(tape, Offset(cxs[0] - r * 0.9f, cy + r * 0.45f), Offset(hx - w * 0.07f, hy), 3f)
            drawLine(tape, Offset(hx + w * 0.07f, hy), Offset(cxs[1] + r * 0.9f, cy + r * 0.45f), 3f)
            drawLine(tape, Offset(hx - w * 0.07f, hy), Offset(hx + w * 0.07f, hy), 3f)
            cxs.forEachIndexed { i, cx ->
                drawCircle(tape, r * (if (i == 0) 0.98f else 0.8f), Offset(cx, cy))                     // the pack of tape
                drawCircle(metal, r * 0.55f, Offset(cx, cy))
                rotate(if (i == 0) angle else angle * 1.15f, Offset(cx, cy)) {
                    for (k in 0 until 3) {
                        val a = Math.toRadians(k * 120.0 + 90.0)
                        drawLine(ink, Offset(cx, cy), Offset(cx + (Math.cos(a) * r * 0.5).toFloat(), cy - (Math.sin(a) * r * 0.5).toFloat()), 7f, StrokeCap.Round)
                    }
                }
                drawCircle(Cal.steel, r * 0.14f, Offset(cx, cy))
            }
            drawRoundRect(ink, Offset(hx - w * 0.045f, hy - 3f), Size(w * 0.09f, h * 0.07f), CornerRadius(4f))
            // knobs and a little level light
            for (k in 0 until 3) drawCircle(metal, h * 0.055f, Offset(w * (0.2f + 0.14f * k), h * 0.84f))
            drawCircle(if (running) Color(0xFFFF5A4D) else Color(0xFF8D6E63), h * 0.04f, Offset(w * 0.78f, h * 0.84f))
            drawRoundRect(Cal.steel, Offset(w * 0.84f - 8f, h * 0.78f), Size(w * 0.09f, h * 0.12f), CornerRadius(8f))
        }
        Text(label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
    }
}

/** An acoustic guitar, drawn in warm wood. */
@Composable
fun GuitarArt(modifier: Modifier = Modifier, height: Dp = 170.dp) {
    Canvas(modifier.height(height).width(height * 0.62f)) {
        val w = size.width; val h = size.height
        val wood = Color(0xFFD9904F); val dark = Color(0xFF7A4A24); val top = Color(0xFFE8B070)
        // neck and headstock
        drawRoundRect(dark, Offset(w * 0.44f, h * 0.03f), Size(w * 0.12f, h * 0.5f), CornerRadius(4f))
        drawRoundRect(dark, Offset(w * 0.40f, 0f), Size(w * 0.20f, h * 0.12f), CornerRadius(10f))
        for (k in 0 until 3) { drawCircle(Color(0xFFE2DDD2), 4f, Offset(w * 0.38f, h * (0.03f + 0.03f * k))); drawCircle(Color(0xFFE2DDD2), 4f, Offset(w * 0.62f, h * (0.03f + 0.03f * k))) }
        // body: two bouts
        drawCircle(dark, w * 0.33f, Offset(w * 0.5f, h * 0.72f)); drawCircle(dark, w * 0.26f, Offset(w * 0.5f, h * 0.50f))
        drawCircle(wood, w * 0.31f, Offset(w * 0.5f, h * 0.72f)); drawCircle(wood, w * 0.24f, Offset(w * 0.5f, h * 0.50f))
        drawCircle(top, w * 0.2f, Offset(w * 0.5f, h * 0.7f), alpha = 0.35f)
        drawCircle(Color(0xFF2B1D12), w * 0.11f, Offset(w * 0.5f, h * 0.62f))
        drawCircle(dark, w * 0.12f, Offset(w * 0.5f, h * 0.62f), style = Stroke(5f))
        drawRoundRect(dark, Offset(w * 0.4f, h * 0.84f), Size(w * 0.2f, h * 0.03f), CornerRadius(6f))
        for (k in 0 until 6) drawLine(Color(0xFFF1EBDD), Offset(w * (0.455f + 0.018f * k), h * 0.06f), Offset(w * (0.455f + 0.018f * k), h * 0.85f), 1.6f)
    }
}

/** The Daylight logo mark (provisional): a rounded accent tile with a guitar pick holding a note. */
@Composable
fun LogoMark(size: Dp = 88.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        drawRoundRect(Cal.steel, Offset.Zero, Size(w, w), CornerRadius(w * 0.30f))
        val pick = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.50f, w * 0.80f)
            cubicTo(w * 0.12f, w * 0.52f, w * 0.18f, w * 0.20f, w * 0.50f, w * 0.20f)
            cubicTo(w * 0.82f, w * 0.20f, w * 0.88f, w * 0.52f, w * 0.50f, w * 0.80f)
            close()
        }
        drawPath(pick, Color.White)
        drawCircle(Cal.steel, w * 0.07f, Offset(w * 0.45f, w * 0.52f))
        drawLine(Cal.steel, Offset(w * 0.515f, w * 0.52f), Offset(w * 0.515f, w * 0.30f), w * 0.04f, StrokeCap.Round)
        drawLine(Cal.steel, Offset(w * 0.515f, w * 0.30f), Offset(w * 0.61f, w * 0.36f), w * 0.04f, StrokeCap.Round)
    }
}

/** A colourful banner for the first screens: floating musical shapes behind the logo and a few words. */
@Composable
fun HeroBanner(title: String, subtitle: String, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "hero")
    val bob by t.animateFloat(-6f, 6f, infiniteRepeatable(tween(2600), RepeatMode.Reverse), label = "bob")
    Box(modifier.fillMaxWidth().height(250.dp).clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp)).background(Cal.steel)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            drawCircle(Color.White.copy(alpha = 0.10f), h * 0.55f, Offset(w * 0.92f, h * 0.15f + bob))
            drawCircle(Color.White.copy(alpha = 0.08f), h * 0.40f, Offset(w * 0.05f, h * 0.85f - bob))
            val cols = listOf(Color(0xFFFFC107), Color(0xFFFF7043), Color(0xFF66BB6A), Color(0xFF42A5F5), Color(0xFFEC407A))
            cols.forEachIndexed { i, c ->
                val x = w * (0.12f + 0.19f * i); val y = h * (0.20f + 0.12f * ((i * 3) % 4) / 3f) + (if (i % 2 == 0) bob else -bob)
                drawCircle(c, 14.dp.toPx(), Offset(x, y))
                drawLine(c, Offset(x + 12.dp.toPx(), y), Offset(x + 12.dp.toPx(), y - 34.dp.toPx()), 4.dp.toPx(), StrokeCap.Round)
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.clip(RoundedCornerShape(24.dp)).background(Color.White).padding(6.dp)) { LogoMark(56.dp) }
            Text(title, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            Text(subtitle, fontSize = 15.sp, color = Color.White.copy(alpha = 0.9f))
        }
    }
}

/** A big rounded tile with a coloured icon disc and a short word. */
@Composable
fun IconTile(label: String, tint: Color, ops: List<IconOp>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(tint.copy(alpha = 0.16f)).clickable { onClick() }.padding(vertical = 14.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(tint), Alignment.Center) { SvgIcon(ops, 24f, 24f, 28.dp) }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Cal.text, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}
