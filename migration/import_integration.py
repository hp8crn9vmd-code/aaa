#!/usr/bin/env python3
"""Import app-side integration only; never inspect or fetch either SDK repository."""
import csv
import hashlib
import os
from pathlib import Path, PurePosixPath
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCE = "https://github.com/hp8crn9vmd-code/DriveBridge-LAB.git"
REV = "0c0fef342f217ca1da19a14ad62a28f821891c1f"

def git(directory, *args):
    return subprocess.check_output(["git", "-C", str(directory), *args])

def main():
    with (ROOT / "migration/app-integration.tsv").open(newline="") as stream:
        rows = list(csv.DictReader(stream, delimiter="\t"))
    assert len(rows) == 73
    with (ROOT / "migration/headswap-foundation.tsv").open(newline="") as stream:
        foundation = list(csv.DictReader(stream, delimiter="\t"))
    retained = {r["path"] for r in foundation if r["classification"] == "retained"}
    retired = {r["path"] for r in foundation if r["classification"] == "retired"}
    for r in foundation:
        if r["classification"] == "retained":
            assert hashlib.sha256((ROOT / r["path"]).read_bytes()).hexdigest() == r["upstream_sha256"], r["path"]
        if r["classification"] == "retired":
            assert not (ROOT / r["path"]).exists(), r["path"]
    with tempfile.TemporaryDirectory(prefix="aaa-app-integration-") as tmp:
        git(tmp, "init", "-q")
        git(tmp, "fetch", "--depth=1", "--no-tags", SOURCE, REV)
        assert git(tmp, "rev-parse", "FETCH_HEAD").decode().strip() == REV
        staged = []
        for row in rows:
            path = row["path"]
            rel = PurePosixPath(path)
            assert not rel.is_absolute() and ".." not in rel.parts and ".git" not in rel.parts
            assert path not in retained and path not in retired
            assert not path.startswith("android/app/libs/") and not path.endswith((".jar", ".aar", ".apk"))
            assert path.startswith(("android/", "notices/")) or path == ".gitignore"
            dest = ROOT.joinpath(*rel.parts)
            assert dest.resolve().is_relative_to(ROOT)
            entry = git(tmp, "ls-tree", REV, "--", path).decode().split()
            assert entry[:3] == [row["mode"], "blob", row["git_blob"]]
            assert row["mode"] in ("100644", "100755")
            data = git(tmp, "show", REV + ":" + path)
            header = ("blob " + str(len(data)) + chr(0)).encode()
            assert hashlib.sha1(header + data).hexdigest() == row["git_blob"]
            if dest.exists() and (not dest.is_file() or dest.read_bytes() != data):
                raise ValueError("Refusing to overwrite modified file: " + path)
            staged.append((dest, data, row["mode"]))
        for dest, data, mode in staged:
            dest.parent.mkdir(parents=True, exist_ok=True)
            dest.write_bytes(data)
            os.chmod(dest, 0o755 if mode == "100755" else 0o644)
    print(f"Imported {len(rows)} application-side and notice files; verified all retained files and excluded old protocol files. SDK binaries and source not imported.")

if __name__ == "__main__":
    main()
