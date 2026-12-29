/**
 * 股帳通 v1.2 (StockLedger) — 核心金融計算引擎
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

function getStockInfo(code, customStocks = []) {
  const norm = normalizeStockCode(code);
  const custom = (customStocks || []).find((s) => normalizeStockCode(s.code) === norm);
  if (custom) return { ...custom, code: norm };
  if (STOCK_DICTIONARY[norm]) return STOCK_DICTIONARY[norm];
  // 常見港股 ETF 區段（28xx / 30xx / 31xx / 34xx）預設免印花稅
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

/**
 * 計算單筆交易費用明細（買入或賣出）
 */
function calculateTradeFees({ type, grossAmount, lots, isEtf, sameDaySellExemptDeposit = false, feeConfig }) {
  const gross = Math.max(0, Number(grossAmount) || 0);
  if (gross <= 0) {
    return {
      commission: 0,
      depositFee: 0,
      sfcLevy: 0,
      hkexFee: 0,
      afrcLevy: 0,
      stampDuty: 0,
      statutoryTotal: 0,
      totalFee: 0
    };
  }
  const commission = round2(Math.max(gross * feeConfig.commissionRate, feeConfig.commissionMin));
  let depositFee = 0;
  if (type === 'BUY' && !sameDaySellExemptDeposit && lots > 0) {
    const rawDep = lots * feeConfig.depositFeePerLot;
    depositFee = round2(clamp(rawDep, feeConfig.depositFeeMin, feeConfig.depositFeeMax));
  }
  const sfcLevy = round2(gross * feeConfig.sfcLevyRate);
  const hkexFee = round2(gross * feeConfig.hkexFeeRate);
  const afrcLevy = round2(gross * feeConfig.afrcLevyRate);
  const stampDuty = isEtf ? 0 : Math.ceil(gross * feeConfig.stampDutyRate);
  const statutoryTotal = round2(sfcLevy + hkexFee + afrcLevy + stampDuty);
  const totalFee = round2(commission + depositFee + statutoryTotal);

  return {
    commission,
    depositFee,
    sfcLevy,
    hkexFee,
    afrcLevy,
    stampDuty,
    statutoryTotal,
    totalFee
  };
}

/**
 * 計算代收股息手續費
 */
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
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

/**
 * 計算歷經應計存倉費月數：
 * 逐月檢查由首次買入月至結算日（預設今日），
 * 若該月內曾持有股數 > 0 或有交易，則計 1 個月存倉費；否則不計費。
 */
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
      if (!tym) {
        txPtr++;
        continue;
      }
      const tidx = ymIndex(tym.y, tym.m);
      if (tidx > idx) break;
      if (tidx === idx) {
        hadActivityOrHolding = true;
      }
      const tx = sortedTxs[txPtr];
      if (tx.type === 'BUY') {
        runningShares += Number(tx.shares) || 0;
      } else if (tx.type === 'SELL') {
        runningShares = Math.max(0, runningShares - (Number(tx.shares) || 0));
      }
      if (runningShares > 0 && tidx === idx) {
        hadActivityOrHolding = true;
      }
      txPtr++;
    }
    if (hadActivityOrHolding) {
      chargeableMonths++;
    }
  }
  return chargeableMonths;
}

/**
 * 反推計算達到目標淨套現額 R 所需的最低每股賣出價（精準處理最低 $100 佣金分段與印花稅進位）
 */
function solveSellPriceForNetProceeds({ shares, requiredNetProceeds, isEtf, feeConfig }) {
  const S = Number(shares) || 0;
  const R = Number(requiredNetProceeds) || 0;
  if (S <= 0 || R <= 0) return 0;

  const commRate = feeConfig.commissionRate;
  const commMin = feeConfig.commissionMin;
  const otherRate = feeConfig.sfcLevyRate + feeConfig.hkexFeeRate + feeConfig.afrcLevyRate;
  const stampRate = isEtf ? 0 : feeConfig.stampDutyRate;

  // 解析法求初始估計
  let estG;
  const gMinComm = (R + commMin) / (1 - otherRate - stampRate);
  if (gMinComm * commRate <= commMin + 1e-6) {
    estG = gMinComm;
  } else {
    estG = R / (1 - commRate - otherRate - stampRate);
  }

  // 二分法在 [low, high] 精準鎖定令 (S*P - sellFee(S*P)) >= R 的最低價
  let low = Math.max(0, (estG - 100) / S);
  let high = (estG + 200) / S;

  const netAt = (price) => {
    const g = S * price;
    const f = calculateTradeFees({
      type: 'SELL',
      grossAmount: g,
      lots: 0,
      isEtf,
      feeConfig
    }).totalFee;
    return g - f;
  };

  while (netAt(high) < R) {
    high *= 1.5;
    if (high > 1e9) break;
  }

  for (let i = 0; i < 60; i++) {
    const mid = (low + high) / 2;
    if (netAt(mid) >= R) {
      high = mid;
    } else {
      low = mid;
    }
  }
  // 向上取至小數點後 4 位（港股報價精準顯示至 3-4 位）
  return Math.ceil(high * 10000) / 10000;
}

