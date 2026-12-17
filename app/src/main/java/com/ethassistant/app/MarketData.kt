package com.ethassistant.app

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class MarketSnapshot(
    val symbol: String,
    val price: Double,
    val high24h: Double,
    val low24h: Double,
    val volume24h: Double,
    val timestamp: Long
)

object MarketData {

    fun fetchEthPrice(): MarketSnapshot {
        val url = URL(
            "https://api.huobi.pro/market/detail/merged?symbol=ethusdt"
        )

        val connection =
            url.openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10000
            connection.readTimeout = 10000

            connection.setRequestProperty(
                "User-Agent",
                "ETH-Smart-Assistant/1.0"
            )

            val response = connection.inputStream
                .bufferedReader()
                .use { it.readText() }

            val json = JSONObject(response)

            if (json.optString("status") != "ok") {
                throw Exception("HTX行情接口返回异常")
            }

            val tick = json.getJSONObject("tick")

            return MarketSnapshot(
                symbol = "ETH-USDT",
                price = tick.getDouble("close"),
                high24h = tick.getDouble("high"),
                low24h = tick.getDouble("low"),
                volume24h = tick.getDouble("vol"),
                timestamp = System.currentTimeMillis()
            )

        } finally {
            connection.disconnect()
        }
    }
}
