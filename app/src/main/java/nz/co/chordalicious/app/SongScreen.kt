// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import androidx.compose.foundation.shape.CircleShape
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.key
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import kotlin.math.absoluteValue
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.layout
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.activity.compose.rememberLauncherForActivityResult
import kotlinx.coroutines.withContext

private fun clock(sec: Double): String { val s = sec.toInt().coerceAtLeast(0); return "%d:%02d".format(s / 60, s % 60) }
/** Deeper analysis from a long-pressed measure is built but held back for 0.9.29 (needs more device testing). */
private const val DEEPER_ANALYSIS_ENABLED = true

private val PIE = listOf(Color(0xFF38BDF8), Color(0xFF19FF5C), Color(0xFFFBBF24), Color(0xFFA78BFA), Color(0xFFFB7185), Color(0xFF2DD4BF))

class Group(val first: Int, val last: Int, val label: String, val start: Double, val end: Double) { var span = 1; var keyTag: String? = null; var shown: String = label }

private class Slice(val name: String, val secs: Double, val plays: Int, val color: Color, val count: Int = 0)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(api: Api, songIn: Song, full: Boolean, queue: QueueCtl? = null, onHome: (String) -> Unit = {}, holdPlayback: Boolean = false, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // "Find different lyrics": lyrics the person picked for this song replace the ones the server matched
    var lyricsOv by remember(songIn) { mutableStateOf<List<Lyric>?>(null) }
    var linkOv by remember(songIn) { mutableStateOf<String?>(null) }                 // a YouTube link added by hand to a song that has none
    val song = (lyricsOv?.let { songIn.copy(lyrics = it) } ?: songIn).let { b -> linkOv?.let { b.copy(linkUrl = it) } ?: b }
    var addLinkDlg by remember { mutableStateOf(false) }
    var addLinkText by remember { mutableStateOf("") }
    var lyricFind by remember { mutableStateOf(false) }
    // "Add chords" shares one measure out between several chords: original bar index -> the chords (un-transposed) now in it
    val splits = remember { mutableStateMapOf<Int, List<String>>() }
    val bars: List<Bar> = remember(splits.toMap()) {
        val out = ArrayList<Bar>()
        song.bars.forEachIndexed { o, b ->
            val seq = splits[o]
            if (seq == null || seq.size < 2) { out += if (seq?.size == 1) b.copy(chord = seq[0], detail = seq[0]) else b; return@forEachIndexed }
            val end = if (b.end > b.start) b.end else song.bars.getOrNull(o + 1)?.start ?: b.start
            val len = (end - b.start) / seq.size
            seq.forEachIndexed { k, c -> out += Bar(b.num, c, c, b.start + k * len, b.start + (k + 1) * len) }
        }
        out
    }
    val origOf: List<Int> = remember(splits.toMap()) {
        val out = ArrayList<Int>()
        song.bars.forEachIndexed { o, _ -> repeat(maxOf(1, splits[o]?.size ?: 1)) { out += o } }
        out
    }
    // ---- playback
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var pos by remember { mutableStateOf(0.0) }
    var dur by remember { mutableStateOf(song.duration) }
    var dragging by remember { mutableStateOf(false) }
    var audioMsg by remember { mutableStateOf<String?>(if (song.audioUrl.isBlank() && song.localAudio.isBlank()) (if (song.linkUrl.contains("youtu")) "Audio source is from YouTube - Key adjustment is not possible" else if (song.linkUrl.isNotBlank()) "No audio in the app for this song (copyright). Press play to run the chords in time, and play along with your own copy." else "No audio for this song. Press play to run the chords in time.") else "Loading the audio…") }
    var loadedOnce by remember { mutableStateOf(false) }
    // A song with no audio in the app (copyright) can still be played through silently: the chords run in time so you can play along to your own music
    val silent = player == null && audioMsg != null && audioMsg != "Loading the audio…" && audioMsg != "Shifting the audio to the new key..."
    var silentWarn by remember { mutableStateOf(false) }
    var silentWarned by remember { mutableStateOf(false) }
    // Songs whose audio isn't kept (analysed from a YouTube link) can follow the song's own YouTube video: the chords run on the video's clock
    val ytId = remember(song.linkUrl) { Regex("(?:youtu\\.be/|[?&]v=|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})").find(song.linkUrl)?.groupValues?.get(1) }
    val ytMode = ytId != null && song.audioUrl.isBlank() && song.localAudio.isBlank()
    var favMenu by remember { mutableStateOf(false) }               // the star on a saved song: edit it or open another
    var favEdit by remember { mutableStateOf<Fav?>(null) }
    var ytWas by remember { mutableStateOf(false) }               // was the video playing when Hide / Show was pressed
    var ytKick by remember { mutableIntStateOf(0) }
    var ytPressAt by remember { mutableStateOf(0L) }; var ytRetryAt by remember { mutableStateOf(0L) }      // when Play was pressed: YouTube may take a few seconds to start, and the Play button must not flip back meanwhile
    var viaVideo by remember { mutableStateOf(ytMode) }            // a song from a YouTube link opens its video by itself
    var ytHidden by remember { mutableStateOf(false) }             // "Hide": the video window shrinks to a strip, the sound carries on
    var ytWeb by remember { mutableStateOf<android.webkit.WebView?>(null) }
    var ytReady by remember { mutableStateOf(false) }
    var ytErr by remember { mutableStateOf<String?>(null) }
    var ytOffset by remember { mutableStateOf(0.0) }           // nudge: the chords' clock against the video's, in seconds
    fun yt(js: String) { try { ytWeb?.evaluateJavascript(js, null) } catch (_: Exception) {} }
    var artBig by remember { mutableStateOf(false) }
    var counting by remember { mutableIntStateOf(0) }
    var bigShow by remember { mutableStateOf(false) }           // the big orange count-in number
    var countJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // ---- settings
    var speed by remember { mutableFloatStateOf(1f) }
    var volume by remember { mutableFloatStateOf(1f) }
    val audioMgr = remember { ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager }
    val sysMax = remember { audioMgr.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    val sysVolState = remember { mutableFloatStateOf(readSysVolume(audioMgr, sysMax)) }      // the sliders show and set the phone's own media volume
    val setSysVol: (Float) -> Unit = { v -> sysVolState.floatValue = writeSysVolume(audioMgr, sysMax, v) }
    var shift by remember { mutableIntStateOf(0) }
    val localAudio = song.localAudio.isNotBlank()                       // analysed on this phone: the key change is done by the player itself
    val pitchNow = if (localAudio) Math.pow(2.0, shift / 12.0).toFloat() else 1f
    var capo by remember { mutableIntStateOf(0) }
    var shapeNames by remember { mutableStateOf(false) }          // with a capo on: name chords by the shape fingered (G) rather than the chord that sounds (B)
    var left by remember { mutableStateOf(false) }
    var phrasing by remember { mutableStateOf(Phrasing.Open) }
    var countIn by remember { mutableStateOf(false) }
    var countBeats by remember { mutableIntStateOf(4) }       // 1..12
    var detailed by remember { mutableStateOf(false) }
    var simplify by remember { mutableStateOf(!full) }          // Free: always on
    var lyricMenu by remember { mutableStateOf(false) }                                // long-press on the lyrics box
    var hideLyrics by remember(song.title, song.artist) { mutableStateOf(false) }       // Hide lyrics only lasts for the song it was chosen on
    var favId by remember { mutableStateOf(song.favId) }           // set once this song is one of the person's Favourites

    // several different lyrics were found: the closest match is first and the person chooses
    var lyricChoices by remember { mutableStateOf<List<Api.LyricOption>?>(null) }
    lyricChoices?.let { choices ->
        AlertDialog(onDismissRequest = { lyricChoices = null },
            title = { Text("Choose the lyrics") },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${choices.size} different sets of lyrics were found, closest match first. Tap the one that fits this song.", fontSize = 13.sp, color = Cal.muted)
                choices.forEachIndexed { i, o ->
                    Column(Modifier.fillMaxWidth().border(1.dp, Cal.border, RoundedCornerShape(10.dp)).clickable {
                        lyricsOv = o.lines
                        if (favId.isNotBlank()) scope.launch { try { api.setFavLyrics(favId, o.artist, o.title, false) } catch (_: Exception) {} }
                        lyricChoices = null
                    }.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${o.artist.ifBlank { "Unknown artist" }} – ${o.title.ifBlank { "Untitled" }}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false))
                            if (i == 0 && o.exact) Text("Closest match", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFF04210F), modifier = Modifier.background(Color(0xFF22C55E), RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 1.dp))
                        }
                        val secs = Math.round(o.duration).toInt()
                        Text(listOf(o.album, "%d:%02d".format(secs / 60, secs % 60), "${o.lines.size} lines").filter { it.isNotBlank() }.joinToString("  ·  "), fontSize = 12.sp, color = Cal.muted)
                        Text("“" + o.lines.take(2).joinToString(" / ") { it.text } + "”", fontSize = 12.sp, color = Cal.muted, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                }
            } },
            confirmButton = { TextButton(onClick = { lyricChoices = null }) { Text("Cancel") } })
    }
    if (lyricFind) {
        var fa by remember { mutableStateOf(song.artist) }; var ft by remember { mutableStateOf(song.title) }
        var busy by remember { mutableStateOf(false) }; var fmsg by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { if (!busy) lyricFind = false },
            title = { Text("Find different lyrics") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Change the artist or title to look for other lyrics." + if (favId.isNotBlank()) " The lyrics you choose are remembered for this favourite, on the website too." else " Save the song to your favourites to keep your choice.", fontSize = 13.sp, color = Cal.muted)
                OutlinedTextField(fa, { fa = it }, label = { Text("Artist") }, singleLine = true, enabled = !busy)
                OutlinedTextField(ft, { ft = it }, label = { Text("Title") }, singleLine = true, enabled = !busy)
                if (fmsg.isNotBlank()) Text(fmsg, color = Cal.bad, fontSize = 13.sp)
            } },
            confirmButton = { TextButton(enabled = !busy && ft.isNotBlank(), onClick = {
                busy = true; fmsg = ""
                scope.launch {
                    try {
                        val cur = song.lyrics.joinToString("\n") { it.text }
                        val opts = api.findLyricOptions(fa.trim(), ft.trim(), song.duration).filter { o -> o.lines.joinToString("\n") { it.text } != cur }     // the lyrics already shown are not "different"
                        when {
                            opts.isEmpty() -> fmsg = if (cur.isBlank()) "No synced lyrics were found for that. Try another spelling or the song's more common title." else "No new lyrics were found. Try another spelling or the song's more common title."
                            opts.size == 1 -> { lyricsOv = opts[0].lines; if (favId.isNotBlank()) api.setFavLyrics(favId, opts[0].artist.ifBlank { fa.trim() }, opts[0].title.ifBlank { ft.trim() }, false); lyricFind = false }
                            else -> { lyricChoices = opts; lyricFind = false }
                        }
                    } catch (e: Exception) { fmsg = "Could not reach the lyrics search. Check the connection and try again." }
                    busy = false
                }
            }) { Text(if (busy) "Searching…" else "Search") } },
            dismissButton = { Row {
                TextButton(enabled = !busy, onClick = { lyricsOv = emptyList(); if (favId.isNotBlank()) scope.launch { try { api.setFavLyrics(favId, "", "", true) } catch (_: Exception) {} }; lyricFind = false }) { Text("No lyrics") }
                TextButton(enabled = !busy, onClick = { lyricFind = false }) { Text("Cancel") }
            } })
    }
    var favCat by remember { mutableStateOf(song.favCat) }
    var titleOv by remember { mutableStateOf<String?>(null) }
    var saveDlg by remember { mutableStateOf(false) }
    var dupHit by remember { mutableStateOf<Fav?>(null) }                 // a Favourite with this song's name that the new save could replace
    var dupDo by remember { mutableStateOf<((String) -> Unit)?>(null) }
    val templates = remember { mutableStateMapOf<String, Tpl>() }     // Pro: "use this fingering for every future song"
    var showTpl by remember { mutableStateOf(false) }
    LaunchedEffect(full) { if (full) try { templates.clear(); templates.putAll(api.templates()) } catch (_: Exception) {} }
    var printDlg by remember { mutableStateOf(false) }
    var printDiagrams by remember { mutableStateOf(true) }
    var printLyrics by remember { mutableStateOf(true) }
    var printCondensed by remember { mutableStateOf(false) }
    var printCols by remember { mutableIntStateOf(4) }
    var printing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveMsg by remember { mutableStateOf<String?>(null) }
    var instrument by remember { mutableStateOf("Guitar") }        // Pro: Bass, Ukulele, Banjo, Mandolin, Keys
    var tuning by remember { mutableStateOf("Standard") }          // Pro: the website's ten tunings
    var buskerShape by remember { mutableIntStateOf(0) }          // the chord shape under the busker grid: 0 = full, 1 = minimised, 2 = removed
    var busker by remember { mutableStateOf(false) }               // Busker mode: just the grid and a control bar
    var muted by remember { mutableStateOf(false) }
    val castTv = rememberCastTv()                                  // Play build: a Chromecast to show the chords (and play the sound) on a TV; null elsewhere
    var tvAudio by remember { mutableStateOf(false) }               // the TV is playing the song's sound, so this phone stays quiet
    // metronome (Pro)
    var metroOn by remember { mutableStateOf(false) }
    var metroCustom by remember { mutableStateOf<Int?>(null) }     // null = follow the song's own measures
    var metroVol by remember { mutableFloatStateOf(0.7f) }
    // Drag & Loop (Pro)
    var loopArmed by remember { mutableStateOf(false) }            // picking measures
    var loopAnchor by remember { mutableStateOf<Int?>(null) }      // first tapped box, waiting for the last
    var loopRange by remember { mutableStateOf<IntRange?>(null) }  // the boxes picked (box indexes)
    var loopOn by remember { mutableStateOf(false) }
    var slowArmed by remember { mutableStateOf(false) }            // picking measures to slow
    var slowSel by remember { mutableStateOf<Set<Int>>(emptySet()) }   // the boxes picked (box indexes)
    var slowMany by remember { mutableStateOf<List<Group>?>(null) }    // the speed box for the picked measures
    var loopStart by remember { mutableDoubleStateOf(0.0) }
    var loopEnd by remember { mutableDoubleStateOf(0.0) }
    val boxRects = remember { HashMap<Int, androidx.compose.ui.geometry.Rect>() }
    var gridOrigin by remember { mutableStateOf(Offset.Zero) }
    val slow = remember { mutableStateMapOf<Int, Float>() }      // first bar of a measure box -> slow factor
    var menuFor by remember { mutableStateOf<Int?>(null) }
    var slowFor by remember { mutableStateOf<Group?>(null) }
    // Deeper analysis (a second opinion from the server's other chord engine on the long-pressed measures)
    var deepBlocks by remember { mutableStateOf<List<IntRange>?>(null) }      // the stretches being checked; non-null while the Deeper analysis box is open
    var deepBusy by remember { mutableStateOf(false) }
    var deepErr by remember { mutableStateOf<String?>(null) }
    var deepProgress by remember { mutableStateOf("") }
    val deepMap = remember { mutableStateMapOf<Int, Api.DeepBar>() }          // measure -> what the second engine heard
    val deepPick = remember { mutableStateMapOf<Int, Boolean>() }
    val reviewed = remember { mutableStateMapOf<Int, Boolean>() }             // measures already checked with Deeper analysis: no longer flagged as suspect
    var slowVal by remember { mutableFloatStateOf(0.6f) }
    var art by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var showOptions by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var note by remember { mutableStateOf<String?>(null) }
    // ---- edits (stored as the un-transposed chord name)
    val edits = remember { mutableStateMapOf<Int, String>() }
    class Swap(val mode: Phrasing, val i: Int)
    val swapAll = remember { mutableStateMapOf<String, Swap>() }      // chord (un-transposed) -> the fingering chosen for every use of it
    val swapBar = remember { mutableStateMapOf<String, Swap>() }      // "measure|chord" -> the fingering chosen for that measure only
    var summaryEdits by remember { mutableIntStateOf(0) }
    var freeEdits by remember { mutableIntStateOf(0) }
    var editBar by remember { mutableStateOf<Int?>(null) }
    var magnify by remember { mutableStateOf<Pair<String, Shape?>?>(null) }      // double-tap a chord diagram (while the song is not playing) to see it large
    var editSound by remember { mutableStateOf<String?>(null) }
    val grid = rememberLazyGridState()
    LaunchedEffect(song.artUrl) { if (song.artUrl.isNotBlank()) art = api.loadArt(song.artUrl) }

    fun baseOf(i: Int): String { val b = edits[i] ?: (if (detailed) bars[i].detail ?: bars[i].chord else bars[i].chord); return if (simplify) b.substringBefore("/") else b }
    fun sound(i: Int) = transposeChord(baseOf(i), shift)
    val webInst = if (instrument == "Keys") "Keyboard" else instrument
    val tunName = if (instrument == "Guitar") tuning else "Standard"
    fun tplKey(base: String): String {                              // the same key the website uses, so templates follow the account
        val p = parseChord(base)
        val c = if (p == null) base else "${p.root}|" + (when (p.suffix) { "maj" -> ""; "min" -> "m"; else -> p.suffix }) + (p.bass?.let { "|$it" } ?: "")
        return "$webInst|$tunName|$c"
    }
    fun sigOf(sh: Shape) = (if (sh.keys) "K" else "F") + sh.frets.joinToString(",")
    fun saveTpl() { scope.launch { try { api.saveTemplates(templates.toMap()) } catch (e: ApiError) { note = e.msg } catch (_: Exception) {} } }
    fun label(i: Int) = transposeChord(sound(i), -capo, preferFlat = false)
    fun shown(i: Int, lab: String) = if (capo > 0 && !shapeNames) sound(i) else lab            // what is written on screen / in the PDF; the shape itself always follows label()
    // a fingering the player has chosen (for one measure, for every use of the chord, or a saved template)
    fun pinnedAt(i: Int, lab: String): Shape? {
        val k = baseOf(i); val sp = swapBar["${origOf.getOrElse(i) { i }}|$k"] ?: swapAll[k]
        if (sp != null) optionsIn(lab, tuning, instrument).firstOrNull { it.mode == sp.mode && it.i == sp.i }?.let { return it.shape }
        if (full) templates[tplKey(k)]?.let { t ->
            val os = optionsIn(lab, tuning, instrument)
            (os.firstOrNull { sigOf(it.shape) == t.sig } ?: os.firstOrNull { it.mode.name == t.mode && it.i == t.i })?.let { return it.shape }
        }
        return null
    }
    // the other fingerings are chosen so the hand moves as little as possible from chord to chord (the website's "shortest hop every time")
    val labelList = remember(bars, shift, capo, simplify, detailed, edits.entries.sumOf { it.key * 31 + it.value.hashCode() }) { bars.indices.map { label(it) } }
    val plan = remember(labelList, phrasing, tuning, instrument, swapBar.toMap(), swapAll.toMap(), templates.toMap(), full) {
        planShapes(labelList, phrasing, tuning, instrument) { i -> pinnedAt(i, labelList[i]) }
    }
    fun shapeAt(i: Int, lab: String): Shape? {
        pinnedAt(i, lab)?.let { return it }
        if (labelList.getOrNull(i) == lab) plan.getOrNull(i)?.let { return it }
        return shapeIn(lab, phrasing, tuning, instrument)
    }
    fun needPro(what: String) { note = "$what is part of Pro." }

    // ---- audio (reloaded when the key is shifted: the server makes the shifted copy)
    LaunchedEffect(song.audioUrl, song.localAudio, if (localAudio) 0 else shift) {
        if (song.audioUrl.isBlank() && !localAudio) return@LaunchedEffect
        val wasPlaying = playing; val at = pos
        try { player?.release() } catch (_: Exception) {}
        player = null; playing = false
        audioMsg = if (loadedOnce) "Shifting the audio to the new key..." else "Loading the audio…"
        try {
            val path = if (localAudio) song.localAudio else api.downloadAudio(song.audioUrl + if (shift != 0) "?shift=$shift" else "").absolutePath
            val mp = withContext(Dispatchers.IO) { MediaPlayer().apply { setDataSource(path); prepare() } }
            mp.setOnCompletionListener { playing = false; pos = 0.0; mp.seekTo(0); queue?.next?.invoke() }
            if (mp.duration > 0) dur = mp.duration / 1000.0
            mp.setVolume(volume, volume)
            if (at > 0) mp.seekTo((at * 1000).toInt())
            player = mp; audioMsg = null; loadedOnce = true
            if (wasPlaying) { mp.start(); try { mp.playbackParams = mp.playbackParams.setSpeed(speed).setPitch(pitchNow) } catch (_: Exception) {}; playing = true }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e                  // a newer key change replaced this load: not an error
        } catch (e: ApiError) { audioMsg = e.msg; if (shift != 0) shift = 0 }
        catch (e: Exception) { audioMsg = "Couldn't load the audio for playback." }
    }
    DisposableEffect(Unit) { onDispose { try { player?.release() } catch (_: Exception) {} } }
    LaunchedEffect(playing) {
        while (playing) {
            if (!dragging) {
                if (player != null) pos = player!!.currentPosition / 1000.0
                if (loopOn && loopEnd > loopStart && pos >= loopEnd) { player?.seekTo((loopStart * 1000).toInt()); pos = loopStart }   // back to the start of the loop
            }
            delay(if (loopOn) 40 else 100)
        }
    }
    LaunchedEffect(muted, volume, player, tvAudio) { val v = if (muted || tvAudio) 0f else volume; try { player?.setVolume(v, v) } catch (_: Exception) {} }
    val view = LocalView.current
    DisposableEffect(busker) { view.keepScreenOn = busker; onDispose { view.keepScreenOn = false } }

    val cur = bars.indexOfLast { it.start <= pos + 0.05 }.coerceAtLeast(0)   // the measure the song will play from, even before Play
    val keySegs = remember(edits.toMap(), detailed, simplify, bars) { keySegments(bars.indices.map { baseOf(it) }, song.key) }
    val keyStarts = keySegs.drop(1).map { it.start }.toSet()      // a key change always starts a new box, as on the website
    // repeated identical chords in a row share one box
    val groups = remember(edits.toMap(), shift, capo, shapeNames, detailed, simplify, bars, keySegs) {
        val out = ArrayList<Group>(); var i = 0
        while (i < bars.size) {
            val l = label(i); var j = i
            while (j + 1 < bars.size && label(j + 1) == l && (j + 1) !in keyStarts) j++
            val end = if (bars[j].end > bars[j].start) bars[j].end else bars.getOrNull(j + 1)?.start ?: bars[j].start
            out += Group(i, j, l, bars[i].start, end).also { g -> g.shown = shown(i, l); if (i in keyStarts) keySegs.firstOrNull { it.start == i }?.let { g.keyTag = "Key → " + keyName(it, shift) } }; i = j + 1
        }
        var col = 0
        out.forEach { g -> var sp = minOf(g.last - g.first + 1, 4); if (sp > 4 - col) sp = 4 - col; g.span = sp; col = (col + sp) % 4 }
        out
    }
    // A stretch of 4+ measures (10 s or more) holding one chord is often right, but sometimes the analysis simply missed the changes.
    // Those blocks are marked (the same rule as the website) and Deeper analysis can listen to them again.
    fun endOfBar(i: Int) = if (bars[i].end > bars[i].start) bars[i].end else (bars.getOrNull(i + 1)?.start ?: song.duration)
    fun chordKeyOf(i: Int): String { val b = edits[i] ?: bars[i].chord; val p = parseChord(b); return if (p == null) b else "${p.root}|${p.suffix}|${p.bass}" }
    val canDeepen = DEEPER_ANALYSIS_ENABLED && !song.recording && (song.audioUrl.isNotBlank() || song.localAudio.isNotBlank())      // no audio copy (the song plays from a link): nothing to analyse again
    val suspects: List<IntRange> = if (!canDeepen) emptyList() else run {      // songs that play from a link keep no audio, so nothing can be re-analysed
        edits.size; reviewed.size                                                       // read so this recalculates when either changes
        val out = ArrayList<IntRange>(); var i = 0
        fun single(k: Int) = (splits[origOf.getOrElse(k) { k }]?.size ?: 1) < 2 && (edits[k] ?: bars[k].chord) != "N.C."
        while (i < bars.size) {
            if (!single(i)) { i++; continue }
            val key = chordKeyOf(i); var j = i
            while (j + 1 < bars.size && single(j + 1) && chordKeyOf(j + 1) == key) j++
            val dur = endOfBar(j) - bars[i].start
            val allDone = (i..j).all { it in edits || reviewed[it] == true }
            if (j - i + 1 >= 4 && dur >= 10.0 && !allDone) out += i..j
            i = j + 1
        }
        out
    }
    fun runDeep(blocks: List<IntRange>) {
        deepBlocks = blocks; deepMap.clear(); deepPick.clear(); deepErr = null; deepBusy = true; deepProgress = ""
        scope.launch {
            try {
                val flats = Regex("^[A-G]b").containsMatchIn(song.key.removePrefix("Key:").trim())
                blocks.forEachIndexed { n, blk ->
                    if (blocks.size > 1) deepProgress = "Block ${n + 1} of ${blocks.size}"
                    var a = blk.first
                    while (a <= blk.last) {                                              // the server takes up to about 110 s at a time
                        var b = a
                        while (b < blk.last && endOfBar(b + 1) - bars[a].start <= 100.0) b++
                        val res = api.deepSection(song, bars, a, b, flats, detailed)
                        res.forEachIndexed { k, d -> deepMap[a + k] = d; deepPick[a + k] = transposeChord(d.chord, shift) != sound(a + k) }
                        a = b + 1
                    }
                }
                if (deepMap.keys.none { k -> deepPick[k] == true }) blocks.forEach { r -> r.forEach { reviewed[it] = true } }     // the second listen agrees: nothing to flag any more
            } catch (e: ApiError) { deepErr = e.msg } catch (e: Exception) { deepErr = "Couldn't reach the server. Check your connection and try again." }
            deepBusy = false
        }
    }
    val curG = if (cur < 0) -1 else groups.indexOfFirst { cur in it.first..it.last }
    // keep the measure being played fully in view: with a tall grid show a little history above it, with a short one (landscape busker) put it at the top
    suspend fun showCurrent(animate: Boolean) {
        if (curG < 0) return
        val info = grid.layoutInfo
        val vis = info.visibleItemsInfo
        val sz = vis.firstOrNull()?.size?.height ?: 0
        val top = if (sz > 0 && info.viewportSize.height >= sz * 3) (curG - 3).coerceAtLeast(0) else curG
        val me = vis.firstOrNull { it.index == curG }
        val fine = me != null && me.offset.y >= 0 && me.offset.y + me.size.height <= info.viewportEndOffset - info.afterContentPadding
        if (animate) { if (!fine || top != grid.firstVisibleItemIndex) grid.animateScrollToItem(top) } else if (!fine) grid.scrollToItem(top)
    }
    LaunchedEffect(curG) { if (playing && curG >= 0) showCurrent(true) }
    val orient = androidx.compose.ui.platform.LocalConfiguration.current.orientation
    LaunchedEffect(orient, busker, buskerShape) { delay(250); showCurrent(false) }          // after a turn of the phone, re-centre on the measure being played
    // the key playing right now (it changes where the song modulates); amber when it differs from the starting key
    val keyIdx = keySegs.indexOfLast { it.start <= maxOf(cur, 0) }.coerceAtLeast(0)
    val keyNow = keySegs.getOrNull(keyIdx)?.let { keyName(it, shift) } ?: if (song.key.isNotBlank()) transposeKey(song.key, shift) else ""
    val keyChanged = keySegs.size > 1 && keySegs[keyIdx].let { it.tonic != keySegs[0].tonic || it.minor != keySegs[0].minor }
    val effSpeed = speed * (slow[groups.getOrNull(curG)?.first] ?: 1f)
    LaunchedEffect(effSpeed, viaVideo, ytReady) { if (viaVideo && ytReady) yt("calPlayer.setPlaybackRate(${effSpeed.coerceIn(0.25f, 2f)})") }
    LaunchedEffect(muted, volume, viaVideo, ytReady) { if (viaVideo && ytReady) yt("calPlayer.setVolume(${if (muted) 0 else (volume * 100).toInt()})") }
    LaunchedEffect(playing, silent, viaVideo) {                              // no audio: a clock stands in for the music
        if (!playing || !silent || viaVideo) return@LaunchedEffect
        var t0 = System.nanoTime()
        while (playing) {
            delay(30)
            val t1 = System.nanoTime(); val dt = (t1 - t0) / 1e9; t0 = t1
            if (!dragging) {
                pos += dt * effSpeed
                if (loopOn && loopEnd > loopStart && pos >= loopEnd) pos = loopStart
                if (dur > 0 && pos >= dur) { playing = false; pos = 0.0; queue?.next?.invoke() }
            }
        }
    }
    // beats until the chord changes
    val beatsLeft: Int? = run {
        if (!playing || cur < 0 || song.bpm <= 0) return@run null
        val l = label(cur); var j = cur + 1
        while (j < bars.size && label(j) == l) j++
        val next = if (j < bars.size) bars[j].start else dur
        Math.ceil((next - pos) * song.bpm / 60.0).toInt().coerceAtLeast(1)
    }
    val lyricNow = if (pos <= 0.0 && !playing) -1 else song.lyrics.indexOfLast { it.t <= pos }
    val castNames = remember(labelList, capo, shapeNames) { bars.indices.map { shown(it, labelList[it]) } }
    val castShapes = remember(plan) { plan.toList() }
    CastSync(castTv, api, song, castNames, castShapes, left, capo, cur, playing, pos, effSpeed, if (hideLyrics) "" else (song.lyrics.getOrNull(lyricNow)?.text ?: ""), shift, localAudio, beatsLeft ?: 0) { tvAudio = it }

    fun seek(sec: Double) {
        pos = sec.coerceIn(0.0, dur); player?.seekTo((pos * 1000).toInt())
        if (viaVideo) yt("calPlayer.seekTo(${(pos - ytOffset).coerceAtLeast(0.0)}, true)")
        val gi = groups.indexOfLast { it.start <= pos + 0.05 }.coerceAtLeast(0)
        scope.launch { grid.animateScrollToItem((gi - 3).coerceAtLeast(0)) }
    }
    fun applySpeed() { player?.let { try { it.playbackParams = it.playbackParams.setSpeed(effSpeed).setPitch(pitchNow) } catch (_: Exception) {} } }
    LaunchedEffect(effSpeed) { if (playing) applySpeed() }
    LaunchedEffect(shift) { if (playing && localAudio) applySpeed() }

    // ---- the Tasty-O-Meter / chord summary (seconds per chord, as on the website)
    val slices = remember(edits.toMap(), shift, detailed, simplify, bars) {
        val secs = LinkedHashMap<String, Double>(); val plays = HashMap<String, Int>(); var prev: String? = null
        for (i in bars.indices) {
            val n = sound(i); if (n == "N.C." || n.isBlank()) continue
            if (n != prev) plays[n] = (plays[n] ?: 0) + 1
            prev = n
            val d = (bars[i].end - bars[i].start).coerceAtLeast(0.0)
            secs[n] = (secs[n] ?: 0.0) + d
        }
        var rows = secs.entries.sortedByDescending { it.value }.map { Triple(it.key, it.value, plays[it.key] ?: 0) }
        val out = ArrayList<Slice>(); var pi = 0
        if (rows.size > 6) {
            rows.take(5).forEach { out += Slice(it.first, it.second, it.third, PIE[pi++ % PIE.size]) }
            val rest = rows.drop(5); out += Slice("Other", rest.sumOf { it.second }, rest.sumOf { it.third }, Color(0xFF475569), rest.size)
        } else rows.forEach { out += Slice(it.first, it.second, it.third, PIE[pi++ % PIE.size]) }
        out
    }

    fun editGroup(g: Group, name: String) {
        for (i in g.first..g.last) edits[i] = transposeChord(name, -shift)
        freeEdits++
    }
    fun setSlow(g: Group, f: Float?) {
        if (f == null) { slow.remove(g.first); return }
        if (!full && slow.isNotEmpty() && g.first !in slow) { needPro("Slowing more than one measure per song"); return }
        slow[g.first] = f
    }
    fun setSlowMany(list: List<Group>, f: Float?) {
        if (f == null) { list.forEach { slow.remove(it.first) }; return }
        if (!full && (slow.keys + list.map { it.first }).size > 1) { needPro("Slowing more than one measure per song"); return }
        list.forEach { slow[it.first] = f }
    }
    fun prevBar() { seek(bars[((if (cur < 0) 0 else cur) - 1).coerceAtLeast(0)].start) }
    fun nextBar() { seek(bars[((if (cur < 0) -1 else cur) + 1).coerceAtMost(bars.size - 1)].start) }
    fun click() = Thread {                     // the website's metronome click: 1175 Hz square wave, 45 ms
        try {
            val sr = 44100; val n = sr * 60 / 1000
            val buf = ShortArray(n) { i -> val t = i.toDouble() / sr; val env = if (t < 0.002) t / 0.002 else Math.exp(-(t - 0.002) / 0.0095)
                ((if (Math.sin(2 * Math.PI * 1175 * t) >= 0) 1.0 else -1.0) * env * 0.6 * 32767 * 0.5).toInt().toShort() }
            val tr = android.media.AudioTrack.Builder()
                .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(android.media.AudioFormat.Builder().setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(n * 2).setTransferMode(android.media.AudioTrack.MODE_STATIC).build()
            tr.write(buf, 0, n); tr.play(); Thread.sleep(120); tr.release()
        } catch (_: Exception) {}
    }.start()
    // ---- metronome: the website's click, locked to the song's playback position
    val metroTrack = remember {
        try {
            val sr = 44100; val n = sr * 60 / 1000
            val buf = ShortArray(n) { i -> val t = i.toDouble() / sr; val env = if (t < 0.002) t / 0.002 else Math.exp(-(t - 0.002) / 0.0095)
                ((if (Math.sin(2 * Math.PI * 1175 * t) >= 0) 1.0 else -1.0) * env * 0.6 * 32767 * 0.5).toInt().toShort() }
            android.media.AudioTrack.Builder()
                .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(android.media.AudioFormat.Builder().setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sr).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(n * 2).setTransferMode(android.media.AudioTrack.MODE_STATIC).build().also { it.write(buf, 0, n) }
        } catch (_: Exception) { null }
    }
    DisposableEffect(Unit) { onDispose { try { metroTrack?.release() } catch (_: Exception) {} } }
    fun metroPlay() { try { metroTrack?.let { it.setVolume(metroVol); it.stop(); it.reloadStaticData(); it.play() } } catch (_: Exception) {} }
    val beatTimes: DoubleArray = remember(song.bars, metroCustom, dur) {
        val out = ArrayList<Double>()
        if (song.bars.isEmpty() || song.bpm <= 0) return@remember DoubleArray(0)
        val cb = metroCustom
        if (cb == null) song.bars.forEachIndexed { o, b ->
            val end = if (b.end > b.start) b.end else song.bars.getOrNull(o + 1)?.start ?: dur
            val d = end - b.start
            if (d > 0) { val nb = Math.round(d * song.bpm / 60.0).toInt().coerceIn(1, 12); val len = d / nb; for (q in 0 until nb) out += b.start + q * len }
        } else { val a0 = song.bars[0].start; val step = 60.0 / cb; var k = 0; while (a0 + k * step < dur) { out += a0 + k * step; k++ } }
        out.toDoubleArray()
    }
    LaunchedEffect(playing, metroOn, beatTimes, effSpeed) {
        if (!playing || !metroOn) return@LaunchedEffect
        var last = (if (player != null) player!!.currentPosition / 1000.0 else pos) - 0.02
        while (true) {
            val mp = player
            if (mp == null && !silent) break
            val t = if (mp != null) mp.currentPosition / 1000.0 else pos
            if (t < last - 0.3) last = t - 0.02                       // the song was moved: start again from here
            val upto = t + 0.03 * effSpeed
            for (b in beatTimes) if (b > last + 1e-6 && b <= upto) metroPlay()
            if (upto > last) last = upto
            delay(8)
        }
    }
    fun toggleSlow() {
        if (slowArmed) {
            if (slowSel.isEmpty()) { slowArmed = false }                                  // nothing picked: the clock just closes the picking
            else { val ls = slowSel.sorted().mapNotNull { groups.getOrNull(it) }; slowVal = slow[ls.first().first] ?: 0.6f; slowMany = ls }       // the speed box for the measures picked
        } else { loopArmed = false; loopAnchor = null; if (!loopOn) loopRange = null; slowArmed = true; slowSel = emptySet() }
    }
    fun toggleLoop() {
        slowArmed = false; slowSel = emptySet()
        if (loopOn || loopArmed) { loopOn = false; loopArmed = false; loopAnchor = null; loopRange = null }
        else { loopArmed = true; loopAnchor = null; loopRange = null }
    }
    fun togglePlay() {
        val mp = player
        if (mp == null && !silent) return
        if (viaVideo && !ytReady) return
        if (mp == null && !viaVideo && !playing && counting == 0 && !silentWarned) { silentWarn = true; return }      // first play without audio: explain why first
        if (counting > 0) { countJob?.cancel(); counting = 0; bigShow = false }
        else if (playing) { mp?.pause(); if (viaVideo) yt("calPlayer.pauseVideo()"); ytPressAt = 0L; playing = false }
        else countJob = scope.launch {
            if (countIn && song.bpm > 0) {
                val gap = (60000.0 / (song.bpm * speed)).toLong()
                for (n in 1..countBeats) { counting = n; bigShow = true; click(); delay(minOf(400L, (gap * 0.7).toLong())); bigShow = false; delay((gap - minOf(400L, (gap * 0.7).toLong())).coerceAtLeast(0)) }
                counting = 0
            }
            if (mp != null) { mp.start(); applySpeed() }
            if (viaVideo) { ytPressAt = android.os.SystemClock.elapsedRealtime(); yt("calPlayer.unmute();calPlayer.playVideo()") }
            playing = true
        }
    }

    LaunchedEffect(holdPlayback) { if (holdPlayback && playing) togglePlay() }                  // Favourites or Playlists is open over this screen: stop the music
    var autoStarted by remember { mutableStateOf(false) }
    LaunchedEffect(player) { if (queue != null && player != null && !autoStarted) { autoStarted = true; togglePlay() } }          // a playlist plays each song straight away
    val headerBlock: @Composable (Boolean) -> Unit = { compact ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                art?.let { Image(it.asImageBitmap(), "Album art", Modifier.size(if (compact) 32.dp else 38.dp).clip(RoundedCornerShape(8.dp)).clickable { artBig = true }) }
                Column(Modifier.weight(1f)) {
                    Text(titleOv ?: song.title, fontSize = if (compact) 14.sp else 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, lineHeight = if (compact) 16.sp else 18.sp, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)   // a long title wraps to a second line instead of being cut off
                    if (song.artist.isNotBlank()) Text(song.artist, color = Cal.muted, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            val shareClick: () -> Unit = {
                if (favId.isEmpty()) { note = "Save this song to Favourites first, then you can share it." }
                else scope.launch {
                    try {
                        val url = api.makeLink(favId)
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_SUBJECT, (titleOv ?: song.title) + " on Chord-A-Licious")
                            .putExtra(android.content.Intent.EXTRA_TEXT, "Play along with the chords for " + (titleOv ?: song.title) + (if (song.artist.isNotBlank()) " by " + song.artist else "") + ": " + url)
                        ctx.startActivity(android.content.Intent.createChooser(send, "Share this song").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: ApiError) { note = e.msg } catch (e: Exception) { note = "Couldn't make a share link: " + (e.message ?: e.javaClass.simpleName) }
                }
            }
            // the carousel under the title: swipe sideways for the quick ways to another song
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip3D("Home", { onBack() }, Color(0xFF7E57C2), Color(0xFFE3D9F7), icon = ICON_HOME.map { IconOp(it.d, it.fill, Cal.text, it.sw) })
                Chip3D("Playlists", { onHome("playlists") }, Color(0xFF00897B), Color(0xFFCDEDE8), icon = listOf(IconOp("M9 18V5l11-2v13M9 18a3 3 0 11-6 0 3 3 0 016 0zM20 16a3 3 0 11-6 0 3 3 0 016 0z", stroke = Cal.text, sw = 1.8f)))
                Chip3D("Files", { onHome("file") }, Color(0xFF1E88E5), Color(0xFFD3E6FA), icon = listOf(IconOp("M3 7a2 2 0 012-2h4l2 2h8a2 2 0 012 2v8a2 2 0 01-2 2H5a2 2 0 01-2-2z", stroke = Cal.text, sw = 1.8f)))
                Chip3D(if (favId.isEmpty()) "Favourite" else "Saved", { if (favId.isEmpty()) saveDlg = true else favMenu = true }, Color(0xFFD81B60), Color(0xFFFAD4E2), icon = starIconOps(favId.isNotEmpty()))
                Chip3D("Share", shareClick, Color(0xFFEF8A17), Color(0xFFFFE2B8), icon = listOf(IconOp("M12 3v12M7 8l5-5 5 5M5 14v5a2 2 0 002 2h10a2 2 0 002-2v-5", stroke = Cal.text, sw = 1.8f)))
                Chip3D("Print/PDF", { if (!printing) printDlg = true }, Color(0xFF43A047), Color(0xFFD6EFD2), icon = ICON_PRINT.map { IconOp(it.d, it.fill, if (it.fill == null) Cal.text else it.stroke, it.sw) })
                CastButton(castTv, Modifier.size(44.dp))
            }
            }
    }
    val lyricsBlock: @Composable (Boolean, Boolean) -> Unit = { compact, fill ->
        Row(if (fill) Modifier.fillMaxSize() else Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
            Box(if (fill) Modifier.weight(1f).fillMaxHeight() else Modifier.weight(1f)) {
            // lyrics stay stuck at the top, as on the website
            if (!hideLyrics) Panel((if (fill) Modifier.fillMaxSize() else Modifier.fillMaxWidth().heightIn(min = if (compact) 36.dp else 40.dp))
                .combinedClickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = {}, onLongClick = { if (song.lyrics.isEmpty() && !song.recording) lyricFind = true else lyricMenu = true }), pad = 7.dp, space = 1.dp) {
                if (counting > 0) Text("$counting", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Cal.steel, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                else if (song.lyrics.isNotEmpty()) {
                    AutoFitLine(if (lyricNow >= 0) song.lyrics[lyricNow].text else "♪", if (compact) 13f else 14f, minSp = 8f)
                    Text(nextLyricText(song, lyricNow), fontSize = if (compact) 10.sp else 11.sp, color = Cal.muted, maxLines = 1)
                } else Text(if (song.recording) "No synced lyrics for this song." else "No synced lyrics for this song. Press and hold here to search for them.", color = Cal.muted, fontSize = 13.sp)
            } else if (counting > 0) Text("$counting", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Cal.steel, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            DropdownMenu(expanded = lyricMenu, onDismissRequest = { lyricMenu = false }) {                  // press and hold the lyrics: the same two choices as in Play settings
                if (!song.recording) DropdownMenuItem(text = { Text("Find different lyrics") }, onClick = { lyricMenu = false; lyricFind = true })
                DropdownMenuItem(text = { Text(if (hideLyrics) "Show lyrics" else "Hide lyrics") }, onClick = { lyricMenu = false; hideLyrics = !hideLyrics })
            }
            }
        }
    }
    val chordsBlock: @Composable (Boolean) -> Unit = { compact ->
        // chord carousel: a pager of the song's chords. The playing one is big, in the middle, with a silver glow; the ones either side
        // are smaller. Swipe, or tap a neighbour, to go there (the song follows); while it plays the carousel glides along by itself.
        val segs = ArrayList<Int>().also { l -> var last = ""; for (i in bars.indices) { val n = label(i); if (i == 0 || n != last) l.add(i); last = n } }
        val playSeg = segs.indexOfLast { it <= cur }.coerceAtLeast(0)
        if (segs.isNotEmpty()) {
                        val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = playSeg, pageCount = { segs.size })
            val dragged by pager.interactionSource.collectIsDraggedAsState()
            var userMoved by remember { mutableStateOf(false) }
            LaunchedEffect(dragged) { if (dragged) userMoved = true }
            // the song moved on (playing, or a measure was tapped): glide the carousel to the chord now playing
            LaunchedEffect(playSeg) {
                if (!pager.isScrollInProgress && pager.currentPage != playSeg) pager.animateScrollToPage(playSeg, animationSpec = tween(450, easing = FastOutSlowInEasing))
            }
            // the user settled on another chord: the song follows
            LaunchedEffect(pager.settledPage) {
                if (userMoved) {
                    userMoved = false
                    val t = segs.getOrNull(pager.settledPage)
                    if (t != null && pager.settledPage != playSeg) seek(bars[t].start)
                }
            }
            val frame = RoundedCornerShape(12.dp)
            BoxWithConstraints(Modifier.fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = if (compact) 700.dp else 372.dp).clip(frame).background(Cal.panel).padding(vertical = if (compact) 4.dp else 6.dp)) {
                val cw = if (compact) ((maxWidth - 8.dp) / 3).coerceAtMost(150.dp) else 116.dp          // landscape: exactly three chords across the width of the plates below
                val side = ((maxWidth - cw) / 2).coerceAtLeast(0.dp)
                androidx.compose.foundation.pager.HorizontalPager(pager, contentPadding = PaddingValues(horizontal = side),
                    pageSize = androidx.compose.foundation.pager.PageSize.Fixed(cw), key = { it }, verticalAlignment = Alignment.CenterVertically) { page ->
                    val first = segs[page]; val isNow = page == playSeg
                    val bi = if (isNow) cur else first
                    val name = label(bi)
                    val gs = RoundedCornerShape(12.dp)
                    Box(Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                        .graphicsLayer {
                            val off = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceAtMost(1f)
                            val ahead = page > playSeg                                     // the chord coming up stays big and bright so it can be learnt in advance
                            val sc = 1f - (if (ahead) 0.12f else 0.3f) * off; scaleX = sc; scaleY = sc; alpha = 1f - (if (ahead) 0.05f else 0.45f) * off
                                            rotationZ = if (page % 2 == 0) -3f else 3f                       // the cards lean left, right, left, right: a little dance as the song plays
                            shadowElevation = 14.dp.toPx() * (1f - off); shape = RoundedCornerShape(16.dp); clip = false; spotShadowColor = Cal.steel; ambientShadowColor = Cal.steel
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.5f)
                        }
                        .drawBehind {                                        // the silver frame fades in as this page reaches the middle
                            val off = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceAtMost(1f)
                            val a = 1f - off; val r = CornerRadius(12.dp.toPx())
                            drawRoundRect(Color.White, cornerRadius = r, alpha = a)
                            drawCircle(Cal.steel.copy(alpha = 0.12f * a), size.width * 0.75f, Offset(size.width * 1.0f, size.height * 1.0f))
                            drawCircle(Cal.steel.copy(alpha = 0.10f * a), size.width * 0.45f, Offset(size.width * 1.0f, size.height * 1.0f))
                            drawRoundRect(Cal.steel, cornerRadius = r, alpha = a, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                        }
                        .clip(gs)
                        .combinedClickable(onClick = { if (!isNow) seek(bars[first].start) }, onLongClick = { editBar = bi }, onDoubleClick = { if (!playing) magnify = shown(bi, name) to shapeAt(bi, name) })
                        .padding(horizontal = 6.dp, vertical = 3.dp), Alignment.Center) {
                        // the same room above and below every diagram (the NEXT tag lives in the room above), so each one sits in the middle of the carousel
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.height(13.dp), Alignment.Center) { if (page == playSeg + 1) Text("NEXT", fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.ExtraBold, color = Cal.steel, letterSpacing = 1.sp, modifier = Modifier.wrapContentHeight(Alignment.CenterVertically, unbounded = true)) }
                            ChordDiagram(shown(bi, name), shapeAt(bi, name), left, width = cw - 20.dp, highlight = isNow, beats = if (isNow) beatsLeft else null, capo = capo, dim = page < playSeg, bold = true)
                            Spacer(Modifier.height(13.dp))
                        }
                    }
                }
            }
        }
    }
    val gridBlock: @Composable (Modifier) -> Unit = { gm ->
            LazyVerticalGrid(GridCells.Fixed(4), state = grid, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = gm.onGloballyPositioned { gridOrigin = it.positionInRoot() }.pointerInput(slowArmed, groups) {
                    if (!slowArmed) return@pointerInput
                    fun hit(p: Offset): Int { val r = p + gridOrigin; return boxRects.entries.firstOrNull { it.value.contains(r) }?.key ?: -1 }
                    awaitEachGesture {                                         // tap measures to pick or drop them, or drag across a run of them
                        val down = awaitFirstDown(pass = PointerEventPass.Initial); down.consume()
                        val a = hit(down.position); var b = a; var moved = false
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial); val ch = ev.changes.first(); ch.consume()
                            val h = hit(ch.position); if (h >= 0 && h != b) { b = h; moved = true }
                            if (!ch.pressed) break
                        }
                        if (a < 0) return@awaitEachGesture
                        slowSel = if (!moved || a == b) { if (a in slowSel) slowSel - a else slowSel + a } else slowSel + (minOf(a, b)..maxOf(a, b))
                    }
                }.pointerInput(loopArmed, groups) {
                    if (!loopArmed) return@pointerInput
                    fun hit(p: Offset): Int { val r = p + gridOrigin; return boxRects.entries.firstOrNull { it.value.contains(r) }?.key ?: -1 }
                    awaitEachGesture {                                         // drag across the measures to loop them, or tap the first and the last
                        val down = awaitFirstDown(pass = PointerEventPass.Initial); down.consume()
                        val a = hit(down.position); var b = a
                        if (a >= 0) loopRange = a..a
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial); val ch = ev.changes.first(); ch.consume()
                            val h = hit(ch.position); if (h >= 0) b = h
                            if (a >= 0 && b >= 0) loopRange = minOf(a, b)..maxOf(a, b)
                            if (!ch.pressed) break
                        }
                        if (a < 0) return@awaitEachGesture
                        var lo = minOf(a, b); var hi = maxOf(a, b)
                        val anchor = loopAnchor
                        if (lo == hi) {                                            // a tap: the first one marks the start, the second one the end (the same box twice loops that box)
                            if (anchor == null) { loopAnchor = a; loopRange = a..a; note = "Now tap the last measure of the loop."; return@awaitEachGesture }
                            lo = minOf(anchor, a); hi = maxOf(anchor, a)
                        }
                        if (groups[hi].last - groups[lo].first + 1 < 2) { loopRange = lo..lo; loopAnchor = a; note = "Pick at least two measures."; return@awaitEachGesture }
                        loopStart = groups[lo].start; loopEnd = groups[hi].end; loopRange = lo..hi; loopOn = true; loopArmed = false; loopAnchor = null; note = null
                        seek(loopStart)
                    }
                }) {
                items(groups.size, span = { gi -> GridItemSpan(groups[gi].span) }) { gi ->
                    val g = groups[gi]; val shape = RoundedCornerShape(10.dp); val on = gi == curG
                    val inLoop = loopRange?.let { gi in it } == true
                    val inSlow = gi in slowSel
                    DisposableEffect(gi) { onDispose { boxRects.remove(gi) } }
                    val edited = (g.first..g.last).any { it in edits }
                    val sus = suspects.any { it.first <= g.last && it.last >= g.first }
                    val frac = if (on) ((pos - g.start) / (g.end - g.start).coerceAtLeast(0.1)).toFloat().coerceIn(0f, 1f) else 0f
                    Box(Modifier.fillMaxWidth().onGloballyPositioned { boxRects[gi] = it.boundsInRoot() }.clip(shape).background(boxBrush(if (inLoop) Color(0xFFFFF1C9) else if (inSlow) Color(0xFFFFDADA) else if (sus) Color(0xFFFFF4D6) else Cal.card))
                        .drawBehind { boxRelief(gi, if (inLoop || inSlow || sus) Color(0xFFB45309) else Cal.steel) }
                        .then(if (sus) Modifier.drawBehind { drawLine(Color(0x8CFBBF24), Offset(0f, size.height - 2.dp.toPx()), Offset(size.width, size.height - 2.dp.toPx()), 4.dp.toPx()) } else Modifier)
                        .then(if (on) Modifier.drawBehind {            // playing: the silver wipe and ONE silver border, both over the whole box
                            val x = size.width * frac
                            drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Cal.steel.copy(alpha = 0.18f), Cal.steel.copy(alpha = 0.40f)), 0f, maxOf(x, 1f)), Offset.Zero, Size(x, size.height))
                            drawLine(Cal.steel.copy(alpha = 0.2f), Offset(x, 0f), Offset(x, size.height), 10f)
                            drawLine(Cal.steel, Offset(x, 0f), Offset(x, size.height), 3f)
                            val spread = size.width * 0.5f; val w = 2.dp.toPx()
                            val glow = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Cal.steel, Cal.steel), x - spread, x + spread)
                            drawRoundRect(glow, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), CornerRadius(10.dp.toPx() - w / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
                        } else Modifier.border(if (inLoop || inSlow || g.keyTag != null) 2.dp else 1.dp, if (inLoop) Color(0xFFFBBF24) else if (inSlow) Color(0xFFF87171) else if (g.keyTag != null) Color(0xFF1E88E5) else if (edited) Cal.good else Cal.border, shape))
                        .combinedClickable(onClick = { if (player != null) seek(g.start) }, onLongClick = { editBar = g.first })
                        .padding(vertical = if (busker) 22.dp else 10.dp, horizontal = 4.dp), Alignment.Center) {
                        Text(androidx.compose.ui.text.buildAnnotatedString {
                            append(if (g.first == g.last) "${bars[g.first].num}" else "${bars[g.first].num}–${bars[g.last].num}")
                            g.keyTag?.let { pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFF1565C0), fontWeight = FontWeight.Bold, fontSize = 8.sp)); append("  $it"); pop() }
                        }, fontSize = if (busker) 13.sp else 10.sp, color = Cal.muted, maxLines = 1, softWrap = false, modifier = Modifier.align(Alignment.TopStart))
                        if (sus) Text("Suspect", fontSize = if (busker) 10.sp else 8.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB45309), modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp, top = if (slow[g.first] != null) (if (busker) 16.dp else 12.dp) else 0.dp))

                        if (busker && on && beatsLeft != null) Text("$beatsLeft", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFFB923C), modifier = Modifier.align(if (slow[g.first] != null) Alignment.BottomEnd else Alignment.TopEnd).padding(end = 2.dp))
                        slow[g.first]?.let { Text("${(it * 100).toInt()}%", fontSize = if (busker) 13.sp else 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFF3B3B), modifier = Modifier.align(Alignment.TopEnd).padding(end = 2.dp)) }
                        FitText(g.shown, if (busker) 34f else 19f, Modifier.padding(top = if (busker) 14.dp else 10.dp))        // long names (C#m, Am/C, F#m7) shrink to sit inside the box
                        DropdownMenu(expanded = menuFor == gi, onDismissRequest = { menuFor = null }) {
                            DropdownMenuItem(text = { Text("Edit chord") }, onClick = { menuFor = null; editBar = g.first })
                            DropdownMenuItem(text = { Text("Delete chord") }, onClick = { menuFor = null; editGroup(g, "N.C.") })
                            DropdownMenuItem(text = { Text("Slow measure…") }, onClick = { menuFor = null; slowVal = slow[g.first] ?: 0.6f; slowFor = g })
                            if (DEEPER_ANALYSIS_ENABLED && !song.recording) {
                                val blk = suspects.firstOrNull { it.first <= g.last && it.last >= g.first }
                                if (blk != null) DropdownMenuItem(text = { Text("Deeper analysis of this suspect section (M${bars[blk.first].num}–${bars[blk.last].num})…", color = Color(0xFFFBBF24)) }, onClick = {
                                    menuFor = null; runDeep(listOf(blk))
                                })
                                if (suspects.size > 1 || (suspects.size == 1 && blk == null)) DropdownMenuItem(text = { Text("Deeper analysis of all suspect sections (${suspects.size})…", color = Color(0xFFFBBF24)) }, onClick = { menuFor = null; runDeep(suspects.toList()) })
                                if (canDeepen && (blk == null || blk.first != g.first || blk.last != g.last))           // the same stretch as the suspect block: one entry is enough
                                    DropdownMenuItem(text = { Text(if (g.first == g.last) "Deeper analysis…" else "Deeper analysis of these ${g.last - g.first + 1} measures…") }, onClick = { menuFor = null; runDeep(listOf(g.first..g.last)) })
                            }
                        }
                    }
                }
            }
    }
    var levelCard by remember { mutableStateOf("") }                    // "vol" or "tempo": the big card for setting it with a finger
    var panelMin by remember { mutableStateOf(false) }                 // the control panel folded down to one row, so the chords have the room
    val controlsBlock: @Composable () -> Unit = {
            if (panelMin) Panel(Modifier.fillMaxWidth(), pad = 6.dp, space = 2.dp, tint = Cal.steel) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val nb = Modifier.height(34.dp)
                    NavBtn(onClick = { prevBar() }, modifier = nb.weight(1f)) { c -> Text("◀", color = c, fontSize = 14.sp) }
                    NavBtn(onClick = { togglePlay() }, modifier = nb.weight(2f), enabled = player != null || silent, strong = true) { c -> Text(if (playing) "❚❚" else if (counting > 0) "✕" else "▶", color = c, fontSize = 16.sp) }
                    NavBtn(onClick = { nextBar() }, modifier = nb.weight(1f)) { c -> Text("▶", color = c, fontSize = 14.sp) }
                    Text("${clock(pos)} / ${clock(dur)}", color = Cal.muted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp))
                    NavBtn(onClick = { panelMin = false }, modifier = Modifier.size(34.dp), padH = 0.dp) { c -> Text("▴", color = c, fontSize = 16.sp) }
                }
            } else Panel(Modifier.fillMaxWidth(), pad = 8.dp, space = 4.dp, tint = Cal.steel) {
                note?.let { Text(it, color = if (it.startsWith("Now tap")) Color(0xFFFBBF24) else Cal.bad, fontSize = 12.sp, modifier = Modifier.clickable { note = null }) }
                audioMsg?.takeIf { !(it.startsWith("Shifting") || it.startsWith("Loading")) }?.let { Text(it, color = Cal.muted, fontSize = 12.sp) }
                if (!ytMode && !song.recording && song.audioUrl.isBlank() && song.localAudio.isBlank() && song.linkUrl.isBlank()) {
                    OutlinedButton(onClick = { addLinkText = ""; addLinkDlg = true }, modifier = Modifier.fillMaxWidth()) { Text("Add a YouTube link to play along with", fontSize = 13.sp) }
                }
                if (ytMode && !viaVideo) {
                    ytErr?.let { Text(it, color = Cal.bad, fontSize = 12.sp) }
                    OutlinedButton(onClick = { ytErr = null; ytReady = false; playing = false; viaVideo = true }, modifier = Modifier.fillMaxWidth()) { Text("▶  Play with the song's YouTube video", fontSize = 13.sp) }
                }
                if (loopArmed && note == null) Text("Drag across the measures to loop them, or tap the first and the last.", color = Color(0xFFFBBF24), fontSize = 12.sp)
                if (slowArmed) Text(if (slowSel.isEmpty()) "Tap the measures to slow, or drag across them. Then tap the clock again." else "${slowSel.size} picked. Tap the clock again to set the speed.", color = Color(0xFFF87171), fontSize = 12.sp)
                val pillB = androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFFF1F5F9), Color(0xFF8A99B0), Color(0xFFE2E8F0)))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).height(24.dp).border(1.dp, pillB, RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 17.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Vol", fontWeight = FontWeight.SemiBold, fontSize = 9.sp, modifier = Modifier.clickable { levelCard = "vol" })
                        SilverProgress(sysVolState.floatValue, { setSysVol(it) }, {}, Modifier.weight(1f).height(14.dp), onTap = { levelCard = "vol" })
                    }
                    Row(Modifier.weight(1f).height(24.dp).border(1.dp, pillB, RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 17.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Tempo ${(speed * 100).toInt()}%", fontWeight = FontWeight.SemiBold, fontSize = 9.sp, maxLines = 1, modifier = Modifier.clickable { levelCard = "tempo" })
                        SilverProgress(tempoToPos(speed), { speed = tempoFromPos(it); if (playing) applySpeed() }, {}, Modifier.weight(1f).height(14.dp), onTap = { levelCard = "tempo" })
                    }
                    NavBtn(onClick = { panelMin = true }, modifier = Modifier.size(30.dp), padH = 0.dp) { c -> Text("▾", color = c, fontSize = 16.sp) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    val nb = Modifier.height(36.dp)
                    NavBtn(onClick = { seek(0.0) }, modifier = nb.weight(1f)) { c -> Text("⏮", color = c, fontSize = 15.sp) }
                    NavBtn(onClick = { prevBar() }, modifier = nb.weight(1f)) { c -> Text("◀", color = c, fontSize = 14.sp) }
                    NavBtn(onClick = { togglePlay() }, modifier = nb.weight(2f), enabled = player != null || silent, strong = true) { c -> Text(if (playing) "❚❚" else if (counting > 0) "✕" else "▶", color = c, fontSize = 16.sp) }
                    NavBtn(onClick = { countJob?.cancel(); counting = 0; bigShow = false; player?.pause(); if (viaVideo) yt("calPlayer.pauseVideo()"); playing = false; seek(0.0) }, modifier = nb.weight(1f)) { c -> Text("■", color = c, fontSize = 14.sp) }
                    NavBtn(onClick = { nextBar() }, modifier = nb.weight(1f)) { c -> Text("▶", color = c, fontSize = 14.sp) }
                    NavBtn(onClick = { seek(bars.last().start) }, modifier = nb.weight(1f)) { c -> Text("⏭", color = c, fontSize = 15.sp) }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${clock(pos)} / ${clock(dur)}", color = Cal.muted, fontSize = 12.sp)
                    Spacer(Modifier.weight(1f))
                    val loopLive = loopOn || loopArmed
                    val sm = Modifier.height(30.dp)
                    NavBtn(onClick = { toggleLoop() }, modifier = sm, active = if (loopLive) Color(0xFFFBBF24) else null, padH = 12.dp) { c ->       // loop: tap, then drag across (or tap the first and last) measures
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) { SvgIcon(ICON_LOOP, 24f, 24f, 18.dp, tint = c); if (!full) Text("🔒", fontSize = 9.sp) } }
                    NavBtn(onClick = { toggleSlow() }, modifier = sm, active = if (slowArmed) Color(0xFFF87171) else null, padH = 12.dp) { c ->         // slow: tap, pick the measures, tap again to set the speed
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) { SvgIcon(ICON_CLOCK, 24f, 24f, 18.dp, tint = if (!slowArmed && slow.isNotEmpty()) Color(0xFFF87171) else c); if (slowArmed && slowSel.isNotEmpty()) BtnText("${slowSel.size}", c, 11f) } }
                    NavBtn(onClick = { loopOn = false; loopArmed = false; loopAnchor = null; loopRange = null; slowArmed = false; slowSel = emptySet(); busker = true }, modifier = sm, padH = 8.dp) { c -> BtnText("Busker Mode", c) }
                    NavBtn(onClick = { showOptions = true }, modifier = sm, padH = 8.dp) { c -> OptionsLabel(c) }
                }
                if (queue != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NavBtn(onClick = { queue.prev() }, modifier = Modifier.height(30.dp), padH = 12.dp) { c -> Text("‹ Prev song", color = c, fontSize = 12.sp) }
                    Text(queue.label, color = Cal.muted, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    NavBtn(onClick = { queue.next() }, modifier = Modifier.height(30.dp), padH = 12.dp) { c -> Text("Next song ›", color = c, fontSize = 12.sp) }
                }
            }
    }
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val pdfPicker = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        printing = true; saveMsg = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val info = listOfNotNull(keyNow.takeIf { it.isNotBlank() }?.let { "Key $it" }, song.bpm.takeIf { it > 0 }?.let { "${it.toInt()} bpm" }, if (capo > 0) "Capo $capo, " + (if (shapeNames) "shape names" else "sounding chord names") else null, if (instrument != "Guitar") instrument else if (tuning != "Standard") "$tuning tuning" else null).joinToString("  ·  ")
                    val diagrams = groups.map { it.label }.distinct().map { l -> val gi = groups.first { it.label == l }; PrintDiagram(gi.shown, shapeAt(gi.first, l)) }
                    ctx.contentResolver.openOutputStream(uri)?.use { writeChordSheetPdf(it, titleOv ?: song.title, song.artist, info, groups, bars, song.lyrics, diagrams, left, capo, printDiagrams, printLyrics, printCondensed, printCols) }
                }
                saveMsg = "PDF saved."
            } catch (e: Exception) { saveMsg = "Couldn't make the PDF (" + (e.message ?: e.javaClass.simpleName) + ")." }
            printing = false
        }
    }
    if (printDlg) {
        AlertDialog(onDismissRequest = { printDlg = false }, containerColor = Cal.panel, title = { Text("Print / Save PDF") },
            text = { Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(!printCondensed, { printCondensed = false }, label = { Text("Full chords") }); Spacer(Modifier.width(8.dp))
                    FilterChip(printCondensed, { printCondensed = true }, label = { Text("Condensed") }) }
                if (printCondensed) Text("Bars in a line, with long runs of one chord shown as a single bar (for example Em ×16).", color = Cal.muted, fontSize = 12.sp)
                else Row(verticalAlignment = Alignment.CenterVertically) { Text("Measures per row", modifier = Modifier.weight(1f)); for (n in 3..6) { FilterChip(printCols == n, { printCols = n }, label = { Text("$n") }); Spacer(Modifier.width(4.dp)) } }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(printDiagrams, { printDiagrams = it }); Text("Chord diagrams at the top") }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(printLyrics, { printLyrics = it }, enabled = song.lyrics.isNotEmpty()); Text(if (song.lyrics.isEmpty()) "Lyrics (none found for this song)" else "Lyrics under the measures") }
                Text("You choose where the PDF is saved; open it from there to print.", color = Cal.muted, fontSize = 12.sp) } },
            confirmButton = { TextButton(onClick = {
                printDlg = false
                scope.launch {
                    try {
                        val no = if (full) null else api.usePrint()
                        if (no != null) saveMsg = no else pdfPicker.launch(song.title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "chords" } + " - chords.pdf")
                    } catch (e: ApiError) { saveMsg = e.msg } catch (e: Exception) { saveMsg = "Couldn't reach the server." }
                }
            }) { Text("Make PDF") } },
            dismissButton = { TextButton(onClick = { printDlg = false }) { Text("Cancel") } })
    }
    if (showTpl) {
        val mine = templates.entries.filter { it.value.inst == webInst && it.value.tun == tunName }.sortedBy { it.value.name }
        androidx.compose.ui.window.Dialog(onDismissRequest = { showTpl = false }) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Cal.panel).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF7E57C2)), Alignment.Center) { SvgIcon(listOf(IconOp("M5 3h14v18H5zM5 9h14M5 15h14M10 3v18M14 3v18", stroke = Color.White, sw = 1.8f)), 24f, 24f, 26.dp) }
                    Column { Text("My chord templates", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = Cal.text)
                        Text("$webInst" + (if (instrument == "Guitar") ", $tunName tuning" else ""), fontSize = 13.sp, color = Cal.muted) }
                }
                Text("Chords you have chosen a fingering for. Every song you open uses these shapes.", fontSize = 13.sp, color = Cal.muted)
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (mine.isEmpty()) Text("No templates yet. Tick the box under a chord's fingerings to make one.", color = Cal.text)
                    mine.forEach { e -> Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Cal.card).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(e.value.name.ifBlank { e.key }, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Cal.text, modifier = Modifier.weight(1f))
                        Text(e.value.mode, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Cal.text, modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Cal.cardActive).padding(horizontal = 10.dp, vertical = 4.dp))
                        Box(Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFFDE4E4)).clickable { templates.remove(e.key); saveTpl() }, Alignment.Center) { SvgIcon(listOf(IconOp("M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13M10 11v6M14 11v6", stroke = Color(0xFFD32F2F), sw = 1.8f)), 24f, 24f, 22.dp) }
                    } }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionBtn("Cancel", Cal.cardActive, Cal.text, Modifier.weight(1f), icon = listOf(IconOp("M6 6l12 12M18 6L6 18", stroke = Cal.text, sw = 2.4f))) { showTpl = false }
                    if (mine.isNotEmpty()) ActionBtn("Remove all", Color(0xFFFDE4E4), Color(0xFFB3261E), Modifier.weight(1f), disc = Color(0xFFD32F2F),
                        icon = listOf(IconOp("M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13M10 11v6M14 11v6", stroke = Color.White, sw = 1.8f))) { mine.forEach { templates.remove(it.key) }; saveTpl() }
                    ActionBtn("Done", Color(0xFF2E7D32), Color.White, Modifier.weight(1f), disc = Color.White, icon = listOf(IconOp("M5 12.5l4.5 4.5L19 7", stroke = Color(0xFF2E7D32), sw = 3f))) { showTpl = false }
                }
            }
        }
    }
    // A song that is already a Favourite saves its chord edits by itself, 1.5 s after the last change (as the website does)
    val chordsNow = bars.indices.map { edits[it] ?: bars[it].chord }
    var lastSavedChords by remember { mutableStateOf<List<String>?>(if (song.favId.isNotEmpty()) chordsNow else null) }
    LaunchedEffect(chordsNow, favId) {
        if (favId.isEmpty() || chordsNow == lastSavedChords) return@LaunchedEffect
        delay(1500)
        saving = true
        try {
            api.saveFavourite(song.copy(title = titleOv ?: song.title), bars, chordsNow, edits.keys.toSet(), favCat, favId)
            lastSavedChords = chordsNow; saveMsg = "Saved automatically."
        } catch (e: ApiError) { saveMsg = e.msg } catch (e: Exception) { saveMsg = "Couldn't save your changes (" + (e.message ?: e.javaClass.simpleName) + ")." }
        saving = false
    }
    if (levelCard == "vol") LevelCard("Volume", sysVolState.floatValue, 0f, 1f, 0.01f, listOf(0f, 0.25f, 0.5f, 0.75f, 1f), { setSysVol(it) }, { levelCard = "" })
    if (levelCard == "tempo") LevelCard("Tempo", speed.coerceAtMost(2f), 0.5f, 2f, 0.01f, listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f), { speed = it; if (playing) applySpeed() }, { levelCard = "" })
    if (favMenu) AlertDialog(onDismissRequest = { favMenu = false }, containerColor = Cal.panel,
        title = { Text(titleOv ?: song.title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("This song is saved in your Favourites" + (if (favCat.isNotBlank()) " (\"$favCat\")" else "") + ".", color = Cal.muted)
            Spacer(Modifier.height(2.dp))
            DlgBtn("Edit name, artist or category", { favMenu = false; favEdit = Fav(favId, titleOv ?: song.title, song.artist, favCat, false, unknownShare = true) }, filled = true)
            DlgBtn("Open a different favourite", { favMenu = false; onHome("favs") })
            DlgBtn("Cancel", { favMenu = false }, Cal.muted)
        } },
        confirmButton = {})
    favEdit?.let { f -> EditFavouriteDialog(api, f) { saved -> favEdit = null; if (saved != null) { favCat = saved.category; titleOv = saved.title; saveMsg = "Favourite updated." } } }
    if (saveDlg) {
        var cat by remember { mutableStateOf(favCat) }
        var ttl by remember { mutableStateOf(titleOv ?: song.title) }
        var artistTxt by remember { mutableStateOf(song.artist) }
        var shareDb by remember { mutableStateOf(false) }
        var oldCats by remember { mutableStateOf(listOf<String>()) }
        LaunchedEffect(Unit) { try { oldCats = api.favourites().map { it.category.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() } } catch (_: Exception) {} }
        AlertDialog(onDismissRequest = { saveDlg = false }, containerColor = Cal.panel,
            title = { Text(if (favId.isNotEmpty()) "Save changes" else "Save to Favourites") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Your edits, key and chords are saved with the song" + if (song.audioUrl.isNotBlank() || localAudio) " and a copy of the audio." else ".", color = Cal.muted, fontSize = 13.sp)
                OutlinedTextField(ttl, { ttl = it }, label = { Text("Song title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(artistTxt, { artistTxt = it }, label = { Text("Artist (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(cat, { cat = it }, label = { Text("Category (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (oldCats.isNotEmpty()) {
                    Text("Or pick one you already use:", color = Cal.muted, fontSize = 12.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(oldCats.size) { ci ->
                            val c = oldCats[ci]
                            FilterChip(selected = cat.trim().equals(c, ignoreCase = true), onClick = { cat = c }, label = { Text(c) })
                        }
                    }
                }
                if ((song.audioUrl.isNotBlank() || localAudio) && !song.recording)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(shareDb, { shareDb = it })
                        Text("Add this song to the identification database so other Chord-ers can find it", fontSize = 12.sp, color = Cal.muted, modifier = Modifier.weight(1f))
                    } } },
            confirmButton = { TextButton(onClick = {
                val saveTitle = ttl.trim().ifBlank { song.title }
                fun doSave(useId: String) {
                    saveDlg = false; saving = true; saveMsg = null
                    scope.launch {
                        try {
                            val id = api.saveFavourite(song.copy(title = saveTitle, artist = artistTxt.trim()), bars, bars.indices.map { edits[it] ?: bars[it].chord }, edits.keys.toSet(), cat.trim(), useId, shareDb)
                            favId = id; favCat = cat.trim(); titleOv = ttl.trim().ifBlank { null }; lastSavedChords = bars.indices.map { edits[it] ?: bars[it].chord }; saveMsg = "Saved to Favourites."
                        } catch (e: ApiError) { saveMsg = e.msg } catch (e: Exception) { saveMsg = "Couldn't save (" + (e.message ?: e.javaClass.simpleName) + ")." }
                        saving = false
                    }
                }
                if (favId.isNotEmpty()) doSave(favId)
                else scope.launch {                                                  // a song with this name may already be saved: offer to replace it instead of adding a second copy
                    fun norm(x: String) = x.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
                    val hit = try { api.favourites().firstOrNull { f -> norm(f.title) == norm(saveTitle) && (norm(artistTxt).isEmpty() || norm(f.artist).isEmpty() || norm(f.artist) == norm(artistTxt)) } } catch (_: Exception) { null }
                    if (hit != null) { dupHit = hit; dupDo = { id -> doSave(id) } } else doSave("")
                }
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { saveDlg = false }) { Text("Cancel") } })
        dupHit?.let { hit ->
            AlertDialog(onDismissRequest = { dupHit = null }, containerColor = Cal.panel,
                title = { Text("Already in your Favourites") },
                text = { Text("\"${hit.title}\" is already saved" + (if (hit.category.isNotBlank()) " in \"${hit.category}\"" else "") + ". Replace the saved version with this one, or save this one as well?") },
                confirmButton = { TextButton(onClick = { dupHit = null; dupDo?.invoke(hit.id) }) { Text("Replace saved") } },
                dismissButton = { Row { TextButton(onClick = { dupHit = null }) { Text("Cancel") }; TextButton(onClick = { dupHit = null; dupDo?.invoke("") }) { Text("Save anyway") } } })
        }
    }
    magnify?.let { (nm, sh) ->
        AlertDialog(onDismissRequest = { magnify = null }, containerColor = Cal.panel, confirmButton = { TextButton(onClick = { magnify = null }) { Text("Close") } },
            text = { Box(Modifier.fillMaxWidth(), Alignment.Center) { TiltCard(-3f) { ChordDiagram(nm, sh, left, width = 240.dp, highlight = true, capo = capo, bold = true) } } })
    }
    androidx.activity.compose.BackHandler(enabled = !showOptions && editBar == null && editSound == null && slowFor == null && slowMany == null) { onBack() }
    androidx.activity.compose.BackHandler(enabled = slowArmed && slowMany == null && slowFor == null) { slowArmed = false; slowSel = emptySet() }
    androidx.activity.compose.BackHandler(enabled = busker && !showOptions && editBar == null && editSound == null && slowFor == null && slowMany == null) { busker = false }
    val buskerView: @Composable () -> Unit = {
        val sideBySide = landscape && buskerShape == 0
        val hideBtn: @Composable (Modifier) -> Unit = { m -> OutlinedButton(onClick = { hideLyrics = !hideLyrics }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = m) { Text(if (hideLyrics) "Show lyrics" else "Hide lyrics", fontSize = 12.sp, maxLines = 1, softWrap = false) } }
        val titleRow: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(titleOv ?: song.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = !sideBySide))   // wide screen: the buttons sit close to the title
                if (speed != 1f) Pill("${(speed * 100).toInt()}%", Cal.steel)
                CastButton(castTv, Modifier.size(34.dp))
                RoundIcon(listOf(IconOp("M6 6l12 12M18 6L6 18", stroke = Cal.text, sw = 2.4f)), "Exit", { busker = false }, size = 40.dp)
            }
        }
        val lyricBar: @Composable (Modifier) -> Unit = { m ->
            var lm by remember { mutableStateOf(false) }
            Box(m) {
                Panel(Modifier.fillMaxWidth().combinedClickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = {}, onLongClick = { lm = true }), pad = 10.dp) {
                    if (hideLyrics) Text("Lyrics hidden · press and hold", fontSize = 12.sp, color = Cal.muted) else AutoFitLine(song.lyrics.getOrNull(lyricNow)?.text ?: " ", 18f)
                }
                DropdownMenu(expanded = lm, onDismissRequest = { lm = false }) {
                    if (!song.recording) DropdownMenuItem(text = { Text("Find different lyrics") }, onClick = { lm = false; lyricFind = true })
                    DropdownMenuItem(text = { Text(if (hideLyrics) "Show lyrics" else "Hide lyrics") }, onClick = { lm = false; hideLyrics = !hideLyrics })
                }
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!sideBySide) {
                titleRow()
                if (buskerShape == 2) NavBtn(onClick = { buskerShape = 0 }, modifier = Modifier.height(34.dp), padH = 10.dp) { c -> Text("Chord shape", color = c, fontSize = 12.sp) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    lyricBar(Modifier.weight(1f))
                }
            }
            // the shape of the chord being played, and the one coming up (it can be made small, or taken away, to give the grid its room back)
            val shapePanel: @Composable (Modifier, Boolean) -> Unit = { mod, side ->
                val nowLab = label(cur)
                var ni = -1; var kk = cur + 1
                while (kk < bars.size) { if (label(kk) != nowLab) { ni = kk; break }; kk++ }
                BoxWithConstraints(mod) {
                // wide screen: the diagrams grow to use the whole height of the panel (as far as the width allows)
                val nowW = if (side) ((maxHeight - 110.dp) / 1.2f).coerceAtMost((maxWidth - 28.dp) / 1.8f).coerceIn(110.dp, 220.dp) else 128.dp
                val nextW = nowW * 0.78f
                Panel(if (side) Modifier.fillMaxSize() else Modifier.fillMaxWidth(), pad = 6.dp, space = 2.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (buskerShape == 1) {
                            Text(shown(cur, nowLab), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Cal.steel)
                            if (ni >= 0) Text("→  ${shown(ni, label(ni))}", fontSize = 15.sp, color = Cal.muted)
                        } else Text("CHORD SHAPE", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Cal.muted, letterSpacing = 1.sp)
                        Spacer(Modifier.weight(1f))
                        NavBtn(onClick = { buskerShape = if (buskerShape == 0) 1 else 0 }, modifier = Modifier.size(34.dp, 30.dp)) { c -> Text(if (buskerShape == 0) "▾" else "▴", color = c, fontSize = 14.sp) }
                        NavBtn(onClick = { buskerShape = 2 }, modifier = Modifier.size(34.dp, 30.dp)) { c -> Text("✕", color = c, fontSize = 13.sp) }
                    }
                    if (buskerShape == 0) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
                        Box(Modifier.combinedClickable(onClick = {}, onLongClick = { editBar = cur }, onDoubleClick = { if (!playing) magnify = shown(cur, nowLab) to shapeAt(cur, nowLab) })) {
                            TiltCard(if (cur % 2 == 0) -3f else 3f) { ChordDiagram(shown(cur, nowLab), shapeAt(cur, nowLab), left, width = nowW, highlight = true, beats = beatsLeft, capo = capo, bold = true) }
                        }
                        if (ni >= 0) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("NEXT", fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, color = Cal.steel, letterSpacing = 1.sp)
                            Box(Modifier.combinedClickable(onClick = {}, onLongClick = { editBar = ni }, onDoubleClick = { if (!playing) magnify = shown(ni, label(ni)) to shapeAt(ni, label(ni)) })) {
                                TiltCard(if (ni % 2 == 0) -3f else 3f) { ChordDiagram(shown(ni, label(ni)), shapeAt(ni, label(ni)), left, width = if (side) nextW else 100.dp, capo = capo, bold = true) }
                            }
                        }
                    }
                }
                }
            }
            if (sideBySide) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {      // title, lyrics and grid share the width; the shape panel gets the whole height beside them
                    titleRow(); lyricBar(Modifier.fillMaxWidth()); gridBlock(Modifier.weight(1f))
                }
                shapePanel(Modifier.width(340.dp).fillMaxHeight(), true)
            } else {
                gridBlock(Modifier.weight(1f))
                if (buskerShape != 2) shapePanel(Modifier.fillMaxWidth(), false)
            }
            note?.let { Text(it, color = if (it.startsWith("Now tap")) Color(0xFFFBBF24) else Cal.bad, fontSize = 12.sp, modifier = Modifier.clickable { note = null }) }
            // one slim row of symbols, so the chords get the room
            Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                val nb = Modifier.height(40.dp).weight(1f)
                val zero = PaddingValues(0.dp)
                NavBtn(onClick = { seek(0.0) }, modifier = nb) { c -> Text("⏮", color = c, fontSize = 15.sp) }
                NavBtn(onClick = { prevBar() }, modifier = nb) { c -> Text("◀", color = c, fontSize = 14.sp) }
                NavBtn(onClick = { togglePlay() }, modifier = Modifier.height(40.dp).weight(1.3f), enabled = player != null || silent, strong = true) { c -> Text(if (playing) "❚❚" else if (counting > 0) "✕" else "▶", color = c, fontSize = 16.sp) }
                NavBtn(onClick = { nextBar() }, modifier = nb) { c -> Text("▶", color = c, fontSize = 14.sp) }
                NavBtn(onClick = { seek(bars.last().start) }, modifier = nb) { c -> Text("⏭", color = c, fontSize = 15.sp) }
                NavBtn(onClick = { muted = !muted }, modifier = nb) { c -> EarGlyph(if (muted) Cal.muted else c, muted, 22.dp) }
                NavBtn(onClick = { speed = (Math.round((speed - 0.05f) * 20) / 20f).coerceAtLeast(0.5f); if (playing) applySpeed() }, modifier = nb) { c -> Text("−", color = c, fontSize = 16.sp) }
                NavBtn(onClick = { speed = (Math.round((speed + 0.05f) * 20) / 20f).coerceAtMost(2f); if (playing) applySpeed() }, modifier = nb) { c -> Text("+", color = c, fontSize = 16.sp) }
                NavBtn(onClick = { showOptions = true }, modifier = nb) { c -> Text("⚙", color = c, fontSize = 16.sp) }
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (busker) buskerView()
        else if (!landscape) Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            headerBlock(false); Spacer(Modifier.height(6.dp)); lyricsBlock(false, false); Spacer(Modifier.height(4.dp)); chordsBlock(false); Spacer(Modifier.height(4.dp))
            gridBlock(Modifier.weight(1f)); Spacer(Modifier.height(4.dp)); controlsBlock()
        } else Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1.15f).fillMaxHeight()) { chordsBlock(true); Spacer(Modifier.height(6.dp)); headerBlock(true); Spacer(Modifier.height(4.dp)); Box(Modifier.weight(1f).fillMaxWidth()) { lyricsBlock(true, true) } }
            Column(Modifier.weight(1f)) { gridBlock(Modifier.weight(1f)); Spacer(Modifier.height(4.dp)); controlsBlock() }
        }
        LaunchedEffect(ytKick) { if (ytKick > 0 && ytWas) { for (d in longArrayOf(300, 900)) { kotlinx.coroutines.delay(d); yt("calPlayer.playVideo()") } } }   // keep playing through Hide / Show
        if (ytMode && viaVideo) {
            YtFloatingFrame(Modifier.align(Alignment.BottomEnd), ytHidden) {
                YtEmbed(ytId!!, { ytWeb = it }, { ytReady = true; ytErr = null },
                    { t, st ->
                        if (!dragging) pos = (t + ytOffset).coerceIn(0.0, if (dur > 0) dur else Double.MAX_VALUE)
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (st == 2 && playing && ytPressAt > 0 && now - ytPressAt < 8000) { if (now - ytRetryAt > 700) { ytRetryAt = now; yt("calPlayer.unmute();calPlayer.playVideo()") } }      // still starting: ask again rather than showing "paused"
                        else playing = st == 1 || st == 3
                        if (st == 0) { pos = 0.0; queue?.next?.invoke() }
                        if (st == 1 && loopOn && loopEnd > loopStart && pos >= loopEnd) seek(loopStart)
                    },
                    { c -> ytErr = "YouTube wouldn't play this video here (its owner may have turned off playing it outside YouTube)."; viaVideo = false },
                    Modifier.fillMaxWidth().then(if (ytHidden) Modifier.layout { m, c -> val pl = m.measure(c); layout(pl.width, 2.dp.roundToPx()) { pl.place(0, 0) } }.alpha(0f) else Modifier).aspectRatio(16f / 9f), 0)   // same size when hidden: resizing the page makes YouTube pause
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (!ytReady) "Loading…" else if (ytHidden) "Hidden · drag me" else "Nudge chords ${if (ytOffset >= 0) "+" else ""}${"%.1f".format(ytOffset)}s", color = Cal.muted, fontSize = 10.sp, modifier = Modifier.weight(1f))
                    if (!ytHidden) {
                        NavBtn(onClick = { ytOffset = Math.round((ytOffset - 0.1) * 10) / 10.0 }, modifier = Modifier.height(26.dp).width(34.dp), padH = 0.dp) { c -> Text("◀", color = c, fontSize = 11.sp) }
                        NavBtn(onClick = { ytOffset = Math.round((ytOffset + 0.1) * 10) / 10.0 }, modifier = Modifier.height(26.dp).width(34.dp), padH = 0.dp) { c -> Text("▶", color = c, fontSize = 11.sp) }
                    }
                    NavBtn(onClick = { ytWas = playing; ytHidden = !ytHidden; ytKick++ }, modifier = Modifier.height(26.dp).width(if (ytHidden) 52.dp else 44.dp), padH = 0.dp) { c -> Text(if (ytHidden) "Show" else "Hide", color = c, fontSize = 11.sp) }
                    NavBtn(onClick = { yt("calPlayer.pauseVideo()"); playing = false; viaVideo = false; ytReady = false; ytHidden = false }, modifier = Modifier.height(26.dp).width(34.dp), padH = 0.dp) { c -> Text("✕", color = c, fontSize = 11.sp) }
                }
            }
        }
        val working = audioMsg?.let { it.startsWith("Shifting") || it.startsWith("Loading") } == true
        if (working) Box(Modifier.align(Alignment.Center).padding(horizontal = 24.dp)
            .shadow(18.dp, RoundedCornerShape(22.dp), ambientColor = Color(0xFF22C55E), spotColor = Color(0xFF22C55E)).clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF22C55E)).padding(horizontal = 24.dp, vertical = 20.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (audioMsg!!.startsWith("Shifting")) "Adjusting the audio to the new key…" else "Loading the audio…", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF04200F), textAlign = TextAlign.Center, lineHeight = 29.sp)
                Text("Nothing is wrong. This only takes a few seconds.", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF064E24), textAlign = TextAlign.Center)
                LinearProgressIndicator(Modifier.fillMaxWidth(0.8f), color = Color(0xFF04200F), trackColor = Color(0x5504200F))
            }
        }
        if (bigShow && counting > 0) Text("$counting", fontSize = 150.sp, fontWeight = FontWeight.ExtraBold, fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
            color = Color(0xFFFBBF24).copy(alpha = 0.92f), modifier = Modifier.align(Alignment.Center).offset(y = (-40).dp))
    }

    // ---------------------------------------------------------------- bottom Options sheet
    if (showOptions) {
        ModalBottomSheet(onDismissRequest = { showOptions = false }, containerColor = Cal.panel, contentColor = Cal.text) {
            TabRow(selectedTabIndex = tab, containerColor = Cal.panel, contentColor = Cal.steel) {
                Tab(tab == 0, { tab = 0 }, text = { Text("Play settings") })
                Tab(tab == 1, { tab = 1 }, text = { Text("Song info") })
            }
            if (tab == 0) Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // chord phrasing leads the settings; everything else sits below it
                Column(Modifier.fillMaxWidth().border(1.dp, androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFFF1F5F9), Color(0xFF8A99B0), Color(0xFFE2E8F0))), RoundedCornerShape(28.dp)).padding(horizontal = 6.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Chord phrasing", fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                    for (p in Phrasing.values()) {
                        val pro = p == Phrasing.Triad || p == Phrasing.Power
                        val sel = phrasing == p
                        FilterChip(selected = sel, onClick = { if (!full && pro) needPro("This chord phrasing") else phrasing = p },
                            colors = if (p == Phrasing.Power) FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFFFFE100), selectedLabelColor = Color(0xFF2B2300))
                                     else FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF19FF5C), selectedLabelColor = Color(0xFF02210A)),
                            label = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (p == Phrasing.Power) Bolt(14.dp, if (sel) Color(0xFF2B2300) else Color(0xFFFBBF24))
                                Text(p.name + if (!full && pro) " 🔒" else "", color = if (sel) (if (p == Phrasing.Power) Color(0xFF2B2300) else Color(0xFF02210A)) else Color.Unspecified) } })
                    }
                }
                }
                // key change: arrows icon and a short label (the one title that stays as words)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SvgIcon(ICON_KEYSHIFT, 24f, 24f, 26.dp, Cal.steel); Text("Change key", fontWeight = FontWeight.SemiBold) }
                    NavBtn(onClick = { if (shift > -6) shift-- }, modifier = Modifier.size(44.dp)) { c -> Text("−", color = c, fontSize = 20.sp) }
                    Text(if (shift > 0) "+$shift st" else "$shift st", modifier = Modifier.width(76.dp), textAlign = TextAlign.Center, color = Cal.steel, fontWeight = FontWeight.SemiBold)
                    NavBtn(onClick = { if (shift < 6) shift++ }, modifier = Modifier.size(44.dp)) { c -> Text("+", color = c, fontSize = 20.sp) }
                }
                IconStepper(ICON_CAPO, 32f, 32f, "Apply Capo", if (capo == 0) "off" else "fret $capo", locked = !full, onMinus = { if (!full) needPro("The capo") else if (capo > 0) capo-- },
                    onPlus = { if (!full) needPro("The capo") else if (capo < 9) capo++ })
                if (capo > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f)) { Text("Shape names"); Text(if (shapeNames) "Chords are named by the shape you finger" else "Chords are named by the sound they make", fontSize = 12.sp, color = Cal.muted) }
                    Switch(shapeNames, { shapeNames = it }, colors = silverSwitch) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SvgIcon(ICON_INSTRUMENT, 24f, 24f, 30.dp, Cal.steel); Text("Instrument", fontWeight = FontWeight.SemiBold); if (!full) Text("🔒") }
                    var instMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { instMenu = true }) { Text("$instrument ▾", fontSize = 13.sp) }
                        DropdownMenu(expanded = instMenu, onDismissRequest = { instMenu = false }) {
                            for ((nm, sp) in INSTRUMENTS) DropdownMenuItem(
                                text = { Column { Text(nm + if (nm == instrument) "  ✓" else "", fontWeight = FontWeight.SemiBold); Text(if (nm == "Guitar") "6 strings, ten tunings" else sp.notes, fontSize = 12.sp, color = Cal.muted) } },
                                onClick = { instMenu = false; if (!full && nm != "Guitar") needPro("Other instruments") else { instrument = nm; tuning = "Standard"; swapAll.clear(); swapBar.clear() } })
                        }
                    }
                }
                if (instrument != "Guitar") Text("Strings: ${INSTRUMENTS[instrument]?.notes ?: ""}", color = Cal.muted, fontSize = 13.sp)
                if (instrument == "Guitar") Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SvgIcon(ICON_TUNING, 24f, 24f, 30.dp, Cal.steel); Text("Tuning", fontWeight = FontWeight.SemiBold); if (!full) Text("🔒") }
                    var tuneMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { tuneMenu = true }) { Text("$tuning · ${TUNING_NOTES[tuning] ?: ""} ▾", fontSize = 13.sp) }
                        DropdownMenu(expanded = tuneMenu, onDismissRequest = { tuneMenu = false }) {
                            for ((tn, notes) in TUNING_NOTES) DropdownMenuItem(
                                text = { Column { Text(tn + if (tn == tuning) "  ✓" else "", fontWeight = FontWeight.SemiBold); Text(notes, fontSize = 12.sp, color = Cal.muted) } },
                                onClick = { tuneMenu = false; if (!full && tn != "Standard") needPro("Other tunings") else { tuning = tn; swapAll.clear(); swapBar.clear() } })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SvgIcon(ICON_LEFTY, 32f, 32f, 28.dp, Cal.steel); Text("Left handed", modifier = Modifier.weight(1f)); Switch(left, { left = it }, colors = silverSwitch) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SvgIcon(ICON_METRO, 24f, 24f, 28.dp, Cal.steel); Text("Metronome", modifier = Modifier.weight(1f))
                    Switch(metroOn, { metroOn = it }, colors = silverSwitch) }
                if (metroOn) {
                    val bpmNow = metroCustom ?: song.bpm.toInt()
                    Stepper("Metronome BPM", "$bpmNow" + if (metroCustom == null) " (song)" else "", locked = false,
                        onMinus = { metroCustom = (bpmNow - 1).coerceAtLeast(30) }, onPlus = { metroCustom = (bpmNow + 1).coerceAtMost(300) })
                    if (metroCustom != null) TextButton(onClick = { metroCustom = null }) { Text("Follow the song's tempo again") }
                    Row { Text("Metronome volume", fontWeight = FontWeight.SemiBold); Spacer(Modifier.weight(1f)); Text("${(metroVol * 100).toInt()}%", color = Cal.steel) }
                    SilverProgress(((metroVol - 0.1f) / 0.9f).coerceIn(0f, 1f), { metroVol = 0.1f + it * 0.9f }, {})
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SvgIcon(ICON_COUNTIN, 48f, 40f, 34.dp); Text("Count-in", modifier = Modifier.weight(1f)); Switch(countIn, { countIn = it }, colors = silverSwitch) }
                if (countIn) Stepper("Count-in beats", "$countBeats", locked = false, onMinus = { if (countBeats > 1) countBeats-- }, onPlus = { if (countBeats < 12) countBeats++ })
                // one View button holds the lyrics and chord-detail options, as on the website
                @Composable fun ViewTile(label: String, on: Boolean, tint: Color, ops: List<IconOp>, modifier: Modifier, onClick: () -> Unit) {
                    Column(modifier.height(96.dp).clip(RoundedCornerShape(24.dp)).background(if (on) tint else Cal.card).clickable { onClick() }.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Box(Modifier.size(44.dp).clip(CircleShape).background(if (on) Color.White else tint.copy(alpha = 0.35f)), Alignment.Center) { SvgIcon(ops.map { IconOp(it.d, it.fill, Cal.text, it.sw) }, 24f, 24f, 24.dp) }
                        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (on) Color(0xFF1D1B20) else Cal.text, modifier = Modifier.padding(top = 6.dp), maxLines = 1)
                    }
                }
                Text("View", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Cal.muted)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!song.recording) ViewTile("Find lyrics", false, Color(0xFFBBDEFB), listOf(IconOp("M11 4a7 7 0 100 14 7 7 0 000-14zM21 21l-5-5", sw = 2f)), Modifier.weight(1f)) { lyricFind = true }
                    ViewTile(if (hideLyrics) "Show lyrics" else "Hide lyrics", hideLyrics, Color(0xFFFFE0B2), ICON_EYE, Modifier.weight(1f)) { hideLyrics = !hideLyrics }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ViewTile("Simplify" + if (!full) " 🔒" else "", simplify, Color(0xFFC8E6C9), listOf(IconOp("M5 12h14M5 7h14M5 17h8", sw = 2f)), Modifier.weight(1f)) { if (!full) needPro("Switching Simplify off") else { simplify = !simplify; if (simplify) detailed = false
                        val n = bars.indices.count { edits[it] == null && bars[it].chord.contains("/") }
                        android.widget.Toast.makeText(ctx, if (simplify) (if (n == 0) "Simplify on: no chords needed changing" else "Simplify on: $n measure${if (n == 1) "" else "s"} simplified (slash chords made plain)") else "Simplify off: $n measure${if (n == 1) "" else "s"} back to full chords", android.widget.Toast.LENGTH_SHORT).show() } }
                    if (full && song.bars.any { it.detail != null && it.detail != it.chord }) ViewTile("Detailed", detailed, Color(0xFFE1BEE7), listOf(IconOp("M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z", sw = 1.8f)), Modifier.weight(1f)) { detailed = !detailed; if (detailed) simplify = false
                        val n = bars.indices.count { edits[it] == null && bars[it].detail != null && bars[it].detail != bars[it].chord }
                        android.widget.Toast.makeText(ctx, if (detailed) "Detailed on: $n chord${if (n == 1) "" else "s"} changed to a fuller version" else "Detailed off: $n chord${if (n == 1) "" else "s"} back to the basic version", android.widget.Toast.LENGTH_SHORT).show() }
                    else Spacer(Modifier.weight(1f))
                }
                note?.let { Text(it, color = Cal.bad, fontSize = 13.sp) }
                Spacer(Modifier.height(24.dp))
            } else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionTile(if (favId.isNotEmpty()) ICON_STAR_FILLED else ICON_STAR, if (saving) "Saving…" else if (favId.isNotEmpty()) "Save changes" else "Favourites", Modifier.weight(1f), enabled = !saving) { saveDlg = true }
                    ActionTile(ICON_PRINT, if (printing) "Making PDF…" else "Print / PDF", Modifier.weight(1f), enabled = !printing) { printDlg = true }
                }
                saveMsg?.let { Text(it, color = if (it.startsWith("Saved") || it.startsWith("PDF")) Cal.good else Cal.bad, fontSize = 13.sp) }
                Box(Modifier.fillMaxWidth()) {
                    if (song.bpm > 0) Pill("${song.bpm.toInt()} bpm" + if (effSpeed != 1f) " · now ${(song.bpm * effSpeed).toInt()}" else "", modifier = Modifier.align(Alignment.CenterStart))
                    if (keyNow.isNotBlank()) Box(Modifier.align(Alignment.Center)) { KeyBadge(keyNow, keyChanged) }
                }
                Text("Key sections: " + keySegs.joinToString("  ·  ") { "${keyName(it, shift)} from ${bars.getOrNull(it.start)?.num ?: it.start + 1}" } + "  (${bars.size} measures)", color = Cal.muted, fontSize = 12.sp)
                val total = slices.sumOf { it.secs }
                if (total > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Canvas(Modifier.size(150.dp)) {
                            var a = -90f
                            val paint = android.graphics.Paint().apply { isAntiAlias = true; textAlign = android.graphics.Paint.Align.CENTER; textSize = 13.sp.toPx(); isFakeBoldText = true; color = android.graphics.Color.rgb(9, 14, 23) }
                            for (sl in slices) {
                                val sw = (sl.secs / total * 360.0).toFloat()
                                drawArc(sl.color, a, sw, true, Offset.Zero, Size(size.width, size.height), style = Fill)
                                if (sl.count == 0 && sw >= 24f) {
                                    val mid = Math.toRadians((a + sw / 2).toDouble()); val r = size.width / 2 * (if (sw > 72f) 0.6f else 0.68f)
                                    drawContext.canvas.nativeCanvas.drawText(sl.name, size.width / 2 + (r * Math.cos(mid)).toFloat(), size.height / 2 + (r * Math.sin(mid)).toFloat() + paint.textSize / 3f, paint)
                                }
                                a += sw
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            for (s in slices) Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(s.color)); Spacer(Modifier.width(8.dp))
                                Text(if (s.count > 0) "Other (${s.count} chords)" else s.name, fontSize = 14.sp)
                                Spacer(Modifier.width(8.dp)); Text("${Math.round(s.secs / total * 100)}%", fontSize = 13.sp, color = Cal.muted)
                            }
                        }
                    }
                }
                Text("Chord summary — long-press a chord to edit it everywhere it appears", fontSize = 13.sp, color = Cal.muted)
                for (s in slices) if (s.count == 0) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Cal.card)
                        .combinedClickable(onClick = {}, onLongClick = { editSound = s.name }).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(80.dp))
                        Text("${"%.1f".format(s.secs)} s · played ${s.plays}×", color = Cal.muted, fontSize = 13.sp)
                    }
                }
                note?.let { Text(it, color = Cal.bad, fontSize = 13.sp) }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // ---------------------------------------------------------------- chord editing (one bar, or every bar with a chord)
    val barTarget = editBar; val allTarget = editSound
    if (barTarget != null || allTarget != null) {
        val tg = if (barTarget != null) groups.firstOrNull { barTarget in it.first..it.last } else null
        val start = if (barTarget != null) sound(barTarget) else allTarget!!
        val refIdx = barTarget ?: bars.indices.firstOrNull { sound(it) == allTarget } ?: 0
        val baseKey = baseOf(refIdx)
        val oIdx = origOf.getOrElse(refIdx) { refIdx }
        val startLab = transposeChord(start, -capo, preferFlat = false)
        val total = bars.indices.count { sound(it) == start }
        var typed by remember(barTarget, allTarget) { mutableStateOf(start) }
        var scopeAll by remember(barTarget, allTarget) { mutableStateOf(barTarget == null) }
        var addText by remember(barTarget, allTarget) { mutableStateOf("") }
        var addKeep by remember(barTarget, allTarget) { mutableStateOf(true) }
        var addErr by remember(barTarget, allTarget) { mutableStateOf("") }
        val baseOpts = remember(startLab, tuning, instrument) { optionsIn(startLab, tuning, instrument) }
        val curShape = shapeAt(refIdx, startLab)
        val curFrets = curShape?.frets
        // the shape shown in the grid always comes first; if the planner chose one that isn't in the list, it is added at the front
        val opts = if (curShape != null && baseOpts.none { it.shape.frets.contentEquals(curFrets!!) }) listOf(Opt(phrasing, -1, "Current", curShape)) + baseOpts else baseOpts
        val curAt = if (curFrets == null) -1 else opts.indexOfFirst { it.shape.frets.contentEquals(curFrets) }
        var optPos by remember(barTarget, allTarget) { mutableIntStateOf(if (curAt >= 0) curAt else 0) }
        val parsed = parseChord(typed)
        val valid = typed.trim() == "N.C." || parsed != null
        val hasSwap = swapBar.containsKey("$oIdx|$baseKey") || swapAll.containsKey(baseKey)
        fun close() { editBar = null; editSound = null }
        fun useShape() {
            val o = opts.getOrNull(optPos) ?: return
            if (o.i < 0) { close(); return }                                    // the shape already on the grid
            if (!full && (o.mode == Phrasing.Triad || o.mode == Phrasing.Power)) { needPro("Triad and Power shapes"); return }
            if (scopeAll) { swapAll[baseKey] = Swap(o.mode, o.i); swapBar.keys.filter { it.endsWith("|$baseKey") }.forEach { swapBar.remove(it) } }
            else swapBar["$oIdx|$baseKey"] = Swap(o.mode, o.i)
            close()
        }
        val addIdxs = bars.indices.filter { origOf[it] == oIdx }
        val addExisting = if (addKeep) addIdxs.map { baseOf(it) }.filter { it != "N.C." }.fold(ArrayList<String>()) { acc, c -> if (acc.lastOrNull() != c) acc += c; acc }.size else 0
        val addMax = song.bars.getOrNull(oIdx)?.let { ob -> val endT = if (ob.end > ob.start) ob.end else song.bars.getOrNull(oIdx + 1)?.start ?: ob.start
            if (song.bpm > 0) maxOf(1, Math.round((endT - ob.start) * song.bpm / 60.0).toInt()) else 4 } ?: 4
        fun addChords() {
            val names = addText.split(Regex("[,;]+")).map { it.trim() }.filter { it.isNotEmpty() }
            if (names.isEmpty()) { addErr = "Type the new chords with a comma between each, e.g. D, C#, F#"; return }
            val added = ArrayList<String>()
            for (n in names) {
                if (n != "N.C." && parseChord(n) == null) { addErr = "\"$n\" is not a chord I recognise (try Am, F#m7 or Bb)."; return }
                added += if (n == "N.C.") n else transposeChord(n, -shift)
            }
            val idxs = bars.indices.filter { origOf[it] == oIdx }
            val existing = if (addKeep) idxs.map { baseOf(it) }.filter { it != "N.C." }.fold(ArrayList<String>()) { acc, c -> if (acc.lastOrNull() != c) acc += c; acc } else ArrayList()
            val seq = existing + added
            val ob = song.bars[oIdx]
            val endT = if (ob.end > ob.start) ob.end else song.bars.getOrNull(oIdx + 1)?.start ?: ob.start
            val max = if (song.bpm > 0) maxOf(1, Math.round((endT - ob.start) * song.bpm / 60.0).toInt()) else 4
            if (seq.size > max) { addErr = "This measure has $max beats, so it can hold at most $max chords (you have ${seq.size})."; return }
            val first = idxs.first(); val oldCount = idxs.size; val delta = seq.size - oldCount
            val oe = edits.toMap(); edits.clear()
            oe.forEach { (k, v) -> if (k < first) edits[k] = v else if (k >= first + oldCount) edits[k + delta] = v }
            val os = slow.toMap(); slow.clear()
            os.forEach { (k, v) -> if (k < first) slow[k] = v else if (k >= first + oldCount) slow[k + delta] = v }
            note = "Measure ${bars[first].num} now has ${seq.joinToString("  ·  ")}"; splits[oIdx] = seq; freeEdits++; close()
        }
        var door by remember(barTarget, allTarget) { mutableIntStateOf(0) }          // 0 = the three doors, 1 = Change chord, 2 = Fingering
        val myBlock = if (barTarget != null) suspects.firstOrNull { it.first <= (tg?.last ?: barTarget) && it.last >= (tg?.first ?: barTarget) } else null
        val deepOk = canDeepen && barTarget != null
        val heading = if (barTarget != null) (if (tg != null && tg.last > tg.first) "Measures ${bars[tg.first].num}–${bars[tg.last].num}" else "Measure ${bars[barTarget].num}") else "Every $start"
        fun doneChange() {
            val name = typed.trim()
            if (barTarget != null && !scopeAll) { if (tg != null) editGroup(tg, name) }
            else { for (i in bars.indices) if (sound(i) == start) edits[i] = transposeChord(name, -shift); summaryEdits++ }
            close()
        }
        @Composable fun TopRow(title: String) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Cal.card).clickable { door = 0 }, Alignment.Center) { Text("‹", fontSize = 26.sp, color = Cal.text) }
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Cal.text, modifier = Modifier.weight(1f))
                Text(startLab, fontSize = 15.sp, color = Cal.muted)
            }
        }
        @Composable fun ScopeSeg() {
            if (barTarget != null) Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp)).background(Cal.card).padding(4.dp)) {
                for ((all, label) in listOf(false to "This measure", true to "All $startLab ($total)")) {
                    val on = scopeAll == all
                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(if (on) Cal.panel else Color.Transparent).clickable { scopeAll = all }, Alignment.Center) {
                        Text(label, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, color = Cal.text) }
                }
            }
        }
        @Composable fun Door(title: String, hint: String, bg: Color, badge: String? = null, icon: @Composable () -> Unit, onClick: () -> Unit) {
            Row(Modifier.fillMaxWidth().height(92.dp).clip(RoundedCornerShape(28.dp)).background(bg).clickable { onClick() }.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(52.dp).clip(CircleShape).background(Color.White), Alignment.Center) { icon() }
                Column(Modifier.weight(1f)) { Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Cal.text); Text(hint, fontSize = 13.sp, color = Cal.muted, maxLines = 1) }
                if (badge != null) Text(badge, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1D1B20), modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFFF59E0B)).padding(horizontal = 9.dp, vertical = 3.dp))
                Text("›", fontSize = 26.sp, color = Cal.text)
            }
        }
        ModalBottomSheet(onDismissRequest = { close() }, containerColor = Cal.panel, contentColor = Cal.text) {
            Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
              when (door) {
                0 -> {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(68.dp).clip(RoundedCornerShape(20.dp)).background(Cal.cardActive), Alignment.Center) { FitText(startLab, 30f, Modifier.padding(horizontal = 6.dp)) }
                        Column(Modifier.weight(1f)) { Text(heading, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Cal.text); Text("Chord $startLab", fontSize = 13.sp, color = Cal.muted) }
                    }
                    Door("Change chord", "Swap, add or delete", Cal.card, icon = { Text("⇄", fontSize = 22.sp, color = Cal.text) }) { door = 1 }
                    if (opts.size > 1) {
                        val o0 = opts[optPos.coerceIn(0, opts.size - 1)]
                        Door("Fingering", "${o0.label} · ${optPos + 1} of ${opts.size}", Cal.cardActive, icon = { SvgIcon(listOf(IconOp("M5 3h14v18H5zM5 9h14M5 15h14M10 3v18M14 3v18", stroke = Cal.text, sw = 1.8f)), 24f, 24f, 24.dp) }) { door = 2 }
                    }
                    if (barTarget != null) Door("Add chords", "Two or more in this measure", Color(0xFFDDF3E4), icon = { SvgIcon(listOf(IconOp("M12 5v14M5 12h14", stroke = Cal.text, sw = 2.4f)), 24f, 24f, 24.dp) }) { door = 3 }
                    if (barTarget != null && tg != null) Door("Slow measure", "Practise this bit slower", Color(0xFFFFE6D5), icon = { SvgIcon(ICON_CLOCK.map { IconOp(it.d, it.fill, Cal.text, it.sw) }, 24f, 24f, 24.dp) }) { val g0 = tg; close(); slowVal = slow[g0.first] ?: 0.6f; slowFor = g0 }
                    if (deepOk) {
                        val blk = myBlock ?: (tg?.first ?: barTarget!!)..(tg?.last ?: barTarget)
                        Door("Deeper analysis", if (myBlock != null) "Measures ${bars[blk.first].num} to ${bars[blk.last].num}" else if (blk.first == blk.last) "Listen to this measure again" else "Listen to these ${blk.last - blk.first + 1} measures again",
                            if (myBlock != null) Color(0xFFFFF1CC) else Cal.card, badge = if (myBlock != null) "Suspect" else null,
                            icon = { Text("🔍", fontSize = 20.sp) }) { close(); runDeep(listOf(blk)) }
                    }
                }
                1 -> {
                    TopRow("Change chord")
                    ScopeSeg()
                    OutlinedTextField(typed, { typed = it }, singleLine = true, isError = !valid && typed.isNotBlank(),
                        label = { Text("Type a chord, e.g. Cadd9 or F#m7b5") }, modifier = Modifier.fillMaxWidth())
                    if (!valid && typed.isNotBlank()) Text("That isn't a chord name I understand.", color = Cal.bad, fontSize = 12.sp)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(ROOT_CHOICES) { r ->
                        FilterChip(selected = parsed != null && parsed.root == parseChord(r)?.root, onClick = { typed = r + (parsed?.suffix ?: "") }, label = { Text(r) }) } }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(QUALITY_CHOICES) { q ->
                        FilterChip(selected = parsed != null && parsed.suffix == q, onClick = { typed = (Regex("^[A-G][#b]?").find(typed)?.value ?: "C") + q }, label = { Text(if (q.isEmpty()) "major" else q) }) } }
                    if (barTarget == null) FilterChip(selected = typed.trim() == "N.C.", onClick = { typed = "N.C." }, label = { Text("No chord") })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionBtn("Cancel", Cal.cardActive, Cal.text, Modifier.weight(1f), icon = listOf(IconOp("M6 6l12 12M18 6L6 18", stroke = Cal.text, sw = 2.4f))) { close() }
                        if (barTarget != null && tg != null) ActionBtn("Delete Chord", Color(0xFFFDE4E4), Color(0xFFB3261E), Modifier.weight(1f), disc = Color(0xFFD32F2F),
                            icon = listOf(IconOp("M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13M10 11v6M14 11v6", stroke = Color.White, sw = 1.8f))) { editGroup(tg, "N.C."); close() }
                        ActionBtn("Apply", if (valid) Color(0xFF2E7D32) else Cal.cardActive, if (valid) Color.White else Cal.muted, Modifier.weight(1f), disc = Color.White, enabled = valid,
                            icon = listOf(IconOp("M5 12.5l4.5 4.5L19 7", stroke = Color(0xFF2E7D32), sw = 3f))) { doneChange() }
                    }
                    if (barTarget != null && tg != null && (tg.first..tg.last).any { it in edits }) FilledTonalButton(onClick = { for (i in tg.first..tg.last) edits.remove(i); close() }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Undo my edit") }
                }
                3 -> {
                    TopRow("Add chords")
                    Text("Pick a chord, tap Add, repeat", fontSize = 13.sp, color = Cal.muted)
                    val picked = addText.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    var pick by remember(barTarget) { mutableStateOf("C") }
                    val pp = parseChord(pick)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Cal.cardActive).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (picked.isEmpty()) Text("Nothing added yet", color = Cal.muted, fontSize = 15.sp)
                            picked.forEachIndexed { i, c -> Text(c, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Cal.text, modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Cal.panel).clickable { addText = picked.filterIndexed { k, _ -> k != i }.joinToString(", "); addErr = "" }.padding(horizontal = 14.dp, vertical = 8.dp)) }
                        }
                        Box(Modifier.size(52.dp).clip(CircleShape).background(if (addExisting + picked.size >= addMax) Cal.muted else Cal.steel).clickable { if (addExisting + picked.size >= addMax) addErr = "This measure has $addMax beats, so it holds at most $addMax chords" + (if (addKeep && addExisting > 0) ". Tap Replace $startLab to make room." else ".") else { addText = (picked + pick).joinToString(", "); addErr = "" } }, Alignment.Center) { SvgIcon(listOf(IconOp("M12 5v14M5 12h14", stroke = Color.White, sw = 2.6f)), 24f, 24f, 26.dp) }
                    }
                    val usedBeats = addExisting + picked.size
                    Text("Beats used: $usedBeats of $addMax" + if (addKeep && addExisting > 0) "  (including $startLab)" else "", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (usedBeats > addMax) Cal.bad else Cal.muted)
                    if (addErr.isNotBlank()) Text(addErr, color = Cal.bad, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(pick, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Cal.text, modifier = Modifier.align(Alignment.CenterHorizontally))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(ROOT_CHOICES) { r ->
                        FilterChip(selected = pp != null && pp.root == parseChord(r)?.root, onClick = { pick = r + (pp?.suffix ?: "") }, label = { Text(r) }) } }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(QUALITY_CHOICES) { q ->
                        FilterChip(selected = pp != null && pp.suffix == q, onClick = { pick = (Regex("^[A-G][#b]?").find(pick)?.value ?: "C") + q }, label = { Text(if (q.isEmpty()) "major" else q) }) } }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = addKeep, onClick = { addKeep = true }, label = { Text("Keep $startLab") })
                        FilterChip(selected = !addKeep, onClick = { addKeep = false }, label = { Text("Replace $startLab") })
                    }
                    Row(Modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(32.dp)).background(if (picked.isNotEmpty()) Color(0xFF2E7D32) else Cal.cardActive).clickable(enabled = picked.isNotEmpty()) { addChords() }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White), Alignment.Center) { SvgIcon(listOf(IconOp("M5 12.5l4.5 4.5L19 7", stroke = Color(0xFF2E7D32), sw = 3f)), 24f, 24f, 26.dp) }
                        Text("Add to measure", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (picked.isNotEmpty()) Color.White else Cal.muted)
                    }
                }
                else -> {
                    TopRow("Fingering")
                    val o = opts[optPos.coerceIn(0, opts.size - 1)]
                    val proLocked = !full && (o.mode == Phrasing.Triad || o.mode == Phrasing.Power)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Cal.cardActive).padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(52.dp).clickable { optPos = (optPos - 1 + opts.size) % opts.size }, Alignment.Center) { Text("‹", fontSize = 30.sp, color = Cal.text) }
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ChordDiagram(startLab, o.shape, left, width = 130.dp, capo = capo)
                            Text("${o.label} · ${optPos + 1} of ${opts.size}${if (optPos == curAt) " (in use)" else ""}" + if (proLocked) " 🔒" else "", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Cal.text, textAlign = TextAlign.Center)
                        }
                        Box(Modifier.size(52.dp).clickable { optPos = (optPos + 1) % opts.size }, Alignment.Center) { Text("›", fontSize = 30.sp, color = Cal.text) }
                    }
                    ScopeSeg()
                    Button(onClick = { useShape() }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(if (proLocked) "Use this shape (Pro)" else if (optPos == curAt) "Keep this shape" else "Use this shape", fontSize = 16.sp) }
                    val tplNow = templates[tplKey(baseKey)]
                    val isTpl = tplNow != null && (tplNow.sig == sigOf(o.shape) || (tplNow.mode == o.mode.name && tplNow.i == o.i))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable {
                        if (!full) { needPro("Chord templates") }
                        else if (isTpl) { templates.remove(tplKey(baseKey)); saveTpl(); note = "$startLab: template removed" }
                        else {
                            templates[tplKey(baseKey)] = Tpl(o.mode.name, o.i, sigOf(o.shape), webInst, tunName, startLab); saveTpl()
                            if (optPos != curAt) { swapAll[baseKey] = Swap(o.mode, o.i); swapBar.keys.filter { it.endsWith("|$baseKey") }.forEach { swapBar.remove(it) } }
                            note = "$startLab: every $startLab in your future songs will use this shape"
                        }
                    }) {
                        Checkbox(isTpl, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Use as my template for all future $startLab chords" + if (!full) " 🔒" else "", fontSize = 13.sp)
                    }
                    if (templates.isNotEmpty()) TextButton(onClick = { showTpl = true }) { Text("My chord templates (${templates.size})") }
                    if (hasSwap) TextButton(onClick = {
                        if (scopeAll) { swapAll.remove(baseKey); swapBar.keys.filter { it.endsWith("|$baseKey") }.forEach { swapBar.remove(it) } } else swapBar.remove("$oIdx|$baseKey")
                        close() }) { Text("Back to the song's phrasing") }
                    if (!full) Text("Free: Open and Barre shapes. Triad and Power shapes are part of Pro.", fontSize = 12.sp, color = Cal.muted)
                }
              }
            }
        }
    }

    // enlarged album art, tap anywhere to close (as on the website)
    if (artBig) art?.let { bmp ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { artBig = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Image(bmp.asImageBitmap(), "Album art, enlarged", Modifier.fillMaxWidth(0.9f).aspectRatio(1f).clip(RoundedCornerShape(12.dp))
                .border(1.dp, Color(0xFF3A5679), RoundedCornerShape(12.dp)).clickable { artBig = false })
        }
    }

    // ---------------------------------------------------------------- slow measures picked with the clock button
    slowMany?.let { gs ->
        val red = Color(0xFFF87171)
        val nums = gs.joinToString(", ") { g -> if (g.first == g.last) "M${bars[g.first].num}" else "M${bars[g.first].num}\u2013${bars[g.last].num}" }
        AlertDialog(onDismissRequest = { slowMany = null }, containerColor = Cal.panel, titleContentColor = Cal.text, textContentColor = Cal.text,
            title = { Text(androidx.compose.ui.text.buildAnnotatedString { append(if (gs.size == 1) "Slow measure speed " else "Slow measures speed "); pushStyle(androidx.compose.ui.text.SpanStyle(color = red)); append("($nums)"); pop() }, fontSize = 20.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Slider(slowVal, { slowVal = Math.round(it * 20) / 20f }, valueRange = 0.3f..0.95f, modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(thumbColor = red, activeTrackColor = red))
                        Text("${(slowVal * 100).toInt()}%", color = red, fontWeight = FontWeight.Bold)
                    }
                    Text("Plays at this fraction of the current tempo. Press Switch off to go back to normal speed.", fontSize = 12.sp, color = Cal.muted)
                }
            },
            confirmButton = { TextButton(onClick = { setSlowMany(gs, slowVal); slowMany = null; if (full || slow.size <= 1) { slowArmed = false; slowSel = emptySet() } }) { Text("OK") } },
            dismissButton = { Row {
                if (gs.any { slow[it.first] != null }) TextButton(onClick = { setSlowMany(gs, null); slowMany = null; slowArmed = false; slowSel = emptySet() }) { Text("Switch off") }
                TextButton(onClick = { slowMany = null }) { Text("Cancel") }
            } })
    }
    // ---------------------------------------------------------------- slow measure (as on the website)
    if (addLinkDlg) AlertDialog(onDismissRequest = { addLinkDlg = false }, containerColor = Cal.panel, titleContentColor = Cal.text, textContentColor = Cal.text,
        title = { Text("Add a YouTube link", fontSize = 20.sp) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Paste the link to this song on YouTube. It plays here beside the chords. Press Save changes (the star) to keep the link with this favourite.", fontSize = 13.sp, color = Cal.muted)
            OutlinedTextField(addLinkText, { addLinkText = it }, singleLine = true, placeholder = { Text("https://youtu.be/…") }, modifier = Modifier.fillMaxWidth())
        } },
        confirmButton = { TextButton(enabled = Regex("(?:youtu\\.be/|[?&]v=|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})").containsMatchIn(addLinkText), onClick = { linkOv = addLinkText.trim(); addLinkDlg = false }) { Text("Add") } },
        dismissButton = { TextButton(onClick = { addLinkDlg = false }) { Text("Cancel") } })
    if (silentWarn) AlertDialog(onDismissRequest = { silentWarn = false }, containerColor = Cal.panel, titleContentColor = Cal.text, textContentColor = Cal.text,
        title = { Text("No audio for this song", fontSize = 20.sp) },
        text = { Text("The audio for this song isn't available in Chord-A-Licious because of copyright restrictions.\n\nThe chords will still move along in time, so you can play along with your own copy of the song, or just practise the changes.", fontSize = 15.sp, lineHeight = 22.sp) },
        confirmButton = { TextButton(onClick = { silentWarn = false; silentWarned = true; togglePlay() }) { Text("Play the chords") } },
        dismissButton = { TextButton(onClick = { silentWarn = false }) { Text("Cancel") } })
    deepBlocks?.let { blocks ->
        val amber = Color(0xFFFBBF24)
        val many = blocks.size > 1
        val total = blocks.sumOf { it.last - it.first + 1 }
        val done = !deepBusy && deepErr == null && deepMap.isNotEmpty()
        val changed = blocks.sumOf { r -> r.count { deepPick[it] == true } }
        fun markReviewed() { blocks.forEach { r -> r.forEach { reviewed[it] = true } } }
        AlertDialog(onDismissRequest = { if (!deepBusy) deepBlocks = null }, containerColor = Cal.panel, titleContentColor = Cal.text, textContentColor = Cal.text,
            title = { Text(androidx.compose.ui.text.buildAnnotatedString { append("Deeper analysis "); pushStyle(androidx.compose.ui.text.SpanStyle(color = amber)); append(if (many) "(${blocks.size} blocks)" else if (blocks[0].first == blocks[0].last) "(M${bars[blocks[0].first].num})" else "(M${bars[blocks[0].first].num}–${bars[blocks[0].last].num})"); pop() }, fontSize = 20.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (deepBusy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = amber)
                            Text((if (many) "Listening to those sections again…" else "Listening to just that section again…") + (if (deepProgress.isNotEmpty()) "\n$deepProgress" else ""), fontSize = 14.sp)
                        }
                    } else if (deepErr != null) {
                        Text(deepErr!!, color = Color(0xFFF87171), fontSize = 14.sp)
                    } else if (done) {
                        val diff = deepMap.keys.count { k -> transposeChord(deepMap[k]!!.chord, shift) != sound(k) }
                        Text(if (diff == 0) (if (many) "The second listen finds the same chords throughout, so these are probably real held chords. If you can hear changes, you can still edit a measure yourself by pressing and holding it." else "The second chord engine agrees with the chords already there, so this is probably a real held chord. If you can hear changes, you can still edit a measure yourself by pressing and holding it.")
                            else "Different chords were detected in $diff of $total measure${if (total == 1) "" else "s"}. Tick the ones you want to change, then press Use these chords. You can also edit any measure yourself by pressing and holding it.", fontSize = 13.sp, color = Cal.muted)
                        if (diff > 0) {
                            Row(Modifier.fillMaxWidth()) {
                                Text("Measure", Modifier.weight(1.1f), fontSize = 11.sp, color = Cal.muted); Text("Current", Modifier.weight(1f), fontSize = 11.sp, color = Cal.muted)
                                Text("Suggested", Modifier.weight(1.3f), fontSize = 11.sp, color = Cal.muted); Spacer(Modifier.width(40.dp))
                            }
                            HorizontalDivider(color = Cal.border)
                            blocks.forEach { r ->
                                if (many && r.any { i -> deepMap[i]?.let { transposeChord(it.chord, shift) != sound(i) } == true }) Text("Measures ${bars[r.first].num}–${bars[r.last].num}", fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                                r.forEach { i ->
                                    val d = deepMap[i] ?: return@forEach
                                    val sug = transposeChord(d.chord, shift); val same = sug == sound(i)
                                    if (same) return@forEach                                           // no change suggested: nothing to decide, so it is not listed
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("M${bars[i].num}", Modifier.weight(1.1f), fontWeight = FontWeight.Bold, color = amber, fontSize = 14.sp)
                                        Text(sound(i), Modifier.weight(1f), fontWeight = FontWeight.Bold, color = amber, fontSize = 14.sp)
                                        Column(Modifier.weight(1.3f)) {
                                            Text(if (d.seq.size > 1) d.seq.joinToString(" → ") { transposeChord(it, shift) } else sug, fontWeight = FontWeight.Bold, color = if (same) Cal.muted else amber, fontSize = 14.sp)
                                            if (d.seq.size > 1) Text("measure takes $sug", fontSize = 10.sp, color = Cal.muted)
                                            else if (d.also.isNotEmpty()) Text("also hears " + d.also.joinToString(", ") { transposeChord(it, shift) }, fontSize = 10.sp, color = Cal.muted)
                                        }
                                        Checkbox(checked = deepPick[i] == true, onCheckedChange = { deepPick[i] = it }, enabled = !same, modifier = Modifier.size(40.dp))
                                    }
                                }
                            }
                            Text("Only the ticked measures are changed. This phone shows one chord per measure, so each measure gets the chord that fills most of it.", fontSize = 11.sp, color = Cal.muted)
                        }
                    }
                }
            },
            confirmButton = {
                if (done && changed > 0) TextButton(onClick = {
                    blocks.forEach { r -> r.forEach { i -> val d = deepMap[i]; if (d != null && deepPick[i] == true) edits[i] = transposeChord(d.chord, -shift) } }
                    markReviewed(); freeEdits++; deepBlocks = null
                }) { Text("Use these chords ($changed)") }
                else if (done) TextButton(onClick = { markReviewed(); deepBlocks = null }) { Text("Close") }
            },
            dismissButton = { if (!deepBusy && !(done && changed == 0)) TextButton(onClick = { if (done) markReviewed(); deepBlocks = null }) { Text(if (done) "Keep original" else "Close") } })
    }
    slowFor?.let { g ->
        val red = Color(0xFFF87171)
        AlertDialog(onDismissRequest = { slowFor = null }, containerColor = Cal.panel, titleContentColor = Cal.text, textContentColor = Cal.text,
            title = { Text(androidx.compose.ui.text.buildAnnotatedString { append("Slow measure speed "); pushStyle(androidx.compose.ui.text.SpanStyle(color = red)); append("(M${bars[g.first].num})"); pop() }, fontSize = 20.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Slider(slowVal, { slowVal = Math.round(it * 20) / 20f }, valueRange = 0.3f..0.95f, modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(thumbColor = red, activeTrackColor = red))
                        Text("${(slowVal * 100).toInt()}%", color = red, fontWeight = FontWeight.Bold)
                    }
                    Text("Plays at this fraction of the current tempo. Press Switch off to go back to normal speed.", fontSize = 12.sp, color = Cal.muted)
                }
            },
            confirmButton = { TextButton(onClick = { setSlow(g, slowVal); slowFor = null }) { Text("OK") } },
            dismissButton = { Row {
                if (slow[g.first] != null) TextButton(onClick = { setSlow(g, null); slowFor = null }) { Text("Switch off") }
                TextButton(onClick = { slowFor = null }) { Text("Cancel") }
            } })
    }
}

