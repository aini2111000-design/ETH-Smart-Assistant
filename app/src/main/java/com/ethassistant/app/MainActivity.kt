package com.ethassistant.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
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
    private lateinit var priceText: TextView
    private lateinit var highText: TextView
    private lateinit var lowText: TextView
    private lateinit var volumeText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(Color.rgb(15, 23, 42))
        }

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun addText(
            text: String,
            size: Float,
            color: Int,
            bold: Boolean = false
        ): TextView {
            return TextView(this).apply {
                this.text = text
                textSize = size
                setTextColor(color)
                if (bold) {
                    setTypeface(
                        null,
                        android.graphics.Typeface.BOLD
                    )
                }
                setPadding(0, 12, 0, 12)
                content.addView(this)
            }
        }

        addText(
            "ETH 智能行情助手",
            26f,
            Color.WHITE,
            true
        )

        addText(
            "HTX · ETH-USDT 永续行情监控",
            15f,
            Color.LTGRAY
        )

        statusText = addText(
            "系统状态：正在连接行情...",
            15f,
            Color.YELLOW
        )

        addText(
            "实时 ETH 价格",
            20f,
            Color.WHITE,
            true
        )

        priceText = addText(
            "-- USDT",
            30f,
            Color.rgb(34, 211, 238),
            true
        )

        highText = addText(
            "24小时最高价：等待数据",
            16f,
            Color.LTGRAY
        )

        lowText = addText(
            "24小时最低价：等待数据",
            16f,
            Color.LTGRAY
        )

        volumeText = addText(
            "24小时成交量：等待数据",
            16f,
            Color.LTGRAY
        )

        addText(
            "市场分析",
            20f,
            Color.WHITE,
            true
        )

        addText(
            "趋势分析：待接入",
            16f,
            Color.LTGRAY
        )

        addText(
            "市场结构：待接入",
            16f,
            Color.LTGRAY
        )

        addText(
            "交易信号：待接入",
            16f,
            Color.LTGRAY
        )

        addText(
            "新闻监控：待接入",
            16f,
            Color.LTGRAY
        )

        val refreshButton = Button(this).apply {
            text = "立即刷新行情"
            setOnClickListener {
                refreshMarket()
            }
        }

        content.addView(refreshButton)

        scroll.addView(content)

        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        )

        setContentView(root)

        executor.scheduleAtFixedRate(
            { fetchMarketData() },
            0,
            60,
            TimeUnit.SECONDS
        )
    }

    private fun refreshMarket() {
        statusText.text = "系统状态：正在刷新..."
        executor.execute {
            fetchMarketData()
        }
    }

    private fun fetchMarketData() {
        try {
            val data = MarketData.fetchEthPrice()

            runOnUiThread {
                priceText.text = String.format(
                    Locale.US,
                    "%.2f USDT",
                    data.price
                )

                highText.text = String.format(
                    Locale.US,
                    "24小时最高价：%.2f USDT",
                    data.high24h
                )

                lowText.text = String.format(
                    Locale.US,
                    "24小时最低价：%.2f USDT",
                    data.low24h
                )

                volumeText.text = String.format(
                    Locale.US,
                    "24小时成交量字段：%.2f",
                    data.volume24h
                )

                statusText.text = "系统状态：HTX 行情连接成功"
                statusText.setTextColor(
                    Color.rgb(74, 222, 128)
                )
            }

        } catch (e: Exception) {
            runOnUiThread {
                statusText.text =
                    "行情连接失败：" +
                    (e.message ?: "未知错误")

                statusText.setTextColor(Color.RED)
            }
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
