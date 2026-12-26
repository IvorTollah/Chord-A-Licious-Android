// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

fun normName(x: String) = x.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

/** How close a song is to what was typed when it does not contain every word: 2 for each word (3+ letters) that appears, 1 for a near miss (same first four letters). 0 means unrelated. */
fun searchSimilarity(q: String, vararg fields: String): Int {
    val words = normName(q).split(" ").filter { it.length >= 3 }
    if (words.isEmpty()) return 0
    val hay = normName(fields.joinToString(" ")); val have = hay.split(" ").filter { it.isNotBlank() }
    var score = 0
    for (w in words) {
        score += if (hay.contains(w)) 2 else if (have.any { h -> h.length >= 4 && (h.startsWith(w.take(4)) || w.startsWith(h.take(4))) }) 1 else 0
    }
    return score
}

/** True when every word typed appears somewhere in the artist, title or category. */
fun searchHit(q: String, vararg fields: String): Boolean {
    val words = normName(q).split(" ").filter { it.isNotBlank() }
    if (words.isEmpty()) return true
    val hay = normName(fields.joinToString(" "))
    return words.all { hay.contains(it) }
}

/** The big magnifying-glass button at the top right of the Favourites and Playlists screens. */
@Composable
fun SearchButton(active: Boolean, onClick: () -> Unit) {
    val col = if (active) Cal.steel else Cal.muted
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, if (active) Cal.steel else Cal.muted.copy(alpha = 0.4f), RoundedCornerShape(12.dp)).clickable(onClick = onClick),
        Alignment.Center) {
        Canvas(Modifier.size(28.dp)) {
            val w = size.width; val sw = w * 0.10f
            drawCircle(col, radius = w * 0.30f, center = Offset(w * 0.42f, w * 0.42f), style = Stroke(sw, cap = StrokeCap.Round))
            drawLine(col, Offset(w * 0.64f, w * 0.64f), Offset(w * 0.90f, w * 0.90f), strokeWidth = sw, cap = StrokeCap.Round)
        }
    }
}

/** Free-text search box; the list behind it narrows as the person types. */
@Composable
fun SearchDialog(title: String, query: String, onChange: (String) -> Unit, onDone: () -> Unit) {
    val focus = remember { FocusRequester() }
    AlertDialog(onDismissRequest = onDone, containerColor = Cal.panel,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Type an artist or a song title. The list narrows as you type.", color = Cal.muted, fontSize = 13.sp)
                OutlinedTextField(query, onChange, singleLine = true, label = { Text("Artist or song") }, modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onDone() }),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Cal.text, unfocusedTextColor = Cal.text, cursorColor = Cal.steel,
                        focusedBorderColor = Cal.steel, unfocusedBorderColor = Cal.border, focusedLabelColor = Cal.steel, unfocusedLabelColor = Cal.muted))
            }
        },
        confirmButton = { TextButton(onClick = onDone) { Text("Done") } },
        dismissButton = { TextButton(onClick = { onChange("") }) { Text("Clear") } })
    LaunchedEffect(Unit) { try { focus.requestFocus() } catch (_: Exception) {} }
}

@Composable
fun SearchChip(q: String, what: String, onClear: () -> Unit) {
    if (q.isBlank()) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Showing $what matching “$q”", color = Cal.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onClear) { Text("Clear") }
    }
}

/** A saved song whose name matches the file (or the analysed title and artist), or null. */
fun matchFavourite(favs: List<Fav>, title: String, artist: String): Fav? {
    val nf = normName(title.substringBeforeLast('.', title)); if (nf.isBlank()) return null
    val na = normName(artist)
    return favs.firstOrNull { f ->
        val nt = normName(f.title); val fa = normName(f.artist)
        nt == nf || (fa.isNotBlank() && (nf == "$fa $nt" || nf == "$nt $fa")) ||
                (nt.length >= 6 && fa.isNotBlank() && nf.contains(nt) && (nf.contains(fa) || (na.isNotBlank() && na == fa)))
    }
}

