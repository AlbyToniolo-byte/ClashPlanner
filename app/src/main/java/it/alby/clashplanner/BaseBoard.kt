package it.alby.clashplanner

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Rapporto tra altezza e larghezza di una casella nella vista del gioco. */
const val TILT = 0.75f
private const val MARGIN = 3 // caselle di prato visibili attorno alla griglia
private const val MAX_ZOOM = 8f
const val SHOWN_LEGS = 15 // oltre, i numeri si coprono a vicenda

enum class Filter(val label: String) { ALL("Tutto"), WALLS("Solo muri"), SCOUT("Esploratore"), TRAPS("Trappole") }
enum class Probe { NONE, REACH, PATH }

/** Come si guarda la base: niente di ciò che sta qui si salva. */
class BoardView {
    var iso by mutableStateOf(true)
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var look by mutableStateOf(Filter.ALL)
    var guides by mutableStateOf(false)
    var ranges by mutableStateOf(false)
    var heat by mutableStateOf(false)
    var air by mutableStateOf(false)
    var probe by mutableStateOf(Probe.NONE)
    var reach by mutableStateOf<Reach?>(null)
    var walker by mutableStateOf(Walker.KING)
    /** Posizione della truppa di prova, in caselle. */
    var dummy by mutableStateOf(Offset(-1.5f, GRID / 2f))
    var found by mutableStateOf<Int?>(null)
    /** Pezzi letti da uno screenshot senza certezza: restano segnati finché non si toccano. */
    var doubtful by mutableStateOf(emptySet<Piece>())
    var picture by mutableStateOf<Bitmap?>(null)
    /** Miniatura dello scenario del gioco, solo nella vista 3D: dall'alto non coincide. */
    var scenery by mutableStateOf<ImageBitmap?>(null)
    var aligning by mutableStateOf(false)
    /** Dove cade la zona edificabile nella miniatura dello scenario; con [fitting] si corregge con le dita. */
    var fit by mutableStateOf(DEFAULT_FIT)
    var fitting by mutableStateOf(false)
    /** Centro e larghezza dell'immagine, nelle unità della proiezione: così segue zoom e spostamento. */
    var pictureAt by mutableStateOf(Offset.Zero)
    var pictureWidth by mutableFloatStateOf(GRID * 2f)

    fun reset() { zoom = 1f; pan = Offset.Zero }

    /** Angolo in alto a sinistra e dimensioni della miniatura nel piano della proiezione, dove il rombo edificabile è largo 2 GRID e alto 2 GRID·TILT. */
    fun sceneryBox(image: ImageBitmap): Pair<Offset, Size> {
        val width = 2 * GRID / fit.field
        // La miniatura ha la sua inclinazione: si stira in verticale finché il suo rombo ha quella della griglia.
        val height = width * image.height / image.width * TILT / fit.tilt
        return Offset(-width * fit.x, -height * fit.y) to Size(width, height)
    }

    /** Sposta di [shift] e ingrandisce di [by] attorno a [focus] la miniatura, nelle unità del piano. */
    fun moveScenery(shift: Offset, by: Float = 1f, focus: Offset = Offset.Zero) {
        val image = scenery ?: return
        val (corner, box) = sceneryBox(image)
        val moved = focus + (corner - focus) * by + shift
        val width = (box.width * by).coerceIn(GRID * 1.5f, GRID * 8f)
        val height = box.height * width / box.width
        fit = fit.copy(x = -moved.x / width, y = -moved.y / height, field = 2 * GRID / width)
    }
}

