package com.personal.stockledger

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import com.personal.stockledger.ocr.StatementOcrHelper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.personal.stockledger.engine.FinancialEngine
import com.personal.stockledger.model.DividendRecord
import com.personal.stockledger.model.TradeRecord
import com.personal.stockledger.ui.*
import com.personal.stockledger.ui.theme.LocalFinanceColors
import com.personal.stockledger.ui.theme.StockLedgerTheme
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {
    private val vm: LedgerViewModel by viewModels()

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val foldingFlow = WindowInfoTracker.getOrCreate(this)
            .windowLayoutInfo(this)
            .map { info -> info.displayFeatures.filterIsInstance<FoldingFeature>().firstOrNull() }

        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            val foldingFeature by foldingFlow.collectAsState(initial = null)
            val isDualPane = windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact ||
                (foldingFeature != null && foldingFeature?.state == FoldingFeature.State.FLAT)

            StockLedgerTheme(
                themeMode = vm.data.settings.themeMode,
                colorSchemePref = vm.data.settings.colorScheme
            ) {
                StockLedgerApp(vm = vm, isDualPane = isDualPane)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockLedgerApp(vm: LedgerViewModel, isDualPane: Boolean) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val summary = vm.currentSummary()

    var editingTrade by remember { mutableStateOf<TradeRecord?>(null) }
    var showTradeDialog by remember { mutableStateOf(false) }
    var editingDiv by remember { mutableStateOf<DividendRecord?>(null) }
    var showDivDialog by remember { mutableStateOf(false) }
    var showAddStockDialog by remember { mutableStateOf(false) }
    var stockMenuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (vm.data.settings.autoRefreshOnLaunch) {
            vm.refreshLiveQuote(silent = true)
        }
    }

    LaunchedEffect(vm.statusMessage) {
        vm.statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearStatusMessage()
        }
    }

    // Photo OCR Picker (ML Kit Chinese+Latin)
    val ocrPhotoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            StatementOcrHelper.recognizeFromUri(
                context = context,
                uri = it,
                onResult = { parsed, _ ->
                    val code = parsed.stockCode ?: vm.selectedStockCode
                    val info = FinancialEngine.getStockInfo(code, vm.data.settings.customStocks)
                    val shares = parsed.shares ?: info.lotSize
                    val lots = FinancialEngine.round2(shares.toDouble() / info.lotSize).coerceAtLeast(0.1)
                    editingTrade = TradeRecord(
                        id = "",
                        type = parsed.type,
                        stockCode = code,
                        date = parsed.date,
                        lots = lots,
                        lotSize = info.lotSize,
                        shares = shares,
                        price = parsed.price ?: summary.livePrice,
                        feeOverride = parsed.fee,
                        note = "單據相片 OCR 識別"
                    )
                    showTradeDialog = true
                },
                onError = { err ->
                    vm.statusMessage = "OCR 識別失敗：$err"
                }
            )
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    // Cantonese Voice Recognition Launcher
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) {
                val parsed = FinancialEngine.parseCantoneseVoiceInput(spoken)
                val code = parsed.stockCode ?: vm.selectedStockCode
                val info = FinancialEngine.getStockInfo(code, vm.data.settings.customStocks)
                val lots = parsed.lots ?: 1.0
                editingTrade = TradeRecord(
                    id = "",
                    type = parsed.type ?: "BUY",
                    stockCode = code,
                    date = parsed.date,
                    lots = lots,
                    lotSize = info.lotSize,
                    shares = (lots * info.lotSize).toInt(),
                    price = parsed.price ?: summary.livePrice,
                    note = "語音：$spoken"
                )
                showTradeDialog = true
            }
        }
    }

    fun launchCantoneseVoice() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-HK")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "請講出交易，例如：今日買咗 2800 兩手 22個半")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            editingTrade = null
            showTradeDialog = true
        }
    }

    // SAF JSON Export / Import & CSV Export
    val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let {
            context.contentResolver.openOutputStream(it)?.use { out ->
                out.write(vm.exportJson().toByteArray(Charsets.UTF_8))
            }
        }
    }
    val exportCsvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri?.let {
            context.contentResolver.openOutputStream(it)?.use { out ->
                out.write(vm.exportCsv().toByteArray(Charsets.UTF_8))
            }
        }
    }
    val importJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            context.contentResolver.openInputStream(it)?.use { inp ->
                val raw = inp.bufferedReader(Charsets.UTF_8).readText()
                vm.importJson(raw, vm.pendingImportMode)
            }
        }
    }

    val navItems = listOf(
        Triple(0, "總覽", Icons.Default.Dashboard),
        Triple(1, "模擬", Icons.Default.Calculate),
        Triple(2, "紀錄", Icons.Default.ReceiptLong),
        Triple(3, "設定", Icons.Default.Settings)
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("股帳通 v1.2", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        Box {
                            AssistChip(
                                onClick = { stockMenuExpanded = true },
                                label = { Text("${summary.stockCode} ${summary.stockInfo.name}", fontSize = 12.sp) }
                            )
                            DropdownMenu(expanded = stockMenuExpanded, onDismissRequest = { stockMenuExpanded = false }) {
                                vm.getTrackedStockCodes().forEach { code ->
                                    val info = FinancialEngine.getStockInfo(code, vm.data.settings.customStocks)
                                    DropdownMenuItem(
                                        text = { Text("$code ${info.name}") },
                                        onClick = {
                                            vm.selectStock(code)
                                            stockMenuExpanded = false
                                        }
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("+ 加入其他港股代號") },
                                    onClick = {
                                        stockMenuExpanded = false
                                        showAddStockDialog = true
                                    }
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { ocrPhotoLauncher.launch("image/*") }) {
                        Icon(Icons.Default.DocumentScanner, contentDescription = "單據相片 OCR 識別")
                    }
                    IconButton(onClick = { launchCantoneseVoice() }) {
                        Icon(Icons.Default.Mic, contentDescription = "廣東話語音記帳")
                    }
                    IconButton(onClick = {
                        editingTrade = null
                        showTradeDialog = true
                    }) {
                        Icon(Icons.Default.AddCircle, contentDescription = "新增交易")
                    }
                }
            )
        },
        bottomBar = {
            if (!isDualPane) {
                NavigationBar {
                    navItems.forEach { (idx, label, icon) ->
                        NavigationBarItem(
                            selected = vm.selectedTab == idx,
                            onClick = { vm.selectedTab = idx },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isDualPane) {
                NavigationRail(
                    header = {
                        FloatingActionButton(
                            onClick = { launchCantoneseVoice() },
                            containerColor = MaterialTheme.colorScheme.secondary
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = "廣東話語音記帳")
                        }
                    }
                ) {
                    navItems.forEach { (idx, label, icon) ->
                        NavigationRailItem(
                            selected = vm.selectedTab == idx,
                            onClick = { vm.selectedTab = idx },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) }
                        )
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                when (vm.selectedTab) {
                    0 -> DashboardScreen(
                        vm = vm,
                        isDualPane = isDualPane,
                        onAddTrade = { editingTrade = null; showTradeDialog = true },
                        onAddDiv = { editingDiv = null; showDivDialog = true }
                    )
                    1 -> SimulatorScreen(vm = vm, isDualPane = isDualPane)
                    2 -> HistoryScreen(
                        vm = vm,
                        onEditTrade = { editingTrade = it; showTradeDialog = true },
                        onEditDiv = { editingDiv = it; showDivDialog = true },
                        onAddTrade = { editingTrade = null; showTradeDialog = true },
                        onAddDiv = { editingDiv = null; showDivDialog = true }
                    )
                    3 -> SettingsScreen(
                        vm = vm,
                        onRequestNotifPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onExportJson = { exportJsonLauncher.launch("StockLedger-backup-${FinancialEngine.todayISO().replace("-", "")}.json") },
                        onExportCsv = { exportCsvLauncher.launch("StockLedger-report-${FinancialEngine.todayISO().replace("-", "")}.csv") },
                        onImportJson = { mode ->
                            vm.pendingImportMode = mode
                            importJsonLauncher.launch(arrayOf("application/json", "*/*"))
                        }
                    )
                }
            }
        }
    }

    if (showTradeDialog) {
        TradeEditorDialog(
            initial = editingTrade,
            defaultStockCode = vm.selectedStockCode,
            defaultPrice = summary.livePrice,
            settings = vm.data.settings,
            onDismiss = { showTradeDialog = false },
            onSave = {
                vm.upsertTrade(it)
                showTradeDialog = false
            }
        )
    }

    if (showDivDialog) {
        DividendEditorDialog(
            initial = editingDiv,
            defaultStockCode = vm.selectedStockCode,
            defaultShares = summary.currentShares,
            settings = vm.data.settings,
            onDismiss = { showDivDialog = false },
            onSave = {
                vm.upsertDividend(it)
                showDivDialog = false
            }
        )
    }

    if (showAddStockDialog) {
        AddStockDialog(
            onDismiss = { showAddStockDialog = false },
            onAdd = {
                vm.selectStock(it)
                showAddStockDialog = false
            }
        )
    }
}

@Composable
private fun DashboardScreen(
    vm: LedgerViewModel,
    isDualPane: Boolean,
    onAddTrade: () -> Unit,
    onAddDiv: () -> Unit
) {
    val summary = vm.currentSummary()
    val divReminder = FinancialEngine.getTrackerDividendReminder()
    val finColors = LocalFinanceColors.current

    if (isDualPane) {
        // Galaxy Z Fold 7 unfolded / Tablet Master-Detail layout
        Row(
            modifier = Modifier.fillMaxSize().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (vm.hasSampleData()) {
                    SampleDataBanner(onClear = { vm.clearAllData() })
                }
                if (summary.stockCode == "02800" && divReminder.active) {
                    DividendReminderCard(divReminder.period, divReminder.message, onAddDiv)
                }
                HeroOverviewCard(
                    summary = summary,
                    liveQuote = vm.currentLiveQuote(),
                    isRefreshing = vm.isRefreshingQuote,
                    onRefreshQuote = { vm.refreshLiveQuote(false) },
                    onResetToLiveQuote = { vm.resetToLiveQuote() },
                    onStepPrice = { vm.stepLivePrice(it) },
                    onPriceChange = { vm.updateLivePrice(it) }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onAddTrade, modifier = Modifier.weight(1f)) { Text("+ 新增交易") }
                    OutlinedButton(onClick = onAddDiv, modifier = Modifier.weight(1f)) { Text("+ 記錄派息") }
                }
                BreakEvenSliderCard(
                    summary = summary,
                    extraMonths = vm.extraHoldMonths,
                    onExtraMonthsChange = { vm.extraHoldMonths = it }
                )
                DailyPnlChartCard(stockCode = summary.stockCode, pnlHistory = vm.data.pnlHistory)
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                HistoryTrendCard(
                    summary = summary,
                    historyCache = vm.currentHistoryCache(),
                    rangeMode = vm.histRange,
                    showMA20 = vm.showMA20,
                    showMA50 = vm.showMA50,
                    customStart = vm.histCustomStart,
                    customEnd = vm.histCustomEnd,
                    onRangeChange = { vm.histRange = it },
                    onToggleMA20 = { vm.showMA20 = it },
                    onToggleMA50 = { vm.showMA50 = it },
                    onCustomStartChange = { vm.histCustomStart = it },
                    onCustomEndChange = { vm.histCustomEnd = it }
                )
                CostBreakdownCard(summary = summary)
                TargetLadderCard(summary = summary)
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (vm.hasSampleData()) {
                SampleDataBanner(onClear = { vm.clearAllData() })
            }
            if (summary.stockCode == "02800" && divReminder.active) {
                DividendReminderCard(divReminder.period, divReminder.message, onAddDiv)
            }
            HeroOverviewCard(
                summary = summary,
                liveQuote = vm.currentLiveQuote(),
                isRefreshing = vm.isRefreshingQuote,
                onRefreshQuote = { vm.refreshLiveQuote(false) },
                onResetToLiveQuote = { vm.resetToLiveQuote() },
                onStepPrice = { vm.stepLivePrice(it) },
                onPriceChange = { vm.updateLivePrice(it) }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAddTrade, modifier = Modifier.weight(1f)) { Text("+ 新增交易") }
                OutlinedButton(onClick = onAddDiv, modifier = Modifier.weight(1f)) { Text("+ 記錄派息") }
            }
            HistoryTrendCard(
                summary = summary,
                historyCache = vm.currentHistoryCache(),
                rangeMode = vm.histRange,
                showMA20 = vm.showMA20,
                showMA50 = vm.showMA50,
                customStart = vm.histCustomStart,
                customEnd = vm.histCustomEnd,
                onRangeChange = { vm.histRange = it },
                onToggleMA20 = { vm.showMA20 = it },
                onToggleMA50 = { vm.showMA50 = it },
                onCustomStartChange = { vm.histCustomStart = it },
                onCustomEndChange = { vm.histCustomEnd = it }
            )
            CostBreakdownCard(summary = summary)
            BreakEvenSliderCard(
                summary = summary,
                extraMonths = vm.extraHoldMonths,
                onExtraMonthsChange = { vm.extraHoldMonths = it }
            )
            DailyPnlChartCard(stockCode = summary.stockCode, pnlHistory = vm.data.pnlHistory)
            TargetLadderCard(summary = summary)
        }
    }
}

