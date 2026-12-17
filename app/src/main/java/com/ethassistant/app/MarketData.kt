package com.ethassistant.app

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** HTX USDT-margined ETH perpetual market data. Public endpoints; no account keys. */
data class Candle(
    val time: Long, // UTC candle start, seconds
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volumeContracts: Double, // HTX `vol`, contract count
    val amountEth: Double // HTX `amount`, coin amount
)

data class TimeframeData(
    val period: String,
    val label: String,
    val candles: List<Candle>,
    val droppedCurrentCandle: Boolean,
    val error: String? = null
)

data class NewsItem(val title: String, val source: String, val url: String, val publishedAt: Long)

data class AuxiliaryData(
    val oiVolumeContracts: Double? = null,
    val oiAmountEth: Double? = null,
    val oiValueUsdt: Double? = null,
    val fundingRate: Double? = null,
    val estimatedFundingRate: Double? = null,
    val nextFundingTime: Long? = null,
    val eliteAccountBuyRatio: Double? = null,
    val eliteAccountSellRatio: Double? = null,
    val elitePositionBuyRatio: Double? = null,
    val elitePositionSellRatio: Double? = null,
    val depthBidContracts: Double? = null,
    val depthAskContracts: Double? = null,
    val recentLiquidationBuyUsdt: Double? = null,
    val recentLiquidationSellUsdt: Double? = null,
    val recentLiquidationCount: Int? = null,
    val errors: List<String> = emptyList()
)

data class MarketSnapshot(
    val symbol: String,
    val price: Double,
    val highDay: Double,
    val lowDay: Double,
    val amount24hEth: Double,
    val volume24hContracts: Double,
    val serverTime: Long,
    val fetchedAt: Long,
    val timeframes: List<TimeframeData>,
    val auxiliary: AuxiliaryData,
    val news: List<NewsItem>
)

object MarketData {
    private const val BASE = "https://api.hbdm.com"
    private const val CONTRACT = "ETH-USDT"
    private const val TIMEOUT_MS = 12_000

    private data class Period(val code: String, val label: String, val seconds: Long)

    // These are the nine native HTX K-line intervals. No locally synthesized intervals.
    private val periods = listOf(
        Period("1min", "1分钟", 60),
        Period("5min", "5分钟", 300),
        Period("15min", "15分钟", 900),
        Period("30min", "30分钟", 1_800),
        Period("60min", "1小时", 3_600),
        Period("4hour", "4小时", 14_400),
        Period("1day", "1日", 86_400),
        Period("1week", "1周", 604_800),
        Period("1mon", "1月", 2_592_000) // conservative 30-day closure check
    )

    fun fetchSnapshot(): MarketSnapshot {
        val tickerJson = getJson("/linear-swap-ex/market/detail/merged?contract_code=$CONTRACT")
        require(tickerJson.optString("status") == "ok") { "HTX永续行情返回状态异常" }
        val tick = tickerJson.optJSONObject("tick") ?: error("HTX行情缺少tick字段")
        val price = tick.requiredDouble("close")
        val high = tick.requiredDouble("high")
        val low = tick.requiredDouble("low")
        val amountEth = tick.requiredDouble("amount")
        val volumeContracts = tick.requiredDouble("vol")
        val serverTime = tick.optLong("ts", tickerJson.optLong("ts", System.currentTimeMillis()))

        val nowSeconds = System.currentTimeMillis() / 1000L
        val frames = periods.map { period ->
            try {
                val json = getJson(
                    "/linear-swap-ex/market/history/kline?contract_code=$CONTRACT&period=${period.code}&size=200"
                )
                require(json.optString("status") == "ok") { "HTX状态异常" }
                val array = json.optJSONArray("data") ?: error("K线数据为空")
                val raw = ArrayList<Candle>(array.length())
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val candle = Candle(
                        time = item.optLong("id"),
                        open = item.requiredDouble("open"),
                        high = item.requiredDouble("high"),
                        low = item.requiredDouble("low"),
                        close = item.requiredDouble("close"),
                        volumeContracts = item.requiredDouble("vol"),
                        amountEth = item.requiredDouble("amount")
                    )
                    if (candle.time > 0 && candle.open > 0.0 && candle.high >= candle.low &&
                        candle.low > 0.0 && candle.close > 0.0) raw.add(candle)
                }
                val sorted = raw.distinctBy { it.time }.sortedBy { it.time }
                // Exclude the still-forming candle. Monthly candles use calendar boundaries.
                val closed = sorted.filter { isCandleClosed(it.time, period, nowSeconds) }
                TimeframeData(period.code, period.label, closed, closed.size < sorted.size)
            } catch (e: Exception) {
                TimeframeData(period.code, period.label, emptyList(), false, e.message ?: "接口读取失败")
            }
        }

