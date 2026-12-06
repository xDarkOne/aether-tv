package dev.xdark.aethertv.vidda

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AccessibilityValidationTest {
    private val componentRegex = Regex("^[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+$")

    private fun parse(raw: String): List<String>? {
        val trimmed = raw.trim()
        if (trimmed.isBlank() || trimmed == "null") return emptyList()
        val parts = trimmed.split(':').map { it.trim() }.filter { it.isNotBlank() }
        if (parts.any { !componentRegex.matches(it) }) return null
        return parts
    }

    @Test
    fun acceptsValidViddaAndAetherComponents() {
        val raw = "dev.vidda.cecfix/.CecFixAccessibilityService:dev.xdark.aethertv/.vidda.AetherAccessibilityService"
        val parsed = parse(raw)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.size)
        assertEquals("dev.vidda.cecfix/.CecFixAccessibilityService", parsed[0])
    }

    @Test
    fun rejectsSettingsProviderErrorOutputToProtectViddaCecFix() {
        assertNull(parse("Can't find service: settings"))
        assertNull(parse("Error while accessing settings provider"))
        assertNull(parse("dev.vidda.cecfix/.CecFixAccessibilityService:bad output with spaces"))
    }

    @Test
    fun treatsNullOrBlankAsEmptyList() {
        assertEquals(emptyList<String>(), parse("null"))
        assertEquals(emptyList<String>(), parse("   "))
    }
}
