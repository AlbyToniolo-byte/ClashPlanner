package it.alby.clashplanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Dove cade la zona edificabile in una miniatura: centro in frazioni di larghezza e altezza, larghezza del rombo in frazione
 * della larghezza, inclinazione come altezza su larghezza del rombo. Le miniature non hanno tutte la stessa inquadratura né la
 * stessa inclinazione: la scacchiera di chess, per esempio, è più grande di un 8% rispetto a classic.
 */
data class Fit(val x: Float, val y: Float, val field: Float, val tilt: Float) {
    override fun toString() = "$x,$y,$field,$tilt"
}

/** Misurata su classic e crystal caverns, dove la zona edificabile ha un colore suo, confrontandola con schermate del gioco. */
val DEFAULT_FIT = Fit(356.5f / 714f, 236.7f / 490f, 520.5f / 714f, 0.75f)

/** Scenari misurati a parte, su miniature di 714×490. Chess: le 8 caselle chiare della diagonale sono larghe 70 px e alte 52. */
private val FITS = mapOf(
    "chess_scenery" to Fit(355f / 714f, 243f / 490f, 562f / 714f, 0.74f),
)

fun fitOf(text: String?): Fit? = text?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 4 }?.let { Fit(it[0], it[1], it[2], it[3]) }

private const val MAX_BYTES = 2_000_000

/** Gli scenari del gioco come sfondo dell'editor. Le miniature restano fuori dall'APK: si scarica solo quella che si guarda e si tiene. */
class Sceneries(private val context: Context) {
    private val sha: String
    val names: List<String>
    private val dir = File(context.filesDir, "sceneries")
    private val prefs = context.getSharedPreferences("base_editor", Context.MODE_PRIVATE)

    init {
        val o = JSONObject(context.assets.open("sceneries.json").bufferedReader().use { it.readText() })
        sha = o.getString("sha")
        names = o.getJSONArray("names").let { a -> List(a.length()) { a.getString(it) } }
    }

    /** Lo scenario scelto, uguale per tutte le basi come nel gioco; null per lo sfondo semplice. */
    var chosen: String?
        get() = prefs.getString("scenery", null)?.takeIf { it in names }
        set(value) { prefs.edit().putString("scenery", value).apply() }

    /** Allineamento dello scenario: quello corretto a mano se c'è, altrimenti quello misurato. */
    fun fit(name: String): Fit = fitOf(prefs.getString("fit_$name", null)) ?: FITS[name] ?: DEFAULT_FIT

    /** Salva l'allineamento a mano; quello misurato lo cancella, così torna a seguire le correzioni dell'app. */
    fun saveFit(name: String, fit: Fit) = prefs.edit().apply { if (fit == (FITS[name] ?: DEFAULT_FIT)) remove("fit_$name") else putString("fit_$name", "$fit") }.apply()

    fun measured(name: String): Fit = FITS[name] ?: DEFAULT_FIT

    /** Null se non si scarica, per esempio senza rete. */
    suspend fun load(name: String): Bitmap? = withContext(Dispatchers.IO) {
        val file = File(dir, "$name.webp")
        if (!file.exists()) runCatching {
            dir.mkdirs()
            val connection = URL("https://raw.githubusercontent.com/ClashKingInc/ClashKingAssets/$sha/assets/sceneries/${Uri.encode(name)}/thumbnail.webp").openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            try {
                val bytes = connection.inputStream.use { it.readNBytes(MAX_BYTES + 1) }
                require(connection.responseCode == 200 && bytes.size <= MAX_BYTES)
                // Prima un file a parte: un download interrotto non deve sembrare un'immagine già pronta.
                val part = File(dir, "$name.part")
                part.writeBytes(bytes)
                part.renameTo(file)
            } finally {
                connection.disconnect()
            }
        }
        if (file.exists()) BitmapFactory.decodeFile(file.path) ?: null.also { file.delete() } else null
    }
}

/** «epic_jungle_scenery» diventa «Epic jungle». */
fun sceneryLabel(name: String) = name.removeSuffix("_scenery").replace('_', ' ').replaceFirstChar { it.uppercase() }
