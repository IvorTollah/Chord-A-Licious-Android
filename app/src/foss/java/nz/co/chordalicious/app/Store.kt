package nz.co.chordalicious.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** F-Droid / GitHub build: Pro is bought on the website (Stripe), in the phone's browser. */
object Store {
    const val PRICES = "NZ$2 a month or NZ$20 a year"
    const val PAY_NOTE = "Payment is taken securely by Stripe in your browser; you'll come back here when it's done."
    const val TRACK_NOTE = "Buy a track pack with Stripe and your tracks appear here as soon as you have paid."
}

@Composable
fun GoProButtons(api: Api, onMsg: (String) -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(horizontalArrangement = Arrangement.spacedBy(androidx.compose.ui.unit.Dp(8f))) {
        for ((plan, label) in listOf("monthly" to "Monthly", "annual" to "Annual")) Button(onClick = {
            scope.launch { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(api.checkoutUrl(plan)))) } catch (e: ApiError) { onMsg(e.msg) } catch (e: Exception) { onMsg("Couldn't start the payment.") } }
        }) { Text(label) }
    }
    Text(Store.PAY_NOTE, fontSize = 12.sp, color = Cal.muted)
}


@Composable
fun SyncPurchases(api: Api, onChanged: () -> Unit) {}


/** F-Droid / GitHub build: buy licence tracks (APRA AMCOS, 18c each plus payment processing) with Stripe in the phone's browser. */
@Composable
fun BuyTracksButton(api: Api, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier, label: String = "Buy track packs", onChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.material3.OutlinedButton(onClick = { open = true }, modifier = modifier) { Text(label) }
    if (!open) return
    var count by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("20") }
    var quote by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Api.TrackQuote?>(null) }
    var err by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var busy by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val n = count.toIntOrNull() ?: 0
    androidx.compose.runtime.LaunchedEffect(n) {
        quote = null; err = ""
        if (n < 5) { err = "Choose at least 5 tracks."; return@LaunchedEffect }
        kotlinx.coroutines.delay(350)                                        // wait for the typing to settle
        try { quote = api.trackQuote(n) } catch (e: ApiError) { err = e.msg } catch (_: Exception) { err = "Couldn't get the price. Check your connection." }
    }
    fun money(c: Int) = "NZ$" + String.format(java.util.Locale.US, "%.2f", c / 100.0)
    androidx.compose.material3.AlertDialog(onDismissRequest = { open = false }, containerColor = Cal.panel,
        title = { Text("Buy tracks") },
        text = { androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(androidx.compose.ui.unit.Dp(10f))) {
            Text("Each track you analyse from a link or from this phone carries an APRA AMCOS music licence fee (18c). Tracks don't expire.", fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(androidx.compose.ui.unit.Dp(4f))) {
                for (k in listOf(5, 10, 20, 50, 100)) androidx.compose.material3.FilterChip(selected = n == k, onClick = { count = k.toString() }, modifier = androidx.compose.ui.Modifier.weight(1f), label = { Text("$k", maxLines = 1, softWrap = false, fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp)) })
            }
            androidx.compose.material3.OutlinedTextField(value = count, onValueChange = { v -> count = v.filter { it.isDigit() }.take(4) }, singleLine = true, label = { Text("Number of tracks (5 or more)") },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number), modifier = androidx.compose.ui.Modifier.fillMaxWidth())
            quote?.let { q ->
                Text("${q.tracks} tracks: ${money(q.total)}", fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                Text("Licence ${money(q.licence)} + payment processing ${money(q.fee)}. You have ${q.balance} now.", fontSize = 12.sp, color = Cal.muted)
            }
            if (err.isNotBlank()) Text(err, fontSize = 13.sp, color = Cal.bad)
            Text(Store.PAY_NOTE, fontSize = 12.sp, color = Cal.muted)
        } },
        confirmButton = { androidx.compose.material3.TextButton(enabled = quote != null && !busy, onClick = {
            busy = true
            scope.launch {
                try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(api.tracksCheckoutUrl(n))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); open = false; onChanged() }
                catch (e: ApiError) { err = e.msg } catch (_: Exception) { err = "Couldn't start the payment." }
                busy = false
            }
        }) { Text("Pay with Stripe") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { open = false }) { Text("Cancel") } })
}
