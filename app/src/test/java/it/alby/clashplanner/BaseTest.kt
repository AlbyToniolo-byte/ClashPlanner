package it.alby.clashplanner

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.random.Random

class BaseTest {
    private val data = BaseData(File("src/main/assets/base.json").readText())
    private val cannon = 1000008
    private val archer = 1000009
    private val multiArcher = 1000084
    private val sweeper = 1000028
    private val xbow = 1000021
    private fun base(townHall: Int, vararg pieces: Piece) = Layout(townHall, pieces.toList())

    /** Base casuale ma valida: [seed] compare negli errori per poterla rifare. */
    private fun random(townHall: Int, seed: Int): Layout {
        val r = Random(seed)
        return (1..400).fold(Layout(townHall)) { l, _ ->
            val id = data.pieces.keys.random(r)
            val p = Piece(id, r.nextInt(GRID), r.nextInt(GRID), r.nextInt(data[id].modes))
            if (data.canAdd(l, id) && data.fits(l, listOf(p))) l.copy(pieces = l.pieces + p) else l
        }
    }

    @Test fun `le quantità seguono municipio e fusioni`() {
        assertEquals(350, data.total(Layout(19), WALL))
        assertEquals(5, data.total(Layout(19), 1000012))
        assertEquals(0, data.total(Layout(17), 1000031)) // l'Artiglieria aquila si fonde con il municipio 17
        assertEquals(1, data.total(Layout(16), 1000031))
        val three = base(19, Piece(multiArcher, 0, 0), Piece(multiArcher, 3, 0), Piece(multiArcher, 6, 0))
        assertEquals(data.total(Layout(19), archer) - 6, data.total(three, archer))
    }

    @Test fun `un edificio fuso non si aggiunge se le torri sono già tutte in campo`() {
        val all = Layout(16, List(data.total(Layout(16), archer)) { Piece(archer, it % 14 * 3, it / 14 * 3) })
        assertFalse(data.canAdd(all, multiArcher))
        assertTrue(data.canAdd(all.copy(pieces = all.pieces.drop(2)), multiArcher))
    }

    @Test fun `niente sovrapposizioni né pezzi fuori dalla griglia`() {
        val one = base(10, Piece(cannon, 10, 10))
        assertFalse(data.fits(one, listOf(Piece(cannon, 12, 12))))
        assertTrue(data.fits(one, listOf(Piece(cannon, 13, 10))))
        assertFalse(data.fits(one, listOf(Piece(cannon, 42, 0))))
        assertFalse(data.fits(one, listOf(Piece(cannon, 20, 20), Piece(cannon, 21, 21))))
    }

    @Test fun `quattro rotazioni e due specchi riportano la base com'era`() {
        for (seed in 1..20) {
            val l = random(17, seed)
            val turned = (1..4).fold(l.pieces) { p, i -> data.turn(p, Turn.RIGHT, whole = true).also { assertEquals("seme $seed, giro $i", it.size, data.clean(l.copy(pieces = it)).pieces.size) } }
            assertEquals("seme $seed", l.pieces, turned)
            for (t in listOf(Turn.FLIP_X, Turn.FLIP_Y)) assertEquals("seme $seed", l.pieces, data.turn(data.turn(l.pieces, t), t))
        }
    }

    @Test fun `girando o specchiando la base ogni difesa copre le stesse caselle, girate`() {
        val p = Piece(sweeper, 10, 20, 1) // punta in diagonale, verso destra e in basso
        assertTrue(data.covers(11, p, 16f, 26f, air = true))
        assertFalse(data.covers(11, p, 6f, 16f, air = true))
        assertFalse(data.covers(11, p, 16f, 26f, air = false))
        assertTrue(data.covers(11, data.turn(listOf(p), Turn.FLIP_X, true).single(), GRID - 16f, 26f, true))
        assertTrue(data.covers(11, data.turn(listOf(p), Turn.FLIP_Y, true).single(), 16f, GRID - 26f, true))
        assertTrue(data.covers(11, data.turn(listOf(p), Turn.RIGHT, true).single(), GRID - 26f, 16f, true))
    }

