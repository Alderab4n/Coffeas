@file:OptIn(ExperimentalMaterial3Api::class)

package fr.caisse.cafe.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import fr.caisse.cafe.AppViewModel
import fr.caisse.cafe.data.Product
import fr.caisse.cafe.data.StockMove
import fr.caisse.cafe.data.formatDate
import kotlinx.coroutines.launch

@Composable
fun StocksTab(vm: AppViewModel) {
    val products by vm.allProducts.collectAsState()
    val version by vm.version.collectAsState()
    val scope = rememberCoroutineScope()
    var moves by remember { mutableStateOf<List<StockMove>>(emptyList()) }
    var restocking by remember { mutableStateOf<Product?>(null) }
    var editing by remember { mutableStateOf<Product?>(null) }

    LaunchedEffect(version) { moves = vm.read { stockMoves(30) } }

    val toBuy = products.filter { it.active && it.low }

    LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 32.dp)) {
        item {
            Card(
                Modifier.fillMaxWidth().padding(8.dp),
                colors = if (toBuy.isEmpty()) CardDefaults.cardColors()
                else CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    if (toBuy.isEmpty()) {
                        Text("✅ Rien à racheter pour l'instant.")
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, null)
                            Text("  À racheter", fontWeight = FontWeight.Bold)
                        }
                        toBuy.forEach { p ->
                            Text("${p.name} : ${if (p.soldOut) "épuisé" else "plus que ${p.stock}"}")
                        }
                    }
                    Text(
                        "Le stock baisse tout seul à chaque consommation. Un produit à 0 s'affiche « Épuisé » sur la caisse.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        items(products, key = { it.id }) { p ->
            val stock = p.stock
            ListItem(
                leadingContent = { ProductIcon(p, 44.dp) },
                headlineContent = { Text(p.name + if (p.active) "" else " (masqué)") },
                supportingContent = {
                    when {
                        stock == null -> Text("Stock non suivi", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        p.soldOut -> Text("Épuisé", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                        p.low -> Text("$stock en stock · à racheter", color = Color(0xFFE65100), fontWeight = FontWeight.Bold)
                        else -> Text("$stock en stock", fontWeight = FontWeight.Bold)
                    }
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (stock != null) FilledTonalButton(onClick = { restocking = p }) { Text("+ Réappro") }
                        IconButton(onClick = { editing = p }) { Icon(Icons.Default.Edit, contentDescription = "Réglages du stock") }
                    }
                },
            )
            HorizontalDivider()
        }
        item {
            Text(
                "Derniers mouvements",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp),
            )
        }
        if (moves.isEmpty()) item { Text("Aucun mouvement.", Modifier.padding(16.dp)) }
        items(moves, key = { "m" + it.id }) { m ->
            ListItem(
                headlineContent = { Text(m.productName) },
                supportingContent = { Text("${formatDate(m.ts)} · ${m.reason}") },
                trailingContent = {
                    Text(
                        (if (m.delta > 0) "+" else "") + m.delta,
                        fontWeight = FontWeight.Bold,
                        color = if (m.delta >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    )
                },
            )
        }
    }

    restocking?.let { p ->
        RestockDialog(p, onDismiss = { restocking = null }) { q ->
            scope.launch { vm.write { restock(p.id, q, "Réapprovisionnement") }; restocking = null }
        }
    }
    editing?.let { p ->
        StockSettingsDialog(p, onDismiss = { editing = null }) { value, low ->
            scope.launch { vm.write { setStock(p.id, value, low) }; editing = null }
        }
    }
}

@Composable
private fun QtyField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = { s -> onChange(s.filter(Char::isDigit).take(5)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

@Composable
private fun RestockDialog(p: Product, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var qty by remember { mutableStateOf("") }
    val q = qty.toIntOrNull() ?: 0
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { ProductIcon(p, 48.dp) },
        title = { Text("Réapprovisionner ${p.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Stock actuel : ${p.stock ?: 0}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(6, 12, 24, 50).forEach { n -> AssistChip(onClick = { qty = "$n" }, label = { Text("+$n") }) }
                }
                QtyField(qty, { qty = it }, "Quantité ajoutée")
                if (q > 0) Text("Nouveau stock : ${(p.stock ?: 0) + q}", fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = { Button(enabled = q > 0, onClick = { onSave(q) }) { Text("Ajouter") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

@Composable
private fun StockSettingsDialog(p: Product, onDismiss: () -> Unit, onSave: (Int?, Int) -> Unit) {
    var track by remember { mutableStateOf(p.stock != null) }
    var value by remember { mutableStateOf((p.stock ?: 0).coerceAtLeast(0).toString()) }
    var low by remember { mutableStateOf(p.lowStock.toString()) }
    val v = value.toIntOrNull()
    val l = low.toIntOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { ProductIcon(p, 48.dp) },
        title = { Text("Stock : ${p.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Suivre le stock")
                        Text(
                            if (track) "Le produit devient « Épuisé » à 0." else "Le produit est toujours disponible.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = track, onCheckedChange = { track = it })
                }
                if (track) {
                    QtyField(value, { value = it }, "Quantité réelle (inventaire)")
                    QtyField(low, { low = it }, "Alerte « à racheter » à partir de")
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !track || (v != null && l != null),
                onClick = { onSave(if (track) v else null, l ?: p.lowStock) },
            ) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}
