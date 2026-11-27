@file:OptIn(ExperimentalMaterial3Api::class)

package fr.caisse.cafe.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import fr.caisse.cafe.AppViewModel
import fr.caisse.cafe.data.ADMIN_PIN_LENGTH
import fr.caisse.cafe.data.Client
import fr.caisse.cafe.data.PIN_LENGTH
import fr.caisse.cafe.data.Product
import fr.caisse.cafe.data.Stats
import fr.caisse.cafe.data.Txn
import fr.caisse.cafe.data.formatDate
import fr.caisse.cafe.data.formatMoney
import fr.caisse.cafe.data.formatSigned
import fr.caisse.cafe.data.parseMoney
import fr.caisse.cafe.data.plainMoney
import fr.caisse.cafe.data.txnLabel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar

@Composable
fun AdminScreen(vm: AppViewModel, onExit: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val tabs = listOf("Comptes", "Produits", "Stocks", "Badges", "Historique", "Bilan", "Apparence", "Réglages")

    // Sécurité : on quitte l'administration après 5 min sans toucher l'écran.
    LaunchedEffect(lastTouch) {
        delay(5 * 60_000L)
        onExit()
    }

    Scaffold(
        modifier = Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial)
                    lastTouch = System.currentTimeMillis()
                }
            }
        },
        topBar = {
            TopAppBar(
                title = { Text("Administration") },
                navigationIcon = {
                    IconButton(onClick = onExit) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Retour à la caisse")
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> ClientsTab(vm)
                1 -> ProductsTab(vm)
                2 -> StocksTab(vm)
                3 -> BadgesTab(vm)
                4 -> HistoryTab(vm)
                5 -> StatsTab(vm)
                6 -> AppearanceTab(vm)
                else -> SettingsTab(vm)
            }
        }
    }
}

// =====================================================================
// Comptes
// =====================================================================

@Composable
private fun ClientsTab(vm: AppViewModel) {
    val clients by vm.clients.collectAsState()
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Client?>(null) }
    var recharging by remember { mutableStateOf<Client?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 96.dp)) {
            item {
                Text(
                    "${clients.size} compte(s) · total des soldes : ${formatMoney(clients.sumOf { it.balance })}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(clients, key = { it.id }) { c ->
                ListItem(
                    leadingContent = { Avatar(c.name, c.image, 40.dp) },
                    headlineContent = { Text(c.name) },
                    supportingContent = {
                        Text(formatMoney(c.balance), color = balanceColor(c.balance), fontWeight = FontWeight.Bold)
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton(onClick = { recharging = c }) { Text("Recharger") }
                            IconButton(onClick = { editing = c }) { Icon(Icons.Default.Edit, contentDescription = "Modifier") }
                        }
                    },
                )
                HorizontalDivider()
            }
        }
        ExtendedFloatingActionButton(
            onClick = { creating = true },
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Nouveau compte") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (creating) {
        ClientDialog(
            client = null,
            onDismiss = { creating = false },
            onSave = { name, pin, initial, image ->
                scope.launch { vm.write { addClient(name, pin!!, initial, image) }; creating = false }
            },
            onDelete = null,
        )
    }
    editing?.let { c ->
        ClientDialog(
            client = c,
            onDismiss = { editing = null },
            onSave = { name, pin, _, image ->
                scope.launch { vm.write { updateClient(c.id, name, pin, image) }; editing = null }
            },
            onDelete = { scope.launch { vm.write { deactivateClient(c.id) }; editing = null } },
        )
    }
    recharging?.let { c ->
        RechargeDialog(
            client = c,
            onDismiss = { recharging = null },
            onSave = { amount, method, note ->
                scope.launch { vm.write { addMoney(c.id, amount, method, note) }; recharging = null }
            },
        )
    }
}

