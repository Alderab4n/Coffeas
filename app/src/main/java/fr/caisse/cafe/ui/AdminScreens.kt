@file:OptIn(ExperimentalMaterial3Api::class)

package fr.caisse.cafe.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import fr.caisse.cafe.data.Profit
import fr.caisse.cafe.data.LogEntry
import fr.caisse.cafe.data.PIN_FAILS_BEFORE_BLOCK
import androidx.compose.runtime.mutableStateListOf
import fr.caisse.cafe.data.ConsoPoint
import fr.caisse.cafe.data.Kind
import fr.caisse.cafe.data.exportPdf
import fr.caisse.cafe.data.exportListPdf
import fr.caisse.cafe.data.Cash
import fr.caisse.cafe.data.CashMove
import fr.caisse.cafe.data.NO_LIMIT
import fr.caisse.cafe.data.RECHARGE
import fr.caisse.cafe.data.CORRECTION
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.height
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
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

private enum class Section(val title: String, val emoji: String) {
    COMPTES("Comptes", "👥"), PRODUITS("Produits et stock", "📦"),
    HISTORIQUE("Historique", "🧾"), BILAN("Bilan", "📊"), BADGES("Badges", "🏅"), REGLAGES("Réglages", "⚙️"),
}

/** Début de période des filtres « 7 jours », « 30 jours », « Ce mois-ci », « Depuis le début ». */
private fun periodStart(i: Int): Long = when (i) {
    0 -> System.currentTimeMillis() - 7L * 86_400_000
    1 -> System.currentTimeMillis() - 30L * 86_400_000
    2 -> Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    else -> 0L
}

/** Le mois en cours et les 11 précédents : (« novembre 2026 », début, début du mois suivant). */
private fun lastMonths(): List<Triple<String, Long, Long>> {
    val fmt = SimpleDateFormat("MMMM yyyy", Locale.FRANCE)
    val cal = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    return (0 until 12).map {
        val start = cal.timeInMillis
        val label = fmt.format(cal.time)
        cal.add(Calendar.MONTH, 1)
        val end = cal.timeInMillis
        cal.add(Calendar.MONTH, -2)
        Triple(label, start, end)
    }
}

private fun todayStart(): Long = Calendar.getInstance().apply {
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

@Composable
fun AdminScreen(vm: AppViewModel, onExit: () -> Unit) {
    var section by rememberSaveable { mutableStateOf<Section?>(null) }
    // Sous-page plein écran de « Produits et stock » (courses, inventaire, fiche produit…), null = page d'accueil.
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    val products by vm.allProducts.collectAsState()
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val back: () -> Unit = { if (page != null) page = null else if (section != null) section = null else onExit() }
    BackHandler(enabled = section != null, onBack = back)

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
                title = {
                    val p = page
                    Text(if (p != null) stockPageTitle(p, products) else section?.let { "${it.emoji}  ${it.title}" } ?: "Administration")
                },
                navigationIcon = {
                    IconButton(onClick = back) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = when {
                                page != null -> "Retour à Produits et stock"
                                section != null -> "Retour à l'accueil admin"
                                else -> "Retour à la caisse"
                            },
                        )
                    }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            when (section) {
                null -> AdminHome(vm) { section = it; page = null }
                Section.COMPTES -> ClientsTab(vm)
                Section.PRODUITS -> ProductsStockTab(vm, page) { page = it }
                Section.BADGES -> BadgesTab(vm)
                Section.HISTORIQUE -> HistoryTab(vm)
                Section.BILAN -> BilanScreen(vm)
                Section.REGLAGES -> SettingsTab(vm)
            }
        }
    }
}

