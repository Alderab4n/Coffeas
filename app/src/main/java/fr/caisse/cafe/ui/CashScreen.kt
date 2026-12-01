@file:OptIn(ExperimentalLayoutApi::class)

package fr.caisse.cafe.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import fr.caisse.cafe.AppViewModel
import fr.caisse.cafe.data.Cash
import fr.caisse.cafe.data.CashMove
import fr.caisse.cafe.data.formatDate
import fr.caisse.cafe.data.formatMoney
import fr.caisse.cafe.data.formatSigned
import fr.caisse.cafe.data.parseMoney
import kotlinx.coroutines.launch

private val OkGreen = Color(0xFF2E7D32)

/** Libellé d'un mouvement de caisse pour les listes. */
fun cashLabel(m: CashMove): String = when (m.kind) {
    Cash.RECOMPTAGE -> "Recomptage : ${formatMoney(m.counted ?: 0)} comptés (écart ${formatSigned(m.amount)})"
    Cash.INITIAL -> if (m.counted != null) "Montant de départ : ${formatMoney(m.counted)} comptés" else m.kind
    else -> m.kind + (m.note?.let { " · $it" } ?: "")
}

/** Caisse d'espèces : solde, dernier recomptage, saisies (solde initial, courses, remboursement, recomptage). */
@Composable
fun CashTab(vm: AppViewModel) {
    val version by vm.version.collectAsState()
    val scope = rememberCoroutineScope()
    var balance by remember { mutableLongStateOf(0L) }
    var tolerance by remember { mutableLongStateOf(200L) }
    var last by remember { mutableStateOf<CashMove?>(null) }
    var moves by remember { mutableStateOf<List<CashMove>>(emptyList()) }
    var recounting by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf(false) }

    LaunchedEffect(version) {
        first = vm.read { cashNeverCounted() }
        balance = vm.read { cashBalance() }
        tolerance = vm.read { this.tolerance } // this. : le réglage enregistré, pas la variable locale du même nom
        last = vm.read { lastRecount() }
        moves = vm.read { cashMoves() }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Solde de caisse", style = MaterialTheme.typography.titleMedium)
                    Text(formatMoney(balance), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    last?.let { r ->
                        val ok = kotlin.math.abs(r.amount) < tolerance
                        Text("Dernier recomptage le ${formatDate(r.ts)} : ${formatMoney(r.counted ?: 0)} comptés, écart ${formatSigned(r.amount)}")
                        Text(
                            if (ok) "OK (tolérance ${formatMoney(tolerance)})" else "Écart supérieur à la tolérance de ${formatMoney(tolerance)}",
                            color = if (ok) OkGreen else MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold,
                        )
                    } ?: Text("Aucun recomptage pour l'instant.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { recounting = true }, modifier = Modifier.padding(top = 8.dp)) { Text("Recompter la caisse") }
                    Text(
                        "Les recharges des comptes et les courses validées depuis « Produits et stock » s'enregistrent toutes seules. " +
                            "Le premier recomptage fixe le montant de départ de la caisse.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { Text("Mouvements", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
        if (moves.isEmpty()) item { Text("Aucun mouvement.") }
        items(moves, key = { it.id }) { m ->
            val deco = if (m.cancelled) TextDecoration.LineThrough else null
            ListItem(
                headlineContent = { Text(cashLabel(m), textDecoration = deco) },
                supportingContent = { Text(formatDate(m.ts) + if (m.cancelled) " · annulé" else "") },
                trailingContent = {
                    Text(
                        formatSigned(m.amount), fontWeight = FontWeight.Bold, textDecoration = deco,
                        color = if (m.amount >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    )
                },
            )
            HorizontalDivider()
        }
    }

    if (recounting) RecountDialog(balance, tolerance, first, onDismiss = { recounting = false }) { counted, note ->
        scope.launch { vm.write { recount(counted, note) }; recounting = false }
    }
}

@Composable
private fun RecountDialog(theoretical: Long, tolerance: Long, first: Boolean, onDismiss: () -> Unit, onSave: (Long, String?) -> Unit) {
    var counted by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val cents = parseMoney(counted)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recomptage de la caisse") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (first) Text("Premier comptage : le montant compté devient le montant de départ de la caisse (ce n'est pas un écart).")
                else Text("Solde théorique : ${formatMoney(theoretical)}")
                MoneyField(counted, { counted = it.replace("-", "") }, "Montant compté")
                if (cents != null && !first) {
                    val gap = cents - theoretical
                    val ok = kotlin.math.abs(gap) < tolerance
                    Text("Écart : ${formatSigned(gap)} · ${if (ok) "OK" else "à vérifier"}", fontWeight = FontWeight.Bold, color = if (ok) OkGreen else MaterialTheme.colorScheme.error)
                }
                OutlinedTextField(note, { note = it.take(80) }, label = { Text("Note (facultatif)") }, singleLine = true)
            }
        },
        confirmButton = { Button(enabled = cents != null && cents >= 0, onClick = { onSave(cents!!, note.trim().ifEmpty { null }) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
