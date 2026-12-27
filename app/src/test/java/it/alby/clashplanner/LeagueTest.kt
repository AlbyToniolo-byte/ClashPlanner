package it.alby.clashplanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LeagueTest {
    private val season = 1_796_014_800L
    private val hour = 3600L
    private fun battle(at: Long, trophies: Int) = Battle("x", 3, 100, trophies, season + at)
    private fun ranked(trophies: Int, attacks: List<Battle>, defenses: List<Battle> = emptyList(), rivals: List<Int> = emptyList()) = Ranked(
        105000033, trophies, attacks.size, 1 + rivals.count { it > trophies }, season,
        (rivals.map { Rival("r", it, false) } + Rival("io", trophies, true)).sortedByDescending { it.trophies }, attacks, defenses,
    )

    @Test fun `la curva segue le battaglie e finisce sui trofei attuali`() {
        val r = ranked(70, listOf(battle(2 * hour, 40), battle(5 * hour, 40)), listOf(battle(3 * hour, -10)))
        val curve = r.curve(season + 6 * hour)
        assertEquals(listOf(0, 40, 30, 70, 70), curve.map { it.trophies })
        assertEquals(listOf(season, season + 2 * hour, season + 3 * hour, season + 5 * hour, season + 6 * hour), curve.map { it.at })
        // Se il registro non arriva all'inizio della settimana la curva parte più in alto, ma finisce comunque sul presente.
        assertEquals(30, ranked(70, listOf(battle(5 * hour, 40))).curve(season + 6 * hour).first().trophies)
    }

    @Test fun `la previsione usa il ritmo dei propri attacchi e quello degli altri`() {
        val day = 86400L
        val attacks = listOf(10, 20, 30, 40, 50).mapIndexed { i, t -> battle(i * hour, t) }
        // Due giorni passati su sette, 150 trofei da attacchi e -20 da difese.
        val r = ranked(130, attacks, listOf(battle(day, -20)), rivals = listOf(400, 200, 100))
        val o = r.outlook(total = 10, now = season + 2 * day)!!
        // 5 attacchi rimasti tra 20 e 40 trofei, difese ancora -50 nei cinque giorni.
        assertEquals(130 + 5 * 20 - 50, o.low)
        assertEquals(130 + 5 * 40 - 50, o.high)
        // Al ritmo mediano finisco a 230: se gli altri si fermano resta davanti solo chi ha 400, se continuano anche 200 e 100.
        assertEquals(2, o.best)
        assertEquals(4, o.worst)
        assertNull("con meno di tre attacchi non c'è un ritmo", ranked(50, attacks.take(2)).outlook(10, season + 2 * day))
        assertNull("il primo giorno il ritmo degli altri non si stima", r.outlook(10, season + hour * 10)!!.worst)
        assertNull("a settimana chiusa non si prevede", r.outlook(10, season + WEEK))
    }

    @Test fun `la traccia ricomincia con la settimana e si confronta con ieri`() {
        val r = ranked(100, emptyList(), rivals = listOf(200))
        var trail = (null as Trail?).add("#ME", r, season + 1000)
        trail = trail.add("#ME", r.copy(trophies = 120), season + 1500) // meno di 20 minuti: sostituisce
        assertEquals(listOf(120), trail!!.items.map { it.trophies })
        trail = trail.add("#ME", r.copy(trophies = 300, rank = 1), season + 90_000)
        assertEquals(2, trail!!.items.size)
        assertEquals(120, trail.items.dayBefore(season + 90_000 + 1000)!!.trophies)
        assertNull(trail.items.dayBefore(season + 50_000))
        assertEquals(1, trail.add("#ME", r.copy(season = season + WEEK), season + WEEK + 10)!!.items.size)
        assertEquals(1, trail.add("#ALTRO", r, season + 100_000)!!.items.size)
        assertEquals(trail, trailOf(trail.toJson()))
    }
}
