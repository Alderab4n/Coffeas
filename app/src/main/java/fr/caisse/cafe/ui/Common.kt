@file:OptIn(ExperimentalMaterial3Api::class)

package fr.caisse.cafe.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import fr.caisse.cafe.data.PIN_LENGTH
import fr.caisse.cafe.data.PinCheck
import fr.caisse.cafe.data.PIN_FAILS_BEFORE_BLOCK
import fr.caisse.cafe.data.formatDuration
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------- Thème ----------

private val LightColors = lightColorScheme(
    primary = Color(0xFF6F4E37),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF3E0D2),
    onPrimaryContainer = Color(0xFF2B1608),
    secondary = Color(0xFF8D6E63),
    tertiary = Color(0xFF2E7D32),
    background = Color(0xFFFFFBF8),
    surface = Color(0xFFFFFBF8),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFE0B999),
    onPrimary = Color(0xFF3E2411),
    primaryContainer = Color(0xFF5A3A24),
    onPrimaryContainer = Color(0xFFF3E0D2),
    secondary = Color(0xFFBCAAA4),
    tertiary = Color(0xFF81C784),
)

@Composable
fun CaisseTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}

@Composable
fun balanceColor(cents: Long): Color = when {
    cents < 0 -> Color(0xFFB71C1C) // négatif : rouge foncé
    cents < 200 -> Color(0xFFEC407A) // solde bas : rose
    else -> MaterialTheme.colorScheme.tertiary
}

// ---------- Avatar ----------

private val avatarColors = listOf(
    0xFF8D6E63, 0xFF5C6BC0, 0xFF26A69A, 0xFFEF6C00, 0xFFAB47BC, 0xFF42A5F5, 0xFF66BB6A, 0xFFEC407A,
).map { Color(it) }

@Composable
fun Avatar(name: String, image: String? = null, size: Dp = 56.dp) {
    val img = rememberImage(image)
    if (img != null) {
        Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size).clip(CircleShape))
        return
    }
    val initials = name.split(" ", "-").filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.first().uppercase() }.ifEmpty { "?" }
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(avatarColors[(name.hashCode() and 0x7fffffff) % avatarColors.size]),
        contentAlignment = Alignment.Center,
    ) {
        Text(initials, color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.38f).sp)
    }
}

// ---------- Bandeau ----------

/**
 * Message personnalisé affiché dans la barre du haut entre le nom et les icônes.
 * Il défile en continu de droite à gauche, quelle que soit sa longueur.
 */
@Composable
fun BannerStrip(text: String, modifier: Modifier = Modifier) {
    if (text.isBlank()) return
    val message = text.trim().replace('\n', ' ')
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 14.dp).clipToBounds()) {
            val boxWidth = constraints.maxWidth.toFloat()
            val speed = with(LocalDensity.current) { 70.dp.toPx() } // pixels par seconde
            var textWidth by remember(message) { mutableFloatStateOf(0f) }
            val offset = remember(message) { Animatable(boxWidth) }
            LaunchedEffect(message, boxWidth, textWidth) {
                if (textWidth <= 0f || boxWidth <= 0f) return@LaunchedEffect
                while (true) {
                    offset.snapTo(boxWidth)
                    val millis = ((boxWidth + textWidth) / speed * 1000).toInt()
                    offset.animateTo(-textWidth, tween(millis, easing = LinearEasing))
                }
            }
            Text(
                message,
                maxLines = 1,
                softWrap = false,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .padding(vertical = 6.dp)
                    .wrapContentWidth(align = Alignment.Start, unbounded = true)
                    .onSizeChanged { textWidth = it.width.toFloat() }
                    .graphicsLayer { translationX = offset.value },
            )
        }
    }
}

// ---------- Champs ----------

@Composable
fun PinField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    length: Int = PIN_LENGTH,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(length)) },
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = modifier,
    )
}

@Composable
fun MoneyField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { s -> onChange(s.filter { it.isDigit() || it == ',' || it == '.' || it == '-' }) },
        label = { Text(label) },
        suffix = { Text("€") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier,
    )
}

// ---------- Clavier de code ----------

/**
 * Saisie d'un code de [length] chiffres sur un pavé numérique.
 * Après 3 erreurs, le compte est bloqué 30 secondes (blocage enregistré : il tient même si on ferme le pavé).
 */
@Composable
fun PinDialog(
    title: String,
    subtitle: String? = null,
    length: Int = PIN_LENGTH,
    onDismiss: () -> Unit,
    /** Blocage déjà en cours (enregistré dans la base), lu à l'ouverture du pavé. */
    initialStatus: suspend () -> PinCheck?,
    check: suspend (String) -> PinCheck,
    onSuccess: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var lockedUntil by remember { mutableLongStateOf(0L) }
    var blocked by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    // Le blocage est gardé par compte dans la base : fermer et rouvrir le pavé ne l'annule pas.
    LaunchedEffect(Unit) {
        when (val s = initialStatus()) {
            PinCheck.Blocked -> blocked = true
            is PinCheck.Locked -> lockedUntil = s.until
            else -> {}
        }
        now = System.currentTimeMillis()
    }

    LaunchedEffect(lockedUntil) {
        while (System.currentTimeMillis() < lockedUntil) {
            now = System.currentTimeMillis()
            delay(250)
        }
        now = System.currentTimeMillis()
    }
    // Ferme le pavé si personne ne touche pendant 30 s.
    LaunchedEffect(pin, lockedUntil) {
        delay(30_000)
        if (System.currentTimeMillis() >= lockedUntil) onDismiss()
    }
    val locked = blocked || now < lockedUntil

    fun press(digit: String) {
        if (locked || checking || pin.length >= length) return
        pin += digit
        error = null
        if (pin.length == length) {
            val attempt = pin
            checking = true
            scope.launch {
                val result = check(attempt)
                checking = false
                when (result) {
                    PinCheck.Ok -> onSuccess()
                    is PinCheck.Wrong -> {
                        pin = ""
                        error = "Code incorrect : encore ${result.attemptsLeft} essai(s)"
                    }
                    is PinCheck.Locked -> {
                        pin = ""
                        lockedUntil = result.until
                        now = System.currentTimeMillis()
                    }
                    PinCheck.Blocked -> {
                        pin = ""
                        blocked = true
                    }
                }
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(28.dp), tonalElevation = 6.dp) {
            Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                if (subtitle != null) {
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(if (length > 4) 12.dp else 16.dp)) {
                    repeat(length) { i ->
                        Box(
                            Modifier.size(18.dp).clip(CircleShape).background(
                                if (i < pin.length) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant
                            )
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                val msg = when {
                    blocked -> "Compte bloqué après $PIN_FAILS_BEFORE_BLOCK codes faux : demandez à l'administrateur de le débloquer."
                    locked -> "Trop d'essais. Réessayez dans ${formatDuration(lockedUntil - now)}"
                    else -> error ?: " "
                }
                Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "C", "0", "⌫").chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        row.forEach { k ->
                            FilledTonalButton(
                                onClick = {
                                    when (k) {
                                        "C" -> pin = ""
                                        "⌫" -> pin = pin.dropLast(1)
                                        else -> press(k)
                                    }
                                },
                                enabled = !locked && !checking,
                                shape = CircleShape,
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(76.dp),
                            ) { Text(k, fontSize = 26.sp) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                TextButton(onClick = onDismiss) { Text("Annuler") }
            }
        }
    }
}
