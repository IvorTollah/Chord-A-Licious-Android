package nz.co.chordalicious.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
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
