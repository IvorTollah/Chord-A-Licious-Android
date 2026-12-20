package nz.co.chordalicious.app

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.CastOptions

const val CAST_APP_ID = "E969B0E2"
const val CAST_NS = "urn:x-cast:nz.co.chordalicious"

/** Tells the Cast library which receiver (the Chord-A-Licious TV page) to start on the Chromecast. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions = CastOptions.Builder().setReceiverApplicationId(CAST_APP_ID).build()
    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/** Google Play build: the connection to a Chromecast. [connected] is true while the TV is showing the song. */
class CastTv(private val cc: CastContext) {
    var connected by mutableStateOf(cc.sessionManager.currentCastSession?.isConnected == true)
        private set
    private val listener = object : SessionManagerListener<CastSession> {
        private fun on(v: Boolean) { connected = v }
        override fun onSessionStarted(s: CastSession, id: String) = on(true)
        override fun onSessionResumed(s: CastSession, wasSuspended: Boolean) = on(true)
        override fun onSessionEnded(s: CastSession, e: Int) = on(false)
        override fun onSessionSuspended(s: CastSession, r: Int) = on(false)
        override fun onSessionStartFailed(s: CastSession, e: Int) = on(false)
        override fun onSessionResumeFailed(s: CastSession, e: Int) = on(false)
        override fun onSessionStarting(s: CastSession) {}
        override fun onSessionResuming(s: CastSession, id: String) {}
        override fun onSessionEnding(s: CastSession) {}
    }
    fun attach() { cc.sessionManager.addSessionManagerListener(listener, CastSession::class.java); connected = cc.sessionManager.currentCastSession?.isConnected == true }
    fun detach() { cc.sessionManager.removeSessionManagerListener(listener, CastSession::class.java) }
    fun send(json: String) { try { cc.sessionManager.currentCastSession?.sendMessage(CAST_NS, json) } catch (_: Exception) {} }
    fun stop() { try { cc.sessionManager.endCurrentSession(true) } catch (_: Exception) {} }
    val selector: MediaRouteSelector get() = cc.mergedSelector ?: MediaRouteSelector.Builder().addControlCategory(com.google.android.gms.cast.CastMediaControlIntent.categoryForCast(CAST_APP_ID)).build()
}

@Composable
fun rememberCastTv(): CastTv? {
    val ctx = LocalContext.current.applicationContext
    val tv = remember {
        try { CastTv(CastContext.getSharedInstance(ctx)) } catch (_: Throwable) { null }        // no Google Play services on this phone
    }
    DisposableEffect(tv) { tv?.attach(); onDispose { tv?.detach() } }
    return tv
}

/** The Cast button: opens a list of Chromecasts on the Wi-Fi; while connected, it ends the cast. */
@Composable
fun CastButton(tv: CastTv?, modifier: Modifier = Modifier) {
    if (tv == null) return
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val routes = remember { mutableStateListOf<MediaRouter.RouteInfo>() }
    val router = remember { MediaRouter.getInstance(ctx.applicationContext) }
    DisposableEffect(open) {
        if (!open) return@DisposableEffect onDispose {}
        val cb = object : MediaRouter.Callback() {
            private fun refresh() { routes.clear(); routes.addAll(router.routes.filter { !it.isDefaultOrBluetooth && it.matchesSelector(tv.selector) }) }
            override fun onRouteAdded(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteRemoved(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
            override fun onRouteChanged(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        }
        router.addCallback(tv.selector, cb, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        routes.clear(); routes.addAll(router.routes.filter { !it.isDefaultOrBluetooth && it.matchesSelector(tv.selector) })
        onDispose { router.removeCallback(cb) }
    }
    val tile = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)         // the same rounded tile as Home, playlists, folder and Share; lit blue while casting
    androidx.compose.foundation.layout.Box(modifier.clip(tile).background(if (tv.connected) androidx.compose.ui.graphics.Color(0xFF38BDF8) else androidx.compose.ui.graphics.Color(0xFF16233A))
        .border(1.dp, Cal.border, tile).clickable { if (tv.connected) tv.stop() else open = true }, androidx.compose.ui.Alignment.Center) {
        SvgIcon(ICON_CAST, 24f, 24f, 22.dp, tint = if (tv.connected) androidx.compose.ui.graphics.Color(0xFF0F172A) else androidx.compose.ui.graphics.Color(0xFFF1F5F9))
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Cast to a TV") },
        text = {
            Column(Modifier.heightIn(max = 300.dp)) {
                if (routes.isEmpty()) Text("Looking for Chromecasts on your Wi-Fi…", fontSize = 14.sp)
                routes.forEach { r ->
                    Text(r.name, fontSize = 17.sp, modifier = Modifier.clickable { open = false; router.selectRoute(r) }.padding(vertical = 12.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
    )
}

private val MediaRouter.RouteInfo.isDefaultOrBluetooth: Boolean get() = isDefault || isBluetooth
