package com.tradepulse.app.data

import android.content.Context
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.JournalEntry
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.model.SignalResult
import com.tradepulse.app.model.Snapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    allowSpecialFloatingPointValues = true
}

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("tradepulse", Context.MODE_PRIVATE)

    fun settings(): Settings = sp.getString("settings_v2", null)
        ?.let { runCatching { AppJson.decodeFromString<Settings>(it) }.getOrNull() } ?: Settings()

    fun saveSettings(s: Settings) = sp.edit().putString("settings_v2", AppJson.encodeToString(s)).apply()

    /** Symbols that are always analysed, in addition to the stocks the market scan finds. */
    fun pinned(): List<Asset> = sp.getString("pinned_v2", null)
        ?.let { runCatching { AppJson.decodeFromString<List<Asset>>(it) }.getOrNull() } ?: emptyList()

    fun savePinned(list: List<Asset>) = sp.edit().putString("pinned_v2", AppJson.encodeToString(list)).apply()

    var disclaimerAccepted: Boolean
        get() = sp.getBoolean("disclaimer_v2", false)
        set(v) = sp.edit().putBoolean("disclaimer_v2", v).apply()
}

private fun File.writeAtomically(text: String) {
    val tmp = File(parentFile, "$name.tmp")
    tmp.writeText(text)
    if (!tmp.renameTo(this)) {
        writeText(text); tmp.delete()
    }
}

/** Latest analysis results, persisted so the app opens instantly and the worker can diff. */
object ResultStore {
    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()
    private var file: File? = null

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "snapshot_v2.json")
        file = f
        if (f.exists()) runCatching { _snapshot.value = AppJson.decodeFromString<Snapshot>(f.readText()) }
    }

    @Synchronized
    fun save(s: Snapshot) {
        _snapshot.value = s
        runCatching { file?.writeAtomically(AppJson.encodeToString(s)) }
    }

    fun removeSymbol(symbol: String) {
        val s = _snapshot.value
        save(s.copy(results = s.results.filterNot { it.asset.symbol == symbol }))
    }
}

/** Paper-trading journal that tracks how every Buy/Sell signal actually performed. */
object JournalStore {
    private val _entries = MutableStateFlow<List<JournalEntry>>(emptyList())
    val entries: StateFlow<List<JournalEntry>> = _entries.asStateFlow()
    private var file: File? = null
    private const val MAX = 2000

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.applicationContext.filesDir, "journal_v2.json")
        file = f
        if (f.exists()) runCatching { _entries.value = AppJson.decodeFromString<List<JournalEntry>>(f.readText()) }
    }

    @Synchronized
    private fun save(list: List<JournalEntry>) {
        _entries.value = list
        runCatching { file?.writeAtomically(AppJson.encodeToString(list)) }
    }

    fun clear() = save(emptyList())

    /**
     * Resolves paper trades whose 5 minutes are over (using the 1-minute bar that closes at that time)
     * and opens new ones for fresh actionable signals.
     */
    @Synchronized
    fun update(results: List<SignalResult>, minConfidence: Int, nowMs: Long) {
        val list = _entries.value.toMutableList()
        for ((idx, e) in list.withIndex()) {
            if (!e.isOpen || nowMs < e.resolveAt) continue
            val bars = BarCache.get(e.symbol)
            val bar = bars.firstOrNull { (it.time + 60) * 1000 >= e.resolveAt && it.time * 1000 < e.resolveAt + 120_000 }
            val stale = nowMs > e.resolveAt + 30 * 60_000
            if (bar != null && (bar.time + 60) * 1000 <= nowMs) {
                list[idx] = e.copy(exitPrice = bar.close, exitTime = (bar.time + 60) * 1000)
            } else if (stale) {
                val price = results.firstOrNull { it.asset.symbol == e.symbol }?.price ?: e.entryPrice
                list[idx] = e.copy(exitPrice = price, exitTime = nowMs)
            }
        }
        for (r in results) {
            if (!r.actionable || r.signal == Signal.HOLD || r.confidence < minConfidence) continue
            if (list.any { it.symbol == r.asset.symbol && it.isOpen }) continue
            val entryTime = (r.barTime + 60) * 1000
            if (list.any { it.symbol == r.asset.symbol && it.entryTime == entryTime }) continue
            list.add(
                0,
                JournalEntry(
                    id = UUID.randomUUID().toString(),
                    symbol = r.asset.symbol,
                    name = r.asset.name,
                    type = r.asset.type,
                    signal = r.signal,
                    confidence = r.confidence,
                    entryPrice = r.price,
                    entryTime = entryTime,
                    resolveAt = entryTime + 5 * 60_000,
                    expectedMovePct = r.expectedMovePct,
                )
            )
        }
        save(list.take(MAX))
    }
}
