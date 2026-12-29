/**
 * 股帳通 v1.2 (StockLedger) — 核心金融計算引擎 + 免費即時港股報價 + 歷史均價分析 + 單據解析
 * 嚴格對齊 Android Kotlin 版本計算邏輯與 JSON 資料結構
 */

const APP_VERSION = '1.2';
const SCHEMA_VERSION = 1;

const STOCK_DICTIONARY = {
  '02800': { code: '02800', name: '盈富基金', lotSize: 500, isEtf: true },
  '02828': { code: '02828', name: '恒生中國企業', lotSize: 200, isEtf: true },
  '03033': { code: '03033', name: '南方恒生科技', lotSize: 200, isEtf: true },
  '03067': { code: '03067', name: '安碩恒生科技', lotSize: 100, isEtf: true },
  '03110': { code: '03110', name: 'GX 恒生高股息率', lotSize: 100, isEtf: true },
  '03188': { code: '03188', name: '華夏滬深三百', lotSize: 200, isEtf: true },
  '02822': { code: '02822', name: '南方A50', lotSize: 200, isEtf: true },
  '02823': { code: '02823', name: '安碩A50', lotSize: 100, isEtf: true },
  '02840': { code: '02840', name: 'SPDR金ETF', lotSize: 5, isEtf: true },
  '03416': { code: '03416', name: 'A工銀中金美元', lotSize: 100, isEtf: true },
  '00005': { code: '00005', name: '滙豐控股', lotSize: 400, isEtf: false },
  '00011': { code: '00011', name: '恒生銀行', lotSize: 100, isEtf: false },
  '00200': { code: '00200', name: '新濠國際發展', lotSize: 1000, isEtf: false },
  '00388': { code: '00388', name: '香港交易所', lotSize: 100, isEtf: false },
  '00700': { code: '00700', name: '騰訊控股', lotSize: 100, isEtf: false },
  '00883': { code: '00883', name: '中國海洋石油', lotSize: 1000, isEtf: false },
  '00939': { code: '00939', name: '建設銀行', lotSize: 1000, isEtf: false },
  '00941': { code: '00941', name: '中國移動', lotSize: 500, isEtf: false },
  '01299': { code: '01299', name: '友邦保險', lotSize: 200, isEtf: false },
  '01398': { code: '01398', name: '工商銀行', lotSize: 1000, isEtf: false },
  '01810': { code: '01810', name: '小米集團-W', lotSize: 200, isEtf: false },
  '02318': { code: '02318', name: '中國平安', lotSize: 500, isEtf: false },
  '02388': { code: '02388', name: '中銀香港', lotSize: 500, isEtf: false },
  '03690': { code: '03690', name: '美團-W', lotSize: 100, isEtf: false },
  '09988': { code: '09988', name: '阿里巴巴-W', lotSize: 100, isEtf: false }
};

const BROKER_PRESETS = {
  HSB_PRESTIGE: {
    id: 'HSB_PRESTIGE',
    label: '恒生銀行（優越理財）',
    commissionRate: 0.0025,
    commissionMin: 100.0,
    depositFeePerLot: 2.5,
    depositFeeMin: 30.0,
    depositFeeMax: 188.0,
    sfcLevyRate: 0.000027,
    hkexFeeRate: 0.0000565,
    afrcLevyRate: 0.0000015,
    stampDutyRate: 0.001,
    monthlyCustodyFee: 15.0,
    dividendFeeRate: 0.005,
    dividendFeeMin: 30.0,
    dividendFeeMax: 2000.0
  },
  HSB_GENERAL: {
    id: 'HSB_GENERAL',
    label: '恒生銀行（一般客戶）',
    commissionRate: 0.0025,
    commissionMin: 100.0,
    depositFeePerLot: 5.0,
    depositFeeMin: 30.0,
    depositFeeMax: 188.0,
    sfcLevyRate: 0.000027,
    hkexFeeRate: 0.0000565,
    afrcLevyRate: 0.0000015,
    stampDutyRate: 0.001,
    monthlyCustodyFee: 25.0,
    dividendFeeRate: 0.005,
    dividendFeeMin: 30.0,
    dividendFeeMax: 2000.0
  }
};

function normalizeStockCode(raw) {
  const digits = String(raw || '').replace(/\D/g, '');
  if (!digits) return '02800';
  return digits.padStart(5, '0').slice(-5);
}

function toYahooSymbol(stockCode) {
  const num = parseInt(normalizeStockCode(stockCode), 10);
  return `${String(num).padStart(4, '0')}.HK`;
}

function getStockInfo(code, customStocks = []) {
  const norm = normalizeStockCode(code);
  const custom = (customStocks || []).find((s) => normalizeStockCode(s.code) === norm);
  if (custom) return { ...custom, code: norm };
  if (STOCK_DICTIONARY[norm]) return STOCK_DICTIONARY[norm];
  const num = parseInt(norm, 10);
  const guessEtf = (num >= 2800 && num <= 2849) || (num >= 3000 && num <= 3199) || (num >= 3400 && num <= 3499);
  return { code: norm, name: `港股 ${norm}`, lotSize: 500, isEtf: guessEtf };
}

function getActiveFeeConfig(settings) {
  const preset = settings?.brokerPreset || 'HSB_PRESTIGE';
  if (preset === 'CUSTOM' && settings?.customFeeConfig) {
    return { ...BROKER_PRESETS.HSB_PRESTIGE, ...settings.customFeeConfig };
  }
  return { ...(BROKER_PRESETS[preset] || BROKER_PRESETS.HSB_PRESTIGE) };
}

