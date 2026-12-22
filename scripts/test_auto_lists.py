"""Checks scripts/update-auto-lists.py against a pretend TMDB. Run: python3 scripts/test_auto_lists.py"""
import importlib.util
import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("auto", HERE / "update-auto-lists.py")
auto = importlib.util.module_from_spec(spec)
spec.loader.exec_module(auto)


def movie(i, title, date, popularity=1.0):
    return {"id": i, "title": title, "release_date": date, "popularity": popularity}


class AutoLists(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        (self.dir / "config" / "lists").mkdir(parents=True)
        shutil.copy(HERE.parent / "config" / "app.json", self.dir / "config" / "app.json")
        self.settings = {"regions": ["US", "CA"], "language": "en", "lists": [
            {"id": "in-theatres", "name": "In Theatres", "type": "theatres", "limit": 6},
            {"id": "new-on-netflix", "name": "New on Netflix", "type": "streaming", "providers": ["Netflix"], "limit": 50},
        ]}
        (self.dir / "config" / "auto-lists.json").write_text(json.dumps(self.settings))
        auto.SETTINGS = self.dir / "config" / "auto-lists.json"
        auto.APP_CONFIG = self.dir / "config" / "app.json"
        auto.LISTS = self.dir / "config" / "lists"
        self.calls = []
        self.theatre = [movie(i, f"Cinema Film {i}", "2026-12-01", popularity=i) for i in range(1, 9)]
        self.netflix = [movie(100 + i, f"Stream Film {i}", f"2026-{i:02d}-15") for i in range(1, 8)]
        self.netflix += [movie(200, "No Date", ""), movie(100 + 3, "Stream Film 3", "2026-03-15")]
        auto.api = self.fake_api

    def tearDown(self):
        shutil.rmtree(self.dir)

    def fake_api(self, path, params):
        self.calls.append((path, dict(params)))
        if path == "/watch/providers/movie":
            return {"results": [{"provider_id": 8, "provider_name": "Netflix"}, {"provider_id": 9, "provider_name": "Other"}]}
        if params.get("page", 1) > 1:
            return {"results": [], "total_pages": 1}
        if "with_watch_providers" in params:
            return {"results": self.netflix, "total_pages": 1}
        return {"results": self.theatre, "total_pages": 1}

    def read(self, list_id):
        return json.loads((auto.LISTS / f"{list_id}.json").read_text())

    def test_lists_are_written_ordered_and_registered(self):
        self.assertEqual(0, auto.main())
        theatres = self.read("in-theatres")
        self.assertEqual("listed", theatres["sort"])
        # Most popular first, cut to the limit.
        self.assertEqual(["Cinema Film 8 (2026)", "Cinema Film 7 (2026)"], theatres["titles"][:2])
        self.assertEqual(6, len(theatres["titles"]))
        netflix = self.read("new-on-netflix")["titles"]
        # Newest first, no repeats across the two countries, nothing without a date.
        self.assertEqual("Stream Film 7 (2026)", netflix[0])
        self.assertEqual(7, len(netflix))

        config = json.loads(auto.APP_CONFIG.read_text())
        self.assertIn("in-theatres", config["playlists"])
        self.assertIn("playlist:new-on-netflix", config["home"]["rows"])
        self.assertIn("hallmark-mysteries", config["playlists"])  # what was there stays

        # Only English-language films, only the named service, both countries asked.
        searches = [p for path, p in self.calls if path == "/discover/movie"]
        self.assertTrue(all(p["with_original_language"] == "en" for p in searches))
        self.assertEqual({"US", "CA"}, {p.get("region") or p.get("watch_region") for p in searches})
        self.assertTrue(all(p["with_watch_providers"] == "8" for p in searches if "watch_region" in p))

    def test_second_run_changes_nothing(self):
        auto.main()
        before = {p.name: p.read_text() for p in (self.dir / "config").rglob("*.json")}
        self.assertEqual(0, auto.main())
        self.assertEqual(before, {p.name: p.read_text() for p in (self.dir / "config").rglob("*.json")})

    def test_a_removed_home_row_is_not_put_back(self):
        auto.main()
        text = auto.APP_CONFIG.read_text().replace(', "playlist:in-theatres"', "")
        auto.APP_CONFIG.write_text(text)
        self.theatre.append(movie(50, "Late Arrival", "2026-12-20", popularity=99))
        auto.main()
        self.assertNotIn("playlist:in-theatres", auto.APP_CONFIG.read_text())
        self.assertEqual("Late Arrival (2026)", self.read("in-theatres")["titles"][0])

    def test_a_near_empty_answer_keeps_the_last_good_file(self):
        auto.main()
        good = self.read("in-theatres")
        self.theatre = self.theatre[:2]
        self.assertEqual(1, auto.main())
        self.assertEqual(good, self.read("in-theatres"))

    def test_an_unknown_service_is_reported(self):
        self.settings["lists"][1]["providers"] = ["Nonesuch"]
        auto.SETTINGS.write_text(json.dumps(self.settings))
        self.assertEqual(1, auto.main())
        self.assertFalse((auto.LISTS / "new-on-netflix.json").exists())
        self.assertTrue((auto.LISTS / "in-theatres.json").exists())


if __name__ == "__main__":
    unittest.main(argv=[sys.argv[0]])
