package it.alby.clashplanner

import android.content.ClipboardManager
import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

enum class ImportResult(val message: String) {
    IMPORTED("Villaggio importato"),
    OLD("Questa esportazione è già stata importata o è più vecchia"),
    UNREADABLE("Appunti vuoti, oppure Android non permette di leggerli: prova dall'app"),
    IMAGE("Negli appunti c'è un'immagine, forse uno screenshot: copia di nuovo l'esportazione dal gioco"),
    INCOMPLETE("L'esportazione negli appunti è incompleta: copiala di nuovo dal gioco"),
    NOT_AN_EXPORT("Negli appunti c'è un altro testo: copia di nuovo l'esportazione dal gioco")
}

class Store(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "village.json"))
    private val prefs = context.getSharedPreferences("state", Context.MODE_PRIVATE)

    fun load(): Village? = runCatching { parseVillage(file.readFully().decodeToString()) }.getOrNull()
        ?.let { it.withLevels(OnlineStore(context).levels(it.tag)) }

    var notifiedUntil: Long
        get() = prefs.getLong("notifiedUntil", 0)
        set(v) = prefs.edit().putLong("notifiedUntil", v).apply()

    /** Ultimo link esercito letto, per ritrovarlo alla riapertura. */
    var army: String
        get() = prefs.getString("army", null).orEmpty()
        set(v) = prefs.edit().putString("army", v).apply()

    var armies: List<SavedArmy>
        get() = savedArmies(prefs.getString("armies", null) ?: "[]")
        set(v) = prefs.edit().putString("armies", v.toJson()).apply()

    /** Funziona solo con una nostra finestra in primo piano: Android nega gli appunti alle app in background. */
    fun importClipboard(): ImportResult {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clip = clipboard.primaryClip?.takeIf { it.itemCount > 0 } ?: return ImportResult.UNREADABLE
        prefs.edit().putLong("clip", clip.description.timestamp).apply()
        if (clip.description.hasMimeType("image/*")) return ImportResult.IMAGE
        return import(clip.getItemAt(0).coerceToText(context).toString())
    }

    /** Guarda solo la data della copia: leggere il contenuto a ogni apertura mostrerebbe ogni volta l'avviso di sistema. */
    fun hasNewClip() = clipTime().let { it != null && it != prefs.getLong("clip", 0) }

    /** Quando è stata fatta l'ultima copia, in millisecondi; null se Android non lo lascia vedere. */
    fun clipTime(): Long? = context.getSystemService(ClipboardManager::class.java).primaryClipDescription?.timestamp

    private fun import(text: String): ImportResult {
        val new = parseVillage(text) ?: return if ("\"timestamp\"" in text && "#" in text) ImportResult.INCOMPLETE else ImportResult.NOT_AN_EXPORT
        val old = load()
        if (old != null && old.tag == new.tag && new.exportedAt <= old.exportedAt) return ImportResult.OLD
        val out = file.startWrite()
        try {
            out.write(text.toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
        notifiedUntil = now() // ciò che è già scaduto quando importi lo vedi nell'app, non serve un avviso
        DiaryStore.record(context)
        Alarms.schedule(context)
        Widget.update(context)
        return ImportResult.IMPORTED
    }
}

fun now() = System.currentTimeMillis() / 1000

/** Nomi dal database della community. Gli ID sconosciuti restano visibili invece di sparire. */
class Names(context: Context) {
    private val json = JSONObject(context.assets.open("names.json").bufferedReader().use { it.readText() })
    operator fun get(id: Int): String = json.optString(id.toString()).ifEmpty { "Sconosciuto #$id" }
}