/** A full-width dialog button, so a stack of choices lines up evenly across the box. */
@Composable
fun DlgBtn(text: String, onClick: () -> Unit, color: androidx.compose.ui.graphics.Color = Cal.steel, filled: Boolean = false) {
    val shape = RoundedCornerShape(12.dp)
    if (filled) Button(onClick = onClick, shape = shape, colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = androidx.compose.ui.graphics.Color(0xFF06121F)), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    else OutlinedButton(onClick = onClick, shape = shape, border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.7f)), colors = ButtonDefaults.outlinedButtonColors(contentColor = color), modifier = Modifier.fillMaxWidth().height(48.dp)) { Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** Edit a saved favourite: its name, artist and category (the chords are left exactly as they are). */
@Composable
fun EditFavouriteDialog(api: Api, fav: Fav, onClose: (saved: Fav?) -> Unit) {
    val scope = rememberCoroutineScope()
    var ttl by remember { mutableStateOf(fav.title) }
    var artist by remember { mutableStateOf(fav.artist) }
    var cat by remember { mutableStateOf(fav.category) }
    var share by remember { mutableStateOf(fav.shared) }
    var cats by remember { mutableStateOf(listOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(!fav.unknownShare) }      // opened from the song screen: whether it is in the database is fetched in the background
    var canShare by remember { mutableStateOf(fav.canShare) }
    LaunchedEffect(Unit) {
        try {
            val all = api.favourites()
            cats = all.map { it.category.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }.sortedBy { it.lowercase() }
            all.firstOrNull { it.id == fav.id }?.let { if (fav.unknownShare) { share = it.shared; canShare = it.canShare } }
        } catch (_: Exception) {}
        loaded = true
    }
    AlertDialog(onDismissRequest = { if (!busy) onClose(null) }, containerColor = Cal.panel,
        title = { Text("Edit favourite") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
            Text("Change the name, artist or category. The saved chords are not changed.", color = Cal.muted, fontSize = 13.sp)
            OutlinedTextField(ttl, { ttl = it }, label = { Text("Song title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(artist, { artist = it }, label = { Text("Artist (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(cat, { cat = it }, label = { Text("Category (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (cats.isNotEmpty()) {
                Text("Or pick one you already use:", color = Cal.muted, fontSize = 12.sp)
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(cats.size) { ci ->
                        val c = cats[ci]
                        FilterChip(selected = cat.trim().equals(c, ignoreCase = true), onClick = { cat = c }, label = { Text(c) })
                    }
                }
            }
            if (!loaded) Text("Loading your categories\u2026", color = Cal.muted, fontSize = 12.sp)
            if (loaded && canShare) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(share, { share = it })
                Text("In the identification database so other Chord-ers can find it", fontSize = 12.sp, color = Cal.muted, modifier = Modifier.weight(1f))
            }
            err?.let { Text(it, color = Cal.bad, fontSize = 13.sp) }
        } },
        confirmButton = { TextButton(enabled = !busy && loaded && ttl.isNotBlank(), onClick = {
            busy = true; err = null
            scope.launch {
                try { api.editFavourite(fav.id, ttl.trim(), artist.trim(), cat.trim(), share); onClose(fav.copy(title = ttl.trim(), artist = artist.trim(), category = cat.trim(), shared = share)) }
                catch (e: ApiError) { err = e.msg } catch (e: Exception) { err = "Couldn't save the change. Check your connection and try again." }
                busy = false
            }
        }) { Text(if (busy) "Saving\u2026" else "Save") } },
        dismissButton = { TextButton(enabled = !busy, onClick = { onClose(null) }) { Text("Cancel") } })
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavouritesScreen(api: Api, onOpen: (Song) -> Unit, onBack: () -> Unit, onPlaylists: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var favs by remember { mutableStateOf<List<Fav>?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var delete by remember { mutableStateOf<Fav?>(null) }
    var menuFor by remember { mutableStateOf<Fav?>(null) }          // long-press: edit or delete
    var editing by remember { mutableStateOf<Fav?>(null) }
    val expanded = remember { mutableStateListOf<String>() }
    var q by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    suspend fun load() { try { favs = api.favourites() } catch (e: ApiError) { msg = e.msg; favs = emptyList() } catch (e: Exception) { msg = "Couldn't reach the server."; favs = emptyList() } }
    LaunchedEffect(Unit) { load() }
    androidx.activity.compose.BackHandler { onBack() }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Back") }
            Text("Favourites", fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onPlaylists) { Text("♫ Playlists") }
            Spacer(Modifier.width(8.dp))
            SearchButton(q.isNotBlank()) { searching = true }
        }
        msg?.let { Text(it, color = Cal.bad) }
        SearchChip(q, "songs") { q = "" }
        when {
            favs == null || busy -> Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { CircularProgressIndicator() }
            favs!!.isEmpty() -> Text("Nothing saved yet. Open a song, then Options → Song Info → Save to Favourites.", color = Cal.muted)
            else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Tap a category to open it. Long-press a song to edit or delete it.", color = Cal.muted, fontSize = 12.sp)
                var shown = favs!!.filter { searchHit(q, it.title, it.artist, it.category) }
                if (shown.isEmpty() && q.isNotBlank()) {               // nothing has every word typed: offer the closest names
                    shown = favs!!.map { it to searchSimilarity(q, it.title, it.artist, it.category) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
                    if (shown.isNotEmpty()) Text("No song is saved with that exact name. Songs with a similar name:", color = Cal.muted)
                }
                if (shown.isEmpty()) Text("No favourites match that search.", color = Cal.muted)
                shown.groupBy { it.category.ifBlank { "Uncategorised" } }.toSortedMap(compareBy<String> { it.lowercase() }).forEach { (cat, list) ->
                    val open = cat in expanded || q.isNotBlank()
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { if (open) expanded.remove(cat) else expanded.add(cat) }.padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(if (open) "▾" else "▸", fontSize = 18.sp, color = Cal.steel, modifier = Modifier.width(24.dp))
                        Text(cat, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("${list.size}", color = Cal.muted, fontSize = 14.sp)
                    }
                    if (open) list.sortedBy { it.title.lowercase() }.forEach { f ->
                        Panel(Modifier.fillMaxWidth().combinedClickable(onClick = {
                            busy = true; msg = null
                            scope.launch { try { onOpen(api.openFavourite(f.id)) } catch (e: ApiError) { msg = e.msg } catch (e: Exception) { msg = "Couldn't open that song." }; busy = false }
                        }, onLongClick = { menuFor = f })) {
                            Text(f.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            if (f.artist.isNotBlank()) Text(f.artist, color = Cal.muted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
    if (searching) SearchDialog("Search favourites", q, { q = it }) { searching = false }
    menuFor?.let { f ->
        AlertDialog(onDismissRequest = { menuFor = null }, containerColor = Cal.panel,
            title = { Text(f.title) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DlgBtn("Edit name, artist or category", { menuFor = null; editing = f }, filled = true)
                DlgBtn("Delete", { menuFor = null; delete = f }, Cal.bad)
                DlgBtn("Cancel", { menuFor = null }, Cal.muted)
            } },
            confirmButton = {})
    }
    editing?.let { f -> EditFavouriteDialog(api, f) { saved -> editing = null; if (saved != null) scope.launch { load() } } }
    delete?.let { f ->
        AlertDialog(onDismissRequest = { delete = null }, containerColor = Cal.panel,
            title = { Text("Delete “${f.title}”?") }, text = { Text("This removes the saved chords and audio copy.") },
            confirmButton = { TextButton(onClick = { delete = null; scope.launch { try { api.deleteFavourite(f.id); load() } catch (e: ApiError) { msg = e.msg } catch (e: Exception) { msg = "Couldn't delete it." } } }) { Text("Delete", color = Cal.bad) } },
            dismissButton = { TextButton(onClick = { delete = null }) { Text("Cancel") } })
    }
}
