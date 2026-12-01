package shop.terramoor.github.io.settings

import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsConfig
import java.math.BigDecimal
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal object DeepSeekBalance {
    sealed interface Result {
        data class Available(val balances: List<String>, val canCall: Boolean) : Result
        data object Unauthorized : Result
        data object Failed : Result
    }

    private val client = OkHttpClient.Builder()
        .callTimeout(12, TimeUnit.SECONDS)
        .connectTimeout(6, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .build()

    fun query(config: AiLyricsConfig): Result {
        if (!config.isOfficialDeepSeek || !config.isReady()) return Result.Failed
        val request = Request.Builder().url("https://api.deepseek.com/user/balance")
            .header("Authorization", "Bearer ${config.key}").build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (response.code == 401 || response.code == 403) return@use Result.Unauthorized
                if (!response.isSuccessful) return@use Result.Failed
                val source = response.body.source()
                if (source.request(32_769L)) return@use Result.Failed
                parse(JSONObject(source.readUtf8()))
            }
        }.getOrDefault(Result.Failed)
    }

    fun parse(json: JSONObject): Result {
        val canCall = json.opt("is_available") as? Boolean ?: return Result.Failed
        val entries = json.optJSONArray("balance_infos") ?: return Result.Failed
        val balances = (0 until entries.length()).mapNotNull { index ->
            val entry = entries.optJSONObject(index) ?: return@mapNotNull null
            val currency = entry.optString("currency").takeIf { it in setOf("CNY", "USD") } ?: return@mapNotNull null
            val amount = entry.optString("total_balance").takeIf { it.matches(Regex("-?\\d{1,18}(?:\\.\\d{1,12})?")) }
                ?.let(::BigDecimal) ?: return@mapNotNull null
            "${amount.toPlainString()} $currency"
        }
        return if (balances.isEmpty() && canCall) Result.Failed else Result.Available(balances, canCall)
    }
}