function round2(v) {
  return Math.round((Number(v) + Number.EPSILON) * 100) / 100;
}

function clamp(v, min, max) {
  return Math.min(Math.max(v, min), max);
}

function calculateTradeFees({ type, grossAmount, lots, isEtf, sameDaySellExemptDeposit = false, feeConfig }) {
  const gross = Math.max(0, Number(grossAmount) || 0);
  if (gross <= 0) {
    return {
      commission: 0, depositFee: 0, sfcLevy: 0, hkexFee: 0, afrcLevy: 0,
      stampDuty: 0, statutoryTotal: 0, totalFee: 0
    };
  }
  const commission = round2(Math.max(gross * feeConfig.commissionRate, feeConfig.commissionMin));
  let depositFee = 0;
  if (type === 'BUY' && !sameDaySellExemptDeposit && lots > 0) {
    depositFee = round2(clamp(lots * feeConfig.depositFeePerLot, feeConfig.depositFeeMin, feeConfig.depositFeeMax));
  }
  const sfcLevy = round2(gross * feeConfig.sfcLevyRate);
  const hkexFee = round2(gross * feeConfig.hkexFeeRate);
  const afrcLevy = round2(gross * feeConfig.afrcLevyRate);
  const stampDuty = isEtf ? 0 : Math.ceil(gross * feeConfig.stampDutyRate);
  const statutoryTotal = round2(sfcLevy + hkexFee + afrcLevy + stampDuty);
  const totalFee = round2(commission + depositFee + statutoryTotal);

  return { commission, depositFee, sfcLevy, hkexFee, afrcLevy, stampDuty, statutoryTotal, totalFee };
}

function calculateDividendFee(grossAmount, feeConfig) {
  const gross = Math.max(0, Number(grossAmount) || 0);
  if (gross <= 0) return 0;
  return round2(clamp(gross * feeConfig.dividendFeeRate, feeConfig.dividendFeeMin, feeConfig.dividendFeeMax));
}

function parseYM(dateStr) {
  const parts = String(dateStr || '').split('-');
  if (parts.length < 2) return null;
  const y = parseInt(parts[0], 10);
  const m = parseInt(parts[1], 10);
  if (!Number.isFinite(y) || !Number.isFinite(m)) return null;
  return { y, m };
}

function ymIndex(y, m) {
  return y * 12 + (m - 1);
}

