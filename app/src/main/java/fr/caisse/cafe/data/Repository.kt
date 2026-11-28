package fr.caisse.cafe.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val DB_NAME = "caisse.db"
private const val DB_VERSION = 5

private class Db(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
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
        upgradeTo4(db)
        upgradeTo5(db)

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
        if (oldVersion < 4) upgradeTo4(db)
        if (oldVersion < 5) upgradeTo5(db)
    }

    /** v5 : coût moyen pondéré, coût mémorisé à la vente, caisse d'espèces, libellés de ticket appris. */
    private fun upgradeTo5(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE products ADD COLUMN avg_cost INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE products SET avg_cost=COALESCE((SELECT CAST(ROUND(AVG(cost)) AS INTEGER) FROM product_refs r WHERE r.product_id=products.id),0)")
        db.execSQL("ALTER TABLE txns ADD COLUMN unit_cost INTEGER")
        db.execSQL("ALTER TABLE product_refs ADD COLUMN buy_count INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            """CREATE TABLE cash_moves(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                kind TEXT NOT NULL,
                amount INTEGER NOT NULL,
                counted INTEGER,
                note TEXT,
                txn_id INTEGER,
                ts INTEGER NOT NULL,
                cancelled INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL("CREATE INDEX idx_cash_ts ON cash_moves(ts)")
        db.execSQL("CREATE TABLE ticket_labels(label TEXT PRIMARY KEY, ref_id INTEGER NOT NULL)")
    }

    /** v4 : ordre des comptes, journal des prix, références d'achat, coût d'achat des réappros. */
    private fun upgradeTo4(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE clients ADD COLUMN position INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE stock_moves ADD COLUMN unit_cost INTEGER")
        db.execSQL(
            """CREATE TABLE price_history(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                product_id INTEGER NOT NULL,
                product_name TEXT NOT NULL,
                old_price INTEGER,
                new_price INTEGER NOT NULL,
                ts INTEGER NOT NULL)"""
        )
        db.execSQL(
            """CREATE TABLE product_refs(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                product_id INTEGER NOT NULL,
                barcode TEXT,
                name TEXT NOT NULL,
                cost INTEGER NOT NULL)"""
        )
        db.execSQL("CREATE INDEX idx_refs_barcode ON product_refs(barcode)")
    }
}

private data class TxnRow(
    val clientId: Long, val amount: Long, val cancelled: Boolean, val kind: String, val productId: Long?, val qty: Int,
)

class Repository(context: Context) {
    private val appCtx = context.applicationContext
    private val helper = Db(appCtx)
    private val db: SQLiteDatabase get() = helper.writableDatabase

    // ---------- Sauvegarde complète ----------

    private val dbFile: File get() = appCtx.getDatabasePath(DB_NAME)
    private val imagesDir: File get() = File(appCtx.filesDir, "images")

    /** Sauvegarde complète dans un seul .zip : la base (comptes, produits, historique, caisse, réglages) et les photos. */
    fun exportBackup(outDir: File): File {
        outDir.mkdirs()
        val f = File(outDir, "sauvegarde-caisse-" + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.FRANCE).format(Date()) + ".zip")
        ZipOutputStream(f.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry(DB_NAME))
            dbFile.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
            imagesDir.listFiles()?.filter { it.isFile }?.forEach { img ->
                zip.putNextEntry(ZipEntry("images/${img.name}"))
                img.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return f
    }

    /**
     * Remplace toutes les données par celles d'une sauvegarde. Le fichier est d'abord extrait et vérifié ;
     * l'ancienne base est gardée en caisse-avant-import.db. Renvoie un message d'erreur, ou null si tout va bien.
     * Une sauvegarde d'une version plus ancienne est mise à niveau à la réouverture de la base.
     */
    fun importBackup(input: InputStream): String? {
        val tmp = File(appCtx.cacheDir, "import").apply { deleteRecursively(); mkdirs() }
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    val name = e.name
                    // Seuls la base et les photos sont acceptés (et aucun chemin qui sortirait du dossier).
                    val ok = name == DB_NAME || (name.startsWith("images/") && !e.isDirectory && !name.contains("..") && name.count { it == '/' } == 1)
                    if (ok) File(tmp, name).apply { parentFile?.mkdirs() }.outputStream().use { zip.copyTo(it) }
                }
            }
            val newDb = File(tmp, DB_NAME)
            val header = ByteArray(15)
            val isSqlite = newDb.exists() && newDb.inputStream().use { it.read(header) == 15 } && String(header) == "SQLite format 3"
            if (!isSqlite) return "Ce fichier n'est pas une sauvegarde de la caisse."
            val version = SQLiteDatabase.openDatabase(newDb.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
            if (version > DB_VERSION) return "Cette sauvegarde vient d'une version plus récente de l'app : mettez d'abord l'app à jour."

            helper.close() // la base sera rouverte (et mise à niveau si besoin) au prochain accès
            val previous = File(dbFile.parentFile, "caisse-avant-import.db")
            dbFile.copyTo(previous, overwrite = true)
            File(dbFile.path + "-journal").delete()
            try {
                newDb.copyTo(dbFile, overwrite = true)
            } catch (e: Exception) {
                previous.copyTo(dbFile, overwrite = true) // échec de copie : on remet l'ancienne base
                throw e
            }
            imagesDir.mkdirs()
            // shortcut: les chemins des photos sont absolus ; identiques tant que l'app garde le même identifiant (fr.caisse.cafe).
            File(tmp, "images").listFiles()?.forEach { it.copyTo(File(imagesDir, it.name), overwrite = true) }
            return null
        } catch (e: Exception) {
            return "Import impossible : ${e.message}"
        } finally {
            tmp.deleteRecursively()
        }
    }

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

    /** Découvert autorisé en centimes (5 € par défaut) ; [NO_LIMIT] = sans limite. */
    var overdraftLimit: Long
        get() = setting("overdraft_limit", "500").toLongOrNull() ?: 500L
        set(v) = setSetting("overdraft_limit", (if (v < 0) NO_LIMIT else v).toString())

    /** Tolérance d'écart en centimes (2 € par défaut) : recomptage de la caisse et contrôle du frigo. */
    var tolerance: Long
        get() = setting("tolerance", "200").toLongOrNull() ?: 200L
        set(v) = setSetting("tolerance", v.coerceAtLeast(0).toString())

    private fun adminHash() = setting("admin_pin", "")
    fun checkAdminPin(pin: String): Boolean {
        val h = adminHash()
        if (h.isEmpty()) return pin == DEFAULT_ADMIN_PIN
        if (!pinMatches(h, pin)) return false
        if ('$' !in h) setAdminPin(pin) // ancien code sans sel : re-haché avec un sel
        return true
    }
    fun setAdminPin(pin: String) = setSetting("admin_pin", newPinHash(pin))
    fun isDefaultAdminPin() = checkAdminPin(DEFAULT_ADMIN_PIN)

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
                "ORDER BY position, name COLLATE NOCASE", null
        ).use { c -> buildList { while (c.moveToNext()) add(c.toClient()) } }

    /** Ordre d'affichage choisi par l'admin (invisible pour les collègues). */
    fun setClientOrder(ids: List<Long>) = tx {
        ids.forEachIndexed { i, id -> execSQL("UPDATE clients SET position=? WHERE id=?", arrayOf(i, id)) }
    }

    fun setProductOrder(ids: List<Long>) = tx {
        ids.forEachIndexed { i, id -> execSQL("UPDATE products SET position=? WHERE id=?", arrayOf(i, id)) }
    }

    private fun SQLiteDatabase.client(id: Long): Client? =
        rawQuery("SELECT id,name,balance,active,image FROM clients WHERE id=?", args(id)).use {
            if (it.moveToFirst()) it.toClient() else null
        }

    fun checkClientPin(id: Long, pin: String): Boolean {
        val stored = db.rawQuery("SELECT pin_hash FROM clients WHERE id=? AND active=1", args(id))
            .use { if (it.moveToFirst()) it.getString(0) else null } ?: return false
        if (!pinMatches(stored, pin)) return false
        // Ancien code sans sel (avant la v5) : re-haché avec un sel à la première saisie correcte.
        if ('$' !in stored) db.update("clients", ContentValues().apply { put("pin_hash", newPinHash(pin)) }, "id=?", args(id))
        return true
    }

    fun addClient(name: String, pin: String, initialBalance: Long, image: String?): Long = tx {
        val id = insert("clients", null, ContentValues().apply {
            put("name", name); put("pin_hash", newPinHash(pin)); put("balance", 0); put("image", image)
            put("position", scalar("SELECT COALESCE(MAX(position),0)+1 FROM clients"))
        })
        if (initialBalance != 0L) moveMoney(id, initialBalance, "Solde initial", null)
        evaluateIn(id)
        id
    }

    fun updateClient(id: Long, name: String, newPin: String?, image: String?) {
        db.update("clients", ContentValues().apply {
            put("name", name)
            put("image", image)
            if (newPin != null) put("pin_hash", newPinHash(newPin))
        }, "id=?", args(id))
    }

    /** Le compte disparaît de la tablette mais son historique est conservé. */
    fun deactivateClient(id: Long) = tx {
        update("clients", ContentValues().apply { put("active", 0) }, "id=?", args(id))
        updateChampions() // un compte supprimé ne peut plus être champion
    }

    /**
     * [RECHARGE] : crédite le compte et enregistre le versement dans la caisse.
     * [CORRECTION] : ajuste le solde (montant positif ou négatif), sans mouvement de caisse.
     */
    fun addMoney(clientId: Long, amount: Long, method: String, note: String?) = tx {
        moveMoney(clientId, amount, method, note)
        evaluateIn(clientId)
    }

    private fun SQLiteDatabase.moveMoney(clientId: Long, amount: Long, method: String, note: String?) {
        val c = client(clientId) ?: return
        val txnId = insert("txns", null, ContentValues().apply {
            put("client_id", clientId)
            put("client_name", c.name)
            put("kind", if (method == "Correction") Kind.AJUST else Kind.RECHARGE)
            put("amount", amount)
            put("method", method)
            put("note", note)
            put("ts", System.currentTimeMillis())
        })
        execSQL("UPDATE clients SET balance=balance+? WHERE id=?", arrayOf(amount, clientId))
        if (method == RECHARGE) insertCash(Cash.VERSEMENT, amount, c.name, txnId)
    }

    // ---------- Caisse d'espèces ----------

    private fun SQLiteDatabase.insertCash(kind: String, amount: Long, note: String?, txnId: Long? = null, counted: Long? = null) {
        insert("cash_moves", null, ContentValues().apply {
            put("kind", kind); put("amount", amount); put("note", note); put("ts", System.currentTimeMillis())
            if (txnId != null) put("txn_id", txnId)
            if (counted != null) put("counted", counted)
        })
    }

    /** Solde initial, courses saisies à la main (montant négatif) ou remboursement (négatif). */
    fun addCash(kind: String, amount: Long, note: String?) = tx { insertCash(kind, amount, note) }

    /** Solde théorique de la caisse avant [to] (un recomptage le recale sur le montant compté). */
    fun cashBalance(to: Long = Long.MAX_VALUE): Long =
        db.scalar("SELECT SUM(amount) FROM cash_moves WHERE cancelled=0 AND ts<?", to)

    /** Recomptage : enregistre l'écart (compté − théorique) pour que le solde devienne le montant compté. Renvoie l'écart. */
    fun recount(counted: Long, note: String?): Long = tx {
        val gap = counted - scalar("SELECT SUM(amount) FROM cash_moves WHERE cancelled=0")
        insertCash(Cash.RECOMPTAGE, gap, note, counted = counted)
        gap
    }

    private fun Cursor.toCash() = CashMove(getLong(0), getString(1), getLong(2), if (isNull(3)) null else getLong(3), str(4), getLong(5), getInt(6) == 1)

    fun cashMoves(from: Long = 0L, to: Long = Long.MAX_VALUE): List<CashMove> =
        db.rawQuery("SELECT id,kind,amount,counted,note,ts,cancelled FROM cash_moves WHERE ts>=? AND ts<? ORDER BY ts DESC, id DESC", args(from, to))
            .use { c -> buildList { while (c.moveToNext()) add(c.toCash()) } }

    fun lastRecount(): CashMove? =
        db.rawQuery("SELECT id,kind,amount,counted,note,ts,cancelled FROM cash_moves WHERE kind=? AND cancelled=0 ORDER BY ts DESC, id DESC LIMIT 1", args(Cash.RECOMPTAGE))
            .use { if (it.moveToFirst()) it.toCash() else null }

    // ---------- Produits & stocks ----------

    fun products(includeInactive: Boolean = false): List<Product> =
        db.rawQuery(
            "SELECT id,name,price,emoji,active,position,image,stock,low_stock,avg_cost FROM products " +
                (if (includeInactive) "" else "WHERE active=1 ") +
                "ORDER BY position, name COLLATE NOCASE", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Product(
                        c.getLong(0), c.getString(1), c.getLong(2), c.getString(3), c.getInt(4) == 1, c.getInt(5),
                        c.str(6), if (c.isNull(7)) null else c.getInt(7), c.getInt(8), c.getLong(9),
                    )
                )
            }
        }

    /** Crée ou modifie un produit ; tout changement de prix est daté dans price_history. */
    fun saveProduct(id: Long?, name: String, price: Long, emoji: String, active: Boolean, image: String?): Long = tx {
        val v = ContentValues().apply {
            put("name", name); put("price", price); put("emoji", emoji); put("active", if (active) 1 else 0)
            put("image", image)
        }
        val old: Long?
        val pid = if (id == null) {
            v.put("position", scalar("SELECT COALESCE(MAX(position),0)+1 FROM products"))
            old = null
            insert("products", null, v)
        } else {
            old = scalar("SELECT price FROM products WHERE id=?", id)
            update("products", v, "id=?", args(id))
            id
        }
        if (old != price) insert("price_history", null, ContentValues().apply {
            put("product_id", pid); put("product_name", name); if (old == null) putNull("old_price") else put("old_price", old)
            put("new_price", price); put("ts", System.currentTimeMillis())
        })
        pid
    }

    private fun Cursor.toPriceChange() = PriceChange(getString(0), if (isNull(1)) null else getLong(1), getLong(2), getLong(3))

    fun priceHistory(productId: Long): List<PriceChange> =
        db.rawQuery("SELECT product_name,old_price,new_price,ts FROM price_history WHERE product_id=? ORDER BY ts DESC, id DESC", args(productId))
            .use { c -> buildList { while (c.moveToNext()) add(c.toPriceChange()) } }

    fun priceChangesSince(from: Long, to: Long = Long.MAX_VALUE): List<PriceChange> =
        db.rawQuery("SELECT product_name,old_price,new_price,ts FROM price_history WHERE ts>=? AND ts<? ORDER BY ts, id", args(from, to))
            .use { c -> buildList { while (c.moveToNext()) add(c.toPriceChange()) } }

    /** Date du dernier changement de prix de chaque produit. */
    fun lastPriceChanges(): Map<Long, Long> =
        db.rawQuery("SELECT product_id, MAX(ts) FROM price_history GROUP BY product_id", null)
            .use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getLong(1)) } }

    // ---------- Références d'achat (codes-barres, prix magasin) ----------

    private val refCols = "id,product_id,barcode,name,cost,buy_count"
    private fun Cursor.toRef() = ProductRef(getLong(0), getLong(1), str(2), getString(3), getLong(4), getInt(5))

    fun productRefs(productId: Long): List<ProductRef> =
        db.rawQuery("SELECT $refCols FROM product_refs WHERE product_id=? ORDER BY name COLLATE NOCASE", args(productId))
            .use { c -> buildList { while (c.moveToNext()) add(c.toRef()) } }

    /** Toutes les références, les plus achetées d'abord (suggestions des courses). */
    fun allRefs(): List<ProductRef> =
        db.rawQuery("SELECT $refCols FROM product_refs ORDER BY buy_count DESC, name COLLATE NOCASE", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.toRef()) } }

    fun refByBarcode(code: String): ProductRef? =
        db.rawQuery("SELECT $refCols FROM product_refs WHERE barcode=? LIMIT 1", args(code))
            .use { if (it.moveToFirst()) it.toRef() else null }

    /** Référence déjà associée à ce libellé de ticket, s'il a été vu lors de courses précédentes. */
    fun refForLabel(label: String): Long? =
        db.rawQuery("SELECT ref_id FROM ticket_labels WHERE label=?", args(normalizeLabel(label)))
            .use { if (it.moveToFirst()) it.getLong(0) else null }

    /** Crée ou modifie une référence ; renvoie son id. */
    fun saveRef(r: ProductRef): Long {
        val v = ContentValues().apply {
            put("product_id", r.productId); put("barcode", r.barcode?.ifBlank { null }); put("name", r.name); put("cost", r.cost)
        }
        return if (r.id == 0L) db.insert("product_refs", null, v) else { db.update("product_refs", v, "id=?", args(r.id)); r.id }
    }

    fun deleteRef(id: Long) = tx {
        delete("ticket_labels", "ref_id=?", args(id))
        delete("product_refs", "id=?", args(id))
    }

    /**
     * Valide une session de courses : stock incrémenté au coût moyen pondéré, dernier prix d'achat des
     * références mis à jour, libellés du ticket mémorisés, et dépense « Courses » sortie de la caisse ([total]).
     */
    fun commitCourses(lines: List<CourseLine>, total: Long) = tx {
        for (l in lines) {
            val refId = l.refId ?: continue
            val ref = rawQuery("SELECT $refCols FROM product_refs WHERE id=?", args(refId)).use { if (it.moveToFirst()) it.toRef() else null } ?: continue
            val unit = if (l.qty > 0) l.price / l.qty else l.price
            addStock(ref.productId, l.qty, "Courses : ${ref.name}", unit)
            execSQL("UPDATE product_refs SET cost=?, buy_count=buy_count+? WHERE id=?", arrayOf(unit, l.qty, refId))
            val label = normalizeLabel(l.label)
            if (label.isNotEmpty()) insertWithOnConflict("ticket_labels", null, ContentValues().apply {
                put("label", label); put("ref_id", refId)
            }, SQLiteDatabase.CONFLICT_REPLACE)
        }
        if (total != 0L) insertCash(Cash.COURSES, -total, "Courses (${lines.size} ligne(s))")
    }

    private fun SQLiteDatabase.logStock(productId: Long, delta: Int, reason: String, unitCost: Long? = null) {
        val name = rawQuery("SELECT name FROM products WHERE id=?", args(productId)).use {
            if (it.moveToFirst()) it.getString(0) else "?"
        }
        insert("stock_moves", null, ContentValues().apply {
            put("product_id", productId); put("product_name", name); put("delta", delta)
            put("reason", reason); put("ts", System.currentTimeMillis())
            if (unitCost != null) put("unit_cost", unitCost)
        })
    }

    /**
     * Entrée en stock. Avec un [unitCost], le coût moyen pondéré devient
     * (stock × coût moyen + qté × prix) / (stock + qté) ; sans prix, il ne change pas.
     * Un produit dont le stock n'est pas suivi ne voit que son coût moyen mis à jour.
     */
    private fun SQLiteDatabase.addStock(productId: Long, qty: Int, reason: String, unitCost: Long?) {
        val (stock, avg) = rawQuery("SELECT stock, avg_cost FROM products WHERE id=?", args(productId)).use {
            if (it.moveToFirst()) (if (it.isNull(0)) null else it.getInt(0)) to it.getLong(1) else return
        }
        if (unitCost != null && qty > 0) {
            val newAvg = weightedAverageCost(stock ?: 0, avg, qty, unitCost)
            execSQL("UPDATE products SET avg_cost=? WHERE id=?", arrayOf(newAvg, productId))
        }
        if (stock != null) {
            execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(qty, productId))
            logStock(productId, qty, reason, unitCost)
        }
    }

    /** Réappro manuel (sans prix : le coût moyen ne change pas). */
    fun restock(productId: Long, qty: Int) = tx { addStock(productId, qty, "Réappro manuel", null) }

    /**
     * Inventaire : [counted] = quantité comptée par produit. Renvoie les écarts (compté − théorique)
     * des produits qui ont changé, pour le contrôle du frigo.
     */
    fun inventory(counted: Map<Long, Int>): List<StockMove> = tx {
        val now = System.currentTimeMillis()
        counted.mapNotNull { (pid, value) ->
            val (old, name) = rawQuery("SELECT stock, name FROM products WHERE id=?", args(pid)).use {
                if (it.moveToFirst() && !it.isNull(0)) it.getInt(0) to it.getString(1) else null
            } ?: return@mapNotNull null
            if (value == old) return@mapNotNull null
            execSQL("UPDATE products SET stock=? WHERE id=?", arrayOf(value, pid))
            logStock(pid, value - old, "Inventaire")
            StockMove(0, name, value - old, "Inventaire", now)
        }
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
        // Activer le suivi n'est pas un écart d'inventaire : la quantité de départ est un « Stock initial ».
        if (value != null && value != old) logStock(productId, value - (old ?: 0), if (old == null) "Stock initial" else "Inventaire")
    }

    fun stockMoves(limit: Int = 50, from: Long = 0L, to: Long = Long.MAX_VALUE): List<StockMove> =
        db.rawQuery("SELECT id,product_name,delta,reason,ts FROM stock_moves WHERE ts>=? AND ts<? ORDER BY ts DESC, id DESC LIMIT $limit", args(from, to))
            .use { c -> buildList { while (c.moveToNext()) add(StockMove(c.getLong(0), c.getString(1), c.getInt(2), c.getString(3), c.getLong(4))) } }

    /** Quantités consommées par produit depuis [from] (pour l'estimation « plus que X jours »). */
    fun consumedSince(from: Long): Map<Long, Int> =
        db.rawQuery(
            "SELECT product_id, SUM(qty) FROM txns WHERE kind=? AND cancelled=0 AND ts>=? AND product_id IS NOT NULL GROUP BY product_id",
            args(Kind.CONSO, from)
        ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) } }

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
        val limit = overdraftLimit
        if (limit != NO_LIMIT && c.balance - total < -limit) return@tx ConsumeResult.Insufficient(c.balance)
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
                put("unit_cost", p.avgCost)
            })
            execSQL("UPDATE products SET stock=stock-? WHERE id=? AND stock IS NOT NULL", arrayOf(q, p.id))
        }
        execSQL("UPDATE clients SET balance=balance-? WHERE id=?", arrayOf(total, clientId))
        val won = evaluateIn(clientId) + updateChampions().filter { it.first == clientId }.map { it.second }
        ConsumeResult.Ok(c.balance - total, won)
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
        execSQL("UPDATE cash_moves SET cancelled=1 WHERE txn_id=?", arrayOf(txnId)) // versement lié à une recharge
        execSQL("UPDATE clients SET balance=balance-? WHERE id=?", arrayOf(row.amount, row.clientId))
        if (row.kind == Kind.CONSO && row.productId != null) {
            execSQL("UPDATE products SET stock=stock+? WHERE id=? AND stock IS NOT NULL", arrayOf(row.qty, row.productId))
        }
        updateChampions()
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
        updateChampions()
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

    /** Détenteurs (comptes actifs) de chaque badge, dans l'ordre d'obtention. */
    fun badgeHoldersAll(): Map<Long, List<Long>> =
        db.rawQuery(
            "SELECT cb.badge_id, cb.client_id FROM client_badges cb JOIN clients c ON c.id=cb.client_id " +
                "WHERE c.active=1 ORDER BY cb.ts, c.name COLLATE NOCASE", null
        ).use { c ->
            val m = LinkedHashMap<Long, MutableList<Long>>()
            while (c.moveToNext()) m.getOrPut(c.getLong(0)) { mutableListOf() }.add(c.getLong(1))
            m
        }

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

    /**
     * Badges de champion : un seul détenteur, le premier du classement parmi les comptes actifs
     * (unités du produit, ou montant consommé). Renvoie les badges qui viennent de changer de main (nouveau détenteur → badge).
     */
    private fun SQLiteDatabase.updateChampions(): List<Pair<Long, Badge>> {
        val now = System.currentTimeMillis()
        return badges().filter { Rule.isChampion(it.ruleType) }.mapNotNull { b ->
            val perProduct = b.ruleType == Rule.TOP_PRODUCT
            val scores = rawQuery(
                "SELECT t.client_id, ${if (perProduct) "SUM(t.qty)" else "SUM(-t.amount)"} FROM txns t JOIN clients c ON c.id=t.client_id " +
                    "WHERE t.kind=? AND t.cancelled=0 AND c.active=1" + (if (perProduct) " AND t.product_id=?" else "") + " GROUP BY t.client_id",
                if (perProduct) args(Kind.CONSO, b.ruleProductId ?: -1) else args(Kind.CONSO)
            ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getLong(1)) } }
            val holders = rawQuery("SELECT client_id FROM client_badges WHERE badge_id=?", args(b.id))
                .use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }
            val current = holders.firstOrNull { it in scores }
            val winner = championOf(scores, current)
            if (holders == setOfNotNull(winner)) return@mapNotNull null
            delete("client_badges", "badge_id=?", args(b.id))
            if (winner == null) return@mapNotNull null
            insert("client_badges", null, ContentValues().apply {
                put("client_id", winner); put("badge_id", b.id); put("ts", now); put("manual", 0)
            })
            if (winner != current) winner to b else null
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

    fun history(clientId: Long?, limit: Int = 1000, kind: String? = null, productName: String? = null, from: Long = 0L): List<Txn> {
        val cond = mutableListOf("ts>=?")
        val a = mutableListOf<Any?>(from)
        if (clientId != null) { cond += "client_id=?"; a += clientId }
        if (kind != null) { cond += "kind=? AND cancelled=0"; a += kind }
        if (productName != null) { cond += "product_name=?"; a += productName }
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

    fun stats(from: Long, to: Long = Long.MAX_VALUE): Stats {
        val products = db.rawQuery(
            "SELECT product_name, SUM(qty), SUM(-amount), SUM(qty*unit_cost) FROM txns " +
                "WHERE kind=? AND cancelled=0 AND ts>=? AND ts<? GROUP BY product_name ORDER BY 2 DESC",
            args(Kind.CONSO, from, to)
        ).use { c -> buildList { while (c.moveToNext()) add(ProductStat(c.getString(0) ?: "?", c.getInt(1), c.getLong(2), if (c.isNull(3)) null else c.getLong(3))) } }
        val recharges = db.scalar(
            "SELECT SUM(amount) FROM txns WHERE kind=? AND cancelled=0 AND ts>=? AND ts<?", Kind.RECHARGE, from, to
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

    /** Consommations depuis [from] (toutes, ou d'un seul produit), pour les graphiques. */
    fun consoPoints(from: Long, productName: String? = null): List<ConsoPoint> {
        val extra = if (productName != null) " AND product_name=?" else ""
        val a = if (productName != null) args(Kind.CONSO, from, productName) else args(Kind.CONSO, from)
        return db.rawQuery("SELECT ts, qty, -amount, qty*COALESCE(unit_cost,0) FROM txns WHERE kind=? AND cancelled=0 AND ts>=?$extra ORDER BY ts", a)
            .use { c -> buildList { while (c.moveToNext()) add(ConsoPoint(c.getLong(0), c.getInt(1), c.getLong(2), c.getLong(3))) } }
    }

    /** Qui a pris quoi entre [from] et [to] (rapport PDF). */
    fun consoByClient(from: Long, to: Long = Long.MAX_VALUE): List<ClientProductStat> =
        db.rawQuery(
            "SELECT client_name, product_name, SUM(qty), SUM(-amount) FROM txns WHERE kind=? AND cancelled=0 AND ts>=? AND ts<? " +
                "GROUP BY client_name, product_name ORDER BY client_name COLLATE NOCASE, 3 DESC",
            args(Kind.CONSO, from, to)
        ).use { c -> buildList { while (c.moveToNext()) add(ClientProductStat(c.getString(0), c.getString(1) ?: "?", c.getInt(2), c.getLong(3))) } }

    /** Bénéfice entre [from] et [to] : marge sur les ventes, moins les écarts d'inventaire, plus les écarts de caisse. */
    fun profit(from: Long, to: Long = Long.MAX_VALUE): Profit {
        val (sales, cost, noCost) = db.rawQuery(
            "SELECT COALESCE(SUM(-amount),0), COALESCE(SUM(qty*COALESCE(unit_cost,0)),0), " +
                "COALESCE(SUM(CASE WHEN COALESCE(unit_cost,0)=0 THEN -amount ELSE 0 END),0) " +
                "FROM txns WHERE kind=? AND cancelled=0 AND ts>=? AND ts<?",
            args(Kind.CONSO, from, to)
        ).use { it.moveToFirst(); Triple(it.getLong(0), it.getLong(1), it.getLong(2)) }
        // shortcut: écarts valorisés au coût moyen actuel du produit (le coût au jour de l'inventaire n'est pas mémorisé).
        val loss = db.scalar(
            "SELECT SUM(-m.delta*p.avg_cost) FROM stock_moves m JOIN products p ON p.id=m.product_id " +
                "WHERE m.reason='Inventaire' AND m.ts>=? AND m.ts<?", from, to
        )
        val gap = db.scalar("SELECT SUM(amount) FROM cash_moves WHERE kind=? AND cancelled=0 AND ts>=? AND ts<?", Cash.RECOMPTAGE, from, to)
        return Profit(sales, cost, noCost, loss, gap)
    }

    /** Écarts d'inventaire négatifs (stock compté < stock théorique) entre [from] et [to] : unités disparues. */
    fun inventoryLosses(from: Long, to: Long = Long.MAX_VALUE): List<StockMove> =
        db.rawQuery(
            "SELECT id,product_name,delta,reason,ts FROM stock_moves WHERE reason='Inventaire' AND delta<0 AND ts>=? AND ts<? ORDER BY ts", args(from, to)
        ).use { c -> buildList { while (c.moveToNext()) add(StockMove(c.getLong(0), c.getString(1), c.getInt(2), c.getString(3), c.getLong(4))) } }

    /**
     * Par collègue (actif ou non) : versé et consommé entre [from] et [to], et solde à [to]
     * (solde actuel moins les opérations faites après [to]).
     */
    fun accountsForPeriod(from: Long, to: Long): List<AccountLine> = db.rawQuery(
        "SELECT c.name, " +
            "COALESCE(SUM(CASE WHEN t.kind='${Kind.RECHARGE}' AND t.ts>=? AND t.ts<? THEN t.amount END),0), " +
            "COALESCE(SUM(CASE WHEN t.kind='${Kind.CONSO}' AND t.ts>=? AND t.ts<? THEN -t.amount END),0), " +
            "c.balance - COALESCE(SUM(CASE WHEN t.ts>=? THEN t.amount END),0) " +
            "FROM clients c LEFT JOIN txns t ON t.client_id=c.id AND t.cancelled=0 GROUP BY c.id ORDER BY c.position, c.name COLLATE NOCASE",
        args(from, to, from, to, to)
    ).use { c -> buildList { while (c.moveToNext()) add(AccountLine(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3))) } }

    /** Stock de chaque produit suivi à la date [to] : stock actuel moins ce qui a bougé depuis. */
    fun stockAt(to: Long): Map<Long, Int> {
        val now = products(includeInactive = true).filter { it.stock != null }.associate { it.id to it.stock!! }.toMutableMap()
        db.rawQuery("SELECT product_id, SUM(delta) FROM stock_moves WHERE ts>=? GROUP BY product_id", args(to))
            .use { c -> while (c.moveToNext()) now.computeIfPresent(c.getLong(0)) { _, s -> s - c.getInt(1) } }
        consumedSince(to).forEach { (pid, q) -> now.computeIfPresent(pid) { _, s -> s + q } }
        return now
    }
}
