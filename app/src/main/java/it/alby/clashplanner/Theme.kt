package it.alby.clashplanner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.random.Random

/** Oro delle notti d'assedio: numeri e titoli del tema scuro. */
val Gold = Color(0xFFF5C362)
/** Inchiostro e ceralacca della pergamena: titoli e accenti del tema chiaro. */
private val Sepia = Color(0xFF5A2E0C)
private val Seal = Color(0xFF8E1F17)

// I ruoli che non si indicano prendono il viola predefinito di Material: vanno elencati tutti quelli usati dai componenti.
// Di sera blu notte stellato con l'oro, di giorno pergamena con inchiostro e ceralacca: le cornici restano le stesse.
private val DARK = darkColorScheme(
    primary = Gold, onPrimary = Color(0xFF3A2800), primaryContainer = Color(0xFF5A4312), onPrimaryContainer = Color(0xFFFFE3A8), inversePrimary = Color(0xFF7A5600),
    secondary = Color(0xFFC9C1B2), onSecondary = Color(0xFF2A2116), secondaryContainer = Color(0xFF2A3F78), onSecondaryContainer = Color(0xFFFFE3A8),
    tertiary = Color(0xFF93BDF5), onTertiary = Color(0xFF0B2748), tertiaryContainer = Color(0xFF203A5C), onTertiaryContainer = Color(0xFFD9E7FC),
    background = Color(0xFF0D1426), onBackground = Color(0xFFE9E2D0), surface = Color(0xFF0D1426), onSurface = Color(0xFFE9E2D0),
    surfaceVariant = Color(0xFF26324F), onSurfaceVariant = Color(0xFFA9B1C2), surfaceTint = Color(0xFF0D1426),
    inverseSurface = Color(0xFFE6E0D4), inverseOnSurface = Color(0xFF1A1F2B), surfaceDim = Color(0xFF0D1426), surfaceBright = Color(0xFF2E3A58),
    surfaceContainerLowest = Color(0xFF080C18), surfaceContainerLow = Color(0xFF161F36), surfaceContainer = Color(0xFF0A1020),
    surfaceContainerHigh = Color(0xFF1C2742), surfaceContainerHighest = Color(0xFF26324F),
    outline = Color(0xFF6F7A92), outlineVariant = Color(0xFF26324F), error = Color(0xFFFFB4AB),
)
private val LIGHT = lightColorScheme(
    primary = Seal, onPrimary = Color(0xFFFFF3DC), primaryContainer = Color(0xFFF2C7B4), onPrimaryContainer = Color(0xFF410A05), inversePrimary = Color(0xFFFFB4A8),
    secondary = Color(0xFF6E5638), onSecondary = Color.White, secondaryContainer = Color(0xFFE3CB98), onSecondaryContainer = Color(0xFF3F2306),
    tertiary = Color(0xFF1F5FA8), onTertiary = Color.White, tertiaryContainer = Color(0xFFD6E6FF), onTertiaryContainer = Color(0xFF0B2748),
    background = Color(0xFFEFE2C4), onBackground = Color(0xFF3B2A16), surface = Color(0xFFEFE2C4), onSurface = Color(0xFF3B2A16),
    surfaceVariant = Color(0xFFE3D2AE), onSurfaceVariant = Color(0xFF6E5638), surfaceTint = Color(0xFFEFE2C4),
    inverseSurface = Color(0xFF3B2A16), inverseOnSurface = Color(0xFFF7EEDA), surfaceDim = Color(0xFFE0CFAA), surfaceBright = Color(0xFFFBF4E2),
    surfaceContainerLowest = Color(0xFFFFF9EA), surfaceContainerLow = Color(0xFFF9F0DB), surfaceContainer = Color(0xFFE6D4AE),
    surfaceContainerHigh = Color(0xFFF3E7CC), surfaceContainerHighest = Color(0xFFE0CDA4),
    outline = Color(0xFF8A6E48), outlineVariant = Color(0xFFD6C097), error = Color(0xFFB3261E),
)

/** Titoli e numeri grandi in Lilita One, tondo e pieno come le scritte del gioco; i nomi in Alegreya, da manoscritto; il resto in Roboto, più leggibile. */
private val Display = FontFamily(Font(R.font.lilita_one))
@OptIn(ExperimentalTextApi::class)
private val Script = FontFamily(Font(R.font.alegreya, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))))

private fun isDark(scheme: ColorScheme) = scheme.background.red < 0.5f

/** Colore dei titoli e delle cornici: inchiostro di giorno, oro di sera. */
@Composable
fun ink(): Color = if (isDark(MaterialTheme.colorScheme)) Gold else Sepia

