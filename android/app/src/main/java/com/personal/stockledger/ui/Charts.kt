package com.personal.stockledger.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.engine.HistoryAnalysis
import com.personal.stockledger.engine.StockSummary
import com.personal.stockledger.model.PnlHistoryPoint
import com.personal.stockledger.model.PriceHistoryCache
import com.personal.stockledger.ui.theme.GoldAccent
import com.personal.stockledger.ui.theme.LocalFinanceColors
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun HistoryTrendCard(
    summary: StockSummary,
    historyCache: PriceHistoryCache?,
    rangeMode: String,
    showMA20: Boolean,
    showMA50: Boolean,
    customStart: String,
    customEnd: String,
    onRangeChange: (String) -> Unit,
    onToggleMA20: (Boolean) -> Unit,
    onToggleMA50: (Boolean) -> Unit,
    onCustomStartChange: (String) -> Unit,
    onCustomEndChange: (String) -> Unit
) {
    val finColors = LocalFinanceColors.current
    val analysis = remember(historyCache, rangeMode, customStart, customEnd, summary.livePrice) {
        if (historyCache != null && historyCache.points.size >= 2) {
            FinancialEngine.analyzeHistoryRange(
                allPoints = historyCache.points,
                rangeMode = rangeMode,
                customStart = customStart,
                customEnd = customEnd,
                currentPrice = summary.livePrice
            )
        } else null
    }

    var selectedIdx by remember(analysis) { mutableStateOf<Int?>(null) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                "歷史均價趨勢與高低位分析（${summary.stockCode}）",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp
            )
            Text(
                text = if (historyCache != null) "快取更新：${historyCache.updatedAt} · 可拖曳圖表檢視每日收市價" else "按「刷新即時股價」自動載入最近 2 年日線",
                fontSize = 11.5.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Range Selector + MA Toggles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("6M" to "6M", "1Y" to "1Y", "2Y" to "2Y", "CUSTOM" to "自訂").forEach { (k, label) ->
                    FilterChip(
                        selected = rangeMode == k,
                        onClick = { onRangeChange(k) },
                        label = { Text(label, fontSize = 12.sp) }
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = showMA20, onClick = { onToggleMA20(!showMA20) }, label = { Text("MA20", fontSize = 11.5.sp) })
                FilterChip(selected = showMA50, onClick = { onToggleMA50(!showMA50) }, label = { Text("MA50", fontSize = 11.5.sp) })
            }

            if (rangeMode == "CUSTOM") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customStart,
                        onValueChange = onCustomStartChange,
                        label = { Text("開始 YYYY-MM-DD") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = customEnd,
                        onValueChange = onCustomEndChange,
                        label = { Text("結束 YYYY-MM-DD") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (analysis == null) {
                Text("暫無歷史日線資料，請先點擊上方「刷新即時股價」。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                // High / Low / Average KPIs
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MiniStatTile(
                        modifier = Modifier.weight(1f),
                        label = "區間最高位",
                        value = String.format(Locale.US, "HK$%.2f", analysis.high),
                        sub = analysis.highDate
                    )
                    MiniStatTile(
                        modifier = Modifier.weight(1f),
                        label = "區間最低位",
                        value = String.format(Locale.US, "HK$%.2f", analysis.low),
                        sub = analysis.lowDate
                    )
                    MiniStatTile(
                        modifier = Modifier.weight(1f),
                        label = "區間均價",
                        value = String.format(Locale.US, "HK$%.2f", analysis.avgPrice),
                        sub = fmtPct(if (analysis.avgPrice > 0) ((analysis.refPrice - analysis.avgPrice) / analysis.avgPrice) * 100.0 else 0.0)
                    )
                }

                // Percentile Progress Bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val rangeLabel = when (rangeMode) {
                        "6M" -> "近 6 個月"
                        "2Y" -> "近 2 年"
                        "CUSTOM" -> "自訂區間"
                        else -> "近 1 年"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "現價處於${rangeLabel}區間 ${analysis.percentile}% 位置",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.5.sp,
                            style = TabularStyle
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(finColors.goldContainer)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(analysis.zoneLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = finColors.gold)
                        }
                    }

                    BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(18.dp), contentAlignment = Alignment.CenterStart) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(Color(0xFF0D9468), Color(0xFFF5B700), Color(0xFFDC2626))
                                    )
                                )
                        )
                        val offsetX = (maxWidth - 16.dp) * (analysis.percentile / 100f)
                        Box(
                            modifier = Modifier
                                .offset(x = offsetX)
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(Color.White)
                                .border(3.dp, Color(0xFF071B33), CircleShape)
                        )
                    }
                }

                // Selected Point Inspection Chip
                val inspected = selectedIdx?.let { analysis.points.getOrNull(it) }
                if (inspected != null) {
                    val vsHigh = if (analysis.high > 0) ((inspected.close - analysis.high) / analysis.high) * 100.0 else 0.0
                    val vsLow = if (analysis.low > 0) ((inspected.close - analysis.low) / analysis.low) * 100.0 else 0.0
                    Text(
                        "📌 ${inspected.date} · 收市 HK$${String.format(Locale.US, "%.2f", inspected.close)} · 距高位 ${fmtPct(vsHigh)} · 距低位 ${fmtPct(vsLow)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        style = TabularStyle
                    )
                }

                // Interactive Line Chart Canvas
                InteractivePriceCanvas(
                    analysis = analysis,
                    avgBuyPrice = if (summary.currentShares > 0) summary.avgBuyPrice else 0.0,
                    breakEvenPrice = if (summary.currentShares > 0) summary.breakEvenPrice else 0.0,
                    showMA20 = showMA20,
                    showMA50 = showMA50,
                    selectedIdx = selectedIdx,
                    onSelectIdx = { selectedIdx = it }
                )

                Text(
                    "圖例：藍=收市價 · 紫=區間均價 · 橙=MA20 · 青=MA50 · 綠虛線=均買價 · 金虛線=平手價",
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun MiniStatTile(modifier: Modifier, label: String, value: String, sub: String) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(10.dp)
    ) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, style = TabularStyle)
        Text(sub, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, style = TabularStyle)
    }
}

