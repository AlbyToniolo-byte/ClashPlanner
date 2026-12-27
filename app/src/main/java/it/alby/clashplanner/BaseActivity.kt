package it.alby.clashplanner

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Editor di basi a schermo intero. Nel manifest gestisce da sé rotazione e apertura del telefono: la cronologia e i pezzi in mano non si perdono. */
class BaseActivity : ComponentActivity() {
    private lateinit var bases: Bases

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val data = BaseData.load(this)
        val townHall = Store(this).load()?.sections?.get("buildings")?.firstOrNull { it.id == TOWN_HALL }?.level ?: data.townHalls.last
        bases = Bases(BaseStore(this, data), townHall.coerceIn(data.townHalls)) { runOnUiThread { Toast.makeText(this, "Base non salvata: $it", Toast.LENGTH_LONG).show() } }
        val names = Names(this)
        val game = GameData.load(this)
        setContent { ClashTheme { Surface(Modifier.fillMaxSize()) { BaseScreen(bases, data, names, game, ::finish) } } }
    }

    /** Col tema gestito qui Android non ricrea l'attività: le icone di stato vanno ricolorate a mano. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        enableEdgeToEdge()
    }

    override fun onStop() {
        super.onStop()
        bases.flush()
    }
}

/** Le basi salvate; la prima è quella aperta. */
class Bases(private val store: BaseStore, val townHall: Int, private val onError: (String?) -> Unit = {}) {
    var all by mutableStateOf(store.load().ifEmpty { listOf(empty("Base 1")) }); private set
    private var saved = all
    val open get() = all.first()

    private fun empty(name: String, layout: Layout = Layout(townHall)) = SavedBase(System.currentTimeMillis(), name, layout)
    fun change(edit: (SavedBase) -> SavedBase) { all = listOf(edit(open)) + all.drop(1) }
    fun add(name: String, layout: Layout = Layout(townHall)) { all = listOf(empty(name.ifBlank { "Base ${all.size + 1}" }, layout)) + all }
    fun show(base: SavedBase) { all = listOf(base) + (all - base) }
    fun delete(base: SavedBase) { all = (all - base).ifEmpty { listOf(empty("Base 1")) } }

    private val lock = Any()

    /** Scrive l'ultima versione, da qualsiasi thread: chi arriva per ultimo trova lo stato più recente, mai uno vecchio. */
    fun flush() {
        synchronized(lock) {
            val now = all
            if (now === saved) return
            runCatching { store.save(now) }.onSuccess { saved = now }.onFailure { onError(it.message) }
        }
    }
}

private enum class Sheet { NONE, BASES, VERSIONS, TOWN_HALL, FIND, NAME, PASTE }

