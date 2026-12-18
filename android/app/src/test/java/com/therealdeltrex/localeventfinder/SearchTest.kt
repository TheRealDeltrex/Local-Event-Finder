package com.therealdeltrex.localeventfinder

import com.therealdeltrex.localeventfinder.data.*
import java.time.ZonedDateTime
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class SearchTest {
    private val event = Event("1", "Concert", "", "", distanceKm = 2.0)

    @Test fun schedule() {
        val now = ZonedDateTime.parse("2026-03-28T12:00:00+01:00[Europe/Berlin]")
        val festival = event.copy(start = "2026-03-25", end = "2026-03-30")
        assertTrue(festival.matchesDates(2, 2, now))
        assertFalse(festival.matchesDates(3, 3, now))
        assertFalse(festival.copy(end = "2026-03-28T11:00Z").matchesDates(0, 1, now))
        assertFalse(festival.copy(end = "2026-03-29T00:00").matchesDates(1, 1, now))
        assertTrue(event.copy(start = "2026-03-28").matchesDates(0, 0, now))
        assertFalse(event.copy(start = "2026-03-27").matchesDates(0, 0, now))
        assertEquals(ListingStatus.CANCELLED, listingStatus("https://schema.org/EventCancelled"))
        assertEquals(ListingStatus.POSTPONED, listingStatus("EventPostponed"))
    }

    @Test fun tabsAndRadius() {
        val park = event.copy(id = "2", permanent = true)
        val state = UiState(events = listOf(event, park), rangeKm = 5, searchedKm = 5)
        assertEquals(listOf(event), state.visible)
        assertEquals(listOf(park), state.copy(showPermanent = true, dayMin = 3).visible)
        assertFalse(state.needsExpansion)
        assertTrue(state.copy(rangeKm = 20).needsExpansion)
        assertTrue(state.copy(rangeKm = 1).visible.isEmpty())
    }

    @Test fun failedLookupIsRetried() = runBlocking {
        var calls = 0
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val code = if (++calls == 1) 503 else 200
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message("fixture")
                .body("""[{"lat":"52","lon":"9"}]""".toResponseBody()).build()
        }.build()
        val geo = Geo(client)
        assertNull(geo.geocode("Venue"))
        assertNotNull(geo.geocode("Venue"))
        assertNotNull(geo.geocode("Venue"))
        assertEquals(2, calls)
    }
}