/**
 * 計算指定股票完整帳本摘要、成本拆解、打和價與即時市價試算
 */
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
  let openBuyFeeBreakdown = {
    commission: 0,
    depositFee: 0,
    sfcLevy: 0,
    hkexFee: 0,
    afrcLevy: 0,
    stampDuty: 0
  };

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
      ...tx,
      shares,
      lots,
      gross,
      fees: calcFees,
      totalFee,
      netCashFlow: tx.type === 'BUY' ? -(gross + totalFee) : (gross - totalFee),
      txRealizedPnL
    };
  });

  // 存倉費計算
  const accruedCustodyMonths = calculateCustodyMonths(stockTxs, asOfDate || todayISO());
  const accruedCustodyFee = round2(accruedCustodyMonths * feeConfig.monthlyCustodyFee);
  const simExtraMonths = currentShares > 0 ? Math.max(0, Number(extraHoldMonths) || 0) : 0;
  const simulatedExtraCustodyFee = round2(simExtraMonths * feeConfig.monthlyCustodyFee);
  const totalCustodyMonths = accruedCustodyMonths + simExtraMonths;
  const totalCustodyFee = round2(accruedCustodyFee + simulatedExtraCustodyFee);

  // 派息計算
  let totalGrossDividends = 0;
  let totalDividendFees = 0;
  let totalNetDividends = 0;
  stockDivs.forEach((d) => {
    totalGrossDividends += Number(d.grossAmount) || 0;
    totalDividendFees += Number(d.fee) || 0;
    totalNetDividends += Number(d.netAmount) || 0;
  });
  totalGrossDividends = round2(totalGrossDividends);
  totalDividendFees = round2(totalDividendFees);
  totalNetDividends = round2(totalNetDividends);

  // 持倉平均買入價（未含費）
  const avgBuyPrice = currentShares > 0 ? openBuyGross / currentShares : 0;
  // 淨投入成本（需靠賣出淨套現收回的金額）
  const netCostToRecover = round2(openBuyGross + openBuyFees + totalCustodyFee - totalNetDividends);
  const baseCostToRecover = round2(openBuyGross + openBuyFees + accruedCustodyFee - totalNetDividends);

  // 動態打和價（含模擬額外持有月數）
  const breakEvenPrice = currentShares > 0
    ? solveSellPriceForNetProceeds({
        shares: currentShares,
        requiredNetProceeds: netCostToRecover,
        isEtf: stockInfo.isEtf,
        feeConfig
      })
    : 0;

  const baseBreakEvenPrice = currentShares > 0
    ? solveSellPriceForNetProceeds({
        shares: currentShares,
        requiredNetProceeds: baseCostToRecover,
        isEtf: stockInfo.isEtf,
        feeConfig
      })
    : 0;

  // 在打和價賣出時的預計賣出費用
  const breakEvenSellGross = round2(currentShares * breakEvenPrice);
  const breakEvenSellFees = currentShares > 0
    ? calculateTradeFees({
        type: 'SELL',
        grossAmount: breakEvenSellGross,
        lots: currentShares / stockInfo.lotSize,
        isEtf: stockInfo.isEtf,
        feeConfig
      })
    : calculateTradeFees({ type: 'SELL', grossAmount: 0, lots: 0, isEtf: stockInfo.isEtf, feeConfig });

  // 即時市價試算
  const livePrice = Number(marketPrice) || (avgBuyPrice > 0 ? round2(avgBuyPrice) : 0);
  const marketValue = round2(currentShares * livePrice);
  const estLiveSellFees = currentShares > 0 && livePrice > 0
    ? calculateTradeFees({
        type: 'SELL',
        grossAmount: marketValue,
        lots: currentShares / stockInfo.lotSize,
        isEtf: stockInfo.isEtf,
        feeConfig
      })
    : calculateTradeFees({ type: 'SELL', grossAmount: 0, lots: 0, isEtf: stockInfo.isEtf, feeConfig });

  const liveNetCashOut = currentShares > 0 ? round2(marketValue - estLiveSellFees.totalFee) : 0;
  // 現時帳面淨盈虧（持倉即時套現淨額 - 持倉成本 - 累計存倉費 + 累計實收股息）
  const unrealizedNetPnL = currentShares > 0
    ? round2(liveNetCashOut - baseCostToRecover)
    : 0;
  const unrealizedNetPnLPct = (openBuyGross + openBuyFees) > 0
    ? (unrealizedNetPnL / (openBuyGross + openBuyFees)) * 100
    : 0;

  // 戶口累計總盈虧（跨周期：已實現盈虧 + 現時未實現淨盈虧；若已清倉則為 已實現 + 實收股息 - 累計存倉費）
  const accountTotalPnL = currentShares > 0
    ? round2(realizedPnL + unrealizedNetPnL)
    : round2(realizedPnL + totalNetDividends - accruedCustodyFee);

  const totalCapitalDeployed = round2(totalBuyGross + totalBuyFees);
  const accountTotalPnLPct = totalCapitalDeployed > 0
    ? (accountTotalPnL / totalCapitalDeployed) * 100
    : 0;

  // 距離打和價差距
  const diffFromLivePrice = currentShares > 0 ? round2(breakEvenPrice - livePrice) : 0;
  const diffFromLivePct = currentShares > 0 && livePrice > 0 ? ((breakEvenPrice - livePrice) / livePrice) * 100 : 0;
  const diffFromAvgBuy = currentShares > 0 ? round2(breakEvenPrice - avgBuyPrice) : 0;
  const diffFromAvgBuyPct = currentShares > 0 && avgBuyPrice > 0 ? ((breakEvenPrice - avgBuyPrice) / avgBuyPrice) * 100 : 0;

  // 目標盈利階梯試算表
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
        return {
          ...row,
          targetPrice,
          vsLivePct
        };
      })
    : [];

  return {
    stockCode: normCode,
    stockInfo,
    feeConfig,
    currentShares,
    currentLots: stockInfo.lotSize > 0 ? currentShares / stockInfo.lotSize : 0,
    avgBuyPrice,
    openBuyGross: round2(openBuyGross),
    openBuyFees: round2(openBuyFees),
    openBuyFeeBreakdown: {
      commission: round2(openBuyFeeBreakdown.commission),
      depositFee: round2(openBuyFeeBreakdown.depositFee),
      sfcLevy: round2(openBuyFeeBreakdown.sfcLevy),
      hkexFee: round2(openBuyFeeBreakdown.hkexFee),
      afrcLevy: round2(openBuyFeeBreakdown.afrcLevy),
      stampDuty: round2(openBuyFeeBreakdown.stampDuty)
    },
    accruedCustodyMonths,
    accruedCustodyFee,
    simExtraMonths,
    simulatedExtraCustodyFee,
    totalCustodyMonths,
    totalCustodyFee,
    totalGrossDividends,
    totalDividendFees,
    totalNetDividends,
    netCostToRecover,
    baseCostToRecover,
    breakEvenPrice,
    baseBreakEvenPrice,
    breakEvenSellFees,
    livePrice,
    marketValue,
    estLiveSellFees,
    liveNetCashOut,
    unrealizedNetPnL,
    unrealizedNetPnLPct,
    realizedPnL: round2(realizedPnL),
    accountTotalPnL,
    accountTotalPnLPct,
    totalBuyGross: round2(totalBuyGross),
    totalBuyFees: round2(totalBuyFees),
    totalSellGross: round2(totalSellGross),
    totalSellFees: round2(totalSellFees),
    diffFromLivePrice,
    diffFromLivePct,
    diffFromAvgBuy,
    diffFromAvgBuyPct,
    targetLadder,
    enrichedTxs,
    dividends: stockDivs
  };
}

