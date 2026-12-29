package com.personal.stockledger.engine

import com.personal.stockledger.model.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

data class TradeFeeBreakdown(
    val commission: Double = 0.0,
    val depositFee: Double = 0.0,
    val sfcLevy: Double = 0.0,
    val hkexFee: Double = 0.0,
    val afrcLevy: Double = 0.0,
    val stampDuty: Double = 0.0,
    val statutoryTotal: Double = 0.0,
    val totalFee: Double = 0.0
)

data class TargetRow(
    val label: String,
    val targetProfit: Double,
    val targetPrice: Double,
    val vsLivePct: Double
)

data class AveragingResult(
    val addShares: Int,
    val addGross: Double,
    val addFee: Double,
    val addTotalOutlay: Double,
    val newShares: Int,
    val newLots: Double,
    val newAvgBuyPrice: Double,
    val avgBuyPriceDelta: Double,
    val newBreakEvenPrice: Double,
    val breakEvenDelta: Double
)

data class StockSummary(
    val stockCode: String,
    val stockInfo: StockInfo,
    val feeConfig: FeeConfig,
    val currentShares: Int,
    val currentLots: Double,
    val avgBuyPrice: Double,
    val openBuyGross: Double,
    val openBuyFees: Double,
    val openBuyFeeBreakdown: TradeFeeBreakdown,
    val accruedCustodyMonths: Int,
    val accruedCustodyFee: Double,
    val simExtraMonths: Int,
    val simulatedExtraCustodyFee: Double,
    val totalCustodyMonths: Int,
    val totalCustodyFee: Double,
    val totalGrossDividends: Double,
    val totalDividendFees: Double,
    val totalNetDividends: Double,
    val netCostToRecover: Double,
    val baseCostToRecover: Double,
    val breakEvenPrice: Double,
    val baseBreakEvenPrice: Double,
    val breakEvenSellFees: TradeFeeBreakdown,
    val livePrice: Double,
    val marketValue: Double,
    val estLiveSellFees: TradeFeeBreakdown,
    val liveNetCashOut: Double,
    val unrealizedNetPnL: Double,
    val unrealizedNetPnLPct: Double,
    val realizedPnL: Double,
    val accountTotalPnL: Double,
    val accountTotalPnLPct: Double,
    val diffFromLivePrice: Double,
    val diffFromLivePct: Double,
    val diffFromAvgBuy: Double,
    val diffFromAvgBuyPct: Double,
    val targetLadder: List<TargetRow>
)

data class VoiceParseResult(
    val raw: String,
    val type: String?,
    val stockCode: String?,
    val lots: Double?,
    val price: Double?,
    val date: String
)

data class DividendReminder(
    val active: Boolean,
    val period: String,
    val message: String
)

data class HistoryPointEnriched(
    val date: String,
    val close: Double,
    val ma20: Double?,
    val ma50: Double?
)

data class HistoryAnalysis(
    val points: List<HistoryPointEnriched>,
    val high: Double,
    val highDate: String,
    val low: Double,
    val lowDate: String,
    val avgPrice: Double,
    val percentile: Int,
    val zoneLabel: String,
    val refPrice: Double
)

data class StatementParseResult(
    val isDividend: Boolean,
    val type: String,
    val stockCode: String?,
    val date: String,
    val shares: Int?,
    val price: Double?,
    val fee: Double?
)

object FinancialEngine {
    const val APP_VERSION = "1.2"

    val HSB_PRESTIGE = FeeConfig(
        commissionRate = 0.0025,
        commissionMin = 100.0,
        depositFeePerLot = 2.5,
        depositFeeMin = 30.0,
        depositFeeMax = 188.0,
        sfcLevyRate = 0.000027,
        hkexFeeRate = 0.0000565,
        afrcLevyRate = 0.0000015,
        stampDutyRate = 0.001,
        monthlyCustodyFee = 15.0,
        dividendFeeRate = 0.005,
        dividendFeeMin = 30.0,
        dividendFeeMax = 2000.0
    )

    val HSB_GENERAL = HSB_PRESTIGE.copy(
        depositFeePerLot = 5.0,
        monthlyCustodyFee = 25.0
    )

