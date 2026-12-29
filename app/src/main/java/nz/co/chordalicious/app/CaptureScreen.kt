package nz.co.chordalicious.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

private const val BLOCKED_MSG = "The app you have selected does not allow direct audio analysis. Please use an alternative player or upload a digital media file. Try a YouTube link for the same song."

/**
 * "Analyse from this phone": the sound another app is playing (YouTube, Spotify, the phone's own player...) goes to the same live
 * analysis the website uses, and the chord grid fills in as the song plays. One track (the APRA AMCOS licence fee) is used per song.
 */
@Composable
fun CaptureScreen(api: Api, onSong: (Song) -> Unit, onBack: () -> Unit, video: String = "", checking: Boolean = false, previous: Song? = null) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf("idle") }            // idle, live, finishing
    var title by remember { mutableStateOf("") }; var artist by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }
    var needTracks by remember { mutableStateOf(false) }
    var stepInfo by remember { mutableStateOf("") }
    var balance by remember { mutableIntStateOf(-1) }
    var heardS by remember { mutableIntStateOf(0) }; var level by remember { mutableFloatStateOf(0f) }
    var silentS by remember { mutableIntStateOf(0) }; var playerNote by remember { mutableStateOf("") }
    var chords by remember { mutableStateOf<List<String>>(emptyList()) }
    var bpm by remember { mutableStateOf(0.0) }; var keyName by remember { mutableStateOf("") }
    val ws = remember { arrayOfNulls<WebSocket>(1) }
    val closed = remember { booleanArrayOf(false) }
    val videoDur = remember { doubleArrayOf(0.0) }
    val held = remember { ArrayList<ByteArray>() }; val silentRun = remember { intArrayOf(0) }
    val heardChunks = remember { intArrayOf(0) }; val audible = remember { booleanArrayOf(false) }

    LaunchedEffect(AppEvents.resume.intValue) { val b = try { api.me().tracks } catch (_: Exception) { -1 }; if (b >= 0) { balance = b; if (b > 0) needTracks = false } else if (balance < 0) balance = b }
    LaunchedEffect(video) { if (video.isNotBlank()) api.ytTitle(video)?.let { if (title.isBlank()) title = it.first; if (artist.isBlank()) artist = it.second } }
    LaunchedEffect(heardS / 3, chords.size, phase) { if (phase == "live" && audible[0]) CaptureService.status(ctx, "Listening ${heardS / 60}:${"%02d".format(heardS % 60)}" + (if (chords.isNotEmpty()) " · " + chords.takeLast(6).joinToString(" ") else "")) }

    fun teardown() {
        closed[0] = true
        CaptureService.onChunk = null; CaptureService.onStopped = null
        CaptureService.stop(ctx)
        try { ws[0]?.close(1000, null) } catch (_: Exception) {}
        ws[0] = null
    }
    DisposableEffect(Unit) { onDispose { teardown() } }

    fun fail(m: String, tracks: Boolean = false) { err = if (tracks) null else m; needTracks = tracks; teardown(); phase = "idle" }

    val listener = remember {
        object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val d = try { JSONObject(text) } catch (_: Exception) { return }
                when (d.optString("type")) {
                    "balance" -> balance = d.optInt("balance")
                    "error" -> fail(d.optString("detail", "Live analysis failed."), d.optBoolean("tracks"))
                    "partial" -> {
                        val a = d.optJSONArray("measures"); if (a != null) chords = (0 until a.length()).map { a.getJSONObject(it).optString("chord", "?") }
                        bpm = d.optDouble("bpm", 0.0); keyName = d.optString("key")
                    }
                    "final" -> {
                        teardown()
                        scope.launch {
                            try { val sg = api.songFromLive(d, title.ifBlank { "Song from this phone" }, artist, video); CaptureService.done(ctx, sg.title); onSong(sg) }
                            catch (e: Exception) { err = "Couldn't open the song (" + (e.message ?: "error") + ")."; phase = "idle" }
                        }
                    }
                }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (phase != "idle" && !closed[0]) fail("Lost the connection to the Chord-A-Licious server. Check your internet and try again.")
            }
        }
    }

    val finishRef = remember { arrayOf<() -> Unit>({}) }
    val finishNow = object { val value: () -> Unit get() = finishRef[0] }
    fun begin(code: Int, data: Intent) {
        err = null; needTracks = false; chords = emptyList(); heardS = 0; silentS = 0; level = 0f; bpm = 0.0; keyName = ""; heardChunks[0] = 0; audible[0] = false; closed[0] = false; videoDur[0] = 0.0; held.clear(); silentRun[0] = 0; playerNote = ""
        val sock = api.liveSocket(listener); ws[0] = sock
        sock.send(JSONObject().put("type", "start").put("sevenths", true).put("link", true).put("key", if (video.isNotBlank()) "yt:$video" else "phone:" + System.currentTimeMillis()).toString())
        CaptureService.onStopped = { scope.launch { if (phase == "live") fail("Listening to the phone stopped.") } }
        CaptureService.onChunk = { bytes, peak ->
            level = (peak / 12000f).coerceIn(0f, 1f)
            if (peak > 8) audible[0] = true
            if (audible[0]) {                                            // nothing is sent (or charged for) until real sound arrives
                if (peak > 8) {
                    for (q in held) { ws[0]?.send(q.toByteString(0, q.size)); heardChunks[0]++ }        // a short gap in the song keeps its place
                    held.clear(); silentRun[0] = 0
                    ws[0]?.send(bytes.toByteString(0, bytes.size)); heardChunks[0]++
                } else {
                    held.add(bytes); silentRun[0]++
                    if (silentRun[0] == 50) scope.launch { if (phase == "live") { held.clear(); finishNow.value() } }        // 5 s of silence after the music: the song has ended
                }
                heardS = heardChunks[0] / 10
            } else silentS++
        }
        CaptureService.start(ctx, code, data)
        phase = "live"
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode == Activity.RESULT_OK && d != null) begin(r.resultCode, d) else err = "Listening to the phone needs your OK on Android's prompt."
    }
    fun askConsent() {
        val mpm = ctx.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        // Android 14+: offer only "entire screen" (the sound of every app), so the person never has to choose what to share
        consent.launch(if (android.os.Build.VERSION.SDK_INT >= 34) mpm.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay()) else mpm.createScreenCaptureIntent())
    }
    // Android 13+: the "listening" notification only shows if the person allows notifications; ask once, then carry on either way
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> askConsent() }
    fun afterMic() {
        if (android.os.Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        else askConsent()
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) afterMic() else err = "Chord-A-Licious needs the audio permission to listen to this phone." }

    fun stopAndFinish() {
        if (heardChunks[0] < 30) { fail(if (audible[0]) "Less than 3 seconds of sound was heard." else if (video.isNotBlank()) "The video did not start playing here. Try another version of the song." else BLOCKED_MSG); return }
        CaptureService.onChunk = null; CaptureService.onStopped = null; CaptureService.stop(ctx)
        phase = "finishing"
        val endMsg = JSONObject().put("type", "end")
        if (video.isNotBlank() && videoDur[0] >= 45) {                   // a whole song heard from its link is kept for the next person
            endMsg.put("cache_key", "yt:$video").put("expect", videoDur[0]).put("offset", 0)
                .put("meta", JSONObject().put("title", title.trim()).put("artist", artist.trim()).put("art_url", ""))
        }
        ws[0]?.send(endMsg.toString())
    }
    finishRef[0] = { if (phase == "live") stopAndFinish() }
    BackHandler { if (phase == "idle") onBack() else { teardown(); phase = "idle" } }

    @Composable fun AppButtons() {
        val apps = listOf("YouTube" to "com.google.android.youtube", "YouTube Music" to "com.google.android.apps.youtube.music")
                    .filter { ctx.packageManager.getLaunchIntentForPackage(it.second) != null }
                if (apps.isNotEmpty()) Text("Open:", fontSize = 12.sp, color = Cal.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    apps.forEach { (n, pkg) ->
                        OutlinedButton(onClick = {
                            val i = ctx.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
                            if (i != null) try { ctx.startActivity(i) } catch (_: Exception) {}
                        }) { Text(n, fontSize = 12.sp, maxLines = 1) }
                    }
                }
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        ScreenTop(if (video.isNotBlank()) "Analysing your link" else "Direct audio", { if (phase == "idle") onBack() else { teardown(); phase = "idle" } })
        if (phase == "idle") {
            val isVideo = video.isNotBlank()
            Panel(Modifier.fillMaxWidth()) {
                if (isVideo) {
                    Text(if (title.isNotBlank()) "\u201C$title\u201D" + (if (artist.isNotBlank()) "\nby $artist" else "") else "Your song", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (checking) "Checking whether this song has been analysed before\u2026" else if (previous != null) "This song has been analysed before. Open the saved chords for free, or analyse it again to get a fresh set (costs one track)." else "Not analysed yet. It plays through Chord-A-Licious while it listens and builds the chords.", fontSize = 14.sp)
                } else {
                    // How it works, in pictures: the music app plays, Chord-A-Licious listens, chords appear
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                        for ((i, st) in listOf(Triple("Play", Color(0xFFE53935), "M8 5v14l11-7z"), Triple("Listen", Color(0xFF1E88E5), "M3 10v4h4l5 4V6L7 10zM15 9a4 4 0 010 6M17.5 6.5a8 8 0 010 11"), Triple("Chords", Color(0xFF43A047), "M9 18V5l11-2v13M9 18a3 3 0 11-6 0 3 3 0 016 0zM20 16a3 3 0 11-6 0 3 3 0 016 0z")).withIndex()) {
                            Column(Modifier.clip(RoundedCornerShape(16.dp)).clickable { stepInfo = st.first }.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(64.dp).clip(CircleShape).background(st.second), Alignment.Center) { SvgIcon(listOf(IconOp(st.third, fill = if (i == 0) Color.White else null, stroke = if (i == 0) null else Color.White, sw = 2f)), 24f, 24f, 34.dp) }
                                Text(st.first, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
                            }
                            if (i < 2) Text("\u279C", fontSize = 22.sp, color = Cal.muted)
                        }
                    }
                    var named by remember { mutableStateOf(false) }
                    if (!named) Row(Modifier.fillMaxWidth().height(84.dp).shadow(3.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp)).background(Color(0xFFF6F1E4)).clickable { named = true }, verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(14.dp).fillMaxHeight().background(Color(0xFFE53935))); Box(Modifier.width(8.dp).fillMaxHeight().background(Color(0xFFFB8C00))); Box(Modifier.width(8.dp).fillMaxHeight().background(Color(0xFFFDD835)))
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            Text("A", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF3E2723))
                            Text("Add the song name", fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF3E2723))
                            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF8D6E63)))
                        }
                        Box(Modifier.padding(end = 12.dp).size(40.dp).clip(CircleShape).background(Color(0xFF3E2723)), Alignment.Center) { SvgIcon(listOf(IconOp("M4 20h4L19 9l-4-4L4 16z", stroke = Color.White, sw = 2f)), 24f, 24f, 22.dp) }
                    }
                    else {
                        OutlinedTextField(title, { title = it }, label = { Text("Song title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            err?.let { Text(it, color = Cal.bad) }
            if (needTracks) Panel(Modifier.fillMaxWidth()) {
                Text("You have no tracks left", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Cal.bad)
                Text(Store.TRACK_NOTE, fontSize = 13.sp, color = Cal.muted)
                BuyTracksButton(api, Modifier.fillMaxWidth(), "Buy track packs")
            }
            if (previous != null && isVideo) Button(onClick = { scope.launch { val full = try { api.liveCacheKey("yt:$video", "https://www.youtube.com/watch?v=$video") } catch (_: Exception) { null }; onSong(full ?: previous) } }, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("Open the saved chords", fontSize = 18.sp) }
            val startAction: () -> Unit = {
                if (!CaptureService.supported()) err = "Listening to this phone needs Android 10 or newer."
                else scope.launch {
                    err = null; needTracks = false
                    val left = try { api.me().tracks } catch (_: Exception) { -1 }       // no tracks: say so now, before any permission prompts
                    if (left == 0) needTracks = true
                    else if (ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) afterMic() else askMic.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            if (isVideo) Button(onClick = startAction, enabled = !checking, modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = if (previous != null) androidx.compose.material3.ButtonDefaults.outlinedButtonColors() else androidx.compose.material3.ButtonDefaults.buttonColors(),
                border = if (previous != null) androidx.compose.foundation.BorderStroke(1.5.dp, Cal.steel) else null) { Text(if (previous != null) "Analyse again (1 track)" else "Play and analyse", fontSize = 17.sp) }
            else Box(Modifier.fillMaxWidth().padding(top = 36.dp), Alignment.Center) { ReelMachine(false, "Start", onClick = startAction, enabled = !checking, width = 230.dp) }
            Spacer(Modifier.height(40.dp))
            Text("1 track (18c APRA AMCOS licence fee)" + (if (balance >= 0) " \u00B7 you have $balance" else ""), fontSize = 13.sp, color = Cal.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
            if (balance in 0..9) BuyTracksButton(api, Modifier.fillMaxWidth(), "Running low? Buy more tracks")
        } else {
            @Composable fun GridBlock() {
            val gridScroll = androidx.compose.foundation.rememberScrollState()
            LaunchedEffect(chords.size) { if (gridScroll.maxValue - gridScroll.value < 300) gridScroll.animateScrollTo(gridScroll.maxValue) }   // follow the newest chords unless the person has scrolled up
            Panel(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = if (phase == "live") 300.dp else 560.dp).verticalScroll(gridScroll)) {
                chords.chunked(4).forEachIndexed { ri, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEachIndexed { ci, c ->
                            val n = ri * 4 + ci + 1; val last = n == chords.size && phase == "live"
                            Box(Modifier.weight(1f).height(62.dp).clip(RoundedCornerShape(16.dp)).background(if ((ri / 2) % 2 == 0) Cal.card else Cal.cardActive)
                                .border(if (last) 2.dp else 1.dp, if (last) Cal.steel else Cal.border, RoundedCornerShape(16.dp)), Alignment.Center) {
                                Text("$n", fontSize = 10.sp, color = Cal.muted, modifier = Modifier.align(Alignment.TopStart).padding(start = 7.dp, top = 4.dp))
                                FitText(c, 22f, Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp))
                            }
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (chords.isEmpty()) Text("The chord grid fills in here as the song plays.", color = Cal.muted, fontSize = 14.sp)
            }
            }
            if (video.isNotBlank() && phase == "live") YtEmbed(video, {}, {},
                { t, st -> if (st == 0 || (videoDur[0] > 20 && t >= videoDur[0] - 0.5)) finishNow.value() },
                { fail("The video did not start playing here. Try another version of the song, or upload an audio file.") },
                Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)), 0, true, { if (it > videoDur[0]) videoDur[0] = it })
            if (video.isBlank()) Box(Modifier.fillMaxWidth(), Alignment.Center) { ReelMachine(true, "", width = 170.dp) }
            if (phase == "live") GridBlock()
            if (video.isNotBlank() && phase == "live") Panel(Modifier.fillMaxWidth()) {
                Text(if (title.isNotBlank()) "\u266B  \u201C$title\u201D" + (if (artist.isNotBlank()) " by $artist" else "") else "\u266B  Now playing", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("Playing through Chord-A-Licious while the chords build.", fontSize = 13.sp, color = Cal.muted)
            }
            if (BuildConfig.DEBUG && video.isNotBlank() && phase == "live" && playerNote.isNotBlank()) Text(playerNote, fontSize = 11.sp, color = Cal.muted)
            Panel(Modifier.fillMaxWidth()) {
                if (phase == "finishing") Text("Working out the final chords…", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                else {
                    Text(if (audible[0]) "Monitoring link audio - No Microphone Involved  ${heardS / 60}:${"%02d".format(heardS % 60)}" else (if (video.isNotBlank()) "Starting the song…" else "Waiting for sound… press play in the other app."), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth().height(10.dp), color = Cal.good, trackColor = Cal.cardActive)
                    if (video.isBlank()) AppButtons()
                    if (!audible[0] && silentS > 80) Text(if (video.isNotBlank()) "The song did not start playing here. Try Back and another version of the song." else if (silentS > 300) BLOCKED_MSG else "Still waiting for sound. Press play in the other app.", color = Color(0xFFFFB020), fontSize = 14.sp)
                    Text("Chord-A-Licious is now monitoring your audio stream, some apps do not allow direct audio monitoring", fontSize = 12.sp, color = Cal.muted)
                }
                if (bpm > 0) Text("$keyName · ${bpm.toInt()} bpm", fontSize = 13.sp, color = Cal.muted)
            }
            if (phase != "live") GridBlock()
            Spacer(Modifier.height(96.dp))
        }
    }
    if (phase != "idle") Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.height(60.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(Cal.panel).clickable { teardown(); phase = "idle" }.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0xFFD32F2F)), Alignment.Center) { SvgIcon(listOf(IconOp("M6 6l12 12M18 6L6 18", stroke = Color.White, sw = 2.6f)), 24f, 24f, 24.dp) }
            Text("Cancel", fontWeight = FontWeight.SemiBold, color = Cal.text, modifier = Modifier.padding(end = 14.dp))
        }
        if (phase == "live") Row(Modifier.height(60.dp).shadow(8.dp, CircleShape).clip(CircleShape).background(Color(0xFF2E7D32)).clickable { stopAndFinish() }.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White), Alignment.Center) { SvgIcon(listOf(IconOp("M5 12.5l4.5 4.5L19 7", stroke = Color(0xFF2E7D32), sw = 3f)), 24f, 24f, 26.dp) }
            Text("Finish", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 17.sp, modifier = Modifier.padding(end = 16.dp))
        }
    }
    val W = Color.White
    when (stepInfo) {
        "Play" -> FeatureDialog("Play", Color(0xFFE53935), listOf(IconOp("M8 5v14l11-7z", fill = W)), "Press play in your music app (YouTube, YouTube Music or any player). The song plays out loud as normal.", { stepInfo = "" })
        "Listen" -> FeatureDialog("Listen", Color(0xFF1E88E5), listOf(IconOp("M3 10v4h4l5 4V6L7 10zM15 9a4 4 0 010 6M17.5 6.5a8 8 0 010 11", stroke = W, sw = 2f)), "Chord-A-Licious hears the sound the phone is playing, straight from the player. No microphone, so no room noise.", { stepInfo = "" }) { ReelMachine(true, "", width = 130.dp) }
        "Chords" -> FeatureDialog("Chords", Color(0xFF43A047), listOf(IconOp("M9 18V5l11-2v13M9 18a3 3 0 11-6 0 3 3 0 016 0zM20 16a3 3 0 11-6 0 3 3 0 016 0z", stroke = W, sw = 2f)), "The chords appear in the grid as the song plays. Tap Finish at the end for the full, polished set.", { stepInfo = "" }) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (c in listOf("A", "D", "E", "Bm")) Box(Modifier.size(54.dp).clip(RoundedCornerShape(14.dp)).background(Cal.cardActive), Alignment.Center) { Text(c, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Cal.text) } }
        }
    }
    }
}