/** Accueil de l'admin : une grande case par section, avec un résumé de ce qui demande une action. */
@Composable
private fun AdminHome(vm: AppViewModel, onOpen: (Section) -> Unit) {
    val clients by vm.clients.collectAsState()
    val products by vm.allProducts.collectAsState()
    val badges by vm.badges.collectAsState()
    val version by vm.version.collectAsState()
    var todayOps by remember { mutableIntStateOf(0) }
    var cash by remember { mutableLongStateOf(0L) }
    var blockedCount by remember { mutableIntStateOf(0) }
    var cashAlert by remember { mutableStateOf(false) }
    LaunchedEffect(version) {
        todayOps = vm.read { history(null, 10_000, from = todayStart()).size }
        cash = vm.read { cashBalance() }
        cashAlert = vm.read { lastRecount()?.let { kotlin.math.abs(it.amount) >= tolerance } ?: false }
        blockedCount = vm.read { blockedClients().size }
    }
    val negative = clients.count { it.balance < 0 }
    val toBuy = products.count { it.active && it.low }

    fun summary(s: Section): Pair<String, Boolean> = when (s) {
        Section.COMPTES -> (if (blockedCount > 0) "$blockedCount bloqué(s) · " else "") + "${clients.size} compte(s)" +
            (if (negative > 0) " · $negative à découvert" else "") to (negative > 0 || blockedCount > 0)
        Section.PRODUITS -> (if (toBuy > 0) "$toBuy à racheter" else "${products.count { it.active }} en vente") to (toBuy > 0)
        Section.BADGES -> "${badges.size} badge(s)" to false
        Section.HISTORIQUE -> "$todayOps opération(s) aujourd'hui" to false
        Section.BILAN -> "Caisse ${formatMoney(cash)}" + (if (cashAlert) " · écart" else "") to cashAlert
        Section.REGLAGES -> "Apparence, découvert, codes" to false
    }

    // Les 6 cases remplissent tout l'écran : 2 lignes de 3 en paysage, 3 lignes de 2 en portrait.
    BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp)) {
        val perRow = if (maxWidth > maxHeight) 3 else 2
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Section.entries.chunked(perRow).forEach { row ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { s ->
                        val (text, alert) = summary(s)
                        AdminTile(s, text, alert, Modifier.weight(1f).fillMaxHeight()) { onOpen(s) }
                    }
                }
            }
        }
    }
}

