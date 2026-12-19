package com.tradepulse.app.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.tradepulse.app.ui.screens.DetailScreen
import com.tradepulse.app.ui.screens.GuideScreen
import com.tradepulse.app.ui.screens.HomeScreen
import com.tradepulse.app.ui.screens.JournalScreen
import com.tradepulse.app.ui.screens.SettingsScreen
import com.tradepulse.app.ui.screens.WatchlistScreen
import com.tradepulse.app.ui.theme.TradePulseTheme
import com.tradepulse.app.work.Notifier

class MainActivity : ComponentActivity() {
    private val pendingSymbol = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) pendingSymbol.value = intent?.getStringExtra(Notifier.EXTRA_SYMBOL)
        setContent {
            TradePulseTheme {
                AppRoot(pendingSymbol.value, onConsumed = { pendingSymbol.value = null })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Notifier.EXTRA_SYMBOL)?.let { pendingSymbol.value = it }
    }
}

private class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Signals", Icons.AutoMirrored.Filled.ShowChart),
    Tab("journal", "Track record", Icons.AutoMirrored.Filled.List),
    Tab("watchlist", "Pinned", Icons.Filled.PushPin),
    Tab("settings", "Settings", Icons.Filled.Settings),
)

@Composable
private fun AppRoot(pendingSymbol: String?, onConsumed: () -> Unit, vm: MainViewModel = viewModel()) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val openDetail: (String) -> Unit = { symbol -> nav.navigate("detail/${Uri.encode(symbol)}") }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(vm.disclaimerAccepted) {
        if (vm.disclaimerAccepted && Build.VERSION.SDK_INT >= 33) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    LaunchedEffect(Unit) { vm.ensureServiceState() }
    LaunchedEffect(pendingSymbol) {
        if (pendingSymbol != null) {
            openDetail(pendingSymbol)
            onConsumed()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (tabs.any { it.route == route }) {
                NavigationBar {
                    tabs.forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route,
                            onClick = {
                                nav.navigate(t.route) {
                                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(t.icon, contentDescription = t.label) },
                            label = { Text(t.label) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(navController = nav, startDestination = "home", modifier = Modifier.padding(padding)) {
            composable("home") { HomeScreen(vm, onOpen = openDetail) }
            composable("journal") { JournalScreen(vm, onOpen = openDetail) }
            composable("watchlist") { WatchlistScreen(vm) }
            composable("settings") { SettingsScreen(vm, onOpenGuide = { nav.navigate("guide") }) }
            composable("guide") { GuideScreen(onBack = { nav.popBackStack() }) }
            composable(
                "detail/{symbol}",
                arguments = listOf(navArgument("symbol") { type = NavType.StringType }),
            ) { e ->
                DetailScreen(vm, e.arguments?.getString("symbol").orEmpty(), onBack = { nav.popBackStack() })
            }
        }
    }

    if (!vm.disclaimerAccepted) {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text("Before you start") },
            text = {
                Text(
                    "TradePulse scans every NYSE and Nasdaq stock (and crypto), and predicts whether the most active ones will " +
                        "rise or fall over the next 5 minutes, with a confidence score and a full explanation.\n\n" +
                        "Be realistic: 5-minute price moves are mostly random. The confidence shown is the model's measured hit " +
                        "rate, which is typically only a little above 50%. This is an analysis tool, not financial advice. " +
                        "Fees, spreads and slippage can turn a small edge into a loss, and day trading can cause substantial " +
                        "losses. Check the Track record before trading real money and always use a stop loss."
                )
            },
            confirmButton = { TextButton(onClick = vm::acceptDisclaimer) { Text("I understand") } },
        )
    }
}
