package com.tradepulse.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tradepulse.app.analysis.formatPrice
import com.tradepulse.app.model.AssetType
import com.tradepulse.app.model.RiskPlan
import com.tradepulse.app.model.Settings
import com.tradepulse.app.model.Signal
import com.tradepulse.app.ui.theme.Bear
import com.tradepulse.app.ui.theme.Bull
import com.tradepulse.app.ui.theme.Neutral
import com.tradepulse.app.ui.theme.signalColor
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/** Scaffold that leaves system-bar insets to the TopAppBar and the outer navigation scaffold. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    subtitle: String? = null,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { snackbarHostState?.let { SnackbarHost(it) } },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(title, style = MaterialTheme.typography.titleLarge)
                        if (subtitle != null) {
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = navigationIcon,
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        content = content,
    )
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
            }
            content()
        }
    }
}

@Composable
fun SignalPill(signal: Signal, modifier: Modifier = Modifier, large: Boolean = false) {
    val color = signalColor(signal)
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.18f))
            .padding(horizontal = if (large) 16.dp else 10.dp, vertical = if (large) 8.dp else 4.dp),
    ) {
        Text(
            signal.label.uppercase(),
            color = color,
            fontWeight = FontWeight.Bold,
            fontSize = if (large) 18.sp else 12.sp,
            letterSpacing = 0.5.sp,
        )
    }
}

@Composable
fun AssetBadge(symbol: String, type: AssetType, size: Dp = 42.dp) {
    val color = if (type == AssetType.CRYPTO) Color(0xFFF7931A) else MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            symbol.take(if (symbol.length <= 4) symbol.length else 3),
            color = color,
            fontWeight = FontWeight.Bold,
            fontSize = if (symbol.length > 3) 11.sp else 13.sp,
        )
    }
}

/** Diverging bar: red to the left of centre for bearish, green to the right for bullish. */
@Composable
fun ScoreBar(score: Double, modifier: Modifier = Modifier, height: Dp = 8.dp) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val centre = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        val mid = size.width / 2
        val w = (abs(score).coerceAtMost(1.0) * mid).toFloat()
        val color = if (score >= 0) Bull else Bear
        if (w > 0f) {
            val left = if (score >= 0) mid else mid - w
            drawRoundRect(color, topLeft = Offset(left, 0f), size = Size(w, size.height), cornerRadius = r)
        }
        drawLine(centre, Offset(mid, 0f), Offset(mid, size.height), strokeWidth = 2f)
    }
}

