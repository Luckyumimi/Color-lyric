package shop.terramoor.github.io

import io.github.andrealtb.coloroslyrics.provider.core.publisher.ColorOSLyricJsonEncoder
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import shop.terramoor.github.io.lyrics.LyricFrame
import shop.terramoor.github.io.lyrics.LyricLine
import shop.terramoor.github.io.lyrics.LyricPayload
import shop.terramoor.github.io.lyrics.LyricPresentation
import shop.terramoor.github.io.lyrics.LyricRows
import shop.terramoor.github.io.lyrics.Timeline
import shop.terramoor.github.io.lyrics.TranslationRow
import shop.terramoor.github.io.lyrics.provider.toPublication
import shop.terramoor.github.io.settings.CapsuleSettings
import shop.terramoor.github.io.settings.LyricSwitchMode
import shop.terramoor.github.io.settings.MissingTranslationMode
import shop.terramoor.github.io.settings.SecondRowContent

class LyricPresentationTest {
    @Test fun pronunciationMatchesNearWordTimelineWithoutReusingReadings() {
        val json = JSONObject().put("lyric", "[00:01.140]A\n[00:12.400]B\n[00:12.800]C")
            .put("pronunciationLyric", "[00:01.110]reading1\n[00:12.270]reading2\n[00:12.810]reading3")
        val timeline = requireNotNull(LyricPayload.parse(json.toString(), null, false))
        val presentation = LyricPresentation(timeline, CapsuleSettings(secondRowContent = SecondRowContent.PRONUNCIATION))
        assertEquals("reading1", presentation.frameAt(0, 20000)?.rows?.second)
        assertEquals("reading2", presentation.frameAt(1, 20000)?.rows?.second)
        assertEquals("reading3", presentation.frameAt(2, 20000)?.rows?.second)
    }

    @Test fun pronunciationUsesTimedUpstreamReadingsAndLeavesMissingRowsSingle() {
        val json = JSONObject().put("lyric", "[00:01.00]夢\n[00:03.00]사랑\n[00:05.00]你好\n[00:07.00]原文")
            .put("pronunciationLyric", "[00:01.00]yume\n[00:03.05]sarang\n[00:05.00]nei5 hou2")
            .put("translationLyric", "[00:07.00]translation")
        val timeline = requireNotNull(LyricPayload.parse(json.toString(), null, false))
        val settings = CapsuleSettings(secondRowContent = SecondRowContent.PRONUNCIATION, swapTranslation = true)
        val presentation = LyricPresentation(timeline, settings)
        assertEquals(LyricRows("夢", "yume"), presentation.frameAt(0, 10000)?.rows)
        assertEquals(LyricRows("사랑", "sarang"), presentation.frameAt(1, 10000)?.rows)
        assertEquals(LyricRows("你好", "nei5 hou2"), presentation.frameAt(2, 10000)?.rows)
        assertEquals(LyricRows("原文", missingTranslationSingleLine = true), presentation.frameAt(3, 10000)?.rows)
    }

