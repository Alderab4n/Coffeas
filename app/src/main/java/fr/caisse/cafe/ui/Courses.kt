@file:OptIn(ExperimentalLayoutApi::class)

package fr.caisse.cafe.ui

import android.widget.Toast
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.caisse.cafe.AppViewModel
import fr.caisse.cafe.data.CourseLine
import fr.caisse.cafe.data.ProductRef
import fr.caisse.cafe.data.formatMoney
import fr.caisse.cafe.data.parseMoney
import fr.caisse.cafe.data.plainMoney
import kotlinx.coroutines.launch

/**
 * Session de courses validée en une fois : photo du ticket, scan des articles, association
 * aux lignes du ticket, saisie à la main, récapitulatif, puis stock, prix d'achat et caisse mis à jour.
 */
@Composable
fun CoursesScreen(vm: AppViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val products by vm.allProducts.collectAsState()
    val version by vm.version.collectAsState()
    val scope = rememberCoroutineScope()
    val lines = remember { mutableStateListOf<CourseLine>() }
    var refs by remember { mutableStateOf<List<ProductRef>>(emptyList()) }
    var reading by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var assigning by remember { mutableStateOf<ProductRef?>(null) }
    var unknownCode by remember { mutableStateOf<String?>(null) }
    var creatingRef by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }
    var recap by remember { mutableStateOf(false) }
    var total by remember { mutableStateOf("") }
    var totalEdited by remember { mutableStateOf(false) }

    LaunchedEffect(version) { refs = vm.read { allRefs() } }
    val sum = lines.sumOf { it.price }
    val totalText = if (totalEdited) total else if (sum > 0) plainMoney(sum) else ""

    val takeTicket = rememberTakePhoto { uri ->
        reading = true
        scope.launch {
            val read = readTicket(ctx, uri)
            // Libellés déjà associés lors de courses précédentes : référence reconnue automatiquement.
            lines += read.map { l -> l.copy(refId = vm.read { refForLabel(l.label) }) }
            reading = false
            Toast.makeText(ctx, if (read.isEmpty()) "Aucune ligne lue : saisissez-les à la main." else "${read.size} ligne(s) lue(s), vérifiez-les.", Toast.LENGTH_LONG).show()
        }
    }
    val startScan = rememberCameraAction { scanning = true }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = takeTicket, enabled = !reading) { Text("📷  Photo du ticket") }
                FilledTonalButton(onClick = startScan) { Text("▌▌  Scanner un article") }
                OutlinedButton(onClick = { lines += CourseLine("", 0); editing = lines.lastIndex }) { Text("+ Ligne à la main") }
                if (reading) CircularProgressIndicator()
            }
            if (refs.isNotEmpty()) {
                Text("Achats fréquents", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    refs.take(8).forEach { r -> AssistChip(onClick = { assigning = r }, label = { Text(r.name) }) }
                }
            }
        }
        HorizontalDivider()
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (lines.isEmpty()) item {
                Text(
                    "Prenez le ticket en photo, scannez les articles, ou ajoutez les lignes à la main.",
                    Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            itemsIndexed(lines) { i, l ->
                val ref = refs.firstOrNull { it.id == l.refId }
                ListItem(
                    headlineContent = { Text(l.label.ifBlank { "(sans libellé)" }) },
                    supportingContent = {
                        Text(
                            ref?.let { r -> "→ ${r.name} (${products.firstOrNull { it.id == r.productId }?.name ?: "?"}) × ${l.qty}" }
                                ?: "Non associée : ne compte que dans la dépense",
                            color = if (ref == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(formatMoney(l.price), fontWeight = FontWeight.Bold)
                            IconButton(onClick = { lines.removeAt(i) }) { Icon(Icons.Default.Delete, contentDescription = "Supprimer la ligne") }
                        }
                    },
                    modifier = Modifier.clickable { editing = i },
                )
                HorizontalDivider()
            }
        }
        Surface(tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                MoneyField(totalText, { total = it; totalEdited = true }, "Total du ticket", Modifier.weight(1f))
                Spacer(Modifier.width(12.dp))
                Button(enabled = parseMoney(totalText) != null && lines.isNotEmpty(), onClick = { recap = true }) { Text("Récapitulatif") }
            }
        }
    }

    if (scanning) BarcodeScannerDialog(
        onCode = { code ->
            scanning = false
            scope.launch {
                val r = vm.read { refByBarcode(code) }
                if (r != null) assigning = r else unknownCode = code
            }
        },
        onDismiss = { scanning = false },
    )
    unknownCode?.let { code ->
        if (creatingRef) {
            RefDialog(ProductRef(0, 0, code, "", 0), products = products, onDismiss = { unknownCode = null; creatingRef = false }) { r ->
                scope.launch {
                    val id = vm.write { saveRef(r) }
                    unknownCode = null; creatingRef = false
                    assigning = r.copy(id = id)
                }
            }
        } else {
            // Code inconnu : l'associer à une référence existante, ou en créer une.
            AlertDialog(
                onDismissRequest = { unknownCode = null },
                title = { Text("Code-barres inconnu") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("$code\n\nÀ quelle référence existante appartient-il ?", style = MaterialTheme.typography.bodyMedium)
                        if (refs.isEmpty()) Text("Aucune référence pour l'instant.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        refs.forEach { r ->
                            ListItem(
                                headlineContent = { Text(r.name) },
                                supportingContent = { Text(products.firstOrNull { it.id == r.productId }?.name ?: "?") },
                                modifier = Modifier.clickable {
                                    val updated = r.copy(barcode = code)
                                    scope.launch { vm.write { saveRef(updated) }; unknownCode = null; assigning = updated }
                                },
                            )
                        }
                    }
                },
                confirmButton = { Button(onClick = { creatingRef = true }) { Text("Créer une référence") } },
                dismissButton = { TextButton(onClick = { unknownCode = null }) { Text("Annuler") } },
            )
        }
    }
    assigning?.let { r ->
        AssignDialog(r, lines, onDismiss = { assigning = null }) { index ->
            if (index == null) lines += CourseLine(r.name, r.cost, 1, r.id)
            else lines[index] = lines[index].copy(refId = r.id)
            assigning = null
        }
    }
    editing?.let { i ->
        if (i in lines.indices) LineDialog(lines[i], refs, products, vm, onDismiss = {
            if (lines[i].label.isBlank() && lines[i].price == 0L) lines.removeAt(i)
            editing = null
        }) { lines[i] = it; editing = null }
    }
    if (recap) {
        val cents = parseMoney(totalText) ?: 0L
        AlertDialog(
            onDismissRequest = { recap = false },
            title = { Text("Récapitulatif des courses") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    lines.forEach { l ->
                        val r = refs.firstOrNull { it.id == l.refId }
                        Text(
                            if (r != null) "+${l.qty} ${products.firstOrNull { it.id == r.productId }?.name ?: "?"} (${r.name}, ${formatMoney(l.price / l.qty.coerceAtLeast(1))} l'unité)"
                            else "${l.label} : ${formatMoney(l.price)} (hors stock)",
                        )
                    }
                    HorizontalDivider()
                    Text("Sortie de caisse « Courses » : ${formatMoney(cents)}", fontWeight = FontWeight.Bold)
                    if (cents != lines.sumOf { it.price }) Text("Différent de la somme des lignes (${formatMoney(lines.sumOf { it.price })}).", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                Button(onClick = {
                    val snapshot = lines.toList()
                    scope.launch {
                        vm.write { commitCourses(snapshot, cents) }
                        Toast.makeText(ctx, "Courses enregistrées", Toast.LENGTH_SHORT).show()
                        onClose()
                    }
                }) { Text("Valider") }
            },
            dismissButton = { TextButton(onClick = { recap = false }) { Text("Retour") } },
        )
    }
}

