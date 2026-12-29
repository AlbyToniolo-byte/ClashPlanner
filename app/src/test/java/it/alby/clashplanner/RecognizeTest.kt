package it.alby.clashplanner

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random

/** Schermate disegnate qui, con figure inventate: quelle vere mostrano nomi e clan e non possono stare nel repository. */
class RecognizeTest {
    private val data = BaseData(File("src/main/assets/base.json").readText())
    private val gold = 1000005
    private val elixir = 1000003
    private val air = 1000012
    private val collector = 1000002
    private fun sprite(id: Int, level: Int, seed: Int): Sprite {
        val side = data[id].size * 50
        val random = Random(seed)
        val blocks = List(64) { random.nextInt(0x1000000) or (0xFF shl 24) }
        val image = Raster(side, side, IntArray(side * side) { blocks[it / side * 8 / side * 8 + it % side * 8 / side] })
        return Sprite(id, level, level) { image }
    }
    private val sprites = listOf(gold, elixir, air, collector, TOWN_HALL, 1000000, 1000013, 1000021).map { sprite(it, 12, it) }
    private val hut = sprite(TOWN_HALL, 2, 7)
    private val pieces = listOf(
        Piece(TOWN_HALL, 20, 20), Piece(gold, 5, 5), Piece(gold, 30, 6), Piece(elixir, 12, 30), Piece(elixir, 33, 33), Piece(air, 14, 12), Piece(air, 27, 27),
        Piece(collector, 0, 20), Piece(collector, 41, 10), Piece(collector, 18, 0), Piece(1000000, 36, 20), Piece(1000013, 26, 14), Piece(1000021, 15, 24),
    )
    private val walls = (10..34).flatMap { listOf(it to 10, it to 35) }.toSet() + (11..34).flatMap { listOf(10 to it, 34 to it) }

    private fun rgb(r: Int, g: Int, b: Int) = 0xFF shl 24 or (r shl 16) or (g shl 8) or b

    /** Vertice in alto della griglia in ([x0], [y0]), caselle larghe [tile] pixel. */
    private fun shot(tile: Float, x0: Float, y0: Float, w: Int, h: Int, extra: Map<Piece, Sprite> = emptyMap(), brick: Set<Pair<Int, Int>> = emptySet(), drop: Float = 0f): Raster {
        val noise = Random(1)
        val out = IntArray(w * h) { i ->
            val a = (i % w - x0) / tile * 2
            val b = (i / w - y0) / (tile * 0.375f)
            val gx = (a + b) / 2
            val gy = (b - a) / 2
            val x = floor(gx).toInt()
            val y = floor(gy).toInt()
            val fx = gx - x - 0.5f
            val fy = gy - y - 0.5f
            val n = noise.nextInt(8)
            when {
                x !in 0 until GRID || y !in 0 until GRID -> rgb(70 + n, 60 + n, 90 + n)
                x to y in brick -> rgb(210 + n, 40 + n, 40 + n)
                // Muro: cresta chiara e fianchi scuri lungo la fila, con un pilastro al centro.
                x to y in walls -> {
                    val across = if ((x + 1 to y) in walls || (x - 1 to y) in walls) fy else fx
                    if (abs(fx) < 0.2f && abs(fy) < 0.2f) rgb(230, 190, 60) else if (abs(across) < 0.25f) rgb(150, 140, 150) else rgb(60, 50, 70)
                }
                abs(fx) > 0.46f || abs(fy) > 0.46f -> rgb(80 + n, 140 + n, 50 + n)
                else -> rgb(92 + n, 156 + n, 58 + n)
            }
        }
        for (p in (pieces + extra.keys).sortedBy { it.x + it.y }) {
            val image = (extra[p] ?: sprites.first { it.id == p.id }).image()!!
            val s = data[p.id].size
            val side = image.width * tile / 56.3f
            val (dx, dy) = ANCHORS.getValue(p.id)
            val left = x0 + (p.x - p.y + dx) * tile / 2 - side / 2
            val top = y0 + (p.x + p.y + 2 * s + dy + if (p.id == air) drop else 0f) * tile * 0.375f - side
            for (v in 0 until side.toInt()) for (u in 0 until side.toInt()) {
                val px = (left + u).toInt()
                val py = (top + v).toInt()
                if (px in 0 until w && py in 0 until h) out[py * w + px] = image.argb[(v / side * image.width).toInt() * image.width + (u / side * image.width).toInt()]
            }
        }
        return Raster(w, h, out)
    }

