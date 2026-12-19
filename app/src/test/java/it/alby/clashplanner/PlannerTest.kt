package it.alby.clashplanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.YearMonth
import java.time.ZoneId

class PlannerTest {
    private val data = GameData(File("src/main/assets/upgrades.json").readText())
    private val village = parseVillage(javaClass.getResource("/village.json")!!.readText())!!
    private val now = village.exportedAt
    private val zone = ZoneId.of("Europe/Rome")
    private fun plan(s: PlanSettings = PlanSettings()) = plan(village, data, s, now, zone)

    /** Totali calcolati a parte da uno script indipendente. */
    @Test fun `pianifica tutti i livelli mancanti una volta sola`() {
        val jobs = plan()
        assertEquals(mapOf(Slot.BUILDER to 62, Slot.LAB to 9, Slot.PET to 2), jobs.groupingBy { it.slot }.eachCount())
    }

    @Test fun `una corsia fa un lavoro alla volta e parte dopo quelli in corso`() {
        assertEquals(6, village.builders())
        val jobs = plan()
        assertEquals(6, jobs.filter { it.slot == Slot.BUILDER }.map { it.lane }.distinct().size)
        for (lane in jobs.groupBy { it.slot to it.lane }.values) lane.zipWithNext { a, b -> assertTrue(b.start >= a.end) }
        // Quattro timer su sei costruttori: due sono liberi subito.
        assertEquals(2, jobs.count { it.slot == Slot.BUILDER && it.start == now })
        assertEquals(now + 600000, jobs.first { it.slot == Slot.LAB }.start)
    }

    @Test fun `offensiva prima delle difese e mai troppi eroi insieme`() {
        val jobs = plan()
        assertEquals(listOf(true, true), jobs.filter { it.slot == Slot.BUILDER }.take(2).map { data[it.id]!!.kind == "heroes" })
        for (max in 0..3) {
            val heroes = plan(PlanSettings(maxHeroes = max)).filter { data[it.id]!!.kind == "heroes" }
            assertEquals(if (max == 0) 0 else 25, heroes.size)
            for (h in heroes) assertTrue(heroes.count { it.start <= h.start && it.end > h.start } <= max)
        }
        // Caserma delle squadre: il 12 parte appena finisce l'11 in corso e si libera un costruttore.
        assertEquals(now + 800000, jobs.single { it.id == 1000106 }.start)
    }

    @Test fun `i livelli dello stesso eroe sono in ordine`() {
        for (hero in plan().filter { data[it.id]!!.kind == "heroes" }.groupBy { it.id }.values)
            hero.zipWithNext { a, b -> assertTrue(b.level == a.level + 1 && b.start >= a.end) }
    }

    @Test fun `il Pass accorcia solo i lavori avviati nei suoi mesi`() {
        val jan = YearMonth.of(2027, 1)
        val jobs = plan(PlanSettings(passMonths = setOf(jan)))
        val discounted = jobs.filter { it.discount > 0 }
        assertTrue(discounted.isNotEmpty())
        for (j in discounted) {
            val d = java.time.Instant.ofEpochSecond(j.start).atZone(zone)
            assertTrue(YearMonth.from(d) == jan && d.dayOfMonth >= FULL_DISCOUNT_DAY)
        }
        assertTrue(jobs.maxOf { it.end } < plan().maxOf { it.end })
        assertEquals(15, PlanSettings(setOf(YearMonth.of(2026, 12)), discount = 15).discountAt(now, now, zone))
        assertEquals(0, PlanSettings(discount = 15).discountAt(now, now, zone))
    }

    @Test fun `i preferiti passano davanti e l'assistente accorcia la ricerca`() {
        val lab = plan(PlanSettings(favourites = setOf(26000001))).first { it.slot == Slot.LAB }
        assertEquals(26000001, lab.id)
        val full = data[26000001]!!.steps.single { it.level == lab.level }.seconds
        assertEquals(full * 24 / 36, lab.end - lab.start)
    }

    @Test fun `calcola il ritmo dei punti`() {
        assertEquals(100, pace(1400, 2600, now + 12 * 86400, now))
        assertEquals(1200, pace(1400, 2600, now + 60, now))
        assertNull(pace(2600, 2600, now + 60, now))
        assertNull(pace(0, 2600, now, now))
    }
}
