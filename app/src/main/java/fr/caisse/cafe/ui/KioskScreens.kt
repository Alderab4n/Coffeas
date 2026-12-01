@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package fr.caisse.cafe.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.caisse.cafe.AppViewModel
import fr.caisse.cafe.data.Appearance
import fr.caisse.cafe.data.NO_LIMIT
import fr.caisse.cafe.data.Badge
import fr.caisse.cafe.data.BadgeProgress
import fr.caisse.cafe.data.Client
import fr.caisse.cafe.data.ConsumeResult
import fr.caisse.cafe.data.EarnedBadge
import fr.caisse.cafe.data.Kind
import fr.caisse.cafe.data.Product
import fr.caisse.cafe.data.Txn
import fr.caisse.cafe.data.formatDate
import fr.caisse.cafe.data.formatMoney
import fr.caisse.cafe.data.formatRuleAmount
import fr.caisse.cafe.data.ruleDescription
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun translucentBar() = TopAppBarDefaults.topAppBarColors(
    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
)

// ---------- Accueil : une case par collègue ----------

@Composable
fun HomeScreen(clients: List<Client>, appearance: Appearance, onClient: (Client) -> Unit, onAdmin: () -> Unit) {
    AppBackground(appearance) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = LocalContentColor.current,
            topBar = {
                TopAppBar(
                    colors = translucentBar(),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                appearance.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (appearance.banner.isNotBlank()) {
                                Spacer(Modifier.width(16.dp))
                                BannerStrip(appearance.banner, Modifier.weight(2f))
                            }
                        }
                    },
                    actions = {
                        Spacer(Modifier.width(12.dp))
                        AppLogo(appearance, 40.dp)
                        Spacer(Modifier.width(4.dp))
                        IconButton(onClick = onAdmin) { Icon(Icons.Default.Settings, contentDescription = "Administration") }
                    },
                )
            },
        ) { pad ->
            if (clients.isEmpty()) {
                Box(Modifier.padding(pad).fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ) {
                        Text(
                            "Aucun compte pour l'instant.\n\nTouchez ⚙ en haut à droite pour ouvrir l'administration " +
                                "(code par défaut : 000000) et créer les comptes.",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(170.dp),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(pad).fillMaxSize(),
                ) {
                    items(clients, key = { it.id }) { c -> ClientCard(c) { onClient(c) } }
                }
            }
        }
    }
}

