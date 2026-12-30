// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Record yourself playing (one chord at a time), then have it analysed like any other song. Pro. */
@Composable
fun RecordScreen(api: Api, onSong: (Song) -> Unit, onBack: () -> Unit, songMode: Boolean = false) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf("idle") }          // idle, recording, recorded, working
    var secs by remember { mutableIntStateOf(0) }
    var level by remember { mutableFloatStateOf(0f) }
    var msg by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf(if (songMode) "" else "My recording") }
    var artist by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var countIn by remember { mutableIntStateOf(0) }                  // 3, 2, 1 before recording starts; 0 = not counting
    var countJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var countCb by remember { mutableStateOf<() -> Unit>({}) }
    var recorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    val file = remember { File(ctx.cacheDir, "my_recording.m4a") }

    fun stopPlayer() { try { player?.release() } catch (_: Exception) {}; player = null; playing = false }
    fun stopRecorder(keep: Boolean) {
        try { recorder?.stop() } catch (_: Exception) { if (keep) msg = "That recording was too short." }
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
    }
    DisposableEffect(Unit) { onDispose { stopPlayer(); try { recorder?.release() } catch (_: Exception) {} } }
    androidx.activity.compose.BackHandler { if (state == "recording") { stopRecorder(false); state = "idle" } else onBack() }

    fun start() {
        msg = null; stopPlayer()
        try {
            @Suppress("DEPRECATION")
            val r = if (android.os.Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
            val am = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            val raw = songMode && android.os.Build.VERSION.SDK_INT >= 24 && am.getProperty(android.media.AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            r.setAudioSource(if (raw) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.MIC)     // a song needs the raw sound, without the phone's voice clean-up
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1); r.setAudioSamplingRate(44100); r.setAudioEncodingBitRate(128_000)
            r.setOutputFile(file.absolutePath)
            r.prepare(); r.start()
            recorder = r; secs = 0; state = "recording"
        } catch (e: Exception) { msg = "Couldn't start recording (" + (e.message ?: e.javaClass.simpleName) + ")."; state = "idle" }
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) countCb() }
    LaunchedEffect(state) {
        while (state == "recording") {
            delay(100)
            val amp = try { recorder?.maxAmplitude ?: 0 } catch (_: Exception) { 0 }
            level = (amp / 20000f).coerceIn(0f, 1f)
            if (++tick % 10 == 0) secs++
            if (secs >= 600) { stopRecorder(true); state = "recorded" }      // ten minutes is plenty
        }
    }

    val clock = "%d:%02d".format(secs / 60, secs % 60)
    val view = androidx.compose.ui.platform.LocalView.current
    // a short beep and a thump in the hand, like pressing a real record key; the beeps all finish before the microphone opens, so none is recorded
    fun clack(stopping: Boolean, hard: Boolean = true) {
        try { view.performHapticFeedback(if (hard) android.view.HapticFeedbackConstants.LONG_PRESS else android.view.HapticFeedbackConstants.CLOCK_TICK) } catch (_: Exception) {}
        try {
            val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 70)
            tg.startTone(if (stopping) android.media.ToneGenerator.TONE_PROP_BEEP2 else android.media.ToneGenerator.TONE_PROP_BEEP, 140)
            scope.launch { delay(600); try { tg.release() } catch (_: Exception) {} }
        } catch (_: Exception) {}
    }
    countCb = {
        if (songMode) start()
        else countJob = scope.launch { for (n in 3 downTo 1) { countIn = n; clack(false, n == 3); delay(1000) }; countIn = 0; start() }
    }
    Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenTop(if (songMode) "Listen with Microphone" else "Record yourself", { if (state == "recording") { stopRecorder(false); state = "idle" }; stopPlayer(); onBack() })
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (countIn > 0) "Get ready…" else when (state) { "recording" -> "Recording  $clock"; "recorded" -> "Recorded  $clock"; "working" -> if (songMode) "Working out the chords…" else "Listening to your playing…"; else -> "Ready" }, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Cal.text)
        if (state == "recording") LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth(), color = Cal.good, trackColor = Cal.cardActive)
        if (state == "working") LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cal.steel, trackColor = Cal.cardActive)
        msg?.let { Text(it, color = Cal.bad) }
        when (state) {
            "idle" -> {
                val go = { if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) countCb() else askMic.launch(Manifest.permission.RECORD_AUDIO) }
                if (songMode) ListenButton("Listen", go) else RecordDeck(false, countIn) { if (countIn > 0) { countJob?.cancel(); countIn = 0 } else go() }
            }
            "recording" -> if (songMode) ListenButton("Stop", { stopRecorder(true); state = if (file.exists() && file.length() > 2000) "recorded" else "idle" }, active = true)
                else RecordDeck(true, 0) { stopRecorder(true); state = if (file.exists() && file.length() > 2000) "recorded" else "idle"; clack(true) }
            "recorded" -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val pt = androidx.compose.animation.core.rememberInfiniteTransition(label = "pb")
                val ph by pt.animateFloat(0f, (2 * Math.PI).toFloat(), androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "ph")
                // a soft coloured card, like the home cards: a big play disc with the recording's wave under it
                Box(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(32.dp)).background(Cal.cardActive).drawBehind {
                    drawCircle(Cal.steel.copy(alpha = 0.10f), size.width * 0.55f, androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.38f))
                    drawCircle(Cal.steel.copy(alpha = 0.14f), size.width * 0.36f, androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.38f))
                }.padding(vertical = 26.dp, horizontal = 20.dp), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                        Box(Modifier.size(104.dp).shadow(10.dp, androidx.compose.foundation.shape.CircleShape, spotColor = Cal.steel).clip(androidx.compose.foundation.shape.CircleShape).background(Cal.steel).clickable {
                            if (playing) stopPlayer() else try {
                                val mp = MediaPlayer(); mp.setDataSource(file.absolutePath); mp.prepare(); mp.setOnCompletionListener { playing = false }; mp.start(); player = mp; playing = true
                            } catch (e: Exception) { msg = "Couldn't play that back." }
                        }, Alignment.Center) {
                            SvgIcon(if (playing) listOf(IconOp("M7 5h3.5v14H7zM13.5 5H17v14h-3.5z", fill = androidx.compose.ui.graphics.Color.White)) else listOf(IconOp("M8 5v14l11-7z", fill = androidx.compose.ui.graphics.Color.White)), 24f, 24f, 54.dp)
                        }
                        androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(48.dp)) {
                            val n = 28; val gap = 5.dp.toPx(); val bw = (size.width - gap * (n - 1)) / n
                            for (i in 0 until n) {
                                val base = 0.25f + 0.55f * Math.abs(Math.sin(i * 0.9)).toFloat()
                                val k = if (playing) 0.4f + 0.6f * Math.abs(Math.sin((ph + i * 0.7f).toDouble())).toFloat() else 0.7f
                                val bh = size.height * base * k
                                drawRoundRect(Cal.steel.copy(alpha = if (playing) 1f else 0.4f), androidx.compose.ui.geometry.Offset(i * (bw + gap), (size.height - bh) / 2), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(bw / 2))
                            }
                        }
                        Text(if (playing) "Playing back…" else "Tap to hear it", fontSize = 14.sp, color = Cal.muted)
                    }
                }
                val fieldShape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
                if (songMode) {
                    OutlinedTextField(title, { title = it }, label = { Text("Song title") }, singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                } else OutlinedTextField(title, { title = it }, label = { Text("Name") }, singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                Button(modifier = Modifier.fillMaxWidth().height(58.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(29.dp), colors = ButtonDefaults.buttonColors(containerColor = Cal.steel), enabled = !songMode || title.isNotBlank(), onClick = {
                    stopPlayer(); state = "working"; msg = null
                    scope.launch {
                        try {
                            if (songMode) {
                                val t = title.replace(Regex("[^\\p{L}\\p{N} _()'&,.!-]"), "").trim().ifBlank { "Song from the microphone" }
                                val a = artist.replace(Regex("[^\\p{L}\\p{N} _()'&,.!-]"), "").trim()
                                val nm = (if (a.isBlank()) t else "$a - $t") + ".m4a"
                                onSong(api.analyse(android.net.Uri.fromFile(file), nm).copy(recording = false))
                            } else onSong(api.analyseRecording(file, title))
                        }
                        catch (e: ApiError) { msg = e.msg; state = "recorded" }
                        catch (e: Exception) { msg = "That didn't work. Check your connection and try again."; state = "recorded" }
                    }
                }) { WaveGlyph(24.dp); Spacer(Modifier.width(10.dp)); Text(if (songMode) "Analyse song" else "Analyse recording", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
                FilledTonalButton(onClick = { stopPlayer(); secs = 0; state = "idle" }, modifier = Modifier.fillMaxWidth().height(50.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(25.dp)) { Text("Record again", fontSize = 16.sp) }
            }
            "working" -> ReelMachine(true, "", width = 200.dp)
        }
        }
}
}

private var tick = 0


/** The record page's body: a soft rounded panel holding the reel-to-reel machine (set well down in the panel), with the Go switch beneath it. */
@Composable
private fun RecordDeck(running: Boolean, countIn: Int, onSwitch: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.dp)) {
        Box(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(32.dp)).background(Cal.cardActive).drawBehind {
            drawCircle(Cal.steel.copy(alpha = 0.10f), size.width * 0.62f, androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.62f))
            drawCircle(Cal.steel.copy(alpha = 0.14f), size.width * 0.42f, androidx.compose.ui.geometry.Offset(size.width * 0.5f, size.height * 0.62f))
        }.padding(top = 56.dp, bottom = 28.dp), Alignment.Center) {
            ReelMachine(running, "", width = 270.dp)
            if (countIn > 0) Box(Modifier.size(150.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Cal.steel.copy(alpha = 0.92f)), Alignment.Center) {
                Text("$countIn", fontSize = 96.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
            }
        }
        RecordSwitch(running || countIn > 0, onSwitch)
    }
}