    @Test fun `la seconda modalità cambia raggio e bersagli`() {
        assertEquals(Shot(14f, 0f, 270, 2), data[xbow].shot(19, 0))
        assertEquals(Shot(11.5f, 0f, 270, 3), data[xbow].shot(19, 1))
        assertNull(data[WALL].shot(19, 0))
    }

    @Test fun `la mappa di calore somma le difese a portata`() {
        val dps = data[cannon].shot(10, 0)!!.dps
        val heat = data.heat(base(10, Piece(cannon, 10, 10), Piece(cannon, 13, 10)), air = false)
        assertEquals(2 * dps, heat[11 * GRID + 12])
        assertEquals(0, heat[40 * GRID + 40])
        assertTrue(data.heat(base(10, Piece(cannon, 10, 10)), air = true).all { it == 0 })
        val mortar = data.heat(base(10, Piece(1000013, 20, 20)), air = false)
        assertEquals("sotto il raggio minimo il mortaio non colpisce", 0, mortar[21 * GRID + 23])
    }

    @Test fun `il codice riporta la stessa base`() {
        for (seed in 1..10) {
            val l = random(19, seed).copy(notes = listOf(Note(3, 4, "Muro «debole» 🙂")), strokes = listOf(listOf(1, 2, 30, 44)))
            val back = data.readCode("Guarda la mia base:\n${l.toCode()}\nciao")!!
            assertEquals("seme $seed", l.pieces.toSet(), back.pieces.toSet())
            assertEquals(l.copy(pieces = emptyList()), back.copy(pieces = emptyList()))
        }
    }

    @Test fun `un codice rovinato o troppo grande si rifiuta, i pezzi impossibili si tolgono`() {
        assertNull(data.readCode("testo qualsiasi"))
        assertNull(data.readCode("CPBASE1.AAAA"))
        assertNull(data.readCode(random(19, 1).toCode().dropLast(20)))
        assertNull(data.readCode(Layout(10, notes = List(9000) { Note(1, 1, "x".repeat(100)) }).toCode()))
        val wrong = Layout(10, listOf(Piece(cannon, 0, 0), Piece(cannon, 1, 1), Piece(cannon, -1, 5), Piece(42, 9, 9), Piece(1000031, 20, 20), Piece(cannon, 30, 30, 9)))
        assertEquals(listOf(Piece(cannon, 0, 0)), data.readCode(wrong.toCode())!!.pieces)
    }

    @Test fun `le basi salvate conservano nome e versioni`() {
        val bases = listOf(SavedBase(7, "Guerra", random(12, 3), listOf(Version(99, base(12, Piece(cannon, 5, 5))))), SavedBase(8, "Vuota", Layout(5)))
        val back = data.savedBases(bases.toJson())
        assertEquals(bases.map { it.copy(layout = it.layout.copy(pieces = emptyList())) }, back.map { it.copy(layout = it.layout.copy(pieces = emptyList())) })
        assertEquals(bases[0].layout.pieces.toSet(), back[0].layout.pieces.toSet())
    }

    @Test fun `note e schizzi oltre il limite non si accettano, invece di sparire alla riapertura`() {
        val e = editor()
        repeat(MAX_NOTES) { assertTrue(e.note(it % GRID, it / GRID, "n")) }
        assertFalse(e.note(40, 40, "troppe"))
        repeat(3) { e.sketch(List(MAX_POINTS / 2 + 2) { i -> i % 400 }) }
        assertEquals(e.layout, data.readCode(e.layout.toCode()))
    }

    @Test fun `fila di muri e recinto`() {
        val walls = (5..9).map { Piece(WALL, it, 3) } + Piece(WALL, 5, 4) + Piece(WALL, 11, 3)
        assertEquals((5..9).toSet(), wallLine(walls, Piece(WALL, 5, 3)).map { it.x }.toSet())
        val c = Piece(cannon, 10, 10)
        assertEquals(16, data.ring(base(10, c), listOf(c)).size)
        assertEquals("in un angolo il recinto si ferma al bordo", 7, data.ring(base(10, Piece(cannon, 0, 0)), listOf(Piece(cannon, 0, 0))).size)
    }

