// Chord-A-Licious for Android - GPL-3.0-or-later. The analysis runs on the Chord-A-Licious server.
package nz.co.chordalicious.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okio.source
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Me(val loggedIn: Boolean, val email: String = "", val tier: String = "", val full: Boolean = false, val daysLeft: Int = 0, val ends: Long = 0, val tracks: Int = 0)
data class Bar(val num: Int, val chord: String, val detail: String?, val start: Double, val end: Double = 0.0)
data class Lyric(val t: Double, val text: String)
data class Song(val title: String, val artist: String, val key: String, val bpm: Double, val bars: List<Bar>,
                val audioUrl: String = "", val duration: Double = 0.0, val lyrics: List<Lyric> = emptyList(),
                val artUrl: String = "", val peaks: List<Float> = emptyList(), val favId: String = "", val favCat: String = "", val recording: Boolean = false,
                val linkUrl: String = "", val localAudio: String = "")
class Tpl(val mode: String, val i: Int, val sig: String, val inst: String, val tun: String, val name: String)
data class Fav(val id: String, val title: String, val artist: String, val category: String, val hasAudio: Boolean, val shared: Boolean = false, val canShare: Boolean = false, val unknownShare: Boolean = false, val art: String = "")
class ApiError(val msg: String, val upgrade: Boolean = false, val login: Boolean = false) : IOException(msg)

/** Encrypts the saved login token with a key that lives in the Android Keystore (the key can't be read out of the phone). */
object TokenVault {
    private const val ALIAS = "chordalicious_session"
    private fun key(): javax.crypto.SecretKey {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? javax.crypto.SecretKey)?.let { return it }
        val g = javax.crypto.KeyGenerator.getInstance(android.security.keystore.KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(android.security.keystore.KeyGenParameterSpec.Builder(ALIAS, android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }
    fun seal(plain: String): String? = try {
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding"); c.init(javax.crypto.Cipher.ENCRYPT_MODE, key())
        android.util.Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), android.util.Base64.NO_WRAP)
    } catch (_: Exception) { null }
    fun open(sealed: String): String? = try {
        val raw = android.util.Base64.decode(sealed, android.util.Base64.NO_WRAP)
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding"); c.init(javax.crypto.Cipher.DECRYPT_MODE, key(), javax.crypto.spec.GCMParameterSpec(128, raw.copyOfRange(0, 12)))
        String(c.doFinal(raw.copyOfRange(12, raw.size)))
    } catch (_: Exception) { null }
}

/** Keeps the server's session cookie between app starts, encrypted in private app storage. */
class PrefsCookieJar(ctx: Context) : CookieJar {
    private val ownHost = BuildConfig.SERVER.removePrefix("https://").substringBefore("/")
    private val p = ctx.getSharedPreferences("session", Context.MODE_PRIVATE)
    init {   // a token saved in plain text by an older version is encrypted once, then the plain copy is removed
        val old = p.getString("tok", null)
        if (old != null) { val sealed = TokenVault.seal(old); if (sealed != null) p.edit().putString("tok2", sealed).remove("tok").apply() }
    }
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val e = p.edit()
        for (c in cookies) if (c.name == "cal_session") {
            if (c.expiresAt < System.currentTimeMillis()) e.remove("tok").remove("tok2")
            else { val sealed = TokenVault.seal(c.value); if (sealed != null) e.putString("tok2", sealed).remove("tok") else e.putString("tok", c.value) }   // plain only if the Keystore is unavailable
        }
        e.apply()
    }
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (url.host != ownHost) return emptyList()          // never send the session to another site (album art etc.)
        val t = p.getString("tok2", null)?.let { TokenVault.open(it) } ?: p.getString("tok", null) ?: return emptyList()
        return listOf(Cookie.Builder().name("cal_session").value(t).domain(url.host).path("/").secure().httpOnly().build())
    }
    fun clear() = p.edit().clear().apply()
}

/** How many songs this phone has analysed by itself that the server has not been told about yet. Only a count is kept and sent, never song details. */
object LocalSongCount {
    private val lock = Any()
    private fun prefs(c: Context) = c.getSharedPreferences("stats", Context.MODE_PRIVATE)
    fun add(c: Context) = synchronized(lock) { val p = prefs(c); p.edit().putInt("local_songs", p.getInt("local_songs", 0) + 1).apply() }
    fun take(c: Context): Int = synchronized(lock) {
        val p = prefs(c); val have = p.getInt("local_songs", 0); val n = have.coerceIn(0, 25)
        if (n > 0) p.edit().putInt("local_songs", have - n).apply()
        n
    }
    fun giveBack(c: Context, n: Int) = synchronized(lock) { if (n > 0) { val p = prefs(c); p.edit().putInt("local_songs", p.getInt("local_songs", 0) + n).apply() } }
}

