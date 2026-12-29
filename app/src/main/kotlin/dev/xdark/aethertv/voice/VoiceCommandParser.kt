package dev.xdark.aethertv.voice

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.Locale

enum class VoiceAppCategory {
    YOUTUBE,
    RUTUBE,
    LAMPA,
    KINOPOISK,
    VK_VIDEO,
}

sealed interface VoiceIntent {
    // System / projector controls
    data class SystemCommand(val cmd: String, val argInt: Int = 0, val feedback: String) : VoiceIntent
    // Open an app by category or exact package
    data class OpenCategory(val category: VoiceAppCategory) : VoiceIntent
    data class OpenPackage(val packageName: String, val appLabel: String) : VoiceIntent
    // Search inside a specific app category
    data class SearchCategory(val category: VoiceAppCategory, val query: String) : VoiceIntent
    // Plain query without specifying an app -> routed according to VoiceDefaultTarget
    data class SearchDefault(val query: String) : VoiceIntent
}

/**
 * Natural Russian & English voice command parser adapted from VoiceKey's Command.java
 * and extended for Aether TV with projector commands, Rutube/Futuba priority, and dynamic
 * fuzzy matching against every installed Android TV app.
 */
object VoiceCommandParser {

    // Known app aliases -> VoiceAppCategory
    private val categoryAliases: List<Pair<List<String>, VoiceAppCategory>> = listOf(
        listOf(
            "ютуб", "ютубе", "ютуби", "ютуба", "ютубу", "ютубом",
            "ютюб", "ютюбе", "ютюби", "ютьюб", "ютьюбе", "ютьюби",
            "ютуп", "ютупе", "ютупи", "youtube", "you tube",
            "тайзентюб", "тайзен тюб", "тизентюб", "тизен тюб", "tizentube",
            "смарттюб", "смарт тюб", "smarttube", "smart tube",
        ) to VoiceAppCategory.YOUTUBE,
        listOf(
            "рутуб", "рутубе", "рутуби", "рутуба", "рутубу",
            "рутюб", "рутюбе", "рутюби", "рутьюб", "рутьюбе", "рутьюби",
            "rutube", "ru tube",
            "футуба", "футубе", "футуби", "футубу", "футуб",
            "футюб", "футюбе", "футюби", "futuba",
        ) to VoiceAppCategory.RUTUBE,
        listOf(
            "лампа", "лампе", "лампи", "лампу", "лампы", "lampa", "лампочка",
            "нетфликс", "нетфликсе", "нетфликсу", "нетфликса", "netflix",
        ) to VoiceAppCategory.LAMPA,
        listOf(
            "кинопоиск", "кинопоиске", "кинопоиски", "кинопоиска", "кинопоиску",
            "kinopoisk", "кино поиск",
        ) to VoiceAppCategory.KINOPOISK,
        listOf(
            "вк видео", "вквидео", "vk video", "vkvideo", "вконтакте", "в контакте", "вк", "vk",
        ) to VoiceAppCategory.VK_VIDEO,
    )

    private val openVerbs = listOf(
        "открой", "открыть", "запусти", "запустить", "включи", "включить",
        "зайди в", "зайди на", "перейди в", "перейди на", "open", "launch", "start",
    )

    private val searchVerbs = listOf(
        "найди", "найти", "поищи", "искать", "покажи", "показать",
        "включи", "включить", "поставь", "смотреть", "посмотреть",
        "хочу посмотреть", "search", "find", "play", "watch",
    )

    private val prepositions = setOf("в", "во", "на", "из", "через", "по", "on", "in")
    private val fillers = setOf("пожалуйста", "мне", "видео", "ролик", "ролики", "фильм", "сериал", "кино")

    /**
     * Parses raw recognized alternatives (ordered best-first) into a structured [VoiceIntent].
     */
    fun parse(context: Context, alternatives: List<String>): VoiceIntent? {
        val cleaned = alternatives.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return null

        // 1. Check exact/clear system commands across top alternatives first
        for (phrase in cleaned.take(3)) {
            parseSystemCommand(phrase)?.let { return it }
        }

        val primary = cleaned.first()

        // 2. Check category-specific search or open across top alternatives
        for (phrase in cleaned.take(3)) {
            parseCategoryIntent(phrase)?.let { return it }
        }

        // 3. Check "открой <any installed app>" across top alternatives
        for (phrase in cleaned.take(3)) {
            parseOpenInstalledApp(context, phrase)?.let { return it }
        }

        // 4. Plain query (strip leading search verbs like "найди фильм дюна" -> "дюна")
        val stripped = stripSearchPrefix(primary).ifBlank { primary }
        return VoiceIntent.SearchDefault(stripped)
    }

