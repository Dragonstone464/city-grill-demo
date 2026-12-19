# TradePulse — 5-minute day-trading signals for Android

TradePulse scans **every stock listed on NYSE, Nasdaq, NYSE American and NYSE Arca** (about 5,900 common
stocks, ETFs optional) plus the liquid crypto pairs. It predicts whether each stock in play will **rise or fall
over the next 5 minutes**, and for each signal it shows a confidence and a full explanation.

**Install:** download [`release/TradePulse.apk`](release/TradePulse.apk) on your phone, open it, and allow
"install unknown apps" when Android asks. Requires Android 8.0 or newer.

## How it works
1. **Whole-market scan** (every 5 min by default): the full symbol list comes from the Nasdaq Trader directory
   and is refreshed daily. Real-time quotes for every symbol come from Yahoo Finance in about 6 batch requests:
   price, volume, bid/ask and fundamentals.
2. **In-play filter:** stocks are ranked by relative volume (adjusted for time of day), size of today's move and
   dollar volume. Stocks that are too cheap, too illiquid or have wide spreads are dropped.
3. **1-minute analysis** (every minute) for the top candidates, your pinned symbols and the top crypto pairs.
   It looks at 19 features: 1/5/15-minute momentum, VWAP distance, RSI(7), EMA 9/21, MACD, volume surge,
   buying/selling pressure, range position, 30-minute breakout, Bollinger position, market (SPY/BTC) direction,
   relative strength, gap and day move, open and close timing, and volatility.
4. **Self-learning model:** a logistic-regression model learns from all collected 1-minute bars what happened
   over the following 5 minutes. It is tested walk-forward on the newest 20% of data it has not seen, and the
   whole model is retrained every 20 minutes.
5. **Honest confidence:** the confidence shown is the hit rate that predictions in the same direction and
   probability range achieved on unseen data. If there is no measurable edge, the app says "No edge" instead
   of pretending.
6. **News:** headlines from the last 6 hours (Yahoo Finance and Google News RSS) shift the prediction. Price
   context and fundamentals are shown for each stock: P/E, EPS, market cap, analyst rating, earnings date,
   52-week range and moving averages.
7. **Signals expire after 5 minutes.** Each signal comes with a trade plan: entry, ATR stop, target, a
   5-minute time stop and a position size.

- **Live scanner:** a foreground service keeps scanning every minute while the screen is off. Notifications
  for strong signals expire automatically after 5 minutes. A WorkManager fallback runs every 15 minutes.
- **Track record:** every signal is paper-traded and checked against the real price 5 minutes later.

Data is free and needs no API keys: Nasdaq Trader, Yahoo Finance, Binance / Binance.US. A full scan uses
about 3 MB, so with the live scanner on, use Wi-Fi when you can.

## Build
```bash
cd android-trading-app
./gradlew testDebugUnitTest assembleRelease   # JDK 17+, Android SDK platform 35
```

## Disclaimer
For education only, not financial advice. Predicting the next 5 minutes is close to a coin flip: measured
accuracy is typically 51–56%. Fees and the bid/ask spread can eat a small edge. Check the track record before
risking real money.