@Composable
fun BaseScreen(bases: Bases, data: BaseData, names: Names, game: GameData, onClose: () -> Unit) {
    val context = LocalContext.current
    val open = bases.open
    var reload by remember { mutableIntStateOf(0) } // una versione ripristinata riapre l'editor sulla stessa base
    val editor = remember(open.id, reload) { Editor(open.layout, data) { l -> bases.change { it.copy(layout = l) } } }
    val view = remember { BoardView() }
    var sheet by remember { mutableStateOf(Sheet.NONE) }
    var note by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var clipboard by remember { mutableStateOf(emptyList<Piece>()) }
    val layout = editor.layout
    var toast by remember { mutableStateOf<Toast?>(null) }
    // Un avviso nuovo sostituisce il precedente: in coda resterebbero a schermo per minuti.
    fun say(text: String) { toast?.cancel(); toast = Toast.makeText(context, text, Toast.LENGTH_LONG).apply { show() } }

    // Subito e fuori dal thread principale: anche se il processo muore senza onStop la modifica è già scritta.
    LaunchedEffect(bases.all) { withContext(Dispatchers.IO) { bases.flush() } }
    val pictures by produceState(emptyMap<Int, ImageBitmap>(), layout.townHall) {
        value = withContext(Dispatchers.Default) {
            data.pieces.keys.mapNotNull { id -> Pictures.of(context, id, game.level(id, layout.townHall))?.let { id to it.asImageBitmap() } }.toMap()
        }
    }
    val legs by produceState(emptyList<Leg>(), layout, view.probe, view.walker, view.dummy) {
        if (view.probe != Probe.PATH) { value = emptyList(); return@produceState }
        delay(80) // mentre si trascina il punto di partenza si calcola solo quando rallenta
        value = withContext(Dispatchers.Default) { data.trace(layout, view.walker, view.dummy.x, view.dummy.y) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { picture(context, uri) }.onSuccess { view.picture = it; view.aligning = true; view.iso = true; view.pictureAt = Offset.Zero; view.pictureWidth = GRID * 2f }
            .onFailure { say("Immagine non leggibile") }
    }
    // Indietro posa prima ciò che si ha in mano, poi toglie la selezione, poi chiude.
    BackHandler(editor.carry != null || editor.selected.isNotEmpty()) { if (editor.carry != null) editor.cancel() else editor.select(emptyList()) }

    val commands = listOf(
        "Le mie basi" to { sheet = Sheet.BASES },
        "Nuova base" to { bases.add("") },
        "Rinomina" to { sheet = Sheet.NAME },
        "Municipio" to { sheet = Sheet.TOWN_HALL },
        "Versioni" to { sheet = Sheet.VERSIONS },
        "Invia la base" to { share(context, open.name, layout) },
        "Apri una base ricevuta" to { sheet = Sheet.PASTE },
        (if (view.picture == null) "Ricalca uno screenshot" else "Togli lo screenshot") to {
            if (view.picture == null) pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) else { view.picture = null; view.aligning = false }
        },
        "Seleziona tutto" to { editor.use(Tool.SELECT); editor.select(layout.pieces) },
        "Ruota tutta la base" to { editor.select(emptyList()); editor.turn(Turn.RIGHT) },
        "Specchia tutta la base" to { editor.select(emptyList()); editor.turn(Turn.FLIP_X) },
        "Cancella gli schizzi" to { editor.edit(layout.copy(strokes = emptyList())) },
    )

    BoxWithConstraints(Modifier.safeDrawingPadding()) {
        val wide = maxWidth >= 600.dp
        val board = @Composable { modifier: Modifier -> Board(editor, view, pictures, legs, modifier) { x, y -> note = x to y } }
        val controls = @Composable {
            Hint(editor, view, legs)
            Actions(editor, clipboard, { clipboard = it }) { left -> if (left > 0) say("${pieces(left)} in più del consentito: non incollati") }
            Scrolling { for (t in Tool.entries) if (t != Tool.PLACE || editor.tool == t) FilterChip(editor.tool == t, { editor.use(t) }, { Text(if (t == Tool.PLACE) names[editor.placing] else t.label) }) }
            Views(editor, view, names) { sheet = Sheet.FIND }
        }
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(painterResource(R.drawable.ic_back), "Chiudi l'editor") }
                Column(Modifier.weight(1f).clickable(onClickLabel = "Le mie basi", role = Role.Button) { sheet = Sheet.BASES }) {
                    Text(open.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Soft("Municipio ${layout.townHall}")
                }
                IconButton(editor::undo, enabled = editor.canUndo) { Text("↶", Modifier.semantics { contentDescription = "Annulla" }, style = MaterialTheme.typography.titleLarge) }
                IconButton(editor::redo, enabled = editor.canRedo) { Text("↷", Modifier.semantics { contentDescription = "Ripeti" }, style = MaterialTheme.typography.titleLarge) }
                Menu(commands)
            }
            if (wide) Row(Modifier.weight(1f)) {
                board(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(320.dp).verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                    controls()
                    FlowRow { for (id in palette(data, layout)) PaletteItem(id, editor, names, game) }
                }
            } else {
                board(Modifier.weight(1f).fillMaxWidth())
                Column(Modifier.padding(horizontal = 8.dp)) {
                    controls()
                    LazyRow { items(palette(data, layout), { it }) { PaletteItem(it, editor, names, game) } }
                }
            }
        }
    }

    val close = { sheet = Sheet.NONE }
    when (sheet) {
        Sheet.NONE -> {}
        Sheet.BASES -> Saved(bases, close)
        Sheet.VERSIONS -> Versions(open, { v -> bases.change { it.copy(versions = v) } }, close) { v ->
            // Lo stato che si lascia diventa a sua volta una versione, così il ripristino non perde nulla.
            bases.change { b -> b.copy(layout = v.layout, versions = if (b.versions.any { it.layout == b.layout }) b.versions else listOf(Version(System.currentTimeMillis(), b.layout)) + b.versions) }
            reload++
            close()
        }
        Sheet.TOWN_HALL -> Dialog("Municipio", close) {
            // Tutti i livelli provati in questa finestra sono una modifica sola, misurata dalla base di partenza.
            DisposableEffect(editor) { editor.begin(); onDispose { editor.end() } }
            var removed by remember { mutableIntStateOf(0) }
            Stepper("Livello", layout.townHall, data.townHalls) { removed = editor.townHall(it) }
            Soft(if (removed > 0) "Tolti ${pieces(removed)} che il municipio ${layout.townHall} non ha: puoi annullare" else "Si tolgono i pezzi che il municipio scelto non ha.")
        }
        Sheet.FIND -> Dialog("Trova sulla base", close) {
            for (id in layout.pieces.map { it.id }.distinct().sortedBy { names[it] }) Pick("${names[id]} ×${layout.pieces.count { it.id == id }}") { view.found = id; close() }
        }
        Sheet.NAME -> TextDialog("Nome della base", open.name, 30, close) { name -> if (name.isNotBlank()) bases.change { it.copy(name = name.trim()) } }
        Sheet.PASTE -> TextDialog("Codice della base", remember { copied(context) }, 100_000, close) { text ->
            val read = data.readCode(text)
            if (read == null) say("Qui non c'è un codice base valido") else bases.add("Ricevuta", read)
        }
    }
    note?.let { (x, y) -> TextDialog("Nota", layout.notes.find { it.x == x && it.y == y }?.text.orEmpty(), MAX_NOTE, { note = null }) { if (!editor.note(x, y, it)) say("Al massimo $MAX_NOTES note per base") } }
}

