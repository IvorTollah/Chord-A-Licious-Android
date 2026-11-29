package nz.co.chordalicious.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** F-Droid / GitHub build: no Google libraries, so no Chromecast. */
class CastTv { val connected: Boolean get() = false; fun send(json: String) {} }

@Composable fun rememberCastTv(): CastTv? = null
@Composable fun CastButton(tv: CastTv?, modifier: Modifier = Modifier) {}