/** YouTube's own embedded player, started as soon as it loads. Reports when the video ends, or when YouTube refuses to play it here, and says what it is doing in [note]. */
@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
private fun YtPlayer(id: String, onEnded: () -> Unit, onError: (Int) -> Unit, note: (String) -> Unit, onDuration: (Double) -> Unit, modifier: Modifier) {
    val dur = rememberUpdatedState(onDuration); val ended = rememberUpdatedState(onEnded); val failed = rememberUpdatedState(onError); val say = rememberUpdatedState(note)
    androidx.compose.ui.viewinterop.AndroidView(modifier = modifier, factory = { c ->
        android.webkit.WebView(c).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            try { android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) } catch (_: Exception) {}
            setBackgroundColor(android.graphics.Color.BLACK)
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean { if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) post { say.value("Player: " + m.message().take(90)) }; return true }
            }
            webViewClient = object : android.webkit.WebViewClient() {
                override fun onReceivedError(v: android.webkit.WebView, r: android.webkit.WebResourceRequest, e: android.webkit.WebResourceError) { if (r.isForMainFrame || r.url.host?.contains("youtube") == true) post { say.value("Player: network error " + e.errorCode + " (" + e.description + ")") } }
                override fun onPageFinished(v: android.webkit.WebView, u: String?) { post { say.value("Player: page loaded") } }
            }
            addJavascriptInterface(object {
                @android.webkit.JavascriptInterface fun ended() { post { ended.value() } }
                @android.webkit.JavascriptInterface fun error(code: Int) { post { failed.value(code) } }
                @android.webkit.JavascriptInterface fun log(m: String) { post { say.value("Player: $m") } }
            }, "Cal")
            // Load YouTube's own embed page directly with a Referer: YouTube refuses embeds that do not identify the embedding site
            val probe = object : Runnable { var n = 0; var gone = false
                override fun run() {
                    if (gone || !isAttachedToWindow) return
                    n++
                    if (n in 1..6) evaluateJavascript("(function(){var b=document.querySelector('.ytp-subtitles-button');if(b&&b.getAttribute('aria-pressed')==='true')b.click();var p=document.getElementById('movie_player');if(p&&p.unloadModule)p.unloadModule('captions');})()", null)       // captions off
                    evaluateJavascript("(function(){var v=document.querySelector('video');if(!v)return 'none';return [v.paused,v.ended,v.readyState,v.videoWidth+'x'+v.videoHeight,v.currentTime,v.duration].join('|')})()") { r ->
                        val q = r.trim('"'); val f = q.split('|')
                        if (f.size >= 6) {
                            val d = f[5].toDoubleOrNull() ?: 0.0; val cur = f[4].toDoubleOrNull() ?: 0.0
                            if (d > 0 && !d.isInfinite()) dur.value(d)
                            if (n <= 8) say.value("Player: " + q)
                            if (f[1] == "true" || (d > 20 && cur >= d - 0.5)) { gone = true; ended.value() }        // the song has finished
                        } else if (n <= 8) say.value("Player: $q")
                    }
                    postDelayed(this, 2000)
                }
            }
            postDelayed(probe, 3000)
            loadUrl("https://www.youtube.com/embed/" + id + "?autoplay=1&playsinline=1&rel=0&modestbranding=1&cc_load_policy=0&iv_load_policy=3&origin=https%3A%2F%2Fchordalicious.co.nz",
                mapOf("Referer" to "https://chordalicious.co.nz/"))
        }
    }, onRelease = { try { it.stopLoading(); it.destroy() } catch (_: Exception) {} })
}
