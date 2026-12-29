/**
 * 股帳通 v1.2 (StockLedger) — Web PWA 互動控制器
 * 支援免費即時報價刷新、歷史均價趨勢互動圖表、每日淨盈虧走勢、廣東話語音與單據文字解析
 */

const STORAGE_KEY = 'stockledger_data_v1';

let appData = loadData();
let currentStockCode = appData.settings.defaultStockCode || '02800';
let extraHoldMonths = 0;
let activeView = 'dashboard';
let histRange = '1Y';
let showMA20 = true;
let showMA50 = false;
let isRefreshingQuote = false;
let lastHistoryRenderState = null;

// ---------------- Persistence ----------------
function loadData() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object') {
        const empty = createEmptyData();
        return {
          ...empty,
          ...parsed,
          settings: {
            ...empty.settings,
            ...(parsed.settings || {}),
            customFeeConfig: {
              ...BROKER_PRESETS.HSB_PRESTIGE,
              ...(parsed.settings?.customFeeConfig || {})
            }
          },
          marketPrices: parsed.marketPrices || { '02800': 23.00 },
          liveQuotes: parsed.liveQuotes || {},
          priceHistoryCache: parsed.priceHistoryCache || {},
          pnlHistory: Array.isArray(parsed.pnlHistory) ? parsed.pnlHistory : [],
          transactions: Array.isArray(parsed.transactions) ? parsed.transactions : [],
          dividends: Array.isArray(parsed.dividends) ? parsed.dividends : []
        };
      }
    }
  } catch (e) {
    console.warn('Failed to parse saved data:', e);
  }
  return createSampleData();
}

function saveData() {
  appData.exportedAt = new Date().toISOString();
  appData.appVersion = APP_VERSION;
  localStorage.setItem(STORAGE_KEY, JSON.stringify(appData));
}

