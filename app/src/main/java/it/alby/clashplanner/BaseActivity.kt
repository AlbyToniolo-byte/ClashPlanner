package it.alby.clashplanner

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Editor di basi a schermo intero. Nel manifest gestisce da sé rotazione e apertura del telefono: la cronologia e i pezzi in mano non si perdono. */
class BaseActivity : ComponentActivity() {
    private lateinit var bases: Bases
    private var shared by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val data = BaseData.load(this)
        val townHall = Store(this).load()?.sections?.get("buildings")?.firstOrNull { it.id == TOWN_HALL }?.level ?: data.townHalls.last
        bases = Bases(BaseStore(this, data), townHall.coerceIn(data.townHalls)) { runOnUiThread { Toast.makeText(this, "Base non salvata: $it", Toast.LENGTH_LONG).show() } }
        val names = Names(this)
        val game = GameData.load(this)
        val sceneries = Sceneries(this)
        if (savedInstanceState == null) shared = intent.sharedPicture()
        setContent { ClashTheme { Surface(Modifier.fillMaxSize()) { BaseScreen(bases, data, names, game, sceneries, shared, { shared = it }, ::finish) } } }
    }

    /** Uno screenshot condiviso mentre l'editor è già aperto: c'è un solo editor alla volta, due si sovrascriverebbero le basi. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.sharedPicture()?.let { shared = it }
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

private enum class Sheet { NONE, BASES, VERSIONS, TOWN_HALL, FIND, NAME, PASTE, VIEWS, SCENERY }

/** Schede della tavolozza: con poche figure per scheda si trova un edificio senza scorrere a lungo. Il muro sta con le difese, il municipio con gli altri edifici. */
private enum class Shelf(val label: String, val groups: List<String>) {
    DEFENSES("Difese", listOf("wall", "defense")), TRAPS("Trappole", listOf("trap")), RESOURCES("Risorse", listOf("resource")), OTHER("Edifici", listOf("other")),
}

/** Strumenti con icona e nome: Piazza non c'è perché si sceglie toccando un edificio nella tavolozza. */
private val TOOLS = listOf(Tool.MOVE to R.drawable.ic_move, Tool.SELECT to R.drawable.ic_select, Tool.ERASE to R.drawable.ic_eraser, Tool.NOTE to R.drawable.ic_note, Tool.SKETCH to R.drawable.ic_sketch)