@Composable
private fun ClientDialog(
    client: Client?,
    onDismiss: () -> Unit,
    onSave: (name: String, pin: String?, initial: Long, image: String?) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val isNew = client == null
    var name by remember { mutableStateOf(client?.name ?: "") }
    var pin by remember { mutableStateOf("") }
    var initial by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf(client?.image) }

    val pinOk = if (isNew) pin.length == PIN_LENGTH else pin.isEmpty() || pin.length == PIN_LENGTH
    val initialCents = if (initial.isBlank()) 0L else parseMoney(initial)
    val valid = name.isNotBlank() && pinOk && initialCents != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "Nouveau compte" else "Modifier le compte") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ImagePicker(image, { image = it }, round = true, placeholder = "👤")
                OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true)
                PinField(
                    pin, { pin = it },
                    label = if (isNew) "Code personnel ($PIN_LENGTH chiffres)" else "Nouveau code (vide = inchangé)",
                )
                if (isNew) MoneyField(initial, { initial = it }, "Solde de départ (facultatif)")
                if (onDelete != null) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.Delete, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Supprimer le compte")
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = { onSave(name.trim(), pin.ifEmpty { null }, initialCents ?: 0L, image) }) {
                Text("Enregistrer")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )

    if (confirmDelete && client != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer ${client.name} ?") },
            text = {
                Text(
                    "Le compte disparaîtra de la tablette. Son historique est conservé." +
                        if (client.balance != 0L) "\n\nAttention : il reste ${formatMoney(client.balance)} sur ce compte " +
                            "(à rembourser ou à récupérer)." else ""
                )
            },
            confirmButton = {
                Button(
                    onClick = { confirmDelete = false; onDelete() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Supprimer") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun RechargeDialog(client: Client, onDismiss: () -> Unit, onSave: (Long, String, String?) -> Unit) {
    val methods = listOf("Espèces", "Virement", "Correction")
    var amount by remember { mutableStateOf("") }
    var method by remember { mutableStateOf(methods[0]) }
    var note by remember { mutableStateOf("") }
    // Correction : on choisit « Retirer » ou « Ajouter », pas besoin de taper le signe moins.
    var remove by remember { mutableStateOf(true) }
    val isCorrection = method == "Correction"
    val raw = parseMoney(amount)?.let { kotlin.math.abs(it) }
    val cents = raw?.let { if (isCorrection && remove) -it else it }
    val valid = raw != null && raw > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(client.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Solde actuel : ${formatMoney(client.balance)}", color = balanceColor(client.balance))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    methods.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = method == m,
                            onClick = { method = m },
                            shape = SegmentedButtonDefaults.itemShape(i, methods.size),
                        ) { Text(m, maxLines = 1) }
                    }
                }
                if (!isCorrection) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 10, 20, 50).forEach { e ->
                            AssistChip(onClick = { amount = "$e" }, label = { Text("$e €") })
                        }
                    }
                }
                if (isCorrection) {
                    val sens = listOf("Retirer", "Ajouter")
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        sens.forEachIndexed { i, label ->
                            SegmentedButton(
                                selected = remove == (i == 0),
                                onClick = { remove = i == 0 },
                                shape = SegmentedButtonDefaults.itemShape(i, sens.size),
                            ) { Text(if (i == 0) "− $label" else "+ $label") }
                        }
                    }
                }
                MoneyField(
                    amount, { amount = it.replace("-", "") },
                    when {
                        !isCorrection -> "Montant reçu"
                        remove -> "Montant à retirer"
                        else -> "Montant à ajouter"
                    },
                )
                OutlinedTextField(note, { note = it }, label = { Text("Note (facultatif)") }, singleLine = true)
                if (cents != null) {
                    Text(
                        "Nouveau solde : ${formatMoney(client.balance + cents)}",
                        fontWeight = FontWeight.Bold, color = balanceColor(client.balance + cents),
                    )
                }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = { onSave(cents!!, method, note.trim().ifEmpty { null }) }) {
                Text(if (isCorrection) "Corriger" else "Créditer")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

// =====================================================================
// Produits
// =====================================================================

@Composable
private fun ProductsTab(vm: AppViewModel) {
    val products by vm.allProducts.collectAsState()
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<Product?>(null) }
    var creating by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 96.dp)) {
            items(products, key = { it.id }) { p ->
                ListItem(
                    leadingContent = {
                        val img = rememberImage(p.image)
                        if (img != null) {
                            Image(
                                img, null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                            )
                        } else {
                            Text(p.emoji.ifBlank { "🛒" }, fontSize = 30.sp)
                        }
                    },
                    headlineContent = {
                        Text(p.name, textDecoration = if (p.active) null else TextDecoration.LineThrough)
                    },
                    supportingContent = {
                        Text(formatMoney(p.price) + if (p.active) "" else " · masqué sur la tablette")
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = p.active,
                                onCheckedChange = { on ->
                                    scope.launch { vm.write { saveProduct(p.id, p.name, p.price, p.emoji, on, p.image) } }
                                },
                            )
                            IconButton(onClick = { editing = p }) { Icon(Icons.Default.Edit, contentDescription = "Modifier") }
                        }
                    },
                )
                HorizontalDivider()
            }
        }
        ExtendedFloatingActionButton(
            onClick = { creating = true },
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Nouveau produit") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (creating) {
        ProductDialog(null, onDismiss = { creating = false }) { name, price, emoji, image ->
            scope.launch { vm.write { saveProduct(null, name, price, emoji, true, image) }; creating = false }
        }
    }
    editing?.let { p ->
        ProductDialog(p, onDismiss = { editing = null }) { name, price, emoji, image ->
            scope.launch { vm.write { saveProduct(p.id, name, price, emoji, p.active, image) }; editing = null }
        }
    }
}

