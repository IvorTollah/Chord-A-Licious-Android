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
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
        Header("Chords for the music you love")
        Spacer(Modifier.height(20.dp))
        Panel(Modifier.fillMaxWidth()) {
            if (sent) {
                Text("Check your e-mail", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("We've sent a link to $email. Tap it to confirm your address and start your free 30 days of Pro, then come back here and log in. It can take a minute; look in your junk folder if it doesn't arrive.", color = Cal.muted)
                Button(modifier = Modifier.fillMaxWidth(), onClick = onBack) { Text("Log in") }
            } else {
                Text("Start your free 30 days of Pro", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Every feature for 30 days, no card needed. After that, keep Free for as long as you like.", color = Cal.muted, fontSize = 13.sp)
                EmailField(email, { email = it }, newAccount = true, modifier = Modifier.fillMaxWidth())
                PasswordField(pw, { pw = it }, "Password (8 or more characters)", newAccount = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.Top) {
                    Checkbox(agree, { agree = it })
                    Column(Modifier.padding(top = 12.dp)) {
                        Text("I agree to the Terms of Use and Privacy Policy. I'm responsible for having the right to use the music I analyse, and I'll use Chord-A-Licious for private study and practice.", fontSize = 12.sp, color = Cal.muted)
                        Row { TextButton(onClick = { open("/terms") }) { Text("Terms of Use") }; TextButton(onClick = { open("/privacy") }) { Text("Privacy Policy") } }
                    }
                }
                err?.let { Text(it, color = Cal.bad) }
                Button(enabled = !busy && email.isNotBlank() && pw.length >= 8 && agree, modifier = Modifier.fillMaxWidth(), onClick = {
                    busy = true; err = null
                    scope.launch { try { api.signup(email.trim(), pw); sent = true } catch (e: ApiError) { err = e.msg } catch (e: Exception) { err = "Couldn't reach the server." }; busy = false }
                }) { Text(if (busy) "Creating…" else "Create my account") }
            }
        }
        if (!sent) TextButton(onClick = onBack) { Text("I already have an account — log in") }
    }
}
