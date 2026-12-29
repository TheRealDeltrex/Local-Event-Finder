package com.therealdeltrex.localeventfinder.data

import java.time.LocalDate
import java.time.LocalDateTime

private val week = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
private val spanPattern = Regex("""(?:[01]\d|2[0-3]):[0-5]\d-(?:(?:[01]\d|2[0-3]):[0-5]\d|24:00)""")
private val rulePattern = Regex("""(?:([A-Za-z,-]+)\s+)?(.+)""")
private fun minutes(clock: String) = clock.take(2).toInt()*60 + clock.takeLast(2).toInt()

/** Only confirm opening times when the entire schedule is understood. */
internal fun openAt(hours: String, date: LocalDate, minute: Int? = null): Boolean {
    if (hours.trim() == "24/7") return true
    val schedule = Array<List<Pair<Int,Int>>>(7) { emptyList() }
    for (part in hours.split(";")) {
        val rule = rulePattern.matchEntire(part.trim()) ?: return false
        val spans = mutableListOf<Pair<Int,Int>>()
        val times = rule.groupValues[2]
        if (times != "off" && times != "closed") {
            for (raw in times.split(",")) {
                val span = raw.trim()
                if (!spanPattern.matches(span)) return false
                val start = minutes(span.take(5))
                val end = minutes(span.takeLast(5))
                if (start == end) return false
                spans.add(start to end)
            }
        }
        for (range in rule.groupValues[1].ifEmpty { "Mo-Su" }.split(",")) {
            val days = range.split("-")
            if (days.size > 2 || days.any { it !in week }) return false
            var d = week.indexOf(days.first())
            while (true) {
                schedule[d] = spans
                if (d == week.indexOf(days.last())) break
                d = (d+1)%7
            }
        }
    }
    val day = date.dayOfWeek.value - 1
    return schedule[day].any { (a,b) -> minute == null || (minute >= a && (a>b || minute < b)) } ||
        schedule[(day+6)%7].any { (a,b) -> a>b && b>0 && (minute == null || minute < b) }
}

private val indoorWords = Regex("""\b(indoor|indoors|drinnen)\b""")
private val outdoorWords = Regex("""\b(outdoors?|open[ -]?air|im freien|draußen|freiluft)\b""")

data class Filters(
    val query: String = "",
    val exclude: String = "",
    val setting: String = "",
    val wheelchair: Boolean = false,
    val toilets: Boolean = false,
    val maxPrice: String = "",
    val currency: String = "EUR",
    val openNow: Boolean = false,
    val visit: String = "",
    val order: String = "",
) {
    private fun cost(e: Event) = e.tickets.mapNotNull {
        if (it.low == 0.0 || it.currency == currency.trim().uppercase().ifEmpty { "EUR" }) it.low else null
    }.minOrNull() ?: Double.POSITIVE_INFINITY

    fun refine(rows: List<Event>, now: LocalDateTime = LocalDateTime.now()): List<Event> {
        if (this == Filters()) return rows
        val phrase = query.trim().lowercase()
        val words = phrase.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val omit = exclude.lowercase().split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val date = runCatching { LocalDate.parse(visit) }.getOrNull()
        val limit = maxPrice.trim().replace(',', '.').toDoubleOrNull()
        val result = rows.filter { e ->
            if ((wheelchair && !e.wheelchair) || (toilets && !e.accessibleWc)) return@filter false
            val text = listOf(e.title,e.description,e.venue,e.address,e.locality,e.category,e.type,e.source,
                e.tags.joinToString(" ")).joinToString(" ").lowercase()
            if (words.any { it !in text } || omit.any { it in text }) return@filter false
            if (setting.isNotEmpty()) {
                val matches = if (!e.setting.isNullOrEmpty()) e.setting == setting
                    else if (setting == "indoor") indoorWords.containsMatchIn(text) else outdoorWords.containsMatchIn(text)
                if (!matches) return@filter false
            }
            if (!e.permanent) maxPrice.isBlank() || (limit != null && cost(e) <= limit)
            else (!openNow || openAt(e.hours, now.toLocalDate(), now.hour*60 + now.minute)) &&
                (visit.isEmpty() || (date != null && openAt(e.hours,date)))
        }
        return when(order) {
            "distance" -> result.sortedBy { it.distanceKm ?: Double.POSITIVE_INFINITY }
            "price" -> result.sortedBy { cost(it) }
            "date" -> result.sortedBy { parseDate(it.start)?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE }
            "relevance" -> result.sortedByDescending { e ->
                val title = e.title.lowercase()
                val venue = e.venue.lowercase()
                (if (phrase in title) 5 else 0) + words.fold(0) { score, word ->
                    score + when { word in title -> 2; word in venue -> 1; else -> 0 }
                }
            }
            else -> result
        }
    }
}
