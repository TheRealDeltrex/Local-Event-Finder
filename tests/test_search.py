import json
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from unittest.mock import patch

from eventfinder import geo, scraper
from eventfinder.store import Store


class SearchTests(unittest.TestCase):
    def test_search_lifecycle(self):
        now = datetime.now(timezone.utc)
        def at(hours):
            return (now + timedelta(hours=hours)).isoformat()

        listings = [
            ("Cancelled", at(1), at(2), "EventCancelled"),
            ("Ended", at(-2), at(-1), "EventScheduled"),
            ("Ongoing", at(-72), at(1), "EventScheduled"),
            ("Delayed", at(24), at(25), "EventPostponed"),
            ("Undated", "", "", "EventScheduled"),
        ]
        nodes = [
            {"@type": "MusicEvent", "name": name, "startDate": start, "endDate": end,
             "eventStatus": "https://schema.org/" + status,
             "location": {"geo": {"latitude": 52, "longitude": 9}}}
            for name, start, end, status in listings
        ]
        html = '<script type="application/ld+json">' + json.dumps(nodes) + '</script>'
        with tempfile.TemporaryDirectory() as folder, patch.object(scraper, "fetch", return_value=html):
            found = scraper.run_search(
                {"lat": 52, "lon": 9, "city": "Test"},
                [{"url": "https://example.org", "name": "Test"}], 5, Store(folder),
                include_places=False,
            )
        self.assertEqual([e.title for e in found], ["Ongoing", "Delayed", "Undated"])
        self.assertTrue(found[1].as_dict()["postponed"])

    def test_local_calendar_boundaries(self):
        now = datetime(2026, 3, 28, 12).astimezone()
        def included(start, end=""):
            event = scraper.Event("id", "Event", "", "", start=start, end=end)
            return scraper._within_window(event, now, 2)

        self.assertTrue(included("2026-03-26", "2026-03-28"))
        self.assertFalse(included("2026-03-27"))
        self.assertTrue(included("2026-03-28"))
        self.assertTrue(included("2026-03-30T23:59"))
        self.assertFalse(included("2026-03-31"))
        self.assertFalse(included("2026-03-27", now.isoformat()))

    def test_retry_after_failure_and_existing_negative_cache(self):
        with tempfile.TemporaryDirectory() as folder:
            store = Store(folder)
            store.save_geocode_cache({"venue": None})
            cache = store.load_geocode_cache()
            self.assertNotIn("venue", cache)
            with patch.object(geo, "_request", side_effect=[None, [{"lat": "52", "lon": "9"}]]) as api:
                self.assertIsNone(geo.geocode("Venue", cache))
                self.assertNotIn("venue", cache)
                self.assertEqual(geo.geocode("Venue", cache).lat, 52)
                store.save_geocode_cache(cache)
                self.assertEqual(geo.geocode("Venue", store.load_geocode_cache()).lon, 9)
                self.assertEqual(api.call_count, 2)
