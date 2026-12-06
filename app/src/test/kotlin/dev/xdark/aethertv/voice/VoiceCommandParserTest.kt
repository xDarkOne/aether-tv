package dev.xdark.aethertv.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandParserTest {

    @Test
    fun doesNotHijackNormalMovieTitlesWithFuzzyMatch() {
        // Previously "future" matched "futuba"/"rutube" (dist=2) and "лапы" matched "лампа" (dist=1)
        assertNull(VoiceCommandParser.parseCategoryIntentForTest("back to the future"))
        assertNull(VoiceCommandParser.parseCategoryIntentForTest("четыре лапы"))
        assertNull(VoiceCommandParser.parseCategoryIntentForTest("интерстеллар"))
    }

    @Test
    fun routesExplicitAppSearchAccurately() {
        val yt = VoiceCommandParser.parseCategoryIntentForTest("найди на ютубе трейлер дюны")
        assertTrue(yt is VoiceIntent.SearchCategory)
        yt as VoiceIntent.SearchCategory
        assertEquals(VoiceAppCategory.YOUTUBE, yt.category)
        assertEquals("трейлер дюны", yt.query)

        val rt = VoiceCommandParser.parseCategoryIntentForTest("открой рутуб")
        assertEquals(VoiceIntent.OpenCategory(VoiceAppCategory.RUTUBE), rt)

        val lampa = VoiceCommandParser.parseCategoryIntentForTest("включи на лампе интерстеллар")
        assertTrue(lampa is VoiceIntent.SearchCategory)
        lampa as VoiceIntent.SearchCategory
        assertEquals(VoiceAppCategory.LAMPA, lampa.category)
        assertEquals("интерстеллар", lampa.query)
    }

    @Test
    fun fuzzyMatchesTypoWhenPrecededByContextVerbOrPreposition() {
        val typo = VoiceCommandParser.parseCategoryIntentForTest("найди на футюбе котиков")
        assertTrue(typo is VoiceIntent.SearchCategory)
        typo as VoiceIntent.SearchCategory
        assertEquals(VoiceAppCategory.RUTUBE, typo.category)
        assertEquals("котиков", typo.query)
    }
}