/** Dalle caselle allo schermo e ritorno. */
class Projection(private val iso: Boolean, size: Size, zoom: Float, pan: Offset) {
    private val center = Offset(size.width / 2, size.height / 2) + pan
    val unit = zoom * (GRID + MARGIN).let { n -> if (iso) minOf(size.width / (2 * n), size.height / (2 * n * TILT)) else minOf(size.width, size.height) / n }
    fun plane(x: Float, y: Float) = (x - GRID / 2f to y - GRID / 2f).let { (a, b) -> if (iso) Offset(a - b, (a + b) * TILT) else Offset(a, b) }
    fun fromPlane(o: Offset) = center + o * unit
    fun at(x: Float, y: Float) = fromPlane(plane(x, y))
    fun toPlane(o: Offset) = (o - center) / unit
    fun tile(o: Offset): Offset {
        val p = toPlane(o)
        return if (iso) Offset((p.x + p.y / TILT) / 2, (p.y / TILT - p.x) / 2) + Offset(GRID / 2f, GRID / 2f) else p + Offset(GRID / 2f, GRID / 2f)
    }
    /** Semiassi di un cerchio di raggio [r] caselle. */
    fun radii(r: Float) = if (iso) Size(r * unit * sqrt(2f), r * unit * sqrt(2f) * TILT) else Size(r * unit, r * unit)
}

private val COLORS = mapOf("defense" to Color(0xFFC9564A), "resource" to Color(0xFFD9A62E), "other" to Color(0xFF5B8DC9), "trap" to Color(0xFF9A6BC7), "wall" to Color(0xFF8E8E8E))

