// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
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
fun RoundIcon(ops: List<IconOp>, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 48.dp, bg: Color = Cal.card, vw: Float = 24f, vh: Float = 24f, iconScale: Float = 0.5f) {
    Box(modifier.size(size).clip(CircleShape).background(bg).clickable { onClick() }, Alignment.Center) { SvgIcon(ops, vw, vh, size * iconScale) }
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

/** An old-fashioned reel-to-reel tape recorder (wood sides, big silver reels, VU meters). The reels turn while [running]. With [onClick] it is a button, with [label] beneath it. */
@Composable
fun ReelMachine(running: Boolean, label: String, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, enabled: Boolean = true, width: Dp = 240.dp) {
    val t = rememberInfiniteTransition(label = "reel")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "spin")
    val angle = if (running) spin else 0f
    val wood = Color(0xFF7B4A2D); val woodD = Color(0xFF5A3420); val deck = Color(0xFF3B3F45); val deckL = Color(0xFF4A4F57)
    val silver = Color(0xFFD9DDE2); val silverD = Color(0xFF9AA1AA); val ink = Color(0xFF1B1D20)
    Column(modifier.alpha(if (enabled) 1f else 0.5f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.width(width).height(width * 0.96f).then(if (onClick != null && enabled) Modifier.clickable { onClick() } else Modifier)) {
            val w = size.width; val h = size.height
            drawRoundRect(Color(0x26000000), Offset(5f, 9f), Size(w - 6f, h - 8f), CornerRadius(w * 0.03f))
            drawRoundRect(wood, Offset(0f, 0f), Size(w, h - 8f), CornerRadius(w * 0.03f))                           // wooden end cheeks
            drawRect(woodD, Offset(w * 0.055f, 0f), Size(w * 0.012f, h - 8f))
            drawRect(woodD, Offset(w * 0.933f, 0f), Size(w * 0.012f, h - 8f))
            drawRoundRect(deck, Offset(w * 0.067f, h * 0.03f), Size(w * 0.866f, h * 0.93f), CornerRadius(w * 0.02f))   // the metal face
            drawRoundRect(deckL, Offset(w * 0.067f, h * 0.03f), Size(w * 0.866f, h * 0.1f), CornerRadius(w * 0.02f))
            val r = w * 0.215f; val cy = h * 0.30f; val cxs = listOf(w * 0.29f, w * 0.71f)
            // tape path: left reel, down to the head block, up to the right reel
            val hy = h * 0.60f
            drawLine(Color(0xFF8A5A3C), Offset(cxs[0] - r * 0.96f, cy + r * 0.2f), Offset(cxs[0] - r * 0.96f, hy), 3f)
            drawLine(Color(0xFF8A5A3C), Offset(cxs[0] - r * 0.96f, hy), Offset(w * 0.42f, hy), 3f)
            drawLine(Color(0xFF8A5A3C), Offset(w * 0.58f, hy), Offset(cxs[1] + r * 0.96f, hy), 3f)
            drawLine(Color(0xFF8A5A3C), Offset(cxs[1] + r * 0.96f, hy), Offset(cxs[1] + r * 0.96f, cy + r * 0.2f), 3f)
            cxs.forEachIndexed { i, cx ->
                drawCircle(Color(0xFF8A5A3C), r * (if (i == 0) 0.95f else 0.7f), Offset(cx, cy))                  // the pack of tape: full on the left, nearly empty on the right
                drawCircle(silverD, r, Offset(cx, cy), style = Stroke(r * 0.07f))                                  // the metal flange
                rotate(if (i == 0) angle else angle * 1.2f, Offset(cx, cy)) {
                    for (k in 0 until 3) {                                                                         // three-spoke silver reel with cut-outs
                        val a0 = k * 120f
                        rotate(a0, Offset(cx, cy)) { drawArc(silver, -50f, 100f, true, Offset(cx - r * 0.98f, cy - r * 0.98f), Size(r * 1.96f, r * 1.96f), alpha = 0.95f) }
                    }
                    drawCircle(deck, r * 0.5f, Offset(cx, cy), alpha = 0.0f)
                }
                drawCircle(silver, r * 0.30f, Offset(cx, cy)); drawCircle(silverD, r * 0.30f, Offset(cx, cy), style = Stroke(3f))
                drawCircle(ink, r * 0.09f, Offset(cx, cy))
            }
            drawRoundRect(ink, Offset(w * 0.42f, hy - h * 0.035f), Size(w * 0.16f, h * 0.07f), CornerRadius(5f))   // head block
            // lower panel: two VU meters and knobs
            val py = h * 0.70f
            for (k in 0..1) {
                val mx = w * (0.15f + 0.37f * k)
                drawRoundRect(Color(0xFFF1E7C8), Offset(mx, py), Size(w * 0.30f, h * 0.15f), CornerRadius(6f))
                drawArc(ink, 200f, 140f, false, Offset(mx + w * 0.04f, py + h * 0.04f), Size(w * 0.22f, h * 0.2f), style = Stroke(2f))
                val na = Math.toRadians((if (running) 235.0 + 40 * Math.abs(Math.sin((angle * 0.05 + k * 2.0)))  else 215.0))
                drawLine(Color(0xFFC62828), Offset(mx + w * 0.15f, py + h * 0.13f), Offset(mx + w * 0.15f + (Math.cos(na) * w * 0.1).toFloat(), py + h * 0.13f + (Math.sin(na) * h * 0.11).toFloat()), 3f)
            }
            for (k in 0 until 5) drawCircle(silver, h * 0.04f, Offset(w * (0.17f + 0.165f * k), h * 0.91f))
            drawCircle(if (running) Color(0xFFFF5252) else Color(0xFF7A3B3B), h * 0.025f, Offset(w * 0.86f, h * 0.91f))
        }
        if (label.isNotEmpty()) Text(label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
    }
}

/** A stylised picture of a person sitting on a chair with an acoustic guitar, singing into a microphone on a stand. */
@Composable
fun PlayerArt(modifier: Modifier = Modifier, height: Dp = 230.dp) {
    Canvas(modifier.height(height).width(height * 1.1f)) {
        val w = size.width; val h = size.height
        val skin = Color(0xFFF2C29B); val shirt = Color(0xFF42A5F5); val jeans = Color(0xFF37474F); val wood = Color(0xFFD9904F); val dark = Color(0xFF7A4A24); val hair = Color(0xFF4E342E)
        drawCircle(Cal.steel.copy(alpha = 0.10f), h * 0.46f, Offset(w * 0.45f, h * 0.52f))
        // chair
        drawRoundRect(dark, Offset(w * 0.20f, h * 0.62f), Size(w * 0.34f, h * 0.05f), CornerRadius(6f))
        drawLine(dark, Offset(w * 0.22f, h * 0.66f), Offset(w * 0.22f, h * 0.97f), 8f, StrokeCap.Round)
        drawLine(dark, Offset(w * 0.52f, h * 0.66f), Offset(w * 0.52f, h * 0.97f), 8f, StrokeCap.Round)
        drawLine(dark, Offset(w * 0.20f, h * 0.62f), Offset(w * 0.18f, h * 0.30f), 8f, StrokeCap.Round)
        // legs
        drawRoundRect(jeans, Offset(w * 0.25f, h * 0.55f), Size(w * 0.36f, h * 0.09f), CornerRadius(14f))
        drawRoundRect(jeans, Offset(w * 0.55f, h * 0.55f), Size(w * 0.09f, h * 0.40f), CornerRadius(14f))
        drawRoundRect(Color(0xFF263238), Offset(w * 0.52f, h * 0.92f), Size(w * 0.17f, h * 0.05f), CornerRadius(10f))
        // body, head
        drawRoundRect(shirt, Offset(w * 0.24f, h * 0.28f), Size(w * 0.24f, h * 0.32f), CornerRadius(26f))
        drawCircle(skin, h * 0.075f, Offset(w * 0.38f, h * 0.20f))
        drawArc(hair, 180f, 180f, true, Offset(w * 0.38f - h * 0.08f, h * 0.20f - h * 0.085f), Size(h * 0.16f, h * 0.14f))
        // acoustic guitar across the lap: big lower bout, waist, smaller upper bout, sound hole, long neck and headstock
        val k = h * 0.0040f
        withTransform({ translate(w * 0.20f, h * 0.66f); rotate(-24f, Offset.Zero); scale(k, k, Offset.Zero) }) {
            drawRoundRect(dark, Offset(50f, -4.5f), Size(86f, 9f), CornerRadius(3f))                                 // neck
            drawRoundRect(dark, Offset(132f, -8f), Size(26f, 16f), CornerRadius(5f))                                 // headstock
            for (c in listOf(-5f, 0f, 5f)) { drawCircle(Color(0xFFE2DDD2), 1.6f, Offset(138f, c)); drawCircle(Color(0xFFE2DDD2), 1.6f, Offset(152f, c)) }
            val body = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, 0f)
                cubicTo(0f, -34f, 40f, -34f, 38f, -18f)        // lower bout, top edge to the waist
                cubicTo(37f, -12f, 44f, -12f, 52f, -22f)       // waist, then out to the upper bout
                cubicTo(66f, -34f, 74f, -8f, 70f, 0f)
                cubicTo(74f, 8f, 66f, 34f, 52f, 22f)
                cubicTo(44f, 12f, 37f, 12f, 38f, 18f)
                cubicTo(40f, 34f, 0f, 34f, 0f, 0f)
                close()
            }
            drawPath(body, dark, style = Stroke(5f)); drawPath(body, wood)
            drawCircle(Color(0xFF2B1D12), 8f, Offset(46f, 0f)); drawCircle(dark, 9.5f, Offset(46f, 0f), style = Stroke(2.5f))   // sound hole
            drawRoundRect(dark, Offset(14f, -9f), Size(6f, 18f), CornerRadius(2f))                                              // bridge
            for (c in 0 until 6) drawLine(Color(0xFFF1EBDD), Offset(14f, -2.5f + c), Offset(136f, -2.5f + c), 0.6f)
        }
        // arm
        drawLine(shirt, Offset(w * 0.34f, h * 0.36f), Offset(w * 0.40f, h * 0.56f), 26f, StrokeCap.Round)
        drawCircle(skin, 13f, Offset(w * 0.41f, h * 0.57f))
        // microphone on a stand
        drawLine(Color(0xFF455A64), Offset(w * 0.86f, h * 0.97f), Offset(w * 0.86f, h * 0.24f), 6f, StrokeCap.Round)
        drawLine(Color(0xFF455A64), Offset(w * 0.78f, h * 0.97f), Offset(w * 0.94f, h * 0.97f), 8f, StrokeCap.Round)
        drawLine(Color(0xFF455A64), Offset(w * 0.86f, h * 0.24f), Offset(w * 0.68f, h * 0.20f), 6f, StrokeCap.Round)
        drawCircle(Color(0xFF263238), h * 0.045f, Offset(w * 0.665f, h * 0.20f))
        drawCircle(Color(0xFF90A4AE), h * 0.045f, Offset(w * 0.665f, h * 0.20f), style = Stroke(3f))
        // little notes
        drawCircle(Color(0xFFE53935), 9f, Offset(w * 0.58f, h * 0.09f)); drawLine(Color(0xFFE53935), Offset(w * 0.58f + 8f, h * 0.09f), Offset(w * 0.58f + 8f, h * 0.02f), 4f, StrokeCap.Round)
        drawCircle(Color(0xFF43A047), 8f, Offset(w * 0.73f, h * 0.05f)); drawLine(Color(0xFF43A047), Offset(w * 0.73f + 7f, h * 0.05f), Offset(w * 0.73f + 7f, h * -0.02f + 8f), 4f, StrokeCap.Round)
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

/** The logo: cherries as the notes on a musical stave, on a teal tile (option D, without the pie). */
@Composable
fun LogoMark(size: Dp = 88.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val u = this.size.width / 120f
        fun o(x: Float, y: Float) = Offset(x * u, y * u)
        drawRoundRect(Color(0xFF00897B), Offset.Zero, Size(120f * u, 120f * u), CornerRadius(36f * u))
        for (i in 0 until 5) drawLine(Color.White, o(16f, 34f + i * 9f), o(104f, 34f + i * 9f), 3f * u, StrokeCap.Round)
        val xs = listOf(32f, 52f, 72f, 92f); val ys = listOf(86f, 62f, 80f, 56f)
        for (k in 0 until 4) {
            drawLine(Color.White, o(xs[k] + 8f, ys[k]), o(xs[k] + 8f, ys[k] - 40f), 3.2f * u, StrokeCap.Round)
            drawCircle(Color(0xFFD32F2F), 9f * u, o(xs[k], ys[k]))
            drawCircle(Color.White.copy(alpha = 0.65f), 2.6f * u, o(xs[k] - 3f, ys[k] - 3f))
        }
    }
}

