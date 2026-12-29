# 股帳通 v1.2 (StockLedger)

專為香港個人投資者（預設聚焦 **02800 盈富基金**，並支援擴充其他港股）設計的股票記帳、恒生銀行全成本拆解與動態打和價計算 App。

## 專案結構
- `android/` — Android 原生 Kotlin + Jetpack Compose (Material 3 + Galaxy Z Fold 7 雙欄自適應)，固定 `applicationId = "com.personal.stockledger"`
- `web/` — 獨立桌面可安裝 Web PWA（支援離線、JSON/CSV 同步、鍵盤快捷鍵與廣東話語音記帳）
- `.github/workflows/build-apk.yml` — GitHub Actions 自動編譯已簽署 `StockLedger-v1.2.apk` 並發佈至 GitHub Releases
- `.github/workflows/deploy-pages.yml` — 自動部署 Web PWA 至 GitHub Pages

## 核心功能
1. **恒生銀行港股全成本標準**：內置優越理財（存入費 $2.5/手、存倉費 $15/月）、一般客戶（存入費 $5.0/手、存倉費 $25/月）及自訂券商方案；02800 及港股 ETF 自動豁免 0.1% 印花稅。
2. **動態平手價（打和價）與全成本拆解**：自動處理賣出最低佣金 HK$100 分段邊界，提供 0–36 個月存倉費推演滑桿。
3. **跨周期戶口累計帳本**：支援買入、部分賣出、清倉與再買入，保留歷史已實現盈虧與實收股息。
4. **即時市價試算、目標盈利階梯與溝貨模擬器**。
5. **廣東話語音記帳**：支援「今日買咗 2800 兩手 22個半」等自然語句自動解析。
6. **雙端一致 JSON 備份/還原（覆蓋或合併）與 Excel CSV 報表匯出**。