@Composable
private fun ProductDialog(product: Product?, onDismiss: () -> Unit, onSave: (String, Long, String, String?) -> Unit) {
    var name by remember { mutableStateOf(product?.name ?: "") }
    var price by remember { mutableStateOf(product?.let { plainMoney(it.price) } ?: "") }
    var emoji by remember { mutableStateOf(product?.emoji ?: "") }
    var image by remember { mutableStateOf(product?.image) }
    val cents = parseMoney(price)
    val valid = name.isNotBlank() && cents != null && cents > 0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (product == null) "Nouveau produit" else "Modifier le produit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ImagePicker(image, { image = it }, round = false, placeholder = emoji.ifBlank { "📷" })
                OutlinedTextField(name, { name = it }, label = { Text("Nom") }, singleLine = true)
                MoneyField(price, { price = it }, "Prix")
                OutlinedTextField(emoji, { emoji = it.take(4) }, label = { Text(if (image == null) "Icône (emoji)" else "Icône si pas de photo") }, singleLine = true)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(listOf("☕", "🍵", "🍫", "🥤", "🧃", "💧", "🍪", "🍬", "🥐", "🍎", "🍌", "🥨", "🍰", "🥪")) { e ->
                        TextButton(onClick = { emoji = e }, contentPadding = PaddingValues(4.dp)) { Text(e, fontSize = 24.sp) }
                    }
                }
            }
        },
        confirmButton = { Button(enabled = valid, onClick = { onSave(name.trim(), cents!!, emoji.trim(), image) }) { Text("Enregistrer") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

// =====================================================================
// Historique
// =====================================================================

@Composable
private fun HistoryTab(vm: AppViewModel) {
    val allClients by vm.allClients.collectAsState()
    val version by vm.version.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf<Client?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<Txn>>(emptyList()) }
    var toCancel by remember { mutableStateOf<Txn?>(null) }

    LaunchedEffect(filter, version) { rows = vm.read { history(filter?.id) } }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box {
                OutlinedButton(onClick = { menuOpen = true }) {
                    Text(filter?.name ?: "Tous les comptes")
                    Icon(Icons.Default.ArrowDropDown, null)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Tous les comptes") }, onClick = { filter = null; menuOpen = false })
                    allClients.forEach { c ->
                        DropdownMenuItem(
                            text = { Text(c.name + if (c.active) "" else " (supprimé)") },
                            onClick = { filter = c; menuOpen = false },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = {
                scope.launch {
                    val f = vm.read { exportCsv(File(ctx.cacheDir, "exports")) }
                    shareFile(ctx, f)
                }
            }) {
                Icon(Icons.Default.Share, null)
                Spacer(Modifier.width(8.dp))
                Text("Exporter")
            }
        }
        if (rows.isEmpty()) {
            Text("Aucune opération.", Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(rows, key = { it.id }) { t ->
                TxnRow(t, onCancel = if (t.cancelled) null else ({ toCancel = t }))
                HorizontalDivider()
            }
        }
    }

    toCancel?.let { t ->
        AlertDialog(
            onDismissRequest = { toCancel = null },
            title = { Text("Annuler cette opération ?") },
            text = {
                Text(
                    "${t.clientName} — ${txnLabel(t)} (${formatSigned(t.amount)}).\n\n" +
                        "Le solde sera corrigé de ${formatSigned(-t.amount)}."
                )
            },
            confirmButton = {
                Button(onClick = { scope.launch { vm.write { cancel(t.id) }; toCancel = null } }) {
                    Text("Annuler l'opération")
                }
            },
            dismissButton = { TextButton(onClick = { toCancel = null }) { Text("Garder") } },
        )
    }
}

@Composable
private fun TxnRow(t: Txn, onCancel: (() -> Unit)?) {
    val deco = if (t.cancelled) TextDecoration.LineThrough else null
    ListItem(
        headlineContent = { Text(txnLabel(t), textDecoration = deco) },
        supportingContent = {
            Text(
                listOfNotNull(formatDate(t.ts), t.clientName, t.note, if (t.cancelled) "annulée" else null)
                    .joinToString(" · ")
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatSigned(t.amount),
                    color = if (t.amount >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    textDecoration = deco,
                )
                if (onCancel != null) {
                    IconButton(onClick = onCancel) { Icon(Icons.Default.Close, contentDescription = "Annuler l'opération") }
                }
            }
        },
    )
}

private fun shareFile(ctx: Context, f: File) {
    try {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Historique caisse café")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Exporter l'historique"))
    } catch (e: Exception) {
        Toast.makeText(ctx, "Export impossible : ${e.message}", Toast.LENGTH_LONG).show()
    }
}

// =====================================================================
// Bilan (pour racheter les stocks)
// =====================================================================

@Composable
private fun StatsTab(vm: AppViewModel) {
    val version by vm.version.collectAsState()
    val periods = listOf("7 jours", "30 jours", "Ce mois-ci", "Depuis le début")
    var period by rememberSaveable { mutableIntStateOf(1) }
    var data by remember { mutableStateOf<Stats?>(null) }

    LaunchedEffect(period, version) {
        val from = when (period) {
            0 -> System.currentTimeMillis() - 7L * 86_400_000
            1 -> System.currentTimeMillis() - 30L * 86_400_000
            2 -> Calendar.getInstance().apply {
                set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            else -> 0L
        }
        data = vm.read { stats(from) }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(periods.size) { i ->
                    FilterChip(selected = period == i, onClick = { period = i }, label = { Text(periods[i]) })
                }
            }
        }
        val s = data ?: return@LazyColumn
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SummaryLine("Consommé sur la période", formatMoney(s.totalConso))
                    SummaryLine("Rechargé sur la période", formatMoney(s.totalRecharges))
                    SummaryLine("Total des soldes actuels", formatMoney(s.totalBalances))
                    Text(
                        "Le total des soldes, c'est l'argent que vous avez déjà reçu et qui n'a pas encore été consommé.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (s.negativeClients.isNotEmpty()) {
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Comptes à découvert", fontWeight = FontWeight.Bold)
                        }
                        s.negativeClients.forEach { Text("${it.name} : ${formatMoney(it.balance)}") }
                    }
                }
            }
        }
        item {
            Text(
                "Consommation par produit",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (s.products.isEmpty()) item { Text("Rien de consommé sur cette période.") }
        items(s.products, key = { it.name }) { p ->
            ListItem(
                headlineContent = { Text(p.name) },
                supportingContent = { Text("${p.qty} unité(s)") },
                trailingContent = { Text(formatMoney(p.total), fontWeight = FontWeight.Bold) },
            )
            HorizontalDivider()
        }
    }
}

