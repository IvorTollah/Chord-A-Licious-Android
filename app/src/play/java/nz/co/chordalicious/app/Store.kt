package nz.co.chordalicious.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.android.billingclient.api.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Google Play build: Pro is bought with Google Play Billing; the server checks each purchase with Google before granting it. */
object Store {
    const val TRACK_NOTE = "Buy a track pack with Google Play and your tracks appear here as soon as the payment goes through."
    /** One-off track packs sold through Google Play (consumable products), smallest first. */
    val TRACK_PACKS = listOf(5, 10, 15, 20, 25, 30, 40, 50, 75, 100, 150, 200)
    const val PRICES = ""                                   // Play shows the real, localised price on the buy buttons
    const val PAY_NOTE = "The monthly plan is a Google Play subscription, so Google renews it automatically each month until you cancel. " +
        "We'll e-mail you a week before each renewal. You can cancel at any time in the Play Store app (profile picture → Payments & subscriptions → Subscriptions), " +
        "and we'll refund any unused part of the period you've paid for in full."
    const val MONTHLY = "pro_monthly"
    const val ANNUAL = "pro_annual"                                // a prepaid plan: one payment, 12 months, no automatic renewal
    const val ANNUAL_NOTE = "The annual plan is a single payment for 12 months of Pro. It doesn't renew automatically; when the year ends you can buy another."
    /** The base plan to sell for each product (a product can hold several; old ones may still be listed). */
    val BASE_PLAN = mapOf(MONTHLY to "monthly", ANNUAL to "yearly")
}

/** Owns the BillingClient while the Go Pro panel is on screen. */
private class PlayBilling(ctx: Context, val api: Api, val onMsg: (String) -> Unit, val onChanged: () -> Unit) : PurchasesUpdatedListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var details by mutableStateOf<Map<String, ProductDetails>>(emptyMap())
    private val client: BillingClient = BillingClient.newBuilder(ctx.applicationContext)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    fun start() {
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(r: BillingResult) {
                if (r.responseCode != BillingClient.BillingResponseCode.OK) return
                scope.launch { loadDetails(); syncExisting() }
            }
            override fun onBillingServiceDisconnected() {}
        })
    }

    fun stop() { client.endConnection() }

    private suspend fun loadDetails() {
        val ids = listOf(Store.MONTHLY, Store.ANNUAL).map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(BillingClient.ProductType.SUBS).build() }
        val res = client.queryProductDetails(QueryProductDetailsParams.newBuilder().setProductList(ids).build())
        details = res.productDetailsList.orEmpty().associateBy { it.productId }
    }

    /** Purchases made earlier, on another device, or interrupted before the server heard about them. */
    private suspend fun syncExisting() {
        val res = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS).build())
        res.purchasesList.forEach { handle(it) }
    }

    fun offerFor(d: ProductDetails?, id: String) = d?.subscriptionOfferDetails?.let { l -> l.firstOrNull { it.basePlanId == Store.BASE_PLAN[id] } ?: l.firstOrNull() }

    fun buy(activity: Activity, id: String) {
        val d = details[id]
        val offer = offerFor(d, id)
        if (d == null || offer == null) { onMsg("Google Play couldn't load that plan yet. Please try again in a moment."); return }
        val p = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).setOfferToken(offer.offerToken).build()
        val r = client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(p)).build())
        if (r.responseCode != BillingClient.BillingResponseCode.OK && r.responseCode != BillingClient.BillingResponseCode.USER_CANCELED) onMsg("Google Play couldn't start the purchase (${r.responseCode}).")
    }

    override fun onPurchasesUpdated(r: BillingResult, list: MutableList<Purchase>?) {
        when (r.responseCode) {
            BillingClient.BillingResponseCode.OK -> list?.forEach { p -> scope.launch { handle(p) } }
            BillingClient.BillingResponseCode.USER_CANCELED -> {}
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { syncExisting() }
            else -> onMsg("The purchase didn't go through (${r.responseCode}).")
        }
    }

    private suspend fun handle(p: Purchase) {
        if (p.purchaseState == Purchase.PurchaseState.PENDING) { onMsg("Your payment is pending. Pro will switch on when Google confirms it."); return }
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED) return
        val product = p.products.firstOrNull() ?: return
        try {
            api.playVerify(product, p.purchaseToken)                        // server asks Google, then grants Pro
            if (!p.isAcknowledged) client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.purchaseToken).build())
            onChanged()
        } catch (e: ApiError) { onMsg(e.msg) } catch (e: Exception) { onMsg("Couldn't reach the server to activate Pro. It will be retried next time you open the app.") }
    }
}

private tailrec fun Context.activity(): Activity? = when (this) { is Activity -> this; is ContextWrapper -> baseContext.activity(); else -> null }

@Composable
fun GoProButtons(api: Api, onMsg: (String) -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val pb = remember { PlayBilling(ctx, api, onMsg, onChanged) }
    DisposableEffect(pb) { pb.start(); onDispose { pb.stop() } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((id, label) in listOf(Store.MONTHLY to "Monthly", Store.ANNUAL to "Annual")) {
            val price = pb.offerFor(pb.details[id], id)?.pricingPhases?.pricingPhaseList?.firstOrNull()?.formattedPrice
            Button(enabled = pb.details.isNotEmpty(), onClick = { ctx.activity()?.let { pb.buy(it, id) } }) { Text(if (price != null) "$label · $price" else label) }
        }
    }
    Text(Store.ANNUAL_NOTE, fontSize = 12.sp, color = Cal.muted)
    Text(Store.PAY_NOTE, fontSize = 12.sp, color = Cal.muted)
}

