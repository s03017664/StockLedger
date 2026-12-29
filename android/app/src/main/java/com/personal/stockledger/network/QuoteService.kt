package com.personal.stockledger.network

import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.model.LiveQuoteInfo
import com.personal.stockledger.model.PriceHistoryCache
import com.personal.stockledger.model.PricePoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

data class QuoteFetchResult(
    val ok: Boolean,
    val quote: LiveQuoteInfo? = null,
    val history: PriceHistoryCache? = null,
    val error: String? = null
)

object QuoteService {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val timeFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
    private val dateFmt = DateTimeFormatter.ISO_LOCAL_DATE
    private val hkZone = ZoneId.of("Asia/Hong_Kong")

    private fun nowStr(): String = LocalDateTime.now(hkZone).format(timeFmt)

    private fun toYahooSymbol(stockCode: String): String {
        val norm = FinancialEngine.normalizeStockCode(stockCode)
        val num = norm.toIntOrNull() ?: 2800
        return "${num.toString().padStart(4, '0')}.HK"
    }

    suspend fun fetchQuoteAndHistory(stockCode: String): QuoteFetchResult = withContext(Dispatchers.IO) {
        val norm = FinancialEngine.normalizeStockCode(stockCode)

        // 1. Primary: Yahoo Finance (Live Quote + 2Y daily history)
        try {
            val sym = toYahooSymbol(norm)
            val url = "https://query1.finance.yahoo.com/v8/finance/chart/$sym?interval=1d&range=2y"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36")
                .header("Accept", "application/json")
                .build()

            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val root = JSONObject(body)
                    val result = root.optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0)
                    val meta = result?.optJSONObject("meta")
                    if (meta != null) {
                        val price = FinancialEngine.round2(meta.optDouble("regularMarketPrice", 0.0))
                        val prevClose = FinancialEngine.round2(
                            meta.optDouble("chartPreviousClose", meta.optDouble("previousClose", price))
                        )
                        if (price > 0.0) {
                            val change = FinancialEngine.round2(price - prevClose)
                            val changePct = if (prevClose > 0.0) FinancialEngine.round2((change / prevClose) * 100.0) else 0.0

                            val points = mutableListOf<PricePoint>()
                            val tsArr = result.optJSONArray("timestamp")
                            val closeArr = result.optJSONObject("indicators")
                                ?.optJSONArray("quote")
                                ?.optJSONObject(0)
                                ?.optJSONArray("close")

                            if (tsArr != null && closeArr != null) {
                                val n = minOf(tsArr.length(), closeArr.length())
                                for (i in 0 until n) {
                                    if (!closeArr.isNull(i)) {
                                        val c = closeArr.optDouble(i, Double.NaN)
                                        if (!c.isNaN() && c > 0.0) {
                                            val dStr = Instant.ofEpochSecond(tsArr.optLong(i))
                                                .atZone(hkZone)
                                                .toLocalDate()
                                                .format(dateFmt)
                                            points.add(PricePoint(dStr, FinancialEngine.round2(c)))
                                        }
                                    }
                                }
                            }

                            val stamp = nowStr()
                            return@withContext QuoteFetchResult(
                                ok = true,
                                quote = LiveQuoteInfo(price, prevClose, change, changePct, stamp, "Yahoo Finance"),
                                history = if (points.isNotEmpty()) PriceHistoryCache(stamp, points) else null
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Fall through to Tencent backup
        }

        // 2. Fallback: Tencent HK Stock Quote API
        try {
            val url = "https://qt.gtimg.cn/q=hk$norm"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Mozilla/5.0")
                .build()

            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val match = Regex("\"([^\"]+)\"").find(body)
                    val parts = match?.groupValues?.get(1)?.split("~") ?: emptyList()
                    if (parts.size > 32) {
                        val price = FinancialEngine.round2(parts[3].toDoubleOrNull() ?: 0.0)
                        val prevClose = FinancialEngine.round2(parts[4].toDoubleOrNull() ?: price)
                        if (price > 0.0) {
                            val change = FinancialEngine.round2(price - prevClose)
                            val changePct = if (prevClose > 0.0) FinancialEngine.round2((change / prevClose) * 100.0) else 0.0
                            return@withContext QuoteFetchResult(
                                ok = true,
                                quote = LiveQuoteInfo(price, prevClose, change, changePct, nowStr(), "騰訊港股"),
                                history = null
                            )
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Fall through
        }

        QuoteFetchResult(ok = false, error = "未能連接公開港股報價，請檢查網絡或手動輸入股價")
    }
}