    private fun parseSystemCommand(raw: String): VoiceIntent.SystemCommand? {
        val s = normalize(raw)
        return when {
            s in setOf("домой", "на главный", "на главный экран", "главный экран", "лаунчер", "home") ->
                VoiceIntent.SystemCommand("home", feedback = "На главный экран")

            s in setOf("громче", "прибавь звук", "сделай громче", "добавь звук", "volume up") ->
                VoiceIntent.SystemCommand("volume_step", argInt = +3, feedback = "Громче")

            s in setOf("тише", "убавь звук", "сделай тише", "уменьши звук", "volume down") ->
                VoiceIntent.SystemCommand("volume_step", argInt = -3, feedback = "Тише")

            s in setOf("без звука", "выключи звук", "выключить звук", "включи звук", "звук", "mute", "мьют") ->
                VoiceIntent.SystemCommand("mute", feedback = "Без звука")

            s in setOf("пауза", "поставь на паузу", "стоп", "продолжи", "продолжить", "играй", "pause", "play") ->
                VoiceIntent.SystemCommand("play_pause", feedback = "Пауза / Воспроизведение")

            s in setOf("дальше", "следующее", "следующее видео", "следующий трек", "next") ->
                VoiceIntent.SystemCommand("skip_next", feedback = "Следующее")

            s in setOf("заставка", "включи заставку", "запусти заставку", "screensaver") ->
                VoiceIntent.SystemCommand("screensaver", feedback = "Заставка Aerial 4K")

            s in setOf("выключи проектор", "выключить проектор", "выключи телевизор", "выключись", "спать", "спящий режим") ->
                VoiceIntent.SystemCommand("sleep_projector", feedback = "Выключаю проектор…")

            s in setOf("пункт управления", "быстрые настройки", "настройки проектора") ->
                VoiceIntent.SystemCommand("control_center", feedback = "Пункт управления")

            s in setOf("недавние", "недавние приложения", "открытые приложения") ->
                VoiceIntent.SystemCommand("app_switcher", feedback = "Недавние приложения")

            s.startsWith("таймер сна") || s.startsWith("поставь таймер") -> {
                val mins = Regex("\\d+").find(s)?.value?.toIntOrNull() ?: 30
                val clamped = mins.coerceIn(5, 240)
                VoiceIntent.SystemCommand("sleep_timer", argInt = clamped, feedback = "Таймер сна: $clamped мин")
            }

            s in setOf("отмени таймер", "выключи таймер", "отключи таймер сна", "сбрось таймер") ->
                VoiceIntent.SystemCommand("sleep_timer", argInt = 0, feedback = "Таймер сна отключён")

            else -> null
        }
    }

    private fun parseCategoryIntent(raw: String): VoiceIntent? {
        val norm = normalize(raw)
        val tokens = norm.split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null

        // Find if any known category alias appears in the phrase (either 2-word or 1-word alias)
        val match = findCategoryTokenSpan(tokens) ?: return null
        val (category, spanStart, spanEnd) = match

        // Extract everything BEFORE and AFTER the app name
        val before = tokens.subList(0, spanStart).toMutableList()
        val after = tokens.subList(spanEnd, tokens.size).toMutableList()

        // Strip trailing preposition right before app name ("найди [на] ютубе ...")
        while (before.isNotEmpty() && before.last() in prepositions) {
            before.removeAt(before.lastIndex)
        }
        // Strip leading search/open verbs from `before`
        val hadOpenVerb = stripLeadingVerb(before, openVerbs)
        val hadSearchVerb = if (!hadOpenVerb) stripLeadingVerb(before, searchVerbs) else false
        // Strip leading filler words from `after` if `before` was empty (e.g. "ютуб найди котиков")
        if (before.isEmpty()) {
            stripLeadingVerb(after, searchVerbs)
        }

        // Combine remaining tokens as search query
        val queryTokens = (before + after).toMutableList()
        while (queryTokens.isNotEmpty() && queryTokens.first() in prepositions) {
            queryTokens.removeAt(0)
        }
        while (queryTokens.size > 1 && queryTokens.first() in fillers && (hadSearchVerb || queryTokens.size >= 2)) {
            queryTokens.removeAt(0)
        }

        val query = queryTokens.joinToString(" ").trim()
        return if (query.isBlank()) {
            VoiceIntent.OpenCategory(category)
        } else {
            VoiceIntent.SearchCategory(category, query)
        }
    }