        require(price > 0.0 && high > 0.0 && low > 0.0) { "HTX返回了无效价格" }
        val auxiliary = fetchAuxiliary()
        val news = fetchNews()
        return MarketSnapshot(
            symbol = CONTRACT,
            price = price,
            highDay = high,
            lowDay = low,
            amount24hEth = amountEth,
            volume24hContracts = volumeContracts,
            serverTime = serverTime,
            fetchedAt = System.currentTimeMillis(),
            timeframes = frames,
            auxiliary = auxiliary,
            news = news
        )
    }

    private fun fetchNews(): List<NewsItem> {
        val all = mutableListOf<NewsItem>()
        try { all.addAll(readRss("https://www.coindesk.com/arc/outboundfeeds/rss/", "CoinDesk")) }
        catch (_: Exception) { /* One unavailable source must not suppress the other. */ }
        try { all.addAll(readRss("https://cointelegraph.com/?format=rss", "Cointelegraph")) }
        catch (_: Exception) { /* Report only successfully retrieved headlines. */ }
        val cutoff = System.currentTimeMillis() - 72L * 60L * 60L * 1000L
        return all.filter { it.publishedAt in cutoff..System.currentTimeMillis() }
            .distinctBy { it.title.lowercase() }
            .sortedByDescending { it.publishedAt }
            .take(8)
    }

    private fun readRss(feedUrl: String, source: String): List<NewsItem> {
        val connection = (URL(feedUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            setRequestProperty("User-Agent", "Mozilla/5.0 ETH-Smart-Assistant/1.0")
            setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml")
        }
        try {
            if (connection.responseCode !in 200..299) error("RSS HTTP ${connection.responseCode}")
            val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = true
            factory.isXIncludeAware = false
            factory.setExpandEntityReferences(false)
            try { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Exception) { }
            try { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) } catch (_: Exception) { }
            try { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) } catch (_: Exception) { }
            val document = connection.inputStream.use { factory.newDocumentBuilder().parse(it) }
            val nodes = document.getElementsByTagName("item")
            val out = mutableListOf<NewsItem>()
            for (i in 0 until minOf(nodes.length, 30)) {
                val node = nodes.item(i)
                val title = node.childText("title")?.trim().orEmpty()
                val link = node.childText("link")?.trim().orEmpty()
                val dateText = node.childText("pubDate")?.trim().orEmpty()
                val time = parseNewsDate(dateText)
                if (title.isNotBlank() && link.startsWith("http") && time > 0L) {
                    out.add(NewsItem(title, source, link, time))
                }
            }
            return out
        } finally { connection.disconnect() }
    }

    private fun org.w3c.dom.Node.childText(tag: String): String? {
        val children = childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeName.substringAfter(':').equals(tag, ignoreCase = true)) return child.textContent
        }
        return null
    }

    private fun parseNewsDate(value: String): Long {
        val patterns = listOf("EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, dd MMM yyyy HH:mm:ss Z",
            "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss'Z'")
        for (pattern in patterns) try {
            val parser = java.text.SimpleDateFormat(pattern, java.util.Locale.US)
            parser.isLenient = true
            return parser.parse(value)?.time ?: continue
        } catch (_: Exception) { }
        return 0L
    }

    private fun fetchAuxiliary(): AuxiliaryData {
        val errors = mutableListOf<String>()
        var oiVolume: Double? = null; var oiAmount: Double? = null; var oiValue: Double? = null
        var funding: Double? = null; var estimated: Double? = null; var nextFunding: Long? = null
        var accountBuy: Double? = null; var accountSell: Double? = null
        var positionBuy: Double? = null; var positionSell: Double? = null
        var bidContracts: Double? = null; var askContracts: Double? = null
        var liquidationBuy: Double? = null; var liquidationSell: Double? = null; var liquidationCount: Int? = null

        try {
            val root = getJson("/linear-swap-api/v1/swap_open_interest?contract_code=$CONTRACT")
            require(root.optString("status") == "ok")
            val data = root.optJSONArray("data")
            val row = (0 until (data?.length() ?: 0)).mapNotNull { data?.optJSONObject(it) }
                .firstOrNull { it.optString("contract_code") == CONTRACT }
            if (row != null) {
                oiVolume = row.optDouble("volume", Double.NaN).takeIf { it.isFinite() }
                oiAmount = row.optDouble("amount", Double.NaN).takeIf { it.isFinite() }
                oiValue = row.optDouble("value", Double.NaN).takeIf { it.isFinite() }
            } else errors.add("OI未返回ETH-USDT")
        } catch (e: Exception) { errors.add("OI：${e.message ?: "读取失败"}") }

        try {
            val root = getJson("/linear-swap-api/v1/swap_funding_rate?contract_code=$CONTRACT")
            require(root.optString("status") == "ok")
            val row = root.optJSONObject("data") ?: error("资金费率数据为空")
            funding = row.optDouble("funding_rate", Double.NaN).takeIf { it.isFinite() }
            estimated = row.optDouble("estimated_rate", Double.NaN).takeIf { it.isFinite() }
            nextFunding = row.optLong("next_funding_time").takeIf { it > 0L }
        } catch (e: Exception) { errors.add("资金费率：${e.message ?: "读取失败"}") }

        fun readElite(path: String): Pair<Double?, Double?> {
            val root = getJson("$path?contract_code=$CONTRACT&period=60min")
            require(root.optString("status") == "ok")
            val data = root.optJSONObject("data") ?: error("大户比例data为空")
            val list = data.optJSONArray("list") ?: error("大户比例list为空")
            val latest = list.optJSONObject(list.length() - 1) ?: error("大户比例无记录")
            val buy = latest.optDouble("buy_ratio", Double.NaN).takeIf { it.isFinite() }
            val sell = latest.optDouble("sell_ratio", Double.NaN).takeIf { it.isFinite() }
            return Pair(buy, sell)
        }
        try { val r = readElite("/linear-swap-api/v1/swap_elite_account_ratio"); accountBuy = r.first; accountSell = r.second }
        catch (e: Exception) { errors.add("大户账户比例：${e.message ?: "读取失败"}") }
        try { val r = readElite("/linear-swap-api/v1/swap_elite_position_ratio"); positionBuy = r.first; positionSell = r.second }
        catch (e: Exception) { errors.add("大户持仓比例：${e.message ?: "读取失败"}") }

        try {
            val root = getJson("/linear-swap-ex/market/depth?contract_code=$CONTRACT&type=step0")
            require(root.optString("status") == "ok")
            val tick = root.optJSONObject("tick") ?: error("盘口tick为空")
            bidContracts = sumDepth(tick.optJSONArray("bids"))
            askContracts = sumDepth(tick.optJSONArray("asks"))
        } catch (e: Exception) { errors.add("盘口：${e.message ?: "读取失败"}") }

        try {
            // The endpoint returns recent liquidation records; these are not a complete 7-day total.
            val root = getJson("/linear-swap-api/v1/swap_liquidation_orders?contract_code=$CONTRACT&trade_type=0&create_date=7&page_index=1&page_size=50")
            require(root.optString("status") == "ok")
            val data = root.optJSONObject("data") ?: error("强平data为空")
            val orders = data.optJSONArray("orders") ?: error("强平orders为空")
            var buy = 0.0; var sell = 0.0
            for (i in 0 until orders.length()) {
                val order = orders.optJSONObject(i) ?: continue
                val usdt = order.optDouble("trade_turnover", 0.0)
                when (order.optString("direction")) {
                    "buy" -> buy += usdt
                    "sell" -> sell += usdt
                }
            }
            liquidationBuy = buy; liquidationSell = sell; liquidationCount = orders.length()
        } catch (e: Exception) { errors.add("强平数据：${e.message ?: "读取失败"}") }

        return AuxiliaryData(oiVolume, oiAmount, oiValue, funding, estimated, nextFunding,
            accountBuy, accountSell, positionBuy, positionSell, bidContracts, askContracts,
            liquidationBuy, liquidationSell, liquidationCount, errors)
    }

    private fun sumDepth(levels: org.json.JSONArray?): Double? {
        if (levels == null) return null
        var total = 0.0
        for (i in 0 until minOf(levels.length(), 20)) {
            val level = levels.optJSONArray(i) ?: continue
            if (level.length() >= 2) total += level.optDouble(1, 0.0)
        }
        return total
    }


    private fun isCandleClosed(startSeconds: Long, period: Period, nowSeconds: Long): Boolean {
        if (period.code != "1mon") return startSeconds + period.seconds <= nowSeconds
        val calendar = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Shanghai"))
        calendar.timeInMillis = startSeconds * 1000L
        calendar.add(java.util.Calendar.MONTH, 1)
        return calendar.timeInMillis / 1000L <= nowSeconds
    }

    private fun getJson(pathAndQuery: String): JSONObject {
        val connection = (URL(BASE + pathAndQuery).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            useCaches = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "ETH-Smart-Assistant/1.0")
        }
        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.let { input ->
                BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            if (code !in 200..299) error("HTX HTTP $code: ${body.take(160)}")
            return JSONObject(body)
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.requiredDouble(key: String): Double {
        val value = optDouble(key, Double.NaN)
        require(value.isFinite()) { "HTX字段 $key 缺失或无效" }
        return value
    }
}
