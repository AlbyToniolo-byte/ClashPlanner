package it.alby.clashplanner

import androidx.compose.runtime.*

enum class Tool(val label: String, val hint: String) {
    MOVE("Sposta", "Tocca un edificio per sceglierlo, trascinalo per spostarlo"),
    SELECT("Selezione", "Tocca più edifici o trascina un riquadro, poi trascinali insieme"),
    PLACE("Piazza", "Tocca la griglia per piazzare, trascina per tirare i muri"),
    ERASE("Gomma", "Tocca o trascina per togliere"),
    NOTE("Nota", "Tocca una casella per scrivere una nota"),
    SKETCH("Schizzo", "Trascina per disegnare"),
}

private const val HISTORY = 200

/** Stato dell'editor senza interfaccia. [onChange] riceve ogni base completa, mai quella con dei pezzi in mano. */
class Editor(start: Layout, val data: BaseData, private val onChange: (Layout) -> Unit) {
    var layout by mutableStateOf(start); private set
    var selected by mutableStateOf(emptySet<Piece>()); private set
    /** Pezzi sollevati dalla griglia finché non trovano posto. */
    var carry by mutableStateOf<List<Piece>?>(null); private set
    var tool by mutableStateOf(Tool.MOVE); private set
    var placing by mutableIntStateOf(WALL); private set
    var locked by mutableStateOf(false)
    private val undo = mutableStateListOf<Layout>()
    private val redo = mutableStateListOf<Layout>()
    /** Base da cui è partito il gesto o lo spostamento in corso. */
    private var before: Layout? = null
    private var gesture = false
    private var grabbed = emptyList<Piece>()

    val canUndo get() = undo.isNotEmpty() && !locked
    val canRedo get() = redo.isNotEmpty() && !locked
    val carryFits get() = carry?.let { data.fits(layout, it) } ?: false

    fun use(next: Tool, id: Int = placing) {
        cancel()
        selected = emptySet()
        tool = next
        placing = id
    }

    private fun record(old: Layout) {
        if (old == layout) return
        undo += old
        if (undo.size > HISTORY) undo.removeAt(0)
        redo.clear()
        onChange(layout)
    }

    /** Durante un trascinamento le modifiche si annullano tutte insieme. */
    fun edit(next: Layout) {
        if (locked) return
        val old = layout
        layout = next
        if (!gesture) record(old)
    }

    fun begin() { cancel(); before = layout; gesture = true }
    fun end() {
        if (!gesture) return
        gesture = false
        before?.let(::record)
        before = null
    }

    fun undo() = step(undo, redo)
    fun redo() = step(redo, undo)
    private fun step(from: MutableList<Layout>, to: MutableList<Layout>) {
        cancel()
        if (locked || from.isEmpty()) return
        to += layout
        layout = from.removeAt(from.lastIndex)
        selected = emptySet()
        onChange(layout)
    }

    fun at(x: Int, y: Int) = data.at(layout.pieces, x, y)

    fun select(pieces: Collection<Piece>) { selected = pieces.toSet() }
    fun toggle(piece: Piece) { selected = if (piece in selected) selected - piece else selected + piece }

    /** Centra l'edificio sulla casella toccata. */
    fun place(x: Int, y: Int): Boolean {
        val half = (data[placing].size - 1) / 2
        val piece = Piece(placing, x - half, y - half)
        if (locked || !data.canAdd(layout, placing) || !data.fits(layout, listOf(piece))) return false
        edit(layout.copy(pieces = layout.pieces + piece))
        return true
    }

    fun erase(x: Int, y: Int) {
        val piece = at(x, y)
        val note = layout.notes.find { it.x == x && it.y == y }
        if (piece != null) edit(layout.copy(pieces = layout.pieces - piece)) else if (note != null) edit(layout.copy(notes = layout.notes - note))
    }

    fun delete(pieces: Set<Piece> = selected) {
        cancel()
        edit(layout.copy(pieces = layout.pieces.filter { it !in pieces }))
        selected = emptySet()
    }

