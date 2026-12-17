package com.ethassistant.app

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Deterministic indicator and multi-timeframe signal engine. Score is not a win-rate. */
data class IndicatorSet(
    val ema5: Double,
    val ema10: Double,
    val ema20: Double,
    val rsi14: Double,
    val adx14: Double,
    val atr14: Double,
    val bollUpper: Double,
    val bollMiddle: Double,
    val bollLower: Double,
    val volumeRatio: Double
)

data class TimeframeAnalysis(
    val label: String,
    val trend: String,
    val marketState: String,
    val indicators: IndicatorSet?,
    val score: Int,
    val note: String,
    val available: Boolean
)

data class SignalReport(
    val direction: String,
    val score: Int,
    val confidenceLabel: String,
    val marketState: String,
    val reason: String,
    val risk: String,
    val invalidation: String,
    val timeframes: List<TimeframeAnalysis>
)

object AnalysisEngine {
    fun analyze(snapshot: MarketSnapshot): SignalReport {
        val results = snapshot.timeframes.map { analyzeTimeframe(it) }
        val usable = results.filter { it.available }
        if (usable.isEmpty()) return SignalReport(
            "观望", 0, "数据不足", "无法判断", "有效收盘K线不足，暂不生成方向信号。",
            "避免依据不完整数据决策。", "等待各周期获得足够的已收盘K线。", results
        )

        // Longer context receives more weight; short intervals refine rather than override it.
        val weights = mapOf("1mon" to 2, "1week" to 3, "1day" to 4, "4hour" to 4,
            "60min" to 3, "30min" to 2, "15min" to 2, "5min" to 1, "1min" to 1)
        val byCode = snapshot.timeframes.associateBy { it.period }
        val weighted = results.mapNotNull { r ->
            val code = byCode.entries.firstOrNull { it.value.label == r.label }?.key ?: return@mapNotNull null
            if (!r.available) null else r.score * (weights[code] ?: 1)
        }
        val weightTotal = results.filter { it.available }.sumOf { r ->
            val code = snapshot.timeframes.firstOrNull { it.label == r.label }?.period
            weights[code] ?: 1
        }.coerceAtLeast(1)
        val aggregate = (weighted.sum().toDouble() / weightTotal).toInt().coerceIn(-100, 100)
        val direction = when {
            aggregate >= 22 -> "做多倾向"
            aggregate <= -22 -> "做空倾向"
            else -> "观望"
        }
        val dominant = results.filter { it.available && it.label in listOf("1日", "4小时", "1小时") }
        val trendConflict = dominant.map { it.score.sign() }.distinct().size > 1
        val score = abs(aggregate)
        val state = when {
            results.any { it.marketState == "异常波动" } -> "异常波动风险"
            results.count { it.marketState == "突破" } >= 2 -> "多周期突破"
            results.count { it.marketState == "上涨趋势" || it.marketState == "下跌趋势" } >= 4 -> "趋势环境"
            else -> "震荡/混合环境"
        }
        val technicalReasons = results.filter { it.available }.sortedByDescending { abs(it.score) }
            .take(3).joinToString("；") { "${it.label}${it.trend}" }
            .ifBlank { "多周期指标尚未形成一致证据" }
        val aux = snapshot.auxiliary
        val auxReasons = buildList {
            aux.oiAmountEth?.let { add("OI ${fmt(it)} ETH") }
            aux.fundingRate?.let { add("资金费率 ${fmt(it * 100)}%") }
            aux.eliteAccountBuyRatio?.let { buy -> aux.eliteAccountSellRatio?.let { add("大户账户多/空 ${fmt(buy * 100)}/${fmt(it * 100)}%") } }
            aux.elitePositionBuyRatio?.let { buy -> aux.elitePositionSellRatio?.let { add("大户持仓多/空 ${fmt(buy * 100)}/${fmt(it * 100)}%") } }
        }.joinToString("；")
        val reasons = if (auxReasons.isBlank()) technicalReasons else "$technicalReasons；辅助数据：$auxReasons"
        val risk = buildString {
            append("评分是规则化信号强度，不是历史胜率。")
            if (trendConflict) append("1日、4小时、1小时方向存在分歧，降低信号可靠性。")
            if (results.any { !it.available }) append("部分周期数据不足，未计入评分。")
            if (results.any { it.marketState == "异常波动" }) append("检测到异常波动，谨慎对待追价信号。")
            aux.fundingRate?.let { if (abs(it) >= 0.0005) append("资金费率绝对值偏高，注意单边持仓拥挤风险。") }
            if (aux.errors.isNotEmpty()) append("部分辅助数据不可用，未将缺失项纳入判断。")
        }
        val invalidation = when (direction) {
            "做多倾向" -> "15分钟已收盘结构转为连续低点下移，或价格跌破最近20根15分钟K线低点区域。"
            "做空倾向" -> "15分钟已收盘结构转为连续高点上移，或价格突破最近20根15分钟K线高点区域。"
            else -> "等待至少1小时与4小时方向趋于一致，并出现已收盘K线确认。"
        }
        return SignalReport(direction, score, when {
            score >= 55 && !trendConflict -> "较强规则信号"
            score >= 35 -> "一般规则信号"
            else -> "弱信号"
        }, state, reasons, risk, invalidation, results)
    }

