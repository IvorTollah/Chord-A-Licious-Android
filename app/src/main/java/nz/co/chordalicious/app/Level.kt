package nz.co.chordalicious.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/**
 * A big card for setting Volume or Tempo with a finger: a tall slider you can drag or tap anywhere on, - / + buttons and quick presets.
 * [value] is the real value (1.0 = 100%); [lo]..[hi] is its range; [step] is what the - / + buttons move by.
 */
@Composable
fun LevelCard(title: String, value: Float, lo: Float, hi: Float, step: Float, presets: List<Float>, onValue: (Float) -> Unit, onDone: () -> Unit) {
    fun clamp(v: Float) = Math.round(v.coerceIn(lo, hi) * 100f) / 100f
    Dialog(onDismissRequest = onDone) {
        Panel(Modifier.fillMaxWidth(), pad = 18.dp, space = 14.dp, glow = true) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Cal.muted, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Text("${Math.round(value * 100)}%", fontWeight = FontWeight.ExtraBold, fontSize = 44.sp, color = Cal.text, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            val split = lo < 1f && hi > 1f                                  // 100% sits in the middle of the slider
            fun toPos(v: Float) = if (split) (if (v <= 1f) 0.5f * (v - lo) / (1f - lo) else 0.5f + 0.5f * (v - 1f) / (hi - 1f)) else (v - lo) / (hi - lo)
            fun fromPos(p: Float) = if (split) (if (p <= 0.5f) lo + (1f - lo) * (p / 0.5f) else 1f + (hi - 1f) * ((p - 0.5f) / 0.5f)) else lo + p * (hi - lo)
            SilverProgress(toPos(value).coerceIn(0f, 1f), { onValue(clamp(fromPos(it))) }, {},
                Modifier.fillMaxWidth().height(76.dp).padding(horizontal = 30.dp), track = 18.dp, knob = 2.1f)       // room at both ends so the glowing knob never touches the border
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((label, d) in listOf("−5" to -step * 5, "−1" to -step, "+1" to step, "+5" to step * 5))
                    OutlinedButton(onClick = { onValue(clamp(value + d)) }, modifier = Modifier.weight(1f).height(52.dp), contentPadding = PaddingValues(0.dp)) { Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (p in presets) OutlinedButton(onClick = { onValue(clamp(p)) }, modifier = Modifier.height(44.dp), contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Text("${Math.round(p * 100)}%", fontSize = 15.sp, color = if (Math.round(p * 100) == Math.round(value * 100)) Cal.steel else Cal.text)
                }
            }
            OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Done", fontSize = 17.sp) }
        }
    }
}