@Composable
private fun InteractivePriceCanvas(
    analysis: HistoryAnalysis,
    avgBuyPrice: Double,
    breakEvenPrice: Double,
    showMA20: Boolean,
    showMA50: Boolean,
    selectedIdx: Int?,
    onSelectIdx: (Int?) -> Unit
) {
    val pts = analysis.points
    val surfaceVar = MaterialTheme.colorScheme.surfaceVariant
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(surfaceVar)
            .pointerInput(pts) {
                detectTapGestures { offset ->
                    val ratio = (offset.x / max(1f, size.width.toFloat())).coerceIn(0f, 1f)
                    onSelectIdx((ratio * (pts.size - 1)).roundToInt())
                }
            }
            .pointerInput(pts) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, _ ->
                        val ratio = (change.position.x / max(1f, size.width.toFloat())).coerceIn(0f, 1f)
                        onSelectIdx((ratio * (pts.size - 1)).roundToInt())
                    }
                )
            }
            .padding(12.dp)
    ) {
        if (pts.size < 2) return@Canvas
        val vals = mutableListOf<Double>()
        pts.forEach { vals.add(it.close) }
        if (avgBuyPrice > 0) vals.add(avgBuyPrice)
        if (breakEvenPrice > 0) vals.add(breakEvenPrice)
        val minV = (vals.minOrNull() ?: 0.0) * 0.985
        val maxV = (vals.maxOrNull() ?: 1.0) * 1.015
        val spanV = max(0.01, maxV - minV)

        fun xOf(i: Int) = (i.toFloat() / max(1, pts.size - 1)) * size.width
        fun yOf(v: Double) = (((maxV - v) / spanV) * size.height).toFloat()

        // Grid lines
        for (i in 0..3) {
            val y = size.height * i / 3f
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }

        // Area fill
        val areaPath = Path().apply {
            moveTo(xOf(0), yOf(pts[0].close))
            for (i in 1 until pts.size) lineTo(xOf(i), yOf(pts[i].close))
            lineTo(xOf(pts.size - 1), size.height)
            lineTo(xOf(0), size.height)
            close()
        }
        drawPath(
            areaPath,
            brush = Brush.verticalGradient(listOf(Color(0x443B82F6), Color(0x023B82F6)))
        )

        // Close line
        val linePath = Path().apply {
            moveTo(xOf(0), yOf(pts[0].close))
            for (i in 1 until pts.size) lineTo(xOf(i), yOf(pts[i].close))
        }
        drawPath(linePath, color = Color(0xFF3B82F6), style = Stroke(width = 4.5f))

        // MA20 & MA50
        fun drawMa(selector: (Int) -> Double?, col: Color) {
            val p = Path()
            var started = false
            for (i in pts.indices) {
                val v = selector(i) ?: continue
                if (!started) { p.moveTo(xOf(i), yOf(v)); started = true } else p.lineTo(xOf(i), yOf(v))
            }
            if (started) drawPath(p, color = col, style = Stroke(width = 3f))
        }
        if (showMA20) drawMa({ pts[it].ma20 }, Color(0xFFF59E0B))
        if (showMA50) drawMa({ pts[it].ma50 }, Color(0xFF06B6D4))

        // Range Average Line (solid purple)
        val avgY = yOf(analysis.avgPrice)
        drawLine(Color(0xFFA855F7), Offset(0f, avgY), Offset(size.width, avgY), strokeWidth = 3f)

        val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
        // Average Buy Cost Line (dashed green)
        if (avgBuyPrice > 0) {
            val y = yOf(avgBuyPrice)
            drawLine(Color(0xFF22C58B), Offset(0f, y), Offset(size.width, y), strokeWidth = 3f, pathEffect = dash)
        }
        // Dynamic Break-Even Line (dashed gold)
        if (breakEvenPrice > 0) {
            val y = yOf(breakEvenPrice)
            drawLine(GoldAccent, Offset(0f, y), Offset(size.width, y), strokeWidth = 3.5f, pathEffect = dash)
        }

        // Selected crosshair
        selectedIdx?.let { idx ->
            pts.getOrNull(idx)?.let { pt ->
                val cx = xOf(idx)
                val cy = yOf(pt.close)
                drawLine(Color.Gray.copy(alpha = 0.6f), Offset(cx, 0f), Offset(cx, size.height), strokeWidth = 2f)
                drawCircle(GoldAccent, radius = 9f, center = Offset(cx, cy))
            }
        }
    }
}

