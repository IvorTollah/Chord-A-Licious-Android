package nz.co.chordalicious.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** What the page's video element reports (size and buffering), shown under the video while we work out why it can stay black. */
var ytDiag by androidx.compose.runtime.mutableStateOf("")

/**
 * YouTube's own embedded player, loaded the same way as the pasted-link screen loads it (the embed page with a Referer, which YouTube insists on).
 * The page's <video> element is what the song screen drives: `calPlayer.playVideo()`, `.pauseVideo()`, `.seekTo(s, true)`, `.setPlaybackRate(r)`, `.setVolume(0..100)`.
 * [onTick] is called about seven times a second with the video's time in seconds and a state (1 playing, 2 paused, 3 buffering, 0 ended).
 * [onError] is called with -1 when no video turns up (YouTube refused to play it here).
 */
@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
fun YtEmbed(id: String, onWeb: (android.webkit.WebView?) -> Unit, onReady: () -> Unit, onTick: (Double, Int) -> Unit, onError: (Int) -> Unit, modifier: Modifier, view: Int = 0, play: Boolean = false, onDur: (Double) -> Unit = {}) {
    val ready = rememberUpdatedState(onReady); val tick = rememberUpdatedState(onTick); val failed = rememberUpdatedState(onError); val web = rememberUpdatedState(onWeb); val durCb = rememberUpdatedState(onDur)
    androidx.compose.ui.viewinterop.AndroidView(modifier = modifier, factory = { c ->
        android.webkit.WebView(c).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            try { android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) } catch (_: Exception) {}
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.setSupportMultipleWindows(false); settings.useWideViewPort = true; settings.loadWithOverviewMode = true
            try { settings.offscreenPreRaster = true } catch (_: Exception) {}
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean { if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR) post { ytDiag = "page: " + m.message().take(60) }; return true }
            }
            webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(v: android.webkit.WebView, r: android.webkit.WebResourceRequest): Boolean = !(r.url.host ?: "").endsWith("youtube.com")     // taps on the page never take the window away from YouTube
            }
            val tidy = "(function(){var m=document.querySelector('meta[name=viewport]');if(!m){m=document.createElement('meta');m.name='viewport';document.head.appendChild(m)}m.setAttribute('content','width=360');if(document.getElementById('calTidy'))return;var s=document.createElement('style');s.id='calTidy';s.textContent='ytm-mobile-topbar-renderer,.mobile-topbar-header,ytm-watch-metadata-app-promo-renderer,ytm-single-column-watch-next-results-renderer,ytm-engagement-panel,ytm-slim-video-metadata-section-renderer,ytm-item-section-renderer,ytm-comments-entry-point-header-renderer,.watch-below-the-player,ytm-companion-slot,ytm-promoted-sparkles-web-renderer{display:none!important}body{overflow:hidden!important}';document.head.appendChild(s)})()"
            val helper = "if(!window.calPlayer){window.calPlayer={v:function(){return document.querySelector('video')}," +
                "playVideo:function(){var v=this.v();if(v)v.play();},pauseVideo:function(){var v=this.v();if(v)v.pause();}," +
                "seekTo:function(t){var v=this.v();if(v)v.currentTime=t;},setPlaybackRate:function(r){var v=this.v();if(v)v.playbackRate=r;}," +
                "setVolume:function(p){var v=this.v();if(v&&Math.abs(v.volume-p/100)>0.01)v.volume=p/100;}," +
                "unmute:function(){var v=this.v();if(v&&v.muted)v.muted=false;var b=document.querySelector('.ytp-unmute,.unmute-button,[class*=unmute],button[aria-label*=nmute]');if(b&&b.offsetParent!==null){try{b.click()}catch(e){}}}}}"
            val probe = object : Runnable {
                var n = 0; var found = false; var gone = false
                override fun run() {
                    if (gone || !isAttachedToWindow) return
                    n++
                    evaluateJavascript(tidy, null)
                    if (n % 10 == 3 && n < 120) evaluateJavascript("(function(){var b=document.querySelector('.ytp-autonav-toggle-button,.ytm-autonav-toggle-button-container,[class*=autonav-toggle],button[aria-label*=utoplay]');if(b&&(b.getAttribute('aria-pressed')==='true'||b.getAttribute('aria-checked')==='true'))b.click();try{var p=document.getElementById('movie_player');if(p&&p.setAutonavState)p.setAutonavState(1);}catch(e){}})()", null)       // \"play next video\" off
                    evaluateJavascript("(function(){" + helper + ";var v=document.querySelector('video');if(!v)return 'none';return [v.currentTime,v.paused?1:0,v.ended?1:0,v.readyState,v.videoWidth+'x'+v.videoHeight,v.getVideoPlaybackQuality?v.getVideoPlaybackQuality().totalVideoFrames+'/'+v.getVideoPlaybackQuality().droppedVideoFrames:'-',v.duration].join('|')})()") { r ->
                        val q = r.trim('"'); val f = q.split('|')
                        if (f.size >= 4) {
                            if (f.size >= 6 && n % 7 == 0) ytDiag = "video " + f[4] + " frames " + f[5]
                            val t = f[0].toDoubleOrNull() ?: 0.0; val paused = f[1] == "1"; val ended = f[2] == "1"; val rs = f[3].toIntOrNull() ?: 0
                            if (!found && rs >= 1) { found = true; if (play) evaluateJavascript("calPlayer.unmute();calPlayer.playVideo();", null) else evaluateJavascript("calPlayer.pauseVideo();", null); ready.value() }
                            else if (found) { if (f.size >= 7) { val d = f[6].toDoubleOrNull() ?: 0.0; if (d > 0 && !d.isInfinite()) durCb.value(d) }; if (play && paused && !ended && t < 1.0 && n % 8 == 0) evaluateJavascript("calPlayer.unmute();calPlayer.playVideo()", null)
                                tick.value(t, if (ended) 0 else if (paused) 2 else if (rs < 3) 3 else 1); if (!paused && n % 4 == 0) evaluateJavascript("calPlayer.unmute()", null) }     // YouTube starts muted: undo that as soon as it plays
                        } else if (!found && n == 70) { gone = true; failed.value(-1) }           // about ten seconds and still no video
                    }
                    postDelayed(this, 150)
                }
            }
            postDelayed(probe, 1500)
            if (view == 0 || view == 2) settings.userAgentString = settings.userAgentString.replace("; wv", "").replace(Regex(" Version/[0-9.]+"), "")      // look like ordinary Chrome
            if (view == 0) loadUrl("https://m.youtube.com/watch?v=" + id)
            else loadUrl("https://www.youtube.com/embed/" + id + "?autoplay=1&playsinline=1&rel=0&modestbranding=1&cc_load_policy=0&iv_load_policy=3&origin=https%3A%2F%2Fchordalicious.co.nz",
                mapOf("Referer" to "https://chordalicious.co.nz/"))
            web.value(this)
        }
    }, onRelease = { web.value(null); try { it.stopLoading(); it.destroy() } catch (_: Exception) {} })
}