    @Test fun lyricInfoUsesTtmlTranslationOnlyWhenSeparateTranslationIsMissing() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
                <body><div><p begin="00:00:01.000" end="00:00:03.000">First<span ttm:role="x-translation">Embedded</span></p></div></body>
            </tt>
        """.trimIndent()
        val payload = JSONObject().put("lyric", "[00:01.00]First").put("ttml", ttml)
            .put("translationLyric", " ")
        fun displayedTranslation(): String? {
            val timeline = checkNotNull(LyricPayload.parse(payload.toString(), null, false))
            return LyricPresentation(timeline, CapsuleSettings(doubleLine = true, secondRowContent = SecondRowContent.TRANSLATION))
                .frameAt(0, 3000L)?.rows?.second
        }
        assertEquals("Embedded", displayedTranslation())
        payload.put("transLyric", "[00:01.00]Separate")
        assertEquals("Separate", displayedTranslation())
    }

    @Test fun ttmlUsesInlineReadingAndFillsOtherLinesFromTheHead() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:m="http://www.w3.org/ns/ttml#metadata" xmlns:i="http://music.apple.com/lyric-ttml-internal">
              <head><metadata><i:transliterations>
                <i:transliteration xml:lang="ja-Latn"><i:text for="L1">other</i:text></i:transliteration>
                <i:transliteration xml:lang="ko-Hang"><i:text for="L2">사랑</i:text></i:transliteration>
                <i:transliteration xml:lang="ko-Latn"><i:text for="L2">
                  <span>sa</span>
                  <span>rang</span><span m:role="x-bg">echo</span>
                </i:text></i:transliteration>
              </i:transliterations></metadata></head>
              <body><div>
                <p begin="1s" end="2s" i:key="L1">夢<span m:role="x-bg"><span m:role="x-roman">echo</span></span><span m:role="x-roman">yume</span></p>
                <p begin="3s" end="4s" i:key="L2">사랑</p>
              </div></body>
            </tt>
        """.trimIndent()
        val json = JSONObject().put("lyric", "[00:01.00]夢\n[00:03.00]사랑").put("ttml", ttml)
        val timeline = requireNotNull(LyricPayload.parse(json.toString(), null, false))
        assertEquals(listOf("yume", "sarang"), timeline.lines.map { it.pronunciation })
    }

    @Test fun lyriconPublishesRomaSeparatelyFromTranslation() {
        val song = Song(name = "Song", lyrics = listOf(
            RichLyricLine(begin = 1000, end = 2000, text = "夢", translation = "Dream", roma = "yume"),
            RichLyricLine(begin = 3000, end = 4000, text = "空", translation = "Sky"),
        ))
        val publication = checkNotNull(song.toPublication("com.apple.android.music"))
        val encoded = checkNotNull(ColorOSLyricJsonEncoder.encode(publication.track, publication.lines, 1, publication.playerPackage))
        val timeline = checkNotNull(LyricPayload.parse(encoded.jsonValue, "Song", false))
        assertEquals(listOf("Dream", "Sky"), timeline.lines.map { it.translation })
        val presentation = LyricPresentation(timeline, CapsuleSettings(secondRowContent = SecondRowContent.PRONUNCIATION))
        assertEquals("yume", presentation.frameAt(0, 5000)?.rows?.second)
        assertNull(presentation.frameAt(1, 5000)?.rows?.second)
    }

    @Test fun lyriconAcceptsLinesWithoutEndTimesAndRetainsTranslation() {
        val song = Song(name = "Song", duration = 8000, lyrics = listOf(
            RichLyricLine(begin = 1000, end = 0, text = "First", translation = "", secondary = "第一句"),
            RichLyricLine(begin = 3000, end = 0, text = "Second", translation = "第二句"),
        ))
        val publication = checkNotNull(song.toPublication("com.salt.music"))
        assertEquals(listOf(3000L, 8000L), publication.lines.map { it.end })
        val encoded = checkNotNull(ColorOSLyricJsonEncoder.encode(publication.track, publication.lines, 1, publication.playerPackage))
        val timeline = checkNotNull(LyricPayload.parse(encoded.jsonValue, "Song", false))
        assertEquals(listOf("第一句", "第二句"), timeline.lines.map { it.translation })
    }

    @Test fun pronunciationCanKeepTwoRowsWithTheNextLyricWhenReadingIsMissing() {
        val source = Timeline.fromLines(listOf(
            LyricLine(1000, "第一句", pronunciation = "diyiju"),
            LyricLine(3000, "第二句"),
            LyricLine(5000, "第三句", pronunciation = "disanju"),
        ))
        val presentation = LyricPresentation(
            source,
            CapsuleSettings(
                secondRowContent = SecondRowContent.PRONUNCIATION,
                missingPronunciationMode = MissingTranslationMode.DOUBLE_LYRICS,
            ),
        )
        assertEquals(LyricRows("第二句", "第三句", nextLyricStartMs = 5000), presentation.frameAt(1, 10000)?.rows)
        assertEquals(LyricSwitchMode.AT_NEXT_START, presentation.switchMode(1))
    }

    @Test fun pronunciationCanFallBackToOneRowWhenReadingIsMissing() {
        val source = Timeline.fromLines(listOf(LyricLine(1000, "第一句"), LyricLine(3000, "第二句")))
        val presentation = LyricPresentation(
            source,
            CapsuleSettings(
                secondRowContent = SecondRowContent.PRONUNCIATION,
                missingPronunciationMode = MissingTranslationMode.SINGLE_LINE,
            ),
        )
        assertEquals(LyricRows("第一句", missingTranslationSingleLine = true), presentation.frameAt(0, 10000)?.rows)
        assertEquals(LyricSwitchMode.AFTER_END, presentation.switchMode(0))
    }

    @Test fun trackInfoShowsTheArtistWhenAvailable() {
        val frame = LyricFrame.trackInfo("Song", "Artist")
        assertTrue(frame.isTrackInfo)
        assertEquals(LyricRows("Song", "Artist"), frame.rows)
        assertEquals(LyricRows("Song"), LyricFrame.trackInfo("Song", null).rows)
    }

    private val timeline = Timeline.fromLines(listOf(
        LyricLine(1000, "First", "Translation", endMs = 2000),
        LyricLine(3000, "Second", "  ", endMs = 4000),
        LyricLine(5000, "Third", "Other translation", endMs = 5500),
        LyricLine(6000, ""),
        LyricLine(9000, "Last", endMs = 9500),
    ))

    @Test fun swappingTranslationUsesRowPositionsAndPreservesFallbacks() {
        val settings = CapsuleSettings(swapTranslation = true)
        val presentation = LyricPresentation(timeline, settings)
        assertEquals(LyricRows("Translation", "First", translationRow = TranslationRow.FIRST), presentation.frameAt(0, 10000)?.rows)
        assertEquals(LyricRows("Translation", "First", translationRow = TranslationRow.FIRST), presentation.frameAt(1, 10000)?.priorRows)
        assertEquals(LyricRows("Second", missingTranslationSingleLine = true), presentation.frameAt(1, 10000)?.rows)
        val fallback = LyricPresentation(timeline, settings.copy(missingTranslationMode = MissingTranslationMode.DOUBLE_LYRICS))
        assertEquals(LyricRows("Second", "Third", nextLyricStartMs = 5000), fallback.frameAt(1, 10000)?.rows)
        val single = LyricPresentation(timeline, settings.copy(doubleLine = false))
        assertEquals(LyricRows("First"), single.frameAt(0, 10000)?.rows)
        val lyrics = LyricPresentation(timeline, settings.copy(secondRowContent = SecondRowContent.LYRIC))
        assertEquals(LyricRows("First", "Second", nextLyricStartMs = 3000), lyrics.frameAt(0, 10000)?.rows)
    }

    @Test fun nextLyricSkipsBlankRowsButTheTimelineKeepsTheGap() {
        val presentation = LyricPresentation(timeline, CapsuleSettings(secondRowContent = SecondRowContent.LYRIC))
        assertEquals(1000L, presentation.nextBoundary(-1))
        assertEquals(LyricRows("First", "Second", nextLyricStartMs = 3000), presentation.frameAt(0, 10000)?.rows)
        assertEquals(LyricRows("Third", "Last", nextLyricStartMs = 9000), presentation.frameAt(2, 10000)?.rows)
        assertNull(presentation.frameAt(presentation.indexAt(6000), 10000))
        assertEquals(9000L, presentation.nextBoundary(3))
        val last = checkNotNull(presentation.frameAt(4, 10000))
        assertEquals(LyricRows("Last"), last.rows)
        assertEquals(9500L, last.endMs)
        assertNull(last.priorRows)
        assertFalse(last.promotesPreviousLyric)
        assertNull(presentation.nextBoundary(4))
    }

    @Test fun missingTranslationUsesTheConfiguredFallbackAndKeepsPriorRows() {
        val defaults = CapsuleSettings()
        val single = LyricPresentation(timeline, defaults)
        val frame = checkNotNull(single.frameAt(1, 10000))
        assertEquals(LyricRows("Second", missingTranslationSingleLine = true), frame.rows)
        assertEquals(LyricRows("First", "Translation", translationRow = TranslationRow.SECOND), frame.priorRows)
        assertEquals(14, defaults.effectiveFirstRowSize(frame.rows.missingTranslationSingleLine))
        assertEquals(12, defaults.copy(fallbackSingleLineExpand = false).effectiveFirstRowSize(frame.rows.missingTranslationSingleLine))

        val double = LyricPresentation(timeline, defaults.copy(missingTranslationMode = MissingTranslationMode.DOUBLE_LYRICS))
        assertEquals(LyricRows("Second", "Third", nextLyricStartMs = 5000), double.frameAt(1, 10000)?.rows)
        assertEquals(LyricRows("Third", "Other translation", translationRow = TranslationRow.SECOND), double.frameAt(2, 10000)?.rows)
        assertEquals(LyricRows("Second", "Third", nextLyricStartMs = 5000), double.frameAt(2, 10000)?.priorRows)
        assertTrue(checkNotNull(double.frameAt(2, 10000)).promotesPreviousLyric)
    }

    @Test fun matchingTranslationTextDoesNotBecomeTheNextLyric() {
        val repeatedText = Timeline.fromLines(listOf(LyricLine(0, "One", "Two"), LyricLine(1000, "Two", "三")))
        val translation = LyricPresentation(repeatedText, CapsuleSettings())
        assertFalse(checkNotNull(translation.frameAt(1, 3000)).promotesPreviousLyric)
        val lyrics = LyricPresentation(repeatedText, CapsuleSettings(secondRowContent = SecondRowContent.LYRIC))
        assertTrue(checkNotNull(lyrics.frameAt(1, 3000)).promotesPreviousLyric)
    }

    @Test fun outgoingLayoutChoosesItsOwnBoundaryAndScrollEnd() {
        val defaults = CapsuleSettings()
        val mixed = LyricPresentation(timeline, defaults)
        assertEquals(0, mixed.indexAt(2000))
        assertEquals(1, mixed.indexAt(3000))
        assertEquals(3000L, mixed.nextBoundary(0))
        assertEquals(3000L, mixed.frameAt(0, 10000)?.endMs)
        assertEquals(LyricRows("First", "Translation", translationRow = TranslationRow.SECOND), mixed.frameAt(0, 10000)?.rows)
        assertEquals(3000L, mixed.frameAt(1, 10000)?.displayStartMs)
        assertEquals(1, mixed.indexAt(3999))
        assertEquals(4000L, mixed.nextBoundary(1))
        assertEquals(4000L, mixed.frameAt(1, 10000)?.endMs)
        assertEquals(2, mixed.indexAt(4000))
        assertEquals(4000L, mixed.frameAt(2, 10000)?.displayStartMs)
        assertEquals(0, mixed.indexAt(1999))

        val singleOnly = LyricPresentation(timeline, defaults.copy(doubleLine = false))
        assertEquals(2000L, singleOnly.nextBoundary(0))
        assertEquals(1, singleOnly.indexAt(2000))
        assertEquals(LyricRows("First"), singleOnly.frameAt(0, 10000)?.rows)
    }

    @Test fun translationAndNextLyricBothUseDoubleRowTiming() {
        val settings = CapsuleSettings(missingTranslationMode = MissingTranslationMode.DOUBLE_LYRICS)
        val presentation = LyricPresentation(timeline, settings)
        assertEquals(3000L, presentation.nextBoundary(0))
        assertEquals(1, presentation.indexAt(4000))
        assertEquals(5000L, presentation.nextBoundary(1))
        assertEquals(5000L, presentation.frameAt(1, 10000)?.endMs)
        assertEquals(2, presentation.indexAt(5000))
        assertEquals(5000L, presentation.frameAt(2, 10000)?.displayStartMs)
    }

    @Test fun explicitNextLyricUsesDoubleTimingEvenWhenTheLineHasATranslation() {
        val settings = CapsuleSettings(secondRowContent = SecondRowContent.LYRIC)
        val presentation = LyricPresentation(timeline, settings)
        assertEquals(0, presentation.indexAt(2000))
        assertEquals(3000L, presentation.nextBoundary(0))
        assertEquals(3000L, presentation.frameAt(0, 10000)?.endMs)
        assertEquals(3000L, presentation.frameAt(1, 10000)?.displayStartMs)
    }
}
