// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import androidx.compose.ui.graphics.compositeOver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.painterResource
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.media.MediaPlayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.rememberLazyGridState

class MainActivity : ComponentActivity() {
    private val refresh = mutableIntStateOf(0)
    private val linkCode = mutableStateOf("")
    private val sharedLink = mutableStateOf("")            // text shared to the app from YouTube / Spotify / a browser
    private fun sharedOf(i: Intent?): String = if (i?.action == Intent.ACTION_SEND && (i.type ?: "").startsWith("text/")) (i.getStringExtra(Intent.EXTRA_TEXT) ?: "") else ""
    private fun codeOf(i: Intent?): String { val u = i?.data ?: return ""; val seg = u.pathSegments; return if (u.host == "chordalicious.co.nz" && seg.size == 2 && seg[0] == "s") seg[1] else "" }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT), navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
        val api = Api(applicationContext)
        if (BuildConfig.DEBUG) {                                   // test builds keep the last crash so it can be shown (and sent) when the app is opened again
            val old = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                try { java.io.File(filesDir, "crash.txt").writeText(android.util.Log.getStackTraceString(e).take(6000)) } catch (_: Throwable) {}
                old?.uncaughtException(t, e)
            }
        }
        linkCode.value = codeOf(intent); sharedLink.value = sharedOf(intent)
        val crashFile = java.io.File(filesDir, "crash.txt")
        val crashText = mutableStateOf(if (BuildConfig.DEBUG && crashFile.exists()) try { crashFile.readText() } catch (_: Throwable) { "" } else "")
        setContent { CalTheme { crashText.value.takeIf { it.isNotBlank() }?.let { tr ->
            androidx.compose.material3.AlertDialog(onDismissRequest = { crashFile.delete(); crashText.value = "" }, title = { Text("The app crashed last time") },
                text = { Text(tr, fontSize = 10.sp, lineHeight = 12.sp, modifier = Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { androidx.compose.material3.TextButton(onClick = { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, tr), "Send crash report")) }) { Text("Share") } },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { crashFile.delete(); crashText.value = "" }) { Text("Close") } })
        }; Surface(Modifier.fillMaxSize(), color = Cal.bg) { Box(Modifier.fillMaxSize().safeDrawingPadding()) { App(api, refresh.intValue, linkCode.value, { linkCode.value = "" }, sharedLink.value) { sharedLink.value = "" } } } } }
    }
    override fun onResume() { super.onResume(); AppEvents.resume.intValue++; Cal.refreshFromWallpaper(this); Cal.watchWallpaper(this, true) }
    override fun onPause() { super.onPause(); Cal.watchWallpaper(this, false) }
    // Stripe -> browser -> chordalicious://billing-done lands here: re-check the account.
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); val c = codeOf(intent); val sh = sharedOf(intent); if (c.isNotEmpty()) linkCode.value = c else if (sh.isNotEmpty()) sharedLink.value = sh else refresh.intValue++ }
}