    val STOCK_DICTIONARY: Map<String, StockInfo> = mapOf(
        "02800" to StockInfo("02800", "盈富基金", 500, true),
        "02828" to StockInfo("02828", "恒生中國企業", 200, true),
        "03033" to StockInfo("03033", "南方恒生科技", 200, true),
        "03067" to StockInfo("03067", "安碩恒生科技", 100, true),
        "03110" to StockInfo("03110", "GX 恒生高股息率", 100, true),
        "03188" to StockInfo("03188", "華夏滬深三百", 200, true),
        "02822" to StockInfo("02822", "南方A50", 200, true),
        "02823" to StockInfo("02823", "安碩A50", 100, true),
        "02840" to StockInfo("02840", "SPDR金ETF", 5, true),
        "03416" to StockInfo("03416", "A工銀中金美元", 100, true),
        "00005" to StockInfo("00005", "滙豐控股", 400, false),
        "00011" to StockInfo("00011", "恒生銀行", 100, false),
        "00200" to StockInfo("00200", "新濠國際發展", 1000, false),
        "00388" to StockInfo("00388", "香港交易所", 100, false),
        "00700" to StockInfo("00700", "騰訊控股", 100, false),
        "00883" to StockInfo("00883", "中國海洋石油", 1000, false),
        "00939" to StockInfo("00939", "建設銀行", 1000, false),
        "00941" to StockInfo("00941", "中國移動", 500, false),
        "01299" to StockInfo("01299", "友邦保險", 200, false),
        "01398" to StockInfo("01398", "工商銀行", 1000, false),
        "01810" to StockInfo("01810", "小米集團-W", 200, false),
        "02318" to StockInfo("02318", "中國平安", 500, false),
        "02388" to StockInfo("02388", "中銀香港", 500, false),
        "03690" to StockInfo("03690", "美團-W", 100, false),
        "09988" to StockInfo("09988", "阿里巴巴-W", 100, false)
    )

    fun round2(v: Double): Double = round(v * 100.0) / 100.0

