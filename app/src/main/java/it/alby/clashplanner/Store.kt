package it.alby.clashplanner

import android.content.ClipboardManager
import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File

enum class ImportResult(val message: String) {
    IMPORTED("Villaggio importato"),
    OLD("Questa esportazione è già stata importata o è più vecchia"),
    NOT_AN_EXPORT("Negli appunti non c'è un'esportazione di Clash of Clans")
}

class Store(private val context: Context) {
    private val file = AtomicFile(File(context.filesDir, "village.json"))
    private val prefs = context.getSharedPreferences("state", Context.MODE_PRIVATE)

    fun load(): Village? = runCatching { parseVillage(file.readFully().decodeToString()) }.getOrNull()

    var notifiedUntil: Long
        get() = prefs.getLong("notifiedUntil", 0)
        set(v) = prefs.edit().putLong("notifiedUntil", v).apply()

    /** Funziona solo con una nostra finestra in primo piano: Android nega gli appunti alle app in background. */
    fun importClipboard(): ImportResult {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val text = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
        clipboard.primaryClipDescription?.let { prefs.edit().putLong("clip", it.timestamp).apply() }
        return import(text)
    }

    /** Guarda solo la data della copia: leggere il contenuto a ogni apertura mostrerebbe ogni volta l'avviso di sistema. */
    fun hasNewClip(): Boolean {
        val stamp = context.getSystemService(ClipboardManager::class.java).primaryClipDescription?.timestamp ?: return false
        return stamp != prefs.getLong("clip", 0)
    }

    private fun import(text: String): ImportResult {
        val new = parseVillage(text) ?: return ImportResult.NOT_AN_EXPORT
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
        Alarms.schedule(context)
        return ImportResult.IMPORTED
    }
}

fun now() = System.currentTimeMillis() / 1000

/** Nomi dal database della community. Gli ID sconosciuti restano visibili invece di sparire. */
class Names(context: Context) {
    private val json = JSONObject(context.assets.open("names.json").bufferedReader().use { it.readText() })
    operator fun get(id: Int): String = json.optString(id.toString()).ifEmpty { "Sconosciuto #$id" }
}
