package com.therealdeltrex.localeventfinder.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

internal fun parseDate(value: String, zone: ZoneId = ZoneId.systemDefault()): ZonedDateTime? {
    if (value.isBlank()) return null
    return runCatching {
        if (value.length == 10) LocalDate.parse(value).atStartOfDay(zone)
        else OffsetDateTime.parse(value).atZoneSameInstant(zone)
    }.getOrNull() ?: runCatching { LocalDateTime.parse(value).atZone(zone) }.getOrNull()
}

internal fun Event.matchesDates(lo: Int, hi: Int, now: ZonedDateTime = ZonedDateTime.now()): Boolean {
    if (permanent) return true
    val first = now.toLocalDate().plusDays(lo.toLong())
    val last = now.toLocalDate().plusDays(hi.toLong())
    val from = parseDate(start, now.zone)?.toLocalDate()
    if (from != null && from > last) return false
    val until = parseDate(end, now.zone) ?: return from == null || from >= first
    if (end.length == 10) return until.toLocalDate() >= first
    return until > now && until > first.atStartOfDay(now.zone)
}

internal enum class ListingStatus { ACTIVE, POSTPONED, CANCELLED }

internal fun listingStatus(value: String): ListingStatus = when (value.trimEnd('/').substringAfterLast('/')) {
    "EventCancelled" -> ListingStatus.CANCELLED
    "EventPostponed" -> ListingStatus.POSTPONED
    else -> ListingStatus.ACTIVE
}
