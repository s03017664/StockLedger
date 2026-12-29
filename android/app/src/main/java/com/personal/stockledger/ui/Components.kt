package com.personal.stockledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.filled.Refresh
import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.engine.StockSummary
import com.personal.stockledger.model.DividendRecord
import com.personal.stockledger.model.LiveQuoteInfo
import com.personal.stockledger.model.TradeRecord
import com.personal.stockledger.ui.theme.GoldAccent
import com.personal.stockledger.ui.theme.GoldBright
import com.personal.stockledger.ui.theme.LocalFinanceColors
import com.personal.stockledger.ui.theme.OceanBrand
import com.personal.stockledger.ui.theme.OceanDark
import com.personal.stockledger.ui.theme.OceanLight
import java.util.Locale
import kotlin.math.abs

fun fmtHKD(value: Double, showSign: Boolean = false): String {
    val absStr = String.format(Locale.US, "%,.2f", abs(value))
    return when {
        showSign && value > 0 -> "+HK$$absStr"
        value < 0 -> "-HK$$absStr"
        else -> "HK$$absStr"
    }
}

fun fmtPrice(value: Double): String = String.format(Locale.US, "HK$%.3f", value)

fun fmtPct(value: Double, showSign: Boolean = true): String {
    val sign = if (showSign && value > 0) "+" else ""
    return String.format(Locale.US, "%s%.2f%%", sign, value)
}

val TabularStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun HeroOverviewCard(
    summary: StockSummary,
    liveQuote: LiveQuoteInfo?,
    isRefreshing: Boolean,
    onRefreshQuote: () -> Unit,
    onResetToLiveQuote: () -> Unit,
    onStepPrice: (Double) -> Unit,
    onPriceChange: (Double) -> Unit
) {
    val finColors = LocalFinanceColors.current
    var priceText by remember(summary.stockCode, summary.livePrice) {
        mutableStateOf(String.format(Locale.US, "%.2f", summary.livePrice))
    }

    val heroGradient = Brush.linearGradient(listOf(OceanDark, OceanBrand, OceanLight))

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(heroGradient)
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "即時套現淨額（${summary.stockCode} ${summary.stockInfo.name}）",
                    color = Color(0xCCEBF4FF),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onRefreshQuote,
                    enabled = !isRefreshing,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = OceanDark)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isRefreshing) "刷新中..." else "刷新即時股價", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }

            Text(
                text = fmtHKD(summary.liveNetCashOut),
                color = Color.White,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                style = TabularStyle
            )

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isGain = summary.unrealizedNetPnL >= 0
                val pillBg = if (isGain) finColors.gainContainer else finColors.lossContainer
                val pillFg = if (isGain) finColors.gain else finColors.loss
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(pillBg)
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "現時淨盈虧 ${fmtHKD(summary.unrealizedNetPnL, true)} (${fmtPct(summary.unrealizedNetPnLPct)})",
                        color = pillFg,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        style = TabularStyle
                    )
                }
            }

            Text(
                text = "持倉 ${summary.currentShares} 股 (${String.format(Locale.US, "%.1f", summary.currentLots)} 手) · 均價 ${fmtPrice(summary.avgBuyPrice)}",
                color = Color(0xCCEBF4FF),
                fontSize = 12.sp,
                style = TabularStyle
            )

            if (liveQuote != null && liveQuote.price > 0.0) {
                val sign = if (liveQuote.change > 0) "+" else ""
                Text(
                    text = "今日升跌：$sign${String.format(Locale.US, "%.2f", liveQuote.change)} (${fmtPct(liveQuote.changePct)}) · 更新：${liveQuote.updatedAt} (${liveQuote.source})",
                    color = Color(0xB8EBF4FF),
                    fontSize = 11.sp,
                    style = TabularStyle
                )
            }

            // Live Price Control Box
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0x1AFFFFFF))
                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("即時市價 / 模擬試算 (HK$)", color = Color(0xCCEBF4FF), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    if (liveQuote != null && liveQuote.price > 0.0 && abs(summary.livePrice - liveQuote.price) > 0.004) {
                        TextButton(onClick = onResetToLiveQuote, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                            Text("重設回真實市價", color = GoldBright, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = { onStepPrice(-0.05) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0x28FFFFFF),
                            contentColor = Color.White
                        )
                    ) {
                        Text("-0.05", fontWeight = FontWeight.Bold, style = TabularStyle)
                    }

                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { txt ->
                            priceText = txt
                            txt.toDoubleOrNull()?.let { onPriceChange(it) }
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        textStyle = TabularStyle.copy(
                            color = GoldBright,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center
                        ),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldAccent,
                            unfocusedBorderColor = Color(0x66F5B700),
                            cursorColor = GoldBright
                        )
                    )

                    FilledTonalButton(
                        onClick = { onStepPrice(0.05) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color(0x28FFFFFF),
                            contentColor = Color.White
                        )
                    ) {
                        Text("+0.05", fontWeight = FontWeight.Bold, style = TabularStyle)
                    }
                }
                Text(
                    text = "總市值 ${fmtHKD(summary.marketValue)} · 預計賣出費 ${fmtHKD(summary.estLiveSellFees.totalFee)}",
                    color = Color(0xB8EBF4FF),
                    fontSize = 11.sp,
                    style = TabularStyle
                )
            }

            // 2x2 KPI Grid
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroKpiTile(
                    modifier = Modifier.weight(1f),
                    title = "最低平手賣出價",
                    value = if (summary.currentShares > 0) fmtPrice(summary.breakEvenPrice) else "已清倉",
                    sub = if (summary.currentShares > 0) {
                        if (summary.diffFromLivePrice > 0) "需升 ${fmtHKD(summary.diffFromLivePrice)} (${fmtPct(summary.diffFromLivePct)})"
                        else "高於打和 ${fmtHKD(abs(summary.diffFromLivePrice))}"
                    } else "目前無持倉",
                    highlight = true
                )
                HeroKpiTile(
                    modifier = Modifier.weight(1f),
                    title = "戶口累計總盈虧",
                    value = fmtHKD(summary.accountTotalPnL, true),
                    sub = "已實現 ${fmtHKD(summary.realizedPnL, true)}",
                    valueColor = if (summary.accountTotalPnL >= 0) finColors.gain else finColors.loss
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HeroKpiTile(
                    modifier = Modifier.weight(1f),
                    title = "累計實收股息",
                    value = fmtHKD(summary.totalNetDividends),
                    sub = "代收費 ${fmtHKD(summary.totalDividendFees)}"
                )
                HeroKpiTile(
                    modifier = Modifier.weight(1f),
                    title = "累計存倉費",
                    value = fmtHKD(summary.totalCustodyFee),
                    sub = "${summary.totalCustodyMonths}月 × ${fmtHKD(summary.feeConfig.monthlyCustodyFee)}"
                )
            }
        }
    }
}

@Composable
private fun HeroKpiTile(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    sub: String,
    highlight: Boolean = false,
    valueColor: Color = Color.White
) {
    val bg = if (highlight) Color(0x2BF5B700) else Color(0x16FFFFFF)
    val borderCol = if (highlight) Color(0x88F5B700) else Color(0x22FFFFFF)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, borderCol, RoundedCornerShape(12.dp))
            .padding(11.dp)
    ) {
        Text(title, color = Color(0xCCEBF4FF), fontSize = 11.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            color = if (highlight) GoldBright else valueColor,
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
            style = TabularStyle
        )
        Spacer(Modifier.height(2.dp))
        Text(sub, color = Color(0xB8EBF4FF), fontSize = 10.5.sp, style = TabularStyle)
    }
}

