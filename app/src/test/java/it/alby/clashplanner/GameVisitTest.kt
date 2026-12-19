package it.alby.clashplanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameVisitTest {
    private val visit = GameVisit("planner")

    @Test fun `segnala l'uscita una volta sola, con l'inizio della visita`() {
        assertNull(visit.opened("launcher", 1))
        assertNull(visit.opened(GAME, 10))
        assertNull(visit.opened(GAME, 20)) // cambio di schermata dentro il gioco
        assertEquals(10L, visit.opened("launcher", 30))
        assertNull(visit.opened("altra", 40))
    }

    @Test fun `aprire il planner non avvia una seconda importazione`() {
        visit.opened(GAME, 10)
        assertNull(visit.opened("planner", 20))
        assertNull(visit.opened("launcher", 30))
    }
}
