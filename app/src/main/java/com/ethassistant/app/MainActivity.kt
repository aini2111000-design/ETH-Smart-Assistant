package com.ethassistant.app

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadScheduledExecutor()
    private lateinit var statusText: TextView
    private lateinit var content: LinearLayout
    private lateinit var refreshButton: Button
    @Volatile private var loading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
        executor.scheduleWithFixedDelay({ refreshMarket(false) }, 0, 60, TimeUnit.SECONDS)
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 16)
            setBackgroundColor(Color.rgb(15, 23, 42))
        }
        // Apply system-bar insets so Android 15 edge-to-edge does not cover the content.
        val baseLeft = 20; val baseTop = 16; val baseRight = 20; val baseBottom = 16
        root.setOnApplyWindowInsetsListener { view, insets ->
            view.setPadding(baseLeft + insets.systemWindowInsetLeft,
                baseTop + insets.systemWindowInsetTop,
                baseRight + insets.systemWindowInsetRight,
                baseBottom + insets.systemWindowInsetBottom)
            insets
        }
        val scroll = ScrollView(this)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        refreshButton = Button(this).apply {
            text = "立即刷新"
            setOnClickListener { refreshMarket(true) }
        }
        root.addView(refreshButton)
        setContentView(root)
        addText("ETH 智能行情助手", 25f, Color.WHITE, true)
        addText("HTX · ETH-USDT U本位永续 · 只提供信号，不自动交易", 13f, Color.LTGRAY)
        statusText = addText("系统状态：正在连接HTX...", 14f, Color.YELLOW)
        addText("实时合约价格", 17f, Color.WHITE, true)
        addText("等待行情数据", 27f, Color.rgb(34, 211, 238), true)
    }

    private fun addText(text: String, size: Float, color: Int, bold: Boolean = false): TextView {
        return TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 8, 0, 8)
            content.addView(this)
        }
    }

    private fun refreshMarket(userRequested: Boolean) {
        if (loading) return
        loading = true
        runOnUiThread {
            statusText.text = if (userRequested) "系统状态：正在手动刷新..." else "系统状态：正在获取行情..."
            refreshButton.isEnabled = false
        }
        executor.execute {
            try {
                val snapshot = MarketData.fetchSnapshot()
                val report = AnalysisEngine.analyze(snapshot)
                runOnUiThread { render(snapshot, report) }
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "刷新失败：${e.message ?: "网络或数据异常"}。保留上次成功数据。"
                    statusText.setTextColor(Color.rgb(248, 113, 113))
                }
            } finally {
                loading = false
                runOnUiThread { refreshButton.isEnabled = true }
            }
        }
    }

    private fun render(snapshot: MarketSnapshot, report: SignalReport) {
        content.removeAllViews()
        addText("ETH 智能行情助手", 25f, Color.WHITE, true)
        addText("HTX · ETH-USDT U本位永续 · 只提供信号，不自动交易", 13f, Color.LTGRAY)
        statusText = addText("系统状态：HTX连接成功 · ${snapshot.fetchedAt}", 13f, Color.rgb(74, 222, 128))
        addText("实时合约价格", 17f, Color.WHITE, true)
        addText(String.format(Locale.US, "%.2f USDT", snapshot.price), 28f, Color.rgb(34, 211, 238), true)
        addText(String.format(Locale.US, "当日最高 %.2f · 当日最低 %.2f", snapshot.highDay, snapshot.lowDay), 14f, Color.LTGRAY)
        addText(String.format(Locale.US, "滚动24小时成交量：%.4f ETH（amount）", snapshot.amount24hEth), 14f, Color.LTGRAY)
        addText(String.format(Locale.US, "滚动24小时成交合约：%.0f 张（vol）", snapshot.volume24hContracts), 14f, Color.LTGRAY)
        addText("合约辅助数据", 18f, Color.WHITE, true)
        val aux = snapshot.auxiliary
        addText("OI：${aux.oiVolumeContracts?.let { String.format(Locale.US, "%.0f 张", it) } ?: "不可用"} / ${aux.oiAmountEth?.let { String.format(Locale.US, "%.4f ETH", it) } ?: "不可用"} / ${aux.oiValueUsdt?.let { String.format(Locale.US, "%.2f USDT", it) } ?: "不可用"}", 13f, Color.LTGRAY)
        addText("资金费率：${aux.fundingRate?.let { String.format(Locale.US, "%.5f%%", it * 100) } ?: "不可用"}；预测：${aux.estimatedFundingRate?.let { String.format(Locale.US, "%.5f%%", it * 100) } ?: "不可用"}", 13f, Color.LTGRAY)
        addText("大户账户多/空：${ratioText(aux.eliteAccountBuyRatio)}/${ratioText(aux.eliteAccountSellRatio)}；大户持仓多/空：${ratioText(aux.elitePositionBuyRatio)}/${ratioText(aux.elitePositionSellRatio)}", 13f, Color.LTGRAY)
        addText("盘口前20档：买 ${aux.depthBidContracts?.let { String.format(Locale.US, "%.0f 张", it) } ?: "不可用"} / 卖 ${aux.depthAskContracts?.let { String.format(Locale.US, "%.0f 张", it) } ?: "不可用"}", 13f, Color.LTGRAY)
        addText("最近返回的强平记录：${aux.recentLiquidationCount?.toString() ?: "不可用"}条；买方 ${aux.recentLiquidationBuyUsdt?.let { String.format(Locale.US, "%.2f USDT", it) } ?: "不可用"} / 卖方 ${aux.recentLiquidationSellUsdt?.let { String.format(Locale.US, "%.2f USDT", it) } ?: "不可用"}", 13f, Color.LTGRAY)
        addText("综合信号", 20f, Color.WHITE, true)
        val signalColor = when {
            report.direction.contains("多") -> Color.rgb(74, 222, 128)
            report.direction.contains("空") -> Color.rgb(248, 113, 113)
            else -> Color.YELLOW
        }
        addText("${report.direction} · 规则评分 ${report.score}/100 · ${report.confidenceLabel}", 18f, signalColor, true)
        addText("市场状态：${report.marketState}", 15f, Color.WHITE)
        addText("主要依据：${report.reason}", 14f, Color.LTGRAY)
        addText("风险提示：${report.risk}", 14f, Color.rgb(251, 191, 36))
        addText("信号失效条件：${report.invalidation}", 14f, Color.LTGRAY)
        addText("九大原生周期分析", 20f, Color.WHITE, true)
        report.timeframes.forEach { item ->
            addText("${item.label}｜${item.trend}｜${item.marketState}｜评分 ${item.score}", 15f,
                if (!item.available) Color.GRAY else Color.WHITE, true)
            addText(item.note, 13f, Color.LTGRAY)
        }
        addText("加密市场新闻（最近72小时）", 18f, Color.WHITE, true)
        if (snapshot.news.isEmpty()) addText("新闻源暂不可用或没有符合时间范围的新闻；不使用旧新闻替代。", 13f, Color.GRAY)
        snapshot.news.forEach { item ->
            val time = java.text.SimpleDateFormat("MM-dd HH:mm", Locale.US).format(java.util.Date(item.publishedAt))
            addText("[${item.source} · $time] ${item.title}", 13f, Color.LTGRAY)
        }
        addText("数据说明：K线仅使用已收盘数据；vol单位为张，amount单位为ETH。缺失周期不参与评分。评分不是胜率。", 12f, Color.GRAY)
        addText("后台说明：应用前台时每60秒刷新；关闭应用后不保证持续监控。", 12f, Color.GRAY)
    }

    private fun ratioText(value: Double?): String = value?.let { String.format(Locale.US, "%.1f%%", it * 100) } ?: "不可用"

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