/**
 * 溝貨模擬器：假設再買入 addLots 手 @ addPrice，對比前後平均成本與新平手價
 */
function simulateAveragingDown({ summary, addLots, addPrice, sameDayExempt = false }) {
  const lots = Math.max(0, Number(addLots) || 0);
  const price = Math.max(0, Number(addPrice) || 0);
  if (lots <= 0 || price <= 0) return null;

  const addShares = lots * summary.stockInfo.lotSize;
  const addGross = round2(addShares * price);
  const addFees = calculateTradeFees({
    type: 'BUY',
    grossAmount: addGross,
    lots,
    isEtf: summary.stockInfo.isEtf,
    sameDaySellExemptDeposit: sameDayExempt,
    feeConfig: summary.feeConfig
  });

  const newShares = summary.currentShares + addShares;
  const newOpenBuyGross = round2(summary.openBuyGross + addGross);
  const newOpenBuyFees = round2(summary.openBuyFees + addFees.totalFee);
  const newAvgBuyPrice = newShares > 0 ? newOpenBuyGross / newShares : 0;
  const newNetCostToRecover = round2(newOpenBuyGross + newOpenBuyFees + summary.totalCustodyFee - summary.totalNetDividends);

  const newBreakEvenPrice = solveSellPriceForNetProceeds({
    shares: newShares,
    requiredNetProceeds: newNetCostToRecover,
    isEtf: summary.stockInfo.isEtf,
    feeConfig: summary.feeConfig
  });

  return {
    addShares,
    addGross,
    addFee: addFees.totalFee,
    addTotalOutlay: round2(addGross + addFees.totalFee),
    newShares,
    newLots: newShares / summary.stockInfo.lotSize,
    newAvgBuyPrice,
    avgBuyPriceDelta: round2(newAvgBuyPrice - summary.avgBuyPrice),
    newBreakEvenPrice,
    breakEvenDelta: round2(newBreakEvenPrice - summary.breakEvenPrice)
  };
}

