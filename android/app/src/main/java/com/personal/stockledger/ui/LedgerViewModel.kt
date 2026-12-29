package com.personal.stockledger.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import com.personal.stockledger.data.LedgerRepository
import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.engine.StockSummary
import com.personal.stockledger.model.*

class LedgerViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = LedgerRepository(application)

    var data by mutableStateOf(repo.load())
        private set

    var selectedStockCode by mutableStateOf(data.settings.defaultStockCode.ifBlank { "02800" })
        private set

    var selectedTab by mutableIntStateOf(0) // 0=總覽, 1=模擬, 2=紀錄, 3=設定
    var extraHoldMonths by mutableIntStateOf(0)
    var simAddLotsText by mutableStateOf("1")
    var simAddPriceText by mutableStateOf("21.00")
    var historySearch by mutableStateOf("")
    var historyFilter by mutableStateOf("ALL") // ALL | BUY | SELL | DIV

    var pendingImportMode by mutableStateOf("MERGE") // MERGE | OVERWRITE
    var statusMessage by mutableStateOf<String?>(null)

    fun clearStatusMessage() {
        statusMessage = null
    }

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

    fun hasSampleData(): Boolean =
        data.transactions.any { it.id.startsWith("sample_") } ||
            data.dividends.any { it.id.startsWith("sample_") }

    private fun commit(newData: StockLedgerData) {
        data = newData
        repo.save(newData)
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
        commit(data.copy(settings = transform(data.settings)))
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
        } catch (e: Exception) {
            statusMessage = "匯入失敗：JSON 格式錯誤"
        }
    }
}