    fun todayISO(): String = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE)

    fun normalizeStockCode(raw: String?): String {
        val digits = raw.orEmpty().filter { it.isDigit() }
        if (digits.isEmpty()) return "02800"
        return digits.padStart(5, '0').takeLast(5)
    }

    fun getStockInfo(code: String, customStocks: List<StockInfo> = emptyList()): StockInfo {
        val norm = normalizeStockCode(code)
        customStocks.firstOrNull { normalizeStockCode(it.code) == norm }?.let { return it.copy(code = norm) }
        STOCK_DICTIONARY[norm]?.let { return it }
        val num = norm.toIntOrNull() ?: 0
        val guessEtf = (num in 2800..2849) || (num in 3000..3199) || (num in 3400..3499)
        return StockInfo(norm, "港股 $norm", 500, guessEtf)
    }

    fun getActiveFeeConfig(settings: AppSettings): FeeConfig = when (settings.brokerPreset) {
        "HSB_GENERAL" -> HSB_GENERAL
        "CUSTOM" -> settings.customFeeConfig
        else -> HSB_PRESTIGE
    }

    private fun presetForName(name: String, fallback: FeeConfig): FeeConfig = when (name) {
        "HSB_PRESTIGE" -> HSB_PRESTIGE
        "HSB_GENERAL" -> HSB_GENERAL
        else -> fallback
    }

    fun calculateTradeFees(
        type: String,
        grossAmount: Double,
        lots: Double,
        isEtf: Boolean,
        sameDaySellExemptDeposit: Boolean = false,
        feeConfig: FeeConfig
    ): TradeFeeBreakdown {
        val gross = max(0.0, grossAmount)
        if (gross <= 0.0) return TradeFeeBreakdown()
        val commission = round2(max(gross * feeConfig.commissionRate, feeConfig.commissionMin))
        val depositFee = if (type == "BUY" && !sameDaySellExemptDeposit && lots > 0.0) {
            round2((lots * feeConfig.depositFeePerLot).coerceIn(feeConfig.depositFeeMin, feeConfig.depositFeeMax))
        } else 0.0
        val sfc = round2(gross * feeConfig.sfcLevyRate)
        val hkex = round2(gross * feeConfig.hkexFeeRate)
        val afrc = round2(gross * feeConfig.afrcLevyRate)
        val stamp = if (isEtf) 0.0 else ceil(gross * feeConfig.stampDutyRate)
        val statutory = round2(sfc + hkex + afrc + stamp)
        val total = round2(commission + depositFee + statutory)
        return TradeFeeBreakdown(commission, depositFee, sfc, hkex, afrc, stamp, statutory, total)
    }

    fun calculateDividendFee(grossAmount: Double, feeConfig: FeeConfig): Double {
        if (grossAmount <= 0.0) return 0.0
        return round2((grossAmount * feeConfig.dividendFeeRate).coerceIn(feeConfig.dividendFeeMin, feeConfig.dividendFeeMax))
    }

    private fun parseYMIndex(dateStr: String): Int? {
        val parts = dateStr.split("-")
        if (parts.size < 2) return null
        val y = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        return y * 12 + (m - 1)
    }

    fun calculateCustodyMonths(sortedTxs: List<TradeRecord>, asOfDate: String = todayISO()): Int {
        if (sortedTxs.isEmpty()) return 0
        val startIdx = parseYMIndex(sortedTxs.first().date) ?: return 0
        val endIdx = parseYMIndex(asOfDate) ?: return 0
        if (endIdx < startIdx) return 0

        var chargeable = 0
        var runningShares = 0
        var ptr = 0

        for (idx in startIdx..endIdx) {
            var active = runningShares > 0
            while (ptr < sortedTxs.size) {
                val tidx = parseYMIndex(sortedTxs[ptr].date)
                if (tidx == null) {
                    ptr++
                    continue
                }
                if (tidx > idx) break
                if (tidx == idx) active = true
                val tx = sortedTxs[ptr]
                if (tx.type == "BUY") runningShares += tx.shares
                else if (tx.type == "SELL") runningShares = max(0, runningShares - tx.shares)
                if (runningShares > 0 && tidx == idx) active = true
                ptr++
            }
            if (active) chargeable++
        }
        return chargeable
    }

    fun solveSellPriceForNetProceeds(
        shares: Int,
        requiredNetProceeds: Double,
        isEtf: Boolean,
        feeConfig: FeeConfig
    ): Double {
        if (shares <= 0 || requiredNetProceeds <= 0.0) return 0.0
        val s = shares.toDouble()
        val r = requiredNetProceeds
        val otherRate = feeConfig.sfcLevyRate + feeConfig.hkexFeeRate + feeConfig.afrcLevyRate
        val stampRate = if (isEtf) 0.0 else feeConfig.stampDutyRate

        val gMinComm = (r + feeConfig.commissionMin) / (1.0 - otherRate - stampRate)
        val estG = if (gMinComm * feeConfig.commissionRate <= feeConfig.commissionMin + 1e-6) {
            gMinComm
        } else {
            r / (1.0 - feeConfig.commissionRate - otherRate - stampRate)
        }

        var low = max(0.0, (estG - 100.0) / s)
        var high = (estG + 200.0) / s

        fun netAt(p: Double): Double {
            val g = s * p
            val f = calculateTradeFees("SELL", g, 0.0, isEtf, false, feeConfig).totalFee
            return g - f
        }

        while (netAt(high) < r && high < 1e9) {
            high *= 1.5
        }

        repeat(60) {
            val mid = (low + high) / 2.0
            if (netAt(mid) >= r) high = mid else low = mid
        }
        return ceil(high * 10000.0) / 10000.0
    }

    fun computeStockSummary(
        stockCode: String,
        data: StockLedgerData,
        extraHoldMonths: Int = 0,
        asOfDate: String = todayISO()
    ): StockSummary {
        val norm = normalizeStockCode(stockCode)
        val stockInfo = getStockInfo(norm, data.settings.customStocks)
        val feeConfig = getActiveFeeConfig(data.settings)

        val stockTxs = data.transactions
            .filter { normalizeStockCode(it.stockCode) == norm }
            .sortedWith(compareBy<TradeRecord> { it.date }.thenBy { if (it.type == "BUY") 0 else 1 })

        val stockDivs = data.dividends
            .filter { normalizeStockCode(it.stockCode) == norm }
            .sortedBy { it.payDate.ifBlank { it.exDate } }

        var currentShares = 0
        var openBuyGross = 0.0
        var openBuyFees = 0.0
        var openComm = 0.0
        var openDep = 0.0
        var openSfc = 0.0
        var openHkex = 0.0
        var openAfrc = 0.0
        var openStamp = 0.0

        var totalBuyGross = 0.0
        var totalBuyFees = 0.0
        var realizedPnL = 0.0

        for (tx in stockTxs) {
            val gross = round2(tx.shares * tx.price)
            val txCfg = presetForName(tx.brokerPresetAtTrade, feeConfig)
            val fees = calculateTradeFees(
                type = tx.type,
                grossAmount = gross,
                lots = tx.lots,
                isEtf = stockInfo.isEtf,
                sameDaySellExemptDeposit = tx.sameDaySellExemptDeposit,
                feeConfig = txCfg
            )
            val totalFee = tx.feeOverride?.let { round2(it) } ?: fees.totalFee

            if (tx.type == "BUY") {
                currentShares += tx.shares
                openBuyGross += gross
                openBuyFees += totalFee
                openComm += fees.commission
                openDep += fees.depositFee
                openSfc += fees.sfcLevy
                openHkex += fees.hkexFee
                openAfrc += fees.afrcLevy
                openStamp += fees.stampDuty
                totalBuyGross += gross
                totalBuyFees += totalFee
            } else if (tx.type == "SELL") {
                val ratio = if (currentShares > 0) min(1.0, tx.shares.toDouble() / currentShares.toDouble()) else 0.0
                val soldGross = openBuyGross * ratio
                val soldFees = openBuyFees * ratio
                val netProceeds = gross - totalFee
                realizedPnL += round2(netProceeds - (soldGross + soldFees))

                openBuyGross = max(0.0, openBuyGross - soldGross)
                openBuyFees = max(0.0, openBuyFees - soldFees)
                val keep = 1.0 - ratio
                openComm *= keep
                openDep *= keep
                openSfc *= keep
                openHkex *= keep
                openAfrc *= keep
                openStamp *= keep
                currentShares = max(0, currentShares - tx.shares)
            }
        }

        val accruedMonths = calculateCustodyMonths(stockTxs, asOfDate)
        val accruedCustodyFee = round2(accruedMonths * feeConfig.monthlyCustodyFee)
        val simExtra = if (currentShares > 0) max(0, extraHoldMonths) else 0
        val simExtraFee = round2(simExtra * feeConfig.monthlyCustodyFee)
        val totalCustodyMonths = accruedMonths + simExtra
        val totalCustodyFee = round2(accruedCustodyFee + simExtraFee)

        val totalGrossDiv = round2(stockDivs.sumOf { it.grossAmount })
        val totalDivFee = round2(stockDivs.sumOf { it.fee })
        val totalNetDiv = round2(stockDivs.sumOf { it.netAmount })

        val avgBuyPrice = if (currentShares > 0) openBuyGross / currentShares else 0.0
        val netCostToRecover = round2(openBuyGross + openBuyFees + totalCustodyFee - totalNetDiv)
        val baseCostToRecover = round2(openBuyGross + openBuyFees + accruedCustodyFee - totalNetDiv)

        val breakEvenPrice = if (currentShares > 0) {
            solveSellPriceForNetProceeds(currentShares, netCostToRecover, stockInfo.isEtf, feeConfig)
        } else 0.0

        val baseBreakEvenPrice = if (currentShares > 0) {
            solveSellPriceForNetProceeds(currentShares, baseCostToRecover, stockInfo.isEtf, feeConfig)
        } else 0.0

        val breakEvenSellFees = if (currentShares > 0) {
            calculateTradeFees("SELL", round2(currentShares * breakEvenPrice), 0.0, stockInfo.isEtf, false, feeConfig)
        } else TradeFeeBreakdown()

        val livePrice = data.marketPrices[norm] ?: if (avgBuyPrice > 0.0) round2(avgBuyPrice) else 0.0
        val marketValue = round2(currentShares * livePrice)
        val estLiveSellFees = if (currentShares > 0 && livePrice > 0.0) {
            calculateTradeFees("SELL", marketValue, 0.0, stockInfo.isEtf, false, feeConfig)
        } else TradeFeeBreakdown()
        val liveNetCashOut = if (currentShares > 0) round2(marketValue - estLiveSellFees.totalFee) else 0.0

        val unrealizedNetPnL = if (currentShares > 0) round2(liveNetCashOut - baseCostToRecover) else 0.0
        val openCapital = openBuyGross + openBuyFees
        val unrealizedNetPnLPct = if (openCapital > 0.0) (unrealizedNetPnL / openCapital) * 100.0 else 0.0

        val accountTotalPnL = if (currentShares > 0) {
            round2(realizedPnL + unrealizedNetPnL)
        } else {
            round2(realizedPnL + totalNetDiv - accruedCustodyFee)
        }
        val deployedCapital = totalBuyGross + totalBuyFees
        val accountTotalPnLPct = if (deployedCapital > 0.0) (accountTotalPnL / deployedCapital) * 100.0 else 0.0

        val diffFromLive = if (currentShares > 0) round2(breakEvenPrice - livePrice) else 0.0
        val diffFromLivePct = if (currentShares > 0 && livePrice > 0.0) ((breakEvenPrice - livePrice) / livePrice) * 100.0 else 0.0
        val diffFromAvg = if (currentShares > 0) round2(breakEvenPrice - avgBuyPrice) else 0.0
        val diffFromAvgPct = if (currentShares > 0 && avgBuyPrice > 0.0) ((breakEvenPrice - avgBuyPrice) / avgBuyPrice) * 100.0 else 0.0

        val targetLadder = if (currentShares > 0) {
            listOf(
                "淨賺 HK$500" to 500.0,
                "淨賺 HK$1,000" to 1000.0,
                "淨賺 HK$2,000" to 2000.0,
                "淨賺 +5%" to round2(openCapital * 0.05),
                "淨賺 +10%" to round2(openCapital * 0.10)
            ).map { (label, profit) ->
                val tp = solveSellPriceForNetProceeds(currentShares, netCostToRecover + profit, stockInfo.isEtf, feeConfig)
                val pct = if (livePrice > 0.0) ((tp - livePrice) / livePrice) * 100.0 else 0.0
                TargetRow(label, profit, tp, pct)
            }
        } else emptyList()

        return StockSummary(
            stockCode = norm,
            stockInfo = stockInfo,
            feeConfig = feeConfig,
            currentShares = currentShares,
            currentLots = if (stockInfo.lotSize > 0) currentShares.toDouble() / stockInfo.lotSize else 0.0,
            avgBuyPrice = avgBuyPrice,
            openBuyGross = round2(openBuyGross),
            openBuyFees = round2(openBuyFees),
            openBuyFeeBreakdown = TradeFeeBreakdown(
                commission = round2(openComm),
                depositFee = round2(openDep),
                sfcLevy = round2(openSfc),
                hkexFee = round2(openHkex),
                afrcLevy = round2(openAfrc),
                stampDuty = round2(openStamp),
                statutoryTotal = round2(openSfc + openHkex + openAfrc + openStamp),
                totalFee = round2(openBuyFees)
            ),
            accruedCustodyMonths = accruedMonths,
            accruedCustodyFee = accruedCustodyFee,
            simExtraMonths = simExtra,
            simulatedExtraCustodyFee = simExtraFee,
            totalCustodyMonths = totalCustodyMonths,
            totalCustodyFee = totalCustodyFee,
            totalGrossDividends = totalGrossDiv,
            totalDividendFees = totalDivFee,
            totalNetDividends = totalNetDiv,
            netCostToRecover = netCostToRecover,
            baseCostToRecover = baseCostToRecover,
            breakEvenPrice = breakEvenPrice,
            baseBreakEvenPrice = baseBreakEvenPrice,
            breakEvenSellFees = breakEvenSellFees,
            livePrice = livePrice,
            marketValue = marketValue,
            estLiveSellFees = estLiveSellFees,
            liveNetCashOut = liveNetCashOut,
            unrealizedNetPnL = unrealizedNetPnL,
            unrealizedNetPnLPct = unrealizedNetPnLPct,
            realizedPnL = round2(realizedPnL),
            accountTotalPnL = accountTotalPnL,
            accountTotalPnLPct = accountTotalPnLPct,
            diffFromLivePrice = diffFromLive,
            diffFromLivePct = diffFromLivePct,
            diffFromAvgBuy = diffFromAvg,
            diffFromAvgBuyPct = diffFromAvgPct,
            targetLadder = targetLadder
        )
    }

    fun simulateAveragingDown(summary: StockSummary, addLots: Double, addPrice: Double): AveragingResult? {
        if (addLots <= 0.0 || addPrice <= 0.0) return null
        val addShares = (addLots * summary.stockInfo.lotSize).toInt()
        val addGross = round2(addShares * addPrice)
        val addFees = calculateTradeFees("BUY", addGross, addLots, summary.stockInfo.isEtf, false, summary.feeConfig)
        val newShares = summary.currentShares + addShares
        val newOpenGross = round2(summary.openBuyGross + addGross)
        val newOpenFees = round2(summary.openBuyFees + addFees.totalFee)
        val newAvg = if (newShares > 0) newOpenGross / newShares else 0.0
        val newNetCost = round2(newOpenGross + newOpenFees + summary.totalCustodyFee - summary.totalNetDividends)
        val newBE = solveSellPriceForNetProceeds(newShares, newNetCost, summary.stockInfo.isEtf, summary.feeConfig)
        return AveragingResult(
            addShares = addShares,
            addGross = addGross,
            addFee = addFees.totalFee,
            addTotalOutlay = round2(addGross + addFees.totalFee),
            newShares = newShares,
            newLots = newShares.toDouble() / summary.stockInfo.lotSize,
            newAvgBuyPrice = newAvg,
            avgBuyPriceDelta = round2(newAvg - summary.avgBuyPrice),
            newBreakEvenPrice = newBE,
            breakEvenDelta = round2(newBE - summary.breakEvenPrice)
        )
    }

    fun parseCantoneseVoiceInput(transcript: String): VoiceParseResult {
        val raw = transcript.trim()
        var date = LocalDate.now()
        if (Regex("尋日|琴日|昨日|昨天").containsMatchIn(raw)) date = date.minusDays(1)
        else if (Regex("前日|前天").containsMatchIn(raw)) date = date.minusDays(2)
        val dateStr = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
        if (raw.isEmpty()) return VoiceParseResult(raw, null, null, null, null, dateStr)

        val type = when {
            Regex("賣出|賣咗|沽出|沽咗|賣|沽|sell", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> "SELL"
            Regex("買入|買咗|入貨|買|入|buy", RegexOption.IGNORE_CASE).containsMatchIn(raw) -> "BUY"
            else -> null
        }

        val cnMap = mapOf('零' to 0, '〇' to 0, '一' to 1, '二' to 2, '兩' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        fun parseCnInt(s: String): Int? {
            if (s.all { it.isDigit() }) return s.toIntOrNull()
            if (s == "十") return 10
            if (s == "廿") return 20
            if (s == "卅") return 30
            if (s.startsWith("廿")) return 20 + (s.getOrNull(1)?.let { cnMap[it] } ?: 0)
            if (s.startsWith("卅")) return 30 + (s.getOrNull(1)?.let { cnMap[it] } ?: 0)
            if (s.contains('十')) {
                val p = s.split('十')
                val tens = if (p[0].isEmpty()) 1 else (cnMap[p[0].first()] ?: 1)
                val ones = if (p.size > 1 && p[1].isNotEmpty()) (cnMap[p[1].first()] ?: 0) else 0
                return tens * 10 + ones
            }
            var v = 0
            for (ch in s) {
                val d = cnMap[ch] ?: continue
                v = v * 10 + d
            }
            return if (v > 0) v else null
        }

        var working = raw
        var stockCode: String? = null
        Regex("(?:^|[^\\d.])(\\d{3,5})(?:號|号)?(?=$|[^\\d.])").find(working)?.let { m ->
            stockCode = normalizeStockCode(m.groupValues[1])
            working = working.replaceFirst(m.value, " ")
        }

        var lots: Double? = null
        Regex("(\\d+|[一二兩两三四五六七八九十廿卅]+)\\s*手").find(working)?.let { m ->
            lots = parseCnInt(m.groupValues[1])?.toDouble()
            working = working.replaceFirst(m.value, " ")
        }

        var price: Double? = null
        val halfM = Regex("(\\d+|[一二兩两三四五六七八九十廿卅]+)\\s*(?:個|蚊|元|塊)\\s*半").find(working)
        if (halfM != null) {
            price = parseCnInt(halfM.groupValues[1])?.let { it + 0.5 }
        } else {
            val hkdM = Regex("(\\d+(?:\\.\\d+)?)\\s*(?:蚊|個|元|塊)(?:\\s*(\\d+|[一二兩两三四五六七八九])\\s*(?:毫|毛)?)?").find(working)
            if (hkdM != null) {
                var p = hkdM.groupValues[1].toDoubleOrNull() ?: 0.0
                if (hkdM.groupValues[2].isNotEmpty()) {
                    p += (parseCnInt(hkdM.groupValues[2]) ?: 0) / 10.0
                }
                price = round2(p)
            } else {
                price = Regex("(\\d+\\.\\d{1,3})").find(working)?.groupValues?.get(1)?.toDoubleOrNull()
                    ?: Regex("(\\d{1,4})").find(working)?.groupValues?.get(1)?.toDoubleOrNull()
            }
        }

        return VoiceParseResult(raw, type, stockCode, lots, price, dateStr)
    }

    fun getTrackerDividendReminder(date: LocalDate = LocalDate.now()): DividendReminder {
        return when (date.monthValue) {
            4, 5 -> DividendReminder(
                active = true,
                period = "中期派息除淨期（4月底）",
                message = "02800 盈富基金通常於每年 4 月底除淨、5 月底派息，記得記錄實收股息以扣減持倉成本！"
            )
            10, 11 -> DividendReminder(
                active = true,
                period = "末期派息除淨期（10月底）",
                message = "02800 盈富基金通常於每年 10 月底除淨、11 月底派息，記得核對恒生代收股息手續費並記帳！"
            )
            else -> DividendReminder(false, "", "")
        }
    }

    fun analyzeHistoryRange(
        allPoints: List<PricePoint>,
        rangeMode: String = "1Y",
        customStart: String = "",
        customEnd: String = "",
        currentPrice: Double = 0.0
    ): HistoryAnalysis? {
        val sorted = allPoints.sortedBy { it.date }
        if (sorted.isEmpty()) return null

        val enriched = sorted.mapIndexed { idx, pt ->
            fun calcMa(n: Int): Double? {
                if (idx + 1 < n) return null
                var sum = 0.0
                for (j in (idx - n + 1)..idx) sum += sorted[j].close
                return round2(sum / n)
            }
            HistoryPointEnriched(pt.date, pt.close, calcMa(20), calcMa(50))
        }

        val lastDate = try {
            LocalDate.parse(enriched.last().date)
        } catch (_: Exception) {
            LocalDate.now()
        }
        val endStr = if (rangeMode == "CUSTOM" && customEnd.isNotBlank()) customEnd else enriched.last().date
        val startStr = if (rangeMode == "CUSTOM" && customStart.isNotBlank()) {
            customStart
        } else {
            val startD = when (rangeMode) {
                "6M" -> lastDate.minusMonths(6)
                "2Y" -> lastDate.minusYears(2)
                else -> lastDate.minusYears(1)
            }
            startD.format(DateTimeFormatter.ISO_LOCAL_DATE)
        }

        val filtered = enriched.filter { it.date in startStr..endStr }
        val used = if (filtered.isNotEmpty()) filtered else enriched

        var highPt = used.first()
        var lowPt = used.first()
        var sum = 0.0
        for (p in used) {
            if (p.close > highPt.close) highPt = p
            if (p.close < lowPt.close) lowPt = p
            sum += p.close
        }
        val avg = round2(sum / used.size)
        val ref = if (currentPrice > 0.0) currentPrice else used.last().close
        val span = highPt.close - lowPt.close
        val pct = if (span > 0.0) (((ref - lowPt.close) / span) * 100.0).toInt().coerceIn(0, 100) else 50
        val zone = when {
            pct <= 30 -> "偏近低位"
            pct >= 70 -> "偏近高位"
            else -> "中位區間"
        }

        return HistoryAnalysis(used, highPt.close, highPt.date, lowPt.close, lowPt.date, avg, pct, zone, ref)
    }

    fun parseHangSengStatementText(rawText: String): StatementParseResult {
        val isDiv = Regex("股息|派息|Dividend", RegexOption.IGNORE_CASE).containsMatchIn(rawText)
        val type = if (Regex("賣出|沽出|SELL", RegexOption.IGNORE_CASE).containsMatchIn(rawText)) "SELL" else "BUY"

        var date = todayISO()
        val m1 = Regex("(20\\d{2})[-/.](\\d{1,2})[-/.](\\d{1,2})").find(rawText)
        val m2 = Regex("(\\d{1,2})[-/.](\\d{1,2})[-/.](20\\d{2})").find(rawText)
        if (m1 != null) {
            date = "${m1.groupValues[1]}-${m1.groupValues[2].padStart(2, '0')}-${m1.groupValues[3].padStart(2, '0')}"
        } else if (m2 != null) {
            date = "${m2.groupValues[3]}-${m2.groupValues[2].padStart(2, '0')}-${m2.groupValues[1].padStart(2, '0')}"
        }

        val code = (Regex("(?:代號|編號|Stock|Code|HK)[:：\\s]*0?(\\d{4,5})", RegexOption.IGNORE_CASE).find(rawText)
            ?: Regex("\\b(0\\d{4}|[1-9]\\d{3})\\b").find(rawText))
            ?.groupValues?.get(1)?.let { normalizeStockCode(it) }

        val shares = (Regex("(?:股數|數量|Quantity|Shares)[:：\\s]*([\\d,]+)", RegexOption.IGNORE_CASE).find(rawText)
            ?: Regex("([\\d,]{3,7})\\s*(?:股|Shares)", RegexOption.IGNORE_CASE).find(rawText))
            ?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull()

        val price = Regex("(?:成交價|單價|Price|@)[:：\\s]*(?:HK\\$|HKD|\\$)?\\s*(\\d+(?:\\.\\d{1,4})?)", RegexOption.IGNORE_CASE)
            .find(rawText)?.groupValues?.get(1)?.toDoubleOrNull()

        val fee = Regex("(?:總費用|手續費|佣金及雜費|Total\\s*Charges|Commission)[:：\\s]*(?:HK\\$|HKD|\\$)?\\s*(\\d+(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE)
            .find(rawText)?.groupValues?.get(1)?.toDoubleOrNull()

        return StatementParseResult(isDiv, type, code, date, shares, price, fee)
    }

    private fun generateSampleHistory(): List<PricePoint> {
        val pts = mutableListOf<PricePoint>()
        val today = LocalDate.now()
        var p = 20.80
        for (i in 260 downTo 0) {
            val d = today.minusDays(i.toLong())
            if (d.dayOfWeek.value >= 6) continue
            val wave = kotlin.math.sin(i / 22.0) * 0.16 + kotlin.math.cos(i / 47.0) * 0.08 + 0.012
            p = round2((p + wave).coerceIn(18.4, 25.6))
            pts.add(PricePoint(d.format(DateTimeFormatter.ISO_LOCAL_DATE), p))
        }
        return pts
    }

    fun createSampleData(): StockLedgerData = StockLedgerData(
        schemaVersion = 1,
        appVersion = APP_VERSION,
        exportedAt = todayISO(),
        settings = AppSettings(
            brokerPreset = "HSB_PRESTIGE",
            customFeeConfig = HSB_PRESTIGE,
            themeMode = "SYSTEM",
            colorScheme = "GREEN_UP_RED_DOWN",
            defaultStockCode = "02800"
        ),
        marketPrices = mapOf("02800" to 23.60),
        liveQuotes = mapOf(
            "02800" to LiveQuoteInfo(23.60, 23.35, 0.25, 1.07, "範例預設（按刷新抓取即時報價）", "範例")
        ),
        priceHistoryCache = mapOf(
            "02800" to PriceHistoryCache("範例參考（按刷新載入真實 2 年日線）", generateSampleHistory())
        ),
        pnlHistory = listOf(
            PnlHistoryPoint("2026-08-01", "02800", -320.0, 21.90),
            PnlHistoryPoint("2026-09-15", "02800", 480.0, 22.45),
            PnlHistoryPoint("2026-10-20", "02800", 1120.0, 22.90),
            PnlHistoryPoint("2026-11-30", "02800", 2150.0, 23.25),
            PnlHistoryPoint("2026-12-28", "02800", 2749.0, 23.60)
        ),
        transactions = listOf(
            TradeRecord(
                id = "sample_tx_1",
                type = "BUY",
                stockCode = "02800",
                date = "2026-01-15",
                lots = 2.0,
                lotSize = 500,
                shares = 1000,
                price = 22.50,
                note = "範例：首注吸納盈富基金"
            ),
            TradeRecord(
                id = "sample_tx_2",
                type = "BUY",
                stockCode = "02800",
                date = "2026-06-18",
                lots = 1.0,
                lotSize = 500,
                shares = 500,
                price = 21.80,
                note = "範例：回調加注一手拉低成本"
            )
        ),
        dividends = listOf(
            DividendRecord(
                id = "sample_div_1",
                stockCode = "02800",
                exDate = "2026-04-29",
                payDate = "2026-05-29",
                mode = "PER_SHARE",
                sharesAtRecord = 1000,
                dividendPerShare = 0.28,
                grossAmount = 280.0,
                fee = 30.0,
                netAmount = 250.0,
                note = "範例：2026年中期派息（恒生代收費 HK$30）"
            ),
            DividendRecord(
                id = "sample_div_2",
                stockCode = "02800",
                exDate = "2026-10-29",
                payDate = "2026-11-30",
                mode = "PER_SHARE",
                sharesAtRecord = 1500,
                dividendPerShare = 0.72,
                grossAmount = 1080.0,
                fee = 30.0,
                netAmount = 1050.0,
                note = "範例：2026年末期派息"
            )
        )
    )

    fun createEmptyData(existingSettings: AppSettings = AppSettings()): StockLedgerData = StockLedgerData(
        schemaVersion = 1,
        appVersion = APP_VERSION,
        exportedAt = todayISO(),
        settings = existingSettings,
        marketPrices = mapOf("02800" to 23.00),
        transactions = emptyList(),
        dividends = emptyList()
    )

    fun generateCSV(data: StockLedgerData): String {
        val sb = StringBuilder("\uFEFF")
        sb.appendLine("\"紀錄類型\",\"股票代號\",\"日期\",\"手數\",\"股數\",\"單價/每股息(HK$)\",\"總金額(HK$)\",\"手續費(HK$)\",\"淨額(HK$)\",\"備註\"")
        val activeCfg = getActiveFeeConfig(data.settings)
        data.transactions.forEach { tx ->
            val info = getStockInfo(tx.stockCode, data.settings.customStocks)
            val gross = round2(tx.shares * tx.price)
            val fees = calculateTradeFees(tx.type, gross, tx.lots, info.isEtf, tx.sameDaySellExemptDeposit, presetForName(tx.brokerPresetAtTrade, activeCfg))
            val fee = tx.feeOverride ?: fees.totalFee
            val net = if (tx.type == "BUY") -(gross + fee) else (gross - fee)
            val note = tx.note.replace("\"", "\"\"")
            sb.appendLine("\"${if (tx.type == "BUY") "買入" else "賣出"}\",\"'${normalizeStockCode(tx.stockCode)}\",\"${tx.date}\",\"${tx.lots}\",\"${tx.shares}\",\"${tx.price}\",\"$gross\",\"$fee\",\"${round2(net)}\",\"$note\"")
        }
        data.dividends.forEach { d ->
            val note = d.note.replace("\"", "\"\"")
            sb.appendLine("\"派息\",\"'${normalizeStockCode(d.stockCode)}\",\"${d.payDate.ifBlank { d.exDate }}\",\"\",\"${d.sharesAtRecord}\",\"${d.dividendPerShare}\",\"${d.grossAmount}\",\"${d.fee}\",\"${d.netAmount}\",\"$note\"")
        }
        return sb.toString()
    }
}