@Composable
private fun SampleDataBanner(onClear: () -> Unit) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("目前載入了 02800 範例資料，試用完可一鍵清空。", fontSize = 12.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("清空範例", fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun DividendReminderCard(period: String, message: String, onAddDiv: () -> Unit) {
    val finColors = LocalFinanceColors.current
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = finColors.goldContainer)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("📅 02800 派息提示：$period", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            Text(message, fontSize = 12.sp)
            TextButton(onClick = onAddDiv, contentPadding = PaddingValues(0.dp)) {
                Text("立即記錄派息 →", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SimulatorScreen(vm: LedgerViewModel, isDualPane: Boolean) {
    val summary = vm.currentSummary()
    if (isDualPane) {
        Row(modifier = Modifier.fillMaxSize().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                AveragingDownCard(
                    summary = summary,
                    addLotsText = vm.simAddLotsText,
                    addPriceText = vm.simAddPriceText,
                    onLotsChange = { vm.simAddLotsText = it },
                    onPriceChange = { vm.simAddPriceText = it }
                )
            }
            Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                TargetLadderCard(summary = summary)
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AveragingDownCard(
                summary = summary,
                addLotsText = vm.simAddLotsText,
                addPriceText = vm.simAddPriceText,
                onLotsChange = { vm.simAddLotsText = it },
                onPriceChange = { vm.simAddPriceText = it }
            )
            TargetLadderCard(summary = summary)
        }
    }
}

@Composable
private fun HistoryScreen(
    vm: LedgerViewModel,
    onEditTrade: (TradeRecord) -> Unit,
    onEditDiv: (DividendRecord) -> Unit,
    onAddTrade: () -> Unit,
    onAddDiv: () -> Unit
) {
    val activeCfg = FinancialEngine.getActiveFeeConfig(vm.data.settings)
    val q = vm.historySearch.trim().lowercase()

    data class Entry(val date: String, val kind: String, val tx: TradeRecord? = null, val div: DividendRecord? = null)
    val allEntries = buildList {
        vm.data.transactions.forEach { add(Entry(it.date, it.type, tx = it)) }
        vm.data.dividends.forEach { add(Entry(it.payDate.ifBlank { it.exDate }, "DIV", div = it)) }
    }.sortedByDescending { it.date }.filter { e ->
        val filterOk = vm.historyFilter == "ALL" || e.kind == vm.historyFilter
        val hay = "${e.tx?.stockCode ?: e.div?.stockCode} ${e.date} ${e.tx?.note ?: e.div?.note}".lowercase()
        filterOk && (q.isEmpty() || hay.contains(q))
    }

    Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = vm.historySearch,
            onValueChange = { vm.historySearch = it },
            label = { Text("搜尋代號、日期或備註") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("ALL" to "全部", "BUY" to "買入", "SELL" to "賣出", "DIV" to "派息").forEach { (k, label) ->
                FilterChip(selected = vm.historyFilter == k, onClick = { vm.historyFilter = k }, label = { Text(label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onAddTrade, modifier = Modifier.weight(1f)) { Text("+ 新增交易") }
            OutlinedButton(onClick = onAddDiv, modifier = Modifier.weight(1f)) { Text("+ 新增派息") }
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
            items(allEntries) { entry ->
                entry.tx?.let { tx ->
                    val info = FinancialEngine.getStockInfo(tx.stockCode, vm.data.settings.customStocks)
                    val gross = FinancialEngine.round2(tx.shares * tx.price)
                    val fees = FinancialEngine.calculateTradeFees(tx.type, gross, tx.lots, info.isEtf, tx.sameDaySellExemptDeposit, activeCfg)
                    TimelineItemTrade(
                        tx = tx,
                        stockName = info.name,
                        totalFee = tx.feeOverride ?: fees.totalFee,
                        onEdit = { onEditTrade(tx) },
                        onDelete = { vm.deleteTrade(tx.id) }
                    )
                }
                entry.div?.let { div ->
                    val info = FinancialEngine.getStockInfo(div.stockCode, vm.data.settings.customStocks)
                    TimelineItemDividend(
                        div = div,
                        stockName = info.name,
                        onEdit = { onEditDiv(div) },
                        onDelete = { vm.deleteDividend(div.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    vm: LedgerViewModel,
    onRequestNotifPermission: () -> Unit,
    onExportJson: () -> Unit,
    onExportCsv: () -> Unit,
    onImportJson: (String) -> Unit
) {
    val s = vm.data.settings
    var targetPriceInput by remember(s.alertTargetPrice) { mutableStateOf(s.alertTargetPrice?.toString() ?: "") }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("即時報價與到價背景通知（WorkManager）", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("啟動 App 時自動刷新即時股價", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = s.autoRefreshOnLaunch,
                        onCheckedChange = { checked -> vm.updateSettings { it.copy(autoRefreshOnLaunch = checked) } }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("升穿動態平手價背景通知提醒", fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Switch(
                        checked = s.alertBreakEven,
                        onCheckedChange = { checked ->
                            if (checked) onRequestNotifPermission()
                            vm.updateSettings { it.copy(alertBreakEven = checked) }
                        }
                    )
                }
                OutlinedTextField(
                    value = targetPriceInput,
                    onValueChange = { targetPriceInput = it },
                    label = { Text("自訂目標價提醒（HK$，留空則停用）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onRequestNotifPermission()
                            val tp = targetPriceInput.toDoubleOrNull()?.takeIf { it > 0.0 }
                            vm.updateSettings { it.copy(alertTargetPrice = tp) }
                            vm.statusMessage = if (tp != null) "已啟用背景目標價提醒：HK$$tp" else "已更新背景提醒設定"
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("套用背景提醒") }
                    OutlinedButton(
                        onClick = {
                            onRequestNotifPermission()
                            vm.sendTestAlertNotification()
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("測試通知") }
                }
            }
        }
        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("券商收費預設（恒生銀行港股標準）", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                listOf(
                    "HSB_PRESTIGE" to "恒生優越理財（存入費 $2.5/手 · 存倉費 $15/月）",
                    "HSB_GENERAL" to "恒生一般客戶（存入費 $5.0/手 · 存倉費 $25/月）",
                    "CUSTOM" to "自訂券商費率"
                ).forEach { (key, label) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = s.brokerPreset == key, onClick = {
                            vm.updateSettings { it.copy(brokerPreset = key) }
                        })
                        Text(label, fontSize = 13.sp)
                    }
                }
                if (s.brokerPreset == "CUSTOM") {
                    val cfg = s.customFeeConfig
                    var commRate by remember(cfg) { mutableStateOf((cfg.commissionRate * 100).toString()) }
                    var commMin by remember(cfg) { mutableStateOf(cfg.commissionMin.toString()) }
                    var depLot by remember(cfg) { mutableStateOf(cfg.depositFeePerLot.toString()) }
                    var custody by remember(cfg) { mutableStateOf(cfg.monthlyCustodyFee.toString()) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = commRate,
                            onValueChange = { commRate = it },
                            label = { Text("佣金 (%)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = commMin,
                            onValueChange = { commMin = it },
                            label = { Text("最低佣金 ($)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = depLot,
                            onValueChange = { depLot = it },
                            label = { Text("存入費 ($/手)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = custody,
                            onValueChange = { custody = it },
                            label = { Text("存倉費 ($/月)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(onClick = {
                        vm.updateSettings { st ->
                            st.copy(
                                customFeeConfig = st.customFeeConfig.copy(
                                    commissionRate = (commRate.toDoubleOrNull() ?: 0.25) / 100.0,
                                    commissionMin = commMin.toDoubleOrNull() ?: 100.0,
                                    depositFeePerLot = depLot.toDoubleOrNull() ?: 2.5,
                                    monthlyCustodyFee = custody.toDoubleOrNull() ?: 15.0
                                )
                            )
                        }
                    }) { Text("套用自訂費率") }
                }
            }
        }

        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("外觀與香港顏色習慣", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("SYSTEM" to "跟隨系統", "LIGHT" to "淺色", "DARK" to "深色").forEach { (k, label) ->
                        FilterChip(selected = s.themeMode == k, onClick = { vm.updateSettings { it.copy(themeMode = k) } }, label = { Text(label) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = s.colorScheme == "GREEN_UP_RED_DOWN",
                        onClick = { vm.updateSettings { it.copy(colorScheme = "GREEN_UP_RED_DOWN") } },
                        label = { Text("升綠跌紅") }
                    )
                    FilterChip(
                        selected = s.colorScheme == "RED_UP_GREEN_DOWN",
                        onClick = { vm.updateSettings { it.copy(colorScheme = "RED_UP_GREEN_DOWN") } },
                        label = { Text("升紅跌綠") }
                    )
                }
            }
        }

        Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("雙端 JSON 同步備份與 CSV 匯出", fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onExportJson, modifier = Modifier.weight(1f)) { Text("匯出 JSON") }
                    OutlinedButton(onClick = onExportCsv, modifier = Modifier.weight(1f)) { Text("匯出 CSV") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onImportJson("MERGE") }, modifier = Modifier.weight(1f)) { Text("合併匯入 JSON") }
                    OutlinedButton(onClick = { onImportJson("OVERWRITE") }, modifier = Modifier.weight(1f)) { Text("覆蓋還原 JSON") }
                }
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.clearAllData() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.weight(1f)
                    ) { Text("清空範例資料") }
                    OutlinedButton(onClick = { vm.loadSampleData() }, modifier = Modifier.weight(1f)) { Text("重載範例") }
                }
            }
        }
    }
}