    private fun editor(vararg pieces: Piece, saved: MutableList<Layout> = mutableListOf()) = Editor(base(10, *pieces), data) { saved += it }

    @Test fun `spostare in un posto occupato lascia i pezzi in mano e annullare li rimette`() {
        val saved = mutableListOf<Layout>()
        val a = Piece(cannon, 0, 0)
        val b = Piece(cannon, 10, 0)
        val e = editor(a, b, saved = saved)
        e.select(listOf(a)); assertTrue(e.grab()); e.drag(9, 0)
        assertFalse(e.drop())
        assertTrue("una base con pezzi in mano non si salva", saved.isEmpty())
        e.cancel()
        assertEquals(listOf(a, b), e.layout.pieces)
        e.select(listOf(a)); e.grab(); e.drag(0, 5); assertTrue(e.drop())
        assertEquals(setOf(Piece(cannon, 0, 5), b), e.layout.pieces.toSet())
        e.undo(); assertEquals(listOf(a, b), e.layout.pieces)
        e.redo(); assertEquals(setOf(Piece(cannon, 0, 5), b), saved.last().pieces.toSet())
    }

    @Test fun `una striscia di muri si annulla in un colpo solo`() {
        val e = editor()
        e.use(Tool.PLACE, WALL); e.begin()
        for (x in 0..9) assertTrue(e.place(x, 0))
        e.end()
        assertEquals(10, e.layout.pieces.size)
        e.undo()
        assertTrue(e.layout.pieces.isEmpty())
        assertFalse(e.canUndo)
    }

    @Test fun `base bloccata, incolla oltre le quantità e cambio di municipio`() {
        val a = Piece(1000014, 20, 20)
        val e = editor(a)
        assertEquals("il castello del clan è uno solo", 1, e.paste(listOf(a, Piece(cannon, 24, 20))))
        assertEquals(listOf(Piece(cannon, 24, 20)), e.carry)
        assertTrue(e.drop())
        e.locked = true
        e.select(listOf(a)); assertFalse(e.grab()); assertFalse(e.place(0, 0)); e.delete()
        assertEquals(2, e.layout.pieces.size)
        e.locked = false
        e.use(Tool.PLACE, xbow); assertTrue(e.place(5, 5))
        assertEquals("al municipio 8 gli archi X non esistono", 1, e.townHall(8))
    }

    @Test fun `scorrere i livelli del municipio in giù e in su non perde pezzi e si annulla in una volta`() {
        val saved = mutableListOf<Layout>()
        val bow = Piece(xbow, 5, 5)
        val e = editor(bow, Piece(cannon, 20, 20), saved = saved)
        e.begin()
        for (level in 9 downTo 2) e.townHall(level)
        assertEquals("al municipio 2 restano solo i cannoni", 1, e.townHall(2))
        assertEquals("risalendo l'arco X torna", 0, e.townHall(10))
        assertEquals(1, e.townHall(8))
        e.end()
        assertEquals(1, saved.size)
        assertEquals(8, saved.last().townHall)
        e.undo()
        assertEquals(10, e.layout.townHall)
        assertTrue(bow in e.layout.pieces)
        assertFalse(e.canUndo)
    }

    @Test fun `il recinto non supera i muri disponibili`() {
        val a = Piece(cannon, 20, 20)
        val full = Layout(2, List(data.total(Layout(2), WALL) - 5) { Piece(WALL, it % GRID, it / GRID) } + a)
        val e = Editor(full, data) {}
        e.select(listOf(a)); e.wallsAround()
        assertEquals(data.total(full, WALL), e.layout.pieces.count { it.id == WALL })
    }