    private fun analyzeTimeframe(frame: TimeframeData): TimeframeAnalysis {
        val c = frame.candles
        if (c.size < 35) return TimeframeAnalysis(
            frame.label, "数据不足", "无法判断", null, 0,
            frame.error?.let { "接口暂不可用：$it" } ?: "已收盘K线${c.size}根，至少需要35根。", false
        )
        val closes = c.map { it.close }
        val ema5 = ema(closes, 5)
        val ema10 = ema(closes, 10)
        val ema20 = ema(closes, 20)
        val rsi = rsi(closes, 14)
        val atr = atr(c, 14)
        val adx = adx(c, 14)
        val last = c.last()
        val typicalVolume = c.takeLast(21).dropLast(1).map { it.amountEth }.average()
        val volumeRatio = if (typicalVolume > 0) last.amountEth / typicalVolume else 0.0
        val recent = closes.takeLast(20)
        val middle = recent.average()
        val variance = recent.map { (it - middle) * (it - middle) }.average()
        val deviation = sqrt(max(0.0, variance))
        val upper = middle + 2.0 * deviation
        val lower = middle - 2.0 * deviation
        val slope = if (ema20.size >= 4) ema20.last() - ema20[ema20.size - 4] else 0.0
        val alignedUp = ema5.last() > ema10.last() && ema10.last() > ema20.last()
        val alignedDown = ema5.last() < ema10.last() && ema10.last() < ema20.last()
        val trend = when {
            alignedUp && slope > 0 -> "上涨趋势"
            alignedDown && slope < 0 -> "下跌趋势"
            else -> "震荡/混合"
        }
        val abnormal = atr > 0 && atr / last.close > 0.035
        val breakout = last.close > upper || last.close < lower
        val state = when {
            abnormal -> "异常波动"
            breakout -> "突破"
            trend == "上涨趋势" && adx >= 18 -> "上涨趋势"
            trend == "下跌趋势" && adx >= 18 -> "下跌趋势"
            else -> "震荡"
        }
        var score = 0
        if (alignedUp) score += 28
        if (alignedDown) score -= 28
        if (slope > 0) score += 12 else if (slope < 0) score -= 12
        if (rsi >= 55) score += 12 else if (rsi <= 45) score -= 12
        if (last.close > middle) score += 8 else if (last.close < middle) score -= 8
        if (adx >= 20) score = (score * 1.15).toInt()
        if (volumeRatio >= 1.5) score += if (last.close >= last.open) 8 else -8
        if (abnormal) score = (score * 0.65).toInt()
        val note = "EMA5/10/20=${if (alignedUp) "多头排列" else if (alignedDown) "空头排列" else "未排列"}；RSI=${fmt(rsi)}；ADX=${fmt(adx)}；ATR=${fmt(atr)}；ETH成交量/前20根均量=${fmt(volumeRatio)}倍。"
        return TimeframeAnalysis(
            frame.label, trend, state,
            IndicatorSet(ema5.last(), ema10.last(), ema20.last(), rsi, adx, atr, upper, middle, lower, volumeRatio),
            score.coerceIn(-100, 100), note, true
        )
    }

