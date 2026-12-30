// Chord-A-Licious for Android - GPL-3.0-or-later
// The home screen's brand pill, the "Chord of the moment" carousel and the "listening to your song" overlay.
package nz.co.chordalicious.app

import androidx.compose.foundation.clickable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay

private val GREEN = Color(0xFF19FF5C)

/** The logo in a large glowing pill outline, as on the brochures and social cards. */
@Composable
fun BrandPill(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(50)
    Row(modifier.fillMaxWidth().shadow(14.dp, shape, ambientColor = Color(0xFFCBD5E1).copy(alpha = 0.45f), spotColor = Color(0xFFCBD5E1).copy(alpha = 0.45f))
        .clip(shape).background(Brush.horizontalGradient(listOf(Color(0xFF0A1A2A), Color(0xFF0B2420))))
        .border(2.5.dp, Brush.horizontalGradient(listOf(Color(0xFFF1F5F9), Color(0xFF8A99B0), Color(0xFFE2E8F0), Color(0xFF8A99B0), Color(0xFFF1F5F9))), shape).padding(start = 10.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(painterResource(R.drawable.badge), contentDescription = "Chord-A-Licious", modifier = Modifier.size(68.dp))
        Text("Chord-A-Licious", fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, color = Cal.text, maxLines = 1, softWrap = false, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
    }
}

/** Swipe left or right through "Chord of the moment" cards; they also turn over by themselves. */
@Composable
fun ChordOfTheMoment(modifier: Modifier = Modifier, tint: Color = Cal.steel, wash: Color = Cal.cardActive) {
    val order = remember { CHORD_FACTS.indices.shuffled() }
    val n = order.size
    val count = 100000                                       // endless in both directions, so it never has to scroll all the way back
    val pager = rememberPagerState(initialPage = count / 2 - (count / 2) % n, pageCount = { count })
    // keyed on the settled page: the timer restarts only after a page has come to rest (keying on currentPage cancelled the animation half way)
    LaunchedEffect(pager.settledPage) {
        delay(9000)
        if (!pager.isScrollInProgress) pager.animateScrollToPage(pager.settledPage + 1, animationSpec = tween(900, easing = FastOutSlowInEasing))
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("CHORD OF THE MOMENT", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Cal.muted, letterSpacing = 1.6.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(start = 4.dp))
        HorizontalPager(pager, Modifier.fillMaxWidth(), pageSpacing = 12.dp) { p ->
            val c = CHORD_FACTS[order[p % n]]
            val shape = remember(c.name) { shapeFor(c.name.replace("♯", "#").replace("♭", "b"), Phrasing.Open) }
            val card = RoundedCornerShape(24.dp)
            // a wide "sticker": a tilted white tile with the chord, and the fact beside it; the colours come from the phone's wallpaper theme
            Box(Modifier.fillMaxWidth().heightIn(min = 160.dp).clip(card).background(wash).drawBehind {
                drawCircle(tint.copy(alpha = 0.14f), size.height * 0.95f, Offset(size.width * 0.98f, size.height * 1.0f))
                drawCircle(tint.copy(alpha = 0.10f), size.height * 1.3f, Offset(size.width * 0.98f, size.height * 1.0f))
            }.padding(16.dp), Alignment.CenterStart) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.graphicsLayer { rotationZ = -4f }.shadow(6.dp, RoundedCornerShape(18.dp), spotColor = tint).clip(RoundedCornerShape(18.dp)).background(Color.White).padding(10.dp), Alignment.Center) {
                        if (shape != null) ChordDiagram(c.name, shape, false, width = 88.dp, highlight = true, dot = tint)
                        else Text(c.name, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = tint, modifier = Modifier.padding(vertical = 24.dp, horizontal = 12.dp))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(c.fact, fontSize = 14.sp, color = Cal.text, lineHeight = 19.sp)
                        if (c.made) Text("* OK we made this up", fontSize = 11.sp, color = Cal.muted)
                    }
                }
            }
        }
        Text("‹  swipe for another chord  ›", fontSize = 12.sp, color = Cal.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
    }
}

/** While a song is analysed nothing is heard: a quiet progress bar and how long it takes (the equaliser bars made people expect to hear the song). */
@Composable
private fun AnalysingBar() {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ReelMachine(true, "", width = 190.dp)
        androidx.compose.material3.LinearProgressIndicator(color = Cal.steel, trackColor = Cal.cardActive, modifier = Modifier.width(220.dp))
        Text("About 30 seconds", fontSize = 14.sp, color = Cal.muted, textAlign = TextAlign.Center)
    }
}

/** A full-screen "listening" scene: a pulsing badge, dancing equaliser bars and the rock-and-roll quips, with a Cancel button.
 *  Upright it stacks everything in a column; on its side the badge sits on the left and the words, bars and button on the right, so nothing is pushed off the screen. */
