package it.alby.clashplanner

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneOffset

class DiaryTest {
    private val data = GameData(File("src/main/assets/upgrades.json").readText())
    private fun village(tag: String = "#A", vararg sections: Pair<String, List<Item>>) = Village(tag, 0, emptyList(), mapOf(*sections))
    private fun Diary?.next(v: Village, now: Long) = update(v, listOf(1, 2, 3), now, ZoneOffset.UTC)

    @Test fun `registra solo cio che sale dopo la prima lettura`() {
        val first = null.next(village("#A", "buildings" to listOf(Item(1000008, 18, 1), Item(1000008, 17, 2)), "heroes" to listOf(Item(28000000, 100, 1))), 10)
        assertTrue(first.gains.isEmpty())
        val second = first.next(village("#A", "buildings" to listOf(Item(1000008, 18, 2), Item(1000008, 17, 1)), "heroes" to listOf(Item(28000000, 103, 1))), 20)
        assertEquals(listOf(Gain(20, 1000008, 18, 1, 1), Gain(20, 28000000, 103, 1, 3)), second.gains)
        assertEquals(second.gains, second.next(village("#A", "buildings" to listOf(Item(1000008, 18, 2), Item(1000008, 17, 1))), 30).gains)
        assertEquals(1, second.points.size) // stesso giorno: un punto solo
        assertEquals(second, diaryOf(JSONObject(second.toJson().toString())))
    }

    @Test fun `un pezzo sparito e tornato non conta e un altro account riparte`() {
        val troop = village("#A", "units" to listOf(Item(4000009, 13, 1)))
        val back = null.next(troop, 10).next(village("#A"), 20).next(troop, 30)
        assertTrue(back.gains.isEmpty())
        val other = back.next(village("#B", "units" to listOf(Item(4000009, 14, 1))), 40)
        assertTrue(other.gains.isEmpty())
        assertEquals(40, other.since)
    }

    @Test fun `confronto con trenta giorni fa ma mai prima del municipio attuale`() {
        val d = Diary("#A", 0, emptyMap(), points = listOf(10L, 40L, 60L, 75L).map { Point(it, listOf(1, 2, 3)) })
        fun day(x: Diary, today: Long) = x.comparison(today, ZoneOffset.UTC)?.day
        assertEquals(40L, day(d, 75))
        assertEquals(10L, day(d, 35))
        assertEquals(null, day(d, 10))
        assertEquals(60L, day(d.copy(gains = listOf(Gain(50 * 86400L, TOWN_HALL, 19, 1, 1))), 75))
    }

    @Test fun `il completamento pesa i tempi`() {
        val steps = data[1000106]!!.steps
        val at = { level: Int -> completion(village("#A", "buildings" to listOf(Item(1000001, 19, 1), Item(1000106, level, 1))), data)[0] }
        assertEquals(1000, at(steps.last().level))
        assertEquals((steps.dropLast(1).sumOf { it.seconds } * 1000 / steps.sumOf { it.seconds }).toInt(), at(steps.last().level - 1))
    }

    @Test fun `completamento degli equipaggiamenti sui minerali lucenti`() {
        val at = { level: Int -> completion(village("#A", "buildings" to listOf(Item(1000001, 19, 1)), "equipment" to listOf(Item(90000015, level, 1))), data).last() }
        val steps = data.gear[90000015]!!.steps
        assertEquals(0, at(1))
        assertEquals(1000, at(27))
        assertEquals((steps.filter { it.level <= 20 }.sumOf { it.cost.shiny } * 1000 / steps.sumOf { it.cost.shiny }).toInt(), at(20))
        // Al municipio 10 il massimo è 15: conta solo ciò che si può fare ora.
        assertEquals(1000, completion(village("#A", "buildings" to listOf(Item(1000001, 10, 1)), "equipment" to listOf(Item(90000015, 15, 1))), data).last())
    }

    @Test fun `equipaggiamenti usciti dopo i dati della community`() {
        fun at(smithy: Int) = gearPlan(
            village("#A", "buildings" to listOf(Item(1000001, 19, 1), Item(1000070, smithy, 1)), "equipment" to listOf(Item(90000063, 29, 1))), data, emptySet(),
        ).associateBy { it.id }
        val all = at(11)
        assertEquals(listOf(33, 28000000), all.getValue(90000063).run { listOf(max, hero) }) // leggendario, Re barbaro
        assertEquals(Ores(3900, 760, 135), all.getValue(90000063).next)
        assertEquals(30, at(10).getValue(90000063).max)
    }

    @Test fun `equipaggiamenti entro il livello del fabbro, preferiti per primi`() {
        val v = village("#A", "buildings" to listOf(Item(1000001, 19, 1), Item(1000070, 5, 1)), "equipment" to listOf(Item(90000015, 13, 1), Item(90000000, 14, 1), Item(90000002, 15, 1)))
        val jobs = gearPlan(v, data, setOf(90000015))
        assertEquals(listOf(90000015, 90000000), jobs.map { it.id }) // 90000002 è già al massimo per il fabbro 5
        assertEquals(listOf(18, 15), jobs.map { it.max }) // epico e comune
        assertEquals(0, jobs[1].next.starry)
        assertEquals(jobs[1].next, jobs[1].total)
        assertEquals(28000001, jobs[0].hero)
        assertTrue(jobs[0].total.shiny > jobs[0].next.shiny)
    }

    @Test fun `equipaggiamenti prima la stella poi quelli usati in piu eserciti`() {
        val v = village("#A", "buildings" to listOf(Item(1000001, 19, 1), Item(1000070, 10, 1)),
            "equipment" to listOf(Item(90000000, 14, 1), Item(90000001, 13, 1), Item(90000002, 12, 1), Item(90000003, 11, 1)))
        assertEquals(listOf(90000000, 90000001, 90000002, 90000003), gearPlan(v, data, emptySet()).map { it.id }) // per livello
        val jobs = gearPlan(v, data, setOf(90000003), mapOf(90000001 to 1, 90000002 to 2))
        assertEquals(listOf(90000003, 90000002, 90000001, 90000000), jobs.map { it.id })
    }

    @Test fun `aspetto del livello piu vicino`() {
        assertEquals(5, closest(listOf(1, 3, 5), 9))
        assertEquals(3, closest(listOf(1, 3, 5), 4))
        assertEquals(1, closest(listOf(1, 3, 5), 0))
    }

    @Test fun `il municipio ha una data solo se il diario lo vede salire`() {
        fun th(level: Int) = village("#A", "buildings" to listOf(Item(1000001, level, 1)))
        val utc = java.time.ZoneId.of("UTC")
        val first = (null as Diary?).update(th(18), listOf(0, 0, 0, 0), 10 * 86400L, utc)
        assertEquals(null, first.townHallDay(18, utc)) // c'era già: la data non si conosce
        val second = first.update(th(19), listOf(0, 0, 0, 0), 40 * 86400L, utc).update(th(19), listOf(0, 0, 0, 0), 50 * 86400L, utc)
        assertEquals(40L, second.townHallDay(19, utc))
        assertEquals(listOf("da oggi", "1 giorno", "33 giorni"), listOf(0L, 1L, 33L).map(::elapsed))
    }
}
