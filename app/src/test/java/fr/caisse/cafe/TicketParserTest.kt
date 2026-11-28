package fr.caisse.cafe

import fr.caisse.cafe.data.CourseLine
import fr.caisse.cafe.data.newPinHash
import fr.caisse.cafe.data.pinMatches
import fr.caisse.cafe.data.weightedAverageCost
import fr.caisse.cafe.data.championOf
import fr.caisse.cafe.ui.parseHexColor
import fr.caisse.cafe.ui.toHexColor
import org.junit.Assert.assertNull
import fr.caisse.cafe.ui.parseTicket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TicketParserTest {
    @Test fun extraitArticlesEtIgnoreTotaux() {
        val rows = listOf(
            "CARREFOUR MARKET",
            "NATURE VALLEY MIEL 2,49 €",
            "2 x POWERADE 1,25 2,50",
            "CACAHUETES 1.89 A",
            "SOUS-TOTAL 6,88",
            "TOTAL A PAYER 6,88 €",
            "CB 6,88",
        )
        assertEquals(
            listOf(CourseLine("NATURE VALLEY MIEL", 249, 1), CourseLine("POWERADE", 250, 2), CourseLine("CACAHUETES", 189, 1)),
            parseTicket(rows),
        )
    }

    @Test fun coutMoyenPondere() {
        // 10 unités à 0,40 € en stock + 20 achetées à 0,55 € → 0,50 €
        assertEquals(50L, weightedAverageCost(10, 40, 20, 55))
        // stock vide ou négatif : le prix d'achat devient le coût moyen
        assertEquals(55L, weightedAverageCost(-3, 40, 6, 55))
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

    @Test fun codeSaleEtAncienFormat() {
        val h = newPinHash("1234")
        assertTrue(pinMatches(h, "1234"))
        assertFalse(pinMatches(h, "0000"))
        assertTrue(h != newPinHash("1234")) // sel différent à chaque fois
    }
}