@Composable
private fun IconStepper(icon: List<IconOp>, vw: Float, vh: Float, desc: String, value: String, locked: Boolean, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SvgIcon(icon, vw, vh, 30.dp, Cal.steel); Text(desc, fontWeight = FontWeight.SemiBold); if (locked) Text("🔒") }
        OutlinedButton(onClick = onMinus, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp)) { Text("−", fontSize = 20.sp) }
        Text(value, modifier = Modifier.width(76.dp), textAlign = TextAlign.Center, color = Cal.steel, fontWeight = FontWeight.SemiBold)
        OutlinedButton(onClick = onPlus, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp)) { Text("+", fontSize = 20.sp) }
    }
}

private val silverSwitch @Composable get() = SwitchDefaults.colors(
    uncheckedTrackColor = Color(0xFFCBD5E1), uncheckedThumbColor = Color(0xFF475569), uncheckedBorderColor = Color(0xFF94A3B8))

@Composable
private fun Stepper(title: String, value: String, locked: Boolean, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title + if (locked) " 🔒" else "", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onMinus, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp)) { Text("−", fontSize = 20.sp) }
        Text(value, modifier = Modifier.width(76.dp), textAlign = TextAlign.Center, color = Cal.steel, fontWeight = FontWeight.SemiBold)
        OutlinedButton(onClick = onPlus, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(44.dp)) { Text("+", fontSize = 20.sp) }
    }
}