@Composable
fun App(api: Api, refreshTick: Int, linkCode: String = "", onLinkDone: () -> Unit = {}, sharedText: String = "", onSharedDone: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var me by remember { mutableStateOf<Me?>(null) }
    var song by remember { mutableStateOf<Song?>(null) }
    var signingUp by remember { mutableStateOf(false) }
    val recents = remember { mutableStateListOf<Song>() }          // songs analysed or opened in this session
    val openSong = { s: Song -> recents.removeAll { it.title == s.title && it.artist == s.artist }; recents.add(0, s); while (recents.size > 8) recents.removeAt(recents.size - 1); song = s }
    // a playlist that is playing: the songs, and which one is on screen
    var queue by remember { mutableStateOf<List<PItem>>(emptyList()) }
    var qIdx by remember { mutableIntStateOf(0) }
    var homeAction by remember { mutableStateOf("") }                 // set when a song screen sends us to Favourites or to the file picker
    var overlay by remember { mutableStateOf("") }                    // "favs" or "playlists": shown on top of the song screen
    var gen by remember { mutableIntStateOf(0) }                      // a new number for every song of a playlist, so each one starts with a fresh song screen
    var qNote by remember { mutableStateOf<String?>(null) }
    val goTo: (Int, Int) -> Unit = { start, dir ->
        scope.launch {
            var i = start; var skipped = 0
            while (i in queue.indices) {
                try {
                    val s = api.openFavourite(queue[i].id)
                    if (s.audioUrl.isBlank() && s.localAudio.isBlank()) { skipped++; i += dir; continue }       // nothing to play on this phone (a YouTube-linked song): go on to the next
                    qIdx = i; gen++; val q0 = queue; scope.launch { try { api.markResume(q0, if (i > 0) q0[i].id else null) } catch (_: Exception) {} }; recents.removeAll { it.title == s.title && it.artist == s.artist }; recents.add(0, s); song = s
                    qNote = if (skipped > 0) "Skipped $skipped song${if (skipped > 1) "s" else ""} with no stored audio." else null
                    return@launch
                } catch (e: Exception) { skipped++; i += dir }
            }
            if (dir < 0) { qNote = "That's the first song in the playlist."; return@launch }
            val q0 = queue; scope.launch { try { api.markResume(q0, null) } catch (_: Exception) {} }
            // the end of the playlist: the first song comes back on screen, ready but not playing
            val first = try { q0.firstOrNull()?.let { api.openFavourite(it.id) } } catch (e: Exception) { null }
            queue = emptyList(); gen++
            if (first != null) openSong(first) else song = null
        }
    }
    LaunchedEffect(song) { if (song == null) overlay = "" }
    // a shared song (https://chordalicious.co.nz/s/...) was tapped: open it once the person is signed in
    val signedIn = me?.loggedIn == true
    LaunchedEffect(linkCode, signedIn) {
        if (linkCode.isNotEmpty() && signedIn) {
            try { val s = api.openLink(linkCode); queue = emptyList(); gen++; overlay = ""; openSong(s) } catch (e: Exception) { qNote = null }
            onLinkDone()
        }
    }
    // a YouTube / Spotify link shared to this app: open the song if it has been analysed, otherwise offer to keep it in the account for later
    var shareAsk by remember { mutableStateOf<String?>(null) }
    var shareNote by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sharedText, signedIn) {
        if (sharedText.isNotEmpty() && signedIn) {
            val link = Regex("https?://\\S+").findAll(sharedText).map { it.value }.firstOrNull { it.contains("youtu") || it.contains("spotify.com") }
            if (link == null) shareNote = "Share a YouTube song link to open it here."
            else try {
                val s = api.liveCache(link)
                if (s != null) { queue = emptyList(); gen++; overlay = ""; openSong(s) }
                else if (android.os.Build.VERSION.SDK_INT >= 29 && link.contains("youtu")) { queue = emptyList(); overlay = ""; song = null; homeAction = "yt:$link" }
                else shareAsk = link
            } catch (e: Exception) { shareNote = (e as? ApiError)?.msg ?: "Couldn't look that song up. Check your connection and try again." }
            onSharedDone()
        }
    }
    val startQueue: (List<PItem>, Int) -> Unit = { items, at ->
        // a song with no stored audio (a YouTube-linked one) that is tapped by name opens by itself, instead of being skipped over to the next one
        scope.launch {
            val s = try { items.getOrNull(at)?.let { api.openFavourite(it.id) } } catch (_: Exception) { null }
            if (s != null && s.audioUrl.isBlank() && s.localAudio.isBlank()) { queue = emptyList(); gen++; openSong(s) }
            else { queue = items; goTo(at, 1) }
        }
    }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("app", android.content.Context.MODE_PRIVATE) }
    var welcome by remember { mutableStateOf(false) }               // no landing page: the app opens straight to log in / create account (About still shows it)
    LaunchedEffect(refreshTick) { me = try { api.me() } catch (_: Exception) { Me(false) } }
    when {
        me == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        !me!!.loggedIn && welcome -> WelcomeScreen(onSignup = { prefs.edit().putBoolean("welcomed", true).apply(); welcome = false; signingUp = true }) { prefs.edit().putBoolean("welcomed", true).apply(); welcome = false }
        !me!!.loggedIn && signingUp -> SignupScreen(api, onBack = { signingUp = false })
        !me!!.loggedIn -> LoginScreen(api, onAbout = { welcome = true }, onSignup = { signingUp = true }) { scope.launch { me = try { api.me() } catch (_: Exception) { Me(false) } } }
        song != null -> Box(Modifier.fillMaxSize()) {
            key(gen) {
                ResultScreen(api, song!!, full = me!!.full,
                    queue = if (queue.isEmpty()) null else QueueCtl("Playlist ${qIdx + 1} / ${queue.size}" + (qNote?.let { " · $it" } ?: ""), prev = { goTo(qIdx - 1, -1) }, next = { goTo(qIdx + 1, 1) }),
                    holdPlayback = overlay.isNotEmpty(),
                    onHome = { a -> if (a == "file") { homeAction = a; queue = emptyList(); song = null } else overlay = a }) { queue = emptyList(); song = null }
            }
            // Favourites and Playlists open over the song screen, so Back returns to the song exactly as it was
            if (overlay == "favs") Box(Modifier.fillMaxSize().background(Cal.bg)) {
                FavouritesScreen(api, onOpen = { s -> overlay = ""; queue = emptyList(); gen++; openSong(s) }, onBack = { overlay = "" }, onPlaylists = { overlay = "playlists" })
            }
            if (overlay == "playlists") Box(Modifier.fillMaxSize().background(Cal.bg)) {
                PlaylistsScreen(api, onPlay = { items, i -> overlay = ""; startQueue(items, i) }, onBack = { overlay = "" })
            }
        }
        else -> { SyncPurchases(api) { scope.launch { me = try { api.me() } catch (_: Exception) { me } } }; HomeScreen(api, me!!, recents, onSong = openSong, onLogout = { scope.launch { api.logout(); me = Me(false) } }, onRefresh = { scope.launch { me = try { api.me() } catch (_: Exception) { me } } }, onPlay = startQueue, startAction = homeAction, onStarted = { homeAction = "" }) }
    }
    shareAsk?.let { l -> QueueOfferDialog(api, l) { shareAsk = null } }
    shareNote?.let { n -> AlertDialog(onDismissRequest = { shareNote = null }, containerColor = Cal.panel, text = { Text(n) }, confirmButton = { TextButton(onClick = { shareNote = null }) { Text("OK") } }) }
}

/** A song that nobody has analysed on the website yet: offer to keep its link in the account, where the website lists it ready to analyse. */
@Composable
fun QueueOfferDialog(api: Api, link: String, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf("ask") }          // ask, sending, sent, failed
    var info by remember { mutableStateOf("") }
    val isSpotify = link.contains("spotify")
    val send: () -> Unit = { state = "sending"; scope.launch { try { info = api.queueLink(link); state = "sent" } catch (e: Exception) { info = (e as? ApiError)?.msg ?: "Couldn't reach the server. Try again."; state = "failed" } } }
    AlertDialog(onDismissRequest = { if (state != "sending") onClose() }, containerColor = Cal.panel,
        title = { Text(if (state == "sent") "Sent to your account" else if (link.contains("spotify")) "Spotify links" else "Not analysed yet") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(when (state) {
            "sent" -> (if (info.isNotBlank()) "\u201C$info\u201D is" else "That song is") + " now waiting in your account. On a computer, open chordalicious.co.nz in Chrome or Edge, sign in, press Import a song, then Streaming link. It will be listed there. Once it has been analysed, it opens in this app too."
            "failed" -> info
            else -> if (link.contains("spotify")) "Spotify does not allow direct listening.\n\nTry a YouTube link for the same song: it can be played and analysed right here.\n\nPasted link analysis costs one APRA AMCOS track licence.\n\nChoose \u201CSend to my account\u201D for later analysis from the website."
                else "Nobody has analysed this song on the website yet, and new songs can't be analysed on a phone. Send it to your account to analyse later on a computer (Chrome or Edge)?\n\nNote: analysing a streaming link on the website uses one APRA AMCOS track licence (paid, and held in trust for APRA AMCOS). Uploading your own audio file to analyse is free.\n\nYou can also analyse it right here by playing it and letting your microphone listen, which is free, though it will be less accurate than the website."
            })
            if (isSpotify && (state == "ask" || state == "sending")) OutlinedButton(enabled = state == "ask", onClick = send, modifier = Modifier.fillMaxWidth()) { Text(if (state == "sending") "Sending\u2026" else "Send to my account") }
        } },
        confirmButton = {
            if (state == "sent" || state == "failed" || isSpotify) TextButton(onClick = onClose, enabled = state != "sending") { Text("OK") }
            else TextButton(enabled = state == "ask", onClick = send) { Text(if (state == "sending") "Sending\u2026" else "Send to my account") }
        },
        dismissButton = { if (state == "ask" && !isSpotify) TextButton(onClick = onClose) { Text("Not now") } })
}

