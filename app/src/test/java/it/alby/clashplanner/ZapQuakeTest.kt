package it.alby.clashplanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ZapQuakeTest {
    private val data = ZapData(File("src/main/assets/zapquake.json").readText())
    private fun hp(id: Int, townHall: Int) = data.defenses.getValue(id).run { hitpoints(maxLevel(townHall)!!) }
    private fun solve(hitpoints: Int, lightning: Int, quake: Int) = combos(hitpoints, data.lightning[lightning - 1], data.earthquake[quake - 1])
    private fun zapsAfter(quakes: Int, hitpoints: Int, lightning: Int, quake: Int): Int {
        val zap = data.lightning[lightning - 1]
        return (hitpoints - quakeDamage(hitpoints, data.earthquake[quake - 1], quakes) + zap - 1) / zap
    }

    /** Esempio delle note di versione di Supercell del 2015: 25%, poi 25/3, 25/5 e 25/7 dei punti vita massimi. */
    @Test fun `i terremoti ripetuti seguono l'esempio ufficiale`() {
        assertEquals(250, data.earthquake[3])
        assertEquals(listOf(0, 2500, 2500 + 833, 2500 + 833 + 500, 2500 + 833 + 500 + 357), (0..4).map { quakeDamage(10_000, 250, it) })
    }

    /** Esempio della wiki: la Difesa aerea 6 cade con 4 fulmini di livello 5, oppure con 4 di livello 4 e un terremoto qualsiasi. */
    @Test fun `la Difesa aerea 6 cade come nell'esempio pubblicato`() {
        val hitpoints = data.defenses.getValue(1000012).hitpoints(6)
        assertEquals(4, zapsAfter(0, hitpoints, 5, 1))
        assertEquals(5, zapsAfter(0, hitpoints, 4, 1))
        assertEquals(4, zapsAfter(1, hitpoints, 4, 1))
    }

    /** Righe della tabella WebHat (THIRD_PARTY.md): fulmini necessari dopo 0 e 1 terremoto, con difese e incantesimi al massimo. */
    @Test fun `i conteggi coincidono con la tabella pubblicata`() {
        val table = listOf(
            listOf(11, 1000021, 8, 5) to listOf(7, 5), listOf(11, 1000031, 8, 5) to listOf(10, 7), listOf(16, 1000067, 11, 7) to listOf(9, 7),
            listOf(16, 1000012, 11, 7) to listOf(3, 3), listOf(18, 1000027, 13, 8) to listOf(8, 6), listOf(18, 1000079, 13, 8) to listOf(7, 5),
            listOf(19, 1000077, 14, 8) to listOf(8, 6), listOf(19, 1000108, 14, 8) to listOf(9, 7), listOf(19, 1000028, 14, 8) to listOf(2, 1),
        )
        for ((key, expected) in table) {
            val (townHall, id, lightning, quake) = key
            assertEquals("$key", expected, (0..1).map { zapsAfter(it, hp(id, townHall), lightning, quake) })
        }
    }

    @Test fun `le combinazioni sono in ordine di spazio con danno di troppo e punti vita residui`() {
        // Scagliapietre 7, 5800 PV: 9 fulmini da 720 oppure 6 dopo un terremoto (4118 PV). Con due ne bastano 5, a parità di spazio.
        assertEquals(listOf(Combo(6, 1, 7, 202, 518), Combo(5, 2, 7, 42, 678), Combo(9, 0, 9, 680, 40)), solve(5800, 13, 8))
        for (d in data.defenses.values) for (level in 1..d.levels.size) for (lightning in 1..14) for (quake in 1..8) {
            val found = solve(d.hitpoints(level), lightning, quake)
            assertTrue(found.any { it.earthquakes == 0 })
            found.zipWithNext { a, b -> assertTrue(a.space <= b.space) }
            for (c in found) {
                val left = d.hitpoints(level) - quakeDamage(d.hitpoints(level), data.earthquake[quake - 1], c.earthquakes)
                val zap = data.lightning[lightning - 1]
                assertEquals(c.spare, c.lightnings * zap - left)
                assertEquals(c.short, left - (c.lightnings - 1) * zap)
                assertTrue(c.spare >= 0 && c.short > 0)
            }
        }
    }

    @Test fun `la supercarica aggiunge punti vita solo all'ultimo livello e dal suo municipio`() {
        val tower = data.defenses.getValue(1000027)
        assertEquals(listOf(5100, 5100, 5300), (0..2).map { tower.hitpoints(12, it) })
        assertEquals(listOf(2, 0, 0), listOf(tower.maxCharge(12, 18), tower.maxCharge(11, 18), tower.maxCharge(12, 17)))
        assertEquals(0, data.defenses.getValue(1000012).maxCharge(17, 19))
        // Con 14 fulmini da 380 la carica costa un incantesimo in più.
        assertEquals(14 to 14, combos(5100, 380, 0).single().space to combos(5300, 380, 0).single().space)
        assertEquals(1 + combos(5100, 510, 0).single().space, combos(5300, 510, 0).single().space)
    }

    /** Lo dicono anche le note ufficiali: la serie cresce troppo piano. Il conto regge comunque un terremoto ipotetico che bastasse da solo. */
    @Test fun `nessun terremoto reale distrugge da solo una difesa`() {
        for (permille in data.earthquake) assertTrue(quakeDamage(6000, permille, 100) < 6000)
        assertEquals(Combo(0, 1, 1, 0, 0), combos(1000, 400, 1000).first())
        assertEquals(emptyList<Combo>(), combos(1000, 0, 290))
        assertEquals(listOf(Combo(3, 0, 3, 200, 200)), combos(1000, 400, 0))
    }

    private fun gear(id: Int, on: Int, level: Int) = data.gear.getValue(id).on(on, level)

    /** Livelli dopo il bilanciamento di Supercell del 26/5/2026: Freccia 9, 12, 15 e 18, Zaino 21 e 27. */
    @Test fun `il danno degli equipaggiamenti segue il bilanciamento ufficiale`() {
        assertEquals(listOf(1100, 1200, 1350, 1500), listOf(9, 12, 15, 18).map { gear(90000017, 1000067, it) })
        assertEquals(listOf(1875, 2150), listOf(21, 27).map { gear(90000053, 1000067, it) })
        assertEquals(listOf(18, 27, 27), listOf(90000017, 90000053, 90000022).map { data.gear.getValue(it).damage.size })
        assertEquals(listOf(0, 3000), listOf(0, 18).map { gear(90000017, AIR_DEFENSE, it) })
        for (g in data.gear.values) assertEquals(g.damage.sorted(), g.damage)
    }

    @Test fun `gli equipaggiamenti tolgono punti vita prima degli incantesimi`() {
        // Scagliapietre 7, 5800 PV. Freccia 18 e Zaino 27 tolgono 3650: ne restano 2150, 468 dopo un terremoto calcolato sui 5800.
        val pair = gear(90000017, 1000067, 18) + gear(90000053, 1000067, 27)
        assertEquals(listOf(Combo(1, 1, 2, 252, 468), Combo(0, 2, 2, 92, 0), Combo(3, 0, 3, 10, 710)), combos(5800, 720, 290, pair))
        // Sfera infuocata 27: restano 1700 PV, un terremoto ne toglie 1682 e il secondo basta da solo.
        assertEquals(listOf(Combo(1, 1, 2, 702, 18), Combo(0, 2, 2, 542, 0), Combo(3, 0, 3, 460, 260)), combos(5800, 720, 290, 4100))
        // Anche senza Fulmine, purché non resti nulla.
        assertEquals(listOf(Combo(0, 2, 2, 542, 0)), combos(5800, 0, 290, 4100))
        assertEquals(emptyList<Combo>(), combos(5800, 0, 290, 1000))
        // La Difesa aerea 17 cade con la sola freccia, che lì vale doppio.
        assertEquals(listOf(Combo(0, 0, 0, 850, 0)), combos(2150, 720, 290, gear(90000017, AIR_DEFENSE, 18)))
    }

    /** Municipio e depositi resistono ai fulmini e restano fuori. Il castello c'è, perché terremoti ed equipaggiamenti lo danneggiano. */
    @Test fun `solo il castello è immune al Fulmine`() {
        assertTrue(listOf(TOWN_HALL, 1000003, 1000005, 1000024).none { it in data.defenses })
        assertEquals(24, data.defenses.size)
        assertEquals(setOf(CLAN_CASTLE), data.defenses.filterValues { it.lightningProof }.keys)
        assertEquals(listOf(null, 600, 5600, 6200), listOf(2, 3, 16, 19).map { th -> data.defenses.getValue(CLAN_CASTLE).run { maxLevel(th)?.let { hitpoints(it) } } })
    }

    /** La prima combinazione è quella che l'app imposta da sola. */
    @Test fun `la combinazione proposta basta e con un fulmine in meno no`() {
        for ((id, d) in data.defenses) for (level in 1..d.levels.size) for (used in listOf(0, 9, 18)) {
            val hitpoints = d.hitpoints(level)
            val gear = if (used == 0) 0 else gear(90000017, id, used)
            val lightning = if (d.lightningProof) 0 else 720
            val best = combos(hitpoints, lightning, 290, gear).firstOrNull() ?: continue
            fun left(lightnings: Int) = remaining(hitpoints, lightning, 290, gear, lightnings, best.earthquakes)
            assertEquals(-best.spare, left(best.lightnings))
            assertTrue(left(best.lightnings) <= 0)
            if (best.lightnings > 0) assertTrue(left(best.lightnings - 1) > 0)
        }
        // Scagliapietre 7 con Freccia 18 e Zaino 27: un fulmine e un terremoto bastano, senza il terremoto no.
        assertEquals(listOf(-252, 1430), listOf(1, 0).map { remaining(5800, 720, 290, 3650, 1, it) })
    }

    /** La wiki indica Sfera infuocata e 1 o 2 terremoti come modo usuale di abbattere il castello. */
    @Test fun `il castello cade con equipaggiamenti e terremoti`() {
        val gear = listOf(90000017 to 18, 90000053 to 27, 90000022 to 27).associate { (id, level) -> id to gear(id, CLAN_CASTLE, level) }
        fun solve(hitpoints: Int) = quakeCombos(hitpoints, 290, gear).map { (g, c) -> g.map { it - 90000000 }.toSet() to c.earthquakes }
        // Castello 15, 6200 PV: un terremoto ne toglie 1798, due 2397, tre 2756.
        assertEquals(listOf(setOf(53, 22) to 0, setOf(17, 22) to 1, setOf(22) to 2, setOf(17, 53) to 3), solve(6200))
        assertEquals("con la Sfera 27 il castello 11 vuole un terremoto, il 14 due", listOf(1, 2), listOf(5400, 6000).map { hp -> solve(hp).first { it.first == setOf(22) }.second })
        assertEquals("i soli terremoti non bastano", emptyList<Any>(), quakeCombos(6200, 290, emptyMap()))
    }

    @Test fun `il livello proposto e il massimo del municipio`() {
        val air = data.defenses.getValue(1000012)
        assertEquals(listOf(null, 1 + 1, 6, 17), listOf(3, 4, 8, 19).map(air::maxLevel))
        // L'Artiglieria Aquila si fonde nel municipio 17.
        assertEquals(listOf(null, 2, 7, null), listOf(10, 11, 16, 17).map(data.defenses.getValue(1000031)::maxLevel))
        assertEquals(1..19, data.townHalls)
    }
}