/** The small movable window the YouTube video sits in: press, hold and drag its border (or the strip under the video) to put it anywhere. */
@Composable
private fun YtFloatingFrame(modifier: Modifier, hidden: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var fx by remember { mutableStateOf(0f) }; var fy by remember { mutableStateOf(0f) }
    Column(modifier.offset { androidx.compose.ui.unit.IntOffset(fx.toInt(), fy.toInt()) }
        .padding(8.dp).width(250.dp).background(Cal.panel).border(1.dp, Cal.muted.copy(alpha = 0.5f))
        .pointerInput(hidden) { if (hidden) detectDragGestures { ch, d -> ch.consume(); fx += d.x; fy += d.y } else detectDragGesturesAfterLongPress { ch, d -> ch.consume(); fx += d.x; fy += d.y } }.padding(5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        content()
    }
}


/** The tempo slider has 100% in the middle: half the track is 50-100%, the other half 100-200%. */
fun tempoToPos(speed: Float): Float = (if (speed <= 1f) speed - 0.5f else 0.5f + (speed - 1f) * 0.5f).coerceIn(0f, 1f)
fun tempoFromPos(p: Float): Float {
    val raw = if (p <= 0.5f) 0.5f + p else 1f + (p - 0.5f) * 2f
    return (Math.round(raw * 20f) / 20f).coerceIn(0.5f, 2f)
}
fun readSysVolume(am: android.media.AudioManager, max: Int): Float = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max
fun writeSysVolume(am: android.media.AudioManager, max: Int, v: Float): Float {
    val c = v.coerceIn(0f, 1f)
    try { am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, Math.round(c * max), 0) } catch (_: Exception) {}
    return c
}
fun starIconOps(filled: Boolean): List<IconOp> {
    val d = "M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z"
    return if (filled) listOf(IconOp(d, Cal.text, Cal.text, 1.8f)) else listOf(IconOp(d, null, Cal.text, 1.8f))
}

