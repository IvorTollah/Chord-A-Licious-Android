package nz.co.chordalicious.app

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

// Eye icons (Material "visibility" / "visibility_off" paths), drawn here so we don't pull in the big icons library.
private fun eye(name: String, d: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black)).build()
private val EyeOn = eye("eye", "M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5c-1.73,-4.39 -6,-7.5 -11,-7.5zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z")
private val EyeOff = eye("eyeOff", "M12,7c2.76,0 5,2.24 5,5 0,0.65 -0.13,1.26 -0.36,1.83l2.92,2.92c1.51,-1.26 2.7,-2.89 3.43,-4.75 -1.73,-4.39 -6,-7.5 -11,-7.5 -1.4,0 -2.74,0.25 -3.98,0.7l2.16,2.16C10.74,7.13 11.35,7 12,7zM2,4.27l2.28,2.28 0.46,0.46C3.08,8.3 1.78,10.02 1,12c1.73,4.39 6,7.5 11,7.5 1.55,0 3.03,-0.3 4.38,-0.84l0.42,0.42L19.73,22 21,20.73 3.27,3 2,4.27zM7.53,9.8l1.55,1.55c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.66 1.34,3 3,3 0.22,0 0.44,-0.03 0.65,-0.08l1.55,1.55c-0.67,0.33 -1.41,0.53 -2.2,0.53 -2.76,0 -5,-2.24 -5,-5 0,-0.79 0.2,-1.53 0.53,-2.2zM11.84,9.02l3.15,3.15 0.02,-0.16c0,-1.66 -1.34,-3 -3,-3l-0.17,0.01z")

/** E-mail box that tells Android (and so Bitwarden and other password managers) it holds an e-mail/username. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun EmailField(value: String, onChange: (String) -> Unit, newAccount: Boolean, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value, onChange, label = { Text("E-mail") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = modifier.semantics { contentType = if (newAccount) ContentType.NewUsername + ContentType.EmailAddress else ContentType.Username + ContentType.EmailAddress },
    )
}

/** Password box with an eye button to show or hide what's typed, and autofill hints so password managers offer to fill or save it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, label: String, newAccount: Boolean, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true,
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { shown = !shown }) {
                Icon(if (shown) EyeOff else EyeOn, contentDescription = if (shown) "Hide password" else "Show password", modifier = Modifier.size(24.dp))
            }
        },
        modifier = modifier.semantics { contentType = if (newAccount) ContentType.NewPassword else ContentType.Password },
    )
}


/** The standard "share" symbol: three dots joined by two lines. */
@androidx.compose.runtime.Composable
fun ShareGlyph(color: androidx.compose.ui.graphics.Color, size: androidx.compose.ui.unit.Dp) {
    androidx.compose.foundation.Canvas(androidx.compose.ui.Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        val a = androidx.compose.ui.geometry.Offset(w * 0.80f, h * 0.18f)
        val b = androidx.compose.ui.geometry.Offset(w * 0.20f, h * 0.50f)
        val c = androidx.compose.ui.geometry.Offset(w * 0.80f, h * 0.82f)
        val sw = w * 0.07f
        drawLine(color, a, b, strokeWidth = sw); drawLine(color, b, c, strokeWidth = sw)
        for (p in listOf(a, b, c)) drawCircle(color, w * 0.14f, p)
    }
}
