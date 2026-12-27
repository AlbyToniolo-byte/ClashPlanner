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

/** Larghezza della zona edificabile in una miniatura, come frazione della sua larghezza. Misurata su classic e crystal caverns,
 *  dove la zona edificabile ha un colore suo: tutte le 74 miniature hanno la stessa inquadratura, 714×490. */
const val SCENERY_FIELD = 520.5f / 714f
/** Centro della zona edificabile nella miniatura, come frazione di larghezza e altezza: non coincide con il centro dell'immagine. */
const val SCENERY_X = 356.5f / 714f
const val SCENERY_Y = 236.7f / 490f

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
