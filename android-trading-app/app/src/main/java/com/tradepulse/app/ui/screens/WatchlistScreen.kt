package com.tradepulse.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tradepulse.app.model.Asset
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.ui.MainViewModel
import com.tradepulse.app.ui.components.AssetBadge
import com.tradepulse.app.ui.components.ScreenScaffold
import com.tradepulse.app.ui.components.SectionCard
import com.tradepulse.app.ui.components.SignalPill
import com.tradepulse.app.ui.theme.Bear

@Composable
fun WatchlistScreen(vm: MainViewModel) {
    val watchlist by vm.pinned.collectAsStateWithLifecycle()
    val results by vm.searchResults.collectAsStateWithLifecycle()
    val searching by vm.searching.collectAsStateWithLifecycle()
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val signals = snap.results.associate { it.asset.symbol to it.signal }

    ScreenScaffold(title = "Pinned", subtitle = "Always analysed, on top of the market scan") { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; vm.search(it) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searching) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        else if (query.isNotEmpty()) IconButton(onClick = { query = ""; vm.search("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear")
                        }
                    },
                    placeholder = { Text("Search any US stock, ETF or crypto") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
            if (query.isNotBlank()) {
                if (results.isEmpty() && !searching) {
                    item { Text("No matches yet…", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp)) }
                }
                items(results, key = { "search-" + it.symbol }) { a ->
                    AssetRow(a, trailing = {
                        val added = watchlist.any { it.symbol == a.symbol }
                        if (added) Text("Pinned", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else IconButton(onClick = { vm.pin(a); query = ""; vm.search("") }) {
                            Icon(Icons.Filled.Add, contentDescription = "Pin ${a.symbol}")
                        }
                    })
                }
            } else {
                listOf(AssetType.STOCK to "Stocks & ETFs", AssetType.CRYPTO to "Crypto").forEach { (type, title) ->
                    val group = watchlist.filter { it.type == type }
                    item {
                        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    }
                    if (group.isEmpty()) item {
                        Text("None pinned.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(group, key = { it.symbol }) { a ->
                        AssetRow(a, trailing = {
                            signals[a.symbol]?.let { SignalPill(it) }
                            IconButton(onClick = { vm.unpin(a.symbol) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Unpin ${a.symbol}", tint = Bear.copy(alpha = 0.8f))
                            }
                        })
                    }
                }
                item {
                    Text(
                        "You don't need to pin anything: every scan already checks all NYSE and Nasdaq stocks and analyses " +
                            "the ones with unusual volume and movement. Pin symbols you always want to follow.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AssetRow(a: Asset, trailing: @Composable () -> Unit) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AssetBadge(a.displaySymbol, a.type, size = 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.symbol, style = MaterialTheme.typography.titleSmall)
                Text(
                    a.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            trailing()
        }
    }
}
