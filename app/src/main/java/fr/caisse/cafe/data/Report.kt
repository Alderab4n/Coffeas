package fr.caisse.cafe.data

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.File

/** Écrit du texte en colonnes sur des pages A4, avec saut de page automatique. */
private class PdfWriter {
    val doc = PdfDocument()
    private val w = 595
    private val h = 842
    private val margin = 40f
    private var page: PdfDocument.Page? = null
    private var y = 0f
    private var n = 0
    private val paint = Paint().apply { isAntiAlias = true }

    init { newPage() }

    private fun newPage() {
        page?.let { doc.finishPage(it) }
        n++
        page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, n).create())
        y = margin
        paint.apply { textSize = 8f; color = Color.GRAY; typeface = Typeface.DEFAULT }
        page!!.canvas.drawText("Page $n", w - margin - 30f, h - 20f, paint)
    }

    private fun ensure(space: Float) { if (y + space > h - margin) newPage() }

    private fun fit(s: String, width: Float): String {
        if (paint.measureText(s) <= width) return s
        var t = s
        while (t.isNotEmpty() && paint.measureText("$t…") > width) t = t.dropLast(1)
        return "$t…"
    }

    fun title(s: String) = line(s, 18f, bold = true, gap = 8f)
    fun heading(s: String) { y += 10f; line(s, 13f, bold = true, gap = 4f) }
    fun text(s: String, color: Int = Color.BLACK) = line(s, 10f, color = color)

    // ensure() avant de régler le pinceau : une nouvelle page le change (numéro de page en petit gris).
    private fun line(s: String, size: Float, bold: Boolean = false, color: Int = Color.BLACK, gap: Float = 2f) {
        ensure(size + gap)
        paint.apply { textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
        y += size
        page!!.canvas.drawText(fit(s, w - 2 * margin), margin, y, paint)
        y += gap
    }

    /** Une ligne de tableau : [cols] avec des largeurs relatives [weights] ; les [left] premières colonnes à gauche, les autres à droite. */
    fun row(cols: List<String>, weights: List<Float>, bold: Boolean = false, color: Int = Color.BLACK, left: Int = 1) {
        ensure(14f)
        paint.apply { textSize = 10f; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
        y += 12f
        val unit = (w - 2 * margin) / weights.sum()
        var x = margin
        cols.forEachIndexed { i, c ->
            val cw = weights[i] * unit
            val t = fit(c, cw - 6f)
            val tx = if (i < left) x else x + cw - paint.measureText(t)
            page!!.canvas.drawText(t, tx, y, paint)
            x += cw
        }
        y += 2f
    }

    fun save(f: File): File {
        page?.let { doc.finishPage(it) }
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }
}

private val RED = Color.rgb(198, 40, 40)

/**
 * Rapport PDF d'un mois ([from] inclus, [to] exclu), sur le modèle de l'ancienne feuille Excel :
 * chiffres globaux, situation de chaque personne, contrôle du frigo, détail des consommations, stock.
 */
fun Repository.exportPdf(dir: File, from: Long, to: Long, monthLabel: String): File {
    val now = System.currentTimeMillis()
    val end = minOf(to, now)
    val products = products(includeInactive = true)
    val byName = products.associateBy { it.name }
    val stats = stats(from, to)
    val losses = inventoryLosses(from, to)
    val stockEnd = stockAt(end)
    val accounts = accountsForPeriod(from, to)
    val current = clients(includeInactive = true).associate { it.name to it.balance }
    val pdf = PdfWriter()
    val w2 = listOf(3f, 1f)

    pdf.title("${appearance().name} : $monthLabel")
    pdf.text("Généré le ${formatDate(now)}" + if (to > now) " · mois en cours, chiffres arrêtés à aujourd'hui" else "", Color.DKGRAY)

    val profit = profit(from, to)
    val lossValue = losses.sumOf { m -> -m.delta * (byName[m.productName]?.price ?: 0L) }
    val stockValue = products.sumOf { p -> (stockEnd[p.id] ?: 0).coerceAtLeast(0) * p.price }
    val cash = cashBalance(to)
    val balances = accounts.sumOf { it.balanceAtEnd }
    val debts = accounts.filter { it.balanceAtEnd < 0 }.sumOf { it.balanceAtEnd }

    pdf.heading("Chiffres globaux")
    pdf.row(listOf("Versements reçus dans le mois", formatMoney(stats.totalRecharges)), w2)
    pdf.row(listOf("Consommé dans le mois", formatMoney(stats.totalConso)), w2)
    pdf.row(listOf("Courses dans le mois (sorties de caisse)", formatMoney(-cashMoves(from, to).filter { !it.cancelled && it.kind == Cash.COURSES }.sumOf { it.amount })), w2)
    pdf.row(listOf("Bénéfice net du mois (détail ci-dessous)", formatMoney(profit.net)), w2, bold = true, color = if (profit.net < 0) RED else Color.BLACK)
    pdf.row(listOf("Solde de caisse en fin de mois", formatMoney(cash)), w2, bold = true)
    pdf.row(listOf("Valeur du stock en fin de mois (prix de vente)", formatMoney(stockValue)), w2)
    pdf.row(listOf("Total des soldes des comptes en fin de mois", formatMoney(balances)), w2)
    pdf.row(listOf("dont comptes à découvert", formatMoney(debts)), w2, color = if (debts < 0) RED else Color.BLACK)
    pdf.row(
        listOf("Disparu du frigo aux inventaires du mois", "${-losses.sumOf { it.delta }} u. (${formatMoney(lossValue)})"),
        w2, bold = losses.isNotEmpty(), color = if (losses.isEmpty()) Color.BLACK else RED,
    )

    pdf.heading("Bénéfices")
    pdf.row(listOf("Ventes", formatMoney(profit.sales)), w2)
    pdf.row(listOf("− Coût des produits vendus (prix d'achat réels, PEPS)", formatMoney(profit.cost)), w2)
    pdf.row(listOf("= Marge", formatMoney(profit.margin)), w2, bold = true)
    pdf.row(listOf("± Écarts d'inventaire au prix d'achat (− = disparu du frigo)", formatSigned(-profit.inventoryLoss)), w2)
    pdf.row(listOf("± Écarts de recomptage de la caisse", formatMoney(profit.cashGap)), w2)
    pdf.row(listOf("= Bénéfice net", formatMoney(profit.net)), w2, bold = true, color = if (profit.net < 0) RED else Color.BLACK)
    if (profit.salesWithoutCost > 0) pdf.text("${formatMoney(profit.salesWithoutCost)} de ventes sans coût d'achat connu : leur marge est surestimée.", RED)

    pdf.heading("Situation de chaque personne")
    val wa = listOf(2.2f, 1f, 1f, 1.1f, 1.1f, 1f)
    pdf.row(listOf("Nom", "Versé", "Consommé", "Solde fin mois", "Solde actuel", "Statut"), wa, bold = true)
    accounts.filter { it.paid != 0L || it.consumed != 0L || it.balanceAtEnd != 0L }.forEach { a ->
        val now2 = current[a.name] ?: a.balanceAtEnd
        pdf.row(
            listOf(a.name, formatMoney(a.paid), formatMoney(a.consumed), formatMoney(a.balanceAtEnd), formatMoney(now2), if (now2 < 0) "Doit ${formatMoney(-now2)}" else "À jour"),
            wa, color = if (now2 < 0) RED else Color.BLACK,
        )
    }
    pdf.row(
        listOf("Total", formatMoney(accounts.sumOf { it.paid }), formatMoney(accounts.sumOf { it.consumed }), formatMoney(balances), formatMoney(current.values.sum()), ""),
        wa, bold = true,
    )

    val tol = tolerance
    pdf.heading("Caisse et recomptages")
    val cashList = cashMoves(from, to).filter { !it.cancelled }.reversed()
    pdf.row(listOf("Solde de caisse au début du mois", formatMoney(cashBalance(from))), w2)
    if (cashList.isEmpty()) pdf.text("Aucun mouvement de caisse ce mois-ci.")
    cashList.forEach { m ->
        val label = if (m.kind == Cash.RECOMPTAGE) {
            val ok = kotlin.math.abs(m.amount) < tol
            "Recomptage : ${formatMoney(m.counted ?: 0)} comptés, écart ${formatMoney(m.amount)} (${if (ok) "OK" else "à vérifier"})"
        } else if (m.kind == Cash.INITIAL && m.counted != null) "Montant de départ : ${formatMoney(m.counted)} comptés"
        else m.kind + (m.note?.let { " · $it" } ?: "")
        pdf.row(
            listOf("${formatDate(m.ts)}  $label", formatMoney(m.amount)), listOf(3f, 1f),
            color = if (m.kind == Cash.RECOMPTAGE && kotlin.math.abs(m.amount) >= tol) RED else Color.BLACK,
        )
    }
    pdf.row(listOf("Solde de caisse en fin de mois", formatMoney(cash)), w2, bold = true)

    pdf.heading("Contrôle du frigo")
    pdf.text(
        "Écart des inventaires du mois : ${formatMoney(-lossValue)} · " + if (lossValue < tol) "OK (tolérance ${formatMoney(tol)})" else "à vérifier (tolérance ${formatMoney(tol)})",
        if (lossValue < tol) Color.BLACK else RED,
    )
    if (losses.isEmpty()) pdf.text("Aucun écart négatif aux inventaires du mois : le stock compté correspond à ce qui a été déclaré.")
    else {
        pdf.text("Stock compté inférieur au stock théorique : ces unités sont sorties sans être déclarées.", RED)
        pdf.row(listOf("Date", "Produit", "Unités", "Valeur"), listOf(1.3f, 2f, 0.8f, 1f), bold = true)
        losses.forEach { m ->
            pdf.row(
                listOf(formatDate(m.ts), m.productName, "${m.delta}", formatMoney(-m.delta * (byName[m.productName]?.price ?: 0L))),
                listOf(1.3f, 2f, 0.8f, 1f), color = RED,
            )
        }
    }

    pdf.heading("Consommation par produit")
    pdf.row(listOf("Produit", "Quantité", "Ventes", "Coût", "Marge"), listOf(2f, 0.8f, 1f, 1f, 1f), bold = true)
    if (stats.products.isEmpty()) pdf.text("Rien de consommé ce mois-ci.")
    stats.products.forEach { p ->
        val c = p.cost
        pdf.row(
            listOf(p.name, "${p.qty}", formatMoney(p.total), c?.let { formatMoney(it) } ?: "?", c?.let { formatMoney(p.total - it) } ?: "?"),
            listOf(2f, 0.8f, 1f, 1f, 1f),
        )
    }

    pdf.heading("Ce que chacun a pris")
    val perClient = consoByClient(from, to).groupBy { it.clientName }
    if (perClient.isEmpty()) pdf.text("Rien de consommé ce mois-ci.")
    perClient.forEach { (name, rows) ->
        pdf.row(listOf(name, "${rows.sumOf { it.qty }} produit(s)", formatMoney(rows.sumOf { it.total })), listOf(2.5f, 1f, 1f), bold = true)
        rows.forEach { r -> pdf.row(listOf("    ${r.productName}", "× ${r.qty}", formatMoney(r.total)), listOf(2.5f, 1f, 1f)) }
    }

    pdf.heading("Stock en fin de mois")
    products.filter { it.id in stockEnd }.forEach { p ->
        val s = stockEnd[p.id] ?: 0
        val low = s <= p.lowStock
        pdf.row(listOf(p.name, "$s", formatMoney(s.coerceAtLeast(0) * p.price), if (s <= 0) "épuisé" else if (low) "à racheter" else "ok"), listOf(2.2f, 0.7f, 1f, 1f), color = if (low) RED else Color.BLACK)
    }

    pdf.heading("Mouvements de stock du mois")
    val moves = stockMoves(Int.MAX_VALUE, from, to).reversed()
    if (moves.isEmpty()) pdf.text("Aucun mouvement ce mois-ci.")
    moves.forEach { m -> pdf.row(listOf("${formatDate(m.ts)}  ${m.productName}", m.reason, (if (m.delta > 0) "+" else "") + m.delta), listOf(2.5f, 1.2f, 0.6f)) }

    val prices = priceChangesSince(from, to)
    if (prices.isNotEmpty()) {
        pdf.heading("Changements de prix du mois")
        prices.forEach { c ->
            pdf.row(listOf("${formatDate(c.ts)}  ${c.productName}", c.oldPrice?.let { formatMoney(it) } ?: "création", formatMoney(c.newPrice)), listOf(2.5f, 1f, 1f))
        }
    }

    log(ADMIN, "Rapport mensuel exporté", monthLabel)
    dir.mkdirs()
    return pdf.save(File(dir, "rapport-caisse-${monthLabel.replace(' ', '-')}.pdf"))
}

/** PDF d'une liste (par exemple l'historique affiché) : un titre, une ligne d'en-tête, puis une ligne par élément. */
fun Repository.exportListPdf(
    dir: File, fileName: String, title: String, header: List<String>, rows: List<List<String>>,
    weights: List<Float> = listOf(1.3f, 1.4f, 3f, 1f), left: Int = 3,
): File {
    val pdf = PdfWriter()
    pdf.title(title)
    pdf.text("${appearance().name} · généré le ${formatDate(System.currentTimeMillis())} · ${rows.size} ligne(s)", Color.DKGRAY)
    pdf.row(header, weights, bold = true, left = left)
    rows.forEach { pdf.row(it, weights, left = left) }
    log(ADMIN, "Export PDF", title)
    dir.mkdirs()
    return pdf.save(File(dir, "$fileName.pdf"))
}
