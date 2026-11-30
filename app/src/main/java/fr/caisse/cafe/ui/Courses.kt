package fr.caisse.cafe.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.caisse.cafe.AppViewModel
import fr.caisse.cafe.data.CourseLine
import fr.caisse.cafe.data.Product
import fr.caisse.cafe.data.ProductRef
import fr.caisse.cafe.data.formatMoney
import fr.caisse.cafe.data.parseMoney
import fr.caisse.cafe.data.plainMoney
import kotlinx.coroutines.launch

/** Ligne du tableau en cours de saisie : les champs gardent le texte tapé. */
private data class Draft(val key: Long, val productId: Long? = null, val refId: Long? = null, val qty: String = "1", val unit: String = "")

private fun Draft.isEmpty() = productId == null && refId == null && unit.isBlank()
private fun Draft.lineTotal() = (qty.toIntOrNull() ?: 0) * (parseMoney(unit) ?: 0L)
private fun Draft.isValid() = productId != null && (qty.toIntOrNull() ?: 0) > 0 && (parseMoney(unit) ?: -1L) >= 0

// Largeurs des colonnes de quantité, prix et total (les colonnes Produit et Référence se partagent le reste).
private val QtyW = 90.dp
private val PriceW = 150.dp
private val TotalW = 110.dp
private val DeleteW = 48.dp

/**
 * Courses : un tableau d'articles achetés (produit, référence facultative, quantité, prix unitaire).
 * Choisir une référence remplit le produit et son dernier prix d'achat. « Valider la course » met le stock,
 * le coût moyen et les prix d'achat à jour, et sort le total de la caisse.
 */
@Composable
fun CoursesScreen(vm: AppViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val products by vm.allProducts.collectAsState()
    val version by vm.version.collectAsState()
    val scope = rememberCoroutineScope()
    var refs by remember { mutableStateOf<List<ProductRef>>(emptyList()) }
    val rows = remember { mutableStateListOf(Draft(0)) }
    var nextKey by remember { mutableLongStateOf(1) }
    var newRefFor by remember { mutableStateOf<Long?>(null) } // clé de la ligne qui crée une référence
    var recap by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var unknownCode by remember { mutableStateOf<String?>(null) }
    var creatingForCode by remember { mutableStateOf(false) }
    val startScan = rememberCameraAction { scanning = true }
    LaunchedEffect(version) { refs = vm.read { allRefs() } }

    /** Article scanné : +1 si sa référence est déjà dans le tableau, sinon une ligne ×1 à son dernier prix. */
    fun addScanned(r: ProductRef) {
        val i = rows.indexOfFirst { it.refId == r.id }
        if (i >= 0) {
            rows[i] = rows[i].copy(qty = ((rows[i].qty.toIntOrNull() ?: 0) + 1).toString())
        } else {
            val line = Draft(0, r.productId, r.id, "1", if (r.cost > 0) plainMoney(r.cost) else "")
            val empty = rows.indexOfFirst { it.isEmpty() }
            if (empty >= 0) rows[empty] = line.copy(key = rows[empty].key) else rows += line.copy(key = nextKey++)
        }
        Toast.makeText(ctx, "${r.name} ajouté", Toast.LENGTH_SHORT).show()
    }

    val filled = rows.filterNot { it.isEmpty() }
    val valid = filled.isNotEmpty() && filled.all { it.isValid() }
    val total = filled.sumOf { it.lineTotal() }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Une ligne par article acheté. Choisir une référence (ou scanner l'article) remplit le produit et le prix unitaire (dernier prix payé) : vous pouvez le corriger.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Button(onClick = startScan) { Text("▌▌  Scanner un article") }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Produit" to 2f, "Référence magasin" to 2f).forEach { (t, w) -> Text(t, Modifier.weight(w), fontWeight = FontWeight.Bold) }
                Text("Quantité", Modifier.width(QtyW), fontWeight = FontWeight.Bold)
                Text("Prix unitaire", Modifier.width(PriceW), fontWeight = FontWeight.Bold)
                Text("Total", Modifier.width(TotalW), fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
                Spacer(Modifier.width(DeleteW))
            }
            HorizontalDivider()
            rows.forEachIndexed { i, d ->
                CourseRow(
                    d, products, refs,
                    onChange = { rows[i] = it },
                    onDelete = { rows.removeAt(i); if (rows.isEmpty()) rows += Draft(nextKey++) },
                    onNewRef = { newRefFor = d.key },
                )
            }
            TextButton(onClick = { rows += Draft(nextKey++) }) { Text("+ Ajouter une ligne") }
        }
        Surface(tonalElevation = 3.dp) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Total de la course : ${formatMoney(total)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (filled.isNotEmpty() && !valid) Text(
                        "Chaque ligne doit avoir un produit, une quantité et un prix unitaire.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
                    )
                }
                Button(enabled = valid, onClick = { recap = true }) { Text("Valider la course") }
            }
        }
    }

    if (scanning) BarcodeScannerDialog(
        onCode = { code ->
            scanning = false
            scope.launch {
                val r = vm.read { refByBarcode(code) }
                if (r != null) addScanned(r) else unknownCode = code
            }
        },
        onDismiss = { scanning = false },
    )

    unknownCode?.let { code ->
        if (creatingForCode) {
            RefDialog(ProductRef(0, 0, code, "", 0), products, onDismiss = { unknownCode = null; creatingForCode = false }) { r ->
                scope.launch {
                    val id = vm.write { saveRef(r) }
                    unknownCode = null; creatingForCode = false
                    addScanned(r.copy(id = id))
                }
            }
        } else AlertDialog(
            // Code inconnu : l'associer à une référence existante, ou en créer une.
            onDismissRequest = { unknownCode = null },
            title = { Text("Code-barres inconnu") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("$code\n\nÀ quelle référence existante appartient-il ?")
                    if (refs.isEmpty()) Text("Aucune référence pour l'instant.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    refs.forEach { r ->
                        TextButton(onClick = {
                            val updated = r.copy(barcode = code)
                            scope.launch { vm.write { saveRef(updated) }; unknownCode = null; addScanned(updated) }
                        }) { Text("${r.name} · ${products.firstOrNull { it.id == r.productId }?.name ?: "?"}") }
                    }
                }
            },
            confirmButton = { Button(onClick = { creatingForCode = true }) { Text("Créer une référence") } },
            dismissButton = { TextButton(onClick = { unknownCode = null }) { Text("Annuler") } },
        )
    }

    newRefFor?.let { key ->
        val i = rows.indexOfFirst { it.key == key }
        val d = rows.getOrNull(i)
        if (d != null) RefDialog(ProductRef(0, d.productId ?: 0, null, "", parseMoney(d.unit) ?: 0), products, onDismiss = { newRefFor = null }) { r ->
            scope.launch {
                val id = vm.write { saveRef(r) }
                val j = rows.indexOfFirst { it.key == key }
                if (j >= 0) rows[j] = rows[j].copy(refId = id, productId = r.productId, unit = if (r.cost > 0) plainMoney(r.cost) else rows[j].unit)
                newRefFor = null
            }
        }
    }

    if (recap) AlertDialog(
        onDismissRequest = { recap = false },
        title = { Text("Valider la course ?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                filled.forEach { d ->
                    val p = products.firstOrNull { it.id == d.productId }?.name ?: "?"
                    val r = refs.firstOrNull { it.id == d.refId }?.name
                    Text("+${d.qty} $p" + (r?.let { " ($it)" } ?: "") + " à ${formatMoney(parseMoney(d.unit) ?: 0)} = ${formatMoney(d.lineTotal())}")
                }
                HorizontalDivider()
                Text("${formatMoney(total)} sortent de la caisse (« Courses »).", fontWeight = FontWeight.Bold)
            }
        },
        confirmButton = {
            Button(onClick = {
                val lines = filled.map { CourseLine(it.productId!!, it.qty.toInt(), parseMoney(it.unit)!!, it.refId) }
                scope.launch {
                    vm.write { commitCourses(lines) }
                    Toast.makeText(ctx, "Course enregistrée", Toast.LENGTH_SHORT).show()
                    onClose()
                }
            }) { Text("Valider") }
        },
        dismissButton = { TextButton(onClick = { recap = false }) { Text("Retour") } },
    )
}