// ---------------- Formatting ----------------
function fmtHKD(val, showSign = false) {
  const num = Number(val) || 0;
  const abs = Math.abs(num).toLocaleString('en-HK', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  if (showSign) {
    if (num > 0) return `+HK$${abs}`;
    if (num < 0) return `-HK$${abs}`;
  } else if (num < 0) {
    return `-HK$${abs}`;
  }
  return `HK$${abs}`;
}

function fmtPrice(val) {
  return `HK$${(Number(val) || 0).toFixed(3)}`;
}

function fmtPct(val, showSign = true) {
  const num = Number(val) || 0;
  const sign = showSign && num > 0 ? '+' : '';
  return `${sign}${num.toFixed(2)}%`;
}

function showToast(msg) {
  const el = document.getElementById('toast');
  el.textContent = msg;
  el.classList.add('show');
  clearTimeout(showToast._t);
  showToast._t = setTimeout(() => el.classList.remove('show'), 2800);
}

// ---------------- Live Quote Refresh ----------------
async function refreshLiveQuote(silent = false) {
  if (isRefreshingQuote) return;
  isRefreshingQuote = true;
  const btn = document.getElementById('btnRefreshQuote');
  if (btn) btn.innerHTML = '<span class="spin">🔄</span> 刷新中...';

  const res = await fetchLiveQuoteAndHistory(currentStockCode);
  isRefreshingQuote = false;
  if (btn) btn.innerHTML = '🔄 刷新即時股價';

  if (res.ok && res.quote) {
    appData.liveQuotes[currentStockCode] = res.quote;
    appData.marketPrices[currentStockCode] = res.quote.price;
    if (res.history && res.history.points && res.history.points.length > 0) {
      appData.priceHistoryCache[currentStockCode] = res.history;
    }

    // 記錄當日淨盈虧走勢點
    const summary = computeStockSummary({
      stockCode: currentStockCode,
      transactions: appData.transactions,
      dividends: appData.dividends,
      settings: appData.settings,
      marketPrice: res.quote.price,
      extraHoldMonths: 0
    });
    const today = todayISO();
    const pnlIdx = appData.pnlHistory.findIndex((p) => p.date === today && p.stockCode === currentStockCode);
    const point = { date: today, stockCode: currentStockCode, netPnL: summary.accountTotalPnL, livePrice: res.quote.price };
    if (pnlIdx >= 0) appData.pnlHistory[pnlIdx] = point;
    else appData.pnlHistory.push(point);

    // 檢查到價提醒
    if (appData.settings.alertBreakEven && summary.currentShares > 0 && res.quote.price >= summary.breakEvenPrice) {
      showToast(`🎉 ${currentStockCode} 現價 HK$${res.quote.price} 已升穿平手價 ${fmtPrice(summary.breakEvenPrice)}！`);
    } else if (appData.settings.alertTargetPrice && res.quote.price >= appData.settings.alertTargetPrice) {
      showToast(`🎯 ${currentStockCode} 已觸及自訂目標價 HK$${appData.settings.alertTargetPrice}！`);
    } else if (!silent) {
      showToast(`已更新 ${currentStockCode} 即時報價：HK$${res.quote.price.toFixed(2)}（${res.quote.source}）`);
    }

    saveData();
    renderAll();
  } else if (!silent) {
    showToast(res.error || '刷新失敗，請稍後重試或手動輸入股價');
  }
}

// ---------------- Theme & Color Scheme ----------------
function applyThemeAndColors() {
  const mode = appData.settings.themeMode || 'SYSTEM';
  let resolved = mode.toLowerCase();
  if (mode === 'SYSTEM') {
    resolved = window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }
  document.documentElement.setAttribute('data-theme', resolved);
  document.documentElement.setAttribute('data-color-scheme', appData.settings.colorScheme || 'GREEN_UP_RED_DOWN');
}

function getTrackedStockCodes() {
  const set = new Set(['02800', currentStockCode]);
  (appData.transactions || []).forEach((t) => set.add(normalizeStockCode(t.stockCode)));
  (appData.dividends || []).forEach((d) => set.add(normalizeStockCode(d.stockCode)));
  Object.keys(appData.marketPrices || {}).forEach((c) => set.add(normalizeStockCode(c)));
  return Array.from(set).sort();
}

function renderStockSelector() {
  const sel = document.getElementById('stockSelect');
  const codes = getTrackedStockCodes();
  sel.innerHTML = codes.map((c) => {
    const info = getStockInfo(c, appData.settings.customStocks);
    return `<option value="${c}" ${c === currentStockCode ? 'selected' : ''}>${c} ${info.name}</option>`;
  }).join('');
}

// ---------------- Main Render ----------------
function renderAll() {
  applyThemeAndColors();
  renderStockSelector();

  const stockInfo = getStockInfo(currentStockCode, appData.settings.customStocks);
  const savedMarketPrice = appData.marketPrices[currentStockCode];
  const liveQuote = appData.liveQuotes?.[currentStockCode] || null;
  const summary = computeStockSummary({
    stockCode: currentStockCode,
    transactions: appData.transactions,
    dividends: appData.dividends,
    settings: appData.settings,
    marketPrice: savedMarketPrice,
    extraHoldMonths
  });

  // Badges
  document.getElementById('stockTypeBadge').textContent = stockInfo.isEtf
    ? `ETF 免印花稅 · ${stockInfo.lotSize}股/手`
    : `港股印花稅 0.1% · ${stockInfo.lotSize}股/手`;
  const presetLabelMap = { HSB_PRESTIGE: '恒生優越理財', HSB_GENERAL: '恒生一般客戶', CUSTOM: '自訂券商' };
  document.getElementById('brokerBadge').textContent = presetLabelMap[appData.settings.brokerPreset] || '恒生優越理財';

  // Sample banner
  const hasSample = (appData.transactions || []).some((t) => String(t.id).startsWith('sample_'))
    || (appData.dividends || []).some((d) => String(d.id).startsWith('sample_'));
  document.getElementById('sampleBanner').style.display = hasSample ? 'flex' : 'none';

  // 02800 Semi-annual Dividend Reminder
  const divRem = getTrackerDividendReminder();
  const remBanner = document.getElementById('dividendReminderBanner');
  if (currentStockCode === '02800' && divRem.active) {
    remBanner.style.display = 'flex';
    document.getElementById('divReminderPeriod').textContent = divRem.period;
    document.getElementById('divReminderMsg').textContent = divRem.message;
  } else {
    remBanner.style.display = 'none';
  }

  // Hero Card
  document.getElementById('heroStockTitle').textContent = `${summary.stockCode} ${summary.stockInfo.name}`;
  document.getElementById('heroNetCashOut').textContent = fmtHKD(summary.liveNetCashOut);
  const pill = document.getElementById('heroUnrealizedPill');
  pill.textContent = `現時帳面淨盈虧 ${fmtHKD(summary.unrealizedNetPnL, true)} (${fmtPct(summary.unrealizedNetPnLPct)})`;
  pill.className = `pill num ${summary.unrealizedNetPnL >= 0 ? 'pill-gain' : 'pill-loss'}`;
  document.getElementById('heroHoldingInfo').textContent =
    `持倉 ${summary.currentShares.toLocaleString()} 股 (${summary.currentLots} 手) · 均價 ${fmtPrice(summary.avgBuyPrice)}`;

  // Live quote meta & reset simulated price button
  const quoteBadge = document.getElementById('liveQuoteBadge');
  const quoteTime = document.getElementById('liveQuoteTimestamp');
  const resetBtn = document.getElementById('btnResetLivePrice');
  if (liveQuote && liveQuote.price > 0) {
    const chgSign = liveQuote.change > 0 ? '+' : '';
    quoteBadge.textContent = `今日升跌：${chgSign}${liveQuote.change.toFixed(2)} (${fmtPct(liveQuote.changePct)}) · 真實報價 HK$${liveQuote.price.toFixed(2)}`;
    quoteTime.textContent = `更新：${liveQuote.updatedAt} (${liveQuote.source || '公開報價'})`;
    const isSimulating = Math.abs((summary.livePrice || 0) - liveQuote.price) > 0.004;
    resetBtn.style.display = isSimulating ? 'inline-block' : 'none';
  } else {
    quoteBadge.textContent = '今日升跌：按右上「刷新即時股價」抓取最新港股報價';
    quoteTime.textContent = '';
    resetBtn.style.display = 'none';
  }

  const liveInput = document.getElementById('livePriceInput');
  if (document.activeElement !== liveInput) {
    liveInput.value = summary.livePrice ? summary.livePrice.toFixed(2) : '';
  }
  document.getElementById('heroMarketValueSub').textContent =
    `總市值 ${fmtHKD(summary.marketValue)} · 賣出費 ${fmtHKD(summary.estLiveSellFees.totalFee)}`;

  // KPIs
  document.getElementById('kpiBreakEven').textContent = summary.currentShares > 0 ? fmtPrice(summary.breakEvenPrice) : '已清倉';
  if (summary.currentShares > 0) {
    const needUp = summary.diffFromLivePrice > 0;
    document.getElementById('kpiBreakEvenDiff').textContent = needUp
      ? `需較現價升 ${fmtHKD(summary.diffFromLivePrice)} (${fmtPct(summary.diffFromLivePct)})`
      : `現價已高於打和價 ${fmtHKD(Math.abs(summary.diffFromLivePrice))} (${fmtPct(Math.abs(summary.diffFromLivePct), false)})`;
  } else {
    document.getElementById('kpiBreakEvenDiff').textContent = '目前無持倉';
  }

  const accEl = document.getElementById('kpiAccountTotal');
  accEl.textContent = fmtHKD(summary.accountTotalPnL, true);
  let gainCol = '#6ee7b7', lossCol = '#fca5a5';
  if (appData.settings.colorScheme === 'RED_UP_GREEN_DOWN') { gainCol = '#fca5a5'; lossCol = '#6ee7b7'; }
  accEl.style.color = summary.accountTotalPnL >= 0 ? gainCol : lossCol;
  document.getElementById('kpiRealizedSub').textContent = `已實現 ${fmtHKD(summary.realizedPnL, true)} (${fmtPct(summary.accountTotalPnLPct)})`;

  document.getElementById('kpiNetDiv').textContent = fmtHKD(summary.totalNetDividends);
  document.getElementById('kpiDivFeeSub').textContent = `總派息 ${fmtHKD(summary.totalGrossDividends)} · 代收費 ${fmtHKD(summary.totalDividendFees)}`;

  document.getElementById('kpiCustody').textContent = fmtHKD(summary.totalCustodyFee);
  document.getElementById('kpiCustodyMonths').textContent =
    `${summary.accruedCustodyMonths} 個月${summary.simExtraMonths > 0 ? ` + 模擬 ${summary.simExtraMonths} 個月` : ''} × ${fmtHKD(summary.feeConfig.monthlyCustodyFee)}/月`;

  // History Chart & High/Low Analysis
  renderHistoryAnalysis(summary);

  // Cost Breakdown & Break-Even Slider
  renderCostBreakdown(summary);
  document.getElementById('simBreakEvenBig').textContent = summary.currentShares > 0 ? fmtPrice(summary.breakEvenPrice) : '目前無持倉';
  document.getElementById('simBreakEvenVsAvg').textContent = summary.currentShares > 0
    ? `較平均買入價 (${fmtPrice(summary.avgBuyPrice)}) 需升 ${fmtHKD(summary.diffFromAvgBuy, true)} (${fmtPct(summary.diffFromAvgBuyPct)})`
    : '新增買入交易後自動計算';
  document.getElementById('simBreakEvenVsLive').textContent = summary.currentShares > 0
    ? (summary.diffFromLivePrice > 0
        ? `較現時市價 (${fmtPrice(summary.livePrice)}) 需升 ${fmtHKD(summary.diffFromLivePrice)} (${fmtPct(summary.diffFromLivePct)}) 先唔蝕`
        : `現時市價已高於平手價 ${fmtHKD(Math.abs(summary.diffFromLivePrice))} (${fmtPct(Math.abs(summary.diffFromLivePct), false)})`)
    : '';
  document.getElementById('extraMonthsLabel').textContent = extraHoldMonths;
  document.getElementById('extraCustodyCostLabel').textContent = `+${fmtHKD(summary.simulatedExtraCustodyFee)} 存倉費`;

  // Daily P&L Chart
  renderPnlChart();

  // Target Ladder & Simulator
  renderTargetLadder(summary);
  document.getElementById('simLotSizeHint').textContent = summary.stockInfo.lotSize;
  renderAveragingDown(summary);

  // Timeline & Settings
  renderTimeline();
  syncSettingsUI();
}

// ---------------- Interactive Historical Price Chart ----------------
function renderHistoryAnalysis(summary) {
  document.getElementById('histStockLabel').textContent = `${summary.stockCode} ${summary.stockInfo.name}`;
  const cache = appData.priceHistoryCache?.[currentStockCode];
  const subEl = document.getElementById('histUpdatedSub');

  if (!cache || !cache.points || cache.points.length < 2) {
    subEl.textContent = '尚未有歷史日線快取，請按「刷新即時股價」自動載入最近 2 年日線。';
    ['histHighVal', 'histLowVal', 'histAvgVal'].forEach((id) => { document.getElementById(id).textContent = '--'; });
    ['histHighDate', 'histLowDate', 'histVsAvgSub'].forEach((id) => { document.getElementById(id).textContent = '--'; });
    document.getElementById('histPercentileText').textContent = '現價區間分位：--';
    const canvas = document.getElementById('historyChartCanvas');
    const ctx = canvas.getContext('2d');
    ctx.clearRect(0, 0, canvas.width, canvas.height);
    lastHistoryRenderState = null;
    return;
  }

  subEl.textContent = `日線快取更新：${cache.updatedAt} · 共 ${cache.points.length} 個交易日`;
  const customStart = document.getElementById('histCustomStart').value;
  const customEnd = document.getElementById('histCustomEnd').value;
  const analysis = analyzeHistoryRange(cache.points, histRange, customStart, customEnd, summary.livePrice);
  if (!analysis) return;

  document.getElementById('histHighVal').textContent = `HK$${analysis.high.toFixed(2)}`;
  document.getElementById('histHighDate').textContent = analysis.highDate;
  document.getElementById('histLowVal').textContent = `HK$${analysis.low.toFixed(2)}`;
  document.getElementById('histLowDate').textContent = analysis.lowDate;
  document.getElementById('histAvgVal').textContent = `HK$${analysis.avgPrice.toFixed(2)}`;
  const vsAvgPct = analysis.avgPrice > 0 ? ((analysis.refPrice - analysis.avgPrice) / analysis.avgPrice) * 100 : 0;
  document.getElementById('histVsAvgSub').textContent = `現價較均價 ${fmtPct(vsAvgPct)}`;

  const rangeTextMap = { '6M': '近 6 個月', '1Y': '近 1 年', '2Y': '近 2 年', CUSTOM: '自訂區間' };
  document.getElementById('histPercentileText').textContent =
    `現價 HK$${analysis.refPrice.toFixed(2)} 處於${rangeTextMap[histRange] || '區間'} ${analysis.percentile}% 位置`;
  document.getElementById('histZoneBadge').textContent = analysis.zoneLabel;
  document.getElementById('histPercentileMarker').style.left = `${analysis.percentile}%`;
  document.getElementById('histBarMin').textContent = `低位 HK$${analysis.low.toFixed(2)}`;
  document.getElementById('histBarMax').textContent = `高位 HK$${analysis.high.toFixed(2)}`;

  drawHistoryCanvas(analysis, summary);
}

function drawHistoryCanvas(analysis, summary) {
  const canvas = document.getElementById('historyChartCanvas');
  const dpr = window.devicePixelRatio || 1;
  const rect = canvas.getBoundingClientRect();
  if (rect.width <= 0) return;
  canvas.width = Math.round(rect.width * dpr);
  canvas.height = Math.round(rect.height * dpr);
  const ctx = canvas.getContext('2d');
  ctx.scale(dpr, dpr);

  const W = rect.width;
  const H = rect.height;
  const pad = { top: 18, right: 56, bottom: 26, left: 12 };
  const plotW = W - pad.left - pad.right;
  const plotH = H - pad.top - pad.bottom;

  const pts = analysis.points;
  const vals = pts.map((p) => p.close);
  if (summary.currentShares > 0 && summary.avgBuyPrice > 0) vals.push(summary.avgBuyPrice);
  if (summary.currentShares > 0 && summary.breakEvenPrice > 0) vals.push(summary.breakEvenPrice);
  const minV = Math.min(...vals) * 0.985;
  const maxV = Math.max(...vals) * 1.015;
  const spanV = Math.max(0.01, maxV - minV);

  const xOf = (i) => pad.left + (i / Math.max(1, pts.length - 1)) * plotW;
  const yOf = (v) => pad.top + ((maxV - v) / spanV) * plotH;

  const isDark = document.documentElement.getAttribute('data-theme') === 'dark';
  const gridCol = isDark ? 'rgba(255,255,255,0.08)' : 'rgba(15,29,51,0.08)';
  const textCol = isDark ? '#93a7c4' : '#5a6b84';

  // Horizontal Grid + Y Axis Labels
  ctx.font = '11px -apple-system, sans-serif';
  ctx.fillStyle = textCol;
  ctx.strokeStyle = gridCol;
  ctx.lineWidth = 1;
  for (let i = 0; i <= 4; i++) {
    const v = minV + (spanV * i) / 4;
    const y = yOf(v);
    ctx.beginPath();
    ctx.moveTo(pad.left, y);
    ctx.lineTo(W - pad.right, y);
    ctx.stroke();
    ctx.fillText(v.toFixed(2), W - pad.right + 6, y + 4);
  }

  // Area Fill under Close Line
  const grad = ctx.createLinearGradient(0, pad.top, 0, H - pad.bottom);
  grad.addColorStop(0, 'rgba(59, 130, 246, 0.28)');
  grad.addColorStop(1, 'rgba(59, 130, 246, 0.01)');
  ctx.beginPath();
  pts.forEach((p, i) => {
    const x = xOf(i), y = yOf(p.close);
    if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
  });
  ctx.lineTo(xOf(pts.length - 1), H - pad.bottom);
  ctx.lineTo(xOf(0), H - pad.bottom);
  ctx.closePath();
  ctx.fillStyle = grad;
  ctx.fill();

  // Close Price Line
  ctx.beginPath();
  ctx.strokeStyle = '#3b82f6';
  ctx.lineWidth = 2;
  pts.forEach((p, i) => {
    const x = xOf(i), y = yOf(p.close);
    if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
  });
  ctx.stroke();

  // MA20 & MA50
  const drawMA = (key, color) => {
    ctx.beginPath();
    ctx.strokeStyle = color;
    ctx.lineWidth = 1.4;
    let started = false;
    pts.forEach((p, i) => {
      if (p[key] == null) return;
      const x = xOf(i), y = yOf(p[key]);
      if (!started) { ctx.moveTo(x, y); started = true; } else ctx.lineTo(x, y);
    });
    ctx.stroke();
  };
  if (showMA20) drawMA('ma20', '#f59e0b');
  if (showMA50) drawMA('ma50', '#06b6d4');

  // Helper for Horizontal Reference Lines
  const drawRefLine = (val, color, dashed, label) => {
    if (!val || val <= 0) return;
    const y = yOf(val);
    ctx.save();
    ctx.strokeStyle = color;
    ctx.lineWidth = 1.4;
    if (dashed) ctx.setLineDash([5, 4]);
    ctx.beginPath();
    ctx.moveTo(pad.left, y);
    ctx.lineTo(W - pad.right, y);
    ctx.stroke();
    ctx.setLineDash([]);
    ctx.fillStyle = color;
    ctx.font = 'bold 10.5px -apple-system, sans-serif';
    ctx.fillText(`${label} ${val.toFixed(2)}`, pad.left + 4, Math.max(pad.top + 11, y - 4));
    ctx.restore();
  };

  drawRefLine(analysis.avgPrice, '#a855f7', false, '均價');
  if (summary.currentShares > 0) {
    drawRefLine(summary.avgBuyPrice, '#22c58b', true, '均買');
    drawRefLine(summary.breakEvenPrice, '#f5b700', true, '打和');
  }

  // X Axis Start / Mid / End Dates
  ctx.fillStyle = textCol;
  ctx.font = '10.5px -apple-system, sans-serif';
  ctx.fillText(pts[0].date, pad.left, H - 7);
  const midPt = pts[Math.floor(pts.length / 2)];
  ctx.fillText(midPt.date, pad.left + plotW / 2 - 28, H - 7);
  ctx.fillText(pts[pts.length - 1].date, W - pad.right - 64, H - 7);

  lastHistoryRenderState = { pts, pad, plotW, plotH, xOf, yOf, analysis };
}

// ---------------- Daily Net P&L Trend Canvas ----------------
function renderPnlChart() {
  const canvas = document.getElementById('pnlChartCanvas');
  const dpr = window.devicePixelRatio || 1;
  const rect = canvas.getBoundingClientRect();
  if (rect.width <= 0) return;
  canvas.width = Math.round(rect.width * dpr);
  canvas.height = Math.round(rect.height * dpr);
  const ctx = canvas.getContext('2d');
  ctx.scale(dpr, dpr);

  const W = rect.width;
  const H = rect.height;
  const pts = (appData.pnlHistory || [])
    .filter((p) => normalizeStockCode(p.stockCode) === currentStockCode)
    .sort((a, b) => (a.date < b.date ? -1 : 1));

  const isDark = document.documentElement.getAttribute('data-theme') === 'dark';
  const textCol = isDark ? '#93a7c4' : '#5a6b84';

  if (pts.length < 2) {
    ctx.fillStyle = textCol;
    ctx.font = '12px -apple-system, sans-serif';
    ctx.fillText('刷新報價後將自動累積每日扣費後淨盈虧走勢點', 14, H / 2);
    return;
  }

  const pad = { top: 16, right: 54, bottom: 22, left: 10 };
  const plotW = W - pad.left - pad.right;
  const plotH = H - pad.top - pad.bottom;
  const vals = pts.map((p) => p.netPnL);
  const minV = Math.min(0, ...vals) - 100;
  const maxV = Math.max(0, ...vals) + 100;
  const spanV = Math.max(1, maxV - minV);

  const xOf = (i) => pad.left + (i / Math.max(1, pts.length - 1)) * plotW;
  const yOf = (v) => pad.top + ((maxV - v) / spanV) * plotH;

  // Zero Line
  const y0 = yOf(0);
  ctx.strokeStyle = isDark ? 'rgba(255,255,255,0.2)' : 'rgba(15,29,51,0.2)';
  ctx.setLineDash([4, 4]);
  ctx.beginPath();
  ctx.moveTo(pad.left, y0);
  ctx.lineTo(W - pad.right, y0);
  ctx.stroke();
  ctx.setLineDash([]);

  const lastVal = pts[pts.length - 1].netPnL;
  const isRedUp = appData.settings.colorScheme === 'RED_UP_GREEN_DOWN';
  const strokeCol = lastVal >= 0 ? (isRedUp ? '#ef4444' : '#10b981') : (isRedUp ? '#10b981' : '#ef4444');

  ctx.beginPath();
  ctx.strokeStyle = strokeCol;
  ctx.lineWidth = 2.2;
  pts.forEach((p, i) => {
    const x = xOf(i), y = yOf(p.netPnL);
    if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
  });
  ctx.stroke();

  pts.forEach((p, i) => {
    ctx.beginPath();
    ctx.fillStyle = strokeCol;
    ctx.arc(xOf(i), yOf(p.netPnL), 3, 0, Math.PI * 2);
    ctx.fill();
  });

  ctx.fillStyle = textCol;
  ctx.font = '10.5px -apple-system, sans-serif';
  ctx.fillText(`$${Math.round(maxV)}`, W - pad.right + 5, pad.top + 6);
  ctx.fillText('$0', W - pad.right + 5, y0 + 4);
  ctx.fillText(pts[0].date.slice(5), pad.left, H - 6);
  ctx.fillText(pts[pts.length - 1].date.slice(5), W - pad.right - 34, H - 6);
}

// ---------------- Cost Breakdown, Target Ladder, Averaging Down, Timeline ----------------
function renderCostBreakdown(s) {
  const b = s.openBuyFeeBreakdown;
  const sellF = s.breakEvenSellFees;
  document.getElementById('costBreakdownList').innerHTML = `
    <div class="breakdown-item">
      <div><strong>1. 持倉買入貨值</strong><div class="breakdown-sub">${s.currentShares.toLocaleString()} 股 × 均價 ${fmtPrice(s.avgBuyPrice)}</div></div>
      <div class="breakdown-val num">${fmtHKD(s.openBuyGross)}</div>
    </div>
    <div class="breakdown-item">
      <div><strong>2. 買入總費用</strong><div class="breakdown-sub num">佣金 ${fmtHKD(b.commission)} · 存入費 ${fmtHKD(b.depositFee)} · 證監/港交所/會財局 ${fmtHKD(b.sfcLevy + b.hkexFee + b.afrcLevy)} · 印花稅 ${fmtHKD(b.stampDuty)}</div></div>
      <div class="breakdown-val num">${fmtHKD(s.openBuyFees)}</div>
    </div>
    <div class="breakdown-item">
      <div><strong>3. 累計存倉費（證券保管費）</strong><div class="breakdown-sub num">${s.totalCustodyMonths} 個月 × ${fmtHKD(s.feeConfig.monthlyCustodyFee)}/月</div></div>
      <div class="breakdown-val num">${fmtHKD(s.totalCustodyFee)}</div>
    </div>
    <div class="breakdown-item">
      <div><strong>4. 預計賣出費用（按平手價反推）</strong><div class="breakdown-sub num">賣出佣金 ${fmtHKD(sellF.commission)} · 雜費 ${fmtHKD(sellF.sfcLevy + sellF.hkexFee + sellF.afrcLevy)} · 印花稅 ${fmtHKD(sellF.stampDuty)}</div></div>
      <div class="breakdown-val num">${fmtHKD(sellF.totalFee)}</div>
    </div>
    <div class="breakdown-item">
      <div><strong>5. 累計實收股息（直接扣減總成本）</strong><div class="breakdown-sub num">總派息 ${fmtHKD(s.totalGrossDividends)} − 代收股息費 ${fmtHKD(s.totalDividendFees)}</div></div>
      <div class="breakdown-val num gain">-${fmtHKD(s.totalNetDividends)}</div>
    </div>
    <div class="breakdown-item total">
      <div><strong>平手需收回總賣出毛額</strong><div class="breakdown-sub num">淨投入成本 ${fmtHKD(s.netCostToRecover)} + 預計賣出費 ${fmtHKD(sellF.totalFee)}</div></div>
      <div class="breakdown-val num">${fmtHKD(s.netCostToRecover + sellF.totalFee)}</div>
    </div>
  `;
}

function renderTargetLadder(s) {
  const rows = s.targetLadder.length > 0
    ? s.targetLadder.map((r) => `
      <tr>
        <td><strong>${r.label}</strong></td>
        <td class="text-right num gain">+${fmtHKD(r.targetProfit)}</td>
        <td class="text-right num"><strong>${fmtPrice(r.targetPrice)}</strong></td>
        <td class="text-right num ${r.vsLivePct <= 0 ? 'gain' : 'muted'}">${fmtPct(r.vsLivePct)}</td>
      </tr>
    `).join('')
    : `<tr><td colspan="4" class="muted" style="text-align:center;padding:18px;">目前無持倉，新增買入紀錄後將自動試算目標賣出價</td></tr>`;
  document.getElementById('targetLadderBody').innerHTML = rows;
  document.getElementById('targetLadderBody2').innerHTML = rows;
}

function renderAveragingDown(summary) {
  const lots = parseFloat(document.getElementById('simAddLots').value) || 0;
  const price = parseFloat(document.getElementById('simAddPrice').value) || 0;
  const res = simulateAveragingDown({ summary, addLots: lots, addPrice: price });
  const container = document.getElementById('simCompareResult');
  if (!res) {
    container.innerHTML = `<div class="muted" style="font-size:13px;">請輸入有效的加注手數與股價。</div>`;
    return;
  }
  const beDeltaClass = res.breakEvenDelta <= 0 ? 'gain' : 'loss';
  container.innerHTML = `
    <div class="breakdown-list">
      <div class="breakdown-item"><div><strong>本次加注總支出</strong><div class="breakdown-sub num">${res.addShares.toLocaleString()} 股 · 貨值 ${fmtHKD(res.addGross)} + 買入費 ${fmtHKD(res.addFee)}</div></div><div class="breakdown-val num">${fmtHKD(res.addTotalOutlay)}</div></div>
      <div class="breakdown-item"><div><strong>溝貨後總持倉</strong><div class="breakdown-sub num">由 ${summary.currentShares.toLocaleString()} 股增至 ${res.newShares.toLocaleString()} 股</div></div><div class="breakdown-val num">${res.newLots} 手</div></div>
      <div class="breakdown-item"><div><strong>平均買入價變化</strong><div class="breakdown-sub num">${fmtPrice(summary.avgBuyPrice)} → ${fmtPrice(res.newAvgBuyPrice)}</div></div><div class="breakdown-val num ${res.avgBuyPriceDelta <= 0 ? 'gain' : 'loss'}">${fmtHKD(res.avgBuyPriceDelta, true)}</div></div>
      <div class="breakdown-item total"><div><strong>溝貨後新平手價（打和價）</strong><div class="breakdown-sub num">原本 ${fmtPrice(summary.breakEvenPrice)} → 新打和價 ${fmtPrice(res.newBreakEvenPrice)}</div></div><div class="breakdown-val num ${beDeltaClass}">${fmtHKD(res.breakEvenDelta, true)}</div></div>
    </div>
  `;
}

function renderTimeline() {
  const q = (document.getElementById('historySearch').value || '').trim().toLowerCase();
  const filter = document.getElementById('historyFilter').value;
  const items = [];
  (appData.transactions || []).forEach((tx) => items.push({ kind: tx.type, date: tx.date, stockCode: normalizeStockCode(tx.stockCode), data: tx }));
  (appData.dividends || []).forEach((d) => items.push({ kind: 'DIV', date: d.payDate || d.exDate || '', stockCode: normalizeStockCode(d.stockCode), data: d }));
  items.sort((a, b) => (a.date < b.date ? 1 : a.date > b.date ? -1 : 0));

  const filtered = items.filter((it) => {
    if (filter !== 'ALL' && it.kind !== filter) return false;
    if (q && !`${it.stockCode} ${it.date} ${it.data.note || ''}`.toLowerCase().includes(q)) return false;
    return true;
  });

  const container = document.getElementById('timelineContainer');
  if (filtered.length === 0) {
    container.innerHTML = `<div class="muted" style="text-align:center;padding:28px;">暫無符合條件的交易或派息紀錄。</div>`;
    return;
  }

  const feeConfig = getActiveFeeConfig(appData.settings);
  container.innerHTML = filtered.map((it) => {
    const info = getStockInfo(it.stockCode, appData.settings.customStocks);
    if (it.kind === 'DIV') {
      const d = it.data;
      return `
        <div class="tx-row">
          <div class="tx-left">
            <div class="tx-tag div">派息</div>
            <div>
              <div><strong>${it.stockCode} ${info.name}</strong> <span class="muted" style="font-size:12px;">· 派息日 ${d.payDate || d.exDate}</span></div>
              <div class="breakdown-sub num">總息 ${fmtHKD(d.grossAmount)} − 代收費 ${fmtHKD(d.fee)}${d.note ? ` · ${d.note}` : ''}</div>
            </div>
          </div>
          <div class="tx-right">
            <div class="num gain" style="font-weight:800;font-size:15px;">+${fmtHKD(d.netAmount)}</div>
            <button class="btn btn-sm" onclick="editDividend('${d.id}')">編輯</button>
            <button class="btn btn-danger btn-sm" onclick="deleteDividend('${d.id}')">刪除</button>
          </div>
        </div>`;
    }
    const tx = it.data;
    const gross = round2(tx.shares * tx.price);
    const fees = calculateTradeFees({
      type: tx.type, grossAmount: gross, lots: tx.lots, isEtf: info.isEtf,
      sameDaySellExemptDeposit: tx.sameDaySellExemptDeposit,
      feeConfig: BROKER_PRESETS[tx.brokerPresetAtTrade] || feeConfig
    });
    const totalFee = tx.feeOverride !== null && tx.feeOverride !== undefined ? Number(tx.feeOverride) : fees.totalFee;
    const isBuy = tx.type === 'BUY';
    return `
      <div class="tx-row">
        <div class="tx-left">
          <div class="tx-tag ${isBuy ? 'buy' : 'sell'}">${isBuy ? '買入' : '賣出'}</div>
          <div>
            <div><strong>${it.stockCode} ${info.name}</strong> <span class="muted" style="font-size:12px;">· ${tx.date}</span></div>
            <div class="breakdown-sub num">${tx.lots} 手 (${tx.shares.toLocaleString()} 股) @ HK$${Number(tx.price).toFixed(3)} · 費用 ${fmtHKD(totalFee)}${tx.note ? ` · ${tx.note}` : ''}</div>
          </div>
        </div>
        <div class="tx-right">
          <div class="num" style="font-weight:800;font-size:15px;">${isBuy ? '-' : '+'}${fmtHKD(isBuy ? gross + totalFee : gross - totalFee)}</div>
          <button class="btn btn-sm" onclick="editTrade('${tx.id}')">編輯</button>
          <button class="btn btn-danger btn-sm" onclick="deleteTrade('${tx.id}')">刪除</button>
        </div>
      </div>`;
  }).join('');
}

function syncSettingsUI() {
  const s = appData.settings;
  const cfg = getActiveFeeConfig(s);
  document.getElementById('brokerPresetSelect').value = s.brokerPreset || 'HSB_PRESTIGE';
  document.getElementById('cfgCommRate').value = (cfg.commissionRate * 100).toFixed(3);
  document.getElementById('cfgCommMin').value = cfg.commissionMin;
  document.getElementById('cfgDepPerLot').value = cfg.depositFeePerLot;
  document.getElementById('cfgDepMin').value = cfg.depositFeeMin;
  document.getElementById('cfgDepMax').value = cfg.depositFeeMax;
  document.getElementById('cfgCustody').value = cfg.monthlyCustodyFee;
  document.getElementById('cfgDivRate').value = (cfg.dividendFeeRate * 100).toFixed(2);
  document.getElementById('cfgDivMin').value = cfg.dividendFeeMin;

  const isCustom = s.brokerPreset === 'CUSTOM';
  ['cfgCommRate', 'cfgCommMin', 'cfgDepPerLot', 'cfgDepMin', 'cfgDepMax', 'cfgCustody', 'cfgDivRate', 'cfgDivMin']
    .forEach((id) => { document.getElementById(id).disabled = !isCustom; });

  document.getElementById('themeSelect').value = s.themeMode || 'SYSTEM';
  document.getElementById('colorSchemeSelect').value = s.colorScheme || 'GREEN_UP_RED_DOWN';
  document.getElementById('chkAutoRefresh').checked = s.autoRefreshOnLaunch !== false;
  document.getElementById('chkAlertBreakEven').checked = Boolean(s.alertBreakEven);
  document.getElementById('cfgAlertTarget').value = s.alertTargetPrice || '';
}

// ---------------- Modals & CRUD ----------------
function openModal(id) { document.getElementById(id).classList.add('open'); }
function closeModal(id) { document.getElementById(id).classList.remove('open'); }

function updateTradeFeePreview() {
  const type = document.getElementById('tradeType').value;
  document.getElementById('sameDayExemptWrap').style.display = type === 'BUY' ? 'block' : 'none';
  const code = normalizeStockCode(document.getElementById('tradeStockCode').value);
  const info = getStockInfo(code, appData.settings.customStocks);
  const lots = parseFloat(document.getElementById('tradeLots').value) || 0;
  const lotSize = parseInt(document.getElementById('tradeLotSize').value, 10) || info.lotSize;
  const price = parseFloat(document.getElementById('tradePrice').value) || 0;
  const shares = Math.round(lots * lotSize);
  const gross = round2(shares * price);
  const fees = calculateTradeFees({
    type, grossAmount: gross, lots, isEtf: info.isEtf,
    sameDaySellExemptDeposit: document.getElementById('tradeSameDayExempt').checked,
    feeConfig: getActiveFeeConfig(appData.settings)
  });
  document.getElementById('tradeFeePreview').innerHTML =
    `預計成交：<strong>${shares.toLocaleString()} 股</strong> · 貨值 <strong>${fmtHKD(gross)}</strong><br>` +
    `佣金 ${fmtHKD(fees.commission)} + 存入費 ${fmtHKD(fees.depositFee)} + 雜費 ${fmtHKD(fees.sfcLevy + fees.hkexFee + fees.afrcLevy)} + 印花稅 ${fmtHKD(fees.stampDuty)} = <strong>總費 ${fmtHKD(fees.totalFee)}</strong>`;
}

function openTradeModal(prefill = null) {
  document.getElementById('tradeForm').reset();
  document.getElementById('tradeId').value = prefill?.id || '';
  document.getElementById('tradeModalTitle').textContent = prefill?.id ? '編輯股票交易' : '新增股票交易';
  document.getElementById('tradeType').value = prefill?.type || 'BUY';
  document.getElementById('tradeDate').value = prefill?.date || todayISO();
  const code = normalizeStockCode(prefill?.stockCode || currentStockCode);
  const info = getStockInfo(code, appData.settings.customStocks);
  document.getElementById('tradeStockCode').value = code;
  document.getElementById('tradeLotSize').value = prefill?.lotSize || info.lotSize;
  document.getElementById('tradeLots').value = prefill?.lots || 1;
  document.getElementById('tradePrice').value = prefill?.price || appData.marketPrices[code] || '';
  document.getElementById('tradeSameDayExempt').checked = Boolean(prefill?.sameDaySellExemptDeposit);
  document.getElementById('tradeFeeOverride').value = prefill?.feeOverride !== null && prefill?.feeOverride !== undefined ? prefill.feeOverride : '';
  document.getElementById('tradeNote').value = prefill?.note || '';
  updateTradeFeePreview();
  openModal('tradeModal');
}

window.editTrade = (id) => { const tx = appData.transactions.find((t) => t.id === id); if (tx) openTradeModal(tx); };
window.deleteTrade = (id) => {
  if (!confirm('確定刪除此筆交易紀錄？')) return;
  appData.transactions = appData.transactions.filter((t) => t.id !== id);
  saveData(); renderAll(); showToast('已刪除交易紀錄');
};

function updateDivPreview() {
  const mode = document.getElementById('divMode').value;
  document.getElementById('divSharesGroup').style.display = mode === 'PER_SHARE' ? 'flex' : 'none';
  document.getElementById('divPerShareGroup').style.display = mode === 'PER_SHARE' ? 'flex' : 'none';
  document.getElementById('divNetDirectGroup').style.display = mode === 'NET_DIRECT' ? 'flex' : 'none';
  const feeConfig = getActiveFeeConfig(appData.settings);
  let gross = 0, fee = parseFloat(document.getElementById('divFee').value), net = 0;
  if (mode === 'PER_SHARE') {
    const sh = parseFloat(document.getElementById('divShares').value) || 0;
    const dps = parseFloat(document.getElementById('divPerShare').value) || 0;
    gross = round2(sh * dps);
    if (!document.getElementById('divFee').dataset.userEdited) {
      fee = calculateDividendFee(gross, feeConfig);
      document.getElementById('divFee').value = fee;
    }
    fee = Number.isFinite(fee) ? fee : 0;
    net = round2(Math.max(0, gross - fee));
  } else {
    net = parseFloat(document.getElementById('divNetDirect').value) || 0;
    fee = Number.isFinite(fee) ? fee : 0;
    gross = round2(net + fee);
  }
  document.getElementById('divPreviewBox').innerHTML =
    `總派息 <strong>${fmtHKD(gross)}</strong> − 代收股息費 <strong>${fmtHKD(fee)}</strong> = <strong class="gain">實收股息 ${fmtHKD(net)}</strong>`;
}

function openDividendModal(prefill = null) {
  document.getElementById('dividendForm').reset();
  delete document.getElementById('divFee').dataset.userEdited;
  document.getElementById('divId').value = prefill?.id || '';
  document.getElementById('divModalTitle').textContent = prefill?.id ? '編輯派息紀錄' : '新增派息紀錄';
  const code = normalizeStockCode(prefill?.stockCode || currentStockCode);
  document.getElementById('divStockCode').value = code;
  document.getElementById('divMode').value = prefill?.mode || 'PER_SHARE';
  document.getElementById('divExDate').value = prefill?.exDate || todayISO();
  document.getElementById('divPayDate').value = prefill?.payDate || todayISO();
  const summary = computeStockSummary({ stockCode: code, transactions: appData.transactions, dividends: appData.dividends, settings: appData.settings });
  document.getElementById('divShares').value = prefill?.sharesAtRecord || summary.currentShares || 500;
  document.getElementById('divPerShare').value = prefill?.dividendPerShare || '';
  document.getElementById('divNetDirect').value = prefill?.netAmount || '';
  document.getElementById('divFee').value = prefill?.fee !== undefined ? prefill.fee : getActiveFeeConfig(appData.settings).dividendFeeMin;
  if (prefill?.id) document.getElementById('divFee').dataset.userEdited = '1';
  document.getElementById('divNote').value = prefill?.note || '';
  updateDivPreview();
  openModal('dividendModal');
}

window.editDividend = (id) => { const d = appData.dividends.find((x) => x.id === id); if (d) openDividendModal(d); };
window.deleteDividend = (id) => {
  if (!confirm('確定刪除此筆派息紀錄？')) return;
  appData.dividends = appData.dividends.filter((x) => x.id !== id);
  saveData(); renderAll(); showToast('已刪除派息紀錄');
};

// ---------------- Voice & Statement OCR ----------------
function updateVoicePreview() {
  const txt = document.getElementById('voiceTranscriptInput').value;
  const parsed = parseCantoneseVoiceInput(txt);
  const el = document.getElementById('voiceParsedPreview');
  if (!txt.trim()) { el.innerHTML = '<span class="muted">輸入或講出交易句子以即時解析...</span>'; return; }
  el.innerHTML = `<strong>解析結果：</strong><br>方向：<strong>${parsed.type === 'SELL' ? '賣出' : '買入'}</strong> · 代號：<strong>${parsed.stockCode || currentStockCode}</strong> · 手數：<strong>${parsed.lots || '--'} 手</strong> · 股價：<strong>${parsed.price ? 'HK$' + parsed.price : '--'}</strong> · 日期：<strong>${parsed.date}</strong>`;
}

function updateOcrPreview() {
  const txt = document.getElementById('ocrInputText').value;
  const parsed = parseHangSengStatementText(txt);
  const el = document.getElementById('ocrParsedPreview');
  if (!txt.trim()) { el.innerHTML = '<span class="muted">貼上恒生單據內容以自動擷取日期、股數、成交價與費用...</span>'; return; }
  el.innerHTML = `<strong>單據解析：</strong><br>類型：<strong>${parsed.type === 'SELL' ? '賣出' : '買入'}</strong> · 代號：<strong>${parsed.stockCode || currentStockCode}</strong> · 日期：<strong>${parsed.date}</strong> · 股數：<strong>${parsed.shares || '--'}</strong> · 成交價：<strong>${parsed.price || '--'}</strong> · 費用：<strong>${parsed.fee ?? '自動'}</strong>`;
}

function startSpeechRecognition() {
  const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
  const statusEl = document.getElementById('voiceStatus');
  if (!SpeechRec) { statusEl.textContent = '⚠️ 此瀏覽器不支援原生語音辨識，可直接輸入文字測試。'; return; }
  const rec = new SpeechRec();
  rec.lang = 'zh-HK';
  rec.interimResults = true;
  statusEl.textContent = '🔴 正在聆聽廣東話...';
  rec.onresult = (e) => {
    document.getElementById('voiceTranscriptInput').value = Array.from(e.results).map((r) => r[0].transcript).join('');
    updateVoicePreview();
  };
  rec.onerror = (e) => { statusEl.textContent = `語音錯誤：${e.error}`; };
  rec.onend = () => { statusEl.textContent = '✅ 錄音完成，請核對後按「預填至記帳表單」。'; };
  rec.start();
}

function switchView(viewName) {
  activeView = viewName;
  document.querySelectorAll('.view-section').forEach((s) => s.classList.toggle('active', s.id === `view-${viewName}`));
  document.querySelectorAll('[data-view]').forEach((b) => b.classList.toggle('active', b.dataset.view === viewName));
  if (viewName === 'dashboard') setTimeout(() => renderAll(), 30);
}

function bindEvents() {
  document.querySelectorAll('[data-view]').forEach((btn) => btn.addEventListener('click', () => switchView(btn.dataset.view)));
  document.getElementById('btnGoSimulator').addEventListener('click', () => switchView('simulator'));

  document.getElementById('btnRefreshQuote').addEventListener('click', () => refreshLiveQuote(false));
  document.getElementById('btnResetLivePrice').addEventListener('click', () => {
    const q = appData.liveQuotes?.[currentStockCode];
    if (q && q.price > 0) {
      appData.marketPrices[currentStockCode] = q.price;
      saveData(); renderAll(); showToast(`已重設為真實市價 HK$${q.price.toFixed(2)}`);
    }
  });

  // History range selector
  document.querySelectorAll('#histRangeGroup .seg-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      histRange = btn.dataset.range;
      document.querySelectorAll('#histRangeGroup .seg-btn').forEach((b) => b.classList.toggle('active', b === btn));
      document.getElementById('customRangeRow').style.display = histRange === 'CUSTOM' ? 'flex' : 'none';
      renderAll();
    });
  });
  document.getElementById('chkShowMA20').addEventListener('change', (e) => { showMA20 = e.target.checked; renderAll(); });
  document.getElementById('chkShowMA50').addEventListener('change', (e) => { showMA50 = e.target.checked; renderAll(); });
  ['histCustomStart', 'histCustomEnd'].forEach((id) => document.getElementById(id).addEventListener('change', () => renderAll()));

  // Chart Hover / Touch Inspection
  const histCanvas = document.getElementById('historyChartCanvas');
  const tooltip = document.getElementById('historyChartTooltip');
  const handleInspect = (clientX) => {
    if (!lastHistoryRenderState) return;
    const rect = histCanvas.getBoundingClientRect();
    const x = clientX - rect.left;
    const { pts, pad, plotW, analysis } = lastHistoryRenderState;
    const ratio = clamp((x - pad.left) / Math.max(1, plotW), 0, 1);
    const idx = Math.round(ratio * (pts.length - 1));
    const pt = pts[idx];
    if (!pt) return;
    const vsHigh = analysis.high > 0 ? ((pt.close - analysis.high) / analysis.high) * 100 : 0;
    const vsLow = analysis.low > 0 ? ((pt.close - analysis.low) / analysis.low) * 100 : 0;
    tooltip.innerHTML = `<strong>${pt.date}</strong><br>收市價：HK$${pt.close.toFixed(2)}<br>距區間高位：${fmtPct(vsHigh)} · 距低位：${fmtPct(vsLow)}`;
    tooltip.style.display = 'block';
    tooltip.style.left = `${Math.min(rect.width - 175, Math.max(8, x + 10))}px`;
    tooltip.style.top = '12px';
  };
  histCanvas.addEventListener('mousemove', (e) => handleInspect(e.clientX));
  histCanvas.addEventListener('touchmove', (e) => { if (e.touches[0]) handleInspect(e.touches[0].clientX); }, { passive: true });
  histCanvas.addEventListener('mouseleave', () => { tooltip.style.display = 'none'; });

  window.addEventListener('resize', () => { if (activeView === 'dashboard') renderAll(); });

  // Stock selector
  document.getElementById('stockSelect').addEventListener('change', (e) => {
    currentStockCode = e.target.value;
    appData.settings.defaultStockCode = currentStockCode;
    saveData(); renderAll();
  });

  document.getElementById('btnAddStock').addEventListener('click', () => {
    const raw = prompt('請輸入港股代號（例如 00200、00700、03033）：');
    if (!raw) return;
    const norm = normalizeStockCode(raw);
    currentStockCode = norm;
    if (!appData.marketPrices[norm]) appData.marketPrices[norm] = 10.00;
    appData.settings.defaultStockCode = norm;
    saveData(); renderAll(); refreshLiveQuote(false);
  });

  // Live price input & +/-0.05
  const liveInput = document.getElementById('livePriceInput');
  liveInput.addEventListener('input', () => {
    const v = parseFloat(liveInput.value);
    if (Number.isFinite(v) && v >= 0) { appData.marketPrices[currentStockCode] = round2(v); saveData(); renderAll(); }
  });
  document.getElementById('btnPriceMinus').addEventListener('click', () => {
    appData.marketPrices[currentStockCode] = Math.max(0, round2((Number(appData.marketPrices[currentStockCode]) || 0) - 0.05));
    saveData(); renderAll();
  });
  document.getElementById('btnPricePlus').addEventListener('click', () => {
    appData.marketPrices[currentStockCode] = round2((Number(appData.marketPrices[currentStockCode]) || 0) + 0.05);
    saveData(); renderAll();
  });

  document.getElementById('extraMonthsSlider').addEventListener('input', (e) => { extraHoldMonths = parseInt(e.target.value, 10) || 0; renderAll(); });
  ['simAddLots', 'simAddPrice'].forEach((id) => document.getElementById(id).addEventListener('input', () => renderAll()));

  ['btnNewTrade', 'btnHistoryNewTrade'].forEach((id) => document.getElementById(id).addEventListener('click', () => openTradeModal()));
  ['btnNewDividend', 'btnHistoryNewDiv', 'btnQuickAddDiv'].forEach((id) => document.getElementById(id).addEventListener('click', () => openDividendModal()));
  ['btnVoiceTop', 'btnVoiceSidebar'].forEach((id) => document.getElementById(id).addEventListener('click', () => {
    document.getElementById('voiceTranscriptInput').value = ''; updateVoicePreview(); openModal('voiceModal');
  }));
  ['btnOcrTop', 'btnOcrSidebar'].forEach((id) => document.getElementById(id).addEventListener('click', () => {
    document.getElementById('ocrInputText').value = ''; updateOcrPreview(); openModal('ocrModal');
  }));
  document.querySelectorAll('[data-close-modal]').forEach((btn) => btn.addEventListener('click', () => closeModal(btn.dataset.closeModal)));

  // Trade form
  ['tradeType', 'tradeStockCode', 'tradeLotSize', 'tradeLots', 'tradePrice', 'tradeSameDayExempt'].forEach((id) => {
    document.getElementById(id).addEventListener('input', () => {
      if (id === 'tradeStockCode') document.getElementById('tradeLotSize').value = getStockInfo(document.getElementById('tradeStockCode').value, appData.settings.customStocks).lotSize;
      updateTradeFeePreview();
    });
  });

  document.getElementById('tradeForm').addEventListener('submit', (e) => {
    e.preventDefault();
    const id = document.getElementById('tradeId').value || `tx_${Date.now()}`;
    const code = normalizeStockCode(document.getElementById('tradeStockCode').value);
    const lotSize = parseInt(document.getElementById('tradeLotSize').value, 10) || 500;
    const lots = parseFloat(document.getElementById('tradeLots').value) || 1;
    const feeOverrideRaw = document.getElementById('tradeFeeOverride').value.trim();
    const txObj = {
      id, type: document.getElementById('tradeType').value, stockCode: code,
      date: document.getElementById('tradeDate').value || todayISO(),
      lots, lotSize, shares: Math.round(lots * lotSize),
      price: parseFloat(document.getElementById('tradePrice').value) || 0,
      sameDaySellExemptDeposit: document.getElementById('tradeSameDayExempt').checked,
      brokerPresetAtTrade: appData.settings.brokerPreset,
      feeOverride: feeOverrideRaw === '' ? null : parseFloat(feeOverrideRaw),
      note: document.getElementById('tradeNote').value.trim()
    };
    const idx = appData.transactions.findIndex((t) => t.id === id);
    if (idx >= 0) appData.transactions[idx] = txObj; else appData.transactions.push(txObj);
    currentStockCode = code;
    if (!appData.marketPrices[code]) appData.marketPrices[code] = txObj.price;
    saveData(); closeModal('tradeModal'); renderAll(); showToast('已儲存交易紀錄');
  });

  // Dividend form
  ['divMode', 'divShares', 'divPerShare', 'divNetDirect'].forEach((id) => document.getElementById(id).addEventListener('input', updateDivPreview));
  document.getElementById('divFee').addEventListener('input', () => { document.getElementById('divFee').dataset.userEdited = '1'; updateDivPreview(); });

  document.getElementById('dividendForm').addEventListener('submit', (e) => {
    e.preventDefault();
    const id = document.getElementById('divId').value || `div_${Date.now()}`;
    const code = normalizeStockCode(document.getElementById('divStockCode').value);
    const mode = document.getElementById('divMode').value;
    const fee = parseFloat(document.getElementById('divFee').value) || 0;
    let sharesAtRecord = parseFloat(document.getElementById('divShares').value) || 0;
    let dividendPerShare = parseFloat(document.getElementById('divPerShare').value) || 0;
    let grossAmount = 0, netAmount = 0;
    if (mode === 'PER_SHARE') {
      grossAmount = round2(sharesAtRecord * dividendPerShare);
      netAmount = round2(Math.max(0, grossAmount - fee));
    } else {
      netAmount = parseFloat(document.getElementById('divNetDirect').value) || 0;
      grossAmount = round2(netAmount + fee);
      sharesAtRecord = 0; dividendPerShare = 0;
    }
    const divObj = {
      id, stockCode: code, exDate: document.getElementById('divExDate').value || todayISO(),
      payDate: document.getElementById('divPayDate').value || todayISO(),
      mode, sharesAtRecord, dividendPerShare, grossAmount, fee, netAmount,
      note: document.getElementById('divNote').value.trim()
    };
    const idx = appData.dividends.findIndex((d) => d.id === id);
    if (idx >= 0) appData.dividends[idx] = divObj; else appData.dividends.push(divObj);
    currentStockCode = code;
    saveData(); closeModal('dividendModal'); renderAll(); showToast('已儲存派息紀錄並扣減成本');
  });

  // Voice & OCR apply
  document.getElementById('btnStartSpeech').addEventListener('click', startSpeechRecognition);
  document.getElementById('voiceTranscriptInput').addEventListener('input', updateVoicePreview);
  document.getElementById('btnApplyVoice').addEventListener('click', () => {
    const p = parseCantoneseVoiceInput(document.getElementById('voiceTranscriptInput').value);
    closeModal('voiceModal');
    openTradeModal({
      type: p.type || 'BUY', stockCode: p.stockCode || currentStockCode,
      lots: p.lots || 1, price: p.price || appData.marketPrices[p.stockCode || currentStockCode] || '',
      date: p.date || todayISO(), note: p.raw ? `語音：${p.raw}` : ''
    });
  });

  document.getElementById('ocrInputText').addEventListener('input', updateOcrPreview);
  document.getElementById('btnApplyOcr').addEventListener('click', () => {
    const p = parseHangSengStatementText(document.getElementById('ocrInputText').value);
    const code = p.stockCode || currentStockCode;
    const info = getStockInfo(code, appData.settings.customStocks);
    closeModal('ocrModal');
    openTradeModal({
      type: p.type, stockCode: code, date: p.date,
      lotSize: info.lotSize, lots: p.shares ? round2(p.shares / info.lotSize) : 1,
      price: p.price || appData.marketPrices[code] || '', feeOverride: p.fee,
      note: '恒生單據識別'
    });
  });

  document.getElementById('historySearch').addEventListener('input', renderTimeline);
  document.getElementById('historyFilter').addEventListener('change', renderTimeline);

  // Settings
  document.getElementById('brokerPresetSelect').addEventListener('change', (e) => {
    appData.settings.brokerPreset = e.target.value; saveData(); renderAll(); showToast('已切換券商收費方案');
  });
  document.getElementById('btnSaveFeeConfig').addEventListener('click', () => {
    appData.settings.customFeeConfig = {
      ...BROKER_PRESETS.HSB_PRESTIGE,
      commissionRate: (parseFloat(document.getElementById('cfgCommRate').value) || 0.25) / 100,
      commissionMin: parseFloat(document.getElementById('cfgCommMin').value) || 100,
      depositFeePerLot: parseFloat(document.getElementById('cfgDepPerLot').value) || 2.5,
      depositFeeMin: parseFloat(document.getElementById('cfgDepMin').value) || 30,
      depositFeeMax: parseFloat(document.getElementById('cfgDepMax').value) || 188,
      monthlyCustodyFee: parseFloat(document.getElementById('cfgCustody').value) || 15,
      dividendFeeRate: (parseFloat(document.getElementById('cfgDivRate').value) || 0.5) / 100,
      dividendFeeMin: parseFloat(document.getElementById('cfgDivMin').value) || 30
    };
    saveData(); renderAll(); showToast('已儲存收費設定');
  });
  document.getElementById('themeSelect').addEventListener('change', (e) => { appData.settings.themeMode = e.target.value; saveData(); renderAll(); });
  document.getElementById('btnThemeToggle').addEventListener('click', () => {
    const order = ['SYSTEM', 'LIGHT', 'DARK'];
    const next = order[(order.indexOf(appData.settings.themeMode || 'SYSTEM') + 1) % order.length];
    appData.settings.themeMode = next; saveData(); renderAll();
  });
  document.getElementById('colorSchemeSelect').addEventListener('change', (e) => { appData.settings.colorScheme = e.target.value; saveData(); renderAll(); });
  document.getElementById('chkAutoRefresh').addEventListener('change', (e) => { appData.settings.autoRefreshOnLaunch = e.target.checked; saveData(); });
  document.getElementById('chkAlertBreakEven').addEventListener('change', (e) => { appData.settings.alertBreakEven = e.target.checked; saveData(); });
  document.getElementById('cfgAlertTarget').addEventListener('change', (e) => {
    const v = parseFloat(e.target.value);
    appData.settings.alertTargetPrice = Number.isFinite(v) && v > 0 ? v : null;
    saveData();
  });

  // Export / Import / Clear
  document.getElementById('btnExportJson').addEventListener('click', () => {
    downloadBlob(new Blob([JSON.stringify(appData, null, 2)], { type: 'application/json' }), `StockLedger-backup-${todayISO().replace(/-/g, '')}.json`);
    showToast('已匯出 JSON 備份檔');
  });
  document.getElementById('btnExportCsv').addEventListener('click', () => {
    downloadBlob(new Blob([generateCSV(appData)], { type: 'text/csv;charset=utf-8' }), `StockLedger-report-${todayISO().replace(/-/g, '')}.csv`);
    showToast('已匯出 Excel CSV 報表');
  });
  document.getElementById('btnImportJson').addEventListener('click', () => document.getElementById('importFileInput').click());
  document.getElementById('importFileInput').addEventListener('change', (e) => {
    const file = e.target.files[0]; if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      try {
        const incoming = JSON.parse(reader.result);
        const mode = document.getElementById('importModeSelect').value;
        if (mode === 'OVERWRITE') {
          appData = { ...createEmptyData(), ...incoming, settings: { ...createEmptyData().settings, ...(incoming.settings || {}) } };
        } else {
          const exTx = new Set(appData.transactions.map((t) => t.id));
          (incoming.transactions || []).forEach((t) => { if (!exTx.has(t.id)) appData.transactions.push(t); });
          const exDiv = new Set(appData.dividends.map((d) => d.id));
          (incoming.dividends || []).forEach((d) => { if (!exDiv.has(d.id)) appData.dividends.push(d); });
          appData.marketPrices = { ...appData.marketPrices, ...(incoming.marketPrices || {}) };
        }
        saveData(); renderAll(); showToast(mode === 'OVERWRITE' ? '已覆蓋還原備份' : '已合併匯入紀錄');
      } catch { alert('JSON 格式錯誤，無法匯入。'); }
      e.target.value = '';
    };
    reader.readAsText(file);
  });

  const handleClear = () => {
    if (!confirm('確定清空所有交易與派息資料，重新開始記錄你的真實戶口？')) return;
    appData = createEmptyData(appData.settings);
    currentStockCode = '02800'; extraHoldMonths = 0;
    document.getElementById('extraMonthsSlider').value = 0;
    saveData(); renderAll(); showToast('已清空範例資料，可以開始記錄真實戶口！');
  };
  document.getElementById('btnClearSampleTop').addEventListener('click', handleClear);
  document.getElementById('btnClearAllData').addEventListener('click', handleClear);
  document.getElementById('btnLoadSampleData').addEventListener('click', () => { appData = createSampleData(); currentStockCode = '02800'; saveData(); renderAll(); showToast('已重新載入 02800 範例資料'); });

  // Keyboard shortcuts
  document.addEventListener('keydown', (e) => {
    if (['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement.tagName)) {
      if (e.key === 'Escape') document.querySelectorAll('.modal-backdrop.open').forEach((m) => m.classList.remove('open'));
      return;
    }
    if (e.key === 'r' || e.key === 'R') refreshLiveQuote(false);
    if (e.key === 'n' || e.key === 'N') openTradeModal();
    if (e.key === 'd' || e.key === 'D') openDividendModal();
    if (e.key === 'v' || e.key === 'V') { document.getElementById('voiceTranscriptInput').value = ''; updateVoicePreview(); openModal('voiceModal'); }
    if (e.key === 'Escape') document.querySelectorAll('.modal-backdrop.open').forEach((m) => m.classList.remove('open'));
  });

  window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', applyThemeAndColors);
}

function downloadBlob(blob, filename) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a'); a.href = url; a.download = filename;
  document.body.appendChild(a); a.click(); document.body.removeChild(a);
  URL.revokeObjectURL(url);
}

if ('serviceWorker' in navigator) {
  window.addEventListener('load', () => navigator.serviceWorker.register('./sw.js').catch(() => {}));
}

bindEvents();
renderAll();
if (appData.settings.autoRefreshOnLaunch !== false) {
  refreshLiveQuote(true);
}
