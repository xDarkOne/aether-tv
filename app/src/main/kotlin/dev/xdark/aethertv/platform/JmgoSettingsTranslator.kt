package dev.xdark.aethertv.platform

import android.content.Context
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/**
 * Offline Chinese -> Russian dictionary & template translator for stock JMGO Bonfire OS
 * settings (`com.jmgo.setting.x`). Lazily loads `assets/jmgo_settings_ru.tsv` on first use.
 */
class JmgoSettingsTranslator private constructor(
    private val exactMap: Map<String, String>,
    private val templates: List<TemplateRule>,
    private val phraseEntries: List<Pair<String, String>>,
) {
    data class TranslationResult(
        val text: String,
        val translated: Boolean,
    )

    private data class TemplateRule(
        val regex: Regex,
        val ruTemplate: String,
        val argOrder: List<Int>,
        val literalWeight: Int,
    )

    fun translate(raw: String): TranslationResult {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || !containsCjk(trimmed)) {
            return TranslationResult(trimmed, translated = false)
        }

        lookupExactOrPunct(trimmed)?.let {
            return TranslationResult(it, translated = true)
        }

        matchTemplate(trimmed)?.let {
            return TranslationResult(it, translated = true)
        }

        // Multi-line text: translate line by line
        if (trimmed.contains('\n')) {
            var any = false
            val lines = trimmed.split('\n').map { line ->
                val r = translateSingleLine(line.trim())
                if (r.translated) any = true
                r.text
            }
            return TranslationResult(lines.joinToString("\n"), translated = any)
        }

        return translateSingleLine(trimmed)
    }

    private fun translateSingleLine(text: String): TranslationResult {
        if (text.isEmpty() || !containsCjk(text)) {
            return TranslationResult(text, translated = false)
        }

        lookupExactOrPunct(text)?.let {
            return TranslationResult(it, translated = true)
        }

        matchTemplate(text)?.let {
            return TranslationResult(it, translated = true)
        }

        // Key: Value split (Chinese or ASCII colon)
        val colonIdx = text.indexOfFirst { it == '：' || it == ':' }
        if (colonIdx in 1 until text.length - 1) {
            val left = text.substring(0, colonIdx).trim()
            val right = text.substring(colonIdx + 1).trim()
            val trLeft = translateSegment(left)
            val trRight = translateSegment(right)
            if (trLeft.translated || trRight.translated) {
                return TranslationResult("${trLeft.text}: ${trRight.text}", translated = true)
            }
        }

        // Parenthesized suffix: e.g. 自动(高速) or 延时（30分钟）
        val parenMatch = PAREN_REGEX.matchEntire(text)
        if (parenMatch != null) {
            val base = parenMatch.groupValues[1].trim()
            val inner = parenMatch.groupValues[2].trim()
            val trBase = translateSegment(base)
            val trInner = translateSegment(inner)
            if (trBase.translated || trInner.translated) {
                return TranslationResult("${trBase.text} (${trInner.text})", translated = true)
            }
        }

        return translateSegment(text)
    }

    private fun translateSegment(segment: String): TranslationResult {
        if (segment.isEmpty() || !containsCjk(segment)) {
            return TranslationResult(segment, translated = false)
        }

        lookupExactOrPunct(segment)?.let {
            return TranslationResult(it, translated = true)
        }

        matchTemplate(segment)?.let {
            return TranslationResult(it, translated = true)
        }

        // Common numeric + Chinese unit expressions (e.g. 30分钟, 2小时, 10秒, 5级)
        UNIT_REGEX.matchEntire(segment)?.let { m ->
            val num = m.groupValues[1]
            val unit = when (m.groupValues[2]) {
                "分钟", "分" -> "мин"
                "小时", "时" -> "ч"
                "秒", "秒钟" -> "с"
                "天" -> "дн."
                "级", "档" -> "ур."
                "次" -> "раз"
                "米" -> "м"
                "英寸", "寸" -> "\""
                else -> null
            }
            if (unit != null) {
                val out = if (unit == "\"") "$num$unit" else "$num $unit"
                return TranslationResult(out, translated = true)
            }
        }

        // Slash / middle-dot separated items
        for (sep in SEPARATORS) {
            if (segment.contains(sep)) {
                var any = false
                val parts = segment.split(sep).map { part ->
                    val r = translateSegment(part.trim())
                    if (r.translated) any = true
                    r.text
                }
                if (any) {
                    val joiner = if (sep == "/") " / " else " · "
                    return TranslationResult(parts.joinToString(joiner), translated = true)
                }
            }
        }

        // Longest-phrase substitution fallback for dynamic compound labels
        var current = segment
        var replaced = false
        for ((zh, ru) in phraseEntries) {
            if (zh.length < 2) break
            if (current.contains(zh)) {
                current = current.replace(zh, " $ru ")
                replaced = true
                if (!containsCjk(current)) break
            }
        }
        if (replaced) {
            val cleaned = current.replace(MULTI_SPACE_REGEX, " ").trim()
            return TranslationResult(cleaned, translated = true)
        }

        return TranslationResult(segment, translated = false)
    }

    private fun lookupExactOrPunct(text: String): String? {
        exactMap[text]?.let { return it }
        val stripped = text.trimEnd { it in TRAILING_PUNCT }
        if (stripped.isNotEmpty() && stripped.length < text.length) {
            exactMap[stripped]?.let { return it }
        }
        val normalizedSpaces = text.replace(MULTI_SPACE_REGEX, " ")
        if (normalizedSpaces != text) {
            exactMap[normalizedSpaces]?.let { return it }
        }
        return null
    }

    private fun matchTemplate(text: String): String? {
        for (rule in templates) {
            val m = rule.regex.matchEntire(text) ?: continue
            val args = ArrayList<String>(rule.argOrder.size)
            for (i in 1..rule.argOrder.size) {
                val captured = m.groupValues[i].trim()
                val tr = if (containsCjk(captured)) {
                    lookupExactOrPunct(captured) ?: captured
                } else {
                    captured
                }
                args.add(tr)
            }
            var out = rule.ruTemplate
            // Replace positional placeholders %1$s / %1$d first, then sequential %s / %d
            for ((idx, argPos) in rule.argOrder.withIndex()) {
                val value = args[idx]
                val posRegex = Regex("%$argPos\\$[sd]|%$argPos\\$\\.[0-9]+f")
                out = posRegex.replace(out, Regex.escapeReplacement(value))
            }
            var seqIdx = 0
            out = SIMPLE_PLACEHOLDER_REGEX.replace(out) {
                val value = args.getOrNull(seqIdx++) ?: it.value
                value
            }
            return out.trim()
        }
        return null
    }

    val size: Int get() = exactMap.size

    companion object {
        private const val ASSET_NAME = "jmgo_settings_ru.tsv"
        private val TRAILING_PUNCT = charArrayOf('：', ':', '。', '！', '!', '？', '?', '.', ' ')
        private val SEPARATORS = arrayOf("·", "/", "｜", "|")
        private val MULTI_SPACE_REGEX = Regex("\\s{2,}")
        private val PAREN_REGEX = Regex("^(.+?)[（(]([^()（）]+)[）)]$")
        private val UNIT_REGEX = Regex("^([+-]?\\d+(?:\\.\\d+)?)\\s*(分钟|小时|秒钟|分|时|秒|天|级|档|次|米|英寸|寸)$")
        private val PLACEHOLDER_REGEX = Regex("%(?:(\\d+)\\$)?(?:\\.\\d+)?([sdf])")
        private val SIMPLE_PLACEHOLDER_REGEX = Regex("%(?:\\.\\d+)?[sdf]")

        @Volatile
        private var cachedInstance: JmgoSettingsTranslator? = null

        fun containsCjk(text: CharSequence): Boolean {
            for (i in 0 until text.length) {
                val ch = text[i]
                if (ch in '\u4E00'..'\u9FFF' || ch in '\u3400'..'\u4DBF') return true
            }
            return false
        }

        fun getInstance(context: Context): JmgoSettingsTranslator {
            cachedInstance?.let { return it }
            return synchronized(this) {
                cachedInstance ?: runCatching {
                    context.applicationContext.assets.open(ASSET_NAME).use { fromStream(it) }
                }.getOrElse {
                    fromMap(emptyMap())
                }.also { cachedInstance = it }
            }
        }

        fun fromStream(input: InputStream): JmgoSettingsTranslator {
            val map = LinkedHashMap<String, String>(2048)
            BufferedReader(InputStreamReader(input, Charsets.UTF_8)).useLines { lines ->
                for (rawLine in lines) {
                    if (rawLine.isEmpty() || rawLine.startsWith('#')) continue
                    val tab = rawLine.indexOf('\t')
                    if (tab <= 0 || tab >= rawLine.length - 1) continue
                    val zh = unescape(rawLine.substring(0, tab)).trim()
                    val ru = unescape(rawLine.substring(tab + 1)).trim()
                    if (zh.isNotEmpty() && ru.isNotEmpty()) {
                        map[zh] = ru
                    }
                }
            }
            return fromMap(map)
        }

        fun fromMap(entries: Map<String, String>): JmgoSettingsTranslator {
            val exact = HashMap<String, String>(entries.size * 2)
            val templates = ArrayList<TemplateRule>()
            val phrases = ArrayList<Pair<String, String>>()

            for ((zh, ru) in entries) {
                if (PLACEHOLDER_REGEX.containsMatchIn(zh)) {
                    buildTemplateRule(zh, ru)?.let { templates.add(it) }
                } else {
                    exact[zh] = ru
                    if (zh.length in 2..16 && !zh.contains('\n')) {
                        phrases.add(zh to ru)
                    }
                }
            }

            templates.sortByDescending { it.literalWeight }
            phrases.sortByDescending { it.first.length }
            return JmgoSettingsTranslator(exact, templates, phrases)
        }

        private fun buildTemplateRule(zh: String, ru: String): TemplateRule? {
            val matches = PLACEHOLDER_REGEX.findAll(zh).toList()
            if (matches.isEmpty()) return null
            val sb = StringBuilder("^")
            val order = ArrayList<Int>(matches.size)
            var cursor = 0
            var literalLen = 0
            var implicitIdx = 1
            for (m in matches) {
                val lit = zh.substring(cursor, m.range.first)
                sb.append(Regex.escape(lit))
                literalLen += lit.length
                val argPos = m.groupValues[1].toIntOrNull() ?: implicitIdx
                implicitIdx++
                order.add(argPos)
                val groupPattern = when (m.groupValues[2]) {
                    "d" -> "([+-]?\\d+)"
                    "f" -> "([+-]?\\d+(?:\\.\\d+)?)"
                    else -> "(.+?)"
                }
                sb.append(groupPattern)
                cursor = m.range.last + 1
            }
            val tail = zh.substring(cursor)
            sb.append(Regex.escape(tail))
            literalLen += tail.length
            sb.append("$")
            if (literalLen < 2) return null
            return runCatching {
                TemplateRule(Regex(sb.toString()), ru, order, literalLen)
            }.getOrNull()
        }

        private fun unescape(s: String): String =
            s.replace("\\n", "\n").replace("\\t", "\t")
    }
}
