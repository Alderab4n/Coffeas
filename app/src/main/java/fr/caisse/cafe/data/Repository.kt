package fr.caisse.cafe.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File

private class Db(context: Context) : SQLiteOpenHelper(context, "caisse.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE clients(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                pin_hash TEXT NOT NULL,
                balance INTEGER NOT NULL DEFAULT 0,
                active INTEGER NOT NULL DEFAULT 1,
                image TEXT)"""
        )
        db.execSQL(
            """CREATE TABLE products(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                price INTEGER NOT NULL,
                emoji TEXT NOT NULL DEFAULT '',
                active INTEGER NOT NULL DEFAULT 1,
                position INTEGER NOT NULL DEFAULT 0,
                image TEXT,
                stock INTEGER,
                low_stock INTEGER NOT NULL DEFAULT 3)"""
        )
        db.execSQL(
            """CREATE TABLE txns(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                client_id INTEGER NOT NULL,
                client_name TEXT NOT NULL,
                kind TEXT NOT NULL,
                product_id INTEGER,
                product_name TEXT,
                qty INTEGER NOT NULL DEFAULT 0,
                amount INTEGER NOT NULL,
                method TEXT,
                note TEXT,
                ts INTEGER NOT NULL,
                cancelled INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL("CREATE INDEX idx_txns_ts ON txns(ts)")
        db.execSQL("CREATE INDEX idx_txns_client ON txns(client_id)")
        db.execSQL("CREATE TABLE settings(key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        createV3Tables(db)

        listOf(
            Triple("Café", 50L, "☕"),
            Triple("Thé", 50L, "🍵"),
            Triple("Chocolat chaud", 80L, "🍫"),
            Triple("Boisson fraîche", 100L, "🥤"),
            Triple("Snack", 100L, "🍪"),
        ).forEachIndexed { i, (name, price, emoji) ->
            db.insert("products", null, ContentValues().apply {
                put("name", name); put("price", price); put("emoji", emoji); put("position", i)
            })
        }
    }

    private fun createV3Tables(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE stock_moves(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                product_id INTEGER NOT NULL,
                product_name TEXT NOT NULL,
                delta INTEGER NOT NULL,
                reason TEXT NOT NULL,
                ts INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE badges(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                emoji TEXT NOT NULL DEFAULT '',
                image TEXT,
                description TEXT NOT NULL DEFAULT '',
                rule_type TEXT NOT NULL,
                rule_value INTEGER NOT NULL DEFAULT 0,
                rule_product_id INTEGER)"""
        )
        db.execSQL(
            """CREATE TABLE client_badges(
                client_id INTEGER NOT NULL,
                badge_id INTEGER NOT NULL,
                ts INTEGER NOT NULL,
                manual INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(client_id, badge_id))"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE clients ADD COLUMN image TEXT")
            db.execSQL("ALTER TABLE products ADD COLUMN image TEXT")
            // Le code admin passe de 4 à 6 chiffres : retour au code par défaut.
            db.execSQL("DELETE FROM settings WHERE key='admin_pin'")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE products ADD COLUMN stock INTEGER")
            db.execSQL("ALTER TABLE products ADD COLUMN low_stock INTEGER NOT NULL DEFAULT 3")
            createV3Tables(db)
        }
    }
}

private data class TxnRow(
    val clientId: Long, val amount: Long, val cancelled: Boolean, val kind: String, val productId: Long?, val qty: Int,
)

class Repository(context: Context) {
    private val helper = Db(context.applicationContext)
    private val db: SQLiteDatabase get() = helper.writableDatabase

    private inline fun <T> tx(block: SQLiteDatabase.() -> T): T {
        val d = db
        d.beginTransaction()
        try {
            val r = d.block()
            d.setTransactionSuccessful()
            return r
        } finally {
            d.endTransaction()
        }
    }

    private fun args(vararg a: Any?): Array<String?> = a.map { it?.toString() }.toTypedArray()

    private fun Cursor.str(i: Int): String? = if (isNull(i)) null else getString(i)

