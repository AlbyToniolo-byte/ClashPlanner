package it.alby.clashplanner

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ArmyTest {
    private val base = "https://link.clashofclans.com/it?action=CopyArmy&army="

    @Test fun `legge eroi castello truppe e incantesimi`() {
        val army = parseArmy("Guarda: ${base}h1p9e48_17-2m1p16e4_5-7p4e53_59i1x5-1x63d4x11u1x76-16x199-1x188s3x10-1x70 bello")!!
        assertEquals(
            listOf(
                ArmyHero(28000001, false, 73000009, listOf(90000048, 90000017)),
                ArmyHero(28000002, true, 73000016, listOf(90000004, 90000005)),
                ArmyHero(28000007, false, 73000004, listOf(90000053, 90000059)),
            ), army.heroes,
        )
        assertEquals(listOf(ArmyUnit(4000076, 1), ArmyUnit(4000199, 16), ArmyUnit(4000188, 1)), army.troops)
        assertEquals(listOf(ArmyUnit(26000010, 3), ArmyUnit(26000070, 1)), army.spells)
        assertEquals(listOf(ArmyUnit(4000005, 1), ArmyUnit(4000063, 1)), army.castleTroops)
        assertEquals(listOf(ArmyUnit(26000011, 4)), army.castleSpells)
        // Ogni equipaggiamento è dell'eroe che lo porta: conferma che gli ID sono attribuiti bene.
        val data = GameData(File("src/main/assets/upgrades.json").readText())
        for (h in army.heroes) for (g in h.gear) assertEquals(h.id, data.gear.getValue(g).hero)
        val names = JSONObject(File("src/main/assets/names.json").readText())
        val ids = army.heroes.flatMap { it.gear + it.id + it.pet!! } + (army.troops + army.spells + army.castleTroops + army.castleSpells).map { it.id }
        assertTrue(ids.all { names.has("$it") })
    }

    @Test fun `accetta parti mancanti trattini in piu e doppioni`() {
        val army = parseArmy("${base}h0-1e1u1x0-2x0-")!!
        assertEquals(listOf(ArmyHero(28000000, false, null, emptyList()), ArmyHero(28000001, false, null, listOf(90000001))), army.heroes)
        assertEquals(listOf(ArmyUnit(4000000, 3)), army.troops)
        assertEquals(emptyList<ArmyUnit>(), army.spells)
    }

    @Test fun `rifiuta tutto il resto`() {
        val bad = listOf("", "ciao", "https://example.com/en?action=CopyArmy&army=u1x0", "https://link.clashofclans.com/en?action=OpenPlayerProfile&tag=ABC",
            base, "${base}u1x", "${base}u1x0z5", "${base}h0q1", "${base}u99999999999x0")
        for (text in bad) assertNull(text, parseArmy(text))
    }

    @Test fun `salva piu eserciti e rinomina senza doppioni`() {
        val saved = emptyList<SavedArmy>().with(SavedArmy("Draghi \"aria\"", "a")).with(SavedArmy("Golem", "b")).with(SavedArmy("Draghi", "a"))
        assertEquals(listOf(SavedArmy("Draghi", "a"), SavedArmy("Golem", "b")), saved)
        val odd = listOf(SavedArmy("Più \"forte\" 🐉", parseArmy("${base}u1x0")!!.url))
        assertEquals(odd, savedArmies(odd.toJson()))
        assertEquals(emptyList<SavedArmy>(), savedArmies("[]"))
    }

    @Test fun `conta gli eserciti che usano ogni truppa`() {
        val bases = GameData(File("src/main/assets/upgrades.json").readText()).bases
        // 26 superbarbaro, 195 squadra di barbari e arcieri. Il drago (8) è solo nel castello.
        val armies = listOf("h0p4e8_14u1x26-2x0s1x2i1x8", "h0p4e8u1x195", "u3x1").mapIndexed { i, code -> SavedArmy("$i", base + code) }
        assertEquals(mapOf(4000026 to 1, 4000000 to 2, 26000002 to 1, 73000004 to 2, 90000008 to 2, 90000014 to 1, 4000195 to 1, 4000001 to 2), armyUses(armies, bases))
    }
}