    private fun ema(values: List<Double>, period: Int): List<Double> {
        val alpha = 2.0 / (period + 1.0)
        val out = ArrayList<Double>(values.size)
        var current = values.first()
        values.forEachIndexed { i, value ->
            current = if (i == 0) value else alpha * value + (1.0 - alpha) * current
            out.add(current)
        }
        return out
    }

    private fun rsi(values: List<Double>, period: Int): Double {
        var gain = 0.0; var loss = 0.0
        for (i in 1..period) {
            val d = values[i] - values[i - 1]
            if (d >= 0) gain += d else loss -= d
        }
        var avgGain = gain / period; var avgLoss = loss / period
        for (i in period + 1 until values.size) {
            val d = values[i] - values[i - 1]
            avgGain = (avgGain * (period - 1) + max(0.0, d)) / period
            avgLoss = (avgLoss * (period - 1) + max(0.0, -d)) / period
        }
        return when {
            avgLoss == 0.0 && avgGain == 0.0 -> 50.0
            avgLoss == 0.0 -> 100.0
            else -> 100.0 - 100.0 / (1.0 + avgGain / avgLoss)
        }
    }

    private fun trueRanges(c: List<Candle>): List<Double> = c.mapIndexed { i, x ->
        if (i == 0) x.high - x.low else max(x.high - x.low,
            max(abs(x.high - c[i - 1].close), abs(x.low - c[i - 1].close)))
    }

    private fun atr(c: List<Candle>, period: Int): Double {
        val tr = trueRanges(c)
        var value = tr.take(period).average()
        for (i in period until tr.size) value = (value * (period - 1) + tr[i]) / period
        return value
    }

    private fun adx(c: List<Candle>, period: Int): Double {
        if (c.size < period * 2 + 1) return 0.0
        val plus = ArrayList<Double>(); val minus = ArrayList<Double>(); val tr = ArrayList<Double>()
        for (i in 1 until c.size) {
            val up = c[i].high - c[i - 1].high
            val down = c[i - 1].low - c[i].low
            plus.add(if (up > down && up > 0) up else 0.0)
            minus.add(if (down > up && down > 0) down else 0.0)
            tr.add(max(c[i].high - c[i].low, max(abs(c[i].high - c[i - 1].close), abs(c[i].low - c[i - 1].close))))
        }
        var smTr = tr.take(period).sum(); var smPlus = plus.take(period).sum(); var smMinus = minus.take(period).sum()
        val dx = ArrayList<Double>()
        for (i in period until tr.size) {
            if (i > period) {
                smTr = smTr - smTr / period + tr[i]
                smPlus = smPlus - smPlus / period + plus[i]
                smMinus = smMinus - smMinus / period + minus[i]
            }
            val pdi = if (smTr > 0) 100.0 * smPlus / smTr else 0.0
            val mdi = if (smTr > 0) 100.0 * smMinus / smTr else 0.0
            val sum = pdi + mdi
            dx.add(if (sum > 0) 100.0 * abs(pdi - mdi) / sum else 0.0)
        }
        return if (dx.isEmpty()) 0.0 else dx.takeLast(period).average().coerceIn(0.0, 100.0)
    }

    private fun Int.sign(): Int = when { this > 0 -> 1; this < 0 -> -1; else -> 0 }
    private fun fmt(value: Double): String = String.format(java.util.Locale.US, "%.2f", value)
}