/**
 * 廣東話語音記帳解析器
 * 支援例子：「今日買咗 2800 兩手 22個半」、「尋日賣出 02800 一手 24蚊8毫」、「買 700 3手 380.5」
 */
function parseCantoneseVoiceInput(transcript) {
  const raw = String(transcript || '').trim();
  const result = {
    raw,
    type: null,
    stockCode: null,
    lots: null,
    price: null,
    date: todayISO()
  };
  if (!raw) return result;

  // 1. 日期解析
  const now = new Date();
  if (/尋日|琴日|昨日|昨天/.test(raw)) {
    now.setDate(now.getDate() - 1);
  } else if (/前日|前天/.test(raw)) {
    now.setDate(now.getDate() - 2);
  }
  result.date = `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`;

  // 2. 買賣方向
  if (/賣出|賣咗|沽出|沽咗|賣|沽|sell/i.test(raw)) {
    result.type = 'SELL';
  } else if (/買入|買咗|入貨|買|入|buy/i.test(raw)) {
    result.type = 'BUY';
  }

  // 中文數字轉阿拉伯數字輔助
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
      const tens = a ? (cnMap[a] || 1) : 1;
      const ones = b ? (cnMap[b] || 0) : 0;
      return tens * 10 + ones;
    }
    let val = 0;
    for (const ch of str) {
      if (cnMap[ch] !== undefined) val = val * 10 + cnMap[ch];
    }
    return val > 0 ? val : null;
  }

  // 3. 股票代號（3-5位數字，優先匹配常見代號或「號」前數字）
  let working = raw;
  const codeMatch = working.match(/(?:^|[^\d.])(\d{3,5})(?:號|号)?(?=$|[^\d.])/);
  if (codeMatch) {
    result.stockCode = normalizeStockCode(codeMatch[1]);
    working = working.replace(codeMatch[0], ' ');
  }

  // 4. 手數（例如「兩手」、「3手」、「10手」）
  const lotsMatch = working.match(/(\d+|[一二兩两三四五六七八九十廿卅]+)\s*手/);
  if (lotsMatch) {
    const parsedLots = parseCnInt(lotsMatch[1]);
    if (parsedLots && parsedLots > 0) result.lots = parsedLots;
    working = working.replace(lotsMatch[0], ' ');
  }

  // 5. 價格（例如「22個半」、「24蚊8毫」、「23.45」、「24蚊」）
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
      if (decMatch) {
        result.price = parseFloat(decMatch[1]);
      } else {
        const numMatch = working.match(/(\d{1,4})/);
        if (numMatch) {
          result.price = parseFloat(numMatch[1]);
        }
      }
    }
  }

  return result;
}