/** Associe une référence (scannée ou suggérée) à une ligne du ticket, ou crée une ligne. */
@Composable
private fun AssignDialog(ref: ProductRef, lines: List<CourseLine>, onDismiss: () -> Unit, onPick: (Int?) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ref.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (lines.isNotEmpty()) Text("Quelle ligne du ticket ?", style = MaterialTheme.typography.labelLarge)
                lines.forEachIndexed { i, l ->
                    ListItem(
                        headlineContent = { Text(l.label.ifBlank { "(sans libellé)" }) },
                        supportingContent = { if (l.refId != null) Text("déjà associée") },
                        trailingContent = { Text(formatMoney(l.price)) },
                        modifier = Modifier.clickable { onPick(i) },
                    )
                }
            }
        },
        confirmButton = { Button(onClick = { onPick(null) }) { Text("Nouvelle ligne (${formatMoney(ref.cost)})") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Modifier une ligne : libellé, quantité, prix total, référence associée. */
@Composable
private fun LineDialog(
    line: CourseLine, refs: List<ProductRef>, products: List<fr.caisse.cafe.data.Product>, vm: AppViewModel,
    onDismiss: () -> Unit, onSave: (CourseLine) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf(line.label) }
    var qty by remember { mutableStateOf(line.qty.toString()) }
    var price by remember { mutableStateOf(if (line.price > 0) plainMoney(line.price) else "") }
    var refId by remember { mutableStateOf(line.refId) }
    var menu by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val cents = parseMoney(price)
    val q = qty.toIntOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ligne du ticket") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(label, { label = it.take(60) }, label = { Text("Libellé") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(qty, { qty = it.filter(Char::isDigit).take(3) }, label = { Text("Quantité") }, singleLine = true, modifier = Modifier.width(110.dp))
                    MoneyField(price, { price = it }, "Prix total de la ligne", Modifier.weight(1f))
                }
                Box {
                    OutlinedButton(onClick = { menu = true }) {
                        Text(refs.firstOrNull { it.id == refId }?.name ?: "Référence associée : aucune")
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Aucune (hors stock)") }, onClick = { refId = null; menu = false })
                        refs.forEach { r -> DropdownMenuItem(text = { Text(r.name) }, onClick = { refId = r.id; menu = false }) }
                    }
                }
                TextButton(onClick = { creating = true }) { Text("+ Nouvelle référence") }
            }
        },
        confirmButton = {
            Button(enabled = cents != null && cents >= 0 && q != null && q > 0, onClick = {
                onSave(CourseLine(label.trim(), cents!!, q!!, refId))
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
    if (creating) RefDialog(ProductRef(0, 0, null, label.trim(), cents?.let { c -> if (q != null && q > 0) c / q else c } ?: 0), products = products, onDismiss = { creating = false }) { r ->
        scope.launch { refId = vm.write { saveRef(r) }; creating = false }
    }
}
