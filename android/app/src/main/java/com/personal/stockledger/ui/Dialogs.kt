package com.personal.stockledger.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.model.AppSettings
import com.personal.stockledger.model.DividendRecord
import com.personal.stockledger.model.TradeRecord

@Composable
fun TradeEditorDialog(
    initial: TradeRecord?,
    defaultStockCode: String,
    defaultPrice: Double,
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (TradeRecord) -> Unit
) {
    val info0 = FinancialEngine.getStockInfo(initial?.stockCode ?: defaultStockCode, settings.customStocks)
    var type by rememberSaveable { mutableStateOf(initial?.type ?: "BUY") }
    var stockCode by rememberSaveable { mutableStateOf(initial?.stockCode ?: defaultStockCode) }
    var date by rememberSaveable { mutableStateOf(initial?.date ?: FinancialEngine.todayISO()) }
    var lotSizeText by rememberSaveable { mutableStateOf((initial?.lotSize ?: info0.lotSize).toString()) }
    var lotsText by rememberSaveable { mutableStateOf((initial?.lots ?: 1.0).toString()) }
    var priceText by rememberSaveable { mutableStateOf((initial?.price ?: defaultPrice).toString()) }
    var sameDayExempt by rememberSaveable { mutableStateOf(initial?.sameDaySellExemptDeposit ?: false) }
    var feeOverrideText by rememberSaveable { mutableStateOf(initial?.feeOverride?.toString() ?: "") }
    var note by rememberSaveable { mutableStateOf(initial?.note ?: "") }

    val info = FinancialEngine.getStockInfo(stockCode, settings.customStocks)
    val lots = lotsText.toDoubleOrNull() ?: 0.0
    val lotSize = lotSizeText.toIntOrNull() ?: info.lotSize
    val shares = (lots * lotSize).toInt()
    val price = priceText.toDoubleOrNull() ?: 0.0
    val gross = FinancialEngine.round2(shares * price)
    val previewFees = FinancialEngine.calculateTradeFees(
        type = type,
        grossAmount = gross,
        lots = lots,
        isEtf = info.isEtf,
        sameDaySellExemptDeposit = sameDayExempt,
        feeConfig = FinancialEngine.getActiveFeeConfig(settings)
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial != null && initial.id.isNotBlank()) "編輯交易" else "新增股票交易", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = type == "BUY", onClick = { type = "BUY" }, label = { Text("買入 BUY") })
                    FilterChip(selected = type == "SELL", onClick = { type = "SELL" }, label = { Text("賣出 SELL") })
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = stockCode,
                        onValueChange = {
                            stockCode = it
                            val newInfo = FinancialEngine.getStockInfo(it, settings.customStocks)
                            lotSizeText = newInfo.lotSize.toString()
                        },
                        label = { Text("股票代號") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = date,
                        onValueChange = { date = it },
                        label = { Text("日期 YYYY-MM-DD") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = lotsText,
                        onValueChange = { lotsText = it },
                        label = { Text("手數") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = lotSizeText,
                        onValueChange = { lotSizeText = it },
                        label = { Text("每手股數") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text("成交股價 (HK$)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (type == "BUY") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = sameDayExempt, onCheckedChange = { sameDayExempt = it })
                        Text("交收前即日賣出（豁免買入證券存入費）", fontSize = 12.5.sp)
                    }
                }

                OutlinedTextField(
                    value = feeOverrideText,
                    onValueChange = { feeOverrideText = it },
                    label = { Text("手動覆寫總費用（留空自動計算）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("備註") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    "預計：$shares 股 · 貨值 ${fmtHKD(gross)} · 自動總費 ${fmtHKD(previewFees.totalFee)}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.primary,
                    style = TabularStyle
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                if (lots > 0 && price > 0) {
                    val rec = TradeRecord(
                        id = initial?.id?.takeIf { it.isNotBlank() } ?: "tx_${System.currentTimeMillis()}",
                        type = type,
                        stockCode = FinancialEngine.normalizeStockCode(stockCode),
                        date = date.ifBlank { FinancialEngine.todayISO() },
                        lots = lots,
                        lotSize = lotSize,
                        shares = shares,
                        price = price,
                        sameDaySellExemptDeposit = sameDayExempt,
                        brokerPresetAtTrade = settings.brokerPreset,
                        feeOverride = feeOverrideText.toDoubleOrNull(),
                        note = note.trim()
                    )
                    onSave(rec)
                }
            }) { Text("儲存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun DividendEditorDialog(
    initial: DividendRecord?,
    defaultStockCode: String,
    defaultShares: Int,
    settings: AppSettings,
    onDismiss: () -> Unit,
    onSave: (DividendRecord) -> Unit
) {
    val cfg = FinancialEngine.getActiveFeeConfig(settings)
    var stockCode by rememberSaveable { mutableStateOf(initial?.stockCode ?: defaultStockCode) }
    var mode by rememberSaveable { mutableStateOf(initial?.mode ?: "PER_SHARE") }
    var exDate by rememberSaveable { mutableStateOf(initial?.exDate?.ifBlank { FinancialEngine.todayISO() } ?: FinancialEngine.todayISO()) }
    var payDate by rememberSaveable { mutableStateOf(initial?.payDate?.ifBlank { FinancialEngine.todayISO() } ?: FinancialEngine.todayISO()) }
    var sharesText by rememberSaveable { mutableStateOf((initial?.sharesAtRecord?.takeIf { it > 0 } ?: defaultShares.coerceAtLeast(500)).toString()) }
    var dpsText by rememberSaveable { mutableStateOf(initial?.dividendPerShare?.takeIf { it > 0 }?.toString() ?: "") }
    var netDirectText by rememberSaveable { mutableStateOf(initial?.netAmount?.takeIf { it > 0 }?.toString() ?: "") }
    var feeText by rememberSaveable { mutableStateOf((initial?.fee ?: cfg.dividendFeeMin).toString()) }
    var userEditedFee by rememberSaveable { mutableStateOf(initial != null) }
    var note by rememberSaveable { mutableStateOf(initial?.note ?: "") }

    val sh = sharesText.toIntOrNull() ?: 0
    val dps = dpsText.toDoubleOrNull() ?: 0.0
    val autoGross = FinancialEngine.round2(sh * dps)
    if (mode == "PER_SHARE" && !userEditedFee && autoGross > 0) {
        feeText = FinancialEngine.calculateDividendFee(autoGross, cfg).toString()
    }
    val fee = feeText.toDoubleOrNull() ?: 0.0
    val finalGross = if (mode == "PER_SHARE") autoGross else FinancialEngine.round2((netDirectText.toDoubleOrNull() ?: 0.0) + fee)
    val finalNet = if (mode == "PER_SHARE") FinancialEngine.round2((autoGross - fee).coerceAtLeast(0.0)) else (netDirectText.toDoubleOrNull() ?: 0.0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial != null) "編輯派息" else "新增派息紀錄", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = mode == "PER_SHARE", onClick = { mode = "PER_SHARE" }, label = { Text("每股派息") })
                    FilterChip(selected = mode == "NET_DIRECT", onClick = { mode = "NET_DIRECT" }, label = { Text("直接輸入實收") })
                }

                OutlinedTextField(
                    value = stockCode,
                    onValueChange = { stockCode = it },
                    label = { Text("股票代號") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = exDate, onValueChange = { exDate = it }, label = { Text("除淨日") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = payDate, onValueChange = { payDate = it }, label = { Text("派息日") }, singleLine = true, modifier = Modifier.weight(1f))
                }

                if (mode == "PER_SHARE") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = sharesText,
                            onValueChange = { sharesText = it },
                            label = { Text("持股數") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = dpsText,
                            onValueChange = { dpsText = it },
                            label = { Text("每股派息 HK$") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = netDirectText,
                        onValueChange = { netDirectText = it },
                        label = { Text("實收股息總額 (HK$)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = feeText,
                    onValueChange = {
                        userEditedFee = true
                        feeText = it
                    },
                    label = { Text("恒生代收股息費 (HK$)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("備註") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    "總派息 ${fmtHKD(finalGross)} − 費用 ${fmtHKD(fee)} = 實收 ${fmtHKD(finalNet)}",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    style = TabularStyle
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(
                    DividendRecord(
                        id = initial?.id ?: "div_${System.currentTimeMillis()}",
                        stockCode = FinancialEngine.normalizeStockCode(stockCode),
                        exDate = exDate,
                        payDate = payDate,
                        mode = mode,
                        sharesAtRecord = if (mode == "PER_SHARE") sh else 0,
                        dividendPerShare = if (mode == "PER_SHARE") dps else 0.0,
                        grossAmount = finalGross,
                        fee = fee,
                        netAmount = finalNet,
                        note = note.trim()
                    )
                )
            }) { Text("儲存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
fun AddStockDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit
) {
    var code by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("切換 / 加入港股代號") },
        text = {
            OutlinedTextField(
                value = code,
                onValueChange = { code = it },
                label = { Text("例如 00200、00700、03033") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = {
                if (code.isNotBlank()) onAdd(FinancialEngine.normalizeStockCode(code))
            }) { Text("確定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
