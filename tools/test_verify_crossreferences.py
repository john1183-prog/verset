import unittest
from pathlib import Path

from verify_crossreferences import verify


class CrossReferencePackVerificationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.report = verify(
            Path("app/src/main/assets"),
            Path(".ci/crossreferences-source"),
        )

    def test_all_source_and_target_references_resolve(self):
        self.assertEqual(self.report["missingSourceVerses"], 0)
        self.assertEqual(self.report["invalidTargetVerses"], 0)

    def test_pack_counts_match_pinned_manifest(self):
        self.assertEqual(self.report["rawSourceRecords"], 63677)
        self.assertEqual(self.report["uniqueSourceRecords"], 63676)
        self.assertEqual(self.report["uniqueTargetReferenceGroups"], 75565)
        self.assertEqual(self.report["directedEdgesAfterDeduplication"], 305891)
        self.assertEqual(self.report["totalNodes"], 139241)

    def test_anchor_limitations_are_explicit_and_stable(self):
        self.assertEqual(self.report["sourceAnchorTokenSequenceUnmatched"], 1371)
        self.assertEqual(self.report["sourceAnchorMultipleOccurrences"], 2476)


if __name__ == "__main__":
    unittest.main()
