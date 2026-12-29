import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from eventfinder import listings, scraper
from eventfinder.store import DEFAULT_SOURCES, Store


class ListingTests(unittest.TestCase):
    def test_explicit_accessibility(self):
        from eventfinder.places import fetch_places
        raw = Path("tests/fixtures/access.json").read_text()
        event, = scraper.extract_events('<script type="application/ld+json">'+raw+'</script>', 'Test')
        self.assertTrue(event.wheelchair)
        self.assertFalse(event.accessible_wc)
        self.assertEqual(event.setting, "indoor")
        tags = dict(name="Museum", tourism="museum", wheelchair="limited", indoor="yes")
        tags["toilets:wheelchair"] = "yes"
        with patch("eventfinder.places.run_overpass", return_value=[dict(tags=tags, lat=52, lon=9)]):
            place, = fetch_places(52, 9, 10)
            self.assertFalse(place.wheelchair)
            self.assertTrue(place.accessible_wc)
            self.assertEqual(place.setting, "indoor")


    def setUp(self):
        raw = Path(__file__).with_name("fixtures").joinpath("listings.json").read_text(encoding="utf8")
        self.page = '<script type="application/ld+json">' + raw + '</script>'
        self.events = scraper.extract_events(self.page, "Test")

    def test_nested_prices_and_identity(self):
        self.assertEqual(len(self.events), 5)
        preferred = self.events[1].id
        found = listings.deduplicate(self.events, scraper._parse_start, {preferred})
        self.assertEqual(len(found), 4)  # separate time, venue and distant performance
        jazz = found[0]
        self.assertEqual(jazz.id, preferred)
        self.assertEqual(jazz.alternatives, ["https://second.example/jazz"])
        self.assertEqual(jazz.tickets[0], {
            "low": 12.5, "high": 28, "currency": "EUR",
            "availability": "InStock", "url": "https://tickets.example/jazz",
        })
        self.assertEqual(jazz.tickets[1]["low"], 0)
        self.assertEqual(found[1].tickets[0]["url"], "")
        self.assertIsNone(found[1].tickets[0]["low"])
        self.assertEqual(found[2].tickets[0]["currency"], "")
        self.assertEqual(found[3].tickets[0]["low"], 0)

    def test_live_pipeline_with_mock_sources(self):
        sources = [s for s in DEFAULT_SOURCES if s["name"] in ("Eventbrite", "StayHappening")]
        place = dict(city="Bad Oeynhausen", cc="de", lat=52, lon=9)
        with tempfile.TemporaryDirectory() as folder, patch.object(scraper, "fetch", return_value=self.page) as fetch:
            store = Store(folder)
            store.set_manual_tags(self.events[1].id, ["kids"], [])
            results = scraper.run_search(place, sources, 5, store, window_days=5000, include_places=False)
        self.assertEqual([call.args[0] for call in fetch.call_args_list], [
            "https://www.eventbrite.com/d/de--bad-oeynhausen/events/",
            "https://stayhappening.com/bad-oeynhausen",
        ])
        self.assertEqual(len(results), 4)
        self.assertIn("kids", next(e for e in results if e.alternatives).tags)

    def test_undated_and_date_only_not_combined_with_timed(self):
        for start in ("", "2032-04-04"):
            self.events[1].start = start
            self.assertEqual(len(listings.deduplicate(self.events, scraper._parse_start, {})), 5)