@Composable
fun Header(sub: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Image(painterResource(R.drawable.badge), contentDescription = "Chord-A-Licious", modifier = Modifier.size(64.dp))
        Column {
            Text("Chord-A-Licious", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Cal.text)
            if (sub != null) Text(sub, fontSize = 13.sp, color = Cal.muted)
        }
    }
}

@Composable
fun Pill(text: String, color: androidx.compose.ui.graphics.Color = Cal.steel, modifier: Modifier = Modifier, fill: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Transparent, onClick: (() -> Unit)? = null) {
    Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(50)).background(fill).border(1.dp, color, RoundedCornerShape(50))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(horizontal = 8.dp, vertical = 5.dp))
}

@Composable
fun LoginScreen(api: Api, onAbout: () -> Unit, onSignup: () -> Unit = {}, onDone: () -> Unit) {
    val scope = rememberCoroutineScope(); val ctx = androidx.compose.ui.platform.LocalContext.current
    var email by remember { mutableStateOf("") }; var pw by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    val W = Color.White
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()) {
        HeroBanner("Chord-A-Licious", "Play what you love, love what you play")
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            EmailField(email, { email = it }, newAccount = false, modifier = Modifier.fillMaxWidth())
            PasswordField(pw, { pw = it }, "Password", newAccount = false, modifier = Modifier.fillMaxWidth())
            err?.let { Text(it, color = Cal.bad) }
            Button(enabled = !busy && email.isNotBlank() && pw.isNotBlank(), modifier = Modifier.fillMaxWidth().height(56.dp), onClick = {
                busy = true; err = null
                scope.launch { try { api.login(email.trim(), pw); onDone() } catch (e: ApiError) { err = e.msg } catch (e: Exception) { err = "Couldn't reach the server." }; busy = false }
            }) { Text(if (busy) "Logging in…" else "Log in", fontSize = 18.sp) }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                IconTile("Free account", Color(0xFF2E9E5B), listOf(IconOp("M12 5v14M5 12h14", stroke = W, sw = 2.6f)), onSignup, Modifier.weight(1f).height(116.dp))
                IconTile("Forgot password", Color(0xFF1E88E5), listOf(IconOp("M7 11V8a5 5 0 0110 0v3M6 11h12v9H6z", stroke = W, sw = 2f)), { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${BuildConfig.SERVER}/forgot"))) }, Modifier.weight(1f).height(116.dp))
                IconTile("About", Color(0xFFF57C00), listOf(IconOp("M12 11v6M12 7.5v.5M3 12a9 9 0 1018 0 9 9 0 00-18 0z", stroke = W, sw = 2.2f)), onAbout, Modifier.weight(1f).height(116.dp))
            }
        }
    }
}

private var homeCardIdx = 0   // which home card was showing last