/** «1 pezzo», «3 pezzi». */
fun pieces(n: Int) = if (n == 1) "1 pezzo" else "$n pezzi"

/** L'aspetto di un edificio dipende dal livello: qui il massimo del municipio. */
private fun GameData.level(id: Int, townHall: Int) = if (id == TOWN_HALL) townHall else this[id]?.steps?.filter { it.townHall <= townHall }?.maxOfOrNull { it.level } ?: 1

private val GROUP_ORDER = listOf("wall", "defense", "trap", "other", "resource")
private fun palette(data: BaseData, layout: Layout) = data.pieces.entries.filter { (id, b) -> b.counts[layout.townHall - 1] > 0 && (data.total(layout, id) > 0) }
    .sortedWith(compareBy({ it.key != TOWN_HALL }, { GROUP_ORDER.indexOf(it.value.group) }, { it.key })).map { it.key }

private fun copied(context: Context) = context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().takeIf { "CPBASE" in it }.orEmpty()

private fun share(context: Context, name: String, layout: Layout) {
    val text = "$name, municipio ${layout.townHall}. In Clash Planner apri Editor basi, poi Menu, «Apri una base ricevuta» e incolla:\n${layout.toCode()}"
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Invia la base"))
}

private fun picture(context: Context, uri: Uri) = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
    decoder.setTargetSampleSize(maxOf(1, maxOf(info.size.width, info.size.height) / 2048))
}

@Composable
private fun Scrolling(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, content)

@Composable
private fun Menu(commands: List<Pair<String, () -> Unit>>) = Box {
    var open by remember { mutableStateOf(false) }
    TextButton({ open = true }) { Text("Menu") }
    DropdownMenu(open, { open = false }) { for ((label, run) in commands) DropdownMenuItem({ Text(label) }, { open = false; run() }) }
}

