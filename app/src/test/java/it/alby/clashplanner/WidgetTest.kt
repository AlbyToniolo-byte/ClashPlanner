package it.alby.clashplanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTest {
    private val now = 1_000_000L
    private val village = Village(
        "#TEST", now - 60,
        listOf(
            Timer(Slot.BUILDER, 1, 3, now - 10, false), Timer(Slot.LAB, 2, 4, now + 50, false),
            Timer(Slot.BUILDER, 3, 5, now + 100, false), Timer(Slot.HELPER, 4, 1, now + 200, false),
        ),
        mapOf("buildings" to listOf(Item(1000015, 1, 2))),
    )
    private fun data(village: Village? = this.village, war: War? = null, key: Boolean = true) =
        WidgetData(village, war?.let { OnlineState(Ranked(0, 0, null, null), it, false, now) }, now, { "n$it" }, key) { listOf(Job(Slot.BUILDER, 0, 9, 2, now, now + 60, 10, "Gold", 0)) }

    @Test fun settingsSurviveSaving() {
        val s = WidgetSettings(setOf(Part.LAB), Look.DARK, 40, countdown = false, pictures = false, compact = true, game = false)
        assertEquals(s, widgetSettings(s.toJson(), Kind.SUMMARY))
    }

    @Test fun missingOrBrokenSettingsUseTheDefaults() {
        val base = WidgetSettings(Kind.SUMMARY.initial)
        for (json in listOf(null, "", "{}", "non json", """{"parts":["X"],"look":"X"}""")) assertEquals(base, widgetSettings(json, Kind.SUMMARY))
        assertEquals(100, widgetSettings("""{"opacity":900}""", Kind.SUMMARY).opacity)
        assertEquals("una parte che il widget non ha", Kind.BATTLE.initial, widgetSettings("""{"parts":["LAB"]}""", Kind.BATTLE).parts)
    }

    @Test fun timersSkipFinishedAndHiddenOnes() {
        val c = data().content(Kind.TIMERS, setOf(Part.BUILDER, Part.LAB))
        assertEquals(listOf("n2", "n3"), c.rows.map { it.title })
        assertEquals("2 lavori in corso", c.title)
        assertEquals("n3\u00A0→\u00A06", data().content(Kind.NEXT, setOf(Part.BUILDER)).rows.first().title)
    }

    @Test fun summaryCountsBuildersAndShowsWarOnlyWithAttacksLeft() {
        val war = War(false, "inWar", "X", 1, 2, now - 10, now + 500, 2)
        fun titles(w: War?) = data(war = w).content(Kind.SUMMARY, Kind.SUMMARY.initial)
        assertEquals(1 to 2, titles(null).pips)
        assertEquals("1 costruttore libero su 2", titles(null).title)
        assertEquals(listOf("n3", "n2", "Poi: n9\u00A0→\u00A02"), titles(null).rows.map { it.title })
        assertEquals("2 attacchi in guerra", titles(war).rows.last().title)
        assertEquals(3, titles(war.copy(attacksLeft = 0)).rows.size)
    }

    @Test fun aMoveThatCanStartHasNoCountdown() {
        val row = data().content(Kind.MOVES, setOf(Part.BUILDER)).rows.single()
        assertEquals("Adesso", row.value)
        assertNull(row.end)
        assertTrue(data().content(Kind.MOVES, setOf(Part.LAB)).rows.single().title.startsWith("Niente"))
    }

    @Test fun battleCountsDownToTheRightMoment() {
        val war = War(false, "preparation", "X", 0, 0, now + 10, now + 500, 2)
        fun content(w: War?) = data(war = w).content(Kind.BATTLE, setOf(Part.WAR))
        assertEquals(now + 10, content(war).rows.first().end)
        assertNull("in preparazione non c'è punteggio", content(war).war)
        assertEquals(now + 500, content(war.copy(start = now - 1)).rows.first().end)
        assertEquals("Guerra finita", content(war.copy(start = now - 9, end = now)).rows.first().title)
        assertEquals("Serve la chiave API", data(key = false).content(Kind.BATTLE, setOf(Part.WAR)).rows.first().title)
    }

    @Test fun withoutAVillageEveryWidgetAsksToImport() {
        for (kind in Kind.entries - Kind.BATTLE) assertEquals("Importa il villaggio per iniziare", data(village = null).content(kind, kind.initial).rows.single().title)
    }
}
