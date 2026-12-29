// Chord-A-Licious for Android - GPL-3.0-or-later
package nz.co.chordalicious.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val freeVsPro = listOf(
    Triple("Open your own audio files", "Yes", "Yes"),
    Triple("Detailed chords, tempo, left-handed", "Yes", "Yes"),
    Triple("Saved favourites", "Up to 50", "Unlimited"),
    Triple("Key change", "Yes", "Yes"),
    Triple("Capo", "–", "Yes"),
    Triple("Record yourself playing", "–", "Yes"),
    Triple("All instruments and tunings", "Guitar", "Yes"),
)

/** A feature pop-up: a coloured icon, a heading, a few words and a small picture of how it looks in the app. */
@Composable
fun FeatureDialog(title: String, tint: androidx.compose.ui.graphics.Color, ops: List<IconOp>, text: String, onClose: () -> Unit, picture: @Composable () -> Unit = {}) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Cal.panel).verticalScroll(rememberScrollState()).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(64.dp).clip(androidx.compose.foundation.shape.CircleShape).background(tint), Alignment.Center) { SvgIcon(ops, 24f, 24f, 34.dp) }
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Cal.text, textAlign = TextAlign.Center)
            picture()
            Text(text, fontSize = 15.sp, color = Cal.text, textAlign = TextAlign.Center, lineHeight = 22.sp)
            Button(onClick = onClose, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Got it") }
        }
    }
}

/** About: the logo, the promise, and one tile per heading. Each tile opens its own pop-up. Back goes to the start screen. */
@Composable
fun WelcomeScreen(onSignup: () -> Unit = {}, onLogin: () -> Unit) {
    var open by remember { mutableStateOf("") }
    androidx.activity.compose.BackHandler { if (open.isNotEmpty()) open = "" else onLogin() }
    val W = androidx.compose.ui.graphics.Color.White
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        HeroBanner("Chord-A-Licious", "Play what you love, love what you play")
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val tiles = listOf(
                Triple("What it does", androidx.compose.ui.graphics.Color(0xFFE53935), listOf(IconOp("M8 5v14l11-7z", fill = W))),
                Triple("How it works", androidx.compose.ui.graphics.Color(0xFF1E88E5), listOf(IconOp("M9 18V5l11-2v13M9 18a3 3 0 11-6 0 3 3 0 016 0zM20 16a3 3 0 11-6 0 3 3 0 016 0z", stroke = W, sw = 2f))),
                Triple("See the app", androidx.compose.ui.graphics.Color(0xFF8E24AA), listOf(IconOp("M7 3h10a2 2 0 012 2v14a2 2 0 01-2 2H7a2 2 0 01-2-2V5a2 2 0 012-2zM11 18h2", stroke = W, sw = 2f))),
                Triple("Free and Pro", androidx.compose.ui.graphics.Color(0xFF43A047), listOf(IconOp("M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z", stroke = W, sw = 2f))),
                Triple("Open source", androidx.compose.ui.graphics.Color(0xFFF57C00), listOf(IconOp("M8 7l-5 5 5 5M16 7l5 5-5 5", stroke = W, sw = 2.2f))),
                Triple("Credits", androidx.compose.ui.graphics.Color(0xFFD81B60), listOf(IconOp("M12 21s-7-4.6-9.3-9A5.2 5.2 0 0112 6.6 5.2 5.2 0 0121.3 12C19 16.4 12 21 12 21z", fill = W))))
            tiles.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { (n, c, ops) -> IconTile(n, c, ops, { open = n }, Modifier.weight(1f).height(116.dp)) }
                }
            }
            Spacer(Modifier.height(4.dp))
            Button(modifier = Modifier.fillMaxWidth().height(56.dp), onClick = onSignup) { Text("Try Pro free for 30 days", fontSize = 17.sp) }
            OutlinedButton(modifier = Modifier.fillMaxWidth().height(52.dp), onClick = onLogin) { Text("Back to log in") }
        }
    }
    when (open) {
        "What it does" -> FeatureDialog("What it does", androidx.compose.ui.graphics.Color(0xFFE53935), listOf(IconOp("M8 5v14l11-7z", fill = W)),
            "Open a song and Chord-A-Licious works out its chords and lays them out bar by bar, so you can play along. It's a tool for chords, not solos, sheet music or tab.", { open = "" })
        "How it works" -> FeatureDialog("How it works", androidx.compose.ui.graphics.Color(0xFF1E88E5), listOf(IconOp("M9 18V5l11-2v13M9 18a3 3 0 11-6 0 3 3 0 016 0zM20 16a3 3 0 11-6 0 3 3 0 016 0z", stroke = W, sw = 2f)),
            "1. Log in or make a free account.\n2. Pick a song file, a link, or let the app listen.\n3. The chords come back in seconds. Your audio is only used to find the chords.", { open = "" })
        "See the app" -> FeatureDialog("See the app", androidx.compose.ui.graphics.Color(0xFF8E24AA), listOf(IconOp("M7 3h10a2 2 0 012 2v14a2 2 0 01-2 2H7a2 2 0 01-2-2V5a2 2 0 012-2z", stroke = W, sw = 2f)), "Swipe through the screens.", { open = "" }) {
            val shots = listOf(R.drawable.about_song, R.drawable.about_favs, R.drawable.about_login)
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shots.size) { i -> Image(painterResource(shots[i]), contentDescription = null, contentScale = ContentScale.FillHeight, modifier = Modifier.height(380.dp).clip(RoundedCornerShape(18.dp))) }
            }
        }
        "Free and Pro" -> FeatureDialog("Free and Pro", androidx.compose.ui.graphics.Color(0xFF43A047), listOf(IconOp("M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1L3.2 9.5l6.1-.9z", stroke = W, sw = 2f)),
            "Every new account starts with 30 days of Pro. After that keep Free for as long as you like${if (Store.PRICES.isNotEmpty()) ", or go Pro for " + Store.PRICES else ""}.", { open = "" }) {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth()) { Spacer(Modifier.weight(2.2f)); Text("Free", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Cal.muted, textAlign = TextAlign.Center); Text("Pro", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Cal.steel, textAlign = TextAlign.Center) }
                HorizontalDivider(color = Cal.border)
                for ((what, f, p) in freeVsPro) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(what, Modifier.weight(2.2f), fontSize = 13.sp, color = Cal.text); Text(f, Modifier.weight(1f), fontSize = 12.sp, color = Cal.muted, textAlign = TextAlign.Center); Text(p, Modifier.weight(1f), fontSize = 12.sp, color = Cal.good, textAlign = TextAlign.Center)
                }
            }
        }
        "Open source" -> FeatureDialog("Open source", androidx.compose.ui.graphics.Color(0xFFF57C00), listOf(IconOp("M8 7l-5 5 5 5M16 7l5 5-5 5", stroke = W, sw = 2.2f)),
            "Chord-A-Licious is free, open-source software (GPL-3.0). The chord analysis is run by the Chord-A-Licious service at chordalicious.co.nz.", { open = "" })
        "Credits" -> FeatureDialog("Credits", androidx.compose.ui.graphics.Color(0xFFD81B60), listOf(IconOp("M12 21s-7-4.6-9.3-9A5.2 5.2 0 0112 6.6 5.2 5.2 0 0121.3 12C19 16.4 12 21 12 21z", fill = W)),
            "Deeper analysis uses Chordino, from Queen Mary University of London. Song licences are paid through APRA AMCOS.", { open = "" })
    }
}