function todayISO() {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

function nowTimeStr() {
  const d = new Date();
  return `${todayISO()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
}

function calculateCustodyMonths(sortedTxs, asOfDateStr) {
  if (!sortedTxs || sortedTxs.length === 0) return 0;
  const firstYM = parseYM(sortedTxs[0].date);
  const endYM = parseYM(asOfDateStr || todayISO());
  if (!firstYM || !endYM) return 0;
  const startIdx = ymIndex(firstYM.y, firstYM.m);
  const endIdx = ymIndex(endYM.y, endYM.m);
  if (endIdx < startIdx) return 0;

  let chargeableMonths = 0;
  let runningShares = 0;
  let txPtr = 0;

  for (let idx = startIdx; idx <= endIdx; idx++) {
    let hadActivityOrHolding = runningShares > 0;
    while (txPtr < sortedTxs.length) {
      const tym = parseYM(sortedTxs[txPtr].date);
      if (!tym) { txPtr++; continue; }
      const tidx = ymIndex(tym.y, tym.m);
      if (tidx > idx) break;
      if (tidx === idx) hadActivityOrHolding = true;
      const tx = sortedTxs[txPtr];
      if (tx.type === 'BUY') runningShares += Number(tx.shares) || 0;
      else if (tx.type === 'SELL') runningShares = Math.max(0, runningShares - (Number(tx.shares) || 0));
      if (runningShares > 0 && tidx === idx) hadActivityOrHolding = true;
      txPtr++;
    }
    if (hadActivityOrHolding) chargeableMonths++;
  }
  return chargeableMonths;
}

function solveSellPriceForNetProceeds({ shares, requiredNetProceeds, isEtf, feeConfig }) {
  const S = Number(shares) || 0;
  const R = Number(requiredNetProceeds) || 0;
  if (S <= 0 || R <= 0) return 0;

  const commRate = feeConfig.commissionRate;
  const commMin = feeConfig.commissionMin;
  const otherRate = feeConfig.sfcLevyRate + feeConfig.hkexFeeRate + feeConfig.afrcLevyRate;
  const stampRate = isEtf ? 0 : feeConfig.stampDutyRate;

  const gMinComm = (R + commMin) / (1 - otherRate - stampRate);
  const estG = gMinComm * commRate <= commMin + 1e-6
    ? gMinComm
    : R / (1 - commRate - otherRate - stampRate);

  let low = Math.max(0, (estG - 100) / S);
  let high = (estG + 200) / S;

  const netAt = (price) => {
    const g = S * price;
    const f = calculateTradeFees({ type: 'SELL', grossAmount: g, lots: 0, isEtf, feeConfig }).totalFee;
    return g - f;
  };

  while (netAt(high) < R && high < 1e9) high *= 1.5;

  for (let i = 0; i < 60; i++) {
    const mid = (low + high) / 2;
    if (netAt(mid) >= R) high = mid;
    else low = mid;
  }
  return Math.ceil(high * 10000) / 10000;
}

function computeStockSummary({
  stockCode,
  transactions,
  dividends,
  settings,
  marketPrice,
  extraHoldMonths = 0,
  asOfDate = null
}) {
  const normCode = normalizeStockCode(stockCode);
  const stockInfo = getStockInfo(normCode, settings?.customStocks);
  const feeConfig = getActiveFeeConfig(settings);

  const stockTxs = (transactions || [])
    .filter((t) => normalizeStockCode(t.stockCode) === normCode)
    .map((t, idx) => ({ ...t, _idx: idx }))
    .sort((a, b) => {
      if (a.date !== b.date) return a.date < b.date ? -1 : 1;
      if (a.type !== b.type) return a.type === 'BUY' ? -1 : 1;
      return a._idx - b._idx;
    });

  const stockDivs = (dividends || [])
    .filter((d) => normalizeStockCode(d.stockCode) === normCode)
    .sort((a, b) => (a.payDate || a.exDate || '') < (b.payDate || b.exDate || '') ? -1 : 1);

  let currentShares = 0;
  let openBuyGross = 0;
  let openBuyFees = 0;
  let openBuyFeeBreakdown = { commission: 0, depositFee: 0, sfcLevy: 0, hkexFee: 0, afrcLevy: 0, stampDuty: 0 };

  let totalBuyGross = 0;
  let totalBuyFees = 0;
  let totalSellGross = 0;
  let totalSellFees = 0;
  let realizedPnL = 0;

  const enrichedTxs = stockTxs.map((tx) => {
    const shares = Number(tx.shares) || (Number(tx.lots) || 0) * (Number(tx.lotSize) || stockInfo.lotSize);
    const lots = Number(tx.lots) || (shares / (Number(tx.lotSize) || stockInfo.lotSize));
    const price = Number(tx.price) || 0;
    const gross = round2(shares * price);

    const presetForTx = tx.brokerPresetAtTrade && BROKER_PRESETS[tx.brokerPresetAtTrade]
      ? BROKER_PRESETS[tx.brokerPresetAtTrade]
      : feeConfig;

    const calcFees = calculateTradeFees({
      type: tx.type,
      grossAmount: gross,
      lots,
      isEtf: stockInfo.isEtf,
      sameDaySellExemptDeposit: Boolean(tx.sameDaySellExemptDeposit),
      feeConfig: presetForTx
    });

    const totalFee = tx.feeOverride !== null && tx.feeOverride !== undefined && tx.feeOverride !== ''
      ? round2(Number(tx.feeOverride))
      : calcFees.totalFee;

    let txRealizedPnL = null;

    if (tx.type === 'BUY') {
      currentShares += shares;
      openBuyGross += gross;
      openBuyFees += totalFee;
      openBuyFeeBreakdown.commission += calcFees.commission;
      openBuyFeeBreakdown.depositFee += calcFees.depositFee;
      openBuyFeeBreakdown.sfcLevy += calcFees.sfcLevy;
      openBuyFeeBreakdown.hkexFee += calcFees.hkexFee;
      openBuyFeeBreakdown.afrcLevy += calcFees.afrcLevy;
      openBuyFeeBreakdown.stampDuty += calcFees.stampDuty;
      totalBuyGross += gross;
      totalBuyFees += totalFee;
    } else if (tx.type === 'SELL') {
      const ratio = currentShares > 0 ? Math.min(1, shares / currentShares) : 0;
      const soldCostGross = openBuyGross * ratio;
      const soldCostFees = openBuyFees * ratio;
      const netProceeds = gross - totalFee;
      txRealizedPnL = round2(netProceeds - (soldCostGross + soldCostFees));
      realizedPnL += txRealizedPnL;

      openBuyGross = Math.max(0, openBuyGross - soldCostGross);
      openBuyFees = Math.max(0, openBuyFees - soldCostFees);
      openBuyFeeBreakdown.commission *= (1 - ratio);
      openBuyFeeBreakdown.depositFee *= (1 - ratio);
      openBuyFeeBreakdown.sfcLevy *= (1 - ratio);
      openBuyFeeBreakdown.hkexFee *= (1 - ratio);
      openBuyFeeBreakdown.afrcLevy *= (1 - ratio);
      openBuyFeeBreakdown.stampDuty *= (1 - ratio);

      currentShares = Math.max(0, currentShares - shares);
      totalSellGross += gross;
      totalSellFees += totalFee;
    }

    return {
      ...tx, shares, lots, gross, fees: calcFees, totalFee,
      netCashFlow: tx.type === 'BUY' ? -(gross + totalFee) : (gross - totalFee),
      txRealizedPnL
    };
  });

  const accruedCustodyMonths = calculateCustodyMonths(stockTxs, asOfDate || todayISO());
  const accruedCustodyFee = round2(accruedCustodyMonths * feeConfig.monthlyCustodyFee);
  const simExtraMonths = currentShares > 0 ? Math.max(0, Number(extraHoldMonths) || 0) : 0;
  const simulatedExtraCustodyFee = round2(simExtraMonths * feeConfig.monthlyCustodyFee);
  const totalCustodyMonths = accruedCustodyMonths + simExtraMonths;
  const totalCustodyFee = round2(accruedCustodyFee + simulatedExtraCustodyFee);

  let totalGrossDividends = 0, totalDividendFees = 0, totalNetDividends = 0;
  stockDivs.forEach((d) => {
    totalGrossDividends += Number(d.grossAmount) || 0;
    totalDividendFees += Number(d.fee) || 0;
    totalNetDividends += Number(d.netAmount) || 0;
  });
  totalGrossDividends = round2(totalGrossDividends);
  totalDividendFees = round2(totalDividendFees);
  totalNetDividends = round2(totalNetDividends);

  const avgBuyPrice = currentShares > 0 ? openBuyGross / currentShares : 0;
  const netCostToRecover = round2(openBuyGross + openBuyFees + totalCustodyFee - totalNetDividends);
  const baseCostToRecover = round2(openBuyGross + openBuyFees + accruedCustodyFee - totalNetDividends);

  const breakEvenPrice = currentShares > 0
    ? solveSellPriceForNetProceeds({ shares: currentShares, requiredNetProceeds: netCostToRecover, isEtf: stockInfo.isEtf, feeConfig })
    : 0;
  const baseBreakEvenPrice = currentShares > 0
    ? solveSellPriceForNetProceeds({ shares: currentShares, requiredNetProceeds: baseCostToRecover, isEtf: stockInfo.isEtf, feeConfig })
    : 0;

  const breakEvenSellGross = round2(currentShares * breakEvenPrice);
  const breakEvenSellFees = currentShares > 0
    ? calculateTradeFees({ type: 'SELL', grossAmount: breakEvenSellGross, lots: currentShares / stockInfo.lotSize, isEtf: stockInfo.isEtf, feeConfig })
    : calculateTradeFees({ type: 'SELL', grossAmount: 0, lots: 0, isEtf: stockInfo.isEtf, feeConfig });

  const livePrice = Number(marketPrice) || (avgBuyPrice > 0 ? round2(avgBuyPrice) : 0);
  const marketValue = round2(currentShares * livePrice);
  const estLiveSellFees = currentShares > 0 && livePrice > 0
    ? calculateTradeFees({ type: 'SELL', grossAmount: marketValue, lots: currentShares / stockInfo.lotSize, isEtf: stockInfo.isEtf, feeConfig })
    : calculateTradeFees({ type: 'SELL', grossAmount: 0, lots: 0, isEtf: stockInfo.isEtf, feeConfig });

  const liveNetCashOut = currentShares > 0 ? round2(marketValue - estLiveSellFees.totalFee) : 0;
  const unrealizedNetPnL = currentShares > 0 ? round2(liveNetCashOut - baseCostToRecover) : 0;
  const unrealizedNetPnLPct = (openBuyGross + openBuyFees) > 0 ? (unrealizedNetPnL / (openBuyGross + openBuyFees)) * 100 : 0;

  const accountTotalPnL = currentShares > 0
    ? round2(realizedPnL + unrealizedNetPnL)
    : round2(realizedPnL + totalNetDividends - accruedCustodyFee);
  const totalCapitalDeployed = round2(totalBuyGross + totalBuyFees);
  const accountTotalPnLPct = totalCapitalDeployed > 0 ? (accountTotalPnL / totalCapitalDeployed) * 100 : 0;

  const diffFromLivePrice = currentShares > 0 ? round2(breakEvenPrice - livePrice) : 0;
  const diffFromLivePct = currentShares > 0 && livePrice > 0 ? ((breakEvenPrice - livePrice) / livePrice) * 100 : 0;
  const diffFromAvgBuy = currentShares > 0 ? round2(breakEvenPrice - avgBuyPrice) : 0;
  const diffFromAvgBuyPct = currentShares > 0 && avgBuyPrice > 0 ? ((breakEvenPrice - avgBuyPrice) / avgBuyPrice) * 100 : 0;

  const capitalBase = openBuyGross + openBuyFees;
  const targetLadder = currentShares > 0
    ? [
        { label: '淨賺 HK$500', targetProfit: 500 },
        { label: '淨賺 HK$1,000', targetProfit: 1000 },
        { label: '淨賺 HK$2,000', targetProfit: 2000 },
        { label: '淨賺 +5%', targetProfit: round2(capitalBase * 0.05) },
        { label: '淨賺 +10%', targetProfit: round2(capitalBase * 0.10) }
      ].map((row) => {
        const targetPrice = solveSellPriceForNetProceeds({
          shares: currentShares,
          requiredNetProceeds: netCostToRecover + row.targetProfit,
          isEtf: stockInfo.isEtf,
          feeConfig
        });
        const vsLivePct = livePrice > 0 ? ((targetPrice - livePrice) / livePrice) * 100 : 0;
        return { ...row, targetPrice, vsLivePct };
      })
    : [];

  return {
    stockCode: normCode, stockInfo, feeConfig, currentShares,
    currentLots: stockInfo.lotSize > 0 ? currentShares / stockInfo.lotSize : 0,
    avgBuyPrice, openBuyGross: round2(openBuyGross), openBuyFees: round2(openBuyFees),
    openBuyFeeBreakdown: {
      commission: round2(openBuyFeeBreakdown.commission),
      depositFee: round2(openBuyFeeBreakdown.depositFee),
      sfcLevy: round2(openBuyFeeBreakdown.sfcLevy),
      hkexFee: round2(openBuyFeeBreakdown.hkexFee),
      afrcLevy: round2(openBuyFeeBreakdown.afrcLevy),
      stampDuty: round2(openBuyFeeBreakdown.stampDuty)
    },
    accruedCustodyMonths, accruedCustodyFee, simExtraMonths, simulatedExtraCustodyFee,
    totalCustodyMonths, totalCustodyFee, totalGrossDividends, totalDividendFees, totalNetDividends,
    netCostToRecover, baseCostToRecover, breakEvenPrice, baseBreakEvenPrice, breakEvenSellFees,
    livePrice, marketValue, estLiveSellFees, liveNetCashOut,
    unrealizedNetPnL, unrealizedNetPnLPct, realizedPnL: round2(realizedPnL),
    accountTotalPnL, accountTotalPnLPct,
    totalBuyGross: round2(totalBuyGross), totalBuyFees: round2(totalBuyFees),
    totalSellGross: round2(totalSellGross), totalSellFees: round2(totalSellFees),
    diffFromLivePrice, diffFromLivePct, diffFromAvgBuy, diffFromAvgBuyPct,
    targetLadder, enrichedTxs, dividends: stockDivs
  };
}

function simulateAveragingDown({ summary, addLots, addPrice, sameDayExempt = false }) {
  const lots = Math.max(0, Number(addLots) || 0);
  const price = Math.max(0, Number(addPrice) || 0);
  if (lots <= 0 || price <= 0) return null;

  const addShares = lots * summary.stockInfo.lotSize;
  const addGross = round2(addShares * price);
  const addFees = calculateTradeFees({
    type: 'BUY', grossAmount: addGross, lots, isEtf: summary.stockInfo.isEtf,
    sameDaySellExemptDeposit: sameDayExempt, feeConfig: summary.feeConfig
  });

  const newShares = summary.currentShares + addShares;
  const newOpenBuyGross = round2(summary.openBuyGross + addGross);
  const newOpenBuyFees = round2(summary.openBuyFees + addFees.totalFee);
  const newAvgBuyPrice = newShares > 0 ? newOpenBuyGross / newShares : 0;
  const newNetCostToRecover = round2(newOpenBuyGross + newOpenBuyFees + summary.totalCustodyFee - summary.totalNetDividends);

  const newBreakEvenPrice = solveSellPriceForNetProceeds({
    shares: newShares, requiredNetProceeds: newNetCostToRecover,
    isEtf: summary.stockInfo.isEtf, feeConfig: summary.feeConfig
  });

  return {
    addShares, addGross, addFee: addFees.totalFee, addTotalOutlay: round2(addGross + addFees.totalFee),
    newShares, newLots: newShares / summary.stockInfo.lotSize, newAvgBuyPrice,
    avgBuyPriceDelta: round2(newAvgBuyPrice - summary.avgBuyPrice),
    newBreakEvenPrice, breakEvenDelta: round2(newBreakEvenPrice - summary.breakEvenPrice)
  };
}

/**
 * 免費公開港股報價 + 2年歷史日線抓取（Web 端使用 CORS 代理與備援）
 */
async function fetchLiveQuoteAndHistory(stockCode) {
  const norm = normalizeStockCode(stockCode);
  const yahooSym = toYahooSymbol(norm);
  const yahooUrl = `https://query1.finance.yahoo.com/v8/finance/chart/${yahooSym}?interval=1d&range=2y`;

  const proxyBuilders = [
    (u) => `https://corsproxy.io/?url=${encodeURIComponent(u)}`,
    (u) => `https://api.allorigins.win/raw?url=${encodeURIComponent(u)}`
  ];

  for (const build of proxyBuilders) {
    try {
      const resp = await fetch(build(yahooUrl), { cache: 'no-store' });
      if (!resp.ok) continue;
      const json = await resp.json();
      const res = json?.chart?.result?.[0];
      if (!res || !res.meta) continue;
      const meta = res.meta;
      const price = round2(meta.regularMarketPrice || 0);
      const prevClose = round2(meta.chartPreviousClose || meta.previousClose || price);
      const change = round2(price - prevClose);
      const changePct = prevClose > 0 ? round2((change / prevClose) * 100) : 0;

      const ts = res.timestamp || [];
      const closes = res.indicators?.quote?.[0]?.close || [];
      const points = [];
      for (let i = 0; i < ts.length; i++) {
        const c = closes[i];
        if (c !== null && c !== undefined && Number.isFinite(c)) {
          const d = new Date(ts[i] * 1000);
          const ds = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
          points.push({ date: ds, close: round2(c) });
        }
      }
      if (price > 0) {
        return {
          ok: true,
          quote: { price, prevClose, change, changePct, updatedAt: nowTimeStr(), source: 'Yahoo Finance' },
          history: { updatedAt: nowTimeStr(), points }
        };
      }
    } catch (_e) {
      // try next proxy
    }
  }

  // Fallback: Tencent HK Quote
  const tencentUrl = `https://qt.gtimg.cn/q=hk${norm}`;
  for (const build of proxyBuilders) {
    try {
      const resp = await fetch(build(tencentUrl), { cache: 'no-store' });
      if (!resp.ok) continue;
      const txt = await resp.text();
      const m = txt.match(/"([^"]+)"/);
      if (!m) continue;
      const parts = m[1].split('~');
      const price = round2(parseFloat(parts[3]) || 0);
      const prevClose = round2(parseFloat(parts[4]) || price);
      if (price > 0) {
        const change = round2(price - prevClose);
        const changePct = prevClose > 0 ? round2((change / prevClose) * 100) : 0;
        return {
          ok: true,
          quote: { price, prevClose, change, changePct, updatedAt: nowTimeStr(), source: '騰訊港股' },
          history: null
        };
      }
    } catch (_e) {
      // ignore
    }
  }

  return { ok: false, error: '無法連接公開報價接口，已平滑降級為手動模式' };
}

