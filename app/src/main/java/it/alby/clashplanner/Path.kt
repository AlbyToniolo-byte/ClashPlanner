package it.alby.clashplanner

import java.util.PriorityQueue
import kotlin.math.hypot

enum class Prefer { ANY, DEFENSE, RESOURCE }

/** Portata in caselle, dai dati di gioco. Bersaglio preferito e salto dei muri dalle descrizioni delle truppe. */
enum class Walker(val id: Int, val range: Float, val prefer: Prefer, val air: Boolean = false, val jumps: Boolean = false) {
    KING(28000000, 1f, Prefer.ANY), QUEEN(28000001, 5f, Prefer.ANY), CHAMPION(28000004, 3f, Prefer.DEFENSE, jumps = true),
    GIANT(4000003, 1f, Prefer.DEFENSE), GOBLIN(4000002, 0.4f, Prefer.RESOURCE), HOG(4000011, 0.6f, Prefer.DEFENSE, jumps = true),
    BALLOON(4000005, 0f, Prefer.DEFENSE, air = true), DRAGON(4000008, 2.5f, Prefer.ANY, air = true),
}

/** Un bersaglio abbattuto, la strada per arrivarci (x, y in caselle) e i muri aperti passando. */
data class Leg(val target: Piece, val path: List<Pair<Float, Float>>, val walls: List<Piece>)

private const val EDGE = 3 // caselle di prato attorno alla griglia, dove si schierano le truppe
private const val SIDE = (GRID + 2 * EDGE) * 2 // mezze caselle: tra due edifici vicini si passa
// shortcut: il gioco non pubblica quanta strada in più accetta una truppa pur di non rompere un muro, da correggere confrontando con attacchi veri
private const val WALL_DETOUR = 8f

private fun center(cell: Int) = cell / 2f - EDGE + 0.25f
private fun cell(at: Float) = ((at + EDGE) * 2).toInt().coerceIn(0, SIDE - 1)

/**
 * Percorso indicativo di un'unità da sola: va all'edificio preferito più vicino in linea d'aria, lo abbatte e riparte da lì.
 * Ignora tempo, danni subiti, trappole e altre truppe.
 */
fun BaseData.trace(layout: Layout, walker: Walker, startX: Float, startY: Float): List<Leg> {
    val left = layout.pieces.filterTo(mutableListOf()) { it.id != WALL && this[it.id].group != "trap" }
    val walls = layout.pieces.filterTo(mutableSetOf()) { it.id == WALL }
    val legs = mutableListOf<Leg>()
    var x = startX
    var y = startY
    while (left.isNotEmpty()) {
        val group = when (walker.prefer) { Prefer.ANY -> null; Prefer.DEFENSE -> "defense"; Prefer.RESOURCE -> "resource" }
        val target = left.filter { this[it.id].group == group }.ifEmpty { left }.minBy { distance(it, x, y) }
        val (path, broken) = if (walker.air) fly(target, walker.range, x, y) to emptyList() else walk(target, walker, x, y, left, walls) ?: break
        legs += Leg(target, path, broken)
        left -= target
        walls -= broken.toSet()
        x = path.last().first
        y = path.last().second
    }
    return legs
}

/** Linea retta fino a portata. */
private fun BaseData.fly(target: Piece, range: Float, x: Float, y: Float): List<Pair<Float, Float>> {
    val half = this[target.id].size / 2f
    val dx = target.x + half - x
    val dy = target.y + half - y
    val step = (0..100).first { distance(target, x + dx * it / 100, y + dy * it / 100) <= range || it == 100 } / 100f
    return listOf(x to y, x + dx * step to y + dy * step)
}

/** Dijkstra sulle mezze caselle: gli edifici bloccano, i muri si attraversano pagando [WALL_DETOUR]. */
private fun BaseData.walk(target: Piece, walker: Walker, x: Float, y: Float, buildings: List<Piece>, walls: Set<Piece>): Pair<List<Pair<Float, Float>>, List<Piece>>? {
    val solid = arrayOfNulls<Piece>(SIDE * SIDE)
    for (p in buildings + walls) {
        val b = this[p.id]
        val hit = if (p.id == WALL) 1 else b.hit
        for (cy in 0 until hit * 2) for (cx in 0 until hit * 2) solid[((p.y + EDGE) * 2 + b.size - hit + cy) * SIDE + (p.x + EDGE) * 2 + b.size - hit + cx] = p
    }
    val start = cell(y) * SIDE + cell(x)
    val cost = FloatArray(SIDE * SIDE) { Float.MAX_VALUE }
    val from = IntArray(SIDE * SIDE) { -1 }
    val queue = PriorityQueue<Pair<Float, Int>>(compareBy { it.first })
    cost[start] = 0f
    queue += 0f to start
    // Mezza casella di tolleranza: chi colpisce da vicino si ferma al centro della cella accanto.
    val range = maxOf(walker.range, 0.5f)
    while (queue.isNotEmpty()) {
        val (c, at) = queue.remove()
        if (c > cost[at]) continue
        val cx = at % SIDE
        val cy = at / SIDE
        if (solid[at] == null && distance(target, center(cx), center(cy)) <= range) {
            val cells = generateSequence(at) { from[it].takeIf { p -> p >= 0 } }.toList().asReversed()
            val broken = if (walker.jumps) emptyList() else cells.mapNotNull { solid[it] }.filter { it.id == WALL }.distinct()
            return listOf(x to y) + cells.drop(1).map { center(it % SIDE) to center(it / SIDE) } to broken
        }
        for (dy in -1..1) for (dx in -1..1) {
            if (dx == 0 && dy == 0 || cx + dx !in 0 until SIDE || cy + dy !in 0 until SIDE) continue
            val next = at + dy * SIDE + dx
            val block = solid[next]
            if (block != null && block.id != WALL) continue
            // In diagonale non si passa tra due ostacoli che si toccano per lo spigolo.
            if (dx != 0 && dy != 0 && solid[at + dx] != null && solid[at + dy * SIDE] != null) continue
            val wall = if (block != null && !walker.jumps && block != solid[at]) WALL_DETOUR else 0f
            val total = c + hypot(dx.toFloat(), dy.toFloat()) / 2 + wall
            if (total < cost[next]) {
                cost[next] = total
                from[next] = at
                queue += total to next
            }
        }
    }
    return null
}
