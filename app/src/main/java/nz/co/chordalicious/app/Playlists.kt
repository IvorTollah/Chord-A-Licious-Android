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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lists kept on the account, so the website and the app show the same playlists. */
data class PItem(val id: String, val title: String, val artist: String)
data class PList(val name: String, val items: List<PItem>)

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
    var confirmDelete by remember { mutableStateOf(false) }
    var favs by remember { mutableStateOf<List<Fav>?>(null) }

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

    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Back") }
            Text("Playlists", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        msg?.let { Text(it, color = Cal.bad) }
        if (!loaded && msg == null) Box(Modifier.fillMaxWidth().padding(30.dp), Alignment.Center) { CircularProgressIndicator() }
        if (loaded && cur != null) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                lists.forEachIndexed { i, l ->
                    NavBtn(onClick = { sel = i; dirty++ }, modifier = Modifier.height(34.dp), padH = 12.dp, active = if (i == sel) Cal.steel else null) { c -> Text("${l.name.ifBlank { "Playlist" }} (${l.items.size})", color = c, fontSize = 12.sp) }
                }
                NavBtn(onClick = { lists.add(PList("Playlist ${lists.size + 1}", emptyList())); sel = lists.size - 1; dirty++ }, modifier = Modifier.height(34.dp), padH = 12.dp) { c -> Text("+ New", color = c, fontSize = 12.sp) }
            }
            OutlinedTextField(cur.name, { v -> change { it.copy(name = v.take(80)) } }, label = { Text("Playlist name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { onPlay(cur.items, 0) }, enabled = cur.items.isNotEmpty()) { Text("▶ Play playlist") }
                OutlinedButton(onClick = { picker = true; if (favs == null) scope.launch { try { favs = api.favourites() } catch (e: ApiError) { msg = e.msg } catch (_: Exception) { msg = "Couldn't load your Favourites." } } }) { Text("+ Add songs") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { confirmDelete = true }) { Text("Delete", color = Cal.bad) }
            }
            Text("Songs play in this order. Tap a song to start from it. Playlists are shared with the website.", color = Cal.muted, fontSize = 12.sp)
            if (cur.items.isEmpty()) Text("Nothing here yet. Press “+ Add songs”.", color = Cal.muted)
            cur.items.forEachIndexed { i, it ->
                Panel(Modifier.fillMaxWidth().clickable { onPlay(cur.items, i) }, pad = 10.dp, space = 2.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${i + 1}", color = Cal.muted, modifier = Modifier.width(24.dp))
                        Column(Modifier.weight(1f)) {
                            Text(it.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
                            if (it.artist.isNotBlank()) Text(it.artist, color = Cal.muted, fontSize = 12.sp, maxLines = 1)
                        }
                        val sm = Modifier.size(34.dp, 30.dp)
                        NavBtn(onClick = { if (i > 0) change { p -> p.copy(items = p.items.toMutableList().also { l -> l.add(i - 1, l.removeAt(i)) }) } }, modifier = sm, enabled = i > 0) { c -> Text("▲", color = c, fontSize = 12.sp) }
                        NavBtn(onClick = { if (i < cur.items.size - 1) change { p -> p.copy(items = p.items.toMutableList().also { l -> l.add(i + 1, l.removeAt(i)) }) } }, modifier = sm, enabled = i < cur.items.size - 1) { c -> Text("▼", color = c, fontSize = 12.sp) }
                        NavBtn(onClick = { change { p -> p.copy(items = p.items.filterIndexed { k, _ -> k != i }) } }, modifier = sm) { c -> Text("✕", color = c, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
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
