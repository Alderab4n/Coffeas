@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package fr.caisse.cafe.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.caisse.cafe.AppViewModel
import fr.caisse.cafe.data.PriceChange
import fr.caisse.cafe.data.Product
import fr.caisse.cafe.data.ProductRef
import fr.caisse.cafe.data.StockLot
import fr.caisse.cafe.data.StockMove
import fr.caisse.cafe.data.formatDate
import fr.caisse.cafe.data.formatMoney
import fr.caisse.cafe.data.parseMoney
import fr.caisse.cafe.data.plainMoney
import kotlinx.coroutines.launch

private val Orange = Color(0xFFE65100)
private val Green = Color(0xFF2E7D32)

val productEmojis = listOf(
    "☕", "🥤", "🥫", "🐂", "⚡", "🪽", "🥜", "💪", "🧇",
    "🍵", "🫖", "🧋", "🍫", "🥛", "🧃", "💧", "🫧", "🍺", "🍷", "🧉", "🍹",
    "🍪", "🍬", "🍭", "🍩", "🧁", "🍰", "🎂", "🥐", "🥖", "🥨", "🥯", "🧇", "🥞",
    "🥪", "🌭", "🍕", "🍔", "🌮", "🥗", "🍲", "🍜", "🍱", "🥟", "🍿", "🥜", "🧀",
    "🍎", "🍌", "🍊", "🍐", "🍇", "🍓", "🥝", "🍒", "🥭", "🍦", "🍨", "🛒",
)

/** Sous-pages de « Produits et stock » : chacune remplace toute la page. */
object StockPage {
    const val COURSES = "courses"
    const val INVENTAIRE = "inventaire"
    const val LISTE = "liste"
    const val MOUVEMENTS = "mouvements"
    const val REFERENCES = "references"
    const val PRIX = "prix"
    const val NEW_PRODUCT = "produit:new"
    fun product(id: Long) = "produit:$id"
    fun price(id: Long) = "prix:$id"
}

/** Titre affiché dans la barre du haut pour une sous-page. */
fun stockPageTitle(page: String, products: List<Product>): String = when (page) {
    StockPage.COURSES -> "🛒  Courses"
    StockPage.INVENTAIRE -> "📋  Inventaire"
    StockPage.LISTE -> "📝  Liste de courses"
    StockPage.MOUVEMENTS -> "🕓  Mouvements de stock"
    StockPage.REFERENCES -> "🏷️  Références magasin"
    StockPage.PRIX -> "💶  Prix de vente"
    StockPage.NEW_PRODUCT -> "Nouveau produit"
    else -> {
        val name = products.firstOrNull { it.id == page.substringAfter(':').toLongOrNull() }?.name ?: "Produit"
        if (page.startsWith("prix:")) "💶  Prix : $name" else name
    }
}

/** Jours de stock restants au rythme des 30 derniers jours, ou null si inconnu. */
private fun daysLeft(p: Product, consumed30: Int): Int? {
    val s = p.stock ?: return null
    if (consumed30 <= 0) return null
    return s.coerceAtLeast(0) * 30 / consumed30
}

/** « Produits et stock » : page d'accueil (cases produits) ou une sous-page plein écran. */
@Composable
fun ProductsStockTab(vm: AppViewModel, page: String?, onOpen: (String?) -> Unit) {
    when {
        page == null -> StockHome(vm, onOpen)
        page == StockPage.COURSES -> CoursesScreen(vm) { onOpen(null) }
        page == StockPage.INVENTAIRE -> InventoryPage(vm) { onOpen(null) }
        page == StockPage.LISTE -> ShoppingListPage(vm)
        page == StockPage.MOUVEMENTS -> MovesPage(vm)
        page == StockPage.REFERENCES -> ReferencesPage(vm)
        page == StockPage.PRIX -> PricesPage(vm) { onOpen(StockPage.price(it)) }
        page.startsWith("prix:") -> PriceDetailPage(vm, page.removePrefix("prix:").toLong())
        else -> ProductPage(vm, page.removePrefix("produit:").toLongOrNull()) { onOpen(null) }
    }
}