/**
 * 歷史均價、高低位、分位數與 MA20/MA50 分析
 */
function analyzeHistoryRange(allPoints, rangeMode = '1Y', customStart = '', customEnd = '', currentPrice = 0) {
  const sorted = (allPoints || []).slice().sort((a, b) => (a.date < b.date ? -1 : 1));
  if (sorted.length === 0) return null;

  // Compute MA20 and MA50 on full dataset first
  const enriched = sorted.map((pt, idx) => {
    const calcMA = (n) => {
      if (idx + 1 < n) return null;
      let sum = 0;
      for (let j = idx - n + 1; j <= idx; j++) sum += sorted[j].close;
      return round2(sum / n);
    };
    return { ...pt, ma20: calcMA(20), ma50: calcMA(50) };
  });

  const lastDate = new Date(enriched[enriched.length - 1].date + 'T00:00:00');
  let startStr = '';
  let endStr = enriched[enriched.length - 1].date;

  if (rangeMode === 'CUSTOM' && customStart) {
    startStr = customStart;
    if (customEnd) endStr = customEnd;
  } else {
    const d = new Date(lastDate.getTime());
    if (rangeMode === '6M') d.setMonth(d.getMonth() - 6);
    else if (rangeMode === '2Y') d.setFullYear(d.getFullYear() - 2);
    else d.setFullYear(d.getFullYear() - 1);
    startStr = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
  }

  const pts = enriched.filter((p) => p.date >= startStr && p.date <= endStr);
  const used = pts.length > 0 ? pts : enriched;

  let highPt = used[0], lowPt = used[0], sum = 0;
  used.forEach((p) => {
    if (p.close > highPt.close) highPt = p;
    if (p.close < lowPt.close) lowPt = p;
    sum += p.close;
  });
  const avgPrice = round2(sum / used.length);
  const refPrice = currentPrice > 0 ? currentPrice : used[used.length - 1].close;
  const span = highPt.close - lowPt.close;
  const percentile = span > 0 ? clamp(Math.round(((refPrice - lowPt.close) / span) * 100), 0, 100) : 50;
  const zoneLabel = percentile <= 30 ? '偏近低位' : percentile >= 70 ? '偏近高位' : '中位區間';

  return {
    points: used,
    high: highPt.close,
    highDate: highPt.date,
    low: lowPt.close,
    lowDate: lowPt.date,
    avgPrice,
    percentile,
    zoneLabel,
    refPrice
  };
}

