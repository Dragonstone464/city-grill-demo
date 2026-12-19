package com.tradepulse.app.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tradepulse.app.data.AnalysisService
import com.tradepulse.app.data.DEFAULT_WATCHLIST
import com.tradepulse.app.data.JournalStore
import com.tradepulse.app.data.MarketDataRepository
import com.tradepulse.app.data.Prefs
import com.tradepulse.app.data.ResultStore
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.Settings
import com.tradepulse.app.work.Scheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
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

    private val _settings = MutableStateFlow(prefs.settings())
    val settings = _settings.asStateFlow()

    private val _watchlist = MutableStateFlow(prefs.watchlist())
    val watchlist = _watchlist.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing = _refreshing.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message = _message.asStateFlow()

    private val _searchResults = MutableStateFlow<List<Asset>>(emptyList())
    val searchResults = _searchResults.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching = _searching.asStateFlow()

    var disclaimerAccepted by mutableStateOf(prefs.disclaimerAccepted)
        private set

    private var searchJob: Job? = null

    init {
        val age = System.currentTimeMillis() - snapshot.value.updatedAt
        if (snapshot.value.results.isEmpty() || age > 10 * 60 * 1000) refresh()
    }

    fun refresh() {
        if (_refreshing.value) return
        viewModelScope.launch {
            _refreshing.value = true
            try {
                val s = AnalysisService.refresh(getApplication())
                if (s.errors.isNotEmpty()) {
                    _message.value = "Couldn't update: ${s.errors.keys.joinToString(", ")}"
                }
            } catch (e: Exception) {
                _message.value = e.message ?: "Refresh failed"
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

    fun search(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _searchResults.value = emptyList(); _searching.value = false; return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            _searching.value = true
            _searchResults.value = withContext(Dispatchers.IO) {
                runCatching { MarketDataRepository.search(query) }.getOrDefault(emptyList())
            }
            _searching.value = false
        }
    }

    fun addAsset(asset: Asset) {
        if (_watchlist.value.any { it.symbol.equals(asset.symbol, ignoreCase = true) }) {
            _message.value = "${asset.symbol} is already on your watchlist"
            return
        }
        val list = _watchlist.value + asset
        _watchlist.value = list
        prefs.saveWatchlist(list)
        _message.value = "Added ${asset.symbol}. Analysing…"
        refresh()
    }

    fun removeAsset(symbol: String) {
        val list = _watchlist.value.filterNot { it.symbol == symbol }
        _watchlist.value = list
        prefs.saveWatchlist(list)
        ResultStore.removeSymbol(symbol)
    }

    fun restoreDefaults() {
        _watchlist.value = DEFAULT_WATCHLIST
        prefs.saveWatchlist(DEFAULT_WATCHLIST)
        refresh()
    }

    fun updateSettings(s: Settings) {
        val old = _settings.value
        _settings.value = s
        prefs.saveSettings(s)
        if (old.refreshMinutes != s.refreshMinutes) Scheduler.schedule(getApplication(), s.refreshMinutes, replace = true)
        // Position sizes are recomputed live in the UI; only a style change needs a new analysis.
        if (old.style != s.style) refresh()
    }

    fun clearJournal() = JournalStore.clear()
}