    @Test fun `le truppe preferiscono il loro bersaglio e aggirano o rompono i muri`() {
        val gold = Piece(1000005, 10, 20)
        val gun = Piece(cannon, 30, 20)
        val open = base(10, gold, gun)
        assertEquals(listOf(gold, gun), data.trace(open, Walker.KING, 5f, 21f).map { it.target })
        assertEquals(listOf(gun, gold), data.trace(open, Walker.GIANT, 5f, 21f).map { it.target })
        val closed = open.copy(pieces = open.pieces + data.ring(open, listOf(gun)))
        assertEquals(1, data.trace(closed, Walker.GIANT, 5f, 21f).first().walls.size)
        assertTrue(data.trace(closed, Walker.HOG, 5f, 21f).first().walls.isEmpty())
        assertTrue(data.trace(closed, Walker.QUEEN, 5f, 21f).all { it.walls.isEmpty() })
        val short = open.copy(pieces = open.pieces + (19..23).map { Piece(WALL, 26, it) })
        assertTrue("un muro corto si aggira", data.trace(short, Walker.GIANT, 5f, 21f).first().walls.isEmpty())
        assertEquals(gun, data.trace(open, Walker.BALLOON, -2f, -2f).first().target)
    }

    @Test fun `il percorso arriva in fondo anche in una base piena`() {
        val l = random(19, 5)
        val targets = l.pieces.count { it.id != WALL && data[it.id].group != "trap" }
        val start = System.nanoTime()
        assertEquals(targets, data.trace(l, Walker.KING, -2f, -2f).size)
        println("percorso con $targets edifici: ${(System.nanoTime() - start) / 1_000_000} ms")
    }

    @Test fun `ruotando e specchiando, la direzione disegnata segue la base`() {
        // Volanò in 8 direzioni e Sputafuoco in 4: la freccia e la figura specchiata vengono da facing, la mira da turn.
        for (id in listOf(sweeper, 1000089)) for (mode in 0 until data[id].modes) {
            val p = Piece(id, 10, 10, mode)
            val (dx, dy) = data.facing(p)!!
            fun near(a: Pair<Float, Float>, b: Pair<Float, Float>) = abs(a.first - b.first) < 1e-4 && abs(a.second - b.second) < 1e-4
            assertTrue("$id $mode a destra", near(data.facing(data.turn(listOf(p), Turn.RIGHT).single())!!, -dy to dx))
            assertTrue("$id $mode specchiato", near(data.facing(data.turn(listOf(p), Turn.FLIP_X).single())!!, -dx to dy))
            assertTrue("$id $mode capovolto", near(data.facing(data.turn(listOf(p), Turn.FLIP_Y).single())!!, dx to -dy))
        }
        assertNull(data.facing(Piece(cannon, 0, 0, 1)))
    }

    @Test fun `gli scenari hanno un commit fisso e nomi leggibili`() {
        val o = org.json.JSONObject(File("src/main/assets/sceneries.json").readText())
        assertTrue(o.getString("sha").matches(Regex("[0-9a-f]{40}")))
        val names = o.getJSONArray("names").let { a -> List(a.length()) { a.getString(it) } }
        assertTrue(names.size > 50 && "classic_scenery" in names)
        names.forEach {
            val fit = fitOf(o.getJSONObject("fits").getString(it))!!
            assertTrue("$it $fit", abs(fit.x - 0.5f) < 0.02f && abs(fit.y - 0.5f) < 0.02f && fit.field in 0.72f..0.92f && fit.tilt in 0.74f..0.76f)
        }
        assertEquals("Epic jungle", sceneryLabel("epic_jungle_scenery"))
        assertEquals("Clash games stadium", sceneryLabel("clash_games_stadium"))
    }

    @Test fun `l'allineamento di uno scenario si salva e si rilegge uguale`() {
        val fit = Fit(0.5f, 0.49f, 0.78f, 0.74f)
        assertEquals(fit, fitOf(fit.toString()))
        assertEquals(null, fitOf("0.5,0.4"))
        assertEquals(null, fitOf(null))
    }
}