@Composable
fun Board(editor: Editor, view: BoardView, pictures: Map<Int, ImageBitmap>, walls: WallArt?, legs: List<Leg>, modifier: Modifier, onNote: (Int, Int) -> Unit) {
    val data = editor.data
    val layout = editor.layout
    val measurer = rememberTextMeasurer()
    // Per i pezzi senza immagine di gioco, oggi solo il Vessillo dell'eroe.
    val flag = rememberVectorPainter(ImageVector.vectorResource(R.drawable.ic_flag))
    val scheme = MaterialTheme.colorScheme
    val heat = remember(layout, view.heat, view.air) { if (view.heat) data.heat(layout, view.air) else null }
    // Da dietro in avanti, così le figure davanti coprono quelle dietro. Non cambia con zoom e spostamento.
    val sorted = remember(layout) { layout.pieces.sortedBy { it.x + it.y + data[it.id].size } }
    val joined = remember(layout) { joins(layout.pieces) }
    val lifted = remember(editor.carry) { joins(editor.carry.orEmpty()) }
    // Fuori dalla miniatura dello scenario resta il suo colore medio, non una striscia bianca.
    val around = remember(view.scenery) { view.scenery?.let { Color(android.graphics.Bitmap.createScaledBitmap(it.asAndroidBitmap(), 1, 1, true).getPixel(0, 0)) } }
    var box by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    var sketch by remember { mutableStateOf<List<Int>?>(null) }
    val onNoteNow by rememberUpdatedState(onNote)
    Canvas(
        modifier.clipToBounds()
            .semantics { contentDescription = "Base per municipio ${layout.townHall}, ${pieces(layout.pieces.size)} sulla griglia" }
            .pointerInput(editor, view) {
                fun projection() = Projection(view.iso, Size(size.width.toFloat(), size.height.toFloat()), view.zoom, view.pan)
                fun tile(o: Offset) = projection().tile(o).let { floor(it.x).toInt() to floor(it.y).toInt() }
                fun pieceAt(o: Offset) = tile(o).let { (x, y) -> editor.at(x, y) }?.takeIf { view.look != Filter.SCOUT || !data.hidden(it.id) }
                /** In vista esploratore non si tolgono trappole che non si vedono. */
                fun erase(x: Int, y: Int) { if (view.look != Filter.SCOUT || editor.at(x, y)?.let { data.hidden(it.id) } != true) editor.erase(x, y) }
                fun tenths(o: Offset) = projection().tile(o).let { listOf(it.x, it.y).map { v -> (v * 10).roundToInt().coerceIn(0, GRID * 10) } }

                fun tap(o: Offset) {
                    val (x, y) = tile(o)
                    val inside = x in 0 until GRID && y in 0 until GRID
                    if (view.aligning || view.fitting || editor.carry != null) return
                    if (view.probe != Probe.NONE) { view.dummy = projection().tile(o); return }
                    val piece = pieceAt(o)
                    when (editor.tool) {
                        Tool.MOVE -> editor.select(listOfNotNull(piece))
                        Tool.SELECT -> if (piece != null) editor.toggle(piece) else editor.select(emptyList())
                        Tool.PLACE -> if (inside) editor.place(x, y)
                        Tool.ERASE -> if (inside) erase(x, y)
                        Tool.NOTE -> if (inside && !editor.locked) onNoteNow(x, y)
                        Tool.SKETCH -> {}
                    }
                }

                /** Cosa fare a ogni movimento e, alla fine, per il trascinamento che parte da [start]. */
                fun drag(start: Offset): Pair<(Offset, Offset) -> Unit, () -> Unit> {
                    val pan: Pair<(Offset, Offset) -> Unit, () -> Unit> = Pair({ _, d -> view.pan += d }, {})
                    val from = projection().tile(start)
                    if (view.aligning) return Pair({ _, d -> view.pictureAt += d / projection().unit }, {})
                    if (view.fitting) return Pair({ _, d -> view.moveScenery(d / projection().unit) }, {})
                    if (editor.carry == null && view.probe != Probe.NONE) return if ((projection().at(view.dummy.x, view.dummy.y) - start).getDistance() < 32.dp.toPx())
                        Pair({ o, _ -> view.dummy = projection().tile(o) }, {}) else pan
                    if (editor.locked) return pan
                    fun moving(): Pair<(Offset, Offset) -> Unit, () -> Unit> = Pair(
                        { o, _ -> projection().tile(o).let { editor.drag((it.x - from.x).roundToInt(), (it.y - from.y).roundToInt()) } }, { editor.drop() })
                    val (x, y) = tile(start)
                    val held = editor.carry
                    if (held != null) return if (data.at(held, x, y) != null && editor.grab()) moving() else pan
                    val piece = pieceAt(start)
                    return when (editor.tool) {
                        Tool.MOVE, Tool.SELECT -> if (piece != null) {
                            if (piece !in editor.selected) editor.select(listOf(piece))
                            if (editor.grab()) moving() else pan
                        } else if (editor.tool == Tool.MOVE) pan
                        else Pair({ o, _ -> box = from to projection().tile(o) }, {
                            box?.let { (a, b) ->
                                editor.select(editor.layout.pieces.filter { p ->
                                    val half = data[p.id].size / 2f
                                    p.x + half in minOf(a.x, b.x)..maxOf(a.x, b.x) && p.y + half in minOf(a.y, b.y)..maxOf(a.y, b.y) && (view.look != Filter.SCOUT || !data.hidden(p.id))
                                })
                            }
                            box = null
                        })
                        Tool.PLACE -> if (editor.placing != WALL) pan else {
                            editor.begin()
                            var last = x to y
                            editor.place(x, y)
                            Pair({ o, _ -> tile(o).let { to -> steps(last, to).forEach { (a, b) -> editor.place(a, b) }; last = to } }, editor::end)
                        }
                        Tool.ERASE -> {
                            editor.begin()
                            var last = x to y
                            erase(x, y)
                            Pair({ o, _ -> tile(o).let { to -> steps(last, to).forEach { (a, b) -> erase(a, b) }; last = to } }, editor::end)
                        }
                        Tool.SKETCH -> {
                            sketch = tenths(start)
                            Pair({ o, _ -> tenths(o).let { if (it != sketch?.takeLast(2)) sketch = sketch.orEmpty() + it } }, {
                                sketch?.let(editor::sketch)
                                sketch = null
                            })
                        }
                        Tool.NOTE -> pan
                    }
                }

                awaitEachGesture {
                    val down = awaitFirstDown()
                    var action: Pair<(Offset, Offset) -> Unit, () -> Unit>? = null
                    var pinched = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.filter { it.pressed }
                        if (fingers.size > 1) {
                            // Con il secondo dito si guarda soltanto: ciò che si stava trascinando si posa.
                            action?.second?.invoke()
                            action = null
                            pinched = true
                            val by = event.calculateZoom()
                            val middle = event.calculateCentroid(useCurrent = true)
                            val moved = event.calculatePan()
                            if (view.aligning) {
                                val focus = projection().toPlane(middle)
                                view.pictureWidth *= by
                                view.pictureAt = focus + (view.pictureAt - focus) * by + moved / projection().unit
                            } else if (view.fitting) {
                                view.moveScenery(moved / projection().unit, by, projection().toPlane(middle))
                            } else {
                                val zoom = (view.zoom * by).coerceIn(0.7f, MAX_ZOOM)
                                val focus = middle - Offset(size.width / 2f, size.height / 2f)
                                view.pan = focus - (focus - view.pan) * (zoom / view.zoom) + moved
                                view.zoom = zoom
                            }
                        } else if (fingers.size == 1 && !pinched) {
                            val finger = fingers.single()
                            if (action == null && (finger.position - down.position).getDistance() > viewConfiguration.touchSlop) action = drag(down.position)
                            if (finger.positionChanged()) action?.first?.invoke(finger.position, finger.position - finger.previousPosition)
                        }
                        event.changes.forEach { it.consume() }
                        if (fingers.isEmpty()) break
                    }
                    if (action != null) action.second() else if (!pinched) tap(down.position)
                }
            },
    ) {
        val p = Projection(view.iso, size, view.zoom, view.pan)
        drawRect(around?.takeIf { view.iso } ?: scheme.surfaceContainerLowest)
        view.scenery?.takeIf { view.iso }?.let { image ->
            // La zona edificabile della miniatura cade sulla griglia, secondo l'allineamento dello scenario.
            val (at, box) = view.sceneryBox(image)
            val corner = p.fromPlane(at)
            drawImage(image, dstOffset = IntOffset(corner.x.roundToInt(), corner.y.roundToInt()), dstSize = IntSize((box.width * p.unit).roundToInt(), (box.height * p.unit).roundToInt()), filterQuality = FilterQuality.Medium)
        }
        view.picture?.let { image ->
            val width = view.pictureWidth * p.unit
            val height = width * image.height / image.width
            val corner = p.fromPlane(view.pictureAt) - Offset(width / 2, height / 2)
            drawImage(image.asImageBitmap(), dstOffset = IntOffset(corner.x.roundToInt(), corner.y.roundToInt()), dstSize = IntSize(width.roundToInt(), height.roundToInt()))
        }
        // Sopra uno screenshot la griglia normale sparisce: per allinearlo servono righe e bordo ben visibili.
        when {
            view.picture != null || view.fitting -> grid(p, Color.White, 0.45f, Color(0xFFFFE000))
            view.scenery != null && view.iso -> grid(p, Color.White, 0.16f, Color.White.copy(alpha = 0.55f))
            else -> grid(p, scheme.outline)
        }
        heat?.let { heat ->
            val top = heat.max().coerceAtLeast(1)
            for (t in heat.indices) if (heat[t] > 0) drawPath(tile(p, t % GRID, t / GRID, 1), lerp(Color(0xFFF5C362), Color(0xFFD02020), heat[t].toFloat() / top).copy(alpha = 0.25f + 0.5f * heat[t] / top))
        }
        val target = view.reach
        val probing = view.probe == Probe.REACH && target != null
        for (piece in sorted) {
            val hidden = data.hidden(piece.id)
            if (view.look == Filter.SCOUT && hidden) continue
            val outline = piece.id != WALL && (view.look == Filter.WALLS || view.look == Filter.TRAPS && !hidden)
            val dim = view.found != null && piece.id != view.found || view.picture != null && view.aligning || view.fitting
            val alpha = if (dim) 0.25f else 1f
            if (piece.id == WALL && view.iso && walls != null) walls.draw(this, p.at(piece.x + 0.5f, piece.y + 0.5f), p.unit, joined[piece] ?: 0, alpha)
            else building(p, data, piece, pictures[piece.id], flag, outline, alpha, scheme)
            if (probing && target != null && data.distance(piece, view.dummy.x, view.dummy.y) <= target.range) drawPath(tile(p, piece.x, piece.y, data[piece.id].size), Color(0xFF3FBF5A), style = Stroke(2.dp.toPx()))
        }
        for (piece in layout.pieces) if (piece in view.doubtful) drawPath(tile(p, piece.x, piece.y, data[piece.id].size), Color(0xFFFF8A00), style = Stroke(3.dp.toPx()))
        if (view.guides) guides(p, scheme.tertiary)
        // I raggi di trappole e Tesla in vista esploratore rivelerebbero dove sono.
        val shown = if (view.ranges) layout.pieces.filter { data[it.id].group == "defense" && (view.look != Filter.SCOUT || !data.hidden(it.id)) } else editor.selected.take(12)
        for (piece in shown + editor.carry.orEmpty().take(12)) range(p, data, piece, layout.townHall, if (view.ranges) 0.05f else 0.12f)
        for (piece in editor.selected) drawPath(tile(p, piece.x, piece.y, data[piece.id].size), scheme.primary, style = Stroke(2.5.dp.toPx()))
        editor.carry?.let { carried ->
            val color = if (editor.carryFits) Color(0xFF3FBF5A) else scheme.error
            for (piece in carried.sortedBy { it.x + it.y }) {
                if (piece.id == WALL && view.iso && walls != null) walls.draw(this, p.at(piece.x + 0.5f, piece.y + 0.5f), p.unit, lifted[piece] ?: 0, 0.8f)
                else building(p, data, piece, pictures[piece.id], flag, false, 0.8f, scheme)
                drawPath(tile(p, piece.x, piece.y, data[piece.id].size), color.copy(alpha = 0.35f))
                drawPath(tile(p, piece.x, piece.y, data[piece.id].size), color, style = Stroke(2.dp.toPx()))
            }
        }
        for (s in layout.strokes + listOfNotNull(sketch)) line(p, s.chunked(2).map { (x, y) -> x / 10f to y / 10f }, scheme.tertiary)
        for (n in layout.notes) {
            val at = p.at(n.x + 0.5f, n.y + 0.5f)
            val text = measurer.measure(n.text.let { if (it.length > 24) it.take(23) + "…" else it }, small(scheme.onTertiaryContainer))
            val pad = 4.dp.toPx()
            drawCircle(scheme.tertiary, 4.dp.toPx(), at)
            drawRoundRect(scheme.tertiaryContainer, at + Offset(pad, -text.size.height - 2 * pad), Size(text.size.width + 2 * pad, text.size.height + 2 * pad), CornerRadius(pad))
            drawText(text, topLeft = at + Offset(2 * pad, -text.size.height - pad))
        }
        box?.let { (a, b) ->
            val path = polygon(p, listOf(a.x to a.y, b.x to a.y, b.x to b.y, a.x to b.y))
            drawPath(path, scheme.primary.copy(alpha = 0.15f))
            drawPath(path, scheme.primary, style = Stroke(1.5.dp.toPx()))
        }
        if (view.probe == Probe.PATH) legs.take(SHOWN_LEGS).forEachIndexed { i, leg ->
            line(p, leg.path, scheme.primary)
            for (w in leg.walls) drawPath(tile(p, w.x, w.y, 1), scheme.error)
            val half = data[leg.target.id].size / 2f
            number(p.at(leg.target.x + half, leg.target.y + half), "${i + 1}", measurer, scheme)
        }
        if (view.probe != Probe.NONE) {
            val at = p.at(view.dummy.x, view.dummy.y)
            if (probing && target != null) circle(p, view.dummy.x, view.dummy.y, target.range, Color(0xFF3FBF5A), 0.12f)
            drawCircle(scheme.primary, 9.dp.toPx(), at)
            drawCircle(scheme.onPrimary, 4.dp.toPx(), at)
        }
    }
}