    private fun lift(pieces: Collection<Piece>, shown: List<Piece> = pieces.toList()) {
        before = layout
        layout = layout.copy(pieces = layout.pieces.filter { it !in pieces })
        selected = emptySet()
        carry = shown
    }

    fun grab(): Boolean {
        if (locked) return false
        if (carry == null) { if (selected.isEmpty()) return false; lift(selected) }
        grabbed = carry!!
        return true
    }

    fun drag(dx: Int, dy: Int) { carry = grabbed.map { it.copy(x = it.x + dx, y = it.y + dy) } }

    /** Posa i pezzi se c'è posto, altrimenti restano in mano. */
    fun drop(): Boolean {
        val held = carry ?: return false
        if (!carryFits) return false
        val old = before!!
        before = null
        carry = null
        layout = layout.copy(pieces = layout.pieces + held)
        // Rimettere tutto dov'era non è una modifica, anche se l'ordine è cambiato.
        if (layout.pieces.toSet() == old.pieces.toSet()) layout = old else record(old)
        selected = if (tool == Tool.MOVE || tool == Tool.SELECT) held.toSet() else emptySet()
        return true
    }

    fun cancel() {
        if (carry == null) return
        carry = null
        layout = before!!
        before = null
    }

    fun turn(turn: Turn) {
        if (locked) return
        val held = carry
        if (held != null) { carry = data.turn(held, turn); return }
        if (selected.isEmpty()) {
            edit(layout.copy(pieces = data.turn(layout.pieces, turn, whole = true)))
            return
        }
        lift(selected, data.turn(layout.pieces.filter { it in selected }, turn))
        drop()
    }

    /** Copie in mano, quante ne consentono le quantità. Restituisce quante ne sono rimaste fuori. */
    fun paste(pieces: List<Piece>): Int {
        if (locked) return pieces.size
        cancel()
        tool = Tool.MOVE
        var trial = layout
        val allowed = pieces.filter { p -> data.canAdd(trial, p.id).also { if (it) trial = trial.copy(pieces = trial.pieces + p) } }
        if (allowed.isNotEmpty()) lift(emptyList(), allowed)
        return pieces.size - allowed.size
    }

    fun nextMode() {
        if (locked) return
        val changed = selected.associateWith { it.copy(mode = (it.mode + 1) % data[it.id].modes) }
        selected = changed.values.toSet()
        edit(layout.copy(pieces = layout.pieces.map { changed[it] ?: it }))
    }

    fun wallsAround() {
        var walls = data.total(layout, WALL) - layout.pieces.count { it.id == WALL }
        edit(layout.copy(pieces = layout.pieces + data.ring(layout, selected).takeWhile { walls-- > 0 }))
    }

    /** Restituisce quanti pezzi non esistono o sono troppi al nuovo municipio. Dentro un gesto si parte sempre
     *  dalla base iniziale: scorrendo i livelli in giù e poi in su i pezzi tolti tornano, e si annulla tutto in una volta. */
    fun townHall(level: Int): Int {
        cancel()
        val from = before.takeIf { gesture } ?: layout
        selected = emptySet()
        edit(data.clean(from.copy(townHall = level)))
        return from.pieces.size - layout.pieces.size
    }

    /** Falso se le note sono già troppe: oltre il limite si perderebbero alla riapertura. */
    fun note(x: Int, y: Int, text: String): Boolean {
        val others = layout.notes.filter { it.x != x || it.y != y }
        if (text.isNotBlank() && others.size >= MAX_NOTES) return false
        edit(layout.copy(notes = others + listOfNotNull(text.trim().takeIf { it.isNotEmpty() }?.let { Note(x, y, it) })))
        return true
    }

    /** Oltre il limite il tratto si accorcia subito, così ciò che si vede è ciò che si ritrova. */
    fun sketch(stroke: List<Int>) {
        val room = (MAX_POINTS - layout.strokes.sumOf { it.size }) / 2 * 2
        val kept = stroke.take(room)
        if (kept.size > 2) edit(layout.copy(strokes = layout.strokes + listOf(kept)))
    }
}
