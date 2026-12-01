package fr.caisse.cafe

import fr.caisse.cafe.data.newPinHash
import fr.caisse.cafe.data.pinMatches
import fr.caisse.cafe.data.weightedAverageCost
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
    @Test fun coutMoyenPondere() {
        // 10 unités à 0,40 € en stock + 20 achetées à 0,55 € → 0,50 €
        assertEquals(50L, weightedAverageCost(10, 40, 20, 55))
        // stock vide ou négatif : le prix d'achat devient le coût moyen
        assertEquals(55L, weightedAverageCost(-3, 40, 6, 55))
        // stock existant au coût inconnu (0) : il ne compte pas comme gratuit → 0,60 € et non 0,45 €
        assertEquals(60L, weightedAverageCost(2, 0, 6, 60))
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