@Composable
private fun StockHome(vm: AppViewModel, onOpen: (String?) -> Unit) {
    val products by vm.allProducts.collectAsState()
    val version by vm.version.collectAsState()
    var consumed by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
    LaunchedEffect(version) { consumed = vm.read { consumedSince(System.currentTimeMillis() - 30L * 86_400_000) } }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(230.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onOpen(StockPage.COURSES) }) { Text("🛒  Courses") }
                FilledTonalButton(onClick = { onOpen(StockPage.INVENTAIRE) }) { Text("📋  Inventaire") }
                FilledTonalButton(onClick = { onOpen(StockPage.LISTE) }) {
                    val n = products.count { it.active && it.low }
                    Text("📝  Liste de courses" + if (n > 0) " ($n)" else "")
                }
                FilledTonalButton(onClick = { onOpen(StockPage.MOUVEMENTS) }) { Text("🕓  Mouvements") }
                FilledTonalButton(onClick = { onOpen(StockPage.REFERENCES) }) { Text("🏷️  Références") }
                FilledTonalButton(onClick = { onOpen(StockPage.PRIX) }) { Text("💶  Prix") }
                OutlinedButton(onClick = { onOpen(StockPage.NEW_PRODUCT) }) { Text("+ Nouveau produit") }
            }
        }
        items(products, key = { it.id }) { p -> StockTile(p, daysLeft(p, consumed[p.id] ?: 0)) { onOpen(StockPage.product(p.id)) } }
    }
}