@Composable
fun CostBreakdownCard(summary: StockSummary) {
    val finColors = LocalFinanceColors.current
    val b = summary.openBuyFeeBreakdown
    val sf = summary.breakEvenSellFees

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("全成本拆解明細單", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            Text(
                "精準列明買入貨值、各項交易雜費、存倉費、預計賣出費與股息扣減",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            BreakdownRow(
                title = "1. 持倉買入貨值",
                sub = "${summary.currentShares} 股 × 均價 ${fmtPrice(summary.avgBuyPrice)}",
                value = fmtHKD(summary.openBuyGross)
            )
            BreakdownRow(
                title = "2. 買入總費用",
                sub = "佣金 ${fmtHKD(b.commission)} · 存入費 ${fmtHKD(b.depositFee)} · 證監/港交所/會財局 ${fmtHKD(b.sfcLevy + b.hkexFee + b.afrcLevy)} · 印花稅 ${fmtHKD(b.stampDuty)}",
                value = fmtHKD(summary.openBuyFees)
            )
            BreakdownRow(
                title = "3. 累計存倉費（證券保管費）",
                sub = "${summary.totalCustodyMonths} 個月 × ${fmtHKD(summary.feeConfig.monthlyCustodyFee)}/月",
                value = fmtHKD(summary.totalCustodyFee)
            )
            BreakdownRow(
                title = "4. 預計賣出費用（按平手價反推）",
                sub = "賣出佣金 ${fmtHKD(sf.commission)} · 雜費 ${fmtHKD(sf.sfcLevy + sf.hkexFee + sf.afrcLevy)} · 印花稅 ${fmtHKD(sf.stampDuty)}",
                value = fmtHKD(sf.totalFee)
            )
            BreakdownRow(
                title = "5. 累計實收股息（直接扣減成本）",
                sub = "總派息 ${fmtHKD(summary.totalGrossDividends)} − 代收費 ${fmtHKD(summary.totalDividendFees)}",
                value = "-${fmtHKD(summary.totalNetDividends)}",
                valueColor = finColors.gain
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(finColors.goldContainer)
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("平手需收回總賣出毛額", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            "淨投入 ${fmtHKD(summary.netCostToRecover)} + 預計賣出費 ${fmtHKD(sf.totalFee)}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = TabularStyle
                        )
                    }
                    Text(
                        fmtHKD(summary.netCostToRecover + sf.totalFee),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        style = TabularStyle
                    )
                }
            }
        }
    }
}

@Composable
private fun BreakdownRow(
    title: String,
    sub: String,
    value: String,
    valueColor: Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            Spacer(Modifier.height(2.dp))
            Text(sub, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, style = TabularStyle)
        }
        Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp, color = valueColor, style = TabularStyle)
    }
}

@Composable
fun BreakEvenSliderCard(
    summary: StockSummary,
    extraMonths: Int,
    onExtraMonthsChange: (Int) -> Unit
) {
    val finColors = LocalFinanceColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("動態平手價推演（存倉費滑桿）", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(finColors.goldContainer)
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("最低平手賣出價", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = if (summary.currentShares > 0) fmtPrice(summary.breakEvenPrice) else "目前無持倉",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
                        color = finColors.gold,
                        style = TabularStyle
                    )
                    if (summary.currentShares > 0) {
                        Text(
                            "較平均買入價 (${fmtPrice(summary.avgBuyPrice)}) 需升 ${fmtHKD(summary.diffFromAvgBuy, true)} (${fmtPct(summary.diffFromAvgBuyPct)})",
                            fontSize = 12.sp,
                            style = TabularStyle
                        )
                        val liveMsg = if (summary.diffFromLivePrice > 0) {
                            "較現時市價 (${fmtPrice(summary.livePrice)}) 需升 ${fmtHKD(summary.diffFromLivePrice)} (${fmtPct(summary.diffFromLivePct)}) 先唔蝕"
                        } else {
                            "現時市價已高於平手價 ${fmtHKD(abs(summary.diffFromLivePrice))} (${fmtPct(abs(summary.diffFromLivePct), false)})"
                        }
                        Text(liveMsg, fontSize = 12.sp, style = TabularStyle)
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("模擬再多持有：$extraMonths 個月", fontWeight = FontWeight.Bold, fontSize = 13.sp, style = TabularStyle)
                Text("+${fmtHKD(summary.simulatedExtraCustodyFee)} 存倉費", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, style = TabularStyle)
            }

            Slider(
                value = extraMonths.toFloat(),
                onValueChange = { onExtraMonthsChange(it.toInt()) },
                valueRange = 0f..36f,
                steps = 35
            )
        }
    }
}

