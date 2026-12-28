package it.alby.clashplanner

import org.junit.Assert.*
import org.junit.Test

class WallsTest {
    @Test fun wallsLookLikeTheTownHall() {
        val game = GameData(java.io.File("src/main/assets/upgrades.json").readText())
        assertEquals(listOf(1, 10, 14, 20), listOf(1, 9, 13, 19).map { game.level(WALL, it) })
    }

    @Test fun wallsJoinOnlyTheWallsTheyTouch() {
        val a = Piece(WALL, 5, 5)
        val b = Piece(WALL, 6, 5)
        val c = Piece(WALL, 6, 6)
        val alone = Piece(WALL, 8, 7) // tocca c solo per lo spigolo, e un altro edificio per il lato
        val joins = joins(listOf(a, b, c, alone, Piece(1000000, 9, 7)))
        assertEquals(mapOf(a to 2, b to 1 + 8, c to 4, alone to 0), joins)
    }

    /** Braccio liscio che sale verso i lati: il tratto deve essere continuo e scendere verso il davanti, senza buchi tra una colonna e l'altra. */
    @Test fun aStripFollowsTheSlopeOfTheGrid() {
        val corner = Raster(72, 80, IntArray(72 * 80) {
            val top = 30 - (kotlin.math.abs(it % 72 - 35.5f) * TILT).toInt()
            if (it / 72 in top until top + 25) 0xFF shl 24 else 0
        })
        for (right in listOf(false, true)) for (rough in listOf(false, true)) {
            val s = strip(corner, right, rough)
            val tops = (0 until s.width).map { x -> (0 until s.height).first { s.argb[it * s.width + x] ushr 24 > 127 } }.let { if (right) it.reversed() else it }
            assertTrue("$tops", tops.zipWithNext().all { (a, b) -> b - a in 0..2 })
            assertEquals(s.width * TILT, (tops.last() - tops.first()).toFloat(), 2f)
        }
    }
}