    @Test fun readsAnUnknownSceneryAtAnyScale() {
        for ((tile, x, y) in listOf(Triple(24f, 640f, 90f), Triple(31.4f, 760f, 50f))) {
            val read = data.recognize(shot(tile, x, y, 1500, 1200), sprites)!!
            assertEquals(tile, read.tile, 0.05f)
            assertEquals(x, read.x, tile / 4)
            assertEquals(y, read.y, tile / 4)
            assertEquals(12, read.layout.townHall)
            assertEquals(pieces.toSet(), read.layout.pieces.filter { it.id != WALL }.toSet())
            val found = read.layout.pieces.filter { it.id == WALL }.map { it.x to it.y }.toSet()
            val open = walls.filter { (x, y) -> data.at(pieces, x, y) == null }.toSet()
            assertTrue("muri ${(found intersect open).size} di ${open.size}", (found intersect open).size >= open.size * 0.8)
            assertTrue("in più ${found - open}", (found - open).size <= 6)
        }
    }

    /** Un pezzo di scenario identico a un municipio di livello 2 non deve far scartare tutti gli edifici più avanzati. */
    @Test fun oneLookalikeDoesNotDecideTheTownHall() {
        val read = data.recognize(shot(24f, 640f, 90f, 1500, 1200, mapOf(Piece(TOWN_HALL, -8, 20) to hut)), sprites.filter { it.id != TOWN_HALL } + hut)!!
        assertEquals(12, read.layout.townHall)
        assertTrue(read.layout.pieces.containsAll(pieces.filter { it.id != TOWN_HALL }))
    }

    /** Una difesa girata ha un altro disegno ma gli stessi colori alla stessa altezza. */
    @Test fun findsADefenceTurnedTheOtherWay() {
        val mortar = Piece(1000013, 37, 27)
        val image = sprites.first { it.id == mortar.id }.image()!!
        val cell = image.width / 8
        val turned = Raster(image.width, image.height, IntArray(image.argb.size) {
            val x = it % image.width
            val y = it / image.width
            image.argb[y * image.width + minOf((x / cell * 3 + y / cell * 5 + 1) % 8 * cell + x % cell, image.width - 1)]
        })
        val read = data.recognize(shot(24f, 640f, 90f, 1500, 1200, mapOf(mortar to Sprite(mortar.id, 12, 12) { turned })), sprites)!!
        assertEquals((pieces + mortar).toSet(), read.layout.pieces.filter { it.id != WALL }.toSet())
    }

    /** L'ancora è misurata su un livello solo: la figura di un altro livello può cadere più in basso. */
    @Test fun findsAPictureAwayFromItsAnchor() {
        val read = data.recognize(shot(24f, 640f, 90f, 1500, 1200, drop = 0.85f), sprites)!!
        assertEquals(pieces.filter { it.id == air }.toSet(), read.layout.pieces.filter { it.id == air }.toSet())
        assertTrue("incerti ${read.doubtful}", read.doubtful.none { it.id == air })
    }

    /** Pochi muri di un altro livello, disposti a zigzag: non formano tratti ripetuti, ma hanno i colori della loro figura. */
    @Test fun findsAZigzagOfAnotherWallLevel() {
        val zigzag = (0..5).flatMap { listOf(37 + it to 26 + it, 38 + it to 26 + it) }.toSet()
        val brick = Sprite(WALL, 12, 12) { Raster(60, 60, IntArray(3600) { rgb(214, 44, 44) }) }
        val read = data.recognize(shot(24f, 640f, 90f, 1500, 1200, brick = zigzag), sprites + brick)!!
        val found = read.layout.pieces.filter { it.id == WALL }.map { it.x to it.y }.toSet()
        assertEquals(zigzag, found intersect zigzag)
        assertEquals(pieces.toSet(), read.layout.pieces.filter { it.id != WALL }.toSet())
    }

    @Test fun everyPoseHasItsPicture() = assertEquals(POSES.keys, File("src/main/assets/poses").list()!!.toSet())

    @Test fun rejectsAnImageWithoutAVillage() {
        val random = Random(3)
        assertNull(data.recognize(Raster(900, 700, IntArray(900 * 700) { rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) }), sprites))
        assertNull(data.recognize(Raster(40, 30, IntArray(1200) { rgb(9, 9, 9) }), sprites))
    }
}
