package com.personal.stockledger.model

import kotlinx.serialization.Serializable

@Serializable
data class StockInfo(
    val code: String,
    val name: String,
    val lotSize: Int = 500,
    val isEtf: Boolean = false
)

@Serializable
data class FeeConfig(
    val commissionRate: Double = 0.0025,
    val commissionMin: Double = 100.0,
    val depositFeePerLot: Double = 2.5,
    val depositFeeMin: Double = 30.0,
    val depositFeeMax: Double = 188.0,
    val sfcLevyRate: Double = 0.000027,
    val hkexFeeRate: Double = 0.0000565,
    val afrcLevyRate: Double = 0.0000015,
    val stampDutyRate: Double = 0.001,
    val monthlyCustodyFee: Double = 15.0,
    val dividendFeeRate: Double = 0.005,
    val dividendFeeMin: Double = 30.0,
    val dividendFeeMax: Double = 2000.0
)

@Serializable
data class AppSettings(
    val brokerPreset: String = "HSB_PRESTIGE", // HSB_PRESTIGE | HSB_GENERAL | CUSTOM
    val customFeeConfig: FeeConfig = FeeConfig(),
    val themeMode: String = "SYSTEM", // SYSTEM | LIGHT | DARK
    val colorScheme: String = "GREEN_UP_RED_DOWN", // GREEN_UP_RED_DOWN | RED_UP_GREEN_DOWN
    val defaultStockCode: String = "02800",
    val customStocks: List<StockInfo> = emptyList()
)

@Serializable
data class TradeRecord(
    val id: String,
    val type: String, // BUY | SELL
    val stockCode: String,
    val date: String, // YYYY-MM-DD
    val lots: Double,
    val lotSize: Int,
    val shares: Int,
    val price: Double,
    val sameDaySellExemptDeposit: Boolean = false,
    val brokerPresetAtTrade: String = "HSB_PRESTIGE",
    val feeOverride: Double? = null,
    val note: String = ""
)

@Serializable
data class DividendRecord(
    val id: String,
    val stockCode: String,
    val exDate: String = "",
    val payDate: String = "",
    val mode: String = "PER_SHARE", // PER_SHARE | NET_DIRECT
    val sharesAtRecord: Int = 0,
    val dividendPerShare: Double = 0.0,
    val grossAmount: Double = 0.0,
    val fee: Double = 30.0,
    val netAmount: Double = 0.0,
    val note: String = ""
)

@Serializable
data class StockLedgerData(
    val schemaVersion: Int = 1,
    val appVersion: String = "1.2",
    val exportedAt: String = "",
    val settings: AppSettings = AppSettings(),
    val marketPrices: Map<String, Double> = mapOf("02800" to 23.60),
    val transactions: List<TradeRecord> = emptyList(),
    val dividends: List<DividendRecord> = emptyList()
)
