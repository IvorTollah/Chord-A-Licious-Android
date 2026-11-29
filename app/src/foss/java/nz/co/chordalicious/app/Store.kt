package nz.co.chordalicious.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** F-Droid / GitHub build: Pro is bought on the website (Stripe), in the phone's browser. */
object Store {
    const val PRICES = "NZ$2 a month or NZ$20 a year"
    const val PAY_NOTE = "Payment is taken securely by Stripe in your browser; you'll come back here when it's done."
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