/**
 * 廣東話語音記帳解析器
 */
function parseCantoneseVoiceInput(transcript) {
  const raw = String(transcript || '').trim();
  const result = { raw, type: null, stockCode: null, lots: null, price: null, date: todayISO() };
  if (!raw) return result;

  const now = new Date();
  if (/尋日|琴日|昨日|昨天/.test(raw)) now.setDate(now.getDate() - 1);
  else if (/前日|前天/.test(raw)) now.setDate(now.getDate() - 2);
  result.date = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;

  if (/賣出|賣咗|沽出|沽咗|賣|沽|sell/i.test(raw)) result.type = 'SELL';
  else if (/買入|買咗|入貨|買|入|buy/i.test(raw)) result.type = 'BUY';

  const cnMap = { '零': 0, '〇': 0, '一': 1, '二': 2, '兩': 2, '两': 2, '三': 3, '四': 4, '五': 5, '六': 6, '七': 7, '八': 8, '九': 9 };
  function parseCnInt(str) {
    if (!str) return null;
    if (/^\d+$/.test(str)) return parseInt(str, 10);
    if (str === '十') return 10;
    if (str === '廿') return 20;
    if (str === '卅') return 30;
    if (str.startsWith('廿')) return 20 + (cnMap[str[1]] || 0);
    if (str.startsWith('卅')) return 30 + (cnMap[str[1]] || 0);
    if (str.includes('十')) {
      const [a, b] = str.split('十');
      return (a ? (cnMap[a] || 1) : 1) * 10 + (b ? (cnMap[b] || 0) : 0);
    }
    let val = 0;
    for (const ch of str) if (cnMap[ch] !== undefined) val = val * 10 + cnMap[ch];
    return val > 0 ? val : null;
  }

  let working = raw;
  const codeMatch = working.match(/(?:^|[^\d.])(\d{3,5})(?:號|号)?(?=$|[^\d.])/);
  if (codeMatch) {
    result.stockCode = normalizeStockCode(codeMatch[1]);
    working = working.replace(codeMatch[0], ' ');
  }

  const lotsMatch = working.match(/(\d+|[一二兩两三四五六七八九十廿卅]+)\s*手/);
  if (lotsMatch) {
    const parsedLots = parseCnInt(lotsMatch[1]);
    if (parsedLots && parsedLots > 0) result.lots = parsedLots;
    working = working.replace(lotsMatch[0], ' ');
  }

  const halfMatch = working.match(/(\d+|[一二兩两三四五六七八九十廿卅]+)\s*(?:個|蚊|元|塊)\s*半/);
  if (halfMatch) {
    const base = parseCnInt(halfMatch[1]);
    if (base !== null) result.price = base + 0.5;
  } else {
    const hkdMatch = working.match(/(\d+(?:\.\d+)?)\s*(?:蚊|個|元|塊)(?:\s*(\d+|[一二兩两三四五六七八九])\s*(?:毫|毛)?)?/);
    if (hkdMatch) {
      let p = parseFloat(hkdMatch[1]);
      if (hkdMatch[2]) {
        const sub = parseCnInt(hkdMatch[2]);
        if (sub !== null) p += sub / 10;
      }
      result.price = round2(p);
    } else {
      const decMatch = working.match(/(\d+\.\d{1,3})/);
      if (decMatch) result.price = parseFloat(decMatch[1]);
      else {
        const numMatch = working.match(/(\d{1,4})/);
        if (numMatch) result.price = parseFloat(numMatch[1]);
      }
    }
  }
  return result;
}