private fun small(color: Color) = TextStyle(color = color, fontSize = 12.sp)

/** Caselle attraversate dal dito tra due eventi, senza la prima: con un gesto veloce i muri non devono avere buchi. */
fun steps(from: Pair<Int, Int>, to: Pair<Int, Int>): List<Pair<Int, Int>> {
    val out = mutableListOf<Pair<Int, Int>>()
    var (x, y) = from
    while (x != to.first || y != to.second) {
        // Un passo per volta lungo l'asse più lontano: i muri si toccano per il lato, non per lo spigolo.
        if (abs(to.first - x) >= abs(to.second - y)) x += if (to.first > x) 1 else -1 else y += if (to.second > y) 1 else -1
        out += x to y
    }
    return out
}

private fun polygon(p: Projection, points: List<Pair<Float, Float>>) = Path().apply {
    points.forEachIndexed { i, (x, y) -> p.at(x, y).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
    close()
}

private fun tile(p: Projection, x: Int, y: Int, size: Int) = polygon(p, listOf(x to y, x + size to y, x + size to y + size, x to y + size).map { (a, b) -> a.toFloat() to b.toFloat() })

private fun DrawScope.grid(p: Projection, color: Color, inner: Float = 0.18f, edge: Color = color.copy(alpha = 0.9f)) {
    val g = GRID.toFloat()
    for (i in 1 until GRID) {
        drawLine(color.copy(alpha = inner), p.at(i.toFloat(), 0f), p.at(i.toFloat(), g), 1f)
        drawLine(color.copy(alpha = inner), p.at(0f, i.toFloat()), p.at(g, i.toFloat()), 1f)
    }
    for ((a, b) in listOf((0f to 0f) to (g to 0f), (g to 0f) to (g to g), (g to g) to (0f to g), (0f to g) to (0f to 0f)))
        drawLine(edge, p.at(a.first, a.second), p.at(b.first, b.second), 2.dp.toPx())
}

/** Croce centrale e diagonali, per allineare una base simmetrica. */
private fun DrawScope.guides(p: Projection, color: Color) {
    val g = GRID.toFloat()
    // Tratteggiate: gli schizzi hanno lo stesso colore e devono restare distinguibili.
    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    for ((a, b) in listOf((g / 2 to 0f) to (g / 2 to g), (0f to g / 2) to (g to g / 2), (0f to 0f) to (g to g), (g to 0f) to (0f to g)))
        drawLine(color, p.at(a.first, a.second), p.at(b.first, b.second), 1.5.dp.toPx(), pathEffect = dash)
}

private fun DrawScope.building(p: Projection, data: BaseData, piece: Piece, image: ImageBitmap?, flag: Painter, outline: Boolean, alpha: Float, scheme: ColorScheme) {
    val b = data[piece.id]
    val color = COLORS.getValue(b.group)
    val ground = tile(p, piece.x, piece.y, b.size)
    if (!outline) drawPath(ground, color.copy(alpha = if (piece.id == WALL) alpha else 0.35f * alpha))
    drawPath(ground, color.copy(alpha = alpha), style = Stroke(1f))
    if (outline || piece.id == WALL) return
    val half = b.size / 2f
    val center = p.at(piece.x + half, piece.y + half)
    val facing = data.facing(piece)
    if (facing != null) aim(p, piece.x + half, piece.y + half, half, facing, alpha)
    if (image != null) {
        val side = p.radii(half).width * 2.4f
        val scale = side / maxOf(image.width, image.height)
        val w = (image.width * scale).roundToInt()
        val h = (image.height * scale).roundToInt()
        // Il gioco ha una figura per direzione, qui ce n'è una sola: si specchia quando la difesa guarda dall'altra parte.
        val flip = facing != null && (p.at(piece.x + half + facing.first, piece.y + half + facing.second).x < center.x - 0.01f)
        scale(if (flip) -1f else 1f, 1f, center) {
            drawImage(image, dstOffset = IntOffset((center.x - w / 2f).roundToInt(), (center.y - h / 2f).roundToInt()), dstSize = IntSize(w, h), alpha = alpha)
        }
    } else {
        // Cresce con lo zoom come le figure, centrata sulla casella.
        val side = p.radii(half).width * 1.2f
        translate(center.x - side / 2, center.y - side / 2) { with(flag) { draw(Size(side, side), alpha, ColorFilter.tint(scheme.onSurface)) } }
    }
}

/** Freccia a terra davanti a una difesa orientabile: dice dove guarda anche senza raggi. */
private fun DrawScope.aim(p: Projection, x: Float, y: Float, half: Float, dir: Pair<Float, Float>, alpha: Float) {
    val (dx, dy) = dir
    fun at(along: Float, across: Float) = x + dx * along - dy * across to y + dy * along + dx * across
    val arrow = polygon(p, listOf(at(half + 0.9f, 0f), at(half + 0.05f, 0.55f), at(half + 0.05f, -0.55f)))
    drawPath(arrow, Color.White.copy(alpha = 0.95f * alpha))
    drawPath(arrow, Color(0xFF3A2A10).copy(alpha = alpha), style = Stroke(1.5f))
}

private fun DrawScope.circle(p: Projection, x: Float, y: Float, radius: Float, color: Color, fill: Float) {
    val r = p.radii(radius)
    val corner = p.at(x, y) - Offset(r.width, r.height)
    val size = Size(r.width * 2, r.height * 2)
    if (fill > 0) drawOval(color.copy(alpha = fill), corner, size)
    drawOval(color, corner, size, style = Stroke(1.5.dp.toPx()))
}

private fun DrawScope.range(p: Projection, data: BaseData, piece: Piece, townHall: Int, fill: Float) {
    val b = data[piece.id]
    val x = piece.x + b.size / 2f
    val y = piece.y + b.size / 2f
    if (b.trigger > 0) return circle(p, x, y, b.trigger, COLORS.getValue("trap"), fill)
    val shot = b.shot(townHall, piece.mode) ?: return
    val color = when (shot.aim) { 1 -> Color(0xFF93BDF5); 2 -> Color(0xFFF2B15A); else -> Color(0xFFE8E8E8) }
    if (b.cone == 0) circle(p, x, y, shot.range, color, fill)
    else {
        val from = piece.mode * b.step - b.cone / 2f
        val arc = (0..24).map { Math.toRadians((from + b.cone * it / 24f).toDouble()) }.map { x + shot.range * cos(it).toFloat() to y + shot.range * sin(it).toFloat() }
        val path = polygon(p, listOf(x to y) + arc)
        drawPath(path, color.copy(alpha = fill))
        drawPath(path, color, style = Stroke(1.5.dp.toPx()))
    }
    if (shot.min > 0) circle(p, x, y, shot.min, color, 0f)
}

private fun DrawScope.line(p: Projection, points: List<Pair<Float, Float>>, color: Color) {
    for ((a, b) in points.zipWithNext()) drawLine(color, p.at(a.first, a.second), p.at(b.first, b.second), 2.5.dp.toPx(), StrokeCap.Round)
}

private fun DrawScope.number(at: Offset, text: String, measurer: TextMeasurer, scheme: ColorScheme) {
    val shown = measurer.measure(text, small(scheme.onPrimary))
    drawCircle(scheme.primary, 9.dp.toPx(), at)
    drawText(shown, topLeft = at - Offset(shown.size.width / 2f, shown.size.height / 2f))
}