@Composable
fun Sparkline(data: List<Double>, color: Color, modifier: Modifier = Modifier) {
    if (data.size < 2) {
        Spacer(modifier); return
    }
    Canvas(modifier) {
        val min = data.min()
        val max = data.max()
        val range = (max - min).takeIf { it > 0 } ?: 1.0
        val stepX = size.width / (data.size - 1)
        val path = Path()
        data.forEachIndexed { i, v ->
            val x = i * stepX
            val y = (size.height - ((v - min) / range * size.height)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** Line chart with gradient fill and an optional dashed reference line (e.g. stop loss / entry). */
@Composable
fun PriceChart(
    data: List<Double>,
    modifier: Modifier = Modifier,
    levels: List<Pair<Double, Color>> = emptyList(),
    overlay: List<Double> = emptyList(),
) {
    if (data.size < 2) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("No chart data", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val up = data.last() >= data.first()
    val lineColor = if (up) Bull else Bear
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val visibleLevels = remember(data, levels) {
        val lo = data.min(); val hi = data.max(); val pad = (hi - lo) * 0.6
        levels.filter { it.first in (lo - pad)..(hi + pad) }
    }
    val ov = if (overlay.size == data.size) overlay.filter { !it.isNaN() } else emptyList()
    val min = minOf(data.min(), visibleLevels.minOfOrNull { it.first } ?: Double.MAX_VALUE, ov.minOrNull() ?: Double.MAX_VALUE)
    val max = maxOf(data.max(), visibleLevels.maxOfOrNull { it.first } ?: -Double.MAX_VALUE, ov.maxOrNull() ?: -Double.MAX_VALUE)
    Column(modifier) {
        Text(formatPrice(max), style = MaterialTheme.typography.labelSmall, color = labelColor)
        Canvas(Modifier.fillMaxWidth().weight(1f).padding(vertical = 4.dp)) {
            val range = (max - min).takeIf { it > 0 } ?: 1.0
            val stepX = size.width / (data.size - 1)
            fun y(v: Double) = (size.height - ((v - min) / range * size.height)).toFloat()
            val line = Path()
            data.forEachIndexed { i, v -> if (i == 0) line.moveTo(0f, y(v)) else line.lineTo(i * stepX, y(v)) }
            val fill = Path().apply {
                addPath(line)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.35f), Color.Transparent)))
            drawPath(line, lineColor, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (overlay.size == data.size) {
                val ovPath = Path()
                overlay.forEachIndexed { i, v -> if (i == 0) ovPath.moveTo(0f, y(v)) else ovPath.lineTo(i * stepX, y(v)) }
                drawPath(ovPath, Neutral, style = Stroke(width = 1.5.dp.toPx()))
            }
            visibleLevels.forEach { (v, c) ->
                drawLine(
                    c, Offset(0f, y(v)), Offset(size.width, y(v)), strokeWidth = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f)),
                )
            }
            drawCircle(lineColor, radius = 4.dp.toPx(), center = Offset(size.width, y(data.last())))
        }
        Text(formatPrice(min), style = MaterialTheme.typography.labelSmall, color = labelColor)
    }
}

@Composable
fun ConfidenceRing(confidence: Int, color: Color, modifier: Modifier = Modifier, size: Dp = 96.dp) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = 10.dp.toPx()
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            val tl = Offset(stroke / 2, stroke / 2)
            drawArc(track, -90f, 360f, false, topLeft = tl, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(color, -90f, 360f * confidence / 100f, false, topLeft = tl, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$confidence%", fontWeight = FontWeight.Bold, fontSize = 22.sp)
            Text("confidence", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun LabelValue(label: String, value: String, valueColor: Color = Color.Unspecified, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.width(12.dp))
        Text(value, color = valueColor, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.End)
    }
}

@Composable
fun DisclaimerText(modifier: Modifier = Modifier) {
    Text(
        "TradePulse provides automated technical and sentiment analysis for educational purposes only. " +
            "It is not financial advice. Signals can be wrong, past performance does not predict future results, " +
            "and day trading can lose money quickly. Always use a stop loss and never risk money you cannot afford to lose.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

fun changeColor(pct: Double): Color = when {
    pct > 0.0 -> Bull
    pct < 0.0 -> Bear
    else -> Neutral
}

fun fmtChange(pct: Double): String = (if (pct >= 0) "+" else "") + String.format(Locale.US, "%.2f%%", pct)

fun fmtMoney(v: Double): String = String.format(Locale.US, "$%,.2f", v)

class SizedPosition(val units: Double, val value: Double, val maxLoss: Double)

/** Recomputes position size from the stored risk-per-unit using the user's current settings. */
fun sizePosition(plan: RiskPlan, settings: Settings, type: AssetType): SizedPosition {
    if (plan.riskPerUnit <= 0 || plan.entry <= 0) return SizedPosition(0.0, 0.0, 0.0)
    var units = min(settings.accountSize * settings.riskPct / 100.0 / plan.riskPerUnit, settings.accountSize / plan.entry)
    if (type == AssetType.STOCK) units = floor(units)
    return SizedPosition(units, units * plan.entry, units * plan.riskPerUnit)
}

fun fmtUnits(units: Double, type: AssetType): String =
    if (type == AssetType.STOCK) "${units.toLong()} shares"
    else String.format(Locale.US, "%.4f units", units)
