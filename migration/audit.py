#!/usr/bin/env python3
"""Verify imported files and dependency isolation without opening any SDK."""
import csv
import hashlib
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[1]

def rows(name):
    with (ROOT / "migration" / name).open(newline="") as f:
        return list(csv.DictReader(f, delimiter="\t"))

def require(condition, message):
    if not condition:
        raise SystemExit(message)

def committed(path):
    return subprocess.check_output(["git", "-C", str(ROOT), "show", "HEAD:" + path])

def main():
    # Git checkout can apply eol attributes (notably gradlew.bat).
    # Validate canonical committed bytes, and reject tracked worktree edits.
    require(subprocess.run(["git", "-C", str(ROOT), "diff", "--quiet", "HEAD", "--"]).returncode == 0,
            "Tracked worktree differs from HEAD")
    foundation = rows("headswap-foundation.tsv")
    retained = [r for r in foundation if r["classification"] == "retained"]
    retired = [r for r in foundation if r["classification"] == "retired"]
    adapted = [r for r in foundation if r["classification"] == "adapted"]
    require((len(retained), len(retired), len(adapted)) == (563, 41, 49), "Unexpected foundation manifest")
    for row in retained:
        p = ROOT / row["path"]
        require(p.is_file() and hashlib.sha256(committed(row["path"])).hexdigest() == row["upstream_sha256"], "Retained file differs: " + row["path"])
    for row in retired:
        require(not (ROOT / row["path"]).exists(), "Retired file returned: " + row["path"])
    integration = rows("app-integration.tsv")
    require(len(integration) == 73, "Unexpected integration manifest")
    require({r["path"] for r in adapted}.issubset({r["path"] for r in integration}), "Mixed file missing")
    for row in integration:
        p = ROOT / row["path"]
        require(p.is_file(), "Integration file missing: " + row["path"])
        data = committed(row["path"])
        digest = hashlib.sha1(("blob " + str(len(data)) + chr(0)).encode() + data).hexdigest()
        require(digest == row["git_blob"], "Integration file differs: " + row["path"])
    tracked = subprocess.check_output(["git", "-C", str(ROOT), "ls-files", "-z"]).decode().split(chr(0))
    for path in tracked:
        require(not path.startswith("android/app/libs/"), "SDK input must not be tracked: " + path)
        require(not path.startswith(("carlifepro/", "carlinkpro/")), "SDK checkout must remain external: " + path)
    print("PASS: 563 original files unchanged; 41 retired paths absent; 73 integration files match pinned blobs.")
    print("PASS: 49 mixed files restored from the app integration inventory; no tracked SDK inputs.")
    print("Scope: imported-file integrity only; not compilation, receiver testing or authorization.")

if __name__ == "__main__":
    main()
