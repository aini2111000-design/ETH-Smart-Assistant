package com.ethassistant.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Button
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var statusText: TextView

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
        ) {
            val view = TextView(this).apply {
                this.text = text
                textSize = size
                setTextColor(color)
                if (bold) {
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                setPadding(0, 12, 0, 12)
            }
            content.addView(view)
        }

        addText(
            "ETH 智能行情助手",
            26f,
            Color.WHITE,
            true
        )

        addText(
            "ETH-USDT 永续合约",
            16f,
            Color.LTGRAY
        )

        statusText = TextView(this).apply {
            text = "系统状态：等待连接行情"
            textSize = 15f
            setTextColor(Color.rgb(250, 204, 21))
            setPadding(0, 20, 0, 20)
        }
        content.addView(statusText)

        addText("实时行情", 20f, Color.WHITE, true)
        addText("价格：等待接入", 17f, Color.LTGRAY)
        addText("24小时涨跌：等待接入", 15f, Color.LTGRAY)

        addText("市场状态分析", 20f, Color.WHITE, true)
        addText("趋势：等待分析", 16f, Color.LTGRAY)
        addText("市场结构：等待分析", 16f, Color.LTGRAY)
        addText("波动风险：等待分析", 16f, Color.LTGRAY)

        addText("交易信号", 20f, Color.WHITE, true)
        addText("当前判断：观望（数据尚未接入）", 16f, Color.LTGRAY)
        addText("信号评分：暂不可用", 16f, Color.LTGRAY)

        addText("新闻与宏观监控", 20f, Color.WHITE, true)
        addText("等待接入新闻数据源", 16f, Color.LTGRAY)

        addText("历史信号与策略评估", 20f, Color.WHITE, true)
        addText("等待建立本地记录", 16f, Color.LTGRAY)

        val refreshButton = Button(this).apply {
            text = "检查系统状态"
            setOnClickListener {
                Toast.makeText(
                    this@MainActivity,
                    "行情与分析模块正在开发接入",
                    Toast.LENGTH_SHORT
                ).show()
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
    }
}