/** Grande case de l'accueil admin : l'icône et les textes grandissent avec la taille de la case. */
@Composable
private fun AdminTile(s: Section, text: String, alert: Boolean, modifier: Modifier, onClick: () -> Unit) {
    ElevatedCard(
        onClick = onClick,
        colors = if (alert) CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
        else CardDefaults.elevatedCardColors(),
        modifier = modifier,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            val unit = minOf(maxHeight.value, maxWidth.value * 0.8f) // dp
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((unit * 0.04f).dp)) {
                Text(s.emoji, fontSize = (unit * 0.32f).sp)
                Text(s.title, fontSize = (unit * 0.11f).sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text, fontSize = (unit * 0.07f).sp, fontWeight = if (alert) FontWeight.Bold else null,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
}

/** Flèches pour changer l'ordre d'affichage d'une ligne. */
@Composable
private fun OrderArrows(index: Int, size: Int, onMove: (Int) -> Unit) {
    IconButton(onClick = { onMove(-1) }, enabled = index > 0) { Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Monter") }
    IconButton(onClick = { onMove(1) }, enabled = index < size - 1) { Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Descendre") }
}

private fun <T> List<T>.swapped(i: Int, d: Int): List<T> = toMutableList().also { java.util.Collections.swap(it, i, i + d) }

// =====================================================================
// Comptes
// =====================================================================

@Composable
private fun ClientsTab(vm: AppViewModel) {
    val clients by vm.clients.collectAsState()
    val allClients by vm.allClients.collectAsState()
    val inactive = allClients.filter { !it.active }
    val scope = rememberCoroutineScope()
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Client?>(null) }
    var recharging by remember { mutableStateOf<Client?>(null) }
    val version by vm.version.collectAsState()
    var blocked by remember { mutableStateOf<Set<Long>>(emptySet()) }
    LaunchedEffect(version) { blocked = vm.read { blockedClients() } }
    var showInactive by rememberSaveable { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 96.dp)) {
            item {
                Text(
                    "${clients.size} compte(s) · total des soldes : ${formatMoney(clients.sumOf { it.balance })}" +
                        if (blocked.isNotEmpty()) " · ${blocked.size} bloqué(s) après $PIN_FAILS_BEFORE_BLOCK codes faux" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            itemsIndexed(clients, key = { _, c -> c.id }) { i, c ->
                ListItem(
                    leadingContent = { Avatar(c.name, c.image, 40.dp) },
                    headlineContent = { Text(c.name) },
                    supportingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(formatMoney(c.balance), color = balanceColor(c.balance), fontWeight = FontWeight.Bold)
                            if (c.id in blocked) Text(
                                "  🔒 Bloqué ($PIN_FAILS_BEFORE_BLOCK codes faux)",
                                color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold,
                            )
                        }
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (c.id in blocked) Button(
                                onClick = { scope.launch { vm.write { unblockClient(c.id) } } },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            ) { Text("Débloquer") }
                            FilledTonalButton(onClick = { recharging = c }) { Text("Recharger") }
                            OrderArrows(i, clients.size) { d ->
                                val ids = clients.map { it.id }.swapped(i, d)
                                scope.launch { vm.write { setClientOrder(ids) } }
                            }
                        }
                    },
                    modifier = Modifier.clickable(onClickLabel = "Modifier") { editing = c },
                )
                HorizontalDivider()
            }
            if (inactive.isNotEmpty()) {
                item(key = "inactive-header") {
                    ListItem(
                        headlineContent = {
                            Text("Comptes désactivés (${inactive.size})", style = MaterialTheme.typography.titleMedium)
                        },
                        supportingContent = { Text("Masqués sur la tablette ; leur historique est conservé.") },
                        trailingContent = {
                            Icon(
                                if (showInactive) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = if (showInactive) "Replier" else "Déplier",
                            )
                        },
                        modifier = Modifier.padding(top = 16.dp).clickable { showInactive = !showInactive },
                    )
                    HorizontalDivider()
                }
                if (showInactive) {
                    items(inactive, key = { "off" + it.id }) { c ->
                        ListItem(
                            leadingContent = {
                                Box(Modifier.alpha(0.5f)) { Avatar(c.name, c.image, 40.dp) }
                            },
                            headlineContent = { Text(c.name, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                            supportingContent = {
                                Text(formatMoney(c.balance), color = balanceColor(c.balance))
                            },
                            trailingContent = {
                                OutlinedButton(onClick = { scope.launch { vm.write { reactivateClient(c.id) } } }) {
                                    Text("Réactiver")
                                }
                            },
                        )
                        HorizontalDivider()
                    }
                }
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
        // Suppression définitive seulement sans opération ; sinon le compte est désactivé (historique conservé).
        var blocker by remember(c.id) { mutableStateOf<String?>("vérification…") }
        LaunchedEffect(c.id) { blocker = vm.read { clientDeleteBlocker(c.id) } }
        ClientDialog(
            client = c,
            deleteBlocker = blocker,
            onDismiss = { editing = null },
            onSave = { name, pin, _, image ->
                scope.launch { vm.write { updateClient(c.id, name, pin, image) }; editing = null }
            },
            onDelete = {
                val canDelete = blocker == null
                scope.launch { vm.write { if (canDelete) deleteClient(c.id) else deactivateClient(c.id) }; editing = null }
            },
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
    deleteBlocker: String? = null,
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
                        Text(if (deleteBlocker == null) "Supprimer le compte" else "Désactiver le compte")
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
            title = { Text(if (deleteBlocker == null) "Supprimer ${client.name} ?" else "Désactiver ${client.name} ?") },
            text = {
                Text(
                    (if (deleteBlocker == null) "Ce compte n'a aucune opération : il sera supprimé définitivement."
                    else "Ce compte ne peut pas être supprimé car $deleteBlocker. Il sera désactivé : " +
                        "il disparaît de la tablette, son historique est conservé et il pourra être réactivé " +
                        "depuis la section « Comptes désactivés ».") +
                        if (client.balance != 0L) "\n\nAttention : il reste ${formatMoney(client.balance)} sur ce compte " +
                            "(à rembourser ou à récupérer)." else ""
                )
            },
            confirmButton = {
                Button(
                    onClick = { confirmDelete = false; onDelete() },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text(if (deleteBlocker == null) "Supprimer" else "Désactiver") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun RechargeDialog(client: Client, onDismiss: () -> Unit, onSave: (Long, String, String?) -> Unit) {
    val methods = listOf(RECHARGE, CORRECTION)
    var amount by remember { mutableStateOf("") }
    var method by remember { mutableStateOf(methods[0]) }
    var note by remember { mutableStateOf("") }
    // Correction : on choisit « Retirer » ou « Ajouter », pas besoin de taper le signe moins.
    var remove by remember { mutableStateOf(true) }
    val isCorrection = method == CORRECTION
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
// Historique
// =====================================================================

@Composable
private fun HistoryTab(vm: AppViewModel) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            listOf("🧾  Opérations", "📜  Journal des actions").forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) })
            }
        }
        if (tab == 0) OperationsHistory(vm) else JournalHistory(vm)
    }
}

/** Bouton « Télécharger le PDF d'un mois » : liste des 12 derniers mois, puis [onMonth] (libellé, début, fin). */
@Composable
private fun MonthExportButton(onMonth: (String, Long, Long) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) {
            Text("⬇  Télécharger le PDF d'un mois")
            Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            lastMonths().forEach { (label, start, end) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onMonth(label, start, end) })
            }
        }
    }
}