    private fun parseOpenInstalledApp(context: Context, raw: String): VoiceIntent.OpenPackage? {
        val norm = normalize(raw)
        val tokens = norm.split(' ').filter { it.isNotBlank() }.toMutableList()
        val hadOpen = stripLeadingVerb(tokens, openVerbs)
        if (!hadOpen || tokens.isEmpty()) return null

        val target = tokens.joinToString(" ").trim()
        if (target.length < 2) return null

        val pm = context.packageManager
        val candidates = collectInstalledApps(pm)
        var bestPkg: String? = null
        var bestLabel = ""
        var bestScore = Int.MAX_VALUE

        for ((pkg, label) in candidates) {
            val lNorm = normalize(label)
            if (lNorm.isBlank()) continue
            if (lNorm == target) {
                return VoiceIntent.OpenPackage(pkg, label)
            }
            val diff = kotlin.math.abs(lNorm.length - target.length)
            val wordBoundaryMatch = lNorm.length >= 3 && diff <= 4 && (
                lNorm.split(' ').any { it == target } || target.split(' ').any { it == lNorm }
            )
            if (wordBoundaryMatch) {
                if (diff < bestScore) {
                    bestScore = diff
                    bestPkg = pkg
                    bestLabel = label
                }
                continue
            }
            val dist = levenshtein(target, lNorm)
            val maxAllowed = if (lNorm.length <= 4) 1 else 2
            if (dist <= maxAllowed && dist < bestScore) {
                bestScore = dist
                bestPkg = pkg
                bestLabel = label
            }
        }
        return bestPkg?.let { VoiceIntent.OpenPackage(it, bestLabel) }
    }

    private data class SpanMatch(val category: VoiceAppCategory, val start: Int, val end: Int)

    private fun findCategoryTokenSpan(tokens: List<String>): SpanMatch? {
        // First pass: exact 2-word and 1-word alias match
        for ((aliases, cat) in categoryAliases) {
            for (alias in aliases) {
                val aWords = alias.split(' ')
                val len = aWords.size
                if (len > tokens.size) continue
                for (i in 0..(tokens.size - len)) {
                    var ok = true
                    for (j in 0 until len) {
                        if (tokens[i + j] != aWords[j]) {
                            ok = false
                            break
                        }
                    }
                    if (ok) return SpanMatch(cat, i, i + len)
                }
            }
        }
        // Second pass: strict fuzzy 1-word Levenshtein match ONLY when token is at position 0
        // OR immediately preceded by an open/search verb or preposition (prevents hijacking movie titles like "Back to the Future" or "Четыре лапы")
        val contextPrefixes = prepositions + openVerbs + searchVerbs
        for (i in tokens.indices) {
            val tok = tokens[i]
            if (tok.length < 5) continue
            val hasContext = i == 0 || tokens[i - 1] in contextPrefixes
            if (!hasContext) continue
            for ((aliases, cat) in categoryAliases) {
                for (alias in aliases) {
                    if (' ' in alias || alias.length < 5) continue
                    val dist = levenshtein(tok, alias)
                    if (dist <= 1) {
                        return SpanMatch(cat, i, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun stripLeadingVerb(tokens: MutableList<String>, verbs: List<String>): Boolean {
        if (tokens.isEmpty()) return false
        val joined = tokens.joinToString(" ")
        for (v in verbs.sortedByDescending { it.length }) {
            if (joined == v) {
                tokens.clear()
                return true
            }
            if (joined.startsWith("$v ")) {
                val count = v.split(' ').size
                repeat(count.coerceAtMost(tokens.size)) { tokens.removeAt(0) }
                return true
            }
        }
        return false
    }

    private fun stripSearchPrefix(raw: String): String {
        val tokens = normalize(raw).split(' ').filter { it.isNotBlank() }.toMutableList()
        if (stripLeadingVerb(tokens, searchVerbs)) {
            while (tokens.size > 1 && tokens.first() in fillers) {
                tokens.removeAt(0)
            }
        }
        return tokens.joinToString(" ").trim()
    }

    private fun collectInstalledApps(pm: PackageManager): List<Pair<String, String>> {
        val seen = LinkedHashMap<String, String>()
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
        )
        for (intent in intents) {
            val list = runCatching { pm.queryIntentActivities(intent, 0) }.getOrNull().orEmpty()
            for (ri in list) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg !in seen) {
                    val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                    seen[pkg] = label
                }
            }
        }
        return seen.entries.map { it.key to it.value }
    }

    /**
     * Cleans an in-app voice search query (e.g. long-press Mic inside TizenTube):
     * strips leading search verbs ("найди ...") and redundant mentions of the same foreground app
     * ("найди на ютуби little big" -> "little big").
     */
    fun cleanInAppQuery(raw: String, foregroundCategory: VoiceAppCategory? = null): String {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return ""
        if (foregroundCategory != null) {
            val catIntent = parseCategoryIntent(trimmed)
            if (catIntent is VoiceIntent.SearchCategory && catIntent.category == foregroundCategory) {
                return catIntent.query
            }
        }
        return stripSearchPrefix(trimmed).ifBlank { trimmed }
    }

    internal fun parseCategoryIntentForTest(raw: String): VoiceIntent? = parseCategoryIntent(raw)

    private fun normalize(s: String): String = s
        .lowercase(Locale.forLanguageTag("ru"))
        .replace('ё', 'е')
        .replace(Regex("[^a-zа-я0-9 ]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(
                    cur[j - 1] + 1,
                    prev[j] + 1,
                    prev[j - 1] + cost,
                )
            }
            val tmp = prev
            prev = cur
            cur = tmp
        }
        return prev[b.length]
    }
}