/**
 * 恒生交易確認書 / 派息通知書文字解析器（供 OCR 或貼上單據文字使用）
 */
function parseHangSengStatementText(rawText) {
  const txt = String(rawText || '');
  const res = {
    isDividend: /股息|派息|Dividend/i.test(txt),
    type: /賣出|沽出|SELL/i.test(txt) ? 'SELL' : 'BUY',
    stockCode: null,
    date: todayISO(),
    shares: null,
    price: null,
    fee: null
  };

  const dateM = txt.match(/(20\d{2})[-/.](\d{1,2})[-/.](\d{1,2})/) || txt.match(/(\d{1,2})[-/.](\d{1,2})[-/.](20\d{2})/);
  if (dateM) {
    if (dateM[1].length === 4) {
      res.date = `${dateM[1]}-${dateM[2].padStart(2, '0')}-${dateM[3].padStart(2, '0')}`;
    } else {
      res.date = `${dateM[3]}-${dateM[2].padStart(2, '0')}-${dateM[1].padStart(2, '0')}`;
    }
  }

  const codeM = txt.match(/(?:代號|編號|Stock|Code|HK)[:：\s]*0?(\d{4,5})/i) || txt.match(/\b(0\d{4}|[1-9]\d{3})\b/);
  if (codeM) res.stockCode = normalizeStockCode(codeM[1]);

  const shM = txt.match(/(?:股數|數量|Quantity|Shares)[:：\s]*([\d,]+)/i) || txt.match(/([\d,]{3,7})\s*(?:股|Shares)/i);
  if (shM) res.shares = parseInt(shM[1].replace(/,/g, ''), 10);

  const priceM = txt.match(/(?:成交價|單價|Price|@)[:：\s]*(?:HK\$|HKD|\$)?\s*(\d+(?:\.\d{1,4})?)/i);
  if (priceM) res.price = parseFloat(priceM[1]);

  const feeM = txt.match(/(?:總費用|手續費|佣金及雜費|Total\s*Charges|Commission)[:：\s]*(?:HK\$|HKD|\$)?\s*(\d+(?:\.\d{1,2})?)/i);
  if (feeM) res.fee = parseFloat(feeM[1]);

  return res;
}

