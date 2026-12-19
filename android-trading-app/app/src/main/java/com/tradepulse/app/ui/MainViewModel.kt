package com.tradepulse.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tradepulse.app.data.JournalStore
import com.tradepulse.app.data.Prefs
import com.tradepulse.app.data.ResultStore
import com.tradepulse.app.data.Scanner
import com.tradepulse.app.data.Yahoo
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.Settings
import com.tradepulse.app.work.LiveScannerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = Prefs(app)

    init {
        ResultStore.init(app)
        JournalStore.init(app)
    }

    val snapshot = ResultStore.snapshot
    val journal = JournalStore.entries
    val liveRunning = LiveScannerService.running

    private val _settings = MutableStateFlow(prefs.settings())
    val settings = _settings.asStateFlow()

    private val _pinned = MutableStateFlow(prefs.pinned())
    val pinned = _pinned.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private val _searchResults = MutableStateFlow<List<Asset>>(emptyList())
    val searchResults = _searchResults.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching = _searching.asStateFlow()

    /** Ticks every second so countdowns ("valid for 3:12") stay current. */
    private val _now = MutableStateFlow(System.currentTimeMillis())
    val now = _now.asStateFlow()

    var disclaimerAccepted by mutableStateOf(prefs.disclaimerAccepted)
        private set

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            while (isActive) {
                _now.value = System.currentTimeMillis(); delay(1000)
            }
        }
        // Auto-refresh while the app is open and the live scanner isn't doing it already.
        viewModelScope.launch {
            val age = System.currentTimeMillis() - snapshot.value.updatedAt
            if (snapshot.value.results.isEmpty() || age > 60_000) refresh()
            while (isActive) {
                delay(_settings.value.scanIntervalSec * 1000L)
                if (!liveRunning.value && !_refreshing.value) refresh(silent = true)
            }
        }
    }

    fun refresh(forceSnapshot: Boolean = false, silent: Boolean = false) {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            try {
                val s = Scanner.scan(getApplication(), forceSnapshot)
                if (!silent && s.results.isEmpty() && s.stats.errors.isNotEmpty()) _message.value = s.stats.errors.first()
            } catch (e: Exception) {
                if (!silent) _message.value = e.message ?: "Scan failed"
            } finally {
                _refreshing.value = false
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun acceptDisclaimer() {
        prefs.disclaimerAccepted = true
        disclaimerAccepted = true
    }

    fun setLiveScanner(on: Boolean) {
        updateSettings(_settings.value.copy(liveScanner = on))
        if (on) LiveScannerService.start(getApplication()) else LiveScannerService.stop(getApplication())
    }

    /** Called when the app comes to the foreground: restart the service if the user left it on. */
    fun ensureServiceState() {
        if (_settings.value.liveScanner && !liveRunning.value) {
            runCatching { LiveScannerService.start(getApplication()) }
        }
    }

    fun search(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _searchResults.value = emptyList(); _searching.value = false; return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            _searching.value = true
            _searchResults.value = withContext(Dispatchers.IO) {
                runCatching { Yahoo.search(query) }.getOrDefault(emptyList())
            }
            _searching.value = false
        }
    }

    fun pin(asset: Asset) {
        if (_pinned.value.any { it.symbol.equals(asset.symbol, ignoreCase = true) }) {
            _message.value = "${asset.symbol} is already pinned"; return
        }
        val list = _pinned.value + asset
        _pinned.value = list
        prefs.savePinned(list)
        _message.value = "Pinned ${asset.symbol}. It will be analysed in every scan."
        refresh()
    }

    fun unpin(symbol: String) {
        val list = _pinned.value.filterNot { it.symbol == symbol }
        _pinned.value = list
        prefs.savePinned(list)
    }

    fun updateSettings(s: Settings) {
        val old = _settings.value
        _settings.value = s
        prefs.saveSettings(s)
        val universeChanged = old.minPrice != s.minPrice || old.minDollarVolumeM != s.minDollarVolumeM ||
            old.maxStocks != s.maxStocks || old.includeEtfs != s.includeEtfs || old.includeCrypto != s.includeCrypto ||
            old.maxCrypto != s.maxCrypto || old.minConfidence != s.minConfidence
        if (universeChanged) refresh(forceSnapshot = old.includeEtfs != s.includeEtfs || old.includeCrypto != s.includeCrypto, silent = true)
    }

    fun clearJournal() = JournalStore.clear()
}