@Composable
fun TargetLadderCard(summary: StockSummary) {
    val finColors = LocalFinanceColors.current
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("目標盈利階梯試算表", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            if (summary.targetLadder.isEmpty()) {
                Text("目前無持倉，新增買入後自動計算目標賣出價。", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            } else {
                summary.targetLadder.forEach { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(row.label, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Text("淨賺 +${fmtHKD(row.targetProfit)}", fontSize = 11.5.sp, color = finColors.gain, style = TabularStyle)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(fmtPrice(row.targetPrice), fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, style = TabularStyle)
                            Text("距現價 ${fmtPct(row.vsLivePct)}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, style = TabularStyle)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AveragingDownCard(
    summary: StockSummary,
    addLotsText: String,
    addPriceText: String,
    onLotsChange: (String) -> Unit,
    onPriceChange: (String) -> Unit
) {
    val finColors = LocalFinanceColors.current
    val lots = addLotsText.toDoubleOrNull() ?: 0.0
    val price = addPriceText.toDoubleOrNull() ?: 0.0
    val res = FinancialEngine.simulateAveragingDown(summary, lots, price)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("溝貨模擬器（Averaging Down）", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
            Text("每手 ${summary.stockInfo.lotSize} 股 · 對比溝貨前後平均成本與新平手價", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = addLotsText,
                    onValueChange = onLotsChange,
                    label = { Text("再買入手數") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = addPriceText,
                    onValueChange = onPriceChange,
                    label = { Text("假設股價 (HK$)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            if (res != null) {
                BreakdownRow("本次加注總支出", "${res.addShares} 股 · 貨值 ${fmtHKD(res.addGross)} + 費用 ${fmtHKD(res.addFee)}", fmtHKD(res.addTotalOutlay))
                BreakdownRow("溝貨後總持倉", "由 ${summary.currentShares} 股增至 ${res.newShares} 股", "${String.format(Locale.US, "%.1f", res.newLots)} 手")
                BreakdownRow(
                    "平均買入價變化",
                    "${fmtPrice(summary.avgBuyPrice)} → ${fmtPrice(res.newAvgBuyPrice)}",
                    fmtHKD(res.avgBuyPriceDelta, true),
                    valueColor = if (res.avgBuyPriceDelta <= 0) finColors.gain else finColors.loss
                )
                BreakdownRow(
                    "溝貨後新打和價",
                    "原本 ${fmtPrice(summary.breakEvenPrice)} → 新 ${fmtPrice(res.newBreakEvenPrice)}",
                    fmtHKD(res.breakEvenDelta, true),
                    valueColor = if (res.breakEvenDelta <= 0) finColors.gain else finColors.loss
                )
            }
        }
    }
}

@Composable
fun TimelineItemTrade(
    tx: TradeRecord,
    stockName: String,
    totalFee: Double,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val isBuy = tx.type == "BUY"
    val gross = FinancialEngine.round2(tx.shares * tx.price)
    val netFlow = if (isBuy) -(gross + totalFee) else (gross - totalFee)

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "${if (isBuy) "【買入】" else "【賣出】"}${tx.stockCode} $stockName · ${tx.date}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp
                )
                Text(
                    "${tx.lots} 手 (${tx.shares}股) @ ${fmtPrice(tx.price)} · 費用 ${fmtHKD(totalFee)}",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = TabularStyle
                )
                if (tx.note.isNotBlank()) {
                    Text(tx.note, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(fmtHKD(netFlow, true), fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, style = TabularStyle)
                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "編輯", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "刪除", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun TimelineItemDividend(
    div: DividendRecord,
    stockName: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val finColors = LocalFinanceColors.current
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "【派息】${div.stockCode} $stockName · ${div.payDate.ifBlank { div.exDate }}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp
                )
                Text(
                    "總息 ${fmtHKD(div.grossAmount)} − 代收費 ${fmtHKD(div.fee)}",
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = TabularStyle
                )
                if (div.note.isNotBlank()) {
                    Text(div.note, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("+${fmtHKD(div.netAmount)}", fontWeight = FontWeight.ExtraBold, fontSize = 14.sp, color = finColors.gain, style = TabularStyle)
                Row {
                    IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Edit, contentDescription = "編輯", modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Delete, contentDescription = "刪除", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}
