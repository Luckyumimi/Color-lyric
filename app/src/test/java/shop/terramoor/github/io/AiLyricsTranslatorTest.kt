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
    fun thinkingLevelPersistsAndOnlyAffectsOfficialDeepSeekRequests() {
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
        assertFalse(AiLyricsTranslator.requestBody(relay, "zh-CN", lines).has("reasoning_effort"))
        assertFalse(AiLyricsConfig("https://api.deepseek.com:444", "test", default.model).isOfficialDeepSeek)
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
    fun scopesCacheToSongVersionLanguageAndEndpointWithoutKeyMaterial() {
        val config = AiLyricsConfig("https://example.com/v1/", "key-a", "model-a")
        val lines = AiLyricsTranslator.lines("[00:01]First")
        val digest = AiLyricsTranslator.cacheKey(config, "zh-CN", lines)
        assertEquals("https://example.com/v1/chat/completions", config.endpoint().toString())
        assertEquals(digest, AiLyricsTranslator.cacheKey(AiLyricsConfig("https://example.com/v1/chat/completions", "key-b", "model-a"), "zh-CN", lines))
        assertNotEquals(digest, AiLyricsTranslator.cacheKey(config, "ja", lines))
        assertNotEquals(digest, AiLyricsTranslator.cacheKey(config, "zh-CN", AiLyricsTranslator.lines("[00:02]First")))
        assertFalse(AiLyricsConfig("http://example.com", "key-a", "model-a").isReady())
    }
}
