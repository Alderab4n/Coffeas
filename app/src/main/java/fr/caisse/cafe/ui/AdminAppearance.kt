@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package fr.caisse.cafe.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.caisse.cafe.AppViewModel
import fr.caisse.cafe.data.Appearance
import kotlinx.coroutines.launch

private val palette = listOf(
    0xFFF3E0D2, 0xFFFFF8E1, 0xFFE8F5E9, 0xFFE3F2FD, 0xFFFCE4EC, 0xFFEDE7F6,
    0xFFECEFF1, 0xFFD7CCC8, 0xFF6F4E37, 0xFF263238, 0xFF1B5E20, 0xFF0D47A1, 0xFF4A148C, 0xFF000000,
)

private val logoEmojis = listOf("☕", "🍵", "🥤", "🍪", "🥐", "🏢", "⭐", "❤️", "🔥", "😀", "🐻", "🚀")

@Composable
/** Section « Apparence », affichée en haut des Réglages. */
fun AppearanceSection(vm: AppViewModel) {
    val current by vm.appearance.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember(current) { mutableStateOf(current.name) }
    var iconEmoji by remember(current) { mutableStateOf(current.iconEmoji) }
    var iconImage by remember(current) { mutableStateOf(current.iconImage) }
    var bgMode by remember(current) {
        mutableIntStateOf(if (current.bgImage != null) 2 else if (current.bgColor != null) 1 else 0)
    }
    var bgColor by remember(current) { mutableStateOf(current.bgColor ?: palette[0]) }
    var bgImage by remember(current) { mutableStateOf(current.bgImage) }
    var banner by remember(current) { mutableStateOf(current.banner) }

    val draft = Appearance(
        name = name.trim().ifEmpty { "Caisse café" },
        iconEmoji = iconEmoji.trim().ifEmpty { "☕" },
        iconImage = iconImage,
        bgColor = if (bgMode == 1) bgColor else null,
        bgImage = if (bgMode == 2) bgImage else null,
        banner = banner.trim(),
    )

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Apparence", style = MaterialTheme.typography.titleLarge)
        Text("Aperçu", style = MaterialTheme.typography.titleMedium)
        Box(Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(16.dp))) {
            AppBackground(draft) {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            draft.name, style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.weight(1f, fill = draft.banner.isBlank()),
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (draft.banner.isNotBlank()) {
                            Spacer(Modifier.width(12.dp))
                            BannerStrip(draft.banner, Modifier.weight(2f))
                            Spacer(Modifier.width(12.dp))
                        }
                        AppLogo(draft, 36.dp)
                        Text("  ⚙", fontSize = 20.sp)
                    }
                }
            }
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("Nom de la caisse", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(name, { name = it.take(40) }, singleLine = true, modifier = Modifier.fillMaxWidth())

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("Bandeau d'information (en haut de l'accueil)", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            banner, { banner = it.take(200) },
            placeholder = { Text("Ex. : Nouveau : thé glacé au frigo ! 🧊") },
            supportingText = { Text("Le message défile entre le nom et les icônes. Laissez vide pour masquer le bandeau.") },
            trailingIcon = {
                if (banner.isNotEmpty()) TextButton(onClick = { banner = "" }) { Text("Effacer") }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("Icône (en haut à droite de l'accueil)", style = MaterialTheme.typography.titleMedium)
        ImagePicker(iconImage, { iconImage = it }, round = true, placeholder = iconEmoji.ifBlank { "☕" })
        if (iconImage == null) {
            Text("Ou un emoji :", style = MaterialTheme.typography.bodyMedium)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(logoEmojis) { e ->
                    TextButton(onClick = { iconEmoji = e }, contentPadding = PaddingValues(4.dp)) { Text(e, fontSize = 26.sp) }
                }
            }
            OutlinedTextField(iconEmoji, { iconEmoji = it.take(4) }, label = { Text("Emoji") }, singleLine = true)
        }

        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("Fond d'écran", style = MaterialTheme.typography.titleMedium)
        val modes = listOf("Par défaut", "Couleur", "Photo")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            modes.forEachIndexed { i, m ->
                SegmentedButton(
                    selected = bgMode == i,
                    onClick = { bgMode = i },
                    shape = SegmentedButtonDefaults.itemShape(i, modes.size),
                ) { Text(m) }
            }
        }
        when (bgMode) {
            1 -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    palette.forEach { c ->
                        Box(
                            Modifier.size(44.dp).clip(CircleShape).background(Color(c))
                                .border(
                                    if (c == bgColor) 3.dp else 1.dp,
                                    if (c == bgColor) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    CircleShape,
                                )
                                .clickable { bgColor = c },
                        )
                    }
                }
                // Saisie libre en hexadécimal : la couleur s'applique quand les 6 chiffres sont tapés
                // (pas dès « #1B5 », code court valide qui remplacerait la saisie en cours par #11BB55).
                var hex by remember(bgColor) { mutableStateOf(toHexColor(bgColor)) }
                OutlinedTextField(
                    hex,
                    { s -> hex = s.take(7); if (s.trim().removePrefix("#").length == 6) parseHexColor(s)?.let { bgColor = it } },
                    label = { Text("Code couleur (hexadécimal)") },
                    supportingText = { Text("Exemple : #6F4E37") },
                    isError = parseHexColor(hex) == null,
                    leadingIcon = { Box(Modifier.size(24.dp).clip(CircleShape).background(Color(bgColor)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)) },
                    singleLine = true,
                )
            }
            2 -> ImagePicker(bgImage, { bgImage = it }, round = false, placeholder = "🖼️")
        }
        if (bgMode == 2 && bgImage == null) {
            Text("Choisissez une photo, sinon le fond par défaut sera utilisé.", style = MaterialTheme.typography.bodySmall)
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                scope.launch {
                    vm.write { saveAppearance(draft) }
                    Toast.makeText(ctx, "Apparence enregistrée", Toast.LENGTH_SHORT).show()
                }
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) { Text("Enregistrer", fontWeight = FontWeight.Bold) }
        Text(
            "Le nom affiché sous l'icône dans la liste des applications Android ne peut pas être modifié depuis l'app.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(1.dp))
    }
}

/** « #6F4E37 », « 6f4e37 » ou « #ABC » → couleur ARGB opaque ; null si le code n'est pas valide. */
fun parseHexColor(s: String): Long? {
    var h = s.trim().removePrefix("#")
    if (h.length == 3) h = h.map { "$it$it" }.joinToString("")
    if (h.length != 6 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
    return 0xFF000000L or h.toLong(16)
}

fun toHexColor(argb: Long): String = "#%06X".format(argb and 0xFFFFFFL)