function getTrackerDividendReminder(dateObj = new Date()) {
  const m = dateObj.getMonth() + 1;
  if (m === 4 || m === 5) {
    return {
      active: true,
      period: '中期派息除淨期（4月底）',
      message: '02800 盈富基金通常於每年 4 月底除淨、5 月底派息，記得核對恒生銀行股息通知書並記錄實收股息以扣減持倉成本！'
    };
  }
  if (m === 10 || m === 11) {
    return {
      active: true,
      period: '末期派息除淨期（10月底）',
      message: '02800 盈富基金通常於每年 10 月底除淨、11 月底派息，記得記錄實收股息及恒生代收股息手續費！'
    };
  }
  return { active: false, period: '', message: '' };
}

function generateInitialSampleHistory() {
  // 建立最近 1 年參考日線（首次按「刷新即時股價」後會立即以 Yahoo Finance 2 年真實日線覆蓋）
  const pts = [];
  const baseDate = new Date();
  let price = 20.80;
  for (let i = 260; i >= 0; i--) {
    const d = new Date(baseDate.getTime() - i * 86400000);
    if (d.getDay() === 0 || d.getDay() === 6) continue;
    const wave = Math.sin(i / 22) * 0.16 + Math.cos(i / 47) * 0.08 + 0.012;
    price = clamp(round2(price + wave), 18.4, 25.6);
    const ds = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
    pts.push({ date: ds, close: price });
  }
  return pts;
}

