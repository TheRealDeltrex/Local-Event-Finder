from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from eventfinder import municipal, scraper
from eventfinder.store import Store, DEFAULT_SOURCES

FIXTURES = Path(__file__).with_name("fixtures")


class MunicipalTests(unittest.TestCase):
    def test_calendar(self):
        jazz, festival = municipal.parse_city((FIXTURES / "municipal.ics").read_text(), "Beilngries")
        self.assertEqual(jazz.title, "Jazz, Folk und Klassik")
        self.assertEqual(jazz.description, "Willkommen\nEintritt frei")
        self.assertEqual(jazz.lat, 49.035)
        self.assertEqual(jazz.start, "2030-06-01T19:00:00+02:00")
        self.assertEqual(festival.end, "2030-12-31")

    def test_city_page(self):
        art, fair = municipal.parse_city((FIXTURES / "municipal.html").read_text(), "Bückeburg")
        self.assertEqual(art.title, "Kunst & Kultur")
        self.assertEqual(art.start, "2030-01-15T10:00:00+01:00")
        self.assertEqual(art.end, "2030-01-15T12:00:00+01:00")
        self.assertEqual(fair.end, "2030-04-05")

    def test_fetch_only_nearby_and_filter_results(self):
        sources = [s for s in DEFAULT_SOURCES if s["name"] == "Beilngries"]
        raw = (FIXTURES / "municipal.ics").read_text()
        with tempfile.TemporaryDirectory() as folder, patch.object(scraper, "fetch", return_value=raw) as get, \
                patch.object(scraper.geo, "geocode", return_value=None):
            def find(lat):
                return scraper.run_search(dict(city="Test", lat=lat, lon=11.475), sources,
                                          5, Store(folder), window_days=5000, include_places=False)
            self.assertFalse(find(52))
            get.assert_not_called()
            self.assertFalse(find(49.14))
            self.assertEqual(len(find(49.035)), 1)
            self.assertEqual(get.call_count, 2)


class SeriesTests(unittest.TestCase):
    def test_calendar_recurrence(self):
        from pathlib import Path
        from eventfinder.municipal import parse_city
        raw = Path("tests/fixtures/series.ics").read_text()
        events = parse_city(raw, "ICS 1")
        self.assertEqual([e.start for e in events], [
            "2024-03-24T10:00:00+01:00", "2024-03-31T10:00:00+02:00", "2024-01-05", "2024-02-02"])
        self.assertEqual(events[-1].end, "2024-02-02")