/** Case d'un produit : jauge verte / orange / rouge et estimation du nombre de jours restants. */
@Composable
private fun StockTile(p: Product, days: Int?, onClick: () -> Unit) {
    val stock = p.stock
    val color = when { stock == null -> MaterialTheme.colorScheme.outline; p.soldOut -> MaterialTheme.colorScheme.error; p.low -> Orange; else -> Green }
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth().height(140.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProductIcon(p, 40.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        formatMoney(p.price) + if (p.active) "" else " · masqué",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (stock == null) {
                Text("Stock non suivi", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                // shortcut: jauge pleine à 3 × le seuil d'alerte (pas de stock « max » enregistré), à remplacer par une capacité si besoin.
                val full = (p.lowStock * 3).coerceAtLeast(1)
                LinearProgressIndicator(
                    progress = { (stock.coerceAtLeast(0).toFloat() / full).coerceAtMost(1f) },
                    color = color, trackColor = color.copy(alpha = 0.2f),
                    modifier = Modifier.fillMaxWidth().height(10.dp),
                )
                Text(
                    if (p.soldOut) "Épuisé" else "$stock en stock" + (days?.let { " · ~$it j restants" } ?: ""),
                    color = color, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun QtyField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { s -> onChange(s.filter(Char::isDigit).take(5)) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

/** Page plein écran : contenu centré (largeur lisible) qui défile, et une barre d'actions en bas. */
@Composable
private fun FullPage(bottom: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
        if (bottom != null) Surface(tonalElevation = 3.dp) {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), contentAlignment = Alignment.CenterEnd) { bottom() }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** Fiche produit plein écran : Vente, Stock, Références magasin, journal des prix. */
@Composable
private fun ProductPage(vm: AppViewModel, productId: Long?, onDone: () -> Unit) {
    val all by vm.allProducts.collectAsState()
    val version by vm.version.collectAsState()
    val scope = rememberCoroutineScope()
    val product = productId?.let { id -> all.firstOrNull { it.id == id } }
    var name by remember(product?.id) { mutableStateOf(product?.name ?: "") }
    var price by remember(product?.id) { mutableStateOf(product?.let { plainMoney(it.price) } ?: "") }
    var emoji by remember(product?.id) { mutableStateOf(product?.emoji ?: "") }
    var image by remember(product?.id) { mutableStateOf(product?.image) }
    var active by remember(product?.id) { mutableStateOf(product?.active ?: true) }
    var track by remember(product?.id) { mutableStateOf(product?.stock != null) }
    var qty by remember(product?.id) { mutableStateOf((product?.stock ?: 0).coerceAtLeast(0).toString()) }
    var low by remember(product?.id) { mutableStateOf((product?.lowStock ?: 3).toString()) }
    var add by remember { mutableStateOf("") }
    var buyPrice by remember(product?.id) { mutableStateOf("") }
    var lots by remember { mutableStateOf<List<StockLot>>(emptyList()) }
    var refs by remember { mutableStateOf<List<ProductRef>>(emptyList()) }
    var editingRef by remember { mutableStateOf<ProductRef?>(null) }
    var deletingRef by remember { mutableStateOf<ProductRef?>(null) }
    var deleteBlocker by remember { mutableStateOf<String?>("vérification…") }
    var confirmDelete by remember { mutableStateOf(false) }
    val cents = parseMoney(price)
    val buyCents = if (buyPrice.isBlank()) null else parseMoney(buyPrice)
    val valid = name.isNotBlank() && cents != null && cents > 0 && (!track || (qty.toIntOrNull() != null && low.toIntOrNull() != null)) &&
        (buyPrice.isBlank() || buyCents != null)

    LaunchedEffect(product?.id, version) {
        if (product != null) {
            lots = vm.read { lots(product.id) }
            refs = vm.read { productRefs(product.id) }
            deleteBlocker = vm.read { productDeleteBlocker(product.id) }
        }
    }

    FullPage(bottom = {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onDone) { Text("Annuler") }
            Button(enabled = valid, onClick = {
                scope.launch {
                    vm.write {
                        val id = saveProduct(product?.id, name.trim(), cents!!, emoji.trim(), active, image)
                        setStock(id, if (track) qty.toInt() else null, low.toIntOrNull() ?: 3, buyCents)
                        val a = add.toIntOrNull() ?: 0
                        if (track && a > 0) restock(id, a, buyCents)
                    }
                    onDone()
                }
            }) { Text("Enregistrer") }
        }
    }) {
        SectionCard("Vente") {
            ImagePicker(image, { image = it }, round = false, placeholder = emoji.ifBlank { "📷" })
            OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            MoneyField(price, { price = it }, "Prix de vente")
            if (product != null) Text("Chaque changement est daté : historique dans l'onglet « Prix ».", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(emoji, { emoji = it.take(4) }, label = { Text(if (image == null) "Icône (emoji)" else "Icône si pas de photo") }, singleLine = true)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(productEmojis) { e -> TextButton(onClick = { emoji = e }, contentPadding = PaddingValues(4.dp)) { Text(e, fontSize = 24.sp) } }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Masquer sur la tablette", Modifier.weight(1f))
                Switch(checked = !active, onCheckedChange = { active = !it })
            }
            if (product != null) {
                val i = all.indexOfFirst { it.id == product.id }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ordre d'affichage", Modifier.weight(1f))
                    listOf(-1 to Icons.Default.KeyboardArrowUp, 1 to Icons.Default.KeyboardArrowDown).forEach { (d, icon) ->
                        IconButton(enabled = i + d in all.indices, onClick = {
                            val ids = all.map { it.id }.toMutableList().also { java.util.Collections.swap(it, i, i + d) }
                            scope.launch { vm.write { setProductOrder(ids) } }
                        }) { Icon(icon, contentDescription = if (d < 0) "Monter" else "Descendre") }
                    }
                }
            }
        }

        SectionCard("Stock") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Suivre le stock", Modifier.weight(1f))
                Switch(checked = track, onCheckedChange = { track = it })
            }
            if (track) {
                QtyField(qty, { qty = it }, "Quantité en stock")
                QtyField(low, { low = it }, "Seuil « à racheter »")
                QtyField(add, { add = it }, "Réappro manuel : quantité ajoutée")
                MoneyField(buyPrice, { buyPrice = it }, "Prix d'achat unitaire (facultatif)")
                Text(
                    "Pour le stock de départ, une quantité ajoutée ou le réappro manuel. Vide = dernier prix d'achat connu.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (lots.isNotEmpty()) {
                Text("Lots en stock (le plus ancien est vendu en premier)", style = MaterialTheme.typography.titleSmall)
                lots.forEach { l ->
                    Text(
                        "${l.qtyLeft} × ${l.unitCost?.let { formatMoney(it) } ?: "prix d'achat inconnu"} · ${l.source} · ${formatDate(l.ts).substringBefore(' ')}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        SectionCard("Références magasin") {
            if (product == null) {
                Text("Enregistrez d'abord le produit, puis ajoutez ses références ici ou dans « Références ».", style = MaterialTheme.typography.bodySmall)
            } else {
                if (refs.isEmpty()) Text("Aucune référence.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                refs.forEach { r -> RefRow(r, null, onClick = { editingRef = r }, onDelete = { deletingRef = r }) }
                TextButton(onClick = { editingRef = ProductRef(0, product.id, null, "", 0) }) { Text("+ Ajouter une référence") }
            }
        }

        if (product != null) SectionCard("Supprimer le produit") {
            val blocker = deleteBlocker
            if (blocker == null) {
                Text("Ce produit n'a eu aucune opération : vous pouvez le supprimer s'il a été créé par erreur.", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Default.Delete, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Supprimer le produit")
                }
            } else {
                Text(
                    "Impossible de le supprimer : $blocker. Pour qu'il n'apparaisse plus, utilisez « Masquer sur la tablette » : son historique est conservé.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (confirmDelete && product != null) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Supprimer « ${product.name} » ?") },
        text = { Text("Le produit et ses références magasin seront supprimés définitivement.") },
        confirmButton = {
            Button(
                onClick = { confirmDelete = false; scope.launch { vm.write { deleteProduct(product.id) }; onDone() } },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            ) { Text("Supprimer") }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
    )

    editingRef?.let { r ->
        RefDialog(r, all, onDismiss = { editingRef = null }) { saved -> scope.launch { vm.write { saveRef(saved) }; editingRef = null } }
    }
    deletingRef?.let { r -> DeleteRefDialog(r, onDismiss = { deletingRef = null }) { scope.launch { vm.write { deleteRef(r.id) }; deletingRef = null } } }
}

/** Onglet « Prix » : chaque produit avec son prix de vente actuel ; toucher un produit ouvre son historique. */
@Composable
private fun PricesPage(vm: AppViewModel, onOpen: (Long) -> Unit) {
    val all by vm.allProducts.collectAsState()
    val version by vm.version.collectAsState()
    var last by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
    LaunchedEffect(version) { last = vm.read { lastPriceChanges() } }
    FullPage {
        Text("Touchez un produit pour voir l'historique de son prix de vente et le modifier.", style = MaterialTheme.typography.bodyMedium)
        all.forEach { p ->
            Card(onClick = { onOpen(p.id) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProductIcon(p, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name + if (p.active) "" else " (masqué)", style = MaterialTheme.typography.titleMedium)
                        last[p.id]?.let { Text("Dernier changement le ${formatDate(it)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    Text(formatMoney(p.price), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Prix d'un produit : prix actuel, coût moyen et marge par unité, changement de prix, historique daté. */
@Composable
private fun PriceDetailPage(vm: AppViewModel, productId: Long) {
    val all by vm.allProducts.collectAsState()
    val version by vm.version.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = all.firstOrNull { it.id == productId } ?: return
    var history by remember { mutableStateOf<List<PriceChange>>(emptyList()) }
    var nextLot by remember { mutableStateOf<StockLot?>(null) }
    var newPrice by remember(p.price) { mutableStateOf(plainMoney(p.price)) }
    LaunchedEffect(productId, version) {
        history = vm.read { priceHistory(productId) }
        nextLot = vm.read { lots(productId).firstOrNull() }
    }
    val cents = parseMoney(newPrice)

    FullPage {
        SectionCard("Prix de vente actuel") {
            Text(formatMoney(p.price), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            nextLot?.unitCost?.let { c ->
                Text("Prix d'achat de la prochaine unité vendue : ${formatMoney(c)} · marge sur cette unité : ${formatMoney(p.price - c)}")
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MoneyField(newPrice, { newPrice = it }, "Nouveau prix de vente", Modifier.weight(1f))
                Button(enabled = cents != null && cents > 0 && cents != p.price, onClick = {
                    scope.launch {
                        vm.write { saveProduct(p.id, p.name, cents!!, p.emoji, p.active, p.image) }
                        android.widget.Toast.makeText(ctx, "Prix changé", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Changer le prix") }
            }
            Text(
                "Les achats déjà faits gardent le prix payé ce jour-là : les marges passées ne changent pas.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        SectionCard("Historique des changements") {
            if (history.isEmpty()) Text("Aucun changement enregistré.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            history.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(formatDate(c.ts), Modifier.weight(1f))
                    Text(
                        c.oldPrice?.let { "${formatMoney(it)}  →  ${formatMoney(c.newPrice)}" } ?: "Créé à ${formatMoney(c.newPrice)}",
                        fontWeight = FontWeight.Bold,
                    )
                }
                HorizontalDivider()
            }
        }
    }
}

/** Une référence : nom, produit (si [productName]), dernier prix, code-barres. */
@Composable
private fun RefRow(r: ProductRef, productName: String?, onClick: () -> Unit, onDelete: () -> Unit) {
    ListItem(
        headlineContent = { Text(r.name) },
        supportingContent = {
            Text(
                listOfNotNull(productName, "dernier prix ${formatMoney(r.cost)}", r.barcode ?: "sans code-barres", if (r.buyCount > 0) "acheté ${r.buyCount} fois" else null)
                    .joinToString(" · "),
            )
        },
        trailingContent = { IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "Supprimer la référence") } },
        modifier = Modifier.clickable(onClickLabel = "Modifier", onClick = onClick),
    )
}

@Composable
private fun DeleteRefDialog(r: ProductRef, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Supprimer « ${r.name} » ?") },
        text = { Text("Le stock et l'historique ne changent pas. Son code-barres et les libellés de ticket associés seront oubliés.") },
        confirmButton = {
            Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Supprimer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/** Toutes les références magasin, rangées par produit : ajouter, modifier (y compris le produit), supprimer. */
@Composable
private fun ReferencesPage(vm: AppViewModel) {
    val all by vm.allProducts.collectAsState()
    val version by vm.version.collectAsState()
    val scope = rememberCoroutineScope()
    var refs by remember { mutableStateOf<List<ProductRef>>(emptyList()) }
    var editing by remember { mutableStateOf<ProductRef?>(null) }
    var deleting by remember { mutableStateOf<ProductRef?>(null) }
    LaunchedEffect(version) { refs = vm.read { allRefs() } }
    val byProduct = refs.groupBy { it.productId }

    FullPage {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Les articles achetés en magasin, chacun relié au produit vendu sur la caisse. Le code-barres est facultatif.",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            Button(onClick = { editing = ProductRef(0, 0, null, "", 0) }) { Text("+ Nouvelle référence") }
        }
        if (refs.isEmpty()) Text("Aucune référence pour l'instant.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        all.filter { it.id in byProduct }.forEach { p ->
            SectionCard(p.name) {
                byProduct[p.id].orEmpty().sortedBy { it.name.lowercase() }.forEach { r ->
                    RefRow(r, null, onClick = { editing = r }, onDelete = { deleting = r })
                }
            }
        }
    }

    editing?.let { r -> RefDialog(r, all, onDismiss = { editing = null }) { saved -> scope.launch { vm.write { saveRef(saved) }; editing = null } } }
    deleting?.let { r -> DeleteRefDialog(r, onDismiss = { deleting = null }) { scope.launch { vm.write { deleteRef(r.id) }; deleting = null } } }
}

/** Inventaire plein écran : quantité comptée pour chaque produit suivi, puis contrôle du frigo. */
@Composable
private fun InventoryPage(vm: AppViewModel, onDone: () -> Unit) {
    val all by vm.allProducts.collectAsState()
    val scope = rememberCoroutineScope()
    val tracked = remember(all) { all.filter { it.stock != null } }
    val counts = remember { mutableStateMapOf<Long, String>() }
    var result by remember { mutableStateOf<List<StockMove>?>(null) }
    var tolerance by remember { mutableLongStateOf(200L) }
    LaunchedEffect(Unit) { tolerance = vm.read { this.tolerance } } // this. : le réglage enregistré, pas la variable locale
    LaunchedEffect(tracked) { tracked.forEach { if (it.id !in counts) counts[it.id] = it.stock!!.coerceAtLeast(0).toString() } }

    val r = result
    if (r != null) {
        val byName = all.associateBy { it.name }
        val value = r.sumOf { m -> m.delta * (byName[m.productName]?.price ?: 0L) }
        val ok = kotlin.math.abs(value) < tolerance
        FullPage(bottom = { Button(onClick = onDone) { Text("Terminer") } }) {
            SectionCard("Contrôle du frigo") {
                if (r.isEmpty()) Text("Le stock compté correspond au stock théorique.")
                r.forEach { m ->
                    Text(
                        "${m.productName} : ${if (m.delta > 0) "+" else ""}${m.delta} (${formatMoney(m.delta * (byName[m.productName]?.price ?: 0L))})",
                        color = if (m.delta < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
                HorizontalDivider()
                Text("Écart total : ${formatMoney(value)}", fontWeight = FontWeight.Bold)
                Text(
                    if (ok) "OK (écart inférieur à la tolérance de ${formatMoney(tolerance)})"
                    else "À vérifier : écart supérieur à la tolérance de ${formatMoney(tolerance)}",
                    color = if (ok) Green else MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold,
                )
            }
        }
        return
    }

    FullPage(bottom = {
        Button(enabled = tracked.isNotEmpty() && tracked.all { counts[it.id]?.toIntOrNull() != null }, onClick = {
            val map = tracked.associate { it.id to counts[it.id]!!.toInt() }
            scope.launch { result = vm.write { inventory(map) } }
        }) { Text("Valider l'inventaire") }
    }) {
        if (tracked.isEmpty()) Text("Aucun produit n'a de stock suivi.")
        else Text("Saisissez la quantité comptée pour chaque produit. Le stock théorique est pré-rempli.", style = MaterialTheme.typography.bodyMedium)
        tracked.forEach { p ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProductIcon(p, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.titleMedium)
                        Text("Théorique : ${p.stock}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    QtyField(counts[p.id] ?: "", { counts[p.id] = it }, "Compté", Modifier.width(120.dp))
                }
            }
        }
    }
}

/** Produits sous le seuil « à racheter », à envoyer par le partage Android. */
@Composable
private fun ShoppingListPage(vm: AppViewModel) {
    val all by vm.allProducts.collectAsState()
    val ctx = LocalContext.current
    val toBuy = all.filter { it.active && it.low }
    val share: @Composable () -> Unit = {
        Button(onClick = {
            val text = "Liste de courses :\n" + toBuy.joinToString("\n") { "- ${it.name} (reste ${it.stock})" }
            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }, "Envoyer la liste"))
        }) {
            Icon(Icons.Default.Share, null)
            Spacer(Modifier.width(8.dp))
            Text("Envoyer la liste")
        }
    }
    FullPage(bottom = share.takeIf { toBuy.isNotEmpty() }) {
        if (toBuy.isEmpty()) Text("✅ Aucun produit sous le seuil « à racheter ».")
        toBuy.forEach { p ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ProductIcon(p, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(p.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(
                        if (p.soldOut) "Épuisé" else "Reste ${p.stock} (seuil ${p.lowStock})",
                        color = if (p.soldOut) MaterialTheme.colorScheme.error else Orange, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun MovesPage(vm: AppViewModel) {
    val version by vm.version.collectAsState()
    var moves by remember { mutableStateOf<List<StockMove>>(emptyList()) }
    LaunchedEffect(version) { moves = vm.read { stockMoves(500) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (moves.isEmpty()) item { Text("Aucun mouvement.", Modifier.padding(16.dp)) }
        items(moves, key = { it.id }) { m ->
            ListItem(
                headlineContent = { Text(m.productName) },
                supportingContent = { Text("${formatDate(m.ts)} · ${m.reason}") },
                trailingContent = {
                    Text(
                        (if (m.delta > 0) "+" else "") + m.delta, fontWeight = FontWeight.Bold,
                        color = if (m.delta >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    )
                },
            )
            HorizontalDivider()
        }
    }
}

/** Création / modification d'une référence magasin : nom, produit vendu, dernier prix d'achat, code-barres (facultatif). */
@Composable
fun RefDialog(ref: ProductRef, products: List<Product>, onDismiss: () -> Unit, onSave: (ProductRef) -> Unit) {
    var barcode by remember { mutableStateOf(ref.barcode ?: "") }
    var name by remember { mutableStateOf(ref.name) }
    var cost by remember { mutableStateOf(if (ref.cost > 0) plainMoney(ref.cost) else "") }
    var productId by remember { mutableStateOf(ref.productId) }
    var menu by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    val startScan = rememberCameraAction { scanning = true }
    val cents = if (cost.isBlank()) 0L else parseMoney(cost)
    val valid = name.isNotBlank() && cents != null && cents >= 0 && productId != 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (ref.id == 0L) "Nouvelle référence" else "Modifier la référence") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Nom (ex. Nature Valley miel)") }, singleLine = true)
                Box {
                    OutlinedButton(onClick = { menu = true }) {
                        Text("Produit vendu : " + (products.firstOrNull { it.id == productId }?.name ?: "à choisir"))
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        products.forEach { p -> DropdownMenuItem(text = { Text(p.name) }, onClick = { productId = p.id; menu = false }) }
                    }
                }
                MoneyField(cost, { cost = it }, "Dernier prix d'achat (unité)")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        barcode, { barcode = it.filter(Char::isLetterOrDigit).take(40) },
                        label = { Text("Code-barres (facultatif)") }, singleLine = true, modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = startScan) { Text("Scanner") }
                }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = {
                onSave(ref.copy(productId = productId, barcode = barcode.ifBlank { null }, name = name.trim(), cost = cents!!))
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
    if (scanning) BarcodeScannerDialog(onCode = { barcode = it; scanning = false }, onDismiss = { scanning = false })
}