    private fun SQLiteDatabase.scalar(sql: String, vararg a: Any?): Long =
        rawQuery(sql, args(*a)).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else 0L }

    // ---------- Réglages ----------

    private fun setting(key: String, default: String): String =
        db.rawQuery("SELECT value FROM settings WHERE key=?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) else default
        }

    private fun setSetting(key: String, value: String) {
        db.insertWithOnConflict("settings", null, ContentValues().apply {
            put("key", key); put("value", value)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Découvert autorisé en centimes (0 = solde négatif interdit). */
    var overdraftLimit: Long
        get() = setting("overdraft_limit", "0").toLongOrNull() ?: 0L
        set(v) = setSetting("overdraft_limit", v.coerceAtLeast(0).toString())

    fun checkAdminPin(pin: String) = setting("admin_pin", hashPin(DEFAULT_ADMIN_PIN)) == hashPin(pin)
    fun setAdminPin(pin: String) = setSetting("admin_pin", hashPin(pin))
    fun isDefaultAdminPin() = setting("admin_pin", hashPin(DEFAULT_ADMIN_PIN)) == hashPin(DEFAULT_ADMIN_PIN)

    fun appearance(): Appearance {
        val d = Appearance()
        return Appearance(
            name = setting("app_name", d.name),
            iconEmoji = setting("icon_emoji", d.iconEmoji),
            iconImage = setting("icon_image", "").ifEmpty { null },
            bgColor = setting("bg_color", "").toLongOrNull(),
            bgImage = setting("bg_image", "").ifEmpty { null },
        )
    }

    fun saveAppearance(a: Appearance) = tx {
        setSetting("app_name", a.name)
        setSetting("icon_emoji", a.iconEmoji)
        setSetting("icon_image", a.iconImage ?: "")
        setSetting("bg_color", a.bgColor?.toString() ?: "")
        setSetting("bg_image", a.bgImage ?: "")
    }

    // ---------- Comptes ----------

    private fun Cursor.toClient() = Client(getLong(0), getString(1), getLong(2), getInt(3) == 1, str(4))

    fun clients(includeInactive: Boolean = false): List<Client> =
        db.rawQuery(
            "SELECT id,name,balance,active,image FROM clients " +
                (if (includeInactive) "" else "WHERE active=1 ") +
                "ORDER BY name COLLATE NOCASE", null
        ).use { c -> buildList { while (c.moveToNext()) add(c.toClient()) } }

    private fun SQLiteDatabase.client(id: Long): Client? =
        rawQuery("SELECT id,name,balance,active,image FROM clients WHERE id=?", args(id)).use {
            if (it.moveToFirst()) it.toClient() else null
        }

    fun checkClientPin(id: Long, pin: String): Boolean =
        db.rawQuery("SELECT pin_hash FROM clients WHERE id=? AND active=1", args(id)).use {
            it.moveToFirst() && it.getString(0) == hashPin(pin)
        }

    fun addClient(name: String, pin: String, initialBalance: Long, image: String?): Long = tx {
        val id = insert("clients", null, ContentValues().apply {
            put("name", name); put("pin_hash", hashPin(pin)); put("balance", 0); put("image", image)
        })
        if (initialBalance != 0L) moveMoney(id, initialBalance, "Solde initial", null)
        evaluateIn(id)
        id
    }

    fun updateClient(id: Long, name: String, newPin: String?, image: String?) {
        db.update("clients", ContentValues().apply {
            put("name", name)
            put("image", image)
            if (newPin != null) put("pin_hash", hashPin(newPin))
        }, "id=?", args(id))
    }

    /** Le compte disparaît de la tablette mais son historique est conservé. */
    fun deactivateClient(id: Long) {
        db.update("clients", ContentValues().apply { put("active", 0) }, "id=?", args(id))
    }

    /** Recharge (espèces/virement) ou correction (montant positif ou négatif). */
    fun addMoney(clientId: Long, amount: Long, method: String, note: String?) = tx {
        moveMoney(clientId, amount, method, note)
        evaluateIn(clientId)
    }

    private fun SQLiteDatabase.moveMoney(clientId: Long, amount: Long, method: String, note: String?) {
        val c = client(clientId) ?: return
        insert("txns", null, ContentValues().apply {
            put("client_id", clientId)
            put("client_name", c.name)
            put("kind", if (method == "Correction") Kind.AJUST else Kind.RECHARGE)
            put("amount", amount)
            put("method", method)
            put("note", note)
            put("ts", System.currentTimeMillis())
        })
        execSQL("UPDATE clients SET balance=balance+? WHERE id=?", arrayOf(amount, clientId))
    }

    // ---------- Produits & stocks ----------

    fun products(includeInactive: Boolean = false): List<Product> =
        db.rawQuery(
            "SELECT id,name,price,emoji,active,position,image,stock,low_stock FROM products " +
                (if (includeInactive) "" else "WHERE active=1 ") +
                "ORDER BY position, name COLLATE NOCASE", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Product(
                        c.getLong(0), c.getString(1), c.getLong(2), c.getString(3), c.getInt(4) == 1, c.getInt(5),
                        c.str(6), if (c.isNull(7)) null else c.getInt(7), c.getInt(8),
                    )
                )
            }
        }

    fun saveProduct(id: Long?, name: String, price: Long, emoji: String, active: Boolean, image: String?) {
        val v = ContentValues().apply {
            put("name", name); put("price", price); put("emoji", emoji); put("active", if (active) 1 else 0)
            put("image", image)
        }
        if (id == null) {
            val next = db.rawQuery("SELECT COALESCE(MAX(position),0)+1 FROM products", null)
                .use { it.moveToFirst(); it.getInt(0) }
            v.put("position", next)
            db.insert("products", null, v)
        } else {
            db.update("products", v, "id=?", args(id))
        }
    }

    private fun SQLiteDatabase.logStock(productId: Long, delta: Int, reason: String) {
        val name = rawQuery("SELECT name FROM products WHERE id=?", args(productId)).use {
            if (it.moveToFirst()) it.getString(0) else "?"
        }
        insert("stock_moves", null, ContentValues().apply {
            put("product_id", productId); put("product_name", name); put("delta", delta)
            put("reason", reason); put("ts", System.currentTimeMillis())
        })
    }

    /** Ajoute [qty] unités au stock (réapprovisionnement). */
    fun restock(productId: Long, qty: Int, reason: String) = tx {
        execSQL("UPDATE products SET stock=COALESCE(stock,0)+? WHERE id=?", arrayOf(qty, productId))
        logStock(productId, qty, reason)
    }

    /** Fixe le stock exact (inventaire). [value] null = ne plus suivre le stock. */
    fun setStock(productId: Long, value: Int?, lowStock: Int) = tx {
        val old = rawQuery("SELECT stock FROM products WHERE id=?", args(productId)).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getInt(0) else null
        }
        update("products", ContentValues().apply {
            if (value == null) putNull("stock") else put("stock", value)
            put("low_stock", lowStock.coerceAtLeast(0))
        }, "id=?", args(productId))
        if (value != null && value != old) logStock(productId, value - (old ?: 0), "Inventaire")
    }

    fun stockMoves(limit: Int = 50): List<StockMove> =
        db.rawQuery("SELECT id,product_name,delta,reason,ts FROM stock_moves ORDER BY ts DESC, id DESC LIMIT $limit", null)
            .use { c -> buildList { while (c.moveToNext()) add(StockMove(c.getLong(0), c.getString(1), c.getInt(2), c.getString(3), c.getLong(4))) } }

    // ---------- Consommation ----------

    /** Débite le compte et le stock de façon atomique. [items] = id produit -> quantité. */
    fun consume(clientId: Long, items: Map<Long, Int>): ConsumeResult = tx {
        val c = client(clientId) ?: return@tx ConsumeResult.Error
        if (!c.active) return@tx ConsumeResult.Error
        val prods = products(includeInactive = true).associateBy { it.id }
        val lines = items.filter { it.value > 0 }.mapNotNull { (pid, q) -> prods[pid]?.let { it to q } }
        if (lines.isEmpty()) return@tx ConsumeResult.Error
        for ((p, q) in lines) {
            val s = p.stock
            if (s != null && q > s) return@tx ConsumeResult.OutOfStock(p.name, s.coerceAtLeast(0))
        }
        val total = lines.sumOf { (p, q) -> p.price * q }
        if (c.balance - total < -overdraftLimit) return@tx ConsumeResult.Insufficient(c.balance)
        val now = System.currentTimeMillis()
        lines.forEach { (p, q) ->
            insert("txns", null, ContentValues().apply {
                put("client_id", clientId)
                put("client_name", c.name)
                put("kind", Kind.CONSO)
                put("product_id", p.id)
                put("product_name", p.name)
                put("qty", q)
                put("amount", -p.price * q)
                put("ts", now)
            })
            execSQL("UPDATE products SET stock=stock-? WHERE id=? AND stock IS NOT NULL", arrayOf(q, p.id))
        }
        execSQL("UPDATE clients SET balance=balance-? WHERE id=?", arrayOf(total, clientId))
        ConsumeResult.Ok(c.balance - total, evaluateIn(clientId))
    }

    /** Annule une opération : le solde (et le stock pour une consommation) est remis comme avant. */
    fun cancel(txnId: Long): Boolean = tx {
        val row = rawQuery("SELECT client_id, amount, cancelled, kind, product_id, qty FROM txns WHERE id=?", args(txnId)).use {
            if (it.moveToFirst()) TxnRow(
                it.getLong(0), it.getLong(1), it.getInt(2) == 1, it.getString(3),
                if (it.isNull(4)) null else it.getLong(4), it.getInt(5),
            ) else null
        } ?: return@tx false
        if (row.cancelled) return@tx false
        execSQL("UPDATE txns SET cancelled=1 WHERE id=?", arrayOf(txnId))
        execSQL("UPDATE clients SET balance=balance-? WHERE id=?", arrayOf(row.amount, row.clientId))
        if (row.kind == Kind.CONSO && row.productId != null) {
            execSQL("UPDATE products SET stock=stock+? WHERE id=? AND stock IS NOT NULL", arrayOf(row.qty, row.productId))
        }
        true
    }

    // ---------- Badges ----------

    private val badgeCols = "b.id,b.name,b.emoji,b.image,b.description,b.rule_type,b.rule_value,b.rule_product_id"

    private fun Cursor.toBadge() = Badge(
        getLong(0), getString(1), getString(2), str(3), getString(4), getString(5), getLong(6),
        if (isNull(7)) null else getLong(7),
    )

    fun badges(): List<Badge> =
        db.rawQuery("SELECT $badgeCols FROM badges b ORDER BY b.name COLLATE NOCASE", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.toBadge()) } }

    /** Crée (id = 0) ou modifie un badge, puis l'attribue à ceux qui remplissent déjà la condition. */
    fun saveBadge(b: Badge) = tx {
        val v = ContentValues().apply {
            put("name", b.name); put("emoji", b.emoji); put("image", b.image); put("description", b.description)
            put("rule_type", b.ruleType); put("rule_value", b.ruleValue)
            if (b.ruleProductId == null) putNull("rule_product_id") else put("rule_product_id", b.ruleProductId)
        }
        if (b.id == 0L) insert("badges", null, v) else update("badges", v, "id=?", args(b.id))
        clients().forEach { evaluateIn(it.id) }
    }

    fun deleteBadge(id: Long) = tx {
        delete("client_badges", "badge_id=?", args(id))
        delete("badges", "id=?", args(id))
    }

    fun clientBadges(clientId: Long): List<EarnedBadge> =
        db.rawQuery(
            "SELECT $badgeCols, cb.ts, cb.manual FROM client_badges cb JOIN badges b ON b.id=cb.badge_id " +
                "WHERE cb.client_id=? ORDER BY cb.ts DESC", args(clientId)
        ).use { c -> buildList { while (c.moveToNext()) add(EarnedBadge(c.toBadge(), c.getLong(8), c.getInt(9) == 1)) } }

    fun badgeHolders(badgeId: Long): Set<Long> =
        db.rawQuery("SELECT client_id FROM client_badges WHERE badge_id=?", args(badgeId))
            .use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }

    /** Nombre de collègues (actifs) possédant chaque badge. */
    fun badgeHolderCounts(): Map<Long, Int> =
        db.rawQuery(
            "SELECT cb.badge_id, COUNT(*) FROM client_badges cb JOIN clients c ON c.id=cb.client_id " +
                "WHERE c.active=1 GROUP BY cb.badge_id", null
        ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) } }

    fun setAward(clientId: Long, badgeId: Long, awarded: Boolean) {
        if (awarded) {
            db.insertWithOnConflict("client_badges", null, ContentValues().apply {
                put("client_id", clientId); put("badge_id", badgeId)
                put("ts", System.currentTimeMillis()); put("manual", 1)
            }, SQLiteDatabase.CONFLICT_IGNORE)
        } else {
            db.delete("client_badges", "client_id=? AND badge_id=?", args(clientId, badgeId))
        }
    }

    /** Valeur actuelle de la condition du badge pour ce collègue. */
    private fun SQLiteDatabase.metric(clientId: Long, b: Badge): Long = when (b.ruleType) {
        Rule.CONSO_COUNT -> scalar(
            "SELECT SUM(qty) FROM txns WHERE client_id=? AND kind=? AND cancelled=0", clientId, Kind.CONSO
        )
        Rule.PRODUCT_COUNT -> scalar(
            "SELECT SUM(qty) FROM txns WHERE client_id=? AND kind=? AND cancelled=0 AND product_id=?",
            clientId, Kind.CONSO, b.ruleProductId ?: -1
        )
        Rule.SPENT -> scalar(
            "SELECT SUM(-amount) FROM txns WHERE client_id=? AND kind=? AND cancelled=0", clientId, Kind.CONSO
        )
        Rule.RECHARGED -> scalar(
            "SELECT SUM(amount) FROM txns WHERE client_id=? AND kind=? AND cancelled=0", clientId, Kind.RECHARGE
        )
        else -> 0L
    }

    /** Attribue les badges automatiques nouvellement gagnés et les renvoie. */
    private fun SQLiteDatabase.evaluateIn(clientId: Long): List<Badge> {
        val have = rawQuery("SELECT badge_id FROM client_badges WHERE client_id=?", args(clientId))
            .use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }
        val now = System.currentTimeMillis()
        return badges()
            .filter { it.automatic && it.ruleValue > 0 && it.id !in have && metric(clientId, it) >= it.ruleValue }
            .onEach {
                insert("client_badges", null, ContentValues().apply {
                    put("client_id", clientId); put("badge_id", it.id); put("ts", now); put("manual", 0)
                })
            }
    }

    /** Progression vers les badges automatiques pas encore gagnés. */
    fun badgeProgress(clientId: Long): List<BadgeProgress> {
        val have = clientBadges(clientId).map { it.badge.id }.toSet()
        return badges().filter { it.automatic && it.ruleValue > 0 && it.id !in have }
            .map { BadgeProgress(it, db.metric(clientId, it)) }
            .sortedByDescending { it.current.toDouble() / it.badge.ruleValue }
    }

    // ---------- Historique & bilan ----------

    fun history(clientId: Long?, limit: Int = 1000, kind: String? = null): List<Txn> {
        val cond = mutableListOf<String>()
        val a = mutableListOf<Any?>()
        if (clientId != null) { cond += "client_id=?"; a += clientId }
        if (kind != null) { cond += "kind=? AND cancelled=0"; a += kind }
        val where = if (cond.isEmpty()) "" else "WHERE " + cond.joinToString(" AND ")
        return db.rawQuery(
            "SELECT id,client_id,client_name,kind,product_name,qty,amount,method,note,ts,cancelled " +
                "FROM txns $where ORDER BY ts DESC, id DESC LIMIT $limit", if (a.isEmpty()) null else args(*a.toTypedArray())
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Txn(
                        id = c.getLong(0), clientId = c.getLong(1), clientName = c.getString(2),
                        kind = c.getString(3), productName = c.getString(4), qty = c.getInt(5),
                        amount = c.getLong(6), method = c.getString(7), note = c.getString(8),
                        ts = c.getLong(9), cancelled = c.getInt(10) == 1,
                    )
                )
            }
        }
    }

    fun stats(from: Long): Stats {
        val products = db.rawQuery(
            "SELECT product_name, SUM(qty), SUM(-amount) FROM txns " +
                "WHERE kind=? AND cancelled=0 AND ts>=? GROUP BY product_name ORDER BY 2 DESC",
            args(Kind.CONSO, from)
        ).use { c -> buildList { while (c.moveToNext()) add(ProductStat(c.getString(0) ?: "?", c.getInt(1), c.getLong(2))) } }
        val recharges = db.scalar(
            "SELECT SUM(amount) FROM txns WHERE kind=? AND cancelled=0 AND ts>=?", Kind.RECHARGE, from
        )
        val active = clients()
        return Stats(
            products = products,
            totalConso = products.sumOf { it.total },
            totalRecharges = recharges,
            totalBalances = active.sumOf { it.balance },
            negativeClients = active.filter { it.balance < 0 },
        )
    }

    /** Export CSV (séparateur « ; » pour Excel en français). */
    fun exportCsv(dir: File): File {
        dir.mkdirs()
        val f = File(dir, "historique-caisse.csv")
        fun esc(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
        f.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write("﻿")
            w.write("Date;Compte;Type;Produit;Quantité;Montant (€);Moyen;Note;Annulée\n")
            history(null, Int.MAX_VALUE).forEach { t ->
                w.write(
                    listOf(
                        esc(formatDate(t.ts)), esc(t.clientName), esc(t.kind), esc(t.productName),
                        if (t.kind == Kind.CONSO) t.qty.toString() else "",
                        plainMoney(t.amount), esc(t.method), esc(t.note), if (t.cancelled) "oui" else "",
                    ).joinToString(";") + "\n"
                )
            }
        }
        return f
    }
}
