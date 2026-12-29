import unittest
import xml.etree.ElementTree as ET
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]


class BackupPolicyTest(unittest.TestCase):
    def test_manifest_uses_explicit_backup_policies(self):
        manifest = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
        application = manifest.find("application")
        self.assertIsNotNone(application)
        android = "{http://schemas.android.com/apk/res/android}"
        self.assertEqual(application.get(android + "allowBackup"), "true")
        self.assertEqual(application.get(android + "fullBackupContent"), "@xml/backup_rules")
        self.assertEqual(application.get(android + "dataExtractionRules"), "@xml/data_extraction_rules")

    def test_legacy_backup_includes_only_preferences(self):
        root = ET.parse(ROOT / "app/src/main/res/xml/backup_rules.xml").getroot()
        self.assertEqual(root.tag, "full-backup-content")
        includes = root.findall("include")
        self.assertEqual(len(includes), 1)
        self.assertEqual(includes[0].attrib, {"domain": "sharedpref", "path": "."})
        excludes = root.findall("exclude")
        self.assertEqual(len(excludes), 1)
        self.assertEqual(
            excludes[0].attrib,
            {"domain": "sharedpref", "path": "verset_diagnostics.xml"},
        )

    def test_modern_cloud_and_device_transfer_include_only_preferences(self):
        root = ET.parse(ROOT / "app/src/main/res/xml/data_extraction_rules.xml").getroot()
        self.assertEqual(root.tag, "data-extraction-rules")
        cloud = root.find("cloud-backup")
        transfer = root.find("device-transfer")
        self.assertIsNotNone(cloud)
        self.assertIsNotNone(transfer)
        self.assertEqual(cloud.get("disableIfNoEncryptionCapabilities"), "true")
        for section in (cloud, transfer):
            includes = section.findall("include")
            self.assertEqual(len(includes), 1)
            self.assertEqual(includes[0].attrib, {"domain": "sharedpref", "path": "."})
            excludes = section.findall("exclude")
            self.assertEqual(len(excludes), 1)
            self.assertEqual(
                excludes[0].attrib,
                {"domain": "sharedpref", "path": "verset_diagnostics.xml"},
            )


if __name__ == "__main__":
    unittest.main()