@Composable
fun HomeScreen(api: Api, me: Me, recents: List<Song>, onSong: (Song) -> Unit, onLogout: () -> Unit, onRefresh: () -> Unit = {}, onPlay: (List<PItem>, Int) -> Unit = { _, _ -> }, startAction: String = "", onStarted: () -> Unit = {}) {
    val scope = rememberCoroutineScope(); val ctx = androidx.compose.ui.platform.LocalContext.current
    var busy by remember { mutableStateOf(false) }; var msg by remember { mutableStateOf<String?>(null) }
    var quip by remember { mutableStateOf("") }
    LaunchedEffect(busy) { if (busy) { val order = ROCK_QUIPS.shuffled(); var k = 0; while (true) { quip = order[k++ % order.size]; delay(3200) } } }
    var showFavs by remember { mutableStateOf(false) }
    var showPlaylists by remember { mutableStateOf(false) }
    var plHome by remember { mutableStateOf(false) }
    var showRec by remember { mutableStateOf(false) }
    var showAnalyse by remember { mutableStateOf(false) }      // the Analyse a Song chooser: microphone or another app
    var showCapture by remember { mutableStateOf(false) }
    var capturePrev by remember { mutableStateOf<Song?>(null) }          // the saved chords found for a pasted link, offered alongside "Analyse again"
    var captureChecking by remember { mutableStateOf(false) }      // a pasted link is being checked against songs analysed before
    var captureVideo by remember { mutableStateOf("") }        // a YouTube video to play inside the app while it is analysed      // analyse the sound another app is playing on this phone
    var showListen by remember { mutableStateOf(false) }       // analyse a song by listening to it through the microphone
    var queueLinkAsk by remember { mutableStateOf<String?>(null) }   // a pasted link nobody has analysed yet: offer to send it to the account
    // recognise a song playing nearby: listen through the microphone and ask the server's recognition database
    var listening by remember { mutableStateOf(false) }; var heardS by remember { mutableIntStateOf(0) }
    var idJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var recogniseIdle by remember { mutableStateOf(false) }          // the Recognise page, waiting for the person to press the microphone
    var stopNow by remember { mutableStateOf(false) }                // the microphone was pressed a second time: stop listening and check what was heard
    var retryMsg by remember { mutableStateOf<String?>(null) }        // why recognising failed, with a "Try again?" offer
    var micLevel by remember { mutableFloatStateOf(0f) }; var heardMs by remember { mutableIntStateOf(0) }; var micChecking by remember { mutableStateOf(false) }
    val LISTEN_S = 30
    fun startRecognise() {
        msg = null; retryMsg = null; stopNow = false; recogniseIdle = false; listening = true; heardS = 0; heardMs = 0; micLevel = 0f; micChecking = false
        idJob = scope.launch {
            var rec: android.media.AudioRecord? = null
            try {
                val inRate = 44100                                   // the one rate every phone records at natively; it is halved below for the recogniser (no phone-side resampling)
                val sr = 22050
                val minBuf = android.media.AudioRecord.getMinBufferSize(inRate, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT)
                // Music needs the raw sound. The ordinary microphone source runs the phone's voice clean-up (noise suppression and automatic gain), which treats a song playing nearby as noise and fades it out.
                val am = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                val sources = ArrayList<Int>()
                if (android.os.Build.VERSION.SDK_INT >= 24 && am.getProperty(android.media.AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") sources.add(android.media.MediaRecorder.AudioSource.UNPROCESSED)
                sources.add(android.media.MediaRecorder.AudioSource.VOICE_RECOGNITION); sources.add(android.media.MediaRecorder.AudioSource.MIC)
                var mic: android.media.AudioRecord? = null
                for (src in sources) {
                    val m = try { android.media.AudioRecord(src, inRate, android.media.AudioFormat.CHANNEL_IN_MONO, android.media.AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, inRate * 2)) } catch (_: Exception) { null }
                    if (m != null && m.state == android.media.AudioRecord.STATE_INITIALIZED) { mic = m; break } else try { m?.release() } catch (_: Exception) {}
                }
                if (mic == null) throw ApiError("Couldn't start the microphone.")
                rec = mic
                try { if (android.media.audiofx.NoiseSuppressor.isAvailable()) android.media.audiofx.NoiseSuppressor.create(mic.audioSessionId)?.enabled = false } catch (_: Exception) {}
                try { if (android.media.audiofx.AutomaticGainControl.isAvailable()) android.media.audiofx.AutomaticGainControl.create(mic.audioSessionId)?.enabled = false } catch (_: Exception) {}
                try { if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) android.media.audiofx.AcousticEchoCanceler.create(mic.audioSessionId)?.enabled = false } catch (_: Exception) {}
                mic.startRecording()
                val out = java.io.ByteArrayOutputStream(); val chunk = ShortArray(inRate / 10)       // 0.1 s at a time
                var nextTry = 6; var working = false; var found: Api.Ident? = null; var failure: String? = null
                var sawBusy = false; var noNet = false
                fun send(snap: ByteArray) = scope.launch { try { val h = api.identify(snap); if (h.match) found = h else if (h.busy) sawBusy = true; noNet = false } catch (e: ApiError) { failure = e.msg } catch (_: Exception) { noNet = true } finally { working = false } }
                var gotAny = false
                while (found == null && failure == null && !stopNow && out.size() < sr * 2 * LISTEN_S) {
                    val n = withContext(Dispatchers.IO) { mic.read(chunk, 0, chunk.size) }
                    if (n < 0) throw ApiError("The microphone stopped working.")
                    if (n > 0) {
                        var sumSq = 0.0; val half = ByteArray((n / 2) * 2)
                        for (i in 0 until n / 2) {                       // two samples averaged into one: 44.1 kHz down to 22.05 kHz
                            val v = (chunk[2 * i] + chunk[2 * i + 1]) / 2
                            half[2 * i] = (v and 0xFF).toByte(); half[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
                            sumSq += v.toDouble() * v
                        }
                        out.write(half)
                        val rms = Math.sqrt(sumSq / maxOf(1, n / 2)) / 32768.0
                        val db = 20.0 * Math.log10(rms + 1e-6)           // -60 dB (silence) to -12 dB (loud) across the meter
                        val raw = ((db + 60.0) / 48.0).coerceIn(0.0, 1.0).toFloat()
                        micLevel = if (raw > micLevel) raw else micLevel * 0.6f + raw * 0.4f
                        if (raw > 0.05f) gotAny = true
                    }
                    val secs = out.size() / (sr * 2); heardS = secs; heardMs = (out.size() * 1000L / (sr * 2)).toInt()
                    if (secs >= nextTry && !working) {
                        nextTry = secs + 4; working = true
                        send(out.toByteArray())
                    }
                }
                micLevel = 0f; micChecking = true
                try { mic.stop() } catch (_: Exception) {}
                if (found == null && failure == null) {                  // the microphone is off now; let the check in flight finish, then check everything heard
                    var w = 0; while (working && w < 200) { delay(50); w++ }
                    if (found == null && failure == null && out.size() >= sr * 2 * 3) {
                        working = true; send(out.toByteArray()).join()
                    }
                }
                val hit = found
                if (failure != null) msg = failure
                else if (hit == null) retryMsg =
                    if (noNet) "Couldn't reach the Chord-A-Licious server. Check your connection and try again."
                    else if (sawBusy) "The Chord-A-Licious server is busy right now, so your song couldn't be checked. Give it a moment and try again."
                    else if (!gotAny) "The microphone heard almost nothing. Check that nothing is covering it, turn the music up a little and hold your phone close to the speaker."
                    else "Couldn't recognise that song. Hold your phone right next to the speaker, away from other noise. It may also not be in the Chord-A-Licious recognition database yet."
                else {
                    val s = api.liveCacheKey(hit.key, if (hit.key.startsWith("yt:")) "https://www.youtube.com/watch?v=" + hit.key.removePrefix("yt:") else "")
                    if (s == null) msg = "Recognised ${hit.title}, but its saved chords are no longer available." else onSong(s)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: ApiError) { msg = e.msg
            } catch (e: Exception) { msg = "Couldn't listen (" + (e.message ?: e.javaClass.simpleName) + ")." }
            finally { try { rec?.stop() } catch (_: Exception) {}; try { rec?.release() } catch (_: Exception) {}; listening = false; micChecking = false; micLevel = 0f }
        }
    }
    val askMicId = rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) recogniseIdle = true else msg = "Chord-A-Licious needs the microphone to recognise a song. You can allow it in the phone's settings."
    }
    var showLink by remember { mutableStateOf(false) }         // open a song from a YouTube link (only songs already analysed on the website)
    var showImport by remember { mutableStateOf(false) }       // the Import a Song chooser: audio file or YouTube link
    var analysing by remember { mutableStateOf(false) }        // the full-screen "listening" scene
    var analyseJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var linkText by remember { mutableStateOf("") }
    var pendingUri by remember { mutableStateOf<Uri?>(null) }       // a file whose name matches a saved favourite
    var hit by remember { mutableStateOf<Fav?>(null) }
    var after by remember { mutableStateOf<Song?>(null) }           // an analysis whose title matches a saved favourite
    val msgErr = { e: Exception -> if (e is ApiError) e.msg else "That didn't work (" + e.javaClass.simpleName + ": " + (e.message ?: "no details") + "). Check your connection and try again." }
    fun analyse(uri: Uri, replace: String) {
        busy = true; msg = null; analysing = true
        analyseJob = scope.launch {
            try {
                val song = api.analyse(uri)
                if (replace.isNotEmpty()) { onSong(song.copy(favId = replace)) }
                else {
                    val h = try { matchFavourite(api.favourites(), song.title, song.artist) } catch (_: Exception) { null }
                    if (h != null) { after = song; hit = h } else onSong(song)
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) { msg = msgErr(e) }
            busy = false; analysing = false
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = true; msg = null
            scope.launch {
                // before any analysis is run: is this file already one of the person's favourites?
                val h = try { matchFavourite(api.favourites(), api.displayName(uri), "") } catch (_: Exception) { null }
                busy = false
                if (h != null) { pendingUri = uri; hit = h } else analyse(uri, "")
            }
        }
    }
    // arriving from a song screen's Favourites or Open File button
    LaunchedEffect(startAction) {
        if (startAction.startsWith("yt:")) {                                   // a link shared from the YouTube app: same as pasting it
            val text = startAction.removePrefix("yt:")
            val vid = ytVideoId(text)
            if (vid != null && android.os.Build.VERSION.SDK_INT >= 29) {
                captureVideo = vid; capturePrev = null; captureChecking = true; showCapture = true
                scope.launch {
                    try { val s = api.liveCache(text, info = false); if (s != null && showCapture) capturePrev = s } catch (_: Exception) { }
                    captureChecking = false
                }
            } else queueLinkAsk = text
        }
        when (startAction) { "favs" -> showFavs = true; "playlists" -> showPlaylists = true; "file" -> if (!busy) pick.launch(arrayOf("audio/*", "video/*", "application/x-ms-wmv", "application/vnd.ms-asf")) }
        if (startAction.isNotEmpty()) onStarted()
    }
    if (showRec) { RecordScreen(api, onSong = { showRec = false; onSong(it) }, onBack = { showRec = false }); return }
    if (showCapture) { CaptureScreen(api, video = captureVideo, checking = captureChecking, previous = capturePrev, onSong = { showCapture = false; captureVideo = ""; capturePrev = null; onSong(it) }, onBack = { showCapture = false; captureVideo = ""; capturePrev = null }); return }
    if (showListen) { RecordScreen(api, onSong = { showListen = false; onSong(it) }, onBack = { showListen = false }, songMode = true); return }
    if (showPlaylists) { PlaylistsScreen(api, onPlay = onPlay, onBack = { showPlaylists = false; if (!plHome) showFavs = true; plHome = false }); return }
    if (showFavs) { FavouritesScreen(api, onOpen = { onSong(it) }, onBack = { showFavs = false }, onPlaylists = { showFavs = false; showPlaylists = true }); return }
    hit?.let { h ->
        val dismiss = { hit = null; pendingUri = null; after = null }
        androidx.compose.ui.window.Dialog(onDismissRequest = dismiss) {
            val shape = RoundedCornerShape(28.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(Cal.panel).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(84.dp).clip(CircleShape).background(Color(0xFFF57C00)), Alignment.Center) {
                    SvgIcon(listOf(IconOp("M12 6v8M12 18v.5", stroke = Color.White, sw = 3.4f)), 24f, 24f, 46.dp)
                }
                Text("Already saved", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Cal.text)
                Text(h.title + (if (h.artist.isNotBlank()) " · ${h.artist}" else ""), fontSize = 15.sp, color = Cal.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2)
                Button(onClick = { hit = null; pendingUri = null; after = null; busy = true; scope.launch { try { onSong(api.openFavourite(h.id)) } catch (e: Exception) { msg = msgErr(e) }; busy = false } }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Open saved", fontSize = 16.sp) }
                OutlinedButton(onClick = { val u = pendingUri; val a = after; hit = null; pendingUri = null; after = null
                    if (a != null) onSong(a.copy(favId = h.id, favCat = h.category)) else if (u != null) analyse(u, h.id) }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(if (after != null) "Use new" else "Analyse again", fontSize = 16.sp) }
                TextButton(onClick = dismiss) { Text("Cancel") }
            }
        }
    }
    var account by remember { mutableStateOf(false) }
    var plans by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 108.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("On the Menu Today", fontSize = 20.sp, maxLines = 1, softWrap = false, fontWeight = FontWeight.Bold, color = Cal.text, modifier = Modifier.weight(1f).clickable { android.widget.Toast.makeText(ctx, "Chord-A-Licious version ${BuildConfig.VERSION_LABEL} (build ${BuildConfig.VERSION_CODE})", android.widget.Toast.LENGTH_LONG).show() })
            val orange = Color(0xFFC2410C)
            when (me.tier) {
                "pro" -> Pill("PRO", orange, Modifier.width(72.dp), fill = Color(0x22FB923C)) { plans = true }
                "trial" -> Pill("TRIAL · ${me.daysLeft}d", Cal.good, Modifier.width(104.dp)) { plans = true }
                else -> Pill("FREE", Cal.muted, Modifier.width(72.dp)) { plans = true }
            }
            Text("v" + BuildConfig.VERSION_LABEL.replace("-test", "-t"), fontSize = 10.sp, color = Cal.muted, maxLines = 1, softWrap = false)
        }
        if (account) AccountDialog(api, me, onLogout = { account = false; onLogout() }) { account = false }
        if (showLink) AlertDialog(onDismissRequest = { showLink = false }, containerColor = Cal.panel,
            title = { Text("Open a song from a link") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                    for ((i, st) in listOf(Triple("Paste", Color(0xFF1E88E5), "M10 14a4 4 0 005.7 0l3-3a4 4 0 00-5.7-5.7l-1 1M14 10a4 4 0 00-5.7 0l-3 3A4 4 0 0011 18.7l1-1"), Triple("Play", Color(0xFFE53935), "M8 5v14l11-7z"), Triple("Chords", Color(0xFF43A047), "M9 18V5l11-2v13M9 18a3 3 0 11-6 0 3 3 0 016 0zM20 16a3 3 0 11-6 0 3 3 0 016 0z")).withIndex()) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(60.dp).clip(CircleShape).background(st.second), Alignment.Center) { SvgIcon(listOf(IconOp(st.third, fill = if (i == 1) Color.White else null, stroke = if (i == 1) null else Color.White, sw = 2f)), 24f, 24f, 32.dp) }
                            Text(st.first, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
                        }
                        if (i < 2) Text("\u279C", fontSize = 20.sp, color = Cal.muted)
                    }
                }
                Text("Already analysed? It opens free. If not, 1 track (18c APRA AMCOS licence fee).", fontSize = 13.sp, color = Cal.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = linkText, onValueChange = { linkText = it }, singleLine = true, placeholder = { Text("https://youtu.be/…") }, modifier = Modifier.fillMaxWidth()) } },
            confirmButton = { TextButton(enabled = linkText.isNotBlank(), onClick = {
                showLink = false; msg = null
                val vid = ytVideoId(linkText)
                if (vid != null && android.os.Build.VERSION.SDK_INT >= 29) {
                    captureVideo = vid; capturePrev = null; captureChecking = true; showCapture = true                  // the screen opens at once; whether the song was analysed before is checked behind it
                    scope.launch {
                        try { val s = api.liveCache(linkText, info = false); if (s != null && showCapture) capturePrev = s }
                        catch (_: Exception) { }
                        captureChecking = false
                    }
                } else {
                busy = true
                scope.launch {
                    try {
                        android.widget.Toast.makeText(ctx, "Looking that song up…", android.widget.Toast.LENGTH_SHORT).show()
                        val s = api.liveCache(linkText)
                        if (s != null) onSong(s) else queueLinkAsk = linkText
                    }
                    catch (e: Exception) { msg = msgErr(e) }
                    busy = false
                } }
                }) { Text("Open song") } },
            dismissButton = { TextButton(onClick = { showLink = false }) { Text("Cancel") } })
        if (showAnalyse) androidx.compose.ui.window.Dialog(onDismissRequest = { showAnalyse = false }) {
            val shape = RoundedCornerShape(28.dp)
            Column(Modifier.fillMaxWidth().shadow(12.dp, shape).clip(shape)
                .background(Cal.panel) .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                GlowText("Analyse a song", 26.sp)
                Text("Where is the song playing?", fontSize = 14.sp, color = Cal.muted)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (kind in 0..1) {
                        val tint = if (kind == 0) Cal.steel else Color(0xFF1B7F4B)
                        Column(Modifier.weight(1f).height(184.dp).clip(RoundedCornerShape(22.dp)).background(tint.copy(alpha = 0.12f))
                            .border(2.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tint, tint.copy(alpha = 0.35f))), RoundedCornerShape(22.dp))
                            .clickable { showAnalyse = false; if (kind == 0) showListen = true else showCapture = true }.padding(vertical = 12.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                            Box(Modifier.height(56.dp), Alignment.Center) {
                                if (kind == 0) GlowIcon(48.dp) { c, sz -> MicGlyph(c, sz) }
                                else GlowOutline(listOf(IconOp("M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z", sw = 1.6f)), 24f, 24f, 48.dp)
                            }
                            GlowText(if (kind == 0) "Microphone" else "Direct audio", 14.sp, align = androidx.compose.ui.text.style.TextAlign.Center)
                            Text(if (kind == 0) "Hear it through the room" else "Straight from your music app", fontSize = 10.sp, lineHeight = 13.sp, maxLines = 2, color = Cal.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
                TextButton(onClick = { showAnalyse = false }) { GlowText("Cancel", 16.sp, weight = FontWeight.SemiBold) }
            }
        }
        if (showImport) androidx.compose.ui.window.Dialog(onDismissRequest = { showImport = false }) {
            val shape = RoundedCornerShape(28.dp)
            Column(Modifier.fillMaxWidth().shadow(12.dp, shape).clip(shape)
                .background(Cal.panel) .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
                GlowText("Import a song", 26.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (kind in 0..1) {
                        val tint = if (kind == 0) Cal.steel else Color(0xFFD32F2F)
                        Column(Modifier.weight(1f).height(184.dp).clip(RoundedCornerShape(22.dp)).background(tint.copy(alpha = 0.12f))
                            .border(2.dp, androidx.compose.ui.graphics.Brush.verticalGradient(listOf(tint, tint.copy(alpha = 0.35f))), RoundedCornerShape(22.dp))
                            .clickable { showImport = false; if (kind == 0) pick.launch(arrayOf("audio/*", "video/*", "application/x-ms-wmv", "application/vnd.ms-asf")) else { linkText = ""; msg = null; showLink = true } }.padding(vertical = 20.dp, horizontal = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(Modifier.height(78.dp), Alignment.Center) { ImportChoiceIcon(kind, 1.6f) }
                            GlowText(if (kind == 0) "Audio file" else "Streaming link", 15.sp, align = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
                TextButton(onClick = { showImport = false }) { GlowText("Cancel", 16.sp, weight = FontWeight.SemiBold) }
            }
        }
        if (recogniseIdle && !listening) RecogniseIdle(onStart = { startRecognise() }, onClose = { recogniseIdle = false })
        if (listening) ListeningOverlay("Hold your phone close to the music", mic = MicState(LISTEN_S, heardMs, micLevel, micChecking), onStop = if (micChecking) null else { { stopNow = true } }) {
            idJob?.cancel(); idJob = null; listening = false
        }
        retryMsg?.let { why ->
            AlertDialog(onDismissRequest = { retryMsg = null }, title = { Text("Try again?") }, text = { Text(why) },
                confirmButton = { TextButton(onClick = { retryMsg = null; if (me.full) recogniseIdle = true }) { Text("Try again") } },
                dismissButton = { TextButton(onClick = { retryMsg = null }) { Text("Close") } })
        }
        queueLinkAsk?.let { l -> QueueOfferDialog(api, l) { queueLinkAsk = null } }
        if (analysing) ListeningOverlay(quip, analysing = true) {
            api.cancelAnalysis(); analyseJob?.cancel(); analyseJob = null; analysing = false; busy = false; msg = "Cancelled."
        }
        if (plans) PlansDialog(me) { plans = false }
        val analyseGo = { if (android.os.Build.VERSION.SDK_INT >= 29) showAnalyse = true else showListen = true }
        // One big card per function; swipe left or right to move between them.
        class HomeCard(val label: String, val tint: Color, val wash: Color, val enabled: Boolean, val onClick: () -> Unit, val icon: @Composable () -> Unit)
        val white = Color.White
        val cards = listOf(
            HomeCard("Analyse a song", Cal.steel, Cal.cardActive, !busy && !listening, { analyseGo() }) { WaveGlyph(64.dp) },
            HomeCard("Recognise" + if (me.full) "" else " 🔒", Color(0xFF00897B), Color(0xFFD6F0EC), !busy && !listening, {
                if (!me.full) msg = "Recognising a song is part of Pro."
                else if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) recogniseIdle = true
                else askMicId.launch(android.Manifest.permission.RECORD_AUDIO)
            }) { androidx.compose.runtime.CompositionLocalProvider(LocalGlyphInk provides white) { GlowIcon(64.dp) { c, s -> EarGlyph(c, false, s) } } },
            HomeCard("Import", Color(0xFF1E88E5), Color(0xFFDCEBFB), !busy, { msg = null; showImport = true }) {
                androidx.compose.runtime.CompositionLocalProvider(LocalGlyphInk provides white) { GlowOutline(listOf(IconOp("M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1", sw = 1.6f)), 24f, 24f, 64.dp) } },
            HomeCard("Record" + if (me.full) "" else " 🔒", Color(0xFFE53935), Color(0xFFFCE0DF), !busy, { if (me.full) showRec = true else msg = "Recording yourself is part of Pro." }) {
                androidx.compose.runtime.CompositionLocalProvider(LocalGlyphInk provides white) { GlowIcon(64.dp) { c, s -> MicGlyph(c, s) } } },
            HomeCard("Favourites", Color(0xFFD81B60), Color(0xFFFADCE7), !busy, { showFavs = true }) {
                androidx.compose.runtime.CompositionLocalProvider(LocalGlyphInk provides white) { GlowIcon(64.dp) { c, s -> HeartGlyph(c, s) } } },
            HomeCard("Playlists", Color(0xFF7E57C2), Color(0xFFE8E0F6), !busy, { plHome = true; showPlaylists = true }) {
                androidx.compose.runtime.CompositionLocalProvider(LocalGlyphInk provides white) { GlowOutline(listOf(IconOp("M4 6h11M4 11h7M4 16h5M17 17V5l4-1v11M17 17a2.5 2.5 0 11-5 0 2.5 2.5 0 015 0z", sw = 1.6f)), 24f, 24f, 64.dp) } }
        )
        val half = Int.MAX_VALUE / 2
        val pager = androidx.compose.foundation.pager.rememberPagerState(initialPage = half - half % cards.size + homeCardIdx) { Int.MAX_VALUE }
        LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { homeCardIdx = it % cards.size } }   // remembered for when the person comes back to the home screen
        val curCard = cards[pager.settledPage % cards.size]
        val tintNow by androidx.compose.animation.animateColorAsState(curCard.tint, androidx.compose.animation.core.tween(450), label = "tintNow")
        val washNow by androidx.compose.animation.animateColorAsState(curCard.wash, androidx.compose.animation.core.tween(450), label = "washNow")
        androidx.compose.foundation.pager.HorizontalPager(pager, Modifier.fillMaxWidth(), pageSpacing = 12.dp) { page ->
            val i = page % cards.size
            val c = cards[i]
            Box(Modifier.fillMaxWidth().height(250.dp).clip(RoundedCornerShape(32.dp)).background(c.wash).clickable(enabled = c.enabled) { c.onClick() }, Alignment.Center) {
                Box(Modifier.size(250.dp).clip(CircleShape).background(c.tint.copy(alpha = 0.10f)))
                Box(Modifier.size(196.dp).clip(CircleShape).background(c.tint.copy(alpha = 0.14f)))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(128.dp).shadow(10.dp, CircleShape, spotColor = c.tint).clip(CircleShape).background(c.tint), Alignment.Center) { c.icon() }
                    Text(c.label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
                }
                Text("swipe for more  ›", fontSize = 12.sp, color = Cal.muted, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 12.dp))
                Row(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    cards.indices.forEach { d -> Box(Modifier.size(if (d == i) 8.dp else 6.dp).clip(CircleShape).background(if (d == i) c.tint else c.tint.copy(alpha = 0.3f))) }
                }
            }
        }
        msg?.let { Text(it, color = Cal.bad) }
        if (recents.isNotEmpty()) {
            Text("Recent", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Cal.muted, modifier = Modifier.padding(start = 6.dp, top = 4.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(washNow.copy(alpha = 0.45f).compositeOver(Cal.panel)).padding(8.dp)) {
                recents.forEach { r ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled = !busy) { onSong(r) }.padding(vertical = 8.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(washNow), Alignment.Center) { Text("♪", color = tintNow, fontSize = 18.sp) }
                        Column(Modifier.weight(1f)) {
                            Text(r.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Cal.text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            if (r.artist.isNotBlank()) Text(r.artist, color = Cal.muted, fontSize = 12.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        ChordOfTheMoment(Modifier.fillMaxWidth(), tint = tintNow, wash = washNow)
        if (!me.full) {
            Panel(Modifier.fillMaxWidth()) {
                Text("Go Pro", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("Unlimited songs and every feature.", color = Cal.muted)
                GoProButtons(api, { msg = it }, { onRefresh() })
            }
        }
    }
    Row(Modifier.align(Alignment.BottomCenter).padding(start = 36.dp, end = 36.dp, bottom = 18.dp).fillMaxWidth().height(68.dp).shadow(10.dp, RoundedCornerShape(34.dp)).clip(RoundedCornerShape(34.dp)).background(Cal.panel),
        horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(Cal.cardActive).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SvgIcon(listOf(IconOp("M4 11l8-7 8 7v9h-5v-6H9v6H4z", stroke = Cal.text, sw = 2f)), 24f, 24f, 22.dp); Text("Home", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
        }
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = !busy) { showFavs = true }, Alignment.Center) { GlowIcon(24.dp) { c, s -> HeartGlyph(c, s) } }
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = !busy) { plHome = true; showPlaylists = true }, Alignment.Center) {
            GlowOutline(listOf(IconOp("M4 6h11M4 11h7M4 16h5M17 17V5l4-1v11M17 17a2.5 2.5 0 11-5 0 2.5 2.5 0 015 0z", sw = 1.6f)), 24f, 24f, 24.dp) }
        Box(Modifier.size(48.dp).clip(CircleShape).clickable { account = true }, Alignment.Center) { SvgIcon(listOf(IconOp("M19.4 13a7.5 7.5 0 000-2l2-1.5-2-3.4-2.3.9a7.6 7.6 0 00-1.7-1L15 3.5h-4l-.4 2.5a7.6 7.6 0 00-1.7 1l-2.3-.9-2 3.4L6.6 11a7.5 7.5 0 000 2l-2 1.5 2 3.4 2.3-.9c.5.4 1.1.7 1.7 1l.4 2.5h4l.4-2.5c.6-.3 1.2-.6 1.7-1l2.3.9 2-3.4z", stroke = Cal.text, sw = 1.7f), IconOp("M12 9a3 3 0 100 6 3 3 0 000-6z", stroke = Cal.text, sw = 1.7f)), 24f, 24f, 26.dp) }
    }
    }
}

/** Plan, when it ends, and the APRA AMCOS tracks left, with a way to buy more. */
@Composable
fun AccountDialog(api: Api, shown: Me, onLogout: () -> Unit = {}, onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var me by remember { mutableStateOf(shown) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(Unit) { try { me = api.me() } catch (_: Exception) {} }
    val date = if (me.ends > 0) java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(java.util.Date(me.ends * 1000)) else ""
    var code by remember { mutableStateOf("") }; var codeMsg by remember { mutableStateOf("") }; var codeBusy by remember { mutableStateOf(false) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        @Composable fun Wash(tint: Color, wash: Color, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
            Column(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(wash).drawBehind {
                drawCircle(tint.copy(alpha = 0.10f), size.height * 0.9f, Offset(size.width * 0.95f, size.height * 0.1f))
                drawCircle(tint.copy(alpha = 0.12f), size.height * 0.55f, Offset(size.width * 0.95f, size.height * 0.1f))
            }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
        Column(Modifier.fillMaxSize().background(Cal.bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Your account", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Cal.text, modifier = Modifier.weight(1f))
                Box(Modifier.size(44.dp).clip(CircleShape).background(Cal.cardActive).clickable { onClose() }, Alignment.Center) { Text("✕", fontSize = 18.sp, color = Cal.text) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)) {
                // who you are and which plan you are on
                Wash(Cal.steel, Cal.cardActive) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(76.dp).shadow(8.dp, CircleShape, spotColor = Cal.steel).clip(CircleShape).background(Cal.steel), Alignment.Center) { Text(me.email.take(1).uppercase(), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold) }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(me.email, color = Cal.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            val planName = when (me.tier) { "pro" -> "PRO"; "trial" -> "PRO TRIAL"; else -> "FREE" }
                            val (pf, pb) = when (me.tier) { "pro" -> Color(0xFFB45309) to Color(0xFFFFE3B8); "trial" -> Color(0xFF00695C) to Color(0xFFC9EEE8); else -> Color(0xFF5E5E5E) to Color(0xFFE6E6E6) }
                            Text(planName, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, color = pf, modifier = Modifier.clip(CircleShape).background(pb).padding(horizontal = 14.dp, vertical = 4.dp))
                            Text(when (me.tier) {
                                "pro" -> if (date.isNotEmpty()) "Until $date" else "Pro"
                                "trial" -> if (date.isNotEmpty()) "Ends $date" else "Free trial of Pro"
                                else -> "Go Pro for everything" }, color = Cal.muted, fontSize = 13.sp)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Wash(Color(0xFF00897B), Color(0xFFD6F0EC), Modifier.weight(1f)) {
                        Text("${me.tracks}", fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF00544A))
                        Text("tracks left", fontSize = 13.sp, color = Color(0xFF00695C))
                    }
                    Wash(Color(0xFF1E88E5), Color(0xFFDCEBFB), Modifier.weight(1f)) {
                        Text(if (me.tier == "free") "Free" else "${me.daysLeft}", fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF0B3C74))
                        Text(if (me.tier == "free") "plan" else "days left", fontSize = 13.sp, color = Color(0xFF1565C0))
                    }
                }
                BuyTracksButton(api, Modifier.fillMaxWidth(), "Buy track packs", onChanged = { scope.launch { try { me = api.me() } catch (_: Exception) {} } })
                Wash(Color(0xFFD81B60), Color(0xFFFADCE7)) {
                    Text("Promo code", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF7D1747))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(code, { code = it; codeMsg = "" }, singleLine = true, label = { Text("Enter code") }, shape = RoundedCornerShape(18.dp), modifier = Modifier.weight(1f))
                        Button(enabled = code.length >= 6 && !codeBusy, shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD81B60)), onClick = { codeBusy = true; scope.launch { codeMsg = try { api.redeemPromo(code).also { me = api.me() } } catch (e: Exception) { "Couldn't reach the server." }; codeBusy = false } }) { Text("Apply") }
                    }
                    if (codeMsg.isNotEmpty()) Text(codeMsg, fontSize = 13.sp, color = if (codeMsg.startsWith("Code accepted")) Cal.good else Cal.bad)
                }
                Wash(Color(0xFF7E57C2), Color(0xFFE8E0F6), Modifier.clickable { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("${BuildConfig.SERVER}/account"))) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Manage on the website", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF3F2A78), modifier = Modifier.weight(1f))
                        Text("›", fontSize = 24.sp, color = Color(0xFF3F2A78))
                    }
                }
                Wash(Color(0xFFE53935), Color(0xFFFCE0DF), Modifier.clickable { onLogout() }) {
                    Text("Log out", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFB71C1C), modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}


/** Free versus Pro, the same table as the website's Free and Pro section. */
@Composable
fun PlansDialog(me: Me, onClose: () -> Unit) {
    val rows = listOf(
        Triple("Analyse streaming links*", "Pay 18c APRA AMCOS licence fee per track***", "Pay 18c APRA AMCOS licence fee per track***"),
        Triple("Record yourself playing", "Not included", "Included"),
        Triple("Saved favourites", "Up to 50", "Unlimited"),
        Triple("Print or save as PDF", "10 a day", "Unlimited"),
        Triple("Instruments", "Guitar", "Guitar, ukulele, banjo, mandolin, bass, keys"),
        Triple("Key change", "Included**", "Included**"),
        Triple("Tempo control", "Included", "Included"),
        Triple("Left-handed chords", "Included", "Included"),
        Triple("Capo", "Not included", "Included"),
        Triple("Tunings", "Standard only", "10 different tunings"),
        Triple("Chord shapes", "Open and barre", "Open, barre, triad, power"),
        Triple("Simplify", "Always on", "Switch on or off"),
        Triple("Edit chords in the grid", "Unlimited, open and barre shapes only", "Unlimited"),
        Triple("Edit a chord's finger shape", "Unlimited, open and barre shapes only", "Unlimited, all shapes"),
        Triple("Slow a measure", "One per song", "Any measures"),
        Triple("Drag and loop", "Included", "Included"),
        Triple("Metronome", "Included", "Included"),
        Triple("Lyric alignment", "Not included", "Included"),
        Triple("Busker mode", "Included", "Included"))
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Cal.bg).statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
            Text("Free and Pro", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Cal.text)
            Text("Every new account starts with 30 free days of Pro. After that, keep Free for as long as you like, or subscribe to Pro${if (Store.PRICES.isNotEmpty()) " for " + Store.PRICES else ""}.", color = Cal.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Spacer(Modifier.weight(1.1f)); Text("Free", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Cal.muted); Text("Pro", Modifier.weight(1.2f), fontWeight = FontWeight.Bold, color = Cal.good)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                rows.forEach { (a, f, p) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                        Text(a, Modifier.weight(1.1f).padding(end = 6.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
                        Text(f, Modifier.weight(1f).padding(end = 6.dp), fontSize = 13.sp, color = Cal.muted)
                        Text(p, Modifier.weight(1.2f), fontSize = 13.sp, color = Cal.text)
                    }
                    androidx.compose.material3.HorizontalDivider(color = Cal.border)
                }
                Text("* Only YouTube links work, on the website. ** Key changes aren't available for song links. *** Streaming links use APRA AMCOS tracks, on the website; uploading your own audio is always free.", fontSize = 11.sp, color = Cal.muted, modifier = Modifier.padding(top = 10.dp))
            }
            Text(when (me.tier) { "pro" -> "You're on Pro."; "trial" -> "You're on the Pro trial: ${me.daysLeft} days left."; else -> "You're on the Free version." }, color = Cal.steel, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            Button(onClick = onClose, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Close") }
        }
    }
}
