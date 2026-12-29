package com.personal.stockledger.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.personal.stockledger.R
import com.personal.stockledger.data.LedgerRepository
import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.network.QuoteService
import java.util.Locale
import java.util.concurrent.TimeUnit

class PriceAlertWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val repo = LedgerRepository(applicationContext)
        val data = repo.load()
        val settings = data.settings
        if (!settings.alertBreakEven && settings.alertTargetPrice == null) {
            return Result.success()
        }

        val code = settings.defaultStockCode.ifBlank { "02800" }
        val fetch = QuoteService.fetchQuoteAndHistory(code)
        val livePrice = fetch.quote?.price ?: return Result.retry()

        val summary = FinancialEngine.computeStockSummary(code, data)
        if (settings.alertBreakEven && summary.currentShares > 0 && livePrice >= summary.breakEvenPrice) {
            sendNotification(
                applicationContext,
                title = "🎉 $code 已升穿平手價！",
                body = String.format(
                    Locale.US,
                    "最新報價 HK$%.2f 已高於動態平手價 HK$%.3f，現時賣出已可回本獲利。",
                    livePrice,
                    summary.breakEvenPrice
                ),
                notificationId = 2801
            )
        }

        val target = settings.alertTargetPrice
        if (target != null && target > 0.0 && livePrice >= target) {
            sendNotification(
                applicationContext,
                title = "🎯 $code 已觸及目標價 HK$${String.format(Locale.US, "%.2f", target)}",
                body = String.format(Locale.US, "最新報價 HK$%.2f（更新：%s）", livePrice, fetch.quote.updatedAt),
                notificationId = 2802
            )
        }

        return Result.success()
    }

    companion object {
        private const val CHANNEL_ID = "stockledger_price_alerts"
        private const val WORK_NAME = "StockLedgerPriceAlertWork"

        fun scheduleOrCancel(context: Context, enabled: Boolean) {
            val wm = WorkManager.getInstance(context)
            if (!enabled) {
                wm.cancelUniqueWork(WORK_NAME)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<PriceAlertWorker>(30, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun sendNotification(context: Context, title: String, body: String, notificationId: Int = 2800) {
            val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel(CHANNEL_ID, "股帳通到價提醒", NotificationManager.IMPORTANCE_HIGH)
                mgr.createNotificationChannel(ch)
            }
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
            mgr.notify(notificationId, notif)
        }
    }
}
