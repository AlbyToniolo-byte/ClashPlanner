package it.alby.clashplanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

class TimelineTest {
    private val data = GameData(File("src/main/assets/upgrades.json").readText())
    private val village = parseVillage(javaClass.getResource("/village.json")!!.readText())!!
    private val now = village.exportedAt
    private val zone = ZoneId.of("Europe/Rome")
    private fun time(text: String) = OffsetDateTime.parse(text).toEpochSecond()

    @Test fun `ogni lavoro sta sulla corsia di chi lo fa, dopo quello in corso`() {
        val jobs = plan(village, data, PlanSettings(), now, zone)
        val tracks = tracks(village, jobs, now)
        assertEquals(List(6) { Slot.BUILDER to it } + (Slot.LAB to 0) + (Slot.PET to 0), tracks.map { it.slot to it.number })
        assertEquals(jobs.toSet(), tracks.flatMap { it.spans }.mapNotNull { it.job }.toSet())
        assertEquals(5, tracks.sumOf { t -> t.spans.count { it.start == null } })
        for (t in tracks) t.spans.zipWithNext { a, b -> assertTrue(b.start!! >= a.end) }
        val lab = village.timers.single { it.slot == Slot.LAB }
        assertEquals(Span(lab.id, lab.level + 1, null, lab.endsAt, helped = true), tracks.single { it.slot == Slot.LAB }.spans.first())
    }

    @Test fun `il goblin ha una riga sua e una corsia vuota non compare`() {
        val goblin = village.copy(timers = village.timers + Timer(Slot.BUILDER, 1000008, 5, now + 500, helped = false, extra = true))
        val tracks = tracks(goblin, emptyList(), now)
        assertEquals(listOf(0, 1, 2, 3, null), tracks.filter { it.slot == Slot.BUILDER }.map { it.number })
        assertTrue(tracks.none { it.slot == Slot.PET })
        assertTrue(tracks(goblin, emptyList(), now + 86400 * 365).isEmpty())
    }

    @Test fun `i giorni restano larghi uguali al cambio dell'ora`() {
        val axis = Axis(LocalDate.of(2027, 3, 27), 8, zone)
        assertEquals(0f, axis.at(time("2027-03-26T10:00:00+01:00")))
        assertEquals(1f, axis.at(time("2027-03-28T00:00:00+01:00")))
        assertEquals(2f, axis.at(time("2027-03-29T00:00:00+02:00")))
        assertEquals(2.5f, axis.at(time("2027-03-29T12:00:00+02:00")))
        assertEquals(8f, axis.at(time("2027-05-01T00:00:00+02:00")))
    }

    @Test fun `il tocco prende il lavoro piu vicino anche se dura pochi minuti`() {
        val axis = Axis(LocalDate.of(2027, 1, 10), 8, zone)
        val start = time("2027-01-10T00:00:00+01:00")
        fun span(id: Int, from: Long, to: Long) = Span(id, 2, start + from, start + to)
        val short = span(1, 43200, 43800)
        val next = span(2, 43800, 44400)
        val far = span(3, 86400 * 20, 86400 * 21)
        val track = Track(Slot.BUILDER, 0, listOf(short, next, far))
        assertEquals(short, track.near(0.4f, 0.2f, axis))
        assertEquals(next, track.near(0.6f, 0.2f, axis))
        assertEquals(null, track.near(3f, 0.2f, axis))
        assertEquals(null, track.near(8f, 0.2f, axis)) // fuori dalla finestra
    }
}