/** Journal de toutes les actions (qui, quoi, quand), groupé par jour, exportable par mois. */
@Composable
private fun JournalHistory(vm: AppViewModel) {
    val version by vm.version.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<LogEntry>>(emptyList()) }
    val collapsed = remember { mutableStateListOf<String>() }
    LaunchedEffect(version) { entries = vm.read { journal(limit = 3000) } }
    val days = remember(entries) { entries.groupBy { dayKey(it.ts) } }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = { collapsed.clear() }) { Text("Tout dérouler") }
            OutlinedButton(onClick = { collapsed.clear(); collapsed.addAll(days.keys) }) { Text("Tout fermer") }
            Spacer(Modifier.weight(1f))
            MonthExportButton { label, start, end ->
                scope.launch {
                    val f = vm.read {
                        val rows = journal(start, end, Int.MAX_VALUE).reversed().map { listOf(formatDate(it.ts), it.actor, it.action, it.details) }
                        exportListPdf(
                            File(ctx.cacheDir, "exports"), "journal-caisse-${label.replace(' ', '-')}", "Journal des actions : $label",
                            listOf("Date", "Qui", "Action", "Détails"), rows, listOf(1.35f, 0.85f, 1.9f, 2.9f), left = 4,
                        )
                    }
                    downloadToTablet(ctx, f, "application/pdf")
                }
            }
        }
        if (entries.isEmpty()) Text("Aucune action enregistrée pour l'instant.", Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxSize()) {
            days.forEach { (day, list) ->
                val open = day !in collapsed
                item(key = "j$day") {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        leadingContent = { Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = null) },
                        headlineContent = { Text(dayLabel(list.first().ts), fontWeight = FontWeight.Bold) },
                        trailingContent = { Text("${list.size} action(s)") },
                        modifier = Modifier.clickable { if (open) collapsed.add(day) else collapsed.remove(day) },
                    )
                }
                if (open) items(list, key = { "l${it.id}" }) { e ->
                    ListItem(
                        headlineContent = { Text("${e.action}" + if (e.details.isNotEmpty()) " : ${e.details}" else "") },
                        supportingContent = { Text("${formatDate(e.ts).substringAfter(' ')} · ${e.actor}") },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun OperationsHistory(vm: AppViewModel) {
    val allClients by vm.allClients.collectAsState()
    val version by vm.version.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf<Client?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<HistEntry>>(emptyList()) }
    var toCancel by remember { mutableStateOf<Txn?>(null) }
    val collapsed = remember { mutableStateListOf<String>() }

    LaunchedEffect(filter, version) {
        val txns = vm.read { history(filter?.id) }.map { HistEntry(it.ts, it, null) }
        // Opérations de caisse (sauf les versements, déjà visibles comme recharges) quand on regarde tous les comptes.
        val cash = if (filter == null) vm.read { cashMoves() }.filter { it.kind != Cash.VERSEMENT }.map { HistEntry(it.ts, null, it) } else emptyList()
        rows = (txns + cash).sortedByDescending { it.ts }
    }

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
                            text = { Text(c.name + if (c.active) "" else " (désactivé)") },
                            onClick = { filter = c; menuOpen = false },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            MonthExportButton { label, start, end ->
                val who = filter
                val title = "Historique de $label : " + (who?.name ?: "tous les comptes et la caisse")
                scope.launch {
                    val f = vm.read {
                        val txns = history(who?.id, Int.MAX_VALUE, from = start).filter { it.ts < end }.map { HistEntry(it.ts, it, null) }
                        val cash = if (who == null) cashMoves(start, end).filter { it.kind != Cash.VERSEMENT }.map { HistEntry(it.ts, null, it) } else emptyList()
                        val lines = (txns + cash).sortedBy { it.ts }.map { e ->
                            val t = e.txn
                            val c = e.cash
                            if (t != null) listOf(formatDate(t.ts), t.clientName, txnLabel(t) + if (t.cancelled) " (annulée)" else "", formatSigned(t.amount))
                            else listOf(formatDate(c!!.ts), "Caisse", cashLabel(c), formatSigned(c.amount))
                        }
                        exportListPdf(File(ctx.cacheDir, "exports"), "historique-caisse-${label.replace(' ', '-')}", title, listOf("Date", "Compte", "Opération", "Montant"), lines)
                    }
                    downloadToTablet(ctx, f, "application/pdf")
                }
            }
        }
        val days = remember(rows) { rows.groupBy { dayKey(it.ts) } }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { collapsed.clear() }) { Text("Tout dérouler") }
            OutlinedButton(onClick = { collapsed.clear(); collapsed.addAll(days.keys) }) { Text("Tout fermer") }
        }
        if (rows.isEmpty()) {
            Text("Aucune opération.", Modifier.padding(16.dp))
        }
        LazyColumn(Modifier.fillMaxSize()) {
            days.forEach { (day, list) ->
                val open = day !in collapsed
                item(key = "d$day") {
                    val conso = list.mapNotNull { it.txn }.filter { it.kind == Kind.CONSO && !it.cancelled }
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        leadingContent = {
                            Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, contentDescription = null)
                        },
                        headlineContent = { Text(dayLabel(list.first().ts), fontWeight = FontWeight.Bold) },
                        trailingContent = {
                            Text("${conso.sumOf { it.qty }} conso · ${formatMoney(-conso.sumOf { it.amount })}")
                        },
                        modifier = Modifier.clickable(onClickLabel = if (open) "Replier la journée" else "Déplier la journée") {
                            if (open) collapsed.add(day) else collapsed.remove(day)
                        },
                    )
                }
                if (open) items(list, key = { e -> e.txn?.let { "t${it.id}" } ?: "c${e.cash!!.id}" }) { e ->
                    val t = e.txn
                    if (t != null) TxnRow(t, onCancel = if (t.cancelled) null else ({ toCancel = t }))
                    else CashRow(e.cash!!)
                    HorizontalDivider()
                }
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

