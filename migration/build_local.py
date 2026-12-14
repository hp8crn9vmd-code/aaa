#!/usr/bin/env python3
"""Build an isolated local debug APK from owner-supplied compiled SDK inputs."""
import hashlib
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parents[1]
INPUTS = {
    "carlinkpro.aar": "a7506d4a9e2ac29796eee73f765de22d502dce8ca3291b86be9828095b119a88",
    "carlifepro-adapter.aar": "6862908434307c61fb0a98b62d49a4b43802fd6bcd1f964666e3cea95b6554c5",
    "carlifepro.jar": "dd904e87c3800a229667f147af5bda1cfb191946c053ee5e73c723f4f6ede24f",
}

def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def main():
    if len(sys.argv) != 3:
        raise SystemExit("Usage: python3 migration/build_local.py /private/approved-sdk-dir /private/output-dir")
    src, out = (Path(x).expanduser().resolve() for x in sys.argv[1:])
    if src.is_relative_to(ROOT) or out.is_relative_to(ROOT):
        raise SystemExit("SDK inputs and output must remain outside the public checkout.")
    for name, expected in INPUTS.items():
        p = src / name
        if not p.is_file() or digest(p) != expected:
            raise SystemExit("Missing or mismatched compiled SDK: " + name)
    if not (os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")):
        raise SystemExit("Configure the licensed Android SDK first.")
    subprocess.run([sys.executable, str(ROOT / "migration/audit.py")], check=True)
    out.mkdir(parents=True, exist_ok=True)
    if (out / "AAA-debug.apk").exists():
        raise SystemExit("Output already exists; choose a fresh directory.")
    with tempfile.TemporaryDirectory(prefix="aaa-local-build-") as tmp:
        checkout = Path(tmp) / "checkout"
        subprocess.run(["git", "clone", "--quiet", "--no-local", str(ROOT), str(checkout)], check=True)
        subprocess.run([sys.executable, str(checkout / "migration/audit.py")], check=True)
        libs = checkout / "android/app/libs"
        libs.mkdir(parents=True, exist_ok=False)
        for name, expected in INPUTS.items():
            dst = libs / name
            shutil.copyfile(src / name, dst)
            if digest(dst) != expected:
                raise SystemExit("SDK copy integrity failure: " + name)
        # A public or unauthorized full-runtime build is intentionally not produced.
        subprocess.run(["bash", "./gradlew", "--no-daemon", "--max-workers=3",
                        "-PauthorizedCarLifeEngine=no", ":app:assembleDebug",
                        ":app:testDebugUnitTest", ":app:lintDebug"],
                       cwd=checkout / "android", check=True)
        apk = checkout / "android/app/build/outputs/apk/debug/app-debug.apk"
        if not apk.is_file():
            raise SystemExit("Gradle did not produce the expected APK.")
        sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
        subprocess.run([str(sdk / "build-tools/36.0.0/apksigner"), "verify", "--verbose", str(apk)], check=True)
        target = out / "AAA-debug.apk"
        shutil.copyfile(apk, target)
        (out / "SHA256SUMS.txt").write_text(digest(target) + "  AAA-debug.apk\n")
    print("Private debug APK built, unit-tested, linted and signature-verified.")
    print("CarLife runtime is excluded; this is not a dual-protocol release.")

if __name__ == "__main__":
    main()
