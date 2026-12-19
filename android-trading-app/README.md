# TradePulse — AI-style trading signals for Android

TradePulse scans a watchlist of stocks and crypto, in the app and in the background, and shows what to
**buy / sell / hold**, with a confidence score and a full explanation for each signal.

**Install:** download [`release/TradePulse.apk`](release/TradePulse.apk) on your phone, open it, and allow
"install unknown apps" for your browser or file manager when Android asks. Requires Android 8.0 or newer.

## What it does
- **12 strategies:** trend following (EMA 9/21, SMA 50/200), MACD, RSI, Bollinger Bands (with squeeze
  detection), stochastic, Donchian breakout with volume confirmation, OBV volume and divergence, ADX/DMI,
  intraday VWAP, candlestick patterns, relative strength against SPY or BTC, and news sentiment.
- **Regime detection:** ADX classifies the market as trending or range-bound. Trend tools get more weight in
  trends, oscillators more in ranges.
- **Multiple timeframes:** 5-minute intraday bars, daily bars and news are blended according to your style
  (day or swing trading).
- **Confidence score:** combines signal strength, how many strategies agree, whether the timeframes align, and a
  **backtest** of how often similar past signals were right.
- **Trade plan:** entry, ATR-based stop loss, targets at 1.5R and 3R, and a position size based on your account
  size and risk per trade.
- **Background scanning:** WorkManager runs every 15 min to 2 h, survives reboots, and sends a notification for
  new high-confidence signals.
- **Track record:** every signal is paper-traded automatically, so you can check whether the signals actually
  make money before you use real money.
- **Watchlist search** for any Yahoo Finance symbol, plus an in-app **strategy guide** with day-trading rules.

Data: Yahoo Finance (with a Binance / Binance.US fallback for crypto), Yahoo Finance and Google News RSS.
Free, no API keys. Prices may be delayed.

## Build
```bash
cd android-trading-app
./gradlew testDebugUnitTest assembleRelease   # needs JDK 17+ and the Android SDK (platform 35)
```

## Disclaimer
For education only, not financial advice. No algorithm can guarantee profits, and day trading can lose money
fast. Always use a stop loss.
