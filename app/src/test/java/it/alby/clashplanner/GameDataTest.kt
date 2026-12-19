package it.alby.clashplanner

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GameDataTest {
    private val items = JSONObject(File("src/main/assets/upgrades.json").readText()).getJSONObject("items")
    private fun step(id: Int, level: Int) = items.getJSONObject("$id").getJSONObject("steps").getJSONObject("$level")

    /** Un timer più lungo della durata prevista rivelerebbe dati vecchi o spostati di un livello. */
    @Test fun `i timer rientrano nelle durate del database`() {
        val village = parseVillage(javaClass.getResource("/export.json")!!.readText())!!
        for (t in village.timers.filter { it.slot != Slot.HELPER }) {
            val seconds = step(t.id, t.level + 1).getLong("seconds")
            assertTrue("${t.id}: ${t.endsAt - village.exportedAt} > $seconds", t.endsAt - village.exportedAt <= seconds)
        }
    }

    @Test fun `i costi sono attribuiti al livello di arrivo`() {
        assertEquals(26_000_000, step(1000106, 11).getInt("cost")) // edificio
        assertEquals(28_000_000, step(4000009, 14).getInt("cost")) // truppa: nei dati originali sta nella riga 13
        assertEquals(19, step(4000009, 14).getInt("townHall"))
    }
}
