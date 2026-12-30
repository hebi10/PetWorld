"""Compare release manifests and resources without writing client configuration to logs."""
import argparse
import json
import os
from pathlib import Path
import subprocess

BUNDLE = "app/build/outputs/bundle/release/app-release.aab"
APK = "app/build/outputs/apk/release/app-release.apk"
PROJECT = "petworld-prod-3b5c5"
COMPONENTS = ("PetWorldAccountActivity", "com.haebi.petworld.account-scope", "FirebaseInitProvider")


def verify(mode, config, bundle_manifest, apk_manifest, resources):
    if mode not in ("", "production") or not bundle_manifest or not apk_manifest or not resources:
        raise ValueError()
    for manifest in (bundle_manifest, apk_manifest):
        if not mode and any(name in manifest for name in COMPONENTS):
            raise ValueError()
        if mode and not all(name in manifest for name in (*COMPONENTS, "android.permission.INTERNET")):
            raise ValueError()
    if any(marker in resources for marker in ("petworld-dev", "release-ci.invalid", "fake-ci-key")):
        raise ValueError()
    if not mode:
        if config is not None or PROJECT in resources:
            raise ValueError()
        return
    client, = config["client"]
    web, = [c["client_id"] for c in client["oauth_client"] if c["client_type"] == 3]
    key, = [k["current_key"] for k in client["api_key"]]
    expected = (PROJECT, PROJECT + ".firebasestorage.app", web, key, client["client_info"]["mobilesdk_app_id"])
    if not all(value and ('"' + value + '"') in resources for value in expected):
        raise ValueError()


def dump(*args):
    return subprocess.run(args, capture_output=True, text=True, check=True, timeout=120).stdout


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--bundletool", required=True)
    parser.add_argument("--aapt2", required=True)
    args = parser.parse_args()
    mode = os.environ.get("PETWORLD_FIREBASE_RELEASE_MODE", "")
    path = Path("app/src/release/google-services.json")
    try:
        verify(mode, json.loads(path.read_text()) if path.exists() else None,
               dump("java", "-jar", args.bundletool, "dump", "manifest", "--bundle=" + BUNDLE, "--module=base"),
               dump(args.aapt2, "dump", "xmltree", APK, "--file", "AndroidManifest.xml"),
               dump(args.aapt2, "dump", "resources", APK))
    except (OSError, ValueError, KeyError, TypeError, subprocess.SubprocessError):
        raise SystemExit("Firebase release mode, components or Android settings do not match") from None
    print("Verified AAB and APK components and APK resources for " + (mode or "local-only") + " build")


if __name__ == "__main__":
    main()
