"""Run the manual builder's Firebase selection without Google credentials."""
import importlib.util
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
WORKFLOW = (ROOT / ".github/workflows/play-internal.yml").read_text()


def select(**overrides):
    part = WORKFLOW.split("      - name: Select local or production Firebase release", 1)[1]
    script = part.split("        run: |\n", 1)[1].split("\n      - ", 1)[0]
    with tempfile.TemporaryDirectory() as cwd:
        folder = Path(cwd)
        env_file = folder / "env"
        env_file.touch()
        env = dict(PATH=os.environ['PATH'], GITHUB_ENV=str(env_file), GITHUB_REF="refs/heads/main",
                   GITHUB_EVENT_NAME="workflow_dispatch", RELEASE_KIND="build", REQUESTED_MODE="",
                   SOURCE_SHA="a" * 40, GITHUB_SHA="a" * 40)
        if overrides.pop("installed", True):
            (folder / "scripts/firebase").mkdir(parents=True)
            (folder / "scripts/firebase/prepare_android_config.py").touch()
        env.update(overrides)
        result = subprocess.run(["bash", "-eu", "-c", script], env=env, cwd=cwd, capture_output=True)
        return result.returncode, env_file.read_text()


class FirebaseReleaseTest(unittest.TestCase):
    def test_no_mode_preserves_local_release(self):
        self.assertEqual((0, ""), select(installed=False))

    def test_explicit_production_only(self):
        self.assertEqual((0, "PETWORLD_FIREBASE_RELEASE_MODE=production\n"), select(REQUESTED_MODE="production"))
        for invalid in ("fixture", "prod", "Production", " "):
            self.assertNotEqual(0, select(REQUESTED_MODE=invalid)[0])

    def test_unsigned_context_or_missing_integration_cannot_load_settings(self):
        for values in ({"GITHUB_REF": "refs/heads/other"}, {"GITHUB_EVENT_NAME": "push"},
                       {"RELEASE_KIND": "deploy"}, {"GITHUB_SHA": "b" * 40}, {"installed": False}):
            with self.subTest(**values):
                code, exported = select(REQUESTED_MODE="production", **values)
                self.assertNotEqual(0, code)
                self.assertEqual("", exported)

    def test_config_extraction_is_isolated_and_cleanup_precedes_upload(self):
        prepare = WORKFLOW.split("      - name: Prepare approved production Android settings", 1)[1].split("\n      - ", 1)[0]
        self.assertIn("if: env.PETWORLD_FIREBASE_RELEASE_MODE == 'production'", prepare)
        self.assertIn("prepare_android_config.py release --use-console-export", prepare)
        self.assertIn("PETWORLD_PLAY_APP_SIGNING_SHA1", prepare)
        self.assertNotIn("ANDROID_RELEASE_STORE_PASSWORD", prepare)
        self.assertEqual(1, WORKFLOW.count("secrets.PETWORLD_PROD_GOOGLE_SERVICES_JSON_BASE64"))
        self.assertIn("secrets.PETWORLD_PROD_GOOGLE_SERVICES_JSON_BASE64", prepare)
        checks = ["Select local or production Firebase release", "Prepare approved production Android settings",
                  "lintRelease bundleRelease assembleRelease", "scripts/play/verify_firebase_release.py",
                  "Remove temporary Android settings", "name: petworld-signed-release-"]
        self.assertEqual([WORKFLOW.index(x) for x in checks], sorted(WORKFLOW.index(x) for x in checks))
        cleanup = WORKFLOW.split("      - name: Remove temporary Android settings", 1)[1].split("\n      - ", 1)[0]
        self.assertIn("if: always()", cleanup)
        self.assertIn("rm -f -- app/src/release/google-services.json", cleanup)


spec = importlib.util.spec_from_file_location("verify_firebase_release", ROOT / "scripts/play/verify_firebase_release.py")
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)


class BuiltArtifactTest(unittest.TestCase):
    def setUp(self):
        self.manifest = ' '.join((*check.COMPONENTS, "android.permission.INTERNET"))
        self.resources = ' '.join('"' + value + '"' for value in (
            check.PROJECT, check.PROJECT + ".firebasestorage.app", "sample-client", "sample-key", "sample-id"))
        self.config = {"client": [{"oauth_client": [{"client_type": 3, "client_id": "sample-client"}],
                                   "client_info": {"mobilesdk_app_id": "sample-id"},
                                   "api_key": [{"current_key": "sample-key"}]}]}

    def test_both_archive_types_require_firebase_components(self):
        check.verify("production", self.config, self.manifest, self.manifest, self.resources)
        for component in (*check.COMPONENTS, "android.permission.INTERNET"):
            broken = self.manifest.replace(component, "")
            for aab, apk in ((self.manifest, broken), (broken, self.manifest)):
                with self.assertRaises(ValueError):
                    check.verify("production", self.config, aab, apk, self.resources)

    def test_client_values_must_survive_release_optimization(self):
        for field in self.resources.split():
            with self.assertRaises(ValueError):
                check.verify("production", self.config, self.manifest, self.manifest, self.resources.replace(field, ""))
        for forbidden in ("petworld-dev", "fake-ci-key", "release-ci.invalid"):
            with self.assertRaises(ValueError):
                check.verify("production", self.config, self.manifest, self.manifest, self.resources + forbidden)

    def test_local_release_must_remain_local(self):
        check.verify("", None, "manifest", "manifest", "values")
        for fields in ((self.config, "manifest", "manifest", "values"),
                       (None, self.manifest, "manifest", "values"),
                       (None, "manifest", self.manifest, "values"),
                       (None, "manifest", "manifest", self.resources)):
            with self.assertRaises(ValueError):
                check.verify("", *fields)


if __name__ == "__main__":
    unittest.main()