@Composable
fun ListeningOverlay(quip: String, analysing: Boolean = false, mic: MicState? = null, onStop: (() -> Unit)? = null, onCancel: () -> Unit) {
    Dialog(onDismissRequest = onCancel, properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        val t = rememberInfiniteTransition(label = "listen")
        val phase by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "phase")
        val pulse by t.animateFloat(0.9f, 1.08f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
        val ring by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "ring")
        val progress = mic?.let { (it.heardMs / (it.totalS * 1000f)).coerceIn(0f, 1f) }
        BoxWithConstraints(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.SolidColor(Cal.bg)).padding(24.dp)) {
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(Modifier.weight(0.8f), Alignment.Center) { ListeningBadge(ring, pulse, 190.dp, 96.dp, progress, analysing, onStop) }
                    Column(Modifier.weight(1.4f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(if (analysing) "Working out your chords" else if (mic != null) "Listening…" else "Listening…", fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, color = Cal.text, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(10.dp))
                        if (analysing) AnalysingBar() else if (mic != null) MicPanel(mic, 44.dp) else ListeningBars(phase, 56.dp)
                        Spacer(Modifier.height(10.dp))
                        Text(quip, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Cal.steel, textAlign = TextAlign.Center, minLines = 2)
                        if (onStop != null) Text("Press the microphone again to stop", fontSize = 13.sp, color = Cal.muted, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(onClick = onCancel, modifier = Modifier.width(180.dp).height(44.dp)) { Text("Cancel", fontSize = 16.sp) }
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    ListeningBadge(ring, pulse, 220.dp, 112.dp, progress, analysing, onStop)
                    Spacer(Modifier.height(20.dp))
                    Text(if (analysing) "Working out your chords" else if (mic != null) "Listening…" else "Listening…", fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold, color = Cal.text, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    if (analysing) AnalysingBar() else if (mic != null) MicPanel(mic, 64.dp) else ListeningBars(phase, 96.dp)
                    Spacer(Modifier.height(22.dp))
                    Text(quip, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Cal.steel, textAlign = TextAlign.Center, minLines = 2, modifier = Modifier.padding(horizontal = 12.dp))
                    if (onStop != null) Text("Press the microphone again to stop", fontSize = 14.sp, color = Cal.muted, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(26.dp))
                    OutlinedButton(onClick = onCancel, modifier = Modifier.width(180.dp).height(48.dp)) { Text("Cancel", fontSize = 16.sp) }
                }
            }
        }
    }
}