/** Called once after sign-in: tells the server about any Play subscription (renewals, a new phone) so Pro stays in step. */
@Composable
fun SyncPurchases(api: Api, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    DisposableEffect(Unit) {
        val pb = PlayBilling(ctx, api, {}, onChanged)
        pb.start()
        onDispose { pb.stop() }
    }
}


/** Owns a BillingClient while the "Buy tracks" window is open: lists the packs with Google's own prices, buys one, has the server credit it, then consumes it. */
private class PlayTracks(ctx: Context, val api: Api, val onMsg: (String) -> Unit, val onCredited: () -> Unit) : PurchasesUpdatedListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    var details by mutableStateOf<Map<String, ProductDetails>>(emptyMap())
    var ready by mutableStateOf(false)
    var busy by mutableStateOf(false)
    private val client: BillingClient = BillingClient.newBuilder(ctx.applicationContext)
        .setListener(this)
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .build()

    fun start() {
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(r: BillingResult) {
                if (r.responseCode != BillingClient.BillingResponseCode.OK) { onMsg("Google Play isn't available right now (${r.responseCode})."); return }
                scope.launch { loadDetails(); ready = true; syncExisting() }
            }
            override fun onBillingServiceDisconnected() { ready = false }
        })
    }

    fun stop() { client.endConnection() }

    private suspend fun loadDetails() {
        val ids = Store.TRACK_PACKS.map { QueryProductDetailsParams.Product.newBuilder().setProductId("tracks_$it").setProductType(BillingClient.ProductType.INAPP).build() }
        val res = client.queryProductDetails(QueryProductDetailsParams.newBuilder().setProductList(ids).build())
        details = res.productDetailsList.orEmpty().associateBy { it.productId }
    }

    /** Packs paid for but not yet credited (the phone lost its connection part-way): credit them now. The server never credits one twice. */
    private suspend fun syncExisting() {
        val res = client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build())
        res.purchasesList.forEach { handle(it) }
    }

    fun buy(activity: Activity, n: Int) {
        val d = details["tracks_$n"]
        if (d == null) { onMsg("Google Play couldn't load that pack yet. Please try again in a moment."); return }
        val p = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build()
        val r = client.launchBillingFlow(activity, BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(p)).build())
        if (r.responseCode != BillingClient.BillingResponseCode.OK && r.responseCode != BillingClient.BillingResponseCode.USER_CANCELED) onMsg("Google Play couldn't start the purchase (${r.responseCode}).")
    }

    override fun onPurchasesUpdated(r: BillingResult, list: MutableList<Purchase>?) {
        when (r.responseCode) {
            BillingClient.BillingResponseCode.OK -> list?.forEach { p -> scope.launch { handle(p) } }
            BillingClient.BillingResponseCode.USER_CANCELED -> {}
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> scope.launch { syncExisting() }
            else -> onMsg("The purchase didn't go through (${r.responseCode}).")
        }
    }

    private suspend fun handle(p: Purchase) {
        if (p.purchaseState == Purchase.PurchaseState.PENDING) { onMsg("Your payment is pending. The tracks will be added when Google confirms it."); return }
        if (p.purchaseState != Purchase.PurchaseState.PURCHASED) return
        val product = p.products.firstOrNull() ?: return
        if (!product.startsWith("tracks_")) return
        busy = true
        try {
            api.playTracks(product, p.purchaseToken)                       // server asks Google, then credits the tracks once
            try { client.consumePurchase(ConsumeParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) } catch (_: Exception) {}   // so the same pack can be bought again
            onMsg("Tracks added. Thank you!")
            onCredited()
        } catch (e: ApiError) { onMsg(e.msg) } catch (e: Exception) { onMsg("Couldn't reach the server to add your tracks. They will be added next time you open this window.") }
        busy = false
    }
}

/** Google Play build: track packs (APRA AMCOS licence fees, 18c a track) are bought with Google Play. */
@Composable
fun BuyTracksButton(api: Api, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier, label: String = "Buy track packs", onChanged: () -> Unit = {}) {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    androidx.compose.material3.OutlinedButton(onClick = { open = true }, modifier = modifier) { Text(label) }
    if (!open) return
    var msg by remember { mutableStateOf("") }
    val pt = remember { PlayTracks(ctx, api, { msg = it }, { AppEvents.resume.intValue++; onChanged() }) }
    DisposableEffect(pt) { pt.start(); onDispose { pt.stop() } }
    androidx.compose.material3.AlertDialog(onDismissRequest = { open = false }, containerColor = Cal.panel,
        title = { Text("Buy tracks") },
        text = { androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Each track you analyse from a link or from this phone carries an APRA AMCOS music licence fee (18c). Tracks don't expire.", fontSize = 13.sp)
            if (!pt.ready) Text("Loading prices from Google Play…", fontSize = 13.sp, color = Cal.muted)
            else if (pt.details.isEmpty()) Text("Track packs aren't available from Google Play right now. Please try again later.", fontSize = 13.sp, color = Cal.bad)
            androidx.compose.foundation.layout.Column(modifier = androidx.compose.ui.Modifier.heightIn(max = 300.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (n in Store.TRACK_PACKS) {
                    val d = pt.details["tracks_$n"] ?: continue
                    val price = d.oneTimePurchaseOfferDetails?.formattedPrice ?: ""
                    androidx.compose.material3.OutlinedButton(enabled = !pt.busy, modifier = androidx.compose.ui.Modifier.fillMaxWidth(), onClick = { msg = ""; ctx.activity()?.let { pt.buy(it, n) } }) {
                        Text("$n tracks · $price")
                    }
                }
            }
            if (pt.busy) Text("Adding your tracks…", fontSize = 13.sp)
            if (msg.isNotBlank()) Text(msg, fontSize = 13.sp, color = if (msg.startsWith("Tracks added")) Cal.muted else Cal.bad)
        } },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = { open = false }) { Text("Close") } })
}
