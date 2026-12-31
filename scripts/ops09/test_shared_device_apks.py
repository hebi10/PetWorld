import unittest
from pathlib import Path

WORKFLOWS = Path(__file__).resolve().parents[2] / ".github/workflows"


class SharedDeviceAPKs(unittest.TestCase):
    def test_all_final_consumers_check_source_and_apk_pair(self):
        entry = (WORKFLOWS / "final-device-qa.yml").read_text(encoding="utf-8")
        name = entry.splitlines()[0].removeprefix("name: ")
        self.assertEqual(entry.count("needs: shared-apks"), 7)
        self.assertEqual(entry.count(":app:assembleDebugAndroidTest"), 1)
        for line in entry.splitlines():
            if "uses: ./.github/workflows/android-" not in line:
                continue
            filename = line.rsplit("/", 1)[1]
            child = (WORKFLOWS / filename).read_text(encoding="utf-8")
            self.assertIn("github.event.pull_request.head.sha || github.sha", child, filename)
            self.assertNotIn("github.head_ref || github.ref_name", child)
            if filename == "android-backup-qa.yml":
                self.assertNotIn("device-apks-", child)
                continue
            builds = child.count(":app:assembleDebugAndroidTest")
            self.assertGreater(builds, 0, filename)
            self.assertEqual(child.count(f"if: github.workflow != '{name}'"), builds)
            self.assertEqual(child.count(f"if: github.workflow == '{name}'"), 2 * builds)
            self.assertEqual(child.count("diff -u apk.sha256 -"), builds)
            self.assertEqual(child.count("cat apk.commit"), builds)