@Composable
private fun ListeningBadge(ring: Float, pulse: Float, size: androidx.compose.ui.unit.Dp, badge: androidx.compose.ui.unit.Dp, progress: Float? = null, wave: Boolean = false, onTap: (() -> Unit)? = null) {
    Box(Modifier.size(size), Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            if (progress != null) {                              // the countdown: a ring that empties as the microphone's time runs out
                val w = 9.dp.toPx(); val d = this.size.minDimension - w
                drawArc(Cal.cardActive, -90f, 360f, false, Offset(w / 2, w / 2), Size(d, d), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                val left = 1f - progress
                drawArc(if (left > 0.2f) Cal.steel else Color(0xFFB45309), -90f, 360f * left, false, Offset(w / 2, w / 2), Size(d, d), style = androidx.compose.ui.graphics.drawscope.Stroke(w, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
            if (progress == null) for (k in 0..2) {             // rings that spread out from the badge and fade
                val f = (ring + k / 3f) % 1f
                drawCircle((if (k == 1) GREEN else Cal.steel).copy(alpha = (1f - f) * 0.5f), this.size.minDimension / 2 * (0.5f + 0.5f * f), center, style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
            }
        }
        Box(Modifier.size(badge * 1.1f).scale(pulse).clip(androidx.compose.foundation.shape.CircleShape).background(Cal.steel).then(if (onTap != null) Modifier.clickable { onTap() } else Modifier), Alignment.Center) { if (wave) WaveGlyph(badge * 0.5f) else SvgIcon(listOf(IconOp("M12 3a3 3 0 00-3 3v6a3 3 0 006 0V6a3 3 0 00-3-3zM6 11a6 6 0 0012 0M12 17v4", stroke = Color.White, sw = 2f)), 24f, 24f, badge * 0.55f) }
    }
}

/** An old-school hi-fi graphic equaliser: stacked silver segments, each column dancing at its own pace. */
@Composable
private fun ListeningBars(phase: Float, height: androidx.compose.ui.unit.Dp) {
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val n = 18; val gap = 7.dp.toPx(); val bw = (size.width - gap * (n - 1)) / n
        val seg = 5.dp.toPx(); val sgap = 2.5.dp.toPx(); val rows = (size.height / (seg + sgap)).toInt().coerceAtLeast(2)
        for (i in 0 until n) {
            val k = 1 + i % 3
            val lvl = 0.12f + 0.88f * Math.abs(Math.sin((phase * k + i * 0.7f).toDouble())).toFloat()
            val lit = (lvl * rows).toInt().coerceIn(1, rows)
            val peak = ((lvl + 0.06f) * rows).toInt().coerceIn(1, rows)
            val x = i * (bw + gap)
            for (r in 0 until rows) {
                val y = size.height - (r + 1) * (seg + sgap) + sgap
                val f = r / (rows - 1f)                                  // 0 at the bottom, 1 at the top
                val on = r < lit || r == peak - 1
                val c = if (on) Color(0xFF7F8EA6).let { lo -> Color(lo.red + (0.97f - lo.red) * f, lo.green + (0.98f - lo.green) * f, lo.blue + (0.99f - lo.blue) * f) } else Cal.cardActive
                drawRoundRect(c, Offset(x, y), Size(bw, seg), CornerRadius(1.5.dp.toPx()))
            }
        }
    }
}


/** What the microphone is doing while a song is being recognised: how long it has been on, how long it may stay on, how loud the room is, and whether it has switched off to check. */
class MicState(val totalS: Int, val heardMs: Int, val level: Float, val checking: Boolean)

/** The seconds left, a live level meter that really follows the microphone, and a plain line saying when the microphone switches itself off. */
@Composable
private fun MicPanel(m: MicState, height: androidx.compose.ui.unit.Dp) {
    val left = if (m.checking) 0 else Math.ceil((m.totalS * 1000 - m.heardMs) / 1000.0).toInt().coerceIn(0, m.totalS)
    val hist = remember { FloatArray(24) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(m.heardMs, m.checking) { System.arraycopy(hist, 1, hist, 0, hist.size - 1); hist[hist.size - 1] = if (m.checking) 0f else m.level; tick++ }
    val quiet = !m.checking && m.heardMs > 4000 && hist.takeLast(30.coerceAtMost(hist.size)).max() < 0.12f
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(if (m.checking) "Checking…" else "$left", fontSize = if (m.checking) 30.sp else 44.sp, fontWeight = FontWeight.ExtraBold, color = if (left <= 5 && !m.checking) Color(0xFFB45309) else Color(0xFFF1F5F9))
            if (!m.checking) Text(" s left", fontSize = 18.sp, color = Cal.muted, modifier = Modifier.padding(bottom = 7.dp))
        }
        Text(if (m.checking) "The microphone is off now." else "Microphone on for ${m.totalS} s only", fontSize = 14.sp, lineHeight = 19.sp, color = Cal.muted, textAlign = TextAlign.Center)
        val ignore = tick
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val n = hist.size; val gap = 5.dp.toPx(); val bw = (size.width - gap * (n - 1)) / n
            val seg = 5.dp.toPx(); val sgap = 2.5.dp.toPx(); val rows = (size.height / (seg + sgap)).toInt().coerceAtLeast(2)
            for (i in 0 until n) {
                val lit = (hist[i] * rows).toInt().coerceIn(if (m.checking) 0 else 1, rows)
                val x = i * (bw + gap)
                for (r in 0 until rows) {
                    val y = size.height - (r + 1) * (seg + sgap) + sgap
                    val f = r / (rows - 1f)
                    val c = if (r < lit) (if (f > 0.8f) Color(0xFFFF5A4D) else if (f > 0.55f) Color(0xFFB45309) else Cal.good) else Cal.cardActive
                    drawRoundRect(c, Offset(x, y), Size(bw, seg), CornerRadius(1.5.dp.toPx()))
                }
            }
        }
        if (quiet) Text("Very quiet: move closer", fontSize = 14.sp, color = Color(0xFFB45309), textAlign = TextAlign.Center)
    }
}


/** The Recognise page before listening starts: the microphone stays off until the person presses the microphone. */
@Composable
fun RecogniseIdle(onStart: () -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.SolidColor(Cal.bg)).padding(28.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("Press the microphone to recognise a song that is already stored in the Chord-A-Licious song library", fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, color = Cal.text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(36.dp))
            Box(Modifier.size(220.dp), Alignment.Center) {
                Box(Modifier.size(220.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Cal.steel.copy(alpha = 0.12f)))
                Box(Modifier.size(168.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Cal.steel.copy(alpha = 0.18f)))
                Box(Modifier.size(124.dp).shadow(10.dp, androidx.compose.foundation.shape.CircleShape, spotColor = Cal.steel).clip(androidx.compose.foundation.shape.CircleShape).background(Cal.steel).clickable { onStart() }, Alignment.Center) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalGlyphInk provides Color.White) { GlowIcon(60.dp) { c, s -> MicGlyph(c, s) } }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("The microphone is off", fontSize = 14.sp, color = Cal.muted)
            Spacer(Modifier.height(36.dp))
            OutlinedButton(onClick = onClose, modifier = Modifier.width(180.dp).height(48.dp)) { Text("Close", fontSize = 16.sp) }
        }
    }
}
