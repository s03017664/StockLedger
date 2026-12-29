package com.personal.stockledger.data

import android.content.Context
import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.model.StockLedgerData
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class LedgerRepository(context: Context) {
    private val file = File(context.filesDir, "stockledger_data.json")
    val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): StockLedgerData {
        return try {
            if (file.exists()) {
                json.decodeFromString<StockLedgerData>(file.readText(Charsets.UTF_8))
            } else {
                val sample = FinancialEngine.createSampleData()
                save(sample)
                sample
            }
        } catch (_: Exception) {
            FinancialEngine.createSampleData()
        }
    }

    fun save(data: StockLedgerData) {
        val updated = data.copy(
            appVersion = FinancialEngine.APP_VERSION,
            exportedAt = FinancialEngine.todayISO()
        )
        file.writeText(json.encodeToString(updated), Charsets.UTF_8)
    }

    fun exportJsonString(data: StockLedgerData): String {
        return json.encodeToString(
            data.copy(appVersion = FinancialEngine.APP_VERSION, exportedAt = FinancialEngine.todayISO())
        )
    }

    fun parseJsonString(raw: String): StockLedgerData {
        return json.decodeFromString(raw)
    }
}
