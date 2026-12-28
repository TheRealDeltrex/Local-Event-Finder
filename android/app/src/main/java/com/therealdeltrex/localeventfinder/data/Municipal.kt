package com.therealdeltrex.localeventfinder.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import org.jsoup.Jsoup

internal data class CalendarFeed(val city: String, val lat: Double, val lon: Double, val url: String)

internal val calendars = listOf(
    CalendarFeed("Eichstätt", 48.892, 11.183, "https://www.eichstaett.de/events.ics"),
    CalendarFeed("Greding", 49.047, 11.357, "https://www.greding.de/events.ics"),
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

private fun occurrences(fields: Map<String,String>): Sequence<Map<String,String>> = sequence {
    val value = fields["DTSTART"] ?: return@sequence
    val rule = fields["RRULE"].orEmpty().uppercase().split(";").associate {
        it.substringBefore("=") to it.substringAfter("=")
    }
    val freq = rule["FREQ"]
    if (freq !in listOf("DAILY","WEEKLY","MONTHLY") ||
        rule.keys.any { it !in listOf("FREQ","INTERVAL","COUNT","UNTIL","BYDAY","BYMONTHDAY") }) {
        yield(fields)
        return@sequence
    }
    val format = DateTimeFormatter.BASIC_ISO_DATE
    val first = LocalDate.parse(value.take(8), format)
    val limit = LocalDate.now(ZoneId.of("Europe/Berlin")).plusDays(366)
    val end = fields["DTEND"]?.let { LocalDate.parse(it.take(8), format) }
    val step = (rule["INTERVAL"]?.toInt() ?: 1).coerceAtLeast(1)
    var count = rule["COUNT"]?.toInt() ?: 100000
    val days = rule["BYDAY"]?.split(",")
    val skip = fields["EXDATE"].orEmpty().split(",").toSet()
    val until = rule["UNTIL"]
    for (i in 0 until 36600) {
        val date = first.plusDays(i.toLong())
        if (date > limit || count <= 0) break
        val day = date.dayOfMonth
        val name = date.dayOfWeek.name.take(2)
        if (freq == "MONTHLY") {
            if (((date.year-first.year)*12 + date.monthValue-first.monthValue) % step != 0) continue
            if (days != null) {
                if (name !in days && ((day-1)/7+1).toString()+name !in days &&
                    !(day+7 > date.lengthOfMonth() && "-1$name" in days)) continue
            } else if (day != (rule["BYMONTHDAY"]?.toInt() ?: first.dayOfMonth)) continue
        } else {
            val period = if (freq == "DAILY") i else (i+first.dayOfWeek.value-1)/7
            if (period % step != 0 || (days != null && name !in days) ||
                (freq == "WEEKLY" && days == null && i%7 != 0)) continue
        }
        val start = date.format(format) + value.drop(8)
        if (until != null && (start.take(8) > until.take(8) ||
            (until.length>8 && start.length>8 && stamp(start) > stamp(until)))) break
        count--
        if (start in skip) continue
        val item = fields.toMutableMap()
        item["DTSTART"] = start
        if (end != null) item["DTEND"] = end.plusDays(i.toLong()).format(format)+fields.getValue("DTEND").drop(8)
        yield(item)
    }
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
        if (address.isNotBlank() && !city.startsWith("ICS ")) {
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
            locality = if (city.startsWith("ICS ")) "" else city, source = city, description = desc,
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
                val prefix = if (key == "EXDATE" && key in fields) fields[key] + "," else ""
                fields[key] = prefix + line.substringAfter(':').trim().replace(Regex("""\\(.)""")) {
                    val c = it.groupValues[1]
                    if (c.lowercase() == "n") "\n" else c
                }
            }
            runCatching {
                for (item in occurrences(fields)) {
                    add(item, true)
                    if (events.size >= 3000) return events
                }
            }
        }
    }
    return events
}