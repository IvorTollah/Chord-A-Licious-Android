// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lists kept on the account, so the website and the app show the same playlists. */
data class PItem(val id: String, val title: String, val artist: String)
data class PList(val name: String, val items: List<PItem>, val resume: String = "", val orig: List<String> = emptyList())      // resume: the song id a half-played playlist stopped on

/** Passed to the song screen while a playlist is playing. */
class QueueCtl(val label: String, val prev: () -> Unit, val next: () -> Unit)

@Composable
fun PlaylistsScreen(api: Api, onPlay: (List<PItem>, Int) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val lists = remember { mutableStateListOf<PList>() }
    var sel by remember { mutableIntStateOf(0) }
    var loaded by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    var dirty by remember { mutableIntStateOf(0) }
    var picker by remember { mutableStateOf(false) }
    var shaking by remember { mutableStateOf(false) }
    var tmp by remember { mutableStateOf<List<PItem>?>(null) }                     // the mixed-up order shown while the slot machine spins
    val jig = remember { androidx.compose.animation.core.Animatable(0f) }
    var q by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var resumeAsk by remember { mutableIntStateOf(-1) }            // a half-played playlist: index of the song it stopped on
    var confirmDelete by remember { mutableStateOf(false) }
    var favs by remember { mutableStateOf<List<Fav>?>(null) }

    val artById = remember { mutableStateMapOf<String, String>() }
    LaunchedEffect(Unit) { try { if (favs == null) favs = api.favourites(); favs!!.forEach { artById[it.id] = it.art } } catch (_: Exception) {} }
    LaunchedEffect(Unit) {
        try {
            val (l, s) = api.playlists()
            lists.addAll(l); sel = s.coerceIn(0, maxOf(0, l.size - 1))
            if (lists.isEmpty()) lists.add(PList("My playlist", emptyList()))
            loaded = true
        } catch (e: ApiError) { msg = e.msg } catch (_: Exception) { msg = "Couldn't reach the server." }
    }
    // changes are sent to the account a moment after the last one
    LaunchedEffect(dirty) {
        if (dirty == 0 || !loaded) return@LaunchedEffect
        delay(600)
        try { api.savePlaylists(lists.toList(), sel) } catch (e: ApiError) { msg = e.msg } catch (_: Exception) { msg = "Couldn't save the playlist. Check your connection." }
    }
    fun change(f: (PList) -> PList) { if (!loaded || sel !in lists.indices) return; lists[sel] = f(lists[sel]); dirty++ }
    androidx.activity.compose.BackHandler { onBack() }
    val cur = lists.getOrNull(sel)

    Column(Modifier.fillMaxSize().graphicsLayer { rotationZ = jig.value; translationX = jig.value * 4f }.padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Cal.card).clickable { onBack() }, Alignment.Center) { SvgIcon(listOf(IconOp("M15 6l-6 6 6 6", stroke = Cal.text, sw = 2.4f)), 24f, 24f, 24.dp) }
            Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xFFD81B60)), Alignment.Center) { SvgIcon(listOf(IconOp("M4 7h11M4 12h11M4 17h6M19 15V5l-4 1", stroke = Color.White, sw = 2f), IconOp("M17 17a2 2 0 104 0 2 2 0 00-4 0z", fill = Color.White)), 24f, 24f, 26.dp) }
            Text("Playlists", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Cal.text, modifier = Modifier.weight(1f), maxLines = 1)
            RoundIcon(listOf(IconOp("M10.5 4a6.5 6.5 0 100 13 6.5 6.5 0 000-13z", stroke = Cal.text, sw = 2f), IconOp("M15.5 15.5L21 21", stroke = Cal.text, sw = 2.4f)), "Search", { searching = true }, bg = if (q.isNotBlank()) Cal.cardActive else Cal.card)
        }
        msg?.let { Text(it, color = Cal.bad) }
        SearchChip(q, "songs in this playlist") { q = "" }
        if (!loaded && msg == null) Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { CircularProgressIndicator() }
        if (loaded && cur != null) {
            var pickMenu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(26.dp)).background(Cal.steel).clickable { pickMenu = true }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(cur.name.ifBlank { "Playlist" } + " (${cur.items.size})", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        Text("▾", color = Color.White, fontSize = 16.sp)
                    }
                    DropdownMenu(expanded = pickMenu, onDismissRequest = { pickMenu = false }) {
                        lists.indices.sortedByDescending { lists[it].items.size }.forEach { i ->
                            DropdownMenuItem(text = { Text("${lists[i].name.ifBlank { "Playlist" }} (${lists[i].items.size})", fontWeight = if (i == sel) FontWeight.Bold else FontWeight.Normal) }, onClick = { sel = i; dirty++; pickMenu = false })
                        }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("+ New playlist") }, onClick = { pickMenu = false; lists.add(PList("Playlist ${lists.size + 1}", emptyList())); sel = lists.size - 1; dirty++ })
                    }
                }
                RoundIcon(listOf(IconOp("M8 5v14l11-7z", fill = Color.White)), "Play", { val k = cur.items.indexOfFirst { it.id == cur.resume }; if (cur.resume.isNotBlank() && k > 0) resumeAsk = k else onPlay(cur.items, 0) }, bg = if (cur.items.isNotEmpty()) Color(0xFF2E7D32) else Color(0xFFB0B0B0))
                RoundIcon(listOf(IconOp("M12 5v14M5 12h14", stroke = Color.White, sw = 2.6f)), "Add songs", { picker = true; if (favs == null) scope.launch { try { favs = api.favourites() } catch (e: ApiError) { msg = e.msg } catch (_: Exception) { msg = "Couldn't load your Favourites." } } }, bg = Color(0xFF1E88E5))
                RoundIcon(listOf(IconOp("M5 7h14M10 7V4h4v3M7 7l1 13h8l1-13", stroke = Color.White, sw = 1.9f)), "Delete", { confirmDelete = true }, bg = Color(0xFFD32F2F))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(cur.name, { v -> change { it.copy(name = v.take(80)) } }, label = { Text("Rename this playlist") }, singleLine = true, modifier = Modifier.weight(1f),
                    leadingIcon = { SvgIcon(listOf(IconOp("M4 20h4L19 9l-4-4L4 16z", stroke = Cal.steel, sw = 2f)), 24f, 24f, 22.dp) })
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                RoundIcon(ICON_MILKSHAKE, "Shake it up", {
                    if (shaking || cur.items.size <= 1) return@RoundIcon

                    val before = cur.items
                    var mixed = before.shuffled(); var tries = 0
                    while (tries < 20 && mixed.map { it.id } == before.map { it.id }) { mixed = before.shuffled(); tries++ }
                    shaking = true
                    scope.launch {
                        for (n in 1..14) {
                            tmp = before.shuffled()
                            jig.animateTo(if (n % 2 == 0) 0.9f else -0.9f, androidx.compose.animation.core.tween(60 + n * 6))
                        }
                        jig.animateTo(0f, androidx.compose.animation.core.tween(80))
                        tmp = null
                        change { p -> p.copy(items = mixed, resume = "", orig = if (p.orig.isEmpty()) before.map { it.id } else p.orig) }
                        shaking = false
                    }
                
                }, bg = if (!shaking && cur.items.size > 1) Color(0xFFF57C00) else Color(0xFFB0B0B0), iconScale = 0.72f)
                    Text("Shake", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
                }
                if (cur.orig.isNotEmpty()) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                RoundIcon(listOf(IconOp("M3 12a9 9 0 109-9M3 4v5h5", stroke = Color.White, sw = 2.2f)), "Restore old order", {

                    change { p ->
                        val byId = p.items.associateBy { it.id }
                        val back = p.orig.mapNotNull { byId[it] }
                        p.copy(items = back + p.items.filter { it.id !in p.orig }, resume = "", orig = emptyList())
                    }
                
                }, bg = Color(0xFF8E24AA))
                    Text("Undo", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Cal.text)
                }
            }
            Text("Songs play in this order. Tap a song to start from it. Playlists are shared with the website.", color = Cal.muted, fontSize = 12.sp)
            if (cur.items.isEmpty()) Text("Nothing here yet. Press “+ Add songs”.", color = Cal.muted)
            else if (q.isNotBlank() && cur.items.none { searchHit(q, it.title, it.artist) }) Text("No songs in this playlist match that search.", color = Cal.muted)
            (tmp ?: cur.items).forEachIndexed { i, it ->
                if (q.isNotBlank() && !searchHit(q, it.title, it.artist)) return@forEachIndexed
                Panel(Modifier.fillMaxWidth().clickable(enabled = tmp == null) { onPlay(cur.items, i) }, pad = 10.dp, space = 2.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${i + 1}", color = Cal.muted, modifier = Modifier.width(24.dp), fontSize = 13.sp, maxLines = 1, softWrap = false)
                        ArtThumb(api, artById[it.id] ?: "", 48.dp)
                        Column(Modifier.weight(1f)) {
                            Text(it.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1)
                            if (it.artist.isNotBlank()) Text(it.artist, color = Cal.muted, fontSize = 11.sp, maxLines = 1)
                        }
                        val sm = Modifier.size(28.dp, 28.dp)
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        NavBtn(onClick = { if (i > 0) change { p -> p.copy(items = p.items.toMutableList().also { l -> l.add(i - 1, l.removeAt(i)) }) } }, modifier = sm, enabled = i > 0 && tmp == null) { c -> Text("▲", color = c, fontSize = 12.sp) }
                        NavBtn(onClick = { if (i < cur.items.size - 1) change { p -> p.copy(items = p.items.toMutableList().also { l -> l.add(i + 1, l.removeAt(i)) }) } }, modifier = sm, enabled = i < cur.items.size - 1 && tmp == null) { c -> Text("▼", color = c, fontSize = 12.sp) }
                        NavBtn(onClick = { change { p -> p.copy(items = p.items.filterIndexed { k, _ -> k != i }) } }, modifier = sm) { c -> Text("✕", color = c, fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }
    if (searching) SearchDialog("Search playlist", q, { q = it }) { searching = false }
    if (resumeAsk > 0 && cur != null && resumeAsk < cur.items.size) AlertDialog(onDismissRequest = { resumeAsk = -1 }, containerColor = Cal.panel,
        title = { Text("Carry on where you left off?") },
        text = { Text("You stopped part-way through this playlist, at song ${resumeAsk + 1} of ${cur.items.size}: ${cur.items[resumeAsk].title}.") },
        confirmButton = { TextButton(onClick = { val k = resumeAsk; resumeAsk = -1; onPlay(cur.items, k) }) { Text("Continue from song ${resumeAsk + 1}") } },
        dismissButton = { Row { TextButton(onClick = { resumeAsk = -1; onPlay(cur.items, 0) }) { Text("Start again") }; TextButton(onClick = { resumeAsk = -1 }) { Text("Cancel") } } })
    if (confirmDelete && cur != null) AlertDialog(onDismissRequest = { confirmDelete = false }, containerColor = Cal.panel,
        title = { Text("Delete “${cur.name}”?") }, text = { Text("The songs stay in your Favourites.") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; lists.removeAt(sel); if (lists.isEmpty()) lists.add(PList("My playlist", emptyList())); sel = sel.coerceIn(0, lists.size - 1); dirty++ }) { Text("Delete", color = Cal.bad) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
    if (picker && cur != null) {
        var q by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { picker = false }, containerColor = Cal.panel,
            title = { Text("Add songs") },
            text = {
                Column {
                    OutlinedTextField(q, { q = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    val all = favs
                    if (all == null) Box(Modifier.fillMaxWidth().padding(20.dp), Alignment.Center) { CircularProgressIndicator() }
                    else {
                        val shown = all.filter { q.isBlank() || normName(it.title + " " + it.artist).contains(normName(q)) }.sortedBy { it.title.lowercase() }
                        LazyColumn(Modifier.heightIn(max = 340.dp)) {
                            items(shown, key = { it.id }) { f ->
                                val inList = cur.items.any { it.id == f.id }
                                Row(Modifier.fillMaxWidth().clickable {
                                    change { p -> if (inList) p.copy(items = p.items.filter { it.id != f.id }) else p.copy(items = p.items + PItem(f.id, f.title, f.artist)) }
                                }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(inList, onCheckedChange = null)
                                    Column(Modifier.padding(start = 8.dp)) {
                                        Text(f.title, fontSize = 15.sp, maxLines = 1)
                                        Text(listOf(f.artist, f.category).filter { it.isNotBlank() }.joinToString(" • "), color = Cal.muted, fontSize = 12.sp, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picker = false }) { Text("Done") } })
    }
}