/** Sauvegarde complète (base + photos) dans un fichier .db, et restauration depuis un tel fichier. */
@Composable
private fun BackupSection(vm: AppViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var toImport by remember { mutableStateOf<android.net.Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) toImport = uri
    }

    Text("Sauvegarde", style = MaterialTheme.typography.titleMedium)
    Text(
        "Une mise à jour de l'app garde les données. La sauvegarde (un seul fichier .db) sert à changer de tablette ou à réinstaller : " +
            "elle contient tout (comptes, produits, stock, historique, caisse, badges, réglages, photos).",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                val f = vm.read { exportBackup(File(ctx.cacheDir, "exports")) }
                busy = false
                downloadToTablet(ctx, f, "application/octet-stream")
            }
        }) { Text("⬇  Télécharger une sauvegarde complète") }
        OutlinedButton(enabled = !busy, onClick = { pick.launch(arrayOf("*/*")) }) {
            Text("Importer une sauvegarde")
        }
    }

    toImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { toImport = null },
            title = { Text("Importer cette sauvegarde ?") },
            text = {
                Text(
                    "Toutes les données actuelles de la tablette seront remplacées par celles de la sauvegarde, " +
                        "y compris le code administrateur. Une copie de la base actuelle est gardée sur la tablette."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        toImport = null
                        busy = true
                        scope.launch {
                            val error = try {
                                // importBackup renvoie null quand tout va bien : ne pas le confondre avec un fichier introuvable.
                                val input = ctx.contentResolver.openInputStream(uri)
                                if (input == null) "Fichier illisible." else input.use { vm.write { importBackup(it) } }
                            } catch (e: Exception) {
                                "Import impossible : ${e.message}"
                            }
                            busy = false
                            Toast.makeText(ctx, error ?: "Sauvegarde importée", Toast.LENGTH_LONG).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                ) { Text("Remplacer les données") }
            },
            dismissButton = { TextButton(onClick = { toImport = null }) { Text("Annuler") } },
        )
    }
}