class Api(private val ctx: Context, private val base: String = BuildConfig.SERVER) {
    private val jar = PrefsCookieJar(ctx)
    private val http = OkHttpClient.Builder().cookieJar(jar)
        .addInterceptor { c ->                                                                              // so the server's statistics can tell the app from the website
            val n = LocalSongCount.take(ctx)
            val b = c.request().newBuilder().header("X-Client", "android").header("X-App-Version", BuildConfig.VERSION_NAME)
            if (n > 0) b.header("X-Songs-Local", n.toString())                                              // a number only: songs this phone analysed by itself since the server last heard
            var counted = false
            try { c.proceed(b.build()).also { counted = it.header("X-Songs-Counted") != null } }
            finally { if (n > 0 && !counted) LocalSongCount.giveBack(ctx, n) }                              // not acknowledged (offline, signed out): keep the number for the next request
        }
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).writeTimeout(120, TimeUnit.SECONDS).build()

    private fun detail(r: Response): ApiError {
        val body = r.body?.string().orEmpty()
        val msg = try { JSONObject(body).optString("detail") } catch (_: Exception) { "" }
        return ApiError(msg.ifBlank { "The server said ${r.code}." }, upgrade = r.code == 402 || r.code == 403, login = r.code == 401)
    }

    suspend fun me(): Me = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$base/me").build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            val j = JSONObject(r.body!!.string())
            if (!j.optBoolean("logged_in")) Me(false)
            else Me(true, j.optString("email"), j.optString("tier"), j.optBoolean("full"), j.optInt("days_left"), j.optLong("ends"), j.optJSONObject("tracks")?.optInt("balance") ?: 0)
        }
    }

    /** Redeems a school / promo code (the website's /account/promo). The page it answers with is HTML, so the result is judged by whether Pro now runs longer. */
    suspend fun redeemPromo(code: String): String = withContext(Dispatchers.IO) {
        val before = me()
        val form = FormBody.Builder().add("code", code.trim()).build()
        http.newCall(Request.Builder().url("$base/account/promo").post(form).build()).execute().use { r ->
            if (r.code == 429) return@withContext "Too many tries. Please wait a while."
            if (r.code == 401) throw detail(r)
        }
        val after = me()
        if (after.ends > before.ends || (before.tier != "pro" && after.tier == "pro")) "Code accepted. Pro is on."
        else "That code didn't work. It may be wrong, used up or expired, or this account has already used a code."
    }

    suspend fun login(email: String, password: String) = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().add("email", email).add("password", password).add("next", "/me").build()
        http.newCall(Request.Builder().url("$base/login").post(form).build()).execute().use { r ->
            if (r.code == 401) throw ApiError("That e-mail and password don't match.")
            if (r.code == 403) throw ApiError("Please confirm your e-mail first (check your inbox), then log in.")
            if (r.code == 429) throw ApiError("Too many attempts. Please wait a few minutes.")
            if (!r.isSuccessful) throw detail(r)
        }
        if (!me().loggedIn) throw ApiError("Log in failed. Please try again.")
    }

    /** Creates an account from inside the app; the server e-mails a confirmation link. */
    suspend fun signup(email: String, password: String) = withContext(Dispatchers.IO) {
        val form = FormBody.Builder().add("email", email).add("password", password).add("agree", "1").add("json", "1").add("src", "android").build()
        http.newCall(Request.Builder().url("$base/signup").post(form).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
        }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        try { http.newCall(Request.Builder().url("$base/logout").post(FormBody.Builder().build()).build()).execute().close() } catch (_: Exception) {}
        jar.clear()
    }

    /** Uploads the chosen audio file and returns the chords. */
    suspend fun analyse(uri: Uri, nameOverride: String? = null): Song {
        cancelled = false
        try {
            return analyseLocal(uri, nameOverride).also { LocalSongCount.add(ctx) }                    // on this phone: no server needed (counted, as a number only, for the usage statistics)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: nz.co.chordalicious.app.engine.AnalysisCancelled) { throw kotlinx.coroutines.CancellationException("Cancelled")
        } catch (e: Throwable) {
            android.util.Log.w("ChordALicious", "On-device analysis not used (" + e.javaClass.simpleName + ": " + e.message + "), asking the server instead")
        }
        return analyseOnServer(uri, nameOverride)
    }

    fun cleanTitleArtist(raw: String, artist0: String): Pair<String, String> {
        val noise = Regex("(official|video|audio|lyrics?|lyric video|hd|hq|4k|remaster(ed)?|live|visuali[sz]er)", RegexOption.IGNORE_CASE)
        var title = raw.trim(); var artist = artist0.trim().replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")   // YouTube auto-channels are "Artist - Topic"
        title = Regex("\\([^)]*\\)|\\[[^\\]]*\\]").replace(title) { if (noise.containsMatchIn(it.value)) "" else it.value }
        title = Regex("\\s{2,}").replace(title, " ").trim(' ', '-', '\u2013', '\u2014')
        val tail = Regex("(?:\\s+|\\s*[-\u2013\u2014|:]\\s*)(?:hd|hq|4k|official(?: music)?(?: video| audio)?|lyrics?(?: video)?|music video)$", RegexOption.IGNORE_CASE)
        repeat(3) {                                                      // "Rain HD", "Song Official Video": bare noise words left on the end of the title
            val t2 = tail.replace(title, "").trim(' ', '-', '\u2013', '\u2014')
            if (t2.isNotEmpty() && t2 != title) title = t2
        }
        if (title.contains(" - ")) {
            val left = title.substringBefore(" - "); val right = title.substringAfter(" - ")
            if (artist.isEmpty() || left.lowercase().contains(artist.lowercase())) { if (artist.isEmpty()) artist = left.trim(); title = right.trim() }
            else if (!right.lowercase().contains(artist.lowercase()) && left.trim().split(Regex("\\s+")).size <= 4 && right.isNotBlank() && !noise.containsMatchIn(right) && !right.contains(" - ")) {
                artist = left.trim(); title = right.trim()      // "Prince - Purple Rain" tagged with the uploader's channel as artist: the title says who it is
            }
        }
        return Pair(title, artist)
    }

    /** The whole analysis on this phone: decode, listen (the engine), tags and artwork from the file itself. Lyrics are fetched if the server can be reached. */
    private suspend fun analyseLocal(uri: Uri, nameOverride: String? = null): Song = withContext(Dispatchers.Default) {
        val stop = { !isActive || cancelled }
        val name = nameOverride ?: displayName(uri).ifBlank { "song" }
        ctx.cacheDir.listFiles { x -> x.name.startsWith("local_") }?.forEach { it.delete() }
        val ext = name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(5).ifBlank { "mp3" }
        val f = File(ctx.cacheDir, "local_${System.nanoTime()}.$ext")
        ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { o -> i.copyTo(o) } } ?: throw ApiError("Couldn't read that file.")
        try {
            val y = nz.co.chordalicious.app.engine.AudioDecoder.decode(ctx, Uri.fromFile(f), 10 * 60, stop)
            val res = nz.co.chordalicious.app.engine.Engine(cancelled = stop).transcribe(y, nz.co.chordalicious.app.engine.Engine.SR, true)
            if (res.measures.isEmpty()) throw ApiError("No chords were found in that file.")
            // title, artist and artwork: the file's own tags first, then its name
            var tagTitle = ""; var tagArtist = ""; var art = ""
            try {
                val mr = android.media.MediaMetadataRetriever()
                try {
                    mr.setDataSource(f.absolutePath)
                    tagTitle = mr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE) ?: ""
                    tagArtist = mr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: ""
                    mr.embeddedPicture?.let { b ->
                        val mime = if (b.size > 3 && b[0] == 0x89.toByte()) "image/png" else "image/jpeg"
                        art = "data:$mime;base64," + android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP)
                    }
                } finally { mr.release() }
            } catch (_: Exception) {}
            val (title, artist) = if (tagTitle.isNotBlank()) cleanTitleArtist(tagTitle, tagArtist) else cleanTitleArtist(name.substringBeforeLast('.').replace('_', ' '), "")
            var song = parse(JSONObject(res.toJson(title, artist))).copy(artUrl = art, localAudio = f.absolutePath)
            // lyrics and better artwork, if the server happens to be reachable (never needed, never waited for long)
            try {
                val u = "$base/live-info".toHttpUrl().newBuilder().addQueryParameter("title", title).addQueryParameter("artist", artist)
                    .addQueryParameter("duration", song.duration.toString()).build()
                val quick = http.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()
                quick.newCall(Request.Builder().url(u).build()).execute().use { r ->
                    if (r.isSuccessful) {
                        val k = JSONObject(r.body!!.string()); val ll = k.optJSONArray("lyric_lines")
                        val lyr = if (ll == null) emptyList() else (0 until ll.length()).mapNotNull { i -> val o = ll.optJSONObject(i) ?: return@mapNotNull null; val t = o.optString("text", ""); if (t.isBlank()) null else Lyric(o.optDouble("t", 0.0), t) }
                        song = song.copy(lyrics = lyr, artUrl = if (art.isBlank() && k.optString("art_url").isNotBlank()) k.optString("art_url") else art)
                    }
                }
            } catch (_: Exception) {}
            song
        } catch (e: Throwable) { f.delete(); throw e }
    }

    private suspend fun analyseOnServer(uri: Uri, nameOverride: String? = null): Song = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        var name = nameOverride ?: "song.mp3"
        if (nameOverride == null) cr.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) } }
        cr.openInputStream(uri)?.close() ?: throw ApiError("Couldn't read that file.")
        // streamed from the file, never held in memory: a long video is fine
        val body = object : okhttp3.RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength(): Long = try { cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L } catch (_: Exception) { -1L }
            override fun writeTo(sink: okio.BufferedSink) { cr.openInputStream(uri)?.use { sink.writeAll(it.source()) } ?: throw IOException("Couldn't read that file.") }
        }
        upload(body, name, false)
    }

    /** The person's own playing, recorded on the phone: sent as a recording (Pro). */
    suspend fun analyseRecording(file: File, title: String): Song = withContext(Dispatchers.IO) {
        val clean = title.replace(Regex("[^A-Za-z0-9 _()'-]"), "").trim().ifBlank { "My recording" }
        upload(file.readBytes().toRequestBody("application/octet-stream".toMediaType()), "$clean.m4a", true).copy(recording = true)
    }

    @Volatile private var activeCall: okhttp3.Call? = null
    @Volatile private var cancelled = false
    private fun call0Cancelled() = activeCall?.isCanceled() == true
    /** Stops an analysis that is in progress (the Cancel button on the listening screen). */
    fun cancelAnalysis() { cancelled = true; activeCall?.cancel() }

    private suspend fun upload(fileBody: okhttp3.RequestBody, name: String, recording: Boolean): Song {
        cancelled = false
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", name, fileBody).build()
        // A dropped connection (a stale one reused from the pool, or a hiccup on the way up) is retried on a fresh connection, as the website does.
        var attempt = 0
        while (true) {
            try {
                http.connectionPool.evictAll()
                val req = Request.Builder().url("$base/predict-chords?sevenths=true" + if (recording) "&recording=true" else "").header("Connection", "close").post(body).build()
                val call = http.newCall(req); activeCall = call
                return call.execute().use { r ->
                    if (!r.isSuccessful) throw detail(r)
                    parse(JSONObject(r.body!!.string()))
                }
            } catch (e: ApiError) { throw e
            } catch (e: IOException) { if (cancelled || call0Cancelled()) throw kotlinx.coroutines.CancellationException("Cancelled"); if (++attempt > 2) throw e; delay(500L * attempt) }
        }
    }

    fun displayName(uri: Uri): String {
        var name = ""
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) { val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = c.getString(i) ?: "" } }
        return name
    }

    // ---- Chord templates ("always play this chord like this"), kept on the account and shared with the website
    suspend fun templates(): Map<String, Tpl> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$base/me/templates").build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            val o = JSONObject(r.body!!.string()).optJSONObject("templates") ?: return@use emptyMap<String, Tpl>()
            o.keys().asSequence().associateWith { k -> val v = o.getJSONObject(k); Tpl(v.optString("mode"), v.optInt("i"), v.optString("sig"), v.optString("inst"), v.optString("tun"), v.optString("name")) }
        }
    }

    suspend fun saveTemplates(m: Map<String, Tpl>) = withContext(Dispatchers.IO) {
        val o = JSONObject(); m.forEach { (k, v) -> o.put(k, JSONObject().put("mode", v.mode).put("i", v.i).put("sig", v.sig).put("inst", v.inst).put("tun", v.tun).put("name", v.name)) }
        val body = JSONObject().put("templates", o).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/me/templates").put(body).build()).execute().use { r -> if (!r.isSuccessful) throw detail(r) }
    }

    /** Asks before each print: Free accounts get a few a day. Returns null when allowed, else the reason. */
    suspend fun usePrint(): String? = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$base/me/print").post("".toRequestBody(null)).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            val j = JSONObject(r.body!!.string())
            if (j.optBoolean("ok", true)) null else "Free accounts can print ${j.optInt("limit", 3)} times a day. Go Pro for unlimited printing."
        }
    }

    /** A YouTube link to a song someone has already analysed on the website: its saved chords come back (no listening or analysing here). Null when nobody has analysed it yet. */
    suspend fun liveCache(link: String, info: Boolean = true): Song? = withContext(Dispatchers.IO) {
        val id = ytVideoId(link)
        if (id != null) return@withContext liveCacheKey("yt:$id", "https://www.youtube.com/watch?v=$id", info)
        val sp = Regex("open\\.spotify\\.com/(?:intl-[a-z]+/)?(?:embed/)?(track|album|playlist|episode|show)/([A-Za-z0-9]{10,30})").find(link)
        if (sp != null) return@withContext liveCacheKey("sp:${sp.groupValues[1]}:${sp.groupValues[2]}", "", info)
        throw ApiError("Paste a YouTube link to the song.")
    }

    /** Sends a link to the account's waiting list: it shows up on the website, ready to analyse on a computer. Returns the title if the server found one. */
    suspend fun queueLink(link: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("link", link).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/me/queue").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            JSONObject(r.body!!.string()).optString("title", "")
        }
    }

    /** Synced lyrics for an artist and title (empty when none are found). */
    suspend fun findLyrics(artist: String, title: String, duration: Double): List<Lyric> = withContext(Dispatchers.IO) {
        val u = "$base/lyrics".toHttpUrl().newBuilder().addQueryParameter("artist", artist).addQueryParameter("title", title).addQueryParameter("duration", duration.toString()).build()
        val j = http.newCall(Request.Builder().url(u).build()).execute().use { r -> if (!r.isSuccessful) throw detail(r); JSONObject(r.body!!.string()) }
        val ll = j.optJSONArray("lyric_lines") ?: return@withContext emptyList()
        (0 until ll.length()).mapNotNull { k -> val o = ll.optJSONObject(k) ?: return@mapNotNull null; val t = o.optString("text", ""); if (t.isBlank()) null else Lyric(o.optDouble("t", 0.0), t) }
    }

    /** One set of lyrics the server found for a song (several can be found; the person picks). */
    data class LyricOption(val artist: String, val title: String, val album: String, val duration: Double, val exact: Boolean, val lines: List<Lyric>)

    /** Every different set of synced lyrics for an artist and title, closest match first (empty when none). */
    suspend fun findLyricOptions(artist: String, title: String, duration: Double): List<LyricOption> = withContext(Dispatchers.IO) {
        val u = "$base/lyrics/options".toHttpUrl().newBuilder().addQueryParameter("artist", artist).addQueryParameter("title", title).addQueryParameter("duration", duration.toString()).build()
        val j = http.newCall(Request.Builder().url(u).build()).execute().use { r -> if (!r.isSuccessful) throw detail(r); JSONObject(r.body!!.string()) }
        val arr = j.optJSONArray("options") ?: return@withContext emptyList()
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val ll = o.optJSONArray("lines") ?: return@mapNotNull null
            val lines = (0 until ll.length()).mapNotNull { k -> val x = ll.optJSONObject(k) ?: return@mapNotNull null; val t = x.optString("text", ""); if (t.isBlank()) null else Lyric(x.optDouble("t", 0.0), t) }
            if (lines.isEmpty()) null else LyricOption(o.optString("artist"), o.optString("title"), o.optString("album"), o.optDouble("duration", 0.0), o.optBoolean("exact"), lines)
        }
    }

    /** Remembers which artist/title a favourite's lyrics are looked up under (or that it should have none). */
    suspend fun setFavLyrics(favId: String, artist: String, title: String, none: Boolean) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("artist", artist).put("title", title).put("none", none).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/favourites/$favId/lyrics").put(body).build()).execute().use { r -> if (!r.isSuccessful) throw detail(r) }
    }

    /** The saved analysis for a recognition-database key ("yt:ID", "up:HASH", ...), or null when there is none. */
    suspend fun liveCacheKey(key: String, ytLink: String = "", info: Boolean = true): Song? = withContext(Dispatchers.IO) {
        val u = "$base/live-cache".toHttpUrl().newBuilder().addQueryParameter("key", key).build()
        val j = http.newCall(Request.Builder().url(u).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            JSONObject(r.body!!.string())
        }
        if (!j.optBoolean("hit")) return@withContext null
        if (j.optString("key").isBlank()) j.put("key", j.optString("key_name"))
        if (ytLink.isNotBlank()) j.put("yt_link", ytLink)
        if (info) try {                                         // lyrics and artwork are fetched fresh, as the website does (never stored)
            val u = "$base/live-info".toHttpUrl().newBuilder().addQueryParameter("title", j.optString("title")).addQueryParameter("artist", j.optString("artist"))
                .addQueryParameter("duration", j.optDouble("duration", 0.0).toString()).build()
            http.newCall(Request.Builder().url(u).build()).execute().use { r ->
                if (r.isSuccessful) { val k = JSONObject(r.body!!.string()); j.put("lyric_lines", k.optJSONArray("lyric_lines") ?: org.json.JSONArray()); if (k.optString("art_url").isNotBlank()) j.put("art_url", k.optString("art_url")) }
            }
        } catch (_: Exception) {}
        parse(j)
    }

    /** The title and channel of a YouTube video (cleaned into song title and artist), or null when YouTube does not say. */
    suspend fun ytTitle(id: String): Pair<String, String>? = withContext(Dispatchers.IO) {
        try {
            val u = "https://www.youtube.com/oembed".toHttpUrl().newBuilder().addQueryParameter("format", "json").addQueryParameter("url", "https://www.youtube.com/watch?v=$id").build()
            http.newBuilder().callTimeout(5, TimeUnit.SECONDS).build().newCall(Request.Builder().url(u).build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val j = JSONObject(r.body!!.string()); val t = j.optString("title"); if (t.isBlank()) null else cleanTitleArtist(t, j.optString("author_name"))
            }
        } catch (_: Exception) { null }
    }

    /** The live-analysis socket the website uses: 22050 Hz mono 16-bit sound goes up, chords come back as the song plays. */
    fun liveSocket(l: okhttp3.WebSocketListener): okhttp3.WebSocket {
        val c = http.newBuilder().readTimeout(0, TimeUnit.SECONDS).pingInterval(20, TimeUnit.SECONDS).build()
        return c.newWebSocket(Request.Builder().url("$base/ws/live").build(), l)
    }

    /** The finished live analysis as a song, with lyrics and artwork fetched fresh as for any other song. */
    suspend fun songFromLive(d: JSONObject, title: String, artist: String, videoId: String = ""): Song = withContext(Dispatchers.IO) {
        d.put("title", title).put("artist", artist)
        if (videoId.isNotBlank()) d.put("yt_link", "https://www.youtube.com/watch?v=$videoId")         // remember which video this was, so a favourite can replay it
        try {
            val u = "$base/live-info".toHttpUrl().newBuilder().addQueryParameter("title", title).addQueryParameter("artist", artist)
                .addQueryParameter("duration", d.optDouble("duration", 0.0).toString()).build()
            http.newCall(Request.Builder().url(u).build()).execute().use { r ->
                if (r.isSuccessful) { val k = JSONObject(r.body!!.string()); d.put("lyric_lines", k.optJSONArray("lyric_lines") ?: org.json.JSONArray()); if (k.optString("art_url").isNotBlank()) d.put("art_url", k.optString("art_url")) }
            }
        } catch (_: Exception) {}
        parse(d)
    }

    /** A few seconds heard through the microphone (16-bit mono PCM at 22050 Hz): is it a song the server already knows? */
    class Ident(val match: Boolean, val key: String, val title: String, val artist: String, val busy: Boolean = false)
    suspend fun identify(pcm: ByteArray): Ident = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$base/identify").post(pcm.toRequestBody("application/octet-stream".toMediaType())).build()
        http.newCall(req).execute().use { r ->
            if (r.code == 503) return@use Ident(false, "", "", "", busy = true)
            if (!r.isSuccessful) throw detail(r)
            val j = JSONObject(r.body!!.string())
            Ident(j.optBoolean("match"), j.optString("key"), j.optString("title"), j.optString("artist"))
        }
    }

    // ---- Favourites (same endpoints as the website)
    suspend fun favourites(): List<Fav> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$base/favourites").build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            val a = JSONObject(r.body!!.string()).optJSONArray("favourites") ?: return@use emptyList<Fav>()
            (0 until a.length()).map { val o = a.getJSONObject(it); Fav(o.optString("id"), o.optString("title"), o.optString("artist"), o.optString("category"), o.optBoolean("has_audio"), o.optBoolean("shared"), o.optBoolean("has_audio") && o.optString("kind") != "recording" && !o.optBoolean("linked"), art = o.optString("art_url")) }
        }
    }

    /** Playlists live on the account (the same ones the website shows). */
    suspend fun playlists(): Pair<List<PList>, Int> = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$base/me/playlists").build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            val p = JSONObject(r.body!!.string()).optJSONObject("playlists") ?: return@use Pair(emptyList<PList>(), 0)
            val a = p.optJSONArray("lists") ?: return@use Pair(emptyList<PList>(), 0)
            val out = (0 until a.length()).map { i ->
                val o = a.getJSONObject(i); val it = o.optJSONArray("items")
                PList(o.optString("name"), if (it == null) emptyList() else (0 until it.length()).map { k -> val x = it.getJSONObject(k); PItem(x.optString("id"), x.optString("title"), x.optString("artist")) }, o.optString("resume"), o.optJSONArray("orig")?.let { oa -> (0 until oa.length()).map { k -> oa.optString(k) } } ?: emptyList())
            }
            Pair(out, p.optInt("sel", 0))
        }
    }

    /** Remembers which song a playlist has reached (null = it played right through), so it can be carried on later, here or on the website. */
    suspend fun markResume(items: List<PItem>, id: String?) = withContext(Dispatchers.IO) {
        val p = http.newCall(Request.Builder().url("$base/me/playlists").build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r); JSONObject(r.body!!.string()).optJSONObject("playlists") } ?: return@withContext
        val a = p.optJSONArray("lists") ?: return@withContext
        val ids = items.map { it.id }
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i); val it = o.optJSONArray("items") ?: continue
            if ((0 until it.length()).map { k -> it.getJSONObject(k).optString("id") } != ids) continue
            if (id == null) { if (!o.has("resume")) return@withContext; o.remove("resume") } else { if (o.optString("resume") == id) return@withContext; o.put("resume", id) }
            val body = p.toString().toRequestBody("application/json".toMediaType())
            http.newCall(Request.Builder().url("$base/me/playlists").put(body).build()).execute().use { r -> if (!r.isSuccessful) throw detail(r) }
            return@withContext
        }
    }

    suspend fun savePlaylists(lists: List<PList>, sel: Int) = withContext(Dispatchers.IO) {
        val a = org.json.JSONArray()
        lists.forEach { l -> a.put(JSONObject().put("name", l.name).put("items", org.json.JSONArray().also { arr -> l.items.forEach { arr.put(JSONObject().put("id", it.id).put("title", it.title).put("artist", it.artist)) } }).also { o -> if (l.resume.isNotBlank()) o.put("resume", l.resume); if (l.orig.size > 1) o.put("orig", org.json.JSONArray(l.orig)) }) }
        val body = JSONObject().put("lists", a).put("sel", sel).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/me/playlists").put(body).build()).execute().use { r -> if (!r.isSuccessful) throw detail(r) }
    }

    suspend fun openFavourite(id: String): Song = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$base/favourites/$id").build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            val j = JSONObject(r.body!!.string())
            parse(j).copy(favId = id, favCat = j.optString("category"))
        }
    }

    /** A shareable web link (https://chordalicious.co.nz/s/...) for one of the person's Favourites. Chords only, or the YouTube link if it has one. */
    suspend fun makeLink(favId: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("own", false).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/favourites/$favId/link").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            JSONObject(r.body!!.string()).getString("url")
        }
    }

    /** Opens a song somebody shared with a link. */
    suspend fun openLink(code: String): Song = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$base/link/" + java.net.URLEncoder.encode(code, "UTF-8")).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            parse(JSONObject(r.body!!.string()))
        }
    }

    /** Changes a saved favourite's name, artist and category without touching its chords (same endpoint as the website's Edit Favourite). */
    suspend fun editFavourite(id: String, title: String, artist: String, category: String, share: Boolean) = withContext(Dispatchers.IO) {
        val j = JSONObject().put("title", title).put("artist", artist).put("category", category).put("share", share)
        http.newCall(Request.Builder().url("$base/favourites/$id/details").put(j.toString().toRequestBody("application/json".toMediaType())).build()).execute().use { r -> if (!r.isSuccessful) throw detail(r) }
    }

    suspend fun deleteFavourite(id: String) = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$base/favourites/$id").delete().build()).execute().use { r -> if (!r.isSuccessful) throw detail(r) }
    }

    /** Saves the song as it is now (edits included). Passing an existing id replaces that favourite. Returns its id. */
    suspend fun saveFavourite(song: Song, bars: List<Bar>, chords: List<String>, edited: Set<Int>, category: String, id: String, share: Boolean = false): String = withContext(Dispatchers.IO) {
        val ms = org.json.JSONArray()
        bars.forEachIndexed { i, b ->
            val o = JSONObject().put("num", i + 1).put("chord", chords[i]).put("start", b.start).put("end", if (b.end > b.start) b.end else (bars.getOrNull(i + 1)?.start ?: song.duration))
                .put("edited", i in edited)
            if (b.detail != null && i !in edited) o.put("detail", JSONObject().put("chord", b.detail))
            ms.put(o)
        }
        val pk = org.json.JSONArray(); song.peaks.forEach { pk.put(it.toDouble()) }
        var audioId = song.audioUrl.substringAfterLast('/')
        if (audioId.isBlank() && song.localAudio.isNotBlank() && !song.recording) {            // analysed on this phone: send the audio copy along (best effort)
            try {
                val af = File(song.localAudio)
                val up = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", af.name, af.asRequestBody("application/octet-stream".toMediaType())).build()
                http.newCall(Request.Builder().url("$base/audio-copy").post(up).build()).execute().use { r -> if (r.isSuccessful) audioId = JSONObject(r.body!!.string()).optString("audio_id") }
            } catch (_: Exception) {}
        }
        val j = JSONObject().put("id", id).put("category", category).put("title", song.title).put("artist", song.artist)
            .put("duration", song.duration).put("bpm", song.bpm).put("key_text", if (song.key.isBlank()) "" else "Key: " + song.key).put("peaks", pk).put("measures", ms)
            .put("audio_id", audioId).put("yt_link", song.linkUrl).put("share", share && !song.recording).put("kind", if (song.recording) "recording" else "")
        if (song.artUrl.startsWith("https://") || song.artUrl.startsWith("data:image/")) j.put("art_url", song.artUrl)
        http.newCall(Request.Builder().url("$base/favourites").post(j.toString().toRequestBody("application/json".toMediaType())).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            JSONObject(r.body!!.string()).optString("id")
        }
    }

    private fun parse(j: JSONObject): Song {
        val ms = j.getJSONArray("measures")
        val bars = (0 until ms.length()).map { i ->
            val m = ms.getJSONObject(i)
            val d = m.optJSONObject("detail")?.optString("chord", "")?.takeIf { it.isNotBlank() }
            Bar(m.optInt("num", i + 1), m.optString("chord", "?"), d, m.optDouble("start", 0.0), m.optDouble("end", 0.0))
        }
        val pk = j.optJSONArray("peaks")
        val peaks = if (pk == null) emptyList() else (0 until pk.length()).map { pk.optDouble(it, 0.0).toFloat() }
        val ll = j.optJSONArray("lyric_lines")
        val lyrics = if (ll == null) emptyList() else (0 until ll.length()).mapNotNull { k ->
            val o = ll.optJSONObject(k) ?: return@mapNotNull null
            val t = o.optString("text", ""); if (t.isBlank()) null else Lyric(o.optDouble("t", 0.0), t)
        }
        return Song(j.optString("title").ifBlank { j.optString("filename") }, j.optString("artist"), j.optString("key").ifBlank { Regex("([A-G][#b]?\\s+(Major|Minor))", RegexOption.IGNORE_CASE).find(j.optString("key_text"))?.value ?: "" }, j.optDouble("bpm", 0.0), bars,
                    j.optString("audio_url", ""), j.optDouble("duration", 0.0), lyrics, j.optString("art_url", ""), peaks, recording = j.optString("kind") == "recording",
                    linkUrl = j.optString("yt_link", "").takeIf { it.startsWith("http") } ?: "")

    }

    /** Asks the server for a one-time link; the caller opens it in the browser (Stripe checkout). */
    suspend fun checkoutUrl(plan: String): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("plan", plan).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/mobile/handoff").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            JSONObject(r.body!!.string()).getString("url")
        }
    }

    /** What n licence tracks cost (cents, NZD): the licence part, the payment-processing part and the total, plus the tracks already owned. */
    class TrackQuote(val tracks: Int, val licence: Int, val fee: Int, val total: Int, val balance: Int)
    suspend fun trackQuote(n: Int): TrackQuote = withContext(Dispatchers.IO) {
        val body = JSONObject().put("tracks", n).put("quote", true).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/billing/tracks").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            val j = JSONObject(r.body!!.string())
            TrackQuote(j.optInt("tracks", n), j.optInt("licence"), j.optInt("fee"), j.optInt("total"), j.optInt("balance"))
        }
    }

    /** A one-time link that opens the Stripe payment page for n tracks in the phone's browser (F-Droid / GitHub build). */
    suspend fun tracksCheckoutUrl(n: Int): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("plan", "tracks").put("tracks", n).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/mobile/handoff").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            JSONObject(r.body!!.string()).getString("url")
        }
    }

    /** Google Play build: hands a Play purchase token to the server, which checks it with Google and switches Pro on. */
    suspend fun playVerify(product: String, token: String) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("product", product).put("token", token).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/mobile/play/verify").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
        }
    }

    /** Google Play build: hands a track-pack purchase token to the server, which checks it with Google and credits the tracks (once). Returns the new balance. */
    suspend fun playTracks(product: String, token: String): Int = withContext(Dispatchers.IO) {
        val body = JSONObject().put("product", product).put("token", token).toString().toRequestBody("application/json".toMediaType())
        http.newCall(Request.Builder().url("$base/mobile/play/tracks").post(body).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            JSONObject(r.body!!.string()).optInt("tracks", -1)
        }
    }

    /** What Deeper analysis found for one measure: the chord that fills most of it, and any others heard in it. */
    class DeepBar(val chord: String, val also: List<String>, val seq: List<String> = emptyList())

    /**
     * Deeper analysis: asks the server's second chord engine to listen again to measures first..last (bars[first].start to the end of bars[last]).
     * A song the server already holds is analysed there. A song analysed on this phone sends just that short stretch (about 3 s either side),
     * which the server analyses and deletes straight away.
     */
    suspend fun deepSection(song: Song, bars: List<Bar>, first: Int, last: Int, flats: Boolean, sevenths: Boolean): List<DeepBar> = withContext(Dispatchers.IO) {
        fun endOf(i: Int) = if (bars[i].end > bars[i].start) bars[i].end else (bars.getOrNull(i + 1)?.start ?: song.duration)
        val start = bars[first].start; val end = endOf(last)
        if (end - start > 110) throw ApiError("That is too long a stretch to check in one go. Try a smaller group of measures.")
        val ms = (first..last).map { listOf(bars[it].start, endOf(it)) }
        fun parseDeep(body: String): List<DeepBar> {
            val arr = JSONObject(body).getJSONArray("measures")
            return (0 until arr.length()).map { k ->
                val o = arr.getJSONObject(k); val al = o.optJSONArray("also")
                val pa = o.optJSONArray("parts")
                val seq = (0 until (pa?.length() ?: 0)).map { pa!!.getJSONObject(it).optString("chord") }.filter { it.isNotBlank() }.fold(listOf<String>()) { acc, c -> if (acc.lastOrNull() == c) acc else acc + c }
                DeepBar(o.optString("chord", "N.C."), (0 until (al?.length() ?: 0)).map { al!!.getString(it) }, if (seq.size > 1) seq else emptyList())
            }
        }
        val audioId = song.audioUrl.substringAfterLast('/')
        if (audioId.isNotBlank()) {
            val body = JSONObject().put("audio_id", audioId).put("start", start).put("end", end).put("flats", flats).put("sevenths", sevenths)
                .put("measures", org.json.JSONArray(ms.map { org.json.JSONArray(it) })).toString()
            http.newCall(Request.Builder().url("$base/deep-section").post(body.toRequestBody("application/json".toMediaType())).build()).execute().use { r ->
                if (r.isSuccessful) return@withContext parseDeep(r.body!!.string())
                if (r.code != 404 || song.localAudio.isBlank()) throw detail(r)               // 404: the server no longer holds the audio; use the copy on this phone
            }
        }
        if (song.localAudio.isBlank()) throw ApiError("The audio for this song isn't on this phone, so it can't be analysed again.")
        val clipFrom = (start - 3.0).coerceAtLeast(0.0); val clipTo = end + 3.0
        val pcm = nz.co.chordalicious.app.engine.AudioDecoder.decode(ctx, Uri.fromFile(File(song.localAudio)), 1200) { false }
        val sr = nz.co.chordalicious.app.engine.AudioDecoder.TARGET
        val a = (clipFrom * sr).toInt().coerceIn(0, pcm.size); val b = (clipTo * sr).toInt().coerceIn(a, pcm.size)
        if (b - a < sr) throw ApiError("That section is too short to analyse.")
        val n = b - a; val wav = java.nio.ByteBuffer.allocate(44 + n * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        wav.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVE".toByteArray()).put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(sr).putInt(sr * 2).putShort(2).putShort(16)
        wav.put("data".toByteArray()).putInt(n * 2)
        for (k in 0 until n) wav.putShort((pcm[a + k].coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        val meta = JSONObject().put("start", start - clipFrom).put("end", end - clipFrom).put("flats", flats).put("sevenths", sevenths)
            .put("measures", org.json.JSONArray(ms.map { org.json.JSONArray(listOf(it[0] - clipFrom, it[1] - clipFrom)) })).toString()
        val up = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("meta", meta)
            .addFormDataPart("clip", "clip.wav", wav.array().toRequestBody("audio/wav".toMediaType())).build()
        http.newCall(Request.Builder().url("$base/deep-clip").post(up).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            parseDeep(r.body!!.string())
        }
    }

    /** A link the Chromecast can play without signing in (the server signs it for 8 hours). */
    suspend fun castAudioLink(audioId: String, shift: Int): String = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url("$base/cast-audio-link?audio_id=${java.net.URLEncoder.encode(audioId, "UTF-8")}&shift=$shift").build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            base + JSONObject(r.body!!.string()).getString("url")
        }
    }

    /** Downloads the server's temporary playback copy of the analysed song (needs the signed-in session). */
    suspend fun downloadAudio(path: String): File = withContext(Dispatchers.IO) {
        ctx.cacheDir.listFiles { x -> x.name.startsWith("playback_") }?.forEach { it.delete() }
        val f = File(ctx.cacheDir, "playback_${System.nanoTime()}.audio")
        http.newCall(Request.Builder().url(base + path).build()).execute().use { r ->
            if (!r.isSuccessful) throw detail(r)
            r.body!!.byteStream().use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        }
        f
    }

    private val plain = OkHttpClient()
    /** Album art: the server sends a data: URL or an https link. Other sites never get the session cookie. */
    suspend fun loadArt(url: String): android.graphics.Bitmap? = withContext(Dispatchers.IO) {
        try {
            if (url.startsWith("data:")) {
                val b = android.util.Base64.decode(url.substringAfter("base64,"), android.util.Base64.DEFAULT)
                android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)
            } else if (url.startsWith("https://")) {
                plain.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) null else r.body!!.byteStream().use { android.graphics.BitmapFactory.decodeStream(it) }
                }
            } else null
        } catch (e: Exception) { null }
    }
}


/** Things the activity tells the screens: the app came back to the front (for example after paying in the browser). */
object AppEvents { val resume = androidx.compose.runtime.mutableIntStateOf(0) }


/** The video ID in a pasted or shared YouTube link: a single video, or the song a YouTube "Mix" (list=RD + video ID) was made from. Null for other playlists. */
fun ytVideoId(text: String): String? {
    val t = text.trim()
    Regex("(?:youtu\\.be/|[?&]v=|/shorts/|/embed/|/live/)([A-Za-z0-9_-]{11})").find(t)?.let { return it.groupValues[1] }
    return Regex("[?&]list=RD(?:AMVM)?([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])").find(t)?.groupValues?.get(1)
}
