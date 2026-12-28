package dev.xdark.aethertv.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class JmgoSettingsTranslatorTest {

    private val sampleTsv = listOf(
        "# Sample JMGO dictionary",
        "声音输出\tВыход звука",
        "内置扬声器\tВстроенный динамик",
        "自动对焦\tАвтофокус",
        "自动\tАвто",
        "高速\tВысокая скорость",
        "开启\tВкл",
        "关闭\tВыкл",
        "[%1\$s]已连接.\t[%1\$s] подключено",
        "亮度\tЯркость",
        "运动补偿\tПлавность движения (MEMC)",
    ).joinToString("\n")

    private fun translator(): JmgoSettingsTranslator =
        JmgoSettingsTranslator.fromStream(ByteArrayInputStream(sampleTsv.toByteArray(Charsets.UTF_8)))

    @Test
    fun exactAndTrailingPunctuationMatch() {
        val tr = translator()
        val r1 = tr.translate("声音输出")
        assertTrue(r1.translated)
        assertEquals("Выход звука", r1.text)

        val r2 = tr.translate("声音输出：")
        assertTrue(r2.translated)
        assertEquals("Выход звука", r2.text)
    }

    @Test
    fun templatePlaceholderSubstitution() {
        val tr = translator()
        val r = tr.translate("[Samsung HW-T650]已连接.")
        assertTrue(r.translated)
        assertEquals("[Samsung HW-T650] подключено", r.text)
    }

    @Test
    fun compoundColonParenthesesAndUnits() {
        val tr = translator()
        assertEquals("Выход звука: Встроенный динамик", tr.translate("声音输出：内置扬声器").text)
        assertEquals("Авто (Высокая скорость)", tr.translate("自动(高速)").text)
        assertEquals("30 мин", tr.translate("30分钟").text)
    }

    @Test
    fun nonCjkTextPassesThroughUnchanged() {
        val tr = translator()
        val r = tr.translate("HDMI ARC")
        assertFalse(r.translated)
        assertEquals("HDMI ARC", r.text)
    }

    @Test
    fun bundledAssetDictionaryLoadsAndTranslatesKeyJmgoItems() {
        val assetFile = listOf(
            File("src/main/assets/jmgo_settings_ru.tsv"),
            File("app/src/main/assets/jmgo_settings_ru.tsv"),
        ).firstOrNull { it.isFile }
        assertTrue("jmgo_settings_ru.tsv must exist", assetFile != null)
        val tr = assetFile!!.inputStream().use { JmgoSettingsTranslator.fromStream(it) }
        assertTrue("Expected >1400 exact entries, got ${tr.size}", tr.size > 1400)
        assertEquals("Выход звука", tr.translate("声音输出").text)
        assertEquals("Встроенный динамик", tr.translate("内置扬声器").text)
        assertEquals("Автофокус", tr.translate("自动对焦").text)
        assertEquals("Коррекция трапеции", tr.translate("梯形校正").text)
        assertFalse(JmgoSettingsTranslator.containsCjk(tr.translate("外接功放时请选择RAW输出").text))
    }
}