/** Ligne de l'historique : une opération de compte ou un mouvement de caisse. */
private data class HistEntry(val ts: Long, val txn: Txn?, val cash: CashMove?)

@Composable
private fun CashRow(c: CashMove) {
    val deco = if (c.cancelled) TextDecoration.LineThrough else null
    ListItem(
        headlineContent = { Text("💶 " + cashLabel(c), textDecoration = deco) },
        supportingContent = { Text(listOfNotNull(formatDate(c.ts), "Caisse", if (c.cancelled) "annulé" else null).joinToString(" · ")) },
        trailingContent = {
            Text(
                formatSigned(c.amount), fontWeight = FontWeight.Bold, textDecoration = deco,
                color = if (c.amount >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
            )
        },
    )
}

/** Télécharge le fichier dans le dossier « Téléchargements » de la tablette et l'indique à l'écran. */
private fun downloadToTablet(ctx: Context, f: File, mime: String) {
    try {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, f.name)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("dossier Téléchargements inaccessible")
            ctx.contentResolver.openOutputStream(uri)?.use { out -> f.inputStream().use { it.copyTo(out) } }
            Toast.makeText(ctx, "Téléchargé dans « Téléchargements » : ${f.name}", Toast.LENGTH_LONG).show()
        } else {
            // shortcut: avant Android 10, copie dans le dossier de l'app (pas de permission de stockage demandée).
            val dir = ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: error("stockage indisponible")
            f.copyTo(File(dir, f.name), overwrite = true)
            Toast.makeText(ctx, "Enregistré dans ${dir.path}", Toast.LENGTH_LONG).show()
        }
    } catch (e: Exception) {
        Toast.makeText(ctx, "Téléchargement impossible : ${e.message}", Toast.LENGTH_LONG).show()
    }
}

private val dayKeyFormat = SimpleDateFormat("yyyyMMdd", Locale.FRANCE)
private val dayLabelFormat = SimpleDateFormat("EEEE d MMMM yyyy", Locale.FRANCE)

private fun dayKey(ts: Long): String = synchronized(dayKeyFormat) { dayKeyFormat.format(Date(ts)) }
private fun dayLabel(ts: Long): String =
    synchronized(dayLabelFormat) { dayLabelFormat.format(Date(ts)) }.replaceFirstChar { it.titlecase(Locale.FRANCE) }

// =====================================================================
// Bilan : onglets Caisse / Produits / Bénéfices
// =====================================================================

private val periods = listOf("7 jours", "30 jours", "Ce mois-ci", "Depuis le début")

@Composable
private fun BilanScreen(vm: AppViewModel) {
    val tabs = listOf("💶  Caisse", "📦  Produits", "📈  Bénéfices")
    var tab by rememberSaveable { mutableIntStateOf(1) }
    var period by rememberSaveable { mutableIntStateOf(1) } // période commune aux onglets Produits et Bénéfices
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
        }
        when (tab) {
            0 -> CashTab(vm)
            1 -> StatsTab(vm, period) { period = it }
            else -> ProfitTab(vm, period) { period = it }
        }
    }
}

@Composable
private fun PeriodChips(period: Int, onPeriod: (Int) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(periods.size) { i -> FilterChip(selected = period == i, onClick = { onPeriod(i) }, label = { Text(periods[i]) }) }
    }
}