@Composable
fun BaseScreen(bases: Bases, data: BaseData, names: Names, game: GameData, sceneries: Sceneries, shared: Uri?, onShared: (Uri?) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val open = bases.open
    var reload by remember { mutableIntStateOf(0) } // una versione ripristinata riapre l'editor sulla stessa base
    val editor = remember(open.id, reload) { Editor(open.layout, data) { l -> bases.change { it.copy(layout = l) } } }
    val view = remember { BoardView() }
    var sheet by remember { mutableStateOf(Sheet.NONE) }
    var note by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var clipboard by remember { mutableStateOf(emptyList<Piece>()) }
    var shelf by remember { mutableStateOf(Shelf.DEFENSES) }
    var scenery by remember { mutableStateOf(sceneries.chosen) }
    val layout = editor.layout
    var toast by remember { mutableStateOf<Toast?>(null) }
    // Un avviso nuovo sostituisce il precedente: in coda resterebbero a schermo per minuti.
    fun say(text: String) { toast?.cancel(); toast = Toast.makeText(context, text, Toast.LENGTH_LONG).apply { show() } }

    // Subito e fuori dal thread principale: anche se il processo muore senza onStop la modifica è già scritta.
    LaunchedEffect(bases.all) { withContext(Dispatchers.IO) { bases.flush() } }
    LaunchedEffect(scenery) {
        view.fitting = false
        val name = scenery ?: return@LaunchedEffect run { view.scenery = null }
        view.fit = sceneries.fit(name)
        view.scenery = sceneries.load(name)?.asImageBitmap() ?: null.also { say("Scenario non scaricato: la prima volta serve la connessione") }
    }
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
    // Lo screenshot vale solo per la base che ricalca: aprendone un'altra si toglie.
    var traced by remember { mutableLongStateOf(0) }
    LaunchedEffect(open.id) { if (view.picture != null && traced != open.id) view.untrace() }
    LaunchedEffect(editor.selected) { view.doubtful -= editor.selected }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching { picture(context, uri) }.onSuccess { view.trace(it); traced = open.id }
            .onFailure { say("Immagine non leggibile") }
    }
    val pickBase = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) onShared(uri) }
    var reading by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(shared) {
        val uri = shared ?: return@LaunchedEffect
        if (uri == Uri.EMPTY) { pickBase.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)); onShared(null); return@LaunchedEffect }
        reading = 0f
        runCatching {
            withContext(Dispatchers.Default) {
                val image = picture(context, uri)
                image to data.recognize(context, game, image) { ensureActive(); reading = maxOf(reading, it) }
            }
        }.onSuccess { (image, read) ->
            editor.cancel()
            bases.add("Da screenshot", read?.layout ?: Layout(bases.townHall))
            traced = bases.open.id
            if (read != null) {
                view.lay(image, read)
                say("Letti ${pieces(read.layout.pieces.size)}. Controlla quelli bordati in arancione e ciò che manca")
            } else {
                view.trace(image)
                say("Non riconosco la base da sola: allinea lo screenshot e ricalcala")
            }
        }.onFailure { if (it is CancellationException) throw it else say("Immagine non leggibile") }
        onShared(null)
    }
    if (shared != null && shared != Uri.EMPTY) AlertDialog(
        {}, { TextButton({ onShared(null) }) { Text("Annulla") } }, title = { Text("Leggo la base", style = MaterialTheme.typography.titleLarge) },
        text = { Column { LinearProgressIndicator({ reading }, Modifier.fillMaxWidth().padding(vertical = 8.dp)); Soft("Tutto sul telefono, lo screenshot non viene inviato.") } },
    )
    // L'allineamento si salva quando si finisce, non a ogni movimento delle dita.
    val endFit: () -> Unit = { view.fitting = false; scenery?.let { sceneries.saveFit(it, view.fit) } }
    BackHandler(view.fitting) { endFit() }
    // Indietro posa prima ciò che si ha in mano, poi toglie la selezione, poi chiude.
    BackHandler(editor.carry != null || editor.selected.isNotEmpty()) { if (editor.carry != null) editor.cancel() else editor.select(emptyList()) }

    val commands = listOf(
        "Le mie basi" to { sheet = Sheet.BASES },
        "Nuova base" to { bases.add("") },
        "Base da uno screenshot" to { pickBase.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        "Rinomina" to { sheet = Sheet.NAME },
        "Municipio" to { sheet = Sheet.TOWN_HALL },
        "Versioni" to { sheet = Sheet.VERSIONS },
        "Invia la base" to { share(context, open.name, layout) },
        "Apri una base ricevuta" to { sheet = Sheet.PASTE },
        "Seleziona tutto" to { editor.use(Tool.SELECT); editor.select(layout.pieces) },
        "Ruota tutta la base" to { editor.select(emptyList()); editor.turn(Turn.RIGHT) },
        "Specchia tutta la base" to { editor.select(emptyList()); editor.turn(Turn.FLIP_X) },
        "Cancella gli schizzi" to { editor.edit(layout.copy(strokes = emptyList())) },
    )
    val onPaste = { left: Int -> if (left > 0) say("${pieces(left)} in più del consentito: non incollati") }
    val shelves = remember(layout) { Shelf.entries.associateWith { s -> palette(data, layout).filter { data[it].group in s.groups } } }

    BoxWithConstraints(Modifier.safeDrawingPadding()) {
        // Comandi a destra solo in orizzontale: col telefono aperto, quasi quadrato, la griglia rende di più a tutta larghezza.
        val wide = maxWidth >= 600.dp && maxWidth > maxHeight
        // Gli strumenti sotto la griglia, i comandi per i pezzi scelti di lato, sopra la griglia, solo quando servono.
        val stage = @Composable { modifier: Modifier ->
            Box(modifier) {
                Board(editor, view, pictures, legs, Modifier.fillMaxSize()) { x, y -> note = x to y }
                Actions(editor, clipboard, { clipboard = it; say("Copiati ${pieces(it.size)}") }, onPaste, Modifier.align(Alignment.CenterEnd).padding(8.dp))
            }
        }
        val controls = @Composable {
            Hint(editor, view, legs)
            if (view.fitting) Fitting(view, { scenery?.let { view.fit = sceneries.measured(it) }; Unit }, endFit) else Analysis(editor, view, names)
            Tools(editor, clipboard, onPaste)
            Shelves(shelf, shelves, editor) { shelf = it }
        }
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClose) { Icon(painterResource(R.drawable.ic_back), "Chiudi l'editor") }
                Column(Modifier.weight(1f).clickable(onClickLabel = "Le mie basi", role = Role.Button) { sheet = Sheet.BASES }) {
                    Text(open.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Soft("Municipio ${layout.townHall}")
                }
                IconButton(editor::undo, enabled = editor.canUndo) { Icon(painterResource(R.drawable.ic_undo), "Annulla") }
                IconButton(editor::redo, enabled = editor.canRedo) { Icon(painterResource(R.drawable.ic_redo), "Ripeti") }
                IconButton({ sheet = Sheet.VIEWS }) { Icon(painterResource(R.drawable.ic_layers), "Viste e analisi") }
                Menu(commands)
            }
            val items = shelves.getValue(shelf)
            if (wide) Row(Modifier.weight(1f)) {
                stage(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(336.dp).fillMaxHeight().padding(horizontal = 8.dp)) {
                    controls()
                    LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.weight(1f)) { items(items, { it }) { PaletteItem(it, editor, names, game) } }
                }
            } else {
                stage(Modifier.weight(1f).fillMaxWidth())
                Column(Modifier.padding(horizontal = 8.dp)) {
                    controls()
                    // Due file che scorrono di lato: a telefono chiuso un'intera scheda sta in una o due schermate.
                    LazyHorizontalGrid(GridCells.Fixed(2), Modifier.fillMaxWidth().height(176.dp)) { items(items, { it }) { PaletteItem(it, editor, names, game) } }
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
        Sheet.VIEWS -> Views(editor, view, scenery, names, close, onFind = { sheet = Sheet.FIND }, onScenery = { sheet = Sheet.SCENERY }, onFit = { on ->
            if (on) { view.aligning = false; view.iso = true; view.fitting = true; close() } else endFit()
        }) {
            if (view.picture == null) pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) else view.untrace()
        }
        Sheet.SCENERY -> SceneryPicker(sceneries, scenery, close) { scenery = it; sceneries.chosen = it; view.iso = true; close() }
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

@Composable
private fun Menu(commands: List<Pair<String, () -> Unit>>) = Box {
    var open by remember { mutableStateOf(false) }
    IconButton({ open = true }) { Icon(painterResource(R.drawable.ic_more), "Menu") }
    DropdownMenu(open, { open = false }) { for ((label, run) in commands) DropdownMenuItem({ Text(label) }, { open = false; run() }) }
}

/** Pulsante con icona e nome sotto: le sole icone non dicono abbastanza. */
@Composable
private fun Command(icon: Int, label: String, modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true, turned: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val color = when { !enabled -> scheme.onSurface.copy(alpha = 0.38f); selected -> scheme.onSecondaryContainer; else -> scheme.onSurfaceVariant }
    Column(
        modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) scheme.secondaryContainer else Color.Transparent)
            .selectable(selected, enabled, Role.Button, onClick = onClick).padding(horizontal = 2.dp, vertical = 6.dp),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Icon(painterResource(icon), null, Modifier.size(22.dp).rotate(if (turned) 90f else 0f), color)
        Text(label, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Una riga sola, sempre presente: la griglia non deve cambiare altezza mentre si lavora. */
@Composable
private fun Hint(editor: Editor, view: BoardView, legs: List<Leg>) {
    val data = editor.data
    val layout = editor.layout
    val reach = view.reach
    val chosen = editor.selected.size
    val text = when {
        view.aligning -> "Con uno o due dita porta il bordo giallo sul limite della zona edificabile"
        view.fitting -> "Con uno o due dita porta lo scenario sotto il bordo giallo: dentro devono restare tutte le caselle edificabili"
        editor.carry != null -> if (editor.carryFits) "Trascina, poi Posa" else "Qui non c'è posto: trascina altrove"
        view.probe == Probe.PATH -> if (legs.isEmpty()) "Sposta il punto di partenza su una casella libera" else "${legs.size} edifici, ${legs.sumOf { it.walls.size }} muri aperti. Percorso indicativo" + if (legs.size > SHOWN_LEGS) ", si vedono i primi $SHOWN_LEGS" else ""
        view.probe == Probe.REACH && reach != null -> {
            val hit = layout.pieces.count { data[it.id].group !in listOf("wall", "trap") && data.distance(it, view.dummy.x, view.dummy.y) <= reach.range }
            val back = layout.pieces.count { data.covers(layout.townHall, it, view.dummy.x, view.dummy.y, reach.air) }
            "Raggiunge $hit edifici" + if (reach.spell) "" else ", $back difese la colpiscono"
        }
        editor.locked -> "Base bloccata: si guarda e basta"
        view.heat -> "Danno al secondo massimo: ${NUMBER.format(remember(layout, view.air) { data.heat(layout, view.air).max() })}. Senza eroi, castello e Torre degli incantesimi"
        chosen > 0 -> "${pieces(chosen)} ${if (chosen == 1) "scelto" else "scelti"}: trascina o usa i comandi a destra"
        view.doubtful.isNotEmpty() -> "${pieces(view.doubtful.size)} da controllare, col bordo arancione: tocca quelli giusti, sposta o togli gli altri"
        else -> editor.tool.hint
    }
    Text(text, Modifier.padding(4.dp, 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Tools(editor: Editor, clipboard: List<Piece>, onPasted: (Int) -> Unit) = Row(Modifier.fillMaxWidth()) {
    for ((tool, icon) in TOOLS) Command(icon, tool.label, Modifier.weight(1f), editor.tool == tool) { editor.use(tool) }
    Command(R.drawable.ic_paste, "Incolla", Modifier.weight(1f), enabled = clipboard.isNotEmpty() && !editor.locked) { onPasted(editor.paste(clipboard)) }
}

/** Comandi per ciò che si ha in mano o si è scelto, di lato sopra la griglia. Spariscono quando non c'è nulla da fare. */
@Composable
private fun Actions(editor: Editor, clipboard: List<Piece>, onCopy: (List<Piece>) -> Unit, onPasted: (Int) -> Unit, modifier: Modifier) {
    val chosen = editor.layout.pieces.filter { it in editor.selected }
    if (editor.locked || editor.carry == null && chosen.isEmpty()) return
    Surface(modifier.width(72.dp), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f), shadowElevation = 3.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(4.dp)) {
            @Composable
            fun action(icon: Int, label: String, enabled: Boolean = true, turned: Boolean = false, run: () -> Unit) = Command(icon, label, Modifier.fillMaxWidth(), enabled = enabled, turned = turned, onClick = run)
            if (editor.carry != null) {
                action(R.drawable.ic_check, "Posa", editor.carryFits) { editor.drop() }
                action(R.drawable.ic_close, "Lascia") { editor.cancel() }
            }
            action(R.drawable.ic_rotate, "Ruota") { editor.turn(Turn.RIGHT) }
            val aims = (editor.carry ?: chosen).any { editor.data[it.id].step > 0 }
            if (editor.carry == null && chosen.any { editor.data[it.id].modes > 1 }) action(R.drawable.ic_aim, if (aims) "Mira" else "Modalità") { editor.nextMode() }
            action(R.drawable.ic_flip, "Specchia") { editor.turn(Turn.FLIP_X) }
            action(R.drawable.ic_flip, "Capovolgi", turned = true) { editor.turn(Turn.FLIP_Y) }
            if (editor.carry == null) {
                action(R.drawable.ic_copy, "Copia") { onCopy(chosen) }
                action(R.drawable.ic_delete, "Togli") { editor.delete() }
                chosen.singleOrNull()?.let { one ->
                    if (one.id == WALL) action(R.drawable.ic_same, "Fila") { editor.select(wallLine(editor.layout.pieces, one)) }
                    else action(R.drawable.ic_same, "Uguali") { editor.select(editor.layout.pieces.filter { it.id == one.id }) }
                }
                action(R.drawable.ic_walls_around, "Recinto") { editor.wallsAround() }
            }
        }
    }
}

/** Le scelte dell'analisi accesa, con il modo di spegnerla. */
/** Inclinazione dello scenario e uscita dall'allineamento: spostamento e grandezza si cambiano con le dita sulla griglia. */
@Composable
private fun Fitting(view: BoardView, onReset: () -> Unit, onDone: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text("Inclinazione", style = MaterialTheme.typography.labelLarge)
    Slider(view.fit.tilt, { view.fit = view.fit.copy(tilt = it) }, Modifier.weight(1f).padding(horizontal = 8.dp), valueRange = 0.6f..0.9f)
    TextButton(onReset) { Text("Ripristina") }
    FilledTonalButton(onDone) { Text("Fatto") }
}

@Composable
private fun Analysis(editor: Editor, view: BoardView, names: Names) {
    if (!view.heat && view.probe == Probe.NONE) return
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton({ view.heat = false; view.probe = Probe.NONE }) { Icon(painterResource(R.drawable.ic_close), "Spegni l'analisi") }
        when {
            view.probe == Probe.REACH -> Choice(editor.data.reach, view.reach, { it?.let { r -> "${names[r.id]} ${decimal(r.range)}" }.orEmpty() }) { view.reach = it }
            view.probe == Probe.PATH -> Choice(Walker.entries, view.walker, { names[it.id] }) { view.walker = it }
            else -> Choice(listOf(false, true), view.air, { if (it) "Contro l'aria" else "Contro la terra" }) { view.air = it }
        }
    }
}

@Composable
private fun Shelves(shelf: Shelf, shelves: Map<Shelf, List<Int>>, editor: Editor, onSelect: (Shelf) -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        for (s in Shelf.entries) {
            val ids = shelves.getValue(s)
            if (ids.isEmpty()) continue
            // Quanti pezzi restano da piazzare: si vede subito quale scheda è incompleta.
            val left = ids.sumOf { id -> (editor.data.total(editor.layout, id) - editor.layout.pieces.count { it.id == id }).coerceAtLeast(0) }
            FilterChip(s == shelf, { onSelect(s) }, { Text(if (left > 0) "${s.label} · $left" else s.label) })
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Views(editor: Editor, view: BoardView, scenery: String?, names: Names, onClose: () -> Unit, onFind: () -> Unit, onScenery: () -> Unit, onFit: (Boolean) -> Unit, onPicture: () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        @Composable
        fun toggle(label: String, on: Boolean, set: (Boolean) -> Unit) = FilterChip(on, { set(!on) }, { Text(label) })
        fun probe(p: Probe) = { on: Boolean -> editor.cancel(); view.probe = if (on) p else Probe.NONE }
        @Composable
        fun section(title: String, content: @Composable FlowRowScope.() -> Unit) {
            Text(title, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            section("Vista") {
                toggle("3D", view.iso) { view.iso = it; view.reset() }
                AssistChip({ view.reset(); onClose() }, { Text("Centra") })
                toggle("Guide", view.guides) { view.guides = it }
                toggle(view.found?.let { "Trova: ${names[it]}" } ?: "Trova", view.found != null) { if (it) onFind() else view.found = null }
            }
            section("Mostra") { for (l in Filter.entries) toggle(l.label, view.look == l) { view.look = l } }
            section("Analisi") {
                toggle("Raggi", view.ranges) { view.ranges = it }
                toggle("Calore", view.heat) { view.heat = it; if (it) onClose() }
                toggle("Portata", view.probe == Probe.REACH) { probe(Probe.REACH)(it); if (view.reach == null) view.reach = editor.data.reach.first(); if (it) onClose() }
                toggle("Percorso", view.probe == Probe.PATH) { probe(Probe.PATH)(it); if (it) onClose() }
            }
            section("Sfondo") {
                AssistChip({ onScenery() }, { Text(scenery?.let { "Scenario: ${sceneryLabel(it)}" } ?: "Scegli lo scenario") }, leadingIcon = { Icon(painterResource(R.drawable.ic_scenery), null, Modifier.size(18.dp)) })
                if (scenery != null && view.scenery != null) toggle("Allinea scenario", view.fitting, onFit)
                AssistChip({ onPicture(); onClose() }, { Text(if (view.picture == null) "Ricalca uno screenshot" else "Togli lo screenshot") })
                if (view.picture != null) toggle("Allinea screenshot", view.aligning) { view.aligning = it }
            }
            section("Modifiche") { toggle("Blocca la base", editor.locked) { editor.cancel(); editor.locked = it } }
        }
    }

/** Miniature degli scenari del gioco: ognuna si scarica quando compare. */
@Composable
private fun SceneryPicker(sceneries: Sceneries, chosen: String?, onClose: () -> Unit, onPick: (String?) -> Unit) = AlertDialog(
    onClose, { TextButton(onClose) { Text("Chiudi") } }, title = { Text("Scenario", style = MaterialTheme.typography.titleLarge) },
    text = {
        LazyVerticalGrid(GridCells.Adaptive(112.dp), Modifier.heightIn(max = 520.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { SceneryItem("Nessuno", null, chosen == null) { onPick(null) } }
            items(sceneries.names, { it }) { name ->
                val image by produceState<ImageBitmap?>(null, name) { value = sceneries.load(name)?.asImageBitmap() }
                SceneryItem(sceneryLabel(name), image, chosen == name) { onPick(name) }
            }
        }
    },
)

@Composable
private fun SceneryItem(label: String, image: ImageBitmap?, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.clip(RoundedCornerShape(12.dp)).background(if (selected) scheme.secondaryContainer else Color.Transparent).selectable(selected, role = Role.Button, onClick = onClick).padding(4.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(714f / 490f).clip(RoundedCornerShape(8.dp)).background(scheme.surfaceContainerHighest), Alignment.Center) {
            if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(label, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun decimal(v: Float) = (if (v % 1 == 0f) "${v.toInt()}" else "$v").replace('.', ',')

@Composable
private fun PaletteItem(id: Int, editor: Editor, names: Names, game: GameData) {
    val placed = editor.layout.pieces.count { it.id == id }
    val total = editor.data.total(editor.layout, id)
    val active = editor.tool == Tool.PLACE && editor.placing == id
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.width(76.dp).padding(2.dp).clip(RoundedCornerShape(12.dp)).background(if (active) scheme.secondaryContainer else Color.Transparent)
            .selectable(active, role = Role.Button) { editor.use(Tool.PLACE, id) }.padding(4.dp)
            // Completati restano al loro posto, più tenui: le figure non cambiano posizione mentre si costruisce.
            .alpha(if (placed < total || active) 1f else 0.5f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Picture(id, R.drawable.ic_flag, Color.Transparent, 44, game.level(id, editor.layout.townHall))
        Text(names[id], style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text("$placed/$total", style = MaterialTheme.typography.labelMedium, color = if (placed < total) scheme.primary else scheme.onSurfaceVariant)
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
