package com.therealdeltrex.localeventfinder.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import org.jsoup.Jsoup

internal data class CalendarFeed(val city: String, val lat: Double, val lon: Double, val url: String)

internal val calendars = listOf(
    CalendarFeed("Beilngries", 49.035, 11.475, "https://www.beilngries.de/events.ics"),
    CalendarFeed("Nennslingen", 49.047, 11.13, "https://www.vg-nennslingen.de/veranstaltungen.ics"),
    CalendarFeed("Bückeburg", 52.26, 9.05, "https://www.bueckeburg.de/de/Veranstaltungen/Veranstaltungskalender"),
)

private val wallFormat = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss")
private fun stamp(value: String?, exclusive: Boolean = false): String {
    if (value.isNullOrEmpty()) return ""
    if (value.length == 8) {
        val date = LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE)
        return date.minusDays(if (exclusive) 1L else 0L).toString()
    }
    val zone = if (value.endsWith("Z")) ZoneOffset.UTC else ZoneId.of("Europe/Berlin")
    return LocalDateTime.parse(value.removeSuffix("Z"), wallFormat).atZone(zone).toInstant().toString()
}

internal fun cityEvents(raw: String, city: String): List<Event> {
    val events = mutableListOf<Event>()
    fun add(fields: Map<String, String>, ics: Boolean) {
        val title = fields["SUMMARY"] ?: return
        if (fields["STATUS"] == "CANCELLED" || title.isBlank()) return
        val start = runCatching { stamp(fields["DTSTART"]) }.getOrNull() ?: return
        if (start.isBlank()) return
        val end = runCatching { stamp(fields["DTEND"], ics) }.getOrNull() ?: return
        val venue = fields["LOCATION"].orEmpty()
        var address = venue.replace(" - ", ", ")
        if (address.isNotBlank()) {
            if (!address.contains(city, true) && city != "Nennslingen") address += ", $city"
            address += ", Deutschland"
        }
        val point = fields["GEO"].orEmpty().split(";")
        val lat = point.getOrNull(0)?.toDoubleOrNull()
        val lon = point.getOrNull(1)?.toDoubleOrNull()
        val valid = lat != null && lat in -90.0..90.0 && lon != null && lon in -180.0..180.0
        val url = fields["URL"].orEmpty()
        val desc = fields["DESCRIPTION"].orEmpty()
        events.add(Event(
            id = eventId(fields["UID"].orEmpty().ifEmpty { url.ifEmpty { address } }, title, start),
            title = title, url = url, start = start, end = end, venue = venue, address = address,
            locality = city, source = city, description = desc,
            lat = if (valid) lat else null, lon = if (valid) lon else null,
            type = Tagging.eventType(title, desc, emptyList(), city),
            autoTags = Tagging.autoTags(title, desc, emptyList()),
        ))
    }
    if (city == "Bückeburg") {
        for (row in Jsoup.parse(raw).select(".cVeka_box_eventDate, .cVeka_box_eventDateHighlight")) {
            fun field(key: String) = row.select(".cVeka_box_$key").text()
            val days = Regex("""(\d\d)\.(\d\d)\.(\d\d)\b""").findAll(field("date")).map {
                val (d, m, y) = it.destructured
                "20$y$m$d"
            }.toList()
            if (days.isEmpty()) continue
            val times = Regex("""(\d\d?):(\d\d)""").findAll(field("time")).map {
                val (h, m) = it.destructured
                days.first() + "T" + h.padStart(2, '0') + m + "00"
            }.toList()
            val dates = if (days.size == 1 && times.isNotEmpty()) times else days
            add(mapOf("SUMMARY" to field("title"), "DTSTART" to dates.first(),
                "DTEND" to dates.getOrNull(1).orEmpty(), "DESCRIPTION" to field("time"),
                "LOCATION" to field("location").removePrefix("Veranstaltungsort:").trim(),
                "URL" to row.select(".cVeka_box_title a").attr("href")), false)
        }
    } else {
        for (block in raw.replace(Regex("\\r?\\n[ \\t]"), "").split("BEGIN:VEVENT").drop(1)) {
            if ("END:VEVENT" !in block) continue
            val fields = mutableMapOf<String, String>()
            for (line in block.substringBefore("END:VEVENT").substringBefore("BEGIN:VALARM").lines()) {
                if (':' !in line) continue
                val key = line.substringBefore(':').substringBefore(';').uppercase()
                fields[key] = line.substringAfter(':').trim().replace(Regex("""\\(.)""")) {
                    val c = it.groupValues[1]
                    if (c.lowercase() == "n") "\n" else c
                }
            }
            add(fields, true)
        }
    }
    return events
}