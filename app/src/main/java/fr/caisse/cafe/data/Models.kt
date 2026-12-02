package fr.caisse.cafe.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Longueur du code des collègues. */
const val PIN_LENGTH = 4
/** Longueur du code administrateur. */
const val ADMIN_PIN_LENGTH = 6
const val DEFAULT_ADMIN_PIN = "000000"

/** Tous les montants sont stockés en centimes. [image] = chemin d'une photo locale, ou null. */
data class Client(val id: Long, val name: String, val balance: Long, val active: Boolean, val image: String? = null)

data class Product(
    val id: Long,
    val name: String,
    val price: Long,
    val emoji: String,
    val active: Boolean,
    val position: Int,
    val image: String? = null,
    /** Quantité en stock, ou null si le stock n'est pas suivi pour ce produit. */
    val stock: Int? = null,
    /** Seuil d'alerte « à racheter ». */
    val lowStock: Int = 3,
) {
    val soldOut: Boolean get() = stock != null && stock <= 0
    val low: Boolean get() = stock != null && stock <= lowStock
}

data class StockMove(val id: Long, val productName: String, val delta: Int, val reason: String, val ts: Long)

/** Conditions d'obtention d'un badge. */
object Rule {
    const val MANUAL = "MANUAL"
    const val CONSO_COUNT = "CONSO_COUNT"
    const val PRODUCT_COUNT = "PRODUCT_COUNT"
    const val SPENT = "SPENT"
    const val RECHARGED = "RECHARGED"
    /** Un seul détenteur : celui qui a pris le plus d'unités d'un produit. */
    const val TOP_PRODUCT = "TOP_PRODUCT"
    /** Un seul détenteur : celui qui a le plus dépensé en consommations. */
    const val TOP_SPENDER = "TOP_SPENDER"

    val all = listOf(MANUAL, CONSO_COUNT, PRODUCT_COUNT, SPENT, RECHARGED, TOP_PRODUCT, TOP_SPENDER)
    val labels = mapOf(
        MANUAL to "Attribué à la main",
        CONSO_COUNT to "Nombre de consommations",
        PRODUCT_COUNT to "Nombre d'un produit précis",
        SPENT to "Montant dépensé",
        RECHARGED to "Montant rechargé",
        TOP_PRODUCT to "Plus gros consommateur d'un produit",
        TOP_SPENDER to "Plus gros consommateur de la popote",
    )

    fun isMoney(type: String) = type == SPENT || type == RECHARGED
    /** Badge de champion : pas de seuil, il passe automatiquement au premier du classement. */
    fun isChampion(type: String) = type == TOP_PRODUCT || type == TOP_SPENDER
    fun needsProduct(type: String) = type == PRODUCT_COUNT || type == TOP_PRODUCT
}

data class Badge(
    val id: Long,
    val name: String,
    val emoji: String,
    val image: String?,
    val description: String,
    val ruleType: String,
    /** Seuil : quantité, ou centimes pour les règles de montant. */
    val ruleValue: Long,
    val ruleProductId: Long?,
) {
    val automatic: Boolean get() = ruleType != Rule.MANUAL
}

data class EarnedBadge(val badge: Badge, val ts: Long, val manual: Boolean)

data class BadgeProgress(val badge: Badge, val current: Long)

data class Appearance(
    val name: String = "Caisse café",
    val iconEmoji: String = "☕",
    val iconImage: String? = null,
    /** Couleur ARGB du fond, ou null. */
    val bgColor: Long? = null,
    val bgImage: String? = null,
    /** Message défilant affiché dans la barre du haut de l'accueil ; vide = pas de bandeau. */
    val banner: String = "",
)

fun ruleDescription(b: Badge, productName: String? = null): String = when (b.ruleType) {
    Rule.CONSO_COUNT -> "Consommer ${b.ruleValue} produits"
    Rule.PRODUCT_COUNT -> "Prendre ${b.ruleValue} × ${productName ?: "produit"}"
    Rule.SPENT -> "Dépenser ${formatMoney(b.ruleValue)}"
    Rule.RECHARGED -> "Recharger ${formatMoney(b.ruleValue)} au total"
    Rule.TOP_PRODUCT -> "Être celui qui a pris le plus de ${productName ?: "ce produit"}"
    Rule.TOP_SPENDER -> "Être celui qui consomme le plus à la popote"
    else -> "Attribué par l'administrateur"
}