@Composable
private fun ClientCard(c: Client, onClick: () -> Unit) {
    val img = rememberImage(c.image)
    ElevatedCard(onClick = onClick, modifier = Modifier.fillMaxWidth().height(200.dp)) {
        if (img == null) {
            // Sans photo : comme avant, initiales au centre, nom et solde dessous, dans la case.
            Column(
                Modifier.fillMaxSize().padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Avatar(c.name, null, 72.dp)
                Spacer(Modifier.height(10.dp))
                Text(
                    c.name, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    formatMoney(c.balance), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, color = balanceColor(c.balance),
                )
            }
        } else {
            // Avec photo : elle remplit toute la case, le nom et le solde sont posés dessus.
            Box(Modifier.fillMaxSize()) {
                Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(110.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f)))),
                )
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        c.name, style = MaterialTheme.typography.titleMedium, color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    // Pastille claire pour que la couleur du solde reste lisible sur la photo.
                    Surface(shape = RoundedCornerShape(50), color = Color.White.copy(alpha = 0.92f)) {
                        Text(
                            formatMoney(c.balance), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, color = balanceColor(c.balance),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------- Espace personnel : choix + historique + badges ----------

@Composable
fun OrderScreen(vm: AppViewModel, clientId: Long, onExit: () -> Unit) {
    val clients by vm.clients.collectAsState()
    val products by vm.products.collectAsState()
    val limit by vm.overdraftLimit.collectAsState()
    val appearance by vm.appearance.collectAsState()
    val version by vm.version.collectAsState()
    val qty = remember { mutableStateMapOf<Long, Int>() }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var done by remember { mutableStateOf<ConsumeResult.Ok?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showPanel by remember { mutableStateOf(false) }
    var recent by remember { mutableStateOf<List<Txn>>(emptyList()) }
    var earned by remember { mutableStateOf<List<EarnedBadge>>(emptyList()) }
    var progress by remember { mutableStateOf<List<BadgeProgress>>(emptyList()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(clientId, version) {
        recent = vm.read { history(clientId, 20, Kind.CONSO) }
        earned = vm.read { clientBadges(clientId) }
        progress = vm.read { badgeProgress(clientId) }
    }

    // Retour automatique à l'accueil : 60 s sans action, ou quelques secondes après validation.
    LaunchedEffect(lastTouch, done) {
        val d = done
        delay(if (d == null) 60_000 else if (d.newBadges.isEmpty()) 4_000 else 8_000)
        onExit()
    }

    val client = clients.firstOrNull { it.id == clientId }
    if (client == null) {
        LaunchedEffect(Unit) { onExit() }
        return
    }

    done?.let { ok ->
        SuccessScreen(client, ok, onExit)
        return
    }

    val total = products.sumOf { (qty[it.id] ?: 0) * it.price }
    val after = client.balance - total
    val canPay = total > 0 && (limit == NO_LIMIT || after >= -limit)
    val panel: @Composable () -> Unit = { PersonalPanel(client.balance, earned, progress, recent, products) }
    // Tablette en paysage : panneau à droite. Téléphone : panneau ouvert par un bouton.
    val wide = LocalConfiguration.current.screenWidthDp >= 720

    AppBackground(appearance) {
        Scaffold(
            containerColor = Color.Transparent,
            contentColor = LocalContentColor.current,
            topBar = {
                TopAppBar(
                    colors = translucentBar(),
                    navigationIcon = {
                        IconButton(onClick = onExit) { Icon(Icons.Default.Close, contentDescription = "Annuler") }
                    },
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Avatar(client.name, client.image, 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Bonjour ${client.name}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "Solde : ${formatMoney(client.balance)}",
                                    style = MaterialTheme.typography.bodyMedium, color = balanceColor(client.balance),
                                )
                            }
                        }
                    },
                    actions = {
                        if (!wide) {
                            IconButton(onClick = { showPanel = true; lastTouch = System.currentTimeMillis() }) {
                                Icon(Icons.Default.Person, contentDescription = "Mon espace")
                            }
                        }
                    },
                )
            },
            bottomBar = {
                Surface(tonalElevation = 3.dp, shadowElevation = 8.dp) {
                    Row(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Total : ${formatMoney(total)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Solde après : ${formatMoney(after)}", color = balanceColor(after))
                            val warn = when {
                                error != null -> error
                                total > 0 && !canPay ->
                                    if (limit == 0L) "Solde insuffisant : pensez à recharger"
                                    else "Découvert maximum (−${formatMoney(limit)}) dépassé"
                                else -> null
                            }
                            if (warn != null) Text(warn, color = MaterialTheme.colorScheme.error)
                        }
                        Button(
                            onClick = {
                                busy = true
                                scope.launch {
                                    when (val r = vm.write { consume(clientId, qty.toMap()) }) {
                                        is ConsumeResult.Ok -> done = r
                                        is ConsumeResult.Insufficient -> error = "Solde insuffisant"
                                        is ConsumeResult.OutOfStock ->
                                            error = "Stock insuffisant : ${r.productName} (reste ${r.left})"
                                        ConsumeResult.Error -> error = "Erreur, réessayez"
                                    }
                                    busy = false
                                }
                            },
                            enabled = canPay && !busy,
                            modifier = Modifier.height(64.dp).width(160.dp),
                        ) { Text("Valider", fontSize = 20.sp) }
                    }
                }
            },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        ProductGrid(products, qty) { pid, delta ->
                            val n = (qty[pid] ?: 0) + delta
                            if (n <= 0) qty.remove(pid) else qty[pid] = n
                            error = null
                            lastTouch = System.currentTimeMillis()
                        }
                    }
                    if (wide) {
                        Surface(
                            Modifier.width(320.dp).fillMaxHeight(),
                            tonalElevation = 2.dp,
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) { panel() }
                    }
                }
            }
        }
    }

    if (showPanel) {
        ModalBottomSheet(onDismissRequest = { showPanel = false }) {
            Box(Modifier.fillMaxWidth().height(520.dp)) { panel() }
        }
    }
}

@Composable
private fun ProductGrid(products: List<Product>, qty: Map<Long, Int>, onChange: (Long, Int) -> Unit) {
    if (products.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Aucun produit disponible.") }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(products, key = { it.id }) { p ->
            ProductCard(p, qty[p.id] ?: 0, onAdd = { onChange(p.id, 1) }, onRemove = { onChange(p.id, -1) })
        }
    }
}

