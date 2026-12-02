package fr.caisse.cafe

import fr.caisse.cafe.data.newPinHash
import fr.caisse.cafe.data.pinMatches
import fr.caisse.cafe.data.FifoTake
import fr.caisse.cafe.data.StockLot
import fr.caisse.cafe.data.fifoTake
import fr.caisse.cafe.data.autoBackupDue
import fr.caisse.cafe.data.lastBackupSlot
import fr.caisse.cafe.data.championOf
import fr.caisse.cafe.data.PinCheck
import fr.caisse.cafe.data.PinState
import fr.caisse.cafe.data.pinAttempt
import fr.caisse.cafe.ui.parseHexColor
import fr.caisse.cafe.ui.toHexColor
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TicketParserTest {
    @Test fun sauvegardeAutomatique() {
        fun t(day: Int, h: Int, m: Int = 0) = java.util.Calendar.getInstance().apply { set(2026, 11, day, h, m, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis
        assertFalse(autoBackupDue(t(1, 18), t(2, 17, 59)))  // celle d'hier 18 h suffit jusqu'à 18 h
        assertTrue(autoBackupDue(t(1, 18), t(2, 18)))       // 18 h : sauvegarde du jour
        assertFalse(autoBackupDue(t(2, 18, 1), t(2, 23)))   // déjà faite aujourd'hui
        assertTrue(autoBackupDue(t(1, 9), t(2, 8)))         // tablette éteinte hier à 18 h : rattrapée au lancement
        assertTrue(autoBackupDue(0, t(2, 8)))               // jamais faite
        assertEquals(t(1, 18), lastBackupSlot(t(2, 10)))
    }

    @Test fun peps() {
        val lots = listOf(StockLot(1, 10, 40, 1, "a"), StockLot(2, 20, 55, 2, "b"))
        // 5 barres : toutes prises dans le lot le plus ancien, à 0,40 €
        assertEquals(FifoTake(listOf(1L to 5), 200, 0), fifoTake(lots, 5))
        // 12 barres : 10 à 0,40 € puis 2 à 0,55 €
        assertEquals(FifoTake(listOf(1L to 10, 2L to 2), 510, 0), fifoTake(lots, 12))
        // les lots vides sont sautés
        assertEquals(FifoTake(listOf(2L to 1), 55, 0), fifoTake(listOf(StockLot(1, 0, 40, 1, "a"), StockLot(2, 20, 55, 2, "b")), 1))
        // lot au coût inconnu et stock insuffisant : unités sans coût connu
        assertEquals(FifoTake(listOf(3L to 2), 0, 5), fifoTake(listOf(StockLot(3, 2, null, 0, "x")), 5))
    }

    @Test fun couleurHexadecimale() {
        assertEquals(0xFF6F4E37L, parseHexColor("#6F4E37"))
        assertEquals(0xFFAABBCCL, parseHexColor("abc"))
        assertNull(parseHexColor("#12345"))
        assertNull(parseHexColor("#GGGGGG"))
        assertEquals("#6F4E37", toHexColor(0xFF6F4E37L))
    }

    @Test fun badgeDeChampion() {
        val scores = mapOf(1L to 10L, 2L to 12L, 3L to 12L)
        assertEquals(2L, championOf(scores, null))      // premier du classement
        assertEquals(3L, championOf(scores, 3L))        // égalité : le détenteur garde le badge
        assertEquals(2L, championOf(scores, 1L))        // dépassé : le badge change de main
        assertNull(championOf(mapOf(1L to 0L), null))   // personne n'a consommé
    }

    @Test fun blocageEnDeuxEtapes() {
        var s = PinState()
        fun essai(now: Long, ok: Boolean): PinCheck = pinAttempt(s, now) { ok }.also { s = it.first }.second
        assertEquals(PinCheck.Wrong(2), essai(1_000, false))
        assertEquals(PinCheck.Wrong(1), essai(2_000, false))
        assertEquals(PinCheck.Locked(33_000), essai(3_000, false))          // 3 codes faux : 30 s
        assertEquals(PinCheck.Locked(33_000), essai(10_000, true))          // même le bon code est refusé
        assertEquals(PinCheck.Wrong(2), essai(40_000, false))               // après l'attente, ça continue à compter
        assertEquals(PinCheck.Wrong(1), essai(41_000, false))
        assertEquals(PinCheck.Blocked, essai(42_000, false))                // 6 codes faux à la suite : blocage complet
        assertEquals(PinCheck.Blocked, essai(999_999, true))                // seul l'admin peut débloquer
        assertEquals(s, PinState.decode(s.encode()))                        // état relu depuis la base : identique

        // un bon code remet le compteur à zéro
        s = PinState()
        essai(1_000, false); essai(2_000, false)
        assertEquals(PinCheck.Ok, essai(3_000, true))
        assertEquals(PinCheck.Wrong(2), essai(4_000, false))

        // code admin : jamais de blocage complet, mais chaque erreur après la 3e bloque deux fois plus longtemps
        var a = PinState()
        var t = 0L
        val durees = (1..6).map { pinAttempt(a, t, canBlock = false) { false }.also { a = it.first }.second.let { r -> if (r is PinCheck.Locked) (r.until - t).also { t = r.until } else 0L.also { t += 1 } } }
        assertEquals(listOf(0L, 0L, 30_000L, 60_000L, 120_000L, 240_000L), durees)
        assertEquals(false, a.blocked)
        assertEquals(3_600_000L, fr.caisse.cafe.data.adminLockMs(20))   // plafond : 1 h
        assertEquals("2 min 30 s", fr.caisse.cafe.data.formatDuration(150_000))
    }

    @Test fun codeSaleEtAncienFormat() {
        val h = newPinHash("1234")
        assertTrue(pinMatches(h, "1234"))
        assertFalse(pinMatches(h, "0000"))
        assertTrue(h != newPinHash("1234")) // sel différent à chaque fois
    }
}