/** Colore dei numeri che contano e dei sigilli: ceralacca di giorno, oro di sera. */
@Composable
fun accent(): Color = if (isDark(MaterialTheme.colorScheme)) Gold else Seal

/**
 * Sfondo di tutte le pagine. Di giorno carta con una luce in alto e un'ombra calda in basso, di sera cielo con poche stelle
 * e un bagliore blu dove sorge la luna. Le stelle hanno posizioni fisse, così non saltano a ogni ridisegno.
 */
@Composable
fun Modifier.backdrop(): Modifier {
    val dark = isDark(MaterialTheme.colorScheme)
    val base = MaterialTheme.colorScheme.background
    return drawBehind {
        drawRect(base)
        if (dark) {
            drawRect(Brush.radialGradient(listOf(Color(0xFF2A3F78).copy(alpha = 0.7f), Color.Transparent), Offset(size.width / 2, -size.width * 0.1f), size.width * 0.9f))
            val r = Random(7)
            repeat(70) {
                drawCircle(Color.White.copy(alpha = 0.15f + r.nextFloat() * 0.35f), (0.6f + r.nextFloat() * 0.9f) * density, Offset(r.nextFloat() * size.width, r.nextFloat() * size.height))
            }
        } else {
            drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent), Offset(size.width * 0.2f, size.height * 0.08f), size.width * 0.8f))
            drawRect(Brush.radialGradient(listOf(Color(0xFF78501E).copy(alpha = 0.14f), Color.Transparent), Offset(size.width * 0.85f, size.height * 0.95f), size.width))
            val step = 5 * density
            var y = 0f
            while (y < size.height) { drawRect(Color(0xFF5A3C14).copy(alpha = 0.025f), Offset(0f, y), Size(size.width, 2 * density)); y += step }
        }
    }
}

/** Doppia riga d'inchiostro, come la cornice di una mappa: la seconda corre 4dp più dentro. */
private fun Modifier.doubleRule(color: Color) = drawBehind {
    val outer = 1.5f * density
    val gap = 4 * density
    drawRect(color, Offset(outer / 2, outer / 2), Size(size.width - outer, size.height - outer), style = Stroke(outer))
    drawRect(color, Offset(gap, gap), Size(size.width - 2 * gap, size.height - 2 * gap), style = Stroke(density))
}

/**
 * Riquadro principale della pagina. Di giorno un foglio più chiaro nella doppia cornice d'inchiostro, di sera un blu
 * più acceso con la cornice d'oro e un alone leggero. Il contenuto usa [heroText], [heroSoft] e [accent].
 */
@Composable
fun Modifier.hero(): Modifier {
    val dark = isDark(MaterialTheme.colorScheme)
    return fillMaxWidth()
        .then(if (dark) Modifier.shadow(16.dp, RectangleShape, ambientColor = Gold, spotColor = Gold.copy(alpha = 0.4f)) else Modifier)
        .background(if (dark) Brush.linearGradient(listOf(Color(0xFF2A3F78), Color(0xFF111A33))) else SolidColor(Color(0xFFFBF4E2).copy(alpha = 0.8f)))
        .doubleRule(if (dark) Gold.copy(alpha = 0.6f) else Sepia)
}

@Composable
fun heroText(): Color = if (isDark(MaterialTheme.colorScheme)) Color.White else MaterialTheme.colorScheme.onSurface

@Composable
fun heroSoft(): Color = if (isDark(MaterialTheme.colorScheme)) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant

/** Sigillo di ceralacca con un numero, da appoggiare sull'angolo di un riquadro o accanto a un passaggio. */
@Composable
fun SealMark(text: String, modifier: Modifier = Modifier) {
    val dark = isDark(MaterialTheme.colorScheme)
    val wax = if (dark) listOf(Color(0xFFFFE7A8), Color(0xFFE0A033)) else listOf(Color(0xFFD0483A), Seal)
    Box(
        modifier.size(36.dp).shadow(3.dp, CircleShape).background(Brush.radialGradient(wax, Offset(30f, 30f)), CircleShape)
            .border(2.dp, Color.Black.copy(alpha = 0.12f), CircleShape),
        Alignment.Center,
    ) { Text(text, color = if (dark) Color(0xFF3A2800) else Color(0xFFF6D7A8), style = MaterialTheme.typography.titleLarge) }
}