@Composable
private fun SummaryLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f))
        Text(value, fontWeight = FontWeight.Bold)
    }
}

// =====================================================================
// Réglages
// =====================================================================

@Composable
private fun SettingsTab(vm: AppViewModel) {
    val limit by vm.overdraftLimit.collectAsState()
    val version by vm.version.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var allow by remember(limit) { mutableStateOf(limit > 0) }
    var limitText by remember(limit) { mutableStateOf(if (limit > 0) plainMoney(limit) else "5") }
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var defaultPin by remember { mutableStateOf(false) }
    LaunchedEffect(version) { defaultPin = vm.read { isDefaultAdminPin() } }

    val limitCents = parseMoney(limitText)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Solde négatif", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Tolérer un petit découvert")
                Text(
                    if (allow) "Un collègue peut descendre jusqu'au montant ci-dessous."
                    else "Impossible de consommer sans solde suffisant.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = allow, onCheckedChange = { allow = it })
        }
        if (allow) MoneyField(limitText, { limitText = it }, "Découvert maximum")
        Button(
            enabled = !allow || (limitCents != null && limitCents > 0),
            onClick = {
                scope.launch {
                    val v = if (allow) limitCents ?: 0L else 0L
                    vm.write { overdraftLimit = v }
                    Toast.makeText(ctx, "Réglage enregistré", Toast.LENGTH_SHORT).show()
                }
            },
        ) { Text("Enregistrer") }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))

        Text("Code administrateur", style = MaterialTheme.typography.titleMedium)
        if (defaultPin) {
            Text(
                "Le code est encore 000000 : changez-le pour que vos collègues ne puissent pas modifier leur solde.",
                color = MaterialTheme.colorScheme.error,
            )
        }
        PinField(p1, { p1 = it }, "Nouveau code ($ADMIN_PIN_LENGTH chiffres)", length = ADMIN_PIN_LENGTH)
        PinField(p2, { p2 = it }, "Confirmer le code", length = ADMIN_PIN_LENGTH)
        if (p2.length == ADMIN_PIN_LENGTH && p1 != p2) Text("Les deux codes sont différents.", color = MaterialTheme.colorScheme.error)
        Button(
            enabled = p1.length == ADMIN_PIN_LENGTH && p1 == p2,
            onClick = {
                scope.launch {
                    val pin = p1
                    vm.write { setAdminPin(pin) }
                    p1 = ""; p2 = ""
                    Toast.makeText(ctx, "Code administrateur modifié", Toast.LENGTH_SHORT).show()
                }
            },
        ) { Text("Changer le code") }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(
            "Astuce : activez l'épinglage d'application (Paramètres Android › Sécurité › Épinglage) " +
                "pour que la tablette reste bloquée sur la caisse.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
