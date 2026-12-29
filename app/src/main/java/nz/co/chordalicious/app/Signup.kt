package nz.co.chordalicious.app

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** In-app account creation. The server e-mails a confirmation link; after tapping it the person comes back and logs in. */
@Composable
fun SignupScreen(api: Api, onBack: () -> Unit) {
    val scope = rememberCoroutineScope(); val ctx = LocalContext.current
    var email by remember { mutableStateOf("") }; var pw by remember { mutableStateOf("") }
    var agree by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }; var busy by remember { mutableStateOf(false) }
    var sent by remember { mutableStateOf(false) }
    fun open(path: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.SERVER + path)))
    val W = androidx.compose.ui.graphics.Color.White
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()) {
        HeroBanner("30 days of Pro", "Free. No card needed.")
        Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (sent) {
                Box(Modifier.size(84.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Cal.good).align(Alignment.CenterHorizontally), Alignment.Center) { SvgIcon(listOf(IconOp("M3 7l9 6 9-6M4 6h16v12H4z", stroke = W, sw = 2f)), 24f, 24f, 46.dp) }
                Text("Check your e-mail", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Cal.text, modifier = Modifier.align(Alignment.CenterHorizontally))
                Text("We sent a link to $email. Tap it, then log in. Look in junk if it's slow.", color = Cal.muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Button(modifier = Modifier.fillMaxWidth().height(56.dp), onClick = onBack) { Text("Log in", fontSize = 18.sp) }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    IconTile("Analyse any song", Color(0xFFE53935), listOf(IconOp("M8 5v14l11-7z", fill = W)), {}, Modifier.weight(1f))
                    IconTile("Edit chords", Color(0xFF1E88E5), listOf(IconOp("M4 20h4L19 9l-4-4L4 16z", stroke = W, sw = 2f)), {}, Modifier.weight(1f))
                    IconTile("Busker mode", Color(0xFF43A047), listOf(IconOp("M9 18V5l11-2v13M9 18a3 3 0 11-6 0 3 3 0 016 0zM20 16a3 3 0 11-6 0 3 3 0 016 0z", stroke = W, sw = 2f)), {}, Modifier.weight(1f))
                }
                EmailField(email, { email = it }, newAccount = true, modifier = Modifier.fillMaxWidth())
                PasswordField(pw, { pw = it }, "Password (8 or more)", newAccount = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(agree, { agree = it })
                    Text("I agree to the ", fontSize = 13.sp, color = Cal.text)
                    Text("Terms", fontSize = 13.sp, color = Cal.steel, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { open("/terms") })
                    Text(" and ", fontSize = 13.sp, color = Cal.text)
                    Text("Privacy Policy", fontSize = 13.sp, color = Cal.steel, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { open("/privacy") })
                }
                Text("I have the right to use the music I analyse, for private study and practice.", fontSize = 12.sp, color = Cal.muted)
                err?.let { Text(it, color = Cal.bad) }
                Button(enabled = !busy && email.isNotBlank() && pw.length >= 8 && agree, modifier = Modifier.fillMaxWidth().height(56.dp), onClick = {
                    busy = true; err = null
                    scope.launch { try { api.signup(email.trim(), pw); sent = true } catch (e: ApiError) { err = e.msg } catch (e: Exception) { err = "Couldn't reach the server." }; busy = false }
                }) { Text(if (busy) "Creating…" else "Create my account", fontSize = 18.sp) }
                TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("I already have an account") }
            }
        }
    }
}
