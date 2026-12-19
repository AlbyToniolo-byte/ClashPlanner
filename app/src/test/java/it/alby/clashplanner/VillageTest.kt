package it.alby.clashplanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VillageTest {
    private val text = javaClass.getResource("/export.json")!!.readText()
    private val village = parseVillage(text)!!
    private val at = 1797724800L

    @Test fun `legge i timer ordinati per fine`() {
        val jobs = village.timers.filter { it.slot != Slot.HELPER }
        assertEquals(listOf(30000L, 200000, 280000, 350000, 370000, 600000, 800000).map { at + it }, jobs.map { it.endsAt })
        assertEquals(6, jobs.count { it.slot == Slot.BUILDER })
        assertEquals(listOf(4000009), jobs.filter { it.slot == Slot.LAB }.map { it.id })
        assertEquals(setOf(1000106, 4000009), jobs.filter { it.helped }.map { it.id }.toSet())
        assertEquals(2, village.timers.count { it.slot == Slot.HELPER })
    }

    @Test fun `somma gli edifici uguali`() =
        assertEquals(Item(1000013, 18, 4), village.sections["buildings"]!!.single { it.id == 1000013 })

    @Test fun `trova i timer nei moduli annidati`() {
        val nested = text.replace("\"data\":102000033,\"lvl\":2", "\"data\":102000033,\"lvl\":2,\"timer\":50")
        assertEquals(102000033, parseVillage(nested)!!.timers.first().id)
    }

    @Test fun `rifiuta testo che non e un esportazione`() =
        listOf("", "ciao", "{", "{}", "[1]", """{"tag":"#A"}""", text.dropLast(40)).forEach { assertNull(it, parseVillage(it)) }

    @Test fun `avvisa una volta sola e trova il prossimo`() {
        val first = at + 30000
        assertEquals(emptyList<Timer>(), village.finishedBetween(at, first - 1))
        assertEquals(1, village.finishedBetween(at, first).size)
        assertEquals(emptyList<Timer>(), village.finishedBetween(first, first + 5))
        assertEquals(at + 60000, village.nextEnd(first))
        assertNull(village.nextEnd(at + 800000))
    }

    @Test fun `formatta il tempo rimasto`() =
        assertEquals(listOf("finito", "1m", "8h 20m", "9g 6h"), listOf(0L, 5, 30000, 800000).map(::remaining))
}