/** Une ligne du tableau : produit, référence (remplit le prix), quantité, prix unitaire, total. */
@Composable
private fun CourseRow(d: Draft, products: List<Product>, refs: List<ProductRef>, onChange: (Draft) -> Unit, onDelete: () -> Unit, onNewRef: () -> Unit) {
    var productMenu by remember { mutableStateOf(false) }
    var refMenu by remember { mutableStateOf(false) }
    val ref = refs.firstOrNull { it.id == d.refId }
    // Références proposées : celles du produit choisi, ou toutes si aucun produit n'est encore choisi.
    val choices = refs.filter { d.productId == null || it.productId == d.productId }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(2f)) {
            OutlinedButton(onClick = { productMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(products.firstOrNull { it.id == d.productId }?.name ?: "Choisir…", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(expanded = productMenu, onDismissRequest = { productMenu = false }) {
                products.forEach { p ->
                    DropdownMenuItem(leadingIcon = { ProductIcon(p, 28.dp) }, text = { Text(p.name) }, onClick = {
                        productMenu = false
                        // Changer de produit retire une référence qui appartenait à un autre produit.
                        onChange(d.copy(productId = p.id, refId = d.refId.takeIf { ref?.productId == p.id }))
                    })
                }
            }
        }
        Box(Modifier.weight(2f)) {
            OutlinedButton(onClick = { refMenu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(ref?.name ?: "Aucune", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(expanded = refMenu, onDismissRequest = { refMenu = false }) {
                DropdownMenuItem(text = { Text("Aucune") }, onClick = { refMenu = false; onChange(d.copy(refId = null)) })
                choices.forEach { r ->
                    val pName = products.firstOrNull { it.id == r.productId }?.name ?: "?"
                    DropdownMenuItem(
                        text = { Text(r.name + (if (d.productId == null) " · $pName" else "") + if (r.cost > 0) " · ${formatMoney(r.cost)}" else "") },
                        onClick = {
                            refMenu = false
                            onChange(d.copy(refId = r.id, productId = r.productId, unit = if (r.cost > 0) plainMoney(r.cost) else d.unit))
                        },
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(text = { Text("+ Nouvelle référence…") }, onClick = { refMenu = false; onNewRef() })
            }
        }
        OutlinedTextField(
            d.qty, { s -> onChange(d.copy(qty = s.filter(Char::isDigit).take(4))) },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(QtyW),
        )
        OutlinedTextField(
            d.unit, { s -> onChange(d.copy(unit = s.filter { it.isDigit() || it == ',' || it == '.' })) },
            suffix = { Text("€") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.width(PriceW),
        )
        Text(formatMoney(d.lineTotal()), Modifier.width(TotalW), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
        IconButton(onClick = onDelete, modifier = Modifier.width(DeleteW)) { Icon(Icons.Default.Delete, contentDescription = "Supprimer la ligne") }
    }
}