/** Onglet Bénéfices : marge sur les ventes, pertes d'inventaire, écarts de caisse, bénéfice net, détail par produit. */
@Composable
private fun ProfitTab(vm: AppViewModel, period: Int, onPeriod: (Int) -> Unit) {
    val version by vm.version.collectAsState()
    var profit by remember { mutableStateOf<Profit?>(null) }
    var stats by remember { mutableStateOf<Stats?>(null) }
    var points by remember { mutableStateOf<List<ConsoPoint>>(emptyList()) }
    var from by remember { mutableLongStateOf(0L) }
    LaunchedEffect(period, version) {
        from = periodStart(period)
        profit = vm.read { profit(from) }
        stats = vm.read { stats(from) }
        points = vm.read { consoPoints(from) }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { PeriodChips(period, onPeriod) }
        val p = profit ?: return@LazyColumn
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Bénéfice net", style = MaterialTheme.typography.titleMedium)
                    Text(
                        formatMoney(p.net), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                        color = if (p.net >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    )
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    SummaryLine("Ventes", formatMoney(p.sales))
                    SummaryLine("− Coût des produits vendus (coût moyen)", formatMoney(p.cost))
                    SummaryLine("= Marge", formatMoney(p.margin))
                    SummaryLine("± Écarts d'inventaire (− = disparu du frigo)", formatSigned(-p.inventoryLoss))
                    SummaryLine("± Écarts de recomptage de la caisse", formatSigned(p.cashGap))
                    SummaryLine("= Bénéfice net", formatMoney(p.net))
                    if (p.salesWithoutCost > 0) Text(
                        "${formatMoney(p.salesWithoutCost)} de ventes concernent des produits sans coût d'achat connu : " +
                            "leur marge est surestimée. Faites des courses avec ces produits pour connaître leur coût.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Marge par jour (€)", style = MaterialTheme.typography.titleSmall)
                    BarChart(consoBuckets(points, from) { (it.amount - it.cost) / 100f })
                }
            }
        }
        item { Text("Marge par produit", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
        val rows = stats?.products.orEmpty().sortedByDescending { it.total - (it.cost ?: 0) }
        if (rows.isEmpty()) item { Text("Rien de vendu sur cette période.") }
        items(rows, key = { "m" + it.name }) { s ->
            val cost = s.cost ?: 0L
            val margin = s.total - cost
            ListItem(
                headlineContent = { Text(s.name) },
                supportingContent = {
                    Text(
                        "${s.qty} vendu(s) · ventes ${formatMoney(s.total)} · coût ${if (s.cost == null || cost == 0L) "inconnu" else formatMoney(cost)}" +
                            if (s.total > 0 && cost > 0) " · ${margin * 100 / s.total} % de marge" else "",
                    )
                },
                trailingContent = { Text(formatMoney(margin), fontWeight = FontWeight.Bold) },
            )
            HorizontalDivider()
        }
    }
}

@Composable
private fun StatsTab(vm: AppViewModel, period: Int, onPeriod: (Int) -> Unit) {
    val version by vm.version.collectAsState()
    val allProducts by vm.allProducts.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<Stats?>(null) }
    var points by remember { mutableStateOf<List<ConsoPoint>>(emptyList()) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var from by remember { mutableLongStateOf(0L) }
    var monthMenu by remember { mutableStateOf(false) }

    LaunchedEffect(period, version) {
        from = periodStart(period)
        data = vm.read { stats(from) }
        points = vm.read { consoPoints(from) }
    }

    selected?.let { name ->
        ProductDetail(vm, name, from, periods[period]) { selected = null }
        return
    }


    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { PeriodChips(period, onPeriod) }
        val s = data ?: return@LazyColumn
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Consommation (unités)", style = MaterialTheme.typography.titleSmall)
                    BarChart(consoBuckets(points, from))
                }
            }
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SummaryLine("Consommé sur la période", formatMoney(s.totalConso))
                    SummaryLine("Rechargé sur la période", formatMoney(s.totalRecharges))
                    SummaryLine("Total des soldes actuels", formatMoney(s.totalBalances))
                    Box(Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = { monthMenu = true }) {
                            Text("⬇  Télécharger le rapport d'un mois")
                            Icon(Icons.Default.ArrowDropDown, null)
                        }
                        DropdownMenu(expanded = monthMenu, onDismissRequest = { monthMenu = false }) {
                            lastMonths().forEach { (label, start, end) ->
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    monthMenu = false
                                    scope.launch {
                                        val f = vm.read { exportPdf(File(ctx.cacheDir, "exports"), start, end, label) }
                                        downloadToTablet(ctx, f, "application/pdf")
                                    }
                                })
                            }
                        }
                    }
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
                supportingContent = {
                    Text("${p.qty} unité(s)")
                },
                trailingContent = { Text(formatMoney(p.total), fontWeight = FontWeight.Bold) },
                modifier = Modifier.clickable(onClickLabel = "Voir le détail") { selected = p.name },
            )
            HorizontalDivider()
        }
    }
}

