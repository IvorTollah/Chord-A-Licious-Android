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
import androidx.compose.ui.draw.clip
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
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) start() else msg = "Chord-A-Licious needs the microphone to record you. You can allow it in the phone's app settings." }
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
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenTop(if (songMode) "Listen with Microphone" else "Record yourself", { if (state == "recording") { stopRecorder(false); state = "idle" }; stopPlayer(); onBack() })
        if (!songMode) PlayerArt(height = 150.dp)
        Text(when (state) { "recording" -> "Recording  $clock"; "recorded" -> "Recorded  $clock"; "working" -> if (songMode) "Working out the chords…" else "Listening to your playing…"; else -> "Ready" }, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Cal.text)
        if (state == "recording") LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth(), color = Cal.good, trackColor = Cal.cardActive)
        if (state == "working") LinearProgressIndicator(Modifier.fillMaxWidth(), color = Cal.steel, trackColor = Cal.cardActive)
        msg?.let { Text(it, color = Cal.bad) }
        when (state) {
            "idle" -> {
                val go = { if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start() else askMic.launch(Manifest.permission.RECORD_AUDIO) }
                if (songMode) ListenButton("Listen", go) else { Spacer(Modifier.height(28.dp)); ReelMachine(false, "Record", onClick = go, width = 270.dp) }
            }
            "recording" -> if (songMode) ListenButton("Stop", { stopRecorder(true); state = if (file.exists() && file.length() > 2000) "recorded" else "idle" }, active = true)
                else { Spacer(Modifier.height(28.dp)); ReelMachine(true, "Stop", onClick = { stopRecorder(true); state = if (file.exists() && file.length() > 2000) "recorded" else "idle" }, width = 270.dp) }
            "recorded" -> Panel(Modifier.fillMaxWidth()) {
                val pt = androidx.compose.animation.core.rememberInfiniteTransition(label = "pb")
                val ph by pt.animateFloat(0f, (2 * Math.PI).toFloat(), androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "ph")
                Row(Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(28.dp)).background(Cal.steel.copy(alpha = 0.14f)).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(72.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Cal.steel).clickable {
                        if (playing) stopPlayer() else try {
                            val mp = MediaPlayer(); mp.setDataSource(file.absolutePath); mp.prepare(); mp.setOnCompletionListener { playing = false }; mp.start(); player = mp; playing = true
                        } catch (e: Exception) { msg = "Couldn't play that back." }
                    }, Alignment.Center) {
                        SvgIcon(if (playing) listOf(IconOp("M7 5h3.5v14H7zM13.5 5H17v14h-3.5z", fill = androidx.compose.ui.graphics.Color.White)) else listOf(IconOp("M8 5v14l11-7z", fill = androidx.compose.ui.graphics.Color.White)), 24f, 24f, 38.dp)
                    }
                    androidx.compose.foundation.Canvas(Modifier.weight(1f).height(56.dp)) {
                        val n = 22; val gap = 5.dp.toPx(); val bw = (size.width - gap * (n - 1)) / n
                        for (i in 0 until n) {
                            val base = 0.25f + 0.55f * Math.abs(Math.sin(i * 0.9)).toFloat()
                            val k = if (playing) 0.4f + 0.6f * Math.abs(Math.sin((ph + i * 0.7f).toDouble())).toFloat() else 0.7f
                            val bh = size.height * base * k
                            drawRoundRect(Cal.steel.copy(alpha = if (playing) 1f else 0.45f), androidx.compose.ui.geometry.Offset(i * (bw + gap), (size.height - bh) / 2), androidx.compose.ui.geometry.Size(bw, bh), androidx.compose.ui.geometry.CornerRadius(bw / 2))
                        }
                    }
                }
                if (songMode) {
                    OutlinedTextField(title, { title = it }, label = { Text("Song title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                } else OutlinedTextField(title, { title = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(modifier = Modifier.fillMaxWidth().height(52.dp), enabled = !songMode || title.isNotBlank(), onClick = {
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
                }) { Text(if (songMode) "Analyse song" else "Analyse recording") }
                TextButton(onClick = { stopPlayer(); secs = 0; state = "idle" }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Record again") }
            }
            "working" -> ReelMachine(true, "", width = 200.dp)
        }
    }
}

private var tick = 0