/**
 * 檢查是否處於 02800 盈富基金半年除淨提示期（每年 4 月及 10 月）
 */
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

/**
 * 建立預設範例資料（方便即時體驗，亦可一鍵清空）
 */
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
      customStocks: []
    },
    marketPrices: {
      '02800': 23.60
    },
    transactions: [
      {
        id: 'sample_tx_1',
        type: 'BUY',
        stockCode: '02800',
        date: '2026-01-15',
        lots: 2,
        lotSize: 500,
        shares: 1000,
        price: 22.50,
        sameDaySellExemptDeposit: false,
        brokerPresetAtTrade: 'HSB_PRESTIGE',
        feeOverride: null,
        note: '範例：首注吸納盈富基金'
      },
      {
        id: 'sample_tx_2',
        type: 'BUY',
        stockCode: '02800',
        date: '2026-06-18',
        lots: 1,
        lotSize: 500,
        shares: 500,
        price: 21.80,
        sameDaySellExemptDeposit: false,
        brokerPresetAtTrade: 'HSB_PRESTIGE',
        feeOverride: null,
        note: '範例：回調加注一手拉低成本'
      }
    ],
    dividends: [
      {
        id: 'sample_div_1',
        stockCode: '02800',
        exDate: '2026-04-29',
        payDate: '2026-05-29',
        mode: 'PER_SHARE',
        sharesAtRecord: 1000,
        dividendPerShare: 0.28,
        grossAmount: 280.0,
        fee: 30.0,
        netAmount: 250.0,
        note: '範例：2026年中期派息（恒生代收費 HK$30）'
      },
      {
        id: 'sample_div_2',
        stockCode: '02800',
        exDate: '2026-10-29',
        payDate: '2026-11-30',
        mode: 'PER_SHARE',
        sharesAtRecord: 1500,
        dividendPerShare: 0.72,
        grossAmount: 1080.0,
        fee: 30.0,
        netAmount: 1050.0,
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
      customStocks: []
    },
    marketPrices: { '02800': 23.00 },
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
      type: tx.type,
      grossAmount: gross,
      lots: tx.lots,
      isEtf: info.isEtf,
      sameDaySellExemptDeposit: tx.sameDaySellExemptDeposit,
      feeConfig: BROKER_PRESETS[tx.brokerPresetAtTrade] || feeConfig
    });
    const totalFee = tx.feeOverride !== null && tx.feeOverride !== undefined ? Number(tx.feeOverride) : fees.totalFee;
    const net = tx.type === 'BUY' ? -(gross + totalFee) : (gross - totalFee);
    rows.push([
      tx.type === 'BUY' ? '買入' : '賣出',
      `'${normalizeStockCode(tx.stockCode)}`,
      tx.date,
      tx.lots,
      tx.shares,
      tx.price,
      gross,
      totalFee,
      round2(net),
      (tx.note || '').replace(/"/g, '""')
    ]);
  });

  (data.dividends || []).forEach((d) => {
    rows.push([
      '派息',
      `'${normalizeStockCode(d.stockCode)}`,
      d.payDate || d.exDate || '',
      '',
      d.sharesAtRecord || '',
      d.dividendPerShare || '',
      d.grossAmount,
      d.fee,
      d.netAmount,
      (d.note || '').replace(/"/g, '""')
    ]);
  });

  return '\uFEFF' + rows.map((r) => r.map((c) => `"${c}"`).join(',')).join('\r\n');
}

if (typeof module !== 'undefined' && module.exports) {
  module.exports = {
    APP_VERSION,
    SCHEMA_VERSION,
    STOCK_DICTIONARY,
    BROKER_PRESETS,
    normalizeStockCode,
    getStockInfo,
    getActiveFeeConfig,
    calculateTradeFees,
    calculateDividendFee,
    calculateCustodyMonths,
    solveSellPriceForNetProceeds,
    computeStockSummary,
    simulateAveragingDown,
    parseCantoneseVoiceInput,
    getTrackerDividendReminder,
    createSampleData,
    createEmptyData,
    generateCSV
  };
}
