package com.personal.stockledger.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.personal.stockledger.data.LedgerRepository
import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.engine.StockSummary
import com.personal.stockledger.model.*
import com.personal.stockledger.network.QuoteService
import com.personal.stockledger.worker.PriceAlertWorker
import kotlinx.coroutines.launch
import java.util.Locale

class LedgerViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = LedgerRepository(application)

    var data by mutableStateOf(repo.load())
        private set

    var selectedStockCode by mutableStateOf(data.settings.defaultStockCode.ifBlank { "02800" })
        private set

    var selectedTab by mutableIntStateOf(0)
    var extraHoldMonths by mutableIntStateOf(0)
    var simAddLotsText by mutableStateOf("1")
    var simAddPriceText by mutableStateOf("21.00")
    var historySearch by mutableStateOf("")
    var historyFilter by mutableStateOf("ALL")

    // Chart state (preserved across fold/unfold)
    var histRange by mutableStateOf("1Y")
    var showMA20 by mutableStateOf(true)
    var showMA50 by mutableStateOf(false)
    var histCustomStart by mutableStateOf("")
    var histCustomEnd by mutableStateOf("")

    var isRefreshingQuote by mutableStateOf(false)
        private set

    var pendingImportMode by mutableStateOf("MERGE")
    var statusMessage by mutableStateOf<String?>(null)

    fun clearStatusMessage() { statusMessage = null }

    fun getTrackedStockCodes(): List<String> {
        val set = linkedSetOf("02800", selectedStockCode)
        data.transactions.forEach { set.add(FinancialEngine.normalizeStockCode(it.stockCode)) }
        data.dividends.forEach { set.add(FinancialEngine.normalizeStockCode(it.stockCode)) }
        data.marketPrices.keys.forEach { set.add(FinancialEngine.normalizeStockCode(it)) }
        return set.sorted()
    }

    fun currentSummary(): StockSummary = FinancialEngine.computeStockSummary(
        stockCode = selectedStockCode,
        data = data,
        extraHoldMonths = extraHoldMonths
    )

    fun currentLiveQuote(): LiveQuoteInfo? = data.liveQuotes[selectedStockCode]
    fun currentHistoryCache(): PriceHistoryCache? = data.priceHistoryCache[selectedStockCode]

    fun hasSampleData(): Boolean =
        data.transactions.any { it.id.startsWith("sample_") } ||
            data.dividends.any { it.id.startsWith("sample_") }

    private fun commit(newData: StockLedgerData) {
        data = newData
        repo.save(newData)
    }

    fun refreshLiveQuote(silent: Boolean = false) {
        if (isRefreshingQuote) return
        val code = selectedStockCode
        isRefreshingQuote = true
        viewModelScope.launch {
            val res = QuoteService.fetchQuoteAndHistory(code)
            isRefreshingQuote = false
            if (res.ok && res.quote != null) {
                val quotes = data.liveQuotes.toMutableMap()
                quotes[code] = res.quote
                val prices = data.marketPrices.toMutableMap()
                prices[code] = res.quote.price
                val histories = data.priceHistoryCache.toMutableMap()
                if (res.history != null && res.history.points.isNotEmpty()) {
                    histories[code] = res.history
                }

                val tempData = data.copy(
                    marketPrices = prices,
                    liveQuotes = quotes,
                    priceHistoryCache = histories
                )
                val summary = FinancialEngine.computeStockSummary(code, tempData, 0)
                val today = FinancialEngine.todayISO()
                val pnlList = tempData.pnlHistory.toMutableList()
                val pt = PnlHistoryPoint(today, code, summary.accountTotalPnL, res.quote.price)
                val idx = pnlList.indexOfFirst { it.date == today && FinancialEngine.normalizeStockCode(it.stockCode) == code }
                if (idx >= 0) pnlList[idx] = pt else pnlList.add(pt)

                commit(tempData.copy(pnlHistory = pnlList))
                if (!silent) {
                    statusMessage = String.format(Locale.US, "已更新 %s 即時報價：HK$%.2f（%s）", code, res.quote.price, res.quote.source)
                }
            } else if (!silent) {
                statusMessage = res.error ?: "報價刷新失敗，請稍後重試"
            }
        }
    }

    fun resetToLiveQuote() {
        val q = currentLiveQuote()
        if (q != null && q.price > 0.0) {
            updateLivePrice(q.price)
            statusMessage = String.format(Locale.US, "已重設回真實市價 HK$%.2f", q.price)
        }
    }

    fun selectStock(code: String) {
        val norm = FinancialEngine.normalizeStockCode(code)
        selectedStockCode = norm
        val prices = data.marketPrices.toMutableMap()
        if (!prices.containsKey(norm)) prices[norm] = 10.00
        commit(data.copy(settings = data.settings.copy(defaultStockCode = norm), marketPrices = prices))
    }

    fun updateLivePrice(price: Double) {
        val clean = FinancialEngine.round2(price.coerceAtLeast(0.0))
        val prices = data.marketPrices.toMutableMap()
        prices[selectedStockCode] = clean
        commit(data.copy(marketPrices = prices))
    }

    fun stepLivePrice(delta: Double) {
        val cur = data.marketPrices[selectedStockCode] ?: currentSummary().livePrice
        updateLivePrice(cur + delta)
    }

    fun upsertTrade(record: TradeRecord) {
        val norm = FinancialEngine.normalizeStockCode(record.stockCode)
        val clean = record.copy(stockCode = norm)
        val list = data.transactions.toMutableList()
        val idx = list.indexOfFirst { it.id == clean.id }
        if (idx >= 0) list[idx] = clean else list.add(clean)
        val prices = data.marketPrices.toMutableMap()
        if (!prices.containsKey(norm)) prices[norm] = clean.price
        selectedStockCode = norm
        commit(data.copy(transactions = list, marketPrices = prices, settings = data.settings.copy(defaultStockCode = norm)))
        statusMessage = "已儲存交易紀錄"
    }

    fun deleteTrade(id: String) {
        commit(data.copy(transactions = data.transactions.filterNot { it.id == id }))
        statusMessage = "已刪除交易紀錄"
    }

    fun upsertDividend(record: DividendRecord) {
        val norm = FinancialEngine.normalizeStockCode(record.stockCode)
        val clean = record.copy(stockCode = norm)
        val list = data.dividends.toMutableList()
        val idx = list.indexOfFirst { it.id == clean.id }
        if (idx >= 0) list[idx] = clean else list.add(clean)
        selectedStockCode = norm
        commit(data.copy(dividends = list, settings = data.settings.copy(defaultStockCode = norm)))
        statusMessage = "已儲存派息紀錄並扣減成本"
    }

    fun deleteDividend(id: String) {
        commit(data.copy(dividends = data.dividends.filterNot { it.id == id }))
        statusMessage = "已刪除派息紀錄"
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val newSettings = transform(data.settings)
        commit(data.copy(settings = newSettings))
        val enableAlerts = newSettings.alertBreakEven || (newSettings.alertTargetPrice != null && newSettings.alertTargetPrice > 0.0)
        PriceAlertWorker.scheduleOrCancel(getApplication(), enableAlerts)
    }

    fun sendTestAlertNotification() {
        val s = currentSummary()
        PriceAlertWorker.sendNotification(
            getApplication(),
            title = "🔔 股帳通 v1.2 到價提醒測試",
            body = String.format(Locale.US, "%s 現價 HK$%.2f · 動態平手價 HK$%.3f", s.stockCode, s.livePrice, s.breakEvenPrice),
            notificationId = 2899
        )
        statusMessage = "已發送測試通知"
    }

    fun clearAllData() {
        extraHoldMonths = 0
        selectedStockCode = "02800"
        commit(FinancialEngine.createEmptyData(data.settings))
        statusMessage = "已清空範例資料，可以開始記錄真實戶口！"
    }

    fun loadSampleData() {
        extraHoldMonths = 0
        selectedStockCode = "02800"
        commit(FinancialEngine.createSampleData())
        statusMessage = "已載入 02800 範例資料"
    }

    fun exportJson(): String = repo.exportJsonString(data)
    fun exportCsv(): String = FinancialEngine.generateCSV(data)

    fun importJson(raw: String, mode: String) {
        try {
            val incoming = repo.parseJsonString(raw)
            if (mode == "OVERWRITE") {
                commit(incoming)
                selectedStockCode = incoming.settings.defaultStockCode.ifBlank { "02800" }
                statusMessage = "已覆蓋還原 JSON 備份"
            } else {
                val existingTxIds = data.transactions.map { it.id }.toSet()
                val mergedTx = data.transactions + incoming.transactions.filterNot { it.id in existingTxIds }
                val existingDivIds = data.dividends.map { it.id }.toSet()
                val mergedDiv = data.dividends + incoming.dividends.filterNot { it.id in existingDivIds }
                val mergedPrices = data.marketPrices + incoming.marketPrices
                commit(data.copy(transactions = mergedTx, dividends = mergedDiv, marketPrices = mergedPrices))
                statusMessage = "已合併匯入 JSON 備份"
            }
        } catch (_: Exception) {
            statusMessage = "匯入失敗：JSON 格式錯誤"
        }
    }
}
