package it.alby.clashplanner

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private val MONTH = DateTimeFormatter.ofPattern("MMMM", Locale.ITALIAN)
private val DAY = DateTimeFormatter.ofPattern("EEE d", Locale.ITALIAN)

private val MONTH_LINE = 18.sp // altezza della riga dei mesi, che la linea di adesso non deve attraversare

private val Track.label
    get() = when (slot) {
        Slot.LAB -> if (number == null) "Ricercatore goblin" else "Laboratorio"
        Slot.PET -> "Casa degli animali"
        else -> if (number == null) "Costruttore goblin" else "Costruttore ${number + 1}"
    }

/** Chi lavora a cosa e quando, con i lavori già calcolati dal piano. Sola lettura. */
@Composable
fun TimelinePanel(tracks: List<Track>, settings: PlanSettings, names: Names, now: Long) = Panel {
    var days by rememberSaveable { mutableIntStateOf(7) }
    var open by remember { mutableStateOf<Pair<Track, Span>?>(null) }
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
    val axis = remember(today, days, zone) { Axis(today, days + 1, zone) }
    val density = LocalDensity.current
    // Con caratteri grandi crescono anche righe e giorni, altrimenti le date si sovrappongono.
    val scale = density.fontScale.coerceAtLeast(1f)
    val day = (if (days == 7) 88.dp else 36.dp) * scale
    val row = 44.dp * scale
    val scroll = key(days) { rememberScrollState() }

    Choice(listOf(7, 30), days, { "$it giorni" }) { days = it }
    Row {
        Column(Modifier.padding(end = 8.dp)) {
            Dates(" ", " ")
            for (t in tracks) Row(
                Modifier.height(row).clearAndSetSemantics { contentDescription = t.label; heading() },
                Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
            ) {
                Icon(painterResource(t.slot.icon), null, Modifier.size(20.dp), t.slot.tint())
                if (t.slot == Slot.BUILDER) Text(t.number?.let { "${it + 1}" } ?: "G", style = MaterialTheme.typography.labelLarge)
            }
        }
        Box(Modifier.weight(1f).horizontalScroll(scroll)) {
            Column(Modifier.width(day * axis.columns).calendar(axis, day, settings.freeInLeague, now)) {
                // Ogni lavoro dice già le proprie date: lette una a una, queste rallenterebbero e basta.
                Row(Modifier.clearAndSetSemantics {}) {
                    repeat(axis.columns) { i ->
                        val date = axis.first.plusDays(i.toLong())
                        Box(Modifier.width(day)) { Dates(if (i == 0 || date.dayOfMonth == 1) MONTH.format(date) else " ", if (days == 7) DAY.format(date) else "${date.dayOfMonth}") }
                    }
                }
                val window = visible(scroll, day)
                for (t in tracks) Spans(t, axis, day, row, scroll, window, names) { open = t to it }
            }
        }
    }
    Legend(settings.freeInLeague)
    open?.let { (track, span) -> Details(track, span, names, { open = track to it }) { open = null } }
}

