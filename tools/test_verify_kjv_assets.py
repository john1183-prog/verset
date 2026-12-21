import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
import verify_kjv_assets as verifier


class VerifyKjvAssetsTests(unittest.TestCase):
    def setUp(self):
        self.original_expected = (
            verifier.EXPECTED_BOOKS,
            verifier.EXPECTED_CHAPTERS,
            verifier.EXPECTED_VERSES,
        )
        verifier.EXPECTED_BOOKS = 1
        verifier.EXPECTED_CHAPTERS = 1
        verifier.EXPECTED_VERSES = 2

        self.temp = tempfile.TemporaryDirectory()
        self.root = Path(self.temp.name)
        self.source = self.root / "source"
        self.assets = self.root / "assets"
        self.source.mkdir()
        self.assets.mkdir()

        (self.source / "Books.json").write_text(
            json.dumps(["Genesis"]), encoding="utf-8"
        )
        (self.source / "Genesis.json").write_text(
            json.dumps({
                "book": "Genesis",
                "chapters": [{
                    "chapter": "1",
                    "verses": [
                        {"verse": "1", "text": "In the beginning"},
                        {"verse": "2", "text": "And the earth"},
                    ],
                }],
            }),
            encoding="utf-8",
        )
        (self.assets / "kjv_books.json").write_text(
            json.dumps([{
                "index": 0,
                "name": "Genesis",
                "testament": "OT",
                "chapters": 1,
            }]),
            encoding="utf-8",
        )
        self.local_verses = [
            {"bookIndex": 0, "book": "Genesis", "chapter": 1, "verse": 1, "text": "In the beginning"},
            {"bookIndex": 0, "book": "Genesis", "chapter": 1, "verse": 2, "text": "And the earth"},
        ]
        self._write_local_verses()

    def tearDown(self):
        (
            verifier.EXPECTED_BOOKS,
            verifier.EXPECTED_CHAPTERS,
            verifier.EXPECTED_VERSES,
        ) = self.original_expected
        self.temp.cleanup()

    def _write_local_verses(self):
        (self.assets / "kjv_verses.json").write_text(
            json.dumps(self.local_verses), encoding="utf-8"
        )

    def test_exact_match_passes(self):
        report = verifier.verify_assets(self.source, self.assets)
        self.assertTrue(report["ok"])
        self.assertEqual(report["missingRecords"], 0)
        self.assertEqual(report["textDifferences"], 0)

    def test_text_difference_fails(self):
        self.local_verses[0]["text"] = "A changed verse"
        self._write_local_verses()
        report = verifier.verify_assets(self.source, self.assets)
        self.assertFalse(report["ok"])
        self.assertEqual(report["textDifferences"], 1)

    def test_duplicate_local_identity_fails(self):
        self.local_verses.append(dict(self.local_verses[0]))
        self._write_local_verses()
        report = verifier.verify_assets(self.source, self.assets)
        self.assertFalse(report["ok"])
        self.assertEqual(report["duplicateLocalKeys"], 1)


if __name__ == "__main__":
    unittest.main()