/** A colourful banner for the first screens: a gently waving musical stave with cherries as the notes, and the name and a few words beneath it. */
@Composable
fun HeroBanner(title: String, subtitle: String, modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "hero")
    val phase by t.animateFloat(0f, 6.2832f, infiniteRepeatable(tween(7000, easing = LinearEasing)), label = "wave")
    Box(modifier.fillMaxWidth().height(250.dp).clip(RoundedCornerShape(bottomStart = 40.dp, bottomEnd = 40.dp)).background(Cal.steel)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            drawCircle(Color.White.copy(alpha = 0.10f), h * 0.55f, Offset(w * 0.92f, h * 0.10f))
            drawCircle(Color.White.copy(alpha = 0.08f), h * 0.40f, Offset(w * 0.05f, h * 0.95f))
            val gap = 8.dp.toPx(); val top = h * 0.17f; val amp = 14.dp.toPx(); val freq = 2.6f * 6.2832f / w
            fun wave(x: Float) = amp * Math.sin((x * freq + phase).toDouble()).toFloat()
            for (i in 0 until 5) {
                val p = androidx.compose.ui.graphics.Path()
                var x = 0f; p.moveTo(0f, top + i * gap + wave(0f))
                while (x < w) { x += 6f; p.lineTo(x, top + i * gap + wave(x)) }
                drawPath(p, Color.White.copy(alpha = 0.85f), style = Stroke(1.6.dp.toPx()))
            }
            val red = Color(0xFFE53935); val leaf = Color(0xFF81C784); val r = 7.dp.toPx(); val stem = 30.dp.toPx()
            // notes sit on the stave: (position across, which line/space, kind) kind 0 = quaver, 1 = two joined, 2 = sharp then quaver
            val notes = listOf(Triple(0.10f, 3.5f, 0), Triple(0.24f, 1.0f, 1), Triple(0.42f, 2.5f, 2), Triple(0.58f, 0.5f, 0), Triple(0.72f, 3.0f, 1), Triple(0.90f, 1.5f, 0))
            for ((fx, line, kind) in notes) {
                val x = w * fx; val y = top + line * gap + wave(x)
                fun cherry(cx: Float, cy: Float) { drawCircle(red, r, Offset(cx, cy)); drawCircle(Color.White.copy(alpha = 0.7f), r * 0.28f, Offset(cx - r * 0.35f, cy - r * 0.35f)) }
                if (kind == 1) {
                    val x2 = x + 22.dp.toPx(); val y2 = top + (line + 1f) * gap + wave(x2)
                    drawLine(Color.White, Offset(x + r, y), Offset(x + r, y - stem), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(Color.White, Offset(x2 + r, y2), Offset(x2 + r, y2 - stem), 2.dp.toPx(), StrokeCap.Round)
                    drawLine(Color.White, Offset(x + r, y - stem), Offset(x2 + r, y2 - stem), 4.dp.toPx(), StrokeCap.Butt)   // the beam that joins two quavers
                    cherry(x, y); cherry(x2, y2)
                } else {
                    drawLine(Color.White, Offset(x + r, y), Offset(x + r, y - stem), 2.dp.toPx(), StrokeCap.Round)
                    val flag = androidx.compose.ui.graphics.Path().apply { moveTo(x + r, y - stem); cubicTo(x + r + 12.dp.toPx(), y - stem + 8.dp.toPx(), x + r + 12.dp.toPx(), y - stem + 18.dp.toPx(), x + r + 4.dp.toPx(), y - stem + 24.dp.toPx()) }
                    drawPath(flag, Color.White, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
                    cherry(x, y)
                    drawLine(red, Offset(x, y - r * 0.9f), Offset(x - 4.dp.toPx(), y - r * 2.1f), 1.5.dp.toPx(), StrokeCap.Round)
                    drawCircle(leaf, 2.6.dp.toPx(), Offset(x - 6.dp.toPx(), y - r * 2.2f))
                    if (kind == 2) {                                            // a sharp: the semitone
                        val sx = x - 17.dp.toPx(); val sw = 1.6.dp.toPx(); val c = Color.White
                        drawLine(c, Offset(sx - 2.dp.toPx(), y - 8.dp.toPx()), Offset(sx - 2.dp.toPx(), y + 9.dp.toPx()), sw, StrokeCap.Round)
                        drawLine(c, Offset(sx + 3.dp.toPx(), y - 9.dp.toPx()), Offset(sx + 3.dp.toPx(), y + 8.dp.toPx()), sw, StrokeCap.Round)
                        drawLine(c, Offset(sx - 6.dp.toPx(), y - 1.dp.toPx()), Offset(sx + 7.dp.toPx(), y - 4.dp.toPx()), sw * 1.6f, StrokeCap.Round)
                        drawLine(c, Offset(sx - 6.dp.toPx(), y + 5.dp.toPx()), Offset(sx + 7.dp.toPx(), y + 2.dp.toPx()), sw * 1.6f, StrokeCap.Round)
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 24.dp, bottom = 26.dp, end = 24.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            Text(subtitle, fontSize = 15.sp, color = Color.White.copy(alpha = 0.92f))
        }
    }
}

/** A big rounded tile with a coloured icon disc and a short word. */
@Composable
fun IconTile(label: String, tint: Color, ops: List<IconOp>, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(24.dp)).background(tint.copy(alpha = 0.16f)).clickable { onClick() }.padding(vertical = 14.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(tint), Alignment.Center) { SvgIcon(ops, 24f, 24f, 28.dp) }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Cal.text, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

private val artCache = HashMap<String, android.graphics.Bitmap>()

/** A small square album picture. Loads once and is kept; a music-note tile shows while it loads or if there is none. */
@Composable
fun ArtThumb(api: Api, url: String, size: Dp = 48.dp, modifier: Modifier = Modifier) {
    var bmp by androidx.compose.runtime.remember(url) { androidx.compose.runtime.mutableStateOf<android.graphics.Bitmap?>(artCache[url]) }
    androidx.compose.runtime.LaunchedEffect(url) { if (url.isNotBlank() && bmp == null) { val b = api.loadArt(url); if (b != null) { artCache[url] = b; bmp = b } } }
    Box(modifier.size(size).clip(RoundedCornerShape(size / 4)).background(Cal.cardActive), Alignment.Center) {
        val b = bmp
        if (b != null) androidx.compose.foundation.Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else SvgIcon(listOf(IconOp("M9 18V5l11-2v13M9 18a3 3 0 11-6 0 3 3 0 016 0zM20 16a3 3 0 11-6 0 3 3 0 016 0z", stroke = Cal.muted, sw = 1.8f)), 24f, 24f, size / 2)
    }
}

/** The audio-wave symbol (five white bars) used on the home screen's "Analyse a song" button. */
@Composable
fun WaveGlyph(size: Dp, color: Color = Color.White) {
    Canvas(Modifier.size(size)) {
        val hs = listOf(0.05f, 0.5f, 1f, 0.5f, 0.05f); val gap = this.size.width / 5f
        hs.forEachIndexed { i, h -> val x = gap * (i + 0.5f); val half = this.size.height * h / 2f
            drawLine(color, Offset(x, this.size.height / 2 - half), Offset(x, this.size.height / 2 + half), this.size.width * 0.11f, StrokeCap.Round) }
    }
}


/** A classic cassette tape: dark body, cream label with a rainbow stripe, two spools in a window. The song name is written on its index line. */
@Composable
fun CassetteTape(title: String, artist: String, onClick: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(340f / 226f).clickable { onClick() }) {
        val k = maxWidth.value / 340f
        Canvas(Modifier.fillMaxSize()) {
            val u = size.width / 340f
            fun r(x: Float, y: Float, w: Float, h: Float, c: Color, rad: Float = 0f) = drawRoundRect(c, Offset(x * u, y * u), androidx.compose.ui.geometry.Size(w * u, h * u), androidx.compose.ui.geometry.CornerRadius(rad * u))
            fun c(x: Float, y: Float, rr: Float, col: Color) = drawCircle(col, rr * u, Offset(x * u, y * u))
            val cream = Color(0xFFFBEBDD); val dark = Color(0xFF2C2C2C)
            r(4f, 6f, 332f, 214f, Color(0xFF3A3A3A), 16f)
            r(16f, 16f, 308f, 140f, cream, 8f)
            listOf(Color(0xFFE53935), Color(0xFFFB8C00), Color(0xFFFDD835), Color(0xFF7CB342), Color(0xFF1E9DD6)).forEachIndexed { i, col -> r(16f, 64f + i * 10f, 308f, 10f, col) }
            r(64f, 46f, 212f, 72f, dark, 14f)
            c(96f, 82f, 20f, Color(0xFFEEEEEE)); c(96f, 82f, 7f, Color(0xFF444444)); c(244f, 82f, 20f, Color(0xFFEEEEEE)); c(244f, 82f, 7f, Color(0xFF444444))
            r(132f, 56f, 76f, 52f, cream, 8f); r(136f, 60f, 68f, 44f, Color(0xFF4E2F1C), 6f); r(160f, 60f, 20f, 44f, cream)
            val line = Color(0xFF9A8A80)
            drawLine(line, Offset(26f * u, 140f * u), Offset(312f * u, 140f * u), u); drawLine(line, Offset(26f * u, 152f * u), Offset(312f * u, 152f * u), u)
            val base = androidx.compose.ui.graphics.Path().apply { moveTo(88f * u, 160f * u); lineTo(252f * u, 160f * u); lineTo(272f * u, 210f * u); lineTo(68f * u, 210f * u); close() }
            drawPath(base, dark)
            c(118f, 190f, 6f, cream); c(222f, 190f, 6f, cream); r(144f, 178f, 12f, 12f, cream, 2f); r(184f, 178f, 12f, 12f, cream, 2f); c(170f, 168f, 4f, Color(0xFF555555))
            for ((x, y) in listOf(26f to 26f, 314f to 26f, 26f to 206f, 314f to 206f)) c(x, y, 4.5f, Color(0xFF555555))
            c(296f, 127f, 11f, Color(0xFF3E2723))
            val pen = androidx.compose.ui.graphics.Path().apply { moveTo(291f * u, 132f * u); lineTo(292f * u, 128.5f * u); lineTo(297.5f * u, 123f * u); lineTo(300f * u, 125.5f * u); lineTo(294.5f * u, 131f * u); close() }
            drawPath(pen, Color.White, style = Stroke(1.3f * u))
        }
        val ink = Color(0xFF3E2723)
        @Composable fun T(t: String, x: Float, y: Float, sp: Float, w: Float = 0f, weight: FontWeight = FontWeight.Normal, col: Color = ink) =
            Text(t, fontSize = (sp * k).sp, fontWeight = weight, color = col, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.offset(x = (x * k).dp, y = ((y - sp * 0.95f) * k).dp).then(if (w > 0f) Modifier.width((w * k).dp) else Modifier))
        T("SIDE", 26f, 36f, 11f, col = Color(0xFF333333)); T("A", 52f, 40f, 28f, weight = FontWeight.Medium, col = Color(0xFF222222)); T("90", 256f, 40f, 26f, weight = FontWeight.Medium, col = Color(0xFF222222))
        T("INDEX", 26f, 134f, 10f, col = Color(0xFF555555))
        if (title.isBlank()) T("Add the song name", 70f, 136f, 17f, 205f) else T(title, 70f, 136f, 17f, 205f, FontWeight.Medium)
        if (artist.isNotBlank()) T(artist, 26f, 150f, 12f, 270f, col = Color(0xFF6D4C41))
    }
}


/** A top-menu button that looks like a chunky key: a light top, a darker edge underneath that it sinks into when pressed, in its own colour. */
@Composable
fun Chip3D(label: String, onClick: () -> Unit, tint: Color, wash: Color, modifier: Modifier = Modifier, icon: List<IconOp>? = null) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val shape = RoundedCornerShape(22.dp)
    val lift = if (down) 1.dp else 4.dp
    Box(modifier.height(48.dp).drawBehind {
        drawRoundRect(tint.copy(alpha = 0.55f), Offset(0f, 4.dp.toPx()), Size(size.width, size.height - 4.dp.toPx()), CornerRadius(22.dp.toPx()))          // the key's side
    }, Alignment.TopCenter) {
        Row(Modifier.padding(top = 4.dp - lift).height(44.dp).clip(shape)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(wash, Color.White, 0.65f), wash, androidx.compose.ui.graphics.lerp(wash, tint, 0.22f))))
            .border(1.2.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.White, tint.copy(alpha = 0.55f))), shape)
            .clickable(interactionSource = src, indication = null) { onClick() }.padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) SvgIcon(icon, 24f, 24f, 20.dp)
            Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.lerp(tint, Color.Black, 0.45f), maxLines = 1)
        }
    }
}