function createSampleData() {
  return {
    schemaVersion: SCHEMA_VERSION,
    appVersion: APP_VERSION,
    exportedAt: new Date().toISOString(),
    settings: {
      brokerPreset: 'HSB_PRESTIGE',
      customFeeConfig: { ...BROKER_PRESETS.HSB_PRESTIGE },
      themeMode: 'SYSTEM',
      colorScheme: 'GREEN_UP_RED_DOWN',
      defaultStockCode: '02800',
      autoRefreshOnLaunch: true,
      alertBreakEven: false,
      alertTargetPrice: null,
      customStocks: []
    },
    marketPrices: { '02800': 23.60 },
    liveQuotes: {
      '02800': { price: 23.60, prevClose: 23.35, change: 0.25, changePct: 1.07, updatedAt: '範例預設（按刷新抓取即時報價）', source: '範例' }
    },
    priceHistoryCache: {
      '02800': { updatedAt: '範例參考（按刷新載入真實 2 年日線）', points: generateInitialSampleHistory() }
    },
    pnlHistory: [
      { date: '2026-08-01', stockCode: '02800', netPnL: -320, livePrice: 21.90 },
      { date: '2026-09-15', stockCode: '02800', netPnL: 480, livePrice: 22.45 },
      { date: '2026-10-20', stockCode: '02800', netPnL: 1120, livePrice: 22.90 },
      { date: '2026-11-30', stockCode: '02800', netPnL: 2150, livePrice: 23.25 },
      { date: '2026-12-28', stockCode: '02800', netPnL: 2749, livePrice: 23.60 }
    ],
    transactions: [
      {
        id: 'sample_tx_1', type: 'BUY', stockCode: '02800', date: '2026-01-15',
        lots: 2, lotSize: 500, shares: 1000, price: 22.50,
        sameDaySellExemptDeposit: false, brokerPresetAtTrade: 'HSB_PRESTIGE',
        feeOverride: null, note: '範例：首注吸納盈富基金'
      },
      {
        id: 'sample_tx_2', type: 'BUY', stockCode: '02800', date: '2026-06-18',
        lots: 1, lotSize: 500, shares: 500, price: 21.80,
        sameDaySellExemptDeposit: false, brokerPresetAtTrade: 'HSB_PRESTIGE',
        feeOverride: null, note: '範例：回調加注一手拉低成本'
      }
    ],
    dividends: [
      {
        id: 'sample_div_1', stockCode: '02800', exDate: '2026-04-29', payDate: '2026-05-29',
        mode: 'PER_SHARE', sharesAtRecord: 1000, dividendPerShare: 0.28,
        grossAmount: 280.0, fee: 30.0, netAmount: 250.0,
        note: '範例：2026年中期派息（恒生代收費 HK$30）'
      },
      {
        id: 'sample_div_2', stockCode: '02800', exDate: '2026-10-29', payDate: '2026-11-30',
        mode: 'PER_SHARE', sharesAtRecord: 1500, dividendPerShare: 0.72,
        grossAmount: 1080.0, fee: 30.0, netAmount: 1050.0,
        note: '範例：2026年末期派息'
      }
    ]
  };
}

function createEmptyData(existingSettings = null) {
  return {
    schemaVersion: SCHEMA_VERSION,
    appVersion: APP_VERSION,
    exportedAt: new Date().toISOString(),
    settings: existingSettings ? { ...existingSettings } : {
      brokerPreset: 'HSB_PRESTIGE',
      customFeeConfig: { ...BROKER_PRESETS.HSB_PRESTIGE },
      themeMode: 'SYSTEM',
      colorScheme: 'GREEN_UP_RED_DOWN',
      defaultStockCode: '02800',
      autoRefreshOnLaunch: true,
      alertBreakEven: false,
      alertTargetPrice: null,
      customStocks: []
    },
    marketPrices: { '02800': 23.00 },
    liveQuotes: {},
    priceHistoryCache: {},
    pnlHistory: [],
    transactions: [],
    dividends: []
  };
}

function generateCSV(data) {
  const headers = ['紀錄類型', '股票代號', '日期', '手數', '股數', '單價/每股息(HK$)', '總金額(HK$)', '手續費(HK$)', '淨額(HK$)', '備註'];
  const rows = [headers];
  const feeConfig = getActiveFeeConfig(data.settings);
  (data.transactions || []).forEach((tx) => {
    const info = getStockInfo(tx.stockCode, data.settings?.customStocks);
    const gross = round2(tx.shares * tx.price);
    const fees = calculateTradeFees({
      type: tx.type, grossAmount: gross, lots: tx.lots, isEtf: info.isEtf,
      sameDaySellExemptDeposit: tx.sameDaySellExemptDeposit,
      feeConfig: BROKER_PRESETS[tx.brokerPresetAtTrade] || feeConfig
    });
    const totalFee = tx.feeOverride !== null && tx.feeOverride !== undefined ? Number(tx.feeOverride) : fees.totalFee;
    const net = tx.type === 'BUY' ? -(gross + totalFee) : (gross - totalFee);
    rows.push([
      tx.type === 'BUY' ? '買入' : '賣出', `'${normalizeStockCode(tx.stockCode)}`, tx.date,
      tx.lots, tx.shares, tx.price, gross, totalFee, round2(net), (tx.note || '').replace(/"/g, '""')
    ]);
  });
  (data.dividends || []).forEach((d) => {
    rows.push([
      '派息', `'${normalizeStockCode(d.stockCode)}`, d.payDate || d.exDate || '', '',
      d.sharesAtRecord || '', d.dividendPerShare || '', d.grossAmount, d.fee, d.netAmount,
      (d.note || '').replace(/"/g, '""')
    ]);
  });
  return '\uFEFF' + rows.map((r) => r.map((c) => `"${c}"`).join(',')).join('\r\n');
}

if (typeof module !== 'undefined' && module.exports) {
  module.exports = {
    APP_VERSION, SCHEMA_VERSION, STOCK_DICTIONARY, BROKER_PRESETS,
    normalizeStockCode, toYahooSymbol, getStockInfo, getActiveFeeConfig,
    calculateTradeFees, calculateDividendFee, calculateCustodyMonths,
    solveSellPriceForNetProceeds, computeStockSummary, simulateAveragingDown,
    fetchLiveQuoteAndHistory, analyzeHistoryRange, parseCantoneseVoiceInput,
    parseHangSengStatementText, getTrackerDividendReminder, createSampleData,
    createEmptyData, generateCSV
  };
}
