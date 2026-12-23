package it.alby.clashplanner

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import android.util.SizeF
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** Finestra di un widget: si apre quando lo aggiungi e, tenendolo premuto sulla Home, quando ne cambi le impostazioni. */
class WidgetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result) // tornando indietro la Home non aggiunge il widget
        val manager = AppWidgetManager.getInstance(this)
        // L'activity è aperta a tutti perché la avvia la Home: un id che non è nostro si rifiuta.
        val provider = manager.getAppWidgetInfo(id)?.provider?.takeIf { it.packageName == packageName }
        val kind = Kind.entries.firstOrNull { it.provider.name == provider?.className } ?: return finish()
        val store = WidgetStore(this)
        val data = WidgetData.load(this)
        val size = Widget.sizes(manager.getAppWidgetOptions(id), kind).first()
        setContent {
            ClashTheme {
                WidgetSetup(kind, store.load(id, kind), data, size, ::finish) {
                    store.save(id, it)
                    Widget.update(this)
                    setResult(RESULT_OK, result)
                    finish()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WidgetSetup(kind: Kind, initial: WidgetSettings, data: WidgetData, size: SizeF, onCancel: () -> Unit, onSave: (WidgetSettings) -> Unit) {
    // Salvato come testo: ruotare o aprire il telefono non perde le scelte.
    var json by rememberSaveable { mutableStateOf(initial.toJson()) }
    val settings = remember(json) { widgetSettings(json, kind) }
    val change: (WidgetSettings) -> Unit = { json = it.toJson() }
    Scaffold(
        topBar = { TopAppBar({ Text("Widget: ${stringResource(kind.title)}", style = MaterialTheme.typography.titleLarge) }) },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.navigationBarsPadding().fillMaxWidth().padding(16.dp, 12.dp), Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onCancel, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Annulla") }
                    Button({ onSave(settings) }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Salva") }
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(Modifier.padding(padding).fillMaxSize()) {
            // L'anteprima resta ferma mentre si scorrono le opzioni: ogni scelta si vede subito.
            if (maxWidth >= 600.dp) Row {
                Preview(kind, settings, data, size, Modifier.weight(1f).fillMaxHeight().padding(16.dp, 8.dp, 8.dp, 16.dp))
                Options(kind, settings, Modifier.weight(1f), change)
            } else Column {
                Preview(kind, settings, data, size, Modifier.fillMaxWidth().padding(16.dp, 8.dp))
                Options(kind, settings, Modifier.weight(1f), change)
            }
        }
    }
}

/** Uno sfondo colorato al posto di quello della Home, che l'app non può leggere: serve a giudicare la trasparenza. */
private val WALLPAPER = Brush.linearGradient(listOf(Color(0xFF3E6B89), Color(0xFF7D8F69), Color(0xFFD9A25F)))

@Composable
private fun Preview(kind: Kind, settings: WidgetSettings, data: WidgetData, size: SizeF, modifier: Modifier) =
    BoxWithConstraints(modifier.clip(RoundedCornerShape(28.dp)).background(WALLPAPER).padding(16.dp), Alignment.Center) {
        val fit = SizeF(minOf(size.width, maxWidth.value), minOf(size.height, 280f))
        val context = LocalContext.current
        val views = remember(settings, fit) { WidgetPainter(context, kind, settings, data).draw(fit) }
        AndroidView(
            ::FrameLayout,
            // Un solo elemento per TalkBack: il contenuto è lo stesso che si sente sulla Home.
            Modifier.size(fit.width.dp, fit.height.dp).semantics { contentDescription = "Anteprima del widget" },
        ) { frame ->
            frame.removeAllViews()
            frame.addView(views.apply(frame.context, frame))
        }
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(kind: Kind, settings: WidgetSettings, modifier: Modifier, onChange: (WidgetSettings) -> Unit) =
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 24.dp), Arrangement.spacedBy(8.dp)) {
        Header("Cosa mostrare")
        Panel {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (part in kind.parts) {
                    val on = part in settings.parts
                    // L'ultima voce non si toglie: resterebbe un widget vuoto.
                    FilterChip(on, { onChange(settings.copy(parts = if (on) settings.parts - part else settings.parts + part)) }, { Text(part.label) }, enabled = !on || settings.parts.size > 1)
                }
            }
        }
        Header("Aspetto")
        Panel {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (look in Look.entries) FilterChip(settings.look == look, { onChange(settings.copy(look = look)) }, { Text(look.label) })
            }
            Row(Modifier.padding(top = 8.dp)) {
                Text("Sfondo", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text(if (settings.opacity == 0) "Trasparente" else "${settings.opacity}%", style = MaterialTheme.typography.titleMedium)
            }
            Slider(settings.opacity.toFloat(), { onChange(settings.copy(opacity = Math.round(it / 10) * 10)) }, Modifier.semantics { contentDescription = "Opacità dello sfondo" }, valueRange = 0f..100f, steps = 9)
        }
        Header("Dettagli")
        Panel {
            Toggle("Conto alla rovescia", "Sotto le 24 ore scorre al secondo. Spento, mostra solo giorno e ora.", settings.countdown) { onChange(settings.copy(countdown = it)) }
            Toggle("Figure del gioco", "", settings.pictures) { onChange(settings.copy(pictures = it)) }
            if (kind != Kind.NEXT) Toggle("Righe compatte", "Più righe nello stesso spazio, senza dettagli.", settings.compact) { onChange(settings.copy(compact = it)) }
        }
        Header("Al tocco")
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf(true to "Apri il gioco", false to "Apri Clash Planner").forEachIndexed { i, (game, label) ->
                SegmentedButton(settings.game == game, { onChange(settings.copy(game = game)) }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(label) }
            }
        }
    }

@Composable
private fun Toggle(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, null)
    }