/** Quattro dimensioni e due pesi in tutta l'app; titoli e numeri grandi con [Display], nomi con [Script]. "tnum" dà alle cifre la stessa larghezza, così i tempi restano allineati; "lnum" toglie ad Alegreya le cifre da manoscritto, che scendono sotto la riga. */
private val TYPE = Typography().let {
    val strong = FontWeight.SemiBold
    it.copy(
        headlineMedium = TextStyle(fontFamily = Display, fontSize = 32.sp, lineHeight = 40.sp, fontFeatureSettings = "tnum"),
        titleLarge = TextStyle(fontFamily = Display, fontSize = 20.sp, lineHeight = 28.sp, fontFeatureSettings = "tnum"),
        titleMedium = TextStyle(fontFamily = Script, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "lnum, tnum"),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum"),
        bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = strong),
        labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = strong),
    )
}

@Composable
fun ClashTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(if (dark) DARK else LIGHT, typography = TYPE, content = content)

val Slot.icon
    get() = when (this) {
        Slot.BUILDER, Slot.BUILDER_BASE, Slot.OTHER -> R.drawable.ic_build
        Slot.LAB -> R.drawable.ic_lab
        Slot.PET -> R.drawable.ic_pet
        Slot.HELPER -> R.drawable.ic_person
    }

/** Un colore per chi lavora: si riconosce il tipo di miglioramento prima di leggere. */
@Composable
fun Slot.tint(): Color {
    val dark = isDark(MaterialTheme.colorScheme)
    return when (this) {
        Slot.BUILDER -> if (dark) Color(0xFFF2B15A) else Color(0xFF9A5B00)
        Slot.LAB -> if (dark) Color(0xFF93BDF5) else Color(0xFF2C5FA8)
        Slot.PET -> if (dark) Color(0xFF8FD694) else Color(0xFF2C7A36)
        Slot.HELPER -> if (dark) Color(0xFF7FD3D6) else Color(0xFF0E6F74)
        Slot.BUILDER_BASE, Slot.OTHER -> if (dark) Color(0xFFC9C3B8) else Color(0xFF655F54)
    }
}

/** Una colonna sul telefono chiuso, due sul pieghevole aperto. */
@Composable
fun Columns(content: LazyGridScope.() -> Unit) = LazyVerticalGrid(
    GridCells.Adaptive(320.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content,
)

fun LazyGridScope.wide(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

/** Titolo di sezione in inchiostro (oro di sera) sottolineato a tratti, come un capitolo scritto a mano. */
@Composable
fun Header(text: String, note: String = "") {
    val line = ink().copy(alpha = 0.6f)
    Row(
        Modifier.fillMaxWidth().padding(4.dp, 16.dp, 4.dp, 0.dp).drawBehind {
            drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * density, 3 * density)))
        }.padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f), ink(), style = MaterialTheme.typography.titleLarge)
        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private val CARD = RoundedCornerShape(4.dp)

/** Foglio con la riga a margine in ceralacca (oro di sera): separa le voci senza ombre né bordi pesanti. Di giorno lascia trasparire la carta, di sera copre le stelle che disturberebbero il testo. */
@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val rule = accent()
    Column(
        modifier.fillMaxWidth().clip(CARD).background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = if (isDark(MaterialTheme.colorScheme)) 1f else 0.85f))
            .drawBehind { drawRect(rule, size = Size(3 * density, size.height)) }
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(19.dp, 16.dp, 16.dp, 16.dp),
        Arrangement.spacedBy(8.dp), content = content,
    )
}

/** Sigillo tondo del colore di chi lavora, con il simbolo inciso: si riconosce il tipo di lavoro prima di leggere. */
@Composable
fun Badge(icon: Int, tint: Color) {
    val dark = isDark(MaterialTheme.colorScheme)
    Box(
        Modifier.size(44.dp).background(Brush.radialGradient(listOf(lerp(tint, Color.White, 0.25f), tint), Offset(36f, 36f)), CircleShape)
            .border(2.dp, Color.Black.copy(alpha = 0.15f), CircleShape),
        Alignment.Center,
    ) { Icon(painterResource(icon), null, Modifier.size(22.dp), if (dark) Color(0xFF0D1426) else Color(0xFFFFF3DC)) }
}

/** Riga comune a lavori, livelli e aiutanti: simbolo, nome, dettaglio e, a destra, il valore che conta. */
@Composable
fun Entry(icon: Int, tint: Color, title: String, detail: String = "", value: String = "", note: String = "", id: Int? = null, level: Int = 0, below: @Composable () -> Unit = {}) = Panel {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (id == null) Badge(icon, tint) else Picture(id, icon, tint, level = level)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.labelMedium, color = tint)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (value.isNotEmpty()) Text(value, style = MaterialTheme.typography.titleMedium, softWrap = false)
            below()
        }
    }
}