/** Détail d'un produit : graphique de sa consommation et qui l'a pris, quand. */
@Composable
private fun ProductDetail(vm: AppViewModel, name: String, from: Long, periodLabel: String, onBack: () -> Unit) {
    val version by vm.version.collectAsState()
    var points by remember { mutableStateOf<List<ConsoPoint>>(emptyList()) }
    var rows by remember { mutableStateOf<List<Txn>>(emptyList()) }
    BackHandler(onBack = onBack)
    LaunchedEffect(name, from, version) {
        points = vm.read { consoPoints(from, name) }
        rows = vm.read { history(null, 1000, Kind.CONSO, name, from) }
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            TextButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                Spacer(Modifier.width(8.dp))
                Text("Retour au bilan")
            }
        }
        item {
            Text(name, style = MaterialTheme.typography.headlineSmall)
            Text(
                "$periodLabel : ${points.sumOf { it.qty }} unité(s) · ${formatMoney(points.sumOf { it.amount })}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        item {
            Card(Modifier.fillMaxWidth()) {
                Box(Modifier.padding(16.dp)) { BarChart(consoBuckets(points, from)) }
            }
        }
        item { Text("Historique de consommation", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
        if (rows.isEmpty()) item { Text("Rien sur cette période.") }
        items(rows, key = { it.id }) { t ->
            ListItem(
                headlineContent = { Text("${t.qty} × par ${t.clientName}") },
                supportingContent = { Text(formatDate(t.ts)) },
                trailingContent = { Text(formatMoney(-t.amount), fontWeight = FontWeight.Bold) },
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
    var noLimit by remember(limit) { mutableStateOf(limit == NO_LIMIT) }
    var limitText by remember(limit) { mutableStateOf(if (limit >= 0) plainMoney(limit) else "5") }
    var tolText by remember { mutableStateOf("") }
    LaunchedEffect(version) { tolText = plainMoney(vm.read { tolerance }) }
    val tolCents = parseMoney(tolText)
    var p1 by remember { mutableStateOf("") }
    var p2 by remember { mutableStateOf("") }
    var defaultPin by remember { mutableStateOf(false) }
    LaunchedEffect(version) { defaultPin = vm.read { isDefaultAdminPin() } }

    val limitCents = parseMoney(limitText)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppearanceSection(vm)
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("Découvert", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Sans limite")
                Text(
                    if (noLimit) "Un achat n'est jamais refusé pour solde insuffisant."
                    else "Un achat est refusé si le solde passe sous la limite ci-dessous.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = noLimit, onCheckedChange = { noLimit = it })
        }
        if (!noLimit) MoneyField(limitText, { limitText = it.replace("-", "") }, "Découvert maximum (ex. 5 = jusqu'à −5 €)")
        MoneyField(tolText, { tolText = it.replace("-", "") }, "Tolérance d'écart (caisse et frigo)")
        Button(
            enabled = (noLimit || (limitCents != null && limitCents >= 0)) && tolCents != null && tolCents >= 0,
            onClick = {
                scope.launch {
                    val v = if (noLimit) NO_LIMIT else limitCents ?: 0L
                    val t = tolCents ?: 0L
                    vm.write { overdraftLimit = v; tolerance = t }
                    Toast.makeText(ctx, "Réglages enregistrés", Toast.LENGTH_SHORT).show()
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
        BackupSection(vm)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(
            "Astuce : activez l'épinglage d'application (Paramètres Android › Sécurité › Épinglage) " +
                "pour que la tablette reste bloquée sur la caisse.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