fun formatRuleAmount(type: String, v: Long): String = if (Rule.isMoney(type)) formatMoney(v) else v.toString()

data class Txn(
    val id: Long,
    val clientId: Long,
    val clientName: String,
    val kind: String,
    val productName: String?,
    val qty: Int,
    val amount: Long,
    val method: String?,
    val note: String?,
    val ts: Long,
    val cancelled: Boolean,
)

object Kind {
    const val CONSO = "CONSO"
    const val RECHARGE = "RECHARGE"
    const val AJUST = "AJUST"
}

/** [cost] = coût des unités vendues (coût moyen au moment de la vente), null si inconnu. */
data class ProductStat(val name: String, val qty: Int, val total: Long, val cost: Long? = null)

data class Stats(
    val products: List<ProductStat>,
    val totalConso: Long,
    val totalRecharges: Long,
    val totalBalances: Long,
    val negativeClients: List<Client>,
)

sealed interface ConsumeResult {
    data class Ok(val newBalance: Long, val newBadges: List<Badge> = emptyList()) : ConsumeResult
    data class Insufficient(val balance: Long) : ConsumeResult
    data class OutOfStock(val productName: String, val left: Int) : ConsumeResult
    data object Error : ConsumeResult
}

fun hashPin(pin: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest("caisse-cafe:$pin".toByteArray())
        .joinToString("") { "%02x".format(it) }

private val moneyFormat: NumberFormat = NumberFormat.getCurrencyInstance(Locale.FRANCE)

fun formatMoney(cents: Long): String = moneyFormat.format(cents / 100.0)

fun formatSigned(cents: Long): String = (if (cents > 0) "+" else "") + formatMoney(cents)

/** "12,5" / "12.50" / "12 €" -> 1250. Renvoie null si invalide. */
fun parseMoney(text: String): Long? {
    val clean = text.replace(Regex("[\\s\\u00A0\\u202F€]"), "").replace(',', '.')
    if (clean.isEmpty()) return null
    return try {
        BigDecimal(clean).movePointRight(2).setScale(0, RoundingMode.HALF_UP).toLong()
    } catch (e: NumberFormatException) {
        null
    }
}

/** 1250 -> "12,50" (pour pré-remplir un champ). */
fun plainMoney(cents: Long): String = BigDecimal(cents).movePointLeft(2).toPlainString().replace('.', ',')

private val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE)

fun formatDate(ts: Long): String = synchronized(dateFormat) { dateFormat.format(Date(ts)) }

fun txnLabel(t: Txn): String = when (t.kind) {
    Kind.CONSO -> "${t.qty} × ${t.productName ?: "?"}"
    Kind.RECHARGE -> "Recharge" + (t.method?.takeIf { it != "Recharger" }?.let { " ($it)" } ?: "")
    Kind.AJUST -> "Correction de solde"
    else -> t.kind
}

/** Changement de prix de vente d'un produit ([oldPrice] null = création). */
data class PriceChange(val productName: String, val oldPrice: Long?, val newPrice: Long, val ts: Long)

/** Référence d'achat (ex. une variété de Nature Valley) avec son prix magasin, reliée à un produit vendu. */
data class ProductRef(val id: Long, val productId: Long, val barcode: String?, val name: String, val cost: Long, val buyCount: Int = 0)

/** Une ligne de consommation, pour les graphiques et le détail d'un produit. */
data class ConsoPoint(val ts: Long, val qty: Int, val amount: Long, val cost: Long = 0)

/** Ce qu'un collègue a pris d'un produit sur une période. */
data class ClientProductStat(val clientName: String, val productName: String, val qty: Int, val total: Long)

/** Ligne du rapport mensuel : ce qu'un collègue a versé et consommé sur la période, et son solde à la fin. */
data class AccountLine(val name: String, val paid: Long, val consumed: Long, val balanceAtEnd: Long)

/** Découvert sans limite. */
const val NO_LIMIT = -1L

/** Moyens de [Repository.addMoney]. */
const val RECHARGE = "Recharger"
const val CORRECTION = "Correction"

/** Types de mouvements de la caisse d'espèces. */
object Cash {
    const val INITIAL = "Solde initial"
    const val VERSEMENT = "Versement"
    const val COURSES = "Courses"
    const val REMBOURSEMENT = "Remboursement"
    const val RECOMPTAGE = "Recomptage"
}

