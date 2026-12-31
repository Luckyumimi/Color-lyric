package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.universal.UniversalSnapshotUi
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsConfig
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiLyricsTranslator
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiThinking
import io.github.andrealtb.coloroslyrics.provider.universal.api.AiTokenUsage
import shop.terramoor.github.io.settings.DeepSeekBalance
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AiLyricsTranslatorTest {
    @Test
    fun thinkingLevelPersistsAndAppliesToRelayAndOfficialRequests() {
        val lines = AiLyricsTranslator.lines("[00:01]First")
        val default = AiLyricsConfig.decode(null)
        for (effort in listOf(AiThinking.LOW, AiThinking.HIGH, AiThinking.MAX)) {
            val config = AiLyricsConfig(default.baseUrl, "test", default.model, thinking = effort)
            val restored = AiLyricsConfig.decode(config.encode())
            val request = AiLyricsTranslator.requestBody(restored, "zh-CN", lines)
            assertEquals(effort, restored.thinking)
            assertEquals(effort.id, request.getString("reasoning_effort"))
            assertEquals("enabled", request.getJSONObject("thinking").getString("type"))
            assertNotEquals(AiLyricsTranslator.cacheKey(default, "zh-CN", lines),
                AiLyricsTranslator.cacheKey(restored, "zh-CN", lines))
        }
        val relay = AiLyricsConfig("https://example.com/v1", "test", default.model, thinking = AiThinking.MAX)
        val relayBody = AiLyricsTranslator.requestBody(relay, "zh-CN", lines)
        assertEquals("max", relayBody.getString("reasoning_effort"))
        assertFalse(relayBody.has("thinking"))
        val relayOff = AiLyricsConfig(relay.baseUrl, relay.key, relay.model)
        val offBody = AiLyricsTranslator.requestBody(relayOff, "zh-CN", lines)
        assertFalse(offBody.has("reasoning_effort"))
        assertFalse(offBody.has("thinking"))
        assertNotEquals(AiLyricsTranslator.cacheKey(relayOff, "zh-CN", lines),
            AiLyricsTranslator.cacheKey(relay, "zh-CN", lines))
        assertFalse(AiLyricsConfig("https://api.deepseek.com:444", "test", default.model).isOfficialDeepSeek)
    }

    @Test
    fun modelTestSendsOnlyHiAndAcceptsAPlainTextReply() {
        val config = AiLyricsConfig("https://example.com/v1", "sample", "model-x", "private prompt", AiThinking.HIGH)
        val request = AiLyricsTranslator.testRequestBody(config)
        assertEquals("model-x", request.getString("model"))
        assertEquals("high", request.getString("reasoning_effort"))
        assertFalse(request.has("response_format"))
        val messages = request.getJSONArray("messages")
        assertEquals(1, messages.length())
        assertEquals("user", messages.getJSONObject(0).getString("role"))
        assertEquals("hi", messages.getJSONObject(0).getString("content"))
        assertEquals(AiLyricsTranslator.Result.Success("Hello!"), AiLyricsTranslator.readChatReply(
            """{"choices":[{"finish_reason":"stop","message":{"content":"Hello!"}}]}""",
        ) {})
        assertEquals(AiLyricsTranslator.Result.InvalidResponse, AiLyricsTranslator.readChatReply(
            """{"choices":[{"finish_reason":"length","message":{"content":"Hello"}}]}""",
        ) {})
    }

    @Test
    fun retriesTemporaryGatewayErrorsWithinTheBudget() {
        fun delay(code: Int, retryAfter: String? = null) =
            AiLyricsTranslator.retryDelaySeconds(AiLyricsTranslator.Result.HttpError(code, retryAfter))
        assertEquals(1L, AiLyricsTranslator.retryDelaySeconds(AiLyricsTranslator.Result.NetworkError))
        assertEquals(1L, delay(502))
        assertEquals(4L, delay(429, "4"))
        assertNull(delay(429, "60"))
        assertNull(delay(401))
        assertNull(delay(404))
        assertNull(AiLyricsTranslator.retryDelaySeconds(AiLyricsTranslator.Result.InvalidResponse))
    }

    @Test
    fun tokenUsageAddsApiReportedTotalsAndRoundTripsAcrossRestarts() {
        val one = AiTokenUsage.read(JSONObject("""{"prompt_tokens":10,"completion_tokens":20,"completion_tokens_details":{"reasoning_tokens":15}}"""))!!
        val two = AiTokenUsage.read(JSONObject("""{"prompt_tokens":5,"completion_tokens":7,"total_tokens":14}"""))!!
        val combined = one + two
        assertEquals(AiTokenUsage(15, 27, 44), combined)
        assertEquals(combined, AiTokenUsage.read(JSONObject(combined.encode())))
        assertNull(AiTokenUsage.read(JSONObject()))
    }

    @Test
    fun snapshotExposesAllThreeTokenCountersToSettings() {
        val snapshot = UniversalSnapshotUi.parse(
            "aiInputTokens=15\naiOutputTokens=27\naiTotalTokens=44\nrawTitle=diagnostic detail\n",
        )
        assertEquals(mapOf("aiInputTokens" to "15", "aiOutputTokens" to "27", "aiTotalTokens" to "44"), snapshot)
    }

    @Test
    fun deepSeekBalanceKeepsCurrencyAndIdentifiesUnavailableAccounts() {
        val response = JSONObject("""{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"12.30"},{"currency":"USD","total_balance":"1.00"}]}""")
        assertEquals(DeepSeekBalance.Result.Available(listOf("12.30 CNY", "1.00 USD"), true), DeepSeekBalance.parse(response))
        assertEquals(DeepSeekBalance.Result.Available(emptyList(), false),
            DeepSeekBalance.parse(JSONObject("""{"is_available":false,"balance_infos":[]}""")))
        assertEquals(DeepSeekBalance.Result.Failed, DeepSeekBalance.parse(JSONObject()))
    }

    @Test
    fun externalLyricsKeepUntaggedSourceTranslationAndTranslateMissingLines() {
        val source = JSONObject().put("lyric", "[00:01]First")
        assertFalse(AiLyricsTranslator.hasUsableSourceTranslation(source, "en", external = true))
        source.put("translationLyric", "[00:01]第一句")
        assertTrue(AiLyricsTranslator.hasUsableSourceTranslation(source, "en", external = true))
        assertFalse(AiLyricsTranslator.hasUsableSourceTranslation(source, "en", external = false))
        source.put("translationLanguageTag", "zh-CN")
        assertTrue(AiLyricsTranslator.hasUsableSourceTranslation(source, "zh-CN", external = true))
        assertFalse(AiLyricsTranslator.hasUsableSourceTranslation(source, "en", external = true))
    }

    @Test
    fun persistsCustomPromptAndScopesCachedTranslationsToTheActualPrompt() {
        val legacy = AiLyricsConfig("https://api.deepseek.com", "test", "deepseek-v4-flash", " 每句用口语翻译。 ")
        val restored = AiLyricsConfig.decode(legacy.encode())
        val default = AiLyricsConfig.decode("""{"model":"deepseek-flash","key":"test"}""")
        val blank = AiLyricsConfig(default.baseUrl, "test", default.model, "  ")
        val lines = AiLyricsTranslator.lines("[00:01]First")

        assertEquals("每句用口语翻译。", restored.prompt)
        assertEquals(AiLyricsConfig.DEFAULT_PROMPT, default.prompt)
        assertTrue(default.prompt.startsWith("请结合整首歌的语境"))
        assertEquals(default.prompt, blank.systemPrompt)
        val defaultSystem = AiLyricsTranslator.requestBody(default, "zh-CN", lines)
            .getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(defaultSystem.contains("日语歌曲的译文可以带一点中二感"))
        assertTrue(defaultSystem.contains("其他语言的歌曲用自然、有文艺感的措辞"))
        val system = AiLyricsTranslator.requestBody(restored, "zh-CN", lines)
            .getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(system.startsWith(restored.prompt))
        assertTrue(system.contains("\"translations\""))
        assertEquals(AiLyricsTranslator.cacheKey(legacy, "zh-CN", lines),
            AiLyricsTranslator.cacheKey(restored, "zh-CN", lines))
        assertNotEquals(AiLyricsTranslator.cacheKey(default, "zh-CN", lines),
            AiLyricsTranslator.cacheKey(restored, "zh-CN", lines))
        assertEquals(AiLyricsTranslator.cacheKey(default, "zh-CN", lines),
            AiLyricsTranslator.cacheKey(blank, "zh-CN", lines))
    }

    @Test
    fun usesFlashByDefaultAndMigratesOnlyTheOfficialLegacyModel() {
        val legacy = AiLyricsConfig("https://api.deepseek.com/v1", "test", "deepseek-v4-flash")
        val default = AiLyricsConfig.decode(null)
        val relay = AiLyricsConfig("https://example.com/v1", "test", "deepseek-v4-flash")
        val lines = AiLyricsTranslator.lines("[00:01]First")

        assertEquals("deepseek-flash", default.model)
        val oldConfig = """{"baseUrl":"https://api.deepseek.com/v1","key":"test","model":"deepseek-v4-flash"}"""
        assertEquals(default.model, AiLyricsConfig.decode(oldConfig).model)
        assertEquals(relay.model, AiLyricsConfig.decode(relay.encode()).model)
        val officialBody = AiLyricsTranslator.requestBody(legacy, "zh-CN", lines)
        assertEquals(default.model, officialBody.getString("model"))
        assertEquals("disabled", officialBody.getJSONObject("thinking").getString("type"))
        val relayBody = AiLyricsTranslator.requestBody(relay, "zh-CN", lines)
        assertEquals(relay.model, relayBody.getString("model"))
        assertFalse(relayBody.has("thinking"))
    }

    @Test
    fun keepsLineTimestampsAndRejectsMisalignedOrMalformedResponses() {
        val lines = AiLyricsTranslator.lines("[ar:Artist]\n[00:02.30][01:02.00]First\n[00:04.50]Second")
        assertEquals("[00:02.30][01:02.00]第一行\n[00:04.50]第二行",
            AiLyricsTranslator.align(lines, """{"translations":["第一行","第二行"]}"""))
        assertNull(AiLyricsTranslator.align(lines, """{"translations":["第一行"]}"""))
        assertNull(AiLyricsTranslator.align(lines, """{"translations":["[00:09]第一行","第二行"]}"""))
    }

    @Test
    fun rejectsLyricsWhoseLinesAllHaveTheSameTimestampBeforeTranslation() {
        assertFalse(AiLyricsTranslator.hasUsableTimeline(
            AiLyricsTranslator.lines("[00:00.000]First\n[00:00.000]Second\n[00:00.000]Third"),
        ))
        assertFalse(AiLyricsTranslator.hasUsableTimeline(
            AiLyricsTranslator.lines("[00:00.00]First\n[00:00.000]Second"),
        ))
        assertTrue(AiLyricsTranslator.hasUsableTimeline(
            AiLyricsTranslator.lines("[00:00.000]First\n[00:02.500]Second"),
        ))
    }

    @Test
    fun distinguishesAlreadyTargetLanguageFromARealTranslation() {
        val lines = AiLyricsTranslator.lines("[00:01]First")
        val config = AiLyricsConfig("https://example.com/v1", "key", "model", "custom prompt")
        assertFalse(AiLyricsTranslator.requestBody(config, "zh-CN", lines).has("response_format"))
        assertTrue(config.systemPrompt.contains("只回复 no"))
        assertEquals(AiLyricsTranslator.TranslationResult.AlreadyTargetLanguage,
            AiLyricsTranslator.parseTranslation(lines, "  NO  "))
        assertEquals(AiLyricsTranslator.TranslationResult.Translated("[00:01]no"),
            AiLyricsTranslator.parseTranslation(lines, """{"translations":["no"]}"""))
        assertEquals(AiLyricsTranslator.TranslationResult.Failed,
            AiLyricsTranslator.parseTranslation(lines, "no, thank you"))
    }

    @Test
    fun scopesCacheToSongVersionLanguageAndEndpointWithoutKeyMaterial() {
        val config = AiLyricsConfig("https://example.com/v1/", "key-a", "model-a")
        val lines = AiLyricsTranslator.lines("[00:01]First\n[00:02]Second")
        val digest = AiLyricsTranslator.cacheKey(config, "zh-CN", lines)
        assertEquals("https://example.com/v1/chat/completions", config.endpoint().toString())
        assertEquals(digest, AiLyricsTranslator.cacheKey(AiLyricsConfig("https://example.com/v1/chat/completions", "key-b", "model-a"), "zh-CN", lines))
        assertNotEquals(digest, AiLyricsTranslator.cacheKey(config, "ja", lines))
        assertNotEquals(digest, AiLyricsTranslator.cacheKey(config, "zh-CN", AiLyricsTranslator.lines("[00:01]First\n[00:02]Changed")))
        assertNotEquals(digest, AiLyricsTranslator.cacheKey(config, "zh-CN", lines.reversed()))
        assertFalse(AiLyricsConfig("http://example.com", "key-a", "model-a").isReady())
    }

    @Test
    fun reusesOriginalLinesAcrossTimingSourcesAndRendersWithCurrentTimestamps() {
        val config = AiLyricsConfig.decode(null)
        val original = AiLyricsTranslator.lines("[00:01.00]First\n[00:03.00]Second")
        val current = AiLyricsTranslator.lines("[00:01.547][01:12.500]First\n[00:04.250]Second")
        assertEquals(AiLyricsTranslator.cacheKey(config, "zh-CN", original),
            AiLyricsTranslator.cacheKey(config, "zh-CN", current))
        assertNotEquals(AiLyricsTranslator.legacyCacheKey(config, "zh-CN", original),
            AiLyricsTranslator.legacyCacheKey(config, "zh-CN", current))
        assertEquals("[00:01.547][01:12.500]译文一\n[00:04.250]译文二",
            AiLyricsTranslator.retimeCachedTranslation(current, "[00:01.00]译文一\n[00:03.00]译文二"))
        assertNull(AiLyricsTranslator.retimeCachedTranslation(current, "[00:01.00]译文一"))
    }
}