/** The small line under the current lyric: the next one, but nothing before the first line has been sung. */
fun nextLyricText(song: Song, now: Int): String = if (now < 0) "" else (song.lyrics.getOrNull(now + 1)?.text ?: "")


/** A tall rounded action button: a small icon above one short word. Three of these sit side by side along the foot of the chord sheet. */
@Composable
fun ActionBtn(label: String, bg: Color, fg: Color, modifier: Modifier = Modifier, icon: List<IconOp>, disc: Color? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Column(modifier.height(68.dp).clip(RoundedCornerShape(22.dp)).background(bg).clickable(enabled = enabled) { onClick() }.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
        if (disc != null) Box(Modifier.size(28.dp).clip(CircleShape).background(disc), Alignment.Center) { SvgIcon(icon, 24f, 24f, 16.dp) }
        else SvgIcon(icon, 24f, 24f, 22.dp)
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1)
    }
}


/** The look of a measure box: a lighter top that settles into the box's colour, like a slightly domed tile. */
fun boxBrush(c: Color): androidx.compose.ui.graphics.Brush =
    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(androidx.compose.ui.graphics.lerp(c, Color.White, 0.55f), c, androidx.compose.ui.graphics.lerp(c, Cal.steel, 0.16f)))

/** Relief for a measure box: a bright edge along the top, a shaded edge along the bottom and a soft swirl of rings whose corner changes from box to box. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.boxRelief(seed: Int, tint: Color) {
    val corner = when (seed % 4) { 0 -> Offset(size.width, 0f); 1 -> Offset(0f, size.height); 2 -> Offset(size.width, size.height); else -> Offset(0f, 0f) }
    drawCircle(tint.copy(alpha = 0.07f), size.height * 1.1f, corner)
    drawCircle(tint.copy(alpha = 0.08f), size.height * 0.75f, corner)
    drawCircle(tint.copy(alpha = 0.09f), size.height * 0.4f, corner)
    val w = 2.dp.toPx()
    drawLine(Color.White.copy(alpha = 0.85f), Offset(8.dp.toPx(), w), Offset(size.width - 8.dp.toPx(), w), w, androidx.compose.ui.graphics.StrokeCap.Round)
    drawLine(tint.copy(alpha = 0.30f), Offset(6.dp.toPx(), size.height - w * 1.2f), Offset(size.width - 6.dp.toPx(), size.height - w * 1.2f), w * 1.6f, androidx.compose.ui.graphics.StrokeCap.Round)
}


/** A chord diagram on its own white card, leaning a little with a soft coloured shadow. */
@Composable
fun TiltCard(angle: Float, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.graphicsLayer { rotationZ = angle; shadowElevation = 10.dp.toPx(); this.shape = shape; clip = false; spotShadowColor = Cal.steel; ambientShadowColor = Cal.steel }
        .background(Color.White, shape).border(2.dp, Cal.steel.copy(alpha = 0.5f), shape).padding(6.dp), Alignment.Center) { content() }
}
