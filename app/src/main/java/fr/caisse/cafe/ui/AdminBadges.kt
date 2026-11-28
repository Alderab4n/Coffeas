@file:OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package fr.caisse.cafe.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.caisse.cafe.AppViewModel
import fr.caisse.cafe.data.Badge
import fr.caisse.cafe.data.Client
import fr.caisse.cafe.data.Product
import fr.caisse.cafe.data.Rule
import fr.caisse.cafe.data.parseMoney
import fr.caisse.cafe.data.plainMoney
import fr.caisse.cafe.data.ruleDescription
import kotlinx.coroutines.launch

private val badgeEmojis = listOf(
    "🏅", "🥇", "🥈", "🥉", "🏆", "🎖️", "⭐", "🌟", "✨", "🔥", "💎", "👑", "🚀", "🎯", "🎉", "💯",
    "☕", "🍵", "🍪", "🍩", "🥐", "🍫", "🧃", "💶", "💰", "❤️", "💪", "🧠", "⚡", "🌱", "🌙", "☀️",
    "🦉", "🐝", "🐻", "🦊", "🐱", "🐶", "🐢", "🦄", "🐉", "🤖", "👻", "🥷", "🧙", "🦸",
)

@Composable
fun BadgesTab(vm: AppViewModel) {
    val badges by vm.badges.collectAsState()
    val products by vm.allProducts.collectAsState()
    val clients by vm.clients.collectAsState()
    val version by vm.version.collectAsState()
    val scope = rememberCoroutineScope()
    var holders by remember { mutableStateOf<Map<Long, List<Long>>>(emptyMap()) }
    var creating by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Badge?>(null) }
    var assigning by remember { mutableStateOf<Badge?>(null) }

    LaunchedEffect(version) { holders = vm.read { badgeHoldersAll() } }
    fun holderClients(b: Badge): List<Client> = holders[b.id].orEmpty().mapNotNull { id -> clients.firstOrNull { it.id == id } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 96.dp)) {
            item {
                Text(
                    "Un badge automatique est gagné tout seul dès que la condition est remplie. " +
                        "Vous pouvez aussi attribuer un badge à la main, sauf les badges de champion (plus gros consommateur), qui sont uniquement automatiques. " +
                        "Les collègues voient leurs badges dans leur espace personnel.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            if (badges.isEmpty()) item { Text("Aucun badge. Créez le premier !", Modifier.padding(16.dp)) }
            items(badges, key = { it.id }) { b ->
                val pName = products.firstOrNull { it.id == b.ruleProductId }?.name
                ListItem(
                    leadingContent = { BadgeIcon(b, 44.dp) },
                    headlineContent = { Text(b.name) },
                    supportingContent = {
                        val who = holderClients(b)
                        Text(
                            ruleDescription(b, pName) + " · " +
                                if (Rule.isChampion(b.ruleType)) "détenteur : ${who.firstOrNull()?.name ?: "personne"}" else "${who.size} collègue(s)",
                        )
                    },
                    trailingContent = {
                        // Les badges de champion sont uniquement automatiques : pas d'attribution à la main.
                        if (!Rule.isChampion(b.ruleType)) FilledTonalButton(onClick = { assigning = b }) { Text("Attribuer") }
                    },
                    modifier = Modifier.clickable(onClickLabel = "Modifier") { editing = b },
                )
                HorizontalDivider()
            }
        }
        ExtendedFloatingActionButton(
            onClick = { creating = true },
            icon = { Icon(Icons.Default.Add, null) },
            text = { Text("Nouveau badge") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        )
    }

    if (creating) {
        BadgeDialog(null, products, emptyList(), onDismiss = { creating = false }, onDelete = null) { b ->
            scope.launch { vm.write { saveBadge(b) }; creating = false }
        }
    }
    editing?.let { e ->
        BadgeDialog(
            e, products, holderClients(e),
            onDismiss = { editing = null },
            onDelete = { scope.launch { vm.write { deleteBadge(e.id) }; editing = null } },
        ) { b -> scope.launch { vm.write { saveBadge(b) }; editing = null } }
    }
    assigning?.let { b -> AssignDialog(vm, b, clients, onDismiss = { assigning = null }) }
}

@Composable
private fun BadgeDialog(
    badge: Badge?,
    products: List<Product>,
    holders: List<Client>,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)?,
    onSave: (Badge) -> Unit,
) {
    var name by remember { mutableStateOf(badge?.name ?: "") }
    var emoji by remember { mutableStateOf(badge?.emoji ?: "🏅") }
    var image by remember { mutableStateOf(badge?.image) }
    var description by remember { mutableStateOf(badge?.description ?: "") }
    var rule by remember { mutableStateOf(badge?.ruleType ?: Rule.CONSO_COUNT) }
    var value by remember {
        mutableStateOf(
            badge?.let { if (Rule.isMoney(it.ruleType)) plainMoney(it.ruleValue) else it.ruleValue.toString() } ?: ""
        )
    }
    var productId by remember { mutableStateOf(badge?.ruleProductId) }
    var productMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    val parsed: Long? = when {
        rule == Rule.MANUAL -> 0L
        Rule.isMoney(rule) -> parseMoney(value)
        else -> value.toLongOrNull()
    }
    val valid = name.isNotBlank() &&
        (rule == Rule.MANUAL || Rule.isChampion(rule) || (parsed != null && parsed > 0)) &&
        (!Rule.needsProduct(rule) || productId != null)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (badge == null) "Nouveau badge" else "Modifier le badge") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ImagePicker(image, { image = it }, round = true, placeholder = emoji.ifBlank { "🏅" })
                if (image == null) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(badgeEmojis) { e ->
                            TextButton(onClick = { emoji = e }, contentPadding = PaddingValues(4.dp)) { Text(e, fontSize = 24.sp) }
                        }
                    }
                    OutlinedTextField(emoji, { emoji = it.take(4) }, label = { Text("Ou un autre emoji") }, singleLine = true)
                }
                OutlinedTextField(name, { name = it.take(30) }, label = { Text("Nom du badge") }, singleLine = true)
                OutlinedTextField(description, { description = it.take(120) }, label = { Text("Description (facultatif)") })

                if (badge != null) {
                    Text("Détenteurs (${holders.size})", style = MaterialTheme.typography.titleSmall)
                    if (holders.isEmpty()) Text("Personne pour l'instant.", style = MaterialTheme.typography.bodySmall)
                    else FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        holders.forEach { c ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Avatar(c.name, c.image, 28.dp)
                                Spacer(Modifier.width(6.dp))
                                Text(c.name)
                            }
                        }
                    }
                }

                Text("Condition", style = MaterialTheme.typography.titleSmall)
                Rule.all.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().clickable { rule = r },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = rule == r, onClick = { rule = r })
                        Text(Rule.labels[r] ?: r)
                    }
                }
                if (Rule.needsProduct(rule)) {
                    Box {
                        OutlinedButton(onClick = { productMenu = true }) {
                            Text(products.firstOrNull { it.id == productId }?.name ?: "Choisir le produit")
                            Icon(Icons.Default.ArrowDropDown, null)
                        }
                        DropdownMenu(expanded = productMenu, onDismissRequest = { productMenu = false }) {
                            products.forEach { p ->
                                DropdownMenuItem(
                                    leadingIcon = { ProductIcon(p, 28.dp) },
                                    text = { Text(p.name) },
                                    onClick = { productId = p.id; productMenu = false },
                                )
                            }
                        }
                    }
                }
                when {
                    rule == Rule.MANUAL -> Text(
                        "Vous attribuerez ce badge vous-même avec le bouton « Attribuer ».",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Rule.isChampion(rule) -> Text(
                        (if (rule == Rule.TOP_PRODUCT) "Revient à celui qui a pris le plus d'unités de ce produit"
                        else "Revient à celui qui a le plus dépensé en consommations") +
                            ", depuis le début. Un seul détenteur à la fois : le badge change de main automatiquement " +
                            "quand quelqu'un le dépasse (en cas d'égalité, le détenteur le garde).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Rule.isMoney(rule) -> MoneyField(value, { value = it }, "Montant à atteindre")
                    else -> OutlinedTextField(
                        value, { s -> value = s.filter(Char::isDigit).take(6) },
                        label = { Text(if (rule == Rule.PRODUCT_COUNT) "Nombre à atteindre" else "Nombre de consommations") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                if (onDelete != null) {
                    TextButton(
                        onClick = { confirmDelete = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Icon(Icons.Default.Delete, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Supprimer le badge")
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = {
                onSave(
                    Badge(
                        id = badge?.id ?: 0L,
                        name = name.trim(),
                        emoji = emoji.trim(),
                        image = image,
                        description = description.trim(),
                        ruleType = rule,
                        ruleValue = if (Rule.isChampion(rule)) 0L else parsed ?: 0L,
                        ruleProductId = if (Rule.needsProduct(rule)) productId else null,
                    )
                )
            }) { Text("Enregistrer") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer « $name » ?") },
            text = { Text("Le badge sera retiré à tous les collègues qui l'ont.") },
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
private fun AssignDialog(vm: AppViewModel, badge: Badge, clients: List<Client>, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var holders by remember { mutableStateOf<Set<Long>>(emptySet()) }
    LaunchedEffect(badge.id) { holders = vm.read { badgeHolders(badge.id) } }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { BadgeIcon(badge, 56.dp) },
        title = { Text("Attribuer « ${badge.name} »") },
        text = {
            Column {
                if (badge.automatic) {
                    Text(
                        "Ce badge est aussi gagné automatiquement. Si vous le retirez à quelqu'un qui remplit " +
                            "la condition, il le regagnera à sa prochaine consommation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (clients.isEmpty()) Text("Aucun compte.")
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    clients.forEach { c ->
                        val has = c.id in holders
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val on = !has
                                holders = if (on) holders + c.id else holders - c.id
                                scope.launch { vm.write { setAward(c.id, badge.id, on) } }
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = has, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Avatar(c.name, c.image, 32.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(c.name)
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Terminé") } },
    )
}
