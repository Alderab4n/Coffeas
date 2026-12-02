package fr.caisse.cafe.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val DB_NAME = "caisse.db"
private const val DB_VERSION = 7

/** Nouveau lot de stock ([unitCost] null = prix d'achat inconnu). */
private fun insertLot(db: SQLiteDatabase, productId: Long, qty: Int, unitCost: Long?, ts: Long, source: String) {
    db.insert("stock_lots", null, ContentValues().apply {
        put("product_id", productId); put("qty_left", qty)
        if (unitCost == null) putNull("unit_cost") else put("unit_cost", unitCost)
        put("ts", ts); put("source", source)
    })
}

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
        upgradeTo6(db)
        upgradeTo7(db)

        // Produits de base de la popote (prix de l'ancien Excel ; café à ajuster dans l'onglet Prix).
        listOf(
            Triple("Powerade", 150L, "🥤"),
            Triple("Coca Zero", 100L, "🥫"),
            Triple("Red Bull", 200L, "🐂"),
            Triple("Cacahuètes", 150L, "🥜"),
            Triple("Café", 50L, "☕"),
            Triple("Barre de protéines", 100L, "💪"),
            Triple("Kinder Bueno", 100L, "🧇"),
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
        if (oldVersion < 6) upgradeTo6(db)
        if (oldVersion < 7) upgradeTo7(db)
    }

    /** v7 : coût des ventes en PEPS (lots de stock) ; coût exact mémorisé sur chaque vente et chaque écart d'inventaire. */
    private fun upgradeTo7(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE stock_lots(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                product_id INTEGER NOT NULL,
                qty_left INTEGER NOT NULL,
                unit_cost INTEGER,
                ts INTEGER NOT NULL,
                source TEXT NOT NULL)"""
        )
        db.execSQL("CREATE INDEX idx_lots_product ON stock_lots(product_id, ts)")
        // Lots d'où viennent les unités d'une vente, pour les y remettre si elle est annulée.
        db.execSQL("CREATE TABLE lot_uses(txn_id INTEGER NOT NULL, lot_id INTEGER NOT NULL, qty INTEGER NOT NULL)")
        db.execSQL("CREATE INDEX idx_lot_uses_txn ON lot_uses(txn_id)")
        db.execSQL("ALTER TABLE txns ADD COLUMN cost INTEGER")
        db.execSQL("ALTER TABLE txns ADD COLUMN cost_missing INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE stock_moves ADD COLUMN cost INTEGER")
        // Données existantes : les ventes gardent le coût déjà enregistré, les écarts d'inventaire sont valorisés comme avant.
        db.execSQL(
            "UPDATE txns SET cost=qty*COALESCE(unit_cost,0), cost_missing=CASE WHEN COALESCE(unit_cost,0)=0 THEN qty ELSE 0 END " +
                "WHERE kind='${Kind.CONSO}'"
        )
        db.execSQL("UPDATE stock_moves SET cost=-delta*COALESCE((SELECT avg_cost FROM products p WHERE p.id=stock_moves.product_id),0) WHERE reason='Inventaire'")
        // Lots du stock actuel : en PEPS, il reste les unités achetées le plus récemment.
        db.rawQuery("SELECT id, stock, avg_cost FROM products WHERE stock>0", null).use { p ->
            while (p.moveToNext()) {
                val pid = p.getLong(0)
                var left = p.getInt(1)
                var oldest = System.currentTimeMillis()
                db.rawQuery(
                    "SELECT delta, unit_cost, ts, reason FROM stock_moves WHERE product_id=? AND delta>0 AND unit_cost IS NOT NULL ORDER BY ts DESC, id DESC",
                    arrayOf(pid.toString()),
                ).use { m ->
                    while (left > 0 && m.moveToNext()) {
                        val q = minOf(left, m.getInt(0))
                        insertLot(db, pid, q, m.getLong(1), m.getLong(2), m.getString(3))
                        left -= q
                        oldest = m.getLong(2)
                    }
                }
                // Unités plus anciennes, sans prix enregistré : au coût moyen connu, sinon inconnu.
                if (left > 0) insertLot(db, pid, left, p.getLong(2).takeIf { it > 0 }, oldest - 1, "Stock avant le passage au PEPS")
            }
        }
    }

    /** v6 : journal de toutes les actions (qui, quoi, quand). */
    private fun upgradeTo6(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE journal(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                actor TEXT NOT NULL,
                action TEXT NOT NULL,
                details TEXT NOT NULL DEFAULT '')"""
        )
        db.execSQL("CREATE INDEX idx_journal_ts ON journal(ts)")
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

    /**
     * Sauvegarde complète dans un seul fichier SQLite : une copie de la base (comptes, produits, historique, caisse,
     * réglages), avec les photos rangées dans la table backup_images de la copie.
     */
    fun exportBackup(outDir: File, auto: Boolean = false): File {
        outDir.mkdirs()
        val f = File(outDir, (if (auto) "sauvegarde-auto-" else "sauvegarde-caisse-") + SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.FRANCE).format(Date()) + ".db")
        // avant la copie, pour figurer dans la sauvegarde
        if (auto) db.log("Système", "Sauvegarde automatique", f.name) else db.log(ADMIN, "Sauvegarde exportée", f.name)
        db.rawQuery("PRAGMA wal_checkpoint(FULL)", null).use { it.moveToFirst() } // sans effet hors mode WAL
        tx { dbFile.copyTo(f, overwrite = true) } // sous verrou : aucune écriture pendant la copie
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { b ->
            b.execSQL("CREATE TABLE backup_images(name TEXT PRIMARY KEY, data BLOB NOT NULL)")
            imagesDir.listFiles()?.filter { it.isFile }?.forEach { img ->
                b.insert("backup_images", null, ContentValues().apply { put("name", img.name); put("data", img.readBytes()) })
            }
        }
        File(f.path + "-journal").delete()
        return f
    }

    // Date de la dernière sauvegarde automatique : propre à la tablette, hors de la base
    // (importer une ancienne sauvegarde ne doit pas relancer une sauvegarde qui effacerait l'une des 3 gardées).
    private val prefs get() = appCtx.getSharedPreferences("caisse", Context.MODE_PRIVATE)

    /** Dernière sauvegarde automatique (0 = jamais). */
    val lastAutoBackup: Long get() = prefs.getLong("last_auto_backup", 0L)

    /**
     * Sauvegarde automatique : si le créneau de 18 h est passé sans sauvegarde (tablette éteinte à 18 h : dès le
     * lancement), un .db va dans Téléchargements/Sauvegardes caisse et seuls les 3 derniers sont gardés.
     * Renvoie vrai si une sauvegarde a été faite ; lève une exception si elle a échoué (elle sera retentée).
     */
    fun autoBackupIfDue(now: Long = System.currentTimeMillis()): Boolean {
        if (!autoBackupDue(lastAutoBackup, now)) return false
        val f = exportBackup(File(appCtx.cacheDir, "exports"), auto = true)
        try {
            saveToDownloads(appCtx, f, "application/octet-stream", AUTO_BACKUP_DIR)
            pruneDownloads(appCtx, AUTO_BACKUP_DIR, "sauvegarde-auto-", AUTO_BACKUPS_KEPT)
        } finally {
            f.delete()
        }
        prefs.edit().putLong("last_auto_backup", now).commit()
        return true
    }

    /**
     * Remplace toutes les données par celles d'une sauvegarde (.db). Le fichier est d'abord copié et vérifié
     * (intégrité, tables de la caisse, version) ; l'ancienne base est gardée en caisse-avant-import.db.
     * Renvoie un message d'erreur, ou null si tout va bien.
     * Une sauvegarde d'une version plus ancienne est mise à niveau à la réouverture de la base.
     */
    fun importBackup(input: InputStream): String? {
        val tmp = File(appCtx.cacheDir, "import").apply { deleteRecursively(); mkdirs() }
        try {
            val newDb = File(tmp, DB_NAME)
            newDb.outputStream().use { input.copyTo(it) }
            val header = ByteArray(15)
            val isSqlite = newDb.inputStream().use { it.read(header) == 15 } && String(header) == "SQLite format 3"
            if (!isSqlite) return "Ce fichier n'est pas une sauvegarde de la caisse (fichier .db attendu)."
            val problem = try {
                checkBackup(newDb)
            } catch (e: SQLiteException) {
                "Sauvegarde endommagée ou illisible : import annulé, aucune donnée modifiée."
            }
            if (problem != null) return problem

            helper.close() // la base sera rouverte (et mise à niveau si besoin) au prochain accès
            val previous = File(dbFile.parentFile, "caisse-avant-import.db")
            dbFile.copyTo(previous, overwrite = true)
            val dbFiles = listOf(dbFile) + listOf("-journal", "-wal", "-shm").map { File(dbFile.path + it) }
            dbFiles.drop(1).forEach { it.delete() }
            try {
                newDb.copyTo(dbFile, overwrite = true)
                db.log(ADMIN, "Sauvegarde importée") // ouvre (et met à niveau) la nouvelle base
            } catch (e: Exception) {
                // Copie ou ouverture impossible : on remet l'ancienne base.
                helper.close()
                dbFiles.forEach { it.delete() }
                previous.copyTo(dbFile, overwrite = true)
                return "Import impossible, données d'origine conservées : ${e.message}"
            }
            // shortcut: les chemins des photos sont absolus ; identiques tant que l'app garde le même identifiant (fr.caisse.cafe).
            return null
        } catch (e: Exception) {
            return "Import impossible : ${e.message}"
        } finally {
            tmp.deleteRecursively()
        }
    }

    /**
     * Vérifie la copie d'une sauvegarde (intégrité, tables de la caisse, version), puis range ses photos
     * dans le dossier de l'app et retire la table backup_images. Renvoie un message d'erreur, ou null.
     */
    private fun checkBackup(f: File): String? {
        SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READWRITE).use { b ->
            val check = b.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst(); it.getString(0) }
            if (check != "ok") return "Sauvegarde endommagée : import annulé, aucune donnée modifiée."
            val tables = b.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                buildSet { while (c.moveToNext()) add(c.getString(0)) }
            }
            if (b.version < 1 || !tables.containsAll(listOf("clients", "products", "txns", "settings"))) {
                return "Ce fichier n'est pas une sauvegarde de la caisse."
            }
            if (b.version > DB_VERSION) return "Cette sauvegarde vient d'une version plus récente de l'app : mettez d'abord l'app à jour."
            if ("backup_images" in tables) {
                imagesDir.mkdirs()
                b.rawQuery("SELECT name, data FROM backup_images", null).use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(0)
                        // Nom de fichier simple uniquement : rien ne peut s'écrire hors du dossier des photos.
                        if (name.matches(Regex("""[\w-]+\.\w+"""))) File(imagesDir, name).writeBytes(c.getBlob(1))
                    }
                }
                b.execSQL("DROP TABLE backup_images")
            }
        }
        return null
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

    // ---------- Journal des actions ----------

    private fun SQLiteDatabase.log(actor: String, action: String, details: String = "") {
        insert("journal", null, ContentValues().apply {
            put("ts", System.currentTimeMillis()); put("actor", actor); put("action", action); put("details", details)
        })
    }

    /** Ajoute une ligne au journal (pour les actions faites hors du Repository, par exemple un export). */
    fun log(actor: String, action: String, details: String = "") = db.log(actor, action, details)

    /** Journal entre [from] et [to], du plus récent au plus ancien. */
    fun journal(from: Long = 0L, to: Long = Long.MAX_VALUE, limit: Int = 5000): List<LogEntry> =
        db.rawQuery("SELECT id,ts,actor,action,details FROM journal WHERE ts>=? AND ts<? ORDER BY ts DESC, id DESC LIMIT $limit", args(from, to))
            .use { c -> buildList { while (c.moveToNext()) add(LogEntry(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4))) } }

    private fun SQLiteDatabase.productName(id: Long): String =
        rawQuery("SELECT name FROM products WHERE id=?", args(id)).use { if (it.moveToFirst()) it.getString(0) else "?" }

    /** Découvert autorisé en centimes (5 € par défaut) ; [NO_LIMIT] = sans limite. */
    var overdraftLimit: Long
        get() = setting("overdraft_limit", "500").toLongOrNull() ?: 500L
        set(v) {
            setSetting("overdraft_limit", (if (v < 0) NO_LIMIT else v).toString())
            db.log(ADMIN, "Découvert modifié", if (v < 0) "sans limite" else "jusqu'à −${formatMoney(v)}")
        }

    /** Tolérance d'écart en centimes (2 € par défaut) : recomptage de la caisse et contrôle du frigo. */
    var tolerance: Long
        get() = setting("tolerance", "200").toLongOrNull() ?: 200L
        set(v) {
            setSetting("tolerance", v.coerceAtLeast(0).toString())
            db.log(ADMIN, "Tolérance d'écart modifiée", formatMoney(v.coerceAtLeast(0)))
        }

    private fun adminHash() = setting("admin_pin", "")
    fun checkAdminPin(pin: String): Boolean {
        val h = adminHash()
        if (h.isEmpty()) return pin == DEFAULT_ADMIN_PIN
        if (!pinMatches(h, pin)) return false
        if ('$' !in h) setSetting("admin_pin", newPinHash(pin)) // ancien code sans sel : re-haché avec un sel
        return true
    }
    fun setAdminPin(pin: String) {
        setSetting("admin_pin", newPinHash(pin))
        db.log(ADMIN, "Code administrateur modifié")
    }
    fun isDefaultAdminPin() = checkAdminPin(DEFAULT_ADMIN_PIN)

    // ---------- Saisie des codes : essais et blocage ----------

    private fun pinState(target: String) = PinState.decode(setting("pin_lock_$target", ""))

    /** État de [target] à l'ouverture du pavé : bloqué complètement, bloqué temporairement, ou null. */
    fun pinStatus(target: String): PinCheck? {
        val s = pinState(target)
        return when {
            s.blocked -> PinCheck.Blocked
            s.lockedUntil > System.currentTimeMillis() -> PinCheck.Locked(s.lockedUntil)
            else -> null
        }
    }

    private fun attempt(target: String, who: String, canBlock: Boolean, check: () -> Boolean): PinCheck {
        val now = System.currentTimeMillis()
        val before = pinState(target)
        val (next, result) = pinAttempt(before, now, canBlock, check)
        setSetting("pin_lock_$target", next.encode())
        when {
            result == PinCheck.Ok -> db.log(who, "Connexion")
            result is PinCheck.Wrong -> db.log(who, "Code faux", "encore ${result.attemptsLeft} essai(s) avant blocage")
            before.blocked -> db.log(who, "Code saisi alors que le compte est bloqué")
            result == PinCheck.Blocked -> db.log(who, "Compte bloqué", "$PIN_FAILS_BEFORE_BLOCK codes faux à la suite : déblocage par l'administrateur")
            now < before.lockedUntil -> db.log(who, "Code saisi pendant le blocage")
            result is PinCheck.Locked -> db.log(who, "Bloqué ${formatDuration(result.until - now)}", "${next.fails} codes faux à la suite")
        }
        return result
    }

    /**
     * Code d'un compte : blocage de 30 s tous les [MAX_PIN_FAILS] codes faux, blocage complet au bout de
     * [PIN_FAILS_BEFORE_BLOCK] (enregistré : il tient même si on ferme le pavé ou relance l'app).
     */
    fun tryClientPin(id: Long, pin: String): PinCheck {
        val name = db.rawQuery("SELECT name FROM clients WHERE id=?", args(id)).use { if (it.moveToFirst()) it.getString(0) else "?" }
        return attempt("client:$id", name, canBlock = true) { checkClientPin(id, pin) }
    }

    /** Code admin : blocages de 30 s seulement (un blocage complet ne pourrait être levé par personne). */
    fun tryAdminPin(pin: String): PinCheck = attempt("admin", ADMIN, canBlock = false) { checkAdminPin(pin) }

    /** Comptes bloqués complètement (à débloquer par l'administrateur). */
    fun blockedClients(): Set<Long> =
        db.rawQuery("SELECT key, value FROM settings WHERE key LIKE 'pin_lock_client:%'", null).use { c ->
            buildSet { while (c.moveToNext()) if (PinState.decode(c.getString(1)).blocked) c.getString(0).substringAfter(':').toLongOrNull()?.let(::add) }
        }

    fun unblockClient(id: Long) = tx {
        setSetting("pin_lock_client:$id", PinState().encode())
        log(ADMIN, "Compte débloqué", client(id)?.name ?: "?")
    }

    fun appearance(): Appearance {
        val d = Appearance()
        return Appearance(
            name = setting("app_name", d.name),
            iconEmoji = setting("icon_emoji", d.iconEmoji),
            iconImage = setting("icon_image", "").ifEmpty { null },
            bgColor = setting("bg_color", "").toLongOrNull(),
            bgImage = setting("bg_image", "").ifEmpty { null },
            banner = setting("banner", ""),
        )
    }

    fun saveAppearance(a: Appearance) = tx {
        setSetting("app_name", a.name)
        setSetting("icon_emoji", a.iconEmoji)
        setSetting("icon_image", a.iconImage ?: "")
        setSetting("bg_color", a.bgColor?.toString() ?: "")
        setSetting("bg_image", a.bgImage ?: "")
        setSetting("banner", a.banner)
        log(ADMIN, "Apparence modifiée", a.name)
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
        log(ADMIN, "Ordre des comptes modifié")
    }

    fun setProductOrder(ids: List<Long>) = tx {
        ids.forEachIndexed { i, id -> execSQL("UPDATE products SET position=? WHERE id=?", arrayOf(i, id)) }
        log(ADMIN, "Ordre des produits modifié")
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
        log(ADMIN, "Compte créé", name)
        if (initialBalance != 0L) moveMoney(id, initialBalance, "Solde initial", null)
        evaluateIn(id)
        id
    }

    fun updateClient(id: Long, name: String, newPin: String?, image: String?) = tx {
        update("clients", ContentValues().apply {
            put("name", name)
            put("image", image)
            if (newPin != null) put("pin_hash", newPinHash(newPin))
        }, "id=?", args(id))
        log(ADMIN, "Compte modifié", name + if (newPin != null) " (nouveau code)" else "")
    }

    /** Le compte disparaît de la tablette mais son historique est conservé. */
    fun deactivateClient(id: Long) = tx {
        update("clients", ContentValues().apply { put("active", 0) }, "id=?", args(id))
        log(ADMIN, "Compte désactivé", client(id)?.name ?: "?")
        updateChampions() // un compte supprimé ne peut plus être champion
    }

    /** Motif pour lequel le compte ne peut pas être supprimé (il a des opérations, hors solde de départ), ou null. */
    fun clientDeleteBlocker(id: Long): String? =
        if (db.scalar("SELECT COUNT(*) FROM txns WHERE client_id=? AND NOT (kind=? AND method='Solde initial')", id, Kind.RECHARGE) > 0)
            "il a déjà des opérations (achats, recharges ou corrections)" else null

    /** Suppression définitive d'un compte créé par erreur, seulement s'il n'a aucune opération. */
    fun deleteClient(id: Long): Boolean = tx {
        if (clientDeleteBlocker(id) != null) return@tx false
        val name = client(id)?.name ?: "?"
        delete("txns", "client_id=?", args(id)) // seulement le solde de départ
        delete("client_badges", "client_id=?", args(id))
        delete("clients", "id=?", args(id))
        delete("settings", "key=?", args("pin_lock_client:$id"))
        log(ADMIN, "Compte supprimé", name)
        updateChampions()
        true
    }

    /** Remet un compte désactivé sur la tablette, avec son solde et son historique. */
    fun reactivateClient(id: Long) = tx {
        update("clients", ContentValues().apply { put("active", 1) }, "id=?", args(id))
        log(ADMIN, "Compte réactivé", client(id)?.name ?: "?")
        updateChampions()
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
        log(ADMIN, if (method == RECHARGE) "Recharge" else method, "${c.name} : ${formatSigned(amount)}" + (note?.let { " ($it)" } ?: ""))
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
    fun addCash(kind: String, amount: Long, note: String?) = tx {
        insertCash(kind, amount, note)
        log(ADMIN, "Caisse : $kind", formatSigned(amount) + (note?.let { " ($it)" } ?: ""))
    }

    /** Solde théorique de la caisse avant [to] (un recomptage le recale sur le montant compté). */
    fun cashBalance(to: Long = Long.MAX_VALUE): Long =
        db.scalar("SELECT SUM(amount) FROM cash_moves WHERE cancelled=0 AND ts<?", to)

    private fun SQLiteDatabase.cashCounted() =
        scalar("SELECT COUNT(*) FROM cash_moves WHERE kind IN (?,?) AND cancelled=0", Cash.RECOMPTAGE, Cash.INITIAL) > 0

    /** Vrai tant que la caisse n'a jamais été comptée : le prochain recomptage fixera le montant de départ. */
    fun cashNeverCounted(): Boolean = !db.cashCounted()

    /**
     * Recomptage : enregistre l'écart (compté − théorique) pour que le solde devienne le montant compté. Renvoie l'écart.
     * Le tout premier comptage est le montant de départ (« Solde initial ») : ni écart, ni alerte, ni bénéfice.
     */
    fun recount(counted: Long, note: String?): Long = tx {
        val gap = counted - scalar("SELECT SUM(amount) FROM cash_moves WHERE cancelled=0")
        val first = !cashCounted()
        insertCash(if (first) Cash.INITIAL else Cash.RECOMPTAGE, gap, note, counted = counted)
        if (first) log(ADMIN, "Montant de départ de la caisse", "${formatMoney(counted)} comptés")
        else log(ADMIN, "Recomptage de la caisse", "${formatMoney(counted)} comptés, écart ${formatSigned(gap)}")
        if (first) 0L else gap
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
        log(
            ADMIN, if (old == null) "Produit créé" else "Produit modifié",
            name + when {
                old == null -> " (${formatMoney(price)})"
                old != price -> " : prix ${formatMoney(old)} → ${formatMoney(price)}"
                else -> ""
            } + if (!active) " · masqué" else "",
        )
        pid
    }

    /** Motif pour lequel le produit ne peut pas être supprimé (déjà vendu, mouvements de stock, badge), ou null. */
    fun productDeleteBlocker(id: Long): String? {
        if (db.scalar("SELECT COUNT(*) FROM txns WHERE product_id=?", id) > 0) return "il a déjà été vendu"
        if (db.scalar("SELECT COUNT(*) FROM stock_moves WHERE product_id=? AND reason<>'Stock initial'", id) > 0)
            return "il a déjà eu des mouvements de stock (courses, réappro ou inventaire)"
        val badge = db.rawQuery("SELECT name FROM badges WHERE rule_product_id=? LIMIT 1", args(id)).use { if (it.moveToFirst()) it.getString(0) else null }
        if (badge != null) return "il est utilisé par le badge « $badge »"
        return null
    }

    /** Suppression définitive d'un produit créé par erreur, seulement s'il n'a eu aucune opération. */
    fun deleteProduct(id: Long): Boolean = tx {
        if (productDeleteBlocker(id) != null) return@tx false
        val name = productName(id)
        execSQL("DELETE FROM ticket_labels WHERE ref_id IN (SELECT id FROM product_refs WHERE product_id=?)", arrayOf(id))
        delete("product_refs", "product_id=?", args(id))
        delete("stock_moves", "product_id=?", args(id)) // seulement le stock initial
        delete("stock_lots", "product_id=?", args(id))
        delete("price_history", "product_id=?", args(id))
        delete("products", "id=?", args(id))
        log(ADMIN, "Produit supprimé", name)
        true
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

    /** Crée ou modifie une référence ; renvoie son id. */
    fun saveRef(r: ProductRef): Long = tx {
        val v = ContentValues().apply {
            put("product_id", r.productId); put("barcode", r.barcode?.ifBlank { null }); put("name", r.name); put("cost", r.cost)
        }
        val id = if (r.id == 0L) insert("product_refs", null, v) else { update("product_refs", v, "id=?", args(r.id)); r.id }
        log(ADMIN, if (r.id == 0L) "Référence créée" else "Référence modifiée", "${r.name} → ${productName(r.productId)}")
        id
    }

    fun deleteRef(id: Long) = tx {
        val name = rawQuery("SELECT name FROM product_refs WHERE id=?", args(id)).use { if (it.moveToFirst()) it.getString(0) else "?" }
        delete("ticket_labels", "ref_id=?", args(id))
        delete("product_refs", "id=?", args(id))
        log(ADMIN, "Référence supprimée", name)
    }

    /**
     * Valide une course : un lot de stock par ligne au prix payé (PEPS), dernier prix d'achat des références
     * mis à jour, et sortie « Courses » de la caisse (somme des lignes). Renvoie le total.
     */
    fun commitCourses(lines: List<CourseLine>): Long = tx {
        var total = 0L
        for (l in lines) {
            total += l.unitPrice * l.qty
            val ref = l.refId?.let { id -> rawQuery("SELECT $refCols FROM product_refs WHERE id=?", args(id)).use { if (it.moveToFirst()) it.toRef() else null } }
            addStock(l.productId, l.qty, "Courses : " + (ref?.name ?: productName(l.productId)), l.unitPrice)
            // buy_count = nombre d'achats (affiché « acheté N fois »), pas nombre d'unités
            if (ref != null) execSQL("UPDATE product_refs SET cost=?, buy_count=buy_count+1 WHERE id=?", arrayOf(l.unitPrice, ref.id))
        }
        if (total != 0L) insertCash(Cash.COURSES, -total, "Courses (${lines.size} ligne(s))")
        log(ADMIN, "Courses validées", lines.joinToString(", ") { "${it.qty} × ${productName(it.productId)}" } + " · ${formatMoney(total)}")
        total
    }

    /** [cost] = valeur au prix d'achat d'un écart d'inventaire (positive = perte). */
    private fun SQLiteDatabase.logStock(productId: Long, delta: Int, reason: String, unitCost: Long? = null, cost: Long? = null) {
        val name = rawQuery("SELECT name FROM products WHERE id=?", args(productId)).use {
            if (it.moveToFirst()) it.getString(0) else "?"
        }
        insert("stock_moves", null, ContentValues().apply {
            put("product_id", productId); put("product_name", name); put("delta", delta)
            put("reason", reason); put("ts", System.currentTimeMillis())
            if (unitCost != null) put("unit_cost", unitCost)
            if (cost != null) put("cost", cost)
        })
    }

    // ---------- Lots de stock (PEPS : les unités les plus anciennes sortent en premier) ----------

    private fun SQLiteDatabase.lotsOf(productId: Long): List<StockLot> =
        rawQuery("SELECT id, qty_left, unit_cost, ts, source FROM stock_lots WHERE product_id=? AND qty_left>0 ORDER BY ts, id", args(productId))
            .use { c -> buildList { while (c.moveToNext()) add(StockLot(c.getLong(0), c.getInt(1), if (c.isNull(2)) null else c.getLong(2), c.getLong(3), c.getString(4))) } }

    /** Lots encore en stock d'un produit, du plus ancien (vendu en premier) au plus récent. */
    fun lots(productId: Long): List<StockLot> = db.lotsOf(productId)

    /** Sortie PEPS : retire [qty] unités des lots les plus anciens et renvoie leur coût. */
    private fun SQLiteDatabase.takeFromLots(productId: Long, qty: Int): FifoTake =
        fifoTake(lotsOf(productId), qty).also { t ->
            t.uses.forEach { (lot, q) -> execSQL("UPDATE stock_lots SET qty_left=qty_left-? WHERE id=?", arrayOf(q, lot)) }
        }

    /** Dernier prix d'achat connu (lots, sinon références magasin) : sert pour des unités entrées sans prix. */
    private fun SQLiteDatabase.lastKnownCost(productId: Long): Long? =
        rawQuery("SELECT unit_cost FROM stock_lots WHERE product_id=? AND unit_cost IS NOT NULL ORDER BY ts DESC, id DESC LIMIT 1", args(productId))
            .use { if (it.moveToFirst()) it.getLong(0) else null }
            ?: rawQuery("SELECT cost FROM product_refs WHERE product_id=? AND cost>0 ORDER BY buy_count DESC LIMIT 1", args(productId))
                .use { if (it.moveToFirst()) it.getLong(0) else null }

    /**
     * Écart de stock (inventaire, correction) : une sortie est prise dans les lots les plus anciens ; une entrée forme
     * un lot au prix [unitCost], sinon au dernier prix connu. Renvoie la valeur au prix d'achat (positive = perte).
     */
    private fun SQLiteDatabase.stockGap(productId: Long, delta: Int, unitCost: Long?): Long =
        if (delta < 0) takeFromLots(productId, -delta).cost
        else (unitCost ?: lastKnownCost(productId)).let { c ->
            insertLot(this, productId, delta, c, System.currentTimeMillis(), "Inventaire")
            -delta * (c ?: 0)
        }

    /**
     * Activation du suivi du stock : les [value] unités comptées gardent les lots les plus récents (PEPS) ; s'il en
     * manque, elles forment un lot plus ancien au prix [unitCost], sinon au dernier prix connu.
     */
    private fun SQLiteDatabase.resetLots(productId: Long, value: Int, unitCost: Long?) {
        val lots = lotsOf(productId)
        val cost = unitCost ?: lastKnownCost(productId)
        var keep = value
        for (l in lots.asReversed()) {
            val k = minOf(l.qtyLeft, keep)
            if (k != l.qtyLeft) execSQL("UPDATE stock_lots SET qty_left=? WHERE id=?", arrayOf(k, l.id))
            keep -= k
        }
        if (keep > 0) insertLot(this, productId, keep, cost, (lots.minOfOrNull { it.ts } ?: System.currentTimeMillis()) - 1, "Stock initial")
    }

    /** Annulation d'une vente : les unités retournent dans les lots d'où elles venaient. */
    private fun SQLiteDatabase.returnToLots(txnId: Long, productId: Long, qty: Int) {
        var back = 0
        rawQuery("SELECT lot_id, qty FROM lot_uses WHERE txn_id=?", args(txnId)).use { c ->
            while (c.moveToNext()) {
                execSQL("UPDATE stock_lots SET qty_left=qty_left+? WHERE id=?", arrayOf(c.getInt(1), c.getLong(0)))
                back += c.getInt(1)
            }
        }
        delete("lot_uses", "txn_id=?", args(txnId))
        if (back >= qty) return
        // Unités vendues sans lot (vente d'avant le PEPS, ou sans prix connu) : nouveau lot au coût enregistré sur la vente.
        rawQuery("SELECT COALESCE(cost,0), cost_missing, ts FROM txns WHERE id=?", args(txnId)).use {
            if (!it.moveToFirst()) return
            val unit = if (back == 0 && it.getInt(1) == 0 && qty > 0) it.getLong(0) / qty else null
            insertLot(this, productId, qty - back, unit, it.getLong(2), "Vente annulée")
        }
    }

    /** Entrée en stock : un nouveau lot au prix [unitCost] (null = inconnu) ; le stock suivi augmente. */
    private fun SQLiteDatabase.addStock(productId: Long, qty: Int, reason: String, unitCost: Long?) {
        val tracked = rawQuery("SELECT stock IS NOT NULL FROM products WHERE id=?", args(productId)).use {
            if (it.moveToFirst()) it.getInt(0) == 1 else return
        }
        if (qty > 0) insertLot(this, productId, qty, unitCost, System.currentTimeMillis(), reason)
        if (tracked) {
            execSQL("UPDATE products SET stock=stock+? WHERE id=?", arrayOf(qty, productId))
            logStock(productId, qty, reason, unitCost)
        }
    }

    /** Réappro manuel au prix [unitCost] (sinon au dernier prix d'achat connu). */
    fun restock(productId: Long, qty: Int, unitCost: Long? = null) = tx {
        addStock(productId, qty, "Réappro manuel", unitCost ?: lastKnownCost(productId))
        log(ADMIN, "Réappro manuel", "+$qty ${productName(productId)}")
    }

    /**
     * Inventaire : [counted] = quantité comptée par produit. Renvoie les écarts (compté − théorique)
     * des produits qui ont changé, pour le contrôle du frigo.
     */
    fun inventory(counted: Map<Long, Int>): List<StockMove> = tx {
        val now = System.currentTimeMillis()
        val gaps = counted.mapNotNull { (pid, value) ->
            val (old, name) = rawQuery("SELECT stock, name FROM products WHERE id=?", args(pid)).use {
                if (it.moveToFirst() && !it.isNull(0)) it.getInt(0) to it.getString(1) else null
            } ?: return@mapNotNull null
            if (value == old) return@mapNotNull null
            execSQL("UPDATE products SET stock=? WHERE id=?", arrayOf(value, pid))
            logStock(pid, value - old, "Inventaire", cost = stockGap(pid, value - old, null))
            StockMove(0, name, value - old, "Inventaire", now)
        }
        log(ADMIN, "Inventaire", if (gaps.isEmpty()) "aucun écart" else gaps.joinToString(", ") { "${it.productName} ${if (it.delta > 0) "+" else ""}${it.delta}" })
        gaps
    }

    /**
     * Fixe le stock exact (inventaire). [value] null = ne plus suivre le stock. [unitCost] = prix d'achat des unités
     * ajoutées (stock de départ, correction à la hausse), sinon le dernier prix connu.
     */
    fun setStock(productId: Long, value: Int?, lowStock: Int, unitCost: Long? = null) = tx {
        val old = rawQuery("SELECT stock FROM products WHERE id=?", args(productId)).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getInt(0) else null
        }
        update("products", ContentValues().apply {
            if (value == null) putNull("stock") else put("stock", value)
            put("low_stock", lowStock.coerceAtLeast(0))
        }, "id=?", args(productId))
        // Activer le suivi n'est pas un écart d'inventaire : la quantité de départ est un « Stock initial ».
        when {
            value == null || value == old -> Unit
            old == null -> { resetLots(productId, value, unitCost); logStock(productId, value, "Stock initial", unitCost) }
            else -> logStock(productId, value - old, "Inventaire", cost = stockGap(productId, value - old, unitCost))
        }
        if (value != old) log(
            ADMIN, "Stock réglé",
            productName(productId) + " : " + when { value == null -> "suivi arrêté"; old == null -> "suivi activé, $value"; else -> "$old → $value" },
        )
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
            // Coût exact : les unités sont prises dans les lots les plus anciens (PEPS).
            val take = takeFromLots(p.id, q)
            val txnId = insert("txns", null, ContentValues().apply {
                put("client_id", clientId)
                put("client_name", c.name)
                put("kind", Kind.CONSO)
                put("product_id", p.id)
                put("product_name", p.name)
                put("qty", q)
                put("amount", -p.price * q)
                put("ts", now)
                put("cost", take.cost)
                put("cost_missing", take.missing)
            })
            take.uses.forEach { (lot, n) ->
                insert("lot_uses", null, ContentValues().apply { put("txn_id", txnId); put("lot_id", lot); put("qty", n) })
            }
            execSQL("UPDATE products SET stock=stock-? WHERE id=? AND stock IS NOT NULL", arrayOf(q, p.id))
        }
        execSQL("UPDATE clients SET balance=balance-? WHERE id=?", arrayOf(total, clientId))
        log(c.name, "Achat", lines.joinToString(", ") { (p, q) -> "$q × ${p.name}" } + " · ${formatMoney(total)}")
        val won = evaluateIn(clientId) + updateChampions().filter { it.first == clientId }.map { it.second }
        won.forEach { log(c.name, "Badge gagné", it.name) }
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
            returnToLots(txnId, row.productId, row.qty)
        }
        val who = client(row.clientId)?.name ?: "?"
        log(ADMIN, "Opération annulée", "$who : " + (if (row.kind == Kind.CONSO) "${row.qty} × ${row.productId?.let { productName(it) } ?: "?"}, " else "") + formatSigned(row.amount))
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
        log(ADMIN, if (b.id == 0L) "Badge créé" else "Badge modifié", b.name)
        clients().forEach { evaluateIn(it.id) }
        updateChampions()
    }

    fun deleteBadge(id: Long) = tx {
        val name = rawQuery("SELECT name FROM badges WHERE id=?", args(id)).use { if (it.moveToFirst()) it.getString(0) else "?" }
        delete("client_badges", "badge_id=?", args(id))
        delete("badges", "id=?", args(id))
        log(ADMIN, "Badge supprimé", name)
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

    fun setAward(clientId: Long, badgeId: Long, awarded: Boolean) = tx {
        if (awarded) {
            insertWithOnConflict("client_badges", null, ContentValues().apply {
                put("client_id", clientId); put("badge_id", badgeId)
                put("ts", System.currentTimeMillis()); put("manual", 1)
            }, SQLiteDatabase.CONFLICT_IGNORE)
        } else {
            delete("client_badges", "client_id=? AND badge_id=?", args(clientId, badgeId))
        }
        val badge = rawQuery("SELECT name FROM badges WHERE id=?", args(badgeId)).use { if (it.moveToFirst()) it.getString(0) else "?" }
        log(ADMIN, if (awarded) "Badge attribué" else "Badge retiré", "$badge → ${client(clientId)?.name ?: "?"}")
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
            "SELECT product_name, SUM(qty), SUM(-amount), SUM(COALESCE(cost,0)), SUM(cost_missing) FROM txns " +
                "WHERE kind=? AND cancelled=0 AND ts>=? AND ts<? GROUP BY product_name ORDER BY 2 DESC",
            args(Kind.CONSO, from, to)
        ).use { c ->
            buildList {
                // coût null = aucune unité vendue n'a de prix d'achat connu
                while (c.moveToNext()) add(ProductStat(c.getString(0) ?: "?", c.getInt(1), c.getLong(2), if (c.getInt(4) >= c.getInt(1)) null else c.getLong(3)))
            }
        }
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
        return db.rawQuery("SELECT ts, qty, -amount, COALESCE(cost,0) FROM txns WHERE kind=? AND cancelled=0 AND ts>=?$extra ORDER BY ts", a)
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
        // Coûts exacts mémorisés (PEPS) ; les unités sans prix d'achat connu sont comptées à part.
        val (sales, cost, noCost) = db.rawQuery(
            "SELECT COALESCE(SUM(-amount),0), COALESCE(SUM(COALESCE(cost,0)),0), " +
                "COALESCE(SUM(CASE WHEN qty>0 THEN (-amount/qty)*cost_missing ELSE 0 END),0) " +
                "FROM txns WHERE kind=? AND cancelled=0 AND ts>=? AND ts<?",
            args(Kind.CONSO, from, to)
        ).use { it.moveToFirst(); Triple(it.getLong(0), it.getLong(1), it.getLong(2)) }
        val loss = db.scalar("SELECT SUM(COALESCE(cost,0)) FROM stock_moves WHERE reason='Inventaire' AND ts>=? AND ts<?", from, to)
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