/** Mouvement de caisse ; pour un recomptage, [amount] = écart et [counted] = montant compté. */
data class CashMove(
    val id: Long, val kind: String, val amount: Long, val counted: Long?, val note: String?, val ts: Long, val cancelled: Boolean,
)

/** Ligne du tableau des courses : produit, quantité, prix unitaire payé, référence magasin (facultative). */
data class CourseLine(val productId: Long, val qty: Int, val unitPrice: Long, val refId: Long? = null)


/** Hachage salé d'un code : « sel$sha256(sel:code) ». */
fun newPinHash(pin: String): String {
    val salt = ByteArray(16).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    return "$salt$" + sha256("$salt:$pin")
}

/** Vérifie un code ; accepte aussi l'ancien format sans sel (avant la v5). */
fun pinMatches(stored: String, pin: String): Boolean {
    val i = stored.indexOf('$')
    return if (i < 0) stored == hashPin(pin) else stored.substring(i + 1) == sha256(stored.substring(0, i) + ":" + pin)
}

private fun sha256(s: String): String =
    MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/** Sauvegarde automatique : tous les jours à 18 h, dans Téléchargements/Sauvegardes caisse, les 3 dernières gardées. */
const val AUTO_BACKUP_HOUR = 18
const val AUTO_BACKUPS_KEPT = 3
const val AUTO_BACKUP_DIR = "Sauvegardes caisse"

/** Dernier créneau de sauvegarde automatique passé à [now] : aujourd'hui 18 h, sinon hier 18 h. */
fun lastBackupSlot(now: Long): Long {
    val c = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, AUTO_BACKUP_HOUR); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    if (c.timeInMillis > now) c.add(Calendar.DAY_OF_MONTH, -1)
    return c.timeInMillis
}

/** Sauvegarde due si la dernière date d'avant le dernier créneau de 18 h (créneau manqué : rattrapé dès que l'app tourne). */
fun autoBackupDue(lastBackup: Long, now: Long): Boolean = lastBackup < lastBackupSlot(now)

/** Lot de stock : unités entrées ensemble au même prix d'achat ([unitCost] null = inconnu). */
data class StockLot(val id: Long, val qtyLeft: Int, val unitCost: Long?, val ts: Long, val source: String)

/** Résultat d'une sortie PEPS : unités prises par lot, coût connu, unités sans coût connu (lot inconnu ou stock manquant). */
data class FifoTake(val uses: List<Pair<Long, Int>>, val cost: Long, val missing: Int)

/** PEPS (premier entré, premier sorti) : prend [qty] unités dans [lots], du plus ancien au plus récent. */
fun fifoTake(lots: List<StockLot>, qty: Int): FifoTake {
    var left = qty
    var cost = 0L
    var missing = 0
    val uses = buildList {
        for (l in lots) {
            if (left <= 0) break
            val t = minOf(l.qtyLeft, left)
            if (t <= 0) continue
            add(l.id to t)
            left -= t
            if (l.unitCost == null) missing += t else cost += t * l.unitCost
        }
    }
    return FifoTake(uses, cost, missing + left.coerceAtLeast(0))
}

/**
 * Bénéfice d'une période. [sales] = ventes ; [cost] = prix d'achat réels des unités vendues (PEPS) ;
 * [salesWithoutCost] = ventes d'unités sans prix d'achat connu (comptées sans coût) ;
 * [inventoryLoss] = valeur des écarts d'inventaire au prix d'achat (positif = disparu) ;
 * [cashGap] = écarts de recomptage de la caisse (positif = trop en caisse).
 */
data class Profit(val sales: Long, val cost: Long, val salesWithoutCost: Long, val inventoryLoss: Long, val cashGap: Long) {
    val margin: Long get() = sales - cost
    val net: Long get() = margin - inventoryLoss + cashGap
}

/**
 * Détenteur d'un badge de champion : le premier du classement [scores] (compte → score).
 * Le détenteur actuel [current] garde le badge en cas d'égalité ; personne si aucun score positif.
 */
fun championOf(scores: Map<Long, Long>, current: Long?): Long? {
    val leader = scores.filterValues { it > 0 }.entries.sortedWith(compareByDescending<Map.Entry<Long, Long>> { it.value }.thenBy { it.key }).firstOrNull()
        ?: return null
    return if (current != null && (scores[current] ?: 0) >= leader.value) current else leader.key
}