@Composable
private fun ProductCard(p: Product, count: Int, onAdd: () -> Unit, onRemove: () -> Unit) {
    val stock = p.stock
    val canAdd = stock == null || count < stock
    ElevatedCard(
        onClick = onAdd,
        enabled = canAdd,
        modifier = Modifier.fillMaxWidth().height(170.dp),
        colors = if (count > 0) CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else CardDefaults.elevatedCardColors(),
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.align(Alignment.Center).padding(8.dp).alpha(if (p.soldOut) 0.4f else 1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ProductIcon(p, 76.dp)
                Text(
                    p.name, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(formatMoney(p.price), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                if (stock != null && !p.soldOut && p.low) {
                    Text("Plus que $stock", style = MaterialTheme.typography.labelMedium, color = Color(0xFFE65100))
                }
            }
            if (p.soldOut) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Text(
                        "Épuisé", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
            if (count > 0) {
                Surface(
                    shape = CircleShape, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                ) {
                    Text(
                        "$count", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold,
                        fontSize = 18.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
                FilledTonalIconButton(onClick = onRemove, modifier = Modifier.align(Alignment.TopStart).padding(4.dp)) {
                    Text("−", fontSize = 24.sp)
                }
            }
        }
    }
}

/** Panneau de droite : badges, progression et dernières consommations. */
@Composable
private fun PersonalPanel(
    balance: Long,
    earned: List<EarnedBadge>,
    progress: List<BadgeProgress>,
    recent: List<Txn>,
    products: List<Product>,
) {
    var detail by remember { mutableStateOf<Pair<Badge, String>?>(null) }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text("Mon solde", style = MaterialTheme.typography.titleMedium)
            Text(formatMoney(balance), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = balanceColor(balance))
        }
        item { Text("🏅 Mes badges", style = MaterialTheme.typography.titleMedium) }
        item {
            if (earned.isEmpty()) {
                Text(
                    "Pas encore de badge. Continuez !",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    earned.forEach { e ->
                        Column(
                            Modifier.width(76.dp).clickable {
                                detail = e.badge to "Obtenu le ${formatDate(e.ts)}"
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            BadgeIcon(e.badge, 52.dp)
                            Text(
                                e.badge.name, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                                minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        if (progress.isNotEmpty()) {
            item { Text("Prochains badges", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
            items(progress.take(4), key = { "p" + it.badge.id }) { bp ->
                val b = bp.badge
                val pName = products.firstOrNull { it.id == b.ruleProductId }?.name
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { detail = b to ruleDescription(b, pName) },
                ) {
                    BadgeIcon(b, 36.dp, dim = true)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(b.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LinearProgressIndicator(
                            progress = { (bp.current.toFloat() / b.ruleValue).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        )
                        Text(
                            "${formatRuleAmount(b.ruleType, bp.current)} / ${formatRuleAmount(b.ruleType, b.ruleValue)}",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item {
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("☕ Mes dernières consommations", style = MaterialTheme.typography.titleMedium)
        }
        if (recent.isEmpty()) {
            item {
                Text(
                    "Rien pour l'instant.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(recent, key = { "t" + it.id }) { t ->
            val p = products.firstOrNull { it.name == t.productName }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p != null) ProductIcon(p, 32.dp) else Text("🛒", fontSize = 20.sp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("${t.qty} × ${t.productName}", style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(formatDate(t.ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(formatMoney(-t.amount), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    detail?.let { (b, info) ->
        AlertDialog(
            onDismissRequest = { detail = null },
            icon = { BadgeIcon(b, 72.dp) },
            title = { Text(b.name) },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    if (b.description.isNotBlank()) Text(b.description, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text("OK") } },
        )
    }
}

@Composable
private fun SuccessScreen(client: Client, ok: ConsumeResult.Ok, onExit: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Default.CheckCircle, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(110.dp))
            Spacer(Modifier.height(16.dp))
            Text("Merci ${client.name} !", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text("Nouveau solde", style = MaterialTheme.typography.bodyLarge)
            Text(
                formatMoney(ok.newBalance), style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold, color = balanceColor(ok.newBalance),
            )
            if (ok.newBadges.isNotEmpty()) {
                Spacer(Modifier.height(24.dp))
                Text(
                    if (ok.newBadges.size == 1) "🎉 Nouveau badge !" else "🎉 Nouveaux badges !",
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    ok.newBadges.forEach { b ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp)) {
                            BadgeIcon(b, 72.dp)
                            Text(b.name, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onExit, modifier = Modifier.height(56.dp).width(200.dp)) { Text("OK", fontSize = 20.sp) }
        }
    }
}