@Composable
private fun Dates(month: String, day: String) = Column {
    // I mesi sono più larghi di un giorno: proseguono sopra le colonne seguenti.
    Text(month, Modifier.wrapContentWidth(Alignment.Start, unbounded = true), softWrap = false, style = MaterialTheme.typography.labelLarge)
    Text(day, Modifier.padding(start = 4.dp), softWrap = false, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Fondo dei giorni di lega, separatori e, sopra i lavori, la riga di adesso. */
@Composable
private fun Modifier.calendar(axis: Axis, day: Dp, league: Boolean, now: Long): Modifier {
    val band = leagueColor()
    val line = MaterialTheme.colorScheme.outlineVariant
    val current = MaterialTheme.colorScheme.error
    return drawWithContent {
        val width = day.toPx()
        repeat(axis.columns) { i ->
            if (league && axis.first.plusDays(i.toLong()).dayOfMonth in LEAGUE_DAYS) drawRect(band, Offset(i * width, 0f), Size(width, size.height))
            drawLine(line, Offset(i * width, 0f), Offset(i * width, size.height))
        }
        drawContent()
        val x = axis.at(now) * width
        drawLine(current, Offset(x, MONTH_LINE.toPx()), Offset(x, size.height), 2.dp.toPx())
    }
}

@Composable
private fun leagueColor() = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)

/**
 * Giorni da disegnare: con centinaia di lavori comporre solo quelli in vista tiene fluido lo scorrimento.
 * TalkBack invece passa da un elemento all'altro senza scorrere, quindi gli servono tutti.
 */
@Composable
private fun visible(scroll: ScrollState, day: Dp): ClosedFloatingPointRange<Float> {
    val context = LocalContext.current
    val width = with(LocalDensity.current) { day.toPx() }
    val everything = remember { context.getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled }
    val window by remember(scroll, width) {
        derivedStateOf { (scroll.value / width).toInt() - 1f..((scroll.value + scroll.viewportSize) / width).toInt() + 2f }
    }
    return if (everything) 0f..Float.MAX_VALUE else window
}

@Composable
private fun Spans(track: Track, axis: Axis, day: Dp, row: Dp, scroll: ScrollState, window: ClosedFloatingPointRange<Float>, names: Names, onOpen: (Span) -> Unit) {
    val open by rememberUpdatedState(onOpen)
    // Il tocco vale per tutta la riga: un lavoro di pochi minuti sarebbe altrimenti impossibile da prendere.
    val touch = Modifier.pointerInput(track, axis, day) {
        detectTapGestures { track.near(it.x / day.toPx(), 24.dp / day, axis)?.let { s -> open(s) } }
    }
    Box(Modifier.fillMaxWidth().height(row).then(touch).semantics { isTraversalGroup = true }) {
        for (s in track.spans) {
            val from = axis.from(s)
            val to = axis.at(s.end)
            if (axis.shows(s) && to >= window.start && from <= window.endInclusive) key(s.id, s.level, s.start, s.end) {
                Bar(track, s, names, scroll, day * from, day * (to - from)) { open(s) }
            }
        }
    }
}

@Composable
private fun Bar(track: Track, span: Span, names: Names, scroll: ScrollState, x: Dp, width: Dp, onOpen: () -> Unit) {
    val running = span.job == null
    val tint = track.slot.tint()
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val corner = RoundedCornerShape(if (running) 0.dp else 8.dp, 8.dp, 8.dp, if (running) 0.dp else 8.dp)
    val name = target(names[span.id], span.level)
    val times = if (span.start == null) "in corso, fino a ${clock(span.end)}" else "da ${clock(span.start)} a ${clock(span.end)}"
    // Lo spazio a destra separa due lavori attaccati; i brevissimi restano comunque una tacca visibile.
    Row(
        Modifier.offset(x).fillMaxHeight().padding(vertical = 4.dp).width((width - 2.dp).coerceAtLeast(3.dp)).clip(corner)
            .background(if (running) tint else tint.copy(alpha = 0.28f))
            .semantics(mergeDescendants = true) {
                contentDescription = "${track.label}: ${names[span.id]}, livello ${span.level}, $times"
                role = Role.Button
                onClick("Mostra dettagli") { onOpen(); true }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (width < 32.dp) return@Row
        // Scorrendo, il nome resta in vista finché il suo lavoro occupa lo schermo.
        val follow = Modifier.offset { IntOffset((scroll.value - x.toPx()).coerceIn(0f, (width - 32.dp).toPx()).roundToInt(), 0) }
        Row(follow.padding(start = 4.dp).clearAndSetSemantics {}, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Picture(span.id, track.slot.icon, Color.Transparent, 26, span.level - 1)
            if (width >= 72.dp * scale) Text(
                name, color = if (running) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(league: Boolean) = FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    @Composable
    fun entry(color: Color, width: Dp, text: String) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(width, 14.dp).background(color))
        Soft(text)
    }
    entry(MaterialTheme.colorScheme.error, 2.dp, "Adesso")
    entry(Slot.BUILDER.tint(), 14.dp, "In corso")
    entry(Slot.BUILDER.tint().copy(alpha = 0.28f), 14.dp, "Previsto")
    if (league) entry(leagueColor(), 14.dp, "Lega tra clan")
}

@Composable
private fun Details(track: Track, span: Span, names: Names, onMove: (Span) -> Unit, onClose: () -> Unit) {
    val i = track.spans.indexOf(span)
    val job = span.job
    AlertDialog(
        onClose, confirmButton = { TextButton(onClose) { Text("Chiudi") } },
        // Più lavori brevi possono stare sotto lo stesso dito: da uno si raggiungono i vicini.
        dismissButton = {
            TextButton({ onMove(track.spans[i - 1]) }, enabled = i > 0) { Text("Precedente") }
            TextButton({ onMove(track.spans[i + 1]) }, enabled = i < track.spans.lastIndex) { Text("Successivo") }
        },
        icon = { Picture(span.id, track.slot.icon, track.slot.tint(), 64, span.level - 1) },
        title = { Text(names[span.id]) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                Line("Livello", "${span.level - 1} → ${span.level}")
                Line("Chi", track.label)
                Line("Inizio", span.start?.let(::clock) ?: "già in corso")
                Line("Fine", (if (job == null && span.helped) "circa " else "") + clock(span.end))
                if (job != null) Line("Durata", remaining(job.end - job.start))
                Line("Costo", job?.let(::price) ?: "già pagato")
                if (job != null && job.discount > 0) Line("Pass Oro", "−${job.discount}%")
                if (span.helped) Line("Aiutante", if (track.slot == Slot.LAB) "assistente" else "apprendista")
            }
        },
    )
}
