// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject

/** One chord diagram as a small SVG picture, for the Chromecast's TV page (which only displays what it is sent). */
fun shapeSvg(shape: Shape?, left: Boolean, capo: Int): String {
    if (shape == null) return ""
    val sb = StringBuilder()
    if (shape.keys) {                                                    // keyboard: the pressed keys, lit
        val lo = shape.frets.min(); val start = (lo / 12) * 12
        val octs = if (shape.frets.max() - start >= 12) 2 else 1
        val whites = octs * 7 + 1
        val white = setOf(0, 2, 4, 5, 7, 9, 11)
        val kw = 98f / whites; val h = 60f
        sb.append("<svg xmlns='http://www.w3.org/2000/svg' width='98' height='60' viewBox='0 0 98 60'>")
        var wi = 0; val xs = HashMap<Int, Float>()
        for (m in start..start + octs * 12) if ((m % 12) in white) { xs[m] = wi * kw; wi++ }
        for (m in start..start + octs * 12) if ((m % 12) in white) {
            val on = m in shape.frets
            sb.append("<rect x='${xs[m]}' y='0' width='$kw' height='$h' fill='${if (on) "#38bdf8" else "#e2e8f0"}' stroke='#475569'/>")
        }
        for (m in start..start + octs * 12) if ((m % 12) !in white) {
            val on = m in shape.frets; val x = (xs[m - 1] ?: 0f) + kw * 0.68f
            sb.append("<rect x='$x' y='0' width='${kw * 0.64f}' height='${h * 0.62f}' fill='${if (on) "#38bdf8" else "#0f172a"}'/>")
        }
        return sb.append("</svg>").toString()
    }
    val n = shape.frets.size
    val played = shape.frets.filter { it > 0 }
    val base = if (played.isEmpty() || played.max() <= 5) 1 else played.min()
    val padL = 14f; val top = 22f; val gw = 70f; val rowH = 15f; val gh = rowH * 5
    val sx = gw / (n - 1); val w = 98f; val hh = top + gh + 16f
    fun xOf(s: Int) = padL + (if (left) n - 1 - s else s) * sx
    sb.append("<svg xmlns='http://www.w3.org/2000/svg' width='$w' height='$hh' viewBox='0 0 $w $hh'>")
    for (i in 0 until n) sb.append("<line x1='${padL + i * sx}' y1='$top' x2='${padL + i * sx}' y2='${top + gh}' stroke='#94a3b8' stroke-width='1.2'/>")
    for (r in 0..5) sb.append("<line x1='$padL' y1='${top + r * rowH}' x2='${padL + gw}' y2='${top + r * rowH}' stroke='${if (r == 0 && base == 1) "#f1f5f9" else "#64748b"}' stroke-width='${if (r == 0 && base == 1) 3 else 1}'/>")
    if (capo > 0) sb.append("<line x1='${padL - 1}' y1='$top' x2='${padL + gw + 1}' y2='$top' stroke='#fb923c' stroke-width='4.6' stroke-linecap='round'/>")
    for (s in 0 until n) {
        val fr = shape.frets[s]; val x = xOf(s)
        when {
            fr < 0 -> sb.append("<path d='M${x - 3} ${top - 12} l6 6 m0 -6 l-6 6' stroke='#cbd5e1' stroke-width='1.4' fill='none'/>")
            fr == 0 -> sb.append("<circle cx='$x' cy='${top - 9}' r='3.2' stroke='#cbd5e1' stroke-width='1.3' fill='none'/>")
            else -> { val row = fr - base; if (row in 0..4) sb.append("<circle cx='$x' cy='${top + (row + 0.5f) * rowH}' r='5.6' fill='#38bdf8'/>") }
        }
    }
    if (shape.barre && played.isNotEmpty()) {
        val m = played.min(); val ss = shape.frets.indices.filter { shape.frets[it] == m }
        if (ss.size >= 2) {
            val y = top + (m - base + 0.5f) * rowH
            sb.append("<line x1='${minOf(xOf(ss.min()), xOf(ss.max()))}' y1='$y' x2='${maxOf(xOf(ss.min()), xOf(ss.max()))}' y2='$y' stroke='#38bdf8' stroke-width='11' stroke-linecap='round'/>")
        }
    }
    val label = if (capo > 0 && base == 1) "capo $capo" else if (base > 1) "fret $base" else ""
    if (label.isNotEmpty()) sb.append("<text x='${w / 2}' y='${hh - 3}' fill='#cbd5e1' font-size='10' text-anchor='middle' font-family='sans-serif'>$label</text>")
    return sb.append("</svg>").toString()
}

/**
 * Keeps the Chromecast's TV page (the same one the website uses) up to date: the song's chords as pictures, the measure being played,
 * the lyric line and, for songs whose sound the server holds, the audio itself (the phone then goes quiet).
 * Songs played from a file kept only on this phone, and YouTube-linked songs, keep their sound on the phone.
 */
@Composable
fun CastSync(tv: CastTv?, api: Api, song: Song, names: List<String>, shapes: List<Shape?>, left: Boolean, capo: Int,
             cur: Int, playing: Boolean, pos: Double, speed: Float, lyric: String, shift: Int, localAudio: Boolean, beats: Int, onTvAudio: (Boolean) -> Unit) {
    if (tv == null) return
    val on = tv.connected
    val svgs = remember(names, shapes, left, capo) {
        val m = LinkedHashMap<String, String>()
        names.forEachIndexed { i, nm -> if (nm != "N.C." && nm !in m) m[nm] = shapeSvg(shapes.getOrNull(i), left, capo) }
        m
    }
    var tvAudio by remember { mutableStateOf(false) }
    LaunchedEffect(on, svgs, names, song.title) {
        if (!on) return@LaunchedEffect
        tv.send(JSONObject().put("type", "song").put("title", song.title).put("artist", song.artist).put("bars", JSONArray(names)).toString())
        svgs.entries.chunked(8).forEach { part ->
            val o = JSONObject(); part.forEach { o.put(it.key, it.value) }
            tv.send(JSONObject().put("type", "shapes").put("shapes", o).toString())
        }
    }
    LaunchedEffect(on, song.audioUrl, shift, localAudio) {
        if (on && !localAudio && song.audioUrl.isNotBlank()) {
            try {
                val url = api.castAudioLink(song.audioUrl.substringAfterLast('/'), shift)
                tv.send(JSONObject().put("type", "audio").put("url", url).toString()); tvAudio = true; onTvAudio(true)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { tvAudio = false; onTvAudio(false) }
        } else { if (on) tv.send(JSONObject().put("type", "audio").put("url", "").toString()); tvAudio = false; onTvAudio(false) }
    }
    LaunchedEffect(on, cur, playing, lyric, if (tvAudio) (pos * 2).toInt() else 0, speed, tvAudio, names, song.title, beats) {
        if (!on) return@LaunchedEffect
        val o = JSONObject().put("type", "pos").put("idx", cur.coerceAtLeast(0)).put("playing", playing).put("lyric", lyric).put("rate", speed.toDouble()).put("beats", if (playing) beats else 0)
        o.put("t", if (tvAudio) pos else JSONObject.NULL)
        tv.send(o.toString())
    }
    DisposableEffect(on) { onDispose { if (on) { tv.send(JSONObject().put("type", "stop").toString()); onTvAudio(false) } } }
}
