import json
import tempfile
import unittest
from unittest.mock import patch

import app
from eventfinder.store import Store


class ProgressTests(unittest.TestCase):
    def test_partial_then_final_and_legacy_json(self):
        with tempfile.TemporaryDirectory() as folder:
            store = Store(folder)
            settings = {"sources": [{"name": "Fixture", "url": "https://example.org"}]}
            place = dict(city="Test", lat=52, lon=9, label="Test")
            nodes = [{"@type": "Event", "name": name, "location": {"geo": {"latitude": lat, "longitude": 9}}}
                     for name, lat in [("Nearby", 52), ("Far", 48)]]
            html = '<script type="application/ld+json">' + json.dumps(nodes) + '</script>'
            with patch.object(app, "store", store), patch.object(store, "load_settings", return_value=settings), \
                    patch.object(app.geo, "resolve_search_location", return_value=place), \
                    patch.object(app.scraper, "fetch", return_value=html), \
                    patch.object(app.scraper, "fetch_places", return_value=[]) as places:
                client = app.app.test_client()
                request = {"location": "Test", "range_km": 10}
                stream = client.post("/api/search", json=request, headers={"Accept": "application/x-ndjson"})
                rows = iter(stream.response)
                preview = json.loads(next(rows))
                self.assertFalse(preview["final"])
                self.assertEqual(["Nearby"], [e["title"] for e in preview["events"]])
                places.assert_not_called()
                final = list(map(json.loads, rows))[-1]
                self.assertTrue(final.pop("final"))
                self.assertEqual(client.post("/api/search", json=request).get_json(), final)
