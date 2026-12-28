package com.therealdeltrex.localeventfinder.data

import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

enum class Admission(val label: String) {
    ALL("All"), FREE("Free"), PAID("Paid"), UNKNOWN("Unknown")
}

data class Ticket(
    val low: Double? = null,
    val high: Double? = null,
    val currency: String = "",
    val availability: String = "",
    val url: String = "",
) {
    private fun amount(value: Double) = value.toBigDecimal().stripTrailingZeros().toPlainString()

    fun label(): String {
        val unit = currency.ifEmpty { "(currency unknown)" }
        val price = when {
            low == null -> "Price unknown"
            high != null && high > low -> "${amount(low)}–${amount(high)} $unit"
            low == 0.0 -> "Free"
            else -> "${amount(low)} $unit"
        }
        val status = availability.replace(Regex("([a-z])([A-Z])"), "$1 $2")
        return listOf(price.trim(), status).filter { it.isNotBlank() }.joinToString(" · ")
    }
}

fun Event.matchesPrice(filter: Admission): Boolean = permanent || when (filter) {
    Admission.ALL -> true
    Admission.FREE -> tickets.any { it.low == 0.0 }
    Admission.PAID -> tickets.any { (it.low ?: 0.0) > 0 || (it.high ?: 0.0) > 0 }
    Admission.UNKNOWN -> tickets.none { it.low != null }
}

internal fun webLink(value: String): String = runCatching {
    val uri = URI(value)
    if (uri.scheme?.lowercase() in listOf("https", "http") && uri.host != null) value else ""
}.getOrDefault("")

private val pricePattern = Regex("[0-9]{1,12}([.][0-9]{1,6})?")
private fun amount(raw: String): Double? = raw.trim().replace(',', '.')
    .takeIf { pricePattern.matches(it) }?.toDoubleOrNull()

internal fun ticketOffers(node: JSONObject): List<Ticket> {
    val offers = when (val value = node.opt("offers")) {
        is JSONObject -> listOf(value)
        is JSONArray -> (0 until value.length()).mapNotNull { value.optJSONObject(it) }
        else -> emptyList()
    }
    val result = offers.map { offer ->
        val low = amount(offer.optString("lowPrice", offer.optString("price")))
        Ticket(
            low = low,
            high = amount(offer.optString("highPrice"))?.takeIf { low != null && it >= low },
            currency = offer.optString("priceCurrency").trim().uppercase()
                .takeIf { it.matches(Regex("[A-Z]{3}")) }.orEmpty(),
            availability = offer.optString("availability").trimEnd('/').substringAfterLast('/'),
            url = webLink(offer.optString("url").trim()),
        )
    }.distinct().toMutableList()
    if (node.optBoolean("isAccessibleForFree") && result.none { it.low == 0.0 })
        result.add(Ticket(low = 0.0))
    return result
}

private fun normalized(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

// Only compare nearby performances with matching titles and start precision.
internal fun deduplicate(events: List<Event>, manualIds: Set<String>): List<Event> {
    val output = mutableListOf<Event>()
    val groups = mutableMapOf<Pair<String, String>, MutableList<Int>>()
    for (ev in events) {
        val title = normalized(ev.title.replace("&", " and ").replace("ß", "ss"))
        val time = parseDate(ev.start)
        if (ev.permanent || time == null || title.isEmpty() || ev.lat == null || ev.lon == null) {
            output.add(ev)
            continue
        }
        val key = title to if (ev.start.length == 10) ev.start else time.toInstant().toString()
        val group = groups.getOrPut(key) { mutableListOf() }
        val index = group.firstOrNull {
            val other = output[it]
            (ev.venue.isBlank() || other.venue.isBlank() || normalized(ev.venue) == normalized(other.venue)) &&
                Geo.haversineKm(ev.lat!!, ev.lon!!, other.lat!!, other.lon!!) <= 0.075
        }
        if (index == null) {
            group.add(output.size)
            output.add(ev)
            continue
        }
        val other = output[index]
        output[index] = other.copy(
            id = if (ev.id in manualIds && other.id !in manualIds) ev.id else other.id,
            tickets = (other.tickets + ev.tickets).distinct(),
            alternatives = (other.alternatives + ev.url).filter { it.isNotBlank() && it != other.url }.distinct(),
            wheelchair = other.wheelchair || ev.wheelchair,
            accessibleWc = other.accessibleWc || ev.accessibleWc,
            setting = other.setting ?: ev.setting,
            postponed = other.postponed || ev.postponed,
            end = other.end.ifEmpty { ev.end },
        )
    }
    return output
}
