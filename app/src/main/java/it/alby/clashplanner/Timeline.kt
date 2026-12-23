package it.alby.clashplanner

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Un lavoro sulla linea del tempo. [job] è null per quelli già in corso: di loro l'esportazione dice solo la fine. */
data class Span(val id: Int, val level: Int, val start: Long?, val end: Long, val job: Job? = null, val helped: Boolean = false)

/** [number] è null per il goblin temporaneo. */
data class Track(val slot: Slot, val number: Int?, val spans: List<Span>)

/** Una riga per ogni corsia del piano, più i goblin al lavoro; quelle senza lavori restano fuori. */
fun tracks(village: Village, jobs: List<Job>, now: Long): List<Track> {
    fun running(t: Timer) = Span(t.id, t.level + 1, null, t.endsAt, helped = t.helped)
    val queued = jobs.groupBy { it.slot to it.lane }
    val lanes = village.lanes(now).map { lane ->
        Track(lane.slot, lane.number, listOfNotNull(lane.timer?.let(::running)) + queued[lane.slot to lane.number].orEmpty().map { Span(it.id, it.level, it.start, it.end, it, it.helped) })
    }
    val goblins = village.timers.filter { it.extra && it.endsAt > now && it.slot in setOf(Slot.BUILDER, Slot.LAB, Slot.PET) }.map { Track(it.slot, null, listOf(running(it))) }
    return (lanes + goblins).filter { it.spans.isNotEmpty() }.sortedBy { it.slot }
}

/** Giorni di calendario larghi tutti uguali: le date restano allineate anche quando cambia l'ora. [columns] comprende oggi. */
class Axis(val first: LocalDate, val columns: Int, private val zone: ZoneId) {
    private fun midnight(day: LocalDate) = day.atStartOfDay(zone).toEpochSecond()

    /** Posizione in giorni dall'inizio, limitata alla finestra mostrata. */
    fun at(seconds: Long): Float {
        val day = Instant.ofEpochSecond(seconds).atZone(zone).toLocalDate()
        val start = midnight(day)
        val part = (seconds - start).toFloat() / (midnight(day.plusDays(1)) - start)
        return (day.toEpochDay() - first.toEpochDay() + part).coerceIn(0f, columns.toFloat())
    }

    fun from(span: Span) = span.start?.let(::at) ?: 0f
    fun shows(span: Span) = from(span) < columns && at(span.end) > 0f
}

/** Il lavoro toccato, o il più vicino entro [reach] giorni: quelli brevi sono più sottili di un dito. */
fun Track.near(day: Float, reach: Float, axis: Axis): Span? = spans.filter(axis::shows)
    .map { it to maxOf(axis.from(it) - day, day - axis.at(it.end), 0f) }.filter { it.second <= reach }.minByOrNull { it.second }?.first
