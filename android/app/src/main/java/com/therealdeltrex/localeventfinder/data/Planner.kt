package com.therealdeltrex.localeventfinder.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

internal fun weekend(today: LocalDate = LocalDate.now()): Pair<Int, Int> {
    val saturday = (6 - today.dayOfWeek.value).coerceAtLeast(0)
    return saturday to if (today.dayOfWeek.value == 7) 0 else saturday + 1
}

private fun escapeField(s: String) = s.replace("\\", "\\\\")
    .replace(Regex("\\r\\n?|\\n"), "\\n").replace(",", "\\,").replace(";", "\\;")

private fun fold(line: String) = buildString {
    var bytes = 0
    var i = 0
    while (i < line.length) {
        val c = String(Character.toChars(line.codePointAt(i)))
        val n = c.toByteArray().size
        if (bytes + n > 75) {
            append("\r\n ")
            bytes = 1
        }
        append(c)
        bytes += n
        i += c.length
    }
}

internal fun Event.calendarFile(): String? {
    if (permanent || postponed) return null
    val from = parseDate(start) ?: return null
    val until = parseDate(end)
    val utc = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC)
    val lines = mutableListOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Local Events Finder//EN",
        "BEGIN:VEVENT", "UID:" + escapeField(id) + "@local-event-finder",
        "DTSTAMP:" + utc.format(Instant.now()), "SUMMARY:" + escapeField(title))
    if (start.length == 10) {
        val day = DateTimeFormatter.BASIC_ISO_DATE
        val last = until?.takeIf { it >= from } ?: from
        lines.add("DTSTART;VALUE=DATE:" + day.format(from.toLocalDate()))
        lines.add("DTEND;VALUE=DATE:" + day.format(last.toLocalDate().plusDays(1)))
    } else {
        lines.add("DTSTART:" + utc.format(from))
        val stop = if (end.length == 10) until?.plusDays(1) else until
        if (stop != null && stop > from) lines.add("DTEND:" + utc.format(stop))
    }
    if (address.isNotBlank()) lines.add("LOCATION:" + escapeField(address))
    if (webLink(url).isNotBlank()) lines.add("URL:" + url)
    lines.addAll(listOf("END:VEVENT", "END:VCALENDAR"))
    return lines.joinToString("\r\n", postfix = "\r\n", transform = ::fold)
}