@Composable
fun DailyPnlChartCard(
    stockCode: String,
    pnlHistory: List<PnlHistoryPoint>
) {
    val finColors = LocalFinanceColors.current
    val pts = remember(stockCode, pnlHistory) {
        pnlHistory.filter { FinancialEngine.normalizeStockCode(it.stockCode) == stockCode }.sortedBy { it.date }
    }
    val surfaceVar = MaterialTheme.colorScheme.surfaceVariant

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("每日扣費後淨盈虧走勢圖", fontWeight = FontWeight.ExtraBold, fontSize = 15.5.sp)
                if (pts.isNotEmpty()) {
                    val last = pts.last().netPnL
                    Text(
                        fmtHKD(last, true),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 13.5.sp,
                        color = if (last >= 0) finColors.gain else finColors.loss,
                        style = TabularStyle
                    )
                }
            }
            if (pts.size < 2) {
                Text("每次刷新即時報價將自動記錄當日淨賺蝕，累積 2 個點後繪製折線圖。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val strokeCol = if (pts.last().netPnL >= 0) finColors.gain else finColors.loss
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(surfaceVar)
                        .padding(12.dp)
                ) {
                    val vals = pts.map { it.netPnL }
                    val minV = minOf(0.0, vals.minOrNull() ?: 0.0) - 100.0
                    val maxV = maxOf(0.0, vals.maxOrNull() ?: 0.0) + 100.0
                    val span = max(1.0, maxV - minV)

                    fun xOf(i: Int) = (i.toFloat() / max(1, pts.size - 1)) * size.width
                    fun yOf(v: Double) = (((maxV - v) / span) * size.height).toFloat()

                    val y0 = yOf(0.0)
                    drawLine(
                        Color.Gray.copy(alpha = 0.45f),
                        Offset(0f, y0),
                        Offset(size.width, y0),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                    )

                    val path = Path().apply {
                        moveTo(xOf(0), yOf(pts[0].netPnL))
                        for (i in 1 until pts.size) lineTo(xOf(i), yOf(pts[i].netPnL))
                    }
                    drawPath(path, color = strokeCol, style = Stroke(width = 4.5f))
                    pts.forEachIndexed { i, p ->
                        drawCircle(strokeCol, radius = 6f, center = Offset(xOf(i), yOf(p.netPnL)))
                    }
                }
            }
        }
    }
}