/** Una riga sola, sempre presente: la griglia non deve cambiare altezza mentre si lavora. */
@Composable
private fun Hint(editor: Editor, view: BoardView, legs: List<Leg>) {
    val data = editor.data
    val layout = editor.layout
    val reach = view.reach
    val text = when {
        view.aligning -> "Con uno o due dita porta il bordo giallo sul limite della zona edificabile"
        editor.carry != null -> if (editor.carryFits) "Trascina o conferma" else "Qui non c'è posto: trascina altrove"
        view.probe == Probe.PATH -> if (legs.isEmpty()) "Sposta il punto di partenza su una casella libera" else "${legs.size} edifici, ${legs.sumOf { it.walls.size }} muri aperti. Percorso indicativo" + if (legs.size > SHOWN_LEGS) ", si vedono i primi $SHOWN_LEGS" else ""
        view.probe == Probe.REACH && reach != null -> {
            val hit = layout.pieces.count { data[it.id].group !in listOf("wall", "trap") && data.distance(it, view.dummy.x, view.dummy.y) <= reach.range }
            val back = layout.pieces.count { data.covers(layout.townHall, it, view.dummy.x, view.dummy.y, reach.air) }
            "Raggiunge $hit edifici" + if (reach.spell) "" else ", $back difese la colpiscono"
        }
        editor.locked -> "Base bloccata: si guarda e basta"
        view.heat -> "Danno al secondo massimo: ${NUMBER.format(remember(layout, view.air) { data.heat(layout, view.air).max() })}. Senza eroi, castello e Torre degli incantesimi"
        else -> editor.tool.hint
    }
    Text(text, Modifier.padding(4.dp, 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** Ciò che si può fare con i pezzi scelti o in mano. */
@Composable
private fun Actions(editor: Editor, clipboard: List<Piece>, onCopy: (List<Piece>) -> Unit, onPasted: (Int) -> Unit) = Scrolling {
    val selected = editor.selected
    @Composable
    fun action(label: String, enabled: Boolean = true, run: () -> Unit) = AssistChip(run, { Text(label) }, enabled = enabled && !editor.locked)
    val chosen = editor.layout.pieces.filter { it in selected }
    if (editor.carry != null) {
        action("Conferma", editor.carryFits) { editor.drop() }
        action("Lascia") { editor.cancel() }
    } else {
        action("Copia", chosen.isNotEmpty()) { onCopy(chosen) }
        action("Incolla", clipboard.isNotEmpty()) { onPasted(editor.paste(clipboard)) }
    }
    val any = editor.carry != null || chosen.isNotEmpty()
    action("Ruota", any) { editor.turn(Turn.RIGHT) }
    action("Specchia ↔", any) { editor.turn(Turn.FLIP_X) }
    action("Specchia ↕", any) { editor.turn(Turn.FLIP_Y) }
    if (editor.carry == null && chosen.isNotEmpty()) {
        action("Togli") { editor.delete() }
        if (chosen.any { editor.data[it.id].modes > 1 }) action(if (chosen.any { editor.data[it.id].step > 0 }) "Gira la mira" else "Cambia modalità") { editor.nextMode() }
        chosen.singleOrNull()?.let { one ->
            if (one.id == WALL) action("Fila di muri") { editor.select(wallLine(editor.layout.pieces, one)) }
            else action("Tutti uguali") { editor.select(editor.layout.pieces.filter { it.id == one.id }) }
        }
        action("Muri attorno") { editor.wallsAround() }
    }
}

@Composable
private fun Views(editor: Editor, view: BoardView, names: Names, onFind: () -> Unit) {
    @Composable
    fun toggle(label: String, on: Boolean, set: (Boolean) -> Unit) = FilterChip(on, { set(!on) }, { Text(label) })
    fun probe(p: Probe) = { on: Boolean -> editor.cancel(); view.probe = if (on) p else Probe.NONE }
    Scrolling {
        if (view.picture != null) toggle("Allinea screenshot", view.aligning) { view.aligning = it }
        toggle("3D", view.iso) { view.iso = it; view.reset() }
        AssistChip(view::reset, { Text("Centra") })
        toggle(view.found?.let { "Trova: ${names[it]}" } ?: "Trova", view.found != null) { if (it) onFind() else view.found = null }
        toggle("Guide", view.guides) { view.guides = it }
        for (l in Filter.entries.drop(1)) toggle(l.label, view.look == l) { view.look = if (it) l else Filter.ALL }
        toggle("Raggi", view.ranges) { view.ranges = it }
        toggle("Calore", view.heat) { view.heat = it }
        toggle("Portata", view.probe == Probe.REACH) { probe(Probe.REACH)(it); if (view.reach == null) view.reach = editor.data.reach.first() }
        toggle("Percorso", view.probe == Probe.PATH, probe(Probe.PATH))
        toggle("Blocca", editor.locked) { editor.cancel(); editor.locked = it }
    }
    if (view.heat) Choice(listOf(false, true), view.air, { if (it) "Contro l'aria" else "Contro la terra" }) { view.air = it }
    if (view.probe == Probe.REACH) Choice(editor.data.reach, view.reach, { it?.let { r -> "${names[r.id]} ${decimal(r.range)}" }.orEmpty() }) { view.reach = it }
    if (view.probe == Probe.PATH) Choice(Walker.entries, view.walker, { names[it.id] }) { view.walker = it }
}

private fun decimal(v: Float) = (if (v % 1 == 0f) "${v.toInt()}" else "$v").replace('.', ',')

@Composable
private fun PaletteItem(id: Int, editor: Editor, names: Names, game: GameData) {
    val placed = editor.layout.pieces.count { it.id == id }
    val total = editor.data.total(editor.layout, id)
    val active = editor.tool == Tool.PLACE && editor.placing == id
    Column(
        Modifier.width(76.dp).clickable(onClickLabel = "Piazza", role = Role.Button) { editor.use(Tool.PLACE, id) }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Picture(id, R.drawable.ic_flag, if (active) MaterialTheme.colorScheme.primary else Color.Transparent, 44, game.level(id, editor.layout.townHall))
        Text(names[id], style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text("$placed/$total", style = MaterialTheme.typography.labelMedium, color = if (placed < total) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Dialog(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = AlertDialog(
    onClose, { TextButton(onClose) { Text("Chiudi") } }, title = { Text(title, style = MaterialTheme.typography.titleLarge) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), content = content) },
)

@Composable
private fun Pick(label: String, onClick: () -> Unit) = Text(label, Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)

@Composable
private fun TextDialog(title: String, initial: String, max: Int, onClose: () -> Unit, onDone: (String) -> Unit) {
    // Testo già scelto e tastiera aperta: si sostituisce scrivendo, senza cercare il cursore.
    var text by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onClose, { TextButton({ onClose(); onDone(text.text) }) { Text("Conferma") } }, dismissButton = { TextButton(onClose) { Text("Annulla") } },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(text, { text = if (it.text.length <= max) it else it.copy(text = it.text.take(max)) }, Modifier.fillMaxWidth().focusRequester(focus), maxLines = 4)
            // Qui e non fuori: la finestra si compone a parte, e prima il campo non esiste ancora.
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
    )
}

/** Una voce con pulsante per eliminarla, che chiede conferma: una base cancellata non si recupera. */
@Composable
private fun Removable(label: String, detail: String, onDelete: () -> Unit, onClick: () -> Unit) {
    var asking by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick), Arrangement.Center) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Soft(detail)
        }
        if (asking) TextButton({ asking = false; onDelete() }) { Text("Sì, elimina", color = MaterialTheme.colorScheme.error) }
        TextButton({ asking = !asking }) { Text(if (asking) "No" else "Elimina") }
    }
}

@Composable
private fun Saved(bases: Bases, onClose: () -> Unit) = Dialog("Le mie basi", onClose) {
    for (b in bases.all) key(b.id) { Removable(b.name, "Municipio ${b.layout.townHall}, ${pieces(b.layout.pieces.size)}", { bases.delete(b) }) { bases.show(b); onClose() } }
    TextButton({ bases.add(bases.open.name.take(23) + " (copia)", bases.open.layout); onClose() }) { Text("Duplica quella aperta") }
}

@Composable
private fun Versions(base: SavedBase, onChange: (List<Version>) -> Unit, onClose: () -> Unit, onRestore: (Version) -> Unit) = Dialog("Versioni", onClose) {
    if (base.versions.isEmpty()) Soft("Salva una versione prima di provare una modifica: potrai tornare indietro anche dopo aver chiuso l'app.")
    for (v in base.versions) key(v.at) { Removable(clock(v.at / 1000), "Municipio ${v.layout.townHall}, ${pieces(v.layout.pieces.size)}", { onChange(base.versions - v) }) { onRestore(v) } }
    TextButton({ onChange(listOf(Version(System.currentTimeMillis(), base.layout)) + base.versions) }, enabled = base.versions.none { it.layout == base.layout }) { Text("Salva versione attuale") }
}