/** A mixing-desk record key: a metal bezel round a red cap that sinks when pressed and glows while recording. */
@Composable
fun RecordSwitch(on: Boolean, onClick: () -> Unit) {
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "glow")
    val glow by t.animateFloat(0.35f, 0.9f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(700), androidx.compose.animation.core.RepeatMode.Reverse), label = "g")
    val sink by androidx.compose.animation.core.animateFloatAsState(if (down) 0.93f else 1f, label = "sink")
    Box(Modifier.size(132.dp).clickable(interactionSource = src, indication = null) { onClick() }, Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val c = center; val r = size.minDimension / 2
            if (on) drawCircle(Color(0xFFFF3B30).copy(alpha = glow * 0.35f), r)                              // red light spilling round the key
            drawCircle(Color(0xFF2B2E33), r * 0.92f, c)                                                      // black collar
            drawCircle(androidx.compose.ui.graphics.Brush.linearGradient(listOf(Color(0xFFF4F5F7), Color(0xFF8C939C)), androidx.compose.ui.geometry.Offset(c.x - r, c.y - r), androidx.compose.ui.geometry.Offset(c.x + r, c.y + r)), r * 0.84f, c)   // brushed metal bezel
            drawCircle(Color(0xFF1B1D20), r * 0.70f, c)                                                      // the well the cap sits in
            val cap = r * 0.62f * sink
            drawCircle(if (on) Color(0xFFFF2D20) else Color(0xFFB3261E), cap, c)                            // the cap
            drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.White.copy(alpha = if (on) 0.45f else 0.30f), Color.Transparent), androidx.compose.ui.geometry.Offset(c.x - cap * 0.3f, c.y - cap * 0.4f), cap * 0.9f), cap, c)   // shine
            drawCircle(Color(0xFF7A0F0A), cap, c, style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
        }
        Text(if (on) "STOP" else "GO", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, letterSpacing = 1.sp)
    }
}
