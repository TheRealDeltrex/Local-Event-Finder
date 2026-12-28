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
    @Test fun explicitAmenities() {
        val raw = checkNotNull(javaClass.getResourceAsStream("/access.json")).bufferedReader().use { it.readText() }
        val html = """<script type="application/ld+json">$raw</script>"""
        val client = OkHttpClient()
        val row = Scraper(client, Geo(client)).extractEvents(html, "Test").single()
        assertTrue(row.wheelchair)
        assertFalse(row.accessibleWc)
        assertEquals("indoor", row.setting)
    }

    @Test fun scheduleAndFilters() {
        val friday = java.time.LocalDate.parse("2024-01-05")
        assertTrue(openAt("Mo-Fr 09:00-17:00", friday, 540))
        assertFalse(openAt("Mo-Fr 09:00-17:00", friday, 1020))
        assertTrue(openAt("Fr 22:00-02:00", friday.plusDays(1), 60))
        assertFalse(openAt("Fr 22:00-02:00", friday.plusDays(1), 120))
        assertFalse(openAt("Mo-Su 09:00-17:00; PH off", friday))
        val park = event.copy(title = "Park", permanent = true, hours = "Fr 10:00-16:00",
            wheelchair = true, accessibleWc = true, setting = "outdoor")
        val options = Filters(wheelchair=true, toilets=true, visit=friday.toString(), setting="outdoor")
        assertEquals(listOf(park), options.refine(listOf(park, park.copy(wheelchair=false), park.copy(hours=""))))
        val jazz = event.copy(title = "Open-air jazz", tickets = listOf(Ticket(10.0, currency="EUR")))
        val bar = event.copy(venue = "Jazz bar", tickets = listOf(Ticket(5.0, currency="EUR")))
        val rows = listOf(bar, jazz)
        val f = Filters(query="JAZZ", order="relevance")
        assertEquals(listOf(jazz,bar), f.refine(rows))
        assertEquals(listOf(bar), f.copy(maxPrice="7").refine(rows))
        assertEquals(listOf(jazz), f.copy(exclude="rock, bar", setting="outdoor").refine(rows))
        assertTrue(f.copy(maxPrice="12", currency="USD").refine(rows).isEmpty())
        assertEquals(rows, Filters(order="price").refine(rows.reversed()))
    }

    @Test fun seriesAcrossDstAndMonthly() {
        val raw = checkNotNull(javaClass.getResourceAsStream("/series.ics")).bufferedReader().use { it.readText() }
        val events = cityEvents(raw, "ICS 1")
        assertEquals(listOf("2024-03-24T09:00:00Z", "2024-03-31T08:00:00Z",
            "2024-01-05", "2024-02-02"), events.map { it.start })
        assertEquals("2024-03-31T09:00:00Z", events[1].end)
        assertEquals("2024-02-02", events.last().end)
    }

    private val event = Event("1", "Concert", "", "", distanceKm = 2.0)

    @Test fun nestedListingsAndPrices() {
        val raw = checkNotNull(javaClass.getResourceAsStream("/listings.json"))
            .bufferedReader().use { it.readText() }
        val html = """<script type="application/ld+json">$raw</script>"""
        val client = OkHttpClient()
        val listings = Scraper(client, Geo(client)).extractEvents(html, "Test")
        assertEquals(5, listings.size)
        val results = deduplicate(listings, setOf(listings[1].id))
        assertEquals(4, results.size)
        val jazz = results.first()
        assertEquals(listings[1].id, jazz.id)
        assertEquals(listOf("https://second.example/jazz"), jazz.alternatives)
        assertEquals("12.5–28 EUR · In Stock", jazz.tickets.first().label())
        assertEquals("https://tickets.example/jazz", jazz.tickets.first().url)
        assertTrue(jazz.matchesPrice(Admission.FREE) && jazz.matchesPrice(Admission.PAID))
        assertTrue(results[1].matchesPrice(Admission.UNKNOWN))
        assertEquals("", results[1].tickets.first().url)
        assertEquals("17 (currency unknown) · Sold Out", results[2].tickets.first().label())
        assertTrue(results[3].matchesPrice(Admission.FREE))
        val state = UiState(events = listOf(event.copy(tickets = jazz.tickets)), admission = Admission.FREE)
        assertEquals(1, state.visible.size)
        assertTrue(state.copy(admission = Admission.UNKNOWN).visible.isEmpty())
        val city = Place(52.0, 9.0, "Test", city = "Bad Oeynhausen", cc = "de")
        val urls = Sources.DEFAULTS.map { Sources.buildUrl(it.url, city) }
        assertTrue("https://www.eventbrite.com/d/de--bad-oeynhausen/events/" in urls)
        assertTrue("https://stayhappening.com/bad-oeynhausen" in urls)
    }

    @Test fun municipalCalendars() {
        fun fixture(name: String) = checkNotNull(javaClass.getResourceAsStream("/municipal.$name"))
            .bufferedReader().use { it.readText() }
        val events = cityEvents(fixture("ics"), "Beilngries")
        assertEquals(2, events.size)
        assertEquals("Jazz, Folk und Klassik", events.first().title)
        assertEquals("2030-06-01T17:00:00Z", events.first().start)
        assertEquals(49.035, events.first().lat!!, 0.00001)
        assertEquals("2030-12-31", events.last().end)
        val rows = cityEvents(fixture("html"), "Bückeburg")
        assertEquals(2, rows.size)
        assertEquals("2030-01-15T09:00:00Z", rows.first().start)
        assertEquals("2030-01-15T11:00:00Z", rows.first().end)
        assertEquals("2030-04-05", rows.last().end)
    }

    @Test fun savedSearchAlerts() {
        val place = Place(52.0, 9.0, "Test")
        val first = RecentSearch(place, 10, listOf(event), 0)
        val rule = SavedSearch("a", "Jazz", place, 5, setOf("sport"), false, false, Admission.ALL, 0, 14, 14)
        val (baseline, silent) = rule.check(first)
        assertTrue(silent.isEmpty())
        val enabled = baseline.copy(alerts = true)
        val new = event.copy(id = "2")
        val second = first.copy(events = listOf(event, new, event.copy(id = "3", type = "sport"),
            event.copy(id = "4", distanceKm = 7.0), event.copy(id = "5", permanent = true)))
        val (next, fresh) = enabled.check(second)
        assertEquals(listOf(new), fresh)
        assertTrue(next.check(second).second.isEmpty())
        assertTrue(enabled.check(second.copy(place = place.copy(lat = 51.0))).second.isEmpty())
        assertTrue(enabled.check(second.copy(km = 2)).second.isEmpty())
        assertEquals(5, rule.applyTo(UiState()).rangeKm)
    }

    @Test fun localRanking() {
        val jazz = event.copy(type = "music")
        val rows = listOf(event.copy(id = "2", type = "sport"), jazz)
        val state = UiState(events = rows, favorites = listOf(jazz.copy(id = "3")))
        assertEquals(rows, state.visible)
        assertEquals(jazz, state.copy(personalized = true).visible.first())
        assertEquals(1, state.copy(personalized = true, hiddenTypes = setOf("music")).visible.size)
    }

    @Test fun refreshInterval() {
        val recent = RecentSearch(Place(52.0, 9.0, "Test"), 10, listOf(event), 1000)
        assertFalse(recent.due(1001, 0))
        assertTrue(recent.due(10_801_000, 0))
        assertFalse(recent.due(10_801_000, 10_800_000))
    }

    @Test fun planner() {
        val festival = event.copy(title = "Jazz, Brass; Live", start = "2030-12-30", end = "2030-12-31")
        val file = checkNotNull(festival.calendarFile())
        assertTrue(file.contains("DTEND;VALUE=DATE:20310101"))
        assertTrue(file.contains("SUMMARY:Jazz\\, Brass\\; Live"))
        assertTrue(checkNotNull(event.copy(start = "2030-01-02T18:30+02:00").calendarFile())
            .contains("DTSTART:20300102T163000Z"))
        assertNull(event.calendarFile())
        assertNull(festival.copy(permanent = true).calendarFile())
        assertEquals(0 to 0, weekend(java.time.LocalDate.parse("2026-03-29")))
        val saved = UiState(savedOnly = true, favorites = listOf(event, event.copy(permanent = true)))
        assertEquals(listOf(event), saved.visible)
        assertTrue(saved.copy(showPermanent = true).visible.single().permanent)
    }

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