/** Auteur des actions faites dans l'administration (journal). */
const val ADMIN = "Admin"

/** Une ligne du journal des actions. */
data class LogEntry(val id: Long, val ts: Long, val actor: String, val action: String, val details: String)

/** Résultat d'une saisie de code. */
sealed interface PinCheck {
    data object Ok : PinCheck
    /** Code faux ; [attemptsLeft] = essais avant le prochain blocage. */
    data class Wrong(val attemptsLeft: Int) : PinCheck
    /** Blocage temporaire jusqu'à [until]. */
    data class Locked(val until: Long) : PinCheck
    /** Blocage complet : seul l'administrateur peut débloquer le compte. */
    data object Blocked : PinCheck
}

/** Codes faux avant un blocage de 30 s. */
const val MAX_PIN_FAILS = 3
const val PIN_LOCK_MS = 30_000L
/** Codes faux à la suite (sans un bon code) avant le blocage complet d'un compte. */
const val PIN_FAILS_BEFORE_BLOCK = 6
/** Plafond des blocages du code admin, qui doublent à chaque erreur après les [MAX_PIN_FAILS] premières. */
const val MAX_ADMIN_LOCK_MS = 60 * 60_000L

/** Durée du blocage du code admin après [fails] codes faux à la suite : 30 s, 1 min, 2 min, 4 min… jusqu'à 1 h. */
fun adminLockMs(fails: Int): Long = (PIN_LOCK_MS shl (fails - MAX_PIN_FAILS).coerceIn(0, 10)).coerceAtMost(MAX_ADMIN_LOCK_MS)

/** Essais ratés d'un compte (ou de l'admin), enregistrés pour que le blocage tienne même si on ferme le pavé. */
data class PinState(val fails: Int = 0, val lockedUntil: Long = 0, val blocked: Boolean = false) {
    fun encode() = "$fails|$lockedUntil|${if (blocked) 1 else 0}"

    companion object {
        fun decode(s: String): PinState = s.split('|').map { it.toLongOrNull() ?: 0L }
            .let { PinState(it.getOrElse(0) { 0L }.toInt(), it.getOrElse(1) { 0L }, it.getOrElse(2) { 0L } == 1L) }
    }
}

/**
 * Règle de blocage. Les codes faux se comptent à la suite jusqu'au prochain bon code :
 * tous les [MAX_PIN_FAILS] codes faux, blocage de [PIN_LOCK_MS] ; au bout de [PIN_FAILS_BEFORE_BLOCK],
 * blocage complet si [canBlock] (comptes). Pour l'admin ([canBlock] faux), chaque erreur après les [MAX_PIN_FAILS]
 * premières bloque de plus en plus longtemps ([adminLockMs]). Pendant un blocage, tout code est refusé (même juste) ;
 * [ok] n'est évalué que si le compte n'est pas bloqué.
 */
fun pinAttempt(state: PinState, now: Long, canBlock: Boolean = true, ok: () -> Boolean): Pair<PinState, PinCheck> {
    if (state.blocked) return state to PinCheck.Blocked
    if (now < state.lockedUntil) return state to PinCheck.Locked(state.lockedUntil)
    if (ok()) return PinState() to PinCheck.Ok
    val fails = state.fails + 1
    return when {
        canBlock && fails >= PIN_FAILS_BEFORE_BLOCK -> PinState(fails, 0, blocked = true) to PinCheck.Blocked
        canBlock && fails % MAX_PIN_FAILS == 0 -> PinState(fails, now + PIN_LOCK_MS) to PinCheck.Locked(now + PIN_LOCK_MS)
        !canBlock && fails >= MAX_PIN_FAILS -> (now + adminLockMs(fails)).let { PinState(fails, it) to PinCheck.Locked(it) }
        else -> PinState(fails, 0) to PinCheck.Wrong(MAX_PIN_FAILS - fails % MAX_PIN_FAILS)
    }
}

/** « 45 s », « 2 min 30 s », « 1 h » : durée lisible pour les blocages. */
fun formatDuration(ms: Long): String {
    val s = ((ms + 999) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min" + if (s % 60 != 0L) " ${s % 60} s" else ""
        else -> "${s / 3600} h" + if (s % 3600 >= 60) " ${s % 3600 / 60} min" else ""
    }
}
