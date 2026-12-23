package it.alby.clashplanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalTime
import java.time.OffsetDateTime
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
        assertEquals(village.timers.single { it.slot == Slot.LAB }.endsAt, jobs.first { it.slot == Slot.LAB }.start)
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
        assertEquals(village.timers.single { it.id == 1000106 }.endsAt, jobs.single { it.id == 1000106 }.start)
    }

    @Test fun `un lavoro finito in anticipo libera il laboratorio senza contare due volte il livello`() {
        val lab = village.timers.single { it.slot == Slot.LAB }
        val updated = village.withLevels(mapOf(lab.id to ApiLevel(lab.level + 1, now)))
        assertEquals(now, updated.timers.single { it.slot == Slot.LAB }.endsAt)
        val jobs = plan(updated, data, PlanSettings(), now, zone)
        assertEquals(now, jobs.first { it.slot == Slot.LAB }.start)
        assertEquals(plan().count { it.slot == Slot.LAB }, jobs.count { it.slot == Slot.LAB })
        assertTrue(jobs.none { it.id == lab.id && it.level <= lab.level + 1 })
    }

    @Test fun `l'API non abbassa livelli e non sposta timer in corso`() {
        val lab = village.timers.single { it.slot == Slot.LAB }
        assertEquals(village, village.withLevels(mapOf(lab.id to ApiLevel(lab.level, now))))
        assertEquals(village, village.withLevels(mapOf(lab.id to ApiLevel(1, now))))
    }

    @Test fun `l'apprendista segue un lavoro alla volta`() {
        val helped = plan().filter { it.slot == Slot.BUILDER && it.helped }.sortedBy { it.start }
        assertTrue(helped.size > 5)
        assertTrue(helped.first().start >= village.timers.single { it.id == 1000106 }.endsAt)
        helped.zipWithNext { a, b -> assertTrue(b.start >= a.end) }
        for (j in helped) assertEquals(data[j.id]!!.steps.single { it.level == j.level }.seconds * 23 / 31, j.end - j.start)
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
            assertTrue(YearMonth.from(d) == jan)
        }
        assertTrue(jobs.maxOf { it.end } < plan().maxOf { it.end })
        assertEquals(15, PlanSettings(setOf(YearMonth.of(2026, 12)), discount = 15).discountAt(now, now, zone))
        assertEquals(0, PlanSettings(discount = 15).discountAt(now, now, zone))
    }

    @Test fun `lo sconto del pass sale a gradini e riparte ogni mese`() {
        val jan = YearMonth.of(2027, 1)
        fun day(d: Int) = jan.atDay(d).atTime(12, 0).atZone(zone).toEpochSecond()
        val future = PlanSettings(setOf(jan))
        assertEquals(listOf(5, 5, 10, 10, 15, 15, 20, 20), listOf(1, 3, 4, 6, 7, 9, 10, 31).map { future.discountAt(day(it), now, zone) })
        // Nel mese in corso oggi vale quello indicato, mai meno del 5%; poi può solo salire.
        assertEquals(listOf(5, 10, 20), listOf(2, 4, 10).map { future.discountAt(day(it), day(2), zone) })
        assertEquals(listOf(15, 15, 20), listOf(2, 4, 10).map { future.copy(discount = 15).discountAt(day(it), day(2), zone) })
    }

    @Test fun `i preferiti passano davanti e l'assistente accorcia la ricerca`() {
        val lab = plan(PlanSettings(favourites = setOf(26000001))).first { it.slot == Slot.LAB }
        assertEquals(26000001, lab.id)
        val full = data[26000001]!!.steps.single { it.level == lab.level }.seconds
        assertEquals(full * 23 / 35, lab.end - lab.start)
    }

    @Test fun `il fabbro al livello 10 e il primo lavoro dei costruttori`() {
        val buildings = village.sections.getValue("buildings").filter { it.id != 1000070 } + Item(1000070, 10, 1)
        val first = plan(village.copy(sections = village.sections + ("buildings" to buildings)), data, PlanSettings(), now, zone).first { it.slot == Slot.BUILDER }
        assertEquals(listOf(1000070L, 11L, 31_000_000L, 1_339_200L, now), listOf(first.id.toLong(), first.level.toLong(), first.cost, first.end - first.start, first.start))
    }

    @Test fun `in laboratorio prima la stella poi le truppe usate in piu eserciti`() {
        fun order(jobs: List<Job>) = jobs.filter { it.slot == Slot.LAB }.map { it.id }.distinct()
        val usual = order(plan())
        val (one, two, star) = usual.reversed()
        val jobs = plan(village, data, PlanSettings(favourites = setOf(star)), now, zone, mapOf(one to 1, two to 2))
        assertEquals(listOf(star, two, one) + (usual - setOf(star, two, one)), order(jobs))
        assertEquals(plan().filter { it.slot == Slot.BUILDER }, jobs.filter { it.slot == Slot.BUILDER })
    }

    private fun at(month: Int, day: Int, year: Int = 2027) = java.time.LocalDate.of(year, month, day).atStartOfDay(zone).toEpochSecond()

    @Test fun `la lega occupa i giorni dal 2 all'11 estremi compresi`() {
        assertEquals(null, leagueEnd(at(12, 20, 2026), at(1, 2), zone)) // finisce appena prima
        assertEquals(at(1, 12), leagueEnd(at(12, 20, 2026), at(1, 2) + 1, zone))
        assertEquals(at(1, 12), leagueEnd(at(1, 12) - 1, at(1, 15), zone))
        assertEquals(null, leagueEnd(at(1, 12), at(2, 2), zone)) // parte appena dopo
        assertEquals(at(1, 12), leagueEnd(at(1, 1), at(1, 20), zone)) // la contiene
        assertEquals(at(3, 12), leagueEnd(at(2, 12), at(3, 3), zone))
    }

    @Test fun `gli eroi restano liberi durante la lega senza perdere livelli ne fermare gli altri lavori`() {
        val free = PlanSettings(freeInLeague = true)
        fun heroes(jobs: List<Job>) = jobs.filter { data[it.id]!!.kind == "heroes" }
        fun inLeague(j: Job) = generateSequence(java.time.Instant.ofEpochSecond(j.start).atZone(zone).toLocalDate()) { it.plusDays(1) }
            .takeWhile { it.atStartOfDay(zone).toEpochSecond() < j.end }.any { it.dayOfMonth in 2..11 }
        assertTrue(heroes(plan()).any(::inLeague)) // senza la regola succede, quindi la prova conta
        val jobs = plan(free)
        assertTrue(heroes(jobs).none(::inLeague))
        fun levels(l: List<Job>) = l.map { it.id to it.level }.sortedWith(compareBy({ it.first }, { it.second }))
        assertEquals(levels(plan()), levels(jobs))
        assertTrue(jobs.any { it.slot == Slot.BUILDER && inLeague(it) })
        assertEquals(plan().filter { it.slot != Slot.BUILDER }, jobs.filter { it.slot != Slot.BUILDER })
        // Con zero eroi ammessi non deve aspettare una lega dopo l'altra all'infinito.
        assertEquals(0, heroes(plan(free.copy(maxHeroes = 0))).size)
    }

    @Test fun `le risorse contano i lavori che partono entro il termine`() {
        fun job(start: Long, cost: Long, resource: String) = Job(Slot.BUILDER, 0, 1, 1, start, start + 99, cost, resource, 0)
        val jobs = listOf(job(now, 10, "Gold"), job(now + 7 * 86400 - 1, 5, "Gold"), job(now + 7 * 86400, 100, "Gold"), job(now + 5, 7, "Dark Elixir"))
        assertEquals(mapOf("Gold" to 15L, "Dark Elixir" to 7L), needed(jobs, now, 7))
        assertEquals(115L, needed(jobs, now, 30)["Gold"])
        assertEquals(setOf("Gold", "Elixir", "Dark Elixir"), needed(plan(), now, 30).keys)
    }

    private fun hours(from: String, to: String) = PlanSettings(onlyActive = true, activeFrom = LocalTime.parse(from), activeTo = LocalTime.parse(to))
    private fun time(local: String, offset: String) = OffsetDateTime.parse("$local:00$offset").toEpochSecond()
    private fun levels(l: List<Job>) = l.map { it.id to it.level }.sortedWith(compareBy({ it.first }, { it.second }))

    @Test fun `nessun lavoro parte fuori dalle ore attive e nessun livello si perde`() {
        assertTrue(plan().any { java.time.Instant.ofEpochSecond(it.start).atZone(zone).hour < 8 }) // senza la regola succede
        for ((from, to) in listOf("08:00" to "23:00", "10:00" to "01:00", "02:30" to "02:45", "23:30" to "00:10")) {
            val s = hours(from, to).copy(freeInLeague = true, passMonths = setOf(YearMonth.of(2027, 1), YearMonth.of(2027, 3)))
            val jobs = plan(s)
            for (j in jobs) {
                val t = java.time.Instant.ofEpochSecond(j.start).atZone(zone).toLocalTime()
                assertTrue("$from–$to: $t", if (s.activeFrom < s.activeTo) t >= s.activeFrom && t < s.activeTo else t >= s.activeFrom || t < s.activeTo)
                // Sconto e lega valgono all'ora di partenza vera, non a quella in cui la corsia si è liberata.
                assertEquals(s.discountAt(j.start, now, zone), j.discount)
                if (data[j.id]!!.kind == "heroes") assertEquals(null, leagueEnd(j.start, j.end, zone))
            }
            assertEquals(levels(plan()), levels(jobs))
            for (lane in jobs.groupBy { it.slot to it.lane }.values) lane.zipWithNext { a, b -> assertTrue(b.start >= a.end) }
            for (h in jobs.filter { data[it.id]!!.kind == "heroes" }) assertTrue(jobs.count { data[it.id]!!.kind == "heroes" && it.start <= h.start && it.end > h.start } <= 2)
        }
    }

    @Test fun `con la regola spenta o la fascia vuota il piano non cambia`() {
        assertEquals(plan(), plan(hours("10:00", "11:00").copy(onlyActive = false)))
        assertEquals(plan(), plan(hours("08:00", "08:00")))
    }

    @Test fun `la fascia include l'inizio, esclude la fine e puo passare la mezzanotte`() {
        val day = hours("08:00", "23:00")
        val open = time("2027-01-10T08:00", "+01:00")
        assertEquals(open, day.opening(open - 1, zone))
        assertEquals(open, day.opening(open, zone))
        val close = time("2027-01-10T23:00", "+01:00")
        assertEquals(close - 1, day.opening(close - 1, zone))
        assertEquals(time("2027-01-11T08:00", "+01:00"), day.opening(close, zone))
        val night = hours("10:00", "01:00")
        assertEquals(time("2027-01-11T00:59", "+01:00"), night.opening(time("2027-01-11T00:59", "+01:00"), zone))
        assertEquals(time("2027-01-11T10:00", "+01:00"), night.opening(time("2027-01-11T01:00", "+01:00"), zone))
    }

    @Test fun `le ore attive seguono l'orologio anche quando cambia l'ora`() {
        val day = hours("08:00", "23:00")
        assertEquals(time("2027-03-28T08:00", "+02:00"), day.opening(time("2027-03-27T23:30", "+01:00"), zone))
        assertEquals(time("2027-10-31T08:00", "+01:00"), day.opening(time("2027-10-30T23:30", "+02:00"), zone))
        // Il 28 marzo le 2:30 non esistono: si apre alle 3:00, oppure il giorno dopo se la fascia è tutta nell'ora saltata.
        val eve = time("2027-03-28T01:00", "+01:00")
        assertEquals(time("2027-03-28T03:00", "+02:00"), hours("02:30", "05:00").opening(eve, zone))
        assertEquals(time("2027-03-29T02:15", "+02:00"), hours("02:15", "02:45").opening(eve, zone))
        // Il 31 ottobre le 2:30 capitano due volte.
        assertEquals(time("2027-10-31T02:30", "+01:00"), hours("02:30", "02:45").opening(time("2027-10-31T02:50", "+02:00"), zone))
        assertEquals(time("2027-10-31T02:00", "+01:00"), hours("01:00", "02:30").opening(time("2027-10-31T02:45", "+02:00"), zone))
    }

    @Test fun `fuori orario si vede comunque la prossima mossa`() {
        val s = hours("08:00", "23:00")
        val night = time("2027-01-10T23:30", "+01:00")
        val open = s.opening(night, zone)
        val jobs = plan(village, data, s, night, zone)
        assertTrue(jobs.none { it.start <= night })
        val moves = nextMoves(jobs, night, open)
        assertTrue(moves.isNotEmpty() && moves.all { it.start == open })
        assertEquals(moves, nextMoves(jobs, open, open))
        // Se alla riapertura sono ancora tutti occupati, si mostra il primo che parte.
        val later = jobs.filter { it.start > open }
        assertEquals(later.minOf { it.start }, nextMoves(later, night, open).single().start)
        assertTrue(nextMoves(emptyList(), night, open).isEmpty())
    }
}
